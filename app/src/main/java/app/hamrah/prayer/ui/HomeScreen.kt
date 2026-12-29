// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.sky.Moon
import app.hamrah.prayer.core.time.GeoPoint
import app.hamrah.prayer.core.time.HijriCalendar
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.core.time.PrayerSlot
import app.hamrah.prayer.data.PrayerStatus
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.Weather
import app.hamrah.prayer.data.daysLeft
import app.hamrah.prayer.data.ReminderMode
import app.hamrah.prayer.diagnostics.CrashLog
import app.hamrah.prayer.reminder.FullScreen
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.math.roundToInt

/** Home in full view: what lies between its cards at least; whatever height is left over is spread evenly. */
private class Spread(override val spacing: Dp) : Arrangement.Vertical {
    override fun Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) =
        with(Arrangement.SpaceBetween) { arrange(totalSize, sizes, outPositions) }
}

/** From the roomy to the tight look; 0 is roomy, 1 is as tight as it stays comfortable. */
private fun between(roomy: Int, tight: Int, share: Float): Dp = lerp(roomy.dp, tight.dp, share)

/** How tight Home was last on this phone, so that it does not have to find out at every start. */
private val lastFit = mutableMapOf<String, Float>()

/**
 * Only what matters right now: the prayer, the day at a glance and four shortcuts. All of it is seen
 * at once: on a low screen the pictures and gaps get smaller until the last row stands above the bar.
 * Only when even that is not enough, as with a very large font or on a special day, the page scrolls.
 */
@Composable
fun HomeScreen(
    state: TrackerState,
    settings: Settings,
    onLogNow: (PrayerSlot) -> Unit,
    onShowPrayers: () -> Unit,
    onOpen: (Page) -> Unit,
) {
    val context = LocalContext.current
    val container = context.container
    val open = LocalOpen.current
    val date = state.now.atZone(container.schedule.zone).toLocalDate()
    val hijri = remember(date, settings.hijriOffsetDays) { HijriCalendar.of(date, settings.hijriOffsetDays) }
    val weather by produceState<Weather?>(null, settings.place) { value = container.weather.load(settings.place) }

    val specials = remember(hijri) { HijriCalendar.specialDays(hijri) }
    val sync by container.autoBackup.state.collectAsStateWithLifecycle()
    val notice = CrashLog.hasUnseen(context)
    // Looked at again whenever the page comes back from the settings of the phone.
    var looks by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        looks++
        onPauseOrDispose {}
    }
    val called = remember(looks, settings.alerts, settings.reminders) {
        settings.alerts.fullScreen && settings.reminders.values.any { it == ReminderMode.AZAN } && FullScreen.hindrance(context) != null
    }
    val extras = listOf(notice, called, sync.needsOwner, specials.isNotEmpty(), hijri.month == HijriCalendar.RAMADAN).count { it }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val free = maxHeight - LocalBottomSpace.current - 8.dp
        val key = "${maxWidth.value.toInt()} ${free.value.toInt()} ${density.fontScale} $extras ${LocalConfiguration.current.locales[0]} ${settings.home.style}"
        // A first guess from the height; the page corrects it when its cards turn out to be higher.
        var tight by remember(key) { mutableFloatStateOf(lastFit[key] ?: ((840.dp - free) / 220.dp).coerceIn(0f, 1f)) }
        // Until then nothing is shown: a page that shrinks before the eyes looks broken.
        var settled by remember(key) { mutableStateOf(key in lastFit) }
        LaunchedEffect(key) {
            repeat(6) { withFrameNanos { } }
            settled = true
        }
        val room = with(density) { free.roundToPx() }
        // Letters give way last and least.
        val letters = Density(density.density, density.fontScale * (1f - 0.12f * ((tight - 0.5f) * 2).coerceIn(0f, 1f)))
        CompositionLocalProvider(LocalDensity provides letters) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = LocalBottomSpace.current + 8.dp)
            .onSizeChanged {
                val over = it.height - room
                // From wide to narrow the page loses about 220 dp, so one step is nearly always enough.
                if (over > 0 && tight < 1f) tight = (tight + maxOf(0.08f, over / with(density) { 220.dp.toPx() } + 0.03f)).coerceAtMost(1f)
                else {
                    lastFit[key] = tight
                    settled = true
                }
            }.graphicsLayer { alpha = if (settled) 1f else 0f }
            .heightIn(min = minOf(free, 900.dp)).padding(start = 18.dp, end = 18.dp, top = between(12, 4, tight)),
        verticalArrangement = Spread(between(14, 6, tight)),
    ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.greeting, callName(settings.profile)),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    // Leads to the calendar; the line below the text is what says so without colour.
                    val calendar = stringResource(R.string.calendar)
                    Text(
                        hijriText(hijri),
                        Modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = calendar, role = Role.Button) { onOpen(Page.CALENDAR) }
                            .padding(vertical = between(8, 3, tight)),
                        color = MaterialTheme.colorScheme.secondary, textDecoration = TextDecoration.Underline,
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                ProfilePhoto(
                    settings.profile, between(54, 46, tight), Modifier.pressable(CircleShape) { onOpen(Page.PROFILE) },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SearchPill(Modifier.weight(1f)) { onOpen(Page.SEARCH) }
                if (settings.comfort.voiceCommands) VoiceButton { said -> open(Page.ASSISTANT, said.replace("|", " ")) }
                LanguageButton()
            }
            if (notice) {
                HamrahCard(onClick = { onOpen(Page.CHECK) }, padding = 12.dp) {
                    Text(stringResource(R.string.check_hint), color = MaterialTheme.colorScheme.secondary)
                }
            }
            if (called) {
                HamrahCard(onClick = { onOpen(Page.AZAN) }, padding = 12.dp) {
                    Text(stringResource(R.string.fs_home), color = MaterialTheme.colorScheme.secondary)
                }
            }
            if (sync.needsOwner) BackupHint { onOpen(Page.BACKUP) }
            PrayerHero(state, tight, onLogNow)
            FiveToday(state, settings, tight, onShowPrayers)
            if (specials.isNotEmpty()) {
                HamrahCard(onClick = { open(Page.CALENDAR, "day:$date") }, padding = between(14, 8, tight)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Art(R.drawable.art_lantern, between(56, 36, tight))
                        Column(Modifier.weight(1f)) {
                            if (tight < 0.5f) Text(stringResource(R.string.today), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            specials.forEach { Text(stringResource(specialDayLabel(it)), style = MaterialTheme.typography.titleMedium) }
                        }
                    }
                }
            }
            if (hijri.month == HijriCalendar.RAMADAN) RamadanToday(date, state.now, settings.place) { onOpen(Page.FASTS) }
            HomeShortcuts(settings.profile, settings.home, onOpen, between(66, 50, tight))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val dust = weather?.air?.fine?.let { "PM2.5 ${it.roundToInt()}" }
                val temperature = weather?.let { ltr("${it.forecast.current.temperature.roundToInt()}°") }
                val art = between(50, 32, tight)
                Glance(Page.WEATHER, temperature ?: "–", Modifier.weight(1f), onOpen, tight, dust?.let(::ltr)) { Art(Page.WEATHER.art, art) }
                Glance(Page.MOON, "${(Moon.illumination(state.now) * 100).roundToInt()}%", Modifier.weight(1f), onOpen, tight) {
                    MoonDisc(state.now, art * 0.72f, Modifier.padding(art * 0.14f))
                }
                val sunset = remember(date, settings.place) { container.schedule.times(date, settings.place).maghrib }
                Glance(Page.SUN, context.formatTime(sunset), Modifier.weight(1f), onOpen, tight) { Art(Page.SUN.art, art) }
            }
    }
        }
    }
}

