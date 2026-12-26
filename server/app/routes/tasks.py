"""
Task, Goal, and Routine management routes for Cherry.
Enforces the 3-status Kanban model ("Not started", "In progress", "Done")
and explicit carry-over.
"""
from fastapi import APIRouter, HTTPException, Query
from pydantic import BaseModel, Field, model_validator
from typing import List, Optional, Dict, Any, Literal
from app.core import calendar as cal
from app.services.calendar_service import calendar_service
from app.services.task_service import task_service
from app.models.task_models import KanbanStatus, PeriodType

router = APIRouter(prefix="/api/tasks", tags=["Tasks"])


class CreateTaskPayload(BaseModel):
    task_id: Optional[str] = None
    period_id: Optional[str] = None
    quarter_id: Optional[str] = None
    title: str
    period_type: PeriodType = "Q1"
    tier: Optional[str] = None
    category: Optional[str] = None
    description: Optional[str] = ""
    priority: Optional[str] = None
    status: KanbanStatus = "Not started"
    target_date: Optional[str] = None
    deadline: Optional[str] = None
    estimated_minutes: int = 30
    start_day: Optional[int] = None
    end_day: Optional[int] = None
    scheduled_days: Optional[List[int]] = None
    subtasks: Optional[List[Any]] = None

    @model_validator(mode="before")
    @classmethod
    def reconcile_legacy_fields(cls, values: Any) -> Any:
        if isinstance(values, dict):
            pid = values.get("period_id") or values.get("quarter_id")
            if pid:
                values["period_id"] = pid
                values["quarter_id"] = pid
            else:
                _, fallback_pid = cal.get_period_for_day(cal.today_local())
                values["period_id"] = fallback_pid
                values["quarter_id"] = fallback_pid

            tier = values.get("tier")
            category = values.get("category")
            if not tier and category:
                if "must" in str(category).lower():
                    values["tier"] = "Must Do"
                elif "should" in str(category).lower():
                    values["tier"] = "Should Do"
                else:
                    values["tier"] = "Routine"
            elif not category and tier:
                if "must" in str(tier).lower():
                    values["category"] = "MUST"
                elif "should" in str(tier).lower():
                    values["category"] = "SHOULD"
                else:
                    values["category"] = "ROUTINE"
            elif not tier and not category:
                values["tier"] = "Must Do"
                values["category"] = "MUST"
        return values


class BatchCreateTasksPayload(BaseModel):
    tasks: List[CreateTaskPayload]


class UpdateStatusPayload(BaseModel):
    status: KanbanStatus
    date_str: Optional[str] = None


class ToggleSubtaskPayload(BaseModel):
    is_completed: bool


class ReorderTasksPayload(BaseModel):
    task_ids: List[str]


class CarryOverPayload(BaseModel):
    from_period_id: str
    to_period_id: str
    to_period_type: PeriodType = "Q1"
    task_ids: Optional[List[str]] = None


class CreateRoutinePayload(BaseModel):
    title: str
    description: Optional[str] = ""
    quarter_id: Optional[str] = None
    days_of_week: Optional[List[int]] = None
    scheduled_dates: Optional[List[str]] = None


class RoutineDecisionPayload(BaseModel):
    action: Literal["keep", "remove"]
    title: Optional[str] = None
    description: Optional[str] = None
    scheduled_days: Optional[List[int]] = None


@router.get("/period/{period_id}")
async def get_period_tasks(period_id: str):
    try:
        _, today_period_id = cal.get_period_for_day(cal.today_local())
        if period_id == today_period_id:
            await task_service.ensure_day1_routine_carryover(period_id)
    except Exception:
        pass
    tasks = await task_service.get_tasks_for_period(period_id)
    return [t.model_dump() for t in tasks]


@router.get("/day/{date_str}")
async def get_day_tasks(date_str: str):
    try:
        d = cal.parse_date(date_str)
        if d == cal.today_local():
            _, p_id = cal.get_period_for_day(d)
            await task_service.ensure_day1_routine_carryover(p_id)
        routines = await task_service.generate_routine_occurrences_for_day(d)
    except Exception:
        routines = []

    tasks = await task_service.get_tasks_for_day(date_str)

    all_adhered, missed = await task_service.check_routine_adherence(date_str)
    all_skipped, total_routines, completed_routines = await task_service.check_all_routines_skipped(date_str)

    return {
        "date_str": date_str,
        "tasks": [t.model_dump() for t in tasks],
        "routines": [r.model_dump() for r in routines],
        "routine_adherence": all_adhered,
        "missed_routines": missed,
        "all_routines_skipped": all_skipped,
        "total_routines": total_routines,
        "completed_routines": completed_routines,
    }


async def _ensure_single_period(period_id: Optional[str]) -> None:
    if not period_id:
        return
    year, month, p_type = cal.parse_period_id(period_id)
    if p_type == "SURPLUS":
        await calendar_service.ensure_surplus_exists(year, month)
    else:
        await calendar_service.ensure_quarter_exists(year, month, int(p_type[1]))


@router.post("")
async def create_task(payload: CreateTaskPayload):
    try:
        await _ensure_single_period(payload.period_id)
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc))
    task = await task_service.create_task(
        task_id=payload.task_id,
        period_id=payload.period_id,
        title=payload.title,
        period_type=payload.period_type,
        tier=payload.tier or "Must Do",
        description=payload.description or "",
        priority=payload.priority,
        status=payload.status,
        target_date=payload.target_date,
        deadline=payload.deadline,
        estimated_minutes=payload.estimated_minutes,
        start_day=payload.start_day,
        end_day=payload.end_day,
        scheduled_days=payload.scheduled_days,
        subtasks=payload.subtasks,
    )
    return task.model_dump()


