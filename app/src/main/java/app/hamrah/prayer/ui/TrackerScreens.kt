// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.annotation.StringRes
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.core.time.TimeWindow
import app.hamrah.prayer.data.PrayerStatus
import app.hamrah.prayer.data.Settings
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

private enum class PrayersView { DAY, RECORD }

@Composable
fun PrayersScreen(
    state: TrackerState,
    settings: Settings,
    onShowDate: (LocalDate) -> Unit,
    onLogNow: (LocalDate, Prayer) -> Unit,
    onSetTime: (Prayer, LocalTime) -> Unit,
    onMissed: (Prayer) -> Unit,
    onDelete: (Prayer) -> Unit,
) {
    var view by rememberSaveable { mutableStateOf(PrayersView.DAY) }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.weight(1f)) {
                Segments(
                    PrayersView.entries, view,
                    { stringResource(if (it == PrayersView.DAY) R.string.today_title else R.string.record_title) },
                ) { view = it }
            }
            LanguageButton()
        }
        when (view) {
            PrayersView.DAY -> PrayerDay(
                state, onShowDate, { onLogNow(state.times.date, it) }, onSetTime, onMissed, onDelete,
            )
            PrayersView.RECORD -> RecordList(state, settings, onLogNow)
        }
    }
}

@Composable
private fun PrayerDay(
    state: TrackerState,
    onShowDate: (LocalDate) -> Unit,
    onLogNow: (Prayer) -> Unit,
    onSetTime: (Prayer, LocalTime) -> Unit,
    onMissed: (Prayer) -> Unit,
    onDelete: (Prayer) -> Unit,
) {
    var editing by remember { mutableStateOf<Prayer?>(null) }
    var choosingDate by remember { mutableStateOf(false) }
    var showNafl by rememberSaveable { mutableStateOf(false) }
    var details by rememberSaveable { mutableStateOf<Prayer?>(null) }
    val context = LocalContext.current
    val prayed by remember(state.owner) { context.container.modules.nafl(state.owner.id) }.collectAsStateWithLifecycle(emptyList())
    fun toggle(prayer: Prayer) { details = prayer.takeIf { it != details } }
    val (required, nafl) = state.rows.partition { it.slot.prayer.hasQaza }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = pagePadding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton(
                    Glyphs.Back, stringResource(R.string.previous_day), { onShowDate(state.times.date.minusDays(1)) },
                )
                Text(
                    context.formatDate(state.times.date),
                    Modifier.weight(1f).clip(CircleShape).clickable { choosingDate = true }.padding(vertical = 10.dp),
                    style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
                )
                RoundIconButton(
                    Glyphs.Forward, stringResource(R.string.next_day), { onShowDate(state.times.date.plusDays(1)) },
                    enabled = state.times.date < state.today,
                )
            }
        }
        item {
            HamrahCard(Modifier.animateContentSize(), padding = 6.dp) {
                val (rising, noon, setting) = state.times.makroohWindows
                required.forEach { row ->
                    val prayer = row.slot.prayer
                    PrayerLine(state, row, prayer == details, { toggle(prayer) }, { onLogNow(prayer) }) { editing = prayer }
                    if (prayer == Prayer.FAJR) {
                        MakroohLine(R.string.makrooh_rising, rising, state.now)
                        MakroohLine(R.string.makrooh_noon, noon, state.now)
                    }
                    if (prayer == Prayer.ASR) MakroohLine(R.string.makrooh_setting, setting, state.now)
                }
            }
        }
        item {
            HamrahCard(Modifier.animateContentSize(), padding = 6.dp) {
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { showNafl = !showNafl }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Art(R.drawable.art_lantern, 46.dp)
                    Text(stringResource(R.string.nafl_prayers), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(if (showNafl) R.string.hide else R.string.show),
                        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge,
                    )
                }
                if (showNafl) {
                    nafl.forEach { row ->
                        val prayer = row.slot.prayer
                        PrayerLine(state, row, prayer == details, { toggle(prayer) }, { onLogNow(prayer) }) { editing = prayer }
                    }
                    NaflLog(prayed, state.owner.id, state.times.date, state.times.date == state.today)
                }
            }
        }
    }

    if (choosingDate) {
        DateDialog(state.times.date, { onShowDate(minOf(it, state.today)) }) { choosingDate = false }
    }
    val row = state.rows.firstOrNull { it.slot.prayer == editing }
    if (row != null) {
        EditPrayerDialog(
            state = state,
            row = row,
            onDismiss = { editing = null },
            onSetTime = { onSetTime(row.slot.prayer, it); editing = null },
            onMissed = { onMissed(row.slot.prayer); editing = null },
            onDelete = { onDelete(row.slot.prayer); editing = null },
        )
    }
}

@Composable
private fun MakroohLine(@StringRes label: Int, window: TimeWindow, now: Instant) {
    val context = LocalContext.current
    val color = if (now in window) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(start = 60.dp, end = 14.dp, top = 3.dp, bottom = 3.dp)) {
        Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = color)
        Text(
            stringResource(R.string.time_range, context.formatTime(window.start), context.formatTime(window.end)),
            style = MaterialTheme.typography.bodySmall, color = color,
        )
    }
}

