// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.sync

import android.content.Context
import app.hamrah.prayer.backup.BackupCrypto
import app.hamrah.prayer.data.ModuleRepository
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Gift files and recitations in a private bucket, each below the id of its owner. Each is encrypted on the phone with
 * its own key, so Supabase never holds anything readable.
 */
class SupabaseFiles(
    private val context: Context,
    private val supabase: SupabaseClient,
    private val modules: ModuleRepository,
) : FileStore {
    override fun isOnPhone(id: String): Boolean = modules.fileOf(id).exists()

    override fun removeFromPhone(id: String) {
        modules.fileOf(id).delete()
    }

    override suspend fun upload(id: String, key: String) = withContext(Dispatchers.IO) {
        val source = modules.fileOf(id)
        if (!source.exists()) return@withContext
        withTemporaryFile { encrypted ->
            source.inputStream().use { from ->
                BackupCrypto.encrypt(encrypted.outputStream(), key.toCharArray()).use(from::copyTo)
            }
            supabase.request("POST", "/storage/v1/object/$BUCKET/${mine()}/$id", supabase.accessToken()) {
                setRequestProperty("Content-Type", "application/octet-stream")
                setRequestProperty("x-upsert", "true")
                doOutput = true
                setFixedLengthStreamingMode(encrypted.length())
                outputStream.use { to -> encrypted.inputStream().use { it.copyTo(to) } }
                requireTransfer()
            }
        }
    }

    override suspend fun download(owner: String?, id: String, key: String) = withContext(Dispatchers.IO) {
        withTemporaryFile { encrypted ->
            val path = "/storage/v1/object/authenticated/$BUCKET/${owner ?: mine()}/$id"
            supabase.request("GET", path, supabase.accessToken()) {
                requireTransfer()
                inputStream.use { from -> encrypted.outputStream().use(from::copyTo) }
            }
            withTemporaryFile { plain ->
                encrypted.inputStream().use { from ->
                    plain.outputStream().use { BackupCrypto.decrypt(from, key.toCharArray(), it) }
                }
                val target = modules.fileOf(id)
                target.parentFile?.mkdirs()
                // Only a whole file ever gets the real name, also when the phone goes off in between.
                val part = File(target.path + ".part")
                plain.copyTo(part, overwrite = true)
                if (!part.renameTo(target)) throw IOException("The file could not be kept")
            }
        }
    }

    override suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        supabase.request("DELETE", "/storage/v1/object/$BUCKET/${mine()}/$id", supabase.accessToken()) {
            // 400 and 404 both mean the file is not there, for example because it was never sent.
            if (responseCode != 400 && responseCode != 404) requireTransfer()
        }
    }

    /** Every file of the account, also those this phone never had. */
    suspend fun deleteAll() = withContext(Dispatchers.IO) {
        val owner = mine()
        while (true) {
            val listed = supabase.postJson("/storage/v1/object/list/$BUCKET", supabase.accessToken(), buildJsonObject { put("prefix", owner); put("limit", 100) }.toString())
            val names = Json.parseToJsonElement(listed).jsonArray.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }
            if (names.isEmpty()) break
            val body = buildJsonObject { putJsonArray("prefixes") { names.forEach { add("$owner/$it") } } }.toString().toByteArray()
            supabase.request("DELETE", "/storage/v1/object/$BUCKET", supabase.accessToken()) {
                setRequestProperty("Content-Type", "application/json")
                doOutput = true
                outputStream.use { it.write(body) }
                requireTransfer()
            }
        }
    }

    private fun mine() = supabase.session?.userId ?: throw SessionEndedException()

    private inline fun <T> withTemporaryFile(block: (File) -> T): T {
        val file = File.createTempFile("transfer", null, context.cacheDir)
        try {
            return block(file)
        } finally {
            file.delete()
        }
    }

    private companion object {
        const val BUCKET = "files"
    }
}

/** A file that is not there, or not any more, is like one that cannot be reached: it is tried again another time. */
private fun java.net.HttpURLConnection.requireTransfer() {
    if (responseCode !in 200..299) throw IOException("The server answered $responseCode for a file")
}
