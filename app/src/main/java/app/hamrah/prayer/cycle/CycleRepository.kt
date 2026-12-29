// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.cycle

import app.hamrah.prayer.data.Fast
import app.hamrah.prayer.data.FastKind
import app.hamrah.prayer.data.Pauses
import app.hamrah.prayer.secure.PrivateVault
import app.hamrah.prayer.secure.RecordCipher
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** What the private area may ask of the rest of the app, and nothing more. */
interface CycleSurroundings {
    /** Days of Ramadan between the two dates whose sunset has passed. */
    suspend fun fastDays(from: LocalDate, to: LocalDate): List<FastDay>
    suspend fun fasts(): List<Fast>
    suspend fun recordMissedFast(date: LocalDate)
    suspend fun removeFast(fast: Fast)
    suspend fun stopSharing()

    /** Called after every change; passes details on only if she allowed exactly that. */
    suspend fun share(data: CycleData) = Unit

    /** Something changed that the sealed recovery copy does not have yet. */
    fun changed() = Unit

    /** The moment to seal a new recovery copy, if she wants one: later the area is closed again. */
    suspend fun keepCopy(data: CycleData) = Unit
}

/** Which fasts to enter and which to take back, so that running it twice changes nothing. */
data class FastChanges(val add: Set<LocalDate>, val remove: Set<LocalDate>, val entered: Set<LocalDate>)

fun fastChanges(owed: Set<LocalDate>, entered: Set<LocalDate>, recorded: Map<LocalDate, FastKind>): FastChanges {
    val add = owed.filterTo(mutableSetOf()) { it !in recorded }
    // Only what the app itself entered, and only while it still says what the app wrote.
    val remove = entered.filterTo(mutableSetOf()) { it !in owed && recorded[it] == FastKind.MISSED }
    return FastChanges(add, remove, add + entered.filter { it in owed && recorded[it] == FastKind.MISSED })
}

/**
 * The private records of the owner. They are in memory only while the area is open; on the phone they exist
 * only encrypted. Nothing here reaches the cloud, the general backup, reports or the assistant.
 */
