package com.swpp.licenseplanner.ui.screens

import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalendarLayoutTest {
    @Test fun examDateReservesSpaceBeforeChoosingTheVisibleScheduleCount() {
        assertEquals(1, monthCellEventCapacity(90f, 10, false, 0f, 1f))
        assertEquals(0, monthCellEventCapacity(90f, 10, true, 0f, 1f))
        assertEquals(4, monthCellEventCapacity(70f, 10, false, 1f, 1f))
        assertEquals(1, monthCellEventCapacity(70f, 10, true, 1f, 1f))
    }

    @Test fun overflowTextIsReservedOnlyWhenSchedulesAreActuallyHidden() {
        assertEquals(2, monthCellEventCapacity(94f, 2, false, 0f, 1f))
        assertEquals(1, monthCellEventCapacity(94f, 3, false, 0f, 1f))
        assertEquals(3, monthCellEventCapacity(300f, 10, true, 0f, 1f))
        assertEquals(5, monthCellEventCapacity(300f, 10, true, 1f, 1f))
        assertEquals(0, monthCellEventCapacity(300f, 0, true, 1f, 1f))
    }

    @Test fun compactExamCellFitsItsDateSchedulesAndOverflowAtEveryAnimationFrame() {
        for (frame in 0..32) for (scale in listOf(1f, 1.5f, 2f)) {
            val fraction = frame / 32f
            val height = maxOf(90f, monthCellMinimumHeight(12, true, fraction, scale))
            val visible = monthCellEventCapacity(height, 12, true, fraction, scale)
            val events = minOf(visible, 3) * (23f - 17f * fraction) +
                (visible - minOf(visible, 3)) * fraction * (23f - 17f * fraction)
            org.junit.Assert.assertTrue(monthCellMinimumHeight(12, true, fraction, scale) + events <= height + .01f)
        }
    }

    @Test fun changingTheCalendarViewClearsALocatedSessionsHighlightAndReturnButton() {
        val date = LocalDate.of(2026, 11, 25)
        val calendar = CalendarHomeState(date)
        calendar.locateFromPlan(1, "study-1", date, listOf("plan-detail/1"))
        assertEquals(1 to "study-1", calendar.spotlight)
        assertEquals(CalendarView.Week, calendar.view)

        calendar.show(CalendarView.Day, date)
        assertNull(calendar.spotlight)
        assertNull(calendar.planReturn)

        calendar.locateFromPlan(2, "study-2", date, listOf("plan-detail/2"))
        assertEquals(2 to "study-2", calendar.spotlight)
        calendar.page(1)
        assertNull(calendar.spotlight)
        assertNull(calendar.planReturn)
    }

    @Test fun leapFebruaryHas29DatesInItsMiniMonth() {
        val (february, cells) = miniMonths(2028)[1]

        assertEquals(YearMonth.of(2028, 2), february)
        assertEquals(29, cells.count { it != null })
        assertNull(cells.first())
        assertEquals(LocalDate.of(2028, 2, 29), cells.filterNotNull().last())
        assertEquals(february.atDay(1)..february.atEndOfMonth(), CalendarView.Month.range(february.atDay(29)))
    }

    @Test fun weekStartsOnSundayAcrossTheNewYear() {
        val anchor = LocalDate.of(2027, 1, 1)

        assertEquals(LocalDate.of(2026, 12, 27)..LocalDate.of(2027, 1, 2), CalendarView.Week.range(anchor))
        assertEquals(LocalDate.of(2027, 1, 8), CalendarView.Week.page(anchor, 1))
        assertEquals(LocalDate.of(2026, 12, 25), CalendarView.Week.page(anchor, -1))
    }

    @Test fun periodNavigationUsesTheSelectedUnit() {
        val today = LocalDate.of(2026, 11, 29)

        assertEquals(LocalDate.of(2026, 1, 1)..LocalDate.of(2026, 12, 31), CalendarView.Year.range(today))
        assertEquals(LocalDate.of(2026, 11, 1)..LocalDate.of(2026, 11, 30), CalendarView.Month.range(today))
        assertEquals(today..LocalDate.of(2026, 12, 5), CalendarView.Week.range(today))
        assertEquals(today..today, CalendarView.Day.range(today))
        assertEquals(LocalDate.of(2027, 11, 29), CalendarView.Year.page(today, 1))
        assertEquals(LocalDate.of(2026, 10, 29), CalendarView.Month.page(today, -1))
        assertEquals(LocalDate.of(2026, 11, 30), CalendarView.Day.page(today, 1))
    }

    @Test fun threeOverlappingEventsUseThreeLanesAndAnAdjacentEventStartsANewGroup() {
        val date = LocalDate.of(2026, 11, 29)
        val intervals = listOf(
            date.atTime(19, 30) to date.atTime(20, 30),
            date.atTime(19, 0) to date.atTime(20, 0),
            date.atTime(19, 45) to date.atTime(21, 0),
            date.atTime(21, 0) to date.atTime(22, 0),
        )

        assertEquals(listOf(CalendarLane(1, 0, 3), CalendarLane(0, 1, 3), CalendarLane(2, 2, 3),
            CalendarLane(3, 0, 1)), calendarLanes(intervals))
    }

    @Test fun onlyAHorizontalSwipeOnEmptySpacePagesTheSelectedCalendarView() {
        val date = LocalDate.of(2026, 11, 29)

        assertEquals(0L, calendarSwipePage(-30f, 2f, startsOnItem = false))
        assertEquals(0L, calendarSwipePage(-120f, 2f, startsOnItem = true))
        assertEquals(0L, calendarSwipePage(-60f, 90f, startsOnItem = false))
        val next = calendarSwipePage(-120f, 2f, startsOnItem = false)
        val previous = calendarSwipePage(50f, 0f, startsOnItem = false)
        assertEquals(LocalDate.of(2026, 12, 6), CalendarView.Week.page(date, next))
        assertEquals(LocalDate.of(2026, 11, 22), CalendarView.Week.page(date, previous))
    }

    @Test fun examCountdownUsesTheDateAtDrawerOpen() {
        val exam = LocalDate.of(2026, 11, 29)
        var date = exam.minusDays(3)
        val openDrawer = { examCountdown(exam, date) }

        assertEquals("D-3", openDrawer())
        date = date.plusDays(1)
        assertEquals("D-2", openDrawer())
        assertEquals("D-DAY", examCountdown(exam, exam))
        assertEquals("시험 종료", examCountdown(exam, exam.plusDays(1)))
    }
}
