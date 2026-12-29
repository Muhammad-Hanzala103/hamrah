// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

@file:UseSerializers(InstantSerializer::class)

package app.hamrah.prayer.backup

import app.hamrah.prayer.core.time.Mosque
import app.hamrah.prayer.data.Fast
import app.hamrah.prayer.data.Gift
import app.hamrah.prayer.data.GiftFile
import app.hamrah.prayer.data.HealthDay
import app.hamrah.prayer.data.HifzPart
import app.hamrah.prayer.data.InstantSerializer
import app.hamrah.prayer.data.Nafl
import app.hamrah.prayer.data.PrayerEntry
import app.hamrah.prayer.data.Profile
import app.hamrah.prayer.data.QazaDebt
import app.hamrah.prayer.data.Recitation
import app.hamrah.prayer.data.SymptomEntry
import app.hamrah.prayer.data.Trip
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.json.Json

/**
 * What one person's backup holds. Not in it: keys, sessions, anything others shared, the
 * permissions given to others, and the private area, which has copies of its own.
 */
@Serializable
data class BackupData(
    val version: Int = CURRENT_VERSION,
    /** Whose phone it came from. Restoring is limited to that person. */
    val ownerId: String,
    val prayers: List<PrayerEntry>,
    val trips: List<Trip>,
    val gifts: List<Gift>,
    val giftFiles: List<GiftFile>,
    val health: List<HealthDay>,
    val lastRead: String?,
    val bookmarks: List<String>,
    val hadithMarks: List<String> = emptyList(),
    val recitations: List<Recitation> = emptyList(),
    val fasts: List<Fast> = emptyList(),
    val nafl: List<Nafl> = emptyList(),
    val symptoms: List<SymptomEntry> = emptyList(),
    val debts: List<QazaDebt> = emptyList(),
    val hifz: List<HifzPart> = emptyList(),
    val mosque: Mosque = Mosque(),
    /** The picture is a file beside this one. */
    val profile: Profile = Profile(),
    /** The other choices, as the settings file keeps them. */
    val settings: Map<String, String> = emptyMap(),
    val savedAt: Instant? = null,
) {
    val fileIds: List<String>
        get() = giftFiles.filter { !it.deleted }.map { it.id } + recitations.filter { !it.deleted }.map { it.id }

    companion object {
        /** Rises with every new kind of record, because an older app must not pass over it silently. */
        const val CURRENT_VERSION = 1
    }
}

/** What a backup says about itself once it is open. */
class OpenedBackup(val data: BackupData, private val folder: File) {
    fun file(id: String): File? = File(folder, id).takeIf(File::exists)
    val photo: File? get() = File(folder, BackupArchive.PHOTO).takeIf(File::exists)

    /** The readable copy must not stay on the phone. */
    fun close() {
        folder.deleteRecursively()
    }
}

/** The file itself: a zip inside [BackupCrypto]. */
object BackupArchive {
    const val PHOTO = "photo"
    private const val DATA_ENTRY = "data.json"
    private const val FILE_PREFIX = "files/"
    private val ID = Regex("[0-9a-fA-F-]{36}")
    private val json = Json { ignoreUnknownKeys = true }

    fun write(output: OutputStream, password: CharArray, data: BackupData, photo: File?, file: (String) -> File) {
        ZipOutputStream(BackupCrypto.encrypt(output, password)).use { zip ->
            fun put(name: String, content: File) {
                zip.putNextEntry(ZipEntry(name))
                content.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
            zip.putNextEntry(ZipEntry(DATA_ENTRY))
            zip.write(json.encodeToString(BackupData.serializer(), data).toByteArray())
            zip.closeEntry()
            if (photo != null && photo.exists()) put(PHOTO, photo)
            for (id in data.fileIds) file(id).takeIf(File::exists)?.let { put(FILE_PREFIX + id, it) }
        }
    }

    /**
     * Unpacks into [work], which the caller empties afterwards. The whole file is decrypted and
     * checked before anything of it is looked at. Null when it is no backup of this app.
     */
    fun read(input: InputStream, password: CharArray, work: File): OpenedBackup? {
        work.mkdirs()
        val archive = File(work, "backup.zip")
        archive.outputStream().use { BackupCrypto.decrypt(input, password, it) }
        var data: BackupData? = null
        ZipInputStream(archive.inputStream().buffered()).use { zip ->
            for (entry in generateSequence { zip.nextEntry }) {
                // Only plain ids are accepted as names, so that none can point outside of [work].
                val id = entry.name.removePrefix(FILE_PREFIX)
                when {
                    entry.name == DATA_ENTRY -> data = try {
                        json.decodeFromString(BackupData.serializer(), zip.readBytes().decodeToString())
                    } catch (_: SerializationException) {
                        null
                    }
                    entry.name == PHOTO -> File(work, PHOTO).outputStream().use { zip.copyTo(it) }
                    entry.name.startsWith(FILE_PREFIX) && ID.matches(id) -> File(work, id).outputStream().use { zip.copyTo(it) }
                }
            }
        }
        archive.delete()
        return data?.takeIf { it.fileIds.all(ID::matches) }?.let { OpenedBackup(it, work) }
    }
}