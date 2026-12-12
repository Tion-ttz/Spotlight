package com.spotlight.app.ui.theme

import android.app.Activity
import android.content.Context
import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.core.view.WindowCompat
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.spotlight.app.core.ThemeMode

/** Spotlight 的语义色板：搜索框、分组卡片、遮罩都由它决定。 */
data class SpotlightPalette(
    val isDark: Boolean,
    val scrimTop: Color,
    val scrimBottom: Color,
    val fieldBackground: Color,
    val fieldBorder: Color,
    val cardBackground: Color,
    val cardBorder: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val divider: Color,
    val pressedOverlay: Color,
    val badgeBackground: Color,
)

val DarkPalette = SpotlightPalette(
    isDark = true,
    scrimTop = Color(0xF211192B),
    scrimBottom = Color(0xDE0B1020),
    fieldBackground = Color(0xF229364F),
    fieldBorder = Color(0x40B3CDFF),
    cardBackground = Color(0xEE202B40),
    cardBorder = Color(0x21C8DDFF),
    textPrimary = Color(0xFFF6F8FF),
    textSecondary = Color(0xFFD0DBF2),
    textTertiary = Color(0xFFB2BED7),
    accent = Color(0xFF99C6FF),
    divider = Color(0x25C4D4F8),
    pressedOverlay = Color(0x20C9DBFF),
    badgeBackground = Color(0xFF304467),
)

val LightPalette = SpotlightPalette(
    isDark = false,
    scrimTop = Color(0xF3E7EFFF),
    scrimBottom = Color(0xE4EEF1FA),
    fieldBackground = Color(0xFAFFFFFF),
    fieldBorder = Color(0xCCFFFFFF),
    cardBackground = Color(0xEDFFFFFF),
    cardBorder = Color(0xADFFFFFF),
    textPrimary = Color(0xFF131E34),
    textSecondary = Color(0xFF3C4960),
    textTertiary = Color(0xFF54617A),
    accent = Color(0xFF1956C5),
    divider = Color(0x1B2E436C),
    pressedOverlay = Color(0x123761A8),
    badgeBackground = Color(0xFFE6EFFF),
)

private val DarkPaletteBlurred = DarkPalette.copy(
    scrimTop = Color(0xDE10192E),
    scrimBottom = Color(0xC50A1220),
)

private val LightPaletteBlurred = LightPalette.copy(
    scrimTop = Color(0xE0E3EEFF),
    scrimBottom = Color(0xD6EEF0FB),
)

val LocalSpotlightPalette = staticCompositionLocalOf { DarkPalette }

private val SpotlightTypography = Typography(
    headlineLarge = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    headlineSmall = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium),
    titleSmall = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.6.sp),
)

@Composable
fun SpotlightTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    // Android 12+ 且系统开启跨窗口模糊时，遮罩可以更透一些，让毛玻璃效果更明显
    val context = LocalContext.current
    val blurEnabled = remember(context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            false
        } else {
            runCatching {
                val manager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                manager?.isCrossWindowBlurEnabled == true
            }.getOrDefault(false)
        }
    }
    val palette = when {
        dark && blurEnabled -> DarkPaletteBlurred
        dark -> DarkPalette
        blurEnabled -> LightPaletteBlurred
        else -> LightPalette
    }
    SideEffect {
        val window = (context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    val scheme = if (dark) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = Color(0xFF0C2348),
            background = Color(0xFF0E1627),
            onBackground = palette.textPrimary,
            surface = Color(0xFF1C273B),
            onSurface = palette.textPrimary,
            surfaceContainerHigh = Color(0xFF25344C),
            surfaceContainerHighest = Color(0xFF33445F),
            onSurfaceVariant = palette.textSecondary,
            outline = Color(0xFF889BB8),
            outlineVariant = Color(0xFF465777),
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = Color.White,
            background = Color(0xFFF0F4FB),
            onBackground = palette.textPrimary,
            surface = Color.White,
            onSurface = palette.textPrimary,
            surfaceContainerHigh = Color(0xFFF9FBFF),
            surfaceContainerHighest = Color(0xFFDFE8F7),
            onSurfaceVariant = palette.textSecondary,
            outline = Color(0xFF7688A4),
            outlineVariant = Color(0xFFCDD8E9),
        )
    }
    CompositionLocalProvider(LocalSpotlightPalette provides palette, LocalContentColor provides palette.textPrimary) {
        MaterialTheme(
            colorScheme = scheme,
            typography = SpotlightTypography,
            content = content,
        )
    }
}
