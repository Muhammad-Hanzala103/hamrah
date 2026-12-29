// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import android.app.Activity
import android.app.KeyguardManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.cycle.LhResult
import app.hamrah.prayer.cycle.Phase
import app.hamrah.prayer.cycle.Sign
import app.hamrah.prayer.data.Ailment
import app.hamrah.prayer.data.Care
import app.hamrah.prayer.data.FastKind
import app.hamrah.prayer.data.Metric
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.PrayerStatus
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.Symptom
import app.hamrah.prayer.data.Weight
import app.hamrah.prayer.sync.Grant
import app.hamrah.prayer.sync.Received
import app.hamrah.prayer.sync.ShareCategory
import app.hamrah.prayer.sync.ShareField
import app.hamrah.prayer.sync.ShareKind
import app.hamrah.prayer.sync.ShareMode
import app.hamrah.prayer.sync.SharedPart
import app.hamrah.prayer.sync.pairsOf
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.launch

/** Settings, Privacy, Sharing: first whom, then which category, then which fields. [target] is "person" or "person/CATEGORY". */
@Composable
fun SharingPage(settings: Settings, target: String?, onOpen: (Page, String?) -> Unit) {
    val container = LocalContext.current.container
    val circle = rememberCircle()
    val now = container.clock.instant()
    var open by rememberSaveable { mutableStateOf(target) }
    val person = open?.substringBefore('/')?.let(::Person)?.takeIf { circle.find(it) != null } ?: circle.persons().singleOrNull()
    val category = ShareCategory.entries.firstOrNull { it.name == open?.substringAfter('/', "") && it != ShareCategory.CYCLE }
    BackHandler(category != null || person != null && circle.people.size > 1) { open = if (category != null) person?.id else null }
    PageColumn {
        when {
            circle.people.isEmpty() -> PageCard(R.drawable.art_shield) {
                Text(stringResource(R.string.share_nobody))
                Button(onClick = { onOpen(Page.GROUPS, null) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.groups_title)) }
            }
            person == null -> {
                PageCard(R.drawable.art_shield) { Text(stringResource(R.string.share_whom)) }
                circle.persons().forEach { other ->
                    val shared = settings.grantsTo(other).filterValues { it.isOn(now) }.keys.sorted()
                    ChoiceRow(other.localName(), if (shared.isEmpty()) stringResource(R.string.share_off) else shared.map { stringResource(categoryLabel(it)) }.joinToString(" · ")) { open = other.id }
                }
            }
            category != null -> GrantEditor(person, category, settings)
            else -> {
                PageCard(R.drawable.art_shield) {
                    Text(stringResource(R.string.share_recipient, person.localName()), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.share_page_note, person.localName()))
                }
                ShareCategory.entries.filter { it.isFor(settings.profile.gender) }.forEach { item ->
                    val grant = settings.grantsTo(person)[item] ?: Grant()
                    ChoiceRow(
                        stringResource(categoryLabel(item)),
                        stringResource(if (item == ShareCategory.CYCLE) R.string.share_in_private else modeLabel(if (grant.isOn(now)) grant.mode else ShareMode.OFF).first),
                    ) { if (item == ShareCategory.CYCLE) onOpen(Page.PERIOD, null) else open = "${person.id}/${item.name}" }
                }
            }
        }
        if (category == null && settings.grants.values.any { all -> all.values.any { it.mode != ShareMode.OFF } }) {
            Button(onClick = {
                container.scope.launch {
                    settings.grants.forEach { (id, grants) -> grants.keys.forEach { container.settings.setGrant(Person(id), it, Grant::stopped) } }
                    container.settings.setCycleShares(emptyMap())
                    container.sync.request()
                }
            }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.share_stop_all)) }
            Text(stringResource(R.string.share_stop_note), style = MaterialTheme.typography.bodySmall)
        }
        if (category == null) HamrahCard {
            SwitchRow(R.string.accept_nudges, settings.acceptNudges, R.string.accept_nudges_note) { on -> container.scope.launch { container.settings.setAcceptNudges(on) } }
        }
    }
}

