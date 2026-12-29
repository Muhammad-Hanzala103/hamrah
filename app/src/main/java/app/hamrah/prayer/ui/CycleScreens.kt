// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.runtime.saveable.rememberSaveable
import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.backup.CloudCopy
import app.hamrah.prayer.backup.CopyException
import app.hamrah.prayer.backup.CopyKind
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.cycle.Bleed
import app.hamrah.prayer.cycle.CycleBackup
import app.hamrah.prayer.cycle.CycleData
import app.hamrah.prayer.cycle.CycleImport
import app.hamrah.prayer.cycle.CycleRepository
import app.hamrah.prayer.cycle.CycleRules
import app.hamrah.prayer.cycle.DayLog
import app.hamrah.prayer.cycle.HealthNote
import app.hamrah.prayer.cycle.LogProblem
import app.hamrah.prayer.cycle.ReviewReason
import app.hamrah.prayer.cycle.Worship
import app.hamrah.prayer.cycle.WorshipSpan
import app.hamrah.prayer.cycle.begin
import app.hamrah.prayer.cycle.replace
import app.hamrah.prayer.cycle.resume
import app.hamrah.prayer.cycle.split
import app.hamrah.prayer.cycle.withDay
import app.hamrah.prayer.cycle.withStatus
import app.hamrah.prayer.cycle.without
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.Symptom
import app.hamrah.prayer.secure.FingerState
import app.hamrah.prayer.secure.Fingerprint
import app.hamrah.prayer.sync.ShareCategory
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class CycleTab(val label: Int) {
    TODAY(R.string.today), CALENDAR(R.string.calendar), HISTORY(R.string.cy_history), PRIVACY(R.string.cy_privacy)
}

/** Hands an edit to the repository, which stores it and can take it back. */
internal typealias Change = ((CycleData) -> CycleData) -> Unit

@Composable
internal fun CycleContent(data: CycleData, settings: Settings, files: CycleFiles, onOpen: (Page) -> Unit) {
    val container = LocalContext.current.container
    var tab by remember { mutableStateOf(if (files.picked == null) CycleTab.TODAY else CycleTab.PRIVACY) }
    var changed by remember { mutableStateOf(false) }
    val now = container.clock.instant()
    val change: Change = { edit ->
        container.scope.launch {
            container.cycle.change(edit)
            changed = true
        }
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal = 18.dp)) { Segments(CycleTab.entries, tab, { stringResource(it.label) }) { tab = it } }
        LazyColumn(
            Modifier.fillMaxSize(), contentPadding = pagePadding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (changed) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.cy_saved), Modifier.weight(1f))
                    TextButton(onClick = { changed = false; container.scope.launch { container.cycle.undo() } }) {
                        Text(stringResource(R.string.undo))
                    }
                }
            }
            when (tab) {
                CycleTab.TODAY -> {
                    item { HomeOffer(settings) }
                    today(data, now, change, onOpen) { tab = CycleTab.HISTORY }
                }
                CycleTab.CALENDAR -> item { CycleCalendar(data, now, change) }
                CycleTab.HISTORY -> history(data, now, files, change)
                CycleTab.PRIVACY -> item { CyclePrivacy(data, settings, files, change) }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Today

private fun LazyListScope.today(data: CycleData, now: Instant, change: Change, onOpen: (Page) -> Unit, onHistory: () -> Unit) {
    val active = data.active
    item { FingerOffer() }
    item { SignalsOffer(data, now, change) }
    item { CycleRing(data, now.atZone(LocalContext.current.container.schedule.zone).toLocalDate()) }
    item {
        val context = LocalContext.current
        var starting by remember { mutableStateOf(false) }
        var ending by remember { mutableStateOf(false) }
        var adding by remember { mutableStateOf(false) }
        PageCard(R.drawable.art_flower) {
            if (active != null) {
                Text(stringResource(R.string.cy_since, context.moment(active.start)), style = MaterialTheme.typography.titleMedium)
                Text(elapsed(Duration.between(active.start, now)), style = MaterialTheme.typography.headlineSmall)
                if (CycleRules.isProvisional(active, now)) {
                    Text(stringResource(R.string.cy_provisional), style = MaterialTheme.typography.bodySmall)
                }
                GoldButton(stringResource(R.string.cy_end), { ending = true }, Modifier.fillMaxWidth())
            } else {
                Text(
                    data.bleeds.firstOrNull()?.let { stringResource(R.string.cy_last_start, context.formatDate(it.startDate)) }
                        ?: stringResource(R.string.cy_empty),
                )
                GoldButton(stringResource(R.string.cy_start), { starting = true }, Modifier.fillMaxWidth())
            }
            OutlinedButton(onClick = { adding = true }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.cy_add_past)) }
        }
        if (starting) StartDialog(data, now, change) { starting = false }
        if (ending && active != null) EndDialog(active, data, now, change) { ending = false }
        if (adding) EntryDialog(null, data, now, change) { adding = false }
    }
    data.openPause?.let { pause ->
        item {
            val context = LocalContext.current
            InfoCard(R.string.cy_paused_title, R.drawable.art_rug) {
                Text(stringResource(R.string.cy_paused_since, context.moment(pause.from)))
                val ended = data.bleeds.firstOrNull { it.id == pause.bleedId }?.end
                if (ended != null) Text(stringResource(R.string.cy_ghusl), color = MaterialTheme.colorScheme.secondary)
                GoldButton(stringResource(R.string.cy_resume), { change { it.resume(context.container.clock.instant()) } }, Modifier.fillMaxWidth())
                Text(stringResource(R.string.cy_resume_note), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.cy_zikr), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(Page.DUAS, Page.KALIMAS, Page.NAMES_ALLAH).forEach { page ->
                        OutlinedButton(onClick = { onOpen(page) }, Modifier.weight(1f)) { Text(stringResource(page.shortTitle), maxLines = 1) }
                    }
                }
            }
        }
    }
    val settled = data.worship.groupBy { it.bleedId }
        .filterValues { spans -> spans.all { it.status == Worship.HAIZ || it.status == Worship.ISTIHAZA } }.keys
    val reviews = CycleRules.reviews(data.bleeds, now).filter { it.bleedId !in settled }
    if (reviews.isNotEmpty()) item {
        InfoCard(R.string.cy_review_title, R.drawable.art_scroll) {
            reviews.map { it.reason }.distinct().forEach { Text("• " + stringResource(reasonLabel(it))) }
            Text(stringResource(R.string.cy_review_note), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = onHistory) { Text(stringResource(R.string.cy_review_open)) }
        }
    }
    item { FastQuestions(data, change) }
    item { HealthNotes(data, now) }
    item { EstimateCard(data) }
    item { SignalsCard(data, now) }
    item {
        val zone = LocalContext.current.container.schedule.zone
        val date = now.atZone(zone).toLocalDate()
        DayEditor(R.string.cy_checkin, date, data, change)
    }
}

