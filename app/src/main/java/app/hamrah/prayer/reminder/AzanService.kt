// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.reminder

import kotlinx.coroutines.delay
import android.os.SystemClock
import androidx.core.content.edit
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.data.AzanVoice
import java.io.File
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

internal fun AzanVoice.audio(context: Context) = File(context.filesDir, file)

/** What the app brings along: ICR Friday Prayer 1st and 2nd Adhan, called by Asim Javed, archive.org, CC0 1.0. */
internal val AzanVoice.bundled: Int
    get() = when (this) {
        // No recording of a woman may be passed on freely, so the man's stands in: silence at prayer time would be worse.
        AzanVoice.FULL_MALE, AzanVoice.FULL_FEMALE, AzanVoice.OWN -> R.raw.azan_full
        AzanVoice.SHORT_MALE, AzanVoice.SHORT_FEMALE -> R.raw.azan_short
    }

/** Whether what is heard is the voice the choice names. */
internal fun AzanVoice.isTrue(context: Context) = this == AzanVoice.FULL_MALE || this == AzanVoice.SHORT_MALE || audio(context).exists()

internal fun bundledUri(context: Context, resource: Int): Uri = "android.resource://${context.packageName}/$resource".toUri()

/** Plays the Azan the user picked, with a notification that can stop it. */
class AzanService : Service() {
    private var player: MediaPlayer? = null
    private var startedAt = 0L
    private var afterwards: NotificationCompat.Builder? = null
    private var leaving: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val slot = intent?.slot()
        if (slot == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        leaving?.cancel()
        endedByItself = false
        _playing.value = true
        val (date, prayer) = slot
        val settings = runBlocking { container.settings.settings.first() }
        val place = settings.place
        val window = container.schedule.let { it.window(prayer, it.times(date, place)) }
        val stop = PendingIntent.getService(
            this, 2, Intent(this, AzanService::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = with(FullScreen) {
            PrayerNotifications.build(this@AzanService, date, prayer, window.end, alerts = null)
                .likeACall(this@AzanService, date, prayer, settings.alerts.fullScreen)
                .addAction(0, getString(R.string.stop_azan), stop)
                .setDeleteIntent(stop)
                .build()
        }
        // What stays when the Azan is over is an ordinary, silent one.
        afterwards = PrayerNotifications.build(this, date, prayer, window.end, alerts = null)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }
        // The one of the prayer before would only stand beside it.
        getSystemService(NotificationManager::class.java).cancel(PrayerNotifications.ID)
        ServiceCompat.startForeground(this, PrayerNotifications.AZAN_ID, notification, type)
        val voice = intent.getStringExtra(VOICE)?.let(AzanVoice::valueOf) ?: settings.alerts.azan
        raiseVolume(settings.azanPlan.minVolume)
        play(voice)
        if (settings.alerts.vibrate) vibrate()
        if (settings.alerts.torch) scope.launch { Torch.blink(this@AzanService, times = 40) }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION") // The replacement exists only from Android 12 on.
    private fun vibrate() {
        val pattern = longArrayOf(0, 500, 400, 500, 400, 500)
        getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createWaveform(pattern, -1))
    }

    private val volumes get() = getSharedPreferences("azan_volume", MODE_PRIVATE)

    /** An alarm volume of nothing would make the Azan pass unheard. It is put back afterwards, even if the app was ended meanwhile. */
    private fun raiseVolume(percent: Int) {
        lowerVolume()
        val audio = getSystemService(AudioManager::class.java)
        val now = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        val wanted = (audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) * percent + 99) / 100
        if (now >= wanted) return
        try {
            audio.setStreamVolume(AudioManager.STREAM_ALARM, wanted, 0)
            volumes.edit(commit = true) { putInt("before", now).putInt("raised", wanted) }
        } catch (_: SecurityException) {
            // "Do not disturb" may forbid it; the Azan then plays as loud as the phone allows.
        }
    }

