// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.GeoPoint
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.core.time.PrayerTimeCalculator
import app.hamrah.prayer.core.time.TimeWindow
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** What can be opened below the way of the sun; one at a time, so that the page stays short. */
private enum class SunPart(@param:StringRes val title: Int) {
    PRAYERS(R.string.sun_part_prayers), MAKROOH(R.string.sun_part_makrooh), NAFL(R.string.sun_part_nafl),
    LIGHT(R.string.sun_part_light), WEEK(R.string.seven_days),
}

@Composable
fun SunScreen(state: TrackerState, place: GeoPoint) {
    val context = LocalContext.current
    val schedule = context.container.schedule
    // The date on the wall, not the prayer day, which lasts until Fajr.
    val today = state.now.atZone(schedule.zone).toLocalDate()
    var chosenText by rememberSaveable { mutableStateOf(today.toString()) }
    var choosing by remember { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf<SunPart?>(SunPart.PRAYERS) }
    val date = LocalDate.parse(chosenText)
    PageColumn {
        SunWay(date, place, state.now.takeIf { date == today })
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(Glyphs.Back, stringResource(R.string.previous_day), { chosenText = date.minusDays(1).toString() })
            Text(
                if (date == today) stringResource(R.string.today) + " · " + context.formatDate(date) else context.formatDate(date),
                Modifier.weight(1f).clip(CircleShape).clickable { choosing = true }.padding(vertical = 10.dp),
                textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium,
            )
            RoundIconButton(Glyphs.Forward, stringResource(R.string.next_day), { chosenText = date.plusDays(1).toString() })
        }
        if (date != today) TextButton({ chosenText = today.toString() }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.back_to_today)) }
        SunPart.entries.forEach { part ->
            Foldable(stringResource(part.title), open == part, { open = part.takeIf { open != part } }) {
                if (part == SunPart.WEEK) Week(date, place) { chosenText = it.toString() }
                else SunTimes(part, date, place, state.now)
            }
        }
        TimesSource()
    }
}

/** The sky from sunrise to sunset with the sun where it stands now; below the line at night. [now] is null for another day. */
@Composable
private fun SunWay(date: LocalDate, place: GeoPoint, now: Instant?) {
    val context = LocalContext.current
    val schedule = context.container.schedule
    val times = remember(date, place) { schedule.times(date, place) }
    val sky = sunSky(times.sunrise, times.maghrib, now)
    val light = Color.White
    val rtl = isRtl()
    val daylight = Duration.between(times.sunrise, times.maghrib)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Brush.verticalGradient(sky)).padding(horizontal = 22.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val next = when {
            now == null -> null
            now < times.sunrise -> R.string.sun_rises_in to times.sunrise
            now < times.maghrib -> R.string.sun_sets_in to times.maghrib
            else -> R.string.sun_rises_in to remember(date, place) { schedule.times(date.plusDays(1), place).sunrise }
        }
        Text(
            if (next == null) stringResource(R.string.sunset) else stringResource(next.first),
            style = MaterialTheme.typography.labelLarge, color = Color(0xFFF6DD9A),
        )
        Text(
            if (next == null) context.formatTime(times.maghrib) else spanText(Duration.between(now, next.second)),
            style = MaterialTheme.typography.headlineMedium, color = light, textAlign = TextAlign.Center,
        )
        val at = now?.let { sunPlace(times.sunrise, times.maghrib, it) }
        Canvas(Modifier.fillMaxWidth().padding(top = 14.dp).height(150.dp)) {
            val line = size.height * 0.76f
            val room = 16.dp.toPx()
            val across = size.width / 2 - room
            val high = line - room
            drawArc(
                light.copy(alpha = 0.45f), 180f, 180f, false, Offset(room, line - high), Size(across * 2, high * 2),
                style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 7.dp.toPx()))),
            )
            drawLine(light.copy(alpha = 0.55f), Offset(0f, line), Offset(size.width, line), 1.5.dp.toPx())
            if (at == null) return@Canvas
            // From 0 at sunrise over 1 at sunset to 2 at the next sunrise.
            val angle = PI * (1 - at)
            val x = size.width / 2 + (cos(angle) * across).toFloat() * if (rtl) -1 else 1
            val up = sin(angle).toFloat()
            val y = line - up * if (up >= 0) high else size.height - line - 4.dp.toPx()
            if (at in 0.0..1.0) {
                val from = if (rtl) 0f else 180f
                val turn = (180 * at).toFloat() * if (rtl) -1 else 1
                drawArc(Color(0xFFF6DD9A), from, turn, false, Offset(room, line - high), Size(across * 2, high * 2), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                drawCircle(Brush.radialGradient(listOf(Color(0x99FFE9A8), Color.Transparent), Offset(x, y), 34.dp.toPx()), 34.dp.toPx(), Offset(x, y))
                drawCircle(Color(0xFFFFD65C), 12.dp.toPx(), Offset(x, y))
            } else {
                drawCircle(light.copy(alpha = 0.35f), 7.dp.toPx(), Offset(x, y))
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SunEnd(R.string.sunrise, context.formatTime(times.sunrise), Alignment.Start, Modifier.weight(1f))
            SunEnd(R.string.sun_daylight, stringResource(R.string.time_span, daylight.toHours().toInt(), (daylight.toMinutes() % 60).toInt()), Alignment.CenterHorizontally, Modifier.weight(1.2f))
            SunEnd(R.string.sunset, context.formatTime(times.maghrib), Alignment.End, Modifier.weight(1f))
        }
    }
}

