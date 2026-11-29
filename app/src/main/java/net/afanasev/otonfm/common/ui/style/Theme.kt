package net.afanasev.otonfm.common.ui.style

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

// The brand is red on black, so primary is the brand red and every other role is a neutral grey.
// Material's defaults are tinted from a purple seed; each surface and outline role is set here so
// none of that tint is left.

private val DarkColorScheme = darkColorScheme(
    primary = BrandRedBright,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF5C0A06),
    onPrimaryContainer = Color(0xFFFFDAD5),
    inversePrimary = BrandRed,

    secondary = Color(0xFFC4C4C4),
    onSecondary = Color(0xFF2A2A2A),
    secondaryContainer = Color(0xFF3A3A3A),
    onSecondaryContainer = Color(0xFFE6E6E6),
    tertiary = Color(0xFFC4C4C4),
    onTertiary = Color(0xFF2A2A2A),
    tertiaryContainer = Color(0xFF3A3A3A),
    onTertiaryContainer = Color(0xFFE6E6E6),

    background = Color.Black,
    onBackground = Color(0xFFE6E6E6),
    surface = Color(0xFF121212),
    onSurface = Color(0xFFE6E6E6),
    surfaceVariant = Color(0xFF353535),
    onSurfaceVariant = Color(0xFFC4C4C4),
    surfaceTint = Color(0xFF8E8E8E),
    inverseSurface = Color(0xFFE6E6E6),
    inverseOnSurface = Color(0xFF2A2A2A),
    outline = Color(0xFF8E8E8E),
    outlineVariant = Color(0xFF444444),
    surfaceDim = Color(0xFF121212),
    surfaceBright = Color(0xFF383838),
    surfaceContainerLowest = Color(0xFF0D0D0D),
    surfaceContainerLow = Color(0xFF1A1A1A),
    surfaceContainer = Color(0xFF1F1F1F),
    surfaceContainerHigh = Color(0xFF2A2A2A),
    surfaceContainerHighest = Color(0xFF353535),
)

private val LightColorScheme = lightColorScheme(
    primary = BrandRed,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDAD5),
    onPrimaryContainer = Color(0xFF410000),
    inversePrimary = BrandRedBright,

    secondary = Color(0xFF5E5E5E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2E2E2),
    onSecondaryContainer = Color(0xFF1A1A1A),
    tertiary = Color(0xFF5E5E5E),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE2E2E2),
    onTertiaryContainer = Color(0xFF1A1A1A),

    background = Color.LightGray,
    onBackground = Color(0xFF1A1A1A),
    surface = Color(0xFFFAFAFA),
    onSurface = Color(0xFF1A1A1A),
    surfaceVariant = Color(0xFFE2E2E2),
    onSurfaceVariant = Color(0xFF474747),
    surfaceTint = Color(0xFF777777),
    inverseSurface = Color(0xFF2F2F2F),
    inverseOnSurface = Color(0xFFF1F1F1),
    outline = Color(0xFF777777),
    outlineVariant = Color(0xFFC7C7C7),
    surfaceDim = Color(0xFFDADADA),
    surfaceBright = Color(0xFFFAFAFA),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF5F5F5),
    surfaceContainer = Color(0xFFEFEFEF),
    surfaceContainerHigh = Color(0xFFE8E8E8),
    surfaceContainerHighest = Color(0xFFE2E2E2),
)

@Composable
fun OtonFmTheme(
    isDarkMode: Boolean,
    content: @Composable () -> Unit
) {
    val colorScheme = if (isDarkMode) DarkColorScheme else LightColorScheme
    val customColorsPalette = if (isDarkMode) DarkCustomColorsPalette else LightCustomColorsPalette

    CompositionLocalProvider(LocalCustomColorsPalette provides customColorsPalette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
