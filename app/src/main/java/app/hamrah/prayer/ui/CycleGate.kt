// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import android.net.Uri
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.secure.FingerState
import app.hamrah.prayer.secure.Fingerprint
import app.hamrah.prayer.secure.PinResult
import app.hamrah.prayer.secure.PrivateVault
import app.hamrah.prayer.secure.VaultState
import app.hamrah.prayer.share.DoctorReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What must outlive the locked screen while a file is being chosen. Never anything readable. */
internal class CycleFiles(
    val save: (ByteArray) -> Unit, val pick: () -> Unit, val picked: ByteArray?, val clear: () -> Unit, val show: (ByteArray) -> Unit,
    val savePdf: (ByteArray) -> Unit,
)

/**
 * The private area. It opens only with its own PIN, or a fingerprint after that, and closes when
 * the page is left, the app is left, the screen goes dark or nothing was touched for a while.
 * Screenshots and the picture in the app switcher are blocked.
 */
@Composable
fun CycleScreen(settings: Settings, onOpen: (Page) -> Unit) {
    val context = LocalContext.current
    val container = context.container
    val vault = container.vault
    val state by vault.state.collectAsStateWithLifecycle()
    val data by container.cycle.data.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()

    // Only a preview with invented records may be photographed; release builds have no preview.
    val secure = !container.active.isPreview
    DisposableEffect(activity) {
        if (secure) activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            container.cycle.close()
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    // Above the lock, because choosing a file leaves the app and locks the area.
    var toSave by remember { mutableStateOf<ByteArray?>(null) }
    var picked by remember { mutableStateOf<ByteArray?>(null) }
    fun write(uri: Uri?) {
        val bytes = toSave
        toSave = null
        if (uri != null && bytes != null) {
            container.scope.launch(Dispatchers.IO) { context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } }
        }
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream"), ::write)
    val createPdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf"), ::write)
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                picked = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }
            }
        }
    }
    // The name of the file says nothing about its contents.
    val files = CycleFiles(
        save = { toSave = it; create.launch("private-copy.hamrah") },
        pick = { open.launch(arrayOf("*/*")) },
        picked = picked,
        clear = { picked = null },
        show = { picked = it },
        savePdf = { toSave = it; createPdf.launch("report.pdf") },
    )

    when (state) {
        VaultState.NEW -> CycleSetup(vault)
        VaultState.LOCKED -> CycleLock(vault)
        VaultState.DAMAGED -> PageColumn { PageCard(R.drawable.art_lock) { Text(stringResource(R.string.cy_damaged)) } }
        VaultState.OPEN -> {
            LaunchedEffect(Unit) {
                // A report that was handed to another app is not needed any longer.
                withContext(Dispatchers.IO) { DoctorReport.clean(context) }
                container.cycle.open()
            }
            var touched by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
            LaunchedEffect(Unit) {
                while (true) {
                    delay(5_000)
                    if (SystemClock.elapsedRealtime() - touched > vault.idleMinutes * 60_000L) container.cycle.close()
                }
            }
            Box(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent(PointerEventPass.Initial)
                            touched = SystemClock.elapsedRealtime()
                        }
                    }
                },
            ) { data?.let { CycleContent(it, settings, files, onOpen) } }
        }
    }
}

/** First use: what the area does, then a PIN of her own. There is no preset one. */
@Composable
private fun CycleSetup(vault: PrivateVault) {
    val context = LocalContext.current
    val container = context.container
    var choosing by remember { mutableStateOf(false) }
    if (!choosing) {
        PageColumn {
            PageCard(R.drawable.art_lock) {
                Text(stringResource(R.string.cy_setup_1))
                Text(stringResource(R.string.cy_setup_2))
                Text(stringResource(R.string.cy_setup_3), color = MaterialTheme.colorScheme.secondary)
                GoldButton(stringResource(R.string.cy_choose_pin), { choosing = true }, Modifier.fillMaxWidth())
            }
        }
        return
    }
    val enroll = fingerEnrollment(vault::cipherForNewFinger) { cipher -> container.scope.launch { vault.setFinger(cipher) } }
    NewPin { pin ->
        container.scope.launch(Dispatchers.Main) {
            // The fingerprint is offered right away; the prompt can be closed.
            if (vault.create(pin) && Fingerprint.state(context) == FingerState.READY) enroll()
        }
    }
}

