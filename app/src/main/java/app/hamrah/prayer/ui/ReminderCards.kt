// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.reminder.FullScreen
import app.hamrah.prayer.reminder.PrayerNotifications

/** One thing that keeps reminders from appearing, and the page of the phone where it is changed. */
private class Block(val text: String, val fix: Intent)

private fun blocks(context: Context): List<Block> = buildList {
    val manager = context.getSystemService(NotificationManager::class.java)
    val app = Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
    if (!manager.areNotificationsEnabled()) add(Block(context.getString(R.string.bl_all), app))
    else manager.notificationChannels.filter { it.importance == NotificationManager.IMPORTANCE_NONE }.forEach { channel ->
        add(
            Block(
                context.getString(R.string.bl_channel, channel.name),
                Intent(AndroidSettings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
                    .putExtra(AndroidSettings.EXTRA_CHANNEL_ID, channel.id),
            ),
        )
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !canBeExact(context)) {
        add(Block(context.getString(R.string.bl_exact), Intent(AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:${context.packageName}".toUri())))
    }
    FullScreen.hindrance(context)?.let { (text, fix) -> add(Block(context.getString(text), fix)) }
}

@RequiresApi(Build.VERSION_CODES.S)
private fun canBeExact(context: Context) = context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

/** What the phone itself forbids. Checked again whenever the page comes back from the settings. */
@Composable
internal fun BlockedCard() {
    val context = LocalContext.current
    var looks by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        looks++
        onPauseOrDispose {}
    }
    val found = remember(looks) { blocks(context) }
    if (found.isEmpty()) return
    InfoCard(R.string.bl_title, R.drawable.art_bell) {
        found.forEach { block ->
            Text(block.text)
            OutlinedButton(onClick = { context.tryStart(block.fix) }) { Text(stringResource(R.string.open_settings)) }
        }
    }
}

/** The two kinds of notifications as they will look, without sending one. */
@Composable
internal fun PreviewCard(settings: Settings) = InfoCard(R.string.pv_title, R.drawable.art_bell) {
    val context = LocalContext.current
    val container = context.container
    val next = remember(settings) { container.schedule.next(container.clock.instant(), settings.place) }
    Sample(context.prayerLabel(next.prayer, next.date), stringResource(R.string.until_time, context.formatTime(next.window.end)), stringResource(R.string.mark_prayed))
    Text(stringResource(R.string.pv_small), style = MaterialTheme.typography.titleSmall)
    Sample(stringResource(R.string.remind_water))
    Text(stringResource(R.string.pv_locked), style = MaterialTheme.typography.titleSmall)
    Sample(stringResource(R.string.app_name))
    Text(stringResource(R.string.pv_locked_note), style = MaterialTheme.typography.bodySmall)
    OutlinedButton(onClick = { PrayerNotifications.showSmall(context, PrayerNotifications.WATER_ID, R.string.remind_water) }) {
        Text(stringResource(R.string.try_reminder))
    }
}

@Composable
private fun Sample(title: String, text: String? = null, action: String? = null) = Surface(
    shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHighest,
) {
    Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.ic_notification), null, Modifier.size(22.dp), colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.primary))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            text?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            action?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
        }
    }
}