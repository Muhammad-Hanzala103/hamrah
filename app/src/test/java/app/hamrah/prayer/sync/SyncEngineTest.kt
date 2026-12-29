// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.sync

import app.hamrah.prayer.MemoryDao
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.data.Account
import app.hamrah.prayer.data.Circle
import app.hamrah.prayer.data.Fast
import app.hamrah.prayer.data.FastKind
import app.hamrah.prayer.data.Gift
import app.hamrah.prayer.data.GiftFile
import app.hamrah.prayer.data.Group
import app.hamrah.prayer.data.GroupMember
import app.hamrah.prayer.data.HealthDay
import app.hamrah.prayer.data.Member
import app.hamrah.prayer.data.HifzPart
import app.hamrah.prayer.data.QazaDebt
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.PrayerEntry
import app.hamrah.prayer.data.PrayerStatus
import app.hamrah.prayer.data.Recitation
import app.hamrah.prayer.data.Trip
import app.hamrah.prayer.data.answerTo
import app.hamrah.prayer.secure.AccountKeys
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phones of several invented people and one server that enforces the same rules as server/schema.sql. */
class SyncEngineTest {
    private var now = Instant.parse("2027-04-01T00:00:00Z")
    private val server = Server()
    private val storage = mutableMapOf<String, String>()
    private val amina = Phone("amina")
    private val bilal = Phone("bilal")
    private val sara = Phone("sara")
    private val date = LocalDate.of(2027, 4, 1)
    private val me = Person.ME.id

    init {
        server.groups["family"] = mutableSetOf("amina", "bilal", "sara")
    }

    private fun tick(seconds: Long = 1) { now = now.plusSeconds(seconds) }
    private inline fun <reified T : Throwable> refused(what: String = "", crossinline block: suspend () -> Unit): T =
        assertThrows(what, T::class.java) { runBlocking { block() } }

    private fun prayer(prayer: Prayer, status: PrayerStatus = PrayerStatus.ADA) =
        PrayerEntry(PrayerEntry.idOf(me, date, prayer), me, date, prayer, status, now, now)

    /** From Bilal to Amina. */
    private fun gift(unlockAt: Instant, title: String = "Surprise") = Gift("gift1", me, "amina", title, "message", "", unlockAt, now, fileKey = "secret-key")

    private val water = Grant(ShareMode.CUSTOM, setOf(ShareField.WATER), days = 7, version = 1)
    private val stopped = Grant(ShareMode.OFF, setOf(ShareField.WATER), days = 7, version = 2)

    private fun part(grant: Grant, amount: String = "5", category: ShareCategory = ShareCategory.HEALTH) = SharedPart(
        category, grant.version, grant.mode, grant.allowed, date.minusDays(grant.days - 1L), date,
        days = mapOf(date to mapOf(ShareField.WATER to amount)), until = grant.until,
    )

    private fun shareFor(person: String, grant: Grant = water, amount: String = "5") =
        Outgoing(person, ShareCategory.HEALTH, grant, if (grant.isOn(now)) part(grant, amount) else null)

    private fun Phone.waterOf(person: String) = received[person]?.get(ShareCategory.HEALTH)?.days?.get(date)?.get(ShareField.WATER)

    @Test
    fun `records come to every phone of their owner and say nothing to the server`() = runTest {
        val newPhone = Phone("amina")
        amina.dao.putPrayers(listOf(prayer(Prayer.FAJR)))
        amina.dao.putTrips(listOf(Trip("trip1", me, "Lahore", "Multan", 340, true, 3, now, null, null, null, now)))
        amina.sync()
        bilal.sync()
        newPhone.sync()
        assertTrue(bilal.dao.prayers().isEmpty() && bilal.dao.trips().isEmpty())
        assertEquals(PrayerStatus.ADA, newPhone.dao.prayers().single().status)
        assertEquals("Multan", newPhone.dao.trips().single().destination)
        assertFalse(amina.dao.prayers().single().pendingSync)
        val seen = server.everything()
        assertTrue(seen.isNotEmpty())
        for (word in listOf("FAJR", "ADA", "Multan", "trip1", "$date")) assertTrue(word, seen.none { word in it })

        tick()
        amina.dao.putPrayers(amina.dao.prayers().map { it.copy(deleted = true, updatedAt = now, pendingSync = true) })
        amina.sync()
        newPhone.sync()
        assertTrue(newPhone.dao.prayers().single().deleted)
    }

