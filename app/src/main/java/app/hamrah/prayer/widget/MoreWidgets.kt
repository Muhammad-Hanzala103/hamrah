// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.widget

import android.content.Context
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.hamrah.prayer.AppContainer
import app.hamrah.prayer.MainActivity
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.HijriCalendar
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.data.DailyVerse
import app.hamrah.prayer.data.PrayerStats
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.Surahs
import app.hamrah.prayer.data.TextLanguage
import app.hamrah.prayer.data.UvLevel
import app.hamrah.prayer.data.daysLeft
import app.hamrah.prayer.ui.airLabel
import app.hamrah.prayer.ui.formatDate
import app.hamrah.prayer.ui.formatTime
import app.hamrah.prayer.ui.prayerLabel
import app.hamrah.prayer.ui.specialDayLabel
import app.hamrah.prayer.ui.textLanguage
import app.hamrah.prayer.ui.uvLabel
import app.hamrah.prayer.ui.weatherLabel
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first

private val IVORY = Color(0xFFF4F1E4)
private val GOLD = Color(0xFFE2B84F)

/** All widgets of the app, as the page "Widgets" offers them. */
enum class HamrahWidget(
    @StringRes val title: Int, @StringRes val about: Int, @DrawableRes val art: Int,
    val receiver: Class<out GlanceAppWidgetReceiver>, internal val create: () -> GlanceAppWidget,
) {
    PRAYER(R.string.wd_prayer, R.string.widget_note, R.drawable.art_mosque, PrayerWidgetReceiver::class.java, ::PrayerWidget),
    TIMES(R.string.wd_times, R.string.wd_times_note, R.drawable.art_sun, TimesWidgetReceiver::class.java, ::TimesWidget),
    COUNTDOWN(R.string.wd_countdown, R.string.wd_countdown_note, R.drawable.art_hourglass, CountdownWidgetReceiver::class.java, ::CountdownWidget),
    DATE(R.string.wd_date, R.string.wd_date_note, R.drawable.art_moon, DateWidgetReceiver::class.java, ::DateWidget),
    WEATHER(R.string.wd_weather, R.string.wd_weather_note, R.drawable.art_weather, WeatherWidgetReceiver::class.java, ::WeatherWidget),
    VERSE(R.string.wd_verse, R.string.wd_verse_note, R.drawable.art_quran, VerseWidgetReceiver::class.java, ::VerseWidget),
    STREAK(R.string.wd_streak, R.string.wd_streak_note, R.drawable.art_flame, StreakWidgetReceiver::class.java, ::StreakWidget),
    ;

    companion object {
        /** Redraws those that are on a home screen; the others cost nothing. */
        suspend fun refresh(context: Context) = entries.forEach { it.create().updateAll(context) }
    }
}

/** A widget that is read once per drawing. [HamrahWidget.refresh] runs at every prayer time and after every change. */
abstract class SimpleWidget<T : Any>(@param:DrawableRes private val art: Int) : GlanceAppWidget() {
    /** Null when there is nothing to show yet. */
    protected abstract suspend fun load(context: Context, container: AppContainer, settings: Settings, now: Instant): T?

    @Composable
    protected abstract fun Content(context: Context, value: T)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val container = context.container
        val settings = container.settingsNow()
        container.schedule.minutes = settings.minutes
        container.schedule.rules = settings.rules
        val ready = settings.owner != null
        val value = if (ready) load(context, container, settings, container.clock.instant()) else null
        provideContent {
            // The application context carries the language chosen in the app.
            val texts = LocalContext.current.applicationContext
            Box(
                GlanceModifier.fillMaxSize().background(ImageProvider(R.drawable.widget_background)).clickable(actionStartActivity<MainActivity>()),
                contentAlignment = Alignment.BottomEnd,
            ) { Image(ImageProvider(art), null, GlanceModifier.size(56.dp).padding(6.dp)) }
            Column(
                GlanceModifier.fillMaxSize().padding(14.dp).clickable(actionStartActivity<MainActivity>()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    !ready -> Line(texts.getString(R.string.widget_setup))
                    value == null -> Line(texts.getString(R.string.wd_nothing))
                    else -> Content(texts, value)
                }
            }
        }
    }
}

