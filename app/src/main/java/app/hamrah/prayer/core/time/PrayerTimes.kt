// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.core.time

import app.hamrah.prayer.core.Native
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

data class GeoPoint(val latitude: Double, val longitude: Double) {
    companion object {
        /** Typed coordinates in decimal degrees; null when they are not a place on earth. */
        fun parse(latitude: String, longitude: String): GeoPoint? {
            fun number(text: String) = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
            val point = GeoPoint(number(latitude) ?: return null, number(longitude) ?: return null)
            return point.takeIf { it.latitude in -89.0..89.0 && it.longitude in -180.0..180.0 }
        }
    }
}

data class TimeWindow(val start: Instant, val end: Instant) {
    operator fun contains(instant: Instant): Boolean = instant >= start && instant < end
}

/** All timings of one Gregorian day at one place, by the [TimeRules] it was asked with. */
data class DayTimes(
    val date: LocalDate,
    val fajr: Instant,
    val sunrise: Instant,
    /** Midpoint of Fajr and sunset; prayer is makrooh from here until Zuhr begins. */
    val dahwaKubra: Instant,
    val zuhr: Instant,
    val asr: Instant,
    val maghrib: Instant,
    val isha: Instant,
    val nextFajr: Instant,
    /** Far in the north or south the sun does not give every time on every day; a rule took its place. */
    val isEstimated: Boolean = false,
) {
    /** Ishraq opens once the sun has risen clear of the makrooh period. */
    val ishraqStart: Instant = sunrise + MAKROOH_MARGIN

    /** Chasht is preferred after a quarter of the day has passed. */
    val chashtPreferredStart: Instant =
        sunrise + Duration.between(sunrise, maghrib).dividedBy(4)

    /** Half of the night from sunset to Fajr; Isha is best prayed before it. */
    val middleOfNight: Instant = maghrib + Duration.between(maghrib, nextFajr).dividedBy(2)

    /** Last third of the night, the preferred part for Tahajjud. */
    val lastThirdOfNight: Instant =
        nextFajr - Duration.between(maghrib, nextFajr).dividedBy(3)

    val makroohWindows: List<TimeWindow> = listOf(
        TimeWindow(sunrise, sunrise + MAKROOH_MARGIN),
        TimeWindow(dahwaKubra, zuhr),
        TimeWindow(maghrib - MAKROOH_MARGIN, maghrib),
    )

    companion object {
        val MAKROOH_MARGIN: Duration = Duration.ofMinutes(20)
    }
}

/** Small corrections move the start of a prayer. Sunrise and midday stay as calculated. */
fun DayTimes.corrected(minutes: Map<Prayer, Int>): DayTimes {
    if (minutes.isEmpty()) return this
    fun Instant.plus(prayer: Prayer) = plus(Duration.ofMinutes((minutes[prayer] ?: 0).toLong()))
    return copy(
        fajr = fajr.plus(Prayer.FAJR), zuhr = zuhr.plus(Prayer.ZUHR), asr = asr.plus(Prayer.ASR),
        maghrib = maghrib.plus(Prayer.MAGHRIB), isha = isha.plus(Prayer.ISHA), nextFajr = nextFajr.plus(Prayer.FAJR),
    )
}

/** Dawn and dusk by how far the sun is below the horizon: 6 degrees civil, 12 nautical. */
data class Twilight(val civilDawn: Instant, val civilDusk: Instant, val nauticalDawn: Instant, val nauticalDusk: Instant)

/** The position of the sun is calculated in Rust, see core/src/sun.rs. */
object PrayerTimeCalculator {
    private fun raw(date: LocalDate, place: GeoPoint, rules: TimeRules): LongArray {
        val method = rules.method
        val minutes = if (method.minutes == 0) 0 else rules.ishaMinutes(HijriCalendar.of(date, 0).month == HijriCalendar.RAMADAN)
        return Native.prayerTimes(
            date.toEpochDay(), place.latitude, place.longitude, method.fajr, method.isha, minutes.toDouble(), method.maghrib, rules.asr.shadow, rules.night.ordinal,
        )
    }

    private fun LongArray.at(index: Int): Instant = Instant.ofEpochSecond(this[index])

    fun twilight(date: LocalDate, place: GeoPoint): Twilight = raw(date, place, TimeRules()).let { Twilight(it.at(8), it.at(9), it.at(10), it.at(11)) }

    fun calculate(date: LocalDate, place: GeoPoint, rules: TimeRules = TimeRules()): DayTimes {
        val day = raw(date, place, rules)
        val fajr = day.at(0)
        val sunset = day.at(4)
        return DayTimes(
            date = date,
            fajr = fajr,
            sunrise = day.at(1),
            dahwaKubra = fajr + Duration.between(fajr, sunset).dividedBy(2),
            // At noon itself the sun has not yet begun to go down.
            zuhr = day.at(2) + Duration.ofMinutes(1),
            asr = day.at(3),
            maghrib = day.at(5),
            isha = day.at(6),
            nextFajr = day.at(7),
            isEstimated = day[12] != 0L,
        )
    }
}
