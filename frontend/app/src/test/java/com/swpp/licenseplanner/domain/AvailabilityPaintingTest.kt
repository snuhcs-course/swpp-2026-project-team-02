package com.swpp.licenseplanner.domain

import com.swpp.licenseplanner.TestFixtures
import com.swpp.licenseplanner.data.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class AvailabilityPaintingTest {
    private val monday = LocalDate.of(2031, 3, 3)
    private val base = Weekday.entries.associateWith { day -> DayAvailability.of(if (day == Weekday.MONDAY)
        listOf(WindowSpec(LocalTime.of(18, 0), 120)) else emptyList()) }
    private val form = TestFixtures.completeState(start = monday, exam = monday.plusWeeks(4), availability = base)
    private val monday18 = mapOf(Weekday.MONDAY to setOf(36))
    private val tuesday18 = mapOf(Weekday.TUESDAY to setOf(36))
    private fun PlanFormState.paint(brush: AvailabilityBrush, cells: Map<Weekday, Set<Int>>, value: Boolean = true) =
        paintAvailability(this, monday, brush, cells, value)

    @Test fun paletteCyclesWithoutEditingAnyLayer() {
        assertEquals(AvailabilityBrush.Add, AvailabilityBrush.Weekly.next())
        assertEquals(AvailabilityBrush.Exclude, AvailabilityBrush.Add.next())
        assertEquals(AvailabilityBrush.Weekly, AvailabilityBrush.Exclude.next())
    }

    @Test fun restCanBePaintedOnEmptyCellsAndErasedWithoutChangingStudyWindows() {
        val painted = form.paint(AvailabilityBrush.Exclude, tuesday18)
        assertEquals(form.availability, painted.availability)
        assertEquals(form.availabilityOverrides, painted.availabilityOverrides)
        assertEquals(listOf(WindowSpec(LocalTime.of(18, 0), 30)), painted.availabilityRest.getValue(monday).getValue(Weekday.TUESDAY).windows())
        assertEquals(form, painted.paint(AvailabilityBrush.Exclude, tuesday18, false))
    }

    @Test fun restIsResolvedForSchedulingOnlyAndOnlyInItsOwnWeek() {
        val painted = form.paint(AvailabilityBrush.Exclude, monday18)
        assertEquals(form.availability, painted.availability)
        assertTrue(painted.availabilityOverrides.isEmpty())
        assertFalse(painted.studyAvailability.fitsOneWindow(monday.atTime(18, 0), monday.atTime(18, 30)))
        assertTrue(painted.studyAvailability.fitsOneWindow(monday.atTime(18, 30), monday.atTime(20, 0)))
        assertTrue(painted.studyAvailability.fitsOneWindow(monday.plusWeeks(1).atTime(18, 0), monday.plusWeeks(1).atTime(20, 0)))
        val mapped = (RequestMapper.map(painted) as MappingResult.Ready).request
        assertEquals(painted.studyAvailability, AvailabilityWire.context(mapped))
    }

    @Test fun redStrokeInAReplacedWeekStaysRedAndClearsTheTouchedRestOnly() {
        val blue = form.paint(AvailabilityBrush.Add, tuesday18)
        val gray = blue.paint(AvailabilityBrush.Exclude, monday18 + tuesday18)
        val red = gray.paint(AvailabilityBrush.Weekly, tuesday18)
        assertEquals(red.availability[Weekday.TUESDAY], red.availabilityOverrides.getValue(monday)[Weekday.TUESDAY])
        assertTrue(red.availabilityRest.getValue(monday).getValue(Weekday.TUESDAY).windows().isEmpty())
        assertTrue(red.availabilityRest.getValue(monday).getValue(Weekday.MONDAY).windows().isNotEmpty())
        assertTrue(red.studyAvailability.fitsOneWindow(monday.plusDays(1).atTime(18, 0), monday.plusDays(1).atTime(18, 30)))
        assertTrue(gray.paint(AvailabilityBrush.Weekly, monday18).availabilityRest.getValue(monday).getValue(Weekday.MONDAY).windows().isEmpty())
    }

    @Test fun restAlsoMasksBlueAndPreviousDayOvernightStudyThenUndoRestoresAllLayers() {
        val blue = form.paint(AvailabilityBrush.Add, tuesday18)
        val before = blue.paintState()
        val gray = blue.paint(AvailabilityBrush.Exclude, tuesday18)
        assertFalse(gray.studyAvailability.fitsOneWindow(monday.plusDays(1).atTime(18, 0), monday.plusDays(1).atTime(18, 30)))
        assertEquals(blue, before.restore(gray))
        val overnight = form.copy(availability = base + (Weekday.MONDAY to DayAvailability.of(listOf(WindowSpec(LocalTime.of(23, 0), 180)))))
            .paint(AvailabilityBrush.Exclude, mapOf(Weekday.TUESDAY to setOf(0)))
        assertFalse(overnight.studyAvailability.fitsOneWindow(monday.plusDays(1).atStartOfDay(), monday.plusDays(1).atTime(0, 30)))
        assertTrue(overnight.studyAvailability.fitsOneWindow(monday.plusDays(1).atTime(0, 30), monday.plusDays(1).atTime(2, 0)))
    }

    @Test fun restAndOtherPaintLayersSurviveSavingAndResumingDraft() {
        val painted = form.paint(AvailabilityBrush.Add, tuesday18).paint(AvailabilityBrush.Exclude, monday18 + tuesday18)
        val draft = CreationDraft(painted, CreationStep.AVAILABILITY, availabilityWeek = monday)
        assertTrue(draft.isValid)
        val snapshot = PlanSnapshot.EMPTY.copy(creationDraft = draft)
        val scope = PlanStorageScope.of(true, "")
        val restored = PlanSnapshotCodec.decode(PlanSnapshotCodec.encode(snapshot, scope), scope) as PlanStoreLoad.Loaded
        assertEquals(snapshot, restored.snapshot)
    }
}
