package com.cherry.app.domain

import androidx.compose.ui.graphics.Color
import kotlin.math.round

enum class Tier(val label: String, val darkColor: Color, val lightTextColor: Color, val rank: Int) {
    PROFESSIONAL("Professional", Color(0xFFFFE7AE), Color(0xFFD9A726), 3),
    HARDENED("Hardened", Color(0xFFFFAF5D), Color(0xFFF07F14), 2),
    VIOLENT("Violent", Color(0xFFA662D4), Color(0xFF9333EA), 1),
    PSYCHO("Psycho", Color(0xFF79788D), Color(0xFF63627A), 0);

    companion object {
        fun fromLabel(raw: String?): Tier = when (raw?.trim()?.lowercase()) {
            "professional", "pro" -> PROFESSIONAL
            "hardened", "soldier" -> HARDENED
            "violent", "reckless" -> VIOLENT
            else -> PSYCHO
        }

        fun forPercent(percent: Double): Tier = when {
            percent >= 80.0 -> PROFESSIONAL
            percent >= 60.0 -> HARDENED
            percent >= 30.0 -> VIOLENT
            else -> PSYCHO
        }

        fun forRating(rating: Double, scaleMax: Double = 100.0): Tier =
            forPercent(RatingConstants.computePercent(rating, scaleMax))

        fun transitionCopy(from: Tier, to: Tier): String = if (to.rank > from.rank) {
            when (to) {
                PROFESSIONAL -> "Promoted to Professional — stay sharp at the top."
                HARDENED -> "Climbed to Hardened — momentum is building."
                VIOLENT -> "Climbed to Violent — keep pushing back up."
                PSYCHO -> "Moved to Psycho."
            }
        } else {
            when (to) {
                HARDENED -> "Dropped to Hardened — tighten up to reclaim Professional."
                VIOLENT -> "Dropped to Violent — lock in before you slip further."
                PSYCHO -> "You've fallen to Psycho — rebuild your routine to climb back."
                PROFESSIONAL -> "Moved to Professional."
            }
        }
    }
}

object RatingConstants {
    const val SCALE_MIN = 0.0
    const val SCALE_MAX = 100.0
    const val INITIAL_RATING = 60.0
    const val QUARTER_INITIAL_KEYS = 3
    const val SURPLUS_INITIAL_KEYS = 1

    // Tier-scaled matrix (matches server/app/services/rating_service.py exactly)
    val MUST_DONE = mapOf(
        Tier.PSYCHO to 0.0100,
        Tier.VIOLENT to 0.0080,
        Tier.HARDENED to 0.0060,
        Tier.PROFESSIONAL to 0.0040,
    )
    val MUST_MISS = mapOf(
        Tier.PSYCHO to 0.0060,
        Tier.VIOLENT to 0.0120,
        Tier.HARDENED to 0.0200,
        Tier.PROFESSIONAL to 0.0300,
    )
    val SHOULD_DONE = mapOf(
        Tier.PSYCHO to 0.0150,
        Tier.VIOLENT to 0.0115,
        Tier.HARDENED to 0.0085,
        Tier.PROFESSIONAL to 0.0060,
    )
    val SHOULD_MISS = mapOf(
        Tier.PSYCHO to 0.0030,
        Tier.VIOLENT to 0.0060,
        Tier.HARDENED to 0.0100,
        Tier.PROFESSIONAL to 0.0150,
    )
    val ROUTINE_ALL_DONE = mapOf(
        Tier.PSYCHO to 0.0050,
        Tier.VIOLENT to 0.0035,
        Tier.HARDENED to 0.0025,
        Tier.PROFESSIONAL to 0.0020,
    )
    val ROUTINE_MISS = mapOf(
        Tier.PSYCHO to 0.0050,
        Tier.VIOLENT to 0.0100,
        Tier.HARDENED to 0.0150,
        Tier.PROFESSIONAL to 0.0250,
    )
    val NO_LOGIN = mapOf(
        Tier.PSYCHO to 0.0150,
        Tier.VIOLENT to 0.0300,
        Tier.HARDENED to 0.0400,
        Tier.PROFESSIONAL to 0.0600,
    )
    val QUARTERLY_DECAY = mapOf(
        Tier.PSYCHO to 0.030,
        Tier.VIOLENT to 0.050,
        Tier.HARDENED to 0.080,
        Tier.PROFESSIONAL to 0.100,
    )
    val QK_ZERO_VIOLATION = mapOf(
        Tier.PSYCHO to 0.020,
        Tier.VIOLENT to 0.040,
        Tier.HARDENED to 0.060,
        Tier.PROFESSIONAL to 0.100,
    )
    // Higher bonus at lower tiers to aid recovery
    val QK_UNUSED_BONUS = mapOf(
        Tier.PSYCHO to 0.035,
        Tier.VIOLENT to 0.030,
        Tier.HARDENED to 0.025,
        Tier.PROFESSIONAL to 0.020,
    )
    val SEASONAL_RESET_TARGET = mapOf(
        Tier.PROFESSIONAL to 0.70,
        Tier.HARDENED to 0.45,
        Tier.VIOLENT to 0.15,
    )
    const val PSYCHO_SEASONAL_DECAY = 0.070

    val PERIOD_CLOSE_TYPES = setOf("quarterly_decay", "seasonal_reset", "qk_bonus")

    fun round2(value: Double): Double = round(value * 100.0) / 100.0

    fun clamp(rating: Double, min: Double = SCALE_MIN, max: Double = SCALE_MAX): Double =
        round2(rating.coerceIn(min, max))

    fun computePercent(rating: Double, scaleMax: Double = SCALE_MAX): Double =
        if (scaleMax <= 0.0) 0.0 else round2(((rating / scaleMax) * 100.0).coerceIn(0.0, 100.0))

    fun zeroQkPenaltyPercent(tier: Tier): Int = ((QK_ZERO_VIOLATION[tier] ?: 0.06) * 100).toInt()
}
