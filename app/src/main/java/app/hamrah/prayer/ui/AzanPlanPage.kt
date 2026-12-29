// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.provider.Settings as AndroidSettings
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.core.time.PrayerSchedule
import app.hamrah.prayer.core.time.PrayerSlot
import app.hamrah.prayer.data.AwayName
import app.hamrah.prayer.data.AwayTime
import app.hamrah.prayer.data.AzanPlan
import app.hamrah.prayer.data.Instead
import app.hamrah.prayer.data.ModuleRepository
import app.hamrah.prayer.data.ReminderMode
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.awayAt
import app.hamrah.prayer.data.quiets
import app.hamrah.prayer.data.with
import app.hamrah.prayer.reminder.FullScreen
import app.hamrah.prayer.reminder.nextReminder
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.launch

/** The next Azan that will really be heard. Pauses are left out: this page says nothing about them. */
internal fun nextHeard(now: Instant, settings: Settings, schedule: PrayerSchedule): PrayerSlot? {
    var cursor = now
    repeat(Prayer.farz.size * 60) {
        val slot = nextReminder(cursor, settings, schedule) ?: return null
        cursor = slot.window.start
        if (settings.reminders[slot.prayer] == ReminderMode.AZAN && settings.azanPlan.quiets(cursor, slot.date, slot.prayer, schedule.zone) == null) return slot
    }
    return null
}

@Composable
private fun nextLine(settings: Settings, now: Instant): String {
    val context = LocalContext.current
    val slot = remember(settings, now.epochSecond / 60) { nextHeard(now, settings, context.container.schedule) } ?: return stringResource(R.string.plan_none)
    return stringResource(R.string.plan_next, context.prayerLabel(slot.prayer, slot.date), context.formatDate(slot.date), context.formatTime(slot.window.start))
}

/** The way from the reminders to the plan. */
@Composable
internal fun AzanPlanLink(settings: Settings) {
    val open = LocalOpen.current
    HamrahCard(onClick = { open(Page.AZAN, null) }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Art(R.drawable.art_mosque, 48.dp)
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.plan_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Text(nextLine(settings, LocalContext.current.container.clock.instant()), style = MaterialTheme.typography.bodySmall)
            }
            Icon(Glyphs.Forward, null, Modifier.size(20.dp))
        }
    }
}

@Composable
fun AzanPlanPage(settings: Settings, now: Instant) {
    val container = LocalContext.current.container
    val plan = settings.azanPlan
    fun change(edit: (AzanPlan) -> AzanPlan) { container.scope.launch { container.settings.updateAzanPlan(edit) } }
    PageColumn {
        NowCard(settings, plan, now, ::change)
        CallCard(settings)
        WeekCard(settings, plan, now, ::change)
        AwayCard(plan, ::change)
        LoudCard(plan, ::change)
        AzanCard(settings)
    }
}

@Composable
private fun NowCard(settings: Settings, plan: AzanPlan, now: Instant, change: ((AzanPlan) -> AzanPlan) -> Unit) = InfoCard(R.string.plan_title, R.drawable.art_mosque) {
    val context = LocalContext.current
    val container = context.container
    val zone = container.schedule.zone
    val today = now.atZone(zone).toLocalDate()
    Text(nextLine(settings, now), style = MaterialTheme.typography.titleMedium)
    if (settings.reminders.values.any { it != ReminderMode.AZAN }) {
        Text(stringResource(R.string.plan_some_off), style = MaterialTheme.typography.bodySmall)
        OutlinedButton({ container.scope.launch { Prayer.farz.forEach { container.settings.setReminder(it, ReminderMode.AZAN) } } }) { Text(stringResource(R.string.plan_all_on)) }
    }
    plan.awayAt(now, zone)?.let { (time, span) ->
        Text(stringResource(R.string.plan_away_now, stringResource(awayLabel(time.name)), context.formatTime(span.end)), color = MaterialTheme.colorScheme.secondary)
        GoldButton(stringResource(R.string.plan_back), { change { it.copy(backAt = container.clock.instant().toEpochMilli()) } })
    }
    SwitchRow(R.string.plan_quiet_day, plan.quietDay == today, R.string.plan_quiet_day_note) { on -> change { it.copy(quietDay = today.takeIf { on }) } }
    val holiday = plan.holidayUntil?.takeIf { it >= today }
    if (plan.away.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DateButton(if (holiday == null) R.string.plan_holiday else R.string.plan_holiday_until, holiday) { date -> change { it.copy(holidayUntil = date) } }
        if (holiday != null) TextButton({ change { it.copy(holidayUntil = null) } }) { Text(stringResource(R.string.plan_holiday_end)) }
    }
}

