package com.cherry.app.data

import android.content.Context
import com.cherry.app.data.local.AppOpenEntity
import com.cherry.app.data.local.CherryDatabase
import com.cherry.app.data.local.DailySnapshotEntity
import com.cherry.app.data.local.JsonCodecs
import com.cherry.app.data.local.JsonCodecs.boolVal
import com.cherry.app.data.local.JsonCodecs.dbl
import com.cherry.app.data.local.JsonCodecs.intVal
import com.cherry.app.data.local.JsonCodecs.str
import com.cherry.app.data.local.JpEntryEntity
import com.cherry.app.data.local.NoteItem
import com.cherry.app.data.local.OutboxOpEntity
import com.cherry.app.data.local.PeriodEntity
import com.cherry.app.data.local.PreferencesStore
import com.cherry.app.data.local.ProfileEntity
import com.cherry.app.data.local.RatingEventEntity
import com.cherry.app.data.local.ReminderEntity
import com.cherry.app.data.local.RuleEntity
import com.cherry.app.data.local.SubtaskItem
import com.cherry.app.data.local.TaskEntity
import com.cherry.app.data.local.ViolationEntity
import com.cherry.app.data.remote.SyncClient
import com.cherry.app.data.remote.SyncOutcome
import com.cherry.app.domain.CherryCalendar
import com.cherry.app.domain.LocalRatingEngine
import com.cherry.app.domain.RatingConstants
import com.cherry.app.domain.Tier
import com.cherry.app.reminders.ReminderParser
import com.cherry.app.reminders.ReminderScheduler
import com.cherry.app.sync.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.time.LocalDate
import java.util.UUID

sealed class TaskUpdateResult {
    data class Ok(val emittedRatingFeedback: Boolean = false) : TaskUpdateResult()
    data class Blocked(val reason: String) : TaskUpdateResult()
}

