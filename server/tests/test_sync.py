"""
Comprehensive tests for Cherry's Offline Sync Protocol (POST /api/sync)
and Delayed Rating Recomputation engine.
"""
from datetime import date, datetime, timezone
import pytest
from httpx import ASGITransport, AsyncClient

from app.core import calendar as cal
from app.core.database import db_manager
from app.main import app
from app.models.sync_models import SyncOperation, SyncRequest
from app.services.calendar_service import calendar_service
from app.services.rating_service import rating_service
from app.services.sync_service import sync_service
from app.services.task_service import task_service


def _patch_today(monkeypatch, year: int, month: int, day: int) -> None:
    fake_d = date(year, month, day)
    monkeypatch.setattr(cal, "today_local", lambda: fake_d)
    monkeypatch.setattr(
        cal,
        "now_local",
        lambda: datetime(year, month, day, 12, 0, 0, tzinfo=cal.get_timezone()),
    )


async def test_sync_idempotent_retry_and_crash_recovery(monkeypatch):
    _patch_today(monkeypatch, 2026, 12, 22)
    await rating_service.get_or_init_profile(epoch_date="2026-12-22")

    req = SyncRequest(
        clientId="pixel-9",
        ops=[
            SyncOperation(
                opId="op-create-1",
                entity="task",
                recordId="task-offline-1",
                action="create",
                fields={
                    "title": "Read 20 pages",
                    "tier": "Must Do",
                    "status": "Done",
                    "period_id": "2026-12-Q4",
                    "target_date": "2026-12-22",
                    "start_day": 1,
                    "end_day": 1,
                    "scheduled_days": [1],
                },
                editedAt="2026-12-22T06:00:00Z",
            )
        ],
    )

    # First call applies once (+0.60 at Hardened from 60.0 -> 60.6)
    res1 = await sync_service.process_sync(req)
    assert res1.results[0].status == "applied"
    prof1 = await rating_service.get_or_init_profile()
    assert prof1.current_rating == 60.6

    # Exact retry returns duplicate and does NOT double-award rating
    res2 = await sync_service.process_sync(req)
    assert res2.results[0].status == "duplicate"
    prof2 = await rating_service.get_or_init_profile()
    assert prof2.current_rating == 60.6
    assert await db_manager.db.tasks.count_documents({"task_id": "task-offline-1"}) == 1

    # Simulate crash between writing entity and recording sync_ops entry
    await db_manager.db.sync_ops.delete_one({"op_id": "op-create-1"})
    res3 = await sync_service.process_sync(req)
    assert res3.results[0].status == "applied"
    assert await db_manager.db.tasks.count_documents({"task_id": "task-offline-1"}) == 1
    assert (await rating_service.get_or_init_profile()).current_rating == 60.6


async def test_sync_field_level_lww_and_delete_wins(monkeypatch):
    _patch_today(monkeypatch, 2026, 12, 22)
    await rating_service.get_or_init_profile(epoch_date="2026-12-22")

    t0 = datetime(2026, 12, 22, 8, 0, 0, tzinfo=timezone.utc)
    t_old = datetime(2026, 12, 22, 7, 0, 0, tzinfo=timezone.utc)
    t_new = datetime(2026, 12, 22, 9, 0, 0, tzinfo=timezone.utc)

    # Create task at t0
    await sync_service.process_sync(
        SyncRequest(
            ops=[
                SyncOperation(
                    opId="lww-create",
                    entity="task",
                    recordId="task-lww",
                    action="create",
                    fields={
                        "title": "Initial Title",
                        "description": "Initial Desc",
                        "tier": "Must Do",
                        "period_id": "2026-12-Q4",
                        "target_date": "2026-12-22",
                    },
                    editedAt=t0,
                )
            ],
            includeSnapshot=False,
        )
    )

    # Stale update to title (t_old) must lose; newer update to description (t_new) must win
    await sync_service.process_sync(
        SyncRequest(
            ops=[
                SyncOperation(
                    opId="lww-stale-title",
                    entity="task",
                    recordId="task-lww",
                    action="update",
                    fields={"title": "Stale Title"},
                    editedAt=t_old,
                ),
                SyncOperation(
                    opId="lww-new-desc",
                    entity="task",
                    recordId="task-lww",
                    action="update",
                    fields={"description": "Newer Desc"},
                    editedAt=t_new,
                ),
            ],
            includeSnapshot=False,
        )
    )
    doc = await db_manager.db.tasks.find_one({"task_id": "task-lww"})
    assert doc["title"] == "Initial Title"
    assert doc["description"] == "Newer Desc"

    # Delete wins over subsequent updates or re-creates with the same ID
    res_del = await sync_service.process_sync(
        SyncRequest(
            ops=[
                SyncOperation(
                    opId="lww-del",
                    entity="task",
                    recordId="task-lww",
                    action="delete",
                    editedAt=datetime(2026, 12, 22, 10, 0, 0, tzinfo=timezone.utc),
                ),
                SyncOperation(
                    opId="lww-update-after-del",
                    entity="task",
                    recordId="task-lww",
                    action="update",
                    fields={"title": "Zombie Edit"},
                    editedAt=datetime(2026, 12, 22, 11, 0, 0, tzinfo=timezone.utc),
                ),
                SyncOperation(
                    opId="lww-recreate-after-del",
                    entity="task",
                    recordId="task-lww",
                    action="create",
                    fields={"title": "Zombie Recreate", "period_id": "2026-12-Q4"},
                    editedAt=datetime(2026, 12, 22, 12, 0, 0, tzinfo=timezone.utc),
                ),
            ],
            includeSnapshot=False,
        )
    )
    assert res_del.results[0].status == "applied"
    assert res_del.results[1].status == "rejected"
    assert "delete-wins" in (res_del.results[1].reason or "")
    assert res_del.results[2].status == "rejected"
    assert "delete-wins" in (res_del.results[2].reason or "")

    after_doc = await db_manager.db.tasks.find_one({"task_id": "task-lww"})
    assert after_doc["deleted_at"] is not None
    assert after_doc["title"] == "Initial Title"