/** Seven days and five prayers. A tap on a day or on a prayer changes the whole row or column. */
@Composable
private fun WeekCard(settings: Settings, plan: AzanPlan, now: Instant, change: ((AzanPlan) -> AzanPlan) -> Unit) = InfoCard(R.string.plan_week, R.drawable.art_calendar) {
    val context = LocalContext.current
    val schedule = context.container.schedule
    val today = now.atZone(schedule.zone).toLocalDate()
    val locale = LocalConfiguration.current.dateLocale()
    // What the times of being away cover, in the week that begins today.
    val covered = remember(plan, today, settings.place, settings.minutes) {
        DayOfWeek.entries.flatMap { day ->
            val date = today.with(TemporalAdjusters.nextOrSame(day))
            val times = schedule.times(date, settings.place)
            Prayer.farz.filter { plan.copy(backAt = 0).awayAt(schedule.window(it, times).start, schedule.zone) != null }.map { day to it }
        }.toSet()
    }
    Text(stringResource(R.string.plan_week_note), style = MaterialTheme.typography.bodySmall)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1.3f))
            Prayer.farz.forEach { prayer ->
                val all = (1..7).all { prayer !in plan.off[it].orEmpty() }
                Heading(context.prayerLabel(prayer, SOME_MONDAY), Modifier.weight(1f)) { change { old -> (1..7).fold(old) { next, day -> next.with(day, prayer, !all) } } }
            }
        }
        DayOfWeek.entries.forEach { day ->
            val off = plan.off[day.value].orEmpty()
            val name = day.getDisplayName(TextStyle.FULL, locale)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Heading(day.getDisplayName(TextStyle.SHORT, locale), Modifier.weight(1.3f), day == today.dayOfWeek) {
                    change { old -> Prayer.farz.fold(old) { next, prayer -> next.with(day.value, prayer, off.isNotEmpty()) } }
                }
                Prayer.farz.forEach { prayer ->
                    Mark(
                        heard = prayer !in off, away = day to prayer in covered, name = "$name, ${context.prayerLabel(prayer, SOME_MONDAY)}", Modifier.weight(1f),
                    ) { heard -> change { it.with(day.value, prayer, heard) } }
                }
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(Triple(true, false, R.string.plan_mark_on), Triple(true, true, R.string.plan_mark_away), Triple(false, false, R.string.plan_mark_off)).forEach { (heard, away, text) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Dot(heard, away, 20)
                Text(stringResource(text), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    if (plan.off.isNotEmpty()) {
        Text(stringResource(R.string.plan_instead), style = MaterialTheme.typography.titleSmall)
        InsteadChoice(plan.instead) { choice -> change { it.copy(instead = choice) } }
        TextButton({ change { it.copy(off = emptyMap()) } }) { Text(stringResource(R.string.plan_all_days)) }
    }
}

/** A day on which Zuhr is called Zuhr. */
private val SOME_MONDAY: LocalDate = LocalDate.of(2027, 1, 4)

@Composable
private fun Heading(text: String, modifier: Modifier, strong: Boolean = false, onClick: () -> Unit) = Box(
    modifier.heightIn(min = 44.dp).clip(MaterialTheme.shapes.small).clickable(onClick = onClick).padding(horizontal = 2.dp), contentAlignment = Alignment.Center,
) {
    Text(
        text, maxLines = 1, softWrap = false, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge,
        color = if (strong) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface,
        autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.labelMedium.fontSize, stepSize = 0.5.sp),
    )
}

@Composable
private fun Mark(heard: Boolean, away: Boolean, name: String, modifier: Modifier, onChange: (Boolean) -> Unit) {
    val state = stringResource(if (!heard) R.string.plan_mark_off else if (away) R.string.plan_mark_away else R.string.plan_mark_on)
    Box(
        modifier.heightIn(min = 44.dp).clip(MaterialTheme.shapes.small).toggleable(heard, role = Role.Checkbox, onValueChange = onChange).semantics {
            contentDescription = name
            stateDescription = state
        },
        contentAlignment = Alignment.Center,
    ) { Dot(heard, away, 32) }
}

@Composable
private fun Dot(heard: Boolean, away: Boolean, size: Int) {
    val shape = MaterialTheme.shapes.small
    val colors = MaterialTheme.colorScheme
    val full = heard && !away
    Box(
        Modifier.size(size.dp).clip(shape).background(if (full) colors.primary else Color.Transparent)
            .border(1.5.dp, if (full) colors.primary else if (heard) colors.secondary else colors.outline, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (full) Icon(Glyphs.Check, null, Modifier.size((size * 0.62f).dp), tint = colors.onPrimary)
        else if (heard) Box(Modifier.size((size * 0.36f).dp).background(colors.secondary, shape))
    }
}

@StringRes
private fun awayLabel(name: AwayName) = when (name) {
    AwayName.UNIVERSITY -> R.string.away_university
    AwayName.WORK -> R.string.away_work
    AwayName.CLASS -> R.string.away_class
    AwayName.SLEEP -> R.string.away_sleep
    AwayName.OTHER -> R.string.away_other
}

private fun beginning(name: AwayName) = AwayTime(ModuleRepository.newId(), name).let {
    when (name) {
        AwayName.UNIVERSITY -> it
        AwayName.WORK -> it.copy(from = 9 * 60, until = 17 * 60)
        AwayName.CLASS -> it.copy(from = 10 * 60, until = 12 * 60)
        AwayName.SLEEP -> it.copy(days = (1..7).toSet(), from = 14 * 60, until = 16 * 60)
        AwayName.OTHER -> it.copy(from = 12 * 60, until = 14 * 60)
    }
}

@Composable
private fun AwayCard(plan: AzanPlan, change: ((AzanPlan) -> AzanPlan) -> Unit) = InfoCard(R.string.away_title, R.drawable.art_travel) {
    var open by rememberSaveable { mutableStateOf("") }
    Text(stringResource(R.string.away_note), style = MaterialTheme.typography.bodySmall)
    plan.away.forEach { time ->
        fun edit(to: AwayTime?) = change { old -> old.copy(away = old.away.mapNotNull { if (it.id == time.id) to else it }) }
        AwayRow(time, open == time.id, { open = if (open == time.id) "" else time.id }, ::edit) {
            // For a day with other hours.
            val copy = time.copy(id = ModuleRepository.newId(), days = emptySet())
            open = copy.id
            change { it.copy(away = it.away + copy) }
        }
    }
    Text(stringResource(R.string.away_add), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AwayName.entries.forEach { name ->
            OutlinedButton({
                val new = beginning(name)
                open = new.id
                change { it.copy(away = it.away + new) }
            }) { Text(stringResource(awayLabel(name))) }
        }
    }
}

@Composable
private fun AwayRow(time: AwayTime, open: Boolean, onOpen: () -> Unit, onEdit: (AwayTime?) -> Unit, onCopy: () -> Unit) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.dateLocale()
    // Only for showing: any day gives the same time of the clock.
    fun clock(minute: Int) = context.formatTime(LocalDate.now(context.container.schedule.zone).atTime(LocalTime.of(minute / 60, minute % 60)).atZone(context.container.schedule.zone).toInstant())
    Column(
        Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClick = onOpen)) {
                Text(stringResource(awayLabel(time.name)), style = MaterialTheme.typography.titleMedium)
                Text(route(clock(time.from), clock(time.until)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
                val days = time.days.sorted().joinToString(if (isRtl()) "، " else ", ") { DayOfWeek.of(it).getDisplayName(TextStyle.SHORT, locale) }
                Text(days.ifEmpty { stringResource(R.string.away_no_day) }, style = MaterialTheme.typography.bodySmall)
            }
            Switch(time.on, { onEdit(time.copy(on = it)) })
        }
        if (!open) return@Column
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DayOfWeek.entries.forEach { day ->
                val chosen = day.value in time.days
                FilterChip(chosen, { onEdit(time.copy(days = if (chosen) time.days - day.value else time.days + day.value)) }, { Text(day.getDisplayName(TextStyle.SHORT, locale)) })
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MinuteButton(R.string.away_from, time.from) { onEdit(time.copy(from = it)) }
            MinuteButton(R.string.away_until, time.until) { onEdit(time.copy(until = it)) }
        }
        Text(stringResource(R.string.away_later), style = MaterialTheme.typography.titleSmall)
        Segments(listOf(0, 15, 30, 60, 90), time.later, { ltr("+$it") }) { onEdit(time.copy(later = it)) }
        Text(stringResource(R.string.plan_instead), style = MaterialTheme.typography.titleSmall)
        InsteadChoice(time.instead) { onEdit(time.copy(instead = it)) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onOpen) { Text(stringResource(R.string.done)) }
            TextButton(onCopy) { Text(stringResource(R.string.away_copy)) }
            TextButton({ onEdit(null) }) { Text(stringResource(R.string.away_delete)) }
        }
    }
}

