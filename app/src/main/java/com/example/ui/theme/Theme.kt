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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import com.example.data.model.AppThemeMode

@Immutable
data class ScanKaroExtendedColors(
    val primaryHover: Color,
    val surfaceAlt: Color,
    val surfacePill: Color,
    val textMuted: Color,
    val border: Color,
    val success: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val whatsApp: Color,
    val badgeTealBg: Color,
    val badgeTealFg: Color,
    val badgeBlueBg: Color,
    val badgeBlueFg: Color,
    val badgeAmberBg: Color,
    val badgeAmberFg: Color,
    val badgeCoralBg: Color,
    val badgeCoralFg: Color,
    val badgeCyanBg: Color,
    val badgeCyanFg: Color,
)

private val LightExtendedColors = ScanKaroExtendedColors(
    primaryHover = TealPrimaryHoverLight,
    surfaceAlt = PaperSurfaceElevatedLight,
    surfacePill = PaperSurfacePillLight,
    textMuted = TextMutedLight,
    border = PaperBorderLight,
    success = SuccessLight,
    successContainer = SuccessContainerLight,
    onSuccessContainer = OnSuccessContainerLight,
    warning = WarningLight,
    warningContainer = WarningContainerLight,
    onWarningContainer = OnWarningContainerLight,
    whatsApp = WhatsAppGreenLight,
    badgeTealBg = BadgeTealBgLight,
    badgeTealFg = BadgeTealFgLight,
    badgeBlueBg = BadgeBlueBgLight,
    badgeBlueFg = BadgeBlueFgLight,
    badgeAmberBg = BadgeAmberBgLight,
    badgeAmberFg = BadgeAmberFgLight,
    badgeCoralBg = BadgeCoralBgLight,
    badgeCoralFg = BadgeCoralFgLight,
    badgeCyanBg = BadgeCyanBgLight,
    badgeCyanFg = BadgeCyanFgLight,
)

private val DarkExtendedColors = ScanKaroExtendedColors(
    primaryHover = TealPrimaryHoverDark,
    surfaceAlt = CharcoalSurfaceElevatedDark,
    surfacePill = CharcoalSurfacePillDark,
    textMuted = TextMutedDark,
    border = CharcoalBorderDark,
    success = SuccessDark,
    successContainer = SuccessContainerDark,
    onSuccessContainer = OnSuccessContainerDark,
    warning = WarningDark,
    warningContainer = WarningContainerDark,
    onWarningContainer = OnWarningContainerDark,
    whatsApp = WhatsAppGreenDark,
    badgeTealBg = BadgeTealBgDark,
    badgeTealFg = BadgeTealFgDark,
    badgeBlueBg = BadgeBlueBgDark,
    badgeBlueFg = BadgeBlueFgDark,
    badgeAmberBg = BadgeAmberBgDark,
    badgeAmberFg = BadgeAmberFgDark,
    badgeCoralBg = BadgeCoralBgDark,
    badgeCoralFg = BadgeCoralFgDark,
    badgeCyanBg = BadgeCyanBgDark,
    badgeCyanFg = BadgeCyanFgDark,
)

val LocalScanKaroColors = staticCompositionLocalOf { DarkExtendedColors }
val LocalReducedMotion = staticCompositionLocalOf { false }

private val LightColorScheme = lightColorScheme(
    primary = TealPrimaryLight,
    onPrimary = PureWhite,
    primaryContainer = TealContainerLight,
    onPrimaryContainer = OnTealContainerLight,
    secondary = TealPrimaryHoverLight,
    onSecondary = PureWhite,
    secondaryContainer = PaperSurfaceElevatedLight,
    onSecondaryContainer = TextPrimaryLight,
    tertiary = BadgeBlueFgLight,
    onTertiary = PureWhite,
    tertiaryContainer = BadgeBlueBgLight,
    onTertiaryContainer = BadgeBlueFgLight,
    background = PaperBgLight,
    onBackground = TextPrimaryLight,
    surface = PaperSurfaceLight,
    onSurface = TextPrimaryLight,
    surfaceVariant = PaperSurfaceElevatedLight,
    onSurfaceVariant = TextMutedLight,
    surfaceContainerLowest = PaperSurfaceLight,
    surfaceContainerLow = PaperBgLight,
    surfaceContainer = PaperSurfaceElevatedLight,
    surfaceContainerHigh = PaperSurfacePillLight,
    surfaceContainerHighest = PaperBorderLight,
    outline = PaperBorderLight,
    outlineVariant = PaperBorderLight,
    error = ErrorLight,
    onError = PureWhite,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
)

private val DarkColorScheme = darkColorScheme(
    primary = TealPrimaryDark,
    onPrimary = CharcoalDeep,
    primaryContainer = TealContainerDark,
    onPrimaryContainer = OnTealContainerDark,
    secondary = TealPrimaryHoverDark,
    onSecondary = CharcoalDeep,
    secondaryContainer = CharcoalSurfaceElevatedDark,
    onSecondaryContainer = TextPrimaryDark,
    tertiary = BadgeBlueFgDark,
    onTertiary = CharcoalDeep,
    tertiaryContainer = BadgeBlueBgDark,
    onTertiaryContainer = BadgeBlueFgDark,
    background = CharcoalBgDark,
    onBackground = TextPrimaryDark,
    surface = CharcoalSurfaceDark,
    onSurface = TextPrimaryDark,
    surfaceVariant = CharcoalSurfaceElevatedDark,
    onSurfaceVariant = TextMutedDark,
    surfaceContainerLowest = CharcoalDeep,
    surfaceContainerLow = CharcoalBgDark,
    surfaceContainer = CharcoalSurfaceDark,
    surfaceContainerHigh = CharcoalSurfaceElevatedDark,
    surfaceContainerHighest = CharcoalSurfacePillDark,
    outline = CharcoalBorderDark,
    outlineVariant = CharcoalBorderDark,
    error = ErrorDark,
    onError = CharcoalDeep,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
)

val ScanKaroShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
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
    themeMode: AppThemeMode = AppThemeMode.DARK,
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
    val reducedMotion = remember(context) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val isLowRam = am?.isLowRamDevice == true
        val animScale = runCatching {
            android.provider.Settings.Global.getFloat(
                context.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
        }.getOrDefault(1f)
        isLowRam || animScale == 0f
    }

    val configuration = LocalConfiguration.current
    val isHindiLocale = remember(configuration) {
        val locale = ConfigurationCompat.getLocales(configuration)[0]
        locale?.language.equals("hi", ignoreCase = true)
    }
    val typography = if (isHindiLocale) ScanKaroDevanagariTypography else ScanKaroTypography

    CompositionLocalProvider(
        LocalScanKaroColors provides extendedColors,
        LocalReducedMotion provides reducedMotion,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = ScanKaroShapes,
            content = content,
        )
    }
}
