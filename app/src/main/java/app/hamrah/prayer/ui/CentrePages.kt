// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import android.Manifest
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.hamrah.prayer.R
import app.hamrah.prayer.audio.Spoken
import app.hamrah.prayer.audio.Voice
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Comfort
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.widget.HamrahWidget
import kotlinx.coroutines.launch

/** Reading, movement and voice, for whoever needs it. */
@Composable
fun ComfortPage(settings: Settings) {
    val container = LocalContext.current.container
    val comfort = settings.comfort
    fun change(edit: (Comfort) -> Comfort) { container.scope.launch { container.settings.updateComfort(edit) } }
    PageColumn {
        HamrahCard {
            Text(stringResource(R.string.text_size), style = MaterialTheme.typography.titleMedium)
            Segments(listOf(100, 115, 130, 150), comfort.textPercent, { ltr("$it%") }) { percent -> change { it.copy(textPercent = percent) } }
            Text(stringResource(R.string.text_size_note), style = MaterialTheme.typography.bodySmall)
            SwitchRow(R.string.high_contrast, comfort.highContrast) { on -> change { it.copy(highContrast = on) } }
            SwitchRow(R.string.reduce_motion, comfort.reduceMotion, R.string.reduce_motion_note) { on -> change { it.copy(reduceMotion = on) } }
            SwitchRow(R.string.voice_commands, comfort.voiceCommands, R.string.voice_commands_note) { on ->
                change { it.copy(voiceCommands = on) }
            }
        }
        InfoCard(R.string.read_aloud, R.drawable.art_mic) {
            Text(stringResource(R.string.read_aloud_note))
            VoiceSpeed()
            QariSpeed()
            UrduVoices()
        }
    }
}

/** The Urdu voices of this phone; a tap plays one and keeps it. */
@Composable
private fun UrduVoices() {
    val context = LocalContext.current
    val speaker = context.container.speaker
    var names by remember { mutableStateOf<List<String>?>(null) }
    var chosen by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        val found = speaker.voiceNames(Voice.URDU)
        chosen = found.firstOrNull()
        names = found.sorted()
    }
    val known = names ?: return
    Text(stringResource(if (known.isEmpty()) R.string.urdu_voice_none else R.string.urdu_voice), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        known.forEachIndexed { index, name ->
            FilterChip(name == chosen, {
                chosen = name
                speaker.choose(Voice.URDU, name)
                speaker.stop()
                speaker.toggle("voice-$name", listOf(Spoken(SAMPLE, Voice.URDU)))
            }, { Text(stringResource(R.string.urdu_voice_number, index + 1)) })
        }
    }
    TextButton(onClick = {
        try {
            context.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }) { Text(stringResource(R.string.urdu_voice_settings)) }
}

private const val SAMPLE = "السلام علیکم۔ نماز کا وقت ہو گیا ہے۔"

@Composable
fun WidgetPage() {
    val context = LocalContext.current
    val manager = remember { AppWidgetManager.getInstance(context) }
    PageColumn {
        Text(stringResource(R.string.widget_lock_note), style = MaterialTheme.typography.bodySmall)
        HamrahWidget.entries.forEach { widget ->
            InfoCard(widget.title, widget.art) {
                Text(stringResource(widget.about))
                if (manager.isRequestPinAppWidgetSupported) {
                    GoldButton(stringResource(R.string.widget_add), {
                        manager.requestPinAppWidget(ComponentName(context, widget.receiver), null, null)
                    })
                }
            }
        }
    }
}

private class Permission(val name: String, @StringRes val title: Int, @StringRes val why: Int, val since: Int = 26)

private val PERMISSIONS = listOf(
    Permission(Manifest.permission.POST_NOTIFICATIONS, R.string.perm_notifications, R.string.perm_notifications_why, Build.VERSION_CODES.TIRAMISU),
    Permission(Manifest.permission.ACCESS_COARSE_LOCATION, R.string.perm_location, R.string.perm_location_why),
    Permission(Manifest.permission.RECORD_AUDIO, R.string.perm_microphone, R.string.perm_microphone_why),
    Permission(Manifest.permission.ACTIVITY_RECOGNITION, R.string.perm_steps, R.string.perm_steps_why, Build.VERSION_CODES.Q),
)

internal fun Context.hasPermission(name: String) = ContextCompat.checkSelfPermission(this, name) == PackageManager.PERMISSION_GRANTED

/** What the app may do, why, and the way to change it. Everything works without any of them. */
@Composable
fun PermissionsPage() {
    val context = LocalContext.current
    var changes by remember { mutableIntStateOf(0) }
    // Android's own settings may have changed something meanwhile.
    LifecycleResumeEffect(Unit) {
        changes++
        onPauseOrDispose {}
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { changes++ }
    PageColumn {
        Text(stringResource(R.string.permissions_note))
        PERMISSIONS.filter { Build.VERSION.SDK_INT >= it.since }.forEach { permission ->
            val granted = remember(changes) { context.hasPermission(permission.name) }
            HamrahCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(permission.title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(permission.why), style = MaterialTheme.typography.bodySmall)
                    }
                    if (granted) {
                        Text(stringResource(R.string.perm_granted), color = MaterialTheme.colorScheme.primary)
                    } else {
                        TextButton(onClick = { request.launch(permission.name) }) { Text(stringResource(R.string.perm_allow)) }
                    }
                }
            }
        }
        OutlinedButton(onClick = {
            context.tryStart(
                Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()),
            )
        }) { Text(stringResource(R.string.open_settings)) }
        Text(stringResource(R.string.perm_revoke_note), style = MaterialTheme.typography.bodySmall)
    }
}

/** Where every kind of record is and who can see it. */
@Composable
fun PrivacyPage(settings: Settings) {
    PageColumn {
        InfoCard(R.string.privacy_phone, R.drawable.art_lock) { Text(stringResource(R.string.privacy_phone_text)) }
        InfoCard(R.string.privacy_cloud, R.drawable.art_cloud) { Text(stringResource(R.string.privacy_cloud_text)) }
        InfoCard(R.string.privacy_groups, R.drawable.art_person) { Text(stringResource(R.string.privacy_groups_text)) }
        if (settings.isWoman) InfoCard(R.string.period_title, R.drawable.art_flower) { Text(stringResource(R.string.cy_setup_1)) }
        InfoCard(R.string.privacy_never, R.drawable.art_shield) { Text(stringResource(R.string.privacy_never_text)) }
        InfoCard(R.string.assistant_title, R.drawable.art_chat) { Text(stringResource(R.string.assistant_privacy)) }
    }
}