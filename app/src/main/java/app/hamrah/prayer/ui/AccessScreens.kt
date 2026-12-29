// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.saveable.rememberSaveable
import app.hamrah.prayer.data.Birthdays
import app.hamrah.prayer.data.Gender
import app.hamrah.prayer.data.Settings
import java.time.LocalDate
import android.app.Activity
import android.app.KeyguardManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.PinGuard
import app.hamrah.prayer.secure.FingerState
import app.hamrah.prayer.secure.Fingerprint
import app.hamrah.prayer.sync.SignInResult
import javax.crypto.Cipher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * First start: a few things about whoever uses the app, all of them optional. They stay on this phone. An account is only
 * needed for groups and for a second phone.
 */
@Composable
fun WelcomeScreen(settings: Settings) {
    val container = LocalContext.current.container
    val sync by container.sync.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val today = remember { LocalDate.now() }
    var name by rememberSaveable { mutableStateOf("") }
    var gender by rememberSaveable { mutableStateOf<Gender?>(null) }
    var born by remember { mutableStateOf<LocalDate?>(null) }
    var message by remember { mutableStateOf<Int?>(null) }
    fun begin(signIn: Boolean) = scope.launch {
        container.settings.updateProfile { it.copy(nickname = name.trim(), gender = gender, birthDate = born) }
        container.active.setName(name.trim())
        if (signIn) message = signInMessage(container.sync.openSignIn())
        container.settings.setStarted()
    }
    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LanguageButton(Modifier.align(Alignment.End))
        Art(R.drawable.art_logo, 150.dp)
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.displayMedium)
        Text(stringResource(R.string.welcome_line), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (sync.configured) HamrahCard {
            Text(stringResource(R.string.welcome_again), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.welcome_again_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = { begin(true) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.welcome_again_do)) }
        }
        HamrahCard {
            Text(stringResource(R.string.welcome_about), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.welcome_about_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(name, { name = it.take(30) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.nickname)) }, singleLine = true)
            DateButton(R.string.birth_date, born) { if (it < today) born = it }
            if (born?.let { Birthdays.age(it, today) < Birthdays.CHILD_UNTIL } == true) Text(stringResource(R.string.welcome_child), style = MaterialTheme.typography.bodySmall)
            Segments(listOf(Gender.MALE, Gender.FEMALE, null), gender, { stringResource(genderLabel(it)) }) { gender = it }
            Text(stringResource(R.string.gender_why), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FollowPlace(settings)
        if (sync.configured) {
            GoldButton(stringResource(R.string.sign_in_google), { begin(true) }, Modifier.fillMaxWidth())
            OutlinedButton(onClick = { begin(false) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.welcome_without)) }
            Text(stringResource(R.string.sign_in_why), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
        } else {
            GoldButton(stringResource(R.string.continue_button), { begin(false) }, Modifier.fillMaxWidth())
        }
        message?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
    }
}

