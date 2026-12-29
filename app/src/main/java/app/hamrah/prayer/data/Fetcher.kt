// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Why a file could not be kept. */
enum class FetchProblem { OFFLINE, SERVER, DAMAGED, FULL }

class FetchException(val problem: FetchProblem, cause: Throwable? = null) : IOException(problem.name, cause)

/**
 * Brings one file completely or not at all. What has arrived waits as ".part" and goes on from there;
 * only a whole file of the announced length gets its real name. With [packed] the server may press the
 * file together on the way; it then begins anew each time, and the check alone decides about it.
 */
class Fetcher(private val connect: (String) -> HttpURLConnection = { URL(it).openConnection() as HttpURLConnection }) {
    suspend fun fetch(address: String, target: File, check: (File) -> Boolean = { true }, packed: Boolean = false, onBytes: (Long) -> Unit = {}) {
        if (target.exists()) return
        val part = File(target.path + ".part")
        target.parentFile?.mkdirs()
        val connection = connect(address)
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            // The length must be that of the stored bytes, or a file that broke off could not be told apart.
            connection.setRequestProperty("Accept-Encoding", if (packed) "gzip" else "identity")
            if (packed) part.delete()
            val start = part.length()
            if (start > 0) connection.setRequestProperty("Range", "bytes=$start-")
            val status = connection.responseCode
            if (status == 416) {
                part.delete()
                throw FetchException(FetchProblem.DAMAGED)
            }
            val goesOn = status == HttpURLConnection.HTTP_PARTIAL && connection.getHeaderField("Content-Range")?.startsWith("bytes $start-") == true
            if (status != HttpURLConnection.HTTP_OK && !goesOn) throw FetchException(FetchProblem.SERVER)
            val before = if (goesOn) start else 0L
            // Whoever asks for a pressed file by name has to unpress it as well; its own end mark then tells whether it is whole.
            val pressed = connection.getHeaderField("Content-Encoding").equals("gzip", ignoreCase = true)
            val length = if (pressed) -1 else connection.contentLengthLong
            if (length > 0 && (target.parentFile?.usableSpace ?: Long.MAX_VALUE) < length + RESERVE) throw FetchException(FetchProblem.FULL)
            onBytes(before)
            connection.inputStream.let { if (pressed) GZIPInputStream(it) else it }.use { from ->
                FileOutputStream(part, goesOn).use { to ->
                    val buffer = ByteArray(32 * 1024)
                    var sum = before
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = from.read(buffer)
                        if (read < 0) break
                        to.write(buffer, 0, read)
                        sum += read
                        onBytes(sum)
                    }
                    to.fd.sync()
                }
            }
            // A connection that broke off keeps its part for the next time.
            if (length > 0 && part.length() < before + length) throw FetchException(FetchProblem.OFFLINE)
            if ((length > 0 && part.length() != before + length) || !check(part)) {
                part.delete()
                throw FetchException(FetchProblem.DAMAGED)
            }
            if (!part.renameTo(target)) throw FetchException(FetchProblem.FULL)
        } catch (problem: FetchException) {
            throw problem
        } catch (problem: IOException) {
            throw FetchException(if (problem.message.orEmpty().contains("ENOSPC")) FetchProblem.FULL else FetchProblem.OFFLINE, problem)
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val RESERVE = 20L * 1024 * 1024
    }
}

internal fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

internal fun fingerprint(file: File, kind: String): String {
    val digest = MessageDigest.getInstance(kind)
    file.inputStream().use { from ->
        val buffer = ByteArray(32 * 1024)
        while (true) {
            val read = from.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return hex(digest.digest())
}
