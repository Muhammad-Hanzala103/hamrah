// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import app.hamrah.prayer.core.time.Prayer
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.time.DayOfWeek

/**
 * The farz prayers of some days. Every prayer is counted once, on the day it belongs to: one that
 * was made up later moves from [due] to [madeUp] and never adds to the total.
 */
data class Totals(
    /** Farz prayers whose time is over, without exempt ones. This is what percentages refer to. */
    val expected: Int = 0,
    val onTime: Int = 0,
    val madeUp: Int = 0,
    /** Confirmed as missed and still owed. */
    val due: Int = 0,
    /** Time over, nothing entered. This is not the same as missed. */
    val open: Int = 0,
    val witr: Int = 0,
    val nafl: Int = 0,
    /** On-time prayers of each farz, in the order of [Prayer.farz]. */
    val byPrayer: Map<Prayer, Int> = emptyMap(),
) {
    val prayed get() = onTime + madeUp

    operator fun plus(other: Totals) = Totals(
        expected + other.expected, onTime + other.onTime, madeUp + other.madeUp, due + other.due, open + other.open,
        witr + other.witr, nafl + other.nafl,
        Prayer.farz.associateWith { (byPrayer[it] ?: 0) + (other.byPrayer[it] ?: 0) },
    )
}

enum class Span { DAY, WEEK, MONTH, YEAR, ALL }

object Reports {
    /** The first and last day of the stretch around [day], never later than [today]. */
    fun range(span: Span, day: LocalDate, today: LocalDate, first: LocalDate?): ClosedRange<LocalDate> {
        val from = when (span) {
            Span.DAY -> day
            Span.WEEK -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            Span.MONTH -> day.withDayOfMonth(1)
            Span.YEAR -> day.withDayOfYear(1)
            Span.ALL -> minOf(first ?: today, today)
        }
        val to = when (span) {
            Span.DAY -> day
            Span.WEEK -> from.plusDays(6)
            Span.MONTH -> day.with(TemporalAdjusters.lastDayOfMonth())
            Span.YEAR -> day.with(TemporalAdjusters.lastDayOfYear())
            Span.ALL -> today
        }
        return from..maxOf(from, minOf(to, today))
    }

    /**
     * Days before the first entry are left out, since the app was not in use then. [isOver] tells
     * whether the time of a prayer has passed, [isExempt] whether it was not expected at all.
     */
    fun totals(
        entries: List<PrayerEntry>,
        days: ClosedRange<LocalDate>,
        isOver: (LocalDate, Prayer) -> Boolean,
        isExempt: (LocalDate, Prayer) -> Boolean = { _, _ -> false },
    ): Totals {
        val first = entries.filter { !it.deleted }.minOfOrNull { it.date } ?: return Totals()
        val known = entries.filter { !it.deleted && it.date in days }.associateBy { it.date to it.prayer }
        var totals = Totals(
            witr = known.values.count { it.prayer == Prayer.WITR && it.prayedAt != null },
            nafl = known.values.count { !it.prayer.hasQaza && it.prayedAt != null },
        )
        val byPrayer = Prayer.farz.associateWithTo(mutableMapOf()) { 0 }
        var day = maxOf(days.start, first)
        while (day <= days.endInclusive) {
            for (prayer in Prayer.farz) {
                val status = known[day to prayer]?.status
                if (status == null && (isExempt(day, prayer) || !isOver(day, prayer))) continue
                totals = when (status) {
                    PrayerStatus.ADA -> totals.copy(onTime = totals.onTime + 1).also { byPrayer[prayer] = byPrayer.getValue(prayer) + 1 }
                    PrayerStatus.QAZA_DONE -> totals.copy(madeUp = totals.madeUp + 1)
                    PrayerStatus.QAZA_DUE -> totals.copy(due = totals.due + 1)
                    null -> totals.copy(open = totals.open + 1)
                }.copy(expected = totals.expected + 1)
            }
            day = day.plusDays(1)
        }
        return totals.copy(byPrayer = byPrayer)
    }

    /** Days on which all five were prayed in time. */
    fun fullDays(entries: List<PrayerEntry>): Set<LocalDate> =
        entries.filter { !it.deleted && it.prayer.isFarz && it.status == PrayerStatus.ADA }.groupingBy { it.date }.eachCount()
            .filterValues { it == Prayer.farz.size }.keys

    /**
     * Days in a row on which everybody prayed all five in time, from entries that each of them shows.
     * Pauses are left out on purpose: the number would otherwise tell one person about another's.
     */
    fun jointStreak(everybody: List<List<PrayerEntry>>, today: LocalDate): Int {
        val all = everybody.map(::fullDays).reduceOrNull { one, other -> one intersect other } ?: return 0
        val last = if (today in all) today else today.minusDays(1)
        return generateSequence(last) { it.minusDays(1) }.takeWhile { it in all }.count()
    }

    /** Prayers on time per day, for a chart. Null for days before the first entry or still to come. */
    fun perDay(entries: List<PrayerEntry>, days: ClosedRange<LocalDate>): List<Pair<LocalDate, Int?>> {
        val first = entries.filter { !it.deleted }.minOfOrNull { it.date }
        val counts = entries.filter { !it.deleted && it.prayer.isFarz && it.status == PrayerStatus.ADA }.groupingBy { it.date }.eachCount()
        return generateSequence(days.start) { it.plusDays(1) }.takeWhile { it <= days.endInclusive }
            .map { it to if (first == null || it < first) null else counts[it] ?: 0 }.toList()
    }
}

/** The five prayers of one day in a few numbers, for the home screen, the widget and the notification. */
data class DaySummary(val done: Int, val madeUp: Int, val missed: Int, val remaining: Int) {
    companion object {
        fun of(entries: List<PrayerEntry>): DaySummary {
            val farz = entries.filter { it.prayer.isFarz && !it.deleted }
            val done = farz.count { it.status == PrayerStatus.ADA }
            val madeUp = farz.count { it.status == PrayerStatus.QAZA_DONE }
            val missed = farz.count { it.status == PrayerStatus.QAZA_DUE }
            return DaySummary(done, madeUp, missed, Prayer.farz.size - done - madeUp - missed)
        }
    }
}

/** Days until the treat; the goal starts again after it was reached. */
fun Reward.daysLeft(streak: Int): Int = if (goalDays <= 0) 0 else goalDays - streak % goalDays

/** True on the very day a goal was reached. */
fun Reward.isReached(streak: Int): Boolean = goalDays > 0 && streak > 0 && streak % goalDays == 0