// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.sync

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.core.net.toUri
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Clock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** Who is signed in, as the server says. The address is shown on the page of the account and goes nowhere else. */
data class Session(val userId: String, val email: String)

/**
 * The connection to the server and the session of one profile. Signing in happens in the browser of the phone, so that
 * neither this app nor any library in it ever sees a password.
 */
class SupabaseClient(
    private val context: Context,
    private val baseUrl: String,
    private val publishableKey: String,
    private val clock: Clock,
    /** Keeps the sessions of several profiles on one phone apart. */
    suffix: String = "",
) {
    private val store = context.getSharedPreferences("supabase$suffix", Context.MODE_PRIVATE)
    private val sessionLock = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    val isConfigured: Boolean get() = baseUrl.isNotEmpty() && publishableKey.isNotEmpty()
    val session: Session? get() = store.getString(USER, null)?.let { Session(it, store.getString(EMAIL, null).orEmpty()) }
    val isSignedIn: Boolean get() = session != null && store.contains(REFRESH)

    @Serializable
    private data class User(val id: String, val email: String? = null)

    @Serializable
    private data class Tokens(
        @SerialName("access_token") val access: String,
        @SerialName("refresh_token") val refresh: String,
        @SerialName("expires_in") val expiresIn: Long,
        val user: User,
        /** From Google, only right after signing in: opens the own folder of the app in the Drive of the user. */
        @SerialName("provider_token") val drive: String? = null,
    )

    /** The page to open in the browser. Only whoever holds the secret made here can use the code that comes back. */
    fun signInPage(): Uri {
        val verifier = encode(ByteArray(32).also(SecureRandom()::nextBytes))
        pending(context).edit().putString(VERIFIER, verifier).commit()
        val challenge = encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        return "$baseUrl/auth/v1/authorize".toUri().buildUpon()
            .appendQueryParameter("provider", "google").appendQueryParameter("redirect_to", RETURN).appendQueryParameter("scopes", OwnDrive.SCOPE)
            .appendQueryParameter("code_challenge", challenge).appendQueryParameter("code_challenge_method", "s256").build()
    }

    /** Exchanges the code that came back from the browser. The session is kept only by [keep], once it is known whose it is. */
    suspend fun finishSignIn(code: String): SignedIn {
        val verifier = pending(context).getString(VERIFIER, null) ?: throw CloudDeniedException("No sign-in was begun")
        pending(context).edit().clear().apply()
        return SignedIn(tokens("pkce", mapOf("auth_code" to code, "code_verifier" to verifier)))
    }

    /** For a server with its own mail service: sends a code of six figures. */
    suspend fun sendCode(email: String): Unit = withContext(Dispatchers.IO) {
        postJson("/auth/v1/otp", null, buildJsonObject { put("email", JsonPrimitive(email)); put("create_user", JsonPrimitive(true)) }.toString())
    }

    suspend fun checkCode(email: String, code: String): SignedIn = withContext(Dispatchers.IO) {
        val body = buildJsonObject { put("type", JsonPrimitive("email")); put("email", JsonPrimitive(email)); put("token", JsonPrimitive(code)) }
        SignedIn(read(postJson("/auth/v1/verify", null, body.toString())))
    }

    /** A session that is not kept anywhere yet. */
    class SignedIn internal constructor(private val tokens: Any) {
        val userId get() = (tokens as Tokens).user.id
        internal val content get() = tokens
    }

    fun keep(signedIn: SignedIn) = keep(signedIn.content as Tokens)

    /** Written at once: after a change of profile the app starts anew right behind this. */
    private fun keep(new: Tokens) {
        store.edit().putString(ACCESS, new.access).putString(REFRESH, new.refresh).putLong(EXPIRES, clock.millis() + new.expiresIn * 1000)
            .putString(USER, new.user.id).putString(EMAIL, new.user.email.orEmpty())
            .apply { if (new.drive != null) putString(DRIVE, new.drive).putLong(DRIVE_UNTIL, clock.millis() + DRIVE_MILLIS) }.commit()
    }

    /** Null most of the time: it lasts for an hour after signing in, and only until the key was exchanged. */
    val driveToken: String? get() = store.getString(DRIVE, null)?.takeIf { store.getLong(DRIVE_UNTIL, 0) > clock.millis() }

    fun forgetDrive() = store.edit().remove(DRIVE).remove(DRIVE_UNTIL).apply()

    /** The server forgets this session, too; without a connection it ends there by itself. */
    suspend fun signOut() {
        val token = store.getString(ACCESS, null)
        store.edit().clear().commit()
        if (token != null) withContext(Dispatchers.IO) {
            try {
                request("POST", "/auth/v1/logout?scope=local", token) { responseCode }
            } catch (_: IOException) {
                // Nothing on this phone can use it any more.
            }
        }
    }

    suspend fun accessToken(): String = sessionLock.withLock {
        val current = store.getString(ACCESS, null)
        if (current != null && store.getLong(EXPIRES, 0) > clock.millis() + 60_000) return@withLock current
        val refresh = store.getString(REFRESH, null) ?: throw SessionEndedException()
        try {
            tokens("refresh_token", mapOf("refresh_token" to refresh)).also(::keep).access
        } catch (e: CloudDeniedException) {
            store.edit().remove(ACCESS).remove(REFRESH).apply()
            throw SessionEndedException(e)
        }
    }

    private suspend fun tokens(grant: String, fields: Map<String, String>): Tokens = withContext(Dispatchers.IO) {
        val body = buildJsonObject { fields.forEach { (name, value) -> put(name, JsonPrimitive(value)) } }
        read(postJson("/auth/v1/token?grant_type=$grant", null, body.toString()))
    }

    private fun read(answer: String): Tokens = try {
        json.decodeFromString<Tokens>(answer)
    } catch (e: SerializationException) {
        throw IOException(e)
    }

    /** Blocking; [block] runs with the open connection, which is closed afterwards. */
    fun <T> request(method: String, path: String, token: String?, block: HttpURLConnection.() -> T): T {
        val connection = open(method, path, token)
        try {
            return connection.block()
        } finally {
            connection.disconnect()
        }
    }

    /** For a transfer that closes the connection itself. */
    fun open(method: String, path: String, token: String?): HttpURLConnection {
        if (!isConfigured) throw IOException("No server is set up")
        return (URL(baseUrl + path).openConnection() as HttpURLConnection).apply {
            // Older versions of Java refuse PATCH.
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 60_000
            setRequestProperty("apikey", publishableKey)
            if (token != null) setRequestProperty("Authorization", "Bearer $token")
        }
    }

    fun postJson(path: String, token: String?, body: String, prefer: String? = null): String = request("POST", path, token) {
        setRequestProperty("Content-Type", "application/json")
        if (prefer != null) setRequestProperty("Prefer", prefer)
        doOutput = true
        outputStream.use { it.write(body.toByteArray()) }
        requireSuccess()
        inputStream.bufferedReader().use { it.readText() }
    }

    fun get(path: String, token: String): String = request("GET", path, token) {
        requireSuccess()
        inputStream.bufferedReader().use { it.readText() }
    }

    fun delete(path: String, token: String) = request("DELETE", path, token) { requireSuccess() }

    companion object {
        /** Where the browser comes back to; the manifest gives this address to the app. */
        const val RETURN = "app.hamrah.prayer://signed-in"
        private const val ACCESS = "access"
        private const val REFRESH = "refresh"
        private const val EXPIRES = "expires"
        private const val USER = "user"
        private const val EMAIL = "email"
        private const val VERIFIER = "verifier"
        private const val DRIVE = "drive"
        private const val DRIVE_UNTIL = "drive_until"
        private const val DRIVE_MILLIS = 50 * 60_000L

        /** Apart from every session, because the profile may be another one when the browser comes back. */
        private fun pending(context: Context) = context.getSharedPreferences("sign_in", Context.MODE_PRIVATE)
        private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }
}

/** What the server does not want is not a lack of connection, and trying again would not change it. */
fun HttpURLConnection.requireSuccess() {
    when (val code = responseCode) {
        in 200..299 -> Unit
        400, 401, 403, 404, 409, 422 -> throw CloudDeniedException("The server answered $code")
        else -> throw IOException("The server answered $code")
    }
}
