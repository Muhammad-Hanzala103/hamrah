// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.AppContainer
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.core.time.PrayerSchedule
import app.hamrah.prayer.data.Fast
import app.hamrah.prayer.data.FastKind
import app.hamrah.prayer.data.HealthDay
import app.hamrah.prayer.data.Pauses
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.PrayerEntry
import app.hamrah.prayer.data.PrayerStats
import app.hamrah.prayer.data.Reports
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.Span
import app.hamrah.prayer.data.Totals
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext

internal fun spanLabel(span: Span) = when (span) {
    Span.DAY -> R.string.span_day
    Span.WEEK -> R.string.span_week
    Span.MONTH -> R.string.span_month
    Span.YEAR -> R.string.span_year
    Span.ALL -> R.string.span_all
}

/** Everything a report is made of, as it is on this phone. */
internal class Records(val entries: List<PrayerEntry>, val fasts: List<Fast>, val health: List<HealthDay>, val pauses: Pauses)

@Composable
internal fun recordsOf(owner: Person): Records? {
    val container = LocalContext.current.container
    val flow = remember(owner) { flowOfRecords(container, owner) }
    val records by flow.collectAsStateWithLifecycle(null)
    return records
}

internal fun flowOfRecords(container: AppContainer, owner: Person) = combine(
    container.prayers.observeAll(owner.id), container.modules.fasts(owner.id), container.modules.health(owner.id), container.pauses.pauses, ::Records,
)

/** Totals with everything that was not expected left out. For the owner's own eyes only. */
internal fun totalsOf(records: Records, days: ClosedRange<LocalDate>, state: TrackerState, schedule: PrayerSchedule, settings: Settings): Totals {
    val quiet = records.pauses.days(schedule.zone, state.today).flatMapTo(mutableSetOf()) { listOf(it.minusDays(1), it, it.plusDays(1)) }
    fun windowOf(day: LocalDate, prayer: Prayer) = schedule.window(prayer, schedule.times(day, settings.place))
    return Reports.totals(
        records.entries, days,
        isOver = { day, prayer -> day < state.today || (day == state.today && windowOf(day, prayer).end <= state.now) },
        isExempt = { day, prayer -> day in quiet && records.pauses.touches(windowOf(day, prayer)) },
    )
}

@Composable
internal fun rangeLabel(span: Span, days: ClosedRange<LocalDate>): String {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.dateLocale()
    return when (span) {
        Span.DAY -> context.formatDate(days.start)
        Span.MONTH -> DateTimeFormatter.ofPattern("LLLL yyyy", locale).format(days.start)
        Span.YEAR -> "${days.start.year}"
        else -> context.formatDate(days.start) + " – " + context.formatDate(days.endInclusive)
    }
}

/** Prayers, fasts, health and the streak around one day. */
@Composable
internal fun ReportCard(day: LocalDate, span: Span, records: Records, state: TrackerState, settings: Settings, onSpan: (Span) -> Unit) {
    val schedule = LocalContext.current.container.schedule
    val open = LocalOpen.current
    val first = records.entries.minOfOrNull { it.date }
    val until = minOf(day, state.today)
    val days = Reports.range(span, until, state.today, first)
    val totals by produceState<Totals?>(null, records, days, state.now, settings) {
        value = withContext(Dispatchers.Default) { totalsOf(records, days, state, schedule, settings) }
    }
    InfoCard(R.string.report_title, R.drawable.art_scroll) {
        Segments(Span.entries, span, { stringResource(spanLabel(it)) }, onSpan)
        Text(rangeLabel(span, days), style = MaterialTheme.typography.titleMedium)
        totals?.let { TotalRows(it) }
        if (span != Span.DAY) PrayerChart(records.entries, days, span)
        val streak = remember(records, until) {
            PrayerStats.of(records.entries.filter { it.date <= until }, until, records.pauses.days(schedule.zone, until)).streakDays
        }
        InfoRow(R.string.streak_then, stringResource(R.string.days_value, streak))
        FastRows(records.fasts, days)
        HealthRows(records.health.filter { it.date in days }, span)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton({ open(Page.SHARE, "report:${span.name}:$until") }) { Text(stringResource(R.string.share)) }
        }
    }
}

