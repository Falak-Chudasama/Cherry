<div align="center">
  <img src="client/public/cherry-icon.svg" alt="Cherry" width="64" height="64" />
  <h1>Cherry</h1>
  <p>A personal, single-user task and habit tracker built to run locally and sync between desktop and Android over Tailscale — with no cloud hosting.</p>
  <p><sub>FastAPI · MongoDB · React 18 · TypeScript · Kotlin · Jetpack Compose · Room · Tailscale</sub></p>
</div>

---

## Why this exists

Most personal todo apps push you into a cloud subscription or port-forwarding a home server. Cherry started as a personal tracker built around two constraints:

1. **Keep the backend on loopback only** (`127.0.0.7:10000`) with local MongoDB — no public server, no telemetry, no third-party sync service.
2. **Sync reliably across laptop and phone anyway** using a private **Tailscale** tailnet, an offline-first Room outbox on Android, and a single idempotent `POST /api/sync` endpoint.

It is intentionally a single-user tool built for my own daily workflow, not a multi-tenant SaaS product.

---

## System Architecture

![Cherry System Architecture](docs/diagrams/architecture.png)

| Layer | Stack | Role |
| --- | --- | --- |
| **Backend** (`server/`) | FastAPI, Motor (async MongoDB), Pydantic | REST API for Web, `POST /api/sync` for Android, rating engine, lifecycle scheduler (`30s` loop + startup catch-up) |
| **Web client** (`client/`) | React 18, Vite, TypeScript, Tailwind CSS | Desktop UI on `http://127.0.0.7:5070` with routes `/`, `/quarter`, `/profile` *(note: `SeasonPage.tsx` exists on disk but is unmounted)* |
| **Android client** (`android-client/`) | Kotlin, Jetpack Compose, Room, WorkManager, OkHttp | Offline-first mobile app with `Today`, `Quarter`, `Reminders` (local-only), and `Profile` tabs, Quick Settings tiles, biometric lock, and quick-add overlay |
| **Transport** | Tailscale private tailnet | Routes Android `POST /api/sync` over HTTPS (`https://<your-node>.ts.net:<port>`) to the laptop without exposing ports to the public internet |
| **Optional integration** | Lemon adapter (`server/app/adapters/lemon_adapter.py`) | Optional local LLM endpoint (`127.0.0.6:10000/api/v1`); not required to run Cherry |

---

## Offline-First Sync & Tailscale Design

This is the most interesting engineering part of the repo.

![Offline-First Sync Protocol](docs/diagrams/sync-flow.png)

### How it works
- **Atomic local writes:** Android mutations (tasks, JP logs, violations, rules, notes) write the local entity and queue an outbox op inside `db.withTransaction` on an application-lifetime `repoScope` (`SupervisorJob() + Dispatchers.IO`), so closing a dialog or switching tabs does not cancel a write mid-flight (`CherryRepository.kt`).
- **Tailscale-aware scheduling:** `SyncWorker.kt` checks Tailscale's CGNAT IPv4 range (`100.64.0.0/10`), Tailscale IPv6 ULA (`fd7a:115c:a1e0::/48`), and `.ts.net` hostnames, and registers a WorkManager `NetworkRequest` requiring `TRANSPORT_VPN` so background sync waits quietly instead of retrying over mobile data.
- **Idempotent replay without multi-doc transactions:** Each op carries a unique `op_id`. The server checks and inserts into the unique `sync_ops` index (`server/app/services/sync_service.py`), returning `status: "duplicate"` on retries so interrupted requests can be safely re-sent without assuming MongoDB multi-document transactions.
- **Conflict resolution:** Per-field Last-Write-Wins via `field_timestamps`, plus delete-wins tombstones (`deleted_at != None`).
- **Late-arriving offline edits:** If a backlogged phone edit affects an already-settled past day, the server runs `recompute_from_date(min_date)` to replay history before returning a fresh snapshot, which Android applies inside `db.withTransaction`.
- **Presence vs. silent sync:** Background sync originally blurred activity tracking. Splitting `record_client_sync` (`client_presence`) from `app_open` stopped silent syncs from faking daily logins.
- **Local-only reminders:** Android alarms, natural-language reminder parsing (`ReminderParser.kt`), and the 9 PM evening digest never leave the phone and are excluded from sync.

### Known limitations & tradeoffs

Being upfront about what this project intentionally does **not** solve:

