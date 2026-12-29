// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.assistant

import java.io.IOException
import java.net.SocketTimeoutException
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RafiqCloudTest {
    private class Server(override val isReady: Boolean? = true, val answer: () -> HttpReply) : RafiqServer {
        val sent = mutableListOf<String>()
        override suspend fun get() = answer()
        override suspend fun post(body: String): HttpReply { sent += body; return answer() }
    }

    private var now = Instant.parse("2026-12-26T10:00:00Z")
    private val passages = listOf(Passage("Witr", "Three rakats", "Bukhari", "NAMAZ|witr", FoundKind.TOPIC), Passage("B", "b", "", "DUAS|b", FoundKind.TOPIC))
    private suspend fun RafiqCloud.ask(question: String = "What is witr?", approved: Set<String> = setOf("groq"), before: List<ChatLine> = emptyList(), names: List<String> = emptyList()) =
        ask(question, "Age: 23", "Pages: Quran", "2026-12-26", approved, before, passages, names)

    @Test
    fun `an answer brings its provider and the passages it names`() = runTest {
        val server = Server { HttpReply(200, """{"text":"Three rakats [1]. Also this [7].","route":"groq","provider":"Groq","model":"m","left":9,"limit":10}""") }
        val reply = RafiqCloud(server) { now }.ask() as ChatReply.Text
        assertEquals("Three rakats [1]. Also this.", reply.text)
        assertEquals(listOf(0), reply.used)
        assertEquals("Groq", reply.route.provider)
        // Where the texts stand in the app is nobody's business.
        assertFalse("NAMAZ|witr" in server.sent.single())
        assertTrue("Three rakats" in server.sent.single())
        assertTrue("Age: 23" in server.sent.single() && "Pages: Quran" in server.sent.single())
    }

    @Test
    fun `names, addresses and numbers never leave`() = runTest {
        val server = Server { HttpReply(200, """{"text":"ok","route":"groq"}""") }
        RafiqCloud(server) { now }.ask("Write to Amina at someone@example.com or 03000000000 near 33.684422, 73.047882", before = listOf(ChatLine(true, "Bilal asks")), names = listOf("Amina", "Bilal"))
        for (word in listOf("Amina", "Bilal", "example.com", "0300", "33.68", "73.04")) assertFalse(word, word in server.sent.single())
    }

    @Test
    fun `without consent or sign-in nothing is sent`() = runTest {
        val server = Server { error("must not be asked") }
        assertEquals(ChatReply.Problem(ChatProblem.NO_ROUTE), RafiqCloud(server) { now }.ask(approved = emptySet()))
        val out = Server(false) { error("must not be asked") }
        assertEquals(ChatReply.Problem(ChatProblem.SIGN_IN), RafiqCloud(out) { now }.ask())
        assertEquals(ChatReply.Problem(ChatProblem.NOT_SET_UP), RafiqCloud(Server(null) { error("") }) { now }.ask())
        assertTrue(server.sent.isEmpty() && out.sent.isEmpty())
    }

    @Test
    fun `a used up quota is not asked again before its time`() = runTest {
        val server = Server { HttpReply(429, """{"problem":"quota","retryAfter":600,"route":"groq","left":0,"limit":10}""") }
        val cloud = RafiqCloud(server) { now }
        assertEquals(ChatReply.Problem(ChatProblem.QUOTA, now.plusSeconds(600)), cloud.ask())
        now = now.plusSeconds(599)
        assertEquals(ChatProblem.QUOTA, (cloud.ask() as ChatReply.Problem).problem)
        assertEquals(1, server.sent.size)
        now = now.plusSeconds(2)
        cloud.ask()
        assertEquals(2, server.sent.size)
    }

    @Test
    fun `every failure has a name`() = runTest {
        suspend fun problem(answer: () -> HttpReply) = (RafiqCloud(Server(answer = answer)) { now }.ask() as ChatReply.Problem).problem
        assertEquals(ChatProblem.OFFLINE, problem { throw IOException("no route") })
        assertEquals(ChatProblem.BUSY, problem { throw SocketTimeoutException() })
        assertEquals(ChatProblem.BUSY, problem { HttpReply(503, "<html>") })
        assertEquals(ChatProblem.SIGN_IN, problem { HttpReply(403, """{"problem":"not_member"}""") })
        assertEquals(ChatProblem.NO_ROUTE, problem { HttpReply(409, """{"problem":"no_route"}""") })
        assertEquals(ChatProblem.NOT_SET_UP, problem { HttpReply(404, "") })
        assertEquals(ChatProblem.FAILED, problem { HttpReply(200, "not json") })
        assertEquals(ChatProblem.FAILED, problem { HttpReply(502, """{"problem":"refused"}""") })
    }

    @Test
    fun `the list of services says what is unknown`() = runTest {
        val cloud = RafiqCloud(Server { HttpReply(200, """{"routes":[{"id":"groq","provider":"Groq","model":"m","privacy":"not_kept","left":null},{"id":"gemini","provider":"G","model":"n"}]}""") }) { now }
        assertNull(cloud.refresh())
        val (first, second) = cloud.routes.value!!
        assertNull(first.left)
        assertFalse(first.mayTrain)
        // What the server does not say about privacy counts as the worst.
        assertTrue(second.mayTrain)
    }
}