/** Asks for a new PIN twice. */
@Composable
private fun NewPin(onPin: (String) -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<Int?>(null) }
    var weak by remember { mutableStateOf<String?>(null) }
    weak?.let { pin ->
        AlertDialog(
            onDismissRequest = { weak = null },
            text = { Text(stringResource(R.string.cy_weak_pin)) },
            confirmButton = { TextButton(onClick = { first = pin; weak = null }) { Text(stringResource(R.string.cy_weak_anyway)) } },
            dismissButton = { TextButton(onClick = { weak = null }) { Text(stringResource(R.string.cy_weak_other)) } },
        )
    }
    PinPad(stringResource(if (first == null) R.string.cy_choose_pin else R.string.lock_repeat), message?.let { stringResource(it) }) { pin ->
        val before = first
        message = null
        when {
            before == null && PrivateVault.isWeak(pin) -> weak = pin
            before == null -> first = pin
            before == pin -> onPin(pin)
            else -> {
                first = null
                message = R.string.lock_mismatch
            }
        }
    }
}

@Composable
private fun CycleLock(vault: PrivateVault) {
    val context = LocalContext.current
    val activity = LocalActivity.current as? FragmentActivity
    val scope = rememberCoroutineScope()
    val hasFinger by vault.hasFinger.collectAsStateWithLifecycle()
    val prompt = stringResource(R.string.cy_unlock)
    val usePin = stringResource(R.string.lock_use_pin)
    val finger = hasFinger && Fingerprint.state(context) == FingerState.READY
    var changed by remember { mutableStateOf(false) }
    fun askFinger() {
        scope.launch {
            val cipher = vault.cipherForFinger()
            if (cipher == null) changed = true
            else activity?.let { Fingerprint.ask(it, prompt, usePin, cipher) { released -> vault.unlock(released) } }
        }
    }
    LaunchedEffect(Unit) { if (finger) askFinger() }
    CheckedPin(prompt, vault::unlock, note = if (changed) stringResource(R.string.cy_finger_changed) else null) {}
    if (finger) {
        Box(Modifier.fillMaxSize().padding(bottom = 20.dp), contentAlignment = Alignment.BottomCenter) {
            TextButton(onClick = ::askFinger) { Text(stringResource(R.string.lock_use_finger)) }
        }
    }
}

/** A PIN that is checked, with the wait after wrong ones. */
@Composable
internal fun CheckedPin(title: String, check: suspend (String) -> PinResult, note: String? = null, onRight: () -> Unit) {
    val vault = LocalContext.current.container.vault
    val scope = rememberCoroutineScope()
    var wrong by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var wait by remember { mutableLongStateOf(vault.waitSeconds()) }
    LaunchedEffect(wait > 0) {
        while (wait > 0) {
            delay(1000)
            wait = vault.waitSeconds()
        }
    }
    val message = when {
        wait > 0 -> stringResource(R.string.lock_wait, wait.toInt())
        busy -> stringResource(R.string.loading)
        wrong -> stringResource(R.string.lock_wrong)
        else -> note
    }
    PinPad(title, message, enabled = wait == 0L && !busy) { pin ->
        busy = true
        scope.launch {
            val right = check(pin) == PinResult.RIGHT
            busy = false
            wrong = !right
            wait = vault.waitSeconds()
            if (right) onRight()
        }
    }
}

@Composable
private fun PinPad(title: String, message: String?, enabled: Boolean = true, onPin: (String) -> Unit) {
    var pin by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        PinDots(pin.length, PrivateVault.PIN_LENGTH)
        Text(message.orEmpty(), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        Keypad(enabled && pin.length < PrivateVault.PIN_LENGTH, { pin = pin.dropLast(1) }) { digit ->
            pin += digit
            if (pin.length == PrivateVault.PIN_LENGTH) {
                onPin(pin)
                pin = ""
            }
        }
    }
}

/** Once more the PIN, before something that cannot be taken back or that others will see. */
@Composable
internal fun PinDialog(onClose: () -> Unit, onRight: () -> Unit) {
    val vault = LocalContext.current.container.vault
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = {},
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
        text = {
            CheckedPin(stringResource(R.string.cy_unlock), vault::confirm) {
                onClose()
                onRight()
            }
        },
    )
}

@Composable
internal fun ChangePinDialog(onClose: () -> Unit) {
    val vault = LocalContext.current.container.vault
    val scope = rememberCoroutineScope()
    var old by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = {},
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
        text = {
            val known = old
            if (known == null) {
                CheckedPin(stringResource(R.string.cy_old_pin), { pin -> vault.confirm(pin).also { if (it == PinResult.RIGHT) old = pin } }) {}
            } else {
                NewPin { new ->
                    scope.launch {
                        vault.changePin(known, new)
                        onClose()
                    }
                }
            }
        },
    )
}