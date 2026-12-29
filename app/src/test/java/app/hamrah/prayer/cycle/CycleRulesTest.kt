// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.cycle

import app.hamrah.prayer.core.time.TimeWindow
import app.hamrah.prayer.data.PrayerStats
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The limits are for review only. Every test uses invented dates. */
class CycleRulesTest {
    private val zone = ZoneId.of("Asia/Karachi")
    private fun at(date: String, time: String = "12:00") = LocalDate.parse(date).atTime(LocalTime.parse(time)).atZone(zone).toInstant()
    private fun bleed(id: String, start: Instant, end: Instant?) = Bleed(id, start, end, zone.id, updatedAt = start)
    private fun span(from: Instant, to: Instant?, status: Worship = Worship.PAUSED, id: String = "s") =
        WorshipSpan(id, "a", from, to, status, from)

    private val three = listOf("2026-01-01", "2026-01-29", "2026-02-28").map { bleed(it, at(it), at(it).plus(Duration.ofDays(5))) }

    @Test
    fun `three starts give two cycles, their mean and the next estimate`() {
        assertEquals(listOf(28, 30), CycleRules.intervals(three))
        val estimate = CycleRules.estimate(three)!!
        assertEquals(29, estimate.meanDays)
        assertEquals(LocalDate.parse("2026-03-29"), estimate.next)
        assertEquals(listOf(2, 28, 30, 6), listOf(estimate.sample, estimate.shortest, estimate.longest, estimate.bleedingDays))
        assertNull("two starts are not enough", CycleRules.estimate(three.take(2)))
    }

    @Test
    fun `the window reaches from the shortest to the longest interval`() {
        val estimate = CycleRules.estimate(three)!!
        assertEquals(LocalDate.parse("2026-03-28") to LocalDate.parse("2026-03-30"), estimate.earliest to estimate.latest)
        val data = CycleData(three)
        assertEquals(Phase.AFTER, CycleRules.phase(data, LocalDate.parse("2026-03-27")))
        assertEquals(Phase.SOON, CycleRules.phase(data, LocalDate.parse("2026-03-28")))
        assertEquals(Phase.SOON, CycleRules.phase(data, LocalDate.parse("2026-03-30")))
        assertEquals(Phase.LATE, CycleRules.phase(data, LocalDate.parse("2026-03-31")))
    }

    private fun starts(vararg gaps: Int): List<Bleed> =
        gaps.runningFold(LocalDate.parse("2025-08-01")) { day, gap -> day.plusDays(gap.toLong()) }
            .map { bleed("$it", at("$it"), at("$it").plus(Duration.ofDays(4))) }

    @Test
    fun `six starts give five intervals and only the latest six intervals count`() {
        assertEquals(5, CycleRules.estimate(starts(28, 29, 30, 31, 28))!!.sample)
        val eight = CycleRules.estimate(starts(45, 28, 29, 30, 31, 28, 29))!!
        assertEquals(6, eight.sample)
        assertEquals("the oldest one no longer counts", 31, eight.longest)
    }

    @Test
    fun `an estimate crosses the end of a year`() {
        val entries = listOf("2026-10-20", "2026-11-17", "2026-12-15").map { bleed(it, at(it), at(it).plus(Duration.ofDays(5))) }
        val estimate = CycleRules.estimate(entries)!!
        assertEquals(LocalDate.parse("2027-01-12"), estimate.next)
        assertEquals("equal intervals leave one day, shown as around", estimate.earliest, estimate.latest)
    }

    @Test
    fun `a doubtful stretch is pointed out and nothing is built on it`() {
        val missing = three + bleed("later", at("2026-06-20"), at("2026-06-25"))
        assertEquals(listOf(112), CycleRules.gaps(missing).map { it.days })
        assertNull(CycleRules.estimate(missing))
        assertTrue(CycleRules.expectedDays(CycleData(missing)).isEmpty())
        assertTrue(CycleRules.gaps(three).isEmpty())
    }

    @Test
    fun `an unknown end is neither running nor a length`() {
        val old = bleed("old", at("2025-12-04"), null).copy(endUnknown = true)
        val data = CycleData(three + old)
        assertNull("not the running one", data.active)
        val estimate = CycleRules.estimate(data.bleeds)!!
        assertEquals("its start counts", 3, estimate.sample)
        assertEquals("its length does not", 6, estimate.bleedingDays)
        assertTrue(CycleRules.reviews(data.bleeds, at("2026-03-10")).none { it.bleedId == "old" })
        assertTrue(CycleRules.pauses(data, at("2026-03-10"), zone).ranges.isEmpty())
    }

