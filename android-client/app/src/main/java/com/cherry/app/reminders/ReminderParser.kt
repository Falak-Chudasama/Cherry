package com.cherry.app.reminders

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.ceil

data class HighlightSpan(val start: Int, val end: Int)

data class ParsedReminder(
    val rawInput: String,
    val cleanTitle: String,
    val triggerAt: LocalDateTime?,
    val spans: List<HighlightSpan>,
    val timeImplied: Boolean,
    val displayLabel: String?,
) {
    val highlightSpans: List<IntRange>
        get() = spans.map { it.start until it.end }

    val triggerAtMs: Long?
        get() = triggerAt?.atZone(ReminderParser.ZONE)?.toInstant()?.toEpochMilli()

    val hasExplicitTime: Boolean
        get() = triggerAt != null && !timeImplied

    val matchedPhrase: String?
        get() = if (spans.isEmpty()) {
            null
        } else {
            spans.sortedBy { it.start }.joinToString(" ") { s ->
                val safeStart = s.start.coerceIn(0, rawInput.length)
                val safeEnd = s.end.coerceIn(safeStart, rawInput.length)
                rawInput.substring(safeStart, safeEnd)
            }.trim().ifEmpty { null }
        }
}

/**
 * Deterministic, zero-AI heuristic natural-language date/time parser.
 * Combines Todoist official part-of-day defaults with chrono-node style
 * context-pairing refiners, nearest-upcoming bare hour rollover, and
 * 12-hour AM/PM display formatting.
 */
object ReminderParser {

