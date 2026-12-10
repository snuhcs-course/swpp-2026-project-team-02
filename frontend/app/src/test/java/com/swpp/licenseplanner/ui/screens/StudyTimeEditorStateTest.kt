package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class StudyTimeEditorStateTest {
    private val today = LocalDate.of(2026, 11, 18)
    private val monday = StudyAvailability.mondayOf(today)
    private val base = Weekday.entries.associateWith { listOf(WindowSpec(LocalTime.of(18, 0), 120)) }
    private fun state(initial: StudyAvailability = StudyAvailability(base)) =
        StudyTimeEditorState(initial, monday.minusWeeks(1), monday.plusWeeks(3), today)

    @Test fun startsAtCurrentWeekWithExactSavedWindowsIncludingLegacyReplacement() {
        val exact = mapOf(Weekday.MONDAY to listOf(WindowSpec(LocalTime.of(17, 55), 65)))
        val initial = StudyAvailability(exact, mapOf(monday to emptyMap(), monday.plusWeeks(1) to base))
        val state = state(initial)
        assertEquals(monday, state.week)
        assertEquals(initial, state.form.studyAvailability)
        state.showWeek(monday.plusWeeks(1))
        assertEquals(base, state.form.studyAvailability.weekFor(monday.plusWeeks(1)))
    }

    @Test fun addingAndRestingAWeekLeavesTheOtherWeeksAndOriginalUnchanged() {
        val original = StudyAvailability(base)
        val state = state(original)
        state.paint(monday, AvailabilityBrush.Add, mapOf(Weekday.TUESDAY to setOf(42, 43)), true)
        state.paint(monday, AvailabilityBrush.Exclude, mapOf(Weekday.WEDNESDAY to setOf(36, 37)), true)
        val edited = state.form.studyAvailability
        assertTrue(edited.fitsOneWindow(monday.plusDays(1).atTime(21, 0), monday.plusDays(1).atTime(22, 0)))
        assertFalse(edited.fitsOneWindow(monday.plusDays(2).atTime(18, 0), monday.plusDays(2).atTime(19, 0)))
        assertEquals(base, edited.weekFor(monday.plusWeeks(1)))
        assertEquals(emptyMap<LocalDate, WeekWindows>(), original.overrides)
    }

    @Test fun undoRestoresTheWholeStrokeAndRetainsOtherLayers() {
        val state = state()
        state.paint(monday, AvailabilityBrush.Add, mapOf(Weekday.TUESDAY to setOf(42)), true)
        val before = state.form.paintState()
        state.paint(monday, AvailabilityBrush.Exclude, mapOf(Weekday.MONDAY to setOf(36, 37), Weekday.FRIDAY to setOf(38, 39)), true)
        assertNotEquals(before, state.form.paintState())
        state.restore(before)
        assertEquals(before, state.form.paintState())
    }

    @Test fun erasingSavedExclusionRestoresOnlyThatWeeksOriginalBase() {
        val initial = StudyAvailability(base, mapOf(monday to base - Weekday.WEDNESDAY))
        val state = state(initial)
        state.paint(monday, AvailabilityBrush.Exclude, mapOf(Weekday.WEDNESDAY to setOf(36, 37)), false)
        val restored = state.form.studyAvailability.weekFor(monday).getValue(Weekday.WEDNESDAY)
        assertEquals(listOf(WindowSpec(LocalTime.of(18, 0), 60)), restored)
        assertEquals(base, state.form.studyAvailability.weekFor(monday.plusWeeks(1)))
    }

    @Test fun preciseWindowChangesRejectStaleTargetsWithoutLosingOtherTimes() {
        val state = state()
        val target = requireNotNull(state.capture(Weekday.MONDAY, 0, null))
        assertEquals(emptyList<Weekday>(), state.apply(target, LocalTime.of(17, 55), 65, emptySet()))
        assertEquals(listOf(WindowSpec(LocalTime.of(17, 55), 65)), state.form.studyAvailability.base[Weekday.MONDAY])
        assertNull(state.apply(target, LocalTime.of(10, 0), 60, emptySet()))
        assertEquals(base[Weekday.TUESDAY], state.form.studyAvailability.base[Weekday.TUESDAY])
    }

    @Test fun navigatingOrPaintingOutsideThePreparationWeeksDoesNothing() {
        val state = state()
        val before = state.form
        state.showWeek(monday.plusYears(1))
        state.paint(monday.plusYears(1), AvailabilityBrush.Add, mapOf(Weekday.MONDAY to setOf(42)), true)
        assertEquals(monday, state.week)
        assertEquals(before, state.form)
    }
}
