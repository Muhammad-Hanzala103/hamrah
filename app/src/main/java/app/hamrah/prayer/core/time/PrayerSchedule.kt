// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.core.time

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Stored by name in the database and in the cloud: never rename an entry. */
enum class Prayer(val isFarz: Boolean, val hasQaza: Boolean) {
    FAJR(true, true),
    ZUHR(true, true),
    ASR(true, true),
    MAGHRIB(true, true),
    ISHA(true, true),
    /** Wajib in Hanafi fiqh, so a missed Witr is also made up. */
    WITR(false, true),
    TAHAJJUD(false, false),
    ISHRAQ(false, false),
    CHASHT(false, false),
    AWWABEEN(false, false),
    ;

    companion object {
        val farz: List<Prayer> = entries.filter { it.isFarz }
    }
}

data class PrayerSlot(val date: LocalDate, val prayer: Prayer, val window: TimeWindow)

/**
 * Maps clock time to prayers. A prayer day runs from Fajr to the next Fajr, so Isha prayed
 * at 1 AM belongs to the previous date.
 */
class PrayerSchedule(private val clockZone: () -> ZoneId) {
    constructor(zone: ZoneId) : this({ zone })

    /** The zone of the phone, which moves along on a journey. */
    val zone: ZoneId get() = clockZone()

    @Volatile
    var rules: TimeRules = TimeRules()

    /** The owner's corrections in minutes, kept in step with the settings by the application. */
    @Volatile
    var minutes: Map<Prayer, Int> = emptyMap()

    fun times(date: LocalDate, place: GeoPoint): DayTimes = PrayerTimeCalculator.calculate(date, place, rules).corrected(minutes)

    fun prayerDate(now: Instant, place: GeoPoint): LocalDate {
        val date = now.atZone(zone).toLocalDate()
        return if (now < times(date, place).fajr) date.minusDays(1) else date
    }

    fun window(prayer: Prayer, times: DayTimes): TimeWindow = when (prayer) {
        Prayer.FAJR -> TimeWindow(times.fajr, times.sunrise)
        Prayer.ZUHR -> TimeWindow(times.zuhr, times.asr)
        Prayer.ASR -> TimeWindow(times.asr, times.maghrib)
        Prayer.MAGHRIB, Prayer.AWWABEEN -> TimeWindow(times.maghrib, times.isha)
        Prayer.ISHA, Prayer.WITR, Prayer.TAHAJJUD -> TimeWindow(times.isha, times.nextFajr)
        Prayer.ISHRAQ, Prayer.CHASHT -> TimeWindow(times.ishraqStart, times.dahwaKubra)
    }

    /** The farz prayer whose time it is now, or null between sunrise and Zuhr. */
    fun current(now: Instant, place: GeoPoint): PrayerSlot? =
        farzSlots(prayerDate(now, place), place).firstOrNull { now in it.window }

    fun next(now: Instant, place: GeoPoint): PrayerSlot {
        val date = prayerDate(now, place)
        return (farzSlots(date, place) + farzSlots(date.plusDays(1), place))
            .first { it.window.start > now }
    }

    /** Next moment at which [current] or [next] changes. */
    fun nextBoundary(now: Instant, place: GeoPoint): Instant =
        listOfNotNull(current(now, place)?.window?.end, next(now, place).window.start).min()

    /** Turns a picked clock time into an instant within the prayer day of [times]. */
    fun resolve(time: LocalTime, times: DayTimes): Instant {
        val sameDate = times.date.atTime(time).atZone(zone).toInstant()
        return if (sameDate < times.fajr) {
            times.date.plusDays(1).atTime(time).atZone(zone).toInstant()
        } else {
            sameDate
        }
    }

    private fun farzSlots(date: LocalDate, place: GeoPoint): List<PrayerSlot> {
        val times = times(date, place)
        return Prayer.farz.map { PrayerSlot(date, it, window(it, times)) }
    }
}
