// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WordTimesTest {
    private val verse = "قُلْ هُوَ ۚ ٱللَّهُ أَحَدٌ"
    private fun word(found: Pair<Int, Int>?) = found?.let { verse.substring(it.first, it.second) }

    @Test
    fun `the answer of the server survives being stored`() {
        val answer = """{"audio_files":[{"verse_key":"112:1","segments":[[0,1,0,500],[1,2,500,900],[2,3,900,1500],[3,4,1500,2100]]}]}"""
        val times = WordTimes.parse(WordTimes.compact(answer)!!).getValue(1)
        assertEquals(listOf(4, 1500, 2100), times.last().toList())
        assertEquals("هُوَ", word(WordTimes.wordAt(verse, times, 600, 2100)))
        assertEquals("a sign of pause is not a word", "ٱللَّهُ", word(WordTimes.wordAt(verse, times, 1000, 2100)))
        assertNull(WordTimes.compact("<html>"))
        assertNull(WordTimes.compact("""{"other":1}"""))
    }

    @Test
    fun `without fitting times no word is guessed and the whole verse is marked`() {
        val times = listOf(intArrayOf(1, 0, 500), intArrayOf(2, 500, 900), intArrayOf(3, 900, 1500), intArrayOf(4, 1500, 2100))
        assertNull("no times", WordTimes.wordAt(verse, null, 100, 2100))
        assertNull(WordTimes.wordAt(verse, emptyList(), 100, 2100))
        assertNull("another number of words", WordTimes.wordAt(verse, times.dropLast(1), 100, 2100))
        assertNull("times of a longer recording", WordTimes.wordAt(verse, times, 100, 1500))
        assertNull("times of a much shorter one", WordTimes.wordAt(verse, times, 100, 20_000))
        assertNull("not in their order", WordTimes.wordAt(verse, times.reversed(), 100, 2100))
        assertEquals(0 to verse.length, WordTimes.wholeOf(verse))
        assertNull(WordTimes.wholeOf(""))
    }

    @Test
    fun `the word follows the player when it is moved, and a word said twice is marked twice`() {
        val times = listOf(intArrayOf(1, 0, 500), intArrayOf(2, 500, 900), intArrayOf(1, 900, 1400), intArrayOf(2, 1400, 1800), intArrayOf(3, 1800, 2400), intArrayOf(4, 2400, 3000))
        fun at(millis: Int) = word(WordTimes.wordAt(verse, times, millis, 3100))
        assertEquals(listOf("قُلْ", "هُوَ", "قُلْ", "هُوَ", "ٱللَّهُ", "أَحَدٌ"), listOf(0, 600, 1000, 1500, 2000, 3100).map(::at))
        assertEquals("back again", "قُلْ", at(100))
    }

    @Test
    fun `the Bismillah before a surah has its own words`() {
        val whole = "بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ الٓمٓ"
        fun part(isBismillah: Boolean) = WordTimes.wholeOf(whole, head = true, isBismillah = isBismillah)!!.let { whole.substring(it.first, it.second) }
        assertEquals("بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ", part(true))
        assertEquals("الٓمٓ", part(false))
        val one = listOf(intArrayOf(1, 0, 900))
        assertEquals("الٓمٓ", WordTimes.wordAt(whole, one, 100, 1000, head = true)!!.let { whole.substring(it.first, it.second) })
        assertNull(WordTimes.wordAt(whole, one, 100, 1000, head = true, isBismillah = true))
    }

    @Test
    fun `spoken pieces know their place in the shown text`() {
        val pieces = piecesOf(Spoken("Alhamdulillah for this day. ".repeat(60).trim(), Voice.URDU))
        assertEquals(60 * 5, pieces.sumOf { it.text.split(" ").size } + 60)
    }
}