@Composable
private fun ChoiceRow(title: String, note: String, onOpen: () -> Unit) = HamrahCard(onClick = onOpen, padding = 14.dp) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Glyphs.Forward, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Everything about one category: how much, which fields, how far back, for how long, and what the other person sees. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GrantEditor(person: Person, category: ShareCategory, settings: Settings) {
    val context = LocalContext.current
    val container = context.container
    val scope = rememberCoroutineScope()
    val grant = settings.grantsTo(person)[category] ?: Grant()
    val accepted by container.settings.accepted.collectAsStateWithLifecycle(emptyMap())
    val sync by container.sync.state.collectAsStateWithLifecycle()
    var wanted by remember { mutableStateOf<Grant?>(null) }
    var checking by remember { mutableStateOf(false) }
    fun set(edit: (Grant) -> Grant) {
        container.scope.launch {
            container.settings.setGrant(person, category, edit)
            if (category == ShareCategory.CYCLE) container.cycle.shareNow()
            container.sync.request()
        }
    }

    InfoCard(categoryLabel(category), R.drawable.art_shield) {
        Text(stringResource(R.string.share_recipient, person.localName()), color = MaterialTheme.colorScheme.secondary)
        category.modes.forEach { mode ->
            val (label, note) = modeLabel(mode)
            fun choose() {
                val next = grant.copy(mode = mode, fields = Grant.fieldsFor(category, mode, grant.fields))
                // More than chosen fields, or anything of the private area, is confirmed first.
                if (mode == ShareMode.FULL || (category == ShareCategory.CYCLE && mode > grant.mode)) wanted = next else set { next.copy(until = if (mode == ShareMode.OFF) null else it.until) }
            }
            Row(
                Modifier.fillMaxWidth().selectable(mode == grant.mode, role = Role.RadioButton) { if (mode != grant.mode) choose() }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RadioButton(mode == grant.mode, null)
                Column {
                    Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    if (grant.mode == ShareMode.OFF) {
        ConfirmGrant(category, wanted, person, checking, { checking = it }, { wanted = null }) { new -> set { new } }
        return
    }

    Button(onClick = { set(Grant::stopped) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.share_stop)) }
    Text(stringResource(R.string.share_stop_note), style = MaterialTheme.typography.bodySmall)

    val open = category.fields.filter { field ->
        when (grant.mode) {
            ShareMode.STATUS -> field.isStatus
            ShareMode.SUMMARY -> field.sums
            else -> true
        }
    }
    InfoCard(R.string.share_fields) {
        open.forEach { field ->
            SwitchRow(fieldLabel(field), field in grant.fields, kindLabel(field.kind)) { on ->
                val next = grant.copy(fields = if (on) grant.fields + field else grant.fields - field)
                if (on && category == ShareCategory.CYCLE) wanted = next else set { it.copy(fields = next.fields) }
            }
        }
        if (grant.allowed.isEmpty()) Text(stringResource(R.string.share_none_chosen), color = MaterialTheme.colorScheme.secondary)
        if (settings.isWoman && ShareField.STREAK_NOW in grant.allowed && settings.grantsTo(person)[ShareCategory.PRAYERS]?.allowed.orEmpty().any { it == ShareField.PRAYER_STATE || it == ShareField.PRAYER_HOURS }) {
            Text(stringResource(R.string.share_hint_pause), color = MaterialTheme.colorScheme.secondary)
        }
        if (settings.isWoman && ShareField.FASTS_OWED in grant.allowed) Text(stringResource(R.string.share_hint_owed), color = MaterialTheme.colorScheme.secondary)
    }
    if (category !in WITHOUT_DAYS && grant.mode != ShareMode.STATUS) InfoCard(R.string.share_days) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Grant.DAYS.forEach { days ->
                FilterChip(grant.days == days, { set { it.copy(days = days) } }, {
                    Text(if (days == 1) stringResource(R.string.share_days_one) else stringResource(R.string.days_value, days))
                })
            }
        }
    }
    InfoCard(R.string.share_until) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(grant.until == null, { set { it.copy(until = null) } }, { Text(stringResource(R.string.share_until_never)) })
            listOf(1L, 7L, 30L, 90L).forEach { days ->
                FilterChip(false, { set { it.copy(until = container.clock.instant() + Duration.ofDays(days)) } }, { Text(stringResource(R.string.days_value, days.toInt())) })
            }
        }
        grant.until?.let { end ->
            Text(stringResource(R.string.share_until_date, context.formatDate(end.atZone(container.schedule.zone).toLocalDate()) + " " + context.formatTime(end)))
        }
    }
    val preview by produceState<SharedPart?>(null, grant, category, person) { value = container.cards.preview(person.id, category, grant) }
    SectionTitle(stringResource(R.string.share_preview, person.localName()))
    HamrahCard {
        val part = preview
        if (part == null || part.isEmpty) Text(stringResource(R.string.share_preview_none)) else SharedPartView(part)
    }
    val at = accepted["${person.id}/${category.name}"]
    Text(
        when {
            sync.account == null -> stringResource(R.string.share_no_account)
            at == null -> stringResource(R.string.share_waiting)
            else -> stringResource(R.string.share_accepted, context.formatDate(Instant.ofEpochMilli(at).atZone(container.schedule.zone).toLocalDate()) + " " + context.formatTime(Instant.ofEpochMilli(at)))
        },
        style = MaterialTheme.typography.bodySmall,
    )
    if (sync.account != null) OutlinedButton(onClick = { scope.launch { container.sync.run() } }) { Text(stringResource(R.string.share_refresh)) }
    ConfirmGrant(category, wanted, person, checking, { checking = it }, { wanted = null }) { new -> set { new } }
}

