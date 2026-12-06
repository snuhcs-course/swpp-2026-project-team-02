package com.swpp.licenseplanner.domain

import com.swpp.licenseplanner.data.model.AssessmentResults
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.data.model.TimeWindow
import com.swpp.licenseplanner.domain.StudyCheckInStatus.Done
import com.swpp.licenseplanner.domain.StudyCheckInStatus.Missed
import com.swpp.licenseplanner.domain.StudyCheckInStatus.Partly
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyCheckInTest {
    private val request = StudyPlanRequest(
        certificationId = Certifications.all.first().id,
        preparationStart = "2026/10/05/00/00",
        examDate = "2026/11/16/00/00",
        selfAssessment = "intermediate",
        assessmentResults = AssessmentResults(Certifications.all.first().id, emptyList()),
        studyDaysPerWeek = 1,
        weeklyAvailability = mapOf("monday" to listOf(TimeWindow("18:00", "19:00"))),
    )

    /** A 30-minute study session and an external event, under IDs that every plan may reuse. */
    private val rows = listOf(
        ScheduleRow("study-1", "2026/10/05/18/00", "2026/10/05/18/30", "함수"),
        ScheduleRow("study-2", "2026/10/12/18/00", "2026/10/12/19/00", "차트"),
        ScheduleRow("external-1", "2026/10/06/18/00", "2026/10/06/19/00", ""),
    )

    private fun plan(ordinal: Int) = SessionPlan(ordinal, request, true, StudyPlanResponse(rows), null)

    @Test fun aNewReportReplacesTheEarlierOneForThatRow() {
        val done = StudyCheckIn(Done, 100)
        val partly = StudyCheckIn(Partly, 45)
        val reported = plan(1).withCheckIn("study-1", done)!!.withCheckIn("study-1", partly)!!
        assertEquals(mapOf("study-1" to StudyCheckIn(Partly, 45)), reported.checkIns)
        assertEquals(rows, reported.current.schedules)
    }

    @Test fun statusPercentPairingsAreValidOnlyWhenTheyBelongTogether() {
        assertTrue(StudyCheckIn(Done, 100).isValid)
        assertTrue(StudyCheckIn(Missed, 0).isValid)
        assertTrue(StudyCheckIn(Partly, 1).isValid)
        assertTrue(StudyCheckIn(Partly, 99).isValid)
        assertFalse(StudyCheckIn(Done, 99).isValid)
        assertFalse(StudyCheckIn(Done, 0).isValid)
        assertFalse(StudyCheckIn(Missed, 1).isValid)
        assertFalse(StudyCheckIn(Partly, 0).isValid)
        assertFalse(StudyCheckIn(Partly, 100).isValid)
        assertFalse(StudyCheckIn(Partly, -1).isValid)
    }

    @Test fun statusFollowsThePercent() {
        assertEquals(Missed, StudyCheckIn.statusFor(0))
        assertEquals(Partly, StudyCheckIn.statusFor(1))
        assertEquals(Partly, StudyCheckIn.statusFor(40))
        assertEquals(Partly, StudyCheckIn.statusFor(99))
        assertEquals(Done, StudyCheckIn.statusFor(100))
    }

    @Test fun choosingAStatusSetsItsPercent() {
        assertEquals(100, StudyCheckIn.onStatus(Done, 40))
        assertEquals(100, StudyCheckIn.onStatus(Done, 0))
        assertEquals(0, StudyCheckIn.onStatus(Missed, 40))
        assertEquals(0, StudyCheckIn.onStatus(Missed, 100))
        assertEquals(40, StudyCheckIn.onStatus(Partly, 40))
        assertEquals(1, StudyCheckIn.onStatus(Partly, 1))
        assertEquals(99, StudyCheckIn.onStatus(Partly, 99))
        assertEquals(50, StudyCheckIn.onStatus(Partly, 0))
        assertEquals(50, StudyCheckIn.onStatus(Partly, 100))
    }

    @Test fun percentsFromZeroToOneHundredAreParsed() {
        assertEquals(0, StudyCheckIn.parsePercent("0"))
        assertEquals(1, StudyCheckIn.parsePercent("1"))
        assertEquals(40, StudyCheckIn.parsePercent("40"))
        assertEquals(100, StudyCheckIn.parsePercent("100"))
        assertEquals(7, StudyCheckIn.parsePercent("007"))
    }

    @Test fun unusablePercentsAreRejectedRatherThanRepaired() {
        val rejected = listOf("", " ", "101", "-5", "+5", "12.5", "1.5", "40%", "abc", " 20", "20 ", "٣٠", "2147483648", "99999999999999999999")
        for (text in rejected) {
            assertNull(text, StudyCheckIn.parsePercent(text))
        }
    }

    @Test fun olderMinutesBecomeARoundedClampedPercent() {
        assertEquals(StudyCheckIn(Partly, 33), StudyCheckIn.partlyFromMinutes(20, 60))
        assertEquals(StudyCheckIn(Partly, 99), StudyCheckIn.partlyFromMinutes(75, 60))
        assertEquals(StudyCheckIn(Partly, 99), StudyCheckIn.partlyFromMinutes(60, 60))
        assertEquals(StudyCheckIn(Partly, 50), StudyCheckIn.partlyFromMinutes(20, 40))
        assertEquals(StudyCheckIn(Partly, 1), StudyCheckIn.partlyFromMinutes(1, 600))
        assertEquals(StudyCheckIn(Partly, 3), StudyCheckIn.partlyFromMinutes(1, 40)) // 2.5 rounds up
        assertEquals(StudyCheckIn(Partly, 99), StudyCheckIn.partlyFromMinutes(Int.MAX_VALUE, 1))
    }

    @Test fun creditedMinutesMatchTheRemainingStudyShare() {
        assertEquals(60, StudyCheckIn(Done, 100).creditedMinutes(60))
        assertEquals(0, StudyCheckIn(Missed, 0).creditedMinutes(60))
        assertEquals(20, StudyCheckIn(Partly, 50).creditedMinutes(40))
        assertEquals(19, StudyCheckIn(Partly, 33).creditedMinutes(60)) // remaining 41 is rounded up
        assertEquals(1, StudyCheckIn(Partly, 1).creditedMinutes(30)) // partly stays positive
        assertEquals(59, StudyCheckIn(Partly, 99).creditedMinutes(60))
    }

    @Test fun invalidReportLeavesThePlanUnchanged() {
        val committed = plan(1).withCheckIn("study-1", StudyCheckIn(Missed, 0))!!
        assertNull(committed.withCheckIn("study-1", StudyCheckIn(Done, 99)))
        assertNull(committed.withCheckIn("study-1", StudyCheckIn(Missed, 5)))
        assertEquals(StudyCheckIn(Missed, 0), committed.checkInFor("study-1"))
    }

    @Test fun identicalStudyIdsInTwoPlansKeepSeparateReports() {
        val a = plan(1).withCheckIn("study-1", StudyCheckIn(Done, 100))!!
        val b = plan(2)
        assertNull(b.checkInFor("study-1"))

        val reportedB = b.withCheckIn("study-1", StudyCheckIn(Missed, 0))!!
        assertEquals(StudyCheckIn(Done, 100), a.checkInFor("study-1"))
        assertEquals(StudyCheckIn(Missed, 0), reportedB.checkInFor("study-1"))
        assertNull(reportedB.checkInFor("study-2"))
    }

    @Test fun onlyCurrentStudyRowsCanBeReported() {
        val plan = plan(1)
        assertNull(plan.withCheckIn("external-1", StudyCheckIn(Done, 100)))
        assertNull(plan.withCheckIn("study-9", StudyCheckIn(Done, 100)))
        assertTrue(plan.checkIns.isEmpty())
        assertFalse(SessionPlan.isStudyId("external-1"))
        assertFalse(SessionPlan.isStudyId(" "))
        assertTrue(SessionPlan.isStudyId("study-9"))
    }

    @Test fun reportForARowNoLongerShownIsKeptButNotCurrent() {
        val reported = plan(1).withCheckIn("study-2", StudyCheckIn(Partly, 45))!!
        val reloaded = reported.copy(current = StudyPlanResponse(rows.filter { it.scheduleId != "study-2" }))
        assertEquals(StudyCheckIn(Partly, 45), reloaded.checkIns["study-2"])
        assertNull(reloaded.checkInFor("study-2"))
        assertNull(reloaded.checkInFor("study-1"))
    }

    @Test fun newPlansAndUnreportedRowsHaveNoReport() {
        val registered = SessionPlan.register(3, request, StudyPlanResponse(rows), isDemo = true)
        assertTrue(registered.checkIns.isEmpty())
        assertNull(registered.checkInFor("study-1"))
    }
}
