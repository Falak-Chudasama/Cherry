<div align="center">

  <img src="client/public/cherry-icon.svg" alt="Cherry Logo" width="96" height="96" />

  # Cherry

  **The sovereign, offline-first personal operating system and deep-work accountability engine.**

  Orchestrate fixed 7-day quarter sprints, govern habits with auditable key ledgers,  
  sync cleanly across Web and native Android over Tailscale, and execute with deterministic scoring.  
  100% offline-first. Zero cloud lock-in. Zero telemetry. Uncompromising focus.

  <p align="center">
    <a href="#why-cherry"><img src="https://img.shields.io/badge/Local--First-100%25%20Offline-22c55e?style=for-the-badge&logo=shield" alt="Local-First 100% Offline" /></a>
    <a href="#architecture-and-systems-engineering"><img src="https://img.shields.io/badge/FastAPI-Python%203.10%2B-009688?style=for-the-badge&logo=fastapi" alt="FastAPI Backend" /></a>
    <a href="#architecture-and-systems-engineering"><img src="https://img.shields.io/badge/React%2018-Vite%20%2B%20TypeScript-61dafb?style=for-the-badge&logo=react" alt="React 18 Frontend" /></a>
    <a href="#architecture-and-systems-engineering"><img src="https://img.shields.io/badge/Android-Kotlin%20%2B%20Compose-7F52FF?style=for-the-badge&logo=kotlin" alt="Android Kotlin Compose" /></a>
    <a href="#architecture-and-systems-engineering"><img src="https://img.shields.io/badge/MongoDB-Motor%20Async-47A248?style=for-the-badge&logo=mongodb" alt="MongoDB Async" /></a>
    <a href="#license"><img src="https://img.shields.io/badge/License-MIT-amber.svg?style=for-the-badge" alt="License MIT" /></a>
  </p>

  <p align="center">
    <a href="#complete-numbers-reference">All Numbers</a> •
    <a href="#workspaces">Workspaces</a> •
    <a href="#architecture-and-systems-engineering">Architecture</a> •
    <a href="#getting-started">Getting Started</a> •
    <a href="#configuration-reference">Configuration</a> •
    <a href="#verification-and-testing">Verification</a> •
    <a href="#todo">TODO</a>
  </p>

</div>

---

## Why Cherry?

- **100% Sovereign & Local-First:** Binds strictly to `127.0.0.7:10000` with local asynchronous MongoDB (`mongodb://127.0.0.1:10000/cherry`). Zero cloud lock-in and zero telemetry.
- **Fixed Quarter System Cadence:** Verse (Year) → Season (Month) → Quarter (`Q1–Q4`, fixed 7-day sprints) + Surplus Period (Days `29–end`) → Day.
- **Tier-Scaled Accountability & Deterministic Rating:** Strict calculation order (**Gains First → Losses After → Decay After**) enforced identically on Server and Android. Gains shrink as you climb; penalties and decay escalate.
- **Dual-Client Offline Sync:** Native Kotlin Jetpack Compose Android app (`android-client/`) backed by Room + atomic outbox transactions, synced idempotently over Tailscale via `POST /api/sync`.
- **Multi-Client Presence & Once-Only Overnight Updates:** Tracks Web and Android logins independently (`client_presence`) and deduplicates overnight summaries across devices via `settlement_ack`.

---

## Complete Numbers Reference

All rating percentages are **always `%` of `scale_max` (`100.0`)** — never `%` of current rating.  
Every live replay and overnight settlement strictly follows **Phase 1: Gains → Phase 2: Losses → Phase 3: Decay**.

### 1. Tier Bands & Colors

| Tier | Range (`%` of `scale_max`) | Rank | Accent Color | Seasonal Reset Target (Month End) |
| --- | :---: | :---: | :---: | --- |
| **Professional** | `80% – 100%` | `3` | `#FFE7AE` | `→ 70.0%` *(Hardened midpoint)* |
| **Hardened** *(start)* | `60% – 79%` | `2` | `#FFAF5D` | `→ 45.0%` *(Violent midpoint)* |
| **Violent** | `30% – 59%` | `1` | `#A662D4` | `→ 15.0%` *(Psycho midpoint)* |
| **Psycho** | `0% – 29%` | `0` | `#79788D` | **`-7.00%`** *(constant decay)* |