    val ZONE: ZoneId = ZoneId.of("Asia/Kolkata")
    private val TIME_12H = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
    private val SHORT_DATE = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)
    private val SHORT_DATE_YEAR = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)

    private val MONTH_MAP = mapOf(
        "jan" to Month.JANUARY, "january" to Month.JANUARY,
        "feb" to Month.FEBRUARY, "february" to Month.FEBRUARY,
        "mar" to Month.MARCH, "march" to Month.MARCH,
        "apr" to Month.APRIL, "april" to Month.APRIL,
        "may" to Month.MAY,
        "jun" to Month.JUNE, "june" to Month.JUNE,
        "jul" to Month.JULY, "july" to Month.JULY,
        "aug" to Month.AUGUST, "august" to Month.AUGUST,
        "sep" to Month.SEPTEMBER, "sept" to Month.SEPTEMBER, "september" to Month.SEPTEMBER,
        "oct" to Month.OCTOBER, "october" to Month.OCTOBER,
        "nov" to Month.NOVEMBER, "november" to Month.NOVEMBER,
        "dec" to Month.DECEMBER, "december" to Month.DECEMBER,
    )

    private val DAY_MAP = mapOf(
        "mon" to DayOfWeek.MONDAY, "monday" to DayOfWeek.MONDAY,
        "tue" to DayOfWeek.TUESDAY, "tues" to DayOfWeek.TUESDAY, "tuesday" to DayOfWeek.TUESDAY,
        "wed" to DayOfWeek.WEDNESDAY, "wednesday" to DayOfWeek.WEDNESDAY,
        "thu" to DayOfWeek.THURSDAY, "thur" to DayOfWeek.THURSDAY, "thurs" to DayOfWeek.THURSDAY, "thursday" to DayOfWeek.THURSDAY,
        "fri" to DayOfWeek.FRIDAY, "friday" to DayOfWeek.FRIDAY,
        "sat" to DayOfWeek.SATURDAY, "saturday" to DayOfWeek.SATURDAY,
        "sun" to DayOfWeek.SUNDAY, "sunday" to DayOfWeek.SUNDAY,
    )

    private enum class PartOfDay(val defaultTime: LocalTime, val isPmBias: Boolean) {
        MORNING(LocalTime.of(9, 0), false),
        NOON(LocalTime.of(12, 0), true),
        AFTERNOON(LocalTime.of(12, 0), true),
        EVENING(LocalTime.of(19, 0), true),
        TONIGHT(LocalTime.of(19, 0), true),
        NIGHT(LocalTime.of(21, 0), true),
        MIDNIGHT(LocalTime.of(0, 0), false),
    }

    // Priority-ordered regexes (most specific first)
    private val ISO_DATE_RX = Regex("""\b(\d{4})-(\d{1,2})-(\d{1,2})\b""")
    private val DMY_DATE_RX = Regex("""\b(\d{1,2})[/-](\d{1,2})(?:[/-](\d{2,4}))?\b""")
    private val DAY_MONTH_RX = Regex(
        """\b(\d{1,2})(?:st|nd|rd|th)?\s+(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)(?:\s+(\d{4}))?\b""",
        RegexOption.IGNORE_CASE,
    )
    private val MONTH_DAY_RX = Regex(
        """\b(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\s+(\d{1,2})(?:st|nd|rd|th)?(?:,?\s+(\d{4}))?\b""",
        RegexOption.IGNORE_CASE,
    )
    private val REL_DURATION_RX = Regex(
        """\b(?:in|after)\s+(\d+|an?)\s*(min(?:ute)?s?|m|hr?s?|hours?|h|days?|d|weeks?|w)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val LATER_RX = Regex("""\blater\b""", RegexOption.IGNORE_CASE)
    private val DAY_AFTER_TMR_RX = Regex("""\bday\s+after\s+(?:tomorrow|tmrw|tmr|tom)\b""", RegexOption.IGNORE_CASE)
    private val END_OF_MONTH_RX = Regex("""\bend\s+of\s+(?:the\s+)?month\b""", RegexOption.IGNORE_CASE)
    private val THIS_WEEKEND_RX = Regex("""\b(?:this\s+)?weekend\b""", RegexOption.IGNORE_CASE)
    private val NEXT_WEEK_RX = Regex("""\bnext\s+week\b""", RegexOption.IGNORE_CASE)
    private val TOMORROW_RX = Regex("""\b(?:tomorrow|tmrw|tmr|tom)\b""", RegexOption.IGNORE_CASE)
    private val TODAY_RX = Regex("""\b(?:today|tod)\b""", RegexOption.IGNORE_CASE)
    private val TONIGHT_RX = Regex("""\b(?:tonight|tonite)\b""", RegexOption.IGNORE_CASE)
    private val WEEKDAY_RX = Regex(
        """\b(?:(next|this)\s+)?(monday|tuesday|wednesday|thursday|friday|saturday|sunday|thurs|thur|tues|mon|tue|wed|thu|fri|sat|sun)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val HALF_QUARTER_RX = Regex(
        """\b(?:(half\s+past)|(quarter\s+(past|to)))\s+(\d{1,2})\b""",
        RegexOption.IGNORE_CASE,
    )
    private val EXPLICIT_TIME_RX = Regex(
        """\b(\d{1,2})(?::(\d{2}))?\s*(am|pm|a\.m\.|p\.m\.)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val TIME_24H_RX = Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b""")
    private val BARE_AT_TIME_RX = Regex("""\bat\s+(\d{1,2})(?::(\d{2}))?\b""", RegexOption.IGNORE_CASE)
    private val BARE_HOUR_BEFORE_POD_RX = Regex(
        """\b(\d{1,2})(?::(\d{2}))?\s*(?:in\s+the\s+|at\s+)?(morning|afternoon|evening|night|noon|midday|midnight)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val PART_OF_DAY_RX = Regex(
        """\b(?:in\s+the\s+|at\s+|this\s+)?(morning|afternoon|evening|night|noon|midday|midnight)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val LEADING_CONNECTOR_RX = Regex("""\b(?:at|on|by|for|from|in)\s+$""", RegexOption.IGNORE_CASE)

    fun parse(input: String, now: LocalDateTime = LocalDateTime.now(ZONE)): ParsedReminder {
        if (input.isBlank()) {
            return ParsedReminder(input, "", null, emptyList(), false, null)
        }

        val claimed = BooleanArray(input.length)
        val spans = mutableListOf<HighlightSpan>()

        fun isFree(start: Int, end: Int): Boolean {
            if (start < 0 || end > input.length || start >= end) return false
            for (i in start until end) if (claimed[i]) return false
            return true
        }

        fun claim(range: IntRange, includeConnector: Boolean = true) {
            var s = range.first
            val e = range.last + 1
            if (includeConnector && s > 0) {
                val prefix = input.substring(0, s)
                val conn = LEADING_CONNECTOR_RX.find(prefix)
                if (conn != null && isFree(conn.range.first, s)) {
                    s = conn.range.first
                }
            }
            for (i in s until e) claimed[i] = true
            spans.add(HighlightSpan(s, e))
        }

        var date: LocalDate? = null
        var explicitYear = false
        var weekdayOnly: DayOfWeek? = null
        var isNextWeekday = false
        var time: LocalTime? = null
        var timeIsExplicitAmPmOr24h = false
        var bareHour: Int? = null
        var bareMinute = 0
        var partOfDay: PartOfDay? = null
        var relativeTrigger: LocalDateTime? = null

        // 1. Relative durations ("in 20 min", "after 2h", "in 3 days")
        REL_DURATION_RX.find(input)?.let { m ->
            if (isFree(m.range.first, m.range.last + 1)) {
                val amountToken = m.groupValues[1].lowercase()
                val amount = if (amountToken == "a" || amountToken == "an") 1L else amountToken.toLongOrNull() ?: 1L
                val unit = m.groupValues[2].lowercase()
                relativeTrigger = when {
                    unit.startsWith("m") -> now.plusMinutes(amount)
                    unit.startsWith("h") -> now.plusHours(amount)
                    unit.startsWith("d") -> now.plusDays(amount)
                    unit.startsWith("w") -> now.plusWeeks(amount)
                    else -> null
                }
                if (relativeTrigger != null) {
                    claim(m.range, includeConnector = false)
                }
            }
        }

        // 2. Explicit numeric ISO date (YYYY-MM-DD)
        if (relativeTrigger == null && date == null) {
            ISO_DATE_RX.find(input)?.let { m ->
                if (isFree(m.range.first, m.range.last + 1)) {
                    val y = m.groupValues[1].toIntOrNull()
                    val mo = m.groupValues[2].toIntOrNull()
                    val d = m.groupValues[3].toIntOrNull()
                    if (y != null && mo != null && d != null) {
                        runCatching { LocalDate.of(y, mo, d) }.getOrNull()?.let {
                            date = it
                            explicitYear = true
                            claim(m.range)
                        }
                    }
                }
            }
        }

        // 3. Day + Month ("28 dec", "3rd january")
        if (relativeTrigger == null && date == null) {
            DAY_MONTH_RX.find(input)?.let { m ->
                if (isFree(m.range.first, m.range.last + 1)) {
                    val d = m.groupValues[1].toIntOrNull()
                    val mo = MONTH_MAP[m.groupValues[2].lowercase()]
                    val yStr = m.groupValues[3]
                    if (d != null && mo != null) {
                        val y = yStr.toIntOrNull() ?: now.year
                        explicitYear = yStr.isNotBlank()
                        runCatching { LocalDate.of(y, mo, d) }.getOrNull()?.let {
                            date = if (!explicitYear && it.isBefore(now.toLocalDate())) it.plusYears(1) else it
                            claim(m.range)
                        }
                    }
                }
            }
        }

        // 4. Month + Day ("dec 28", "jan 3rd")
        if (relativeTrigger == null && date == null) {
            MONTH_DAY_RX.find(input)?.let { m ->
                if (isFree(m.range.first, m.range.last + 1)) {
                    val mo = MONTH_MAP[m.groupValues[1].lowercase()]
                    val d = m.groupValues[2].toIntOrNull()
                    val yStr = m.groupValues[3]
                    if (d != null && mo != null) {
                        val y = yStr.toIntOrNull() ?: now.year
                        explicitYear = yStr.isNotBlank()
                        runCatching { LocalDate.of(y, mo, d) }.getOrNull()?.let {
                            date = if (!explicitYear && it.isBefore(now.toLocalDate())) it.plusYears(1) else it
                            claim(m.range)
                        }
                    }
                }
            }
        }

        // 5. Numeric day-first date ("28/12", "28-12-2026")
        if (relativeTrigger == null && date == null) {
            DMY_DATE_RX.find(input)?.let { m ->
                if (isFree(m.range.first, m.range.last + 1)) {
                    val d = m.groupValues[1].toIntOrNull()
                    val mo = m.groupValues[2].toIntOrNull()
                    val yRaw = m.groupValues[3]
                    if (d != null && mo != null && mo in 1..12 && d in 1..31) {
                        val y = when (yRaw.length) {
                            4 -> yRaw.toInt()
                            2 -> 2000 + yRaw.toInt()
                            else -> now.year
                        }
                        explicitYear = yRaw.isNotBlank()
                        runCatching { LocalDate.of(y, mo, d) }.getOrNull()?.let {
                            date = if (!explicitYear && it.isBefore(now.toLocalDate())) it.plusYears(1) else it
                            claim(m.range)
                        }
                    }
                }
            }
        }

        // 6. Relative day anchors
        if (relativeTrigger == null && date == null) {
            DAY_AFTER_TMR_RX.find(input)?.takeIf { isFree(it.range.first, it.range.last + 1) }?.let {
                date = now.toLocalDate().plusDays(2)
                claim(it.range)
            }
        }
        if (relativeTrigger == null && date == null) {
            END_OF_MONTH_RX.find(input)?.takeIf { isFree(it.range.first, it.range.last + 1) }?.let {
                date = YearMonth.from(now.toLocalDate()).atEndOfMonth()
                claim(it.range)
            }
        }
        if (relativeTrigger == null && date == null) {
            THIS_WEEKEND_RX.find(input)?.takeIf { isFree(it.range.first, it.range.last + 1) }?.let {
                date = now.toLocalDate().with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY))
                claim(it.range)
            }
        }
        if (relativeTrigger == null && date == null) {
            NEXT_WEEK_RX.find(input)?.takeIf { isFree(it.range.first, it.range.last + 1) }?.let {
                date = now.toLocalDate().with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                claim(it.range)
            }
        }
        if (relativeTrigger == null && date == null) {
            TOMORROW_RX.find(input)?.takeIf { isFree(it.range.first, it.range.last + 1) }?.let {
                date = now.toLocalDate().plusDays(1)
                claim(it.range)
            }
        }
        if (relativeTrigger == null && date == null) {
            TODAY_RX.find(input)?.takeIf { isFree(it.range.first, it.range.last + 1) }?.let {
                date = now.toLocalDate()
                claim(it.range)
            }
        }
        if (relativeTrigger == null) {
            TONIGHT_RX.find(input)?.takeIf { isFree(it.range.first, it.range.last + 1) }?.let {
                if (date == null) date = now.toLocalDate()
                partOfDay = PartOfDay.TONIGHT
                claim(it.range)
            }
        }
        if (relativeTrigger == null && date == null) {
            LATER_RX.find(input)?.takeIf { isFree(it.range.first, it.range.last + 1) }?.let {
                val base = now.plusHours(2)
                val roundedMin = (ceil(base.minute / 15.0) * 15).toInt()
                relativeTrigger = if (roundedMin >= 60) {
                    base.plusHours(1).withMinute(0).withSecond(0).withNano(0)
                } else {
                    base.withMinute(roundedMin).withSecond(0).withNano(0)
                }
                claim(it.range)
            }
        }

        // 7. Weekdays ("fri", "next monday", "this sunday")
        if (relativeTrigger == null && date == null) {
            WEEKDAY_RX.find(input)?.takeIf { isFree(it.range.first, it.range.last + 1) }?.let { m ->
                val mod = m.groupValues[1].lowercase()
                val dow = DAY_MAP[m.groupValues[2].lowercase()]
                if (dow != null) {
                    weekdayOnly = dow
                    isNextWeekday = mod == "next"
                    date = if (isNextWeekday) {
                        now.toLocalDate().with(TemporalAdjusters.next(dow))
                    } else {
                        now.toLocalDate().with(TemporalAdjusters.nextOrSame(dow))
                    }
                    claim(m.range)
                }
            }
        }

        // 8. Combined bare hour + part-of-day ("3 in the afternoon", "7 evening", "11 night")
        if (relativeTrigger == null && time == null) {
            BARE_HOUR_BEFORE_POD_RX.find(input)?.takeIf { isFree(it.range.first, it.range.last + 1) }?.let { m ->
                val h = m.groupValues[1].toIntOrNull()
                val min = m.groupValues[2].toIntOrNull() ?: 0
                val pod = parsePartOfDay(m.groupValues[3])
                if (h != null && h in 0..23 && min in 0..59 && pod != null) {
                    val resolvedHour = resolveHourWithPartOfDay(h, pod)
                    time = LocalTime.of(resolvedHour, min)
                    partOfDay = pod
                    timeIsExplicitAmPmOr24h = true
                    claim(m.range)
                }
            }
        }

        // 9. Explicit 12h time with AM/PM ("11am", "11:30 pm")
        if (relativeTrigger == null && time == null) {
            EXPLICIT_TIME_RX.find(input)?.takeIf { isFree(it.range.first, it.range.last + 1) }?.let { m ->
                val rawH = m.groupValues[1].toIntOrNull()
                val min = m.groupValues[2].toIntOrNull() ?: 0
                val ampm = m.groupValues[3].lowercase().replace(".", "")
                if (rawH != null && rawH in 1..12 && min in 0..59) {
                    val h24 = when {
                        ampm == "pm" && rawH < 12 -> rawH + 12
                        ampm == "am" && rawH == 12 -> 0
                        else -> rawH
                    }
                    time = LocalTime.of(h24, min)
                    timeIsExplicitAmPmOr24h = true
                    claim(m.range)
                }
            }
        }

        // 10. Explicit 24-hour time ("23:15", "09:30")
        if (relativeTrigger == null && time == null) {
            TIME_24H_RX.find(input)?.takeIf { isFree(it.range.first, it.range.last + 1) }?.let { m ->
                val h = m.groupValues[1].toIntOrNull()
                val min = m.groupValues[2].toIntOrNull()
                if (h != null && min != null) {
                    time = LocalTime.of(h, min)
                    timeIsExplicitAmPmOr24h = true
                    claim(m.range)
                }
            }
        }

        // 11. Half past / quarter past / quarter to ("half past 6", "quarter to 9")
        if (relativeTrigger == null && time == null) {
            HALF_QUARTER_RX.find(input)?.takeIf { isFree(it.range.first, it.range.last + 1) }?.let { m ->
                val rawH = m.groupValues[4].toIntOrNull()
                if (rawH != null && rawH in 1..12) {
                    when {
                        m.groupValues[1].isNotBlank() -> {
                            bareHour = rawH
                            bareMinute = 30
                        }
                        m.groupValues[3].equals("past", ignoreCase = true) -> {
                            bareHour = rawH
                            bareMinute = 15
                        }
                        else -> {
                            bareHour = if (rawH == 1) 12 else rawH - 1
                            bareMinute = 45
                        }
                    }
                    claim(m.range)
                }
            }
        }

        // 12. Bare "at 7" / "at 7:30" (no AM/PM)
        if (relativeTrigger == null && time == null && bareHour == null) {
            BARE_AT_TIME_RX.find(input)?.takeIf { isFree(it.range.first, it.range.last + 1) }?.let { m ->
                val h = m.groupValues[1].toIntOrNull()
                val min = m.groupValues[2].toIntOrNull() ?: 0
                if (h != null && h in 1..23 && min in 0..59) {
                    if (h >= 13) {
                        time = LocalTime.of(h, min)
                        timeIsExplicitAmPmOr24h = true
                    } else {
                        bareHour = h
                        bareMinute = min
                    }
                    claim(m.range)
                }
            }
        }

        // 13. Standalone part of day / named time ("morning", "noon", "evening", "night", "midnight")
        if (relativeTrigger == null) {
            PART_OF_DAY_RX.find(input)?.takeIf { isFree(it.range.first, it.range.last + 1) }?.let { m ->
                val pod = parsePartOfDay(m.groupValues[1])
                if (pod != null) {
                    partOfDay = pod
                    claim(m.range)
                }
            }
        }

        if (relativeTrigger == null && date == null && time == null && bareHour == null && partOfDay == null) {
            return ParsedReminder(input, input.trim(), null, emptyList(), false, null)
        }

        // --- Stage 3 & 4: Resolve final LocalDateTime with context & rollover heuristics ---
        var timeImplied = false
        val trigger: LocalDateTime = if (relativeTrigger != null) {
            relativeTrigger!!.withSecond(0).withNano(0)
        } else {
            val baseDate = date ?: now.toLocalDate()
            val resolvedTime: LocalTime
            var resolvedDate = baseDate

            when {
                time != null -> {
                    resolvedTime = time!!
                }
                bareHour != null -> {
                    val h = bareHour!!
                    val pod = partOfDay
                    if (pod != null) {
                        resolvedTime = LocalTime.of(resolveHourWithPartOfDay(h, pod), bareMinute)
                    } else if (date != null) {
                        // With explicit date and bare hour (e.g. "tomorrow at 8"): prefer daytime 8:00 AM
                        resolvedTime = LocalTime.of(if (h == 12) 12 else h, bareMinute)
                    } else {
                        // Bare hour with no AM/PM and no date: pick nearest upcoming AM/PM within 24h
                        val am = if (h == 12) LocalTime.of(12, bareMinute) else LocalTime.of(h, bareMinute)
                        val pm = if (h == 12) LocalTime.of(0, bareMinute) else LocalTime.of(h + 12, bareMinute)
                        val candAmToday = LocalDateTime.of(now.toLocalDate(), am)
                        val candPmToday = LocalDateTime.of(now.toLocalDate(), pm)
                        val candAmTomorrow = LocalDateTime.of(now.toLocalDate().plusDays(1), am)
                        val candPmTomorrow = LocalDateTime.of(now.toLocalDate().plusDays(1), pm)
                        val best = listOf(candAmToday, candPmToday, candAmTomorrow, candPmTomorrow)
                            .filter { it.isAfter(now.plusMinutes(1)) }
                            .minOrNull() ?: candAmTomorrow
                        resolvedDate = best.toLocalDate()
                        resolvedTime = best.toLocalTime()
                    }
                }
                partOfDay != null -> {
                    timeImplied = true
                    val pod = partOfDay!!
                    if (pod == PartOfDay.MIDNIGHT) {
                        resolvedTime = LocalTime.MIDNIGHT
                        if (date == null) resolvedDate = now.toLocalDate().plusDays(1)
                    } else if (pod == PartOfDay.TONIGHT && baseDate == now.toLocalDate() && !now.toLocalTime().isBefore(pod.defaultTime)) {
                        val bumped = now.plusHours(1)
                        val roundedMin = (ceil(bumped.minute / 30.0) * 30).toInt()
                        val lateDt = if (roundedMin >= 60) {
                            bumped.plusHours(1).withMinute(0).withSecond(0).withNano(0)
                        } else {
                            bumped.withMinute(roundedMin).withSecond(0).withNano(0)
                        }
                        resolvedDate = lateDt.toLocalDate()
                        resolvedTime = lateDt.toLocalTime()
                    } else {
                        resolvedTime = pod.defaultTime
                    }
                }
                else -> {
                    timeImplied = true
                    resolvedTime = LocalTime.of(9, 0)
                }
            }

            var candidate = LocalDateTime.of(resolvedDate, resolvedTime).withSecond(0).withNano(0)

            // Final past-time safety guard
            if (!explicitYear && !candidate.isAfter(now.plusMinutes(1))) {
                candidate = when {
                    weekdayOnly != null -> candidate.plusWeeks(1)
                    date == null && (timeIsExplicitAmPmOr24h || partOfDay != null || bareHour != null) -> candidate.plusDays(1)
                    date != null && partOfDay != null && resolvedDate == now.toLocalDate() -> candidate.plusDays(1)
                    else -> candidate.plusYears(1)
                }
            }
            candidate
        }

        val sortedSpans = spans.sortedBy { it.start }
        val cleanTitle = buildCleanTitle(input, sortedSpans)
        return ParsedReminder(
            rawInput = input,
            cleanTitle = cleanTitle,
            triggerAt = trigger,
            spans = sortedSpans,
            timeImplied = timeImplied,
            displayLabel = formatDisplayLabel(trigger, now.toLocalDate()),
        )
    }

    private fun parsePartOfDay(raw: String): PartOfDay? = when (raw.lowercase()) {
        "morning" -> PartOfDay.MORNING
        "noon", "midday" -> PartOfDay.NOON
        "afternoon" -> PartOfDay.AFTERNOON
        "evening" -> PartOfDay.EVENING
        "tonight", "tonite" -> PartOfDay.TONIGHT
        "night" -> PartOfDay.NIGHT
        "midnight" -> PartOfDay.MIDNIGHT
        else -> null
    }

    private fun resolveHourWithPartOfDay(hour: Int, pod: PartOfDay): Int = when (pod) {
        PartOfDay.NOON -> if (hour == 12) 12 else hour
        PartOfDay.MIDNIGHT -> if (hour == 12) 0 else hour
        PartOfDay.AFTERNOON, PartOfDay.EVENING, PartOfDay.TONIGHT, PartOfDay.NIGHT ->
            if (hour in 1..11) hour + 12 else hour
        PartOfDay.MORNING -> if (hour == 12) 0 else hour
    }

    private fun buildCleanTitle(raw: String, spans: List<HighlightSpan>): String {
        if (spans.isEmpty()) return raw.trim()
        val sb = StringBuilder()
        var cursor = 0
        for (span in spans) {
            if (span.start > cursor) {
                sb.append(raw.substring(cursor, span.start))
            }
            sb.append(' ')
            cursor = maxOf(cursor, span.end)
        }
        if (cursor < raw.length) sb.append(raw.substring(cursor))
        return sb.toString()
            .replace(Regex("""\s+"""), " ")
            .replace(Regex("""\s+(at|on|by|in)\s*$""", RegexOption.IGNORE_CASE), "")
            .trim()
    }

    fun formatTime12h(time: LocalTime): String = time.format(TIME_12H)

    fun formatTime12h(dt: LocalDateTime): String = dt.format(TIME_12H)

    fun formatDisplayLabel(epochMs: Long, today: LocalDate = LocalDate.now(ZONE)): String {
        val dt = Instant.ofEpochMilli(epochMs).atZone(ZONE).toLocalDateTime()
        return formatDisplayLabel(dt, today)
    }

    fun formatDisplayLabel(dt: LocalDateTime, today: LocalDate = LocalDate.now(ZONE)): String {
        val datePart = when (dt.toLocalDate()) {
            today -> "Today"
            today.plusDays(1) -> "Tomorrow"
            else -> if (dt.year == today.year) dt.format(SHORT_DATE) else dt.format(SHORT_DATE_YEAR)
        }
        return "$datePart · ${dt.format(TIME_12H)}"
    }
}
