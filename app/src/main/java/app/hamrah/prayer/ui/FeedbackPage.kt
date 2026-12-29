// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.BuildConfig
import app.hamrah.prayer.R
import app.hamrah.prayer.audio.AudioDraft
import app.hamrah.prayer.audio.AudioPlayer
import app.hamrah.prayer.audio.RecitationRecorder
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.diagnostics.CrashLog
import app.hamrah.prayer.feedback.Feedback
import app.hamrah.prayer.feedback.FeedbackKind
import app.hamrah.prayer.feedback.FeedbackStore
import java.io.File
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PICTURE_SIDE = 1600

private fun kindLabel(kind: FeedbackKind) = when (kind) {
    FeedbackKind.PROBLEM -> R.string.feedback_problem
    FeedbackKind.IDEA -> R.string.feedback_idea
    FeedbackKind.PRAISE -> R.string.feedback_praise
    FeedbackKind.QUESTION -> R.string.feedback_question
}

/** What works, what does not and what is missing: written, spoken or shown. Nothing leaves before the owner sends it. */
@Composable
fun FeedbackPage(owner: Person, settings: Settings) {
    val context = LocalContext.current
    val container = context.container
    val resources = LocalResources.current
    val store = container.feedback
    val all by store.state.collectAsStateWithLifecycle()
    val draft = all.draft
    var text by remember(draft.id) { mutableStateOf(draft.text) }
    var message by remember { mutableStateOf<Int?>(null) }
    val player = remember { AudioPlayer(context.applicationContext) }
    val playing by player.state.collectAsStateWithLifecycle()
    LaunchedEffect(playing.playing) {
        while (playing.playing) {
            player.updatePosition()
            delay(500)
        }
    }
    LaunchedEffect(text) {
        delay(400)
        if (text != draft.text) store.edit { it.copy(text = text) }
    }
    DisposableEffect(draft.id) {
        val id = draft.id
        onDispose {
            player.stop()
            store.edit { if (it.id == id) it.copy(text = text) else it }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(FeedbackStore.MOST_PICTURES)) { uris ->
        container.scope.launch {
            val added = uris.mapNotNull { importPicture(context, it, store.newFile("jpg")) }
            message = if (added.size < uris.size) R.string.file_failed else null
            store.edit { it.copy(pictures = (it.pictures + added).take(FeedbackStore.MOST_PICTURES)) }
        }
    }
    fun finish(send: Boolean) {
        store.edit { it.copy(text = text) }
        val ready = store.keep()
        message = if (ready == null) R.string.feedback_empty else if (send) null else R.string.cy_saved
        if (ready != null && send) container.scope.launch { hand(context, store, ready, resources.getString(kindLabel(ready.kind)), ready.page?.let { pageName(it) }?.let(resources::getString)) }
    }

    PageColumn {
        PageCard(R.drawable.art_chat) {
            Text(stringResource(R.string.feedback_note))
        }
        InfoCard(R.string.feedback_new) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FeedbackKind.entries.forEach { kind ->
                    FilterChip(kind == draft.kind, { store.edit { it.copy(kind = kind) } }, { Text(stringResource(kindLabel(kind))) })
                }
            }
            Text(stringResource(R.string.feedback_stars), style = MaterialTheme.typography.titleSmall)
            Row {
                (1..5).forEach { star ->
                    IconButton({ store.edit { it.copy(stars = if (it.stars == star) 0 else star) } }) {
                        Icon(
                            Glyphs.Star, stringResource(R.string.feedback_star, star), Modifier.size(28.dp),
                            tint = if (star <= draft.stars) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline,
                        )
                    }
                }
            }
            PageChoice(owner, settings, draft.page) { page -> store.edit { it.copy(page = page) } }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    text, { text = it.take(4000) }, Modifier.weight(1f), minLines = 4,
                    placeholder = { Text(stringResource(R.string.feedback_text)) },
                )
                VoiceButton { said -> text = listOf(text.trimEnd(), said).filter { it.isNotEmpty() }.joinToString(" ") }
            }
            Pictures(store, draft.pictures) { name -> store.edit { it.copy(pictures = it.pictures - name) } }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (draft.pictures.size < FeedbackStore.MOST_PICTURES) OutlinedButton(onClick = {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) { Text(stringResource(R.string.feedback_pictures)) }
            }
            val voice = draft.voice
            if (voice == null) {
                VoiceNote(store) { file -> store.edit { it.copy(voice = file.name) } }
            } else {
                PlayRow(voice, store.fileOf(voice), player, playing)
                TextButton(onClick = {
                    player.stop()
                    store.edit { it.copy(voice = null) }
                }) { Text(stringResource(R.string.feedback_voice_remove)) }
            }
            SwitchRow(R.string.feedback_technical, draft.technical, R.string.feedback_technical_note) { on -> store.edit { it.copy(technical = on) } }
            message?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.secondary) }
            GoldButton(stringResource(R.string.feedback_send), { finish(true) }, Modifier.fillMaxWidth())
            OutlinedButton(onClick = { finish(false) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.feedback_keep)) }
            Text(stringResource(R.string.feedback_where), style = MaterialTheme.typography.bodySmall)
        }
        if (all.kept.isNotEmpty()) SectionTitle(stringResource(R.string.feedback_earlier))
        all.kept.forEach { item ->
            Kept(item, store, { if (item.voice != null) PlayRow(item.voice, store.fileOf(item.voice), player, playing) }) {
                container.scope.launch { hand(context, store, item, resources.getString(kindLabel(item.kind)), item.page?.let { pageName(it) }?.let(resources::getString)) }
            }
        }
    }
}

