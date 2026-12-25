"""
Offline Sync API Route for Cherry.
Single endpoint (`POST /api/sync`) for idempotent batch replay and snapshot refresh.
"""
from fastapi import APIRouter
from app.models.sync_models import SyncRequest, SyncResponse
from app.services.sync_service import sync_service

router = APIRouter(prefix="/api/sync", tags=["Sync"])


@router.post("", response_model=SyncResponse)
@router.post("/", response_model=SyncResponse, include_in_schema=False)
async def sync_operations(req: SyncRequest):
    return await sync_service.process_sync(req)
