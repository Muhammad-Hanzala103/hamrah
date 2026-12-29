// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.audio.Spoken
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Ayah
import app.hamrah.prayer.data.FetchProblem
import app.hamrah.prayer.data.ReadingText
import app.hamrah.prayer.data.TafsirText
import app.hamrah.prayer.data.TextLanguage
import app.hamrah.prayer.data.TextTerms
import app.hamrah.prayer.data.UrduRoman
import kotlinx.coroutines.launch

/** The translation as a voice reads it: the numbers of footnotes are for the eye only, and so are Latin letters. */
internal fun Ayah.saidTranslation(reader: TextLanguage) = Spoken(translation.replace(FOOTNOTE, ""), language.voice, meaning(reader))

private val FOOTNOTE = Regex("\\s*[\\[(]\\d{1,3}[\\])]")

/** Writes Urdu for a reader of Roman Urdu; null for everybody else and until the list of words is read. */
@Composable
internal fun rememberUrduRoman(): UrduRoman? {
    val library = LocalContext.current.container.library
    val language = textLanguage()
    return produceState<UrduRoman?>(null, language) { value = if (language == TextLanguage.ROMAN) library.urduRoman() else null }.value
}

/** Nothing until the reader has chosen a translation. */
@Composable
internal fun TranslationText(ayah: Ayah, modifier: Modifier = Modifier.fillMaxWidth()) {
    if (ayah.translation.isEmpty()) return
    val language = textLanguage()
    val meaning = remember(ayah, language) { ayah.meaning(language) }
    val style = if (ayah.language == TextLanguage.URDU && language != TextLanguage.ROMAN) UrduStyle else MaterialTheme.typography.bodyLarge
    HeardText(meaning, modifier, style = style)
    if (ayah.notes.isNotEmpty()) Text(ayah.notes, modifier, style = MaterialTheme.typography.bodySmall.of(ayah.notes), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Reads the translation of one verse; without a translation there is no button. */
@Composable
internal fun ListenTranslation(ayah: Ayah) {
    val language = textLanguage()
    if (ayah.translation.isNotEmpty()) ListenButton("ayah-${ayah.surah}:${ayah.number}") { listOf(ayah.saidTranslation(language)) }
}

@Composable
internal fun ReadingText.localTitle() = if (textLanguage() == TextLanguage.URDU || textLanguage() == TextLanguage.ARABIC) titleUrdu else ltr(title)

/** The line above the text: which translation and script are shown. A tap opens the choice. */
@Composable
internal fun ReadingTextsChip() {
    val texts = LocalContext.current.container.quranTexts
    val state by texts.state.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    FilterChip(state.translation != null, { open = true }, {
        Text(state.translation?.localTitle() ?: stringResource(R.string.texts_choose), maxLines = 1)
    })
    if (open) ReadingTextsDialog { open = false }
}

/** On the first page of the Quran, as long as no translation was chosen. */
@Composable
internal fun ReadingTextsCard() {
    val container = LocalContext.current.container
    val state by container.quranTexts.state.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    InfoCard(R.string.texts_title, R.drawable.art_quran) {
        Text(state.translation?.let { it.localTitle() + "\n" + ltr(it.holder) } ?: stringResource(R.string.texts_none))
        TextButton({ open = true }) { Text(stringResource(if (state.translation == null) R.string.texts_choose else R.string.texts_change)) }
    }
    if (open) ReadingTextsDialog { open = false }
}

@Composable
private fun ReadingTextsDialog(onClose: () -> Unit) {
    val container = LocalContext.current.container
    val texts = container.quranTexts
    val state by texts.state.collectAsStateWithLifecycle()
    val tafsir by container.tafsir.text.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    // A download goes on when the dialog is closed.
    fun choose(text: ReadingText) = container.scope.launch { texts.choose(text) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.texts_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.texts_note), style = MaterialTheme.typography.bodySmall)
                state.loading?.let { text ->
                    Text(stringResource(R.string.texts_loading, text.localTitle(), state.percent))
                    LinearProgressIndicator({ state.percent / 100f }, Modifier.fillMaxWidth())
                }
                state.problem?.let {
                    Text(stringResource(if (it == FetchProblem.FULL) R.string.tafsir_full else R.string.texts_offline), color = MaterialTheme.colorScheme.error)
                }
                val idle = state.loading == null
                Head(R.string.texts_translation)
                Choice(state.translation == null, idle, stringResource(R.string.texts_none)) { texts.without(script = false) }
                ReadingText.translationsFor(textLanguage()).forEach { text ->
                    Choice(state.translation == text, idle, text.localTitle(), text, texts.versionOf(text)) { choose(text) }
                }
                Head(R.string.texts_script)
                Choice(state.script == null, idle, stringResource(R.string.texts_uthmani)) { texts.without(script = true) }
                Choice(state.script != null, idle, ReadingText.INDOPAK.localTitle(), ReadingText.INDOPAK) { choose(ReadingText.INDOPAK) }
                Head(R.string.texts_tafsir)
                TafsirText.entries.forEach { text ->
                    Choice(tafsir == text, true, text.title, note = ltr(text.holder)) { scope.launch { container.tafsir.choose(text) } }
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text(stringResource(android.R.string.ok)) } },
    )
}

@Composable
private fun Head(label: Int) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    Text(stringResource(label), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

/** With whose work it is and what its source asks for; a tap on that opens the source. */
@Composable
private fun Choice(chosen: Boolean, enabled: Boolean, title: String, text: ReadingText? = null, version: String = "", note: String? = null, onChoose: () -> Unit) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        RadioButton(chosen, onChoose, enabled = enabled)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium.of(title))
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall)
            if (text != null) {
                Text(ltr(listOf(text.holder, version).filter(String::isNotEmpty).joinToString(" · ")), style = MaterialTheme.typography.bodySmall)
                if (!text.isInApp) Text(stringResource(R.string.texts_fetched), style = MaterialTheme.typography.bodySmall)
                TextButton({ context.tryStart(Intent(Intent.ACTION_VIEW, text.link.toUri())) }) {
                    Text(
                        stringResource(
                            when (text.terms) {
                                TextTerms.FREE -> R.string.right_free
                                TextTerms.NOT_FOR_EARNING -> R.string.right_private
                                TextTerms.UNCHANGED -> R.string.right_unchanged
                            },
                        ),
                        style = MaterialTheme.typography.labelMedium, textDecoration = TextDecoration.Underline,
                    )
                }
            }
        }
    }
}
