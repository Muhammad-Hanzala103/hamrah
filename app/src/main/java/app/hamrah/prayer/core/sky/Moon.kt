// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.core.sky

import app.hamrah.prayer.core.Native
import app.hamrah.prayer.core.time.GeoPoint
import app.hamrah.prayer.core.time.TimeWindow
import java.time.Instant
import kotlin.math.floor

/** Stored nowhere; order follows the lunar month. */
enum class MoonPhase {
    NEW, WAXING_CRESCENT, FIRST_QUARTER, WAXING_GIBBOUS, FULL, WANING_GIBBOUS, LAST_QUARTER, WANING_CRESCENT
}

/** Where the moon stands and how much of it is lit; calculated in Rust, see core/src/moon.rs. Good to a few minutes. */
object Moon {
    private const val FULL = 180.0
    private const val NEW = 0.0

    /** Fraction of the disc that is lit, 0 to 1. */
    fun illumination(at: Instant): Double = Native.moonIllumination(at.toEpochMilli())

    /** Angle ahead of the sun, 0 to 360. */
    private fun elongation(at: Instant): Double = Native.moonElongation(at.toEpochMilli())

    fun phase(at: Instant): MoonPhase = MoonPhase.entries[floor((elongation(at) + 22.5) / 45.0).toInt() % 8]

    /**
     * Whether the thin crescent may be seen on the evening of [sunset]: null outside the three days after new moon.
     * Rough limits of height and distance from the sun. Only a sighting decides the month.
     */
    fun crescent(sunset: Instant, place: GeoPoint): Crescent? {
        val elongation = elongation(sunset)
        if (elongation !in 0.0..40.0) return null
        val height = altitude(sunset, place)
        return when {
            height >= 10 && elongation >= 12 -> Crescent.LIKELY
            height >= 5 && elongation >= 8 -> Crescent.HARD
            else -> Crescent.UNLIKELY
        }
    }

    fun nextFull(after: Instant): Instant = Instant.ofEpochMilli(Native.moonNext(after.toEpochMilli(), FULL))

    fun nextNew(after: Instant): Instant = Instant.ofEpochMilli(Native.moonNext(after.toEpochMilli(), NEW))

    /** Altitude above the horizon in degrees as seen from [place]. */
    fun altitude(at: Instant, place: GeoPoint): Double = Native.moonAltitude(at.toEpochMilli(), place.latitude, place.longitude)

    /** First stretch between [from] and [to] in which the moon can be seen in a clear sky. */
    fun visibleWindow(from: Instant, to: Instant, place: GeoPoint): TimeWindow? =
        Native.moonVisible(from.toEpochMilli(), to.toEpochMilli(), place.latitude, place.longitude)
            ?.let { TimeWindow(Instant.ofEpochMilli(it[0]), Instant.ofEpochMilli(it[1])) }

    /** When the moon rises and sets between [from] and [to]; about once a day each, and now and then not at all. */
    fun riseAndSet(from: Instant, to: Instant, place: GeoPoint): Pair<Instant?, Instant?> {
        val found = Native.moonRiseAndSet(from.toEpochMilli(), to.toEpochMilli(), place.latitude, place.longitude)
        fun at(index: Int) = found[index].takeIf { it != Long.MIN_VALUE }?.let(Instant::ofEpochMilli)
        return at(0) to at(1)
    }
}

enum class Crescent { LIKELY, HARD, UNLIKELY }
