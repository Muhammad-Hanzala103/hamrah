// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {
    private fun trip(
        km: Int = 120,
        hometown: Boolean = false,
        stay: Int = 3,
        arrived: Boolean = false,
        returning: Boolean = false,
        returned: Boolean = false,
    ) = Trip(
        "t", "me", "Islamabad", "Multan", km, hometown, stay, Instant.EPOCH,
        Instant.EPOCH.takeIf { arrived }, Instant.EPOCH.takeIf { returning },
        Instant.EPOCH.takeIf { returned }, Instant.EPOCH,
    )

    @Test
    fun `safar rulings follow distance, stay and hometown`() {
        assertEquals(SafarRuling.QASR, SafarRules.ruling(trip()))
        assertEquals(SafarRuling.FULL_SHORT_DISTANCE, SafarRules.ruling(trip(km = 84)))
        assertEquals(SafarRuling.QASR, SafarRules.ruling(trip(km = 98)))
        assertEquals(SafarRuling.QASR, SafarRules.ruling(trip(arrived = true, stay = 14)))
        assertEquals(SafarRuling.FULL_LONG_STAY, SafarRules.ruling(trip(arrived = true, stay = 15)))
        assertEquals(SafarRuling.QASR, SafarRules.ruling(trip(hometown = true)))
        assertEquals(SafarRuling.FULL_HOMETOWN, SafarRules.ruling(trip(hometown = true, arrived = true)))
        assertEquals(
            SafarRuling.QASR,
            SafarRules.ruling(trip(hometown = true, arrived = true, returning = true)),
        )
        assertEquals(
            SafarRuling.FULL_FINISHED,
            SafarRules.ruling(trip(arrived = true, returning = true, returned = true)),
        )
    }

    @Test
    fun `missing or doubtful numbers are named and not guessed`() {
        assertEquals(SafarRuling.UNSURE_DISTANCE, SafarRules.ruling(trip(km = SafarRules.UNKNOWN)))
        assertEquals(SafarRuling.UNSURE_NEAR_LIMIT, SafarRules.ruling(trip(km = 91)))
        assertEquals(SafarRuling.UNSURE_NEAR_LIMIT, SafarRules.ruling(trip(km = 92)))
        assertEquals(SafarRuling.UNSURE_STAY, SafarRules.ruling(trip(arrived = true, stay = SafarRules.UNKNOWN)))
        // What is certain without the missing number is said.
        assertEquals(SafarRuling.FULL_HOMETOWN, SafarRules.ruling(trip(km = SafarRules.UNKNOWN, hometown = true, arrived = true)))
        assertEquals(SafarRuling.FULL_LONG_STAY, SafarRules.ruling(trip(km = 91, arrived = true, stay = 20)))
        assertEquals(SafarRuling.QASR, SafarRules.ruling(trip(stay = SafarRules.UNKNOWN)))
    }

    @Test
    fun `a planned trip changes nothing before it starts`() {
        val leaving = Instant.ofEpochSecond(1_000_000)
        val planned = trip().copy(departedAt = leaving)
        assertEquals(SafarRuling.FULL_PLANNED, SafarRules.ruling(planned, leaving.minusSeconds(1)))
        assertEquals(SafarRuling.QASR, SafarRules.ruling(planned, leaving))
        assertTrue(planned.isInOrder())
        assertFalse(planned.copy(arrivedAt = leaving.minusSeconds(60)).isInOrder())
    }

    @Test
    fun `bmi needs both numbers`() {
        assertEquals(22.86, Bmi.of(70_000, 175)!!, 0.01)
        assertNull(Bmi.of(70_000, 0))
    }

    @Test
    fun `next birthday includes the day itself and rolls over after it`() {
        val born = LocalDate.of(1990, 4, 12)
        val birthday = LocalDate.of(2027, 4, 12)
        assertEquals(birthday, Birthdays.next(born, LocalDate.of(2026, 12, 24)))
        assertEquals(birthday, Birthdays.next(born, birthday))
        assertEquals(LocalDate.of(2028, 4, 12), Birthdays.next(born, birthday.plusDays(1)))
        assertEquals("the 29th in a common year", LocalDate.of(2027, 2, 28), Birthdays.next(LocalDate.of(2004, 2, 29), LocalDate.of(2027, 1, 1)))
        assertEquals(listOf(12, 13), listOf(birthday.minusDays(1), birthday).map { Birthdays.age(LocalDate.of(2014, 4, 12), it) })
    }
}
