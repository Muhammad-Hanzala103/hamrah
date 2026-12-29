// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.HijriCalendar
import app.hamrah.prayer.core.time.HijriDate
import app.hamrah.prayer.core.time.IslamicDay
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.core.time.Season
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.PrayerStatus
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.Span
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.launch

/** Position of the report in the list, with the tabs above it. */
private const val REPORT_ITEM = 3

private const val REPORT = "report"

private enum class CalendarView(val label: Int) { MONTH(R.string.ca_month), COMING(R.string.ca_coming), HISTORY(R.string.ca_history) }

/** The day a link leads to: "day:2026-12-12", or the next one of an Islamic day as in "event:ASHURA". */
internal fun dayFor(target: String?, today: LocalDate, hijriOffset: Int): LocalDate? = when {
    target == null -> null
    target.startsWith("day:") -> runCatching { LocalDate.parse(target.substringAfter(":")) }.getOrNull()
    target.startsWith("event:") -> IslamicDay.entries.firstOrNull { it.name == target.substringAfter(":") }
        ?.let { maxOf(HijriCalendar.next(it, today, hijriOffset).start, today) }
    else -> null
}

/** Both calendars month by month, with the times and the own record of any day; what is coming and what once was. */
@Composable
fun CalendarScreen(
    owner: Person, today: LocalDate, state: TrackerState, settings: Settings, target: String? = null, onEditDay: (LocalDate) -> Unit = {},
) {
    val offset = settings.hijriOffsetDays
    val opened = remember(target) { dayFor(target, today, offset) }
    var chosenText by rememberSaveable { mutableStateOf((opened ?: today).toString()) }
    // Any day of the month that is shown.
    var shownText by rememberSaveable { mutableStateOf((opened ?: today).toString()) }
    var byHijri by rememberSaveable { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    var view by rememberSaveable { mutableStateOf(CalendarView.MONTH) }
    var span by rememberSaveable { mutableStateOf(if (target == REPORT) Span.WEEK else Span.DAY) }
    var eventYear by rememberSaveable { mutableStateOf(HijriCalendar.of(today, offset).year) }
    var yearPart by rememberSaveable { mutableStateOf(YearPart.ALL) }
    val records = recordsOf(owner)
    val doneOn = remember(records) {
        records?.entries.orEmpty().filter { it.prayer.isFarz && it.prayedAt != null }.groupingBy { it.date }.eachCount()
    }
    val list = rememberLazyListState(if (target == REPORT) REPORT_ITEM else if (opened != null) 2 else 0)
    val chosen = LocalDate.parse(chosenText)
    val shown = LocalDate.parse(shownText)
    fun show(day: LocalDate) {
        val inside = day.coerceIn(HijriCalendar.FIRST, HijriCalendar.LAST)
        chosenText = inside.toString()
        shownText = inside.toString()
        view = CalendarView.MONTH
    }
    val scope = rememberCoroutineScope()

    LazyColumn(
        Modifier.fillMaxSize(),
        state = list,
        contentPadding = pagePadding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { Segments(CalendarView.entries, view, { stringResource(it.label) }) { view = it } }
        when (view) {
            CalendarView.COMING -> comingDays(today, offset) { day ->
                show(day)
                scope.launch { list.scrollToItem(2) }
            }
            CalendarView.HISTORY -> yearOfDays(today, offset, eventYear, yearPart, { eventYear = it }, { yearPart = it }) { day ->
                show(day)
                scope.launch { list.scrollToItem(2) }
            }
            CalendarView.MONTH -> {
                item {
                    TwoCalendars(shown, byHijri, offset, today, { shownText = it.toString() }, { byHijri = it }, { choosing = true }, { show(today) }) { day ->
                        val islamic = HijriCalendar.of(day, offset)
                        DayCell(
                            if (byHijri) islamic.day else day.dayOfMonth, if (byHijri) day.dayOfMonth else islamic.day,
                            HijriCalendar.specialDay(islamic) != null, selected = day == chosen, isToday = day == today,
                            doneOn[day] ?: 0, daySpoken(day, islamic), Modifier.fillMaxWidth(),
                        ) { chosenText = day.toString() }
                    }
                }
                item { ChosenDay(chosen, today, owner, settings, onEditDay) }
                item {
                    if (records != null && chosen <= today) ReportCard(chosen, span, records, state, settings) { span = it }
                }
                item { CalendarNote(offset) }
            }
        }
    }
    if (choosing) DateDialog(chosen, ::show) { choosing = false }
}

/** Both dates and what falls on the day, for a screen reader. */
@Composable
private fun daySpoken(day: LocalDate, islamic: HijriDate): String {
    val special = HijriCalendar.specialDays(islamic).map { stringResource(specialDayLabel(it)) }
    return (listOf(LocalContext.current.formatDate(day), hijriText(islamic)) + special).joinToString(", ")
}

@Composable
internal fun hijriText(date: HijriDate) =
    stringResource(R.string.hijri_date, date.day, stringArrayResource(R.array.hijri_months)[date.month - 1], date.year)

/** Where the dates come from and how far they are moved. */
@Composable
private fun CalendarNote(offset: Int) {
    val open = LocalOpen.current
    HamrahCard(onClick = { open(Page.HIJRI, null) }, padding = 14.dp) {
        Text(stringResource(R.string.ca_source, ltr("%+d".format(offset))), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.hijri_estimate), style = MaterialTheme.typography.bodySmall)
    }
}