- **No token auth on `POST /api/sync`:** Tailscale device access is the current trust boundary. Anyone inside the tailnet could call the endpoint. For a multi-user or shared setup, I would add per-device bearer tokens.
- **Clock skew in LWW:** `field_timestamps` uses naive UTC timestamps compared directly (`incoming_ts >= existing_ts`). Significant drift between phone and laptop clocks can invert conflict winners. Hybrid Logical Clocks (HLC) would fix this properly.
- **VPN detection fallback:** If Android hides link addresses from `ConnectivityManager`, `SyncWorker.isTailscaleConnected()` falls back to checking whether *any* VPN transport is active.
- **Hardcoded personal defaults in code:** The repo's Android defaults and CORS allowlist currently contain a personal tailnet URL placeholder to replace if you fork/self-host (see [Before sharing publicly](#before-sharing-publicly)).
- **No CI/CD or cloud deployment:** Built, tested, and used locally on one machine and one phone.

---

## Calendar Model & Scoring Rules

Tasks live inside fixed time boundaries instead of rolling over indefinitely, and scoring follows a strict replay order mirrored between `server/app/services/rating_service.py` and `android-client/.../LocalRatingEngine.kt`.

![Calendar Model and Settlement Order](docs/diagrams/rating-and-cadence.png)

### Period structure

| Period | Length | Boundaries | Default Keys | Default JP Limit |
| --- | --- | --- | :---: | :---: |
| **Verse** | 365–366 days | 1 calendar year (12 Seasons) | — | — |
| **Season** | 28–31 days | 1 calendar month | — | — |
| **Quarter (`Q1–Q4`)** | 7 days each | Days `1–7`, `8–14`, `15–21`, `22–28` | `3` | `50` |
| **Surplus** | 1–3 days | Days `29–end` (months > 28 days) | `1` | `20` |

### Tier bands & settlement matrix

Tier labels (`Psycho`, `Violent`, `Hardened`, `Professional`) are personal internal names used in the UI and database (starting rating is `60.0`, i.e., `Hardened`). All percentages below are `%` of `scale_max` (`100.0`).

| Event | Psycho (`0–29%`) | Violent (`30–59%`) | Hardened (`60–79%`) | Professional (`80–100%`) |
| --- | ---: | ---: | ---: | ---: |
| Must Do — Done | `+1.00%` | `+0.80%` | `+0.60%` | `+0.40%` |
| Must Do — Missed (overnight) | `-0.60%` | `-1.20%` | `-2.00%` | `-3.00%` |
| Should Do — Done *(after Must Dos)* | `+1.50%` | `+1.15%` | `+0.85%` | `+0.60%` |
| Should Do — Missed (overnight) | `-0.30%` | `-0.60%` | `-1.00%` | `-1.50%` |
| Routine — All Done bonus | `+0.50%` | `+0.35%` | `+0.25%` | `+0.20%` |
| Routine — Missed (Day 1 / Day 3+) | `-0.50%` | `-1.00%` | `-1.50%` | `-2.50%` |
| Routine — Missed (Day 2 consecutive) | `-1.00%` | `-2.00%` | `-3.00%` | `-5.00%` |
| No Login (neither client opened) | `-1.50%` | `-3.00%` | `-4.00%` | `-6.00%` |
| Violation / JP Overage (`keys > 0`) | `-1` key | `-1` key | `-1` key | `-1` key |
| Violation / JP Overage (`keys = 0`) | `-2.00%` | `-4.00%` | `-6.00%` | `-10.00%` |
| Unused Key Bonus (per key, period close) | `+3.50%` | `+3.00%` | `+2.50%` | `+2.00%` |
| Quarterly Decay (`Q1→Q2`, `Q2→Q3`, `Q3→Q4`) | `-3.00%` | `-5.00%` | `-8.00%` | `-10.00%` |
| Seasonal Soft Reset (month end, post-snapshot) | `-7.00%` | `→ 15.0%` | `→ 45.0%` | `→ 70.0%` |

Intraday live events (task completions and `0 QK` violations) replay strictly in chronological order (`occurred_at`), so a later gain never pushes an earlier violation into a higher penalty tier. Overnight batch settlement then runs in order: **Phase 1: Gains → Phase 2: Losses → Phase 3: Decay → Snapshot → Seasonal Reset** (only at month end, *after* the closing snapshot is written). Surplus periods have no weekly decay.

---

## Screenshots

No screenshots are committed yet because the live database holds personal tasks, notes, and logs. Before adding images to a public repo, populate a separate demo database (or blur personal text) and drop captures into `docs/screenshots/`:

