// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Birthdays
import app.hamrah.prayer.data.Care
import app.hamrah.prayer.data.CountUnit
import app.hamrah.prayer.data.Countdown
import app.hamrah.prayer.data.Gift
import app.hamrah.prayer.data.GiftFile
import app.hamrah.prayer.data.HealthDay
import app.hamrah.prayer.data.ModuleRepository
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.SafarRules
import app.hamrah.prayer.data.SafarRuling
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.Symptom
import app.hamrah.prayer.data.Trip
import app.hamrah.prayer.data.TripStage
import app.hamrah.prayer.data.canChange
import app.hamrah.prayer.data.careSet
import app.hamrah.prayer.data.isInOrder
import app.hamrah.prayer.data.isOpened
import app.hamrah.prayer.data.toggle
import app.hamrah.prayer.sync.ShareCategory
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
internal fun ScreenList(modifier: Modifier = Modifier, content: LazyListScope.() -> Unit) = LazyColumn(
    modifier.fillMaxSize(),
    contentPadding = pagePadding(),
    verticalArrangement = Arrangement.spacedBy(12.dp),
    content = content,
)

/** Any day of any month and year. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateDialog(date: LocalDate, onPick: (LocalDate) -> Unit, onClose: () -> Unit) {
    val picker = rememberDatePickerState(date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton(onClick = {
                picker.selectedDateMillis?.let {
                    onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())
                }
                onClose()
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    ) { DatePicker(picker) }
}

/** A button showing a date that opens a calendar. */
@Composable
internal fun DateButton(@StringRes label: Int, date: LocalDate?, onPick: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val context = LocalContext.current
    OutlinedButton(onClick = { open = true }) {
        Text(if (date == null) stringResource(label) else "${stringResource(label)}: ${context.formatDate(date)}")
    }
    if (open) DateDialog(date ?: LocalDate.now(), onPick) { open = false }
}

/** A button showing a day and a time; opens the calendar, then a clock. */
@Composable
internal fun MomentButton(@StringRes label: Int, at: Instant?, onPick: (Instant) -> Unit) {
    val context = LocalContext.current
    val zone = context.container.schedule.zone
    var date by remember { mutableStateOf<LocalDate?>(null) }
    var choosing by remember { mutableStateOf(false) }
    val shown = (at ?: context.container.clock.instant()).atZone(zone)
    OutlinedButton(onClick = { choosing = true }) {
        Text(
            if (at == null) {
                stringResource(label)
            } else {
                "${stringResource(label)}: ${context.formatDate(shown.toLocalDate())}، ${context.formatTime(at)}"
                    .let { if (isRtl()) it else it.replace('،', ',') }
            },
            textAlign = TextAlign.Center,
        )
    }
    if (choosing) DateDialog(shown.toLocalDate(), { date = it }) { choosing = false }
    date?.let { day ->
        TimeDialog(
            title = label, time = null, suggested = shown.toLocalTime(), dial = true,
            onSave = { onPick(day.atTime(it).atZone(zone).toInstant()) }, onRemove = {},
        ) { date = null }
    }
}

/** A button showing a time of the day, kept as minutes after midnight. */
@Composable
internal fun MinuteButton(@StringRes label: Int, minute: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val time = LocalTime.of(minute / 60, minute % 60)
    val pattern = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
    OutlinedButton(onClick = { open = true }) { Text("${stringResource(label)}: ${ltr(time.format(pattern))}") }
    if (open) {
        TimeDialog(
            title = label, time = null, suggested = time, dial = true,
            onSave = { onPick(it.hour * 60 + it.minute) }, onRemove = {},
        ) { open = false }
    }
}

internal val MOODS = listOf("😣", "😕", "😐", "🙂", "😊")

@Composable
internal fun MoodRow(mood: Int, onPick: (Int) -> Unit) {
    Text(stringResource(R.string.mood), style = MaterialTheme.typography.titleSmall)
    Segments((1..MOODS.size).toList(), mood, { MOODS[it - 1] }, onPick)
}

internal fun symptomLabel(symptom: Symptom) = when (symptom) {
    Symptom.CRAMPS -> R.string.symptom_cramps
    Symptom.HEADACHE -> R.string.symptom_headache
    Symptom.BACK_PAIN -> R.string.symptom_back
    Symptom.TIRED -> R.string.symptom_tired
    Symptom.BLOATING -> R.string.symptom_bloating
    Symptom.ACNE -> R.string.symptom_acne
    Symptom.NAUSEA -> R.string.symptom_nausea
    Symptom.CRAVINGS -> R.string.symptom_cravings
    Symptom.LOW_SPIRITS -> R.string.symptom_low
}

