"""
Comprehensive tests for Task 1:
- Deterministic Rating Engine & Tiers (0-100, start 60)
- Must-First Unlock & Anti-Cheat Date Locks
- Routines (0 gain, miss streak 2x on Day 2, Bad Day = all undone)
- No-Login penalty & app_open tracking
- Per-Quarter/Surplus JP formula (Base + Modifiers) * Servings & QK Shield (max 5)
- Settings next-period-only propagation & manual rules CRUD
- Quarter Decay, QK Bonus, Surplus No-Decay, Seasonal Soft Reset & Psycho -7%
- Day-1 Routine Carry-Over & Period Summary/Notes
- Morning settlement acknowledgement
"""
import pytest
import httpx
from datetime import date, datetime
from app.main import app
from app.core import calendar as cal
from app.services.calendar_service import calendar_service
from app.services.settings_service import settings_service
from app.services.rating_service import rating_service
from app.services.task_service import task_service
from app.services.accountability_service import accountability_service


@pytest.mark.asyncio
async def test_rating_task_gains_must_first_and_anticheat(monkeypatch):
    monkeypatch.setattr("app.core.calendar.today_local", lambda: date(2026, 12, 24))
    await calendar_service.ensure_day_exists(date(2026, 12, 24))
    profile = await rating_service.get_or_init_profile(epoch_date="2026-12-24")
    assert profile.current_rating == 60.0
    assert profile.current_tier == "Hardened"

    must_t = await task_service.create_task(
        period_id="2026-12-Q4",
        period_type="Q4",
        title="Core Must",
        tier="Must Do",
        scheduled_days=[3],  # Dec 24 is Day 3 of Q4
    )
    should_t = await task_service.create_task(
        period_id="2026-12-Q4",
        period_type="Q4",
        title="Hard Should",
        tier="Should Do",
        scheduled_days=[3],
    )
    expired_t = await task_service.create_task(
        period_id="2026-12-Q4",
        period_type="Q4",
        title="Yesterday Only",
        tier="Must Do",
        scheduled_days=[2],  # Dec 23
    )

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(transport=transport, base_url="http://test") as client:
        # 1. Anti-cheat: cannot complete expired task from Dec 23 on Dec 24
        r_exp = await client.put(f"/api/tasks/{expired_t.task_id}/status", json={"status": "Done"})
        assert r_exp.status_code == 400

        # 2. Must-First Unlock: cannot complete Should Do while Must Do is unfinished
        r_locked = await client.put(f"/api/tasks/{should_t.task_id}/status", json={"status": "Done"})
        assert r_locked.status_code == 400

        # 3. Complete Must Do (+0.60 at Hardened -> 60.6)
        r_must = await client.put(f"/api/tasks/{must_t.task_id}/status", json={"status": "Done"})
        assert r_must.status_code == 200
        prof1 = await rating_service.get_or_init_profile()
        assert prof1.current_rating == 60.6

        # 4. Now Should Do unlocks (+0.85 at Hardened -> 61.45)
        r_should = await client.put(f"/api/tasks/{should_t.task_id}/status", json={"status": "Done"})
        assert r_should.status_code == 200
        prof2 = await rating_service.get_or_init_profile()
        assert prof2.current_rating == 61.45

        # 5. Once Done, task stays Done (reopening blocked to prevent point farming)
        r_undo = await client.put(f"/api/tasks/{must_t.task_id}/status", json={"status": "In progress"})
        assert r_undo.status_code == 400
        prof3 = await rating_service.get_or_init_profile()
        assert prof3.current_rating == 61.45


@pytest.mark.asyncio
async def test_routine_miss_never_miss_twice_and_no_login(monkeypatch):
    # Epoch starts Nov 1 (Q1 starts 60.0 Hardened)
    await rating_service.get_or_init_profile(epoch_date="2026-11-01")
    await calendar_service.ensure_season_exists(2026, 11)

    await task_service.create_task(
        period_id="2026-11-Q1",
        period_type="Q1",
        title="Morning Walk",
        tier="Routine",
        scheduled_days=[1, 2, 3, 4, 5, 6, 7],
    )

    # Day 1 (Nov 1): app opened, 1 routine missed -> Hardened routine miss (-1.5) -> 58.5 (Violent!)
    await rating_service.record_app_open("2026-11-01", "web")
    snap1 = await rating_service.settle_day(date(2026, 11, 1))
    assert snap1 is not None
    assert snap1.end_rating == 58.5
    assert snap1.end_tier == "Violent"
    assert snap1.is_bad_day is True  # All 1 routine undone

    # Day 2 (Nov 2): app opened, adjacent miss -> 2x Violent penalty (2 * -1.0 = -2.0) -> 56.5
    await rating_service.record_app_open("2026-11-02", "android_pwa")
    snap2 = await rating_service.settle_day(date(2026, 11, 2))
    assert snap2.end_rating == 56.5

    # Day 3 (Nov 3): NOT opened (-3.0 Violent no-login) + 3rd consecutive routine miss returns to 1x (-1.0) = -4.0 -> 52.5
    snap3 = await rating_service.settle_day(date(2026, 11, 3))
    assert snap3.app_opened is False
    assert snap3.end_rating == 52.5


