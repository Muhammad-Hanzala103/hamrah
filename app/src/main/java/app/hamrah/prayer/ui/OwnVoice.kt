// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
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
import app.hamrah.prayer.data.AzanVoice
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.reminder.audio
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val DRAFT = "azan"

/** Records the Azan of the owner. It is heard at prayer time only after it was listened to and taken. */
@Composable
internal fun RecordAzan(hasOne: Boolean, onSaved: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val draft = remember { AudioDraft(context.applicationContext, "azan_own") }
    val recorder = remember { RecitationRecorder(context.applicationContext, draft) }
    val player = remember { AudioPlayer(context.applicationContext) }
    val playing by player.state.collectAsStateWithLifecycle()
    var recording by remember { mutableStateOf(false) }
    var elapsed by remember { mutableLongStateOf(0) }
    var length by remember { mutableStateOf<Long?>(null) }
    var message by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(Unit) { length = draft.duration() }
    LaunchedEffect(playing.playing) {
        while (playing.playing) {
            player.updatePosition()
            delay(500)
        }
    }
    fun finish() {
        if (!recording) return
        val saved = recorder.stop()
        recording = false
        message = if (saved) null else R.string.recitation_nothing_recorded
        if (saved) scope.launch { length = draft.duration() }
    }
    fun begin() {
        player.stop()
        recording = recorder.start(onFull = ::finish)
        message = if (recording) null else R.string.recitation_mic_failed
    }
    // The microphone is never open while the app is out of sight; what was recorded is kept.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { finish() }
    val view = LocalView.current
    DisposableEffect(recording) {
        view.keepScreenOn = recording
        onDispose { view.keepScreenOn = false }
    }
    DisposableEffect(Unit) {
        onDispose {
            recorder.stop()
            player.stop()
        }
    }
    LaunchedEffect(recording) {
        while (recording) {
            elapsed = recorder.elapsedMillis()
            delay(250)
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) begin() else message = R.string.recitation_mic_denied
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            recording -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(clockText(elapsed), style = MaterialTheme.typography.headlineMedium)
                Button(onClick = ::finish) { Text(stringResource(R.string.recitation_stop)) }
            }
            length != null -> {
                Text(stringResource(R.string.azan_own_check), style = MaterialTheme.typography.bodySmall)
                PlayRow(DRAFT, draft.file, player, playing)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        player.stop()
                        val target = AzanVoice.OWN.audio(context)
                        if (draft.file.renameTo(target)) {
                            length = null
                            onSaved()
                        } else {
                            message = R.string.azan_failed
                        }
                    }) { Text(stringResource(R.string.azan_own_use)) }
                    TextButton(onClick = {
                        player.stop()
                        draft.discard()
                        length = null
                    }) { Text(stringResource(R.string.recitation_discard)) }
                }
            }
            else -> OutlinedButton(onClick = {
                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                if (granted) begin() else permission.launch(Manifest.permission.RECORD_AUDIO)
            }) { Text(stringResource(if (hasOne) R.string.azan_own_again else R.string.azan_own_record)) }
        }
        message?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
    }
}

/** Beside the Qaris: the surah in the own voice, to record and to listen to. */
@Composable
internal fun OwnRecitation(surah: Int) {
    val context = LocalContext.current
    val container = context.container
    val open = LocalOpen.current
    val settings by container.settings.settings.collectAsStateWithLifecycle(null)
    val owner: Person = settings?.owner ?: return
    val all by container.modules.recitations.collectAsStateWithLifecycle(emptyList())
    val mine = all.filter { it.ownerId == owner.id && it.surah == surah }.maxByOrNull { it.recordedAt }
    val player = remember { AudioPlayer(context.applicationContext) }
    val playing by player.state.collectAsStateWithLifecycle()
    DisposableEffect(Unit) { onDispose { player.stop() } }
    LaunchedEffect(playing.playing) {
        while (playing.playing) {
            player.updatePosition()
            delay(500)
        }
    }
    Column {
        val file = mine?.let { container.modules.fileOf(it.id) }?.takeIf { it.exists() }
        if (mine != null && file != null) {
            Text(stringResource(R.string.own_recitation), style = MaterialTheme.typography.titleSmall)
            PlayRow(mine.id, file, player, playing)
        }
        TextButton(onClick = { open(Page.RECITATION, "$surah") }) { Text(stringResource(if (mine == null) R.string.own_record else R.string.own_record_again)) }
    }
}
