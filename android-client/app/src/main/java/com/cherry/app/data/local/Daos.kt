package com.cherry.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks WHERE deletedAt IS NULL ORDER BY orderIndex ASC, createdAt ASC")
    fun observeAllActive(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE deletedAt IS NULL AND periodId = :periodId ORDER BY orderIndex ASC, createdAt ASC")
    fun observeByPeriod(periodId: String): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE deletedAt IS NULL AND periodId = :periodId ORDER BY orderIndex ASC, createdAt ASC")
    suspend fun getByPeriod(periodId: String): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE deletedAt IS NULL")
    suspend fun getAllActive(): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE taskId = :taskId LIMIT 1")
    suspend fun getById(taskId: String): TaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: TaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(tasks: List<TaskEntity>)

    @Query("DELETE FROM tasks")
    suspend fun clearAll()

    @Query("UPDATE tasks SET deletedAt = :deletedAt, updatedAt = :updatedAt WHERE taskId = :taskId")
    suspend fun softDelete(taskId: String, deletedAt: String, updatedAt: String)

    @Query("UPDATE tasks SET orderIndex = :orderIndex, updatedAt = :updatedAt WHERE taskId = :taskId")
    suspend fun updateOrder(taskId: String, orderIndex: Int, updatedAt: String)

    @Query("UPDATE tasks SET settledMissedOn = :dateStr WHERE taskId = :taskId")
    suspend fun markSettledMissed(taskId: String, dateStr: String)

    @Query("SELECT COALESCE(MAX(orderIndex), -1) + 1 FROM tasks WHERE periodId = :periodId AND deletedAt IS NULL")
    suspend fun nextOrderIndex(periodId: String): Int
}

@Dao
interface JpDao {
    @Query("SELECT * FROM jp_entries WHERE deletedAt IS NULL AND periodId = :periodId ORDER BY timestamp DESC")
    fun observeByPeriod(periodId: String): Flow<List<JpEntryEntity>>

    @Query("SELECT * FROM jp_entries WHERE deletedAt IS NULL AND periodId = :periodId ORDER BY timestamp ASC")
    suspend fun getByPeriod(periodId: String): List<JpEntryEntity>

    @Query("SELECT COALESCE(SUM(jpValue), 0.0) FROM jp_entries WHERE deletedAt IS NULL AND periodId = :periodId")
    suspend fun sumByPeriod(periodId: String): Double

    @Query("SELECT * FROM jp_entries WHERE entryId IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<JpEntryEntity>

    @Query("DELETE FROM jp_entries WHERE periodId IN (:periodIds)")
    suspend fun deleteByPeriodIds(periodIds: List<String>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: JpEntryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<JpEntryEntity>)

    @Query("UPDATE jp_entries SET deletedAt = :deletedAt, updatedAt = :updatedAt WHERE entryId = :entryId")
    suspend fun softDelete(entryId: String, deletedAt: String, updatedAt: String)

    @Query("DELETE FROM jp_entries")
    suspend fun clearAll()
}

@Dao
interface ViolationDao {
    @Query("SELECT * FROM violations WHERE deletedAt IS NULL AND periodId = :periodId ORDER BY timestamp DESC")
    fun observeByPeriod(periodId: String): Flow<List<ViolationEntity>>

    @Query("SELECT * FROM violations WHERE deletedAt IS NULL AND periodId = :periodId ORDER BY timestamp DESC")
    suspend fun getByPeriod(periodId: String): List<ViolationEntity>

    @Query("SELECT COUNT(*) FROM violations WHERE deletedAt IS NULL AND periodId = :periodId")
    suspend fun countByPeriod(periodId: String): Int