/** What will be seen, field by field, then a check that it is the owner who allows it. */
@Composable
private fun ConfirmGrant(
    category: ShareCategory, wanted: Grant?, person: Person, checking: Boolean, onCheck: (Boolean) -> Unit, onClose: () -> Unit, onDone: (Grant) -> Unit,
) {
    val new = wanted ?: return
    if (!checking) {
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(R.string.share_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.share_recipient, person.localName()))
                    Text(new.allowed.sorted().map { stringResource(fieldLabel(it)) }.joinToString(" · ").ifEmpty { stringResource(R.string.share_none_chosen) })
                    Text(stringResource(R.string.share_stop_note), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { Button(onClick = { onCheck(true) }) { Text(stringResource(R.string.continue_button)) } },
            dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
        )
        return
    }
    fun close() {
        onCheck(false)
        onClose()
    }
    if (category == ShareCategory.CYCLE) PinDialog(::close) { onDone(new); close() } else Reauthenticate(::close) { onDone(new); close() }
}

/** The app's own PIN if there is one, otherwise the lock of the phone. Without either, nothing is allowed. */
@Composable
fun Reauthenticate(onClose: () -> Unit, onRight: () -> Unit) {
    val context = LocalContext.current
    val container = context.container
    val lock by container.lock.state.collectAsStateWithLifecycle()
    if (lock.enabled) {
        AlertDialog(
            onDismissRequest = onClose, confirmButton = {},
            dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
            text = { AppPin(stringResource(R.string.reauth_title), onRight) },
        )
        return
    }
    val keyguard = remember { context.getSystemService(KeyguardManager::class.java) }
    val phoneLock = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) onRight() else onClose()
    }
    @Suppress("DEPRECATION") // Its replacement needs a fingerprint sensor on older phones.
    val intent = stringResource(R.string.reauth_title).let { title ->
        remember(title) { if (keyguard.isDeviceSecure) keyguard.createConfirmDeviceCredentialIntent(title, null) else null }
    }
    if (intent != null) {
        androidx.compose.runtime.LaunchedEffect(Unit) { phoneLock.launch(intent) }
    } else {
        AlertDialog(
            onDismissRequest = onClose, confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
            text = { Text(stringResource(R.string.reauth_none)) },
        )
    }
}