    @Test
    fun `a new phone gets the choices first, and with them the records that were wanted`() = runTest {
        amina.choices = "Lahore, Hanafi"
        amina.dao.putHealth(listOf(HealthDay("h1", me, date, updatedAt = now)))
        amina.sync()
        val newPhone = Phone("amina").apply { kept = Kept(health = false, fasts = false) }
        newPhone.sync()
        assertEquals(listOf("Lahore, Hanafi"), newPhone.taken)
        assertEquals(1, newPhone.dao.health().size)
        assertTrue("sealed", server.everything().none { "Lahore" in it })

        amina.choices = "Multan, Hanafi"
        amina.sync()
        newPhone.sync()
        assertEquals("only once: afterwards every phone has its own", "Lahore, Hanafi", newPhone.choices)
        assertEquals(1, server.rowsOf("amina", "choices").size)
        assertEquals("Multan, Hanafi", Phone("amina").also { it.sync() }.choices)
    }

    @Test
    fun `an older app does not write over the choices of a newer one`() = runTest {
        amina.choices = "newer app"
        amina.sync()
        val oldApp = Phone("amina").apply { choices = "old app" }
        oldApp.sync()
        oldApp.sync()
        assertEquals("newer app", server.keysOf("amina").let { own -> server.rowsOf("amina", "choices").single().let { own.open("choices", it.name, it.data) } })
    }

    @Test
    fun `choices of a phone that has some already stay, and too long ones hold up nothing`() = runTest {
        amina.choices = "x".repeat(200_000)
        amina.dao.putPrayers(listOf(prayer(Prayer.FAJR)))
        amina.sync()
        assertTrue(server.rowsOf("amina", "choices").isEmpty())
        assertEquals(1, server.rowsOf("amina", "prayers").size)
    }

    @Test
    fun `rows of other keys are passed over`() = runTest {
        amina.dao.putPrayers(listOf(prayer(Prayer.FAJR)))
        amina.sync()
        val stranger = Phone("amina", AccountKeys.create())
        stranger.sync()
        assertTrue(stranger.dao.prayers().isEmpty())
    }

    @Test
    fun `a shared part arrives only at the one it is for and goes away when it is stopped`() = runTest {
        amina.shares = listOf(shareFor("bilal"))
        amina.sync()
        assertEquals(listOf("bilal" to ShareCategory.HEALTH), amina.accepted)
        bilal.sync()
        sara.sync()
        assertEquals("5", bilal.waterOf("amina"))
        assertTrue("the others of the same group see nothing", sara.received.isEmpty())
        assertTrue("sharing one way opens nothing the other way", amina.also { it.sync() }.received.isEmpty())
        assertEquals("nothing new, nothing sent", 1, amina.accepted.size)
        assertTrue("sealed for one reader", server.everything().none { "WATER" in it })

        amina.shares = listOf(shareFor("bilal", stopped))
        amina.sync()
        bilal.sync()
        assertTrue(bilal.received.isEmpty())
        assertTrue("nothing of it stays on the server", server.shares.values.all { it.data == null })
    }

    @Test
    fun `every person is given what was chosen for them`() = runTest {
        amina.shares = listOf(shareFor("bilal", amount = "5"), shareFor("sara", amount = "9"))
        amina.sync()
        bilal.sync()
        sara.sync()
        assertEquals(listOf("5", "9"), listOf(bilal.waterOf("amina"), sara.waterOf("amina")))
    }

    @Test
    fun `a share cannot be passed off as one for somebody else`() = runTest {
        amina.shares = listOf(shareFor("bilal"))
        amina.sync()
        val share = server.shares.values.single()
        // Whoever runs the server hands it to Sara, or says it was another category.
        server.shares["amina>sara>HEALTH"] = share.copy(recipient = "sara")
        server.shares["amina>bilal>SYMPTOMS"] = share.copy(category = "SYMPTOMS")
        sara.sync()
        bilal.sync()
        assertTrue(sara.received.isEmpty())
        assertEquals(setOf(ShareCategory.HEALTH), bilal.received.getValue("amina").keys)
    }

