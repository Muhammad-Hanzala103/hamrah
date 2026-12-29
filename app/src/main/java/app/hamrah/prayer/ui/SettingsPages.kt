// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.GeoPoint
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.data.Alerts
import app.hamrah.prayer.data.AzanVoice
import app.hamrah.prayer.data.BeforeSound
import app.hamrah.prayer.data.Cities
import app.hamrah.prayer.data.PlaceSearch
import app.hamrah.prayer.data.Extra
import app.hamrah.prayer.data.Notices
import app.hamrah.prayer.data.ReminderMode
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.ThemeMode
import app.hamrah.prayer.reminder.AzanService
import app.hamrah.prayer.reminder.PrayerNotifications
import app.hamrah.prayer.reminder.Torch
import app.hamrah.prayer.reminder.audio
import app.hamrah.prayer.reminder.bundled
import app.hamrah.prayer.reminder.isTrue
import java.math.RoundingMode
import java.time.LocalDate
import kotlinx.coroutines.launch

/** A page made of a single scrolling column. */
@Composable
fun PageColumn(content: @Composable () -> Unit) = LazyColumn(
    Modifier.fillMaxSize(),
    contentPadding = pagePadding(18.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
) { item { androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { content() } } }

@Composable
fun RemindersPage(settings: Settings, today: LocalDate) {
    val context = LocalContext.current
    val store = context.container.settings
    val scope = rememberCoroutineScope()
    PageColumn {
        NotificationPermissionCard()
        BlockedCard()
        AzanPlanLink(settings)
        HamrahCard(padding = 6.dp) {
            settings.reminders.forEach { (prayer, selected) ->
                var open by remember { mutableStateOf(false) }
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { open = true }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(context.prayerLabel(prayer, today), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Box {
                        Text(stringResource(reminderLabel(selected)), color = MaterialTheme.colorScheme.primary)
                        DropdownMenu(open, { open = false }) {
                            ReminderMode.entries.forEach { mode ->
                                DropdownMenuItem({ Text(stringResource(reminderLabel(mode))) }, {
                                    open = false
                                    scope.launch { store.setReminder(prayer, mode) }
                                })
                            }
                        }
                    }
                }
            }
        }
        BeforeAzanCard(settings)
        AzanCard(settings)
        AlertsCard(settings)
        PreviewCard(settings)
        NoticesCard(settings)
        ExtrasCard(settings)
        WellnessCard(settings)
        BatteryCard()
    }
}

/** The clock that runs down to the next Azan. */
@Composable
private fun BeforeAzanCard(settings: Settings) {
    val context = LocalContext.current
    val container = context.container
    val notices = settings.notices
    fun change(edit: (Notices) -> Notices) { container.scope.launch { container.settings.updateNotices(edit) } }
    InfoCard(R.string.before_azan, R.drawable.art_hourglass) {
        Text(stringResource(R.string.before_azan_note), style = MaterialTheme.typography.bodySmall)
        Segments(listOf(0, 5, 10, 15, 30), notices.beforeAzan, {
            if (it == 0) stringResource(R.string.reminder_off) else ltr("$it")
        }) { minutes -> change { it.copy(beforeAzan = minutes) } }
        if (notices.beforeAzan > 0) {
            Text(stringResource(R.string.before_sound), style = MaterialTheme.typography.titleSmall)
            Segments(BeforeSound.entries, notices.beforeSound, {
                stringResource(
                    when (it) {
                        BeforeSound.SILENT -> R.string.reminder_silent
                        BeforeSound.TONE -> R.string.reminder_sound
                        BeforeSound.AZAN -> R.string.before_sound_azan
                    },
                )
            }) { sound -> change { it.copy(beforeSound = sound) } }
            OutlinedButton(onClick = {
                val slot = container.schedule.next(container.clock.instant(), settings.place)
                PrayerNotifications.showBefore(context, slot.date, slot.prayer, slot.window.start, settings, quiet = false)
            }) { Text(stringResource(R.string.before_try)) }
        }
    }
}

/** Two voices come with the app; every place also takes a recording the user has the right to use. */
@Composable
internal fun AzanCard(settings: Settings) {
    val context = LocalContext.current
    val container = context.container
    var message by remember { mutableStateOf<Int?>(null) }
    var replaced by remember { mutableIntStateOf(0) }
    val voice = settings.alerts.azan
    val real = remember(replaced) { AzanVoice.entries.filter { it.isTrue(context) } }
    val own = remember(replaced, voice) { voice.audio(context).exists() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            container.scope.launch {
                val imported = AzanService.importAudio(context, voice, uri)
                if (imported) container.settings.setHasAzanAudio(true)
                message = if (imported) R.string.azan_ready else R.string.azan_failed
                replaced++
            }
        }
    }
    InfoCard(R.string.azan_voice, R.drawable.art_mosque) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AzanVoice.entries.forEach { option ->
                FilterChip(option == voice, { container.scope.launch { container.settings.updateAlerts { it.copy(azan = option) } } }, {
                    Text(stringResource(azanLabel(option)) + if (option in real) " ✓" else "")
                })
            }
        }
        Text(
            stringResource(if (own) R.string.azan_there else if (voice == AzanVoice.OWN) R.string.azan_own_note else if (voice in real) R.string.azan_bundled else R.string.azan_stand_in),
            style = MaterialTheme.typography.bodySmall,
        )
        if (voice == AzanVoice.OWN) RecordAzan(own) {
            message = R.string.azan_ready
            replaced++
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { picker.launch(arrayOf("audio/*")) }) {
                Text(stringResource(if (own) R.string.change_azan else R.string.choose_azan))
            }
            if (own) {
                TextButton(onClick = {
                    voice.audio(context).delete()
                    message = null
                    replaced++
                }) { Text(stringResource(if (voice == AzanVoice.OWN) R.string.azan_own_delete else R.string.azan_use_bundled)) }
            }
            val playing by AzanService.playing.collectAsStateWithLifecycle()
            if (playing) {
                GoldButton(stringResource(R.string.stop_azan), { AzanService.stop(context) })
            } else {
                OutlinedButton(onClick = {
                    val slot = container.schedule.next(container.clock.instant(), settings.place)
                    AzanService.start(context, slot.date, slot.prayer)
                }) { Text(stringResource(R.string.try_azan)) }
            }
        }
        message?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.secondary) }
    }
}