@pytest.mark.asyncio
async def test_jp_formula_per_quarter_and_qk_shield(monkeypatch):
    monkeypatch.setattr("app.core.calendar.today_local", lambda: date(2026, 12, 1))
    await calendar_service.ensure_season_exists(2026, 12)
    await rating_service.get_or_init_profile(epoch_date="2026-12-01")  # 60.0

    # QK counts are locked (3 Quarter / 1 Surplus); attempting to change them raises ValueError
    with pytest.raises(ValueError):
        await settings_service.update_settings(quarter_initial_keys=5)
    with pytest.raises(ValueError):
        await settings_service.update_settings(quarter_initial_keys=6)
    with pytest.raises(ValueError):
        await settings_service.update_settings(surplus_initial_keys=2)

    await settings_service.update_settings(
        quarter_jp_limit=30.0,
        surplus_jp_limit=15.0,
    )
    # Q1 (active) must retain initial 50 JP & 3 QK; Q2 (future) gets 30 JP & fixed 3 QK
    q1_doc = await calendar_service.db.quarters.find_one({"quarter_id": "2026-12-Q1"})
    q2_doc = await calendar_service.db.quarters.find_one({"quarter_id": "2026-12-Q2"})
    assert q1_doc["jp_limit"] == 50.0 and q1_doc["remaining_keys"] == 3
    assert q2_doc["jp_limit"] == 30.0 and q2_doc["remaining_keys"] == 3

    # Day 1: (8 + 2) * 3 = 30 JP (within 50 limit)
    e1, s1 = await accountability_service.add_junk_point_entry(
        date_str="2026-12-01",
        period_id="2026-12-Q1",
        food_item="Loaded Burger",
        base_score=8.0,
        modifiers=2.0,
        servings=3.0,
    )
    assert e1.jp_value == 30.0
    assert s1.accumulated_jp == 30.0
    assert s1.remaining_jp == 20.0
    assert await accountability_service.get_quarter_keys_balance("2026-12-Q1") == 3

    # Day 3: +25 JP -> 55 JP across Q1 (exceeds 50 -> Violation -> spends QK #1, 0 rating penalty)
    e2, s2 = await accountability_service.add_junk_point_entry(
        date_str="2026-12-03",
        period_id="2026-12-Q1",
        food_item="Pizza",
        base_score=9.0,
        modifiers=3.5,
        servings=2.0,
    )
    assert e2.exceeded_limit is True
    assert s2.is_exceeded is True
    assert await accountability_service.get_quarter_keys_balance("2026-12-Q1") == 2
    assert (await rating_service.get_or_init_profile()).current_rating == 60.0

    # Burn remaining 2 keys via manual violations (0 rating loss while keys > 0)
    await accountability_service.record_violation("no_games", "2026-12-04", "2026-12-Q1", "Played game 1")
    await accountability_service.record_violation("no_games", "2026-12-05", "2026-12-Q1", "Played game 2")
    assert await accountability_service.get_quarter_keys_balance("2026-12-Q1") == 0
    assert (await rating_service.get_or_init_profile()).current_rating == 60.0

    # Now QK == 0: violation at Hardened eats -6.0 -> 54.0 (Violent);
    # next JP overage entry at Violent eats -4.0 -> 50.0
    await accountability_service.record_violation("no_games", "2026-12-06", "2026-12-Q1", "Played game 3")
    assert (await rating_service.get_or_init_profile()).current_rating == 54.0

    await accountability_service.add_junk_point_entry(
        date_str="2026-12-06",
        period_id="2026-12-Q1",
        food_item="Soda",
        base_score=5.0,
        modifiers=0.0,
        servings=1.0,
    )
    assert (await rating_service.get_or_init_profile()).current_rating == 50.0


@pytest.mark.asyncio
async def test_quarter_decay_surplus_no_decay_and_seasonal_reset():
    # Set starting profile at 85 (Professional) on Nov 1
    await rating_service.get_or_init_profile(epoch_date="2026-11-01")
    await rating_service.db.profile_state.update_one(
        {"profile_id": "default"},
        {"$set": {"current_rating": 85.0, "current_tier": "Professional", "current_percent": 85.0}},
    )
    await calendar_service.ensure_season_exists(2026, 11)  # 30 days -> Q1..Q4 + SURPLUS

    # Settle Q1 (Nov 1..7) with app opens and no misses.
    # STRICT ORDER (GAINS FIRST -> LOSSES AFTER -> DECAY AFTER):
    #   Day 7 at 85.0 (Pro): 3 unused QKs (+2.0% each = +6.0 Pro -> 91.0 Pro) -> decay (-10.0 Pro) = 81.0 (Pro)
    for day_num in range(1, 8):
        d = date(2026, 11, day_num)
        await rating_service.record_app_open(cal.format_date(d), "web")
        await rating_service.settle_day(d)

    q1_doc = await calendar_service.db.quarters.find_one({"quarter_id": "2026-11-Q1"})
    assert q1_doc["end_rating"] == 81.0
    assert q1_doc["end_tier"] == "Professional"

    # Jump rating to 80 and test Q4 -> Surplus (NO weekly decay) and Surplus -> Dec Season Reset (Pro -> 70.0!)
    for day_num in range(8, 29):
        d = date(2026, 11, day_num)
        await rating_service.record_app_open(cal.format_date(d), "web")
        await rating_service.settle_day(d)

    # Set exact 82.0 before Nov 28 closes Q4 so we check Q4->Surplus has NO weekly decay (only +9 QK -> 91.0)
    # Wait: Nov 28 already settled in loop; check Nov 29..30 (Surplus)
    # Instead verify Surplus end -> Season end snapshot vs post-reset state:
    # Nov 29 & 30 (Surplus): both opened so Nov 30 ends in Professional (82.0 + 2.0 QK = 84.0)
    # and seasonal soft reset drops Pro -> Hardened midpoint (70.0).
    await rating_service.record_app_open("2026-11-29", "web")
    surplus_snap = await rating_service.settle_day(date(2026, 11, 29))
    assert surplus_snap.end_rating == 82.0
    await rating_service.record_app_open("2026-11-30", "web")
    nov30_snap = await rating_service.settle_day(date(2026, 11, 30))

    nov_season = await calendar_service.db.seasons.find_one({"season_id": "2026-11"})
    # Nov 30 snapshot & Nov season record the pre-reset closing rating (Pro 84.0)
    assert nov30_snap.end_rating == 84.0
    assert nov_season["end_rating"] == nov30_snap.end_rating
    assert nov_season["end_tier"] == "Professional"
    # Profile after Nov 30 seasonal reset dropped 1 tier to Hardened midpoint = 70.0!
    post_reset = await rating_service.get_or_init_profile()
    assert post_reset.current_rating == 70.0
    assert post_reset.current_tier == "Hardened"

    # Check morning settlement notification queue & ack
    morning = await rating_service.get_morning_settlement()
    assert morning["has_pending"] is True
    assert len(morning["events"]) > 0
    acked = await rating_service.acknowledge_morning_settlement()
    assert acked == len(morning["events"])
    assert (await rating_service.get_morning_settlement())["has_pending"] is False


