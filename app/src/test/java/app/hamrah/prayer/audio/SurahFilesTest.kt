// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.audio

import app.hamrah.prayer.data.FetchException
import app.hamrah.prayer.data.FetchProblem
import app.hamrah.prayer.data.Fetcher
import app.hamrah.prayer.data.Kept
import app.hamrah.prayer.data.Shelf
import app.hamrah.prayer.data.Stage
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Against a small server on this computer that holds invented recordings. */
class SurahFilesTest {
    @get:Rule val temp = TemporaryFolder()
    private val stored = mutableMapOf<String, ByteArray>()
    private val prints = mutableMapOf<String, String>()
    private val asked = mutableListOf<String>()

    /** After so many bytes the connection breaks off, once. */
    private var breakAfter: Int? = null
    private lateinit var server: HttpServer
    private val pool = Executors.newCachedThreadPool()
    private val reciter = Reciter.ALAFASY

    private fun md5(bytes: ByteArray) = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
    private fun put(name: String, bytes: ByteArray) {
        stored[name] = bytes
        prints[name] = md5(bytes)
    }

    @Before
    fun serve() {
        put("001001.mp3", recording(1))
        for (surah in listOf(108 to 3, 112 to 4)) for (ayah in 1..surah.second) put("%03d%03d.mp3".format(surah.first, ayah), recording(surah.first * 10 + ayah))
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = pool
        server.createContext("/") { call ->
            val name = call.requestURI.path.substringAfterLast("/")
            synchronized(asked) { asked += name + (call.requestHeaders.getFirst("Range")?.let { " $it" } ?: "") }
            val list = "%-6236s".format("").indices.joinToString("\n") { "00000000000000000000000000000000 *%06d.mp3".format(900000 + it) } +
                "\n" + prints.entries.joinToString("\n") { "${it.value.uppercase()} *some/${it.key}" }
            val whole = if (name == "000_checksum.md5") list.toByteArray() else stored[name]
            if (whole == null) {
                call.sendResponseHeaders(404, -1)
                return@createContext call.close()
            }
            val from = call.requestHeaders.getFirst("Range")?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
            if (from > 0) call.responseHeaders.add("Content-Range", "bytes $from-${whole.size - 1}/${whole.size}")
            call.sendResponseHeaders(if (from > 0) 206 else 200, (whole.size - from).toLong())
            val cut = breakAfter?.takeIf { name.endsWith("mp3") && from + it < whole.size }
            breakAfter = if (cut != null) null else breakAfter
            runCatching {
                call.responseBody.write(whole, from, cut ?: (whole.size - from))
                call.responseBody.flush()
            }
            call.close()
        }
        server.start()
    }

    @After
    fun end() {
        server.stop(0)
        pool.shutdownNow()
    }

    private fun recording(seed: Int) = ByteArray(5_000 + seed) { (it * 31 + seed).toByte() }.also { "ID3".toByteArray().copyInto(it) }
    private fun files() = SurahFiles(temp.root, Fetcher(), "http://127.0.0.1:${server.address.port}")
    private fun problemOf(block: suspend () -> Unit): FetchProblem? = try {
        runBlocking { block() }
        null
    } catch (failed: FetchException) {
        failed.problem
    }

    @Test
    fun `a whole surah with its size, its progress and its files`() {
        val seen = mutableListOf<Shelf>()
        runBlocking { files().download(reciter, 112, seen::add) }
        val end = files().shelf(reciter, 112)
        assertEquals(Shelf(5, 5, end.bytes, end.own), end)
        assertTrue(end.isComplete)
        assertEquals(stored.filterKeys { it == "001001.mp3" || it.startsWith("112") }.values.sumOf { it.size }.toLong(), end.bytes)
        assertEquals("progress never runs backwards", seen.map { it.bytes }.sorted(), seen.map { it.bytes })
        assertEquals(end.bytes, seen.last().bytes)
        assertTrue("complete is said once, at the end", seen.dropLast(1).none { it.isComplete })
        assertEquals(SurahCheck(5, 0, 0), files().check(reciter, 112))
        // Nothing is asked for again, and all of it plays from the phone.
        asked.clear()
        runBlocking { files().download(reciter, 112) }
        assertEquals(emptyList<String>(), asked.filter { it.endsWith("mp3") })
        assertTrue(Playlist.surah(112, 4).all { files().saved(reciter, it) != null })
    }

    @Test
    fun `a connection that breaks off goes on at the same byte after a restart`() {
        breakAfter = 2_000
        assertEquals(FetchProblem.OFFLINE, problemOf { files().download(reciter, 112) })
        val part = files().shelf(reciter, 112)
        assertFalse(part.isComplete)
        assertEquals(0, part.done)
        assertEquals(2_000L, part.bytes)
        assertNull("a part is never played", files().saved(reciter, Track(112, 1, isBismillah = true)))
        asked.clear()
        runBlocking { files().download(reciter, 112) }
        assertEquals("001001.mp3 bytes=2000-", asked.first { "mp3" in it })
        assertEquals(1, asked.count { it.startsWith("001001") })
        assertTrue(files().shelf(reciter, 112).isComplete)
        assertTrue(File(temp.root, "${reciter.folder}/001001.mp3").readBytes().contentEquals(stored.getValue("001001.mp3")))
    }

