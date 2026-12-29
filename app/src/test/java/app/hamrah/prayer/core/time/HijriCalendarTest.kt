// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.core.time

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HijriCalendarTest {
    private val offset = HijriCalendar.PAKISTAN_OFFSET_DAYS

    @Test
    fun `every day leads to its Hijri date and back`() {
        for (moved in -2..2) {
            generateSequence(LocalDate.of(2024, 1, 1)) { it.plusDays(1) }.takeWhile { it.year < 2060 }.forEach { day ->
                assertEquals(day, HijriCalendar.dateOf(HijriCalendar.of(day, moved), moved))
            }
        }
    }

    @Test
    fun `months follow one another and the year turns after the twelfth`() {
        var day = LocalDate.of(2026, 1, 1)
        repeat(3_000) {
            val today = HijriCalendar.of(day, offset)
            val next = HijriCalendar.of(day.plusDays(1), offset)
            when {
                next.day != 1 -> assertEquals(today.copy(day = today.day + 1), next)
                today.month == 12 -> assertEquals(HijriDate(today.year + 1, 1, 1), next)
                else -> assertEquals(HijriDate(today.year, today.month + 1, 1), next)
            }
            if (next.day == 1) assertEquals(HijriCalendar.monthLength(today.year, today.month), today.day)
            day = day.plusDays(1)
        }
    }

    @Test
    fun `turning pages crosses the new year in both directions`() {
        assertEquals(HijriDate(1449, 1, 5), HijriCalendar.plusMonths(HijriDate(1448, 12, 5), 1))
        assertEquals(HijriDate(1447, 12, 5), HijriCalendar.plusMonths(HijriDate(1448, 1, 5), -1))
        assertEquals(HijriDate(1449, 7, 1), HijriCalendar.plusMonths(HijriDate(1448, 7, 1), 12))
    }

    @Test
    fun `a thirtieth that does not exist becomes the last day`() {
        val year = (1448..1460).first { HijriCalendar.monthLength(it, 9) == 29 }
        val last = HijriCalendar.dateOf(HijriDate(year, 9, 30), offset)
        assertEquals(HijriDate(year, 9, 29), HijriCalendar.of(last, offset))
        assertEquals(29, HijriCalendar.ramadan(last, offset).size)
    }

    @Test
    fun `a month under way counts as now and not as the next one`() {
        val first = HijriCalendar.dateOf(HijriDate(1448, 9, 1), offset)
        for (day in listOf(first, first.plusDays(12), first.plusDays(HijriCalendar.monthLength(1448, 9) - 1L))) {
            val ramadan = HijriCalendar.next(IslamicDay.RAMADAN_BEGINS, day, offset)
            assertEquals(first, ramadan.start)
            assertTrue(ramadan.isRunning(day))
            assertEquals(0, ramadan.daysLeft(day))
            assertEquals(ramadan, HijriCalendar.upcoming(day, offset).first { it.day == IslamicDay.RAMADAN_BEGINS })
        }
        val after = first.plusDays(HijriCalendar.monthLength(1448, 9).toLong())
        assertEquals(1449, HijriCalendar.of(HijriCalendar.next(IslamicDay.RAMADAN_BEGINS, after, offset).start, offset).year)
        assertEquals(IslamicDay.EID_UL_FITR, HijriCalendar.upcoming(after, offset).first().day)
    }

    @Test
    fun `the new year is next on the last evening of the old one`() {
        val new = HijriCalendar.dateOf(HijriDate(1449, 1, 1), offset)
        val coming = HijriCalendar.next(IslamicDay.NEW_YEAR, new.minusDays(1), offset)
        assertEquals(new, coming.start)
        assertEquals(1, coming.daysLeft(new.minusDays(1)))
        assertFalse(coming.isRunning(new.minusDays(1)))
        assertTrue(HijriCalendar.next(IslamicDay.NEW_YEAR, new, offset).isRunning(new))
    }

    @Test
    fun `days left and months left name the same day`() {
        val today = LocalDate.of(2026, 1, 31)
        for (coming in HijriCalendar.upcoming(today, offset)) {
            assertEquals(maxOf(coming.start, today), today.plusDays(coming.daysLeft(today).toLong()))
            val (months, days) = coming.monthsLeft(today)
            if (coming.start > today) assertEquals(coming.start, today.plusMonths(months.toLong()).plusDays(days.toLong()))
            assertTrue(days in 0..31)
        }
    }

    @Test
    fun `an announcement moves every date by the same day`() {
        val today = LocalDate.of(2026, 12, 26)
        val usual = HijriCalendar.next(IslamicDay.SHAB_E_BARAT, today, -1).start
        assertEquals(usual.minusDays(1), HijriCalendar.next(IslamicDay.SHAB_E_BARAT, today, 0).start)
        assertEquals(usual.plusDays(1), HijriCalendar.next(IslamicDay.SHAB_E_BARAT, today, -2).start)
    }

    @Test
    fun `between twenty and sixty different days, uncertain nights marked`() {
        assertTrue(IslamicDay.entries.size in 20..60)
        assertEquals(IslamicDay.entries.size, HijriCalendar.upcoming(LocalDate.of(2026, 12, 26), offset).size)
        assertEquals(listOf(21, 23, 25, 27, 29), IslamicDay.LAYLAT_UL_QADR.marked)
        assertEquals(Surety.REPORTED, IslamicDay.LAYLAT_UL_QADR.surety)
        assertTrue(IslamicDay.SHAB_E_BARAT.night)
        for (night in IslamicDay.LAYLAT_UL_QADR.marked) assertTrue(IslamicDay.LAYLAT_UL_QADR in HijriCalendar.specialDays(HijriDate(1448, 9, night)))
        assertFalse(IslamicDay.LAYLAT_UL_QADR in HijriCalendar.specialDays(HijriDate(1448, 9, 22)))
        for (day in IslamicDay.entries) assertTrue(day.name, day.marked.first() == day.day && day.marked.last() <= day.last)
        // What is kept every year stands before what happened once.
        assertEquals(IslamicDay.LAYLAT_UL_QADR, HijriCalendar.specialDay(HijriDate(1448, 9, 27)))
    }

    @Test
    fun `history runs from the Hijrah to our days`() {
        val years = HijriCalendar.history.map { it.year!! }
        assertEquals(years.sorted(), years)
        assertEquals(IslamicDay.PAKISTAN, HijriCalendar.history.last())
    }

    @Test
    fun `the table reaches as far as the picker of days`() {
        for (day in listOf(HijriCalendar.FIRST, HijriCalendar.LAST)) for (moved in -2..2) {
            assertEquals(day, HijriCalendar.dateOf(HijriCalendar.of(day, moved), moved))
            HijriCalendar.upcoming(day, moved)
        }
    }

    @Test
    fun `a year holds every day once, in order`() {
        for (year in 1447..1450) {
            val all = HijriCalendar.year(year, offset)
            assertEquals(IslamicDay.entries.toSet(), all.map { it.day }.toSet())
            assertEquals(IslamicDay.entries.size, all.size)
            assertEquals(all.map { it.start }.sorted(), all.map { it.start })
            for (at in all) assertEquals(year, HijriCalendar.of(at.start, offset).year)
        }
        for (year in listOf(HijriCalendar.YEARS.first, HijriCalendar.YEARS.last)) assertEquals(IslamicDay.entries.size, HijriCalendar.year(year, offset).size)
    }

    @Test
    fun `what is over is counted back from its last day`() {
        val today = LocalDate.of(2026, 12, 26)
        val year = HijriCalendar.of(today, offset).year
        for (at in HijriCalendar.year(year, offset)) {
            val (months, days) = at.monthsAgo(today)
            if (at.isOver(today)) {
                assertEquals(today, at.end.plusDays(at.daysAgo(today).toLong()))
                assertEquals(today, at.end.plusMonths(months.toLong()).plusDays(days.toLong()))
            } else {
                assertEquals(0, at.daysAgo(today))
                assertTrue(at.isRunning(today) || at.daysLeft(today) > 0)
            }
        }
    }

    @Test
    fun `an anniversary keeps its Hijri day`() {
        val first = LocalDate.of(2024, 3, 20)
        val day = HijriCalendar.of(first, offset)
        val next = HijriCalendar.anniversary(first, LocalDate.of(2026, 12, 26), offset)
        assertEquals(day.month to day.day, HijriCalendar.of(next, offset).let { it.month to it.day })
        assertTrue(next >= LocalDate.of(2026, 12, 26) && next < LocalDate.of(2027, 12, 26))
        assertEquals(next, HijriCalendar.anniversary(first, next, offset))
        // On the very first day the year has only begun.
        assertEquals(day.year + 1, HijriCalendar.of(HijriCalendar.anniversary(first, first, offset), offset).year)
    }

    @Test
    fun `a Ramadan of any year has all its fasts`() {
        val today = LocalDate.of(2026, 12, 26)
        assertEquals(HijriCalendar.ramadan(today, offset), HijriCalendar.ramadanOf(HijriCalendar.of(HijriCalendar.ramadan(today, offset).first(), offset).year, offset))
        for (year in 1440..1460) assertTrue(HijriCalendar.ramadanOf(year, offset).let { it.size in 29..30 && it.all { day -> HijriCalendar.of(day, offset).month == 9 } })
    }
}
