// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Uthmani text of the app, and the texts that are brought to stand beside it. */
class QuranScriptTest {
    private val assets = { path: String -> File("src/main/assets/$path").inputStream() }
    private val quran = runBlocking { Library(assets).quran() }
    private val all = quran.values.flatten()

    private class Chosen(override var chosen: Pair<ReadingText?, ReadingText?>, val texts: Map<ReadingText, Map<AyahRef, ReadVerse>>) : ChosenTexts {
        override fun read(text: ReadingText) = texts.getValue(text)
    }

    @Test
    fun `every verse is there with its number`() {
        assertEquals(6236, all.size)
        assertTrue(all.none { it.shown.isBlank() || it.translation.isNotEmpty() })
        assertTrue(all.none { verse -> verse.shown.any { it in '\uE000'..'\uF8FF' || it == '\u200B' || it == '\uFEFF' } })
        assertTrue(quran.getValue(1)[6].withNumber.endsWith("\u06DD\u06F7"))
        assertTrue(quran.getValue(2)[285].withNumber.endsWith("\u06DD\u06F2\u06F8\u06F6"))
        assertEquals("places of prostration", 15, all.count { '\u06E9' in it.shown })
    }

    @Test
    fun `the Bismillah stands above every surah but the first and the ninth, and is no part of a verse`() {
        val headed = quran.filterValues { it[0].shown.contains('\n') }.keys
        assertEquals((1..114).toSet() - setOf(1, 9), headed)
        assertFalse(all.any { it.number != 1 && '\n' in it.shown })
        for (surah in headed) {
            val first = quran.getValue(surah)[0]
            assertEquals(quran.getValue(1)[0].arabic + "\n" + first.arabic, first.shown)
            assertTrue("$surah", surah == 27 || quran.getValue(surah).none { TextSearch.skeleton("بسم الله الرحمن") in TextSearch.skeleton(it.arabic) })
        }
    }

    @Test
    fun `what is chosen stands beside the Arabic, and is gone when it is chosen away`() = runBlocking {
        val meaning = all.associate { AyahRef(it.surah, it.number) to ReadVerse("meaning ${it.surah}:${it.number}", if (it.number == 1) "a note" else "") }
        val script = all.associate { AyahRef(it.surah, it.number) to ReadVerse("نص\u00A0ۖ") }
        val chosen = Chosen(ReadingText.ROWWAD to ReadingText.INDOPAK, mapOf(ReadingText.ROWWAD to meaning, ReadingText.INDOPAK to script))
        val library = Library(assets, chosen)
        val verse = library.surah(2)[0]
        assertEquals(listOf("meaning 2:1", "a note", TextLanguage.ENGLISH), listOf(verse.translation, verse.notes, verse.language))
        assertEquals("the space under a sign is one that is never stretched", "نص\u202Fۖ\nنص\u202Fۖ", verse.shown)
        assertEquals("what is searched and compared stays", quran.getValue(2)[0].arabic, verse.arabic)
        assertEquals(listOf(2 to 255), library.searchQuran("meaning 2:255").map { it.surah to it.number })
        chosen.chosen = null to null
        assertEquals(quran, library.quran())
    }

    @Test
    fun `the answers of the sources are read, and anything else is not`() {
        val verses = mapOf(AyahRef(1, 1) to ReadVerse("One\nline", "[1] a note"), AyahRef(1, 2) to ReadVerse("Two | three"))
        assertEquals("kept and read again without loss", verses, QuranTexts.parse(QuranTexts.write(verses)))
        val enc = """{"result":[{"id":"1","sura":"1","aya":"1","arabic_text":"x","translation":" One ","footnotes":"n"},{"id":"2","sura":"1","aya":"2","arabic_text":"x","translation":"Two","footnotes":null}]}"""
        assertEquals(mapOf(AyahRef(1, 1) to ReadVerse("One", "n"), AyahRef(1, 2) to ReadVerse("Two")), QuranTexts.answerOf(enc))
        assertEquals(mapOf(AyahRef(1, 1) to ReadVerse("One"), AyahRef(114, 6) to ReadVerse("Last")), QuranTexts.fromTanzil("1|1|One\n114|6|Last\n\n# Source: tanzil.net\n#=====\n"))
        assertEquals(mapOf(AyahRef(1, 1) to ReadVerse("بسم")), QuranTexts.fromQuranApi("""{"quran":[{"chapter":1,"verse":1,"text":"\u200Fبسم\u200F"}]}"""))
        for (other in listOf("", "<html>busy</html>", "{}", """{"result":"no"}""")) {
            assertTrue(QuranTexts.answerOf(other).isEmpty() && QuranTexts.fromQuranApi(other).isEmpty() && QuranTexts.fromTanzil(other).isEmpty())
        }
    }
}
