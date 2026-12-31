"""
Deterministic Profile, Rating, Heatmap & Settlement Engine for Cherry.

Rules (initial scale 0-100, starting at 60 = Hardened):
- Tiers:
  * Professional: 80 - 100% (#FFE7AE)
  * Hardened:     60 - 79%  (#FFAF5D)
  * Violent:      30 - 59%  (#A662D4)
  * Psycho:        0 - 29%  (#79788D)
- Percentages are ALWAYS % of scale_max (never % of current rating).
- Tasks (tier-scaled: Psycho / Violent / Hardened / Professional):
  * Must Do: +(1.0 | 0.8 | 0.6 | 0.4)% done / -(0.6 | 1.2 | 2.0 | 3.0)% missed
  * Should Do: +(1.5 | 1.15 | 0.85 | 0.6)% done / -(0.3 | 0.6 | 1.0 | 1.5)% missed (Must-First unlocked)
  * Routine: +(0.5 | 0.35 | 0.25 | 0.2)% once/day when ALL scheduled routines are Done (reverts if undone/incomplete added); missed = -(0.5 | 1.0 | 1.5 | 2.5)% by tier, 2x on Day 2 adjacent miss, 1x Day 3+
  * Bad Day: all routine tasks undone (0 extra rating penalty)
  * No-Login: neither laptop nor phone opened that day = -(1.5 | 3.0 | 4.0 | 6.0)% by tier
- QK & Violations:
  * Violation or JP over limit uses 1 QK (0 rating loss) if QK > 0, else -(2 | 4 | 6 | 10)% of scale by tier
  * Unused QK at period end = +(3.5 | 3.0 | 2.5 | 2.0)% per remaining key by tier
- Transitions:
  * Q1->Q2->Q3->Q4: Quarterly decay -(3 | 5 | 8 | 10)% based on ending tier, then unused QK bonus
  * Q4->Surplus: No weekly decay; Q4 unused QK bonus applies
  * Season->Season: Only Seasonal soft reset (no weekly decay):
      Pro -> 70% (Hardened mid), Hardened -> 45% (Violent mid), Violent -> 15% (Psycho mid), Psycho -> -7%
"""
import re
import uuid
import logging
from datetime import date, datetime, timedelta, timezone
from typing import Optional, List, Dict, Any, Tuple
from app.core.database import get_db
from app.core.config import settings as app_config
from app.core import calendar as cal
from app.models.rating_models import (
    TierName,
    RatingEventType,
    TIER_COLORS,
    ProfileStateModel,
    RatingEventModel,
    DailyRatingSnapshotModel,
    AppOpenModel,
    ClientPresenceModel,
)
from app.models.task_models import TaskModel, RoutineOccurrenceModel

logger = logging.getLogger(__name__)

# Tier-scaled percentages (fraction of scale_max)
# Gains diminish as you climb; penalties & decay escalate as you climb.
MUST_DONE_FRAC: Dict[TierName, float] = {
    "Psycho": 0.0100,
    "Violent": 0.0080,
    "Hardened": 0.0060,
    "Professional": 0.0040,
}
MUST_MISS_FRAC: Dict[TierName, float] = {
    "Psycho": 0.0060,
    "Violent": 0.0120,
    "Hardened": 0.0200,
    "Professional": 0.0300,
}
SHOULD_DONE_FRAC: Dict[TierName, float] = {
    "Psycho": 0.0150,
    "Violent": 0.0115,
    "Hardened": 0.0085,
    "Professional": 0.0060,
}
SHOULD_MISS_FRAC: Dict[TierName, float] = {
    "Psycho": 0.0030,
    "Violent": 0.0060,
    "Hardened": 0.0100,
    "Professional": 0.0150,
}

ROUTINE_ALL_DONE_FRAC: Dict[TierName, float] = {
    "Psycho": 0.0050,
    "Violent": 0.0035,
    "Hardened": 0.0025,
    "Professional": 0.0020,
}

ROUTINE_MISS_FRAC: Dict[TierName, float] = {
    "Psycho": 0.0050,
    "Violent": 0.0100,
    "Hardened": 0.0150,
    "Professional": 0.0250,
}

NO_LOGIN_FRAC: Dict[TierName, float] = {
    "Psycho": 0.0150,
    "Violent": 0.0300,
    "Hardened": 0.0400,
    "Professional": 0.0600,
}

QUARTERLY_DECAY_FRAC: Dict[TierName, float] = {
    "Psycho": 0.030,
    "Violent": 0.050,
    "Hardened": 0.080,
    "Professional": 0.100,
}

QK_ZERO_VIOLATION_FRAC: Dict[TierName, float] = {
    "Psycho": 0.020,
    "Violent": 0.040,
    "Hardened": 0.060,
    "Professional": 0.100,
}

# Unused Quarter Key rewards scale higher at lower tiers to aid recovery.
QK_UNUSED_BONUS_FRAC: Dict[TierName, float] = {
    "Psycho": 0.035,
    "Violent": 0.030,
    "Hardened": 0.025,
    "Professional": 0.020,
}

SEASONAL_RESET_TARGET_FRAC: Dict[TierName, float] = {
    "Professional": 0.70,  # Middle of Hardened (60-80)
    "Hardened": 0.45,      # Middle of Violent (30-60)
    "Violent": 0.15,       # Middle of Psycho (0-30)
}
PSYCHO_SEASONAL_DECAY_FRAC = 0.070

PERIOD_CLOSE_EVENT_TYPES = {"quarterly_decay", "seasonal_reset", "qk_bonus"}

GAIN_EVENT_TYPES = {"task_done", "routine_all_done", "qk_bonus"}
LOSS_EVENT_TYPES = {
    "task_uncomplete",
    "routine_all_uncomplete",
    "violation_no_qk",
    "jp_overage_no_qk",
    "no_login",
    "routine_missed",
    "task_missed",
}
DECAY_EVENT_TYPES = {"quarterly_decay", "seasonal_reset"}


def _phase_sort_key(event_type: str) -> int:
    """Strict calculation order: GAINS (0) -> LOSSES (1) -> DECAY (2)."""
    if event_type in GAIN_EVENT_TYPES:
        return 0
    if event_type in LOSS_EVENT_TYPES:
        return 1
    return 2


def _to_naive_utc(dt: Optional[datetime]) -> datetime:
    if dt is None:
        return datetime.utcnow()
    if dt.tzinfo is not None:
        return dt.astimezone(timezone.utc).replace(tzinfo=None)
    return dt


def _safe_mongo_key(raw: str) -> str:
    return re.sub(r"[.$]", "_", raw.strip() or "unknown")


def _infer_client_source(client_id: str, explicit_source: Optional[str] = None) -> str:
    if explicit_source:
        return explicit_source.strip().lower()
    cid = (client_id or "").strip().lower()
    if cid.startswith("android"):
        return "android"
    if cid.startswith("web") or cid.startswith("browser"):
        return "web"
    return cid or "unknown"


def _client_label(client_id: str, source: str) -> str:
    src = source.lower()
    if src == "web":
        return "Web App"
    if src.startswith("android"):
        return "Android App"
    return client_id or source


def clamp_rating(rating: float, scale_min: float = 0.0, scale_max: float = 100.0) -> float:
    return round(max(scale_min, min(scale_max, rating)), 2)


def compute_percent(rating: float, scale_max: float = 100.0) -> float:
    if scale_max <= 0:
        return 0.0
    return round(max(0.0, min(100.0, (rating / scale_max) * 100.0)), 2)


def get_tier_for_rating(rating: float, scale_max: float = 100.0) -> TierName:
    pct = compute_percent(rating, scale_max)
    if pct >= 80.0:
        return "Professional"
    if pct >= 60.0:
        return "Hardened"
    if pct >= 30.0:
        return "Violent"
    return "Psycho"


def get_task_scheduled_dates(task: TaskModel) -> List[date]:
    """Resolve the calendar dates a task is scheduled across within its period."""
    try:
        start_d, end_d = cal.get_period_date_range(task.period_id)
    except Exception:
        if task.target_date:
            return [cal.parse_date(task.target_date)]
        return []

    total_days = (end_d - start_d).days + 1
    days: List[int] = []

    if task.scheduled_days and len(task.scheduled_days) > 0:
        days = sorted({d for d in task.scheduled_days if 1 <= d <= total_days})
    elif task.start_day is not None and task.end_day is not None:
        s = max(1, task.start_day)
        e = min(total_days, task.end_day)
        if s <= e:
            days = list(range(s, e + 1))
    elif task.subtasks:
        sub_days = set()
        for st in task.subtasks:
            if getattr(st, "deleted_at", None):
                continue
            if st.selected_days:
                sub_days.update(d for d in st.selected_days if 1 <= d <= total_days)
            elif st.scheduled_days:
                sub_days.update(d for d in st.scheduled_days if 1 <= d <= total_days)
            elif st.start_day is not None and st.end_day is not None:
                s = max(1, st.start_day)
                e = min(total_days, st.end_day)
                sub_days.update(range(s, e + 1))
        days = sorted(sub_days)

    if days:
        return [start_d + timedelta(days=d_idx - 1) for d_idx in days]

    if task.target_date:
        try:
            td = cal.parse_date(task.target_date)
            if start_d <= td <= end_d:
                return [td]
        except Exception:
            pass

    return cal.get_date_sequence(start_d, end_d)


def get_task_last_scheduled_date(task: TaskModel) -> Optional[date]:
    dates = get_task_scheduled_dates(task)
    return dates[-1] if dates else None


def get_task_status_for_date(task: TaskModel, date_str: str) -> str:
    """
    Resolve a task's effective Kanban status for a specific YYYY-MM-DD calendar date.
    Routine tasks reset to 'Not started' every day they are scheduled for, tracked per-day
    in `daily_statuses`. Falls back to `completed_at` local date only for legacy records.
    """
    tier_l = (task.tier or "").lower()
    if "routine" not in tier_l:
        return task.status
    ds_map = task.daily_statuses or {}
    if date_str in ds_map:
        return ds_map[date_str]
    # Legacy fallback: before daily_statuses existed, a Routine marked Done had scalar status + completed_at
    if task.status == "Done" and task.completed_at is not None and not ds_map:
        ca = task.completed_at
        if isinstance(ca, datetime):
            aware = ca if ca.tzinfo is not None else ca.replace(tzinfo=timezone.utc)
            if cal.format_date(aware.astimezone(cal.get_timezone()).date()) == date_str:
                return "Done"
    return "Not started"


