// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.core.sky

import app.hamrah.prayer.core.time.GeoPoint
import app.hamrah.prayer.core.time.HijriCalendar
import app.hamrah.prayer.core.time.HijriDate
import app.hamrah.prayer.core.time.IslamicDay
import app.hamrah.prayer.core.time.PrayerTimeCalculator
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkyTest {
    private val islamabad = GeoPoint(33.6844, 73.0479)

    @Test
    fun `full moons of 2026 match published times within fifteen minutes`() {
        val published = listOf(
            "2026-01-03T10:03:00Z", "2026-02-01T22:09:00Z", "2026-03-03T11:38:00Z",
            "2026-04-02T02:12:00Z", "2026-05-01T17:23:00Z", "2026-05-31T08:45:00Z",
            "2026-06-29T23:57:00Z", "2026-07-29T14:36:00Z", "2026-08-28T04:18:00Z",
            "2026-09-26T16:49:00Z", "2026-10-26T04:12:00Z", "2026-11-24T14:53:00Z",
            "2026-12-24T01:28:00Z",
        ).map(Instant::parse)
        var from = Instant.parse("2026-01-01T00:00:00Z")
        for (expected in published) {
            val actual = Moon.nextFull(from)
            assertTrue("$expected but was $actual", Duration.between(expected, actual).abs() < Duration.ofMinutes(15))
            assertTrue(Moon.illumination(actual) > 0.99)
            assertEquals(MoonPhase.FULL, Moon.phase(actual))
            from = actual.plusSeconds(86_400)
        }
    }

    @Test
    fun `full moon is up most of the night and new moon is not visible`() {
        val fullNight = PrayerTimeCalculator.calculate(LocalDate.of(2026, 12, 24), islamabad)
        val window = Moon.visibleWindow(fullNight.maghrib, fullNight.nextFajr, islamabad)
        assertNotNull(window)
        assertTrue(Duration.between(window!!.start, window.end) > Duration.ofHours(8))

        val newMoon = Moon.nextNew(fullNight.maghrib)
        assertTrue(Moon.illumination(newMoon) < 0.01)
        val newDate = newMoon.atZone(java.time.ZoneId.of("Asia/Karachi")).toLocalDate()
        val newNight = PrayerTimeCalculator.calculate(newDate, islamabad)
        assertNull(Moon.visibleWindow(newNight.maghrib, newNight.nextFajr, islamabad))
    }

    @Test
    fun `the moon rises and sets about fifty minutes later each day`() {
        val zone = java.time.ZoneId.of("Asia/Karachi")
        var day = LocalDate.of(2027, 1, 1)
        val rises = mutableListOf<java.time.Instant>()
        val sets = mutableListOf<java.time.Instant>()
        repeat(120) {
            val (rise, set) = Moon.riseAndSet(day.atStartOfDay(zone).toInstant(), day.plusDays(1).atStartOfDay(zone).toInstant(), islamabad)
            listOfNotNull(rise, set).forEach { assertEquals(-0.83, Moon.altitude(it, islamabad), 0.1) }
            rise?.let(rises::add)
            set?.let(sets::add)
            day = day.plusDays(1)
        }
        for (list in listOf(rises, sets)) {
            assertTrue(list.size in 115..117)
            list.zipWithNext().forEach { (a, b) -> assertTrue("$a $b", Duration.between(a, b).toMinutes() in 1455..1535) }
        }
        // On the evening of full moon it comes up about when the sun goes down.
        val full = Moon.nextFull(java.time.Instant.parse("2027-01-01T00:00:00Z")).atZone(zone).toLocalDate()
        val (rise, _) = Moon.riseAndSet(full.atStartOfDay(zone).toInstant(), full.plusDays(1).atStartOfDay(zone).toInstant(), islamabad)
        val sunset = PrayerTimeCalculator.calculate(full, islamabad).maghrib
        assertTrue(Duration.between(sunset, rise!!).abs() < Duration.ofMinutes(60))
    }

    @Test
    fun `qibla bearings match known values`() {
        assertEquals(255.9, Qibla.bearing(islamabad), 1.0)
        assertEquals(58.5, Qibla.bearing(GeoPoint(40.7128, -74.0060)), 0.5)
    }

    @Test
    fun `first of ramadan 1447 in pakistan`() {
        assertEquals(HijriDate(1447, 9, 1), HijriCalendar.of(LocalDate.of(2026, 2, 19)))
        assertEquals(IslamicDay.RAMADAN_BEGINS, HijriCalendar.specialDay(HijriDate(1447, 9, 1)))
        assertNull(HijriCalendar.specialDay(HijriDate(1447, 9, 2)))
    }
}
