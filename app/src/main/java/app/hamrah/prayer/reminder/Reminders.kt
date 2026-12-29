// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.reminder

import android.media.AudioManager
import app.hamrah.prayer.data.AzanVoice
import app.hamrah.prayer.data.quiets
import app.hamrah.prayer.data.Instead
import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import app.hamrah.prayer.MainActivity
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.core.time.PrayerSchedule
import app.hamrah.prayer.core.time.PrayerSlot
import app.hamrah.prayer.data.Alerts
import app.hamrah.prayer.data.DailyVerse
import app.hamrah.prayer.data.Extra
import app.hamrah.prayer.data.LogSource
import app.hamrah.prayer.data.BeforeSound
import app.hamrah.prayer.data.Notices
import app.hamrah.prayer.data.Pauses
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.ReminderMode
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.Surahs
import app.hamrah.prayer.data.TextLanguage
import app.hamrah.prayer.data.hasValues
import app.hamrah.prayer.diagnostics.CrashLog
import app.hamrah.prayer.ui.formatTime
import app.hamrah.prayer.ui.prayerLabel
import app.hamrah.prayer.ui.textLanguage
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The next prayer that should announce itself, or null when every reminder is off. */
fun nextReminder(
    now: Instant,
    settings: Settings,
    schedule: PrayerSchedule,
    isPaused: (Instant) -> Boolean = { false },
): PrayerSlot? {
    if (settings.reminders.values.all { it == ReminderMode.OFF }) return null
    var cursor = now
    // During an open pause nothing is found; the end of the pause then arranges the next one.
    repeat(Prayer.farz.size * 14) {
        val slot = schedule.next(cursor, settings.place)
        if (settings.reminders[slot.prayer] != ReminderMode.OFF && !isPaused(slot.window.start)) return slot
        cursor = slot.window.start
    }
    return null
}

/** When to leave for the mosque: [at] is the reminder, not the jamaat itself. */
data class JamaatReminder(val at: Instant, val date: LocalDate, val prayer: Prayer)

/** The next jamaat worth a reminder. Times that no longer fit their prayer are left out. */
fun nextJamaatReminder(
    now: Instant,
    settings: Settings,
    schedule: PrayerSchedule,
    isPaused: (Instant) -> Boolean = { false },
): JamaatReminder? {
    if (!settings.notices.jamaat) return null
    val before = Duration.ofMinutes((settings.mosque.remindMinutes ?: return null).toLong())
    val today = schedule.prayerDate(now, settings.place)
    return (0L..14L).asSequence().map(today::plusDays).flatMap { date ->
        val day = schedule.times(date, settings.place)
        Prayer.farz.mapNotNull { prayer ->
            settings.mosque.validJamaat(prayer, day, schedule)?.let { JamaatReminder(it.minus(before), date, prayer) }
        }
    }.firstOrNull { it.at > now && !isPaused(it.at) }
}

/** The countdown to an Azan: shown at [at], runs until [start]. */
data class BeforeAzan(val at: Instant, val start: Instant, val date: LocalDate, val prayer: Prayer)

/** The next countdown, only for prayers whose reminder is on. */
fun nextBeforeAzan(
    now: Instant,
    settings: Settings,
    schedule: PrayerSchedule,
    isPaused: (Instant) -> Boolean = { false },
): BeforeAzan? {
    val before = Duration.ofMinutes(settings.notices.beforeAzan.takeIf { it > 0 }?.toLong() ?: return null)
    var cursor = now
    repeat(2) {
        val slot = nextReminder(cursor, settings, schedule, isPaused) ?: return null
        val at = slot.window.start - before
        if (at > now) return BeforeAzan(at, slot.window.start, slot.date, slot.prayer)
        cursor = slot.window.start
    }
    return null
}

/** The next time the clock shows [minute] of the day. */
fun nextDaily(now: Instant, minute: Int, zone: ZoneId): Instant {
    val today = now.atZone(zone).toLocalDate()
    fun on(date: LocalDate) = date.atTime(minute / 60, minute % 60).atZone(zone).toInstant()
    return on(today).takeIf { it > now } ?: on(today.plusDays(1))
}

/** Every so many hours between nine in the morning and nine in the evening. */
fun nextWater(now: Instant, everyHours: Int, zone: ZoneId): Instant? =
    if (everyHours <= 0) null else (9..21 step everyHours).map { nextDaily(now, it * 60, zone) }.min()

