// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import app.hamrah.prayer.sync.recitations
import app.hamrah.prayer.data.TextLanguage
import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import app.hamrah.prayer.audio.PlayerState
import app.hamrah.prayer.audio.RecitationRecorder
import app.hamrah.prayer.audio.Spoken
import app.hamrah.prayer.audio.Voice
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Ayah
import app.hamrah.prayer.data.AyahRef
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.Recitation
import app.hamrah.prayer.data.Surahs
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val DRAFT_ID = "draft"

@Composable
fun RecitationScreen(owner: Person, target: String? = null) {
    val context = LocalContext.current
    val container = context.container
    val repository = container.modules
    val scope = rememberCoroutineScope()
    val own by repository.recitations.collectAsStateWithLifecycle(emptyList())
    val family by container.family.parts.collectAsStateWithLifecycle(emptyMap())
    val now = container.clock.instant()
    val recitations = (own + family.recitations(now)).sortedByDescending { it.recordedAt }

    val draft = remember { AudioDraft(context.applicationContext) }
    val recorder = remember { RecitationRecorder(context.applicationContext, draft) }
    val player = remember { AudioPlayer(context.applicationContext) }
    val playing by player.state.collectAsStateWithLifecycle()

    var surah by rememberSaveable { mutableStateOf(target?.toIntOrNull()?.takeIf { it in 1..114 }) }
    var recording by remember { mutableStateOf(false) }
    var draftMillis by remember { mutableStateOf<Long?>(null) }
    var message by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(Unit) { draftMillis = draft.duration() }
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
        if (saved) scope.launch { draftMillis = draft.duration() }
    }

    fun begin() {
        player.stop()
        recording = recorder.start(onFull = ::finish)
        message = if (recording) null else R.string.recitation_mic_failed
    }

    // The microphone is never open while the app is out of sight; what was recorded is kept.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { finish() }
    DisposableEffect(Unit) {
        onDispose {
            recorder.stop()
            player.stop()
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) begin() else message = R.string.recitation_mic_denied
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                message = if (draft.import(uri)) null else R.string.recitation_import_failed
                draftMillis = draft.duration()
            }
        }
    }

    if (recording) {
        RecordingPanel(recorder, surah, onStop = ::finish)
        return
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = pagePadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        message?.let { item { Text(stringResource(it), color = MaterialTheme.colorScheme.error) } }
        item { ReciteAndSee() }
        val length = draftMillis
        if (length != null) {
            // The key gives every draft an empty form of its own.
            item(key = "draft-$length") {
                DraftForm(
                    file = draft.file,
                    surah = surah,
                    onSurah = { surah = it },
                    player = player,
                    playing = playing,
                    onSave = { title, shared ->
                        player.stop()
                        draftMillis = null
                        val chosen = surah
                        container.scope.launch {
                            if (!repository.addRecitation(draft.file, owner.id, chosen, title, length, shared)) {
                                message = R.string.recitation_save_failed
                                draftMillis = length
                            }
                        }
                    },
                    onDiscard = {
                        player.stop()
                        draft.discard()
                        draftMillis = null
                    },
                )
            }
        } else {
            item {
                InfoCard(R.string.recitation_new, R.drawable.art_mic) {
                    SurahChoice(surah) { surah = it }
                    GoldButton(stringResource(R.string.recitation_record), {
                        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                            PackageManager.PERMISSION_GRANTED
                        if (granted) begin() else permission.launch(Manifest.permission.RECORD_AUDIO)
                    })
                    OutlinedButton(onClick = { picker.launch(arrayOf("audio/*")) }) {
                        Text(stringResource(R.string.recitation_pick_file))
                    }
                    Text(stringResource(R.string.recitation_mic_note), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (recitations.isEmpty()) item { Text(stringResource(R.string.recitation_empty)) }
        items(recitations, key = { it.id }) { recitation ->
            RecitationCard(recitation, owner, player, playing)
        }
    }
}

@Composable
internal fun RecordingPanel(recorder: RecitationRecorder, surah: Int?, onStop: () -> Unit) {
    var elapsed by remember { mutableLongStateOf(0) }
    var paused by remember { mutableStateOf(false) }
    var showText by rememberSaveable { mutableStateOf(false) }
    val view = LocalView.current
    val activity = LocalActivity.current

    LaunchedEffect(Unit) {
        while (true) {
            elapsed = recorder.elapsedMillis()
            delay(250)
        }
    }
    DisposableEffect(Unit) {
        // Turning the phone would restart the screen and with it end the recording.
        val orientation = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            if (orientation != null) activity.requestedOrientation = orientation
        }
    }

    Column(Modifier.padding(16.dp).padding(bottom = LocalBottomSpace.current), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        InfoCard(if (paused) R.string.recitation_paused else R.string.recitation_recording, R.drawable.art_mic) {
            surah?.let { Text(Surahs.of(it).arabic, style = MaterialTheme.typography.titleLarge.of(TextLanguage.ARABIC)) }
            Text(clockText(elapsed), style = MaterialTheme.typography.displaySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onStop) { Text(stringResource(R.string.recitation_stop)) }
                OutlinedButton(onClick = {
                    recorder.togglePause()
                    paused = recorder.isPaused
                }) { Text(stringResource(if (paused) R.string.recitation_continue else R.string.recitation_pause)) }
            }
            if (surah != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(showText, { showText = it })
                    Text(stringResource(R.string.recitation_show_text))
                }
            }
        }
        if (surah != null && showText) SurahReader(AyahRef(surah, 1), emptySet(), rememberPlace = false)
    }
}

