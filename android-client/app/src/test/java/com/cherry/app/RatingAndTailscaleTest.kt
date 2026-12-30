package com.cherry.app

import com.cherry.app.data.CherryRepository
import com.cherry.app.data.local.ReminderEntity
import com.cherry.app.data.local.TaskEntity
import com.cherry.app.domain.CherryCalendar
import com.cherry.app.domain.RatingConstants
import com.cherry.app.domain.Tier
import com.cherry.app.reminders.DailyDigestScheduler
import com.cherry.app.sync.SyncWorker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZonedDateTime

class RatingAndTailscaleTest {

    @Test
    fun tailscaleUrlAndAddressDetection() {
        assertTrue(SyncWorker.isTailscaleUrl("https://leopard.tail067772.ts.net:8441"))
        assertTrue(SyncWorker.isTailscaleUrl("http://100.64.0.1:10000"))
        assertTrue(SyncWorker.isTailscaleUrl("http://100.127.255.254:8441"))
        assertFalse(SyncWorker.isTailscaleUrl("http://100.63.255.1:10000"))
        assertFalse(SyncWorker.isTailscaleUrl("http://192.168.1.50:10000"))
        assertFalse(SyncWorker.isTailscaleUrl("https://cherry.example.com"))

        assertTrue(SyncWorker.isTailscaleAddress("100.88.12.34"))
        assertTrue(SyncWorker.isTailscaleAddress("fd7a:115c:a1e0::1234"))
        assertFalse(SyncWorker.isTailscaleAddress("192.168.1.1"))
        assertFalse(SyncWorker.isTailscaleAddress("10.0.0.1"))
    }

    @Test
    fun taskLastDateUsesStartEndDayWhenScheduledDaysEmpty() {
        val last = CherryCalendar.getTaskLastDate(
            periodId = "2026-11-Q1",
            scheduledDays = emptyList(),
            targetDate = null,
            startDay = 1,
            endDay = 3,
        )
        assertEquals(LocalDate.of(2026, 11, 3), last)
        assertTrue(
            CherryCalendar.isTaskExpired(
                periodId = "2026-11-Q1",
                scheduledDays = emptyList(),
                targetDate = null,
                today = LocalDate.of(2026, 11, 4),
                startDay = 1,
                endDay = 3,
            )
        )
        assertFalse(
            CherryCalendar.isTaskExpired(
                periodId = "2026-11-Q1",
                scheduledDays = emptyList(),
                targetDate = null,
                today = LocalDate.of(2026, 11, 3),
                startDay = 1,
                endDay = 3,
            )
        )
    }

    @Test
    fun gainsFirstLossesAfterDecayAfterMatchesServer() {
        // Mirror of server test_strict_gains_losses_decay_order_tier_boundary:
        // Start 60.0 (Hardened)
        var rating = 60.0
        val scaleMax = 100.0

        // Phase 1: GAINS FIRST
        val rTier = Tier.forRating(rating, scaleMax)
        rating = RatingConstants.clamp(rating + RatingConstants.round2((RatingConstants.ROUTINE_ALL_DONE[rTier] ?: 0.0) * scaleMax))
        val qkTier = Tier.forRating(rating, scaleMax)
        rating = RatingConstants.clamp(rating + RatingConstants.round2((RatingConstants.QK_UNUSED_BONUS[qkTier] ?: 0.0) * 3 * scaleMax))
        assertEquals(67.75, rating, 0.001)

        // Phase 2: LOSSES AFTER
        val nlTier = Tier.forRating(rating, scaleMax)
        rating = RatingConstants.clamp(rating - RatingConstants.round2((RatingConstants.NO_LOGIN[nlTier] ?: 0.0) * scaleMax))
        val tmTier = Tier.forRating(rating, scaleMax)
        rating = RatingConstants.clamp(rating - RatingConstants.round2((RatingConstants.MUST_MISS[tmTier] ?: 0.0) * scaleMax))
        assertEquals(61.75, rating, 0.001)

        // Phase 3: DECAY AFTER
        val dTier = Tier.forRating(rating, scaleMax)
        rating = RatingConstants.clamp(rating - RatingConstants.round2((RatingConstants.QUARTERLY_DECAY[dTier] ?: 0.0) * scaleMax))
        assertEquals(53.75, rating, 0.001)
        assertEquals(Tier.VIOLENT, Tier.forRating(rating, scaleMax))
    }