    @Test
    fun `whoever leaves the group sees nothing more and gets nothing more`() = runTest {
        amina.shares = listOf(shareFor("bilal"))
        amina.sync()
        bilal.sync()
        server.groups.getValue("family") -= "bilal"
        bilal.sync()
        assertTrue("of the others it still sees nobody", bilal.received.isEmpty())
        tick()
        amina.shares = listOf(shareFor("bilal", water.copy(version = 2), "7"))
        amina.sync()
        assertEquals("nothing new was sent", 1, server.shares.getValue("amina>bilal>HEALTH").version)
        refused<CloudDeniedException> { server.cloudOf("amina").putShare(CloudShare("amina", "bilal", "HEALTH", 3, data = "x")) }
    }

    @Test
    fun `a permission ends on its day without any phone doing something`() = runTest {
        amina.shares = listOf(shareFor("bilal", water.copy(until = now.plusSeconds(4_000))))
        amina.sync()
        bilal.sync()
        assertEquals("5", bilal.waterOf("amina"))
        tick(4_000)
        bilal.sync()
        assertTrue(bilal.received.isEmpty())
    }

    @Test
    fun `an old phone cannot open again what was stopped on the new one`() = runTest {
        val newPhone = Phone("amina")
        amina.shares = listOf(shareFor("bilal"))
        amina.sync()
        newPhone.sync()
        assertEquals("the new phone takes the choice over", water, newPhone.shares.single().grant)

        newPhone.shares = listOf(shareFor("bilal", stopped))
        newPhone.sync()
        // New water on the old phone, which has not heard of it.
        amina.shares = listOf(shareFor("bilal", amount = "9"))
        amina.sync()
        assertEquals(ShareMode.OFF, amina.shares.single().grant.mode)
        bilal.sync()
        assertTrue(bilal.received.isEmpty())
        refused<CloudDeniedException>("an older version") { server.cloudOf("amina").putShare(CloudShare("amina", "bilal", "HEALTH", 1, data = "x")) }
        refused<CloudDeniedException>("the same version") { server.cloudOf("amina").putShare(CloudShare("amina", "bilal", "HEALTH", 2, data = "x")) }
    }

    @Test
    fun `when both phones chose something, stopping wins, and a new choice counts afterwards`() = runTest {
        val newPhone = Phone("amina")
        amina.shares = listOf(shareFor("bilal"))
        amina.sync()
        newPhone.sync()
        amina.shares = listOf(shareFor("bilal", stopped))
        amina.sync()
        val wider = water.copy(days = 30, version = 2)
        newPhone.shares = listOf(shareFor("bilal", wider))
        newPhone.sync()
        assertEquals(ShareMode.OFF, newPhone.shares.single().grant.mode)

        val again = wider.copy(version = newPhone.shares.single().grant.version + 1)
        newPhone.shares = listOf(shareFor("bilal", again))
        newPhone.sync()
        amina.sync()
        bilal.sync()
        assertEquals(again, amina.shares.single().grant)
        assertEquals("5", bilal.waterOf("amina"))
    }

    @Test
    fun `nothing at all leaves the phone of a child before a grown-up has said yes`() = runTest {
        server.waiting += "sara"
        sara.dao.putPrayers(listOf(prayer(Prayer.FAJR)))
        assertNull(sara.sync())
        assertTrue(server.everything().isEmpty())
        server.waiting.clear()
        assertFalse(sara.sync()!!.filesPending)
        assertFalse(sara.dao.prayers().single().pendingSync)
    }

    @Test
    fun `an ended session keeps every record and goes on after signing in again`() = runTest {
        amina.dao.putPrayers(listOf(prayer(Prayer.FAJR)))
        server.revoked += "amina"
        refused<SessionEndedException> { amina.sync() }
        amina.dao.putPrayers(listOf(prayer(Prayer.ASR)))
        assertEquals(2, amina.dao.prayers().count { it.pendingSync })
        server.revoked.clear()
        amina.sync()
        assertEquals(0, amina.dao.prayers().count { it.pendingSync })
        assertEquals(2, server.rowsOf("amina", "prayers").size)
    }

