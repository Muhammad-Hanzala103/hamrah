// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.backup.AutoBackup
import app.hamrah.prayer.backup.AutoBackupState
import app.hamrah.prayer.backup.BackupFailure
import app.hamrah.prayer.backup.BackupPart
import app.hamrah.prayer.backup.BackupRhythm
import app.hamrah.prayer.backup.CloudCopy
import app.hamrah.prayer.backup.CopyException
import app.hamrah.prayer.backup.Kept
import app.hamrah.prayer.backup.OpenedBackup
import app.hamrah.prayer.backup.PartPreview
import app.hamrah.prayer.backup.RestoreMode
import app.hamrah.prayer.backup.RestoreResult
import app.hamrah.prayer.container
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.launch

private const val MIN_PASSWORD = 8

/** Three things that are easily mixed up stay apart here: the copy on the phone, the one in the owner's folder, and bringing records back. */
@Composable
fun BackupPage(today: LocalDate) {
    val auto = LocalContext.current.container.autoBackup
    val state by auto.state.collectAsStateWithLifecycle()
    var source by remember { mutableStateOf<RestoreSource?>(null) }
    LaunchedEffect(Unit) { auto.arrange() }
    PageColumn {
        val chosen = source
        if (chosen != null) {
            RestoreCard(chosen, state) { source = null }
            return@PageColumn
        }
        StatusCard(auto, state)
        state.kept.forEach { UndoCard(auto, it) }
        FolderCard(auto, state) { source = it }
        SourcesCard(auto, state) { source = it }
        FileCard(auto, state, today)
        InfoCard(R.string.bk_limits, R.drawable.art_shield) {
            listOf(R.string.bk_limits_phone, R.string.bk_limits_password, R.string.bk_limits_left_out, R.string.bk_limits_lost).forEach {
                Text(stringResource(it), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
internal fun when_(at: Instant): String {
    val context = LocalContext.current
    return context.formatDate(at.atZone(ZoneId.systemDefault()).toLocalDate()) + " · " + context.formatTime(at)
}

@Composable
internal fun sizeText(bytes: Long) = ltr(Formatter.formatShortFileSize(LocalContext.current, bytes))

@Composable
private fun rhythmLabel(rhythm: BackupRhythm) = stringResource(
    when (rhythm) {
        BackupRhythm.OFF -> R.string.off
        BackupRhythm.HALF_DAY -> R.string.bk_half_day
        BackupRhythm.DAILY -> R.string.auto_daily
        BackupRhythm.WEEKLY -> R.string.auto_weekly
        BackupRhythm.MONTHLY -> R.string.auto_monthly
    },
)

internal fun failureText(failure: BackupFailure) = when (failure) {
    BackupFailure.OFFLINE -> R.string.bk_fail_offline
    BackupFailure.PHONE_FULL -> R.string.bk_fail_phone_full
    BackupFailure.DAMAGED -> R.string.bk_fail_damaged
    BackupFailure.OLDER_FOUND -> R.string.bk_fail_older
    BackupFailure.NOTHING_HERE -> R.string.bk_fail_nothing
    BackupFailure.PLACE -> R.string.auto_place_failed
    BackupFailure.OTHER -> R.string.backup_failed
}

private fun partLabel(part: BackupPart) = when (part) {
    BackupPart.PRAYERS -> R.string.bk_prayers
    BackupPart.FASTS -> R.string.fasts_title
    BackupPart.NAFL -> R.string.bk_nafl
    BackupPart.HEALTH -> R.string.bk_health
    BackupPart.SYMPTOMS -> R.string.bk_symptoms
    BackupPart.TRIPS -> R.string.bk_trips
    BackupPart.GIFTS -> R.string.gifts_title
    BackupPart.GIFT_FILES -> R.string.bk_files
    BackupPart.RECITATIONS -> R.string.recitation_title
    BackupPart.QAZA -> R.string.bk_qaza
    BackupPart.HIFZ -> R.string.bk_hifz
}

@Composable
private fun Problem(failure: BackupFailure, at: Instant?) {
    Text(stringResource(failureText(failure)), color = MaterialTheme.colorScheme.error)
    if (at != null) Text(stringResource(R.string.bk_failed_at, when_(at)), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun SecretField(label: Int, value: String, onChange: (String) -> Unit) = OutlinedTextField(
    value, { onChange(it.take(128)) }, Modifier.fillMaxWidth(), label = { Text(stringResource(label)) }, singleLine = true,
    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
)

@Composable
private fun StatusCard(auto: AutoBackup, state: AutoBackupState) {
    val scope = LocalContext.current.container.scope
    var changing by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    InfoCard(R.string.auto_title, R.drawable.art_refresh) {
        if (!state.hasPassword) {
            Text(stringResource(R.string.bk_intro))
            Button(onClick = { changing = true }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.auto_start)) }
        } else {
            Text(state.savedAt?.let { stringResource(R.string.bk_last, when_(it), sizeText(state.size)) } ?: stringResource(R.string.auto_never))
            state.nextAt?.let { next ->
                val late = next <= Instant.now()
                Text(if (late) stringResource(R.string.bk_next_soon) else stringResource(R.string.bk_next, when_(next)), style = MaterialTheme.typography.bodySmall)
            }
            val counts = state.counts.filterValues { it > 0 }
            if (counts.isNotEmpty()) {
                val parts = mutableListOf<String>()
                counts.forEach { (part, count) -> parts += "${stringResource(partLabel(part))} ${ltr("$count")}" }
                Text(stringResource(R.string.bk_included, parts.joinToString(" · ")), style = MaterialTheme.typography.bodySmall)
            }
            state.failure?.let { Problem(it, state.failedAt) }
            if (state.running) LinearProgressIndicator(Modifier.fillMaxWidth())
            Button(enabled = !state.running, onClick = { scope.launch { auto.run() } }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(if (state.failure == null) R.string.auto_now else R.string.bk_retry))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BackupRhythm.entries.forEach { rhythm ->
                    FilterChip(rhythm == state.rhythm, { auto.setRhythm(rhythm) }, { Text(rhythmLabel(rhythm)) })
                }
            }
            Text(
                stringResource(
                    when (state.rhythm) {
                        BackupRhythm.OFF -> R.string.bk_off_note
                        BackupRhythm.HALF_DAY -> R.string.bk_half_day_note
                        BackupRhythm.MONTHLY -> R.string.bk_monthly_note
                        else -> R.string.bk_night_note
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { testing = true }) { Text(stringResource(R.string.bk_test_password)) }
                TextButton(onClick = { changing = true }) { Text(stringResource(R.string.auto_password_change)) }
            }
        }
    }
    if (changing) SecretDialog({ changing = false }) { typed ->
        scope.launch {
            auto.setPassword(typed)
            auto.run()
            auto.arrange()
        }
    }
    if (testing) TestDialog(auto) { testing = false }
}

/** Only when nothing goes on without the owner. */
@Composable
fun BackupHint(onOpen: () -> Unit) {
    val state by LocalContext.current.container.autoBackup.state.collectAsStateWithLifecycle()
    if (state.needsOwner) HamrahCard(onClick = onOpen, padding = 14.dp) { Text(stringResource(R.string.bk_attention), color = MaterialTheme.colorScheme.secondary) }
}

/** The one secret that opens the copies on any phone. */
@Composable
private fun SecretDialog(onClose: () -> Unit, onPassword: (String) -> Unit) {
    // Deliberately not saved across process death: the password must not reach the disk in the clear.
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.bk_secret_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.bk_secret_note), style = MaterialTheme.typography.bodySmall)
                SecretField(R.string.backup_password, first) { first = it }
                SecretField(R.string.password_repeat, second) { second = it }
                if (second.isNotEmpty() && first != second) Text(stringResource(R.string.password_mismatch), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(enabled = first.length >= MIN_PASSWORD && first == second, onClick = {
                onClose()
                onPassword(first)
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun TestDialog(auto: AutoBackup, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var typed by remember { mutableStateOf("") }
    var right by remember { mutableStateOf<Boolean?>(null) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.bk_test_password)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SecretField(R.string.backup_password, typed) { typed = it; right = null }
                right?.let {
                    Text(
                        stringResource(if (it) R.string.bk_test_right else R.string.bk_test_wrong),
                        color = if (it) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = { Button(enabled = typed.isNotEmpty(), onClick = { scope.launch { right = auto.isPassword(typed) } }) { Text(stringResource(R.string.bk_check)) } },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun FolderCard(auto: AutoBackup, state: AutoBackupState, onRestore: (RestoreSource) -> Unit) {
    val context = LocalContext.current
    val app = context.container.scope
    val scope = rememberCoroutineScope()
    val folder = state.folder
    var busy by remember { mutableStateOf(false) }
    var refused by remember { mutableStateOf<BackupFailure?>(null) }
    var found by remember { mutableStateOf<List<CloudCopy>?>(null) }
    var leaving by remember { mutableStateOf(false) }
    var locking by remember { mutableStateOf(false) }

    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) {
            busy = true
            refused = null
            scope.launch {
                if (auto.connect(tree)) found = auto.connected() else refused = BackupFailure.PLACE
                busy = false
            }
        }
    }
    fun choose() = try {
        chooser.launch(null)
    } catch (_: ActivityNotFoundException) {
        refused = BackupFailure.PLACE
    }

    // One tap leads all the way: the password that locks the copies, then the folder.
    if (locking) SecretDialog({ locking = false }) { typed ->
        scope.launch {
            auto.setPassword(typed)
            auto.run()
            auto.arrange()
            choose()
        }
    }

    InfoCard(R.string.bk_folder, R.drawable.art_cloud) {
        if (folder.name == null) {
            Text(stringResource(R.string.bk_folder_note))
            Text(stringResource(R.string.bk_folder_scope), style = MaterialTheme.typography.bodySmall)
            Button(enabled = !busy, onClick = { if (state.hasPassword) choose() else locking = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.bk_folder_connect)) }
            if (!state.hasPassword) Text(stringResource(R.string.bk_folder_first), style = MaterialTheme.typography.bodySmall)
            // A new phone has no password yet, but may need the copies of the old one.
            if (!state.hasPassword) OutlinedButton(enabled = !busy, onClick = ::choose, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.bk_folder_look)) }
        } else {
            Text(stringResource(R.string.bk_folder_account, ltr(folder.name)))
            Text(folder.sentAt?.let { stringResource(R.string.bk_folder_last, when_(it), sizeText(folder.sentSize)) } ?: stringResource(R.string.bk_folder_never))
            when {
                folder.isSending -> {
                    Text(stringResource(R.string.bk_folder_sending), style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                folder.failure != null -> Problem(folder.failure, folder.failedAt)
                folder.isWaiting -> Text(stringResource(if (state.wifiOnly) R.string.bk_folder_waits_wifi else R.string.bk_folder_waits), style = MaterialTheme.typography.bodySmall)
            }
            SwitchRow(R.string.bk_wifi, state.wifiOnly, R.string.bk_wifi_note) { auto.setWifiOnly(it) }
            if (folder.failure == BackupFailure.OLDER_FOUND) {
                Button(enabled = !busy, onClick = {
                    busy = true
                    scope.launch { found = auto.connected(); busy = false }
                }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.bk_older_show)) }
                OutlinedButton(onClick = { auto.decided() }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.bk_older_keep)) }
            } else {
                Button(enabled = !busy && !folder.isSending, onClick = { auto.sendSoon() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.bk_folder_send)) }
                OutlinedButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        found = try {
                            auto.folderCopies()
                        } catch (e: CopyException) {
                            refused = e.failure
                            null
                        }
                        busy = false
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.bk_folder_list)) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = ::choose) { Text(stringResource(R.string.bk_folder_other)) }
                TextButton(onClick = { leaving = true }) { Text(stringResource(R.string.bk_folder_leave)) }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        refused?.let { Text(stringResource(failureText(it)), color = MaterialTheme.colorScheme.error) }
        found?.let { copies ->
            if (copies.isEmpty()) Text(stringResource(R.string.bk_folder_empty), style = MaterialTheme.typography.bodySmall)
            copies.forEach { copy ->
                CopyRow(when_(copy.label.savedAt), copy.label.records, copy.size) { onRestore(RestoreSource.Folder(copy)) }
            }
        }
    }
    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false },
        title = { Text(stringResource(R.string.bk_folder_leave)) },
        text = { Text(stringResource(R.string.bk_folder_leave_note)) },
        confirmButton = {
            Button(onClick = {
                leaving = false
                found = null
                app.launch { auto.disconnect() }
            }) { Text(stringResource(R.string.bk_folder_leave)) }
        },
        dismissButton = { TextButton(onClick = { leaving = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun CopyRow(name: String, records: Int, size: Long, onOpen: () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Text(name, style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.bk_copy_size, records, sizeText(size)), style = MaterialTheme.typography.bodySmall)
    }
    TextButton(onClick = onOpen) { Text(stringResource(R.string.show)) }
}

/** Where records can come from: a copy on this phone or a file from anywhere. */
@Composable
private fun SourcesCard(auto: AutoBackup, state: AutoBackupState, onRestore: (RestoreSource) -> Unit) {
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) onRestore(RestoreSource.Chosen(uri)) }
    val copies = remember(state) { auto.copies() }
    InfoCard(R.string.bk_restore, R.drawable.art_refresh) {
        Text(stringResource(R.string.bk_restore_note), style = MaterialTheme.typography.bodySmall)
        copies.forEach { copy ->
            CopyRow(AutoBackup.timeOf(copy)?.let { when_(it) } ?: ltr(copy.name.take(16)), AutoBackup.recordsIn(copy), copy.length()) {
                onRestore(RestoreSource.OnPhone(copy))
            }
        }
        OutlinedButton(onClick = { open.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.bk_restore_file)) }
    }
}

