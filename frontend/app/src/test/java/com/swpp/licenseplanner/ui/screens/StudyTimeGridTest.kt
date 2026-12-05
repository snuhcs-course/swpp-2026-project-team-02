package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.domain.DayAvailability
import com.swpp.licenseplanner.domain.WeekSource
import com.swpp.licenseplanner.domain.Weekday
import com.swpp.licenseplanner.domain.WindowSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class StudyTimeGridTest {
    @Test fun brushesOnlyEditTheirOwnLayer() {
        assertFalse(brushSelected(TimeBrush.Add, true, true))
        assertTrue(brushSelected(TimeBrush.Exclude, true, false))
        assertTrue(brushValue(TimeBrush.Add, true, true, false))
        assertFalse(brushValue(TimeBrush.Exclude, false, false, true))
        assertTrue(brushValue(TimeBrush.Add, false, false, true))
        assertFalse(brushValue(TimeBrush.Add, false, true, false))
        assertFalse(brushValue(TimeBrush.Exclude, true, true, true))
        assertTrue(brushValue(TimeBrush.Exclude, true, false, false))
    }
    private fun window(hour: Int, minute: Int, duration: Int) = WindowSpec(LocalTime.of(hour, minute), duration)

    /** The cell index of the half hour starting at [hour]:[minute]. */
    private fun cell(hour: Int, minute: Int = 0) = (hour * 60 + minute) / 30

    private fun stroke(stored: List<WindowSpec>, paint: Set<Int> = emptySet(), erase: Set<Int> = emptySet()): List<WindowSpec> {
        val before = gridCells(stored)
        val after = before.copyOf()
        paint.forEach { after[it] = true }
        erase.forEach { after[it] = false }
        return strokeWindows(stored, before, after)
    }

    @Test fun strokeElsewhereKeepsMinutePreciseWindow() {
        val result = stroke(listOf(window(19, 10, 70)), paint = setOf(cell(10)))
        assertEquals(listOf(window(10, 0, 30), window(19, 10, 70)), result)
    }

    @Test fun eraseTrimsExactlyAtTheCellEdge() {
        assertEquals(listOf(window(19, 30, 50)), stroke(listOf(window(19, 10, 70)), erase = setOf(cell(19))))
    }

    @Test fun overnightWindowKeepsItsSpillAfterStrokeElsewhere() {
        val stored = listOf(window(10, 0, 60), window(22, 0, 180))
        val result = stroke(stored, paint = setOf(cell(14)))
        assertEquals(listOf(window(10, 0, 60), window(14, 0, 30), window(22, 0, 180)), result)
    }

    @Test fun eraseInTheMiddleOfAnOvernightWindowKeepsTheSpill() {
        val result = stroke(listOf(window(22, 0, 180)), erase = setOf(cell(22, 30)))
        assertEquals(listOf(window(22, 0, 30), window(23, 0, 120)), result)
    }

    @Test fun eraseOfTheCellTouchingMidnightDropsTheSpill() {
        val result = stroke(listOf(window(22, 0, 180)), erase = setOf(cell(23, 30)))
        assertEquals(listOf(window(22, 0, 90)), result)
    }

    @Test fun paintTouchingAWindowMergesWithIt() {
        val result = stroke(listOf(window(19, 10, 50)), paint = setOf(cell(20)))
        assertEquals(listOf(window(19, 10, 80)), result)
    }

    @Test fun paintBridgingTwoWindowsMergesThemAndKeepsTheOthers() {
        val stored = listOf(window(9, 0, 30), window(10, 0, 30), window(12, 15, 30))
        val result = stroke(stored, paint = setOf(cell(9, 30)))
        assertEquals(listOf(window(9, 0, 90), window(12, 15, 30)), result)
    }

    @Test fun fullyPaintedDayIsCutAtOneMinuteShortOfADay() {
        val result = stroke(listOf(window(0, 0, 1439)), paint = setOf(cell(23, 30)))
        assertEquals(listOf(window(0, 0, 1439)), result)
        val rest = stroke(listOf(window(0, 0, 23 * 60 + 30)), paint = setOf(cell(23, 30)))
        assertEquals(listOf(window(0, 0, 1439)), rest)
    }

    @Test fun strokeOverPaintedCellsReturnsTheInput() {
        val stored = listOf(window(19, 10, 70), window(22, 0, 180))
        val before = gridCells(stored)
        assertEquals(stored, strokeWindows(stored, before, before.copyOf()))
        val painted = before.copyOf().also { it[cell(19)] = true }
        assertEquals(stored, strokeWindows(stored, before, painted))
    }

    @Test fun commitHoldsOnlyTheDaysWithAFlippedCell() {
        val days = mapOf(
            Weekday.MONDAY to DayAvailability.of(listOf(window(19, 10, 70))),
            Weekday.TUESDAY to DayAvailability.of(listOf(window(8, 5, 40))),
        )
        val before = Weekday.entries.associateWith { gridCells(days[it]?.windows().orEmpty()) }
        val after = before.mapValues { it.value.copyOf() }
        after.getValue(Weekday.MONDAY)[cell(10)] = true
        after.getValue(Weekday.WEDNESDAY)[cell(5)] = true
        after.getValue(Weekday.TUESDAY)[cell(8)] = true // already painted: nothing flips
        val commit = strokeCommit(days, before, after)
        assertEquals(setOf(Weekday.MONDAY, Weekday.WEDNESDAY), commit.keys)
        assertEquals(listOf(window(10, 0, 30), window(19, 10, 70)), commit.getValue(Weekday.MONDAY))
        assertEquals(listOf(window(5, 0, 30)), commit.getValue(Weekday.WEDNESDAY))
    }

    private val weekA = LocalDate.of(2026, 12, 7)
    private val weekB = LocalDate.of(2026, 12, 14)
    private val base = mapOf(Weekday.MONDAY to DayAvailability.of(listOf(window(19, 10, 70))))

    private fun committed(days: Map<Weekday, DayAvailability>) =
        mapOf(Weekday.MONDAY to strokeWindows(days.getValue(Weekday.MONDAY).windows(), gridCells(days.getValue(Weekday.MONDAY).windows()),
            gridCells(days.getValue(Weekday.MONDAY).windows()).also { it[cell(10)] = true }))

    @Test fun undoRecordsTheEarlierListsAndAppliesToTheSameWeekOnly() {
        val produced = committed(base)
        val undo = strokeUndo(weekA, WeekSource.REPLACED, weekA, base, produced)
        assertEquals(listOf(window(19, 10, 70)), undo.before.getValue(Weekday.MONDAY))
        val after = mapOf(Weekday.MONDAY to DayAvailability.of(produced.getValue(Weekday.MONDAY)))
        assertTrue(undoApplies(undo, weekA, WeekSource.REPLACED, weekA, after))
        assertFalse(undoApplies(undo, weekB, WeekSource.REPLACED, weekB, after))
        assertFalse(undoApplies(undo, weekA, WeekSource.BASE, null, after))
    }

    @Test fun undoIsNotSharedBetweenTwoWeeksThatInheritTheBase() {
        val produced = committed(base)
        val undo = strokeUndo(weekA, WeekSource.BASE, null, base, produced)
        val after = mapOf(Weekday.MONDAY to DayAvailability.of(produced.getValue(Weekday.MONDAY)))
        assertTrue(undoApplies(undo, weekA, WeekSource.BASE, null, after))
        assertFalse(undoApplies(undo, weekB, WeekSource.BASE, null, after))
    }

    @Test fun undoIsWithdrawnWhenAnotherEditChangesAChangedDay() {
        val produced = committed(base)
        val undo = strokeUndo(weekA, WeekSource.BASE, null, base, produced)
        val edited = mapOf(Weekday.MONDAY to DayAvailability.of(produced.getValue(Weekday.MONDAY) + window(21, 0, 30)))
        assertFalse(undoApplies(undo, weekA, WeekSource.BASE, null, edited))
        val otherDay = mapOf(Weekday.MONDAY to DayAvailability.of(produced.getValue(Weekday.MONDAY)),
            Weekday.TUESDAY to DayAvailability.of(listOf(window(8, 0, 30))))
        assertTrue(undoApplies(undo, weekA, WeekSource.BASE, null, otherDay))
    }

    @Test fun undoRestoresTheExactEarlierMinutes() {
        val produced = committed(base)
        val undo = strokeUndo(weekA, WeekSource.BASE, null, base, produced)
        val restored = DayAvailability.of(undo.before.getValue(Weekday.MONDAY)).windows()
        assertEquals(listOf(window(19, 10, 70)), restored)
    }
}