    @Test
    fun `a sync that broke in the middle is finished by the next one without doubles`() = runTest {
        amina.dao.putPrayers(Prayer.farz.map { prayer(it) })
        amina.dao.putTrips(listOf(Trip("t", me, "A", "B", 5, false, 1, now, null, null, null, now)))
        var left = 1
        server.duringPut = { if (left-- == 0) throw IOException("line dropped") }
        refused<IOException> { amina.sync() }
        assertTrue("what arrived is not sent again", amina.dao.prayers().none { it.pendingSync } && amina.dao.trips().single().pendingSync)
        server.duringPut = {}
        amina.sync()
        assertEquals(5, server.rowsOf("amina", "prayers").size)
        val newPhone = Phone("amina")
        newPhone.sync()
        assertEquals(amina.dao.prayers().map { it.id }.toSet(), newPhone.dao.prayers().map { it.id }.toSet())
    }

    @Test
    fun `offline records are kept and sent later`() = runTest {
        amina.dao.putPrayers(listOf(prayer(Prayer.FAJR)))
        server.online = false
        refused<IOException> { amina.sync() }
        assertTrue(amina.dao.prayers().single().pendingSync)
        server.online = true
        amina.sync()
        assertFalse(amina.dao.prayers().single().pendingSync)
    }

    @Test
    fun `later change wins between two phones of one person`() = runTest {
        val newPhone = Phone("amina")
        amina.dao.putPrayers(listOf(prayer(Prayer.ASR, PrayerStatus.QAZA_DUE)))
        tick()
        newPhone.dao.putPrayers(listOf(prayer(Prayer.ASR, PrayerStatus.QAZA_DONE)))
        newPhone.sync()
        amina.sync()
        assertEquals(PrayerStatus.QAZA_DONE, amina.dao.prayers().single().status)
        newPhone.sync()
        assertEquals(PrayerStatus.QAZA_DONE, newPhone.dao.prayers().single().status)
    }

    @Test
    fun `what is owed and learned by heart reaches the own other phone and nobody else`() = runTest {
        amina.dao.putDebts(listOf(QazaDebt("me_FAJR", me, Prayer.FAJR, 300, 20, updatedAt = now)))
        amina.dao.putHifz(listOf(HifzPart("me_112_1_4", me, 112, 1, 4, date, date.plusDays(1), updatedAt = now)))
        amina.sync()
        bilal.sync()
        assertTrue(bilal.dao.debts().isEmpty() && bilal.dao.hifz().isEmpty())
        val newPhone = Phone("amina")
        newPhone.sync()
        assertEquals(280, newPhone.dao.debts().single().left)
        assertEquals(112, newPhone.dao.hifz().single().surah)
    }

    @Test
    fun `health and fasts are in the account only while their owner wants it`() = runTest {
        amina.dao.putHealth(listOf(HealthDay("h", me, date, 5, updatedAt = now)))
        amina.dao.putFasts(listOf(Fast("f", me, date, FastKind.QAZA, updatedAt = now)))
        amina.kept = Kept(health = false, fasts = false)
        amina.sync()
        assertTrue(server.everything().isEmpty())

        amina.kept = Kept(health = true, fasts = true)
        amina.sync()
        val newPhone = Phone("amina")
        newPhone.sync()
        assertEquals(5, newPhone.dao.health().single().waterGlasses)
        assertEquals(FastKind.QAZA, newPhone.dao.fasts().single().kind)

        amina.kept = Kept(health = false, fasts = true)
        amina.sync()
        assertTrue(server.rowsOf("amina", "health").isEmpty())
        assertEquals("taken out of the account, not off the phone", 1, amina.dao.health().size)
        assertEquals(1, server.rowsOf("amina", "fasts").size)
        amina.kept = Kept(health = true, fasts = true)
        amina.sync()
        assertEquals("and it can come back", 1, server.rowsOf("amina", "health").size)
        assertTrue(server.kinds().none { "period" in it })
    }

