package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.domain.CarriedWork
import com.swpp.licenseplanner.domain.PlanStats
import com.swpp.licenseplanner.domain.RemainingStudyFixtures
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.StudyCheckIn
import com.swpp.licenseplanner.domain.StudyCheckInStatus
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickOverviewTest {
    private val today = LocalDate.of(2026, 11, 16)

    private fun row(id: String, day: Int, minutes: Int, topic: String): ScheduleRow {
        val end = 9 * 60 + minutes
        return ScheduleRow(id, "2026/11/%02d/09/00".format(day), "2026/11/%02d/%02d/%02d".format(day, end / 60, end % 60), topic)
    }

    private fun plan(ordinal: Int, vararg rows: ScheduleRow) =
        SessionPlan.register(ordinal, RemainingStudyFixtures.original, StudyPlanResponse(rows.toList()), true)

    private val planA = plan(1, row("study-1", 15, 60, "함수"), row("study-2", 17, 60, "차트"))
        .copy(checkIns = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Done, 100),
            "study-2" to StudyCheckIn(StudyCheckInStatus.Missed, 0)))
    private val planB = plan(2, row("study-1", 16, 60, "서식"))
        .copy(checkIns = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Done, 100)))

    @Test fun sheetFiguresEqualThePageFigures() {
        val plans = listOf(planA, planB)
        val hidden = setOf(2)
        val sheet = quickOverviewProgress(plans, hidden, today)!!
        val page = PlanStats.combined(shownPlans(plans, hidden), today).progress
        assertEquals(page, sheet)
        assertEquals(50, sheet.progress)
        assertEquals(page.expectedProgress, sheet.expectedProgress)
        assertEquals(listOf(StudyState.Done to 1, StudyState.Partly to 0, StudyState.Missed to 1, StudyState.Unknown to 0),
            statusCounts(sheet))
        assertEquals(67, quickOverviewProgress(plans, emptySet(), today)!!.progress)
    }

    @Test fun carriedCreditIsInTheSheetFigures() {
        val replanned = planA.copy(carriedWork = mapOf("study-0" to CarriedWork("함수", 30)))
        val sheet = quickOverviewProgress(listOf(replanned), emptySet(), today)!!
        assertEquals(PlanStats.of(replanned, today).overall, sheet)
        assertEquals(30L, sheet.carriedMinutes)
    }

    @Test fun noShownPlanHasNoFigures() {
        assertNull(quickOverviewProgress(listOf(planA, planB), setOf(1, 2), today))
        assertNull(quickOverviewProgress(emptyList(), emptySet(), today))
    }

    @Test fun buttonToggleOpensAndClosesTheSheetOnTheMonthView() {
        val calendar = CalendarHomeState(today)
        assertFalse(calendar.overviewOpen)
        calendar.toggleOverview()
        assertTrue(calendar.overviewOpen)
        calendar.toggleOverview()
        assertFalse(calendar.overviewOpen)
        calendar.toggleOverview()
        calendar.closeOverview()
        assertFalse(calendar.overviewOpen)
    }

    @Test fun changingViewsClosesTheSheetAndOnlyYearViewCannotOpenIt() {
        val calendar = CalendarHomeState(today)
        calendar.toggleOverview()
        calendar.show(CalendarView.Week, today)
        assertFalse(calendar.overviewOpen)
        calendar.toggleOverview()
        assertTrue(calendar.overviewOpen)
        calendar.page(1)
        assertTrue(calendar.overviewOpen)
        calendar.show(CalendarView.Day, today)
        assertFalse(calendar.overviewOpen)
        calendar.toggleOverview()
        assertTrue(calendar.overviewOpen)
        calendar.show(CalendarView.Month, today)
        calendar.toggleOverview()
        assertTrue(calendar.overviewOpen)
        calendar.page(1)
        assertTrue(calendar.overviewOpen)
        calendar.show(CalendarView.Year, today)
        assertFalse(calendar.overviewOpen)
        calendar.toggleOverview()
        assertFalse(calendar.overviewOpen)
    }

    @Test fun locatingASessionFromTheCalendarLeavesTheMonthViewAndClosesTheSheet() {
        val calendar = CalendarHomeState(today)
        calendar.toggleOverview()
        calendar.locateFromPlan(1, "study-1", LocalDate.of(2026, 11, 15), listOf("plan/1"))
        assertFalse(calendar.overviewOpen)
    }

    @Test fun previewSheetsReplaceTheOverviewAndItsButton() {
        assertTrue(overviewOffered(CalendarView.Month, previewing = false))
        assertFalse(overviewOffered(CalendarView.Month, previewing = true))
        assertTrue(overviewOffered(CalendarView.Week, previewing = false))
        assertTrue(overviewOffered(CalendarView.Day, previewing = false))
        assertFalse(overviewOffered(CalendarView.Week, previewing = true))
        assertFalse(overviewOffered(CalendarView.Day, previewing = true))
        assertFalse(overviewOffered(CalendarView.Year, previewing = false))
    }
}
