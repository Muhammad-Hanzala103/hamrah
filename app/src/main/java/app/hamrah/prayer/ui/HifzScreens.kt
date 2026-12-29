// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Ayah
import app.hamrah.prayer.data.AyahRef
import app.hamrah.prayer.data.Hifz
import app.hamrah.prayer.data.HifzGrade
import app.hamrah.prayer.data.HifzPart
import app.hamrah.prayer.data.Person
import java.time.LocalDate
import kotlinx.coroutines.launch

@Composable
private fun HifzPart.label() = surahName(surah) + " " + ltr(if (fromAyah == toAyah) "$fromAyah" else "$fromAyah–$toAyah")

/** Learning the Quran by heart: what is to be recited today, and everything learned so far. */
@Composable
fun HifzPage(owner: Person, today: LocalDate) {
    val container = LocalContext.current.container
    val stored by remember(owner) { container.modules.hifz(owner.id) }.collectAsStateWithLifecycle(null)
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    val parts = stored ?: return
    val due = Hifz.due(parts, today)
    parts.firstOrNull { it.id == open }?.let { part ->
        BackHandler { open = null }
        HifzReview(part) { grade ->
            container.scope.launch { container.modules.reviewed(part, grade, today) }
            // On to the next one that waits.
            open = due.firstOrNull { it.id != part.id }?.id
        }
        return
    }
    ScreenList {
        item {
            HamrahCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Art(R.drawable.art_quran, 96.dp)
                    Column(Modifier.weight(1f)) {
                        Text("${due.size}", style = MaterialTheme.typography.displaySmall)
                        Text(stringResource(if (parts.isEmpty()) R.string.hz_intro else R.string.hz_due), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (due.isNotEmpty()) GoldButton(stringResource(R.string.hz_begin), { open = due.first().id }, Modifier.fillMaxWidth())
                else if (parts.isNotEmpty()) Text(stringResource(R.string.hz_nothing_due), style = MaterialTheme.typography.titleSmall)
                OutlinedButton(onClick = { adding = true }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.hz_add)) }
            }
        }
        if (parts.isNotEmpty()) item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Stat(Hifz.verses(parts), R.string.hz_verses, Modifier.weight(1f))
                Stat(parts.count(Hifz::isFirm), R.string.hz_firm, Modifier.weight(1f))
                Stat(Hifz.recitedOn(parts, today), R.string.hz_today, Modifier.weight(1f))
            }
        }
        if (parts.isNotEmpty()) item { SectionTitle(stringResource(R.string.hz_all)) }
        items(parts.sortedWith(compareBy({ it.surah }, { it.fromAyah })), key = { it.id }) { part ->
            HamrahCard(onClick = { open = part.id }, padding = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(part.label(), style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (part.dueOn <= today) stringResource(R.string.hz_is_due) else stringResource(R.string.hz_next, LocalContext.current.formatDate(part.dueOn)),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (part.dueOn <= today) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { container.scope.launch { container.modules.remove(part) } }) { Text(stringResource(R.string.remove)) }
                }
            }
        }
        item { Text(stringResource(R.string.hz_note), style = MaterialTheme.typography.bodySmall) }
    }
    if (adding) AddDialog({ adding = false }) { surah, from, to, size ->
        adding = false
        container.scope.launch { container.modules.addHifz(owner.id, surah, Hifz.pieces(from, to, size), today) }
    }
}

/** One part: recite from memory first, then look. A tap uncovers a verse. */
@Composable
private fun HifzReview(part: HifzPart, onGrade: (HifzGrade) -> Unit) {
    val container = LocalContext.current.container
    val texts by container.quranTexts.state.collectAsStateWithLifecycle()
    val verses by produceState<List<Ayah>?>(null, part.surah, texts.chosen) { value = container.library.surah(part.surah) }
    val shown = remember(part.id, part.reviews) { mutableStateSetOf<Int>() }
    val gate = rememberRecitationGate()
    val mine = verses?.filter { it.number in part.fromAyah..part.toAyah } ?: return
    ScreenList {
        item(key = "head") {
            HamrahCard {
                Text(part.label(), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.hz_how), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { if (shown.size == mine.size) shown.clear() else shown.addAll(mine.map { it.number }) }) {
                    Text(stringResource(if (shown.size == mine.size) R.string.hz_cover else R.string.hz_uncover))
                }
            }
        }
        items(mine, key = { it.number }) { ayah ->
            HamrahCard(padding = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(ayahLabel(ayah.surah, ayah.number), Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
                    ReciteButton(AyahRef(ayah.surah, ayah.number), gate)
                }
                if (ayah.number in shown) VerseText(ayah)
                else Text(
                    stringResource(R.string.hz_tap), Modifier.fillMaxWidth().clickable { shown.add(ayah.number) }.padding(vertical = 14.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item(key = "own") { HamrahCard { OwnRecitation(part.surah) } }
        item(key = "grade") {
            HamrahCard {
                Text(stringResource(R.string.hz_went), style = MaterialTheme.typography.titleMedium)
                GoldButton(stringResource(R.string.hz_well), { onGrade(HifzGrade.WELL) }, Modifier.fillMaxWidth())
                OutlinedButton(onClick = { onGrade(HifzGrade.MISTAKES) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.hz_mistakes)) }
                OutlinedButton(onClick = { onGrade(HifzGrade.FORGOTTEN) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.hz_forgotten)) }
            }
        }
    }
}

@Composable
private fun AddDialog(onClose: () -> Unit, onAdd: (surah: Int, from: Int, to: Int, size: Int) -> Unit) {
    val container = LocalContext.current.container
    var surah by rememberSaveable { mutableStateOf<Int?>(null) }
    var from by rememberSaveable { mutableStateOf("1") }
    var to by rememberSaveable { mutableStateOf("") }
    var size by rememberSaveable { mutableStateOf(3) }
    val length by produceState(0, surah) {
        value = 0
        surah?.let {
            value = container.library.surah(it).size
            from = "1"
            to = "$value"
        }
    }
    val first = from.toIntOrNull() ?: 0
    val last = to.toIntOrNull() ?: 0
    val fits = length > 0 && first in 1..length && last in first..length
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.hz_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SurahChoice(surah, withNone = false) { surah = it }
                if (length > 0) {
                    Text(stringResource(R.string.hz_length, length), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumberField(R.string.hz_from, from, Modifier.weight(1f), digits = 3) { from = it }
                        NumberField(R.string.hz_to, to, Modifier.weight(1f), digits = 3) { to = it }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.hz_size), Modifier.weight(1f))
                        Counter("$size") { size = (size + it).coerceIn(1, 20) }
                    }
                    if (fits) Text(stringResource(R.string.hz_pieces, Hifz.pieces(first, last, size).size), style = MaterialTheme.typography.titleSmall)
                }
            }
        },
        confirmButton = { Button(enabled = fits, onClick = { surah?.let { onAdd(it, first, last, size) } }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}