async def test_sync_delayed_recompute_removes_false_penalties(monkeypatch):
    """
    Laptop settles Dec 20 (missing app_open & missed routine) and Dec 21 (laptop opened).
    Later on Dec 22, phone syncs its offline Dec 20 app_open and routine completion.
    Delayed recompute must rewind Dec 20 -> Dec 21, remove false penalties, and award +1%.
    """
    _patch_today(monkeypatch, 2026, 12, 22)
    await rating_service.get_or_init_profile(epoch_date="2026-12-20")
    await calendar_service.ensure_period_exists("2026-12-Q3")

    # One scheduled routine on Dec 20 (day 6 of Q3: Dec 15-21)
    r_def = await task_service.create_routine_definition(
        routine_id="r-meditate",
        title="Meditate",
    )
    occ = (await task_service.generate_routine_occurrences_for_day(date(2026, 12, 20)))[0]

    # Laptop was NOT opened on Dec 20, WAS opened on Dec 21
    await rating_service.record_app_open("2026-12-21", source="web")

    await rating_service.settle_day(date(2026, 12, 20))
    await rating_service.settle_day(date(2026, 12, 21))

    # Dec 20: 60.0 -> no_login (-4.0, Hardened) = 56.0 -> routine_missed (-1.0, Violent) = 55.0
    # Dec 21 (Q3 close, GAINS FIRST -> LOSSES AFTER -> DECAY AFTER):
    #   3 unused QKs (Violent: 3 * +3.0 = +9.0 -> 64.0 Hardened) -> quarterly decay (-8.0 Hardened) = 56.0 (Violent)
    prof_before = await rating_service.get_or_init_profile()
    assert prof_before.current_rating == 56.0
    snap20_before = await db_manager.db.daily_rating_snapshots.find_one({"date_str": "2026-12-20"})
    assert snap20_before["app_opened"] is False
    assert snap20_before["is_bad_day"] is True
    assert snap20_before["end_rating"] == 55.0

    # Phone reconnects on Dec 22 with backlogged Dec 20 app_open + completed routine
    res = await sync_service.process_sync(
        SyncRequest(
            clientId="android",
            ops=[
                SyncOperation(
                    opId="sync-open-dec20",
                    entity="app_open",
                    recordId="2026-12-20",
                    action="create",
                    fields={"date_str": "2026-12-20", "source": "android"},
                    editedAt="2026-12-20T08:00:00Z",
                ),
                SyncOperation(
                    opId="sync-routine-dec20",
                    entity="routine_occurrence",
                    recordId=occ.occurrence_id,
                    action="update",
                    fields={"is_completed": True},
                    editedAt="2026-12-20T08:30:00Z",
                ),
            ],
        )
    )
    assert all(r.status == "applied" for r in res.results)
    assert res.recomputed_dates == ["2026-12-20", "2026-12-21"]

    # After recompute (GAINS FIRST -> LOSSES AFTER -> DECAY AFTER):
    # Dec 20: 60.0 + 0.25 (all routines done, Hardened) = 60.25 (Hardened), zero false penalties
    # Dec 21 (Q3 close): 3 unused QKs (Hardened: 3 * +2.5 = +7.5 -> 67.75 Hardened) -> quarterly decay (-8.0 Hardened) = 59.75
    prof_after = await rating_service.get_or_init_profile()
    assert prof_after.current_rating == 59.75
    snap20_after = await db_manager.db.daily_rating_snapshots.find_one({"date_str": "2026-12-20"})
    assert snap20_after["app_opened"] is True
    assert snap20_after["is_bad_day"] is False
    assert snap20_after["end_rating"] == 60.25
    snap21_after = await db_manager.db.daily_rating_snapshots.find_one({"date_str": "2026-12-21"})
    assert snap21_after["end_rating"] == 59.75

    # Snapshot should reflect recomputed rating
    assert res.snapshot is not None
    assert res.snapshot["profile"]["current_rating"] == 59.75


