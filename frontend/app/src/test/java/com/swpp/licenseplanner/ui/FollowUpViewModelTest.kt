package com.swpp.licenseplanner.ui

import com.swpp.licenseplanner.TestFixtures
import com.swpp.licenseplanner.data.*
import com.swpp.licenseplanner.data.model.*
import com.swpp.licenseplanner.domain.*
import com.swpp.licenseplanner.ui.screens.editedSessionDraft
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

/** Live follow-up sessions: the link between a follow-up row and its source through every outcome. */
@OptIn(ExperimentalCoroutinesApi::class)
class FollowUpViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private var now = LocalDateTime.of(2026, 11, 16, 17, 0)
    private val today: LocalDate = LocalDate.of(2026, 11, 16)
    private var scope = PlanStorageScope.of(false, "http://test/api/v1")
    private val draft = CreationDraft(TestFixtures.completeState(), CreationStep.AVAILABILITY, 0, null)

    private fun at(day: Int, hour: Int, minute: Int) = "2026/11/%02d/%02d/%02d".format(day, hour, minute)

    private fun row(id: Int, day: Int, hour: Int, minute: Int, minutes: Int): ScheduleRow {
        val end = hour * 60 + minute + minutes
        return ScheduleRow("study-$id", at(day, hour, minute), at(day, end / 60, end % 60), "함수")
    }

    private fun report(percent: Int) = StudyCheckIn(StudyCheckIn.statusFor(percent), percent)

    @Test fun deletionRemainsOfferedButBlockedDuringLocalProgressSave() = runTest(dispatcher) {
        val o = open(plan(listOf(source)))
        assertTrue(o.vm.canOfferSessionDeletion(1, "study-1"))
        assertTrue(o.vm.quickCheckIn(1, "study-1", 37))
        assertEquals(PlanStorage.Saving, o.vm.storage.value)
        assertTrue(o.vm.canOfferSessionDeletion(1, "study-1"))
        assertFalse(o.vm.canDeleteSession(1, "study-1"))
        assertFalse(o.vm.deleteSession(1, "study-1", "함수"))
        assertNull(o.vm.sessionDeletion.value)
        advanceUntilIdle()
        assertTrue(o.vm.canDeleteSession(1, "study-1"))
        assertEquals(37, saved(o).checkInFor("study-1")?.percent)
    }

    @Test fun todayConfirmationSavesMultiplePlansTogether() = runTest(dispatcher) {
        val o = open(listOf(plan(listOf(source)), plan(listOf(source), ordinal = 2, file = "plans/b.csv")))
        val result = async { o.vm.confirmTodayCheckIns(mapOf((1 to "study-1") to 37, (2 to "study-1") to 64)) }
        advanceUntilIdle()
        assertTrue(result.await())
        assertEquals(1, o.store.count)
        assertEquals(37, saved(o, 1).checkInFor("study-1")?.percent)
        assertEquals(64, saved(o, 2).checkInFor("study-1")?.percent)
    }

    @Test fun todayConfirmationRefusesInvalidBatchWithoutChangingAnyReport() = runTest(dispatcher) {
        val o = open(plan(listOf(source)))
        assertFalse(o.vm.quickCheckIns(mapOf((1 to "study-1") to 37, (1 to "missing") to 64)))
        assertNull(o.vm.planOf().checkInFor("study-1"))
        assertEquals(0, o.store.count)
    }

    @Test fun todayConfirmationFailureKeepsAllEditsForRetry() = runTest(dispatcher) {
        val o = open(listOf(plan(listOf(source)), plan(listOf(source), ordinal = 2, file = "plans/b.csv")))
        o.store.fail += 1
        val result = async { o.vm.confirmTodayCheckIns(mapOf((1 to "study-1") to 37, (2 to "study-1") to 64)) }
        advanceUntilIdle()
        assertFalse(result.await())
        assertEquals(PlanStorage.SaveFailure, o.vm.storage.value)
        assertNull(saved(o, 1).checkInFor("study-1"))
        o.vm.retrySave()
        advanceUntilIdle()
        assertEquals(PlanStorage.Ready, o.vm.storage.value)
        assertEquals(37, saved(o, 1).checkInFor("study-1")?.percent)
        assertEquals(64, saved(o, 2).checkInFor("study-1")?.percent)
    }

    private val source = row(1, 16, 9, 0, 60)
    private val followUpRow = row(2, 16, 18, 0, 30)
    private val link30 = FollowUpLink("study-1", 30)

    private fun plan(
        rows: List<ScheduleRow>, reports: Map<String, Int> = emptyMap(), links: Map<String, FollowUpLink> = emptyMap(),
        ordinal: Int = 1, file: String? = "plans/a.csv", original: StudyPlanRequest = RemainingStudyFixtures.original,
    ) = SessionPlan.register(ordinal, original, StudyPlanResponse(rows, scheduleCsvFile = file), file == null).copy(
        checkIns = reports.mapValues { report(it.value) }, followUps = links)

    /** A 60-minute source reported partly/50 and nothing else. */
    private fun sourceOnly() = plan(listOf(source), mapOf("study-1" to 50))

    /** The same source with an unreported 30-minute follow-up that took over 30 minutes. */
    private fun withFollowUp(reported: Int? = null) = plan(listOf(source, followUpRow),
        mapOf("study-1" to 50) + listOfNotNull(reported?.let { "study-2" to it }), mapOf("study-2" to link30))

    private class Store(val scope: String, val disk: MemoryPlanBytes, dispatcher: CoroutineDispatcher) : LocalPlanStore {
        val real = BytesPlanStore(disk, scope, dispatcher)
        val saved = mutableListOf<PlanSnapshot>()
        var count = 0
        val fail = mutableSetOf<Int>()
        override suspend fun load() = real.load()
        override suspend fun save(snapshot: PlanSnapshot): Boolean {
            if (++count in fail) return false
            return real.save(snapshot).also { if (it) saved += snapshot }
        }
    }

    private class Server : AdjustmentRepository {
        var reloaded: List<ScheduleRow> = emptyList()
        override suspend fun adjust(input: AdjustmentInput): AdjustmentOutcome = error("unexpected adjustment")
        override suspend fun reload(scheduleCsvFile: String?): ReloadOutcome = ReloadOutcome.Loaded(reloaded)
    }

    private class EditRequest(
        val additions: List<PlanEditPlacement>, val deletions: List<String>, val outside: Boolean, val overlap: Boolean,
    )

    /** Answers like the live endpoints: fresh consecutive IDs from the first unreserved number, one row per piece. */
    private class Edits(val rowsOf: (SessionPlan, List<PlanEditPlacement>, List<String>) -> List<ScheduleRow>) : PlanEditRepository {
        val requests = mutableListOf<EditRequest>()
        val previews = mutableListOf<List<PlanEditSource>>()
        val applied = mutableListOf<PlanEditPreview>()
        var outcome: PlanEditOutcome<StudyPlanResponse>? = null
        var latestSaved: () -> PlanSnapshot? = { null }
        var savedAtRequest: PlanSnapshot? = null
        /** Pieces in minutes per source for the next preview; a source without an entry is placed whole. */
        var pieces: Map<String, List<Int>> = emptyMap()
        var shortened: List<ShortenedSession> = emptyList()
        var applyDelegate: PlanEditRepository? = null
        /** Holds the next session edit's answer until completed. */
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun editSessions(plan: SessionPlan, additions: List<PlanEditPlacement>, deletions: List<String>,
                                          confirmOutside: Boolean, confirmOverlap: Boolean, busy: List<BusyInterval>):
            PlanEditOutcome<StudyPlanResponse> {
            requests += EditRequest(additions, deletions, confirmOutside, confirmOverlap)
            savedAtRequest = latestSaved()
            gate?.let { gate = null; it.await() }
            return outcome ?: PlanEditOutcome.Success(StudyPlanResponse(rowsOf(plan, additions, deletions),
                scheduleCsvFile = plan.scheduleCsvFile))
        }

        override suspend fun previewExamChange(plan: SessionPlan, examDate: String?, sources: List<PlanEditSource>,
                                               replanFrom: LocalDateTime, busy: List<BusyInterval>): PlanEditOutcome<PlanEditPreview> {
            previews += sources
            var next = highestReservedStudyId(plan)
            var start = LocalDateTime.of(2026, 11, 17, 18, 0)
            val placements = sources.flatMap { item ->
                val topic = plan.current.schedules.first { it.scheduleId == item.scheduleId }.topic
                (pieces[item.scheduleId] ?: listOf(item.minutes)).map { minutes ->
                    val id = "study-${++next}"
                    PlanEditPlacement(id, item.scheduleId, start, start.plusMinutes(minutes.toLong()), topic)
                        .also { start = start.plusMinutes(minutes.toLong()) }
                }
            }
            val rows = plan.current.schedules.filter { row -> sources.none { it.scheduleId == row.scheduleId } } +
                placements.map { ScheduleRow(it.scheduleId, WireDateTime.format(it.start), WireDateTime.format(it.end), it.topic) }
            return PlanEditOutcome.Success(PlanEditPreview("r1", plan.original.examDate, replanFrom, sources, placements, shortened,
                rows.sortedWith(compareBy({ it.startDate }, { it.endDate }, { it.scheduleId })), null))
        }

        override suspend fun applyExamChange(plan: SessionPlan, examDate: String?, preview: PlanEditPreview?,
                                             keepAfterExam: List<String>, busy: List<BusyInterval>):
            PlanEditOutcome<StudyPlanResponse> {
            preview?.let { applied += it }
            applyDelegate?.let { return it.applyExamChange(plan, examDate, preview, keepAfterExam, busy) }
            return PlanEditOutcome.Success(StudyPlanResponse(requireNotNull(preview).rows, scheduleCsvFile = plan.scheduleCsvFile))
        }
    }

    private object Denied : CalendarReadRepository {
        override suspend fun read(window: CalendarReadWindow): CalendarReadOutcome = CalendarReadOutcome.PermissionMissing
    }

    private class Opened(val vm: PlanFormViewModel, val store: Store, val server: Server, val edits: Edits)

    @Before fun before() = Dispatchers.setMain(dispatcher)
    @After fun after() = Dispatchers.resetMain()

    private fun edited(plan: SessionPlan, additions: List<PlanEditPlacement>, deletions: List<String>): List<ScheduleRow> =
        (plan.current.schedules.filterNot { it.scheduleId in deletions } +
            additions.map { ScheduleRow(it.scheduleId, WireDateTime.format(it.start), WireDateTime.format(it.end), it.topic) })
            .sortedWith(compareBy({ it.startDate }, { it.endDate }, { it.scheduleId }))

    private fun TestScope.open(plans: List<SessionPlan>, disk: MemoryPlanBytes? = null,
                               calendar: CalendarReadRepository = Denied): Opened {
        val bytes = disk ?: MemoryPlanBytes(PlanSnapshotCodec.encode(PlanSnapshot(plans, creationDraft = draft,
            nextOrdinal = plans.maxOf { it.ordinal } + 1), scope).encodeToByteArray())
        val store = Store(scope, bytes, dispatcher)
        val server = Server()
        val edits = Edits(::edited)
        edits.latestSaved = { store.saved.lastOrNull() }
        val vm = PlanFormViewModel(object : QuestionRepository {
            override suspend fun load(certificationId: String) = QuestionOutcome.Loaded(TestFixtures.publicQuestions())
        }, object : PlanningRepository {
            override suspend fun generate(request: StudyPlanRequest): PlanOutcome = error("unexpected generation")
        }, server, today = today, planStore = store, planEditRepository = edits, calendarReadRepository = calendar,
            currentMinute = { now }, currentDate = { now.toLocalDate() })
        advanceUntilIdle()
        assertEquals(PlanStorage.Ready, vm.storage.value)
        return Opened(vm, store, server, edits)
    }

    private fun TestScope.open(plan: SessionPlan, disk: MemoryPlanBytes? = null, calendar: CalendarReadRepository = Denied) =
        open(listOf(plan), disk, calendar)

    private fun PlanFormViewModel.planOf(ordinal: Int = 1): SessionPlan = plans.value.first { it.ordinal == ordinal }

    private suspend fun saved(o: Opened, ordinal: Int = 1): SessionPlan =
        (o.store.load() as PlanStoreLoad.Loaded).snapshot.plans.first { it.ordinal == ordinal }

    private fun overall(plan: SessionPlan) = PlanStats.of(plan, today).overall

    private fun assertFigures(plan: SessionPlan, minutes: Long, credited: Double) {
        assertEquals(minutes, overall(plan).minutes)
        assertEquals(credited, overall(plan).completedMinutes, 1e-9)
    }

    private fun minutesOf(draft: SessionDraft) = Duration.between(draft.start, draft.end).toMinutes().toInt()

    private fun TestScope.reload(o: Opened, rows: List<ScheduleRow>) {
        o.server.reloaded = rows
        assertTrue(o.vm.selectPlan(1))
        assertTrue(o.vm.reloadPlan())
        advanceUntilIdle()
    }

    private fun TestScope.replan(o: Opened) {
        assertTrue(o.vm.startRemainingReplan(1))
        advanceUntilIdle()
        assertTrue(o.vm.examChange.value is ExamChangeState.Preview)
        assertTrue(o.vm.applyExamChange())
        advanceUntilIdle()
        assertTrue(o.vm.examChange.value is ExamChangeState.Done)
        o.vm.closeExamChange()
    }

    private suspend fun TestScope.addFollowUp(o: Opened, minutes: Int? = null): SessionDraft {
        val offered = requireNotNull(o.vm.followUpDraft(1, "study-1"))
        val sent = if (minutes == null) offered else offered.copy(end = offered.start.plusMinutes(minutes.toLong()))
        assertTrue(o.vm.addSession(sent))
        advanceUntilIdle()
        return sent
    }

    @Test fun followUpOfferedAndAddedKeepsProgressUntilItIsReportedDone() = runTest(dispatcher) {
        val o = open(sourceOnly())
        assertEquals(30, o.vm.followUpMinutes(1, "study-1"))
        val offered = requireNotNull(o.vm.followUpDraft(1, "study-1"))
        assertEquals("study-1", offered.followUpSource)
        assertEquals("함수", offered.topic)
        assertEquals(30, minutesOf(offered))

        assertTrue(o.vm.addSession(offered))
        advanceUntilIdle()
        val request = o.edits.requests.single()
        assertEquals(listOf(PlanEditPlacement("study-2", "study-2", offered.start, offered.end, "함수")), request.additions)
        assertTrue(request.deletions.isEmpty())
        assertFalse(request.outside)
        assertFalse(request.overlap)
        // The snapshot saved before sending already holds the pending link and the reload requirement.
        val beforeSend = requireNotNull(o.edits.savedAtRequest).plans.single()
        assertEquals(PlanRecovery.ReloadRequired, beforeSend.recovery)
        assertEquals(mapOf("study-2" to FollowUpLink("study-1", 30, FollowUpPending.ADD)), beforeSend.followUps)

        val after = o.vm.planOf()
        assertEquals(mapOf("study-2" to link30), after.followUps)
        assertEquals(PlanRecovery.Ready, after.recovery)
        assertFigures(after, 60, 30.0)
        assertEquals(50, overall(after).progress)
        assertEquals(after, saved(o))
        assertNull(o.vm.followUpMinutes(1, "study-1"))

        now = LocalDateTime.of(2026, 11, 16, 20, 0)
        assertTrue(o.vm.quickCheckIn(1, "study-2", 100))
        advanceUntilIdle()
        assertFigures(o.vm.planOf(), 60, 60.0)
        assertEquals(100, overall(o.vm.planOf()).progress)
    }

    @Test fun followUpDraftFindsFreeTimeFromThePlansRowsWithoutCalendarAccess() = runTest(dispatcher) {
        val alone = open(sourceOnly())
        val first = requireNotNull(alone.vm.followUpDraft(1, "study-1"))
        assertEquals(LocalDateTime.of(2026, 11, 16, 18, 0), first.start)

        val other = plan(listOf(row(1, 16, 18, 0, 60)), ordinal = 2, file = "plans/b.csv")
        val shared = open(listOf(sourceOnly(), other))
        val second = requireNotNull(shared.vm.followUpDraft(1, "study-1"))
        assertEquals(LocalDateTime.of(2026, 11, 16, 19, 0), second.start)
        assertEquals(30, minutesOf(second))
    }

    @Test fun followUpDraftFallsBackToTomorrowEveningOnlyWhenNoTimeIsFree() = runTest(dispatcher) {
        val closing = RemainingStudyFixtures.original.copy(examDate = at(16, 17, 30))
        val o = open(plan(listOf(source), mapOf("study-1" to 50), original = closing))
        val offered = requireNotNull(o.vm.followUpDraft(1, "study-1"))
        assertEquals(LocalDateTime.of(2026, 11, 17, 19, 0), offered.start)
        assertEquals("study-1", offered.followUpSource)
    }

    @Test fun aLongerSessionHandsOverOnlyTheRest() = runTest(dispatcher) {
        val o = open(sourceOnly())
        addFollowUp(o, minutes = 45)
        val after = o.vm.planOf()
        assertEquals(mapOf("study-2" to link30), after.followUps)
        assertFigures(after, 75, 30.0)
        assertEquals(40, overall(after).progress)
        assertNull(o.vm.followUpMinutes(1, "study-1"))
    }

    @Test fun aShorterSessionLeavesTheRestOffered() = runTest(dispatcher) {
        val o = open(sourceOnly())
        addFollowUp(o, minutes = 20)
        val after = o.vm.planOf()
        assertEquals(mapOf("study-2" to FollowUpLink("study-1", 20)), after.followUps)
        assertFigures(after, 60, 30.0)
        assertEquals(10, o.vm.followUpMinutes(1, "study-1"))
    }

    @Test fun replanningAnUnreportedFollowUpMovesItsWorkOnceUnderAFreshId() = runTest(dispatcher) {
        val o = open(withFollowUp())
        replan(o)
        assertEquals(listOf(listOf(PlanEditSource("study-2", 30))), o.edits.previews)
        val placed = o.edits.applied.single().placements.single()
        assertEquals("study-3", placed.scheduleId)
        assertEquals("study-2", placed.sourceScheduleId)

        val after = o.vm.planOf()
        assertEquals(listOf("study-1", "study-3"), after.current.schedules.map { it.scheduleId })
        assertEquals(mapOf("study-2" to link30), after.followUps)
        assertTrue(after.carriedWork.isEmpty())
        assertNull(after.checkInFor("study-3"))
        assertFigures(after, 60, 30.0)
        assertEquals(50, overall(after).progress)

        replan(o)
        assertEquals(listOf(PlanEditSource("study-3", 30)), o.edits.previews.last())
        assertEquals("study-4", o.edits.applied.last().placements.single().scheduleId)
        assertFigures(o.vm.planOf(), 60, 30.0)
    }

    @Test fun replanningAPartlyFollowUpCarriesItsCreditAndPlacesItsRest() = runTest(dispatcher) {
        now = LocalDateTime.of(2026, 11, 16, 20, 0)
        val o = open(withFollowUp(reported = 50))
        replan(o)
        assertEquals(listOf(listOf(PlanEditSource("study-2", 15))), o.edits.previews)
        val placed = o.edits.applied.single().placements.single()
        assertEquals("study-3", placed.scheduleId)
        assertEquals(15, Duration.between(placed.start, placed.end).toMinutes().toInt())

        val after = o.vm.planOf()
        assertEquals(mapOf("study-2" to CarriedWork("함수", 15)), after.carriedWork)
        assertEquals(mapOf("study-2" to link30), after.followUps)
        assertFigures(after, 60, 45.0)
        assertEquals(75, overall(after).progress)
    }

    @Test fun anUnreportedSixtyMinuteFollowUpMayBePlacedAsTwoHalves() = runTest(dispatcher) {
        val long = row(1, 16, 9, 0, 120)
        val hour = row(2, 16, 18, 0, 60)
        val o = open(plan(listOf(long, hour), mapOf("study-1" to 50), mapOf("study-2" to FollowUpLink("study-1", 60))))
        assertFigures(o.vm.planOf(), 120, 60.0)
        o.edits.pieces = mapOf("study-2" to listOf(30, 30))
        replan(o)
        assertEquals(listOf(PlanEditSource("study-2", 60)), o.edits.previews.single())
        assertEquals(listOf(30, 30), o.edits.applied.single().placements.map { Duration.between(it.start, it.end).toMinutes().toInt() })
        val after = o.vm.planOf()
        assertEquals(listOf("study-1", "study-3", "study-4"), after.current.schedules.map { it.scheduleId })
        assertEquals(mapOf("study-2" to FollowUpLink("study-1", 60)), after.followUps)
        assertFigures(after, 120, 60.0)
    }

    @Test fun confirmedShortenedSessionsKeepTheSurvivingRowAndTheFigures() = runTest(dispatcher) {
        now = LocalDateTime.of(2026, 11, 16, 15, 0)
        val doneRow = row(1, 16, 18, 0, 20)
        val partlyRow = row(2, 16, 18, 20, 60)
        val o = open(plan(listOf(doneRow, partlyRow), mapOf("study-1" to 100, "study-2" to 50)))
        val before = overall(o.vm.planOf())
        assertFigures(o.vm.planOf(), 80, 50.0)
        o.edits.shortened = listOf(ShortenedSession(at(16, 18, 0), at(16, 18, 20), 20))

        val server = MockWebServer().apply { start() }
        try {
            val placed = ScheduleRow("study-3", at(17, 18, 0), at(17, 18, 30), "함수")
            val rows = listOf(doneRow, placed)
            server.enqueue(MockResponse().setBody("""{"action":"edited_schedule","schedule_csv_file":"plans/a.csv","revision":"r2",
                |"exam_date":"2026/11/30/00/00","schedules":${ApiJson.encodeToString(ListSerializer(ScheduleRow.serializer()), rows)}}"""
                .trimMargin()))
            o.edits.applyDelegate = LivePlanEditRepository(server.url("/api/v1/").toString(), io = dispatcher)
            replan(o)

            assertEquals(listOf(PlanEditSource("study-2", 30)), o.edits.previews.single())
            val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
            val confirmed = body.getValue("confirm_shortened_sessions").jsonArray
            assertEquals(1, confirmed.size)
            val interval = confirmed.single().jsonObject
            assertEquals(at(16, 18, 0), interval.getValue("start_date").toString().trim('"'))
            assertEquals(at(16, 18, 20), interval.getValue("end_date").toString().trim('"'))
            assertEquals("20", interval.getValue("duration_minutes").toString())
        } finally {
            server.shutdown()
        }
        val after = o.vm.planOf()
        assertEquals(doneRow, after.current.schedules.first())
        assertEquals(report(100), after.checkInFor("study-1"))
        assertEquals(mapOf("study-2" to CarriedWork("함수", 30)), after.carriedWork)
        assertNull(after.checkInFor("study-3"))
        assertFigures(after, 80, 50.0)
        assertEquals(before.progress, overall(after).progress)
    }

    @Test fun deletingAnUnreportedFollowUpOffersItsMinutesAgain() = runTest(dispatcher) {
        val o = open(withFollowUp())
        assertNull(o.vm.followUpMinutes(1, "study-1"))
        assertTrue(o.vm.deleteSession(1, "study-2", "함수"))
        advanceUntilIdle()
        val request = o.edits.requests.single()
        assertEquals(listOf("study-2"), request.deletions)
        assertTrue(request.additions.isEmpty())
        assertEquals(FollowUpPending.DELETE, requireNotNull(o.edits.savedAtRequest).plans.single().followUps.getValue("study-2").pending)
        val after = o.vm.planOf()
        assertTrue(after.followUps.isEmpty())
        assertTrue(after.carriedWork.isEmpty())
        assertEquals(30, o.vm.followUpMinutes(1, "study-1"))
        assertFigures(after, 60, 30.0)
        assertEquals(after, saved(o))
    }

    @Test fun aDeletionAlreadySentIsNoLongerUndoneAndStaysHidden() = runTest(dispatcher) {
        val o = open(withFollowUp())
        val answer = CompletableDeferred<Unit>().also { o.edits.gate = it }
        assertTrue(o.vm.deleteSession(1, "study-2", "함수"))
        assertEquals("study-2", o.vm.sessionDeletion.value?.scheduleId)
        advanceTimeBy(8_001)
        runCurrent()
        assertEquals(1, o.edits.requests.size)
        assertNull(o.vm.sessionDeletion.value)
        assertEquals(listOf("study-2"), o.vm.deletionsSending.value.map { it.scheduleId })
        o.vm.undoSessionDeletion()
        assertEquals(listOf("study-2"), o.vm.deletionsSending.value.map { it.scheduleId })
        assertFalse(o.vm.deleteSession(1, "study-1", "함수"))
        answer.complete(Unit)
        advanceUntilIdle()
        assertTrue(o.vm.deletionsSending.value.isEmpty())
        assertTrue(o.vm.planOf().current.schedules.none { it.scheduleId == "study-2" })
    }

    @Test fun aDeletionWhoseUndoTimeEndsDuringAnotherEditIsSentAfterIt() = runTest(dispatcher) {
        val o = open(sourceOnly())
        val offered = requireNotNull(o.vm.followUpDraft(1, "study-1"))
        assertTrue(o.vm.deleteSession(1, "study-1", "함수"))
        val answer = CompletableDeferred<Unit>().also { o.edits.gate = it }
        assertTrue(o.vm.addSession(offered))
        advanceTimeBy(20_000)
        runCurrent()
        assertEquals(1, o.edits.requests.size)
        assertTrue(o.edits.requests.single().deletions.isEmpty())
        answer.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(listOf("study-1")), o.edits.requests.drop(1).map { it.deletions })
        assertTrue(o.vm.deletionsSending.value.isEmpty())
    }

    @Test fun deletingAReportedFollowUpOffersOnlyTheUncreditedMinutesAgain() = runTest(dispatcher) {
        now = LocalDateTime.of(2026, 11, 16, 20, 0)
        val o = open(withFollowUp(reported = 50))
        assertTrue(o.vm.deleteSession(1, "study-2", "함수"))
        advanceUntilIdle()
        val after = o.vm.planOf()
        assertEquals(mapOf("study-2" to FollowUpLink("study-1", 15)), after.followUps)
        assertEquals(mapOf("study-2" to CarriedWork("함수", 15)), after.carriedWork)
        assertEquals(15, o.vm.followUpMinutes(1, "study-1"))
        assertFigures(after, 60, 45.0)
    }

    /** A deletion of the follow-up whose answer is lost, then a restart on the same storage. */
    private fun TestScope.lostFollowUpDeletion(original: SessionPlan): Opened {
        val first = open(original)
        first.edits.outcome = PlanEditOutcome.Failure(ApiError.ServerUnavailable(null))
        assertTrue(first.vm.deleteSession(1, "study-2", "함수"))
        advanceUntilIdle()
        assertEquals(PlanRecovery.ReloadRequired, first.vm.planOf().recovery)
        assertEquals(FollowUpPending.DELETE, first.vm.planOf().followUps.getValue("study-2").pending)
        val restarted = open(original, disk = first.store.disk)
        assertEquals(PlanRecovery.ReloadRequired, restarted.vm.planOf().recovery)
        assertEquals(FollowUpPending.DELETE, restarted.vm.planOf().followUps.getValue("study-2").pending)
        return restarted
    }

    @Test fun lostDeletionOfAnUnreportedFollowUpThenReloadWithoutItRestoresTheOffer() = runTest(dispatcher) {
        val o = lostFollowUpDeletion(withFollowUp())
        reload(o, listOf(source))
        val after = o.vm.planOf()
        assertTrue(after.followUps.isEmpty())
        assertEquals(30, o.vm.followUpMinutes(1, "study-1"))
        assertFigures(after, 60, 30.0)
    }

    @Test fun lostDeletionOfAReportedFollowUpThenReloadWithoutItRestoresTheOffer() = runTest(dispatcher) {
        now = LocalDateTime.of(2026, 11, 16, 20, 0)
        val o = lostFollowUpDeletion(withFollowUp(reported = 50))
        reload(o, listOf(source))
        val after = o.vm.planOf()
        assertEquals(mapOf("study-2" to FollowUpLink("study-1", 15)), after.followUps)
        assertEquals(mapOf("study-2" to CarriedWork("함수", 15)), after.carriedWork)
        assertEquals(15, o.vm.followUpMinutes(1, "study-1"))
        assertFigures(after, 60, 45.0)
    }

    @Test fun lostDeletionThenReloadStillHoldingTheFollowUpLeavesThePlanUnchanged() = runTest(dispatcher) {
        for (reported in listOf<Int?>(null, 50)) {
            now = LocalDateTime.of(2026, 11, 16, 20, 0)
            val original = withFollowUp(reported)
            val o = lostFollowUpDeletion(original)
            reload(o, original.current.schedules)
            assertEquals(original, o.vm.planOf())
            assertEquals(original, saved(o))
        }
    }

    private fun sourceDeletionRows() = listOf(followUpRow)

    @Test fun deletingTheSourceOfALinkedFollowUpKeepsItsCreditAndNeverOffersMore() = runTest(dispatcher) {
        val original = withFollowUp()
        val confirmed = open(original)
        assertTrue(confirmed.vm.deleteSession(1, "study-1", "함수"))
        advanceUntilIdle()
        val dropped = confirmed.vm.planOf()
        assertEquals(mapOf("study-1" to CarriedWork("함수", 30)), dropped.carriedWork)
        assertEquals(mapOf("study-2" to link30), dropped.followUps)
        assertFigures(dropped, 60, 30.0)
        assertNull(confirmed.vm.followUpMinutes(1, "study-2"))

        // A later reload that brings the source back reactivates the link: still 60, never 90.
        val restored = open(dropped.copy(recovery = PlanRecovery.ReloadRequired))
        reload(restored, listOf(source, followUpRow))
        assertTrue(restored.vm.planOf().carriedWork.isEmpty())
        assertFigures(restored.vm.planOf(), 60, 30.0)
        assertNull(restored.vm.followUpMinutes(1, "study-1"))
        assertNull(restored.vm.followUpMinutes(1, "study-2"))
    }

    @Test fun lostDeletionOfTheSourceReconcilesLikeAConfirmedOne() = runTest(dispatcher) {
        val original = withFollowUp()
        val first = open(original)
        first.edits.outcome = PlanEditOutcome.Failure(ApiError.ServerUnavailable(null))
        assertTrue(first.vm.deleteSession(1, "study-1", "함수"))
        advanceUntilIdle()
        assertEquals(mapOf("study-2" to link30), first.vm.planOf().followUps)

        val gone = open(original, disk = MemoryPlanBytes(first.store.disk.committed))
        reload(gone, sourceDeletionRows())
        assertEquals(mapOf("study-1" to CarriedWork("함수", 30)), gone.vm.planOf().carriedWork)
        assertFigures(gone.vm.planOf(), 60, 30.0)
        assertNull(gone.vm.followUpMinutes(1, "study-2"))

        val still = open(original, disk = MemoryPlanBytes(first.store.disk.committed))
        reload(still, original.current.schedules)
        assertEquals(original, still.vm.planOf())
        assertFigures(still.vm.planOf(), 60, 30.0)
        assertNull(still.vm.followUpMinutes(1, "study-1"))
    }

    @Test fun aRefusedOrConsentNeededAdditionLeavesNoLinkAndFreesTheId() = runTest(dispatcher) {
        val o = open(sourceOnly())
        val offered = requireNotNull(o.vm.followUpDraft(1, "study-1"))
        o.edits.outcome = PlanEditOutcome.Failure(ApiError.ManualMoveRejected(ManualMoveRejection.OutsideStudyWindows))
        assertTrue(o.vm.addSession(offered))
        advanceUntilIdle()
        val consent = o.vm.sessionAdd.value as SessionAddState.NeedsConsent
        assertEquals("study-1", consent.draft.followUpSource)
        assertTrue(o.vm.planOf().followUps.isEmpty())
        assertEquals(PlanRecovery.Ready, o.vm.planOf().recovery)
        assertEquals(1L, o.vm.planOf().highestReservedStudyNumber())
        assertTrue(saved(o).followUps.isEmpty())

        o.edits.outcome = PlanEditOutcome.Failure(ApiError.ManualMoveRejected(ManualMoveRejection.StudySessionOverlap))
        assertTrue(o.vm.addSession(consent.draft))
        advanceUntilIdle()
        assertTrue(o.vm.sessionAdd.value is SessionAddState.Failed)
        assertTrue(o.vm.planOf().followUps.isEmpty())
        assertEquals(1L, o.vm.planOf().highestReservedStudyNumber())

        o.edits.outcome = null
        assertTrue(o.vm.addSession(consent.draft))
        advanceUntilIdle()
        assertEquals("study-2", o.edits.requests.last().additions.single().scheduleId)
        assertEquals(mapOf("study-2" to link30), o.vm.planOf().followUps)
        assertEquals(3, o.edits.requests.size)
    }

    @Test fun lostAdditionThenReloadWithTheRowConfirmsTheLinkOnce() = runTest(dispatcher) {
        val first = open(sourceOnly())
        val offered = requireNotNull(first.vm.followUpDraft(1, "study-1"))
        first.edits.outcome = PlanEditOutcome.Failure(ApiError.ServerUnavailable(null))
        assertTrue(first.vm.addSession(offered))
        advanceUntilIdle()
        val pendingLink = FollowUpLink("study-1", 30, FollowUpPending.ADD)
        assertEquals(PlanRecovery.ReloadRequired, first.vm.planOf().recovery)
        assertEquals(mapOf("study-2" to pendingLink), first.vm.planOf().followUps)
        assertFigures(first.vm.planOf(), 60, 30.0)
        assertEquals(mapOf("study-2" to pendingLink), saved(first).followUps)

        val o = open(sourceOnly(), disk = first.store.disk)
        assertEquals(mapOf("study-2" to pendingLink), o.vm.planOf().followUps)
        val added = ScheduleRow("study-2", WireDateTime.format(offered.start), WireDateTime.format(offered.end), "함수")
        reload(o, listOf(source, added))
        val after = o.vm.planOf()
        assertEquals(mapOf("study-2" to link30), after.followUps)
        assertFigures(after, 60, 30.0)
        assertNull(o.vm.followUpMinutes(1, "study-1"))
    }

    @Test fun lostAdditionThenReloadWithoutTheRowDropsTheLink() = runTest(dispatcher) {
        val first = open(sourceOnly())
        val offered = requireNotNull(first.vm.followUpDraft(1, "study-1"))
        first.edits.outcome = PlanEditOutcome.Failure(ApiError.ServerUnavailable(null))
        assertTrue(first.vm.addSession(offered))
        advanceUntilIdle()

        val o = open(sourceOnly(), disk = first.store.disk)
        reload(o, listOf(source))
        val after = o.vm.planOf()
        assertTrue(after.followUps.isEmpty())
        assertEquals(1L, after.highestReservedStudyNumber())
        assertFigures(after, 60, 30.0)
        assertEquals(30, o.vm.followUpMinutes(1, "study-1"))
    }

    @Test fun aReloadThatDropsTheSourceAndALaterOneThatRestoresItReturnTheEarlierFigures() = runTest(dispatcher) {
        val twenty = row(2, 16, 18, 0, 20)
        val original = plan(listOf(source, twenty), mapOf("study-1" to 50), mapOf("study-2" to FollowUpLink("study-1", 20)))
        val first = open(original.copy(recovery = PlanRecovery.ReloadRequired))
        assertFigures(first.vm.planOf(), 60, 30.0)
        reload(first, listOf(twenty))
        val dropped = first.vm.planOf()
        assertEquals(mapOf("study-1" to CarriedWork("함수", 30)), dropped.carriedWork)
        assertFigures(dropped, 50, 30.0)

        val second = open(dropped.copy(recovery = PlanRecovery.ReloadRequired))
        reload(second, listOf(source, twenty))
        val restored = second.vm.planOf()
        assertTrue(restored.carriedWork.isEmpty())
        assertFigures(restored, 60, 30.0)
        assertEquals(10, second.vm.followUpMinutes(1, "study-1"))
        assertEquals(original, restored)
    }

    @Test fun aFailedSaveBeforeSendingRecordsNoLinkAndSendsNothing() = runTest(dispatcher) {
        val o = open(sourceOnly())
        val offered = requireNotNull(o.vm.followUpDraft(1, "study-1"))
        o.store.fail += o.store.count + 1
        assertTrue(o.vm.addSession(offered))
        advanceUntilIdle()
        assertTrue(o.edits.requests.isEmpty())
        assertTrue(o.vm.sessionAdd.value is SessionAddState.Failed)
        assertTrue(o.vm.planOf().followUps.isEmpty())
        assertEquals(PlanRecovery.Ready, o.vm.planOf().recovery)

        val withLink = open(withFollowUp())
        withLink.store.fail += withLink.store.count + 1
        assertTrue(withLink.vm.deleteSession(1, "study-2", "함수"))
        advanceUntilIdle()
        assertTrue(withLink.edits.requests.isEmpty())
        assertEquals(withFollowUp(), withLink.vm.planOf())
    }

    @Test fun aRefusedDeletionRestoresTheLink() = runTest(dispatcher) {
        val o = open(withFollowUp())
        o.edits.outcome = PlanEditOutcome.Failure(ApiError.InvalidInput("nope"))
        assertTrue(o.vm.deleteSession(1, "study-2", "함수"))
        advanceUntilIdle()
        assertEquals(withFollowUp(), o.vm.planOf())
        assertEquals(withFollowUp(), saved(o))
    }

    @Test fun undoingADemoDeletionRestoresTheUnchangedSessionAndReportWithoutARequest() = runTest(dispatcher) {
        scope = PlanStorageScope.of(true, "http://test/api/v1")
        val demo = plan(listOf(source, followUpRow), mapOf("study-1" to 37), file = null)
        val o = open(demo)
        assertTrue(o.vm.canDeleteSession(1, "study-1"))
        assertTrue(o.vm.deleteSession(1, "study-1", "함수"))
        runCurrent()
        advanceTimeBy(1_000)
        assertEquals("study-1", o.vm.sessionDeletion.value?.scheduleId)
        o.vm.undoSessionDeletion()
        advanceUntilIdle()
        assertNull(o.vm.sessionDeletion.value)
        assertTrue(o.vm.deletionsSending.value.isEmpty())
        assertEquals(demo, o.vm.planOf())
        assertEquals(demo, saved(o))
        assertTrue(o.edits.requests.isEmpty())
    }

    @Test fun aDemoDeletionCommitsLocallyAfterTheUndoDeadlineAndKeepsCreditedWork() = runTest(dispatcher) {
        scope = PlanStorageScope.of(true, "http://test/api/v1")
        val demo = plan(listOf(source, followUpRow), mapOf("study-1" to 50), file = null)
        val o = open(demo)
        assertTrue(o.vm.deleteSession(1, "study-1", "함수"))
        advanceUntilIdle()
        assertFalse(o.vm.planOf().isStudy("study-1"))
        assertTrue(o.vm.planOf().isStudy("study-2"))
        assertEquals(30, o.vm.planOf().carriedWork.getValue("study-1").minutes)
        assertEquals(o.vm.planOf(), saved(o))
        assertNull(o.vm.sessionDeletion.value)
        assertTrue(o.vm.deletionsSending.value.isEmpty())
        assertTrue(o.edits.requests.isEmpty())
    }

    @Test fun demoSessionsAreAddedLocallyWithUniqueIdsAndExistingRecordsKept() = runTest(dispatcher) {
        scope = PlanStorageScope.of(true, "http://test/api/v1")
        val demo = plan(listOf(source), mapOf("study-1" to 50), file = null)
        val o = open(demo)
        assertEquals(listOf(1), o.vm.sessionEditablePlans().map { it.ordinal })
        val start = LocalDateTime.of(2026, 11, 16, 18, 0)
        assertTrue(o.vm.addSession(SessionDraft(1, "UI 확인", start, start.plusMinutes(30)), true, true))
        advanceUntilIdle()
        val first = o.vm.sessionAdd.value as SessionAddState.Done
        assertEquals("UI 확인", o.vm.planOf().current.schedules.first { it.scheduleId == first.scheduleId }.topic)
        o.vm.closeSessionAdd()
        assertTrue(o.vm.addSession(SessionDraft(1, "두 번째 일정", start.plusHours(1), start.plusHours(2)), true, true))
        advanceUntilIdle()
        val second = o.vm.sessionAdd.value as SessionAddState.Done
        assertNotEquals(first.scheduleId, second.scheduleId)
        assertEquals(demo.checkIns, o.vm.planOf().checkIns)
        assertEquals(3, o.vm.planOf().studyCount)
        assertEquals(o.vm.planOf(), saved(o))
        assertTrue(o.vm.planOf().isDemo)
        assertTrue(o.edits.requests.isEmpty())
    }

    @Test fun aDemoAdditionInThePastIsRejectedWithoutCallingTheServer() = runTest(dispatcher) {
        scope = PlanStorageScope.of(true, "http://test/api/v1")
        val demo = plan(listOf(source), file = null)
        val o = open(demo)
        val start = now.minusHours(1)
        assertTrue(o.vm.addSession(SessionDraft(1, "과거 일정", start, start.plusMinutes(30)), true, true))
        advanceUntilIdle()
        assertTrue(o.vm.sessionAdd.value is SessionAddState.Failed)
        assertEquals(demo, o.vm.planOf())
        assertTrue(o.edits.requests.isEmpty())
    }

    @Test fun aDemoPlanOffersNoFollowUpAndSendsNothing() = runTest(dispatcher) {
        scope = PlanStorageScope.of(true, "http://test/api/v1")
        val demo = plan(listOf(source), mapOf("study-1" to 50), file = null)
        assertTrue(demo.isDemo)
        val o = open(demo)
        assertNull(o.vm.followUpMinutes(1, "study-1"))
        assertNull(o.vm.followUpDraft(1, "study-1"))
        assertFalse(o.vm.addSession(SessionDraft(1, "함수", LocalDateTime.of(2026, 11, 16, 18, 0), LocalDateTime.of(2026, 11, 16, 18, 30),
            followUpSource = "study-1")))
        advanceUntilIdle()
        assertTrue(o.edits.requests.isEmpty())
        assertEquals(demo, o.vm.planOf())
    }

    @Test fun theAddDialogDraftKeepsTheFollowUpSourceThroughEdits() {
        val start = LocalDateTime.of(2026, 11, 16, 18, 0)
        val offered = SessionDraft(1, "함수", start, start.plusMinutes(30), followUpSource = "study-1")
        val edited = editedSessionDraft(1, "다른 주제", start.plusHours(1), 60, offered)
        assertEquals("study-1", edited.followUpSource)
        assertEquals("다른 주제", edited.topic)
        assertEquals(start.plusHours(2), edited.end)
        assertNull(editedSessionDraft(2, "함수", start, 30, offered).followUpSource)
        assertNull(editedSessionDraft(1, "함수", start, 30, null).followUpSource)
    }
}
