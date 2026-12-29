// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import app.hamrah.prayer.core.time.Prayer
import java.time.DayOfWeek
import java.time.LocalDate

enum class RakatKind { SUNNAT_MUAKKADAH, SUNNAT_GHAIR, FARZ, WAJIB, NAFL }

data class RakatPart(val kind: RakatKind, val count: Int)

/** Rakats in the order they are prayed, after Bahar e Shariat, part 4. */
object Rakats {
    private fun parts(vararg parts: Pair<RakatKind, Int>) = parts.map { RakatPart(it.first, it.second) }
    private val MUAKKADAH = RakatKind.SUNNAT_MUAKKADAH
    private val GHAIR = RakatKind.SUNNAT_GHAIR

    fun of(prayer: Prayer, date: LocalDate): List<RakatPart> = when (prayer) {
        Prayer.FAJR -> parts(MUAKKADAH to 2, RakatKind.FARZ to 2)
        Prayer.ZUHR -> if (date.dayOfWeek == DayOfWeek.FRIDAY) {
            parts(MUAKKADAH to 4, RakatKind.FARZ to 2, MUAKKADAH to 4, MUAKKADAH to 2, RakatKind.NAFL to 2)
        } else {
            parts(MUAKKADAH to 4, RakatKind.FARZ to 4, MUAKKADAH to 2, RakatKind.NAFL to 2)
        }
        Prayer.ASR -> parts(GHAIR to 4, RakatKind.FARZ to 4)
        Prayer.MAGHRIB -> parts(RakatKind.FARZ to 3, MUAKKADAH to 2, RakatKind.NAFL to 2)
        Prayer.ISHA -> parts(
            GHAIR to 4, RakatKind.FARZ to 4, MUAKKADAH to 2, RakatKind.NAFL to 2, RakatKind.WAJIB to 3, RakatKind.NAFL to 2,
        )
        Prayer.WITR -> parts(RakatKind.WAJIB to 3)
        Prayer.TAHAJJUD -> parts(RakatKind.NAFL to 8)
        Prayer.ISHRAQ -> parts(RakatKind.NAFL to 2)
        Prayer.CHASHT -> parts(RakatKind.NAFL to 4)
        Prayer.AWWABEEN -> parts(RakatKind.NAFL to 6)
    }
}

/** Nafl prayers with a reason of their own. Stored by name: never rename an entry. [topic] explains how it is prayed. */
enum class NaflKind(val rakats: Int, val topic: String) {
    SHUKR(2, "nafl_shukr"),
    TAWBAH(2, "nafl_tawbah"),
    HAJAT(2, "nafl_hajat"),
    ISTIKHARA(2, "nafl_istikhara"),
    TAHIYYATUL_WUDU(2, "nafl_tahiyya"),
    TAHIYYATUL_MASJID(2, "nafl_tahiyya"),
    TASBEEH(4, "tasbeeh"),
    SAFAR(2, "nafl_safar"),
    KUSUF(2, "nafl_kusuf"),
    KHUSUF(2, "nafl_kusuf"),
    ISTISQA(2, "nafl_istisqa"),
    OTHER(2, "nafl"),
}
