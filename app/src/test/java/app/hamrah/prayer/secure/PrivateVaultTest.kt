// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.secure

import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

internal class TestClock(var now: Instant) : Clock() {
    override fun instant() = now
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId) = this
}

/** Stands in for the key store of one phone. */
internal class TestDeviceKey(private val secret: Byte = 1) : DeviceKey {
    var deleted = false
    private val cipher = RecordCipher(ByteArray(32) { secret })
    override fun seal(plain: ByteArray) = cipher.seal("phone", plain).toByteArray()
    override fun open(sealed: ByteArray) = if (deleted) null else cipher.open("phone", sealed.decodeToString())
    override fun delete() { deleted = true }
}

/** Null keys mean: no fingerprint, or one that was added later. */
internal class TestFingerKey : FingerKey {
    private var key: SecretKeySpec? = null
    var available = true

    /** Somebody registers another finger. */
    fun enrollAnother() { key = null }

    override fun toSeal(): Cipher? {
        if (!available) return null
        key = SecretKeySpec(ByteArray(32) { 7 }, "AES")
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
    }

    override fun toOpen(nonce: ByteArray): Cipher? = key?.let {
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, it, GCMParameterSpec(128, nonce)) }
    }

    override fun delete() { key = null }
}

class PrivateVaultTest {
    @get:Rule val folder = TemporaryFolder()
    private val clock = TestClock(Instant.parse("2027-01-01T00:00:00Z"))
    private val device = TestDeviceKey()
    private val finger = TestFingerKey()
    private val file by lazy { File(folder.root, "vault.json") }
    private val cheap = KdfCost(memoryKb = 64, passes = 1)
    private val pin = "482915"

    private fun vault(device: DeviceKey = this.device) = PrivateVault(file, device, FingerSeal(finger), clock, cheap)

    /** Reference vector of the Argon2 authors: argon2id, v 1.3, 64 MiB, two passes. */
    @Test
    fun `argon2 matches the reference implementation`() = assertEquals(
        "09316115d5cf24ed5a15a31a3ba326e5cf32edc24702987c02b6566f61913cf7",
        PinKdf.derive("password", "somesalt".toByteArray(), KdfCost(64 * 1024, 2)).joinToString("") { "%02x".format(it) },
    )

    @Test
    fun `there is no preset pin and only six digits are one`() = runTest {
        val vault = vault()
        assertEquals(VaultState.NEW, vault.state.value)
        assertEquals(PinResult.WRONG, vault.unlock("000000"))
        for (easy in listOf("12345", "1234567", "12345a", "")) assertFalse(easy, vault.create(easy))
        for (easy in listOf("000000", "123456", "654321")) assertTrue("she is warned about $easy", PrivateVault.isWeak(easy))
        assertFalse(PrivateVault.isWeak(pin))
        assertTrue(vault.create(pin))
        assertFalse("a second PIN must not replace the first", vault.create("739164"))
    }

    @Test
    fun `it is closed after every start and the file holds neither pin nor key`() = runTest {
        val first = vault().apply { create(pin) }
        val sealed = first.cipher()!!.seal("id", "secret".toByteArray())
        assertFalse(file.readText().contains(pin))
        val second = vault()
        assertEquals(VaultState.LOCKED, second.state.value)
        assertNull(second.cipher())
        assertEquals(PinResult.RIGHT, second.unlock(pin))
        assertEquals("secret", second.cipher()!!.open("id", sealed)!!.decodeToString())
        second.lock()
        assertNull(second.cipher())
    }

    @Test
    fun `wrong pins have to wait, also after a restart`() = runTest {
        vault().create(pin)
        val vault = vault()
        var tries = 0
        while (vault.waitSeconds() == 0L) {
            assertEquals(PinResult.WRONG, vault.unlock("111112"))
            assertTrue("no limit after ${++tries} tries", tries < 20)
        }
        assertEquals(PinResult.WAIT, vault.unlock(pin))
        val restarted = vault()
        assertEquals(PinResult.WAIT, restarted.unlock(pin))
        assertEquals(PinResult.WAIT, restarted.confirm(pin))
        clock.now = clock.now.plusSeconds(restarted.waitSeconds())
        assertEquals(PinResult.RIGHT, restarted.unlock(pin))
        assertEquals(0, restarted.waitSeconds())
    }

