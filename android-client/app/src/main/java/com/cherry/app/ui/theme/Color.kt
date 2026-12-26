package com.cherry.app.ui.theme

import androidx.compose.ui.graphics.Color

// Locked Brand Accent (from cherry-icon.svg / ic_cherry_logo.xml)
val CherryRed = Color(0xFFFF5252)          // Core logo flesh & dark-mode accent
val CherryRedDark = Color(0xFFCB2328)      // Light-mode AA text & white-text CTA fill (5.51:1)
val CherryRedHoverLight = Color(0xFFB81F23) // Light-mode accent hover
val CherryRedHoverDark = Color(0xFFFF7070) // Dark-mode accent hover / inline red (6.48:1)
val CherryBlush = Color(0xFFFFCCCC)        // Logo pastel highlight
val CherryLeaf = Color(0xFF89D66D)         // Logo leaf green

// Backwards-compatible aliases
val CherryAccent = CherryRed
val CherryAccentSoft = Color(0x24FF5252)       // ~14% alpha dark-mode critical tint
val CherryAccentSoftLight = Color(0x1AFF5252)  // ~10% alpha light-mode critical tint

// Semantic Status Colors
val CherryPositive = Color(0xFF4ADE80)
val CherryPositiveSoft = Color(0x1F4ADE80)
val CherryPositiveLight = Color(0xFF15803D)
val CherryPositiveSoftLight = Color(0x1A15803D)

val CherryAmber = Color(0xFFF59E0B)
val CherryAmberSoft = Color(0x1FF59E0B)
val CherryAmberLight = Color(0xFFB45309)
val CherryAmberSoftLight = Color(0x1AB45309)

val CherryBlue = Color(0xFF60A5FA)
val CherryBlueSoft = Color(0x1F60A5FA)
val CherryBlueLight = Color(0xFF2563EB)
val CherryBlueSoftLight = Color(0x1A2563EB)

// Accessible Tier Text (Light Mode — never use #D9A726 as light text)
val TierProfessionalLightText = Color(0xFF8A6200) // 5.49:1 on #FFFFFF, 5.11:1 on #F7F7F5
val TierSoldierLightText = Color(0xFFB24C05)      // 5.34:1 on #FFFFFF, 4.98:1 on #F7F7F5 (replaces #C2570C which is 4.20:1 on #F7F7F5)

// Telemetry Bar Accent Tokens (explicit Today/Day override — WCAG AA)
val TelemetryKeysLight = Color(0xFF047857)        // 5.48:1 on #FFFFFF
val TelemetryKeysBgLight = Color(0x14047857)      // Soft green tint well (~8%)
val TelemetryKeysDark = Color(0xFF34D399)         // 8.88:1 on #1C1C1A
val TelemetryKeysBgDark = Color(0x1F34D399)       // Soft green tint well (~12%)

val TelemetryJpLight = Color(0xFFB45309)          // 5.02:1 on #FFFFFF
val TelemetryJpBgLight = Color(0x14B45309)        // Soft amber tint well (~8%)
val TelemetryJpDark = Color(0xFFFBBF24)           // 10.22:1 on #1C1C1A
val TelemetryJpBgDark = Color(0x1FFBBF24)         // Soft amber tint well (~12%)

val TelemetryViolationsLight = Color(0xFFBE123C)  // 6.29:1 on #FFFFFF
val TelemetryViolationsBgLight = Color(0x12BE123C) // Soft rose tint at 0 (~7%)
val TelemetryViolationsActiveBgLight = Color(0x1ABE123C) // Bolder fill when > 0 (~10%)
val TelemetryViolationsDark = Color(0xFFFB7185)   // 6.34:1 on #1C1C1A
val TelemetryViolationsBgDark = Color(0x14FB7185) // Soft rose tint at 0 (~8%)
val TelemetryViolationsActiveBgDark = Color(0x24FB7185) // Bolder fill when > 0 (~14%)

// Task Tier Identification Tokens (narrow override for All task list rings/labels/chips)
val TierMustLight = Color(0xFFCB2328)             // 5.51:1 on #FFFFFF, 4.70:1 on 10% red
val TierMustDark = Color(0xFFFF5252)              // 5.46:1 on #1C1C1A
val TierMustActiveTextDark = Color(0xFFFF6B6B)    // >= 4.7:1 on soft red active chip (dark)
val TierMustTileLight = Color(0xFFFEEBEC)         // Blush pastel tile (light)
val TierMustTileDark = Color(0xFF3A1B1E)          // Blush tile (dark)

