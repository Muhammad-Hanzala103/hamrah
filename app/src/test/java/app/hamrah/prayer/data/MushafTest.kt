// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import app.hamrah.prayer.ui.ghunnaIn
import app.hamrah.prayer.ui.exploreSections
import app.hamrah.prayer.ui.hiddenSections
import app.hamrah.prayer.ui.mayOpen
import app.hamrah.prayer.ui.pagesOf
import app.hamrah.prayer.ui.parts
import app.hamrah.prayer.ui.qalqalaIn
import app.hamrah.prayer.ui.runningText
import app.hamrah.prayer.ui.searchablePages
import app.hamrah.prayer.ui.placesOf
import app.hamrah.prayer.ui.Page
import app.hamrah.prayer.ui.sentencesOf
import app.hamrah.prayer.ui.verseEnds
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MushafTest {
    private val library = Library({ File("src/main/assets/$it").inputStream() })
    private val quran = runBlocking { library.quran() }

    @Test
    fun `the thirty paras hold every verse once and begin with the words they are named after`() {
        val paras = (1..30).map { Mushaf.para(it, quran) }
        assertEquals((1..114).flatMap(quran::getValue), paras.flatten())
        val names = (1..30).map { TextSearch.skeleton(Mushaf.paraName(it, quran)) }
        val known = ("الم,سيقول,تلك الرسل,لن تنالوا,والمحصنت,لا يحب الله,واذا سمعوا,ولو اننا,قال الملا,واعلموا,يعتذرون,وما من دابة,وما ابرئ,ربما," +
            "سبحن الذي,قال الم,اقترب للناس,قد افلح,وقال الذين,امن خلق,اتل ما اوحي,ومن يقنت,وما لي,فمن اظلم,اليه يرد,حم,قال فما خطبكم,قد سمع الله,تبرك الذي,عم")
            .split(",").map(TextSearch::skeleton)
        assertEquals(known, names)
        assertEquals(1, Mushaf.paraOf(AyahRef(1, 1)))
        assertEquals(1, Mushaf.paraOf(AyahRef(2, 141)))
        assertEquals(2, Mushaf.paraOf(AyahRef(2, 142)))
        assertEquals(30, Mushaf.paraOf(AyahRef(114, 6)))
        assertEquals(listOf(1, 1, 2, 7, 7), listOf(1, 4, 5, 50, 114).map(Mushaf::manzilOf))
    }

    @Test
    fun `every verse ends in one circle with its number, and its sign of pause belongs to it`() {
        val all = (1..114).flatMap(quran::getValue)
        for (ayah in all) {
            val ends = verseEnds(ayah.withNumber)
            assertEquals("${ayah.surah}:${ayah.number}", listOf(easternDigits("${ayah.number}")), ends.map { it.number })
            assertEquals(ayah.withNumber.length, ends[0].to)
            // The words themselves stay where they were, for the word being recited is found by its place.
            assertEquals(ayah.shown.trimEnd().length, ends[0].ring - 2)
        }
        assertEquals("rukus as quran.com counts them", 558, all.count(Mushaf::endsRuku))
        assertEquals(List(114) { true }, (1..114).map { Mushaf.endsRuku(quran.getValue(it).last()) })
        assertEquals(Rukus(0, 40), Mushaf.rukusUntil(AyahRef(2, 6), quran.getValue(2)))
        assertEquals(Rukus(1, 40), Mushaf.rukusUntil(AyahRef(2, 7), quran.getValue(2)))
        assertEquals("with the Fatihah", Rukus(2, 17), Mushaf.rukusUntil(AyahRef(2, 7), Mushaf.para(1, quran)))
        assertEquals(558, (1..30).sumOf { Mushaf.para(it, quran).count(Mushaf::endsRuku) })
        assertEquals("rukus of Al-Baqarah", 40, Mushaf.rukuOf(286, quran.getValue(2)))
        assertEquals("a ruku ends with its last verse", 1, Mushaf.rukuOf(7, quran.getValue(2)))
        assertEquals(2, Mushaf.rukuOf(8, quran.getValue(2)))
    }

    @Test
    fun `a para runs over its surahs, each with title and opening`() {
        val verses = Mushaf.para(30, quran)
        val running = runningText(verses)
        assertEquals(37, running.headings.size)
        assertEquals(37, running.openings.size)
        verses.forEachIndexed { index, ayah ->
            val start = running.startOf(index)
            assertEquals(index, running.verseAt(start))
            assertEquals(ayah.shown.replace('\n', '\u200B').take(12), running.text.substring(start, minOf(start + 12, start + ayah.shown.length)))
        }
        assertEquals("the title belongs to the surah below it", 40, running.verseAt(running.headings[1].from))
        assertFalse('\n' in running.text)
        val parts = running.parts()
        assertEquals("title, opening and verses of each surah", 37 * 3, parts.size)
        assertEquals(running.text.indices.toList(), parts.flatMap { it.first.toList() })
    }

    @Test
    fun `pages hold fifteen lines and no title stands alone at the foot`() {
        val pages = pagesOf(100, listOf(0, 13, 40, 98)) { first, end -> first until end }
        assertEquals(0 until 13, pages[0].text)
        assertEquals(13 until 28, pages[1].text)
        assertEquals((0 until 100).toList(), pages.flatMap { it.text.toList() })
        assertTrue(pages.all { it.end - it.first in 1..15 })
    }

    @Test
    fun `colours mark what the rule names and nothing that melts into the next letter`() {
        fun letters(text: String, ranges: List<IntRange>) = ranges.map { text[it.first] }
        val ikhlas = quran.getValue(112).joinToString(" ") { it.shown.substringAfter('\n') }
        assertEquals(listOf('د', 'د'), letters(ikhlas, qalqalaIn(ikhlas)))
        val nas = quran.getValue(114)[0].shown.substringAfter('\n')
        assertEquals(listOf('ن'), letters(nas, ghunnaIn(nas)))
        assertTrue(qalqalaIn("قَدۡ تَّبَيَّنَ").isEmpty())
        assertEquals(1, qalqalaIn("قَدۡ اَفۡلَحَ").size)
    }

    @Test
    fun `the same words elsewhere are really the same and not in the verses asked for`() = runBlocking {
        val found = library.sameWords(AyahRef(67, 1), AyahRef(67, 30))
        assertTrue(found.isNotEmpty())
        for (same in found) {
            fun words(ref: AyahRef) = quran.getValue(ref.surah)[ref.ayah - 1].shown.substringAfter('\n').split(" ").map(TextSearch::skeleton).filter(String::isNotBlank)
            val phrase = quran.getValue(67)[same.place.ayah - 1].shown.substringAfter('\n').split(" ")
                .subList(same.from, same.to + 1).map(TextSearch::skeleton).filter(String::isNotBlank)
            assertTrue(phrase.size >= 4)
            assertTrue(same.elsewhere.size in 1..3)
            for (place in same.elsewhere) {
                assertFalse(place.surah == 67)
                assertTrue("$place", (" " + words(place).joinToString(" ") + " ").contains(" " + phrase.joinToString(" ") + " "))
            }
        }
    }

    @Test
    fun `a hadith is cut at its own stops and loses no word`() {
        val text = "قال رسول الله صلى الله عليه وسلم. من أنت؟ قال: فلان. ."
        val parts = sentencesOf(text).map { text.substring(it.first, it.last + 1) }
        assertEquals(listOf("قال رسول الله صلى الله عليه وسلم.", "من أنت؟", "قال: فلان. ."), parts)
        assertEquals(1, sentencesOf("بلا نقطة").size)
        assertTrue(sentencesOf("").isEmpty())
        val some = runBlocking { library.hadiths(library.hadithIndex().books.first().id) }.map { it.ar }.filter(String::isNotBlank)
        fun letters(text: String) = text.filterNot(Char::isWhitespace)
        some.forEach { ar -> assertEquals(letters(ar), sentencesOf(ar).joinToString("") { letters(ar.substring(it.first, it.last + 1)) }) }
    }

    @Test
    fun `rulings for one sex are hidden from the other, and from nobody who has not said`() = runBlocking {
        val (she, he, unsaid) = listOf(Gender.FEMALE, Gender.MALE, null).map { Profile(gender = it) }
        assertEquals(setOf(Section.MASAIL_MEN), hiddenSections(she))
        assertEquals(setOf(Section.MASAIL_WOMEN), hiddenSections(he))
        assertTrue(hiddenSections(unsaid).isEmpty())
        assertTrue(searchablePages(unsaid).containsAll(listOf(Page.MASAIL_MEN, Page.MASAIL_WOMEN)))
        for ((profile, hidden) in listOf(she to Page.MASAIL_MEN, he to Page.MASAIL_WOMEN, he to Page.PERIOD, unsaid to Page.PERIOD)) {
            assertFalse("$hidden", mayOpen(hidden, profile))
            assertFalse("$hidden", hidden in searchablePages(profile))
            assertTrue("$hidden", exploreSections(profile).none { hidden in it.second })
        }
        assertTrue(mayOpen(Page.PERIOD, she))
        val content = library.content()
        val men = library.topics(Section.MASAIL_MEN).first().title[0]
        assertTrue(content.search(men).any { it.section == Section.MASAIL_MEN })
        assertTrue(content.search(men, without = hiddenSections(she)).none { it.section == Section.MASAIL_MEN })
    }

    @Test
    fun `Urdu is known by its letters`() {
        assertTrue(isUrdu("کتاب ایمان کے بیان میں"))
        assertFalse(isUrdu("كتاب الإيمان"))
        assertFalse(isUrdu("Kitab ul Iman"))
        assertFalse(isUrdu("A long English answer that names one book, کتاب ایمان کے, and goes on in English"))
    }

    @Test
    fun `a misspelt word leads to the nearest one that exists`() = runBlocking {
        assertEquals(1, TextSearch.distance("wudu", "wduu", 2))
        assertEquals(3, TextSearch.distance("ab", "abcdefg", 2))
        val content = library.content()
        listOf("travler", "forgivness", "chraity").forEach { wrong ->
            assertTrue(wrong, content.search(wrong).isEmpty())
            val right = content.corrected(wrong)
            assertTrue("$wrong > $right", right != null && content.search(right).isNotEmpty())
        }
        // Known words are left alone, and pure noise is not turned into something else.
        assertEquals(null, content.corrected("namaz"))
        assertEquals(null, content.corrected("xqzwvkjp"))
    }

    @Test
    fun `words sought are marked in every script`() {
        fun marked(text: String, query: String) = placesOf(text, TextSearch.words(query)).map { text.substring(it) }
        assertEquals(listOf("Janazah"), marked("The Janazah prayer", "janaza"))
        assertEquals(listOf("نماز"), marked("پانچ نماز فرض ہیں", "نماز"))
        assertEquals(listOf("ٱلصَّلَوٰةِ"), marked("أَقِيمُوا ٱلصَّلَوٰةِ", "الصلو"))
        assertTrue(placesOf("anything", emptyList()).isEmpty())
    }

    @Test
    fun `the new chapters are found by the words people use`() = runBlocking {
        val content = library.content()
        mapOf(
            "late jamaat rakat missed" to "jamaat_", "jamaat mein der se" to "jamaat_", "sone se pehle tasbeeh" to "sleep_tasbih",
            "khatm quran dua" to "khatm", "isal e sawab" to "esal", "ایصال ثواب" to "esal", "lambi dua" to "long_dua",
        ).forEach { (query, id) -> assertTrue("$query: " + content.search(query, 6).map { it.topic.id }, content.search(query, 6).any { it.topic.id.startsWith(id) }) }
    }
}
