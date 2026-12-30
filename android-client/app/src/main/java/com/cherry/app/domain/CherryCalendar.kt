package com.cherry.app.domain

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

data class PeriodMeta(
    val periodId: String,
    val year: Int,
    val month: Int,
    val type: String, // Q1 | Q2 | Q3 | Q4 | SURPLUS
    val label: String,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val totalDays: Int,
    val dateRange: String,
)

data class DaysLeftBadge(
    val label: String,
    val isUrgent: Boolean, // true for late, due today, or 1 day left
)

object CherryCalendar {
    val ZONE: ZoneId = ZoneId.of("Asia/Kolkata")
    private val ISO = DateTimeFormatter.ISO_LOCAL_DATE
    private val SHORT_MONTH_DAY = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)
    private val FULL_DAY = DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.ENGLISH)
    private val PERIOD_REGEX = Regex("""^(\d{4})-(\d{2})-(Q[1-4]|SURPLUS)$""")

    fun todayLocal(): LocalDate = LocalDate.now(ZONE)

    fun formatDate(date: LocalDate): String = date.format(ISO)

    fun parseDate(dateStr: String): LocalDate = LocalDate.parse(dateStr.take(10), ISO)

    fun formatHeaderDate(date: LocalDate): String {
        val base = date.format(FULL_DAY)
        return if (date.year != todayLocal().year) "$base, ${date.year}" else base
    }

    fun getSeasonId(year: Int, month: Int): String = "%04d-%02d".format(year, month)

    fun getSeasonForDay(date: LocalDate): String = getSeasonId(date.year, date.monthValue)

    fun getDaysInMonth(year: Int, month: Int): Int = YearMonth.of(year, month).lengthOfMonth()

    fun getPeriodForDay(date: LocalDate): Pair<String, String> {
        val type = when (date.dayOfMonth) {
            in 1..7 -> "Q1"
            in 8..14 -> "Q2"
            in 15..21 -> "Q3"
            in 22..28 -> "Q4"
            else -> "SURPLUS"
        }
        return type to "${getSeasonId(date.year, date.monthValue)}-$type"
    }

    fun getDayNumberInPeriod(date: LocalDate): Int = when (date.dayOfMonth) {
        in 1..7 -> date.dayOfMonth
        in 8..14 -> date.dayOfMonth - 7
        in 15..21 -> date.dayOfMonth - 14
        in 22..28 -> date.dayOfMonth - 21
        else -> date.dayOfMonth - 28
    }

    fun parsePeriodMeta(periodId: String): PeriodMeta {
        val m = PERIOD_REGEX.matchEntire(periodId)
            ?: return parsePeriodMeta(getPeriodForDay(todayLocal()).second)
        val year = m.groupValues[1].toInt()
        val month = m.groupValues[2].toInt()
        val type = m.groupValues[3]
        val monthLen = getDaysInMonth(year, month)
        val (startDay, endDay, label) = when (type) {
            "Q1" -> Triple(1, 7, "Quarter 1")
            "Q2" -> Triple(8, 14, "Quarter 2")
            "Q3" -> Triple(15, 21, "Quarter 3")
            "Q4" -> Triple(22, 28, "Quarter 4")
            else -> Triple(29, monthLen, "Surplus")
        }
        val start = LocalDate.of(year, month, startDay)
        val end = LocalDate.of(year, month, endDay)
        val range = if (start == end) {
            start.format(SHORT_MONTH_DAY)
        } else {
            "${start.format(SHORT_MONTH_DAY)} – ${end.format(SHORT_MONTH_DAY)}"
        }
        return PeriodMeta(
            periodId = periodId,
            year = year,
            month = month,
            type = type,
            label = label,
            startDate = start,
            endDate = end,
            totalDays = (endDay - startDay) + 1,
            dateRange = range,
        )
    }

    fun getAdjacentPeriodId(periodId: String, delta: Int): String {
        val meta = parsePeriodMeta(periodId)
        val anchor = if (delta >= 0) meta.endDate.plusDays(1) else meta.startDate.minusDays(1)
        return getPeriodForDay(anchor).second
    }

    fun isSeasonClosingDay(date: LocalDate): Boolean =
        date.dayOfMonth == getDaysInMonth(date.year, date.monthValue)

    fun comparePeriodIds(a: String, b: String): Int {
        val ma = parsePeriodMeta(a)
        val mb = parsePeriodMeta(b)
        return ma.startDate.compareTo(mb.startDate)
    }

    fun getTaskLastDate(
        periodId: String,
        scheduledDays: List<Int>,
        targetDate: String?,
        startDay: Int? = null,
        endDay: Int? = null,
    ): LocalDate {
        val meta = parsePeriodMeta(periodId)
        if (scheduledDays.isNotEmpty()) {
            val maxDay = scheduledDays.max().coerceIn(1, meta.totalDays)
            return meta.startDate.plusDays((maxDay - 1).toLong())
        }
        if (startDay != null && endDay != null && startDay <= endDay) {
            val maxDay = endDay.coerceIn(1, meta.totalDays)
            return meta.startDate.plusDays((maxDay - 1).toLong())
        }
        if (!targetDate.isNullOrBlank()) {
            return runCatching { parseDate(targetDate) }.getOrDefault(meta.endDate)
        }
        return meta.endDate
    }

    fun isTaskExpired(
        periodId: String,
        scheduledDays: List<Int>,
        targetDate: String?,
        today: LocalDate = todayLocal(),
        startDay: Int? = null,
        endDay: Int? = null,
    ): Boolean = getTaskLastDate(periodId, scheduledDays, targetDate, startDay, endDay).isBefore(today)

    fun getDaysLeftBadge(
        tier: String,
        status: String,
        periodId: String,
        scheduledDays: List<Int>,
        targetDate: String?,
        today: LocalDate = todayLocal(),
        startDay: Int? = null,
        endDay: Int? = null,
    ): DaysLeftBadge? {
        if (status == "Done") return null
        if (tier.equals("Routine", ignoreCase = true)) return null
        val last = getTaskLastDate(periodId, scheduledDays, targetDate, startDay, endDay)
        val diff = ChronoUnit.DAYS.between(today, last)
        return when {
            diff < -1 -> DaysLeftBadge("${-diff} days late", isUrgent = true)
            diff == -1L -> DaysLeftBadge("1 day late", isUrgent = true)
            diff == 0L -> DaysLeftBadge("Due today", isUrgent = true)
            diff == 1L -> DaysLeftBadge("1 day left", isUrgent = true)
            else -> DaysLeftBadge("$diff days left", isUrgent = false)
        }
    }
}