@Composable
private fun Line(text: String, size: TextUnit = 13.sp, color: Color = IVORY, bold: Boolean = false, lines: Int = 3, align: TextAlign = TextAlign.Start) =
    Text(text, style = TextStyle(ColorProvider(color), size, if (bold) FontWeight.Bold else FontWeight.Normal, textAlign = align), maxLines = lines)

data class TimesRow(val label: String, val time: String, val isNow: Boolean)

/** The timetable of the day. */
class TimesWidget : SimpleWidget<List<TimesRow>>(R.drawable.art_mosque) {
    override suspend fun load(context: Context, container: AppContainer, settings: Settings, now: Instant): List<TimesRow> {
        val schedule = container.schedule
        val date = schedule.prayerDate(now, settings.place)
        val times = schedule.times(date, settings.place)
        val current = schedule.current(now, settings.place)?.prayer
        val rows = Prayer.farz.map { TimesRow(context.applicationContext.prayerLabel(it, date), context.formatTime(schedule.window(it, times).start), it == current) }
        return rows.take(1) + TimesRow(context.applicationContext.getString(R.string.sunrise), context.formatTime(times.sunrise), false) + rows.drop(1)
    }

    @Composable
    override fun Content(context: Context, value: List<TimesRow>) = Column {
        value.forEach { row ->
            Row(GlanceModifier.fillMaxWidth().padding(vertical = 2.dp)) {
                // The present prayer is marked by a sign and by colour.
                Line(if (row.isNow) "● ${row.label}" else row.label, 14.sp, if (row.isNow) GOLD else IVORY, row.isNow, 1)
                Spacer(GlanceModifier.defaultWeight())
                Line(row.time, 14.sp, if (row.isNow) GOLD else IVORY, row.isNow, 1)
            }
        }
    }
}

data class Countdown(val label: String, val time: String, val at: Instant, val now: Instant)

/** Counts down by itself, second by second, without waking the app. */
class CountdownWidget : SimpleWidget<Countdown>(R.drawable.art_hourglass) {
    override suspend fun load(context: Context, container: AppContainer, settings: Settings, now: Instant): Countdown {
        val next = container.schedule.next(now, settings.place)
        return Countdown(context.applicationContext.prayerLabel(next.prayer, next.date), context.formatTime(next.window.start), next.window.start, now)
    }

    @Composable
    override fun Content(context: Context, value: Countdown) = Column {
        Line(context.getString(R.string.next_prayer), 12.sp)
        Line("${value.label} · ${value.time}", 17.sp, GOLD, bold = true, lines = 1)
        val views = RemoteViews(context.packageName, R.layout.widget_countdown).apply {
            val base = SystemClock.elapsedRealtime() + Duration.between(value.now, value.at).toMillis()
            setChronometer(R.id.countdown, base, null, true)
            setChronometerCountDown(R.id.countdown, true)
        }
        AndroidRemoteViews(views, GlanceModifier.fillMaxWidth().height(42.dp))
    }
}

data class DateLines(val hijri: String, val date: String, val event: String?)

class DateWidget : SimpleWidget<DateLines>(R.drawable.art_moon) {
    override suspend fun load(context: Context, container: AppContainer, settings: Settings, now: Instant): DateLines {
        val texts = context.applicationContext
        val today = now.atZone(container.schedule.zone).toLocalDate()
        val hijri = HijriCalendar.of(today, settings.hijriOffsetDays)
        val event = HijriCalendar.specialDay(hijri)?.let { texts.getString(specialDayLabel(it)) }
            ?: HijriCalendar.upcoming(today, settings.hijriOffsetDays).first { !it.isRunning(today) }.let { coming ->
                val left = coming.daysLeft(today)
                texts.getString(specialDayLabel(coming.day)) + " · " + texts.resources.getQuantityString(R.plurals.in_days, left, left)
            }
        val month = texts.resources.getStringArray(R.array.hijri_months)[hijri.month - 1]
        return DateLines(texts.getString(R.string.hijri_date, hijri.day, month, hijri.year), texts.formatDate(today), event)
    }

