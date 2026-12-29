// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Bmi
import app.hamrah.prayer.data.Height
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.Profile
import app.hamrah.prayer.data.Weight
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.launch

/** Height in centimetres or in feet and inches. Changing the unit changes nothing that is stored. */
@Composable
internal fun HeightFields(profile: Profile, onChange: ((Profile) -> Profile) -> Unit) {
    var wrong by remember { mutableStateOf(false) }
    Text(stringResource(R.string.height), style = MaterialTheme.typography.titleSmall)
    Segments(listOf(false, true), profile.feet, { stringResource(if (it) R.string.unit_feet else R.string.unit_cm) }) { feet ->
        onChange { it.copy(feet = feet) }
    }
    if (profile.feet) {
        val stored = profile.heightCm.takeIf { it > 0 }?.let(Height::toFeet)
        var feet by remember { mutableStateOf(stored?.first?.toString().orEmpty()) }
        var inches by remember { mutableStateOf(stored?.second?.toString().orEmpty()) }
        fun save() {
            if (feet.isEmpty() && inches.isEmpty()) {
                wrong = false
                onChange { it.copy(heightCm = 0) }
                return
            }
            val cm = Height.toCm(feet.toIntOrNull() ?: 0, inches.toIntOrNull() ?: 0)
            wrong = cm == null
            if (cm != null) onChange { it.copy(heightCm = cm) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(R.string.feet, feet, Modifier.weight(1f), digits = 1) { feet = it; save() }
            NumberField(R.string.inches, inches, Modifier.weight(1f), digits = 2) { inches = it; save() }
        }
    } else {
        var cm by remember { mutableStateOf(profile.heightCm.takeIf { it > 0 }?.toString().orEmpty()) }
        NumberField(R.string.height_cm, cm) { text ->
            cm = text
            val value = text.toIntOrNull()
            wrong = text.isNotEmpty() && value !in Height.RANGE
            if (!wrong) onChange { it.copy(heightCm = value ?: 0) }
        }
    }
    if (wrong) Text(stringResource(R.string.height_wrong), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}

/** Every weight with its day: add, correct, delete and take the deletion back. */
@Composable
internal fun WeightCard(owner: Person, today: LocalDate, heightCm: Int) {
    val context = LocalContext.current
    val container = context.container
    val days by remember(owner) { container.modules.health(owner.id) }.collectAsStateWithLifecycle(emptyList())
    val entries = days.filter { it.weightGrams > 0 }.sortedByDescending { it.date }
    var date by remember { mutableStateOf(today) }
    var text by remember { mutableStateOf("") }
    var removed by remember { mutableStateOf<Pair<LocalDate, Int>?>(null) }
    var all by remember { mutableStateOf(false) }
    fun save(day: LocalDate, grams: Int) {
        container.scope.launch { container.modules.updateHealth(owner.id, day) { it.copy(weightGrams = grams) } }
    }
    InfoCard(R.string.weight_title, R.drawable.art_heart) {
        val last = entries.firstOrNull()
        if (last == null) {
            Text(stringResource(R.string.weight_none))
        } else {
            Text(stringResource(R.string.kg_value, Weight.show(last.weightGrams)), style = MaterialTheme.typography.headlineMedium)
            val shown = entries.take(30).reversed()
            LineChart(
                shown.map { it.weightGrams / 1000.0 },
                shown.joinToString(". ") { context.formatDate(it.date) + ": " + Weight.show(it.weightGrams) },
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                text, { typed -> text = typed.filter { it.isDigit() || it in ".," }.take(6) }, Modifier.weight(1f),
                label = { Text(stringResource(R.string.weight_kg)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), isError = text.isNotEmpty() && Weight.parse(text) == null,
            )
            FilledTonalButton(enabled = Weight.parse(text) != null, onClick = {
                Weight.parse(text)?.let { save(date, it) }
                text = ""
                date = today
            }) { Text(stringResource(R.string.save)) }
        }
        DateButton(R.string.day, date) { if (it <= today) date = it }
        removed?.let { (day, grams) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.removed_entry), Modifier.weight(1f))
                TextButton(onClick = { save(day, grams); removed = null }) { Text(stringResource(R.string.undo)) }
            }
        }
        Column(Modifier.fillMaxWidth()) {
            entries.take(if (all) entries.size else 3).forEach { entry ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.kg_value, Weight.show(entry.weightGrams)), style = MaterialTheme.typography.titleSmall)
                        Text(
                            context.formatDate(entry.date), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { date = entry.date; text = Weight.show(entry.weightGrams) }) { Text(stringResource(R.string.cy_edit)) }
                    TextButton(onClick = { removed = entry.date to entry.weightGrams; save(entry.date, 0) }) { Text(stringResource(R.string.remove)) }
                }
            }
        }
        if (entries.size > 3) TextButton(onClick = { all = !all }) { Text(if (all) stringResource(R.string.hide) else stringResource(R.string.show_all, entries.size)) }
        BmiText(last?.weightGrams ?: 0, heightCm)
    }
}

@Composable
private fun BmiText(weightGrams: Int, heightCm: Int) {
    val bmi = Bmi.of(weightGrams, heightCm)
    if (bmi == null) {
        Text(stringResource(R.string.bmi_needs), style = MaterialTheme.typography.bodySmall)
        return
    }
    InfoRow(R.string.bmi, ltr("%.1f".format(Locale.ENGLISH, bmi)))
    Text(
        stringResource(
            when {
                bmi < 18.5 -> R.string.bmi_low
                bmi < 25 -> R.string.bmi_fine
                bmi < 30 -> R.string.bmi_high
                else -> R.string.bmi_very_high
            },
        ),
        color = MaterialTheme.colorScheme.secondary,
    )
    Text(stringResource(R.string.bmi_note), style = MaterialTheme.typography.bodySmall)
}