async def test_sync_offline_anticheat_uses_edited_at_date(monkeypatch):
    _patch_today(monkeypatch, 2026, 12, 24)
    await rating_service.get_or_init_profile(epoch_date="2026-12-20")

    # Task scheduled strictly for Dec 20 (day 6 of Q3)
    res = await sync_service.process_sync(
        SyncRequest(
            ops=[
                # Legitimate offline completion done on Dec 20 -> ACCEPTED on Dec 24
                SyncOperation(
                    opId="ac-valid",
                    entity="task",
                    recordId="task-ac-valid",
                    action="create",
                    fields={
                        "title": "Legit Dec 20 Task",
                        "tier": "Must Do",
                        "status": "Done",
                        "period_id": "2026-12-Q3",
                        "target_date": "2026-12-20",
                        "start_day": 6,
                        "end_day": 6,
                        "scheduled_days": [6],
                    },
                    editedAt="2026-12-20T14:00:00Z",
                ),
                # Cheating completion attempted on Dec 24 for Dec 20 task -> REJECTED
                SyncOperation(
                    opId="ac-cheat",
                    entity="task",
                    recordId="task-ac-cheat",
                    action="create",
                    fields={
                        "title": "Backdated Cheat Task",
                        "tier": "Must Do",
                        "status": "Done",
                        "period_id": "2026-12-Q3",
                        "target_date": "2026-12-20",
                        "start_day": 6,
                        "end_day": 6,
                        "scheduled_days": [6],
                    },
                    editedAt="2026-12-24T14:00:00Z",
                ),
            ],
            includeSnapshot=False,
        )
    )
    assert res.results[0].status == "applied"
    assert res.results[1].status == "rejected"
    assert "final day" in (res.results[1].reason or "")


async def test_sync_multi_quarter_jp_notes_settings_and_http(monkeypatch):
    _patch_today(monkeypatch, 2026, 12, 22)
    await rating_service.get_or_init_profile(epoch_date="2026-12-22")

    payload = {
        "clientId": "android-kotlin",
        "ops": [
            {
                "opId": "mq-jp-1",
                "entity": "jp_entry",
                "recordId": "jp-1",
                "action": "create",
                "fields": {
                    "date_str": "2026-12-22",
                    "period_id": "2026-12-Q4",
                    "food_item": "Chips",
                    "base_score": 8,
                    "modifiers": 2,
                    "servings": 2,
                },
                "editedAt": "2026-12-22T10:00:00Z",
            },
            {
                "opId": "mq-future-notes",
                "entity": "period_notes",
                "recordId": "2027-01-Q1",
                "action": "update",
                "fields": {
                    "notes": "Plan Q1 ahead",
                    "summary_notes": "Clean start",
                    "notice_items": [{"id": "sn1", "text": "No distractions"}],
                    "insight_items": [{"id": "si1", "text": "Start early"}],
                },
                "editedAt": "2026-12-22T10:05:00Z",
            },
            {
                "opId": "mq-bad-settings",
                "entity": "settings",
                "recordId": "global",
                "action": "update",
                "fields": {"quarter_initial_keys": 9},
                "editedAt": "2026-12-22T10:06:00Z",
            },
        ],
        "includeSnapshot": True,
    }

    transport = ASGITransport(app=app)
    async with AsyncClient(transport=transport, base_url="http://test") as client:
        resp = await client.post("/api/sync", json=payload)

    assert resp.status_code == 200
    data = resp.json()
    assert data["results"][0]["status"] == "applied"
    assert data["results"][1]["status"] == "applied"
    assert data["results"][2]["status"] == "rejected"
    assert "fixed at 3" in data["results"][2]["reason"]

    snap = data["snapshot"]
    assert snap["current_period_id"] == "2026-12-Q4"
    assert snap["next_period_id"] == "2026-12-SURPLUS"
    assert len(snap["jp_entries"]) == 1
    assert snap["jp_entries"][0]["jp_value"] == 20.0
    assert "profile" in snap
    assert "morning_settlement" in snap
    assert "settings" in snap
    assert "rules" in snap

    q_future = await db_manager.db.quarters.find_one({"quarter_id": "2027-01-Q1"})
    assert q_future is not None
    assert q_future["summary_notes"] == "Clean start"
    assert [i["text"] for i in q_future["insight_items"]] == ["Start early"]

    # Notes are persistent globally across current period, surplus, and future quarters
    global_notes = await db_manager.db.global_notes.find_one({"notes_id": "global"})
    assert global_notes is not None
    assert global_notes["notes"] == "Plan Q1 ahead"
    assert [n["text"] for n in global_notes["notice_items"]] == ["No distractions"]

    periods_by_id = {p["period_id"]: p for p in snap["periods"]}
    assert [n["text"] for n in periods_by_id["2026-12-Q4"]["notice_items"]] == ["No distractions"]
    assert [n["text"] for n in periods_by_id["2026-12-SURPLUS"]["notice_items"]] == ["No distractions"]
    assert periods_by_id["2026-12-Q4"]["summary_notes"] == ""
    assert periods_by_id["2026-12-Q4"]["insight_items"] == []
    assert periods_by_id["2026-12-SURPLUS"]["summary_notes"] == ""
    assert periods_by_id["2026-12-SURPLUS"]["insight_items"] == []


