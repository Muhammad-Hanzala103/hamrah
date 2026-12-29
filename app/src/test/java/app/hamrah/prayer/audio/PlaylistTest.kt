// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.audio

import app.hamrah.prayer.data.Surahs
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistTest {
    @Test
    fun `the number of verses agrees with the text`() {
        val text = File("src/main/assets/quran/quran-uthmani.txt").readLines()
            .mapNotNull { Regex("^(\\d+)\\|(\\d+)\\|").find(it)?.groupValues }.groupBy({ it[1].toInt() }, { it[2].toInt() })
        assertEquals(114, text.size)
        for ((surah, verses) in text) assertEquals("Surah $surah", verses.max(), Surahs.versesOf(surah))
        assertEquals(6236, (1..114).sumOf(Surahs::versesOf))
        assertEquals(listOf(7, 286, 129, 6), listOf(1, 2, 9, 114).map(Surahs::versesOf))
    }

    @Test
    fun `Bismillah comes once before every surah but the first and the ninth`() {
        for (surah in 1..114) {
            val list = Playlist.surah(surah, Surahs.versesOf(surah))
            assertEquals("Surah $surah", surah != 1 && surah != 9, list.first().isBismillah)
            assertEquals(1, list.count { it.file == "001001.mp3" }.coerceAtLeast(if (surah == 9) 1 else 0))
            assertEquals((1..Surahs.versesOf(surah)).toList(), list.filter { !it.isBismillah }.map { it.ayah })
        }
        assertFalse(Playlist.surah(9, 129).any { it.file == "001001.mp3" })
    }

    @Test
    fun `translation alone and in turns`() {
        val turns = Playlist.surah(112, 4, listening = Listening.BOTH)
        assertTrue(turns.first().isBismillah)
        assertEquals(listOf(1 to false, 1 to true, 2 to false, 2 to true), turns.drop(1).take(4).map { it.ayah to it.isTranslation })
        val only = Playlist.surah(112, 4, listening = Listening.TRANSLATION)
        assertTrue(only.size == 4 && only.all { it.isTranslation })
    }

    @Test
    fun `Arabic, translation and tafsir in turn`() {
        val all = Playlist.surah(112, 4, listening = Listening.ALL)
        assertTrue(all.first().isBismillah)
        assertEquals(listOf(Track(112, 1), Track(112, 1, isTranslation = true), Track(112, 1, isTafsir = true), Track(112, 2)), all.drop(1).take(4))
        assertEquals(1 + 3 * 4, all.size)
        val only = Playlist.surah(112, 4, listening = Listening.TAFSIR)
        assertTrue(only.size == 4 && only.all { it.isTafsir && it.isSpoken })
        assertEquals(3, Playlist.verse(app.hamrah.prayer.data.AyahRef(2, 255), Listening.ALL).size)
    }

    @Test
    fun `Quran and tafsir without the translation`() {
        val both = Playlist.surah(112, 4, listening = Listening.ARABIC_TAFSIR)
        assertTrue(both.first().isBismillah)
        assertEquals(listOf(Track(112, 1), Track(112, 1, isTafsir = true), Track(112, 2)), both.drop(1).take(3))
        assertTrue(both.none { it.isTranslation })
        // Kept by name on the phones: a choice of an older version is still found.
        assertTrue(Listening.entries.map { it.name }.containsAll(listOf("ARABIC", "TRANSLATION", "BOTH", "ALL", "TAFSIR")))
    }

    @Test
    fun `beginning in the middle leaves the Bismillah out`() {
        val list = Playlist.surah(2, 286, from = 255)
        assertEquals("002255.mp3", list.first().file)
        assertEquals("002286.mp3", list.last().file)
        assertTrue(list.none { it.isBismillah })
    }
}