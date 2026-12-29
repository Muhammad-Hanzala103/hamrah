// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.backup

import app.hamrah.prayer.MemoryDao
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.data.Ailment
import app.hamrah.prayer.data.Fast
import app.hamrah.prayer.data.FastKind
import app.hamrah.prayer.data.Gift
import app.hamrah.prayer.data.GiftFile
import app.hamrah.prayer.data.HealthDay
import app.hamrah.prayer.data.Nafl
import app.hamrah.prayer.data.NaflKind
import app.hamrah.prayer.data.PrayerEntry
import app.hamrah.prayer.data.PrayerStatus
import app.hamrah.prayer.data.Recitation
import app.hamrah.prayer.data.SymptomEntry
import app.hamrah.prayer.data.Trip
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** An old phone, a file and a new phone. All people and records are invented. */
class RestorerTest {
    private val me = "me"
    private val partner = "somebody"
    private val start = Instant.parse("2026-11-01T00:00:00Z")
    private val day = LocalDate.of(2026, 11, 1)
    private val folder: File = Files.createTempDirectory("hamrah-test").toFile()
    private val fileId = "00000000-0000-0000-0000-00000000000f"
    private val soundId = "00000000-0000-0000-0000-00000000000a"
    private val password = "only for this test".toCharArray()

    @After fun clean() { folder.deleteRecursively() }

    private fun prayer(index: Int, status: PrayerStatus = PrayerStatus.ADA, at: Instant = start.plusSeconds(index.toLong())): PrayerEntry {
        val date = day.plusDays(index / 5L)
        val prayer = Prayer.farz[index % 5]
        return PrayerEntry(PrayerEntry.idOf(me, date, prayer), me, date, prayer, status, at, at, pendingSync = false)
    }

    private suspend fun oldPhone() = MemoryDao().apply {
        putPrayers(List(200) { prayer(it, if (it % 7 == 0) PrayerStatus.QAZA_DONE else PrayerStatus.ADA) } + prayer(1).let { it.copy(id = "gone", deleted = true) })
        putHealth(List(30) { HealthDay("h$it", me, day.plusDays(it.toLong()), waterGlasses = it % 9, weightGrams = 70_000 + it, updatedAt = start) })
        putFasts(listOf(Fast("f1", me, day, FastKind.NAFL, updatedAt = start), Fast("f2", me, null, FastKind.MISSED, 12, start)))
        putNafl(listOf(Nafl("n1", me, day, NaflKind.entries.first(), 4, start, start)))
        putSymptoms(listOf(SymptomEntry("s1", me, day, start, Ailment.HEADACHE, 2, updatedAt = start)))
        putTrips(listOf(Trip("t1", me, "A", "B", 120, false, 3, start, null, null, null, start, shared = true)))
        putGifts(listOf(Gift("g1", me, partner, "t", "m", "", start, start), Gift("g2", partner, me, "for me", "m", "", start, start, received = true)))
        putGiftFiles(listOf(GiftFile(fileId, "g1", "a.jpg", "image/jpeg", 3, start)))
        putRecitations(listOf(Recitation(soundId, me, 36, "", 1000, start, shared = true, fileKey = "k", updatedAt = start, fileSent = true)))
    }

    private suspend fun backupOf(dao: MemoryDao, owner: String = me) = BackupData(
        ownerId = owner, prayers = dao.prayers(), trips = dao.trips(), gifts = dao.gifts(), giftFiles = dao.giftFiles(), health = dao.health(),
        lastRead = "2:255", bookmarks = listOf("55:1"), recitations = dao.recitations(), fasts = dao.fasts(), nafl = dao.nafl(), symptoms = dao.symptoms(),
        settings = mapOf("theme" to "sDARK"), savedAt = start,
    )

    private fun fileOf(id: String) = File(folder, "media-$id")

    private fun seal(data: BackupData, photo: File? = null): ByteArray =
        ByteArrayOutputStream().also { BackupArchive.write(it, password, data, photo, ::fileOf) }.toByteArray()

    private fun open(sealed: ByteArray, with: CharArray = password) = BackupArchive.read(ByteArrayInputStream(sealed), with, File(folder, "work"))

