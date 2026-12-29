// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.backup

import app.hamrah.prayer.data.BackupDao
import app.hamrah.prayer.data.HealthDay
import java.time.Instant

/** The kinds of records in a backup, in the order they are shown. */
enum class BackupPart { PRAYERS, FASTS, NAFL, HEALTH, SYMPTOMS, TRIPS, GIFTS, GIFT_FILES, RECITATIONS, QAZA, HIFZ }

enum class RestoreMode {
    /** Adds what is missing; for the same record the later change stays. */
    MERGE,

    /** Afterwards this phone says what the backup says. */
    REPLACE,
}

/** What restoring would do to one kind of records. Deleted ones are not counted. */
data class PartPreview(
    val part: BackupPart, val inBackup: Int, val here: Int,
    /** Missing on this phone. */
    val new: Int,
    /** On both sides, and the backup's version would be taken. */
    val changed: Int,
    /** Not in the backup. Merging keeps them, replacing removes them. */
    val onlyHere: Int,
)

/** Rows of [incoming] that are missing from [existing] or were changed later. */
fun <T> newerRows(incoming: List<T>, existing: List<T>, id: (T) -> String, updatedAt: (T) -> Instant): List<T> {
    val known = existing.associateBy(id)
    return incoming.filter { row -> known[id(row)]?.let { updatedAt(row) > updatedAt(it) } ?: true }
}

/**
 * Brings the records of a backup into the database. Everything happens in one transaction, and
 * doing it twice changes nothing more. Deletions are markers, so an old backup cannot bring back
 * by merging what was deleted later.
 */
class Restorer(private val dao: BackupDao, private val ownerId: String) {
    private inner class Table<T>(
        val part: BackupPart,
        val incoming: List<T>,
        val load: suspend () -> List<T>,
        val save: suspend (List<T>) -> Unit,
        val id: (T) -> String,
        val updatedAt: (T) -> Instant,
        val isGone: (T) -> Boolean,
        /** The row as the cloud has not seen it, changed at the given moment. */
        val mark: (T, Instant) -> T,
        val remove: (T) -> T,
        /**
         * What a restored row takes from the one on this phone, if there is one. Whether something is
         * shared is never taken from a backup, since that may have been stopped in the meantime.
         */
        val carry: (T, T?) -> T = { row, _ -> row },
    ) {
        private fun plain(row: T) = carry(mark(row, Instant.EPOCH), null)
        private fun same(a: T, b: T) = plain(a) == plain(b)

        private fun toTake(here: List<T>, mode: RestoreMode): List<T> = when (mode) {
            RestoreMode.MERGE -> newerRows(incoming, here, id, updatedAt)
            RestoreMode.REPLACE -> here.associateBy(id).let { known -> incoming.filter { row -> known[id(row)]?.let { !same(it, row) } ?: true } }
        }

        suspend fun preview(mode: RestoreMode): PartPreview {
            val here = load()
            val known = here.associateBy(id)
            val take = toTake(here, mode)
            val names = incoming.mapTo(mutableSetOf(), id)
            return PartPreview(
                part, incoming.count { !isGone(it) }, here.count { !isGone(it) },
                new = take.count { !isGone(it) && (known[id(it)]?.let(isGone) ?: true) },
                changed = take.count { row -> known[id(row)]?.let { !isGone(it) } ?: false },
                onlyHere = here.count { !isGone(it) && id(it) !in names },
            )
        }

        suspend fun apply(mode: RestoreMode, now: Instant) {
            val here = load()
            val known = here.associateBy(id)
            val take = toTake(here, mode).map { carry(it, known[id(it)]) }
            if (mode == RestoreMode.MERGE) return save(take.map { mark(it, updatedAt(it)) })
            // A choice made now: it has to win over what the cloud and other phones still have.
            val names = incoming.mapTo(mutableSetOf(), id)
            val gone = here.filter { !isGone(it) && id(it) !in names }.map { mark(remove(it), now) }
            save(take.map { mark(it, now) } + gone)
        }
    }

