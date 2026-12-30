package com.cherry.app

import com.cherry.app.domain.CherryCalendar
import com.cherry.app.domain.RatingConstants
import com.cherry.app.domain.Tier
import com.cherry.app.sync.SyncWorker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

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
        // Start 60.0 (Soldier)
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
        assertEquals(Tier.RECKLESS, Tier.forRating(rating, scaleMax))
    }
}
