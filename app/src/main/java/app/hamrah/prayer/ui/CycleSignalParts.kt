// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.cycle.CycleData
import app.hamrah.prayer.cycle.CycleReport
import app.hamrah.prayer.cycle.CycleRules
import app.hamrah.prayer.cycle.CycleSignals
import app.hamrah.prayer.cycle.CycleTrends
import app.hamrah.prayer.cycle.DayLog
import app.hamrah.prayer.cycle.Disturbance
import app.hamrah.prayer.cycle.Doubt
import app.hamrah.prayer.cycle.Evidence
import app.hamrah.prayer.cycle.LhResult
import app.hamrah.prayer.cycle.LifeStage
import app.hamrah.prayer.cycle.ReportChoice
import app.hamrah.prayer.cycle.ReportPart
import app.hamrah.prayer.data.TextLanguage
import app.hamrah.prayer.share.DoctorReport
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun Change.track(on: Boolean, now: Instant) = this { it.copy(extras = it.extras.copy(trackSignals = on, updatedAt = now)) }

/** Asked once at the beginning. Both answers can be changed under "Privacy". */
@Composable
internal fun SignalsOffer(data: CycleData, now: Instant, change: Change) {
    if (data.extras.trackSignals != null) return
    InfoCard(R.string.cs_title, R.drawable.art_care) {
        Text(stringResource(R.string.cs_offer))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { change.track(true, now) }) { Text(stringResource(R.string.cs_offer_yes)) }
            TextButton(onClick = { change.track(false, now) }) { Text(stringResource(R.string.not_now)) }
        }
    }
}

@Composable
internal fun SignalsSwitch(data: CycleData, now: Instant, change: Change) = InfoCard(R.string.cs_title, R.drawable.art_care) {
    SwitchRow(R.string.cs_switch, data.extras.trackSignals == true, R.string.cs_switch_note) { change.track(it, now) }
}

@StringRes
private fun disturbanceLabel(cause: Disturbance) = when (cause) {
    Disturbance.ILLNESS -> R.string.ds_illness
    Disturbance.SHORT_SLEEP -> R.string.ds_sleep
    Disturbance.LATE_READING -> R.string.ds_late
    Disturbance.MEDICINE -> R.string.ds_medicine
    Disturbance.TRAVEL -> R.string.ds_travel
}

/** The strip with its own time, and the temperature with what may have disturbed it. */
@Composable
internal fun ReadingFields(day: DayLog, onSave: (DayLog) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val container = LocalContext.current.container
    val zone = container.schedule.zone
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.lh_title), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        if (day.lh != null) TextButton(onClick = { onSave(day.copy(lh = null, lhAt = null)) }) { Text(stringResource(R.string.cy_clear)) }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LhResult.entries.forEach { result ->
            FilterChip(day.lh == result, {
                val now = container.clock.instant()
                val at = day.lhAt ?: now.takeIf { it.atZone(zone).toLocalDate() == day.date } ?: day.date.atTime(LocalTime.NOON).atZone(zone).toInstant()
                onSave(day.copy(lh = result, lhAt = at))
            }, { Text(stringResource(lhLabel(result))) })
        }
    }
    if (day.lh != null) MomentButton(R.string.lh_time, day.lhAt) { at ->
        // The strip belongs to this day, only its time can be corrected here.
        val time = at.atZone(zone).toLocalTime()
        onSave(day.copy(lhAt = minOf(day.date.atTime(time).atZone(zone).toInstant(), container.clock.instant())))
    }
    Text(stringResource(R.string.cy_temperature), style = MaterialTheme.typography.titleSmall)
    Counter(day.temperature?.let { ltr("%.2f °C".format(Locale.ENGLISH, it / 100.0)) } ?: "–") { step ->
        onSave(day.copy(temperature = (day.temperature?.plus(step * 5) ?: 3650).coerceIn(3400, 4200)))
    }
    if (day.temperature != null) {
        TextButton(onClick = { onSave(day.copy(temperature = null, disturbed = emptySet())) }) { Text(stringResource(R.string.cy_clear)) }
        Text(stringResource(R.string.ds_title), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Disturbance.entries.forEach { cause ->
                FilterChip(cause in day.disturbed, {
                    onSave(day.copy(disturbed = if (cause in day.disturbed) day.disturbed - cause else day.disturbed + cause))
                }, { Text(stringResource(disturbanceLabel(cause))) })
            }
        }
    }
}

