// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import app.hamrah.prayer.core.time.Prayer
import java.time.LocalDate

data class PrayerStats(val streakDays: Int, val onTime: Int, val qazaDone: Int, val qazaDue: Int) {
    companion object {
        /** The longest row of days with all five on time; exempt days neither add nor break. */
        fun longest(entries: List<PrayerEntry>, pausedDays: Set<LocalDate> = emptySet()): Int {
            val full = Reports.fullDays(entries).sorted()
            var best = 0
            var run = 0
            var before: LocalDate? = null
            for (day in full) {
                val joined = before?.let { last -> generateSequence(last.plusDays(1)) { it.plusDays(1) }.takeWhile { it < day }.all { it in pausedDays } } == true
                run = if (joined) run + 1 else 1
                best = maxOf(best, run)
                before = day
            }
            return best
        }

        /**
         * The streak counts days on which all five farz prayers were on time. An unfinished
         * [today] does not break it, and [pausedDays] are skipped without breaking it.
         */
        fun of(entries: List<PrayerEntry>, today: LocalDate, pausedDays: Set<LocalDate> = emptySet()): PrayerStats {
            val farz = entries.filter { it.prayer.isFarz }
            val completeDays = farz.filter { it.status == PrayerStatus.ADA }
                .groupBy { it.date }
                .filterValues { it.size == Prayer.farz.size }
                .keys

            var streak = 0
            val earliest = completeDays.minOrNull()
            if (earliest != null) {
                var day = if (today in completeDays) today else today.minusDays(1)
                while (day >= earliest && (day in completeDays || day in pausedDays)) {
                    if (day in completeDays) streak++
                    day = day.minusDays(1)
                }
            }
            return PrayerStats(
                streakDays = streak,
                onTime = farz.count { it.status == PrayerStatus.ADA },
                qazaDone = entries.count { it.status == PrayerStatus.QAZA_DONE },
                qazaDue = entries.count { it.status == PrayerStatus.QAZA_DUE },
            )
        }
    }
}
