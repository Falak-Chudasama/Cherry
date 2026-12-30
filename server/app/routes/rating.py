"""
Profile, Rating, Heatmap, App Open, and Morning Settlement routes.
"""
from datetime import datetime
from fastapi import APIRouter
from pydantic import BaseModel
from typing import Optional, List
from app.services.rating_service import rating_service
from app.models.rating_models import RatingEventModel

router = APIRouter(prefix="/api/rating", tags=["Rating & Profile"])


class AppOpenPayload(BaseModel):
    date_str: Optional[str] = None
    source: str = "web"
    client_id: Optional[str] = None
    opened_at: Optional[datetime] = None


class AckMorningPayload(BaseModel):
    event_ids: Optional[List[str]] = None
    dates: Optional[List[str]] = None
    client_id: Optional[str] = None
    source: Optional[str] = None


@router.get("/profile")
async def get_profile():
    return await rating_service.get_profile_overview()


@router.get("/clients")
async def get_client_presence():
    today_str = None
    from app.core import calendar as cal
    today_str = cal.format_date(cal.today_local())
    today_open = await rating_service.db.app_opens.find_one({"date_str": today_str})
    if today_open:
        today_open.pop("_id", None)
    return {
        "today": today_str,
        "today_app_open": today_open,
        "clients": await rating_service.get_client_presence(),
    }


@router.post("/app-open")
async def record_app_open(payload: Optional[AppOpenPayload] = None):
    d_str = payload.date_str if payload else None
    src = payload.source if payload else "web"
    cid = payload.client_id if payload else None
    opened_at = payload.opened_at if payload else None
    res = await rating_service.record_app_open(
        date_str=d_str,
        source=src,
        client_id=cid,
        opened_at=opened_at,
    )
    return res.model_dump()


@router.get("/morning-settlement")
async def get_morning_settlement():
    return await rating_service.get_morning_settlement()


@router.post("/morning-settlement/ack")
async def ack_morning_settlement(payload: Optional[AckMorningPayload] = None):
    ids = payload.event_ids if payload else None
    dates = payload.dates if payload else None
    cid = payload.client_id if payload else None
    src = payload.source if payload else None
    count = await rating_service.acknowledge_morning_settlement(
        event_ids=ids,
        dates=dates,
        client_id=cid,
        source=src,
    )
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