/** Keeps the next alarm of every kind pending. Each alarm arranges the one after it. */
object ReminderScheduler {
    fun schedule(context: Context, settings: Settings, pauses: Pauses) {
        val container = context.container
        val schedule = container.schedule.apply { minutes = settings.minutes }
        val now = container.clock.instant()
        val chosen = settings.takeIf { it.owner != null }
        val prayer = chosen?.let { nextReminder(now, it, schedule, pauses::isQuiet) }
        set(context, ReminderReceiver.ACTION_PRAYER, prayer?.window?.start, prayer?.date, prayer?.prayer)
        val jamaat = chosen?.let { nextJamaatReminder(now, it, schedule, pauses::isQuiet) }
        set(context, ReminderReceiver.ACTION_JAMAAT, jamaat?.at, jamaat?.date, jamaat?.prayer)
        val before = chosen?.let { nextBeforeAzan(now, it, schedule, pauses::isQuiet) }
        set(context, ReminderReceiver.ACTION_BEFORE, before?.at, before?.date, before?.prayer)
        val notices = chosen?.notices
        set(context, ReminderReceiver.ACTION_DAILY, notices?.takeIf { it.daily }?.let { nextDaily(now, it.dailyAt, schedule.zone) })
        set(context, ReminderReceiver.ACTION_WATER, notices?.let { nextWater(now, it.waterHours, schedule.zone) })
        set(context, ReminderReceiver.ACTION_BODY, notices?.takeIf { it.walk || it.nails }?.let { nextDaily(now, it.bodyAt, schedule.zone) })
        set(context, ReminderReceiver.ACTION_BED, notices?.takeIf { it.bed }?.let { nextDaily(now, it.bedAt, schedule.zone) })
        set(context, ReminderReceiver.ACTION_CHECKIN, notices?.takeIf { it.checkin }?.let { nextDaily(now, it.checkinAt, schedule.zone) })
        set(context, ReminderReceiver.ACTION_NOTICE, chosen?.let { pauses.notices.filter { it > now }.minOrNull() })
        val extra = chosen?.let { nextExtra(now, it, schedule, pauses::isQuiet) }
        set(context, ReminderReceiver.ACTION_EXTRA, extra?.at, extra?.date, extras = extra?.kinds.orEmpty())
    }

    private fun set(context: Context, action: String, time: Instant?, date: LocalDate? = null, prayer: Prayer? = null, extras: Set<Extra> = emptySet()) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, ReminderReceiver::class.java).setAction(action).apply {
                if (date != null && prayer != null) putSlot(date, prayer)
                if (date != null && extras.isNotEmpty()) putExtra("date", "$date").putExtra("extras", extras.map { it.name }.toTypedArray())
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (time == null) {
            alarms.cancel(intent)
            return
        }
        val at = time.toEpochMilli()
        // Only what follows the sun needs the exact minute; the rest may wait for the phone to wake up anyway.
        val exact = (prayer != null || extras.any { it.isWorship }) && (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms())
        if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
    }
}