private const val STATPEARLS = "https://www.ncbi.nlm.nih.gov/books/NBK564316/"
private const val WOMENS_HEALTH = "https://womenshealth.gov/menstrual-cycle/your-menstrual-cycle"
private const val CLEVELAND_BBT = "https://my.clevelandclinic.org/health/articles/21065-basal-body-temperature"
private const val CLEVELAND_CYCLE = "https://my.clevelandclinic.org/health/diseases/10132-menstrual-cycle"
private const val NHS = "https://www.nhs.uk/conditions/periods/"
private const val TEENS = "https://pubmed.ncbi.nlm.nih.gov/35527220/"

@Composable
private fun Sources(vararg sources: Pair<String, String>) {
    val links = LocalUriHandler.current
    FlowRow { sources.forEach { (name, address) -> TextButton(onClick = { links.openUri(address) }) { Text(name) } } }
}

/** What the evidence of this cycle allows to be said, what it stands on, and always the same warning. */
@Composable
internal fun SignalsCard(data: CycleData, now: Instant) {
    val context = LocalContext.current
    val zone = context.container.schedule.zone
    val signals = remember(data, now) { CycleSignals.read(data, now, zone) }
    val tracking = data.extras.trackSignals == true
    if (signals.evidence == Evidence.NONE && !tracking) return
    val soft = MaterialTheme.typography.bodySmall
    InfoCard(R.string.ev_title, R.drawable.art_moon) {
        Text(
            stringResource(
                when (signals.evidence) {
                    Evidence.NONE -> R.string.cy_not_enough
                    Evidence.CALENDAR -> R.string.ev_calendar
                    Evidence.LH -> R.string.ev_lh
                    Evidence.TEMPERATURE -> R.string.ev_temperature
                    Evidence.UNCLEAR -> R.string.ev_unclear
                },
            ),
            style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary,
        )
        // The strip stays visible with its time, whatever else is said.
        signals.lhAt?.let { at -> Text(stringResource(R.string.ev_lh_at, context.formatDate(at.atZone(zone).toLocalDate()) + " · " + context.formatTime(at)), style = MaterialTheme.typography.titleSmall) }
        when (signals.evidence) {
            Evidence.CALENDAR -> CycleRules.expect(data)?.let(CycleRules::middleDays)?.let {
                Text(stringResource(R.string.ev_calendar_note, context.formatDate(it.start), context.formatDate(it.endInclusive)))
            }
            Evidence.LH -> Text(stringResource(R.string.ev_lh_note))
            Evidence.TEMPERATURE -> signals.rise?.let {
                Text(stringResource(R.string.ev_temperature_note, context.formatDate(it.first), ltr("%.2f".format(Locale.ENGLISH, it.above / 100.0))))
            }
            Evidence.UNCLEAR -> {
                signals.doubts.forEach { doubt ->
                    Text(
                        "• " + stringResource(
                            when (doubt) {
                                Doubt.LH_WITHOUT_RISE -> R.string.dt_no_rise
                                Doubt.RISE_AND_LH_APART -> R.string.dt_apart
                                Doubt.DISTURBED -> R.string.dt_disturbed
                                Doubt.NEW_LH_AFTER_RISE -> R.string.dt_new_strip
                                Doubt.STRIP_UNCLEAR -> R.string.dt_strip
                            },
                        ),
                    )
                }
                Text(stringResource(R.string.ev_unclear_note), style = soft)
            }
            Evidence.NONE -> Unit
        }
        if (signals.usable + signals.leftOut > 0) Text(stringResource(R.string.ev_counts, signals.usable, signals.leftOut), style = soft)
        InfoRow(R.string.ev_signal, stringResource(R.string.ev_signal_unknown))
        Text(stringResource(R.string.ev_signal_note), style = soft)
        Text(stringResource(R.string.ev_warning), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleSmall)
        if (tracking) {
            Text(stringResource(R.string.ev_rule), style = soft)
            Sources("StatPearls" to STATPEARLS, "Cleveland Clinic" to CLEVELAND_BBT, "Office on Women’s Health" to WOMENS_HEALTH)
        }
    }
}

