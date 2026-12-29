// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import app.hamrah.prayer.data.AyahRef
import app.hamrah.prayer.data.HadithMark
import app.hamrah.prayer.data.ModuleRepository
import app.hamrah.prayer.data.HamrahDatabase
import app.hamrah.prayer.data.Profile
import app.hamrah.prayer.data.SettingsStore
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream
import java.time.Clock
import java.time.Instant
import java.util.UUID
import java.util.zip.ZipException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

enum class RestoreResult { DONE, UNREADABLE, OTHER_PERSON, NEWER_APP_NEEDED }

/** How much a copy holds; safe to show, since it is only numbers. */
data class BackupSummary(val savedAt: Instant, val counts: Map<BackupPart, Int>) {
    val records: Int get() = counts.values.sum()
}

/** Makes and restores encrypted copies of one person's records. */
class BackupManager(
    private val context: Context,
    private val database: HamrahDatabase,
    private val modules: ModuleRepository,
    private val settings: SettingsStore,
    private val photo: File,
    private val clock: Clock,
    private val onRestored: suspend () -> Unit,
) {
    /** Writes everything, including gift files and recitations, to [target]. Null when it could not be written. */
    suspend fun export(target: Uri, password: CharArray): BackupSummary? = write(password) {
        context.contentResolver.openOutputStream(target, "wt") ?: throw FileNotFoundException()
    }

    suspend fun export(target: File, password: CharArray): BackupSummary? = write(password) { target.outputStream() }

    private suspend fun write(password: CharArray, open: () -> OutputStream): BackupSummary? = withContext(Dispatchers.IO) {
        val data = collect() ?: return@withContext null
        try {
            BackupArchive.write(open(), password, data, photo, modules::fileOf)
            summary(data)
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null // The place chosen by hand was withdrawn.
        }
    }

    /** What this phone holds at the moment. */
    suspend fun summary(): BackupSummary? = withContext(Dispatchers.IO) { collect()?.let(::summary) }

    private fun summary(data: BackupData) = BackupSummary(
        data.savedAt ?: Instant.EPOCH,
        mapOf(
            BackupPart.PRAYERS to data.prayers.count { !it.deleted }, BackupPart.FASTS to data.fasts.count { !it.deleted },
            BackupPart.NAFL to data.nafl.count { !it.deleted }, BackupPart.HEALTH to data.health.size,
            BackupPart.SYMPTOMS to data.symptoms.count { !it.deleted }, BackupPart.TRIPS to data.trips.count { !it.deleted },
            BackupPart.GIFTS to data.gifts.count { !it.deleted }, BackupPart.GIFT_FILES to data.giftFiles.count { !it.deleted },
            BackupPart.RECITATIONS to data.recitations.count { !it.deleted },
            BackupPart.QAZA to data.debts.count { !it.deleted }, BackupPart.HIFZ to data.hifz.count { !it.deleted },
        ),
    )

    class Opening(val backup: OpenedBackup?, val problem: RestoreResult?)

    suspend fun open(source: Uri, password: CharArray): Opening = open(password) {
        context.contentResolver.openInputStream(source) ?: throw FileNotFoundException()
    }

    suspend fun open(source: File, password: CharArray): Opening = open(password) { source.inputStream() }

    /** Checks the whole file and the person it belongs to. Nothing on the phone changes. The caller closes the backup. */
    private suspend fun open(password: CharArray, input: () -> java.io.InputStream): Opening = withContext(Dispatchers.IO) {
        val work = File(context.cacheDir, "restore-${UUID.randomUUID()}")
        val opened = try {
            input().use { BackupArchive.read(it, password, work) }
        } catch (_: UnreadableBackupException) {
            null
        } catch (_: ZipException) {
            null
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
        val problem = when {
            opened == null -> RestoreResult.UNREADABLE
            opened.data.version > BackupData.CURRENT_VERSION -> RestoreResult.NEWER_APP_NEEDED
            opened.data.ownerId != settings.settings.first().owner?.id -> RestoreResult.OTHER_PERSON
            else -> null
        }
        if (problem != null) work.deleteRecursively()
        Opening(opened.takeIf { problem == null }, problem)
    }

    suspend fun preview(backup: OpenedBackup, mode: RestoreMode): List<PartPreview> =
        withContext(Dispatchers.IO) { Restorer(database.backupDao(), backup.data.ownerId).preview(backup.data, mode) }

    /**
     * Restores what was looked at before. Either all records arrive or none. Files come first: one
     * without a record is harmless, a record without its file is not.
     */
    suspend fun restore(backup: OpenedBackup, mode: RestoreMode): Boolean = withContext(Dispatchers.IO) {
        val data = backup.data
        try {
            for (id in data.fileIds) {
                val stored = modules.fileOf(id)
                val unpacked = backup.file(id)
                if (unpacked == null || stored.exists()) continue
                stored.parentFile?.mkdirs()
                val partial = File(stored.path + ".part")
                unpacked.copyTo(partial, overwrite = true)
                if (!partial.renameTo(stored)) throw IOException("Could not store a file")
            }
        } catch (_: IOException) {
            return@withContext false
        }
        database.withTransaction { Restorer(database.backupDao(), data.ownerId).apply(data, mode, clock.instant()) }
        restoreSettings(data, mode, backup.photo)
        onRestored()
        true
    }

    private suspend fun restoreSettings(data: BackupData, mode: RestoreMode, picture: File?) {
        val replace = mode == RestoreMode.REPLACE
        settings.importChoices(data.settings, replace)
        settings.updateMosque { if (it.isEmpty || replace) data.mosque else it }
        val takePhoto = picture != null && (replace || !photo.exists())
        if (takePhoto) picture.copyTo(photo, overwrite = true)
        settings.updateProfile {
            val kept = if (takePhoto) clock.millis() else it.photo
            if (replace || it.copy(photo = 0) == Profile()) data.profile.copy(photo = kept) else it.copy(photo = kept)
        }
        val before = settings.reading.first()
        if (replace) before.bookmarks.filter { it.toString() !in data.bookmarks }.forEach { settings.setBookmark(it, false) }
        data.bookmarks.mapNotNull(AyahRef::parse).forEach { settings.setBookmark(it, true) }
        val marks = settings.hadithMarks.first()
        if (replace) marks.filter { it.toString() !in data.hadithMarks }.forEach { settings.setHadithMark(it, false) }
        data.hadithMarks.mapNotNull(HadithMark::parse).forEach { settings.setHadithMark(it, true) }
        if (before.lastRead == null || replace) data.lastRead?.let(AyahRef::parse)?.let { settings.setLastRead(it) }
    }

    private suspend fun collect(): BackupData? {
        val current = settings.settings.first()
        val owner = current.owner ?: return null
        val reading = settings.reading.first()
        val choices = settings.exportChoices()
        val hadithMarks = settings.hadithMarks.first().map(HadithMark::toString)
        val dao = database.backupDao()
        val now = clock.instant()
        return database.withTransaction {
            // Of others only what was given for good: presents that are already open.
            val gifts = dao.gifts().filter { it.fromId == owner.id || (it.received && it.unlockAt <= now) }
            val names = gifts.mapTo(mutableSetOf()) { it.id }
            BackupData(
                ownerId = owner.id,
                prayers = dao.prayers().filter { it.ownerId == owner.id },
                trips = dao.trips().filter { it.ownerId == owner.id },
                gifts = gifts,
                giftFiles = dao.giftFiles().filter { it.giftId in names },
                health = dao.health().filter { it.ownerId == owner.id },
                lastRead = reading.lastRead?.toString(),
                bookmarks = reading.bookmarks.map(AyahRef::toString),
                hadithMarks = hadithMarks,
                recitations = dao.recitations().filter { it.ownerId == owner.id },
                fasts = dao.fasts().filter { it.ownerId == owner.id },
                nafl = dao.nafl().filter { it.ownerId == owner.id },
                symptoms = dao.symptoms().filter { it.ownerId == owner.id },
                debts = dao.debts().filter { it.ownerId == owner.id },
                hifz = dao.hifz().filter { it.ownerId == owner.id },
                mosque = current.mosque,
                profile = current.profile.copy(photo = 0),
                settings = choices,
                savedAt = now,
            )
        }
    }
}