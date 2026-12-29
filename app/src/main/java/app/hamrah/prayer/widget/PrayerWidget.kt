// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.hamrah.prayer.MainActivity
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.core.time.PrayerSlot
import app.hamrah.prayer.data.DaySummary
import app.hamrah.prayer.data.LogSource
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.PrayerStats
import app.hamrah.prayer.data.PrayerStatus
import app.hamrah.prayer.data.daysLeft
import app.hamrah.prayer.sync.prayedOn
import app.hamrah.prayer.ui.formatTime
import app.hamrah.prayer.ui.prayerLabel
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf

private data class WidgetState(
    val needsSetup: Boolean = false,
    val current: PrayerSlot? = null,
    val prayedAt: Instant? = null,
    val next: PrayerSlot? = null,
    /** Hides the button without giving a reason: a home screen can be seen by anyone. */
    val paused: Boolean = false,
    /** Fajr to Isha of today; null for no entry. */
    val today: List<PrayerStatus?> = emptyList(),
    val summary: DaySummary? = null,
    val streak: Int = 0,
    val treatIn: Int = 0,
    /** Prayers of today of everybody who shares them, the owner included, and how many people that are; null when nobody does. */
    val together: Int? = null,
    val people: Int = 0,
)

private val SMALL = DpSize(140.dp, 100.dp)
private val WIDE = DpSize(250.dp, 100.dp)
private val LARGE = DpSize(250.dp, 190.dp)
private val TALL = DpSize(250.dp, 225.dp)
private val IVORY = Color(0xFFF4F1E4)
private val GOLD = Color(0xFFE2B84F)

/**
 * The prayer whose time it is with one button; larger sizes add the five prayers of the day and
 * then the numbers behind them.
 */
class PrayerWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(SMALL, WIDE, LARGE, TALL))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val states = widgetStates(context)
        val initial = states.first()
        provideContent {
            val state by states.collectAsState(initial)
            WidgetContent(state)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun widgetStates(context: Context): Flow<WidgetState> {
        val container = context.container
        val schedule = container.schedule
        val ticks = flow {
            while (true) {
                emit(container.clock.instant())
                delay(30_000)
            }
        }
        return combine(container.settings.settings, ticks, ::Pair).flatMapLatest { (settings, now) ->
            val owner = settings.owner ?: return@flatMapLatest flowOf(WidgetState(needsSetup = true))
            schedule.minutes = settings.minutes
            schedule.rules = settings.rules
            val current = schedule.current(now, settings.place)
            val today = schedule.prayerDate(now, settings.place)
            combine(container.prayers.observeAll(owner.id), container.pauses.pauses, container.family.parts) { entries, pauses, family ->
                val others = family.values.mapNotNull { it.prayedOn(today, now)?.takeIf { count -> count > 0 } }
                val ofDay = entries.filter { it.date == today }
                val streak = PrayerStats.of(entries, today, pauses.days(schedule.zone, today)).streakDays
                WidgetState(
                    current = current,
                    prayedAt = ofDay.firstOrNull { it.prayer == current?.prayer }?.prayedAt,
                    next = schedule.next(now, settings.place),
                    paused = current?.let { pauses.touches(it.window) } ?: pauses.isQuiet(now),
                    today = Prayer.farz.map { prayer -> ofDay.firstOrNull { it.prayer == prayer }?.status },
                    summary = DaySummary.of(ofDay),
                    streak = streak,
                    treatIn = settings.reward.daysLeft(streak),
                    together = others.takeIf { it.isNotEmpty() }?.let { it.sum() + DaySummary.of(ofDay).done },
                    people = others.size + 1,
                )
            }
        }
    }
}

@Composable
private fun WidgetContent(state: WidgetState) {
    // The application context carries the language chosen in the app.
    val context = LocalContext.current.applicationContext
    val size = LocalSize.current
    val body = TextStyle(ColorProvider(IVORY), 13.sp)
    // One look on every wallpaper, by day and by night.
    Box(
        GlanceModifier.fillMaxSize().background(ImageProvider(R.drawable.widget_background))
            .clickable(actionStartActivity<MainActivity>()),
        contentAlignment = Alignment.BottomEnd,
    ) {
        Image(ImageProvider(R.drawable.art_mosque), null, GlanceModifier.size(92.dp))
    }
    Column(
        modifier = GlanceModifier.fillMaxSize().padding(16.dp).clickable(actionStartActivity<MainActivity>()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.needsSetup) {
            Text(context.getString(R.string.widget_setup), style = body)
            return@Column
        }
        PrayerPart(context, state, body)
        if (size.width >= WIDE.width) {
            Spacer(GlanceModifier.height(10.dp))
            Dots(context, state)
        }
        val summary = state.summary
        if (size.height >= LARGE.height && summary != null) {
            Spacer(GlanceModifier.height(8.dp))
            if (!state.paused) {
                Text(
                    context.getString(R.string.day_line, summary.done, Prayer.farz.size, summary.remaining, summary.missed, summary.madeUp),
                    style = body,
                )
            }
            Text(context.getString(R.string.streak_line, state.streak, state.treatIn), style = body)
            // Nothing here during a pause: the number would show that the own part is missing.
            if (size.height >= TALL.height && !state.paused && state.together != null) {
                Text(context.getString(R.string.day_together, state.together, state.people * Prayer.farz.size), style = body)
            }
        }
    }
}

