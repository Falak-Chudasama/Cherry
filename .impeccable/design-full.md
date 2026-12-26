# Cherry — Design System & Brand Lock (`DESIGN.md`)

> **Status:** Active design specification (Airbnb Open Canvas + Elevation update applied across Android `TodayScreen.kt` baseline; remaining screens adopt incrementally).  
> **Scope:** Unified across Web (`client/` — React + Vite + Tailwind CSS) and Android (`android-client/` — Jetpack Compose + Material 3).  
> **Aesthetic:** Open-canvas tactile minimalism (Airbnb gold standard) — pure `#FFFFFF` light canvas with soft diffused ambient elevation, recessed `#F7F7F7` / `#F2F2F2` neutral wells, whisper-soft hairline dividers, high-legibility typography, and disciplined cherry-red accents plus narrowly scoped pastel tier tiles.

---

### 1. Locked Brand Assets (Do Not Change)

These assets were extracted directly from the repository and are frozen for all future UI work.

#### 1.1 Logo Asset Paths

| Platform | Asset | Path | Notes |
| --- | --- | --- | --- |
| Web (favicon / fallback) | Cherry vector icon | `client/public/cherry-icon.svg` | `67×83` viewBox; primary icon |
| Web (navbar mark) | Cherry vector icon | `client/public/icons/cherry-icon.svg` | Identical SVG copy used in `Header.tsx` |
| Android (launcher SVG source) | Cherry icon source | `android-client/cherry-icon.svg` | Identical `67×83` SVG |
| Android (app icon SVG source) | Adaptive rounded icon | `android-client/cherry-app-icon.svg` | `100×100`, `rx="25"`, bg `#FFD3D3` |
| Android (vector drawable) | In-app logo | `android-client/app/src/main/res/drawable/ic_cherry_logo.xml` | Exact vector mirror of `cherry-icon.svg` |
| Android (adaptive launcher fg) | Launcher foreground | `android-client/app/src/main/res/drawable/ic_launcher_fg.xml` | Centered at `0.61×` scale |
| Android (adaptive launcher bg) | Launcher background | `android-client/app/src/main/res/drawable/ic_launcher_bg.xml` | Solid `#FFD2D2` |
| Android (raster logo) | Bitmap fallback | `android-client/app/src/main/res/drawable-nodpi/cherry_logo.png` | Used where vector isn't applicable |

*Non-logo brand illustrations locked in repo (do not alter or recolor):*  
- Tier PNGs: `client/public/icons/{professional,soldier,reckless,rogue}.png`, `client/public/profile-icons/{professional,soldier,reckless,rogue}.png`, and `android-client/app/src/main/res/drawable-nodpi/tier_{professional,soldier,reckless,rogue}.png`  
- Tier GIFs: `client/public/gifs/{professional,soldier,reckless,rogue}-gif.gif` and `android-client/app/src/main/res/raw/gif_{professional,soldier,reckless,rogue}.gif`

#### 1.2 Exact Font Family Names & Weights

| Role | Exact Family Name | Web Font Files & Weights | Android Font Files & Weights | Usage Rule |
| --- | --- | --- | --- | --- |
| **UI / Body (Primary)** | `Host Grotesk` | `client/public/fonts/Host_Grotesk/HostGrotesk-VariableFont_wght.ttf` (plus Italic variable & static TTFs; `300–800`) | `res/font/host_grotesk_{regular,medium,semibold,bold}.ttf` (`400`, `500`, `600`, `700`) | Default for all UI chrome, lists, cards, forms, buttons, metrics, tabs, labels, metadata |
| **Display Header (Locked Exception)** | `Newsreader` | `client/public/fonts/Newsreader/Newsreader-VariableFont_opsz,wght.ttf` (plus Italic variable; `200–800`) | `android-client/app/src/main/res/font/newsreader_variable.ttf` (variable `FontVariation.weight`: `400`, `500`, `600`, `700`) | **Strictly reserved** for top-level page `<h1>` titles, the navbar `"Cherry"` wordmark, and the Profile hero tier heading |
| *Unused / Deprecated* | `Unbounded` | `client/public/fonts/Unbounded/Unbounded-VariableFont_wght.ttf` (`200–900`) | Not bundled | Declared in `index.css` & `tailwind.config.ts` (`font-brand`) but **zero usages** in JSX or Android. Do **not** introduce into UI. |

> **Locked weight subset (cross-platform parity):** Use only `400` (Regular), `500` (Medium), `600` (SemiBold), and `700` (Bold). Avoid `300` Light and `800` ExtraBold since Android does not bundle them.

#### 1.3 Brand Colors Extracted from Logo & Theme

Pulled directly from `cherry-icon.svg` / `ic_cherry_logo.xml` and existing theme configs:

| Token | Hex | Source | Role |
| --- | --- | --- | --- |
| **Primary Cherry Red** | `#FF5252` | Logo flesh path, `tailwind.config.ts` (`cherry.flesh`), `android-client/app/src/main/java/com/cherry/app/ui/theme/Color.kt` (`CherryRed` / `CherryAccent`) | Locked core brand accent |
| Hover / Pressed Mid | `#E03E3E` | `tailwind.config.ts` (`cherry.600`) | Hover state for solid cherry fills |
| Pressed / Accessible Light Red | `#CB2328` | `tailwind.config.ts` (`cherry.700`) | WCAG AA text/fill variant on light surfaces (`5.51:1` white-on-red; `5.14:1` on canvas) |
| Soft Coral Hover (Dark) | `#FF7070` | `tailwind.config.ts` (`cherry.400`) | Dark-mode focus ring & hover (`6.48:1` on `#1A1A18`) |
| Cherry Blush Highlight | `#FFCCCC` | Logo highlight path, `tailwind.config.ts` (`cherry.blush`) | Logo tint & dark-mode text selection highlight only |
| Leaf Green | `#89D66D` | Logo leaf path, `tailwind.config.ts` (`cherry.leaf`) | Brand illustration color (do not scatter across UI) |

*Note on existing drift to reconcile during refactor:*  
Android `LightPalette.accent` currently uses `#E53935` (`4.23:1` white-on-red, fails AA for small button text). Standardize Light-mode high-contrast red text and button-fill-with-white-text to `#CB2328` (`5.51:1`), and keep `#FF5252` as the canonical logo/indicator/dark-mode accent (`5.46:1` on `#1A1A18`).

#### 1.4 Sparing Accent Color Policy (Strict)

Cherry red (`#FF5252` / `#CB2328`) is a **signal color**, never wallpaper. Aim for `< 5%` of any screen's surface area.

**Allowed uses ONLY:**
1. **Primary CTA button** — one per view (e.g., `"New task"`, `"Save"`, primary submit action).
2. **Active tab / active filter indicator** — e.g., active nav pill or active `"Today"` day marker.
3. **Critical overdue or destructive states** — overdue reminder alert, JP limit exceeded, delete/discard confirmation, violation warning text, keyboard focus ring.

**Explicitly forbidden uses:**
- Normal/neutral badges, routine category icons, header utility icons (ALL top-bar utility icons — gear and sun/moon — on both Web and Android must use neutral `textSecondary`, never `cherry-flesh` or `p.accent`), decorative borders on resting cards, or pin/bullet icons on neutral panels.
- Highlighting non-critical `"In progress"` status rows or active drag targets with cherry tint (use neutral elevated surface + `border-strong` for drag, and muted semantic status color for in-progress).
- Multi-color rainbow filter strips (active filter pill uses cherry red or high-contrast neutral ink; inactive pills stay strictly neutral).

---

## Colors

### 2. Neutral Surface & Contrast System

Replaces the current boxy `#E5E5E3` / `#2C2C29` opaque wireframe borders and harsh `#FFFFFF`-on-`#FAFAFA` / rainbow pill cards with a calm, warm-neutral SaaS palette. Every text/surface pair below is mathematically verified to meet or exceed **WCAG AA (`>= 4.5:1`)** for normal text.

#### 2.1 Light Mode Tokens (Airbnb Open Canvas)

| Semantic Token | Value | Purpose | Contrast vs Canvas / Surface |
| --- | --- | --- | --- |
| `canvas` | `#FFFFFF` | Open app window / page background | — |
| `surface` | `#FFFFFF` | Elevated cards, telemetry bar, inactive floating pills (soft diffused shadow) | Ambient shadow `6–9%` black + optional `0.5dp` `rgba(0,0,0,0.04)` rim |
| `surfaceSubtle` | `#F7F7F7` | Recessed wells (`Notes` block, table headers) — zero border | — |
| `iconButtonBg` / `chipSelected` | `#F2F2F2` | `40dp` circular top-bar buttons & selected floating filter chip fill | — |
| `surfaceHover` | `#EEEEEE` | Row/control hover & pressed neutral state | — |
| `surfaceActive` | `#E7E7E7` | Active/selected neutral item background | — |
| `divider` | `rgba(0, 0, 0, 0.06)` (`#0F000000`) | Faint inset row divider & telemetry hairlines | Non-text subtle separation |
| `cardRim` | `rgba(0, 0, 0, 0.04)` (`#0A000000`) | Optional `0.5dp` whisper edge rim on white-on-white elevated cards | Non-text ambient edge |
| `selectedChipRing` | `#222222` | Crisp `1.5dp` ring on active floating filter chip | High-contrast active selection |
| `borderStrong` | `rgba(23, 23, 21, 0.14)` (`#24171715`) | Focused/hovered input border, modal outline | Non-text interactive edge |
| `textPrimary` | `#171715` | Titles, body copy, task names, primary values | `17.95:1` on `#FFFFFF` |
| `textSecondary` | `#55534D` | Subtitles, section headers, secondary metadata | `7.69:1` on `#FFFFFF` |
| `textMuted` | `#6D6A63` | Captions, placeholders, timestamps, disabled labels | `5.40:1` on `#FFFFFF` / `5.04:1` on `#F7F7F7` |
| `accent` | `#FF5252` | Logo mark, active indicator dot, today marker (non-text / large UI) | `3.19:1` vs white (use `#CB2328` for small text) |
| `accentText` | `#CB2328` | Accessible red text, links, overdue labels, white-text CTA fill | `5.51:1` on `#FFFFFF` |
| `accentSoft` | `rgba(255, 82, 82, 0.10)` | Rare soft tint for critical overdue / destructive pill only | — |
| `onAccent` | `#FFFFFF` | Text on `#CB2328` primary CTA (`5.51:1`) | `5.51:1` on `#CB2328` |

