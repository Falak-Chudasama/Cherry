package com.cherry.app.domain

import com.cherry.app.data.local.CherryDatabase
import com.cherry.app.data.local.DailySnapshotEntity
import com.cherry.app.data.local.JsonCodecs
import com.cherry.app.data.local.ProfileEntity
import com.cherry.app.data.local.RatingEventEntity
import com.cherry.app.data.local.TaskEntity
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.time.LocalDate
import java.util.UUID
import kotlin.math.abs

data class HudFeedbackEvent(
    val id: String = UUID.randomUUID().toString(),
    val isGain: Boolean,
    val displayTier: Tier,
    val delta: Double,
    val label: String? = null,
    val tierChangeFrom: Tier? = null,
    val tierChangeTo: Tier? = null,
) {
    val isTierChange: Boolean
        get() = tierChangeFrom != null && tierChangeTo != null && tierChangeFrom != tierChangeTo
    val isPromotion: Boolean
        get() = isTierChange && tierChangeTo!!.rank > tierChangeFrom!!.rank
    val becamePsychoFromViolent: Boolean
        get() = tierChangeFrom == Tier.VIOLENT && tierChangeTo == Tier.PSYCHO
}

/**
 * Deterministic offline mirror of server/app/services/rating_service.py.
 * Keeps the phone's rating, tier, streak, daily snapshots, and morning settlement
 * live even when completely disconnected from the laptop.
 */
class LocalRatingEngine(private val db: CherryDatabase) {
    private val _hudEvents = MutableSharedFlow<HudFeedbackEvent>(extraBufferCapacity = 32)
    val hudEvents: SharedFlow<HudFeedbackEvent> = _hudEvents.asSharedFlow()

    fun emitPreview(event: HudFeedbackEvent) {
        _hudEvents.tryEmit(event)
    }

    /** Emit a special in-app tier change notification when a sync update moves tiers. */
    fun emitTierChangeIfNeeded(fromTier: Tier, toTier: Tier, delta: Double) {
        if (fromTier == toTier) return
        val isPromo = toTier.rank > fromTier.rank
        _hudEvents.tryEmit(
            HudFeedbackEvent(
                isGain = isPromo,
                displayTier = toTier,
                delta = RatingConstants.round2(delta),
                label = Tier.transitionCopy(fromTier, toTier),
                tierChangeFrom = fromTier,
                tierChangeTo = toTier,
            )
        )
    }

    suspend fun getOrInitProfile(epochDate: String? = null): ProfileEntity {
        db.profileDao().getProfile()?.let { return it }
        val todayStr = epochDate ?: CherryCalendar.formatDate(CherryCalendar.todayLocal())
        val initial = RatingConstants.INITIAL_RATING
        val tier = Tier.forRating(initial, RatingConstants.SCALE_MAX)
        val pct = RatingConstants.computePercent(initial, RatingConstants.SCALE_MAX)
        val profile = ProfileEntity(
            profileId = "default",
            currentRating = initial,
            currentTier = tier.label,
            currentPercent = pct,
            scaleMin = RatingConstants.SCALE_MIN,
            scaleMax = RatingConstants.SCALE_MAX,
            peakRating = initial,
            peakPercent = pct,
            peakTier = tier.label,
            ratingEpochDate = todayStr,
            lastSettledDate = null,
            activeRoutineMissStreak = 0,
            updatedAt = JsonCodecs.nowUtcIso(),
        )
        db.profileDao().upsert(profile)
        return profile
    }

