// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import app.hamrah.prayer.core.time.IslamicDay
import java.io.File
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Checks the real texts and the search over them. */
class ContentTest {
    /** Deletes the prepared books afterwards: 60 MB for every run. */
    @get:Rule
    val folder = TemporaryFolder()
    private val library = Library({ File("src/main/assets/$it").inputStream() })

    @Test
    fun `every text is complete in all four languages and every verse exists`() = runTest {
        for (section in Section.entries) {
            val topics = library.topics(section)
            assertTrue("$section is empty", topics.isNotEmpty())
            assertEquals("$section", topics.size, topics.distinctBy { it.id }.size)
            for (topic in topics) {
                val name = "$section ${topic.id}"
                assertTrue(name, topic.points.isNotEmpty())
                for (texts in topic.entries.map { it.texts } + listOf(topic.title)) {
                    assertTrue("$name $texts", texts.size == TextLanguage.entries.size && texts.all(String::isNotBlank))
                    assertTrue("$name: Latin or Urdu letters in the Arabic: $texts", texts[3].none { it in 'a'..'z' || it in "یکہھےںگچپٹڈڑۃ" })
                    assertTrue("$name: Urdu letters in Roman text: $texts", texts[2].none { it in '\u0600'..'\u06FF' })
                }
                for (point in topic.entries) library.arabicOf(point)?.let { assertTrue(name, it.isNotBlank()) }
                for (video in listOfNotNull(topic.video, topic.videoEn)) assertTrue(name, Regex("[A-Za-z0-9_-]{11}").matches(video))
                assertTrue("$name: one video for both languages", topic.video == null || topic.video != topic.videoEn)
            }
        }
    }

    @Test
    fun `six kalimas with vowel signs`() = runTest {
        val kalimas = library.topics(Section.KALIMAS)
        assertEquals(6, kalimas.size)
        for (kalima in kalimas) {
            val arabic = kalima.entries.mapNotNull { it.arabic }.joinToString(" ")
            assertTrue(kalima.id, arabic.isNotEmpty())
            for (word in arabic.split(" ")) assertTrue(word, word.any { it in '\u064B'..'\u0657' || it == '\u0670' })
        }
    }

    @Test
    fun `the forty Rabbana duas all contain Rabbana`() = runTest {
        val duas = library.topics(Section.DUAS).single { it.id == "rabbana" }.entries.filter { it.arabic != null }
        for (dua in duas) {
            val plain = TextSearch.normal(library.arabicOf(dua).orEmpty())
            assertTrue(dua.arabic, TextSearch.normal("ربنا") in plain)
        }
        val numbers = duas.flatMap { dua -> Regex("\\d+").findAll(dua.texts.first().substringBefore(".")).map { it.value.toInt() }.toList().let { (it.first()..it.last()) } }
        assertEquals((1..40).toList(), numbers)
    }

    @Test
    fun `names are complete`() = runTest {
        assertEquals(99, library.topics(Section.NAMES_ALLAH).sumOf { it.points.size })
        assertTrue(library.topics(Section.NAMES_PROPHET).sumOf { it.points.size } >= 30)
    }

    @Test
    fun `every special day of the calendar is explained`() = runTest {
        assertEquals(IslamicDay.entries.map { it.name }.toSet(), library.topics(Section.DAYS).map { it.id }.toSet())
    }

    @Test
    fun `questions in three languages find their topic`() = runTest {
        val index = library.content()
        val questions = mapOf(
            "Witr" to "witr", "Dua e Qunoot" to "qun", "دعائے قنوت" to "قنوت", "Badr" to "badr", "بدر" to "بدر",
            "What breaks wudu" to "wudu", "وضو توڑنے والی چیزیں" to "وضو", "Safar ki namaz" to "safar",
            "Itikaf ka waqt" to "itikaf", "اعتکاف" to "اعتکاف", "What breaks the fast" to "fast",
            "سفر کی نماز" to "سفر", "نواقض الوضوء" to "وضوء", "ما هي أحكام صلاة المسافر" to "المسافر", "Janazah" to "janaz", "Zakat" to "zakat", "sone ki dua" to "dua",
        )
        for ((question, expected) in questions) {
            val hits = index.search(question)
            assertTrue(question, hits.isNotEmpty())
            val best = hits.take(3).joinToString(" ") { hit -> (hit.topic.title + hit.point.texts).joinToString(" ") }
            assertTrue("$question: $best", TextSearch.normal(expected) in TextSearch.normal(best))
        }
        assertTrue(index.search("xyzzy").isEmpty())
        assertTrue(index.search("ka ki").isEmpty())
    }

    @Test
    fun `spelling differences between keyboards do not matter`() {
        assertEquals(TextSearch.normal("كِتَابٌ"), TextSearch.normal("کتاب"))
        assertEquals(TextSearch.normal("رحمة"), TextSearch.normal("رحمۃ"))
        assertEquals(TextSearch.normal("janaza rozay azaan wuzu"), TextSearch.normal("Janazah roze azan wudu"))
        assertEquals(listOf("wudu", "breaks"), TextSearch.words("What breaks wudu?").sortedDescending())
    }

    @Test
    fun `recited words lead to their verses`() = runTest {
        assertEquals(listOf(AyahRef(112, 1)), library.versesLike("قل هو الله احد").map { AyahRef(it.surah, it.number) })
        val ikhlas = library.versesLike("قل هو الله احد الله الصمد لم يلد ولم يولد ولم يكن له كفوا احد")
        assertTrue(ikhlas.isNotEmpty() && ikhlas.all { it.surah == 112 })
        val fatiha = library.versesLike("الحمد لله رب العالمين الرحمن الرحيم مالك يوم الدين اياك نعبد واياك نستعين")
        assertEquals(1, fatiha.first().surah)
        assertEquals(listOf(AyahRef(2, 255)), library.versesLike(
            "الله لا اله الا هو الحي القيوم لا تاخذه سنة ولا نوم له ما في السماوات وما في الارض من ذا الذي يشفع عنده الا باذنه",
        ).map { AyahRef(it.surah, it.number) })
        assertTrue(library.versesLike("").isEmpty())
    }

    @Test
    fun `quran and hadith are searched in full`() = runTest(timeout = 4.minutes) { // Prepares every book first.
        assertTrue(library.searchQuran("صبر").isNotEmpty())
        assertTrue(HadithStore({ File("src/main/assets/$it").inputStream() }, folder.newFolder()).run { search("miswak").toList().last().isNotEmpty() || search("siwak").toList().last().isNotEmpty() })
    }

    @Test
    fun `questions about other things find no ruling`() = runTest {
        val index = library.content()
        assertTrue(index.search("Why do leaves turn yellow in autumn", whole = true).isEmpty())
        for (question in listOf("How many goats for aqiqah of a boy", "khatna kis umar mein", "zakat on camels", "What breaks wudu")) {
            assertTrue(question, index.search(question, whole = true).isNotEmpty())
        }
    }
}
