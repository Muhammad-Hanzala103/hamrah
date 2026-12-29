// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.core.time

import com.batoulapps.adhan.CalculationMethod
import com.batoulapps.adhan.Coordinates
import com.batoulapps.adhan.Madhab
import com.batoulapps.adhan.PrayerTimes
import com.batoulapps.adhan.data.DateComponents
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrayerTimeCalculatorTest {

    private val places = mapOf(
        "Islamabad" to GeoPoint(33.6844, 73.0479),
        "Jhelum" to GeoPoint(32.9405, 73.7276),
    )

    @Test
    fun `matches the adhan library within two minutes on every day of three years`() {
        for ((name, place) in places) {
            var date = LocalDate.of(2026, 1, 1)
            while (date.year < 2029) {
                val ours = PrayerTimeCalculator.calculate(date, place)
                val parameters = CalculationMethod.KARACHI.parameters.apply { madhab = Madhab.HANAFI }
                val theirs = PrayerTimes(
                    Coordinates(place.latitude, place.longitude),
                    DateComponents(date.year, date.monthValue, date.dayOfMonth),
                    parameters,
                )
                assertClose("$name $date fajr", theirs.fajr.toInstant(), ours.fajr)
                assertClose("$name $date sunrise", theirs.sunrise.toInstant(), ours.sunrise)
                assertClose("$name $date zuhr", theirs.dhuhr.toInstant(), ours.zuhr)
                assertClose("$name $date asr", theirs.asr.toInstant(), ours.asr)
                assertClose("$name $date maghrib", theirs.maghrib.toInstant(), ours.maghrib)
                assertClose("$name $date isha", theirs.isha.toInstant(), ours.isha)
                date = date.plusDays(1)
            }
        }
    }

    /** Values of api.aladhan.com (Karachi, Hanafi), read on 25 December 2026: Fajr, sunrise, Zuhr, Asr, Maghrib, Isha. */
    @Test
    fun `agrees with a published table for Islamabad and Jhelum`() {
        val table = mapOf(
            "Islamabad 2027-01-01" to "05:43 07:12 12:11 15:32 17:10 18:39", "Islamabad 2027-01-15" to "05:45 07:12 12:17 15:44 17:22 18:50",
            "Islamabad 2027-07-01" to "03:18 05:01 12:12 17:12 19:22 21:06", "Islamabad 2027-07-15" to "03:28 05:08 12:14 17:12 19:19 21:00",
            "Jhelum 2027-01-01" to "05:40 07:08 12:08 15:31 17:09 18:37", "Jhelum 2027-01-15" to "05:41 07:08 12:14 15:43 17:21 18:48",
            "Jhelum 2027-07-01" to "03:18 05:00 12:09 17:07 19:18 20:59", "Jhelum 2027-07-15" to "03:28 05:07 12:11 17:08 19:15 20:54",
        )
        for ((key, times) in table) {
            val (name, day) = key.split(" ")
            val date = LocalDate.parse(day)
            val t = PrayerTimeCalculator.calculate(date, places.getValue(name))
            times.split(" ").zip(listOf(t.fajr, t.sunrise, t.zuhr, t.asr, t.maghrib, t.isha)).forEachIndexed { index, (expected, ours) ->
                assertClose("$key #$index", date.atTime(LocalTime.parse(expected)).atZone(ZoneId.of("Asia/Karachi")).toInstant(), ours)
            }
        }
    }

    /**
     * Tables made for people in Pakistan, read on 26 December 2026: UrduPoint (Hanafi) for Islamabad on the 26th, and
     * Dawat-e-Islami for Jhelum on the 2nd, both as quoted by a web search. The village near Jhelum uses the
     * coordinates of Jhelum. Known difference: that table has Asr four minutes later than here; the cause is not known
     * (it says it counts the height of the ground), so it is written down here and in IMPLEMENTATION_STATUS.md.
     */
    @Test
    fun `stays within three minutes of tables printed in Pakistan except one Asr`() {
        val table = mapOf("Islamabad 2026-12-26" to "05:41 07:11 12:08 15:28 17:05 18:35", "Jhelum 2026-12-02" to "05:22 06:49 11:54 15:25")
        for ((key, times) in table) {
            val (name, day) = key.split(" ")
            val date = LocalDate.parse(day)
            val t = PrayerTimeCalculator.calculate(date, places.getValue(name))
            times.split(" ").zip(listOf(t.fajr, t.sunrise, t.zuhr, t.asr, t.maghrib, t.isha)).forEachIndexed { index, (expected, ours) ->
                val printed = date.atTime(LocalTime.parse(expected)).atZone(ZoneId.of("Asia/Karachi")).toInstant()
                val apart = Duration.between(printed, ours).toMinutes()
                println("$key #$index printed $expected, here $apart min")
                val known = key.startsWith("Jhelum") && index == 3
                assertTrue("$key #$index: $apart min", if (known) apart in -5..-3 else apart in -3..3)
            }
        }
    }

    @Test
    fun `twilight lies between dawn and sunrise and between sunset and Isha`() {
        var date = LocalDate.of(2027, 1, 1)
        while (date.year < 2028) {
            for (place in places.values) {
                val t = PrayerTimeCalculator.calculate(date, place)
                val l = PrayerTimeCalculator.twilight(date, place)
                val order = listOf(t.fajr, l.nauticalDawn, l.civilDawn, t.sunrise, t.maghrib, l.civilDusk, l.nauticalDusk, t.isha, t.middleOfNight, t.lastThirdOfNight, t.nextFajr)
                assertTrue("$date $order", order.zipWithNext().all { (a, b) -> a < b })
            }
            date = date.plusDays(5)
        }
    }

    @Test
    fun `times of a day are in order`() {
        var date = LocalDate.of(2026, 1, 1)
        while (date.year < 2027) {
            val t = PrayerTimeCalculator.calculate(date, places.getValue("Islamabad"))
            val ordered = listOf(
                t.fajr, t.sunrise, t.ishraqStart, t.chashtPreferredStart, t.dahwaKubra,
                t.zuhr, t.asr, t.maghrib, t.isha, t.lastThirdOfNight, t.nextFajr,
            )
            assertTrue("$date: $ordered", ordered.zipWithNext().all { (a, b) -> a < b })
            date = date.plusDays(1)
        }
    }

    @Test
    fun `makrooh windows close when prayer becomes allowed again`() {
        val t = PrayerTimeCalculator.calculate(LocalDate.of(2026, 12, 24), places.getValue("Islamabad"))
        assertTrue(t.makroohWindows.any { t.sunrise in it })
        assertFalse(t.makroohWindows.any { t.ishraqStart in it })
        assertFalse(t.makroohWindows.any { t.zuhr in it })
        assertFalse(t.makroohWindows.any { t.maghrib in it })
    }

    private fun assertClose(label: String, expected: Instant, actual: Instant) {
        val difference = Duration.between(expected, actual).abs()
        assertTrue("$label: expected $expected but was $actual", difference <= Duration.ofMinutes(2))
    }
}
