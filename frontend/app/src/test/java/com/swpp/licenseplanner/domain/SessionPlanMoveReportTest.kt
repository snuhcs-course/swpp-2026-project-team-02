package com.swpp.licenseplanner.domain

import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class SessionPlanMoveReportTest {
    private val today = LocalDate.of(2026, 11, 16)
    private fun row(id: String, day: Int, hour: Int = 18) = ScheduleRow(id,
        "2026/11/%02d/%02d/00".format(day, hour), "2026/11/%02d/%02d/00".format(day, hour + 1), id)
    private fun source(percent: Int) = SessionPlan.register(1, RemainingStudyFixtures.original,
        StudyPlanResponse(listOf(row("study-1", 16), row("study-2", 17))), true).copy(checkIns = mapOf(
            "study-1" to StudyCheckIn(StudyCheckIn.statusFor(percent), percent),
            "study-2" to StudyCheckIn(StudyCheckInStatus.Done, 100)))

    @Test fun everyRecordedStatusBecomesUnknownOnlyForTheSessionMovedToTomorrowOrLater() {
        for (percent in listOf(0, 40, 100)) for (day in listOf(17, 20)) {
            val before = source(percent)
            val after = before.withMovedRows(StudyPlanResponse(listOf(row("study-1", day, 20), row("study-2", 17))), today)
            assertNull(after.checkInFor("study-1")) // Unknown, including a previously explicit 0%.
            assertEquals(before.checkInFor("study-2"), after.checkInFor("study-2"))
            assertEquals(percent, before.checkInFor("study-1")!!.percent)
        }
    }

    @Test fun sameDateTimeChangesAndMovesBackToTodayKeepTheReport() {
        val before = source(40)
        val laterToday = before.withMovedRows(StudyPlanResponse(listOf(row("study-1", 16, 20), row("study-2", 17))), today)
        assertEquals(before.checkIns, laterToday.checkIns)
        val todayAgain = before.withMovedRows(StudyPlanResponse(listOf(row("study-1", 16), row("study-2", 16, 20))), today)
        assertEquals(before.checkIns, todayAgain.checkIns)
    }

    @Test fun unchangedOrRenamedFutureRowsAndHistoricalRowsKeepTheirRecords() {
        val before = source(40)
        val renamed = before.current.copy(schedules = before.current.schedules.map { it.copy(topic = "새 제목") })
        assertEquals(before.checkIns, before.withMovedRows(renamed, today).checkIns)
        assertEquals(before.checkIns, before.withMovedRows(before.current, today).checkIns)
        val historical = before.current.copy(schedules = listOf(row("study-1", 15), row("study-2", 17)))
        assertEquals(before.checkIns, before.withMovedRows(historical, today).checkIns)
    }

    @Test fun previewRetainsRecordsAndLegacyReportsCannotResurrectAfterConfirmation() {
        val before = source(40).copy(legacyReportMinutes = mapOf("study-1" to 24, "old-row" to 12))
        val moved = before.current.copy(schedules = listOf(row("study-1", 17, 20), row("study-2", 17)))
        assertEquals(before.checkIns, before.withRows(moved).checkIns)
        val applied = before.withMovedRows(moved, today).withRestoredLegacyReports()
        assertNull(applied.checkInFor("study-1"))
        assertEquals(mapOf("old-row" to 12), applied.legacyReportMinutes)
    }
}