/** A copy outside the app: it survives when the app's storage is cleared. */
@Composable
private fun FileCard(auto: AutoBackup, state: AutoBackupState, today: LocalDate) {
    val container = LocalContext.current.container
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) {
            busy = true
            container.scope.launch {
                message = if (container.backup.export(uri, password.toCharArray()) != null) R.string.backup_saved else R.string.backup_failed
                password = ""
                busy = false
            }
        }
    }
    val always = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) {
            message = if (auto.setTarget(uri)) null else R.string.auto_place_refused
            if (message == null) container.scope.launch { auto.run() }
        }
    }
    InfoCard(R.string.bk_file, R.drawable.art_scroll) {
        Text(stringResource(R.string.bk_file_note), style = MaterialTheme.typography.bodySmall)
        SecretField(R.string.backup_password, password) { password = it }
        Button(enabled = !busy && password.length >= MIN_PASSWORD, onClick = { create.launch("hamrah-$today.hamrah") }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.backup_save))
        }
        if (state.hasPassword) {
            if (state.target == null) {
                TextButton(onClick = { always.launch("hamrah-auto.hamrah") }) { Text(stringResource(R.string.bk_file_always)) }
            } else {
                Text(stringResource(R.string.auto_place_fine), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { auto.removeTarget() }) { Text(stringResource(R.string.bk_file_stop)) }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        message?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.secondary) }
    }
}

