// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.reminder

import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import app.hamrah.prayer.R
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.ui.AzanActivity
import java.time.LocalDate

/**
 * The Azan as a call: with a dark or locked screen Android opens [AzanActivity], otherwise a window drops down from
 * the top that stays until something is chosen. Only a loud channel may do either.
 */
object FullScreen {
    private const val CHANNEL = "azan"
    private const val TRY_AFTER = 6_000L

    /** Its sound is the Azan itself, so the channel has none. */
    private fun channel(context: Context): String {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.channel_azan), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
            },
        )
        return CHANNEL
    }

    internal fun NotificationCompat.Builder.likeACall(context: Context, date: LocalDate, prayer: Prayer, fill: Boolean) = apply {
        setChannelId(channel(context))
        setCategory(NotificationCompat.CATEGORY_ALARM)
        setPriority(NotificationCompat.PRIORITY_MAX)
        setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        setContentIntent(page(context, date, prayer))
        if (fill) setFullScreenIntent(page(context, date, prayer), true)
    }

    private fun page(context: Context, date: LocalDate, prayer: Prayer) = PendingIntent.getActivity(
        context, 3,
        Intent(context, AzanActivity::class.java).putSlot(date, prayer).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Calls the Azan in a few seconds the way the real one comes, so that there is time to turn the screen off. */
    fun tryIt(context: Context, date: LocalDate, prayer: Prayer) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(
            context, 0, Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_TRY).putSlot(date, prayer),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val at = SystemClock.elapsedRealtime() + TRY_AFTER
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
        if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, intent)
        else alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, intent)
    }

    /** The page of the phone on which the owner has to allow it, with what to say about it. Null when nothing is in the way. */
    fun hindrance(context: Context): Pair<Int, Intent>? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && !context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()) {
            return R.string.fs_android to Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, "package:${context.packageName}".toUri())
        }
        if (isXiaomi && XIAOMI_SWITCHES.any { !isAllowed(context, it) }) {
            return R.string.fs_xiaomi to Intent("miui.intent.action.APP_PERM_EDITOR").setPackage("com.miui.securitycenter").putExtra("extra_pkgname", context.packageName)
        }
        return null
    }

    private val isXiaomi = Build.MANUFACTURER.lowercase() in setOf("xiaomi", "redmi", "poco")

    /** "Show on Lock screen" and "Open new windows while running in the background", both off for new apps on these phones. */
    private val XIAOMI_SWITCHES = listOf(10020, 10021)

    /** These two have no public name. A phone that does not answer is taken to allow them, so that nobody is sent there for nothing. */
    @Suppress("DiscouragedPrivateApi")
    private fun isAllowed(context: Context, switch: Int): Boolean = try {
        val number = Int::class.javaPrimitiveType
        AppOpsManager::class.java.getMethod("checkOpNoThrow", number, number, String::class.java)
            .invoke(context.getSystemService(AppOpsManager::class.java), switch, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
    } catch (_: ReflectiveOperationException) {
        true
    }
}
