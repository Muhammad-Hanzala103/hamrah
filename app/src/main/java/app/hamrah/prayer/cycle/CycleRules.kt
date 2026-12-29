// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.cycle

import app.hamrah.prayer.data.Pauses
import app.hamrah.prayer.data.PauseRange
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToLong

enum class LogProblem { END_BEFORE_START, IN_FUTURE, OVERLAP, SECOND_ACTIVE }

/** Why an entry should be looked at, ideally with a Hanafi scholar. */
enum class ReviewReason { SHORT, OVER_TEN_DAYS, SHORT_GAP }

data class Review(val bleedId: String, val reason: ReviewReason)

enum class HealthNote { SOAKED_LONG, SOAKED, OVER_SEVEN_DAYS, NINETY_DAYS }

/**
 * A window from [sample] earlier intervals: the latest start plus the shortest and the longest of
 * them. It describes the own history. It is no probability and never a fact.
 */
data class Estimate(
    val from: LocalDate,
    /** The latest start plus the rounded mean. */
    val next: LocalDate,
    val meanDays: Int,
    val sample: Int,
    val shortest: Int,
    val longest: Int,
    /** From finished entries only. */
    val bleedingDays: Int?,
) {
    val earliest: LocalDate get() = from.plusDays(shortest.toLong())
    val latest: LocalDate get() = from.plusDays(longest.toLong())

    /** So far apart that the window says little. */
    val isWide get() = longest - shortest > 14
}

/** The time from one start to the next where an entry may be missing, or two belong together. */
data class Gap(val from: LocalDate, val to: LocalDate) {
    val days get() = ChronoUnit.DAYS.between(from, to).toInt()
}

/** Where in the cycle a day is, as an estimate. */
enum class Phase {
    BLEEDING, BEFORE,

    /** The estimated middle. Never a statement about ovulation. */
    MIDDLE, AFTER,

    /** Within the window in which the next start is expected. */
    SOON,

    /** The window has passed: time to look whether an entry is missing. */
    LATE,
}

/** Dawn to sunset of one day of Ramadan. */
data class FastDay(val date: LocalDate, val dawn: Instant, val sunset: Instant)

/**
 * The limits of Hanafi fiqh, used only to point out what needs a question. Whether prayer is
 * paused is decided by her and never derived from the clock or from an estimate.
 */
object CycleRules {
    /** Raised with every change of meaning. No scholar has checked this version yet. */
    const val VERSION = "hanafi-1"
    const val SCHOLAR_REVIEWED = false

    val SHORTEST: Duration = Duration.ofHours(72)
    val LONGEST: Duration = Duration.ofHours(240)
    val SHORTEST_PURITY: Duration = Duration.ofHours(360)

    /** An interval outside this range is more likely a missing entry than a cycle. A choice of this app, not medicine. */
    private val PLAUSIBLE_CYCLE = 15L..90L
    private const val INTERVALS = 6
    private const val NEEDED_INTERVALS = 2

    fun check(entry: Bleed, others: List<Bleed>, now: Instant): LogProblem? {
        val rest = others.filter { it.id != entry.id }
        return when {
            entry.start > now || (entry.end != null && entry.end > now) -> LogProblem.IN_FUTURE
            entry.end != null && entry.end <= entry.start -> LogProblem.END_BEFORE_START
            entry.isOpen && rest.any { it.isOpen } -> LogProblem.SECOND_ACTIVE
            rest.any { it.start < (entry.knownEnd ?: Instant.MAX) && entry.start < (it.knownEnd ?: Instant.MAX) } -> LogProblem.OVERLAP
            else -> null
        }
    }

    /** Less than three days so far, which may still become haiz or not. */
    fun isProvisional(entry: Bleed, now: Instant) = entry.isOpen && Duration.between(entry.start, now) < SHORTEST

    fun reviews(entries: List<Bleed>, now: Instant): List<Review> {
        val sorted = entries.sortedBy { it.start }
        return sorted.flatMapIndexed { index, entry ->
            // Nothing can be said about the length of an entry without a known end.
            val length = if (entry.endUnknown) Duration.ZERO else Duration.between(entry.start, entry.end ?: now)
            val before = sorted.getOrNull(index - 1)?.end
            listOfNotNull(
                ReviewReason.SHORT.takeIf { entry.end != null && length < SHORTEST },
                ReviewReason.OVER_TEN_DAYS.takeIf { length > LONGEST },
                ReviewReason.SHORT_GAP.takeIf { before != null && Duration.between(before, entry.start) < SHORTEST_PURITY },
            ).map { Review(entry.id, it) }
        }
    }

    /** Days from one start to the next, oldest first. */
    fun intervals(entries: List<Bleed>): List<Int> =
        entries.map { it.startDate }.distinct().sorted().zipWithNext { a, b -> ChronoUnit.DAYS.between(a, b).toInt() }

