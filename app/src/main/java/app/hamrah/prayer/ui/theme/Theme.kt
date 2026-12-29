// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui.theme

import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.PlatformTextStyle
import app.hamrah.prayer.R
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.Font
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hamrah.prayer.data.Comfort

internal val LightColors = lightColorScheme(
    primary = Color(0xFF0B5D44),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCDE9DC),
    onPrimaryContainer = Color(0xFF00291C),
    secondary = Color(0xFF7A5C12),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD9EDE2),
    onSecondaryContainer = Color(0xFF00291C),
    background = Color(0xFFF6F7F1),
    onBackground = Color(0xFF13201A),
    surface = Color(0xFFF6F7F1),
    onSurface = Color(0xFF13201A),
    surfaceVariant = Color(0xFFDDE6E0),
    onSurfaceVariant = Color(0xFF4A5750),
    tertiary = Color(0xFF2B6B62),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFBFE8DF),
    onTertiaryContainer = Color(0xFF00201C),
    surfaceTint = Color(0xFF0B5D44),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFBFCF8),
    surfaceContainer = Color(0xFFF1F5EF),
    surfaceContainerHigh = Color(0xFFFAFBF7),
    surfaceContainerHighest = Color(0xFFE6F0EA),
    outline = Color(0xFF6F7A74),
    outlineVariant = Color(0xFFC6D0C9),
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFF86D5B4),
    onPrimary = Color(0xFF003828),
    primaryContainer = Color(0xFF0B4A37),
    onPrimaryContainer = Color(0xFFCDE9DC),
    secondary = Color(0xFFE9C76F),
    onSecondary = Color(0xFF3F2E00),
    secondaryContainer = Color(0xFF184A39),
    onSecondaryContainer = Color(0xFFD8F0E4),
    background = Color(0xFF060F0C),
    onBackground = Color(0xFFE6EEE8),
    surface = Color(0xFF060F0C),
    onSurface = Color(0xFFE6EEE8),
    surfaceVariant = Color(0xFF22302A),
    onSurfaceVariant = Color(0xFFA9B8B0),
    tertiary = Color(0xFF9AD3C8),
    onTertiary = Color(0xFF003731),
    tertiaryContainer = Color(0xFF1F4F48),
    onTertiaryContainer = Color(0xFFBFE8DF),
    surfaceTint = Color(0xFF86D5B4),
    surfaceContainerLowest = Color(0xFF040A08),
    surfaceContainerLow = Color(0xFF0C1713),
    surfaceContainer = Color(0xFF101D18),
    surfaceContainerHigh = Color(0xFF14231D),
    surfaceContainerHighest = Color(0xFF1A2B24),
    outline = Color(0xFF7F8C85),
    outlineVariant = Color(0xFF4A5E54),
)

/** Whether the app itself is dark, which can differ from the phone's own setting. */
internal val LocalDark = staticCompositionLocalOf { true }

internal val LocalHighContrast = staticCompositionLocalOf { false }

/** True when pictures should appear without moving: chosen here or in the settings of the phone. */
val LocalReduceMotion = staticCompositionLocalOf { false }

@Composable
private fun areAnimationsOff(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/** Text and outlines at full strength, on a plain background. */
internal fun ColorScheme.stronger(dark: Boolean): ColorScheme {
    val ink = if (dark) Color.White else Color.Black
    val paper = if (dark) Color.Black else Color.White
    return copy(
        background = paper, surface = paper, onBackground = ink, onSurface = ink, onSurfaceVariant = ink,
        primary = if (dark) Color(0xFFB4F0D6) else Color(0xFF003D2B), secondary = if (dark) Color(0xFFFFE08A) else Color(0xFF4E3900),
        error = if (dark) Color(0xFFFFC9C2) else Color(0xFF8C0009), outline = ink, outlineVariant = if (dark) Color(0xFFBFCBC4) else Color(0xFF3A443F),
        surfaceContainer = if (dark) Color(0xFF0A0F0D) else Color.White,
    )
}

/** The hanging script in which Urdu books are printed, also for Arabic. It has one weight; a bolder one would only be smeared. */
internal val UrduFont = FontFamily(Font(R.font.urdu))

@OptIn(ExperimentalTextApi::class)
private fun weights(font: Int, vararg weights: FontWeight, more: Array<FontVariation.Setting> = emptyArray()) = FontFamily(
    weights.map { Font(font, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight), *more)) },
)

