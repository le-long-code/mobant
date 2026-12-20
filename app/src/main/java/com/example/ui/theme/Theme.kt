package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.DarkMobantExtendedColors
import com.example.core.designsystem.LightMobantExtendedColors
import com.example.core.designsystem.LocalMobantExtendedColors

private val DarkColorScheme = darkColorScheme(
    primary = CyanTealPrimaryDark,
    onPrimary = OnCyanTealDark,
    primaryContainer = CyanTealContainerDark,
    onPrimaryContainer = OnCyanTealContainerDark,
    secondary = AmberAccentDark,
    onSecondary = OnAmberAccentDark,
    secondaryContainer = AmberContainerDark,
    onSecondaryContainer = OnAmberContainerDark,
    tertiary = SlateTertiaryDark,
    onTertiary = OnSlateTertiaryDark,
    tertiaryContainer = SlateTertiaryContainerDark,
    onTertiaryContainer = OnSlateTertiaryContainerDark,
    background = ObsidianBackgroundDark,
    onBackground = OnObsidianDark,
    surface = ObsidianSurfaceDark,
    onSurface = OnObsidianDark,
    surfaceVariant = ObsidianSurfaceVariantDark,
    onSurfaceVariant = OnObsidianMutedDark,
    surfaceContainerHigh = ObsidianSurfaceHighDark,
    outline = OutlineDark,
    outlineVariant = OutlineVariantDark,
)

private val LightColorScheme = lightColorScheme(
    primary = CyanTealPrimaryLight,
    onPrimary = OnCyanTealLight,
    primaryContainer = CyanTealContainerLight,
    onPrimaryContainer = OnCyanTealContainerLight,
    secondary = AmberAccentLight,
    onSecondary = OnAmberAccentLight,
    secondaryContainer = AmberContainerLight,
    onSecondaryContainer = OnAmberContainerLight,
    tertiary = SlateTertiaryLight,
    onTertiary = OnSlateTertiaryLight,
    tertiaryContainer = SlateTertiaryContainerLight,
    onTertiaryContainer = OnSlateTertiaryContainerLight,
    background = MistBackgroundLight,
    onBackground = OnMistLight,
    surface = MistSurfaceLight,
    onSurface = OnMistLight,
    surfaceVariant = MistSurfaceVariantLight,
    onSurfaceVariant = OnMistMutedLight,
    surfaceContainerHigh = MistSurfaceHighLight,
    outline = OutlineLight,
    outlineVariant = OutlineVariantLight,
)

val MobantShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun MobantTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }
    val extendedColors = if (darkTheme) DarkMobantExtendedColors else LightMobantExtendedColors

    CompositionLocalProvider(LocalMobantExtendedColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MobantTypography,
            shapes = MobantShapes,
            content = content,
        )
    }
}