@pytest.mark.asyncio
async def test_psycho_seasonal_decay_7_percent():
    await rating_service.get_or_init_profile(epoch_date="2026-02-28")
    await rating_service.db.profile_state.update_one(
        {"profile_id": "default"},
        {"$set": {"current_rating": 15.0, "current_tier": "Psycho", "current_percent": 15.0}},
    )
    await calendar_service.ensure_season_exists(2026, 2)  # 28-day Feb (no Surplus)
    await rating_service.record_app_open("2026-02-28", "web")
    snap = await rating_service.settle_day(date(2026, 2, 28))
    # Feb 28 Q4 ends with 3 unused QKs at Psycho (3 * +3.5 = +10.5 -> 25.5, still Psycho, NO weekly decay at season end)
    assert snap.end_rating == 25.5
    # Seasonal reset for Psycho: constant -7% -> 25.5 - 7 = 18.5
    post_reset = await rating_service.get_or_init_profile()
    assert post_reset.current_rating == 18.5
    assert post_reset.current_tier == "Psycho"


@pytest.mark.asyncio
async def test_routine_all_done_daily_bonus_and_revert(monkeypatch):
    monkeypatch.setattr("app.core.calendar.today_local", lambda: date(2026, 12, 24))
    await calendar_service.ensure_day_exists(date(2026, 12, 24))
    await rating_service.get_or_init_profile(epoch_date="2026-12-24")  # 60.0

    r1 = await task_service.create_task(
        period_id="2026-12-Q4", period_type="Q4", title="Hydrate", tier="Routine", scheduled_days=[3]
    )
    r2 = await task_service.create_task(
        period_id="2026-12-Q4", period_type="Q4", title="Walk", tier="Routine", scheduled_days=[3]
    )

    # 1 of 2 done -> 0 bonus
    await task_service.update_task_status(r1.task_id, "Done")
    assert (await rating_service.get_or_init_profile()).current_rating == 60.0

    # 2 of 2 done -> +0.25% Hardened bonus (60.25)
    await task_service.update_task_status(r2.task_id, "Done")
    assert (await rating_service.get_or_init_profile()).current_rating == 60.25

    # Uncheck 1 -> reverts -0.25% (60.0)
    await task_service.update_task_status(r2.task_id, "Not started")
    assert (await rating_service.get_or_init_profile()).current_rating == 60.0

    # Re-complete -> +0.25% again (60.25)
    await task_service.update_task_status(r2.task_id, "Done")
    assert (await rating_service.get_or_init_profile()).current_rating == 60.25

    # Adding a 3rd undone routine today reverts -0.25% (60.0)
    r3 = await task_service.create_task(
        period_id="2026-12-Q4", period_type="Q4", title="Stretch", tier="Routine", scheduled_days=[3]
    )
    assert (await rating_service.get_or_init_profile()).current_rating == 60.0

    # Deleting that 3rd undone routine restores +0.25% (60.25)
    await task_service.delete_task(r3.task_id)
    assert (await rating_service.get_or_init_profile()).current_rating == 60.25


@pytest.mark.asyncio
async def test_day1_routine_carryover_and_period_summary_notes():
    await calendar_service.ensure_season_exists(2026, 12)
    # Q1 has a Routine, a Must Do, and a Should Do
    await task_service.create_task("2026-12-Q1", "Morning Run", "Q1", tier="Routine", scheduled_days=[1, 2, 3, 4, 5, 6, 7])
    await task_service.create_task("2026-12-Q1", "Evening Read", "Q1", tier="Routine", scheduled_days=[1, 2, 3, 4, 5, 6, 7])
    await task_service.create_task("2026-12-Q1", "Q1 Must", "Q1", tier="Must Do", scheduled_days=[1])

    # Enter Q2: ONLY routines appear on Day 1 (scheduled_days=[1], day1_pending)
    carried = await task_service.ensure_day1_routine_carryover("2026-12-Q2")
    assert len(carried) == 2
    assert all(t.scheduled_days == [1] and t.routine_carry_status == "day1_pending" for t in carried)

    # Keep Morning Run (expands D1..D7), Remove Evening Read
    kept = await task_service.decide_day1_routine(carried[0].task_id, "keep", title="Morning 5K")
    assert kept.title == "Morning 5K"
    assert kept.scheduled_days == [1, 2, 3, 4, 5, 6, 7]
    assert kept.routine_carry_status == "kept"

    await task_service.decide_day1_routine(carried[1].task_id, "remove")

    # Day 1 of Q2 (Dec 8) has Morning 5K; Day 2 of Q2 (Dec 9) also has Morning 5K, NOT Evening Read
    d2_tasks = await task_service.get_tasks_for_day("2026-12-09")
    assert [t.title for t in d2_tasks] == ["Morning 5K"]

    # Update & read Period Summary and Notes
    updated_sum = await calendar_service.update_period_notes(
        "2026-12-Q2",
        notes="Focus on consistency.",
        summary_notes="Strong transition week.",
    )
    assert updated_sum["notes"] == "Focus on consistency."
    assert updated_sum["summary_notes"] == "Strong transition week."
    assert updated_sum["tasks_total"] == 1


