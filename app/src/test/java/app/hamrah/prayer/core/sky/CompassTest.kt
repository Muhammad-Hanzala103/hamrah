// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.core.sky

import app.hamrah.prayer.core.time.GeoPoint
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompassTest {
    @Test
    fun `the turn takes the short way across north`() {
        assertEquals(20.0, Compass.turn(10.0, 350.0), 1e-9)
        assertEquals(-20.0, Compass.turn(350.0, 10.0), 1e-9)
        assertEquals(0.0, Compass.turn(360.0, 0.0), 1e-9)
        for (bearing in 0..359 step 7) for (heading in 0..359 step 11) {
            val turn = Compass.turn(bearing.toDouble(), heading.toDouble())
            assertTrue(turn >= -180 && turn < 180)
            assertEquals(bearing.toDouble(), Compass.normalize(heading + turn), 1e-6)
        }
    }

    @Test
    fun `the declination is added once and to the east`() {
        assertEquals(258.5, Compass.trueHeading(255.0, 3.5), 1e-9)
        assertEquals(1.0, Compass.trueHeading(358.0, 3.0), 1e-9)
        assertEquals(359.0, Compass.trueHeading(1.0, -2.0), 1e-9)
    }

    /** The matrix of a phone lying flat whose own upper edge points to [azimuth]. */
    private fun flat(azimuth: Double): FloatArray {
        val a = Math.toRadians(azimuth)
        val (s, c) = kotlin.math.sin(a).toFloat() to kotlin.math.cos(a).toFloat()
        return floatArrayOf(c, s, 0f, -s, c, 0f, 0f, 0f, 1f)
    }

    @Test
    fun `turning the picture moves the heading by a quarter each time`() {
        for (azimuth in 0..350 step 10) for (turns in 0..3) {
            val expected = Compass.normalize(azimuth + turns * 90.0)
            val heading = Compass.heading(flat(azimuth.toDouble()), turns)!!
            assertEquals("$azimuth turned $turns", 0.0, Compass.turn(expected, heading), 1e-3)
        }
    }

    @Test
    fun `a phone held up straight has no heading instead of a wrong one`() {
        // The upper edge looks at the sky, the back of the phone to the north.
        val upright = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f)
        assertNull(Compass.heading(upright, 0))
        assertEquals(90.0, Compass.heading(upright, 1)!!, 1e-3)
    }

    @Test
    fun `the bearing follows the place and not a city`() {
        val islamabad = GeoPoint(33.6844, 73.0479)
        val karachi = GeoPoint(24.8607, 67.0011)
        assertEquals(255.9, Qibla.bearing(islamabad), 1.0)
        assertEquals(267.5, Qibla.bearing(karachi), 1.0)
        assertEquals(58.5, Qibla.bearing(GeoPoint(40.7128, -74.0060)), 0.5)
        // From all sides of the Kaaba, and when crossing its line of longitude.
        assertEquals(180.0, Qibla.bearing(GeoPoint(30.0, 39.826206)), 1e-6)
        assertEquals(0.0, Compass.turn(Qibla.bearing(GeoPoint(10.0, 39.826206)), 0.0), 1e-6)
        assertEquals(0.0, Compass.turn(Qibla.bearing(GeoPoint(30.0, 39.8)), Qibla.bearing(GeoPoint(30.0, 39.85))), 1.0)
        assertEquals(3_500.0, Qibla.distanceKm(islamabad), 150.0)
        assertEquals(0.0, Qibla.distanceKm(GeoPoint(21.422487, 39.826206)), 1e-6)
    }

    @Test
    fun `smoothing does not swing through south`() {
        assertEquals(2.0, Compass.smooth(358.0, 18.0), 1e-9)
        assertEquals(358.0, Compass.smooth(2.0, 342.0), 1e-9)
        assertEquals(90.0, Compass.smooth(null, 450.0), 1e-9)
    }

    @Test
    fun `aligned only near the direction`() {
        assertTrue(Compass.isAligned(Compass.turn(2.0, 359.0)))
        assertFalse(Compass.isAligned(Compass.turn(10.0, 359.0)))
        assertFalse(Compass.isAligned(-180.0))
    }

    @Test
    fun `magnets and a tilted phone are noticed`() {
        assertFalse(Compass.isDisturbed(20f, 5f, -44f))
        assertTrue(Compass.isDisturbed(150f, 0f, 0f))
        assertTrue(Compass.isDisturbed(2f, 2f, 2f))
        assertEquals(0.0, Compass.tilt(0f, 0f, 9.81f), 1e-3)
        assertEquals(90.0, Compass.tilt(0f, 9.81f, 0f), 1e-3)
        assertEquals(0.0, Compass.tilt(0f, 0f, 0f), 1e-9)
    }

    @Test
    fun `the crescent is only spoken of right after new moon`() {
        val place = GeoPoint(33.6844, 73.0479)
        val new = Moon.nextNew(Instant.parse("2027-01-01T00:00:00Z"))
        assertNull(Moon.crescent(new.plus(10, ChronoUnit.DAYS), place))
        assertNull(Moon.crescent(new.minus(2, ChronoUnit.DAYS), place))
        assertNotNull(Moon.crescent(new.plus(30, ChronoUnit.HOURS), place))
        // An hour after new moon nobody can see it, wherever the moon stands.
        assertEquals(Crescent.UNLIKELY, Moon.crescent(new.plus(1, ChronoUnit.HOURS), place))
    }

    @Test
    fun `typed coordinates`() {
        assertEquals(GeoPoint(33.6844, 73.0479), GeoPoint.parse(" 33,6844", "73.0479 "))
        for ((latitude, longitude) in listOf("" to "73", "33" to "x", "91" to "10", "33" to "181", "NaN" to "73")) {
            assertNull("$latitude/$longitude", GeoPoint.parse(latitude, longitude))
        }
    }
}