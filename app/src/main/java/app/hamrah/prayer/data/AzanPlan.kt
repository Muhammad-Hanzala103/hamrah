// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.core.time.TimeWindow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.Serializable

/** What happens in place of the Azan where the plan keeps it quiet. Stored by name, as is the one below: never rename an entry. */
enum class Instead { SILENT, VIBRATE, SHORT, NOTHING }

enum class AwayName { UNIVERSITY, WORK, CLASS, SLEEP, OTHER }

/** A time that comes back every week, from leaving home until being back. Ending before it begins, it runs into the next day. */
@Serializable
data class AwayTime(
    val id: String,
    val name: AwayName = AwayName.UNIVERSITY,
    val on: Boolean = true,
    /** Monday is 1, Sunday is 7. */
    val days: Set<Int> = setOf(1, 2, 3, 4, 5),
    /** Minutes after midnight. */
    val from: Int = 8 * 60,
    val until: Int = 16 * 60,
    /** So many minutes more, for days on which the way home takes longer. */
    val later: Int = 0,
    val instead: Instead = Instead.SILENT,
)

/** On which days of the week the Azan is heard. It only ever takes the sound away; whether a prayer has one is chosen with its reminder. */
@Serializable
data class AzanPlan(
    /** By day of the week. */
    val off: Map<Int, Set<Prayer>> = emptyMap(),
    val away: List<AwayTime> = emptyList(),
    /** For [off] and [quietDay]. */
    val instead: Instead = Instead.SILENT,
    /** No Azan at all on this one day. */
    @Serializable(LocalDateSerializer::class) val quietDay: LocalDate? = null,
    /** Up to and with this day nobody is away. */
    @Serializable(LocalDateSerializer::class) val holidayUntil: LocalDate? = null,
    /** When "I am back" was last tapped, in milliseconds. */
    val backAt: Long = 0,
    /** Also while the phone is silent or on "Do not disturb". */
    val throughSilent: Boolean = true,
    /** In percent. While the Azan is heard the alarm volume is at least this high; 0 leaves it alone. */
    val minVolume: Int = 50,
)

enum class QuietReason { TODAY, WEEKDAY, AWAY }

/** Why the Azan is not heard, and what comes in its place. */
data class Quieted(val reason: QuietReason, val instead: Instead, val away: AwayTime? = null)

/** The time that [away] covers when it begins on [date]; null when it does not. */
fun AzanPlan.spanOf(away: AwayTime, date: LocalDate, zone: ZoneId): TimeWindow? {
    if (!away.on || date.dayOfWeek.value !in away.days || holidayUntil?.let { date <= it } == true) return null
    fun at(day: LocalDate, minute: Int) = day.atTime(minute / 60, minute % 60).atZone(zone).toInstant()
    val end = at(if (away.until <= away.from) date.plusDays(1) else date, away.until).plusSeconds(away.later * 60L)
    return TimeWindow(at(date, away.from), end)
}

/** Where the person is at [at] by this plan, with the time it began and ends; null when at home. */
fun AzanPlan.awayAt(at: Instant, zone: ZoneId): Pair<AwayTime, TimeWindow>? {
    val date = at.atZone(zone).toLocalDate()
    return away.flatMap { time -> listOf(date.minusDays(1), date).mapNotNull { day -> spanOf(time, day, zone)?.let { time to it } } }
        .filter { (_, span) -> at in span && Instant.ofEpochMilli(backAt).let { it < span.start || it > at } }
        .maxByOrNull { (_, span) -> span.end }
}

/** Null when the Azan of [prayer], which belongs to the day [date] and comes at [at], is heard. */
fun AzanPlan.quiets(at: Instant, date: LocalDate, prayer: Prayer, zone: ZoneId): Quieted? = when {
    quietDay == date -> Quieted(QuietReason.TODAY, instead)
    prayer in off[date.dayOfWeek.value].orEmpty() -> Quieted(QuietReason.WEEKDAY, instead)
    else -> awayAt(at, zone)?.let { (time, _) -> Quieted(QuietReason.AWAY, time.instead, time) }
}

/** The same with [prayer] of this [weekday] on or off. */
fun AzanPlan.with(weekday: Int, prayer: Prayer, heard: Boolean): AzanPlan {
    val rest = off[weekday].orEmpty().let { if (heard) it - prayer else it + prayer }
    return copy(off = if (rest.isEmpty()) off - weekday else off + (weekday to rest))
}
