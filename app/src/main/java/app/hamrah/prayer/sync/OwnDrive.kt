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
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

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
    class Call(val method: String, val url: String, val token: String, val body: String? = null)

    @Serializable
    private data class Entry(val id: String, val name: String, val appProperties: Map<String, String> = emptyMap()) {
        val code get() = appProperties[KEY]
    }

    @Serializable
    private data class Listing(val files: List<Entry> = emptyList())

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun find(token: String, account: String): List<String> = withContext(Dispatchers.IO) {
        entries(token, account).mapNotNull { it.code }
    }

    override suspend fun keep(token: String, account: String, code: String): Unit = withContext(Dispatchers.IO) {
        val old = entries(token, account)
        if (old.singleOrNull()?.code == code) return@withContext
        // The new one first: if the connection breaks off there is one too many, never none.
        try {
            create(token, account, code, "application/octet-stream")
        } catch (_: CloudDeniedException) {
            create(token, account, code, "application/vnd.google-apps.folder")
        }
        old.forEach { send(Call("DELETE", "$FILES/${it.id}", token)) }
    }

    /** The key is a property of an entry without content: Google takes no new content when the storage of the user is full. */
    private fun create(token: String, account: String, code: String, type: String) {
        val body = buildJsonObject {
            put("name", nameFor(account))
            put("mimeType", type)
            putJsonArray("parents") { add("appDataFolder") }
            putJsonObject("appProperties") { put(KEY, code) }
        }
        send(Call("POST", "$FILES?fields=id", token, body.toString()))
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
        private const val LIST = "$FILES?spaces=appDataFolder&orderBy=createdTime%20desc&pageSize=100&fields=files(id,name,appProperties)"
        private const val KEY = "key"

        private fun overHttp(call: Call): String {
            val connection = URL(call.url).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = call.method
                connection.connectTimeout = 15_000
                connection.readTimeout = 20_000
                connection.setRequestProperty("Authorization", "Bearer ${call.token}")
                if (call.body != null) {
                    connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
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
