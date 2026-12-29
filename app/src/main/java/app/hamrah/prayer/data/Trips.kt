// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** What the finished trips add up to. [often] is where most of them led, once it was more than one. */
data class TripTotals(val trips: Int, val kilometres: Int, val days: Int, val often: String?)

/** The four moments of a journey, in their order. */
enum class TripStep { LEFT, ARRIVED, STARTED_BACK, BACK }

object Trips {
    /** Roads wind; by this much they are longer than the straight line, about. */
    private const val ROAD = 1.25

    /** Both ways where the way back was made, too. */
    fun kilometres(trip: Trip): Int = if (trip.distanceKm < 0) 0 else trip.distanceKm * (if (trip.returnedAt != null) 2 else 1)

    /** Days away from home, the first and the last included. */
    fun daysAway(trip: Trip, zone: ZoneId, now: Instant): Int {
        val end = trip.returnedAt ?: now
        return ChronoUnit.DAYS.between(trip.departedAt.atZone(zone).toLocalDate(), end.atZone(zone).toLocalDate()).toInt().coerceAtLeast(0) + 1
    }

    fun totals(trips: List<Trip>, zone: ZoneId): TripTotals {
        val done = trips.filter { it.returnedAt != null }
        val often = done.groupingBy { it.destination }.eachCount().maxByOrNull { it.value }?.takeIf { it.value > 1 }?.key
        return TripTotals(done.size, done.sumOf(::kilometres), done.sumOf { daysAway(it, zone, it.returnedAt!!) }, often)
    }

    fun byYear(trips: List<Trip>, zone: ZoneId): Map<Int, List<Trip>> =
        trips.sortedByDescending { it.departedAt }.groupBy { it.departedAt.atZone(zone).year }

    /** As it was entered the last time for the same way, in either direction. */
    fun knownKilometres(trips: List<Trip>, from: String, to: String): Int? = trips.sortedByDescending { it.updatedAt }.firstOrNull {
        it.distanceKm > 0 && (it.origin.same(from) && it.destination.same(to) || it.origin.same(to) && it.destination.same(from))
    }?.distanceKm

    /** Only for towns of the list, and only a guess. A village counts as the town that is named with it. */
    fun estimate(from: String, to: String): Int? {
        val (a, b) = (cityOf(from) ?: return null) to (cityOf(to) ?: return null)
        return if (a == b) null else (Cities.kilometres(a.point, b.point) * ROAD).roundToInt()
    }

    private fun cityOf(name: String): City? = Cities.all.firstOrNull { city -> city.names.any { it.same(name) } }
        ?: name.split(',', '،').drop(1).firstNotNullOfOrNull { part -> Cities.all.firstOrNull { city -> city.names.any { it.same(part) } } }

    private fun String.same(other: String) = trim().equals(other.trim(), ignoreCase = true)

    fun done(trip: Trip): Set<TripStep> = buildSet {
        add(TripStep.LEFT)
        if (trip.arrivedAt != null) add(TripStep.ARRIVED)
        if (trip.leftForReturnAt != null) add(TripStep.STARTED_BACK)
        if (trip.returnedAt != null) add(TripStep.BACK)
    }

    /** One step back after a wrong tap; null when there is none to take back. */
    fun undo(trip: Trip): Trip? = when {
        trip.returnedAt != null -> trip.copy(returnedAt = null)
        trip.leftForReturnAt != null -> trip.copy(leftForReturnAt = null)
        trip.arrivedAt != null -> trip.copy(arrivedAt = null)
        else -> null
    }

    /** Days until the planned way back; negative when it is over. */
    fun daysToReturn(trip: Trip, today: LocalDate, zone: ZoneId): Int? =
        trip.plannedReturnAt?.let { ChronoUnit.DAYS.between(today, it.atZone(zone).toLocalDate()).toInt() }
}