async def test_background_sync_does_not_fabricate_app_open_and_tracks_clients(monkeypatch):
    _patch_today(monkeypatch, 2026, 12, 30)
    await rating_service.get_or_init_profile(epoch_date="2026-12-29")

    # Background sync with NO app_open op updates client_presence.last_sync_at
    # WITHOUT fabricating an app_open login!
    res_bg = await sync_service.process_sync(
        SyncRequest(clientId="android-pixel", clientSource="android", ops=[], includeSnapshot=True)
    )
    assert await db_manager.db.app_opens.find_one({"date_str": "2026-12-30"}) is None
    clients = res_bg.snapshot["client_presence"]
    android_entry = next(c for c in clients if c["client_id"] == "android-pixel")
    assert android_entry["last_sync_at"] is not None
    assert android_entry["last_login_at"] is None
    assert android_entry["login_count"] == 0

    # Web opens today, then Android sends its offline Dec 29 login with timestamp
    await rating_service.record_app_open(
        date_str="2026-12-30",
        source="web",
        client_id="web",
        opened_at=datetime(2026, 12, 30, 4, 0, 0, tzinfo=timezone.utc),
    )
    res_open = await sync_service.process_sync(
        SyncRequest(
            clientId="android-pixel",
            ops=[
                SyncOperation(
                    opId="open-dec29",
                    entity="app_open",
                    recordId="2026-12-29",
                    action="create",
                    fields={"date_str": "2026-12-29", "source": "android", "client_id": "android-pixel"},
                    editedAt="2026-12-29T16:30:00Z",
                )
            ],
            includeSnapshot=True,
        )
    )
    assert res_open.results[0].status == "applied"
    dec29_open = await db_manager.db.app_opens.find_one({"date_str": "2026-12-29"})
    assert dec29_open is not None
    assert "android" in dec29_open["sources"]
    assert dec29_open["clients"]["android-pixel"]["open_count"] == 1

    # Also verify Android opening on Dec 30 does NOT collide with Web's Dec 30 entry
    await sync_service.process_sync(
        SyncRequest(
            clientId="android-pixel",
            ops=[
                SyncOperation(
                    opId="open-dec30",
                    entity="app_open",
                    recordId="2026-12-30",
                    action="create",
                    fields={"date_str": "2026-12-30", "source": "android", "client_id": "android-pixel"},
                    editedAt="2026-12-30T05:00:00Z",
                )
            ],
            includeSnapshot=False,
        )
    )
    dec30_open = await db_manager.db.app_opens.find_one({"date_str": "2026-12-30"})
    assert set(dec30_open["sources"]) == {"web", "android"}
    assert "web" in dec30_open["clients"]
    assert "android-pixel" in dec30_open["clients"]


