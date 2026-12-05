package com.swpp.licenseplanner.ui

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

@OptIn(ExperimentalCoroutinesApi::class)
class ProgressCarryViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val now = LocalDateTime.of(2026, 11, 16, 17, 0)
    private val today: LocalDate = now.toLocalDate()
    private val scope = PlanStorageScope.of(false, "http://test/api/v1")
    private val draft = CreationDraft(TestFixtures.completeState(), CreationStep.AVAILABILITY, 0, null)

    private fun at(day: Int, hour: Int, minute: Int) = "2026/11/%02d/%02d/%02d".format(day, hour, minute)

    /** A study row on [day] from [hour]:[minute] lasting [minutes]. */
    private fun row(id: Int, day: Int, hour: Int, minute: Int, minutes: Int): ScheduleRow {
        val end = hour * 60 + minute + minutes
        return ScheduleRow("study-$id", at(day, hour, minute), at(day, end / 60, end % 60), "함수")
    }

    private fun report(percent: Int) = StudyCheckIn(StudyCheckIn.statusFor(percent), percent)

    /** A live plan whose first row is a past hour reported at 50% and whose second row is unreported. */
    private fun basePlan(first: ScheduleRow = row(1, 16, 9, 0, 60)): SessionPlan {
        val rows = listOf(first, row(2, 18, 18, 0, 60))
        return SessionPlan.register(1, RemainingStudyFixtures.original, StudyPlanResponse(rows, scheduleCsvFile = "plans/a.csv"), false)
            .copy(checkIns = mapOf(first.scheduleId to report(50)))
    }

    private inner class Store(val disk: MemoryPlanBytes) : LocalPlanStore {
        val real = BytesPlanStore(disk, scope, dispatcher)
        var count = 0
        val fail = mutableSetOf<Int>()
        override suspend fun load() = real.load()
        override suspend fun save(snapshot: PlanSnapshot): Boolean {
            if (++count in fail) return false
            return real.save(snapshot)
        }
    }

    private inner class Replans : RemainingStudyRepository {
        var failure: ApiError? = null
        /** Places each remainder whole on the next day at 18:00, however short it is. */
        var wholeRemainders = false
        override suspend fun replan(input: RemainingStudyInput): AdjustmentOutcome {
            failure?.let { return AdjustmentOutcome.Failure(it) }
            if (wholeRemainders) {
                val sources = input.work.instructions.map { it.scheduleId }.toSet()
                val placed = input.work.contributions.filter { it.remainingMinutes > 0 }.mapIndexed { index, c ->
                    val start = LocalDateTime.of(2026, 11, 17 + index, 18, 0)
                    c.source.copy(scheduleId = c.replacementId, startDate = WireDateTime.format(start),
                        endDate = WireDateTime.format(start.plusMinutes(c.remainingMinutes.toLong())))
                }
                val rows = (input.source.current.schedules.filterNot { it.scheduleId in sources } + placed).sortedBy { it.startDate }
                return AdjustmentOutcome.Success(StudyPlanResponse(rows, remainingCsv(rows), scheduleCsvFile = input.source.scheduleCsvFile))
            }
            val rows = RemainingStudy.place(input.source, input.work, input.replanFrom, now) ?: return AdjustmentOutcome.DemoNoSlot
            return AdjustmentOutcome.Success(StudyPlanResponse(rows, remainingCsv(rows), scheduleCsvFile = input.source.scheduleCsvFile))
        }
    }

    private class Server : AdjustmentRepository {
        var reloaded: List<ScheduleRow> = emptyList()
        var adjusted: StudyPlanResponse? = null
        override suspend fun adjust(input: AdjustmentInput): AdjustmentOutcome = AdjustmentOutcome.Success(requireNotNull(adjusted))
        override suspend fun reload(scheduleCsvFile: String?): ReloadOutcome = ReloadOutcome.Loaded(reloaded)
    }

    private class Edits : PlanEditRepository {
        var edited: StudyPlanResponse? = null
        var applied: StudyPlanResponse? = null
        var deletions: List<String> = emptyList()
        override suspend fun previewExamChange(plan: SessionPlan, examDate: String?, sources: List<PlanEditSource>,
                                               replanFrom: LocalDateTime, busy: List<BusyInterval>): PlanEditOutcome<PlanEditPreview> =
            error("unexpected preview")
        override suspend fun editSessions(plan: SessionPlan, additions: List<PlanEditPlacement>, deletions: List<String>,
                                          confirmOutside: Boolean, confirmOverlap: Boolean, busy: List<BusyInterval>):
            PlanEditOutcome<StudyPlanResponse> {
            this.deletions = deletions
            return PlanEditOutcome.Success(requireNotNull(edited))
        }
        override suspend fun applyExamChange(plan: SessionPlan, examDate: String?, preview: PlanEditPreview?,
                                             keepAfterExam: List<String>, busy: List<BusyInterval>):
            PlanEditOutcome<StudyPlanResponse> = PlanEditOutcome.Success(requireNotNull(applied))
    }

    private val questionItems = listOf("함수" to "B", "함수" to "B", "차트" to "B", "차트" to "B").mapIndexed { index, (topic, right) ->
        val id = 1 + index
        ReassessmentQuestion(Question(id, "문항 $id", mapOf("A" to "가", "B" to "나", "C" to "다", "D" to "라"), right, 1.0), topic, "해설 $id")
    }

    /** Server stand-in that re-splits with the shared rules at the test clock. */
    private inner class Reassessments : ReassessmentRepository {
        var commits = 0
        var alter: (List<ScheduleRow>) -> List<ScheduleRow> = { it }
        override suspend fun questions(certificationId: String) = ReassessmentQuestionsOutcome.Loaded(questionItems)
        override suspend fun preview(input: ReassessmentInput): ReassessmentOutcome = when (val result = resplit(input)) {
            is ResplitResult.Failed -> ReassessmentOutcome.Rejected(result.failure)
            is ResplitResult.Revised -> ReassessmentOutcome.Previewed(
                Reassessment.preview(input.source.original.certificationId, input.source.current.schedules, input.keep, input.replanFrom, result.rows))
        }
        override suspend fun commit(input: ReassessmentInput, previewed: List<ScheduleRow>): ReassessmentOutcome {
            commits++
            return when (val result = resplit(input)) {
                is ResplitResult.Failed -> ReassessmentOutcome.Rejected(result.failure)
                is ResplitResult.Revised -> {
                    val rows = alter(result.rows)
                    ReassessmentOutcome.Committed(StudyPlanResponse(rows, remainingCsv(rows), scheduleCsvFile = input.source.scheduleCsvFile))
                }
            }
        }
        private fun resplit(input: ReassessmentInput) = Reassessment.resplit(input.source.current.schedules, input.keep,
            input.topicAnswers, input.replanFrom, now, input.firstNewStudyId)
    }

    private class Opened(val vm: PlanFormViewModel, val store: Store, val server: Server, val edits: Edits,
                         val replans: Replans, val reassessments: Reassessments)

    @Before fun before() = Dispatchers.setMain(dispatcher)
    @After fun after() = Dispatchers.resetMain()

    private fun TestScope.open(plan: SessionPlan = basePlan(), disk: MemoryPlanBytes? = null): Opened {
        val bytes = disk ?: MemoryPlanBytes(PlanSnapshotCodec.encode(PlanSnapshot(listOf(plan), creationDraft = draft), scope).encodeToByteArray())
        val store = Store(bytes)
        val server = Server()
        val edits = Edits()
        val replans = Replans()
        val reassessments = Reassessments()
        val vm = PlanFormViewModel(object : QuestionRepository {
            override suspend fun load(certificationId: String) = QuestionOutcome.Loaded(TestFixtures.publicQuestions())
        }, object : PlanningRepository {
            override suspend fun generate(request: StudyPlanRequest): PlanOutcome = error("unexpected generation")
        }, server, today = today, planStore = store, remainingStudyRepository = replans, planEditRepository = edits,
            reassessmentRepository = reassessments, currentMinute = { now }, currentDate = { today })
        advanceUntilIdle()
        assertEquals(PlanStorage.Ready, vm.storage.value)
        return Opened(vm, store, server, edits, replans, reassessments)
    }

    private suspend fun saved(opened: Opened): SessionPlan = (opened.store.load() as PlanStoreLoad.Loaded).snapshot.plans.single()

    private fun PlanFormViewModel.planOne(): SessionPlan = plans.value.single()

    private fun overall(plan: SessionPlan) = PlanStats.of(plan, today).overall

    private fun assertFigures(plan: SessionPlan, minutes: Long, credited: Double) {
        val figures = overall(plan)
        assertEquals(minutes, figures.minutes)
        assertEquals(credited, figures.completedMinutes, 1e-9)
    }

    private fun TestScope.replan(o: Opened) {
        assertTrue(o.vm.startRemainingStudy(1))
        assertTrue(o.vm.confirmRemainingStudy())
        advanceUntilIdle()
    }

    @Test fun replanKeepsWorkloadAndCreditAndSavesCarriedMinutesWithTheRows() = runTest(dispatcher) {
        val o = open()
        val before = overall(o.vm.planOne())
        assertFigures(o.vm.planOne(), 120, 30.0)
        replan(o)
        val after = o.vm.planOne()
        assertEquals(mapOf("study-1" to CarriedWork("함수", 30)), after.carriedWork)
        assertFalse(after.isStudy("study-1"))
        assertFigures(after, 120, 30.0)
        assertEquals(before.progress, overall(after).progress)
        assertEquals(after, saved(o))
        assertEquals(PlanStorage.Ready, o.vm.storage.value)
    }

    @Test fun replanWithAFailedResponseLeavesRowsAndFiguresAlone() = runTest(dispatcher) {
        val o = open()
        val before = o.vm.planOne()
        val saves = o.store.count
        assertTrue(o.vm.startRemainingStudy(1))
        o.store.fail += saves + 1
        assertTrue(o.vm.confirmRemainingStudy())
        advanceUntilIdle()
        val after = o.vm.planOne()
        assertEquals(before.current, after.current)
        assertTrue(after.carriedWork.isEmpty())
        assertFigures(after, 120, 30.0)
    }

    @Test fun failedWriteShowsTheAdoptedFiguresAndRetryWritesTheSameSnapshot() = runTest(dispatcher) {
        val o = open()
        assertTrue(o.vm.startRemainingStudy(1))
        o.store.fail += o.store.count + 2 // the request marker saves; the result does not
        assertTrue(o.vm.confirmRemainingStudy())
        advanceUntilIdle()
        assertEquals(PlanStorage.SaveFailure, o.vm.storage.value)
        val shown = o.vm.planOne()
        assertEquals(mapOf("study-1" to CarriedWork("함수", 30)), shown.carriedWork)
        assertFigures(shown, 120, 30.0)
        assertFalse(saved(o) == shown)
        assertFalse(saved(o).carriedWork.isNotEmpty())

        o.vm.retrySave()
        advanceUntilIdle()
        assertEquals(PlanStorage.Ready, o.vm.storage.value)
        assertEquals(shown, o.vm.planOne())
        assertEquals(shown, saved(o))
        assertFigures(saved(o), 120, 30.0)
    }

    @Test fun figuresSurviveARestartAfterTheReplan() = runTest(dispatcher) {
        val o = open()
        replan(o)
        val figures = overall(o.vm.planOne())
        val restarted = open(disk = o.store.disk)
        assertEquals(o.vm.planOne(), restarted.vm.planOne())
        assertEquals(figures, overall(restarted.vm.planOne()))
        assertEquals(mapOf("study-1" to CarriedWork("함수", 30)), restarted.vm.planOne().carriedWork)
    }

    @Test fun reloadAdoptionCarriesTheCreditOfRowsTheServerNoLongerHas() = runTest(dispatcher) {
        val o = open(basePlan().copy(recovery = PlanRecovery.ReloadRequired, recoveryScheduleId = "study-1"))
        o.server.reloaded = listOf(row(3, 17, 18, 0, 30), row(2, 18, 18, 0, 60))
        assertTrue(o.vm.selectPlan(1))
        assertTrue(o.vm.reloadPlan())
        advanceUntilIdle()
        val after = o.vm.planOne()
        assertEquals(PlanRecovery.Ready, after.recovery)
        assertEquals(mapOf("study-1" to CarriedWork("함수", 30)), after.carriedWork)
        assertFigures(after, 120, 30.0)
        assertEquals(after, saved(o))
    }

    @Test fun aSixtyOneMinuteRowAtHalfKeepsItsWorkloadThroughTwoReloads() = runTest(dispatcher) {
        val first = open(basePlan(row(1, 16, 9, 0, 61)).copy(recovery = PlanRecovery.ReloadRequired, recoveryScheduleId = "study-1"))
        assertFigures(first.vm.planOne(), 121, 30.5)
        first.server.reloaded = listOf(row(3, 16, 10, 30, 31), row(2, 18, 18, 0, 60))
        assertTrue(first.vm.selectPlan(1))
        assertTrue(first.vm.reloadPlan())
        advanceUntilIdle()
        val replanned = first.vm.planOne()
        assertEquals(mapOf("study-1" to CarriedWork("함수", 30)), replanned.carriedWork)
        assertFigures(replanned, 121, 30.0)

        val reported = replanned.copy(checkIns = mapOf("study-3" to report(50)), recovery = PlanRecovery.ReloadRequired,
            recoveryScheduleId = "study-3")
        val second = open(reported)
        second.server.reloaded = listOf(row(4, 17, 10, 30, 16), row(2, 18, 18, 0, 60))
        assertTrue(second.vm.selectPlan(1))
        assertTrue(second.vm.reloadPlan())
        advanceUntilIdle()
        val again = second.vm.planOne()
        assertEquals(mapOf("study-1" to 30, "study-3" to 15), again.carriedWork.mapValues { it.value.minutes })
        assertFigures(again, 121, 45.0)
    }

    @Test fun adjustmentAdoptsTheServerRowsWithoutChangingTheFigures() = runTest(dispatcher) {
        val o = open()
        val moved = listOf(row(1, 16, 9, 0, 60), row(2, 19, 18, 0, 60))
        o.server.adjusted = StudyPlanResponse(moved, scheduleCsvFile = "plans/a.csv")
        assertTrue(o.vm.selectPlan(1))
        o.vm.selectFailedSession("study-2")
        assertTrue(o.vm.submitAdjustment())
        advanceUntilIdle()
        val after = o.vm.planOne()
        assertEquals(moved, after.current.schedules)
        assertTrue(after.carriedWork.isEmpty())
        assertFigures(after, 120, 30.0)
        assertEquals(after, saved(o))
    }

    @Test fun adjustmentThatDropsAReportedRowCarriesItsCredit() = runTest(dispatcher) {
        val o = open()
        o.server.adjusted = StudyPlanResponse(listOf(row(2, 18, 18, 0, 60)), scheduleCsvFile = "plans/a.csv")
        assertTrue(o.vm.selectPlan(1))
        o.vm.selectFailedSession("study-2")
        assertTrue(o.vm.submitAdjustment())
        advanceUntilIdle()
        assertEquals(mapOf("study-1" to CarriedWork("함수", 30)), o.vm.planOne().carriedWork)
        assertFigures(o.vm.planOne(), 90, 30.0)
    }

    @Test fun deletingAReportedRowKeepsItsCreditAndDropsItsRemainder() = runTest(dispatcher) {
        val o = open()
        o.edits.edited = StudyPlanResponse(listOf(row(2, 18, 18, 0, 60)), scheduleCsvFile = "plans/a.csv")
        assertTrue(o.vm.deleteSession(1, "study-1", "함수"))
        advanceUntilIdle()
        assertEquals(listOf("study-1"), o.edits.deletions)
        val after = o.vm.planOne()
        assertEquals(mapOf("study-1" to CarriedWork("함수", 30)), after.carriedWork)
        assertFigures(after, 90, 30.0)
        assertEquals(after, saved(o))
    }

    @Test fun deletingAnUnreportedRowDropsItsWorkload() = runTest(dispatcher) {
        val o = open()
        o.edits.edited = StudyPlanResponse(listOf(row(1, 16, 9, 0, 60)), scheduleCsvFile = "plans/a.csv")
        assertTrue(o.vm.deleteSession(1, "study-2", "함수"))
        advanceUntilIdle()
        val after = o.vm.planOne()
        assertTrue(after.carriedWork.isEmpty())
        assertFigures(after, 60, 30.0)
    }

    @Test fun examChangeKeepsTheTotalsAndSavesTheNewDate() = runTest(dispatcher) {
        val o = open()
        val wire = "2026/12/05/00/00"
        o.edits.applied = StudyPlanResponse(o.vm.planOne().current.schedules, scheduleCsvFile = "plans/a.csv")
        assertTrue(o.vm.startExamChange(1, LocalDate.of(2026, 12, 5)))
        advanceUntilIdle()
        val after = o.vm.planOne()
        assertEquals(wire, after.original.examDate)
        assertTrue(after.carriedWork.isEmpty())
        assertFigures(after, 120, 30.0)
        assertEquals(after, saved(o))
    }

    @Test fun replanWhoseResponseIsLostLeavesRowsAndFiguresAlone() = runTest(dispatcher) {
        val o = open()
        val before = o.vm.planOne()
        o.replans.failure = ApiError.ServerUnavailable("no response")
        replan(o)
        val after = o.vm.planOne()
        assertEquals(before.current, after.current)
        assertEquals(before.checkIns, after.checkIns)
        assertTrue(after.carriedWork.isEmpty())
        assertEquals(PlanRecovery.ReloadRequired, after.recovery)
        assertFigures(after, 120, 30.0)
        assertEquals(overall(before).progress, overall(after).progress)
        assertEquals(after, saved(o))
    }

    @Test fun replanPreviewThatIsNotConfirmedLeavesRowsFiguresAndStorageAlone() = runTest(dispatcher) {
        val o = open()
        val before = o.vm.planOne()
        val saves = o.store.count
        assertTrue(o.vm.startRemainingStudy(1))
        assertTrue(o.vm.remainingStudy.value is RemainingStudyState.Review)
        assertEquals(before, o.vm.planOne())
        assertTrue(o.vm.closeRemainingStudy())
        advanceUntilIdle()
        assertNull(o.vm.remainingStudy.value)
        assertEquals(before, o.vm.planOne())
        assertTrue(o.vm.planOne().carriedWork.isEmpty())
        assertFigures(o.vm.planOne(), 120, 30.0)
        assertEquals(saves, o.store.count)
        assertEquals(before, saved(o))
    }

    @Test fun freshProcessBeforeTheRetryReadsTheLastSavedRowsAndFigures() = runTest(dispatcher) {
        val o = open()
        val before = o.vm.planOne()
        assertTrue(o.vm.startRemainingStudy(1))
        o.store.fail += o.store.count + 2 // the request marker saves; the result does not
        assertTrue(o.vm.confirmRemainingStudy())
        advanceUntilIdle()
        assertEquals(PlanStorage.SaveFailure, o.vm.storage.value)
        val shown = o.vm.planOne()
        assertFalse(shown.current == before.current)

        val fresh = open(disk = o.store.disk)
        val read = fresh.vm.planOne()
        assertEquals(before.current.schedules, read.current.schedules)
        assertEquals(before.checkIns, read.checkIns)
        assertTrue(read.carriedWork.isEmpty())
        assertFigures(read, 120, 30.0)
        assertEquals(overall(before).progress, overall(read).progress)
        assertEquals(PlanStorage.Ready, fresh.vm.storage.value)
    }

    @Test fun aSixtyOneMinuteRowAtHalfKeepsItsWorkloadThroughTwoReplans() = runTest(dispatcher) {
        val only = row(1, 16, 9, 0, 61)
        val plan = SessionPlan.register(1, RemainingStudyFixtures.original, StudyPlanResponse(listOf(only), scheduleCsvFile = "plans/a.csv"), false)
            .copy(checkIns = mapOf("study-1" to report(50)))
        val first = open(plan)
        first.replans.wholeRemainders = true
        assertFigures(first.vm.planOne(), 61, 30.5)
        replan(first)
        val replanned = first.vm.planOne()
        assertEquals(mapOf("study-1" to CarriedWork("함수", 30)), replanned.carriedWork)
        val placed = replanned.current.schedules.single()
        assertEquals(31L, replanned.scheduledMinutes(placed.scheduleId))
        assertFigures(replanned, 61, 30.0)

        val reported = replanned.copy(checkIns = mapOf(placed.scheduleId to report(50)))
        val second = open(reported)
        second.replans.wholeRemainders = true
        assertFigures(second.vm.planOne(), 61, 45.5)
        replan(second)
        val again = second.vm.planOne()
        assertEquals(mapOf("study-1" to 30, placed.scheduleId to 15), again.carriedWork.mapValues { it.value.minutes })
        assertEquals(16L, again.current.schedules.sumOf { again.scheduledMinutes(it.scheduleId) ?: 0L })
        assertFigures(again, 61, 45.0)
        assertEquals(again, saved(second))
    }

    /** Past reported row, a reported row later, and two unreported rows the reassessment may revise. */
    private fun reassessable(): SessionPlan {
        val rows = listOf(row(1, 16, 9, 0, 60), row(2, 17, 18, 0, 60), row(3, 18, 18, 0, 60), row(4, 19, 18, 0, 60))
        return SessionPlan.register(1, RemainingStudyFixtures.original, StudyPlanResponse(rows, scheduleCsvFile = "plans/a.csv"), false)
            .copy(checkIns = mapOf("study-1" to report(50), "study-2" to report(50)))
    }

    private fun TestScope.reassess(o: Opened) {
        assertTrue(o.vm.startReassessment(1))
        advanceUntilIdle()
        questionItems.forEach { o.vm.answerReassessment(it.question.id, if (it.topic == "함수") "B" else "A") }
        assertTrue(o.vm.finishReassessmentQuiz())
        advanceUntilIdle()
        assertTrue(o.vm.previewReassessment())
        advanceUntilIdle()
        assertTrue((o.vm.reassessment.value as ReassessmentState.Preview).preview.hasChanges)
        assertTrue(o.vm.confirmReassessment())
        advanceUntilIdle()
    }

    @Test fun reassessmentRevisesOnlyUnreportedRowsAndKeepsEveryCredit() = runTest(dispatcher) {
        val o = open(reassessable())
        val before = o.vm.planOne()
        assertFigures(before, 240, 60.0)
        reassess(o)
        assertTrue(o.vm.reassessment.value is ReassessmentState.Done)
        val after = o.vm.planOne()
        assertFalse(after.current.schedules == before.current.schedules)
        assertEquals(before.current.schedules.filter { it.scheduleId in before.checkIns }, after.current.schedules.filter { it.scheduleId in before.checkIns })
        assertTrue(after.carriedWork.isEmpty())
        assertEquals(before.checkIns, after.checkIns)
        assertFigures(after, 240, 60.0)
        assertEquals(after, saved(o))
        assertFigures(open(disk = o.store.disk).vm.planOne(), 240, 60.0)
    }

    @Test fun reassessmentResultThatReplacesAReportedRowIsNotAdoptedAndKeepsItsCredit() = runTest(dispatcher) {
        val o = open(reassessable())
        val before = o.vm.planOne()
        o.reassessments.alter = { rows -> rows.filterNot { it.scheduleId == "study-2" } }
        reassess(o)
        assertEquals(1, o.reassessments.commits)
        assertTrue(o.vm.reassessment.value is ReassessmentState.Stopped)
        val after = o.vm.planOne()
        assertEquals(before.current, after.current)
        assertTrue(after.carriedWork.isEmpty())
        assertEquals(PlanRecovery.ReloadRequired, after.recovery)
        assertFigures(after, 240, 60.0)
    }
}
