package app.kjvbible.ui.theme

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.kjvbible.data.ReaderSettings
import app.kjvbible.data.ThemeMode

@Immutable
data class Palette(
    val key: String,
    val label: String,
    val primary: Color,
    val secondary: Color,
    val tertiary: Color,
    val lightBg: Color,
    val lightFg: Color,
    val darkPrimary: Color,
    val darkBg: Color,
    val darkFg: Color,
)

val Palettes = listOf(
    Palette("parchment", "Parchment", Color(0xFF8A5A1F), Color(0xFF6F5B40), Color(0xFF4F6538),
        Color(0xFFFBF5EC), Color(0xFF2B2118), Color(0xFFE3B66F), Color(0xFF17130F), Color(0xFFEDE1CF)),
    Palette("sepia", "Sepia", Color(0xFF7B4B2A), Color(0xFF725A48), Color(0xFF5C6131),
        Color(0xFFF4E9D8), Color(0xFF3B2A1E), Color(0xFFE0A981), Color(0xFF1E1813), Color(0xFFE6D6C1)),
    Palette("paper", "Paper", Color(0xFF3F51B5), Color(0xFF5B5D72), Color(0xFF77536D),
        Color(0xFFFFFFFF), Color(0xFF1B1B1F), Color(0xFFB9C3FF), Color(0xFF121316), Color(0xFFE4E1E6)),
    Palette("ocean", "Ocean", Color(0xFF006A80), Color(0xFF4B6269), Color(0xFF575C7E),
        Color(0xFFF4FBFD), Color(0xFF151D20), Color(0xFF7DD3EE), Color(0xFF0E1517), Color(0xFFDDE4E6)),
    Palette("forest", "Forest", Color(0xFF2E6B3A), Color(0xFF526350), Color(0xFF39656B),
        Color(0xFFF6FBF2), Color(0xFF181D17), Color(0xFF95D69A), Color(0xFF101510), Color(0xFFDFE4DA)),
    Palette("royal", "Royal", Color(0xFF6343A8), Color(0xFF625B71), Color(0xFF7E5260),
        Color(0xFFFDF8FF), Color(0xFF1D1B20), Color(0xFFD0BCFF), Color(0xFF141218), Color(0xFFE6E0E9)),
    Palette("rose", "Rose", Color(0xFF9C4057), Color(0xFF75565C), Color(0xFF7C5635),
        Color(0xFFFFF8F7), Color(0xFF22191B), Color(0xFFFFB1C2), Color(0xFF191113), Color(0xFFF0DEE1)),
    Palette("gold", "Gold", Color(0xFF8B6B00), Color(0xFF695E40), Color(0xFF46664A),
        Color(0xFFFFF9EE), Color(0xFF1F1B13), Color(0xFFF0C14B), Color(0xFF16130B), Color(0xFFEAE1D4)),
    Palette("slate", "Slate", Color(0xFF455A64), Color(0xFF5A5F66), Color(0xFF6B5778),
        Color(0xFFF7F9FA), Color(0xFF191C1E), Color(0xFFB0C8D4), Color(0xFF111416), Color(0xFFE0E3E5)),
    Palette("midnight", "Midnight", Color(0xFF2E5AAC), Color(0xFF575E71), Color(0xFF715573),
        Color(0xFFF9F9FF), Color(0xFF191C20), Color(0xFFADC6FF), Color(0xFF0B1020), Color(0xFFDCE2F7)),
    Palette("dynamic", "Wallpaper", Color(0xFF6750A4), Color(0xFF625B71), Color(0xFF7D5260),
        Color(0xFFFEF7FF), Color(0xFF1D1B20), Color(0xFFD0BCFF), Color(0xFF141218), Color(0xFFE6E0E9)),
)

fun paletteFor(key: String) = Palettes.firstOrNull { it.key == key } ?: Palettes.first()

private fun Color.on(): Color = if ((red * 0.299f + green * 0.587f + blue * 0.114f) > 0.6f) Color(0xFF111111) else Color.White