private val WITHOUT_DAYS = setOf(ShareCategory.PROFILE, ShareCategory.SCHEDULE, ShareCategory.STREAKS, ShareCategory.RECITATIONS)

/** The same picture for the owner's preview and for the other person. It draws only what is in [part]. */
@Composable
fun SharedPartView(part: SharedPart, exceptDays: Boolean = false) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    val context = LocalContext.current
    var all by remember(part.category) { mutableStateOf(false) }
    ShareField.entries.forEach { field -> part.values[field]?.let { InfoRow(stringResource(fieldLabel(field)), shown(field, it)) } }
    if (part.values.values.any { "|" !in it } && part.mode != ShareMode.STATUS && part.category == ShareCategory.PRAYERS || part.values.any { "|" in it.value }) {
        Text(context.formatDate(part.from) + " – " + context.formatDate(part.to), style = MaterialTheme.typography.bodySmall)
    }
    if (exceptDays) return@Column
    val days = part.days.entries.sortedByDescending { it.key }
    // Drawn from what was shared and nothing else.
    CHARTED.filter { field -> days.count { field in it.value } >= 3 }.forEach { field ->
        val course = days.reversed().mapNotNull { it.value[field]?.toDoubleOrNull() }
        Text(stringResource(fieldLabel(field)), style = MaterialTheme.typography.titleSmall)
        LineChart(course, stringResource(fieldLabel(field)))
    }
    (if (all) days else days.take(5)).forEach { (date, values) ->
        Text(context.formatDate(date), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
        ShareField.entries.forEach { field -> values[field]?.let { InfoRow(stringResource(fieldLabel(field)), shown(field, it)) } }
    }
    if (!all && days.size > 5) TextButton(onClick = { all = true }) { Text(stringResource(R.string.show_all, days.size)) }
}

private val CHARTED = listOf(ShareField.SLEEP, ShareField.STEPS, ShareField.WEIGHT, ShareField.CYCLE_PAIN, ShareField.CYCLE_TEMPERATURE)

