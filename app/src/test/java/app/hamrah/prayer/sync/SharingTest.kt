// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.sync

import app.hamrah.prayer.core.time.GeoPoint
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.cycle.Bleed
import app.hamrah.prayer.cycle.CycleData
import app.hamrah.prayer.cycle.DayLog
import app.hamrah.prayer.cycle.Sign
import app.hamrah.prayer.cycle.Worship
import app.hamrah.prayer.cycle.WorshipSpan
import app.hamrah.prayer.data.Ailment
import app.hamrah.prayer.data.Fast
import app.hamrah.prayer.data.FastKind
import app.hamrah.prayer.data.Gender
import app.hamrah.prayer.data.HealthDay
import app.hamrah.prayer.data.Metric
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.PrayerEntry
import app.hamrah.prayer.data.PrayerStatus
import app.hamrah.prayer.data.Relation
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.SymptomEntry
import app.hamrah.prayer.data.ThemeMode
import app.hamrah.prayer.data.with
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What leaves the phone is exactly what its owner allowed. Every value here is invented. */
class SharingTest {
    private val today = LocalDate.of(2027, 1, 10)
    private val now = Instant.parse("2027-01-10T08:00:00Z")
    private val settings = Settings(Person.ME, GeoPoint(33.7, 73.1), theme = ThemeMode.SYSTEM, hijriOffsetDays = 0, reminders = emptyMap(), hasAzanAudio = false)

    private fun health(date: LocalDate, water: Int, weight: Int = 0) =
        HealthDay("h$date", "me", date, water, updatedAt = Instant.EPOCH, weightGrams = weight).with(Metric.PULSE, 71)

    private fun prayer(date: LocalDate, prayer: Prayer, status: PrayerStatus = PrayerStatus.ADA) =
        PrayerEntry(PrayerEntry.idOf("me", date, prayer), "me", date, prayer, status, now.takeIf { status == PrayerStatus.ADA }, now)

    private val source = ShareSource(
        settings,
        prayers = listOf(prayer(today, Prayer.FAJR), prayer(today.minusDays(1), Prayer.ASR, PrayerStatus.QAZA_DUE), prayer(today.minusDays(40), Prayer.ISHA)),
        fasts = listOf(
            Fast("f1", "me", today, FastKind.NAFL, updatedAt = now), Fast("f2", "me", today.minusDays(3), FastKind.MISSED, updatedAt = now),
        ),
        health = listOf(health(today, 5, 55_123), health(today.minusDays(1), 7)),
        symptoms = listOf(SymptomEntry("s", "me", today, now, Ailment.HEADACHE, 2, "only mine", now)),
        streak = 4, bestStreak = 9,
    )

    private fun textOf(part: SharedPart) = Json.encodeToString(SharedPart.serializer(), part)
    private fun grant(vararg fields: ShareField, mode: ShareMode = ShareMode.CUSTOM, days: Int = 30) = Grant(mode, fields.toSet(), days, version = 3)

    @Test
    fun `everything is off at first`() {
        assertFalse(ShareCategory.entries.any { Grant().isOn(now) })
        assertTrue(settings.grants.isEmpty())
        assertTrue(ShareCategory.entries.all { Projection.of(it, Grant(), source, today).isEmpty })
    }

    @Test
    fun `choosing details turns nothing on by itself`() {
        for (category in ShareCategory.entries) {
            val chosen = Grant(ShareMode.CUSTOM, Grant.fieldsFor(category, ShareMode.CUSTOM, emptySet()))
            assertFalse("$category", chosen.isOn(now))
        }
    }

    @Test
    fun `every single field leaves out all the others`() {
        for (field in ShareField.entries - ShareCategory.CYCLE.fields.toSet()) {
            val part = Projection.of(field.category, grant(field), source, today)
            assertTrue("$field", (part.values.keys + part.days.values.flatMap { it.keys }).all { it == field })
        }
        val water = textOf(Projection.of(ShareCategory.HEALTH, grant(ShareField.WATER), source, today))
        for (hidden in listOf("55123", "WEIGHT", "71", "PULSE")) assertFalse(hidden, hidden in water)
        val names = textOf(Projection.of(ShareCategory.SYMPTOMS, grant(ShareField.SYMPTOM_NAMES), source, today))
        assertTrue("HEADACHE" in names)
        assertFalse("only mine" in names)
    }