| Target path | Suggested capture |
| --- | --- |
| `docs/screenshots/web-today.png` | Desktop Today view (`/` — tasks, Must-First lock, telemetry bar) |
| `docs/screenshots/web-quarter.png` | Desktop Quarter view (`/quarter` — 7-day board, JP & violation logs) |
| `docs/screenshots/web-profile.png` | Desktop Profile view (`/profile` — progression chart & heatmap) |
| `docs/screenshots/android-today.png` | Android Today tab + sync indicator |
| `docs/screenshots/android-reminders.png` | Android local Reminders tab with natural-language highlight |

---

## Getting Started

### Prerequisites
- Python `3.10+`
- Node.js `18+`
- Local MongoDB running on `127.0.0.1:10000`
- *(Optional for Android)* JDK 17 + Gradle `8.11.1`

### 1. Backend (FastAPI)

```powershell
cd server
.\.venv\Scripts\python.exe run.py --host 127.0.0.7 --port 10000
```

### 2. Web Client (React + Vite)

```powershell
cd client
npm install
npm run dev      # http://127.0.0.7:5070
npm run build    # production build -> client/dist/
```

### 3. Android Client (Kotlin + Compose)

```powershell
cd android-client
gradle testDebugUnitTest assembleRelease --offline --no-daemon
# APK: android-client/app/build/outputs/apk/release/app-release.apk
```

Configure the Android client's server URL in Settings to point at your own Tailscale HTTPS endpoint (for example, `https://<your-node>.ts.net:<port>` proxying to `127.0.0.7:10000`).

---

## Configuration Reference

Environment variables (or `server/.env`):

| Variable | Default | Notes |
| --- | --- | --- |
| `HOST` | `127.0.0.7` | FastAPI bind address |
| `PORT` | `10000` | FastAPI bind port |
| `MONGO_URI` | `mongodb://127.0.0.1:10000/cherry` | Local MongoDB URI |
| `DATABASE_NAME` | `cherry` | Database name (`cherry_test` for pytest) |
| `LEMON_API_URL` | `http://127.0.0.6:10000/api/v1` | Optional local LLM endpoint |
| `TIMEZONE` | `Asia/Kolkata` | Canonical calendar timezone |
| `CHECKIN_HOUR` | `22` | Evening check-in hour (24h) |
| `CLOSURE_HOUR` | `23` | Hard daily closure hour (24h) |
| `JUNK_POINT_LIMIT` | `50` | Default JP limit per Quarter |
| `SURPLUS_JUNK_POINT_LIMIT` | `20` | Default JP limit per Surplus period |
| `QUARTER_KEYS_INITIAL` | `3` | Default keys per Quarter |
| `SURPLUS_KEYS_INITIAL` | `1` | Fixed keys per Surplus period |
| `QUARTER_KEYS_MAX` | `5` | Max constant bound |
| `DURATION_SETTING` | `30` | Preserved duration setting (seconds) |
| `RATING_SCALE_MIN` | `0.0` | Minimum rating bound |
| `RATING_SCALE_MAX` | `100.0` | Maximum rating bound |
| `RATING_INITIAL` | `60.0` | Initial rating (`Hardened`) |
| `FOCUS_DURATION_MINUTES` | `60` | Default Pomodoro focus length |
| `BREAK_DURATION_MINUTES` | `10` | Default Pomodoro break length |

### Other operational defaults
- **Android WorkManager:** `15 min` periodic sync + instant VPN-connect trigger; `250 ms` mutation debounce; HTTP timeouts `4s` health / `4s` connect / `15s` read / `10s` write.
- **Android biometric lock:** `5` failed attempts → `5 min` lockout.
- **Evening digest:** Local Android notification at `21:00` if unfinished tasks remain.
- **Snapshot sync window:** `daily_snapshots` syncs history from `2026-12-01` onward.

---

## Testing

```powershell
# Backend (60 tests across 13 files in server/tests/, uses cherry_test DB)
cd server
.\.venv\Scripts\pytest.exe -v

# Web TypeScript check + production build
cd ..\client
npm run build

# Android (24 unit tests across 2 files) + release APK
cd ..\android-client
gradle testDebugUnitTest assembleRelease --offline --no-daemon
```

---

## Before sharing publicly

If you fork or publish this repo as-is, replace any personal Tailscale hostname currently hardcoded as defaults in:
- `server/app/core/config.py` (`cors_origins`)
- `android-client/app/src/main/java/com/cherry/app/data/local/PreferencesStore.kt`
- `android-client/app/src/main/java/com/cherry/app/ui/screens/Modals.kt`
- `android-client/app/src/test/java/com/cherry/app/RatingAndTailscaleTest.kt`

---

## License

MIT.