fun buildScheme(p: Palette, dark: Boolean, pureBlack: Boolean): ColorScheme {
    return if (!dark) {
        val bg = p.lightBg
        val fg = p.lightFg
        lightColorScheme(
            primary = p.primary,
            onPrimary = p.primary.on(),
            primaryContainer = lerp(bg, p.primary, 0.18f),
            onPrimaryContainer = lerp(p.primary, Color.Black, 0.45f),
            secondary = p.secondary,
            onSecondary = p.secondary.on(),
            secondaryContainer = lerp(bg, p.secondary, 0.16f),
            onSecondaryContainer = lerp(p.secondary, Color.Black, 0.5f),
            tertiary = p.tertiary,
            onTertiary = p.tertiary.on(),
            tertiaryContainer = lerp(bg, p.tertiary, 0.18f),
            onTertiaryContainer = lerp(p.tertiary, Color.Black, 0.5f),
            background = bg,
            onBackground = fg,
            surface = bg,
            onSurface = fg,
            surfaceVariant = lerp(bg, p.primary, 0.10f),
            onSurfaceVariant = lerp(fg, bg, 0.3f),
            surfaceTint = p.primary,
            outline = lerp(fg, bg, 0.55f),
            outlineVariant = lerp(fg, bg, 0.82f),
            surfaceBright = bg,
            surfaceDim = lerp(bg, fg, 0.10f),
            surfaceContainerLowest = lerp(bg, Color.White, 0.6f),
            surfaceContainerLow = lerp(bg, p.primary, 0.035f),
            surfaceContainer = lerp(bg, p.primary, 0.06f),
            surfaceContainerHigh = lerp(bg, p.primary, 0.085f),
            surfaceContainerHighest = lerp(bg, p.primary, 0.11f),
            inverseSurface = lerp(fg, p.primary, 0.1f),
            inverseOnSurface = bg,
            inversePrimary = p.darkPrimary,
        )
    } else {
        val bg = if (pureBlack) Color.Black else p.darkBg
        val fg = p.darkFg
        val pr = p.darkPrimary
        darkColorScheme(
            primary = pr,
            onPrimary = lerp(pr, Color.Black, 0.7f),
            primaryContainer = lerp(bg, pr, 0.28f),
            onPrimaryContainer = lerp(pr, Color.White, 0.6f),
            secondary = lerp(p.secondary, Color.White, 0.55f),
            onSecondary = lerp(p.secondary, Color.Black, 0.6f),
            secondaryContainer = lerp(bg, p.secondary, 0.45f),
            onSecondaryContainer = lerp(p.secondary, Color.White, 0.8f),
            tertiary = lerp(p.tertiary, Color.White, 0.5f),
            onTertiary = lerp(p.tertiary, Color.Black, 0.6f),
            tertiaryContainer = lerp(bg, p.tertiary, 0.45f),
            onTertiaryContainer = lerp(p.tertiary, Color.White, 0.8f),
            background = bg,
            onBackground = fg,
            surface = bg,
            onSurface = fg,
            surfaceVariant = lerp(bg, pr, 0.14f),
            onSurfaceVariant = lerp(fg, bg, 0.25f),
            surfaceTint = pr,
            outline = lerp(fg, bg, 0.5f),
            outlineVariant = lerp(fg, bg, 0.78f),
            surfaceBright = lerp(bg, fg, 0.12f),
            surfaceDim = bg,
            surfaceContainerLowest = if (pureBlack) Color.Black else lerp(bg, Color.Black, 0.4f),
            surfaceContainerLow = lerp(bg, pr, 0.04f),
            surfaceContainer = lerp(bg, pr, 0.07f),
            surfaceContainerHigh = lerp(bg, pr, 0.10f),
            surfaceContainerHighest = lerp(bg, pr, 0.13f),
            inverseSurface = fg,
            inverseOnSurface = bg,
            inversePrimary = p.primary,
        )
    }
}