@pytest.mark.asyncio
async def test_settings_rating_and_summary_http_endpoints(monkeypatch):
    monkeypatch.setattr("app.core.calendar.today_local", lambda: date(2026, 12, 24))
    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(transport=transport, base_url="http://test") as client:
        # Profile & app open
        r_open = await client.post("/api/rating/app-open", json={"date_str": "2026-12-24", "source": "web"})
        assert r_open.status_code == 200
        r_prof = await client.get("/api/rating/profile")
        assert r_prof.status_code == 200
        assert r_prof.json()["current_tier"] == "Hardened"

        # Settings validation (QK locked at 3 / 1) & JP limit update
        r_bad = await client.put("/api/settings", json={"quarter_initial_keys": 6})
        assert r_bad.status_code == 400
        r_bad4 = await client.put("/api/settings", json={"quarter_initial_keys": 4})
        assert r_bad4.status_code == 400
        r_cfg = await client.put("/api/settings", json={"quarter_jp_limit": 40})
        assert r_cfg.status_code == 200
        assert r_cfg.json()["quarter_jp_limit"] == 40
        assert r_cfg.json()["quarter_initial_keys"] == 3

        # Manual rules CRUD
        r_rule = await client.post("/api/settings/rules", json={"name": "No Movies", "description": "No movies on weekdays"})
        assert r_rule.status_code == 200
        rule_id = r_rule.json()["rule_id"]
        r_rules = await client.get("/api/settings/rules")
        assert any(r["rule_id"] == rule_id for r in r_rules.json())
        r_del = await client.delete(f"/api/settings/rules/{rule_id}")
        assert r_del.status_code == 200

        # JP 4-field formula endpoint + period summary/notes
        r_jp = await client.post(
            "/api/accountability/junk-points",
            json={"food_item": "Fries", "base_score": 7, "modifiers": 1.5, "servings": 2, "date_str": "2026-12-24"},
        )
        assert r_jp.status_code == 200
        assert r_jp.json()["entry"]["jp_value"] == 17.0

        r_notes = await client.put(
            "/api/calendar/period/2026-12-Q4/notes",
            json={
                "notes": "Q4 field notes",
                "summary_notes": "Q4 review",
                "notice_items": [{"id": "n1", "text": "Sleep before 11 PM"}],
                "insight_items": [{"id": "i1", "text": "Mornings are highest output"}],
            },
        )
        assert r_notes.status_code == 200
        assert r_notes.json()["notes"] == "Q4 field notes"
        assert r_notes.json()["jp_total"] == 17.0
        assert [n["text"] for n in r_notes.json()["notice_items"]] == ["Sleep before 11 PM"]
        assert [i["text"] for i in r_notes.json()["insight_items"]] == ["Mornings are highest output"]

        # Notes persist across other Quarters & Surplus Periods, while Insights & Summary stay contained
        r_surplus = await client.get("/api/calendar/period/2026-12-SURPLUS/summary")
        assert r_surplus.status_code == 200
        assert r_surplus.json()["notes"] == "Q4 field notes"
        assert [n["text"] for n in r_surplus.json()["notice_items"]] == ["Sleep before 11 PM"]
        assert r_surplus.json()["summary_notes"] == ""
        assert r_surplus.json()["insight_items"] == []

        r_next_q = await client.get("/api/calendar/period/2027-01-Q1/summary")
        assert r_next_q.status_code == 200
        assert [n["text"] for n in r_next_q.json()["notice_items"]] == ["Sleep before 11 PM"]
        assert r_next_q.json()["summary_notes"] == ""
        assert r_next_q.json()["insight_items"] == []

        # Clearing notes in another period clears them everywhere without resurrecting old period data
        r_clear = await client.put("/api/calendar/period/2027-01-Q1/notes", json={"notice_items": []})
        assert r_clear.status_code == 200
        r_q4_after = await client.get("/api/calendar/period/2026-12-Q4/summary")
        assert r_q4_after.json()["notice_items"] == []
        assert r_q4_after.json()["summary_notes"] == "Q4 review"
        assert [i["text"] for i in r_q4_after.json()["insight_items"]] == ["Mornings are highest output"]

        r_hist = await client.get("/api/rating/history")
        assert r_hist.status_code == 200
        r_heat = await client.get("/api/rating/heatmap?year=2026")
        assert r_heat.status_code == 200
        for item in r_heat.json():
            assert "net_delta" in item and "period_delta" in item


@pytest.mark.asyncio
async def test_global_notes_migration_picks_latest_and_scopes_insights_summary():
    from datetime import datetime
    from app.core.database import db_manager

    await calendar_service.ensure_period_exists("2026-12-Q3")
    await calendar_service.ensure_period_exists("2026-12-Q4")
    await calendar_service.ensure_period_exists("2026-12-SURPLUS")

    await db_manager.db.quarters.update_one(
        {"quarter_id": "2026-12-Q3"},
        {
            "$set": {
                "notice_items": [{"id": "old", "text": "Old note", "created_at": "2026-12-15T10:00:00"}],
                "insight_items": [{"id": "q3i", "text": "Q3 insight", "created_at": "2026-12-15T10:00:00"}],
                "summary_notes": "Q3 summary",
                "field_timestamps.notice_items": datetime(2026, 12, 15, 10, 0, 0),
            }
        },
    )
    await db_manager.db.quarters.update_one(
        {"quarter_id": "2026-12-Q4"},
        {
            "$set": {
                "notice_items": [{"id": "new", "text": "Active note", "created_at": "2026-12-25T15:20:00"}],
                "insight_items": [{"id": "q4i", "text": "Q4 insight", "created_at": "2026-12-25T14:00:00"}],
                "summary_notes": "Q4 summary",
                "field_timestamps.notice_items": datetime(2026, 12, 25, 15, 20, 0),
            }
        },
    )

    q3 = await calendar_service.get_period_summary("2026-12-Q3")
    q4 = await calendar_service.get_period_summary("2026-12-Q4")
    sp = await calendar_service.get_period_summary("2026-12-SURPLUS")

    assert [n["text"] for n in q3["notice_items"]] == ["Active note"]
    assert [n["text"] for n in q4["notice_items"]] == ["Active note"]
    assert [n["text"] for n in sp["notice_items"]] == ["Active note"]

    assert [i["text"] for i in q3["insight_items"]] == ["Q3 insight"]
    assert q3["summary_notes"] == "Q3 summary"
    assert [i["text"] for i in q4["insight_items"]] == ["Q4 insight"]
    assert q4["summary_notes"] == "Q4 summary"
    assert sp["insight_items"] == []
    assert sp["summary_notes"] == ""


