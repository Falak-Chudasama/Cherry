"""
Task, Goal, and Routine domain service for Cherry.
Enforces the 3-status Kanban model ("Not started", "In progress", "Done"),
Must-First Unlock, Anti-Cheat date locks, Day-1 Routine carry-over,
soft-delete tombstones, and field-level timestamps.
"""
import uuid
import logging
from datetime import date, datetime
from typing import List, Optional, Tuple, Dict, Any, Literal
from app.core.database import get_db
from app.core import calendar as cal
from app.models.task_models import (
    TaskModel,
    GoalModel,
    Subtask,
    RoutineDefinitionModel,
    RoutineOccurrenceModel,
    KanbanStatus,
    PeriodType,
)
from app.services.rating_service import (
    rating_service,
    get_task_last_scheduled_date,
    get_task_scheduled_dates,
    get_task_status_for_date,
)

logger = logging.getLogger(__name__)


class TaskService:
    @property
    def db(self):
        return get_db()

    # --- Goals ---

    async def create_goal(self, quarter_id: str, priority: int, title: str, description: str = "") -> GoalModel:
        goal_id = str(uuid.uuid4())
        goal = GoalModel(
            goal_id=goal_id,
            quarter_id=quarter_id,
            priority=priority,
            title=title,
            description=description,
            status="Not started",
        )
        await self.db.goals.insert_one(goal.model_dump())
        return goal

    async def get_quarter_goals(self, quarter_id: str) -> List[GoalModel]:
        cursor = self.db.goals.find({"quarter_id": quarter_id}).sort("priority", 1)
        return [GoalModel(**doc) async for doc in cursor]

    # --- Validation Helpers (Anti-Cheat & Must-First Unlock) ---

    async def _validate_completion_rules(
        self,
        task: TaskModel,
        target_status: KanbanStatus,
        enforce_date_lock: bool = False,
        enforce_must_first: bool = False,
        enforce_done_lock: bool = False,
        date_str: Optional[str] = None,
    ) -> None:
        effective_date = date_str or cal.format_date(cal.today_local())
        cur_status = get_task_status_for_date(task, effective_date)

        if enforce_done_lock and cur_status == "Done" and target_status != "Done":
            raise ValueError(
                f"'{task.title}' is already Done and cannot be reopened."
            )

        if target_status != "Done" or cur_status == "Done":
            return

        today = cal.today_local()
        if enforce_date_lock:
            if (task.tier or "").lower() == "routine":
                if effective_date < cal.format_date(today):
                    raise ValueError(
                        f"Cannot mark routine '{task.title}' Done for a past day ({effective_date})."
                    )
            else:
                last_d = get_task_last_scheduled_date(task)
                if last_d is not None and last_d < today:
                    raise ValueError(
                        f"Cannot mark '{task.title}' Done from the future (ended on {cal.format_date(last_d)})."
                    )

        if enforce_must_first and (task.tier or "").lower() == "should do":
            today_str = cal.format_date(today)
            today_tasks = await self.get_tasks_for_day(today_str)
            incomplete_musts = [
                t.title for t in today_tasks
                if t.task_id != task.task_id
                and (t.tier or "").lower() == "must do"
                and t.status != "Done"
            ]
            if incomplete_musts:
                raise ValueError(
                    "Complete all of today's Must Do tasks before completing Should Do tasks."
                )

    # --- Kanban Tasks ---

    async def create_task(
        self,
        period_id: str,
        title: str,
        period_type: PeriodType = "Q1",
        tier: Optional[str] = "Must Do",
        description: str = "",
        priority: Optional[str] = None,
        status: KanbanStatus = "Not started",
        target_date: Optional[str] = None,
        deadline: Optional[str] = None,
        estimated_minutes: int = 30,
        start_day: Optional[int] = None,
        end_day: Optional[int] = None,
        scheduled_days: Optional[List[int]] = None,
        subtasks: Optional[List[Dict[str, Any]]] = None,
        task_id: Optional[str] = None,
        routine_carry_status: Optional[str] = None,
        source_routine_id: Optional[str] = None,
        daily_statuses: Optional[Dict[str, KanbanStatus]] = None,
        edited_at: Optional[datetime] = None,
        completion_date_str: Optional[str] = None,
    ) -> TaskModel:
        t_id = task_id or str(uuid.uuid4())
        now = edited_at or datetime.utcnow()
        built_subtasks: List[Subtask] = []
        if subtasks:
            for st in subtasks:
                if isinstance(st, dict):
                    s_days = st.get("selected_days") or st.get("scheduled_days")
                    built_subtasks.append(
                        Subtask(
                            subtask_id=st.get("subtask_id") or str(uuid.uuid4()),
                            title=st.get("title", ""),
                            is_completed=st.get("is_completed", False),
                            start_day=int(st.get("start_day", 1)),
                            end_day=int(st.get("end_day", 7)),
                            scheduled_days=s_days,
                            selected_days=s_days,
                            completed_at=st.get("completed_at"),
                            updated_at=now,
                        )
                    )
                elif isinstance(st, str):
                    built_subtasks.append(
                        Subtask(
                            subtask_id=str(uuid.uuid4()),
                            title=st,
                            is_completed=False,
                            start_day=1,
                            end_day=7,
                            updated_at=now,
                        )
                    )

        last_doc = await self.db.tasks.find_one(
            {
                "$or": [{"period_id": period_id}, {"quarter_id": period_id}],
                "deleted_at": None,
            },
            sort=[("order_index", -1), ("created_at", -1)],
            projection={"order_index": 1},
        )
        next_order_index = int(last_doc.get("order_index", -1)) + 1 if last_doc else 0

        field_ts = {
            "title": now,
            "description": now,
            "status": now,
            "tier": now,
            "priority": now,
            "period_id": now,
            "scheduled_days": now,
            "subtasks": now,
            "order_index": now,
        }

        clean_daily_statuses: Dict[str, KanbanStatus] = {}
        if daily_statuses:
            for ds_date, ds_status in daily_statuses.items():
                if ds_status in ("Not started", "In progress", "Done"):
                    clean_daily_statuses[str(ds_date)] = ds_status  # type: ignore[assignment]
                    field_ts[f"daily_statuses:{ds_date}"] = now

        task = TaskModel(
            task_id=t_id,
            period_id=period_id,
            period_type=period_type,
            title=title,
            tier=tier or "Must Do",
            description=description,
            priority=priority,
            status=status,
            target_date=target_date,
            deadline=deadline,
            estimated_minutes=estimated_minutes,
            start_day=start_day,
            end_day=end_day,
            scheduled_days=scheduled_days,
            subtasks=built_subtasks,
            routine_carry_status=routine_carry_status,  # type: ignore[arg-type]
            source_routine_id=source_routine_id,
            daily_statuses=clean_daily_statuses,
            order_index=next_order_index,
            field_timestamps=field_ts,
            created_at=now,
            updated_at=now,
            completed_at=now if (status == "Done" or "Done" in clean_daily_statuses.values()) else None,
        )

        await self.db.tasks.insert_one(task.model_dump())

        if target_date:
            await self.db.days.update_one(
                {"date_str": target_date},
                {"$addToSet": {"todo_ids": t_id}},
            )

        is_routine = "routine" in (task.tier or "").lower()
        today_d = cal.today_local()
        today_str = cal.format_date(today_d)
        if is_routine:
            dates_to_sync = set(clean_daily_statuses.keys())
            if today_d in get_task_scheduled_dates(task):
                dates_to_sync.add(today_str)
            for ds_date in sorted(dates_to_sync):
                await rating_service.sync_daily_routine_bonus(ds_date, occurred_at=now)
        elif status == "Done":
            effective_done_date = completion_date_str or target_date or today_str
            await rating_service.apply_task_status_change(
                task,
                was_done=False,
                is_done=True,
                date_str=effective_done_date,
                occurred_at=now,
            )

        return task

    async def create_tasks_batch(self, task_items: List[Dict[str, Any]]) -> List[TaskModel]:
        default_period_type, default_period_id = cal.get_period_for_day(cal.today_local())
        results = []
        for item in task_items:
            t = await self.create_task(
                period_id=item.get("period_id", default_period_id),
                title=item.get("title", "New Task"),
                period_type=item.get("period_type", default_period_type),
                tier=item.get("tier", "Must Do"),
                description=item.get("description", ""),
                priority=item.get("priority"),
                status=item.get("status", "Not started"),
                target_date=item.get("target_date"),
                deadline=item.get("deadline"),
                estimated_minutes=int(item.get("estimated_minutes", 30)),
                start_day=item.get("start_day"),
                end_day=item.get("end_day"),
                scheduled_days=item.get("scheduled_days"),
                subtasks=item.get("subtasks"),
                task_id=item.get("task_id"),
            )
            results.append(t)
        return results

    async def get_tasks_for_period(self, period_id: str) -> List[TaskModel]:
        cursor = self.db.tasks.find({
            "$or": [
                {"period_id": period_id},
                {"quarter_id": period_id},  # backward compatibility
            ],
            "deleted_at": None,
        }).sort([("order_index", 1), ("created_at", 1)])
        return [TaskModel(**doc) async for doc in cursor]

    async def reorder_tasks(self, task_ids: List[str]) -> int:
        now = datetime.utcnow()
        updated = 0
        for idx, tid in enumerate(task_ids):
            res = await self.db.tasks.update_one(
                {"task_id": tid, "deleted_at": None},
                {
                    "$set": {
                        "order_index": idx,
                        "updated_at": now,
                        "field_timestamps.order_index": now,
                    }
                },
            )
            if res.matched_count:
                updated += 1
        return updated

    async def get_tasks_for_day(self, date_str: str) -> List[TaskModel]:
        try:
            d = cal.parse_date(date_str)
            period_type, period_id = cal.get_period_for_day(d)
            day_in_period = cal.get_day_number_in_period(d)
            total_days_in_period = (
                len(cal.get_surplus_dates(d.year, d.month))
                if (period_type == "SURPLUS" or "SURPLUS" in (period_id or ""))
                else 7
            )
        except Exception:
            period_id = None
            day_in_period = None
            total_days_in_period = 7

        query: Dict[str, Any] = {
            "$or": [{"target_date": date_str}],
            "deleted_at": None,
        }

        if period_id and day_in_period is not None:
            period_condition = {
                "$or": [
                    {"period_id": period_id},
                    {"quarter_id": period_id},
                ]
            }
            query["$or"].append(period_condition)

        cursor = self.db.tasks.find(query).sort([("order_index", 1), ("created_at", 1)])
        tasks = []
        seen = set()
        async for doc in cursor:
            t = TaskModel(**doc)
            if t.task_id in seen:
                continue

            if day_in_period is not None:
                days = t.scheduled_days
                if days is None or len(days) == 0:
                    if t.start_day is not None and t.end_day is not None:
                        days = list(range(t.start_day, t.end_day + 1))

                if days is not None and len(days) > 0:
                    is_all_days = len(days) >= total_days_in_period or (
                        t.start_day is not None
                        and t.end_day is not None
                        and t.start_day <= 1
                        and t.end_day >= total_days_in_period
                    )
                    is_that_day = day_in_period in days
                    if not (is_all_days or is_that_day):
                        continue
                else:
                    subtask_days = []
                    for st in t.subtasks:
                        if getattr(st, "deleted_at", None):
                            continue
                        if st.start_day is not None and st.end_day is not None:
                            subtask_days.extend(range(st.start_day, st.end_day + 1))
                    if subtask_days:
                        is_all = len(set(subtask_days)) >= total_days_in_period
                        is_that = day_in_period in subtask_days
                        if not (is_all or is_that):
                            continue
                    elif t.target_date and t.target_date != date_str:
                        continue

            seen.add(t.task_id)
            tasks.append(t)
        return tasks

    async def update_task_status(
        self,
        task_id: str,
        new_status: KanbanStatus,
        enforce_date_lock: bool = False,
        enforce_must_first: bool = False,
        enforce_done_lock: bool = False,
        date_str: Optional[str] = None,
    ) -> Optional[TaskModel]:
        existing_doc = await self.db.tasks.find_one({"task_id": task_id, "deleted_at": None})
        if not existing_doc:
            return None
        existing_task = TaskModel(**existing_doc)
        effective_date = date_str or cal.format_date(cal.today_local())
        is_routine = "routine" in (existing_task.tier or "").lower()

        await self._validate_completion_rules(
            existing_task,
            new_status,
            enforce_date_lock=enforce_date_lock,
            enforce_must_first=enforce_must_first,
            enforce_done_lock=enforce_done_lock,
            date_str=effective_date,
        )

        now = datetime.utcnow()
        was_done = get_task_status_for_date(existing_task, effective_date) == "Done"

        if is_routine:
            update_data: Dict[str, Any] = {
                f"daily_statuses.{effective_date}": new_status,
                "updated_at": now,
                f"field_timestamps.daily_statuses:{effective_date}": now,
            }
            if new_status == "Done":
                update_data["completed_at"] = now
                update_data["field_timestamps.completed_at"] = now
        else:
            update_data = {
                "status": new_status,
                "updated_at": now,
                "completed_at": now if new_status == "Done" else None,
                "field_timestamps.status": now,
                "field_timestamps.completed_at": now,
            }

        res = await self.db.tasks.find_one_and_update(
            {"task_id": task_id, "deleted_at": None},
            {"$set": update_data},
            return_document=True,
        )
        if not res:
            return None
        updated = TaskModel(**res)
        await rating_service.apply_task_status_change(
            updated,
            was_done=was_done,
            is_done=(new_status == "Done"),
            date_str=effective_date,
            occurred_at=now,
        )
        return updated

    async def toggle_subtask(
        self,
        task_id: str,
        subtask_id: str,
        is_completed: bool,
        enforce_date_lock: bool = False,
        enforce_must_first: bool = False,
        enforce_done_lock: bool = False,
    ) -> Optional[TaskModel]:
        task_doc = await self.db.tasks.find_one({"task_id": task_id, "deleted_at": None})
        if not task_doc:
            return None

        task = TaskModel(**task_doc)
        is_routine = "routine" in (task.tier or "").lower()
        today_str = cal.format_date(cal.today_local())
        was_done = get_task_status_for_date(task, today_str) == "Done" if is_routine else (task.status == "Done")
        if enforce_done_lock and was_done and not is_completed:
            raise ValueError(
                f"'{task.title}' is already Done and its subtasks cannot be unchecked."
            )
        now = datetime.utcnow()

        for st in task.subtasks:
            if st.subtask_id == subtask_id:
                st.is_completed = is_completed
                st.completed_at = now if is_completed else None
                st.updated_at = now

        any_done = any(st.is_completed for st in task.subtasks if not st.deleted_at)
        all_done = all(st.is_completed for st in task.subtasks if not st.deleted_at) if task.subtasks else False

        next_status = get_task_status_for_date(task, today_str) if is_routine else task.status
        if all_done and task.subtasks:
            next_status = "Done"
        elif any_done:
            next_status = "In progress"
        elif task.subtasks:
            next_status = "Not started"

        await self._validate_completion_rules(
            task,
            next_status,
            enforce_date_lock=enforce_date_lock,
            enforce_must_first=enforce_must_first,
            enforce_done_lock=enforce_done_lock,
            date_str=today_str,
        )

        if is_routine:
            task.daily_statuses = dict(task.daily_statuses or {})
            task.daily_statuses[today_str] = next_status
            task.field_timestamps[f"daily_statuses:{today_str}"] = now
        else:
            task.status = next_status
            task.field_timestamps["status"] = now
            task.completed_at = now if next_status == "Done" else None
            task.field_timestamps["completed_at"] = now
        if is_routine and next_status == "Done":
            task.completed_at = now
            task.field_timestamps["completed_at"] = now
        task.updated_at = now
        task.field_timestamps["subtasks"] = now

        await self.db.tasks.replace_one({"task_id": task_id}, task.model_dump())
        await rating_service.apply_task_status_change(
            task,
            was_done=was_done,
            is_done=(next_status == "Done"),
            date_str=today_str,
            occurred_at=now,
        )
        return task

    async def update_task(
        self,
        task_id: str,
        update_dict: Dict[str, Any],
        enforce_date_lock: bool = False,
        enforce_must_first: bool = False,
        enforce_done_lock: bool = False,
    ) -> Optional[TaskModel]:
        existing_doc = await self.db.tasks.find_one({"task_id": task_id, "deleted_at": None})
        if not existing_doc:
            return None
        existing_task = TaskModel(**existing_doc)

        clean_updates = {k: v for k, v in update_dict.items() if k not in ("_id", "task_id", "field_timestamps")}
        daily_statuses_update = clean_updates.pop("daily_statuses", None)
        if isinstance(daily_statuses_update, dict):
            now_check = datetime.utcnow()
            for ds_date, ds_status in daily_statuses_update.items():
                if enforce_done_lock and get_task_status_for_date(existing_task, str(ds_date)) == "Done" and ds_status != "Done":
                    raise ValueError(f"'{existing_task.title}' is already Done on {ds_date} and cannot be reopened.")
                clean_updates[f"daily_statuses.{ds_date}"] = ds_status
                clean_updates[f"field_timestamps.daily_statuses:{ds_date}"] = now_check
        if "status" in clean_updates and (clean_updates.get("tier") or existing_task.tier or "").lower() != "routine":
            await self._validate_completion_rules(
                existing_task,
                clean_updates["status"],
                enforce_date_lock=enforce_date_lock,
                enforce_must_first=enforce_must_first,
                enforce_done_lock=enforce_done_lock,
            )

        now = datetime.utcnow()
        clean_updates["updated_at"] = now
        for k in list(clean_updates.keys()):
            if k != "updated_at" and not k.startswith("field_timestamps.") and not k.startswith("daily_statuses."):
                clean_updates[f"field_timestamps.{k}"] = now

        if "status" in clean_updates:
            clean_updates["completed_at"] = now if clean_updates["status"] == "Done" else None
            clean_updates["field_timestamps.completed_at"] = now

        res = await self.db.tasks.find_one_and_update(
            {"task_id": task_id, "deleted_at": None},
            {"$set": clean_updates},
            return_document=True,
        )
        if not res:
            return None
        updated = TaskModel(**res)
        tier_changed = "tier" in clean_updates
        schedule_changed = any(k in clean_updates for k in ("scheduled_days", "start_day", "end_day"))
        if isinstance(daily_statuses_update, dict):
            for ds_date in daily_statuses_update.keys():
                await rating_service.sync_daily_routine_bonus(str(ds_date), occurred_at=now)
        elif "status" in clean_updates:
            await rating_service.apply_task_status_change(
                updated,
                was_done=(existing_task.status == "Done"),
                is_done=(updated.status == "Done"),
                occurred_at=now,
            )
        elif (
            (tier_changed or schedule_changed)
            and (
                (existing_task.tier or "").lower() == "routine"
                or (updated.tier or "").lower() == "routine"
            )
        ):
            await rating_service.sync_daily_routine_bonus(cal.format_date(cal.today_local()))
        return updated

    async def delete_task(self, task_id: str) -> bool:
        existing_doc = await self.db.tasks.find_one({"task_id": task_id, "deleted_at": None})
        was_routine = bool(existing_doc and (existing_doc.get("tier") or "").lower() == "routine")
        now = datetime.utcnow()
        res = await self.db.tasks.update_one(
            {"task_id": task_id, "deleted_at": None},
            {
                "$set": {
                    "deleted_at": now,
                    "updated_at": now,
                    "field_timestamps.deleted_at": now,
                }
            },
        )
        await self.db.days.update_many({}, {"$pull": {"todo_ids": task_id}})
        if res.modified_count > 0 and was_routine:
            await rating_service.sync_daily_routine_bonus(cal.format_date(cal.today_local()))
        return res.modified_count > 0

    async def carry_over_tasks(
        self,
        from_period_id: str,
        to_period_id: str,
        to_period_type: PeriodType = "Q1",
        task_ids: Optional[List[str]] = None,
    ) -> List[TaskModel]:
        query: Dict[str, Any] = {
            "$or": [{"period_id": from_period_id}, {"quarter_id": from_period_id}],
            "status": {"$ne": "Done"},
            "deleted_at": None,
        }
        if task_ids:
            query["task_id"] = {"$in": task_ids}

        now = datetime.utcnow()
        cursor = self.db.tasks.find(query)
        carried_tasks = []
        async for doc in cursor:
            t = TaskModel(**doc)
            await self.db.tasks.update_one(
                {"task_id": t.task_id},
                {
                    "$set": {
                        "period_id": to_period_id,
                        "period_type": to_period_type,
                        "updated_at": now,
                        "field_timestamps.period_id": now,
                    }
                },
            )
            t.period_id = to_period_id
            t.period_type = to_period_type
            carried_tasks.append(t)

        logger.info("Carried over %d tasks from %s to %s.", len(carried_tasks), from_period_id, to_period_id)
        return carried_tasks

    # --- Day-1 Routine Carry-Over (Keep / Edit / Remove on Day 1 only) ---

    async def ensure_day1_routine_carryover(self, period_id: str) -> List[TaskModel]:
        """
        When entering a new Quarter or Surplus period, carry over previous period's
        Routine tasks onto Day 1 ONLY (scheduled_days=[1], routine_carry_status='day1_pending')
        so the user can Keep, Edit, or Remove each one on Day 1.
        Must Do & Should Do start clean-slate.
        """
        year, month, p_type = cal.parse_period_id(period_id)
        is_surplus = p_type == "SURPLUS"

        if is_surplus:
            p_doc = await self.db.surplus_periods.find_one({"surplus_id": period_id})
        else:
            p_doc = await self.db.quarters.find_one({"quarter_id": period_id})

        if p_doc and p_doc.get("day1_routines_initialized"):
            return []

        prev_period_id = cal.get_previous_period_id(period_id)
        prev_cursor = self.db.tasks.find({
            "$or": [{"period_id": prev_period_id}, {"quarter_id": prev_period_id}],
            "tier": "Routine",
            "deleted_at": None,
            "routine_carry_status": {"$ne": "day1_pending"},
        }).sort("created_at", 1)

        existing_cursor = self.db.tasks.find({
            "$or": [{"period_id": period_id}, {"quarter_id": period_id}],
            "tier": "Routine",
            "deleted_at": None,
        })
        existing_titles = {doc.get("title", "").strip().lower() async for doc in existing_cursor}

        period_start_d, _ = cal.get_period_date_range(period_id)
        day1_str = cal.format_date(period_start_d)

        created: List[TaskModel] = []
        async for doc in prev_cursor:
            prev_t = TaskModel(**doc)
            if prev_t.title.strip().lower() in existing_titles:
                continue
            existing_titles.add(prev_t.title.strip().lower())
            new_t = await self.create_task(
                period_id=period_id,
                period_type=p_type,
                title=prev_t.title,
                description=prev_t.description or "",
                tier="Routine",
                priority=prev_t.priority or "Low",
                status="Not started",
                target_date=day1_str,
                start_day=1,
                end_day=1,
                scheduled_days=[1],
                routine_carry_status="day1_pending",
                source_routine_id=prev_t.task_id,
            )
            created.append(new_t)

        if is_surplus:
            await self.db.surplus_periods.update_one(
                {"surplus_id": period_id},
                {"$set": {"day1_routines_initialized": True}},
            )
        else:
            await self.db.quarters.update_one(
                {"quarter_id": period_id},
                {"$set": {"day1_routines_initialized": True}},
            )
        return created

    async def decide_day1_routine(
        self,
        task_id: str,
        action: Literal["keep", "remove"],
        title: Optional[str] = None,
        description: Optional[str] = None,
        scheduled_days: Optional[List[int]] = None,
    ) -> Optional[TaskModel]:
        doc = await self.db.tasks.find_one({"task_id": task_id, "deleted_at": None})
        if not doc:
            return None
        task = TaskModel(**doc)

        if action == "remove":
            await self.delete_task(task_id)
            return task

        period_dates = cal.get_period_dates(task.period_id)
        total_days = len(period_dates) if period_dates else 7
        target_days = scheduled_days if (scheduled_days and len(scheduled_days) > 0) else list(range(1, total_days + 1))

        updates: Dict[str, Any] = {
            "routine_carry_status": "kept",
            "scheduled_days": target_days,
            "start_day": min(target_days),
            "end_day": max(target_days),
        }
        if title is not None:
            updates["title"] = title.strip()
        if description is not None:
            updates["description"] = description.strip()

        return await self.update_task(task_id, updates)

    # --- Routines (Backend Definition + Occurrences) ---

    async def create_routine_definition(
        self,
        title: str,
        description: str = "",
        quarter_id: Optional[str] = None,
        days_of_week: Optional[List[int]] = None,
        scheduled_dates: Optional[List[str]] = None,
        routine_id: Optional[str] = None,
    ) -> RoutineDefinitionModel:
        r_id = routine_id or str(uuid.uuid4())
        now = datetime.utcnow()
        routine = RoutineDefinitionModel(
            routine_id=r_id,
            quarter_id=quarter_id,
            title=title,
            description=description,
            days_of_week=days_of_week if days_of_week is not None else [0, 1, 2, 3, 4, 5, 6],
            scheduled_dates=scheduled_dates or [],
            is_active=True,
            field_timestamps={"title": now, "description": now, "is_active": now},
            created_at=now,
            updated_at=now,
        )
        await self.db.routine_definitions.insert_one(routine.model_dump())
        return routine

    async def get_active_routines(self, quarter_id: Optional[str] = None) -> List[RoutineDefinitionModel]:
        q: Dict[str, Any] = {"is_active": True, "deleted_at": None}
        if quarter_id:
            q["$or"] = [{"quarter_id": quarter_id}, {"quarter_id": None}]
        cursor = self.db.routine_definitions.find(q)
        return [RoutineDefinitionModel(**doc) async for doc in cursor]

    async def generate_routine_occurrences_for_day(self, d: date) -> List[RoutineOccurrenceModel]:
        date_str = cal.format_date(d)
        weekday = d.weekday()
        routines = await self.get_active_routines()
        occurrences = []

        for r in routines:
            is_scheduled = (weekday in r.days_of_week) or (date_str in r.scheduled_dates)
            if not is_scheduled:
                continue

            existing = await self.db.routine_occurrences.find_one(
                {"routine_id": r.routine_id, "date_str": date_str, "deleted_at": None}
            )
            if existing:
                occurrences.append(RoutineOccurrenceModel(**existing))
            else:
                occ = RoutineOccurrenceModel(
                    occurrence_id=str(uuid.uuid4()),
                    routine_id=r.routine_id,
                    date_str=date_str,
                    title=r.title,
                    is_completed=False,
                )
                await self.db.routine_occurrences.insert_one(occ.model_dump())
                occurrences.append(occ)

                await self.db.days.update_one(
                    {"date_str": date_str},
                    {"$addToSet": {"routine_ids": occ.occurrence_id}},
                )

        return occurrences

    async def complete_routine_occurrence(self, occurrence_id: str, is_completed: bool = True) -> Optional[RoutineOccurrenceModel]:
        now = datetime.utcnow()
        res = await self.db.routine_occurrences.find_one_and_update(
            {"occurrence_id": occurrence_id, "deleted_at": None},
            {
                "$set": {
                    "is_completed": is_completed,
                    "completed_at": now if is_completed else None,
                    "missed": not is_completed,
                    "updated_at": now,
                    "field_timestamps.is_completed": now,
                }
            },
            return_document=True,
        )
        if not res:
            return None
        occ = RoutineOccurrenceModel(**res)
        await rating_service.sync_daily_routine_bonus(occ.date_str)
        return occ

    async def delete_routine_occurrence(self, occurrence_id: str) -> bool:
        existing_doc = await self.db.routine_occurrences.find_one({"occurrence_id": occurrence_id, "deleted_at": None})
        date_str = existing_doc.get("date_str") if existing_doc else None
        now = datetime.utcnow()
        res = await self.db.routine_occurrences.update_one(
            {"occurrence_id": occurrence_id, "deleted_at": None},
            {"$set": {"deleted_at": now, "updated_at": now}},
        )
        await self.db.days.update_many({}, {"$pull": {"routine_ids": occurrence_id}})
        if res.modified_count > 0 and date_str:
            await rating_service.sync_daily_routine_bonus(date_str)
        return res.modified_count > 0

    async def check_routine_adherence(self, date_str: str) -> Tuple[bool, List[str]]:
        cursor = self.db.routine_occurrences.find({"date_str": date_str, "deleted_at": None})
        missed = []
        async for doc in cursor:
            occ = RoutineOccurrenceModel(**doc)
            if not occ.is_completed:
                missed.append(occ.title)

        all_completed = len(missed) == 0
        return all_completed, missed

    async def check_all_routines_skipped(self, date_str: str) -> Tuple[bool, int, int]:
        cursor = self.db.routine_occurrences.find({"date_str": date_str, "deleted_at": None})
        total = 0
        completed = 0
        async for doc in cursor:
            total += 1
            if doc.get("is_completed"):
                completed += 1

        # Also count Routine-tier tasks scheduled for this date if any exist
        try:
            d = cal.parse_date(date_str)
            _, period_id = cal.get_period_for_day(d)
            day_tasks = await self.get_tasks_for_day(date_str)
            for t in day_tasks:
                if t.period_id == period_id and (t.tier or "").lower() == "routine":
                    total += 1
                    if get_task_status_for_date(t, date_str) == "Done":
                        completed += 1
        except Exception:
            pass

        all_skipped = (total > 0 and completed == 0)
        return all_skipped, total, completed


task_service = TaskService()