#### 2.2 Dark Mode Tokens

| Semantic Token | Value | Purpose | Contrast vs Canvas / Surface |
| --- | --- | --- | --- |
| `canvas` | `#121211` | App window / page background (deep warm charcoal) | — |
| `surface` | `#1C1C1A` | Primary elevated card container (with `1dp` `cardRim`) | Subtle tonal lift vs `#121211` |
| `surfaceSubtle` | `#181816` | Recessed wells (`Notes` block, table headers) — zero border | — |
| `controlSurface` / `iconButtonBg` | `#262624` | Floating controls, `40dp` circular top-bar buttons | Tonal lift above `#1C1C1A` |
| `chipSelected` | `#2A2A26` | Selected floating filter chip fill (paired with `#F4F3EF` `1.5dp` ring) | — |
| `surfaceHover` | `#232320` | Row/control hover & active surface lift | — |
| `surfaceActive` | `#2A2A26` | Selected neutral item background | — |
| `divider` | `rgba(255, 255, 255, 0.06)` (`#0FFFFFFF`) | Faint inset row divider & telemetry hairlines | Non-text subtle separation |
| `cardRim` | `rgba(255, 255, 255, 0.06)` (`#0FFFFFFF`) | Faint `1dp` edge rim on dark elevated cards | Non-text ambient edge |
| `selectedChipRing` | `#F4F3EF` | Crisp `1.5dp` ring on active floating filter chip | High-contrast active selection |
| `borderStrong` | `rgba(244, 243, 239, 0.15)` (`#26F4F3EF`) | Focused/hovered input border, modal outline | Non-text interactive edge |
| `textPrimary` | `#F4F3EF` | Titles, body copy, task names, primary values | `16.88:1` canvas / `15.40:1` `#1C1C1A` |
| `textSecondary` | `#B3B0A8` | Subtitles, section headers, secondary metadata | `8.65:1` canvas / `7.90:1` `#1C1C1A` |
| `textMuted` | `#8C8980` | Captions, placeholders, timestamps, disabled labels | `5.36:1` canvas / `4.90:1` `#1C1C1A` |
| `accent` | `#FF5252` | Primary cherry accent, active indicators, critical alerts | `5.87:1` canvas / `5.36:1` `#1C1C1A` |
| `accentText` | `#FF7070` | High-legibility red text in dark mode (hover / inline links) | `6.48:1` surface |
| `accentSoft` | `rgba(255, 82, 82, 0.14)` | Rare soft tint for critical overdue / destructive pill only | — |
| `onAccent` | `#121211` (on `#FF5252`) or `#FFFFFF` (on `#CB2328`) | Ensures `>= 5.5:1` button label contrast on dark mode CTAs | `5.87:1` / `5.51:1` |

#### 2.2.1 Explicit Overrides: `Today` / `Day` Telemetry, Filter Chips & Simplified Task Card

Saved explicit overrides — future `/impeccable` passes **must preserve** these rules and never revert them to monochrome or grouped boxes:
- **No day-ending timer on `Today`:** Do **not** show `closes 23:00`, `Xh Ym left`, or a day-progress bar under the date subtitle. Keep the subtitle strictly as `<Quarter> · Day <N>` (e.g., `Quarter 4 · Day 5`).
- **Color-coded accessible Telemetry bar (WCAG AA):**
  - `Quarter keys` → Emerald `#047857` light (`5.48:1`) / `#34D399` dark (`8.88:1`), soft green icon well
  - `JP Log` → Amber `#B45309` light (`5.02:1`) / `#FBBF24` dark (`10.22:1`), amber progress fill (turns red `#CB2328` / `#FF5252` only if over cap)
  - `Violations` → Rose `#BE123C` light (`6.29:1`) / `#FB7185` dark (`6.34:1`), soft tint at `0`, bolder fill if `> 0`
- **Color-coded floating filter chips (`rounded-full`):**
  - `All`: neutral charcoal active (`#222222` light / `#F4F3EF` dark), neutral elevated white/dark inactive
  - `Routine`: Blue `#1D4ED8` light / `#60A5FA` dark (dot + blue text inactive; soft blue fill + blue border active)
  - `Must`: Cherry/Red `#CB2328` light / `#FF5252` dark
  - `Should`: Green `#15803D` light (`#166534` active text on `10%` fill for `6.23:1`) / `#4ADE80` dark
