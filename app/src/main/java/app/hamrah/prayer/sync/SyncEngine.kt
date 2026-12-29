// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.sync

import app.hamrah.prayer.backup.newerRows
import app.hamrah.prayer.data.BackupDao
import app.hamrah.prayer.data.Fast
import app.hamrah.prayer.data.Gift
import app.hamrah.prayer.data.GiftFile
import app.hamrah.prayer.data.HealthDay
import app.hamrah.prayer.data.HifzPart
import app.hamrah.prayer.data.Member
import app.hamrah.prayer.data.Nafl
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.PrayerEntry
import app.hamrah.prayer.data.QazaDebt
import app.hamrah.prayer.data.Recitation
import app.hamrah.prayer.data.SymptomEntry
import app.hamrah.prayer.data.Trip
import app.hamrah.prayer.data.isDraft
import app.hamrah.prayer.secure.AccountKeys
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

@Serializable
data class GiftBundle(val gift: Gift, val files: List<GiftFile>)

/** A choice about sharing as it travels between the phones of one person. */
@Serializable
private data class SentGrant(val person: String, val category: ShareCategory, val grant: Grant)

/** Which records the owner wants in the account besides the ones that always are. */
data class Kept(val health: Boolean, val fasts: Boolean)

/** What is no record: name, place, ways of calculating, bookmarks and the like, as one text. */
interface Choices {
    suspend fun read(): String?

    /** On a new phone. False when this version of the app cannot read them; then they are left as they are. */
    suspend fun take(text: String): Boolean
}

/**
 * Two-way sync of one account. Own records are sealed with the keys of the account, and for every record the later
 * change wins. What others may see is sealed for each of them. The phone's database stays the source for the whole
 * app, so nothing here is needed to use it offline.
 */