    private suspend fun applyDelta(
        dateStr: String,
        periodId: String,
        seasonId: String,
        eventType: String,
        rawDelta: Double,
        description: String,
        sourceId: String? = null,
        isOvernight: Boolean = false,
        overrideRating: Double? = null,
        emitHud: Boolean = true,
    ): RatingEventEntity {
        val profile = getOrInitProfile(dateStr)
        val scaleMin = profile.scaleMin
        val scaleMax = profile.scaleMax
        val ratingBefore = profile.currentRating
        val tierBefore = Tier.forRating(ratingBefore, scaleMax)

        val target = overrideRating ?: (ratingBefore + rawDelta)
        val ratingAfter = RatingConstants.clamp(target, scaleMin, scaleMax)
        val actualDelta = RatingConstants.round2(ratingAfter - ratingBefore)
        val pctDelta = if (scaleMax > 0) RatingConstants.round2((actualDelta / scaleMax) * 100.0) else 0.0
        val tierAfter = Tier.forRating(ratingAfter, scaleMax)
        val pctAfter = RatingConstants.computePercent(ratingAfter, scaleMax)

        val event = RatingEventEntity(
            eventId = UUID.randomUUID().toString(),
            dateStr = dateStr,
            periodId = periodId,
            seasonId = seasonId,
            eventType = eventType,
            delta = actualDelta,
            percentDelta = pctDelta,
            ratingBefore = ratingBefore,
            ratingAfter = ratingAfter,
            tierBefore = tierBefore.label,
            tierAfter = tierAfter.label,
            sourceId = sourceId,
            description = description,
            isOvernightSettlement = isOvernight,
            createdAt = JsonCodecs.nowUtcIso(),
        )
        db.ratingEventDao().upsert(event)

        val peakRating = maxOf(profile.peakRating, ratingAfter)
        val peakPct = maxOf(profile.peakPercent, pctAfter)
        val peakTier = Tier.forRating(peakRating, scaleMax).label

        db.profileDao().upsert(
            profile.copy(
                currentRating = ratingAfter,
                currentTier = tierAfter.label,
                currentPercent = pctAfter,
                peakRating = peakRating,
                peakPercent = peakPct,
                peakTier = peakTier,
                updatedAt = JsonCodecs.nowUtcIso(),
            )
        )

        if (emitHud && !isOvernight && abs(actualDelta) > 0.001) {
            val isGain = actualDelta > 0
            val changedTier = tierBefore != tierAfter
            val displayTier = when {
                changedTier -> tierAfter
                isGain -> Tier.PROFESSIONAL
                tierBefore == Tier.PROFESSIONAL -> Tier.HARDENED
                tierBefore == Tier.HARDENED -> Tier.VIOLENT
                else -> Tier.PSYCHO
            }
            _hudEvents.tryEmit(
                HudFeedbackEvent(
                    isGain = isGain,
                    displayTier = displayTier,
                    delta = actualDelta,
                    label = if (changedTier) Tier.transitionCopy(tierBefore, tierAfter) else null,
                    tierChangeFrom = if (changedTier) tierBefore else null,
                    tierChangeTo = if (changedTier) tierAfter else null,
                )
            )
        }
        return event
    }

    suspend fun applyTaskCompleted(task: TaskEntity, dateStr: String): RatingEventEntity? {
        val tierLower = task.tier.lowercase()
        if (tierLower.contains("routine")) {
            return syncDailyRoutineBonus(dateStr, isOvernight = false)
        }
        val d = CherryCalendar.parseDate(dateStr)
        val seasonId = CherryCalendar.getSeasonForDay(d)
        val profile = getOrInitProfile(dateStr)
        val curTier = Tier.forRating(profile.currentRating, profile.scaleMax)
        val gain = if (tierLower.contains("must")) {
            RatingConstants.round2((RatingConstants.MUST_DONE[curTier] ?: 0.006) * profile.scaleMax)
        } else {
            RatingConstants.round2((RatingConstants.SHOULD_DONE[curTier] ?: 0.0085) * profile.scaleMax)
        }
        val label = if (tierLower.contains("must")) "Must Do" else "Should Do"
        return applyDelta(
            dateStr = dateStr,
            periodId = task.periodId,
            seasonId = seasonId,
            eventType = "task_done",
            rawDelta = gain,
            description = "Completed $label: ${task.title}",
            sourceId = task.taskId,
            isOvernight = false,
            emitHud = true,
        )
    }

