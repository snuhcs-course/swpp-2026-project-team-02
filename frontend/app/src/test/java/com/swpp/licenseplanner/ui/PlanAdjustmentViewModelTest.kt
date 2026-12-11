package com.swpp.licenseplanner.ui

import com.swpp.licenseplanner.domain.Certifications
import com.swpp.licenseplanner.domain.PlanGrouping
import com.swpp.licenseplanner.TestFixtures
import com.swpp.licenseplanner.data.AdjustmentInput
import com.swpp.licenseplanner.data.AdjustmentOutcome
import com.swpp.licenseplanner.data.AdjustmentRepository
import com.swpp.licenseplanner.data.ApiError
import com.swpp.licenseplanner.data.ApiJson
import com.swpp.licenseplanner.data.BytesPlanStore
import com.swpp.licenseplanner.data.DemoAdjustmentRepository
import com.swpp.licenseplanner.data.LiveAdjustmentRepository
import com.swpp.licenseplanner.data.LocalPlanStore
import com.swpp.licenseplanner.data.MappingResult
import com.swpp.licenseplanner.data.MoveRoute
import com.swpp.licenseplanner.data.PlanEditOutcome
import com.swpp.licenseplanner.data.PlanEditRepository
import com.swpp.licenseplanner.data.RequestMapper
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.WireDateTime
import com.swpp.licenseplanner.ui.screens.CalendarMoveProblem
import com.swpp.licenseplanner.data.ManualMove
import com.swpp.licenseplanner.data.MemoryPlanBytes
import com.swpp.licenseplanner.data.PlanOutcome
import com.swpp.licenseplanner.data.PlanSnapshot
import com.swpp.licenseplanner.data.PlanStorageScope
import com.swpp.licenseplanner.data.PlanStoreLoad
import com.swpp.licenseplanner.data.PlanningRepository
import com.swpp.licenseplanner.data.QuestionOutcome
import com.swpp.licenseplanner.data.QuestionRepository
import com.swpp.licenseplanner.data.ReloadOutcome
import com.swpp.licenseplanner.data.createApiHttpClient
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.data.model.TimeWindow
import com.swpp.licenseplanner.domain.CurrentLevel
import com.swpp.licenseplanner.domain.ManualMoveRejection
import com.swpp.licenseplanner.domain.PlanRecovery
import com.swpp.licenseplanner.domain.StudyCheckIn
import com.swpp.licenseplanner.domain.StudyCheckInStatus
import com.swpp.licenseplanner.domain.Weekday
import com.swpp.licenseplanner.ui.screens.PlanReload
import com.swpp.licenseplanner.ui.screens.movedScheduleId
import com.swpp.licenseplanner.ui.screens.planReload
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/** Session plans and adjustment lifecycle, with fake or local repositories. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlanAdjustmentViewModelTest {
    private fun removed(move: SessionMove) = listOf(RemovedStudySchedule(
        PlanGrouping.sessions(listOf(move.before)).single(),
        PlanGrouping.sessions(listOf(move.after)).single(),
    ))

    private val dispatcher = StandardTestDispatcher()

    private class FakeQuestions(private val questions: QuestionOutcome) : QuestionRepository {
        override suspend fun load(certificationId: String) = questions
    }

    private class FakePlanning(vararg replies: PlanOutcome) : PlanningRepository {
        val queue = ArrayDeque(replies.toList())
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun generate(request: StudyPlanRequest): PlanOutcome {
            gate?.await()
            return queue.removeFirst()
        }
    }

    /**
     * Records every input and reload identity; each call waits for [gate] or [reloadGate]
     * when set (the delayed fake). [beforeReply] runs once a reply is ready, before it is returned.
     */
    private class FakeAdjustment(vararg replies: AdjustmentOutcome) : AdjustmentRepository {
        val queue = ArrayDeque(replies.toList())
        val inputs = mutableListOf<AdjustmentInput>()
        var gate: CompletableDeferred<Unit>? = null
        val reloads = ArrayDeque<ReloadOutcome>()
        val reloadIdentities = mutableListOf<String?>()
        var reloadGate: CompletableDeferred<Unit>? = null
        var beforeReply: (() -> Unit)? = null
        override suspend fun adjust(input: AdjustmentInput): AdjustmentOutcome {
            inputs += input
            gate?.await()
            beforeReply?.invoke()
            return queue.removeFirst()
        }
        override suspend fun reload(scheduleCsvFile: String?): ReloadOutcome {
            reloadIdentities += scheduleCsvFile
            reloadGate?.await()
            return reloads.removeFirst()
        }
    }

    private val mondayWindows = mapOf("monday" to listOf(TimeWindow("18:00", durationMinutes = 120)))
    private val wednesdayWindows = mapOf("wednesday" to listOf(TimeWindow("18:00", durationMinutes = 60)))

    private val fileA = "license_planner/output/study_plan_a.csv"
    private val fileB = "license_planner/output/study_plan_b.csv"
    private val rowsA = listOf(
        ScheduleRow("study-1", "2026/10/05/18/00", "2026/10/05/19/00", "함수"),
        ScheduleRow("study-2", "2026/10/05/19/00", "2026/10/05/20/00", "차트"),
        ScheduleRow("external-1", "2026/10/06/18/00", "2026/10/06/19/00", ""),
    )
    private val rowsB = listOf(
        ScheduleRow("study-1", "2026/10/07/18/00", "2026/10/07/19/00", "셀 참조"),
        ScheduleRow("study-2", "2026/10/14/18/00", "2026/10/14/19/00", "셀 참조"),
    )
    private val planA = StudyPlanResponse(rowsA, "csv-a", "요약 A", fileA)
    private val planB = StudyPlanResponse(rowsB, "csv-b", "요약 B", fileB)

    /** study-1 of A moved to the next Monday. */
    private val movedA = rowsA.map { if (it.scheduleId == "study-1") it.copy(startDate = "2026/10/12/18/00", endDate = "2026/10/12/19/00") else it }
    private val adjustedA = StudyPlanResponse(movedA, "csv-a2", null, null)

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    /** A loaded, complete form with Monday 18:00–20:00 (plan A's windows) and a restored empty collection. */
    private val storageScope = PlanStorageScope.of(demo = false, apiBaseUrl = "http://test/api/v1")

    private fun TestScope.viewModel(
        planning: PlanningRepository,
        adjustment: AdjustmentRepository,
        bytes: MemoryPlanBytes = MemoryPlanBytes(),
        minute: (() -> LocalDateTime)? = null,
    ) = PlanFormViewModel(
        FakeQuestions(QuestionOutcome.Loaded(TestFixtures.publicQuestions())),
        planning,
        adjustment,
        LocalDate.of(2026, 10, 5),
        BytesPlanStore(bytes, storageScope, dispatcher),

        calendarReadRepository = ClearCalendarForTest,
        currentMinute = minute ?: { LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul")).withSecond(0).withNano(0) },
    ).apply {
            selectCertification(Certifications.all.first().id)
            setExamDate(LocalDate.of(2026, 11, 16))
            setLevel(CurrentLevel.INTERMEDIATE)
            loadQuestions()
            advanceUntilIdle()
            form.value.questions.forEach { answer(it.id, it.correctAnswer) }
            setDayEnabled(Weekday.MONDAY, true)
            stepDuration(Weekday.MONDAY, 2)
        }

    /** Switches the form to plan B's Wednesday 18:00–19:00 window. */
    private fun PlanFormViewModel.switchToWednesday() {
        setDayEnabled(Weekday.MONDAY, false)
        setDayEnabled(Weekday.WEDNESDAY, true)
    }

    private fun TestScope.generateAB(vm: PlanFormViewModel) {
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        vm.switchToWednesday()
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
    }

    private fun PlanFormViewModel.plan(ordinal: Int) = plans.value.single { it.ordinal == ordinal }

    private fun PlanFormViewModel.select(ordinal: Int, scheduleId: String) {
        assertTrue(selectPlan(ordinal))
        selectFailedSession(scheduleId)
    }

    /** The saved result of moving [id] from its row in [sent] to its row in [returned]. */
    private fun savedMove(sent: List<ScheduleRow>, returned: List<ScheduleRow>, id: String = "study-1"): AdjustmentState.Success {
        val move = SessionMove(sent.single { it.scheduleId == id }, returned.single { it.scheduleId == id })
        return AdjustmentState.Success(id, move, MoveSave.Saved, removed(move))
    }

    // --- Canonical session collection ---

    @Test fun twoPlansSharingStudy1StaySeparateWithOriginalWindows() = runTest(dispatcher) {
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), FakeAdjustment())
        generateAB(vm)
        vm.setDayEnabled(Weekday.FRIDAY, true) // a later edit

        assertEquals(listOf(1, 2), vm.plans.value.map { it.ordinal })
        assertEquals(rowsA, vm.plan(1).current.schedules)
        assertEquals(rowsB, vm.plan(2).current.schedules)
        assertEquals(mondayWindows, vm.plan(1).original.weeklyAvailability)
        assertEquals(wednesdayWindows, vm.plan(2).original.weeklyAvailability)
        assertEquals(fileA, vm.plan(1).scheduleCsvFile)
        assertTrue(vm.selectPlan(2))
        assertEquals(2, vm.adjustment.value.planOrdinal)
    }

    @Test fun sameFileFromSeparateGenerationsMakesTwoEntries() = runTest(dispatcher) {
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planA, false)), FakeAdjustment())
        vm.generateAfterCalendarCheck()
        advanceUntilIdle()
        vm.generateAfterCalendarCheck()
        advanceUntilIdle()
        assertEquals(listOf(1, 2), vm.plans.value.map { it.ordinal })
        assertEquals(listOf(fileA, fileA), vm.plans.value.map { it.scheduleCsvFile })
        assertEquals(2, vm.generatedPlan.value)
    }

    @Test fun revisitingTheResultRegistersNothing() = runTest(dispatcher) {
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false)), FakeAdjustment())
        vm.generateAfterCalendarCheck()
        advanceUntilIdle()
        // Result, list and adjustment screens only read state.
        repeat(3) { vm.selectPlan(1); vm.retryAfterCalendarCheck() }
        advanceUntilIdle()
        assertEquals(1, vm.plans.value.size)
        assertEquals(1, vm.generatedPlan.value)
    }

    @Test fun formEditsFailuresAndShortfallKeepPlans() = runTest(dispatcher) {
        val vm = viewModel(
            FakePlanning(
                PlanOutcome.Success(planA, false),
                PlanOutcome.Failure(ApiError.ServerFailure(502)),
                PlanOutcome.DemoShortfall(required = 12, available = 3),
            ),
            FakeAdjustment(),
        )
        vm.generateAfterCalendarCheck()
        advanceUntilIdle()
        val stored = vm.plans.value

        vm.switchToWednesday()
        assertEquals(GenerationState.Idle, vm.generation.value)
        assertNull(vm.generatedPlan.value)
        vm.generateAfterCalendarCheck()
        advanceUntilIdle()
        assertEquals(GenerationState.Failure(ApiError.ServerFailure(502)), vm.generation.value)
        vm.stepDuration(Weekday.WEDNESDAY, 1)
        vm.generateAfterCalendarCheck()
        advanceUntilIdle()
        assertEquals(GenerationState.DemoShortfall(12, 3), vm.generation.value)

        assertEquals(stored, vm.plans.value)
        assertEquals(mondayWindows, vm.plan(1).original.weeklyAvailability)
    }

    @Test fun missingLiveIdentityIsViewableButNotAdjustable() = runTest(dispatcher) {
        val adjustment = FakeAdjustment()
        val vm = viewModel(
            FakePlanning(
                PlanOutcome.Success(planA.copy(scheduleCsvFile = null), false),
                PlanOutcome.Success(planA.copy(scheduleCsvFile = "  "), false),
                PlanOutcome.Success(planA.copy(scheduleCsvFile = null), true),
            ),
            adjustment,
        )
        repeat(3) { vm.generateAfterCalendarCheck(); advanceUntilIdle() }

        assertEquals(listOf(false, false, true), vm.plans.value.map { it.hasIdentity })
        assertEquals(listOf(null, null, null), vm.plans.value.map { it.scheduleCsvFile })
        for (ordinal in 1..2) {
            vm.select(ordinal, "study-1")
            assertEquals(rowsA, vm.plan(ordinal).current.schedules)
            assertFalse(vm.submitAdjustment())
        }
        advanceUntilIdle()
        assertTrue(adjustment.inputs.isEmpty())
    }

    @Test fun emptyPlanIsKeptAndCannotBeAdjusted() = runTest(dispatcher) {
        val adjustment = FakeAdjustment()
        val vm = viewModel(FakePlanning(PlanOutcome.Success(StudyPlanResponse(emptyList(), scheduleCsvFile = fileA), false)), adjustment)
        vm.generateAfterCalendarCheck()
        advanceUntilIdle()
        assertEquals(0, vm.plan(1).studyCount)
        vm.select(1, "study-1")
        assertNull(vm.adjustment.value.failedScheduleId)
        assertFalse(vm.submitAdjustment())
        assertTrue(adjustment.inputs.isEmpty())
    }

    @Test fun selectionRulesForStudyExternalAndPlans() = runTest(dispatcher) {
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), FakeAdjustment())
        generateAB(vm)

        vm.select(1, "study-1")
        vm.selectFailedSession("external-1") // external rows are not selectable
        vm.selectFailedSession("study-9") // not in this plan
        assertEquals("study-1", vm.adjustment.value.failedScheduleId)
        vm.selectFailedSession("study-2")
        assertEquals(AdjustmentSelection(1, "study-2"), vm.adjustment.value)

        assertTrue(vm.selectPlan(1)) // same plan keeps the selection
        assertEquals("study-2", vm.adjustment.value.failedScheduleId)
        assertTrue(vm.selectPlan(2)) // another plan starts clean
        assertEquals(AdjustmentSelection(2), vm.adjustment.value)
        assertTrue(vm.selectPlan(1)) // and a ready plan's earlier choice is not restored
        assertEquals(AdjustmentSelection(1), vm.adjustment.value)
        assertFalse(vm.selectPlan(99))
    }

    @Test fun clearingAnUnsentChoiceLeavesNoSelectionAndSendsNothing() = runTest(dispatcher) {
        val adjustment = FakeAdjustment(AdjustmentOutcome.Failure(ApiError.ServerFailure(502)))
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), adjustment)
        generateAB(vm)
        val plansBefore = vm.plans.value

        vm.select(1, "study-1")
        vm.selectFailedSession("study-2")
        assertEquals(AdjustmentSelection(1, "study-2"), vm.adjustment.value)
        assertTrue(vm.clearFailedSession())
        assertEquals(AdjustmentSelection(1), vm.adjustment.value)
        assertFalse(vm.clearFailedSession()) // nothing left to clear
        assertFalse(vm.submitAdjustment())
        advanceUntilIdle()
        assertEquals(0, adjustment.inputs.size)
        assertEquals(plansBefore, vm.plans.value)

        // A sent choice with a retry offered keeps its selection and its retry.
        vm.selectFailedSession("study-1")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        val failed = AdjustmentSelection(1, "study-1", AdjustmentState.Failure(ApiError.ServerFailure(502)))
        assertEquals(failed, vm.adjustment.value)
        assertFalse(vm.clearFailedSession())
        assertEquals(failed, vm.adjustment.value)
        assertEquals(1, adjustment.inputs.size)
    }

    @Test fun leavingTheFlowDropsOnlyAnIdleChoice() = runTest(dispatcher) {
        val adjustment = FakeAdjustment(AdjustmentOutcome.Failure(ApiError.ServerFailure(502)))
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), adjustment)
        generateAB(vm)

        vm.select(1, "study-1")
        report(vm, 1, "study-2", StudyCheckInStatus.Done) // a report from the flow keeps the choice
        assertEquals(AdjustmentSelection(1, "study-1"), vm.adjustment.value)
        vm.leaveAdjustment()
        assertEquals(AdjustmentSelection(1), vm.adjustment.value)
        assertTrue(vm.selectPlan(1))
        assertEquals(AdjustmentSelection(1), vm.adjustment.value)

        vm.selectFailedSession("study-1")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        val failed = vm.adjustment.value
        vm.leaveAdjustment() // an outcome with retry keeps its existing handling
        assertEquals(failed, vm.adjustment.value)
        assertEquals(1, adjustment.inputs.size)
    }

    @Test fun leavingOrClearingKeepsTheReloadRecoveryTarget() = runTest(dispatcher) {
        val adjustment = FakeAdjustment()
        val vm = failA(ApiError.Connection, adjustment)
        assertTrue(vm.selectPlan(1))
        assertFalse(vm.clearFailedSession())
        vm.leaveAdjustment()
        assertTrue(vm.selectPlan(2))
        assertTrue(vm.selectPlan(1))
        assertEquals(AdjustmentSelection(1, "study-1"), vm.adjustment.value)
        assertFalse(vm.clearFailedSession())
        vm.leaveAdjustment()
        assertEquals(AdjustmentSelection(1, "study-1"), vm.adjustment.value)
        assertEquals(PlanRecovery.ReloadRequired, vm.plan(1).recovery)
        assertEquals("study-1", vm.plan(1).recoveryScheduleId)
        assertEquals(1, adjustment.inputs.size)
    }

    @Test fun readyPlansRestoreNoOutcomeOrRetryOnReturn() = runTest(dispatcher) {
        for (isDemo in listOf(false, true)) {
            val adjustment = FakeAdjustment(AdjustmentOutcome.Success(adjustedA), AdjustmentOutcome.Failure(ApiError.ServerFailure(502)))
            val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, isDemo), PlanOutcome.Success(planB, isDemo)), adjustment)
            generateAB(vm)
            vm.select(1, "study-1")
            assertTrue(vm.submitAdjustment())
            advanceUntilIdle()
            assertEquals(savedMove(rowsA, movedA), vm.adjustment.value.state)
            val success = vm.adjustment.value.state as AdjustmentState.Success
            assertEquals("study-1", success.targetScheduleId)
            assertEquals("study-1", success.removedSessions.single().original.scheduleId)
            assertEquals("2026-10-12T18:00", success.removedSessions.single().destination?.start.toString())
            assertTrue(vm.selectPlan(2))
            assertTrue(vm.selectPlan(1))
            assertEquals(AdjustmentSelection(1), vm.adjustment.value)

            vm.selectFailedSession("study-2")
            assertTrue(vm.submitAdjustment())
            advanceUntilIdle()
            assertEquals(AdjustmentSelection(1, "study-2", AdjustmentState.Failure(ApiError.ServerFailure(502))), vm.adjustment.value)
            assertTrue(vm.selectPlan(2))
            assertTrue(vm.selectPlan(1))
            assertEquals(AdjustmentSelection(1), vm.adjustment.value)
            vm.retryAdjustment() // the earlier request is not kept across plans
            assertFalse(vm.submitAdjustment())
            advanceUntilIdle()
            assertEquals(2, adjustment.inputs.size)
            assertEquals(listOf(null, null), vm.plans.value.map { it.recoveryScheduleId })
            assertTrue(adjustment.reloadIdentities.isEmpty())
        }
    }

    // --- Adjustment lifecycle ---

    @Test fun delayedAdjustmentLocksEverythingThenReplacesOnlyItsPlan() = runTest(dispatcher) {
        val adjustment = FakeAdjustment(AdjustmentOutcome.Success(adjustedA)).apply { gate = CompletableDeferred() }
        val planning = FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false), PlanOutcome.Success(planB, false))
        val vm = viewModel(planning, adjustment)
        generateAB(vm)
        val planBBefore = vm.plan(2)

        vm.select(1, "study-1")
        assertTrue(vm.submitAdjustment())
        assertFalse(vm.submitAdjustment())
        advanceUntilIdle()
        assertEquals(AdjustmentState.Loading, vm.adjustment.value.state)
        assertFalse(vm.selectPlan(2))
        vm.selectFailedSession("study-2")
        assertFalse(vm.generateAfterCalendarCheck())
        vm.retryAdjustment()
        assertEquals(AdjustmentSelection(1, "study-1", AdjustmentState.Loading), vm.adjustment.value)

        adjustment.gate!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, adjustment.inputs.size)
        assertEquals(AdjustmentSelection(1, null, savedMove(rowsA, movedA)), vm.adjustment.value)
        val success = vm.adjustment.value.state as AdjustmentState.Success
        assertEquals(1, vm.adjustment.value.planOrdinal)
        assertNull(vm.adjustment.value.failedScheduleId)
        assertEquals("study-1", success.targetScheduleId)
        assertEquals("2026-10-12T18:00", success.removedSessions.single().destination?.start.toString())
        val updated = vm.plan(1)
        assertEquals(movedA, updated.current.schedules)
        assertEquals("csv-a2", updated.current.scheduleCsv)
        assertNull(updated.current.agentSummary) // no stale generation summary
        assertEquals(fileA, updated.scheduleCsvFile)
        assertEquals(mondayWindows, updated.original.weeklyAvailability)
        assertEquals(planBBefore, vm.plan(2))
        assertEquals(2, vm.plans.value.size)
        assertTrue(vm.generateAfterCalendarCheck()) // unlocked
    }

    @Test fun generationInFlightBlocksAdjustment() = runTest(dispatcher) {
        val planning = FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false))
        val adjustment = FakeAdjustment()
        val vm = viewModel(planning, adjustment)
        vm.generateAfterCalendarCheck()
        advanceUntilIdle()
        vm.select(1, "study-1")
        planning.gate = CompletableDeferred()
        vm.stepDuration(Weekday.MONDAY, 1)
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertFalse(vm.submitAdjustment())
        assertTrue(adjustment.inputs.isEmpty())
    }

    @Test fun failuresKeepPlanSelectionAndIdentity() = runTest(dispatcher) {
        val failures = mapOf(
            ApiError.InvalidResponse("unexpected action cancelled_external") to PlanRecovery.ReloadRequired,
            ApiError.InvalidInput("unknown schedule_csv_file") to PlanRecovery.Ready,
            ApiError.Configuration to PlanRecovery.Ready,
            ApiError.ServerFailure(500) to PlanRecovery.Ready,
            ApiError.ServerUnavailable("busy") to PlanRecovery.Ready,
            ApiError.Connection to PlanRecovery.ReloadRequired,
            ApiError.PlanConflict to PlanRecovery.ReloadRequired,
            ApiError.ServerFailure(409) to PlanRecovery.ReloadRequired,
            ApiError.PlanNotFound to PlanRecovery.Missing,
        )
        for ((error, recovery) in failures) {
            val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false)), FakeAdjustment(AdjustmentOutcome.Failure(error)))
            vm.generateAfterCalendarCheck()
            advanceUntilIdle()
            val before = vm.plan(1)
            vm.select(1, "study-1")
            vm.submitAdjustment()
            advanceUntilIdle()
            assertEquals(AdjustmentSelection(1, "study-1", AdjustmentState.Failure(error)), vm.adjustment.value)
            val retained = "study-1".takeIf { recovery == PlanRecovery.ReloadRequired }
            assertEquals(before.copy(recovery = recovery, recoveryScheduleId = retained), vm.plan(1))
        }
    }

    /** A plan the server cannot adjust without a stored exam date stays as it was; nothing is sent again. */
    @Test fun noStoredExamDateRejectionKeepsPlansAndSendsNothingMore() = runTest(dispatcher) {
        val error = ApiError.InvalidInput(
            "This saved plan has no stored exam date. Create a new plan before adjusting study sessions.",
        )
        val planning = FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false))
        val adjustment = FakeAdjustment(AdjustmentOutcome.Failure(error))
        val vm = viewModel(planning, adjustment)
        generateAB(vm)
        val before = vm.plans.value
        vm.select(1, "study-1")
        vm.submitAdjustment()
        advanceUntilIdle()

        assertEquals(AdjustmentSelection(1, "study-1", AdjustmentState.Failure(error)), vm.adjustment.value)
        assertEquals(
            "이 계획에는 시험일 정보가 저장되어 있지 않아요.\n홈의 '계획 생성'에서 새 계획을 만든 뒤 그 계획에서 조정해 주세요.",
            error.adjustmentMessage(),
        )
        assertEquals(before, vm.plans.value)
        assertEquals(1, adjustment.inputs.size)
        assertTrue(adjustment.reloadIdentities.isEmpty())
        assertTrue(planning.queue.isEmpty())
    }

    /** A real live repository against a mock server: a non-reschedule action never touches the plan. */
    @Test fun liveInvalidActionResponseKeepsPlan() = runTest(dispatcher) {
        val server = MockWebServer().apply { start() }
        try {
            server.enqueue(MockResponse().setBody(
                """{"schedules":${ApiJson.encodeToString(ListSerializer(ScheduleRow.serializer()), rowsA)},
                   "schedule_csv":"","action":"cancelled_external","target_schedule_id":"study-1"}""",
            ))
            val live = LiveAdjustmentRepository(server.url("/api/v1/").toString(), io = dispatcher)
            val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false)), live)
            vm.generateAfterCalendarCheck()
            advanceUntilIdle()
            val before = vm.plan(1)
            vm.select(1, "study-1")
            vm.switchToWednesday()
            vm.submitAdjustment()
            advanceUntilIdle()

            assertTrue((vm.adjustment.value.state as AdjustmentState.Failure).error is ApiError.InvalidResponse)
            assertEquals("study-1", vm.adjustment.value.failedScheduleId)
            assertEquals(before.copy(recovery = PlanRecovery.ReloadRequired, recoveryScheduleId = "study-1"), vm.plan(1))
            val sent = ApiJson.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
            assertEquals(ApiJson.parseToJsonElement("""{"monday":[{"start":"18:00","duration_minutes":120}]}"""), sent["weekly_availability"])
        } finally {
            server.shutdown()
        }
    }

    @Test fun retryResendsTheIdenticalSnapshotAfterFormEdits() = runTest(dispatcher) {
        val adjustment = FakeAdjustment(AdjustmentOutcome.Failure(ApiError.ServerUnavailable("busy")), AdjustmentOutcome.Success(adjustedA))
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false)), adjustment)
        vm.generateAfterCalendarCheck()
        advanceUntilIdle()
        vm.select(1, "study-1")
        vm.submitAdjustment()
        advanceUntilIdle()

        vm.switchToWednesday()
        vm.retryAdjustment()
        advanceUntilIdle()

        assertEquals(2, adjustment.inputs.size)
        assertEquals(adjustment.inputs[0], adjustment.inputs[1])
        assertEquals(mondayWindows, adjustment.inputs[1].original.weeklyAvailability)
        assertEquals(fileA, adjustment.inputs[1].scheduleCsvFile)
        assertEquals(1, vm.plans.value.size)
        assertEquals(savedMove(rowsA, movedA), vm.adjustment.value.state)
        val success = vm.adjustment.value.state as AdjustmentState.Success
        assertEquals("study-1", success.targetScheduleId)
        assertEquals("2026-10-12T18:00", success.removedSessions.single().destination?.start.toString())
    }

    @Test fun changingSelectionAfterFailureBuildsANewRequest() = runTest(dispatcher) {
        val adjustment = FakeAdjustment(AdjustmentOutcome.Failure(ApiError.ServerFailure(502)), AdjustmentOutcome.Success(adjustedA))
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false)), adjustment)
        vm.generateAfterCalendarCheck()
        advanceUntilIdle()
        vm.select(1, "study-1")
        vm.submitAdjustment()
        advanceUntilIdle()

        vm.selectFailedSession("study-2")
        assertEquals(AdjustmentState.Idle, vm.adjustment.value.state)
        vm.retryAdjustment() // nothing to retry once the selection changed
        advanceUntilIdle()
        assertEquals(1, adjustment.inputs.size)
    }

    @Test fun secondAdjustmentUsesLatestRowsAndOriginalWindows() = runTest(dispatcher) {
        val adjustment = FakeAdjustment(AdjustmentOutcome.Success(adjustedA), AdjustmentOutcome.Success(adjustedA))
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), adjustment)
        generateAB(vm)
        vm.select(1, "study-1")
        vm.submitAdjustment()
        advanceUntilIdle()

        vm.selectFailedSession("study-2")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()

        val second = adjustment.inputs[1]
        assertEquals(movedA, second.schedules)
        assertEquals("study-2", second.scheduleId)
        assertEquals(fileA, second.scheduleCsvFile)
        assertEquals(mondayWindows, second.original.weeklyAvailability)
    }

    @Test fun selectedPlanUsesItsOriginalContextInBothFlavors() = runTest(dispatcher) {
        for (isDemo in listOf(false, true)) {
            val adjustment = FakeAdjustment(AdjustmentOutcome.Success(adjustedA))
            val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, isDemo), PlanOutcome.Success(planB, isDemo)), adjustment)
            assertTrue(vm.generateAfterCalendarCheck()) // A with Monday and the 11/16 exam
            advanceUntilIdle()
            vm.switchToWednesday()
            vm.setExamDate(LocalDate.of(2026, 12, 14))
            assertTrue(vm.generateAfterCalendarCheck()) // B with Wednesday and a later exam
            advanceUntilIdle()
            assertEquals("2026/12/14/00/00", vm.plan(2).original.examDate)
            vm.select(1, "study-1")
            assertTrue(vm.submitAdjustment())
            advanceUntilIdle()

            val input = adjustment.inputs.single()
            assertEquals(mondayWindows, input.original.weeklyAvailability)
            assertEquals("2026/11/16/00/00", input.original.examDate)
            assertEquals(rowsA, input.schedules)
            assertEquals(if (isDemo) null else fileA, input.scheduleCsvFile)
        }
    }

    /** The real demo adjuster moves A's session within A's Monday window, not B's Wednesday. */
    @Test fun demoAdjustmentUsesThePlansOriginalWindows() = runTest(dispatcher) {
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, true), PlanOutcome.Success(planB, true)), DemoAdjustmentRepository())
        generateAB(vm)
        vm.select(1, "study-1")
        vm.submitAdjustment()
        advanceUntilIdle()
        assertEquals(movedA, vm.plan(1).current.schedules)
        assertNull(vm.plan(1).current.agentSummary)
    }

    @Test fun demoNoSlotKeepsPlanAndSelection() = runTest(dispatcher) {
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, true)), FakeAdjustment(AdjustmentOutcome.DemoNoSlot))
        vm.generateAfterCalendarCheck()
        advanceUntilIdle()
        val before = vm.plans.value
        vm.select(1, "study-1")
        vm.submitAdjustment()
        advanceUntilIdle()
        assertEquals(AdjustmentSelection(1, "study-1", AdjustmentState.DemoNoSlot), vm.adjustment.value)
        assertEquals(before, vm.plans.value)
    }

    @Test fun demoNoSlotIsNotRecalculatedUntilAnotherSessionIsChosen() = runTest(dispatcher) {
        val adjustment = FakeAdjustment(AdjustmentOutcome.DemoNoSlot, AdjustmentOutcome.DemoNoSlot)
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, true)), adjustment)
        vm.generateAfterCalendarCheck()
        advanceUntilIdle()
        val before = vm.plans.value
        vm.select(1, "study-1")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        val noSlot = AdjustmentSelection(1, "study-1", AdjustmentState.DemoNoSlot)

        // Repeated taps, retry, and reselecting the same row send nothing.
        assertFalse(vm.submitAdjustment())
        vm.retryAdjustment()
        vm.selectFailedSession("study-1")
        assertFalse(vm.submitAdjustment())
        vm.selectFailedSession("external-1")
        assertFalse(vm.submitAdjustment())
        advanceUntilIdle()
        assertEquals(1, adjustment.inputs.size)
        assertEquals(noSlot, vm.adjustment.value)
        assertEquals(before, vm.plans.value)

        // A different study row is a new explicit attempt with the plan's original windows.
        vm.selectFailedSession("study-2")
        assertEquals(AdjustmentSelection(1, "study-2", AdjustmentState.Idle), vm.adjustment.value)
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        assertEquals(listOf("study-1", "study-2"), adjustment.inputs.map { it.scheduleId })
        assertEquals(mondayWindows, adjustment.inputs[1].original.weeklyAvailability)
        assertEquals(AdjustmentSelection(1, "study-2", AdjustmentState.DemoNoSlot), vm.adjustment.value)
        assertFalse(vm.submitAdjustment())
        assertEquals(2, adjustment.inputs.size)
    }

    @Test fun movedMarkerFollowsOnlyTheCurrentSuccessOfItsPlan() = runTest(dispatcher) {
        val adjustment = FakeAdjustment(AdjustmentOutcome.Success(adjustedA))
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), adjustment)
        generateAB(vm)
        vm.select(1, "study-1")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        val success = vm.adjustment.value
        assertNull(success.failedScheduleId)
        assertEquals("study-1", movedScheduleId(vm.plan(1), success.state))

        // B shares the row ID but never shows A's marker; returning to A starts without it.
        assertTrue(vm.selectPlan(2))
        assertNull(movedScheduleId(vm.plan(2), vm.adjustment.value.state))
        assertTrue(vm.selectPlan(1))
        assertNull(movedScheduleId(vm.plan(1), vm.adjustment.value.state))

        // A new selection after a success clears the marker without sending anything.
        val again = FakeAdjustment(AdjustmentOutcome.Success(adjustedA))
        val vm2 = viewModel(FakePlanning(PlanOutcome.Success(planA, false)), again)
        vm2.generateAfterCalendarCheck()
        advanceUntilIdle()
        vm2.select(1, "study-1")
        vm2.submitAdjustment()
        advanceUntilIdle()
        vm2.selectFailedSession("study-2")
        assertNull(movedScheduleId(vm2.plan(1), vm2.adjustment.value.state))
        assertEquals(1, again.inputs.size)
        assertEquals(movedA, vm2.plan(1).current.schedules)
    }

    // --- Recovery after an uncertain, conflicting or missing-plan failure ---

    /** Generates A (Monday) and B (Wednesday), then fails A's study-1 adjustment with [error]. */
    private fun TestScope.failA(error: ApiError, adjustment: FakeAdjustment): PlanFormViewModel {
        adjustment.queue.addFirst(AdjustmentOutcome.Failure(error))
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), adjustment)
        generateAB(vm)
        vm.select(1, "study-1")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        return vm
    }

    /** Neither retry nor a normal submission (even with a new row) sends anything for plan 1. */
    private fun TestScope.assertAdjustmentBlocked(vm: PlanFormViewModel, adjustment: FakeAdjustment) {
        val sent = adjustment.inputs.size
        val selection = vm.adjustment.value
        vm.retryAdjustment()
        vm.selectFailedSession("study-2")
        assertFalse(vm.submitAdjustment())
        advanceUntilIdle()
        assertEquals(sent, adjustment.inputs.size)
        assertEquals(selection, vm.adjustment.value)
    }

    @Test fun uncertainFailuresRequireReloadInsteadOfRetry() = runTest(dispatcher) {
        for (error in listOf(ApiError.PlanConflict, ApiError.ServerFailure(409), ApiError.Connection, ApiError.InvalidResponse("x"))) {
            val adjustment = FakeAdjustment()
            val vm = failA(error, adjustment)
            assertEquals(PlanRecovery.ReloadRequired, vm.plan(1).recovery)
            assertEquals(rowsA, vm.plan(1).current.schedules)
            assertEquals("study-1", vm.adjustment.value.failedScheduleId)
            assertEquals("study-1", vm.plan(1).recoveryScheduleId)
            assertAdjustmentBlocked(vm, adjustment)

            assertTrue(vm.selectPlan(2)) // B shares the study IDs but inherits nothing
            assertEquals(AdjustmentSelection(2), vm.adjustment.value)
            assertTrue(vm.selectPlan(1)) // A's own target, without the earlier error
            assertEquals(AdjustmentSelection(1, "study-1"), vm.adjustment.value)
            assertAdjustmentBlocked(vm, adjustment)
            assertEquals(1, adjustment.inputs.size)
            assertTrue(adjustment.reloadIdentities.isEmpty()) // never automatic
        }
    }

    @Test fun definiteAdmissionRejectionsAddNoReloadRequirementAndSendNothingMore() = runTest(dispatcher) {
        for (error in listOf(ApiError.RateLimited, ApiError.DeviceTokenRejected, ApiError.DeviceTokenUnavailable)) {
            val adjustment = FakeAdjustment()
            val vm = failA(error, adjustment)
            assertEquals(AdjustmentSelection(1, "study-1", AdjustmentState.Failure(error)), vm.adjustment.value)
            assertEquals(PlanRecovery.Ready, vm.plan(1).recovery)
            assertNull(vm.plan(1).recoveryScheduleId)
            assertEquals(rowsA, vm.plan(1).current.schedules)
            assertEquals(fileA, vm.plan(1).scheduleCsvFile)
            assertEquals(error.userMessage(), error.adjustmentMessage())
            advanceUntilIdle()
            assertEquals(1, adjustment.inputs.size) // no automatic retry
            assertTrue(adjustment.reloadIdentities.isEmpty())
        }
    }

    @Test fun admissionRejectionDuringReloadKeepsTheExistingReloadRequirement() = runTest(dispatcher) {
        for (error in listOf(ApiError.DeviceTokenRejected, ApiError.RateLimited)) {
            val adjustment = FakeAdjustment()
            val vm = failA(ApiError.PlanConflict, adjustment)
            adjustment.reloads += ReloadOutcome.Failure(error)
            assertTrue(vm.reloadPlan())
            advanceUntilIdle()
            assertEquals(AdjustmentSelection(1, "study-1", AdjustmentState.ReloadFailure(error)), vm.adjustment.value)
            assertEquals(PlanRecovery.ReloadRequired, vm.plan(1).recovery)
            assertEquals("study-1", vm.plan(1).recoveryScheduleId)
            assertEquals(rowsA, vm.plan(1).current.schedules)
            assertAdjustmentBlocked(vm, adjustment)
            assertEquals(1, adjustment.reloadIdentities.size)
            assertEquals(1, adjustment.inputs.size)
        }
    }

    @Test fun reloadControlOfAPlanViewFollowsTheReloadAndEndsOnceItSucceeds() = runTest(dispatcher) {
        val adjustment = FakeAdjustment()
        val vm = failA(ApiError.PlanConflict, adjustment)
        assertEquals(PlanReload.Idle, planReload(vm.plan(1), vm.adjustment.value))
        assertNull(planReload(vm.plan(2), vm.adjustment.value)) // a plan that needs no reload has no control
        assertTrue(vm.selectPlan(2)) // another plan chosen elsewhere does not hide plan 1's control
        assertEquals(PlanReload.Idle, planReload(vm.plan(1), vm.adjustment.value))

        // The control selects its own plan, then reads it back.
        adjustment.reloads += ReloadOutcome.Failure(ApiError.Connection)
        assertTrue(vm.selectPlan(1) && vm.reloadPlan())
        assertEquals(PlanReload.Reloading, planReload(vm.plan(1), vm.adjustment.value))
        advanceUntilIdle()
        assertEquals(PlanReload.Failed(ApiError.Connection), planReload(vm.plan(1), vm.adjustment.value))
        assertFalse(vm.plan(1).canAdjust)

        adjustment.reloads += ReloadOutcome.Loaded(movedA)
        assertTrue(vm.selectPlan(1) && vm.reloadPlan())
        advanceUntilIdle()
        assertNull(planReload(vm.plan(1), vm.adjustment.value))
        assertTrue(vm.plan(1).canAdjust)
    }

    @Test fun aReloadStartedFromAPlanViewLeavesNoReloadedBannerForTheAdjustmentScreen() = runTest(dispatcher) {
        val adjustment = FakeAdjustment()
        val vm = failA(ApiError.PlanConflict, adjustment)
        adjustment.reloads += ReloadOutcome.Loaded(movedA)
        assertTrue(vm.selectPlan(1) && vm.reloadPlan(fromAdjustment = false))
        advanceUntilIdle()
        assertTrue(vm.plan(1).canAdjust)
        assertEquals(AdjustmentSelection(1, null, AdjustmentState.Idle), vm.adjustment.value)
    }

    @Test fun demoPlansNeverOfferAReload() {
        val demo = SessionPlan.register(1, routeRequest, StudyPlanResponse(listOf(routeRow("study-1", at(19, 0)))), true)
            .copy(recovery = PlanRecovery.ReloadRequired)
        assertNull(planReload(demo, AdjustmentSelection(1)))
    }

    @Test fun failedThenSuccessfulReloadRequiresAFreshSelection() = runTest(dispatcher) {
        val adjustment = FakeAdjustment(AdjustmentOutcome.Success(adjustedA))
        val vm = failA(ApiError.PlanConflict, adjustment)
        val planBBefore = vm.plan(2)
        vm.switchToWednesday()

        adjustment.reloads += ReloadOutcome.Failure(ApiError.ServerFailure(503))
        assertTrue(vm.reloadPlan())
        advanceUntilIdle()
        assertEquals(AdjustmentSelection(1, "study-1", AdjustmentState.ReloadFailure(ApiError.ServerFailure(503))), vm.adjustment.value)
        assertEquals(PlanRecovery.ReloadRequired, vm.plan(1).recovery)
        assertEquals(rowsA, vm.plan(1).current.schedules)
        assertEquals("study-1", vm.plan(1).recoveryScheduleId)
        assertAdjustmentBlocked(vm, adjustment)
        assertTrue(vm.selectPlan(2))
        assertTrue(vm.selectPlan(1)) // the target stays; the reload error is not restored
        assertEquals(AdjustmentSelection(1, "study-1"), vm.adjustment.value)
        assertAdjustmentBlocked(vm, adjustment)
        assertEquals(1, adjustment.reloadIdentities.size)

        adjustment.reloads += ReloadOutcome.Loaded(movedA)
        assertTrue(vm.reloadPlan())
        advanceUntilIdle()
        assertEquals(listOf(fileA, fileA), adjustment.reloadIdentities)
        assertEquals(AdjustmentSelection(1, null, AdjustmentState.Reloaded), vm.adjustment.value)
        val reloaded = vm.plan(1)
        assertEquals(PlanRecovery.Ready, reloaded.recovery)
        assertNull(reloaded.recoveryScheduleId)
        assertEquals(movedA, reloaded.current.schedules)
        assertEquals("", reloaded.current.scheduleCsv) // no stale CSV or summary
        assertNull(reloaded.current.agentSummary)
        assertEquals(fileA, reloaded.scheduleCsvFile)
        assertEquals(fileA, reloaded.current.scheduleCsvFile)
        assertEquals(mondayWindows, reloaded.original.weeklyAvailability)
        assertEquals(planBBefore, vm.plan(2))
        assertEquals(2, vm.plans.value.size)
        assertFalse(vm.reloadPlan()) // nothing left to reload
        assertTrue(vm.selectPlan(2))
        assertTrue(vm.selectPlan(1)) // the old target, still in the rows, is not restored
        assertEquals(AdjustmentSelection(1), vm.adjustment.value)

        // The old pending request is gone: nothing is sent until a new row is chosen and submitted.
        vm.retryAdjustment()
        assertFalse(vm.submitAdjustment())
        advanceUntilIdle()
        assertEquals(1, adjustment.inputs.size)
        vm.selectFailedSession("study-1") // the same row is still a fresh choice
        assertEquals(AdjustmentSelection(1, "study-1"), vm.adjustment.value)
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        val fresh = adjustment.inputs[1]
        assertEquals(movedA, fresh.schedules)
        assertEquals(mondayWindows, fresh.original.weeklyAvailability)
        assertEquals(fileA, fresh.scheduleCsvFile)
    }

    @Test fun reloadIsSingleFlightAndLocksOtherActions() = runTest(dispatcher) {
        val adjustment = FakeAdjustment().apply { reloadGate = CompletableDeferred() }
        val vm = failA(ApiError.Connection, adjustment)
        adjustment.reloads += ReloadOutcome.Loaded(movedA)

        assertTrue(vm.reloadPlan())
        assertFalse(vm.reloadPlan())
        advanceUntilIdle()
        assertEquals(AdjustmentState.Reloading, vm.adjustment.value.state)
        assertFalse(vm.reloadPlan())
        assertFalse(vm.selectPlan(2))
        assertFalse(vm.generateAfterCalendarCheck())
        vm.selectFailedSession("study-2")
        assertFalse(vm.submitAdjustment())
        vm.retryAdjustment()
        assertEquals(AdjustmentSelection(1, "study-1", AdjustmentState.Reloading), vm.adjustment.value)

        adjustment.reloadGate!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, adjustment.reloadIdentities.size)
        assertEquals(1, adjustment.inputs.size)
        assertEquals(AdjustmentState.Reloaded, vm.adjustment.value.state)
        assertTrue(vm.selectPlan(2))
    }

    @Test fun navigationAwayAndBackKeepsTheReloadRequirement() = runTest(dispatcher) {
        val adjustment = FakeAdjustment(AdjustmentOutcome.Success(adjustedA))
        val vm = failA(ApiError.Connection, adjustment)

        assertTrue(vm.selectPlan(1)) // reopening A directly keeps everything
        assertEquals(AdjustmentSelection(1, "study-1", AdjustmentState.Failure(ApiError.Connection)), vm.adjustment.value)

        assertTrue(vm.selectPlan(2)) // B with the same study IDs still adjusts normally
        assertEquals(AdjustmentSelection(2), vm.adjustment.value)
        assertEquals(PlanRecovery.Ready, vm.plan(2).recovery)
        assertNull(vm.plan(2).recoveryScheduleId)
        vm.selectFailedSession("study-1")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        assertEquals(fileB, adjustment.inputs[1].scheduleCsvFile)
        assertEquals(wednesdayWindows, adjustment.inputs[1].original.weeklyAvailability)

        assertTrue(vm.selectPlan(1)) // reopened A shows its own target and keeps its gate, not B's outcome
        assertEquals(AdjustmentSelection(1, "study-1"), vm.adjustment.value)
        assertEquals(PlanRecovery.ReloadRequired, vm.plan(1).recovery)
        assertEquals(rowsA, vm.plan(1).current.schedules)
        assertAdjustmentBlocked(vm, adjustment)
        assertTrue(vm.selectPlan(2)) // B's success is not restored either
        assertEquals(AdjustmentSelection(2), vm.adjustment.value)
        assertEquals(2, adjustment.inputs.size)
        assertTrue(adjustment.reloadIdentities.isEmpty())
    }

    /** Entries sharing a file and study IDs each keep only their own failed session. */
    @Test fun retainedTargetsBelongToTheirOwnEntry() = runTest(dispatcher) {
        val adjustment = FakeAdjustment(AdjustmentOutcome.Failure(ApiError.Connection), AdjustmentOutcome.Failure(ApiError.PlanConflict))
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planA, false)), adjustment)
        repeat(2) { vm.generateAfterCalendarCheck(); advanceUntilIdle() }
        vm.select(1, "study-1")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        vm.select(2, "study-2")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        assertEquals(listOf("study-1", "study-2"), vm.plans.value.map { it.recoveryScheduleId })

        assertTrue(vm.selectPlan(1))
        assertEquals(AdjustmentSelection(1, "study-1"), vm.adjustment.value)
        assertAdjustmentBlocked(vm, adjustment)
        assertTrue(vm.selectPlan(2))
        assertEquals(AdjustmentSelection(2, "study-2"), vm.adjustment.value)
        assertAdjustmentBlocked(vm, adjustment)

        adjustment.reloads += ReloadOutcome.Loaded(movedA)
        assertTrue(vm.reloadPlan())
        advanceUntilIdle()
        assertEquals(listOf(PlanRecovery.ReloadRequired, PlanRecovery.Ready), vm.plans.value.map { it.recovery })
        assertEquals(listOf("study-1", null), vm.plans.value.map { it.recoveryScheduleId })
        assertEquals(rowsA, vm.plan(1).current.schedules)
        assertTrue(vm.selectPlan(1))
        assertEquals(AdjustmentSelection(1, "study-1"), vm.adjustment.value)
        assertTrue(vm.selectPlan(2))
        assertEquals(AdjustmentSelection(2), vm.adjustment.value)
        assertEquals(2, adjustment.inputs.size)
        assertEquals(listOf(fileA), adjustment.reloadIdentities)
    }

    @Test fun planNotFoundMarksOnlyThatPlanMissingForTheSession() = runTest(dispatcher) {
        val adjustment = FakeAdjustment()
        val vm = failA(ApiError.PlanNotFound, adjustment)
        assertEquals(listOf(PlanRecovery.Missing, PlanRecovery.Ready), vm.plans.value.map { it.recovery })
        assertEquals(rowsA, vm.plan(1).current.schedules)
        assertFalse(vm.reloadPlan())
        assertAdjustmentBlocked(vm, adjustment)

        assertTrue(vm.selectPlan(2))
        assertTrue(vm.selectPlan(1))
        assertEquals(AdjustmentSelection(1), vm.adjustment.value)
        assertEquals(PlanRecovery.Missing, vm.plan(1).recovery)
        assertNull(vm.plan(1).recoveryScheduleId)
        assertAdjustmentBlocked(vm, adjustment)
        assertEquals(1, adjustment.inputs.size)
        assertTrue(adjustment.reloadIdentities.isEmpty())
    }

    @Test fun reloadWithoutTheExactPlanMarksItMissing() = runTest(dispatcher) {
        val adjustment = FakeAdjustment()
        val vm = failA(ApiError.PlanConflict, adjustment)
        val planBBefore = vm.plan(2)
        adjustment.reloads += ReloadOutcome.Missing
        assertTrue(vm.reloadPlan())
        advanceUntilIdle()

        assertEquals(PlanRecovery.Missing, vm.plan(1).recovery)
        assertNull(vm.plan(1).recoveryScheduleId)
        assertEquals(rowsA, vm.plan(1).current.schedules) // the local snapshot stays
        assertEquals(AdjustmentSelection(1, "study-1"), vm.adjustment.value)
        assertEquals(planBBefore, vm.plan(2)) // never substituted
        assertFalse(vm.reloadPlan())
        assertAdjustmentBlocked(vm, adjustment)
        assertTrue(vm.selectPlan(2))
        assertTrue(vm.selectPlan(1))
        assertEquals(AdjustmentSelection(1), vm.adjustment.value)
        assertAdjustmentBlocked(vm, adjustment)
        assertEquals(1, adjustment.reloadIdentities.size)
    }

    @Test fun reloadedPlansWithoutTheOldTargetOrStudyRows() = runTest(dispatcher) {
        val withoutTarget = rowsA.filter { it.scheduleId != "study-1" }
        val externalOnly = rowsA.filter { it.scheduleId.startsWith("external-") }
        for (rows in listOf(withoutTarget, externalOnly, emptyList())) {
            val adjustment = FakeAdjustment()
            val vm = failA(ApiError.Connection, adjustment)
            adjustment.reloads += ReloadOutcome.Loaded(rows)
            assertTrue(vm.reloadPlan())
            advanceUntilIdle()
            assertEquals(rows, vm.plan(1).current.schedules)
            assertEquals(AdjustmentSelection(1, null, AdjustmentState.Reloaded), vm.adjustment.value)
            assertNull(vm.plan(1).recoveryScheduleId)
            vm.selectFailedSession("study-1") // removed from the saved plan
            assertNull(vm.adjustment.value.failedScheduleId)
            assertFalse(vm.submitAdjustment())
            assertTrue(vm.selectPlan(2))
            assertTrue(vm.selectPlan(1))
            assertEquals(AdjustmentSelection(1), vm.adjustment.value)
        }
    }

    /** Two entries from separate generations may share a file; only the reloaded entry changes. */
    @Test fun reloadChangesOnlyTheCapturedEntryWhenIdentitiesMatch() = runTest(dispatcher) {
        val adjustment = FakeAdjustment(AdjustmentOutcome.Failure(ApiError.Connection))
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planA, false)), adjustment)
        repeat(2) { vm.generateAfterCalendarCheck(); advanceUntilIdle() }
        vm.select(2, "study-1")
        vm.submitAdjustment()
        advanceUntilIdle()
        val first = vm.plan(1)
        adjustment.reloads += ReloadOutcome.Loaded(movedA)
        vm.reloadPlan()
        advanceUntilIdle()

        assertEquals(first, vm.plan(1))
        assertEquals(movedA, vm.plan(2).current.schedules)
        assertEquals(listOf(fileA), adjustment.reloadIdentities)
    }

    @Test fun demoFailuresNeverRequireReload() = runTest(dispatcher) {
        val adjustment = FakeAdjustment(AdjustmentOutcome.Failure(ApiError.Connection), AdjustmentOutcome.Success(adjustedA))
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, true)), adjustment)
        vm.generateAfterCalendarCheck()
        advanceUntilIdle()
        vm.select(1, "study-1")
        vm.submitAdjustment()
        advanceUntilIdle()
        assertEquals(PlanRecovery.Ready, vm.plan(1).recovery)
        assertNull(vm.plan(1).recoveryScheduleId)
        assertFalse(vm.reloadPlan())
        vm.retryAdjustment()
        advanceUntilIdle()
        assertEquals(2, adjustment.inputs.size)
        assertTrue(adjustment.reloadIdentities.isEmpty())
    }

    // --- Recovery through the real live repository ---

    private fun rowsJson(rows: List<ScheduleRow>) =
        ApiJson.encodeToString(ListSerializer(ScheduleRow.serializer()), rows)

    private fun listJson(vararg plans: Pair<String, List<ScheduleRow>>) = plans.joinToString(",", """{"plans":[""", "]}") { (file, rows) ->
        """{"schedule_csv_file":"$file","schedule_csv_url":"/api/v1/study-plans/x.csv","schedules":${rowsJson(rows)}}"""
    }

    private fun adjustedJson(rows: List<ScheduleRow>, target: String) =
        """{"schedules":${rowsJson(rows)},"schedule_csv":"x","action":"rescheduled_study","target_schedule_id":"$target","schedule_csv_file":"$fileA"}"""

    private fun MockWebServer.requests(): List<RecordedRequest> = List(requestCount) { takeRequest() }

    /**
     * Fails A's POST with [failure], tries both mutation paths, fails one GET, reloads A from a list
     * that also holds B and an unrelated plan, then adjusts from the refreshed rows.
     */
    private fun TestScope.liveRecovery(failure: MockResponse, client: OkHttpClient? = null) {
        val server = MockWebServer().apply { start() }
        try {
            val base = server.url("/api/v1/").toString()
            val live = if (client == null) LiveAdjustmentRepository(base, io = dispatcher) else LiveAdjustmentRepository(base, client, dispatcher)
            val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), live)
            generateAB(vm)
            val planBBefore = vm.plan(2)
            val savedA = movedA
            val unrelated = "license_planner/output/study_plan_c.csv"
            server.enqueue(failure)
            server.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":{"code":"UPSTREAM_ERROR","message":"x"}}"""))
            server.enqueue(MockResponse().setBody(listJson(fileB to rowsB, unrelated to rowsB, fileA to savedA)))
            val final = savedA.map { if (it.scheduleId == "study-2") it.copy(startDate = "2026/10/12/19/00", endDate = "2026/10/12/20/00") else it }
            server.enqueue(MockResponse().setBody(adjustedJson(final, "study-2")))

            vm.select(1, "study-1")
            vm.submitAdjustment()
            advanceUntilIdle()
            assertEquals(PlanRecovery.ReloadRequired, vm.plan(1).recovery)
            assertTrue(vm.adjustment.value.state is AdjustmentState.Failure) // no move is claimed
            assertEquals(rowsA, vm.plan(1).current.schedules)
            vm.retryAdjustment()
            vm.selectFailedSession("study-2")
            assertFalse(vm.submitAdjustment())
            assertTrue(vm.selectPlan(2))
            assertTrue(vm.selectPlan(1))
            assertEquals(AdjustmentSelection(1, "study-1"), vm.adjustment.value)
            advanceUntilIdle()
            assertEquals(1, server.requestCount)

            assertTrue(vm.reloadPlan())
            advanceUntilIdle()
            assertTrue(vm.adjustment.value.state is AdjustmentState.ReloadFailure)
            assertEquals(rowsA, vm.plan(1).current.schedules)
            assertTrue(vm.selectPlan(2))
            assertTrue(vm.selectPlan(1))
            assertEquals(AdjustmentSelection(1, "study-1"), vm.adjustment.value)
            vm.retryAdjustment()
            assertFalse(vm.submitAdjustment())
            advanceUntilIdle()
            assertEquals(2, server.requestCount)
            assertTrue(vm.reloadPlan())
            advanceUntilIdle()
            assertEquals(savedA, vm.plan(1).current.schedules)
            assertEquals(AdjustmentState.Reloaded, vm.adjustment.value.state) // a reload is not a move
            assertEquals(planBBefore, vm.plan(2))
            assertEquals(2, vm.plans.value.size)
            assertFalse(vm.submitAdjustment())
            assertEquals(3, server.requestCount)

            vm.switchToWednesday()
            vm.selectFailedSession("study-2")
            assertTrue(vm.submitAdjustment())
            advanceUntilIdle()
            assertEquals(final, vm.plan(1).current.schedules)
            assertEquals(savedMove(savedA, final, "study-2"), vm.adjustment.value.state) // from the reloaded rows

            val requests = server.requests()
            assertEquals(listOf("POST", "GET", "GET", "POST"), requests.map { it.method })
            val reloadA = "/api/v1/study-plans?schedule_csv_file=license_planner%2Foutput%2Fstudy_plan_a.csv"
            assertEquals(listOf("/api/v1/schedules/adjust", reloadA, reloadA, "/api/v1/schedules/adjust"), requests.map { it.path })
            val sent = ApiJson.parseToJsonElement(requests[3].body.readUtf8()).jsonObject
            assertEquals(setOf("schedule_csv_file", "schedule_id", "schedules", "weekly_availability", "exam_date", "availability_overrides"), sent.keys)
            assertEquals(ApiJson.parseToJsonElement("\"$fileA\""), sent["schedule_csv_file"])
            assertEquals(ApiJson.parseToJsonElement("\"study-2\""), sent["schedule_id"])
            assertEquals(ApiJson.parseToJsonElement(rowsJson(savedA)), sent["schedules"])
            assertEquals(ApiJson.parseToJsonElement("""{"monday":[{"start":"18:00","duration_minutes":120}]}"""), sent["weekly_availability"])
            assertEquals(ApiJson.parseToJsonElement("\"2026/11/16/00/00\""), sent["exam_date"])
        } finally {
            server.shutdown()
        }
    }

    @Test fun liveConflictRecovery() = runTest(dispatcher) {
        liveRecovery(MockResponse().setResponseCode(409).setBody("""{"error":{"code":"PLAN_CONFLICT","message":"x"}}"""))
    }

    @Test fun liveUnknownConflictRecovery() = runTest(dispatcher) {
        liveRecovery(MockResponse().setResponseCode(409).setBody("not json"))
    }

    @Test fun liveInvalidResponseRecovery() = runTest(dispatcher) {
        liveRecovery(MockResponse().setBody(adjustedJson(rowsA, "study-2")))
    }

    @Test fun liveTimeoutRecovery() = runTest(dispatcher) {
        val shortClient = createApiHttpClient().newBuilder()
            .readTimeout(200, TimeUnit.MILLISECONDS).callTimeout(300, TimeUnit.MILLISECONDS).build()
        liveRecovery(MockResponse().setBody(adjustedJson(movedA, "study-1")).setHeadersDelay(2, TimeUnit.SECONDS), shortClient)
    }

    @Test fun livePlanNotFoundSendsNothingMore() = runTest(dispatcher) {
        val server = MockWebServer().apply { start() }
        try {
            val live = LiveAdjustmentRepository(server.url("/api/v1/").toString(), io = dispatcher)
            val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false)), live)
            vm.generateAfterCalendarCheck()
            advanceUntilIdle()
            server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":{"code":"PLAN_NOT_FOUND","message":"$fileA"}}"""))
            vm.select(1, "study-1")
            vm.submitAdjustment()
            advanceUntilIdle()
            assertEquals(AdjustmentState.Failure(ApiError.PlanNotFound), vm.adjustment.value.state)
            assertEquals(PlanRecovery.Missing, vm.plan(1).recovery)
            vm.retryAdjustment()
            assertFalse(vm.reloadPlan())
            assertFalse(vm.submitAdjustment())
            advanceUntilIdle()
            assertEquals(1, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    // --- Chosen-time (manual) moves ---

    private val chosen = LocalDateTime.of(2026, 10, 13, 14, 0)
    private val elsewhere = LocalDateTime.of(2026, 10, 14, 9, 0)

    /** A's study-1 at [chosen] with its one-hour duration and topic; every other row unchanged. */
    private val manualA = rowsA.map { if (it.scheduleId == "study-1") it.copy(startDate = "2026/10/13/14/00", endDate = "2026/10/13/15/00") else it }

    private fun TestScope.manualDraftOnA(adjustment: AdjustmentRepository, bytes: MemoryPlanBytes = MemoryPlanBytes()): PlanFormViewModel {
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), adjustment, bytes)
        generateAB(vm)
        vm.select(1, "study-1")
        assertTrue(vm.startManualMove())
        vm.setManualStart(chosen)
        return vm
    }

    @Test fun calendarMoveSendsTheDroppedTimeThroughTheChosenTimeFlow() = runTest(dispatcher) {
        val adjustment = FakeAdjustment(AdjustmentOutcome.Success(StudyPlanResponse(manualA, "csv", null, null)))
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), adjustment,
            minute = { LocalDateTime.of(2026, 10, 5, 9, 0) })
        generateAB(vm)
        assertFalse(vm.moveFromCalendar(1, "external-1", chosen)) // imported rows are not study sessions
        assertFalse(vm.moveFromCalendar(9, "study-1", chosen)) // no such plan
        assertNull(vm.adjustment.value.manual)

        assertTrue(vm.moveFromCalendar(1, "study-1", chosen))
        assertFalse(vm.moveFromCalendar(2, "study-1", elsewhere)) // the review of the first move is open
        vm.onManualPermission(true)
        advanceUntilIdle()

        val sent = adjustment.inputs.single()
        assertEquals(ManualMove(chosen), sent.manualMove)
        assertEquals("study-1", sent.scheduleId)
        assertEquals(rowsA, sent.schedules)
        assertEquals(manualA, vm.plan(1).current.schedules)
        assertEquals(rowsB, vm.plan(2).current.schedules)
        assertEquals("study-1", (vm.adjustment.value.state as AdjustmentState.Success).targetScheduleId)
    }

    @Test fun manualMoveSendsOnlyTheReviewedDestinationOnce() = runTest(dispatcher) {
        val outside = AdjustmentOutcome.Failure(ApiError.ManualMoveRejected(ManualMoveRejection.OutsideStudyWindows))
        val adjustment = FakeAdjustment(outside, outside, AdjustmentOutcome.Success(StudyPlanResponse(manualA, "csv", null, null)))
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), adjustment)
        generateAB(vm)
        vm.select(1, "study-1")
        assertFalse(vm.submitManualAfterCalendarCheck()) // nothing opened
        assertTrue(vm.startManualMove())
        assertFalse(vm.submitManualAfterCalendarCheck()) // no destination yet
        vm.setManualStart(chosen)
        assertFalse(vm.confirmOutsideAfterCalendarCheck()) // not solicited yet
        vm.cancelManualMove()
        assertNull(vm.adjustment.value.manual)
        assertFalse(vm.submitManualAfterCalendarCheck())
        advanceUntilIdle()
        assertTrue(adjustment.inputs.isEmpty())

        assertTrue(vm.startManualMove())
        vm.setManualStart(chosen)
        adjustment.gate = CompletableDeferred()
        assertTrue(vm.submitManualAfterCalendarCheck())
        runCurrent() // Complete the fresh calendar review before holding the actual request.
        assertFalse(vm.submitManualAfterCalendarCheck())
        assertFalse(vm.confirmOutsideAfterCalendarCheck())
        assertFalse(vm.submitAdjustment())
        vm.setManualStart(elsewhere) // ignored while in flight
        advanceUntilIdle()
        adjustment.gate!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, adjustment.inputs.size)
        val first = adjustment.inputs.single()
        assertEquals(ManualMove(chosen, confirmOutsideAvailability = false), first.manualMove)
        assertEquals(vm.plan(1).original, first.original)
        assertEquals(rowsA, first.schedules)
        assertEquals("study-1", first.scheduleId)
        assertTrue(vm.adjustment.value.canConfirmOutsideAvailability)
        assertEquals(ManualDraft(chosen), vm.adjustment.value.manual)
        assertEquals(rowsA, vm.plan(1).current.schedules)
        assertEquals(PlanRecovery.Ready, vm.plan(1).recovery)

        // The same refused destination is not resent without the explicit exception.
        assertFalse(vm.submitManualAfterCalendarCheck())
        vm.retryAdjustment()
        advanceUntilIdle()
        assertEquals(1, adjustment.inputs.size)

        // Another time clears the solicitation; it must be refused again before it can be confirmed.
        vm.setManualStart(elsewhere)
        assertFalse(vm.adjustment.value.canConfirmOutsideAvailability)
        assertFalse(vm.confirmOutsideAfterCalendarCheck())
        vm.setManualStart(chosen)
        assertFalse(vm.confirmOutsideAfterCalendarCheck())
        assertTrue(vm.submitManualAfterCalendarCheck())
        advanceUntilIdle()
        assertTrue(vm.confirmOutsideAfterCalendarCheck())
        assertFalse(vm.confirmOutsideAfterCalendarCheck())
        assertEquals(ManualDraft(chosen, confirmOutsideAvailability = true), vm.adjustment.value.manual)
        advanceUntilIdle()
        assertEquals(3, adjustment.inputs.size)
        assertEquals(ManualMove(chosen, confirmOutsideAvailability = true), adjustment.inputs[2].manualMove)
        assertEquals(first.copy(manualMove = ManualMove(chosen, true)), adjustment.inputs[2])
        assertEquals(AdjustmentSelection(1, null, savedMove(rowsA, manualA)), vm.adjustment.value)
        assertEquals(manualA, vm.plan(1).current.schedules)
        assertEquals(rowsB, vm.plan(2).current.schedules)
    }

    @Test fun onlyOutsideStudyWindowsCanBeConfirmedAndRefusalsStayDistinct() = runTest(dispatcher) {
        val messages = mutableSetOf<String>()
        for (reason in ManualMoveRejection.entries) {
            val adjustment = FakeAdjustment(AdjustmentOutcome.Failure(ApiError.ManualMoveRejected(reason)))
            val vm = manualDraftOnA(adjustment)
            assertTrue(vm.submitManualAfterCalendarCheck())
            advanceUntilIdle()
            val selection = vm.adjustment.value
            assertEquals(AdjustmentState.Failure(ApiError.ManualMoveRejected(reason)), selection.state)
            assertEquals(ManualDraft(chosen), selection.manual) // the chosen time is kept
            assertEquals(PlanRecovery.Ready, vm.plan(1).recovery)
            assertFalse(ApiError.ManualMoveRejected(reason).requiresReload())
            assertEquals(reason == ManualMoveRejection.OutsideStudyWindows, selection.canConfirmOutsideAvailability)
            if (reason != ManualMoveRejection.OutsideStudyWindows) {
                assertFalse(vm.confirmOutsideAfterCalendarCheck())
                advanceUntilIdle()
                assertEquals(1, adjustment.inputs.size)
            }
            messages += ApiError.ManualMoveRejected(reason).adjustmentMessage()
        }
        assertEquals(ManualMoveRejection.entries.size, messages.size)
        // The generic invalid-input refusal never solicits the exception either.
        val vm = manualDraftOnA(FakeAdjustment(AdjustmentOutcome.Failure(ApiError.InvalidInput("bad"))))
        assertTrue(vm.submitManualAfterCalendarCheck())
        advanceUntilIdle()
        assertFalse(vm.adjustment.value.canConfirmOutsideAvailability)
    }

    @Test fun choosingAgainAfterTheWindowQuestionKeepsTheTimeAndSendsNothing() = runTest(dispatcher) {
        val outside = AdjustmentOutcome.Failure(ApiError.ManualMoveRejected(ManualMoveRejection.OutsideStudyWindows))
        val adjustment = FakeAdjustment(outside, outside)
        val vm = manualDraftOnA(adjustment)
        vm.reviseManualMove() // nothing to decline yet
        assertEquals(AdjustmentSelection(1, "study-1", manual = ManualDraft(chosen)), vm.adjustment.value)
        assertTrue(vm.submitManualAfterCalendarCheck())
        advanceUntilIdle()
        assertTrue(vm.adjustment.value.canConfirmOutsideAvailability)

        vm.reviseManualMove()
        assertEquals(AdjustmentSelection(1, "study-1", manual = ManualDraft(chosen)), vm.adjustment.value)
        assertFalse(vm.confirmOutsideAfterCalendarCheck())
        vm.retryAdjustment()
        advanceUntilIdle()
        assertEquals(1, adjustment.inputs.size)

        // Sending the same time again is a new, unconfirmed request that the server checks from the start.
        assertTrue(vm.submitManualAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(listOf(ManualMove(chosen), ManualMove(chosen)), adjustment.inputs.map { it.manualMove })
        assertTrue(vm.adjustment.value.canConfirmOutsideAvailability)
        assertEquals(rowsA, vm.plan(1).current.schedules)
    }

    @Test fun inFlightManualMoveCannotBeCancelledOrChangedAndRetryResendsTheSameAction() = runTest(dispatcher) {
        val adjustment = FakeAdjustment(
            AdjustmentOutcome.Failure(ApiError.ServerFailure(500)),
            AdjustmentOutcome.Success(StudyPlanResponse(manualA, "csv", null, null)),
        )
        val vm = manualDraftOnA(adjustment)
        adjustment.gate = CompletableDeferred()
        assertTrue(vm.submitManualAfterCalendarCheck())
        runCurrent()
        vm.cancelManualMove()
        vm.reviseManualMove()
        vm.setManualStart(elsewhere)
        assertFalse(vm.selectPlan(2))
        assertEquals(AdjustmentState.Loading, vm.adjustment.value.state)
        assertEquals(ManualDraft(chosen), vm.adjustment.value.manual)
        adjustment.gate!!.complete(Unit)
        adjustment.gate = null
        advanceUntilIdle()

        // A definite server failure keeps the chosen time; retry resends exactly the reviewed action.
        assertEquals(AdjustmentState.Failure(ApiError.ServerFailure(500)), vm.adjustment.value.state)
        assertEquals(ManualDraft(chosen), vm.adjustment.value.manual)
        assertFalse(vm.adjustment.value.canConfirmOutsideAvailability)
        vm.retryAdjustment()
        vm.onManualPermission(true)
        advanceUntilIdle()
        assertEquals(2, adjustment.inputs.size)
        assertEquals(adjustment.inputs[0], adjustment.inputs[1])
        assertEquals(AdjustmentSelection(1, null, savedMove(rowsA, manualA)), vm.adjustment.value)
        assertEquals(manualA, vm.plan(1).current.schedules)
    }

    private fun TestScope.stored(bytes: MemoryPlanBytes): PlanSnapshot {
        var result: PlanStoreLoad? = null
        launch { result = BytesPlanStore(bytes, storageScope, dispatcher).load() }
        advanceUntilIdle()
        return (result as PlanStoreLoad.Loaded).snapshot
    }

    @Test fun stoppingTheWaitForASentManualMoveRequiresReloadOfThatPlanWithoutResending() = runTest(dispatcher) {
        val bytes = MemoryPlanBytes()
        val adjustment = FakeAdjustment(AdjustmentOutcome.Success(StudyPlanResponse(manualA, "csv", null, null)))
        val vm = manualDraftOnA(adjustment, bytes)
        val otherPlan = vm.plan(2)
        adjustment.gate = CompletableDeferred()
        assertFalse(vm.manualMoveSending.value)
        assertTrue(vm.submitManualAfterCalendarCheck())
        runCurrent()
        assertTrue(vm.manualMoveSending.value)

        vm.stopWaitingForManualMove()
        advanceUntilIdle()

        assertFalse(vm.manualMoveSending.value)
        assertEquals(1, adjustment.inputs.size)
        assertEquals(PlanRecovery.ReloadRequired to "study-1", vm.plan(1).recovery to vm.plan(1).recoveryScheduleId)
        assertEquals(rowsA, vm.plan(1).current.schedules)
        assertEquals(otherPlan, vm.plan(2))
        // The editor closes with the target kept for the reload-required view.
        assertEquals(AdjustmentSelection(1, "study-1"), vm.adjustment.value)
        assertEquals(PlanStorage.Ready, vm.storage.value)
        assertEquals(vm.plans.value, vm.savedPlans.value)
        val saved = stored(bytes)
        assertNull(saved.inFlightAdjustmentOrdinal)
        assertEquals(PlanRecovery.ReloadRequired to "study-1",
            saved.plans.single { it.ordinal == 1 }.let { it.recovery to it.recoveryScheduleId })
        assertEquals(PlanRecovery.Ready, saved.plans.single { it.ordinal == 2 }.recovery)

        // Nothing can resend the move before a reload.
        vm.retryAdjustment()
        assertFalse(vm.submitAdjustment())
        assertFalse(vm.startManualMove())
        advanceUntilIdle()
        assertEquals(1, adjustment.inputs.size)
    }

    @Test fun aResponseArrivingAfterStoppingTheWaitChangesNothing() = runTest(dispatcher) {
        val outcomes = listOf(
            AdjustmentOutcome.Success(StudyPlanResponse(manualA, "csv", null, null)),
            AdjustmentOutcome.Failure(ApiError.ManualMoveRejected(ManualMoveRejection.OutsideStudyWindows)),
            AdjustmentOutcome.Failure(ApiError.Connection),
        )
        for (outcome in outcomes) for (readyBeforeCancellation in listOf(false, true)) {
            val bytes = MemoryPlanBytes()
            val adjustment = FakeAdjustment(outcome)
            val vm = manualDraftOnA(adjustment, bytes)
            adjustment.gate = CompletableDeferred()
            assertTrue(vm.submitManualAfterCalendarCheck())
            runCurrent()
            val writesBefore = bytes.writes
            if (readyBeforeCancellation) {
                // The reply is ready when the learner leaves, before cancellation can reach the wait.
                adjustment.beforeReply = { vm.stopWaitingForManualMove() }
            } else {
                vm.stopWaitingForManualMove()
                advanceUntilIdle()
            }
            adjustment.gate!!.complete(Unit)
            advanceUntilIdle()

            val label = "$outcome ready=$readyBeforeCancellation"
            assertEquals(label, rowsA, vm.plan(1).current.schedules)
            assertEquals(label, PlanRecovery.ReloadRequired to "study-1", vm.plan(1).recovery to vm.plan(1).recoveryScheduleId)
            assertEquals(label, AdjustmentSelection(1, "study-1"), vm.adjustment.value)
            // Only the save made on leaving; nothing is saved from the response.
            assertEquals(label, writesBefore + 1, bytes.writes)
            assertEquals(label, vm.plans.value, vm.savedPlans.value)
            assertEquals(label, vm.plans.value, stored(bytes).plans)
            assertFalse(label, vm.manualMoveSending.value)
            assertEquals(label, 1, adjustment.inputs.size)
        }
    }

    @Test fun keepingWaitingHandlesTheSentManualMoveAsBefore() = runTest(dispatcher) {
        val adjustment = FakeAdjustment(AdjustmentOutcome.Success(StudyPlanResponse(manualA, "csv", null, null)))
        val vm = manualDraftOnA(adjustment)
        adjustment.gate = CompletableDeferred()
        assertTrue(vm.submitManualAfterCalendarCheck())
        runCurrent()
        assertTrue(vm.manualMoveSending.value)
        assertEquals(AdjustmentState.Loading, vm.adjustment.value.state)

        adjustment.gate!!.complete(Unit)
        advanceUntilIdle()

        assertFalse(vm.manualMoveSending.value)
        assertEquals(AdjustmentSelection(1, null, savedMove(rowsA, manualA)), vm.adjustment.value)
        assertEquals(manualA, vm.plan(1).current.schedules)
        assertEquals(PlanRecovery.Ready, vm.plan(1).recovery)
        // With nothing awaited, stopping changes nothing.
        vm.stopWaitingForManualMove()
        advanceUntilIdle()
        assertEquals(PlanRecovery.Ready, vm.plan(1).recovery)
        assertEquals(AdjustmentSelection(1, null, savedMove(rowsA, manualA)), vm.adjustment.value)
        assertEquals(1, adjustment.inputs.size)
    }

    @Test fun aDemoManualMoveNeverAwaitsAResponseThatCanBeLeft() = runTest(dispatcher) {
        val adjustment = FakeAdjustment(AdjustmentOutcome.Success(StudyPlanResponse(manualA, "csv", null, null)))
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, true), PlanOutcome.Success(planB, true)), adjustment)
        generateAB(vm)
        vm.select(1, "study-1")
        assertTrue(vm.startManualMove())
        vm.setManualStart(chosen)
        adjustment.gate = CompletableDeferred()
        assertTrue(vm.submitManualAfterCalendarCheck())
        runCurrent()
        assertEquals(AdjustmentState.Loading, vm.adjustment.value.state)
        assertFalse(vm.manualMoveSending.value)

        vm.stopWaitingForManualMove()
        assertEquals(AdjustmentState.Loading, vm.adjustment.value.state)
        adjustment.gate!!.complete(Unit)
        advanceUntilIdle()

        assertFalse(vm.manualMoveSending.value)
        assertEquals(manualA, vm.plan(1).current.schedules)
        assertEquals(PlanRecovery.Ready, vm.plan(1).recovery)
        assertTrue(vm.adjustment.value.state is AdjustmentState.Success)
    }

    @Test fun changingTargetOrPlanClearsTheManualDraftAndConfirmation() = runTest(dispatcher) {
        val outside = AdjustmentOutcome.Failure(ApiError.ManualMoveRejected(ManualMoveRejection.OutsideStudyWindows))
        val adjustment = FakeAdjustment(outside, outside)
        val vm = manualDraftOnA(adjustment)
        assertTrue(vm.submitManualAfterCalendarCheck())
        advanceUntilIdle()
        assertTrue(vm.adjustment.value.canConfirmOutsideAvailability)

        vm.selectFailedSession("study-2")
        assertEquals(AdjustmentSelection(1, "study-2"), vm.adjustment.value)
        assertFalse(vm.confirmOutsideAfterCalendarCheck())

        vm.selectFailedSession("study-1")
        assertTrue(vm.startManualMove())
        vm.setManualStart(chosen)
        assertTrue(vm.submitManualAfterCalendarCheck())
        advanceUntilIdle()
        assertTrue(vm.adjustment.value.canConfirmOutsideAvailability)
        assertTrue(vm.selectPlan(2))
        assertTrue(vm.selectPlan(1))
        assertEquals(AdjustmentSelection(1), vm.adjustment.value)
        assertFalse(vm.confirmOutsideAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(2, adjustment.inputs.size)
        assertTrue(adjustment.inputs.all { it.manualMove == ManualMove(chosen, false) })
    }

    @Test fun liveManualConfirmationSendsTheCapturedDestinationAndFlag() = runTest(dispatcher) {
        val server = MockWebServer().apply { start() }
        try {
            val vm = manualDraftOnA(LiveAdjustmentRepository(server.url("/api/v1/").toString(), io = dispatcher))
            server.enqueue(MockResponse().setResponseCode(422).setBody("""{"error":{"code":"OUTSIDE_STUDY_WINDOWS","message":"x"}}"""))
            server.enqueue(MockResponse().setBody(adjustedJson(manualA, "study-1")))
            assertTrue(vm.submitManualAfterCalendarCheck())
            advanceUntilIdle()
            assertTrue(vm.confirmOutsideAfterCalendarCheck())
            advanceUntilIdle()
            assertEquals(manualA, vm.plan(1).current.schedules)
            assertEquals(mondayWindows, vm.plan(1).original.weeklyAvailability)

            val sent = server.requests().map { ApiJson.parseToJsonElement(it.body.readUtf8()).jsonObject }
            assertEquals(2, sent.size)
            for ((request, confirmed) in sent.zip(listOf(false, true))) {
                assertEquals(ApiJson.parseToJsonElement("\"manual\""), request["mode"])
                assertEquals(ApiJson.parseToJsonElement("\"2026/10/13/14/00\""), request["new_start_date"])
                assertEquals(ApiJson.parseToJsonElement("$confirmed"), request["confirm_outside_availability"])
                assertEquals(ApiJson.parseToJsonElement("\"study-1\""), request["schedule_id"])
                assertEquals(ApiJson.parseToJsonElement(rowsJson(rowsA)), request["schedules"])
                assertEquals(ApiJson.parseToJsonElement("""{"monday":[{"start":"18:00","duration_minutes":120}]}"""), request["weekly_availability"])
            }
            assertEquals(sent[0] - "confirm_outside_availability", sent[1] - "confirm_outside_availability")
        } finally {
            server.shutdown()
        }
    }

    @Test fun liveUncertainManualOutcomesRequireReloadWithoutReplay() = runTest(dispatcher) {
        fun moved(id: String, start: String, end: String, topic: String? = null) =
            manualA.map { if (it.scheduleId == id) it.copy(startDate = start, endDate = end, topic = topic ?: it.topic) else it }
        val failures = listOf(
            MockResponse().setResponseCode(409).setBody("""{"error":{"code":"PLAN_CONFLICT","message":"x"}}"""),
            MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST),
            MockResponse().setBody(adjustedJson(moved("study-1", "2026/10/13/16/00", "2026/10/13/17/00"), "study-1")),
            MockResponse().setBody(adjustedJson(moved("study-1", "2026/10/13/14/00", "2026/10/13/15/30"), "study-1")),
            MockResponse().setBody(adjustedJson(moved("study-1", "2026/10/13/14/00", "2026/10/13/15/00", "다른 주제"), "study-1")),
            MockResponse().setBody(adjustedJson(moved("study-2", "2026/10/20/19/00", "2026/10/20/20/00"), "study-1")),
        )
        for (failure in failures) {
            val server = MockWebServer().apply { start() }
            try {
                val vm = manualDraftOnA(LiveAdjustmentRepository(server.url("/api/v1/").toString(), io = dispatcher))
                val planBBefore = vm.plan(2)
                server.enqueue(failure)
                server.enqueue(MockResponse().setBody(listJson(fileA to rowsA)))
                assertTrue(vm.submitManualAfterCalendarCheck())
                advanceUntilIdle()
                val error = (vm.adjustment.value.state as AdjustmentState.Failure).error
                assertTrue(error.toString(), error.requiresReload())
                assertEquals(PlanRecovery.ReloadRequired, vm.plan(1).recovery)
                assertEquals(rowsA, vm.plan(1).current.schedules)
                assertEquals(planBBefore, vm.plan(2))
                assertNull(vm.adjustment.value.manual) // a fresh reviewed choice is needed
                assertFalse(vm.confirmOutsideAfterCalendarCheck())
                assertFalse(vm.submitManualAfterCalendarCheck())
                vm.retryAdjustment()
                assertFalse(vm.startManualMove())
                advanceUntilIdle()
                assertEquals(1, server.requestCount)

                assertTrue(vm.reloadPlan())
                advanceUntilIdle()
                assertEquals(AdjustmentSelection(1, null, AdjustmentState.Reloaded), vm.adjustment.value)
                assertFalse(vm.startManualMove()) // a session must be chosen again
                assertFalse(vm.submitManualAfterCalendarCheck())
                advanceUntilIdle()
                assertEquals(listOf("POST", "GET"), server.requests().map { it.method })
            } finally {
                server.shutdown()
            }
        }
    }

    @Test fun liveManualPlanNotFoundSendsNothingMore() = runTest(dispatcher) {
        val server = MockWebServer().apply { start() }
        try {
            val vm = manualDraftOnA(LiveAdjustmentRepository(server.url("/api/v1/").toString(), io = dispatcher))
            server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":{"code":"PLAN_NOT_FOUND","message":"$fileA"}}"""))
            assertTrue(vm.submitManualAfterCalendarCheck())
            advanceUntilIdle()
            assertEquals(AdjustmentState.Failure(ApiError.PlanNotFound), vm.adjustment.value.state)
            assertEquals(PlanRecovery.Missing, vm.plan(1).recovery)
            assertNull(vm.adjustment.value.manual)
            assertFalse(vm.startManualMove())
            assertFalse(vm.submitManualAfterCalendarCheck())
            vm.retryAdjustment()
            assertFalse(vm.reloadPlan())
            advanceUntilIdle()
            assertEquals(1, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    // --- Study reports ---

    private fun TestScope.report(vm: PlanFormViewModel, ordinal: Int, scheduleId: String, status: StudyCheckInStatus, percent: String? = null) {
        assertTrue(vm.startCheckIn(ordinal, scheduleId))
        vm.chooseCheckInStatus(status)
        percent?.let(vm::setCheckInPercentText)
        assertTrue(vm.saveCheckIn())
        advanceUntilIdle()
        vm.closeCheckIn()
    }

    @Test fun reportsFollowTheirRowsThroughAutomaticAndChosenMovesAndFailures() = runTest(dispatcher) {
        val adjustment = FakeAdjustment(
            AdjustmentOutcome.Success(adjustedA),
            AdjustmentOutcome.Success(StudyPlanResponse(manualA, "csv", null, null)),
            AdjustmentOutcome.Failure(ApiError.Connection),
        )
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), adjustment)
        generateAB(vm)
        report(vm, 1, "study-1", StudyCheckInStatus.Partly, "45")
        report(vm, 1, "study-2", StudyCheckInStatus.Missed)
        report(vm, 2, "study-1", StudyCheckInStatus.Done)
        assertTrue(adjustment.inputs.isEmpty()) // reporting requested no adjustment
        val reportsA = mapOf(
            "study-1" to StudyCheckIn(StudyCheckInStatus.Partly, 45),
            "study-2" to StudyCheckIn(StudyCheckInStatus.Missed, 0),
        )
        val b = vm.plan(2)
        assertEquals(mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Done, 100)), b.checkIns)

        vm.select(1, "study-1")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        assertEquals(movedA, vm.plan(1).current.schedules)
        assertEquals(reportsA, vm.plan(1).checkIns)
        assertEquals(StudyCheckIn(StudyCheckInStatus.Partly, 45), vm.plan(1).checkInFor("study-1"))
        assertEquals(mondayWindows, adjustment.inputs[0].original.weeklyAvailability)

        vm.selectFailedSession("study-1")
        assertTrue(vm.startManualMove())
        vm.setManualStart(chosen)
        assertTrue(vm.submitManualAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(manualA, vm.plan(1).current.schedules)
        assertEquals(reportsA, vm.plan(1).checkIns)

        vm.selectFailedSession("study-2")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        assertEquals(PlanRecovery.ReloadRequired to "study-2", vm.plan(1).recovery to vm.plan(1).recoveryScheduleId)
        assertEquals(reportsA, vm.plan(1).checkIns)
        assertEquals(mondayWindows, vm.plan(1).original.weeklyAvailability)
        assertEquals(b, vm.plan(2))
        assertEquals(3, adjustment.inputs.size)
    }

    @Test fun chosenAutomaticAndFailedMovesKeepTheSavedDraftAndBothPlansReports() = runTest(dispatcher) {
        val movedB = rowsB.map { if (it.scheduleId == "study-1") it.copy(startDate = "2026/10/21/18/00", endDate = "2026/10/21/19/00") else it }
        val adjustment = FakeAdjustment(
            AdjustmentOutcome.Success(StudyPlanResponse(manualA, "csv", null, null)),
            AdjustmentOutcome.Failure(ApiError.PlanConflict),
            AdjustmentOutcome.Success(StudyPlanResponse(movedB, "csv-b2", null, null)),
        )
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), adjustment)
        generateAB(vm)
        report(vm, 1, "study-1", StudyCheckInStatus.Partly, "45")
        report(vm, 2, "study-1", StudyCheckInStatus.Done)
        vm.setLevel(CurrentLevel.BEGINNER)
        assertTrue(vm.saveDraftAndExit())
        advanceUntilIdle()
        vm.draftDecisionHandled()
        val draft = vm.committedDraft.value!!
        val reportA = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Partly, 45))
        val reportB = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Done, 100))

        fun assertSavedWithDraft() {
            assertEquals(draft, vm.committedDraft.value)
            assertEquals(vm.plans.value, vm.savedPlans.value)
            assertEquals(reportA, vm.plan(1).checkIns)
            assertEquals(reportB, vm.plan(2).checkIns)
        }

        vm.select(1, "study-1")
        assertTrue(vm.startManualMove())
        vm.setManualStart(chosen)
        assertTrue(vm.submitManualAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(manualA, vm.plan(1).current.schedules)
        assertSavedWithDraft()

        vm.selectFailedSession("study-2")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        assertEquals(PlanRecovery.ReloadRequired to "study-2", vm.plan(1).recovery to vm.plan(1).recoveryScheduleId)
        assertSavedWithDraft()

        vm.select(2, "study-1")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        assertEquals(movedB, vm.plan(2).current.schedules)
        assertEquals(PlanRecovery.ReloadRequired, vm.plan(1).recovery)
        assertSavedWithDraft()
        assertEquals(3, adjustment.inputs.size)
    }

    // --- Move feedback ---

    @Test fun moveFeedbackComesFromTheSentAndAcceptedRowsOfItsOwnPlan() = runTest(dispatcher) {
        val yearEnd = rowsB.map { if (it.scheduleId == "study-1") ScheduleRow("study-1", "2026/12/31/23/30", "2027/01/01/00/30", "셀 참조 심화") else it }
        val monthEnd = yearEnd.map { if (it.scheduleId == "study-1") it.copy(startDate = "2027/01/31/23/40", endDate = "2027/02/01/00/40") else it }
        val adjustment = FakeAdjustment(
            AdjustmentOutcome.Success(StudyPlanResponse(yearEnd, "csv-b2", "", null)),
            AdjustmentOutcome.Success(StudyPlanResponse(monthEnd, "csv-b3", "study-1을 10월 12일 18:00으로 옮겼습니다.", null)),
        )
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), adjustment)
        generateAB(vm)
        val planABefore = vm.plan(1)

        // A shares study-1, but only B's row moves; a blank summary does not matter.
        vm.select(2, "study-1")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        val first = SessionMove(
            ScheduleRow("study-1", "2026/10/07/18/00", "2026/10/07/19/00", "셀 참조"),
            ScheduleRow("study-1", "2026/12/31/23/30", "2027/01/01/00/30", "셀 참조 심화"),
        )
        assertEquals(AdjustmentSelection(2, null, AdjustmentState.Success("study-1", first, MoveSave.Saved, removed(first))), vm.adjustment.value)
        assertEquals("study-1", movedScheduleId(vm.plan(2), vm.adjustment.value.state))
        assertEquals(planABefore, vm.plan(1))

        // The next move starts from the moved row, not the generated one; the summary is not read.
        vm.selectFailedSession("study-1")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        val second = SessionMove(first.after, ScheduleRow("study-1", "2027/01/31/23/40", "2027/02/01/00/40", "셀 참조 심화"))
        assertEquals(AdjustmentState.Success("study-1", second, MoveSave.Saved, removed(second)), vm.adjustment.value.state)
        assertEquals(yearEnd, adjustment.inputs[1].schedules)
        assertEquals(monthEnd, vm.plan(2).current.schedules)
        assertEquals(planABefore, vm.plan(1))
        assertEquals(2, adjustment.inputs.size)
    }

    @Test fun chosenTimeFeedbackShowsTheWholeOvernightInterval() = runTest(dispatcher) {
        val overnight = rowsA.map { if (it.scheduleId == "study-1") it.copy(startDate = "2026/10/31/23/30", endDate = "2026/11/01/00/30") else it }
        val adjustment = FakeAdjustment(AdjustmentOutcome.Success(StudyPlanResponse(overnight, "csv", "요약 A", null)))
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), adjustment)
        generateAB(vm)
        vm.select(1, "study-1")
        assertTrue(vm.startManualMove())
        vm.setManualStart(LocalDateTime.of(2026, 10, 31, 23, 30))
        assertTrue(vm.submitManualAfterCalendarCheck())
        advanceUntilIdle()

        val move = SessionMove(
            ScheduleRow("study-1", "2026/10/05/18/00", "2026/10/05/19/00", "함수"),
            ScheduleRow("study-1", "2026/10/31/23/30", "2026/11/01/00/30", "함수"),
        )
        assertEquals(AdjustmentSelection(1, null, AdjustmentState.Success("study-1", move, MoveSave.Saved, removed(move))), vm.adjustment.value)
        assertEquals(rowsB, vm.plan(2).current.schedules)
        assertEquals(1, adjustment.inputs.size)
    }

    @Test fun moveFeedbackStaysUntilAnotherSelectionOrReopening() = runTest(dispatcher) {
        val movedTwice = movedA.map { if (it.scheduleId == "study-2") it.copy(startDate = "2026/10/12/19/00", endDate = "2026/10/12/20/00") else it }
        val adjustment = FakeAdjustment(
            AdjustmentOutcome.Success(adjustedA),
            AdjustmentOutcome.Success(StudyPlanResponse(movedTwice, "csv", null, null)),
            AdjustmentOutcome.Success(StudyPlanResponse(movedTwice, "csv", null, null)),
        )
        val vm = viewModel(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), adjustment)
        generateAB(vm)
        vm.select(1, "study-1")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        val shown = AdjustmentSelection(1, null, savedMove(rowsA, movedA))
        assertEquals(shown, vm.adjustment.value)

        // A report on the same plan is a separate change and leaves the shown move alone.
        report(vm, 1, "study-1", StudyCheckInStatus.Done)
        assertEquals(shown, vm.adjustment.value)

        // Choosing another session clears it without sending anything.
        vm.selectFailedSession("study-2")
        assertEquals(AdjustmentSelection(1, "study-2"), vm.adjustment.value)
        assertEquals(1, adjustment.inputs.size)
        assertEquals(movedA, vm.plan(1).current.schedules)

        // Reopening the same plan clears it, and so does leaving for another plan.
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        assertEquals(savedMove(movedA, movedTwice, "study-2"), vm.adjustment.value.state)
        assertTrue(vm.selectPlan(1))
        assertEquals(AdjustmentSelection(1), vm.adjustment.value)
        assertNull(movedScheduleId(vm.plan(1), vm.adjustment.value.state))
        vm.selectFailedSession("study-2")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        assertTrue(vm.adjustment.value.state is AdjustmentState.Success)
        assertTrue(vm.selectPlan(2))
        assertTrue(vm.selectPlan(1))
        assertEquals(AdjustmentSelection(1), vm.adjustment.value)
        assertEquals(movedTwice, vm.plan(1).current.schedules)
        assertEquals(mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Done, 100)), vm.plan(1).checkIns)
        assertEquals(3, adjustment.inputs.size)
    }

    // --- Calendar moves: final checks and the save route ---

    private fun at(hour: Int, minute: Int, day: Int = 5) = LocalDateTime.of(2031, 3, day, hour, minute)

    private val routeRequest = (RequestMapper.map(TestFixtures.completeState(start = LocalDate.of(2031, 3, 3), exam = LocalDate.of(2031, 3, 3).plusWeeks(6)))
        as MappingResult.Ready).request

    private fun routeRow(id: String, from: LocalDateTime, minutes: Long = 60) =
        ScheduleRow(id, WireDateTime.format(from), WireDateTime.format(from.plusMinutes(minutes)), "토픽 $id")

    private fun routePlan(rows: List<ScheduleRow>, reported: Set<String>, live: Boolean = true) =
        SessionPlan.register(1, routeRequest, StudyPlanResponse(rows, scheduleCsvFile = "plan-a".takeIf { live }), !live)
            .copy(checkIns = reported.associateWith { StudyCheckIn(StudyCheckInStatus.Done, 100) })

    /** A store that can hold or fail a numbered save (1-based) and runs [beforeSave] as each save starts. */
    private class RouteStore(var snapshot: PlanSnapshot) : LocalPlanStore {
        val attempts = mutableListOf<PlanSnapshot>()
        val gates = mutableMapOf<Int, CompletableDeferred<Unit>>()
        val failing = mutableSetOf<Int>()
        var beforeSave: (Int) -> Unit = {}
        override suspend fun load() = PlanStoreLoad.Loaded(snapshot)
        override suspend fun save(snapshot: PlanSnapshot): Boolean {
            attempts += snapshot
            val number = attempts.size
            beforeSave(number)
            gates[number]?.await()
            if (number in failing) return false
            this.snapshot = snapshot
            return true
        }
    }

    private class RoutePlanEdit(
        var reply: ((SessionPlan, String, LocalDateTime) -> PlanEditOutcome<StudyPlanResponse>)? = null,
    ) : PlanEditRepository by com.swpp.licenseplanner.data.UnavailablePlanEdit {
        data class Call(val scheduleId: String, val start: LocalDateTime, val outside: Boolean, val external: Boolean,
                        val shortened: List<com.swpp.licenseplanner.data.ShortenedSession>)
        val moves = mutableListOf<Call>()
        override suspend fun moveSession(plan: SessionPlan, scheduleId: String, start: LocalDateTime, confirmOutside: Boolean,
                                         confirmExternal: Boolean, confirmShortened: List<com.swpp.licenseplanner.data.ShortenedSession>):
            PlanEditOutcome<StudyPlanResponse> {
            moves += Call(scheduleId, start, confirmOutside, confirmExternal, confirmShortened)
            return reply?.invoke(plan, scheduleId, start) ?: PlanEditOutcome.Success(StudyPlanResponse(movedRows(plan.current.schedules, scheduleId, start)))
        }
    }

    private inner class Route(plan: SessionPlan, startClock: LocalDateTime) {
        var now = startClock
        val store = RouteStore(PlanSnapshot(listOf(plan)))
        val adjustment = FakeAdjustment()
        val edit = RoutePlanEdit()
        val initial = store.snapshot
        fun TestScope.open(): PlanFormViewModel = PlanFormViewModel(
            FakeQuestions(QuestionOutcome.Loaded(TestFixtures.publicQuestions())), FakePlanning(), adjustment,
            LocalDate.of(2031, 3, 3), store, calendarReadRepository = ClearCalendarForTest,
            currentMinute = { now }, planEditRepository = edit,
        ).also { advanceUntilIdle() }
    }

    private fun TestScope.dragOnCalendar(vm: PlanFormViewModel, id: String, destination: LocalDateTime) {
        assertTrue(vm.moveFromCalendar(1, id, destination))
        vm.onManualPermission(true)
        advanceUntilIdle()
    }

    private val reportedRows = listOf(routeRow("study-1", at(19, 0)), routeRow("study-2", at(21, 0)))

    @Test fun reportedSessionMovedToAPastTimeIsOneBatchMove() = runTest(dispatcher) {
        val route = Route(routePlan(reportedRows, setOf("study-1")), at(15, 0))
        val vm = with(route) { open() }
        dragOnCalendar(vm, "study-1", at(8, 0))

        assertTrue(route.adjustment.inputs.isEmpty())
        assertEquals(listOf(RoutePlanEdit.Call("study-1", at(8, 0), false, false, emptyList())), route.edit.moves)
        val rows = vm.plan(1).current.schedules
        assertEquals(movedRows(reportedRows, "study-1", at(8, 0)), rows)
        assertEquals(reportedRows.single { it.scheduleId == "study-2" }, rows.single { it.scheduleId == "study-2" })
        assertEquals(mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Done, 100)), vm.plan(1).checkIns)
        assertEquals("study-1", (vm.adjustment.value.state as AdjustmentState.Success).targetScheduleId)
        // The request is saved as unresolved first, and the result replaces it.
        assertEquals(listOf(1, null), route.store.attempts.map { it.inFlightAdjustmentOrdinal })
        assertEquals(rows, route.store.snapshot.plans.single().current.schedules)
        assertEquals(PlanRecovery.Ready, route.store.snapshot.plans.single().recovery)
    }

    @Test fun futureDestinationKeepsTheManualRequestForReportedAndUnreportedSessions() = runTest(dispatcher) {
        for (reported in listOf(setOf("study-1"), emptySet())) {
            val route = Route(routePlan(reportedRows, reported), at(15, 0))
            route.adjustment.queue += AdjustmentOutcome.Success(StudyPlanResponse(movedRows(reportedRows, "study-1", at(16, 0))))
            val vm = with(route) { open() }
            dragOnCalendar(vm, "study-1", at(16, 0))

            assertTrue(route.edit.moves.isEmpty())
            assertEquals(ManualMove(at(16, 0)), route.adjustment.inputs.single().manualMove)
            assertEquals(movedRows(reportedRows, "study-1", at(16, 0)), vm.plan(1).current.schedules)
        }
    }

    @Test fun recordedSessionMovedToTomorrowResetsOnlyAfterSuccessAndPersistsUnknown() = runTest(dispatcher) {
        for (demo in listOf(false, true)) for (percent in listOf(0, 40, 100)) {
            val initial = routePlan(reportedRows, setOf("study-1", "study-2"), live = !demo).copy(
                checkIns = mapOf("study-1" to StudyCheckIn(StudyCheckIn.statusFor(percent), percent),
                    "study-2" to StudyCheckIn(StudyCheckInStatus.Done, 100)))
            val route = Route(initial, at(15, 0))
            val destination = at(18, 0, day = 6)
            route.adjustment.queue += AdjustmentOutcome.Success(StudyPlanResponse(movedRows(reportedRows, "study-1", destination)))
            val vm = with(route) { open() }
            assertTrue(vm.moveFromCalendar(1, "study-1", destination))
            assertEquals(initial.checkIns, vm.plan(1).checkIns)
            vm.onManualPermission(true)
            advanceUntilIdle()
            assertTrue(vm.adjustment.value.state is AdjustmentState.Success)
            assertNull(vm.plan(1).checkInFor("study-1"))
            assertEquals(initial.checkInFor("study-2"), vm.plan(1).checkInFor("study-2"))
            assertNull(route.store.snapshot.plans.single().checkInFor("study-1"))
        }
    }

    @Test fun cancellingOrRejectingATomorrowMovePreservesTheRecordedProgress() = runTest(dispatcher) {
        val initial = routePlan(reportedRows, setOf("study-1"))
        val route = Route(initial, at(15, 0))
        val vm = with(route) { open() }
        assertTrue(vm.moveFromCalendar(1, "study-1", at(18, 0, day = 6)))
        vm.cancelManualReview()
        advanceUntilIdle()
        assertEquals(initial.checkIns, vm.plan(1).checkIns)
        assertEquals(initial.checkIns, route.store.snapshot.plans.single().checkIns)
        route.adjustment.queue += AdjustmentOutcome.Failure(ApiError.PlanConflict)
        dragOnCalendar(vm, "study-1", at(18, 0, day = 6))
        assertEquals(initial.checkIns, vm.plan(1).checkIns)
        assertEquals(initial.checkIns, route.store.snapshot.plans.single().checkIns)
    }

    @Test fun reloadingAnUncertainMoveToTomorrowResetsOnlyTheMovedReport() = runTest(dispatcher) {
        val initial = routePlan(reportedRows, setOf("study-1", "study-2"))
            .copy(recovery = PlanRecovery.ReloadRequired, recoveryScheduleId = "study-1")
        val route = Route(initial, at(15, 0))
        route.adjustment.reloads += ReloadOutcome.Loaded(movedRows(reportedRows, "study-1", at(18, 0, day = 6)))
        val vm = with(route) { open() }
        assertTrue(vm.selectPlan(1))
        assertTrue(vm.reloadPlan())
        advanceUntilIdle()
        assertEquals(PlanRecovery.Ready, vm.plan(1).recovery)
        assertNull(vm.plan(1).checkInFor("study-1"))
        assertEquals(initial.checkInFor("study-2"), vm.plan(1).checkInFor("study-2"))
        assertEquals(vm.plan(1).checkIns, route.store.snapshot.plans.single().checkIns)
    }

    @Test fun unreportedEarlierTodayUsesOneBatchMove() = runTest(dispatcher) {
        val route = Route(routePlan(reportedRows, emptySet()), at(15, 0))
        val vm = with(route) { open() }
        dragOnCalendar(vm, "study-1", at(8, 0))
        assertTrue(route.adjustment.inputs.isEmpty())
        assertEquals(listOf(RoutePlanEdit.Call("study-1", at(8, 0), false, false, emptyList())), route.edit.moves)
        assertEquals(movedRows(reportedRows, "study-1", at(8, 0)), vm.plan(1).current.schedules)
        assertTrue(vm.adjustment.value.state is AdjustmentState.Success)
    }

    /** study-1 reported or not, dragged to 15:10 at 15:08 while an imported event keeps the review open until 15:12. */
    private fun TestScope.reviewOpenUntil(reported: Boolean, confirmAt: LocalDateTime): Pair<Route, PlanFormViewModel> {
        val rows = listOf(routeRow("study-1", at(19, 0)), routeRow("study-2", at(21, 0)), routeRow("external-1", at(15, 0)))
        val route = Route(routePlan(rows, if (reported) setOf("study-1") else emptySet()), at(15, 8))
        route.adjustment.queue += AdjustmentOutcome.Success(StudyPlanResponse(movedRows(rows, "study-1", at(15, 10))))
        val vm = with(route) { open() }
        assertTrue(vm.moveFromCalendar(1, "study-1", at(15, 10)))
        vm.onManualPermission(true)
        advanceUntilIdle()
        assertEquals(ConflictPhase.Review, vm.manualReview.value?.phase)
        assertEquals(ManualMoveOrigin.Calendar, vm.manualReview.value?.origin)
        route.now = confirmAt
        assertTrue(vm.confirmManualExternalOverlap())
        advanceUntilIdle()
        return route to vm
    }

    @Test fun reportedDestinationThatPassesDuringReviewIsOneBatchMove() = runTest(dispatcher) {
        val (route, _) = reviewOpenUntil(reported = true, confirmAt = at(15, 12))
        assertTrue(route.adjustment.inputs.isEmpty())
        assertEquals(listOf(RoutePlanEdit.Call("study-1", at(15, 10), false, true, emptyList())), route.edit.moves)
    }

    @Test fun reportedDestinationStillAheadWhenReviewEndsKeepsTheManualRequest() = runTest(dispatcher) {
        val (route, _) = reviewOpenUntil(reported = true, confirmAt = at(15, 9))
        assertTrue(route.edit.moves.isEmpty())
        assertEquals(ManualMove(at(15, 10), confirmExternalOverlap = true), route.adjustment.inputs.single().manualMove)
    }

    @Test fun unreportedDestinationEarlierTodayAfterReviewIsStillMoved() = runTest(dispatcher) {
        val (route, vm) = reviewOpenUntil(reported = false, confirmAt = at(15, 12))
        assertTrue(route.adjustment.inputs.isEmpty())
        assertEquals(listOf(RoutePlanEdit.Call("study-1", at(15, 10), false, true, emptyList())), route.edit.moves)
        assertTrue(vm.adjustment.value.state is AdjustmentState.Success)
    }

    /** study-1 starts at 15:10; it is dragged at 15:08 to [destination] while an imported event there holds the review open. */
    private fun TestScope.sourceStartsDuringReview(reported: Boolean, destination: LocalDateTime): Pair<Route, PlanFormViewModel> {
        val rows = listOf(routeRow("study-1", at(15, 10)), routeRow("study-2", at(21, 0)),
            routeRow("external-1", destination.plusMinutes(10)))
        val route = Route(routePlan(rows, if (reported) setOf("study-1") else emptySet()), at(15, 8))
        route.adjustment.queue += AdjustmentOutcome.Success(StudyPlanResponse(movedRows(rows, "study-1", destination)))
        val vm = with(route) { open() }
        assertTrue(vm.moveFromCalendar(1, "study-1", destination))
        vm.onManualPermission(true)
        advanceUntilIdle()
        assertEquals(ConflictPhase.Review, vm.manualReview.value?.phase)
        route.now = at(15, 12)
        assertTrue(vm.confirmManualExternalOverlap())
        advanceUntilIdle()
        return route to vm
    }

    @Test fun todaysUnreportedSessionThatStartsDuringReviewCanStillMove() = runTest(dispatcher) {
        for (destination in listOf(at(19, 0), at(19, 0, day = 6))) {
            val (route, _) = sourceStartsDuringReview(reported = false, destination = destination)
            assertEquals(ManualMove(destination, confirmExternalOverlap = true), route.adjustment.inputs.single().manualMove)
        }
    }

    @Test fun todaysReportedSessionCanMoveToAnotherDateAfterStarting() = runTest(dispatcher) {
        for (destination in listOf(at(19, 0), at(19, 0, day = 6))) {
            val (route, _) = sourceStartsDuringReview(reported = true, destination = destination)
            assertEquals(ManualMove(destination, confirmExternalOverlap = true), route.adjustment.inputs.single().manualMove)
        }
    }

    private fun TestScope.heldFirstSave(reported: Boolean, rows: List<ScheduleRow>, destination: LocalDateTime): Pair<Route, PlanFormViewModel> {
        val route = Route(routePlan(rows, if (reported) setOf("study-1") else emptySet()), at(15, 8))
        route.store.gates[1] = CompletableDeferred()
        route.adjustment.queue += AdjustmentOutcome.Success(StudyPlanResponse(movedRows(rows, "study-1", destination)))
        val vm = with(route) { open() }
        assertTrue(vm.moveFromCalendar(1, "study-1", destination))
        vm.onManualPermission(true)
        runCurrent()
        assertEquals(1, route.store.attempts.size) // the unresolved record is being written
        assertEquals(AdjustmentState.Loading, vm.adjustment.value.state)
        route.now = at(15, 12)
        route.store.gates.getValue(1).complete(Unit)
        advanceUntilIdle()
        return route to vm
    }

    @Test fun earlierTodayAfterTheLocalSaveIsAcceptedWithOrWithoutAReport() = runTest(dispatcher) {
        for (reported in listOf(true, false)) {
            val (route, vm) = heldFirstSave(reported = reported, rows = reportedRows, destination = at(15, 10))
            assertTrue(route.adjustment.inputs.isEmpty())
            assertEquals(listOf(RoutePlanEdit.Call("study-1", at(15, 10), false, false, emptyList())), route.edit.moves)
            assertEquals(PlanRecovery.Ready, vm.plan(1).recovery)
            assertEquals(PlanStorage.Ready, vm.storage.value)
        }
    }

    @Test fun todaysSessionThatStartsDuringTheLocalSaveIsStillSent() = runTest(dispatcher) {
        val rows = listOf(routeRow("study-1", at(15, 10)), routeRow("study-2", at(21, 0)))
        for (reported in listOf(true, false)) {
            val (route, _) = heldFirstSave(reported = reported, rows = rows, destination = at(19, 0))
            assertEquals(ManualMove(at(19, 0)), route.adjustment.inputs.single().manualMove)
        }
    }

    @Test fun retryChoosesTheRouteAgainFromTheThenCurrentMinute() = runTest(dispatcher) {
        val route = Route(routePlan(reportedRows, setOf("study-1")), at(15, 8))
        route.adjustment.queue += AdjustmentOutcome.Failure(ApiError.InvalidInput("rejected"))
        val vm = with(route) { open() }
        dragOnCalendar(vm, "study-1", at(15, 10))
        assertEquals(ManualMove(at(15, 10)), route.adjustment.inputs.single().manualMove)
        assertEquals(PlanRecovery.Ready, vm.plan(1).recovery)

        route.now = at(15, 12)
        vm.retryAdjustment()
        vm.onManualPermission(true)
        advanceUntilIdle()
        assertEquals(1, route.adjustment.inputs.size)
        assertEquals(listOf(RoutePlanEdit.Call("study-1", at(15, 10), false, false, emptyList())), route.edit.moves)
    }

    @Test fun batchMoveRefusedForOverlapLeavesPlanAndStorageUnchanged() = runTest(dispatcher) {
        val route = Route(routePlan(reportedRows, setOf("study-1")), at(15, 0))
        route.edit.reply = { _, _, _ -> PlanEditOutcome.Failure(ApiError.ManualMoveRejected(ManualMoveRejection.StudySessionOverlap)) }
        val vm = with(route) { open() }
        dragOnCalendar(vm, "study-1", at(8, 0))

        assertEquals(1, route.edit.moves.size)
        assertEquals(AdjustmentState.Failure(ApiError.ManualMoveRejected(ManualMoveRejection.StudySessionOverlap)), vm.adjustment.value.state)
        assertEquals(reportedRows, vm.plan(1).current.schedules)
        assertEquals(ManualDraft(at(8, 0), origin = ManualMoveOrigin.Calendar), vm.adjustment.value.manual)
        assertEquals(route.initial, route.store.snapshot)
        assertEquals(PlanRecovery.Ready, vm.plan(1).recovery)
    }

    @Test fun batchMoveOnAStaleRevisionRequiresAReload() = runTest(dispatcher) {
        val route = Route(routePlan(reportedRows, setOf("study-1")), at(15, 0))
        route.edit.reply = { _, _, _ -> PlanEditOutcome.Failure(ApiError.PlanConflict) }
        val vm = with(route) { open() }
        dragOnCalendar(vm, "study-1", at(8, 0))

        assertEquals(AdjustmentState.Failure(ApiError.PlanConflict), vm.adjustment.value.state)
        assertEquals(PlanRecovery.ReloadRequired to "study-1", vm.plan(1).recovery to vm.plan(1).recoveryScheduleId)
        assertEquals(reportedRows, vm.plan(1).current.schedules)
        assertEquals(PlanRecovery.ReloadRequired, route.store.snapshot.plans.single().recovery)
    }

    @Test fun batchMoveRecoveryFollowsTheOrdinaryAdjustmentRule() = runTest(dispatcher) {
        val failures = listOf(
            ApiError.ServerUnavailable("busy") to PlanRecovery.Ready,
            ApiError.ServerFailure(500) to PlanRecovery.Ready,
            ApiError.InvalidInput("rejected") to PlanRecovery.Ready,
            ApiError.Configuration to PlanRecovery.Ready,
            ApiError.ServerFailure(409) to PlanRecovery.ReloadRequired,
            ApiError.RequestTimeout("slow") to PlanRecovery.ReloadRequired,
            ApiError.Connection to PlanRecovery.ReloadRequired,
            ApiError.InvalidResponse("different rows") to PlanRecovery.ReloadRequired,
            ApiError.PlanNotFound to PlanRecovery.Missing,
        )
        for ((error, recovery) in failures) {
            val route = Route(routePlan(reportedRows, setOf("study-1")), at(15, 0))
            route.edit.reply = { _, _, _ -> PlanEditOutcome.Failure(error) }
            val vm = with(route) { open() }
            dragOnCalendar(vm, "study-1", at(8, 0))

            assertEquals(error.toString(), 1, route.edit.moves.size)
            assertTrue(route.adjustment.inputs.isEmpty())
            assertEquals(AdjustmentState.Failure(error), vm.adjustment.value.state)
            val retained = "study-1".takeIf { recovery == PlanRecovery.ReloadRequired }
            assertEquals(error.toString(), route.initial.plans.single().copy(recovery = recovery, recoveryScheduleId = retained), vm.plan(1))
            assertEquals(error.toString(), recovery, route.store.snapshot.plans.single().recovery)
            assertNull(route.store.snapshot.inFlightAdjustmentOrdinal)
            assertEquals(reportedRows, vm.plan(1).current.schedules)
            // A definitive or retryable failure keeps the reviewed move, and only an explicit retry sends it again.
            assertEquals(error.toString(), recovery == PlanRecovery.Ready, vm.adjustment.value.manual != null)
            if (recovery == PlanRecovery.Ready) {
                route.edit.reply = null
                vm.retryAdjustment()
                vm.onManualPermission(true)
                advanceUntilIdle()
                assertEquals(error.toString(), 2, route.edit.moves.size)
                assertEquals(route.edit.moves[0], route.edit.moves[1])
                assertEquals(movedRows(reportedRows, "study-1", at(8, 0)), vm.plan(1).current.schedules)
            }
        }
    }

    /** A refused move whose cleanup write fails: the store keeps the unresolved record. */
    private fun TestScope.cleanupFailed(): Pair<Route, PlanFormViewModel> {
        val route = Route(routePlan(reportedRows, emptySet()), at(15, 8))
        route.store.failing += 2
        route.store.beforeSave = { if (it == 1) route.now = at(0, 0, day = 6) }
        val vm = with(route) { open() }
        dragOnCalendar(vm, "study-1", at(15, 10))
        return route to vm
    }

    @Test fun failedCleanupKeepsTheMarkerUntilALocalRetryWhichSendsNothing() = runTest(dispatcher) {
        val (route, vm) = cleanupFailed()
        assertTrue(route.adjustment.inputs.isEmpty() && route.edit.moves.isEmpty())
        assertEquals(PlanStorage.SaveFailure, vm.storage.value)
        assertEquals(2, route.store.attempts.size)
        assertEquals(1, route.store.snapshot.inFlightAdjustmentOrdinal) // the marked snapshot is still stored
        assertEquals(PlanRecovery.ReloadRequired, route.store.snapshot.plans.single().recovery)
        assertEquals(PlanRecovery.Ready, vm.plan(1).recovery)
        assertEquals(CalendarMoveProblem.Started.message, vm.adjustment.value.manual?.refusal)

        route.store.failing.clear()
        vm.retrySave()
        advanceUntilIdle()
        assertEquals(PlanStorage.Ready, vm.storage.value)
        assertEquals(route.initial, route.store.snapshot)
        assertTrue(route.adjustment.inputs.isEmpty() && route.edit.moves.isEmpty())
    }

    @Test fun restartAfterAFailedCleanupAsksForAReloadThatFindsTheSameRows() = runTest(dispatcher) {
        val (route, _) = cleanupFailed()
        val restarted = with(route) { open() }
        assertEquals(PlanRecovery.ReloadRequired, restarted.plan(1).recovery)
        route.adjustment.reloads += ReloadOutcome.Loaded(reportedRows)
        assertTrue(restarted.selectPlan(1))
        assertTrue(restarted.reloadPlan())
        advanceUntilIdle()
        assertEquals(PlanRecovery.Ready, restarted.plan(1).recovery)
        assertEquals(reportedRows, restarted.plan(1).current.schedules)
        assertTrue(route.adjustment.inputs.isEmpty() && route.edit.moves.isEmpty())
    }

    @Test fun moveScreenDraftWithAPastStartAndADoneRowStillSendsTheManualRequest() = runTest(dispatcher) {
        val route = Route(routePlan(reportedRows, setOf("study-1")), at(15, 0))
        route.adjustment.queue += AdjustmentOutcome.Failure(ApiError.ManualMoveRejected(ManualMoveRejection.InPast))
        val vm = with(route) { open() }
        vm.select(1, "study-1")
        assertTrue(vm.startManualMove())
        vm.setManualStart(at(8, 0))
        assertTrue(vm.submitManualAfterCalendarCheck())
        advanceUntilIdle()

        assertEquals(ManualMove(at(8, 0)), route.adjustment.inputs.single().manualMove)
        assertTrue(route.edit.moves.isEmpty())
        assertEquals(ManualMoveOrigin.MoveScreen, vm.adjustment.value.manual?.origin)
    }

    @Test fun movingFromTheCalendarAfterAMoveScreenDraftIsACalendarMoveAndTheReverse() = runTest(dispatcher) {
        val route = Route(routePlan(reportedRows, setOf("study-1")), at(15, 0))
        val vm = with(route) { open() }
        vm.select(1, "study-1")
        assertTrue(vm.startManualMove())
        assertEquals(ManualMoveOrigin.MoveScreen, vm.adjustment.value.manual?.origin)
        assertTrue(vm.moveFromCalendar(1, "study-1", at(8, 0)))
        assertEquals(ManualMoveOrigin.Calendar, vm.adjustment.value.manual?.origin)
        vm.cancelManualReview()
        assertNull(vm.adjustment.value.manual) // a calendar move has no screen to return to
        assertTrue(vm.startManualMove())
        vm.setManualStart(at(9, 0)) // chosen on the move screen
        assertEquals(ManualMoveOrigin.MoveScreen, vm.adjustment.value.manual?.origin)
    }

    @Test fun cancellingTheConflictReviewOfACalendarMoveEndsTheMoveAndUnblocksDeletion() = runTest(dispatcher) {
        val rows = listOf(routeRow("study-1", at(19, 0)), routeRow("study-2", at(21, 0)), routeRow("external-1", at(15, 0)))
        val route = Route(routePlan(rows, emptySet()), at(15, 8))
        val vm = with(route) { open() }
        assertTrue(vm.moveFromCalendar(1, "study-1", at(15, 10)))
        vm.onManualPermission(true)
        advanceUntilIdle()
        assertEquals(ConflictPhase.Review, vm.manualReview.value?.phase)
        assertEquals("이 계획에서 진행 중인 작업이 끝나면 삭제할 수 있어요.", vm.planDeletionBlockReason(1))
        vm.cancelManualReview()
        advanceUntilIdle()
        assertNull(vm.manualReview.value)
        assertNull(vm.adjustment.value.manual)
        assertEquals(AdjustmentState.Idle, vm.adjustment.value.state)
        assertNull(vm.planDeletionBlockReason(1))
        assertTrue(route.adjustment.inputs.isEmpty() && route.edit.moves.isEmpty())
    }

    @Test fun demoMoveCarriesTheRouteChosenAtSend() = runTest(dispatcher) {
        val route = Route(routePlan(reportedRows, setOf("study-1"), live = false), at(15, 0))
        route.adjustment.queue += AdjustmentOutcome.Success(StudyPlanResponse(movedRows(reportedRows, "study-1", at(8, 0))))
        val vm = with(route) { open() }
        dragOnCalendar(vm, "study-1", at(8, 0))
        assertEquals(MoveRoute.Batch, route.adjustment.inputs.single().manualMove?.route)
        assertTrue(route.edit.moves.isEmpty() && route.store.attempts.size == 1)
    }

    @Test fun demoMoveOfAReportedSessionToAnotherDateIsRefusedBeforeTheAdjuster() = runTest(dispatcher) {
        val route = Route(routePlan(reportedRows, setOf("study-1"), live = false), at(15, 0, day = 6))
        val vm = with(route) { open() }
        dragOnCalendar(vm, "study-1", at(8, 0, day = 4))

        assertTrue(route.adjustment.inputs.isEmpty() && route.edit.moves.isEmpty())
        assertEquals(CalendarMoveProblem.OtherDate.message, vm.adjustment.value.manual?.refusal)
        assertEquals(reportedRows, vm.plan(1).current.schedules)
    }

    @Test fun demoMoveToAnEarlierTimeTodayForAnUnreportedSessionIsAccepted() = runTest(dispatcher) {
        val route = Route(routePlan(reportedRows, emptySet(), live = false), at(15, 0))
        route.adjustment.queue += AdjustmentOutcome.Success(StudyPlanResponse(movedRows(reportedRows, "study-1", at(8, 0))))
        val vm = with(route) { open() }
        dragOnCalendar(vm, "study-1", at(8, 0))
        assertEquals(MoveRoute.Batch, route.adjustment.inputs.single().manualMove?.route)
        assertEquals(movedRows(reportedRows, "study-1", at(8, 0)), vm.plan(1).current.schedules)
    }

    // --- Calendar moves: sessions a move leaves under 30 minutes ---

    private fun shortRun(from: LocalDateTime, minutes: Int) = com.swpp.licenseplanner.data.ShortenedSession(
        WireDateTime.format(from), WireDateTime.format(from.plusMinutes(minutes.toLong())), minutes)

    /** 18:00-18:20 and 18:20-18:40 with the second reported; moving it away leaves 18:00-18:20 short. */
    private val blockRows = listOf(routeRow("study-1", at(18, 0), 20), routeRow("study-2", at(18, 20), 20))

    private fun TestScope.blockRoute(rows: List<ScheduleRow> = blockRows, live: Boolean = true): Pair<Route, PlanFormViewModel> {
        val route = Route(routePlan(rows, setOf("study-2"), live), at(15, 0))
        val vm = with(route) { open() }
        return route to vm
    }

    @Test fun movingOutOfABlockAsksBeforeAnythingIsSavedOrSent() = runTest(dispatcher) {
        val (route, vm) = blockRoute()
        dragOnCalendar(vm, "study-2", at(13, 0))

        assertEquals(listOf(shortRun(at(18, 0), 20)), vm.adjustment.value.manual?.shortened)
        assertEquals(at(13, 0), vm.adjustment.value.manual?.newStart)
        assertTrue(route.store.attempts.isEmpty())
        assertTrue(route.adjustment.inputs.isEmpty() && route.edit.moves.isEmpty())
        assertNull(vm.manualReview.value)
        assertEquals(blockRows, vm.plan(1).current.schedules)
    }

    @Test fun decliningTheShortenedQuestionSendsAndSavesNothingAndKeepsTheDraft() = runTest(dispatcher) {
        val (route, vm) = blockRoute()
        dragOnCalendar(vm, "study-2", at(13, 0))
        vm.cancelManualMove()
        advanceUntilIdle()

        assertEquals(ManualDraft(at(13, 0), origin = ManualMoveOrigin.Calendar), vm.adjustment.value.manual)
        assertTrue(route.store.attempts.isEmpty())
        assertTrue(route.adjustment.inputs.isEmpty() && route.edit.moves.isEmpty())
        assertEquals(blockRows, vm.plan(1).current.schedules)
        assertFalse(vm.confirmShortenedMove())
    }

    @Test fun confirmingTheShortenedQuestionSendsOneBatchMoveWithExactlyThatList() = runTest(dispatcher) {
        val (route, vm) = blockRoute()
        dragOnCalendar(vm, "study-2", at(13, 0))
        assertTrue(vm.submitManualMove())
        advanceUntilIdle()

        assertEquals(listOf(RoutePlanEdit.Call("study-2", at(13, 0), false, false, listOf(shortRun(at(18, 0), 20)))), route.edit.moves)
        assertTrue(route.adjustment.inputs.isEmpty())
        assertEquals(movedRows(blockRows, "study-2", at(13, 0)), vm.plan(1).current.schedules)
        assertEquals(route.store.snapshot.plans.single().current.schedules, vm.plan(1).current.schedules)
        assertEquals("study-2", (vm.adjustment.value.state as AdjustmentState.Success).targetScheduleId)
    }

    @Test fun aListThatChangesDuringTheHeldSaveSendsNothingAndAsksAgainWithTheNewList() = runTest(dispatcher) {
        // Moving the middle row leaves 18:00-18:20 and 18:40-19:00; once 18:30 has passed only the second can still be cut.
        val rows = listOf(routeRow("study-1", at(18, 0), 20), routeRow("study-2", at(18, 20), 20), routeRow("study-3", at(18, 40), 20))
        val (route, vm) = blockRoute(rows)
        dragOnCalendar(vm, "study-2", at(13, 0))
        assertEquals(listOf(shortRun(at(18, 0), 20), shortRun(at(18, 40), 20)), vm.adjustment.value.manual?.shortened)

        route.store.gates[1] = CompletableDeferred()
        assertTrue(vm.confirmShortenedMove())
        runCurrent()
        assertEquals(1, route.store.attempts.size)
        route.now = at(18, 30)
        route.store.gates.getValue(1).complete(Unit)
        advanceUntilIdle()

        assertTrue(route.edit.moves.isEmpty() && route.adjustment.inputs.isEmpty())
        assertEquals(route.initial, route.store.snapshot) // the in-flight record and reload marker are gone
        assertEquals(PlanRecovery.Ready, vm.plan(1).recovery)
        assertEquals(AdjustmentState.Idle, vm.adjustment.value.state)
        assertFalse(vm.manualMoveSending.value)
        assertEquals(ManualDraft(at(13, 0), origin = ManualMoveOrigin.Calendar, shortened = listOf(shortRun(at(18, 40), 20))),
            vm.adjustment.value.manual)

        assertTrue(vm.confirmShortenedMove())
        advanceUntilIdle()
        assertEquals(listOf(RoutePlanEdit.Call("study-2", at(13, 0), false, false, listOf(shortRun(at(18, 40), 20)))), route.edit.moves)
    }

    @Test fun aBlockThatBecomesShortDuringTheHeldSaveIsAskedAboutBeforeAnyRequest() = runTest(dispatcher) {
        // At 15:00 the destination is still ahead, so the manual route is chosen and nothing is asked; the minute passing
        // it during the save turns the move into a batch move whose list was never confirmed.
        val (route, vm) = blockRoute()
        route.store.gates[1] = CompletableDeferred()
        assertTrue(vm.moveFromCalendar(1, "study-2", at(15, 5)))
        vm.onManualPermission(true)
        runCurrent()
        assertNull(vm.adjustment.value.manual?.shortened?.firstOrNull())
        route.now = at(15, 10)
        route.store.gates.getValue(1).complete(Unit)
        advanceUntilIdle()

        assertTrue(route.edit.moves.isEmpty() && route.adjustment.inputs.isEmpty())
        assertEquals(route.initial, route.store.snapshot)
        assertEquals(listOf(shortRun(at(18, 0), 20)), vm.adjustment.value.manual?.shortened)
    }

    @Test fun aManualRouteMoveSendsNoList() = runTest(dispatcher) {
        val (route, vm) = blockRoute()
        route.adjustment.queue += AdjustmentOutcome.Success(StudyPlanResponse(movedRows(blockRows, "study-2", at(20, 0))))
        dragOnCalendar(vm, "study-2", at(20, 0))

        assertEquals(ManualMove(at(20, 0)), route.adjustment.inputs.single().manualMove)
        assertTrue(route.edit.moves.isEmpty())
    }

    @Test fun aDemoMoveShowsNoShortenedQuestion() = runTest(dispatcher) {
        val (route, vm) = blockRoute(live = false)
        route.adjustment.queue += AdjustmentOutcome.Success(StudyPlanResponse(movedRows(blockRows, "study-2", at(13, 0))))
        dragOnCalendar(vm, "study-2", at(13, 0))

        assertEquals(MoveRoute.Batch, route.adjustment.inputs.single().manualMove?.route)
        assertEquals(emptyList<com.swpp.licenseplanner.data.ShortenedSession>(), route.adjustment.inputs.single().manualMove?.confirmShortened)
        assertTrue(route.edit.moves.isEmpty())
    }

    @Test fun aServerRefusalToConfirmShortenedSessionsSendsNothingMoreAndKeepsPlanAndDraft() = runTest(dispatcher) {
        val (route, vm) = blockRoute()
        route.edit.reply = { _, _, _ -> PlanEditOutcome.Failure(ApiError.ManualMoveRejected(ManualMoveRejection.ShortenedSessionsChanged)) }
        dragOnCalendar(vm, "study-2", at(13, 0))
        assertTrue(vm.confirmShortenedMove())
        advanceUntilIdle()

        assertEquals(1, route.edit.moves.size)
        assertEquals(AdjustmentState.Failure(ApiError.ManualMoveRejected(ManualMoveRejection.ShortenedSessionsChanged)), vm.adjustment.value.state)
        assertEquals("짧아지는 일정이 바뀌었어요. 다시 옮겨 주세요.", ManualMoveRejection.ShortenedSessionsChanged.message())
        assertEquals(blockRows, vm.plan(1).current.schedules)
        assertEquals(PlanRecovery.Ready, vm.plan(1).recovery)
        assertEquals(ManualDraft(at(13, 0), origin = ManualMoveOrigin.Calendar), vm.adjustment.value.manual)
        assertEquals(route.initial, route.store.snapshot)
        vm.retryAdjustment()
        advanceUntilIdle()
        assertEquals(1, route.edit.moves.size)
    }
}

/** [rows] with [id] at [start], keeping its length. */
private fun movedRows(rows: List<ScheduleRow>, id: String, start: LocalDateTime) = rows.map { row ->
    if (row.scheduleId != id) row else {
        val length = java.time.Duration.between(WireDateTime.parseOrNull(row.startDate), WireDateTime.parseOrNull(row.endDate))
        row.copy(startDate = WireDateTime.format(start), endDate = WireDateTime.format(start.plus(length)))
    }
}
