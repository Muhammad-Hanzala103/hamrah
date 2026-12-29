// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.cycle

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** What the entries of the running cycle allow to be said. Nothing here is a safe day or a probability. */
enum class Evidence {
    /** Neither an estimate nor a reading. */
    NONE,

    /** Only the own history: an estimated window, always uncertain. */
    CALENDAR,

    /** A positive strip of the last two days. A rise of the hormone alone does not prove a release. */
    LH,

    /** Several higher temperatures after a sufficient base. Only ever about the past. */
    TEMPERATURE,

    /** Missing, contradicting or unreliable readings. */
    UNCLEAR,
}

/** Why the readings do not lead to a clear picture. */
enum class Doubt { LH_WITHOUT_RISE, RISE_AND_LH_APART, DISTURBED, NEW_LH_AFTER_RISE, STRIP_UNCLEAR }

/** The first of the higher temperatures and how far the third lies above the base, in hundredths of a degree. */
data class Rise(val first: LocalDate, val third: LocalDate, val above: Int)

data class Signals(
    val evidence: Evidence,
    val rise: Rise? = null,
    /** The latest positive strip of this cycle, with its own time. */
    val lhAt: Instant? = null,
    val doubts: Set<Doubt> = emptySet(),
    /** Temperatures of this cycle that count, and those left out because of illness or a bad night. */
    val usable: Int = 0,
    val leftOut: Int = 0,
)

/**
 * Reads strips and morning temperatures. The temperature rule is the published "three over six" of the
 * symptothermal method: three readings in a row above the six before them, the third by at least 0.2 °C.
 * No clinician has reviewed this implementation, which the screen says.
 */
object CycleSignals {
    const val RULE = "three-over-six-1"
    const val CLINICALLY_REVIEWED = false

    private const val BASE = 6
    private const val HIGHER = 3
    private const val THIRD_ABOVE = 20
    private const val FEVER = 3750

    /** The base may have single missing mornings, the three higher ones may not lie further apart than this. */
    private const val BASE_DAYS = 9L
    private const val HIGHER_DAYS = 4L
    private val LH_RECENT: Duration = Duration.ofHours(48)

    /** Days between a positive strip and the first higher temperature that still fit together. */
    private val FITTING = -1L..4L
    private const val WAIT_FOR_RISE = 5L

    /** A reading that illness, a short night or medicine may have changed is kept but not used. */
    fun isUsable(day: DayLog) = day.temperature != null && day.temperature in 3500 until FEVER && day.disturbed.isEmpty() && Sign.FEVER !in day.signs

    fun rise(days: List<DayLog>): Rise? {
        val sorted = days.filter { it.temperature != null }.sortedBy { it.date }
        for (index in BASE..sorted.size - HIGHER) {
            val base = sorted.subList(index - BASE, index)
            val higher = sorted.subList(index, index + HIGHER)
            val top = base.maxOf { it.temperature!! }
            val close = ChronoUnit.DAYS.between(base.first().date, higher.first().date) <= BASE_DAYS &&
                ChronoUnit.DAYS.between(higher.first().date, higher.last().date) <= HIGHER_DAYS
            if (close && higher.all { it.temperature!! > top } && higher.last().temperature!! - top >= THIRD_ABOVE) {
                return Rise(higher.first().date, higher.last().date, higher.last().temperature!! - top)
            }
        }
        return null
    }

    fun read(data: CycleData, now: Instant, zone: ZoneId): Signals {
        val today = now.atZone(zone).toLocalDate()
        val calendar = if (CycleRules.expect(data) != null) Evidence.CALENDAR else Evidence.NONE
        val start = data.bleeds.maxOfOrNull { it.startDate }
        if (data.extras.trackSignals != true) return Signals(calendar)
        val days = data.days.filter { it.date <= today && (start == null || it.date >= start) }
        val measured = days.filter { it.temperature != null }
        val usable = measured.filter(::isUsable)
        val rise = rise(usable)
        val strips = days.filter { it.lh != null }.sortedBy { it.date }
        val positive = strips.lastOrNull { it.lh == LhResult.POSITIVE }
        val lhAt = positive?.let { it.lhAt ?: it.date.atTime(12, 0).atZone(zone).toInstant() }
        val recent = lhAt != null && Duration.between(lhAt, now) in Duration.ofHours(-24)..LH_RECENT

        val doubts = buildSet {
            if (rise != null && positive != null) {
                val apart = ChronoUnit.DAYS.between(positive.date, rise.first)
                if (apart < FITTING.first) add(Doubt.NEW_LH_AFTER_RISE) else if (apart > FITTING.last) add(Doubt.RISE_AND_LH_APART)
            }
            // Enough mornings after the strip, and still no rise.
            if (rise == null && positive != null && usable.count { it.date > positive.date } >= HIGHER && ChronoUnit.DAYS.between(positive.date, today) >= WAIT_FOR_RISE) {
                add(Doubt.LH_WITHOUT_RISE)
            }
            // The rise exists only together with readings that do not count.
            if (rise == null && rise(measured) != null) add(Doubt.DISTURBED)
            if (positive == null && strips.lastOrNull()?.let { it.lh == LhResult.UNCLEAR && ChronoUnit.DAYS.between(it.date, today) <= 1 } == true) add(Doubt.STRIP_UNCLEAR)
        }
        val evidence = when {
            doubts.isNotEmpty() -> Evidence.UNCLEAR
            rise != null -> Evidence.TEMPERATURE
            recent -> Evidence.LH
            else -> calendar
        }
        return Signals(evidence, rise, lhAt, doubts, usable.size, measured.size - usable.size)
    }
}
