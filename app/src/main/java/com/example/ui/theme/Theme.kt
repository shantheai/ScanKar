package com.example.ui.theme

import android.app.ActivityManager
import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.data.model.AppThemeMode

@Immutable
data class ScanKaroExtendedColors(
    val primaryHover: Color,
    val surfaceAlt: Color,
    val textMuted: Color,
    val border: Color,
    val success: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val whatsApp: Color,
)

private val LightExtendedColors = ScanKaroExtendedColors(
    primaryHover = BluePrimaryHoverLight,
    surfaceAlt = SurfaceAltLight,
    textMuted = TextMutedLight,
    border = BorderLight,
    success = SuccessLight,
    successContainer = SuccessContainerLight,
    onSuccessContainer = OnSuccessContainerLight,
    warning = WarningLight,
    warningContainer = WarningContainerLight,
    onWarningContainer = OnWarningContainerLight,
    whatsApp = WhatsAppGreenLight,
)

private val DarkExtendedColors = ScanKaroExtendedColors(
    primaryHover = BluePrimaryHoverDark,
    surfaceAlt = SurfaceAltDark,
    textMuted = TextMutedDark,
    border = BorderDark,
    success = SuccessDark,
    successContainer = SuccessContainerDark,
    onSuccessContainer = OnSuccessContainerDark,
    warning = WarningDark,
    warningContainer = WarningContainerDark,
    onWarningContainer = OnWarningContainerDark,
    whatsApp = WhatsAppGreenDark,
)

val LocalScanKaroColors = staticCompositionLocalOf { LightExtendedColors }
val LocalReducedMotion = staticCompositionLocalOf { false }

private val LightColorScheme = lightColorScheme(
    primary = BluePrimaryLight,
    onPrimary = PureWhite,
    primaryContainer = SurfaceAltLight,
    onPrimaryContainer = BluePrimaryHoverLight,
    secondary = BluePrimaryHoverLight,
    onSecondary = PureWhite,
    secondaryContainer = SurfaceAltLight,
    onSecondaryContainer = TextPrimaryLight,
    tertiary = SuccessLight,
    onTertiary = PureWhite,
    tertiaryContainer = SuccessContainerLight,
    onTertiaryContainer = OnSuccessContainerLight,
    background = BgLight,
    onBackground = TextPrimaryLight,
    surface = SurfaceLight,
    onSurface = TextPrimaryLight,
    surfaceVariant = SurfaceAltLight,
    onSurfaceVariant = TextMutedLight,
    surfaceContainerLowest = SurfaceLight,
    surfaceContainerLow = BgLight,
    surfaceContainer = SurfaceAltLight,
    surfaceContainerHigh = SurfaceAltLight,
    surfaceContainerHighest = BorderLight,
    outline = BorderLight,
    outlineVariant = BorderLight,
    error = ErrorLight,
    onError = PureWhite,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
)

private val DarkColorScheme = darkColorScheme(
    primary = BluePrimaryDark,
    onPrimary = SlateDeep,
    primaryContainer = SurfaceAltDark,
    onPrimaryContainer = TextPrimaryDark,
    secondary = BluePrimaryHoverDark,
    onSecondary = SlateDeep,
    secondaryContainer = SurfaceAltDark,
    onSecondaryContainer = TextPrimaryDark,
    tertiary = SuccessDark,
    onTertiary = SlateDeep,
    tertiaryContainer = SuccessContainerDark,
    onTertiaryContainer = OnSuccessContainerDark,
    background = BgDark,
    onBackground = TextPrimaryDark,
    surface = SurfaceDark,
    onSurface = TextPrimaryDark,
    surfaceVariant = SurfaceAltDark,
    onSurfaceVariant = TextMutedDark,
    surfaceContainerLowest = SlateDeep,
    surfaceContainerLow = BgDark,
    surfaceContainer = SurfaceDark,
    surfaceContainerHigh = SurfaceAltDark,
    surfaceContainerHighest = BorderDark,
    outline = BorderDark,
    outlineVariant = BorderDark,
    error = ErrorDark,
    onError = SlateDeep,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
)

// Corner radii: card 16dp, button 10dp, chip 20dp
val ScanKaroShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),   // Buttons & inputs
    medium = RoundedCornerShape(16.dp),  // Cards
    large = RoundedCornerShape(20.dp),   // Chips & sheets
    extraLarge = RoundedCornerShape(24.dp),
)

object ScanKaroSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val xxxl = 48.dp
}

object ScanKaroTheme {
    val extendedColors: ScanKaroExtendedColors
        @Composable get() = LocalScanKaroColors.current

    val reducedMotion: Boolean
        @Composable get() = LocalReducedMotion.current
}

@Composable
fun ScanKaroTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val extendedColors = if (darkTheme) DarkExtendedColors else LightExtendedColors

    val context = LocalContext.current
    val isLowRam = remember(context) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        am?.isLowRamDevice == true
    }

    CompositionLocalProvider(
        LocalScanKaroColors provides extendedColors,
        LocalReducedMotion provides isLowRam,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ScanKaroTypography,
            shapes = ScanKaroShapes,
            content = content,
        )
    }
}
