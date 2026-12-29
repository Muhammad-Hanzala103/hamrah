// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.assistant

import app.hamrah.prayer.data.TextSearch
import java.time.DateTimeException
import java.time.LocalDate

/** A day named in a question or a search: "12 December", "12/12/2026", "دسمبر 12", "kal". */
object SaidDate {
    private val MONTHS = listOf(
        "january jan janwari janvari جنوری يناير", "february feb farwari فروری فبراير", "march mar مارچ مارس", "april apr اپریل أبريل ابريل",
        "may mai مئی مايو", "june jun جون يونيو", "july jul julai جولائی يوليو", "august aug agast اگست أغسطس اغسطس",
        "september sep sept sitambar ستمبر سبتمبر", "october oct aktubar اکتوبر أكتوبر اكتوبر", "november nov nawambar نومبر نوفمبر",
        "december dec disambar دسمبر ديسمبر",
    ).map { names -> names.split(" ").map(TextSearch::normal).toSet() }
    private val TODAY = said("today aaj آج اليوم")
    private val YESTERDAY = said("yesterday kal کل أمس امس")
    private val BEFORE = said("parson پرسوں")
    private val NUMERIC = Regex("(\\d{1,4})[-/.](\\d{1,2})[-/.](\\d{1,4})")

    private fun said(text: String) = text.split(" ").map(TextSearch::normal).toSet()

    /** Written out as a date, not "today" or "yesterday". Without a year the latest such day up to [today] is meant. */
    fun exact(text: String, today: LocalDate): LocalDate? {
        val plain = latinDigits(text)
        NUMERIC.find(plain)?.let { found ->
            val (a, b, c) = found.destructured
            // Days come first here, as everywhere in Pakistan, unless the year does.
            return if (a.length == 4) dateOf(a.toInt(), b.toInt(), c.toInt()) else dateOf(if (c.length <= 2) 2000 + c.toInt() else c.toInt(), b.toInt(), a.toInt())
        }
        val words = TextSearch.normal(plain).split(" ")
        val at = words.indexOfFirst { word -> MONTHS.any { word in it } }
        if (at < 0) return null
        val month = MONTHS.indexOfFirst { words[at] in it } + 1
        val numbers = words.mapNotNull { it.removeSuffix("th").removeSuffix("st").removeSuffix("nd").removeSuffix("rd").toIntOrNull() }
        val day = numbers.firstOrNull { it in 1..31 } ?: return null
        val year = numbers.firstOrNull { it in 1900..2200 }
        if (year != null) return dateOf(year, month, day)
        return (0..4L).firstNotNullOfOrNull { back -> dateOf(today.year - back.toInt(), month, day)?.takeIf { it <= today } }
    }

    fun find(text: String, today: LocalDate): LocalDate? {
        exact(text, today)?.let { return it }
        val words = TextSearch.normal(text).split(" ")
        return when {
            words.any { it in BEFORE } -> today.minusDays(2)
            words.any { it in YESTERDAY } -> today.minusDays(1)
            words.any { it in TODAY } -> today
            else -> null
        }
    }

    private fun dateOf(year: Int, month: Int, day: Int) = try {
        LocalDate.of(year, month, day)
    } catch (_: DateTimeException) {
        null
    }

    private fun latinDigits(text: String) = buildString {
        for (char in text) append(if (char.isDigit()) '0' + Character.getNumericValue(char) else char)
    }
}