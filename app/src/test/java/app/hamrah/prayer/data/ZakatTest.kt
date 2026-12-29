// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ZakatTest {
    private fun due(input: ZakatInput) = Zakat.of(input).due

    @Test
    fun `gold alone counts from seven and a half tola`() {
        assertEquals(0.0, due(ZakatInput(goldTola = 7.4, goldPrice = 400_000.0)), 0.01)
        assertEquals(75_000.0, due(ZakatInput(goldTola = 7.5, goldPrice = 400_000.0)), 0.01)
    }

    @Test
    fun `mixed wealth is measured by silver`() {
        val input = ZakatInput(goldTola = 1.0, goldPrice = 400_000.0, silverPrice = 5_000.0, money = 1_000.0)
        assertEquals(262_500.0, Zakat.of(input).nisab!!, 0.01)
        assertEquals(10_025.0, due(input), 0.01)
    }

    @Test
    fun `debts are taken off first and may leave nothing`() {
        val input = ZakatInput(silverPrice = 5_000.0, money = 300_000.0, debts = 50_000.0)
        assertEquals(0.0, due(input), 0.01)
        assertEquals(0.0, Zakat.of(input.copy(debts = 900_000.0)).wealth, 0.01)
    }

    @Test
    fun `without a price there is no answer`() {
        assertNull(Zakat.of(ZakatInput(money = 500_000.0)).nisab)
    }

    @Test
    fun `every kind of wealth counts and what was given in advance is taken off`() {
        val input = ZakatInput(
            silverPrice = 5_000.0, money = 100_000.0, lent = 50_000.0, goods = 200_000.0, property = 1_000_000.0, shares = 50_000.0,
            debts = 60_000.0, unpaid = 40_000.0, given = 10_000.0,
        )
        val result = Zakat.of(input)
        assertEquals(1_400_000.0, result.besides, 0.01)
        assertEquals(100_000.0, result.owed, 0.01)
        assertEquals(1_300_000.0 / 40, result.due, 0.01)
        assertEquals(1_300_000.0 / 40 - 10_000, result.left, 0.01)
        assertEquals(0.0, Zakat.of(input.copy(given = 900_000.0)).left, 0.01)
    }

    @Test
    fun `goods beside gold bring the nisab of silver`() {
        assertEquals(262_500.0, Zakat.of(ZakatInput(goldTola = 1.0, goldPrice = 400_000.0, silverPrice = 5_000.0, goods = 1.0)).nisab!!, 0.01)
    }

    @Test
    fun `goats by the letter of Abu Bakr`() {
        val expected = mapOf(39 to 0, 40 to 1, 120 to 1, 121 to 2, 200 to 2, 201 to 3, 399 to 3, 400 to 4, 499 to 4, 500 to 5)
        for ((count, due) in expected) assertEquals("$count", due, Livestock.goats(count))
    }

    @Test
    fun `cows by thirties and forties`() {
        val expected = mapOf(
            29 to (0 to 0), 30 to (1 to 0), 39 to (1 to 0), 40 to (0 to 1), 59 to (0 to 1), 60 to (2 to 0), 70 to (1 to 1), 80 to (0 to 2),
            90 to (3 to 0), 100 to (2 to 1), 110 to (1 to 2),
        )
        for ((count, due) in expected) assertEquals("$count", due, Livestock.cows(count))
        for (count in 60..600) Livestock.cows(count).let { (one, two) -> assertEquals(count / 10, one * 3 + two * 4) }
    }

    @Test
    fun `camels by the letter of Abu Bakr, and above 120 the Hanafi count`() {
        fun due(goats: Int, vararg years: Pair<Int, Int>) = Livestock.Camels(goats, mapOf(*years))
        val expected = mapOf(
            4 to due(0), 5 to due(1), 24 to due(4), 25 to due(0, 1 to 1), 35 to due(0, 1 to 1), 36 to due(0, 2 to 1), 46 to due(0, 3 to 1), 61 to due(0, 4 to 1),
            76 to due(0, 2 to 2), 91 to due(0, 3 to 2), 120 to due(0, 3 to 2), 124 to due(0, 3 to 2), 125 to due(1, 3 to 2), 144 to due(4, 3 to 2),
            145 to due(0, 3 to 2, 1 to 1), 150 to due(0, 3 to 3), 155 to due(1, 3 to 3), 175 to due(0, 3 to 3, 1 to 1), 186 to due(0, 3 to 3, 2 to 1),
            196 to due(0, 3 to 4), 200 to due(0, 3 to 4), 246 to due(0, 3 to 5), 250 to due(0, 3 to 5),
        )
        for ((count, camels) in expected) assertEquals("$count", camels, Livestock.camels(count))
    }

    @Test
    fun `a tenth from rain, half of it from the pump, each on the own share`() {
        assertEquals(UshrResult(10, 100.0, 10.0, 39_000.0), Ushr.of(100.0, 3_900.0, Watering.NATURE))
        assertEquals(5.0, Ushr.of(100.0, 0.0, Watering.EFFORT).amount, 1e-9)
        assertEquals(5, Ushr.of(1.0, 0.0, Watering.BOTH).percent)
        assertEquals(10, Ushr.of(1.0, 0.0, Watering.MOSTLY_NATURE).percent)
        assertEquals(5.0, Ushr.of(100.0, 0.0, Watering.NATURE, share = 50.0).amount, 1e-9)
    }

    @Test
    fun `fitrana by the price of wheat`() {
        assertEquals(288.0, Fitrana.of(1, 150.0), 1e-9)
        assertEquals(1_728.0, Fitrana.of(6, 150.0), 1e-9)
    }
}
