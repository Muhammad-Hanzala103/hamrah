// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import java.util.concurrent.ConcurrentHashMap
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hamrah.prayer.R
import app.hamrah.prayer.ui.theme.LocalDark
import app.hamrah.prayer.ui.theme.LocalHighContrast
import app.hamrah.prayer.ui.theme.LocalReduceMotion
import kotlin.math.cos
import kotlin.math.sin

// The parts every screen is built from: background, glass cards, 3D art, line icons and buttons.

/** Line icons drawn for this app, one stroke weight. */
object Glyphs {
    val Home = glyph("M5 20.5V11C5 7 8.6 5.2 12 2.6C15.4 5.2 19 7 19 11V20.5Z M9.4 20.5V15.6C9.4 14 10.8 13.2 12 12.2C13.2 13.2 14.6 14 14.6 15.6V20.5")
    val Prayers = glyph("M20.6 10.4A8.9 8.9 0 1 1 15.6 3.9 M8.2 11.2L12 15L20.6 5.4")
    val Explore = glyph("M5.6 5.6H18.4V18.4H5.6Z M12 2.9L21.1 12L12 21.1L2.9 12Z")
    val Me = glyph("M12 12.2A4.3 4.3 0 1 0 12 3.6A4.3 4.3 0 1 0 12 12.2Z M4 20.6C4.6 17 7.8 15.2 12 15.2C16.2 15.2 19.4 17 20 20.6")
    val Back = glyph("M15 5L8 12L15 19", mirror = true)
    val Forward = glyph("M9 5L16 12L9 19", mirror = true)
    val Check = glyph("M5 12.6L10 17.6L19.4 7", width = 2.4f)
    val Bookmark = glyph("M7 3.6H17V20.4L12 16.4L7 20.4Z")
    val Search = glyph("M10.5 17A6.5 6.5 0 1 0 10.5 4A6.5 6.5 0 1 0 10.5 17Z M15.4 15.4L20.5 20.5")
    val Mic = glyph("M12 3.2A2.9 2.9 0 0 1 14.9 6.1V11.4A2.9 2.9 0 0 1 9.1 11.4V6.1A2.9 2.9 0 0 1 12 3.2Z M5.8 11.2A6.2 6.2 0 0 0 18.2 11.2 M12 17.4V20.8")
    val Listen = glyph("M4 9.6V14.4H7.4L12 18.6V5.4L7.4 9.6Z M15.2 9A4.2 4.2 0 0 1 15.2 15 M17.8 6.4A8 8 0 0 1 17.8 17.6")
    val Stop = glyph("M7 7H17V17H7Z")
    val Globe = glyph("M12 3.2A8.8 8.8 0 1 0 12 20.8A8.8 8.8 0 1 0 12 3.2Z M3.4 12H20.6 M12 3.2C15.2 6 15.2 18 12 20.8C8.8 18 8.8 6 12 3.2")
    val Video = glyph("M3.5 6.5H20.5V17.5H3.5Z M10.2 9.4L14.8 12L10.2 14.6Z")
    val Share = glyph("M12 15.5V3.6 M7.8 7.6L12 3.4L16.2 7.6 M6.5 11H5V20.5H19V11H17.5")
    val Play = glyph("M8 5.2L18.5 12L8 18.8Z")
    val Pause = glyph("M8.5 5.5V18.5 M15.5 5.5V18.5", width = 2.6f)
    val Send = glyph("M4 12L20 4.5L15.5 20L11.5 13.2Z M11.5 13.2L20 4.5", mirror = true)
    val Plus = glyph("M12 4.5V19.5 M4.5 12H19.5", width = 2.2f)
    val Close = glyph("M6.5 6.5L17.5 17.5 M17.5 6.5L6.5 17.5", width = 2f)
    val Star = glyph("M12 3.4L14.6 9L20.7 9.7L16.2 13.9L17.4 20L12 16.9L6.6 20L7.8 13.9L3.3 9.7L9.4 9Z")
    val Backspace = glyph("M9 5.5H20.5V18.5H9L3.5 12Z M12.2 9.6L17 14.4 M17 9.6L12.2 14.4")

