// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reads the real assets, so a damaged or incomplete text can never ship. */
class LibraryTest {
    private val library = Library({ File("src/main/assets/$it").inputStream() })

    @Test
    fun `quran is complete`() = runTest {
        val quran = library.quran()
        assertEquals((1..114).toList(), quran.keys.sorted())
        assertEquals(6236, quran.values.sumOf { it.size })
        for ((surah, ayahs) in quran) {
            assertEquals("surah $surah", (1..ayahs.size).toList(), ayahs.map { it.number })
            assertTrue(ayahs.all { it.arabic.isNotBlank() && it.translation.isEmpty() })
        }
        val lengths = mapOf(1 to 7, 2 to 286, 9 to 129, 18 to 110, 36 to 83, 55 to 78, 67 to 30, 108 to 3, 114 to 6)
        for ((surah, length) in lengths) assertEquals("surah $surah", length, quran.getValue(surah).size)
    }

    @Test
    fun `surah names cover the whole quran without repeats`() {
        assertEquals(114, Surahs.all.size)
        assertEquals(114, Surahs.all.distinctBy { it.arabic }.size)
        assertEquals("Ar-Rahman", Surahs.of(55).latin)
        assertEquals("An-Nas", Surahs.of(114).latin)
    }

    @Test
    fun `hadith books match the index`() = runTest {
        val index = library.hadithIndex()
        for (book in index.books) {
            val hadiths = library.hadiths(book.id)
            assertEquals(book.name, book.count, hadiths.size)
            assertEquals(book.name, hadiths.size, hadiths.distinctBy { it.n }.size)
        }
    }

    @Test
    fun `every daily hadith has all three texts and does not repeat within the cycle`() = runTest {
        val index = library.hadithIndex()
        val byBook = index.daily.map { it.book }.distinct().associateWith { library.hadiths(it).associateBy(Hadith::n) }
        for (ref in index.daily) {
            val hadith = byBook.getValue(ref.book).getValue(ref.n)
            assertTrue(hadith.ar.isNotBlank() && hadith.ur.isNotBlank() && hadith.en.isNotBlank())
        }
        val start = LocalDate.of(2026, 12, 25)
        val cycle = List(index.daily.size) { index.of(start.plusDays(it.toLong())) }
        assertEquals(index.daily.size, cycle.distinct().size)
    }

    @Test
    fun `ayah references survive storage`() {
        assertEquals(AyahRef(2, 255), AyahRef.parse(AyahRef(2, 255).toString()))
        assertEquals(null, AyahRef.parse("damaged"))
    }
}
