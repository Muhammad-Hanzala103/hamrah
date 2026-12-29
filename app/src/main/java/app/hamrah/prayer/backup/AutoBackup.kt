// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.backup

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import androidx.core.net.toUri
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.hamrah.prayer.container
import app.hamrah.prayer.secure.DeviceKey
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.security.SecureRandom
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Sealed copies for going back on this phone alone: before a restore, and before a new version of the app. */
enum class Kept(internal val file: String, internal val secret: String) { RESTORE("before-restore.sealed", "undo"), UPDATE("before-update.sealed", "undo_update") }

/** The copies in the folder the owner chose, as far as this phone knows. */
data class FolderState(
    /** Null while no folder is connected. */
    val name: String? = null,
    val sentAt: Instant? = null,
    val sentSize: Long = 0,
    /** A copy on this phone has not been sent yet. */
    val isWaiting: Boolean = false,
    val failure: BackupFailure? = null,
    val failedAt: Instant? = null,
    val isSending: Boolean = false,
)

data class AutoBackupState(
    val rhythm: BackupRhythm = BackupRhythm.OFF,
    val wifiOnly: Boolean = true,
    /** A file the user chose. Without one, and without a folder, only the copies on the phone are made. */
    val target: String? = null,
    val hasPassword: Boolean = false,
    /** The last copy on this phone that was made and read back without a mistake. */
    val savedAt: Instant? = null,
    val size: Long = 0,
    val counts: Map<BackupPart, Int> = emptyMap(),
    val nextAt: Instant? = null,
    val failure: BackupFailure? = null,
    val failedAt: Instant? = null,
    val running: Boolean = false,
    val folder: FolderState = FolderState(),
    /** What can still be gone back to. */
    val kept: Set<Kept> = emptySet(),
    /** The sealed copy of the private area: on, and whether the latest changes are in it. */
    val area: Boolean = false,
    val areaWaits: Boolean = false,
    val areaAt: Instant? = null,
) {
    /** The owner has to do something, or copies will not be made. */
    val needsOwner: Boolean get() = rhythm != BackupRhythm.OFF && (failure?.needsOwner == true || folder.failure?.needsOwner == true)
}

/**
 * Makes the encrypted copies by themselves, in two steps that do not wait for each other: a copy
 * inside the app, which needs no connection, and then its way to the folder the owner chose. Every
 * profile on the phone has a plan, copies and a folder of its own.
 */
