"""
Offline Sync Protocol models for Cherry.
Reusable envelope format designed for native Kotlin Android client (and future Basket apps).
"""
from datetime import datetime
from typing import Any, Dict, List, Literal, Optional
from pydantic import BaseModel, ConfigDict, Field


SyncEntity = Literal[
    "task",
    "routine_definition",
    "routine_occurrence",
    "jp_entry",
    "violation",
    "rule",
    "period_notes",
    "settings",
    "app_open",
    "settlement_ack",
]

SyncAction = Literal["create", "update", "delete"]
SyncResultStatus = Literal["applied", "duplicate", "rejected"]


class SyncOperation(BaseModel):
    model_config = ConfigDict(populate_by_name=True)

    op_id: str = Field(..., alias="opId", min_length=1)
    entity: SyncEntity
    record_id: str = Field(..., alias="recordId", min_length=1)
    action: SyncAction
    fields: Dict[str, Any] = Field(default_factory=dict)
    edited_at: datetime = Field(..., alias="editedAt")


class SyncRequest(BaseModel):
    model_config = ConfigDict(populate_by_name=True)

    client_id: str = Field(default="android", alias="clientId")
    client_source: Optional[str] = Field(default=None, alias="clientSource")
    ops: List[SyncOperation] = Field(default_factory=list)
    include_snapshot: bool = Field(default=True, alias="includeSnapshot")


class SyncOpResult(BaseModel):
    model_config = ConfigDict(populate_by_name=True)

    op_id: str = Field(..., alias="opId")
    entity: SyncEntity
    record_id: str = Field(..., alias="recordId")
    action: SyncAction
    status: SyncResultStatus
    reason: Optional[str] = None


class SyncResponse(BaseModel):
    model_config = ConfigDict(populate_by_name=True)

    results: List[SyncOpResult]
    recomputed_dates: List[str] = Field(default_factory=list, alias="recomputedDates")
    server_time: str = Field(..., alias="serverTime")
    snapshot: Optional[Dict[str, Any]] = None
