// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Care
import app.hamrah.prayer.data.HealthDay
import app.hamrah.prayer.data.Metric
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.metricMap
import app.hamrah.prayer.data.with
import app.hamrah.prayer.sync.Grant
import app.hamrah.prayer.sync.Projection
import app.hamrah.prayer.sync.ShareCategory
import app.hamrah.prayer.sync.ShareField
import app.hamrah.prayer.sync.ShareMode
import app.hamrah.prayer.sync.ShareSource
import java.time.Instant
import java.time.LocalDate

@StringRes
internal fun metricLabel(metric: Metric) = when (metric) {
    Metric.EXERCISE -> R.string.mt_exercise
    Metric.PULSE -> R.string.mt_pulse
    Metric.SYSTOLIC -> R.string.mt_systolic
    Metric.DIASTOLIC -> R.string.mt_diastolic
    Metric.SUGAR -> R.string.mt_sugar
    Metric.FRUIT -> R.string.mt_fruit
    Metric.PROTEIN -> R.string.mt_protein
    Metric.IRON -> R.string.mt_iron
    Metric.CALCIUM -> R.string.mt_calcium
    Metric.FOLIC -> R.string.mt_folic
    Metric.PUSHUPS -> R.string.mt_pushups
    Metric.SITUPS -> R.string.mt_situps
    Metric.SCREEN_MINUTES -> R.string.mt_screen
}

/** Further values of the day. Some belong to women only. */
@Composable
internal fun MetricsCard(settings: Settings, day: HealthDay?, onChange: ((HealthDay) -> HealthDay) -> Unit) = InfoCard(R.string.mt_title, R.drawable.art_heart) {
    val values = day?.metricMap().orEmpty()
    Metric.entries.filter { it.isFor(settings.profile.gender) }.forEach { metric ->
        val value = values[metric]
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(metricLabel(metric)), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Counter(value?.toString() ?: "–") { step ->
                // The first tap starts from a common value instead of zero.
                onChange { it.with(metric, if (value == null) metric.start + if (metric.start == 0) metric.step else 0 else (value + step * metric.step).coerceAtLeast(0)) }
            }
        }
        if (value != null) TextButton(onClick = { onChange { it.with(metric, null) } }) { Text(stringResource(R.string.cy_clear)) }
    }
    Text(stringResource(R.string.mt_note), style = MaterialTheme.typography.bodySmall)
}

/** The owner and somebody else side by side, as far as they show their values. Nothing at all while nobody does. */
@Composable
internal fun HealthTogether(owner: Person, day: HealthDay?, settings: Settings, today: LocalDate, now: Instant) {
    val container = LocalContext.current.container
    val family by container.family.parts.collectAsStateWithLifecycle(emptyMap())
    val showing = rememberCircle().persons().filter { family[it.id]?.get(ShareCategory.HEALTH)?.isVisible(now) == true }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val person = showing.firstOrNull { it.id == chosen } ?: showing.firstOrNull() ?: return
    val received = family[person.id]?.get(ShareCategory.HEALTH) ?: return
    val theirs = received.part.days[today].orEmpty()
    val mine = remember(day, today) {
        Projection.of(ShareCategory.HEALTH, OWN, ShareSource(settings, health = listOfNotNull(day)), today).days[today].orEmpty()
    }
    InfoCard(R.string.health_together, R.drawable.art_heart) {
        PersonChoice(showing, person) { chosen = it.id }
        Line("", owner.localName(), person.localName(), head = true)
        // A dash stands for "not entered or not shown"; both look the same on purpose.
        ShareCategory.HEALTH.fields.filter { it in ALWAYS || it in mine || it in theirs }.forEach { field ->
            Line(stringResource(fieldLabel(field)), mine[field]?.let { compared(field, it) } ?: "–", theirs[field]?.let { compared(field, it) } ?: "–")
        }
        Text(stringResource(R.string.partner_as_of, LocalContext.current.formatDate(received.part.to)), style = MaterialTheme.typography.bodySmall)
    }
}

private val OWN = Grant(ShareMode.CUSTOM, ShareCategory.HEALTH.fields.filterTo(mutableSetOf()) { !it.isStatus }, days = 1)
private val ALWAYS = setOf(ShareField.WATER, ShareField.SLEEP, ShareField.WALK, ShareField.STEPS, ShareField.MOOD, ShareField.WEIGHT)

@Composable
private fun compared(field: ShareField, raw: String) =
    if (field == ShareField.CARE) ltr("${raw.split(",").size} / ${Care.entries.size}") else shown(field, raw)
@Composable
private fun Line(label: String, own: String, other: String, head: Boolean = false) = Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), Arrangement.spacedBy(6.dp)) {
    val style = if (head) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium
    Text(label, Modifier.weight(1.5f), style = style, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(own, Modifier.weight(1f), style = style, textAlign = TextAlign.Center)
    Text(other, Modifier.weight(1f), style = style, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.secondary)
}
