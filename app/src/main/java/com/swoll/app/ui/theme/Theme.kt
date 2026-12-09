package com.swoll.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// A fixed brand palette (orange, teal, violet) instead of wallpaper colours, which came out grey and
// low-contrast on neutral wallpapers. Every role the app draws is set; ThemeContrastTest checks the pairs.

val SwollLight: ColorScheme = lightColorScheme(
    primary = Color(0xFFA8380B), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBCC), onPrimaryContainer = Color(0xFF5C1A00),
    inversePrimary = Color(0xFFFF8A5B),
    secondary = Color(0xFF00695C), onSecondary = Color.White,
    secondaryContainer = Color(0xFFB2F1E6), onSecondaryContainer = Color(0xFF00201B),
    tertiary = Color(0xFF6D28D9), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFEBDDFF), onTertiaryContainer = Color(0xFF2A0A5E),
    error = Color(0xFFBA1A1A), onError = Color.White,
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFFF8F5), onBackground = Color(0xFF1F1A17),
    surface = Color(0xFFFFF8F5), onSurface = Color(0xFF1F1A17),
    surfaceVariant = Color(0xFFF3E5DD), onSurfaceVariant = Color(0xFF52443C),
    surfaceTint = Color(0xFFA8380B),
    inverseSurface = Color(0xFF352F2B), inverseOnSurface = Color(0xFFFBEEE8),
    outline = Color(0xFF85736A), outlineVariant = Color(0xFFD8C2B8),
    scrim = Color.Black,
    surfaceBright = Color(0xFFFFF8F5), surfaceDim = Color(0xFFE8D7CE),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFFF1EA),
    surfaceContainer = Color(0xFFFBEAE1), surfaceContainerHigh = Color(0xFFF5E4DA),
    surfaceContainerHighest = Color(0xFFEFDED4),
)

val SwollDark: ColorScheme = darkColorScheme(
    primary = Color(0xFFFF8A5B), onPrimary = Color(0xFF3D1100),
    primaryContainer = Color(0xFF6B2300), onPrimaryContainer = Color(0xFFFFDBCC),
    inversePrimary = Color(0xFFA8380B),
    secondary = Color(0xFF4FD8C4), onSecondary = Color(0xFF00382F),
    secondaryContainer = Color(0xFF00695C), onSecondaryContainer = Color(0xFFE0FFF8),
    tertiary = Color(0xFFC9A8FF), onTertiary = Color(0xFF2E1065),
    tertiaryContainer = Color(0xFF6D28D9), onTertiaryContainer = Color(0xFFF3E8FF),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF15131A), onBackground = Color(0xFFEDE7F0),
    surface = Color(0xFF15131A), onSurface = Color(0xFFEDE7F0),
    surfaceVariant = Color(0xFF2B2733), onSurfaceVariant = Color(0xFFCFC6D6),
    surfaceTint = Color(0xFFFF8A5B),
    inverseSurface = Color(0xFFEDE7F0), inverseOnSurface = Color(0xFF322F37),
    outline = Color(0xFF978F9E), outlineVariant = Color(0xFF4A4551),
    scrim = Color.Black,
    surfaceBright = Color(0xFF3B3741), surfaceDim = Color(0xFF15131A),
    surfaceContainerLowest = Color(0xFF100E14), surfaceContainerLow = Color(0xFF1C1A21),
    surfaceContainer = Color(0xFF211E26), surfaceContainerHigh = Color(0xFF2B2831),
    surfaceContainerHighest = Color(0xFF36323C),
)

/** Hero banner gradient; white text sits on it in both modes. */
val HeroStart = Color(0xFFC2410C)
val HeroEnd = Color(0xFF6D28D9)
val HeroBrush = Brush.linearGradient(listOf(HeroStart, HeroEnd))

// The phone's own condensed face, so headings and big numbers get a sporty look without bundling a font.
private val Condensed = FontFamily(
    Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Bold),
    Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.ExtraBold),
    Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.SemiBold),
)

private fun TextStyle.heading(weight: FontWeight) = copy(fontFamily = Condensed, fontWeight = weight, letterSpacing = 0.sp)

val SwollTypography: Typography = Typography().run {
    copy(
        displayLarge = displayLarge.heading(FontWeight.ExtraBold),
        displayMedium = displayMedium.heading(FontWeight.ExtraBold),
        displaySmall = displaySmall.heading(FontWeight.ExtraBold),
        headlineLarge = headlineLarge.heading(FontWeight.Bold),
        headlineMedium = headlineMedium.heading(FontWeight.Bold),
        headlineSmall = headlineSmall.heading(FontWeight.Bold),
        titleLarge = titleLarge.heading(FontWeight.Bold),
    )
}

@Composable
fun SwollTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) SwollDark else SwollLight, typography = SwollTypography, content = content)
}
