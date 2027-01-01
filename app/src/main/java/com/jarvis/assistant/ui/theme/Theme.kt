package com.jarvis.assistant.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

data class JarvisPalette(
    val background: Color,
    val foreground: Color,
    val secondary: Color,
    val hairline: Color,
    val isDark: Boolean
)

val LocalJarvisPalette = staticCompositionLocalOf {
    JarvisPalette(
        background = JarvisColors.PureBlack,
        foreground = JarvisColors.PureWhite,
        secondary = JarvisColors.MidGray,
        hairline = JarvisColors.DarkHairline,
        isDark = true
    )
}

private val DarkPalette = JarvisPalette(
    background = JarvisColors.PureBlack,
    foreground = JarvisColors.PureWhite,
    secondary = JarvisColors.MidGray,
    hairline = JarvisColors.DarkHairline,
    isDark = true
)

private val LightPalette = JarvisPalette(
    background = JarvisColors.PureWhite,
    foreground = JarvisColors.PureBlack,
    secondary = JarvisColors.MidGray,
    hairline = JarvisColors.LightHairline,
    isDark = false
)

private val JarvisDarkColorScheme = darkColorScheme(
    primary = JarvisColors.PureWhite,
    onPrimary = JarvisColors.PureBlack,
    secondary = JarvisColors.MidGray,
    onSecondary = JarvisColors.PureBlack,
    background = JarvisColors.PureBlack,
    onBackground = JarvisColors.PureWhite,
    surface = JarvisColors.PureBlack,
    onSurface = JarvisColors.PureWhite,
    surfaceVariant = JarvisColors.PureBlack,
    onSurfaceVariant = JarvisColors.MidGray,
    outline = JarvisColors.DarkHairline,
    outlineVariant = JarvisColors.DarkHairline
)

private val JarvisLightColorScheme = lightColorScheme(
    primary = JarvisColors.PureBlack,
    onPrimary = JarvisColors.PureWhite,
    secondary = JarvisColors.MidGray,
    onSecondary = JarvisColors.PureWhite,
    background = JarvisColors.PureWhite,
    onBackground = JarvisColors.PureBlack,
    surface = JarvisColors.PureWhite,
    onSurface = JarvisColors.PureBlack,
    surfaceVariant = JarvisColors.PureWhite,
    onSurfaceVariant = JarvisColors.MidGray,
    outline = JarvisColors.LightHairline,
    outlineVariant = JarvisColors.LightHairline
)

@Composable
fun JarvisTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val palette = if (darkTheme) DarkPalette else LightPalette
    val colorScheme = if (darkTheme) JarvisDarkColorScheme else JarvisLightColorScheme
    CompositionLocalProvider(LocalJarvisPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = JarvisTypography,
            content = content
        )
    }
}
