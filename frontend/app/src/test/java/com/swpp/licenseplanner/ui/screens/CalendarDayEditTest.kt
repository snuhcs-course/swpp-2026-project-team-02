package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.data.model.*
import com.swpp.licenseplanner.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime

class CalendarDayEditTest {
    private val date = java.time.LocalDate.of(2026, 12, 12)
    private val request = StudyPlanRequest(Certifications.all.first().id, "2026/12/01/00/00", "2026/12/31/00/00", "beginner",
        AssessmentResults(Certifications.all.first().id, emptyList()), 1, emptyMap())
    private val rows = listOf(ScheduleRow("study-1", "2026/12/12/18/00", "2026/12/12/19/00", "함수"),
        ScheduleRow("study-2", "2026/12/12/19/00", "2026/12/12/20/00", "차트"))
    private val first: SessionPlan = SessionPlan.register(1, request, StudyPlanResponse(rows), true)
        .copy(checkIns = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Partly, 43)))
    private val second = SessionPlan.register(2, request, StudyPlanResponse(rows.take(1)), true)
    private val sources = listOf(first, second)
    private val entries = calendarEntries(sources)

    @Test fun multiplePlansCanBeStagedWithoutChangingTheirSourceSchedulesOrReports() {
        val a = entries.single { it.planOrdinal == 1 && it.id == "study-1" }
        val b = entries.single { it.planOrdinal == 2 }
        val edit = CalendarDayEdit(sources, date).stage(a, date.atTime(20, 0)).stage(b, date.atTime(21, 0))
        assertEquals(2, edit.edits.size)
        assertEquals(rows, first.current.schedules)
        val shown = edit.entries(entries)
        assertEquals(date.atTime(20, 0), shown.single { it.planOrdinal == 1 && it.id == a.id }.start)
        assertEquals(date.atTime(21, 0), shown.single { it.planOrdinal == 2 }.start)
        assertEquals(43, shown.single { it.planOrdinal == 1 && it.id == a.id }.percent)
        assertTrue(shown.filter { it.staged }.all { !it.preview })
        assertEquals(first.checkIns, plansAfterTimeEdits(sources, edit.edits).first().checkIns)
    }

    @Test fun swapsAreAppliedTogetherAndReturningToAnOriginalTimeRemovesTheDraftChange() {
        val a = entries.single { it.planOrdinal == 1 && it.id == "study-1" }
        val b = entries.single { it.planOrdinal == 1 && it.id == "study-2" }
        val edit = CalendarDayEdit(sources, date).stage(a, b.start).stage(b, a.start)
        val final = plansAfterTimeEdits(sources, edit.edits).first().current.schedules
        assertEquals("2026/12/12/19/00", final[0].startDate)
        assertEquals("2026/12/12/18/00", final[1].startDate)
        assertEquals(1, edit.stage(a, a.start).edits.size)
        assertTrue(CalendarDayEdit(sources, date).entries(entries).none { it.staged })
        assertEquals(rows, first.current.schedules)
    }

    @Test fun stagedOverlapsIncludeSamePlanAndClearWhenTheTimesAreSeparated() {
        val own = entries.filter { it.planOrdinal == 1 }
        val a = own.single { it.id == "study-1" }
        val b = own.single { it.id == "study-2" }
        val edit = CalendarDayEdit(sources, date).stage(a, b.start)
        assertTrue(edit.entries(own).all { it.conflict })
        assertTrue(edit.stage(b, date.atTime(21, 0)).entries(own).none { it.conflict })
    }
}