    @Test
    fun `gift stays sealed until its day and then opens with its files`() = runTest {
        val day = now.plusSeconds(86_400)
        bilal.dao.putGifts(listOf(gift(day)))
        bilal.dao.putGiftFiles(listOf(GiftFile("f1", "gift1", "photo.jpg", "image/jpeg", 3, now)))
        bilal.disk["f1"] = "picture"
        bilal.sync()
        amina.sync()
        sara.sync()
        val sealed = amina.dao.gifts().single()
        assertEquals(listOf("", "", "", false), listOf(sealed.title, sealed.message, sealed.fileKey, sealed.received))
        assertEquals(listOf("bilal", me, day), listOf(sealed.fromId, sealed.toId, sealed.unlockAt))
        assertTrue(amina.dao.giftFiles().isEmpty())
        assertTrue("nobody else hears of it", sara.dao.gifts().isEmpty())
        assertNull(server.cloudOf("amina").giftContent("gift1"))
        assertTrue(server.everything().none { "Surprise" in it || "secret-key" in it })

        tick(86_400)
        assertNull("also later nobody else", server.cloudOf("sara").giftContent("gift1"))
        amina.sync()
        val open = amina.dao.gifts().single()
        assertEquals(listOf("Surprise", "message", true), listOf(open.title, open.message, open.received))
        assertEquals("picture", amina.disk["f1"])
    }

    @Test
    fun `only the clock of the server opens a gift`() = runTest {
        bilal.dao.putGifts(listOf(gift(now.plusSeconds(3_000))))
        bilal.sync()
        server.clockBehind = 100_000
        tick(5_000)
        amina.sync()
        assertFalse("a phone with a fast clock", amina.dao.gifts().single().received)
        server.clockBehind = 0
        amina.sync()
        assertTrue(amina.dao.gifts().single().received)
    }

    @Test
    fun `a gift without a title stays with its sender`() = runTest {
        bilal.dao.putGifts(listOf(gift(now.plusSeconds(60), title = "")))
        bilal.sync()
        amina.sync()
        assertTrue(amina.dao.gifts().isEmpty())
        assertTrue(bilal.dao.gifts().single().pendingSync)
    }

    @Test
    fun `sender can edit or withdraw before opening but not after`() = runTest {
        bilal.dao.putGifts(listOf(gift(now.plusSeconds(50_000))))
        bilal.sync()
        amina.sync()
        tick()
        val later = now.plusSeconds(90_000)
        bilal.dao.putGifts(listOf(gift(later, "Better surprise")))
        bilal.sync()
        amina.sync()
        assertEquals(later, amina.dao.gifts().single().unlockAt)
        tick(90_000)
        amina.sync()
        assertEquals("Better surprise", amina.dao.gifts().single().title)

        tick()
        bilal.dao.putGifts(bilal.dao.gifts().map { it.copy(deleted = true, updatedAt = now, pendingSync = true) })
        bilal.sync()
        amina.sync()
        assertFalse(amina.dao.gifts().single().deleted)
        assertEquals("Better surprise", amina.dao.gifts().single().title)
    }

    @Test
    fun `a withdrawn gift disappears before its day`() = runTest {
        bilal.dao.putGifts(listOf(gift(now.plusSeconds(50_000))))
        bilal.sync()
        amina.sync()
        tick()
        bilal.dao.putGifts(bilal.dao.gifts().map { it.copy(deleted = true, updatedAt = now, pendingSync = true) })
        bilal.sync()
        amina.sync()
        assertTrue(amina.dao.gifts().single().deleted)
    }

    @Test
    fun `hint and paper come before the day, the contents do not`() = runTest {
        val day = now.plusSeconds(86_400)
        bilal.dao.putGifts(listOf(gift(day).copy(hint = "It is round", wrap = "ROSE", secret = true, occasion = "EID")))
        bilal.sync()
        amina.sync()
        val sealed = amina.dao.gifts().single()
        assertEquals(listOf("It is round", "ROSE", "", "", ""), listOf(sealed.hint, sealed.wrap, sealed.title, sealed.message, sealed.occasion))
        assertTrue(sealed.secret && !sealed.received)
        assertTrue("the server cannot read the hint either", server.everything().none { "round" in it })

        tick()
        bilal.dao.putGifts(listOf(gift(day).copy(hint = "It is blue", wrap = "BLUE")))
        bilal.sync()
        amina.sync()
        assertEquals(listOf("It is blue", "BLUE", false), amina.dao.gifts().single().let { listOf(it.hint, it.wrap, it.secret) })
    }

