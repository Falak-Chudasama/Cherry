package com.cherry.app.ui.theme

import androidx.compose.ui.graphics.Color

// Locked Brand Accent (vivid pure Cherry red — no dull maroon!)
val CherryRed = Color(0xFFFF5252)          // Core logo flesh & dark-mode accent
val CherryRedDark = Color(0xFFF03E3E)      // Vivid light-mode CTA & red accent (zero maroon!)
val CherryRedHoverLight = Color(0xFFE03131) // Light-mode accent hover
val CherryRedHoverDark = Color(0xFFFF7070) // Dark-mode accent hover / inline red
val CherryBlush = Color(0xFFFFCCCC)        // Logo pastel highlight
val CherryLeaf = Color(0xFF89D66D)         // Logo leaf green

// Backwards-compatible aliases
val CherryAccent = CherryRed
val CherryAccentSoft = Color(0x24FF5252)       // ~14% alpha dark-mode critical tint
val CherryAccentSoftLight = Color(0x1AFF5252)  // ~10% alpha light-mode critical tint

// Semantic Status Colors (vivid fresh green + bright yellow — zero muddy pine/brown)
val CherryPositive = Color(0xFF4ADE80)
val CherryPositiveSoft = Color(0x244ADE80)
val CherryPositiveLight = Color(0xFF22C55E)
val CherryPositiveSoftLight = Color(0x2422C55E)

val CherryAmber = Color(0xFFFACC15)
val CherryAmberSoft = Color(0x24FACC15)
val CherryAmberLight = Color(0xFFEAB308)
val CherryAmberSoftLight = Color(0x30FACC15)

val CherryBlue = Color(0xFF60A5FA)
val CherryBlueSoft = Color(0x1F60A5FA)
val CherryBlueLight = Color(0xFF2563EB)
val CherryBlueSoftLight = Color(0x1A2563EB)

// Accessible Tier Text (Light Mode — never use #D9A726 as light text)
val TierProfessionalLightText = Color(0xFF8A6200) // 5.49:1 on #FFFFFF, 5.11:1 on #F7F7F5
val TierSoldierLightText = Color(0xFFB24C05)      // 5.34:1 on #FFFFFF, 4.98:1 on #F7F7F5 (replaces #C2570C which is 4.20:1 on #F7F7F5)

// Telemetry Bar Accent Tokens (vivid, clear, non-dull — JP Log is true yellow!)
val TelemetryKeysLight = Color(0xFF059669)
val TelemetryKeysBgLight = Color(0x1810B981)
val TelemetryKeysDark = Color(0xFF34D399)
val TelemetryKeysBgDark = Color(0x2234D399)

val TelemetryJpLight = Color(0xFFCA8A04)          // Crisp golden-yellow, visible on white
val TelemetryJpBgLight = Color(0x24EAB308)        // Soft yellow tint well
val TelemetryJpDark = Color(0xFFFACC15)           // Bright yellow
val TelemetryJpBgDark = Color(0x24FACC15)         // Soft yellow tint well

val TelemetryViolationsLight = Color(0xFFE11D48)  // Vivid rose-red
val TelemetryViolationsBgLight = Color(0x16F43F5E)
val TelemetryViolationsActiveBgLight = Color(0x22F43F5E)
val TelemetryViolationsDark = Color(0xFFFB7185)
val TelemetryViolationsBgDark = Color(0x18FB7185)
val TelemetryViolationsActiveBgDark = Color(0x28FB7185)

// Task Tier Identification Tokens (Vivid Purple Routine / True Deep Red Must / Vivid Orange Should)
val TierMustLight = Color(0xFFDC2626)             // Pure deep crimson red (distinct from coral accent)
val TierMustDark = Color(0xFFFF2E2E)              // Electric true red (distinct from coral #FF5252)
val TierMustActiveTextDark = Color(0xFFFF4D4D)
val TierMustTileLight = Color(0xFFFEE2E2)
val TierMustTileDark = Color(0xFF3A1616)

val TierRoutineLight = Color(0xFF9333EA)          // Proper vivid purple
val TierRoutineDark = Color(0xFFC084FC)           // Bright purple
val TierRoutineTileLight = Color(0xFFF3E8FF)
val TierRoutineTileDark = Color(0xFF2B1D3B)
val TierRoutineMutedLight = Color(0xFFA855F7)
val TierRoutineMutedDark = Color(0xFFA78BFA)

val TierShouldLight = Color(0xFFF97316)           // Proper vivid orange
val TierShouldDark = Color(0xFFFB923C)            // Vivid orange
val TierShouldTileLight = Color(0xFFFFF1E6)
val TierShouldTileDark = Color(0xFF382214)

// Task Status Tag Tokens (Gray Not started / Bright Yellow In progress / Vivid Green Done)
val StatusInProgressTextLight = Color(0xFF171715) // Crisp charcoal ink on sunny yellow pill (zero brown!)
val StatusInProgressBgLight = Color(0x4DFACC15)   // ~30% bright yellow (#FACC15)
val StatusInProgressTextDark = Color(0xFFFACC15)  // Bright sunny yellow
val StatusInProgressBgDark = Color(0x29FACC15)    // ~16% yellow

val StatusDoneTextLight = Color(0xFF16A34A)       // Crisp vivid green
val StatusDoneBgLight = Color(0x2622C55E)         // ~15% vivid green (#22C55E)
val StatusDoneTextDark = Color(0xFF4ADE80)        // Electric green
val StatusDoneBgDark = Color(0x244ADE80)          // ~14% green

// Distinctive Pinned Notes Well (warm parchment/amber tint — calm, never distracting)
val NotesSurfaceLight = Color(0xFFFEF9EC)
val NotesBorderLight = Color(0xFFEADAB4)
val NotesAccentLight = Color(0xFFD97706)
val NotesSurfaceDark = Color(0xFF231F16)
val NotesBorderDark = Color(0xFF473B24)
val NotesAccentDark = Color(0xFFF59E0B)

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
