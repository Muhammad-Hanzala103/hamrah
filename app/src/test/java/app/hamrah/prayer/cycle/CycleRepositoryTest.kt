// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.cycle

import app.hamrah.prayer.data.Fast
import app.hamrah.prayer.data.FastKind
import app.hamrah.prayer.data.Pauses
import app.hamrah.prayer.data.Symptom
import app.hamrah.prayer.secure.FingerSeal
import app.hamrah.prayer.secure.KdfCost
import app.hamrah.prayer.secure.PrivateVault
import app.hamrah.prayer.secure.TestClock
import app.hamrah.prayer.secure.TestDeviceKey
import app.hamrah.prayer.secure.TestFingerKey
import app.hamrah.prayer.secure.VaultState
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CycleRepositoryTest {
    @get:Rule val folder = TemporaryFolder()
    private val zone = ZoneId.of("Asia/Karachi")
    private val clock = TestClock(Instant.parse("2026-03-20T07:00:00Z"))
    private val pin = "482915"
    private fun at(date: String, hour: Int = 12) = LocalDate.parse(date).atTime(hour, 0).atZone(zone).toInstant()

    private class Table : PrivateDao {
        val rows = mutableMapOf<String, PrivateRecord>()
        override suspend fun all() = rows.values.toList()
        override suspend fun put(rows: List<PrivateRecord>) = rows.forEach { this.rows[it.id] = it }
        override suspend fun remove(ids: List<String>) = ids.forEach { rows.remove(it) }
        override suspend fun clear() = rows.clear()
    }

    /** One phone with its private table and the parts of the app around it. */
    private inner class Phone(name: String) : CycleSurroundings {
        val table = Table()
        val vault = PrivateVault(
            File(folder.newFolder(name), "vault"), TestDeviceKey(), FingerSeal(TestFingerKey()), clock, KdfCost(64, 1),
        )
        var pauses = Pauses()
        var sharing = true
        val fasts = mutableMapOf<LocalDate, FastKind>()
        val repository = CycleRepository(table, vault, this, { pauses = it }, clock, { zone })

        override suspend fun fasts() = fasts.map { (date, kind) -> Fast("$date", "me", date, kind, updatedAt = Instant.EPOCH) }
        override suspend fun recordMissedFast(date: LocalDate) { fasts[date] = FastKind.MISSED }
        override suspend fun removeFast(fast: Fast) { fasts.remove(fast.date) }
        override suspend fun stopSharing() { sharing = false }

        /** Ramadan from 18 February to 19 March 2026, as announced in Pakistan or not: only a fixture. */
        override suspend fun fastDays(from: LocalDate, to: LocalDate) = generateSequence(from) { it.plusDays(1) }
            .takeWhile { it <= to && it <= LocalDate.of(2026, 3, 19) }.filter { it >= LocalDate.of(2026, 2, 18) }
            .map { FastDay(it, at("$it", 5), at("$it", 18)) }.toList()

        suspend fun open() = apply {
            if (vault.state.value == VaultState.NEW) vault.create(pin) else vault.unlock(pin)
            repository.open()
        }
    }

    private fun entry(from: String, to: String?, id: String = "a") = Bleed(id, at(from), to?.let(::at), zone.id, updatedAt = at(from))
    private fun span(entry: Bleed, status: Worship) = WorshipSpan("${entry.id}-s", entry.id, entry.start, entry.end, status, entry.updatedAt)

    @Test
    fun `nothing readable is on the phone and nothing is in memory while locked`() = runTest {
        val phone = Phone("one").open()
        val entry = entry("2026-03-10", "2026-03-15").copy(note = "very private")
        phone.repository.change { it.begin(entry, span(entry, Worship.HAIZ)).withDay(DayLog(LocalDate.parse("2026-03-10"), symptoms = setOf(Symptom.CRAMPS))) }
        val stored = phone.table.rows.values.joinToString { it.id + it.sealed }
        for (secret in listOf("very private", "bleed", "2026-03-10", "CRAMPS", "HAIZ")) assertFalse(secret, secret in stored)

        phone.repository.close()
        assertNull(phone.repository.data.value)
        phone.repository.open()
        assertNull("a direct way in without the PIN", phone.repository.data.value)
        phone.open()
        assertEquals("very private", phone.repository.data.value!!.bleeds.single().note)
    }

    @Test
    fun `the last change can be taken back`() = runTest {
        val phone = Phone("one").open()
        val entry = entry("2026-03-18", null)
        phone.repository.change { it.begin(entry, span(entry, Worship.PAUSED)) }
        assertTrue(phone.pauses.isQuiet(clock.now))
        assertTrue(phone.repository.undo())
        assertTrue(phone.repository.data.value!!.bleeds.isEmpty())
        assertFalse(phone.pauses.isQuiet(clock.now))
        assertTrue(phone.table.rows.isEmpty())
        assertFalse("only once", phone.repository.undo())
    }

    @Test
    fun `fasts of Ramadan are entered once, corrected and never twice`() = runTest {
        val phone = Phone("one").open()
        phone.fasts[LocalDate.parse("2026-03-12")] = FastKind.QAZA
        val entry = entry("2026-03-10", "2026-03-15")
        phone.repository.change { it.begin(entry, span(entry, Worship.HAIZ)) }
        val added = listOf("11", "13", "14").map { LocalDate.parse("2026-03-$it") }.toSet()
        assertEquals("what she entered herself stays", FastKind.QAZA, phone.fasts[LocalDate.parse("2026-03-12")])
        assertEquals(added, phone.fasts.filterValues { it == FastKind.MISSED }.keys)
        assertEquals(listOf("10", "15").map { LocalDate.parse("2026-03-$it") }, phone.repository.fastQuestions())

        repeat(3) { phone.repository.close(); phone.open() }
        assertEquals(added, phone.fasts.filterValues { it == FastKind.MISSED }.keys)

        // The end was wrong: the 13th and 14th were fasts after all.
        phone.repository.change { it.replace(it.bleeds.single(), it.bleeds.single().copy(end = at("2026-03-12", 20)), clock.now) }
        assertEquals(setOf(LocalDate.parse("2026-03-11")), phone.fasts.filterValues { it == FastKind.MISSED }.keys)
        // Afterwards it is deleted altogether.
        phone.repository.change { it.without(it.bleeds.single()) }
        assertEquals(mapOf(LocalDate.parse("2026-03-12") to FastKind.QAZA), phone.fasts.toMap())
    }

    @Test
    fun `a fast that was entered by hand is never taken back`() {
        val day = LocalDate.parse("2026-03-11")
        assertEquals(FastChanges(emptySet(), emptySet(), emptySet()), fastChanges(emptySet(), emptySet(), mapOf(day to FastKind.MISSED)))
        assertEquals("changed by her since", emptySet<LocalDate>(), fastChanges(emptySet(), setOf(day), mapOf(day to FastKind.RAMADAN)).remove)
    }

    @Test
    fun `a copy opens on another phone with its code only`() = runTest {
        val phone = Phone("one").open()
        val entry = entry("2026-03-10", "2026-03-15")
        phone.repository.change { it.begin(entry, span(entry, Worship.HAIZ)) }
        val code = CycleBackup.newCode()
        val file = CycleBackup.seal(CycleBackup(savedAt = clock.now, items = phone.repository.data.value!!.items().values.toList()), code)
        assertFalse("bleed" in String(file, Charsets.ISO_8859_1))
        assertNull(CycleBackup.open(file, CycleBackup.newCode()))
        assertNull(CycleBackup.open("something else".toByteArray(), code))

        val other = Phone("two").open()
        val backup = CycleBackup.open(file, code.lowercase().replace("-", " "))!!
        assertEquals(0, other.repository.restore(backup))
        assertEquals(phone.repository.data.value!!.bleeds, other.repository.data.value!!.bleeds)
        assertEquals("twice changes nothing", 0, other.repository.restore(backup))
        assertEquals(1, other.repository.data.value!!.bleeds.size)
    }

    @Test
    fun `restoring keeps later corrections and refuses overlaps`() {
        val mine = entry("2026-03-10", "2026-03-15").copy(updatedAt = at("2026-03-16"), note = "corrected")
        val stale = entry("2026-03-10", "2026-03-14").copy(updatedAt = at("2026-03-14"))
        val clash = entry("2026-03-12", "2026-03-13", id = "b")
        val (merged, refused) = merge(
            CycleData(listOf(mine)), CycleData(listOf(stale, clash), worship = listOf(span(clash, Worship.HAIZ))), clock.now,
        )
        assertEquals(listOf(mine), merged.bleeds)
        assertEquals(1, refused)
        assertTrue("no decision without its entry", merged.worship.isEmpty())
    }

    @Test
    fun `deleting everything leaves worship records and nothing else`() = runTest {
        val phone = Phone("one").open()
        val entry = entry("2026-03-10", "2026-03-15")
        phone.repository.change { it.begin(entry, span(entry, Worship.HAIZ)) }
        phone.fasts[LocalDate.parse("2026-02-20")] = FastKind.RAMADAN
        phone.repository.deleteEverything(alsoFasts = true)
        assertTrue(phone.table.rows.isEmpty())
        assertEquals(Pauses(), phone.pauses)
        assertFalse(phone.sharing)
        assertEquals(VaultState.NEW, phone.vault.state.value)
        assertEquals(mapOf(LocalDate.parse("2026-02-20") to FastKind.RAMADAN), phone.fasts.toMap())
    }

    @Test
    fun `records that cannot be read are counted and kept`() = runTest {
        val phone = Phone("one").open()
        phone.table.put(listOf(PrivateRecord("foreign", "AAAA")))
        phone.repository.close()
        phone.open()
        assertEquals(1, phone.repository.unreadable)
        phone.repository.change { it.withDay(DayLog(LocalDate.parse("2026-03-10"), pain = 0)) }
        assertTrue("foreign" in phone.table.rows)
    }

    @Test
    fun `an open pause survives the end of the process`() = runTest {
        val phone = Phone("one").open()
        val entry = entry("2026-03-19", null)
        phone.repository.change { it.begin(entry, span(entry, Worship.PAUSED)) }
        phone.repository.close()
        assertTrue("known without the PIN", phone.pauses.isQuiet(clock.now + Duration.ofDays(2)))
    }
}