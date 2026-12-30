"""
MongoDB connection and index management using Motor async client.
Supports multi-loop isolation to prevent 'Event loop is closed' errors during async tests.
"""
import asyncio
import logging
from typing import Optional, Dict
from motor.motor_asyncio import AsyncIOMotorClient, AsyncIOMotorDatabase
from pymongo import ASCENDING

from app.core.config import settings

logger = logging.getLogger(__name__)


class DatabaseManager:
    def __init__(self):
        self._clients: Dict[int, AsyncIOMotorClient] = {}

    def get_client(self, uri: Optional[str] = None) -> AsyncIOMotorClient:
        try:
            loop = asyncio.get_running_loop()
            loop_id = id(loop)
        except RuntimeError:
            loop_id = 0

        if loop_id not in self._clients:
            target_uri = uri or settings.MONGO_URI
            self._clients[loop_id] = AsyncIOMotorClient(target_uri, serverSelectionTimeoutMS=3000)
        return self._clients[loop_id]

    @property
    def db(self) -> AsyncIOMotorDatabase:
        return self.get_client()[settings.DATABASE_NAME]

    def connect(self, uri: Optional[str] = None) -> AsyncIOMotorDatabase:
        return self.get_client(uri)[settings.DATABASE_NAME]

    def close(self):
        for client in self._clients.values():
            try:
                client.close()
            except Exception:
                pass
        self._clients.clear()
        logger.info("MongoDB connections closed.")

    async def init_indexes(self):
        """Create necessary compound and unique indexes idempotently."""
        target_db = self.db
        try:
            # Verses
            await target_db.verses.create_index([("verse_id", ASCENDING)], unique=True)

            # Seasons
            await target_db.seasons.create_index([("season_id", ASCENDING)], unique=True)

            # Quarters
            await target_db.quarters.create_index([("quarter_id", ASCENDING)], unique=True)
            await target_db.quarters.create_index([("season_id", ASCENDING)])

            # Surplus Periods
            await target_db.surplus_periods.create_index([("surplus_id", ASCENDING)], unique=True)

            # Days
            await target_db.days.create_index([("date_str", ASCENDING)], unique=True)
            await target_db.days.create_index([("period_id", ASCENDING)])

            # Tasks & Goals
            await target_db.tasks.create_index([("task_id", ASCENDING)], unique=True)
            await target_db.tasks.create_index([("quarter_id", ASCENDING)])
            await target_db.tasks.create_index([("target_date", ASCENDING)])
            await target_db.goals.create_index([("goal_id", ASCENDING)], unique=True)
            await target_db.goals.create_index([("quarter_id", ASCENDING)])

            # Routines
            await target_db.routine_definitions.create_index([("routine_id", ASCENDING)], unique=True)
            await target_db.routine_occurrences.create_index(
                [("routine_id", ASCENDING), ("date_str", ASCENDING)], unique=True
            )

            # Plans & Todo Drafts
            await target_db.quarter_plans.create_index([("plan_id", ASCENDING)], unique=True)
            await target_db.quarter_plans.create_index([("quarter_id", ASCENDING)])
            await target_db.todo_drafts.create_index([("draft_id", ASCENDING)], unique=True)
            await target_db.todo_drafts.create_index([("date_str", ASCENDING)])

            # Accountability & Ledgers
            await target_db.quarter_key_ledger.create_index([("tx_id", ASCENDING)], unique=True)
            await target_db.quarter_key_ledger.create_index([("quarter_id", ASCENDING)])
            await target_db.junk_point_ledger.create_index([("entry_id", ASCENDING)], unique=True)
            await target_db.junk_point_ledger.create_index([("date_str", ASCENDING)])
            await target_db.junk_point_ledger.create_index([("period_id", ASCENDING)])
            await target_db.violations.create_index([("violation_id", ASCENDING)], unique=True)
            await target_db.violations.create_index([("period_id", ASCENDING)])
            await target_db.rules.create_index([("rule_id", ASCENDING)], unique=True)
            await target_db.food_jp_mappings.create_index([("food_name", ASCENDING)], unique=True)

            # Settings, Profile & Rating Engine
            await target_db.app_settings.create_index([("settings_id", ASCENDING)], unique=True)
            await target_db.profile_state.create_index([("profile_id", ASCENDING)], unique=True)
            await target_db.rating_events.create_index([("event_id", ASCENDING)], unique=True)
            await target_db.rating_events.create_index([("date_str", ASCENDING)])
            await target_db.rating_events.create_index([("period_id", ASCENDING)])
            await target_db.daily_rating_snapshots.create_index([("date_str", ASCENDING)], unique=True)
            await target_db.daily_rating_snapshots.create_index([("period_id", ASCENDING)])
            await target_db.app_opens.create_index([("date_str", ASCENDING)], unique=True)
            await target_db.client_presence.create_index([("client_id", ASCENDING)], unique=True)

            # Focus & Pomodoro
            await target_db.pomodoro_sessions.create_index([("session_id", ASCENDING)], unique=True)
            await target_db.pomodoro_sessions.create_index([("date_str", ASCENDING)])

            # Feedback & Summaries
            await target_db.daily_summaries.create_index(
                [("date_str", ASCENDING), ("version", ASCENDING)], unique=True
            )
            await target_db.friction_logs.create_index([("friction_id", ASCENDING)], unique=True)

            # Lifecycle Jobs (Mandatory unique constraint for idempotency)
            await target_db.lifecycle_jobs.create_index([("idempotency_key", ASCENDING)], unique=True)
            await target_db.lifecycle_jobs.create_index([("calendar_date", ASCENDING)])
            await target_db.lifecycle_jobs.create_index([("status", ASCENDING)])

            # Automatic Migration from legacy collections if present
            await self._run_migrations(target_db)

            # Notifications
            await target_db.notifications.create_index([("notification_id", ASCENDING)], unique=True)
            await target_db.notifications.create_index([("target_date", ASCENDING)])

            # Offline Sync Operations Ledger (idempotent retry protection)
            await target_db.sync_ops.create_index([("op_id", ASCENDING)], unique=True)
            await target_db.sync_ops.create_index([("processed_at", ASCENDING)])

            logger.info("MongoDB indexes verified successfully.")
        except Exception as e:
            logger.warning(f"Index initialization warning (non-fatal if offline): {e}")

    async def _run_migrations(self, target_db):
        """Idempotently migrate any legacy records into standard collections."""
        try:
            # Migrate task statuses cleanly to 3-state Kanban model ("Not started", "In progress", "Done")
            task_cursor = target_db.tasks.find({"status": {"$nin": ["Not started", "In progress", "Done"]}})
            async for t_doc in task_cursor:
                old_status = str(t_doc.get("status", "")).lower()
                if old_status in ("completed", "done"):
                    new_status = "Done"
                elif old_status in ("in_progress", "in-progress", "active"):
                    new_status = "In progress"
                else:
                    new_status = "Not started"
                
                updates = {"status": new_status}
                if not t_doc.get("period_id") and t_doc.get("quarter_id"):
                    updates["period_id"] = t_doc["quarter_id"]
                if not t_doc.get("period_type"):
                    pid = updates.get("period_id") or t_doc.get("period_id") or t_doc.get("quarter_id", "")
                    if "SURPLUS" in pid.upper():
                        updates["period_type"] = "SURPLUS"
                    elif "Q4" in pid.upper():
                        updates["period_type"] = "Q4"
                    elif "Q3" in pid.upper():
                        updates["period_type"] = "Q3"
                    elif "Q2" in pid.upper():
                        updates["period_type"] = "Q2"
                    else:
                        updates["period_type"] = "Q1"
                
                await target_db.tasks.update_one({"_id": t_doc["_id"]}, {"$set": updates})

            # Idempotently migrate legacy tier labels -> Hardened / Violent / Psycho
            tier_map = {
                "Soldier": "Hardened",
                "Reckless": "Violent",
                "Rogue": "Psycho",
            }
            for old_t, new_t in tier_map.items():
                await target_db.profile_state.update_many({"current_tier": old_t}, {"$set": {"current_tier": new_t}})
                await target_db.profile_state.update_many({"peak_tier": old_t}, {"$set": {"peak_tier": new_t}})
                await target_db.rating_events.update_many({"tier_before": old_t}, {"$set": {"tier_before": new_t}})
                await target_db.rating_events.update_many({"tier_after": old_t}, {"$set": {"tier_after": new_t}})
                await target_db.daily_rating_snapshots.update_many({"end_tier": old_t}, {"$set": {"end_tier": new_t}})
                await target_db.quarters.update_many({"end_tier": old_t}, {"$set": {"end_tier": new_t}})
                await target_db.surplus_periods.update_many({"end_tier": old_t}, {"$set": {"end_tier": new_t}})
                await target_db.seasons.update_many({"end_tier": old_t}, {"$set": {"end_tier": new_t}})
                await target_db.days.update_many({"end_tier": old_t}, {"$set": {"end_tier": new_t}})

            ev_cursor = target_db.rating_events.find(
                {"description": {"$regex": r"\b(Soldier|Reckless|Rogue)\b"}}
            )
            async for ev_doc in ev_cursor:
                desc = str(ev_doc.get("description", ""))
                updated_desc = desc
                for old_t, new_t in tier_map.items():
                    updated_desc = updated_desc.replace(old_t, new_t)
                if updated_desc != desc:
                    await target_db.rating_events.update_one(
                        {"_id": ev_doc["_id"]},
                        {"$set": {"description": updated_desc}},
                    )
        except Exception as exc:
            logger.warning(f"Data migration warning: {exc}")

    async def is_healthy(self) -> bool:
        try:
            await self.db.command("ping")
            return True
        except Exception:
            return False


db_manager = DatabaseManager()


def get_db() -> AsyncIOMotorDatabase:
    return db_manager.db