val TierRoutineLight = Color(0xFF1D4ED8)          // 6.70:1 on #FFFFFF, 5.72:1 on 10% blue
val TierRoutineDark = Color(0xFF60A5FA)           // 6.86:1 on #1C1C1A, 5.34:1 on 14% blue
val TierRoutineTileLight = Color(0xFFEAF2FE)      // Sky pastel tile (light)
val TierRoutineTileDark = Color(0xFF17253B)       // Sky tile (dark)
val TierRoutineMutedLight = Color(0xFF3F69DE)     // 4.90:1 on #FFFFFF (Done Routine label)
val TierRoutineMutedDark = Color(0xFF528ACD)      // 4.78:1 on #1C1C1A (Done Routine label)

val TierShouldLight = Color(0xFF15803D)           // 5.02:1 on #FFFFFF, 4.55:1 on #EAF7EE
val TierShouldDark = Color(0xFF4ADE80)            // 10.00:1 on #1C1C1A, 8.38:1 on #142E1D
val TierShouldTileLight = Color(0xFFEAF7EE)       // Sage pastel tile (light)
val TierShouldTileDark = Color(0xFF142E1D)        // Sage tile (dark)

// Task Status Tag Tokens (In progress / Done badges in All view)
val StatusInProgressTextLight = Color(0xFF92400E) // 6.00:1 on 12% amber over #FFFFFF
val StatusInProgressBgLight = Color(0x1FB45309)   // ~12% alpha of #B45309
val StatusInProgressTextDark = Color(0xFFFBBF24)  // 8.45:1 on 12% amber over #1C1C1A
val StatusInProgressBgDark = Color(0x1FF59E0B)    // ~12% alpha of #F59E0B

val StatusDoneTextLight = Color(0xFF166534)       // 6.23:1 on 10% green over #FFFFFF (#15803D was 4.38:1)
val StatusDoneBgLight = Color(0x1A15803D)         // 10% alpha of #15803D
val StatusDoneTextDark = Color(0xFF4ADE80)        // 8.19:1 on 10% green over #1C1C1A
val StatusDoneBgDark = Color(0x1A4ADE80)          // 10% alpha of #4ADE80

// Light Neutral Surface & Ink System (Airbnb Open Canvas + Elevation)
val LightCanvas = Color(0xFFFFFFFF)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceSubtle = Color(0xFFF7F7F7)        // Recessed wells (Notes)
val LightIconButtonBg = Color(0xFFF2F2F2)         // 40dp circular header buttons & selected chip fill
val LightControlSurface = Color(0xFFFFFFFF)       // Floating inactive pills
val LightSurfaceHover = Color(0xFFEEEEEE)
val LightSurfaceActive = Color(0xFFE7E7E7)
val LightDivider = Color(0x0F000000)              // rgba(0,0,0,0.06) inset dividers
val LightCardRim = Color(0x0A000000)              // rgba(0,0,0,0.04) optional 0.5dp rim
val LightSelectedChipRing = Color(0xFF222222)     // 1.5dp ring on selected floating chip
val LightAmbientShadow = Color(0x12000000)        // ~7% black ambient shadow
val LightSpotShadow = Color(0x17000000)           // ~9% black spot shadow
val LightBorderStrong = Color(0x24171715)         // 14% alpha interactive edge
val LightTextPrimary = Color(0xFF171715)          // 17.95:1 on #FFFFFF
val LightTextSecondary = Color(0xFF55534D)        // 7.69:1 on #FFFFFF
val LightTextMuted = Color(0xFF6D6A63)            // 5.40:1 on #FFFFFF, 5.04:1 on #F7F7F7

// Dark Neutral Surface & Ink System
val DarkCanvas = Color(0xFF121211)
val DarkSurface = Color(0xFF1C1C1A)               // Elevated card surface
val DarkSurfaceSubtle = Color(0xFF181816)         // Recessed wells (Notes)
val DarkIconButtonBg = Color(0xFF262624)          // 40dp circular header buttons & floating controls
val DarkControlSurface = Color(0xFF262624)
val DarkChipSelectedBg = Color(0xFF2A2A26)
val DarkSurfaceHover = Color(0xFF232320)
val DarkSurfaceActive = Color(0xFF2A2A26)
val DarkDivider = Color(0x0FFFFFFF)               // rgba(255,255,255,0.06) inset dividers
val DarkCardRim = Color(0x0FFFFFFF)               // rgba(255,255,255,0.06) 1dp dark edge rim
val DarkSelectedChipRing = Color(0xFFF4F3EF)      // 1.5dp ring on selected floating chip
val DarkAmbientShadow = Color(0x40000000)
val DarkSpotShadow = Color(0x4D000000)
val DarkBorderStrong = Color(0x26F4F3EF)          // 15% alpha interactive edge
val DarkTextPrimary = Color(0xFFF4F3EF)           // 16.88:1 canvas / 15.40:1 card
val DarkTextSecondary = Color(0xFFB3B0A8)         // 8.65:1 canvas / 7.90:1 card
val DarkTextMuted = Color(0xFF8C8980)             // 5.36:1 canvas / 4.90:1 card
