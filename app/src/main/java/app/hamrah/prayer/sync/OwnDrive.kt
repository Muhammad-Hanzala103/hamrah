// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.sync

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Where the key of an account waits for the next phone of its owner. Throws [IOException] when offline and
 * [CloudDeniedException] when the owner did not allow it.
 */
interface KeyPlace {
    /** The recovery codes kept for [account], the latest first. */
    suspend fun find(token: String, account: String): List<String>
    suspend fun keep(token: String, account: String, code: String)
}

/**
 * The folder that Google Drive keeps for this app alone, in the account of the user. Only the key lies there and none of
 * the records, while the server has the records and not the key: neither of the two can read anything by itself.
 */
class OwnDrive(private val send: (Call) -> String = ::overHttp) : KeyPlace {
    class Call(val method: String, val url: String, val token: String, val type: String? = null, val body: String? = null)

    @Serializable
    private data class Entry(val id: String, val name: String)

    @Serializable
    private data class Listing(val files: List<Entry> = emptyList())

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun find(token: String, account: String): List<String> = withContext(Dispatchers.IO) {
        entries(token, account).map { send(Call("GET", "$FILES/${it.id}?alt=media", token)).trim() }
    }

    override suspend fun keep(token: String, account: String, code: String): Unit = withContext(Dispatchers.IO) {
        val old = entries(token, account)
        if (old.size == 1 && send(Call("GET", "$FILES/${old[0].id}?alt=media", token)).trim() == code) return@withContext
        // The new one first: if the connection breaks off there is one too many, never none.
        send(
            Call(
                "POST", UPLOAD, token, "multipart/related; boundary=$BOUNDARY",
                "--$BOUNDARY\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n{\"name\":\"${nameFor(account)}\",\"parents\":[\"appDataFolder\"]}\r\n" +
                    "--$BOUNDARY\r\nContent-Type: text/plain\r\n\r\n$code\r\n--$BOUNDARY--\r\n",
            ),
        )
        old.forEach { send(Call("DELETE", "$FILES/${it.id}", token)) }
    }

    private fun entries(token: String, account: String): List<Entry> = try {
        json.decodeFromString<Listing>(send(Call("GET", LIST, token))).files.filter { it.name == nameFor(account) }
    } catch (error: SerializationException) {
        throw IOException(error)
    }

    private fun nameFor(account: String) = "key-$account"

    companion object {
        /** Only this hidden folder: nothing else in the Drive of the user can be seen or changed with it. */
        const val SCOPE = "https://www.googleapis.com/auth/drive.appdata"
        private const val FILES = "https://www.googleapis.com/drive/v3/files"
        private const val LIST = "$FILES?spaces=appDataFolder&orderBy=createdTime%20desc&pageSize=100&fields=files(id,name)"
        private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id"
        private const val BOUNDARY = "hamrah-7c1e0a"

        private fun overHttp(call: Call): String {
            val connection = URL(call.url).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = call.method
                connection.connectTimeout = 15_000
                connection.readTimeout = 20_000
                connection.setRequestProperty("Authorization", "Bearer ${call.token}")
                if (call.body != null) {
                    connection.setRequestProperty("Content-Type", call.type)
                    connection.doOutput = true
                    connection.outputStream.use { it.write(call.body.toByteArray()) }
                }
                connection.requireSuccess()
                return if (connection.responseCode == HttpURLConnection.HTTP_NO_CONTENT) "" else connection.inputStream.bufferedReader().use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }
    }
}
