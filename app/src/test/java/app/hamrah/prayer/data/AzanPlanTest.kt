// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import app.hamrah.prayer.core.time.GeoPoint
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.core.time.PrayerSchedule
import app.hamrah.prayer.ui.nextHeard
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AzanPlanTest {
    private val zone = ZoneId.of("Asia/Karachi")
    private val monday = LocalDate.of(2026, 12, 28)
    private val saturday = LocalDate.of(2027, 1, 2)
    private val university = AwayTime("u", later = 30, instead = Instead.VIBRATE)

    private fun at(date: LocalDate, hour: Int, minute: Int = 0): Instant = date.atTime(hour, minute).atZone(zone).toInstant()
    private fun AzanPlan.why(date: LocalDate, hour: Int, minute: Int = 0, prayer: Prayer = Prayer.ZUHR) = quiets(at(date, hour, minute), date, prayer, zone)?.reason

    @Test
    fun `without a plan every Azan is heard`() = assertNull(AzanPlan().why(monday, 12))

    @Test
    fun `from leaving home until being back it is quiet, on the days of university only`() {
        val plan = AzanPlan(away = listOf(university))
        assertNull(plan.why(monday, 7, 59))
        assertEquals(QuietReason.AWAY, plan.why(monday, 8))
        assertEquals("the way home takes longer", QuietReason.AWAY, plan.why(monday, 16, 29))
        assertNull(plan.why(monday, 16, 30))
        assertNull(plan.why(saturday, 12))
        assertEquals(Instead.VIBRATE, plan.quiets(at(monday, 12), monday, Prayer.ZUHR, zone)?.instead)
        assertNull(AzanPlan(away = listOf(university.copy(on = false))).why(monday, 12))
    }

    @Test
    fun `a time over midnight belongs to the day it begins on`() {
        val night = AzanPlan(away = listOf(AwayTime("n", days = setOf(1), from = 22 * 60, until = 6 * 60)))
        assertEquals(QuietReason.AWAY, night.why(monday, 23))
        assertEquals(QuietReason.AWAY, night.why(monday.plusDays(1), 5, 59))
        assertNull(night.why(monday.plusDays(1), 6))
        assertNull(night.why(monday, 5))
    }

    @Test
    fun `holidays end by themselves, and being back early counts for that day only`() {
        val plan = AzanPlan(away = listOf(university))
        assertNull(plan.copy(holidayUntil = monday).why(monday, 12))
        assertEquals(QuietReason.AWAY, plan.copy(holidayUntil = monday).why(monday.plusDays(1), 12))
        val back = plan.copy(backAt = at(monday, 13).toEpochMilli())
        assertEquals(QuietReason.AWAY, back.why(monday, 12))
        assertNull(back.why(monday, 15))
        assertEquals(QuietReason.AWAY, back.why(monday.plusDays(1), 15))
    }

    @Test
    fun `single days and prayers can be switched off and on again`() {
        val plan = AzanPlan().with(1, Prayer.ASR, false).with(1, Prayer.ZUHR, false)
        assertEquals(QuietReason.WEEKDAY, plan.why(monday, 15, prayer = Prayer.ASR))
        assertNull(plan.why(monday, 18, prayer = Prayer.MAGHRIB))
        assertNull(plan.why(monday.plusDays(1), 15, prayer = Prayer.ASR))
        assertEquals(AzanPlan(), plan.with(1, Prayer.ASR, true).with(1, Prayer.ZUHR, true))
        val quiet = AzanPlan(quietDay = monday)
        assertEquals(QuietReason.TODAY, quiet.why(monday, 5, prayer = Prayer.FAJR))
        assertNull(quiet.why(monday.plusDays(1), 5, prayer = Prayer.FAJR))
    }

    @Test
    fun `the page names the next Azan that is really heard`() {
        val schedule = PrayerSchedule(zone)
        val base = Settings(Person.ME, GeoPoint(33.6844, 73.0479), theme = ThemeMode.SYSTEM, hijriOffsetDays = -1, reminders = Prayer.farz.associateWith { ReminderMode.AZAN }, hasAzanAudio = false)
        fun next(plan: AzanPlan, settings: Settings = base) = nextHeard(at(monday, 9), settings.copy(azanPlan = plan), schedule)?.let { it.date to it.prayer }
        assertEquals(monday to Prayer.ZUHR, next(AzanPlan()))
        // Asr begins before half past four in December.
        assertEquals(monday to Prayer.MAGHRIB, next(AzanPlan(away = listOf(university))))
        assertEquals(monday.plusDays(1) to Prayer.FAJR, next(AzanPlan(quietDay = monday)))
        assertNull(next(AzanPlan(off = (1..7).associateWith { Prayer.farz.toSet() })))
        assertNull(next(AzanPlan(), base.copy(reminders = Prayer.farz.associateWith { ReminderMode.SOUND })))
    }

    @Test
    fun `a plan is stored and read again without loss`() {
        val plan = AzanPlan(mapOf(5 to setOf(Prayer.ZUHR)), listOf(university), Instead.SHORT, monday, saturday, 5, false, 75)
        assertEquals(plan, Json.decodeFromString(AzanPlan.serializer(), Json.encodeToString(AzanPlan.serializer(), plan)))
        assertEquals(AzanPlan(), Json.decodeFromString(AzanPlan.serializer(), "{}"))
    }
}
