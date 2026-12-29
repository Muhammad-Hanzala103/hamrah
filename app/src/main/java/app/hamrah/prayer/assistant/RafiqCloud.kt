// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.assistant

import java.io.IOException
import java.net.SocketTimeoutException
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** A service the server may use at no cost. What is null is unknown and shown as such. */
@Serializable
data class Route(
    val id: String,
    val provider: String,
    val model: String,
    /** "may_train" when the service may learn from what it is sent. */
    val privacy: String = MAY_TRAIN,
    val left: Int? = null,
    val limit: Int? = null,
    val resets: String? = null,
) {
    val mayTrain get() = privacy != NOT_KEPT

    companion object {
        const val NOT_KEPT = "not_kept"
        const val MAY_TRAIN = "may_train"
    }
}

/** A text of the app the answer may rest on; [link] stays on the phone. */
data class Passage(val title: String, val text: String, val source: String, val link: String, val kind: FoundKind)

enum class ChatProblem { OFFLINE, SIGN_IN, NOT_SET_UP, NO_ROUTE, QUOTA, BUSY, FAILED }

sealed interface ChatReply {
    /** [used] are the places in the list of passages the answer names. */
    data class Text(val text: String, val route: Route, val used: List<Int>) : ChatReply
    data class Problem(val problem: ChatProblem, val until: Instant? = null) : ChatReply
}

class HttpReply(val status: Int, val body: String)

/** The way to the own server, with the sign-in of the owner. Throws IOException when there is no answer at all. */
interface RafiqServer {
    /** Null when there is no server yet; false when nobody is signed in. */
    val isReady: Boolean?
    suspend fun get(): HttpReply
    suspend fun post(body: String): HttpReply
}

/** Questions go to the own server only. It holds the keys; this app knows none. */
class RafiqCloud(private val server: RafiqServer, private val clock: () -> Instant = Instant::now) {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
    }

    @Serializable
    private data class RouteList(val routes: List<Route> = emptyList())

    @Serializable
    private data class SentLine(val role: String, val content: String)

    @Serializable
    private data class SentPassage(val title: String, val text: String, val source: String)

    @Serializable
    private data class Sent(
        val question: String, val about: String, val app: String, val today: String, val routes: List<String>, val before: List<SentLine>,
        val passages: List<SentPassage>,
    )

    @Serializable
    private data class Received(
        val text: String? = null, val problem: String? = null, val retryAfter: Double? = null, val route: String? = null, val provider: String? = null,
        val model: String? = null, val left: Int? = null, val limit: Int? = null, val resets: String? = null,
    )

    private val mutableRoutes = MutableStateFlow<List<Route>?>(null)

    /** As last heard from the server; null before that. */
    val routes: StateFlow<List<Route>?> = mutableRoutes.asStateFlow()

    /** A used up quota is not asked again before this. */
    private var quietUntil: Instant? = null

    suspend fun refresh(): ChatProblem? {
        notReady()?.let { return it }
        return try {
            val reply = server.get()
            if (reply.status != 200) return problemOf(reply.status, null)
            mutableRoutes.value = json.decodeFromString(RouteList.serializer(), reply.body).routes
            null
        } catch (error: IOException) {
            if (error is SocketTimeoutException) ChatProblem.BUSY else ChatProblem.OFFLINE
        } catch (_: SerializationException) {
            ChatProblem.FAILED
        }
    }

    private fun notReady() = when (server.isReady) {
        null -> ChatProblem.NOT_SET_UP
        false -> ChatProblem.SIGN_IN
        true -> null
    }

    /** [about] is what the owner lets Rafiq know, [app] describes the app. Both go along unseen, as facts to answer from. */
    suspend fun ask(
        question: String, about: String, app: String, today: String, approved: Set<String>, before: List<ChatLine>, passages: List<Passage>,
        /** Of the people in the own groups; they are taken out of everything that is sent. */
        names: Collection<String> = emptyList(),
    ): ChatReply {
        notReady()?.let { return ChatReply.Problem(it) }
        if (approved.isEmpty()) return ChatReply.Problem(ChatProblem.NO_ROUTE)
        quietUntil?.takeIf { it > clock() }?.let { return ChatReply.Problem(ChatProblem.QUOTA, it) }
        val sent = Sent(
            Questions.redact(question, names), about.take(MOST_ABOUT), app.take(MOST_APP), today, approved.sorted(),
            before.map { SentLine(if (it.mine) "user" else "assistant", Questions.redact(it.text, names)) },
            passages.map { SentPassage(it.title, it.text, it.source) },
        )
        val reply = try {
            server.post(json.encodeToString(Sent.serializer(), sent))
        } catch (error: IOException) {
            return ChatReply.Problem(if (error is SocketTimeoutException) ChatProblem.BUSY else ChatProblem.OFFLINE)
        }
        val received = try {
            json.decodeFromString(Received.serializer(), reply.body)
        } catch (_: SerializationException) {
            Received()
        }
        remember(received)
        if (reply.status == 200 && !received.text.isNullOrBlank()) {
            val known = routes.value?.firstOrNull { it.id == received.route }
            val route = (known ?: Route(received.route.orEmpty(), received.provider.orEmpty(), received.model.orEmpty()))
            val (text, used) = cited(received.text, passages.size)
            return ChatReply.Text(text, route, used)
        }
        val problem = if (reply.status == 200) ChatProblem.FAILED else problemOf(reply.status, received.problem)
        if (problem == ChatProblem.QUOTA) {
            // Without a time from the service a quarter of an hour is a fair pause.
            quietUntil = clock().plusSeconds((received.retryAfter ?: 900.0).toLong().coerceIn(30, 24 * 3600))
        }
        return ChatReply.Problem(problem, quietUntil.takeIf { problem == ChatProblem.QUOTA && received.retryAfter != null })
    }

    private fun remember(received: Received) {
        if (received.route == null || (received.left == null && received.limit == null)) return
        mutableRoutes.value = routes.value?.map { if (it.id == received.route) it.copy(left = received.left, limit = received.limit, resets = received.resets) else it }
    }

    private fun problemOf(status: Int, problem: String?) = when {
        problem == "no_route" -> ChatProblem.NO_ROUTE
        problem == "quota" -> ChatProblem.QUOTA
        problem == "busy" -> ChatProblem.BUSY
        problem == "not_member" || status == 401 || status == 403 -> ChatProblem.SIGN_IN
        status == 404 -> ChatProblem.NOT_SET_UP
        status == 429 || status in 500..599 && problem == null -> ChatProblem.BUSY
        else -> ChatProblem.FAILED
    }

    companion object {
        /** What the server takes at most. */
        private const val MOST_ABOUT = 1_500
        private const val MOST_APP = 2_500
        private val MARK = Regex("\\s?\\[(\\d{1,2}(?:\\s*,\\s*\\d{1,2})*)]")

        /** The text without marks that lead nowhere, and which of the [count] passages it names. */
        fun cited(text: String, count: Int): Pair<String, List<Int>> {
            val used = linkedSetOf<Int>()
            val clean = MARK.replace(text) { mark ->
                val valid = mark.groupValues[1].split(",").mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..count }
                used += valid.map { it - 1 }
                if (valid.isEmpty()) "" else " " + valid.joinToString("") { "[$it]" }
            }
            return clean.trim() to used.toList()
        }
    }
}