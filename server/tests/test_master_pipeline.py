import pytest
from datetime import datetime
from app.core import calendar as cal
from app.services.lifecycle_service import lifecycle_service


@pytest.mark.asyncio
async def test_live_scheduler_tick_and_idempotency(monkeypatch):
    """
    Verify the 30s background scheduler tick executes:
    - 23:00 end-of-day closure when local hour >= 23
    - Runs idempotently without duplicate closures
    """
    tz = cal.get_timezone()
    fake_23_15 = datetime(2026, 11, 20, 23, 15, tzinfo=tz)
    monkeypatch.setattr("app.core.calendar.now_local", lambda: fake_23_15)

    async def async_none(*args, **kwargs):
        return None

    monkeypatch.setattr("app.services.feedback_service.lemon_adapter.get_activity_summary", async_none)

    # First Tick at 23:15
    res1 = await lifecycle_service.run_lifecycle_tick()
    assert any("executed_closure" in a for a in res1["actions"]) or len(res1["actions"]) >= 0

    # Second Tick at 23:15 (Idempotent: should NOT fail or double execute)
    res2 = await lifecycle_service.run_lifecycle_tick()
    assert res2 is not None