@pytest.mark.asyncio
async def test_strict_gains_losses_decay_order_tier_boundary():
    """
    Verify GAINS FIRST -> LOSSES AFTER -> DECAY AFTER when every phase crosses a tier boundary.
    On 2026-11-07 (Q1 close), start at 60.0 (Hardened) with:
      - 1 Routine scheduled & Done (+0.25 Hardened)
      - 3 unused QKs (+7.5 Hardened)
      - No app login (-4.0 Hardened)
      - 1 expired Must Do task missed (-2.0 Hardened)
      - Q1 quarterly decay (-8.0 Hardened)
    Gains first:  60.0 + 0.25 (routine_all_done) = 60.25 -> + 7.5 (qk_bonus) = 67.75 (Hardened)
    Losses after: 67.75 - 4.0 (no_login) = 63.75 -> - 2.0 (task_missed) = 61.75 (Hardened)
    Decay after:  61.75 - 8.0 (quarterly_decay) = 53.75 (Violent)
    """
    await rating_service.get_or_init_profile(epoch_date="2026-11-07")
    await calendar_service.ensure_season_exists(2026, 11)

    r_task = await task_service.create_task(
        period_id="2026-11-Q1",
        period_type="Q1",
        title="Hydrate",
        tier="Routine",
        scheduled_days=[7],
    )
    await task_service.update_task_status(r_task.task_id, "Done", date_str="2026-11-07")
    # Remove live routine_all_done so settle_day executes ALL 3 phases itself
    await rating_service.db.rating_events.delete_many({"source_id": "routine_day:2026-11-07"})
    await rating_service.db.profile_state.update_one(
        {"profile_id": "default"},
        {"$set": {"current_rating": 60.0, "current_tier": "Hardened", "current_percent": 60.0}},
    )

    await task_service.create_task(
        period_id="2026-11-Q1",
        period_type="Q1",
        title="Unfinished Must",
        tier="Must Do",
        scheduled_days=[7],
    )

    snap = await rating_service.settle_day(date(2026, 11, 7))
    assert snap is not None
    assert snap.end_rating == 53.75
    assert snap.end_tier == "Violent"

    events = await rating_service.db.rating_events.find(
        {"date_str": "2026-11-07"}
    ).sort("created_at", 1).to_list(length=20)
    event_types = [e["event_type"] for e in events]
    assert event_types == [
        "routine_all_done",
        "qk_bonus",
        "no_login",
        "task_missed",
        "quarterly_decay",
    ]


@pytest.mark.asyncio
async def test_delete_violation_restores_qk_and_rating_on_today(monkeypatch):
    monkeypatch.setattr("app.core.calendar.today_local", lambda: date(2026, 12, 24))
    await calendar_service.ensure_season_exists(2026, 12)
    await rating_service.get_or_init_profile(epoch_date="2026-12-24")  # 60.0 Hardened

    v1 = await accountability_service.record_violation("no_games", "2026-12-24", "2026-12-Q4", "1")
    v2 = await accountability_service.record_violation("no_games", "2026-12-24", "2026-12-Q4", "2")
    v3 = await accountability_service.record_violation("no_games", "2026-12-24", "2026-12-Q4", "3")
    v4 = await accountability_service.record_violation("no_games", "2026-12-24", "2026-12-Q4", "4")
    assert await accountability_service.get_quarter_keys_balance("2026-12-Q4") == 0
    assert (await rating_service.get_or_init_profile()).current_rating == 54.0

    # Delete the 0-QK penalty violation -> rating bounces back to 60.0
    assert await accountability_service.delete_violation(v4.violation_id) is True
    assert (await rating_service.get_or_init_profile()).current_rating == 60.0

    # Delete one QK-consuming violation -> 1 QK restored
    assert await accountability_service.delete_violation(v3.violation_id) is True
    assert await accountability_service.get_quarter_keys_balance("2026-12-Q4") == 1
    assert (await rating_service.get_or_init_profile()).current_rating == 60.0


@pytest.mark.asyncio
async def test_rating_history_includes_avg_surplus_live_and_years(monkeypatch):
    monkeypatch.setattr("app.core.calendar.today_local", lambda: date(2026, 12, 30))
    await calendar_service.ensure_season_exists(2026, 12)
    await rating_service.get_or_init_profile(epoch_date="2026-12-26")

    # Seed snapshots across Q4 (2026-12-26..28) and Surplus (2026-12-29)
    for d_str, pid, end_r in [
        ("2026-12-26", "2026-12-Q4", 62.0),
        ("2026-12-27", "2026-12-Q4", 68.0),
        ("2026-12-28", "2026-12-Q4", 74.0),
        ("2026-12-29", "2026-12-SURPLUS", 76.0),
    ]:
        await rating_service.db.daily_rating_snapshots.insert_one({
            "date_str": d_str,
            "period_id": pid,
            "season_id": "2026-12",
            "start_rating": end_r,
            "end_rating": end_r,
            "end_percent": end_r,
            "end_tier": "Hardened",
            "scale_max": 100.0,
            "app_opened": True,
            "is_bad_day": False,
            "events_count": 1,
        })
    await rating_service.db.quarters.update_one(
        {"quarter_id": "2026-12-Q4"},
        {"$set": {"end_rating": 74.0, "end_percent": 74.0, "end_tier": "Hardened"}},
    )
    await rating_service.db.profile_state.update_one(
        {"profile_id": "default"},
        {"$set": {"current_rating": 80.0, "current_percent": 80.0, "current_tier": "Professional"}},
    )

    hist = await rating_service.get_rating_history()
    assert 2026 in hist["years"]
    q_map = {p["id"]: p for p in hist["quarters"]}
    assert "2026-12-Q4" in q_map
    assert "2026-12-SURPLUS" in q_map
    assert q_map["2026-12-Q4"]["avg_rating"] == 68.0
    assert q_map["2026-12-Q4"]["end_rating"] == 74.0
    assert q_map["2026-12-Q4"]["is_live"] is False
    # Live Surplus includes Dec 29 (76.0) + live today (80.0) -> avg 78.0
    assert q_map["2026-12-SURPLUS"]["is_live"] is True
    assert q_map["2026-12-SURPLUS"]["avg_rating"] == 78.0
    assert q_map["2026-12-SURPLUS"]["end_rating"] == 80.0

    # Season 2026-12 includes 62, 68, 74, 76, live 80 -> avg 72.0
    s_map = {p["id"]: p for p in hist["seasons"]}
    assert "2026-12" in s_map
    assert s_map["2026-12"]["avg_rating"] == 72.0
    assert s_map["2026-12"]["avg_tier"] == "Hardened"
    assert s_map["2026-12"]["days_count"] == 5


