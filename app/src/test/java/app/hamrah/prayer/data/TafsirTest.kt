// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TafsirTest {
    @get:Rule
    val temp = TemporaryFolder()

    /** As QuranEnc.com answers for one surah. */
    private fun surah(vararg texts: Pair<Int, String>) = texts.joinToString(",", """{"result":[""", "]}") { (ayah, text) ->
        """{"id":"$ayah","sura":"1","aya":"$ayah","arabic_text":"","translation":"$text","footnotes":null}"""
    }

    @Test
    fun versesExplainedTogetherShareOneText() {
        val read = Tafsir.parse(surah(3 to "ب", 1 to "الف", 2 to "الف", 4 to " "), 4)
        assertEquals(listOf(Explained(1, 2, "الف"), Explained(3, 3, "ب")), read)
    }

    @Test
    fun anythingElseIsRefused() {
        assertNull(Tafsir.parse("<html>busy</html>", 7))
        assertNull(Tafsir.parse("""{"result":[]}""", 7))
        // The text of a longer surah.
        assertNull(Tafsir.parse(surah(1 to "الف", 8 to "ب"), 7))
    }

    @Test
    fun paragraphsLoseNothing() {
        val text = (1..60).joinToString(" ") { "یہ جملہ نمبر $it ہے۔" } + "\n\nآخری بات بغیر وقفہ"
        val parts = Tafsir.paragraphs(text, 200)
        assertTrue(parts.size > 3 && parts.all { it.length < 260 })
        assertEquals(text.filterNot(Char::isWhitespace), parts.joinToString("").filterNot(Char::isWhitespace))
        assertEquals("آخری بات بغیر وقفہ", parts.last())
    }

    /** As the server of the tafsir answers: pressed, with the length of the pressed bytes. */
    private fun answer(bytes: ByteArray) = object : HttpURLConnection(URL("http://localhost/1.json")) {
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getResponseCode() = 200
        override fun getInputStream() = bytes.inputStream()
        override fun getHeaderField(name: String) = mapOf("Content-Encoding" to "gzip", "Content-Length" to bytes.size.toString())[name]
    }

    @Test
    fun whatComesPressedIsKeptReadable() = runBlocking {
        val text = surah(1 to "الف".repeat(500))
        val pressed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).bufferedWriter().use { it.write(text) } }.toByteArray()
        val target = File(temp.root, "1.json")
        Fetcher { answer(pressed) }.fetch("", target, check = { Tafsir.parse(it.readText(), 7) != null }, packed = true)
        assertEquals(text, target.readText())
        val broken = File(temp.root, "2.json")
        try {
            Fetcher { answer(pressed.copyOf(pressed.size - 12)) }.fetch("", broken, packed = true)
            fail("half a file was kept")
        } catch (problem: FetchException) {
            assertEquals(FetchProblem.OFFLINE, problem.problem)
        }
        assertFalse(broken.exists())
    }
}