class AutoBackup(
    private val context: Context, private val suffix: String, private val manager: BackupManager, private val key: DeviceKey,
    private val clock: Clock, private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val store = context.getSharedPreferences("auto_backup$suffix", Context.MODE_PRIVATE)
    private val directory = File(context.filesDir, "backups$suffix")
    private fun fileOf(kept: Kept) = File(directory, kept.file)
    private val busy = Mutex()
    private val sending = Mutex()
    private val access = FolderAccess(context, suffix)

    /** Tells copies of this installation from those of an older phone. It says nothing about the phone. */
    private val phone: String = store.getString(PHONE, null) ?: UUID.randomUUID().toString().take(8).also { store.edit { putString(PHONE, it) } }
    private val outside = FolderStore(context, access)
    private val keeper = CopyKeeper(outside, phone)
    private val mutableState = MutableStateFlow(read())
    val state: StateFlow<AutoBackupState> = mutableState.asStateFlow()

    /** The latest first. */
    fun copies(): List<File> = directory.listFiles { file -> file.name.endsWith(ENDING) }.orEmpty().sortedByDescending { it.name }

    fun setRhythm(rhythm: BackupRhythm) {
        if (rhythm == state.value.rhythm) return
        change {
            putString(RHYTHM, rhythm.name)
            putString(SINCE, LocalDate.now(clock.withZone(zone())).toString())
        }
        arrange()
        if (rhythm == BackupRhythm.OFF) work.cancelUniqueWork(UPLOADS + suffix)
    }

    fun setWifiOnly(on: Boolean) {
        change { putBoolean(WIFI, on) }
        if (state.value.folder.isWaiting) sendSoon()
    }

    /** Kept encrypted with a key of this phone, because nobody is there to type it. Older copies keep the password they were made with. */
    suspend fun setPassword(password: String) = withContext(Dispatchers.Default) {
        change { putString(PASSWORD, Base64.getEncoder().encodeToString(key.seal(password.toByteArray()))) }
        if (!store.contains(RHYTHM)) setRhythm(BackupRhythm.DAILY)
    }

    /** Lets the owner make sure that the password is still known, before it is needed. */
    suspend fun isPassword(typed: String): Boolean = withContext(Dispatchers.Default) { password()?.concatToString() == typed }

    /** With [typed] empty, the password this phone keeps is tried. */
    suspend fun open(copy: File, typed: String): BackupManager.Opening {
        val password = typed.ifEmpty { null }?.toCharArray() ?: password() ?: return BackupManager.Opening(null, RestoreResult.UNREADABLE)
        return manager.open(copy, password)
    }

    /** False when that place does not let an app write again later. */
    fun setTarget(uri: Uri): Boolean {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            context.contentResolver.takePersistableUriPermission(uri, flags)
        } catch (_: SecurityException) {
            return false
        }
        change { putString(TARGET, uri.toString()) }
        return true
    }

    fun removeTarget() = change { remove(TARGET) }

    private val work get() = WorkManager.getInstance(context)

    /** Android may wait for a good moment, so this is the earliest time, not an alarm. */
    fun arrange() {
        refresh()
        val next = state.value.nextAt
        if (next == null || !state.value.hasPassword) {
            work.cancelUniqueWork(COPIES + suffix)
            return
        }
        val hours = if (state.value.rhythm == BackupRhythm.HALF_DAY) 12L else 24L
        work.enqueueUniquePeriodicWork(
            COPIES + suffix, ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<AutoBackupWorker>(hours, TimeUnit.HOURS).setInputData(workDataOf(OWNER to suffix))
                .setNextScheduleTimeOverride(maxOf(next, clock.instant() + Duration.ofMinutes(1)).toEpochMilli()).build(),
        )
    }

    suspend fun runIfDue() {
        if (state.value.hasPassword && BackupPlan.isDue(state.value.nextAt, clock.instant())) run()
        else if (state.value.folder.isWaiting) sendSoon()
        arrange()
    }

    /** Makes a copy now. False when not even the one on the phone could be made. */
    suspend fun run(): Boolean = busy.withLock {
        withContext(Dispatchers.IO) {
            val password = password() ?: return@withContext false
            mutableState.value = state.value.copy(running = true)
            directory.mkdirs()
            val partial = File(directory, "partial")
            val summary = manager.export(partial, password)?.takeIf { isReadable(partial, password) }
            val before = copies()
            val failure = when {
                summary == null -> if (directory.usableSpace < SPARE) BackupFailure.PHONE_FULL else BackupFailure.OTHER
                // An empty app after a mistake or a reset must not push out the copies that are worth something.
                summary.records == 0 && before.any { recordsIn(it) > 0 } -> BackupFailure.NOTHING_HERE
                else -> null
            }
            if (failure != null || summary == null) {
                partial.delete()
                change { failed(failure ?: BackupFailure.OTHER) }
                return@withContext false
            }
            val copy = File(directory, summary.savedAt.toString().take(19).replace(":", "-") + "_${summary.records}" + ENDING)
            if (!partial.renameTo(copy)) {
                change { failed(BackupFailure.OTHER) }
                return@withContext false
            }
            val all = copies()
            val fullest = all.maxByOrNull(::recordsIn)
            all.drop(KEPT).filter { it != fullest }.forEach(File::delete)
            change {
                putLong(SAVED, summary.savedAt.toEpochMilli())
                putLong(SIZE, copy.length())
                putString(COUNTS, summary.counts.entries.joinToString(",") { "${it.key.name}=${it.value}" })
                if (copyToTarget(copy)) remove(FAILURE) else failed(BackupFailure.PLACE)
            }
            if (state.value.folder.name != null) sendSoon()
            true
        }
    }

    /** A copy that cannot be opened again is none. */
    private fun isReadable(file: File, password: CharArray): Boolean = try {
        file.inputStream().use { BackupCrypto.decrypt(it, password, Nowhere) }
        true
    } catch (_: IOException) {
        false
    }

    private object Nowhere : OutputStream() {
        override fun write(b: Int) = Unit
        override fun write(b: ByteArray, off: Int, len: Int) = Unit
    }

    private fun SharedPreferences.Editor.failed(failure: BackupFailure) {
        putString(FAILURE, failure.name)
        putLong(FAILED, clock.millis())
    }

    private fun copyToTarget(copy: File): Boolean {
        val target = store.getString(TARGET, null)?.toUri() ?: return true
        return try {
            val output = context.contentResolver.openOutputStream(target, "wt") ?: return false
            output.use { to -> copy.inputStream().use { it.copyTo(to) } }
            true
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false // The file was deleted or the permission withdrawn.
        }
    }

    // --- The folder outside the app

    /** False when that place does not let an app write again later. */
    suspend fun connect(tree: Uri): Boolean = access.connect(tree).also { refresh() }

    /** After the owner chose it. Copies that an older phone left there are looked for before anything is sent. */
    suspend fun connected(): List<CloudCopy> {
        val found = try {
            folderCopies()
        } catch (e: CopyException) {
            change { folderFailed(e.failure) }
            return emptyList()
        }
        val others = found.any { it.label.phone != phone && it.label.records > 0 }
        change {
            putBoolean(DECIDED, !others)
            if (others) folderFailed(BackupFailure.OLDER_FOUND) else remove(FOLDER_FAILURE)
        }
        if (!others) sendSoon()
        return found
    }

    /** The owner restored the older copies, or wants to begin with what is on this phone. The older ones stay either way. */
    fun decided() {
        change {
            putBoolean(DECIDED, true)
            remove(FOLDER_FAILURE)
        }
        sendSoon()
    }

    suspend fun disconnect() {
        work.cancelUniqueWork(UPLOADS + suffix)
        access.disconnect()
        change { listOf(FOLDER_FAILURE, SENT_AT, SENT_SIZE, SENT, AREA_SENT, DECIDED).forEach(::remove) }
    }

    /** The latest first. */
    suspend fun folderCopies(kind: CopyKind = CopyKind.RECORDS): List<CloudCopy> {
        return outside.list().filter { it.label.kind == kind }.sortedByDescending { it.label.savedAt }
    }

    /** Loads a copy into the app's temporary files; the caller deletes it. */
    suspend fun fetch(copy: CloudCopy): File {
        val target = File(context.cacheDir, "copy-${UUID.randomUUID()}")
        outside.download(copy, target)
        return target
    }

    fun sendSoon() {
        if (access.name == null) return
        val network = if (state.value.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        work.enqueueUniqueWork(
            UPLOADS + suffix, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<UploadWorker>().setInputData(workDataOf(OWNER to suffix))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES).build(),
        )
        refresh()
    }

    /** False when it should be tried again later. */
    suspend fun send(): Boolean = sending.withLock {
        if (access.name == null) return@withLock true
        mutableState.value = read(isSending = true)
        try {
            val copy = copies().firstOrNull()
            if (copy != null && copy.name != store.getString(SENT, null)) {
                sendOne(copy, CopyNames.of(timeOf(copy) ?: clock.instant(), recordsIn(copy), CopyKind.RECORDS, phone))
                change {
                    putString(SENT, copy.name)
                    putLong(SENT_AT, clock.millis())
                    putLong(SENT_SIZE, copy.length())
                }
            }
            val area = areaFile.takeIf { store.getBoolean(AREA, false) && it.exists() }
            val areaAt = store.getLong(AREA_AT, 0)
            if (area != null && areaAt != store.getLong(AREA_SENT, 0)) {
                val at = Instant.ofEpochMilli(areaAt)
                sendOne(area, CopyNames.of(at, 1, CopyKind.AREA, phone))
                change { putLong(AREA_SENT, areaAt) }
            }
            change { remove(FOLDER_FAILURE) }
            true
        } catch (e: IOException) {
            val failure = (e as? CopyException)?.failure ?: BackupFailure.OFFLINE
            change { folderFailed(failure) }
            !failure.passes
        } finally {
            refresh()
        }
    }

    private suspend fun sendOne(file: File, label: CopyLabel) = keeper.keep(file, label, store.getBoolean(DECIDED, false))

    private fun SharedPreferences.Editor.folderFailed(failure: BackupFailure) {
        putString(FOLDER_FAILURE, failure.name)
        putLong(FOLDER_FAILED, clock.millis())
    }

    // --- The private area. Only bytes that are sealed already ever come here.

    private val areaFile = File(directory, "area.sealed")

    fun setArea(on: Boolean) {
        change { putBoolean(AREA, on) }
        if (!on) {
            areaFile.delete()
            change { listOf(AREA_AT, AREA_WAITS, AREA_SENT).forEach(::remove) }
        }
    }

    /** Something changed in there, and the sealed copy does not have it yet. */
    fun areaChanged() {
        if (store.getBoolean(AREA, false)) change { putBoolean(AREA_WAITS, true) }
    }

    suspend fun saveArea(sealed: ByteArray) = withContext(Dispatchers.IO) {
        directory.mkdirs()
        val partial = File(directory, "area.partial")
        partial.writeBytes(sealed)
        if (!partial.renameTo(areaFile)) return@withContext
        change {
            putLong(AREA_AT, clock.millis())
            putBoolean(AREA_WAITS, false)
        }
    }

    // --- Going back

    /** What the phone holds now, sealed with a secret of this phone, before something touches it. */
    suspend fun remember(kept: Kept): Boolean = withContext(Dispatchers.IO) {
        directory.mkdirs()
        val secret = Base64.getEncoder().encodeToString(ByteArray(24).also(SecureRandom()::nextBytes))
        val partial = File(directory, "undo.partial")
        if (manager.export(partial, secret.toCharArray()) == null || !isReadable(partial, secret.toCharArray()) || !partial.renameTo(fileOf(kept))) {
            partial.delete()
            return@withContext false
        }
        change { putString(kept.secret, Base64.getEncoder().encodeToString(key.seal(secret.toByteArray()))) }
        true
    }

    suspend fun goBack(kept: Kept): Boolean = withContext(Dispatchers.IO) {
        val secret = store.getString(kept.secret, null)?.let { key.open(Base64.getDecoder().decode(it)) }?.decodeToString() ?: return@withContext false
        val opened = manager.open(fileOf(kept), secret.toCharArray()).backup ?: return@withContext false
        try {
            manager.restore(opened, RestoreMode.REPLACE).also { if (it) forget(kept) }
        } finally {
            opened.close()
        }
    }

    fun forget(kept: Kept) {
        fileOf(kept).delete()
        change { remove(kept.secret) }
    }

    // --- What is stored

    private fun password(): CharArray? =
        store.getString(PASSWORD, null)?.let { key.open(Base64.getDecoder().decode(it)) }?.decodeToString()?.toCharArray()

    private fun change(edit: SharedPreferences.Editor.() -> Unit) {
        store.edit(edit)
        refresh()
    }

    private fun refresh() {
        mutableState.value = read(isSending = sending.isLocked)
    }

    private fun instant(name: String) = store.getLong(name, 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli)
    private fun failure(name: String) = store.getString(name, null)?.let { stored -> BackupFailure.entries.firstOrNull { it.name == stored } ?: BackupFailure.OTHER }

    private fun read(isSending: Boolean = false): AutoBackupState {
        val rhythm = BackupRhythm.entries.firstOrNull { it.name == store.getString(RHYTHM, null) } ?: BackupRhythm.OFF
        val now = clock.instant()
        val saved = instant(SAVED)
        val since = store.getString(SINCE, null)?.let(LocalDate::parse) ?: (saved ?: now).atZone(zone()).toLocalDate()
        val latest = copies().firstOrNull()?.name
        val areaAt = instant(AREA_AT)
        val area = store.getBoolean(AREA, false)
        val waiting = (latest != null && latest != store.getString(SENT, null)) || (area && areaAt != null && areaAt != instant(AREA_SENT))
        return AutoBackupState(
            rhythm, store.getBoolean(WIFI, true), store.getString(TARGET, null), store.contains(PASSWORD), saved, store.getLong(SIZE, 0),
            store.getString(COUNTS, null).orEmpty().split(",").mapNotNull { pair ->
                val part = BackupPart.entries.firstOrNull { it.name == pair.substringBefore("=") } ?: return@mapNotNull null
                part to (pair.substringAfter("=").toIntOrNull() ?: 0)
            }.toMap(),
            BackupPlan.next(rhythm, saved, since, now, zone()), failure(FAILURE), instant(FAILED), running = false,
            FolderState(
                access.name, instant(SENT_AT), store.getLong(SENT_SIZE, 0), access.name != null && waiting,
                failure(FOLDER_FAILURE), instant(FOLDER_FAILED), isSending,
            ),
            kept = Kept.entries.filter { store.contains(it.secret) && fileOf(it).exists() }.toSet(), area = area, areaWaits = store.getBoolean(AREA_WAITS, false), areaAt = areaAt,
        )
    }

    companion object {
        const val ENDING = CopyNames.ENDING
        internal const val OWNER = "owner"
        private const val COPIES = "auto-backup"
        private const val UPLOADS = "auto-upload"
        private const val KEPT = 5
        private const val SPARE = 80L * 1024 * 1024
        private const val PHONE = "phone"
        private const val RHYTHM = "rhythm"
        private const val SINCE = "since"
        private const val WIFI = "wifi"
        private const val TARGET = "target"
        private const val SAVED = "saved_at"
        private const val SIZE = "size"
        private const val COUNTS = "counts"
        private const val FAILURE = "failure"
        private const val FAILED = "failed_at"
        private const val PASSWORD = "password"
        private const val DECIDED = "decided"
        private const val SENT = "sent"
        private const val SENT_AT = "sent_at"
        private const val SENT_SIZE = "sent_size"
        private const val FOLDER_FAILURE = "folder_failure"
        private const val FOLDER_FAILED = "folder_failed_at"
        private const val AREA = "area"
        private const val AREA_AT = "area_at"
        private const val AREA_WAITS = "area_waits"
        private const val AREA_SENT = "area_sent"

        private fun SharedPreferences.edit(block: SharedPreferences.Editor.() -> Unit) = edit().apply(block).apply()

        /** Whatever does not say it counts as filled. */
        fun recordsIn(copy: File): Int = copy.name.removeSuffix(ENDING).substringAfter('_', "1").toIntOrNull() ?: 1

        fun timeOf(copy: File): Instant? = try {
            Instant.parse(copy.name.take(10) + "T" + copy.name.substring(11, 19).replace("-", ":") + "Z")
        } catch (_: RuntimeException) {
            null
        }
    }
}

/** Work of an account that is not the one shown now is left alone; its plan is renewed when it is opened. */
private val CoroutineWorker.isForThisAccount: Boolean
    get() = inputData.getString(AutoBackup.OWNER) == applicationContext.container.active.suffix

class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (isForThisAccount) applicationContext.container.autoBackup.runIfDue()
        return Result.success()
    }
}

class UploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = when {
        !isForThisAccount || applicationContext.container.autoBackup.send() -> Result.success()
        // After an hour or two of trying, the next planned copy takes it along.
        runAttemptCount >= 5 -> Result.failure()
        else -> Result.retry()
    }
}