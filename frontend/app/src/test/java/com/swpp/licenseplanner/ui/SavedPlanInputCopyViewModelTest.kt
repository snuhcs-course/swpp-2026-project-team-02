package com.swpp.licenseplanner.ui

import com.swpp.licenseplanner.TestFixtures
import com.swpp.licenseplanner.data.*
import com.swpp.licenseplanner.data.model.*
import com.swpp.licenseplanner.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.After
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

@OptIn(ExperimentalCoroutinesApi::class)
class SavedPlanInputCopyViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val today = LocalDate.of(2026, 12, 10)
    private val scope = PlanStorageScope.of(false, "http://test/api/v1")
    private val request = (RequestMapper.map(TestFixtures.completeState().copy(
        preparationStart = today.minusDays(9), examDate = today.plusDays(21),
    )) as MappingResult.Ready).request.copy(availabilityOverrides = AvailabilityWire.overrides(mapOf(
        LocalDate.of(2026, 12, 14) to mapOf(Weekday.MONDAY to listOf(WindowSpec(LocalTime.of(17, 55), 65))),
        LocalDate.of(2026, 12, 21) to emptyMap())))
    private val row = ScheduleRow("study-1", "2026/12/05/18/00", "2026/12/05/19/00", "함수")
    private val first = SessionPlan.register(1, request, StudyPlanResponse(listOf(row), scheduleCsvFile = "plans/original.csv"), false)
        .copy(name = "보존할 계획", checkIns = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Partly, 37)),
            carriedWork = mapOf("study-9" to CarriedWork("함수", 10)))
    private val second = SessionPlan.register(2, request.copy(examDate = "2027/01/15/00/00"),
        StudyPlanResponse(listOf(row), scheduleCsvFile = "plans/second.csv"), false)
    private val disk = MemoryPlanBytes(PlanSnapshotCodec.encode(PlanSnapshot(listOf(first, second), nextOrdinal = 3), scope).encodeToByteArray())

    private class Planning : PlanningRepository {
        val requests = mutableListOf<StudyPlanRequest>()
        var gate: CompletableDeferred<Unit>? = null
        var failure: ApiError? = null
        override suspend fun generate(request: StudyPlanRequest): PlanOutcome {
            requests += request
            gate?.await()
            failure?.let { return PlanOutcome.Failure(it) }
            return PlanOutcome.Success(StudyPlanResponse(listOf(
                ScheduleRow("study-1", "2026/12/12/10/00", "2026/12/12/11/00", "새 학습")), scheduleCsvFile = "plans/new.csv"), false)
        }
    }
    @Before fun before() = Dispatchers.setMain(dispatcher)
    @After fun after() = Dispatchers.resetMain()

    private fun TestScope.open(planning: Planning = Planning()): PlanFormViewModel = PlanFormViewModel(
        object : QuestionRepository { override suspend fun load(certificationId: String): QuestionOutcome = error("saved answers must not reload") },
        planning, object : AdjustmentRepository {
            override suspend fun adjust(input: AdjustmentInput): AdjustmentOutcome = error("source must not be adjusted")
            override suspend fun reload(scheduleCsvFile: String?): ReloadOutcome = error("source must not be reloaded")
        }, today = today, currentDate = { today }, currentMinute = { today.atTime(10, 0) },
        calendarReadRepository = ClearCalendarForTest, planStore = BytesPlanStore(disk, scope, dispatcher),
    ).also { advanceUntilIdle() }

    private fun stored() = (PlanSnapshotCodec.decode(requireNotNull(disk.read()).decodeToString(), scope) as PlanStoreLoad.Loaded).snapshot

    @Test fun relaunchRestoresTheSelectedSavedPlansInputsRatherThanTheLastForm() = runTest(dispatcher) {
        val vm = open()
        assertNull(vm.generatedPlan.value)
        val bytes = disk.read()
        assertNull(vm.inputEditBlockReason(1))
        assertTrue(vm.startInputEdit(2))
        assertEquals(second.original.examDate, WireDateTime.formatDate(vm.form.value.examDate!!))
        assertTrue(vm.startInputEdit(1))
        assertEquals(1, vm.inputEditSource.value)
        assertTrue(vm.restoredInputAnswers.value)
        assertEquals(first.original, (RequestMapper.map(vm.form.value) as MappingResult.Ready).request)
        assertEquals(CreationStep.AVAILABILITY, vm.creationStep.value)
        assertEquals(listOf(first, second), vm.plans.value)
        assertArrayEquals(bytes, disk.read())
    }

    @Test fun generationAppendsASeparatePlanAndKeepsAllOriginalRecordsAcrossRelaunch() = runTest(dispatcher) {
        val planning = Planning()
        val vm = open(planning)
        assertTrue(vm.startInputEdit(1))
        vm.setExamDate(today.plusDays(28))
        vm.setDayStart(Weekday.MONDAY, LocalTime.of(17, 0))
        assertEquals(first, vm.plans.value.first())
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(listOf(1, 2, 3), vm.plans.value.map { it.ordinal })
        assertEquals(listOf(first, second), vm.plans.value.take(2))
        val added = vm.plans.value.last()
        assertEquals("plans/new.csv", added.scheduleCsvFile)
        assertTrue(added.checkIns.isEmpty() && added.carriedWork.isEmpty())
        assertEquals("2027/01/07/00/00", added.original.examDate)
        assertNull(vm.inputEditSource.value)
        assertEquals(listOf(first, second), stored().plans.take(2))
        val relaunched = open()
        assertEquals(vm.plans.value, relaunched.plans.value)
        assertNull(relaunched.generatedPlan.value)
        assertTrue(relaunched.startInputEdit(1))
        assertEquals(first.original.examDate, WireDateTime.formatDate(relaunched.form.value.examDate!!))
    }

    @Test fun failedGenerationAndDiscardingCopiedInputsLeaveSourceRecordsAndDiskAlone() = runTest(dispatcher) {
        val planning = Planning().apply { failure = ApiError.PlanNotFound }
        val vm = open(planning)
        val bytes = disk.read()
        assertTrue(vm.startInputEdit(1))
        vm.setExamDate(today.plusDays(28))
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(listOf(first, second), vm.plans.value)
        assertArrayEquals(bytes, disk.read())
        assertTrue(vm.discardDraft())
        advanceUntilIdle()
        assertEquals(listOf(first, second), stored().plans)
        assertArrayEquals(bytes, disk.read())
    }

    @Test fun anotherCopyCannotReplaceInputsWhileGenerationIsInFlight() = runTest(dispatcher) {
        val planning = Planning().apply { gate = CompletableDeferred() }
        val vm = open(planning)
        assertTrue(vm.startInputEdit(1))
        assertTrue(vm.generateAfterCalendarCheck())
        runCurrent()
        val inputs = vm.form.value
        assertNotNull(vm.inputEditBlockReason(2))
        assertFalse(vm.startInputEdit(2))
        assertEquals(inputs, vm.form.value)
        planning.gate!!.complete(Unit)
        advanceUntilIdle()
    }
}