/** Turns a few recited words into the verses they belong to. The sound is not kept. */
@Composable
private fun ReciteAndSee() {
    val library = LocalContext.current.container.library
    var heard by rememberSaveable { mutableStateOf("") }
    val verses by produceState<List<Ayah>?>(null, heard) {
        value = null
        if (heard.isNotEmpty()) value = library.versesLike(heard)
    }
    InfoCard(R.string.recite_title, R.drawable.art_quran) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            VoiceButton(arabic = true) { heard = it }
            Text(stringResource(R.string.recite_note), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        }
        if (heard.isEmpty()) return@InfoCard
        Text(stringResource(R.string.recite_heard), style = MaterialTheme.typography.labelMedium)
        Text(heard, Modifier.fillMaxWidth(), style = ArabicStyle.copy(fontSize = MaterialTheme.typography.titleMedium.fontSize))
        val found = verses ?: return@InfoCard
        if (found.isEmpty()) Text(stringResource(R.string.recite_nothing), color = MaterialTheme.colorScheme.error)
        found.forEach { ayah ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(ayahLabel(ayah.surah, ayah.number), Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
                ListenTranslation(ayah)
            }
            VerseText(ayah)
            TranslationText(ayah)
        }
    }
}

@Composable
private fun DraftForm(
    file: File,
    surah: Int?,
    onSurah: (Int?) -> Unit,
    player: AudioPlayer,
    playing: PlayerState,
    onSave: (title: String, shared: Boolean) -> Unit,
    onDiscard: () -> Unit,
) {
    var title by rememberSaveable { mutableStateOf("") }
    var shared by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    InfoCard(R.string.recitation_save_title) {
        PlayRow(DRAFT_ID, file, player, playing)
        SurahChoice(surah, onSelect = onSurah)
        OutlinedTextField(
            title, { title = it }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.recitation_name)) }, singleLine = true,
        )
        ShareRow(shared) { shared = it }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { onSave(title.trim(), shared) },
                enabled = surah != null || title.isNotBlank(),
            ) { Text(stringResource(R.string.save)) }
            TextButton(onClick = { confirm = true }) { Text(stringResource(R.string.recitation_discard)) }
        }
    }
    if (confirm) ConfirmDelete({ confirm = false }, onDiscard)
}