    /** Everything that counts, without the marks for the cloud. */
    private suspend fun contents(dao: MemoryDao): List<Any> = listOf(
        dao.prayers().map { it.copy(pendingSync = false) }.sortedBy { it.id }, dao.health().map { it.copy(pendingSync = false) }.sortedBy { it.id },
        dao.fasts().map { it.copy(pendingSync = false) }, dao.nafl().map { it.copy(pendingSync = false) }, dao.symptoms().map { it.copy(pendingSync = false) },
        dao.trips().map { it.copy(pendingSync = false, shared = false) }, dao.gifts().map { it.copy(pendingSync = false) }.sortedBy { it.id },
        dao.giftFiles().map { it.copy(pendingSync = false) }, dao.recitations().map { it.copy(pendingSync = false, shared = false, fileSent = false) },
    )

    @Test
    fun `a new phone with the right password gets the same ids, dates and totals`() = runTest {
        fileOf(fileId).writeText("abc")
        fileOf(soundId).writeText("sound")
        val photo = File(folder, "me.jpg").apply { writeText("face") }
        val old = oldPhone()
        val opened = open(seal(backupOf(old), photo))!!
        assertEquals("abc", opened.file(fileId)!!.readText())
        assertEquals("sound", opened.file(soundId)!!.readText())
        assertEquals("face", opened.photo!!.readText())
        assertEquals("sDARK", opened.data.settings["theme"])

        val new = MemoryDao()
        val preview = Restorer(new, me).preview(opened.data, RestoreMode.MERGE).associateBy { it.part }
        assertEquals(PartPreview(BackupPart.PRAYERS, inBackup = 200, here = 0, new = 200, changed = 0, onlyHere = 0), preview[BackupPart.PRAYERS])
        assertTrue("looking changes nothing", new.prayers().isEmpty())
        Restorer(new, me).apply(opened.data, RestoreMode.MERGE, start.plusSeconds(9_000))
        assertEquals(contents(old), contents(new))
        assertEquals(200, new.prayers().count { !it.deleted })
        assertTrue("the cloud hears of it", new.prayers().all { it.pendingSync })
        opened.close()
        assertFalse("nothing readable stays behind", File(folder, "work").exists())
    }

    @Test
    fun `bringing back the same file again changes nothing`() = runTest {
        for (mode in RestoreMode.entries) {
            val data = backupOf(oldPhone())
            val new = MemoryDao()
            Restorer(new, me).apply(data, mode, start.plusSeconds(9_000))
            val first = listOf(new.prayers(), new.trips(), new.recitations(), new.health(), new.gifts())
            val preview = Restorer(new, me).preview(data, mode)
            assertTrue("$mode $preview", preview.all { it.new == 0 && it.changed == 0 && it.onlyHere == 0 })
            Restorer(new, me).apply(data, mode, start.plusSeconds(99_000))
            assertEquals(first, listOf(new.prayers(), new.trips(), new.recitations(), new.health(), new.gifts()))
        }
    }

    @Test
    fun `merging keeps later entries and does not revive what was deleted later`() = runTest {
        val phone = oldPhone()
        val data = backupOf(phone)
        val later = start.plusSeconds(500_000)
        phone.putPrayers(listOf(prayer(3).copy(deleted = true, updatedAt = later), prayer(4, PrayerStatus.QAZA_DUE, later), prayer(300, at = later)))
        val preview = Restorer(phone, me).preview(data, RestoreMode.MERGE).first { it.part == BackupPart.PRAYERS }
        assertEquals(PartPreview(BackupPart.PRAYERS, 200, 200, new = 0, changed = 0, onlyHere = 1), preview)
        Restorer(phone, me).apply(data, RestoreMode.MERGE, later.plusSeconds(1))
        val rows = phone.prayers().associateBy { it.id }
        assertTrue(rows.getValue(prayer(3).id).deleted)
        assertEquals(PrayerStatus.QAZA_DUE, rows.getValue(prayer(4).id).status)
        assertTrue(prayer(300).id in rows)
    }

    @Test
    fun `an old deletion in the file does not remove a newer entry`() = runTest {
        val data = backupOf(MemoryDao().apply { putPrayers(listOf(prayer(1).copy(deleted = true))) })
        val phone = MemoryDao().apply { putPrayers(listOf(prayer(1, at = start.plusSeconds(700)))) }
        Restorer(phone, me).apply(data, RestoreMode.MERGE, start.plusSeconds(9_000))
        assertFalse(phone.prayers().single().deleted)
    }