    @Test
    fun `the number of days is a hard limit`() {
        val part = Projection.of(ShareCategory.HEALTH, grant(ShareField.WATER, days = 1), source, today)
        assertEquals(setOf(today), part.days.keys)
        val prayers = Projection.of(ShareCategory.PRAYERS, grant(ShareField.PRAYER_STATE), source, today)
        assertEquals(setOf(today, today.minusDays(1)), prayers.days.keys)
    }

    @Test
    fun `a mode never shows more than it covers`() {
        val every = ShareCategory.HEALTH.fields.toTypedArray()
        val status = Projection.of(ShareCategory.HEALTH, grant(*every, mode = ShareMode.STATUS), source, today)
        assertEquals(mapOf(ShareField.HEALTH_TODAY to "1"), status.values)
        assertTrue(status.days.isEmpty())
        val summary = Projection.of(ShareCategory.HEALTH, grant(*every, mode = ShareMode.SUMMARY), source, today)
        assertTrue("no single days in a summary", summary.days.isEmpty())
        assertEquals("6|2", summary.values[ShareField.WATER])
    }

    @Test
    fun `a missing fast is not told, only the number if that is allowed`() {
        val days = Projection.of(ShareCategory.FASTS, grant(ShareField.FAST_DAYS, ShareField.FASTS_KEPT), source, today)
        assertEquals(setOf(today), days.days.keys)
        assertFalse("MISSED" in textOf(days))
        assertEquals("1", Projection.of(ShareCategory.FASTS, grant(ShareField.FASTS_OWED), source, today).values[ShareField.FASTS_OWED])
    }

    private val cycle = CycleData(
        bleeds = listOf(
            Bleed("c", Instant.parse("2027-01-08T06:00:00Z"), null, "Asia/Karachi", updatedAt = now),
            Bleed("b", Instant.parse("2026-12-10T06:00:00Z"), Instant.parse("2026-12-14T06:00:00Z"), "Asia/Karachi", updatedAt = now),
            Bleed("a", Instant.parse("2026-11-12T06:00:00Z"), Instant.parse("2026-11-16T06:00:00Z"), "Asia/Karachi", updatedAt = now),
        ),
        worship = listOf(WorshipSpan("w", "c", Instant.parse("2027-01-08T06:00:00Z"), null, Worship.HAIZ, now)),
        days = listOf(DayLog(today, pain = 6, note = "only mine", medicine = "a tablet", signs = setOf(Sign.CALM), temperature = 3671)),
    )

    @Test
    fun `the private category gives one line, or exactly the chosen fields`() {
        val status = Projection.cycle(grant(*ShareCategory.CYCLE.fields.toTypedArray(), mode = ShareMode.STATUS), cycle, today)
        assertEquals(mapOf(ShareField.CYCLE_STATUS to "1"), status.values)
        assertTrue(status.days.isEmpty())
        val pain = textOf(Projection.cycle(grant(ShareField.CYCLE_PAIN), cycle, today))
        assertTrue("\"6\"" in pain)
        for (hidden in listOf("only mine", "a tablet", "HAIZ", "CALM", "3671", "2027-01-08")) assertFalse(hidden, hidden in pain)
    }

    @Test
    fun `not even the full category tells about worship or medicine`() {
        val all = textOf(Projection.cycle(grant(*ShareCategory.CYCLE.fields.toTypedArray(), mode = ShareMode.FULL), cycle, today))
        assertTrue("2027-01-08" in all && "only mine" in all)
        for (hidden in listOf("a tablet", "HAIZ", "worship")) assertFalse(hidden, hidden in all)
    }

    @Test
    fun `health never opens the private category`() {
        for (category in ShareCategory.entries - ShareCategory.CYCLE) {
            val part = Projection.of(category, Grant(ShareMode.FULL, category.fields.toSet(), version = 1), source, today)
            assertTrue("$category", (part.values.keys + part.days.values.flatMap { it.keys }).none { it.category == ShareCategory.CYCLE })
        }
        assertTrue(ShareCategory.CYCLE.isFor(Gender.FEMALE))
        assertFalse(ShareCategory.CYCLE.isFor(Gender.MALE) || ShareCategory.CYCLE.isFor(null))
    }

