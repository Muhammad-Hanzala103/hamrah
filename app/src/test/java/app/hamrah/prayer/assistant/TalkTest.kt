// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.assistant

import java.time.LocalDate
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TalkTest {
    private class Memory(var kept: List<ChatLine> = emptyList()) : History {
        override fun recall() = kept
        override fun remember(talk: List<ChatLine>) { kept = talk }
        override fun forget() { kept = emptyList() }
    }

    private class Fake(val answer: suspend (String) -> ChatLine = { ChatLine(false, "answer to $it") }) : Answers {
        override suspend fun inApp(text: String) = ChatLine(false, "found", found = listOf(Found(FoundKind.QURAN, "2:255", link = "QURAN|2:255")))
        override suspend fun byRafiq(text: String, before: List<ChatLine>) = answer(text)
        override fun notice(stop: Stop) = stop.name
    }

    private fun TestScope.talk(memory: Memory = Memory()) = Talk(memory, backgroundScope, 70.seconds) { 5 }

    @Test
    fun `a search and a question answer in the same conversation`() = runTest {
        val memory = Memory()
        val talk = talk(memory)
        assertTrue(talk.submit(QueryMode.APP, " ayat ", Fake()))
        runCurrent()
        assertTrue(talk.submit(QueryMode.RAFIQ, "ayat", Fake()))
        runCurrent()
        assertEquals(listOf("ayat", "found", "ayat", "answer to ayat"), talk.lines.value.map { it.text })
        assertEquals("QURAN|2:255", talk.lines.value[1].found.single().link)
        assertEquals(4, talk.lines.value.distinctBy { it.id }.size)
        assertEquals(talk.lines.value, memory.kept)
        assertNull(talk.open.value)
    }

    @Test
    fun `nothing is sent twice while a question is open`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val talk = talk()
        assertTrue(talk.submit(QueryMode.RAFIQ, "one", Fake { gate.await(); ChatLine(false, "late") }))
        runCurrent()
        assertEquals("one", talk.open.value)
        assertFalse(talk.submit(QueryMode.RAFIQ, "two", Fake()))
        assertFalse(talk.submit(QueryMode.RAFIQ, "  ", Fake()))
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf("one", "late"), talk.lines.value.map { it.text })
    }

    @Test
    fun `cancel, time limit and failure each end with a retry`() = runTest {
        val talk = talk()
        talk.submit(QueryMode.RAFIQ, "one", Fake { awaitCancellation() })
        runCurrent()
        talk.cancel()
        runCurrent()
        talk.submit(QueryMode.RAFIQ, "two", Fake { awaitCancellation() })
        advanceTimeBy(71_000)
        talk.submit(QueryMode.RAFIQ, "three", Fake { error("broken") })
        runCurrent()
        assertEquals(listOf("one", "CANCELLED", "two", "TIMEOUT", "three", "FAILED"), talk.lines.value.map { it.text })
        assertEquals(listOf("one", "two", "three"), talk.lines.value.mapNotNull { it.retry })
        assertNull(talk.open.value)

        assertTrue(talk.retry(talk.lines.value[1], Fake()))
        runCurrent()
        assertEquals(listOf("two", "TIMEOUT", "three", "FAILED", "one", "answer to one"), talk.lines.value.map { it.text })
    }

    @Test
    fun `lines can be deleted one by one and altogether`() = runTest {
        val memory = Memory(listOf(ChatLine(true, "a"), ChatLine(false, "1"), ChatLine(true, "b"), ChatLine(false, "2")))
        val talk = talk(memory)
        assertEquals(4, talk.lines.value.distinctBy { it.id }.size)
        talk.delete(talk.lines.value[0])
        assertEquals(listOf("b", "2"), memory.kept.map { it.text })
        talk.delete(talk.lines.value[1])
        assertEquals(listOf("b"), memory.kept.map { it.text })
        talk.clear()
        assertTrue(memory.kept.isEmpty() && talk.lines.value.isEmpty())
    }

    @Test
    fun `only what went online goes along, never a record or the private topic`() {
        val lines = listOf(
            ChatLine(true, "How many prayers this week?"), ChatLine(false, "31 of 35"),
            ChatLine(true, "haiz"), ChatLine(false, "x", online = true),
            ChatLine(true, "What is witr?"), ChatLine(false, "A prayer", online = true),
        )
        assertEquals(listOf("What is witr?", "A prayer"), Talk.context(lines).map { it.text })
    }

    @Test
    fun `days in four scripts`() {
        val today = LocalDate.of(2026, 12, 26)
        val twelfth = LocalDate.of(2026, 12, 12)
        for (text in listOf("12 December", "december 12th", "12 Dec 2026", "2026-12-12", "12/12/2026", "12.12.26", "12 دسمبر", "۱۲ دسمبر", "12 ديسمبر", "12 disambar ko kitni namazein")) {
            assertEquals(text, twelfth, SaidDate.find(text, today))
        }
        assertEquals(LocalDate.of(2025, 12, 31), SaidDate.find("31 december", today))
        assertEquals(today.minusDays(1), SaidDate.find("kal ki namaz", today))
        assertEquals(today.minusDays(2), SaidDate.find("پرسوں", today))
        for (text in listOf("31/02/2026", "may I pray", "Badr", "2:255")) assertNull(text, SaidDate.find(text, today))
        val question = Questions.parse("12 December ko kitni namazein parhi", today, null)
        assertEquals(twelfth to twelfth, question.from to question.to)
        assertTrue(question.counts)
    }
}