/** A tap shows the rakats; a change of the entry is one tap further. */
@Composable
private fun PrayerLine(
    state: TrackerState, row: PrayerRow, expanded: Boolean, onToggle: () -> Unit, onLogNow: () -> Unit, onEdit: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val started = row.slot.window.start <= state.now
    val open = state.now in row.slot.window
    val entry = row.entry
    val unanswered = stringResource(R.string.did_you_pray)
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(
            Modifier.semantics {
                if (entry == null && started && !open && row.slot.prayer.hasQaza && !state.paused) contentDescription = unanswered
            },
        ) {
            StatusDisc(
                done = entry?.status == PrayerStatus.ADA || entry?.status == PrayerStatus.QAZA_DONE,
                size = 34.dp,
                ring = when {
                    entry?.status == PrayerStatus.QAZA_DUE -> MaterialTheme.colorScheme.error
                    open -> MaterialTheme.colorScheme.secondary
                    else -> MaterialTheme.colorScheme.outlineVariant
                },
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                context.prayerLabel(row.slot.prayer, row.slot.date), style = MaterialTheme.typography.titleMedium,
                color = if (started) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val prayedAt = entry?.prayedAt
            Text(
                when {
                    entry?.status == PrayerStatus.ADA && prayedAt != null ->
                        stringResource(R.string.prayed_at, context.formatTime(prayedAt))
                    entry?.status == PrayerStatus.QAZA_DONE -> stringResource(R.string.qaza_done)
                    entry?.status == PrayerStatus.QAZA_DUE -> stringResource(R.string.qaza_due)
                    else -> stringResource(
                        R.string.time_range, context.formatTime(row.slot.window.start), context.formatTime(row.slot.window.end),
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (entry?.status == PrayerStatus.QAZA_DUE) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (entry == null && row.jamaat != null) JamaatText(row.jamaat)
        }
        if (entry == null && open && !state.paused) {
            GoldButton(stringResource(R.string.mark_prayed), {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                onLogNow()
            })
        } else {
            Icon(
                Glyphs.Forward, stringResource(if (expanded) R.string.hide else R.string.show),
                Modifier.size(16.dp).rotate(if (expanded) -90f else 90f), tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (expanded) {
        Column(Modifier.fillMaxWidth().padding(start = 60.dp, end = 14.dp, bottom = 8.dp)) {
            RakatList(row.slot.prayer, row.slot.date)
            if (started) TextButton(onClick = onEdit) { Text(stringResource(R.string.prayer_edit)) }
        }
    }
}

@Composable
private fun JamaatText(time: Instant) = Text(
    stringResource(R.string.jamaat_at, LocalContext.current.formatTime(time)),
    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditPrayerDialog(
    state: TrackerState,
    row: PrayerRow,
    onDismiss: () -> Unit,
    onSetTime: (LocalTime) -> Unit,
    onMissed: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val initial = (row.entry?.prayedAt ?: minOf(state.now, row.slot.window.start))
        .atZone(context.container.schedule.zone)
    val picker = rememberTimePickerState(initial.hour, initial.minute)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(context.prayerLabel(row.slot.prayer, row.slot.date)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.when_prayed))
                TimeInput(picker)
                if (row.slot.prayer.hasQaza && row.slot.window.end <= state.now &&
                    row.entry?.status != PrayerStatus.QAZA_DUE
                ) {
                    TextButton(onClick = onMissed) { Text(stringResource(R.string.mark_missed)) }
                }
                if (row.entry != null) {
                    TextButton(onClick = onDelete) { Text(stringResource(R.string.delete_entry)) }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSetTime(LocalTime.of(picker.hour, picker.minute)) }) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun RecordList(state: TrackerState, settings: Settings, onMadeUp: (LocalDate, Prayer) -> Unit) {
    val context = LocalContext.current
    val open = LocalOpen.current
    val prayed by remember(state.owner) { context.container.modules.nafl(state.owner.id) }.collectAsStateWithLifecycle(emptyList())
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = pagePadding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            HamrahCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Art(R.drawable.art_flame, 104.dp)
                    Column {
                        Text("${state.stats.streakDays}", style = MaterialTheme.typography.displayLarge)
                        Text(
                            pluralStringResource(R.plurals.streak_label, state.stats.streakDays),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Stat(state.stats.onTime, R.string.on_time, Modifier.weight(1f))
                Stat(state.stats.qazaDone, R.string.qaza_done, Modifier.weight(1f))
                Stat(state.stats.qazaDue, R.string.qaza_due, Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton({ open(Page.CALENDAR, "report") }, Modifier.weight(1f)) { Text(stringResource(R.string.report_title)) }
                FilledTonalButton({ open(Page.SHARE, "streak") }, Modifier.weight(1f)) { Text(stringResource(R.string.share)) }
            }
        }
        item { NaflHistory(prayed) }
        item { RewardCard(settings.reward, state.stats.streakDays, state.summary.done == Prayer.farz.size) }
        if (state.qazaDue.isNotEmpty()) item { SectionTitle(stringResource(R.string.qaza_due)) }
        items(state.qazaDue, key = { it.id }) { entry ->
            HamrahCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(context.prayerLabel(entry.prayer, entry.date), style = MaterialTheme.typography.titleMedium)
                        Text(
                            context.formatDate(entry.date), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FilledTonalButton(onClick = { onMadeUp(entry.date, entry.prayer) }) {
                        Text(stringResource(R.string.made_up))
                    }
                }
            }
        }
    }
}

@Composable
internal fun Stat(value: Int, label: Int, modifier: Modifier) {
    HamrahCard(modifier, padding = 12.dp) {
        Text("$value", Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Text(
            stringResource(label), Modifier.fillMaxWidth(), style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
    }
}