    @Test
    fun `an older preparation is cut down to what is allowed now`() {
        val before = Projection.cycle(grant(*ShareCategory.CYCLE.fields.toTypedArray(), days = 90), cycle, today)
        val after = before.within(grant(ShareField.CYCLE_PAIN, days = 1).copy(version = 4), today)
        assertEquals(4, after.version)
        assertTrue(after.values.isEmpty())
        assertEquals(mapOf(today to mapOf(ShareField.CYCLE_PAIN to "6")), after.days)
    }

    @Test
    fun `an end date ends it`() {
        val grant = grant(ShareField.WATER).copy(until = now)
        assertTrue(grant.isOn(now.minusSeconds(1)))
        assertFalse(grant.isOn(now))
    }

    @Test
    fun `sensitive parts need a recent word of the server`() {
        val health = Received(Projection.of(ShareCategory.HEALTH, grant(ShareField.WATER), source, today), now)
        assertTrue(health.isVisible(now + Duration.ofMinutes(29)))
        assertFalse(health.isVisible(now + Duration.ofMinutes(31)))
        val prayers = Received(Projection.of(ShareCategory.PRAYERS, grant(ShareField.PRAYER_STATE), source, today), now)
        assertTrue(prayers.isVisible(now + Duration.ofDays(2)))
        assertFalse(prayers.copy(part = prayers.part.copy(until = now)).isVisible(now + Duration.ofSeconds(1)))
    }

    @Test
    fun `prayers arrive as they were sent`() {
        val part = Projection.of(ShareCategory.PRAYERS, grant(ShareField.PRAYER_STATE, ShareField.PRAYER_HOURS), source, today)
        val received = Json.decodeFromString(SharedPart.serializer(), textOf(part)).prayersOf("me")
        assertEquals(listOf(PrayerStatus.QAZA_DUE, PrayerStatus.ADA), received.sortedBy { it.date }.map { it.status })
        assertEquals(now, received.single { it.date == today }.prayedAt)
        val without = Projection.of(ShareCategory.PRAYERS, grant(ShareField.PRAYER_STATE), source, today).prayersOf("me")
        assertNull("the hour is a field of its own", without.single { it.date == today }.prayedAt)
    }

    @Test
    fun `an offer never holds anything of health or the private area, and a friend sees the streak alone`() {
        for (relation in Relation.entries) {
            val offer = Grant.proposal(relation)
            assertTrue("$relation", offer.keys.none { it.sensitive })
            offer.forEach { (category, grant) ->
                assertTrue("$relation $category", grant.isOn(now) && category.fields.containsAll(grant.allowed))
                assertEquals("only an offer, so any choice made before counts more", 0, grant.version)
            }
        }
        assertEquals(setOf(ShareField.STREAK_NOW), Grant.proposal(Relation.FRIEND).values.flatMap { it.allowed }.toSet())
        assertTrue(Grant.proposal(Relation.OTHER).isEmpty())
        assertEquals(
            setOf(ShareCategory.PROFILE, ShareCategory.PRAYERS, ShareCategory.FASTS, ShareCategory.STREAKS), Grant.proposal(Relation.SPOUSE).keys,
        )
        assertFalse("a missed fast is not told", ShareField.FASTS_OWED in Grant.proposal(Relation.SPOUSE).getValue(ShareCategory.FASTS).allowed)
    }

    @Test
    fun `everybody has permissions of their own`() {
        val one = settings.copy(grants = mapOf("amina" to Grant.proposal(Relation.SPOUSE), "bilal" to mapOf(ShareCategory.STREAKS to Grant(version = 2))))
        assertEquals(4, one.grantsTo(Person("amina")).size)
        assertTrue(one.grantsTo(Person("bilal")).values.none { it.isOn(now) })
        assertTrue("somebody new sees nothing", one.grantsTo(Person("sara")).isEmpty())
        assertTrue(one.shares(ShareCategory.PRAYERS))
        assertFalse(one.shares(ShareCategory.HEALTH) || settings.shares(ShareCategory.STREAKS))
    }
}