    @Test
    fun `an answer reaches the one who gave the gift`() = runTest {
        bilal.dao.putGifts(listOf(gift(now)))
        bilal.sync()
        amina.sync()
        val opened = amina.dao.gifts().single()
        amina.dao.putGifts(listOf(answerTo(opened, "answer1", "🤲", "Thank you", now).copy(fileKey = "other-key")))
        amina.sync()
        bilal.sync()
        val answer = bilal.dao.gifts().single { it.id == "answer1" }
        assertEquals(listOf("🤲", "Thank you", "gift1", "amina", true), listOf(answer.title, answer.message, answer.replyTo, answer.fromId, answer.received))
    }

    @Test
    fun `a gift that uses the number of somebody else's gift is refused`() = runTest {
        bilal.dao.putGifts(listOf(gift(now.plusSeconds(50_000))))
        bilal.sync()
        refused<CloudDeniedException> { server.cloudOf("sara").putGift(CloudGift("gift1", "sara", "amina", 0, "x"), "x") }
    }

    @Test
    fun `failing file upload keeps the gift pending without blocking records`() = runTest {
        bilal.dao.putGifts(listOf(gift(now.plusSeconds(60))))
        bilal.dao.putGiftFiles(listOf(GiftFile("f1", "gift1", "a", "image/png", 3, now)))
        bilal.dao.putPrayers(listOf(prayer(Prayer.ISHA)))
        bilal.disk["f1"] = "picture"
        bilal.filesOnline = false
        assertTrue(bilal.sync()!!.filesPending)
        assertFalse(bilal.dao.prayers().single().pendingSync)
        assertTrue(bilal.dao.gifts().single().pendingSync)
        amina.sync()
        assertTrue(amina.dao.gifts().isEmpty())

        bilal.filesOnline = true
        assertFalse(bilal.sync()!!.filesPending)
        amina.sync()
        assertEquals(1, amina.dao.gifts().size)
    }

    @Test
    fun `record edited while it is being sent stays pending`() = runTest {
        amina.dao.putPrayers(listOf(prayer(Prayer.FAJR, PrayerStatus.QAZA_DUE)))
        server.duringPut = {
            server.duringPut = {}
            tick()
            amina.dao.putPrayers(listOf(prayer(Prayer.FAJR, PrayerStatus.QAZA_DONE)))
        }
        amina.sync()
        assertTrue(amina.dao.prayers().single().pendingSync)
        amina.sync()
        val second = Phone("amina")
        second.sync()
        assertEquals(PrayerStatus.QAZA_DONE, second.dao.prayers().single().status)
    }

    @Test
    fun `a recitation is uploaded once and deleted everywhere`() = runTest {
        amina.disk["r1"] = "yaseen"
        amina.dao.putRecitations(listOf(Recitation("r1", me, 36, "", 60_000, now, false, "audio-key", now)))
        amina.sync()
        assertEquals("audio-key|yaseen", storage["amina/r1"])
        tick()
        amina.dao.putRecitations(amina.dao.recitations().map { it.copy(shared = true, updatedAt = now, pendingSync = true) })
        storage["amina/r1"] = "audio-key|first upload"
        amina.sync()
        assertEquals("sharing must not upload the audio again", "audio-key|first upload", storage["amina/r1"])

        val second = Phone("amina")
        second.sync()
        val copy = second.dao.recitations().single()
        assertFalse("audio waits until it is played", second.isOnPhone("r1"))
        second.download(null, copy.id, copy.fileKey)

        tick()
        amina.dao.putRecitations(amina.dao.recitations().map { it.copy(deleted = true, updatedAt = now, pendingSync = true) })
        amina.sync()
        second.sync()
        assertTrue(storage.isEmpty())
        assertFalse(amina.isOnPhone("r1") || second.isOnPhone("r1"))
        assertTrue(second.dao.recitations().single().deleted)
    }