async def test_overnight_settlement_once_only_across_clients_and_recompute(monkeypatch):
    _patch_today(monkeypatch, 2026, 12, 30)
    await rating_service.get_or_init_profile(epoch_date="2026-12-29")
    await calendar_service.ensure_period_exists("2026-12-SURPLUS")

    # Settle Dec 29 (no login) -> overnight settlement pending for Dec 29
    await rating_service.settle_day(date(2026, 12, 29))
    m1 = await rating_service.get_morning_settlement()
    assert m1["has_pending"] is True
    assert m1["dates"] == ["2026-12-29"]

    # Android acknowledges Dec 29 via settlement_ack sync op
    res_ack = await sync_service.process_sync(
        SyncRequest(
            clientId="android-pixel",
            ops=[
                SyncOperation(
                    opId="ack-dec29",
                    entity="settlement_ack",
                    recordId="2026-12-29",
                    action="update",
                    fields={
                        "event_ids": [e["event_id"] for e in m1["events"]],
                        "dates": ["2026-12-29"],
                        "source": "android",
                        "client_id": "android-pixel",
                    },
                    editedAt="2026-12-30T05:30:00Z",
                )
            ],
            includeSnapshot=True,
        )
    )
    assert res_ack.results[0].status == "applied"
    assert res_ack.snapshot["morning_settlement"]["has_pending"] is False

    # Subsequent Android sync AND Web check MUST stay silent (no spam!)
    res_again = await sync_service.process_sync(SyncRequest(clientId="android-pixel", ops=[], includeSnapshot=True))
    assert res_again.snapshot["morning_settlement"]["has_pending"] is False
    assert (await rating_service.get_morning_settlement())["has_pending"] is False

    # Even if Dec 29 is later recomputed (e.g. offline app_open arrives late), it MUST NOT re-spam!
    res_late_open = await sync_service.process_sync(
        SyncRequest(
            clientId="android-pixel",
            ops=[
                SyncOperation(
                    opId="late-open-dec29",
                    entity="app_open",
                    recordId="2026-12-29",
                    action="create",
                    fields={"date_str": "2026-12-29", "source": "android", "client_id": "android-pixel"},
                    editedAt="2026-12-29T10:00:00Z",
                )
            ],
            includeSnapshot=True,
        )
    )
    assert res_late_open.recomputed_dates == ["2026-12-29"]
    assert res_late_open.snapshot["morning_settlement"]["has_pending"] is False
    assert (await rating_service.get_morning_settlement())["has_pending"] is False


async def test_overnight_settlement_ignores_today_before_midnight(monkeypatch):
    _patch_today(monkeypatch, 2026, 12, 30)
    await rating_service.get_or_init_profile(epoch_date="2026-12-30")
    await db_manager.db.rating_events.insert_one(
        {
            "event_id": "ev-today-overnight",
            "date_str": "2026-12-30",
            "period_id": "2026-12-SURPLUS",
            "season_id": "2026-12",
            "event_type": "no_login",
            "delta": -4.0,
            "percent_delta": -4.0,
            "rating_before": 60.0,
            "rating_after": 56.0,
            "tier_before": "Hardened",
            "tier_after": "Violent",
            "description": "Should not surface before midnight",
            "is_overnight_settlement": True,
            "acknowledged_at": None,
            "created_at": datetime(2026, 12, 30, 1, 0, 0),
        }
    )
    assert (await rating_service.get_morning_settlement())["has_pending"] is False


