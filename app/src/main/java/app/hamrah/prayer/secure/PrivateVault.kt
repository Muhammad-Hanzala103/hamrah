// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.secure

import app.hamrah.prayer.data.PinGuard
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import java.time.Clock
import java.util.Base64
import javax.crypto.Cipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** [DAMAGED] keeps everything as it is: nothing is ever erased because it could not be read. */
enum class VaultState { NEW, LOCKED, OPEN, DAMAGED }

enum class PinResult { RIGHT, WRONG, WAIT }

/**
 * The lock of the private area. A random key encrypts the records. It is stored twice: sealed with
 * the PIN, stretched by Argon2, and if wanted sealed with the fingerprint. The first is sealed again
 * with a key of this phone. The key itself exists only in memory, while the area is open.
 *
 * Neither a Google account nor the phone's own code opens it, and there is no way around the PIN.
 */
class PrivateVault(
    private val file: File,
    private val device: DeviceKey,
    private val finger: FingerSeal,
    private val clock: Clock,
    private val cost: KdfCost = KdfCost(),
) {
    @Serializable
    private data class Stored(
        val version: Int = 1,
        val salt: String,
        val memoryKb: Int,
        val passes: Int,
        val byPin: String,
        val byFinger: String? = null,
        val tries: Int = 0,
        val blockedUntil: Long = 0,
        val idleMinutes: Int = 3,
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val writing = Mutex()
    private var stored: Stored? = null
    private var key: ByteArray? = null
    private val mutableState = MutableStateFlow(read())
    private val mutableFinger = MutableStateFlow(stored?.byFinger != null)

    val state: StateFlow<VaultState> = mutableState.asStateFlow()

    /** Whether a fingerprint may open it at the moment. */
    val hasFinger: StateFlow<Boolean> = mutableFinger.asStateFlow()

    /** Null while locked. */
    fun cipher(): RecordCipher? = key?.let(::RecordCipher)

    val idleMinutes: Int get() = stored?.idleMinutes ?: 3

    suspend fun setIdleMinutes(minutes: Int) = writing.withLock { stored?.let { write(it.copy(idleMinutes = minutes)) } }

    /** Seconds until the next PIN is accepted, also after a restart. */
    fun waitSeconds(): Long {
        val current = stored ?: return 0
        val left = current.blockedUntil - clock.millis()
        // A clock that was set back must not lock the owner out for longer than the wait itself.
        return if (left <= 0) 0 else minOf(left / 1000 + 1, PinGuard.waitSeconds(current.tries))
    }

    suspend fun create(pin: String): Boolean = writing.withLock {
        if (state.value != VaultState.NEW || !isAcceptable(pin)) return@withLock false
        val new = ByteArray(32).also(SecureRandom()::nextBytes)
        write(withPin(pin, new))
        key = new
        mutableState.value = VaultState.OPEN
        true
    }

    suspend fun unlock(pin: String): PinResult = writing.withLock {
        val (result, opened) = tryPin(pin)
        if (opened != null) {
            key = opened
            mutableState.value = VaultState.OPEN
        }
        result
    }

    /** Asks for the PIN once more before something that cannot be undone. */
    suspend fun confirm(pin: String): PinResult = writing.withLock { tryPin(pin).first }

    suspend fun changePin(old: String, new: String): PinResult = writing.withLock {
        if (!isAcceptable(new)) return@withLock PinResult.WRONG
        val (result, opened) = tryPin(old)
        if (opened != null) {
            val before = stored
            write(withPin(new, opened).copy(byFinger = before?.byFinger, idleMinutes = before?.idleMinutes ?: 3))
        }
        result
    }

    /** For the fingerprint prompt that turns the fingerprint on; only while open. */
    fun cipherForNewFinger(): Cipher? = if (key == null) null else finger.toSeal()

    suspend fun setFinger(cipher: Cipher): Boolean = writing.withLock {
        val opened = key ?: return@withLock false
        val sealed = withContext(Dispatchers.Default) { finger.seal(cipher, opened) } ?: return@withLock false
        write((stored ?: return@withLock false).copy(byFinger = sealed))
        mutableFinger.value = true
        true
    }

    suspend fun removeFinger() = writing.withLock {
        finger.delete()
        stored?.let { write(it.copy(byFinger = null)) }
        mutableFinger.value = false
    }

    /**
     * For the fingerprint prompt that opens the area. Null when only the PIN works any more, for
     * instance because a finger was added to the phone; then the owner can turn it on again inside.
     */
    suspend fun cipherForFinger(): Cipher? {
        val sealed = stored?.byFinger ?: return null
        return finger.toOpen(sealed) ?: run {
            removeFinger()
            null
        }
    }

    fun unlock(cipher: Cipher): Boolean {
        val opened = stored?.byFinger?.let { finger.open(cipher, it) } ?: return false
        key = opened
        mutableState.value = VaultState.OPEN
        return true
    }

    fun lock() {
        key?.fill(0)
        key = null
        mutableState.value = read()
    }

    /** Afterwards nobody can read what was encrypted, whoever has the files. */
    suspend fun erase() = writing.withLock {
        withContext(Dispatchers.IO) { file.delete() }
        device.delete()
        finger.delete()
        stored = null
        key?.fill(0)
        key = null
        mutableFinger.value = false
        mutableState.value = VaultState.NEW
    }

    private suspend fun tryPin(pin: String): Pair<PinResult, ByteArray?> {
        val current = stored ?: return PinResult.WRONG to null
        if (waitSeconds() > 0) return PinResult.WAIT to null
        val opened = withContext(Dispatchers.Default) {
            val kek = PinKdf.derive(pin, decode(current.salt), KdfCost(current.memoryKb, current.passes))
            device.open(decode(current.byPin))?.let { RecordCipher(kek).open(PIN_LABEL, it.decodeToString()) }
        }
        if (opened == null) {
            val tries = current.tries + 1
            write(current.copy(tries = tries, blockedUntil = clock.millis() + PinGuard.waitSeconds(tries) * 1000))
            return PinResult.WRONG to null
        }
        if (current.tries > 0) write(current.copy(tries = 0, blockedUntil = 0))
        return PinResult.RIGHT to opened
    }

    private suspend fun withPin(pin: String, secret: ByteArray): Stored = withContext(Dispatchers.Default) {
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val sealed = RecordCipher(PinKdf.derive(pin, salt, cost)).seal(PIN_LABEL, secret)
        Stored(
            salt = encode(salt), memoryKb = cost.memoryKb, passes = cost.passes,
            byPin = encode(device.seal(sealed.toByteArray())),
        )
    }

    private fun read(): VaultState = try {
        stored = if (file.exists()) json.decodeFromString(Stored.serializer(), file.readText()) else null
        if (stored == null) VaultState.NEW else VaultState.LOCKED
    } catch (_: IOException) {
        VaultState.DAMAGED
    } catch (_: IllegalArgumentException) {
        VaultState.DAMAGED
    }

    private suspend fun write(new: Stored) {
        withContext(Dispatchers.IO) {
            val temporary = File(file.path + ".tmp")
            temporary.writeText(json.encodeToString(Stored.serializer(), new))
            if (!temporary.renameTo(file)) throw IOException("Could not store the lock")
        }
        stored = new
    }

    companion object {
        const val PIN_LENGTH = 6
        private const val PIN_LABEL = "pin"

        fun isAcceptable(pin: String): Boolean = pin.length == PIN_LENGTH && pin.all { it in '0'..'9' }

        /** One of the few that everybody tries first. She is told, and may still take it. */
        fun isWeak(pin: String): Boolean {
            val steps = pin.zipWithNext { a, b -> b - a }.toSet()
            return steps.size <= 1 && steps.singleOrNull() in listOf(-1, 0, 1)
        }

        private fun encode(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
        private fun decode(text: String) = Base64.getDecoder().decode(text)
    }
}