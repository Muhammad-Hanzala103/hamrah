// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.secure

import app.hamrah.prayer.core.Native
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * The keys of one account. All of them come from one secret that is made on the first phone. A second phone
 * gets it from the Drive of its owner, if they allow it, or by the recovery code. It is never sent to the server. The server only ever holds what was sealed with them, so not even whoever
 * runs it can read a record.
 */
class AccountKeys private constructor(private val secret: ByteArray) {
    private val records = expand("hamrah records 1")
    private val cipher = RecordCipher(records)
    private val letters = expand("hamrah letters 1")

    /** What others seal their letters to this account with. */
    val publicKey: String = Base64.getEncoder().encodeToString(checkNotNull(Native.publicKey(letters)))

    private fun expand(label: String) = checkNotNull(Native.expand(secret, label.toByteArray()))

    /** The name of a record on the server. It would otherwise tell which prayer of which day was entered. */
    fun nameOf(kind: String, id: String): String = cipher.disguise("$kind/$id")

    fun seal(kind: String, name: String, text: String): String = cipher.seal("$kind/$name", text.toByteArray())
    fun open(kind: String, name: String, sealed: String): String? = cipher.open("$kind/$name", sealed)?.decodeToString()

    /** For one other account only. [context] says what it is; it has to be the same when it is opened. Null for a key that is none. */
    fun sealFor(recipientKey: String, context: String, text: String): String? =
        keyOf(recipientKey)?.let { Native.sealFor(letters, it, context.toByteArray(), text.toByteArray()) }?.let(Base64.getEncoder()::encodeToString)

    /** Null when it is not from the owner of [senderKey], not for this account, or not what it claims to be. */
    fun openFrom(senderKey: String, context: String, sealed: String): String? {
        val sender = keyOf(senderKey) ?: return null
        val bytes = try {
            Base64.getDecoder().decode(sealed)
        } catch (_: IllegalArgumentException) {
            return null
        }
        return Native.openFrom(letters, sender, context.toByteArray(), bytes)?.decodeToString()
    }

    private fun keyOf(text: String): ByteArray? = try {
        Base64.getDecoder().decode(text).takeIf { it.size == 32 }
    } catch (_: IllegalArgumentException) {
        null
    }

    /** Seven groups of four signs. The last ones notice a mistake in typing. */
    val code: String
        get() {
            val bits = (secret + check(secret)).joinToString("") { (it.toInt() and 0xFF).toString(2).padStart(8, '0') }.take(CODE_SIGNS * 5)
            return bits.chunked(5).map { SIGNS[it.toInt(2)] }.joinToString("").chunked(4).joinToString("-")
        }

    internal fun toBytes() = secret.copyOf()

    companion object {
        private const val SECRET_BYTES = 16
        private const val CODE_SIGNS = 28

        /** Without I, L, O and U, which are easily taken for others. */
        private const val SIGNS = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

        private fun check(secret: ByteArray) = MessageDigest.getInstance("SHA-256").digest(secret).copyOf(2)

        fun create() = AccountKeys(ByteArray(SECRET_BYTES).also(SecureRandom()::nextBytes))

        internal fun of(secret: ByteArray) = secret.takeIf { it.size == SECRET_BYTES }?.let(::AccountKeys)

        /** Null when it is not a recovery code, or has a mistake in it. */
        fun parse(code: String): AccountKeys? {
            val signs = code.uppercase().filter(Char::isLetterOrDigit).replace('O', '0').replace('I', '1').replace('L', '1')
            if (signs.length != CODE_SIGNS || signs.any { it !in SIGNS }) return null
            val bits = signs.map { SIGNS.indexOf(it).toString(2).padStart(5, '0') }.joinToString("")
            val secret = ByteArray(SECRET_BYTES) { bits.substring(it * 8, it * 8 + 8).toInt(2).toByte() }
            return AccountKeys(secret).takeIf { it.code.replace("-", "") == signs }
        }
    }
}

/** Keeps the secret of the account on this phone, sealed with a key that cannot leave it. */
class AccountKeyStore(private val file: File, private val key: DeviceKey) {
    @Volatile
    private var loaded: AccountKeys? = null

    fun load(): AccountKeys? = loaded ?: file.takeIf { it.exists() }?.let { key.open(it.readBytes()) }?.let(AccountKeys::of)?.also { loaded = it }

    fun save(keys: AccountKeys) {
        file.writeBytes(key.seal(keys.toBytes()))
        loaded = keys
    }

    fun forget() {
        file.delete()
        loaded = null
    }
}