async def test_sync_recompute_preserves_live_chronological_order(monkeypatch):
    """
    Start Dec 20 at 60.0 (Hardened), no login on Dec 20.
    Consume Q3's 3 keys via 3 prior violations, then record a live violation_no_qk at 09:00
    (drops 60.0 -> 54.0 Violent) and a live task_done at 15:00 (with stale delta).
    Delayed recompute with a late app_open on Dec 20 must preserve live chronological order:
      violation_no_qk at 09:00 (Hardened 60.0): -6.00 -> 54.00 (Violent)
      task_done at 15:00 (Violent 54.0): +0.80 -> 54.80 (Violent)
    """
    _patch_today(monkeypatch, 2026, 12, 22)
    await rating_service.get_or_init_profile(epoch_date="2026-12-20")
    await calendar_service.ensure_period_exists("2026-12-Q3")

    # Spend all 3 Q3 keys legitimately via 3 prior violations so viol-dec20 hits 0 QK
    for idx in range(1, 4):
        await db_manager.db.violations.insert_one(
            {
                "violation_id": f"viol-seed-{idx}",
                "rule_id": "r1",
                "rule_name": "Prior Rule",
                "date_str": "2026-12-20",
                "period_id": "2026-12-Q3",
                "evidence": f"seed {idx}",
                "qk_spent": 1,
                "rating_penalty": 0.0,
                "deleted_at": None,
                "timestamp": datetime(2026, 12, 20, 7, idx, 0),
            }
        )
    await db_manager.db.quarters.update_one({"quarter_id": "2026-12-Q3"}, {"$set": {"remaining_keys": 0, "total_violations": 3}})
    t_must = await task_service.create_task(
        period_id="2026-12-Q3",
        period_type="Q3",
        title="Finish audit",
        tier="Must Do",
        scheduled_days=[6],
    )
    await db_manager.db.rating_events.insert_one(
        {
            "event_id": "viol-dec20-ev",
            "date_str": "2026-12-20",
            "period_id": "2026-12-Q3",
            "season_id": "2026-12",
            "event_type": "violation_no_qk",
            "delta": -6.0,
            "percent_delta": -6.0,
            "rating_before": 60.0,
            "rating_after": 54.0,
            "tier_before": "Hardened",
            "tier_after": "Violent",
            "source_id": "viol-dec20",
            "description": "0 QK penalty (Hardened: No Drift)",
            "is_overnight_settlement": False,
            "occurred_at": datetime(2026, 12, 20, 9, 0, 0),
            "created_at": datetime(2026, 12, 20, 9, 0, 0),
        }
    )
    await db_manager.db.violations.insert_one(
        {
            "violation_id": "viol-dec20",
            "rule_id": "r1",
            "rule_name": "No Drift",
            "date_str": "2026-12-20",
            "period_id": "2026-12-Q3",
            "evidence": "test",
            "qk_spent": 0,
            "rating_penalty": 6.0,
            "deleted_at": None,
            "timestamp": datetime(2026, 12, 20, 9, 0, 0),
        }
    )
    # Mark task done with stale Hardened delta (+0.60); replay at Violent (54.0) must recalculate +0.80
    await db_manager.db.tasks.update_one({"task_id": t_must.task_id}, {"$set": {"status": "Done"}})
    await db_manager.db.rating_events.insert_one(
        {
            "event_id": "done-dec20-ev",
            "date_str": "2026-12-20",
            "period_id": "2026-12-Q3",
            "season_id": "2026-12",
            "event_type": "task_done",
            "delta": 0.60,
            "percent_delta": 0.60,
            "rating_before": 60.0,
            "rating_after": 60.6,
            "tier_before": "Hardened",
            "tier_after": "Hardened",
            "source_id": t_must.task_id,
            "description": "Completed Must Do: Finish audit",
            "is_overnight_settlement": False,
            "occurred_at": datetime(2026, 12, 20, 15, 0, 0),
            "created_at": datetime(2026, 12, 20, 15, 0, 0),
        }
    )
    await rating_service.settle_day(date(2026, 12, 20))

    # Sync late app_open for Dec 20 -> preserves causal chronological order:
    #   violation_no_qk at Hardened (60.0): -6.00 -> 54.00 (Violent)
    #   task_done at Violent (54.0): +0.80 -> 54.80 (Violent)
    res = await sync_service.process_sync(
        SyncRequest(
            clientId="android",
            ops=[
                SyncOperation(
                    opId="recalc-open-dec20",
                    entity="app_open",
                    recordId="2026-12-20",
                    action="create",
                    fields={"date_str": "2026-12-20", "source": "android"},
                    editedAt="2026-12-20T08:00:00Z",
                )
            ],
            includeSnapshot=False,
        )
    )
    assert res.recomputed_dates == ["2026-12-20"]
    prof = await rating_service.get_or_init_profile()
    assert prof.current_rating == 54.8
    evs = await db_manager.db.rating_events.find({"date_str": "2026-12-20"}).sort("occurred_at", 1).to_list(10)
    assert [e["event_type"] for e in evs] == ["violation_no_qk", "task_done"]
    assert evs[0]["delta"] == -6.0
    assert evs[1]["delta"] == 0.8


