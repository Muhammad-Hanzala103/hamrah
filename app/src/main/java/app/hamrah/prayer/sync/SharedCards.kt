// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.sync

import android.content.Context
import app.hamrah.prayer.core.time.PrayerSchedule
import app.hamrah.prayer.data.Circle
import app.hamrah.prayer.data.CircleStore
import app.hamrah.prayer.data.InstantSerializer
import app.hamrah.prayer.data.ModuleRepository
import app.hamrah.prayer.data.Pauses
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.PrayerEntry
import app.hamrah.prayer.data.PrayerRepository
import app.hamrah.prayer.data.PrayerStats
import app.hamrah.prayer.data.Recitation
import app.hamrah.prayer.data.SettingsStore
import app.hamrah.prayer.data.Trip
import app.hamrah.prayer.reminder.PrayerNotifications
import app.hamrah.prayer.secure.DeviceKey
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** One category on its way to one person. Without a [part] nothing may be seen, and the server is told so first. */
class Outgoing(val to: String, val category: ShareCategory, val grant: Grant, val part: SharedPart?)

/** What the sync engine needs to pass on, without knowing what it says. */
interface CardExchange {
    /** The groups as they are now. Whoever is no longer in them gets nothing from here on. */
    suspend fun circle(circle: Circle)

    /** Every category that was ever touched, for every person. */
    suspend fun outgoing(): List<Outgoing>

    /** What the owner chose on another phone of theirs. */
    suspend fun settled(to: String, category: ShareCategory, grant: Grant)

    /** The server has it. That is all it means. */
    suspend fun accepted(to: String, category: ShareCategory)

    /** Everything that others share now. What is not in it is no longer shared, or never was: both look the same. */
    suspend fun received(parts: Map<String, Map<ShareCategory, SharedPart>>)

    /** Kind reminders by who sent them, in milliseconds. */
    suspend fun nudged(nudges: Map<String, Long>)
}

/** A part of the records of somebody else on this phone. */
@Serializable
data class Received(val part: SharedPart, @Serializable(InstantSerializer::class) val confirmedAt: Instant) {
    /**
     * Whether it may be shown now. Sensitive parts need the server's word that they are still shared,
     * given not long ago; the others stay readable without a connection until they end.
     */
    fun isVisible(now: Instant): Boolean {
        val ends = part.until
        return (ends == null || ends > now) && (!part.category.sensitive || Duration.between(confirmedAt, now) < FRESH)
    }

    companion object {
        val FRESH: Duration = Duration.ofMinutes(30)
    }
}

/** What this phone holds of others, by their id, encrypted with a key of this phone and in no backup. */
class ReceivedParts(private val file: File, private val key: DeviceKey) {
    private val json = Json { ignoreUnknownKeys = true }
    private val type = MapSerializer(String.serializer(), MapSerializer(ShareCategory.serializer(), Received.serializer()))
    private val lock = Mutex()
    private val state = MutableStateFlow<Map<String, Map<ShareCategory, Received>>?>(null)
    val parts: Flow<Map<String, Map<ShareCategory, Received>>> = state.filterNotNull().onStart { load() }

    suspend fun set(all: Map<String, Map<ShareCategory, Received>>) {
        load()
        lock.withLock {
            if (all == state.value) return@withLock
            withContext(Dispatchers.IO) {
                if (all.isEmpty()) file.delete() else file.writeBytes(key.seal(json.encodeToString(type, all).toByteArray()))
            }
            state.value = all
        }
    }

    suspend fun clear() = lock.withLock {
        withContext(Dispatchers.IO) { file.delete() }
        state.value = emptyMap()
    }

    private suspend fun load() = lock.withLock {
        if (state.value != null) return@withLock
        state.value = withContext(Dispatchers.IO) {
            try {
                if (!file.exists()) emptyMap() else key.open(file.readBytes())?.let { json.decodeFromString(type, it.decodeToString()) }.orEmpty()
            } catch (_: SerializationException) {
                emptyMap() // It comes again with the next synchronisation.
            }
        }
    }
}

