// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.cycle

import app.hamrah.prayer.data.Symptom
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Strips, temperatures and repeated patterns. All values are invented. */
class CycleSignalsTest {
    private val zone = ZoneId.of("Asia/Karachi")
    private fun at(date: LocalDate, hour: Int = 8) = date.atTime(hour, 0).atZone(zone).toInstant()
    private val start = LocalDate.of(2026, 3, 1)
    private fun bleed(date: LocalDate) = Bleed("b$date", at(date), at(date) + Duration.ofDays(5), zone.id, updatedAt = at(date))
    private val history = listOf(LocalDate.of(2026, 1, 4), LocalDate.of(2026, 2, 1), start).map(::bleed)
    private val tracking = CycleExtras(trackSignals = true)

    /** Temperatures from the sixth day of the cycle on. */
    private fun warm(vararg values: Int?, from: LocalDate = start.plusDays(5)) =
        values.mapIndexedNotNull { index, value -> value?.let { DayLog(from.plusDays(index.toLong()), temperature = it) } }

    private fun read(days: List<DayLog>, today: LocalDate, extras: CycleExtras = tracking) =
        CycleSignals.read(CycleData(history, days, extras = extras), at(today, 20), zone)

    private val base = arrayOf<Int?>(3640, 3645, 3638, 3650, 3642, 3648)

    @Test
    fun `the calendar alone is never more than an estimated window`() {
        assertEquals(Evidence.CALENDAR, read(emptyList(), start.plusDays(14)).evidence)
        assertEquals(Evidence.NONE, CycleSignals.read(CycleData(listOf(bleed(start)), extras = tracking), at(start.plusDays(14)), zone).evidence)
    }

    @Test
    fun `one higher temperature confirms nothing`() {
        val signals = read(warm(*base, 3690), start.plusDays(12))
        assertEquals(Evidence.CALENDAR, signals.evidence)
        assertNull(signals.rise)
        assertNull("the next morning is low again", read(warm(*base, 3690, 3644, 3691), start.plusDays(14)).rise)
    }

    @Test
    fun `a sustained rise fits a past ovulation`() {
        val signals = read(warm(*base, 3662, 3668, 3672), start.plusDays(14))
        assertEquals(Evidence.TEMPERATURE, signals.evidence)
        assertEquals(Rise(start.plusDays(11), start.plusDays(13), 22), signals.rise)
        assertNull("the third is not 0.2 above the base", read(warm(*base, 3655, 3660, 3665), start.plusDays(14)).rise)
        assertNull("five readings are no base", read(warm(*base.drop(1).toTypedArray(), 3670, 3675, 3680), start.plusDays(14)).rise)
        assertNull("a base with long gaps is none", read(warm(3640, null, null, null, null, 3645, 3638, 3650, 3642, 3648, 3670, 3675, 3680), start.plusDays(20)).rise)
        assertEquals("one missing morning does no harm", start.plusDays(12), read(warm(3640, 3645, null, 3638, 3650, 3642, 3648, 3670, 3675, 3680), start.plusDays(16)).rise!!.first)
    }

    @Test
    fun `fever and bad nights confirm nothing`() {
        val ill = warm(*base) + warm(3790, 3820, 3800, from = start.plusDays(11))
        val fever = read(ill, start.plusDays(14))
        assertEquals(Evidence.UNCLEAR, fever.evidence)
        assertEquals(setOf(Doubt.DISTURBED), fever.doubts)
        assertEquals(3, fever.leftOut)
        val night = warm(*base) + warm(3670, 3675, 3680, from = start.plusDays(11)).map { it.copy(disturbed = setOf(Disturbance.SHORT_SLEEP)) }
        assertEquals(Evidence.UNCLEAR, read(night, start.plusDays(14)).evidence)
        val sign = warm(*base) + warm(3670, 3675, 3680, from = start.plusDays(11)).map { it.copy(signs = setOf(Sign.FEVER)) }
        assertNull(read(sign, start.plusDays(14)).rise)
    }