class CycleRepository(
    private val dao: PrivateDao,
    private val vault: PrivateVault,
    private val around: CycleSurroundings,
    private val savePauses: suspend (Pauses) -> Unit,
    private val clock: Clock,
    private val zoneNow: () -> ZoneId,
) {
    private val zone get() = zoneNow()
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()
    private val mutableData = MutableStateFlow<CycleData?>(null)
    private var before: CycleData? = null

    /** Null while the area is locked. */
    val data: StateFlow<CycleData?> = mutableData.asStateFlow()

    /** Records that this key could not open. They are kept and counted, never dropped. */
    var unreadable = 0
        private set

    /** Reads everything after the area was opened. */
    suspend fun open() = lock.withLock {
        val cipher = vault.cipher() ?: return@withLock
        val rows = dao.all()
        val items = rows.mapNotNull { row -> parse(cipher, row) }
        unreadable = rows.size - items.size
        mutableData.value = CycleData.of(items)
        settle(cipher)
    }

    /** Everything readable leaves the memory. */
    fun close() {
        vault.lock()
        mutableData.value = null
        before = null
    }

    suspend fun change(edit: (CycleData) -> CycleData) = lock.withLock {
        val cipher = vault.cipher() ?: return@withLock
        val old = data.value ?: return@withLock
        val new = edit(old)
        if (new == old) return@withLock
        store(cipher, old, new)
        before = old
        settle(cipher)
    }

    /** Days of Ramadan that only partly fell into a pause: whether the fast was missed is for her to say. */
    suspend fun fastQuestions(): List<LocalDate> {
        val current = data.value ?: return emptyList()
        val from = current.worship.minOfOrNull { it.from }?.atZone(zone)?.toLocalDate() ?: return emptyList()
        val recorded = around.fasts().mapNotNull { it.date }.toSet()
        return CycleRules.fastsToAsk(current, around.fastDays(from, clock.instant().atZone(zone).toLocalDate())).filter { it !in recorded }
    }

    /** Takes the last change back. False when there is none. */
    suspend fun undo(): Boolean = lock.withLock {
        val cipher = vault.cipher() ?: return@withLock false
        val target = before ?: return@withLock false
        store(cipher, data.value ?: return@withLock false, target)
        before = null
        settle(cipher)
        true
    }

    /**
     * Deletes the records, their key, the reminders, the pause and everything shared. Prayers and
     * fasts stay, because they are records of worship; [alsoFasts] takes back those entered here.
     */
    suspend fun deleteEverything(alsoFasts: Boolean) = lock.withLock {
        val entered = data.value?.extras?.enteredFasts.orEmpty()
        around.stopSharing()
        if (alsoFasts) around.fasts().filter { it.date in entered && it.kind == FastKind.MISSED }.forEach { around.removeFast(it) }
        dao.clear()
        savePauses(Pauses())
        vault.erase()
        mutableData.value = null
        before = null
    }

    /** What this phone holds together with a backup. Where both have a record, the later change stays. */
    suspend fun restore(backup: CycleBackup): Int = add(backup.data())

    /** Entries of [new] join the present ones; returns how many did not fit in. */
    suspend fun add(new: CycleData): Int {
        var skipped = 0
        change { current ->
            val (merged, left) = merge(current, new, clock.instant())
            skipped = left
            merged
        }
        return skipped
    }

    private suspend fun store(cipher: RecordCipher, old: CycleData, new: CycleData) {
        val had = old.items()
        val has = new.items()
        val rows = has.filter { (name, item) -> had[name] != item }.map { (name, item) ->
            val id = cipher.disguise(name)
            PrivateRecord(id, cipher.seal(id, json.encodeToString(PrivateItem.serializer(), item).toByteArray()))
        }
        dao.change(rows, (had.keys - has.keys).map(cipher::disguise))
        around.changed()
        mutableData.value = new
    }

    private fun parse(cipher: RecordCipher, row: PrivateRecord): PrivateItem? = try {
        cipher.open(row.id, row.sealed)?.let { json.decodeFromString(PrivateItem.serializer(), it.decodeToString()) }
    } catch (_: SerializationException) {
        null // Written by a newer version of the app.
    }

    /** Brings the fasts and the silent part, pauses and reminders, in line with the records. */
    private suspend fun settle(cipher: RecordCipher) {
        val current = data.value ?: return
        val now = clock.instant()
        val from = (current.worship.map { it.from.atZone(zone).toLocalDate() } + current.extras.enteredFasts).minOrNull()
        if (from != null) {
            val days = around.fastDays(from, now.atZone(zone).toLocalDate())
            val fasts = around.fasts().filter { it.date != null }
            val changes = fastChanges(
                CycleRules.owedFasts(current, days), current.extras.enteredFasts, fasts.associate { it.date!! to it.kind },
            )
            changes.add.forEach { around.recordMissedFast(it) }
            fasts.filter { it.date in changes.remove }.forEach { around.removeFast(it) }
            if (changes.entered != current.extras.enteredFasts) {
                store(cipher, current, current.copy(extras = current.extras.copy(enteredFasts = changes.entered, updatedAt = now)))
            }
        }
        savePauses(CycleRules.pauses(data.value ?: current, now, zone))
        around.share(data.value ?: current)
        around.keepCopy(data.value ?: current)
    }

    /** After she changed what may be shared. */
    suspend fun shareNow() = lock.withLock { data.value?.let { around.share(it) } }

    companion object {
        fun newId(): String = UUID.randomUUID().toString()
    }
}

/** Entries of [new] join [current]; those that would overlap another one are left out and counted. */
fun merge(current: CycleData, new: CycleData, now: Instant): Pair<CycleData, Int> {
    val known = current.items()
    val fresh = new.items().filter { (name, item) -> known[name]?.let { item.updatedAt > it.updatedAt } ?: true }
    var bleeds = current.bleeds
    val refused = mutableSetOf<String>()
    for (entry in fresh.values.filterIsInstance<Bleed>().sortedBy { it.start }) {
        if (CycleRules.check(entry, bleeds, now) == null) bleeds = bleeds.filter { it.id != entry.id } + entry
        else refused += entry.id
    }
    val rest = fresh.filterValues { it !is Bleed && !(it is WorshipSpan && it.bleedId in refused) }
    val others = (known + rest).values.filterNot { it is Bleed }
    return CycleData.of(bleeds + others) to refused.size
}
