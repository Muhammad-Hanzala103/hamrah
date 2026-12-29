// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.annotation.StringRes
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.cycle.CycleData
import app.hamrah.prayer.cycle.CycleImport
import app.hamrah.prayer.cycle.CycleRules
import app.hamrah.prayer.cycle.DayLog
import app.hamrah.prayer.cycle.Estimate
import app.hamrah.prayer.cycle.ImportColumns
import app.hamrah.prayer.cycle.ImportTable
import app.hamrah.prayer.cycle.LhResult
import app.hamrah.prayer.cycle.Phase
import app.hamrah.prayer.cycle.Sign
import app.hamrah.prayer.cycle.SignGroup
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.coroutines.launch

/** The cycle at a glance: which day it is, what is likely now and when the next one is expected. */
@Composable
internal fun CycleRing(data: CycleData, today: LocalDate) {
    val context = LocalContext.current
    val day = CycleRules.dayOfCycle(data, today) ?: return
    val estimate = CycleRules.expect(data)
    HamrahCard(padding = 18.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            // Without an estimate the ring stays empty: there is no usual length to compare with.
            ProgressRing(estimate?.let { day / it.meanDays.toFloat() } ?: 0f, 128.dp, 10.dp) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.cy_day_word), style = MaterialTheme.typography.labelMedium)
                    Text("$day", style = MaterialTheme.typography.displaySmall)
                    estimate?.let { Text(stringResource(R.string.cy_of_about, it.meanDays), style = MaterialTheme.typography.labelSmall) }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CycleRules.phase(data, today)?.let { phase ->
                    Text(stringResource(phaseLabel(phase)), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                    Text(stringResource(phaseTip(phase)), style = MaterialTheme.typography.bodySmall)
                }
                if (estimate == null) Text(stringResource(R.string.cy_not_enough), style = MaterialTheme.typography.bodyMedium)
                else if (data.active == null) {
                    Text(windowText(estimate), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
                    Text(daysLeft(estimate, today), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Text(stringResource(R.string.cy_ring_note), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** "28 March to 30 March", or "around 29 March" when all intervals were equally long. */
@Composable
internal fun windowText(estimate: Estimate): String {
    val context = LocalContext.current
    return if (estimate.earliest == estimate.latest) stringResource(R.string.cy_around, context.formatDate(estimate.next))
    else stringResource(R.string.cy_window, context.formatDate(estimate.earliest), context.formatDate(estimate.latest))
}

/** Never a negative number: once the window has passed, she is asked to look at her entries. */
@Composable
internal fun daysLeft(estimate: Estimate, today: LocalDate): String {
    val first = ChronoUnit.DAYS.between(today, estimate.earliest).toInt()
    val last = ChronoUnit.DAYS.between(today, estimate.latest).toInt()
    return when {
        last < 0 -> stringResource(R.string.cy_window_passed)
        first <= 0 -> stringResource(R.string.cy_window_now)
        first == last -> stringResource(R.string.cy_left_about, first)
        else -> stringResource(R.string.cy_left_range, first, last)
    }
}

@StringRes
internal fun phaseLabel(phase: Phase) = when (phase) {
    Phase.BLEEDING -> R.string.phase_bleeding
    Phase.BEFORE -> R.string.phase_before
    Phase.MIDDLE -> R.string.phase_middle
    Phase.AFTER -> R.string.phase_after
    Phase.SOON -> R.string.phase_soon
    Phase.LATE -> R.string.phase_late
}

@StringRes
private fun phaseTip(phase: Phase) = when (phase) {
    Phase.BLEEDING -> R.string.phase_bleeding_tip
    Phase.BEFORE -> R.string.phase_before_tip
    Phase.MIDDLE -> R.string.phase_middle_tip
    Phase.AFTER -> R.string.phase_after_tip
    Phase.SOON -> R.string.phase_soon_tip
    Phase.LATE -> R.string.phase_late_tip
}

/** Everything beyond the basic questions, folded away until it is wanted. */
@Composable
internal fun MoreOfDay(day: DayLog, onSave: (DayLog) -> Unit) = Column(Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val filled = day.signs.isNotEmpty() || day.pads != null || day.medicine.isNotEmpty()
    var open by remember(day.date) { mutableStateOf(filled) }
    TextButton(onClick = { open = !open }) { Text(stringResource(if (open) R.string.hide else R.string.cy_more_options)) }
    if (!open) return@Column
    SignGroup.entries.forEach { group ->
        Text(stringResource(groupLabel(group)), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Sign.entries.filter { it.group == group }.forEach { sign ->
                FilterChip(sign in day.signs, {
                    onSave(day.copy(signs = if (sign in day.signs) day.signs - sign else day.signs + sign))
                }, { Text(stringResource(signLabel(sign))) })
            }
        }
    }
    Text(stringResource(R.string.cy_pads), style = MaterialTheme.typography.titleSmall)
    Counter(day.pads?.toString() ?: "–") { step -> onSave(day.copy(pads = ((day.pads ?: 0) + step).takeIf { it >= 0 })) }
    var medicine by remember(day.date) { mutableStateOf(day.medicine) }
    OutlinedTextField(medicine, { medicine = it.take(200) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.cy_medicine)) })
    if (medicine.trim() != day.medicine) TextButton(onClick = { onSave(day.copy(medicine = medicine.trim())) }) { Text(stringResource(R.string.save)) }
}

@StringRes
internal fun lhLabel(result: LhResult) = when (result) {
    LhResult.NEGATIVE -> R.string.lh_negative
    LhResult.POSITIVE -> R.string.lh_positive
    LhResult.UNCLEAR -> R.string.lh_unclear
}

@StringRes
private fun groupLabel(group: SignGroup) = when (group) {
    SignGroup.FEELING -> R.string.sg_feeling
    SignGroup.BODY -> R.string.sg_body
    SignGroup.DIGESTION -> R.string.sg_digestion
    SignGroup.SKIN -> R.string.sg_skin
    SignGroup.BLOOD -> R.string.sg_blood
    SignGroup.DISCHARGE -> R.string.sg_discharge
    SignGroup.HELPED -> R.string.sg_helped
}

@StringRes
internal fun signLabel(sign: Sign) = when (sign) {
    Sign.HAPPY -> R.string.sn_happy
    Sign.CALM -> R.string.sn_calm
    Sign.ENERGETIC -> R.string.sn_energetic
    Sign.SENSITIVE -> R.string.sn_sensitive
    Sign.IRRITABLE -> R.string.sn_irritable
    Sign.ANXIOUS -> R.string.sn_anxious
    Sign.SAD -> R.string.sn_sad
    Sign.UNFOCUSED -> R.string.sn_unfocused
    Sign.BREAST_TENDER -> R.string.sn_breast
    Sign.LEG_PAIN -> R.string.sn_leg
    Sign.JOINT_PAIN -> R.string.sn_joint
    Sign.DIZZY -> R.string.sn_dizzy
    Sign.FEVER -> R.string.sn_fever
    Sign.HOT_FLUSH -> R.string.sn_hot
    Sign.CHILLS -> R.string.sn_chills
    Sign.SWELLING -> R.string.sn_swelling
    Sign.INSOMNIA -> R.string.sn_insomnia
    Sign.CONSTIPATION -> R.string.sn_constipation
    Sign.DIARRHOEA -> R.string.sn_diarrhoea
    Sign.GAS -> R.string.sn_gas
    Sign.HUNGRY -> R.string.sn_hungry
    Sign.NO_APPETITE -> R.string.sn_no_appetite
    Sign.OILY_SKIN -> R.string.sn_oily
    Sign.DRY_SKIN -> R.string.sn_dry_skin
    Sign.HAIR_FALL -> R.string.sn_hair
    Sign.CLOTS -> R.string.sn_clots
    Sign.BRIGHT_RED -> R.string.sn_bright
    Sign.DARK_RED -> R.string.sn_dark
    Sign.BROWN -> R.string.sn_brown
    Sign.NO_DISCHARGE -> R.string.sn_none
    Sign.STICKY -> R.string.sn_sticky
    Sign.CREAMY -> R.string.sn_creamy
    Sign.WATERY -> R.string.sn_watery
    Sign.EGG_WHITE -> R.string.sn_egg
    Sign.UNUSUAL -> R.string.sn_unusual
    Sign.PAINKILLER -> R.string.sn_painkiller
    Sign.WARMTH -> R.string.sn_warmth
    Sign.REST -> R.string.sn_rest
    Sign.MOVEMENT -> R.string.sn_movement
    Sign.WARM_DRINK -> R.string.sn_drink
}

/** What her own entries show, in numbers. */
@Composable
internal fun CycleInsights(data: CycleData) = InfoCard(R.string.cy_insights, R.drawable.art_medal) {
    val intervals = CycleRules.intervals(data.bleeds).takeLast(12)
    if (intervals.size < 2 && data.days.isEmpty()) {
        Text(stringResource(R.string.cy_insights_none))
        return@InfoCard
    }
    if (intervals.size >= 2) {
        InfoRow(R.string.cy_mean, stringResource(R.string.days_value, intervals.average().toInt()))
        InfoRow(R.string.cy_range, ltr("${intervals.min()} – ${intervals.max()}"))
        Text(stringResource(if (intervals.max() - intervals.min() <= 7) R.string.cy_regular else R.string.cy_irregular))
    }
    val pains = data.days.mapNotNull { it.pain }
    if (pains.isNotEmpty()) InfoRow(R.string.cy_pain_mean, ltr("%.1f / 10".format(Locale.ENGLISH, pains.average())))
    val common = data.days.flatMap { it.symptoms }.groupingBy { stringResourceId(it) }.eachCount() +
        data.days.flatMap { it.signs }.groupingBy(::signLabel).eachCount()
    if (common.isNotEmpty()) {
        Text(stringResource(R.string.cy_most_often), style = MaterialTheme.typography.titleSmall)
        common.entries.sortedByDescending { it.value }.take(6).forEach { (label, count) -> InfoRow(stringResource(label), stringResource(R.string.days_value, count)) }
    }
}

private fun stringResourceId(symptom: app.hamrah.prayer.data.Symptom) = symptomLabel(symptom)

/** The export of another app: what is in it comes first, and nothing is taken over before she says so. */
@Composable
internal fun ImportCard(bytes: ByteArray, data: CycleData, onDone: () -> Unit) {
    val context = LocalContext.current
    val container = context.container
    var monthFirst by remember { mutableStateOf(false) }
    var columns by remember { mutableStateOf<ImportColumns?>(null) }
    val found = remember(bytes, monthFirst, columns) { CycleImport.read(bytes, monthFirst, columns) } ?: return
    var result by remember { mutableStateOf<Int?>(null) }
    // Counted against what was there before, not against the entries that were just added.
    val known = remember(found) { found.known(data) }
    InfoCard(R.string.cy_import, R.drawable.art_refresh) {
        Text(stringResource(R.string.cy_import_found, found.periods.size, found.days.size))
        found.periods.takeLast(6).reversed().forEach { (first, last) ->
            Text(context.formatDate(first) + " – " + context.formatDate(last), style = MaterialTheme.typography.bodySmall)
        }
        if (found.openStarts.isNotEmpty()) Text(stringResource(R.string.cy_import_no_end, found.openStarts.size), color = MaterialTheme.colorScheme.secondary)
        if (found.ambiguous) {
            Text(stringResource(R.string.cy_import_dates), style = MaterialTheme.typography.titleSmall)
            Segments(listOf(false, true), monthFirst, { stringResource(if (it) R.string.cy_month_first else R.string.cy_day_first) }) { monthFirst = it }
        }
        found.table?.let { ColumnChoice(it, columns, needed = found.isEmpty) { chosen -> columns = chosen } }
        if (known > 0) Text(stringResource(R.string.im_known, known))
        Text(stringResource(R.string.im_zone, ltr(container.schedule.zone.id)), style = MaterialTheme.typography.bodySmall)
        val left = result
        if (left == null) {
            Button(enabled = !found.isEmpty, onClick = {
                container.scope.launch { result = container.cycle.add(found.data(container.schedule.zone, container.clock.instant())) }
            }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.cy_import_do)) }
        } else {
            Text(
                stringResource(R.string.restore_done) + if (left > 0) " " + stringResource(R.string.cy_import_left, left) else "",
                color = MaterialTheme.colorScheme.primary,
            )
            TextButton(onClick = {
                container.scope.launch {
                    container.cycle.undo()
                    result = null
                }
            }) { Text(stringResource(R.string.undo)) }
        }
        TextButton(onClick = onDone) { Text(stringResource(if (left == null) R.string.cancel else R.string.hide)) }
    }
}


/** What each column of an unknown table holds. */
@Composable
private fun ColumnChoice(table: ImportTable, chosen: ImportColumns?, needed: Boolean, onChoose: (ImportColumns?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    if (needed && chosen == null) Text(stringResource(R.string.im_columns_needed), color = MaterialTheme.colorScheme.secondary)
    TextButton(onClick = { open = !open; if (!open) onChoose(null) }) { Text(stringResource(if (open) R.string.hide else R.string.im_columns)) }
    if (!open) return
    table.sample.forEach { row -> Text(ltr(row.joinToString("  |  ") { it.take(24) }), style = MaterialTheme.typography.bodySmall) }
    val now = chosen ?: ImportColumns()
    listOf<Triple<Int, Int?, (Int?) -> ImportColumns>>(
        Triple(R.string.im_start, now.start) { now.copy(start = it) },
        Triple(R.string.im_end, now.end) { now.copy(end = it) },
        Triple(R.string.im_day, now.day) { now.copy(day = it) },
        Triple(R.string.im_flow, now.flow) { now.copy(flow = it) },
    ).forEach { (label, column, with) ->
        Text(stringResource(label), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            table.head.forEachIndexed { index, name -> FilterChip(index == column, { onChoose(with(index.takeIf { it != column })) }, { Text(name.ifEmpty { "${index + 1}" }) }) }
        }
    }
}