    @Test
    fun `reminders come two and three days before and follow a corrected start`() {
        val extras = CycleExtras(remindTwoDays = true, remindThreeDays = true)
        val data = CycleData(three, extras = extras)
        val now = at("2026-03-10")
        // Counted from the earliest possible start.
        assertEquals(listOf(at("2026-03-25", "10:00"), at("2026-03-26", "10:00")), CycleRules.reminders(data, now, zone))
        assertEquals(listOf(at("2026-03-26", "10:00")), CycleRules.reminders(data, at("2026-03-25", "10:00"), zone))
        assertTrue("never for the past", CycleRules.reminders(data, at("2026-03-28"), zone).isEmpty())
        assertTrue("off unless chosen", CycleRules.reminders(CycleData(three), now, zone).isEmpty())

        val moved = data.replace(three[2], three[2].copy(start = at("2026-03-02")), now)
        assertEquals(LocalDate.parse("2026-04-01"), CycleRules.estimate(moved.bleeds)!!.next)
        assertEquals(listOf(at("2026-03-27", "10:00"), at("2026-03-28", "10:00")), CycleRules.reminders(moved, now, zone))

        val begun = data.begin(bleed("new", at("2026-03-20"), null), span(at("2026-03-20"), at("2026-03-21")))
        assertTrue("it has begun", CycleRules.reminders(begun, at("2026-03-21"), zone).isEmpty())
    }

    @Test
    fun `a reminder inside the quiet hours waits for their end`() {
        val extras = CycleExtras(remindTwoDays = true, remindAt = 23 * 60)
        assertEquals(listOf(at("2026-03-27", "07:00")), CycleRules.reminders(CycleData(three, extras = extras), at("2026-03-10"), zone))
    }

    private fun reasons(length: Duration, gap: Duration? = null): Set<ReviewReason> {
        val start = at("2026-05-01", "23:30")
        val before = gap?.let { bleed("before", start - it - Duration.ofDays(5), start - it) }
        val entry = bleed("a", start, start + length)
        return CycleRules.reviews(listOfNotNull(before, entry), start + Duration.ofDays(30))
            .filter { it.bleedId == "a" }.map { it.reason }.toSet()
    }

    @Test
    fun `limits are elapsed time and not dates`() {
        val minute = Duration.ofMinutes(1)
        assertEquals(setOf(ReviewReason.SHORT), reasons(Duration.ofHours(72) - minute))
        assertEquals(emptySet<ReviewReason>(), reasons(Duration.ofHours(72)))
        assertEquals(emptySet<ReviewReason>(), reasons(Duration.ofHours(240)))
        assertEquals(setOf(ReviewReason.OVER_TEN_DAYS), reasons(Duration.ofHours(240) + minute))
        assertEquals(setOf(ReviewReason.SHORT_GAP), reasons(Duration.ofDays(5), gap = Duration.ofHours(360) - minute))
        assertEquals(emptySet<ReviewReason>(), reasons(Duration.ofDays(5), gap = Duration.ofHours(360)))
    }

    @Test
    fun `a running entry is provisional for 72 hours, and none is cut off by itself`() {
        val start = at("2026-05-01", "23:59")
        val entry = bleed("a", start, null)
        assertTrue(CycleRules.isProvisional(entry, start + Duration.ofHours(72) - Duration.ofMinutes(1)))
        assertFalse(CycleRules.isProvisional(entry, start + Duration.ofHours(72)))
        val data = CycleData(listOf(entry), worship = listOf(span(start, null)))
        val late = start + Duration.ofDays(12)
        assertEquals(listOf(Review("a", ReviewReason.OVER_TEN_DAYS)), CycleRules.reviews(data.bleeds, late))
        assertEquals("only a question, no decision", Worship.PAUSED, data.worship.single().status)
        assertEquals("one neutral reminder when the limit passes", 1, CycleRules.reminders(data, start, zone).size)
        // She can always resume.
        assertFalse(CycleRules.pauses(data.resume(late), late, zone).isQuiet(late))
    }

