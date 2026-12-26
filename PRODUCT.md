# Product

<!-- impeccable:product-schema 1 -->

## Platform

adaptive

## Users

Solo personal operating system built solely for its owner to run daily execution, sprint accountability, and habit discipline across desktop and phone.

## Product Purpose

Cherry exists to eliminate frictionless task deferral, weak accountability, and cloud dependency by enforcing rigid temporal boundaries and auditable discipline offline. Success means reliable daily execution inside fixed 7-day sprints, honest tracking of commitments and Junk Points (JP), and zero loss of state across restarts or downtime.

## Positioning

Unlike cloud SaaS task managers that allow infinite silent rollover, Cherry pairs a local-first, zero-telemetry architecture with a fixed temporal hierarchy (`Verse → Season → Quarter → Day`, including `Surplus` days), an auditable **Quarter Key** ledger, a daily **50 JP** diet ledger, and a tier-scaled **Temperament / Rating** engine (`Rogue`, `Reckless`, `Soldier`, `Professional`) synced directly between the owner's desktop and Android phone.

## Operating Context

- **Dual-surface daily loop:** Web app (`client/`) for desktop command and review (`Today`, `Quarter`, `Season`, `Profile`) paired with a native Android app (`android-client/`) for mobile capture, execution, and reminders (`Today`, `Quarter`, `Reminders`, `Profile`).
- **Time boundaries:** Fixed 7-day Quarters (`Q1`: 1–7, `Q2`: 8–14, `Q3`: 15–21, `Q4`: 22–28) plus `Surplus` buffer days (29–end of month). Daily check-in at `22:00` and hard daily closure at `23:00` (default timezone `Asia/Kolkata`).
- **Recovery & offline rituals:** Runs locally with durable downtime catch-up that advances missed periods chronologically without fabricating historical user actions.

## Capabilities and Constraints

- **Target surfaces:** Web (`client/` — React, Vite, TypeScript, Tailwind CSS) and native Android (`android-client/` — Kotlin, Jetpack Compose, Material 3). There is no iOS client.
- **Core backend & storage:** Local-first FastAPI + MongoDB (Motor async) bound to `127.0.0.7` (`server/`), with Room local persistence, WorkManager background sync, and `SyncClient` on Android. Zero cloud lock-in and zero telemetry.
- **Core task & sprint model:** Strict 3-status task states (`Not started`, `In progress`, `Done`), tri-tier commitments (`Must Do`, `Should Do`, `Routines`), subtasks, `Quarter Keys` (default `3` per Quarter, `1` per Surplus), and immutable violation entries.
- **Temperament / Rating & JP invariants:**
  - Rating tiers scale `0–100` (`INITIAL_RATING = 60.0`): `Rogue` (`<30%`), `Reckless` (`30–59.99%`), `Soldier` (`60–79.99%`), `Professional` (`≥80%`).
  - Rating/tier math must remain strictly mirrored between `server` (`rating_service.py`) and `android-client` (`RatingConstants.kt` / `LocalRatingEngine.kt`).
  - Daily Junk Point (`JP`) cap is `50`. Exceeding JP records a confirmed violation only and must **never** automatically deduct a Quarter Key.
- **Android capture ergonomics:** Natural-language `ReminderParser`, scheduled alarms/notifications (`ReminderScheduler`, `BootReceiver`), Glance home screen widgets (`TodayWidget`, `QuickBarWidget`), Quick Settings tiles (`AddTaskTileService`, `RemindMeTileService`), `QuickAddOverlayActivity`, and Biometric lock.
- **Out of active core scope / unconfirmed README items:** Older `README.md` entries describing AI Chat and Notes hubs do not match the current `client/` and `android-client/` screens. Pomodoro focus (`LiveFocusTimer.tsx`) and optional Basket/Lemon ecosystem adapters exist in the repo but were not confirmed as primary product scope for this baseline.

## Brand Commitments

- **Product name:** Cherry.
- **Locked assets & identity constraints** (detailed specification lives in `DESIGN.md`, kept untouched by init):
  - Logo icon: `client/public/cherry-icon.svg`, `client/public/icons/cherry-icon.svg`, `android-client/cherry-icon.svg`, `android-client/cherry-app-icon.svg`, `android-client/app/src/main/res/drawable/ic_cherry_logo.xml`, and launcher drawables.
  - Brand accent hex: `#FF5252`.
  - Bundled typefaces: `Host Grotesk` and `Newsreader`.
  - Tier illustrations & animations: `client/public/icons/{professional,soldier,reckless,rogue}.png`, `client/public/profile-icons/{professional,soldier,reckless,rogue}.png`, `client/public/gifs/{professional,soldier,reckless,rogue}-gif.gif`, `android-client/app/src/main/res/drawable-nodpi/tier_{professional,soldier,reckless,rogue}.png`, and `android-client/app/src/main/res/raw/gif_{professional,soldier,reckless,rogue}.gif`.
- **No fabricated claims:** Never invent testimonials, external users, pricing, benchmarks, or cloud deployment claims.

## Evidence on Hand

- Web client routes/components: `client/src/pages/{DayPage,QuarterPage,SeasonPage,ProfilePage}.tsx` and `client/src/components/`.
- Android screens & OS integrations: `android-client/app/src/main/java/com/cherry/app/ui/screens/{TodayScreen,QuarterScreen,RemindersScreen,ProfileScreen}.kt`, `widgets/`, `tiles/`, `reminders/`, `ui/overlay/QuickAddOverlayActivity.kt`.
- Domain & sync mirror: `android-client/app/src/main/java/com/cherry/app/domain/{RatingConstants,LocalRatingEngine,CherryCalendar}.kt` and `server/tests/`.
- Existing design lock: `DESIGN.md`.
- Note: `README.md` contains legacy copy (e.g., AI Chat, Notes) that lags behind the current codebase.
- Absences (do not fabricate): No public marketing site, no external user research/testimonials, no published benchmarks, no commercial pricing or cloud SLA.

## Product Principles

1. **Enforce finite boundaries over silent rollover.** Every task and habit lives inside explicit daily, Quarter, and Surplus windows with real closure.
2. **Preserve auditable human agency.** Violations, Quarter Keys, and rating deltas stay transparent and immutable; JP overages warn and log without silent auto-slashing.
3. **Stay sovereign and downtime-resilient.** Everything works offline on the owner's devices and recovers chronologically without inventing missed history.
4. **Maintain parity across desktop and phone.** Domain rules, rating math, and terminology stay identical between `server/`, `client/`, and `android-client/`.
5. **Keep mobile capture frictionless.** Reminders, widgets, Quick Settings tiles, and quick-add overlays serve rapid real-world capture while the desktop anchors deeper review.

## Accessibility & Inclusion

- No separate regulatory target declared beyond the owner's personal use; `DESIGN.md` records WCAG AA (`>= 4.5:1`) text contrast as a baseline across light and dark modes on both Web and Android, alongside native Android touch-target and font-scaling support.
