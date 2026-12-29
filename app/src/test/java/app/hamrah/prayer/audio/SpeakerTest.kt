// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeakerTest {
    @Test
    fun `long texts are cut without losing a word`() {
        val text = List(400) { "word$it" }.chunked(8).joinToString(". ") { it.joinToString(" ") }
        val pieces = chunks(text, limit = 200)
        assertTrue(pieces.size > 1 && pieces.all { it.length in 1..200 })
        assertEquals(text.split(" "), pieces.joinToString(" ").split(" "))
        assertEquals(500, chunks("x".repeat(500), limit = 100).sumOf { it.length })
        assertTrue(chunks("  ").isEmpty())
    }

    @Test
    fun `every sentence is a piece, and a reported letter leads to its word`() {
        val text = "First one. Second is here! 2. Third?"
        val pieces = piecesOf(Spoken(text, Voice.ENGLISH))
        assertEquals(listOf("First one.", "Second is here!", "2. Third?"), pieces.map { it.text })
        assertEquals(pieces.map { it.text }, pieces.map { text.substring(it.whole.start, it.whole.end) })
        // A reported letter leads to its word on the screen.
        val spot = pieces[1].spotAt(7)!!
        assertEquals("is", text.substring(spot.start, spot.end))
    }

    private fun follow(piece: Piece) = piece.words.map { word -> piece.spotAt(word.start)!!.let { it.shown.substring(it.start, it.end) } }

    @Test
    fun `Roman Urdu is followed word by word while its Urdu is read`() {
        val pieces = piecesOf(Spoken("نماز دین کا ستون ہے۔ زکوٰۃ مال کو پاک کرتی ہے۔", Voice.URDU, "Namaz deen ka sutoon hai. Zakat maal ko paak karti hai."))
        assertEquals(listOf("Namaz", "deen", "ka", "sutoon", "hai."), follow(pieces[0]))
        assertEquals(listOf("Zakat", "maal", "ko", "paak", "karti", "hai."), follow(pieces[1]))
        // One word more on one side does not throw the rest out of step.
        val more = piecesOf(Spoken("روزہ دار کے لیے دو خوشیاں ہیں", Voice.URDU, "Rozadar ke liye do khushiyan hain")).single()
        assertEquals(listOf("ke", "liye", "do", "khushiyan", "hain"), follow(more).takeLast(5))
        assertTrue(piecesOf(Spoken("بات۔", Voice.URDU, "")).size == 1)
    }

    @Test
    fun `Arabic inside of Urdu is read by the Arabic voice`() {
        val text = "پہلی آیت اَلْحَمْدُ لِلّٰہِ رَبِّ الْعٰلَمِیْنَ ہے جس میں اللّٰہ کی حمد ہے۔"
        val pieces = piecesOf(Spoken(text, Voice.URDU))
        assertEquals(listOf(Voice.URDU, Voice.ARABIC, Voice.URDU), pieces.map { it.voice })
        assertTrue(pieces[1].text.startsWith("اَلْحَمْدُ") && 'ہ' !in pieces[1].text)
        assertEquals("لِلّٰہِ", follow(pieces[1])[1])
        assertEquals(Voice.URDU, pieces[1].inMain().voice)
        assertEquals(listOf(Voice.ENGLISH, Voice.ARABIC, Voice.ENGLISH), piecesOf(Spoken("He said السلام عليكم to them", Voice.ENGLISH)).map { it.voice })
        assertEquals(listOf(Voice.ENGLISH, Voice.URDU), piecesOf(Spoken("In Urdu یہ کتاب ہے", Voice.ENGLISH)).map { it.voice })
    }

    @Test
    fun `the pace knows letters and pauses, not vowel signs`() {
        val piece = piecesOf(Spoken("بِسْمِ اللہ، آمین", Voice.ARABIC)).single()
        assertEquals(listOf(0, 3, 11), piece.words.map { it.before })
        assertEquals(15, piece.weight)
    }

    @Test
    fun `arabic voice gets arabic letters`() {
        assertEquals("اهدني.", forVoice(Spoken("اہدنی۔", Voice.ARABIC)))
        assertTrue("ﷺ" !in forVoice(Spoken("نبی ﷺ نے", Voice.URDU)))
    }

    @Test
    fun `speed moves in steps and stays inside of its limits`() {
        assertEquals(listOf(0.5f, 2f, 1f, 1.25f, 1f), listOf(0.1f, 9f, 1.02f, 1.24f, Float.NaN).map(ReadingSpeed::fit))
        assertEquals(listOf("0.5", "1", "1.05", "1.25", "2"), listOf(0.5f, 1f, 1.05f, 1.25f, 2f).map(ReadingSpeed::text))
        // From one end to the other with the buttons, without drifting.
        var speed = ReadingSpeed.SLOWEST
        repeat(30) { speed = ReadingSpeed.fit(speed + ReadingSpeed.STEP) }
        assertEquals(ReadingSpeed.FASTEST, speed)
        repeat(30) { speed = ReadingSpeed.fit(speed - ReadingSpeed.STEP) }
        assertEquals(ReadingSpeed.SLOWEST, speed)
    }
}
