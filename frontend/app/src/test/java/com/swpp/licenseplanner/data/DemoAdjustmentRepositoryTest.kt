package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.data.model.AssessmentResults
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.data.model.TimeWindow
import com.swpp.licenseplanner.domain.Certifications
import com.swpp.licenseplanner.domain.ManualMoveRejection
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

/** Demo plans exist only in the app: no saved plan to read back, and moves are local calculations. */
class DemoAdjustmentRepositoryTest {
    @Test
    fun reloadReadsNothing() {
        val repository = DemoAdjustmentRepository()
        for (identity in listOf(null, "license_planner/output/study_plan_a.csv")) {
            assertEquals(ReloadOutcome.Failure(ApiError.InvalidInput(null)), runBlocking { repository.reload(identity) })
        }
    }

    @Test
    fun manualMovesAreDecidedLocallyWithTheInjectedClock() {
        val original = StudyPlanRequest(
            Certifications.all.first().id, "2026/10/19/00/00", "2026/12/14/00/00", "intermediate",
            AssessmentResults(Certifications.all.first().id, emptyList()), 1,
            mapOf("tuesday" to listOf(TimeWindow("18:00", durationMinutes = 60))),
        )
        val rows = listOf(ScheduleRow("study-1", "2026/10/19/18/00", "2026/10/19/19/00", "함수"))
        val repository = DemoAdjustmentRepository(now = { LocalDateTime.of(2026, 10, 19, 12, 0) })
        fun adjust(start: LocalDateTime, confirm: Boolean) =
            runBlocking { repository.adjust(AdjustmentInput(original, null, rows, "study-1", ManualMove(start, confirm))) }

        val outside = LocalDateTime.of(2026, 10, 20, 14, 0)
        assertEquals(AdjustmentOutcome.Failure(ApiError.ManualMoveRejected(ManualMoveRejection.OutsideStudyWindows)), adjust(outside, false))
        val success = adjust(outside, true) as AdjustmentOutcome.Success
        assertEquals("2026/10/20/15/00", success.response.schedules.single().endDate)
        assertEquals(
            AdjustmentOutcome.Failure(ApiError.ManualMoveRejected(ManualMoveRejection.InPast)),
            adjust(LocalDateTime.of(2026, 10, 18, 11, 0), true),
        )
    }

    @Test
    fun aPastMoveOnTheBatchRouteSkipsOnlyThePastRefusal() {
        val original = StudyPlanRequest(
            Certifications.all.first().id, "2026/10/19/00/00", "2026/12/14/00/00", "intermediate",
            AssessmentResults(Certifications.all.first().id, emptyList()), 1,
            mapOf("monday" to listOf(TimeWindow("08:00", durationMinutes = 720))),
        )
        val rows = listOf(
            ScheduleRow("study-1", "2026/10/19/18/00", "2026/10/19/19/00", "함수"),
            ScheduleRow("study-2", "2026/10/19/09/00", "2026/10/19/10/00", "참조"),
        )
        val repository = DemoAdjustmentRepository(now = { LocalDateTime.of(2026, 10, 19, 15, 0) })
        fun adjust(start: LocalDateTime, route: MoveRoute, confirm: Boolean = false) = runBlocking {
            repository.adjust(AdjustmentInput(original, null, rows, "study-1", ManualMove(start, confirm, route = route)))
        }
        fun refused(reason: ManualMoveRejection) = AdjustmentOutcome.Failure(ApiError.ManualMoveRejected(reason))

        val earlier = LocalDateTime.of(2026, 10, 19, 11, 0)
        val moved = adjust(earlier, MoveRoute.Batch) as AdjustmentOutcome.Success
        assertEquals("2026/10/19/11/00", moved.response.schedules.first { it.scheduleId == "study-1" }.startDate)
        assertEquals("2026/10/19/11/00", (adjust(earlier, MoveRoute.Manual) as AdjustmentOutcome.Success).response.schedules.first { it.scheduleId == "study-1" }.startDate)
        // Everything else is still checked on that route.
        assertEquals(refused(ManualMoveRejection.StudySessionOverlap), adjust(LocalDateTime.of(2026, 10, 19, 9, 30), MoveRoute.Batch))
        assertEquals(refused(ManualMoveRejection.BeforePreparationStart), adjust(LocalDateTime.of(2026, 10, 18, 11, 0), MoveRoute.Batch))
        assertEquals(refused(ManualMoveRejection.ExamBoundExceeded), adjust(LocalDateTime.of(2026, 12, 14, 0, 30), MoveRoute.Batch))
        assertEquals(refused(ManualMoveRejection.OutsideStudyWindows), adjust(LocalDateTime.of(2026, 10, 19, 6, 0), MoveRoute.Batch))
        assertEquals(AdjustmentOutcome.Success::class, adjust(LocalDateTime.of(2026, 10, 19, 6, 0), MoveRoute.Batch, confirm = true)::class)
    }
}
