package com.swpp.licenseplanner.ui.screens

import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class CalendarInitialTimeTest {
    private val day = LocalDate.of(2026, 12, 10)
    private val now = day.atTime(14, 30)
    private fun entry(date: LocalDate, hour: Int, allDay: Boolean = false) =
        CalendarEntry(1, "$date-$hour", "Study", date.atTime(hour, 30), date.atTime(hour + 1, 30), allDay = allDay)

    @Test fun dayStartsAnHourBeforeItsFirstTimedEntry() {
        assertEquals(17 * 60 + 30, calendarInitialTimeMinute(day..day,
            listOf(entry(day, 20), entry(day, 18), entry(day.minusDays(1), 8), entry(day, 0, true)), now))
    }

    @Test fun weekUsesTheEarliestTimeOfDayAcrossAllVisibleDates() {
        assertEquals(8 * 60 + 30, calendarInitialTimeMinute(day..day.plusDays(6),
            listOf(entry(day, 18), entry(day.plusDays(2), 9)), now))
    }

    @Test fun overnightEventStartsAtMidnightOnTheNextDay() {
        val overnight = CalendarEntry(1, "overnight", "Study", day.minusDays(1).atTime(23, 0), day.atTime(1, 0))
        assertEquals(0, calendarInitialTimeMinute(day..day, listOf(overnight), now))
    }

    @Test fun emptyDatesUseCurrentTimeOrNineInTheMorning() {
        assertEquals(13 * 60 + 30, calendarInitialTimeMinute(day..day, emptyList(), now))
        assertEquals(9 * 60, calendarInitialTimeMinute(day.plusDays(1)..day.plusDays(1), emptyList(), now))
    }
    @Test fun pagingDaysUsesEachDestinationsSchedule() {
        val entries = listOf(entry(day.minusDays(1), 8), entry(day, 18), entry(day.plusDays(1), 10))
        val previous = CalendarView.Day.page(day, -1)
        val next = CalendarView.Day.page(day, 1)
        assertEquals(7 * 60 + 30, calendarInitialTimeMinute(previous..previous, entries, now))
        assertEquals(9 * 60 + 30, calendarInitialTimeMinute(next..next, entries, now))
    }

    @Test fun pagingWeeksExcludesSchedulesFromTheOldWeek() {
        val entries = listOf(entry(day.minusWeeks(1), 7), entry(day, 18), entry(day.plusWeeks(1), 11))
        val previous = CalendarView.Week.page(day, -1)
        val next = CalendarView.Week.page(day, 1)
        assertEquals(6 * 60 + 30, calendarInitialTimeMinute(CalendarView.Week.range(previous), entries, now))
        assertEquals(10 * 60 + 30, calendarInitialTimeMinute(CalendarView.Week.range(next), entries, now))
    }

}
