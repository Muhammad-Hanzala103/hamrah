// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.reminder

import app.hamrah.prayer.core.time.GeoPoint
import app.hamrah.prayer.core.time.HijriCalendar
import app.hamrah.prayer.core.time.IslamicDay
import app.hamrah.prayer.core.time.PrayerSchedule
import app.hamrah.prayer.core.time.Surety
import app.hamrah.prayer.data.Extra
import app.hamrah.prayer.data.Notices
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.ThemeMode
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtrasTest {
    private val zone = ZoneId.of("Asia/Karachi")
    private val schedule = PrayerSchedule(zone)
    private val place = GeoPoint(33.6844, 73.0479)
    private val date = LocalDate.of(2026, 12, 24)
    private val noon = date.atTime(12, 0).atZone(zone).toInstant()

    private fun settings(vararg extras: Extra) =
        Settings(Person.ME, place, theme = ThemeMode.SYSTEM, hijriOffsetDays = -1, reminders = emptyMap(), hasAzanAudio = false, notices = Notices(extras = extras.toSet()))

    /** The next [count] reminders of one kind. */
    private fun days(kind: Extra, count: Int) = generateSequence(nextExtra(noon, settings(kind), schedule)) { nextExtra(it.at, settings(kind), schedule) }
        .take(count).toList()

    @Test
    fun `nothing chosen means nothing planned`() = assertNull(nextExtra(noon, settings(), schedule))

    @Test
    fun `each one comes strictly later than the last`() {
        val all = settings(*Extra.entries.toTypedArray())
        val moments = generateSequence(nextExtra(noon, all, schedule)) { nextExtra(it.at, all, schedule) }.take(60).map { it.at }.toList()
        assertEquals(60, moments.size)
        assertTrue(moments.zipWithNext().all { (a, b) -> a < b })
    }

    @Test
    fun `sehri and iftar belong to Ramadan only`() {
        for (kind in listOf(Extra.SEHRI, Extra.IFTAR)) {
            assertTrue(days(kind, 5).all { HijriCalendar.of(it.date, -1).month == HijriCalendar.RAMADAN })
        }
        val first = days(Extra.SEHRI, 1).single()
        assertEquals(45 * 60, schedule.times(first.date, place).fajr.epochSecond - first.at.epochSecond)
    }

    @Test
    fun `fasts are never suggested for days on which fasting is not allowed`() {
        val after = days(Extra.WHITE_DAYS, 14).map { HijriCalendar.of(it.date.plusDays(1), -1) } +
            days(Extra.MONDAY_THURSDAY, 104).map { HijriCalendar.of(it.date.plusDays(1), -1) }
        assertTrue(after.none { it.month == HijriCalendar.RAMADAN || (it.month == 10 && it.day == 1) || (it.month == 12 && it.day in 10..13) })
        assertTrue(days(Extra.MONDAY_THURSDAY, 10).all { it.date.plusDays(1).dayOfWeek in listOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY) })
    }

    @Test
    fun `every special day of a year is announced the day before`() {
        val wanted = IslamicDay.entries.filter { it.surety != Surety.MONTH }
        val found = days(Extra.SPECIAL_DAY, wanted.flatMap { it.marked }.size).flatMap { evesOf(it.date, settings()) }.toSet()
        assertEquals(wanted.toSet(), found)
    }

    @Test
    fun `the last part of the night is found after midnight`() {
        val night = days(Extra.TAHAJJUD, 1).single()
        assertEquals(schedule.times(date, place).lastThirdOfNight, night.at)
        assertEquals(night, nextExtra(date.plusDays(1).atTime(0, 5).atZone(zone).toInstant(), settings(Extra.TAHAJJUD), schedule))
    }

    @Test
    fun `worship is not mentioned during a pause, the weather is`() {
        val until: Instant = noon.plusSeconds(10 * 86_400)
        assertTrue(nextExtra(noon, settings(Extra.ADHKAR), schedule) { it < until }!!.at >= until)
        assertTrue(nextExtra(noon, settings(Extra.AIR), schedule) { it < until }!!.at < until)
    }
}
