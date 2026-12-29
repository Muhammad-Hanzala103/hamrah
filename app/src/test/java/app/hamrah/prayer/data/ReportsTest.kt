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

class ReportsTest {
    private val day = LocalDate.of(2027, 1, 6) // A Wednesday.

    private fun entry(date: LocalDate, prayer: Prayer, status: PrayerStatus = PrayerStatus.ADA) = PrayerEntry(
        PrayerEntry.idOf("p", date, prayer), "p", date, prayer, status, Instant.EPOCH.takeIf { status != PrayerStatus.QAZA_DUE }, Instant.EPOCH,
    )

    private fun totals(entries: List<PrayerEntry>, exempt: (LocalDate, Prayer) -> Boolean = { _, _ -> false }) =
        Reports.totals(entries, day.minusDays(5)..day, { date, prayer -> date < day || prayer <= Prayer.ASR }, exempt)

    @Test
    fun `every farz is counted once, and open is not missed`() {
        val entries = Prayer.farz.map { entry(day.minusDays(1), it) } + entry(day, Prayer.FAJR, PrayerStatus.QAZA_DUE) + entry(day, Prayer.ZUHR)
        val result = totals(entries)
        // Nothing before the first entry; today only what is over.
        assertEquals(8, result.expected)
        assertEquals(listOf(6, 0, 1, 1), listOf(result.onTime, result.madeUp, result.due, result.open))
        assertEquals(result.expected, result.onTime + result.madeUp + result.due + result.open)

        val madeUp = totals(entries.filter { it.date != day || it.prayer != Prayer.FAJR } + entry(day, Prayer.FAJR, PrayerStatus.QAZA_DONE))
        assertEquals("making it up moves it and adds nothing", 8, madeUp.expected)
        assertEquals(listOf(6, 1, 0, 1), listOf(madeUp.onTime, madeUp.madeUp, madeUp.due, madeUp.open))
    }

    @Test
    fun `exempt prayers are in no total unless something was entered`() {
        val entries = listOf(entry(day.minusDays(2), Prayer.FAJR), entry(day.minusDays(1), Prayer.ZUHR))
        val result = totals(entries) { date, _ -> date == day.minusDays(1) }
        assertEquals(5 + 1 + 3, result.expected)
        assertEquals(2, result.onTime)
    }

    @Test
    fun `witr and nafl are counted beside the five`() {
        val result = totals(listOf(entry(day, Prayer.WITR), entry(day, Prayer.TAHAJJUD), entry(day, Prayer.ISHRAQ), entry(day, Prayer.FAJR)))
        assertEquals(listOf(1, 2, 1), listOf(result.witr, result.nafl, result.onTime))
        assertEquals(Totals(), totals(emptyList()))
        assertEquals("deleted entries are gone", Totals(), totals(listOf(entry(day, Prayer.FAJR).copy(deleted = true))))
    }

    @Test
    fun `stretches follow the calendar and end today`() {
        fun range(span: Span, date: LocalDate = day) = Reports.range(span, date, today = day, first = LocalDate.of(2026, 12, 20))
        assertEquals(day..day, range(Span.DAY))
        assertEquals(LocalDate.of(2027, 1, 4)..day, range(Span.WEEK))
        assertEquals(LocalDate.of(2026, 12, 1)..LocalDate.of(2026, 12, 31), range(Span.MONTH, LocalDate.of(2026, 12, 24)))
        assertEquals(LocalDate.of(2027, 1, 1)..day, range(Span.YEAR))
        assertEquals(LocalDate.of(2026, 12, 20)..day, range(Span.ALL))
    }

    @Test
    fun `the chart leaves out days before the first entry`() {
        val points = Reports.perDay(listOf(entry(day.minusDays(1), Prayer.FAJR), entry(day.minusDays(1), Prayer.ASR)), day.minusDays(2)..day)
        assertEquals(listOf(null, 2, 0), points.map { it.second })
    }

    @Test
    fun `a reward comes at every goal`() {
        val reward = Reward(goalDays = 7)
        assertEquals(listOf(7, 6, 1, 7), listOf(0, 1, 6, 7).map(reward::daysLeft))
        assertTrue(reward.isReached(14))
        assertFalse(reward.isReached(0))
        assertFalse(Reward(goalDays = 0).isReached(3))
    }

    @Test
    fun `a day in numbers`() {
        val entries = listOf(entry(day, Prayer.FAJR), entry(day, Prayer.ZUHR, PrayerStatus.QAZA_DUE), entry(day, Prayer.ASR, PrayerStatus.QAZA_DONE), entry(day, Prayer.WITR))
        assertEquals(DaySummary(done = 1, madeUp = 1, missed = 1, remaining = 2), DaySummary.of(entries))
    }

    @Test
    fun `quiet hours may cross midnight`() {
        val notices = Notices(quiet = true, quietFrom = 23 * 60, quietTo = 4 * 60)
        assertEquals(listOf(true, true, false, false), listOf(23 * 60, 3 * 60, 4 * 60, 12 * 60).map(notices::isQuiet))
        assertFalse(notices.copy(quiet = false).isQuiet(0))
    }

    @Test
    fun `a release build never opens the preview`() {
        assertTrue(ActiveAccount.isPreview(ActiveAccount.suffixFor(ActiveAccount.PREVIEW, previewAllowed = true)))
        assertEquals("", ActiveAccount.suffixFor(ActiveAccount.PREVIEW, previewAllowed = false))
        // The files of a preview and of an account never have the same name.
        assertNull(listOf("", "_2", "_3").firstOrNull(ActiveAccount::isPreview))
    }

    @Test
    fun `the shared streak needs all five of everybody`() {
        fun full(vararg back: Long) = back.flatMap { ago -> Prayer.farz.map { entry(day.minusDays(ago), it) } }
        assertEquals(2, Reports.jointStreak(listOf(full(1, 2, 3), full(1, 2)), day))
        assertEquals("today counts as soon as it is complete", 3, Reports.jointStreak(listOf(full(0, 1, 2), full(0, 1, 2)), day))
        assertEquals(0, Reports.jointStreak(listOf(full(1, 2), full(2, 3)), day))
        assertEquals(0, Reports.jointStreak(listOf(full(1), full(1).drop(1)), day))
        assertEquals("made up later is not in time", 0, Reports.jointStreak(listOf(full(1), full(1).map { it.copy(status = PrayerStatus.QAZA_DONE) }), day))
        assertEquals("one of three is behind", 1, Reports.jointStreak(listOf(full(1, 2), full(1, 2), full(1)), day))
        assertEquals("nobody", 0, Reports.jointStreak(emptyList(), day))
    }
}
