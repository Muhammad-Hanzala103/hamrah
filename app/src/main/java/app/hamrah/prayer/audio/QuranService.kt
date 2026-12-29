// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.audio

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.reminder.PrayerNotifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Lets a recitation go on with a dark screen, with a notification that can pause it. */
class QuranService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        show()
        scope.launch {
            container.recitation.state.map { it?.track to (it?.playing == true) }.distinctUntilChanged().collect { (_, playing) ->
                if (playing) show() else stopSelf()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == PAUSE) container.recitation.pause()
        return START_NOT_STICKY
    }

    private fun show() {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        ServiceCompat.startForeground(this, ID, notification(), type)
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel_recitation), NotificationManager.IMPORTANCE_LOW),
        )
        val track = container.recitation.state.value?.track
        val pause = PendingIntent.getService(this, 7, Intent(this, QuranService::class.java).setAction(PAUSE), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notification).setOngoing(true)
            .setStyle(Notification.MediaStyle().setMediaSession(container.recitation.sessionToken).setShowActionsInCompactView(0))
            .setContentTitle(track?.let(QuranSession::titleOf) ?: getString(R.string.quran_title))
            .setContentText(container.recitation.reciter.label).setContentIntent(PrayerNotifications.openApp(this))
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_media_pause), getString(R.string.pause), pause).build()).build()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "recitation"
        private const val ID = 71
        private const val PAUSE = "app.hamrah.prayer.PAUSE_RECITATION"

        /** From the background Android may refuse; the recitation then lasts as long as the app is kept. */
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, QuranService::class.java))
            } catch (refused: IllegalStateException) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || refused !is ForegroundServiceStartNotAllowedException) throw refused
            }
        }
    }
}