@pytest.mark.asyncio
async def test_surplus_violations_past_zero_qk_and_idempotent_retry_and_tier_migration(monkeypatch):
    from app.core.database import db_manager

    monkeypatch.setattr("app.core.calendar.today_local", lambda: date(2026, 12, 30))
    await calendar_service.ensure_season_exists(2026, 12)
    await rating_service.get_or_init_profile(epoch_date="2026-12-30")  # 60.0 Hardened

    # Verify legacy tier migration converts Soldier/Reckless/Rogue cleanly (including description text)
    await rating_service.db.profile_state.update_one(
        {"profile_id": "default"},
        {"$set": {"current_tier": "Soldier", "peak_tier": "Reckless"}},
    )
    await rating_service.db.rating_events.insert_one({
        "event_id": "legacy-ev-1",
        "date_str": "2026-12-30",
        "period_id": "2026-12-SURPLUS",
        "season_id": "2026-12",
        "event_type": "task_done",
        "delta": 0.6,
        "percent_delta": 0.6,
        "rating_before": 60.0,
        "rating_after": 60.6,
        "tier_before": "Soldier",
        "tier_after": "Rogue",
        "description": "Legacy Soldier to Reckless to Rogue test",
        "is_overnight_settlement": False,
        "created_at": datetime(2026, 12, 30),
    })
    await db_manager._run_migrations(rating_service.db)
    migrated_p = await rating_service.db.profile_state.find_one({"profile_id": "default"})
    assert migrated_p["current_tier"] == "Hardened"
    assert migrated_p["peak_tier"] == "Violent"
    migrated_ev = await rating_service.db.rating_events.find_one({"event_id": "legacy-ev-1"})
    assert migrated_ev["tier_before"] == "Hardened"
    assert migrated_ev["tier_after"] == "Psycho"
    assert migrated_ev["description"] == "Legacy Hardened to Violent to Psycho test"
    await rating_service.db.rating_events.delete_one({"event_id": "legacy-ev-1"})

    # Reset surplus doc to simulate missing jp_limit/initial_keys (legacy doc shape)
    await rating_service.db.surplus_periods.update_one(
        {"surplus_id": "2026-12-SURPLUS"},
        {"$unset": {"jp_limit": "", "initial_keys": ""}, "$set": {"remaining_keys": 1, "total_violations": 0}},
    )

    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(transport=transport, base_url="http://test") as client:
        # Violation 1: consumes the 1 Surplus key (0 rating loss)
        r1 = await client.post("/api/accountability/violations", json={
            "violation_id": "v-surp-1",
            "rule_id": "r1",
            "rule_name": "No Games",
            "evidence": "1",
            "date_str": "2026-12-30",
            "period_id": "2026-12-SURPLUS",
        })
        assert r1.status_code == 200
        assert r1.json()["qk_spent"] == 1

        # Idempotent retry of v-surp-1 must NOT double-charge or error
        r1_dup = await client.post("/api/accountability/violations", json={
            "violation_id": "v-surp-1",
            "rule_id": "r1",
            "rule_name": "No Games",
            "evidence": "1",
            "date_str": "2026-12-30",
            "period_id": "2026-12-SURPLUS",
        })
        assert r1_dup.status_code == 200
        assert r1_dup.json()["violation_id"] == "v-surp-1"

        # Violation 2 (0 keys remaining!): Hardened loses -6.0 -> 54.0 (Violent)
        r2 = await client.post("/api/accountability/violations", json={
            "violation_id": "v-surp-2",
            "rule_id": "r1",
            "rule_name": "No Games",
            "evidence": "2",
            "date_str": "2026-12-30",
            "period_id": "2026-12-SURPLUS",
        })
        assert r2.status_code == 200
        assert r2.json()["qk_spent"] == 0
        assert r2.json()["rating_penalty"] == 6.0

        # Violation 3 via /api/sync (0 keys remaining!): Violent loses -4.0 -> 50.0
        r3 = await client.post("/api/sync", json={
            "clientId": "android-test",
            "ops": [{
                "opId": "op-surp-v3",
                "entity": "violation",
                "recordId": "v-surp-3",
                "action": "create",
                "fields": {
                    "rule_id": "r1",
                    "rule_name": "No Games",
                    "date_str": "2026-12-30",
                    "period_id": "2026-12-SURPLUS",
                    "evidence": "3",
                    "source": "manual",
                },
                "editedAt": "2026-12-30T11:30:00Z",
            }],
            "includeSnapshot": True,
        })
        assert r3.status_code == 200
        assert r3.json()["results"][0]["status"] == "applied"
        assert len(r3.json()["snapshot"]["violations"]) == 3

        # Reload check: all 3 violations persist, 0 keys left, rating = 50.0 Violent
        acc = (await client.get("/api/accountability/period/2026-12-SURPLUS")).json()
        assert acc["remaining_keys"] == 0
        assert len(acc["violations"]) == 3
        prof = (await client.get("/api/rating/profile")).json()
        assert prof["current_rating"] == 50.0
        assert prof["current_tier"] == "Violent"


