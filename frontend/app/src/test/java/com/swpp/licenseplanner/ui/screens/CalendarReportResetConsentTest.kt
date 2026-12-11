package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class CalendarReportResetConsentTest {
    private val today = LocalDate.of(2026, 11, 16)
    private val row = ScheduleRow("study-1", "2026/11/16/18/00", "2026/11/16/19/00", "학습")
    private val source = SessionPlan.register(1, RemainingStudyFixtures.original, StudyPlanResponse(listOf(row)), true)
    private fun recorded(percent: Int) = source.copy(checkIns = mapOf("study-1" to StudyCheckIn(StudyCheckIn.statusFor(percent), percent)))
    private fun edit(days: Long, ordinal: Int = 1, hour: Int = 18) = CalendarTimeEdit(ordinal, "study-1", today.plusDays(days).atTime(hour, 0))

    @Test fun zeroPartlyAndDoneAllNeedConsentForTomorrowButUnknownDoesNot() {
        for (percent in listOf(0, 40, 100)) {
            val plan = recorded(percent)
            val check = calendarReportResetConsent(listOf(plan), listOf(edit(1)), today)!!
            assertEquals(1, check.count)
            assertEquals(plan.checkIns, check.sources.single().checkIns)
            assertEquals(plan.movedReportIds(plansAfterTimeEdits(listOf(plan), check.edits).single().current, today).size, check.count)
        }
        assertNull(calendarReportResetConsent(listOf(source), listOf(edit(1)), today))
    }

    @Test fun sameDateTimeChangeUnchangedMoveAndMovesToTodayDoNotWarn() {
        val plan = recorded(40)
        assertNull(calendarReportResetConsent(listOf(plan), listOf(edit(0, hour = 20)), today))
        assertNull(calendarReportResetConsent(listOf(plan), listOf(edit(0)), today))
        val future = plan.copy(current = StudyPlanResponse(listOf(row.copy(startDate = "2026/11/17/18/00", endDate = "2026/11/17/19/00"))))
        assertNull(calendarReportResetConsent(listOf(future), listOf(edit(0)), today))
    }

    @Test fun batchCountsActualResetsAndNewRecordsDestinationsOrDatesInvalidateEarlierConsent() {
        val one = recorded(40)
        val two = recorded(100).copy(ordinal = 2)
        val sources = listOf(one, two, source.copy(ordinal = 3))
        val edits = listOf(edit(1), edit(2, 2), edit(1, 3))
        val approved = calendarReportResetConsent(sources, edits, today)!!
        assertEquals(2, approved.count)
        assertNotEquals(approved, calendarReportResetConsent(listOf(recorded(50), two, sources[2]), edits, today))
        assertNotEquals(approved, calendarReportResetConsent(sources, edits.map { it.copy(start = it.start.plusHours(1)) }, today))
        assertNotEquals(approved, calendarReportResetConsent(sources, edits, today.plusDays(1)))
    }
}