@Composable
private fun InsteadChoice(chosen: Instead, onPick: (Instead) -> Unit) = Choices(Instead.entries, chosen, {
    when (it) {
        Instead.SILENT -> R.string.instead_silent
        Instead.VIBRATE -> R.string.instead_vibrate
        Instead.SHORT -> R.string.instead_short
        Instead.NOTHING -> R.string.instead_nothing
    }
}, onPick)

/** The Azan over the whole screen, and what the phone may have against it. */
@Composable
private fun CallCard(settings: Settings) = InfoCard(R.string.fs_title, R.drawable.art_bell) {
    val context = LocalContext.current
    val container = context.container
    SwitchRow(R.string.fs_switch, settings.alerts.fullScreen, R.string.fs_note) { on -> container.scope.launch { container.settings.updateAlerts { it.copy(fullScreen = on) } } }
    if (!settings.alerts.fullScreen) return@InfoCard
    var looks by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        looks++
        onPauseOrDispose {}
    }
    remember(looks) { FullScreen.hindrance(context) }?.let { (text, fix) ->
        Text(stringResource(text), color = MaterialTheme.colorScheme.error)
        GoldButton(stringResource(R.string.open_settings), { context.tryStart(fix) })
    }
    OutlinedButton({
        val slot = container.schedule.next(container.clock.instant(), settings.place)
        FullScreen.tryIt(context, slot.date, slot.prayer)
    }) { Text(stringResource(R.string.fs_try)) }
    Text(stringResource(R.string.fs_try_note), style = MaterialTheme.typography.bodySmall)
}

