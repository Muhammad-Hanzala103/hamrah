// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.BuildConfig
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.debug.PreviewTools
import app.hamrah.prayer.sync.CloudAnswer
import app.hamrah.prayer.sync.SignInResult
import app.hamrah.prayer.sync.SyncOutcome
import kotlinx.coroutines.launch

internal fun signInMessage(result: SignInResult?): Int? = when (result) {
    null, SignInResult.DONE, SignInResult.SWITCHED -> null
    SignInResult.RESTORED -> R.string.records_back
    SignInResult.NO_DRIVE -> R.string.drive_failed
    SignInResult.FAILED -> R.string.sign_in_failed
    SignInResult.OFFLINE -> R.string.sync_offline
    SignInResult.NO_BROWSER -> R.string.no_browser
}

/** The ways to sign in that this build offers. What comes back from the browser is taken up by the main activity. */
@Composable
internal fun SignInButtons() {
    val context = LocalContext.current
    val sync = context.container.sync
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<Int?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        GoldButton(stringResource(R.string.sign_in_google), { message = signInMessage(sync.openSignIn()) }, Modifier.fillMaxWidth())
        Text(stringResource(R.string.sign_in_browser) + "\n" + stringResource(R.string.sign_in_drive), style = MaterialTheme.typography.bodySmall)
        if (BuildConfig.SIGN_IN_BY_EMAIL) {
            var email by rememberSaveable { mutableStateOf("") }
            var code by rememberSaveable { mutableStateOf("") }
            var sent by rememberSaveable { mutableStateOf(false) }
            OutlinedTextField(
                email, { email = it.trim().take(120) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.your_email)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            )
            OutlinedButton(enabled = "@" in email, onClick = {
                scope.launch {
                    message = signInMessage(sync.sendCode(email))
                    sent = message == null
                }
            }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sign_in_send_code)) }
            if (sent) {
                OutlinedTextField(
                    code, { typed -> code = typed.filter(Char::isDigit).take(8) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.sign_in_code)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                Button(enabled = code.length >= 6, onClick = {
                    scope.launch {
                        val result = sync.checkCode(email, code)
                        if (result == SignInResult.SWITCHED) restartApp(context) else message = signInMessage(result)
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sign_in)) }
            }
        }
        message?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
    }
}

/** Everything about the account in one place. */
@Composable
fun AccountPage(owner: Person, settings: Settings, onOpen: (Page, String?) -> Unit) {
    val container = LocalContext.current.container
    val sync by container.sync.state.collectAsStateWithLifecycle()
    PageColumn {
        HamrahCard(padding = 18.dp) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ProfilePhoto(settings.profile, 72.dp)
                Column(Modifier.weight(1f)) {
                    Text(callName(settings.profile), style = MaterialTheme.typography.headlineSmall)
                    TextButton(onClick = { onOpen(Page.PROFILE, null) }) { Text(stringResource(R.string.edit_profile)) }
                }
            }
        }
        SyncCard(owner)
        if (sync.account != null) {
            RecoveryCard()
            KeepCard(settings)
        }
        listOf(Page.GROUPS, Page.SHARING, Page.BACKUP, Page.LOCK).forEach { page ->
            HamrahCard(onClick = { onOpen(page, null) }, padding = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Art(page.art, 36.dp)
                    Text(stringResource(page.title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Icon(Glyphs.Forward, null)
                }
            }
        }
        if (!container.active.isPreview) {
            ProfilesCard()
            if (sync.account != null) LeaveCard()
        }
        PreviewTools.PreviewCard()
    }
}

/** The key to everything on the server. It exists on the phones of its owner, in their own Drive if they allow it, and on paper. */
@Composable
private fun RecoveryCard() {
    val context = LocalContext.current
    val sync = context.container.sync
    val state by sync.state.collectAsStateWithLifecycle()
    var shown by remember { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }
    val code = sync.recoveryCode ?: return
    InfoCard(R.string.recovery_title, R.drawable.art_key) {
        Text(stringResource(if (state.inDrive) R.string.recovery_in_drive else R.string.recovery_note), style = MaterialTheme.typography.bodySmall)
        if (state.codeUnsaved) Text(stringResource(R.string.recovery_unsaved), color = MaterialTheme.colorScheme.error)
        if (!state.inDrive) OutlinedButton({ message = signInMessage(sync.openSignIn()) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.drive_keep)) }
        message?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        val text = shown
        if (text == null) {
            Button(onClick = { asking = true }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.recovery_show)) }
        } else {
            SelectionContainer { Text(ltr(text), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.secondary) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    sync.codeWasSaved()
                    shown = null
                }) { Text(stringResource(R.string.recovery_saved)) }
                TextButton(onClick = { shown = null }) { Text(stringResource(R.string.hide)) }
            }
        }
    }
    if (asking) Reauthenticate({ asking = false }) {
        asking = false
        shown = code
    }
}

