package com.cherry.app.domain

import androidx.compose.ui.graphics.Color
import kotlin.math.round

enum class Tier(val label: String, val darkColor: Color, val lightTextColor: Color) {
    PROFESSIONAL("Professional", Color(0xFFFFE7AE), Color(0xFFD9A726)),
    SOLDIER("Soldier", Color(0xFFFFAF5D), Color(0xFFC2570C)),
    RECKLESS("Reckless", Color(0xFFA662D4), Color(0xFF7E22CE)),
    ROGUE("Rogue", Color(0xFF79788D), Color(0xFF4A495C));

    companion object {
        fun fromLabel(raw: String?): Tier = when (raw?.trim()?.lowercase()) {
            "professional", "pro" -> PROFESSIONAL
            "soldier" -> SOLDIER
            "reckless" -> RECKLESS
            else -> ROGUE
        }

        fun forPercent(percent: Double): Tier = when {
            percent >= 80.0 -> PROFESSIONAL
            percent >= 60.0 -> SOLDIER
            percent >= 30.0 -> RECKLESS
            else -> ROGUE
        }

        fun forRating(rating: Double, scaleMax: Double = 100.0): Tier =
            forPercent(RatingConstants.computePercent(rating, scaleMax))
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
        Tier.ROGUE to 0.0100,
        Tier.RECKLESS to 0.0080,
        Tier.SOLDIER to 0.0060,
        Tier.PROFESSIONAL to 0.0040,
    )
    val MUST_MISS = mapOf(
        Tier.ROGUE to 0.0060,
        Tier.RECKLESS to 0.0120,
        Tier.SOLDIER to 0.0200,
        Tier.PROFESSIONAL to 0.0300,
    )
    val SHOULD_DONE = mapOf(
        Tier.ROGUE to 0.0150,
        Tier.RECKLESS to 0.0115,
        Tier.SOLDIER to 0.0085,
        Tier.PROFESSIONAL to 0.0060,
    )
    val SHOULD_MISS = mapOf(
        Tier.ROGUE to 0.0030,
        Tier.RECKLESS to 0.0060,
        Tier.SOLDIER to 0.0100,
        Tier.PROFESSIONAL to 0.0150,
    )
    val ROUTINE_ALL_DONE = mapOf(
        Tier.ROGUE to 0.0050,
        Tier.RECKLESS to 0.0035,
        Tier.SOLDIER to 0.0025,
        Tier.PROFESSIONAL to 0.0020,
    )
    val ROUTINE_MISS = mapOf(
        Tier.ROGUE to 0.0050,
        Tier.RECKLESS to 0.0100,
        Tier.SOLDIER to 0.0150,
        Tier.PROFESSIONAL to 0.0250,
    )
    val NO_LOGIN = mapOf(
        Tier.ROGUE to 0.0150,
        Tier.RECKLESS to 0.0300,
        Tier.SOLDIER to 0.0400,
        Tier.PROFESSIONAL to 0.0600,
    )
    val QUARTERLY_DECAY = mapOf(
        Tier.ROGUE to 0.030,
        Tier.RECKLESS to 0.050,
        Tier.SOLDIER to 0.080,
        Tier.PROFESSIONAL to 0.100,
    )
    val QK_ZERO_VIOLATION = mapOf(
        Tier.ROGUE to 0.020,
        Tier.RECKLESS to 0.040,
        Tier.SOLDIER to 0.060,
        Tier.PROFESSIONAL to 0.100,
    )
    // Higher bonus at lower tiers to aid recovery
    val QK_UNUSED_BONUS = mapOf(
        Tier.ROGUE to 0.035,
        Tier.RECKLESS to 0.030,
        Tier.SOLDIER to 0.025,
        Tier.PROFESSIONAL to 0.020,
    )
    val SEASONAL_RESET_TARGET = mapOf(
        Tier.PROFESSIONAL to 0.70,
        Tier.SOLDIER to 0.45,
        Tier.RECKLESS to 0.15,
    )
    const val ROGUE_SEASONAL_DECAY = 0.070

    val PERIOD_CLOSE_TYPES = setOf("quarterly_decay", "seasonal_reset", "qk_bonus")

    fun round2(value: Double): Double = round(value * 100.0) / 100.0

    fun clamp(rating: Double, min: Double = SCALE_MIN, max: Double = SCALE_MAX): Double =
        round2(rating.coerceIn(min, max))

    fun computePercent(rating: Double, scaleMax: Double = SCALE_MAX): Double =
        if (scaleMax <= 0.0) 0.0 else round2(((rating / scaleMax) * 100.0).coerceIn(0.0, 100.0))

    fun zeroQkPenaltyPercent(tier: Tier): Int = ((QK_ZERO_VIOLATION[tier] ?: 0.06) * 100).toInt()
}
