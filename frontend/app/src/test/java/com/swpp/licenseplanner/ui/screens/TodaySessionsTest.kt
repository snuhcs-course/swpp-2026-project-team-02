package com.swpp.licenseplanner.ui.screens

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TodaySessionsTest {
    @Test fun todaysOverlapsRemainMarkedWithoutIncludingPastDaysOrPreviews() {
        val today = LocalDate.of(2026, 12, 4)
        val start = today.atTime(18, 0)
        val first = CalendarEntry(2, "one", "함수와 데이터 관리", start, start.plusHours(1))
        val second = first.copy(planOrdinal = 5, id = "two")
        val separate = first.copy(id = "later", start = start.plusHours(1), end = start.plusHours(2))
        val past = first.copy(id = "past", start = start.minusDays(1), end = start.minusDays(1).plusHours(1))
        val preview = separate.copy(planOrdinal = 6, id = "preview", preview = true)

        val shown = todayCalendarEntries(listOf(first, second, separate, past, preview), today)

        assertEquals(setOf("one", "two", "later"), shown.map { it.id }.toSet())
        assertTrue(shown.single { it.id == "one" }.conflict)
        assertTrue(shown.single { it.id == "two" }.conflict)
        assertFalse(shown.single { it.id == "later" }.conflict)
    }
}
