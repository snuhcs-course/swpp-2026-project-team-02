package com.swpp.licenseplanner.ui.screens

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class CalendarLocationTest {
    private val date = LocalDate.of(2031, 3, 3)
    private val entry = CalendarEntry(1, "one", "학습", date.atTime(18, 0), date.atTime(19, 0))
    @Test fun dismissClearsBothHighlightAndReturnRoutes() {
        val state = CalendarHomeState(date)
        state.locate(entry)
        assertTrue(state.conflictReturn)
        assertNotNull(state.spotlight)
        val revision = state.locationRevision
        state.dismissLocation()
        assertNull(state.spotlight)
        assertFalse(state.conflictReturn)
        assertNull(state.planReturn)
        assertTrue(state.locationRevision > revision)
        state.locateFromPlan(1, "one", date, listOf("plan/1"))
        state.dismissLocation()
        assertNull(state.planReturn)
    }
    @Test fun pagingAndReturningToCalendarDoNotKeepOldLocation() {
        val state = CalendarHomeState(date)
        state.locate(entry)
        state.page(1)
        assertNull(state.spotlight)
        assertFalse(state.conflictReturn)
        state.locate(entry)
        state.show(CalendarView.Month, date)
        assertFalse(state.conflictReturn)
        assertNull(state.spotlight)
    }
}
