// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import app.hamrah.prayer.core.time.HijriCalendar
import app.hamrah.prayer.core.time.HijriDate
import java.time.LocalDate

object FastRules {
    /** Days of the last or present Ramadan before [today] without an entry. Nobody says that they were missed. */
    fun pending(fasts: List<Fast>, today: LocalDate, hijriOffsetDays: Int, exempt: Set<LocalDate> = emptySet()): List<LocalDate> {
        val known = fasts.mapNotNull { it.date }.toSet()
        fun isRamadan(day: LocalDate) = HijriCalendar.of(day, hijriOffsetDays).month == HijriCalendar.RAMADAN
        val last = generateSequence(today.minusDays(1)) { it.minusDays(1) }.take(355).firstOrNull(::isRamadan) ?: return emptyList()
        return generateSequence(last) { it.minusDays(1) }.takeWhile(::isRamadan).filter { it !in known && it !in exempt }.toList().reversed()
    }

    /** Both Eids and the three days after Eid ul Adha. */
    fun isForbidden(date: HijriDate): Boolean = (date.month == 10 && date.day == 1) || (date.month == 12 && date.day in 10..13)

    /** How many fasts still have to be made up. */
    fun due(fasts: List<Fast>): Int =
        (fasts.filter { it.kind.isOwed }.sumOf { it.count } - fasts.count { it.kind == FastKind.QAZA }).coerceAtLeast(0)
}
