// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import java.io.File
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Against the collections as they come with the app. */
class HadithStoreTest {
    @get:Rule val temp = TemporaryFolder()
    private val folder by lazy { File(temp.root, "hadith") }
    private val assets = { path: String -> File("src/main/assets/$path").inputStream() }
    private val store by lazy { HadithStore(assets, folder) }

    @Test
    fun `all collections are in the app and match their index`() = runBlocking {
        val all = mapOf(
            HadithCollection.ENC to 3574,
            HadithCollection.BUKHARI to 7580, HadithCollection.MUSLIM to 7360, HadithCollection.ABU_DAWUD to 5272,
            HadithCollection.TIRMIDHI to 3924, HadithCollection.NASAI to 5679, HadithCollection.IBN_MAJAH to 4338,
        )
        for ((collection, expected) in all) {
            val index = store.index(collection)
            val hadiths = index.books.flatMap { book -> store.section(collection, book.id).also { assertEquals("$collection ${book.id}", book.count, it.size) } }
            assertEquals("$collection", expected, hadiths.size)
            assertEquals("$collection: every number once", expected, hadiths.distinctBy { it.n }.size)
            assertEquals(
                HadithCounts(expected, hadiths.count { it.ar.isNotEmpty() }, hadiths.count { it.en.isNotEmpty() }, hadiths.count { it.ur.isNotEmpty() }), index.counts,
            )
            assertTrue("$collection: no entry without its Arabic", hadiths.none { it.ar.isEmpty() })
            assertTrue("translations only where they may be given away", collection == HadithCollection.ENC || hadiths.none { it.en.isNotEmpty() || it.ur.isNotEmpty() })
        }
    }

    @Test
    fun `the counted grades agree with the hadiths, and nearly all name who they are told from`() = runBlocking {
        for (collection in HadithCollection.entries) {
            var named = 0
            var all = 0
            for (book in store.index(collection).books) {
                val hadiths = store.section(collection, book.id)
                assertEquals("$collection ${book.id}", HadithVerdict.entries.map { one -> hadiths.count { it.verdict == one } }, book.grades)
                named += hadiths.count { it.by != null }
                all += hadiths.size
            }
            // The collection of HadeethEnc names them in the text itself.
            if (collection != HadithCollection.ENC) assertTrue("$collection $named of $all", named > all * 0.88)
        }
    }

    @Test
    fun `who a hadith is told from`() = runBlocking {
        suspend fun by(mark: String) = store.find(HadithMark.parse(mark)!!)!!.hadith.by
        // The first of all: "Narrated 'Umar bin Al-Khattab".
        val umar = by("bukhari:1:1")!!
        assertEquals(listOf("Umar bin al-Khattab", "عمر بن خطاب", "عمر بن الخطاب"), listOf(TextLanguage.ROMAN, TextLanguage.URDU, TextLanguage.ARABIC).map(umar::name))
        // The English names Salim, the Urdu his father, a companion.
        assertEquals("Abdullah bin Umar", store.section(HadithCollection.IBN_MAJAH, 11).first { it.n == "2092" }.by!!.names[0])
        assertEquals("only the name of the source", "X", Narrator(listOf("X")).name(TextLanguage.URDU))
    }

    @Test
    fun `quoted verses come from the Quran of the app with signs and numbers`() = runBlocking {
        val library = Library(assets)
        var quoted = 0
        for (collection in HadithCollection.entries) for (book in store.index(collection).books) for (hadith in store.section(collection, book.id)) {
            val shown = library.arabicOf(hadith)
            if (hadith.v.isEmpty()) {
                assertEquals(hadith.ar, shown)
                continue
            }
            val count = hadith.v.count(String::isNotEmpty)
            quoted += count
            assertEquals("${hadith.n}: one quotation for each place", count, shown.count { it == '\uFD3F' })
            // Outside of the quotations nothing is touched.
            assertEquals(hadith.ar.replace(Regex("\\{[^{}]*\\}"), ""), shown.replace(Regex("\uFD3F[^\uFD3E]*\uFD3E|\\{[^{}]*\\}"), ""))
        }
        assertTrue("$quoted", quoted > 1_900)
        val fatiha = QuotedVerse.parse("1:2:0-2:3")!!.shown(library.surah(1))
        assertTrue(fatiha, fatiha.endsWith("\u06DD۲") && fatiha.startsWith(library.surah(1)[1].shown))
        val part = QuotedVerse.parse("2:158:0-158:4")!!.shown(library.surah(2))
        assertFalse("a part of a verse has no number", '\u06DD' in part)
        assertEquals("۴۰۲.۲", easternDigits("402.2"))
    }

