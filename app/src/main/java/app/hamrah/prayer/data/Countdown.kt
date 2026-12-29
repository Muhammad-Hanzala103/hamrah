// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import java.time.LocalDate
import java.time.Period
import java.time.temporal.ChronoUnit

enum class CountUnit { DAYS, MONTHS, YEARS }

/** The time until [end], split into whole units; what does not fit goes into the smaller ones. */
data class Countdown(val years: Int, val months: Int, val days: Int) {
    companion object {
        private val MARKS = listOf(365, 200, 100, 50, 30, 14, 7, 3, 1)

        fun of(today: LocalDate, end: LocalDate, unit: CountUnit): Countdown {
            if (end <= today) return Countdown(0, 0, 0)
            if (unit == CountUnit.DAYS) return Countdown(0, 0, ChronoUnit.DAYS.between(today, end).toInt())
            val left = Period.between(today, end)
            return if (unit == CountUnit.MONTHS) Countdown(0, left.toTotalMonths().toInt(), left.days) else Countdown(left.years, left.months, left.days)
        }

        /** The next round number of days that is still ahead, with its date. */
        fun nextMark(today: LocalDate, end: LocalDate): Pair<Int, LocalDate>? {
            val left = ChronoUnit.DAYS.between(today, end)
            return MARKS.firstOrNull { it < left }?.let { it to end.minusDays(it.toLong()) }
        }
    }
}