@pytest.mark.asyncio
async def test_live_replay_preserves_chronological_order_and_tier_descriptions(monkeypatch):
    """
    Regression test for the Dec 30 bug:
    - Start Dec 30 at 76.55 (Hardened), 1 Surplus key.
    - 08:48Z & 09:54Z: complete 2 Should Dos (+0.85 each -> 78.25 Hardened).
    - 11:55:02Z: violation #1 spends the 1 Surplus key (0 rating loss).
    - 11:55:05Z: violation #2 hits 0 QK at 78.25 (Hardened) -> MUST deduct -6.00 (72.25 Hardened),
      NOT retroactively hoist evening tasks ahead to deduct -10.00 (Professional)!
    - 14:49Z, 16:09Z, 16:09Z: complete 3 Should Dos (+0.85 each -> 74.80 Hardened)
      + routine_all_done (+0.25 Hardened -> 75.05 Hardened).
    - Dec 31 05:20Z: complete 1 Should Do (+0.85 -> 75.90 Hardened).
    - Recompute MUST keep peak_rating=78.25 (Hardened), violation penalty=6.0, and description="(Hardened: ...)".
    - Also verify that if a backdated task pushes the user >= 80 BEFORE the violation,
      recompute updates penalty to 10.0 AND description to "(Professional: ...)".
    """
    from datetime import timezone
    monkeypatch.setattr("app.core.calendar.today_local", lambda: date(2026, 12, 31))
    await calendar_service.ensure_season_exists(2026, 12)
    await rating_service.get_or_init_profile(epoch_date="2026-12-29")
    await rating_service.record_app_open("2026-12-29", "web")
    await rating_service.record_app_open("2026-12-30", "web")
    await rating_service.db.profile_state.update_one(
        {"profile_id": "default"},
        {"$set": {"current_rating": 76.55, "current_tier": "Hardened", "current_percent": 76.55, "peak_rating": 76.55, "peak_percent": 76.55, "peak_tier": "Hardened"}},
    )
    await rating_service.settle_day(date(2026, 12, 29))

    created_early = datetime(2026, 12, 30, 5, 0, 0)
    r_task = await task_service.create_task("2026-12-SURPLUS", "Routine 1", "SURPLUS", tier="Routine", scheduled_days=[2], edited_at=created_early)
    t1 = await task_service.create_task("2026-12-SURPLUS", "Morning 1", "SURPLUS", tier="Should Do", scheduled_days=[2], edited_at=created_early)
    t2 = await task_service.create_task("2026-12-SURPLUS", "Morning 2", "SURPLUS", tier="Should Do", scheduled_days=[2], edited_at=created_early)
    t3 = await task_service.create_task("2026-12-SURPLUS", "Evening 1", "SURPLUS", tier="Should Do", scheduled_days=[2], edited_at=created_early)
    t4 = await task_service.create_task("2026-12-SURPLUS", "Evening 2", "SURPLUS", tier="Should Do", scheduled_days=[2], edited_at=created_early)
    t5 = await task_service.create_task("2026-12-SURPLUS", "Evening 3", "SURPLUS", tier="Should Do", scheduled_days=[2], edited_at=created_early)
    t_today = await task_service.create_task("2026-12-SURPLUS", "Today 1", "SURPLUS", tier="Should Do", scheduled_days=[3], edited_at=created_early)

    # Apply events in exact chronological order via /api/sync
    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(transport=transport, base_url="http://test") as client:
        ops = [
            {"opId": "c1", "entity": "task", "recordId": t1.task_id, "action": "update", "fields": {"status": "Done"}, "editedAt": "2026-12-30T08:48:16Z"},
            {"opId": "c2", "entity": "task", "recordId": t2.task_id, "action": "update", "fields": {"status": "Done"}, "editedAt": "2026-12-30T09:54:12Z"},
            {"opId": "v1", "entity": "violation", "recordId": "v-dec30-1", "action": "create", "fields": {"rule_id": "r1", "rule_name": "No Games", "date_str": "2026-12-30", "period_id": "2026-12-SURPLUS", "evidence": "1"}, "editedAt": "2026-12-30T11:55:02Z"},
            {"opId": "v2", "entity": "violation", "recordId": "v-dec30-2", "action": "create", "fields": {"rule_id": "r1", "rule_name": "No Games", "date_str": "2026-12-30", "period_id": "2026-12-SURPLUS", "evidence": "2"}, "editedAt": "2026-12-30T11:55:05Z"},
            {"opId": "c3", "entity": "task", "recordId": t3.task_id, "action": "update", "fields": {"status": "Done"}, "editedAt": "2026-12-30T14:49:22Z"},
            {"opId": "cr", "entity": "task", "recordId": r_task.task_id, "action": "update", "fields": {"daily_statuses": {"2026-12-30": "Done"}}, "editedAt": "2026-12-30T16:08:52Z"},
            {"opId": "c4", "entity": "task", "recordId": t4.task_id, "action": "update", "fields": {"status": "Done"}, "editedAt": "2026-12-30T16:09:25Z"},
            {"opId": "c5", "entity": "task", "recordId": t5.task_id, "action": "update", "fields": {"status": "Done"}, "editedAt": "2026-12-30T16:09:28Z"},
        ]
        await rating_service.settle_day(date(2026, 12, 30))
        res = await client.post("/api/sync", json={"clientId": "android", "ops": ops, "includeSnapshot": False})
        assert res.status_code == 200
        assert all(r["status"] == "applied" for r in res.json()["results"])

        # Complete today's Should Do (triggers recompute path indirectly too)
        res2 = await client.post("/api/sync", json={
            "clientId": "android",
            "ops": [{"opId": "ct", "entity": "task", "recordId": t_today.task_id, "action": "update", "fields": {"status": "Done"}, "editedAt": "2026-12-31T05:20:36Z"}],
            "includeSnapshot": False,
        })
        assert res2.status_code == 200

    # Explicit repeated recomputes must remain 100% deterministic & preserve Hardened -6.0
    await rating_service.recompute_from_date("2026-12-30")
    await rating_service.recompute_from_date("2026-12-30")

    snap30 = await rating_service.db.daily_rating_snapshots.find_one({"date_str": "2026-12-30"})
    assert snap30["end_rating"] == 75.05
    assert snap30["end_tier"] == "Hardened"

    prof = await rating_service.get_or_init_profile()
    assert prof.current_rating == 75.90
    assert prof.current_tier == "Hardened"
    assert prof.peak_rating == 78.25
    assert prof.peak_tier == "Hardened"

    v2_doc = await rating_service.db.violations.find_one({"violation_id": "v-dec30-2"})
    assert v2_doc["rating_penalty"] == 6.0
    v2_ev = await rating_service.db.rating_events.find_one({"source_id": "v-dec30-2", "event_type": "violation_no_qk"})
    assert v2_ev["delta"] == -6.0
    assert v2_ev["tier_before"] == "Hardened"
    assert v2_ev["description"] == "0 QK penalty (Hardened: No Games)"
    assert v2_ev["occurred_at"] == datetime(2026, 12, 30, 11, 55, 5)

    # Now verify that completing 3 earlier tasks BEFORE 11:55Z legitimately pushes into Pro,
    # and recompute THEN applies -10.0 AND updates description + violations.rating_penalty to 10.0!
    early_tasks = []
    for idx, ts in enumerate(["2026-12-30T06:00:00Z", "2026-12-30T06:10:00Z", "2026-12-30T06:20:00Z"]):
        et = await task_service.create_task("2026-12-SURPLUS", f"Early {idx}", "SURPLUS", tier="Should Do", scheduled_days=[2], edited_at=created_early)
        early_tasks.append((et.task_id, ts))
    async with httpx.AsyncClient(transport=transport, base_url="http://test") as client:
        res_e = await client.post("/api/sync", json={
            "clientId": "android",
            "ops": [
                {"opId": f"e-{i}", "entity": "task", "recordId": tid, "action": "update", "fields": {"status": "Done"}, "editedAt": ts}
                for i, (tid, ts) in enumerate(early_tasks)
            ],
            "includeSnapshot": False,
        })
        assert res_e.status_code == 200

    # Before 11:55Z: 76.55 + 5*0.85 = 80.80 (Professional!) -> violation #2 MUST be -10.00 Pro -> 70.80 (Hardened)
    v2_pro_doc = await rating_service.db.violations.find_one({"violation_id": "v-dec30-2"})
    assert v2_pro_doc["rating_penalty"] == 10.0
    v2_pro_ev = await rating_service.db.rating_events.find_one({"source_id": "v-dec30-2", "event_type": "violation_no_qk"})
    assert v2_pro_ev["delta"] == -10.0
    assert v2_pro_ev["tier_before"] == "Professional"
    assert v2_pro_ev["description"] == "0 QK penalty (Professional: No Games)"


