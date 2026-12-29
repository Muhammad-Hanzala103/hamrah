// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.backup

import app.hamrah.prayer.core.Native
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom

class UnreadableBackupException(message: String) : IOException(message)

/**
 * Password-encrypted stream: magic, salt, then AES-256-GCM chunks. The nonce holds the chunk
 * number and whether it is the last one, so reordering, cutting off or altering a file is
 * detected. The random salt gives every file its own key, which is why counting nonces is safe.
 */
object BackupCrypto {
    private val MAGIC = "HAMRAH1\n".toByteArray()
    private const val SALT_BYTES = 16
    private const val TAG_BITS = 128
    private const val MEMORY_KB = 32 * 1024
    private const val PASSES = 3
    const val CHUNK_BYTES = 1 shl 20

    /** Closing the returned stream finishes the file; without that it is unreadable. */
    fun encrypt(output: OutputStream, password: CharArray): OutputStream {
        val salt = ByteArray(SALT_BYTES).also(SecureRandom()::nextBytes)
        val data = DataOutputStream(output)
        data.write(MAGIC)
        data.write(salt)
        return EncryptingStream(data, deriveKey(password, salt))
    }

    fun decrypt(input: InputStream, password: CharArray, output: OutputStream) {
        val data = DataInputStream(input)
        try {
            if (!ByteArray(MAGIC.size).also(data::readFully).contentEquals(MAGIC)) {
                throw UnreadableBackupException("Not a backup of Hamrah")
            }
            val key = deriveKey(password, ByteArray(SALT_BYTES).also(data::readFully))
            var number = 0L
            do {
                val last = data.readBoolean()
                val length = data.readInt()
                if (length !in TAG_BITS / 8..CHUNK_BYTES + TAG_BITS / 8) throw UnreadableBackupException("Damaged")
                val chunk = ByteArray(length).also(data::readFully)
                output.write(Native.openChunk(key, number++, last, chunk) ?: throw UnreadableBackupException("Wrong password or damaged file"))
            } while (!last)
        } catch (_: EOFException) {
            throw UnreadableBackupException("The file is incomplete")
        }
    }

    private class EncryptingStream(
        private val output: DataOutputStream,
        private val key: ByteArray,
    ) : OutputStream() {
        private val buffer = ByteArray(CHUNK_BYTES)
        private var filled = 0
        private var number = 0L
        private var closed = false

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            var from = off
            var remaining = len
            while (remaining > 0) {
                if (filled == buffer.size) writeChunk(last = false)
                val count = minOf(remaining, buffer.size - filled)
                b.copyInto(buffer, filled, from, from + count)
                filled += count
                from += count
                remaining -= count
            }
        }

        override fun close() {
            if (closed) return
            closed = true
            writeChunk(last = true)
            output.close()
        }

        private fun writeChunk(last: Boolean) {
            val encrypted = Native.sealChunk(key, number++, last, buffer.copyOf(filled)) ?: throw IOException("The file could not be encrypted")
            output.writeBoolean(last)
            output.writeInt(encrypted.size)
            output.write(encrypted)
            filled = 0
        }
    }

    /** The same slow function as for the private area; the password of a backup may be a short one. */
    private fun deriveKey(password: CharArray, salt: ByteArray): ByteArray =
        Native.stretch(String(password).toByteArray(), salt, MEMORY_KB, PASSES) ?: throw IOException("No memory left for the key")
}
