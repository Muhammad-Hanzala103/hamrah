// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.audio.AudioDraft
import app.hamrah.prayer.audio.AudioPlayer
import app.hamrah.prayer.audio.RecitationRecorder
import app.hamrah.prayer.container
import app.hamrah.prayer.data.GiftFile
import app.hamrah.prayer.data.Reward
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PICTURE_PIXELS = 1080

/** Pictures are seen and voices heard here; everything else opens in an app of the phone. */
@Composable
internal fun GiftFiles(files: List<GiftFile>, onRemove: ((GiftFile) -> Unit)?) {
    val context = LocalContext.current
    val repository = context.container.modules
    val player = remember { AudioPlayer(context.applicationContext) }
    val playing by player.state.collectAsStateWithLifecycle()
    LaunchedEffect(playing.playing) {
        while (playing.playing) {
            player.updatePosition()
            delay(500)
        }
    }
    DisposableEffect(Unit) { onDispose { player.stop() } }
    files.forEach { file ->
        val stored = repository.fileOf(file.id)
        val here by produceState(false, file) {
            // A large file can arrive some time after the letter.
            while (true) {
                value = withContext(Dispatchers.IO) { stored.exists() }
                if (value) break
                delay(3_000)
            }
        }
        if (here && file.mimeType.startsWith("image/")) GiftPicture(stored, file.name) { context.openGiftFile(file) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { context.openGiftFile(file) }, Modifier.weight(1f), enabled = here) { Text(file.name) }
            if (onRemove != null) TextButton(onClick = { onRemove(file) }) { Text(stringResource(R.string.remove)) }
        }
        if (!here) Text(stringResource(R.string.gift_file_coming), style = MaterialTheme.typography.bodySmall)
        if (here && file.mimeType.startsWith("audio/")) PlayRow(file.id, stored, player, playing)
    }
}

@Composable
private fun GiftPicture(file: File, name: String, onOpen: () -> Unit) {
    val picture by produceState<ImageBitmap?>(null, file) {
        value = withContext(Dispatchers.IO) {
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, size)
            var step = 1
            while (maxOf(size.outWidth, size.outHeight) / (step * 2) >= PICTURE_PIXELS) step *= 2
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = step })?.asImageBitmap()
        }
    }
    picture?.let {
        Image(
            it, name, Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(MaterialTheme.shapes.medium).clickable(onClick = onOpen),
            contentScale = ContentScale.Fit,
        )
    }
}

/** Records straight into the gift. The microphone is open only while this shows the running time. */
@Composable
internal fun GiftVoiceNote(giftId: String) {
    val context = LocalContext.current
    val container = context.container
    val draft = remember { AudioDraft(context.applicationContext, "gift") }
    val recorder = remember { RecitationRecorder(context.applicationContext, draft) }
    var recording by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }
    val title = stringResource(R.string.gift_voice_name)

    fun finish() {
        if (!recording) return
        recording = false
        if (!recorder.stop()) {
            message = R.string.recitation_nothing_recorded
            return
        }
        container.scope.launch {
            val time = context.formatTime(container.clock.instant()).filter { it.isLetterOrDigit() || it == ' ' }
            if (!container.modules.attachVoice(giftId, draft.file, "$title $time.m4a")) message = R.string.file_failed
        }
    }
    fun begin() {
        recording = recorder.start(onFull = ::finish)
        message = if (recording) null else R.string.recitation_mic_failed
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { finish() }
    DisposableEffect(Unit) { onDispose { finish() } }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) begin() else message = R.string.recitation_mic_denied
    }

    if (recording) {
        RecordingPanel(recorder, null, onStop = ::finish)
    } else {
        OutlinedButton(onClick = {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (granted) begin() else permission.launch(Manifest.permission.RECORD_AUDIO)
        }) { Text(stringResource(R.string.gift_voice)) }
    }
    message?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
}

/** Something to look at while waiting: the days in a row on the way to the next round number. */
@Composable
internal fun StreakTowards(streak: Int) {
    val goal = Reward.nextMilestone(streak)
    Text(stringResource(R.string.gift_streak, streak, goal), style = MaterialTheme.typography.bodySmall)
    LinearProgressIndicator({ streak / goal.toFloat() }, Modifier.fillMaxWidth())
}