- **Simplified single task card (no double-signaling):**
  - Flatten tasks into **one** soft-shadow `20dp` card sorted `In progress → Not started → Done` separated by faint inset hairline dividers (`rgba(0,0,0,0.06)` light / `rgba(255,255,255,0.06)` dark). Do **not** render `In progress N` / `Not started N` / `Done N` group headers.
  - Use a clean, bare `20–22dp` round checkbox (no pastel square tile behind it) centered inside a `48dp` invisible touch target, with tier-colored border ring (`Blue` Routine, `Red` Must, `Green` Should / lock icon on locked `Should Do` rows).
  - Open rows: crisp title, quiet tier text in matching color + `Due today` / `2/4`, and trailing `• In progress` amber pill (`#92400E` on `rgba(180,83,9,0.12)` light / `#FBBF24` on `rgba(245,158,11,0.12)` dark) ONLY on `In progress` rows.
  - `Done` rows: fade the whole row (`0.60f`), clean green check circle + muted green `✓ Done` pill (`#166534` on `rgba(21,128,61,0.10)` light / `#4ADE80` on `rgba(74,222,128,0.10)` dark), and keep the tier word subtly muted (`textMuted` — no clashing blue box/text).

#### 2.3 Fixes for Current Repo Contrast Issues

- **Android Light `textMuted`**: currently `#8A877F` (`3.35:1` on `#F8F7F4` — **fails AA**). Replace with `#6D6A63` (`5.03:1`).
- **Android Dark `textMuted`**: currently `#7B7870` (`3.87:1` on `#1C1C1A` — **fails AA**). Replace with `#8C8980` (`4.98:1`).
- **Web `stone-400` captions/placeholders**: lighten/darken to `#6D6A63` (light) / `#8C8980` (dark) to guarantee `>= 4.5:1`.
- **White text on `#FF5252` buttons**: currently `3.19:1` (**fails AA** for small 12–13px button text). Switch solid primary button fill with white text to `#CB2328` (`5.51:1`), or `#FF5252` fill with `#121211` ink (`5.87:1`).

#### 2.4 Semantic & Tier Accent Reference (Locked, Non-Decorational)

Only used for data visualization (heatmap/chart), compact status dots (`6px`), or tier identity rings/avatars — never as full card fills or thick tinted borders.

- **Positive / Done**: Light `#15803D` / Dark `#4ADE80` (soft `10–12%` alpha only for done checkbox)
- **Warning / JP Near Limit**: Light `#B45309` / Dark `#F59E0B`
- **Critical / Overdue / Destructive**: Light `#CB2328` / Dark `#FF5252`
- **Tier Colors (Locked in `RatingConstants.kt` & `Header.tsx`)**:
  - `Professional`: Dark `#FFE7AE` · Light text `#8A6200` (WCAG AA `5.49:1` on `#FFFFFF`, `5.11:1` on `#F7F7F5` — never use `#D9A726` as light-mode text, which is only `2.21:1`)
  - `Soldier`: Dark `#FFAF5D` · Light text `#C2570C`
  - `Reckless`: Dark `#A662D4` · Light text `#7E22CE`
  - `Rogue`: Dark `#79788D` · Light text `#4A495C`

---

## Typography

### 3. Typography Hierarchy & Scale

#### 3.1 Family Mixing Rule

- **Default:** `Host Grotesk` everywhere (`html`, `body`, navigation links, buttons, section headers, cards, task rows, badges, modals, tables, numeric counters with `tabular-nums`).
- **Locked Display Exception:** `Newsreader` is allowed **only** on:
  1. Top-level page `<h1>` title (`DayPage`, `QuarterPage`, `SeasonPage`, `ProfilePage`, `TodayScreen`, `QuarterScreen`, `RemindersScreen`, `ProfileScreen`)
  2. Top navbar `"Cherry"` wordmark (`Header.tsx` & Android top bar)
  3. Profile hero tier heading (`ProfilePage`, `ProfileScreen`)
- **Eliminate all other serif/sans mixes:** Remove `font-display` (`Newsreader`) from toast callouts (`TemperamentHud.tsx`), modal sub-headers (`MorningSettlementCard` `"Overnight update"`), and inline pill badges (`ProfilePage.tsx` line 321). Remove unused `Unbounded` (`font-brand`).
- **Numbers:** Always apply `font-variant-numeric: tabular-nums` (Web) / `fontFeatureSettings = "tnum"` (Android) on dates, counts, percentages, JP totals, timers, and deltas.

#### 3.2 Canonical Type Scale

