package com.bloop.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.bloop.core.data.ThemeMode
import com.bloop.core.design.BloopColors
import com.bloop.core.design.R as DesignR

@OptIn(ExperimentalTextApi::class)
val FredokaFontFamily = FontFamily(
    Font(DesignR.font.fredoka_variable, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(550))),
    Font(DesignR.font.fredoka_variable, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(DesignR.font.fredoka_variable, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700)))
)

val MontserratFontFamily = FontFamily(
    Font(DesignR.font.montserrat_regular, FontWeight.Normal),
    Font(DesignR.font.montserrat_medium, FontWeight.Medium),
    Font(DesignR.font.montserrat_semibold, FontWeight.SemiBold),
    Font(DesignR.font.montserrat_bold, FontWeight.Bold),
    Font(DesignR.font.montserrat_extrabold, FontWeight.ExtraBold)
)

data class BloopPalette(
    val isDark: Boolean,
    val canvas: Color,
    val surface: Color,
    val elevated: Color,
    val inkPrimary: Color,
    val inkMuted: Color,
    val border: Color,
    val accentViolet: Color,
    val mint: Color,
    val sky: Color,
    val coral: Color,
    val amber: Color
)

private val DayPalette = BloopPalette(
    isDark = false,
    canvas = Color(BloopColors.DAY_BG_CANVAS),
    surface = Color(BloopColors.DAY_BG_SURFACE),
    elevated = Color(BloopColors.DAY_BG_ELEVATED),
    inkPrimary = Color(BloopColors.DAY_INK_PRIMARY),
    inkMuted = Color(BloopColors.DAY_INK_MUTED),
    border = Color(BloopColors.DAY_BORDER),
    accentViolet = Color(BloopColors.DAY_ACCENT_VIOLET),
    mint = Color(BloopColors.FOCUS_MINT),
    sky = Color(BloopColors.HYDRATE_SKY),
    coral = Color(BloopColors.ALERT_CORAL),
    amber = Color(BloopColors.GLOW_AMBER)
)

private val NightPalette = BloopPalette(
    isDark = true,
    canvas = Color(BloopColors.NIGHT_BG_CANVAS),
    surface = Color(BloopColors.NIGHT_BG_SURFACE),
    elevated = Color(BloopColors.NIGHT_BG_ELEVATED),
    inkPrimary = Color(BloopColors.NIGHT_INK_PRIMARY),
    inkMuted = Color(BloopColors.NIGHT_INK_MUTED),
    border = Color(BloopColors.NIGHT_BORDER),
    accentViolet = Color(BloopColors.NIGHT_ACCENT_VIOLET),
    mint = Color(0xFF4ADE80),
    sky = Color(BloopColors.HYDRATE_SKY_NIGHT),
    coral = Color(0xFFFF7676),
    amber = Color(0xFFFFD180)
)

val LocalBloopPalette = staticCompositionLocalOf { DayPalette }

val BloopTypography = Typography(
    headlineLarge = TextStyle(fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp),
    headlineMedium = TextStyle(fontFamily = FredokaFontFamily, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontFamily = FredokaFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = 24.sp),
    titleMedium = TextStyle(fontFamily = MontserratFontFamily, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = MontserratFontFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    bodyMedium = TextStyle(fontFamily = MontserratFontFamily, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = MontserratFontFamily, fontWeight = FontWeight.Bold, fontSize = 13.sp, lineHeight = 16.sp),
    labelMedium = TextStyle(fontFamily = MontserratFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 11.5.sp, lineHeight = 14.sp),
    labelSmall = TextStyle(fontFamily = MontserratFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 10.sp, lineHeight = 12.sp)
)

object BloopTheme {
    val palette: BloopPalette
        @Composable @ReadOnlyComposable get() = LocalBloopPalette.current
}

@Composable
fun BloopAppTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DAY -> false
        ThemeMode.NIGHT -> true
    }
    val palette = if (dark) NightPalette else DayPalette
    val scheme = if (dark) {
        darkColorScheme(
            primary = palette.accentViolet,
            background = palette.canvas,
            surface = palette.surface,
            surfaceVariant = palette.elevated,
            onPrimary = Color.White,
            onBackground = palette.inkPrimary,
            onSurface = palette.inkPrimary,
            onSurfaceVariant = palette.inkMuted,
            outline = palette.border
        )
    } else {
        lightColorScheme(
            primary = palette.accentViolet,
            background = palette.canvas,
            surface = palette.surface,
            surfaceVariant = palette.elevated,
            onPrimary = Color.White,
            onBackground = palette.inkPrimary,
            onSurface = palette.inkPrimary,
            onSurfaceVariant = palette.inkMuted,
            outline = palette.border
        )
    }
    CompositionLocalProvider(LocalBloopPalette provides palette) {
        val view = androidx.compose.ui.platform.LocalView.current
        if (!view.isInEditMode) {
            androidx.compose.runtime.SideEffect {
                val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
                val ctrl = androidx.core.view.WindowCompat.getInsetsController(window, view)
                ctrl.isAppearanceLightStatusBars = !dark
                ctrl.isAppearanceLightNavigationBars = !dark
            }
        }
        MaterialTheme(colorScheme = scheme, typography = BloopTypography, content = content)
    }
}
