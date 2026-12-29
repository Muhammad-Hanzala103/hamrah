// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import app.hamrah.prayer.data.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Ailment
import app.hamrah.prayer.data.HealthCourse
import app.hamrah.prayer.data.HealthDay
import app.hamrah.prayer.data.Measure
import app.hamrah.prayer.data.Metric
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.SymptomEntry
import java.time.LocalDate
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Which day the page shows. Every card below it reads and writes exactly that day. */
@Composable
internal fun HealthDayChooser(date: LocalDate, today: LocalDate, onPick: (LocalDate) -> Unit) = HamrahCard(padding = 12.dp) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextButton(onClick = { onPick(date.minusDays(1)) }) { Text(stringResource(R.string.previous_day)) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            DateButton(R.string.day, date) { if (it <= today) onPick(it) }
        }
        TextButton(enabled = date < today, onClick = { onPick(date.plusDays(1)) }) { Text(stringResource(R.string.next_day)) }
    }
    if (date != today) {
        Text(stringResource(R.string.day_values, LocalContext.current.formatDate(date)), color = MaterialTheme.colorScheme.secondary)
        TextButton(onClick = { onPick(today) }) { Text(stringResource(R.string.back_to_today)) }
    }
}

/** Complaints of one day: when, how strong and a note. General ones only; those of the cycle live in their own area. */
@Composable
internal fun ComplaintsCard(owner: Person, settings: Settings, date: LocalDate, all: List<SymptomEntry>) {
    val container = LocalContext.current.container
    var editing by remember(date) { mutableStateOf<SymptomEntry?>(null) }
    var removed by remember(date) { mutableStateOf<SymptomEntry?>(null) }
    val entries = all.filter { it.date == date }
    fun save(entry: SymptomEntry) = container.scope.launch { container.modules.save(entry) }
    InfoCard(R.string.hs_title, R.drawable.art_care) {
        if (entries.isEmpty()) Text(stringResource(R.string.hs_none), style = MaterialTheme.typography.bodySmall)
        entries.forEach { entry ->
            Complaint(entry, withDate = false)
            if (entry.severity >= 3 && (entry.kind == Ailment.CHEST || entry.kind == Ailment.SHORT_BREATH)) {
                Text(stringResource(R.string.hs_urgent), color = MaterialTheme.colorScheme.error)
            }
            FlowRow {
                TextButton(onClick = { editing = entry }) { Text(stringResource(R.string.cy_edit)) }
                TextButton(onClick = { removed = entry; save(entry.copy(deleted = true)) }) { Text(stringResource(R.string.remove)) }
            }
        }
        removed?.let { entry ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.removed_entry), Modifier.weight(1f))
                TextButton(onClick = { save(entry.copy(deleted = false)); removed = null }) { Text(stringResource(R.string.undo)) }
            }
        }
        val current = editing
        if (current == null) {
            OutlinedButton(onClick = {
                val now = container.clock.instant()
                val zone = container.schedule.zone
                val at = if (now.atZone(zone).toLocalDate() == date) now else date.atTime(12, 0).atZone(zone).toInstant()
                editing = SymptomEntry(UUID.randomUUID().toString(), owner.id, date, at, Ailment.HEADACHE, 1, updatedAt = now)
            }) { Text(stringResource(R.string.hs_add)) }
        } else {
            ComplaintEditor(current, { editing = null }) { save(it); editing = null }
        }
        if (settings.isWoman) Text(stringResource(R.string.hs_apart), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Complaint(entry: SymptomEntry, withDate: Boolean) = Column {
    val context = LocalContext.current
    Text(stringResource(ailmentLabel(entry.kind)) + " · " + stringResource(severityLabel(entry.severity)), style = MaterialTheme.typography.titleSmall)
    Text(
        listOfNotNull(context.formatDate(entry.date).takeIf { withDate }, context.formatTime(entry.at), entry.note.ifEmpty { null }).joinToString(" · "),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ComplaintEditor(entry: SymptomEntry, onClose: () -> Unit, onSave: (SymptomEntry) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val zone = LocalContext.current.container.schedule.zone
    var draft by remember(entry.id) { mutableStateOf(entry) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Ailment.entries.forEach { kind -> FilterChip(kind == draft.kind, { draft = draft.copy(kind = kind) }, { Text(stringResource(ailmentLabel(kind))) }) }
    }
    Text(stringResource(R.string.hs_strength), style = MaterialTheme.typography.titleSmall)
    Segments(listOf(1, 2, 3), draft.severity, { stringResource(severityLabel(it)) }) { draft = draft.copy(severity = it) }
    val time = draft.at.atZone(zone).toLocalTime()
    MinuteButton(R.string.cy_remind_at, time.hour * 60 + time.minute) { minute ->
        draft = draft.copy(at = draft.date.atTime(minute / 60, minute % 60).atZone(zone).toInstant())
    }
    OutlinedTextField(draft.note, { draft = draft.copy(note = it.take(300)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.note)) })
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { onSave(draft.copy(note = draft.note.trim())) }) { Text(stringResource(R.string.save)) }
        TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) }
    }
}

