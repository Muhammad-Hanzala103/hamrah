// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import app.hamrah.prayer.core.time.TimeWindow
import app.hamrah.prayer.secure.DeviceKey
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** [quiet] is false while prayers are expected again but missing ones do not count against anyone. */
@Serializable
data class PauseRange(
    @Serializable(InstantSerializer::class) val from: Instant,
    @Serializable(InstantSerializer::class) val to: Instant?,
    val quiet: Boolean = true,
)

/**
 * When not to ask about prayer, and at which moments to show a neutral reminder. This is all that
 * the app may know while the private records are locked, and it holds no reason.
 */
@Serializable
data class Pauses(
    val ranges: List<PauseRange> = emptyList(),
    val notices: List<@Serializable(InstantSerializer::class) Instant> = emptyList(),
) {
    fun isQuiet(at: Instant) = ranges.any { it.quiet && at >= it.from && (it.to == null || at < it.to) }

    /** A prayer is not asked about when any part of its time was in a pause. */
    fun touches(window: TimeWindow) = ranges.any { it.from < window.end && (it.to == null || it.to > window.start) }

    /** Days up to [today] that neither add to a streak nor break it. */
    fun days(zone: ZoneId, today: LocalDate): Set<LocalDate> = ranges.flatMapTo(mutableSetOf()) { range ->
        val last = minOf(range.to?.atZone(zone)?.toLocalDate() ?: today, today)
        generateSequence(range.from.atZone(zone).toLocalDate()) { it.plusDays(1) }.takeWhile { it <= last }.toList()
    }
}

/** Keeps [Pauses] encrypted with a key of this phone, readable without a PIN so that alarms can stay silent. */
class PauseStore(
    private val file: File,
    private val key: DeviceKey,
) {
    private val lock = Mutex()
    private val stored = MutableStateFlow<Pauses?>(null)

    val pauses: Flow<Pauses> = stored.filterNotNull().onStart { load() }

    suspend fun save(pauses: Pauses) = lock.withLock {
        withContext(Dispatchers.IO) {
            val temporary = File(file.path + ".tmp")
            temporary.writeBytes(key.seal(Json.encodeToString(Pauses.serializer(), pauses).toByteArray()))
            temporary.renameTo(file)
        }
        stored.value = pauses
    }

    private suspend fun load() = lock.withLock {
        if (stored.value != null) return@withLock
        stored.value = withContext(Dispatchers.IO) {
            try {
                if (!file.exists()) Pauses()
                else key.open(file.readBytes())?.let { Json.decodeFromString(Pauses.serializer(), it.decodeToString()) } ?: Pauses()
            } catch (_: SerializationException) {
                Pauses()
            }
        }
    }
}