package com.cherry.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "tasks",
    indices = [
        Index("periodId"),
        Index("status"),
        Index("tier"),
    ],
)
data class TaskEntity(
    @PrimaryKey val taskId: String,
    val periodId: String,
    val periodType: String, // Q1..Q4 | SURPLUS
    val title: String,
    val description: String = "",
    val status: String = "Not started", // Not started | In progress | Done
    val tier: String = "Must Do", // Routine | Must Do | Should Do
    val priority: String? = null,
    val targetDate: String? = null, // YYYY-MM-DD
    val deadline: String? = null,
    val estimatedMinutes: Int = 30,
    val actualMinutes: Int = 0,
    val startDay: Int? = null,
    val endDay: Int? = null,
    val scheduledDaysJson: String = "[]", // JSON List<Int>
    val subtasksJson: String = "[]", // JSON List<SubtaskDto>
    val orderIndex: Int = 0,
    val settledMissedOn: String? = null,
    val dailyStatusesJson: String = "{}", // JSON Map<YYYY-MM-DD, KanbanStatus> for Routine tasks
    val completedAt: String? = null,
    val sourceRoutineId: String? = null,
    val routineCarryStatus: String? = null,
    val deletedAt: String? = null,
    val createdAt: String = "",
    val updatedAt: String = "",
)

@Entity(
    tableName = "jp_entries",
    indices = [Index("periodId"), Index("dateStr")],
)
data class JpEntryEntity(
    @PrimaryKey val entryId: String,
    val periodId: String,
    val dateStr: String,
    val foodItem: String,
    val baseScore: Double? = null,
    val modifiers: Double? = null,
    val servings: Double? = null,
    val jpValue: Double,
    val notes: String = "",
    val exceededLimit: Boolean = false,
    val deletedAt: String? = null,
    val timestamp: String = "",
    val updatedAt: String = "",
)

@Entity(
    tableName = "violations",
    indices = [Index("periodId"), Index("dateStr")],
)
data class ViolationEntity(
    @PrimaryKey val violationId: String,
    val periodId: String,
    val dateStr: String,
    val ruleId: String,
    val ruleName: String,
    val evidence: String = "",
    val notes: String = "",
    val source: String = "manual", // manual | jp_overage
    val jpEntryId: String? = null,
    val qkSpent: Int = 0,
    val ratingPenalty: Double = 0.0,
    val deletedAt: String? = null,
    val timestamp: String = "",
    val updatedAt: String = "",
)

@Entity(tableName = "rules")
data class RuleEntity(
    @PrimaryKey val ruleId: String,
    val name: String,
    val description: String = "",
    val isActive: Boolean = true,
    val deletedAt: String? = null,
    val updatedAt: String = "",
)

@Entity(tableName = "periods")
data class PeriodEntity(
    @PrimaryKey val periodId: String,
    val periodType: String, // Q1..Q4 | SURPLUS
    val startDate: String,
    val endDate: String,
    val jpLimit: Double = 50.0,
    val initialKeys: Int = 3,
    val remainingKeys: Int = 3,
    val totalViolations: Int = 0,
    val notes: String = "",
    val summaryNotes: String = "",
    val noticeItemsJson: String = "[]", // JSON List<NoteItem>
    val insightItemsJson: String = "[]", // JSON List<NoteItem>
    val startRating: Double? = null,
    val endRating: Double? = null,
    val endPercent: Double? = null,
    val endTier: String? = null,
    val updatedAt: String = "",
)

@Entity(tableName = "app_opens")
data class AppOpenEntity(
    @PrimaryKey val dateStr: String,
    val sourcesJson: String = "[\"android\"]",
    val firstOpenedAt: String = "",
    val lastOpenedAt: String = "",
)

@Entity(tableName = "profile_state")
data class ProfileEntity(
    @PrimaryKey val profileId: String = "default",
    val currentRating: Double = 60.0,
    val currentTier: String = "Hardened",
    val currentPercent: Double = 60.0,
    val scaleMin: Double = 0.0,
    val scaleMax: Double = 100.0,
    val peakRating: Double = 60.0,
    val peakPercent: Double = 60.0,
    val peakTier: String = "Hardened",
    val ratingEpochDate: String? = null,
    val lastSettledDate: String? = null,
    val activeRoutineMissStreak: Int = 0,
    val updatedAt: String = "",
)

@Entity(
    tableName = "rating_events",
    indices = [Index("dateStr"), Index("periodId"), Index("sourceId")],
)
data class RatingEventEntity(
    @PrimaryKey val eventId: String,
    val dateStr: String,
    val periodId: String,
    val seasonId: String,
    val eventType: String,
    val delta: Double,
    val percentDelta: Double,
    val ratingBefore: Double,
    val ratingAfter: Double,
    val tierBefore: String,
    val tierAfter: String,
    val sourceId: String? = null,
    val description: String = "",
    val isOvernightSettlement: Boolean = false,
    val acknowledgedAt: String? = null,
    val createdAt: String = "",
)

@Entity(tableName = "daily_snapshots")
data class DailySnapshotEntity(
    @PrimaryKey val dateStr: String,
    val periodId: String,
    val seasonId: String,
    val startRating: Double,
    val endRating: Double,
    val endPercent: Double,
    val endTier: String,
    val scaleMax: Double = 100.0,
    val appOpened: Boolean = false,
    val isBadDay: Boolean = false,
    val eventsCount: Int = 0,
)

@Entity(
    tableName = "outbox_ops",
    indices = [Index("status"), Index("createdAtMs")],
)
data class OutboxOpEntity(
    @PrimaryKey val opId: String,
    val entity: String, // task | jp_entry | violation | rule | period_notes | settings | app_open
    val recordId: String,
    val action: String, // create | update | delete
    val fieldsJson: String, // JSON object of fields
    val editedAtIso: String, // UTC ISO-8601 naive/Z
    val status: String = "pending", // pending | rejected
    val lastError: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
)

/**
 * Strictly phone-only reminders. NEVER queued to outbox_ops and NEVER synced to laptop.
 */
@Entity(
    tableName = "reminders",
    indices = [Index("triggerAtMs"), Index("isCompleted")],
)
data class ReminderEntity(
    @PrimaryKey val reminderId: String,
    val title: String,
    val rawInput: String,
    val matchedPhrase: String? = null,
    val triggerAtMs: Long,
    val hasExplicitTime: Boolean = true,
    val isCompleted: Boolean = false,
    val isDismissed: Boolean = false,
    val snoozedFromMs: Long? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
)