class CherryRepository(
    private val context: Context,
    val db: CherryDatabase,
    val prefs: PreferencesStore,
    val syncClient: SyncClient,
    val ratingEngine: LocalRatingEngine,
) {
    private val syncMutex = Mutex()
    private val quickSyncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var widgetRefreshHook: (suspend () -> Unit)? = null

    fun setWidgetRefreshHook(hook: suspend () -> Unit) {
        widgetRefreshHook = hook
    }

    private suspend fun refreshWidgets() {
        runCatching { widgetRefreshHook?.invoke() }
    }

    private suspend fun enqueueOp(
        entity: String,
        recordId: String,
        action: String,
        fields: JsonObject,
        editedAtIso: String = JsonCodecs.nowUtcIso(),
    ) {
        db.outboxDao().insert(
            OutboxOpEntity(
                opId = UUID.randomUUID().toString(),
                entity = entity,
                recordId = recordId,
                action = action,
                fieldsJson = JsonCodecs.json.encodeToString(fields),
                editedAtIso = editedAtIso,
                status = "pending",
            )
        )
        SyncWorker.enqueueImmediate(context)
        // Fire immediate in-process push/pull so connected devices reflect changes instantaneously
        quickSyncScope.launch {
            syncNow()
        }
    }

    suspend fun ensurePeriod(periodId: String): PeriodEntity {
        db.periodDao().getById(periodId)?.let { return it }
        val meta = CherryCalendar.parsePeriodMeta(periodId)
        val isSurplus = meta.type == "SURPLUS"
        val jpLimit = if (isSurplus) prefs.surplusJpLimit.value else prefs.quarterJpLimit.value
        val keys = if (isSurplus) RatingConstants.SURPLUS_INITIAL_KEYS else RatingConstants.QUARTER_INITIAL_KEYS
        val entity = PeriodEntity(
            periodId = meta.periodId,
            periodType = meta.type,
            startDate = CherryCalendar.formatDate(meta.startDate),
            endDate = CherryCalendar.formatDate(meta.endDate),
            jpLimit = jpLimit,
            initialKeys = keys,
            remainingKeys = keys,
            totalViolations = 0,
            updatedAt = JsonCodecs.nowUtcIso(),
        )
        db.periodDao().upsert(entity)
        return entity
    }

    suspend fun recordAppOpenToday() {
        val today = CherryCalendar.todayLocal()
        val todayStr = CherryCalendar.formatDate(today)
        val (_, currentPid) = CherryCalendar.getPeriodForDay(today)
        ensurePeriod(currentPid)
        ensurePeriod(CherryCalendar.getAdjacentPeriodId(currentPid, +1))
        ratingEngine.getOrInitProfile(todayStr)

        val nowIso = JsonCodecs.nowUtcIso()
        val existing = db.appOpenDao().getByDate(todayStr)
        if (existing == null) {
            db.appOpenDao().upsert(
                AppOpenEntity(
                    dateStr = todayStr,
                    sourcesJson = JsonCodecs.encodeStringList(listOf("android")),
                    firstOpenedAt = nowIso,
                    lastOpenedAt = nowIso,
                )
            )
            enqueueOp(
                entity = "app_open",
                recordId = todayStr,
                action = "create",
                fields = buildJsonObject {
                    put("date_str", JsonPrimitive(todayStr))
                    put("source", JsonPrimitive("android"))
                },
                editedAtIso = nowIso,
            )
        } else {
            val sources = JsonCodecs.decodeStringList(existing.sourcesJson).toMutableList()
            if ("android" !in sources) sources.add("android")
            db.appOpenDao().upsert(
                existing.copy(
                    sourcesJson = JsonCodecs.encodeStringList(sources),
                    lastOpenedAt = nowIso,
                )
            )
        }
        ratingEngine.catchUpSettlements(today)
    }

    // --- Tasks ---

    suspend fun createTask(
        title: String,
        tier: String = "Must Do",
        status: String = "Not started",
        periodId: String? = null,
        scheduledDays: List<Int> = emptyList(),
        description: String = "",
        subtasks: List<SubtaskItem> = emptyList(),
        targetDate: String? = null,
    ): TaskEntity {
        val today = CherryCalendar.todayLocal()
        val resolvedPid = periodId ?: CherryCalendar.getPeriodForDay(today).second
        val meta = CherryCalendar.parsePeriodMeta(resolvedPid)
        ensurePeriod(resolvedPid)

        val cleanDays = if (scheduledDays.isNotEmpty()) {
            scheduledDays.filter { it in 1..meta.totalDays }.distinct().sorted()
        } else {
            listOf(
                if (resolvedPid == CherryCalendar.getPeriodForDay(today).second) {
                    CherryCalendar.getDayNumberInPeriod(today)
                } else {
                    1
                }
            )
        }
        val resolvedTarget = targetDate ?: CherryCalendar.formatDate(
            meta.startDate.plusDays((cleanDays.first() - 1).toLong())
        )
        val nowIso = JsonCodecs.nowUtcIso()
        val taskId = UUID.randomUUID().toString()
        val orderIdx = db.taskDao().nextOrderIndex(resolvedPid)

        val isRoutine = tier.equals("Routine", ignoreCase = true)
        val todayStr = CherryCalendar.formatDate(today)
        val initDailyMap = if (isRoutine && status == "Done") mapOf(todayStr to "Done") else emptyMap()
        val entity = TaskEntity(
            taskId = taskId,
            periodId = resolvedPid,
            periodType = meta.type,
            title = title.trim(),
            description = description.trim(),
            status = if (isRoutine) "Not started" else status,
            tier = tier,
            targetDate = resolvedTarget,
            startDay = cleanDays.firstOrNull(),
            endDay = cleanDays.lastOrNull(),
            scheduledDaysJson = JsonCodecs.encodeIntList(cleanDays),
            subtasksJson = JsonCodecs.encodeSubtasks(subtasks),
            orderIndex = orderIdx,
            dailyStatusesJson = JsonCodecs.encodeStatusMap(initDailyMap),
            completedAt = if (status == "Done") nowIso else null,
            createdAt = nowIso,
            updatedAt = nowIso,
        )
        db.taskDao().upsert(entity)

        if (status == "Done") {
            ratingEngine.applyTaskCompleted(entity, todayStr)
        } else if (isRoutine) {
            ratingEngine.syncDailyRoutineBonus(todayStr)
        }

        enqueueOp(
            entity = "task",
            recordId = taskId,
            action = "create",
            fields = buildJsonObject {
                put("title", JsonPrimitive(entity.title))
                put("description", JsonPrimitive(entity.description))
                put("tier", JsonPrimitive(entity.tier))
                put("status", JsonPrimitive(entity.status))
                put("period_id", JsonPrimitive(entity.periodId))
                put("period_type", JsonPrimitive(entity.periodType))
                put("target_date", JsonPrimitive(entity.targetDate ?: resolvedTarget))
                put("start_day", JsonPrimitive(entity.startDay ?: 1))
                put("end_day", JsonPrimitive(entity.endDay ?: 1))
                put("scheduled_days", JsonCodecs.intListToJsonArray(cleanDays))
                put("subtasks", JsonCodecs.subtasksToJsonArray(subtasks))
                put("order_index", JsonPrimitive(orderIdx))
                if (initDailyMap.isNotEmpty()) {
                    put("daily_statuses", JsonCodecs.statusMapToJsonObject(initDailyMap))
                }
            },
            editedAtIso = nowIso,
        )
        refreshWidgets()
        return entity
    }

    suspend fun canCompleteShouldDo(today: LocalDate = CherryCalendar.todayLocal()): Boolean {
        val (_, pid) = CherryCalendar.getPeriodForDay(today)
        val meta = CherryCalendar.parsePeriodMeta(pid)
        val dayNum = CherryCalendar.getDayNumberInPeriod(today)
        val tasks = db.taskDao().getByPeriod(pid)
        val openMustsToday = tasks.filter { t ->
            t.tier.equals("Must Do", ignoreCase = true) &&
                t.status != "Done" &&
                LocalRatingEngine.isScheduledOnDay(t, dayNum, meta.totalDays)
        }
        return openMustsToday.isEmpty()
    }

    suspend fun setTaskStatus(
        taskId: String,
        newStatus: String,
        targetDateStr: String? = null,
    ): TaskUpdateResult {
        val existing = db.taskDao().getById(taskId) ?: return TaskUpdateResult.Blocked("Task not found")
        val today = CherryCalendar.todayLocal()
        val todayStr = CherryCalendar.formatDate(today)
        val effectiveDate = targetDateStr ?: todayStr
        val isRoutine = existing.tier.equals("Routine", ignoreCase = true)
        val curStatus = LocalRatingEngine.getEffectiveStatus(existing, effectiveDate)

        if (curStatus == newStatus) return TaskUpdateResult.Ok(emittedRatingFeedback = false)

        // Done-lock: prevent farming points by cycling Done -> Not started -> Done
        if (curStatus == "Done" && newStatus != "Done") {
            return TaskUpdateResult.Blocked("Completed tasks stay Done.")
        }

        if (newStatus == "Done") {
            if (isRoutine) {
                if (effectiveDate < todayStr) {
                    return TaskUpdateResult.Blocked("Cannot mark past-day routine Done.")
                }
            } else {
                val days = JsonCodecs.decodeIntList(existing.scheduledDaysJson)
                if (CherryCalendar.isTaskExpired(existing.periodId, days, existing.targetDate, today)) {
                    return TaskUpdateResult.Blocked("Past due — cannot mark Done after final day.")
                }
                if (existing.tier.equals("Should Do", ignoreCase = true) && !canCompleteShouldDo(today)) {
                    return TaskUpdateResult.Blocked("Finish today's Must Do tasks first.")
                }
            }
        }

        val nowIso = JsonCodecs.nowUtcIso()
        var emittedFeedback = false
        if (isRoutine) {
            val nextMap = JsonCodecs.decodeStatusMap(existing.dailyStatusesJson).toMutableMap()
            nextMap[effectiveDate] = newStatus
            val updated = existing.copy(
                dailyStatusesJson = JsonCodecs.encodeStatusMap(nextMap),
                completedAt = if (newStatus == "Done") nowIso else existing.completedAt,
                updatedAt = nowIso,
            )
            db.taskDao().upsert(updated)
            val bonusEvent = ratingEngine.syncDailyRoutineBonus(effectiveDate)
            emittedFeedback = bonusEvent != null && kotlin.math.abs(bonusEvent.delta) > 0.001
            enqueueOp(
                entity = "task",
                recordId = taskId,
                action = "update",
                fields = buildJsonObject {
                    put("daily_statuses", JsonCodecs.statusMapToJsonObject(mapOf(effectiveDate to newStatus)))
                },
                editedAtIso = nowIso,
            )
        } else {
            val updated = existing.copy(
                status = newStatus,
                completedAt = if (newStatus == "Done") nowIso else existing.completedAt,
                updatedAt = nowIso,
            )
            db.taskDao().upsert(updated)

            if (newStatus == "Done") {
                val gainEvent = ratingEngine.applyTaskCompleted(updated, todayStr)
                emittedFeedback = gainEvent != null && kotlin.math.abs(gainEvent.delta) > 0.001
                com.cherry.app.reminders.TaskAlarmStore.removeAndCancel(context, taskId)
            }

            enqueueOp(
                entity = "task",
                recordId = taskId,
                action = "update",
                fields = buildJsonObject {
                    put("status", JsonPrimitive(newStatus))
                },
                editedAtIso = nowIso,
            )
        }
        refreshWidgets()
        return TaskUpdateResult.Ok(emittedRatingFeedback = emittedFeedback)
    }

    suspend fun updateTask(
        taskId: String,
        title: String,
        description: String,
        tier: String,
        periodId: String,
        scheduledDays: List<Int>,
        subtasks: List<SubtaskItem>,
    ): TaskUpdateResult {
        val existing = db.taskDao().getById(taskId) ?: return TaskUpdateResult.Blocked("Task not found")
        val meta = CherryCalendar.parsePeriodMeta(periodId)
        ensurePeriod(periodId)
        val cleanDays = scheduledDays.filter { it in 1..meta.totalDays }.distinct().sorted()
            .ifEmpty { listOf(1) }
        val targetDate = CherryCalendar.formatDate(meta.startDate.plusDays((cleanDays.first() - 1).toLong()))
        val nowIso = JsonCodecs.nowUtcIso()

        val updated = existing.copy(
            title = title.trim(),
            description = description.trim(),
            tier = tier,
            periodId = periodId,
            periodType = meta.type,
            targetDate = targetDate,
            startDay = cleanDays.first(),
            endDay = cleanDays.last(),
            scheduledDaysJson = JsonCodecs.encodeIntList(cleanDays),
            subtasksJson = JsonCodecs.encodeSubtasks(subtasks),
            updatedAt = nowIso,
        )
        db.taskDao().upsert(updated)

        if (existing.tier.equals("Routine", ignoreCase = true) || tier.equals("Routine", ignoreCase = true)) {
            ratingEngine.syncDailyRoutineBonus(CherryCalendar.formatDate(CherryCalendar.todayLocal()))
        }

        enqueueOp(
            entity = "task",
            recordId = taskId,
            action = "update",
            fields = buildJsonObject {
                put("title", JsonPrimitive(updated.title))
                put("description", JsonPrimitive(updated.description))
                put("tier", JsonPrimitive(updated.tier))
                put("period_id", JsonPrimitive(updated.periodId))
                put("period_type", JsonPrimitive(updated.periodType))
                put("target_date", JsonPrimitive(targetDate))
                put("start_day", JsonPrimitive(cleanDays.first()))
                put("end_day", JsonPrimitive(cleanDays.last()))
                put("scheduled_days", JsonCodecs.intListToJsonArray(cleanDays))
                put("subtasks", JsonCodecs.subtasksToJsonArray(subtasks))
            },
            editedAtIso = nowIso,
        )
        refreshWidgets()
        return TaskUpdateResult.Ok()
    }

    suspend fun toggleSubtask(taskId: String, subtaskId: String) {
        val existing = db.taskDao().getById(taskId) ?: return
        val items = JsonCodecs.decodeSubtasks(existing.subtasksJson).map { st ->
            if (st.subtask_id == subtaskId) st.copy(is_completed = !st.is_completed) else st
        }
        val nowIso = JsonCodecs.nowUtcIso()
        db.taskDao().upsert(existing.copy(subtasksJson = JsonCodecs.encodeSubtasks(items), updatedAt = nowIso))
        enqueueOp(
            entity = "task",
            recordId = taskId,
            action = "update",
            fields = buildJsonObject {
                put("subtasks", JsonCodecs.subtasksToJsonArray(items))
            },
            editedAtIso = nowIso,
        )
    }

    suspend fun reorderTasks(orderedIds: List<String>) {
        val nowIso = JsonCodecs.nowUtcIso()
        orderedIds.forEachIndexed { idx, id ->
            db.taskDao().updateOrder(id, idx, nowIso)
            enqueueOp(
                entity = "task",
                recordId = id,
                action = "update",
                fields = buildJsonObject { put("order_index", JsonPrimitive(idx)) },
                editedAtIso = nowIso,
            )
        }
        refreshWidgets()
    }

    suspend fun deleteTask(taskId: String) {
        val existing = db.taskDao().getById(taskId)
        val nowIso = JsonCodecs.nowUtcIso()
        db.taskDao().softDelete(taskId, nowIso, nowIso)
        com.cherry.app.reminders.TaskAlarmStore.removeAndCancel(context, taskId)
        if (existing?.tier?.equals("Routine", ignoreCase = true) == true) {
            ratingEngine.syncDailyRoutineBonus(CherryCalendar.formatDate(CherryCalendar.todayLocal()))
        }
        enqueueOp(
            entity = "task",
            recordId = taskId,
            action = "delete",
            fields = JsonObject(emptyMap()),
            editedAtIso = nowIso,
        )
        refreshWidgets()
    }

    // --- Junk Points & Violations ---

    suspend fun logJunkPoints(
        foodItem: String,
        baseScore: Double,
        extra: Double,
        servings: Double,
        notes: String = "",
        dateStr: String = CherryCalendar.formatDate(CherryCalendar.todayLocal()),
    ): JpEntryEntity {
        val d = CherryCalendar.parseDate(dateStr)
        val (_, periodId) = CherryCalendar.getPeriodForDay(d)
        val period = ensurePeriod(periodId)
        val jpValue = RatingConstants.round2((baseScore + extra) * servings)
        val priorSum = db.jpDao().sumByPeriod(periodId)
        val exceeds = (priorSum + jpValue) > period.jpLimit
        val nowIso = JsonCodecs.nowUtcIso()
        val entryId = UUID.randomUUID().toString()

        val entry = JpEntryEntity(
            entryId = entryId,
            periodId = periodId,
            dateStr = dateStr,
            foodItem = foodItem.trim(),
            baseScore = baseScore,
            modifiers = extra,
            servings = servings,
            jpValue = jpValue,
            notes = notes.trim(),
            exceededLimit = exceeds,
            timestamp = nowIso,
            updatedAt = nowIso,
        )
        db.jpDao().upsert(entry)

        enqueueOp(
            entity = "jp_entry",
            recordId = entryId,
            action = "create",
            fields = buildJsonObject {
                put("date_str", JsonPrimitive(dateStr))
                put("period_id", JsonPrimitive(periodId))
                put("food_item", JsonPrimitive(entry.foodItem))
                put("base_score", JsonPrimitive(baseScore))
                put("modifiers", JsonPrimitive(extra))
                put("servings", JsonPrimitive(servings))
                put("jp_value", JsonPrimitive(jpValue))
                put("notes", JsonPrimitive(entry.notes))
            },
            editedAtIso = nowIso,
        )

        if (exceeds) {
            recordViolationLocalEffectOnly(
                ruleId = "junk_point_limit",
                ruleName = "Stay Within JP Limit",
                evidence = "${entry.foodItem} (+$jpValue JP) → ${RatingConstants.round2(priorSum + jpValue)} / ${period.jpLimit} JP",
                source = "jp_overage",
                jpEntryId = entryId,
                dateStr = dateStr,
                periodId = periodId,
            )
        }
        refreshWidgets()
        return entry
    }

    private suspend fun recordViolationLocalEffectOnly(
        ruleId: String,
        ruleName: String,
        evidence: String,
        source: String,
        jpEntryId: String?,
        dateStr: String,
        periodId: String,
    ): ViolationEntity {
        val period = ensurePeriod(periodId)
        val vId = UUID.randomUUID().toString()
        val nowIso = JsonCodecs.nowUtcIso()
        val qkSpent: Int
        val ratingPenalty: Double
        if (period.remainingKeys > 0) {
            qkSpent = 1
            ratingPenalty = 0.0
            db.periodDao().updateKeysAndViolations(
                periodId = periodId,
                remainingKeys = period.remainingKeys - 1,
                totalViolations = period.totalViolations + 1,
                updatedAt = nowIso,
            )
        } else {
            qkSpent = 0
            db.periodDao().updateKeysAndViolations(
                periodId = periodId,
                remainingKeys = 0,
                totalViolations = period.totalViolations + 1,
                updatedAt = nowIso,
            )
            val ev = ratingEngine.applyViolationNoQkPenalty(
                violationId = vId,
                dateStr = dateStr,
                periodId = periodId,
                reason = ruleName,
                isJpOverage = source == "jp_overage",
            )
            ratingPenalty = kotlin.math.abs(ev.delta)
        }

        val v = ViolationEntity(
            violationId = vId,
            periodId = periodId,
            dateStr = dateStr,
            ruleId = ruleId,
            ruleName = ruleName,
            evidence = evidence,
            source = source,
            jpEntryId = jpEntryId,
            qkSpent = qkSpent,
            ratingPenalty = ratingPenalty,
            timestamp = nowIso,
            updatedAt = nowIso,
        )
        db.violationDao().upsert(v)
        return v
    }

    suspend fun logViolation(
        ruleId: String,
        ruleName: String,
        notes: String = "",
        dateStr: String = CherryCalendar.formatDate(CherryCalendar.todayLocal()),
    ): ViolationEntity {
        val d = CherryCalendar.parseDate(dateStr)
        val (_, periodId) = CherryCalendar.getPeriodForDay(d)
        val v = recordViolationLocalEffectOnly(
            ruleId = ruleId,
            ruleName = ruleName,
            evidence = notes.trim().ifEmpty { ruleName },
            source = "manual",
            jpEntryId = null,
            dateStr = dateStr,
            periodId = periodId,
        )
        enqueueOp(
            entity = "violation",
            recordId = v.violationId,
            action = "create",
            fields = buildJsonObject {
                put("rule_id", JsonPrimitive(ruleId))
                put("rule_name", JsonPrimitive(ruleName))
                put("date_str", JsonPrimitive(dateStr))
                put("period_id", JsonPrimitive(periodId))
                put("evidence", JsonPrimitive(v.evidence))
                put("notes", JsonPrimitive(notes.trim()))
                put("source", JsonPrimitive("manual"))
            },
            editedAtIso = v.timestamp,
        )
        refreshWidgets()
        return v
    }

    // --- Rules ---

    suspend fun createRule(name: String, description: String = ""): RuleEntity {
        val id = UUID.randomUUID().toString()
        val nowIso = JsonCodecs.nowUtcIso()
        val rule = RuleEntity(
            ruleId = id,
            name = name.trim(),
            description = description.trim(),
            isActive = true,
            updatedAt = nowIso,
        )
        db.ruleDao().upsert(rule)
        enqueueOp(
            entity = "rule",
            recordId = id,
            action = "create",
            fields = buildJsonObject {
                put("name", JsonPrimitive(rule.name))
                put("description", JsonPrimitive(rule.description))
                put("is_active", JsonPrimitive(true))
            },
            editedAtIso = nowIso,
        )
        return rule
    }

    suspend fun deleteRule(ruleId: String) {
        val nowIso = JsonCodecs.nowUtcIso()
        db.ruleDao().softDelete(ruleId, nowIso, nowIso)
        enqueueOp(
            entity = "rule",
            recordId = ruleId,
            action = "delete",
            fields = JsonObject(emptyMap()),
            editedAtIso = nowIso,
        )
    }

    // --- Period Notes / Insights / Summary ---

    suspend fun savePeriodBoard(
        periodId: String,
        noticeItems: List<NoteItem>,
        insightItems: List<NoteItem>,
        summaryNotes: String,
    ) {
        val current = ensurePeriod(periodId)
        val nowIso = JsonCodecs.nowUtcIso()
        db.periodDao().upsert(
            current.copy(
                noticeItemsJson = JsonCodecs.encodeNoteItems(noticeItems),
                insightItemsJson = JsonCodecs.encodeNoteItems(insightItems),
                summaryNotes = summaryNotes,
                updatedAt = nowIso,
            )
        )
        enqueueOp(
            entity = "period_notes",
            recordId = periodId,
            action = "update",
            fields = buildJsonObject {
                put("notice_items", JsonCodecs.noteItemsToJsonArray(noticeItems))
                put("insight_items", JsonCodecs.noteItemsToJsonArray(insightItems))
                put("summary_notes", JsonPrimitive(summaryNotes))
            },
            editedAtIso = nowIso,
        )
    }

    // --- Settings ---

    suspend fun updateJpLimits(quarterLimit: Double, surplusLimit: Double) {
        prefs.setJpLimits(quarterLimit, surplusLimit)
        enqueueOp(
            entity = "settings",
            recordId = "default",
            action = "update",
            fields = buildJsonObject {
                put("quarter_jp_limit", JsonPrimitive(quarterLimit))
                put("surplus_jp_limit", JsonPrimitive(surplusLimit))
            },
        )
    }

    // --- Phone-Only Reminders (ZERO sync!) ---

    suspend fun createReminderFromInput(rawInput: String, overrideTriggerMs: Long? = null): ReminderEntity {
        val parsed = ReminderParser.parse(rawInput)
        val triggerMs = overrideTriggerMs ?: parsed.triggerAtMs ?: defaultFallbackReminderMs()
        val now = System.currentTimeMillis()
        val entity = ReminderEntity(
            reminderId = UUID.randomUUID().toString(),
            title = parsed.cleanTitle.ifBlank { rawInput.trim() },
            rawInput = rawInput.trim(),
            matchedPhrase = if (overrideTriggerMs == null) parsed.matchedPhrase else null,
            triggerAtMs = triggerMs,
            hasExplicitTime = parsed.hasExplicitTime || overrideTriggerMs != null,
            isCompleted = false,
            createdAtMs = now,
            updatedAtMs = now,
        )
        db.reminderDao().upsert(entity)
        ReminderScheduler.schedule(context, entity)
        return entity
    }

    suspend fun setReminderCompleted(reminderId: String, completed: Boolean) {
        val now = System.currentTimeMillis()
        db.reminderDao().setCompleted(reminderId, completed, now)
        if (completed) {
            ReminderScheduler.cancel(context, reminderId)
        } else {
            db.reminderDao().getById(reminderId)?.let { ReminderScheduler.schedule(context, it) }
        }
    }

    suspend fun snoozeReminder(reminderId: String, minutes: Long) {
        val existing = db.reminderDao().getById(reminderId) ?: return
        val now = System.currentTimeMillis()
        val nextMs = now + minutes * 60_000L
        db.reminderDao().snooze(reminderId, nextMs, existing.triggerAtMs, now)
        ReminderScheduler.schedule(context, existing.copy(triggerAtMs = nextMs))
    }

    suspend fun deleteReminder(reminderId: String) {
        ReminderScheduler.cancel(context, reminderId)
        db.reminderDao().deleteById(reminderId)
    }

    /**
     * Reminders are temporary and scoped to the current Quarter/Surplus Period.
     * Any reminder scheduled before the current period's start (00:00 local time)
     * is canceled and deleted automatically when the period changes.
     */
    suspend fun purgeExpiredPeriodReminders(today: LocalDate = CherryCalendar.todayLocal()) {
        val (_, currentPid) = CherryCalendar.getPeriodForDay(today)
        val meta = CherryCalendar.parsePeriodMeta(currentPid)
        val cutoffMs = meta.startDate.atStartOfDay(CherryCalendar.ZONE).toInstant().toEpochMilli()
        val stale = db.reminderDao().getBefore(cutoffMs)
        stale.forEach { ReminderScheduler.cancel(context, it.reminderId) }
        if (stale.isNotEmpty()) {
            db.reminderDao().deleteBefore(cutoffMs)
        }
    }

    private fun defaultFallbackReminderMs(): Long {
        val zdt = java.time.ZonedDateTime.now(ReminderParser.ZONE).plusHours(1)
        val roundedMin = if (zdt.minute == 0) 0 else if (zdt.minute <= 30) 30 else 60
        val next = zdt.withMinute(0).withSecond(0).withNano(0).plusMinutes(roundedMin.toLong())
        return next.toInstant().toEpochMilli()
    }

    // --- Morning Settlement ---

    suspend fun acknowledgeMorningSettlement() {
        db.ratingEventDao().acknowledgeAllSettlement(JsonCodecs.nowUtcIso())
    }

    // --- Sync Protocol ---

    suspend fun syncNow(): Boolean = syncMutex.withLock {
        val baseUrl = prefs.serverUrl.value
        val pending = db.outboxDao().getPending()
        var out = syncClient.pushAndPull(baseUrl, prefs.clientId, pending, includeSnapshot = true)
        if (out is SyncOutcome.Offline) {
            // Brief retry for fresh Tailscale tunnel handshake before marking disconnected
            delay(700L)
            out = syncClient.pushAndPull(baseUrl, prefs.clientId, pending, includeSnapshot = true)
        }
        return when (out) {
            is SyncOutcome.Offline -> {
                prefs.setSyncState(connected = false, status = out.reason)
                false
            }
            is SyncOutcome.Success -> {
                val resp = out.response
                val acked = mutableListOf<String>()
                resp.results.forEach { r ->
                    when (r.status) {
                        "applied", "duplicate" -> acked.add(r.opId)
                        "rejected" -> db.outboxDao().markRejected(r.opId, r.reason)
                    }
                }
                if (acked.isNotEmpty()) {
                    db.outboxDao().deleteByIds(acked)
                }
                resp.snapshot?.let { applySnapshot(it) }
                val syncedIso = JsonCodecs.nowUtcIso()
                val label = if (acked.isNotEmpty()) "Synced ${acked.size} change(s)" else "Up to date"
                prefs.setSyncState(connected = true, status = label, syncedAtIso = syncedIso)
                refreshWidgets()
                true
            }
        }
    }

    private suspend fun applySnapshot(snapshot: JsonObject) {
        // 1. Settings
        (snapshot["settings"] as? JsonObject)?.let { s ->
            val qLim = s.dbl("quarter_jp_limit") ?: prefs.quarterJpLimit.value
            val sLim = s.dbl("surplus_jp_limit") ?: prefs.surplusJpLimit.value
            prefs.setJpLimits(qLim, sLim)
        }

        // 2. Periods
        (snapshot["periods"] as? JsonArray)?.forEach { el ->
            val obj = el as? JsonObject ?: return@forEach
            val pid = obj.str("period_id") ?: obj.str("quarter_id") ?: obj.str("surplus_id") ?: return@forEach
            val meta = CherryCalendar.parsePeriodMeta(pid)
            val existing = db.periodDao().getById(pid)
            db.periodDao().upsert(
                PeriodEntity(
                    periodId = pid,
                    periodType = meta.type,
                    startDate = obj.str("start_date") ?: CherryCalendar.formatDate(meta.startDate),
                    endDate = obj.str("end_date") ?: CherryCalendar.formatDate(meta.endDate),
                    jpLimit = obj.dbl("jp_limit") ?: existing?.jpLimit ?: 50.0,
                    initialKeys = obj.intVal("initial_keys") ?: existing?.initialKeys ?: 3,
                    remainingKeys = obj.intVal("remaining_keys") ?: existing?.remainingKeys ?: 3,
                    totalViolations = obj.intVal("violations_count") ?: obj.intVal("total_violations") ?: existing?.totalViolations ?: 0,
                    notes = obj.str("notes") ?: "",
                    summaryNotes = obj.str("summary_notes") ?: "",
                    noticeItemsJson = JsonCodecs.encodeNoteItems(JsonCodecs.parseNoteItemsElement(obj["notice_items"])),
                    insightItemsJson = JsonCodecs.encodeNoteItems(JsonCodecs.parseNoteItemsElement(obj["insight_items"])),
                    startRating = obj.dbl("start_rating") ?: existing?.startRating,
                    endRating = obj.dbl("end_rating") ?: existing?.endRating,
                    endPercent = obj.dbl("end_percent") ?: existing?.endPercent,
                    endTier = obj.str("end_tier") ?: existing?.endTier,
                    updatedAt = JsonCodecs.nowUtcIso(),
                )
            )
        }

        // 3. Tasks
        val taskEntities = (snapshot["tasks"] as? JsonArray)?.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val id = obj.str("task_id") ?: return@mapNotNull null
            val pid = obj.str("period_id") ?: obj.str("quarter_id") ?: return@mapNotNull null
            val days = JsonCodecs.parseIntListElement(obj["scheduled_days"])
            val subtasks = JsonCodecs.parseSubtasksElement(obj["subtasks"])
            TaskEntity(
                taskId = id,
                periodId = pid,
                periodType = obj.str("period_type") ?: CherryCalendar.parsePeriodMeta(pid).type,
                title = obj.str("title").orEmpty(),
                description = obj.str("description").orEmpty(),
                status = obj.str("status") ?: "Not started",
                tier = obj.str("tier") ?: "Must Do",
                priority = obj.str("priority"),
                targetDate = obj.str("target_date"),
                deadline = obj.str("deadline"),
                estimatedMinutes = obj.intVal("estimated_minutes") ?: 30,
                actualMinutes = obj.intVal("actual_minutes") ?: 0,
                startDay = obj.intVal("start_day"),
                endDay = obj.intVal("end_day"),
                scheduledDaysJson = JsonCodecs.encodeIntList(days),
                subtasksJson = JsonCodecs.encodeSubtasks(subtasks),
                orderIndex = obj.intVal("order_index") ?: 0,
                settledMissedOn = obj.str("settled_missed_on"),
                dailyStatusesJson = JsonCodecs.encodeStatusMap(JsonCodecs.parseStatusMapElement(obj["daily_statuses"])),
                completedAt = obj.str("completed_at"),
                sourceRoutineId = obj.str("source_routine_id"),
                routineCarryStatus = obj.str("routine_carry_status"),
                deletedAt = obj.str("deleted_at"),
                createdAt = obj.str("created_at").orEmpty(),
                updatedAt = obj.str("updated_at").orEmpty(),
            )
        }
        if (taskEntities != null) {
            // Preserve any pending local task creates not yet synced
            val pendingCreates = db.outboxDao().getPending()
                .filter { it.entity == "task" && it.action == "create" }
                .mapNotNull { db.taskDao().getById(it.recordId) }
                .filter { local -> taskEntities.none { it.taskId == local.taskId } }
            db.taskDao().clearAll()
            db.taskDao().upsertAll(taskEntities + pendingCreates)
        }

        // 4. JP entries
        (snapshot["jp_entries"] as? JsonArray)?.let { arr ->
            val list = arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = obj.str("entry_id") ?: return@mapNotNull null
                JpEntryEntity(
                    entryId = id,
                    periodId = obj.str("period_id") ?: return@mapNotNull null,
                    dateStr = obj.str("date_str").orEmpty(),
                    foodItem = obj.str("food_item").orEmpty(),
                    baseScore = obj.dbl("base_score"),
                    modifiers = obj.dbl("modifiers"),
                    servings = obj.dbl("servings"),
                    jpValue = obj.dbl("jp_value") ?: 0.0,
                    notes = obj.str("notes").orEmpty(),
                    exceededLimit = obj.boolVal("exceeded_limit") ?: false,
                    deletedAt = obj.str("deleted_at"),
                    timestamp = obj.str("timestamp").orEmpty(),
                    updatedAt = obj.str("updated_at").orEmpty(),
                )
            }
            // Preserve any pending local JP creates not yet synced
            val pendingJpIds = db.outboxDao().getPending()
                .filter { it.entity == "jp_entry" && it.action == "create" }
                .map { it.recordId }
                .toSet()
            val pendingJp = if (pendingJpIds.isEmpty()) {
                emptyList()
            } else {
                db.jpDao().getByPeriod(
                    CherryCalendar.getPeriodForDay(CherryCalendar.todayLocal()).second
                ).filter { it.entryId in pendingJpIds && list.none { s -> s.entryId == it.entryId } }
            }
            db.jpDao().clearAll()
            db.jpDao().upsertAll(list + pendingJp)
        }

        // 5. Violations
        (snapshot["violations"] as? JsonArray)?.let { arr ->
            val list = arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = obj.str("violation_id") ?: return@mapNotNull null
                ViolationEntity(
                    violationId = id,
                    periodId = obj.str("period_id") ?: return@mapNotNull null,
                    dateStr = obj.str("date_str").orEmpty(),
                    ruleId = obj.str("rule_id").orEmpty(),
                    ruleName = obj.str("rule_name").orEmpty(),
                    evidence = obj.str("evidence").orEmpty(),
                    notes = obj.str("notes").orEmpty(),
                    source = obj.str("source") ?: "manual",
                    jpEntryId = obj.str("jp_entry_id"),
                    qkSpent = obj.intVal("qk_spent") ?: 0,
                    ratingPenalty = obj.dbl("rating_penalty") ?: 0.0,
                    deletedAt = obj.str("deleted_at"),
                    timestamp = obj.str("timestamp").orEmpty(),
                    updatedAt = obj.str("updated_at").orEmpty(),
                )
            }
            // Preserve any pending local violation creates not yet synced
            val pendingViolIds = db.outboxDao().getPending()
                .filter { it.entity == "violation" && it.action == "create" }
                .map { it.recordId }
                .toSet()
            val pendingViol = if (pendingViolIds.isEmpty()) {
                emptyList()
            } else {
                db.violationDao().getByPeriod(
                    CherryCalendar.getPeriodForDay(CherryCalendar.todayLocal()).second
                ).filter { it.violationId in pendingViolIds && list.none { s -> s.violationId == it.violationId } }
            }
            db.violationDao().clearAll()
            db.violationDao().upsertAll(list + pendingViol)
        }

        // 6. Rules
        (snapshot["rules"] as? JsonArray)?.let { arr ->
            val list = arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = obj.str("rule_id") ?: return@mapNotNull null
                RuleEntity(
                    ruleId = id,
                    name = obj.str("name").orEmpty(),
                    description = obj.str("description").orEmpty(),
                    isActive = obj.boolVal("is_active") ?: true,
                    deletedAt = obj.str("deleted_at"),
                    updatedAt = obj.str("updated_at").orEmpty(),
                )
            }
            val pendingRules = db.outboxDao().getPending()
                .filter { it.entity == "rule" && it.action == "create" }
                .mapNotNull { db.ruleDao().getById(it.recordId) }
                .filter { local -> list.none { it.ruleId == local.ruleId } }
            db.ruleDao().clearAll()
            db.ruleDao().upsertAll(list + pendingRules)
        }

        // 7. Profile
        (snapshot["profile"] as? JsonObject)?.let { p ->
            val curR = p.dbl("current_rating") ?: RatingConstants.INITIAL_RATING
            val sMax = p.dbl("scale_max") ?: RatingConstants.SCALE_MAX
            val peakR = p.dbl("peak_rating") ?: curR
            db.profileDao().upsert(
                ProfileEntity(
                    profileId = "default",
                    currentRating = curR,
                    currentTier = p.str("current_tier") ?: Tier.forRating(curR, sMax).label,
                    currentPercent = p.dbl("current_percent") ?: RatingConstants.computePercent(curR, sMax),
                    scaleMin = p.dbl("scale_min") ?: 0.0,
                    scaleMax = sMax,
                    peakRating = peakR,
                    peakPercent = p.dbl("peak_percent") ?: RatingConstants.computePercent(peakR, sMax),
                    peakTier = p.str("peak_tier") ?: Tier.forRating(peakR, sMax).label,
                    ratingEpochDate = p.str("rating_epoch_date"),
                    lastSettledDate = p.str("last_settled_date"),
                    activeRoutineMissStreak = p.intVal("active_routine_miss_streak") ?: 0,
                    updatedAt = JsonCodecs.nowUtcIso(),
                )
            )
        }

        // 8. Morning settlement events + synced heatmap history (events & snapshots)
        (snapshot["morning_settlement"] as? JsonObject)?.let { ms ->
            val events = (ms["events"] as? JsonArray)?.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = obj.str("event_id") ?: return@mapNotNull null
                RatingEventEntity(
                    eventId = id,
                    dateStr = obj.str("date_str").orEmpty(),
                    periodId = obj.str("period_id").orEmpty(),
                    seasonId = obj.str("season_id").orEmpty(),
                    eventType = obj.str("event_type").orEmpty(),
                    delta = obj.dbl("delta") ?: 0.0,
                    percentDelta = obj.dbl("percent_delta") ?: 0.0,
                    ratingBefore = obj.dbl("rating_before") ?: 0.0,
                    ratingAfter = obj.dbl("rating_after") ?: 0.0,
                    tierBefore = obj.str("tier_before").orEmpty(),
                    tierAfter = obj.str("tier_after").orEmpty(),
                    sourceId = obj.str("source_id"),
                    description = obj.str("description").orEmpty(),
                    isOvernightSettlement = true,
                    acknowledgedAt = obj.str("acknowledged_at"),
                    createdAt = obj.str("created_at").orEmpty(),
                )
            } ?: emptyList()
            if (events.isNotEmpty()) db.ratingEventDao().upsertAll(events)
        }

        (snapshot["rating_events"] as? JsonArray)?.let { arr ->
            val events = arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = obj.str("event_id") ?: return@mapNotNull null
                RatingEventEntity(
                    eventId = id,
                    dateStr = obj.str("date_str").orEmpty(),
                    periodId = obj.str("period_id").orEmpty(),
                    seasonId = obj.str("season_id").orEmpty(),
                    eventType = obj.str("event_type").orEmpty(),
                    delta = obj.dbl("delta") ?: 0.0,
                    percentDelta = obj.dbl("percent_delta") ?: 0.0,
                    ratingBefore = obj.dbl("rating_before") ?: 0.0,
                    ratingAfter = obj.dbl("rating_after") ?: 0.0,
                    tierBefore = obj.str("tier_before").orEmpty(),
                    tierAfter = obj.str("tier_after").orEmpty(),
                    sourceId = obj.str("source_id"),
                    description = obj.str("description").orEmpty(),
                    isOvernightSettlement = obj.boolVal("is_overnight_settlement") ?: false,
                    acknowledgedAt = obj.str("acknowledged_at"),
                    createdAt = obj.str("created_at").orEmpty(),
                )
            }
            if (events.isNotEmpty()) db.ratingEventDao().upsertAll(events)
        }

        (snapshot["daily_snapshots"] as? JsonArray)?.let { arr ->
            arr.forEach { el ->
                val obj = el as? JsonObject ?: return@forEach
                val ds = obj.str("date_str") ?: return@forEach
                db.dailySnapshotDao().upsert(
                    DailySnapshotEntity(
                        dateStr = ds,
                        periodId = obj.str("period_id").orEmpty(),
                        seasonId = obj.str("season_id").orEmpty(),
                        startRating = obj.dbl("start_rating") ?: 0.0,
                        endRating = obj.dbl("end_rating") ?: 0.0,
                        endPercent = obj.dbl("end_percent") ?: 0.0,
                        endTier = obj.str("end_tier").orEmpty(),
                        scaleMax = obj.dbl("scale_max") ?: RatingConstants.SCALE_MAX,
                        appOpened = obj.boolVal("app_opened") ?: false,
                        isBadDay = obj.boolVal("is_bad_day") ?: false,
                        eventsCount = obj.intVal("events_count") ?: 0,
                    )
                )
            }
        }

        // 9. App opens
        (snapshot["app_opens"] as? JsonArray)?.let { arr ->
            val list = arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val d = obj.str("date_str") ?: return@mapNotNull null
                val sources = (obj["sources"] as? JsonArray)?.mapNotNull {
                    runCatching { it.toString().trim('"') }.getOrNull()
                } ?: listOf("web")
                AppOpenEntity(
                    dateStr = d,
                    sourcesJson = JsonCodecs.encodeStringList(sources),
                    firstOpenedAt = obj.str("first_opened_at").orEmpty(),
                    lastOpenedAt = obj.str("last_opened_at").orEmpty(),
                )
            }
            if (list.isNotEmpty()) db.appOpenDao().upsertAll(list)
        }
    }
}
