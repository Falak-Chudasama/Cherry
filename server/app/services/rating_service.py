"""
Deterministic Profile, Rating, Heatmap & Settlement Engine for Cherry.

Rules (initial scale 0-100, starting at 60 = Soldier):
- Tiers:
  * Professional: 80 - 100% (#FFE7AE)
  * Soldier:      60 - 79%  (#FFAF5D)
  * Reckless:     30 - 59%  (#A662D4)
  * Rogue:         0 - 29%  (#79788D)
- Percentages are ALWAYS % of scale_max (never % of current rating).
- Tasks (tier-scaled: Rogue / Reckless / Soldier / Professional):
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
      Pro -> 70% (Soldier mid), Soldier -> 45% (Reckless mid), Reckless -> 15% (Rogue mid), Rogue -> -7%
"""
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
)
from app.models.task_models import TaskModel, RoutineOccurrenceModel

logger = logging.getLogger(__name__)

# Tier-scaled percentages (fraction of scale_max)
# Gains diminish as you climb; penalties & decay escalate as you climb.
MUST_DONE_FRAC: Dict[TierName, float] = {
    "Rogue": 0.0100,
    "Reckless": 0.0080,
    "Soldier": 0.0060,
    "Professional": 0.0040,
}
MUST_MISS_FRAC: Dict[TierName, float] = {
    "Rogue": 0.0060,
    "Reckless": 0.0120,
    "Soldier": 0.0200,
    "Professional": 0.0300,
}
SHOULD_DONE_FRAC: Dict[TierName, float] = {
    "Rogue": 0.0150,
    "Reckless": 0.0115,
    "Soldier": 0.0085,
    "Professional": 0.0060,
}
SHOULD_MISS_FRAC: Dict[TierName, float] = {
    "Rogue": 0.0030,
    "Reckless": 0.0060,
    "Soldier": 0.0100,
    "Professional": 0.0150,
}

ROUTINE_ALL_DONE_FRAC: Dict[TierName, float] = {
    "Rogue": 0.0050,
    "Reckless": 0.0035,
    "Soldier": 0.0025,
    "Professional": 0.0020,
}

ROUTINE_MISS_FRAC: Dict[TierName, float] = {
    "Rogue": 0.0050,
    "Reckless": 0.0100,
    "Soldier": 0.0150,
    "Professional": 0.0250,
}

NO_LOGIN_FRAC: Dict[TierName, float] = {
    "Rogue": 0.0150,
    "Reckless": 0.0300,
    "Soldier": 0.0400,
    "Professional": 0.0600,
}

QUARTERLY_DECAY_FRAC: Dict[TierName, float] = {
    "Rogue": 0.030,
    "Reckless": 0.050,
    "Soldier": 0.080,
    "Professional": 0.100,
}

QK_ZERO_VIOLATION_FRAC: Dict[TierName, float] = {
    "Rogue": 0.020,
    "Reckless": 0.040,
    "Soldier": 0.060,
    "Professional": 0.100,
}

# Unused Quarter Key rewards scale higher at lower tiers to aid recovery.
QK_UNUSED_BONUS_FRAC: Dict[TierName, float] = {
    "Rogue": 0.035,
    "Reckless": 0.030,
    "Soldier": 0.025,
    "Professional": 0.020,
}

SEASONAL_RESET_TARGET_FRAC: Dict[TierName, float] = {
    "Professional": 0.70,  # Middle of Soldier (60-80)
    "Soldier": 0.45,       # Middle of Reckless (30-60)
    "Reckless": 0.15,      # Middle of Rogue (0-30)
}
ROGUE_SEASONAL_DECAY_FRAC = 0.070

