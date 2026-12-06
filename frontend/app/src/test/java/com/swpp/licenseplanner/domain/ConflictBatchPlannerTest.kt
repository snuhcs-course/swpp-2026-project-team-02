package com.swpp.licenseplanner.domain

import com.swpp.licenseplanner.data.CalendarOccurrence
import com.swpp.licenseplanner.data.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ConflictBatchPlannerTest {
    private val day = LocalDate.of(2031, 3, 3)
    private val request = StudyPlanRequest(Certifications.all.first().id, "2031/03/03/00/00", "2031/03/05/00/00", "beginner",
        AssessmentResults(Certifications.all.first().id, emptyList()), 7,
        Weekday.entries.associate { it.key to listOf(TimeWindow("18:00", "22:00")) })
    private fun plan(ordinal: Int, rows: List<ScheduleRow> = listOf(row("same", 18, 19))) =
        SessionPlan.register(ordinal, request, StudyPlanResponse(rows), true)
    private fun row(id: String, from: Int, to: Int) = ScheduleRow(id, "2031/03/03/$from/00", "2031/03/03/$to/00", "주제 $id")

    @Test fun allPlansReserveDestinationsAndPreserveOriginalsUntilApplied() {
        val plans = listOf(plan(1), plan(2), plan(3, listOf(row("fixed", 20, 21))))
        val original = plans.map { it.current.schedules.toList() }
        val phone = listOf(CalendarOccurrence("phone", null, day.atTime(19, 0), day.atTime(20, 0), false))
        val result = ConflictBatchPlanner.propose(plans, setOf(1 to "same", 2 to "same"), phone, day.atTime(12, 0))
        assertNull(result.error)
        assertTrue(result.edits.isNotEmpty())
        assertEquals(original, plans.map { it.current.schedules })
        val placed = plansAfterTimeEdits(plans, result.edits).flatMap { PlanGrouping.sessions(it.current.schedules) }
        placed.forEachIndexed { i, a ->
            assertEquals(60L, a.durationMinutes)
            assertTrue(phone.none { it.start < a.end && it.end > a.start })
            assertTrue(placed.drop(i + 1).none { it.start < a.end && it.end > a.start })
        }
        assertEquals(plans[2], plansAfterTimeEdits(plans, result.edits)[2])
    }

    @Test fun noFullFitProducesNoPartialProposalIncludingAllDayPhoneEvents() {
        val plans = listOf(plan(1), plan(2))
        val phone = listOf(CalendarOccurrence("all-day", null, day.atStartOfDay(), day.plusDays(2).atStartOfDay(), true))
        val result = ConflictBatchPlanner.propose(plans, setOf(1 to "same", 2 to "same"), phone, day.atTime(12, 0))
        assertNull(result.error)
        assertEquals(setOf(1 to "same", 2 to "same"), result.unresolved)
        assertTrue(result.edits.isEmpty())
    }

    @Test fun alreadyStartedUnreportedRowsCannotBeMoved() {
        val result = ConflictBatchPlanner.propose(listOf(plan(1), plan(2)), setOf(1 to "same", 2 to "same"), emptyList(), day.atTime(18, 30))
        assertNull(result.error)
        assertEquals(setOf(1 to "same", 2 to "same"), result.unresolved)
        assertTrue(result.edits.isEmpty())
    }

    @Test fun reportedRowsKeepTheirDateAndRecords() {
        val original = listOf(plan(1), plan(2)).map { it.copy(checkIns = mapOf("same" to StudyCheckIn(StudyCheckInStatus.Partly, 41))) }
        val result = ConflictBatchPlanner.propose(original, setOf(1 to "same", 2 to "same"), emptyList(), day.atTime(18, 30))
        assertNull(result.error)
        assertTrue(result.edits.all { it.start.toLocalDate() == day })
        assertEquals(original.map { it.checkIns }, plansAfterTimeEdits(original, result.edits).map { it.checkIns })
    }
    @Test fun oneUnmovableRowDoesNotDiscardOtherPlacementsAndProgressIsRealAndMonotonic() {
        val old = plan(1, listOf(ScheduleRow("past", "2031/03/03/10/00", "2031/03/03/13/00", "지난 학습")))
        val plans = listOf(old, plan(2), plan(3))
        val progress = mutableListOf<Pair<Int, Int>>()
        val result = ConflictBatchPlanner.propose(plans, setOf(1 to "past", 2 to "same", 3 to "same"), listOf(CalendarOccurrence("old-phone", null, day.atTime(10, 0), day.atTime(13, 0), false)), day.atTime(12, 0)) { done, total -> progress += done to total }
        assertNull(result.error)
        assertEquals(setOf(1 to "past"), result.unresolved)
        assertTrue(result.edits.isNotEmpty())
        assertEquals(0, progress.first().first)
        assertEquals(progress.last().second, progress.last().first)
        assertTrue(progress.zipWithNext().all { (a, b) -> a.first <= b.first && a.second == b.second })
        val candidate = plansAfterTimeEdits(plans, result.edits)
        assertEquals(old, candidate[0])
        assertTrue(ConflictBatchPlanner.unresolved(candidate, setOf(2 to "same", 3 to "same"), emptyList()).isEmpty())
    }

    @Test fun releasedSlotsAreReusedAndLivePlansSaveInDependencyOrder() {
        val one = plan(1, listOf(row("long", 18, 20))).copy(isDemo = false, scheduleCsvFile = "one.csv",
            original = request.copy(examDate = "2031/03/04/00/00", weeklyAvailability = mapOf("monday" to listOf(TimeWindow("18:00", "21:00")))))
        val two = plan(2, listOf(row("short", 19, 20))).copy(isDemo = false, scheduleCsvFile = "two.csv",
            original = request.copy(examDate = "2031/03/04/00/00", weeklyAvailability = mapOf("monday" to listOf(TimeWindow("19:00", "20:00"), TimeWindow("21:00", "23:00")))))
        val phone = listOf(CalendarOccurrence("phone", null, day.atTime(18, 0), day.atTime(19, 0), false))
        val result = ConflictBatchPlanner.propose(listOf(one, two), setOf(1 to "long", 2 to "short"), phone, day.atTime(12, 0))
        assertTrue(result.unresolved.isEmpty())
        assertEquals(day.atTime(19, 0), result.edits.single { it.ordinal == 1 }.start)
        assertEquals(day.atTime(21, 0), result.edits.single { it.ordinal == 2 }.start)
        assertEquals(listOf(2, 1), calendarTimeCommitOrder(listOf(one, two), result.edits))
    }

    @Test fun anOriginalSlotFreedByAnotherMoveIsNoLongerAnUnresolvedConflict() {
        val plans = listOf(plan(1), plan(2))
        val result = ConflictBatchPlanner.propose(plans, setOf(1 to "same", 2 to "same"), emptyList(), day.atTime(12, 0))
        assertNull(result.error)
        assertEquals(1, result.edits.size)
        assertTrue(result.unresolved.isEmpty())
        assertTrue(ConflictBatchPlanner.unresolved(plansAfterTimeEdits(plans, result.edits), setOf(1 to "same", 2 to "same"), emptyList()).isEmpty())
    }

    @Test fun endedTargetsAreIgnoredAndTheirRecordsRemainUntouched() {
        val before = listOf(plan(1), plan(2))
        val phone = listOf(CalendarOccurrence("old", null, day.atTime(18, 0), day.atTime(19, 0), false))
        val targets = setOf(1 to "same", 2 to "same")
        val result = ConflictBatchPlanner.propose(before, targets, phone, day.atTime(19, 0))
        assertNull(result.error)
        assertTrue(result.edits.isEmpty())
        assertTrue(result.unresolved.isEmpty())
        assertTrue(ConflictBatchPlanner.unresolved(before, targets, phone, day.atTime(19, 0)).isEmpty())
        assertEquals(before, plansAfterTimeEdits(before, result.edits))
    }

}
