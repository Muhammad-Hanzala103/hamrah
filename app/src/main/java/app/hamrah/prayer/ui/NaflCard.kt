// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.data.Nafl
import app.hamrah.prayer.data.NaflKind
import app.hamrah.prayer.data.RakatKind
import app.hamrah.prayer.data.Rakats
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.launch

/** How many rakats of which kind, in the order they are prayed. */
@Composable
internal fun RakatList(prayer: Prayer, date: LocalDate) = Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
    val parts = Rakats.of(prayer, date)
    parts.forEach { part ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("${part.count}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
            Text(stringResource(rakatLabel(part.kind)), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (parts.size > 1) Text(stringResource(R.string.rakat_total, parts.sumOf { it.count }), style = MaterialTheme.typography.labelLarge)
    if (prayer == Prayer.ISHA) Text(stringResource(R.string.witr_with_isha), style = MaterialTheme.typography.bodySmall)
}

@StringRes
private fun rakatLabel(kind: RakatKind) = when (kind) {
    RakatKind.SUNNAT_MUAKKADAH -> R.string.rakat_muakkadah
    RakatKind.SUNNAT_GHAIR -> R.string.rakat_ghair
    RakatKind.FARZ -> R.string.rakat_farz
    RakatKind.WAJIB -> R.string.rakat_witr
    RakatKind.NAFL -> R.string.rakat_nafl
}

@StringRes
internal fun naflLabel(kind: NaflKind) = when (kind) {
    NaflKind.SHUKR -> R.string.nafl_shukr
    NaflKind.TAWBAH -> R.string.nafl_tawbah
    NaflKind.HAJAT -> R.string.nafl_hajat
    NaflKind.ISTIKHARA -> R.string.nafl_istikhara
    NaflKind.TAHIYYATUL_WUDU -> R.string.nafl_wudu
    NaflKind.TAHIYYATUL_MASJID -> R.string.nafl_masjid
    NaflKind.TASBEEH -> R.string.nafl_tasbeeh
    NaflKind.SAFAR -> R.string.nafl_safar
    NaflKind.KUSUF -> R.string.nafl_kusuf
    NaflKind.KHUSUF -> R.string.nafl_khusuf
    NaflKind.ISTISQA -> R.string.nafl_istisqa
    NaflKind.OTHER -> R.string.nafl_other
}

/** Nafl with a reason of their own: what was prayed on [date], and one tap for each kind to add. */
@Composable
internal fun NaflLog(prayed: List<Nafl>, ownerId: String, date: LocalDate, isToday: Boolean) {
    val context = LocalContext.current
    val container = context.container
    val open = LocalOpen.current
    var adding by remember { mutableStateOf<NaflKind?>(null) }
    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.nafl_with_reason), style = MaterialTheme.typography.titleSmall)
        prayed.filter { it.date == date }.forEach { row ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatusDisc(true, 26.dp)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(naflLabel(row.kind)), style = MaterialTheme.typography.titleSmall)
                    Text(
                        stringResource(R.string.rakat_count, row.rakats) + if (isToday) " · " + context.formatTime(row.prayedAt) else "",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { container.scope.launch { container.modules.save(row.copy(deleted = true)) } }) {
                    Text(stringResource(R.string.remove))
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NaflKind.entries.forEach { kind -> AssistChip({ adding = kind }, { Text(stringResource(naflLabel(kind))) }) }
        }
    }
    adding?.let { kind ->
        var rakats by remember(kind) { mutableIntStateOf(kind.rakats) }
        AlertDialog(
            onDismissRequest = { adding = null },
            title = { Text(stringResource(naflLabel(kind))) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(context.formatDate(date))
                    Counter(stringResource(R.string.rakat_count, rakats)) { rakats = (rakats + it * 2).coerceIn(2, 100) }
                    TextButton(onClick = {
                        adding = null
                        open(Page.NAMAZ, kind.topic)
                    }) { Text(stringResource(R.string.how_prayed)) }
                }
            },
            confirmButton = {
                Button(onClick = {
                    adding = null
                    container.scope.launch {
                        val now = container.clock.instant()
                        val at = if (isToday) now else date.atTime(LocalTime.NOON).atZone(container.schedule.zone).toInstant()
                        container.modules.save(Nafl(UUID.randomUUID().toString(), ownerId, date, kind, rakats, at, now))
                    }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { adding = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** The latest days with nafl prayers. */
@Composable
internal fun NaflHistory(prayed: List<Nafl>) = InfoCard(R.string.nafl_history, R.drawable.art_lantern) {
    val context = LocalContext.current
    if (prayed.isEmpty()) Text(stringResource(R.string.nafl_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
    prayed.groupBy { it.date }.toSortedMap(reverseOrder()).entries.take(30).forEach { (date, rows) ->
        Column(Modifier.fillMaxWidth()) {
            Text(context.formatDate(date), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
            rows.forEach { InfoRow(stringResource(naflLabel(it.kind)), stringResource(R.string.rakat_count, it.rakats)) }
        }
    }
}
