"""
Offline Sync Protocol Service for Cherry.

Guarantees:
- Ordered, idempotent replay backed by the `sync_ops` unique op_id ledger.
- No MongoDB multi-document transactions assumed (safe retry if interrupted
  between entity write and recording op_id).
- Field-level Last-Write-Wins (LWW) using `field_timestamps` (naive UTC).
- Delete-wins tombstone protection (`deleted_at != None`).
- Delayed recomputation when backlogged phone records affect already-settled days.
- Returns a fresh snapshot window (current period, next period, active routines,
  unfinished tasks, rules, settings, profile, morning settlement).
"""
import logging
from datetime import date, datetime, timezone
from typing import Any, Dict, List, Optional, Set
from pymongo.errors import DuplicateKeyError

from app.core.database import get_db
from app.core import calendar as cal
from app.models.sync_models import (
    SyncOpResult,
    SyncOperation,
    SyncRequest,
    SyncResponse,
)
from app.models.task_models import (
    RoutineDefinitionModel,
    RoutineOccurrenceModel,
    TaskModel,
)
from app.services.accountability_service import accountability_service
from app.services.calendar_service import calendar_service
from app.services.rating_service import (
    get_task_last_scheduled_date,
    get_task_scheduled_dates,
    get_task_status_for_date,
    rating_service,
)
from app.services.settings_service import settings_service
from app.services.task_service import task_service

logger = logging.getLogger(__name__)


def _to_naive_utc(dt: datetime) -> datetime:
    """Normalize any datetime to naive UTC for consistent MongoDB comparison."""
    if dt.tzinfo is not None:
        return dt.astimezone(timezone.utc).replace(tzinfo=None)
    return dt


def _utc_to_local_date(dt: datetime) -> date:
    """Convert a naive or aware UTC datetime to configured local calendar date."""
    aware_utc = dt if dt.tzinfo is not None else dt.replace(tzinfo=timezone.utc)
    return aware_utc.astimezone(cal.get_timezone()).date()


def _serialize(obj: Any) -> Any:
    """Recursively strip MongoDB `_id` and convert datetimes to ISO strings."""
    if isinstance(obj, datetime):
        return obj.isoformat()
    if isinstance(obj, date):
        return obj.isoformat()
    if isinstance(obj, list):
        return [_serialize(x) for x in obj]
    if isinstance(obj, dict):
        return {k: _serialize(v) for k, v in obj.items() if k != "_id"}
    return obj


def _parse_iso_dt(value: Any) -> Optional[datetime]:
    if value is None:
        return None
    if isinstance(value, datetime):
        return _to_naive_utc(value)
    if isinstance(value, str):
        try:
            return _to_naive_utc(datetime.fromisoformat(value.replace("Z", "+00:00")))
        except ValueError:
            return None
    return None


def _is_lww_winner(
    existing_doc: Dict[str, Any],
    field_name: str,
    incoming_ts: datetime,
) -> bool:
    """
    Field-level LWW comparison.
    When timestamps match exactly, later arrival wins (`>=`).
    """
    fts = existing_doc.get("field_timestamps") or {}
    existing_ts = _parse_iso_dt(fts.get(field_name)) or _parse_iso_dt(existing_doc.get("updated_at"))
    if existing_ts is None:
        return True
    return incoming_ts >= existing_ts