class SyncEngine(
    private val dao: BackupDao,
    private val transaction: suspend (suspend () -> Unit) -> Unit,
    private val cloud: Cloud,
    private val files: FileStore,
    private val cursors: SyncCursors,
    private val keys: AccountKeys,
    private val cards: CardExchange,
    private val choices: Choices? = null,
    private val kept: suspend () -> Kept,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val me = Person.ME.id

    private inner class Table<T>(
        val kind: String,
        val serializer: KSerializer<T>,
        val id: (T) -> String,
        val owner: (T) -> String,
        val updatedAt: (T) -> Instant,
        val pending: (T) -> Boolean,
        val mark: (T, pending: Boolean) -> T,
        val load: suspend () -> List<T>,
        val save: suspend (List<T>) -> Unit,
    ) {
        fun synced(item: T) = mark(item, false)
        fun row(item: T): CloudRow {
            val name = keys.nameOf(kind, id(item))
            return CloudRow(name, keys.seal(kind, name, json.encodeToString(serializer, synced(item))))
        }

        /** Null for a row that was sealed with keys of before, or that somebody has changed on the server. */
        fun parse(row: CloudRow): T? = keys.open(kind, row.name, row.data)?.let { json.decodeFromString(serializer, it) }?.takeIf { owner(it) == me }
    }

    private val prayers = Table("prayers", PrayerEntry.serializer(), { it.id }, { it.ownerId }, { it.updatedAt }, { it.pendingSync }, { row, on -> row.copy(pendingSync = on) }, dao::prayers, dao::putPrayers)
    private val trips = Table("trips", Trip.serializer(), { it.id }, { it.ownerId }, { it.updatedAt }, { it.pendingSync }, { row, on -> row.copy(pendingSync = on) }, dao::trips, dao::putTrips)
    private val nafl = Table("nafl", Nafl.serializer(), { it.id }, { it.ownerId }, { it.updatedAt }, { it.pendingSync }, { row, on -> row.copy(pendingSync = on) }, dao::nafl, dao::putNafl)
    private val debts = Table("debts", QazaDebt.serializer(), { it.id }, { it.ownerId }, { it.updatedAt }, { it.pendingSync }, { row, on -> row.copy(pendingSync = on) }, dao::debts, dao::putDebts)
    private val hifz = Table("hifz", HifzPart.serializer(), { it.id }, { it.ownerId }, { it.updatedAt }, { it.pendingSync }, { row, on -> row.copy(pendingSync = on) }, dao::hifz, dao::putHifz)
    private val fasts = Table("fasts", Fast.serializer(), { it.id }, { it.ownerId }, { it.updatedAt }, { it.pendingSync }, { row, on -> row.copy(pendingSync = on) }, dao::fasts, dao::putFasts)
    private val health = Table("health", HealthDay.serializer(), { it.id }, { it.ownerId }, { it.updatedAt }, { it.pendingSync }, { row, on -> row.copy(pendingSync = on) }, dao::health, dao::putHealth)
    private val symptoms = Table("symptoms", SymptomEntry.serializer(), { it.id }, { it.ownerId }, { it.updatedAt }, { it.pendingSync }, { row, on -> row.copy(pendingSync = on) }, dao::symptoms, dao::putSymptoms)
    private val recitations = Table(
        "recitations", Recitation.serializer(), { it.id }, { it.ownerId }, { it.updatedAt }, { it.pendingSync },
        { row, on -> row.copy(pendingSync = on, fileSent = !on) }, dao::recitations, dao::putRecitations,
    )
    private val gifts = Table(
        "gifts", GiftBundle.serializer(), { it.gift.id }, { it.gift.fromId },
        { bundle -> (bundle.files.map { it.updatedAt } + bundle.gift.updatedAt).max() },
        { bundle -> bundle.gift.pendingSync || bundle.files.any { it.pendingSync } },
        { bundle, on -> GiftBundle(bundle.gift.copy(pendingSync = on), bundle.files.map { it.copy(pendingSync = on) }) },
        ::loadGifts, ::saveGifts,
    )
    private val tables = listOf(prayers, trips, nafl, debts, hifz, fasts, health, symptoms, recitations, gifts)

    /** Null while the account of a child waits for a grown-up; then nothing at all was sent. */
    suspend fun sync(): SyncReport? {
        val circle = cloud.circle()
        cards.circle(circle)
        val account = circle.me ?: throw CloudDeniedException("no profile")
        if (!account.isApproved) return null
        val people = circle.people.associateBy { it.id }
        var filesPending = false

        // Before the records, because it also says which of them are wanted.
        choices?.let { exchange(it) }

        // Pulling first lets a newer change from this person's other phone win over ours.
        for (table in listOf(prayers, trips, nafl, debts, hifz)) both(table)
        val keep = kept()
        optional(keep.fasts, fasts)
        optional(keep.health, health, symptoms)

        pull(gifts)
        push(
            gifts,
            before = { bundle ->
                // Without a title it is still being thought about; nobody should see a box yet.
                if (bundle.gift.isDraft && !bundle.gift.deleted) false else try {
                    transferPendingFiles(bundle)
                    people[bundle.gift.toId]?.let { send(bundle, account.id, it) }
                    true
                } catch (_: IOException) {
                    filesPending = true
                    false
                }
            },
        )

        settleGrants()
        pushShares(account.id, people)
        cards.received(receivedShares(account.id, people))
        cards.nudged(cloud.nudgesForMe().associate { it.sender to it.at })
        pullStubs(account.id, people)
        openUnlockedGifts(account.id, people)
        if (!downloadMissingFiles()) filesPending = true

        // Last, because audio can take minutes to upload and nothing else should wait for it.
        pull(recitations)
        val sent = push(
            recitations,
            before = { recitation ->
                try {
                    when {
                        recitation.deleted -> files.delete(recitation.id)
                        !recitation.fileSent -> files.upload(recitation.id, recitation.fileKey)
                    }
                    true
                } catch (_: IOException) {
                    filesPending = true
                    false
                }
            },
        )
        dao.recitations().filter { it.deleted }.forEach { files.removeFromPhone(it.id) }
        if (sent > 0) pushShares(account.id, people)
        return SyncReport(filesPending)
    }

    /** The first time on this phone they are brought here, and from then on kept there whenever they change. */
    private suspend fun exchange(choices: Choices) {
        val name = keys.nameOf(CHOICES, CHOICES)
        if (cursors.get(CHOICES) == 0L) {
            val there = cloud.changedSince(CHOICES, 0).lastOrNull { it.name == name }?.let { keys.open(CHOICES, name, it.data) }
            if (there != null && !choices.take(there)) return
        }
        val text = choices.read() ?: return
        val mark = text.hashCode().toLong() or NOT_ZERO
        if (cursors.get(CHOICES) == mark) return
        // The server takes no larger row, and records must not wait for that.
        if (text.toByteArray().size <= MOST_CHOICES) cloud.put(CHOICES, listOf(CloudRow(name, keys.seal(CHOICES, name, text))))
        cursors.set(CHOICES, mark)
    }

    /** After the account was made anew the server has nothing, so everything counts as not yet sent. */
    suspend fun sendAllAgain() = transaction { for (table in tables) markPending(table) }

    private suspend fun <T> markPending(table: Table<T>) = table.save(table.load().filter { table.owner(it) == me && !table.pending(it) }.map { table.mark(it, true) })

    private suspend fun <T> both(table: Table<T>) {
        pull(table)
        push(table)
    }

    /** What the owner takes out of the account again is deleted on the server and stays on the phone. */
    private suspend fun optional(wanted: Boolean, vararg some: Table<*>) {
        for (table in some) {
            val mark = "kept/${table.kind}"
            if (wanted) {
                both(table)
                cursors.set(mark, 1)
            } else if (cursors.get(mark) != 0L) {
                cloud.clear(table.kind)
                cursors.set(table.kind, 0)
                cursors.set(mark, 0)
                transaction { markPending(table) }
            }
        }
    }

    private suspend fun <T> pull(table: Table<T>) {
        // Re-reads a little of the past, because server times of parallel writes can arrive out of order.
        val rows = cloud.changedSince(table.kind, (cursors.get(table.kind) - OVERLAP_MILLIS).coerceAtLeast(0))
        if (rows.isEmpty()) return
        val incoming = rows.mapNotNull(table::parse)
        transaction { table.save(newerRows(incoming, table.load(), table.id, table.updatedAt).map(table::synced)) }
        cursors.set(table.kind, maxOf(cursors.get(table.kind), rows.maxOf { it.serverAt }))
    }

    /** Returns how many records went up. Whatever fails stays pending for the next run. */
    private suspend fun <T> push(table: Table<T>, before: suspend (T) -> Boolean = { true }): Int {
        val done = mutableMapOf<String, Instant>()
        try {
            for (some in table.load().filter { table.owner(it) == me && table.pending(it) }.chunked(BATCH)) {
                val ready = some.filter { before(it) }
                if (ready.isEmpty()) continue
                cloud.put(table.kind, ready.map(table::row))
                ready.forEach { done[table.id(it)] = table.updatedAt(it) }
            }
        } finally {
            if (done.isNotEmpty()) {
                // Also when Android ends the work early, or long uploads would start over each time.
                withContext(NonCancellable) {
                    // A record edited while it was being sent has a new time and stays pending.
                    transaction { table.save(table.load().filter { done[table.id(it)] == table.updatedAt(it) }.map(table::synced)) }
                }
            }
        }
        return done.size
    }

    /** For the one it is for: at once that there is something, and what it is behind the clock of the server. */
    private suspend fun send(bundle: GiftBundle, account: String, to: Member) {
        val gift = bundle.gift
        val stub = GiftStub(gifts.updatedAt(bundle), gift.hint, gift.wrap, gift.secret, gift.replyTo)
        // Without a key the person has not opened their account on a phone yet. It is tried again next time.
        val sealedStub = keys.sealFor(to.key, giftContext("stub", gift.id, account, to.id), json.encodeToString(GiftStub.serializer(), stub))
        val content = keys.sealFor(to.key, giftContext("gift", gift.id, account, to.id), json.encodeToString(GiftBundle.serializer(), gifts.synced(bundle)))
        if (sealedStub == null || content == null) throw IOException("No key of the recipient yet")
        cloud.putGift(CloudGift(gift.id, account, to.id, gift.unlockAt.toEpochMilli(), sealedStub, gift.deleted), if (gift.deleted) "" else content)
    }

    private fun giftContext(what: String, id: String, from: String, to: String) = "$what/$id/$from/$to"

    private suspend fun pullStubs(account: String, people: Map<String, Member>) {
        val rows = cloud.giftsForMe((cursors.get(STUBS) - OVERLAP_MILLIS).coerceAtLeast(0))
        if (rows.isEmpty()) return
        transaction {
            val known = dao.gifts().associateBy { it.id }
            dao.putGifts(
                rows.mapNotNull { row ->
                    val stub = people[row.sender]?.let { keys.openFrom(it.key, giftContext("stub", row.id, row.sender, account), row.stub) }
                        ?.let { json.decodeFromString(GiftStub.serializer(), it) } ?: return@mapNotNull null
                    val opens = Instant.ofEpochMilli(row.unlockAt)
                    val local = known[row.id]
                    when {
                        local == null && row.deleted -> null
                        local == null -> Gift(
                            id = row.id, fromId = row.sender, toId = me, title = "", message = "", link = "",
                            unlockAt = opens, updatedAt = stub.updatedAt, pendingSync = false,
                            hint = stub.hint, wrap = stub.wrap, secret = stub.secret, replyTo = stub.replyTo,
                        )
                        // The id is made up by its sender. It never touches a gift of somebody else.
                        local.fromId != row.sender || stub.updatedAt <= local.updatedAt -> null
                        // An opened gift is a memory: the sender can no longer take it away.
                        local.received && row.deleted -> null
                        // Nor can it be locked again.
                        local.received && opens > local.unlockAt -> null
                        else -> local.copy(
                            unlockAt = opens, updatedAt = stub.updatedAt, deleted = row.deleted,
                            received = false, hint = stub.hint, wrap = stub.wrap, secret = stub.secret,
                        )
                    }
                },
            )
        }
        cursors.set(STUBS, maxOf(cursors.get(STUBS), rows.maxOf { it.serverAt }))
    }

    /** Asks for every closed gift, whatever this phone's clock says: only the server's time counts, early and late. */
    private suspend fun openUnlockedGifts(account: String, people: Map<String, Member>) {
        for (gift in dao.gifts().filter { it.toId == me && !it.received && !it.deleted }) {
            val sealed = cloud.giftContent(gift.id) ?: continue
            val sender = people[gift.fromId] ?: continue
            val bundle = keys.openFrom(sender.key, giftContext("gift", gift.id, gift.fromId, account), sealed)?.let { json.decodeFromString(GiftBundle.serializer(), it) } ?: continue
            val inside = bundle.gift.copy(id = gift.id, fromId = gift.fromId, toId = me, received = true, updatedAt = gift.updatedAt, pendingSync = false)
            saveGifts(listOf(GiftBundle(inside, bundle.files.map { it.copy(giftId = gift.id, pendingSync = false) })))
        }
    }

    private suspend fun transferPendingFiles(bundle: GiftBundle) {
        for (file in bundle.files.filter { it.pendingSync }) {
            if (file.deleted || bundle.gift.deleted) files.delete(file.id) else files.upload(file.id, bundle.gift.fileKey)
        }
    }

    private suspend fun downloadMissingFiles(): Boolean {
        var complete = true
        for ((gift, giftFiles) in loadGifts()) {
            if (gift.deleted || (gift.fromId != me && !gift.received)) continue
            for (file in giftFiles.filter { !it.deleted && !it.pendingSync && !files.isOnPhone(it.id) }) {
                try {
                    files.download(gift.fromId.takeIf { it != me }, file.id, gift.fileKey)
                } catch (_: IOException) {
                    complete = false
                }
            }
        }
        return complete
    }

    private suspend fun loadGifts(): List<GiftBundle> {
        val byGift = dao.giftFiles().groupBy { it.giftId }
        return dao.gifts().map { GiftBundle(it, byGift[it.id].orEmpty()) }
    }

    private suspend fun saveGifts(bundles: List<GiftBundle>) {
        dao.putGifts(bundles.map { it.gift })
        dao.putGiftFiles(bundles.flatMap { it.files })
    }

    private fun shareContext(share: CloudShare) = "share/${share.owner}/${share.recipient}/${share.category}/${share.version}"

    /**
     * What is stopped goes first. The server hands out only the latest version, so from that moment on the part of
     * before is gone for the other person, whatever happens to this phone afterwards.
     */
    private suspend fun pushShares(account: String, people: Map<String, Member>) {
        for (out in cards.outgoing().sortedBy { it.part != null }) {
            val to = people[out.to]
            val part = out.part?.takeIf { to != null }
            val text = part?.let { json.encodeToString(SharedPart.serializer(), it) }
            val cursor = "shares/${out.to}/${out.category.name}"
            val mark = listOf(out.grant, text, to?.key, keys.publicKey).hashCode().toLong()
            if (cursors.get(cursor) == mark) continue
            val open = CloudShare(account, out.to, out.category.name, out.grant.version, out.grant.until?.toEpochMilli())
            val sealed = text?.let { keys.sealFor(to!!.key, shareContext(open), it) ?: continue }
            // The choice itself is for this person's other phones; nobody else can read it.
            putGrant(SentGrant(out.to, out.category, out.grant))
            // Somebody who has left can see nothing anyway, and the server takes nothing for them.
            if (to != null) try {
                cloud.putShare(open.copy(data = sealed))
                cards.accepted(out.to, out.category)
            } catch (_: CloudDeniedException) {
                continue // Another phone was faster, or the person left just now. The next run knows more.
            }
            cursors.set(cursor, mark)
        }
    }

    private suspend fun putGrant(choice: SentGrant) {
        val name = keys.nameOf(GRANTS, "${choice.person}/${choice.category.name}")
        cloud.put(GRANTS, listOf(CloudRow(name, keys.seal(GRANTS, name, json.encodeToString(SentGrant.serializer(), choice)))))
        cursors.set(seenPath(choice.person, choice.category), choice.grant.version.toLong())
    }

    /**
     * One person may use two phones, an old and a new one for instance. A phone that did not hear of a
     * later choice takes it over before it sends anything, so it can never share again what was stopped
     * elsewhere. If both phones chose something at the same time, stopping wins.
     */
    private suspend fun settleGrants() {
        val mine = cards.outgoing().associate { (it.to to it.category) to it.grant }
        for (row in cloud.changedSince(GRANTS, 0)) {
            val sent = try {
                keys.open(GRANTS, row.name, row.data)?.let { json.decodeFromString(SentGrant.serializer(), it) }
            } catch (_: SerializationException) {
                null // A category that this version does not know.
            } ?: continue
            val there = sent.grant
            val here = mine[sent.person to sent.category] ?: Grant()
            val seen = cursors.get(seenPath(sent.person, sent.category))
            if (there.version.toLong() == seen && here.version >= there.version) continue
            val changedHere = here.version.toLong() != seen && here.version > 0
            val settled = when {
                !changedHere -> there
                there.mode == ShareMode.OFF && there.version > seen -> there.copy(version = maxOf(there.version, here.version) + 1)
                else -> here.copy(version = maxOf(there.version, here.version) + 1)
            }
            if (settled != here) cards.settled(sent.person, sent.category, settled)
            cursors.set(seenPath(sent.person, sent.category), there.version.toLong())
        }
    }

    /** What the server does not hand out is not shared, so whatever this phone still has of it goes away. */
    private suspend fun receivedShares(account: String, people: Map<String, Member>): Map<String, Map<ShareCategory, SharedPart>> =
        cloud.sharesForMe().mapNotNull { share ->
            val sender = people[share.owner]?.takeIf { share.recipient == account } ?: return@mapNotNull null
            val category = ShareCategory.entries.firstOrNull { it.name == share.category } ?: return@mapNotNull null
            val part = try {
                share.data?.let { keys.openFrom(sender.key, shareContext(share), it) }?.let { json.decodeFromString(SharedPart.serializer(), it) }
            } catch (_: SerializationException) {
                null // Written by a newer version of the app.
            } ?: return@mapNotNull null
            Triple(share.owner, category, part)
        }.groupBy { it.first }.mapValues { (_, all) -> all.associate { it.second to it.third } }

    private fun seenPath(person: String, category: ShareCategory) = "$GRANTS/$person/${category.name}/seen"

    private companion object {
        const val OVERLAP_MILLIS = 120_000L
        const val BATCH = 200
        private const val CHOICES = "choices"
        private const val NOT_ZERO = 1L shl 40
        private const val MOST_CHOICES = 150_000
        const val GRANTS = "grants"
        const val STUBS = "stubs"
    }
}
