# LinkedIn Post — Minimal Version

Attach the 2 images in `docs/linkedin/`:
1. `01-architecture.png`
2. `02-sync-and-recovery.png`

---

## Caption

I built a personal task tracker (Cherry) just for myself — mainly to avoid cloud hosting and learn Tailscale properly.

FastAPI and MongoDB run on loopback on my laptop (127.0.0.7:10000). My Android app edits offline in Room and syncs over a private Tailscale tailnet via one endpoint: POST /api/sync. No VPS, no port-forwarding.

The parts worth sharing:
- Outbox writes run inside Room's db.withTransaction with a unique op_id; the server deduplicates in sync_ops so retries are safe without multi-document Mongo transactions.
- Conflicts use field-level LWW and delete-wins tombstones. Late edits to settled days trigger recompute_from_date() before returning a sliding snapshot.
- WorkManager checks Tailscale ranges (100.64.0.0/10, fd7a:115c:a1e0::/48, *.ts.net) and waits for TRANSPORT_VPN instead of retrying on mobile data.
- Splitting background sync heartbeats (client_presence) from real app_open events stopped silent sync from faking logins.
- On reboot, startup catch-up walks missed days and deduplicates jobs via a unique idempotency_key in lifecycle_jobs.

Tradeoffs: single-user only, no token auth on /api/sync yet (Tailscale is the boundary), and naive-UTC LWW is vulnerable to clock skew.

#Tailscale #OfflineFirst #FastAPI #Android