/** Asks for the PIN of the app once more, with the same waiting time after wrong ones. */
@Composable
internal fun AppPin(prompt: String, onRight: () -> Unit) {
    val lock = LocalContext.current.container.lock
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    var wait by remember { mutableLongStateOf(lock.waitSeconds()) }
    LaunchedEffect(wait > 0) {
        while (wait > 0) {
            delay(1000)
            wait = lock.waitSeconds()
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(prompt, style = MaterialTheme.typography.titleMedium)
        PinDots(pin.length, PinGuard.PIN_LENGTH)
        Text(
            when {
                wait > 0 -> stringResource(R.string.lock_wait, wait.toInt())
                wrong -> stringResource(R.string.lock_wrong)
                else -> ""
            },
            color = MaterialTheme.colorScheme.error,
        )
        Keypad(enabled = wait == 0L && pin.length < PinGuard.PIN_LENGTH, onDelete = { pin = pin.dropLast(1) }) { digit ->
            wrong = false
            pin += digit
            if (pin.length == PinGuard.PIN_LENGTH) scope.launch {
                if (lock.unlock(pin)) {
                    onRight()
                } else {
                    wrong = true
                    wait = lock.waitSeconds()
                }
                pin = ""
            }
        }
    }
}

@Suppress("DEPRECATION") // The replacement needs an extra library and offers nothing more here.
@Composable
fun LockScreen() {
    val context = LocalContext.current
    val lock = context.container.lock
    val state by lock.state.collectAsStateWithLifecycle()
    val keyguard = remember { context.getSystemService(KeyguardManager::class.java) }
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    var wait by remember { mutableLongStateOf(lock.waitSeconds()) }
    val prompt = stringResource(R.string.lock_enter)
    val usePin = stringResource(R.string.lock_use_pin)
    val phoneLock = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // Whoever forgot the PIN proves to own the phone, then sets a new one.
        if (it.resultCode == Activity.RESULT_OK) lock.remove()
    }
    val activity = LocalActivity.current as? FragmentActivity
    val finger = state.biometric && Fingerprint.state(context) == FingerState.READY
    fun askFinger() {
        val cipher = lock.cipherForFinger() ?: return
        activity?.let { Fingerprint.ask(it, prompt, usePin, cipher, lock::unlock) }
    }

    LaunchedEffect(Unit) { if (finger) askFinger() }
    LaunchedEffect(wait > 0) {
        while (wait > 0) {
            delay(1000)
            wait = lock.waitSeconds()
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Art(R.drawable.art_lock, 150.dp)
        Text(prompt, style = MaterialTheme.typography.headlineSmall)
        PinDots(pin.length, PinGuard.PIN_LENGTH)
        Text(
            when {
                wait > 0 -> stringResource(R.string.lock_wait, wait.toInt())
                wrong -> stringResource(R.string.lock_wrong)
                else -> ""
            },
            color = MaterialTheme.colorScheme.error,
        )
        Keypad(enabled = wait == 0L && pin.length < PinGuard.PIN_LENGTH, onDelete = { pin = pin.dropLast(1) }) { digit ->
            wrong = false
            pin += digit
            if (pin.length == PinGuard.PIN_LENGTH) {
                scope.launch {
                    if (!lock.unlock(pin)) {
                        wrong = true
                        wait = lock.waitSeconds()
                    }
                    pin = ""
                }
            }
        }
        if (finger) TextButton(onClick = ::askFinger) { Text(stringResource(R.string.lock_use_finger)) }
        if (keyguard.isDeviceSecure) {
            TextButton(onClick = {
                keyguard.createConfirmDeviceCredentialIntent(null, null)?.let(phoneLock::launch)
            }) { Text(stringResource(R.string.lock_forgot)) }
        }
    }
}

@Composable
fun LockPage() {
    val context = LocalContext.current
    val lock = context.container.lock
    val state by lock.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var choosing by remember { mutableStateOf(false) }
    var first by remember { mutableStateOf<String?>(null) }
    var pin by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<Int?>(null) }
    // Someone who wants the fingerprint first needs a PIN; the prompt follows right after it.
    var wantFinger by remember { mutableStateOf(false) }
    val enroll = fingerEnrollment(lock::cipherForNewFinger, lock::setFinger)
    // The present PIN comes first, so that an open phone in other hands does not lose its lock.
    var asking by remember { mutableStateOf<(() -> Unit)?>(null) }
    asking?.let { action -> Reauthenticate({ asking = null }) { asking = null; action() } }

    PageColumn {
        if (choosing) {
            Column(
                Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Text(
                    stringResource(if (first == null) R.string.lock_choose else R.string.lock_repeat),
                    style = MaterialTheme.typography.titleLarge,
                )
                PinDots(pin.length, PinGuard.PIN_LENGTH)
                Keypad(enabled = pin.length < PinGuard.PIN_LENGTH, onDelete = { pin = pin.dropLast(1) }) { digit ->
                    message = null
                    pin += digit
                    if (pin.length == PinGuard.PIN_LENGTH) {
                        val entered = pin
                        pin = ""
                        if (first == null) {
                            first = entered
                        } else if (first == entered) {
                            scope.launch {
                                lock.setPin(entered)
                                choosing = false
                                first = null
                                if (wantFinger) enroll()
                                wantFinger = false
                            }
                        } else {
                            first = null
                            message = R.string.lock_mismatch
                        }
                    }
                }
                message?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = {
                    choosing = false
                    first = null
                    pin = ""
                }) { Text(stringResource(R.string.cancel)) }
            }
            return@PageColumn
        }
        PageCard(R.drawable.art_lock) {
            Text(stringResource(R.string.lock_note), color = MaterialTheme.colorScheme.onSurfaceVariant)
            GoldButton(stringResource(if (state.enabled) R.string.lock_change else R.string.lock_choose), { if (state.enabled) asking = { choosing = true } else choosing = true })
            if (!state.enabled) {
                FingerSwitch(false, { null }, {}, onFirst = {
                    wantFinger = true
                    choosing = true
                }) {}
                Text(stringResource(R.string.finger_needs_pin), style = MaterialTheme.typography.bodySmall)
            }
            if (state.enabled) {
                FingerSwitch(state.biometric, lock::cipherForNewFinger, lock::setFinger, onOff = lock::removeFinger)
                Text(stringResource(R.string.lock_after), style = MaterialTheme.typography.titleSmall)
                Segments(listOf(0, 30, 60, 300), state.afterSeconds, { afterLabel(it) }, lock::setAfterSeconds)
                TextButton(onClick = { asking = lock::remove }) { Text(stringResource(R.string.lock_remove)) }
            }
        }
    }
}

