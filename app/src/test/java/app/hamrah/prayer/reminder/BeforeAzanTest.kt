// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.reminder

import app.hamrah.prayer.core.time.GeoPoint
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.core.time.PrayerSchedule
import app.hamrah.prayer.data.Notices
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.ReminderMode
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.ThemeMode
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BeforeAzanTest {
    private val zone = ZoneId.of("Asia/Karachi")
    private val schedule = PrayerSchedule(zone)
    private val place = GeoPoint(33.6844, 73.0479)
    private val day = LocalDate.of(2026, 12, 24)
    private val midnight = day.atTime(0, 30).atZone(zone).toInstant()

    private fun settings(minutes: Int, on: Set<Prayer> = Prayer.farz.toSet()) = Settings(
        Person.ME, place, theme = ThemeMode.SYSTEM, hijriOffsetDays = -1, reminders = Prayer.farz.associateWith { if (it in on) ReminderMode.SOUND else ReminderMode.OFF }, hasAzanAudio = false,
    ).run { copy(notices = notices.copy(beforeAzan = minutes)) }

    @Test
    fun `each countdown ends exactly at its Azan and leads to the next one`() {
        var now = midnight
        val seen = List(6) {
            val next = checkNotNull(nextBeforeAzan(now, settings(15), schedule))
            assertEquals(Duration.ofMinutes(15), Duration.between(next.at, next.start))
            assertEquals(schedule.window(next.prayer, schedule.times(next.date, place)).start, next.start)
            assertTrue(next.at > now)
            now = next.at
            next.prayer
        }
        assertEquals(Prayer.farz + Prayer.FAJR, seen)
    }

    @Test
    fun `inside the countdown the following prayer is next`() {
        val fajr = checkNotNull(nextBeforeAzan(midnight, settings(10), schedule))
        assertEquals(Prayer.ZUHR, nextBeforeAzan(fajr.at.plusSeconds(60), settings(10), schedule)?.prayer)
    }

    @Test
    fun `off for all or for one prayer`() {
        assertNull(nextBeforeAzan(midnight, settings(0), schedule))
        assertNull(nextBeforeAzan(midnight, settings(10, emptySet()), schedule))
        assertEquals(Prayer.ASR, nextBeforeAzan(midnight, settings(10, setOf(Prayer.ASR)), schedule)?.prayer)
    }

    @Test
    fun `nothing is announced during a pause`() {
        val until = midnight.plus(Duration.ofDays(3))
        val next = checkNotNull(nextBeforeAzan(midnight, settings(10), schedule) { it < until })
        assertTrue(next.start >= until)
    }

    @Test
    fun `ten minutes before unless changed`() = assertEquals(10, Notices().beforeAzan)
}