    @Test
    fun `replacing leaves exactly the file, wins everywhere and can be taken back`() = runTest {
        val phone = oldPhone()
        val data = backupOf(phone)
        val later = start.plusSeconds(500_000)
        phone.putPrayers(listOf(prayer(4, PrayerStatus.QAZA_DUE, later), prayer(300, at = later)))
        phone.putHealth(listOf(HealthDay("new", me, day.plusDays(90), waterGlasses = 5, updatedAt = later)))
        val undo = backupOf(phone)
        val now = later.plusSeconds(60)
        val preview = Restorer(phone, me).preview(data, RestoreMode.REPLACE).associateBy { it.part }
        assertEquals(PartPreview(BackupPart.PRAYERS, 200, 201, new = 0, changed = 1, onlyHere = 1), preview[BackupPart.PRAYERS])
        assertEquals(1, preview.getValue(BackupPart.HEALTH).onlyHere)

        Restorer(phone, me).apply(data, RestoreMode.REPLACE, now)
        assertEquals(200, phone.prayers().count { !it.deleted })
        val changed = phone.prayers().first { it.id == prayer(4).id }
        assertEquals(PrayerStatus.ADA, changed.status)
        assertEquals("later than anything the cloud has", now, changed.updatedAt)
        assertEquals(0, phone.health().first { it.id == "new" }.waterGlasses)

        Restorer(phone, me).apply(undo, RestoreMode.REPLACE, now.plusSeconds(60))
        assertEquals(201, phone.prayers().count { !it.deleted })
        assertEquals(PrayerStatus.QAZA_DUE, phone.prayers().first { it.id == prayer(4).id }.status)
        assertEquals(5, phone.health().first { it.id == "new" }.waterGlasses)
    }

    @Test
    fun `a restore shares nothing again`() = runTest {
        val data = backupOf(oldPhone())
        val phone = MemoryDao()
        for (mode in RestoreMode.entries) {
            Restorer(phone, me).apply(data, mode, start.plusSeconds(9_000))
            assertFalse(phone.trips().single().shared)
            assertFalse(phone.recitations().single().shared)
        }
        val still = MemoryDao().apply { putTrips(listOf(data.trips.single().copy(updatedAt = start.minusSeconds(5), origin = "older"))) }
        Restorer(still, me).apply(data, RestoreMode.MERGE, start.plusSeconds(9_000))
        assertTrue("the choice made on this phone stays", still.trips().single().shared)
        assertFalse("grants" in BackupData.serializer().descriptor.let { type -> List(type.elementsCount, type::getElementName) })
    }

    @Test
    fun `records of the other person are neither taken nor touched`() = runTest {
        val foreign = prayer(1).copy(id = "theirs", ownerId = partner)
        val data = backupOf(MemoryDao().apply { putPrayers(listOf(foreign, prayer(2))) })
        val phone = MemoryDao().apply { putHealth(listOf(HealthDay("theirs", partner, day, 4, updatedAt = start))) }
        Restorer(phone, me).apply(data, RestoreMode.REPLACE, start.plusSeconds(9_000))
        assertEquals(listOf(prayer(2).id), phone.prayers().map { it.id })
        assertEquals(4, phone.health().single().waterGlasses)
    }

    @Test
    fun `a wrong password, a damaged file and a half one change nothing`() = runTest {
        val sealed = seal(backupOf(oldPhone()))
        assertThrows(UnreadableBackupException::class.java) { open(sealed, "someone else".toCharArray()) }
        assertThrows(UnreadableBackupException::class.java) { open(sealed.copyOf(sealed.size / 2)) }
        assertThrows(UnreadableBackupException::class.java) { open(sealed.copyOf().also { it[it.size - 9] = (it[it.size - 9] + 1).toByte() }) }
        // Rightly sealed, but not one of ours.
        val other = ByteArrayOutputStream().also { out -> BackupCrypto.encrypt(out, password).use { it.write("no zip".toByteArray()) } }.toByteArray()
        assertNull(open(other))
    }

    @Test
    fun `a file of the first version can still be read`() = runTest {
        val old = """{"version":1,"ownerId":"$me","prayers":[],"trips":[],"gifts":[],"giftFiles":[],"health":[],"lastRead":null,"bookmarks":["2:255"]}"""
        val sealed = ByteArrayOutputStream().also { out ->
            java.util.zip.ZipOutputStream(BackupCrypto.encrypt(out, password)).use {
                it.putNextEntry(java.util.zip.ZipEntry("data.json"))
                it.write(old.toByteArray())
            }
        }.toByteArray()
        val data = open(sealed)!!.data
        assertEquals(1, data.version)
        assertEquals(listOf("2:255"), data.bookmarks)
        assertArrayEquals(emptyArray(), data.symptoms.toTypedArray())
    }
}