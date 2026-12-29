// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.cycle

import app.hamrah.prayer.backup.BackupCrypto
import app.hamrah.prayer.backup.UnreadableBackupException
import app.hamrah.prayer.data.InstantSerializer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Only for the owner and separate from the general backup. Opens with its recovery code and with nothing else. */
@Serializable
data class CycleBackup(
    val version: Int = CURRENT_VERSION,
    @Serializable(InstantSerializer::class) val savedAt: Instant,
    val items: List<PrivateItem>,
) {
    fun data(): CycleData = CycleData.of(items)

    companion object {
        const val CURRENT_VERSION = 1
        private val json = Json { ignoreUnknownKeys = true }

        /** Without letters and digits that look alike. 24 of them are far beyond guessing. */
        private const val SIGNS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

        fun newCode(): String {
            val random = SecureRandom()
            return List(24) { SIGNS[random.nextInt(SIGNS.length)] }.chunked(4).joinToString("-") { it.joinToString("") }
        }

        /** Accepts the code however it was typed. */
        private fun plain(code: String) = code.uppercase().filter { it in SIGNS }.toCharArray()

        fun seal(backup: CycleBackup, code: String): ByteArray = ByteArrayOutputStream().also { output ->
            BackupCrypto.encrypt(output, plain(code)).use { it.write(json.encodeToString(serializer(), backup).toByteArray()) }
        }.toByteArray()

        /** Null for a wrong code, a damaged file or something else entirely. */
        fun open(sealed: ByteArray, code: String): CycleBackup? = try {
            val output = ByteArrayOutputStream()
            BackupCrypto.decrypt(ByteArrayInputStream(sealed), plain(code), output)
            json.decodeFromString(serializer(), output.toString(Charsets.UTF_8.name()))
        } catch (_: UnreadableBackupException) {
            null
        } catch (_: SerializationException) {
            null
        }
    }
}