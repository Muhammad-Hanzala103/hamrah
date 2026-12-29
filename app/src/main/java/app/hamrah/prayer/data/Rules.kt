// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import java.time.Instant

enum class TripStage { PLANNED, TRAVELLING, AT_DESTINATION, FINISHED }

/** The unsure ones say what is missing instead of guessing. */
enum class SafarRuling {
    QASR, FULL_PLANNED, FULL_SHORT_DISTANCE, FULL_HOMETOWN, FULL_LONG_STAY, FULL_FINISHED, UNSURE_DISTANCE, UNSURE_NEAR_LIMIT, UNSURE_STAY,
}

object SafarRules {
    /** 57.5 miles, the distance given in Fatawa Razawiyya. */
    const val MIN_DISTANCE_KM = 92
    const val LONG_STAY_DAYS = 15

    /** Stands for a distance or a stay that was left open. */
    const val UNKNOWN = -1

    /** The limit is given in days of walking; this close to it the way of counting decides. */
    private val NEAR_LIMIT = 85..97

    /** Without [now] the trip counts as begun. */
    fun stage(trip: Trip, now: Instant = Instant.MAX): TripStage = when {
        trip.departedAt > now -> TripStage.PLANNED
        trip.returnedAt != null -> TripStage.FINISHED
        trip.leftForReturnAt != null -> TripStage.TRAVELLING
        trip.arrivedAt != null -> TripStage.AT_DESTINATION
        else -> TripStage.TRAVELLING
    }

    /** Qasr shortens the four-rakat farz to two; Fajr, Maghrib and Witr never change. */
    fun ruling(trip: Trip, now: Instant = Instant.MAX): SafarRuling = when {
        stage(trip, now) == TripStage.PLANNED -> SafarRuling.FULL_PLANNED
        stage(trip, now) == TripStage.FINISHED -> SafarRuling.FULL_FINISHED
        // At home, or settled for half a month, the prayer is full however far it was.
        stage(trip, now) == TripStage.AT_DESTINATION && trip.destinationIsHometown -> SafarRuling.FULL_HOMETOWN
        stage(trip, now) == TripStage.AT_DESTINATION && trip.plannedStayDays >= LONG_STAY_DAYS -> SafarRuling.FULL_LONG_STAY
        trip.distanceKm < 0 -> SafarRuling.UNSURE_DISTANCE
        trip.distanceKm in NEAR_LIMIT -> SafarRuling.UNSURE_NEAR_LIMIT
        trip.distanceKm < MIN_DISTANCE_KM -> SafarRuling.FULL_SHORT_DISTANCE
        stage(trip, now) == TripStage.TRAVELLING -> SafarRuling.QASR
        trip.plannedStayDays < 0 -> SafarRuling.UNSURE_STAY
        else -> SafarRuling.QASR
    }
}

/** Times of a trip must follow each other. */
fun Trip.isInOrder(): Boolean =
    listOfNotNull(departedAt, arrivedAt, leftForReturnAt, returnedAt).zipWithNext().all { (a, b) -> a <= b }

object Bmi {
    /** Kilograms by height in metres squared; null while one of them is missing. */
    fun of(weightGrams: Int, heightCm: Int): Double? =
        if (weightGrams <= 0 || heightCm <= 0) null else weightGrams / 1000.0 / (heightCm / 100.0).let { it * it }
}
