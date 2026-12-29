// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.reminder

import app.hamrah.prayer.core.time.GeoPoint
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.core.time.PrayerSchedule
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.ReminderMode
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.ThemeMode
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NextReminderTest {
    private val schedule = PrayerSchedule(ZoneId.of("Asia/Karachi"))
    private val place = GeoPoint(33.6844, 73.0479)
    private val date = LocalDate.of(2026, 12, 24)
    private val times = schedule.times(date, place)

    private fun settings(modes: (Prayer) -> ReminderMode) =
        Settings(Person.ME, place, theme = ThemeMode.SYSTEM, hijriOffsetDays = -1, reminders = Prayer.farz.associateWith(modes), hasAzanAudio = false)

    @Test
    fun `alarm firing exactly on time moves on to the following prayer`() {
        val slot = nextReminder(times.zuhr, settings { ReminderMode.SILENT }, schedule)
        assertEquals(Prayer.ASR, slot?.prayer)
    }

    @Test
    fun `prayers that are off are skipped, also into the next day`() {
        val onlyFajr = settings { if (it == Prayer.FAJR) ReminderMode.AZAN else ReminderMode.OFF }
        val slot = nextReminder(times.zuhr, onlyFajr, schedule)
        assertEquals(Prayer.FAJR, slot?.prayer)
        assertEquals(date.plusDays(1), slot?.date)
        // Just after Fajr begins, the only candidate is tomorrow's Fajr.
        assertEquals(date.plusDays(1), nextReminder(times.fajr, onlyFajr, schedule)?.date)
    }

    @Test
    fun `reminders resume on the first day after a pause`() {
        // Resumed after ghusl in the early afternoon: Asr of that day is the first one again.
        val resumed = schedule.times(date.plusDays(10), place).zuhr.plusSeconds(3600)
        val slot = nextReminder(times.zuhr, settings { ReminderMode.SILENT }, schedule) { it < resumed }
        assertEquals(Prayer.ASR, slot?.prayer)
        assertEquals(date.plusDays(10), slot?.date)
        assertNull("an open pause", nextReminder(times.zuhr, settings { ReminderMode.SILENT }, schedule) { true })
    }

    @Test
    fun `daily and water reminders are always in the future`() {
        fun at(day: LocalDate, hour: Int, minute: Int = 0) = day.atTime(hour, minute).atZone(schedule.zone).toInstant()
        assertEquals(at(date, 7), nextDaily(at(date, 6, 59), 7 * 60, schedule.zone))
        assertEquals(at(date.plusDays(1), 7), nextDaily(at(date, 7), 7 * 60, schedule.zone))
        assertEquals(at(date, 12), nextWater(at(date, 9), 3, schedule.zone))
        assertEquals("not at night", at(date.plusDays(1), 9), nextWater(at(date, 21), 3, schedule.zone))
        assertNull(nextWater(at(date, 9), 0, schedule.zone))
    }

    @Test
    fun `a correction in minutes moves the prayer and its reminder, not the sunrise`() {
        val corrected = PrayerSchedule(schedule.zone).apply { minutes = mapOf(Prayer.ZUHR to 5) }
        val moved = corrected.times(date, place)
        assertEquals(times.zuhr.plusSeconds(300), moved.zuhr)
        assertEquals(times.copy(zuhr = moved.zuhr), moved)
        assertEquals(moved.zuhr, nextReminder(times.sunrise, settings { ReminderMode.SILENT }, corrected)?.window?.start)
    }

    @Test
    fun `nothing is scheduled when all reminders are off`() {
        assertNull(nextReminder(times.zuhr, settings { ReminderMode.OFF }, schedule))
    }
}