@Composable
private fun reasonText(problem: LogProblem) = stringResource(
    when (problem) {
        LogProblem.END_BEFORE_START -> R.string.cy_error_order
        LogProblem.IN_FUTURE -> R.string.cy_error_future
        LogProblem.OVERLAP -> R.string.cy_error_overlap
        LogProblem.SECOND_ACTIVE -> R.string.cy_error_active
    },
)

private fun reasonLabel(reason: ReviewReason) = when (reason) {
    ReviewReason.SHORT -> R.string.cy_reason_short
    ReviewReason.OVER_TEN_DAYS -> R.string.cy_reason_long
    ReviewReason.SHORT_GAP -> R.string.cy_reason_gap
}

private fun Context.moment(at: Instant): String =
    formatDate(at.atZone(container.schedule.zone).toLocalDate()) + " · " + formatTime(at)

/** Real elapsed time, not the number of dates it touched. */
@Composable
private fun elapsed(time: Duration): String = stringResource(R.string.cy_elapsed, time.toDays().toInt(), (time.toHours() % 24).toInt())

@Composable
private fun StartDialog(data: CycleData, now: Instant, change: Change, onClose: () -> Unit) {
    val context = LocalContext.current
    var at by remember { mutableStateOf(now) }
    val entry = remember(at) { Bleed(CycleRepository.newId(), at, null, context.container.schedule.zone.id, updatedAt = now) }
    val problem = CycleRules.check(entry, data.bleeds, context.container.clock.instant())
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.cy_start)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MomentButton(R.string.cy_from, at) { at = it }
                Text(stringResource(R.string.cy_start_note))
                problem?.let { Text(reasonText(it), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = problem == null, onClick = {
                change { it.begin(entry, WorshipSpan(CycleRepository.newId(), entry.id, at, null, Worship.PAUSED, now)) }
                onClose()
            }) { Text(stringResource(R.string.cy_start_save)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun EndDialog(active: Bleed, data: CycleData, now: Instant, change: Change, onClose: () -> Unit) {
    var at by remember { mutableStateOf(now) }
    val entry = active.copy(end = at)
    val problem = CycleRules.check(entry, data.bleeds, LocalContext.current.container.clock.instant())
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.cy_end)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MomentButton(R.string.cy_until, at) { at = it }
                Text(stringResource(R.string.cy_end_note))
                problem?.let { Text(reasonText(it), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = problem == null, onClick = {
                change { it.replace(active, entry, now) }
                onClose()
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

/** A past entry, new or changed. */
@Composable
private fun EntryDialog(old: Bleed?, data: CycleData, now: Instant, change: Change, onClose: () -> Unit) {
    val zone = LocalContext.current.container.schedule.zone
    var from by remember { mutableStateOf(old?.start) }
    var to by remember { mutableStateOf(old?.end) }
    var endUnknown by remember { mutableStateOf(old?.endUnknown == true) }
    var note by remember { mutableStateOf(old?.note.orEmpty()) }
    val id = remember { old?.id ?: CycleRepository.newId() }
    val entry = from?.let { Bleed(id, it, to.takeIf { !endUnknown }, old?.zone ?: zone.id, old?.revision ?: 1, note.trim(), endUnknown, now) }
    val problem = entry?.let { CycleRules.check(it, data.bleeds, now) }
    val complete = entry != null && problem == null && (to != null || endUnknown || old?.isOpen == true)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(if (old == null) R.string.cy_add_past else R.string.cy_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MomentButton(R.string.cy_from, from) { from = it }
                if (!endUnknown) MomentButton(R.string.cy_until, to) { to = it }
                if (old?.isOpen != true) SwitchRow(R.string.cy_end_unknown, endUnknown, R.string.cy_end_unknown_note) { endUnknown = it }
                OutlinedTextField(note, { note = it.take(500) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.note)) })
                if (old == null) Text(stringResource(R.string.cy_past_note), style = MaterialTheme.typography.bodySmall)
                problem?.let { Text(reasonText(it), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = complete, onClick = {
                val new = entry ?: return@Button
                change {
                    if (old != null) it.replace(old, new, now)
                    else it.begin(new, WorshipSpan(CycleRepository.newId(), new.id, new.start, new.knownEnd, Worship.UNRESOLVED, now))
                }
                onClose()
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun FastQuestions(data: CycleData, change: Change) {
    val context = LocalContext.current
    val cycle = context.container.cycle
    val dates by produceState(emptyList<LocalDate>(), data) { value = cycle.fastQuestions() }
    if (dates.isEmpty()) return
    InfoCard(R.string.cy_fast_title, R.drawable.art_dates) {
        Text(stringResource(R.string.cy_fast_note), style = MaterialTheme.typography.bodySmall)
        dates.take(10).forEach { date ->
            Text(context.formatDate(date), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(true to R.string.cy_fast_missed, false to R.string.cy_fast_kept).forEach { (missed, label) ->
                    OutlinedButton(onClick = {
                        change { it.copy(extras = it.extras.copy(fastAnswers = it.extras.fastAnswers + (date to missed), updatedAt = context.container.clock.instant())) }
                    }) { Text(stringResource(label)) }
                }
            }
        }
    }
}

private const val CDC = "https://www.cdc.gov/female-blood-disorders/about/heavy-menstrual-bleeding.html"
private const val MAYO = "https://www.mayoclinic.org/diseases-conditions/menorrhagia/symptoms-causes/syc-20352829"

@Composable
private fun HealthNotes(data: CycleData, now: Instant) {
    val zone = LocalContext.current.container.schedule.zone
    val notes = CycleRules.healthNotes(data, now, zone)
    val links = LocalUriHandler.current
    InfoCard(R.string.cy_health_title, R.drawable.art_heart) {
        notes.forEach {
            Text(
                stringResource(
                    when (it) {
                        HealthNote.SOAKED_LONG -> R.string.cy_health_soaked_long
                        HealthNote.SOAKED -> R.string.cy_health_soaked
                        HealthNote.OVER_SEVEN_DAYS -> R.string.cy_health_seven
                        HealthNote.NINETY_DAYS -> R.string.cy_health_ninety
                    },
                ),
                color = if (it == HealthNote.SOAKED_LONG) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
        }
        // Always visible: nobody should wait for an app to say it.
        Text(stringResource(R.string.cy_health_emergency), style = MaterialTheme.typography.bodySmall)
        FlowRow {
            TextButton(onClick = { links.openUri(CDC) }) { Text("CDC") }
            TextButton(onClick = { links.openUri(MAYO) }) { Text("Mayo Clinic") }
        }
    }
}

@Composable
private fun EstimateCard(data: CycleData) {
    val context = LocalContext.current
    val estimate = CycleRules.expect(data)
    InfoCard(R.string.cy_estimate, R.drawable.art_calendar) {
        if (estimate == null) {
            Text(stringResource(R.string.cy_estimate_none))
        } else {
            Text(windowText(estimate), style = MaterialTheme.typography.headlineSmall)
            InfoRow(R.string.cy_midpoint, context.formatDate(estimate.next))
            InfoRow(R.string.cy_mean, stringResource(R.string.days_value, estimate.meanDays))
            InfoRow(R.string.cy_range, ltr("${estimate.shortest} – ${estimate.longest}"))
            InfoRow(R.string.cy_sample, "${estimate.sample}")
            estimate.bleedingDays?.let { InfoRow(R.string.cy_length, stringResource(R.string.days_value, it)) }
            if (estimate.isWide) Text(stringResource(R.string.cy_variable))
            Text(stringResource(R.string.cy_estimate_note), style = MaterialTheme.typography.bodySmall)
        }
        CycleRules.gaps(data.bleeds).takeLast(3).forEach { gap ->
            Text(stringResource(R.string.cy_gap, context.formatDate(gap.from), context.formatDate(gap.to), gap.days), color = MaterialTheme.colorScheme.secondary)
        }
    }
}

/** One day's answers. An empty answer stays empty and is never read as zero. */
@Composable
private fun DayEditor(title: Int, date: LocalDate, data: CycleData, change: Change) {
    val clock = LocalContext.current.container.clock
    val stored = data.days.firstOrNull { it.date == date } ?: DayLog(date)
    fun save(day: DayLog) = change { it.withDay(day.copy(updatedAt = clock.instant())) }
    InfoCard(title, R.drawable.art_care) {
        Text(LocalContext.current.formatDate(date), color = MaterialTheme.colorScheme.secondary)
        Question(R.string.cy_flow, stored.flow != null) { save(stored.copy(flow = null)) }
        Chips(listOf(0, 1, 2, 3, 4), stored.flow, { stringResource(flowLabel(it)) }) { save(stored.copy(flow = it)) }
        Question(R.string.cy_pain, stored.pain != null) { save(stored.copy(pain = null)) }
        var pain by remember(date, stored.pain) { mutableStateOf(stored.pain) }
        Text(pain?.let { "$it / 10" } ?: stringResource(R.string.cy_not_answered), style = MaterialTheme.typography.titleMedium)
        val painLabel = stringResource(R.string.cy_pain)
        Slider(
            (pain ?: 0).toFloat(), { pain = it.roundToInt() }, Modifier.semantics { contentDescription = painLabel },
            valueRange = 0f..10f, steps = 9, onValueChangeFinished = { save(stored.copy(pain = pain ?: 0)) },
        )
        Question(R.string.mood, stored.mood != null) { save(stored.copy(mood = null)) }
        Segments((1..5).toList(), stored.mood ?: 0, { MOODS[it - 1] }) { save(stored.copy(mood = it)) }
        Text(stringResource(R.string.symptoms), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Symptom.entries.forEach { symptom ->
                FilterChip(symptom in stored.symptoms, {
                    save(stored.copy(symptoms = if (symptom in stored.symptoms) stored.symptoms - symptom else stored.symptoms + symptom, noSymptoms = false))
                }, { Text(stringResource(symptomLabel(symptom))) })
            }
            // An answer of its own: without it the day counts as "not asked".
            FilterChip(stored.noSymptoms, {
                save(stored.copy(noSymptoms = !stored.noSymptoms, symptoms = emptySet()))
            }, { Text(stringResource(R.string.cy_none_of_these)) })
        }
        if (data.extras.trackSignals == true) ReadingFields(stored, ::save)
        MoreOfDay(stored, ::save)
        Question(R.string.cy_soaked, stored.soaked != null) { save(stored.copy(soaked = null, soakedHours = null)) }
        Chips(listOf(true, false), stored.soaked, { stringResource(if (it) R.string.yes else R.string.no) }) {
            save(stored.copy(soaked = it, soakedHours = stored.soakedHours.takeIf { _ -> it }))
        }
        if (stored.soaked == true) {
            Text(stringResource(R.string.cy_soaked_hours), style = MaterialTheme.typography.titleSmall)
            Chips(listOf(1, 2, 3, 4), stored.soakedHours, { if (it == 4) "4+" else "$it" }) { save(stored.copy(soakedHours = it)) }
        }
        var note by remember(date) { mutableStateOf(stored.note) }
        OutlinedTextField(note, { note = it.take(1000) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.note)) })
        if (note.trim() != stored.note) {
            TextButton(onClick = { save(stored.copy(note = note.trim())) }) { Text(stringResource(R.string.save)) }
        }
    }
}

@Composable
private fun Question(label: Int, answered: Boolean, onClear: () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
    if (answered) TextButton(onClick = onClear) { Text(stringResource(R.string.cy_clear)) }
}

@Composable
private fun <T> Chips(options: List<T>, chosen: T?, label: @Composable (T) -> String, onPick: (T) -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option -> FilterChip(option == chosen, { onPick(option) }, { Text(label(option)) }) }
    }

internal fun flowLabel(flow: Int) = when (flow) {
    0 -> R.string.cy_flow_none
    1 -> R.string.cy_flow_spotting
    2 -> R.string.strength_light
    3 -> R.string.strength_medium
    else -> R.string.strength_strong
}

// ---------------------------------------------------------------------------------------------
// Calendar

private enum class DayKind(val label: Int) { LOGGED(R.string.cy_day_logged), ACTIVE(R.string.cy_day_active), EXPECTED(R.string.cy_day_expected) }

@Composable
private fun CycleCalendar(data: CycleData, now: Instant, change: Change) {
    val context = LocalContext.current
    val zone = context.container.schedule.zone
    val today = now.atZone(zone).toLocalDate()
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var chosen by remember { mutableStateOf(today) }
    var choosing by remember { mutableStateOf(false) }
    val expected = remember(data) {
        CycleRules.expectedDays(data)
    }
    fun kindOf(day: LocalDate): DayKind? {
        val entry = data.bleeds.firstOrNull { day >= it.startDate && day <= it.lastDay(today) }
        return when {
            entry != null -> if (entry.isOpen) DayKind.ACTIVE else DayKind.LOGGED
            day in expected && day > today -> DayKind.EXPECTED
            else -> null
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MonthCard(month, null, { month = it }, { choosing = true }) { day ->
            val kind = kindOf(day)
            val log = data.days.any { it.date == day }
            val shape = RoundedCornerShape(14.dp)
            val description = listOfNotNull(
                context.formatDate(day), kind?.let { stringResource(it.label) }, stringResource(R.string.cy_day_checkin).takeIf { log },
            ).joinToString(", ")
            val colors = MaterialTheme.colorScheme
            Box(
                Modifier.fillMaxWidth().aspectRatio(0.95f).clip(shape)
                    .background(if (day == chosen) colors.primaryContainer else Color.Transparent)
                    .clickable { chosen = day }.semantics(mergeDescendants = true) { contentDescription = description },
                contentAlignment = Alignment.Center,
            ) {
                DayMark(kind, Modifier.fillMaxSize().padding(3.dp))
                Column(Modifier.clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${day.dayOfMonth}", style = MaterialTheme.typography.titleSmall)
                    Box(Modifier.size(5.dp).clip(CircleShape).background(if (log) colors.onSurface else Color.Transparent))
                }
            }
        }
        HamrahCard(padding = 14.dp) {
            DayKind.entries.forEach { kind ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DayMark(kind, Modifier.size(30.dp))
                    Text(stringResource(kind.label))
                }
            }
        }
        data.bleeds.filter { chosen >= it.startDate && chosen <= it.lastDay(today) }.forEach { EntryCard(it, data, now, change) }
        if (chosen <= today) DayEditor(R.string.cy_checkin, chosen, data, change)
    }
    if (choosing) DateDialog(chosen, { chosen = it; month = YearMonth.from(it) }) { choosing = false }
}

/** Kinds differ in pattern as well as in colour: full, striped, or only a dashed edge. */
@Composable
private fun DayMark(kind: DayKind?, modifier: Modifier) {
    val rose = Color(0xFFD96B83)
    Canvas(modifier) {
        val round = CornerRadius(12.dp.toPx())
        when (kind) {
            DayKind.LOGGED -> drawRoundRect(rose.copy(alpha = 0.45f), cornerRadius = round)
            DayKind.ACTIVE -> {
                stripes(rose)
                drawRoundRect(rose, cornerRadius = round, style = Stroke(2.dp.toPx()))
            }
            DayKind.EXPECTED -> drawRoundRect(
                Color(0xFFB08A2E), cornerRadius = round,
                style = Stroke(1.6.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))),
            )
            null -> Unit
        }
    }
}

private fun DrawScope.stripes(color: Color) = clipRect {
    var x = -size.height
    while (x < size.width) {
        drawLine(color.copy(alpha = 0.5f), Offset(x, size.height), Offset(x + size.height, 0f), 3.dp.toPx())
        x += 8.dp.toPx()
    }
}

// ---------------------------------------------------------------------------------------------
// History

private fun LazyListScope.history(data: CycleData, now: Instant, files: CycleFiles, change: Change) {
    val starts = data.bleeds.map { it.startDate }.distinct().sorted()
    val cycles = starts.zipWithNext { a, b -> a to ChronoUnit.DAYS.between(a, b).toInt() }.takeLast(12)
    item { CycleInsights(data) }
    item { ChartCard(R.string.cy_chart_cycles, cycles) }
    val lengths = data.bleeds.filter { it.end != null }.sortedBy { it.start }.takeLast(12)
    item {
        val context = LocalContext.current
        ChartCard(R.string.cy_chart_lengths, lengths.map { it.startDate to ChronoUnit.DAYS.between(it.startDate, it.endDate!!).toInt() + 1 })
        lengths.takeIf { it.isNotEmpty() }?.let {
            HamrahCard(Modifier.padding(top = 12.dp)) {
                Text(stringResource(R.string.cy_table_note), style = MaterialTheme.typography.bodySmall)
                it.reversed().forEach { entry ->
                    val days = dayTouched(entry.startDate, entry.endDate!!)
                    InfoRow(context.formatDate(entry.startDate), stringResource(R.string.tr_calendar_days, elapsed(Duration.between(entry.start, entry.end)), days))
                }
            }
        }
    }
    moreHistory(data, now, files, change)
    items(data.bleeds, key = { it.id }) { EntryCard(it, data, now, change) }
}

/** Bars with their exact numbers, and the same as text for screen readers. */
@Composable
private fun ChartCard(title: Int, values: List<Pair<LocalDate, Int>>) = InfoCard(title) {
    if (values.isEmpty()) {
        Text(stringResource(R.string.cy_chart_empty))
        return@InfoCard
    }
    val context = LocalContext.current
    BarChart(
        values.map { (date, days) ->
            Bar(ltr("${date.dayOfMonth}/${date.monthValue}"), days, context.formatDate(date) + ": " + stringResource(R.string.days_value, days))
        },
    )
    Text(stringResource(R.string.cy_chart_note), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun EntryCard(entry: Bleed, data: CycleData, now: Instant, change: Change) {
    val context = LocalContext.current
    var editing by remember { mutableStateOf(false) }
    HamrahCard {
        Text(context.moment(entry.start) + " – " + (entry.end?.let(context::moment) ?: stringResource(if (entry.endUnknown) R.string.cy_end_unknown_short else R.string.cy_ongoing)))
        if (!entry.endUnknown) Text(elapsed(Duration.between(entry.start, entry.end ?: now)), style = MaterialTheme.typography.titleMedium)
        if (entry.note.isNotEmpty()) Text(entry.note, style = MaterialTheme.typography.bodySmall)
        CycleRules.reviews(data.bleeds, now).filter { it.bleedId == entry.id }.forEach {
            Text(stringResource(reasonLabel(it.reason)), color = MaterialTheme.colorScheme.secondary)
        }
        Text(stringResource(R.string.cy_status_title), style = MaterialTheme.typography.titleSmall)
        data.worship.filter { it.bleedId == entry.id }.sortedBy { it.from }.forEach { SpanEditor(it, now, change) }
        FlowRow {
            TextButton(onClick = { editing = true }) { Text(stringResource(R.string.cy_edit)) }
            TextButton(onClick = { change { it.without(entry) } }) { Text(stringResource(R.string.delete_entry)) }
        }
    }
    if (editing) EntryDialog(entry, data, now, change) { editing = false }
}

/** What applies to prayer, decided by her. The app only says where a question is worthwhile. */
@Composable
private fun SpanEditor(span: WorshipSpan, now: Instant, change: Change) {
    val context = LocalContext.current
    val container = context.container
    var asking by remember { mutableStateOf(false) }
    Text(
        context.moment(span.from) + " – " + (span.to?.let(context::moment) ?: stringResource(R.string.cy_ongoing)),
        style = MaterialTheme.typography.bodySmall,
    )
    Segments(listOf(Worship.HAIZ, Worship.ISTIHAZA, Worship.UNRESOLVED), span.status, { stringResource(statusLabel(it)) }) { status ->
        change { it.withStatus(span, status, now) }
    }
    if (span.status == Worship.PAUSED) Text(stringResource(R.string.cy_status_paused), style = MaterialTheme.typography.bodySmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MomentButton(R.string.cy_split, null) { at -> change { it.split(span, at, CycleRepository.newId(), now) } }
        if (span.status == Worship.ISTIHAZA) {
            OutlinedButton(onClick = { asking = true }) { Text(stringResource(R.string.cy_missed_review)) }
        }
    }
    if (asking) {
        // Prayers whose whole time lay in established istihaza and that have no entry.
        val open by produceState<List<Pair<LocalDate, Prayer>>?>(null, span) {
            val place = container.settingsNow().place
            val schedule = container.schedule
            val end = minOf(span.to ?: now, now)
            val first = span.from.atZone(schedule.zone).toLocalDate().minusDays(1)
            val slots = generateSequence(first) { it.plusDays(1) }.takeWhile { it <= end.atZone(schedule.zone).toLocalDate() }.flatMap { date ->
                val times = schedule.times(date, place)
                (Prayer.farz + Prayer.WITR).filter { schedule.window(it, times).let { w -> w.start >= span.from && w.end <= end } }.map { date to it }
            }.toList()
            val known = container.prayersNow()
            value = slots.filter { it !in known }
        }
        val found = open
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.cy_missed_review)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.cy_missed_note))
                    if (found != null) Text(stringResource(R.string.cy_missed_count, found.size), style = MaterialTheme.typography.titleMedium)
                }
            },
            confirmButton = {
                Button(enabled = !found.isNullOrEmpty(), onClick = {
                    asking = false
                    container.scope.launch { found?.forEach { (date, prayer) -> container.prayers.markMissed(Person.ME.id, date, prayer) } }
                }) { Text(stringResource(R.string.cy_missed_add)) }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

private fun statusLabel(status: Worship) = when (status) {
    Worship.HAIZ -> R.string.cy_haiz
    Worship.ISTIHAZA -> R.string.cy_istihaza
    Worship.UNRESOLVED -> R.string.cy_unresolved
    Worship.PAUSED -> R.string.cy_paused_title
}

// ---------------------------------------------------------------------------------------------
// Privacy

@Composable
private fun CyclePrivacy(data: CycleData, settings: Settings, files: CycleFiles, change: Change) {
    val context = LocalContext.current
    val container = context.container
    val vault = container.vault
    val now = container.clock.instant()
    val extras = data.extras
    fun set(edit: (app.hamrah.prayer.cycle.CycleExtras) -> app.hamrah.prayer.cycle.CycleExtras) =
        change { it.copy(extras = edit(it.extras).copy(updatedAt = now)) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        files.picked?.let { picked ->
            val foreign = remember(picked) { CycleImport.read(picked) != null }
            if (foreign) ImportCard(picked, data, files.clear) else RestoreCard(picked, files.clear)
        }
        InfoCard(R.string.cy_import, R.drawable.art_refresh) {
            Text(stringResource(R.string.cy_import_note), style = MaterialTheme.typography.bodySmall)
            Button(onClick = files.pick) { Text(stringResource(R.string.cy_import_pick)) }
        }
        InfoCard(R.string.cy_reminders, R.drawable.art_bell) {
            SwitchRow(R.string.cy_remind_2, extras.remindTwoDays) { on -> set { it.copy(remindTwoDays = on) } }
            SwitchRow(R.string.cy_remind_3, extras.remindThreeDays) { on -> set { it.copy(remindThreeDays = on) } }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MinuteButton(R.string.cy_remind_at, extras.remindAt) { minute -> set { it.copy(remindAt = minute) } }
                MinuteButton(R.string.quiet_from, extras.quietFrom) { minute -> set { it.copy(quietFrom = minute) } }
                MinuteButton(R.string.quiet_to, extras.quietTo) { minute -> set { it.copy(quietTo = minute) } }
            }
            Text(stringResource(R.string.cy_remind_note, stringResource(R.string.neutral_reminder)), style = MaterialTheme.typography.bodySmall)
        }
        EmailCard()
        SignalsSwitch(data, now, change)
        SectionTitle(stringResource(R.string.cy_share))
        val people = rememberCircle().persons()
        var chosen by rememberSaveable { mutableStateOf<String?>(null) }
        val person = people.firstOrNull { it.id == chosen } ?: people.firstOrNull()
        if (person == null) HamrahCard { Text(stringResource(R.string.share_nobody)) }
        else {
            PersonChoice(people, person) { chosen = it.id }
            GrantEditor(person, ShareCategory.CYCLE, settings)
        }
        InfoCard(R.string.cy_lock_title, R.drawable.art_lock) {
            val finger by vault.hasFinger.collectAsStateWithLifecycle()
            var changing by remember { mutableStateOf(false) }
            FingerSwitch(finger, vault::cipherForNewFinger, { container.scope.launch { vault.setFinger(it) } }) {
                container.scope.launch { vault.removeFinger() }
            }
            var idle by remember { mutableIntStateOf(vault.idleMinutes) }
            Text(stringResource(R.string.cy_idle), style = MaterialTheme.typography.titleSmall)
            Segments(listOf(1, 3, 10), idle, { stringResource(R.string.minutes_value, "$it") }) {
                idle = it
                container.scope.launch { vault.setIdleMinutes(it) }
            }
            Text(stringResource(R.string.cy_lock_note), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { changing = true }) { Text(stringResource(R.string.lock_change)) }
            if (changing) ChangePinDialog { changing = false }
        }
        BackupPart(data, files, change)
        DeletePart(data)
        InfoCard(R.string.cy_about, R.drawable.art_scroll) {
            Text(stringResource(R.string.cy_about_rules, CycleRules.VERSION))
            Text(stringResource(R.string.cy_about_review), color = MaterialTheme.colorScheme.secondary)
            if (container.cycle.unreadable > 0) Text(stringResource(R.string.cy_unreadable, container.cycle.unreadable))
        }
    }
}

/** Offered at the top until it is on or declined, so that nobody has to look for it. */
@Composable
private fun FingerOffer() {
    val context = LocalContext.current
    val container = context.container
    val vault = container.vault
    val on by vault.hasFinger.collectAsStateWithLifecycle()
    val store = remember { context.getSharedPreferences("private_hints", Context.MODE_PRIVATE) }
    var declined by remember { mutableStateOf(store.getBoolean("finger", false)) }
    if (on || declined || Fingerprint.state(context) != FingerState.READY) return
    HamrahCard {
        FingerSwitch(false, vault::cipherForNewFinger, { container.scope.launch { vault.setFinger(it) } }) {}
        TextButton(onClick = {
            store.edit().putBoolean("finger", true).apply()
            declined = true
        }) { Text(stringResource(R.string.not_now)) }
    }
}

/** The recovery copy of this area: a file made by hand, and if she wants one that renews itself. Both open with the same code. */
@Composable
private fun BackupPart(data: CycleData, files: CycleFiles, change: Change) {
    val context = LocalContext.current
    val container = context.container
    val auto = container.autoBackup
    val scope = rememberCoroutineScope()
    val copies by auto.state.collectAsStateWithLifecycle()
    var wanted by remember { mutableStateOf<(() -> Unit)?>(null) }
    var shown by remember { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf<List<CloudCopy>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Int?>(null) }
    val code = data.extras.copyCode

    fun saveFile() {
        container.scope.launch {
            val current = container.cycle.data.value ?: return@launch
            val secret = current.extras.copyCode ?: return@launch
            val backup = CycleBackup(savedAt = container.clock.instant(), items = current.items().values.toList())
            val sealed = CycleBackup.seal(backup, secret)
            withContext(Dispatchers.Main) { files.save(sealed) }
        }
    }

    fun load(copy: CloudCopy) {
        busy = true
        scope.launch {
            try {
                val file = auto.fetch(copy)
                files.show(withContext(Dispatchers.IO) { file.readBytes().also { file.delete() } })
            } catch (e: CopyException) {
                problem = failureText(e.failure)
            }
            busy = false
        }
    }

    InfoCard(R.string.cy_backup, R.drawable.art_cloud) {
        Text(stringResource(R.string.cy_backup_note), style = MaterialTheme.typography.bodySmall)
        SwitchRow(R.string.cy_copy_auto, copies.area, R.string.cy_copy_auto_note) { on ->
            if (on) wanted = {
                auto.setArea(true)
                // Any change makes the area seal a copy right away.
                change { it.copy(extras = it.extras.copy(updatedAt = container.clock.instant())) }
            } else auto.setArea(false)
        }
        if (copies.area) {
            Text(copies.areaAt?.let { stringResource(R.string.cy_copy_at, context.moment(it)) } ?: stringResource(R.string.loading), style = MaterialTheme.typography.bodySmall)
            if (copies.areaWaits) Text(stringResource(R.string.cy_copy_waits), color = MaterialTheme.colorScheme.secondary)
            Text(
                stringResource(if (copies.folder.name == null) R.string.cy_copy_no_folder else R.string.cy_copy_folder),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { wanted = ::saveFile }) { Text(stringResource(R.string.cy_backup_make)) }
            OutlinedButton(onClick = files.pick) { Text(stringResource(R.string.cy_backup_restore)) }
            if (copies.folder.name != null) OutlinedButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    try {
                        found = auto.folderCopies(CopyKind.AREA)
                    } catch (e: CopyException) {
                        problem = failureText(e.failure)
                    }
                    busy = false
                }
            }) { Text(stringResource(R.string.bk_folder_list)) }
            if (code != null) TextButton(onClick = { wanted = { shown = code } }) { Text(stringResource(R.string.cy_code_show)) }
        }
        found?.let { list ->
            if (list.isEmpty()) Text(stringResource(R.string.bk_folder_empty), style = MaterialTheme.typography.bodySmall)
            list.forEach { copy -> TextButton(enabled = !busy, onClick = { load(copy) }) { Text(context.moment(copy.label.savedAt)) } }
        }
        problem?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
    }
    // First the PIN, then, only once, the code to write down, then what was asked for.
    var confirmed by remember { mutableStateOf(false) }
    val action = wanted
    if (action != null && !confirmed) PinDialog({ if (!confirmed) wanted = null }) {
        if (code == null) confirmed = true else {
            wanted = null
            action()
        }
    }
    if (action != null && confirmed) {
        val fresh = remember { CycleBackup.newCode() }
        CodeDialog(fresh, mustWrite = true, { wanted = null; confirmed = false }) {
            wanted = null
            confirmed = false
            container.scope.launch {
                container.cycle.change { it.copy(extras = it.extras.copy(copyCode = fresh, updatedAt = container.clock.instant())) }
                withContext(Dispatchers.Main) { action() }
            }
        }
    }
    shown?.let { CodeDialog(it, mustWrite = false, { shown = null }) { shown = null } }
}

@Composable
private fun CodeDialog(secret: String, mustWrite: Boolean, onClose: () -> Unit, onDone: () -> Unit) {
    var written by remember { mutableStateOf(!mustWrite) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.cy_code_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(ltr(secret), style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Monospace)
                Text(stringResource(R.string.cy_code_keep))
                if (mustWrite) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(written, { written = it })
                    Text(stringResource(R.string.cy_code_written))
                }
            }
        },
        confirmButton = { Button(enabled = written, onClick = onDone) { Text(stringResource(R.string.continue_button)) } },
        dismissButton = { if (mustWrite) TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}
