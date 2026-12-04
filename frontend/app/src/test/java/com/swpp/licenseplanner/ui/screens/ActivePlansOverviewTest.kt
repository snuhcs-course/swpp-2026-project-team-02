package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.domain.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ActivePlansOverviewTest {
    private val today = LocalDate.of(2026, 11, 16)

    private fun row(id: String, day: Int, minutes: Int, topic: String): ScheduleRow {
        val end = 9 * 60 + minutes
        return ScheduleRow(id, "2026/11/%02d/09/00".format(day), "2026/11/%02d/%02d/%02d".format(day, end / 60, end % 60), topic)
    }

    private fun plan(ordinal: Int, vararg rows: ScheduleRow) =
        SessionPlan.register(ordinal, RemainingStudyFixtures.original, StudyPlanResponse(rows.toList()), true)

    /** 120 assigned minutes with the first 60 done: 50%. */
    private val planA = plan(1, row("study-1", 15, 60, "함수"), row("study-2", 17, 60, "차트"))
        .copy(checkIns = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Done, 100)))

    /** Every row done. */
    private val planB = plan(2, row("study-1", 16, 60, "서식"))
        .copy(checkIns = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Done, 100)))

    @Test fun onlyPlansNotHiddenContribute() {
        val plans = listOf(planA, planB)
        val shown = shownPlans(plans, hidden = setOf(2))
        val combined = PlanStats.combined(shown, today)
        assertEquals(listOf(1), shown.map { it.ordinal })
        assertEquals(50, combined.progress.progress)
        assertEquals(120L, combined.progress.minutes)
        assertEquals(setOf(1), combined.entries.map { it.planOrdinal }.toSet())
        val both = PlanStats.combined(shownPlans(plans, emptySet()), today)
        assertEquals(3, both.entries.size)
        assertEquals(180L, both.progress.minutes)
        assertEquals(67, both.progress.progress)
    }

    @Test fun carriedCreditMatchesThePlanDetail() {
        val replanned = planA.copy(carriedWork = mapOf("study-0" to CarriedWork("함수", 30)))
        val detail = PlanStats.of(replanned, today).overall
        val overview = PlanStats.combined(shownPlans(listOf(replanned), emptySet()), today).progress
        assertEquals(detail.progress, overview.progress)
        assertEquals(detail.minutes, overview.minutes)
        assertEquals(detail.completedMinutes, overview.completedMinutes, 0.0)
        assertEquals(30L, overview.carriedMinutes)
        assertEquals(150L, overview.minutes)
    }

    @Test fun rowsRunInTimeOrderAcrossPlansAndCarryTheirPlanName() {
        val combined = PlanStats.combined(listOf(planA, planB), today)
        val rows = overviewRows(combined.entries, null)
        assertEquals(listOf(1 to "study-1", 2 to "study-1", 1 to "study-2"),
            rows.map { it.planOrdinal to it.study.session.scheduleId })
        assertEquals(listOf(planA.displayName, planB.displayName, planA.displayName), rows.map { it.planName })
    }

    @Test fun filterKeepsOnlyTheChosenState() {
        val missedA = planA.copy(checkIns = planA.checkIns + ("study-2" to StudyCheckIn(StudyCheckInStatus.Missed, 0)))
        val missedB = planB.copy(checkIns = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Missed, 0)))
        val entries = PlanStats.combined(listOf(missedA, missedB), today).entries
        assertEquals(listOf(2 to "study-1", 1 to "study-2"),
            overviewRows(entries, StudyState.Missed).map { it.planOrdinal to it.study.session.scheduleId })
        assertEquals(listOf(1 to "study-1"),
            overviewRows(entries, StudyState.Done).map { it.planOrdinal to it.study.session.scheduleId })
        assertEquals(3, overviewRows(entries, null).size)
        assertTrue(overviewRows(entries, StudyState.Unknown).isEmpty())
    }

    @Test fun noShownPlanGivesAnEmptyList() {
        assertTrue(shownPlans(listOf(planA, planB), setOf(1, 2)).isEmpty())
        assertTrue(shownPlans(emptyList(), emptySet()).isEmpty())
        val combined = PlanStats.combined(emptyList(), today)
        assertTrue(combined.entries.isEmpty())
        assertEquals(0, combined.progress.progress)
    }

    @Test fun locatingARowShowsItsWeekOutlinedWithAReturnToTheOverview() {
        val calendar = CalendarHomeState(today)
        val entry = PlanStats.combined(listOf(planA, planB), today).entries
            .first { it.planOrdinal == 2 && it.study.session.scheduleId == "study-1" }
        assertNull(calendar.planReturn)
        locateOverviewEntry(calendar, entry, "active-overview")
        assertEquals(CalendarView.Week, calendar.view)
        assertEquals(LocalDate.of(2026, 11, 16), calendar.selectedDate)
        assertEquals(2 to "study-1", calendar.spotlight)
        assertEquals(listOf("active-overview"), calendar.planReturn)
    }
}
