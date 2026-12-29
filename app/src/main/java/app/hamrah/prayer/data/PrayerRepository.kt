// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import app.hamrah.prayer.core.time.GeoPoint
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.core.time.PrayerSchedule
import app.hamrah.prayer.core.time.TimeWindow
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class LogResult { LOGGED, ALREADY_LOGGED, TOO_EARLY, IN_FUTURE, WINDOW_OVER }

class PrayerRepository(
    private val dao: PrayerDao,
    private val schedule: PrayerSchedule,
    private val clock: Clock,
    private val onChanged: suspend () -> Unit = {},
) {
    private val writeLock = Mutex()

    fun observeDay(ownerId: String, date: LocalDate): Flow<List<PrayerEntry>> =
        dao.observeRange(ownerId, date, date)

    fun observeAll(ownerId: String): Flow<List<PrayerEntry>> = dao.observeAll(ownerId)

    /**
     * Records that a prayer was prayed at [at]. Whether it counts as on time follows from the
     * prayer's window. A second tap keeps the first time unless [replace] is set by an edit.
     */
    suspend fun log(
        ownerId: String,
        date: LocalDate,
        prayer: Prayer,
        place: GeoPoint,
        at: Instant = clock.instant(),
        replace: Boolean = false,
        source: LogSource = if (replace) LogSource.LATER else LogSource.APP,
    ): LogResult = write {
        val window = schedule.window(prayer, schedule.times(date, place))
        val existing = dao.find(PrayerEntry.idOf(ownerId, date, prayer))?.takeUnless { it.deleted }
        when {
            existing?.prayedAt != null && !replace -> LogResult.ALREADY_LOGGED
            at > clock.instant() -> LogResult.IN_FUTURE
            at < window.start -> LogResult.TOO_EARLY
            at >= window.end && !prayer.hasQaza -> LogResult.WINDOW_OVER
            else -> {
                val status = if (at in window) PrayerStatus.ADA else PrayerStatus.QAZA_DONE
                save(ownerId, date, prayer, status, at, window, source)
                // Witr belongs to Isha: whoever enters Isha has prayed it, unless it already says something else.
                if (prayer == Prayer.ISHA && witrFollows(existing, find(ownerId, date, Prayer.WITR))) {
                    save(ownerId, date, Prayer.WITR, status, at, window, source)
                }
                LogResult.LOGGED
            }
        }
    }

    /** Confirms a missed prayer, which then stays on the Qaza list until it is made up. */
    suspend fun markMissed(ownerId: String, date: LocalDate, prayer: Prayer) = write {
        require(prayer.hasQaza) { "$prayer has no Qaza" }
        val before = find(ownerId, date, prayer)
        save(ownerId, date, prayer, PrayerStatus.QAZA_DUE, prayedAt = null)
        if (prayer == Prayer.ISHA && witrFollows(before, find(ownerId, date, Prayer.WITR))) {
            save(ownerId, date, Prayer.WITR, PrayerStatus.QAZA_DUE, prayedAt = null)
        }
    }

    /** Puts an entry back as it was before a change or deletion, or removes it when there was none. */
    suspend fun putBack(ownerId: String, date: LocalDate, prayer: Prayer, entry: PrayerEntry?) {
        if (entry == null) delete(ownerId, date, prayer)
        else write {
            val witr = find(ownerId, date, Prayer.WITR).takeIf { prayer == Prayer.ISHA && it != null && witrFollows(find(ownerId, date, prayer), it) }
            dao.upsert(entry.copy(deleted = false, updatedAt = clock.instant(), pendingSync = true))
            // The Witr that went along with the change goes back with it.
            witr?.let {
                dao.upsert(
                    it.copy(
                        status = entry.status, prayedAt = entry.prayedAt, windowStart = entry.windowStart, windowEnd = entry.windowEnd,
                        source = entry.source, updatedAt = clock.instant(), pendingSync = true,
                    ),
                )
            }
        }
    }

    suspend fun delete(ownerId: String, date: LocalDate, prayer: Prayer) = write {
        val entry = find(ownerId, date, prayer) ?: return@write
        val witr = find(ownerId, date, Prayer.WITR).takeIf { prayer == Prayer.ISHA && it != null && witrFollows(entry, it) }
        listOfNotNull(entry, witr).forEach { dao.upsert(it.copy(deleted = true, updatedAt = clock.instant(), pendingSync = true)) }
    }

    private suspend fun find(ownerId: String, date: LocalDate, prayer: Prayer) =
        dao.find(PrayerEntry.idOf(ownerId, date, prayer))?.takeUnless { it.deleted }

    /** True while Witr has no entry of its own that differs from the one of Isha. */
    private fun witrFollows(isha: PrayerEntry?, witr: PrayerEntry?) =
        witr == null || (isha != null && isha.status == witr.status && isha.prayedAt == witr.prayedAt)

    private suspend fun save(
        ownerId: String,
        date: LocalDate,
        prayer: Prayer,
        status: PrayerStatus,
        prayedAt: Instant?,
        window: TimeWindow? = null,
        source: LogSource = LogSource.APP,
    ) = dao.upsert(
        PrayerEntry(
            id = PrayerEntry.idOf(ownerId, date, prayer),
            ownerId = ownerId,
            date = date,
            prayer = prayer,
            status = status,
            prayedAt = prayedAt,
            updatedAt = clock.instant(),
            zone = schedule.zone.id,
            windowStart = window?.start,
            windowEnd = window?.end,
            source = source,
        ),
    )

    private suspend fun <T> write(block: suspend () -> T): T {
        val result = writeLock.withLock { block() }
        onChanged()
        return result
    }
}