    @Composable
    override fun Content(context: Context, value: DateLines) = Column {
        Line(value.hijri, 19.sp, GOLD, bold = true, lines = 2)
        Line(value.date, 13.sp, lines = 1)
        value.event?.let {
            Spacer(GlanceModifier.height(6.dp))
            Line(it, 12.sp, lines = 2)
        }
    }
}

class WeatherWidget : SimpleWidget<List<String>>(R.drawable.art_weather) {
    override suspend fun load(context: Context, container: AppContainer, settings: Settings, now: Instant): List<String>? {
        val texts = context.applicationContext
        val weather = container.weather.load(settings.place) ?: return null
        val current = weather.forecast.current
        return listOfNotNull(
            "${current.temperature.roundToInt()}°  " + texts.getString(weatherLabel(current.code)),
            weather.air?.let { air ->
                air.fine?.let { "PM2.5: ${it.roundToInt()}" + air.level?.let { level -> " · " + texts.getString(airLabel(level)) }.orEmpty() }
            },
            current.uvIndex?.let { "UV: ${it.roundToInt()} · " + texts.getString(uvLabel(UvLevel.of(it))) },
            // An old forecast has to say how old it is.
            texts.getString(R.string.wd_as_of, texts.formatTime(weather.fetchedAt)),
        )
    }

    @Composable
    override fun Content(context: Context, value: List<String>) = Column {
        Line(value.first(), 20.sp, GOLD, bold = true, lines = 1)
        value.drop(1).forEach { Line(it, 13.sp, lines = 1) }
    }
}

data class Verse(val arabic: String, val translation: String?, val place: String)

class VerseWidget : SimpleWidget<Verse>(R.drawable.art_quran) {
    override suspend fun load(context: Context, container: AppContainer, settings: Settings, now: Instant): Verse {
        val today: LocalDate = now.atZone(container.schedule.zone).toLocalDate()
        val ref = DailyVerse.of(today)
        val ayah = container.library.surah(ref.surah).first { it.number == ref.ayah }
        val language = context.applicationContext.resources.configuration.textLanguage()
        val name = Surahs.name(ref.surah, language)
        return Verse(ayah.arabic, ayah.meaning(language).takeIf(String::isNotEmpty), "$name $ref")
    }

    @Composable
    override fun Content(context: Context, value: Verse) = Column(GlanceModifier.fillMaxWidth()) {
        Line(value.arabic, 18.sp, GOLD, lines = 5, align = TextAlign.Center)
        value.translation?.let { Line(it, 13.sp, lines = 4, align = TextAlign.Center) }
        Line(value.place, 11.sp, lines = 1)
    }
}

data class Streak(val days: Int, val left: Int, val done: Int)

class StreakWidget : SimpleWidget<Streak>(R.drawable.art_flame) {
    override suspend fun load(context: Context, container: AppContainer, settings: Settings, now: Instant): Streak? {
        val owner = settings.owner ?: return null
        val today = container.schedule.prayerDate(now, settings.place)
        val entries = container.prayers.observeAll(owner.id).first()
        val days = PrayerStats.of(entries, today, container.pauses.pauses.first().days(container.schedule.zone, today)).streakDays
        return Streak(days, settings.reward.daysLeft(days), entries.count { it.date == today && it.prayer.isFarz && it.prayedAt != null })
    }

    @Composable
    override fun Content(context: Context, value: Streak) = Column {
        Line("${value.days}", 34.sp, GOLD, bold = true, lines = 1)
        Line(context.getString(R.string.streak_line, value.days, value.left), 12.sp, lines = 2)
        Line("●".repeat(value.done) + "○".repeat((Prayer.farz.size - value.done).coerceAtLeast(0)), 15.sp, GOLD, lines = 1)
    }
}

class TimesWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = TimesWidget() }
class CountdownWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = CountdownWidget() }
class DateWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = DateWidget() }
class WeatherWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = WeatherWidget() }
class VerseWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = VerseWidget() }
class StreakWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = StreakWidget() }
