package com.swpp.licenseplanner.ui

import com.swpp.licenseplanner.TestFixtures
import com.swpp.licenseplanner.data.AdjustmentInput
import com.swpp.licenseplanner.data.AdjustmentOutcome
import com.swpp.licenseplanner.data.AdjustmentRepository
import com.swpp.licenseplanner.data.ApiError
import com.swpp.licenseplanner.data.BytesPlanStore
import com.swpp.licenseplanner.data.ApiJson
import com.swpp.licenseplanner.data.DeleteOutcome
import com.swpp.licenseplanner.data.DemoAdjustmentRepository
import com.swpp.licenseplanner.data.DemoPlanningRepository
import com.swpp.licenseplanner.data.LivePlanningRepository
import com.swpp.licenseplanner.data.MemoryPlanBytes
import com.swpp.licenseplanner.data.PlanBytes
import com.swpp.licenseplanner.data.PlanOutcome
import com.swpp.licenseplanner.data.PlanStorageScope
import com.swpp.licenseplanner.data.PlanningRepository
import com.swpp.licenseplanner.data.QuestionOutcome
import com.swpp.licenseplanner.data.QuestionRepository
import com.swpp.licenseplanner.data.ReloadOutcome
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.diagnostics.RecordingSink
import com.swpp.licenseplanner.diagnostics.TaskTelemetry
import com.swpp.licenseplanner.diagnostics.assertAllowlisted
import com.swpp.licenseplanner.domain.Certifications
import com.swpp.licenseplanner.domain.CreationStep
import com.swpp.licenseplanner.domain.CurrentLevel
import com.swpp.licenseplanner.domain.StudyCheckInStatus
import com.swpp.licenseplanner.domain.Weekday
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/**
 * Evaluator task events emitted by the view model: one start per admitted attempt, one result at
 * its user-visible checkpoint, and nothing while diagnostics are off.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TaskTelemetryViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val scope = PlanStorageScope.of(demo = false, apiBaseUrl = "http://test/api/v1")
    private val disk = MemoryPlanBytes()
    private val sink = RecordingSink()
    private var consent = true
    @Volatile private var clock = 0L
    private val telemetry = TaskTelemetry(sink, "alpha", "live", consented = { consent }, clock = { clock })

    private val fileA = "license_planner/output/study_plan_a.csv"
    private val rowsA = listOf(
        ScheduleRow("study-1", "2026/10/05/18/00", "2026/10/05/19/00", "함수"),
        ScheduleRow("study-2", "2026/10/12/18/00", "2026/10/12/19/00", "차트"),
    )
    private val planA = StudyPlanResponse(rowsA, "csv-a", "요약 A", fileA)
    private val adjustedA = StudyPlanResponse(
        rowsA.map { if (it.scheduleId == "study-1") it.copy(startDate = "2026/10/19/18/00", endDate = "2026/10/19/19/00") else it },
        "csv-a2", null, null,
    )

    private class FakeQuestions : QuestionRepository {
        override suspend fun load(certificationId: String) = QuestionOutcome.Loaded(TestFixtures.publicQuestions())
    }

    private class FakePlanning(vararg replies: PlanOutcome) : PlanningRepository {
        val queue = ArrayDeque(replies.toList())
        val requests = mutableListOf<StudyPlanRequest>()
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun generate(request: StudyPlanRequest): PlanOutcome {
            requests += request
            gate?.await()
            return queue.removeFirst()
        }
    }

    private class FakeAdjustment(vararg replies: AdjustmentOutcome) : AdjustmentRepository {
        val queue = ArrayDeque(replies.toList())
        override suspend fun adjust(input: AdjustmentInput) = queue.removeFirst()
        override suspend fun reload(scheduleCsvFile: String?): ReloadOutcome = error("unused")
        override suspend fun delete(scheduleCsvFile: String): DeleteOutcome = error("unused")
    }

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    /** Walks creation as the screens do: questions, results, then availability with Monday 18:00–20:00. */
    private fun TestScope.open(
        planning: PlanningRepository = FakePlanning(PlanOutcome.Success(planA, false)),
        adjustment: AdjustmentRepository = FakeAdjustment(),
        bytes: PlanBytes = disk,
    ): PlanFormViewModel {
        val vm = PlanFormViewModel(
            FakeQuestions(), planning, adjustment, LocalDate.of(2026, 10, 5),
            BytesPlanStore(bytes, scope, dispatcher),
            calendarReadRepository = ClearCalendarForTest,
            currentDate = { LocalDate.of(2026, 10, 31) },
            telemetry = telemetry,
        )
        advanceUntilIdle()
        vm.selectCertification(Certifications.all.first().id)
        vm.setExamDate(LocalDate.of(2026, 11, 16))
        vm.setLevel(CurrentLevel.INTERMEDIATE)
        vm.showQuestion(0)
        vm.reachCreationStep(CreationStep.QUESTIONS)
        vm.loadQuestions()
        advanceUntilIdle()
        vm.form.value.questions.forEach { vm.answer(it.id, it.correctAnswer) }
        vm.reachCreationStep(CreationStep.RESULTS)
        vm.reachCreationStep(CreationStep.AVAILABILITY)
        vm.setDayEnabled(Weekday.MONDAY, true)
        vm.stepDuration(Weekday.MONDAY, 2)
        return vm
    }

    @Test fun eachFeatureCountsOnceAtItsCheckpointAndRedrawsAddNothing() = runTest(dispatcher) {
        val vm = open(adjustment = FakeAdjustment(AdjustmentOutcome.Success(adjustedA)))
        // Reaching the open availability step again continues the same attempt.
        vm.reachCreationStep(CreationStep.AVAILABILITY)
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(PlanStorage.Ready, vm.storage.value)

        assertTrue(vm.selectPlan(1))
        vm.selectFailedSession("study-1")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()

        vm.openSavedPlan(1)
        vm.savedPlanShown(1)
        vm.savedPlanShown(1) // recomposition or rotation of the same view
        vm.savedPlanShown(2) // a plan view not opened from the list

        assertTrue(vm.startCheckIn(1, "study-2"))
        vm.chooseCheckInStatus(StudyCheckInStatus.Done)
        assertTrue(vm.saveCheckIn())
        advanceUntilIdle()

        assertEquals(listOf("assessment", "availability", "generate", "adjust_auto", "plan_reopen", "study_check_in"), sink.starts())
        assertEquals(
            listOf("assessment:success", "availability:success", "generate:success", "adjust_auto:success",
                "plan_reopen:success", "study_check_in:success"),
            sink.results(),
        )
        assertAllowlisted(sink.events)
    }

    @Test fun anUnsavedPlanFailsItsAttemptAndOnlyALocalRetryRecoversIt() = runTest(dispatcher) {
        val planning = FakePlanning(PlanOutcome.Success(planA, false))
        val vm = open(planning)
        disk.failWrites = true
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(PlanStorage.SaveFailure, vm.storage.value)
        vm.retrySave()
        advanceUntilIdle()
        disk.failWrites = false
        vm.retrySave()
        advanceUntilIdle()

        assertEquals(PlanStorage.Ready, vm.storage.value)
        assertEquals(1, planning.requests.size)
        assertEquals(listOf("generate", "local_save_recovery:local_retry", "local_save_recovery:local_retry"),
            sink.starts().drop(2))
        assertEquals(listOf("generate:failure:local_storage", "local_save_recovery:failure:local_storage",
            "local_save_recovery:success"), sink.results().drop(2))
        // The first attempt keeps its storage failure; the recovery never becomes its success.
        assertTrue("generate:success" !in sink.results())
    }

    @Test fun aTimeoutAndItsRetryAreSeparateAttempts() = runTest(dispatcher) {
        val vm = open(FakePlanning(PlanOutcome.Failure(ApiError.RequestTimeout("read timed out")), PlanOutcome.Success(planA, false)))
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        vm.retryAfterCalendarCheck()
        advanceUntilIdle()
        assertEquals(listOf("generate", "generate"), sink.starts().filter { it == "generate" })
        assertEquals(listOf("generate:failure:timeout", "generate:success"), sink.results().filter { it.startsWith("generate") })
    }

    @Test fun cancellationIsDistinctFromAnInterruptedAttempt() = runTest(dispatcher) {
        val cancelled = FakePlanning(PlanOutcome.Success(planA, false)).apply { gate = CompletableDeferred() }
        val vm = open(cancelled)
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertTrue(vm.cancelGeneration())
        cancelled.gate!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("generate:cancelled"), sink.results().filter { it.startsWith("generate") })

        // A process that ends while waiting leaves only the start.
        val waiting = FakePlanning(PlanOutcome.Success(planA, false)).apply { gate = CompletableDeferred() }
        sink.events.clear()
        val other = open(waiting)
        assertTrue(other.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertTrue("generate" in sink.starts())
        assertTrue(sink.results().none { it.startsWith("generate") })
    }

    @Test fun aRejectedRequestSendsOnlyItsCategory() = runTest(dispatcher) {
        val vm = open(FakePlanning(
            PlanOutcome.Failure(ApiError.InvalidInput("NOT_ENOUGH_TIME: token=abc123 2026/10/05/18/00 회의")),
            PlanOutcome.Failure(ApiError.ServerFailure(500, rawDiagnostic = "Traceback: device_token=abc123")),
        ))
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        vm.retryAfterCalendarCheck()
        advanceUntilIdle()
        assertEquals(listOf("generate:expected_rejection:no_capacity", "generate:failure:upstream_failure"),
            sink.results().filter { it.startsWith("generate") })
        assertAllowlisted(sink.events)
        val values = sink.events.flatMap { it.params.values }.map { it.toString() }
        assertTrue(values.none { "abc123" in it || "2026" in it || "회의" in it || fileA in it })
    }

    @Test fun calendarImportsSucceedOnAcceptedRowsAndRecordADenial() = runTest(dispatcher) {
        val vm = open()
        assertTrue(vm.startCalendarRead())
        vm.onCalendarReadPermission(true)
        advanceUntilIdle()
        assertTrue(vm.startCalendarRead())
        vm.onCalendarReadPermission(false)
        vm.onCalendarReadPermission(false) // a duplicate permission callback
        assertEquals(listOf("calendar_import:success", "calendar_import:expected_rejection:calendar_unavailable"),
            sink.results().filter { it.startsWith("calendar_import") })
    }

    @Test fun foregroundEntriesRecordOneActiveDay() = runTest(dispatcher) {
        val vm = open()
        vm.enterForeground(true)
        vm.enterForeground(true)
        vm.leaveForeground()
        vm.enterForeground(false)
        assertEquals(1, sink.named(TaskTelemetry.ACTIVE_DAY).size)
    }

    /** Runs queued main-thread work until [expected] storage, while a real HTTP call completes elsewhere. */
    private fun TestScope.awaitStorage(vm: PlanFormViewModel, expected: PlanStorage) {
        repeat(300) {
            runCurrent()
            if (vm.storage.value == expected) return
            Thread.sleep(10)
        }
        fail("storage stayed ${vm.storage.value}")
    }

    @Test fun aSlowLocalSaveAndItsLocalRetryStayOutOfTheRequestTime() = runTest(dispatcher) {
        val server = MockWebServer().apply {
            // The server spends 300 ms on the request.
            this.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    clock += 300_000_000L
                    return MockResponse().setBody(ApiJson.encodeToString(StudyPlanResponse.serializer(), planA))
                }
            }
            start()
        }
        try {
            // Each local write takes five seconds.
            val slowDisk = object : PlanBytes {
                override fun read() = disk.read()
                override fun write(bytes: ByteArray) {
                    clock += 5_000_000_000L
                    disk.write(bytes)
                }
            }
            val vm = open(LivePlanningRepository(server.url("/api/v1").toString(), requests = telemetry), bytes = slowDisk)
            disk.failWrites = true
            assertTrue(vm.generateAfterCalendarCheck())
            awaitStorage(vm, PlanStorage.SaveFailure)
            disk.failWrites = false
            vm.retrySave()
            advanceUntilIdle()

            assertEquals(PlanStorage.Ready, vm.storage.value)
            assertEquals(1, server.requestCount)
            assertEquals(listOf("generate:success"), sink.requests())
            assertEquals(300L, sink.named(TaskTelemetry.REQUEST_RESULT).single().params[TaskTelemetry.ELAPSED_MS])
            val generate = sink.named(TaskTelemetry.RESULT).single { it.params[TaskTelemetry.TASK] == "generate" }
            assertEquals("failure", generate.params[TaskTelemetry.RESULT_KEY])
            assertTrue(generate.params[TaskTelemetry.ELAPSED_MS] as Long >= 5_300L)
            assertEquals("local_save_recovery:success", sink.results().last())
            assertAllowlisted(sink.events)
        } finally {
            server.shutdown()
        }
    }

    @Test fun demoPlanningAndAdjustmentTimeNoRequest() = runTest(dispatcher) {
        val vm = open(DemoPlanningRepository(), DemoAdjustmentRepository())
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertTrue(vm.selectPlan(1))
        vm.selectFailedSession(vm.plans.value.single().current.schedules.first().scheduleId)
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        assertTrue("generate:success" in sink.results())
        assertTrue(sink.results().any { it.startsWith("adjust_auto:") })
        assertTrue(sink.requests().isEmpty())
    }

    @Test fun declinedDiagnosticsRecordNothingAndLeaveTheFlowUnchanged() = runTest(dispatcher) {
        consent = false
        val vm = open(adjustment = FakeAdjustment(AdjustmentOutcome.Success(adjustedA)))
        vm.enterForeground(true)
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertTrue(vm.selectPlan(1))
        vm.selectFailedSession("study-1")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        assertEquals(adjustedA.schedules, vm.plans.value.single().current.schedules)
        assertFalse(sink.events.isNotEmpty())
    }
}