private val HeadingFont = weights(R.font.heading, FontWeight.SemiBold, more = arrayOf(FontVariation.Setting("opsz", 48f), FontVariation.Setting("SOFT", 0f), FontVariation.Setting("WONK", 0f)))
private val LatinFont = weights(R.font.latin, FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)

private fun display(size: Int, line: Int) = TextStyle(
    fontFamily = HeadingFont, fontWeight = FontWeight.SemiBold, fontSize = size.sp, lineHeight = line.sp,
)

private fun text(size: Float, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = LatinFont, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)

private val HamrahTypography = Typography(
    displayLarge = display(56, 62),
    displayMedium = display(44, 50),
    displaySmall = display(36, 42),
    headlineLarge = display(32, 38),
    headlineMedium = display(29, 36),
    headlineSmall = display(25, 32),
    titleLarge = text(22f, 29, FontWeight.SemiBold),
    titleMedium = text(18f, 25, FontWeight.SemiBold),
    titleSmall = text(16f, 22, FontWeight.SemiBold),
    bodyLarge = text(17.5f, 26),
    bodyMedium = text(16.5f, 24),
    bodySmall = text(15f, 22),
    labelLarge = text(16.5f, 22, FontWeight.SemiBold),
    labelMedium = text(14f, 19, FontWeight.SemiBold),
    labelSmall = text(13f, 18, FontWeight.Medium),
)

/** Lines of the hanging script keep their full height, also the first and the last: its words climb and drop. */
internal val HangingLines = LineHeightStyle(LineHeightStyle.Alignment.Proportional, LineHeightStyle.Trim.None)

/**
 * For an app in Urdu or Arabic. The bodies of these letters are little more than half as high as Latin ones of the
 * same size, so everything is larger, the smallest most of all. The font has one weight: names, buttons and headings
 * are thickened by the phone, running text is not.
 */
private fun hanging(size: Float, line: Int, bold: Boolean = false) = TextStyle(
    fontFamily = UrduFont, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, fontSize = size.sp, lineHeight = line.sp,
    lineHeightStyle = HangingLines, platformStyle = PlatformTextStyle(includeFontPadding = false),
)

private val HangingTypography = Typography(
    displayLarge = hanging(62f, 100, bold = true),
    displayMedium = hanging(52f, 74, bold = true),
    displaySmall = hanging(44f, 72, bold = true),
    headlineLarge = hanging(39f, 64, bold = true),
    headlineMedium = hanging(34f, 56, bold = true),
    headlineSmall = hanging(29f, 44, bold = true),
    titleLarge = hanging(26f, 43, bold = true),
    titleMedium = hanging(22f, 35, bold = true),
    titleSmall = hanging(19.5f, 33, bold = true),
    bodyLarge = hanging(20.5f, 38),
    bodyMedium = hanging(20f, 37),
    bodySmall = hanging(18f, 32),
    labelLarge = hanging(19f, 39, bold = true),
    labelMedium = hanging(18f, 30, bold = true),
    labelSmall = hanging(16f, 27, bold = true),
)

private val HamrahShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun HamrahTheme(darkTheme: Boolean = isSystemInDarkTheme(), comfort: Comfort = Comfort(), content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val colors = if (darkTheme) DarkColors else LightColors
    CompositionLocalProvider(
        LocalDark provides darkTheme,
        LocalHighContrast provides comfort.highContrast,
        LocalReduceMotion provides (comfort.reduceMotion || areAnimationsOff()),
        LocalDensity provides Density(density.density, density.fontScale * comfort.textPercent / 100f),
    ) {
        MaterialTheme(
            colorScheme = if (comfort.highContrast) colors.stronger(darkTheme) else colors,
            typography = if (LocalConfiguration.current.locales[0].let { it.language == "ar" || (it.language == "ur" && it.script != "Latn") }) HangingTypography else HamrahTypography,
            shapes = HamrahShapes,
            content = content,
        )
    }
}
