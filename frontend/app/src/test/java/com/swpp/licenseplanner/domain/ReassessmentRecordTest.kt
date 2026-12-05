package com.swpp.licenseplanner.domain

import com.swpp.licenseplanner.data.model.AssessmentResults
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.data.model.TimeWindow
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReassessmentRecordTest {
    private fun record(correct: Int, total: Int) = ReassessmentRecord(LocalDate.of(2026, 11, 20), correct, total, emptyList(), emptyList())

    @Test fun scorePercentRoundsHalfUpAndIsZeroWithoutQuestions() {
        assertEquals(61, record(11, 18).scorePercent)
        assertEquals(100, record(18, 18).scorePercent)
        assertEquals(0, record(0, 18).scorePercent)
        assertEquals(13, record(1, 8).scorePercent)
        assertEquals(0, record(0, 0).scorePercent)
    }

    @Test fun aPlanStartsWithoutCarriedWorkFollowUpsOrRecords() {
        val request = StudyPlanRequest(
            certificationId = Certifications.all.first().id,
            preparationStart = "2026/10/05/00/00",
            examDate = "2026/11/16/00/00",
            selfAssessment = "intermediate",
            assessmentResults = AssessmentResults(Certifications.all.first().id, emptyList()),
            studyDaysPerWeek = 1,
            weeklyAvailability = mapOf("monday" to listOf(TimeWindow("18:00", "19:00"))),
        )
        val response = StudyPlanResponse(listOf(ScheduleRow("study-1", "2026/10/05/18/00", "2026/10/05/19/00", "함수")))
        val plan = SessionPlan.register(1, request, response, isDemo = true)
        assertTrue(plan.carriedWork.isEmpty() && plan.followUps.isEmpty() && plan.reassessments.isEmpty())
        assertEquals(FollowUpPending.NONE, FollowUpLink("study-1", 30).pending)
    }
}
