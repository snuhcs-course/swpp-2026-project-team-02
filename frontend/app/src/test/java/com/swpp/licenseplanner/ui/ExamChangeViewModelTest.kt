package com.swpp.licenseplanner.ui

import kotlinx.coroutines.currentCoroutineContext
import com.swpp.licenseplanner.diagnostics.assertAllowlisted
import com.swpp.licenseplanner.diagnostics.TaskTelemetry
import com.swpp.licenseplanner.diagnostics.TaskSource
import com.swpp.licenseplanner.diagnostics.RequestSource
import com.swpp.licenseplanner.diagnostics.RecordingSink
import com.swpp.licenseplanner.TestFixtures
import com.swpp.licenseplanner.data.*
import com.swpp.licenseplanner.data.model.*
import com.swpp.licenseplanner.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** Exam-date change and remaining replan: which rows are placed again, which stay, and the preview being pinned. */
@OptIn(ExperimentalCoroutinesApi::class)
class ExamChangeViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val now = LocalDateTime.of(2026, 11, 16, 17, 0)
    private val today: LocalDate = now.toLocalDate()
    private val scope = PlanStorageScope.of(false, "http://test/api/v1")
    private val draft = CreationDraft(TestFixtures.completeState(), CreationStep.AVAILABILITY, 0, null)
    private val newExam: LocalDate = LocalDate.of(2026, 11, 20)
    private val staleDate = "기록이 바뀌어 미리 본 배치를 쓸 수 없어요. 시험일을 다시 선택해 주세요."
    private val staleRemaining = "기록이 바뀌어 미리 본 배치를 쓸 수 없어요. 다시 미리 보기 해 주세요."

    private fun at(day: Int, hour: Int, minute: Int) = "2026/11/%02d/%02d/%02d".format(day, hour, minute)

    private fun row(id: Int, day: Int, hour: Int = 18, minutes: Int = 60) =
        ScheduleRow("study-$id", at(day, hour, 0), at(day, hour + minutes / 60, minutes % 60), "함수")

    private fun report(percent: Int) = StudyCheckIn(StudyCheckIn.statusFor(percent), percent)

    private fun plan(rows: List<ScheduleRow>, reports: Map<String, Int> = emptyMap(), links: Map<String, FollowUpLink> = emptyMap()) =
        SessionPlan.register(1, RemainingStudyFixtures.original, StudyPlanResponse(rows, scheduleCsvFile = "plans/a.csv"), false)
            .copy(checkIns = reports.mapValues { report(it.value) }, followUps = links)

    private class Applied(val examDate: String?, val keep: List<String>, val preview: PlanEditPreview?)

    private class Edits : PlanEditRepository {
        val previews = mutableListOf<List<PlanEditSource>>()
        val sources = mutableListOf<TaskSource?>()
        val applied = mutableListOf<Applied>()
        val edits = mutableListOf<List<String>>()
        var previewFailure: ApiError? = null
        var applyFailure: ApiError? = null

        override suspend fun previewExamChange(plan: SessionPlan, examDate: String?, sources: List<PlanEditSource>,
                                               replanFrom: LocalDateTime, busy: List<BusyInterval>): PlanEditOutcome<PlanEditPreview> {
            previews += sources
            previewFailure?.let { return PlanEditOutcome.Failure(it) }
            this.sources += currentCoroutineContext()[RequestSource]?.source
            var next = highestReservedStudyId(plan)
            var start = LocalDateTime.of(2026, 11, 18, 18, 0)
            val placements = sources.map { item ->
                PlanEditPlacement("study-${++next}", item.scheduleId, start, start.plusMinutes(item.minutes.toLong()), "함수")
                    .also { start = start.plusMinutes(item.minutes.toLong()) }
            }
            val rows = plan.current.schedules.filter { row -> sources.none { it.scheduleId == row.scheduleId } } +
                placements.map { ScheduleRow(it.scheduleId, WireDateTime.format(it.start), WireDateTime.format(it.end), it.topic) }
            return PlanEditOutcome.Success(PlanEditPreview("r1", examDate ?: plan.original.examDate, replanFrom, sources, placements,
                emptyList(), rows.sortedWith(compareBy({ it.startDate }, { it.endDate }, { it.scheduleId })), null))
        }

        override suspend fun editSessions(plan: SessionPlan, additions: List<PlanEditPlacement>, deletions: List<String>,
                                          confirmOutside: Boolean, confirmOverlap: Boolean, busy: List<BusyInterval>):
            PlanEditOutcome<StudyPlanResponse> {
            edits += deletions
            return PlanEditOutcome.Success(StudyPlanResponse(plan.current.schedules.filterNot { it.scheduleId in deletions },
                scheduleCsvFile = plan.scheduleCsvFile))
        }

        override suspend fun applyExamChange(plan: SessionPlan, examDate: String?, preview: PlanEditPreview?,
                                             keepAfterExam: List<String>, busy: List<BusyInterval>): PlanEditOutcome<StudyPlanResponse> {
            applied += Applied(examDate, keepAfterExam, preview)
            applyFailure?.let { return PlanEditOutcome.Failure(it) }
            return PlanEditOutcome.Success(StudyPlanResponse(preview?.rows ?: plan.current.schedules, scheduleCsvFile = plan.scheduleCsvFile))
        }
    }

    private class Server : AdjustmentRepository {
        var reloaded: ReloadOutcome = ReloadOutcome.Loaded(emptyList())
        var reloads = 0
        override suspend fun adjust(input: AdjustmentInput): AdjustmentOutcome = error("unexpected adjustment")
        override suspend fun reload(scheduleCsvFile: String?): ReloadOutcome { reloads++; return reloaded }
    }

    private class Opened(val vm: PlanFormViewModel, val edits: Edits, val disk: MemoryPlanBytes, val saves: () -> Int,
                         val server: Server, val failSaves: MutableSet<Int>, val saveCalls: () -> Int)

    @Before fun before() = Dispatchers.setMain(dispatcher)
    @After fun after() = Dispatchers.resetMain()

    private fun TestScope.open(
        plan: SessionPlan, additional: List<SessionPlan> = emptyList(), telemetry: TaskTelemetry = TaskTelemetry.Off,
    ): Opened {
        val scope = if (plan.isDemo) PlanStorageScope.DEMO else this@ExamChangeViewModelTest.scope
        val disk = MemoryPlanBytes(PlanSnapshotCodec.encode(PlanSnapshot(listOf(plan) + additional, creationDraft = draft,
            nextOrdinal = (listOf(plan) + additional).maxOf { it.ordinal } + 1), scope)
            .encodeToByteArray())
        var saves = 0
        var calls = 0
        val failSaves = mutableSetOf<Int>()
        val real = BytesPlanStore(disk, scope, dispatcher)
        val store = object : LocalPlanStore {
            override suspend fun load() = real.load()
            override suspend fun save(snapshot: PlanSnapshot): Boolean {
                if (++calls in failSaves) return false
                return real.save(snapshot).also { if (it) saves++ }
            }
        }
        val edits = Edits()
        val server = Server()
        val vm = PlanFormViewModel(object : QuestionRepository {
            override suspend fun load(certificationId: String) = QuestionOutcome.Loaded(TestFixtures.publicQuestions())
        }, object : PlanningRepository {
            override suspend fun generate(request: StudyPlanRequest): PlanOutcome = error("unexpected generation")
        }, server, today = today, planStore = store, planEditRepository = edits,
            currentMinute = { now }, currentDate = { today }, telemetry = telemetry)
        advanceUntilIdle()
        assertEquals(PlanStorage.Ready, vm.storage.value)
        return Opened(vm, edits, disk, { saves }, server, failSaves, { calls })
    }

    private fun TestScope.preview(o: Opened): ExamChangeState.Preview {
        assertTrue(o.vm.startExamChange(1, newExam))
        advanceUntilIdle()
        return o.vm.examChange.value as ExamChangeState.Preview
    }

    private fun PlanFormViewModel.planOne(): SessionPlan = plans.value.single()

    private fun ready(o: Opened) = o.vm.examChangeImpact(1, newExam) as ExamChangeImpact.Ready

    private fun asDemo(source: SessionPlan) = SessionPlan.register(source.ordinal, source.original,
        source.current.copy(scheduleCsvFile = null), true).copy(checkIns = source.checkIns)

    @Test fun demoExamDateCanBeChangedAndRestoredWithoutAnyServerRequest() = runTest(dispatcher) {
        val source = asDemo(plan(listOf(row(1, 15), row(2, 18)), mapOf("study-1" to 50)))
        val o = open(source)
        val later = LocalDate.of(2026, 12, 20)
        assertTrue(o.vm.examChangeImpact(1, later) is ExamChangeImpact.Ready)
        assertTrue(o.vm.startExamChange(1, later)); advanceUntilIdle()
        val saved = o.vm.planOne()
        assertEquals(later, WireDateTime.parseOrNull(saved.original.examDate)!!.toLocalDate())
        assertEquals(source.current, saved.current)
        assertEquals(source.checkIns, saved.checkIns)
        assertTrue(o.edits.previews.isEmpty() && o.edits.applied.isEmpty())
        val restored = (BytesPlanStore(o.disk, PlanStorageScope.DEMO, dispatcher).load() as PlanStoreLoad.Loaded).snapshot
        assertEquals(saved, restored.plans.single())
    }

    @Test fun demoEarlierExamStagesFutureRowsAndOnlyApplyChangesTheDateAndRows() = runTest(dispatcher) {
        val source = asDemo(plan(listOf(row(1, 15), row(2, 18), row(3, 22)), mapOf("study-1" to 50)))
        val other = asDemo(plan(listOf(row(1, 16)))).copy(ordinal = 2)
        val o = open(source, listOf(other))
        val date = LocalDate.of(2026, 11, 20)
        assertTrue(o.vm.startExamChange(1, date)); advanceUntilIdle()
        val preview = o.vm.examChange.value as ExamChangeState.Preview
        assertEquals(source, o.vm.plans.value[0])
        assertEquals(0, o.saves())
        assertTrue(preview.preview.placements.isNotEmpty())
        assertTrue(preview.preview.placements.all { it.end <= date.atStartOfDay() })
        val occupied = PlanGrouping.sessions(other.current.schedules).single()
        assertTrue(preview.preview.placements.none { it.start < occupied.end && occupied.start < it.end })
        assertTrue(preview.preview.rows.none { it.scheduleId.startsWith("external-demo-exam-") })
        o.vm.closeExamChange()
        assertEquals(source, o.vm.plans.value[0])
        assertTrue(o.vm.startExamChange(1, date)); advanceUntilIdle()
        assertTrue(o.vm.applyExamChange()); advanceUntilIdle()
        val saved = o.vm.plans.value[0]
        assertEquals(date, WireDateTime.parseOrNull(saved.original.examDate)!!.toLocalDate())
        assertEquals(preview.preview.rows, saved.current.schedules)
        assertEquals(source.checkIns, saved.checkIns)
        assertEquals(other, o.vm.plans.value[1])
        assertTrue(o.edits.previews.isEmpty() && o.edits.applied.isEmpty())
    }

    @Test fun demoExamWithInsufficientRoomKeepsTheOriginalDateAndRows() = runTest(dispatcher) {
        val source = asDemo(plan((1..5).map { row(it, 21 + it) }))
        val o = open(source)
        assertTrue(o.vm.startExamChange(1, today.plusDays(1))); advanceUntilIdle()
        assertTrue(o.vm.examChange.value is ExamChangeState.Failed)
        assertEquals(source, o.vm.planOne())
        assertEquals(0, o.saves())
        assertTrue(o.edits.previews.isEmpty() && o.edits.applied.isEmpty())
    }

    @Test fun demoRemainingPreviewDoesNotWriteUntilAppliedAndCancellationKeepsThePlan() = runTest(dispatcher) {
        val original = plan(listOf(row(1, 15), row(2, 18)), mapOf("study-1" to 50))
        val source = SessionPlan.register(1, original.original, original.current.copy(scheduleCsvFile = null), true)
            .copy(checkIns = original.checkIns)
        val opened = open(source)
        assertTrue(opened.vm.startRemainingReplan(1))
        advanceUntilIdle()
        val preview = opened.vm.examChange.value as ExamChangeState.Preview
        assertEquals(source, opened.vm.plans.value.single())
        assertTrue(opened.edits.previews.isEmpty())
        assertEquals(0, opened.saves())
        opened.vm.closeExamChange()
        assertEquals(source, opened.vm.plans.value.single())
        assertTrue(opened.vm.startRemainingReplan(1))
        advanceUntilIdle()
        assertTrue(opened.vm.applyExamChange())
        advanceUntilIdle()
        assertEquals(preview.preview.rows, opened.vm.plans.value.single().current.schedules)
        assertTrue(opened.vm.examChange.value is ExamChangeState.Done)
        assertTrue(opened.edits.applied.isEmpty())
        assertTrue(opened.saves() > 0)
    }

    @Test fun demoDayEditsSaveTogetherOnlyAtFinalConfirmationAndKeepReports() = runTest(dispatcher) {
        val source = SessionPlan.register(1, RemainingStudyFixtures.original,
            StudyPlanResponse(listOf(row(1, 18, 18), row(2, 18, 19))), true)
            .copy(checkIns = mapOf("study-1" to report(43)))
        val opened = open(source)
        val edits = listOf(CalendarTimeEdit(1, "study-1", now.withDayOfMonth(18).withHour(19)),
            CalendarTimeEdit(1, "study-2", now.withDayOfMonth(18).withHour(18)))
        assertEquals(source, opened.vm.plans.value.single())
        val result = opened.vm.applyCalendarTimeEdits(listOf(source), edits, true)
        assertTrue(result.applied)
        assertEquals(1, opened.saves())
        assertEquals(source.checkIns, opened.vm.plans.value.single().checkIns)
        assertEquals("2026/11/18/19/00", opened.vm.plans.value.single().current.schedules[0].startDate)
        assertEquals("2026/11/18/18/00", opened.vm.plans.value.single().current.schedules[1].startDate)
        assertTrue(opened.edits.applied.isEmpty())
    }

    @Test fun dayEditsRejectRemainingSamePlanOverlapWithoutWriting() = runTest(dispatcher) {
        val source = SessionPlan.register(1, RemainingStudyFixtures.original,
            StudyPlanResponse(listOf(row(1, 18, 18), row(2, 18, 19))), true)
        val opened = open(source)
        val result = opened.vm.applyCalendarTimeEdits(listOf(source),
            listOf(CalendarTimeEdit(1, "study-1", now.withDayOfMonth(18).withHour(19))), true)
        assertFalse(result.applied)
        assertEquals(source, opened.vm.plans.value.single())
        assertEquals(0, opened.saves())
    }

    @Test fun dayEditsOutsidePreferredHoursNeedConsentBeforeAnyWrite() = runTest(dispatcher) {
        val source = SessionPlan.register(1, RemainingStudyFixtures.original, StudyPlanResponse(listOf(row(1, 18, 18))), true)
        val opened = open(source)
        val edits = listOf(CalendarTimeEdit(1, "study-1", now.withDayOfMonth(18).withHour(8)))
        val review = opened.vm.applyCalendarTimeEdits(listOf(source), edits, false)
        assertFalse(review.applied)
        assertTrue(review.needsConsent)
        assertEquals(0, opened.saves())
        assertEquals(source, opened.vm.plans.value.single())
        assertTrue(opened.vm.applyCalendarTimeEdits(listOf(source), edits, true).applied)
        assertEquals(1, opened.saves())
    }

    @Test fun dayEditsCanSaveSchedulesFromTwoDemoPlansInOneLocalWrite() = runTest(dispatcher) {
        val first = SessionPlan.register(1, RemainingStudyFixtures.original, StudyPlanResponse(listOf(row(1, 18, 18))), true)
        val second = first.copy(ordinal = 2)
        val opened = open(first, listOf(second))
        val result = opened.vm.applyCalendarTimeEdits(listOf(first, second), listOf(
            CalendarTimeEdit(1, "study-1", now.withDayOfMonth(18).withHour(20)),
            CalendarTimeEdit(2, "study-1", now.withDayOfMonth(18).withHour(21))), true)
        assertTrue(result.applied)
        assertEquals(1, opened.saves())
        assertEquals(listOf("2026/11/18/20/00", "2026/11/18/21/00"),
            opened.vm.plans.value.map { it.current.schedules.single().startDate })
    }

    @Test fun doneRowAfterTheNewExamStaysAndTheRestIsPlacedAgain() = runTest(dispatcher) {
        val o = open(plan(listOf(row(1, 22), row(2, 23)), mapOf("study-1" to 100)))
        assertEquals(ExamChangeImpact.Ready(1, 1), ready(o))
        val shown = preview(o)
        assertEquals(listOf(PlanEditSource("study-2", 60)), o.edits.previews.single())
        assertEquals(setOf("study-2"), shown.moved)
        assertEquals(listOf("study-1"), shown.split.keep)
        assertTrue(o.vm.applyExamChange())
        advanceUntilIdle()
        val request = o.edits.applied.single()
        assertEquals(listOf("study-1"), request.keep)
        assertTrue(request.preview!!.rows.any { it.scheduleId == "study-1" })
        val after = o.vm.planOne()
        assertEquals(row(1, 22), after.current.schedules.first { it.scheduleId == "study-1" })
        assertEquals(report(100), after.checkInFor("study-1"))
        assertEquals(ExamChangeState.Done(1, newExam, 1, PlanEditKind.ExamDate, 1), o.vm.examChange.value)
    }

    @Test fun onlyDoneRowsAfterTheNewExamSaveInOneBatchWithoutAPreview() = runTest(dispatcher) {
        val o = open(plan(listOf(row(1, 22), row(2, 23), row(3, 18)), mapOf("study-1" to 100, "study-2" to 100)))
        assertEquals(ExamChangeImpact.Ready(0, 2), ready(o))
        assertTrue(o.vm.startExamChange(1, newExam))
        advanceUntilIdle()
        assertTrue(o.edits.previews.isEmpty())
        val request = o.edits.applied.single()
        assertNull(request.preview)
        assertEquals(listOf("study-1", "study-2"), request.keep)
        assertEquals(WireDateTime.format(newExam.atStartOfDay()), request.examDate)
        assertEquals(ExamChangeState.Done(1, newExam, 0, PlanEditKind.ExamDate, 2), o.vm.examChange.value)
        assertEquals(setOf(row(1, 22), row(2, 23), row(3, 18)), o.vm.planOne().current.schedules.toSet())
    }

    @Test fun rowWhoseRemainingStudyAFollowUpTookOverStaysLikeADoneRow() = runTest(dispatcher) {
        val o = open(plan(listOf(row(1, 22), row(2, 18, minutes = 30)), mapOf("study-1" to 50), mapOf("study-2" to FollowUpLink("study-1", 30))))
        assertEquals(ExamChangeImpact.Ready(0, 1), ready(o))
        assertTrue(o.vm.startExamChange(1, newExam))
        advanceUntilIdle()
        assertTrue(o.edits.previews.isEmpty())
        assertEquals(listOf("study-1"), o.edits.applied.single().keep)
    }

    @Test fun partlyMissedAndUnreportedRowsAreSourcesWithTheirRemainingMinutes() = runTest(dispatcher) {
        val o = open(plan(listOf(row(1, 22), row(2, 23), row(3, 24)), mapOf("study-1" to 25, "study-2" to 0)))
        assertEquals(ExamChangeImpact.Ready(3, 0), ready(o))
        val shown = preview(o)
        val expected = listOf(PlanEditSource("study-1", 45), PlanEditSource("study-2", 60), PlanEditSource("study-3", 60))
        assertEquals(expected, o.edits.previews.single())
        assertEquals(expected, shown.split.sources)
        assertTrue(shown.split.keep.isEmpty())
        assertEquals(setOf("study-1", "study-2", "study-3"), shown.moved)
        assertTrue(o.vm.applyExamChange())
        advanceUntilIdle()
        assertTrue(o.edits.applied.single().keep.isEmpty())
    }

    @Test fun unreadableReportRefusesTheChangeBeforeAnyRequest() = runTest(dispatcher) {
        // A row too long to count in minutes: the remaining study of the plan cannot be calculated.
        val o = open(plan(listOf(row(1, 22), ScheduleRow("study-2", at(23, 18, 0), "9999/12/31/00/00", "함수"))))
        assertEquals(ExamChangeImpact.Invalid("공부 기록을 읽을 수 없어요."), o.vm.examChangeImpact(1, newExam))
        assertFalse(o.vm.startExamChange(1, newExam))
        advanceUntilIdle()
        assertTrue(o.edits.previews.isEmpty())
        assertTrue(o.edits.applied.isEmpty())
        assertNull(o.vm.examChange.value)
    }

    @Test fun rowsBeforeTheNewExamAreNeverSourcesOrKept() = runTest(dispatcher) {
        val o = open(plan(listOf(row(1, 18), row(2, 19)), mapOf("study-1" to 100)))
        assertEquals(ExamChangeImpact.Ready(0, 0), ready(o))
        assertTrue(o.vm.startExamChange(1, newExam))
        advanceUntilIdle()
        assertTrue(o.edits.applied.single().keep.isEmpty())
    }

    /** A refused confirmation sends nothing and leaves the plan, the saved copy and the saved count alone. */
    private suspend fun TestScope.assertRefused(o: Opened, message: String, change: () -> Unit) {
        change()
        advanceUntilIdle()
        val plan = o.vm.planOne()
        val saves = o.saves()
        val bytes = o.disk.read()
        assertFalse(o.vm.applyExamChange())
        advanceUntilIdle()
        assertTrue(o.edits.applied.isEmpty())
        assertEquals(plan, o.vm.planOne())
        assertEquals(saves, o.saves())
        assertContentEquals(bytes, o.disk.read())
        val failed = o.vm.examChange.value as ExamChangeState.Failed
        assertEquals(message, failed.message)
        o.vm.closeExamChange()
        assertNull(o.vm.examChange.value)
    }

    private fun assertContentEquals(a: ByteArray?, b: ByteArray?) = assertArrayEquals(a, b)

    @Test fun changedPartlyReportAfterThePreviewIsRefusedAndANewPreviewUsesTheNewMinutes() = runTest(dispatcher) {
        val o = open(plan(listOf(row(1, 22), row(2, 23)), mapOf("study-1" to 25, "study-2" to 100)))
        assertEquals(listOf(PlanEditSource("study-1", 45)), preview(o).split.sources)
        assertRefused(o, staleDate) { assertTrue(o.vm.quickCheckIn(1, "study-1", 50)) }
        assertEquals(listOf(PlanEditSource("study-1", 30)), preview(o).split.sources)
        assertTrue(o.vm.applyExamChange())
        advanceUntilIdle()
        assertEquals(listOf("study-2"), o.edits.applied.single().keep)
        assertEquals(30, o.edits.applied.single().preview!!.placements.single().let {
            java.time.Duration.between(it.start, it.end).toMinutes().toInt()
        })
    }

    @Test fun rowReportedDoneAfterThePreviewIsNotPlacedAgainByTheNewPreview() = runTest(dispatcher) {
        val o = open(plan(listOf(row(1, 22), row(2, 23)), mapOf("study-1" to 25)))
        assertEquals(listOf(PlanEditSource("study-1", 45), PlanEditSource("study-2", 60)), preview(o).split.sources)
        assertRefused(o, staleDate) { assertTrue(o.vm.quickCheckIn(1, "study-1", 100)) }
        val again = preview(o)
        assertEquals(listOf(PlanEditSource("study-2", 60)), again.split.sources)
        assertEquals(listOf("study-1"), again.split.keep)
    }

    @Test fun keptRowReportedMissedAfterThePreviewIsRefused() = runTest(dispatcher) {
        val o = open(plan(listOf(row(1, 22), row(2, 23)), mapOf("study-1" to 100)))
        assertEquals(listOf("study-1"), preview(o).split.keep)
        assertRefused(o, staleDate) { assertTrue(o.vm.quickCheckIn(1, "study-1", 0)) }
        val again = preview(o)
        assertTrue(again.split.keep.isEmpty())
        assertEquals(listOf(PlanEditSource("study-1", 60), PlanEditSource("study-2", 60)), again.split.sources)
    }

    @Test fun deletedFollowUpAfterThePreviewIsRefusedForTheRowItHadTakenOver() = runTest(dispatcher) {
        val o = open(plan(listOf(row(1, 22), row(2, 18, minutes = 30), row(3, 23)), mapOf("study-1" to 50),
            mapOf("study-2" to FollowUpLink("study-1", 30))))
        val shown = preview(o)
        assertEquals(listOf("study-1"), shown.split.keep)
        assertEquals(listOf(PlanEditSource("study-3", 60)), shown.split.sources)
        assertRefused(o, staleDate) { assertTrue(o.vm.deleteSession(1, "study-2", "함수")) }
        assertEquals(listOf(PlanEditSource("study-1", 30), PlanEditSource("study-3", 60)), preview(o).split.sources)
    }

    @Test fun remainingReplanPreviewWithAChangedReportIsRefusedAndANewPreviewUsesTheNewMinutes() = runTest(dispatcher) {
        val o = open(plan(listOf(row(1, 22)), mapOf("study-1" to 25)))
        assertTrue(o.vm.startRemainingReplan(1))
        advanceUntilIdle()
        assertEquals(listOf(PlanEditSource("study-1", 45)), (o.vm.examChange.value as ExamChangeState.Preview).split.sources)
        assertRefused(o, staleRemaining) { assertTrue(o.vm.quickCheckIn(1, "study-1", 50)) }
        assertTrue(o.vm.startRemainingReplan(1))
        advanceUntilIdle()
        assertEquals(listOf(PlanEditSource("study-1", 30)), (o.vm.examChange.value as ExamChangeState.Preview).split.sources)
    }

    @Test fun unchangedRemainingReplanStillConfirmsWithoutAKeepList() = runTest(dispatcher) {
        val o = open(plan(listOf(row(1, 22)), mapOf("study-1" to 25)))
        assertTrue(o.vm.startRemainingReplan(1))
        advanceUntilIdle()
        assertTrue(o.vm.applyExamChange())
        advanceUntilIdle()
        val request = o.edits.applied.single()
        assertNull(request.examDate)
        assertTrue(request.keep.isEmpty())
        assertTrue(o.vm.examChange.value is ExamChangeState.Done)
    }

    @Test fun aWholePlanReplanIsLabelledAcrossPreviewApplyAndDismissal() = runTest(dispatcher) {
        val sink = RecordingSink()
        val telemetry = TaskTelemetry(sink, "alpha", "live", consented = { true })
        val o = open(plan(listOf(row(1, 22)), mapOf("study-1" to 25)), telemetry = telemetry)
        assertTrue(o.vm.startRemainingReplan(1))
        advanceUntilIdle()
        o.vm.closeExamChange()
        assertTrue(o.vm.startRemainingReplan(1))
        advanceUntilIdle()
        assertTrue(o.vm.applyExamChange())
        advanceUntilIdle()

        assertEquals(listOf("remaining_study:whole_plan_replan", "remaining_study:whole_plan_replan"), sink.startSources())
        assertEquals(listOf("remaining_study:whole_plan_replan:cancelled", "remaining_study:whole_plan_replan:success"),
            sink.sourcedResults().map { it.replace(":expected_rejection", "") })
        assertEquals(listOf("remaining_study:whole_plan_replan:review:dismissed", "remaining_study:whole_plan_replan:review:accepted"),
            sink.stages())
        assertEquals(listOf(TaskSource.WholePlanReplan, TaskSource.WholePlanReplan), o.edits.sources)
        // An exam-date change is not a remaining-study flow and carries no source.
        assertTrue(sink.named(TaskTelemetry.START).none { it.params["task"] == "exam_change" })
        assertAllowlisted(sink.events)
    }
    private suspend fun TestScope.savedPlan(o: Opened): SessionPlan =
        ((BytesPlanStore(o.disk, scope, dispatcher).load()) as PlanStoreLoad.Loaded).snapshot.plans.single()

    /** The three ways the apply request is reached: no preview, a previewed exam date and a previewed whole-plan replan. */
    private enum class Flow { DateOnly, DatePreview, Replan }

    private fun TestScope.openFlow(flow: Flow): Opened = when (flow) {
        Flow.DateOnly -> open(plan(listOf(row(1, 22), row(2, 23), row(3, 18)), mapOf("study-1" to 100, "study-2" to 100)))
        Flow.DatePreview -> open(plan(listOf(row(1, 22), row(2, 23)), mapOf("study-1" to 100)))
        Flow.Replan -> open(plan(listOf(row(1, 22)), mapOf("study-1" to 25)))
    }

    /** Starts and confirms [flow]; the apply request is the one that follows any preview. */
    private fun TestScope.confirm(o: Opened, flow: Flow) {
        when (flow) {
            Flow.DateOnly -> assertTrue(o.vm.startExamChange(1, newExam))
            Flow.DatePreview -> { preview(o); assertTrue(o.vm.applyExamChange()) }
            Flow.Replan -> {
                assertTrue(o.vm.startRemainingReplan(1)); advanceUntilIdle()
                assertTrue(o.vm.applyExamChange())
            }
        }
        advanceUntilIdle()
    }

    @Test fun failedApplyRecoveryFollowsTheStrictServerFailureRuleInEveryFlow() = runTest(dispatcher) {
        val cases = listOf(
            ApiError.ServerUnavailable("busy") to PlanRecovery.ReloadRequired,
            ApiError.ServerFailure(500) to PlanRecovery.ReloadRequired,
            ApiError.RequestTimeout("slow") to PlanRecovery.ReloadRequired,
            ApiError.Connection to PlanRecovery.ReloadRequired,
            ApiError.PlanConflict to PlanRecovery.ReloadRequired,
            ApiError.PlanNotFound to PlanRecovery.Missing,
            ApiError.Configuration to PlanRecovery.Ready,
            ApiError.InvalidInput("rejected") to PlanRecovery.Ready,
        )
        for (flow in Flow.values()) for ((error, recovery) in cases) {
            val label = "$flow $error"
            val o = openFlow(flow)
            val before = o.vm.planOne()
            o.edits.applyFailure = error
            confirm(o, flow)
            assertTrue(label, o.vm.examChange.value is ExamChangeState.Failed)
            assertEquals(label, 1, o.edits.applied.size)
            assertEquals(label, if (flow == Flow.DateOnly) 0 else 1, o.edits.previews.size)
            // Only a request that changes the exam date marks the stored context as unknown.
            val expected = before.copy(recovery = recovery,
                uncertainContextEdit = recovery == PlanRecovery.ReloadRequired && flow != Flow.Replan)
            assertEquals(label, expected, o.vm.planOne())
            assertEquals(label, expected, savedPlan(o))
            assertEquals(label, 0, o.server.reloads)
        }
    }

    @Test fun failedPreviewIsReadOnlyForEveryError() = runTest(dispatcher) {
        for (error in listOf(ApiError.ServerUnavailable("busy"), ApiError.ServerFailure(500), ApiError.PlanConflict, ApiError.PlanNotFound,
            ApiError.Configuration, ApiError.Connection)) {
            for (flow in listOf(Flow.DatePreview, Flow.Replan)) {
                val o = openFlow(flow)
                val before = o.vm.planOne()
                val saves = o.saveCalls()
                o.edits.previewFailure = error
                if (flow == Flow.Replan) assertTrue(o.vm.startRemainingReplan(1)) else assertTrue(o.vm.startExamChange(1, newExam))
                advanceUntilIdle()
                assertTrue("$flow $error", o.vm.examChange.value is ExamChangeState.Failed)
                assertEquals("$flow $error", 1, o.edits.previews.size)
                assertTrue(o.edits.applied.isEmpty())
                assertEquals(before, o.vm.planOne())
                assertEquals(saves, o.saveCalls())
            }
        }
    }

    @Test fun lostApplyResponseKeepsTheRowsUntilReloadAdoptsWhatTheServerStored() = runTest(dispatcher) {
        for (committed in listOf(true, false)) {
            val o = open(plan(listOf(row(1, 22), row(2, 23)), mapOf("study-1" to 100)))
            val shown = preview(o)
            o.edits.applyFailure = ApiError.RequestTimeout("slow")
            assertTrue(o.vm.applyExamChange())
            advanceUntilIdle()
            val uncertain = o.vm.planOne()
            assertEquals(PlanRecovery.ReloadRequired, uncertain.recovery)
            assertEquals(plan(listOf(row(1, 22), row(2, 23)), mapOf("study-1" to 100)).current, uncertain.current)
            assertEquals(PlanRecovery.ReloadRequired, savedPlan(o).recovery)
            assertEquals(1, o.edits.applied.size)

            val original = uncertain.original
            val storedExam = if (committed) shown.preview.examDate else original.examDate
            o.server.reloaded = ReloadOutcome.Loaded(if (committed) shown.preview.rows else uncertain.current.schedules, storedExam,
                AvailabilitySnapshot(original.weeklyAvailability, original.availabilityOverrides))
            assertTrue(o.vm.selectPlan(1))
            assertTrue(o.vm.reloadPlan(fromAdjustment = false))
            advanceUntilIdle()
            assertEquals(PlanRecovery.Ready, o.vm.planOne().recovery)
            assertFalse(o.vm.planOne().uncertainContextEdit)
            assertEquals(storedExam, o.vm.planOne().original.examDate)
            assertEquals((o.server.reloaded as ReloadOutcome.Loaded).schedules, o.vm.planOne().current.schedules)
            assertEquals(PlanRecovery.Ready, savedPlan(o).recovery)
            assertEquals(1, o.server.reloads)
            assertEquals(1, o.edits.applied.size)
        }
    }

    @Test fun failedLocalSaveAfterASavedExamChangeRetriesOnlyTheLocalWrite() = runTest(dispatcher) {
        val o = open(plan(listOf(row(1, 22), row(2, 23)), mapOf("study-1" to 100)))
        preview(o)
        // The marker is written before the request, the result after it.
        o.failSaves += o.saveCalls() + 2
        assertTrue(o.vm.applyExamChange())
        advanceUntilIdle()
        assertEquals(1, o.edits.applied.size)
        assertEquals(PlanStorage.SaveFailure, o.vm.storage.value)
        val shown = o.vm.planOne()
        assertEquals(PlanRecovery.Ready, shown.recovery)
        assertEquals(PlanRecovery.ReloadRequired, savedPlan(o).recovery)

        o.vm.retrySave()
        advanceUntilIdle()
        assertEquals(PlanStorage.Ready, o.vm.storage.value)
        assertEquals(1, o.edits.applied.size)
        assertEquals(0, o.server.reloads)
        assertEquals(shown, savedPlan(o))
    }
}
