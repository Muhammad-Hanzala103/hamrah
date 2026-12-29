// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.HijriCalendar
import app.hamrah.prayer.data.Fast
import app.hamrah.prayer.data.FastKind
import app.hamrah.prayer.data.FastRules
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.Settings
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.launch

/** Position of the day in the list, to come back to it from the history. */
private const val DAY_ITEM = 2

/** Every fast of one person: Ramadan, those still owed, and nafl. Never shown to anybody else. */
@Composable
fun FastsScreen(owner: Person, today: LocalDate, now: Instant, settings: Settings, target: String? = null) {
    val container = LocalContext.current.container
    val repository = container.modules
    val stored by remember(owner) { repository.fasts(owner.id) }.collectAsStateWithLifecycle(null)
    var chosenText by rememberSaveable { mutableStateOf(minOf(dayFor(target, today, settings.hijriOffsetDays) ?: today, today).toString()) }
    var editingEarlier by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val fasts: List<Fast> = stored ?: return

    val chosen = LocalDate.parse(chosenText)
    val pauses by container.pauses.pauses.collectAsStateWithLifecycle(null)
    // Days without an entry are only listed once it is known which ones nobody should be asked about.
    val pending = remember(fasts, pauses, today) {
        pauses?.let { FastRules.pending(fasts, today, settings.hijriOffsetDays, it.days(container.schedule.zone, today)) }.orEmpty()
    }
    val due = FastRules.due(fasts)
    val earlier = fasts.firstOrNull { it.date == null }?.count ?: 0
    val dated = fasts.filter { it.date != null }.sortedByDescending { it.date }

    LazyColumn(
        Modifier.fillMaxSize(),
        state = list,
        contentPadding = pagePadding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { WhatFor(R.string.fasts_what, Page.RAMADAN) }
        item {
            HamrahCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Art(R.drawable.art_dates, 118.dp)
                    Column {
                        Text("$due", style = MaterialTheme.typography.displayLarge)
                        Text(
                            pluralStringResource(R.plurals.fasts_due, due), color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        item {
            DayCard(
                chosen, today, now, settings, fasts.firstOrNull { it.date == chosen }, due,
                onShow = { chosenText = minOf(it, today).toString() },
                onRecord = { container.scope.launch { repository.recordFast(owner.id, chosen, it) } },
                onDelete = { container.scope.launch { repository.remove(it) } },
            )
        }
        item {
            HamrahCard(onClick = { editingEarlier = true }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.fasts_earlier), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.fasts_earlier_hint), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text("$earlier", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.secondary)
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(
                    FastKind.RAMADAN to R.string.fasts_ramadan, FastKind.QAZA to R.string.fasts_made_up,
                    FastKind.NAFL to R.string.fasts_nafl,
                ).forEach { (kind, label) -> Stat(fasts.count { it.kind == kind }, label, Modifier.weight(1f)) }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Stat(fasts.count { it.kind == FastKind.MISSED }, R.string.fasts_missed, Modifier.weight(1f))
                Stat(fasts.count { it.kind == FastKind.EXCUSED }, R.string.fasts_excused, Modifier.weight(1f))
                Stat(pending.size, R.string.fasts_pending, Modifier.weight(1f))
            }
        }
        if (pending.isNotEmpty()) item {
            val context = LocalContext.current
            HamrahCard {
                Text(stringResource(R.string.fasts_pending_note), style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pending.forEach { day ->
                        SuggestionChip({
                            chosenText = day.toString()
                            scope.launch { list.animateScrollToItem(DAY_ITEM) }
                        }, { Text(context.formatDate(day)) })
                    }
                }
            }
        }
        if (dated.isNotEmpty()) item { SectionTitle(stringResource(R.string.record_title)) }
        items(dated, key = { it.id }) { fast ->
            FastRow(fast) {
                chosenText = fast.date.toString()
                scope.launch { list.animateScrollToItem(DAY_ITEM) }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.fasts_private), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.fasts_note), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (editingEarlier) {
        EarlierDialog(earlier, { container.scope.launch { repository.setEarlierFasts(owner.id, it) } }) { editingEarlier = false }
    }
}

/** What this page is for, and the way to the one that is easily taken for it. */
@Composable
internal fun WhatFor(text: Int, other: Page) {
    val open = LocalOpen.current
    Column {
        Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = { open(other, null) }) { Text(stringResource(other.title)) }
    }
}

@Composable
private fun DayCard(
    date: LocalDate,
    today: LocalDate,
    now: Instant,
    settings: Settings,
    fast: Fast?,
    due: Int,
    onShow: (LocalDate) -> Unit,
    onRecord: (FastKind) -> Unit,
    onDelete: (Fast) -> Unit,
) {
    val context = LocalContext.current
    val hijri = HijriCalendar.of(date, settings.hijriOffsetDays)
    val times = remember(date, settings.place) { context.container.schedule.times(date, settings.place) }
    var choosing by remember { mutableStateOf(false) }
    HamrahCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(Glyphs.Back, stringResource(R.string.previous_day), { onShow(date.minusDays(1)) })
            Column(
                Modifier.weight(1f).clip(CircleShape).clickable { choosing = true }.padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(context.formatDate(date), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Text(
                    stringResource(
                        R.string.hijri_date, hijri.day, stringArrayResource(R.array.hijri_months)[hijri.month - 1], hijri.year,
                    ),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary,
                )
            }
            RoundIconButton(Glyphs.Forward, stringResource(R.string.next_day), { onShow(date.plusDays(1)) }, enabled = date < today)
        }
        InfoRow(R.string.sehri_ends, context.formatTime(times.fajr))
        InfoRow(R.string.iftar, context.formatTime(times.maghrib))
        if (date == today) FastCountdown(times.fajr, times.maghrib, now)
        when {
            fast != null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FastDisc(fast.kind)
                Text(stringResource(fastLabel(fast.kind)), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { onDelete(fast) }) { Text(stringResource(R.string.undo)) }
            }
            hijri.month == HijriCalendar.RAMADAN -> {
                GoldButton(stringResource(R.string.fast_kept), { onRecord(FastKind.RAMADAN) }, Modifier.fillMaxWidth())
                Secondary(R.string.mark_missed) { onRecord(FastKind.MISSED) }
                Secondary(R.string.fast_excused) { onRecord(FastKind.EXCUSED) }
            }
            FastRules.isForbidden(hijri) ->
                Text(stringResource(R.string.fast_forbidden), color = MaterialTheme.colorScheme.secondary)
            else -> {
                if (due > 0) GoldButton(stringResource(R.string.fast_qaza), { onRecord(FastKind.QAZA) }, Modifier.fillMaxWidth())
                Secondary(R.string.fast_nafl) { onRecord(FastKind.NAFL) }
            }
        }
    }
    if (choosing) DateDialog(date, onShow) { choosing = false }
}

