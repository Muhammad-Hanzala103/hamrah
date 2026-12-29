// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import android.content.Context
import android.content.res.Configuration
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.data.Surahs
import app.hamrah.prayer.data.TextLanguage
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Keeps figures and Latin text in their own order inside a right-to-left line. */
internal fun ltr(text: String) = "\u2066$text\u2069"

/** From left to right in every language, so the arrow always points at [to]. */
internal fun route(from: String, to: String) = ltr("\u2068$from\u2069 → \u2068$to\u2069")

/** Follows the phone's own 12 or 24 hour setting. */
fun Context.formatTime(instant: Instant): String {
    val pattern = if (DateFormat.is24HourFormat(this)) "HH:mm" else "h:mm a"
    val locale = resources.configuration.dateLocale()
    return ltr(DateTimeFormatter.ofPattern(pattern, locale).withZone(container.schedule.zone).format(instant))
}

fun Context.formatDate(date: LocalDate): String {
    val locale = resources.configuration.dateLocale()
    val pattern = if (locale.language in setOf("ur", "ar")) "EEE، d MMM yyyy" else "EEE, d MMM yyyy"
    return DateTimeFormatter.ofPattern(pattern, locale).format(date)
}

fun Context.prayerLabel(prayer: Prayer, date: LocalDate): String = getString(
    when (prayer) {
        Prayer.FAJR -> R.string.prayer_fajr
        Prayer.ZUHR ->
            if (date.dayOfWeek == DayOfWeek.FRIDAY) R.string.prayer_jummah else R.string.prayer_zuhr
        Prayer.ASR -> R.string.prayer_asr
        Prayer.MAGHRIB -> R.string.prayer_maghrib
        Prayer.ISHA -> R.string.prayer_isha
        Prayer.WITR -> R.string.prayer_witr
        Prayer.TAHAJJUD -> R.string.prayer_tahajjud
        Prayer.ISHRAQ -> R.string.prayer_ishraq
        Prayer.CHASHT -> R.string.prayer_chasht
        Prayer.AWWABEEN -> R.string.prayer_awwabeen
    },
)

@Composable
internal fun isRtl() = textLanguage().isRtl

@Composable
internal fun textLanguage() = LocalConfiguration.current.textLanguage()

internal fun Configuration.textLanguage(): TextLanguage = locales[0].let {
    when {
        it.language == "ar" -> TextLanguage.ARABIC
        it.language != "ur" -> TextLanguage.ENGLISH
        it.script == "Latn" -> TextLanguage.ROMAN
        else -> TextLanguage.URDU
    }
}

/** Names of days and months in Roman Urdu are the English ones. */
internal fun Configuration.dateLocale(): Locale = if (textLanguage() == TextLanguage.ROMAN) Locale.ENGLISH else locales[0]

@Composable
internal fun surahName(number: Int) = Surahs.name(number, textLanguage())

/** A line of name and figures, in the reading direction of the language. */
@Composable
private fun line(text: String) = if (isRtl()) "\u2067$text\u2069" else ltr(text)

@Composable
internal fun numberedSurah(number: Int) = line("$number. ${surahName(number)}")

@Composable
internal fun ayahLabel(surah: Int, ayah: Int) = line("${surahName(surah)} $ayah")