@Composable
private fun SunEnd(@StringRes label: Int, value: String, side: Alignment.Horizontal, modifier: Modifier) = Column(modifier, horizontalAlignment = side) {
    Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center)
    Text(value, style = MaterialTheme.typography.titleMedium, color = Color.White, textAlign = TextAlign.Center)
}

/** 0 at sunrise, 1 at sunset; between 1 and 2 at night, where one night is taken to last until the same sunrise a day later. */
internal fun sunPlace(sunrise: Instant, sunset: Instant, now: Instant): Double {
    fun part(from: Instant, to: Instant) = Duration.between(from, now).toMillis().toDouble() / Duration.between(from, to).toMillis()
    return when {
        now < sunrise -> 1 + part(sunset - Duration.ofDays(1), sunrise)
        now <= sunset -> part(sunrise, sunset)
        else -> 1 + part(sunset, sunrise + Duration.ofDays(1))
    }.coerceIn(0.0, 2.0)
}

private fun sunSky(sunrise: Instant, sunset: Instant, now: Instant?): List<Color> {
    val edge = Duration.ofMinutes(50)
    return when {
        now == null || (now > sunrise + edge && now < sunset - edge) -> listOf(Color(0xFF0B5F6B), Color(0xFF14806F), Color(0xFF7A9A5C))
        now < sunrise - edge || now > sunset + edge -> listOf(Color(0xFF071B2E), Color(0xFF0A3532), Color(0xFF0E4F3B))
        else -> listOf(Color(0xFF3A2350), Color(0xFF7A3B4E), Color(0xFFB5683A))
    }
}

@Composable
private fun spanText(span: Duration) = span.toMinutes().coerceAtLeast(0).let { stringResource(R.string.time_span, (it / 60).toInt(), (it % 60).toInt()) }

/** A card that shows only its title until it is opened. */
@Composable
internal fun Foldable(title: String, open: Boolean, onToggle: () -> Unit, content: @Composable () -> Unit) = HamrahCard(padding = 4.dp) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onToggle).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = if (open) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
        Icon(Glyphs.Forward, stringResource(if (open) R.string.hide else R.string.show), Modifier.size(20.dp).rotate(if (open == isRtl()) 90f else -90f), tint = MaterialTheme.colorScheme.secondary)
    }
    AnimatedVisibility(open) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
    }
}