/** One month of either calendar; the small numbers are the day in the other one. */
@Composable
private fun TwoCalendars(
    shown: LocalDate, byHijri: Boolean, offset: Int, today: LocalDate, onShow: (LocalDate) -> Unit, onKind: (Boolean) -> Unit,
    onChoose: () -> Unit, onToday: () -> Unit, cell: @Composable (LocalDate) -> Unit,
) {
    val months = stringArrayResource(R.array.hijri_months)
    val locale = LocalConfiguration.current.dateLocale()
    fun go(day: LocalDate) = onShow(day.coerceIn(HijriCalendar.FIRST, HijriCalendar.LAST))
    val islamic = HijriCalendar.of(shown, offset)
    val first = if (byHijri) HijriCalendar.dateOf(islamic.copy(day = 1), offset) else shown.withDayOfMonth(1)
    val days = List(if (byHijri) HijriCalendar.monthLength(islamic.year, islamic.month) else shown.lengthOfMonth()) { first.plusDays(it.toLong()) }
    fun turned(by: Int) = if (byHijri) HijriCalendar.dateOf(HijriCalendar.plusMonths(islamic.copy(day = 1), by), offset) else shown.plusMonths(by.toLong())
    fun year(by: Int) = if (byHijri) "${islamic.year + by}" else "${shown.year + by}"
    val pattern = DateTimeFormatter.ofPattern("LLLL yyyy", locale)
    val own: String
    val other: String
    if (byHijri) {
        own = "${months[islamic.month - 1]} ${islamic.year}"
        other = listOf(days.first(), days.last()).map { pattern.format(it) }.distinct().joinToString(" – ")
    } else {
        own = pattern.format(shown)
        val (from, to) = HijriCalendar.of(days.first(), offset) to HijriCalendar.of(days.last(), offset)
        other = listOf(from.month, to.month).distinct().joinToString(" – ") { months[it - 1] } + " " + to.year
    }
    MonthFrame(own, other, days, { go(turned(-1)) }, { go(turned(1)) }, onChoose, below = {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val toYear = stringResource(R.string.ca_to_year, year(-1)) to stringResource(R.string.ca_to_year, year(1))
            TextButton({ go(turned(-12)) }, Modifier.semantics { contentDescription = toYear.first }) { Text(year(-1)) }
            TextButton(onToday, enabled = today !in days || shown != today) { Text(stringResource(R.string.today)) }
            TextButton({ onKind(!byHijri) }) { Text(stringResource(if (byHijri) R.string.ca_by_common else R.string.ca_by_hijri)) }
            TextButton({ go(turned(12)) }, Modifier.semantics { contentDescription = toYear.second }) { Text(year(1)) }
        }
    }, cell = cell)
}

