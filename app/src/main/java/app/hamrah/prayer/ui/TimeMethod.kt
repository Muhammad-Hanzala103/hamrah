// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.AsrRule
import app.hamrah.prayer.core.time.Method
import app.hamrah.prayer.core.time.NightRule
import app.hamrah.prayer.data.FoundPlace
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.TextLanguage
import kotlinx.coroutines.launch

internal fun methodLabel(method: Method) = when (method) {
    Method.KARACHI -> R.string.me_karachi
    Method.WORLD_LEAGUE -> R.string.me_world_league
    Method.NORTH_AMERICA -> R.string.me_north_america
    Method.EGYPT -> R.string.me_egypt
    Method.MAKKAH -> R.string.me_makkah
    Method.GULF -> R.string.me_gulf
    Method.DUBAI -> R.string.me_dubai
    Method.KUWAIT -> R.string.me_kuwait
    Method.QATAR -> R.string.me_qatar
    Method.JORDAN -> R.string.me_jordan
    Method.TURKEY -> R.string.me_turkey
    Method.MOROCCO -> R.string.me_morocco
    Method.ALGERIA -> R.string.me_algeria
    Method.TUNISIA -> R.string.me_tunisia
    Method.SINGAPORE -> R.string.me_singapore
    Method.MALAYSIA -> R.string.me_malaysia
    Method.INDONESIA -> R.string.me_indonesia
    Method.FRANCE -> R.string.me_france
    Method.PORTUGAL -> R.string.me_portugal
    Method.RUSSIA -> R.string.me_russia
    Method.TEHRAN -> R.string.me_tehran
    Method.JAFARI -> R.string.me_jafari
}

private fun degrees(angle: Double) = ltr(angle.toBigDecimal().stripTrailingZeros().toPlainString())

@Composable
private fun anglesOf(method: Method): String = stringResource(
    R.string.tm_angles, degrees(method.fajr),
    if (method.minutes > 0) stringResource(R.string.tm_minutes, method.minutes) else degrees(method.isha) + "°",
)

/** By which method the times are calculated, how long the shadow is at Asr, and what holds where the night stays light. */
@Composable
internal fun MethodCard(settings: Settings) {
    val container = LocalContext.current.container
    var choosing by remember { mutableStateOf(false) }
    val rules = settings.rules
    fun change(edit: suspend () -> Unit) { container.scope.launch { edit() } }
    InfoCard(R.string.tm_method, R.drawable.art_sun) {
        Text(stringResource(methodLabel(rules.method)), style = MaterialTheme.typography.titleMedium)
        Text(anglesOf(rules.method), style = MaterialTheme.typography.bodySmall)
        if (settings.method == null) Text(stringResource(R.string.tm_usual), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        OutlinedButton(onClick = { choosing = true }) { Text(stringResource(R.string.change)) }
        Text(stringResource(R.string.tm_note), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.tm_asr), style = MaterialTheme.typography.titleSmall)
        Segments(AsrRule.entries, rules.asr, { stringResource(if (it == AsrRule.TWO) R.string.tm_asr_two else R.string.tm_asr_one) }) { change { container.settings.setAsr(it) } }
        Text(stringResource(R.string.tm_night), style = MaterialTheme.typography.titleSmall)
        Segments(NightRule.entries, rules.night, {
            stringResource(
                when (it) {
                    NightRule.MIDDLE -> R.string.tm_night_middle
                    NightRule.SEVENTH -> R.string.tm_night_seventh
                    NightRule.ANGLE -> R.string.tm_night_angle
                },
            )
        }) { change { container.settings.setNight(it) } }
        Text(stringResource(R.string.tm_night_note), style = MaterialTheme.typography.bodySmall)
    }
    if (!choosing) return
    fun choose(method: Method?) {
        choosing = false
        change { container.settings.setMethod(method) }
    }
    AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text(stringResource(R.string.tm_method)) },
        text = {
            LazyColumn {
                item { MethodRow(stringResource(R.string.tm_usual), null, settings.method == null) { choose(null) } }
                items(Method.entries) { method -> MethodRow(stringResource(methodLabel(method)), anglesOf(method), settings.method == method) { choose(method) } }
            }
        },
        confirmButton = { TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun MethodRow(name: String, angles: String?, chosen: Boolean, onClick: () -> Unit) = Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp)) {
    Text(name, style = MaterialTheme.typography.titleSmall, color = if (chosen) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface)
    if (angles != null) Text(angles, style = MaterialTheme.typography.bodySmall)
}

/** Any town by its name. Only what is typed here goes to the service, and only with a tap. */
@Composable
internal fun PlaceSearchCard(settings: Settings) {
    val container = LocalContext.current.container
    val known by container.places.known.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val language = when (textLanguage()) {
        TextLanguage.ARABIC -> "ar"
        TextLanguage.URDU -> "ur"
        else -> "en"
    }
    var name by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<List<FoundPlace>>(emptyList()) }
    var message by remember { mutableStateOf<Int?>(null) }
    fun search() {
        if (busy || name.isBlank()) return
        busy = true
        scope.launch {
            val answer = container.places.find(name, language)
            found = answer.orEmpty()
            message = if (answer == null) R.string.sync_offline else if (answer.isEmpty()) R.string.pl_none else null
            busy = false
        }
    }
    fun choose(place: FoundPlace) {
        container.places.remember(place)
        found = emptyList()
        name = ""
        container.scope.launch { container.settings.setPlace(place.point) }
    }
    InfoCard(R.string.pl_search, R.drawable.art_globe) {
        OutlinedTextField(
            name, { name = it.take(60) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.pl_name)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { search() }),
        )
        Button(enabled = name.isNotBlank() && !busy, onClick = ::search, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.pl_go)) }
        message?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        found.forEach { place ->
            Column(Modifier.fillMaxWidth().clickable { choose(place) }.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(place.name, style = MaterialTheme.typography.titleMedium)
                if (place.region.isNotEmpty()) Text(place.region, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (known.isNotEmpty()) OneLine(known.indexOfFirst { it.point == settings.place }.coerceAtLeast(0), count = known.size) { index ->
            val place = known[index]
            FilterChip(place.point == settings.place, { choose(place) }, { Text(place.name) })
        }
        Text(stringResource(R.string.pl_search_note), style = MaterialTheme.typography.bodySmall)
    }
}
