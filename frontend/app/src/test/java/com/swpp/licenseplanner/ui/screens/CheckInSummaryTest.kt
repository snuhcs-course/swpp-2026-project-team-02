package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.domain.StudyCheckIn
import com.swpp.licenseplanner.domain.StudyCheckInStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class CheckInSummaryTest {
    @Test fun summaryShowsTheStatusAndPercentWithAShortPartlyLabel() {
        assertEquals("다 했어요 · 100%", checkInSummary(StudyCheckIn(StudyCheckInStatus.Done, 100)))
        assertEquals("일부 · 75%", checkInSummary(StudyCheckIn(StudyCheckInStatus.Partly, 75)))
        assertEquals("못 했어요 · 0%", checkInSummary(StudyCheckIn(StudyCheckInStatus.Missed, 0)))
    }

    @Test fun theStatusChoiceKeepsItsFullPartlyLabel() {
        assertEquals("일부 했어요", checkInStatusLabel(StudyCheckInStatus.Partly))
    }
}