> **Tier-change alerts:** Every transition across all 6 adjacent pairs (`Psycho ↔ Violent ↔ Hardened ↔ Professional`) triggers a top floating in-app banner with the new tier's GIF, `From → To` label, tailored message, and temperament SFX on both Web and Android (including sync-driven shifts).

---

### 2. Full Rating Matrix (Every Gain, Loss, Bonus & Decay)

| Event / Rule | Psycho (`0–29%`) | Violent (`30–59%`) | Hardened (`60–79%`) | Professional (`80–100%`) | When Applied / Rule |
| --- | ---: | ---: | ---: | ---: | --- |
| **Must Do — Done** | `+1.00%` | `+0.80%` | `+0.60%` | `+0.40%` | Live on completion (Done-locked) |
| **Must Do — Missed** | `-0.60%` | `-1.20%` | `-2.00%` | `-3.00%` | Overnight after final scheduled day |
| **Should Do — Done** | `+1.50%` | `+1.15%` | `+0.85%` | `+0.60%` | Live (unlocks after today's Must Dos are Done) |
| **Should Do — Missed** | `-0.30%` | `-0.60%` | `-1.00%` | `-1.50%` | Overnight after final scheduled day |
| **Routine — All Done Bonus** | `+0.50%` | `+0.35%` | `+0.25%` | `+0.20%` | Once/day when **all** scheduled routines are Done |
| **Routine — Missed (Day 1 / Day 3+)** | `-0.50%` | `-1.00%` | `-1.50%` | `-2.50%` | Per missed routine, overnight |
| **Routine — Missed (Day 2 Streak, `2×`)** | `-1.00%` | `-2.00%` | `-3.00%` | `-5.00%` | Per missed routine (*Never Miss Twice*) |
| **No Login (neither client opened)** | `-1.50%` | `-3.00%` | `-4.00%` | `-6.00%` | Overnight if neither Web nor Android opened |
| **Violation / JP Overage (`remaining_keys > 0`)** | `0.00%` *(`-1` key)* | `0.00%` *(`-1` key)* | `0.00%` *(`-1` key)* | `0.00%` *(`-1` key)* | Consumes `1` key from active period |
| **Violation / JP Overage (`remaining_keys = 0`)** | `-2.00%` | `-4.00%` | `-6.00%` | `-10.00%` | Live (or replayed in Losses phase) |
| **Unused Key Bonus (per key)** | `+3.50%` | `+3.00%` | `+2.50%` | `+2.00%` | Period close, **Phase 1: Gains** |
| **Max Unused Key Bonus (Quarter, `3` keys)** | `+10.50%` | `+9.00%` | `+7.50%` | `+6.00%` | If all `3` Quarter keys remain unused |
| **Max Unused Key Bonus (Surplus, `1` key)** | `+3.50%` | `+3.00%` | `+2.50%` | `+2.00%` | If the `1` Surplus key remains unused |
| **Quarterly Decay (`Q1→Q2`, `Q2→Q3`, `Q3→Q4`)** | `-3.00%` | `-5.00%` | `-8.00%` | `-10.00%` | Period close, **Phase 3: Decay** |
| **Net Quarter Close (3 clean keys, same tier)** | **`+7.50%`** | **`+4.00%`** | **`-0.50%`** | **`-4.00%`** | `3 × key_bonus − quarterly_decay` |
| **Net Quarter Close (0 keys left, same tier)** | **`-3.00%`** | **`-5.00%`** | **`-8.00%`** | **`-10.00%`** | Quarterly decay with zero key bonus |
| **Surplus Decay (`Surplus → Next Season`)** | `0.00%` | `0.00%` | `0.00%` | `0.00%` | No weekly decay; only Seasonal soft reset |
| **Seasonal Soft Reset (Month End)** | `-7.00%` | `→ 15.0%` | `→ 45.0%` | `→ 70.0%` | Runs **after** snapshotting closing score |

> **Bad Day rule:** A day is flagged `is_bad_day = true` when all scheduled routines for that day are left undone (`0` extra rating penalty beyond the per-routine miss penalty above).

---

### 3. Temporal Hierarchy, Keys & Junk Points (JP)

| Scope / Parameter | Quarter (`Q1–Q4`) | Surplus Period | Season | Verse |
| --- | --- | --- | --- | --- |
| **Calendar Boundaries** | Days `1–7`, `8–14`, `15–21`, `22–28` | Days `29–end` *(if month > 28 days)* | `1` calendar month | `1` calendar year (`12` Seasons) |
| **Length** | Exactly `7` days | `1` to `3` days | `28–31` days | `365–366` days |
| **Initial Keys** | **`3`** *(locked; max constant `5`)* | **`1`** *(fixed)* | — | — |
| **Default JP Limit (per period)** | **`50.0` JP** *(configurable)* | **`20.0` JP** *(configurable)* | — | — |
| **JP Formula** | `(base_score + modifiers) × servings` | `(base_score + modifiers) × servings` | — | — |
| **JP Base Score Bounds** | `0 – 10` | `0 – 10` | — | — |
| **JP Servings Bounds** | `> 0` | `> 0` | — | — |
| **Over-Limit JP Behavior** | Each over-limit entry creates a `jp_overage` violation (`-1` key or `0-QK` penalty) | Same | — | — |
| **Quarterly Decay** | On `Q1→Q2`, `Q2→Q3`, `Q3→Q4` *(skipped on `Q4→Surplus` & month end)* | **None** | — | — |
| **Seasonal Soft Reset** | Only if month ends on Day `28` (non-leap Feb) | Always at month end *(after closing snapshot)* | Triggers at month end | — |

---

### 4. Exact Calculation Order (`settle_day` & `recompute_from_date`)

| Phase | Step | Operation |
| :---: | :---: | --- |
| **1 — Gains** | `1` | Replay live task completions (`task_done`) at replay-time tier |
| **1 — Gains** | `2` | Daily all-routines bonus (`routine_all_done`) if all scheduled routines are Done |
| **1 — Gains** | `3` | Unused key bonus (`qk_bonus`) on period close if `remaining_keys > 0` |
| **2 — Losses** | `4` | Replay live losses (`task_uncomplete`, `violation_no_qk`, `jp_overage_no_qk`) at replay-time tier |
| **2 — Losses** | `5` | No-login penalty (`no_login`) if neither Web nor Android opened that day |
| **2 — Losses** | `6` | Missed routines (`routine_missed`), applying `2×` on consecutive Day `2` miss streak |
| **2 — Losses** | `7` | Expired Must Do / Should Do penalties (`task_missed`) when `last_scheduled_day <= target_day` |
| **3 — Decay** | `8` | Quarterly decay (`quarterly_decay`) on `Q1–Q3` close *(never on `Q4→Surplus` or month end)* |
| **Snapshot** | `9` | Save `DailyRatingSnapshot` + period/season closing score (`end_rating`, `end_percent`, `end_tier`) |
| **Reset** | `10` | Apply Seasonal soft reset (`seasonal_reset`) on month-end closing day **after** snapshot |

---

### 5. System, Sync, UI & Audio Numbers

| Category | Parameter | Value |
| --- | --- | --- |
| **Rating Baseline** | `RATING_SCALE_MIN` / `RATING_SCALE_MAX` / `RATING_INITIAL` | `0.0` / `100.0` / `60.0` *(Hardened)* |
| **Schedule** | `TIMEZONE` | `Asia/Kolkata` |
| **Schedule** | `CHECKIN_HOUR` / `CLOSURE_HOUR` | `22:00` / `23:00` |
| **Schedule** | Daily Evening Task Digest (Android) | `21:00` *(fires only if unfinished tasks remain)* |
| **Schedule** | Overnight Settlement Eligibility | `date_str < today` *(strictly after `00:00`)* |
| **Focus** | `FOCUS_DURATION_MINUTES` / `BREAK_DURATION_MINUTES` | `60` min / `10` min |
| **Accountability** | `DURATION_SETTING` | `30` sec |
| **Networking** | Backend Bind (`HOST:PORT`) | `127.0.0.7:10000` |
| **Networking** | MongoDB URI | `mongodb://127.0.0.1:10000/cherry` *(tests use `cherry_test`)* |
| **Networking** | Tailscale Sync URL | `https://leopard.tail067772.ts.net:8441` → `127.0.0.1:9001` |
| **Networking** | Lemon LLM API | `http://127.0.0.6:10000/api/v1` |
| **Sync (Android)** | Periodic WorkManager Interval | `15` min *(+ instant VPN-connect trigger)* |
| **Sync (Android)** | Mutation Debounce | `250` ms *(atomic `db.withTransaction`)* |
| **Sync (Android)** | HTTP Timeouts (health / connect / read / write) | `4` s / `4` s / `15` s / `10` s |
| **Sync (Android)** | Snapshot History Window (`daily_snapshots`) | From `2026-12-01` onward *(all history)* |
| **Security (Android)** | Biometric Failure Lockout | `5` failed attempts → `5` min lockout |
| **HUD & Banners** | Temperament HUD / Tier Banner Duration | `4.5` s HUD / `6.0` s banner *(tap to dismiss)* |
| **Heatmap** | Start Date / Full-Saturation Scale | `2026-12-01` / `±5.0` net pts *(excludes period-close events)* |
| **Progression Chart** | Minimum Year / Adaptive Min Y-Span | `2026` / `20.0` pts *(clamped in `0–100%`)* |
| **Audio SFX** | Format / Peak Level | `48 kHz`, `16-bit` stereo PCM WAV / `-9.4` to `-16.5` dBFS |
| **Reminders** | Rollover Purge Rule | Keep all uncompleted `triggerAtMs >= currentPeriodStartMs`; flush past-period or completed-on-rollover |

---

## Workspaces

- **Today (`/` or `/day` & Android Today tab):** Tri-tier tasks (`Routine`, `Must Do`, `Should Do`), Must-First lock, Done-lock, drag reorder, pinned Notes card, and live Keys / JP / Violations telemetry bar.
- **Quarter / Surplus (`/quarter` & Android Quarter tab):** Fixed 7-day Kanban + Surplus period navigation, day filter chips, period-scoped Insights & Summary, global Notes, and JP / Violations logs (with dates).
- **Reminders (Android only, never synced):** Natural-language date/time parsing, snooze/done actions, 9 PM daily digest if tasks remain, and persistent future-period reminders.
- **Profile (`/profile` & Android Profile tab):** Real tier GIF inside thin `1dp`/`1px` ring, subtle full-page tier accent tint (light & dark), Progression line chart (`Quarters` | `Seasons`, `< year >` + `All time`, tap/scrub crosshair tooltip with tier PNG & `Avg` / `End`), diverging Discipline Heatmap, and current-period Activity log tagged by `Day N`.

---

## Architecture and Systems Engineering

```text
┌──────────────────────────────────────────────────────────────────────┐
│  Web Client (React 18 + Vite + TS)   Android (Kotlin + Compose)      │
│  REST API (/api/...)                 Room DB + Outbox + WorkManager  │
└──────────────────┬───────────────────────────────┬───────────────────┘
                   │                               │ Tailscale VPN
                   │                               │ POST /api/sync
                   ▼                               ▼
┌──────────────────────────────────────────────────────────────────────┐
│                 Cherry Backend (FastAPI, 127.0.0.7:10000)            │
│  • Rating Engine (Gains → Losses → Decay, replay & settlement)       │
│  • Accountability Ledger (Rules, Violations, JP, Keys)               │
│  • Offline Sync Protocol (op_id idempotency, field LWW, delete-wins) │
│  • Multi-Client Presence & Once-Only Overnight Settlement Ack        │
│  • Lifecycle Reconciliation & Optional Lemon Adapter                 │
└──────────────────────────────────┬───────────────────────────────────┘
                                   │ Motor Async Driver
                                   ▼
┌──────────────────────────────────────────────────────────────────────┐
│                  MongoDB (127.0.0.1:10000 / cherry)                  │
│  tasks • quarters • surplus_periods • seasons • days • profile_state │
│  rating_events • daily_rating_snapshots • violations • rules         │
│  junk_point_ledger • quarter_key_ledger • app_opens • sync_ops       │
└──────────────────────────────────────────────────────────────────────┘
```

### Engineering Guardrails
- **Atomic Android Writes:** All modal, settlement, and tab mutations run on an application-lifetime `repoScope` (`SupervisorJob() + Dispatchers.IO`) so closing a dialog or swiping tabs never cancels a write mid-flight. `logJunkPoints()`, `logViolation()`, and `applySnapshot()` execute inside `db.withTransaction`.
- **Idempotent Sync & Recompute:** Every sync op carries a unique `op_id` recorded in `sync_ops`, uses field-level LWW timestamps, delete-wins tombstones, and replays affected past days chronologically from `rating_events` and `daily_rating_snapshots`.
- **Automatic Tier Migration:** Startup `_run_migrations()` in `server/app/core/database.py` idempotently upgrades legacy `Soldier`/`Reckless`/`Rogue` labels (and event descriptions) to `Hardened`/`Violent`/`Psycho`.

---

## Getting Started

### Prerequisites
- **Python:** `3.10+`
- **Node.js:** `18+`
- **MongoDB:** Running locally on `127.0.0.1:10000`
- **Android Build (optional):** JDK 17 + Gradle `8.11.1`

### 1. Backend (FastAPI)

```powershell
cd server
.\.venv\Scripts\python.exe run.py --host 127.0.0.7 --port 10000
```

### 2. Web Client (React + Vite)

```powershell
cd client
npm install
npm run dev      # dev server on http://127.0.0.7:5070
npm run build    # production build -> client/dist/
```

### 3. Android Client (Kotlin + Jetpack Compose)

```powershell
cd android-client
gradle testDebugUnitTest assembleRelease --offline --no-daemon
# Release APK: android-client/app/build/outputs/apk/release/app-release.apk
```

---

## Configuration Reference

Environment variables (or `server/.env`):

| Variable | Default | Description |
| --- | --- | --- |
| `HOST` | `127.0.0.7` | FastAPI bind address |
| `PORT` | `10000` | FastAPI bind port |
| `MONGO_URI` | `mongodb://127.0.0.1:10000/cherry` | MongoDB connection URI |
| `DATABASE_NAME` | `cherry` | Target database name (`cherry_test` for pytest) |
| `LEMON_API_URL` | `http://127.0.0.6:10000/api/v1` | Optional local Lemon LLM endpoint |
| `TIMEZONE` | `Asia/Kolkata` | Canonical calendar timezone |
| `CHECKIN_HOUR` | `22` | Evening check-in hour |
| `CLOSURE_HOUR` | `23` | Hard daily closure hour |
| `JUNK_POINT_LIMIT` | `50` | Default JP limit per 7-day Quarter |
| `SURPLUS_JUNK_POINT_LIMIT` | `20` | Default JP limit per Surplus Period |
| `QUARTER_KEYS_INITIAL` | `3` | Default keys per Quarter |
| `SURPLUS_KEYS_INITIAL` | `1` | Fixed key count per Surplus Period |
| `QUARTER_KEYS_MAX` | `5` | Max constant bound |
| `DURATION_SETTING` | `30` | Preserved duration constant (seconds) |
| `RATING_SCALE_MIN` | `0.0` | Minimum rating scale |
| `RATING_SCALE_MAX` | `100.0` | Maximum rating scale |
| `RATING_INITIAL` | `60.0` | Initial starting rating (`Hardened`) |
| `FOCUS_DURATION_MINUTES` | `60` | Default Pomodoro focus block (minutes) |
| `BREAK_DURATION_MINUTES` | `10` | Default Pomodoro break block (minutes) |

---

## Verification and Testing

```powershell
# Backend test suite (56 tests against temporary cherry_test DB)
cd server
.\.venv\Scripts\pytest.exe -v

# Web production build verification
cd ..\client
npm run build

# Android unit tests + release APK build
cd ..\android-client
gradle testDebugUnitTest assembleRelease --offline --no-daemon
```

---

## TODO

- **Tier-based animated profile hero:** Subtle, minimal, continuous Duolingo-style animations per tier (**Psycho**: storm clouds, fast rain, fractal lightning; **Violent**: organic layered violet flames; **Hardened**: seamless forged valor dial; **Professional**: quiet-prestige orbit & shimmer) preserving the real tier GIFs with exact concentric circle alignment.
- **Widgets cleanup:** Polish or prune Android home screen widgets.
- **Optional UI delete actions on Android:** Add direct delete controls for JP entries and violations inside the Android Quarter logs card (matching Web).

---

## License

Distributed under the **MIT License**.  
Crafted as part of the sovereign **Fruit Family** ecosystem.
