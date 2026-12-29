// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.assistant

import app.hamrah.prayer.data.Span
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionsTest {
    private val friday = LocalDate.of(2026, 12, 25)
    private fun ask(text: String) = Questions.parse(text, friday, LocalDate.of(2026, 12, 1))

    @Test
    fun `prayers of this week in four languages`() {
        for (text in listOf("How many prayers did I log this week?", "اس ہفتے کتنی نمازیں؟", "Is haftay kitni namazein?", "كم صلاة هذا الأسبوع؟")) {
            val question = ask(text)
            assertEquals(text, Subject.PRAYERS, question.subject)
            assertEquals(text, Span.WEEK, question.span)
            assertEquals(text, LocalDate.of(2026, 12, 21) to friday, question.from to question.to)
            assertTrue(text, question.counts)
        }
    }

    @Test
    fun `where to edit yesterday's fast`() {
        for (text in listOf("Where do I edit yesterday's fast?", "کل کا روزہ کہاں بدلوں؟", "Kal ka roza kahan badloon?", "أين أعدّل صيام أمس؟")) {
            assertEquals(text, Subject.FASTS, ask(text).subject)
            assertTrue(text, ask(text).wantsPlace)
        }
        val question = ask("Did I fast yesterday?")
        assertEquals(friday.minusDays(1) to friday.minusDays(1), question.from to question.to)
    }

    @Test
    fun `the other examples on the page`() {
        for (text in listOf("How long is my streak?", "میرا تسلسل کتنا ہے؟", "Mera tasalsul kitna hai?", "كم طول تتابعي؟")) assertEquals(text, Subject.STREAK, ask(text).subject)
        for (text in listOf("What is the next prayer time?", "اگلی نماز کا وقت؟", "Agli namaz ka waqt?", "ما وقت الصلاة التالية؟")) assertEquals(text, Subject.TIMES, ask(text).subject)
    }

    @Test
    fun `a time of something else is no prayer time`() {
        for (text in listOf("Mera naam aur age kya hai aur birthday kab hai", "When is the next solar eclipse", "میری سالگرہ کب ہے")) assertEquals(text, Subject.OTHER, ask(text).subject)
        for (text in listOf("Asr kab hai", "iftar ka waqt kya hai", "مغرب کی اذان کب ہے")) assertEquals(text, Subject.TIMES, ask(text).subject)
    }

    @Test
    fun `a question of religion is not answered with a number`() {
        for (text in listOf("What are the steps of wudu", "What breaks the fast?", "Roza kin cheezon se toot jata hai", "Is qaza prayed with sunnah")) {
            assertFalse(text, ask(text).counts)
        }
    }

    @Test
    fun `the private topic is recognised in every spelling`() {
        for (text in listOf("When is my period?", "haiz ke ayyam kitne", "حیض کے مسائل", "ماہواری کب", "متى تبدأ الدورة", "PERIODS this month")) {
            assertEquals(text, Subject.PRIVATE, ask(text).subject)
            assertTrue(text, Questions.isPrivate(text))
        }
        assertFalse(Questions.isPrivate("How many prayers this week?"))
    }

    @Test
    fun `addresses and numbers are taken out, verses and dates stay`() {
        assertEquals("write to [email] or [number]", Questions.redact("write to someone@example.com or +92 300 0000000"))
        assertEquals("[number]", Questions.redact("03000000000"))
        assertEquals("[name] and [name]", Questions.redact("Amina and بلال", listOf("Amina Khan", "بلال")))
        assertEquals("a part of a word is no name", "the alarm rang", Questions.redact("the alarm rang", listOf("Lar")))
        for (text in listOf("Ayah 2:255", "40 days", "in 2027")) assertEquals(text, Questions.redact(text))
    }
}