private fun pageName(name: String): Int? = Page.entries.firstOrNull { it.name == name }?.title

/** The page the feedback is about, or the app as a whole. */
@Composable
private fun PageChoice(owner: Person, settings: Settings, chosen: String?, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) {
            Text(stringResource(R.string.feedback_about, stringResource(chosen?.let(::pageName) ?: R.string.feedback_whole)))
        }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text(stringResource(R.string.feedback_whole)) }, { open = false; onPick(null) })
            (listOf(Page.HOME, Page.SEARCH) + searchablePages(settings.profile)).distinct().forEach { page ->
                DropdownMenuItem({ Text(pageLabel(page)) }, { open = false; onPick(page.name) })
            }
        }
    }
}

@Composable
private fun Pictures(store: FeedbackStore, names: List<String>, onRemove: ((String) -> Unit)?) {
    if (names.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        names.forEach { name ->
            val picture by produceState<ImageBitmap?>(null, name) {
                value = withContext(Dispatchers.IO) {
                    BitmapFactory.decodeFile(store.fileOf(name).path, BitmapFactory.Options().apply { inSampleSize = 4 })?.asImageBitmap()
                }
            }
            Box(Modifier.size(96.dp)) {
                picture?.let { Image(it, stringResource(R.string.feedback_picture), Modifier.size(96.dp).clip(MaterialTheme.shapes.small), contentScale = ContentScale.Crop) }
                if (onRemove != null) RoundIconButton(Glyphs.Close, stringResource(R.string.remove), { onRemove(name) }, Modifier.align(Alignment.TopEnd).size(34.dp))
            }
        }
    }
}