    suspend fun syncDailyRoutineBonus(dateStr: String, isOvernight: Boolean = false): RatingEventEntity? {
        val d = runCatching { CherryCalendar.parseDate(dateStr) }.getOrNull() ?: return null
        val (_, periodId) = CherryCalendar.getPeriodForDay(d)
        val seasonId = CherryCalendar.getSeasonForDay(d)
        val meta = CherryCalendar.parsePeriodMeta(periodId)
        val dayNum = CherryCalendar.getDayNumberInPeriod(d)

        val routines = db.taskDao().getByPeriod(periodId).filter { t ->
            t.tier.equals("Routine", ignoreCase = true) && isScheduledOnDay(t, dayNum, meta.totalDays)
        }
        val total = routines.size
        val done = routines.count { getEffectiveStatus(it, dateStr) == "Done" }
        val allDone = total > 0 && done == total

        val sourceId = "routine_day:$dateStr"
        val lastEv = db.ratingEventDao().getLatestForSourceIn(
            sourceId,
            listOf("routine_all_done", "routine_all_uncomplete"),
        )
        val hasActive = lastEv?.eventType == "routine_all_done"

        val profile = getOrInitProfile(dateStr)
        val curTier = Tier.forRating(profile.currentRating, profile.scaleMax)
        val frac = RatingConstants.ROUTINE_ALL_DONE[curTier] ?: 0.0025
        val bonusAmt = RatingConstants.round2(frac * profile.scaleMax)

        if (allDone && !hasActive) {
            return applyDelta(
                dateStr = dateStr,
                periodId = periodId,
                seasonId = seasonId,
                eventType = "routine_all_done",
                rawDelta = bonusAmt,
                description = "All $total routine task(s) completed (+${stripTrailingZeros(frac * 100)}%)",
                sourceId = sourceId,
                isOvernight = isOvernight,
                emitHud = !isOvernight,
            )
        }
        if (!allDone && hasActive) {
            val revertAmt = if ((lastEv?.delta ?: 0.0) > 0) lastEv!!.delta else bonusAmt
            return applyDelta(
                dateStr = dateStr,
                periodId = periodId,
                seasonId = seasonId,
                eventType = "routine_all_uncomplete",
                rawDelta = -revertAmt,
                description = "Reverted all-routines daily bonus",
                sourceId = sourceId,
                isOvernight = isOvernight,
                emitHud = !isOvernight,
            )
        }
        return null
    }

    suspend fun applyViolationNoQkPenalty(
        violationId: String,
        dateStr: String,
        periodId: String,
        reason: String,
        isJpOverage: Boolean,
    ): RatingEventEntity {
        val d = CherryCalendar.parseDate(dateStr)
        val seasonId = CherryCalendar.getSeasonForDay(d)
        val profile = getOrInitProfile(dateStr)
        val curTier = Tier.forRating(profile.currentRating, profile.scaleMax)
        val penalty = RatingConstants.round2((RatingConstants.QK_ZERO_VIOLATION[curTier] ?: 0.06) * profile.scaleMax)
        return applyDelta(
            dateStr = dateStr,
            periodId = periodId,
            seasonId = seasonId,
            eventType = if (isJpOverage) "jp_overage_no_qk" else "violation_no_qk",
            rawDelta = -penalty,
            description = "0 QK penalty (${curTier.label}: $reason)",
            sourceId = violationId,
            isOvernight = false,
            emitHud = true,
        )
    }

    suspend fun catchUpSettlements(today: LocalDate = CherryCalendar.todayLocal()) {
        val profile = getOrInitProfile(CherryCalendar.formatDate(today))
        val startDate = when {
            !profile.lastSettledDate.isNullOrBlank() ->
                CherryCalendar.parseDate(profile.lastSettledDate).plusDays(1)
            !profile.ratingEpochDate.isNullOrBlank() ->
                CherryCalendar.parseDate(profile.ratingEpochDate)
            else -> return
        }
        val yesterday = today.minusDays(1)
        var cursor = startDate
        // Guard against absurdly long catch-up loops (cap at 90 days)
        var steps = 0
        while (!cursor.isAfter(yesterday) && steps < 90) {
            settleDay(cursor)
            cursor = cursor.plusDays(1)
            steps++
        }
    }