    /** Stretches that are more likely a missing or a doubled entry than one cycle. */
    fun gaps(entries: List<Bleed>): List<Gap> =
        entries.map { it.startDate }.distinct().sorted().zipWithNext(::Gap).filter { it.days.toLong() !in PLAUSIBLE_CYCLE }

    fun estimate(entries: List<Bleed>): Estimate? {
        val all = intervals(entries)
        // After a doubtful stretch the latest start may not be the latest one at all.
        if (all.isEmpty() || all.last().toLong() !in PLAUSIBLE_CYCLE) return null
        val used = all.filter { it.toLong() in PLAUSIBLE_CYCLE }.takeLast(INTERVALS)
        if (used.size < NEEDED_INTERVALS) return null
        val mean = used.average().roundToLong()
        val lengths = entries.mapNotNull { entry -> entry.endDate?.let { ChronoUnit.DAYS.between(entry.startDate, it) + 1 } }
        val start = entries.maxOf { it.startDate }
        return Estimate(
            start, start.plusDays(mean), mean.toInt(), used.size, used.min(), used.max(),
            lengths.takeIf { it.isNotEmpty() }?.average()?.roundToLong()?.toInt(),
        )
    }

    /** Only from entries. With too few of them there is no estimate, whatever may be usual for others. */
    fun expect(data: CycleData): Estimate? = estimate(data.bleeds)

    /** Day 1 is the day the latest bleeding began. */
    fun dayOfCycle(data: CycleData, today: LocalDate): Int? =
        data.bleeds.maxOfOrNull { it.startDate }?.let { ChronoUnit.DAYS.between(it, today).toInt() + 1 }

    /**
     * Roughly where an ovulation may lie: 12 to 16 days before a start that is itself only a window.
     * It must always be shown as uncertain and never as days that are safe for anything.
     */
    fun middleDays(estimate: Estimate): ClosedRange<LocalDate> = estimate.earliest.minusDays(16)..estimate.latest.minusDays(12)

    fun phase(data: CycleData, today: LocalDate): Phase? {
        if (data.active != null) return Phase.BLEEDING
        val estimate = expect(data) ?: return null
        val middle = middleDays(estimate)
        return when {
            today > estimate.latest -> Phase.LATE
            today >= estimate.earliest -> Phase.SOON
            today in middle -> Phase.MIDDLE
            today < middle.start -> Phase.BEFORE
            else -> Phase.AFTER
        }
    }

    /** Every day on which bleeding is expected in the coming [cycles]. */
    fun expectedDays(data: CycleData, cycles: Int = 3): Set<LocalDate> {
        val estimate = expect(data)?.takeIf { data.active == null } ?: return emptySet()
        return (0 until cycles).flatMapTo(mutableSetOf()) { cycle ->
            // The further ahead, the wider: every cycle adds its own shortest and longest.
            val first = estimate.from.plusDays((estimate.shortest * (cycle + 1)).toLong())
            val last = estimate.from.plusDays((estimate.longest * (cycle + 1)).toLong())
            generateSequence(first) { it.plusDays(1) }.takeWhile { it <= last }.toList()
        }
    }

    /** Moments still to come at which a neutral reminder appears. None once it has begun. */
    fun reminders(data: CycleData, now: Instant, zone: ZoneId): List<Instant> {
        val limit = data.openPause?.let { it.from + LONGEST }
        val expected = expect(data)?.earliest.takeIf { data.active == null }
        val before = listOfNotNull(3L.takeIf { data.extras.remindThreeDays }, 2L.takeIf { data.extras.remindTwoDays })
        val times = expected?.let { day -> before.map { atReminderTime(day.minusDays(it), data.extras, zone) } }.orEmpty()
        return (times + listOfNotNull(limit?.let { outsideQuiet(it, data.extras, zone) })).filter { it > now }.distinct().sorted()
    }

    private fun atReminderTime(day: LocalDate, extras: CycleExtras, zone: ZoneId) =
        outsideQuiet(day.atTime(minutes(extras.remindAt)).atZone(zone).toInstant(), extras, zone)

    /** Moves a moment inside the quiet hours to their end. */
    private fun outsideQuiet(at: Instant, extras: CycleExtras, zone: ZoneId): Instant {
        val local = at.atZone(zone)
        val minute = local.hour * 60 + local.minute
        val from = extras.quietFrom
        val to = extras.quietTo
        val quiet = if (from <= to) minute in from until to else minute >= from || minute < to
        if (!quiet) return at
        val end = local.toLocalDate().atTime(minutes(to))
        return (if (end >= local.toLocalDateTime()) end else end.plusDays(1)).atZone(zone).toInstant()
    }

    private fun minutes(value: Int): LocalTime = LocalTime.of(value / 60, value % 60)

