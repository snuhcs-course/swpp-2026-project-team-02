package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.TestFixtures
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.diagnostics.RecordingSink
import com.swpp.licenseplanner.diagnostics.RequestSource
import com.swpp.licenseplanner.diagnostics.TaskSource
import com.swpp.licenseplanner.diagnostics.TaskTelemetry
import com.swpp.licenseplanner.diagnostics.assertAllowlisted
import com.swpp.licenseplanner.domain.Certifications
import com.swpp.licenseplanner.domain.RemainingStudy
import com.swpp.licenseplanner.domain.RemainingStudyFixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Response times of live calls against a local mock server: one sample per dispatched call,
 * labelled by operation, judged at the HTTP exchange and carrying no request data.
 */
class LiveRequestTimingTest {
    private lateinit var server: MockWebServer
    private val sink = RecordingSink()
    private val clock = AtomicLong()
    @Volatile private var consent = true
    private val telemetry = TaskTelemetry(sink, "alpha", "live", consented = { consent }, clock = clock::get)

    private val token = "7f3a".repeat(16)
    private val request: StudyPlanRequest =
        (RequestMapper.map(TestFixtures.completeState()) as MappingResult.Ready).request
    private val file = "license_planner/output/study_plan_20261016T180000000000+0900_abcdef12.csv"
    private val rows = listOf(
        ScheduleRow("study-1", "2026/10/05/18/00", "2026/10/05/19/00", "함수"),
        ScheduleRow("study-2", "2026/10/12/18/00", "2026/10/12/19/00", "차트"),
    )
    private val autoMove = AdjustmentInput(request, file, rows, "study-1")
    private val manualMove = autoMove.copy(manualMove = ManualMove(LocalDateTime.of(2026, 10, 20, 18, 0)))
    private val remaining = RemainingStudyFixtures.plan(false).let {
        RemainingStudyInput(it, RemainingStudy.calculate(it), RemainingStudyFixtures.now.plusMinutes(1))
    }
    private val reassessment = ReassessmentFixtures.input(demo = false)

    private val responses = LinkedBlockingQueue<MockResponse>()

