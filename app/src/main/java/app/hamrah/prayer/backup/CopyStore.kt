// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.backup

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant

/** The records, or the sealed private area. The names are part of files already stored: never change them. */
enum class CopyKind(val mark: String) { RECORDS("records"), AREA("area") }

/** What is written on the outside of a copy, readable without the password. */
data class CopyLabel(val name: String, val kind: CopyKind, val phone: String, val records: Int, val savedAt: Instant)

/** A copy in the chosen folder. */
data class CloudCopy(val id: String, val label: CopyLabel, val size: Long, val md5: String?)

/** A problem with a name, so that the owner can be told what to do. */
class CopyException(val failure: BackupFailure, message: String = failure.name) : IOException(message)

/** The place the owner chose. Throws [CopyException] for problems with a name. */
interface CopyStore {
    suspend fun list(): List<CloudCopy>
    suspend fun upload(file: File, label: CopyLabel): CloudCopy
    suspend fun download(copy: CloudCopy, target: File)
    suspend fun delete(id: String)
}

/** The rules for copies outside the app, whatever the place is. */
class CopyKeeper(private val store: CopyStore, private val phone: String) {
    /**
     * Adds a copy and only then removes old ones. [decided] says that the owner knows about copies
     * of another installation. Until then nothing is uploaded, and a phone without records never
     * puts its emptiness on top of real copies.
     */
    suspend fun keep(file: File, label: CopyLabel, decided: Boolean): CloudCopy {
        val there = store.list().filter { it.label.kind == label.kind }
        if (!decided && there.any { it.label.phone != phone && it.label.records > 0 }) throw CopyException(BackupFailure.OLDER_FOUND)
        if (label.records == 0 && there.any { it.label.records > 0 }) throw CopyException(BackupFailure.NOTHING_HERE)
        val new = store.upload(file, label)
        if (new.size != file.length() || new.md5 != md5(file)) {
            try {
                store.delete(new.id)
            } catch (_: IOException) {
                // It stays, but it is never counted as a good one: the next check finds the same difference.
            }
            throw CopyException(BackupFailure.DAMAGED)
        }
        for (old in expendable(there + new)) {
            try {
                store.delete(old.id)
            } catch (_: IOException) {
                break // One too many is no harm; the next copy tidies up.
            }
        }
        return new
    }

    /**
     * Of this installation the newest three stay, and always the one with the most records: if
     * records vanish without anybody noticing, the last full copy does not vanish after them.
     * Copies of other installations are never touched.
     */
    fun expendable(copies: List<CloudCopy>): List<CloudCopy> {
        val own = copies.filter { it.label.phone == phone }.sortedByDescending { it.label.savedAt }
        val fullest = own.maxByOrNull { it.label.records }
        return own.drop(KEPT).filter { it.id != fullest?.id }
    }

    companion object {
        const val KEPT = 3

        fun md5(file: File): String {
            val digest = MessageDigest.getInstance("MD5")
            file.inputStream().use { input ->
                val buffer = ByteArray(1 shl 16)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}