@Composable
private fun TotalRows(totals: Totals) {
    if (totals.expected == 0) {
        Text(stringResource(R.string.report_nothing), color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        val percent = totals.onTime * 100 / totals.expected
        Text(ltr("$percent%"), style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
        Text(
            stringResource(R.string.report_on_time, totals.onTime, totals.expected), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        InfoRow(R.string.qaza_done, "${totals.madeUp}")
        InfoRow(R.string.qaza_due, "${totals.due}")
        InfoRow(R.string.report_open, "${totals.open}")
    }
    InfoRow(R.string.prayer_witr, "${totals.witr}")
    InfoRow(R.string.nafl_prayers, "${totals.nafl}")
}

/** Prayers on time: per day in a week or month, per month in a year, per year for everything. */
@Composable
private fun PrayerChart(entries: List<PrayerEntry>, days: ClosedRange<LocalDate>, span: Span) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.dateLocale()
    val perDay = remember(entries, days) { Reports.perDay(entries, days) }
    val unknown = stringResource(R.string.no_entry)
    fun bar(label: String, name: String, value: Int?) = Bar(label, value, "$name: ${value ?: unknown}")
    val bars = when (span) {
        Span.WEEK, Span.MONTH -> perDay.map { (date, count) ->
            bar(if (span == Span.WEEK) DateTimeFormatter.ofPattern("EEE", locale).format(date) else "${date.dayOfMonth}", context.formatDate(date), count)
        }
        else -> perDay.groupBy { (date, _) -> if (span == Span.YEAR) YearMonth.from(date) else YearMonth.of(date.year, 1) }.map { (month, list) ->
            val known = list.mapNotNull { it.second }
            val name = if (span == Span.YEAR) DateTimeFormatter.ofPattern("LLL", locale).format(month) else "${month.year}"
            bar(name, name, known.sum().takeIf { known.isNotEmpty() })
        }
    }
    Text(stringResource(R.string.report_chart), style = MaterialTheme.typography.titleSmall)
    BarChart(bars, if (span == Span.WEEK || span == Span.MONTH) Prayer.farz.size else bars.maxOfOrNull { it.value ?: 0 } ?: 0)
}

@Composable
private fun FastRows(fasts: List<Fast>, days: ClosedRange<LocalDate>) {
    val inside = fasts.filter { fast -> fast.date?.let { it in days } == true }
    if (inside.isEmpty()) return
    Text(stringResource(R.string.fasts_title), style = MaterialTheme.typography.titleSmall)
    listOf(FastKind.RAMADAN, FastKind.QAZA, FastKind.NAFL, FastKind.MISSED, FastKind.EXCUSED).forEach { kind ->
        val count = inside.count { it.kind == kind }
        if (count > 0) InfoRow(fastLabel(kind), "$count")
    }
}

/** Averages only over days with an entry, and it says how many those are. */
@Composable
private fun HealthRows(health: List<HealthDay>, span: Span) {
    if (health.isEmpty()) return
    fun average(value: (HealthDay) -> Int): Int? = health.map(value).filter { it > 0 }.takeIf { it.isNotEmpty() }?.average()?.toInt()
    Text(
        stringResource(R.string.health_title) + if (span == Span.DAY) "" else " · " + stringResource(R.string.report_average, health.size),
        style = MaterialTheme.typography.titleSmall,
    )
    average { it.waterGlasses }?.let { InfoRow(R.string.water, "$it") }
    average { it.sleepMinutes }?.let { InfoRow(R.string.sleep, stringResource(R.string.hours_value, hours(it))) }
    average { it.walkMinutes }?.let { InfoRow(R.string.walk, stringResource(R.string.minutes_value, "$it")) }
    average { it.steps }?.let { InfoRow(R.string.steps, "$it") }
}