    @Test
    fun `audio that cannot be sent waits without blocking prayers`() = runTest {
        amina.disk["r1"] = "yaseen"
        amina.filesOnline = false
        amina.dao.putRecitations(listOf(Recitation("r1", me, 36, "", 60_000, now, true, "audio-key", now)))
        amina.dao.putPrayers(listOf(prayer(Prayer.FAJR)))
        assertTrue(amina.sync()!!.filesPending)
        assertFalse(amina.dao.prayers().single().pendingSync)
        amina.filesOnline = true
        assertFalse(amina.sync()!!.filesPending)
        assertFalse(amina.dao.recitations().single().pendingSync)
    }

    @Test
    fun `kind reminders come from the people of the groups`() = runTest {
        server.cloudOf("bilal").nudge("amina")
        amina.sync()
        assertEquals(setOf("bilal"), amina.nudges.keys)
        server.groups.clear()
        refused<CloudDeniedException> { server.cloudOf("bilal").nudge("amina") }
    }

    private inner class Phone(val account: String, private val keys: AccountKeys = server.keysOf(account)) : FileStore, SyncCursors {
        val dao = MemoryDao()
        val disk = mutableMapOf<String, String>()
        var filesOnline = true
        var kept = Kept(health = true, fasts = true)
        var shares = emptyList<Outgoing>()
        val accepted = mutableListOf<Pair<String, ShareCategory>>()
        var received = emptyMap<String, Map<ShareCategory, SharedPart>>()
        var nudges = emptyMap<String, Long>()
        private val cursors = mutableMapOf<String, Long>()
        private val cards = object : CardExchange {
            override suspend fun circle(circle: Circle) = Unit
            override suspend fun outgoing() = shares
            override suspend fun accepted(to: String, category: ShareCategory) { accepted += to to category }
            override suspend fun received(parts: Map<String, Map<ShareCategory, SharedPart>>) { received = parts }
            override suspend fun nudged(nudges: Map<String, Long>) { this@Phone.nudges = nudges }
            override suspend fun settled(to: String, category: ShareCategory, grant: Grant) {
                shares = shares.filter { it.to != to || it.category != category } + Outgoing(to, category, grant, if (grant.isOn(now)) part(grant) else null)
            }
        }
        var choices = ""
        val taken = mutableListOf<String>()
        private val own = object : Choices {
            override suspend fun read() = choices.ifEmpty { null }
            override suspend fun take(text: String): Boolean {
                if (text.startsWith("newer")) return false
                taken += text
                if (choices.isEmpty()) choices = text
                kept = Kept(health = true, fasts = true)
                return true
            }
        }
        private val engine = SyncEngine(dao, { it() }, server.cloudOf(account), this, this, keys, cards, own) { kept }

        suspend fun sync() = engine.sync().also { tick(300) }

        override fun get(path: String) = cursors[path] ?: 0
        override fun set(path: String, value: Long) { cursors[path] = value }

        override fun isOnPhone(id: String) = id in disk
        override fun removeFromPhone(id: String) { disk.remove(id) }
        override suspend fun upload(id: String, key: String) {
            if (!filesOnline) throw IOException("offline")
            storage["$account/$id"] = "$key|${disk.getValue(id)}"
        }
        override suspend fun download(owner: String?, id: String, key: String) {
            if (!filesOnline) throw IOException("offline")
            disk[id] = storage.getValue("${owner ?: account}/$id").removePrefix("$key|")
        }
        override suspend fun delete(id: String) { storage.remove("$account/$id") }
    }

