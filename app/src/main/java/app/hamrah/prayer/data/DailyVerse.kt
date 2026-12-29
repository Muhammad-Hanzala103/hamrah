// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import java.time.LocalDate

/** Short verses about prayer, remembrance and hope, by their place in the Quran text of the app. */
object DailyVerse {
    val all: List<AyahRef> = listOf(
        "2:43", "2:152", "2:153", "2:186", "2:238", "3:200", "7:205", "11:114", "13:28", "14:40", "17:78", "20:14", "23:1", "23:2",
        "29:45", "33:41", "39:53", "40:60", "50:16", "57:4", "65:3", "87:14", "87:15", "94:5", "94:6", "96:19", "103:3", "108:2",
    ).mapNotNull(AyahRef::parse)

    /** The same for both people; [turn] gives the prayers of one day different verses. */
    fun of(date: LocalDate, turn: Int = 0): AyahRef = all[Math.floorMod(date.toEpochDay() * 6 + turn, all.size.toLong()).toInt()]
}