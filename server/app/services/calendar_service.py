"""
Calendar domain service for managing the Quarter System hierarchy:
Verse, Season, Quarter, SurplusPeriod, and Day.
"""
import re
from datetime import date, datetime
from typing import Optional, List, Tuple, Dict, Any
from app.core.database import get_db
from app.core import calendar as cal
from app.core.config import settings as app_config
from app.models.calendar_models import (
    VerseModel,
    SeasonModel,
    QuarterModel,
    SurplusPeriodModel,
    DayModel,
)
from app.services.settings_service import settings_service


class CalendarService:
    @property
    def db(self):
        return get_db()

    async def ensure_verse_exists(self, year: int) -> VerseModel:
        """Ensure the calendar year Verse record exists."""
        verse_id = cal.get_verse_id(year)
        doc = await self.db.verses.find_one({"verse_id": verse_id})
        if doc:
            return VerseModel(**doc)

        verse = VerseModel(
            verse_id=verse_id,
            year=year,
            season_ids=[cal.get_season_id(year, m) for m in range(1, 13)],
            status="active",
        )
        await self.db.verses.insert_one(verse.model_dump())
        return verse

    async def ensure_season_exists(self, year: int, month: int) -> SeasonModel:
        """Ensure the calendar month Season record exists."""
        await self.ensure_verse_exists(year)
        season_id = cal.get_season_id(year, month)
        doc = await self.db.seasons.find_one({"season_id": season_id})
        if doc:
            return SeasonModel(**doc)

        quarter_ids = [cal.get_quarter_id(year, month, q) for q in range(1, 5)]
        has_surplus = cal.get_days_in_month(year, month) > 28
        surplus_id = cal.get_surplus_id(year, month) if has_surplus else None

        season = SeasonModel(
            season_id=season_id,
            year=year,
            month=month,
            name=cal.get_season_name(year, month),
            verse_id=cal.get_verse_id(year),
            quarter_ids=quarter_ids,
            surplus_id=surplus_id,
            scale_min=app_config.RATING_SCALE_MIN,
            scale_max=app_config.RATING_SCALE_MAX,
            status="active",
        )
        await self.db.seasons.insert_one(season.model_dump())

        # Also initialize the 4 quarters
        for q in range(1, 5):
            await self.ensure_quarter_exists(year, month, q)

        # Initialize surplus period if applicable
        if has_surplus:
            await self.ensure_surplus_exists(year, month)

        return season

    async def ensure_quarter_exists(self, year: int, month: int, quarter_num: int) -> QuarterModel:
        """Ensure a Quarter record exists (exactly 7 days) with snapshotted settings."""
        quarter_id = cal.get_quarter_id(year, month, quarter_num)
        doc = await self.db.quarters.find_one({"quarter_id": quarter_id})
        if doc:
            return QuarterModel(**doc)

        cfg = await settings_service.get_settings()
        season_id = cal.get_season_id(year, month)
        season_doc = await self.db.seasons.find_one({"season_id": season_id})
        scale_min = float(season_doc.get("scale_min", app_config.RATING_SCALE_MIN)) if season_doc else app_config.RATING_SCALE_MIN
        scale_max = float(season_doc.get("scale_max", app_config.RATING_SCALE_MAX)) if season_doc else app_config.RATING_SCALE_MAX

        start_d, end_d = cal.get_quarter_date_range(year, month, quarter_num)
        day_ids = [cal.format_date(d) for d in cal.get_quarter_dates(year, month, quarter_num)]

        quarter = QuarterModel(
            quarter_id=quarter_id,
            season_id=season_id,
            verse_id=cal.get_verse_id(year),
            quarter_num=quarter_num,
            start_date=cal.format_date(start_d),
            end_date=cal.format_date(end_d),
            day_ids=day_ids,
            scale_min=scale_min,
            scale_max=scale_max,
            initial_keys=3,
            remaining_keys=3,
            jp_limit=cfg.quarter_jp_limit,
            total_violations=0,
            status="active",
        )
        await self.db.quarters.insert_one(quarter.model_dump())
        return quarter

    async def ensure_surplus_exists(self, year: int, month: int) -> Optional[SurplusPeriodModel]:
        """Ensure a Surplus Period record exists for months with > 28 days."""
        total_days = cal.get_days_in_month(year, month)
        if total_days <= 28:
            return None

        surplus_id = cal.get_surplus_id(year, month)
        doc = await self.db.surplus_periods.find_one({"surplus_id": surplus_id})
        if doc:
            return SurplusPeriodModel(**doc)

        cfg = await settings_service.get_settings()
        season_id = cal.get_season_id(year, month)
        season_doc = await self.db.seasons.find_one({"season_id": season_id})
        scale_min = float(season_doc.get("scale_min", app_config.RATING_SCALE_MIN)) if season_doc else app_config.RATING_SCALE_MIN
        scale_max = float(season_doc.get("scale_max", app_config.RATING_SCALE_MAX)) if season_doc else app_config.RATING_SCALE_MAX

        start_d, end_d = cal.get_surplus_date_range(year, month)
        day_ids = [cal.format_date(d) for d in cal.get_surplus_dates(year, month)]

        surplus = SurplusPeriodModel(
            surplus_id=surplus_id,
            season_id=season_id,
            verse_id=cal.get_verse_id(year),
            start_date=cal.format_date(start_d),
            end_date=cal.format_date(end_d),
            day_ids=day_ids,
            scale_min=scale_min,
            scale_max=scale_max,
            initial_keys=1,
            remaining_keys=1,
            jp_limit=cfg.surplus_jp_limit,
            total_violations=0,
            status="active",
        )
        await self.db.surplus_periods.insert_one(surplus.model_dump())
        return surplus

    async def ensure_day_exists(self, d: date) -> DayModel:
        """Ensure an individual calendar-day record exists and is linked to its parent hierarchy."""
        date_str = cal.format_date(d)
        doc = await self.db.days.find_one({"date_str": date_str})
        if doc:
            return DayModel(**doc)

        # Make sure parent entities exist
        await self.ensure_season_exists(d.year, d.month)
        period_type, period_id = cal.get_period_for_day(d)

        day = DayModel(
            date_str=date_str,
            period_type=period_type,
            period_id=period_id,
            season_id=cal.get_season_id(d.year, d.month),
            verse_id=cal.get_verse_id(d.year),
            status="active",
            is_bad_day=False,
            bad_day_reasons=[],
        )
        await self.db.days.insert_one(day.model_dump())
        return day

    async def get_active_quarter(self, target_date: Optional[date] = None) -> Optional[QuarterModel]:
        """Get the Quarter corresponding to target_date (or today_local)."""
        d = target_date or cal.today_local()
        period_type, period_id = cal.get_period_for_day(d)
        if period_type == "SURPLUS":
            # If currently in surplus, the last quarter was Q4
            period_id = cal.get_quarter_id(d.year, d.month, 4)
        doc = await self.db.quarters.find_one({"quarter_id": period_id})
        return QuarterModel(**doc) if doc else None

    async def get_day(self, date_str: str) -> Optional[DayModel]:
        doc = await self.db.days.find_one({"date_str": date_str})
        return DayModel(**doc) if doc else None

    async def get_existing_periods(self) -> List[str]:
        """
        Return all existing Quarter and Surplus period IDs in the database,
        sorted chronologically. Falls back to the current active period if none exist.
        """
        period_pattern = re.compile(r"^(\d{4})-(\d{2})-(Q[1-4]|SURPLUS)$")
        order_map = {"Q1": 1, "Q2": 2, "Q3": 3, "Q4": 4, "SURPLUS": 5}

        quarter_ids = await self.db.quarters.distinct("quarter_id")
        surplus_ids = await self.db.surplus_periods.distinct("surplus_id")
        task_period_ids = await self.db.tasks.distinct("period_id")
        task_quarter_ids = await self.db.tasks.distinct("quarter_id")
        plan_quarter_ids = await self.db.quarter_plans.distinct("quarter_id")

        candidates = set()
        for raw_id in (*quarter_ids, *surplus_ids, *task_period_ids, *task_quarter_ids, *plan_quarter_ids):
            if isinstance(raw_id, str) and period_pattern.match(raw_id):
                candidates.add(raw_id)

        if not candidates:
            _, today_period_id = cal.get_period_for_day(cal.today_local())
            candidates.add(today_period_id)

        def sort_key(pid: str) -> Tuple[int, int, int]:
            m = period_pattern.match(pid)
            assert m is not None
            return (int(m.group(1)), int(m.group(2)), order_map[m.group(3)])

        return sorted(candidates, key=sort_key)

    async def close_day(self, date_str: str, is_bad: bool = False, reasons: Optional[List[str]] = None) -> bool:
        """Close a Day record deterministically."""
        res = await self.db.days.update_one(
            {"date_str": date_str},
            {
                "$set": {
                    "status": "closed",
                    "closure_completed": True,
                    "is_bad_day": is_bad,
                    "bad_day_reasons": reasons or [],
                    "closed_at": datetime.utcnow(),
                }
            },
        )
        return res.modified_count > 0

    async def close_quarter(self, quarter_id: str) -> bool:
        """Close a Quarter record."""
        res = await self.db.quarters.update_one(
            {"quarter_id": quarter_id},
            {"$set": {"status": "closed", "closed_at": datetime.utcnow()}},
        )
        return res.modified_count > 0

    async def close_season(self, season_id: str) -> bool:
        """Close a Season record."""
        res = await self.db.seasons.update_one(
            {"season_id": season_id},
            {"$set": {"status": "closed", "closed_at": datetime.utcnow()}},
        )
        return res.modified_count > 0

    async def close_verse(self, verse_id: str) -> bool:
        """Close a Verse record."""
        res = await self.db.verses.update_one(
            {"verse_id": verse_id},
            {"$set": {"status": "closed", "closed_at": datetime.utcnow()}},
        )
        return res.modified_count > 0

    async def ensure_period_exists(self, period_id: str) -> None:
        """Ensure the Season and Quarter/Surplus record exists for any period_id."""
        year, month, p_type = cal.parse_period_id(period_id)
        await self.ensure_season_exists(year, month)
        if p_type == "SURPLUS":
            await self.ensure_surplus_exists(year, month)
        else:
            await self.ensure_quarter_exists(year, month, int(p_type[1]))

    async def ensure_global_notes(self) -> Dict[str, Any]:
        """
        Return the persistent global Notes document (`notes` + `notice_items`).
        Notes carry across all Quarters and Surplus Periods until explicitly changed.
        Performs a one-time migration from the most recently updated existing period
        so previously saved notes are preserved.
        """
        doc = await self.db.global_notes.find_one({"notes_id": "global"})
        if doc:
            return doc

        def _naive_utc(value: Any) -> Optional[datetime]:
            if not isinstance(value, datetime):
                return None
            return value.replace(tzinfo=None)

        best_notices: List[Dict[str, Any]] = []
        best_notices_ts: Optional[datetime] = None
        best_notes = ""
        best_notes_ts: Optional[datetime] = None

        for col in (self.db.quarters, self.db.surplus_periods):
            cursor = col.find(
                {
                    "$or": [
                        {"notice_items.0": {"$exists": True}},
                        {"notes": {"$nin": ["", None]}},
                    ]
                },
                {"notice_items": 1, "notes": 1, "field_timestamps": 1, "created_at": 1},
            )
            async for p_doc in cursor:
                fts = p_doc.get("field_timestamps") or {}
                fallback_ts = _naive_utc(p_doc.get("created_at")) or datetime.min

                items = p_doc.get("notice_items") or []
                if items:
                    ts = _naive_utc(fts.get("notice_items")) or fallback_ts
                    if best_notices_ts is None or ts > best_notices_ts:
                        best_notices_ts = ts
                        best_notices = items

                text = str(p_doc.get("notes") or "")
                if text:
                    ts = _naive_utc(fts.get("notes")) or fallback_ts
                    if best_notes_ts is None or ts > best_notes_ts:
                        best_notes_ts = ts
                        best_notes = text

        field_timestamps: Dict[str, datetime] = {}
        if best_notices_ts and best_notices_ts != datetime.min:
            field_timestamps["notice_items"] = best_notices_ts
        if best_notes_ts and best_notes_ts != datetime.min:
            field_timestamps["notes"] = best_notes_ts

        seed_doc = {
            "notes_id": "global",
            "notes": best_notes,
            "notice_items": best_notices,
            "field_timestamps": field_timestamps,
        }
        await self.db.global_notes.update_one(
            {"notes_id": "global"},
            {"$setOnInsert": seed_doc},
            upsert=True,
        )
        return await self.db.global_notes.find_one({"notes_id": "global"}) or seed_doc

    async def get_period_summary(self, period_id: str) -> Dict[str, Any]:
        """Return Quarter/Surplus summary metrics, period-scoped insights/summary, and global persistent notes."""
        await self.ensure_period_exists(period_id)
        global_notes = await self.ensure_global_notes()
        year, month, p_type = cal.parse_period_id(period_id)
        is_surplus = p_type == "SURPLUS"

        if is_surplus:
            p_doc = await self.db.surplus_periods.find_one({"surplus_id": period_id}) or {}
        else:
            p_doc = await self.db.quarters.find_one({"quarter_id": period_id}) or {}

        tasks_cursor = self.db.tasks.find({
            "$or": [{"period_id": period_id}, {"quarter_id": period_id}],
            "deleted_at": None,
        })
        by_tier = {
            "Routine": {"total": 0, "done": 0},
            "Must Do": {"total": 0, "done": 0},
            "Should Do": {"total": 0, "done": 0},
        }
        tasks_total = 0
        tasks_done = 0
        tasks_missed = 0
        async for t in tasks_cursor:
            tasks_total += 1
            if t.get("status") == "Done":
                tasks_done += 1
            elif t.get("settled_missed_on"):
                tasks_missed += 1
            tier = t.get("tier") or "Must Do"
            if tier in by_tier:
                by_tier[tier]["total"] += 1
                if t.get("status") == "Done":
                    by_tier[tier]["done"] += 1

        jp_cursor = self.db.junk_point_ledger.aggregate([
            {"$match": {"$or": [{"period_id": period_id}, {"quarter_id": period_id}], "deleted_at": None}},
            {"$group": {"_id": None, "total": {"$sum": "$jp_value"}, "count": {"$sum": 1}}},
        ])
        jp_res = await jp_cursor.to_list(length=1)
        jp_total = round(float(jp_res[0]["total"]), 2) if jp_res else 0.0
        jp_count = int(jp_res[0]["count"]) if jp_res else 0
        jp_limit = float(p_doc.get("jp_limit", 20.0 if is_surplus else 50.0))

        violations_count = await self.db.violations.count_documents({
            "$or": [{"period_id": period_id}, {"quarter_id": period_id}],
            "deleted_at": None,
        })

        day_ids = p_doc.get("day_ids", [])
        bad_days_count = await self.db.days.count_documents({
            "date_str": {"$in": day_ids},
            "is_bad_day": True,
        })

        return {
            "period_id": period_id,
            "period_type": p_type,
            "season_id": p_doc.get("season_id", cal.get_season_id(year, month)),
            "start_date": p_doc.get("start_date"),
            "end_date": p_doc.get("end_date"),
            "status": p_doc.get("status", "active"),
            "scale_min": p_doc.get("scale_min", 0.0),
            "scale_max": p_doc.get("scale_max", 100.0),
            "start_rating": p_doc.get("start_rating"),
            "end_rating": p_doc.get("end_rating"),
            "end_percent": p_doc.get("end_percent"),
            "end_tier": p_doc.get("end_tier"),
            "initial_keys": p_doc.get("initial_keys", 1 if is_surplus else 3),
            "remaining_keys": p_doc.get("remaining_keys", 1 if is_surplus else 3),
            "violations_count": violations_count,
            "jp_total": jp_total,
            "jp_limit": jp_limit,
            "jp_remaining": round(max(0.0, jp_limit - jp_total), 2),
            "jp_exceeded": jp_total > jp_limit,
            "jp_entries_count": jp_count,
            "tasks_total": tasks_total,
            "tasks_done": tasks_done,
            "tasks_missed": tasks_missed,
            "tasks_by_tier": by_tier,
            "bad_days_count": bad_days_count,
            "notes": global_notes.get("notes", ""),
            "summary_notes": p_doc.get("summary_notes", ""),
            "notice_items": global_notes.get("notice_items", []),
            "insight_items": p_doc.get("insight_items", []),
        }

    async def update_period_notes(
        self,
        period_id: str,
        notes: Optional[str] = None,
        summary_notes: Optional[str] = None,
        notice_items: Optional[List[Dict[str, Any]]] = None,
        insight_items: Optional[List[Dict[str, Any]]] = None,
    ) -> Dict[str, Any]:
        """
        Update persistent global Notes (`notes`, `notice_items`) across all periods,
        and period-scoped Insights & Summary (`insight_items`, `summary_notes`) for this Quarter/Surplus only.
        """
        await self.ensure_period_exists(period_id)
        _, _, p_type = cal.parse_period_id(period_id)
        now = datetime.utcnow()

        global_updates: Dict[str, Any] = {}
        period_updates: Dict[str, Any] = {}

        if notes is not None:
            await self.ensure_global_notes()
            global_updates["notes"] = notes
            global_updates["field_timestamps.notes"] = now
        if notice_items is not None:
            await self.ensure_global_notes()
            cleaned_notices = [
                {
                    "id": str(item.get("id") or ""),
                    "text": str(item.get("text") or "").strip(),
                    "created_at": str(item.get("created_at") or now.isoformat()),
                }
                for item in notice_items
                if str(item.get("text") or "").strip()
            ]
            global_updates["notice_items"] = cleaned_notices
            global_updates["field_timestamps.notice_items"] = now

        if summary_notes is not None:
            period_updates["summary_notes"] = summary_notes
            period_updates["field_timestamps.summary_notes"] = now
        if insight_items is not None:
            cleaned_insights = [
                {
                    "id": str(item.get("id") or ""),
                    "text": str(item.get("text") or "").strip(),
                    "created_at": str(item.get("created_at") or now.isoformat()),
                }
                for item in insight_items
                if str(item.get("text") or "").strip()
            ]
            period_updates["insight_items"] = cleaned_insights
            period_updates["field_timestamps.insight_items"] = now

        if global_updates:
            await self.db.global_notes.update_one(
                {"notes_id": "global"},
                {"$set": global_updates},
                upsert=True,
            )

        if period_updates:
            if p_type == "SURPLUS":
                await self.db.surplus_periods.update_one({"surplus_id": period_id}, {"$set": period_updates})
            else:
                await self.db.quarters.update_one({"quarter_id": period_id}, {"$set": period_updates})

        return await self.get_period_summary(period_id)


calendar_service = CalendarService()