| Token / Role | Family | Size (Web / Android) | Weight | Line Height | Letter Spacing |
| --- | --- | --- | --- | --- | --- |
| **Page Title** (`h1`) | `Newsreader` | `30px` (`1.875rem`) / `28sp` (mobile `26sp`) | `600` (SemiBold) | `1.15` (`34px` / `32sp`) | `-0.025em` |
| **Brand Wordmark** | `Newsreader` | `17px` / `17sp` (keep Android `"Cherry"` wordmark locked at `17.sp`) | `600` (SemiBold) | `1.0` | `-0.02em` |
| **Section Header** (`h2`/`h3`) | `Host Grotesk` | `15px` (`0.9375rem`) / `15sp` | `600` (SemiBold) | `1.35` (`20px` / `20sp`) | `-0.015em` |
| **Card / Row Title** | `Host Grotesk` | `14px` (`0.875rem`) / `14sp` | `500` (Medium) | `1.4` (`20px` / `20sp`) | `-0.01em` |
| **Body** | `Host Grotesk` | `13.5px` (`0.84375rem`) / `13.5sp` | `400` (Regular) | `1.5` (`20px` / `20sp`) | `-0.005em` |
| **Button Label** | `Host Grotesk` | `13px` (`0.8125rem`) / `13sp` | `500` (Medium) | `1.0` (`13px` / `13sp`) | `0em` |
| **Metadata / Caption** | `Host Grotesk` | `12px` (`0.75rem`) / `12sp` | `400–500` | `1.35` (`16px` / `16sp`) | `0em` |
| **Micro Label / Badge** | `Host Grotesk` | `11px` (`0.6875rem`) / `11sp` | `500` (Medium) | `1.2` (`13px` / `13sp`) | `+0.01em` |

*Do not use sizes below `11px` / `11sp` (eliminate `text-3xs` `10px` and `10.5sp` micro-text).*

---

### 4. Spacing, Radius & Elevation Rules

#### 4.1 Strict 4px / 8px Spacing Grid

Every margin, padding, gap, and height must be a multiple of `4px` (`4dp`), with `8px` (`8dp`) as the primary rhythm unit.

| Token | Value | Application |
| --- | --- | --- |
| `space-1` | `4px` / `4dp` | Tight inline icon-to-label micro gap |
| `space-2` | `8px` / `8dp` | Standard control gap, row internal spacing, badge padding |
| `space-3` | `12px` / `12dp` | Compact card/modal internal gap, row horizontal padding |
| `space-4` | `16px` / `16dp` | Card internal padding, mobile page horizontal padding |
| `space-5` | `20px` / `20dp` | Desktop modal/drawer padding, medium section break |
| `space-6` | `24px` / `24dp` | Desktop page horizontal padding, primary vertical section gap |
| `space-8` | `32px` / `32dp` | Page top/bottom breathing room, major section separation |

**Structural Layout Constants:**
- **Page horizontal padding:** Web `24px` (`px-6`, mobile `16px` `px-4`) · Android `16dp`
- **Page max content width (Web):** `1152px` (`max-w-6xl`) centered
- **Section gap:** `24px` (`space-y-6`) desktop · `16dp` mobile
- **Card padding:** `16px` (`p-4` / `16dp`) standard · `12px` (`p-3` / `12dp`) compact summary cell
- **Standard row height:** `44px` (`min-h-[44px]` / `44dp` minimum touch target on Android & Web mobile; `40px` compact desktop secondary list rows)
- **Control height (buttons, inputs, selects):** `32px` (`h-8`) desktop dense · `40dp`–`44dp` Android touch target (never `28px` / `h-7` for primary interactive buttons on touch devices)
- **Header height:** `48px` (`h-12`) web · `56dp` Android

#### 4.2 Border-Radius Scale (Airbnb System)

| Token | Value | Usage |
| --- | --- | --- |
| `radius-sm` | `6px` / `6dp` | Status tag pills (`In progress`, `Done`), small tags |
| `radius-md` | `10px` / `10dp` | Pastel icon/checkbox tiles (`38dp`), compact controls, inputs |
| `radius-lg` | `20px` / `20dp`–`24dp` | Elevated cards, status group cards, telemetry bar, recessed `Notes` block |
| `radius-xl` | `28px` / `28dp` | Bottom-sheet top corners, dialogs, modals, drawers |
| `radius-full` | `9999px` | Floating filter chips, circular `40dp` header buttons, avatars, primary pill CTAs |

#### 4.3 Elevation & Border Strategy (Airbnb Soft Ambient System)

Eliminate harsh `1px` wireframe boxes in favor of open canvas + soft diffused ambient elevation (light mode) and stepped charcoal elevation + faint edge rim (dark mode).

- **Level 0 (Canvas):** `#FFFFFF` (light) / `#121211` (dark), no border, no shadow.
- **Level 0.5 (Recessed Wells & Header Buttons):** `#F7F7F7` (`Notes`) / `#F2F2F2` (circular `40dp` icon buttons) in light mode; `#181816` (`Notes`) / `#262624` (circular `40dp` icon buttons) in dark mode. Zero border, zero shadow.
- **Level 1 (Elevated Cards & Telemetry Bar):**
  - Light: `#FFFFFF` + soft ambient shadow (`shadowElevation = 6.dp–10.dp`, `ambientColor = rgba(0,0,0,0.08)`, `spotColor = rgba(0,0,0,0.09)`) + at most `0.5dp` `rgba(0,0,0,0.04)` rim.
  - Dark: `#1C1C1A` + `1dp` `rgba(255,255,255,0.06)` edge rim.
