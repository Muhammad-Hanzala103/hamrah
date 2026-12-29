// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.audio

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RomanUrduTest {
    private val roman = File("src/main/assets/roman-urdu.txt").useLines { RomanUrdu.parse(it) }

    @Test
    fun `an Urdu voice gets Urdu letters`() {
        val said = roman.toUrdu("Aap ki namaz ka waqt 5 baje hai. Kya aap roza rakhna chahte hain?")
        assertFalse(said, said.any { it in 'a'..'z' || it in 'A'..'Z' })
        for (word in listOf("آپ", "نماز", "وقت", "5", "ہے۔", "روزہ", "ہیں؟")) assertTrue("$word in $said", word in said)
    }

    @Test
    fun `an unknown word is written by its sound`() {
        assertEquals("شبلک", roman.toUrdu("Shiblik"))
        assertEquals("times and shares keep their point", "3.5", roman.toUrdu("3.5"))
    }

    @Test
    fun `Roman Urdu is told from English`() {
        assertTrue(roman.isRoman("Aaj ki namaz abhi baqi hai."))
        assertFalse(roman.isRoman("The prayer of today is still open."))
        assertFalse(roman.isRoman("5:41"))
    }
}
