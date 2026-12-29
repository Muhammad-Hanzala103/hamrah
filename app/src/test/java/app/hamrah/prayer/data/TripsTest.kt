// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripsTest {
    private val zone = ZoneId.of("Asia/Karachi")
    private fun at(date: String, hour: Int = 9): Instant = LocalDate.parse(date).atTime(hour, 0).atZone(zone).toInstant()

    private fun trip(from: String, to: String, left: String, back: String?, km: Int = 100) = Trip(
        id = "$from$to$left", ownerId = "a", origin = from, destination = to, distanceKm = km, destinationIsHometown = false,
        plannedStayDays = SafarRules.UNKNOWN, departedAt = at(left), arrivedAt = null, leftForReturnAt = null,
        returnedAt = back?.let { at(it, 20) }, updatedAt = at(back ?: left),
    )

    private val trips = listOf(
        trip("Islamabad", "Lahore", "2025-12-30", "2026-01-02", 380),
        trip("Islamabad", "Rohtas Fort, Jhelum", "2026-03-01", "2026-03-01", 130),
        trip("Islamabad", "Lahore", "2026-05-01", "2026-05-03", 375),
        trip("Islamabad", "Murree", "2026-12-01", null, 60),
    )

    @Test
    fun `finished trips add up, the open one does not count`() {
        val totals = Trips.totals(trips, zone)
        assertEquals(TripTotals(3, 2 * (380 + 130 + 375), 4 + 1 + 3, "Lahore"), totals)
        assertNull(Trips.totals(trips.take(1), zone).often)
        assertEquals(TripTotals(0, 0, 0, null), Trips.totals(emptyList(), zone))
    }

    @Test
    fun `an unknown distance adds nothing`() {
        assertEquals(0, Trips.kilometres(trip("A", "B", "2026-01-01", "2026-01-02", SafarRules.UNKNOWN)))
    }

    @Test
    fun `newest first within years`() {
        val years = Trips.byYear(trips, zone)
        assertEquals(listOf(2026, 2025), years.keys.toList())
        assertEquals(listOf("Murree", "Lahore", "Rohtas Fort, Jhelum"), years.getValue(2026).map { it.destination })
    }

    @Test
    fun `the last distance of the same way is taken in both directions`() {
        assertEquals(375, Trips.knownKilometres(trips, "islamabad ", "Lahore"))
        assertEquals(375, Trips.knownKilometres(trips, "Lahore", "Islamabad"))
        assertNull(Trips.knownKilometres(trips, "Lahore", "Murree"))
    }

    @Test
    fun `the distance is estimated between towns of the list only`() {
        assertTrue(Trips.estimate("Islamabad", "Lahore")!! in 300..420)
        assertEquals(Trips.estimate("Islamabad", "Jhelum"), Trips.estimate("Islamabad", "Rohtas Fort, Jhelum"))
        assertEquals(Trips.estimate("Islamabad", "Lahore"), Trips.estimate("اسلام آباد", "لاہور"))
        assertNull(Trips.estimate("Islamabad", "Hostel"))
        assertNull(Trips.estimate("Islamabad", "Islamabad"))
    }

    @Test
    fun `steps are taken back one by one`() {
        val whole = trips[0].copy(arrivedAt = at("2025-12-31"), leftForReturnAt = at("2026-01-01"))
        assertEquals(TripStep.entries.toSet(), Trips.done(whole))
        val steps = generateSequence(whole) { Trips.undo(it) }.map { Trips.done(it).size }.toList()
        assertEquals(listOf(4, 3, 2, 1), steps)
    }

    @Test
    fun `days to the planned return`() {
        val trip = trips[3].copy(plannedReturnAt = at("2026-12-05"))
        assertEquals(3, Trips.daysToReturn(trip, LocalDate.parse("2026-12-02"), zone))
        assertEquals(-1, Trips.daysToReturn(trip, LocalDate.parse("2026-12-06"), zone))
        assertNull(Trips.daysToReturn(trips[3], LocalDate.parse("2026-12-06"), zone))
    }
}
