"""
Accountability models: Settings, Rules, Violations, Diet/Junk Points, and Quarter Keys.
Enforces the Quarter System Master Spec and dynamic QK/JP shields.
"""
from typing import Optional, List, Literal, Dict
from pydantic import BaseModel, Field
from datetime import datetime
import uuid


class AppSettingsModel(BaseModel):
    settings_id: str = "global"
    quarter_jp_limit: float = 50.0
    quarter_initial_keys: int = Field(default=3, ge=1, le=5)
    surplus_jp_limit: float = 20.0
    surplus_initial_keys: int = Field(default=1, ge=1, le=5)
    updated_at: datetime = Field(default_factory=datetime.utcnow)


class RuleModel(BaseModel):
    rule_id: str = Field(default_factory=lambda: str(uuid.uuid4()))
    name: str
    description: str
    is_active: bool = True
    is_system: bool = False
    field_timestamps: Dict[str, datetime] = Field(default_factory=dict)
    deleted_at: Optional[datetime] = None
    created_at: datetime = Field(default_factory=datetime.utcnow)
    updated_at: datetime = Field(default_factory=datetime.utcnow)


class ViolationRecordModel(BaseModel):
    violation_id: str = Field(default_factory=lambda: str(uuid.uuid4()))
    rule_id: str  # "no_games" | "junk_point_limit" | "no_skip_routines" | custom
    rule_name: str
    date_str: str  # YYYY-MM-DD
    period_id: str  # e.g. "2026-11-Q3" or "2026-11-SURPLUS"
    evidence: str
    notes: Optional[str] = ""
    source: Literal["manual", "jp_overage"] = "manual"
    jp_entry_id: Optional[str] = None
    qk_spent: int = 0
    rating_penalty: float = 0.0
    is_confirmed: bool = True
    field_timestamps: Dict[str, datetime] = Field(default_factory=dict)
    deleted_at: Optional[datetime] = None
    updated_at: datetime = Field(default_factory=datetime.utcnow)
    timestamp: datetime = Field(default_factory=datetime.utcnow)


class JunkPointEntryModel(BaseModel):
    entry_id: str = Field(default_factory=lambda: str(uuid.uuid4()))
    date_str: str  # YYYY-MM-DD
    period_id: str  # e.g. "2026-11-Q3"
    food_item: str
    base_score: Optional[float] = None  # 0-10 processing/unhealthy score
    modifiers: Optional[float] = None   # Extra salt/sugar/additives
    servings: Optional[float] = None    # Portion multiplier
    jp_value: float  # Computed (base_score + modifiers) * servings or explicit score
    notes: Optional[str] = ""
    exceeded_limit: bool = False
    field_timestamps: Dict[str, datetime] = Field(default_factory=dict)
    deleted_at: Optional[datetime] = None
    updated_at: datetime = Field(default_factory=datetime.utcnow)
    timestamp: datetime = Field(default_factory=datetime.utcnow)


class FoodJpMappingModel(BaseModel):
    mapping_id: str = Field(default_factory=lambda: str(uuid.uuid4()))
    food_name: str
    default_jp: float
    notes: Optional[str] = ""
    created_at: datetime = Field(default_factory=datetime.utcnow)


class QuarterKeyLedgerModel(BaseModel):
    tx_id: str = Field(default_factory=lambda: str(uuid.uuid4()))
    quarter_id: str  # period_id (Quarter or Surplus)
    date_str: str
    delta: int  # e.g. -1
    balance_after: int
    reason: str
    violation_id: Optional[str] = None
    timestamp: datetime = Field(default_factory=datetime.utcnow)


class JunkPointSummary(BaseModel):
    scope: Literal["day", "period"]
    identifier: str  # date_str or period_id
    limit: float = 50.0
    accumulated_jp: float
    remaining_jp: float
    is_exceeded: bool = False
    entries: List[JunkPointEntryModel] = Field(default_factory=list)