    private fun glyph(path: String, width: Float = 1.7f, mirror: Boolean = false): ImageVector =
        ImageVector.Builder("glyph", 24.dp, 24.dp, 24f, 24f, autoMirror = mirror).addPath(
            pathData = PathParser().parsePathString(path).toNodes(),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()
}

internal val GoldBrush = Brush.linearGradient(listOf(Color(0xFFF8E3A0), Color(0xFFE2B84F), Color(0xFFC08F2B)))
internal val OnGold = Color(0xFF2A1D00)

/** Emerald light from above and a barely visible pattern of eight-pointed stars. */
@Composable
fun HamrahBackground(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val dark = LocalDark.current
    val colors = MaterialTheme.colorScheme
    if (LocalHighContrast.current) {
        Surface(modifier.fillMaxSize(), color = colors.background, contentColor = colors.onBackground, content = content)
        return
    }
    Surface(
        modifier.fillMaxSize().background(colors.background).drawWithCache {
            val wash = Brush.verticalGradient(
                listOf(if (dark) Color(0xFF0D3527) else Color(0xFFD3EADC), Color.Transparent), endY = size.height * 0.5f,
            )
            val glow = Brush.radialGradient(
                listOf(Color(0xFFE2B84F).copy(alpha = if (dark) 0.13f else 0.20f), Color.Transparent),
                center = Offset(size.width, 0f), radius = size.width * 0.9f,
            )
            val stars = starPattern(size, 92.dp.toPx())
            val fade = Brush.verticalGradient(
                listOf(colors.secondary.copy(alpha = if (dark) 0.085f else 0.11f), Color.Transparent),
                endY = size.height * 0.62f,
            )
            onDrawBehind {
                drawRect(wash)
                drawRect(glow)
                drawPath(stars, fade, style = Stroke(1.dp.toPx()))
            }
        },
        color = Color.Transparent,
        contentColor = colors.onBackground,
        content = content,
    )
}

private fun starPattern(size: Size, cell: Float) = Path().apply {
    val radius = cell * 0.40f
    var y = 0f
    while (y < size.height * 0.62f + cell) {
        var x = 0f
        while (x < size.width + cell) {
            for (turn in 0..1) {
                for (corner in 0..4) {
                    val angle = Math.PI / 4 * turn + Math.PI / 2 * corner
                    val px = x + radius * cos(angle).toFloat()
                    val py = y + radius * sin(angle).toFloat()
                    if (corner == 0) moveTo(px, py) else lineTo(px, py)
                }
            }
            x += cell
        }
        y += cell
    }
}

/** Sinks a little under the finger. */
fun Modifier.pressable(shape: Shape, enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val still = LocalReduceMotion.current
    val scale by animateFloatAsState(
        if (pressed && !still) 0.96f else 1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow), label = "press",
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }.clip(shape).clickable(source, LocalIndication.current, enabled = enabled, role = Role.Button, onClick = onClick)
}

@Composable
fun Modifier.glass(shape: Shape): Modifier {
    val dark = LocalDark.current
    if (LocalHighContrast.current) {
        return background(MaterialTheme.colorScheme.surface, shape).border(1.5.dp, MaterialTheme.colorScheme.outline, shape)
    }
    return background(if (dark) DarkFill else LightFill, shape).border(1.dp, if (dark) DarkEdge else LightEdge, shape)
}

private val DarkFill = Brush.linearGradient(listOf(Color(0x1FFFFFFF), Color(0x0DFFFFFF)))
private val LightFill = Brush.linearGradient(listOf(Color(0xF7FFFFFF), Color(0xC9FFFFFF)))
private val DarkEdge = Brush.linearGradient(listOf(Color(0x38FFFFFF), Color(0x0AFFFFFF), Color(0x2EE9C76F)))
private val LightEdge = Brush.linearGradient(listOf(Color(0xFFFFFFFF), Color(0x140B5D44), Color(0x40C08F2B)))