class SharedCards(
    private val context: Context,
    private val settings: SettingsStore,
    private val prayers: PrayerRepository,
    private val modules: ModuleRepository,
    private val received: ReceivedParts,
    private val people: CircleStore,
    private val clock: Clock,
    private val schedule: PrayerSchedule,
    private val pauses: Flow<Pauses>,
) : CardExchange {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun circle(circle: Circle) {
        people.set(circle)
        settings.stopSharingWith { person -> circle.people.none { it.id == person } }
    }

    override suspend fun outgoing(): List<Outgoing> {
        val now = clock.instant()
        return settings.settings.first().grants.flatMap { (person, grants) ->
            grants.map { (category, grant) -> Outgoing(person, category, grant, if (grant.isOn(now)) preview(person, category, grant) else null) }
        }
    }

    /** Exactly what [person] receives for [grant]; also what the owner is shown beforehand. */
    suspend fun preview(person: String, category: ShareCategory, grant: Grant): SharedPart? {
        val current = settings.settings.first()
        val owner = current.owner ?: return null
        val now = clock.instant()
        val today = now.atZone(schedule.zone).toLocalDate()
        if (category == ShareCategory.CYCLE) {
            // Prepared when the private area was last open. While it is locked, nothing more is known here.
            return settings.cycleShares.first()[person]?.let(::part)?.within(grant, today)
        }
        val entries = prayers.observeAll(owner.id).first()
        val exempt = pauses.first().days(schedule.zone, today)
        val source = ShareSource(
            current, entries, modules.nafl(owner.id).first(), modules.fasts(owner.id).first(), modules.health(owner.id).first(),
            modules.symptoms(owner.id).first(), modules.trips(owner.id).first(), modules.recitations.first().filter { it.ownerId == owner.id },
            PrayerStats.of(entries, today, exempt).streakDays, PrayerStats.longest(entries, exempt), schedule,
        )
        return Projection.of(category, grant, source, today)
    }

    override suspend fun settled(to: String, category: ShareCategory, grant: Grant) = settings.takeGrant(to, category, grant)

    override suspend fun accepted(to: String, category: ShareCategory) = settings.setAccepted(to, category, clock.millis())

    override suspend fun received(parts: Map<String, Map<ShareCategory, SharedPart>>) {
        val now = clock.instant()
        received.set(
            parts.mapValues { (_, all) ->
                // Once more only what the part itself says it may hold.
                all.filter { (category, part) -> part.category == category }.mapValues { (_, part) ->
                    Received(
                        part.copy(
                            values = part.values.filterKeys { it in part.fields },
                            days = part.days.mapValues { (_, day) -> day.filterKeys { it in part.fields } },
                        ),
                        now,
                    )
                }
            }.filterValues { it.isNotEmpty() },
        )
    }

    /** Shows each kind reminder that has not been shown yet. */
    override suspend fun nudged(nudges: Map<String, Long>) {
        val current = settings.settings.first()
        for ((sender, at) in nudges) {
            val age = Duration.between(Instant.ofEpochMilli(at), clock.instant())
            // An old reminder is only noise, but it still counts as seen.
            val wanted = current.acceptNudges && current.notices.family && !pauses.first().isQuiet(clock.instant())
            if (settings.markNudgeSeen(sender, at) && wanted && age < Duration.ofHours(2)) {
                people.circle.value.find(Person(sender))?.let { PrayerNotifications.showNudge(context, it.name) }
            }
        }
    }

    private fun part(text: String): SharedPart? = try {
        json.decodeFromString(SharedPart.serializer(), text)
    } catch (_: SerializationException) {
        null
    }
}

typealias Parts = Map<ShareCategory, Received>

/** What this phone may show of others, always as each of them allowed it. */
interface FamilyView {
    /** By the id of the person. Whoever shares nothing is not in it. */
    val parts: Flow<Map<String, Parts>>
}

fun FamilyView.of(person: Person): Flow<Parts> = parts.map { it[person.id].orEmpty() }

/** Everybody's trips and recitations that may be seen or heard here, newest first. */
fun Map<String, Parts>.trips(now: Instant): List<Trip> =
    flatMap { (id, parts) -> parts[ShareCategory.TRIPS]?.takeIf { it.isVisible(now) }?.part?.tripsOf(Person(id)).orEmpty() }.sortedByDescending { it.departedAt }

fun Map<String, Parts>.recitations(now: Instant): List<Recitation> =
    flatMap { (id, parts) -> parts[ShareCategory.RECITATIONS]?.takeIf { it.isVisible(now) }?.part?.recitationsOf(Person(id)).orEmpty() }.sortedByDescending { it.recordedAt }

/** Birthdays, as far as they were shared. */
fun Map<String, Parts>.birthdays(now: Instant): Map<Person, LocalDate> = mapNotNull { (id, parts) ->
    val text = parts[ShareCategory.PROFILE]?.takeIf { it.isVisible(now) }?.part?.values?.get(ShareField.BIRTH_DATE) ?: return@mapNotNull null
    runCatching { LocalDate.parse(text) }.getOrNull()?.let { Person(id) to it }
}.toMap()

/** Every prayer of [person] that this phone may show. */
fun Parts.prayers(person: Person, now: Instant): List<PrayerEntry> =
    this[ShareCategory.PRAYERS]?.takeIf { it.isVisible(now) }?.part?.prayersOf(person.id).orEmpty()

/** How many of the five prayers of [date] the person has prayed, or null when that is not shared or not known. */
fun Parts.prayedOn(date: LocalDate, now: Instant): Int? {
    val part = this[ShareCategory.PRAYERS]?.takeIf { it.isVisible(now) }?.part ?: return null
    part.values[ShareField.PRAYERS_TODAY]?.takeIf { part.to == date }?.toIntOrNull()?.let { return it }
    return part.prayersOf("").filter { it.date == date && it.prayer.isFarz }.takeIf { it.isNotEmpty() }?.count { it.prayedAt != null }
}

/** Received through sync. */
class SyncedFamily(received: ReceivedParts) : FamilyView {
    override val parts = received.parts
}
