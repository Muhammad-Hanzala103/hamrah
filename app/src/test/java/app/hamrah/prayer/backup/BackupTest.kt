// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.backup

import app.hamrah.prayer.core.time.Jamaat
import app.hamrah.prayer.core.time.Mosque
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.data.Fast
import app.hamrah.prayer.data.FastKind
import app.hamrah.prayer.data.HifzPart
import app.hamrah.prayer.data.QazaDebt
import app.hamrah.prayer.data.PrayerEntry
import app.hamrah.prayer.data.PrayerStatus
import app.hamrah.prayer.data.Profile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupTest {
    private val password = "correct horse".toCharArray()

    private fun encrypt(plain: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        BackupCrypto.encrypt(output, password).use { it.write(plain) }
        return output.toByteArray()
    }

    private fun decrypt(file: ByteArray, with: CharArray = password): ByteArray {
        val output = ByteArrayOutputStream()
        BackupCrypto.decrypt(ByteArrayInputStream(file), with, output)
        return output.toByteArray()
    }

    @Test
    fun `any size survives a round trip`() {
        val chunk = BackupCrypto.CHUNK_BYTES
        for (size in listOf(0, 1, chunk - 1, chunk, chunk + 1, chunk * 2 + 500)) {
            val plain = Random(size).nextBytes(size)
            assertArrayEquals("size $size", plain, decrypt(encrypt(plain)))
        }
    }

    @Test
    fun `wrong password, damage and truncation are detected`() {
        val file = encrypt(Random(1).nextBytes(BackupCrypto.CHUNK_BYTES + 100))
        assertThrows(UnreadableBackupException::class.java) { decrypt(file, "wrong password".toCharArray()) }
        val damaged = file.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
        assertThrows(UnreadableBackupException::class.java) { decrypt(damaged) }
        assertThrows(UnreadableBackupException::class.java) { decrypt(file.copyOf(file.size - 50)) }
        // Cut exactly after the first chunk, where only the "last" marker can reveal it.
        val firstChunkEnd = 8 + 16 + 1 + 4 + BackupCrypto.CHUNK_BYTES + 16
        assertThrows(UnreadableBackupException::class.java) { decrypt(file.copyOf(firstChunkEnd)) }
        assertThrows(UnreadableBackupException::class.java) { decrypt("something else entirely".toByteArray()) }
    }

    @Test
    fun `backup file does not contain readable text`() {
        val file = encrypt("period note".repeat(50).toByteArray())
        assertFalse(String(file, Charsets.ISO_8859_1).contains("period"))
    }

    @Test
    fun `records survive json unchanged`() {
        val date = LocalDate.of(2026, 12, 24)
        val at = Instant.ofEpochMilli(1_798_000_000_123)
        val data = BackupData(
            ownerId = "me",
            prayers = listOf(
                PrayerEntry("a", "me", date, Prayer.FAJR, PrayerStatus.ADA, at, at),
                PrayerEntry("b", "me", date, Prayer.ASR, PrayerStatus.QAZA_DUE, null, at, deleted = true),
            ),
            trips = emptyList(), gifts = emptyList(), giftFiles = emptyList(), health = emptyList(),
            lastRead = "2:255", bookmarks = listOf("55:1"),
            fasts = listOf(
                Fast("d", "me", date, FastKind.QAZA, updatedAt = at),
                Fast("e", "me", null, FastKind.MISSED, 12, at),
            ),
            debts = listOf(QazaDebt("me_FAJR", "me", Prayer.FAJR, 1_000, 12, date, 2, at)),
            hifz = listOf(HifzPart("me_1_1_7", "me", 1, 1, 7, date, date.plusDays(3), 2, date, 4, at)),
            profile = Profile("Amina", LocalDate.of(2005, 4, 12), 160, "about"),
            mosque = Mosque("Jamia", mapOf(Jamaat.FAJR to LocalTime.of(5, 45)), 5, 15),
        )
        assertEquals(data, Json.decodeFromString<BackupData>(Json.encodeToString(BackupData.serializer(), data)))
    }

    @Test
    fun `restore keeps whichever change is later`() {
        data class Row(val id: String, val at: Long, val text: String)
        val existing = listOf(Row("same", 5, "phone"), Row("newerHere", 9, "phone"), Row("older", 1, "phone"))
        val incoming = listOf(
            Row("same", 5, "backup"), Row("newerHere", 3, "backup"),
            Row("older", 4, "backup"), Row("missing", 1, "backup"),
        )
        val result = newerRows(incoming, existing, { it.id }, { Instant.ofEpochMilli(it.at) })
        assertEquals(listOf("older", "missing"), result.map { it.id })
    }
}