    @Test
    fun `search finds words in every book and language, filters, and knows the number`() = runBlocking {
        val english = store.search("fasting ramadan", each = 2).last()
        assertEquals("only one collection has a translation", setOf(HadithCollection.ENC), english.map { it.collection }.toSet())
        assertTrue(store.search("نماز", HadithFilter(setOf(HadithCollection.ENC)), 3).last().let { hits -> hits.size == 3 && hits.all { it.hadith.ur.isNotEmpty() } })
        val fasting = store.search("صيام رمضان", each = 2).last()
        assertEquals("a common word does not end in the first book", HadithCollection.entries.toSet(), fasting.map { it.collection }.toSet())
        assertTrue(fasting.groupBy { it.collection }.values.all { it.size <= 2 })
        assertTrue(File(folder, "nasai.words").list()!!.isNotEmpty())
        assertEquals("read from the kept words", fasting, store.search("صيام رمضان", each = 2).last())
        val nasai = HadithFilter(setOf(HadithCollection.NASAI))
        assertTrue("vowel signs do not matter", store.search("الصلاة", nasai, 3).last().let { hits -> hits.size == 3 && hits.all { it.collection == HadithCollection.NASAI } })
        assertTrue(store.search("الصلاة", nasai.copy(verdicts = setOf(HadithVerdict.WEAK)), 5).last().let { hits -> hits.size == 5 && hits.all { it.hadith.verdict == HadithVerdict.WEAK } })
        assertEquals(emptyList<HadithHit>(), store.search("nothingofthekindhere").last())
        val hit = fasting.last()
        assertEquals(hit, store.find(HadithMark.parse(hit.mark.toString())!!))
    }

    @Test
    fun `the words are made once for every section`() = runBlocking {
        store.prepare()
        val sections = HadithCollection.entries.sumOf { store.index(it).books.size }
        val files = folder.walk().filter { it.isFile }.toList()
        assertEquals("one file for each section, nothing half written", sections, files.count { it.extension == "txt" })
        assertEquals(sections, files.size)
    }

    @Test
    fun `grades, marks and names`() = runBlocking {
        fun verdict(vararg grades: String) = HadithVerdict.of(HadithCollection.NASAI, 1, grades.toList())
        assertEquals(HadithVerdict.SAHIH, verdict("Sahih · A", "Hasan Sahih · B", "Isnaad Sahih · C"))
        assertEquals("the more careful word counts", HadithVerdict.HASAN, verdict("Sahih · A", "Hasan Lighairihi · B"))
        assertEquals(HadithVerdict.WEAK, verdict("Daif · A", "Shadh · B"))
        assertEquals(HadithVerdict.FABRICATED, verdict("Very Daif · A", "Mawdu · B"))
        assertEquals(HadithVerdict.DISPUTED, verdict("Sahih · A", "Daif · B"))
        assertEquals("nothing is said about soundness", HadithVerdict.NONE, verdict("- · A", "Maqtu · B"))
        assertEquals(HadithVerdict.NONE, verdict())
        assertEquals(HadithVerdict.SAHIH, HadithVerdict.of(HadithCollection.BUKHARI, 1, emptyList()))
        assertEquals("the introduction", HadithVerdict.NONE, HadithVerdict.of(HadithCollection.MUSLIM, 0, emptyList()))
        assertNull(HadithMark.parse("other:1:2"))
        assertNull(HadithMark.parse("muslim:x:2"))
        for (collection in HadithCollection.entries - HadithCollection.BUKHARI) for (book in store.index(collection).books.filter { it.id > 0 }) {
            for (language in listOf(TextLanguage.URDU, TextLanguage.ROMAN, TextLanguage.ARABIC)) assertNotNull("$collection ${book.id} $language", store.nameOf(collection, book.id, language))
        }
    }
}