private fun azanLabel(voice: AzanVoice) = when (voice) {
    AzanVoice.FULL_MALE -> R.string.azan_full_male
    AzanVoice.SHORT_MALE -> R.string.azan_short_male
    AzanVoice.FULL_FEMALE -> R.string.azan_full_female
    AzanVoice.SHORT_FEMALE -> R.string.azan_short_female
    AzanVoice.OWN -> R.string.azan_own
}

@Composable
private fun NoticesCard(settings: Settings) {
    val container = LocalContext.current.container
    val notices = settings.notices
    fun change(edit: (Notices) -> Notices) { container.scope.launch { container.settings.updateNotices(edit) } }
    InfoCard(R.string.notices_title, R.drawable.art_scroll) {
        SwitchRow(R.string.notice_ayah, notices.ayah) { on -> change { it.copy(ayah = on) } }
        SwitchRow(R.string.notice_daily, notices.daily, R.string.notice_daily_note) { on -> change { it.copy(daily = on) } }
        if (notices.daily) MinuteButton(R.string.cy_remind_at, notices.dailyAt) { minute -> change { it.copy(dailyAt = minute) } }
        SwitchRow(R.string.notice_jamaat, notices.jamaat) { on -> change { it.copy(jamaat = on) } }
        SwitchRow(R.string.notice_family, notices.family) { on -> change { it.copy(family = on) } }
        SwitchRow(R.string.quiet_hours, notices.quiet, R.string.quiet_hours_note) { on -> change { it.copy(quiet = on) } }
        if (notices.quiet) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MinuteButton(R.string.quiet_from, notices.quietFrom) { minute -> change { it.copy(quietFrom = minute) } }
                MinuteButton(R.string.quiet_to, notices.quietTo) { minute -> change { it.copy(quietTo = minute) } }
            }
        }
    }
}

/** Small reminders around prayer, the calendar and the weather, each with its own switch. */
@Composable
private fun ExtrasCard(settings: Settings) {
    val container = LocalContext.current.container
    val chosen = settings.notices.extras
    InfoCard(R.string.extras_title, R.drawable.art_bell) {
        Extra.entries.forEach { extra ->
            val (label, note) = extraLabel(extra)
            SwitchRow(label, extra in chosen, note) { on ->
                container.scope.launch { container.settings.updateNotices { it.copy(extras = if (on) it.extras + extra else it.extras - extra) } }
            }
        }
    }
}

