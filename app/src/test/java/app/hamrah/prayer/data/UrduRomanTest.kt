// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UrduRomanTest {
    private val library = Library({ File("src/main/assets/$it").inputStream() })
    private val roman = runBlocking { library.urduRoman() }

    @Test
    fun `the words stay, the letters change`() {
        assertEquals("Allah ke naam se jo bohat meharban hai.", roman.toRoman("اللہ کے نام سے جو بہت مہربان ہے۔"))
        assertEquals("numbers and marks", "Kya 40 din?", roman.toRoman("کیا ۴۰ دن؟"))
        assertEquals("a new sentence begins with a large letter", listOf('A', 'W'), roman.toRoman("اور۔ وہ").filter(Char::isUpperCase).toList())
        assertEquals("", roman.toRoman(""))
    }

    @Test
    fun `words that are written alike are told apart by their neighbours`() {
        assertTrue(roman.toRoman("گھر میں").endsWith("mein"))
        assertTrue(roman.toRoman("میں نے کہا").startsWith("Main ne"))
        assertTrue(roman.toRoman("اس لیے").startsWith("Is "))
        assertTrue(roman.toRoman("اس نے").startsWith("Us "))
    }

    @Test
    fun `nothing of the Urdu hadiths stays in Urdu letters, and few words have to be guessed`() = runBlocking {
        val text = library.hadithIndex().books.take(12).flatMap { library.hadiths(it.id) }.map { it.ur }.filter(String::isNotEmpty)
        assertTrue("${text.size}", text.size > 200)
        val urdu = Regex("[\\u0620-\\u06D3]")
        for (one in text) assertTrue(roman.toRoman(one), !urdu.containsMatchIn(roman.toRoman(one)))
    }
}
