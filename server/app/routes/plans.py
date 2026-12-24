"""
Quarter Planning and Daily Todo Draft routes.
"""
from fastapi import APIRouter, HTTPException
from pydantic import BaseModel
from typing import List, Dict, Any
from app.services.plan_service import plan_service
from app.models.plan_models import TodoDraftModel

router = APIRouter(prefix="/api/plans", tags=["Plans"])


class CommitPlanFromComposerPayload(BaseModel):
    period_id: str
    quarter_goal: str
    deliverables: List[Dict[str, Any]]


@router.post("/quarter/commit")
async def commit_plan_from_composer(payload: CommitPlanFromComposerPayload):
    """
    Commit a plan from the Quarter Plan modal into real tasks.
    Database remains untouched until this endpoint is invoked.
    """
    res = await plan_service.commit_plan_from_composer(
        period_id=payload.period_id,
        quarter_goal=payload.quarter_goal,
        deliverables=payload.deliverables,
    )
    return res


@router.get("/quarter/{quarter_id}/active")
async def get_active_plan(quarter_id: str):
    plan = await plan_service.get_active_plan(quarter_id)
    if not plan:
        return {"status": "none", "message": "No active approved plan for this Quarter."}
    return plan.model_dump()


@router.get("/todo/{date_str}")
async def get_or_generate_todo_draft(date_str: str):
    doc = await plan_service.db.todo_drafts.find_one({"date_str": date_str})
    if doc:
        return TodoDraftModel(**doc).model_dump()
    draft = await plan_service.generate_daily_todo_draft(date_str, is_retrospective=False)
    return draft.model_dump()


@router.post("/todo/{date_str}/finalize")
async def finalize_todo_draft(date_str: str):
    draft = await plan_service.finalize_todo_draft(date_str)
    if not draft:
        raise HTTPException(status_code=404, detail="Draft not found for this date.")
    return draft.model_dump()