@Composable
internal fun NumberField(
    @StringRes label: Int,
    value: String,
    modifier: Modifier = Modifier,
    digits: Int = 4,
    onChange: (String) -> Unit,
) = OutlinedTextField(
    value,
    { text -> onChange(text.filter(Char::isDigit).take(digits)) },
    modifier.fillMaxWidth(),
    label = { Text(stringResource(label)) },
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    singleLine = true,
)

internal fun Context.openGiftFile(file: GiftFile) {
    val stored = container.modules.fileOf(file.id)
    if (!stored.exists()) return
    val uri = FileProvider.getUriForFile(this, "$packageName.files", stored, file.name)
    tryStart(
        Intent(Intent.ACTION_VIEW).setDataAndType(uri, file.mimeType)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
    )
}

internal fun Context.tryStart(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        android.widget.Toast.makeText(this, R.string.no_app_for_file, android.widget.Toast.LENGTH_LONG).show()
    }
}

// ---------------------------------------------------------------------------------------------
// Health

private const val WATER_GOAL = 8
private const val WALK_GOAL_MINUTES = 30
private const val SLEEP_GOAL_MINUTES = 7 * 60

@Composable
fun HealthScreen(owner: Person, today: LocalDate, settings: Settings, target: String?, onOpen: (Page, String?) -> Unit) {
    val context = LocalContext.current
    val container = context.container
    val repository = container.modules
    val days by remember(owner) { repository.health(owner.id) }.collectAsStateWithLifecycle(emptyList())
    val complaints by remember(owner) { repository.symptoms(owner.id) }.collectAsStateWithLifecycle(emptyList())
    // The search and the assistant can open a certain day.
    var date by remember(target, today) {
        mutableStateOf(target?.let { text -> runCatching { LocalDate.parse(text) }.getOrNull() }?.takeIf { it <= today } ?: today)
    }
    val day = days.firstOrNull { it.date == date }
    fun change(edit: (HealthDay) -> HealthDay) {
        val on = date
        container.scope.launch { repository.updateHealth(owner.id, on, edit) }
    }

    ScreenList {
        item { HealthDayChooser(date, today) { date = it } }
        if (date == today) item { HealthTogether(owner, day, settings, today, container.clock.instant()) }
        item { ComplaintsCard(owner, settings, date, complaints) }
        item {
            val glasses = day?.waterGlasses ?: 0
            Habit(R.drawable.art_drop, R.string.water, ltr("${if (day == null) "–" else "$glasses"} / $WATER_GOAL"), glasses / WATER_GOAL.toFloat(), R.string.water_tip) { step ->
                change { it.copy(waterGlasses = (it.waterGlasses + step).coerceIn(0, 30)) }
            }
        }
        item {
            val minutes = day?.sleepMinutes ?: 0
            Habit(
                R.drawable.art_sleep, R.string.sleep, stringResource(R.string.hours_value, if (minutes == 0) "–" else hours(minutes)), minutes / SLEEP_GOAL_MINUTES.toFloat(), R.string.sleep_tip,
            ) { step ->
                change { it.copy(sleepMinutes = (it.sleepMinutes + step * 30).coerceIn(0, 24 * 60)) }
            }
        }
        item {
            val minutes = day?.walkMinutes ?: 0
            Habit(
                R.drawable.art_steps, R.string.walk, stringResource(R.string.minutes_value, ltr("${if (day == null) "–" else "$minutes"} / $WALK_GOAL_MINUTES")),
                minutes / WALK_GOAL_MINUTES.toFloat(), R.string.walk_tip,
            ) { step ->
                change { it.copy(walkMinutes = (it.walkMinutes + step * 5).coerceIn(0, 600)) }
            }
        }
        item {
            InfoCard(R.string.care_title, R.drawable.art_care) {
                val done = day?.careSet.orEmpty()
                Care.entries.forEach { item ->
                    Row(
                        Modifier.fillMaxWidth().toggleable(item in done, role = Role.Checkbox) { change { it.toggle(item) } }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        StatusDisc(item in done, 28.dp)
                        Text(stringResource(careLabel(item)), Modifier.weight(1f))
                    }
                }
                Text(stringResource(R.string.care_tip), style = MaterialTheme.typography.bodySmall)
            }
        }
        item { HamrahCard { MoodRow(day?.mood ?: 0) { mood -> change { it.copy(mood = mood) } } } }
        item {
            StepsCard(day, isToday = date == today, ::change)
        }
        item { MetricsCard(settings, day, ::change) }
        item { WeightCard(owner, today, settings.profile.heightCm) }
        item { HealthCourseCard(settings, today, days, complaints) }
        item {
            InfoCard(R.string.nails, R.drawable.art_care) {
                val last = days.firstOrNull { it.nailsCut }?.date
                Text(
                    if (last == null) stringResource(R.string.nails_never)
                    else stringResource(R.string.nails_last, context.formatDate(last)),
                )
                if (last != null && ChronoUnit.DAYS.between(last, today) >= settings.notices.nailsEvery) {
                    Text(stringResource(R.string.nails_due), color = MaterialTheme.colorScheme.secondary)
                }
                FilledTonalButton(onClick = { change { it.copy(nailsCut = !it.nailsCut) } }) {
                    Text(stringResource(if (day?.nailsCut == true) R.string.undo else R.string.nails_done))
                }
            }
        }
        item { ShareLink(R.string.share_cat_health) { onOpen(Page.SHARING, ShareCategory.HEALTH.name) } }
    }
}