/** The microphone is open only while the running time is shown. */
@Composable
private fun VoiceNote(store: FeedbackStore, onDone: (File) -> Unit) {
    val context = LocalContext.current
    val draft = remember { AudioDraft(context.applicationContext, "feedback") }
    val recorder = remember { RecitationRecorder(context.applicationContext, draft) }
    var recording by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }
    fun finish() {
        if (!recording) return
        recording = false
        val file = store.newFile("m4a")
        if (recorder.stop() && draft.file.renameTo(file)) onDone(file) else message = R.string.recitation_nothing_recorded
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

@Composable
private fun Kept(item: Feedback, store: FeedbackStore, voice: @Composable () -> Unit, onSend: () -> Unit) {
    val context = LocalContext.current
    var asking by remember { mutableStateOf(false) }
    fun moment(millis: Long) = Instant.ofEpochMilli(millis).let { context.formatDate(it.atZone(context.container.schedule.zone).toLocalDate()) + ", " + context.formatTime(it) }
    HamrahCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(kindLabel(item.kind)) + if (item.stars > 0) "  " + ltr("★".repeat(item.stars)) else "", style = MaterialTheme.typography.titleMedium)
                Text(moment(item.at), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FilterChip(item.settled, { store.update(item.id) { it.copy(settled = !it.settled) } }, { Text(stringResource(R.string.feedback_settled)) })
        }
        item.page?.let(::pageName)?.let { Text(stringResource(R.string.feedback_about, stringResource(it)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary) }
        if (item.text.isNotEmpty()) Text(item.text, maxLines = 12, overflow = TextOverflow.Ellipsis)
        Pictures(store, item.pictures, null)
        voice()
        if (item.handedOverAt > 0) Text(stringResource(R.string.feedback_handed, moment(item.handedOverAt)), style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onSend) { Text(stringResource(if (item.handedOverAt > 0) R.string.feedback_again else R.string.feedback_send)) }
            TextButton(onClick = { asking = true }) { Text(stringResource(R.string.remove)) }
        }
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(stringResource(R.string.feedback_delete)) },
        confirmButton = { Button(onClick = { asking = false; store.remove(item.id) }) { Text(stringResource(R.string.remove)) } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

/** A smaller copy as JPEG. The place and time a photo carries inside are left behind with it. */
private suspend fun importPicture(context: Context, source: Uri, target: File): String? = withContext(Dispatchers.IO) {
    try {
        val picture = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, source)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val large = maxOf(info.size.width, info.size.height)
                if (large > PICTURE_SIDE) decoder.setTargetSize((info.size.width.toLong() * PICTURE_SIDE / large).toInt().coerceAtLeast(1), (info.size.height.toLong() * PICTURE_SIDE / large).toInt().coerceAtLeast(1))
            }
        } else {
            context.contentResolver.openInputStream(source)?.use(BitmapFactory::decodeStream) ?: return@withContext null
        }
        target.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        target.name
    } catch (_: IOException) {
        target.delete()
        null
    } catch (_: SecurityException) {
        target.delete()
        null
    }
}

/** The words of [feedback] as they are sent. Kept apart from Android, so that a test can read them. */
internal fun feedbackText(feedback: Feedback, kind: String, page: String?, app: String, report: String?): String = buildString {
    append(app).append(" · ").append(kind)
    if (feedback.stars > 0) append(" · ").append("★".repeat(feedback.stars)).append("☆".repeat(5 - feedback.stars))
    if (page != null) append("\n[").append(page).append(']')
    if (feedback.text.isNotBlank()) append("\n\n").append(feedback.text.trim())
    if (report != null) append("\n\n---\n").append(report.trim())
}

/** Copies for the app that is chosen in the share sheet; the next ones replace them. */
private suspend fun hand(context: Context, store: FeedbackStore, feedback: Feedback, kind: String, page: String?) {
    val app = "Hamrah ${BuildConfig.VERSION_NAME}"
    val words = feedbackText(feedback, kind, page, app, if (feedback.technical) CrashLog.report(context) else null)
    val files = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "share")
        folder.deleteRecursively()
        folder.mkdirs()
        val pictures = feedback.pictures.map(store::fileOf).filter(File::exists).mapIndexed { index, file -> file.copyTo(File(folder, "hamrah-${index + 1}.jpg")) }
        val voice = feedback.voice?.let(store::fileOf)?.takeIf(File::exists)?.copyTo(File(folder, "hamrah-voice.m4a"))
        // Some apps drop the words when files come along, so they also travel as a file.
        val note = if (pictures.isEmpty() && voice == null) null else File(folder, "hamrah-feedback.txt").apply { writeText(words) }
        pictures + listOfNotNull(voice, note)
    }
    val uris = ArrayList(files.map { FileProvider.getUriForFile(context, "${context.packageName}.files", it) })
    val intent = if (uris.isEmpty()) Intent(Intent.ACTION_SEND).setType("text/plain") else Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    intent.putExtra(Intent.EXTRA_TEXT, words).putExtra(Intent.EXTRA_SUBJECT, "$app · $kind")
    if (uris.isNotEmpty()) {
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = ClipData.newRawUri(null, uris[0]).also { clip -> uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) } }
    }
    withContext(Dispatchers.Main) {
        try {
            context.startActivity(Intent.createChooser(intent, context.getString(R.string.feedback_send)))
            store.update(feedback.id) { it.copy(handedOverAt = context.container.clock.millis()) }
        } catch (_: ActivityNotFoundException) {
            // Without any app to share with, it stays in the list.
        }
    }
}
