// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.BuildConfig
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.data.TextLanguage
import app.hamrah.prayer.update.AfterUpdate
import app.hamrah.prayer.update.FolderOutcome
import app.hamrah.prayer.update.Release
import app.hamrah.prayer.update.Safety
import app.hamrah.prayer.update.UpdatePhase
import app.hamrah.prayer.update.UpdateState
import kotlinx.coroutines.launch

/** Shown once for a new version. After "Later" it rests for three days and stays in the settings all the time. */
@Composable
internal fun UpdateOffer(onOpen: () -> Unit) {
    val container = LocalContext.current.container
    val updates = container.updates
    val state by updates.state.collectAsStateWithLifecycle()
    val release = state.release ?: return
    if (state.postponed || state.phase != UpdatePhase.AVAILABLE) return
    AlertDialog(
        onDismissRequest = updates::postpone,
        title = { Text(stringResource(R.string.update_offer, release.versionName)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ReleaseNotes(release)
                CopiesNow()
            }
        },
        confirmButton = {
            Button(onClick = {
                updates.postpone()
                container.scope.launch { container.beforeUpdate.prepare() }
                onOpen()
            }) { Text(stringResource(R.string.update_now)) }
        },
        dismissButton = { TextButton(onClick = updates::postpone) { Text(stringResource(R.string.update_later)) } },
    )
}

@Composable
private fun ReleaseNotes(release: Release) {
    Text(stringResource(R.string.update_facts, release.versionName), style = MaterialTheme.typography.titleSmall)
    // Written for GitHub; the signs for headings and bold letters say nothing here.
    val notes = remember(release) { release.body.replace("\r", "").replace(Regex("(?m)^#+ *|\\*\\*|`"), "").trim() }
    if (notes.isNotEmpty()) Text(notes)
    Text(stringResource(R.string.update_keeps_records), style = MaterialTheme.typography.bodySmall)
}

/** How old the copies are, so that nobody takes an old one for today's. */
@Composable
private fun CopiesNow() {
    val copies by LocalContext.current.container.autoBackup.state.collectAsStateWithLifecycle()
    val never = stringResource(R.string.auto_never)
    InfoRow(stringResource(R.string.update_copy_phone), copies.savedAt?.let { when_(it) } ?: never)
    InfoRow(
        stringResource(R.string.bk_folder),
        when {
            copies.folder.name == null -> stringResource(R.string.update_folder_none)
            else -> copies.folder.sentAt?.let { when_(it) } ?: never
        },
    )
    if (copies.folder.name != null && copies.folder.isWaiting) {
        Text(stringResource(R.string.update_folder_behind), color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun UpdatePage() {
    val container = LocalContext.current.container
    val updates = container.updates
    val state by updates.state.collectAsStateWithLifecycle()
    val safety by container.beforeUpdate.state.collectAsStateWithLifecycle()
    val compared by produceState<AfterUpdate?>(null) { value = container.beforeUpdate.compare() }
    PageColumn {
        InfoCard(R.string.update_title, R.drawable.art_refresh) {
            Text(stringResource(R.string.update_installed, BuildConfig.VERSION_NAME))
            compared?.let { InfoRow(stringResource(R.string.update_compared), ltr("${it.before} → ${it.now}")) }
            when {
                !updates.isConfigured -> Text(stringResource(R.string.update_not_set_up), style = MaterialTheme.typography.bodySmall)
                else -> Checking(state)
            }
        }
        val release = state.release
        if (release != null) {
            InfoCard(R.string.update_new, R.drawable.art_gift) { ReleaseNotes(release) }
            SafetyCard(safety)
            InstallCard(safety)
        }
        if (updates.isConfigured) {
            HamrahCard { SwitchRow(R.string.update_daily, state.isAutomatic, R.string.update_daily_note, onChange = updates::setAutomatic) }
        }
    }
}

@Composable
private fun Checking(state: UpdateState) {
    val container = LocalContext.current.container
    when (state.phase) {
        UpdatePhase.CHECKING -> Text(stringResource(R.string.loading))
        UpdatePhase.UP_TO_DATE -> Text(stringResource(R.string.update_none))
        UpdatePhase.CHECK_FAILED -> Text(stringResource(R.string.update_check_failed), color = MaterialTheme.colorScheme.error)
        else -> Unit
    }
    OutlinedButton(
        enabled = state.phase != UpdatePhase.CHECKING,
        onClick = { container.scope.launch { container.updates.check() } },
    ) { Text(stringResource(R.string.update_check)) }
}

/** First step: the copies. */
@Composable
private fun SafetyCard(safety: Safety) {
    val container = LocalContext.current.container
    InfoCard(R.string.update_step_copy, R.drawable.art_shield) {
        CopiesNow()
        if (safety.running) {
            Text(stringResource(R.string.update_copying))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        safety.snapshot?.let { worked ->
            Text(
                stringResource(if (worked) R.string.update_snapshot_done else R.string.update_snapshot_failed),
                color = if (worked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        }
        safety.folder?.let { outcome ->
            Text(
                stringResource(
                    when (outcome) {
                        FolderOutcome.SAVED -> R.string.update_folder_done
                        FolderOutcome.NOT_CONNECTED -> R.string.update_folder_missing
                        FolderOutcome.WAITS_FOR_WIFI -> R.string.update_folder_wifi
                        FolderOutcome.FAILED -> R.string.update_folder_failed
                    },
                ),
                color = if (outcome == FolderOutcome.SAVED) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        }
        val again = safety.isDone && (safety.snapshot == false || safety.folder != FolderOutcome.SAVED)
        if (!safety.isDone || again) {
            Button(enabled = !safety.running, onClick = { container.scope.launch { container.beforeUpdate.prepare() } }) {
                Text(stringResource(if (again) R.string.update_copy_again else R.string.update_copy_now))
            }
        }
    }
}

/** Second step. Without a copy on this phone it does not go on; a missing one outside is the owner's decision. */
@Composable
private fun InstallCard(safety: Safety) {
    val context = LocalContext.current
    val updates = context.container.updates
    var noBrowser by remember { mutableStateOf(false) }
    InfoCard(R.string.update_step_install, R.drawable.art_refresh) {
        Text(stringResource(R.string.update_install_note), style = MaterialTheme.typography.bodySmall)
        if (safety.snapshot != true) Text(stringResource(R.string.update_copy_first), color = MaterialTheme.colorScheme.secondary)
        Button(enabled = safety.snapshot == true && !safety.running, onClick = { noBrowser = !updates.openPage(context) }) {
            Text(stringResource(R.string.update_open))
        }
        if (noBrowser) Text(stringResource(R.string.no_browser), color = MaterialTheme.colorScheme.error)
    }
}