/** Counted by the phone if she or he turned that on, otherwise typed in. */
@Composable
private fun StepsCard(day: HealthDay?, isToday: Boolean, onChange: ((HealthDay) -> HealthDay) -> Unit) = InfoCard(R.string.steps, R.drawable.art_steps) {
    val context = LocalContext.current
    val counter = context.container.steps
    var on by remember { mutableStateOf(counter.isOn) }
    var refused by remember { mutableStateOf(false) }
    fun turn(wanted: Boolean) {
        counter.isOn = wanted
        on = wanted
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        refused = !granted
        if (granted) turn(true)
    }
    val steps = day?.steps?.takeIf { it > 0 }
    // The sensor only knows today; the steps of an earlier day can be corrected by hand.
    if (on && isToday) {
        // Only while this page is visible; the sensor is not kept busy in the background.
        LaunchedEffect(Unit) { counter.update() }
        Text(steps?.toString() ?: stringResource(R.string.not_measured), style = MaterialTheme.typography.headlineMedium)
    } else {
        var text by remember(day?.id) { mutableStateOf(steps?.toString().orEmpty()) }
        NumberField(R.string.steps, text, digits = 5) { typed ->
            text = typed
            onChange { it.copy(steps = typed.toIntOrNull() ?: 0) }
        }
    }
    SwitchRow(R.string.steps_sensor, on, R.string.steps_sensor_note, enabled = counter.isAvailable) { wanted ->
        if (wanted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !counter.isAllowed) {
            permission.launch(Manifest.permission.ACTIVITY_RECOGNITION)
        } else {
            turn(wanted)
        }
    }
    if (!counter.isAvailable) Text(stringResource(R.string.steps_no_sensor), style = MaterialTheme.typography.bodySmall)
    if (refused) Text(stringResource(R.string.permission_refused), color = MaterialTheme.colorScheme.secondary)
}
internal fun careLabel(care: Care) = when (care) {
    Care.BRUSH_MORNING -> R.string.care_brush_morning
    Care.BRUSH_NIGHT -> R.string.care_brush_night
    Care.TONGUE -> R.string.care_tongue
    Care.MISWAK -> R.string.care_miswak
    Care.BATH -> R.string.care_bath
    Care.PERFUME -> R.string.care_perfume
    Care.CLEAN_CLOTHES -> R.string.care_clothes
}

internal fun hours(minutes: Int) = ltr("%d:%02d".format(minutes / 60, minutes % 60))

@Composable
private fun Habit(
    @DrawableRes art: Int,
    @StringRes title: Int,
    value: String,
    progress: Float,
    @StringRes tip: Int,
    onStep: (Int) -> Unit,
) = HamrahCard {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        ProgressRing(progress, 104.dp) { Art(art, 74.dp) }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Counter(value, onStep)
            Text(
                stringResource(tip), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun Counter(value: String, onStep: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StepButton("−", R.string.less) { onStep(-1) }
        Text(value, style = MaterialTheme.typography.titleLarge)
        StepButton("+", R.string.more) { onStep(1) }
    }
}

@Composable
private fun StepButton(sign: String, @StringRes label: Int, onClick: () -> Unit) {
    val description = stringResource(label)
    Box(
        Modifier.pressable(CircleShape, onClick = onClick).glass(CircleShape).size(44.dp)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Text(sign, style = MaterialTheme.typography.titleLarge) }
}