private fun extraLabel(extra: Extra): Pair<Int, Int> = when (extra) {
    Extra.SEHRI -> R.string.ex_sehri to R.string.ex_sehri_note
    Extra.IFTAR -> R.string.ex_iftar to R.string.ex_iftar_note
    Extra.MAKROOH -> R.string.ex_makrooh to R.string.ex_makrooh_note
    Extra.SPECIAL_DAY -> R.string.ex_event to R.string.ex_event_note
    Extra.WHITE_DAYS -> R.string.ex_white to R.string.ex_white_note
    Extra.MONDAY_THURSDAY -> R.string.ex_monday to R.string.ex_monday_note
    Extra.KAHF -> R.string.ex_kahf to R.string.ex_kahf_note
    Extra.ADHKAR -> R.string.ex_adhkar to R.string.ex_adhkar_note
    Extra.TAHAJJUD -> R.string.ex_tahajjud to R.string.ex_tahajjud_note
    Extra.OPEN_PRAYERS -> R.string.ex_open to R.string.ex_open_note
    Extra.AIR -> R.string.ex_air to R.string.ex_air_note
}

@Composable
private fun WellnessCard(settings: Settings) {
    val container = LocalContext.current.container
    val notices = settings.notices
    fun change(edit: (Notices) -> Notices) { container.scope.launch { container.settings.updateNotices(edit) } }
    InfoCard(R.string.wellness_title, R.drawable.art_drop) {
        Text(stringResource(R.string.water_every), style = MaterialTheme.typography.titleSmall)
        Segments(listOf(0, 2, 3, 4), notices.waterHours, {
            if (it == 0) stringResource(R.string.reminder_off) else stringResource(R.string.hours_value, "$it")
        }) { hours -> change { it.copy(waterHours = hours) } }
        SwitchRow(R.string.remind_walk, notices.walk) { on -> change { it.copy(walk = on) } }
        SwitchRow(R.string.notice_nails, notices.nails) { on -> change { it.copy(nails = on) } }
        if (notices.nails) {
            Text(stringResource(R.string.nt_nails_every), style = MaterialTheme.typography.titleSmall)
            Segments(listOf(7, 10, 14, 21), notices.nailsEvery, { ltr("$it") }) { days -> change { it.copy(nailsEvery = days) } }
        }
        if (notices.walk || notices.nails) MinuteButton(R.string.cy_remind_at, notices.bodyAt) { at -> change { it.copy(bodyAt = at) } }
        SwitchRow(R.string.nt_bed, notices.bed) { on -> change { it.copy(bed = on) } }
        if (notices.bed) MinuteButton(R.string.cy_remind_at, notices.bedAt) { at -> change { it.copy(bedAt = at) } }
        SwitchRow(R.string.nt_checkin, notices.checkin) { on -> change { it.copy(checkin = on) } }
        if (notices.checkin) MinuteButton(R.string.cy_remind_at, notices.checkinAt) { at -> change { it.copy(checkinAt = at) } }
    }
}

/** Phones that save battery may hold alarms back. Only shown when that can happen. */
@Composable
private fun BatteryCard() {
    val context = LocalContext.current
    val free = remember { context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName) }
    if (free) return
    InfoCard(R.string.battery_title, R.drawable.art_bell) {
        Text(stringResource(R.string.battery_note), style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = { context.tryStart(Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }) {
            Text(stringResource(R.string.open_settings))
        }
    }
}

/** Tone, vibration and flashlight of the reminders that are not silent, with a way to try them. */
@Composable
private fun AlertsCard(settings: Settings) {
    val context = LocalContext.current
    val container = context.container
    val alerts = settings.alerts
    fun change(edit: (Alerts) -> Alerts) { container.scope.launch { container.settings.updateAlerts(edit) } }
    val tones = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val picked = result.data?.let {
                IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            }
            change { it.copy(tone = picked?.toString()) }
        }
    }
    InfoCard(R.string.alerts_title, R.drawable.art_bell) {
        val toneName = remember(alerts.tone) {
            alerts.tone?.let { RingtoneManager.getRingtone(context, it.toUri())?.getTitle(context) }
        }
        InfoRow(R.string.tone, toneName ?: stringResource(R.string.tone_default))
        OutlinedButton(onClick = {
            val current = alerts.tone?.toUri() ?: AndroidSettings.System.DEFAULT_NOTIFICATION_URI
            tones.launch(
                Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, current),
            )
        }) { Text(stringResource(R.string.choose_tone)) }
        SwitchRow(R.string.vibrate, alerts.vibrate) { on -> change { it.copy(vibrate = on) } }
        SwitchRow(R.string.torch, alerts.torch, R.string.torch_note, enabled = remember { Torch.isAvailable(context) }) { on ->
            change { it.copy(torch = on) }
        }
        SwitchRow(R.string.five_seconds, settings.notices.fiveSeconds) { on ->
            container.scope.launch { container.settings.updateNotices { it.copy(fiveSeconds = on) } }
        }
        Text(stringResource(R.string.alerts_note), style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            fun next() = container.schedule.next(container.clock.instant(), settings.place)
            OutlinedButton(onClick = {
                val slot = next()
                container.scope.launch {
                    PrayerNotifications.show(context, slot.date, slot.prayer, slot.window.end, alerts, settings.notices)
                    if (alerts.torch) Torch.blink(context, times = 6)
                }
            }) { Text(stringResource(R.string.try_reminder)) }
        }
    }
}

