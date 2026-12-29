// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.audio.Listening
import app.hamrah.prayer.audio.ReadingSpeed
import app.hamrah.prayer.container

/** The room a page leaves free at its end while the bar is there. */
internal val READING_BAR = 84.dp

internal fun speedText(speed: Float) = ltr(ReadingSpeed.text(speed) + "×")

/** Whether anything is read aloud or rests; a recitation that was only kept from last time does not count. */
@Composable
internal fun rememberReading(): Boolean {
    val container = LocalContext.current.container
    val speaking by container.speaker.speaking.collectAsStateWithLifecycle()
    val hasBegun by container.recitation.hasBegun.collectAsStateWithLifecycle()
    return hasBegun || speaking != null
}

/** Stays in reach on every page while a voice of the phone reads or a Qari recites: back, pause, on, speed and end. */
@Composable
internal fun ReadingBar(modifier: Modifier = Modifier) {
    val container = LocalContext.current.container
    val speaker = container.speaker
    val player = container.recitation
    val reading = rememberReading()
    var open by remember { mutableStateOf(false) }
    // While a speed is being chosen the bar stays, also when the text ends: otherwise the finger meets what lies below.
    if (!reading && !open) return
    val hasBegun by player.hasBegun.collectAsStateWithLifecycle()
    val place by player.state.collectAsStateWithLifecycle()
    // A text of its own is steered here even while a recitation rests behind it.
    val speaking by speaker.speaking.collectAsStateWithLifecycle()
    val recited = place?.takeIf { hasBegun && (speaking == null || speaker.isBetween) }
    val paused by speaker.paused.collectAsStateWithLifecycle()
    val progress by speaker.progress.collectAsStateWithLifecycle()
    val voiceSpeed by speaker.speed.collectAsStateWithLifecycle()
    val qariSpeed by player.speeds.collectAsStateWithLifecycle()
    val voices = remember { booleanArrayOf(false, true) }
    if (reading) {
        voices[0] = recited != null && player.listening.arabic
        voices[1] = recited == null || player.listening != Listening.ARABIC
    }
    val byVoice = recited == null || recited.track.isSpoken
    val runs = if (recited != null) recited.playing || recited.loading else !paused
    val shape = MaterialTheme.shapes.medium

    Column(
        modifier.padding(horizontal = 10.dp, vertical = 6.dp).fillMaxWidth().shadow(10.dp, shape)
            .background(MaterialTheme.colorScheme.surface, shape).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
    ) {
        AnimatedVisibility(open) {
            Column(Modifier.padding(end = 10.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (voices[0]) QariSpeed()
                if (voices[1]) VoiceSpeed()
            }
        }
        if (!reading) TextButton({ open = false }, Modifier.align(Alignment.End)) { Text(stringResource(R.string.done)) }
        else Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        recited == null -> stringResource(R.string.reading_aloud)
                        recited.track.isBismillah -> stringResource(R.string.bismillah)
                        else -> ayahLabel(recited.track.surah, recited.track.ayah)
                    },
                    style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    when {
                        recited?.failed == true -> stringResource(R.string.recite_failed)
                        byVoice && progress.second > 0 -> stringResource(R.string.reading_sentence, progress.first, progress.second)
                        recited != null && !byVoice -> player.reciter.label
                        else -> stringResource(R.string.loading)
                    },
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            BarButton(Glyphs.Back, if (recited != null) R.string.recite_previous else R.string.reading_back) { if (recited != null) player.previous() else speaker.step(-1) }
            BarButton(if (runs) Glyphs.Pause else Glyphs.Play, if (runs) R.string.pause else R.string.play, 28) {
                when {
                    recited != null -> if (runs) player.pause() else player.resume()
                    runs -> speaker.pause()
                    else -> speaker.resume()
                }
            }
            BarButton(Glyphs.Forward, if (recited != null) R.string.recite_next else R.string.reading_on) { if (recited != null) player.next() else speaker.step(1) }
            val speedName = stringResource(R.string.recite_speed)
            TextButton({ open = !open }, Modifier.semantics { contentDescription = speedName }) {
                Text(speedText(if (byVoice) voiceSpeed else qariSpeed), style = MaterialTheme.typography.labelLarge)
            }
            // A recitation keeps its place, to go on with it another time.
            BarButton(Glyphs.Close, R.string.stop_listening, 20) {
                open = false
                if (recited != null) player.rest() else speaker.stop()
            }
        }
    }
}

@Composable
private fun BarButton(icon: androidx.compose.ui.graphics.vector.ImageVector, @StringRes label: Int, size: Int = 22, onClick: () -> Unit) =
    IconButton(onClick, Modifier.size(42.dp)) { Icon(icon, stringResource(label), Modifier.size(size.dp), tint = MaterialTheme.colorScheme.secondary) }

/** For every text that a voice of the phone reads: translations, tafsir, hadith, duas, lessons and Rafiq. */
@Composable
internal fun VoiceSpeed() {
    val speaker = LocalContext.current.container.speaker
    val speed by speaker.speed.collectAsStateWithLifecycle()
    SpeedChoice(R.string.speed_voice, speed, speaker::setSpeed)
}

@Composable
internal fun QariSpeed() {
    val player = LocalContext.current.container.recitation
    val speed by player.speeds.collectAsStateWithLifecycle()
    SpeedChoice(R.string.speed_qari, speed) { player.speed = it }
}

@Composable
internal fun SpeedDialog(onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text(stringResource(R.string.recite_speed)) },
    text = {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            QariSpeed()
            VoiceSpeed()
            Text(stringResource(R.string.speed_note), style = MaterialTheme.typography.bodySmall)
        }
    },
    confirmButton = { TextButton(onClose) { Text(stringResource(R.string.done)) } },
)

/** A slider, single steps beside it, and the usual speeds below. It takes effect when the finger is lifted. */
@Composable
private fun SpeedChoice(@StringRes label: Int, speed: Float, onPick: (Float) -> Unit) {
    var shown by remember { mutableFloatStateOf(speed) }
    LaunchedEffect(speed) { shown = speed }
    val name = stringResource(label)
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(speedText(shown), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            StepButton("−", R.string.speed_slower, speed > ReadingSpeed.SLOWEST) { onPick(speed - ReadingSpeed.STEP) }
            Slider(
                shown, { shown = ReadingSpeed.fit(it) }, Modifier.weight(1f).semantics { contentDescription = name },
                valueRange = ReadingSpeed.SLOWEST..ReadingSpeed.FASTEST, onValueChangeFinished = { onPick(shown) },
            )
            StepButton("+", R.string.speed_faster, speed < ReadingSpeed.FASTEST) { onPick(speed + ReadingSpeed.STEP) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ReadingSpeed.USUAL.forEach { FilterChip(it == speed, { onPick(it) }, { Text(speedText(it)) }) }
        }
    }
}

@Composable
private fun StepButton(sign: String, @StringRes label: Int, enabled: Boolean, onClick: () -> Unit) {
    val name = stringResource(label)
    TextButton(onClick, Modifier.heightIn(min = 44.dp).semantics { contentDescription = name }, enabled = enabled) {
        Text(sign, style = MaterialTheme.typography.titleLarge)
    }
}