    @Test
    fun `turning the clock back does not lock the owner out`() = runTest {
        val vault = vault().apply { create(pin); lock() }
        while (vault.waitSeconds() == 0L) vault.unlock("111112")
        val wait = vault.waitSeconds()
        clock.now = clock.now.minusSeconds(1_000_000)
        assertTrue(vault.waitSeconds() <= wait)
    }

    @Test
    fun `changing the pin keeps the records and ends the old pin`() = runTest {
        val vault = vault().apply { create(pin) }
        val sealed = vault.cipher()!!.seal("id", "kept".toByteArray())
        assertEquals(PinResult.WRONG, vault.changePin("111112", "739164"))
        assertEquals(PinResult.WRONG, vault.changePin(pin, "11111"))
        assertEquals(PinResult.RIGHT, vault.changePin(pin, "739164"))
        val again = vault()
        assertEquals(PinResult.WRONG, again.unlock(pin))
        assertEquals(PinResult.RIGHT, again.unlock("739164"))
        assertEquals("kept", again.cipher()!!.open("id", sealed)!!.decodeToString())
    }

    @Test
    fun `files copied to another phone do not open`() = runTest {
        vault().create(pin)
        assertEquals(PinResult.WRONG, vault(TestDeviceKey(secret = 2)).unlock(pin))
    }

    @Test
    fun `a fingerprint opens it only while the fingerprints stay the same`() = runTest {
        val vault = vault().apply { create(pin) }
        assertTrue(vault.setFinger(vault.cipherForNewFinger()!!))
        vault.lock()
        assertTrue(vault.unlock(vault.cipherForFinger()!!))
        vault.lock()

        finger.enrollAnother()
        assertNull(vault.cipherForFinger())
        assertFalse(vault.hasFinger.value)
        assertEquals(VaultState.LOCKED, vault.state.value)
        assertNull("only after the PIN may it be turned on again", vault.cipherForNewFinger())
        assertEquals(PinResult.RIGHT, vault.unlock(pin))
        assertNotNull(vault.cipherForNewFinger())
    }

    @Test
    fun `a phone without a fingerprint keeps the pin`() = runTest {
        finger.available = false
        val vault = vault().apply { create(pin) }
        assertNull(vault.cipherForNewFinger())
        assertFalse(vault.hasFinger.value)
        vault.lock()
        assertEquals(PinResult.RIGHT, vault.unlock(pin))
    }

    @Test
    fun `a prompt that failed or was cancelled opens nothing`() = runTest {
        val vault = vault().apply { create(pin); setFinger(cipherForNewFinger()!!); lock() }
        // Without the fingerprint Android never releases the cipher; a different one is worthless.
        val foreign = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(ByteArray(32) { 9 }, "AES"), GCMParameterSpec(128, ByteArray(12)))
        }
        assertFalse(vault.unlock(foreign))
        assertEquals(VaultState.LOCKED, vault.state.value)
    }

    @Test
    fun `a damaged file is reported and never replaced`() = runTest {
        file.writeText("{ broken")
        val vault = vault()
        assertEquals(VaultState.DAMAGED, vault.state.value)
        assertFalse(vault.create(pin))
        assertEquals("{ broken", file.readText())
    }

    @Test
    fun `erasing removes the file and the key of the phone`() = runTest {
        val vault = vault().apply { create(pin) }
        vault.erase()
        assertFalse(file.exists())
        assertTrue(device.deleted)
        assertEquals(VaultState.NEW, vault.state.value)
    }

    @Test
    fun `sealed records cannot be altered or swapped`() {
        val cipher = RecordCipher(ByteArray(32) { it.toByte() })
        val sealed = cipher.seal("a", "text".toByteArray())
        assertArrayEquals("text".toByteArray(), cipher.open("a", sealed))
        assertNull(cipher.open("b", sealed))
        assertNull(cipher.open("a", sealed.dropLast(6) + "AAAAA="))
        assertNull(RecordCipher(ByteArray(32)).open("a", sealed))
        assertFalse("same text must look different each time", sealed == cipher.seal("a", "text".toByteArray()))
    }
}