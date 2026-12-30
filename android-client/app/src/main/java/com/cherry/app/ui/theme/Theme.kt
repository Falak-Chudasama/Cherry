package com.cherry.app.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.cherry.app.domain.Tier

@Immutable
data class TierPageTint(
    val pageBg: Color,
    val surface: Color,
    val well: Color,
    val rim: Color,
)

fun tierPageTint(tier: Tier, isDark: Boolean): TierPageTint = if (isDark) {
    when (tier) {
        Tier.PSYCHO -> TierPageTint(
            pageBg = lerp(DarkCanvas, tier.darkColor, 0.08f),
            surface = lerp(DarkSurface, tier.darkColor, 0.10f),
            well = lerp(DarkSurfaceSubtle, tier.darkColor, 0.055f),
            rim = tier.darkColor.copy(alpha = 0.18f),
        )
        Tier.VIOLENT -> TierPageTint(
            pageBg = lerp(DarkCanvas, tier.darkColor, 0.06f),
            surface = lerp(DarkSurface, tier.darkColor, 0.085f),
            well = lerp(DarkSurfaceSubtle, tier.darkColor, 0.045f),
            rim = tier.darkColor.copy(alpha = 0.18f),
        )
        Tier.HARDENED -> TierPageTint(
            pageBg = lerp(DarkCanvas, tier.darkColor, 0.045f),
            surface = lerp(DarkSurface, tier.darkColor, 0.07f),
            well = lerp(DarkSurfaceSubtle, tier.darkColor, 0.035f),
            rim = tier.darkColor.copy(alpha = 0.16f),
        )
        Tier.PROFESSIONAL -> TierPageTint(
            pageBg = lerp(DarkCanvas, tier.darkColor, 0.04f),
            surface = lerp(DarkSurface, tier.darkColor, 0.065f),
            well = lerp(DarkSurfaceSubtle, tier.darkColor, 0.032f),
            rim = tier.darkColor.copy(alpha = 0.16f),
        )
    }
} else {
    when (tier) {
        Tier.PSYCHO -> TierPageTint(
            pageBg = lerp(Color.White, tier.darkColor, 0.08f),
            surface = Color.White,
            well = lerp(LightSurfaceSubtle, tier.darkColor, 0.05f),
            rim = tier.darkColor.copy(alpha = 0.14f),
        )
        Tier.VIOLENT -> TierPageTint(
            pageBg = lerp(Color.White, tier.darkColor, 0.055f),
            surface = Color.White,
            well = lerp(LightSurfaceSubtle, tier.darkColor, 0.04f),
            rim = tier.darkColor.copy(alpha = 0.14f),
        )
        Tier.HARDENED -> TierPageTint(
            pageBg = lerp(Color.White, tier.darkColor, 0.07f),
            surface = Color.White,
            well = lerp(LightSurfaceSubtle, tier.darkColor, 0.05f),
            rim = tier.darkColor.copy(alpha = 0.16f),
        )
        Tier.PROFESSIONAL -> TierPageTint(
            pageBg = lerp(Color.White, tier.darkColor, 0.16f),
            surface = Color.White,
            well = lerp(LightSurfaceSubtle, tier.darkColor, 0.10f),
            rim = tier.lightTextColor.copy(alpha = 0.15f),
        )
    }
}

@Immutable
data class CherryPalette(
    val isDark: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceHover: Color,
    val inputBg: Color,
    val border: Color,
    val borderStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accentHover: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val pillBg: Color,
    val iconButtonBg: Color,
    val controlSurface: Color,
    val chipSelectedBg: Color,
    val selectedChipRing: Color,
    val cardRim: Color,
    val ambientShadow: Color,
    val spotShadow: Color,
    val positive: Color,
    val positiveSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val info: Color,
    val infoSoft: Color,
    val telemetryKeys: Color,
    val telemetryKeysBg: Color,
    val telemetryJp: Color,
    val telemetryJpBg: Color,
    val telemetryViolations: Color,
    val telemetryViolationsBg: Color,
    val telemetryViolationsActiveBg: Color,
    val tierMust: Color,
    val tierMustActiveText: Color,
    val tierMustTile: Color,
    val tierRoutine: Color,
    val tierRoutineTile: Color,
    val tierRoutineMuted: Color,
    val tierShould: Color,
    val tierShouldActiveText: Color,
    val tierShouldTile: Color,
    val statusInProgressText: Color,
    val statusInProgressBg: Color,
    val statusDoneText: Color,
    val statusDoneBg: Color,
    val notesBg: Color,
    val notesBorder: Color,
    val notesAccent: Color,
)