class RatingService:
    @property
    def db(self):
        return get_db()

    async def get_or_init_profile(self, epoch_date: Optional[str] = None) -> ProfileStateModel:
        doc = await self.db.profile_state.find_one({"profile_id": "default"})
        if doc:
            return ProfileStateModel(**doc)

        today_str = epoch_date or cal.format_date(cal.today_local())
        initial_rating = clamp_rating(
            app_config.RATING_INITIAL,
            app_config.RATING_SCALE_MIN,
            app_config.RATING_SCALE_MAX,
        )
        initial_tier = get_tier_for_rating(initial_rating, app_config.RATING_SCALE_MAX)
        initial_pct = compute_percent(initial_rating, app_config.RATING_SCALE_MAX)

        profile = ProfileStateModel(
            profile_id="default",
            current_rating=initial_rating,
            current_tier=initial_tier,
            current_percent=initial_pct,
            scale_min=app_config.RATING_SCALE_MIN,
            scale_max=app_config.RATING_SCALE_MAX,
            peak_rating=initial_rating,
            peak_percent=initial_pct,
            peak_tier=initial_tier,
            rating_epoch_date=today_str,
            last_settled_date=None,
            active_routine_miss_streak=0,
        )
        await self.db.profile_state.update_one(
            {"profile_id": "default"},
            {"$setOnInsert": profile.model_dump()},
            upsert=True,
        )
        fresh = await self.db.profile_state.find_one({"profile_id": "default"})
        return ProfileStateModel(**fresh) if fresh else profile

    async def _get_season_scale(self, season_id: str) -> Tuple[float, float]:
        doc = await self.db.seasons.find_one({"season_id": season_id})
        if doc:
            return float(doc.get("scale_min", 0.0)), float(doc.get("scale_max", 100.0))
        return app_config.RATING_SCALE_MIN, app_config.RATING_SCALE_MAX

    async def _apply_delta(
        self,
        date_str: str,
        period_id: str,
        season_id: str,
        event_type: RatingEventType,
        raw_delta: float,
        description: str,
        source_id: Optional[str] = None,
        is_overnight: bool = False,
        override_rating: Optional[float] = None,
        occurred_at: Optional[datetime] = None,
    ) -> RatingEventModel:
        profile = await self.get_or_init_profile(epoch_date=date_str)
        scale_min, scale_max = await self._get_season_scale(season_id)

        rating_before = profile.current_rating
        tier_before = get_tier_for_rating(rating_before, scale_max)

        target_rating = override_rating if override_rating is not None else (rating_before + raw_delta)
        rating_after = clamp_rating(target_rating, scale_min, scale_max)
        actual_delta = round(rating_after - rating_before, 2)
        pct_delta = round((actual_delta / scale_max) * 100.0, 2) if scale_max > 0 else 0.0
        tier_after = get_tier_for_rating(rating_after, scale_max)
        pct_after = compute_percent(rating_after, scale_max)
        resolved_occurred_at = _to_naive_utc(occurred_at)

        event = RatingEventModel(
            event_id=str(uuid.uuid4()),
            date_str=date_str,
            period_id=period_id,
            season_id=season_id,
            event_type=event_type,
            delta=actual_delta,
            percent_delta=pct_delta,
            rating_before=rating_before,
            rating_after=rating_after,
            tier_before=tier_before,
            tier_after=tier_after,
            source_id=source_id,
            description=description,
            is_overnight_settlement=is_overnight,
            occurred_at=resolved_occurred_at,
        )
        await self.db.rating_events.insert_one(event.model_dump())

        peak_rating = max(profile.peak_rating, rating_after)
        peak_pct = max(profile.peak_percent, pct_after)
        peak_tier = get_tier_for_rating(peak_rating, scale_max)

        await self.db.profile_state.update_one(
            {"profile_id": "default"},
            {
                "$set": {
                    "current_rating": rating_after,
                    "current_tier": tier_after,
                    "current_percent": pct_after,
                    "scale_min": scale_min,
                    "scale_max": scale_max,
                    "peak_rating": peak_rating,
                    "peak_percent": peak_pct,
                    "peak_tier": peak_tier,
                    "updated_at": datetime.utcnow(),
                }
            },
        )
        return event

    # --- App Open & Multi-Client Presence Tracking ---

    async def record_app_open(
        self,
        date_str: Optional[str] = None,
        source: str = "web",
        client_id: Optional[str] = None,
        opened_at: Optional[datetime] = None,
    ) -> AppOpenModel:
        target_str = date_str or cal.format_date(cal.today_local())
        ts = _to_naive_utc(opened_at)
        now = datetime.utcnow()
        norm_source = (source or "web").strip().lower()
        resolved_client_id = (client_id or norm_source).strip()
        safe_key = _safe_mongo_key(resolved_client_id)
        client_field = f"clients.{safe_key}"

        await self.db.app_opens.update_one(
            {"date_str": target_str},
            {
                "$min": {
                    "first_opened_at": ts,
                    f"{client_field}.first_opened_at": ts,
                },
                "$max": {
                    "last_opened_at": ts,
                    f"{client_field}.last_opened_at": ts,
                },
                "$set": {
                    f"{client_field}.client_id": resolved_client_id,
                    f"{client_field}.source": norm_source,
                },
                "$inc": {f"{client_field}.open_count": 1},
                "$addToSet": {"sources": norm_source},
            },
            upsert=True,
        )
        await self.db.days.update_one(
            {"date_str": target_str},
            {
                "$set": {"app_opened": True},
                "$addToSet": {"app_opened_sources": norm_source},
            },
        )

        # Update lifetime client presence without regressing last_login_date on late offline syncs
        existing_presence = await self.db.client_presence.find_one({"client_id": resolved_client_id})
        prev_login_date = existing_presence.get("last_login_date") if existing_presence else None
        next_login_date = target_str if (not prev_login_date or target_str >= prev_login_date) else prev_login_date

        await self.db.client_presence.update_one(
            {"client_id": resolved_client_id},
            {
                "$min": {"first_seen_at": ts},
                "$max": {"last_login_at": ts},
                "$set": {
                    "source": norm_source,
                    "label": _client_label(resolved_client_id, norm_source),
                    "last_login_date": next_login_date,
                    "updated_at": now,
                },
                "$inc": {"login_count": 1},
            },
            upsert=True,
        )

        doc = await self.db.app_opens.find_one({"date_str": target_str})
        return AppOpenModel(**doc)

    async def record_client_sync(
        self,
        client_id: str,
        source: Optional[str] = None,
        synced_at: Optional[datetime] = None,
    ) -> ClientPresenceModel:
        """
        Record that a client synced with the server.
        IMPORTANT: Does NOT fabricate a user login (app_open).
        """
        resolved_client_id = (client_id or "android").strip()
        norm_source = _infer_client_source(resolved_client_id, source)
        ts = _to_naive_utc(synced_at)
        now = datetime.utcnow()

        await self.db.client_presence.update_one(
            {"client_id": resolved_client_id},
            {
                "$min": {"first_seen_at": ts},
                "$max": {"last_sync_at": ts},
                "$set": {
                    "source": norm_source,
                    "label": _client_label(resolved_client_id, norm_source),
                    "updated_at": now,
                },
                "$setOnInsert": {"login_count": 0},
            },
            upsert=True,
        )
        doc = await self.db.client_presence.find_one({"client_id": resolved_client_id})
        return ClientPresenceModel(**doc)

    async def get_client_presence(self) -> List[Dict[str, Any]]:
        cursor = self.db.client_presence.find({}).sort("source", 1)
        items: List[Dict[str, Any]] = []
        async for doc in cursor:
            doc.pop("_id", None)
            items.append(ClientPresenceModel(**doc).model_dump())
        return items

    # --- Live Task & Violation Rating Triggers ---

    async def apply_task_status_change(
        self,
        task: TaskModel,
        was_done: bool,
        is_done: bool,
        date_str: Optional[str] = None,
        occurred_at: Optional[datetime] = None,
    ) -> Optional[RatingEventModel]:
        if was_done == is_done:
            return None

        tier_l = (task.tier or "Must Do").lower()
        if "routine" in tier_l:
            # Routine points are evaluated as a single daily bonus when ALL scheduled routines are Done.
            target_str = date_str or cal.format_date(cal.today_local())
            return await self.sync_daily_routine_bonus(target_str, occurred_at=occurred_at)

        target_str = date_str or cal.format_date(cal.today_local())
        d = cal.parse_date(target_str)
        season_id = cal.get_season_for_day(d)
        _, scale_max = await self._get_season_scale(season_id)
        profile = await self.get_or_init_profile(epoch_date=target_str)
        cur_tier = get_tier_for_rating(profile.current_rating, scale_max)

        if "must" in tier_l:
            base_gain = round(MUST_DONE_FRAC[cur_tier] * scale_max, 2)
            label = "Must Do"
        else:
            base_gain = round(SHOULD_DONE_FRAC[cur_tier] * scale_max, 2)
            label = "Should Do"

        if not was_done and is_done:
            return await self._apply_delta(
                date_str=target_str,
                period_id=task.period_id,
                season_id=season_id,
                event_type="task_done",
                raw_delta=base_gain,
                description=f"Completed {label}: {task.title}",
                source_id=task.task_id,
                is_overnight=False,
                occurred_at=occurred_at,
            )

        # Uncompleting a previously completed task reverses the exact gain earned (including 0 at ceiling)
        last_done = await self.db.rating_events.find_one(
            {"source_id": task.task_id, "event_type": "task_done"},
            sort=[("occurred_at", -1), ("created_at", -1), ("_id", -1)],
        )
        if last_done is not None:
            revert_amount = max(0.0, float(last_done.get("delta", 0.0)))
        else:
            revert_amount = base_gain
        if revert_amount <= 0.0:
            return None
        return await self._apply_delta(
            date_str=target_str,
            period_id=task.period_id,
            season_id=season_id,
            event_type="task_uncomplete",
            raw_delta=-revert_amount,
            description=f"Reverted {label}: {task.title}",
            source_id=task.task_id,
            is_overnight=False,
            occurred_at=occurred_at,
        )

    async def sync_daily_routine_bonus(
        self,
        date_str: str,
        is_overnight: bool = False,
        occurred_at: Optional[datetime] = None,
    ) -> Optional[RatingEventModel]:
        """
        Award +1% of scale once per day when ALL scheduled routine tasks/occurrences
        for date_str (total > 0) are completed. Reverts the bonus if any routine becomes
        undone or a new undone routine is added for that day.
        """
        try:
            d = cal.parse_date(date_str)
            _, period_id = cal.get_period_for_day(d)
            season_id = cal.get_season_for_day(d)
        except Exception:
            return None

        routine_total = 0
        routine_done = 0

        t_cursor = self.db.tasks.find(
            {
                "$or": [{"period_id": period_id}, {"quarter_id": period_id}],
                "tier": "Routine",
                "deleted_at": None,
            }
        )
        async for t_doc in t_cursor:
            t = TaskModel(**t_doc)
            if d in get_task_scheduled_dates(t):
                routine_total += 1
                if get_task_status_for_date(t, date_str) == "Done":
                    routine_done += 1

        o_cursor = self.db.routine_occurrences.find({"date_str": date_str, "deleted_at": None})
        async for o_doc in o_cursor:
            routine_total += 1
            if o_doc.get("is_completed"):
                routine_done += 1

        all_done = routine_total > 0 and routine_done == routine_total
        source_id = f"routine_day:{date_str}"

        last_ev = await self.db.rating_events.find_one(
            {
                "source_id": source_id,
                "event_type": {"$in": ["routine_all_done", "routine_all_uncomplete"]},
            },
            sort=[("created_at", -1), ("_id", -1)],
        )
        has_active_bonus = last_ev is not None and last_ev.get("event_type") == "routine_all_done"

        _, scale_max = await self._get_season_scale(season_id)
        profile = await self.get_or_init_profile(epoch_date=date_str)
        cur_tier = get_tier_for_rating(profile.current_rating, scale_max)
        bonus_frac = ROUTINE_ALL_DONE_FRAC[cur_tier]
        bonus_amt = round(bonus_frac * scale_max, 2)

        if all_done and not has_active_bonus:
            return await self._apply_delta(
                date_str=date_str,
                period_id=period_id,
                season_id=season_id,
                event_type="routine_all_done",
                raw_delta=bonus_amt,
                description=f"All {routine_total} routine task(s) completed (+{bonus_frac * 100:g}%)",
                source_id=source_id,
                is_overnight=is_overnight,
                occurred_at=occurred_at,
            )

        if not all_done and has_active_bonus:
            revert_amt = float(last_ev["delta"]) if last_ev and last_ev.get("delta", 0) > 0 else bonus_amt
            revert_pct = round((revert_amt / scale_max) * 100.0, 2) if scale_max > 0 else 0.0
            return await self._apply_delta(
                date_str=date_str,
                period_id=period_id,
                season_id=season_id,
                event_type="routine_all_uncomplete",
                raw_delta=-revert_amt,
                description=f"Reverted all-routines daily bonus (-{revert_pct:g}%)",
                source_id=source_id,
                is_overnight=is_overnight,
                occurred_at=occurred_at,
            )

        return None

    async def apply_violation_no_qk_penalty(
        self,
        violation_id: str,
        date_str: str,
        period_id: str,
        reason: str,
        is_jp_overage: bool = False,
        occurred_at: Optional[datetime] = None,
    ) -> RatingEventModel:
        d = cal.parse_date(date_str)
        season_id = cal.get_season_for_day(d)
        _, scale_max = await self._get_season_scale(season_id)
        profile = await self.get_or_init_profile(epoch_date=date_str)
        cur_tier = get_tier_for_rating(profile.current_rating, scale_max)
        penalty = round(QK_ZERO_VIOLATION_FRAC[cur_tier] * scale_max, 2)
        event_type: RatingEventType = "jp_overage_no_qk" if is_jp_overage else "violation_no_qk"

        return await self._apply_delta(
            date_str=date_str,
            period_id=period_id,
            season_id=season_id,
            event_type=event_type,
            raw_delta=-penalty,
            description=f"0 QK penalty ({cur_tier}: {reason})",
            source_id=violation_id,
            is_overnight=False,
            occurred_at=occurred_at,
        )

    # --- 12:00 AM Daily & Period Settlement ---

    def _event_local_date_str(self, dt: Any) -> Optional[str]:
        if not isinstance(dt, datetime):
            return None
        aware = dt if dt.tzinfo is not None else dt.replace(tzinfo=timezone.utc)
        return cal.format_date(aware.astimezone(cal.get_timezone()).date())

    async def _sort_live_events_chronologically(
        self,
        raw_events: List[Dict[str, Any]],
    ) -> List[Dict[str, Any]]:
        """
        Resolve each live event's causal timestamp (`occurred_at`, with safe legacy
        fallbacks to `violations.timestamp` or unambiguous `tasks.completed_at`)
        and return events sorted strictly in chronological order.
        """
        if not raw_events:
            return []

        task_ids = list({
            e.get("source_id") for e in raw_events
            if e.get("event_type") in ("task_done", "task_uncomplete") and e.get("source_id")
        })
        viol_ids = list({
            e.get("source_id") for e in raw_events
            if e.get("event_type") in ("violation_no_qk", "jp_overage_no_qk") and e.get("source_id")
        })

        task_docs: Dict[str, Dict[str, Any]] = {}
        if task_ids:
            async for t in self.db.tasks.find({"task_id": {"$in": task_ids}}):
                task_docs[t["task_id"]] = t
        viol_docs: Dict[str, Dict[str, Any]] = {}
        if viol_ids:
            async for v in self.db.violations.find({"violation_id": {"$in": viol_ids}}):
                viol_docs[v["violation_id"]] = v

        # Only use tasks.completed_at as a legacy fallback when a task has a single
        # unambiguous task_done event (no uncomplete/re-complete toggle) on that day.
        task_event_counts: Dict[Tuple[str, str], int] = {}
        for ev in raw_events:
            et = ev.get("event_type")
            sid = ev.get("source_id")
            if et in ("task_done", "task_uncomplete") and sid:
                key = (ev["date_str"], sid)
                task_event_counts[key] = task_event_counts.get(key, 0) + 1

        decorated: List[Tuple[datetime, datetime, str, Dict[str, Any]]] = []
        for ev in raw_events:
            d_str = ev["date_str"]
            et = ev.get("event_type")
            sid = ev.get("source_id")
            fallback_created = _to_naive_utc(ev.get("created_at"))
            resolved_ts: Optional[datetime] = None

            if isinstance(ev.get("occurred_at"), datetime):
                resolved_ts = _to_naive_utc(ev["occurred_at"])
            elif et in ("violation_no_qk", "jp_overage_no_qk") and sid in viol_docs:
                v_ts = viol_docs[sid].get("timestamp")
                if self._event_local_date_str(v_ts) == d_str:
                    resolved_ts = _to_naive_utc(v_ts)
            elif (
                et == "task_done"
                and sid in task_docs
                and task_event_counts.get((d_str, sid), 0) == 1
            ):
                t_ts = task_docs[sid].get("completed_at")
                if self._event_local_date_str(t_ts) == d_str:
                    resolved_ts = _to_naive_utc(t_ts)

            final_ts = resolved_ts or fallback_created
            ev_copy = dict(ev)
            ev_copy["_resolved_occurred_at"] = final_ts
            decorated.append((final_ts, fallback_created, str(ev.get("_id", "")), ev_copy))

        decorated.sort(key=lambda item: (item[0], item[1], item[2]))
        return [item[3] for item in decorated]

    def _extract_violation_reason(self, description: str) -> str:
        m = re.search(r"^0 QK penalty \([^:]+:\s*(.+)\)$", description or "")
        if m:
            return m.group(1).strip()
        return (description or "Rule violation").strip()

    async def _replay_live_event(
        self,
        ev: Dict[str, Any],
        d_str: str,
        scale_max: float,
        replayed_task_done_deltas: Dict[str, float],
        routine_total: int = 0,
        routine_missed: int = 0,
    ) -> Optional[RatingEventModel]:
        """
        Replay a live intraday event using the current tier at its chronological time,
        preserving its original `occurred_at` and keeping descriptions + violation penalties in sync.
        """
        ev_type: RatingEventType = ev["event_type"]
        src_id = ev.get("source_id")
        period_id = ev["period_id"]
        season_id = ev["season_id"]
        description = ev["description"]
        occurred_at = ev.get("_resolved_occurred_at") or ev.get("occurred_at") or ev.get("created_at")
        profile = await self.get_or_init_profile(epoch_date=d_str)
        cur_tier = get_tier_for_rating(profile.current_rating, scale_max)

        if ev_type == "task_done":
            t_doc = await self.db.tasks.find_one({"task_id": src_id}) if src_id else None
            if t_doc and t_doc.get("deleted_at") is not None:
                return None
            tier_l = ((t_doc.get("tier") if t_doc else None) or "Must Do").lower()
            if "routine" in tier_l:
                return None
            frac = MUST_DONE_FRAC[cur_tier] if "must" in tier_l else SHOULD_DONE_FRAC[cur_tier]
            raw_delta = round(frac * scale_max, 2)
            label = "Must Do" if "must" in tier_l else "Should Do"
            fresh_desc = f"Completed {label}: {t_doc['title']}" if (t_doc and t_doc.get("title")) else description
            applied = await self._apply_delta(
                date_str=d_str,
                period_id=period_id,
                season_id=season_id,
                event_type=ev_type,
                raw_delta=raw_delta,
                description=fresh_desc,
                source_id=src_id,
                is_overnight=False,
                occurred_at=occurred_at,
            )
            if src_id:
                replayed_task_done_deltas[src_id] = applied.delta
            return applied

        if ev_type == "task_uncomplete":
            if src_id and src_id in replayed_task_done_deltas:
                revert_amt = max(0.0, replayed_task_done_deltas.pop(src_id))
            else:
                revert_amt = abs(float(ev.get("delta", 0.0)))
            if revert_amt <= 0.0:
                return None
            return await self._apply_delta(
                date_str=d_str,
                period_id=period_id,
                season_id=season_id,
                event_type=ev_type,
                raw_delta=-revert_amt,
                description=description,
                source_id=src_id,
                is_overnight=False,
                occurred_at=occurred_at,
            )

        if ev_type == "routine_all_done":
            if routine_total <= 0 or routine_missed > 0:
                return None
            bonus_frac = ROUTINE_ALL_DONE_FRAC[cur_tier]
            bonus_amt = round(bonus_frac * scale_max, 2)
            return await self._apply_delta(
                date_str=d_str,
                period_id=period_id,
                season_id=season_id,
                event_type="routine_all_done",
                raw_delta=bonus_amt,
                description=f"All {routine_total} routine task(s) completed (+{bonus_frac * 100:g}%)",
                source_id=src_id or f"routine_day:{d_str}",
                is_overnight=False,
                occurred_at=occurred_at,
            )

        if ev_type in ("violation_no_qk", "jp_overage_no_qk"):
            v_doc = await self.db.violations.find_one({"violation_id": src_id}) if src_id else None
            if v_doc and (v_doc.get("deleted_at") is not None or int(v_doc.get("qk_spent", 0)) > 0):
                return None
            penalty = round(QK_ZERO_VIOLATION_FRAC[cur_tier] * scale_max, 2)
            reason = (
                (v_doc.get("rule_name") or v_doc.get("rule_id"))
                if v_doc
                else self._extract_violation_reason(description)
            )
            fresh_desc = f"0 QK penalty ({cur_tier}: {reason})"
            applied = await self._apply_delta(
                date_str=d_str,
                period_id=period_id,
                season_id=season_id,
                event_type=ev_type,
                raw_delta=-penalty,
                description=fresh_desc,
                source_id=src_id,
                is_overnight=False,
                occurred_at=occurred_at,
            )
            if v_doc and src_id:
                await self.db.violations.update_one(
                    {"violation_id": src_id},
                    {"$set": {"qk_spent": 0, "rating_penalty": abs(applied.delta)}},
                )
            return applied

        return await self._apply_delta(
            date_str=d_str,
            period_id=period_id,
            season_id=season_id,
            event_type=ev_type,
            raw_delta=float(ev.get("delta", 0.0)),
            description=description,
            source_id=src_id,
            is_overnight=False,
            occurred_at=occurred_at,
        )

    async def settle_day(
        self,
        target_d: date,
        live_gains: Optional[List[Dict[str, Any]]] = None,
        live_losses: Optional[List[Dict[str, Any]]] = None,
        routine_bonus_overnight: bool = True,
        live_events: Optional[List[Dict[str, Any]]] = None,
    ) -> Optional[DailyRatingSnapshotModel]:
        """
        Deterministically settle a past calendar day at 12:00 AM next day (or during catch-up).

        Intraday live events (`live_events`) ALWAYS replay first in STRICT CHRONOLOGICAL order
        so a later task completion can never retroactively push an earlier violation into a
        higher penalty tier (and vice versa).

        Overnight batch settlement then runs in STRICT ORDER:
          GAINS FIRST -> LOSSES AFTER -> DECAY AFTER.

        Phase 1 (OVERNIGHT GAINS):
          1. Routine all-done daily bonus (if all scheduled routines on target_d are Done and not already awarded live)
          2. Unused Quarter Key bonus (if period closes on target_d and remaining_keys > 0)
        Phase 2 (OVERNIGHT LOSSES):
          1. No-login penalty (if neither web nor mobile opened on target_d)
          2. Routine miss penalty + Never-Miss-Twice (2x on adjacent Day 2, 1x Day 3+)
          3. Expired Must/Should task penalties (if final scheduled day <= target_d and != Done)
        Phase 3 (DECAY):
          1. Quarterly decay (Q1->Q2, Q2->Q3, Q3->Q4 within same season)
          2. Snapshot DailyRatingSnapshot + Period/Season closing score
          3. Seasonal soft reset (at month end, after snapshotting closing score)
        """
        target_str = cal.format_date(target_d)
        existing = await self.db.daily_rating_snapshots.find_one({"date_str": target_str})
        if existing:
            return DailyRatingSnapshotModel(**existing)

        profile = await self.get_or_init_profile(epoch_date=target_str)
        if profile.rating_epoch_date and target_str < profile.rating_epoch_date:
            return None

        period_type, period_id = cal.get_period_for_day(target_d)
        season_id = cal.get_season_for_day(target_d)
        _, scale_max = await self._get_season_scale(season_id)

        start_rating = profile.current_rating
        events_count = 0
        replayed_task_done_deltas: Dict[str, float] = {}

        # Ensure period start_rating is recorded
        if period_type == "SURPLUS":
            await self.db.surplus_periods.update_one(
                {"surplus_id": period_id, "start_rating": None},
                {"$set": {"start_rating": start_rating}},
            )
        else:
            await self.db.quarters.update_one(
                {"quarter_id": period_id, "start_rating": None},
                {"$set": {"start_rating": start_rating}},
            )
        await self.db.seasons.update_one(
            {"season_id": season_id, "start_rating": None},
            {"$set": {"start_rating": start_rating}},
        )

        # --- Read-only pre-scan ---
        open_doc = await self.db.app_opens.find_one({"date_str": target_str})
        app_opened = open_doc is not None

        day_tasks_cursor = self.db.tasks.find(
            {
                "$or": [{"period_id": period_id}, {"quarter_id": period_id}],
                "deleted_at": None,
            }
        )
        routine_total = 0
        routine_missed = 0
        expired_tasks: List[TaskModel] = []

        async for t_doc in day_tasks_cursor:
            t = TaskModel(**t_doc)
            scheduled = get_task_scheduled_dates(t)
            tier_l = (t.tier or "Must Do").lower()

            if "routine" in tier_l:
                if target_d in scheduled:
                    t_status = get_task_status_for_date(t, target_str)
                    # Unreviewed Day-1 carry-over routines must not incur phantom miss penalties
                    # (e.g. when the server starts offline after a period/year rollover).
                    if t.routine_carry_status == "day1_pending" and t_status != "Done":
                        continue
                    routine_total += 1
                    if t_status != "Done":
                        routine_missed += 1
            else:
                if t.status != "Done" and t.settled_missed_on is None:
                    last_d = scheduled[-1] if scheduled else None
                    if last_d is not None and last_d <= target_d:
                        expired_tasks.append(t)

        # Also inspect routine_occurrences collection (backward compatibility)
        occ_cursor = self.db.routine_occurrences.find({"date_str": target_str, "deleted_at": None})
        async for o_doc in occ_cursor:
            occ = RoutineOccurrenceModel(**o_doc)
            routine_total += 1
            if not occ.is_completed:
                routine_missed += 1

        is_bad_day = routine_total > 0 and routine_missed == routine_total

        _, period_end_d = cal.get_period_date_range(period_id)
        is_period_end = (target_d == period_end_d)
        is_season_end = cal.is_season_closing_day(target_d)
        has_surplus_next = (period_type == "Q4" and cal.get_days_in_month(target_d.year, target_d.month) > 28)

        remaining_keys = 0
        if is_period_end:
            if period_type == "SURPLUS":
                p_doc = await self.db.surplus_periods.find_one({"surplus_id": period_id})
                remaining_keys = int(p_doc.get("remaining_keys", 0)) if p_doc else 0
            else:
                q_doc = await self.db.quarters.find_one({"quarter_id": period_id})
                remaining_keys = int(q_doc.get("remaining_keys", 0)) if q_doc else 0

        # =========================================
        # STEP 0: LIVE INTRADAY EVENTS (STRICT CHRONOLOGICAL ORDER)
        # =========================================
        has_live_routine_bonus = False
        for ev in live_events or []:
            applied = await self._replay_live_event(
                ev,
                target_str,
                scale_max,
                replayed_task_done_deltas,
                routine_total=routine_total,
                routine_missed=routine_missed,
            )
            if applied is not None:
                events_count += 1
                if applied.event_type == "routine_all_done":
                    has_live_routine_bonus = True

        # =========================================
        # PHASE 1: OVERNIGHT GAINS FIRST
        # =========================================
        for ev in live_gains or []:
            applied = await self._replay_live_event(
                ev,
                target_str,
                scale_max,
                replayed_task_done_deltas,
                routine_total=routine_total,
                routine_missed=routine_missed,
            )
            if applied is not None:
                events_count += 1
                if applied.event_type == "routine_all_done":
                    has_live_routine_bonus = True

        if routine_missed == 0 and routine_total > 0 and not has_live_routine_bonus:
            bonus_ev = await self.sync_daily_routine_bonus(
                target_str,
                is_overnight=routine_bonus_overnight,
            )
            if bonus_ev is not None:
                events_count += 1

        if is_period_end and remaining_keys > 0:
            prof_bonus = await self.get_or_init_profile()
            bonus_tier = get_tier_for_rating(prof_bonus.current_rating, scale_max)
            per_key_frac = QK_UNUSED_BONUS_FRAC[bonus_tier]
            bonus = round(per_key_frac * remaining_keys * scale_max, 2)
            pct_label = f"{remaining_keys * per_key_frac * 100:g}"
            await self._apply_delta(
                date_str=target_str,
                period_id=period_id,
                season_id=season_id,
                event_type="qk_bonus",
                raw_delta=bonus,
                description=f"{remaining_keys} unused Quarter Key(s) bonus ({bonus_tier}: +{pct_label}%)",
                source_id=period_id,
                is_overnight=True,
            )
            events_count += 1

        # =========================================
        # PHASE 2: LOSSES AFTER
        # =========================================
        for ev in live_losses or []:
            applied = await self._replay_live_event(ev, target_str, scale_max, replayed_task_done_deltas)
            if applied is not None:
                events_count += 1

        if not app_opened:
            cur_profile = await self.get_or_init_profile()
            cur_tier = get_tier_for_rating(cur_profile.current_rating, scale_max)
            penalty = round(NO_LOGIN_FRAC[cur_tier] * scale_max, 2)
            await self._apply_delta(
                date_str=target_str,
                period_id=period_id,
                season_id=season_id,
                event_type="no_login",
                raw_delta=-penalty,
                description=f"No app login recorded on {target_str}",
                source_id=target_str,
                is_overnight=True,
            )
            events_count += 1

        cur_profile = await self.get_or_init_profile()
        if routine_missed > 0:
            new_streak = cur_profile.active_routine_miss_streak + 1
            multiplier = 2 if new_streak == 2 else 1
            cur_tier = get_tier_for_rating(cur_profile.current_rating, scale_max)
            per_routine_penalty = round(ROUTINE_MISS_FRAC[cur_tier] * scale_max * multiplier, 2)
            total_routine_penalty = round(per_routine_penalty * routine_missed, 2)
            mult_label = " (2x Never Miss Twice)" if multiplier == 2 else ""
            await self._apply_delta(
                date_str=target_str,
                period_id=period_id,
                season_id=season_id,
                event_type="routine_missed",
                raw_delta=-total_routine_penalty,
                description=f"Missed {routine_missed} routine(s) on {target_str}{mult_label}",
                source_id=target_str,
                is_overnight=True,
            )
            events_count += 1
        else:
            new_streak = 0

        await self.db.profile_state.update_one(
            {"profile_id": "default"},
            {"$set": {"active_routine_miss_streak": new_streak}},
        )

        for t in expired_tasks:
            cur_profile = await self.get_or_init_profile()
            cur_tier = get_tier_for_rating(cur_profile.current_rating, scale_max)
            tier_l = (t.tier or "Must Do").lower()
            if "must" in tier_l:
                loss = round(MUST_MISS_FRAC[cur_tier] * scale_max, 2)
                label = "Must Do"
            else:
                loss = round(SHOULD_MISS_FRAC[cur_tier] * scale_max, 2)
                label = "Should Do"
            await self._apply_delta(
                date_str=target_str,
                period_id=period_id,
                season_id=season_id,
                event_type="task_missed",
                raw_delta=-loss,
                description=f"Missed {label}: {t.title}",
                source_id=t.task_id,
                is_overnight=True,
            )
            await self.db.tasks.update_one(
                {"task_id": t.task_id},
                {"$set": {"settled_missed_on": target_str}},
            )
            events_count += 1

        # =========================================
        # PHASE 3: DECAY AFTER
        # =========================================
        if is_period_end and period_type in ("Q1", "Q2", "Q3", "Q4") and not is_season_end and not has_surplus_next:
            prof_decay = await self.get_or_init_profile()
            cur_tier = get_tier_for_rating(prof_decay.current_rating, scale_max)
            decay = round(QUARTERLY_DECAY_FRAC[cur_tier] * scale_max, 2)
            await self._apply_delta(
                date_str=target_str,
                period_id=period_id,
                season_id=season_id,
                event_type="quarterly_decay",
                raw_delta=-decay,
                description=f"{period_id} quarterly decay ({cur_tier}: -{int(QUARTERLY_DECAY_FRAC[cur_tier]*100)}%)",
                source_id=period_id,
                is_overnight=True,
            )
            events_count += 1

        # Snapshot end-of-day, period, and season rating AFTER gains, losses, and quarterly decay
        # (and BEFORE next-season soft reset so closing history records the true closing rating).
        final_profile = await self.get_or_init_profile()
        end_rating = final_profile.current_rating
        end_percent = compute_percent(end_rating, scale_max)
        end_tier = get_tier_for_rating(end_rating, scale_max)

        if is_period_end:
            if period_type == "SURPLUS":
                await self.db.surplus_periods.update_one(
                    {"surplus_id": period_id},
                    {"$set": {"end_rating": end_rating, "end_percent": end_percent, "end_tier": end_tier}},
                )
            else:
                await self.db.quarters.update_one(
                    {"quarter_id": period_id},
                    {"$set": {"end_rating": end_rating, "end_percent": end_percent, "end_tier": end_tier}},
                )
            if is_season_end:
                await self.db.seasons.update_one(
                    {"season_id": season_id},
                    {"$set": {"end_rating": end_rating, "end_percent": end_percent, "end_tier": end_tier}},
                )

        snapshot = DailyRatingSnapshotModel(
            date_str=target_str,
            period_id=period_id,
            season_id=season_id,
            start_rating=start_rating,
            end_rating=end_rating,
            end_percent=end_percent,
            end_tier=end_tier,
            scale_max=scale_max,
            app_opened=app_opened,
            is_bad_day=is_bad_day,
            events_count=events_count,
        )
        await self.db.daily_rating_snapshots.replace_one(
            {"date_str": target_str},
            snapshot.model_dump(),
            upsert=True,
        )
        await self.db.days.update_one(
            {"date_str": target_str},
            {
                "$set": {
                    "end_rating": end_rating,
                    "end_percent": end_percent,
                    "end_tier": end_tier,
                    "app_opened": app_opened,
                    "is_bad_day": is_bad_day,
                    "settled_at": datetime.utcnow(),
                }
            },
        )

        # Apply Seasonal Soft Reset AFTER snapshotting the closing day & season score
        if is_period_end and is_season_end:
            await self._apply_seasonal_reset(target_d, period_id, season_id, end_rating, scale_max)

        await self.db.profile_state.update_one(
            {"profile_id": "default"},
            {"$set": {"last_settled_date": target_str}},
        )
        return snapshot

    async def _apply_seasonal_reset(
        self,
        target_d: date,
        period_id: str,
        season_id: str,
        season_end_rating: float,
        scale_max: float,
    ) -> None:
        """Apply Seasonal Soft Reset at month end (no weekly decay on this transition)."""
        target_str = cal.format_date(target_d)
        cur_tier = get_tier_for_rating(season_end_rating, scale_max)
        if cur_tier == "Psycho":
            decay_amt = round(PSYCHO_SEASONAL_DECAY_FRAC * scale_max, 2)
            await self._apply_delta(
                date_str=target_str,
                period_id=period_id,
                season_id=season_id,
                event_type="seasonal_reset",
                raw_delta=-decay_amt,
                description=f"Season {season_id} reset (Psycho: -7%)",
                source_id=season_id,
                is_overnight=True,
            )
        else:
            target_rating = round(SEASONAL_RESET_TARGET_FRAC[cur_tier] * scale_max, 2)
            await self._apply_delta(
                date_str=target_str,
                period_id=period_id,
                season_id=season_id,
                event_type="seasonal_reset",
                raw_delta=target_rating - season_end_rating,
                override_rating=target_rating,
                description=f"Season {season_id} soft reset ({cur_tier} -> {target_rating:.1f})",
                source_id=season_id,
                is_overnight=True,
            )

    # --- Queries for Profile, Graphs, Heatmap, & Morning Notification ---

    async def get_profile_overview(self) -> Dict[str, Any]:
        profile = await self.get_or_init_profile()
        today_str = cal.format_date(cal.today_local())
        today_open = await self.db.app_opens.find_one({"date_str": today_str})
        today_open_data = None
        if today_open:
            today_open.pop("_id", None)
            today_open_data = AppOpenModel(**today_open).model_dump()
        clients = await self.get_client_presence()
        return {
            **profile.model_dump(),
            "tier_color": TIER_COLORS[profile.current_tier],
            "tier_colors": TIER_COLORS,
            "bands": {
                "Psycho": {"min": 0, "max": 29},
                "Violent": {"min": 30, "max": 59},
                "Hardened": {"min": 60, "max": 79},
                "Professional": {"min": 80, "max": 100},
            },
            "today_app_open": today_open_data,
            "client_presence": clients,
        }

    async def get_morning_settlement(self) -> Dict[str, Any]:
        """
        Return pending overnight settlement events ONLY for strictly past days
        (date_str < today, i.e. after 12:00 AM settlement) whose day has NOT already
        been acknowledged on any client.
        """
        today_str = cal.format_date(cal.today_local())
        profile = await self.get_or_init_profile()
        acked_dates = set((profile.acked_settlement_dates or {}).keys())

        cursor = self.db.rating_events.find(
            {
                "is_overnight_settlement": True,
                "acknowledged_at": None,
                "date_str": {"$lt": today_str},
            }
        ).sort([("date_str", 1), ("created_at", 1)])
        raw_events = [RatingEventModel(**doc) async for doc in cursor]

        stale_ids = [e.event_id for e in raw_events if e.date_str in acked_dates]
        if stale_ids:
            now = datetime.utcnow()
            await self.db.rating_events.update_many(
                {"event_id": {"$in": stale_ids}, "acknowledged_at": None},
                {"$set": {"acknowledged_at": now, "acknowledged_by": "system_dedup"}},
            )

        events = [e for e in raw_events if e.date_str not in acked_dates]
        if not events:
            return {
                "has_pending": False,
                "gain_total": 0.0,
                "loss_total": 0.0,
                "net_delta": 0.0,
                "tier_before": None,
                "tier_after": None,
                "dates": [],
                "events": [],
            }

        # Sort strictly by date, then GAINS -> LOSSES -> DECAY
        events.sort(key=lambda e: (e.date_str, _phase_sort_key(e.event_type), e.created_at))
        gain_total = round(sum(e.delta for e in events if e.delta > 0), 2)
        loss_total = round(sum(e.delta for e in events if e.delta < 0), 2)
        pending_dates = sorted({e.date_str for e in events})
        return {
            "has_pending": True,
            "gain_total": gain_total,
            "loss_total": loss_total,
            "net_delta": round(gain_total + loss_total, 2),
            "tier_before": events[0].tier_before,
            "tier_after": events[-1].tier_after,
            "dates": pending_dates,
            "events": [e.model_dump() for e in events],
        }

    async def acknowledge_morning_settlement(
        self,
        event_ids: Optional[List[str]] = None,
        dates: Optional[List[str]] = None,
        client_id: Optional[str] = None,
        source: Optional[str] = None,
    ) -> int:
        today_str = cal.format_date(cal.today_local())
        now = datetime.utcnow()
        acked_by = (client_id or source or "unknown").strip()

        query: Dict[str, Any] = {"is_overnight_settlement": True, "acknowledged_at": None}
        if event_ids and dates:
            query["$or"] = [
                {"event_id": {"$in": event_ids}},
                {"date_str": {"$in": dates}},
            ]
        elif event_ids:
            query["event_id"] = {"$in": event_ids}
        elif dates:
            query["date_str"] = {"$in": dates}
        else:
            query["date_str"] = {"$lt": today_str}

        matched_cursor = self.db.rating_events.find(query, {"event_id": 1, "date_str": 1})
        matched_dates = {doc["date_str"] async for doc in matched_cursor if doc.get("date_str")}

        res = await self.db.rating_events.update_many(
            query,
            {"$set": {"acknowledged_at": now, "acknowledged_by": acked_by}},
        )

        # Persist acknowledged settlement dates so recomputes or syncs never re-spam an already seen day
        dates_to_record = set(matched_dates)
        if dates:
            dates_to_record.update(d for d in dates if d and d < today_str)
        if dates_to_record:
            set_map = {f"acked_settlement_dates.{d}": now for d in sorted(dates_to_record)}
            await self.db.profile_state.update_one(
                {"profile_id": "default"},
                {"$set": set_map},
            )
            if client_id or source:
                resolved_cid = (client_id or source or "unknown").strip()
                norm_src = _infer_client_source(resolved_cid, source)
                max_date = max(dates_to_record)
                existing_p = await self.db.client_presence.find_one({"client_id": resolved_cid})
                prev_ack = existing_p.get("last_acked_settlement_date") if existing_p else None
                next_ack = max_date if (not prev_ack or max_date >= prev_ack) else prev_ack
                await self.db.client_presence.update_one(
                    {"client_id": resolved_cid},
                    {
                        "$min": {"first_seen_at": now},
                        "$set": {
                            "source": norm_src,
                            "label": _client_label(resolved_cid, norm_src),
                            "last_acked_settlement_date": next_ack,
                            "updated_at": now,
                        },
                        "$setOnInsert": {"login_count": 0},
                    },
                    upsert=True,
                )

        return res.modified_count

    async def get_rating_history(self) -> Dict[str, Any]:
        """
        Return Quarter/Surplus-level and Season-level progression series with
        both daily-average (`avg_*`) and closing/live (`end_*`) metrics.
        """
        today_d = cal.today_local()
        today_str = cal.format_date(today_d)
        _, current_pid = cal.get_period_for_day(today_d)
        current_sid = cal.get_season_for_day(today_d)
        profile = await self.get_or_init_profile()

        # Group all daily snapshots by period_id and season_id
        snaps_by_period: Dict[str, List[Dict[str, Any]]] = {}
        snaps_by_season: Dict[str, List[Dict[str, Any]]] = {}
        years_set = {2026, today_d.year}
        snap_cursor = self.db.daily_rating_snapshots.find({}).sort("date_str", 1)
        async for sn in snap_cursor:
            ds = sn.get("date_str") or ""
            if len(ds) >= 4 and ds[:4].isdigit():
                years_set.add(int(ds[:4]))
            pid = sn.get("period_id")
            sid = sn.get("season_id")
            if pid:
                snaps_by_period.setdefault(pid, []).append(sn)
            if sid:
                snaps_by_season.setdefault(sid, []).append(sn)

        def summarize_points(
            snaps: List[Dict[str, Any]],
            fallback_rating: float,
            fallback_end_rating: Optional[float],
            fallback_end_pct: Optional[float],
            fallback_end_tier: Optional[str],
            scale_max: float,
            is_live: bool,
        ) -> Dict[str, Any]:
            samples = [float(s["end_rating"]) for s in snaps if s.get("end_rating") is not None]
            if is_live:
                # Include live current_rating for today when today isn't settled yet
                if not any(s.get("date_str") == today_str for s in snaps):
                    samples.append(float(profile.current_rating))
            if samples:
                avg_r = round(sum(samples) / len(samples), 2)
            else:
                avg_r = round(float(fallback_end_rating if fallback_end_rating is not None else fallback_rating), 2)
            avg_pct = compute_percent(avg_r, scale_max)
            avg_tier = get_tier_for_rating(avg_r, scale_max)
            end_r = round(float(fallback_end_rating if fallback_end_rating is not None else (profile.current_rating if is_live else avg_r)), 2)
            end_pct = fallback_end_pct if fallback_end_pct is not None else compute_percent(end_r, scale_max)
            end_tier = fallback_end_tier or get_tier_for_rating(end_r, scale_max)
            return {
                "avg_rating": avg_r,
                "avg_percent": avg_pct,
                "avg_tier": avg_tier,
                "end_rating": end_r,
                "end_percent": end_pct,
                "end_tier": end_tier,
                "days_count": len(samples),
            }

        # Collect Quarters + Surplus periods (closed or with snapshots or active current period)
        period_docs: Dict[str, Dict[str, Any]] = {}
        async for q in self.db.quarters.find({"deleted_at": None}):
            pid = q["quarter_id"]
            if q.get("end_percent") is not None or pid in snaps_by_period or pid == current_pid:
                period_docs[pid] = {
                    "id": pid,
                    "period_type": q.get("period_type") or cal.parse_period_id(pid)[2],
                    "start_date": q["start_date"],
                    "end_date": q["end_date"],
                    "start_rating": q.get("start_rating"),
                    "end_rating": q.get("end_rating"),
                    "end_percent": q.get("end_percent"),
                    "end_tier": q.get("end_tier"),
                    "scale_max": float(q.get("scale_max", profile.scale_max or 100.0)),
                }
        async for sp in self.db.surplus_periods.find({"deleted_at": None}):
            pid = sp["surplus_id"]
            if sp.get("end_percent") is not None or pid in snaps_by_period or pid == current_pid:
                period_docs[pid] = {
                    "id": pid,
                    "period_type": "SURPLUS",
                    "start_date": sp["start_date"],
                    "end_date": sp["end_date"],
                    "start_rating": sp.get("start_rating"),
                    "end_rating": sp.get("end_rating"),
                    "end_percent": sp.get("end_percent"),
                    "end_tier": sp.get("end_tier"),
                    "scale_max": float(sp.get("scale_max", profile.scale_max or 100.0)),
                }
        # Ensure current period always appears in history even if not yet materialized in DB
        if current_pid not in period_docs:
            p_start, p_end = cal.get_period_date_range(current_pid)
            _, _, p_type = cal.parse_period_id(current_pid)
            period_docs[current_pid] = {
                "id": current_pid,
                "period_type": p_type,
                "start_date": cal.format_date(p_start),
                "end_date": cal.format_date(p_end),
                "start_rating": profile.current_rating,
                "end_rating": None,
                "end_percent": None,
                "end_tier": None,
                "scale_max": float(profile.scale_max or 100.0),
            }

        month_short = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"]
        quarter_points = []
        for pid, doc in sorted(period_docs.items(), key=lambda kv: kv[1]["start_date"]):
            p_year, p_month, p_type = cal.parse_period_id(pid)
            years_set.add(p_year)
            is_live = doc["end_percent"] is None or pid == current_pid
            m_lbl = month_short[max(0, min(11, p_month - 1))]
            short_t = "Surp" if p_type == "SURPLUS" else p_type
            metrics = summarize_points(
                snaps_by_period.get(pid, []),
                fallback_rating=float(doc["start_rating"] if doc["start_rating"] is not None else profile.current_rating),
                fallback_end_rating=doc["end_rating"] if not is_live else profile.current_rating,
                fallback_end_pct=doc["end_percent"] if not is_live else profile.current_percent,
                fallback_end_tier=doc["end_tier"] if not is_live else profile.current_tier,
                scale_max=doc["scale_max"],
                is_live=is_live,
            )
            quarter_points.append({
                "id": pid,
                "label": f"{m_lbl} {short_t}",
                "year": p_year,
                "month": p_month,
                "period_type": p_type,
                "start_date": doc["start_date"],
                "end_date": doc["end_date"],
                "scale_max": doc["scale_max"],
                "is_live": is_live,
                **metrics,
            })

        # Collect Seasons (closed, with snapshots, or current active season)
        season_docs: Dict[str, Dict[str, Any]] = {}
        async for s in self.db.seasons.find({}):
            sid = s["season_id"]
            if s.get("end_percent") is not None or sid in snaps_by_season or sid == current_sid:
                season_docs[sid] = s
        if current_sid not in season_docs:
            season_docs[current_sid] = {
                "season_id": current_sid,
                "year": today_d.year,
                "month": today_d.month,
                "name": today_d.strftime("%B %Y"),
                "scale_max": float(profile.scale_max or 100.0),
                "start_rating": profile.current_rating,
                "end_rating": None,
                "end_percent": None,
                "end_tier": None,
            }

        season_points = []
        for sid, s in sorted(season_docs.items(), key=lambda kv: (kv[1].get("year", 0), kv[1].get("month", 0), kv[0])):
            sy = int(s.get("year") or int(sid[:4]))
            sm = int(s.get("month") or int(sid[5:7]))
            years_set.add(sy)
            s_max = float(s.get("scale_max", profile.scale_max or 100.0))
            is_live = s.get("end_percent") is None or sid == current_sid
            metrics = summarize_points(
                snaps_by_season.get(sid, []),
                fallback_rating=float(s.get("start_rating") if s.get("start_rating") is not None else profile.current_rating),
                fallback_end_rating=s.get("end_rating") if not is_live else profile.current_rating,
                fallback_end_pct=s.get("end_percent") if not is_live else profile.current_percent,
                fallback_end_tier=s.get("end_tier") if not is_live else profile.current_tier,
                scale_max=s_max,
                is_live=is_live,
            )
            season_points.append({
                "id": sid,
                "label": s.get("name") or f"{month_short[max(0, min(11, sm - 1))]} {sy}",
                "year": sy,
                "month": sm,
                "scale_max": s_max,
                "is_live": is_live,
                **metrics,
            })

        return {
            "quarters": quarter_points,
            "seasons": season_points,
            "years": sorted(years_set),
        }

    async def get_heatmap_data(self, year: Optional[int] = None) -> List[Dict[str, Any]]:
        query: Dict[str, Any] = {}
        if year is not None:
            query["date_str"] = {"$regex": f"^{year:04d}-"}

        # Aggregate daily net point gains/losses (excluding period-close transitions)
        daily_net: Dict[str, float] = {}
        daily_period_delta: Dict[str, float] = {}
        daily_last_ev: Dict[str, Dict[str, Any]] = {}
        raw_evs = [ev async for ev in self.db.rating_events.find(query)]
        raw_evs.sort(
            key=lambda ev: (
                ev["date_str"],
                _to_naive_utc(ev.get("occurred_at") or ev.get("created_at")),
                _to_naive_utc(ev.get("created_at")),
                str(ev.get("_id", "")),
            )
        )
        for ev in raw_evs:
            d_str = ev["date_str"]
            delta = float(ev.get("delta", 0.0))
            if ev.get("event_type") in PERIOD_CLOSE_EVENT_TYPES:
                daily_period_delta[d_str] = round(daily_period_delta.get(d_str, 0.0) + delta, 2)
            else:
                daily_net[d_str] = round(daily_net.get(d_str, 0.0) + delta, 2)
                daily_last_ev[d_str] = ev

        results_by_date: Dict[str, Dict[str, Any]] = {}
        cursor = self.db.daily_rating_snapshots.find(query).sort("date_str", 1)
        async for doc in cursor:
            d_str = doc["date_str"]
            results_by_date[d_str] = {
                "date_str": d_str,
                "period_id": doc["period_id"],
                "end_rating": doc["end_rating"],
                "end_percent": doc["end_percent"],
                "end_tier": doc["end_tier"],
                "net_delta": round(daily_net.get(d_str, 0.0), 2),
                "period_delta": round(daily_period_delta.get(d_str, 0.0), 2),
                "app_opened": doc.get("app_opened", False),
                "is_bad_day": doc.get("is_bad_day", False),
                "is_settled": True,
            }

        # Include live (unsettled) days that already have daily rating activity (e.g. today)
        for d_str, last_ev in daily_last_ev.items():
            if d_str not in results_by_date:
                season_id = last_ev.get("season_id") or cal.get_season_for_day(cal.parse_date(d_str))
                _, scale_max = await self._get_season_scale(season_id)
                end_r = float(last_ev.get("rating_after", 0.0))
                results_by_date[d_str] = {
                    "date_str": d_str,
                    "period_id": last_ev.get("period_id", ""),
                    "end_rating": end_r,
                    "end_percent": compute_percent(end_r, scale_max),
                    "end_tier": last_ev.get("tier_after") or get_tier_for_rating(end_r, scale_max),
                    "net_delta": round(daily_net.get(d_str, 0.0), 2),
                    "period_delta": round(daily_period_delta.get(d_str, 0.0), 2),
                    "app_opened": True,
                    "is_bad_day": False,
                    "is_settled": False,
                }

        return [results_by_date[k] for k in sorted(results_by_date.keys())]

    # --- Delayed Recompute (for backlogged offline sync data) ---

    async def _estimate_streak_at_date(self, date_str: str) -> int:
        """
        Derive consecutive missed-routine-day streak ending on date_str
        from existing rating_events & daily_rating_snapshots.
        """
        streak = 0
        cursor = self.db.daily_rating_snapshots.find(
            {"date_str": {"$lte": date_str}}
        ).sort("date_str", -1)
        async for snap in cursor:
            d_str = snap["date_str"]
            missed_ev = await self.db.rating_events.find_one(
                {"date_str": d_str, "event_type": "routine_missed"}
            )
            if missed_ev:
                streak += 1
            else:
                break
        return streak

    async def _recompute_period_qk_balances(self, period_ids: List[str]) -> None:
        """
        Reconcile violations' `qk_spent`, `rating_penalty` (reset to 0 when shielded),
        `quarter_key_ledger` entries, `remaining_keys`, and `total_violations` in strict
        chronological order across each affected period.

        Deleting an earlier QK-consuming violation (or receiving a backdated offline
        violation) shifts available keys to the earliest violations chronologically so
        users never pay a 0-QK penalty while a key sits unused in the same period.
        """
        for pid in sorted(set(period_ids)):
            try:
                _, _, p_type = cal.parse_period_id(pid)
            except Exception:
                continue
            is_surplus = p_type == "SURPLUS"
            col = self.db.surplus_periods if is_surplus else self.db.quarters
            id_field = "surplus_id" if is_surplus else "quarter_id"
            doc = await col.find_one({id_field: pid})
            if not doc:
                continue

            initial_keys = int(doc.get("initial_keys", 1 if is_surplus else 3))

            # Count any legacy non-violation ledger deductions (violation_id is None)
            orphan_tx_cursor = self.db.quarter_key_ledger.find({
                "quarter_id": pid,
                "violation_id": None,
            })
            orphan_spent = 0
            async for otx in orphan_tx_cursor:
                orphan_spent += max(0, -int(otx.get("delta", 0)))

            violations = [
                v async for v in self.db.violations.find({
                    "$or": [{"period_id": pid}, {"quarter_id": pid}],
                    "deleted_at": None,
                })
            ]
            violations.sort(
                key=lambda v: (
                    v.get("date_str") or "",
                    _to_naive_utc(v.get("timestamp")),
                    str(v.get("_id", "")),
                )
            )

            existing_txs: Dict[str, Dict[str, Any]] = {}
            async for tx in self.db.quarter_key_ledger.find({"quarter_id": pid, "violation_id": {"$ne": None}}):
                existing_txs[tx["violation_id"]] = tx

            keys_left = max(0, initial_keys - orphan_spent)
            qk_spent_total = orphan_spent
            kept_tx_vids: set[str] = set()

            for v in violations:
                vid = v["violation_id"]
                if keys_left > 0:
                    keys_left -= 1
                    qk_spent_total += 1
                    kept_tx_vids.add(vid)
                    if int(v.get("qk_spent", 0)) != 1 or float(v.get("rating_penalty", 0.0)) != 0.0:
                        await self.db.violations.update_one(
                            {"violation_id": vid},
                            {"$set": {"qk_spent": 1, "rating_penalty": 0.0}},
                        )
                    rule_name = v.get("rule_name") or v.get("rule_id") or "Rule violation"
                    evidence = v.get("evidence") or rule_name
                    if vid in existing_txs:
                        await self.db.quarter_key_ledger.update_one(
                            {"tx_id": existing_txs[vid]["tx_id"]},
                            {"$set": {"balance_after": keys_left, "delta": -1}},
                        )
                    else:
                        await self.db.quarter_key_ledger.insert_one({
                            "tx_id": str(uuid.uuid4()),
                            "quarter_id": pid,
                            "date_str": v.get("date_str") or "",
                            "delta": -1,
                            "balance_after": keys_left,
                            "reason": f"Violation: {rule_name} ({evidence})",
                            "violation_id": vid,
                            "timestamp": _to_naive_utc(v.get("timestamp")),
                        })
                else:
                    if int(v.get("qk_spent", 0)) != 0:
                        await self.db.violations.update_one(
                            {"violation_id": vid},
                            {"$set": {"qk_spent": 0}},
                        )

            stale_tx_vids = [vid for vid in existing_txs.keys() if vid not in kept_tx_vids]
            if stale_tx_vids:
                await self.db.quarter_key_ledger.delete_many({
                    "quarter_id": pid,
                    "violation_id": {"$in": stale_tx_vids},
                })

            remaining_keys = max(0, initial_keys - qk_spent_total)
            await col.update_one(
                {id_field: pid},
                {"$set": {"remaining_keys": remaining_keys, "total_violations": len(violations)}},
            )

    async def recompute_from_date(self, start_date_str: str) -> List[str]:
        """
        Deterministically rewind and replay daily settlements from start_date_str
        through the previously last settled date (at most yesterday).

        Live intraday events replay strictly in chronological order (`occurred_at`) so
        later gains never retroactively push earlier violations into higher penalty tiers.
        Overnight settlement events still run in strict order: GAINS -> LOSSES -> DECAY.
        """
        profile = await self.get_or_init_profile()
        if not profile.last_settled_date:
            return []

        yesterday_d = cal.today_local() - timedelta(days=1)
        prev_settled_d = cal.parse_date(profile.last_settled_date)
        end_d = min(yesterday_d, prev_settled_d)
        start_d = cal.parse_date(start_date_str)

        if profile.rating_epoch_date:
            epoch_d = cal.parse_date(profile.rating_epoch_date)
            if start_d < epoch_d:
                start_d = epoch_d

        if start_d > end_d:
            return []

        start_str = cal.format_date(start_d)
        end_str = cal.format_date(end_d)
        today_str = cal.format_date(cal.today_local())

        # 1. Determine baseline rating & streak right BEFORE start_d
        prev_snap = await self.db.daily_rating_snapshots.find_one(
            {"date_str": {"$lt": start_str}},
            sort=[("date_str", -1)],
        )
        if prev_snap:
            prev_str = prev_snap["date_str"]
            base_rating = float(prev_snap["end_rating"])
            # If previous day ended with a seasonal reset, start from the post-reset rating
            reset_ev = await self.db.rating_events.find_one(
                {"date_str": prev_str, "event_type": "seasonal_reset"},
                sort=[("created_at", -1)],
            )
            if reset_ev:
                base_rating = float(reset_ev["rating_after"])
            base_streak = await self._estimate_streak_at_date(prev_str)
            prev_scale_min = 0.0
            prev_scale_max = float(prev_snap.get("scale_max", app_config.RATING_SCALE_MAX))
            new_last_settled: Optional[str] = prev_str
        else:
            start_season = cal.get_season_for_day(start_d)
            prev_scale_min, prev_scale_max = await self._get_season_scale(start_season)
            base_rating = clamp_rating(app_config.RATING_INITIAL, prev_scale_min, prev_scale_max)
            base_streak = 0
            new_last_settled = None

        affected_dates = cal.get_date_sequence(start_d, end_d)
        affected_strs = [cal.format_date(d) for d in affected_dates]

        # Reconcile period QK balances chronologically BEFORE filtering/synthesizing violation events
        periods_to_reconcile = {cal.get_period_for_day(d)[1] for d in affected_dates}
        async for v_p in self.db.violations.find({"date_str": {"$gte": start_str}}, {"period_id": 1, "date_str": 1}):
            pid_v = v_p.get("period_id")
            if pid_v:
                periods_to_reconcile.add(pid_v)
            elif v_p.get("date_str"):
                periods_to_reconcile.add(cal.get_period_for_day(cal.parse_date(v_p["date_str"]))[1])
        await self._recompute_period_qk_balances(list(periods_to_reconcile))

        # Build map of reconciled non-deleted violations >= start_str
        reconciled_violations: Dict[str, Dict[str, Any]] = {}
        async for v_doc in self.db.violations.find({"date_str": {"$gte": start_str}, "deleted_at": None}):
            reconciled_violations[v_doc["violation_id"]] = v_doc

        # 2. Collect surviving live (non-overnight) events >= start_str
        live_cursor = self.db.rating_events.find({
            "date_str": {"$gte": start_str},
            "is_overnight_settlement": False,
        }).sort([("date_str", 1), ("occurred_at", 1), ("created_at", 1), ("_id", 1)])
        raw_live_by_date: Dict[str, List[Dict[str, Any]]] = {}
        routine_ev_by_date: Dict[str, List[Dict[str, Any]]] = {}
        seen_no_qk_vids: set[str] = set()
        async for ev in live_cursor:
            ev_type = ev.get("event_type")
            src_id = ev.get("source_id")
            d_str = ev["date_str"]
            if ev_type in ("routine_all_done", "routine_all_uncomplete"):
                routine_ev_by_date.setdefault(d_str, []).append(ev)
                continue
            # Skip events whose source record was soft-deleted
            if ev_type in ("task_done", "task_uncomplete") and src_id:
                t_doc = await self.db.tasks.find_one({"task_id": src_id})
                if t_doc and t_doc.get("deleted_at") is not None:
                    continue
            if ev_type in ("violation_no_qk", "jp_overage_no_qk") and src_id:
                v_doc = reconciled_violations.get(src_id)
                if not v_doc:
                    # Either soft-deleted or outside >= start_str; check DB explicitly
                    db_v = await self.db.violations.find_one({"violation_id": src_id})
                    if db_v and (db_v.get("deleted_at") is not None or int(db_v.get("qk_spent", 0)) > 0):
                        continue
                elif int(v_doc.get("qk_spent", 0)) > 0:
                    # Key freed up by earlier deletion -> this violation is now shielded
                    continue
                seen_no_qk_vids.add(src_id)
            raw_live_by_date.setdefault(d_str, []).append(ev)

        # Synthesize missing penalty event if a backdated violation shifted a later one past 0 QK
        for vid, v_doc in reconciled_violations.items():
            if int(v_doc.get("qk_spent", 0)) == 0 and vid not in seen_no_qk_vids:
                d_str = v_doc["date_str"]
                v_date = cal.parse_date(d_str)
                pid = v_doc.get("period_id") or cal.get_period_for_day(v_date)[1]
                sid = cal.get_season_for_day(v_date)
                is_jp = (v_doc.get("source") == "jp_overage")
                rule_lbl = v_doc.get("rule_name") or v_doc.get("rule_id") or "Rule violation"
                raw_live_by_date.setdefault(d_str, []).append({
                    "date_str": d_str,
                    "period_id": pid,
                    "season_id": sid,
                    "event_type": "jp_overage_no_qk" if is_jp else "violation_no_qk",
                    "delta": -float(v_doc.get("rating_penalty", 0.0)),
                    "source_id": vid,
                    "description": f"0 QK penalty (Hardened: {rule_lbl})",
                    "occurred_at": _to_naive_utc(v_doc.get("timestamp")),
                    "created_at": _to_naive_utc(v_doc.get("timestamp")),
                })

        # Keep latest active live `routine_all_done` on settled past days in chronological position
        live_routine_bonus_dates: set[str] = set()
        for d_str, r_evs in routine_ev_by_date.items():
            if d_str <= end_str:
                r_evs.sort(key=lambda e: (_to_naive_utc(e.get("occurred_at") or e.get("created_at")), str(e.get("_id", ""))))
                if r_evs and r_evs[-1].get("event_type") == "routine_all_done":
                    live_routine_bonus_dates.add(d_str)
                    raw_live_by_date.setdefault(d_str, []).append(r_evs[-1])

        # Sort every date's live events strictly chronologically
        live_by_date: Dict[str, List[Dict[str, Any]]] = {}
        for d_str, evs in raw_live_by_date.items():
            live_by_date[d_str] = await self._sort_live_events_chronologically(evs)

        # 3. Clear old snapshots, events, task expiration flags, and period closing snapshots >= start_str
        affected_periods = list({cal.get_period_for_day(d)[1] for d in affected_dates})
        affected_seasons = list({cal.get_season_for_day(d) for d in affected_dates})

        # Preserve acknowledged_at for unchanged overnight events AND any date already acknowledged
        acked_cursor = self.db.rating_events.find(
            {
                "date_str": {"$gte": start_str},
                "is_overnight_settlement": True,
                "acknowledged_at": {"$ne": None},
            },
            {"date_str": 1, "event_type": 1, "source_id": 1, "acknowledged_at": 1, "acknowledged_by": 1},
        )
        acked_map: Dict[Tuple[str, str, Optional[str]], Tuple[datetime, Optional[str]]] = {}
        acked_dates_map: Dict[str, datetime] = dict(profile.acked_settlement_dates or {})
        async for a_ev in acked_cursor:
            key = (a_ev["date_str"], a_ev["event_type"], a_ev.get("source_id"))
            acked_map[key] = (a_ev["acknowledged_at"], a_ev.get("acknowledged_by"))
            acked_dates_map.setdefault(a_ev["date_str"], a_ev["acknowledged_at"])

        await self.db.daily_rating_snapshots.delete_many({"date_str": {"$gte": start_str}})
        await self.db.rating_events.delete_many({"date_str": {"$gte": start_str}})
        await self.db.tasks.update_many(
            {"settled_missed_on": {"$gte": start_str}},
            {"$set": {"settled_missed_on": None}},
        )

        # Clear closing snapshots on affected periods & seasons
        for pid in affected_periods:
            if "SURPLUS" in pid.upper():
                await self.db.surplus_periods.update_one(
                    {"surplus_id": pid},
                    {"$set": {"end_rating": None, "end_percent": None, "end_tier": None}},
                )
            else:
                await self.db.quarters.update_one(
                    {"quarter_id": pid},
                    {"$set": {"end_rating": None, "end_percent": None, "end_tier": None}},
                )
        for sid in affected_seasons:
            await self.db.seasons.update_one(
                {"season_id": sid},
                {"$set": {"end_rating": None, "end_percent": None, "end_tier": None}},
            )

        # 4. Rewind profile_state to baseline before start_d
        base_tier = get_tier_for_rating(base_rating, prev_scale_max)
        base_pct = compute_percent(base_rating, prev_scale_max)
        await self.db.profile_state.update_one(
            {"profile_id": "default"},
            {
                "$set": {
                    "current_rating": base_rating,
                    "current_tier": base_tier,
                    "current_percent": base_pct,
                    "scale_min": prev_scale_min,
                    "scale_max": prev_scale_max,
                    "active_routine_miss_streak": base_streak,
                    "last_settled_date": new_last_settled,
                    "updated_at": datetime.utcnow(),
                }
            },
        )

        # 5. Replay each settled day: chronological live events first, then overnight GAINS -> LOSSES -> DECAY
        for d in affected_dates:
            d_str = cal.format_date(d)
            day_live = live_by_date.get(d_str, [])
            await self.settle_day(
                d,
                live_events=day_live,
                routine_bonus_overnight=(d_str not in live_routine_bonus_dates),
            )

        # 6. Replay any surviving live events on dates AFTER end_d (e.g. today) strictly chronologically
        future_live_dates = sorted(d_str for d_str in live_by_date.keys() if d_str > end_str)
        for d_str in future_live_dates:
            season_id = cal.get_season_for_day(cal.parse_date(d_str))
            _, f_scale_max = await self._get_season_scale(season_id)
            replayed_done: Dict[str, float] = {}
            for ev in live_by_date[d_str]:
                if ev.get("event_type") in ("routine_all_done", "routine_all_uncomplete"):
                    continue
                await self._replay_live_event(ev, d_str, f_scale_max, replayed_done)
            await self.sync_daily_routine_bonus(d_str)
        # Ensure today's all-routines bonus stays consistent if today is unsettled and had no live events
        if today_str not in affected_strs and today_str not in future_live_dates:
            await self.sync_daily_routine_bonus(today_str)

        # 7. Recompute permanent peak from all surviving events + initial rating
        initial_r = clamp_rating(app_config.RATING_INITIAL, prev_scale_min, prev_scale_max)
        peak_rating = initial_r
        all_ev_cursor = self.db.rating_events.find({}, {"rating_after": 1, "rating_before": 1})
        async for ev in all_ev_cursor:
            peak_rating = max(peak_rating, float(ev.get("rating_after", 0.0)), float(ev.get("rating_before", 0.0)))
        cur_prof = await self.get_or_init_profile()
        peak_rating = max(peak_rating, cur_prof.current_rating)
        peak_pct = compute_percent(peak_rating, cur_prof.scale_max)
        peak_tier = get_tier_for_rating(peak_rating, cur_prof.scale_max)
        await self.db.profile_state.update_one(
            {"profile_id": "default"},
            {
                "$set": {
                    "peak_rating": peak_rating,
                    "peak_percent": peak_pct,
                    "peak_tier": peak_tier,
                }
            },
        )

        # Restore acknowledged_at timestamps on matching re-created overnight events
        # AND on all overnight events belonging to any date that was already acknowledged.
        for (d_str, ev_type, src_id), (acked_at, acked_by) in acked_map.items():
            update_fields: Dict[str, Any] = {"acknowledged_at": acked_at}
            if acked_by:
                update_fields["acknowledged_by"] = acked_by
            await self.db.rating_events.update_many(
                {
                    "date_str": d_str,
                    "event_type": ev_type,
                    "source_id": src_id,
                    "is_overnight_settlement": True,
                },
                {"$set": update_fields},
            )
        for d_str, acked_at in acked_dates_map.items():
            if d_str >= start_str:
                await self.db.rating_events.update_many(
                    {
                        "date_str": d_str,
                        "is_overnight_settlement": True,
                        "acknowledged_at": None,
                    },
                    {"$set": {"acknowledged_at": acked_at, "acknowledged_by": "prior_ack"}},
                )

        logger.info("Recomputed rating history across %d day(s): %s -> %s", len(affected_strs), start_str, affected_strs[-1])
        return affected_strs


rating_service = RatingService()
