package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.data.model.*
import com.swpp.licenseplanner.domain.*
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class ReassessmentTimeReductionTest {
    private lateinit var server: MockWebServer
    @Before fun start() { server = MockWebServer().apply { start() } }
    @After fun stop() = server.shutdown()

    private fun input(high: Boolean): ReassessmentInput = ReassessmentFixtures.input(false).copy(
        answers = ReassessmentFixtures.questions.associate { it.question.id to if (high) "A" else UNKNOWN_KEY })

    private fun reduced(input: ReassessmentInput): List<ScheduleRow> {
        val fixed = input.source.current.schedules.take(2)
        val first = input.firstNewStudyId.removePrefix("study-").toInt()
        return fixed + listOf(LocalTopics.SPREADSHEET_BASICS, LocalTopics.CHARTS_AND_ANALYSIS, LocalTopics.MACROS).mapIndexed { i, topic ->
            val start = WireDateTime.parseOrNull(input.source.current.schedules[2].startDate)!!.plusMinutes(i*15L)
            ScheduleRow("study-${first+i}", WireDateTime.format(start), WireDateTime.format(start.plusMinutes(15)), topic)
        }
    }

    private fun adjustment(high: Boolean) = ReassessmentTimeAdjustment("homogeneous_reduction", if (high) "all_high" else "all_low",
        210, 45, 70.0, "exact_conservation_conflicts_with_homogeneous_proposal")

    private fun response(input: ReassessmentInput, high: Boolean, rows: List<ScheduleRow> = reduced(input)) =
        ReassessmentResponse(rows, remainingCsv(rows), "reassessment_preview", "plans/a.csv",
            AvailabilitySnapshot(input.source.original.weeklyAvailability, input.source.original.availabilityOverrides),
            previewToken = "signed-test-preview", timeAdjustment = adjustment(high))

    private fun enqueue(response: ReassessmentResponse) = server.enqueue(MockResponse().setBody(
        ApiJson.encodeToString(ReassessmentResponse.serializer(), response)))

    private fun preview(input: ReassessmentInput) = runBlocking {
        LiveReassessmentRepository(server.url("/api/v1").toString()).preview(input)
    }

    @Test fun homogeneousHighAndLowCanShortenWithExplicitValidatedMetadata() {
        for (high in listOf(true, false)) {
            val input = input(high)
            enqueue(response(input, high))
            val result = preview(input) as ReassessmentOutcome.Previewed
            assertEquals(45, result.preview.totalMinutes)
            assertEquals(adjustment(high), result.preview.timeAdjustment)
            assertTrue(result.preview.sessions.any { it.pieces.isEmpty() })
            assertEquals(input.source.current.schedules.take(2), result.preview.rows.take(2))
        }
    }

    @Test fun smallerRowsWithoutExceptionOrWithMixedScoresAreRejected() {
        val input = input(true)
        enqueue(response(input, true).copy(timeAdjustment = null))
        assertTrue(preview(input) is ReassessmentOutcome.Failure)
        enqueue(response(input, true))
        assertTrue(preview(ReassessmentFixtures.input(false)) is ReassessmentOutcome.Failure)
    }

    @Test fun invalidCountsGroupAndModeAreRejected() {
        val input = input(true)
        for (bad in listOf(adjustment(true).copy(afterMinutes = 44), adjustment(true).copy(scoreGroup = "all_low"),
            adjustment(true).copy(mode = "increase"), adjustment(true).copy(thresholdPercent = 101.0))) {
            enqueue(response(input, true).copy(timeAdjustment = bad))
            assertTrue(preview(input) is ReassessmentOutcome.Failure)
        }
    }

    @Test fun exceptionCannotChangeProtectedRowsOrUseTimeOutsideAnOriginalInterval() {
        val input = input(true)
        val rows = reduced(input)
        enqueue(response(input, true, rows.drop(1)))
        assertTrue(preview(input) is ReassessmentOutcome.Failure)
        val outside = rows.take(2) + rows[2].copy(endDate = "2026/11/18/20/00")
        enqueue(response(input, true, outside).copy(timeAdjustment = adjustment(true).copy(afterMinutes = 120)))
        assertTrue(preview(input) is ReassessmentOutcome.Failure)
    }

    @Test fun commitRequiresTheSameReducedRowsAndExceptionMetadata() = runBlocking {
        val input = input(true).copy(previewToken = "signed-test-preview")
        val rows = reduced(input)
        val repository = LiveReassessmentRepository(server.url("/api/v1").toString())
        enqueue(response(input, true).copy(action = "reassessed"))
        val result = repository.commit(input, rows) as ReassessmentOutcome.Committed
        assertEquals(adjustment(true), result.response.reassessmentTimeAdjustment)
        enqueue(response(input, true).copy(action = "reassessed", timeAdjustment = null))
        assertTrue(repository.commit(input, rows) is ReassessmentOutcome.Failure)
    }
}
