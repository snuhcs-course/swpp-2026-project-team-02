package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.domain.*
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarPreferredTimesTest {
    private val monday = LocalDate.of(2026, 12, 7)
    private fun window(start: String, minutes: Int) = WindowSpec(LocalTime.parse(start), minutes)

    @Test fun clipsOvernightWindowsToEachDate() {
        val availability = StudyAvailability(mapOf(Weekday.MONDAY to listOf(window("23:00", 90))))
        assertEquals(listOf(FreeTimeBand(1380, 1440)), calendarPreferredBands(availability, monday))
        assertEquals(listOf(FreeTimeBand(0, 30)), calendarPreferredBands(availability, monday.plusDays(1)))
    }

    @Test fun usesEffectiveWeekIncludingEmptyReplacementAndAddedWindows() {
        val availability = StudyAvailability(mapOf(Weekday.MONDAY to listOf(window("18:00", 60))),
            mapOf(monday to emptyMap(), monday.plusWeeks(1) to mapOf(Weekday.MONDAY to listOf(window("20:00", 120)))))
        assertTrue(calendarPreferredBands(availability, monday).isEmpty())
        assertEquals(listOf(FreeTimeBand(1200, 1320)), calendarPreferredBands(availability, monday.plusWeeks(1)))
        assertEquals(listOf(FreeTimeBand(1080, 1140)), calendarPreferredBands(availability, monday.plusWeeks(2)))
    }

    @Test fun mergesTouchingWindowsAndHandlesNoActiveMove() {
        val availability = StudyAvailability(mapOf(Weekday.MONDAY to listOf(window("18:00", 60), window("19:00", 60))))
        assertEquals(listOf(FreeTimeBand(1080, 1200)), calendarPreferredBands(availability, monday))
        assertTrue(calendarPreferredBands(null, monday).isEmpty())
    }
}