    @Before fun setUp() {
        server = MockWebServer().apply {
            // The server spends a fixed 250 ms on each request it receives.
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    clock.addAndGet(SERVER_NANOS)
                    return responses.poll(5, TimeUnit.SECONDS) ?: MockResponse().setResponseCode(599)
                }
            }
            start()
        }
    }

    @After fun tearDown() { server.shutdown() }

    private val base get() = server.url("/api/v1").toString()
    private fun client(): OkHttpClient = createApiHttpClient().withDeviceCredential(base) { token }
    private fun planning(client: OkHttpClient = client()) = LivePlanningRepository(base, client, requests = telemetry)
    private fun adjustment() = LiveAdjustmentRepository(base, client(), requests = telemetry)
    private fun enqueue(response: MockResponse) = responses.add(response)
    private fun enqueue(status: Int, body: String) = enqueue(MockResponse().setResponseCode(status).setBody(body))
    private fun error(code: String, message: String) = """{"error":{"code":"$code","message":"$message"}}"""

    @Test fun everyLiveCallIsTimedOnceUnderItsOwnOperation() = runBlocking {
        repeat(10) { enqueue(500, error("INTERNAL_ERROR", "x")) }
        LiveQuestionRepository(base, client(), requests = telemetry).load(Certifications.all.first().id)
        planning().generate(request)
        adjustment().adjust(autoMove)
        adjustment().adjust(manualMove)
        adjustment().reload(file)
        adjustment().delete(file)
        LiveRemainingStudyRepository(base, client(), requests = telemetry).replan(remaining)
        val reassess = LiveReassessmentRepository(base, client(), requests = telemetry)
        reassess.questions(Certifications.all.first().id)
        reassess.preview(reassessment)
        // A commit needs the signed preview token, or it is rejected before any request is sent.
        reassess.commit(reassessment.copy(previewToken = "signed-test-preview"), rows)

        assertEquals(10, server.requestCount)
        assertEquals(
            listOf("question_load", "generate", "adjust_auto", "adjust_manual", "plan_reload", "plan_delete",
                "remaining_study", "reassess_questions", "reassess_preview", "reassess_apply").map { "$it:failure" },
            sink.requests(),
        )
        assertEquals(List(10) { 250L }, sink.named(TaskTelemetry.REQUEST_RESULT).map { it.params[TaskTelemetry.ELAPSED_MS] })
        assertAllowlisted(sink.events)
    }

    @Test fun outcomesFollowTheExchangeAndCarryOnlyLabelsAndTime() = runBlocking {
        // A complete 200 is a successful exchange even when the app then rejects its body.
        enqueue(200, "{}")
        enqueue(422, error("VALIDATION_ERROR", "NOT_ENOUGH_TIME: 2026/10/05/18/00 회의 $token"))
        enqueue(429, error("RATE_LIMITED", "slow down"))
        enqueue(504, "gateway timeout")
        enqueue(500, "Traceback: device_token=$token")
        repeat(5) { planning().generate(request) }
        val closed = base
        server.shutdown()
        LivePlanningRepository(closed, createApiHttpClient(), requests = telemetry).generate(request)

        assertEquals(listOf("success", "rejected", "rejected", "timeout", "failure", "failure").map { "generate:$it" },
            sink.requests())
        assertEquals(List(5) { 250L }, sink.named(TaskTelemetry.REQUEST_RESULT).take(5).map { it.params[TaskTelemetry.ELAPSED_MS] })
        assertAllowlisted(sink.events)
        val values = sink.events.flatMap { it.params.values }.map { it.toString() }
        assertTrue(values.none { token in it || "2026" in it || "회의" in it || "/api/v1" in it || "127.0.0.1" in it })
    }

    @Test fun aTimeoutAndItsRetryAreSeparateSamples() = runBlocking {
        enqueue(MockResponse().setBody("{}").setHeadersDelay(2, TimeUnit.SECONDS))
        enqueue(200, "{}")
        val short = client().newBuilder().readTimeout(200, TimeUnit.MILLISECONDS).callTimeout(300, TimeUnit.MILLISECONDS).build()
        val repository = planning(short)
        assertTrue((repository.generate(request) as PlanOutcome.Failure).error is ApiError.RequestTimeout)
        repository.generate(request)
        assertEquals(listOf("generate:timeout", "generate:success"), sink.requests())
    }

    @Test fun cancellingAGenerationRecordsOneCancelledSampleAndNothingLater() = runBlocking {
        enqueue(MockResponse().setBody("{}").setHeadersDelay(1, TimeUnit.SECONDS))
        val waiting = launch(Dispatchers.IO) { planning().generate(request) }
        assertNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        waiting.cancelAndJoin()
        Thread.sleep(1_500) // past the moment the delayed response would have arrived
        assertEquals(listOf("generate:cancelled"), sink.requests())
    }

    @Test fun nothingIsTimedWithoutConsentOrWhenNoCallIsSent() = runBlocking {
        consent = false
        enqueue(200, "{}")
        planning().generate(request)
        assertEquals(1, server.requestCount)

        consent = true
        // Refused locally before dispatch: no identity, or a file name the API cannot hold.
        adjustment().adjust(autoMove.copy(scheduleCsvFile = null))
        adjustment().reload(null)
        adjustment().delete("plans/unknown.csv")
        LiveRemainingStudyRepository(base, client(), requests = telemetry)
            .replan(remaining.copy(source = RemainingStudyFixtures.plan(true)))
        LiveReassessmentRepository(base, client(), requests = telemetry).preview(ReassessmentFixtures.input(demo = true))

        assertEquals(1, server.requestCount)
        assertTrue(sink.events.isEmpty())
    }

    @Test fun aFlowSourceLabelsEveryCallItMakesAndNothingElse() = runBlocking {
        repeat(5) { enqueue(200, "{}") }
        withContext(RequestSource(TaskSource.CalendarAuto)) {
            adjustment().adjust(manualMove)
            adjustment().reload(file)
        }
        withContext(RequestSource(TaskSource.CheckInFollowUp)) {
            LiveRemainingStudyRepository(base, client(), requests = telemetry).replan(remaining)
        }
        // The same repositories outside any flow, for a different purpose, carry no source.
        adjustment().reload(file)
        planning().generate(request)

        assertEquals(listOf("adjust_manual:success", "plan_reload:success", "remaining_study:success", "plan_reload:success",
            "generate:success"), sink.requests())
        assertEquals(listOf("adjust_manual:calendar_auto", "plan_reload:calendar_auto", "remaining_study:check_in_follow_up"),
            sink.requestSources())
        assertAllowlisted(sink.events)
    }

    @Test fun theSourceSurvivesARejectionATimeoutAndACancellation() = runBlocking {
        enqueue(422, error("VALIDATION_ERROR", "x"))
        enqueue(MockResponse().setBody("{}").setHeadersDelay(2, TimeUnit.SECONDS))
        enqueue(MockResponse().setBody("{}").setHeadersDelay(1, TimeUnit.SECONDS))
        val short = client().newBuilder().readTimeout(200, TimeUnit.MILLISECONDS).callTimeout(300, TimeUnit.MILLISECONDS).build()
        withContext(RequestSource(TaskSource.UserChosen)) {
            adjustment().adjust(manualMove)
            LiveAdjustmentRepository(base, short, requests = telemetry).adjust(manualMove)
        }
        val waiting = launch(Dispatchers.IO + RequestSource(TaskSource.WholePlanReplan)) { planning().generate(request) }
        assertNotNull(server.takeRequest(2, TimeUnit.SECONDS)) // the rejected move
        assertNotNull(server.takeRequest(2, TimeUnit.SECONDS)) // the timed-out move
        assertNotNull(server.takeRequest(2, TimeUnit.SECONDS)) // the generation waiting
        waiting.cancelAndJoin()
        Thread.sleep(1_500)

        assertEquals(listOf("adjust_manual:rejected", "adjust_manual:timeout", "generate:cancelled"), sink.requests())
        assertEquals(listOf("adjust_manual:user_chosen", "adjust_manual:user_chosen", "generate:whole_plan_replan"), sink.requestSources())
    }

    private companion object {
        const val SERVER_NANOS = 250_000_000L
    }
}