/** On a new phone, when the key was not in the Drive of the owner: the records are there, but only the code opens them. */
@Composable
internal fun CodeCard() {
    val container = LocalContext.current.container
    val sync = container.sync
    val scope = rememberCoroutineScope()
    var typed by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf<Int?>(null) }
    var anew by remember { mutableStateOf(false) }
    Text(stringResource(R.string.code_needed), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.code_needed_note), style = MaterialTheme.typography.bodySmall)
    OutlinedButton({ message = signInMessage(sync.openSignIn()) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.drive_look)) }
    OutlinedTextField(
        typed, { typed = it.take(40) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.recovery_title)) }, singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
    )
    Button(enabled = typed.isNotBlank(), onClick = {
        scope.launch { message = if (sync.enterCode(typed)) null else R.string.code_wrong }
    }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.continue_button)) }
    TextButton(onClick = { anew = true }) { Text(stringResource(R.string.code_lost)) }
    message?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
    if (anew) YesNo(R.string.code_anew, R.string.code_anew_note, { anew = false }) { scope.launch { message = answerText(sync.startAgain()) } }
}

/** Health is on this phone only, unless its owner wants it on the next one, too. */
@Composable
private fun KeepCard(settings: Settings) {
    val container = LocalContext.current.container
    HamrahCard {
        SwitchRow(R.string.keep_health, settings.keepHealth, if (settings.isWoman) R.string.keep_health_note_fasts else R.string.keep_health_note) { on ->
            container.scope.launch {
                container.settings.setKeepHealth(on)
                container.sync.request()
            }
        }
    }
}

/** Several people may share one phone, each with their own records. */
@Composable
private fun ProfilesCard() {
    val context = LocalContext.current
    val container = context.container
    val scope = rememberCoroutineScope()
    val active = container.active
    var adding by remember { mutableStateOf(false) }
    fun change(suffix: String) = scope.launch {
        container.lockAll()
        container.rest()
        active.switchTo(suffix)
        restartApp(context)
    }
    InfoCard(R.string.profiles_title, R.drawable.art_person) {
        Text(stringResource(R.string.profiles_note), style = MaterialTheme.typography.bodySmall)
        active.profiles.filter { it.suffix != active.suffix }.forEach { profile ->
            OutlinedButton(onClick = { change(profile.suffix) }, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.switch_to, profile.name.ifBlank { stringResource(R.string.profile_number, active.profiles.indexOf(profile) + 1) }))
            }
        }
        TextButton(onClick = { adding = true }) { Text(stringResource(R.string.profile_add)) }
    }
    if (adding) YesNo(R.string.profile_add, R.string.profile_add_note, { adding = false }) { change(active.newProfile()) }
}

/** Signing out, and deleting the account. */
@Composable
private fun LeaveCard() {
    val container = LocalContext.current.container
    val scope = rememberCoroutineScope()
    val sync by container.sync.state.collectAsStateWithLifecycle()
    var leaving by remember { mutableStateOf<Int?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var sure by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }
    InfoCard(R.string.account_end, R.drawable.art_lock) {
        Button(onClick = { scope.launch { leaving = container.sync.waiting() } }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.sign_out)) }
        TextButton(enabled = !busy, onClick = { deleting = true }) { Text(stringResource(R.string.account_delete), color = MaterialTheme.colorScheme.error) }
        message?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
    }
    if (deleting) YesNo(R.string.account_delete, R.string.account_delete_note, { deleting = false }) { sure = true }
    if (sure) Reauthenticate({ sure = false }) {
        sure = false
        busy = true
        scope.launch {
            val answer = container.sync.deleteAccount()
            message = if (answer == CloudAnswer.DONE) null else answerText(answer)
            busy = false
        }
    }
    leaving?.let { waiting ->
        AlertDialog(
            onDismissRequest = { leaving = null },
            title = { Text(stringResource(R.string.sign_out)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.sign_out_note))
                    if (sync.codeUnsaved) Text(stringResource(R.string.recovery_unsaved), color = MaterialTheme.colorScheme.error)
                    if (waiting > 0) {
                        Text(stringResource(R.string.sign_out_waiting, waiting), color = MaterialTheme.colorScheme.error)
                        TextButton(enabled = !sync.running, onClick = {
                            scope.launch {
                                container.sync.run()
                                leaving = container.sync.waiting()
                            }
                        }) { Text(stringResource(R.string.sign_out_sync_first)) }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    leaving = null
                    container.scope.launch { container.sync.signOut() }
                }) { Text(stringResource(R.string.sign_out)) }
            },
            dismissButton = { TextButton(onClick = { leaving = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

internal fun outcomeLabel(outcome: SyncOutcome) = when (outcome) {
    SyncOutcome.DONE -> R.string.sync_done
    SyncOutcome.FILES_PENDING -> R.string.sync_files_pending
    SyncOutcome.OFFLINE -> R.string.sync_offline
    SyncOutcome.REFUSED -> R.string.sync_refused
    SyncOutcome.FAILED -> R.string.sync_failed
    SyncOutcome.SIGNED_OUT -> R.string.sync_signed_out
    SyncOutcome.NEEDS_CODE -> R.string.code_needed
    SyncOutcome.WAITS_FOR_GUARDIAN -> R.string.child_waits
}
