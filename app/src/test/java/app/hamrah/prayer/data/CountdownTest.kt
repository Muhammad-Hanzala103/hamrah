// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CountdownTest {
    private val christmas = LocalDate.of(2026, 12, 25)

    @Test
    fun `units across the new year`() {
        val end = LocalDate.of(2028, 4, 12)
        assertEquals(Countdown(0, 0, 474), Countdown.of(christmas, end, CountUnit.DAYS))
        assertEquals(Countdown(0, 15, 18), Countdown.of(christmas, end, CountUnit.MONTHS))
        assertEquals(Countdown(1, 3, 18), Countdown.of(christmas, end, CountUnit.YEARS))
    }

    @Test
    fun `nothing is left on the day and after it`() {
        for (unit in CountUnit.entries) {
            assertEquals(Countdown(0, 0, 0), Countdown.of(christmas, christmas, unit))
            assertEquals(Countdown(0, 0, 0), Countdown.of(christmas, christmas.minusDays(3), unit))
        }
    }

    @Test
    fun `the end of a short month is not skipped`() {
        assertEquals(Countdown(0, 1, 0), Countdown.of(LocalDate.of(2027, 1, 28), LocalDate.of(2027, 2, 28), CountUnit.MONTHS))
        assertEquals(Countdown(0, 0, 28), Countdown.of(LocalDate.of(2027, 1, 31), LocalDate.of(2027, 2, 28), CountUnit.MONTHS))
    }

    @Test
    fun `the next mark lies ahead`() {
        val birthday = LocalDate.of(2027, 4, 12) // 108 days away.
        assertEquals(100 to LocalDate.of(2027, 1, 2), Countdown.nextMark(christmas, birthday))
        assertEquals(50 to LocalDate.of(2027, 2, 21), Countdown.nextMark(LocalDate.of(2027, 1, 2), birthday))
        assertNull(Countdown.nextMark(birthday.minusDays(1), birthday))
    }
}