/** Turns the neutral form of a value into words. Names this version does not know are left out. */
@Composable
internal fun shown(field: ShareField, raw: String): String {
    val context = LocalContext.current
    if ("|" in raw) return stringResource(R.string.share_average, shown(field, raw.substringBefore("|")), raw.substringAfter("|"))
    @Composable
    fun hour(millis: String) = millis.toLongOrNull()?.let { context.formatTime(Instant.ofEpochMilli(it)) }.orEmpty()
    @Composable
    fun prayers(show: @Composable (String) -> String): String = pairsOf(raw).entries.mapNotNull { (name, value) ->
        Prayer.entries.firstOrNull { it.name == name }?.let { context.prayerLabel(it, LocalDate.of(2026, 1, 1)) + " " + show(value) }
    }.joinToString(" · ")
    return when (field) {
        ShareField.NAME, ShareField.ABOUT, ShareField.SYMPTOM_NOTES, ShareField.CYCLE_NOTES -> raw
        ShareField.BIRTH_DATE -> context.formatDate(LocalDate.parse(raw))
        ShareField.AGE -> stringResource(R.string.age_years, raw.toInt())
        ShareField.HEIGHT -> ltr("$raw cm")
        ShareField.TRIP_LIST -> "${lines(raw)}"
        ShareField.RECITATION_LIST -> "${lines(raw)}"
        ShareField.PRAYER_TIMES, ShareField.JAMAAT_TIMES, ShareField.PRAYER_HOURS -> prayers { hour(it) }
        ShareField.PRAYER_STATE -> prayers { stringResource(stateLabel(it)) }
        ShareField.PRAYERS_TODAY -> ltr("$raw / 5")
        ShareField.WITR -> stringResource(stateLabel(raw))
        ShareField.NAFL -> stringResource(R.string.rakat_count, raw.toInt())
        ShareField.FASTS_KEPT -> pairsOf(raw).entries.mapNotNull { (name, count) ->
            FastKind.entries.firstOrNull { it.name == name }?.let { stringResource(fastLabel(it)) + " $count" }
        }.joinToString(" · ")
        ShareField.FAST_DAYS -> FastKind.entries.firstOrNull { it.name == raw }?.let { stringResource(fastLabel(it)) }.orEmpty()
        ShareField.FAST_TODAY, ShareField.HEALTH_TODAY, ShareField.SYMPTOM_TODAY, ShareField.CYCLE_STATUS -> stringResource(if (raw == "1") R.string.yes else R.string.no)
        ShareField.STREAK_NOW, ShareField.STREAK_BEST, ShareField.STREAK_GOAL -> stringResource(R.string.days_value, raw.toInt())
        ShareField.SLEEP -> stringResource(R.string.hours_value, hours(raw.toInt()))
        ShareField.WALK, ShareField.EXERCISE, ShareField.SCREEN -> stringResource(R.string.minutes_value, raw)
        ShareField.MOOD, ShareField.CYCLE_MOOD -> MOODS[(raw.toInt() - 1).coerceIn(MOODS.indices)]
        ShareField.CARE -> raw.split(",").mapNotNull { name -> Care.entries.firstOrNull { it.name == name } }.map { stringResource(careLabel(it)) }.joinToString(" · ")
        ShareField.WEIGHT -> stringResource(R.string.kg_value, Weight.show(raw.toInt()))
        ShareField.BLOOD_PRESSURE -> ltr("$raw mmHg")
        ShareField.FOOD -> pairsOf(raw).entries.mapNotNull { (name, value) ->
            Metric.entries.firstOrNull { it.name == name }?.let { stringResource(metricLabel(it)) + " $value" }
        }.joinToString(" · ")
        ShareField.SYMPTOM_NAMES -> raw.split(",").mapNotNull { name -> Ailment.entries.firstOrNull { it.name == name } }.map { stringResource(ailmentLabel(it)) }.joinToString(" · ")
        ShareField.SYMPTOM_SEVERITY -> raw.split(",").map { stringResource(severityLabel(it.toIntOrNull() ?: 1)) }.joinToString(" · ")
        ShareField.CYCLE_DATES -> raw.split(",").takeLast(6).map { span ->
            val end = span.substringAfter("/")
            context.formatDate(LocalDate.parse(span.substringBefore("/"))) + " – " + if (end.isEmpty()) stringResource(R.string.cy_ongoing) else context.formatDate(LocalDate.parse(end))
        }.joinToString("\n")
        ShareField.CYCLE_PHASE -> Phase.entries.firstOrNull { it.name == raw }?.let { stringResource(phaseLabel(it)) }.orEmpty()
        ShareField.CYCLE_PREDICTION -> context.formatDate(LocalDate.parse(raw.substringBefore("/"))) + " – " + context.formatDate(LocalDate.parse(raw.substringAfter("/")))
        ShareField.CYCLE_SYMPTOMS -> raw.split(",").mapNotNull { name ->
            Symptom.entries.firstOrNull { it.name == name }?.let(::symptomLabel) ?: Sign.entries.firstOrNull { it.name == name }?.let(::signLabel)
        }.map { stringResource(it) }.joinToString(" · ")
        ShareField.CYCLE_PAIN -> ltr("$raw / 10")
        ShareField.CYCLE_FLOW -> stringResource(flowLabel(raw.toInt()))
        ShareField.CYCLE_LH -> LhResult.entries.firstOrNull { it.name == raw }?.let { stringResource(lhLabel(it)) }.orEmpty()
        ShareField.CYCLE_TEMPERATURE -> ltr("%.2f °C".format(Locale.ENGLISH, raw.toInt() / 100.0))
        else -> raw
    }
}

/** How many records a list holds; what is in them has pages of its own. */
private fun lines(raw: String): Int = try {
    Json.parseToJsonElement(raw).jsonArray.size
} catch (_: RuntimeException) {
    0
}

