package com.pgdevhouse.callerlens.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.material3.ColorScheme
import com.pgdevhouse.callerlens.data.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val DialSpaceDark = darkColorScheme(
    primary = Color(0xFF81B7FF), onPrimary = Color(0xFF08234A),
    primaryContainer = Color(0xFF173B70), onPrimaryContainer = Color(0xFFD7E7FF),
    secondary = Color(0xFF1D3049), onSecondary = Color(0xFFE1ECFA),
    secondaryContainer = Color(0xFF253C58), onSecondaryContainer = Color(0xFFE1ECFA),
    tertiary = Color(0xFF48D8E9), onTertiary = Color(0xFF05353C),
    tertiaryContainer = Color(0xFF123C48), onTertiaryContainer = Color(0xFFB2F3FC),
    background = Color(0xFF0A1424), onBackground = Color(0xFFECF3FF),
    surface = Color(0xFF132239), onSurface = Color(0xFFECF3FF),
    surfaceVariant = Color(0xFF20334D), onSurfaceVariant = Color(0xFFC0D1E8),
    surfaceContainerLowest = Color(0xFF091322), surfaceContainerLow = Color(0xFF112036),
    surfaceContainer = Color(0xFF172942), surfaceContainerHigh = Color(0xFF20334D), surfaceContainerHighest = Color(0xFF293F5C),
    outline = Color(0xFF8398B4), outlineVariant = Color(0xFF3B506C),
    error = Color(0xFFFFB1B9), onError = Color(0xFF590D20),
    errorContainer = Color(0xFF6B2336), onErrorContainer = Color(0xFFFFD9DE)
)

private val DialSpaceLight = lightColorScheme(
    primary = Color(0xFF145EAD), onPrimary = Color.White,
    primaryContainer = Color(0xFFD8E8FF), onPrimaryContainer = Color(0xFF08234A),
    secondary = Color(0xFFE1EAF6), onSecondary = Color(0xFF182D47),
    secondaryContainer = Color(0xFFD5E3F5), onSecondaryContainer = Color(0xFF182D47),
    tertiary = Color(0xFF006B7A), onTertiary = Color.White,
    background = Color(0xFFF1F5FB), onBackground = Color(0xFF152238),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF152238),
    surfaceVariant = Color(0xFFE4EDF8), onSurfaceVariant = Color(0xFF425873),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFEDF3FB), surfaceContainer = Color(0xFFE9F0FA),
    surfaceContainerHigh = Color(0xFFE1EAF7), surfaceContainerHighest = Color(0xFFD9E5F4),
    outline = Color(0xFF607793), outlineVariant = Color(0xFFB5C7DE),
    error = Color(0xFFB32643), onError = Color.White
)

private val DialSpaceTypography = Typography(
    headlineLarge = TextStyle(
        fontWeight = FontWeight.ExtraBold,
        fontSize = 30.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.7).sp
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 25.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.35).sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 21.sp,
        lineHeight = 27.sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 23.sp
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 23.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.35.sp
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.45.sp
    )
)

private val DialSpaceShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp)
)

val LocalDialSpaceAppearance = staticCompositionLocalOf { AppearanceSettings() }
val LocalDialSpaceDark = staticCompositionLocalOf { true }

private data class AccentPalette(val dark: Color, val darkInk: Color, val darkContainer: Color, val darkContainerInk: Color,
    val light: Color, val lightContainer: Color, val lightContainerInk: Color)

private fun accentPalette(style: AccentStyle): AccentPalette? = when (style) {
    AccentStyle.BLUE -> null
    AccentStyle.TEAL -> AccentPalette(Color(0xFF77DCCD), Color(0xFF00382F), Color(0xFF135149), Color(0xFFBCF4E9), Color(0xFF00695B), Color(0xFFC2F1E7), Color(0xFF00382F))
    AccentStyle.VIOLET -> AccentPalette(Color(0xFFD0B8FF), Color(0xFF382060), Color(0xFF493471), Color(0xFFEBDDFF), Color(0xFF6447A1), Color(0xFFE9DFFF), Color(0xFF30194F))
    AccentStyle.AMBER -> AccentPalette(Color(0xFFFFC477), Color(0xFF452600), Color(0xFF624219), Color(0xFFFFE4BC), Color(0xFF805000), Color(0xFFFFE0B2), Color(0xFF452600))
    AccentStyle.ROSE -> AccentPalette(Color(0xFFFFAFC5), Color(0xFF50192E), Color(0xFF663149), Color(0xFFFFDCE5), Color(0xFFA03961), Color(0xFFFFDCE5), Color(0xFF50192E))
}

fun accentSwatch(style: AccentStyle, dark: Boolean): Color {
    val p = accentPalette(style) ?: return if (dark) DialSpaceDark.primary else DialSpaceLight.primary
    return if (dark) p.dark else p.light
}
private fun accentScheme(base: ColorScheme, style: AccentStyle, dark: Boolean): ColorScheme {
    val p = accentPalette(style) ?: return base
    return if (dark) base.copy(primary = p.dark, onPrimary = p.darkInk, primaryContainer = p.darkContainer, onPrimaryContainer = p.darkContainerInk)
    else base.copy(primary = p.light, onPrimary = Color.White, primaryContainer = p.lightContainer, onPrimaryContainer = p.lightContainerInk)
}

@Composable
fun outgoingBubbleColors(style: BubbleStyle = LocalDialSpaceAppearance.current.bubbles): Pair<Color, Color> {
    val dark = LocalDialSpaceDark.current
    val scheme = MaterialTheme.colorScheme
    return when (style) {
        BubbleStyle.ACCENT -> scheme.primaryContainer to scheme.onPrimaryContainer
        BubbleStyle.NEUTRAL -> scheme.secondaryContainer to scheme.onSecondaryContainer
        BubbleStyle.MINT -> if (dark) Color(0xFF174C43) to Color(0xFFC3F6E8) else Color(0xFFCEEFE4) to Color(0xFF153D32)
        BubbleStyle.LAVENDER -> if (dark) Color(0xFF4A3867) to Color(0xFFEFE2FF) else Color(0xFFE9DFFF) to Color(0xFF392353)
        BubbleStyle.SKY -> if (dark) Color(0xFF21486B) to Color(0xFFD5ECFF) else Color(0xFFD5E9FC) to Color(0xFF173D5E)
    }
}
@Composable
fun messageBodyStyle(base: TextStyle = MaterialTheme.typography.bodyLarge): TextStyle {
    val factor = LocalDialSpaceAppearance.current.textSize.scale
    // Keep Android's font scale; these SP values are additionally scaled by the user's in-app selection.
    return base.copy(fontSize = base.fontSize * factor, lineHeight = base.lineHeight * factor)
}

@Composable
fun DialSpaceTheme(darkTheme: Boolean = true, appearance: AppearanceSettings = AppearanceSettings(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDialSpaceAppearance provides appearance, LocalDialSpaceDark provides darkTheme) {
        MaterialTheme(
            colorScheme = accentScheme(if (darkTheme) DialSpaceDark else DialSpaceLight, appearance.accent, darkTheme),
            typography = DialSpaceTypography,
            shapes = DialSpaceShapes,
            content = content
        )
    }
}