    @Test
    fun `a fresh positive strip says that it may be near, and later says less`() {
        val strip = DayLog(start.plusDays(12), lh = LhResult.POSITIVE, lhAt = at(start.plusDays(12)))
        val fresh = read(listOf(strip), start.plusDays(13))
        assertEquals(Evidence.LH, fresh.evidence)
        assertEquals("the result keeps its own time", at(start.plusDays(12)), fresh.lhAt)
        assertEquals(Evidence.CALENDAR, read(listOf(strip), start.plusDays(17)).evidence)
        assertEquals("a negative strip is not positive", Evidence.CALENDAR, read(listOf(strip.copy(lh = LhResult.NEGATIVE)), start.plusDays(13)).evidence)
        assertEquals(setOf(Doubt.STRIP_UNCLEAR), read(listOf(strip.copy(lh = LhResult.UNCLEAR)), start.plusDays(13)).doubts)
    }

    @Test
    fun `contradictions are named instead of decided`() {
        val strip = DayLog(start.plusDays(10), temperature = 3648, lh = LhResult.POSITIVE, lhAt = at(start.plusDays(10)))
        val flat = warm(*base.dropLast(1).toTypedArray()) + strip + warm(3644, 3646, 3641, 3645, 3643, from = start.plusDays(11))
        assertEquals(setOf(Doubt.LH_WITHOUT_RISE), read(flat, start.plusDays(16)).doubts)
        val risen = warm(*base, 3670, 3675, 3680)
        val fits = risen.map { if (it.date == start.plusDays(9)) it.copy(lh = LhResult.POSITIVE) else it }
        assertEquals(Evidence.TEMPERATURE, read(fits, start.plusDays(14)).evidence)
        val late = risen + DayLog(start.plusDays(20), lh = LhResult.POSITIVE)
        assertEquals(setOf(Doubt.NEW_LH_AFTER_RISE), read(late, start.plusDays(20)).doubts)
        val early = risen.map { if (it.date == start.plusDays(5)) it.copy(lh = LhResult.POSITIVE) else it }
        assertEquals(setOf(Doubt.RISE_AND_LH_APART), read(early, start.plusDays(14)).doubts)
        assertEquals(Evidence.UNCLEAR, read(early, start.plusDays(14)).evidence)
    }

    @Test
    fun `nothing is read before she turned it on, and old cycles do not count`() {
        val days = warm(*base, 3670, 3675, 3680)
        assertEquals(Evidence.CALENDAR, read(days, start.plusDays(14), CycleExtras()).evidence)
        val before = warm(*base, 3670, 3675, 3680, from = start.minusDays(15))
        assertNull(read(before, start.plusDays(3)).rise)
    }

    @Test
    fun `patterns need three answers and count no answer as no`() {
        val starts = (0L..4L).map { LocalDate.of(2026, 1, 10).plusDays(it * 28) }
        fun day(date: LocalDate, vararg symptoms: Symptom) = DayLog(date.minusDays(2), symptoms = symptoms.toSet(), noSymptoms = symptoms.isEmpty())
        val days = listOf(
            day(starts[0], Symptom.HEADACHE), day(starts[1], Symptom.HEADACHE, Symptom.TIRED), day(starts[2]), day(starts[3], Symptom.HEADACHE), day(starts[4], Symptom.TIRED),
        )
        val data = CycleData(starts.map(::bleed), days)
        val headache = CycleTrends.patterns(data).first { it.symptom == Symptom.HEADACHE }
        assertEquals(Pattern(Symptom.HEADACHE, -2, 3, 5, 5), headache)
        val fewer = CycleTrends.patterns(data.copy(days = days.take(3) + DayLog(starts[3].minusDays(2), pain = 4))).first { it.symptom == Symptom.HEADACHE }
        assertEquals("a day without an answer about symptoms is missing", listOf(2, 3, 2), listOf(fewer.seen, fewer.asked, fewer.missing))
        assertTrue("two answers are too few", CycleTrends.patterns(data.copy(days = days.take(2))).isEmpty())
        assertTrue("once is no pattern", CycleTrends.patterns(data.copy(days = days.drop(2))).none { it.symptom == Symptom.TIRED })
        assertFalse(CycleTrends.isAnswered(DayLog(starts[0])))
    }

    @Test
    fun `pain around the start keeps gaps`() {
        val data = CycleData(listOf(bleed(start)), listOf(DayLog(start, pain = 0), DayLog(start.plusDays(1), pain = 6)))
        val days = CycleTrends.painAroundStart(data).associateBy { it.offset }
        assertEquals("zero is an answer", 0.0, days.getValue(0).pain!!, 0.0)
        assertNull(days.getValue(-1).pain)
        assertEquals(6.0, days.getValue(1).pain!!, 0.0)
    }
}