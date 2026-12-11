package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class AvailabilityWeekDisplayTest {
    private val sunday = LocalDate.of(2026, 12, 13)
    private val form = PlanFormState(preparationStart = sunday.minusDays(6), examDate = sunday.plusDays(14),
        availability = Weekday.entries.associateWith { DayAvailability() })

    @Test fun datesAndWeekdayColumnsAreChronologicalStartingOnSunday() {
        assertEquals(listOf("일", "월", "화", "수", "목", "금", "토"), availabilityDisplayDays.map { it.label })
        assertEquals((0L..6L).map(sunday::plusDays), availabilityDisplayDays.map { availabilityDisplayDate(sunday, it) })
        assertEquals(sunday, availabilitySunday(sunday.plusDays(6)))
        assertEquals(sunday, availabilityDisplayWeeks(form.copy(preparationStart = sunday)).first())
        assertEquals(sunday.plusDays(7), availabilityDisplayWeeks(form).last())
    }

    @Test fun sundayAndMondayExceptionsKeepTheirActualStoredWeek() {
        val touched = mapOf(Weekday.SUNDAY to setOf(36), Weekday.MONDAY to setOf(38))
        for (brush in listOf(AvailabilityBrush.Add, AvailabilityBrush.Exclude)) {
            val changed = paintDisplayedAvailability(form, sunday, brush, touched, true)
            val layers = if (brush == AvailabilityBrush.Add) changed.availabilityOverrides else changed.availabilityRest
            assertEquals(setOf(sunday.minusDays(6), sunday.plusDays(1)), layers.keys)
            assertTrue(layers.getValue(sunday.minusDays(6)).getValue(Weekday.SUNDAY).windows().isNotEmpty())
            assertTrue(layers.getValue(sunday.plusDays(1)).getValue(Weekday.SUNDAY).windows().isEmpty())
            assertTrue(layers.getValue(sunday.plusDays(1)).getValue(Weekday.MONDAY).windows().isNotEmpty())
            assertEquals(form.paintState(), form.paintState().restore(changed).paintState())
            val erased = paintDisplayedAvailability(changed, sunday, brush, touched, false)
            assertTrue(erased.availabilityOverrides.values.all { days -> days.values.all { it.windows().isEmpty() } })
            assertTrue(erased.availabilityRest.isEmpty())
        }
    }

    @Test fun weeklySundayIsEditableEvenWhenTheFirstDisplayedSundayPrecedesPreparation() {
        val start = form.preparationStart
        val changed = paintDisplayedAvailability(form, availabilitySunday(start), AvailabilityBrush.Weekly,
            mapOf(Weekday.SUNDAY to setOf(36)), true)
        assertEquals(18, changed.availability.getValue(Weekday.SUNDAY).windows().single().start.hour)
        assertTrue(changed.availability.getValue(Weekday.MONDAY).windows().isEmpty())
        assertTrue(changed.availabilityOverrides.isEmpty())
    }
}