PERIOD_CLOSE_EVENT_TYPES = {"quarterly_decay", "seasonal_reset", "qk_bonus"}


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
        return "Soldier"
    if pct >= 30.0:
        return "Reckless"
    return "Rogue"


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

    # --- App Open Tracking ---

    async def record_app_open(self, date_str: Optional[str] = None, source: str = "web") -> AppOpenModel:
        target_str = date_str or cal.format_date(cal.today_local())
        now = datetime.utcnow()
        await self.db.app_opens.update_one(
            {"date_str": target_str},
            {
                "$setOnInsert": {"date_str": target_str, "first_opened_at": now},
                "$set": {"last_opened_at": now},
                "$addToSet": {"sources": source},
            },
            upsert=True,
        )
        await self.db.days.update_one(
            {"date_str": target_str},
            {
                "$set": {"app_opened": True},
                "$addToSet": {"app_opened_sources": source},
            },
        )
        doc = await self.db.app_opens.find_one({"date_str": target_str})
        return AppOpenModel(**doc)

    # --- Live Task & Violation Rating Triggers ---

    async def apply_task_status_change(
        self,
        task: TaskModel,
        was_done: bool,
        is_done: bool,
        date_str: Optional[str] = None,
    ) -> Optional[RatingEventModel]:
        if was_done == is_done:
            return None

        tier_l = (task.tier or "Must Do").lower()
        if "routine" in tier_l:
            # Routine points are evaluated as a single +1% daily bonus when ALL scheduled routines are Done.
            target_str = date_str or cal.format_date(cal.today_local())
            return await self.sync_daily_routine_bonus(target_str)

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
            )

        # Uncompleting a previously completed task reverses the exact gain earned (including 0 at ceiling)
        last_done = await self.db.rating_events.find_one(
            {"source_id": task.task_id, "event_type": "task_done"},
            sort=[("created_at", -1), ("_id", -1)],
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
        )

    async def sync_daily_routine_bonus(
        self,
        date_str: str,
        is_overnight: bool = False,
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
            )

        return None

    async def apply_violation_no_qk_penalty(
        self,
        violation_id: str,
        date_str: str,
        period_id: str,
        reason: str,
        is_jp_overage: bool = False,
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
        )

    # --- 12:00 AM Daily & Period Settlement ---

    async def settle_day(self, target_d: date) -> Optional[DailyRatingSnapshotModel]:
        """
        Deterministically settle a past calendar day at 12:00 AM next day (or during catch-up):
        1. No-Login check (if neither web nor mobile opened on target_d)
        2. Routine miss check + Never-Miss-Twice (2x on adjacent Day 2, 1x Day 3+)
        3. Expired Must/Should task penalties (if final scheduled day == target_d and != Done)
        4. Record DailyRatingSnapshot (end_rating, end_percent, end_tier)
        5. Period/Season closing transitions (Decay, QK bonus, Seasonal reset)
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
        scale_min, scale_max = await self._get_season_scale(season_id)

        start_rating = profile.current_rating
        events_count = 0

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

        # 1. No-Login Check
        open_doc = await self.db.app_opens.find_one({"date_str": target_str})
        app_opened = open_doc is not None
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

        # 2. Routine Adherence & Never-Miss-Twice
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
                    routine_total += 1
                    if get_task_status_for_date(t, target_str) != "Done":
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
            if routine_total > 0:
                bonus_ev = await self.sync_daily_routine_bonus(target_str, is_overnight=True)
                if bonus_ev is not None:
                    events_count += 1

        await self.db.profile_state.update_one(
            {"profile_id": "default"},
            {"$set": {"active_routine_miss_streak": new_streak}},
        )

        is_bad_day = routine_total > 0 and routine_missed == routine_total

        # 3. Expired Must Do / Should Do tasks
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

        # Check if target_d is the final day of its period
        _, period_end_d = cal.get_period_date_range(period_id)
        is_period_end = (target_d == period_end_d)
        is_season_end = cal.is_season_closing_day(target_d)

        if is_period_end:
            events_count += await self._settle_period_pre_reset(
                target_d, period_type, period_id, season_id, scale_max
            )

        # Snapshot end-of-day rating BEFORE any next-season soft reset so Day/Quarter/Season
        # history records the true closing rating for that day/period/season.
        final_profile = await self.get_or_init_profile()
        end_rating = final_profile.current_rating
        end_percent = compute_percent(end_rating, scale_max)
        end_tier = get_tier_for_rating(end_rating, scale_max)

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

    async def _settle_period_pre_reset(
        self,
        target_d: date,
        period_type: str,
        period_id: str,
        season_id: str,
        scale_max: float,
    ) -> int:
        """Apply Quarter Decay (within same season) & Unused QK Bonus at period close."""
        target_str = cal.format_date(target_d)
        events_added = 0
        is_season_end = cal.is_season_closing_day(target_d)
        has_surplus_next = (period_type == "Q4" and cal.get_days_in_month(target_d.year, target_d.month) > 28)

        if period_type == "SURPLUS":
            p_doc = await self.db.surplus_periods.find_one({"surplus_id": period_id})
            remaining_keys = int(p_doc.get("remaining_keys", 0)) if p_doc else 0
        else:
            q_doc = await self.db.quarters.find_one({"quarter_id": period_id})
            remaining_keys = int(q_doc.get("remaining_keys", 0)) if q_doc else 0

        # 1. Quarterly Decay (only on Q1->Q2, Q2->Q3, Q3->Q4 transitions within same season)
        if period_type in ("Q1", "Q2", "Q3", "Q4") and not is_season_end and not has_surplus_next:
            prof = await self.get_or_init_profile()
            cur_tier = get_tier_for_rating(prof.current_rating, scale_max)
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
            events_added += 1

        # 2. Unused QK Bonus (higher reward at lower tiers: Pro 2.0%, Soldier 2.5%, Reckless 3.0%, Rogue 3.5%)
        if remaining_keys > 0:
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
            events_added += 1

        # Snapshot Quarter / Surplus ending rating BEFORE seasonal reset
        prof_end = await self.get_or_init_profile()
        p_end_rating = prof_end.current_rating
        p_end_pct = compute_percent(p_end_rating, scale_max)
        p_end_tier = get_tier_for_rating(p_end_rating, scale_max)

        if period_type == "SURPLUS":
            await self.db.surplus_periods.update_one(
                {"surplus_id": period_id},
                {"$set": {"end_rating": p_end_rating, "end_percent": p_end_pct, "end_tier": p_end_tier}},
            )
        else:
            await self.db.quarters.update_one(
                {"quarter_id": period_id},
                {"$set": {"end_rating": p_end_rating, "end_percent": p_end_pct, "end_tier": p_end_tier}},
            )

        if is_season_end:
            await self.db.seasons.update_one(
                {"season_id": season_id},
                {"$set": {"end_rating": p_end_rating, "end_percent": p_end_pct, "end_tier": p_end_tier}},
            )

        return events_added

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
        if cur_tier == "Rogue":
            decay_amt = round(ROGUE_SEASONAL_DECAY_FRAC * scale_max, 2)
            await self._apply_delta(
                date_str=target_str,
                period_id=period_id,
                season_id=season_id,
                event_type="seasonal_reset",
                raw_delta=-decay_amt,
                description=f"Season {season_id} reset (Rogue: -7%)",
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
        return {
            **profile.model_dump(),
            "tier_color": TIER_COLORS[profile.current_tier],
            "tier_colors": TIER_COLORS,
            "bands": {
                "Rogue": {"min": 0, "max": 29},
                "Reckless": {"min": 30, "max": 59},
                "Soldier": {"min": 60, "max": 79},
                "Professional": {"min": 80, "max": 100},
            },
        }

    async def get_morning_settlement(self) -> Dict[str, Any]:
        cursor = self.db.rating_events.find(
            {"is_overnight_settlement": True, "acknowledged_at": None}
        ).sort("created_at", 1)
        events = [RatingEventModel(**doc) async for doc in cursor]
        if not events:
            return {
                "has_pending": False,
                "gain_total": 0.0,
                "loss_total": 0.0,
                "net_delta": 0.0,
                "tier_before": None,
                "tier_after": None,
                "events": [],
            }

        gain_total = round(sum(e.delta for e in events if e.delta > 0), 2)
        loss_total = round(sum(e.delta for e in events if e.delta < 0), 2)
        return {
            "has_pending": True,
            "gain_total": gain_total,
            "loss_total": loss_total,
            "net_delta": round(gain_total + loss_total, 2),
            "tier_before": events[0].tier_before,
            "tier_after": events[-1].tier_after,
            "events": [e.model_dump() for e in events],
        }

    async def acknowledge_morning_settlement(self, event_ids: Optional[List[str]] = None) -> int:
        query: Dict[str, Any] = {"is_overnight_settlement": True, "acknowledged_at": None}
        if event_ids:
            query["event_id"] = {"$in": event_ids}
        res = await self.db.rating_events.update_many(
            query,
            {"$set": {"acknowledged_at": datetime.utcnow()}},
        )
        return res.modified_count

    async def get_rating_history(self) -> Dict[str, Any]:
        """Return Quarter-level and Season-level % rating progression series."""
        quarters_cursor = self.db.quarters.find(
            {"end_percent": {"$ne": None}, "deleted_at": None}
        ).sort("start_date", 1)
        quarter_points = []
        async for q in quarters_cursor:
            quarter_points.append({
                "id": q["quarter_id"],
                "label": q["quarter_id"],
                "start_date": q["start_date"],
                "end_date": q["end_date"],
                "end_rating": q["end_rating"],
                "end_percent": q["end_percent"],
                "end_tier": q["end_tier"],
                "scale_max": q.get("scale_max", 100.0),
            })

        seasons_cursor = self.db.seasons.find(
            {"end_percent": {"$ne": None}}
        ).sort([("year", 1), ("month", 1)])
        season_points = []
        async for s in seasons_cursor:
            season_points.append({
                "id": s["season_id"],
                "label": s.get("name", s["season_id"]),
                "end_rating": s["end_rating"],
                "end_percent": s["end_percent"],
                "end_tier": s["end_tier"],
                "scale_max": s.get("scale_max", 100.0),
            })

        return {
            "quarters": quarter_points,
            "seasons": season_points,
        }

    async def get_heatmap_data(self, year: Optional[int] = None) -> List[Dict[str, Any]]:
        query: Dict[str, Any] = {}
        if year is not None:
            query["date_str"] = {"$regex": f"^{year:04d}-"}

        # Aggregate daily net point gains/losses (excluding period-close transitions)
        daily_net: Dict[str, float] = {}
        daily_period_delta: Dict[str, float] = {}
        daily_last_ev: Dict[str, Dict[str, Any]] = {}
        ev_cursor = self.db.rating_events.find(query).sort([("date_str", 1), ("created_at", 1), ("_id", 1)])
        async for ev in ev_cursor:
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
        """Reconcile remaining_keys and total_violations from non-deleted violations."""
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
            v_cursor = self.db.violations.find({
                "$or": [{"period_id": pid}, {"quarter_id": pid}],
                "deleted_at": None,
            })
            total_violations = 0
            qk_spent_total = 0
            async for v in v_cursor:
                total_violations += 1
                qk_spent_total += int(v.get("qk_spent", 0))

            remaining_keys = max(0, initial_keys - qk_spent_total)
            await col.update_one(
                {id_field: pid},
                {"$set": {"remaining_keys": remaining_keys, "total_violations": total_violations}},
            )

    async def recompute_from_date(self, start_date_str: str) -> List[str]:
        """
        Deterministically rewind and replay daily settlements from start_date_str
        through the previously last settled date (at most yesterday).

        Used when backlogged offline sync operations (app_open, task completions,
        routines, JP entries, violations) arrive for already-settled past days.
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

        # 2. Collect surviving live (non-overnight) events >= start_str
        #    Routine all-done bonuses are excluded for settled past days because settle_day re-syncs them.
        live_cursor = self.db.rating_events.find({
            "date_str": {"$gte": start_str},
            "is_overnight_settlement": False,
        }).sort([("date_str", 1), ("created_at", 1), ("_id", 1)])
        live_by_date: Dict[str, List[Dict[str, Any]]] = {}
        async for ev in live_cursor:
            ev_type = ev.get("event_type")
            src_id = ev.get("source_id")
            d_str = ev["date_str"]
            if ev_type in ("routine_all_done", "routine_all_uncomplete") and d_str <= cal.format_date(end_d):
                continue
            # Skip events whose source record was soft-deleted
            if ev_type in ("task_done", "task_uncomplete") and src_id:
                t_doc = await self.db.tasks.find_one({"task_id": src_id})
                if t_doc and t_doc.get("deleted_at") is not None:
                    continue
            if ev_type in ("violation_no_qk", "jp_overage_no_qk") and src_id:
                v_doc = await self.db.violations.find_one({"violation_id": src_id})
                if v_doc and v_doc.get("deleted_at") is not None:
                    continue
            live_by_date.setdefault(d_str, []).append(ev)

        # 3. Clear old snapshots, events, task expiration flags, and period closing snapshots >= start_str
        affected_dates = cal.get_date_sequence(start_d, end_d)
        affected_strs = [cal.format_date(d) for d in affected_dates]
        affected_periods = list({cal.get_period_for_day(d)[1] for d in affected_dates})
        affected_seasons = list({cal.get_season_for_day(d) for d in affected_dates})

        # Preserve acknowledged_at for unchanged overnight events (avoids re-popping dismissed alerts)
        acked_cursor = self.db.rating_events.find(
            {
                "date_str": {"$gte": start_str},
                "is_overnight_settlement": True,
                "acknowledged_at": {"$ne": None},
            },
            {"date_str": 1, "event_type": 1, "source_id": 1, "acknowledged_at": 1},
        )
        acked_map: Dict[Tuple[str, str, Optional[str]], datetime] = {}
        async for a_ev in acked_cursor:
            key = (a_ev["date_str"], a_ev["event_type"], a_ev.get("source_id"))
            acked_map[key] = a_ev["acknowledged_at"]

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

        # Reconcile period QK balances from non-deleted violations
        await self._recompute_period_qk_balances(affected_periods)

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

        # 5. Replay each settled day chronologically: live events first, then settle_day
        for d in affected_dates:
            d_str = cal.format_date(d)
            for ev in live_by_date.get(d_str, []):
                await self._apply_delta(
                    date_str=d_str,
                    period_id=ev["period_id"],
                    season_id=ev["season_id"],
                    event_type=ev["event_type"],
                    raw_delta=float(ev["delta"]),
                    description=ev["description"],
                    source_id=ev.get("source_id"),
                    is_overnight=False,
                )
            await self.settle_day(d)

        # 6. Replay any surviving live events on dates AFTER end_d (e.g. today)
        future_live_dates = sorted(d_str for d_str in live_by_date.keys() if d_str > cal.format_date(end_d))
        for d_str in future_live_dates:
            for ev in live_by_date[d_str]:
                await self._apply_delta(
                    date_str=d_str,
                    period_id=ev["period_id"],
                    season_id=ev["season_id"],
                    event_type=ev["event_type"],
                    raw_delta=float(ev["delta"]),
                    description=ev["description"],
                    source_id=ev.get("source_id"),
                    is_overnight=False,
                )
        # Ensure today's all-routines bonus stays consistent if today is unsettled
        if today_str not in affected_strs:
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
        for (d_str, ev_type, src_id), acked_at in acked_map.items():
            await self.db.rating_events.update_many(
                {
                    "date_str": d_str,
                    "event_type": ev_type,
                    "source_id": src_id,
                    "is_overnight_settlement": True,
                },
                {"$set": {"acknowledged_at": acked_at}},
            )

        logger.info("Recomputed rating history across %d day(s): %s -> %s", len(affected_strs), start_str, affected_strs[-1])
        return affected_strs


rating_service = RatingService()
