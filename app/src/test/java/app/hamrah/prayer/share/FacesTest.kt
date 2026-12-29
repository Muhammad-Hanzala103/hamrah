// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which font a stretch of a card gets. */
class FacesTest {
    private fun split(text: String, verse: Boolean = false) = runsOf(text, verse).map { it.script to text.substring(it.from, it.until) }

    @Test fun `one script stays in one piece`() {
        assertEquals(listOf(Script.LATIN to "Sahih al-Bukhari 61"), split("Sahih al-Bukhari 61"))
        assertEquals(listOf(Script.ARABIC to "حَدَّثَنَا قُتَيْبَةُ، قَالَ"), split("حَدَّثَنَا قُتَيْبَةُ، قَالَ"))
        assertEquals(listOf(Script.VERSE to "ذَٰلِكَ الْكِتَابُ ۝٢"), split("ذَٰلِكَ الْكِتَابُ ۝٢", verse = true))
    }

    @Test fun `the blessing in an English text gets the letters of the Arabic`() {
        assertEquals(listOf(Script.LATIN to "Allah's Messenger (", Script.ARABIC to "ﷺ) ", Script.LATIN to "said"), split("Allah's Messenger (ﷺ) said"))
    }

    @Test fun `a verse quoted in a Hadith keeps the letters of the Quran`() {
        assertEquals(
            listOf(Script.ARABIC to "قَالَ ", Script.VERSE to "﴿اللَّهُ الصَّمَدُ﴾ ", Script.ARABIC to "ثُمَّ"),
            split("قَالَ ﴿اللَّهُ الصَّمَدُ﴾ ثُمَّ".replace('﴿', '\uFD3F').replace('﴾', '\uFD3E')).map { (script, text) -> script to text.replace('\uFD3F', '﴿').replace('\uFD3E', '﴾') },
        )
    }

    @Test fun `nothing is lost and nothing is taken twice`() {
        listOf("", " ", "… 5", "صحیح بخاری 61", "رَوَى Muslim (12) عَنْ \uFD3Fقُلْ", "!\u2066 7:3 \u2069").forEach { text ->
            val runs = runsOf(text)
            assertEquals(text, runs.joinToString("") { text.substring(it.from, it.until) })
            assertTrue(runs.all { it.from < it.until })
        }
    }
}
