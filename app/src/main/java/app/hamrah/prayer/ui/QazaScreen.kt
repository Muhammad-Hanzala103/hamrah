// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.data.MissedShare
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.PrayerStatus
import app.hamrah.prayer.data.QazaDebt
import app.hamrah.prayer.data.QazaPlan
import app.hamrah.prayer.data.Settings
import java.time.LocalDate
import kotlinx.coroutines.launch

@Composable
private fun nameOf(prayer: Prayer): String = stringResource(
    when (prayer) {
        Prayer.FAJR -> R.string.prayer_fajr
        Prayer.ZUHR -> R.string.prayer_zuhr
        Prayer.ASR -> R.string.prayer_asr
        Prayer.MAGHRIB -> R.string.prayer_maghrib
        Prayer.ISHA -> R.string.prayer_isha
        else -> R.string.prayer_witr
    },
)

/** Prayers owed from the years before the app: how many, what was made up, and when it will be done at this pace. */
@Composable
fun QazaPage(owner: Person, today: LocalDate, settings: Settings) {
    val container = LocalContext.current.container
    val stored by remember(owner) { container.modules.debts(owner.id) }.collectAsStateWithLifecycle(null)
    val entries by remember(owner) { container.prayers.observeAll(owner.id) }.collectAsStateWithLifecycle(emptyList())
    val debts = (stored ?: return).sortedBy { it.prayer.ordinal }
    var asking by remember { mutableStateOf(false) }
    var changing by remember { mutableStateOf<Prayer?>(null) }
    val owed = debts.sumOf { it.owed }
    val left = debts.sumOf { it.left }
    fun made(debt: QazaDebt, count: Int) = container.scope.launch { container.modules.madeUp(owner.id, debt.prayer, count, today) }
    PageColumn {
        if (owed == 0) {
            PageCard(R.drawable.art_rug) {
                Text(stringResource(R.string.qz_intro))
                GoldButton(stringResource(R.string.qz_count), { asking = true }, Modifier.fillMaxWidth())
            }
        } else {
            HamrahCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    ProgressRing((owed - left) / owed.toFloat(), 96.dp) { Text(ltr("${(owed - left) * 100 / owed}%"), style = MaterialTheme.typography.titleMedium) }
                    Column(Modifier.weight(1f)) {
                        Text(ltr("%,d".format(left)), style = MaterialTheme.typography.displaySmall)
                        Text(stringResource(R.string.qz_left), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(stringResource(R.string.qz_done, ltr("%,d".format(owed - left)), ltr("%,d".format(owed))), style = MaterialTheme.typography.bodySmall)
                    }
                }
                val now = debts.sumOf { it.on(today) }
                Text(stringResource(R.string.qz_today, now, settings.qazaPerDay), style = MaterialTheme.typography.titleMedium)
                QazaPlan.next(debts)?.let { next ->
                    GoldButton(stringResource(R.string.qz_made, nameOf(next.prayer)), { made(next, 1) }, Modifier.fillMaxWidth())
                } ?: Text(stringResource(R.string.qz_finished), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            InfoCard(R.string.qz_each, R.drawable.art_rug) {
                debts.forEach { debt ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(nameOf(debt.prayer), style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.qz_of, ltr("%,d".format(debt.madeUp)), ltr("%,d".format(debt.owed))), style = MaterialTheme.typography.bodySmall)
                        }
                        Counter(ltr("%,d".format(debt.left))) { step -> made(debt, -step) }
                        TextButton(onClick = { changing = debt.prayer }) { Text(stringResource(R.string.change)) }
                    }
                }
                Text(stringResource(R.string.qz_minus), style = MaterialTheme.typography.bodySmall)
            }
            InfoCard(R.string.qz_plan, R.drawable.art_calendar) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.qz_per_day), Modifier.weight(1f))
                    Counter("${settings.qazaPerDay}") { step -> container.scope.launch { container.settings.setQazaPerDay(settings.qazaPerDay + step) } }
                }
                QazaPlan.end(left, settings.qazaPerDay, today)?.let { InfoRow(R.string.qz_end, LocalContext.current.formatDate(it)) }
                Text(stringResource(R.string.qz_plan_note), style = MaterialTheme.typography.bodySmall)
            }
            OutlinedButton(onClick = { asking = true }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.qz_count_again)) }
        }
        val since = entries.count { it.status == PrayerStatus.QAZA_DUE }
        if (since > 0) InfoCard(R.string.qz_since, R.drawable.art_calendar) {
            Text(stringResource(R.string.qz_since_note, since))
            val open = LocalOpen.current
            TextButton(onClick = { open(Page.CALENDAR, null) }) { Text(stringResource(R.string.calendar)) }
        }
        Text(stringResource(R.string.qz_note), style = MaterialTheme.typography.bodySmall)
    }
    if (asking) CountDialog(today, settings, { asking = false }) { counts ->
        asking = false
        container.scope.launch { container.modules.setDebts(owner.id, counts) }
    }
    changing?.let { prayer ->
        var text by remember(prayer) { mutableStateOf("${debts.firstOrNull { it.prayer == prayer }?.owed ?: 0}") }
        AlertDialog(
            onDismissRequest = { changing = null },
            title = { Text(nameOf(prayer)) },
            text = { NumberField(R.string.qz_owed, text, digits = 5) { text = it } },
            confirmButton = {
                Button(onClick = {
                    changing = null
                    container.scope.launch { container.modules.setDebts(owner.id, mapOf(prayer to (text.toIntOrNull() ?: 0))) }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { changing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

private fun shareLabel(share: MissedShare) = when (share) {
    MissedShare.NONE -> R.string.qz_none
    MissedShare.SOME -> R.string.qz_some
    MissedShare.HALF -> R.string.qz_half
    MissedShare.MOST -> R.string.qz_most
    MissedShare.ALL -> R.string.qz_all
}

/** From when until when, and about how many of each were missed. The result can be changed prayer by prayer afterwards. */
@Composable
private fun CountDialog(today: LocalDate, settings: Settings, onClose: () -> Unit, onSave: (Map<Prayer, Int>) -> Unit) {
    var from by remember { mutableStateOf<LocalDate?>(null) }
    var until by remember { mutableStateOf<LocalDate?>(today) }
    var without by remember { mutableStateOf(0) }
    val shares = remember { mutableStateMapOf(*QazaPlan.prayers.map { it to if (it == Prayer.WITR) MissedShare.NONE else MissedShare.ALL }.toTypedArray()) }
    val days = from?.let { start -> until?.let { QazaPlan.days(start, it, without) } } ?: 0
    val counts = shares.mapValues { (_, share) -> QazaPlan.missed(days, share) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.qz_count)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.qz_from_note), style = MaterialTheme.typography.bodySmall)
                DateButton(R.string.qz_from, from) { from = it }
                DateButton(R.string.qz_until, until) { until = it }
                if (settings.isWoman) {
                    Text(stringResource(R.string.qz_without_note), style = MaterialTheme.typography.bodySmall)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.qz_without), Modifier.weight(1f))
                        Counter("$without") { without = (without + it).coerceIn(0, 15) }
                    }
                }
                QazaPlan.prayers.forEach { prayer ->
                    Text(nameOf(prayer) + ": " + ltr("%,d".format(counts[prayer] ?: 0)), style = MaterialTheme.typography.titleSmall)
                    Segments(MissedShare.entries, shares.getValue(prayer), { stringResource(shareLabel(it)) }) { shares[prayer] = it }
                }
                Text(stringResource(R.string.qz_witr_note), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button(enabled = days > 0, onClick = { onSave(counts) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}