@Composable
private fun RecitationCard(
    recitation: Recitation,
    owner: Person,
    player: AudioPlayer,
    playing: PlayerState,
) {
    val context = LocalContext.current
    val container = context.container
    val repository = container.modules
    val scope = rememberCoroutineScope()
    val mine = recitation.ownerId == owner.id
    var downloads by remember { mutableIntStateOf(0) }
    var downloading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val file = repository.fileOf(recitation.id)
    val onPhone = remember(recitation.id, downloads) { file.exists() }
    val name = recitation.surah?.let { numberedSurah(it) }
    val date = recitation.recordedAt.atZone(container.schedule.zone).toLocalDate()

    InfoCard(if (mine) R.string.recitation_yours else R.string.recitation_partner) {
        Text(name ?: recitation.title, style = MaterialTheme.typography.titleMedium)
        if (name != null && recitation.title.isNotEmpty()) Text(recitation.title)
        Text(
            listOfNotNull(Person(recitation.ownerId).localName().takeIf { !mine }, context.formatDate(date), clockText(recitation.durationMillis))
                .joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
        )
        if (onPhone) {
            PlayRow(recitation.id, file, player, playing)
        } else {
            FilledTonalButton(
                onClick = {
                    downloading = true
                    scope.launch {
                        failed = !container.sync.downloadRecitation(recitation)
                        downloading = false
                        downloads++
                    }
                },
                enabled = !downloading,
            ) { Text(stringResource(if (downloading) R.string.loading else R.string.recitation_download)) }
            if (failed) {
                Text(stringResource(R.string.recitation_download_failed), color = MaterialTheme.colorScheme.error)
            }
        }
        if (mine) {
            ShareRow(recitation.shared) { shared ->
                container.scope.launch { repository.save(recitation.copy(shared = shared)) }
            }
            TextButton(onClick = { confirm = true }) { Text(stringResource(R.string.delete_entry)) }
        }
    }
    if (confirm) {
        ConfirmDelete({ confirm = false }) {
            if (playing.id == recitation.id) player.stop()
            container.scope.launch { repository.remove(recitation) }
        }
    }
}

@Composable
internal fun PlayRow(id: String, file: File, player: AudioPlayer, playing: PlayerState) {
    val active = playing.id == id
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = { player.toggle(id, file) }) {
            Text(stringResource(if (active && playing.playing) R.string.recitation_pause else R.string.recitation_play))
        }
        if (active) {
            Slider(
                value = playing.positionMillis.toFloat(),
                onValueChange = { player.seekTo(it.toInt()) },
                modifier = Modifier.weight(1f),
                valueRange = 0f..playing.durationMillis.coerceAtLeast(1).toFloat(),
            )
            Text(clockText(playing.positionMillis.toLong()))
        }
    }
}

@Composable
private fun ShareRow(shared: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(shared, onChange)
        Text(stringResource(R.string.recitation_share))
    }
}

@Composable
internal fun SurahChoice(selected: Int?, withNone: Boolean = true, onSelect: (Int?) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { choosing = true }) {
        Text(selected?.let { numberedSurah(it) } ?: stringResource(R.string.recitation_choose_surah))
    }
    if (!choosing) return
    fun choose(surah: Int?) {
        onSelect(surah)
        choosing = false
    }
    AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text(stringResource(R.string.recitation_choose_surah)) },
        text = {
            LazyColumn {
                if (withNone) item { ChoiceRow(stringResource(R.string.recitation_no_surah)) { choose(null) } }
                items(Surahs.all, key = { it.number }) { surah ->
                    ChoiceRow(numberedSurah(surah.number)) { choose(surah.number) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ChoiceRow(text: String, onClick: () -> Unit) =
    Text(text, Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp))

@Composable
private fun ConfirmDelete(onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    text = { Text(stringResource(R.string.recitation_delete_question)) },
    confirmButton = {
        Button(onClick = {
            onDismiss()
            onConfirm()
        }) { Text(stringResource(R.string.delete_entry)) }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
)

internal fun clockText(millis: Long): String {
    val seconds = millis / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}