    /** Independent of what applies to prayer. Most urgent first. */
    fun healthNotes(data: CycleData, now: Instant, zone: ZoneId): List<HealthNote> {
        val today = now.atZone(zone).toLocalDate()
        val recent = data.days.filter { it.soaked == true && it.date >= today.minusDays(1) }
        val long = recent.any { (it.soakedHours ?: 0) > 2 }
        val last = data.bleeds.maxOfOrNull { it.startDate }
        return listOfNotNull(
            HealthNote.SOAKED_LONG.takeIf { long },
            HealthNote.SOAKED.takeIf { recent.isNotEmpty() && !long },
            HealthNote.OVER_SEVEN_DAYS.takeIf { data.active?.let { Duration.between(it.start, now) > Duration.ofDays(7) } == true },
            HealthNote.NINETY_DAYS.takeIf { data.active == null && last != null && ChronoUnit.DAYS.between(last, today) >= 90 },
        )
    }

    /** What the rest of the app may know: when to be quiet, without a reason. */
    fun pauses(data: CycleData, now: Instant, zone: ZoneId): Pauses = Pauses(
        data.worship.filter { it.status != Worship.ISTIHAZA }.sortedBy { it.from }
            .map { PauseRange(it.from, it.to, it.status.isQuiet) },
        reminders(data, now, zone),
    )

    /** Fasts that certainly were not possible: confirmed haiz from dawn to sunset. */
    fun missedFasts(spans: List<WorshipSpan>, days: List<FastDay>): Set<LocalDate> {
        val haiz = spans.filter { it.status == Worship.HAIZ }
        return days.filter { day -> haiz.any { it.from <= day.dawn && (it.to == null || it.to >= day.sunset) } }
            .mapTo(mutableSetOf()) { it.date }
    }

    /** Days that touch a pause but do not settle themselves, and were not answered yet. */
    fun fastsToAsk(data: CycleData, days: List<FastDay>): List<LocalDate> {
        val certain = missedFasts(data.worship, days)
        return days.filter { day ->
            day.date !in certain && day.date !in data.extras.fastAnswers &&
                data.worship.any { it.status.isQuiet && it.from < day.sunset && (it.to == null || it.to > day.dawn) }
        }.map { it.date }
    }

    /** Every fast owed because of a pause: certain ones and those she confirmed. */
    fun owedFasts(data: CycleData, days: List<FastDay>): Set<LocalDate> {
        val answers = data.extras.fastAnswers
        return missedFasts(data.worship, days).filterTo(mutableSetOf()) { answers[it] != false } + answers.filterValues { it }.keys
    }
}

// Changes to the records. Each returns the new state; nothing is written here.

/** Bleeding begins and, because she chose it, prayer pauses from the same moment. */
fun CycleData.begin(entry: Bleed, span: WorshipSpan) = copy(bleeds = listOf(entry) + bleeds, worship = listOf(span) + worship)

/** Moves the decisions about prayer along when they began or ended together with the bleeding. */
fun CycleData.replace(old: Bleed, new: Bleed, now: Instant) = copy(
    bleeds = bleeds.map { if (it.id == old.id) new.copy(revision = old.revision + 1, updatedAt = now) else it }
        .sortedByDescending { it.start },
    worship = worship.map { span ->
        if (span.bleedId != old.id) return@map span
        val from = if (span.from == old.start) new.start else span.from
        val to = if (span.to != null && span.to == old.knownEnd) new.knownEnd else span.to
        if (from == span.from && to == span.to) span else span.copy(from = from, to = to, updatedAt = now)
    }.filter { it.to == null || it.to > it.from },
)

fun CycleData.without(entry: Bleed) =
    copy(bleeds = bleeds.filter { it.id != entry.id }, worship = worship.filter { it.bleedId != entry.id })

/** Prayer goes on from [at]. */
fun CycleData.resume(at: Instant) = copy(
    worship = worship.map { if (it.to == null && it.from < at) it.copy(to = at, updatedAt = at) else it }
        .filter { it.to != null || it.from < at },
)

fun CycleData.withStatus(span: WorshipSpan, status: Worship, now: Instant) =
    copy(worship = worship.map { if (it.id == span.id) it.copy(status = status, updatedAt = now) else it })

/** One stretch becomes two, for instance ten days of haiz and istihaza after it. */
fun CycleData.split(span: WorshipSpan, at: Instant, newId: String, now: Instant): CycleData {
    if (at <= span.from || (span.to != null && at >= span.to)) return this
    return copy(
        worship = (
            worship.map { if (it.id == span.id) it.copy(to = at, updatedAt = now) else it } +
                span.copy(id = newId, from = at, status = Worship.UNRESOLVED, updatedAt = now)
            ).sortedByDescending { it.from },
    )
}

fun CycleData.withDay(day: DayLog) = copy(
    days = (days.filter { it.date != day.date } + listOfNotNull(day.takeIf { !it.isEmpty })).sortedByDescending { it.date },
)