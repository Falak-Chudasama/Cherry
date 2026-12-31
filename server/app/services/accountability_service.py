"""
Accountability and Ledger service for Cherry.
Enforces Personal Rules, Violations, Per-Period Junk Points (JP),
Quarter Keys (QK) shield, and Rating deductions when QK = 0.
"""
import uuid
import logging
from datetime import datetime
from typing import List, Optional, Tuple, Dict, Any
from app.core.database import get_db
from app.core.config import settings
from app.core import calendar as cal
from app.models.accountability_models import (
    RuleModel,
    ViolationRecordModel,
    JunkPointEntryModel,
    FoodJpMappingModel,
    QuarterKeyLedgerModel,
    JunkPointSummary,
)
from app.services.settings_service import settings_service
from app.services.rating_service import rating_service

logger = logging.getLogger(__name__)


class AccountabilityService:
    @property
    def db(self):
        return get_db()

    async def init_default_rules(self):
        await settings_service.init_default_rules()

    # --- Rules ---

    async def get_rules(self) -> List[RuleModel]:
        return await settings_service.get_rules(include_inactive=False)

    # --- Period Config Helpers ---

    def _is_surplus(self, period_id: str) -> bool:
        return "SURPLUS" in period_id.upper()

    async def _get_period_doc_and_limits(self, period_id: str) -> Tuple[Optional[Dict[str, Any]], float, int]:
        """Return (period_doc, jp_limit, initial_keys) for a Quarter or Surplus period."""
        cfg = await settings_service.get_settings()
        if self._is_surplus(period_id):
            doc = await self.db.surplus_periods.find_one({"surplus_id": period_id})
            default_limit = cfg.surplus_jp_limit
            default_keys = 1
        else:
            doc = await self.db.quarters.find_one({"quarter_id": period_id})
            default_limit = cfg.quarter_jp_limit
            default_keys = 3

        if doc:
            return doc, float(doc.get("jp_limit", default_limit)), int(doc.get("initial_keys", default_keys))
        return None, default_limit, default_keys

    # --- Violations & QK Shield ---

    async def record_violation(
        self,
        rule_id: str,
        date_str: str,
        period_id: str,
        evidence: str,
        rule_name: Optional[str] = None,
        notes: str = "",
        source: str = "manual",
        jp_entry_id: Optional[str] = None,
        violation_id: Optional[str] = None,
        edited_at: Optional[datetime] = None,
    ) -> ViolationRecordModel:
        from app.services.calendar_service import calendar_service
        await calendar_service.ensure_period_exists(period_id)

        if violation_id:
            existing = await self.db.violations.find_one({"violation_id": violation_id})
            if existing:
                if existing.get("deleted_at") is not None:
                    raise ValueError("Violation was deleted (delete-wins).")
                return ViolationRecordModel(**existing)

        if not rule_name:
            rule_doc = await self.db.rules.find_one({"rule_id": rule_id, "deleted_at": None})
            rule_name = rule_doc["name"] if rule_doc else rule_id

        now = edited_at or datetime.utcnow()
        v_id = violation_id or str(uuid.uuid4())

        # Consume 1 QK if available; otherwise deduct tier-scaled % of scale from rating
        remaining_keys = await self.get_quarter_keys_balance(period_id)
        qk_spent = 0
        rating_penalty = 0.0

        if remaining_keys > 0:
            await self.spend_quarter_key(
                quarter_id=period_id,
                date_str=date_str,
                reason=f"Violation: {rule_name} ({evidence})",
                violation_id=v_id,
            )
            qk_spent = 1
        else:
            if self._is_surplus(period_id):
                await self.db.surplus_periods.update_one(
                    {"surplus_id": period_id},
                    {"$inc": {"total_violations": 1}},
                )
            else:
                await self.db.quarters.update_one(
                    {"quarter_id": period_id},
                    {"$inc": {"total_violations": 1}},
                )
            ev = await rating_service.apply_violation_no_qk_penalty(
                violation_id=v_id,
                date_str=date_str,
                period_id=period_id,
                reason=rule_name,
                is_jp_overage=(source == "jp_overage"),
                occurred_at=now,
            )
            rating_penalty = abs(ev.delta)

        violation = ViolationRecordModel(
            violation_id=v_id,
            rule_id=rule_id,
            rule_name=rule_name,
            date_str=date_str,
            period_id=period_id,
            evidence=evidence,
            notes=notes,
            source=source,  # type: ignore[arg-type]
            jp_entry_id=jp_entry_id,
            qk_spent=qk_spent,
            rating_penalty=rating_penalty,
            is_confirmed=True,
            field_timestamps={"evidence": now, "notes": now, "rule_id": now},
            updated_at=now,
            timestamp=now,
        )
        await self.db.violations.insert_one(violation.model_dump())
        logger.info(
            "Recorded violation %s for rule %s on %s (qk_spent=%s, rating_penalty=%s).",
            violation.violation_id, rule_id, date_str, qk_spent, rating_penalty,
        )
        return violation

    async def get_period_violations(self, period_id: str) -> List[ViolationRecordModel]:
        cursor = self.db.violations.find({
            "$or": [{"period_id": period_id}, {"quarter_id": period_id}],
            "deleted_at": None,
        }).sort("timestamp", -1)
        return [ViolationRecordModel(**doc) async for doc in cursor]

    async def get_quarter_violations(self, quarter_id: str) -> List[ViolationRecordModel]:
        return await self.get_period_violations(quarter_id)

    async def get_day_violations(self, date_str: str) -> List[ViolationRecordModel]:
        cursor = self.db.violations.find({
            "date_str": date_str,
            "deleted_at": None,
        }).sort("timestamp", -1)
        return [ViolationRecordModel(**doc) async for doc in cursor]

    async def delete_violation(self, violation_id: str) -> bool:
        existing = await self.db.violations.find_one({"violation_id": violation_id, "deleted_at": None})
        if not existing:
            return False
        now = datetime.utcnow()
        res = await self.db.violations.update_one(
            {"violation_id": violation_id, "deleted_at": None},
            {"$set": {"deleted_at": now, "updated_at": now, "field_timestamps.deleted_at": now}},
        )
        if res.modified_count <= 0:
            return False

        period_id = existing.get("period_id") or existing.get("quarter_id")
        if period_id:
            await rating_service._recompute_period_qk_balances([period_id])

        # If this violation incurred a 0-QK rating penalty on an unsettled day (e.g. today),
        # remove that event and recalculate current rating cleanly.
        date_str = existing.get("date_str")
        profile = await rating_service.get_or_init_profile()
        is_settled = bool(profile.last_settled_date and date_str and date_str <= profile.last_settled_date)
        if is_settled:
            await rating_service.recompute_from_date(date_str)
        else:
            pen_ev = await self.db.rating_events.find_one(
                {
                    "source_id": violation_id,
                    "event_type": {"$in": ["violation_no_qk", "jp_overage_no_qk"]},
                }
            )
            if pen_ev:
                await self.db.rating_events.delete_one({"event_id": pen_ev["event_id"]})
            # Always rebalance unsettled live events so deleting an earlier QK-consuming
            # violation refunds a later violation promoted to qk_spent=1.
            await self._rebalance_unsettled_rating()
        return True

    async def _rebalance_unsettled_rating(self) -> None:
        from app.core.config import settings as app_cfg
        profile = await rating_service.get_or_init_profile()
        scale_min, scale_max = profile.scale_min, profile.scale_max
        if profile.last_settled_date:
            snap = await self.db.daily_rating_snapshots.find_one({"date_str": profile.last_settled_date})
            start_after = profile.last_settled_date
            base_rating = float(snap["end_rating"]) if snap else max(scale_min, min(scale_max, app_cfg.RATING_INITIAL))
            if snap:
                scale_max = float(snap.get("scale_max", scale_max))
                reset_ev = await self.db.rating_events.find_one(
                    {"date_str": profile.last_settled_date, "event_type": "seasonal_reset"},
                    sort=[("created_at", -1)],
                )
                if reset_ev:
                    base_rating = float(reset_ev["rating_after"])
            live_query: Dict[str, Any] = {"date_str": {"$gt": start_after}, "is_overnight_settlement": False}
        else:
            base_rating = max(scale_min, min(scale_max, app_cfg.RATING_INITIAL))
            live_query = {"is_overnight_settlement": False}

        from app.services.rating_service import (
            clamp_rating,
            compute_percent,
            get_tier_for_rating,
            _to_naive_utc,
        )
        live_cursor = self.db.rating_events.find(live_query).sort([("date_str", 1), ("occurred_at", 1), ("created_at", 1), ("_id", 1)])
        live_events = [doc async for doc in live_cursor]
        # Gather non-deleted violations on unsettled dates so freed QKs or backdated violations stay exact
        unsettled_v_query: Dict[str, Any] = {"deleted_at": None}
        if profile.last_settled_date:
            unsettled_v_query["date_str"] = {"$gt": profile.last_settled_date}
        unsettled_viols = {
            v["violation_id"]: v
            async for v in self.db.violations.find(unsettled_v_query)
        }
        seen_no_qk_vids: set[str] = set()
        filtered_events: List[Dict[str, Any]] = []
        for ev in live_events:
            et = ev.get("event_type")
            sid = ev.get("source_id")
            if et in ("violation_no_qk", "jp_overage_no_qk") and sid:
                v_doc = unsettled_viols.get(sid)
                if not v_doc:
                    db_v = await self.db.violations.find_one({"violation_id": sid})
                    if db_v and (db_v.get("deleted_at") is not None or int(db_v.get("qk_spent", 0)) > 0):
                        continue
                elif int(v_doc.get("qk_spent", 0)) > 0:
                    continue
                seen_no_qk_vids.add(sid)
            filtered_events.append(ev)
        for vid, v_doc in unsettled_viols.items():
            if int(v_doc.get("qk_spent", 0)) == 0 and vid not in seen_no_qk_vids:
                d_str = v_doc["date_str"]
                v_date = cal.parse_date(d_str)
                pid = v_doc.get("period_id") or cal.get_period_for_day(v_date)[1]
                sid = cal.get_season_for_day(v_date)
                is_jp = (v_doc.get("source") == "jp_overage")
                rule_lbl = v_doc.get("rule_name") or v_doc.get("rule_id") or "Rule violation"
                filtered_events.append({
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

        if live_events or filtered_events:
            by_date: Dict[str, List[Dict[str, Any]]] = {}
            for ev in filtered_events:
                by_date.setdefault(ev["date_str"], []).append(ev)
            if live_events:
                await self.db.rating_events.delete_many({"event_id": {"$in": [e["event_id"] for e in live_events]}})
            await self.db.profile_state.update_one(
                {"profile_id": "default"},
                {
                    "$set": {
                        "current_rating": base_rating,
                        "current_tier": get_tier_for_rating(base_rating, scale_max),
                        "current_percent": compute_percent(base_rating, scale_max),
                    }
                },
            )
            for d_str in sorted(by_date.keys()):
                _, s_max = await rating_service._get_season_scale(cal.get_season_for_day(cal.parse_date(d_str)))
                replayed_done: Dict[str, float] = {}
                ordered = await rating_service._sort_live_events_chronologically(by_date[d_str])
                for ev in ordered:
                    if ev.get("event_type") in ("routine_all_done", "routine_all_uncomplete"):
                        continue
                    await rating_service._replay_live_event(ev, d_str, s_max, replayed_done)
                await rating_service.sync_daily_routine_bonus(d_str)
        else:
            r = clamp_rating(base_rating, scale_min, scale_max)
            await self.db.profile_state.update_one(
                {"profile_id": "default"},
                {
                    "$set": {
                        "current_rating": r,
                        "current_tier": get_tier_for_rating(r, scale_max),
                        "current_percent": compute_percent(r, scale_max),
                    }
                },
            )

        # Recompute peak rating/tier accurately after removing/replaying unsettled events
        initial_r = clamp_rating(app_cfg.RATING_INITIAL, scale_min, scale_max)
        peak_rating = initial_r
        async for ev in self.db.rating_events.find({}, {"rating_after": 1, "rating_before": 1}):
            peak_rating = max(peak_rating, float(ev.get("rating_after", 0.0)), float(ev.get("rating_before", 0.0)))
        cur_prof = await rating_service.get_or_init_profile()
        peak_rating = max(peak_rating, cur_prof.current_rating)
        await self.db.profile_state.update_one(
            {"profile_id": "default"},
            {
                "$set": {
                    "peak_rating": peak_rating,
                    "peak_percent": compute_percent(peak_rating, cur_prof.scale_max),
                    "peak_tier": get_tier_for_rating(peak_rating, cur_prof.scale_max),
                }
            },
        )

    async def update_violation(self, violation_id: str, updates: Dict[str, Any]) -> Optional[ViolationRecordModel]:
        now = datetime.utcnow()
        updates = dict(updates)
        updates["updated_at"] = now
        for k in list(updates.keys()):
            if k not in ("updated_at", "field_timestamps"):
                updates[f"field_timestamps.{k}"] = now
        res = await self.db.violations.find_one_and_update(
            {"violation_id": violation_id, "deleted_at": None},
            {"$set": updates},
            return_document=True,
        )
        return ViolationRecordModel(**res) if res else None

    # --- Diet & Junk Points (Per-Period JP Shield) ---

    @staticmethod
    def compute_jp_value(
        jp_value: Optional[float] = None,
        base_score: Optional[float] = None,
        modifiers: Optional[float] = None,
        servings: Optional[float] = None,
    ) -> float:
        if base_score is not None and servings is not None:
            if base_score < 0 or base_score > 10:
                raise ValueError("base_score must be between 0 and 10.")
            if servings <= 0:
                raise ValueError("servings must be greater than 0.")
            mods = float(modifiers or 0.0)
            return round((float(base_score) + mods) * float(servings), 2)
        if jp_value is None:
            raise ValueError("Either jp_value or (base_score + servings) must be provided.")
        return round(float(jp_value), 2)

    async def add_junk_point_entry(
        self,
        date_str: str,
        period_id: str,
        food_item: str,
        jp_value: Optional[float] = None,
        base_score: Optional[float] = None,
        modifiers: Optional[float] = None,
        servings: Optional[float] = None,
        notes: str = "",
        entry_id: Optional[str] = None,
        edited_at: Optional[datetime] = None,
    ) -> Tuple[JunkPointEntryModel, JunkPointSummary]:
        """
        Record a Junk Point entry against the Quarter/Surplus JP limit.
        If the entry pushes accumulated period JP over the limit (or occurs when already over),
        each such entry is logged as a Violation (consuming 1 QK or -5% rating if QK = 0).
        """
        from app.services.calendar_service import calendar_service
        await calendar_service.ensure_period_exists(period_id)

        computed_jp = self.compute_jp_value(jp_value, base_score, modifiers, servings)
        now = edited_at or datetime.utcnow()

        pre_summary = await self.get_period_junk_points(period_id)
        will_exceed = (pre_summary.accumulated_jp + computed_jp) > pre_summary.limit

        entry = JunkPointEntryModel(
            entry_id=entry_id or str(uuid.uuid4()),
            date_str=date_str,
            period_id=period_id,
            food_item=food_item.strip(),
            base_score=round(float(base_score), 2) if base_score is not None else None,
            modifiers=round(float(modifiers), 2) if modifiers is not None else None,
            servings=round(float(servings), 2) if servings is not None else None,
            jp_value=computed_jp,
            notes=notes,
            exceeded_limit=will_exceed,
            field_timestamps={"food_item": now, "jp_value": now, "notes": now},
            updated_at=now,
            timestamp=now,
        )
        await self.db.junk_point_ledger.insert_one(entry.model_dump())

        period_summary = await self.get_period_junk_points(period_id)

        if will_exceed:
            await self.record_violation(
                rule_id="junk_point_limit",
                rule_name="Stay Within JP Limit",
                date_str=date_str,
                period_id=period_id,
                evidence=(
                    f"{entry.food_item} (+{computed_jp} JP) pushed {period_id} total to "
                    f"{period_summary.accumulated_jp} / {period_summary.limit} JP."
                ),
                source="jp_overage",
                jp_entry_id=entry.entry_id,
                edited_at=edited_at,
            )

        return entry, period_summary

    async def get_day_junk_points(self, date_str: str, period_id: Optional[str] = None) -> JunkPointSummary:
        if not period_id:
            try:
                _, period_id = cal.get_period_for_day(cal.parse_date(date_str))
            except Exception:
                period_id = None

        limit = float(settings.JUNK_POINT_LIMIT)
        if period_id:
            _, limit, _ = await self._get_period_doc_and_limits(period_id)

        cursor = self.db.junk_point_ledger.find({
            "date_str": date_str,
            "deleted_at": None,
        }).sort("timestamp", 1)
        entries = [JunkPointEntryModel(**doc) async for doc in cursor]
        accumulated = round(sum(e.jp_value for e in entries), 2)
        remaining = round(max(0.0, limit - accumulated), 2)

        return JunkPointSummary(
            scope="day",
            identifier=date_str,
            limit=limit,
            accumulated_jp=accumulated,
            remaining_jp=remaining,
            is_exceeded=accumulated > limit,
            entries=entries,
        )

    async def get_daily_junk_points_total(self, date_str: str) -> float:
        """Helper for lifecycle closure jobs and feedback summaries."""
        summary = await self.get_day_junk_points(date_str)
        return summary.accumulated_jp

    async def get_period_junk_points(self, period_id: str) -> JunkPointSummary:
        _, limit, _ = await self._get_period_doc_and_limits(period_id)
        cursor = self.db.junk_point_ledger.find({
            "$or": [{"period_id": period_id}, {"quarter_id": period_id}],
            "deleted_at": None,
        }).sort("timestamp", 1)
        entries = [JunkPointEntryModel(**doc) async for doc in cursor]
        accumulated = round(sum(e.jp_value for e in entries), 2)
        remaining = round(max(0.0, limit - accumulated), 2)

        return JunkPointSummary(
            scope="period",
            identifier=period_id,
            limit=limit,
            accumulated_jp=accumulated,
            remaining_jp=remaining,
            is_exceeded=accumulated > limit,
            entries=entries,
        )

    async def update_junk_point_entry(self, entry_id: str, updates: Dict[str, Any]) -> Optional[JunkPointEntryModel]:
        now = datetime.utcnow()
        clean = {k: v for k, v in updates.items() if v is not None}
        if "base_score" in clean or "servings" in clean or "modifiers" in clean:
            existing = await self.db.junk_point_ledger.find_one({"entry_id": entry_id, "deleted_at": None})
            if not existing:
                return None
            b = clean.get("base_score", existing.get("base_score"))
            m = clean.get("modifiers", existing.get("modifiers"))
            s = clean.get("servings", existing.get("servings"))
            clean["jp_value"] = self.compute_jp_value(clean.get("jp_value"), b, m, s)
        elif "jp_value" in clean:
            clean["jp_value"] = round(float(clean["jp_value"]), 2)

        clean["updated_at"] = now
        for k in list(clean.keys()):
            if k not in ("updated_at", "field_timestamps"):
                clean[f"field_timestamps.{k}"] = now

        res = await self.db.junk_point_ledger.find_one_and_update(
            {"entry_id": entry_id, "deleted_at": None},
            {"$set": clean},
            return_document=True,
        )
        if res:
            period_id = res.get("period_id") or res.get("quarter_id")
            if period_id:
                await self._recompute_period_jp_flags(period_id)
                refreshed = await self.db.junk_point_ledger.find_one({"entry_id": entry_id})
                return JunkPointEntryModel(**refreshed) if refreshed else JunkPointEntryModel(**res)
        return JunkPointEntryModel(**res) if res else None

    async def delete_junk_point_entry(self, entry_id: str) -> bool:
        existing = await self.db.junk_point_ledger.find_one({"entry_id": entry_id, "deleted_at": None})
        if not existing:
            return False
        now = datetime.utcnow()
        res = await self.db.junk_point_ledger.update_one(
            {"entry_id": entry_id, "deleted_at": None},
            {"$set": {"deleted_at": now, "updated_at": now, "field_timestamps.deleted_at": now}},
        )
        if res.modified_count <= 0:
            return False

        # Clean up any linked auto-generated jp_overage violation so QK & rating stay consistent
        linked_cursor = self.db.violations.find({"jp_entry_id": entry_id, "deleted_at": None})
        linked_ids = [doc["violation_id"] async for doc in linked_cursor]
        for v_id in linked_ids:
            await self.delete_violation(v_id)

        # Recompute exceeded_limit flags for surviving entries in this period chronologically
        period_id = existing.get("period_id") or existing.get("quarter_id")
        if period_id:
            await self._recompute_period_jp_flags(period_id)
        return True

    async def _recompute_period_jp_flags(self, period_id: str) -> None:
        _, limit, _ = await self._get_period_doc_and_limits(period_id)
        cursor = self.db.junk_point_ledger.find({
            "$or": [{"period_id": period_id}, {"quarter_id": period_id}],
            "deleted_at": None,
        }).sort([("timestamp", 1), ("entry_id", 1)])
        running = 0.0
        async for doc in cursor:
            val = float(doc.get("jp_value", 0.0))
            exceeded = (running + val) > limit
            running = round(running + val, 2)
            if bool(doc.get("exceeded_limit", False)) != exceeded:
                await self.db.junk_point_ledger.update_one(
                    {"entry_id": doc["entry_id"]},
                    {"$set": {"exceeded_limit": exceeded}},
                )

    # --- User-Managed Food JP Mappings (preserved for backward API compat) ---

    async def get_food_mappings(self) -> List[FoodJpMappingModel]:
        cursor = self.db.food_jp_mappings.find().sort("food_name", 1)
        return [FoodJpMappingModel(**doc) async for doc in cursor]

    async def set_food_mapping(self, food_name: str, default_jp: float, notes: str = "") -> FoodJpMappingModel:
        mapping = FoodJpMappingModel(
            food_name=food_name.strip(),
            default_jp=round(float(default_jp), 2),
            notes=notes,
        )
        await self.db.food_jp_mappings.update_one(
            {"food_name": mapping.food_name},
            {"$set": mapping.model_dump()},
            upsert=True,
        )
        return mapping

    async def delete_food_mapping(self, mapping_id: str) -> bool:
        res = await self.db.food_jp_mappings.delete_one({"mapping_id": mapping_id})
        return res.deleted_count > 0

    # --- Quarter Keys (Configurable 1..5, Period-Scoped) ---

    async def get_quarter_keys_balance(self, quarter_id: str) -> int:
        doc, _, default_keys = await self._get_period_doc_and_limits(quarter_id)
        if doc:
            return int(doc.get("remaining_keys", default_keys))
        return default_keys

    async def spend_quarter_key(
        self,
        quarter_id: str,
        date_str: str,
        reason: str,
        violation_id: Optional[str] = None,
    ) -> QuarterKeyLedgerModel:
        if violation_id:
            existing_tx = await self.db.quarter_key_ledger.find_one({"violation_id": violation_id})
            if existing_tx:
                return QuarterKeyLedgerModel(**existing_tx)

        current_balance = await self.get_quarter_keys_balance(quarter_id)
        new_balance = max(0, current_balance - 1)
        delta = new_balance - current_balance

        if self._is_surplus(quarter_id):
            await self.db.surplus_periods.update_one(
                {"surplus_id": quarter_id},
                {
                    "$set": {"remaining_keys": new_balance},
                    "$inc": {"total_violations": 1},
                },
            )
        else:
            await self.db.quarters.update_one(
                {"quarter_id": quarter_id},
                {
                    "$set": {"remaining_keys": new_balance},
                    "$inc": {"total_violations": 1},
                },
            )

        tx = QuarterKeyLedgerModel(
            tx_id=str(uuid.uuid4()),
            quarter_id=quarter_id,
            date_str=date_str,
            delta=delta,
            balance_after=new_balance,
            reason=reason,
            violation_id=violation_id,
            timestamp=datetime.utcnow(),
        )
        await self.db.quarter_key_ledger.insert_one(tx.model_dump())
        return tx

    async def get_quarter_key_ledger(self, quarter_id: str) -> List[QuarterKeyLedgerModel]:
        cursor = self.db.quarter_key_ledger.find({"quarter_id": quarter_id}).sort("timestamp", -1)
        return [QuarterKeyLedgerModel(**doc) async for doc in cursor]


accountability_service = AccountabilityService()
