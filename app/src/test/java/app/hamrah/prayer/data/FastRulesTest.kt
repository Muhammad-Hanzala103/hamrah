// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import app.hamrah.prayer.core.time.HijriDate
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FastRulesTest {
    // 20 February 2027 lies in Ramadan 1448, whatever the moon does.
    private val day = LocalDate.of(2027, 2, 20)

    private fun fast(date: LocalDate?, kind: FastKind, count: Int = 1) =
        Fast("$date", "me", date, kind, count, Instant.EPOCH)

    @Test
    fun `made up fasts are taken off what is owed`() {
        val fasts = listOf(
            fast(null, FastKind.MISSED, 10), fast(day, FastKind.MISSED), fast(day.plusDays(1), FastKind.RAMADAN),
            fast(day.plusDays(60), FastKind.QAZA), fast(day.plusDays(61), FastKind.QAZA), fast(day.plusDays(62), FastKind.NAFL),
        )
        assertEquals(9, FastRules.due(fasts))
        assertEquals(0, FastRules.due(listOf(fast(day, FastKind.QAZA))))
    }

    @Test
    fun `an excused fast is owed like a missed one`() =
        assertEquals(2, FastRules.due(listOf(fast(day, FastKind.EXCUSED), fast(day.plusDays(1), FastKind.MISSED))))

    @Test
    fun `no fast on the five forbidden days`() {
        for (date in listOf(HijriDate(1448, 10, 1)) + (10..13).map { HijriDate(1448, 12, it) }) {
            assertTrue("$date", FastRules.isForbidden(date))
        }
        for (date in listOf(HijriDate(1448, 10, 2), HijriDate(1448, 12, 9), HijriDate(1448, 12, 14), HijriDate(1448, 1, 10))) {
            assertFalse("$date", FastRules.isForbidden(date))
        }
    }

    @Test
    fun `open days of Ramadan are listed, and nobody calls them missed`() {
        val all = FastRules.pending(emptyList(), LocalDate.of(2027, 4, 1), 0)
        assertTrue("${all.size}", all.size in 29..30)
        assertTrue(day in all)
        assertEquals(all.sorted(), all)
        val known = listOf(fast(day, FastKind.RAMADAN), fast(day.plusDays(1), FastKind.MISSED))
        assertEquals(all - day - day.plusDays(1) - day.plusDays(2), FastRules.pending(known, LocalDate.of(2027, 4, 1), 0, setOf(day.plusDays(2))))
        assertEquals("only days that are over", all.filter { it < day }, FastRules.pending(emptyList(), day, 0))
    }
}
