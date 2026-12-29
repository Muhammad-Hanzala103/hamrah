// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.audio.Spoken
import app.hamrah.prayer.audio.Voice
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Ayah
import app.hamrah.prayer.data.Explained
import app.hamrah.prayer.data.FetchException
import app.hamrah.prayer.data.FetchProblem
import app.hamrah.prayer.data.Tafsir

/** Opened for every verse, a long explanation shows its beginning first. */
private const val BEGINNING = 700

/** Shows the explanation under every verse; without it each verse has its own button. */
@Composable
internal fun TafsirSwitch() {
    val tafsir = LocalContext.current.container.tafsir
    val on by tafsir.everywhere.collectAsStateWithLifecycle()
    FilterChip(on, { tafsir.setEverywhere(!on) }, { Text(stringResource(R.string.tafsir_everywhere)) })
}

/**
 * The explanation of [ayah], closed at first. Verses that are explained together have it under the first
 * of them; the others open the same text.
 */
@Composable
internal fun TafsirPart(ayah: Ayah) {
    val container = LocalContext.current.container
    val everywhere by container.tafsir.everywhere.collectAsStateWithLifecycle()
    // Null follows the switch for all verses.
    var own by rememberSaveable(ayah.surah, ayah.number, everywhere) { mutableStateOf<Boolean?>(null) }
    var whole by rememberSaveable(ayah.surah, ayah.number) { mutableStateOf(false) }
    val source by container.tafsir.text.collectAsStateWithLifecycle()
    var found by remember(ayah.surah, ayah.number, source) { mutableStateOf<Explained?>(null) }
    var problem by remember(ayah.surah, ayah.number) { mutableStateOf<FetchProblem?>(null) }
    var tries by remember(ayah.surah, ayah.number) { mutableIntStateOf(0) }
    // While it is read aloud it is open in full, so that every word can be followed.
    val speaking by container.speaker.speaking.collectAsStateWithLifecycle()
    val playback by container.recitation.state.collectAsStateWithLifecycle()
    val key = "tafsir-${ayah.surah}:${ayah.number}"
    val said = speaking == key || playback?.takeIf { it.playing }?.track?.let { it.isTafsir && it.surah == ayah.surah && it.ayah == ayah.number } == true
    val open = said || (own ?: everywhere)
    LaunchedEffect(open, ayah.surah, ayah.number, source, tries) {
        if (!open || found != null) return@LaunchedEffect
        problem = null
        try {
            val all = container.tafsir.surah(ayah.surah, container.library.surah(ayah.surah).size)
            found = all.firstOrNull { ayah.number in it.first..it.last } ?: Explained(ayah.number, ayah.number, "")
        } catch (failed: FetchException) {
            problem = failed.problem
        }
    }
    Column(Modifier.fillMaxWidth().animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = {
                own = !open
                whole = !open
            }) {
                Text(stringResource(if (open) R.string.tafsir_hide else R.string.tafsir_show))
                Icon(Glyphs.Forward, null, Modifier.size(22.dp, 12.dp).rotate(if (open == isRtl()) 90f else -90f))
            }
            if (open) found?.takeIf { it.text.isNotEmpty() }?.let { part ->
                Text(
                    if (part.first == part.last) "" else stringResource(R.string.tafsir_together, ltr("${part.first}–${part.last}")),
                    Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                )
                ListenButton(key) { Tafsir.paragraphs(part.text).map { Spoken(it, Voice.ARABIC) } }
            }
        }
        if (!open) return@Column
        val part = found
        when {
            problem != null -> {
                Text(stringResource(if (problem == FetchProblem.FULL) R.string.tafsir_full else R.string.tafsir_offline), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { tries++ }) { Text(stringResource(R.string.rafiq_retry)) }
            }
            part == null -> Text(stringResource(R.string.loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
            part.text.isEmpty() -> Text(stringResource(R.string.tafsir_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Under every verse the same long text would stand again and again.
            !whole && !said && part.first != ayah.number -> TextButton(onClick = { whole = true }) { Text(stringResource(R.string.tafsir_above, part.first)) }
            else -> Explanation(part.text, whole || said) { whole = true }
        }
    }
}

@Composable
private fun Explanation(text: String, whole: Boolean, onWhole: () -> Unit) {
    val paragraphs = remember(text) { Tafsir.paragraphs(text) }
    val style = ArabicTextStyle.copy(textAlign = TextAlign.Start)
    val shown = if (whole || text.length <= BEGINNING * 3 / 2) paragraphs else {
        var sum = 0
        paragraphs.takeWhile { part -> (sum < BEGINNING).also { sum += part.length } }
    }
    shown.forEach { HeardText(it, Modifier.fillMaxWidth(), style = style) }
    if (shown.size < paragraphs.size) TextButton(onClick = onWhole) { Text(stringResource(R.string.tafsir_more)) }
    val source by LocalContext.current.container.tafsir.text.collectAsStateWithLifecycle()
    Text(source.title + "\n" + ltr(source.holder), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
