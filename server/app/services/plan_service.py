"""
Quarter Planning, Versioning, and Daily Todo Drafting Service.
"""
import uuid
import logging
from datetime import datetime, date
from typing import List, Optional, Dict, Any, Tuple
from app.core.database import get_db
from app.core import calendar as cal
from app.services.task_service import task_service
from app.models.plan_models import (
    QuarterPlanModel,
    PlanGoalProposal,
    PlanTaskProposal,
    TodoDraftModel,
    TodoDraftItem,
)
from app.models.task_models import TaskCategory

logger = logging.getLogger(__name__)


class PlanService:
    @property
    def db(self):
        return get_db()

    # --- Quarter Planning ---

    async def get_active_plan(self, quarter_id: str) -> Optional[QuarterPlanModel]:
        doc = await self.db.quarter_plans.find_one({"quarter_id": quarter_id, "status": "approved"})
        return QuarterPlanModel(**doc) if doc else None

    async def commit_plan_from_composer(
        self,
        period_id: str,
        quarter_goal: str,
        deliverables: List[Dict[str, Any]],
    ) -> Dict[str, Any]:
        """
        Commits an approved plan from the Composer Modal into MongoDB tasks.
        Strict human approval boundary: database is untouched until user explicitly commits.
        """
        plan_id = str(uuid.uuid4())
        if "SURPLUS" in period_id.upper():
            period_type = "SURPLUS"
        elif "Q4" in period_id.upper():
            period_type = "Q4"
        elif "Q3" in period_id.upper():
            period_type = "Q3"
        elif "Q2" in period_id.upper():
            period_type = "Q2"
        else:
            period_type = "Q1"

        created_tasks = []
        for d in deliverables:
            title = d.get("title", "Core Deliverable")
            desc = d.get("description", "")
            priority = d.get("priority", "Normal")
            subtasks = d.get("subtasks", [])
            task = await task_service.create_task(
                period_id=period_id,
                title=title,
                period_type=period_type,
                description=desc,
                priority=priority,
                status="Not started",
                subtasks=subtasks,
            )
            created_tasks.append(task)

        plan_doc = {
            "plan_id": plan_id,
            "period_id": period_id,
            "quarter_id": period_id,
            "quarter_goal": quarter_goal,
            "deliverables_count": len(deliverables),
            "created_tasks_count": len(created_tasks),
            "status": "approved",
            "created_at": datetime.utcnow(),
        }
        await self.db.quarter_plans.insert_one(plan_doc)

        return {
            "success": True,
            "plan_id": plan_id,
            "quarter_goal": quarter_goal,
            "created_tasks": [t.model_dump() for t in created_tasks],
        }

    # --- Daily Todo Drafting ---

    async def generate_daily_todo_draft(
        self,
        date_str: str,
        is_retrospective: bool = False,
    ) -> TodoDraftModel:
        """
        Draft daily tasks from approved Quarter plan + scheduled routines.
        Retrospective drafts remain unapproved drafts.
        """
        logger.info(f"Drafting daily Todo list for {date_str} (retrospective={is_retrospective})...")
        d = cal.parse_date(date_str)
        period_type, period_id = cal.get_period_for_day(d)

        items: List[TodoDraftItem] = []

        # 1. Scheduled Routines for this day
        routine_occs = await task_service.generate_routine_occurrences_for_day(d)
        for occ in routine_occs:
            items.append(
                TodoDraftItem(
                    title=occ.title,
                    category="ROUTINE",
                    is_routine=True,
                    routine_occurrence_id=occ.occurrence_id,
                    is_selected=True,
                    estimated_minutes=15,
                )
            )

        # 2. Approved tasks assigned to this date or carried over
        tasks = await task_service.get_tasks_for_day(date_str)
        for t in tasks:
            tier_l = (t.tier or "Must Do").lower()
            mapped_cat: TaskCategory = "MUST" if "must" in tier_l else ("SHOULD" if "should" in tier_l else "ROUTINE")
            items.append(
                TodoDraftItem(
                    task_id=t.task_id,
                    title=t.title,
                    category=mapped_cat,
                    is_routine=False,
                    is_selected=True,
                    estimated_minutes=t.estimated_minutes,
                )
            )

        draft_id = str(uuid.uuid4())
        draft = TodoDraftModel(
            draft_id=draft_id,
            date_str=date_str,
            items=items,
            status="draft",
            is_retrospective=is_retrospective,
        )

        await self.db.todo_drafts.replace_one(
            {"date_str": date_str},
            draft.model_dump(),
            upsert=True,
        )
        return draft

    async def finalize_todo_draft(self, date_str: str) -> Optional[TodoDraftModel]:
        """Approve and finalize daily draft tasks into active Day Todo list."""
        doc = await self.db.todo_drafts.find_one({"date_str": date_str})
        if not doc:
            return None

        draft = TodoDraftModel(**doc)
        draft.status = "approved"
        draft.approved_at = datetime.utcnow()

        # Update tasks to active execution status
        for item in draft.items:
            if item.task_id and item.is_selected:
                await task_service.update_task_status(item.task_id, "In progress")

        await self.db.todo_drafts.replace_one({"date_str": date_str}, draft.model_dump())
        return draft


plan_service = PlanService()
