package com.cherry.app.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.cherry.app.R

val HostGrotesk = FontFamily(
    Font(R.font.host_grotesk_regular, FontWeight.Normal),
    Font(R.font.host_grotesk_medium, FontWeight.Medium),
    Font(R.font.host_grotesk_semibold, FontWeight.SemiBold),
    Font(R.font.host_grotesk_bold, FontWeight.Bold),
)

@OptIn(ExperimentalTextApi::class)
val Newsreader = FontFamily(
    Font(
        R.font.newsreader_variable,
        FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(400)),
    ),
    Font(
        R.font.newsreader_variable,
        FontWeight.Medium,
        variationSettings = FontVariation.Settings(FontVariation.weight(500)),
    ),
    Font(
        R.font.newsreader_variable,
        FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(600)),
    ),
    Font(
        R.font.newsreader_variable,
        FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(700)),
    ),
)

val CherryAccent = Color(0xFFFF5252)
val CherryAccentSoft = Color(0x22FF5252)
val CherryPositive = Color(0xFF4ADE80)
val CherryPositiveSoft = Color(0x1F4ADE80)
val CherryAmber = Color(0xFFF59E0B)
val CherryAmberSoft = Color(0x1FF59E0B)
val CherryBlue = Color(0xFF60A5FA)
val CherryBlueSoft = Color(0x1F60A5FA)

@Immutable
data class CherryPalette(
    val isDark: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val inputBg: Color,
    val border: Color,
    val borderStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accentSoft: Color,
    val pillBg: Color,
    val positive: Color,
    val positiveSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val info: Color,
    val infoSoft: Color,
)

private val DarkPalette = CherryPalette(
    isDark = true,
    bg = Color(0xFF141413),
    surface = Color(0xFF1C1C1A),
    surfaceElevated = Color(0xFF222220),
    inputBg = Color(0xFF141413),
    border = Color(0x14FFFFFF),
    borderStrong = Color(0x24FFFFFF),
    textPrimary = Color(0xFFF4F3EF),
    textSecondary = Color(0xFFB3B0A8),
    textMuted = Color(0xFF7B7870),
    accent = CherryAccent,
    accentSoft = CherryAccentSoft,
    pillBg = Color(0xFF262623),
    positive = CherryPositive,
    positiveSoft = CherryPositiveSoft,
    warning = CherryAmber,
    warningSoft = CherryAmberSoft,
    info = CherryBlue,
    infoSoft = CherryBlueSoft,
)

private val LightPalette = CherryPalette(
    isDark = false,
    bg = Color(0xFFF8F7F4),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFF2F1EC),
    inputBg = Color(0xFFF8F7F4),
    border = Color(0x14000000),
    borderStrong = Color(0x26000000),
    textPrimary = Color(0xFF181816),
    textSecondary = Color(0xFF55534D),
    textMuted = Color(0xFF8A877F),
    accent = Color(0xFFE53935),
    accentSoft = Color(0x1AE53935),
    pillBg = Color(0xFFEFECE6),
    positive = Color(0xFF16A34A),
    positiveSoft = Color(0x1A16A34A),
    warning = Color(0xFFD97706),
    warningSoft = Color(0x1AD97706),
    info = Color(0xFF2563EB),
    infoSoft = Color(0x1A2563EB),
)

val LocalCherryPalette = staticCompositionLocalOf { DarkPalette }

private val CherryTypography = Typography(
    displaySmall = TextStyle(fontFamily = Newsreader, fontWeight = FontWeight.Medium, fontSize = 28.sp, lineHeight = 32.sp),
    headlineSmall = TextStyle(fontFamily = Newsreader, fontWeight = FontWeight.Medium, fontSize = 22.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontFamily = HostGrotesk, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp),
    titleMedium = TextStyle(fontFamily = HostGrotesk, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 21.sp),
    titleSmall = TextStyle(fontFamily = HostGrotesk, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
    bodyLarge = TextStyle(fontFamily = HostGrotesk, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFamily = HostGrotesk, fontWeight = FontWeight.Normal, fontSize = 13.5.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontFamily = HostGrotesk, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = HostGrotesk, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 16.sp),
    labelMedium = TextStyle(fontFamily = HostGrotesk, fontWeight = FontWeight.Medium, fontSize = 11.5.sp, lineHeight = 14.sp),
    labelSmall = TextStyle(fontFamily = HostGrotesk, fontWeight = FontWeight.Medium, fontSize = 10.5.sp, lineHeight = 13.sp),
)

@Composable
fun CherryTheme(
    darkTheme: Boolean = true,
    updateSystemBars: Boolean = true,
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) DarkPalette else LightPalette
    if (updateSystemBars) {
        val view = LocalView.current
        if (!view.isInEditMode) {
            SideEffect {
                val window = (view.context as? Activity)?.window ?: return@SideEffect
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }
    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = Color.White,
            background = palette.bg,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.borderStrong,
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = Color.White,
            background = palette.bg,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceElevated,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.borderStrong,
        )
    }

    CompositionLocalProvider(LocalCherryPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CherryTypography,
            content = content,
        )
    }
}
