// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeasuresTest {
    @Test
    fun `feet and inches come back as they were typed`() {
        for (feet in 3..7) for (inches in 0..11) {
            val cm = Height.toCm(feet, inches) ?: continue
            assertEquals("$feet ft $inches in", feet to inches, Height.toFeet(cm))
        }
        assertEquals(5 to 7, Height.toFeet(170))
        assertEquals(5 to 0, Height.toFeet(152))
    }

    @Test
    fun `impossible heights are refused`() {
        assertNull(Height.toCm(5, 12))
        assertNull(Height.toCm(5, -1))
        assertNull(Height.toCm(0, 0))
        assertNull(Height.toCm(9, 0))
    }

    @Test
    fun `weight takes a point or a comma`() {
        assertEquals(62_500, Weight.parse("62.5"))
        assertEquals(62_500, Weight.parse(" 62,5 "))
        assertEquals("62.5", Weight.show(62_500))
        assertEquals("70", Weight.show(70_000))
        for (wrong in listOf("", "abc", "5", "900", "-60", "1e999999999")) assertNull(wrong, Weight.parse(wrong))
    }

    @Test
    fun `steps begin with the first reading and survive a restart`() {
        val last = StepReading(12_000, LocalDate.of(2027, 1, 5))
        assertEquals(0, stepsSince(null, 12_000))
        assertEquals(800, stepsSince(last, 12_800))
        assertEquals(300, stepsSince(last, 300))
        assertTrue(stepsSince(last, Long.MAX_VALUE) <= 100_000)
    }
}