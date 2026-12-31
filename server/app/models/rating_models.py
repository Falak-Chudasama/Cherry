"""
Profile, Rating, Heatmap, and Morning Settlement models for Cherry.
Implements the 4-tier discipline profile system:
Professional (80-100) | Hardened (60-79) | Violent (30-59) | Psycho (0-29)
"""
from typing import Optional, List, Literal, Dict
from pydantic import BaseModel, Field
from datetime import datetime
import uuid


TierName = Literal["Professional", "Hardened", "Violent", "Psycho"]

RatingEventType = Literal[
    "task_done",
    "task_uncomplete",
    "task_missed",
    "routine_all_done",
    "routine_all_uncomplete",
    "routine_missed",
    "no_login",
    "violation_no_qk",
    "jp_overage_no_qk",
    "qk_bonus",
    "quarterly_decay",
    "seasonal_reset",
]

TIER_COLORS: Dict[TierName, str] = {
    "Professional": "#FFE7AE",
    "Hardened": "#FFAF5D",
    "Violent": "#A662D4",
    "Psycho": "#79788D",
}


class ProfileStateModel(BaseModel):
    profile_id: str = "default"
    current_rating: float = 60.0
    current_tier: TierName = "Hardened"
    current_percent: float = 60.0
    scale_min: float = 0.0
    scale_max: float = 100.0
    peak_rating: float = 60.0
    peak_percent: float = 60.0
    peak_tier: TierName = "Hardened"
    rating_epoch_date: Optional[str] = None  # YYYY-MM-DD when rating tracking started
    last_settled_date: Optional[str] = None  # YYYY-MM-DD of most recent settled day
    active_routine_miss_streak: int = 0
    acked_settlement_dates: Dict[str, datetime] = Field(default_factory=dict)
    updated_at: datetime = Field(default_factory=datetime.utcnow)


class RatingEventModel(BaseModel):
    event_id: str = Field(default_factory=lambda: str(uuid.uuid4()))
    date_str: str  # YYYY-MM-DD
    period_id: str
    season_id: str
    event_type: RatingEventType
    delta: float
    percent_delta: float
    rating_before: float
    rating_after: float
    tier_before: TierName
    tier_after: TierName
    source_id: Optional[str] = None
    description: str
    is_overnight_settlement: bool = False
    acknowledged_at: Optional[datetime] = None
    acknowledged_by: Optional[str] = None
    occurred_at: Optional[datetime] = None
    created_at: datetime = Field(default_factory=datetime.utcnow)


class DailyRatingSnapshotModel(BaseModel):
    date_str: str  # YYYY-MM-DD (unique)
    period_id: str
    season_id: str
    start_rating: float
    end_rating: float
    end_percent: float
    end_tier: TierName
    scale_max: float = 100.0
    app_opened: bool = False
    is_bad_day: bool = False
    events_count: int = 0
    settled_at: datetime = Field(default_factory=datetime.utcnow)


class ClientDayAccessModel(BaseModel):
    client_id: str
    source: str
    first_opened_at: datetime
    last_opened_at: datetime
    open_count: int = 1


class AppOpenModel(BaseModel):
    date_str: str  # YYYY-MM-DD (unique)
    sources: List[str] = Field(default_factory=list)
    clients: Dict[str, ClientDayAccessModel] = Field(default_factory=dict)
    first_opened_at: datetime = Field(default_factory=datetime.utcnow)
    last_opened_at: datetime = Field(default_factory=datetime.utcnow)


class ClientPresenceModel(BaseModel):
    client_id: str
    source: str  # e.g. "web", "android"
    label: str
    first_seen_at: datetime = Field(default_factory=datetime.utcnow)
    last_login_at: Optional[datetime] = None
    last_login_date: Optional[str] = None  # YYYY-MM-DD local date
    last_sync_at: Optional[datetime] = None
    last_acked_settlement_date: Optional[str] = None
    login_count: int = 0
    updated_at: datetime = Field(default_factory=datetime.utcnow)