private fun stateLabel(name: String) = when (PrayerStatus.entries.firstOrNull { it.name == name }) {
    PrayerStatus.ADA -> R.string.on_time
    PrayerStatus.QAZA_DONE -> R.string.qaza_done
    else -> R.string.qaza_due
}

internal fun categoryLabel(category: ShareCategory) = when (category) {
    ShareCategory.PROFILE -> R.string.share_cat_profile
    ShareCategory.SCHEDULE -> R.string.share_cat_schedule
    ShareCategory.PRAYERS -> R.string.share_cat_prayers
    ShareCategory.FASTS -> R.string.share_cat_fasts
    ShareCategory.STREAKS -> R.string.share_cat_streaks
    ShareCategory.TRIPS -> R.string.travel_title
    ShareCategory.RECITATIONS -> R.string.recitation_title
    ShareCategory.HEALTH -> R.string.share_cat_health
    ShareCategory.SYMPTOMS -> R.string.share_cat_symptoms
    ShareCategory.CYCLE -> R.string.share_cat_cycle
}

private fun modeLabel(mode: ShareMode): Pair<Int, Int> = when (mode) {
    ShareMode.OFF -> R.string.share_off to R.string.share_off_note
    ShareMode.STATUS -> R.string.share_mode_status to R.string.share_mode_status_note
    ShareMode.SUMMARY -> R.string.share_summary to R.string.share_summary_note
    ShareMode.CUSTOM -> R.string.share_custom to R.string.share_custom_note
    ShareMode.FULL -> R.string.share_full to R.string.share_full_note
}

private fun kindLabel(kind: ShareKind): Int? = when (kind) {
    ShareKind.FACT -> null
    ShareKind.ESTIMATE -> R.string.share_estimate
    ShareKind.NOTE -> R.string.share_note_word
}

internal fun ailmentLabel(ailment: Ailment) = when (ailment) {
    Ailment.HEADACHE -> R.string.ail_headache
    Ailment.FEVER -> R.string.ail_fever
    Ailment.COUGH -> R.string.ail_cough
    Ailment.COLD -> R.string.ail_cold
    Ailment.SORE_THROAT -> R.string.ail_throat
    Ailment.STOMACH -> R.string.ail_stomach
    Ailment.NAUSEA -> R.string.ail_nausea
    Ailment.DIARRHOEA -> R.string.ail_diarrhoea
    Ailment.BACK_PAIN -> R.string.ail_back
    Ailment.JOINT_PAIN -> R.string.ail_joints
    Ailment.DIZZY -> R.string.ail_dizzy
    Ailment.TIRED -> R.string.ail_tired
    Ailment.ALLERGY -> R.string.ail_allergy
    Ailment.SKIN -> R.string.ail_skin
    Ailment.EYES -> R.string.ail_eyes
    Ailment.TOOTH -> R.string.ail_tooth
    Ailment.SHORT_BREATH -> R.string.ail_breath
    Ailment.CHEST -> R.string.ail_chest
    Ailment.SLEEPLESS -> R.string.ail_sleepless
    Ailment.STRESS -> R.string.ail_stress
    Ailment.OTHER -> R.string.ail_other
}

internal fun severityLabel(severity: Int) = when {
    severity <= 1 -> R.string.severity_1
    severity == 2 -> R.string.severity_2
    else -> R.string.severity_3
}