/** Dates, what is special, the times and the own record of one day. */
@Composable
private fun ChosenDay(chosen: LocalDate, today: LocalDate, owner: Person, settings: Settings, onEditDay: (LocalDate) -> Unit) {
    val context = LocalContext.current
    val container = context.container
    val open = LocalOpen.current
    val islamic = HijriCalendar.of(chosen, settings.hijriOffsetDays)
    HamrahCard {
        Text(hijriText(islamic), style = MaterialTheme.typography.headlineSmall)
        Text(
            context.formatDate(chosen) + " · " + stringResource(seasonLabel(Season.of(chosen))),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HijriCalendar.specialDays(islamic).forEach { SpecialDay(it) }
        val times = remember(chosen, settings.place) { container.schedule.times(chosen, settings.place) }
        if (islamic.month == HijriCalendar.RAMADAN) {
            InfoRow(R.string.sehri_ends, context.formatTime(times.fajr))
            InfoRow(R.string.iftar, context.formatTime(times.maghrib))
        }
        val entries by remember(chosen, owner) { container.prayers.observeDay(owner.id, chosen) }.collectAsStateWithLifecycle(emptyList())
        val fasts by remember(owner) { container.modules.fasts(owner.id) }.collectAsStateWithLifecycle(emptyList())
        fasts.firstOrNull { it.date == chosen }?.let {
            Text(stringResource(fastLabel(it.kind)), style = MaterialTheme.typography.titleMedium)
        }
        Prayer.farz.forEach { prayer ->
            val status = entries.firstOrNull { it.prayer == prayer }?.status
            Row(
                Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                StatusDisc(
                    status == PrayerStatus.ADA || status == PrayerStatus.QAZA_DONE, 22.dp,
                    if (status == PrayerStatus.QAZA_DUE) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant,
                )
                Text(context.prayerLabel(prayer, chosen), Modifier.weight(1f))
                Text(context.formatTime(container.schedule.window(prayer, times).start), style = MaterialTheme.typography.titleSmall)
            }
        }
        if (chosen <= today) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton({ onEditDay(chosen) }) { Text(stringResource(R.string.ca_edit_prayers)) }
                TextButton({ open(Page.FASTS, "day:$chosen") }) { Text(stringResource(R.string.ca_edit_fast)) }
            }
        }
    }
}

@Composable
private fun DayCell(
    day: Int, hijriDay: Int, special: Boolean, selected: Boolean, isToday: Boolean, done: Int, spoken: String, modifier: Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.aspectRatio(0.86f).clip(shape)
            .background(if (selected) colors.primaryContainer else Color.Transparent)
            .then(if (isToday) Modifier.border(1.5.dp, colors.secondary, shape) else Modifier)
            .clickable(onClick = onClick).semantics(mergeDescendants = true) {
                contentDescription = if (done > 0) "$spoken, $done / ${Prayer.farz.size}" else spoken
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("$day", style = MaterialTheme.typography.titleSmall)
        Text("$hijriDay", style = MaterialTheme.typography.labelSmall, color = colors.secondary)
        // One small line per prayed farz; nothing at all when nothing was entered.
        Row(Modifier.height(4.dp).padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(1.5.dp)) {
            repeat(if (done > 0) Prayer.farz.size else 0) { index ->
                Box(Modifier.weight(1f).height(3.dp).background(if (index < done) colors.primary else colors.outlineVariant, CircleShape))
            }
        }
        Box(Modifier.padding(top = 1.dp).size(4.dp).clip(CircleShape).background(if (special) colors.secondary else Color.Transparent))
    }
}

/** One month of the common calendar as a grid that can be turned in both directions without end. */
@Composable
internal fun MonthCard(
    month: YearMonth,
    subtitle: String?,
    onMonth: (YearMonth) -> Unit,
    onChoose: () -> Unit,
    cell: @Composable (LocalDate) -> Unit,
) = MonthFrame(
    DateTimeFormatter.ofPattern("LLLL yyyy", LocalConfiguration.current.dateLocale()).format(month), subtitle,
    (1..month.lengthOfMonth()).map(month::atDay), { onMonth(month.minusMonths(1)) }, { onMonth(month.plusMonths(1)) }, onChoose, cell = cell,
)

/** The grid itself, for [days] that follow one another. */
@Composable
private fun MonthFrame(
    title: String, subtitle: String?, days: List<LocalDate>, onBack: () -> Unit, onForward: () -> Unit, onChoose: () -> Unit,
    below: @Composable () -> Unit = {}, cell: @Composable (LocalDate) -> Unit,
) = HamrahCard(padding = 12.dp) {
    val locale = LocalConfiguration.current.dateLocale()
    Row(verticalAlignment = Alignment.CenterVertically) {
        RoundIconButton(Glyphs.Back, stringResource(R.string.previous_month), onBack)
        Column(
            Modifier.weight(1f).clip(MaterialTheme.shapes.small).clickable(onClick = onChoose).padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary, textAlign = TextAlign.Center)
            }
        }
        RoundIconButton(Glyphs.Forward, stringResource(R.string.next_month), onForward)
    }
    below()
    Row {
        DayOfWeek.entries.forEach {
            Text(
                it.getDisplayName(TextStyle.SHORT, locale), Modifier.weight(1f), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
            )
        }
    }
    val cells = List(days.first().dayOfWeek.value - 1) { null } + days
    cells.chunked(7).forEach { week ->
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            week.forEach { day -> Box(Modifier.weight(1f)) { if (day != null) cell(day) } }
            repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}