@Composable
internal fun PinDots(count: Int, length: Int) = Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    repeat(length) { index ->
        Box(
            Modifier.size(16.dp).clip(CircleShape)
                .background(if (index < count) MaterialTheme.colorScheme.secondary else Color.Transparent)
                .border(1.5.dp, MaterialTheme.colorScheme.secondary, CircleShape),
        )
    }
}

@Composable
internal fun Keypad(enabled: Boolean, onDelete: () -> Unit, onDigit: (Char) -> Unit) {
    // Number pads run left to right in Urdu as well.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf("123", "456", "789", " 0<").forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    row.forEach { key ->
                        if (key == ' ') {
                            Spacer(Modifier.size(72.dp))
                        } else {
                            Box(
                                Modifier.pressable(CircleShape, enabled || key == '<') { if (key == '<') onDelete() else onDigit(key) }
                                    .glass(CircleShape).size(72.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (key == '<') Icon(Glyphs.Backspace, stringResource(R.string.remove), Modifier.size(26.dp))
                                else Text("$key", style = MaterialTheme.typography.headlineMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun afterLabel(seconds: Int) = when (seconds) {
    0 -> stringResource(R.string.at_once)
    30 -> stringResource(R.string.seconds_value, 30)
    else -> stringResource(R.string.minutes_value, "${seconds / 60}")
}

/** Turning it on asks for a finger once, which also shows that it works. */
@Composable
internal fun FingerSwitch(
    on: Boolean, newCipher: () -> Cipher?, onCipher: (Cipher) -> Unit, onFirst: (() -> Unit)? = null, onOff: () -> Unit,
) {
    val context = LocalContext.current
    val state = remember { Fingerprint.state(context) }
    val enroll = fingerEnrollment(newCipher, onCipher)
    SwitchRow(R.string.lock_finger, on, R.string.lock_finger_note, enabled = state == FingerState.READY) { wanted ->
        if (!wanted) onOff() else if (onFirst != null) onFirst() else enroll()
    }
    // Never hidden: an option that is missing without a word looks like a fault.
    if (state == FingerState.NONE) Text(stringResource(R.string.finger_none), style = MaterialTheme.typography.bodySmall)
    if (state == FingerState.NOT_ENROLLED) Text(stringResource(R.string.finger_missing), style = MaterialTheme.typography.bodySmall)
}
/** Shows Android's own prompt once; what it releases goes to [onCipher]. */
@Composable
internal fun fingerEnrollment(newCipher: () -> Cipher?, onCipher: (Cipher) -> Unit): () -> Unit {
    val activity = LocalActivity.current as? FragmentActivity
    val title = stringResource(R.string.lock_finger)
    val cancel = stringResource(R.string.cancel)
    return { newCipher()?.let { cipher -> activity?.let { Fingerprint.ask(it, title, cancel, cipher, onCipher) } } }
}