@Composable
fun HamrahCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: Dp = 18.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = MaterialTheme.shapes.medium
    Column(
        modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.pressable(shape, onClick = onClick) else Modifier)
            .glass(shape).padding(padding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/** For lists of long texts: the next cards are made ready while the finger rests, not when they come into view. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun rememberReadyListState(first: Int = 0): LazyListState =
    rememberLazyListState(remember { LazyLayoutCacheWindow(aheadFraction = 0.7f, behindFraction = 0.4f) }, first)

/** One of the rendered 3D pictures. Always next to a label, so it has no description of its own. */
@Composable
fun Art(@DrawableRes art: Int, size: Dp, modifier: Modifier = Modifier) {
    val day = LocalHijriDay.current
    val person = LocalPersonArt.current
    val shown = when {
        art == R.drawable.art_calendar && day in 1..CALENDAR_DAYS.size -> CALENDAR_DAYS[day - 1]
        art == R.drawable.art_me && person != null -> person.first
        art == R.drawable.art_partner && person != null -> person.second
        else -> art
    }
    val picture = Pictures.of(LocalContext.current, shown)
    if (picture != null) Image(picture, contentDescription = null, modifier = modifier.size(size), filterQuality = FilterQuality.Medium)
    else Image(painterResource(shown), contentDescription = null, modifier = modifier.size(size))
}

/** The rendered pictures, each opened once and kept beside the graphics chip. Opening them anew for every page made the pages stutter. */
internal object Pictures {
    private val known = ConcurrentHashMap<Int, ImageBitmap>()
    private val drawn = ConcurrentHashMap.newKeySet<Int>()
    private val options = BitmapFactory.Options().apply {
        inPreferredConfig = Bitmap.Config.HARDWARE
        inScaled = false
    }

    /** Null for one that is a drawing, not a picture. */
    fun of(context: Context, @DrawableRes art: Int): ImageBitmap? {
        known[art]?.let { return it }
        if (art in drawn) return null
        val bitmap = BitmapFactory.decodeResource(context.resources, art, options)
        if (bitmap == null) drawn += art else known[art] = bitmap.asImageBitmap()
        return known[art]
    }

    /** Away from the screen, before anybody asks for them. */
    fun prepare(context: Context) = Page.entries.map { it.art }.plus(R.drawable.art_mosque_large).distinct().forEach { of(context, it) }

    fun forget() = known.clear()
}

/** The figures that stand for the pages about the owner and about others. */
val LocalPersonArt = compositionLocalOf<Pair<Int, Int>?> { null }

/** The Hijri day of today, which the picture of the calendar shows. */
val LocalHijriDay = compositionLocalOf { 0 }

private val CALENDAR_DAYS = intArrayOf(
    R.drawable.art_calendar_1, R.drawable.art_calendar_2, R.drawable.art_calendar_3, R.drawable.art_calendar_4, R.drawable.art_calendar_5, R.drawable.art_calendar_6,
    R.drawable.art_calendar_7, R.drawable.art_calendar_8, R.drawable.art_calendar_9, R.drawable.art_calendar_10, R.drawable.art_calendar_11, R.drawable.art_calendar_12,
    R.drawable.art_calendar_13, R.drawable.art_calendar_14, R.drawable.art_calendar_15, R.drawable.art_calendar_16, R.drawable.art_calendar_17, R.drawable.art_calendar_18,
    R.drawable.art_calendar_19, R.drawable.art_calendar_20, R.drawable.art_calendar_21, R.drawable.art_calendar_22, R.drawable.art_calendar_23, R.drawable.art_calendar_24,
    R.drawable.art_calendar_25, R.drawable.art_calendar_26, R.drawable.art_calendar_27, R.drawable.art_calendar_28, R.drawable.art_calendar_29, R.drawable.art_calendar_30,
)

/** Room the bottom bar takes; lists scroll through under it. */
val LocalBottomSpace = compositionLocalOf { 0.dp }

/** Room for the bar that shows what is being read aloud; apart from the other, so that the pages of the Quran keep their size. */
val LocalBarSpace = compositionLocalOf { 0.dp }

@Composable
fun pagePadding(side: Dp = 16.dp, top: Dp = side) =
    PaddingValues(start = side, top = top, end = side, bottom = side + LocalBottomSpace.current + LocalBarSpace.current)

/** The main card of a page. The page already has a title, so the card starts with its picture. */
@Composable
fun PageCard(@DrawableRes art: Int, content: @Composable () -> Unit) = HamrahCard(padding = 22.dp) {
    Art(art, 132.dp, Modifier.align(Alignment.CenterHorizontally))
    content()
}

/** A number in an eight-pointed star. */
@Composable
fun StarNumber(text: String) = Box(contentAlignment = Alignment.Center) {
    Icon(Glyphs.Explore, null, Modifier.size(46.dp), tint = MaterialTheme.colorScheme.secondary)
    Text(text, style = MaterialTheme.typography.labelMedium)
}

@Composable
fun InfoCard(@StringRes title: Int, @DrawableRes art: Int? = null, content: @Composable () -> Unit) {
    HamrahCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (art != null) Art(art, 44.dp)
            Text(
                stringResource(title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        content()
    }
}

@Composable
fun InfoRow(@StringRes label: Int, value: String) = InfoRow(stringResource(label), value)

@Composable
fun InfoRow(label: String, value: String) {
    Layout(
        {
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.End)
        },
        Modifier.fillMaxWidth().padding(vertical = 3.dp),
    ) { (name, text), limits ->
        val room = (limits.maxWidth - 16.dp.roundToPx()).coerceAtLeast(0)
        val wide = valueWidth(room, name.maxIntrinsicWidth(Constraints.Infinity), text.maxIntrinsicWidth(Constraints.Infinity))
        val right = text.measure(Constraints(maxWidth = wide))
        val left = name.measure(Constraints(maxWidth = room - wide))
        // Both begin on the same line of writing, whatever their letters.
        val line = maxOf(left[FirstBaseline], right[FirstBaseline])
        val down = listOf(left, right).map { if (it[FirstBaseline] == AlignmentLine.Unspecified) 0 else line - it[FirstBaseline] }
        layout(limits.maxWidth, maxOf(left.height + down[0], right.height + down[1])) {
            left.placeRelative(0, down[0])
            right.placeRelative(limits.maxWidth - right.width, down[1])
        }
    }
}

/**
 * How much of [room] the value of a row gets when its name would need [name] and itself [value] on one line.
 * A short one keeps its line; a long one takes what the name leaves, but never pushes it below half of the row.
 */
internal fun valueWidth(room: Int, name: Int, value: Int): Int = minOf(value, maxOf(room / 2, room - name)).coerceIn(0, room)

/** Choices or buttons on one single line; what does not fit lies to the side, and the one at [chosen] comes into view by itself. */
@Composable
fun OneLine(chosen: Int = 0, modifier: Modifier = Modifier, count: Int, item: @Composable (Int) -> Unit) {
    val list = rememberLazyListState(chosen)
    LaunchedEffect(chosen) {
        val whole = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == chosen }
            ?.let { it.offset >= 0 && it.offset + it.size <= list.layoutInfo.viewportEndOffset } == true
        if (!whole) list.animateScrollToItem(chosen)
    }
    LazyRow(modifier.fillMaxWidth(), list, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        items(count) { item(it) }
    }
}

