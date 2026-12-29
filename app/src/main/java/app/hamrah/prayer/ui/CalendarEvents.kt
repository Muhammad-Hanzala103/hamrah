// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.HijriCalendar
import app.hamrah.prayer.core.time.IslamicDay
import app.hamrah.prayer.core.time.Occurrence
import app.hamrah.prayer.core.time.Surety
import app.hamrah.prayer.data.Section
import app.hamrah.prayer.data.Topic
import java.time.LocalDate

/** The days of the Islamic year that lie ahead, nearest first, with what is going on now on top. */
internal fun LazyListScope.comingDays(today: LocalDate, offset: Int, onShow: (LocalDate) -> Unit) {
    val all = HijriCalendar.upcoming(today, offset)
    item { Text(stringResource(R.string.hijri_estimate), style = MaterialTheme.typography.bodySmall) }
    items(all, key = { it.day.name }) { ComingDay(it, today, offset, onShow) }
}

@Composable
private fun ComingDay(coming: Occurrence, today: LocalDate, offset: Int, onShow: (LocalDate) -> Unit) {
    val context = LocalContext.current
    val day = coming.day
    val running = coming.isRunning(today)
    var expanded by rememberSaveable(day.name) { mutableStateOf(false) }
    HamrahCard(Modifier.animateContentSize(), onClick = { expanded = !expanded }, padding = 14.dp) {
        Text(stringResource(specialDayLabel(day)), style = MaterialTheme.typography.titleMedium)
        val dates = listOf(coming.start, coming.end).distinct().joinToString(" – ") { context.formatDate(it) }
        Text(dates, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Text(leftText(coming, today), color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.titleSmall)
        if (day.night && !running) {
            // The night before the day; for the odd nights the first of them.
            Text(stringResource(R.string.ca_from_sunset, context.formatDate(coming.start.minusDays(1))), style = MaterialTheme.typography.bodySmall)
        }
        SuretyNote(day)
        if (expanded) {
            Text(hijriText(HijriCalendar.of(coming.start, offset)), style = MaterialTheme.typography.titleSmall)
            DayTopic(day)
            TextButton({ onShow(if (running) today else coming.start) }) { Text(stringResource(R.string.ca_show_day)) }
        }
    }
}

/** "in 45 days · 1 month and 14 days", or until when something that is going on lasts. */
@Composable
internal fun leftText(coming: Occurrence, today: LocalDate): String {
    if (coming.isRunning(today)) {
        return if (coming.end == today) stringResource(R.string.today)
        else stringResource(R.string.ca_running, LocalContext.current.formatDate(coming.end))
    }
    val left = coming.daysLeft(today)
    val days = pluralStringResource(R.plurals.in_days, left, left)
    val (months, rest) = coming.monthsLeft(today)
    return if (months == 0) days else "$days · " + stringResource(R.string.ca_months_days, months, rest)
}

@Composable
private fun SuretyNote(day: IslamicDay) {
    val note = when (day.surety) {
        Surety.KNOWN -> return
        Surety.REPORTED -> if (day == IslamicDay.LAYLAT_UL_QADR) R.string.ca_odd_nights else R.string.ca_reported
        Surety.MONTH -> R.string.ca_month_only
    }
    Text(stringResource(note), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Which part of a year the list shows. */
internal enum class YearPart(val label: Int) { ALL(R.string.ev_all), PASSED(R.string.ev_passed), COMING(R.string.ca_coming) }

/** Everything of one Hijri year, month by month: what has passed, how long ago, and when it comes round again. */
internal fun LazyListScope.yearOfDays(today: LocalDate, offset: Int, year: Int, part: YearPart, onYear: (Int) -> Unit, onPart: (YearPart) -> Unit, onShow: (LocalDate) -> Unit) {
    val all = HijriCalendar.year(year, offset)
    val passed = all.count { it.isOver(today) }
    item(key = "head") {
        HamrahCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton(Glyphs.Back, stringResource(R.string.rz_year_before), { onYear(year - 1) }, enabled = year - 1 in HijriCalendar.YEARS)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.ca_year, year), style = MaterialTheme.typography.headlineSmall)
                    Text(
                        stringResource(R.string.ev_passed_left, passed, all.size - passed), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                    )
                }
                RoundIconButton(Glyphs.Forward, stringResource(R.string.rz_year_after), { onYear(year + 1) }, enabled = year + 1 in HijriCalendar.YEARS)
            }
            Segments(YearPart.entries, part, { stringResource(it.label) }, onPart)
            Text(stringResource(R.string.hijri_estimate), style = MaterialTheme.typography.bodySmall)
        }
    }
    val shown = when (part) {
        YearPart.ALL -> all
        YearPart.PASSED -> all.filter { it.isOver(today) }
        YearPart.COMING -> all.filter { !it.isOver(today) }
    }
    if (shown.isEmpty()) item(key = "none") { Text(stringResource(R.string.ev_none), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    shown.groupBy { it.day.month }.forEach { (month, days) ->
        item(key = "month$month") { SectionTitle(stringArrayResource(R.array.hijri_months)[month - 1]) }
        items(days, key = { it.day.name }) { DayOfYear(it, today, offset, year, onShow) }
    }
}

@Composable
private fun DayOfYear(at: Occurrence, today: LocalDate, offset: Int, shownYear: Int, onShow: (LocalDate) -> Unit) {
    val context = LocalContext.current
    val day = at.day
    val over = at.isOver(today)
    var expanded by rememberSaveable(day.name) { mutableStateOf(false) }
    HamrahCard(Modifier.animateContentSize(), onClick = { expanded = !expanded }, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatusDisc(over, 24.dp)
            Column(Modifier.weight(1f)) {
                Text(stringResource(specialDayLabel(day)), style = MaterialTheme.typography.titleMedium)
                val months = stringArrayResource(R.array.hijri_months)
                val name = if (day.surety == Surety.MONTH) months[day.month - 1] else "${day.day} ${months[day.month - 1]}"
                val first = day.year?.let { if (it < 0) stringResource(R.string.ca_before_hijrah, -it) else stringResource(R.string.ev_first_in, it) }
                Text(listOfNotNull(name, first).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(datesOf(at), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    if (over) agoText(at, today) else leftText(at, today),
                    color = if (over) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.secondary,
                    style = MaterialTheme.typography.titleSmall,
                )
            }
        }
        if (!expanded) return@HamrahCard
        SuretyNote(day)
        day.year?.let { first ->
            val since = shownYear - if (first < 0) first + 1 else first
            if (since > 0) Text(stringResource(R.string.ca_years_ago, since), style = MaterialTheme.typography.titleSmall)
        }
        DayTopic(day)
        val next = HijriCalendar.next(day, today, offset)
        val nextYear = HijriCalendar.of(next.start, offset).year
        Text(stringResource(R.string.ev_again), color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.titleSmall)
        (nextYear until nextYear + COMING_YEARS).filter { it in HijriCalendar.YEARS }.forEach { YearRow(day, it, offset) }
        Text(stringResource(R.string.ev_before), color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.titleSmall)
        (nextYear - 1 downTo nextYear - PAST_YEARS).filter { it in HijriCalendar.YEARS }.forEach { YearRow(day, it, offset) }
        TextButton({ onShow(if (at.isRunning(today)) today else at.start) }) { Text(stringResource(R.string.ca_show_day)) }
    }
}

private const val COMING_YEARS = 3
private const val PAST_YEARS = 6

@Composable
private fun YearRow(day: IslamicDay, year: Int, offset: Int) = InfoRow(stringResource(R.string.ca_year, year), datesOf(HijriCalendar.inYear(day, year, offset)))

@Composable
private fun datesOf(at: Occurrence): String {
    val context = LocalContext.current
    return listOf(at.start, at.end).distinct().joinToString(" – ") { context.formatDate(it) }
}

/** "45 days ago · 1 month and 14 days". */
@Composable
private fun agoText(at: Occurrence, today: LocalDate): String {
    val days = pluralStringResource(R.plurals.days_ago, at.daysAgo(today), at.daysAgo(today))
    val (months, rest) = at.monthsAgo(today)
    return if (months == 0) days else "$days · " + stringResource(R.string.ca_months_days, months, rest)
}

@Composable
private fun dayTopic(day: IslamicDay): Topic? {
    val library = LocalContext.current.container.library
    val topic by produceState<Topic?>(null, day) { value = library.topics(Section.DAYS).firstOrNull { it.id == day.name } }
    return topic
}

@Composable
private fun DayTopic(day: IslamicDay) {
    val language = textLanguage()
    dayTopic(day)?.let { topic ->
        TopicPoints(topic)
        ListenButton("day-${day.name}") { topic.entries.flatMap { it.spoken(language) } }
    }
}

/** What is special about a day, with its sources. */
@Composable
internal fun SpecialDay(day: IslamicDay) {
    Text(stringResource(specialDayLabel(day)), color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.titleLarge)
    SuretyNote(day)
    DayTopic(day)
}