    private inner class Server {
        var online = true
        var clockBehind = 0L
        val revoked = mutableSetOf<String>()
        val waiting = mutableSetOf<String>()
        val groups = mutableMapOf<String, MutableSet<String>>()
        var duringPut: suspend () -> Unit = {}
        val shares = mutableMapOf<String, CloudShare>()
        private val keys = mutableMapOf<String, AccountKeys>()
        private val rows = mutableMapOf<String, MutableMap<String, CloudRow>>()
        private val gifts = mutableMapOf<String, Pair<CloudGift, String?>>()
        private val nudges = mutableMapOf<Pair<String, String>, Long>()

        fun keysOf(account: String) = keys.getOrPut(account, AccountKeys::create)
        fun rowsOf(account: String, kind: String): Collection<CloudRow> = rows["$account/$kind"]?.values.orEmpty()
        fun kinds() = rows.keys.toSet()

        /** All that whoever runs the server can look at. */
        fun everything(): List<String> = rows.values.flatMap { all -> all.values.map { "$it" } } + shares.values.mapNotNull { it.data } +
            gifts.values.map { "$it" }

        private fun together(one: String, other: String) = groups.values.any { one in it && other in it }
        private fun millis() = now.minusSeconds(clockBehind).toEpochMilli()

        fun cloudOf(account: String) = object : Cloud {
            private fun enter() {
                if (!online) throw IOException("offline")
                if (account in revoked) throw SessionEndedException()
            }

            override suspend fun circle(): Circle {
                enter()
                val mine = groups.filterValues { account in it }
                return Circle(
                    Account(account, account, keysOf(account).publicKey, isApproved = account !in waiting),
                    mine.map { (id, members) -> Group(id, id, members.map { GroupMember(it) }) },
                    mine.values.flatten().distinct().filter { it != account }.map { Member(it, it, key = keysOf(it).publicKey) },
                )
            }

            override suspend fun changedSince(kind: String, since: Long): List<CloudRow> {
                enter()
                return rowsOf(account, kind).filter { it.serverAt > since }.sortedBy { it.serverAt }
            }

            override suspend fun put(kind: String, rows: List<CloudRow>) {
                enter()
                if (kind != "grants") duringPut()
                val table = this@Server.rows.getOrPut("$account/$kind") { mutableMapOf() }
                rows.forEach { table[it.name] = it.copy(serverAt = now.toEpochMilli()) }
            }

            override suspend fun clear(kind: String) {
                enter()
                rows.remove("$account/$kind")
            }

            override suspend fun putShare(share: CloudShare) {
                enter()
                if (share.data != null && !together(account, share.recipient)) throw CloudDeniedException()
                val place = "$account>${share.recipient}>${share.category}"
                val before = shares[place]
                if (before != null && (before.version > share.version || before.version == share.version && before.data == null && share.data != null)) throw CloudDeniedException()
                shares[place] = share.copy(owner = account)
            }

            override suspend fun sharesForMe(): List<CloudShare> {
                enter()
                return shares.values.filter { it.recipient == account && it.data != null && it.until?.let { end -> end > millis() } != false && together(account, it.owner) }
            }

            override suspend fun putGift(gift: CloudGift, content: String) {
                enter()
                val before = gifts[gift.id]?.first
                if (before != null) {
                    if (before.sender != account || before.recipient != gift.recipient) throw CloudDeniedException()
                    if (before.unlockAt <= millis() && !gift.deleted || before.deleted) return
                } else if (gift.deleted) return
                if (!gift.deleted && !together(account, gift.recipient)) throw CloudDeniedException()
                gifts[gift.id] = gift.copy(sender = account, serverAt = now.toEpochMilli()) to content.takeIf { !gift.deleted }
            }

            override suspend fun giftsForMe(since: Long): List<CloudGift> {
                enter()
                return gifts.values.map { it.first }.filter { it.recipient == account && it.serverAt > since }.sortedBy { it.serverAt }
            }

            override suspend fun giftContent(id: String): String? {
                enter()
                return gifts[id]?.takeIf { (gift, _) -> gift.recipient == account && !gift.deleted && gift.unlockAt <= millis() }?.second
            }

            override suspend fun nudge(recipient: String) {
                enter()
                if (!together(account, recipient)) throw CloudDeniedException()
                nudges[account to recipient] = now.toEpochMilli()
            }

            override suspend fun nudgesForMe(): List<CloudNudge> {
                enter()
                return nudges.filterKeys { it.second == account }.map { (who, at) -> CloudNudge(who.first, at) }
            }
        }
    }
}