    private suspend fun settleDay(targetDate: LocalDate) {
        // Never settle today or future dates — overnight settlement only runs after 12:00 AM.
        if (!targetDate.isBefore(CherryCalendar.todayLocal())) return
        val targetStr = CherryCalendar.formatDate(targetDate)
        if (db.dailySnapshotDao().getByDate(targetStr) != null) return

        val profile = getOrInitProfile(targetStr)
        if (!profile.ratingEpochDate.isNullOrBlank() && targetStr < profile.ratingEpochDate) return

        val (periodType, periodId) = CherryCalendar.getPeriodForDay(targetDate)
        val meta = CherryCalendar.parsePeriodMeta(periodId)
        val seasonId = CherryCalendar.getSeasonForDay(targetDate)
        val dayNum = CherryCalendar.getDayNumberInPeriod(targetDate)
        val startRating = profile.currentRating
        val scaleMax = profile.scaleMax
        var eventsCount = 0

        db.periodDao().setStartRatingIfNull(periodId, startRating)

        // --- Read-only pre-scan ---
        val appOpened = db.appOpenDao().getByDate(targetStr) != null

        val tasks = db.taskDao().getByPeriod(periodId)
        var routineTotal = 0
        var routineMissed = 0
        val expiredTasks = mutableListOf<TaskEntity>()

        for (t in tasks) {
            val scheduled = isScheduledOnDay(t, dayNum, meta.totalDays)
            if (t.tier.equals("Routine", ignoreCase = true)) {
                if (scheduled) {
                    routineTotal++
                    if (getEffectiveStatus(t, targetStr) != "Done") routineMissed++
                }
            } else if (t.status != "Done" && t.settledMissedOn == null) {
                val daysList = JsonCodecs.decodeIntList(t.scheduledDaysJson)
                val lastDate = CherryCalendar.getTaskLastDate(
                    periodId = periodId,
                    scheduledDays = daysList,
                    targetDate = t.targetDate,
                    startDay = t.startDay,
                    endDay = t.endDay,
                )
                if (!lastDate.isAfter(targetDate)) {
                    expiredTasks.add(t)
                }
            }
        }

        val isBadDay = routineTotal > 0 && routineMissed == routineTotal
        val isPeriodEnd = targetDate == meta.endDate
        val isSeasonEnd = CherryCalendar.isSeasonClosingDay(targetDate)
        val hasSurplusNext = periodType == "Q4" &&
            CherryCalendar.getDaysInMonth(targetDate.year, targetDate.monthValue) > 28
        val remainingKeys = if (isPeriodEnd) db.periodDao().getById(periodId)?.remainingKeys ?: 0 else 0

        // =========================================
        // PHASE 1: GAINS FIRST
        // =========================================
        if (routineMissed == 0 && routineTotal > 0 && syncDailyRoutineBonus(targetStr, isOvernight = true) != null) {
            eventsCount++
        }
        if (isPeriodEnd && remainingKeys > 0) {
            val p = getOrInitProfile()
            val tier = Tier.forRating(p.currentRating, scaleMax)
            val perKeyFrac = RatingConstants.QK_UNUSED_BONUS[tier] ?: 0.025
            val bonus = RatingConstants.round2(perKeyFrac * remainingKeys * scaleMax)
            applyDelta(
                dateStr = targetStr,
                periodId = periodId,
                seasonId = seasonId,
                eventType = "qk_bonus",
                rawDelta = bonus,
                description = "$remainingKeys unused Quarter Key(s) bonus (${tier.label}: +${stripTrailingZeros(remainingKeys * perKeyFrac * 100)}%)",
                sourceId = periodId,
                isOvernight = true,
                emitHud = false,
            )
            eventsCount++
        }

        // =========================================
        // PHASE 2: LOSSES AFTER
        // =========================================
        if (!appOpened) {
            val cur = getOrInitProfile()
            val tier = Tier.forRating(cur.currentRating, scaleMax)
            val loss = RatingConstants.round2((RatingConstants.NO_LOGIN[tier] ?: 0.04) * scaleMax)
            applyDelta(
                dateStr = targetStr,
                periodId = periodId,
                seasonId = seasonId,
                eventType = "no_login",
                rawDelta = -loss,
                description = "No app login recorded on $targetStr",
                sourceId = targetStr,
                isOvernight = true,
                emitHud = false,
            )
            eventsCount++
        }

        val curProf = getOrInitProfile()
        val newStreak: Int
        if (routineMissed > 0) {
            newStreak = curProf.activeRoutineMissStreak + 1
            val mult = if (newStreak == 2) 2 else 1
            val tier = Tier.forRating(curProf.currentRating, scaleMax)
            val perRoutine = RatingConstants.round2((RatingConstants.ROUTINE_MISS[tier] ?: 0.015) * scaleMax * mult)
            val totalLoss = RatingConstants.round2(perRoutine * routineMissed)
            val multLabel = if (mult == 2) " (2x Never Miss Twice)" else ""
            applyDelta(
                dateStr = targetStr,
                periodId = periodId,
                seasonId = seasonId,
                eventType = "routine_missed",
                rawDelta = -totalLoss,
                description = "Missed $routineMissed routine(s) on $targetStr$multLabel",
                sourceId = targetStr,
                isOvernight = true,
                emitHud = false,
            )
            eventsCount++
        } else {
            newStreak = 0
        }
        db.profileDao().upsert(getOrInitProfile().copy(activeRoutineMissStreak = newStreak))

        for (t in expiredTasks) {
            val p = getOrInitProfile()
            val tier = Tier.forRating(p.currentRating, scaleMax)
            val isMust = t.tier.equals("Must Do", ignoreCase = true)
            val frac = if (isMust) {
                RatingConstants.MUST_MISS[tier] ?: 0.02
            } else {
                RatingConstants.SHOULD_MISS[tier] ?: 0.01
            }
            val loss = RatingConstants.round2(frac * scaleMax)
            applyDelta(
                dateStr = targetStr,
                periodId = periodId,
                seasonId = seasonId,
                eventType = "task_missed",
                rawDelta = -loss,
                description = "Missed ${if (isMust) "Must Do" else "Should Do"}: ${t.title}",
                sourceId = t.taskId,
                isOvernight = true,
                emitHud = false,
            )
            db.taskDao().markSettledMissed(t.taskId, targetStr)
            eventsCount++
        }

        // =========================================
        // PHASE 3: DECAY AFTER
        // =========================================
        if (isPeriodEnd && periodType in listOf("Q1", "Q2", "Q3", "Q4") && !isSeasonEnd && !hasSurplusNext) {
            val p = getOrInitProfile()
            val tier = Tier.forRating(p.currentRating, scaleMax)
            val decayFrac = RatingConstants.QUARTERLY_DECAY[tier] ?: 0.08
            val decay = RatingConstants.round2(decayFrac * scaleMax)
            applyDelta(
                dateStr = targetStr,
                periodId = periodId,
                seasonId = seasonId,
                eventType = "quarterly_decay",
                rawDelta = -decay,
                description = "$periodId quarterly decay (${tier.label}: -${(decayFrac * 100).toInt()}%)",
                sourceId = periodId,
                isOvernight = true,
                emitHud = false,
            )
            eventsCount++
        }

        // Snapshot AFTER gains, losses, and quarterly decay (BEFORE next-season soft reset)
        val finalProf = getOrInitProfile()
        val endRating = finalProf.currentRating
        val endPercent = RatingConstants.computePercent(endRating, scaleMax)
        val endTier = Tier.forRating(endRating, scaleMax)

        if (isPeriodEnd) {
            db.periodDao().setEndRating(
                periodId = periodId,
                endRating = endRating,
                endPercent = endPercent,
                endTier = endTier.label,
            )
        }

        db.dailySnapshotDao().upsert(
            DailySnapshotEntity(
                dateStr = targetStr,
                periodId = periodId,
                seasonId = seasonId,
                startRating = startRating,
                endRating = endRating,
                endPercent = endPercent,
                endTier = endTier.label,
                scaleMax = scaleMax,
                appOpened = appOpened,
                isBadDay = isBadDay,
                eventsCount = eventsCount,
            )
        )

        if (isPeriodEnd && isSeasonEnd) {
            if (endTier == Tier.PSYCHO) {
                val loss = RatingConstants.round2(RatingConstants.PSYCHO_SEASONAL_DECAY * scaleMax)
                applyDelta(
                    dateStr = targetStr,
                    periodId = periodId,
                    seasonId = seasonId,
                    eventType = "seasonal_reset",
                    rawDelta = -loss,
                    description = "Season $seasonId reset (Psycho: -7%)",
                    sourceId = seasonId,
                    isOvernight = true,
                    emitHud = false,
                )
            } else {
                val targetRating = RatingConstants.round2((RatingConstants.SEASONAL_RESET_TARGET[endTier] ?: 0.45) * scaleMax)
                applyDelta(
                    dateStr = targetStr,
                    periodId = periodId,
                    seasonId = seasonId,
                    eventType = "seasonal_reset",
                    rawDelta = targetRating - endRating,
                    overrideRating = targetRating,
                    description = "Season $seasonId soft reset (${endTier.label} -> $targetRating)",
                    sourceId = seasonId,
                    isOvernight = true,
                    emitHud = false,
                )
            }
        }

        db.profileDao().upsert(
            getOrInitProfile().copy(
                lastSettledDate = targetStr,
                updatedAt = JsonCodecs.nowUtcIso(),
            )
        )
    }

