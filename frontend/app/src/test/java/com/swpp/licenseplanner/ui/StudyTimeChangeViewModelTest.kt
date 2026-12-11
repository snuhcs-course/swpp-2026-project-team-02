package com.swpp.licenseplanner.ui

import com.swpp.licenseplanner.TestFixtures
import com.swpp.licenseplanner.data.*
import com.swpp.licenseplanner.data.model.*
import com.swpp.licenseplanner.diagnostics.RecordingSink
import com.swpp.licenseplanner.diagnostics.TaskTelemetry
import com.swpp.licenseplanner.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Changing a saved plan's weekly study times: the sessions that stop fitting, the preview, and what each failure leaves. */
@OptIn(ExperimentalCoroutinesApi::class)
class StudyTimeChangeViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val now = LocalDateTime.of(2026, 11, 16, 17, 0)
    private val today: LocalDate = now.toLocalDate()
    private val scope = PlanStorageScope.of(false, "http://test/api/v1")
    private val draft = CreationDraft(TestFixtures.completeState(), CreationStep.AVAILABILITY, 0, null)
    private val examDate: LocalDate = LocalDate.of(2026, 11, 30)
    private val stale = "기록이 바뀌어 미리 본 배치를 쓸 수 없어요. 다시 미리 보기 해 주세요."

    private val original = RemainingStudyFixtures.original
    private val oldContext = AvailabilityWire.context(original)!!
    private val withoutWednesday: WeekWindows = oldContext.base - Weekday.WEDNESDAY
    private val wider: WeekWindows = Weekday.entries.associateWith { listOf(WindowSpec(LocalTime.of(18, 0), 300)) }

    private fun at(day: Int, hour: Int = 18) = "2026/11/%02d/%02d/00".format(day, hour)
    private fun row(id: Int, day: Int) = ScheduleRow("study-$id", at(day), at(day, 19), "함수")

    // study-1 and study-3 are on Wednesdays; study-2 is on a Sunday.
    private val rows = listOf(row(1, 18), row(2, 22), row(3, 25))

    private fun plan(reports: Map<String, StudyCheckIn> = emptyMap()) =
        SessionPlan.register(1, original, StudyPlanResponse(rows, scheduleCsvFile = "plans/a.csv"), false).copy(checkIns = reports)

    private class Times : PlanEditRepository {
        val previews = mutableListOf<Pair<List<PlanEditSource>, StudyAvailability>>()
        val applied = mutableListOf<Pair<PlanEditPreview?, StudyAvailability>>()
        var previewFailure: ApiError? = null
        val applyOutcomes = ArrayDeque<PlanEditOutcome<StudyPlanResponse>>()
        var onApply: () -> Unit = {}

        override suspend fun previewExamChange(plan: SessionPlan, examDate: String?, sources: List<PlanEditSource>,
                                               replanFrom: LocalDateTime, busy: List<BusyInterval>): PlanEditOutcome<PlanEditPreview> =
            error("unexpected exam preview")

        override suspend fun previewStudyTimes(plan: SessionPlan, sources: List<PlanEditSource>, replanFrom: LocalDateTime,
                                               busy: List<BusyInterval>, availability: StudyAvailability): PlanEditOutcome<PlanEditPreview> {
            previews += sources to availability
            previewFailure?.let { return PlanEditOutcome.Failure(it) }
            var next = highestReservedStudyId(plan)
            var start = LocalDateTime.of(2026, 11, 19, 18, 0)
            val placements = sources.map { item ->
                PlanEditPlacement("study-${++next}", item.scheduleId, start, start.plusMinutes(item.minutes.toLong()), "함수")
                    .also { start = start.plusMinutes(item.minutes.toLong()) }
            }
            val proposed = plan.current.schedules.filter { row -> sources.none { it.scheduleId == row.scheduleId } } +
                placements.map { ScheduleRow(it.scheduleId, WireDateTime.format(it.start), WireDateTime.format(it.end), it.topic) }
            return PlanEditOutcome.Success(PlanEditPreview("r1", plan.original.examDate, replanFrom, sources, placements, emptyList(),
                proposed.sortedWith(compareBy({ it.startDate }, { it.endDate }, { it.scheduleId })), null))
        }

        override suspend fun applyStudyTimes(plan: SessionPlan, preview: PlanEditPreview?, busy: List<BusyInterval>,
                                             availability: StudyAvailability): PlanEditOutcome<StudyPlanResponse> {
            applied += preview to availability
            onApply()
            return applyOutcomes.removeFirstOrNull()
                ?: PlanEditOutcome.Success(StudyPlanResponse(preview?.rows ?: plan.current.schedules, scheduleCsvFile = plan.scheduleCsvFile))
        }

        override suspend fun editSessions(plan: SessionPlan, additions: List<PlanEditPlacement>, deletions: List<String>,
                                          confirmOutside: Boolean, confirmOverlap: Boolean, busy: List<BusyInterval>):
            PlanEditOutcome<StudyPlanResponse> = error("unexpected session edit")

        override suspend fun applyExamChange(plan: SessionPlan, examDate: String?, preview: PlanEditPreview?,
                                             keepAfterExam: List<String>, busy: List<BusyInterval>): PlanEditOutcome<StudyPlanResponse> =
            error("unexpected exam apply")
    }

    private class Server : AdjustmentRepository {
        val reloads = ArrayDeque<ReloadOutcome>()
        var reloadCount = 0
        override suspend fun adjust(input: AdjustmentInput): AdjustmentOutcome = error("unexpected adjustment")
        override suspend fun reload(scheduleCsvFile: String?): ReloadOutcome {
            reloadCount++
            return reloads.removeFirst()
        }
    }

    private class Opened(val vm: PlanFormViewModel, val times: Times, val server: Server, val disk: MemoryPlanBytes)

    @Before fun before() = Dispatchers.setMain(dispatcher)
    @After fun after() = Dispatchers.resetMain()

    private fun TestScope.open(source: SessionPlan = plan(), telemetry: TaskTelemetry = TaskTelemetry.Off): Opened {
        val scope = PlanStorageScope.of(source.isDemo, "http://test/api/v1")
        val disk = MemoryPlanBytes(PlanSnapshotCodec.encode(PlanSnapshot(listOf(source), creationDraft = draft, nextOrdinal = 2), scope)
            .encodeToByteArray())
        val times = Times()
        val server = Server()
        val vm = PlanFormViewModel(object : QuestionRepository {
            override suspend fun load(certificationId: String) = QuestionOutcome.Loaded(TestFixtures.publicQuestions())
        }, object : PlanningRepository {
            override suspend fun generate(request: StudyPlanRequest): PlanOutcome = error("unexpected generation")
        }, server, today = today, planStore = BytesPlanStore(disk, scope, dispatcher), planEditRepository = times,
            currentMinute = { now }, currentDate = { today }, telemetry = telemetry)
        advanceUntilIdle()
        assertEquals(PlanStorage.Ready, vm.storage.value)
        return Opened(vm, times, server, disk)
    }

    private fun PlanFormViewModel.planOne(): SessionPlan = plans.value.single()

    private fun TestScope.change(o: Opened, week: WeekWindows): Boolean = o.vm.startStudyTimeChange(1, week).also { advanceUntilIdle() }

    private fun savedPlan(o: Opened): SessionPlan {
        val loaded = PlanSnapshotCodec.decode(o.disk.read()!!.decodeToString(), scope) as PlanStoreLoad.Loaded
        return loaded.snapshot.plans.single()
    }

    private fun assertWindows(expected: StudyAvailability, source: SessionPlan) {
        assertEquals(expected, AvailabilityWire.context(source.original))
        assertEquals(expected.weekdaysWithWindows().size, source.original.studyDaysPerWeek)
    }

    private fun proposedRows(o: Opened) = (o.vm.examChange.value as ExamChangeState.Preview).preview.rows

    @Test fun previewShowsOnlyTheSessionsThatStopFittingAndApplySavesThemWithTheNewTimes() = runTest(dispatcher) {
        val o = open()
        assertEquals(StudyTimeImpact.Ready(StudyAvailability(withoutWednesday), listOf(PlanEditSource("study-1", 60), PlanEditSource("study-3", 60))),
            o.vm.studyTimeImpact(1, withoutWednesday))
        assertTrue(change(o, withoutWednesday))
        val shown = o.vm.examChange.value as ExamChangeState.Preview
        assertEquals(PlanEditKind.StudyTimes, shown.kind)
        assertEquals(setOf("study-1", "study-3"), shown.moved)
        assertEquals(StudyAvailability(withoutWednesday), o.times.previews.single().second)
        assertWindows(oldContext, o.vm.planOne())

        assertTrue(o.vm.applyExamChange())
        advanceUntilIdle()
        val (preview, sent) = o.times.applied.single()
        assertEquals(StudyAvailability(withoutWednesday), sent)
        assertEquals(shown.preview, preview)
        val after = o.vm.planOne()
        assertEquals(shown.preview.rows.toSet(), after.current.schedules.toSet())
        assertTrue(after.current.schedules.any { it.scheduleId == "study-2" && it == rows[1] })
        assertWindows(StudyAvailability(withoutWednesday), after)
        assertEquals(PlanRecovery.Ready, after.recovery)
        assertFalse(after.uncertainContextEdit)
        assertEquals(ExamChangeState.Done(1, examDate, 2, PlanEditKind.StudyTimes, 0), o.vm.examChange.value)
        assertWindows(StudyAvailability(withoutWednesday), savedPlan(o))
    }

    @Test fun timesThatStillFitSaveInOneBatchWithoutAPreview() = runTest(dispatcher) {
        val o = open()
        assertTrue(change(o, wider))
        assertTrue(o.times.previews.isEmpty())
        val (preview, sent) = o.times.applied.single()
        assertNull(preview)
        assertEquals(StudyAvailability(wider), sent)
        assertEquals(rows.toSet(), o.vm.planOne().current.schedules.toSet())
        assertWindows(StudyAvailability(wider), o.vm.planOne())
        assertEquals(ExamChangeState.Done(1, examDate, 0, PlanEditKind.StudyTimes, 0), o.vm.examChange.value)
    }

    @Test fun retainedWeekReplacementsAreSentBackUnchanged() = runTest(dispatcher) {
        val replaced = mapOf(LocalDate.of(2026, 12, 7) to mapOf(Weekday.MONDAY to listOf(WindowSpec(LocalTime.of(20, 0), 60))))
        val request = original.copy(availabilityOverrides = AvailabilityWire.overrides(replaced))
        val o = open(SessionPlan.register(1, request, StudyPlanResponse(rows, scheduleCsvFile = "plans/a.csv"), false))
        assertTrue(change(o, wider))
        assertEquals(StudyAvailability(wider, replaced), o.times.applied.single().second)
        assertWindows(StudyAvailability(wider, replaced), o.vm.planOne())
    }

    @Test fun cancellingThePreviewSendsNothingAndChangesNothing() = runTest(dispatcher) {
        val o = open()
        val before = o.vm.planOne()
        val bytes = o.disk.read()
        assertTrue(change(o, withoutWednesday))
        o.vm.closeExamChange()
        advanceUntilIdle()
        assertNull(o.vm.examChange.value)
        assertTrue(o.times.applied.isEmpty())
        assertEquals(before, o.vm.planOne())
        assertArrayEquals(bytes, o.disk.read())
    }

    @Test fun weekSpecificRestMovesOnlyThatWeeksAffectedSessionAndPersistsAfterApply() = runTest(dispatcher) {
        val o = open()
        val next = oldContext.copy(overrides = oldContext.overrides + (today to withoutWednesday))
        val impact = o.vm.studyTimeImpact(1, next) as StudyTimeImpact.Ready
        assertEquals(listOf(PlanEditSource("study-1", 60)), impact.sources)
        assertTrue(o.vm.startStudyTimeChange(1, next))
        advanceUntilIdle()
        val preview = o.vm.examChange.value as ExamChangeState.Preview
        assertEquals(setOf("study-1"), preview.moved)
        assertEquals(next, o.times.previews.single().second)
        assertWindows(oldContext, o.vm.planOne())
        assertTrue(o.vm.applyExamChange())
        advanceUntilIdle()
        val after = o.vm.planOne()
        assertTrue(after.current.schedules.containsAll(rows.drop(1)))
        assertWindows(next, after)
        assertWindows(next, savedPlan(o))
    }

    @Test fun cancellingAnEditedWeekPreviewKeepsSavedWindowsAndSchedules() = runTest(dispatcher) {
        val o = open()
        val before = o.vm.planOne()
        val bytes = o.disk.read()
        val next = oldContext.copy(overrides = mapOf(today to emptyMap()))
        assertTrue(o.vm.startStudyTimeChange(1, next))
        advanceUntilIdle()
        assertEquals(setOf("study-1", "study-2"), (o.vm.examChange.value as ExamChangeState.Preview).moved)
        o.vm.closeExamChange()
        advanceUntilIdle()
        assertTrue(o.times.applied.isEmpty())
        assertEquals(before, o.vm.planOne())
        assertArrayEquals(bytes, o.disk.read())
    }

    @Test fun addingTimeToOneWeekSavesPreferencesWithoutFillingItWithNewSessions() = runTest(dispatcher) {
        val o = open()
        val added = oldContext.base + (Weekday.MONDAY to listOf(WindowSpec(LocalTime.of(18, 0), 360)))
        val next = oldContext.copy(overrides = oldContext.overrides + (today to added))
        assertTrue(o.vm.startStudyTimeChange(1, next))
        advanceUntilIdle()
        assertTrue(o.times.previews.isEmpty())
        assertEquals(next, o.times.applied.single().second)
        assertEquals(rows, o.vm.planOne().current.schedules)
        assertWindows(next, savedPlan(o))
    }

    @Test fun studyTimesMayComeOnlyFromWeekSpecificAdditions() = runTest(dispatcher) {
        val o = open()
        val next = StudyAvailability(emptyMap(), mapOf(today to oldContext.base))
        assertTrue(o.vm.studyTimeImpact(1, next) is StudyTimeImpact.Ready)
    }

    @Test fun anEmptyWeekAndUnchangedTimesSendNothing() = runTest(dispatcher) {
        val o = open()
        assertTrue(o.vm.studyTimeImpact(1, emptyMap()) is StudyTimeImpact.Invalid)
        assertFalse(o.vm.startStudyTimeChange(1, emptyMap()))
        assertEquals(StudyTimeImpact.Unchanged, o.vm.studyTimeImpact(1, oldContext.base))
        // Disabled days with other defaults are the same canonical week.
        assertEquals(StudyTimeImpact.Unchanged, o.vm.studyTimeImpact(1, oldContext.base + (Weekday.WEDNESDAY to oldContext.base.getValue(Weekday.WEDNESDAY))))
        assertFalse(o.vm.startStudyTimeChange(1, oldContext.base))
        advanceUntilIdle()
        assertTrue(o.times.previews.isEmpty() && o.times.applied.isEmpty())
        assertNull(o.vm.examChange.value)
    }

    @Test fun aSundayWindowSpillingIntoAFixedMondayWeekIsRefusedBeforeAnyRequest() = runTest(dispatcher) {
        val replaced = mapOf(LocalDate.of(2026, 12, 7) to mapOf(Weekday.MONDAY to listOf(WindowSpec(LocalTime.of(0, 30), 60))))
        val request = original.copy(availabilityOverrides = AvailabilityWire.overrides(replaced))
        val o = open(SessionPlan.register(1, request, StudyPlanResponse(rows, scheduleCsvFile = "plans/a.csv"), false))
        val spill = oldContext.base + (Weekday.SUNDAY to listOf(WindowSpec(LocalTime.of(23, 30), 90)))
        val impact = o.vm.studyTimeImpact(1, spill)
        assertTrue(impact is StudyTimeImpact.Invalid)
        assertFalse(o.vm.startStudyTimeChange(1, spill))
        advanceUntilIdle()
        assertTrue(o.times.previews.isEmpty() && o.times.applied.isEmpty())
    }

    @Test fun demoAndReloadRequiredPlansAreNotChanged() = runTest(dispatcher) {
        val demo = SessionPlan.register(1, original, StudyPlanResponse(rows), true)
        val o = open(demo)
        assertTrue(o.vm.studyTimeImpact(1, withoutWednesday) is StudyTimeImpact.Invalid)
        assertFalse(o.vm.startStudyTimeChange(1, withoutWednesday))
        val blocked = open(plan().copy(recovery = PlanRecovery.ReloadRequired))
        assertTrue(blocked.vm.studyTimeImpact(1, withoutWednesday) is StudyTimeImpact.Invalid)
        assertFalse(blocked.vm.startStudyTimeChange(1, withoutWednesday))
    }

    @Test fun aReportChangedAfterThePreviewIsRefusedAndANewPreviewUsesTheNewMinutes() = runTest(dispatcher) {
        val o = open(plan(mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Partly, 25))))
        assertTrue(change(o, withoutWednesday))
        assertEquals(listOf(PlanEditSource("study-1", 45), PlanEditSource("study-3", 60)), o.times.previews.single().first)
        val before = o.vm.planOne()
        assertTrue(o.vm.quickCheckIn(1, "study-1", 100))
        advanceUntilIdle()
        val reported = o.vm.planOne()
        assertFalse(o.vm.applyExamChange())
        advanceUntilIdle()
        assertTrue(o.times.applied.isEmpty())
        assertEquals(reported, o.vm.planOne())
        assertNotEquals(before, reported)
        assertEquals(ExamChangeState.Failed(1, examDate, stale, PlanEditKind.StudyTimes), o.vm.examChange.value)
        o.vm.closeExamChange()
        assertTrue(change(o, withoutWednesday))
        assertEquals(listOf(PlanEditSource("study-3", 60)), o.times.previews.last().first)
    }

    @Test fun notEnoughTimeAtPreviewNamesTheCauseAndChangesNothing() = runTest(dispatcher) {
        val o = open()
        val before = o.vm.planOne()
        o.times.previewFailure = ApiError.InvalidInput("NOT_ENOUGH_TIME: no room")
        assertTrue(change(o, withoutWednesday))
        val failed = o.vm.examChange.value as ExamChangeState.Failed
        assertEquals("새 공부 시간에는 시험일 전까지 옮길 일정이 다 들어가지 않아요. 공부 시간을 더 넣거나 시험일을 바꿔 보세요.", failed.message)
        assertEquals(before, o.vm.planOne())
        assertTrue(o.times.applied.isEmpty())
    }

    @Test fun aConflictAtPreviewRequiresReloadWithoutAnyMutation() = runTest(dispatcher) {
        val o = open()
        o.times.previewFailure = ApiError.PlanConflict
        assertTrue(change(o, withoutWednesday))
        assertTrue(o.vm.examChange.value is ExamChangeState.Failed)
        val after = o.vm.planOne()
        assertEquals(PlanRecovery.ReloadRequired, after.recovery)
        assertEquals(rows.toSet(), after.current.schedules.toSet())
        assertWindows(oldContext, after)
        assertTrue(o.times.applied.isEmpty())
        assertEquals(PlanRecovery.ReloadRequired, savedPlan(o).recovery)
    }

    @Test fun aConflictOnTheDirectSaveRequiresReloadAndKeepsTheOldTimes() = runTest(dispatcher) {
        val o = open()
        o.times.applyOutcomes += PlanEditOutcome.Failure(ApiError.PlanConflict)
        assertTrue(change(o, wider))
        assertEquals(1, o.times.applied.size)
        val after = o.vm.planOne()
        assertEquals(PlanRecovery.ReloadRequired, after.recovery)
        assertWindows(oldContext, after)
        assertEquals(rows.toSet(), after.current.schedules.toSet())
    }

    @Test fun aConflictAtApplyRequiresReloadAndKeepsTheOldTimes() = runTest(dispatcher) {
        val o = open()
        assertTrue(change(o, withoutWednesday))
        o.times.applyOutcomes += PlanEditOutcome.Failure(ApiError.PlanConflict)
        assertTrue(o.vm.applyExamChange())
        advanceUntilIdle()
        assertTrue(o.vm.examChange.value is ExamChangeState.Failed)
        val after = o.vm.planOne()
        assertEquals(PlanRecovery.ReloadRequired, after.recovery)
        assertEquals(rows.toSet(), after.current.schedules.toSet())
        assertWindows(oldContext, after)
        assertEquals(1, o.times.applied.size)
    }

    @Test fun aRejectedSaveLeavesThePlanReadyAndNothingIsReplayed() = runTest(dispatcher) {
        val o = open()
        assertTrue(change(o, withoutWednesday))
        o.times.applyOutcomes += PlanEditOutcome.Failure(ApiError.InvalidInput("NOT_ENOUGH_TIME: no room"))
        assertTrue(o.vm.applyExamChange())
        advanceUntilIdle()
        assertTrue(o.vm.examChange.value is ExamChangeState.Failed)
        val after = o.vm.planOne()
        assertEquals(PlanRecovery.Ready, after.recovery)
        assertFalse(after.uncertainContextEdit)
        assertEquals(rows.toSet(), after.current.schedules.toSet())
        assertWindows(oldContext, after)
        assertEquals(1, o.times.applied.size)
        assertEquals(0, o.server.reloadCount)
        assertEquals(PlanRecovery.Ready, savedPlan(o).recovery)
    }

    private fun serverCopy(changed: Boolean) = ReloadOutcome.Loaded(
        if (changed) listOf(row(1, 19), row(2, 22), row(3, 26)) else rows,
        original.examDate,
        (if (changed) StudyAvailability(withoutWednesday) else oldContext).let {
            AvailabilitySnapshot(AvailabilityWire.week(it.base), AvailabilityWire.overrides(it.overrides))
        })

    @Test fun aTimeoutKeepsTheOldTimesUntilReloadThenAdoptsWhatTheServerStored() = runTest(dispatcher) {
        for (committed in listOf(true, false)) {
            val o = open()
            assertTrue(change(o, withoutWednesday))
            o.times.applyOutcomes += PlanEditOutcome.Failure(ApiError.RequestTimeout("slow"))
            assertTrue(o.vm.applyExamChange())
            advanceUntilIdle()
            val uncertain = o.vm.planOne()
            assertEquals(PlanRecovery.ReloadRequired, uncertain.recovery)
            assertTrue(uncertain.uncertainContextEdit)
            assertWindows(oldContext, uncertain)
            assertEquals(rows.toSet(), uncertain.current.schedules.toSet())

            o.server.reloads += serverCopy(committed)
            assertTrue(o.vm.selectPlan(1))
            assertTrue(o.vm.reloadPlan(fromAdjustment = false))
            advanceUntilIdle()
            val reloaded = o.vm.planOne()
            assertEquals(PlanRecovery.Ready, reloaded.recovery)
            assertFalse(reloaded.uncertainContextEdit)
            assertWindows(if (committed) StudyAvailability(withoutWednesday) else oldContext, reloaded)
            assertEquals(1, o.times.applied.size)
            // The next change starts from the times the server stored.
            val shown = o.vm.studyTimeImpact(1, withoutWednesday)
            assertEquals(committed, shown == StudyTimeImpact.Unchanged)
        }
    }

    @Test fun aReassessmentAfterTheChangeUsesTheNewTimes() = runTest(dispatcher) {
        val o = open()
        assertTrue(change(o, wider))
        assertTrue(o.vm.startReassessment(1))
        advanceUntilIdle()
        val source = (o.vm.reassessment.value as ReassessmentState.LoadFailure).source
        assertEquals(AvailabilityWire.week(StudyAvailability(wider).base), source.original.weeklyAvailability)
        assertEquals(StudyAvailability(wider), AvailabilityWire.context(source.original))
    }

    @Test fun anInvalidSuccessKeepsTheOldTimesAndRequiresReload() = runTest(dispatcher) {
        val o = open()
        assertTrue(change(o, withoutWednesday))
        o.times.applyOutcomes += PlanEditOutcome.Failure(ApiError.InvalidResponse("windows changed"))
        assertTrue(o.vm.applyExamChange())
        advanceUntilIdle()
        val after = o.vm.planOne()
        assertEquals(PlanRecovery.ReloadRequired, after.recovery)
        assertTrue(after.uncertainContextEdit)
        assertWindows(oldContext, after)
        assertEquals(rows.toSet(), after.current.schedules.toSet())
        assertEquals(1, o.times.applied.size)
    }

    @Test fun aLegacyReadbackWithoutContextKeepsTheLocalContextOnlyWhenNoEditIsUncertain() = runTest(dispatcher) {
        val clean = open(plan().copy(recovery = PlanRecovery.ReloadRequired))
        clean.server.reloads += ReloadOutcome.Loaded(rows)
        assertTrue(clean.vm.selectPlan(1))
        assertTrue(clean.vm.reloadPlan(fromAdjustment = false))
        advanceUntilIdle()
        assertEquals(PlanRecovery.Ready, clean.vm.planOne().recovery)
        assertWindows(oldContext, clean.vm.planOne())

        val uncertain = open(plan().copy(recovery = PlanRecovery.ReloadRequired, uncertainContextEdit = true))
        uncertain.server.reloads += ReloadOutcome.Loaded(rows)
        assertTrue(uncertain.vm.selectPlan(1))
        assertTrue(uncertain.vm.reloadPlan(fromAdjustment = false))
        advanceUntilIdle()
        assertEquals(PlanRecovery.ReloadRequired, uncertain.vm.planOne().recovery)
        assertTrue(uncertain.vm.planOne().uncertainContextEdit)
        assertWindows(oldContext, uncertain.vm.planOne())
    }

    @Test fun anInvalidReadbackDoesNotClearTheRecoveryGate() = runTest(dispatcher) {
        val o = open(plan().copy(recovery = PlanRecovery.ReloadRequired, uncertainContextEdit = true))
        o.server.reloads += ReloadOutcome.Failure(ApiError.InvalidResponse("invalid stored plan context"))
        assertTrue(o.vm.selectPlan(1))
        assertTrue(o.vm.reloadPlan(fromAdjustment = false))
        advanceUntilIdle()
        val after = o.vm.planOne()
        assertEquals(PlanRecovery.ReloadRequired, after.recovery)
        assertTrue(after.uncertainContextEdit)
        assertWindows(oldContext, after)
        assertEquals(rows.toSet(), after.current.schedules.toSet())
    }

    @Test fun anExamDateTimeoutReloadAdoptsTheStoredExamDate() = runTest(dispatcher) {
        val o = open(plan().copy(recovery = PlanRecovery.ReloadRequired, uncertainContextEdit = true))
        val snapshot = AvailabilitySnapshot(AvailabilityWire.week(oldContext.base), AvailabilityWire.overrides(oldContext.overrides))
        o.server.reloads += ReloadOutcome.Loaded(rows, "2026/12/04/00/00", snapshot)
        assertTrue(o.vm.selectPlan(1))
        assertTrue(o.vm.reloadPlan(fromAdjustment = false))
        advanceUntilIdle()
        assertEquals("2026/12/04/00/00", o.vm.planOne().original.examDate)
        assertEquals(PlanRecovery.Ready, o.vm.planOne().recovery)
    }

    @Test fun aFailedLocalSaveAfterTheServerAcceptedIsRetriedLocallyWithoutResending() = runTest(dispatcher) {
        val o = open()
        assertTrue(change(o, withoutWednesday))
        o.times.onApply = { o.disk.failWrites = true }
        assertTrue(o.vm.applyExamChange())
        advanceUntilIdle()
        assertEquals(1, o.times.applied.size)
        assertEquals(PlanStorage.SaveFailure, o.vm.storage.value)
        assertWindows(StudyAvailability(withoutWednesday), o.vm.planOne())
        o.disk.failWrites = false
        o.vm.retrySave()
        advanceUntilIdle()
        assertEquals(PlanStorage.Ready, o.vm.storage.value)
        assertEquals(1, o.times.applied.size)
        assertWindows(StudyAvailability(withoutWednesday), savedPlan(o))
    }

    @Test fun aStudyTimeChangeIsNotCountedAsAnExamChange() = runTest(dispatcher) {
        val sink = RecordingSink()
        val o = open(telemetry = TaskTelemetry(sink, "alpha", "live", consented = { true }))
        assertTrue(change(o, withoutWednesday))
        assertTrue(o.vm.applyExamChange())
        advanceUntilIdle()
        assertTrue(change(open(telemetry = TaskTelemetry(sink, "alpha", "live", consented = { true })), withoutWednesday))
        assertTrue(sink.events.none { it.params["task"] == "exam_change" })
        assertTrue(sink.events.isEmpty())
    }
}
