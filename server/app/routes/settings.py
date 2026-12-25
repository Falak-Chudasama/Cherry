"""
Settings and Manual Reference Rules routes for Cherry.
Settings updates apply starting in the NEXT Quarter/Surplus period.
"""
from fastapi import APIRouter, HTTPException
from pydantic import BaseModel
from typing import Optional
from app.services.settings_service import settings_service

router = APIRouter(prefix="/api/settings", tags=["Settings"])


class UpdateSettingsPayload(BaseModel):
    quarter_jp_limit: Optional[float] = None
    quarter_initial_keys: Optional[int] = None
    surplus_jp_limit: Optional[float] = None
    surplus_initial_keys: Optional[int] = None


class CreateRulePayload(BaseModel):
    name: str
    description: Optional[str] = ""
    is_active: bool = True
    rule_id: Optional[str] = None


class UpdateRulePayload(BaseModel):
    name: Optional[str] = None
    description: Optional[str] = None
    is_active: Optional[bool] = None


@router.get("")
async def get_settings():
    cfg = await settings_service.get_settings()
    return cfg.model_dump()


@router.put("")
async def update_settings(payload: UpdateSettingsPayload):
    try:
        cfg = await settings_service.update_settings(
            quarter_jp_limit=payload.quarter_jp_limit,
            quarter_initial_keys=payload.quarter_initial_keys,
            surplus_jp_limit=payload.surplus_jp_limit,
            surplus_initial_keys=payload.surplus_initial_keys,
        )
        return {
            **cfg.model_dump(),
            "applies_from": "next_period",
        }
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc))


@router.get("/rules")
async def list_rules(include_inactive: bool = False):
    rules = await settings_service.get_rules(include_inactive=include_inactive)
    return [r.model_dump() for r in rules]


@router.post("/rules")
async def create_rule(payload: CreateRulePayload):
    if not payload.name.strip():
        raise HTTPException(status_code=400, detail="Rule name cannot be empty.")
    rule = await settings_service.create_rule(
        name=payload.name,
        description=payload.description or "",
        rule_id=payload.rule_id,
        is_active=payload.is_active,
    )
    return rule.model_dump()


@router.put("/rules/{rule_id}")
async def update_rule(rule_id: str, payload: UpdateRulePayload):
    updates = {k: v for k, v in payload.model_dump().items() if v is not None}
    rule = await settings_service.update_rule(rule_id, updates)
    if not rule:
        raise HTTPException(status_code=404, detail="Rule not found.")
    return rule.model_dump()


@router.delete("/rules/{rule_id}")
async def delete_rule(rule_id: str):
    deleted = await settings_service.delete_rule(rule_id)
    if not deleted:
        raise HTTPException(status_code=404, detail="Rule not found.")
    return {"deleted": True, "rule_id": rule_id}
