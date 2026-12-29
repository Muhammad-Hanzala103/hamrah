// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import kotlin.math.abs
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.size
import app.hamrah.prayer.data.opening
import app.hamrah.prayer.data.wrapping
import app.hamrah.prayer.data.GiftEffect
import app.hamrah.prayer.data.GiftWrap
import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import app.hamrah.prayer.R
import app.hamrah.prayer.data.CountUnit
import app.hamrah.prayer.data.Countdown
import app.hamrah.prayer.data.Gift
import app.hamrah.prayer.ui.theme.LocalReduceMotion
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.launch

@Composable
internal fun countdownText(countdown: Countdown): String = listOfNotNull(
    countdown.years.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.count_years, it, it) },
    countdown.months.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.count_months, it, it) },
    (countdown.days.takeIf { it > 0 || countdown.years + countdown.months == 0 })?.let { pluralStringResource(R.plurals.count_days, it, it) },
).joinToString(" · ")

/** The time until a day in the unit chosen above, and the next round number on the way. */
@Composable
internal fun CountdownLines(today: LocalDate, end: LocalDate, unit: CountUnit) {
    Text(countdownText(Countdown.of(today, end, unit)), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.secondary)
    Countdown.nextMark(today, end)?.let { (days, date) ->
        Text(
            stringResource(R.string.gift_mark, pluralStringResource(R.plurals.count_days, days, days), LocalContext.current.formatDate(date)),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Remembers on this phone which gifts have been unwrapped. */
internal fun Context.unwrapped() = getSharedPreferences("gifts", Context.MODE_PRIVATE)

/** A wrapped box that opens on a tap. Afterwards the contents stay open, and the opening can be seen again. */
@Composable
internal fun WrappedGift(gift: Gift, preview: Boolean = false, contents: @Composable () -> Unit) {
    val context = LocalContext.current
    val still = LocalReduceMotion.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var open by remember(gift.id) { mutableStateOf(!preview && context.unwrapped().getBoolean(gift.id, false)) }
    val progress = remember(gift.id) { Animatable(0f) }
    fun unwrap() {
        scope.launch {
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            progress.snapTo(0f)
            if (!still) {
                progress.animateTo(0.3f, tween(700, easing = LinearEasing))
                progress.animateTo(1f, tween(1500, easing = FastOutSlowInEasing))
            }
            if (!preview) context.unwrapped().edit { putBoolean(gift.id, true) }
            open = true
        }
    }
    if (open) {
        contents()
        if (!still) TextButton(onClick = { open = false; unwrap() }) { Text(stringResource(R.string.gift_again)) }
        return
    }
    Canvas(Modifier.fillMaxWidth().height(230.dp)) { giftBox(progress.value, gift.wrapping, gift.opening) }
    Text(stringResource(R.string.gift_ready), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
    GoldButton(stringResource(R.string.gift_open), ::unwrap, Modifier.fillMaxWidth(), enabled = !progress.isRunning)
}

private val GOLD = Color(0xFFE2B84F)
private val DEEP_GOLD = Color(0xFFB98A2A)

/** The paper, above and below, and its ribbon. */
private class GiftPaper(val light: Color, val deep: Color, val ribbon: Color = GOLD, val deepRibbon: Color = DEEP_GOLD)

private fun paperOf(wrap: GiftWrap) = when (wrap) {
    GiftWrap.GREEN -> GiftPaper(Color(0xFF0E6B50), Color(0xFF084432))
    GiftWrap.BLUE -> GiftPaper(Color(0xFF2B5C96), Color(0xFF173A66))
    GiftWrap.ROSE -> GiftPaper(Color(0xFFC25B74), Color(0xFF8C3550))
    GiftWrap.PLUM -> GiftPaper(Color(0xFF6E4490), Color(0xFF452560))
    GiftWrap.NIGHT -> GiftPaper(Color(0xFF2B3340), Color(0xFF12161D))
    GiftWrap.SAND -> GiftPaper(Color(0xFFEAD9B5), Color(0xFFCDB280), Color(0xFF0E6B50), Color(0xFF084432))
}

private val CONFETTI = listOf(GOLD, Color(0xFF3FA37C), Color(0xFFE07A8E), Color(0xFF5B93D6), Color(0xFFA27BC4))

/** The closed box alone, for lists and for choosing the paper. */
@Composable
internal fun GiftBoxArt(wrap: GiftWrap, size: Dp, modifier: Modifier = Modifier) = Canvas(modifier.size(size)) { giftBox(0f, wrap, GiftEffect.STARS) }

/** From 0 to 0.3 the box trembles; then the lid flies up and light and small stars come out. */
private fun DrawScope.giftBox(progress: Float, wrap: GiftWrap, effect: GiftEffect) {
    val paper = paperOf(wrap)
    val tremble = if (progress in 0.001f..0.3f) sin(progress * 90) * 4f * (progress / 0.3f) else 0f
    val lift = ((progress - 0.3f) / 0.7f).coerceIn(0f, 1f)
    val width = size.height * 0.62f
    val left = center.x - width / 2
    val top = size.height * 0.46f
    val height = size.height * 0.46f
    val round = CornerRadius(10.dp.toPx())
    if (lift > 0f) {
        drawCircle(
            Brush.radialGradient(listOf(GOLD.copy(alpha = 0.55f * (1 - lift * 0.4f)), Color.Transparent), Offset(center.x, top), width * (0.4f + lift)),
            width * (0.4f + lift), Offset(center.x, top),
        )
        if (effect == GiftEffect.LIGHT) repeat(12) { number ->
            val angle = -PI * (number + 0.5) / 12
            val turn = Offset(cos(angle).toFloat(), sin(angle).toFloat())
            val from = Offset(center.x, top) + turn * (width * 0.2f * lift)
            drawLine(
                Brush.linearGradient(listOf(GOLD.copy(alpha = 0.9f * (1 - lift * 0.5f)), Color.Transparent), from, from + turn * (width * 1.1f * lift + 1f)),
                from, from + turn * (width * 1.1f * lift), 5.dp.toPx(), StrokeCap.Round,
            )
        }
        if (effect == GiftEffect.CONFETTI) repeat(42) { number ->
            // Thrown up, then falling, each piece turning at its own pace.
            val angle = -PI * (0.12 + 0.76 * ((number * 13) % 42) / 41)
            val force = size.height * (0.7f + 0.5f * ((number * 5) % 7) / 6f)
            val at = Offset(center.x + (cos(angle) * force * lift).toFloat(), top + (sin(angle) * force * lift).toFloat() + size.height * 0.95f * lift * lift)
            rotate(number * 40f + 540f * lift * (if (number % 2 == 0) 1 else -1), at) {
                val piece = Size(6.dp.toPx(), 10.dp.toPx() * (0.4f + 0.6f * abs(cos(lift * 9 + number))))
                drawRect(CONFETTI[number % CONFETTI.size], Offset(at.x - piece.width / 2, at.y - piece.height / 2), piece, alpha = 1 - lift * lift * 0.8f)
            }
        }
        if (effect == GiftEffect.STARS) repeat(18) { number ->
            val angle = -PI * (number + 0.5) / 18
            val far = width * 0.95f * lift * (0.7f + 0.3f * ((number * 7) % 5) / 5f)
            val at = Offset(center.x + (cos(angle) * far).toFloat(), top + (sin(angle) * far).toFloat() + 40 * lift * lift)
            drawCircle(if (number % 3 == 0) Color.White else GOLD, (3 + number % 3).dp.toPx() * (1 - lift * 0.6f), at, alpha = 1 - lift * 0.75f)
        }
    }
    rotate(tremble, Offset(center.x, top + height)) {
        drawRoundRect(Brush.verticalGradient(listOf(paper.light, paper.deep), top, top + height), Offset(left, top), Size(width, height), round)
        drawRect(Brush.verticalGradient(listOf(paper.ribbon, paper.deepRibbon), top, top + height), Offset(center.x - width * 0.07f, top), Size(width * 0.14f, height))
        translate(width * 0.35f * lift, -size.height * 0.42f * lift) {
            rotate(38f * lift, Offset(center.x, top)) {
                val lid = size.height * 0.13f
                drawRoundRect(paper.light, Offset(left - width * 0.05f, top - lid), Size(width * 1.1f, lid * 1.1f), round, alpha = 1 - lift * lift * lift)
                drawRect(paper.ribbon, Offset(center.x - width * 0.07f, top - lid), Size(width * 0.14f, lid * 1.1f), alpha = 1 - lift * lift * lift)
                bow(Offset(center.x, top - lid), width * 0.24f, 1 - lift * lift * lift, paper)
            }
        }
    }
}

private fun DrawScope.bow(at: Offset, reach: Float, alpha: Float, paper: GiftPaper) {
    for (side in listOf(-1f, 1f)) {
        val loop = Path().apply {
            moveTo(at.x, at.y)
            cubicTo(at.x + side * reach * 0.3f, at.y - reach * 1.1f, at.x + side * reach * 1.4f, at.y - reach * 0.9f, at.x, at.y)
        }
        drawPath(loop, paper.ribbon, alpha)
        drawPath(loop, paper.deepRibbon, alpha, Stroke(1.5.dp.toPx()))
    }
    drawCircle(paper.deepRibbon, reach * 0.17f, at, alpha)
}