    private fun tables(data: BackupData): List<Table<*>> {
        val sent = data.gifts.filter { it.fromId == ownerId }.mapTo(mutableSetOf()) { it.id }
        return listOf(
            Table(
                BackupPart.PRAYERS, data.prayers.filter { it.ownerId == ownerId }, { dao.prayers().filter { it.ownerId == ownerId } }, dao::putPrayers,
                { it.id }, { it.updatedAt }, { it.deleted }, { row, at -> row.copy(updatedAt = at, pendingSync = true) }, { it.copy(deleted = true) },
            ),
            Table(
                BackupPart.FASTS, data.fasts.filter { it.ownerId == ownerId }, { dao.fasts().filter { it.ownerId == ownerId } }, dao::putFasts,
                { it.id }, { it.updatedAt }, { it.deleted }, { row, at -> row.copy(updatedAt = at, pendingSync = true) }, { it.copy(deleted = true) },
            ),
            Table(
                BackupPart.NAFL, data.nafl.filter { it.ownerId == ownerId }, { dao.nafl().filter { it.ownerId == ownerId } }, dao::putNafl,
                { it.id }, { it.updatedAt }, { it.deleted }, { row, at -> row.copy(updatedAt = at, pendingSync = true) }, { it.copy(deleted = true) },
            ),
            Table(
                // A day of health has no marker for "deleted"; an empty one says the same.
                BackupPart.HEALTH, data.health.filter { it.ownerId == ownerId }, { dao.health().filter { it.ownerId == ownerId } }, dao::putHealth,
                { it.id }, { it.updatedAt }, { it == HealthDay(it.id, it.ownerId, it.date, updatedAt = it.updatedAt, pendingSync = it.pendingSync) },
                { row, at -> row.copy(updatedAt = at, pendingSync = true) }, { HealthDay(it.id, it.ownerId, it.date, updatedAt = it.updatedAt) },
            ),
            Table(
                BackupPart.SYMPTOMS, data.symptoms.filter { it.ownerId == ownerId }, { dao.symptoms().filter { it.ownerId == ownerId } }, dao::putSymptoms,
                { it.id }, { it.updatedAt }, { it.deleted }, { row, at -> row.copy(updatedAt = at, pendingSync = true) }, { it.copy(deleted = true) },
            ),
            Table(
                BackupPart.TRIPS, data.trips.filter { it.ownerId == ownerId }, { dao.trips().filter { it.ownerId == ownerId } }, dao::putTrips,
                { it.id }, { it.updatedAt }, { it.deleted }, { row, at -> row.copy(updatedAt = at, pendingSync = true) }, { it.copy(deleted = true) },
                carry = { row, here -> row.copy(shared = here?.shared ?: false) },
            ),
            Table(
                BackupPart.GIFTS, data.gifts.filter { it.id in sent }, { dao.gifts().filter { it.fromId == ownerId } }, dao::putGifts,
                { it.id }, { it.updatedAt }, { it.deleted }, { row, at -> row.copy(updatedAt = at, pendingSync = true) }, { it.copy(deleted = true) },
            ),
            Table(
                BackupPart.GIFT_FILES, data.giftFiles.filter { it.giftId in sent },
                { dao.gifts().filter { it.fromId == ownerId }.mapTo(mutableSetOf()) { it.id }.let { mine -> dao.giftFiles().filter { it.giftId in mine } } },
                dao::putGiftFiles,
                { it.id }, { it.updatedAt }, { it.deleted }, { row, at -> row.copy(updatedAt = at, pendingSync = true) }, { it.copy(deleted = true) },
            ),
            Table(
                BackupPart.RECITATIONS, data.recitations.filter { it.ownerId == ownerId }, { dao.recitations().filter { it.ownerId == ownerId } }, dao::putRecitations,
                { it.id }, { it.updatedAt }, { it.deleted },
                { row, at -> row.copy(updatedAt = at, pendingSync = true, fileSent = false) }, { it.copy(deleted = true) },
                carry = { row, here -> row.copy(shared = here?.shared ?: false) },
            ),
            Table(
                BackupPart.QAZA, data.debts.filter { it.ownerId == ownerId }, { dao.debts().filter { it.ownerId == ownerId } }, dao::putDebts,
                { it.id }, { it.updatedAt }, { it.deleted }, { row, at -> row.copy(updatedAt = at, pendingSync = true) }, { it.copy(deleted = true) },
            ),
            Table(
                BackupPart.HIFZ, data.hifz.filter { it.ownerId == ownerId }, { dao.hifz().filter { it.ownerId == ownerId } }, dao::putHifz,
                { it.id }, { it.updatedAt }, { it.deleted }, { row, at -> row.copy(updatedAt = at, pendingSync = true) }, { it.copy(deleted = true) },
            ),
        )
    }

    suspend fun preview(data: BackupData, mode: RestoreMode): List<PartPreview> = tables(data).map { it.preview(mode) }

    /** Has to run inside a transaction. */
    suspend fun apply(data: BackupData, mode: RestoreMode, now: Instant) {
        tables(data).forEach { it.apply(mode, now) }
        // Presents from others belong to both: they are only ever added.
        val received = data.gifts.filter { it.fromId != ownerId }
        val names = received.mapTo(mutableSetOf()) { it.id }
        dao.putGifts(newerRows(received, dao.gifts(), { it.id }, { it.updatedAt }).map { it.copy(pendingSync = false) })
        dao.putGiftFiles(newerRows(data.giftFiles.filter { it.giftId in names }, dao.giftFiles(), { it.id }, { it.updatedAt }).map { it.copy(pendingSync = false) })
    }
}