    private fun lowerVolume() {
        val before = volumes.getInt("before", -1)
        if (before < 0) return
        val audio = getSystemService(AudioManager::class.java)
        try {
            // Whoever has turned it meanwhile keeps what they chose.
            if (audio.getStreamVolume(AudioManager.STREAM_ALARM) == volumes.getInt("raised", -1)) audio.setStreamVolume(AudioManager.STREAM_ALARM, before, 0)
        } catch (_: SecurityException) {
            return
        }
        volumes.edit { clear() }
    }

    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    /** A recitation, a text that is read or music rests while the Azan is heard, and goes on afterwards. The Azan itself stops for nothing. */
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attributes).setOnAudioFocusChangeListener {}.build()

    private fun askFocus() = getSystemService(AudioManager::class.java).requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED

    private fun play(voice: AzanVoice) {
        player?.release()
        val focused = askFocus()
        player = MediaPlayer().apply {
            setAudioAttributes(attributes)
            setWakeMode(this@AzanService, PowerManager.PARTIAL_WAKE_LOCK)
            setOnCompletionListener { ended ->
                // The phone reports the end while the last second and a half still lies in its buffer; closing the player then cuts it off.
                val left = startedAt + ended.duration + 400 - SystemClock.elapsedRealtime()
                scope.launch(Dispatchers.Main) {
                    delay(left.coerceIn(0, 3_000))
                    if (player === ended) finish()
                }
            }
            setOnErrorListener { _, _, _ -> finish(); true }
            setOnPreparedListener {
                // In the first instant Android may not yet count the service as running and refuses.
                if (!focused) askFocus()
                it.start()
                startedAt = SystemClock.elapsedRealtime()
            }
        }
        try {
            val own = voice.audio(this)
            if (own.exists()) player?.setDataSource(own.path) else player?.setDataSource(this, bundledUri(this, voice.bundled))
            player?.prepareAsync()
        } catch (_: IOException) {
            finish()
        }
    }

    /** Leaves a quiet notification so the prayer can still be recorded from it. */
    private fun finish() {
        endedByItself = true
        silence()
        // A short Azan is over before anybody has read the window at the top, so that stays a little longer.
        val seen = getSystemService(PowerManager::class.java).isInteractive
        val left = if (seen) (STANDS - (SystemClock.elapsedRealtime() - startedAt)).coerceIn(0, STANDS) else 0
        leaving = scope.launch(Dispatchers.Main) {
            delay(left)
            ServiceCompat.stopForeground(this@AzanService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            afterwards?.let { PrayerNotifications.post(this@AzanService, it) }
            stopSelf()
        }
    }

    private fun silence() {
        _playing.value = false
        player?.release()
        player = null
        getSystemService(AudioManager::class.java).abandonAudioFocusRequest(focus)
        lowerVolume()
    }

    override fun onDestroy() {
        scope.cancel()
        silence()
        super.onDestroy()
    }

    companion object {
        /** False when Android does not let the app start playing now, for instance without exact alarms. */
        fun start(context: Context, date: LocalDate, prayer: Prayer, voice: AzanVoice? = null): Boolean = try {
            ContextCompat.startForegroundService(context, Intent(context, AzanService::class.java).putSlot(date, prayer).putExtra(VOICE, voice?.name))
            true
        } catch (_: IllegalStateException) {
            false
        }

        private const val VOICE = "voice"
        private const val STANDS = 20_000L
        private val _playing = MutableStateFlow(false)

        /** Whether an Azan is heard just now, so that a page can offer to stop it. */
        val playing: StateFlow<Boolean> = _playing

        /** False when somebody stopped it. */
        var endedByItself = false
            private set

        fun stop(context: Context) {
            context.stopService(Intent(context, AzanService::class.java))
        }

        /** Copies the picked recording into the app, so it still plays if the original is moved. */
        suspend fun importAudio(context: Context, voice: AzanVoice, source: Uri): Boolean = withContext(Dispatchers.IO) {
            val temporary = File(context.filesDir, "azan_audio.tmp")
            try {
                val input = context.contentResolver.openInputStream(source) ?: return@withContext false
                input.use { from -> temporary.outputStream().use(from::copyTo) }
                // Reject files that cannot be played before they replace a working recording.
                MediaPlayer().run {
                    try {
                        setDataSource(temporary.path)
                        prepare()
                    } finally {
                        release()
                    }
                }
                temporary.renameTo(voice.audio(context))
            } catch (_: IOException) {
                false
            } finally {
                temporary.delete()
            }
        }
    }
}