- **Level 2 (Rows inside a Level 1 Card):** **NO outer card border.** Separate consecutive rows with a single faint inset `1dp` divider (`rgba(0,0,0,0.06)` light / `rgba(255,255,255,0.06)` dark, inset under the title leading edge).
- **Level 3 (Floating Filter Chips, Overlays, Dragged Row):**
  - Floating inactive chips: `#FFFFFF` + `4–6dp` soft shadow (light) / `#1C1C1A` + `1dp` `rgba(255,255,255,0.06)` (dark). Selected chip: `#F2F2F2` (dark `#2A2A26`) + `1.5dp` `#222222` (dark `#F4F3EF`) ring.
  - Overlays & active dragged row: `#FFFFFF` / `#262624`, soft shadow (`10dp` light / `4dp` dark).

---

### 5. Hard Bans (Zero Vibe-Coded Patterns)

These patterns are **strictly banned** during the refactor pass and in all future PRs. Concrete instances found in the current repo are noted for cleanup:

1. **No Nested Card Borders ("Box-in-Box-in-Box")**
   - Forbidden: A bordered card (`.box-card`) inside a bordered column/panel (`.box-panel`) inside a bordered section (e.g., current `DayPage.tsx` section column `.box-panel` → task cards → Day 1 carry-over box → subtask dividers; `QuarterPage.tsx` Kanban column → bordered task card; `ProfilePage.tsx` panel → bordered chart box).
   - Required: Maximum **one** bordered surface level. Inside a bordered panel, use whitespace, subtle background shifts (`surfaceSubtle`), and single-axis hairline `1px` dividers (`divide-y` / `HorizontalDivider`).

2. **No Clipped Horizontal Pill Strips or Accidental Overflow**
   - Forbidden: Flex rows of pills that clip at the viewport edge without proper padding, fade, or scroll affordance (e.g., `QuarterPage.tsx:731` day-filter strip, `TodayScreen.kt` metrics `horizontalScroll` strip, `ProfilePage.tsx` scrollable containers).
   - Required: Either wrap cleanly with `flex-wrap` / `FlowRow` (when `<= 4` concise items), **or** use intentional horizontal scroll with full-bleed edge padding (`px-4` / `contentPadding`), `snap-x` snapping, and no right-edge clipping inside padded parents. Never hide overflow on content containers that could legitimately clip.

3. **No Visual Clutter Inside Task / List Rows**
   - Forbidden: Stacking a checkbox + tier dot + title + `"In progress"` pill + days-left pill + description + inline Day 1 banner + full expanded subtask checklist inside every single row.
   - Required row anatomy (one clean horizontal baseline):
     - **Leading:** Completion checkbox (`18–20px` circle or `6px` rounded square) aligned on the title baseline.
     - **Center:** Single concise task title (`maxLines = 1` or `2`), plus **at most 2** muted inline metadata items on a quiet secondary line (e.g., `3/5` subtasks, `2d left`). Use `TierDot` **only** in mixed `"All"` views — omit it when already inside a tier section.
     - **Trailing:** Single primary action/indicator (overdue label or chevron/count), aligned vertically on the same baseline. Secondary actions live in the drawer/sheet or hover state.

4. **No Generic AI / Vibe-Coded Styling**
   - Forbidden:
     - Blue/purple/rainbow gradients (`bg-gradient-*`, neon glows, `boxShadow: 0 0 0 4px ...` glow rings like `ProfilePage.tsx:308`).
     - Heavy shadows (`shadow-lg`, `shadow-xl`, `shadow-2xl`, large `shadowElevation`).
     - Rainbow tinted accountability pills on one row (e.g., current emerald `Quarter keys` + amber `JP Log` + rose `Violations` with colored borders in `DayPage.tsx` & `TodayScreen.kt` — convert to clean neutral pills with subtle `6px` semantic dot or icon, reserving red tint strictly for `jpOver` / active overdue alerts).
     - Inconsistent button heights/radii/variants across screens.
     - Using cherry red on neutral utility icons (`Sun`/`Moon` in `Header.tsx`) or decorative elements.
     - Mixing arbitrary font families, `text-3xs` micro-text, or `font-display` inside modals/toasts/badges.

---

## Components

### 6. Client Implementation Mapping

#### 6.1 Web Client (`client/` — React + Vite + Tailwind CSS)

**1. CSS Variables (`client/src/index.css`)**  
Replace ad-hoc `--accent` / `.box-panel` / `.box-card` / `.btn-*` hex values with semantic CSS custom properties under `:root` and `html.dark`:

```css
:root {
  --bg-canvas: #F7F7F5;
  --bg-surface: #FFFFFF;
  --bg-subtle: #F2F1EC;
  --bg-hover: #EFEEEA;
  --bg-active: #E7E5DF;

  --border-divider: rgba(23, 23, 21, 0.08);
  --border-strong: rgba(23, 23, 21, 0.14);

  --text-primary: #171715;
  --text-secondary: #55534D;
  --text-muted: #6D6A63;

  --accent: #FF5252;
  --accent-text: #CB2328;
  --accent-soft: rgba(255, 82, 82, 0.10);
  --accent-hover: #B81F23;
  --on-accent: #FFFFFF;

  --shadow-overlay: 0 8px 24px -8px rgba(0, 0, 0, 0.14);
}

html.dark {
  --bg-canvas: #121211;
  --bg-surface: #1A1A18;
  --bg-subtle: #161614;
  --bg-hover: #232320;
  --bg-active: #2A2A26;

  --border-divider: rgba(244, 243, 239, 0.08);
  --border-strong: rgba(244, 243, 239, 0.15);

  --text-primary: #F4F3EF;
  --text-secondary: #B3B0A8;
  --text-muted: #8C8980;

  --accent: #FF5252;
  --accent-text: #FF7070;
  --accent-soft: rgba(255, 82, 82, 0.14);
  --accent-hover: #FF7070;
  --on-accent: #121211;

  --shadow-overlay: 0 8px 24px -8px rgba(0, 0, 0, 0.45);
}
```

**2. Tailwind Config (`client/tailwind.config.ts`)**  
- Map `colors.canvas`, `colors.surface`, `colors.subtle`, `colors.hover`, `colors.active`, `colors.divider`, `colors.borderStrong`, `colors.ink.{primary,secondary,muted}`, and `colors.accent.{DEFAULT,text,soft,hover,fg}` directly to `var(--...)` tokens.
- Keep `colors.cherry` locked (`DEFAULT: "#FF5252"`, `600: "#E03E3E"`, `700: "#CB2328"`, `blush: "#FFCCCC"`, `leaf: "#89D66D"`).
- Remove unused `fontFamily.brand` (`Unbounded`), `fontSize['3xs']`, and heavy `boxShadow` presets (`lift`, `floating`), replacing with `shadow-overlay: 'var(--shadow-overlay)'`.
- Normalize `borderRadius` to `sm: 6px`, `md: 8px`, `lg: 12px`, `xl: 16px`, `full: 9999px`.
- Update `client/index.html` theme-color meta defaults to `#F7F7F5` (light) and `#121211` (dark) to match `--bg-canvas`.

**3. Web Primitives to Standardize (in refactor pass)**  
Create/consolidate under `client/src/components/ui/`:
- `Button` — variants: `primary` (`--accent-text` / `#CB2328` light or `--accent` dark with `--on-accent` text), `secondary` (`--bg-subtle` + hairline border), `ghost` (borderless, `--bg-hover`), `destructive` (`--accent-soft` / `--accent-text`); sizes: `sm` (`h-8`, `px-3`), `md` (`h-9`, `px-3.5`). Retire ad-hoc inline button styling and `.btn-primary`/`.btn-secondary` height mismatch (`h-7`).
- `Input` / `Textarea` / `CustomSelect` — consistent `h-8` / `h-9`, `radius-md` (`8px`), `--bg-subtle`, `1px solid --border-divider`, focus border `--border-strong` + `--accent` ring.
- `Panel` / `Row` — single-level `Panel` (`--bg-surface`, `radius-lg` `12px`, `1px solid --border-divider`); borderless inner `Row` items separated by `divide-y`. Retire `.box-card` nested bordered boxes.
- `Dialog` / `Drawer` — shared overlay wrapper replacing duplicated animation/backdrop code in `QuickCaptureModal.tsx`, `SettingsModal.tsx`, and `TaskDrawer.tsx` (`radius-xl` `16px`, `--shadow-overlay`, `1px solid --border-strong`).
- `Tabs` / `SegmentedControl` — unified pill track (`--bg-subtle`, `1px solid --border-divider`) wrapping `useSlidingIndicator`, neutral active ink by default and cherry red only where locked (active nav or `"Today"`).
- `Badge` (`client/src/components/Badge.tsx`) — neutral muted pill by default with `6px` semantic dot; reserve red soft tint strictly for overdue/critical states.

---

#### 6.2 Android Client (`android-client/` — Jetpack Compose + Material 3)

Theme tokens live across the four existing Compose files under `android-client/app/src/main/java/com/cherry/app/ui/theme/` (`Color.kt`, `Shape.kt`, `Theme.kt`, and `Type.kt`). Update those existing files directly rather than splitting a single theme file (keeping `LocalCherryPalette` backed by the same tokens for smooth migration):