internal fun fieldLabel(field: ShareField): Int = when (field) {
    ShareField.NAME -> R.string.sf_name
    ShareField.ABOUT -> R.string.about_me
    ShareField.BIRTH_DATE -> R.string.birth_date
    ShareField.AGE -> R.string.sf_age
    ShareField.HEIGHT -> R.string.sf_height
    ShareField.PRAYER_TIMES -> R.string.sf_prayer_times
    ShareField.JAMAAT_TIMES -> R.string.sf_jamaat
    ShareField.PRAYERS_TODAY -> R.string.sf_prayers_today
    ShareField.PRAYERS_ON_TIME -> R.string.sf_on_time
    ShareField.PRAYERS_MADE_UP -> R.string.sf_made_up
    ShareField.PRAYERS_OWED -> R.string.sf_owed
    ShareField.PRAYER_STATE -> R.string.sf_state
    ShareField.PRAYER_HOURS -> R.string.sf_hours
    ShareField.WITR -> R.string.prayer_witr
    ShareField.NAFL -> R.string.nafl_prayers
    ShareField.FAST_TODAY -> R.string.sf_fast_today
    ShareField.FASTS_KEPT -> R.string.sf_fasts_kept
    ShareField.FAST_DAYS -> R.string.sf_fast_days
    ShareField.FASTS_OWED -> R.string.sf_fasts_owed
    ShareField.STREAK_NOW -> R.string.sf_streak
    ShareField.STREAK_BEST -> R.string.sf_streak_best
    ShareField.STREAK_GOAL -> R.string.sf_streak_goal
    ShareField.TRIP_LIST -> R.string.sf_trips
    ShareField.RECITATION_LIST -> R.string.sf_recitations
    ShareField.HEALTH_TODAY -> R.string.sf_health_today
    ShareField.WATER -> R.string.water
    ShareField.SLEEP -> R.string.sleep
    ShareField.WALK -> R.string.walk
    ShareField.STEPS -> R.string.steps
    ShareField.MOOD, ShareField.CYCLE_MOOD -> R.string.mood
    ShareField.CARE -> R.string.care_title
    ShareField.WEIGHT -> R.string.weight_title
    ShareField.PULSE -> R.string.mt_pulse
    ShareField.BLOOD_PRESSURE -> R.string.sf_blood_pressure
    ShareField.SUGAR -> R.string.mt_sugar
    ShareField.EXERCISE -> R.string.mt_exercise
    ShareField.FOOD -> R.string.sf_food
    ShareField.SCREEN -> R.string.mt_screen
    ShareField.SYMPTOM_TODAY -> R.string.sf_symptom_today
    ShareField.SYMPTOM_NAMES -> R.string.sf_symptom_names
    ShareField.SYMPTOM_SEVERITY -> R.string.sf_severity
    ShareField.SYMPTOM_NOTES, ShareField.CYCLE_NOTES -> R.string.sf_notes
    ShareField.CYCLE_STATUS -> R.string.sf_cycle_status
    ShareField.CYCLE_DATES -> R.string.sf_cycle_dates
    ShareField.CYCLE_DAY -> R.string.sf_cycle_day
    ShareField.CYCLE_PHASE -> R.string.sf_cycle_phase
    ShareField.CYCLE_PREDICTION -> R.string.sf_cycle_next
    ShareField.CYCLE_SYMPTOMS -> R.string.sf_symptoms
    ShareField.CYCLE_PAIN -> R.string.cy_pain
    ShareField.CYCLE_FLOW -> R.string.cy_flow
    ShareField.CYCLE_LH -> R.string.sf_lh
    ShareField.CYCLE_TEMPERATURE -> R.string.sf_temperature
}

/** From another page to the choices of one category. */
@Composable
fun ShareLink(label: Int, onOpen: () -> Unit) = HamrahCard(onClick = onOpen, padding = 14.dp) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Art(R.drawable.art_lock, 36.dp)
        Text(stringResource(R.string.sharing_title) + " · " + stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Icon(Glyphs.Forward, null)
    }
}

/** One category as it arrived, or a line about reconnecting while its permission is too old. */
@Composable
fun ReceivedCard(received: Received, now: Instant, exceptDays: Boolean = false) {
    val context = LocalContext.current
    InfoCard(categoryLabel(received.part.category)) {
        if (!received.isVisible(now)) {
            Text(stringResource(R.string.share_reconnect))
            return@InfoCard
        }
        SharedPartView(received.part, exceptDays)
        val at = received.confirmedAt.atZone(context.container.schedule.zone).toLocalDate()
        Text(
            stringResource(R.string.share_confirmed, context.formatDate(at) + " " + context.formatTime(received.confirmedAt)),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}