// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.HijriCalendar
import app.hamrah.prayer.data.Fast
import app.hamrah.prayer.data.FastKind
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.RamadanDay
import app.hamrah.prayer.data.Settings
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.launch

private const val IN_ROW = 6

/** Ramadan day by day like the prayers: the fast, Taraweeh, the Quran and charity, for this year and the earlier ones. */
@Composable
fun RamadanScreen(owner: Person, today: LocalDate, now: Instant, settings: Settings) {
    val context = LocalContext.current
    val container = context.container
    val offset = settings.hijriOffsetDays
    val current = remember(today, offset) { HijriCalendar.of(HijriCalendar.ramadan(today, offset).first(), offset).year }
    var year by rememberSaveable { mutableStateOf(current) }
    val days = remember(year, offset) { HijriCalendar.ramadanOf(year, offset) }
    val fasts by remember(owner) { container.modules.fasts(owner.id) }.collectAsStateWithLifecycle(emptyList())
    val notes by container.settings.ramadan.collectAsStateWithLifecycle(emptyMap())
    var chosenText by rememberSaveable(year) { mutableStateOf(days.lastOrNull { it <= today }?.takeIf { today <= days.last() }?.toString()) }
    var timetable by rememberSaveable { mutableStateOf(false) }
    val kept = remember(fasts) { fasts.filter { it.date != null }.associateBy { it.date } }
    val times = remember(days, settings.place) { days.map { container.schedule.times(it, settings.place) } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { WhatFor(R.string.ramadan_what, Page.FASTS) }
        item { YearHead(year, current, days, today, now, settings) { year = it } }
        item { Totals(days, kept, notes) }
        item {
            HamrahCard {
                Text(stringResource(R.string.rz_days), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.rz_days_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                days.withIndex().chunked(IN_ROW).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { (index, day) ->
                            DayDisc(index + 1, day, today, kept[day], notes["$day"], day.toString() == chosenText, Modifier.weight(1f)) { chosenText = day.toString() }
                        }
                        repeat(IN_ROW - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        chosenText?.let(LocalDate::parse)?.takeIf { it in days.first()..days.last() }?.let { day ->
            item {
                ChosenFast(day, days.indexOf(day) + 1, today, kept[day], notes["$day"] ?: RamadanDay(), { kind ->
                    container.scope.launch { container.modules.recordFast(owner.id, day, kind) }
                }, { fast -> container.scope.launch { container.modules.remove(fast) } }) { edit ->
                    container.scope.launch { container.settings.updateRamadan(day, edit) }
                }
            }
        }
        item {
            TextButton(onClick = { timetable = !timetable }) {
                Text(stringResource(if (timetable) R.string.rz_hide_times else R.string.rz_show_times))
            }
        }
        if (timetable) itemsIndexed(days) { index, date ->
            val shape = MaterialTheme.shapes.medium
            Row(
                Modifier.fillMaxWidth()
                    .then(if (date == today) Modifier.border(1.5.dp, MaterialTheme.colorScheme.secondary, shape) else Modifier)
                    .glass(shape).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("${index + 1}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.secondary)
                Column(Modifier.weight(1f)) {
                    Text(context.formatDate(date), style = MaterialTheme.typography.titleSmall)
                    // The night before the 21st, 23rd, 25th, 27th and 29th fast.
                    if (index + 1 >= 20 && (index + 1) % 2 == 0 && index + 1 < days.size) {
                        Text(
                            stringResource(R.string.odd_night, index + 2), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                }
                Labelled(R.string.sehri_ends, context.formatTime(times[index].fajr))
                Labelled(R.string.iftar, context.formatTime(times[index].maghrib))
            }
        }
        item { Text(stringResource(R.string.rz_private), style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun YearHead(year: Int, current: Int, days: List<LocalDate>, today: LocalDate, now: Instant, settings: Settings, onYear: (Int) -> Unit) {
    val context = LocalContext.current
    HamrahCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(Glyphs.Back, stringResource(R.string.rz_year_before), { onYear(year - 1) }, enabled = year - 1 in HijriCalendar.YEARS)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.rz_year, year), style = MaterialTheme.typography.headlineSmall)
                Text(
                    context.formatDate(days.first()) + " – " + context.formatDate(days.last()),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                )
            }
            RoundIconButton(Glyphs.Forward, stringResource(R.string.rz_year_after), { onYear(year + 1) }, enabled = year < current + 1)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Art(R.drawable.art_lantern, 84.dp)
            Column(Modifier.weight(1f)) {
                when {
                    today < days.first() -> {
                        val left = ChronoUnit.DAYS.between(today, days.first()).toInt()
                        Text(pluralStringResource(R.plurals.in_days, left, left), style = MaterialTheme.typography.headlineSmall)
                    }
                    today <= days.last() -> {
                        Text(stringResource(R.string.rz_day_of, days.indexOf(today) + 1, days.size), style = MaterialTheme.typography.headlineSmall)
                        val times = remember(today, settings.place) { context.container.schedule.times(today, settings.place) }
                        InfoRow(R.string.sehri_ends, context.formatTime(times.fajr))
                        InfoRow(R.string.iftar, context.formatTime(times.maghrib))
                        FastCountdown(times.fajr, times.maghrib, now)
                    }
                    else -> {
                        val ago = ChronoUnit.DAYS.between(days.last(), today).toInt()
                        Text(pluralStringResource(R.plurals.days_ago, ago, ago), style = MaterialTheme.typography.titleLarge)
                    }
                }
                Text(stringResource(R.string.hijri_estimate), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun Totals(days: List<LocalDate>, kept: Map<LocalDate?, Fast>, notes: Map<String, RamadanDay>) {
    val here = days.mapNotNull { kept[it]?.kind }
    val done = days.mapNotNull { notes["$it"] }
    val fasted = here.count { it == FastKind.RAMADAN }
    val paras = done.sumOf { it.paras }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HamrahCard(padding = 14.dp) {
            Text(stringResource(R.string.rz_fasted, fasted, days.size), style = MaterialTheme.typography.titleMedium)
            LinearProgressIndicator({ fasted / days.size.toFloat() }, Modifier.fillMaxWidth())
            Text(stringResource(R.string.rz_quran, paras, paras / 30), style = MaterialTheme.typography.titleSmall)
            LinearProgressIndicator({ (paras % 30).let { if (it == 0 && paras > 0) 1f else it / 30f } }, Modifier.fillMaxWidth())
        }
        // Four beside each other break the longer words.
        listOf(
            done.count { it.taraweeh } to R.string.rz_taraweeh, done.count { it.sadqa } to R.string.rz_sadqa,
            here.count { it == FastKind.MISSED } to R.string.fasts_missed, here.count { it == FastKind.EXCUSED } to R.string.fasts_excused,
        ).chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { (count, label) -> Stat(count, label, Modifier.weight(1f)) }
            }
        }
    }
}

/** The number of the fast, filled once it was kept. An open day looks the same whatever the reason. */
@Composable
private fun DayDisc(
    number: Int, day: LocalDate, today: LocalDate, fast: Fast?, note: RamadanDay?, chosen: Boolean, modifier: Modifier, onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val isKept = fast?.kind == FastKind.RAMADAN
    val ring = when {
        chosen -> scheme.secondary
        fast?.kind == FastKind.MISSED -> scheme.error
        else -> scheme.outlineVariant
    }
    val spoken = listOfNotNull(LocalContext.current.formatDate(day), fast?.let { stringResource(fastLabel(it.kind)) }).joinToString(", ")
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(if (isKept) scheme.primary else Color.Transparent)
                .border(if (chosen || day == today) 2.6.dp else 1.4.dp, if (day == today && !chosen) scheme.primary else ring, CircleShape)
                .selectable(chosen, role = Role.Button, onClick = onClick).semantics { contentDescription = "$number, $spoken" },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "$number", style = MaterialTheme.typography.titleSmall,
                color = if (isKept) scheme.onPrimary else if (day > today) scheme.onSurfaceVariant else scheme.onSurface,
            )
        }
        // One dot each for Taraweeh, the Quran and charity.
        Row(Modifier.padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            listOf(note?.taraweeh == true, (note?.paras ?: 0) > 0, note?.sadqa == true).forEach { done ->
                Box(Modifier.size(5.dp).background(if (done) scheme.secondary else scheme.outlineVariant.copy(alpha = 0.5f), CircleShape))
            }
        }
    }
}

@Composable
private fun ChosenFast(
    day: LocalDate, number: Int, today: LocalDate, fast: Fast?, note: RamadanDay, onRecord: (FastKind) -> Unit, onDelete: (Fast) -> Unit,
    onNote: ((RamadanDay) -> RamadanDay) -> Unit,
) = HamrahCard {
    Text(stringResource(R.string.rz_fast_number, number) + " · " + LocalContext.current.formatDate(day), style = MaterialTheme.typography.titleMedium)
    if (day > today) {
        Text(stringResource(R.string.rz_later), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return@HamrahCard
    }
    Segments(listOf(FastKind.RAMADAN, FastKind.MISSED, FastKind.EXCUSED), fast?.kind, {
        stringResource(
            when (it) {
                FastKind.RAMADAN -> R.string.rz_kept
                FastKind.MISSED -> R.string.rz_missed
                else -> R.string.rz_excused
            },
        )
    }) { kind -> if (fast != null && kind == fast.kind) onDelete(fast) else if (kind != null) onRecord(kind) }
    if (fast != null) TextButton(onClick = { onDelete(fast) }) { Text(stringResource(R.string.undo)) }
    SwitchRow(R.string.rz_taraweeh_done, note.taraweeh) { on -> onNote { it.copy(taraweeh = on) } }
    SwitchRow(R.string.rz_sadqa_given, note.sadqa) { on -> onNote { it.copy(sadqa = on) } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.rz_paras), Modifier.weight(1f))
        Counter("${note.paras}") { step -> onNote { it.copy(paras = (it.paras + step).coerceIn(0, 30)) } }
    }
}

@Composable
private fun Labelled(label: Int, value: String) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(value, style = MaterialTheme.typography.titleSmall)
    Text(
        stringResource(label), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
