// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import app.hamrah.prayer.core.time.GeoPoint
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.core.time.PrayerTimeCalculator
import app.hamrah.prayer.ui.runningText
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NewPartsTest {
    private val zone = ZoneId.of("Asia/Karachi")
    private val date = LocalDate.of(2026, 12, 24)

    @Test
    fun `values of the body stay within bounds and unknown ones are ignored`() {
        val day = HealthDay("h", "me", date, updatedAt = Instant.EPOCH)
        assertEquals(mapOf(Metric.PULSE to 220, Metric.IRON to 1), day.with(Metric.PULSE, 900).with(Metric.IRON, 1).metricMap())
        assertTrue(day.with(Metric.PULSE, 70).with(Metric.PULSE, null).metricMap().isEmpty())
        assertEquals(mapOf(Metric.SUGAR to 95), day.copy(metrics = "LATER=4,SUGAR=95,PULSE=x").metricMap())
        assertFalse(Metric.IRON.isFor(Gender.MALE))
        assertTrue(Metric.IRON.isFor(Gender.FEMALE) && Metric.PULSE.isFor(null))
    }

    @Test
    fun `levels of air and sun change where the agencies say`() {
        assertEquals(listOf(AirLevel.GOOD, AirLevel.MODERATE, AirLevel.UNHEALTHY, AirLevel.HAZARDOUS), listOf(50, 51, 151, 900).map(AirLevel::of))
        assertEquals(listOf(UvLevel.LOW, UvLevel.MODERATE, UvLevel.HIGH, UvLevel.VERY_HIGH, UvLevel.EXTREME), listOf(2.4, 2.5, 6.0, 8.0, 11.0).map(UvLevel::of))
    }

    @Test
    fun `a place is named after the nearest town`() {
        assertEquals("Jhelum", Cities.near(GeoPoint(32.95, 73.72))?.first?.latin)
        assertNull("the open sea has no town", Cities.near(GeoPoint(15.0, 60.0)))
        assertEquals(1210.0, Cities.kilometres(GeoPoint(33.6844, 73.0479), GeoPoint(24.8607, 67.0011)), 100.0)
        assertEquals(Cities.all.size, Cities.all.distinctBy { it.latin }.size)
    }

    @Test
    fun `times from the internet are compared in minutes`() {
        val own = PrayerTimeCalculator.calculate(date, GeoPoint(33.68, 73.05))
        fun clock(at: Instant) = at.atZone(zone).toLocalTime()
        val same = mapOf(Prayer.FAJR to clock(own.fajr), Prayer.ASR to clock(own.asr).plusMinutes(5))
        val found = TimesCheck.differences(own, same, zone)
        assertEquals(mapOf(Prayer.FAJR to 0, Prayer.ASR to -5), found)
        assertFalse(TimesReport(date, "", found).isFine)
        val answer = """{"data":{"timings":{"Fajr":"05:44 (PKT)","Dhuhr":"12:09","Asr":"15:35","Maghrib":"17:05","Isha":"18:33"}}}"""
        assertEquals(LocalTime.of(5, 44), TimesCheck.parse(answer)?.get(Prayer.FAJR))
        assertNull(TimesCheck.parse("""{"data":{"timings":{"Fajr":"05:44"}}}"""))
        assertNull(TimesCheck.parse("<html>"))
    }

    @Test
    fun `the rakats add up as taught`() {
        val thursday = LocalDate.of(2026, 12, 24)
        fun sum(prayer: Prayer, on: LocalDate = thursday) = Rakats.of(prayer, on).sumOf { it.count }
        assertEquals(listOf(4, 12, 8, 7), listOf(Prayer.FAJR, Prayer.ZUHR, Prayer.ASR, Prayer.MAGHRIB).map { sum(it) })
        assertEquals(14, sum(Prayer.ZUHR, thursday.plusDays(1)))
    }

    @Test
    fun `every nafl prayer is explained in the book`() {
        val text = File("src/main/assets/content/namaz.json").readText()
        for (kind in NaflKind.entries) assertTrue("${kind.topic} is missing", "\"${kind.topic}\"" in text)
    }

    @Test
    fun `the book carries every verse with its number`() {
        val text = runningText(listOf(Ayah(2, 9, "أ", ""), Ayah(2, 10, "ب", "")))
        assertTrue("\u06DD\u06F9" in text.text && "\u06DD\u06F1\u06F0" in text.text)
    }
}