/** Whether it is heard although the phone is to be silent, and how loud. */
@Composable
private fun LoudCard(plan: AzanPlan, change: ((AzanPlan) -> AzanPlan) -> Unit) = InfoCard(R.string.loud_title, R.drawable.art_bell) {
    val context = LocalContext.current
    SwitchRow(R.string.loud_through, plan.throughSilent, R.string.loud_through_note) { on -> change { it.copy(throughSilent = on) } }
    Text(stringResource(R.string.loud_least), style = MaterialTheme.typography.titleSmall)
    Segments(listOf(0, 30, 50, 75, 100), plan.minVolume, { if (it == 0) stringResource(R.string.reminder_off) else ltr("$it%") }) { percent -> change { it.copy(minVolume = percent) } }
    Text(stringResource(R.string.loud_least_note), style = MaterialTheme.typography.bodySmall)
    var looks by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        looks++
        onPauseOrDispose {}
    }
    val block = remember(looks, plan) { whatBlocks(context, plan) }
    if (block != null) {
        Text(stringResource(block.first), color = MaterialTheme.colorScheme.error)
        OutlinedButton({ context.tryStart(Intent(block.second)) }) { Text(stringResource(R.string.open_settings)) }
    }
}

/** What only the owner can change: no app may break total silence. */
private fun whatBlocks(context: Context, plan: AzanPlan): Pair<Int, String>? {
    val audio = context.getSystemService(AudioManager::class.java)
    return when {
        context.getSystemService(NotificationManager::class.java).currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_NONE ->
            R.string.loud_total to "android.settings.ZEN_MODE_SETTINGS"
        plan.minVolume == 0 && audio.getStreamVolume(AudioManager.STREAM_ALARM) == 0 -> R.string.loud_zero to AndroidSettings.ACTION_SOUND_SETTINGS
        else -> null
    }
}