    @Test
    fun `the sign-in page of a wireless network is not a recording`() {
        stored["112002.mp3"] = "<html>Please sign in</html>".toByteArray()
        assertEquals(FetchProblem.DAMAGED, problemOf { files().download(reciter, 112) })
        assertEquals("what was right stays", 2, files().shelf(reciter, 112).done)
        assertNull(files().saved(reciter, Track(112, 2)))
    }

    @Test
    fun `a file that differs from the list is fetched twice and then named`() {
        prints["112003.mp3"] = "0".repeat(32)
        runBlocking { files().download(reciter, 112) }
        assertEquals(2, asked.count { it == "112003.mp3" })
        assertEquals(1, asked.count { it == "112004.mp3" })
        assertEquals(SurahCheck(5, 0, 1), files().check(reciter, 112))
    }

    @Test
    fun `a surah that is missing at the source is told, and a source without a list still works`() {
        assertEquals(FetchProblem.SERVER, problemOf { files().download(reciter, 113) })
        val bare = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        bare.createContext("/") { call ->
            val bytes = stored[call.requestURI.path.substringAfterLast("/")]
            call.sendResponseHeaders(if (bytes == null) 404 else 200, bytes?.size?.toLong() ?: -1)
            bytes?.let(call.responseBody::write)
            call.close()
        }
        bare.start()
        try {
            val other = SurahFiles(temp.newFolder(), Fetcher(), "http://127.0.0.1:${bare.address.port}")
            runBlocking { other.download(reciter, 108) }
            assertEquals("nothing is called compared that was not", SurahCheck(4, 0, 4), other.check(reciter, 108))
        } finally {
            bare.stop(0)
        }
    }

    @Test
    fun `a damaged file is found, removed and fetched again`() {
        runBlocking { files().download(reciter, 112) }
        File(temp.root, "${reciter.folder}/112002.mp3").run { writeBytes(readBytes().also { it[900] = (it[900] + 1).toByte() }) }
        assertEquals(SurahCheck(4, 1, 0), files().check(reciter, 112))
        assertFalse(files().shelf(reciter, 112).isComplete)
        runBlocking { files().download(reciter, 112) }
        assertEquals(SurahCheck(5, 0, 0), files().check(reciter, 112))
    }

    @Test
    fun `removing one surah leaves the Bismillah of the others`() {
        runBlocking { files().run { download(reciter, 112); download(reciter, 108) } }
        files().remove(reciter, 112)
        assertTrue(files().shelf(reciter, 108).isComplete)
        assertEquals("only the shared one is left", 0L, files().shelf(reciter, 112).own)
        assertEquals(Stage.NONE, Kept.of(files().shelf(reciter, 112), planned = false, running = false, problem = null).stage)
        files().remove(reciter, 108)
        assertEquals(0L, files().shelf(reciter, 108).bytes)
    }

    @Test
    fun `what an earlier version kept is played but has no times`() {
        val old = File(temp.root, "${Reciter.HUSARY.older}/112001.mp3").apply { parentFile!!.mkdirs(); writeBytes(recording(1)) }
        assertEquals(old, files().saved(Reciter.HUSARY, Track(112, 1)))
        assertFalse(files().isTimed(Reciter.HUSARY, Track(112, 1)))
        assertTrue(files().isTimed(Reciter.HUSARY, Track(112, 2)))
    }

    @Test
    fun `a part is never called complete, whatever the system says`() {
        val part = Shelf(286, 287, 100, 90)
        for (planned in listOf(true, false)) for (running in listOf(true, false)) for (problem in listOf(null, FetchProblem.OFFLINE)) {
            assertTrue(Kept.of(part, planned, running, problem).stage != Stage.DONE)
        }
        assertEquals(Stage.PAUSED, Kept.of(part, planned = false, running = false, problem = null).stage)
        assertEquals(Stage.WAITING, Kept.of(part, planned = true, running = false, problem = FetchProblem.OFFLINE).stage)
        assertEquals(Stage.DONE, Kept.of(Shelf(287, 287, 110), planned = true, running = true, problem = null).stage)
    }

    @Test
    fun `the sizes in the app cover every surah of every Qari`() {
        val sizes = SurahFiles.sizes(File("src/main/assets/quran/sizes.txt").readText())
        for (reciter in Reciter.entries) {
            val all = sizes[reciter.folder] ?: return fail(reciter.folder)
            assertEquals(114, all.size)
            assertTrue(all.all { it > 100_000 } && all[1] == all.max())
        }
    }
}