@Composable
fun PlacePage(settings: Settings) {
    val store = LocalContext.current.container.settings
    val scope = rememberCoroutineScope()
    var all by rememberSaveable { mutableStateOf(false) }
    PageColumn {
        InfoCard(R.string.place, R.drawable.art_pin) {
            Text(placeName(settings.place), style = MaterialTheme.typography.headlineSmall)
        }
        FollowPlace(settings)
        PlaceSearchCard(settings)
        HamrahCard {
            val locale = LocalConfiguration.current.locales[0]
            Text(stringResource(R.string.place_by_hand), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Cities.all.take(if (all) Cities.all.size else 8).forEach { city ->
                    FilterChip(settings.place == city.point, { scope.launch { store.setPlace(city.point) } }, { Text(city.name(locale)) })
                }
            }
            TextButton(onClick = { all = !all }) {
                Text(if (all) stringResource(R.string.hide) else stringResource(R.string.show_all, Cities.all.size))
            }
        }
        CoordinatesCard(settings)
        MethodCard(settings)
        TimesCard(settings)
    }
}

/** For a place that is neither in the list nor where the phone is. */
@Composable
private fun CoordinatesCard(settings: Settings) {
    val container = LocalContext.current.container
    var latitude by remember(settings.place) { mutableStateOf(settings.place.latitude.toBigDecimal().setScale(4, RoundingMode.HALF_UP).toPlainString()) }
    var longitude by remember(settings.place) { mutableStateOf(settings.place.longitude.toBigDecimal().setScale(4, RoundingMode.HALF_UP).toPlainString()) }
    val typed = GeoPoint.parse(latitude, longitude)
    InfoCard(R.string.coordinates, R.drawable.art_pin) {
        Text(stringResource(R.string.coordinates_note), style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(R.string.latitude to latitude, R.string.longitude to longitude).forEach { (label, text) ->
                OutlinedTextField(
                    text, { if (label == R.string.latitude) latitude = it.take(12) else longitude = it.take(12) }, Modifier.weight(1f),
                    label = { Text(stringResource(label)) }, singleLine = true, isError = typed == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
        }
        OutlinedButton(enabled = typed != null, onClick = {
            if (typed != null) container.scope.launch { container.settings.setPlace(typed) }
        }) { Text(stringResource(R.string.save)) }
    }
}

/** How the times come about, and small corrections to match the timetable of a mosque. */
@Composable
private fun TimesCard(settings: Settings) {
    val context = LocalContext.current
    val container = context.container
    val today = container.schedule.prayerDate(container.clock.instant(), settings.place)
    val times = container.schedule.times(today, settings.place)
    InfoCard(R.string.times_title, R.drawable.art_sun) {
        Text(stringResource(R.string.times_source), style = MaterialTheme.typography.bodySmall)
        Prayer.farz.forEach { prayer ->
            val minutes = settings.minutes[prayer] ?: 0
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(context.prayerLabel(prayer, today), style = MaterialTheme.typography.titleSmall)
                    Text(
                        context.formatTime(container.schedule.window(prayer, times).start), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Counter(ltr("%+d".format(minutes))) { step ->
                    container.scope.launch { container.settings.setMinutes(prayer, minutes + step) }
                }
            }
        }
        Text(stringResource(R.string.times_note), style = MaterialTheme.typography.bodySmall)
        val report by container.timesCheck.report.collectAsStateWithLifecycle()
        var checking by remember { mutableStateOf(false) }
        var noAnswer by remember { mutableStateOf(false) }
        report?.let { found ->
            Text(
                stringResource(if (found.isFine) R.string.times_agree else R.string.times_differ, context.formatDate(found.date)),
                color = if (found.isFine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.titleSmall,
            )
            if (!found.isFine) {
                found.offBy.filterValues { it != 0 }.forEach { (prayer, minutes) ->
                    InfoRow(context.prayerLabel(prayer, found.date), ltr("%+d".format(minutes)))
                }
            }
        }
        if (noAnswer) Text(stringResource(R.string.times_no_answer), color = MaterialTheme.colorScheme.secondary)
        OutlinedButton(enabled = !checking, onClick = {
            checking = true
            container.scope.launch {
                noAnswer = !container.timesCheck.run(settings.place, container.clock.instant().atZone(container.schedule.zone).toLocalDate(), force = true)
                checking = false
            }
        }) { Text(stringResource(R.string.times_check)) }
    }
}

@Composable
fun AppearancePage(settings: Settings) {
    val store = LocalContext.current.container.settings
    val scope = rememberCoroutineScope()
    PageColumn {
        Segments(ThemeMode.entries, settings.theme, { stringResource(themeLabel(it)) }) { scope.launch { store.setTheme(it) } }
    }
}

@Composable
fun LanguagePage() {
    val activity = LocalActivity.current ?: return
    PageColumn {
        val current = Language.current(activity)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Language.entries.forEach { language ->
                FilterChip(language == current, { Language.change(activity, language) }, { Text(stringResource(languageLabel(language))) })
            }
        }
        Text(stringResource(R.string.language_note), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun HijriPage(settings: Settings) {
    val store = LocalContext.current.container.settings
    val scope = rememberCoroutineScope()
    PageColumn {
        HamrahCard {
            Counter(ltr("%+d".format(settings.hijriOffsetDays))) {
                scope.launch { store.setHijriOffset(settings.hijriOffsetDays + it) }
            }
            Text(stringResource(R.string.hijri_adjust_note), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun NotificationPermissionCard() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    if (granted) return
    InfoCard(R.string.notifications_off, R.drawable.art_bell) {
        Text(stringResource(R.string.notifications_why))
        GoldButton(stringResource(R.string.allow_notifications), {
            request.launch(Manifest.permission.POST_NOTIFICATIONS)
        })
    }
}

@Composable
internal fun <T> Choices(options: List<T>, selected: T, label: (T) -> Int, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            FilterChip(
                selected = option == selected,
                onClick = { if (option != selected) onSelect(option) },
                label = { Text(stringResource(label(option))) },
            )
        }
    }
}

/** The town at or near the place, in the language of the app. */
@Composable
internal fun placeName(place: GeoPoint): String {
    val known by LocalContext.current.container.places.known.collectAsStateWithLifecycle()
    val listed = Cities.near(place)
    val found = PlaceSearch.near(known, place)
    // Among a town of the list and one that was looked for, the nearer one gives the name.
    val (name, kilometres) = when {
        found != null && (listed == null || found.second <= listed.second) -> found.first.name to found.second
        listed != null -> listed.first.name(LocalConfiguration.current.locales[0]) to listed.second
        else -> return stringResource(R.string.place_measured_short)
    }
    return if (kilometres <= 12) name else stringResource(R.string.place_near, name, kilometres)
}

/** Lets the place follow the phone, or says that it does. */
@Composable
internal fun FollowPlace(settings: Settings, onlyWhenOff: Boolean = false) {
    val container = LocalContext.current.container
    val scope = rememberCoroutineScope()
    var allowed by remember { mutableStateOf(container.whereabouts.isAllowed) }
    var message by remember { mutableStateOf<Int?>(null) }
    val following = settings.followPlace && allowed
    fun follow() = scope.launch {
        val found = container.whereabouts.read()
        if (found != null) container.settings.setPlace(found.first, found.second)
        message = if (found != null) R.string.place_updated else R.string.place_failed
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = granted
        if (granted) follow() else message = R.string.permission_refused
    }
    if (onlyWhenOff && following) return
    HamrahCard {
        SwitchRow(R.string.follow_place, following, R.string.follow_place_note) { on ->
            when {
                !on -> scope.launch { container.settings.setFollowPlace(false) }
                allowed -> follow()
                else -> permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
        }
        message?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.secondary) }
    }
}
private fun reminderLabel(mode: ReminderMode) = when (mode) {
    ReminderMode.OFF -> R.string.reminder_off
    ReminderMode.SILENT -> R.string.reminder_silent
    ReminderMode.SOUND -> R.string.reminder_sound
    ReminderMode.AZAN -> R.string.reminder_azan
}

internal fun themeLabel(mode: ThemeMode) = when (mode) {
    ThemeMode.SYSTEM -> R.string.follow_phone
    ThemeMode.LIGHT -> R.string.theme_light
    ThemeMode.DARK -> R.string.theme_dark
}

internal fun languageLabel(language: Language) = when (language) {
    Language.PHONE -> R.string.follow_phone
    Language.ENGLISH -> R.string.language_english
    Language.URDU -> R.string.language_urdu
    Language.ROMAN -> R.string.language_roman
    Language.ARABIC -> R.string.language_arabic
}
