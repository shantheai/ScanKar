package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.example.data.model.AppThemeMode

private val ScanKarLightColorScheme = lightColorScheme(
    primary = DeepIndigoLight,
    onPrimary = OnDeepIndigoLight,
    primaryContainer = DeepIndigoContainerLight,
    onPrimaryContainer = OnDeepIndigoContainerLight,
    secondary = SlateInkLight,
    onSecondary = OnSlateInkLight,
    secondaryContainer = SlateInkContainerLight,
    onSecondaryContainer = OnSlateInkContainerLight,
    tertiary = TerracottaStampLight,
    onTertiary = OnTerracottaLight,
    tertiaryContainer = TerracottaContainerLight,
    onTertiaryContainer = OnTerracottaContainerLight,
    background = PaperCanvasLight,
    onBackground = InkTextLight,
    surface = PaperSurfaceLight,
    onSurface = InkTextLight,
    surfaceVariant = PaperSurfaceLowLight,
    onSurfaceVariant = InkMutedLight,
    surfaceContainerLowest = PaperSurfaceLight,
    surfaceContainerLow = PaperSurfaceLowLight,
    surfaceContainer = PaperSurfaceContainerLight,
    surfaceContainerHigh = PaperSurfaceHighLight,
    surfaceContainerHighest = PaperSurfaceHighLight,
    outline = PaperOutlineLight,
    outlineVariant = PaperOutlineVariantLight,
    error = ErrorCrimsonLight,
    errorContainer = ErrorContainerLight
)

private val ScanKarDarkColorScheme = darkColorScheme(
    primary = IndigoGlowDark,
    onPrimary = OnIndigoGlowDark,
    primaryContainer = IndigoContainerDark,
    onPrimaryContainer = OnIndigoContainerDark,
    secondary = SlateBlueDark,
    onSecondary = OnSlateBlueDark,
    secondaryContainer = SlateBlueContainerDark,
    onSecondaryContainer = OnSlateBlueContainerDark,
    tertiary = TerracottaGlowDark,
    onTertiary = OnTerracottaGlowDark,
    tertiaryContainer = TerracottaContainerDark,
    onTertiaryContainer = OnTerracottaContainerDark,
    background = StudioCanvasDark,
    onBackground = PaperInkDark,
    surface = StudioSurfaceDark,
    onSurface = PaperInkDark,
    surfaceVariant = StudioSurfaceLowDark,
    onSurfaceVariant = PaperMutedDark,
    surfaceContainerLowest = StudioCanvasDark,
    surfaceContainerLow = StudioSurfaceLowDark,
    surfaceContainer = StudioSurfaceContainerDark,
    surfaceContainerHigh = StudioSurfaceHighDark,
    surfaceContainerHighest = StudioSurfaceHighDark,
    outline = StudioOutlineDark,
    outlineVariant = StudioOutlineVariantDark,
    error = ErrorRoseDark,
    errorContainer = ErrorContainerDark
)

val ScanKarShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun ScanKarTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    val configuration = LocalConfiguration.current
    val localeLanguage = remember(configuration) {
        configuration.locales[0]?.language ?: "en"
    }
    val typography = remember(localeLanguage) {
        buildScanKarTypography(isHindiLocale = localeLanguage.equals("hi", ignoreCase = true))
    }

    MaterialTheme(
        colorScheme = if (darkTheme) ScanKarDarkColorScheme else ScanKarLightColorScheme,
        typography = typography,
        shapes = ScanKarShapes,
        content = content
    )
}
