// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.backup

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupPlanTest {
    private val karachi = ZoneId.of("Asia/Karachi")
    private fun at(text: String, zone: ZoneId = karachi): Instant = LocalDateTime.parse(text).atZone(zone).toInstant()

    private fun next(rhythm: BackupRhythm, last: String?, since: String, now: String = "2026-12-26T12:00", zone: ZoneId = karachi) =
        BackupPlan.next(rhythm, last?.let { at(it, zone) }, LocalDate.parse(since), at(now, zone), zone)?.atZone(zone)?.toLocalDateTime()?.toString()

    @Test
    fun `off never, and the first copy is made at once`() {
        assertEquals(null, next(BackupRhythm.OFF, "2026-12-01T03:00", "2026-12-01"))
        for (rhythm in BackupRhythm.entries - BackupRhythm.OFF) assertEquals("2026-12-26T12:00", next(rhythm, null, "2026-12-26"))
    }

    @Test
    fun `twice a day is counted from the last copy`() {
        assertEquals("2026-12-27T00:30", next(BackupRhythm.HALF_DAY, "2026-12-26T12:30", "2026-12-26"))
    }

    @Test
    fun `daily, weekly and monthly follow the calendar and not a number of hours`() {
        assertEquals("2026-12-27T03:00", next(BackupRhythm.DAILY, "2026-12-26T03:20", "2026-12-20"))
        assertEquals("2026-12-27T03:00", next(BackupRhythm.DAILY, "2026-12-26T23:50", "2026-12-20"))
        // Chosen on a Saturday; a copy by hand on a Wednesday does not move the day.
        assertEquals("2027-01-02T03:00", next(BackupRhythm.WEEKLY, "2026-12-26T03:20", "2026-12-26"))
        assertEquals("2027-01-02T03:00", next(BackupRhythm.WEEKLY, "2026-12-30T18:00", "2026-12-26", now = "2026-12-30T19:00"))
        assertEquals("2027-01-26T03:00", next(BackupRhythm.MONTHLY, "2026-12-26T03:20", "2026-12-26"))
    }

    @Test
    fun `a short month uses its last day and the day comes back afterwards`() {
        val dates = generateSequence("2027-01-31T03:05") { next(BackupRhythm.MONTHLY, it, "2026-12-31", now = "2027-06-01T00:00") }.take(6).toList()
        assertEquals(
            listOf("2027-01-31T03:05", "2027-02-28T03:00", "2027-03-31T03:00", "2027-04-30T03:00", "2027-05-31T03:00", "2027-06-30T03:00"), dates,
        )
        assertEquals("2028-02-29T03:00", next(BackupRhythm.MONTHLY, "2028-01-30T03:00", "2027-12-30", now = "2028-02-01T00:00"))
    }

    @Test
    fun `after travelling the plan keeps to the clock of the phone`() {
        val last = at("2026-12-26T03:10")
        val london = ZoneId.of("Europe/London")
        val planned = BackupPlan.next(BackupRhythm.DAILY, last, LocalDate.of(2026, 12, 1), last, london)!!
        assertEquals(3, planned.atZone(london).hour)
        assertTrue(Duration.between(last, planned) <= Duration.ofHours(29))
    }

    @Test
    fun `a missed copy is due, and a clock that was set back does not stop the plan`() {
        val now = at("2026-12-26T12:00")
        assertTrue(BackupPlan.isDue(BackupPlan.next(BackupRhythm.DAILY, at("2026-12-20T03:00"), LocalDate.of(2026, 12, 1), now, karachi), now))
        assertFalse(BackupPlan.isDue(BackupPlan.next(BackupRhythm.DAILY, at("2026-12-26T03:00"), LocalDate.of(2026, 12, 1), now, karachi), now))
        assertEquals(now, BackupPlan.next(BackupRhythm.MONTHLY, at("2030-01-01T03:00"), LocalDate.of(2026, 12, 1), now, karachi))
        assertFalse(BackupPlan.isDue(null, now))
    }

    @Test
    fun `there is no copy every six hours`() {
        assertEquals(listOf("OFF", "HALF_DAY", "DAILY", "WEEKLY", "MONTHLY"), BackupRhythm.entries.map { it.name })
    }
}