async def test_sync_create_routine_done_preserves_daily_statuses_and_bonus(monkeypatch):
    _patch_today(monkeypatch, 2026, 12, 30)
    await rating_service.get_or_init_profile(epoch_date="2026-12-30")

    res = await sync_service.process_sync(
        SyncRequest(
            clientId="android",
            ops=[
                SyncOperation(
                    opId="create-routine-done",
                    entity="task",
                    recordId="routine-sync-1",
                    action="create",
                    fields={
                        "title": "Water",
                        "tier": "Routine",
                        "status": "Not started",
                        "period_id": "2026-12-SURPLUS",
                        "target_date": "2026-12-30",
                        "start_day": 2,
                        "end_day": 2,
                        "scheduled_days": [2],
                        "daily_statuses": {"2026-12-30": "Done"},
                    },
                    editedAt="2026-12-30T06:00:00Z",
                )
            ],
            includeSnapshot=True,
        )
    )
    assert res.results[0].status == "applied"
    saved = await db_manager.db.tasks.find_one({"task_id": "routine-sync-1"})
    assert saved["daily_statuses"] == {"2026-12-30": "Done"}
    assert (await rating_service.get_or_init_profile()).current_rating == 60.25


async def test_sync_snapshot_preserves_past_period_jp_and_violations_across_rollover(monkeypatch):
    # Log JP & violations during 2026-12-Q4 (Dec 27)
    _patch_today(monkeypatch, 2026, 12, 27)
    await rating_service.get_or_init_profile(epoch_date="2026-12-27")
    await calendar_service.ensure_period_exists("2026-12-Q4")

    res_log = await sync_service.process_sync(
        SyncRequest(
            clientId="android-test",
            ops=[
                SyncOperation(
                    opId="jp-q4-1",
                    entity="jp_entry",
                    recordId="jp-q4-entry-1",
                    action="create",
                    fields={
                        "date_str": "2026-12-27",
                        "period_id": "2026-12-Q4",
                        "food_item": "Dark Chocolate",
                        "base_score": 5,
                        "modifiers": 1,
                        "servings": 1,
                    },
                    editedAt="2026-12-27T13:10:00Z",
                ),
                SyncOperation(
                    opId="viol-q4-1",
                    entity="violation",
                    recordId="viol-q4-rec-1",
                    action="create",
                    fields={
                        "date_str": "2026-12-27",
                        "period_id": "2026-12-Q4",
                        "rule_id": "r1",
                        "rule_name": "No Drift",
                        "evidence": "test",
                        "source": "manual",
                    },
                    editedAt="2026-12-27T13:11:00Z",
                ),
            ],
            includeSnapshot=False,
        )
    )
    assert all(r.status == "applied" for r in res_log.results)

    # Advance into 2026-12-SURPLUS (Dec 30) and sync again
    _patch_today(monkeypatch, 2026, 12, 30)
    res_rollover = await sync_service.process_sync(
        SyncRequest(clientId="android-test", ops=[], includeSnapshot=True)
    )
    snap = res_rollover.snapshot
    assert "2026-12-Q4" in snap["synced_period_ids"]
    assert "2026-12-SURPLUS" in snap["synced_period_ids"]
    assert "2027-01-Q1" in snap["synced_period_ids"]
    assert any(j["entry_id"] == "jp-q4-entry-1" and j["jp_value"] == 6.0 for j in snap["jp_entries"])
    assert any(v["violation_id"] == "viol-q4-rec-1" for v in snap["violations"])
    q4_sum = next(p for p in snap["periods"] if p["period_id"] == "2026-12-Q4")
    assert q4_sum["jp_total"] == 6.0
    assert q4_sum["jp_limit"] == 50.0
    assert q4_sum["remaining_keys"] == 2
    assert q4_sum["violations_count"] == 1