    @Query("SELECT * FROM violations WHERE violationId IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<ViolationEntity>

    @Query("DELETE FROM violations WHERE periodId IN (:periodIds)")
    suspend fun deleteByPeriodIds(periodIds: List<String>)

    @Query("SELECT COALESCE(SUM(qkSpent), 0) FROM violations WHERE deletedAt IS NULL AND periodId = :periodId")
    suspend fun sumQkSpentByPeriod(periodId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(violation: ViolationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(violations: List<ViolationEntity>)

    @Query("UPDATE violations SET deletedAt = :deletedAt, updatedAt = :updatedAt WHERE violationId = :violationId")
    suspend fun softDelete(violationId: String, deletedAt: String, updatedAt: String)

    @Query("DELETE FROM violations")
    suspend fun clearAll()
}

@Dao
interface RuleDao {
    @Query("SELECT * FROM rules WHERE deletedAt IS NULL AND isActive = 1 ORDER BY name ASC")
    fun observeActive(): Flow<List<RuleEntity>>

    @Query("SELECT * FROM rules WHERE deletedAt IS NULL ORDER BY name ASC")
    fun observeAll(): Flow<List<RuleEntity>>

    @Query("SELECT * FROM rules WHERE ruleId = :ruleId LIMIT 1")
    suspend fun getById(ruleId: String): RuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: RuleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rules: List<RuleEntity>)

    @Query("UPDATE rules SET deletedAt = :deletedAt, isActive = 0, updatedAt = :updatedAt WHERE ruleId = :ruleId")
    suspend fun softDelete(ruleId: String, deletedAt: String, updatedAt: String)

    @Query("DELETE FROM rules")
    suspend fun clearAll()
}

@Dao
interface PeriodDao {
    @Query("SELECT * FROM periods WHERE periodId = :periodId LIMIT 1")
    fun observeById(periodId: String): Flow<PeriodEntity?>

    @Query("SELECT * FROM periods WHERE periodId = :periodId LIMIT 1")
    suspend fun getById(periodId: String): PeriodEntity?

    @Query("SELECT * FROM periods ORDER BY startDate ASC")
    fun observeAll(): Flow<List<PeriodEntity>>

    @Query("SELECT * FROM periods WHERE endPercent IS NOT NULL ORDER BY startDate ASC")
    fun observeClosedPeriods(): Flow<List<PeriodEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(period: PeriodEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(periods: List<PeriodEntity>)

    @Query("UPDATE periods SET remainingKeys = :remainingKeys, totalViolations = :totalViolations, updatedAt = :updatedAt WHERE periodId = :periodId")
    suspend fun updateKeysAndViolations(periodId: String, remainingKeys: Int, totalViolations: Int, updatedAt: String)

    @Query("UPDATE periods SET startRating = :startRating WHERE periodId = :periodId AND startRating IS NULL")
    suspend fun setStartRatingIfNull(periodId: String, startRating: Double)

    @Query("UPDATE periods SET endRating = :endRating, endPercent = :endPercent, endTier = :endTier WHERE periodId = :periodId")
    suspend fun setEndRating(periodId: String, endRating: Double, endPercent: Double, endTier: String)
}

@Dao
interface AppOpenDao {
    @Query("SELECT * FROM app_opens WHERE dateStr = :dateStr LIMIT 1")
    suspend fun getByDate(dateStr: String): AppOpenEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(open: AppOpenEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(opens: List<AppOpenEntity>)
}

@Dao
interface ProfileDao {
    @Query("SELECT * FROM profile_state WHERE profileId = 'default' LIMIT 1")
    fun observeProfile(): Flow<ProfileEntity?>

    @Query("SELECT * FROM profile_state WHERE profileId = 'default' LIMIT 1")
    suspend fun getProfile(): ProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: ProfileEntity)
}

@Dao
interface RatingEventDao {
    @Query("SELECT * FROM rating_events ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecent(limit: Int = 80): Flow<List<RatingEventEntity>>

    @Query("SELECT * FROM rating_events WHERE periodId = :periodId ORDER BY createdAt DESC LIMIT :limit")
    fun observeByPeriod(periodId: String, limit: Int = 80): Flow<List<RatingEventEntity>>

    @Query("SELECT * FROM rating_events WHERE dateStr LIKE :yearPrefix ORDER BY dateStr ASC, createdAt ASC")
    fun observeByYear(yearPrefix: String): Flow<List<RatingEventEntity>>

    @Query("SELECT * FROM rating_events WHERE sourceId = :sourceId AND eventType = :eventType ORDER BY createdAt DESC LIMIT 1")
    suspend fun getLatestForSource(sourceId: String, eventType: String): RatingEventEntity?

    @Query("SELECT * FROM rating_events WHERE sourceId = :sourceId AND eventType IN (:types) ORDER BY createdAt DESC LIMIT 1")
    suspend fun getLatestForSourceIn(sourceId: String, types: List<String>): RatingEventEntity?

    @Query("SELECT * FROM rating_events WHERE isOvernightSettlement = 1 AND acknowledgedAt IS NULL ORDER BY createdAt ASC")
    fun observePendingSettlement(): Flow<List<RatingEventEntity>>

    @Query("SELECT * FROM rating_events WHERE isOvernightSettlement = 1 AND acknowledgedAt IS NULL ORDER BY createdAt ASC")
    suspend fun getPendingSettlement(): List<RatingEventEntity>

    @Query("UPDATE rating_events SET acknowledgedAt = :ackedAt WHERE isOvernightSettlement = 1 AND acknowledgedAt IS NULL")
    suspend fun acknowledgeAllSettlement(ackedAt: String)

    @Query("UPDATE rating_events SET acknowledgedAt = :ackedAt WHERE isOvernightSettlement = 1 AND eventId IN (:ids)")
    suspend fun acknowledgeByIds(ids: List<String>, ackedAt: String)

    @Query("UPDATE rating_events SET acknowledgedAt = :ackedAt WHERE isOvernightSettlement = 1 AND dateStr IN (:dates)")
    suspend fun acknowledgeByDates(dates: List<String>, ackedAt: String)

    @Query("DELETE FROM rating_events")
    suspend fun clearAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(event: RatingEventEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(events: List<RatingEventEntity>)
}

@Dao
interface DailySnapshotDao {
    @Query("SELECT * FROM daily_snapshots WHERE dateStr = :dateStr LIMIT 1")
    suspend fun getByDate(dateStr: String): DailySnapshotEntity?

    @Query("SELECT * FROM daily_snapshots ORDER BY dateStr ASC")
    fun observeAll(): Flow<List<DailySnapshotEntity>>

    @Query("SELECT * FROM daily_snapshots WHERE dateStr LIKE :yearPrefix ORDER BY dateStr ASC")
    fun observeByYear(yearPrefix: String): Flow<List<DailySnapshotEntity>>

    @Query("DELETE FROM daily_snapshots")
    suspend fun clearAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(snapshot: DailySnapshotEntity)
}

@Dao
interface OutboxDao {
    @Query("SELECT * FROM outbox_ops WHERE status = 'pending' ORDER BY createdAtMs ASC")
    suspend fun getPending(): List<OutboxOpEntity>

    @Query("SELECT COUNT(*) FROM outbox_ops WHERE status = 'pending'")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM outbox_ops WHERE status = 'rejected'")
    fun observeRejectedCount(): Flow<Int>

    @Query("SELECT * FROM outbox_ops ORDER BY createdAtMs DESC LIMIT 50")
    fun observeRecent(): Flow<List<OutboxOpEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(op: OutboxOpEntity)

    @Query("DELETE FROM outbox_ops WHERE opId = :opId")
    suspend fun deleteById(opId: String)

    @Query("DELETE FROM outbox_ops WHERE opId IN (:opIds)")
    suspend fun deleteByIds(opIds: List<String>)

    @Query("UPDATE outbox_ops SET status = 'rejected', lastError = :error WHERE opId = :opId")
    suspend fun markRejected(opId: String, error: String?)
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders WHERE isCompleted = 0 ORDER BY triggerAtMs ASC")
    fun observeUpcoming(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE isCompleted = 1 ORDER BY updatedAtMs DESC LIMIT 50")
    fun observeCompleted(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE isCompleted = 0 AND triggerAtMs > :nowMs ORDER BY triggerAtMs ASC")
    suspend fun getFuturePending(nowMs: Long): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE reminderId = :id LIMIT 1")
    suspend fun getById(id: String): ReminderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(reminder: ReminderEntity)

    @Query("UPDATE reminders SET isCompleted = :completed, updatedAtMs = :updatedAtMs WHERE reminderId = :id")
    suspend fun setCompleted(id: String, completed: Boolean, updatedAtMs: Long)

    @Query("UPDATE reminders SET triggerAtMs = :newTriggerMs, snoozedFromMs = :oldTriggerMs, updatedAtMs = :updatedAtMs WHERE reminderId = :id")
    suspend fun snooze(id: String, newTriggerMs: Long, oldTriggerMs: Long, updatedAtMs: Long)

    @Query("DELETE FROM reminders WHERE reminderId = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM reminders WHERE triggerAtMs < :cutoffMs")
    suspend fun getBefore(cutoffMs: Long): List<ReminderEntity>

    @Query("DELETE FROM reminders WHERE triggerAtMs < :cutoffMs")
    suspend fun deleteBefore(cutoffMs: Long)

    @Query("SELECT * FROM reminders WHERE triggerAtMs < :cutoffMs OR isCompleted = 1")
    suspend fun getBeforeOrCompleted(cutoffMs: Long): List<ReminderEntity>

    @Query("DELETE FROM reminders WHERE triggerAtMs < :cutoffMs OR isCompleted = 1")
    suspend fun deleteBeforeOrCompleted(cutoffMs: Long)
}
