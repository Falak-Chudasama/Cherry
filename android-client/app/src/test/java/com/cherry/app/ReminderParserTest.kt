package com.cherry.app.reminders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class ReminderParserTest {

    @Test
    fun lateNight11amRollsToTomorrow() {
        val now = LocalDateTime.of(2026, 12, 25, 23, 40)
        val res = ReminderParser.parse("Call the guy 11am", now)
        assertEquals("Call the guy", res.cleanTitle)
        assertEquals(LocalDateTime.of(2026, 12, 26, 11, 0), res.triggerAt)
        assertEquals("Tomorrow · 11:00 AM", res.displayLabel)
    }

    @Test
    fun explicitConnectorStrippedCleanly() {
        val now = LocalDateTime.of(2026, 12, 25, 9, 0)
        val res = ReminderParser.parse("Submit report at 4:30 pm", now)
        assertEquals("Submit report", res.cleanTitle)
        assertEquals(LocalDateTime.of(2026, 12, 25, 16, 30), res.triggerAt)
    }

    @Test
    fun bareHourWithAfternoonPartOfDay() {
        val now = LocalDateTime.of(2026, 12, 25, 10, 0)
        val res = ReminderParser.parse("Dentist 3 in the afternoon", now)
        assertEquals("Dentist", res.cleanTitle)
        assertEquals(LocalDateTime.of(2026, 12, 25, 15, 0), res.triggerAt)
    }

    @Test
    fun bareHourWithEveningPartOfDay() {
        val now = LocalDateTime.of(2026, 12, 25, 11, 0)
        val res = ReminderParser.parse("Gym 7 evening", now)
        assertEquals("Gym", res.cleanTitle)
        assertEquals(LocalDateTime.of(2026, 12, 25, 19, 0), res.triggerAt)
    }

    @Test
    fun bareHourWithNightPartOfDay() {
        val now = LocalDateTime.of(2026, 12, 25, 14, 0)
        val res = ReminderParser.parse("Read book 11 night", now)
        assertEquals("Read book", res.cleanTitle)
        assertEquals(LocalDateTime.of(2026, 12, 25, 23, 0), res.triggerAt)
    }

    @Test
    fun bareHourPicksNearestUpcomingPm() {
        val now = LocalDateTime.of(2026, 12, 25, 10, 0)
        val res = ReminderParser.parse("Take meds at 8", now)
        assertEquals("Take meds", res.cleanTitle)
        assertEquals(LocalDateTime.of(2026, 12, 25, 20, 0), res.triggerAt)
    }

    @Test
    fun bareHourPicksNearestUpcomingAmNextDay() {
        val now = LocalDateTime.of(2026, 12, 25, 22, 0)
        val res = ReminderParser.parse("Take meds at 8", now)
        assertEquals("Take meds", res.cleanTitle)
        assertEquals(LocalDateTime.of(2026, 12, 26, 8, 0), res.triggerAt)
    }

    @Test
    fun noonDefaultAndRollover() {
        val morningNow = LocalDateTime.of(2026, 12, 25, 10, 0)
        assertEquals(
            LocalDateTime.of(2026, 12, 25, 12, 0),
            ReminderParser.parse("Standup noon", morningNow).triggerAt,
        )
        val afternoonNow = LocalDateTime.of(2026, 12, 25, 14, 0)
        assertEquals(
            LocalDateTime.of(2026, 12, 26, 12, 0),
            ReminderParser.parse("Standup noon", afternoonNow).triggerAt,
        )
    }

    @Test
    fun morningEveningAndMidnightDefaults() {
        val now = LocalDateTime.of(2026, 12, 25, 6, 0)
        assertEquals(LocalTimeOf(9, 0), ReminderParser.parse("Email tomorrow morning", now).triggerAt?.toLocalTime())
        assertEquals(LocalTimeOf(19, 0), ReminderParser.parse("Walk evening", now).triggerAt?.toLocalTime())
        assertEquals(LocalDateTime.of(2026, 12, 26, 0, 0), ReminderParser.parse("Deploy midnight", now).triggerAt)
    }

    @Test
    fun relativeDurationMinutesAndHours() {
        val now = LocalDateTime.of(2026, 12, 25, 20, 40)
        val res = ReminderParser.parse("Laundry in 45m", now)
        assertEquals("Laundry", res.cleanTitle)
        assertEquals(LocalDateTime.of(2026, 12, 25, 21, 25), res.triggerAt)
    }

    @Test
    fun weekdayPassedTodayRollsToNextWeek() {
        // Dec 25, 2026 is Friday
        val now = LocalDateTime.of(2026, 12, 25, 17, 0)
        val res = ReminderParser.parse("Submit report fri 4pm", now)
        assertEquals("Submit report", res.cleanTitle)
        assertEquals(LocalDateTime.of(2027, 1, 1, 16, 0), res.triggerAt)
    }

    @Test
    fun dayFirstNumericDate() {
        val now = LocalDateTime.of(2026, 12, 25, 10, 0)
        val res = ReminderParser.parse("Pay bill 28/12", now)
        assertEquals("Pay bill", res.cleanTitle)
        assertEquals(LocalDateTime.of(2026, 12, 28, 9, 0), res.triggerAt)
    }

    @Test
    fun monthDayInPastRollsToNextYear() {
        val now = LocalDateTime.of(2026, 12, 25, 10, 0)
        val res = ReminderParser.parse("Dentist 15 jan", now)
        assertEquals("Dentist", res.cleanTitle)
        assertEquals(LocalDateTime.of(2027, 1, 15, 9, 0), res.triggerAt)
    }

    @Test
    fun tonitePast7pmStaysTonight() {
        val now = LocalDateTime.of(2026, 12, 25, 21, 10)
        val res = ReminderParser.parse("Check mail tonite", now)
        assertEquals("Check mail", res.cleanTitle)
        assertEquals(LocalDateTime.of(2026, 12, 25, 22, 30), res.triggerAt)
    }

    @Test
    fun time24hFormatsAs12hAmPm() {
        val now = LocalDateTime.of(2026, 12, 25, 10, 0)
        val res = ReminderParser.parse("Backup 23:15", now)
        assertEquals("Today · 11:15 PM", res.displayLabel)
    }

    @Test
    fun halfPastAndQuarterTo() {
        val now = LocalDateTime.of(2026, 12, 25, 10, 0)
        val half = ReminderParser.parse("Tea half past 6", now)
        assertEquals(LocalDateTime.of(2026, 12, 25, 18, 30), half.triggerAt)
        val qtr = ReminderParser.parse("Standup quarter to 9", now)
        assertEquals(LocalDateTime.of(2026, 12, 25, 20, 45), qtr.triggerAt)
    }

    @Test
    fun noDateReturnsNullTriggerAndOriginalTitle() {
        val now = LocalDateTime.of(2026, 12, 25, 10, 0)
        val res = ReminderParser.parse("Stand up meeting", now)
        assertNull(res.triggerAt)
        assertEquals("Stand up meeting", res.cleanTitle)
        assertTrue(res.spans.isEmpty())
    }

    @Test
    fun spansCoverMatchedSubstring() {
        val input = "Call guy tomorrow at 11am"
        val res = ReminderParser.parse(input, LocalDateTime.of(2026, 12, 25, 10, 0))
        assertNotNull(res.triggerAt)
        assertTrue(res.spans.isNotEmpty())
        assertEquals("Call guy", res.cleanTitle)
    }

    private fun LocalTimeOf(h: Int, m: Int) = java.time.LocalTime.of(h, m)
}