    @Test
    fun `entries that make no sense are refused`() {
        val now = at("2026-06-01")
        val old = bleed("old", at("2026-05-01"), at("2026-05-06"))
        val running = bleed("run", at("2026-05-30"), null)
        fun check(entry: Bleed, vararg others: Bleed) = CycleRules.check(entry, others.toList(), now)
        assertEquals(LogProblem.END_BEFORE_START, check(bleed("x", at("2026-05-10"), at("2026-05-09"))))
        assertEquals(LogProblem.IN_FUTURE, check(bleed("x", at("2026-06-02"), null)))
        assertEquals(LogProblem.IN_FUTURE, check(bleed("x", at("2026-05-30"), at("2026-06-02"))))
        assertEquals(LogProblem.OVERLAP, check(bleed("x", at("2026-05-05"), at("2026-05-08")), old))
        assertEquals(LogProblem.SECOND_ACTIVE, check(bleed("x", at("2026-05-20"), null), running))
        assertNull("touching is not overlapping", check(bleed("x", at("2026-05-06"), at("2026-05-08")), old))
        assertNull("a correction does not collide with itself", check(old.copy(end = at("2026-05-07")), old))
    }

    @Test
    fun `health advice is separate from what applies to prayer`() {
        val start = at("2026-05-01")
        val data = CycleData(listOf(bleed("a", start, null)), worship = listOf(span(start, null, Worship.HAIZ)))
        assertTrue(CycleRules.healthNotes(data, start + Duration.ofDays(7), zone).isEmpty())
        val dayEight = start + Duration.ofDays(7) + Duration.ofMinutes(1)
        assertEquals(listOf(HealthNote.OVER_SEVEN_DAYS), CycleRules.healthNotes(data, dayEight, zone))
        assertTrue(CycleRules.pauses(data, dayEight, zone).isQuiet(dayEight))

        fun soaked(hours: Int?) = CycleRules.healthNotes(
            CycleData(days = listOf(DayLog(LocalDate.parse("2026-05-01"), soaked = true, soakedHours = hours))), start, zone,
        )
        assertEquals(listOf(HealthNote.SOAKED), soaked(null))
        assertEquals(listOf(HealthNote.SOAKED), soaked(2))
        assertEquals(listOf(HealthNote.SOAKED_LONG), soaked(3))

        val ended = CycleData(listOf(bleed("a", start, start + Duration.ofDays(5))))
        assertTrue(CycleRules.healthNotes(ended, at("2026-07-29"), zone).isEmpty())
        assertEquals(listOf(HealthNote.NINETY_DAYS), CycleRules.healthNotes(ended, at("2026-07-30"), zone))
    }

    @Test
    fun `an estimate never pauses prayer or creates a record`() {
        val data = CycleData(three, extras = CycleExtras(remindTwoDays = true))
        val expected = at("2026-03-29")
        val pauses = CycleRules.pauses(data, expected, zone)
        assertTrue(pauses.ranges.isEmpty())
        assertFalse(pauses.isQuiet(expected))
    }

    @Test
    fun `prayer pauses at once and stays paused until she resumes`() {
        val start = at("2026-05-01", "14:00")
        val entry = bleed("a", start, null)
        val begun = CycleData().begin(entry, span(start, null))
        val pauses = CycleRules.pauses(begun, start, zone)
        assertTrue("without waiting for 72 hours", pauses.isQuiet(start))
        assertFalse(pauses.isQuiet(start.minusSeconds(1)))

        val end = at("2026-05-07", "09:00")
        val ended = begun.replace(entry, entry.copy(end = end), end)
        assertTrue("until ghusl and her own word", CycleRules.pauses(ended, end, zone).isQuiet(end.plusSeconds(3600)))
        val resumed = ended.resume(end.plusSeconds(7200))
        val after = CycleRules.pauses(resumed, end, zone)
        assertFalse(after.isQuiet(end.plusSeconds(7200)))
        assertTrue("a prayer that was partly inside is not asked about", after.touches(TimeWindow(end, end.plusSeconds(20_000))))
    }

    @Test
    fun `unresolved and istihaza never keep prayer paused`() {
        val start = at("2026-05-01")
        for (status in listOf(Worship.UNRESOLVED, Worship.ISTIHAZA)) {
            val pauses = CycleRules.pauses(CycleData(worship = listOf(span(start, null, status))), start, zone)
            assertFalse("$status", pauses.isQuiet(start))
            assertEquals("missed ones count again only in istihaza", status == Worship.UNRESOLVED, pauses.ranges.isNotEmpty())
        }
    }

