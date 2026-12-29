// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.reminder

import app.hamrah.prayer.core.time.GeoPoint
import app.hamrah.prayer.core.time.Jamaat
import app.hamrah.prayer.core.time.Mosque
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.core.time.PrayerSchedule
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.ReminderMode
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.ThemeMode
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class JamaatReminderTest {
    private val zone = ZoneId.of("Asia/Karachi")
    private val schedule = PrayerSchedule(zone)
    private val place = GeoPoint(33.6844, 73.0479)
    private val thursday = LocalDate.of(2026, 12, 24)
    private val friday = thursday.plusDays(1)
    private val mosque = Mosque(
        times = mapOf(
            Jamaat.FAJR to LocalTime.of(6, 15), Jamaat.ZUHR to LocalTime.of(13, 15), Jamaat.JUMMAH to LocalTime.of(13, 45),
            Jamaat.ISHA to LocalTime.of(19, 30),
        ),
        maghribDelayMinutes = 5,
        remindMinutes = 15,
    )

    private fun settings(mosque: Mosque) = Settings(
        Person.ME, place, theme = ThemeMode.SYSTEM, hijriOffsetDays = -1, reminders = Prayer.farz.associateWith { ReminderMode.OFF }, hasAzanAudio = false, mosque = mosque,
    )

    private fun at(date: LocalDate, hour: Int, minute: Int): Instant = date.atTime(hour, minute).atZone(zone).toInstant()

    @Test
    fun `each reminder leads to the following jamaat`() {
        var now = at(thursday, 0, 30)
        val seen = List(6) {
            val next = checkNotNull(nextJamaatReminder(now, settings(mosque), schedule))
            now = next.at
            next.prayer
        }
        // Asr has no time yet and is passed over.
        assertEquals(listOf(Prayer.FAJR, Prayer.ZUHR, Prayer.MAGHRIB, Prayer.ISHA, Prayer.FAJR, Prayer.ZUHR), seen)
        assertEquals("Friday has its own time", at(friday, 13, 30), now)
    }

    @Test
    fun `maghrib moves with the sunset`() {
        for (date in listOf(thursday, LocalDate.of(2027, 6, 24))) {
            val day = schedule.times(date, place)
            assertEquals(day.maghrib + Duration.ofMinutes(5), mosque.validJamaat(Prayer.MAGHRIB, day, schedule))
        }
    }

    @Test
    fun `a time from another season is noticed instead of announced`() {
        val summerBoard = Mosque(times = mapOf(Jamaat.FAJR to LocalTime.of(4, 0)), remindMinutes = 10)
        val winter = schedule.times(thursday, place)
        assertNotNull(summerBoard.jamaat(Prayer.FAJR, winter, schedule))
        assertNull(summerBoard.validJamaat(Prayer.FAJR, winter, schedule))
        assertNull(nextJamaatReminder(at(thursday, 1, 0), settings(summerBoard), schedule))
    }

    @Test
    fun `pauses are respected and off means off`() {
        val resumed = thursday.plusDays(6)
        val next = nextJamaatReminder(at(thursday, 1, 0), settings(mosque), schedule) { it < resumed.atStartOfDay(zone).toInstant() }
        assertEquals(resumed, next?.date)
        assertNull(nextJamaatReminder(at(thursday, 1, 0), settings(mosque.copy(remindMinutes = null)), schedule))
    }
}