@router.post("/reorder")
async def reorder_tasks(payload: ReorderTasksPayload):
    if not payload.task_ids:
        return {"updated_count": 0}
    updated = await task_service.reorder_tasks(payload.task_ids)
    return {"updated_count": updated}


@router.post("/batch")
async def batch_create_tasks(payload: BatchCreateTasksPayload):
    created = []
    for item in payload.tasks:
        try:
            await _ensure_single_period(item.period_id)
        except ValueError as exc:
            raise HTTPException(status_code=400, detail=str(exc))
        t = await task_service.create_task(
            task_id=item.task_id,
            period_id=item.period_id,
            title=item.title,
            period_type=item.period_type,
            tier=item.tier or "Must Do",
            description=item.description or "",
            priority=item.priority,
            status=item.status,
            target_date=item.target_date,
            deadline=item.deadline,
            estimated_minutes=item.estimated_minutes,
            start_day=item.start_day,
            end_day=item.end_day,
            scheduled_days=item.scheduled_days,
            subtasks=item.subtasks,
        )
        created.append(t.model_dump())
    return {"created_count": len(created), "tasks": created}


@router.put("/{task_id}/status")
async def update_status(task_id: str, payload: UpdateStatusPayload):
    try:
        task = await task_service.update_task_status(
            task_id,
            payload.status,
            enforce_date_lock=True,
            enforce_must_first=True,
            enforce_done_lock=True,
            date_str=payload.date_str,
        )
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc))
    if not task:
        raise HTTPException(status_code=404, detail="Task not found.")
    return task.model_dump()


@router.put("/{task_id}/subtask/{subtask_id}")
async def toggle_subtask(task_id: str, subtask_id: str, payload: ToggleSubtaskPayload):
    try:
        task = await task_service.toggle_subtask(
            task_id,
            subtask_id,
            payload.is_completed,
            enforce_date_lock=True,
            enforce_must_first=True,
            enforce_done_lock=True,
        )
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc))
    if not task:
        raise HTTPException(status_code=404, detail="Task or subtask not found.")
    return task.model_dump()


@router.put("/{task_id}")
async def update_task(task_id: str, payload: Dict[str, Any]):
    try:
        target_pid = payload.get("period_id") or payload.get("quarter_id")
        if target_pid:
            await _ensure_single_period(target_pid)
            payload["period_id"] = target_pid
            payload["quarter_id"] = target_pid
        task = await task_service.update_task(
            task_id,
            payload,
            enforce_date_lock=True,
            enforce_must_first=True,
            enforce_done_lock=True,
        )
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc))
    if not task:
        raise HTTPException(status_code=404, detail="Task not found.")
    return task.model_dump()


@router.post("/{task_id}/routine-decision")
async def decide_day1_routine(task_id: str, payload: RoutineDecisionPayload):
    task = await task_service.decide_day1_routine(
        task_id=task_id,
        action=payload.action,
        title=payload.title,
        description=payload.description,
        scheduled_days=payload.scheduled_days,
    )
    if not task:
        raise HTTPException(status_code=404, detail="Routine task not found.")
    return {
        "action": payload.action,
        "task": task.model_dump(),
    }


@router.delete("/{task_id}")
async def delete_task_endpoint(task_id: str):
    deleted = await task_service.delete_task(task_id)
    if not deleted:
        raise HTTPException(status_code=404, detail="Task not found.")
    return {"deleted": True, "task_id": task_id}


@router.post("/carry-over")
async def carry_over_tasks_endpoint(payload: CarryOverPayload):
    """
    Explicit user-approved carry-over of unfinished tasks.
    Never auto-moves or auto-deletes unfinished tasks at period boundary.
    """
    carried = await task_service.carry_over_tasks(
        from_period_id=payload.from_period_id,
        to_period_id=payload.to_period_id,
        to_period_type=payload.to_period_type,
        task_ids=payload.task_ids,
    )
    return {
        "success": True,
        "carried_count": len(carried),
        "tasks": [t.model_dump() for t in carried],
    }


# --- Routines endpoints ---

@router.get("/routines/active")
async def get_active_routines(quarter_id: Optional[str] = None):
    routines = await task_service.get_active_routines(quarter_id)
    return [r.model_dump() for r in routines]


@router.post("/routines")
async def create_routine(payload: CreateRoutinePayload):
    routine = await task_service.create_routine_definition(
        title=payload.title,
        description=payload.description or "",
        quarter_id=payload.quarter_id,
        days_of_week=payload.days_of_week,
        scheduled_dates=payload.scheduled_dates,
    )
    return routine.model_dump()


@router.put("/routines/occurrences/{occurrence_id}/toggle")
async def toggle_routine_occurrence(occurrence_id: str, payload: ToggleSubtaskPayload):
    occ = await task_service.complete_routine_occurrence(occurrence_id, payload.is_completed)
    if not occ:
        raise HTTPException(status_code=404, detail="Routine occurrence not found.")
    return occ.model_dump()


@router.delete("/routines/occurrences/{occurrence_id}")
async def delete_routine_occurrence(occurrence_id: str):
    deleted = await task_service.delete_routine_occurrence(occurrence_id)
    if not deleted:
        raise HTTPException(status_code=404, detail="Routine occurrence not found.")
    return {"deleted": True, "occurrence_id": occurrence_id}
