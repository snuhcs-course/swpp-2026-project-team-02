package com.swpp.licenseplanner.ui.screens

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class CalendarCompletionTest {
    @Test fun browsingAndReturningDoNotCreateSuccessEvents() {
        val state = CalendarHomeState(LocalDate.of(2026, 12, 5))
        state.show(CalendarView.Week, state.anchor)
        state.page(1)
        state.expandAgenda(true)
        assertNull(state.completion)
    }

    @Test fun pendingSuccessSurvivesNavigationAndOldAcknowledgementCannotClearANewerSuccess() {
        val state = CalendarHomeState(LocalDate.of(2026, 12, 5))
        state.complete(CalendarSuccess.PlanCreated)
        val first = requireNotNull(state.completion)
        state.show(CalendarView.Day, state.anchor)
        assertEquals(first, state.completion)
        state.complete(CalendarSuccess.PlanCreated)
        val second = requireNotNull(state.completion)
        assertTrue(second.id > first.id)
        state.consumeCompletion(first.id)
        assertEquals(second, state.completion)
        state.consumeCompletion(second.id)
        assertNull(state.completion)
    }
}