class SyncService:
    @property
    def db(self):
        return get_db()

    async def process_sync(self, req: SyncRequest) -> SyncResponse:
        results: List[SyncOpResult] = []
        affected_dates: Set[str] = set()

        # Record sync heartbeat WITHOUT fabricating a user login (app_open).
        await rating_service.record_client_sync(
            client_id=req.client_id,
            source=req.client_source,
        )

        for op in req.ops:
            res = await self._process_single_op(req.client_id, req.client_source, op, affected_dates)
            results.append(res)

        recomputed_dates: List[str] = []
        if affected_dates:
            profile = await rating_service.get_or_init_profile()
            if profile.last_settled_date:
                min_date = min(affected_dates)
                if min_date <= profile.last_settled_date:
                    recomputed_dates = await rating_service.recompute_from_date(min_date)

        snapshot = await self.build_snapshot() if req.include_snapshot else None
        return SyncResponse(
            results=results,
            recomputedDates=recomputed_dates,
            serverTime=datetime.utcnow().isoformat() + "Z",
            snapshot=snapshot,
        )

    async def _record_op(
        self,
        client_id: str,
        op: SyncOperation,
        status: str,
        reason: Optional[str] = None,
    ) -> bool:
        """
        Insert op_id into `sync_ops`. Returns False if it was already recorded
        (duplicate race).
        """
        doc = {
            "op_id": op.op_id,
            "client_id": client_id,
            "entity": op.entity,
            "record_id": op.record_id,
            "action": op.action,
            "status": status,
            "reason": reason,
            "edited_at": _to_naive_utc(op.edited_at),
            "processed_at": datetime.utcnow(),
        }
        try:
            await self.db.sync_ops.insert_one(doc)
            return True
        except DuplicateKeyError:
            return False

    async def _process_single_op(
        self,
        client_id: str,
        client_source: Optional[str],
        op: SyncOperation,
        affected_dates: Set[str],
    ) -> SyncOpResult:
        # 1. Fast idempotency check against `sync_ops`
        existing_op = await self.db.sync_ops.find_one({"op_id": op.op_id})
        if existing_op:
            return SyncOpResult(
                opId=op.op_id,
                entity=op.entity,
                recordId=op.record_id,
                action=op.action,
                status="duplicate",
                reason=existing_op.get("reason") or "Already processed.",
            )

        edited_at = _to_naive_utc(op.edited_at)

        try:
            status, reason = await self._dispatch_op(client_id, client_source, op, edited_at, affected_dates)
        except ValueError as exc:
            status, reason = "rejected", str(exc)
        except Exception as exc:
            logger.exception("Sync op %s (%s/%s) failed: %s", op.op_id, op.entity, op.record_id, exc)
            status, reason = "rejected", f"Internal error: {exc}"

        recorded = await self._record_op(client_id, op, status, reason)
        if not recorded:
            return SyncOpResult(
                opId=op.op_id,
                entity=op.entity,
                recordId=op.record_id,
                action=op.action,
                status="duplicate",
                reason="Already processed.",
            )

        return SyncOpResult(
            opId=op.op_id,
            entity=op.entity,
            recordId=op.record_id,
            action=op.action,
            status=status,  # type: ignore[arg-type]
            reason=reason,
        )

    async def _dispatch_op(
        self,
        client_id: str,
        client_source: Optional[str],
        op: SyncOperation,
        edited_at: datetime,
        affected_dates: Set[str],
    ) -> tuple[str, Optional[str]]:
        entity = op.entity
        if entity == "app_open":
            return await self._apply_app_open(client_id, client_source, op, edited_at, affected_dates)
        if entity == "settlement_ack":
            return await self._apply_settlement_ack(client_id, client_source, op)
        if entity == "task":
            return await self._apply_task(op, edited_at, affected_dates)
        if entity == "routine_definition":
            return await self._apply_routine_definition(op, edited_at)
        if entity == "routine_occurrence":
            return await self._apply_routine_occurrence(op, edited_at, affected_dates)
        if entity == "jp_entry":
            return await self._apply_jp_entry(op, edited_at, affected_dates)
        if entity == "violation":
            return await self._apply_violation(op, edited_at, affected_dates)
        if entity == "rule":
            return await self._apply_rule(op, edited_at)
        if entity == "period_notes":
            return await self._apply_period_notes(op, edited_at)
        if entity == "settings":
            return await self._apply_settings(op)
        return "rejected", f"Unsupported entity: {entity}"

    # --- Entity Handlers ---

    async def _apply_app_open(
        self,
        client_id: str,
        client_source: Optional[str],
        op: SyncOperation,
        edited_at: datetime,
        affected_dates: Set[str],
    ) -> tuple[str, Optional[str]]:
        if op.action == "delete":
            return "rejected", "app_open records cannot be deleted."
        date_str = str(op.fields.get("date_str") or op.record_id)
        d = cal.parse_date(date_str)  # validates YYYY-MM-DD
        source = str(op.fields.get("source") or client_source or "android")
        resolved_client_id = str(op.fields.get("client_id") or client_id or source)
        await calendar_service.ensure_day_exists(d)
        await rating_service.record_app_open(
            date_str=date_str,
            source=source,
            client_id=resolved_client_id,
            opened_at=edited_at,
        )
        affected_dates.add(date_str)
        return "applied", None

    async def _apply_settlement_ack(
        self,
        client_id: str,
        client_source: Optional[str],
        op: SyncOperation,
    ) -> tuple[str, Optional[str]]:
        if op.action == "delete":
            return "rejected", "settlement_ack cannot be deleted."
        raw_ids = op.fields.get("event_ids")
        event_ids = [str(x) for x in raw_ids if x] if isinstance(raw_ids, list) else None
        raw_dates = op.fields.get("dates")
        dates = [str(x) for x in raw_dates if x] if isinstance(raw_dates, list) else None
        if not event_ids and not dates and op.record_id and len(op.record_id) == 10 and op.record_id[4] == "-":
            dates = [op.record_id]
        source = str(op.fields.get("source") or client_source or "android")
        resolved_client_id = str(op.fields.get("client_id") or client_id or source)
        await rating_service.acknowledge_morning_settlement(
            event_ids=event_ids,
            dates=dates,
            client_id=resolved_client_id,
            source=source,
        )
        return "applied", None

    async def _apply_task(
        self,
        op: SyncOperation,
        edited_at: datetime,
        affected_dates: Set[str],
    ) -> tuple[str, Optional[str]]:
        existing = await self.db.tasks.find_one({"task_id": op.record_id})
        edited_local_date = _utc_to_local_date(edited_at)
        edited_date_str = cal.format_date(edited_local_date)

        if op.action == "delete":
            if not existing:
                return "applied", "Task already absent."
            if existing.get("deleted_at") is not None:
                return "applied", "Task already deleted."
            t_old = TaskModel(**existing)
            await task_service.delete_task(op.record_id)
            for d in get_task_scheduled_dates(t_old):
                affected_dates.add(cal.format_date(d))
            return "applied", None

        if op.action == "create":
            if existing:
                if existing.get("deleted_at") is not None:
                    return "rejected", "Record was deleted (delete-wins)."
                # Idempotent crash-retry: record already created with this ID
                return "applied", "Record already exists."

            f = op.fields
            target_date = f.get("target_date")
            period_id = f.get("period_id") or f.get("quarter_id")
            if not period_id:
                anchor = cal.parse_date(target_date) if target_date else edited_local_date
                period_type, period_id = cal.get_period_for_day(anchor)
            else:
                _, _, period_type = cal.parse_period_id(period_id)

            await calendar_service.ensure_period_exists(period_id)
            if target_date:
                await calendar_service.ensure_day_exists(cal.parse_date(target_date))

            status = f.get("status", "Not started")
            if status not in ("Not started", "In progress", "Done"):
                return "rejected", f"Invalid status: {status}"

            # Validate anti-cheat relative to the phone's edit date, not server arrival date
            if status == "Done":
                temp_task = TaskModel(
                    task_id=op.record_id,
                    title=str(f.get("title") or "Untitled"),
                    status="Not started",
                    tier=f.get("tier") or "Must Do",
                    period_id=period_id,
                    period_type=period_type,
                    target_date=target_date,
                    start_day=f.get("start_day"),
                    end_day=f.get("end_day"),
                    scheduled_days=f.get("scheduled_days"),
                    subtasks=f.get("subtasks") or [],
                )
                last_d = get_task_last_scheduled_date(temp_task)
                if last_d is not None and last_d < edited_local_date:
                    return (
                        "rejected",
                        f"Cannot mark '{temp_task.title}' Done after its final day ({cal.format_date(last_d)}).",
                    )

            raw_daily_statuses = f.get("daily_statuses")
            daily_statuses = raw_daily_statuses if isinstance(raw_daily_statuses, dict) else None

            created = await task_service.create_task(
                task_id=op.record_id,
                period_id=period_id,
                period_type=period_type,
                title=str(f.get("title") or "Untitled"),
                description=str(f.get("description") or ""),
                tier=f.get("tier") or "Must Do",
                priority=f.get("priority"),
                status=status,
                target_date=target_date,
                deadline=f.get("deadline"),
                estimated_minutes=int(f.get("estimated_minutes", 30)),
                start_day=f.get("start_day"),
                end_day=f.get("end_day"),
                scheduled_days=f.get("scheduled_days"),
                subtasks=f.get("subtasks"),
                routine_carry_status=f.get("routine_carry_status"),
                source_routine_id=f.get("source_routine_id"),
                daily_statuses=daily_statuses,
                edited_at=edited_at,
                completion_date_str=edited_date_str,
            )
            # Mark scheduled dates and completion date for recomputation if past settled date
            if target_date:
                affected_dates.add(target_date)
            if status == "Done":
                affected_dates.add(edited_date_str)
            if daily_statuses:
                affected_dates.update(str(ds) for ds in daily_statuses.keys())
            for d in get_task_scheduled_dates(created):
                affected_dates.add(cal.format_date(d))
            return "applied", None

        # op.action == "update"
        if not existing:
            return "rejected", "Task not found."
        if existing.get("deleted_at") is not None:
            return "rejected", "Record was deleted (delete-wins)."

        existing_task = TaskModel(**existing)
        allowed_fields = {
            "title",
            "description",
            "status",
            "tier",
            "priority",
            "period_id",
            "period_type",
            "target_date",
            "deadline",
            "estimated_minutes",
            "actual_minutes",
            "start_day",
            "end_day",
            "scheduled_days",
            "subtasks",
            "routine_carry_status",
            "order_index",
            "daily_statuses",
        }
        set_updates: Dict[str, Any] = {}
        applied_fields: List[str] = []
        daily_dates_changed: Set[str] = set()

        for k, v in op.fields.items():
            if k not in allowed_fields:
                continue
            if k == "daily_statuses" and isinstance(v, dict):
                fts = existing.get("field_timestamps") or {}
                for ds_date, ds_status in v.items():
                    if ds_status not in ("Not started", "In progress", "Done"):
                        return "rejected", f"Invalid status: {ds_status}"
                    existing_ds_ts = _parse_iso_dt(fts.get(f"daily_statuses:{ds_date}"))
                    if existing_ds_ts is not None and edited_at < existing_ds_ts:
                        continue
                    prev_st = get_task_status_for_date(existing_task, str(ds_date))
                    if prev_st == "Done" and ds_status != "Done":
                        return (
                            "rejected",
                            f"'{existing_task.title}' is already Done on {ds_date} and cannot be reopened.",
                        )
                    set_updates[f"daily_statuses.{ds_date}"] = ds_status
                    set_updates[f"field_timestamps.daily_statuses:{ds_date}"] = edited_at
                    daily_dates_changed.add(str(ds_date))
                if daily_dates_changed:
                    applied_fields.append("daily_statuses")
                continue
            if not _is_lww_winner(existing, k, edited_at):
                continue
            if k == "status" and v not in ("Not started", "In progress", "Done"):
                return "rejected", f"Invalid status: {v}"
            set_updates[k] = v
            set_updates[f"field_timestamps.{k}"] = edited_at
            applied_fields.append(k)

        if not applied_fields:
            return "applied", "Skipped stale fields (LWW)."

        # Done-lock: once a task is Done, it cannot be reopened (prevents point-farming loops)
        if "status" in set_updates and existing_task.status == "Done" and set_updates["status"] != "Done":
            return (
                "rejected",
                f"'{existing_task.title}' is already Done and cannot be reopened.",
            )

        # Anti-cheat check if status becomes Done
        if "status" in set_updates and set_updates["status"] == "Done" and existing_task.status != "Done":
            merged_data = existing_task.model_dump()
            for k in applied_fields:
                merged_data[k] = set_updates[k]
            merged_task = TaskModel(**merged_data)
            last_d = get_task_last_scheduled_date(merged_task)
            if last_d is not None and last_d < edited_local_date:
                return (
                    "rejected",
                    f"Cannot mark '{existing_task.title}' Done after its final day ({cal.format_date(last_d)}).",
                )

        if "period_id" in set_updates:
            await calendar_service.ensure_period_exists(set_updates["period_id"])
        if "status" in set_updates:
            set_updates["completed_at"] = edited_at if set_updates["status"] == "Done" else None
            set_updates["field_timestamps.completed_at"] = edited_at

        existing_updated = _parse_iso_dt(existing.get("updated_at"))
        set_updates["updated_at"] = max(existing_updated, edited_at) if existing_updated else edited_at

        res = await self.db.tasks.find_one_and_update(
            {"task_id": op.record_id, "deleted_at": None},
            {"$set": set_updates},
            return_document=True,
        )
        if not res:
            return "rejected", "Record was deleted (delete-wins)."

        updated_task = TaskModel(**res)
        if daily_dates_changed:
            for ds_date in daily_dates_changed:
                await rating_service.sync_daily_routine_bonus(ds_date, occurred_at=edited_at)
                affected_dates.add(ds_date)
        if "status" in set_updates:
            await rating_service.apply_task_status_change(
                updated_task,
                was_done=(existing_task.status == "Done"),
                is_done=(updated_task.status == "Done"),
                date_str=edited_date_str,
                occurred_at=edited_at,
            )
            affected_dates.add(edited_date_str)
        elif any(k in set_updates for k in ("tier", "scheduled_days", "start_day", "end_day")):
            if (existing_task.tier or "").lower() == "routine" or (updated_task.tier or "").lower() == "routine":
                await rating_service.sync_daily_routine_bonus(edited_date_str, occurred_at=edited_at)
                affected_dates.add(edited_date_str)

        for d in set(get_task_scheduled_dates(existing_task)) | set(get_task_scheduled_dates(updated_task)):
            affected_dates.add(cal.format_date(d))

        return "applied", None

    async def _apply_routine_definition(
        self,
        op: SyncOperation,
        edited_at: datetime,
    ) -> tuple[str, Optional[str]]:
        existing = await self.db.routine_definitions.find_one({"routine_id": op.record_id})

        if op.action == "delete":
            if not existing or existing.get("deleted_at") is not None:
                return "applied", "Already deleted or absent."
            await self.db.routine_definitions.update_one(
                {"routine_id": op.record_id},
                {
                    "$set": {
                        "deleted_at": edited_at,
                        "is_active": False,
                        "updated_at": edited_at,
                        "field_timestamps.deleted_at": edited_at,
                        "field_timestamps.is_active": edited_at,
                    }
                },
            )
            return "applied", None

        if op.action == "create":
            if existing:
                if existing.get("deleted_at") is not None:
                    return "rejected", "Record was deleted (delete-wins)."
                return "applied", "Record already exists."
            f = op.fields
            model = RoutineDefinitionModel(
                routine_id=op.record_id,
                quarter_id=f.get("quarter_id"),
                title=str(f.get("title") or "Untitled Routine"),
                description=str(f.get("description") or ""),
                days_of_week=f.get("days_of_week", [0, 1, 2, 3, 4, 5, 6]),
                scheduled_dates=f.get("scheduled_dates", []),
                is_active=bool(f.get("is_active", True)),
                field_timestamps={k: edited_at for k in ("title", "description", "days_of_week", "scheduled_dates", "is_active")},
                created_at=edited_at,
                updated_at=edited_at,
            )
            await self.db.routine_definitions.insert_one(model.model_dump())
            return "applied", None

        # update
        if not existing:
            return "rejected", "Routine definition not found."
        if existing.get("deleted_at") is not None:
            return "rejected", "Record was deleted (delete-wins)."

        allowed = {"title", "description", "quarter_id", "days_of_week", "scheduled_dates", "is_active"}
        updates: Dict[str, Any] = {}
        for k, v in op.fields.items():
            if k in allowed and _is_lww_winner(existing, k, edited_at):
                updates[k] = v
                updates[f"field_timestamps.{k}"] = edited_at
        if updates:
            updates["updated_at"] = edited_at
            await self.db.routine_definitions.update_one(
                {"routine_id": op.record_id, "deleted_at": None},
                {"$set": updates},
            )
        return "applied", None

    async def _apply_routine_occurrence(
        self,
        op: SyncOperation,
        edited_at: datetime,
        affected_dates: Set[str],
    ) -> tuple[str, Optional[str]]:
        existing = await self.db.routine_occurrences.find_one({"occurrence_id": op.record_id})

        if op.action == "delete":
            if not existing or existing.get("deleted_at") is not None:
                return "applied", "Already deleted or absent."
            await self.db.routine_occurrences.update_one(
                {"occurrence_id": op.record_id},
                {
                    "$set": {
                        "deleted_at": edited_at,
                        "updated_at": edited_at,
                        "field_timestamps.deleted_at": edited_at,
                    }
                },
            )
            d_str = existing["date_str"]
            await self.db.days.update_many({}, {"$pull": {"routine_ids": op.record_id}})
            await rating_service.sync_daily_routine_bonus(d_str)
            affected_dates.add(d_str)
            return "applied", None

        if op.action == "create":
            if existing:
                if existing.get("deleted_at") is not None:
                    return "rejected", "Record was deleted (delete-wins)."
                return "applied", "Record already exists."

            f = op.fields
            date_str = str(f.get("date_str") or "")
            routine_id = str(f.get("routine_id") or "")
            if not date_str or not routine_id:
                return "rejected", "routine_occurrence requires routine_id and date_str."
            await calendar_service.ensure_day_exists(cal.parse_date(date_str))

            # Handle unique (routine_id, date_str) compound index idempotently
            dup = await self.db.routine_occurrences.find_one(
                {"routine_id": routine_id, "date_str": date_str}
            )
            if dup:
                if dup.get("deleted_at") is not None:
                    return "rejected", "Record was deleted (delete-wins)."
                # Explicit state LWW update: untouched auto-generated occurrences have no
                # field_timestamps["is_completed"], so an offline client edit always wins over default False.
                dup_ts = _parse_iso_dt((dup.get("field_timestamps") or {}).get("is_completed"))
                if "is_completed" in f and (dup_ts is None or edited_at >= dup_ts):
                    is_done = bool(f["is_completed"])
                    await self.db.routine_occurrences.update_one(
                        {"occurrence_id": dup["occurrence_id"]},
                        {
                            "$set": {
                                "is_completed": is_done,
                                "missed": not is_done,
                                "completed_at": edited_at if is_done else None,
                                "updated_at": edited_at,
                                "field_timestamps.is_completed": edited_at,
                            }
                        },
                    )
                    await rating_service.sync_daily_routine_bonus(date_str, occurred_at=edited_at)
                    affected_dates.add(date_str)
                return "applied", None

            is_done = bool(f.get("is_completed", False))
            occ = RoutineOccurrenceModel(
                occurrence_id=op.record_id,
                routine_id=routine_id,
                date_str=date_str,
                title=str(f.get("title") or "Routine"),
                is_completed=is_done,
                completed_at=edited_at if is_done else None,
                missed=not is_done,
                notes=f.get("notes"),
                field_timestamps={"is_completed": edited_at, "notes": edited_at},
                updated_at=edited_at,
            )
            await self.db.routine_occurrences.insert_one(occ.model_dump())
            await self.db.days.update_one(
                {"date_str": date_str},
                {"$addToSet": {"routine_ids": op.record_id}},
            )
            await rating_service.sync_daily_routine_bonus(date_str, occurred_at=edited_at)
            affected_dates.add(date_str)
            return "applied", None

        # update (explicit boolean is_completed, never toggle)
        if not existing:
            return "rejected", "Routine occurrence not found."
        if existing.get("deleted_at") is not None:
            return "rejected", "Record was deleted (delete-wins)."

        updates: Dict[str, Any] = {}
        # Untouched server-generated occurrences have no field_timestamps["is_completed"],
        # so an offline client completion from an earlier date wins over the auto-generated default.
        existing_done_ts = _parse_iso_dt((existing.get("field_timestamps") or {}).get("is_completed"))
        if "is_completed" in op.fields and (existing_done_ts is None or edited_at >= existing_done_ts):
            is_done = bool(op.fields["is_completed"])
            updates["is_completed"] = is_done
            updates["missed"] = not is_done
            updates["completed_at"] = edited_at if is_done else None
            updates["field_timestamps.is_completed"] = edited_at
        existing_notes_ts = _parse_iso_dt((existing.get("field_timestamps") or {}).get("notes"))
        if "notes" in op.fields and (existing_notes_ts is None or edited_at >= existing_notes_ts):
            updates["notes"] = op.fields["notes"]
            updates["field_timestamps.notes"] = edited_at

        if updates:
            updates["updated_at"] = edited_at
            await self.db.routine_occurrences.update_one(
                {"occurrence_id": op.record_id, "deleted_at": None},
                {"$set": updates},
            )
            d_str = existing["date_str"]
            await rating_service.sync_daily_routine_bonus(d_str, occurred_at=edited_at)
            affected_dates.add(d_str)
        return "applied", None

    async def _apply_jp_entry(
        self,
        op: SyncOperation,
        edited_at: datetime,
        affected_dates: Set[str],
    ) -> tuple[str, Optional[str]]:
        existing = await self.db.junk_point_ledger.find_one({"entry_id": op.record_id})

        if op.action == "delete":
            if not existing or existing.get("deleted_at") is not None:
                return "applied", "Already deleted or absent."
            await accountability_service.delete_junk_point_entry(op.record_id)
            affected_dates.add(existing["date_str"])
            return "applied", None

        if op.action == "create":
            if existing:
                if existing.get("deleted_at") is not None:
                    return "rejected", "Record was deleted (delete-wins)."
                return "applied", "Record already exists."
            f = op.fields
            date_str = str(f.get("date_str") or cal.format_date(_utc_to_local_date(edited_at)))
            d = cal.parse_date(date_str)
            period_id = f.get("period_id") or cal.get_period_for_day(d)[1]
            await calendar_service.ensure_period_exists(period_id)
            await calendar_service.ensure_day_exists(d)

            await accountability_service.add_junk_point_entry(
                date_str=date_str,
                period_id=period_id,
                food_item=str(f.get("food_item") or "Junk Food"),
                jp_value=f.get("jp_value"),
                base_score=f.get("base_score"),
                modifiers=f.get("modifiers"),
                servings=f.get("servings"),
                notes=str(f.get("notes") or ""),
                entry_id=op.record_id,
                edited_at=edited_at,
            )
            affected_dates.add(date_str)
            return "applied", None

        # update
        if not existing:
            return "rejected", "JP entry not found."
        if existing.get("deleted_at") is not None:
            return "rejected", "Record was deleted (delete-wins)."

        allowed = {"food_item", "base_score", "modifiers", "servings", "jp_value", "notes"}
        filtered = {k: v for k, v in op.fields.items() if k in allowed and _is_lww_winner(existing, k, edited_at)}
        if filtered:
            await accountability_service.update_junk_point_entry(op.record_id, filtered)
            affected_dates.add(existing["date_str"])
        return "applied", None

    async def _apply_violation(
        self,
        op: SyncOperation,
        edited_at: datetime,
        affected_dates: Set[str],
    ) -> tuple[str, Optional[str]]:
        existing = await self.db.violations.find_one({"violation_id": op.record_id})

        if op.action == "delete":
            if not existing or existing.get("deleted_at") is not None:
                return "applied", "Already deleted or absent."
            await accountability_service.delete_violation(op.record_id)
            affected_dates.add(existing["date_str"])
            return "applied", None

        if op.action == "create":
            if existing:
                if existing.get("deleted_at") is not None:
                    return "rejected", "Record was deleted (delete-wins)."
                return "applied", "Record already exists."
            f = op.fields
            date_str = str(f.get("date_str") or cal.format_date(_utc_to_local_date(edited_at)))
            d = cal.parse_date(date_str)
            period_id = f.get("period_id") or cal.get_period_for_day(d)[1]
            await calendar_service.ensure_period_exists(period_id)
            await calendar_service.ensure_day_exists(d)

            await accountability_service.record_violation(
                rule_id=str(f.get("rule_id") or "no_games"),
                rule_name=f.get("rule_name"),
                date_str=date_str,
                period_id=period_id,
                evidence=str(f.get("evidence") or "Logged offline"),
                notes=str(f.get("notes") or ""),
                source=str(f.get("source") or "manual"),
                jp_entry_id=f.get("jp_entry_id"),
                violation_id=op.record_id,
                edited_at=edited_at,
            )
            affected_dates.add(date_str)
            return "applied", None

        # update
        if not existing:
            return "rejected", "Violation not found."
        if existing.get("deleted_at") is not None:
            return "rejected", "Record was deleted (delete-wins)."

        allowed = {"evidence", "notes", "rule_id", "rule_name"}
        filtered = {k: v for k, v in op.fields.items() if k in allowed and _is_lww_winner(existing, k, edited_at)}
        if filtered:
            await accountability_service.update_violation(op.record_id, filtered)
            affected_dates.add(existing["date_str"])
        return "applied", None

    async def _apply_rule(
        self,
        op: SyncOperation,
        edited_at: datetime,
    ) -> tuple[str, Optional[str]]:
        existing = await self.db.rules.find_one({"rule_id": op.record_id})

        if op.action == "delete":
            if not existing or existing.get("deleted_at") is not None:
                return "applied", "Already deleted or absent."
            await settings_service.delete_rule(op.record_id)
            return "applied", None

        if op.action == "create":
            if existing:
                if existing.get("deleted_at") is not None:
                    return "rejected", "Record was deleted (delete-wins)."
                return "applied", "Record already exists."
            f = op.fields
            await settings_service.create_rule(
                rule_id=op.record_id,
                name=str(f.get("name") or "Rule"),
                description=str(f.get("description") or ""),
                is_active=bool(f.get("is_active", True)),
            )
            return "applied", None

        # update
        if not existing:
            return "rejected", "Rule not found."
        if existing.get("deleted_at") is not None:
            return "rejected", "Record was deleted (delete-wins)."

        allowed = {"name", "description", "is_active"}
        filtered = {k: v for k, v in op.fields.items() if k in allowed and _is_lww_winner(existing, k, edited_at)}
        if filtered:
            await settings_service.update_rule(op.record_id, filtered)
        return "applied", None

    async def _apply_period_notes(
        self,
        op: SyncOperation,
        edited_at: datetime,
    ) -> tuple[str, Optional[str]]:
        if op.action == "delete":
            return "rejected", "period_notes cannot be deleted."
        period_id = op.record_id
        _, _, p_type = cal.parse_period_id(period_id)
        await calendar_service.ensure_period_exists(period_id)
        global_doc = await calendar_service.ensure_global_notes()
        col = self.db.surplus_periods if p_type == "SURPLUS" else self.db.quarters
        id_field = "surplus_id" if p_type == "SURPLUS" else "quarter_id"
        existing = await col.find_one({id_field: period_id}) or {}

        global_updates: Dict[str, Any] = {}
        period_updates: Dict[str, Any] = {}

        if "notes" in op.fields and _is_lww_winner(global_doc, "notes", edited_at):
            global_updates["notes"] = str(op.fields["notes"])
            global_updates["field_timestamps.notes"] = edited_at
        if (
            "notice_items" in op.fields
            and isinstance(op.fields["notice_items"], list)
            and _is_lww_winner(global_doc, "notice_items", edited_at)
        ):
            global_updates["notice_items"] = [
                {
                    "id": str(item.get("id") or ""),
                    "text": str(item.get("text") or "").strip(),
                    "created_at": str(item.get("created_at") or edited_at.isoformat()),
                }
                for item in op.fields["notice_items"]
                if isinstance(item, dict) and str(item.get("text") or "").strip()
            ]
            global_updates["field_timestamps.notice_items"] = edited_at

        if "summary_notes" in op.fields and _is_lww_winner(existing, "summary_notes", edited_at):
            period_updates["summary_notes"] = str(op.fields["summary_notes"])
            period_updates["field_timestamps.summary_notes"] = edited_at
        if (
            "insight_items" in op.fields
            and isinstance(op.fields["insight_items"], list)
            and _is_lww_winner(existing, "insight_items", edited_at)
        ):
            period_updates["insight_items"] = [
                {
                    "id": str(item.get("id") or ""),
                    "text": str(item.get("text") or "").strip(),
                    "created_at": str(item.get("created_at") or edited_at.isoformat()),
                }
                for item in op.fields["insight_items"]
                if isinstance(item, dict) and str(item.get("text") or "").strip()
            ]
            period_updates["field_timestamps.insight_items"] = edited_at

        if global_updates:
            await self.db.global_notes.update_one(
                {"notes_id": "global"},
                {"$set": global_updates},
                upsert=True,
            )
        if period_updates:
            await col.update_one({id_field: period_id}, {"$set": period_updates})
        return "applied", None

    async def _apply_settings(self, op: SyncOperation) -> tuple[str, Optional[str]]:
        if op.action == "delete":
            return "rejected", "Global settings cannot be deleted."
        f = op.fields
        await settings_service.update_settings(
            quarter_jp_limit=f.get("quarter_jp_limit"),
            quarter_initial_keys=f.get("quarter_initial_keys"),
            surplus_jp_limit=f.get("surplus_jp_limit"),
            surplus_initial_keys=f.get("surplus_initial_keys"),
        )
        return "applied", None

    # --- Fresh Cached Window Snapshot ---

    async def build_snapshot(self) -> Dict[str, Any]:
        today_d = cal.today_local()
        _, current_pid = cal.get_period_for_day(today_d)
        next_pid = cal.get_next_period_id(current_pid)

        await calendar_service.ensure_period_exists(current_pid)
        await calendar_service.ensure_period_exists(next_pid)
        prev_pid = cal.get_previous_period_id(current_pid)
        window_pids = [current_pid, next_pid]

        # Keep full history from 2026-12-01 onward (matching daily_snapshots) so year
        # rollovers like 2026-12 -> 2027-01 never wipe prior-year heatmap events on Android.
        heatmap_start = "2026-12-01"
        # Include all periods from heatmap_start through next_pid (plus prev_pid) so rolling
        # from e.g. Q4 -> Surplus never wipes the previous quarter's JP log, violations, or keys.
        all_existing_pids = await calendar_service.get_existing_periods()
        synced_pids_set: Set[str] = {prev_pid, current_pid, next_pid}
        for pid in all_existing_pids:
            try:
                p_start, p_end = cal.get_period_date_range(pid)
                if cal.format_date(p_end) >= heatmap_start and pid <= next_pid:
                    synced_pids_set.add(pid)
            except Exception:
                continue
        synced_pids = sorted(synced_pids_set)

        cur_dates = [cal.format_date(d) for d in cal.get_period_dates(current_pid)]
        next_dates = [cal.format_date(d) for d in cal.get_period_dates(next_pid)]
        window_dates = cur_dates + next_dates

        # Tasks: all non-deleted in current & next period + any unfinished tasks from earlier periods
        tasks_cursor = self.db.tasks.find({
            "deleted_at": None,
            "$or": [
                {"period_id": {"$in": window_pids}},
                {"quarter_id": {"$in": window_pids}},
                {"status": {"$ne": "Done"}},
            ],
        }).sort([("order_index", 1), ("created_at", 1)])
        tasks = [_serialize(doc) async for doc in tasks_cursor]

        routine_defs = [
            _serialize(r.model_dump())
            for r in await task_service.get_active_routines()
        ]
        occ_cursor = self.db.routine_occurrences.find({
            "date_str": {"$in": window_dates},
            "deleted_at": None,
        })
        routine_occs = [_serialize(doc) async for doc in occ_cursor]

        jp_cursor = self.db.junk_point_ledger.find({
            "$or": [{"period_id": {"$in": synced_pids}}, {"quarter_id": {"$in": synced_pids}}],
            "deleted_at": None,
        }).sort("timestamp", 1)
        jp_entries = []
        async for doc in jp_cursor:
            # Normalize legacy field names if any older record lacks period_id/jp_value
            if not doc.get("period_id") and doc.get("quarter_id"):
                doc["period_id"] = doc["quarter_id"]
            if doc.get("jp_value") is None and doc.get("calculated_points") is not None:
                doc["jp_value"] = doc["calculated_points"]
            jp_entries.append(_serialize(doc))

        viol_cursor = self.db.violations.find({
            "$or": [{"period_id": {"$in": synced_pids}}, {"quarter_id": {"$in": synced_pids}}],
            "deleted_at": None,
        }).sort("timestamp", -1)
        violations = [_serialize(doc) async for doc in viol_cursor]

        rules = [
            _serialize(r.model_dump())
            for r in await settings_service.get_rules(include_inactive=True)
        ]
        cfg = _serialize((await settings_service.get_settings()).model_dump())
        profile = _serialize(await rating_service.get_profile_overview())
        morning = _serialize(await rating_service.get_morning_settlement())

        periods = [
            _serialize(await calendar_service.get_period_summary(pid))
            for pid in synced_pids
        ]

        opens_cursor = self.db.app_opens.find({"date_str": {"$in": window_dates}})
        app_opens = [_serialize(doc) async for doc in opens_cursor]

        client_presence = _serialize(await rating_service.get_client_presence())

        ev_cursor = self.db.rating_events.find(
            {"date_str": {"$gte": heatmap_start}}
        ).sort([("date_str", 1), ("created_at", 1)])
        rating_events = [_serialize(doc) async for doc in ev_cursor]

        snap_cursor = self.db.daily_rating_snapshots.find(
            {"date_str": {"$gte": "2026-12-01"}}
        ).sort("date_str", 1)
        daily_snapshots = [_serialize(doc) async for doc in snap_cursor]

        return {
            "today": cal.format_date(today_d),
            "current_period_id": current_pid,
            "next_period_id": next_pid,
            "synced_period_ids": synced_pids,
            "periods": periods,
            "tasks": tasks,
            "routine_definitions": routine_defs,
            "routine_occurrences": routine_occs,
            "jp_entries": jp_entries,
            "violations": violations,
            "rules": rules,
            "settings": cfg,
            "profile": profile,
            "morning_settlement": morning,
            "rating_events": rating_events,
            "daily_snapshots": daily_snapshots,
            "app_opens": app_opens,
            "client_presence": client_presence,
        }


sync_service = SyncService()