private fun label(measure: Measure) = when (measure) {
    Measure.Basic.WATER -> R.string.water
    Measure.Basic.SLEEP -> R.string.sleep
    Measure.Basic.WALK -> R.string.walk
    Measure.Basic.STEPS -> R.string.steps
    Measure.Basic.MOOD -> R.string.mood
    Measure.Basic.WEIGHT -> R.string.weight_title
    is Measure.More -> metricLabel(measure.metric)
}

@Composable
private fun worded(measure: Measure, value: Double): String {
    val number = if (value % 1.0 == 0.0) "${value.toInt()}" else "%.1f".format(Locale.ENGLISH, value)
    return when (measure) {
        Measure.Basic.SLEEP -> stringResource(R.string.hours_value, number)
        Measure.Basic.WALK -> stringResource(R.string.minutes_value, number)
        Measure.Basic.WEIGHT -> stringResource(R.string.kg_value, number)
        Measure.Basic.MOOD -> ltr("$number / 5")
        else -> ltr(number)
    }
}

/** One value over a week, a month or three, with its gaps, its numbers and the complaints of the same time. */
@Composable
internal fun HealthCourseCard(settings: Settings, today: LocalDate, days: List<HealthDay>, complaints: List<SymptomEntry>) = InfoCard(R.string.hs_course, R.drawable.art_medal) {
    val context = LocalContext.current
    val measures = remember(settings.profile.gender) { Measure.Basic.entries + Metric.entries.filter { it.isFor(settings.profile.gender) }.map(Measure::More) }
    var measure by remember { mutableStateOf<Measure>(Measure.Basic.WATER) }
    var span by remember { mutableIntStateOf(7) }
    var all by remember { mutableStateOf(false) }
    Segments(listOf(7, 30, 90), span, { stringResource(R.string.days_value, it) }) { span = it }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // Only what has at least one entry, and always the basic ones.
        measures.filter { it is Measure.Basic || days.any { day -> it.of(day) != null } }.forEach { one ->
            FilterChip(one == measure, { measure = one }, { Text(stringResource(label(one))) })
        }
    }
    val course = remember(days, measure, span, today) { HealthCourse.of(days, measure, today, span) }
    val mean = course.mean
    if (mean == null) {
        Text(stringResource(R.string.hs_empty))
    } else {
        val unknown = stringResource(R.string.cy_not_answered)
        BarChart(course.points.map { (date, value) ->
            Bar(ltr("${date.dayOfMonth}/${date.monthValue}"), value?.roundToInt(), context.formatDate(date) + ": " + (value?.let { worded(measure, it) } ?: unknown))
        })
        InfoRow(R.string.hs_mean, worded(measure, mean))
        InfoRow(R.string.hs_span, worded(measure, course.lowest!!) + " – " + worded(measure, course.highest!!))
        val known = course.points.filter { it.second != null }.reversed()
        TextButton(onClick = { all = !all }) { Text(if (all) stringResource(R.string.hide) else stringResource(R.string.show_all, known.size)) }
        if (all) known.forEach { (date, value) -> InfoRow(context.formatDate(date), worded(measure, value!!)) }
    }
    Text(stringResource(R.string.hs_from, course.entered, course.days), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.hs_course_note), style = MaterialTheme.typography.bodySmall)

    val first = today.minusDays(span - 1L)
    val inSpan = complaints.filter { it.date in first..today }
    if (inSpan.isNotEmpty()) {
        var kind by remember { mutableStateOf<Ailment?>(null) }
        Text(stringResource(R.string.hs_list), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(kind == null, { kind = null }, { Text(stringResource(R.string.hs_kind_all) + " " + ltr("${inSpan.size}")) })
            inSpan.groupingBy { it.kind }.eachCount().entries.sortedByDescending { it.value }.forEach { (one, count) ->
                FilterChip(kind == one, { kind = one }, { Text(stringResource(ailmentLabel(one)) + " " + ltr("$count")) })
            }
        }
        inSpan.filter { kind == null || it.kind == kind }.forEach { Complaint(it, withDate = true) }
    }
}
