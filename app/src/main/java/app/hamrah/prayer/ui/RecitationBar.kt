// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.audio.Listening
import app.hamrah.prayer.audio.Reciter
import app.hamrah.prayer.container
import app.hamrah.prayer.data.AyahRef

/** Asks once before anything is fetched from the source, then does what was tapped. */
@Composable
internal fun rememberRecitationGate(): ((() -> Unit) -> Unit) {
    val player = LocalContext.current.container.recitation
    var waiting by remember { mutableStateOf<(() -> Unit)?>(null) }
    waiting?.let { action ->
        AlertDialog(
            onDismissRequest = { waiting = null },
            title = { Text(stringResource(R.string.recite_ask_title)) },
            text = { Text(stringResource(R.string.recite_ask)) },
            confirmButton = {
                Button(onClick = {
                    player.isAllowed = true
                    waiting = null
                    action()
                }) { Text(stringResource(R.string.perm_allow)) }
            },
            dismissButton = { TextButton(onClick = { waiting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    return { action -> if (player.isAllowed) action() else waiting = action }
}

/** The whole surah: play, pause, seek, single steps, reciter and keeping it on the phone. */
@Composable
internal fun RecitationBar(surah: Int, from: Int, own: Boolean = true) {
    val player = LocalContext.current.container.recitation
    val state by player.state.collectAsStateWithLifecycle()
    val gate = rememberRecitationGate()
    var reciter by remember { mutableStateOf(player.reciter) }
    val playback = state?.takeIf { it.track.surah == surah }

    HamrahCard(padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.recite_surah), style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        playback == null -> reciter.label
                        playback.failed -> stringResource(R.string.recite_failed)
                        playback.track.isBismillah -> stringResource(R.string.bismillah)
                        else -> ayahLabel(surah, playback.track.ayah)
                    },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (playback != null) IconButton(player::previous) { Icon(Glyphs.Back, stringResource(R.string.recite_previous)) }
            when {
                playback?.loading == true -> CircularProgressIndicator()
                playback?.playing == true -> RoundIconButton(Glyphs.Pause, stringResource(R.string.pause), player::pause)
                else -> RoundIconButton(Glyphs.Play, stringResource(R.string.play), {
                    gate { if (playback != null) player.resume() else player.playSurah(surah, from) }
                })
            }
            if (playback != null) IconButton(player::next) { Icon(Glyphs.Forward, stringResource(R.string.recite_next)) }
        }
        if (playback != null && playback.lengthMillis > 0) PlaceSlider(playback.lengthMillis)
        var listening by remember { mutableStateOf(player.listening) }
        OneLine(listening.ordinal, count = Listening.entries.size) { index ->
            val choice = Listening.entries[index]
            FilterChip(choice == listening, {
                player.listening = choice
                listening = choice
            }, {
                Text(
                    stringResource(
                        when (choice) {
                            Listening.ARABIC -> R.string.hear_arabic
                            Listening.TAFSIR -> R.string.hear_tafsir
                            Listening.TRANSLATION -> R.string.hear_translation
                            Listening.BOTH -> R.string.hear_both
                            Listening.ARABIC_TAFSIR -> R.string.hear_arabic_tafsir
                            Listening.ALL -> R.string.hear_all
                        },
                    ),
                    maxLines = 1,
                )
            })
        }
        if (playback?.withoutTafsir == true) Text(stringResource(R.string.tafsir_offline), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        Segments(Reciter.entries, reciter, { it.label.substringAfterLast(' ') }) {
            player.reciter = it
            reciter = it
        }
        val speed by player.speeds.collectAsStateWithLifecycle()
        val voiceSpeed by LocalContext.current.container.speaker.speed.collectAsStateWithLifecycle()
        var choosing by remember { mutableStateOf(false) }
        if (choosing) SpeedDialog { choosing = false }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton(onClick = { choosing = true }) {
                val shown = when {
                    listening == Listening.ARABIC -> speedText(speed)
                    !listening.arabic -> speedText(voiceSpeed)
                    else -> if (speed == voiceSpeed) speedText(speed) else speedText(speed) + " · " + speedText(voiceSpeed)
                }
                Text(stringResource(R.string.recite_speed) + " " + shown)
            }
            if (playback != null) {
                TextButton(onClick = player::again) { Text(stringResource(R.string.recite_verse_again)) }
                TextButton(onClick = { gate { player.playSurah(surah) } }) { Text(stringResource(R.string.recite_again)) }
                TextButton(onClick = player::stop) { Text(stringResource(R.string.stop_listening)) }
            }
        }
        SurahDownload(reciter, surah, gate)
        if (own) OwnRecitation(surah)
        val track = playback?.takeIf { it.playing && !it.track.isSpoken }?.track
        val exact by produceState(true, track) { value = track == null || player.wordsOf(track) != null }
        if (!exact) Text(stringResource(R.string.recite_whole_marked), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.recite_source), style = MaterialTheme.typography.bodySmall)
    }
}

/** Reads the running place by itself, so that nothing else is drawn again with it. */
@Composable
private fun PlaceSlider(length: Int) {
    val player = LocalContext.current.container.recitation
    val position by player.position.collectAsStateWithLifecycle()
    val name = stringResource(R.string.recite_place)
    Slider(
        position.toFloat().coerceIn(0f, length.toFloat()), { player.seekTo(it.toInt()) },
        Modifier.fillMaxWidth().semantics { contentDescription = name }, valueRange = 0f..length.toFloat(),
    )
}

/** One verse; the button is a pause button while this verse is heard. */
@Composable
internal fun ReciteButton(ref: AyahRef, gate: (() -> Unit) -> Unit) {
    val player = LocalContext.current.container.recitation
    val state by player.state.collectAsStateWithLifecycle()
    val active = state?.playing == true && state?.track?.let { !it.isBismillah && it.surah == ref.surah && it.ayah == ref.ayah } == true
    IconButton(onClick = { if (active) player.pause() else gate { player.playAyah(ref) } }) {
        Icon(
            if (active) Glyphs.Pause else Glyphs.Play, stringResource(if (active) R.string.pause else R.string.recite_ayah),
            tint = MaterialTheme.colorScheme.secondary,
        )
    }
}