/** The one main action of a screen. */
@Composable
fun GoldButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier.alpha(if (enabled) 1f else 0.4f).pressable(CircleShape, enabled, onClick).background(GoldBrush)
            .heightIn(min = 48.dp).padding(horizontal = 24.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = OnGold, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }
}

@Composable
fun RoundIconButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier.alpha(if (enabled) 1f else 0.3f).pressable(CircleShape, enabled, onClick).glass(CircleShape).size(46.dp),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, Modifier.size(22.dp)) }
}

/** A gold disc with a tick, or an empty ring. */
@Composable
fun StatusDisc(done: Boolean, size: Dp, ring: Color = MaterialTheme.colorScheme.outlineVariant) {
    val shown by animateFloatAsState(
        if (done) 1f else 0f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow), label = "disc",
    )
    Box(Modifier.size(size).border(1.8.dp, ring, CircleShape), contentAlignment = Alignment.Center) {
        if (shown > 0f) {
            Box(
                Modifier.graphicsLayer {
                    scaleX = shown
                    scaleY = shown
                }.fillMaxSize().clip(CircleShape).background(GoldBrush),
                contentAlignment = Alignment.Center,
            ) { Icon(Glyphs.Check, null, Modifier.size(size * 0.62f), tint = OnGold) }
        }
    }
}

@Composable
fun ProgressRing(progress: Float, size: Dp, stroke: Dp = 7.dp, content: @Composable () -> Unit) {
    val shown by animateFloatAsState(progress.coerceIn(0f, 1f), spring(stiffness = Spring.StiffnessLow), label = "ring")
    val track = LocalContentColor.current.copy(alpha = 0.13f)
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(stroke / 2)) {
            drawArc(track, 0f, 360f, false, style = Stroke(stroke.toPx()))
            if (shown > 0f) drawArc(GoldBrush, -90f, 360f * shown, false, style = Stroke(stroke.toPx(), cap = StrokeCap.Round))
        }
        content()
    }
}

/** A picture with its name, for grids. */
@Composable
fun ArtTile(@DrawableRes art: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = MaterialTheme.shapes.medium
    Column(
        modifier.pressable(shape, onClick = onClick).glass(shape).padding(horizontal = 6.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Art(art, 78.dp)
        Text(
            label, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = MaterialTheme.typography.titleSmall.fontSize),
        )
    }
}

@Composable
fun <T> Segments(options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit) = Segments(Modifier, options, selected, label, onSelect)

@Composable
fun <T> Segments(modifier: Modifier, options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit) {
    Row(modifier.fillMaxWidth().glass(CircleShape).padding(4.dp)) {
        options.forEach { option ->
            val chosen = option == selected
            Box(
                Modifier.weight(1f).clip(CircleShape)
                    .background(if (chosen) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    .selectable(chosen, role = Role.Tab) { onSelect(option) }.heightIn(min = 44.dp).padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(option), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
                    maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 15.sp),
                    color = if (chosen) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** A setting that is on or off, with a line of explanation. */
@Composable
fun SwitchRow(
    @StringRes label: Int,
    checked: Boolean,
    @StringRes note: Int? = null,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) = Row(
    Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange).padding(vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Column(Modifier.weight(1f)) {
        Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
        if (note != null) {
            Text(
                stringResource(note), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    Switch(checked, null, enabled = enabled)
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier.padding(start = 4.dp, top = 10.dp), style = MaterialTheme.typography.titleMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)
