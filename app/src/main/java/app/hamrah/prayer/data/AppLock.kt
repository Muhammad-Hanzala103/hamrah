// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import android.content.Context
import app.hamrah.prayer.secure.FingerSeal
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Clock
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

data class LockState(val enabled: Boolean, val locked: Boolean, val biometric: Boolean, val afterSeconds: Int = 30)

/** Slows down guessing: the first wrong entries are free, then each one doubles the wait. */
object PinGuard {
    const val PIN_LENGTH = 4
    private const val FREE_TRIES = 5
    private const val LONGEST_WAIT_SECONDS = 3600L

    fun waitSeconds(wrongTries: Int): Long =
        if (wrongTries < FREE_TRIES) 0 else minOf(30L shl minOf(wrongTries - FREE_TRIES, 10), LONGEST_WAIT_SECONDS)

    fun hash(pin: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pin.toCharArray(), salt, 120_000, 256)).encoded
}

/** The app's own PIN, so that knowing the phone's code is not enough to read the app. */
class AppLock(context: Context, private val clock: Clock, suffix: String = "", private val finger: FingerSeal) {
    private val store = context.getSharedPreferences("app_lock$suffix", Context.MODE_PRIVATE)
    private val enabled get() = store.contains(HASH)
    private val mutableState = MutableStateFlow(
        LockState(enabled, enabled, biometric = store.contains(FINGER), afterSeconds = store.getInt(AFTER, 30)),
    )
    val state: StateFlow<LockState> = mutableState.asStateFlow()

    /** Seconds until the next try is accepted. */
    fun waitSeconds(): Long {
        val left = store.getLong(BLOCKED_UNTIL, 0) - clock.millis()
        // A clock that was set back must not lock the owner out for longer than the wait itself.
        return (left / 1000 + 1).takeIf { left > 0 }?.coerceAtMost(PinGuard.waitSeconds(store.getInt(TRIES, 0))) ?: 0
    }

    suspend fun unlock(pin: String): Boolean = withContext(Dispatchers.Default) {
        if (waitSeconds() > 0) return@withContext false
        val salt = store.getString(SALT, null)?.let(Base64.getDecoder()::decode) ?: return@withContext false
        val expected = store.getString(HASH, null)?.let(Base64.getDecoder()::decode) ?: return@withContext false
        val right = MessageDigest.isEqual(PinGuard.hash(pin, salt), expected)
        if (right) {
            opened()
        } else {
            val tries = store.getInt(TRIES, 0) + 1
            store.edit().putInt(TRIES, tries)
                .putLong(BLOCKED_UNTIL, clock.millis() + PinGuard.waitSeconds(tries) * 1000).apply()
        }
        right
    }

    private fun opened() {
        store.edit().remove(TRIES).remove(BLOCKED_UNTIL).apply()
        mutableState.update { it.copy(locked = false) }
    }

    suspend fun setPin(pin: String) = withContext(Dispatchers.Default) {
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val encoder = Base64.getEncoder()
        store.edit().putString(SALT, encoder.encodeToString(salt))
            .putString(HASH, encoder.encodeToString(PinGuard.hash(pin, salt)))
            .remove(TRIES).remove(BLOCKED_UNTIL).apply()
        mutableState.update { it.copy(enabled = true, locked = false) }
    }

    /** For the prompt that turns the fingerprint on; call [setFinger] with what it returns. */
    fun cipherForNewFinger(): Cipher? = finger.toSeal()

    fun setFinger(cipher: Cipher) {
        val token = ByteArray(32).also(SecureRandom()::nextBytes)
        val sealed = finger.seal(cipher, token) ?: return
        store.edit().putString(FINGER, sealed).putString(TOKEN, digest(token)).apply()
        mutableState.update { it.copy(biometric = true) }
    }

    fun removeFinger() {
        finger.delete()
        store.edit().remove(FINGER).remove(TOKEN).apply()
        mutableState.update { it.copy(biometric = false) }
    }

    /** Null when only the PIN works any more, for instance because a finger was added to the phone. */
    fun cipherForFinger(): Cipher? {
        val sealed = store.getString(FINGER, null) ?: return null
        return finger.toOpen(sealed) ?: run {
            removeFinger()
            null
        }
    }

    fun unlock(cipher: Cipher) {
        val token = store.getString(FINGER, null)?.let { finger.open(cipher, it) } ?: return
        if (digest(token) == store.getString(TOKEN, null)) opened()
    }

    private fun digest(token: ByteArray) = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(token))

    /** How long the app may be left before it asks again. */
    fun setAfterSeconds(seconds: Int) {
        store.edit().putInt(AFTER, seconds).apply()
        mutableState.update { it.copy(afterSeconds = seconds) }
    }

    fun remove() {
        finger.delete()
        store.edit().clear().apply()
        mutableState.value = LockState(enabled = false, locked = false, biometric = false)
    }

    fun lock() = mutableState.update { it.copy(locked = it.enabled) }

    private companion object {
        const val SALT = "salt"
        const val HASH = "hash"
        const val TRIES = "tries"
        const val BLOCKED_UNTIL = "blocked_until"
        const val FINGER = "finger"
        const val TOKEN = "finger_token"
        const val AFTER = "after_seconds"
    }
}
