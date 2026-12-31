# Product

<!-- impeccable:product-schema 1 -->

## Platform

adaptive

## Users

Solo personal task and habit tracker built solely for its owner to run daily execution, fixed-window sprints, and habit accountability across desktop and phone.

## Product Purpose

Cherry avoids silent task rollover and cloud sync dependency by enforcing fixed calendar boundaries and storing data locally on the owner's machines, synced privately over Tailscale.

## Positioning

Unlike cloud SaaS task managers, Cherry runs FastAPI + MongoDB strictly on loopback, mirrors its rating/tier math between Python and Kotlin, tracks **Quarter Keys** and **Junk Points (JP)** inside explicit sprint ledgers, and syncs desktop and Android directly over a private Tailscale tailnet (`POST /api/sync`).

## Operating Context

- **Dual-surface daily loop:** Web app (`client/`) for desktop command and review (`Today` on `/`, `Quarter` on `/quarter`, `Profile` on `/profile`; `SeasonPage.tsx` exists on disk but is unmounted) paired with a native Android app (`android-client/`) for mobile capture, execution, and reminders (`Today`, `Quarter`, `Reminders`, `Profile`).
- **Time boundaries:** Fixed 7-day Quarters (`Q1`: 1–7, `Q2`: 8–14, `Q3`: 15–21, `Q4`: 22–28) plus `Surplus` buffer days (29–end of month). Daily check-in at `22:00` and hard daily closure at `23:00` (default timezone `Asia/Kolkata`).
- **Recovery & offline rituals:** Runs locally with startup reconciliation and chronological catch-up across missed periods without fabricating historical user actions.

## Capabilities and Constraints

- **Target surfaces:** Web (`client/` — React 18, Vite, TypeScript, Tailwind CSS) and native Android (`android-client/` — Kotlin, Jetpack Compose, Material 3). There is no iOS client.
- **Core backend & storage:** Local-first FastAPI + MongoDB (Motor async) bound to `127.0.0.7:10000` (`server/`), with Room local persistence (`cherry_local.db`), WorkManager VPN-aware background sync, and `SyncClient` on Android. Zero cloud hosting and zero telemetry.
- **Core task & sprint model:** Strict 3-status task states (`Not started`, `In progress`, `Done`), tri-tier commitments (`Must Do`, `Should Do`, `Routines`), subtasks, `Quarter Keys` (default `3` per Quarter, `1` per Surplus), and violation entries.
- **Tier / Rating & JP invariants:**
  - Rating scale `0–100` (`RATING_INITIAL = 60.0`): `Psycho` (`0–29%`), `Violent` (`30–59%`), `Hardened` (`60–79%`), `Professional` (`80–100%`). Startup migrations in `server/app/core/database.py` upgrade legacy `Rogue`/`Reckless`/`Soldier` labels.
  - Rating/tier math stays strictly mirrored between `server/app/services/rating_service.py` and `android-client/app/src/main/java/com/cherry/app/domain/{RatingConstants,LocalRatingEngine}.kt`.
  - Default JP limit is `50` per Quarter (`20` per Surplus). Exceeding JP records a `jp_overage` violation, which consumes `1` Quarter Key if `remaining_keys > 0` or applies the tier-scaled `0-QK` rating penalty if `remaining_keys = 0` (`server/app/services/accountability_service.py`).
- **Android capture ergonomics:** Natural-language `ReminderParser`, scheduled local alarms and 21:00 daily digest (`ReminderScheduler`, `BootReceiver`, `DailyDigestReceiver`), Quick Settings tiles (`AddTaskTileService`, `RemindMeTileService`), `QuickAddOverlayActivity`, and Biometric lock (5 attempts → 5 min lockout). Home screen widgets were removed.
- **Optional/secondary modules:** Pomodoro focus (`LiveFocusTimer.tsx` / `/api/focus`) and optional local Lemon LLM adapter (`server/app/adapters/lemon_adapter.py`) exist in the repo but are not required for core operation.
- **Known limitations:** Single-user only; `POST /api/sync` has no token auth layer (Tailscale is the current trust boundary); field-level LWW compares naive UTC timestamps (vulnerable to clock drift).

## Brand Commitments

- **Product name:** Cherry.
- **Locked assets & identity constraints** (detailed specification lives in `DESIGN.md`):
  - Logo icon: `client/public/cherry-icon.svg`, `client/public/icons/cherry-icon.svg`, `android-client/cherry-icon.svg`, `android-client/cherry-app-icon.svg`, `android-client/app/src/main/res/drawable/ic_cherry_logo.xml`, and launcher drawables.
  - Brand accent hex: `#FF5252`.
  - Bundled typefaces: `Host Grotesk` and `Newsreader`.
  - Tier illustrations & animations: `client/public/icons/{professional,hardened,violent,psycho}.png`, `client/public/profile-icons/{professional,hardened,violent,psycho}.png`, `client/public/gifs/{professional,hardened,violent,psycho}-gif.gif`, `android-client/app/src/main/res/drawable-nodpi/tier_{professional,hardened,violent,psycho}.png`, and `android-client/app/src/main/res/raw/gif_{professional,hardened,violent,psycho}.gif`.
- **No fabricated claims:** Never invent testimonials, external users, pricing, benchmarks, or cloud deployment claims.

## Evidence on Hand

- Web client routes/components: `client/src/pages/{DayPage,QuarterPage,ProfilePage}.tsx` (`SeasonPage.tsx` unmounted) and `client/src/components/`.
- Android screens & OS integrations: `android-client/app/src/main/java/com/cherry/app/ui/screens/{TodayScreen,QuarterScreen,RemindersScreen,ProfileScreen}.kt`, `tiles/`, `reminders/`, `sync/`, `ui/overlay/QuickAddOverlayActivity.kt`.
- Domain & sync mirror: `server/app/services/{sync_service,rating_service,accountability_service}.py`, `android-client/app/src/main/java/com/cherry/app/domain/{RatingConstants,LocalRatingEngine,CherryCalendar}.kt`, `server/tests/` (56 tests), `android-client/app/src/test/` (24 tests).
- Architecture & sync diagrams: `docs/diagrams/{architecture,sync-flow,rating-and-cadence}.png`.
- Existing design lock: `DESIGN.md`.
- Absences (do not fabricate): No public marketing site, no external users/testimonials, no published benchmarks, no commercial pricing or cloud SLA, no live app screenshots committed yet.

## Product Principles

1. **Enforce finite boundaries over silent rollover.** Every task and habit lives inside explicit daily, Quarter, and Surplus windows with real closure.
2. **Preserve auditable state transitions.** Violations, Quarter Keys, and rating deltas stay explicit and replay deterministically (`Gains → Losses → Decay`).
3. **Stay local-first and downtime-resilient.** Everything runs offline on the owner's devices and recovers chronologically without fabricating missed history.
4. **Maintain parity across desktop and phone.** Domain rules, rating math, and terminology stay identical between `server/`, `client/`, and `android-client/`.
5. **Keep mobile capture frictionless.** Local reminders, Quick Settings tiles, and quick-add overlays serve rapid real-world capture while the desktop anchors deeper review.

## Accessibility & Inclusion

- No separate regulatory target declared beyond the owner's personal use; `DESIGN.md` records WCAG AA (`>= 4.5:1`) text contrast as a baseline across light and dark modes on both Web and Android, alongside native Android touch-target and font-scaling support.