/** Handles the alarms, the "I prayed" button, and events that invalidate alarms. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                handle(context.applicationContext, intent)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // A reminder that fails must not take the app down with it, and the next one is already set.
                CrashLog.note(context.applicationContext, "reminder", error)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun handle(context: Context, intent: Intent) {
        val container = context.container
        val settings = container.settings.settings.first()
        val pauses = container.pauses.pauses.first()
        val now = container.clock.instant()
        container.schedule.minutes = settings.minutes
        container.schedule.rules = settings.rules
        if (intent.action == ACTION_PRAYED) {
            // With the app lock on, nothing is written from outside the app.
            if (container.lock.state.value.locked) return
            val (date, prayer) = intent.slot() ?: return
            val owner = settings.owner ?: return
            container.prayers.log(owner.id, date, prayer, settings.place, source = LogSource.NOTIFICATION)
            AzanService.stop(context)
            context.getSystemService(NotificationManager::class.java).cancel(PrayerNotifications.ID)
            return
        }
        // Set first, so that a problem below never ends the reminders for good.
        ReminderScheduler.schedule(context, settings, pauses)
        if (settings.owner == null) return
        val quiet = settings.notices.isQuiet(now.atZone(container.schedule.zone).let { it.hour * 60 + it.minute })
        when (intent.action) {
            ACTION_PRAYER -> intent.slot()?.let { (date, prayer) ->
                if (!pauses.isQuiet(now)) announce(context, settings, date, prayer, quiet)
            }
            ACTION_BEFORE -> intent.slot()?.let { (date, prayer) ->
                val start = container.schedule.let { it.window(prayer, it.times(date, settings.place)) }.start
                val quieted = settings.azanPlan.quiets(start, date, prayer, container.schedule.zone)
                if (now < start && !pauses.isQuiet(start) && settings.reminders[prayer] != ReminderMode.OFF && quieted?.instead != Instead.NOTHING) {
                    PrayerNotifications.showBefore(context, date, prayer, start, settings, quiet || quieted != null)
                }
            }
            ACTION_TRY -> intent.slot()?.let { (date, prayer) -> AzanService.start(context, date, prayer) }
            ACTION_JAMAAT -> intent.slot()?.let { (date, prayer) ->
                if (!pauses.isQuiet(now)) announceJamaat(context, settings, date, prayer, quiet)
            }
            ACTION_DAILY -> DayNotification.show(context, settings, pauses)
            ACTION_WATER -> if (!quiet) PrayerNotifications.showSmall(context, PrayerNotifications.WATER_ID, R.string.remind_water)
            ACTION_BODY -> if (!quiet) announceBody(context, settings, now)
            ACTION_BED -> if (!quiet) PrayerNotifications.showSmall(context, PrayerNotifications.BED_ID, R.string.nt_bed_text)
            ACTION_CHECKIN -> if (!quiet && !hasHealthEntry(context, settings, now)) {
                PrayerNotifications.showSmall(context, PrayerNotifications.CHECKIN_ID, R.string.nt_checkin_text)
            }
            // No word about what it is for. Late ones are dropped, so none appears for the past.
            ACTION_NOTICE -> if (!quiet && pauses.notices.any { Duration.between(it, now) in Duration.ZERO..Duration.ofHours(3) }) {
                PrayerNotifications.showSmall(context, PrayerNotifications.NOTICE_ID, R.string.neutral_reminder)
            }
            ACTION_EXTRA -> {
                val date = intent.getStringExtra("date")?.let(LocalDate::parse) ?: return
                intent.getStringArrayExtra("extras").orEmpty().mapNotNull { name -> Extra.entries.firstOrNull { it.name == name } }
                    .filter { it in settings.notices.extras && (it.wakes || !quiet) && !(it.isWorship && pauses.isQuiet(now)) }
                    .forEach { ExtraNotifications.show(context, it, date, settings, now) }
            }
        }
    }

    private suspend fun announce(context: Context, settings: Settings, date: LocalDate, prayer: Prayer, quiet: Boolean) {
        val window = context.container.schedule.let { it.window(prayer, it.times(date, settings.place)) }
        // A phone that was switched off may deliver the alarm late; an old prayer is only noise.
        val now = context.container.clock.instant()
        if (now !in window) return
        val late = Duration.between(window.start, now) > Duration.ofMinutes(5)
        context.getSystemService(NotificationManager::class.java).cancel(PrayerNotifications.BEFORE_ID)
        val mode = settings.reminders.getValue(prayer)
        if (mode == ReminderMode.OFF) return
        val instead = settings.azanPlan.quiets(now, date, prayer, context.container.schedule.zone)?.instead
        if (instead == Instead.NOTHING) return
        val ringer = if (settings.azanPlan.throughSilent) AudioManager.RINGER_MODE_NORMAL else ringer(context)
        // The short call stays an Azan; everything else that takes its place is a notification.
        val azan = mode == ReminderMode.AZAN && !quiet && !late && (instead == null || instead == Instead.SHORT) && ringer == AudioManager.RINGER_MODE_NORMAL
        if (azan && AzanService.start(context, date, prayer, AzanVoice.SHORT_MALE.takeIf { instead == Instead.SHORT })) return
        val loud = mode != ReminderMode.SILENT && !quiet
        val alerts = settings.alerts.takeIf { loud && (instead == null || instead == Instead.SHORT) }
        PrayerNotifications.show(context, date, prayer, window.end, alerts, settings.notices, onlyVibrate = loud && instead == Instead.VIBRATE)
        if (alerts?.torch == true) Torch.blink(context, times = 6)
    }

    /** "Do not disturb" counts as silent. */
    private fun ringer(context: Context): Int {
        val filter = context.getSystemService(NotificationManager::class.java).currentInterruptionFilter
        val open = filter == NotificationManager.INTERRUPTION_FILTER_ALL || filter == NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        return if (open) context.getSystemService(AudioManager::class.java).ringerMode else AudioManager.RINGER_MODE_SILENT
    }

    /** Says nothing once the prayer is recorded or the jamaat has begun. */
    private suspend fun announceJamaat(context: Context, settings: Settings, date: LocalDate, prayer: Prayer, quiet: Boolean) {
        val container = context.container
        val owner = settings.owner ?: return
        val jamaat = settings.mosque.validJamaat(prayer, container.schedule.times(date, settings.place), container.schedule)
        if (jamaat == null || container.clock.instant() >= jamaat) return
        if (container.prayers.observeDay(owner.id, date).first().any { it.prayer == prayer && it.prayedAt != null }) return
        val mode = settings.reminders.getValue(prayer)
        val quieted = settings.azanPlan.quiets(container.clock.instant(), date, prayer, container.schedule.zone)
        if (quieted?.instead == Instead.NOTHING) return
        val loud = (mode == ReminderMode.SOUND || mode == ReminderMode.AZAN) && !quiet && quieted == null
        PrayerNotifications.showJamaat(context, date, prayer, jamaat, settings.alerts.takeIf { loud })
    }

    /** Only what is really open today: no walk yet, or nails that are due. */
    private suspend fun announceBody(context: Context, settings: Settings, now: Instant) {
        val container = context.container
        val owner = settings.owner ?: return
        val today = now.atZone(container.schedule.zone).toLocalDate()
        val days = container.modules.health(owner.id).first()
        val day = days.firstOrNull { it.date == today }
        val nailsDue = days.filter { it.nailsCut }.maxOfOrNull { it.date }?.let { it.plusDays(settings.notices.nailsEvery.toLong()) <= today } == true
        val text = when {
            settings.notices.nails && nailsDue -> R.string.nt_nails_due
            settings.notices.walk && (day?.walkMinutes ?: 0) == 0 && (day?.steps ?: 0) == 0 -> R.string.remind_walk
            else -> return
        }
        PrayerNotifications.showSmall(context, PrayerNotifications.BODY_ID, text)
    }

    private suspend fun hasHealthEntry(context: Context, settings: Settings, now: Instant): Boolean {
        val container = context.container
        val owner = settings.owner ?: return true
        val today = now.atZone(container.schedule.zone).toLocalDate()
        return container.modules.health(owner.id).first().any { it.date == today && it.hasValues }
    }

    companion object {
        const val ACTION_BED = "app.hamrah.prayer.BED"
        const val ACTION_CHECKIN = "app.hamrah.prayer.CHECKIN"
        const val ACTION_BEFORE = "app.hamrah.prayer.BEFORE_AZAN"
        const val ACTION_JAMAAT = "app.hamrah.prayer.JAMAAT"
        const val ACTION_PRAYER = "app.hamrah.prayer.PRAYER_TIME"
        const val ACTION_TRY = "app.hamrah.prayer.TRY_AZAN"
        const val ACTION_PRAYED = "app.hamrah.prayer.PRAYED"
        const val ACTION_DAILY = "app.hamrah.prayer.DAILY"
        const val ACTION_WATER = "app.hamrah.prayer.WATER"
        const val ACTION_BODY = "app.hamrah.prayer.BODY"
        const val ACTION_NOTICE = "app.hamrah.prayer.NOTICE"
        const val ACTION_EXTRA = "app.hamrah.prayer.EXTRA"
    }
}
object PrayerNotifications {
    const val ID = 1
    private const val NUDGE_ID = 2
    const val WATER_ID = 3
    const val BODY_ID = 4
    const val NOTICE_ID = 5
    const val DAY_ID = 6
    const val BED_ID = 7
    const val CHECKIN_ID = 8
    const val BEFORE_ID = 9

