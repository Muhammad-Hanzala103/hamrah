// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer

import app.hamrah.prayer.data.Library
import app.hamrah.prayer.data.Section
import app.hamrah.prayer.data.TextLanguage
import java.io.File
import java.util.Locale
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

/** Every text of the app exists in every language and takes the same values in it. */
class LanguagesTest {
    private class Texts(val single: Map<String, String>, val lists: Map<String, List<String>>, val counts: Map<String, Map<String, String>>)

    private fun read(folder: String): Texts {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$folder/strings.xml")).documentElement
        fun all(tag: String) = root.getElementsByTagName(tag).let { list -> (0 until list.length).map { list.item(it) as Element } }
        fun items(of: Element) = of.getElementsByTagName("item").let { list -> (0 until list.length).map { list.item(it) as Element } }
        return Texts(
            all("string").associate { it.getAttribute("name") to it.textContent },
            all("string-array").associate { list -> list.getAttribute("name") to items(list).map { it.textContent } },
            all("plurals").associate { list -> list.getAttribute("name") to items(list).associate { it.getAttribute("quantity") to it.textContent } },
        )
    }

    private val english = read("values")
    private val others = listOf("values-ur", "values-b+ur+Latn", "values-ar").associateWith(::read)
    private fun slots(text: String) = Regex("%\\d\\$[sd]|%[sd]").findAll(text).map { it.value }.sorted().toList()

    @Test
    fun `all languages have the same texts with the same places for values`() {
        for ((folder, own) in others) {
            assertEquals(folder, english.single.keys, own.single.keys)
            assertEquals(folder, english.lists.mapValues { it.value.size }, own.lists.mapValues { it.value.size })
            assertEquals(folder, english.counts.keys, own.counts.keys)
            for ((name, text) in english.single) {
                assertTrue("$folder $name is empty", own.single.getValue(name).isNotBlank())
                assertEquals("$folder $name", slots(text), slots(own.single.getValue(name)))
            }
        }
        // Arabic has a form of its own for two, for a few and for many.
        for ((name, forms) in others.getValue("values-ar").counts) assertEquals(name, setOf("zero", "one", "two", "few", "many", "other"), forms.keys)
    }

    @Test
    fun `values can be filled in without an error in every language`() {
        for ((folder, own) in others + ("values" to english)) {
            for ((name, text) in own.single.filterValues { slots(it).isNotEmpty() }) {
                val values = slots(english.single.getValue(name)).associateBy { it.substringAfter('%').substringBefore('$').toInt() }
                    .toSortedMap().values.map<String, Any> { if (it.endsWith("d")) 7 else "x" }.toTypedArray()
                assertTrue("$folder $name", String.format(Locale.ROOT, text, *values).isNotBlank())
            }
        }
    }

    /** What is really there in each language, for the report. A gap is counted, never filled with another language. */
    @Test
    fun `coverage of every collection`() = runTest {
        val library = Library({ File("src/main/assets/$it").inputStream() })
        val lines = mutableListOf("Interface: ${english.single.size} texts, " + others.map { (folder, own) -> "$folder ${own.single.size}" }.joinToString())
        for (section in Section.entries) {
            val points = library.topics(section).flatMap { it.entries }
            val counts = TextLanguage.entries.map { language -> points.count { it.text(language).isNotBlank() } }
            assertTrue("$section", counts.all { it == points.size })
            lines += "${section.file}: ${points.size} points, " + TextLanguage.entries.zip(counts).joinToString { (language, count) -> "$language $count" } +
                ", original Arabic ${points.count { it.arabic != null }}, with a source ${points.count { it.source != null || it.arabic?.startsWith("@") == true }}"
        }
        val hadiths = library.hadithIndex().books.flatMap { library.hadiths(it.id) }
        lines += "HadeethEnc: ${hadiths.size}, ARABIC ${hadiths.count { it.ar.isNotBlank() }}, ENGLISH ${hadiths.count { it.en.isNotBlank() }}, " +
            "URDU ${hadiths.count { it.ur.isNotBlank() }}, ROMAN 0"
        File("build/reports").mkdirs()
        File("build/reports/languages.txt").writeText(lines.joinToString("\n"))
    }
}