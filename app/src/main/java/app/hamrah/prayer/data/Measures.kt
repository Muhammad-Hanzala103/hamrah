// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import java.time.LocalDate
import kotlin.math.roundToInt

/** Heights are stored in whole centimetres; feet and inches are only another way to show them. */
object Height {
    private const val CM_PER_INCH = 2.54
    val RANGE = 90..230

    /** Feet and the inches left over. */
    fun toFeet(cm: Int): Pair<Int, Int> = (cm / CM_PER_INCH).roundToInt().let { it / 12 to it % 12 }

    /** Null for something that cannot be a height. An inch is longer than a centimetre, so nothing is lost on the way back. */
    fun toCm(feet: Int, inches: Int): Int? =
        if (inches !in 0..11) null else ((feet * 12 + inches) * CM_PER_INCH).roundToInt().takeIf { it in RANGE }
}

object Weight {
    private val GRAMS = 20_000..300_000

    /** Accepts a point or a comma; null when it cannot be a weight. */
    fun parse(text: String): Int? =
        text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.0..1000.0 }?.let { (it * 1000).roundToInt() }?.takeIf { it in GRAMS }

    fun show(grams: Int): String = (grams / 1000.0).toBigDecimal().stripTrailingZeros().toPlainString()
}

/** The phone counts steps since it was switched on; this turns that into steps of a day. */
data class StepReading(val counter: Long, val date: LocalDate)

/** Steps made since [last]. The first reading is only a starting point, and after a restart counting begins at zero. */
fun stepsSince(last: StepReading?, counter: Long): Int = when {
    last == null -> 0
    counter < last.counter -> counter
    else -> counter - last.counter
}.toLong().coerceIn(0, 100_000).toInt()