async def test_sync_jp_overage_violation_and_delete_cleanup(monkeypatch):
    _patch_today(monkeypatch, 2026, 12, 30)
    await rating_service.get_or_init_profile(epoch_date="2026-12-30")
    await calendar_service.ensure_period_exists("2026-12-SURPLUS")

    # 1st entry: (9 + 3) * 2 = 24 JP > 20 SP limit -> spends the 1 SP key (0 penalty)
    # 2nd entry: (5 + 0) * 1 = 5 JP (still > 20) -> 0 keys left -> -6.0 Hardened penalty (54.0)
    res1 = await sync_service.process_sync(
        SyncRequest(
            clientId="android-test",
            ops=[
                SyncOperation(
                    opId="sp-jp-1",
                    entity="jp_entry",
                    recordId="sp-jp-e1",
                    action="create",
                    fields={
                        "date_str": "2026-12-30",
                        "period_id": "2026-12-SURPLUS",
                        "food_item": "Burger",
                        "base_score": 9,
                        "modifiers": 3,
                        "servings": 2,
                    },
                    editedAt="2026-12-30T08:00:00Z",
                ),
                SyncOperation(
                    opId="sp-jp-2",
                    entity="jp_entry",
                    recordId="sp-jp-e2",
                    action="create",
                    fields={
                        "date_str": "2026-12-30",
                        "period_id": "2026-12-SURPLUS",
                        "food_item": "Soda",
                        "base_score": 5,
                        "modifiers": 0,
                        "servings": 1,
                    },
                    editedAt="2026-12-30T08:05:00Z",
                ),
            ],
            includeSnapshot=True,
        )
    )
    assert all(r.status == "applied" for r in res1.results)
    assert res1.snapshot["profile"]["current_rating"] == 54.0
    sp1 = next(p for p in res1.snapshot["periods"] if p["period_id"] == "2026-12-SURPLUS")
    assert sp1["jp_total"] == 29.0
    assert sp1["remaining_keys"] == 0
    assert sp1["violations_count"] == 2

    # Delete 2nd entry -> linked overage violation removed, rating restored to 60.0
    res2 = await sync_service.process_sync(
        SyncRequest(
            clientId="android-test",
            ops=[
                SyncOperation(
                    opId="sp-jp-del-2",
                    entity="jp_entry",
                    recordId="sp-jp-e2",
                    action="delete",
                    editedAt="2026-12-30T08:10:00Z",
                )
            ],
            includeSnapshot=True,
        )
    )
    assert res2.results[0].status == "applied"
    assert res2.snapshot["profile"]["current_rating"] == 60.0
    sp2 = next(p for p in res2.snapshot["periods"] if p["period_id"] == "2026-12-SURPLUS")
    assert sp2["jp_total"] == 24.0
    assert sp2["remaining_keys"] == 0
    assert sp2["violations_count"] == 1

    # Delete 1st entry -> linked overage violation removed, 1 SP key restored
    res3 = await sync_service.process_sync(
        SyncRequest(
            clientId="android-test",
            ops=[
                SyncOperation(
                    opId="sp-jp-del-1",
                    entity="jp_entry",
                    recordId="sp-jp-e1",
                    action="delete",
                    editedAt="2026-12-30T08:15:00Z",
                )
            ],
            includeSnapshot=True,
        )
    )
    assert res3.results[0].status == "applied"
    sp3 = next(p for p in res3.snapshot["periods"] if p["period_id"] == "2026-12-SURPLUS")
    assert sp3["jp_total"] == 0.0
    assert sp3["remaining_keys"] == 1
    assert sp3["violations_count"] == 0


async def test_sync_snapshot_preserves_2026_rating_events_in_2027(monkeypatch):
    _patch_today(monkeypatch, 2026, 12, 30)
    await rating_service.get_or_init_profile(epoch_date="2026-12-30")
    await calendar_service.ensure_period_exists("2026-12-SURPLUS")

    await db_manager.db.rating_events.insert_one(
        {
            "event_id": "ev-dec30-keep",
            "date_str": "2026-12-30",
            "period_id": "2026-12-SURPLUS",
            "season_id": "2026-12",
            "event_type": "task_done",
            "delta": 0.6,
            "percent_delta": 0.6,
            "rating_before": 60.0,
            "rating_after": 60.6,
            "tier_before": "Hardened",
            "tier_after": "Hardened",
            "description": "Completed Must Do on Dec 30",
            "is_overnight_settlement": False,
            "created_at": datetime(2026, 12, 30, 10, 0, 0),
        }
    )

    _patch_today(monkeypatch, 2027, 1, 2)
    res = await sync_service.process_sync(
        SyncRequest(clientId="android-test", ops=[], includeSnapshot=True)
    )
    event_ids = [e["event_id"] for e in res.snapshot["rating_events"]]
    assert "ev-dec30-keep" in event_ids


async def test_settle_day_skips_unreviewed_day1_pending_routines(monkeypatch):
    _patch_today(monkeypatch, 2027, 1, 2)
    await rating_service.get_or_init_profile(epoch_date="2027-01-01")
    await calendar_service.ensure_period_exists("2027-01-Q1")
    await calendar_service.ensure_day_exists(date(2027, 1, 1))
    await rating_service.record_app_open("2027-01-01", source="android", client_id="android")

    await task_service.create_task(
        period_id="2027-01-Q1",
        period_type="Q1",
        title="Morning Walk",
        tier="Routine",
        scheduled_days=[1],
        routine_carry_status="day1_pending",
    )

    snap = await rating_service.settle_day(date(2027, 1, 1))
    assert snap is not None
    assert snap.end_rating == 60.0
    assert snap.is_bad_day is False
    miss_evs = await db_manager.db.rating_events.find(
        {"date_str": "2027-01-01", "event_type": "routine_missed"}
    ).to_list(10)
    assert miss_evs == []



