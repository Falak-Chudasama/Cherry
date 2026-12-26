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

    # First call applies once (+0.60 at Soldier from 60.0 -> 60.6)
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

    # Dec 20: 60.0 -> no_login (-4.0, Soldier) = 56.0 -> routine_missed (-1.0, Reckless) = 55.0
    # Dec 21 (Q3 close): quarterly decay (-5.0, Reckless) = 50.0 + 3 unused QKs (Reckless: 3 * 3.0 = +9.0) = 59.0
    prof_before = await rating_service.get_or_init_profile()
    assert prof_before.current_rating == 59.0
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

    # After recompute:
    # Dec 20: 60.0 + 0.25 (all routines done, Soldier) = 60.25 (Soldier), zero false penalties
    # Dec 21 (Q3 close): quarterly decay (-8.0, Soldier) = 52.25 (Reckless) + 3 unused QKs (Reckless: +9.0) = 61.25
    prof_after = await rating_service.get_or_init_profile()
    assert prof_after.current_rating == 61.25
    snap20_after = await db_manager.db.daily_rating_snapshots.find_one({"date_str": "2026-12-20"})
    assert snap20_after["app_opened"] is True
    assert snap20_after["is_bad_day"] is False
    assert snap20_after["end_rating"] == 60.25
    snap21_after = await db_manager.db.daily_rating_snapshots.find_one({"date_str": "2026-12-21"})
    assert snap21_after["end_rating"] == 61.25

    # Snapshot should reflect recomputed rating
    assert res.snapshot is not None
    assert res.snapshot["profile"]["current_rating"] == 61.25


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