    companion object {
        fun isScheduledOnDay(task: TaskEntity, dayNum: Int, totalDays: Int): Boolean {
            val days = JsonCodecs.decodeIntList(task.scheduledDaysJson)
            if (days.isNotEmpty()) return dayNum in days
            if (task.startDay != null && task.endDay != null) {
                return dayNum in task.startDay..task.endDay
            }
            if (!task.targetDate.isNullOrBlank()) {
                val td = runCatching { CherryCalendar.parseDate(task.targetDate) }.getOrNull()
                if (td != null) {
                    val meta = CherryCalendar.parsePeriodMeta(task.periodId)
                    if (!td.isBefore(meta.startDate) && !td.isAfter(meta.endDate)) {
                        return CherryCalendar.getDayNumberInPeriod(td) == dayNum
                    }
                }
            }
            return dayNum in 1..totalDays
        }

        fun getEffectiveStatus(task: TaskEntity, dateStr: String): String {
            if (!task.tier.equals("Routine", ignoreCase = true)) return task.status
            val map = JsonCodecs.decodeStatusMap(task.dailyStatusesJson)
            map[dateStr]?.let { return it }
            if (task.status == "Done" && !task.completedAt.isNullOrBlank() && map.isEmpty()) {
                val doneDate = runCatching {
                    val iso = if (task.completedAt.endsWith("Z")) task.completedAt else "${task.completedAt}Z"
                    java.time.Instant.parse(iso).atZone(CherryCalendar.ZONE).toLocalDate()
                }.getOrNull()
                if (doneDate != null && CherryCalendar.formatDate(doneDate) == dateStr) {
                    return "Done"
                }
            }
            return "Not started"
        }

        fun stripTrailingZeros(value: Double): String {
            val s = "%.2f".format(value)
            return s.trimEnd('0').trimEnd('.')
        }
    }
}
