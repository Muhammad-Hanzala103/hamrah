// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import app.hamrah.prayer.core.time.Prayer
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Trips, gifts, health, fasts and recitations. Every write stamps the change so that sync can order it. */
class ModuleRepository(
    private val context: Context,
    private val dao: ModuleDao,
    private val clock: Clock,
    private val onChanged: suspend () -> Unit,
) {
    private val healthLock = Mutex()
    private val debtLock = Mutex()

    val gifts: Flow<List<Gift>> = dao.observeGifts()
    val giftFiles: Flow<List<GiftFile>> = dao.observeGiftFiles()
    val recitations: Flow<List<Recitation>> = dao.observeRecitations()
    fun trips(ownerId: String): Flow<List<Trip>> = dao.observeTrips(ownerId)
    fun health(ownerId: String): Flow<List<HealthDay>> = dao.observeHealth(ownerId)

    fun fasts(ownerId: String): Flow<List<Fast>> = dao.observeFasts(ownerId)

    // Prayers owed from before the app

    fun debts(ownerId: String): Flow<List<QazaDebt>> = dao.observeDebts(ownerId)

    /** How many of each are owed in all. What was made up already stays counted. */
    suspend fun setDebts(ownerId: String, owed: Map<Prayer, Int>) = debtLock.withLock {
        val now = clock.instant()
        val here = dao.observeDebts(ownerId).first().associateBy { it.prayer }
        for ((prayer, count) in owed) {
            val row = here[prayer] ?: if (count > 0) QazaDebt(QazaDebt.idOf(ownerId, prayer), ownerId, prayer, 0, updatedAt = now) else continue
            dao.upsert(row.copy(owed = count.coerceAtLeast(0), updatedAt = now, pendingSync = true))
        }
        onChanged()
    }

    suspend fun madeUp(ownerId: String, prayer: Prayer, count: Int, day: LocalDate) = debtLock.withLock {
        val row = dao.observeDebts(ownerId).first().firstOrNull { it.prayer == prayer } ?: return@withLock
        dao.upsert(row.plus(count, day).copy(updatedAt = clock.instant(), pendingSync = true))
        onChanged()
    }

    // Learning by heart

    fun hifz(ownerId: String): Flow<List<HifzPart>> = dao.observeHifz(ownerId)

    /** New parts are recited for the first time today. A part that is there already stays as it is. */
    suspend fun addHifz(ownerId: String, surah: Int, pieces: List<IntRange>, today: LocalDate) {
        val here = dao.observeHifz(ownerId).first().mapTo(mutableSetOf()) { it.id }
        for (piece in pieces) {
            val id = "${ownerId}_${surah}_${piece.first}_${piece.last}"
            if (id in here) continue
            dao.upsert(HifzPart(id, ownerId, surah, piece.first, piece.last, addedOn = today, dueOn = today, updatedAt = clock.instant()))
        }
        onChanged()
    }

    suspend fun reviewed(part: HifzPart, grade: HifzGrade, today: LocalDate) = save(Hifz.reviewed(part, grade, today))
    suspend fun remove(part: HifzPart) = save(part.copy(deleted = true))

    private suspend fun save(part: HifzPart) {
        dao.upsert(part.copy(updatedAt = clock.instant(), pendingSync = true))
        onChanged()
    }

    suspend fun save(trip: Trip) {
        dao.upsert(trip.copy(updatedAt = clock.instant(), pendingSync = true))
        onChanged()
    }

    suspend fun save(gift: Gift) {
        val key = gift.fileKey.ifEmpty { newFileKey() }
        dao.upsert(gift.copy(fileKey = key, updatedAt = clock.instant(), pendingSync = true))
        onChanged()
    }

    suspend fun updateHealth(ownerId: String, date: LocalDate, change: (HealthDay) -> HealthDay) =
        healthLock.withLock {
            val current = dao.observeHealth(ownerId).first().firstOrNull { it.date == date }
                ?: HealthDay(id = "${ownerId}_$date", ownerId = ownerId, date = date, updatedAt = clock.instant())
            dao.upsert(change(current).copy(updatedAt = clock.instant(), pendingSync = true))
            onChanged()
        }

    fun nafl(ownerId: String): Flow<List<Nafl>> = dao.observeNafl(ownerId)

    fun symptoms(ownerId: String): Flow<List<SymptomEntry>> = dao.observeSymptoms(ownerId)

    suspend fun save(symptom: SymptomEntry) {
        dao.upsert(symptom.copy(updatedAt = clock.instant(), pendingSync = true))
        onChanged()
    }

    suspend fun save(nafl: Nafl) {
        dao.upsert(nafl.copy(updatedAt = clock.instant(), pendingSync = true))
        onChanged()
    }

    /** Replaces whatever was recorded for that day. */
    suspend fun recordFast(ownerId: String, date: LocalDate, kind: FastKind) =
        save(Fast(id = "${ownerId}_$date", ownerId = ownerId, date = date, kind = kind, updatedAt = clock.instant()))

    /** Fasts owed from before the app, whose dates nobody remembers. */
    suspend fun setEarlierFasts(ownerId: String, count: Int) = save(
        Fast("${ownerId}_earlier", ownerId, null, FastKind.MISSED, count, clock.instant(), deleted = count == 0),
    )

    suspend fun remove(fast: Fast) = save(fast.copy(deleted = true))

    private suspend fun save(fast: Fast) {
        dao.upsert(fast.copy(updatedAt = clock.instant(), pendingSync = true))
        onChanged()
    }

    suspend fun save(recitation: Recitation) {
        dao.upsert(recitation.copy(updatedAt = clock.instant(), pendingSync = true))
        onChanged()
    }

    /** Moves [audio] into the library, which needs no extra space. False leaves it where it was. */
    suspend fun addRecitation(
        audio: File,
        ownerId: String,
        surah: Int?,
        title: String,
        durationMillis: Long,
        shared: Boolean,
    ): Boolean {
        val id = newId()
        val moved = withContext(Dispatchers.IO) {
            val target = fileOf(id)
            target.parentFile?.mkdirs()
            audio.renameTo(target)
        }
        if (!moved) return false
        val now = clock.instant()
        dao.upsert(Recitation(id, ownerId, surah, title, durationMillis, now, shared, newFileKey(), now))
        onChanged()
        return true
    }

    suspend fun remove(recitation: Recitation) {
        dao.upsert(recitation.copy(deleted = true, updatedAt = clock.instant(), pendingSync = true))
        withContext(Dispatchers.IO) { fileOf(recitation.id).delete() }
        onChanged()
    }

    /** Where the bytes of a gift file or recitation live on this phone. */
    fun fileOf(id: String): File = File(File(context.filesDir, "media"), id)

    suspend fun attach(giftId: String, source: Uri): Boolean = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val name = resolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "file"
        val id = newId()
        val target = fileOf(id)
        target.parentFile?.mkdirs()
        try {
            val input = resolver.openInputStream(source) ?: return@withContext false
            input.use { from -> target.outputStream().use(from::copyTo) }
            if (target.length() > MAX_FILE_BYTES) {
                target.delete()
                return@withContext false
            }
        } catch (_: IOException) {
            target.delete()
            return@withContext false
        }
        add(GiftFile(id, giftId, name, resolver.getType(source) ?: "application/octet-stream", target.length(), clock.instant()))
        true
    }

    /** The same gift once more, as a draft with files of its own. */
    suspend fun again(gift: Gift, files: List<GiftFile>, unlockAt: Instant): Gift = withContext(Dispatchers.IO) {
        val copy = Gift(
            newId(), gift.fromId, gift.toId, "", gift.message, gift.link, unlockAt, clock.instant(),
            occasion = gift.occasion, wrap = gift.wrap, effect = gift.effect,
        )
        save(copy)
        for (file in files) {
            val source = fileOf(file.id)
            val id = newId()
            try {
                source.copyTo(fileOf(id))
            } catch (_: IOException) {
                fileOf(id).delete()
                continue
            }
            add(GiftFile(id, copy.id, file.name, file.mimeType, file.sizeBytes, clock.instant()))
        }
        copy
    }

    /** Takes over a finished recording. */
    suspend fun attachVoice(giftId: String, recording: File, name: String): Boolean = withContext(Dispatchers.IO) {
        val id = newId()
        val target = fileOf(id)
        target.parentFile?.mkdirs()
        if (!recording.renameTo(target)) return@withContext false
        add(GiftFile(id, giftId, name, "audio/mp4", target.length(), clock.instant()))
        true
    }

    private suspend fun add(file: GiftFile) {
        dao.upsert(file)
        onChanged()
    }

    suspend fun remove(file: GiftFile) {
        dao.upsert(file.copy(deleted = true, updatedAt = clock.instant(), pendingSync = true))
        withContext(Dispatchers.IO) { fileOf(file.id).delete() }
        onChanged()
    }

    companion object {
        /** Supabase accepts 50 MB on the free plan; encryption adds a little. */
        const val MAX_FILE_BYTES = 49L * 1024 * 1024

        fun newId(): String = UUID.randomUUID().toString()

        private fun newFileKey(): String =
            Base64.getEncoder().encodeToString(ByteArray(32).also(SecureRandom()::nextBytes))
    }
}
