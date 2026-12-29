// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.sync

import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.Recitation
import app.hamrah.prayer.data.Trip
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.core.time.PrayerSchedule
import app.hamrah.prayer.cycle.CycleData
import app.hamrah.prayer.cycle.CycleRules
import app.hamrah.prayer.data.Fast
import app.hamrah.prayer.data.FastKind
import app.hamrah.prayer.data.FastRules
import app.hamrah.prayer.data.HealthDay
import app.hamrah.prayer.data.Metric
import app.hamrah.prayer.data.Nafl
import app.hamrah.prayer.data.PrayerEntry
import app.hamrah.prayer.data.PrayerStatus
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.SymptomEntry
import app.hamrah.prayer.data.careSet
import app.hamrah.prayer.data.hasValues
import app.hamrah.prayer.data.metricMap
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Everything a projection may be made from. It stays on the phone; only the result is sent. */
class ShareSource(
    val settings: Settings,
    val prayers: List<PrayerEntry> = emptyList(),
    val nafl: List<Nafl> = emptyList(),
    val fasts: List<Fast> = emptyList(),
    val health: List<HealthDay> = emptyList(),
    val symptoms: List<SymptomEntry> = emptyList(),
    val trips: List<Trip> = emptyList(),
    val recitations: List<Recitation> = emptyList(),
    val streak: Int = 0,
    val bestStreak: Int = 0,
    val schedule: PrayerSchedule? = null,
)

/** Picks what a [Grant] allows, field by field. A field that is not allowed is not even calculated. */
object Projection {
    fun of(category: ShareCategory, grant: Grant, source: ShareSource, today: LocalDate): SharedPart {
        val from = today.minusDays(grant.days - 1L)
        val pick = Picker(grant.allowed)
        when (category) {
            ShareCategory.PROFILE -> profile(pick, source.settings, today)
            ShareCategory.SCHEDULE -> schedule(pick, source, today)
            ShareCategory.PRAYERS -> prayers(pick, source, from..today)
            ShareCategory.FASTS -> fasts(pick, source.fasts, from..today)
            ShareCategory.STREAKS -> streaks(pick, source)
            ShareCategory.HEALTH -> health(pick, source.health.filter { it.date in from..today }, grant.mode, today)
            ShareCategory.SYMPTOMS -> symptoms(pick, source.symptoms.filter { !it.deleted && it.date in from..today }, today)
            ShareCategory.TRIPS -> pick.value(ShareField.TRIP_LIST) {
                // Only trips of these days, and those still to come.
                source.trips.filter { it.shared && !it.deleted && (it.returnedAt ?: Instant.MAX) >= from.atStartOfDay(ZoneOffset.UTC).toInstant() }
                    .takeIf { it.isNotEmpty() }?.let { Json.encodeToString(ListSerializer(Trip.serializer()), it) }
            }
            ShareCategory.RECITATIONS -> pick.value(ShareField.RECITATION_LIST) {
                source.recitations.filter { it.shared && !it.deleted && it.fileSent }.takeIf { it.isNotEmpty() }?.let { Json.encodeToString(ListSerializer(Recitation.serializer()), it) }
            }
            // Made only while the private area is open, see [cycle].
            ShareCategory.CYCLE -> Unit
        }
        return SharedPart(category, grant.version, grant.mode, grant.allowed, from, today, pick.values, pick.days.toSortedMap(), grant.until)
    }

