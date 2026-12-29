// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import app.hamrah.prayer.core.time.IslamicDay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GiftsTest {
    private val zone: ZoneId = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 27)
    private val now = Instant.parse("2026-12-27T12:00:00Z")
    private val amina = Person("amina")
    private val bilal = Person("bilal")
    private val gift = Gift("g", bilal.id, amina.id, "Surprise", "", "", now.plusSeconds(3_600), now)

    private val born = mapOf(amina to LocalDate.of(1990, 4, 12))

    /** Quiet from 22:00 to 06:00. */
    private fun quiet(minute: Int) = minute >= 22 * 60 || minute < 6 * 60

    @Test
    fun `names that this version does not know fall back`() {
        val odd = gift.copy(occasion = "LATER", wrap = "LATER", effect = "LATER")
        assertEquals(null, odd.occasionOrNull)
        assertEquals(GiftWrap.GREEN to GiftEffect.STARS, odd.wrapping to odd.opening)
        assertEquals(GiftWrap.ROSE, gift.copy(wrap = "ROSE").wrapping)
    }

    @Test
    fun `a complete surprise is not announced before its time`() {
        val secret = gift.copy(title = "", secret = true)
        assertTrue(gift.isAnnounced(now))
        assertFalse(secret.isAnnounced(now))
        assertTrue(secret.isAnnounced(secret.unlockAt))
    }

    @Test
    fun `an answer goes back and opens at once`() {
        val answer = answerTo(gift, "a", "🤲", " JazakAllah ", now)
        assertEquals(listOf(amina.id, bilal.id, "g", "JazakAllah"), listOf(answer.fromId, answer.toId, answer.replyTo, answer.message))
        assertTrue(answer.isAnswer && !answer.isDraft && !answer.canChange(now) && !gift.isAnswer)
    }

    @Test
    fun `good days lie ahead, the nearest first`() {
        for (start in 0L until 720L step 9L) {
            val day = today.plusDays(start)
            val days = giftDays(born, day, 0)
            assertEquals(setOf(null, IslamicDay.RAMADAN_BEGINS, IslamicDay.EID_UL_FITR, IslamicDay.EID_UL_ADHA), days.map { it.day }.toSet())
            assertTrue("$day: $days", days.all { it.date >= day && it.date < day.plusDays(367) })
            assertEquals(days.sortedBy { it.date }, days)
        }
        assertEquals(LocalDate.of(2027, 1, 1), nextFriday(today))
        assertEquals(LocalDate.of(2027, 1, 8), nextFriday(LocalDate.of(2027, 1, 1)))
    }

    @Test
    fun `a birthday belongs to one person, and only a gift for them prepares it`() {
        val day = giftDays(born, today, 0).first { it.person == amina }
        val giftChoices = GiftChoices(tellOpening = false)
        fun keys(vararg gifts: Gift) = giftNotices(bilal, gifts.toList(), listOf(day), giftChoices, zone, ::quiet).map { it.key }
        val forIt = gift.copy(unlockAt = day.date.atStartOfDay(zone).toInstant())
        assertEquals(LocalDate.of(2027, 4, 12), day.date)
        assertEquals(listOf("prepare:BIRTHDAY:amina:2027-04-12"), keys())
        assertEquals(1, keys(forIt.copy(toId = "sara")).size)
        assertTrue(keys(forIt).isEmpty())
    }

    @Test
    fun `a message waits for the end of the quiet time`() {
        assertEquals(now, afterQuiet(now, zone, ::quiet))
        assertEquals(Instant.parse("2026-12-28T06:00:00Z"), afterQuiet(Instant.parse("2026-12-27T23:58:00Z"), zone, ::quiet))
        // If it is always quiet there is nothing to wait for.
        assertEquals(now, afterQuiet(now, zone) { true })
    }

    @Test
    fun `only the receiver is told, and a prepared day is not mentioned`() {
        val day = GiftDay(Occasion.EID, LocalDate.of(2027, 3, 10), IslamicDay.EID_UL_FITR)
        fun keys(owner: Person, gifts: List<Gift>, choices: GiftChoices = GiftChoices()) = giftNotices(owner, gifts, listOf(day), choices, zone, ::quiet).map { it.key }
        assertEquals(listOf("opens:g", "prepare:EID::2027-03-10"), keys(amina, listOf(gift)))
        assertEquals(listOf("prepare:EID::2027-03-10"), keys(bilal, listOf(gift, gift.copy(id = "d", deleted = true))))
        assertEquals(emptyList<String>(), keys(bilal, listOf(gift.copy(unlockAt = Instant.parse("2027-03-10T00:00:00Z")))))
        assertEquals(emptyList<String>(), keys(amina, listOf(gift), GiftChoices(tellOpening = false, prepareDays = 0)))
        assertEquals(listOf("answer:a"), keys(bilal, listOf(answerTo(gift, "a", "⭐", "", now)), GiftChoices(prepareDays = 0)))
        assertEquals(Instant.parse("2027-03-03T10:00:00Z"), giftNotices(amina, emptyList(), listOf(day), GiftChoices(), zone, ::quiet).single().at)
    }
}