@Composable
private fun PrayerPart(context: Context, state: WidgetState, body: TextStyle) {
    val title = TextStyle(ColorProvider(IVORY), 22.sp, FontWeight.Bold)
    val current = state.current
    when {
        current != null -> {
            Text(context.prayerLabel(current.prayer, current.date), style = title)
            Text(context.getString(R.string.until_time, context.formatTime(current.window.end)), style = body)
            Spacer(GlanceModifier.height(8.dp))
            if (state.prayedAt != null) {
                Text(context.getString(R.string.prayed_at, context.formatTime(state.prayedAt)), style = body)
            } else if (!state.paused) {
                Text(
                    context.getString(R.string.mark_prayed),
                    GlanceModifier.background(ImageProvider(R.drawable.widget_button))
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .clickable(
                            actionRunCallback<LogPrayerAction>(
                                actionParametersOf(
                                    LogPrayerAction.DATE to current.date.toString(),
                                    LogPrayerAction.PRAYER to current.prayer.name,
                                ),
                            ),
                        ),
                    TextStyle(ColorProvider(Color(0xFF2A1D00)), 15.sp, FontWeight.Bold),
                )
            }
        }
        state.next != null -> {
            Text(context.getString(R.string.next_prayer), style = body)
            Text(context.prayerLabel(state.next.prayer, state.next.date), style = title)
            Text(context.formatTime(state.next.window.start), style = body)
        }
    }
}

/** The five prayers: a tick, a cross for a missed one, a ring for no entry. Never by colour alone. */
@Composable
private fun Dots(context: Context, state: WidgetState) = Row {
    val date = state.next?.date ?: return@Row
    Prayer.farz.zip(state.today).forEach { (prayer, status) ->
        val (sign, color) = when (status) {
            PrayerStatus.ADA, PrayerStatus.QAZA_DONE -> "●" to GOLD
            PrayerStatus.QAZA_DUE -> "✕" to Color(0xFFFFB4A9)
            null -> "○" to IVORY
        }
        Column(GlanceModifier.padding(end = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(sign, style = TextStyle(ColorProvider(color), 16.sp, FontWeight.Bold))
            Text(context.prayerLabel(prayer, date), style = TextStyle(ColorProvider(IVORY), 10.sp), maxLines = 1)
        }
    }
}

/** Records the prayer that was on screen when tapped, even if the widget was a little stale. */
class LogPrayerAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val container = context.container
        val date = LocalDate.parse(parameters[DATE] ?: return)
        val prayer = Prayer.valueOf(parameters[PRAYER] ?: return)
        // With the app lock on, whoever holds the phone has to open the app first.
        if (container.lock.state.value.enabled) {
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val settings = container.settings.settings.first()
        val owner = settings.owner ?: return
        container.schedule.minutes = settings.minutes
        container.schedule.rules = settings.rules
        container.prayers.log(owner.id, date, prayer, settings.place, source = LogSource.WIDGET)
    }

    companion object {
        val DATE = ActionParameters.Key<String>("date")
        val PRAYER = ActionParameters.Key<String>("prayer")
    }
}
class PrayerWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PrayerWidget()
}

/** Redraws the widget whenever a prayer window opens or closes, then schedules the next redraw. */
class WidgetRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = applicationContext.container
        container.settingsNow().let { settings ->
            container.schedule.minutes = settings.minutes
            container.schedule.rules = settings.rules
        }
        HamrahWidget.refresh(applicationContext)
        container.steps.update()
        val now = container.clock.instant()
        val boundary = container.schedule.nextBoundary(now, container.settings.settings.first().place)
        enqueue(
            applicationContext,
            Duration.between(now, boundary).plusSeconds(1),
            ExistingWorkPolicy.APPEND_OR_REPLACE,
        )
        return Result.success()
    }

    companion object {
        fun start(context: Context) = enqueue(context, Duration.ZERO, ExistingWorkPolicy.REPLACE)

        private fun enqueue(context: Context, delay: Duration, policy: ExistingWorkPolicy) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "widget-refresh",
                policy,
                OneTimeWorkRequestBuilder<WidgetRefreshWorker>().setInitialDelay(delay).build(),
            )
        }
    }
}