private val DarkPalette = CherryPalette(
    isDark = true,
    bg = DarkCanvas,
    surface = DarkSurface,
    surfaceElevated = DarkSurfaceHover,
    surfaceHover = DarkSurfaceHover,
    inputBg = DarkSurfaceSubtle,
    border = DarkDivider,
    borderStrong = DarkBorderStrong,
    textPrimary = DarkTextPrimary,
    textSecondary = DarkTextSecondary,
    textMuted = DarkTextMuted,
    accent = CherryRed,
    accentHover = CherryRedHoverDark,
    accentSoft = CherryAccentSoft,
    onAccent = DarkCanvas,
    pillBg = DarkSurfaceHover,
    iconButtonBg = DarkIconButtonBg,
    controlSurface = DarkControlSurface,
    chipSelectedBg = DarkChipSelectedBg,
    selectedChipRing = DarkSelectedChipRing,
    cardRim = DarkCardRim,
    ambientShadow = DarkAmbientShadow,
    spotShadow = DarkSpotShadow,
    positive = CherryPositive,
    positiveSoft = CherryPositiveSoft,
    warning = CherryAmber,
    warningSoft = CherryAmberSoft,
    info = CherryBlue,
    infoSoft = CherryBlueSoft,
    telemetryKeys = TelemetryKeysDark,
    telemetryKeysBg = TelemetryKeysBgDark,
    telemetryJp = TelemetryJpDark,
    telemetryJpBg = TelemetryJpBgDark,
    telemetryViolations = TelemetryViolationsDark,
    telemetryViolationsBg = TelemetryViolationsBgDark,
    telemetryViolationsActiveBg = TelemetryViolationsActiveBgDark,
    tierMust = TierMustDark,
    tierMustActiveText = TierMustActiveTextDark,
    tierMustTile = TierMustTileDark,
    tierRoutine = TierRoutineDark,
    tierRoutineTile = TierRoutineTileDark,
    tierRoutineMuted = TierRoutineMutedDark,
    tierShould = TierShouldDark,
    tierShouldActiveText = TierShouldDark,
    tierShouldTile = TierShouldTileDark,
    statusInProgressText = StatusInProgressTextDark,
    statusInProgressBg = StatusInProgressBgDark,
    statusDoneText = StatusDoneTextDark,
    statusDoneBg = StatusDoneBgDark,
    notesBg = NotesSurfaceDark,
    notesBorder = NotesBorderDark,
    notesAccent = NotesAccentDark,
)

private val LightPalette = CherryPalette(
    isDark = false,
    bg = LightCanvas,
    surface = LightSurface,
    surfaceElevated = LightSurfaceSubtle,
    surfaceHover = LightSurfaceHover,
    inputBg = LightSurfaceSubtle,
    border = LightDivider,
    borderStrong = LightBorderStrong,
    textPrimary = LightTextPrimary,
    textSecondary = LightTextSecondary,
    textMuted = LightTextMuted,
    accent = CherryRedDark,
    accentHover = CherryRedHoverLight,
    accentSoft = CherryAccentSoftLight,
    onAccent = Color.White,
    pillBg = LightSurfaceSubtle,
    iconButtonBg = LightIconButtonBg,
    controlSurface = LightControlSurface,
    chipSelectedBg = LightIconButtonBg,
    selectedChipRing = LightSelectedChipRing,
    cardRim = LightCardRim,
    ambientShadow = LightAmbientShadow,
    spotShadow = LightSpotShadow,
    positive = CherryPositiveLight,
    positiveSoft = CherryPositiveSoftLight,
    warning = CherryAmberLight,
    warningSoft = CherryAmberSoftLight,
    info = CherryBlueLight,
    infoSoft = CherryBlueSoftLight,
    telemetryKeys = TelemetryKeysLight,
    telemetryKeysBg = TelemetryKeysBgLight,
    telemetryJp = TelemetryJpLight,
    telemetryJpBg = TelemetryJpBgLight,
    telemetryViolations = TelemetryViolationsLight,
    telemetryViolationsBg = TelemetryViolationsBgLight,
    telemetryViolationsActiveBg = TelemetryViolationsActiveBgLight,
    tierMust = TierMustLight,
    tierMustActiveText = TierMustLight,
    tierMustTile = TierMustTileLight,
    tierRoutine = TierRoutineLight,
    tierRoutineTile = TierRoutineTileLight,
    tierRoutineMuted = TierRoutineMutedLight,
    tierShould = TierShouldLight,
    tierShouldActiveText = TierShouldLight,
    tierShouldTile = TierShouldTileLight,
    statusInProgressText = StatusInProgressTextLight,
    statusInProgressBg = StatusInProgressBgLight,
    statusDoneText = StatusDoneTextLight,
    statusDoneBg = StatusDoneBgLight,
    notesBg = NotesSurfaceLight,
    notesBorder = NotesBorderLight,
    notesAccent = NotesAccentLight,
)

val LocalCherryPalette = staticCompositionLocalOf { DarkPalette }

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
            primary = CherryRed,
            onPrimary = DarkCanvas,
            background = DarkCanvas,
            onBackground = DarkTextPrimary,
            surface = DarkSurface,
            onSurface = DarkTextPrimary,
            surfaceVariant = DarkSurfaceHover,
            onSurfaceVariant = DarkTextSecondary,
            outline = DarkBorderStrong,
            outlineVariant = DarkDivider,
        )
    } else {
        lightColorScheme(
            primary = CherryRedDark,
            onPrimary = Color.White,
            background = LightCanvas,
            onBackground = LightTextPrimary,
            surface = LightSurface,
            onSurface = LightTextPrimary,
            surfaceVariant = LightSurfaceSubtle,
            onSurfaceVariant = LightTextSecondary,
            outline = LightBorderStrong,
            outlineVariant = LightDivider,
        )
    }

    CompositionLocalProvider(LocalCherryPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CherryTypography,
            shapes = CherryShapes,
            content = content,
        )
    }
}