/** Sehri and Iftar; opens the page where the fast is recorded. */
@Composable
private fun RamadanToday(date: LocalDate, now: Instant, place: GeoPoint, onOpen: () -> Unit) {
    val context = LocalContext.current
    val times = remember(date, place) { context.container.schedule.times(date, place) }
    HamrahCard(onClick = onOpen, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Art(R.drawable.art_dates, 74.dp)
            Column(Modifier.weight(1f)) {
                InfoRow(R.string.sehri_ends, context.formatTime(times.fajr))
                InfoRow(R.string.iftar, context.formatTime(times.maghrib))
                FastCountdown(times.fajr, times.maghrib, now)
            }
        }
    }
}

@Composable
private fun Glance(
    page: Page,
    value: String,
    modifier: Modifier,
    onOpen: (Page) -> Unit,
    tight: Float,
    label: String? = null,
    picture: @Composable () -> Unit,
) {
    val shape = MaterialTheme.shapes.medium
    Column(
        modifier.pressable(shape) { onOpen(page) }.glass(shape).padding(vertical = between(10, 5, tight), horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        picture()
        Text(value, style = MaterialTheme.typography.titleMedium, maxLines = 1)
        Text(
            label ?: stringResource(if (page == Page.SUN) R.string.sunset else page.shortTitle),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
        )
    }
}

/** The sky at that hour, from top to bottom. */
internal fun skyOf(prayer: Prayer?): List<Color> = when (prayer) {
    Prayer.FAJR -> listOf(Color(0xFF10284A), Color(0xFF2B4D6B), Color(0xFF8A6A5C))
    Prayer.ZUHR -> listOf(Color(0xFF0B6B5B), Color(0xFF0E7A62), Color(0xFF2C8F6C))
    Prayer.ASR -> listOf(Color(0xFF0D5A4A), Color(0xFF3A6B45), Color(0xFF9A7A35))
    Prayer.MAGHRIB -> listOf(Color(0xFF3A2350), Color(0xFF7A3B4E), Color(0xFFB5683A))
    Prayer.ISHA -> listOf(Color(0xFF071B2E), Color(0xFF0A3532), Color(0xFF0E4F3B))
    else -> listOf(Color(0xFF0A4F42), Color(0xFF12705A), Color(0xFF4B8E68))
}

@Composable
private fun PrayerHero(state: TrackerState, tight: Float, onLogNow: (PrayerSlot) -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val current = state.current
    val entry = state.todayRows.firstOrNull { it.slot.prayer == current?.prayer }?.entry
    val shape = RoundedCornerShape(32.dp)
    val slot = current ?: state.next

    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Box(
            Modifier.fillMaxWidth().clip(shape).background(Brush.verticalGradient(skyOf(current?.prayer))).heightIn(min = between(232, 176, tight)),
        ) {
            Box(
                Modifier.matchParentSize().background(
                    Brush.horizontalGradient(listOf(Color(0x59000000), Color.Transparent)),
                ),
            )
            // Large, at the lower corner. Its picture has a clear edge of its own, so nothing of it is cut off.
            BoxWithConstraints(Modifier.matchParentSize()) {
                Art(R.drawable.art_mosque_large, minOf(maxWidth * 0.62f, maxHeight), Modifier.align(Alignment.BottomEnd).offset(x = 8.dp, y = 2.dp))
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = between(20, 13, tight))) {
                Column(Modifier.fillMaxWidth(0.52f), verticalArrangement = Arrangement.spacedBy(between(4, 1, tight))) {
                Text(
                    stringResource(if (current != null) R.string.now_prayer else R.string.next_prayer),
                    style = MaterialTheme.typography.labelLarge, color = Color(0xFFF6DD9A),
                )
                Text(
                    context.prayerLabel(slot.prayer, slot.date), style = MaterialTheme.typography.displayMedium, maxLines = 1,
                    autoSize = TextAutoSize.StepBased(minFontSize = 22.sp, maxFontSize = MaterialTheme.typography.displayMedium.fontSize),
                )
                Text(
                    if (current != null) {
                        stringResource(R.string.until_time, context.formatTime(current.window.end))
                    } else {
                        context.formatTime(state.next.window.start)
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
                val jamaat = state.todayRows.firstOrNull { it.slot.prayer == slot.prayer && it.slot.date == slot.date }?.jamaat
                if (jamaat != null && state.now < jamaat && !state.pausedToday) {
                    Text(
                        stringResource(R.string.jamaat_at, context.formatTime(jamaat)),
                        style = MaterialTheme.typography.titleSmall, color = Color(0xFFF6DD9A),
                    )
                }
                val left = Duration.between(state.now, if (current != null) current.window.end else state.next.window.start)
                Text(
                    stringResource(R.string.time_left, left.toHours().toInt(), (left.toMinutes() % 60).toInt()),
                    color = Color.White.copy(alpha = 0.78f), style = MaterialTheme.typography.bodySmall,
                )
                if (state.makroohNow) {
                    Text(stringResource(R.string.makrooh_now), color = Color(0xFFFFD9A0), style = MaterialTheme.typography.titleSmall)
                }
                }
                Box(Modifier.padding(top = between(14, 7, tight))) {
                    AnimatedContent(entry?.prayedAt, label = "prayed") { prayedAt ->
                        when {
                            current == null || (state.pausedToday && prayedAt == null) -> Unit
                            prayedAt != null -> Row(
                                Modifier.clip(CircleShape).background(Color(0x40000000)).padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                StatusDisc(true, 30.dp, Color.Transparent)
                                Text(
                                    stringResource(R.string.prayed_at, context.formatTime(prayedAt)),
                                    Modifier.padding(end = 10.dp), style = MaterialTheme.typography.titleSmall,
                                )
                            }
                            else -> GoldButton(stringResource(R.string.mark_prayed), {
                                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                onLogNow(current)
                            })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FiveToday(state: TrackerState, settings: Settings, tight: Float, onShowPrayers: () -> Unit) {
    val context = LocalContext.current
    HamrahCard(onClick = onShowPrayers, padding = between(14, 8, tight)) {
        Row(Modifier.fillMaxWidth()) {
            state.todayRows.filter { it.slot.prayer in Prayer.farz }.forEach { row ->
                val now = state.now in row.slot.window
                Column(
                    Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(between(5, 4, tight)),
                ) {
                    StatusDisc(
                        done = row.entry?.status == PrayerStatus.ADA || row.entry?.status == PrayerStatus.QAZA_DONE,
                        size = between(38, 30, tight),
                        ring = when {
                            row.entry?.status == PrayerStatus.QAZA_DUE -> MaterialTheme.colorScheme.error
                            now -> MaterialTheme.colorScheme.secondary
                            else -> MaterialTheme.colorScheme.outlineVariant
                        },
                    )
                    Text(
                        context.prayerLabel(row.slot.prayer, row.slot.date), style = MaterialTheme.typography.labelMedium,
                        color = if (now) MaterialTheme.colorScheme.secondary else LocalContentColor.current,
                        maxLines = 1, textAlign = TextAlign.Center,
                    )
                }
            }
        }
        val day = state.summary
        Text(
            if (state.pausedToday) {
                stringResource(R.string.streak_days, state.stats.streakDays)
            } else {
                stringResource(R.string.day_line, day.done, Prayer.farz.size, day.remaining, day.missed, day.madeUp) + "\n" +
                    stringResource(R.string.streak_line, state.stats.streakDays, settings.reward.daysLeft(state.stats.streakDays))
            },
            Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
