// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.reminder

import android.content.Context
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.data.AirLevel
import app.hamrah.prayer.data.DaySummary
import app.hamrah.prayer.data.Extra
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.UvLevel
import app.hamrah.prayer.ui.airLabel
import app.hamrah.prayer.ui.formatTime
import app.hamrah.prayer.ui.specialDayLabel
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Puts the small reminders into words. Nothing appears when its moment has passed or there is nothing to say. */
object ExtraNotifications {
    private const val FIRST_ID = 20

    suspend fun show(context: Context, kind: Extra, date: LocalDate, settings: Settings, now: Instant) {
        val planned = extrasOf(date, setOf(kind), settings, context.container.schedule).map { it.second }
        // A phone that was switched off delivers late; most of these are useless after an hour.
        if (planned.none { Duration.between(it, now) in Duration.ofMinutes(-1)..Duration.ofHours(1) }) return
        val (title, text) = words(context, kind, date, settings, now) ?: return
        PrayerNotifications.showSmall(context, FIRST_ID + kind.ordinal, title, text)
    }

    private suspend fun words(context: Context, kind: Extra, date: LocalDate, settings: Settings, now: Instant): Pair<String, String?>? {
        val container = context.container
        val times = container.schedule.times(date, settings.place)
        fun say(title: Int, text: Int? = null) = context.getString(title) to text?.let(context::getString)
        return when (kind) {
            Extra.SEHRI -> times.fajr.takeIf { it > now }?.let { context.getString(R.string.nt_sehri, context.formatTime(it)) to null }
            Extra.IFTAR -> times.maghrib.takeIf { it > now }
                ?.let { context.getString(R.string.nt_iftar, context.formatTime(it)) to context.getString(R.string.nt_iftar_text) }
            Extra.MAKROOH -> times.makroohWindows.firstOrNull { now in it }
                ?.let { context.getString(R.string.nt_makrooh, context.formatTime(it.end)) to context.getString(R.string.nt_makrooh_text) }
            Extra.SPECIAL_DAY -> evesOf(date, settings).takeIf { it.isNotEmpty() }?.let { days ->
                val names = days.joinToString(" · ") { context.getString(specialDayLabel(it)) }
                context.getString(R.string.nt_event, names) to context.getString(R.string.nt_event_text)
            }
            Extra.WHITE_DAYS -> say(R.string.nt_white, R.string.nt_white_text)
            Extra.MONDAY_THURSDAY -> say(R.string.nt_sunnah_fast)
            Extra.KAHF -> say(R.string.nt_kahf, R.string.nt_kahf_text)
            Extra.ADHKAR -> say(if (now < times.zuhr) R.string.nt_morning else R.string.nt_evening, R.string.nt_adhkar_text)
            Extra.TAHAJJUD -> times.nextFajr.takeIf { it > now }
                ?.let { context.getString(R.string.nt_tahajjud) to context.getString(R.string.until_time, context.formatTime(it)) }
            Extra.OPEN_PRAYERS -> {
                val owner = settings.owner ?: return null
                val open = DaySummary.of(container.prayers.observeDay(owner.id, date).first()).remaining
                if (open == 0) null else context.getString(R.string.nt_open, open) to context.getString(R.string.nt_open_text)
            }
            Extra.AIR -> weather(context, date, settings)
        }
    }

    /** Only on days on which it matters: bad air or a strong sun. */
    private suspend fun weather(context: Context, date: LocalDate, settings: Settings): Pair<String, String?>? {
        val container = context.container
        // A receiver may not wait long for a slow connection.
        val weather = withTimeoutOrNull(8_000) { container.scope.async { container.weather.load(settings.place) }.await() } ?: return null
        val air = weather.air?.takeIf { (it.level ?: AirLevel.GOOD) >= AirLevel.UNHEALTHY }
        val sun = weather.day(date)?.uvIndex?.takeIf { UvLevel.of(it) >= UvLevel.VERY_HIGH }
        val lines = listOfNotNull(
            air?.let { context.getString(R.string.air_advice) },
            sun?.let { context.getString(R.string.nt_sun, it.roundToInt()) },
        )
        val title = air?.level?.let { context.getString(R.string.nt_air, context.getString(airLabel(it)), (air.fine ?: 0.0).roundToInt()) }
            ?: sun?.let { context.getString(R.string.nt_sun_title) } ?: return null
        return title to lines.joinToString("\n")
    }
}
