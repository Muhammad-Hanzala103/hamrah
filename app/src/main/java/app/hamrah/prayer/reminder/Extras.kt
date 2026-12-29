// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.reminder

import app.hamrah.prayer.core.time.DayTimes
import app.hamrah.prayer.core.time.HijriCalendar
import app.hamrah.prayer.core.time.IslamicDay
import app.hamrah.prayer.core.time.PrayerSchedule
import app.hamrah.prayer.core.time.Surety
import app.hamrah.prayer.data.Extra
import app.hamrah.prayer.data.FastRules
import app.hamrah.prayer.data.Settings
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** Several can fall on the same minute. [date] is the day they belong to. */
data class ExtraReminder(val at: Instant, val kinds: Set<Extra>, val date: LocalDate)

/** The next of the chosen small reminders; those about worship stay away during a pause. */
fun nextExtra(now: Instant, settings: Settings, schedule: PrayerSchedule, isPaused: (Instant) -> Boolean = { false }): ExtraReminder? {
    val chosen = settings.notices.extras
    if (chosen.isEmpty()) return null
    val today = now.atZone(schedule.zone).toLocalDate()
    // Yesterday counts too: the last part of its night is after midnight.
    val days = (-1L..370L).asSequence().map { today.plusDays(it) }.map { date ->
        extrasOf(date, chosen, settings, schedule).filter { (kind, at) -> at > now && !(kind.isWorship && isPaused(at)) }
            .map { (kind, at) -> Triple(kind, at, date) }
    }
    val found = days.windowed(2, partialWindows = true).firstOrNull { it.first().isNotEmpty() }?.flatten() ?: return null
    val first = found.minOf { it.second }
    val due = found.filter { it.second == first }
    return ExtraReminder(first, due.mapTo(mutableSetOf()) { it.first }, due.first().third)
}

/** When each of [chosen] appears on [date]; most have something to say only on some days. */
fun extrasOf(date: LocalDate, chosen: Set<Extra>, settings: Settings, schedule: PrayerSchedule): List<Pair<Extra, Instant>> {
    fun clock(hour: Int, minute: Int = 0) = date.atTime(hour, minute).atZone(schedule.zone).toInstant()
    val times: DayTimes by lazy { schedule.times(date, settings.place) }
    val hijri = HijriCalendar.of(date, settings.hijriOffsetDays)
    val tomorrow = HijriCalendar.of(date.plusDays(1), settings.hijriOffsetDays)
    val inRamadan = hijri.month == HijriCalendar.RAMADAN
    return chosen.flatMap { kind ->
        when (kind) {
            Extra.SEHRI -> if (inRamadan) listOf(times.fajr.minus(Duration.ofMinutes(45))) else emptyList()
            Extra.IFTAR -> if (inRamadan) listOf(times.maghrib.minus(Duration.ofMinutes(10))) else emptyList()
            Extra.MAKROOH -> times.makroohWindows.map { it.start }
            Extra.SPECIAL_DAY -> if (evesOf(date, settings).isNotEmpty()) listOf(clock(17)) else emptyList()
            Extra.WHITE_DAYS -> listOf(clock(20)).filter { startsWhiteDays(tomorrow.month, tomorrow.day) }
            Extra.MONDAY_THURSDAY -> listOf(clock(20)).filter {
                date.plusDays(1).dayOfWeek in listOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY) &&
                    tomorrow.month != HijriCalendar.RAMADAN && !FastRules.isForbidden(tomorrow)
            }
            Extra.KAHF -> if (date.dayOfWeek == DayOfWeek.FRIDAY) listOf(clock(9)) else emptyList()
            Extra.ADHKAR -> listOf(times.fajr.plus(Duration.ofMinutes(30)), times.asr.plus(Duration.ofMinutes(30)))
            Extra.TAHAJJUD -> listOf(times.lastThirdOfNight)
            Extra.OPEN_PRAYERS -> listOf(clock(22, 15))
            Extra.AIR -> listOf(clock(8))
        }.map { kind to it }
    }
}

/** The 13th to 15th. The 13th of Dhul Hijjah still belongs to the days without fasts, so it starts a day later there. */
private fun startsWhiteDays(month: Int, day: Int) = when (month) {
    HijriCalendar.RAMADAN -> false
    12 -> day == 14
    else -> day == 13
}

/** The special days that begin with the evening of [date], without what is only known by its month. */
fun evesOf(date: LocalDate, settings: Settings): List<IslamicDay> =
    HijriCalendar.specialDays(HijriCalendar.of(date.plusDays(1), settings.hijriOffsetDays)).filter { it.surety != Surety.MONTH }