**1. `Color.kt`** — Locked brand + neutral tokens:
```kotlin
// Locked Brand Accent
val CherryRed = Color(0xFFFF5252)          // Logo flesh & dark-mode accent
val CherryRedDark = Color(0xFFCB2328)      // Light-mode AA text & white-text CTA fill (5.51:1)
val CherryRedSoftDark = Color(0xFF2B1A19)  // Non-stacking subtle tint alternative (or 0x24FF5252)
val CherryRedHoverDark = Color(0xFFFF7070) // Dark-mode inline red text (6.48:1)
val CherryBlush = Color(0xFFFFCCCC)        // Logo highlight
val CherryLeaf = Color(0xFF89D66D)         // Logo leaf

// Light Neutrals
val LightCanvas = Color(0xFFF7F7F5)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceSubtle = Color(0xFFF2F1EC)
val LightSurfaceHover = Color(0xFFEFEEEA)
val LightDivider = Color(0x14171715)       // 8% alpha hairline
val LightBorderStrong = Color(0x24171715)  // 14% alpha
val LightTextPrimary = Color(0xFF171715)
val LightTextSecondary = Color(0xFF55534D)
val LightTextMuted = Color(0xFF6D6A63)     // Verified 5.03:1 on canvas, 5.40:1 on surface

// Dark Neutrals
val DarkCanvas = Color(0xFF121211)
val DarkSurface = Color(0xFF1A1A18)
val DarkSurfaceSubtle = Color(0xFF161614)
val DarkSurfaceHover = Color(0xFF232320)
val DarkDivider = Color(0x14F4F3EF)        // 8% alpha hairline
val DarkBorderStrong = Color(0x26F4F3EF)   // 15% alpha
val DarkTextPrimary = Color(0xFFF4F3EF)
val DarkTextSecondary = Color(0xFFB3B0A8)
val DarkTextMuted = Color(0xFF8C8980)      // Verified 5.36:1 on canvas, 4.98:1 on surface
```
*(Update `android-client/app/src/main/res/values/themes.xml` `android:windowBackground` from `#141413` to `#121211` to eliminate dark-launch flash.)*

**2. `Type.kt`** — Locked `HostGrotesk` + `Newsreader` (Display header exception only) matching Section 3.2:
- `displaySmall` (`Newsreader`, SemiBold `600`, `28.sp`, lineHeight `32.sp`, letterSpacing `-0.7.sp`) — Page Title
- `headlineSmall` (`Newsreader`, SemiBold `600`, `22.sp`, lineHeight `26.sp`, letterSpacing `-0.4.sp`) — Hero Tier Heading (Android `"Cherry"` top-bar wordmark stays locked at `17.sp`)
- `titleLarge` / `titleMedium` (`HostGrotesk`, SemiBold `600`, `15.sp`, lineHeight `20.sp`, letterSpacing `-0.2.sp`) — Section Header
- `titleSmall` (`HostGrotesk`, Medium `500`, `14.sp`, lineHeight `20.sp`, letterSpacing `-0.14.sp`) — Card / Row Title
- `bodyMedium` (`HostGrotesk`, Normal `400`, `13.5.sp`, lineHeight `20.sp`, letterSpacing `-0.07.sp`) — Body
- `labelLarge` (`HostGrotesk`, Medium `500`, `13.sp`, lineHeight `16.sp`) — Button Label
- `bodySmall` (`HostGrotesk`, Normal `400`, `12.sp`, lineHeight `16.sp`) — Metadata / Caption
- `labelMedium` (`HostGrotesk`, Medium `500`, `11.sp`, lineHeight `13.sp`, letterSpacing `0.11.sp`) — Micro Label / Badge (drop `labelSmall = 10.5.sp`)

**3. `Shape.kt`** — Exact 5-step radius scale matching Section 4.2:
```kotlin
val CherryShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),  // radius-sm: checkboxes, tags
    small = RoundedCornerShape(8.dp),       // radius-md: buttons, inputs, dropdowns
    medium = RoundedCornerShape(12.dp),     // radius-lg: panels, cards, toasts
    large = RoundedCornerShape(16.dp),      // radius-xl: modals, sheets, quick-add overlay
    extraLarge = RoundedCornerShape(50),    // radius-full: pills, avatars, segmented controls
)
```

**4. `Theme.kt`** — `LightColorScheme` / `DarkColorScheme` + `LocalCherryPalette`:
- Wire `LightColorScheme`: `primary = CherryRedDark`, `onPrimary = Color.White`, `background = LightCanvas`, `surface = LightSurface`, `surfaceVariant = LightSurfaceSubtle`, `outline = LightBorderStrong`, `outlineVariant = LightDivider`.
- Wire `DarkColorScheme`: `primary = CherryRed`, `onPrimary = DarkCanvas`, `background = DarkCanvas`, `surface = DarkSurface`, `surfaceVariant = DarkSurfaceHover`, `outline = DarkBorderStrong`, `outlineVariant = DarkDivider`.
- Standardize `CommonComponents.kt` primitives (`CherryButton`, `CherryInputField`, `CherryDropdown`, `SegmentedPills`, `MetricPill`, `MorningSettlementCard`) onto these tokens, removing `BorderStroke` on inner rows, reducing `shadowElevation` to `0.dp` resting / `2.dp`–`4.dp` floating, and switching `MorningSettlementCard` header from `Newsreader` to `HostGrotesk`.
