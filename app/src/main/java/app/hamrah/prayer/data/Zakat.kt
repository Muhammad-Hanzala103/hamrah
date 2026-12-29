// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import app.hamrah.prayer.core.Native
import kotlin.math.floor

/** Amounts in the money of the person, weights and prices per tola. */
data class ZakatInput(
    val goldTola: Double = 0.0,
    val goldPrice: Double = 0.0,
    val silverTola: Double = 0.0,
    val silverPrice: Double = 0.0,
    /** Cash at home and at the bank, foreign money, prize bonds. */
    val money: Double = 0.0,
    /** Lent out or paid into a committee, and sure to come back. */
    val lent: Double = 0.0,
    /** Goods for trade at what they would sell for today. */
    val goods: Double = 0.0,
    /** Land, houses and vehicles that were bought to be sold again. */
    val property: Double = 0.0,
    val shares: Double = 0.0,
    val debts: Double = 0.0,
    /** Zakat of earlier years that was never given is a debt as well. */
    val unpaid: Double = 0.0,
    /** Given in advance for this year. */
    val given: Double = 0.0,
) {
    val besides: Double get() = money + lent + goods + property + shares
}

/** [due] is zero below the nisab, [left] is what remains of it after what was given in advance. */
data class ZakatResult(
    val gold: Double, val silver: Double, val besides: Double, val owed: Double, val wealth: Double, val nisab: Double?, val due: Double, val left: Double,
)

object Zakat {
    const val GOLD_NISAB_TOLA = 7.5
    const val SILVER_NISAB_TOLA = 52.5
    const val GRAMS_IN_TOLA = 11.664

    /** Of 24 parts; the price of pure gold is moved accordingly. */
    val KARATS = listOf(24, 22, 21, 18)

    /**
     * Hanafi rule: gold on its own counts from 7.5 tola; as soon as there is anything else beside
     * it, everything is added up and measured by the value of 52.5 tola of silver.
     */
    fun of(input: ZakatInput): ZakatResult {
        val owed = input.debts + input.unpaid
        val (wealth, nisab, due, left) = Native.zakat(
            doubleArrayOf(input.goldTola, input.goldPrice, input.silverTola, input.silverPrice, input.besides, owed, input.given),
        )
        return ZakatResult(
            input.goldTola * input.goldPrice, input.silverTola * input.silverPrice, input.besides, owed, wealth, nisab.takeUnless(Double::isNaN), due, left,
        )
    }
}

/** What is due on animals that graze freely for most of the year. */
object Livestock {
    /** Sheep and goats to give, one year old. */
    fun goats(count: Int): Int = Native.goats(count)

    /** For cows and buffaloes: how many calves of one year and how many of two. From sixty on by thirties and forties. */
    fun cows(count: Int): Pair<Int, Int> = Native.cows(count).let { it[0] to it[1] }

    /** For camels: goats, and she-camels by the years they have completed. */
    data class Camels(val goats: Int = 0, val byYears: Map<Int, Int> = emptyMap())

    /** The Hanafi count: above 120 it begins again beside two of three years, and from 150 on at every fifty. */
    fun camels(count: Int): Camels = Native.camels(count).let { due ->
        Camels(due[0], (1..4).filter { due[it] > 0 }.associateWith { due[it] })
    }
}

/** How a field gets its water. */
enum class Watering(val isHalf: Boolean) {
    /** Rain, river, stream or moisture of the ground. */
    NATURE(false),

    /** A pump or well of one's own, or water that is bought. */
    EFFORT(true),

    MOSTLY_NATURE(false),

    /** Both alike, or more by effort. */
    BOTH(true),
}

/** The share of a harvest; there is no nisab and no year, and nothing is taken off for costs. */
data class UshrResult(val percent: Int, val harvest: Double, val amount: Double, val value: Double)

object Ushr {
    /** [share] is the part of the harvest in percent that belongs to who asks: owner and tenant each give of their own. */
    fun of(harvest: Double, price: Double, watering: Watering, share: Double = 100.0): UshrResult {
        val percent = if (watering.isHalf) 5 else 10
        val own = harvest * share.coerceIn(0.0, 100.0) / 100
        val amount = own * percent / 100
        return UshrResult(percent, own, amount, amount * price)
    }
}

/** What is given for a person at Eid ul Fitr and for a fast that can never be made up. */
object Fitrana {
    const val WHEAT_KG = 1.92
    fun of(count: Int, priceOfKg: Double): Double = floor(count * WHEAT_KG * priceOfKg + 0.5)
}