    @Test
    fun `one stretch can be divided at a chosen moment only`() {
        val start = at("2026-05-01")
        val span = span(start, start + Duration.ofDays(13))
        val data = CycleData(worship = listOf(span))
        val ten = start + CycleRules.LONGEST
        val divided = data.split(span, ten, "later", start)
        assertEquals(listOf(ten to Worship.UNRESOLVED, start to Worship.PAUSED), divided.worship.map { it.from to it.status })
        assertEquals(ten, divided.worship.last().to)
        assertEquals("outside it nothing happens", data, data.split(span, start, "x", start))
    }

    @Test
    fun `correcting the times moves the pause and deleting removes it`() {
        val start = at("2026-05-01")
        val entry = bleed("a", start, at("2026-05-06"))
        val data = CycleData().begin(entry, span(start, at("2026-05-06"), Worship.HAIZ))
        val corrected = data.replace(entry, entry.copy(start = at("2026-05-02"), end = at("2026-05-07")), start)
        assertEquals(at("2026-05-02") to at("2026-05-07"), corrected.worship.single().let { it.from to it.to })
        assertEquals(2, corrected.bleeds.single().revision)
        assertTrue(data.without(entry).let { it.bleeds.isEmpty() && it.worship.isEmpty() })
    }

    // Ramadan days are given by the caller, so any dates will do here.
    private fun fastDay(date: String) = FastDay(LocalDate.parse(date), at(date, "05:00"), at(date, "18:30"))

    @Test
    fun `only confirmed haiz over the whole fast owes one`() {
        val days = listOf("2026-03-01", "2026-03-02", "2026-03-03").map(::fastDay)
        val span = span(at("2026-03-01", "15:00"), at("2026-03-03", "10:00"), Worship.HAIZ)
        val data = CycleData(worship = listOf(span))
        assertEquals(setOf(LocalDate.parse("2026-03-02")), CycleRules.owedFasts(data, days))
        assertEquals(listOf("2026-03-01", "2026-03-03").map(LocalDate::parse), CycleRules.fastsToAsk(data, days))

        val answered = data.copy(
            extras = CycleExtras(fastAnswers = mapOf(LocalDate.parse("2026-03-01") to true, LocalDate.parse("2026-03-03") to false)),
        )
        assertEquals(setOf(LocalDate.parse("2026-03-01"), LocalDate.parse("2026-03-02")), CycleRules.owedFasts(answered, days))
        assertTrue(CycleRules.fastsToAsk(answered, days).isEmpty())

        val paused = CycleData(worship = listOf(span.copy(status = Worship.PAUSED)))
        assertTrue("a pause alone proves nothing", CycleRules.owedFasts(paused, days).isEmpty())
        val istihaza = CycleData(worship = listOf(span.copy(status = Worship.ISTIHAZA)))
        assertTrue(CycleRules.owedFasts(istihaza, days).isEmpty() && CycleRules.fastsToAsk(istihaza, days).isEmpty())
    }

    @Test
    fun `an unanswered question is not a zero`() {
        assertTrue(DayLog(LocalDate.parse("2026-03-01")).isEmpty)
        assertFalse(DayLog(LocalDate.parse("2026-03-01"), pain = 0).isEmpty)
        assertFalse(DayLog(LocalDate.parse("2026-03-01"), flow = 0).isEmpty)
        // Allowed on days without a period, and one entry per day.
        val data = CycleData().withDay(DayLog(LocalDate.parse("2026-03-01"), flow = 1)).withDay(DayLog(LocalDate.parse("2026-03-01"), flow = 2))
        assertEquals(2, data.days.single().flow)
        assertTrue(data.withDay(DayLog(LocalDate.parse("2026-03-01"))).days.isEmpty())
    }

    @Test
    fun `a pause protects the streak without adding to it`() {
        val today = LocalDate.parse("2026-05-10")
        val pauses = CycleRules.pauses(CycleData(worship = listOf(span(at("2026-05-04"), at("2026-05-08"), Worship.HAIZ))), at("2026-05-10"), zone)
        assertEquals((4..8).map { LocalDate.of(2026, 5, it) }.toSet(), pauses.days(zone, today))
        assertEquals(0, PrayerStats.of(emptyList(), today, pauses.days(zone, today)).streakDays)
    }
}