// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.data.DaySummary
import app.hamrah.prayer.data.Pauses
import app.hamrah.prayer.data.PrayerStats
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.daysLeft
import app.hamrah.prayer.reminder.PrayerNotifications.withVerse
import app.hamrah.prayer.ui.formatDate
import kotlinx.coroutines.flow.first

/** Once a day, if wanted: how the day stands, unfolding to a verse and one button. */
object DayNotification {
    private const val CHANNEL = "day"

    suspend fun show(context: Context, settings: Settings, pauses: Pauses) {
        val container = context.container
        val owner = settings.owner ?: return
        val now = container.clock.instant()
        val today = container.schedule.prayerDate(now, settings.place)
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.channel_day), NotificationManager.IMPORTANCE_LOW),
        )
        val hidden = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.app_name)).build()
        val builder = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.formatDate(today)).setContentIntent(PrayerNotifications.openApp(context)).setAutoCancel(true)
            .setLargeIcon(PrayerNotifications.artwork(context)).setOnlyAlertOnce(true)
            // Numbers are nobody else's business: the lock screen shows only the name of the app.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(hidden)
        var line = ""
        // Without a word about why, there is only the verse while prayers are not asked about.
        if (!pauses.isQuiet(now)) {
            val entries = container.prayers.observeAll(owner.id).first()
            val day = DaySummary.of(entries.filter { it.date == today })
            val streak = PrayerStats.of(entries, today, pauses.days(container.schedule.zone, today)).streakDays
            line = context.getString(R.string.day_line, day.done, Prayer.farz.size, day.remaining, day.missed, day.madeUp) + "\n" +
                context.getString(R.string.streak_line, streak, settings.reward.daysLeft(streak))
            builder.setContentText(line.substringBefore("\n")).setProgress(Prayer.farz.size, day.done + day.madeUp, false)
            container.schedule.current(now, settings.place)?.let { slot ->
                if (entries.none { it.date == slot.date && it.prayer == slot.prayer && it.prayedAt != null }) {
                    builder.addAction(0, context.getString(R.string.mark_prayed), PrayerNotifications.prayedAction(context, slot.date, slot.prayer))
                }
            }
        }
        PrayerNotifications.post(context, builder.withVerse(context, today, Prayer.farz.size, line), PrayerNotifications.DAY_ID)
    }
}