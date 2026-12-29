// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PinGuardTest {
    @Test
    fun `guessing gets slower and slower`() {
        assertEquals(listOf(0L, 0L, 30L, 60L, 120L), listOf(0, 4, 5, 6, 7).map(PinGuard::waitSeconds))
        assertEquals(3600L, PinGuard.waitSeconds(12))
        assertEquals(3600L, PinGuard.waitSeconds(Int.MAX_VALUE))
    }

    @Test
    fun `the same pin gives the same hash only with the same salt`() {
        val salt = ByteArray(16) { 1 }
        assertArrayEquals(PinGuard.hash("1234", salt), PinGuard.hash("1234", salt))
        assertFalse(PinGuard.hash("1234", salt).contentEquals(PinGuard.hash("1235", salt)))
        assertFalse(PinGuard.hash("1234", salt).contentEquals(PinGuard.hash("1234", ByteArray(16) { 2 })))
    }
}