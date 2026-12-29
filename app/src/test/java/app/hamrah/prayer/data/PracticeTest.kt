// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import app.hamrah.prayer.core.time.Prayer
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PracticeTest {
    private val today = LocalDate.of(2027, 1, 10)
    private fun debt(prayer: Prayer, owed: Int, madeUp: Int = 0) = QazaDebt(QazaDebt.idOf("me", prayer), "me", prayer, owed, madeUp, updatedAt = Instant.EPOCH)
    private fun part(surah: Int, from: Int, to: Int, step: Int = 0, due: LocalDate = today) =
        HifzPart("$surah:$from", "me", surah, from, to, today, due, step, updatedAt = Instant.EPOCH)

    @Test
    fun `days and shares of what was missed`() {
        assertEquals(365, QazaPlan.days(LocalDate.of(2023, 1, 1), LocalDate.of(2024, 1, 1)))
        assertEquals("seven days of every thirty without a prayer", 300 - 70, QazaPlan.days(LocalDate.of(2023, 1, 1), LocalDate.of(2023, 10, 28), without = 7))
        assertEquals("the end before the beginning", 0, QazaPlan.days(today, today.minusDays(3)))
        assertEquals("rounded up", 26, QazaPlan.missed(101, MissedShare.SOME))
        assertEquals(101, QazaPlan.missed(101, MissedShare.ALL))
        assertEquals(0, QazaPlan.missed(101, MissedShare.NONE))
        assertEquals(listOf(Prayer.FAJR, Prayer.ZUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA, Prayer.WITR), QazaPlan.prayers)
    }

    @Test
    fun `making up, taking back and the count of a day`() {
        val two = debt(Prayer.FAJR, 10).plus(1, today).plus(1, today)
        assertEquals(8, two.left)
        assertEquals(2, two.on(today))
        assertEquals("a new day begins at nothing", 0, two.on(today.plusDays(1)))
        assertEquals(1, two.plus(1, today.plusDays(1)).on(today.plusDays(1)))
        assertEquals(1, two.plus(-1, today).on(today))
        assertEquals("never more than owed", 0, debt(Prayer.FAJR, 1, 1).plus(1, today).left)
        assertEquals("never fewer than none", 0, debt(Prayer.FAJR, 5).plus(-1, today).madeUp)
    }

    @Test
    fun `the end of the plan and the prayer that comes next`() {
        assertEquals("the last one on the same day", today, QazaPlan.end(5, 5, today))
        assertEquals(today.plusDays(1), QazaPlan.end(6, 5, today))
        assertNull(QazaPlan.end(0, 5, today))
        assertEquals(Prayer.ASR, QazaPlan.next(listOf(debt(Prayer.FAJR, 5), debt(Prayer.ASR, 9, 1), debt(Prayer.ISHA, 3)))!!.prayer)
        assertEquals("of equal ones the first of the day", Prayer.FAJR, QazaPlan.next(listOf(debt(Prayer.ISHA, 5), debt(Prayer.FAJR, 5)))!!.prayer)
        assertNull(QazaPlan.next(listOf(debt(Prayer.FAJR, 5, 5))))
    }

    @Test
    fun `pauses grow while it goes well, and begin anew when it is forgotten`() {
        var part = part(112, 1, 4)
        var day = today
        val pauses = (1..9).map {
            part = Hifz.reviewed(part, HifzGrade.WELL, day)
            (part.dueOn.toEpochDay() - day.toEpochDay()).toInt().also { day = part.dueOn }
        }
        assertEquals(listOf(1, 3, 7, 14, 30, 60, 90, 90, 90), pauses)
        assertTrue(Hifz.isFirm(part))
        val slip = Hifz.reviewed(part, HifzGrade.MISTAKES, day)
        assertEquals("one step back", day.plusDays(60), slip.dueOn)
        val gone = Hifz.reviewed(part, HifzGrade.FORGOTTEN, day)
        assertEquals(day.plusDays(1), gone.dueOn)
        assertFalse(Hifz.isFirm(gone))
        assertEquals(11, Hifz.reviewed(gone, HifzGrade.WELL, day.plusDays(1)).reviews)
    }

    @Test
    fun `going over it early does not lengthen the pause`() {
        val part = part(112, 1, 4, step = 3, due = today.plusDays(5))
        assertEquals(3, Hifz.reviewed(part, HifzGrade.WELL, today).step)
    }

    @Test
    fun `pieces cover every verse once`() {
        assertEquals(listOf(1..3, 4..6, 7..8), Hifz.pieces(1, 8, 3))
        assertEquals("a single verse is not left over", listOf(1..3, 4..7), Hifz.pieces(1, 7, 3))
        assertEquals(listOf(5..5), Hifz.pieces(5, 5, 3))
        assertEquals((1..4).map { it..it }, Hifz.pieces(1, 4, 1))
        for (size in 1..20) for (to in 1..60) assertEquals((1..to).toList(), Hifz.pieces(1, to, size).flatten())
    }

    @Test
    fun `what is due, longest waiting first, and different verses`() {
        val all = listOf(part(2, 1, 5), part(1, 1, 7, due = today.minusDays(2)), part(3, 1, 4, due = today.plusDays(1)))
        assertEquals(listOf(1, 2), Hifz.due(all, today).map { it.surah })
        assertEquals("parts may overlap", 10, Hifz.verses(listOf(part(2, 1, 5), part(2, 4, 8), part(3, 1, 2))))
    }
}