/** Shows what is in the file before anything is taken from it. */
@Composable
private fun RestoreCard(sealed: ByteArray, onDone: () -> Unit) {
    val context = LocalContext.current
    val container = context.container
    var code by remember { mutableStateOf("") }
    var backup by remember { mutableStateOf<CycleBackup?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var pin by remember { mutableStateOf(false) }
    val wrong = stringResource(R.string.cy_restore_wrong)
    val newer = stringResource(R.string.restore_newer_app)
    val done = stringResource(R.string.restore_done)
    InfoCard(R.string.cy_backup_restore, R.drawable.art_cloud) {
        val found = backup
        if (found == null) {
            OutlinedTextField(
                code, { code = it.take(40) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.cy_code_title)) },
                singleLine = true, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Characters, autoCorrectEnabled = false),
            )
            Button(onClick = {
                container.scope.launch {
                    val opened = CycleBackup.open(sealed, code)
                    message = when {
                        opened == null -> wrong
                        opened.version > CycleBackup.CURRENT_VERSION -> newer
                        else -> null
                    }
                    if (message == null) backup = opened
                }
            }, enabled = code.length >= 24) { Text(stringResource(R.string.unlock)) }
        } else {
            val content = found.data()
            Text(stringResource(R.string.cy_restore_preview, context.moment(found.savedAt), content.bleeds.size, content.days.size))
            Button(onClick = { pin = true }) { Text(stringResource(R.string.cy_restore_do)) }
        }
        message?.let { Text(it, color = MaterialTheme.colorScheme.secondary) }
        TextButton(onClick = onDone) { Text(stringResource(R.string.cancel)) }
    }
    if (pin) PinDialog({ pin = false }) {
        container.scope.launch {
            val skipped = backup?.let { container.cycle.restore(it) } ?: 0
            message = if (skipped == 0) done else "$done ($skipped)"
            if (skipped == 0) onDone()
        }
    }
}

@Composable
private fun DeletePart(data: CycleData) {
    val container = LocalContext.current.container
    var asking by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf(false) }
    var alsoFasts by remember { mutableStateOf(false) }
    InfoCard(R.string.cy_delete, R.drawable.art_shield) {
        Text(stringResource(R.string.cy_delete_note), style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { asking = true }) { Text(stringResource(R.string.cy_delete), color = MaterialTheme.colorScheme.error) }
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.cy_delete)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.cy_delete_warning, data.bleeds.size, data.days.size))
                    if (data.extras.enteredFasts.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(alsoFasts, { alsoFasts = it })
                            Text(stringResource(R.string.cy_delete_fasts, data.extras.enteredFasts.size))
                        }
                    }
                }
            },
            confirmButton = { Button(onClick = { asking = false; pin = true }) { Text(stringResource(R.string.continue_button)) } },
            dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (pin) PinDialog({ pin = false }) { container.scope.launch { container.cycle.deleteEverything(alsoFasts) } }
}