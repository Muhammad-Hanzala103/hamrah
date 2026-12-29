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
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TafsirTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun versesExplainedTogetherShareOneText() {
        val lines = sequenceOf("#1.0|QuranEnc.com", "1|1|الف", "1|2|الف", "1|3|ب", "11|1|ج", "11|2|الف")
        assertEquals(listOf(Explained(1, 2, "الف"), Explained(3, 3, "ب")), Tafsir.read(lines, 1))
        assertEquals(listOf(Explained(1, 1, "ج"), Explained(2, 2, "الف")), Tafsir.read(lines, 11))
        assertTrue(Tafsir.read(lines, 114).isEmpty())
    }

    @Test
    fun everySurahIsExplainedToItsEnd() {
        for (text in TafsirText.entries) for ((surah, verses) in listOf(1 to 7, 2 to 286, 114 to 6)) {
            val read = File("src/main/assets/" + QuranTexts.pathOf(text.id)).bufferedReader().useLines { Tafsir.read(it, surah) }
            assertEquals((1..verses).toList(), read.flatMap { it.first..it.last })
        }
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
        val text = "الف".repeat(500)
        val pressed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).bufferedWriter().use { it.write(text) } }.toByteArray()
        val target = File(temp.root, "1.json")
        Fetcher { answer(pressed) }.fetch("", target, check = { it.readText() == text }, packed = true)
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
