// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.secure

import app.hamrah.prayer.core.Native
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.ProviderException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val NONCE_BYTES = 12
private const val TAG_BITS = 128
private const val STORE = "AndroidKeyStore"

/** Encrypts single records with AES-256-GCM; the record id is bound in, so rows cannot be swapped. See core/src/crypto.rs. */
class RecordCipher(private val key: ByteArray) {
    fun seal(recordId: String, plain: ByteArray): String =
        Base64.getEncoder().encodeToString(checkNotNull(Native.seal(key, recordId.toByteArray(), plain)) { "No sealing with this key" })

    /** Null when the record was sealed with another key or was tampered with. */
    fun open(recordId: String, sealed: String): ByteArray? = try {
        Native.open(key, recordId.toByteArray(), Base64.getDecoder().decode(sealed))
    } catch (_: IllegalArgumentException) {
        null
    }

    /** A stable name for [recordId] that says nothing to anyone without the key. */
    fun disguise(recordId: String): String = checkNotNull(Native.disguise(key, recordId.toByteArray())).joinToString("") { "%02x".format(it) }
}

/** Argon2id: every guess costs this much memory and time, also on a fast computer. */
data class KdfCost(val memoryKb: Int = 32 * 1024, val passes: Int = 3)

object PinKdf {
    fun derive(pin: String, salt: ByteArray, cost: KdfCost): ByteArray =
        checkNotNull(Native.stretch(pin.toByteArray(), salt, cost.memoryKb, cost.passes)) { "The phone has no memory left for the key" }
}

/** A key that cannot leave this phone, so that copied files are useless elsewhere. */
interface DeviceKey {
    fun seal(plain: ByteArray): ByteArray

    /** Null for data of another phone or key. */
    fun open(sealed: ByteArray): ByteArray?
    fun delete()
}

class KeystoreKey(private val alias: String) : DeviceKey {
    override fun seal(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, load() ?: create()) }
        return cipher.iv + cipher.doFinal(plain)
    }

    override fun open(sealed: ByteArray): ByteArray? = try {
        load()?.takeIf { sealed.size > NONCE_BYTES }?.let { key ->
            Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, sealed, 0, NONCE_BYTES))
                doFinal(sealed, NONCE_BYTES, sealed.size - NONCE_BYTES)
            }
        }
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: ProviderException) {
        null // How some phones report a key that their chip no longer has.
    }

    override fun delete() = KeyStore.getInstance(STORE).run {
        load(null)
        deleteEntry(alias)
    }

    private fun load(): SecretKey? = KeyStore.getInstance(STORE).run {
        load(null)
        getKey(alias, null) as? SecretKey
    }

    private fun create(): SecretKey = generate(alias) {}
}

/**
 * A key that Android releases only after a fingerprint, and that dies when somebody adds another
 * finger to the phone. Android accepts any finger registered on the phone, not only the owner's.
 */
interface FingerKey {
    /** Null when the phone has no suitable fingerprint. */
    fun toSeal(): Cipher?

    /** Null when the key is gone, for instance because a finger was added. */
    fun toOpen(nonce: ByteArray): Cipher?
    fun delete()
}

class KeystoreFingerKey(private val alias: String) : FingerKey {
    override fun toSeal(): Cipher? = try {
        delete()
        val key = generate(alias) {
            setUserAuthenticationRequired(true)
            setInvalidatedByBiometricEnrollment(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
            }
        }
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
    } catch (_: GeneralSecurityException) {
        null
    }

    override fun toOpen(nonce: ByteArray): Cipher? = try {
        val store = KeyStore.getInstance(STORE).apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { key ->
            Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce)) }
        }
    } catch (_: KeyPermanentlyInvalidatedException) {
        delete()
        null
    } catch (_: GeneralSecurityException) {
        null
    }

    override fun delete() = KeyStore.getInstance(STORE).run {
        load(null)
        deleteEntry(alias)
    }
}

private fun generate(alias: String, more: KeyGenParameterSpec.Builder.() -> Unit): SecretKey =
    KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
        init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).apply(more).build(),
        )
        generateKey()
    }

/** Something small that only a fingerprint gives back. Shared by the app lock and the private area. */
class FingerSeal(private val key: FingerKey) {
    fun toSeal(): Cipher? = key.toSeal()

    /** [cipher] was released by the fingerprint. */
    fun seal(cipher: Cipher, secret: ByteArray): String? = try {
        Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(secret))
    } catch (_: GeneralSecurityException) {
        null
    }

    fun toOpen(sealed: String): Cipher? = key.toOpen(Base64.getDecoder().decode(sealed).copyOf(NONCE_BYTES))

    fun open(cipher: Cipher, sealed: String): ByteArray? = try {
        val bytes = Base64.getDecoder().decode(sealed)
        cipher.doFinal(bytes, NONCE_BYTES, bytes.size - NONCE_BYTES)
    } catch (_: GeneralSecurityException) {
        null
    }

    fun delete() = key.delete()
}

internal fun sameBytes(a: ByteArray, b: ByteArray) = MessageDigest.isEqual(a, b)