    @Test
    fun dailyDigestSchedulesAtNinePmAndSkipsWhenEmpty() {
        val beforeNine = LocalDateTime.of(2026, 12, 30, 14, 30).atZone(CherryCalendar.ZONE)
        val trigBefore = Instant.ofEpochMilli(DailyDigestScheduler.computeNextTriggerMs(beforeNine))
            .atZone(CherryCalendar.ZONE)
        assertEquals(LocalDate.of(2026, 12, 30), trigBefore.toLocalDate())
        assertEquals(21, trigBefore.hour)
        assertEquals(0, trigBefore.minute)

        val atNine = LocalDateTime.of(2026, 12, 30, 21, 0).atZone(CherryCalendar.ZONE)
        val trigAt = Instant.ofEpochMilli(DailyDigestScheduler.computeNextTriggerMs(atNine))
            .atZone(CherryCalendar.ZONE)
        assertEquals(LocalDate.of(2026, 12, 31), trigAt.toLocalDate())
        assertEquals(21, trigAt.hour)

        val afterNine = LocalDateTime.of(2026, 12, 30, 22, 15).atZone(CherryCalendar.ZONE)
        val trigAfter = Instant.ofEpochMilli(DailyDigestScheduler.computeNextTriggerMs(afterNine))
            .atZone(CherryCalendar.ZONE)
        assertEquals(LocalDate.of(2026, 12, 31), trigAfter.toLocalDate())

        assertNull(DailyDigestScheduler.buildDigestCopy(emptyList()))

        val oneTask = listOf(
            TaskEntity(taskId = "1", periodId = "2026-12-SURPLUS", periodType = "SURPLUS", title = "Walk", tier = "Routine")
        )
        assertEquals("1 task left today" to "1 Routine", DailyDigestScheduler.buildDigestCopy(oneTask))

        val mixed = listOf(
            TaskEntity(taskId = "1", periodId = "2026-12-SURPLUS", periodType = "SURPLUS", title = "A", tier = "Must Do"),
            TaskEntity(taskId = "2", periodId = "2026-12-SURPLUS", periodType = "SURPLUS", title = "B", tier = "Should Do"),
            TaskEntity(taskId = "3", periodId = "2026-12-SURPLUS", periodType = "SURPLUS", title = "C", tier = "Routine"),
        )
        assertEquals(
            "3 tasks left today" to "1 Must Do · 1 Should Do · 1 Routine",
            DailyDigestScheduler.buildDigestCopy(mixed),
        )
    }

    @Test
    fun reminderRolloverPreservesFutureAndFlushesCompletedOrPast() {
        val periodStartMs = LocalDate.of(2026, 12, 29)
            .atStartOfDay(CherryCalendar.ZONE)
            .toInstant()
            .toEpochMilli()

        val pastOpen = ReminderEntity(
            reminderId = "r1",
            title = "Past open",
            rawInput = "Past open",
            triggerAtMs = periodStartMs - 60_000L,
            isCompleted = false,
        )
        val currentOpen = ReminderEntity(
            reminderId = "r2",
            title = "Current open",
            rawInput = "Current open",
            triggerAtMs = periodStartMs + 3_600_000L,
            isCompleted = false,
        )
        val farFutureOpen = ReminderEntity(
            reminderId = "r3",
            title = "Future era open",
            rawInput = "Future era open",
            triggerAtMs = LocalDate.of(2028, 6, 15).atStartOfDay(CherryCalendar.ZONE).toInstant().toEpochMilli(),
            isCompleted = false,
        )
        val currentDone = ReminderEntity(
            reminderId = "r4",
            title = "Current done",
            rawInput = "Current done",
            triggerAtMs = periodStartMs + 7_200_000L,
            isCompleted = true,
        )
        val farFutureDone = ReminderEntity(
            reminderId = "r5",
            title = "Future done",
            rawInput = "Future done",
            triggerAtMs = LocalDate.of(2028, 6, 15).atStartOfDay(CherryCalendar.ZONE).toInstant().toEpochMilli(),
            isCompleted = true,
        )

        // Same period: flush only past-period reminders; keep current completed visible
        assertTrue(CherryRepository.shouldFlushReminder(pastOpen, periodStartMs, isPeriodRollover = false))
        assertFalse(CherryRepository.shouldFlushReminder(currentOpen, periodStartMs, isPeriodRollover = false))
        assertFalse(CherryRepository.shouldFlushReminder(farFutureOpen, periodStartMs, isPeriodRollover = false))
        assertFalse(CherryRepository.shouldFlushReminder(currentDone, periodStartMs, isPeriodRollover = false))
        assertFalse(CherryRepository.shouldFlushReminder(farFutureDone, periodStartMs, isPeriodRollover = false))

        // Period rollover: flush past-period AND completed reminders, preserve ALL uncompleted future reminders
        assertTrue(CherryRepository.shouldFlushReminder(pastOpen, periodStartMs, isPeriodRollover = true))
        assertFalse(CherryRepository.shouldFlushReminder(currentOpen, periodStartMs, isPeriodRollover = true))
        assertFalse(CherryRepository.shouldFlushReminder(farFutureOpen, periodStartMs, isPeriodRollover = true))
        assertTrue(CherryRepository.shouldFlushReminder(currentDone, periodStartMs, isPeriodRollover = true))
        assertTrue(CherryRepository.shouldFlushReminder(farFutureDone, periodStartMs, isPeriodRollover = true))
    }

    @Test
    fun tierChangeRankAndCopyCoverAllTransitions() {
        assertTrue(Tier.PROFESSIONAL.rank > Tier.HARDENED.rank)
        assertTrue(Tier.HARDENED.rank > Tier.VIOLENT.rank)
        assertTrue(Tier.VIOLENT.rank > Tier.PSYCHO.rank)

        assertTrue(Tier.transitionCopy(Tier.PSYCHO, Tier.VIOLENT).contains("Climbed to Violent"))
        assertTrue(Tier.transitionCopy(Tier.VIOLENT, Tier.HARDENED).contains("Climbed to Hardened"))
        assertTrue(Tier.transitionCopy(Tier.HARDENED, Tier.PROFESSIONAL).contains("Promoted to Professional"))

        assertTrue(Tier.transitionCopy(Tier.PROFESSIONAL, Tier.HARDENED).contains("Dropped to Hardened"))
        assertTrue(Tier.transitionCopy(Tier.HARDENED, Tier.VIOLENT).contains("Dropped to Violent"))
        assertTrue(Tier.transitionCopy(Tier.VIOLENT, Tier.PSYCHO).contains("fallen to Psycho"))
    }
}