/** Repeated symptoms with their full counts, and the pain around the start. */
@Composable
internal fun TrendsCard(data: CycleData) = InfoCard(R.string.tr_title, R.drawable.art_medal) {
    val patterns = remember(data) { CycleTrends.patterns(data) }
    if (patterns.isEmpty()) Text(stringResource(R.string.tr_none))
    patterns.forEach { pattern ->
        val on = when {
            pattern.offset < 0 -> pluralStringResource(R.plurals.tr_before, -pattern.offset, -pattern.offset)
            pattern.offset > 0 -> pluralStringResource(R.plurals.tr_after, pattern.offset, pattern.offset)
            else -> stringResource(R.string.tr_first_day)
        }
        Text(stringResource(R.string.tr_line, stringResource(symptomLabel(pattern.symptom)), on, pattern.seen, pattern.asked))
        Text(stringResource(R.string.tr_counts, pattern.without, pattern.missing), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (patterns.isNotEmpty()) Text(stringResource(R.string.tr_note), style = MaterialTheme.typography.bodySmall)
    val pain = remember(data) { CycleTrends.painAroundStart(data) }
    if (pain.any { it.answers > 0 }) {
        Text(stringResource(R.string.tr_pain), style = MaterialTheme.typography.titleSmall)
        BarChart(
            pain.map { day ->
                // The first day of bleeding is day 1; there is no day 0.
                val number = if (day.offset >= 0) day.offset + 1 else day.offset
                Bar(
                    ltr("$number"), day.pain?.roundToInt(),
                    stringResource(R.string.tr_pain_spoken, number, day.pain?.let { "%.1f".format(Locale.ENGLISH, it) } ?: "–", day.answers),
                )
            },
            highest = 10,
        )
        Text(stringResource(R.string.tr_pain_note), style = MaterialTheme.typography.bodySmall)
    }
}

/** General guidance by stage of life. It never touches her own estimate. */
@Composable
internal fun LifeStageCard(data: CycleData, now: Instant, change: Change) = InfoCard(R.string.ls_title, R.drawable.art_scroll) {
    val chosen = data.extras.lifeStage
    val stages = listOf(LifeStage.ADULT, LifeStage.FIRST_YEARS).sortedByDescending { it == chosen }
    stages.forEach { stage ->
        val adult = stage == LifeStage.ADULT
        Text(
            stringResource(if (adult) R.string.ls_adult else R.string.ls_first), style = MaterialTheme.typography.titleSmall,
            color = if (stage == chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        Text(stringResource(if (adult) R.string.ls_adult_text else R.string.ls_first_text))
    }
    Text(stringResource(R.string.ls_note), style = MaterialTheme.typography.bodySmall)
    Text(stringResource(R.string.ls_doctor), style = MaterialTheme.typography.bodySmall)
    Text(stringResource(R.string.ls_choose), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LifeStage.entries.forEach { stage ->
            FilterChip(stage == chosen, {
                change { it.copy(extras = it.extras.copy(lifeStage = stage.takeIf { stage != chosen }, updatedAt = now)) }
            }, { Text(stringResource(if (stage == LifeStage.ADULT) R.string.ls_adult else R.string.ls_first)) })
        }
    }
    Sources("Cleveland Clinic" to CLEVELAND_CYCLE, "NHS" to NHS, "Office on Women’s Health" to WOMENS_HEALTH, "PubMed 35527220" to TEENS)
}

/** Honest about its state: there is no sender, so nothing can be switched on. The wording can be read. */
@Composable
internal fun EmailCard() = InfoCard(R.string.em_title, R.drawable.art_bell) {
    var shown by remember { mutableStateOf(false) }
    Text(stringResource(R.string.em_state), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
    Text(stringResource(R.string.em_note), style = MaterialTheme.typography.bodySmall)
    TextButton(onClick = { shown = !shown }) { Text(stringResource(if (shown) R.string.hide else R.string.em_preview)) }
    if (shown) Surface(shape = RoundedCornerShape(16.dp), color = Color(0xFFFFFDF7), contentColor = Color(0xFF1B2A24), border = BorderStroke(1.dp, Color(0xFFD8CFB6))) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.em_subject), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.em_greeting))
            Text(stringResource(R.string.em_body))
            Text(
                stringResource(R.string.em_button), Modifier.border(1.dp, Color(0xFF0B5D44), RoundedCornerShape(12.dp)).padding(horizontal = 18.dp, vertical = 10.dp),
                color = Color(0xFF0B5D44), style = MaterialTheme.typography.labelLarge,
            )
            Text(stringResource(R.string.em_footer), style = MaterialTheme.typography.bodySmall)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// The report for a doctor

@StringRes
private fun partLabel(part: ReportPart) = when (part) {
    ReportPart.SYMPTOMS -> R.string.symptoms
    ReportPart.PAIN -> R.string.cy_pain
    ReportPart.STRIPS -> R.string.dr_strips
    ReportPart.TEMPERATURE -> R.string.cy_temperature
    ReportPart.ESTIMATE -> R.string.dr_estimated
    ReportPart.NOTES -> R.string.dr_notes
}

@StringRes
private fun languageLabel(language: TextLanguage) = when (language) {
    TextLanguage.ENGLISH -> R.string.language_english
    TextLanguage.URDU -> R.string.language_urdu
    TextLanguage.ROMAN -> R.string.language_roman
    TextLanguage.ARABIC -> R.string.language_arabic
}

/** Choose, see every page exactly as it will be, and only then save or share it. */
@Composable
internal fun DoctorReportCard(data: CycleData, files: CycleFiles) {
    val context = LocalContext.current
    val container = context.container
    var choice by remember { mutableStateOf(ReportChoice()) }
    val own = textLanguage()
    var language by remember { mutableStateOf(own) }
    var asking by remember { mutableStateOf(false) }
    // Any other choice needs new pages, and the PIN once more.
    var made by remember(choice, language, data) { mutableStateOf<DoctorReport?>(null) }
    InfoCard(R.string.dr_title, R.drawable.art_scroll) {
        Text(stringResource(R.string.dr_card_note), style = MaterialTheme.typography.bodySmall)
        Segments(listOf(6, 12), choice.months, { stringResource(R.string.dr_months, it) }) { choice = choice.copy(months = it) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReportPart.entries.forEach { part ->
                FilterChip(part in choice.parts, {
                    choice = choice.copy(parts = if (part in choice.parts) choice.parts - part else choice.parts + part)
                }, { Text(stringResource(partLabel(part))) })
            }
        }
        Text(stringResource(R.string.dr_language), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextLanguage.entries.forEach { FilterChip(it == language, { language = it }, { Text(stringResource(languageLabel(it))) }) }
        }
        val report = made
        if (report == null) Button(onClick = { asking = true }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.dr_make)) }
        else ReportPages(report, files)
    }
    if (asking) PinDialog({ asking = false }) {
        container.scope.launch {
            val report = DoctorReport(context, CycleReport.of(data, choice, container.clock.instant(), container.schedule.zone), language)
            withContext(Dispatchers.Main) { made = report }
        }
    }
}

@Composable
private fun ReportPages(report: DoctorReport, files: CycleFiles) {
    val context = LocalContext.current
    val container = context.container
    var number by remember(report) { mutableIntStateOf(0) }
    val label = stringResource(R.string.dr_page, number + 1, report.pageCount)
    val picture by produceState<Bitmap?>(null, report, number) { value = withContext(Dispatchers.Default) { report.preview(number, 1080) } }
    picture?.let {
        Image(it.asImageBitmap(), label, Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant), contentScale = ContentScale.FillWidth)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { number-- }, enabled = number > 0) { Text(stringResource(R.string.previous_day)) }
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
        OutlinedButton(onClick = { number++ }, enabled = number < report.pageCount - 1) { Text(stringResource(R.string.next_day)) }
    }
    Text(stringResource(R.string.dr_unlocked), color = MaterialTheme.colorScheme.secondary)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = {
            container.scope.launch { report.toPdf().let { withContext(Dispatchers.Main) { files.savePdf(it) } } }
        }) { Text(stringResource(R.string.dr_save)) }
        OutlinedButton(onClick = { container.scope.launch { DoctorReport.share(context, report.toPdf()) } }) { Text(stringResource(R.string.share)) }
    }
}

/** The parts of "History" that stand below the numbers. */
internal fun LazyListScope.moreHistory(data: CycleData, now: Instant, files: CycleFiles, change: Change) {
    item { TrendsCard(data) }
    item { DoctorReportCard(data, files) }
    item { LifeStageCard(data, now, change) }
}

internal fun dayTouched(from: LocalDate, to: LocalDate) = java.time.temporal.ChronoUnit.DAYS.between(from, to).toInt() + 1
