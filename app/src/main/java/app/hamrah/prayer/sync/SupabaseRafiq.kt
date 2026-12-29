// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.sync

import app.hamrah.prayer.assistant.RafiqServer
import app.hamrah.prayer.assistant.HttpReply
import java.net.HttpURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The function in server/functions/rafiq, reached with the same sign-in as the gift files. */
class SupabaseRafiq(private val supabase: SupabaseClient) : RafiqServer {
    override val isReady: Boolean? get() = if (!supabase.isConfigured) null else supabase.isSignedIn

    override suspend fun get() = call("GET", null)
    override suspend fun post(body: String) = call("POST", body)

    private suspend fun call(method: String, body: String?): HttpReply = withContext(Dispatchers.IO) {
        supabase.request(method, "/functions/v1/rafiq", supabase.accessToken()) {
            instanceFollowRedirects = false
            if (body != null) {
                setRequestProperty("Content-Type", "application/json")
                doOutput = true
                outputStream.use { it.write(body.toByteArray()) }
            }
            HttpReply(responseCode, text())
        }
    }

    private fun HttpURLConnection.text() = (if (responseCode in 200..299) inputStream else errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
}