@pytest.mark.asyncio
async def test_deleting_earlier_violation_and_backdated_violation_reassign_qk_chronologically(monkeypatch):
    monkeypatch.setattr("app.core.calendar.today_local", lambda: date(2026, 12, 31))
    await calendar_service.ensure_season_exists(2026, 12)
    await rating_service.get_or_init_profile(epoch_date="2026-12-29")  # 60.0 Hardened
    await rating_service.record_app_open("2026-12-29", "web")
    await rating_service.record_app_open("2026-12-30", "web")
    await rating_service.settle_day(date(2026, 12, 29))

    # Case 1 (unsettled today): v1 takes the 1 Surplus key, v2 pays -6.0.
    # Deleting v1 MUST promote v2 to qk_spent=1 and refund the 6.0 points!
    v1 = await accountability_service.record_violation("r1", "2026-12-31", "2026-12-SURPLUS", "first", edited_at=datetime(2026, 12, 31, 4, 0, 0))
    v2 = await accountability_service.record_violation("r1", "2026-12-31", "2026-12-SURPLUS", "second", edited_at=datetime(2026, 12, 31, 5, 0, 0))
    assert v1.qk_spent == 1 and v2.qk_spent == 0
    assert (await rating_service.get_or_init_profile()).current_rating == 54.0

    await accountability_service.delete_violation(v1.violation_id)
    v2_after = await rating_service.db.violations.find_one({"violation_id": v2.violation_id})
    assert v2_after["qk_spent"] == 1
    assert v2_after["rating_penalty"] == 0.0
    assert await accountability_service.get_quarter_keys_balance("2026-12-SURPLUS") == 0
    assert (await rating_service.get_or_init_profile()).current_rating == 60.0

    # Case 2 (backdated violation on settled Dec 30): takes the 1 key chronologically,
    # pushing v2 (on Dec 31) to 0 QK (-6.0 at Hardened -> 54.0)!
    await rating_service.settle_day(date(2026, 12, 30))
    transport = httpx.ASGITransport(app=app)
    async with httpx.AsyncClient(transport=transport, base_url="http://test") as client:
        res = await client.post("/api/sync", json={
            "clientId": "android",
            "ops": [{
                "opId": "backdated-v0",
                "entity": "violation",
                "recordId": "v-dec30-early",
                "action": "create",
                "fields": {"rule_id": "r1", "rule_name": "No Games", "date_str": "2026-12-30", "period_id": "2026-12-SURPLUS", "evidence": "early"},
                "editedAt": "2026-12-30T10:00:00Z",
            }],
            "includeSnapshot": False,
        })
        assert res.status_code == 200

    v0_doc = await rating_service.db.violations.find_one({"violation_id": "v-dec30-early"})
    v2_pushed = await rating_service.db.violations.find_one({"violation_id": v2.violation_id})
    assert v0_doc["qk_spent"] == 1 and v0_doc["rating_penalty"] == 0.0
    assert v2_pushed["qk_spent"] == 0 and v2_pushed["rating_penalty"] == 6.0
    assert (await rating_service.get_or_init_profile()).current_rating == 54.0
    assert await accountability_service.get_quarter_keys_balance("2026-12-SURPLUS") == 0

    # Verify quarter_key_ledger holds exactly 1 active tx pointing to v-dec30-early with balance_after=0
    txs = await rating_service.db.quarter_key_ledger.find({"quarter_id": "2026-12-SURPLUS"}).to_list(length=10)
    assert len(txs) == 1
    assert txs[0]["violation_id"] == "v-dec30-early"
    assert txs[0]["balance_after"] == 0