@Composable
fun isDark(settings: ReaderSettings): Boolean = when (settings.themeMode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun KjvTheme(settings: ReaderSettings, content: @Composable () -> Unit) {
    val dark = isDark(settings)
    val context = LocalContext.current
    val target = if (settings.palette == "dynamic" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val s = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        if (dark && settings.pureBlack) s.copy(background = Color.Black, surface = Color.Black) else s
    } else {
        buildScheme(paletteFor(settings.palette), dark, settings.pureBlack)
    }
    MaterialTheme(
        colorScheme = target.animated(),
        typography = AppTypography,
        content = content,
    )
}

/** Smoothly cross-fades every color when the theme changes. */
@Composable
private fun ColorScheme.animated(): ColorScheme {
    @Composable
    fun Color.a(): Color {
        val c by animateColorAsState(this, tween(450), label = "scheme")
        return c
    }
    return copy(
        primary = primary.a(), onPrimary = onPrimary.a(),
        primaryContainer = primaryContainer.a(), onPrimaryContainer = onPrimaryContainer.a(),
        secondary = secondary.a(), onSecondary = onSecondary.a(),
        secondaryContainer = secondaryContainer.a(), onSecondaryContainer = onSecondaryContainer.a(),
        tertiary = tertiary.a(), onTertiary = onTertiary.a(),
        tertiaryContainer = tertiaryContainer.a(), onTertiaryContainer = onTertiaryContainer.a(),
        background = background.a(), onBackground = onBackground.a(),
        surface = surface.a(), onSurface = onSurface.a(),
        surfaceVariant = surfaceVariant.a(), onSurfaceVariant = onSurfaceVariant.a(),
        outline = outline.a(), outlineVariant = outlineVariant.a(),
        surfaceContainerLowest = surfaceContainerLowest.a(),
        surfaceContainerLow = surfaceContainerLow.a(),
        surfaceContainer = surfaceContainer.a(),
        surfaceContainerHigh = surfaceContainerHigh.a(),
        surfaceContainerHighest = surfaceContainerHighest.a(),
    )
}

private val base = Typography()
val AppTypography = Typography(
    displaySmall = base.displaySmall.copy(fontFamily = Fonts.lora, fontWeight = FontWeight.SemiBold),
    headlineLarge = base.headlineLarge.copy(fontFamily = Fonts.lora, fontWeight = FontWeight.SemiBold),
    headlineMedium = base.headlineMedium.copy(fontFamily = Fonts.lora, fontWeight = FontWeight.SemiBold),
    headlineSmall = base.headlineSmall.copy(fontFamily = Fonts.lora, fontWeight = FontWeight.SemiBold),
    titleLarge = base.titleLarge.copy(fontFamily = Fonts.lora, fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.copy(fontFamily = Fonts.inter, fontWeight = FontWeight.SemiBold),
    titleSmall = base.titleSmall.copy(fontFamily = Fonts.inter, fontWeight = FontWeight.Medium),
    bodyLarge = base.bodyLarge.copy(fontFamily = Fonts.inter),
    bodyMedium = base.bodyMedium.copy(fontFamily = Fonts.inter),
    bodySmall = base.bodySmall.copy(fontFamily = Fonts.inter),
    labelLarge = base.labelLarge.copy(fontFamily = Fonts.inter, fontWeight = FontWeight.Medium),
    labelMedium = base.labelMedium.copy(fontFamily = Fonts.inter, fontWeight = FontWeight.Medium),
    labelSmall = base.labelSmall.copy(fontFamily = Fonts.inter, fontWeight = FontWeight.Medium),
)

/** Highlight colors: yellow, green, blue, pink, orange, purple. */
val HighlightColors = listOf(
    Color(0xFFFFE066), Color(0xFF9BE59B), Color(0xFF8EC9FF),
    Color(0xFFFFA8C5), Color(0xFFFFC078), Color(0xFFC9B3FF),
)

fun highlightColor(index: Int, dark: Boolean): Color {
    val c = HighlightColors.getOrElse(index) { HighlightColors[0] }
    return c.copy(alpha = if (dark) 0.28f else 0.45f)
}

fun readerTextStyle(settings: ReaderSettings): TextStyle = TextStyle(
    fontFamily = Fonts.family(settings.font),
    fontWeight = FontWeight(settings.fontWeight),
    fontSize = settings.fontSize.sp,
    lineHeight = (settings.fontSize * settings.lineHeight).sp,
    letterSpacing = (settings.letterSpacing * settings.fontSize).sp,
)