    fun cycle(grant: Grant, data: CycleData, today: LocalDate): SharedPart {
        val from = today.minusDays(grant.days - 1L)
        val pick = Picker(grant.allowed)
        pick.value(ShareField.CYCLE_STATUS) { if (data.active != null) "1" else "0" }
        pick.value(ShareField.CYCLE_DATES) {
            data.bleeds.filter { (it.endDate ?: today) >= from }.sortedBy { it.start }.joinToString(",") { "${it.startDate}/${it.endDate ?: ""}" }.ifEmpty { null }
        }
        pick.value(ShareField.CYCLE_DAY) { CycleRules.dayOfCycle(data, today)?.toString() }
        pick.value(ShareField.CYCLE_PHASE) { CycleRules.phase(data, today)?.name }
        pick.value(ShareField.CYCLE_PREDICTION) { CycleRules.estimate(data.bleeds)?.let { "${it.earliest}/${it.latest}" } }
        data.days.filter { it.date in from..today }.forEach { day ->
            pick.day(day.date, ShareField.CYCLE_FLOW) { day.flow?.toString() }
            pick.day(day.date, ShareField.CYCLE_PAIN) { day.pain?.toString() }
            pick.day(day.date, ShareField.CYCLE_MOOD) { day.mood?.toString() }
            pick.day(day.date, ShareField.CYCLE_SYMPTOMS) { (day.symptoms.map { it.name } + day.signs.map { it.name }).sorted().joinToString(",").ifEmpty { null } }
            pick.day(day.date, ShareField.CYCLE_NOTES) { day.note.ifBlank { null } }
            pick.day(day.date, ShareField.CYCLE_LH) { day.lh?.name }
            pick.day(day.date, ShareField.CYCLE_TEMPERATURE) { day.temperature?.toString() }
        }
        return SharedPart(ShareCategory.CYCLE, grant.version, grant.mode, grant.allowed, from, today, pick.values, pick.days.toSortedMap(), grant.until)
    }

    private class Picker(private val allowed: Set<ShareField>) {
        val values = mutableMapOf<ShareField, String>()
        val days = mutableMapOf<LocalDate, MutableMap<ShareField, String>>()

        /** Null is "nothing entered" and leaves the field out. */
        inline fun value(field: ShareField, make: () -> String?) {
            if (has(field)) make()?.let { values[field] = it }
        }

        inline fun day(date: LocalDate, field: ShareField, make: () -> String?) {
            if (has(field)) make()?.let { days.getOrPut(date, ::mutableMapOf)[field] = it }
        }

        fun has(field: ShareField) = field in allowed
    }

    private fun profile(pick: Picker, settings: Settings, today: LocalDate) {
        val profile = settings.profile
        pick.value(ShareField.NAME) { profile.nickname.ifBlank { null } }
        pick.value(ShareField.ABOUT) { profile.about.ifBlank { null } }
        val born = profile.birthDate
        pick.value(ShareField.BIRTH_DATE) { born?.toString() }
        pick.value(ShareField.AGE) { born?.let { ChronoUnit.YEARS.between(it, today).toString() } }
        pick.value(ShareField.HEIGHT) { profile.heightCm.takeIf { it > 0 }?.toString() }
    }

    /** The clock times only, never the place they were calculated for. */
    private fun schedule(pick: Picker, source: ShareSource, today: LocalDate) {
        val schedule = source.schedule ?: return
        val times = schedule.times(today, source.settings.place)
        pick.value(ShareField.PRAYER_TIMES) { Prayer.farz.joinToString(",") { "${it.name}=${schedule.window(it, times).start.toEpochMilli()}" } }
        pick.value(ShareField.JAMAAT_TIMES) {
            Prayer.farz.mapNotNull { prayer -> source.settings.mosque.validJamaat(prayer, times, schedule)?.let { "${prayer.name}=${it.toEpochMilli()}" } }
                .joinToString(",").ifEmpty { null }
        }
    }