    /** Of its own: Android fills the screen for a new notification only, not for a change to one that still stands from the last prayer. */
    const val AZAN_ID = 10
    const val SMALL_CHANNEL = "small"
    private const val SILENT_CHANNEL = "prayer_silent"
    private const val VIBRATE_CHANNEL = "prayer_vibrate"
    private const val SOUND_CHANNEL = "prayer_sound"
    private const val NUDGE_CHANNEL = "family"
    private const val BEFORE_CHANNEL = "before_azan"

    /** Silent without [alerts]. */
    suspend fun show(context: Context, date: LocalDate, prayer: Prayer, until: Instant, alerts: Alerts?, notices: Notices, onlyVibrate: Boolean = false) {
        val notification = build(context, date, prayer, until, alerts, notices.fiveSeconds, onlyVibrate)
        if (notices.ayah) notification.withVerse(context, date, prayer.ordinal, context.getString(R.string.until_time, context.formatTime(until)))
        post(context, notification)
    }

    /** A clock that runs down to the Azan. It goes away by itself when the time has come. */
    fun showBefore(context: Context, date: LocalDate, prayer: Prayer, start: Instant, settings: Settings, quiet: Boolean) {
        val sound = if (quiet) BeforeSound.SILENT else settings.notices.beforeSound
        val tone = if (sound == BeforeSound.AZAN) bundledUri(context, R.raw.azan_short).toString() else settings.alerts.tone
        val channel = "${BEFORE_CHANNEL}_${if (sound == BeforeSound.SILENT) "silent" else "$tone|${settings.alerts.vibrate}".hashCode()}"
        val manager = context.getSystemService(NotificationManager::class.java)
        // Android keeps the tone of a channel for good, so another tone needs another channel.
        manager.notificationChannels.filter { it.id.startsWith(BEFORE_CHANNEL) && it.id != channel }.forEach { manager.deleteNotificationChannel(it.id) }
        val loud = sound != BeforeSound.SILENT
        manager.createNotificationChannel(
            NotificationChannel(
                channel, context.getString(R.string.before_azan), if (loud) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_LOW,
            ).apply {
                if (loud) {
                    tone?.let {
                        setSound(
                            it.toUri(),
                            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
                        )
                    }
                    enableVibration(settings.alerts.vibrate)
                }
            },
        )
        // One that still stands from before would swallow the sound of this one.
        manager.cancel(BEFORE_ID)
        val left = Duration.between(context.container.clock.instant(), start).toMillis().coerceAtLeast(1_000)
        post(
            context,
            NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.before_azan_title, context.prayerLabel(prayer, date)))
                .setContentText(context.getString(R.string.before_azan_text, context.formatTime(start)))
                .setCategory(Notification.CATEGORY_REMINDER).setLargeIcon(artwork(context))
                .setWhen(start.toEpochMilli()).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
                .setTimeoutAfter(left).setOnlyAlertOnce(true).setContentIntent(openApp(context)).setAutoCancel(true),
            BEFORE_ID,
        )
    }

    /** One quiet line. The lock screen shows only that the app has something to say. */
    fun showSmall(context: Context, id: Int, text: Int) = showSmall(context, id, context.getString(text))

    fun showSmall(context: Context, id: Int, title: String, text: String? = null) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(SMALL_CHANNEL, context.getString(R.string.channel_small), NotificationManager.IMPORTANCE_DEFAULT),
        )
        post(
            context,
            NotificationCompat.Builder(context, SMALL_CHANNEL).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title).setContentText(text).setStyle(text?.let { NotificationCompat.BigTextStyle().bigText(it) })
                .setContentIntent(openApp(context)).setAutoCancel(true)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE),
            id,
        )
    }

    /** A few kind words from somebody of the own groups. */
    fun showNudge(context: Context, name: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(NUDGE_CHANNEL, context.getString(R.string.groups_title), NotificationManager.IMPORTANCE_DEFAULT),
        )
        post(
            context,
            NotificationCompat.Builder(context, NUDGE_CHANNEL).setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(name).setContentText(context.getString(R.string.nudge_received))
                .setContentIntent(openApp(context)).setAutoCancel(true),
            NUDGE_ID,
        )
    }

    internal fun openApp(context: Context) = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
    )

    /** Without the button: often it comes before the prayer could have been prayed. */
    fun showJamaat(context: Context, date: LocalDate, prayer: Prayer, jamaat: Instant, alerts: Alerts?) = post(
        context,
        build(context, date, prayer, jamaat, alerts).clearActions()
            .setContentText(context.getString(R.string.jamaat_at, context.formatTime(jamaat))),
    )

    internal fun post(context: Context, notification: NotificationCompat.Builder, id: Int = ID) {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!allowed) return
        context.getSystemService(NotificationManager::class.java)
            .notify(id, notification.build())
    }

    fun build(
        context: Context,
        date: LocalDate,
        prayer: Prayer,
        until: Instant,
        alerts: Alerts?,
        fiveSeconds: Boolean = false,
        onlyVibrate: Boolean = false,
    ): NotificationCompat.Builder {
        val channel = if (onlyVibrate) vibratingChannel(context) else createChannels(context, alerts, fiveSeconds)
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.prayerLabel(prayer, date))
            .setContentText(context.getString(R.string.until_time, context.formatTime(until)))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .setLargeIcon(artwork(context))
            .addAction(0, context.getString(R.string.mark_prayed), prayedAction(context, date, prayer))
    }

    /** With the app lock on, the button only opens the app: entries need the PIN first. */
    internal fun prayedAction(context: Context, date: LocalDate, prayer: Prayer): PendingIntent =
        if (context.container.lock.state.value.enabled) {
            openApp(context)
        } else {
            PendingIntent.getBroadcast(
                context,
                1,
                Intent(context, ReminderReceiver::class.java)
                    .setAction(ReminderReceiver.ACTION_PRAYED).putSlot(date, prayer),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

    internal fun artwork(context: Context): Bitmap? = BitmapFactory.decodeResource(
        context.resources, R.drawable.art_mosque, BitmapFactory.Options().apply { inSampleSize = 2 },
    )

    /** Unfolded, the notification shows a verse with its place in the Quran. */
    internal suspend fun NotificationCompat.Builder.withVerse(context: Context, date: LocalDate, turn: Int, first: String) = apply {
        val ref = DailyVerse.of(date, turn)
        val ayah = context.container.library.surah(ref.surah)[ref.ayah - 1]
        val language = context.resources.configuration.textLanguage()
        val name = Surahs.name(ref.surah, language)
        val lines = listOfNotNull(first, ayah.arabic, ayah.meaning(language).takeIf(String::isNotEmpty), "$name $ref")
        setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
    }

    private fun vibratingChannel(context: Context): String {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(VIBRATE_CHANNEL, context.getString(R.string.channel_vibrate), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 500, 300, 500)
            },
        )
        return VIBRATE_CHANNEL
    }

    /**
     * Returns the channel to use. Android fixes the tone and vibration of a channel once it exists,
     * so every choice gets a channel of its own and the earlier one is removed.
     */
    private fun createChannels(context: Context, alerts: Alerts?, fiveSeconds: Boolean): String {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(SILENT_CHANNEL, context.getString(R.string.channel_silent), NotificationManager.IMPORTANCE_LOW),
        )
        if (alerts == null) return SILENT_CHANNEL
        val id = "${SOUND_CHANNEL}_${"${alerts.tone}|${alerts.vibrate}|$fiveSeconds".hashCode()}"
        manager.notificationChannels.filter { it.id.startsWith(SOUND_CHANNEL) && it.id != id }
            .forEach { manager.deleteNotificationChannel(it.id) }
        manager.createNotificationChannel(
            NotificationChannel(id, context.getString(R.string.channel_sound), NotificationManager.IMPORTANCE_HIGH).apply {
                alerts.tone?.let {
                    setSound(
                        it.toUri(),
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
                    )
                }
                enableVibration(alerts.vibrate)
                if (alerts.vibrate) vibrationPattern = if (fiveSeconds) longArrayOf(0, 700, 300, 700, 300, 700, 300, 700, 300, 1000) else longArrayOf(0, 400, 250, 400)
            },
        )
        return id
    }
}

internal fun Intent.putSlot(date: LocalDate, prayer: Prayer): Intent =
    putExtra("date", date.toString()).putExtra("prayer", prayer.name)

internal fun Intent.slot(): Pair<LocalDate, Prayer>? {
    val date = getStringExtra("date") ?: return null
    val prayer = getStringExtra("prayer") ?: return null
    return LocalDate.parse(date) to Prayer.valueOf(prayer)
}
