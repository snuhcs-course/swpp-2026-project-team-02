package com.swpp.licenseplanner.ui

import com.swpp.licenseplanner.domain.Certifications
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import com.swpp.licenseplanner.data.RequestMapper
import com.swpp.licenseplanner.data.PlanSnapshotCodec
import com.swpp.licenseplanner.data.MappingResult
import com.swpp.licenseplanner.domain.PlanGrouping
import com.swpp.licenseplanner.TestFixtures
import com.swpp.licenseplanner.data.AdjustmentInput
import com.swpp.licenseplanner.data.AdjustmentOutcome
import com.swpp.licenseplanner.data.AdjustmentRepository
import com.swpp.licenseplanner.data.ApiError
import com.swpp.licenseplanner.data.ApiJson
import com.swpp.licenseplanner.data.BytesPlanStore
import com.swpp.licenseplanner.data.DeleteOutcome
import com.swpp.licenseplanner.data.LiveAdjustmentRepository
import com.swpp.licenseplanner.data.LocalPlanStore
import com.swpp.licenseplanner.data.MemoryPlanBytes
import com.swpp.licenseplanner.data.PlanOutcome
import com.swpp.licenseplanner.data.PlanSnapshot
import com.swpp.licenseplanner.data.PlanStorageScope
import com.swpp.licenseplanner.data.PlanStoreLoad
import com.swpp.licenseplanner.data.PlanningRepository
import com.swpp.licenseplanner.data.QuestionOutcome
import com.swpp.licenseplanner.data.QuestionRepository
import com.swpp.licenseplanner.data.ReloadOutcome
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.data.model.TimeWindow
import com.swpp.licenseplanner.domain.CurrentLevel
import com.swpp.licenseplanner.domain.ManualMoveRejection
import com.swpp.licenseplanner.domain.PlanRecovery
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.StudyCheckIn
import com.swpp.licenseplanner.domain.StudyCheckInStatus
import com.swpp.licenseplanner.domain.Weekday
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Saving and restoring the plan collection. A restart is a new view model over the same
 * committed bytes; nothing else survives it. This proves ordering, not Android file durability.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlanPersistenceViewModelTest {
    private fun removed(move: SessionMove) = listOf(RemovedStudySchedule(
        PlanGrouping.sessions(listOf(move.before)).single(),
        PlanGrouping.sessions(listOf(move.after)).single(),
    ))

    private val dispatcher = StandardTestDispatcher()
    private val liveScope = PlanStorageScope.of(demo = false, apiBaseUrl = "http://test/api/v1")

    /** The device's committed bytes, shared by every view model of one test. */
    private val disk = MemoryPlanBytes()

    /** Saves and adjustment calls in the order they happened. */
    private val events = mutableListOf<String>()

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

    private inner class FakeAdjustment(vararg replies: AdjustmentOutcome) : AdjustmentRepository {
        val queue = ArrayDeque(replies.toList())
        val inputs = mutableListOf<AdjustmentInput>()
        var gate: CompletableDeferred<Unit>? = null
        val reloads = ArrayDeque<ReloadOutcome>()
        val deletions = ArrayDeque<DeleteOutcome>()
        var reloadCalls = 0
        var reloadGate: CompletableDeferred<Unit>? = null
        override suspend fun adjust(input: AdjustmentInput): AdjustmentOutcome {
            inputs += input
            events += "adjust ${input.scheduleId}"
            gate?.await()
            return queue.removeFirst()
        }
        override suspend fun reload(scheduleCsvFile: String?): ReloadOutcome {
            reloadCalls++
            events += "reload"
            reloadGate?.await()
            return reloads.removeFirst()
        }
        override suspend fun delete(scheduleCsvFile: String): DeleteOutcome {
            events += "delete $scheduleCsvFile"
            return deletions.removeFirst()
        }
    }

    /** The real byte store with a load gate, per-save gates and failures (1-based save numbers). */
    private inner class ControlledStore(scope: String) : LocalPlanStore {
        private val real = BytesPlanStore(disk, scope, dispatcher)
        var loadGate: CompletableDeferred<Unit>? = null
        val saveGates = mutableMapOf<Int, CompletableDeferred<Unit>>()
        val failingSaves = mutableSetOf<Int>()
        var saves = 0
            private set

        override suspend fun load(): PlanStoreLoad {
            loadGate?.await()
            return real.load()
        }

        override suspend fun save(snapshot: PlanSnapshot): Boolean {
            val number = ++saves
            events += snapshot.inFlightAdjustmentOrdinal?.let { "save unresolved $it" } ?: "save"
            saveGates[number]?.await()
            return number !in failingSaves && real.save(snapshot)
        }
    }

    private val mondayWindows = mapOf("monday" to listOf(TimeWindow("18:00", durationMinutes = 120)))
    private val wednesdayWindows = mapOf("wednesday" to listOf(TimeWindow("18:00", durationMinutes = 60)))
    private val fileA = "license_planner/output/study_plan_a.csv"
    private val fileB = "license_planner/output/study_plan_b.csv"
    private val rowsA = listOf(
        ScheduleRow("study-1", "2026/10/05/18/00", "2026/10/05/19/00", "함수"),
        ScheduleRow("study-2", "2026/10/12/18/00", "2026/10/12/19/00", "차트"),
        ScheduleRow("external-1", "2026/10/06/18/00", "2026/10/06/19/00", ""),
    )
    private val rowsB = listOf(
        ScheduleRow("study-1", "2026/10/07/18/00", "2026/10/07/19/00", "셀 참조"),
        ScheduleRow("study-2", "2026/10/14/18/00", "2026/10/14/19/00", "셀 참조"),
    )
    private val planA = StudyPlanResponse(rowsA, "csv-a", "요약 A", fileA)
    private val planB = StudyPlanResponse(rowsB, "csv-b", "요약 B", fileB)
    private val movedA = rowsA.map { if (it.scheduleId == "study-1") it.copy(startDate = "2026/10/19/18/00", endDate = "2026/10/19/19/00") else it }
    private val adjustedA = StudyPlanResponse(movedA, "csv-a2", null, null)

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    /**
     * Starts a process over [disk]: restores (unless [configure] holds the load) and fills a
     * complete form with Monday 18:00–20:00.
     */
    private fun TestScope.open(
        planning: PlanningRepository = FakePlanning(),
        adjustment: AdjustmentRepository = FakeAdjustment(),
        scope: String = liveScope,
        configure: ControlledStore.() -> Unit = {},
    ): Pair<PlanFormViewModel, ControlledStore> {
        val store = ControlledStore(scope).apply(configure)
        val vm = PlanFormViewModel(FakeQuestions(), planning, adjustment, LocalDate.of(2026, 10, 5), store,
        calendarReadRepository = ClearCalendarForTest,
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
        return vm to store
    }

    private fun PlanFormViewModel.switchToWednesday() {
        setDayEnabled(Weekday.MONDAY, false)
        setDayEnabled(Weekday.WEDNESDAY, true)
    }

    /** Generates A (Monday) then B (Wednesday); both are saved. */
    private fun TestScope.generateAB(vm: PlanFormViewModel) {
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        vm.switchToWednesday()
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(PlanStorage.Ready, vm.storage.value)
    }

    private fun PlanFormViewModel.plan(ordinal: Int) = plans.value.single { it.ordinal == ordinal }

    private fun PlanFormViewModel.select(ordinal: Int, scheduleId: String) {
        assertTrue(selectPlan(ordinal))
        selectFailedSession(scheduleId)
    }

    /** What a new process would restore from [disk] right now. */
    private fun TestScope.restoredNow(scope: String = liveScope): List<SessionPlan> {
        val store = BytesPlanStore(MemoryPlanBytes(disk.committed), scope, dispatcher)
        var result: PlanStoreLoad? = null
        launch { result = store.load() }
        advanceUntilIdle()
        return (result as PlanStoreLoad.Loaded).snapshot.plans
    }

    private fun rowsJson(rows: List<ScheduleRow>) = ApiJson.encodeToString(ListSerializer(ScheduleRow.serializer()), rows)

    private fun adjustedJson(rows: List<ScheduleRow>, target: String) =
        """{"schedules":${rowsJson(rows)},"schedule_csv":"x","action":"rescheduled_study","target_schedule_id":"$target","schedule_csv_file":"$fileA"}"""

    private fun listJson(file: String, rows: List<ScheduleRow>) =
        """{"plans":[{"schedule_csv_file":"$file","schedule_csv_url":"/x.csv","schedules":${rowsJson(rows)}}]}"""

    // --- Restoring and appending ---

    @Test fun restartRestoresPlansInOrderAndAppendsWithANewOrdinal() = runTest(dispatcher) {
        val sameDates = planB.copy(schedules = rowsA.map { it.copy(topic = "다른 주제") }) // same IDs as A
        val (first, _) = open(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(sameDates, false)))
        generateAB(first)
        val saved = first.plans.value

        val planning = FakePlanning(PlanOutcome.Success(planB, false))
        val adjustment = FakeAdjustment()
        val (second, _) = open(planning, adjustment)
        assertEquals(PlanStorage.Ready, second.storage.value)
        assertEquals(saved, second.plans.value)
        assertEquals(mondayWindows, second.plan(1).original.weeklyAvailability)
        assertEquals(wednesdayWindows, second.plan(2).original.weeklyAvailability)
        assertEquals(AdjustmentSelection(), second.adjustment.value)
        assertNull(second.generatedPlan.value)
        assertTrue(planning.requests.isEmpty() && adjustment.inputs.isEmpty() && adjustment.reloadCalls == 0)

        second.switchToWednesday()
        second.stepDuration(Weekday.WEDNESDAY, 1)
        assertTrue(second.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(listOf(1, 2, 3), second.plans.value.map { it.ordinal })
        assertEquals(saved, second.plans.value.take(2)) // form edits never touch A or B
        assertEquals(3, second.generatedPlan.value)

        val (third, _) = open()
        assertEquals(second.plans.value, third.plans.value)
    }

    @Test fun versionOneCollectionIsRestoredUnchangedAndUpgradedOnlyByTheNextSave() = runTest(dispatcher) {
        // Two plans as an earlier build saved them: version 1 with same-day start/end windows.
        val legacyA = TestFixtures.completeState().let { (RequestMapper.map(it) as MappingResult.Ready).request }
            .copy(weeklyAvailability = mapOf("monday" to listOf(TimeWindow("18:00", "20:00"))))
        val legacyB = legacyA.copy(weeklyAvailability = mapOf("wednesday" to listOf(TimeWindow("18:00", "19:00"))))
        val plans = PlanSnapshot(listOf(SessionPlan.register(1, legacyA, planA, false), SessionPlan.register(2, legacyB, planB, false)))
        val current = ApiJson.parseToJsonElement(PlanSnapshotCodec.encode(plans, liveScope)).jsonObject
        val v1 = JsonObject(current - "next_plan_ordinal" + ("version" to JsonPrimitive(1)) + ("entries" to JsonArray(current.getValue("entries").jsonArray.map { entry ->
            val original = entry.jsonObject.getValue("original").jsonObject
            JsonObject(entry.jsonObject - "check_ins" - "kept_conflicts" - "follow_ups" - "carried_work" - "reassessments" + ("original" to JsonObject(original - "availability_overrides")))
        })))
        val legacyBytes = v1.toString().encodeToByteArray()
        disk.committed = legacyBytes.copyOf()

        val (vm, store) = open(FakePlanning(PlanOutcome.Success(planB, false)))
        assertEquals(PlanStorage.Ready, vm.storage.value)
        assertEquals(plans.plans, vm.plans.value)
        assertEquals(0, store.saves)
        assertArrayEquals(legacyBytes, disk.committed)

        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        val saved = ApiJson.parseToJsonElement(disk.committed!!.decodeToString()).jsonObject
        assertEquals(JsonPrimitive(8), saved["version"])
        assertEquals(plans.plans + vm.plan(3), restoredNow())
        assertEquals(mapOf("monday" to listOf(TimeWindow("18:00", "20:00"))), restoredNow()[0].original.weeklyAvailability)
    }

    /** The checked-in version 6 store, rescoped to this test's API target. */
    private fun versionSixBytes(change: (String) -> String = { it }) =
        change(TestFixtures.versionSixPlanStore().replace("live http://10.0.2.2:8765/api/v1/", liveScope)).encodeToByteArray()

    private fun diskSnapshot() = (PlanSnapshotCodec.decode(disk.committed!!.decodeToString(), liveScope) as PlanStoreLoad.Loaded).snapshot

    @Test fun versionSixStoreShowsPercentsKeepsOrdinalsAndTheNextPlanIsNumberNine() = runTest(dispatcher) {
        val legacy = versionSixBytes()
        disk.committed = legacy.copyOf()

        val (vm, store) = open(FakePlanning(PlanOutcome.Success(planB, false)))
        assertEquals(PlanStorage.Ready, vm.storage.value)
        assertEquals(0, store.saves)
        assertArrayEquals(legacy, disk.committed)
        assertEquals(listOf(1, 3, 4), vm.plans.value.map { it.ordinal })
        val shown = listOf("study-1", "study-2", "study-3", "study-4", "study-5").map { vm.plan(1).checkInFor(it) }
        assertEquals(
            listOf(StudyCheckIn(StudyCheckInStatus.Done, 100), StudyCheckIn(StudyCheckInStatus.Partly, 33),
                StudyCheckIn(StudyCheckInStatus.Partly, 99), StudyCheckIn(StudyCheckInStatus.Missed, 0), null),
            shown,
        )
        assertEquals(setOf("study-2"), vm.plan(1).keptConflicts.keys)

        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(listOf(1, 3, 4, 9), vm.plans.value.map { it.ordinal })
        val saved = ApiJson.parseToJsonElement(disk.committed!!.decodeToString()).jsonObject
        assertEquals(JsonPrimitive(8), saved["version"])
        assertEquals(JsonPrimitive(10), saved["next_plan_ordinal"])
        assertEquals(setOf("study-2"), diskSnapshot().plans[0].keptConflicts.keys)
        assertEquals(mapOf("study-5" to 20), diskSnapshot().plans[0].legacyReportMinutes)
    }

    @Test fun absentRowReportStaysHiddenUntilAValidatedReloadRestoresItsRow() = runTest(dispatcher) {
        disk.committed = versionSixBytes { it.replaceFirst("\"recovery\":\"ready\"", "\"recovery\":\"reload_required\"") }

        // An ordinary save writes the new version and keeps the minutes of the absent row as they are.
        val (first, _) = open()
        assertTrue(first.startCheckIn(1, "study-1"))
        first.chooseCheckInStatus(StudyCheckInStatus.Done)
        assertTrue(first.saveCheckIn())
        advanceUntilIdle()
        assertEquals(JsonPrimitive(8), ApiJson.parseToJsonElement(disk.committed!!.decodeToString()).jsonObject["version"])
        assertEquals(mapOf("study-5" to 20), diskSnapshot().plans[0].legacyReportMinutes)

        // After a restart a reload that shows the row again, as 40 minutes, turns the report into a percent.
        val adjustment = FakeAdjustment()
        val (second, _) = open(adjustment = adjustment)
        assertNull(second.plan(1).checkInFor("study-5"))
        adjustment.reloads += ReloadOutcome.Loaded(second.plan(1).current.schedules + ScheduleRow("study-5", "2026/11/02/18/00", "2026/11/02/18/40", "복원"))
        assertTrue(second.selectPlan(1))
        assertTrue(second.reloadPlan())
        advanceUntilIdle()
        assertEquals(StudyCheckIn(StudyCheckInStatus.Partly, 50), second.plan(1).checkInFor("study-5"))
        assertEquals(StudyCheckIn(StudyCheckInStatus.Partly, 50), diskSnapshot().plans[0].checkIns["study-5"])
        assertTrue(diskSnapshot().plans[0].legacyReportMinutes.isEmpty())
    }

    @Test fun liveDeletionKeepsBothPlansUntilTheServerAndLocalSaveSucceed() = runTest(dispatcher) {
        val adjustment = FakeAdjustment()
        adjustment.deletions.addAll(listOf(DeleteOutcome.Uncertain, DeleteOutcome.Gone, DeleteOutcome.Gone))
        val (vm, store) = open(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), adjustment)
        generateAB(vm)
        val before = vm.plans.value
        val beforeBytes = disk.committed!!.copyOf()
        val originalSaveCount = store.saves
        assertTrue(vm.deletePlan(2))
        assertFalse(vm.deletePlan(2))
        advanceUntilIdle()
        assertTrue(vm.planDeletion.value?.status is PlanDeletionStatus.Failed)
        assertEquals(originalSaveCount, store.saves)
        assertArrayEquals(beforeBytes, disk.committed)

        store.failingSaves += store.saves + 1
        assertTrue(vm.deletePlan(2))
        advanceUntilIdle()
        assertEquals(PlanStorage.SaveFailure, vm.storage.value)
        assertEquals(before, vm.plans.value)
        assertArrayEquals(beforeBytes, disk.committed)
        assertFalse(vm.deletePlan(1))

        assertTrue(vm.deletePlan(2))
        advanceUntilIdle()
        assertEquals(PlanDeletion(2, PlanDeletionStatus.Deleted), vm.planDeletion.value)
        assertEquals(listOf(before.first()), restoredNow())
        assertEquals(listOf("delete $fileB", "delete $fileB", "save", "delete $fileB", "save"), events.takeLast(5))

        val (restarted, _) = open(FakePlanning(PlanOutcome.Success(planB, false)))
        assertTrue(restarted.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(listOf(1, 3), restarted.plans.value.map { it.ordinal })
    }

    @Test fun anUncertainDeletionNoticeEndsWhenALaterDeletionRemovesThePlan() = runTest(dispatcher) {
        val adjustment = FakeAdjustment()
        adjustment.deletions.addAll(listOf(DeleteOutcome.Uncertain, DeleteOutcome.Gone))
        val (vm, _) = open(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), adjustment)
        generateAB(vm)

        assertTrue(vm.deletePlanWithUndo(2))
        advanceUntilIdle()
        assertEquals("서버에서 삭제됐는지 확인하지 못했어요. 계획은 그대로예요. 다시 시도해 주세요.", vm.sessionEditNotice.value)
        assertEquals(listOf(1, 2), vm.plans.value.map { it.ordinal })

        assertTrue(vm.deletePlanWithUndo(2))
        advanceUntilIdle()
        assertEquals(listOf(1), vm.plans.value.map { it.ordinal })
        assertNull(vm.sessionEditNotice.value)
    }

    @Test fun aDeletionNoticeForAnotherPlanStaysWhenADifferentPlanIsRemoved() = runTest(dispatcher) {
        val adjustment = FakeAdjustment()
        adjustment.deletions.addAll(listOf(DeleteOutcome.Uncertain, DeleteOutcome.Gone))
        val (vm, _) = open(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), adjustment)
        generateAB(vm)

        assertTrue(vm.deletePlanWithUndo(2))
        advanceUntilIdle()
        val notice = vm.sessionEditNotice.value
        assertTrue(notice?.startsWith("서버에서 삭제됐는지 확인하지 못했어요.") == true)
        assertTrue(vm.deletePlanWithUndo(1))
        advanceUntilIdle()
        assertEquals(listOf(2), vm.plans.value.map { it.ordinal })
        assertEquals(notice, vm.sessionEditNotice.value)
    }

    @Test fun deletingTheGeneratedPlanKeepsEveryInputAndFreesTheGenerationOutcome() = runTest(dispatcher) {
        val adjustment = FakeAdjustment().apply { deletions.add(DeleteOutcome.Gone) }
        val (vm, store) = open(FakePlanning(PlanOutcome.Success(planA, false)), adjustment)
        assertTrue(vm.replaceWeek(LocalDate.of(2026, 10, 12)))
        assertTrue(vm.showAvailabilityWeek(LocalDate.of(2026, 10, 12)))
        val form = vm.form.value
        val week = vm.availabilityWeek.value
        val step = vm.creationStep.value
        val questionIndex = vm.questionIndex.value
        assertTrue(form.questions.isNotEmpty() && form.answers.isNotEmpty())
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertTrue(vm.generation.value is GenerationState.Success)
        assertEquals(1, vm.generatedPlan.value)
        val versionBefore = Regex("\"version\":\\s*(\\d+)").find(String(disk.committed!!))!!.groupValues[1]

        assertTrue(vm.deletePlan(1))
        advanceUntilIdle()
        assertEquals(PlanDeletion(1, PlanDeletionStatus.Deleted), vm.planDeletion.value)
        assertTrue(vm.reopenInputsAfterNewPlanDeleted())

        assertEquals(GenerationState.Idle, vm.generation.value)
        assertNull(vm.inputEditSource.value)
        assertNull(vm.generatedPlan.value)
        assertEquals(form, vm.form.value)
        assertEquals(week, vm.availabilityWeek.value)
        assertEquals(step, vm.creationStep.value)
        assertEquals(questionIndex, vm.questionIndex.value)
        assertTrue(vm.plans.value.isEmpty())
        val stored = String(disk.committed!!)
        assertFalse(stored.contains("creation_draft\":{"))
        assertEquals(versionBefore, Regex("\"version\":\\s*(\\d+)").find(stored)!!.groupValues[1])
        assertEquals(PlanStorage.Ready, vm.storage.value)
        assertTrue(store.saves >= 2)
    }

    @Test fun reopeningAfterAFailedOrUncertainDeletionLeavesThePlanAndItsOutcome() = runTest(dispatcher) {
        val adjustment = FakeAdjustment().apply { deletions.addAll(listOf(DeleteOutcome.Uncertain)) }
        val (vm, _) = open(FakePlanning(PlanOutcome.Success(planA, false)), adjustment)
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertTrue(vm.deletePlan(1))
        advanceUntilIdle()
        assertTrue(vm.planDeletion.value?.status is PlanDeletionStatus.Failed)
        assertEquals(listOf(1), vm.plans.value.map { it.ordinal })
        assertTrue(vm.generation.value is GenerationState.Success)
        assertEquals(1, vm.generatedPlan.value)
    }

    @Test fun reopeningWithNothingEnteredReportsNothingToRestore() = runTest(dispatcher) {
        val vm = PlanFormViewModel(FakeQuestions(), FakePlanning(), FakeAdjustment(), LocalDate.of(2026, 10, 5),
            ControlledStore(liveScope), calendarReadRepository = ClearCalendarForTest)
        assertFalse(vm.reopenInputsAfterNewPlanDeleted())
        assertEquals(GenerationState.Idle, vm.generation.value)
        assertNull(vm.inputEditSource.value)
    }

    @Test fun deletionIsBlockedWhileAnAdjustmentIsInFlight() = runTest(dispatcher) {
        val adjustment = FakeAdjustment(AdjustmentOutcome.Success(adjustedA)).apply { gate = CompletableDeferred() }
        val (vm, _) = open(FakePlanning(PlanOutcome.Success(planA, false)), adjustment)
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        vm.select(1, "study-1")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        assertEquals("이 계획에서 진행 중인 작업이 끝나면 삭제할 수 있어요.", vm.planDeletionBlockReason(1))
        assertFalse(vm.deletePlan(1))
        adjustment.gate!!.complete(Unit)
        advanceUntilIdle()
    }

    @Test fun restartRestoresAcceptedUpdatesRecoveryAndMissingStates() = runTest(dispatcher) {
        val adjustment = FakeAdjustment(
            AdjustmentOutcome.Success(adjustedA),
            AdjustmentOutcome.Failure(ApiError.PlanNotFound),
            AdjustmentOutcome.Failure(ApiError.Connection),
            AdjustmentOutcome.Failure(ApiError.PlanConflict),
        )
        val (first, _) = open(
            FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false), PlanOutcome.Success(planB, false), PlanOutcome.Success(planA, false)),
            adjustment,
        )
        generateAB(first)
        repeat(2) { assertTrue(first.generateAfterCalendarCheck()); advanceUntilIdle() }
        first.select(1, "study-1")
        assertTrue(first.submitAdjustment())
        advanceUntilIdle()
        first.select(2, "study-1")
        assertTrue(first.submitAdjustment())
        advanceUntilIdle()
        first.select(3, "study-2")
        assertTrue(first.submitAdjustment())
        advanceUntilIdle()
        first.select(4, "study-2")
        assertTrue(first.submitAdjustment())
        advanceUntilIdle()
        adjustment.reloads += ReloadOutcome.Loaded(movedA)
        assertTrue(first.reloadPlan())
        advanceUntilIdle()
        assertEquals(PlanStorage.Ready, first.storage.value)

        val fresh = FakeAdjustment()
        val (second, _) = open(adjustment = fresh)
        val plans = second.plans.value
        assertEquals(first.plans.value, plans)
        assertEquals(movedA, plans[0].current.schedules) // the accepted adjustment
        assertEquals(PlanRecovery.Missing, plans[1].recovery)
        assertEquals(PlanRecovery.ReloadRequired to "study-2", plans[2].recovery to plans[2].recoveryScheduleId)
        assertEquals(PlanRecovery.Ready to null, plans[3].recovery to plans[3].recoveryScheduleId) // reloaded
        assertEquals(movedA, plans[3].current.schedules)
        assertEquals(mondayWindows, plans[0].original.weeklyAvailability)

        // No outcome, selection or request comes back; a missing plan stays unavailable.
        assertTrue(second.selectPlan(1))
        assertEquals(AdjustmentSelection(1), second.adjustment.value)
        assertTrue(second.selectPlan(2))
        second.selectFailedSession("study-1")
        assertFalse(second.submitAdjustment())
        assertFalse(second.reloadPlan())
        assertTrue(second.selectPlan(3))
        assertEquals(AdjustmentSelection(3, "study-2"), second.adjustment.value)
        assertFalse(second.submitAdjustment())
        second.retryAdjustment()
        assertTrue(second.selectPlan(4))
        assertEquals(AdjustmentSelection(4), second.adjustment.value)
        advanceUntilIdle()
        assertTrue(fresh.inputs.isEmpty())
        assertEquals(0, fresh.reloadCalls)
    }

    // --- Restore lifecycle ---

    @Test fun pendingRestoreBlocksPlanChangesUntilReady() = runTest(dispatcher) {
        val (first, _) = open(FakePlanning(PlanOutcome.Success(planA, false)))
        assertTrue(first.generateAfterCalendarCheck())
        advanceUntilIdle()

        val planning = FakePlanning(PlanOutcome.Success(planB, false))
        val gate = CompletableDeferred<Unit>()
        val (second, _) = open(planning) { loadGate = gate }
        assertEquals(PlanStorage.Loading, second.storage.value)
        assertTrue(second.plans.value.isEmpty())
        assertTrue(second.form.value.availability.getValue(Weekday.MONDAY).enabled) // form edits work
        assertFalse(second.generateAfterCalendarCheck())
        assertFalse(second.selectPlan(1))
        advanceUntilIdle()
        assertTrue(planning.requests.isEmpty())

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(PlanStorage.Ready, second.storage.value)
        assertEquals(first.plans.value, second.plans.value)
        assertTrue(second.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(listOf(1, 2), second.plans.value.map { it.ordinal })
    }

    @Test fun unreadableSavedPlansBlockChangesAndRetryReadsOnlyLocally() = runTest(dispatcher) {
        val (first, _) = open(FakePlanning(PlanOutcome.Success(planA, false)))
        assertTrue(first.generateAfterCalendarCheck())
        advanceUntilIdle()
        val good = disk.committed!!
        val corrupt = good.copyOf(good.size - 10)
        disk.committed = corrupt
        val writesBefore = disk.writes

        val planning = FakePlanning(PlanOutcome.Success(planB, false))
        val adjustment = FakeAdjustment()
        val (second, store) = open(planning, adjustment)
        assertEquals(PlanStorage.LoadFailure, second.storage.value)
        assertTrue(second.plans.value.isEmpty())
        assertFalse(second.generateAfterCalendarCheck())
        second.retryAfterCalendarCheck()
        second.retrySave()
        second.retryLoad()
        advanceUntilIdle()
        assertEquals(PlanStorage.LoadFailure, second.storage.value)
        assertTrue(planning.requests.isEmpty() && adjustment.inputs.isEmpty() && adjustment.reloadCalls == 0)
        assertEquals(0, store.saves)
        assertEquals(writesBefore, disk.writes)
        assertArrayEquals(corrupt, disk.committed)

        disk.committed = good // e.g. storage became readable again
        second.retryLoad()
        advanceUntilIdle()
        assertEquals(PlanStorage.Ready, second.storage.value)
        assertEquals(first.plans.value, second.plans.value)
        assertTrue(planning.requests.isEmpty())
    }

    // --- Saving after generation ---

    @Test fun failedSaveKeepsOneCandidateAndRetryOnlySaves() = runTest(dispatcher) {
        val planning = FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false), PlanOutcome.Success(planB, false))
        val adjustment = FakeAdjustment()
        val (vm, _) = open(planning, adjustment)
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        val savedA = disk.committed

        disk.failWrites = true
        vm.switchToWednesday()
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(GenerationState.Success(planB, false), vm.generation.value)
        assertEquals(PlanStorage.SaveFailure, vm.storage.value)
        assertEquals(listOf(1, 2), vm.plans.value.map { it.ordinal })
        assertArrayEquals(savedA, disk.committed)
        assertEquals(listOf(1), restoredNow().map { it.ordinal })

        // Viewing works; nothing that changes plans or sends a request does.
        assertTrue(vm.selectPlan(2))
        vm.selectFailedSession("study-1")
        assertFalse(vm.submitAdjustment())
        assertFalse(vm.generateAfterCalendarCheck())
        vm.retryAfterCalendarCheck()
        vm.retrySave() // fails again: still one candidate
        advanceUntilIdle()
        assertEquals(PlanStorage.SaveFailure, vm.storage.value)
        assertEquals(2, planning.requests.size)

        disk.failWrites = false
        vm.retrySave()
        vm.retrySave() // a second tap while saving does nothing
        advanceUntilIdle()
        assertEquals(PlanStorage.Ready, vm.storage.value)
        assertEquals(2, planning.requests.size)
        assertTrue(adjustment.inputs.isEmpty())
        assertEquals(vm.plans.value, restoredNow())
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(listOf(1, 2, 3), vm.plans.value.map { it.ordinal })
    }

    @Test fun formEditsFailuresAndSelectionWriteNothing() = runTest(dispatcher) {
        val (vm, store) = open(
            FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Failure(ApiError.ServerFailure(502)), PlanOutcome.DemoShortfall(12, 3)),
        )
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        val saved = disk.committed
        val saves = store.saves

        vm.switchToWednesday()
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        vm.stepDuration(Weekday.WEDNESDAY, 1)
        advanceUntilIdle()
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        vm.select(1, "study-2")
        assertTrue(vm.selectPlan(1))
        advanceUntilIdle()

        assertEquals(saves, store.saves)
        assertArrayEquals(saved, disk.committed)
        assertEquals(1, vm.plans.value.size)
    }

    @Test fun generationInFlightWhenTheProcessEndsAddsNothing() = runTest(dispatcher) {
        val planning = FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false), PlanOutcome.Success(planB, false))
        val (first, _) = open(planning)
        generateAB(first)
        planning.gate = CompletableDeferred()
        first.stepDuration(Weekday.WEDNESDAY, 1)
        assertTrue(first.generateAfterCalendarCheck())
        advanceUntilIdle()

        val again = FakePlanning()
        val (second, _) = open(again)
        assertEquals(listOf(1, 2), second.plans.value.map { it.ordinal })
        assertEquals(GenerationState.Idle, second.generation.value)
        assertTrue(again.requests.isEmpty())
    }

    // --- One saved entry per creation ---

    private val fileC = "license_planner/output/study_plan_c.csv"

    @Test fun repeatedConfirmationOfAWaitingCreationSendsOnceAndALocalRetryAddsOnePlan() = runTest(dispatcher) {
        val planC = StudyPlanResponse(rowsB, "csv-c", "요약 C", fileC)
        val planning = FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false),
            PlanOutcome.Success(planC, false), PlanOutcome.Success(planC, false))
        val (vm, store) = open(planning)
        generateAB(vm)
        val before = restoredNow()
        assertEquals(listOf(1, 2), before.map { it.ordinal })

        planning.gate = CompletableDeferred()
        vm.stepDuration(Weekday.WEDNESDAY, 1)
        assertTrue(vm.generateAfterCalendarCheck())
        assertFalse(vm.generateAfterCalendarCheck()) // repeated during the calendar check
        advanceUntilIdle()
        assertEquals(GenerationState.Loading, vm.generation.value)
        assertFalse(vm.generateAfterCalendarCheck()) // repeated while the response is awaited
        vm.retryAfterCalendarCheck()
        advanceUntilIdle()
        assertEquals(3, planning.requests.size)
        assertEquals(before, restoredNow())

        disk.failWrites = true
        val savesBeforeDelivery = store.saves
        planning.gate!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(PlanStorage.SaveFailure, vm.storage.value)
        assertEquals(savesBeforeDelivery + 1, store.saves)
        assertEquals(listOf(1, 2, 3), vm.plans.value.map { it.ordinal })
        assertEquals(3, vm.generatedPlan.value)
        assertEquals(before, restoredNow())
        assertFalse(vm.generateAfterCalendarCheck())
        vm.retryAfterCalendarCheck()
        vm.retrySave() // fails again
        advanceUntilIdle()
        assertEquals(PlanStorage.SaveFailure, vm.storage.value)
        assertEquals(listOf(1, 2, 3), vm.plans.value.map { it.ordinal })

        disk.failWrites = false
        vm.retrySave()
        vm.retrySave()
        advanceUntilIdle()
        assertEquals(PlanStorage.Ready, vm.storage.value)
        assertEquals(3, planning.requests.size)
        val after = restoredNow()
        assertEquals(vm.plans.value, after)
        assertEquals(listOf(1, 2, 3), after.map { it.ordinal })
        assertEquals(listOf(fileA, fileB, fileC), after.map { it.scheduleCsvFile })
        assertEquals(before, after.take(2))
        assertEquals(GenerationState.Success(planC, false), vm.generation.value)
        assertEquals(3, vm.generatedPlan.value)

        val relaunchedPlanning = FakePlanning()
        val (relaunched, _) = open(relaunchedPlanning)
        assertEquals(after, relaunched.plans.value)
        assertNull(relaunched.generatedPlan.value)
        assertEquals(GenerationState.Idle, relaunched.generation.value)
        assertTrue(relaunchedPlanning.requests.isEmpty())
    }

    @Test fun adjustingOnePlanThenRelaunchingKeepsEachPlanOnceWithItsOwnRows() = runTest(dispatcher) {
        val movedB = rowsB.map { if (it.scheduleId == "study-1") it.copy(startDate = "2026/10/21/18/00", endDate = "2026/10/21/19/00") else it }
        val adjustment = FakeAdjustment(AdjustmentOutcome.Success(StudyPlanResponse(movedB, "csv-b2", null, null)))
        val planning = FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false))
        val (vm, _) = open(planning, adjustment)
        generateAB(vm)
        val savedA = vm.plan(1)
        val savedB = vm.plan(2)
        assertEquals(rowsA.filter { it.scheduleId.startsWith("study-") }.map { it.scheduleId }, rowsB.map { it.scheduleId })

        vm.select(2, "study-1")
        assertTrue(vm.submitAdjustment())
        assertFalse(vm.submitAdjustment())
        advanceUntilIdle()
        assertEquals(PlanStorage.Ready, vm.storage.value)
        assertEquals(listOf(fileB to rowsB), adjustment.inputs.map { it.scheduleCsvFile to it.schedules })
        vm.leaveAdjustment()

        val listed = vm.plans.value
        assertEquals(listOf(1, 2), listed.map { it.ordinal })
        assertEquals(listOf(fileA, fileB), listed.map { it.scheduleCsvFile })
        assertEquals(savedA, listed[0])
        assertEquals(movedB, listed[1].current.schedules)
        assertEquals(savedB.original, listed[1].original)
        assertEquals(listed, restoredNow())

        val relaunchedPlanning = FakePlanning()
        val relaunchedAdjustment = FakeAdjustment()
        val (relaunched, _) = open(relaunchedPlanning, relaunchedAdjustment)
        assertEquals(listed, relaunched.plans.value)
        assertNull(relaunched.generatedPlan.value)
        assertEquals(AdjustmentSelection(), relaunched.adjustment.value)
        assertTrue(relaunched.selectPlan(1))
        assertEquals(rowsA, relaunched.plan(1).current.schedules)
        assertTrue(relaunched.selectPlan(2))
        assertEquals(movedB, relaunched.plan(2).current.schedules)
        assertEquals(fileB, relaunched.plan(2).scheduleCsvFile)
        assertEquals(listed, relaunched.plans.value)
        assertTrue(relaunchedPlanning.requests.isEmpty() && relaunchedAdjustment.inputs.isEmpty() && relaunchedAdjustment.reloadCalls == 0)
        assertEquals(2, planning.requests.size)
        assertEquals(1, adjustment.inputs.size)
    }

    @Test fun intentionalCreationsWithIdenticalInputsStayDistinct() = runTest(dispatcher) {
        val sameRows = planA.copy(scheduleCsv = "csv-a-again", scheduleCsvFile = fileB)
        val planning = FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(sameRows, false))
        val (vm, _) = open(planning)
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(PlanStorage.Ready, vm.storage.value)
        assertEquals(2, planning.requests.size)
        // The same learner inputs create a distinct plan, while the first plan now occupies time.
        assertEquals(planning.requests[0], planning.requests[1].copy(busySchedules = planning.requests[0].busySchedules))
        assertEquals(planA.schedules.filterNot { it.scheduleId.startsWith("external-") }.map { it.startDate to it.endDate },
            planning.requests[1].busySchedules.map { it.startDate to it.endDate })

        val saved = restoredNow()
        assertEquals(listOf(1, 2), saved.map { it.ordinal })
        assertEquals(listOf(fileA, fileB), saved.map { it.scheduleCsvFile })
        assertEquals(saved[0].original, saved[1].original.copy(busySchedules = saved[0].original.busySchedules))
        assertEquals(planning.requests[1], saved[1].original)
        assertEquals(saved[0].current.schedules, saved[1].current.schedules)
        val (relaunched, _) = open()
        assertEquals(saved, relaunched.plans.value)
    }

    // --- Live adjustment ordering ---

    @Test fun liveAdjustmentIsSentOnlyAfterItsUnresolvedSnapshotIsSaved() = runTest(dispatcher) {
        val server = MockWebServer().apply { start() }
        try {
            val live = LiveAdjustmentRepository(server.url("/api/v1/").toString(), io = dispatcher)
            val (vm, store) = open(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), live)
            generateAB(vm)
            val markerGate = CompletableDeferred<Unit>()
            store.saveGates[store.saves + 1] = markerGate
            server.enqueue(MockResponse().setBody(adjustedJson(movedA, "study-1")))

            vm.select(1, "study-1")
            assertTrue(vm.submitAdjustment())
            assertFalse(vm.submitAdjustment())
            advanceUntilIdle()
            assertEquals(0, server.requestCount)
            assertEquals(AdjustmentState.Loading, vm.adjustment.value.state)
            assertEquals(PlanStorage.Saving, vm.storage.value)
            assertEquals(PlanRecovery.Ready, vm.plan(1).recovery) // the saved gate is not shown yet
            assertFalse(vm.submitAdjustment())
            vm.retryAdjustment()
            assertFalse(vm.reloadPlan())
            assertFalse(vm.generateAfterCalendarCheck())
            assertFalse(vm.selectPlan(2))
            assertEquals(listOf(PlanRecovery.Ready, PlanRecovery.Ready), restoredNow().map { it.recovery })

            markerGate.complete(Unit)
            advanceUntilIdle()
            assertEquals(1, server.requestCount)
            assertEquals(AdjustmentState.Success("study-1", SessionMove(rowsA[0], movedA[0]), MoveSave.Saved, removed(SessionMove(rowsA[0], movedA[0]))), vm.adjustment.value.state)
            val success = vm.adjustment.value.state as AdjustmentState.Success
            assertEquals("study-1", success.targetScheduleId)
            assertEquals("2026-10-19T18:00", success.removedSessions.single().destination?.start.toString())
            assertEquals(PlanStorage.Ready, vm.storage.value)
            assertEquals(listOf("save", "save", "save unresolved 1", "save"), events)
            assertEquals(vm.plans.value, restoredNow())
            assertNull(restoredNow()[0].recoveryScheduleId)
        } finally {
            server.shutdown()
        }
    }

    @Test fun processEndingDuringAnAdjustmentRestoresAReloadGateWithoutReplay() = runTest(dispatcher) {
        // The server may or may not have saved the change; either way only an explicit reload follows.
        for (savedOnServer in listOf(true, false)) {
            disk.committed = null
            val adjustment = FakeAdjustment(AdjustmentOutcome.Success(adjustedA)).apply { gate = CompletableDeferred() }
            val (first, _) = open(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), adjustment)
            generateAB(first)
            val planBBefore = first.plan(2)
            first.select(1, "study-2")
            assertTrue(first.submitAdjustment())
            advanceUntilIdle()
            assertEquals(1, adjustment.inputs.size) // dispatched, no answer yet

            val server = MockWebServer().apply { start() }
            try {
                val serverRows = if (savedOnServer) movedA else rowsA
                server.enqueue(MockResponse().setBody(listJson(fileA, serverRows)))
                val final = serverRows.map { if (it.scheduleId == "study-1") it.copy(startDate = "2026/10/26/18/00", endDate = "2026/10/26/19/00") else it }
                server.enqueue(MockResponse().setBody(adjustedJson(final, "study-1")))
                val (second, _) = open(adjustment = LiveAdjustmentRepository(server.url("/api/v1/").toString(), io = dispatcher))
                val restored = second.plan(1)
                assertEquals(PlanRecovery.ReloadRequired, restored.recovery)
                assertEquals("study-2", restored.recoveryScheduleId)
                assertEquals(rowsA, restored.current.schedules) // the pre-request copy
                assertEquals(planBBefore, second.plan(2))
                assertTrue(second.selectPlan(1))
                assertEquals(AdjustmentSelection(1, "study-2"), second.adjustment.value)
                second.retryAdjustment()
                second.selectFailedSession("study-1")
                assertFalse(second.submitAdjustment())
                advanceUntilIdle()
                assertEquals(0, server.requestCount)

                assertTrue(second.reloadPlan())
                advanceUntilIdle()
                assertEquals(AdjustmentSelection(1, null, AdjustmentState.Reloaded), second.adjustment.value)
                assertEquals(serverRows, second.plan(1).current.schedules)
                assertNull(second.plan(1).recoveryScheduleId)
                assertFalse(second.submitAdjustment()) // a fresh selection is needed
                second.selectFailedSession("study-1")
                assertTrue(second.submitAdjustment())
                advanceUntilIdle()

                val requests = List(server.requestCount) { server.takeRequest() }
                assertEquals(listOf("GET", "POST"), requests.map { it.method })
                val sent = ApiJson.parseToJsonElement(requests[1].body.readUtf8()).jsonObject
                assertEquals(ApiJson.parseToJsonElement("\"$fileA\""), sent["schedule_csv_file"])
                assertEquals(ApiJson.parseToJsonElement(rowsJson(serverRows)), sent["schedules"])
                assertEquals(ApiJson.parseToJsonElement("""{"monday":[{"start":"18:00","duration_minutes":120}]}"""), sent["weekly_availability"])
                assertEquals(second.plans.value, restoredNow())
            } finally {
                server.shutdown()
            }
        }
    }

    @Test fun failedUnresolvedSaveSendsNothingAndRetrySavesWithoutResubmitting() = runTest(dispatcher) {
        val server = MockWebServer().apply { start() }
        try {
            val live = LiveAdjustmentRepository(server.url("/api/v1/").toString(), io = dispatcher)
            val (vm, store) = open(FakePlanning(PlanOutcome.Success(planA, false)), live)
            assertTrue(vm.generateAfterCalendarCheck())
            advanceUntilIdle()
            val before = vm.plans.value
            val savedBefore = disk.committed!!.copyOf()
            store.failingSaves += store.saves + 1

            vm.select(1, "study-1")
            assertTrue(vm.submitAdjustment())
            advanceUntilIdle()
            assertEquals(0, server.requestCount)
            assertEquals(PlanStorage.SaveFailure, vm.storage.value)
            assertEquals(AdjustmentSelection(1, "study-1"), vm.adjustment.value)
            assertEquals(before, vm.plans.value)
            assertFalse(vm.submitAdjustment())
            vm.retryAdjustment()

            vm.retrySave()
            advanceUntilIdle()
            assertEquals(PlanStorage.Ready, vm.storage.value)
            assertEquals(0, server.requestCount) // the save retry never submits
            assertEquals(listOf("save", "save unresolved 1", "save"), events)
            assertEquals(before, restoredNow())
            assertEquals(before, vm.plans.value)
            assertArrayEquals(savedBefore, disk.committed)
            server.enqueue(MockResponse().setBody(adjustedJson(movedA, "study-1")))
            assertTrue(vm.submitAdjustment()) // a new explicit submission
            advanceUntilIdle()
            assertEquals(1, server.requestCount)
            assertEquals("POST", server.takeRequest().method)
            assertEquals(movedA, vm.plan(1).current.schedules)
        } finally {
            server.shutdown()
        }
    }

    @Test fun failedOutcomeSaveKeepsTheResultAndTheDurableGate() = runTest(dispatcher) {
        val server = MockWebServer().apply { start() }
        try {
            val live = LiveAdjustmentRepository(server.url("/api/v1/").toString(), io = dispatcher)
            val (vm, store) = open(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), live)
            generateAB(vm)
            val planBBefore = vm.plan(2)
            store.failingSaves += store.saves + 2 // the save after the response
            server.enqueue(MockResponse().setBody(adjustedJson(movedA, "study-1")))

            vm.select(1, "study-1")
            assertTrue(vm.submitAdjustment())
            advanceUntilIdle()
            assertEquals(AdjustmentState.Success("study-1", SessionMove(rowsA[0], movedA[0]), MoveSave.Unsaved, removed(SessionMove(rowsA[0], movedA[0]))), vm.adjustment.value.state)
            val success = vm.adjustment.value.state as AdjustmentState.Success
            assertEquals("study-1", success.targetScheduleId)
            assertEquals("2026-10-19T18:00", success.removedSessions.single().destination?.start.toString())
            assertEquals(movedA, vm.plan(1).current.schedules)
            assertEquals(PlanStorage.SaveFailure, vm.storage.value)
            val ifRestartedNow = restoredNow()
            assertEquals(PlanRecovery.ReloadRequired to "study-1", ifRestartedNow[0].recovery to ifRestartedNow[0].recoveryScheduleId)
            assertEquals(rowsA, ifRestartedNow[0].current.schedules)
            assertEquals(planBBefore, ifRestartedNow[1])

            vm.selectFailedSession("study-2")
            assertFalse(vm.submitAdjustment())
            assertFalse(vm.generateAfterCalendarCheck())
            vm.retrySave()
            advanceUntilIdle()
            assertEquals(PlanStorage.Ready, vm.storage.value)
            assertEquals(1, server.requestCount)
            val resolved = restoredNow()
            assertEquals(vm.plans.value, resolved)
            assertEquals(PlanRecovery.Ready to null, resolved[0].recovery to resolved[0].recoveryScheduleId)
            assertEquals(movedA, resolved[0].current.schedules)
        } finally {
            server.shutdown()
        }
    }

    @Test fun processEndingBeforeTheOutcomeIsSavedRestoresTheGate() = runTest(dispatcher) {
        val adjustment = FakeAdjustment(AdjustmentOutcome.Success(adjustedA))
        val (first, store) = open(FakePlanning(PlanOutcome.Success(planA, false)), adjustment)
        assertTrue(first.generateAfterCalendarCheck())
        advanceUntilIdle()
        store.saveGates[store.saves + 2] = CompletableDeferred() // the response arrived; its save never finishes
        first.select(1, "study-1")
        assertTrue(first.submitAdjustment())
        advanceUntilIdle()
        assertEquals(movedA, first.plan(1).current.schedules)
        assertEquals(PlanStorage.Saving, first.storage.value)

        val fresh = FakeAdjustment()
        val (second, _) = open(adjustment = fresh)
        assertEquals(PlanRecovery.ReloadRequired to "study-1", second.plan(1).recovery to second.plan(1).recoveryScheduleId)
        assertEquals(rowsA, second.plan(1).current.schedules)
        advanceUntilIdle()
        assertTrue(fresh.inputs.isEmpty())
        assertEquals(0, fresh.reloadCalls)
    }

    @Test fun confirmedFailuresAreSavedAsReadyWithoutTheRetry() = runTest(dispatcher) {
        for (error in listOf(ApiError.InvalidInput("x"), ApiError.ServerUnavailable("busy"))) {
            disk.committed = null
            events.clear()
            val adjustment = FakeAdjustment(AdjustmentOutcome.Failure(error), AdjustmentOutcome.Failure(error))
            val (first, _) = open(FakePlanning(PlanOutcome.Success(planA, false)), adjustment)
            assertTrue(first.generateAfterCalendarCheck())
            advanceUntilIdle()
            val before = first.plan(1)
            first.select(1, "study-1")
            assertTrue(first.submitAdjustment())
            advanceUntilIdle()
            first.retryAdjustment() // an explicit retry is recorded as unresolved again first
            advanceUntilIdle()
            assertEquals(
                listOf("save", "save unresolved 1", "adjust study-1", "save", "save unresolved 1", "adjust study-1", "save"),
                events,
            )
            assertEquals(AdjustmentState.Failure(error), first.adjustment.value.state)

            val fresh = FakeAdjustment()
            val (second, _) = open(adjustment = fresh)
            assertEquals(listOf(before), second.plans.value)
            assertEquals(mondayWindows, second.plan(1).original.weeklyAvailability)
            assertTrue(second.selectPlan(1))
            assertEquals(AdjustmentSelection(1), second.adjustment.value)
            second.retryAdjustment()
            advanceUntilIdle()
            assertTrue(fresh.inputs.isEmpty())
        }
    }

    @Test fun processEndingDuringAReloadKeepsTheGateWithoutAutomaticGet() = runTest(dispatcher) {
        val adjustment = FakeAdjustment(AdjustmentOutcome.Failure(ApiError.PlanConflict)).apply {
            reloadGate = CompletableDeferred()
            reloads += ReloadOutcome.Loaded(movedA)
        }
        val (first, _) = open(FakePlanning(PlanOutcome.Success(planA, false)), adjustment)
        assertTrue(first.generateAfterCalendarCheck())
        advanceUntilIdle()
        first.select(1, "study-2")
        assertTrue(first.submitAdjustment())
        advanceUntilIdle()
        assertTrue(first.reloadPlan())
        advanceUntilIdle()
        assertEquals(1, adjustment.reloadCalls)

        val fresh = FakeAdjustment()
        val (second, _) = open(adjustment = fresh)
        assertEquals(PlanRecovery.ReloadRequired to "study-2", second.plan(1).recovery to second.plan(1).recoveryScheduleId)
        assertEquals(rowsA, second.plan(1).current.schedules)
        assertTrue(second.selectPlan(1))
        assertEquals(AdjustmentSelection(1, "study-2"), second.adjustment.value)
        advanceUntilIdle()
        assertEquals(0, fresh.reloadCalls)
        assertTrue(fresh.inputs.isEmpty())
    }

    // --- Demo ---

    @Test fun demoAdjustmentsSaveNoUnresolvedStateAndRestoreTheLastCommit() = runTest(dispatcher) {
        val demoA = planA.copy(scheduleCsvFile = null)
        val adjustment = FakeAdjustment(AdjustmentOutcome.Success(adjustedA), AdjustmentOutcome.Success(adjustedA))
        val (first, _) = open(FakePlanning(PlanOutcome.Success(demoA, true)), adjustment, PlanStorageScope.DEMO)
        assertTrue(first.generateAfterCalendarCheck())
        advanceUntilIdle()
        first.select(1, "study-1")
        assertTrue(first.submitAdjustment())
        advanceUntilIdle()
        assertEquals(listOf("save", "adjust study-1", "save"), events)

        adjustment.gate = CompletableDeferred() // a second demo move never finishes
        first.selectFailedSession("study-2")
        assertTrue(first.submitAdjustment())
        advanceUntilIdle()

        val (second, _) = open(scope = PlanStorageScope.DEMO)
        assertEquals(PlanStorage.Ready, second.storage.value)
        assertEquals(movedA, second.plan(1).current.schedules)
        assertEquals(PlanRecovery.Ready, second.plan(1).recovery)
        assertTrue(second.plan(1).isDemo)
        assertTrue(open(scope = liveScope.replace("test", "other")).first.plans.value.isEmpty()) // another scope
    }

    // --- Chosen-time (manual) moves ---

    private val chosen = LocalDateTime.of(2026, 10, 13, 14, 0)
    private val manualA = rowsA.map { if (it.scheduleId == "study-1") it.copy(startDate = "2026/10/13/14/00", endDate = "2026/10/13/15/00") else it }

    private fun PlanFormViewModel.openManualMove() {
        select(1, "study-1")
        assertTrue(startManualMove())
        setManualStart(chosen)
    }

    @Test fun failedManualPreSaveSendsNothingAndTheExceptionMustBeConfirmedAgain() = runTest(dispatcher) {
        val outside = AdjustmentOutcome.Failure(ApiError.ManualMoveRejected(ManualMoveRejection.OutsideStudyWindows))
        val adjustment = FakeAdjustment(outside, outside, AdjustmentOutcome.Success(StudyPlanResponse(manualA, "csv", null, null)))
        val (vm, store) = open(FakePlanning(PlanOutcome.Success(planA, false)), adjustment)
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        vm.openManualMove()
        assertTrue(vm.submitManualAfterCalendarCheck())
        advanceUntilIdle()
        val before = vm.plans.value
        assertTrue(vm.adjustment.value.canConfirmOutsideAvailability)

        store.failingSaves += store.saves + 1
        assertTrue(vm.confirmOutsideAfterCalendarCheck())
        assertFalse(vm.confirmOutsideAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(1, adjustment.inputs.size)
        assertEquals(PlanStorage.SaveFailure, vm.storage.value)
        assertEquals(AdjustmentState.Idle, vm.adjustment.value.state)
        assertEquals(ManualDraft(chosen), vm.adjustment.value.manual)
        assertEquals(before, vm.plans.value)
        assertFalse(vm.confirmOutsideAfterCalendarCheck())
        assertFalse(vm.submitManualAfterCalendarCheck())
        vm.retryAdjustment()

        vm.retrySave()
        advanceUntilIdle()
        assertEquals(PlanStorage.Ready, vm.storage.value)
        assertEquals(1, adjustment.inputs.size) // the save retry never submits
        assertEquals(before, restoredNow())
        assertEquals(before, vm.plans.value)

        assertTrue(vm.submitManualAfterCalendarCheck())
        advanceUntilIdle()
        assertTrue(vm.confirmOutsideAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(listOf(false, false, true), adjustment.inputs.map { it.manualMove!!.confirmOutsideAvailability })
        assertTrue(adjustment.inputs.all { it.manualMove!!.newStart == chosen })
        assertEquals(manualA, vm.plan(1).current.schedules)
        assertEquals(vm.plans.value, restoredNow())
    }

    @Test fun failedSaveAfterAManualMoveIsRetriedLocallyWithoutResending() = runTest(dispatcher) {
        val server = MockWebServer().apply { start() }
        try {
            val live = LiveAdjustmentRepository(server.url("/api/v1/").toString(), io = dispatcher)
            val (vm, store) = open(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), live)
            generateAB(vm)
            val planBBefore = vm.plan(2)
            store.failingSaves += store.saves + 2 // the save after the response
            server.enqueue(MockResponse().setBody(adjustedJson(manualA, "study-1")))

            vm.openManualMove()
            assertTrue(vm.submitManualAfterCalendarCheck())
            assertFalse(vm.submitManualAfterCalendarCheck())
            advanceUntilIdle()
            assertEquals(AdjustmentState.Success("study-1", SessionMove(rowsA[0], manualA[0]), MoveSave.Unsaved, removed(SessionMove(rowsA[0], manualA[0]))), vm.adjustment.value.state)
            assertEquals(manualA, vm.plan(1).current.schedules)
            assertEquals(PlanStorage.SaveFailure, vm.storage.value)

            // A restart now restores the pre-request copy behind a reload gate and replays nothing.
            val ifRestartedNow = restoredNow()
            assertEquals(PlanRecovery.ReloadRequired to "study-1", ifRestartedNow[0].recovery to ifRestartedNow[0].recoveryScheduleId)
            assertEquals(rowsA, ifRestartedNow[0].current.schedules)
            assertEquals(planBBefore, ifRestartedNow[1])
            val (restarted, _) = open(adjustment = live)
            assertTrue(restarted.selectPlan(1))
            assertFalse(restarted.startManualMove())
            assertFalse(restarted.submitManualAfterCalendarCheck())

            assertFalse(vm.startManualMove())
            vm.retrySave()
            advanceUntilIdle()
            assertEquals(PlanStorage.Ready, vm.storage.value)
            assertEquals(1, server.requestCount)
            val resolved = restoredNow()
            assertEquals(vm.plans.value, resolved)
            assertEquals(PlanRecovery.Ready to null, resolved[0].recovery to resolved[0].recoveryScheduleId)
            assertEquals(manualA, resolved[0].current.schedules)
            assertEquals(mondayWindows, resolved[0].original.weeklyAvailability)
            assertEquals(planBBefore, resolved[1])
        } finally {
            server.shutdown()
        }
    }

    // --- Study reports ---

    private fun TestScope.report(vm: PlanFormViewModel, ordinal: Int, scheduleId: String, status: StudyCheckInStatus, percent: String? = null): Boolean {
        assertTrue(vm.startCheckIn(ordinal, scheduleId))
        vm.chooseCheckInStatus(status)
        percent?.let(vm::setCheckInPercentText)
        assertTrue(vm.saveCheckIn())
        advanceUntilIdle()
        return vm.checkIn.value?.save == CheckInSave.Saved
    }

    @Test fun failedReportSaveStaysUnsavedAndRetryCommitsItOnceWithoutRequests() = runTest(dispatcher) {
        val planning = FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false))
        val adjustment = FakeAdjustment()
        val (vm, store) = open(planning, adjustment)
        generateAB(vm)
        assertTrue(report(vm, 2, "study-1", StudyCheckInStatus.Missed))
        vm.closeCheckIn()
        val committed = disk.committed
        val missed = StudyCheckIn(StudyCheckInStatus.Missed, 0)
        val done = StudyCheckIn(StudyCheckInStatus.Done, 100)

        disk.failWrites = true
        assertFalse(report(vm, 2, "study-1", StudyCheckInStatus.Done))
        assertEquals(CheckInSave.Unsaved, vm.checkIn.value!!.save)
        assertEquals(PlanStorage.SaveFailure, vm.storage.value)
        assertEquals(done, vm.plan(2).checkInFor("study-1")) // the edit stays shown
        assertEquals(missed, vm.savedPlans.value.single { it.ordinal == 2 }.checkInFor("study-1"))
        assertTrue(isCheckInUnsaved(vm.plans.value, vm.savedPlans.value, 2, "study-1"))
        assertArrayEquals(committed, disk.committed)
        assertEquals(missed, restoredNow()[1].checkInFor("study-1"))

        // Until the local save succeeds nothing else may change plans or send anything.
        assertFalse(vm.saveCheckIn())
        assertFalse(vm.startCheckIn(1, "study-1"))
        assertFalse(vm.generateAfterCalendarCheck())
        vm.select(1, "study-1")
        assertFalse(vm.submitAdjustment())
        assertFalse(vm.reloadPlan())
        assertFalse(vm.startCalendarExport(1))
        vm.retrySave() // fails again
        advanceUntilIdle()
        assertEquals(CheckInSave.Unsaved, vm.checkIn.value!!.save)
        assertEquals(PlanStorage.SaveFailure, vm.storage.value)

        disk.failWrites = false
        val savesBefore = store.saves
        vm.retrySave()
        vm.retrySave() // a second tap while saving does nothing
        advanceUntilIdle()
        assertEquals(savesBefore + 1, store.saves)
        assertEquals(CheckInSave.Saved, vm.checkIn.value!!.save)
        assertEquals(PlanStorage.Ready, vm.storage.value)
        assertFalse(isCheckInUnsaved(vm.plans.value, vm.savedPlans.value, 2, "study-1"))
        assertEquals(2, planning.requests.size)
        assertTrue(adjustment.inputs.isEmpty() && adjustment.reloadCalls == 0)

        val (second, _) = open()
        assertEquals(mapOf("study-1" to done), second.plan(2).checkIns)
        assertTrue(second.plan(1).checkIns.isEmpty())
        assertEquals(vm.plans.value, second.plans.value)
    }

    @Test fun processEndingDuringAReportSaveRestoresTheEarlierReport() = runTest(dispatcher) {
        val (first, _) = open(FakePlanning(PlanOutcome.Success(planA, false)))
        assertTrue(first.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertTrue(report(first, 1, "study-1", StudyCheckInStatus.Partly, "10"))
        first.closeCheckIn()
        val committed = disk.committed

        val (second, store) = open { saveGates[1] = CompletableDeferred() }
        assertFalse(report(second, 1, "study-1", StudyCheckInStatus.Done))
        assertEquals(CheckInSave.Saving, second.checkIn.value!!.save)
        assertEquals(1, store.saves)
        assertArrayEquals(committed, disk.committed)

        val (third, _) = open()
        assertEquals(StudyCheckIn(StudyCheckInStatus.Partly, 10), third.plan(1).checkInFor("study-1"))
    }

    @Test fun movedAndReloadedPlansKeepReportsByIdentityAfterReopening() = runTest(dispatcher) {
        val reloadedA = rowsA.filter { it.scheduleId != "study-1" }
        val adjustment = FakeAdjustment(AdjustmentOutcome.Success(adjustedA), AdjustmentOutcome.Failure(ApiError.Connection)).apply {
            reloads += ReloadOutcome.Loaded(reloadedA)
        }
        val (first, _) = open(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), adjustment)
        generateAB(first)
        assertTrue(report(first, 1, "study-1", StudyCheckInStatus.Partly, "45"))
        assertTrue(report(first, 1, "study-2", StudyCheckInStatus.Done))
        first.closeCheckIn()
        val partly = StudyCheckIn(StudyCheckInStatus.Partly, 45)
        val done = StudyCheckIn(StudyCheckInStatus.Done, 100)

        // An explicit move keeps study-1's report with its new time.
        first.select(1, "study-1")
        assertTrue(first.submitAdjustment())
        advanceUntilIdle()
        val (second, _) = open(adjustment = adjustment)
        assertEquals(movedA, second.plan(1).current.schedules)
        assertEquals(partly, second.plan(1).checkInFor("study-1"))
        assertEquals(done, second.plan(1).checkInFor("study-2"))
        assertEquals(mondayWindows, second.plan(1).original.weeklyAvailability)

        // An uncertain failure keeps every report with the durable gate.
        second.select(1, "study-2")
        assertTrue(second.submitAdjustment())
        advanceUntilIdle()
        val (third, _) = open(adjustment = adjustment)
        assertEquals(PlanRecovery.ReloadRequired to "study-2", third.plan(1).recovery to third.plan(1).recoveryScheduleId)
        assertEquals(mapOf("study-1" to partly, "study-2" to done), third.plan(1).checkIns)

        // A reload without study-1 hides its report without giving it to another row.
        assertTrue(third.selectPlan(1))
        assertTrue(third.reloadPlan())
        advanceUntilIdle()
        val (fourth, _) = open()
        val a = fourth.plan(1)
        assertEquals(reloadedA, a.current.schedules)
        assertNull(a.checkInFor("study-1"))
        assertEquals(done, a.checkInFor("study-2"))
        assertEquals(1, a.studyCount)
        assertFalse(fourth.startCheckIn(1, "study-1"))

        // Reporting B's own study-1 leaves A's hidden record and B's rows alone.
        assertTrue(report(fourth, 2, "study-1", StudyCheckInStatus.Missed))
        val (fifth, _) = open()
        assertEquals(mapOf("study-1" to partly, "study-2" to done), fifth.plan(1).checkIns)
        assertNull(fifth.plan(1).checkInFor("study-1"))
        assertEquals(mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Missed, 0)), fifth.plan(2).checkIns)
        assertEquals(rowsB, fifth.plan(2).current.schedules)
        assertEquals(2, adjustment.inputs.size)
        assertEquals(1, adjustment.reloadCalls)
    }

    // --- Saving a shown move ---

    private val moveA = SessionMove(rowsA[0], movedA[0])

    @Test fun acceptedMoveIsSavingUntilItsOwnSaveFinishes() = runTest(dispatcher) {
        val planning = FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false))
        val adjustment = FakeAdjustment(AdjustmentOutcome.Success(adjustedA))
        val (vm, store) = open(planning, adjustment)
        generateAB(vm)
        val outcomeSave = CompletableDeferred<Unit>()
        store.saveGates[store.saves + 2] = outcomeSave // the save after the response

        vm.select(1, "study-1")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        assertEquals(AdjustmentState.Success("study-1", moveA, MoveSave.Saving, removed(moveA)), vm.adjustment.value.state)
        assertEquals(PlanStorage.Saving, vm.storage.value)
        assertEquals(movedA, vm.plan(1).current.schedules)
        assertFalse(vm.plans.value == vm.savedPlans.value)
        assertFalse(vm.generateAfterCalendarCheck())
        assertFalse(vm.startCheckIn(1, "study-2"))
        vm.retrySave() // nothing has failed
        advanceUntilIdle()
        assertEquals(MoveSave.Saving, (vm.adjustment.value.state as AdjustmentState.Success).save)

        outcomeSave.complete(Unit)
        advanceUntilIdle()
        assertEquals(AdjustmentState.Success("study-1", moveA, MoveSave.Saved, removed(moveA)), vm.adjustment.value.state)
        assertEquals(PlanStorage.Ready, vm.storage.value)
        assertEquals(vm.plans.value, restoredNow())
        assertEquals(listOf("save", "save", "save unresolved 1", "adjust study-1", "save"), events)
        assertEquals(2, planning.requests.size)
    }

    @Test fun unsavedMoveStaysShownAndOnlyALocalRetryMarksItSaved() = runTest(dispatcher) {
        val planning = FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false))
        val adjustment = FakeAdjustment(AdjustmentOutcome.Success(adjustedA))
        val (vm, store) = open(planning, adjustment)
        generateAB(vm)
        assertTrue(report(vm, 1, "study-1", StudyCheckInStatus.Partly, "30"))
        vm.closeCheckIn()
        val reports = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Partly, 30))
        val planBBefore = vm.plan(2)
        store.failingSaves += listOf(store.saves + 2, store.saves + 3) // the outcome save and the first retry

        vm.select(1, "study-1")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        assertEquals(AdjustmentState.Success("study-1", moveA, MoveSave.Unsaved, removed(moveA)), vm.adjustment.value.state)
        assertEquals(movedA, vm.plan(1).current.schedules)
        assertEquals(PlanStorage.SaveFailure, vm.storage.value)
        val ifRestartedNow = restoredNow()
        assertEquals(PlanRecovery.ReloadRequired to "study-1", ifRestartedNow[0].recovery to ifRestartedNow[0].recoveryScheduleId)
        assertEquals(reports, ifRestartedNow[0].checkIns)
        assertFalse(vm.generateAfterCalendarCheck())
        assertFalse(vm.startCheckIn(1, "study-2"))
        assertFalse(vm.startManualMove())

        vm.retrySave()
        assertEquals(MoveSave.Saving, (vm.adjustment.value.state as AdjustmentState.Success).save)
        advanceUntilIdle()
        assertEquals(MoveSave.Unsaved, (vm.adjustment.value.state as AdjustmentState.Success).save)
        assertEquals(PlanStorage.SaveFailure, vm.storage.value)
        vm.retrySave()
        advanceUntilIdle()
        assertEquals(AdjustmentState.Success("study-1", moveA, MoveSave.Saved, removed(moveA)), vm.adjustment.value.state)
        assertEquals(PlanStorage.Ready, vm.storage.value)
        val resolved = restoredNow()
        assertEquals(vm.plans.value, resolved)
        assertEquals(PlanRecovery.Ready to null, resolved[0].recovery to resolved[0].recoveryScheduleId)
        assertEquals(movedA, resolved[0].current.schedules)
        assertEquals(reports, resolved[0].checkIns)
        assertEquals(planBBefore, resolved[1])
        assertEquals(1, adjustment.inputs.size) // the retries only saved
        assertEquals(2, planning.requests.size)

        // A later failed save of something else does not change what was said about this move.
        store.failingSaves += store.saves + 1
        assertFalse(report(vm, 1, "study-2", StudyCheckInStatus.Missed))
        assertEquals(PlanStorage.SaveFailure, vm.storage.value)
        assertEquals(AdjustmentState.Success("study-1", moveA, MoveSave.Saved, removed(moveA)), vm.adjustment.value.state)
        vm.retrySave()
        advanceUntilIdle()
        assertEquals(PlanStorage.Ready, vm.storage.value)
        assertEquals(AdjustmentState.Success("study-1", moveA, MoveSave.Saved, removed(moveA)), vm.adjustment.value.state)
        assertEquals(1, adjustment.inputs.size)
    }

    @Test fun uncertainOrUnsavedOutcomesRestartBehindAnExplicitReloadWithoutAMove() = runTest(dispatcher) {
        val server = MockWebServer().apply { start() }
        try {
            val live = LiveAdjustmentRepository(server.url("/api/v1/").toString(), io = dispatcher)
            val (vm, store) = open(FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false)), live)
            generateAB(vm)
            assertTrue(report(vm, 1, "study-2", StudyCheckInStatus.Missed))
            vm.closeCheckIn()
            val reports = mapOf("study-2" to StudyCheckIn(StudyCheckInStatus.Missed, 0))
            val planBBefore = vm.plan(2)

            // A failed preflight save sends nothing and shows no move.
            store.failingSaves += store.saves + 1
            vm.select(1, "study-1")
            assertTrue(vm.submitAdjustment())
            advanceUntilIdle()
            assertEquals(0, server.requestCount)
            assertEquals(AdjustmentSelection(1, "study-1"), vm.adjustment.value)
            vm.retrySave()
            advanceUntilIdle()
            assertEquals(PlanStorage.Ready, vm.storage.value)

            // The accepted outcome is shown as unsaved; the device still holds the preflight marker.
            server.enqueue(MockResponse().setBody(adjustedJson(movedA, "study-1")))
            store.failingSaves += store.saves + 2
            assertTrue(vm.submitAdjustment())
            advanceUntilIdle()
            assertEquals(AdjustmentState.Success("study-1", moveA, MoveSave.Unsaved, removed(moveA)), vm.adjustment.value.state)

            // A fresh start restores that marker with the pre-request rows and no move or replay.
            val (restarted, _) = open(adjustment = live)
            assertTrue(restarted.selectPlan(1))
            assertEquals(AdjustmentSelection(1, "study-1"), restarted.adjustment.value)
            assertEquals(PlanRecovery.ReloadRequired, restarted.plan(1).recovery)
            assertEquals(rowsA, restarted.plan(1).current.schedules)
            assertEquals(reports, restarted.plan(1).checkIns)
            assertEquals(planBBefore, restarted.plan(2))
            restarted.retryAdjustment()
            assertFalse(restarted.submitAdjustment())
            assertFalse(restarted.startManualMove())
            advanceUntilIdle()
            assertEquals(1, server.requestCount)

            // Only an explicit reload reads the server's copy, and it is not shown as a move.
            server.enqueue(MockResponse().setBody(listJson(fileA, movedA)))
            assertTrue(restarted.reloadPlan())
            advanceUntilIdle()
            assertEquals(AdjustmentSelection(1, null, AdjustmentState.Reloaded), restarted.adjustment.value)
            assertEquals(movedA, restarted.plan(1).current.schedules)
            assertEquals(reports, restarted.plan(1).checkIns)
            assertEquals(planBBefore, restarted.plan(2))
            assertEquals(listOf("POST", "GET"), List(server.requestCount) { server.takeRequest().method })
        } finally {
            server.shutdown()
        }
    }

    // --- Creation drafts ---

    /** What a new process would restore from [disk] right now, draft included. */
    private fun TestScope.snapshotNow(): PlanSnapshot {
        val store = BytesPlanStore(MemoryPlanBytes(disk.committed), liveScope, dispatcher)
        var result: PlanStoreLoad? = null
        launch { result = store.load() }
        advanceUntilIdle()
        return (result as PlanStoreLoad.Loaded).snapshot
    }

    @Test fun draftSaveAndDiscardKeepSavedPlansAndReportsAndSendNothing() = runTest(dispatcher) {
        val planning = FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false))
        val adjustment = FakeAdjustment()
        val (vm, _) = open(planning, adjustment)
        generateAB(vm)
        assertTrue(report(vm, 1, "study-1", StudyCheckInStatus.Done))
        vm.closeCheckIn()
        val plans = vm.plans.value
        assertEquals(plans, restoredNow())

        vm.setLevel(CurrentLevel.BEGINNER)
        assertTrue(vm.saveDraftAndExit())
        advanceUntilIdle()
        assertEquals(DraftPhase.Done, vm.draftDecision.value?.phase)
        vm.draftDecisionHandled()
        val stored = snapshotNow()
        assertEquals(plans, stored.plans)
        assertEquals(vm.form.value, stored.creationDraft?.form)

        // A restart offers the draft with both plans and the report intact.
        val planningAfter = FakePlanning()
        val (second, _) = open(planningAfter, FakeAdjustment())
        assertEquals(plans, second.plans.value)
        assertEquals(stored.creationDraft, second.committedDraft.value)
        assertTrue(second.discardDraft())
        advanceUntilIdle()
        assertEquals(DraftPhase.Done, second.draftDecision.value?.phase)
        assertEquals(PlanSnapshot(plans), snapshotNow())
        assertEquals(plans, second.plans.value)
        assertEquals(2, planning.requests.size)
        assertTrue(planningAfter.requests.isEmpty())
        assertTrue(adjustment.inputs.isEmpty())
    }

    @Test fun draftDecisionsWaitWhileShownPlansAreUnsaved() = runTest(dispatcher) {
        val planning = FakePlanning(PlanOutcome.Success(planA, false))
        val (vm, _) = open(planning)
        disk.failWrites = true
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(PlanStorage.SaveFailure, vm.storage.value)
        assertFalse(vm.saveDraftAndExit())
        assertFalse(vm.discardDraft())
        assertNull(vm.draftDecision.value)

        // The plan retry still saves the shown collection, not a draft.
        disk.failWrites = false
        vm.retrySave()
        advanceUntilIdle()
        assertEquals(PlanStorage.Ready, vm.storage.value)
        assertEquals(vm.plans.value, snapshotNow().plans)
        assertNull(snapshotNow().creationDraft)
        assertEquals(1, planning.requests.size)
    }

    @Test fun everyPlanSaveKeepsTheSavedDraftWithBothPlansReportsAndReloadGates() = runTest(dispatcher) {
        val movedB = rowsB.map { if (it.scheduleId == "study-1") it.copy(startDate = "2026/10/21/18/00", endDate = "2026/10/21/19/00") else it }
        val adjustment = FakeAdjustment(
            AdjustmentOutcome.Failure(ApiError.PlanConflict),
            AdjustmentOutcome.Success(StudyPlanResponse(movedB, "csv-b2", null, null)),
            AdjustmentOutcome.Failure(ApiError.PlanConflict),
        ).apply {
            reloads += ReloadOutcome.Missing
            reloads += ReloadOutcome.Loaded(rowsB)
        }
        val planning = FakePlanning(PlanOutcome.Success(planA, false), PlanOutcome.Success(planB, false))
        val (vm, _) = open(planning, adjustment)
        generateAB(vm)
        vm.setLevel(CurrentLevel.BEGINNER)
        assertTrue(vm.saveDraftAndExit())
        advanceUntilIdle()
        vm.draftDecisionHandled()
        val draft = snapshotNow().creationDraft!!
        assertEquals(draft, vm.committedDraft.value)

        fun assertSavedWithDraft() {
            val stored = snapshotNow()
            assertEquals(draft, stored.creationDraft)
            assertEquals(vm.plans.value, stored.plans)
            assertNull(stored.inFlightAdjustmentOrdinal)
            assertEquals(draft, vm.committedDraft.value)
            assertEquals(PlanStorage.Ready, vm.storage.value)
        }

        // Reports on the same row ID of both plans.
        assertTrue(report(vm, 1, "study-1", StudyCheckInStatus.Partly, "30"))
        assertTrue(report(vm, 2, "study-1", StudyCheckInStatus.Done))
        vm.closeCheckIn()
        assertSavedWithDraft()
        val reportA = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Partly, 30))
        val reportB = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Done, 100))
        assertEquals(reportA to reportB, vm.plan(1).checkIns to vm.plan(2).checkIns)

        // A live failure leaves A behind a reload gate.
        vm.select(1, "study-2")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        assertEquals(PlanRecovery.ReloadRequired, vm.plan(1).recovery)
        assertSavedWithDraft()

        // B's unresolved snapshot before sending, then its outcome, both keep the draft and A's gate.
        adjustment.gate = CompletableDeferred()
        vm.select(2, "study-1")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        val unresolved = snapshotNow()
        val storedMarker = ApiJson.parseToJsonElement(String(disk.committed!!)).jsonObject["in_flight_adjustment_ordinal"]
        assertEquals(JsonPrimitive(2), storedMarker)
        assertNull(unresolved.inFlightAdjustmentOrdinal)
        assertEquals(PlanRecovery.ReloadRequired, unresolved.plans.single { it.ordinal == 2 }.recovery)
        assertEquals(draft, unresolved.creationDraft)
        assertEquals(PlanRecovery.ReloadRequired, unresolved.plans.single { it.ordinal == 1 }.recovery)
        adjustment.gate!!.complete(Unit)
        adjustment.gate = null
        advanceUntilIdle()
        assertEquals(movedB, vm.plan(2).current.schedules)
        assertSavedWithDraft()

        // A failed report save keeps the earlier bytes; the local retry keeps the draft.
        val committed = disk.committed
        disk.failWrites = true
        assertFalse(report(vm, 1, "study-1", StudyCheckInStatus.Missed))
        assertArrayEquals(committed, disk.committed)
        assertEquals(draft, vm.committedDraft.value)
        disk.failWrites = false
        vm.retrySave()
        advanceUntilIdle()
        assertEquals(CheckInSave.Saved, vm.checkIn.value!!.save)
        vm.closeCheckIn()
        assertSavedWithDraft()
        val missedA = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Missed, 0))

        // Reloading A finds it gone; B gets its own gate and reloads its rows.
        assertTrue(vm.selectPlan(1))
        assertTrue(vm.reloadPlan())
        advanceUntilIdle()
        assertEquals(PlanRecovery.Missing, vm.plan(1).recovery)
        assertSavedWithDraft()
        vm.select(2, "study-2")
        assertTrue(vm.submitAdjustment())
        advanceUntilIdle()
        assertEquals(PlanRecovery.ReloadRequired, vm.plan(2).recovery)
        assertSavedWithDraft()
        assertTrue(vm.reloadPlan())
        advanceUntilIdle()
        assertEquals(PlanRecovery.Ready to rowsB, vm.plan(2).recovery to vm.plan(2).current.schedules)
        assertSavedWithDraft()

        assertEquals(missedA, vm.plan(1).checkIns)
        assertEquals(reportB, vm.plan(2).checkIns)
        assertEquals(2, planning.requests.size)
        assertEquals(3, adjustment.inputs.size)
        assertEquals(2, adjustment.reloadCalls)

        // A restart offers the same draft beside both plans, sending nothing.
        val fresh = FakeAdjustment()
        val (second, _) = open(FakePlanning(), fresh)
        assertEquals(draft, second.committedDraft.value)
        assertEquals(vm.plans.value, second.plans.value)
        assertTrue(fresh.inputs.isEmpty() && fresh.reloadCalls == 0)
    }
}
