package com.swpp.licenseplanner.ui

import com.swpp.licenseplanner.TestFixtures
import com.swpp.licenseplanner.data.*
import com.swpp.licenseplanner.data.model.*
import com.swpp.licenseplanner.domain.*
import kotlinx.coroutines.async
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/** Existing behavior tests explicitly complete a successful empty calendar check. */
internal object ClearCalendarForTest : CalendarReadRepository {
    override suspend fun read(window: CalendarReadWindow) = CalendarReadOutcome.Loaded(CalendarBusySnapshot(emptyList(), 0, 0))
}

internal fun PlanFormViewModel.generateAfterCalendarCheck(): Boolean = generate().also {
    if (it) onConflictPermission(true)
}

internal fun PlanFormViewModel.retryAfterCalendarCheck() {
    retryGeneration()
    onConflictPermission(true)
}

internal fun PlanFormViewModel.submitManualAfterCalendarCheck(): Boolean = submitManualMove().also {
    if (it) onManualPermission(true)
}

internal fun PlanFormViewModel.confirmOutsideAfterCalendarCheck(): Boolean = confirmOutsideAvailability().also {
    if (it) onManualPermission(true)
}

@OptIn(ExperimentalCoroutinesApi::class)
class CalendarConflictsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val day = LocalDate.of(2031, 3, 3)
    private val request = (RequestMapper.map(TestFixtures.completeState(start = day, exam = day.plusWeeks(6))) as MappingResult.Ready).request
    private val rows = listOf(ScheduleRow("study-1", "2031/03/03/18/00", "2031/03/03/19/00", "원래 토픽"))
    private fun plan(ordinal: Int) = SessionPlan.register(ordinal, request, StudyPlanResponse(rows, scheduleCsvFile = "old-$ordinal"), false)
        .copy(checkIns = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Done, 100)))
    private val draft = CreationDraft(TestFixtures.completeState(start = day, exam = day.plusWeeks(6)).copy(level = CurrentLevel.ADVANCED), CreationStep.QUESTIONS, 2)
    private val source = PlanSnapshot(listOf(plan(1), plan(2)), creationDraft = draft)

    private class Store(var snapshot: PlanSnapshot) : LocalPlanStore {
        val attempts = mutableListOf<PlanSnapshot>()
        var fail = false
        val failingAttempts = mutableSetOf<Int>()
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun load() = PlanStoreLoad.Loaded(snapshot)
        override suspend fun save(snapshot: PlanSnapshot): Boolean {
            attempts += snapshot
            gate?.await()
            if (fail || attempts.size in failingAttempts) return false
            this.snapshot = snapshot
            return true
        }
    }
    private class Reader : CalendarReadRepository {
        var listOutcome: CalendarListOutcome = CalendarListOutcome.Loaded(listOf(CalendarDestination(1, "개인"), CalendarDestination(2, "업무")))
        var selected: Set<Long>? = null
        var selectionResult = true
        var listGate: CompletableDeferred<Unit>? = null
        var selectGate: CompletableDeferred<Unit>? = null
        val selections = mutableListOf<Set<Long>>()
        override suspend fun calendars(): CalendarListOutcome { listGate?.await(); return listOutcome }
        override fun selectedCalendarIds(): Set<Long>? = selected
        override suspend fun selectCalendars(ids: Set<Long>): Boolean {
            selections += ids
            selectGate?.await()
            if (selectionResult) selected = ids
            return selectionResult
        }
        var calls = 0
        var gate: CompletableDeferred<Unit>? = null
        var outcome: CalendarReadOutcome = CalendarReadOutcome.Loaded(CalendarBusySnapshot(emptyList(), 0, 0))
        val outcomes = ArrayDeque<CalendarReadOutcome>()
        val windows = mutableListOf<CalendarReadWindow>()
        override suspend fun read(window: CalendarReadWindow): CalendarReadOutcome {
            calls++
            windows += window
            val captured = outcomes.removeFirstOrNull() ?: outcome
            gate?.await()
            return captured
        }
    }
    private class Planning : PlanningRepository {
        val requests = mutableListOf<StudyPlanRequest>()
        var fail = false
        var response: StudyPlanResponse? = null
        override suspend fun generate(request: StudyPlanRequest): PlanOutcome {
            requests += request
            return if (fail) PlanOutcome.Failure(ApiError.Connection) else PlanOutcome.Success(
                response ?: StudyPlanResponse(listOf(ScheduleRow("study-1", "2031/03/04/18/00", "2031/03/04/19/00", "새 토픽")), scheduleCsvFile = "new-${requests.size}"), false)
        }
    }
    private class Writer : CalendarExportRepository {
        val destination = CalendarDestination(90, "테스트 캘린더")
        var calls = 0
        override suspend fun calendars() = CalendarListOutcome.Loaded(listOf(destination))
        override suspend fun export(destination: CalendarDestination, events: List<CalendarEvent>): CalendarWriteOutcome {
            calls++
            return CalendarWriteOutcome.Complete(events.size)
        }
    }
    private val adjustment = object : AdjustmentRepository {
        override suspend fun adjust(input: AdjustmentInput): AdjustmentOutcome {
            val changed = input.schedules.map { if (it.scheduleId == input.scheduleId) it.copy(startDate = "2031/03/05/18/00", endDate = "2031/03/05/19/00") else it }
            return AdjustmentOutcome.Success(StudyPlanResponse(changed))
        }
        override suspend fun reload(scheduleCsvFile: String?) = ReloadOutcome.Failure(ApiError.Connection)
    }
    private var questionCalls = 0
    private fun model(store: LocalPlanStore, reader: CalendarReadRepository, planning: Planning = Planning(), writer: CalendarExportRepository = Writer(),
                      now: java.time.LocalDateTime? = null, edits: PlanEditRepository = UnavailablePlanEdit,
                      adjustments: AdjustmentRepository = adjustment) = PlanFormViewModel(
        object : QuestionRepository {
            override suspend fun load(certificationId: String): QuestionOutcome {
                questionCalls++
                return QuestionOutcome.Loaded(TestFixtures.publicQuestions())
            }
        }, planning, adjustments, today = day, planStore = store, calendarReadRepository = reader,
        calendarExportRepository = writer, currentDate = { day.plusYears(1) },
        currentMinute = { now ?: java.time.LocalDateTime.now() }, planEditRepository = edits,
    )
    private fun busy(key: String = "one", second: Int = 0): CalendarReadOutcome {
        val row = ScheduleRow("7", "2031/03/03/18/30", "2031/03/03/19/30", "외부 일정")
        return CalendarReadOutcome.Loaded(CalendarBusySnapshot(listOf(row), 0, 0, listOf(
            CalendarOccurrence(key, null, day.atTime(18, 30, second), day.atTime(19, 30), false),
        )))
    }
    @Before fun before() = Dispatchers.setMain(dispatcher)
    @After fun after() = Dispatchers.resetMain()

    @Test fun batchMovesToTomorrowClearOnlyConfirmedMovedReportsInDemoAndLive() = runTest(dispatcher) {
        for (demo in listOf(false, true)) {
            val initial = source.copy(plans = source.plans.map { it.copy(isDemo = demo) })
            val store = Store(initial)
            var requests = 0
            val edits = object : PlanEditRepository by UnavailablePlanEdit {
                override suspend fun moveSessions(plan: SessionPlan, moves: List<CalendarTimeEdit>, confirmOutside: Boolean,
                    confirmExternal: Boolean, busy: List<BusyInterval>): PlanEditOutcome<StudyPlanResponse> {
                    requests++
                    return PlanEditOutcome.Success(plansAfterTimeEdits(listOf(plan), moves).single().current)
                }
            }
            val vm = model(store, Reader(), now = day.atTime(17, 0), edits = edits)
            advanceUntilIdle()
            val before = vm.plans.value.toList()
            val moves = listOf(CalendarTimeEdit(1, "study-1", day.plusDays(1).atTime(18, 0)))
            val preview = plansAfterTimeEdits(before, moves)
            assertEquals(before[0].checkIns, preview[0].checkIns)
            assertEquals(before, vm.plans.value)
            val result = vm.applyCalendarTimeEdits(before, moves, true)
            assertTrue(result.applied)
            assertNull(result.message)
            assertNull(vm.plans.value[0].checkInFor("study-1"))
            assertEquals(before[1].checkIns, vm.plans.value[1].checkIns)
            assertEquals(vm.plans.value, store.snapshot.plans)
            assertEquals(if (demo) 0 else 1, requests)
        }
    }

    @Test fun calendarBatchStaleRevisionStillRequiresReloadWithoutSendingMutation() = runTest(dispatcher) {
        val server = MockWebServer()
        server.start()
        try {
            val changed = rows.map { it.copy(topic = "다른 기기에서 변경") }
            val json = ApiJson.encodeToString(ListSerializer(ScheduleRow.serializer()), changed)
            server.enqueue(MockResponse().setBody("""{"plans":[{"schedule_csv_file":"old-1","revision":"r2","schedules":$json}]}"""))
            val store = Store(source.copy(plans = source.plans.map { it.copy(checkIns = emptyMap()) }))
            val vm = model(store, Reader(), now = day.atTime(17, 0),
                edits = LivePlanEditRepository(server.url("/api/v1").toString(), io = dispatcher))
            advanceUntilIdle()
            val result = vm.applyCalendarTimeEdits(vm.plans.value.toList(),
                listOf(CalendarTimeEdit(1, "study-1", day.plusDays(7).atTime(20, 0))), true)
            assertTrue(result.applied)
            assertEquals(1, server.requestCount)
            assertEquals("GET", server.takeRequest().method)
            assertEquals(listOf(PlanRecovery.ReloadRequired, PlanRecovery.Ready), vm.plans.value.map { it.recovery })
            assertEquals(vm.plans.value, store.snapshot.plans)
        } finally { server.shutdown() }
    }

    @Test fun calendarBatchConnectionDropDuringRevisionReadDoesNotLockAnyPlan() = runTest(dispatcher) {
        assertCalendarConnectionDrop(afterMutationRequest = false)
    }

    @Test fun calendarBatchConnectionDropAfterMutationOnlyLocksTheSentPlan() = runTest(dispatcher) {
        assertCalendarConnectionDrop(afterMutationRequest = true)
    }

    private suspend fun TestScope.assertCalendarConnectionDrop(afterMutationRequest: Boolean) {
        val server = MockWebServer()
        server.start()
        try {
            if (afterMutationRequest) {
                val json = ApiJson.encodeToString(ListSerializer(ScheduleRow.serializer()), rows)
                server.enqueue(MockResponse().setBody("""{"plans":[{"schedule_csv_file":"old-1","revision":"r1","schedules":$json}]}"""))
            }
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
            val repository = LivePlanEditRepository(server.url("/api/v1").toString(), io = dispatcher)
            val store = Store(source.copy(plans = source.plans.map { it.copy(checkIns = emptyMap()) }))
            val vm = model(store, Reader(), now = day.atTime(17, 0), edits = repository)
            advanceUntilIdle()
            val result = vm.applyCalendarTimeEdits(vm.plans.value.toList(), listOf(
                CalendarTimeEdit(1, "study-1", day.plusDays(7).atTime(20, 0)),
                CalendarTimeEdit(2, "study-1", day.plusDays(7).atTime(21, 0))), true)
            assertEquals(afterMutationRequest, result.applied)
            assertNotNull(result.apiError)
            assertTrue(result.apiError!!.requiresReload())
            if (afterMutationRequest) assertTrue(result.message!!.contains("최신 계획을 불러와"))
            else {
                assertTrue(result.message!!.contains("이동 요청은 보내지 않았어요"))
                assertFalse(result.message!!.contains("최신 계획을 불러와"))
            }
            assertEquals(if (afterMutationRequest) 2 else 1, server.requestCount)
            assertEquals("GET", server.takeRequest().method)
            if (afterMutationRequest) assertEquals("POST", server.takeRequest().method)
            val expected = listOf(if (afterMutationRequest) PlanRecovery.ReloadRequired else PlanRecovery.Ready, PlanRecovery.Ready)
            assertEquals(expected, vm.plans.value.map { it.recovery })
            assertEquals(expected, store.snapshot.plans.map { it.recovery })
            val restored = model(Store(store.snapshot), Reader(), now = day.atTime(17, 0))
            runCurrent()
            assertEquals(expected, restored.plans.value.map { it.recovery })
        } finally { server.shutdown() }
    }

    @Test fun calendarBatchKnownRejectionsKeepRejectedAndUnsentPlansReady() = runTest(dispatcher) {
        for (error in listOf(ApiError.RateLimited, ApiError.InvalidInput("rejected"), ApiError.DeviceTokenRejected,
            ApiError.UnknownFailure(rawDiagnostic = "TLS reset", requestSent = false), ApiError.NetworkUnavailable("dns"),
            ApiError.ServerUnreachable("connect"), ApiError.RequestTimeout("connect timeout", requestSent = false))) {
            for (failureAt in 1..2) {
                val store = Store(source.copy(plans = source.plans.map { it.copy(checkIns = emptyMap()) }))
                val calls = mutableListOf<Int>()
                val repository = object : PlanEditRepository by UnavailablePlanEdit {
                    override suspend fun moveSessions(plan: SessionPlan, moves: List<CalendarTimeEdit>, confirmOutside: Boolean,
                        confirmExternal: Boolean, busy: List<BusyInterval>): PlanEditOutcome<StudyPlanResponse> {
                        calls += plan.ordinal
                        return if (calls.size == failureAt) PlanEditOutcome.Failure(error)
                            else PlanEditOutcome.Success(plansAfterTimeEdits(listOf(plan), moves).single().current)
                    }
                }
                val vm = model(store, Reader(), now = day.atTime(17, 0), edits = repository)
                advanceUntilIdle()
                val before = vm.plans.value.toList()
                val edits = listOf(CalendarTimeEdit(1, "study-1", day.plusDays(7).atTime(20, 0)),
                    CalendarTimeEdit(2, "study-1", day.plusDays(7).atTime(21, 0)))
                val result = vm.applyCalendarTimeEdits(before, edits, true)
                assertEquals(failureAt, calls.size)
                assertEquals(failureAt > 1, result.applied)
                assertEquals(error, result.apiError)
                assertTrue("$error: in-memory recovery", vm.plans.value.all { it.recovery == PlanRecovery.Ready })
                assertTrue("$error: persisted recovery", store.snapshot.plans.all { it.recovery == PlanRecovery.Ready })
                assertEquals(before[failureAt - 1], vm.plans.value[failureAt - 1])
                if (failureAt == 1) assertEquals(before, vm.plans.value)
                else assertEquals(edits[0].start, WireDateTime.parseOrNull(vm.plans.value[0].current.schedules.single().startDate))
            }
        }
    }

    @Test fun calendarBatchUncertainFailureOnlyLocksThePlanActuallySent() = runTest(dispatcher) {
        val store = Store(source.copy(plans = source.plans.map { it.copy(checkIns = emptyMap()) }))
        val calls = mutableListOf<Int>()
        val repository = object : PlanEditRepository by UnavailablePlanEdit {
            override suspend fun moveSessions(plan: SessionPlan, moves: List<CalendarTimeEdit>, confirmOutside: Boolean,
                confirmExternal: Boolean, busy: List<BusyInterval>): PlanEditOutcome<StudyPlanResponse> {
                calls += plan.ordinal
                return PlanEditOutcome.Failure(ApiError.Connection)
            }
        }
        val vm = model(store, Reader(), now = day.atTime(17, 0), edits = repository)
        advanceUntilIdle()
        val result = vm.applyCalendarTimeEdits(vm.plans.value.toList(), listOf(
            CalendarTimeEdit(1, "study-1", day.plusDays(7).atTime(20, 0)),
            CalendarTimeEdit(2, "study-1", day.plusDays(7).atTime(21, 0))), true)
        assertTrue(result.applied)
        assertEquals(listOf(1), calls)
        val expected = listOf(PlanRecovery.ReloadRequired, PlanRecovery.Ready)
        assertEquals(expected, vm.plans.value.map { it.recovery })
        assertEquals(expected, store.snapshot.plans.map { it.recovery })
    }

    @Test fun calendarBatchFailedGuardWriteSendsNothingFurtherAndRetriesKnownRows() = runTest(dispatcher) {
        for (failedGuard in 1..2) {
            val store = Store(source.copy(plans = source.plans.map { it.copy(checkIns = emptyMap()) }))
            store.failingAttempts += setOf(failedGuard, failedGuard + 1)
            val calls = mutableListOf<Int>()
            val repository = object : PlanEditRepository by UnavailablePlanEdit {
                override suspend fun moveSessions(plan: SessionPlan, moves: List<CalendarTimeEdit>, confirmOutside: Boolean,
                    confirmExternal: Boolean, busy: List<BusyInterval>): PlanEditOutcome<StudyPlanResponse> {
                    calls += plan.ordinal
                    return PlanEditOutcome.Success(plansAfterTimeEdits(listOf(plan), moves).single().current)
                }
            }
            val vm = model(store, Reader(), now = day.atTime(17, 0), edits = repository)
            advanceUntilIdle()
            val before = vm.plans.value.toList()
            val edits = listOf(CalendarTimeEdit(1, "study-1", day.plusDays(7).atTime(20, 0)),
                CalendarTimeEdit(2, "study-1", day.plusDays(7).atTime(21, 0)))
            val result = vm.applyCalendarTimeEdits(before, edits, true)
            assertEquals((1 until failedGuard).toList(), calls)
            assertEquals(failedGuard > 1, result.applied)
            assertTrue(result.message!!.contains("먼저 다시 저장"))
            assertEquals(PlanStorage.SaveFailure, vm.storage.value)
            assertTrue(vm.plans.value.all { it.recovery == PlanRecovery.Ready })
            assertEquals(before[1], vm.plans.value[1])
            if (failedGuard == 2) assertEquals(edits[0].start, WireDateTime.parseOrNull(vm.plans.value[0].current.schedules.single().startDate))
            vm.retrySave()
            advanceUntilIdle()
            assertEquals(PlanStorage.Ready, vm.storage.value)
            assertEquals(vm.plans.value, store.snapshot.plans)
            assertTrue(store.snapshot.plans.all { it.recovery == PlanRecovery.Ready })
            assertEquals((1 until failedGuard).toList(), calls)
        }
    }

    @Test fun calendarBatchPersistsOnlyCurrentRequestAsUncertainAcrossProcessDeath() = runTest(dispatcher) {
        for (heldAt in 1..2) {
            val store = Store(source.copy(plans = source.plans.map { it.copy(checkIns = emptyMap()) }))
            val gate = CompletableDeferred<Unit>()
            val calls = mutableListOf<Int>()
            val repository = object : PlanEditRepository by UnavailablePlanEdit {
                override suspend fun moveSessions(plan: SessionPlan, moves: List<CalendarTimeEdit>, confirmOutside: Boolean,
                    confirmExternal: Boolean, busy: List<BusyInterval>): PlanEditOutcome<StudyPlanResponse> {
                    calls += plan.ordinal
                    if (calls.size == heldAt) gate.await()
                    return PlanEditOutcome.Success(plansAfterTimeEdits(listOf(plan), moves).single().current)
                }
            }
            val vm = model(store, Reader(), now = day.atTime(17, 0), edits = repository)
            advanceUntilIdle()
            val before = vm.plans.value.toList()
            val edits = listOf(CalendarTimeEdit(1, "study-1", day.plusDays(7).atTime(20, 0)),
                CalendarTimeEdit(2, "study-1", day.plusDays(7).atTime(21, 0)))
            val sending = async { vm.applyCalendarTimeEdits(before, edits, true) }
            runCurrent()
            try {
                assertEquals((1..heldAt).toList(), calls)
                val expected = if (heldAt == 1) listOf(PlanRecovery.ReloadRequired, PlanRecovery.Ready)
                    else listOf(PlanRecovery.Ready, PlanRecovery.ReloadRequired)
                assertEquals("persisted guard during request $heldAt", expected, store.snapshot.plans.map { it.recovery })
                val restored = model(Store(store.snapshot), Reader(), now = day.atTime(17, 0))
                runCurrent()
                assertEquals(expected, restored.plans.value.map { it.recovery })
                if (heldAt == 2) assertEquals(edits[0].start, WireDateTime.parseOrNull(restored.plans.value[0].current.schedules.single().startDate))
            } finally { gate.complete(Unit); sending.await() }
        }
    }

    @Test fun batchPreviewCancelAndConfirmOnlyWriteAfterConfirmation() = runTest(dispatcher) {
        val reader = Reader()
        val initial = source.copy(plans = source.plans.map { it.copy(isDemo = true, checkIns = emptyMap()) })
        val store = Store(initial)
        val vm = model(store, reader, now = day.atTime(17, 0))
        advanceUntilIdle()
        val before = vm.plans.value.toList()
        val writes = store.attempts.size
        assertTrue(vm.startConflictBatch(listOf(1 to "study-1", 2 to "study-1")))
        val preview = vm.conflictBatch.first { it != null && !it.loading }!!
        assertNull(preview.error)
        assertTrue(preview.edits.isNotEmpty())
        assertEquals(before, vm.plans.value)
        assertEquals(writes, store.attempts.size)
        vm.closeConflictBatch()
        assertNull(vm.conflictBatch.value)
        assertEquals(before, vm.plans.value)
        vm.startConflictBatch(listOf(1 to "study-1", 2 to "study-1"))
        val second = vm.conflictBatch.first { it != null && !it.loading }!!
        vm.confirmConflictBatch(); advanceUntilIdle()
        assertTrue(vm.conflictBatch.value!!.completed)
        second.edits.forEach { edit ->
            assertEquals(edit.start, WireDateTime.parseOrNull(vm.plans.value.single { it.ordinal == edit.ordinal }.current.schedules.single { it.scheduleId == edit.scheduleId }.startDate))
        }
    }

    @Test fun batchRechecksPhoneBeforeSavingAndPermissionFailureNeverWrites() = runTest(dispatcher) {
        val reader = Reader()
        val store = Store(source.copy(plans = source.plans.map { it.copy(isDemo = true, checkIns = emptyMap()) }))
        val vm = model(store, reader, now = day.atTime(17, 0))
        advanceUntilIdle()
        val before = vm.plans.value.toList()
        vm.startConflictBatch(listOf(1 to "study-1", 2 to "study-1"))
        val proposal = vm.conflictBatch.first { it != null && !it.loading }!!
        val slot = proposal.edits.first().start
        reader.outcome = CalendarReadOutcome.Loaded(CalendarBusySnapshot(emptyList(), 0, 0, listOf(CalendarOccurrence("new", null, slot, slot.plusHours(1), false))))
        vm.confirmConflictBatch(); advanceUntilIdle()
        assertFalse(vm.conflictBatch.value!!.needsRebuild)
        assertNotNull(vm.conflictBatch.value!!.error)
        assertEquals(before, vm.plans.value)
        reader.outcome = CalendarReadOutcome.PermissionMissing
        vm.startConflictBatch(listOf(1 to "study-1", 2 to "study-1"))
        val blocked = vm.conflictBatch.first { it != null && !it.loading }!!
        assertTrue(blocked.needsPermission)
        assertTrue(blocked.edits.isEmpty())
        assertEquals(before, vm.plans.value)
    }

    @Test fun batchReloadReconcilesAcceptedMovesAndResumesOnlyUnsentChangesWithoutRecalculating() = runTest(dispatcher) {
        for ((planCount, serverAccepted) in listOf(1 to false, 1 to true, 2 to false, 2 to true)) {
            val originals = source.plans.take(planCount).map { it.copy(checkIns = emptyMap()) }
            val remote = originals.associate { it.scheduleCsvFile to it.current.schedules }.toMutableMap()
            val calls = mutableListOf<Int>()
            var fail = true
            val edits = object : PlanEditRepository by UnavailablePlanEdit {
                override suspend fun moveSessions(plan: SessionPlan, moves: List<CalendarTimeEdit>, confirmOutside: Boolean,
                    confirmExternal: Boolean, busy: List<BusyInterval>): PlanEditOutcome<StudyPlanResponse> {
                    calls += plan.ordinal
                    val candidate = plansAfterTimeEdits(listOf(plan), moves).single()
                    if (!fail || serverAccepted) remote[plan.scheduleCsvFile] = candidate.current.schedules
                    return if (fail) PlanEditOutcome.Failure(ApiError.Connection) else PlanEditOutcome.Success(candidate.current)
                }
            }
            var reloadFails = true
            val reloads = object : AdjustmentRepository by adjustment {
                override suspend fun reload(scheduleCsvFile: String?): ReloadOutcome =
                    if (reloadFails) ReloadOutcome.Failure(ApiError.Connection) else ReloadOutcome.Loaded(remote.getValue(scheduleCsvFile))
            }
            val vm = model(Store(source.copy(plans = originals)), Reader().apply { outcome = busy() },
                now = day.atTime(17, 0), edits = edits, adjustments = reloads)
            advanceUntilIdle()
            vm.startConflictBatch(originals.map { it.ordinal to "study-1" })
            val preview = vm.conflictBatch.first { it != null && !it.loading }!!
            vm.confirmConflictBatch(); advanceUntilIdle()
            assertEquals(1, calls.size)
            assertTrue(vm.conflictBatch.value!!.needsRebuild)
            vm.selectPlan(calls.single())
            vm.reloadPlan(false); advanceUntilIdle()
            assertTrue(vm.conflictBatch.value!!.needsRebuild)
            assertEquals(PlanRecovery.ReloadRequired, vm.plans.value.single { it.ordinal == calls.single() }.recovery)

            reloadFails = false
            vm.reloadPlan(false); advanceUntilIdle()
            val resumed = vm.conflictBatch.value!!
            assertEquals("Reload must never send a mutation", 1, calls.size)
            assertFalse(resumed.needsRebuild)
            assertNull(resumed.error)
            assertNull(resumed.apiError)
            assertEquals(vm.plans.value, resumed.sources)
            val expected = preview.edits.filterNot { serverAccepted && it.ordinal == calls.single() }
            assertEquals(expected, resumed.edits)
            assertFalse(resumed.completed)
            assertEquals(expected.isEmpty(), resumed.awaitingCompletion)
            assertTrue(resumed.canConfirm)
            assertEquals(preview.edits.size - expected.size, resumed.applied)
            fail = false
            val alreadySent = calls.single()
            vm.confirmConflictBatch(); advanceUntilIdle()
            assertTrue(vm.conflictBatch.value!!.completed)
            assertEquals(preview.edits.size, vm.conflictBatch.value!!.applied)
            if (expected.isEmpty()) assertEquals("Finishing verified changes must not resend them", 1, calls.size)
            if (serverAccepted) assertEquals(1, calls.count { it == alreadySent })
            preview.edits.forEach { edit ->
                assertEquals(edit.start, WireDateTime.parseOrNull(vm.plans.value.single { it.ordinal == edit.ordinal }
                    .current.schedules.single { it.scheduleId == edit.scheduleId }.startDate))
            }
        }
    }

    @Test fun batchClosedWhileReloadingIsNotReopenedByRecovery() = runTest(dispatcher) {
        val originals = source.plans.map { it.copy(checkIns = emptyMap()) }
        val gate = CompletableDeferred<Unit>()
        val reloads = object : AdjustmentRepository by adjustment {
            override suspend fun reload(scheduleCsvFile: String?): ReloadOutcome {
                gate.await()
                return ReloadOutcome.Loaded(originals.single { it.scheduleCsvFile == scheduleCsvFile }.current.schedules)
            }
        }
        var failedOrdinal = 0
        val edits = object : PlanEditRepository by UnavailablePlanEdit {
            override suspend fun moveSessions(plan: SessionPlan, moves: List<CalendarTimeEdit>, confirmOutside: Boolean,
                confirmExternal: Boolean, busy: List<BusyInterval>): PlanEditOutcome<StudyPlanResponse> {
                failedOrdinal = plan.ordinal
                return PlanEditOutcome.Failure(ApiError.Connection)
            }
        }
        val vm = model(Store(source.copy(plans = originals)), Reader(), now = day.atTime(17, 0), edits = edits, adjustments = reloads)
        advanceUntilIdle()
        vm.startConflictBatch(listOf(1 to "study-1", 2 to "study-1"))
        vm.conflictBatch.first { it != null && !it.loading }
        vm.confirmConflictBatch(); advanceUntilIdle()
        vm.selectPlan(failedOrdinal)
        vm.reloadPlan(false); advanceUntilIdle()
        vm.closeConflictBatch()
        gate.complete(Unit); advanceUntilIdle()
        assertNull(vm.conflictBatch.value)
    }

    @Test fun batchLivePlansSendNoRequestsBeforeConfirmAndReportPartialFailure() = runTest(dispatcher) {
        for (failSecond in listOf(false, true)) {
            val reader = Reader().apply { outcome = busy() }
            val calls = mutableListOf<Int>()
            val edits = object : PlanEditRepository by UnavailablePlanEdit {
                override suspend fun moveSessions(plan: SessionPlan, moves: List<CalendarTimeEdit>, confirmOutside: Boolean,
                    confirmExternal: Boolean, busy: List<BusyInterval>): PlanEditOutcome<StudyPlanResponse> {
                    calls += plan.ordinal
                    if (failSecond && calls.size == 2) return PlanEditOutcome.Failure(ApiError.Connection)
                    val candidate = plansAfterTimeEdits(listOf(plan), moves).single()
                    assertTrue(PlanGrouping.sessions(candidate.current.schedules).all { row -> busy.none { it.start < row.end && it.end > row.start } })
                    return PlanEditOutcome.Success(candidate.current)
                }
            }
            val store = Store(source.copy(plans = source.plans.map { it.copy(checkIns = emptyMap()) }))
            val vm = model(store, reader, now = day.atTime(17, 0), edits = edits)
            advanceUntilIdle()
            vm.startConflictBatch(listOf(1 to "study-1", 2 to "study-1"))
            val preview = vm.conflictBatch.first { it != null && !it.loading }!!
            assertNull(preview.error)
            assertTrue(calls.isEmpty())
            vm.confirmConflictBatch(); advanceUntilIdle()
            assertEquals(2, calls.size)
            val result = vm.conflictBatch.value!!
            if (failSecond) {
                assertFalse(result.completed)
                assertTrue(result.needsRebuild)
                assertEquals(1, result.applied)
                assertEquals(1, result.edits.size)
                assertTrue(result.error!!.contains("이미 반영"))
            } else {
                assertTrue(result.completed)
                assertTrue(vm.plans.value.all { it.recovery == PlanRecovery.Ready })
            }
        }
    }

    @Test fun batchManualEditsStayStagedUntilFinalConfirmationAndCanBeCanceled() = runTest(dispatcher) {
        val store = Store(source.copy(plans = source.plans.map { it.copy(isDemo = true, checkIns = emptyMap()) }))
        val vm = model(store, Reader(), now = day.atTime(17, 0))
        advanceUntilIdle()
        val before = vm.plans.value.toList()
        val writes = store.attempts.size
        vm.startConflictBatch(listOf(1 to "study-1", 2 to "study-1"))
        val proposal = vm.conflictBatch.first { it?.ready == true }!!
        assertTrue(vm.stageConflictBatch(1, "study-1", day.plusDays(7).atTime(18, 0)))
        assertEquals(before, vm.plans.value)
        assertEquals(writes, store.attempts.size)
        assertEquals(day.plusDays(7).atTime(18, 0), vm.conflictBatch.value!!.edits.single { it.ordinal == 1 }.start)
        vm.closeConflictBatch()
        assertEquals(before, vm.plans.value)
        vm.startConflictBatch(proposal.targets.toList())
        vm.conflictBatch.first { it?.ready == true }
        vm.stageConflictBatch(1, "study-1", day.plusDays(7).atTime(18, 0))
        vm.confirmConflictBatch(); advanceUntilIdle()
        assertTrue(vm.conflictBatch.value!!.completed)
        assertEquals("2031/03/10/18/00", vm.plans.value.single { it.ordinal == 1 }.current.schedules.single().startDate)
    }

    @Test fun batchManualOutsideHoursRequiresExplicitFinalConsent() = runTest(dispatcher) {
        val store = Store(source.copy(plans = source.plans.map { it.copy(isDemo = true, checkIns = emptyMap()) }))
        val vm = model(store, Reader(), now = day.atTime(17, 0))
        advanceUntilIdle()
        val before = vm.plans.value.toList()
        vm.startConflictBatch(listOf(1 to "study-1", 2 to "study-1"))
        vm.conflictBatch.first { it?.ready == true }
        assertTrue(vm.stageConflictBatch(1, "study-1", day.plusDays(1).atTime(12, 0)))
        vm.confirmConflictBatch(); advanceUntilIdle()
        assertNotNull(vm.conflictBatch.value!!.confirmationMessage)
        assertEquals(before, vm.plans.value)
        vm.dismissConflictBatchConsent()
        vm.confirmConflictBatch(true); advanceUntilIdle()
        assertTrue(vm.conflictBatch.value!!.completed)
    }

    @Test fun batchKeepsUnplaceableRowsAndAppliesOnlyStagedPlacements() = runTest(dispatcher) {
        val old = plan(1).copy(isDemo = true, checkIns = emptyMap(), current = StudyPlanResponse(listOf(
            ScheduleRow("study-1", "2031/03/03/10/00", "2031/03/03/18/00", "지난 일정"))))
        val initial = listOf(old, plan(2).copy(isDemo = true, checkIns = emptyMap()), plan(3).copy(isDemo = true, checkIns = emptyMap()))
        val store = Store(source.copy(plans = initial))
        val reader = Reader().apply { outcome = CalendarReadOutcome.Loaded(CalendarBusySnapshot(emptyList(), 0, 0,
            listOf(CalendarOccurrence("old-phone", null, day.atTime(10, 0), day.atTime(18, 0), false)))) }
        val vm = model(store, reader, now = day.atTime(17, 0))
        advanceUntilIdle()
        vm.startConflictBatch(initial.map { it.ordinal to "study-1" })
        val staged = vm.conflictBatch.first { it?.ready == true }!!
        assertEquals(setOf(1 to "study-1"), staged.unresolved)
        assertEquals(1, staged.edits.size)
        assertEquals(initial, vm.plans.value)
        vm.confirmConflictBatch(); advanceUntilIdle()
        assertTrue(vm.conflictBatch.value!!.completed)
        assertEquals(old, vm.plans.value.first())
    }

    @Test fun batchReleasesOtherPlanSlotsBeforeSavingDependentMoves() = runTest(dispatcher) {
        for (failDependent in listOf(false, true)) {
            val one = plan(1).copy(checkIns = emptyMap(), original = request.copy(examDate = "2031/03/04/00/00",
                weeklyAvailability = mapOf("monday" to listOf(TimeWindow("18:00", "21:00")))),
                current = StudyPlanResponse(listOf(ScheduleRow("study-1", "2031/03/03/18/00", "2031/03/03/20/00", "긴 학습"))))
            val two = plan(2).copy(checkIns = emptyMap(), original = request.copy(examDate = "2031/03/04/00/00",
                weeklyAvailability = mapOf("monday" to listOf(TimeWindow("19:00", "20:00"), TimeWindow("21:00", "23:00")))),
                current = StudyPlanResponse(listOf(ScheduleRow("study-1", "2031/03/03/19/00", "2031/03/03/20/00", "짧은 학습"))))
            val initial = listOf(one, two)
            var server = initial
            val calls = mutableListOf<Int>()
            val edits = object : PlanEditRepository by UnavailablePlanEdit {
                override suspend fun moveSessions(plan: SessionPlan, moves: List<CalendarTimeEdit>, confirmOutside: Boolean,
                    confirmExternal: Boolean, busy: List<BusyInterval>): PlanEditOutcome<StudyPlanResponse> {
                    calls += plan.ordinal
                    if (failDependent && plan.ordinal == 1) return PlanEditOutcome.Failure(ApiError.Connection)
                    val candidate = plansAfterTimeEdits(server, moves)
                    val rows = candidate.flatMap { PlanGrouping.sessions(it.current.schedules) }
                    assertTrue(rows[0].end <= rows[1].start || rows[1].end <= rows[0].start)
                    server = candidate
                    return PlanEditOutcome.Success(candidate.single { it.ordinal == plan.ordinal }.current)
                }
            }
            val reader = Reader().apply { outcome = CalendarReadOutcome.Loaded(CalendarBusySnapshot(emptyList(), 0, 0,
                listOf(CalendarOccurrence("phone", null, day.atTime(18, 0), day.atTime(19, 0), false)))) }
            val vm = model(Store(source.copy(plans = initial)), reader, now = day.atTime(17, 0), edits = edits)
            advanceUntilIdle()
            vm.startConflictBatch(listOf(1 to "study-1", 2 to "study-1"))
            val preview = vm.conflictBatch.first { it?.ready == true }!!
            assertTrue(preview.unresolved.isEmpty())
            assertTrue(calls.isEmpty())
            vm.confirmConflictBatch(); advanceUntilIdle()
            assertEquals(listOf(2, 1), calls)
            assertEquals(!failDependent, vm.conflictBatch.value!!.completed)
            if (failDependent) assertEquals(1, vm.conflictBatch.value!!.applied)
        }
    }

    @Test fun batchExcludesEndedSchedulesBeforeCountingTargets() = runTest(dispatcher) {
        val original = source.copy(plans = source.plans.map { it.copy(isDemo = true) })
        val store = Store(original)
        val vm = model(store, Reader(), now = day.atTime(19, 0))
        advanceUntilIdle()
        val before = vm.plans.value.toList()
        vm.startConflictBatch(listOf(1 to "study-1", 2 to "study-1"))
        val result = vm.conflictBatch.first { it?.ready == true }!!
        assertTrue(result.targets.isEmpty())
        assertTrue(result.edits.isEmpty())
        assertTrue(result.unresolved.isEmpty())
        assertEquals(before, vm.plans.value)
    }

    @Test fun calendarSelectionOnlyAppliesOnConfirmAndReopensWithTheSavedSelection() = runTest(dispatcher) {
        val reader = Reader()
        val vm = model(Store(PlanSnapshot.EMPTY), reader)
        advanceUntilIdle()
        vm.openCalendarSync(); advanceUntilIdle()
        assertEquals(setOf(1L, 2L), vm.calendarSync.value!!.selected)
        vm.toggleSyncCalendar(1)
        assertNull(reader.selected)
        vm.closeCalendarSync()
        assertTrue(reader.selections.isEmpty())
        vm.openCalendarSync(); advanceUntilIdle()
        vm.toggleSyncCalendar(2)
        vm.confirmCalendarSync(); advanceUntilIdle()
        assertEquals(setOf(1L), reader.selected)
        assertNull(vm.calendarSync.value)
        vm.openCalendarSync(); advanceUntilIdle()
        assertEquals(setOf(1L), vm.calendarSync.value!!.selected)
    }

    @Test fun calendarSelectionHandlesDeniedPermissionCanceledListsAndFailedApply() = runTest(dispatcher) {
        val reader = Reader().apply { listOutcome = CalendarListOutcome.PermissionMissing }
        val vm = model(Store(PlanSnapshot.EMPTY), reader)
        advanceUntilIdle()
        vm.openCalendarSync(); advanceUntilIdle()
        assertTrue(vm.calendarSync.value!!.needsPermission)
        vm.confirmCalendarSync()
        assertTrue(reader.selections.isEmpty())
        reader.listOutcome = CalendarListOutcome.Loaded(listOf(CalendarDestination(1, "개인")))
        reader.listGate = CompletableDeferred()
        vm.openCalendarSync(); runCurrent()
        vm.closeCalendarSync()
        reader.listGate!!.complete(Unit); advanceUntilIdle()
        assertNull(vm.calendarSync.value)
        reader.selectGate = CompletableDeferred()
        reader.selectionResult = false
        vm.openCalendarSync(); advanceUntilIdle()
        vm.confirmCalendarSync(); runCurrent()
        assertTrue(vm.calendarSync.value!!.applying)
        vm.closeCalendarSync(); vm.confirmCalendarSync(); vm.toggleSyncCalendar(1)
        assertTrue(vm.calendarSync.value!!.applying)
        assertEquals(1, reader.selections.size)
        reader.selectGate!!.complete(Unit); advanceUntilIdle()
        assertNotNull(vm.calendarSync.value!!.error)
        assertNull(reader.selected)
    }

    private fun TestScope.creation(vm: PlanFormViewModel) {
        advanceUntilIdle()
        vm.selectCertification(Certifications.all.first().id)
        vm.setExamDate(day.plusWeeks(6))
        vm.setLevel(CurrentLevel.INTERMEDIATE)
        vm.loadQuestions()
        advanceUntilIdle()
        TestFixtures.publicQuestions().forEach { vm.answer(it.id, it.correctAnswer) }
        vm.setDayEnabled(Weekday.MONDAY, true)
    }
    private fun TestScope.replace(vm: PlanFormViewModel) {
        assertTrue(vm.regenerationBlockReason(1), vm.startRegeneration(1))
        assertTrue(vm.confirmRegeneration())
        vm.onConflictPermission(true)
        advanceUntilIdle()
    }

    @Test fun generationAvoidsOtherVisiblePlansWithoutSendingTheirTitles() = runTest(dispatcher) {
        val planning = Planning()
        val vm = model(Store(source.copy(creationDraft = null)), Reader(), planning)
        creation(vm)
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        val busy = planning.requests.single().busySchedules
        assertEquals(1, busy.size) // Both active plans occupy the same interval.
        assertEquals(rows.single().startDate, busy.single().startDate)
        assertEquals(rows.single().endDate, busy.single().endDate)
        assertTrue(busy.single().topic.isEmpty())
        assertNotNull(busy.single().scheduleId.toLongOrNull())
    }

    @Test fun firstWeekBrushStrokeCreatesOverrideAtomically() = runTest(dispatcher) {
        val vm = model(Store(PlanSnapshot.EMPTY), Reader())
        creation(vm)
        val base = vm.form.value.availability
        val changes = mapOf(Weekday.TUESDAY to listOf(WindowSpec(java.time.LocalTime.of(20, 0), 30)))
        assertTrue(vm.setDayWindows(day, changes))
        assertEquals(base, vm.form.value.availability)
        assertEquals(changes.getValue(Weekday.TUESDAY), vm.form.value.availabilityOverrides.getValue(day).getValue(Weekday.TUESDAY).windows())
        assertEquals(base[Weekday.MONDAY], vm.form.value.availabilityOverrides.getValue(day)[Weekday.MONDAY])
    }

    @Test fun aPlanMadeLaterOnItsStartDateIsPlannedFromTheNextFiveMinuteMark() = runTest(dispatcher) {
        for ((now, sent) in listOf(day.atTime(17, 9) to "2031/03/03/17/10", day.atTime(17, 10) to "2031/03/03/17/15",
                day.minusDays(1).atTime(23, 0) to "2031/03/03/00/00")) {
            val planning = Planning()
            val vm = model(Store(PlanSnapshot.EMPTY), Reader(), planning, now = now)
            creation(vm)
            assertTrue(vm.generate())
            assertTrue(vm.continueGenerationWithoutCalendar(vm.calendarConflict.value!!.id))
            advanceUntilIdle()
            assertEquals(sent, planning.requests.single().preparationStart)
            assertEquals(sent, vm.plans.value.single().original.preparationStart)
        }
    }

    @Test fun creationWithoutPermissionSendsRetainedImportOnceWithoutReading() = runTest(dispatcher) {
        for (imported in listOf(false, true)) {
            val reader = Reader().apply { outcome = busy() }
            val planning = Planning()
            val vm = model(Store(PlanSnapshot.EMPTY), reader, planning)
            creation(vm)
            if (imported) {
                assertTrue(vm.startCalendarRead())
                vm.onCalendarReadPermission(true)
                advanceUntilIdle()
            }
            val retained = vm.form.value.busySchedules
            reader.calls = 0
            assertTrue(vm.generate())
            val id = vm.calendarConflict.value!!.id
            assertFalse(vm.continueGenerationWithoutCalendar(id + 1))
            assertTrue(vm.continueGenerationWithoutCalendar(id))
            assertFalse(vm.continueGenerationWithoutCalendar(id))
            assertNull(vm.calendarConflict.value)
            advanceUntilIdle()
            assertEquals(0, reader.calls)
            assertEquals(retained, planning.requests.single().busySchedules)
        }
    }

    @Test fun replacementWithoutPermissionSendsOriginalBusyRowsOnceWithoutReading() = runTest(dispatcher) {
        val retained = (busy() as CalendarReadOutcome.Loaded).snapshot.schedules
        val original = source.copy(plans = source.plans.map { it.copy(original = it.original.copy(busySchedules = retained)) })
        val reader = Reader()
        val planning = Planning()
        val vm = model(Store(original), reader, planning)
        advanceUntilIdle()
        assertTrue(vm.startRegeneration(1))
        assertTrue(vm.confirmRegeneration())
        val id = vm.calendarConflict.value!!.id
        assertTrue(vm.continueGenerationWithoutCalendar(id))
        assertFalse(vm.continueGenerationWithoutCalendar(id))
        assertEquals(ConflictPhase.Generating, vm.calendarConflict.value!!.phase)
        advanceUntilIdle()
        assertEquals(0, reader.calls)
        assertEquals(listOf(ScheduleRow("1", "2031/03/03/18/00", "2031/03/03/19/30")), planning.requests.single().busySchedules)
    }

    @Test fun generationReadRetryWithoutPermissionStaysUncheckedWithoutDispatch() = runTest(dispatcher) {
        val reader = Reader().apply { outcome = CalendarReadOutcome.Unavailable }
        val planning = Planning()
        val vm = model(Store(PlanSnapshot.EMPTY), reader, planning)
        creation(vm)
        assertTrue(vm.generate())
        vm.onConflictPermission(true)
        advanceUntilIdle()
        assertEquals(ConflictPhase.Unchecked, vm.calendarConflict.value!!.phase)
        reader.calls = 0
        vm.retryCalendarConflict()
        val id = vm.calendarConflict.value!!.id
        assertFalse(vm.continueGenerationWithoutCalendar(id))
        vm.onConflictPermission(false, id)
        advanceUntilIdle()
        assertEquals(ConflictPhase.Unchecked, vm.calendarConflict.value!!.phase)
        assertEquals(CalendarReadOutcome.PermissionMissing, vm.calendarConflict.value!!.outcome)
        assertEquals(0, reader.calls)
        assertTrue(planning.requests.isEmpty())
    }

    @Test fun exportWithoutReadPermissionStillUsesThePermissionPrompt() = runTest(dispatcher) {
        val reader = Reader().apply { outcome = CalendarReadOutcome.Unavailable }
        val planning = Planning()
        val writer = Writer()
        val vm = model(Store(source), reader, planning, writer)
        advanceUntilIdle()
        assertTrue(vm.startCalendarExport(1))
        assertTrue(vm.calendarPermissionPrompted())
        assertEquals(CalendarExportPhase.AwaitingPermission, vm.calendarExport.value!!.phase)
        vm.onCalendarPermission(true)
        advanceUntilIdle()
        vm.chooseCalendar(writer.destination)
        vm.reviewCalendarExport()
        advanceUntilIdle()
        vm.retryCalendarConflict()
        val id = vm.calendarConflict.value!!.id
        assertFalse(vm.continueGenerationWithoutCalendar(id))
        assertTrue(vm.conflictPermissionPrompted())
        assertEquals(ConflictPhase.AwaitingPermission, vm.calendarConflict.value!!.phase)
        vm.onConflictPermission(false, id)
        advanceUntilIdle()
        assertEquals(ConflictPhase.Unchecked, vm.calendarConflict.value!!.phase)
        assertEquals(1, reader.calls)
        assertTrue(planning.requests.isEmpty())
        assertEquals(0, writer.calls)
    }

    @Test fun importedCreationConflictsSkipReviewAndSendTheCompleteFreshSnapshot() = runTest(dispatcher) {
        val imported = (busy() as CalendarReadOutcome.Loaded).snapshot
        val reader = Reader().apply { outcome = CalendarReadOutcome.Loaded(imported) }
        val planning = Planning()
        val vm = model(Store(PlanSnapshot.EMPTY), reader, planning)
        creation(vm)
        vm.startCalendarRead()
        vm.onCalendarReadPermission(true)
        advanceUntilIdle()
        val fresh = imported.copy(schedules = imported.schedules + ScheduleRow("8", "2031/03/04/10/00", "2031/03/04/11/00", "외부 일정"))
        reader.outcome = CalendarReadOutcome.Loaded(fresh)
        assertTrue(vm.generate())
        vm.onConflictPermission(true)
        advanceUntilIdle()
        assertNull(vm.calendarConflict.value)
        assertEquals(fresh.schedules, planning.requests.single().busySchedules)
        assertEquals(3, reader.calls)
    }

    @Test fun importedAndNewCreationConflictsStillRequireReview() = runTest(dispatcher) {
        val imported = (busy() as CalendarReadOutcome.Loaded).snapshot
        val reader = Reader().apply { outcome = CalendarReadOutcome.Loaded(imported) }
        val planning = Planning()
        val vm = model(Store(PlanSnapshot.EMPTY), reader, planning)
        creation(vm)
        vm.startCalendarRead()
        vm.onCalendarReadPermission(true)
        advanceUntilIdle()
        val extra = CalendarOccurrence("new", null, day.atTime(18, 45), day.atTime(19, 15), false)
        reader.outcome = CalendarReadOutcome.Loaded(imported.copy(
            schedules = imported.schedules + ScheduleRow("8", "2031/03/03/18/45", "2031/03/03/19/15", "외부 일정"),
            occurrences = imported.occurrences + extra,
        ))
        vm.generate()
        vm.onConflictPermission(true)
        advanceUntilIdle()
        assertEquals(ConflictPhase.Review, vm.calendarConflict.value!!.phase)
        assertEquals(2, vm.calendarConflict.value!!.conflicts.matches.size)
        assertTrue(planning.requests.isEmpty())
    }

    @Test fun replacementConflictsMatchingOriginalRowsStillRequireReview() = runTest(dispatcher) {
        val imported = (busy() as CalendarReadOutcome.Loaded).snapshot
        val original = source.copy(plans = source.plans.map { it.copy(original = it.original.copy(busySchedules = imported.schedules)) })
        val reader = Reader().apply { outcome = CalendarReadOutcome.Loaded(imported) }
        val planning = Planning()
        val vm = model(Store(original), reader, planning)
        advanceUntilIdle()
        replace(vm)
        assertEquals(ConflictPhase.Review, vm.calendarConflict.value!!.phase)
        assertTrue(planning.requests.isEmpty())
    }

    @Test fun changedFinalReadOfImportedConflictsRequiresReviewBeforeDispatch() = runTest(dispatcher) {
        val reader = Reader().apply { outcome = busy() }
        val planning = Planning()
        val vm = model(Store(PlanSnapshot.EMPTY), reader, planning)
        creation(vm)
        vm.startCalendarRead()
        vm.onCalendarReadPermission(true)
        advanceUntilIdle()
        reader.outcomes.addAll(listOf(busy(), busy("changed", 1)))
        vm.generate()
        vm.onConflictPermission(true)
        advanceUntilIdle()
        assertEquals(ConflictPhase.Review, vm.calendarConflict.value!!.phase)
        assertTrue(planning.requests.isEmpty())
    }

    @Test fun creationReviewEditAndFinalChangedOccurrenceNeverSendStaleConsent() = runTest(dispatcher) {
        val reader = Reader().apply { outcome = busy() }
        val planning = Planning()
        val vm = model(Store(PlanSnapshot.EMPTY), reader, planning)
        creation(vm)
        val form = vm.form.value
        assertTrue(vm.generate())
        assertEquals(0, reader.calls)
        vm.onConflictPermission(true)
        advanceUntilIdle()
        assertEquals(ConflictPhase.Review, vm.calendarConflict.value!!.phase)
        assertTrue(planning.requests.isEmpty())
        vm.showConflictDetails()
        assertTrue(vm.calendarConflict.value!!.conflicts.matches.all { it.target.scheduleId == null })
        assertFalse(vm.continueCalendarConflict())
        vm.showConflictSummary()
        reader.outcome = busy("changed", 1)
        assertTrue(vm.continueCalendarConflict())
        advanceUntilIdle()
        assertTrue(planning.requests.isEmpty())
        assertEquals(form, vm.form.value)
        assertTrue(vm.continueCalendarConflict())
        assertFalse(vm.continueCalendarConflict())
        advanceUntilIdle()
        assertEquals(1, planning.requests.size)
        assertEquals((reader.outcome as CalendarReadOutcome.Loaded).snapshot.schedules, planning.requests.single().busySchedules)
        assertEquals(form.questions.map { it.id }, planning.requests.single().assessmentResults.results.map { it.problemId })
    }

    @Test fun changedInputAndDelayedReadDiscardTheWholeEarlierReview() = runTest(dispatcher) {
        val reader = Reader().apply { outcome = busy(); gate = CompletableDeferred() }
        val planning = Planning()
        val vm = model(Store(PlanSnapshot.EMPTY), reader, planning)
        creation(vm)
        assertTrue(vm.generate())
        vm.onConflictPermission(true)
        runCurrent()
        vm.setExamDate(day.plusWeeks(8))
        reader.gate!!.complete(Unit)
        advanceUntilIdle()
        assertNull(vm.calendarConflict.value)
        assertTrue(planning.requests.isEmpty())
        reader.gate = null
        assertTrue(vm.generate())
        vm.onConflictPermission(true)
        advanceUntilIdle()
        vm.cancelCalendarConflict()
        assertTrue(planning.requests.isEmpty())
        assertEquals(day.plusWeeks(8), vm.form.value.examDate)
    }

    @Test fun unavailableGenerationRetainsImportedRowsAndNetworkRetryChecksAgain() = runTest(dispatcher) {
        val reader = Reader().apply { outcome = busy() }
        val planning = Planning().apply { fail = true }
        val vm = model(Store(PlanSnapshot.EMPTY), reader, planning)
        creation(vm)
        assertTrue(vm.startCalendarRead())
        vm.onCalendarReadPermission(true)
        advanceUntilIdle()
        val retained = vm.form.value.busySchedules
        reader.outcome = CalendarReadOutcome.Unavailable
        assertTrue(vm.generate())
        vm.onConflictPermission(true)
        advanceUntilIdle()
        assertEquals(ConflictPhase.Unchecked, vm.calendarConflict.value!!.phase)
        assertTrue(planning.requests.isEmpty())
        assertTrue(vm.continueCalendarConflict(unchecked = true))
        advanceUntilIdle()
        assertEquals(retained, planning.requests.single().busySchedules)
        planning.fail = false
        val changed = (busy("new") as CalendarReadOutcome.Loaded).snapshot
        reader.outcome = CalendarReadOutcome.Loaded(changed.copy(
            schedules = changed.schedules.map { it.copy(startDate = "2031/03/03/18/31") },
            occurrences = changed.occurrences.map { it.copy(start = it.start.plusMinutes(1)) },
        ))
        vm.retryGeneration()
        vm.onConflictPermission(true)
        advanceUntilIdle()
        assertEquals(1, planning.requests.size)
        assertTrue(vm.continueCalendarConflict())
        advanceUntilIdle()
        assertEquals(2, planning.requests.size)
    }

    @Test fun revokedPermissionDuringGenerationReadRequiresExplicitUncheckedConsent() = runTest(dispatcher) {
        val reader = Reader().apply { outcome = CalendarReadOutcome.PermissionMissing }
        val planning = Planning()
        val vm = model(Store(PlanSnapshot.EMPTY), reader, planning)
        creation(vm)
        vm.generate()
        vm.onConflictPermission(true)
        advanceUntilIdle()
        assertEquals(1, reader.calls)
        assertEquals(ConflictPhase.Unchecked, vm.calendarConflict.value!!.phase)
        vm.continueCalendarConflict(true)
        advanceUntilIdle()
        assertEquals(1, planning.requests.size)
        assertTrue(planning.requests.single().busySchedules.isEmpty())
    }

    @Test fun replacementRetainsOldReportsUntilExactCandidateCommitsAndNeverConsumesSeparateDraft() = runTest(dispatcher) {
        val store = Store(source)
        val reader = Reader()
        val planning = Planning()
        val vm = model(store, reader, planning)
        advanceUntilIdle()
        store.fail = true
        replace(vm)
        assertEquals(source.plans, vm.plans.value)
        assertEquals(source, store.snapshot)
        assertEquals(ConflictPhase.Unsaved, vm.calendarConflict.value!!.phase)
        assertEquals(1, planning.requests.size)
        assertEquals(request.copy(busySchedules = listOf(ScheduleRow("1", rows.single().startDate, rows.single().endDate))), planning.requests.single())
        val candidate = store.attempts.single()
        assertEquals(source.plans[1], candidate.plans[1])
        assertEquals(draft, candidate.creationDraft)
        assertTrue(candidate.plans[0].checkIns.isEmpty())
        store.gate = CompletableDeferred()
        vm.retrySave()
        vm.retrySave()
        runCurrent()
        assertEquals(ConflictPhase.Saving, vm.calendarConflict.value!!.phase)
        assertEquals(2, store.attempts.size)
        store.gate!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(source.plans, vm.plans.value)
        store.gate = null
        store.fail = false
        vm.retrySave()
        advanceUntilIdle()
        assertTrue(store.attempts.all { it == candidate })
        assertEquals(candidate, store.snapshot)
        assertEquals(candidate.plans, vm.plans.value)
        assertEquals(1, planning.requests.size)
        assertEquals(2, reader.calls)
        assertEquals(0, questionCalls)
        val restored = model(store, Reader())
        advanceUntilIdle()
        assertEquals(candidate.plans, restored.plans.value)
        assertEquals(draft, restored.committedDraft.value)
        assertNull(restored.calendarConflict.value)
    }

    @Test fun failedClosedReportOnAnotherPlanBlocksEveryRegenerationEntryUntilOriginalRetrySucceeds() = runTest(dispatcher) {
        val store = Store(source)
        val reader = Reader()
        val planning = Planning()
        val vm = model(store, reader, planning)
        advanceUntilIdle()
        assertTrue(vm.startCheckIn(2, "study-1"))
        vm.chooseCheckInStatus(StudyCheckInStatus.Missed)
        store.fail = true
        assertTrue(vm.saveCheckIn())
        assertFalse(vm.startRegeneration(1))
        advanceUntilIdle()
        val pending = store.attempts.single()
        val editor = vm.checkIn.value
        assertEquals(CheckInSave.Unsaved, editor!!.save)
        assertFalse(vm.startRegeneration(1))
        assertFalse(vm.confirmRegeneration())
        vm.retryGeneration()
        assertEquals(editor, vm.checkIn.value)
        vm.closeCheckIn()
        assertFalse(vm.startRegeneration(1))
        vm.retrySave()
        advanceUntilIdle()
        assertEquals(pending, store.attempts.last())
        assertFalse(vm.startRegeneration(1))
        assertTrue(planning.requests.isEmpty())
        assertEquals(0, reader.calls)
        store.fail = false
        vm.retrySave()
        advanceUntilIdle()
        assertNull(vm.checkIn.value)
        assertNull(vm.calendarConflict.value)
        assertEquals(pending, store.snapshot)
        replace(vm)
        assertEquals(pending.plans[1], store.snapshot.plans[1])
        assertEquals(draft, store.snapshot.creationDraft)
    }

    @Test fun replacementRetriesLeaveUnrelatedSavedMoveAndReportFeedbackUntouchedEvenWhenCleared() = runTest(dispatcher) {
        val store = Store(source)
        val reader = Reader()
        val planning = Planning()
        val vm = model(store, reader, planning)
        advanceUntilIdle()
        assertTrue(vm.selectPlan(2))
        vm.selectFailedSession("study-1")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        val feedback = vm.adjustment.value
        assertEquals(MoveSave.Saved, (feedback.state as AdjustmentState.Success).save)
        assertTrue(vm.startCheckIn(2, "study-1"))
        vm.chooseCheckInStatus(StudyCheckInStatus.Partly)
        vm.setCheckInPercentText("12")
        assertTrue(vm.saveCheckIn())
        advanceUntilIdle()
        val report = vm.checkIn.value
        assertEquals(CheckInSave.Saved, report!!.save)
        store.fail = true
        replace(vm)
        assertEquals(feedback, vm.adjustment.value)
        assertEquals(report, vm.checkIn.value)
        store.gate = CompletableDeferred()
        vm.retrySave()
        runCurrent()
        assertEquals(feedback, vm.adjustment.value)
        assertEquals(report, vm.checkIn.value)
        vm.closeCheckIn()
        vm.selectFailedSession("study-1")
        store.gate!!.complete(Unit)
        advanceUntilIdle()
        assertNull(vm.checkIn.value)
        assertEquals(feedback, vm.adjustment.value)
        vm.cancelCalendarConflict()
        vm.selectFailedSession("study-1")
        store.gate = null
        store.fail = false
        vm.retrySave()
        advanceUntilIdle()
        assertNull(vm.calendarConflict.value)
        assertNull(vm.checkIn.value)
        assertEquals(AdjustmentState.Idle, vm.adjustment.value.state)
        assertEquals(draft, store.snapshot.creationDraft)
        assertEquals(1, planning.requests.size)
    }

    @Test fun exportOverrideNeedsFinalConfirmationAndChangedSameCountForcesFreshReview() = runTest(dispatcher) {
        val reader = Reader().apply { outcome = busy() }
        val planning = Planning()
        val writer = Writer()
        val vm = model(Store(source), reader, planning, writer)
        advanceUntilIdle()
        assertTrue(vm.startCalendarExport(1))
        vm.onCalendarPermission(true)
        advanceUntilIdle()
        vm.chooseCalendar(writer.destination)
        vm.reviewCalendarExport()
        advanceUntilIdle()
        assertEquals(ConflictKind.Export, vm.calendarConflict.value!!.kind)
        vm.showConflictDetails()
        assertEquals("study-1", vm.calendarConflict.value!!.conflicts.matches.single().target.scheduleId)
        vm.showConflictSummary()
        vm.continueCalendarConflict()
        assertTrue(vm.calendarExport.value!!.phase is CalendarExportPhase.Confirming)
        assertEquals(0, writer.calls)
        reader.outcome = busy("edited", 1)
        assertTrue(vm.confirmCalendarExport())
        assertFalse(vm.confirmCalendarExport())
        advanceUntilIdle()
        assertEquals(0, writer.calls)
        assertEquals(ConflictPhase.Review, vm.calendarConflict.value!!.phase)
        vm.continueCalendarConflict()
        assertTrue(vm.confirmCalendarExport())
        advanceUntilIdle()
        assertEquals(1, writer.calls)
        assertTrue(planning.requests.isEmpty())
        assertEquals(CalendarReadWindow(day, day.plusDays(1)), reader.windows.first())
    }

    @Test fun exportRegenerationLeavesCopyAndCancellationKeepsAllData() = runTest(dispatcher) {
        val reader = Reader().apply { outcome = busy() }
        val planning = Planning()
        val writer = Writer()
        val store = Store(source)
        val vm = model(store, reader, planning, writer)
        advanceUntilIdle()
        vm.startCalendarExport(1)
        vm.onCalendarPermission(true)
        advanceUntilIdle()
        vm.chooseCalendar(writer.destination)
        vm.reviewCalendarExport()
        advanceUntilIdle()
        assertTrue(vm.regenerationBlockReason(1), vm.startRegeneration(1))
        assertNull(vm.calendarExport.value)
        assertEquals(ConflictPhase.ReplacementConsent, vm.calendarConflict.value!!.phase)
        vm.cancelCalendarConflict()
        assertEquals(source, store.snapshot)
        assertTrue(planning.requests.isEmpty())
        assertEquals(0, writer.calls)
    }

    @Test fun failedMoveOnAnotherPlanRetainsItsExactRetryEvenAfterTheResultCloses() = runTest(dispatcher) {
        val store = Store(source)
        val reader = Reader()
        val planning = Planning()
        val vm = model(store, reader, planning)
        advanceUntilIdle()
        vm.selectPlan(2)
        vm.selectFailedSession("study-1")
        // The preflight succeeds. Only the outcome and its first retry fail.
        store.failingAttempts += setOf(2, 3)
        vm.submitAdjustment()
        advanceUntilIdle()
        assertEquals(MoveSave.Unsaved, (vm.adjustment.value.state as AdjustmentState.Success).save)
        val candidate = store.attempts.last()
        assertFalse(vm.startRegeneration(1))
        vm.selectFailedSession("study-1")
        assertEquals(AdjustmentState.Idle, vm.adjustment.value.state)
        assertFalse(vm.startRegeneration(1))
        vm.retrySave()
        advanceUntilIdle()
        assertEquals(candidate, store.attempts.last())
        assertEquals(AdjustmentState.Idle, vm.adjustment.value.state)
        assertFalse(vm.startRegeneration(1))
        store.fail = false
        vm.retrySave()
        advanceUntilIdle()
        assertEquals(AdjustmentState.Idle, vm.adjustment.value.state)
        assertEquals(candidate, store.snapshot)
        assertEquals(0, reader.calls)
        replace(vm)
        assertEquals(candidate.plans[1], store.snapshot.plans[1])
        assertEquals(draft, store.snapshot.creationDraft)
        assertEquals(1, planning.requests.size)
    }

    @Test fun transitionalReadyStorageCannotBypassAnUnresolvedParticipantOrPendingSnapshot() = runTest(dispatcher) {
        val store = Store(source)
        val reader = Reader()
        val vm = model(store, reader)
        advanceUntilIdle()
        vm.startCheckIn(2, "study-1")
        vm.chooseCheckInStatus(StudyCheckInStatus.Missed)
        store.fail = true
        vm.saveCheckIn()
        advanceUntilIdle()
        val field = PlanFormViewModel::class.java.getDeclaredField("_storage").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val storage = field.get(vm) as kotlinx.coroutines.flow.MutableStateFlow<PlanStorage>
        storage.value = PlanStorage.Ready
        assertFalse(vm.startRegeneration(1))
        vm.closeCheckIn()
        assertFalse(vm.startRegeneration(1))
        assertEquals(0, reader.calls)
        assertEquals(1, store.attempts.size)
    }

    @Test fun unavailableExportNeedsExplicitUncheckedAndPermissionFailureCannotOverride() = runTest(dispatcher) {
        val reader = Reader().apply { outcome = CalendarReadOutcome.PermissionMissing }
        val writer = Writer()
        val vm = model(Store(source), reader, writer = writer)
        advanceUntilIdle()
        vm.startCalendarExport(1)
        vm.onCalendarPermission(true)
        advanceUntilIdle()
        vm.chooseCalendar(writer.destination)
        vm.reviewCalendarExport()
        advanceUntilIdle()
        assertEquals(ConflictPhase.Unchecked, vm.calendarConflict.value!!.phase)
        assertFalse(vm.continueCalendarConflict(true))
        assertEquals(0, writer.calls)
        reader.outcome = CalendarReadOutcome.Unavailable
        vm.retryCalendarConflict()
        vm.onConflictPermission(true)
        advanceUntilIdle()
        assertTrue(vm.continueCalendarConflict(true))
        assertEquals(0, writer.calls)
        assertTrue(vm.confirmCalendarExport())
        advanceUntilIdle()
        assertEquals(1, writer.calls)
    }

    @Test fun failedReplacementKeepsActualBytesUntilRetryAndFreshCodecRestore() = runTest(dispatcher) {
        val disk = MemoryPlanBytes()
        val bytes = BytesPlanStore(disk, PlanStorageScope.of(false, "http://test.invalid/api/v1"), dispatcher)
        assertTrue(bytes.load() is PlanStoreLoad.Loaded)
        assertTrue(bytes.save(source))
        val old = disk.committed!!.copyOf()
        val reader = Reader()
        val planning = Planning()
        val vm = model(bytes, reader, planning)
        advanceUntilIdle()
        assertEquals(PlanStorage.Ready, vm.storage.value)
        assertEquals(source.plans, vm.plans.value)
        disk.failWrites = true
        replace(vm)
        assertArrayEquals(old, disk.committed)
        assertEquals(source.plans, vm.plans.value)
        disk.failWrites = false
        vm.retrySave()
        advanceUntilIdle()
        val freshStore = BytesPlanStore(MemoryPlanBytes(disk.committed), PlanStorageScope.of(false, "http://test.invalid/api/v1"), dispatcher)
        val restored = (freshStore.load() as PlanStoreLoad.Loaded).snapshot
        assertEquals(vm.plans.value, restored.plans)
        assertEquals(source.plans[1], restored.plans[1])
        assertEquals(draft, restored.creationDraft)
        assertTrue(restored.plans[0].checkIns.isEmpty())
        assertEquals(1, planning.requests.size)
    }

    @Test fun aLatePermissionAnswerCannotAuthorizeANewerActionAndWindowEditsInvalidateReview() = runTest(dispatcher) {
        val reader = Reader().apply { outcome = busy() }
        val planning = Planning()
        val vm = model(Store(PlanSnapshot.EMPTY), reader, planning)
        creation(vm)
        vm.generate()
        val oldId = vm.calendarConflict.value!!.id
        vm.conflictPermissionPrompted()
        vm.cancelCalendarConflict()
        vm.generate()
        val newId = vm.calendarConflict.value!!.id
        assertNotEquals(oldId, newId)
        vm.onConflictPermission(true, oldId)
        advanceUntilIdle()
        assertEquals(0, reader.calls)
        assertEquals(ConflictPhase.RequestingPermission, vm.calendarConflict.value!!.phase)
        vm.onConflictPermission(true, newId)
        advanceUntilIdle()
        vm.stepDuration(Weekday.MONDAY, 1)
        assertNull(vm.calendarConflict.value)
        assertFalse(vm.continueCalendarConflict())
        assertTrue(planning.requests.isEmpty())
    }

    @Test fun invalidReplacementResponsePreservesOldBytesReportsAndDraftWithoutASave() = runTest(dispatcher) {
        for (response in listOf(
            StudyPlanResponse(rows, scheduleCsvFile = "old-1"),
            StudyPlanResponse(rows + rows, scheduleCsvFile = "new-1"),
            StudyPlanResponse(rows + ScheduleRow("external-1", "broken", "2031/03/03/19/00"), scheduleCsvFile = "new-1"),
        )) {
            val store = Store(source)
            val planning = Planning().apply { this.response = response }
            val vm = model(store, Reader(), planning)
            advanceUntilIdle()
            replace(vm)
            assertEquals(source, store.snapshot)
            assertTrue(store.attempts.isEmpty())
            assertEquals(source.plans, vm.plans.value)
            assertEquals(draft, vm.committedDraft.value)
            assertEquals(ConflictPhase.Failed, vm.calendarConflict.value!!.phase)
        }
    }

    @Test fun invalidOriginalIsExplainedWithoutReadQuestionFetchOrReplacement() = runTest(dispatcher) {
        val invalid = source.copy(plans = listOf(source.plans[0].copy(original = request.copy(assessmentResults = AssessmentResults(Certifications.all.first().id, emptyList())))))
        val reader = Reader()
        val planning = Planning()
        val vm = model(Store(invalid), reader, planning)
        advanceUntilIdle()
        assertNotNull(vm.regenerationBlockReason(1))
        assertFalse(vm.startRegeneration(1))
        assertEquals(0, reader.calls)
        assertEquals(0, questionCalls)
        assertTrue(planning.requests.isEmpty())
        assertEquals(invalid.plans, vm.plans.value)
    }
}