@Composable
private fun UndoCard(auto: AutoBackup, kept: Kept) {
    val scope = LocalContext.current.container.scope
    var message by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    val title = if (kept == Kept.UPDATE) R.string.bk_undo_update else R.string.bk_undo
    InfoCard(title, R.drawable.art_hourglass) {
        Text(stringResource(message ?: if (kept == Kept.UPDATE) R.string.bk_undo_update_note else R.string.bk_undo_note))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    message = if (auto.goBack(kept)) R.string.bk_undo_done else R.string.bk_undo_failed
                    busy = false
                }
            }) { Text(stringResource(title)) }
            TextButton(enabled = !busy, onClick = { auto.forget(kept) }) { Text(stringResource(R.string.bk_undo_forget)) }
        }
    }
}

internal sealed interface RestoreSource {
    class OnPhone(val file: File) : RestoreSource
    class Folder(val copy: CloudCopy) : RestoreSource
    class Chosen(val uri: Uri) : RestoreSource
}

/** Password, then a look at what would change, then the decision. Until then nothing on the phone is touched. */
@Composable
private fun RestoreCard(source: RestoreSource, state: AutoBackupState, onClose: () -> Unit) {
    val context = LocalContext.current
    val container = context.container
    val auto = container.autoBackup
    val scope = rememberCoroutineScope()
    var typed by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }
    var opened by remember { mutableStateOf<OpenedBackup?>(null) }
    var mode by remember { mutableStateOf(RestoreMode.MERGE) }
    var parts by remember { mutableStateOf<List<PartPreview>?>(null) }
    var asking by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    // What was unpacked is readable and goes away with this page.
    DisposableEffect(Unit) { onDispose { opened?.close() } }
    LaunchedEffect(opened, mode) { parts = opened?.let { container.backup.preview(it, mode) } }

    fun open() {
        busy = true
        message = null
        scope.launch {
            val opening = when (source) {
                is RestoreSource.OnPhone -> auto.open(source.file, typed)
                is RestoreSource.Chosen -> container.backup.open(source.uri, typed.toCharArray())
                is RestoreSource.Folder -> try {
                    val file = auto.fetch(source.copy)
                    auto.open(file, typed).also { file.delete() }
                } catch (e: CopyException) {
                    message = failureText(e.failure)
                    null
                }
            }
            opened = opening?.backup
            opening?.problem?.let { message = restoreMessage(it) }
            busy = false
        }
    }

    fun restore(backup: OpenedBackup) {
        busy = true
        container.scope.launch {
            val worked = auto.remember(Kept.RESTORE) && container.backup.restore(backup, mode)
            message = if (worked) R.string.bk_restore_done else R.string.bk_restore_failed
            done = worked
            if (worked && source is RestoreSource.Folder) auto.decided()
            busy = false
        }
    }

    InfoCard(R.string.bk_restore, R.drawable.art_refresh) {
        val backup = opened
        if (backup == null) {
            SecretField(R.string.backup_password, typed) { typed = it }
            if (state.hasPassword && source !is RestoreSource.Chosen) Text(stringResource(R.string.bk_password_known), style = MaterialTheme.typography.bodySmall)
            val ready = typed.length >= MIN_PASSWORD || (typed.isEmpty() && state.hasPassword && source !is RestoreSource.Chosen)
            Button(enabled = !busy && ready, onClick = ::open, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.bk_look_inside)) }
        } else if (!done) {
            backup.data.savedAt?.let { Text(stringResource(R.string.bk_made_at, when_(it))) }
            Segments(RestoreMode.entries, mode, { stringResource(if (it == RestoreMode.MERGE) R.string.bk_merge else R.string.bk_replace) }) { mode = it }
            Text(stringResource(if (mode == RestoreMode.MERGE) R.string.bk_merge_note else R.string.bk_replace_note), style = MaterialTheme.typography.bodySmall)
            parts?.let { PreviewTable(it, mode) }
            Text(stringResource(R.string.bk_restore_sharing), style = MaterialTheme.typography.bodySmall)
            Button(enabled = !busy && parts != null, onClick = { if (mode == RestoreMode.REPLACE) asking = true else restore(backup) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.bk_restore_do))
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        message?.let { Text(stringResource(it), color = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error) }
        TextButton(enabled = !busy, onClick = onClose) { Text(stringResource(if (done) R.string.continue_button else R.string.cancel)) }
    }
    val backup = opened
    if (asking && backup != null) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(stringResource(R.string.bk_replace)) },
        text = { Text(stringResource(R.string.bk_replace_sure, parts.orEmpty().sumOf { it.onlyHere })) },
        confirmButton = {
            Button(onClick = {
                asking = false
                restore(backup)
            }) { Text(stringResource(R.string.bk_replace)) }
        },
        dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun PreviewTable(parts: List<PartPreview>, mode: RestoreMode) {
    @Composable
    fun Line(name: String, values: List<String>, strong: Boolean = false) = Row(Modifier.fillMaxWidth()) {
        val style = if (strong) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodySmall
        Text(name, Modifier.weight(1.6f), style = style)
        values.forEach { Text(it, Modifier.weight(1f), style = style, textAlign = TextAlign.End) }
    }
    val last = stringResource(if (mode == RestoreMode.MERGE) R.string.bk_col_kept else R.string.bk_col_removed)
    Line("", listOf(stringResource(R.string.bk_col_copy), stringResource(R.string.bk_col_new), stringResource(R.string.bk_col_changed), last), strong = true)
    parts.filter { it.inBackup + it.here > 0 }.forEach {
        Line(stringResource(partLabel(it.part)), listOf(it.inBackup, it.new, it.changed, it.onlyHere).map { number -> ltr("$number") })
    }
}

internal fun restoreMessage(result: RestoreResult) = when (result) {
    RestoreResult.DONE -> R.string.restore_done
    RestoreResult.UNREADABLE -> R.string.restore_unreadable
    RestoreResult.OTHER_PERSON -> R.string.restore_other_person
    RestoreResult.NEWER_APP_NEEDED -> R.string.restore_newer_app
}