// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.Jamaat
import app.hamrah.prayer.core.time.Mosque
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.data.Settings
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.launch

private val REMIND_CHOICES = listOf(null, 10, 15, 30)
private const val MAX_MAGHRIB_DELAY = 20

/** The board of the user's own mosque, copied by hand. */
@Composable
fun MosquePage(settings: Settings, today: LocalDate) {
    val context = LocalContext.current
    val container = context.container
    val schedule = container.schedule
    val mosque = settings.mosque
    fun change(edit: (Mosque) -> Mosque) { container.scope.launch { container.settings.updateMosque(edit) } }

    var editing by remember { mutableStateOf<Jamaat?>(null) }
    var name by remember { mutableStateOf(mosque.name) }
    val friday = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY))
    // Any other day, so that Zuhr is Zuhr even when the page is opened on a Friday.
    val weekday = if (today == friday) today.plusDays(1) else today

    PageColumn {
        PageCard(R.drawable.art_mosque) {
            OutlinedTextField(
                name, { text -> name = text; change { it.copy(name = text.trim()) } }, Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.mosque_name)) }, singleLine = true,
            )
        }
        HamrahCard(padding = 6.dp) {
            listOf(Prayer.FAJR, Prayer.ZUHR, null, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA).forEach { entry ->
                val date = if (entry == null) friday else weekday
                val prayer = entry ?: Prayer.ZUHR
                val day = remember(date, settings.place) { schedule.times(date, settings.place) }
                val window = schedule.window(prayer, day)
                val jamaat = mosque.jamaat(prayer, day, schedule)
                val fits = jamaat == null || jamaat in window
                val delay = mosque.maghribDelayMinutes
                val open: (() -> Unit)? = when {
                    prayer != Prayer.MAGHRIB -> { { editing = lineOf(entry) } }
                    delay == null -> { { change { it.copy(maghribDelayMinutes = 5) } } }
                    else -> null
                }
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                        .then(if (open != null) Modifier.clickable(onClick = open) else Modifier)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(context.prayerLabel(prayer, date), style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (fits) {
                                stringResource(R.string.time_range, context.formatTime(window.start), context.formatTime(window.end))
                            } else {
                                stringResource(R.string.jamaat_outside)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (fits) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                        )
                    }
                    if (prayer == Prayer.MAGHRIB && delay != null) {
                        MaghribDelay(delay) { minutes -> change { it.copy(maghribDelayMinutes = minutes) } }
                    } else {
                        Text(
                            if (jamaat == null) stringResource(R.string.jamaat_set) else context.formatTime(jamaat),
                            style = if (jamaat == null) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleLarge,
                            color = if (jamaat == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                        )
                    }
                }
            }
        }
        SectionTitle(stringResource(R.string.jamaat_reminder))
        Segments(
            REMIND_CHOICES, mosque.remindMinutes,
            { if (it == null) stringResource(R.string.off) else stringResource(R.string.minutes_value, "$it") },
        ) { minutes -> change { it.copy(remindMinutes = minutes) } }
        Text(stringResource(R.string.mosque_note), style = MaterialTheme.typography.bodySmall)
    }

    editing?.let { line ->
        TimeDialog(
            title = labelOf(line), time = mosque.times[line], suggested = suggestionOf(line),
            onSave = { time -> change { it.copy(times = it.times + (line to time)) } },
            onRemove = { change { it.copy(times = it.times - line) } },
        ) { editing = null }
    }
}

@Composable
private fun MaghribDelay(minutes: Int, onChange: (Int?) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        // One step below zero clears the line again.
        Counter("$minutes") { step -> onChange((minutes + step).takeIf { it >= 0 }?.coerceAtMost(MAX_MAGHRIB_DELAY)) }
        Text(
            stringResource(R.string.minutes_after_sunset), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimeDialog(
    @StringRes title: Int,
    time: LocalTime?,
    suggested: LocalTime,
    onSave: (LocalTime) -> Unit,
    onRemove: () -> Unit,
    /** A clock face instead of two fields. */
    dial: Boolean = false,
    onClose: () -> Unit,
) {
    val initial = time ?: suggested
    val picker = rememberTimePickerState(initial.hour, initial.minute)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(title)) },
        text = {
            Column {
                if (dial) TimePicker(picker) else TimeInput(picker)
                if (time != null) TextButton(onClick = { onRemove(); onClose() }) { Text(stringResource(R.string.remove)) }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(LocalTime.of(picker.hour, picker.minute)); onClose() }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Null stands for Jummah in the list above, and is the answer for Maghrib, which has no clock time. */
private fun lineOf(entry: Prayer?): Jamaat? = when (entry) {
    null -> Jamaat.JUMMAH
    Prayer.FAJR -> Jamaat.FAJR
    Prayer.ZUHR -> Jamaat.ZUHR
    Prayer.ASR -> Jamaat.ASR
    Prayer.ISHA -> Jamaat.ISHA
    else -> null
}

private fun labelOf(line: Jamaat) = when (line) {
    Jamaat.FAJR -> R.string.prayer_fajr
    Jamaat.ZUHR -> R.string.prayer_zuhr
    Jamaat.JUMMAH -> R.string.prayer_jummah
    Jamaat.ASR -> R.string.prayer_asr
    Jamaat.ISHA -> R.string.prayer_isha
}

/** Only where the time picker starts; nothing is entered until it is saved. */
private fun suggestionOf(line: Jamaat) = when (line) {
    Jamaat.FAJR -> LocalTime.of(6, 0)
    Jamaat.ZUHR, Jamaat.JUMMAH -> LocalTime.of(13, 30)
    Jamaat.ASR -> LocalTime.of(16, 0)
    Jamaat.ISHA -> LocalTime.of(20, 0)
}