    /**
     * A prayer without an entry is simply absent. Whether it was forgotten, not due yet or exempt is
     * not said, and totals refer to all days, so that nobody can calculate it either.
     */
    private fun prayers(pick: Picker, source: ShareSource, days: ClosedRange<LocalDate>) {
        val entries = source.prayers.filter { !it.deleted && it.date in days }
        val farz = entries.filter { it.prayer.isFarz }
        pick.value(ShareField.PRAYERS_TODAY) { farz.count { it.date == days.endInclusive && it.prayedAt != null }.toString() }
        pick.value(ShareField.PRAYERS_ON_TIME) { farz.count { it.status == PrayerStatus.ADA }.toString() }
        pick.value(ShareField.PRAYERS_MADE_UP) { farz.count { it.status == PrayerStatus.QAZA_DONE }.toString() }
        pick.value(ShareField.PRAYERS_OWED) { farz.count { it.status == PrayerStatus.QAZA_DUE }.toString() }
        entries.groupBy { it.date }.forEach { (date, day) ->
            fun state(rows: List<PrayerEntry>) = rows.sortedBy { it.prayer }.joinToString(",") { "${it.prayer.name}=${it.status.name}" }.ifEmpty { null }
            pick.day(date, ShareField.PRAYER_STATE) { state(day.filter { it.prayer.isFarz }) }
            pick.day(date, ShareField.PRAYER_HOURS) {
                day.filter { it.prayer.isFarz && it.prayedAt != null }.sortedBy { it.prayer }.joinToString(",") { "${it.prayer.name}=${it.prayedAt!!.toEpochMilli()}" }.ifEmpty { null }
            }
            pick.day(date, ShareField.WITR) { day.firstOrNull { it.prayer == Prayer.WITR }?.status?.name }
        }
        source.nafl.filter { !it.deleted && it.date in days }.groupBy { it.date }.forEach { (date, prayed) ->
            pick.day(date, ShareField.NAFL) { prayed.sumOf { it.rakats }.toString() }
        }
    }

    /** A fast that was not kept is left out, for whatever reason it was not. Only the number still owed can be shared, on its own. */
    private fun fasts(pick: Picker, fasts: List<Fast>, days: ClosedRange<LocalDate>) {
        val kept = fasts.filter { !it.deleted && !it.kind.isOwed && it.date != null && it.date in days }
        pick.value(ShareField.FAST_TODAY) { if (kept.any { it.date == days.endInclusive }) "1" else "0" }
        pick.value(ShareField.FASTS_KEPT) {
            listOf(FastKind.RAMADAN, FastKind.QAZA, FastKind.NAFL).joinToString(",") { kind -> "${kind.name}=${kept.count { it.kind == kind }}" }
        }
        pick.value(ShareField.FASTS_OWED) { FastRules.due(fasts.filter { !it.deleted }).toString() }
        kept.forEach { fast -> pick.day(fast.date!!, ShareField.FAST_DAYS) { fast.kind.name } }
    }

    private fun streaks(pick: Picker, source: ShareSource) {
        pick.value(ShareField.STREAK_NOW) { source.streak.toString() }
        pick.value(ShareField.STREAK_BEST) { source.bestStreak.toString() }
        pick.value(ShareField.STREAK_GOAL) { source.settings.reward.goalDays.toString() }
    }

    private fun health(pick: Picker, health: List<HealthDay>, mode: ShareMode, today: LocalDate) {
        pick.value(ShareField.HEALTH_TODAY) { if (health.any { it.date == today && it.hasValues }) "1" else "0" }
        val read: Map<ShareField, (HealthDay) -> String?> = mapOf(
            ShareField.WATER to { day -> positive(day.waterGlasses) },
            ShareField.SLEEP to { day -> positive(day.sleepMinutes) },
            ShareField.WALK to { day -> positive(day.walkMinutes) },
            ShareField.STEPS to { day -> positive(day.steps) },
            ShareField.MOOD to { day -> positive(day.mood) },
            ShareField.CARE to { day -> day.careSet.map { it.name }.sorted().joinToString(",").ifEmpty { null } },
            ShareField.WEIGHT to { day -> positive(day.weightGrams) },
            ShareField.PULSE to { day -> day.metricMap()[Metric.PULSE]?.toString() },
            ShareField.BLOOD_PRESSURE to { day ->
                day.metricMap().let { map -> map[Metric.SYSTOLIC]?.let { upper -> map[Metric.DIASTOLIC]?.let { "$upper/$it" } } }
            },
            ShareField.SUGAR to { day -> day.metricMap()[Metric.SUGAR]?.toString() },
            ShareField.EXERCISE to { day -> day.metricMap()[Metric.EXERCISE]?.toString() },
            ShareField.SCREEN to { day -> day.metricMap()[Metric.SCREEN_MINUTES]?.toString() },
            ShareField.FOOD to { day ->
                day.metricMap().filterKeys { it in FOOD }.entries.joinToString(",") { "${it.key.name}=${it.value}" }.ifEmpty { null }
            },
        )
        if (mode == ShareMode.SUMMARY) {
            // An average of the days with an entry, followed by how many days that were.
            read.forEach { (field, of) ->
                pick.value(field) {
                    val known = health.mapNotNull(of)
                    if (known.isEmpty()) null
                    else if (field == ShareField.BLOOD_PRESSURE) "${average(known) { it.substringBefore("/") }}/${average(known) { it.substringAfter("/") }}|${known.size}"
                    else "${average(known) { it }}|${known.size}"
                }
            }
        } else {
            health.forEach { day -> read.forEach { (field, of) -> pick.day(day.date, field) { of(day) } } }
        }
    }