/** Until Sehri ends, then until Iftar; nothing after that. */
@Composable
internal fun FastCountdown(sehri: Instant, iftar: Instant, now: Instant) {
    val (label, end) = when {
        now < sehri -> R.string.sehri_ends to sehri
        now < iftar -> R.string.iftar to iftar
        else -> return
    }
    val left = Duration.between(now, end)
    Text(
        stringResource(label) + ": " + stringResource(R.string.time_left, left.toHours().toInt(), (left.toMinutes() % 60).toInt()),
        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.secondary,
    )
}

@Composable
private fun Secondary(label: Int, onClick: () -> Unit) =
    FilledTonalButton(onClick, Modifier.fillMaxWidth()) { Text(stringResource(label)) }

@Composable
private fun FastDisc(kind: FastKind) = StatusDisc(
    !kind.isOwed, 34.dp,
    if (kind.isOwed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant,
)

@Composable
private fun FastRow(fast: Fast, onClick: () -> Unit) = HamrahCard(onClick = onClick, padding = 12.dp) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FastDisc(fast.kind)
        Column(Modifier.weight(1f)) {
            Text(stringResource(fastLabel(fast.kind)), style = MaterialTheme.typography.titleMedium)
            Text(
                fast.date?.let { LocalContext.current.formatDate(it) }.orEmpty(), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EarlierDialog(count: Int, onSave: (Int) -> Unit, onClose: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(if (count == 0) "" else "$count") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.fasts_earlier)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.fasts_earlier_hint))
                OutlinedTextField(
                    text, { typed -> text = typed.filter { it in '0'..'9' }.take(4) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(text.toIntOrNull() ?: 0); onClose() }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

internal fun fastLabel(kind: FastKind) = when (kind) {
    FastKind.RAMADAN -> R.string.fast_ramadan_kept
    FastKind.MISSED -> R.string.fast_missed
    FastKind.QAZA -> R.string.fast_qaza
    FastKind.NAFL -> R.string.fast_nafl
    FastKind.EXCUSED -> R.string.fast_excused
}
