"""
Profile, Rating, Heatmap, App Open, and Morning Settlement routes.
"""
from fastapi import APIRouter
from pydantic import BaseModel
from typing import Optional, List
from app.services.rating_service import rating_service
from app.models.rating_models import RatingEventModel

router = APIRouter(prefix="/api/rating", tags=["Rating & Profile"])


class AppOpenPayload(BaseModel):
    date_str: Optional[str] = None
    source: str = "web"


class AckMorningPayload(BaseModel):
    event_ids: Optional[List[str]] = None


@router.get("/profile")
async def get_profile():
    return await rating_service.get_profile_overview()


@router.post("/app-open")
async def record_app_open(payload: Optional[AppOpenPayload] = None):
    d_str = payload.date_str if payload else None
    src = payload.source if payload else "web"
    res = await rating_service.record_app_open(date_str=d_str, source=src)
    return res.model_dump()


@router.get("/morning-settlement")
async def get_morning_settlement():
    return await rating_service.get_morning_settlement()


@router.post("/morning-settlement/ack")
async def ack_morning_settlement(payload: Optional[AckMorningPayload] = None):
    ids = payload.event_ids if payload else None
    count = await rating_service.acknowledge_morning_settlement(event_ids=ids)
    return {"acknowledged": count}


@router.get("/history")
async def get_rating_history():
    return await rating_service.get_rating_history()


@router.get("/heatmap")
async def get_heatmap(year: Optional[int] = None):
    return await rating_service.get_heatmap_data(year=year)


@router.get("/events")
async def get_rating_events(
    limit: int = 50,
    period_id: Optional[str] = None,
    date_str: Optional[str] = None,
):
    query = {}
    if period_id:
        query["period_id"] = period_id
    if date_str:
        query["date_str"] = date_str
    cursor = rating_service.db.rating_events.find(query).sort("created_at", -1).limit(limit)
    return [RatingEventModel(**doc).model_dump() async for doc in cursor]
