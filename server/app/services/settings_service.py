"""
Settings and Manual Reference Rules service for Cherry.
Key invariant: Settings changes (JP limit, QK count, Surplus configs) ONLY take effect
starting in the NEXT Quarter or Surplus Period, never mid-period.
"""
import uuid
import logging
from datetime import datetime
from typing import List, Optional, Dict, Any
from app.core.database import get_db
from app.core.config import settings as app_config
from app.core import calendar as cal
from app.models.accountability_models import AppSettingsModel, RuleModel

logger = logging.getLogger(__name__)

DEFAULT_MANUAL_RULES = [
    {
        "rule_id": "no_games",
        "name": "No Games",
        "description": "Zero gaming or prohibited unproductive habits during the Quarter.",
        "is_active": True,
        "is_system": True,
    },
    {
        "rule_id": "junk_point_limit",
        "name": "Stay Within JP Limit",
        "description": "Accumulated Junk Points within a Quarter or Surplus period must not exceed the configured JP limit.",
        "is_active": True,
        "is_system": True,
    },
    {
        "rule_id": "no_skip_all_routines",
        "name": "Complete Routine Tasks",
        "description": "Leaving all routine tasks undone marks the day as a Bad Day.",
        "is_active": True,
        "is_system": True,
    },
]


class SettingsService:
    @property
    def db(self):
        return get_db()

    async def get_settings(self) -> AppSettingsModel:
        doc = await self.db.app_settings.find_one({"settings_id": "global"})
        if doc:
            return AppSettingsModel(**doc)
        default_cfg = AppSettingsModel(
            settings_id="global",
            quarter_jp_limit=float(app_config.JUNK_POINT_LIMIT),
            quarter_initial_keys=min(app_config.QUARTER_KEYS_MAX, app_config.QUARTER_KEYS_INITIAL),
            surplus_jp_limit=float(app_config.SURPLUS_JUNK_POINT_LIMIT),
            surplus_initial_keys=min(app_config.QUARTER_KEYS_MAX, app_config.SURPLUS_KEYS_INITIAL),
        )
        await self.db.app_settings.update_one(
            {"settings_id": "global"},
            {"$setOnInsert": default_cfg.model_dump()},
            upsert=True,
        )
        return default_cfg

    async def update_settings(
        self,
        quarter_jp_limit: Optional[float] = None,
        quarter_initial_keys: Optional[int] = None,
        surplus_jp_limit: Optional[float] = None,
        surplus_initial_keys: Optional[int] = None,
    ) -> AppSettingsModel:
        """
        Update global settings for future Quarters and Surplus Periods.
        Validates QK range (1..5) and JP limits (>= 0).
        Applies ONLY to untouched future periods (start_date > today), never the active period.
        """
        current = await self.get_settings()

        if quarter_jp_limit is not None:
            if quarter_jp_limit < 0:
                raise ValueError("quarter_jp_limit must be >= 0.")
            current.quarter_jp_limit = round(float(quarter_jp_limit), 2)

        if quarter_initial_keys is not None:
            if quarter_initial_keys < 1 or quarter_initial_keys > app_config.QUARTER_KEYS_MAX:
                raise ValueError(f"quarter_initial_keys must be between 1 and {app_config.QUARTER_KEYS_MAX}.")
            current.quarter_initial_keys = int(quarter_initial_keys)

        if surplus_jp_limit is not None:
            if surplus_jp_limit < 0:
                raise ValueError("surplus_jp_limit must be >= 0.")
            current.surplus_jp_limit = round(float(surplus_jp_limit), 2)

        if surplus_initial_keys is not None:
            if surplus_initial_keys < 1 or surplus_initial_keys > app_config.QUARTER_KEYS_MAX:
                raise ValueError(f"surplus_initial_keys must be between 1 and {app_config.QUARTER_KEYS_MAX}.")
            current.surplus_initial_keys = int(surplus_initial_keys)

        current.updated_at = datetime.utcnow()
        await self.db.app_settings.replace_one(
            {"settings_id": "global"},
            current.model_dump(),
            upsert=True,
        )

        # Propagate ONLY to pre-created future periods that haven't started yet
        today_str = cal.format_date(cal.today_local())
        await self.db.quarters.update_many(
            {
                "start_date": {"$gt": today_str},
                "status": "active",
                "total_violations": 0,
            },
            {
                "$set": {
                    "jp_limit": current.quarter_jp_limit,
                    "initial_keys": current.quarter_initial_keys,
                    "remaining_keys": current.quarter_initial_keys,
                }
            },
        )
        await self.db.surplus_periods.update_many(
            {
                "start_date": {"$gt": today_str},
                "status": "active",
                "total_violations": 0,
            },
            {
                "$set": {
                    "jp_limit": current.surplus_jp_limit,
                    "initial_keys": current.surplus_initial_keys,
                    "remaining_keys": current.surplus_initial_keys,
                }
            },
        )

        return current

    # --- Manual Reference Rules ---

    async def init_default_rules(self) -> None:
        now = datetime.utcnow()
        for r in DEFAULT_MANUAL_RULES:
            doc = {
                **r,
                "field_timestamps": {"name": now, "description": now, "is_active": now},
                "deleted_at": None,
                "created_at": now,
                "updated_at": now,
            }
            await self.db.rules.update_one(
                {"rule_id": r["rule_id"]},
                {"$setOnInsert": doc},
                upsert=True,
            )

    async def get_rules(self, include_inactive: bool = False) -> List[RuleModel]:
        query: Dict[str, Any] = {"deleted_at": None}
        if not include_inactive:
            query["is_active"] = True
        cursor = self.db.rules.find(query).sort("created_at", 1)
        rules = [RuleModel(**doc) async for doc in cursor]
        if not rules and not include_inactive:
            # Initialize defaults only if collection has no non-deleted rules at all
            total = await self.db.rules.count_documents({"deleted_at": None})
            if total == 0:
                await self.init_default_rules()
                cursor = self.db.rules.find(query).sort("created_at", 1)
                rules = [RuleModel(**doc) async for doc in cursor]
        return rules

    async def create_rule(
        self,
        name: str,
        description: str = "",
        rule_id: Optional[str] = None,
        is_active: bool = True,
    ) -> RuleModel:
        now = datetime.utcnow()
        rule = RuleModel(
            rule_id=rule_id or str(uuid.uuid4()),
            name=name.strip(),
            description=description.strip(),
            is_active=is_active,
            is_system=False,
            field_timestamps={"name": now, "description": now, "is_active": now},
            created_at=now,
            updated_at=now,
        )
        await self.db.rules.insert_one(rule.model_dump())
        return rule

    async def update_rule(self, rule_id: str, updates: Dict[str, Any]) -> Optional[RuleModel]:
        now = datetime.utcnow()
        set_fields: Dict[str, Any] = {"updated_at": now}
        for key in ("name", "description", "is_active"):
            if key in updates and updates[key] is not None:
                val = updates[key].strip() if isinstance(updates[key], str) else updates[key]
                set_fields[key] = val
                set_fields[f"field_timestamps.{key}"] = now

        res = await self.db.rules.find_one_and_update(
            {"rule_id": rule_id, "deleted_at": None},
            {"$set": set_fields},
            return_document=True,
        )
        return RuleModel(**res) if res else None

    async def delete_rule(self, rule_id: str) -> bool:
        now = datetime.utcnow()
        res = await self.db.rules.update_one(
            {"rule_id": rule_id, "deleted_at": None},
            {"$set": {"deleted_at": now, "updated_at": now, "field_timestamps.deleted_at": now}},
        )
        return res.modified_count > 0


settings_service = SettingsService()
