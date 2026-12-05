package com.swpp.licenseplanner.ui.screens

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class CalendarZoomTest {
    @Test fun selectedColumnExpandsContinuouslyFromWeekToDay() {
        val week = calendarZoomColumn(2, 7, 2, 0f)
        val middle = calendarZoomColumn(2, 7, 2, .5f)
        val day = calendarZoomColumn(2, 7, 2, 1f)
        assertEquals(2f / 7, week.left, .0001f)
        assertEquals(1f / 7, week.width, .0001f)
        assertEquals(1f / 7, middle.left, .0001f)
        assertEquals(4f / 7, middle.width, .0001f)
        assertEquals(0f, day.left, .0001f)
        assertEquals(1f, day.width, .0001f)
        val neighbor = calendarZoomColumn(3, 7, 2, .5f)
        assertEquals(middle.left + middle.width, neighbor.left, .0001f)
    }
    @Test fun horizontalPinchUsesOppositeDirectionsAndIgnoresSmallGestures() {
        assertEquals(1, calendarHorizontalZoom(true, 200f, 500f, 48f))
        assertEquals(-1, calendarHorizontalZoom(false, 500f, 200f, 48f))
        assertEquals(0, calendarHorizontalZoom(false, 500f, 480f, 48f))
        assertEquals(0, calendarHorizontalZoom(false, 200f, 500f, 48f))
        assertEquals(0, calendarHorizontalZoom(true, 500f, 200f, 48f))
    }
    @Test fun keepsScaleInReadableRange() {
        assertEquals(.6f, calendarTimeScale(.2f), .001f)
        assertEquals(2.5f, calendarTimeScale(4f), .001f)
        assertEquals(1.4f, calendarTimeScale(1.4f), .001f)
    }

    @Test fun preservesFocalTimeAndAccountsForFingerMovement() {
        assertEquals(1300, calendarZoomScroll(600, 100f, 100f, 2f))
        assertEquals(1250, calendarZoomScroll(600, 100f, 150f, 2f))
        assertEquals(0, calendarZoomScroll(0, 100f, 200f, .6f))
    }

    @Test fun horizontalZoomChoosesDateColumnAndClampsToWeek() {
        val first = LocalDate.of(2026, 12, 6)
        val dates = (0L..6L).map(first::plusDays)
        assertEquals(first.plusDays(2), calendarZoomDate(dates, 290f, 750f, 40f, 10f))
        assertEquals(first, calendarZoomDate(dates, 0f, 750f, 40f, 10f))
        assertEquals(first.plusDays(6), calendarZoomDate(dates, 800f, 750f, 40f, 10f))
    }
}