    private fun positive(value: Int) = value.takeIf { it > 0 }?.toString()
    private inline fun average(values: List<String>, part: (String) -> String) = Math.round(values.map { part(it).toInt() }.average())

    private fun symptoms(pick: Picker, entries: List<SymptomEntry>, today: LocalDate) {
        pick.value(ShareField.SYMPTOM_TODAY) { if (entries.any { it.date == today }) "1" else "0" }
        entries.groupBy { it.date }.forEach { (date, all) ->
            val day = all.sortedBy { it.at }
            pick.day(date, ShareField.SYMPTOM_NAMES) { day.joinToString(",") { it.kind.name } }
            pick.day(date, ShareField.SYMPTOM_SEVERITY) {
                // Without the names, only how strong the strongest was.
                if (pick.has(ShareField.SYMPTOM_NAMES)) day.joinToString(",") { it.severity.toString() } else day.maxOf { it.severity }.toString()
            }
            pick.day(date, ShareField.SYMPTOM_NOTES) { day.map { it.note }.filter { it.isNotBlank() }.joinToString("\n").ifEmpty { null } }
        }
    }

    private val FOOD = setOf(Metric.FRUIT, Metric.PROTEIN, Metric.IRON, Metric.CALCIUM, Metric.FOLIC)
}

/** Reads "NAME=value,NAME=value" as written above. */
fun pairsOf(text: String?): Map<String, String> =
    text.orEmpty().split(",").filter { "=" in it }.associate { it.substringBefore("=") to it.substringAfter("=") }

/** Trips or recitations inside a received part, as records of [person]. */
fun SharedPart.tripsOf(person: Person): List<Trip> = listOf(values[ShareField.TRIP_LIST], Trip.serializer()).map { it.copy(ownerId = person.id) }
fun SharedPart.recitationsOf(person: Person): List<Recitation> = listOf(values[ShareField.RECITATION_LIST], Recitation.serializer()).map { it.copy(ownerId = person.id) }

private val lenient = Json { ignoreUnknownKeys = true }

private fun <T> listOf(text: String?, type: KSerializer<T>): List<T> = try {
    text?.let { lenient.decodeFromString(ListSerializer(type), it) }.orEmpty()
} catch (_: SerializationException) {
    emptyList() // Written by a newer version of the app.
}

/** The prayers inside a received part, in the form the rest of the app knows. */
fun SharedPart.prayersOf(person: String): List<PrayerEntry> = days.flatMap { (date, values) ->
    val hours = pairsOf(values[ShareField.PRAYER_HOURS])
    val states = pairsOf(values[ShareField.PRAYER_STATE]).ifEmpty { hours.mapValues { PrayerStatus.ADA.name } }
    states.mapNotNull { (name, status) ->
        val prayer = Prayer.entries.firstOrNull { it.name == name } ?: return@mapNotNull null
        val state = PrayerStatus.entries.firstOrNull { it.name == status } ?: return@mapNotNull null
        PrayerEntry(
            PrayerEntry.idOf(person, date, prayer), person, date, prayer, state,
            hours[name]?.toLongOrNull()?.let(Instant::ofEpochMilli), Instant.EPOCH, pendingSync = false,
        )
    }
}