@Composable
private fun SunTimes(part: SunPart, date: LocalDate, place: GeoPoint, now: Instant) {
    val context = LocalContext.current
    val schedule = context.container.schedule
    val times = remember(date, place) { schedule.times(date, place) }
    val light = remember(date, place) { PrayerTimeCalculator.twilight(date, place) }
    val (rising, noon, setting) = times.makroohWindows
    @Composable
    fun range(label: String, window: TimeWindow) = TimeLine(label, stringResource(R.string.time_range, context.formatTime(window.start), context.formatTime(window.end)), now in window)
    @Composable
    fun prayer(prayer: Prayer) = range(context.prayerLabel(prayer, date), schedule.window(prayer, times))
    @Composable
    fun moment(@StringRes label: Int, at: Instant) = TimeLine(stringResource(label), context.formatTime(at), false)
    when (part) {
        SunPart.PRAYERS -> Prayer.farz.forEach { prayer(it) }
        SunPart.MAKROOH -> {
            range(stringResource(R.string.makrooh_rising), rising)
            range(stringResource(R.string.makrooh_noon), noon)
            range(stringResource(R.string.makrooh_setting), setting)
        }
        SunPart.NAFL -> {
            prayer(Prayer.ISHRAQ)
            range(stringResource(R.string.sun_chasht_best), TimeWindow(times.chashtPreferredStart, times.dahwaKubra))
            prayer(Prayer.AWWABEEN)
            range(stringResource(R.string.sun_tahajjud_best), TimeWindow(times.lastThirdOfNight, times.nextFajr))
        }
        SunPart.LIGHT -> {
            moment(R.string.sun_nautical_dawn, light.nauticalDawn)
            moment(R.string.sun_civil_dawn, light.civilDawn)
            moment(R.string.sun_civil_dusk, light.civilDusk)
            moment(R.string.sun_nautical_dusk, light.nauticalDusk)
            moment(R.string.sun_midnight, times.middleOfNight)
            moment(R.string.last_third, times.lastThirdOfNight)
        }
        SunPart.WEEK -> Unit
    }
}

/** A time with its name; what runs just now stands on a soft ground. */
@Composable
private fun TimeLine(label: String, value: String, runs: Boolean) = Box(
    Modifier.fillMaxWidth().then(
        if (runs) Modifier.background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.18f), MaterialTheme.shapes.small) else Modifier,
    ).padding(horizontal = 8.dp, vertical = 3.dp),
) { InfoRow(label, value) }

@Composable
private fun Week(start: LocalDate, place: GeoPoint, onPick: (LocalDate) -> Unit) {
    val context = LocalContext.current
    val schedule = context.container.schedule
    SunLine(stringResource(R.string.day), stringResource(R.string.sunrise), stringResource(R.string.sunset), head = true)
    repeat(7) { offset ->
        val day = start.plusDays(offset.toLong())
        val times = remember(day, place) { schedule.times(day, place) }
        SunLine(context.formatDate(day), context.formatTime(times.sunrise), context.formatTime(times.maghrib), strong = offset == 0) { onPick(day) }
    }
}

@Composable
private fun SunLine(day: String, rise: String, set: String, head: Boolean = false, strong: Boolean = false, onClick: (() -> Unit)? = null) {
    val color = when {
        strong -> MaterialTheme.colorScheme.secondary
        head -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.onSurface
    }
    val style = if (head) MaterialTheme.typography.labelMedium else MaterialTheme.typography.titleSmall
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clip(MaterialTheme.shapes.small).clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 6.dp, vertical = if (head) 0.dp else 7.dp),
    ) {
        Text(day, Modifier.weight(1.5f), color = color, style = style)
        Text(rise, Modifier.weight(1f), color = color, style = style, textAlign = TextAlign.Center)
        Text(set, Modifier.weight(1f), color = color, style = style, textAlign = TextAlign.Center)
    }
}

/** Where the times come from, what is not settled about them, and the way to small corrections. */
@Composable
private fun TimesSource() {
    val open = LocalOpen.current
    var whole by rememberSaveable { mutableStateOf(false) }
    Foldable(stringResource(R.string.sun_part_source), whole, { whole = !whole }) {
        Text(stringResource(R.string.times_source), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.sun_unsettled), style = MaterialTheme.typography.bodySmall)
        TextButton({ open(Page.PLACE, null) }) { Text(stringResource(R.string.sun_correct)) }
    }
}
