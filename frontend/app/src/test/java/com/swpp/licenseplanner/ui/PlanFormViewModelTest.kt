package com.swpp.licenseplanner.ui

import com.swpp.licenseplanner.TestFixtures
import com.swpp.licenseplanner.data.AdjustmentInput
import com.swpp.licenseplanner.data.AdjustmentRepository
import com.swpp.licenseplanner.data.ApiError
import com.swpp.licenseplanner.data.AvailabilityWire
import com.swpp.licenseplanner.data.BytesPlanStore
import com.swpp.licenseplanner.data.MemoryPlanBytes
import com.swpp.licenseplanner.data.PlanOutcome
import com.swpp.licenseplanner.data.PlanSnapshot
import com.swpp.licenseplanner.data.PlanStoreLoad
import com.swpp.licenseplanner.data.PlanStorageScope
import com.swpp.licenseplanner.data.PlanningRepository
import com.swpp.licenseplanner.data.QuestionOutcome
import com.swpp.licenseplanner.data.QuestionRepository
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.domain.Certifications
import com.swpp.licenseplanner.domain.CurrentLevel
import com.swpp.licenseplanner.domain.CreationDraft
import com.swpp.licenseplanner.domain.CreationStep
import com.swpp.licenseplanner.domain.PlanFormState
import com.swpp.licenseplanner.domain.StudyAvailability
import com.swpp.licenseplanner.domain.WeekSource
import com.swpp.licenseplanner.domain.UNKNOWN_KEY
import com.swpp.licenseplanner.domain.Weekday
import com.swpp.licenseplanner.domain.WindowSpec
import com.swpp.licenseplanner.domain.toEditorDays
import com.swpp.licenseplanner.ui.screens.weekTotals
import com.swpp.licenseplanner.domain.toWeekWindows
import com.swpp.licenseplanner.domain.PlanGrouping
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

@OptIn(ExperimentalCoroutinesApi::class)
class PlanFormViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    /** Replies in order; each call waits for [gate] when set. */
    private class FakeQuestions(vararg replies: QuestionOutcome) : QuestionRepository {
        val queue = ArrayDeque(replies.toList())
        var calls = 0
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun load(certificationId: String): QuestionOutcome {
            calls++
            gate?.await()
            return queue.removeFirst()
        }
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

    /** These tests never adjust; PlanAdjustmentViewModelTest covers adjustment. */
    private class UnusedAdjustment : AdjustmentRepository {
        override suspend fun adjust(input: AdjustmentInput) = error("not used")
        override suspend fun reload(scheduleCsvFile: String?) = error("not used")
    }

    private val questions = TestFixtures.publicQuestions()
    private val plan = StudyPlanResponse(
        schedules = listOf(ScheduleRow("study-1", "2026/10/05/18/00", "2026/10/05/19/30", "셀 참조")),
        agentSummary = "요약",
    )

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun emptyStore() = BytesPlanStore(
        MemoryPlanBytes(),
        PlanStorageScope.of(demo = false, apiBaseUrl = "http://test/api/v1"),
        dispatcher,
    )

    /** Starts with an empty saved collection by default; restoring it completes on the next advance. */
    private fun viewModel(q: QuestionRepository, p: PlanningRepository, store: BytesPlanStore = emptyStore()) = PlanFormViewModel(
        q,
        p,
        UnusedAdjustment(),
        today = LocalDate.of(2026, 10, 5),
        planStore = store,
        calendarReadRepository = ClearCalendarForTest,
    )

    /** Certification, dates and level chosen; questions not yet loaded. */
    private fun PlanFormViewModel.fillBeforeAssessment() {
        selectCertification(Certifications.all.first().id)
        setExamDate(LocalDate.of(2026, 11, 16))
        setLevel(CurrentLevel.INTERMEDIATE)
    }

    private fun PlanFormViewModel.fillAfterAssessment() {
        for (question in form.value.questions) {
            answer(question.id, if (question.id == 1) UNKNOWN_KEY else question.correctAnswer)
        }
        setDayEnabled(Weekday.MONDAY, true)
        setDayStart(Weekday.MONDAY, LocalTime.of(18, 0))
        stepDuration(Weekday.MONDAY, 2)
    }

    private suspend fun TestScope.loadedViewModel(
        planning: PlanningRepository,
        questionRepo: QuestionRepository = FakeQuestions(QuestionOutcome.Loaded(questions)),
    ): PlanFormViewModel =
        viewModel(questionRepo, planning).apply {
            fillBeforeAssessment()
            loadQuestions()
            advanceUntilIdle()
            fillAfterAssessment()
        }

    @Test fun loadsQuestionsOnceAndIgnoresDuplicateLoads() = runTest(dispatcher) {
        val repo = FakeQuestions(QuestionOutcome.Loaded(questions)).apply { gate = CompletableDeferred() }
        val vm = viewModel(repo, FakePlanning())
        vm.fillBeforeAssessment()

        vm.loadQuestions()
        vm.loadQuestions()
        advanceUntilIdle()
        assertEquals(QuestionLoadState.Loading, vm.questionLoad.value)
        repo.gate!!.complete(Unit)
        advanceUntilIdle()
        vm.loadQuestions()
        advanceUntilIdle()

        assertEquals(1, repo.calls)
        assertEquals(QuestionLoadState.Loaded, vm.questionLoad.value)
        assertEquals(questions, vm.form.value.questions)
    }

    @Test fun loadFailureKeepsInputsAndRetryLoads() = runTest(dispatcher) {
        val repo = FakeQuestions(QuestionOutcome.Failure(ApiError.Connection), QuestionOutcome.Loaded(questions))
        val vm = viewModel(repo, FakePlanning())
        vm.fillBeforeAssessment()
        val before = vm.form.value

        vm.loadQuestions()
        advanceUntilIdle()
        assertEquals(QuestionLoadState.Failure(ApiError.Connection), vm.questionLoad.value)
        assertEquals(before, vm.form.value)
        assertTrue(vm.form.value.questions.isEmpty())

        vm.loadQuestions()
        advanceUntilIdle()
        assertEquals(2, repo.calls)
        assertEquals(QuestionLoadState.Loaded, vm.questionLoad.value)
        assertEquals(before.copy(questions = questions), vm.form.value)
    }

    @Test fun returningToAssessmentKeepsSetAndAnswersWithoutRefetch() = runTest(dispatcher) {
        val repo = FakeQuestions(QuestionOutcome.Loaded(questions))
        val vm = viewModel(repo, FakePlanning())
        vm.fillBeforeAssessment()
        vm.loadQuestions()
        advanceUntilIdle()
        vm.answer(1, "B")
        vm.answer(2, UNKNOWN_KEY)

        vm.loadQuestions() // the questions screen is entered again
        advanceUntilIdle()

        assertEquals(1, repo.calls)
        assertEquals(questions, vm.form.value.questions)
        assertEquals(mapOf(1 to "B", 2 to UNKNOWN_KEY), vm.form.value.answers)
    }

    @Test fun selectingADifferentCertificationClearsQuestionsAndAnswersButKeepsTheRest() = runTest(dispatcher) {
        val vm = viewModel(FakeQuestions(QuestionOutcome.Loaded(questions)), FakePlanning())
        vm.fillBeforeAssessment()
        vm.loadQuestions()
        advanceUntilIdle()
        vm.answer(1, "B")
        vm.setDayEnabled(Weekday.MONDAY, true)
        val before = vm.form.value
        assertTrue(before.questions.isNotEmpty() && before.answers.isNotEmpty())

        val other = "real_estate_agent_first_exam"
        vm.selectCertification(other)

        val after = vm.form.value
        if (com.swpp.licenseplanner.BuildConfig.DEMO_MODE) {
            assertEquals(before, after)
            return@runTest
        }
        assertEquals(other, after.certificationId)
        assertTrue(after.questions.isEmpty())
        assertTrue(after.answers.isEmpty())
        assertEquals(before.preparationStart, after.preparationStart)
        assertEquals(before.examDate, after.examDate)
        assertEquals(before.level, after.level)
        assertEquals(before.availability, after.availability)
        assertEquals(before.availabilityOverrides, after.availabilityOverrides)
    }

    @Test fun selectingTheSameCertificationKeepsQuestionsAndAnswers() = runTest(dispatcher) {
        val vm = viewModel(FakeQuestions(QuestionOutcome.Loaded(questions)), FakePlanning())
        vm.fillBeforeAssessment()
        vm.loadQuestions()
        advanceUntilIdle()
        vm.answer(1, "B")
        val before = vm.form.value

        vm.selectCertification(Certifications.all.first().id)

        assertEquals(before, vm.form.value)
    }

    @Test fun switchingProfessionalExamsLoadsTheSelectedCertification() = runTest(dispatcher) {
        val loaded = mutableListOf<String>()
        val repo = object : QuestionRepository {
            override suspend fun load(certificationId: String): QuestionOutcome {
                loaded += certificationId
                return QuestionOutcome.Loaded(questions)
            }
        }
        val vm = viewModel(repo, FakePlanning())
        val ids = listOf("real_estate_agent_first_exam", "housing_manager_assistant_first_exam")
        for (id in ids) {
            vm.selectCertification(id)
            if (!com.swpp.licenseplanner.BuildConfig.DEMO_MODE) {
                vm.loadQuestions()
                advanceUntilIdle()
                assertEquals(id, vm.form.value.certificationId)
                vm.answer(questions.first().id, questions.first().correctAnswer)
            }
        }
        assertEquals(if (com.swpp.licenseplanner.BuildConfig.DEMO_MODE) emptyList<String>() else ids, loaded)
    }

    @Test fun generatedProfessionalPlansKeepTheirSelectedCertificationAfterReload() = runTest(dispatcher) {
        if (com.swpp.licenseplanner.BuildConfig.DEMO_MODE) return@runTest
        for (id in listOf("real_estate_agent_first_exam", "housing_manager_assistant_first_exam")) {
            val store = emptyStore()
            val planning = FakePlanning(PlanOutcome.Success(plan, isDemo = false))
            val vm = viewModel(FakeQuestions(QuestionOutcome.Loaded(questions)), planning, store)
            advanceUntilIdle()
            vm.fillBeforeAssessment()
            vm.selectCertification(id)
            vm.loadQuestions()
            advanceUntilIdle()
            vm.fillAfterAssessment()
            assertTrue(vm.generateAfterCalendarCheck())
            advanceUntilIdle()
            assertEquals(id, planning.requests.single().certificationId)
            val restored = (store.load() as PlanStoreLoad.Loaded).snapshot.plans.single()
            assertEquals(id, restored.original.certificationId)
        }
    }

    @Test fun changingAnAnchorClearsTheOldFollowUpAnswer() = runTest(dispatcher) {
        val items = (1..3).map { id -> com.swpp.licenseplanner.domain.Question(id, "q$id", mapOf("A" to "a", "B" to "b"), "A", 1.0) }
        val attempt = com.swpp.licenseplanner.domain.AssessmentAttempt("adaptive", listOf(com.swpp.licenseplanner.domain.AssessmentGroup(1, 2, 3)))
        val vm = viewModel(FakeQuestions(QuestionOutcome.Loaded(items, attempt)), FakePlanning())
        vm.fillBeforeAssessment()
        vm.loadQuestions()
        advanceUntilIdle()
        vm.answer(1, "B")
        vm.answer(2, "A")
        assertEquals(listOf(1, 2), vm.form.value.presentedQuestions.map { it.id })
        vm.answer(1, "A")
        assertEquals(listOf(1, 3), vm.form.value.presentedQuestions.map { it.id })
        assertFalse(vm.form.value.answers.containsKey(2))
        assertFalse(vm.form.value.allAnswered)
    }

    @Test fun adaptiveDraftUsesTheDisplayedAnchorPosition() = runTest(dispatcher) {
        val items = (1..3).map { id -> com.swpp.licenseplanner.domain.Question(id, "q$id", mapOf("A" to "a", "B" to "b"), "A", 1.0) }
        val attempt = com.swpp.licenseplanner.domain.AssessmentAttempt("adaptive", listOf(com.swpp.licenseplanner.domain.AssessmentGroup(3, 1, 2)))
        val vm = viewModel(FakeQuestions(QuestionOutcome.Loaded(items, attempt)), FakePlanning())
        advanceUntilIdle()
        vm.fillBeforeAssessment()
        vm.loadQuestions()
        advanceUntilIdle()
        vm.answer(3, "B")
        assertTrue(vm.saveDraftAndExit())
        advanceUntilIdle()
        assertEquals(0, vm.committedDraft.value!!.questionIndex)
    }

    @Test fun generationBlockedUntilEveryLoadedQuestionIsAnswered() = runTest(dispatcher) {
        val planning = FakePlanning(PlanOutcome.Success(plan, isDemo = false))
        val vm = viewModel(FakeQuestions(QuestionOutcome.Loaded(questions)), planning)
        vm.fillBeforeAssessment()
        vm.loadQuestions()
        advanceUntilIdle()
        vm.setDayEnabled(Weekday.MONDAY, true)
        questions.dropLast(1).forEach { vm.answer(it.id, it.correctAnswer) }

        assertFalse(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertTrue(planning.requests.isEmpty())
        assertEquals(GenerationState.Idle, vm.generation.value)

        vm.answer(questions.last().id, UNKNOWN_KEY)
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(1, planning.requests.size)
        assertEquals(questions.map { it.id }, planning.requests[0].assessmentResults.results.map { it.problemId })
        assertEquals(GenerationState.Success(plan, isDemo = false), vm.generation.value)
    }

    @Test fun twoRapidGenerateCallsSendOneRequest() = runTest(dispatcher) {
        val planning = FakePlanning(PlanOutcome.Success(plan, isDemo = false)).apply { gate = CompletableDeferred() }
        val vm = loadedViewModel(planning)

        assertTrue(vm.generateAfterCalendarCheck())
        assertFalse(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(GenerationState.Loading, vm.generation.value)
        planning.gate!!.complete(Unit)
        advanceUntilIdle()

        assertEquals(1, planning.requests.size)
        assertEquals(GenerationState.Success(plan, isDemo = false), vm.generation.value)
    }

    @Test fun lateGenerationResponseAfterCancelCannotRegisterAPlan() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        var responses = 0
        val planning = object : PlanningRepository {
            override suspend fun generate(request: StudyPlanRequest): PlanOutcome {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { gate.await() }
                responses++
                return PlanOutcome.Success(plan, isDemo = false)
            }
        }
        val vm = loadedViewModel(planning)
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertTrue(vm.cancelGeneration())
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, responses)
        assertTrue(vm.plans.value.isEmpty())
        assertTrue(vm.savedPlans.value.isEmpty())
        assertEquals(null, vm.generatedPlan.value)
        assertEquals(GenerationState.Idle, vm.generation.value)
    }

    @Test fun continuingGenerationRegistersExactlyOnePlan() = runTest(dispatcher) {
        val planning = FakePlanning(PlanOutcome.Success(plan, isDemo = false)).apply { gate = CompletableDeferred() }
        val vm = loadedViewModel(planning)
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(GenerationState.Loading, vm.generation.value)
        planning.gate!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, planning.requests.size)
        assertEquals(1, vm.plans.value.size)
        assertEquals(1, vm.savedPlans.value.size)
        assertFalse(vm.cancelGeneration())
    }

    @Test fun cancellingGenerationKeepsInputsAndAllowsAnotherRequest() = runTest(dispatcher) {
        val planning = FakePlanning(PlanOutcome.Success(plan, isDemo = false)).apply {
            gate = CompletableDeferred()
        }
        val vm = loadedViewModel(planning)
        val originalForm = vm.form.value

        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(GenerationState.Loading, vm.generation.value)

        assertTrue(vm.cancelGeneration())
        assertFalse(vm.cancelGeneration())
        advanceUntilIdle()
        assertEquals(GenerationState.Idle, vm.generation.value)
        assertEquals(originalForm, vm.form.value)
        assertTrue(vm.plans.value.isEmpty())

        planning.gate = null
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(2, planning.requests.size)
        assertEquals(GenerationState.Success(plan, isDemo = false), vm.generation.value)
    }

    /** The demo planner never suspends; on Main.immediate its result is set before generate() returns. */
    @Test fun immediateLocalResultStillReportsTheRequestAsSent() = runTest(dispatcher) {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val planning = FakePlanning(PlanOutcome.DemoShortfall(required = 24, available = 6))
        val vm = loadedViewModel(planning)

        assertTrue(vm.generateAfterCalendarCheck())
        assertEquals(GenerationState.DemoShortfall(24, 6), vm.generation.value)
        assertEquals(1, planning.requests.size)
    }

    @Test fun planningFailureKeepsFormAndRetryResendsIdenticalRequest() = runTest(dispatcher) {
        val failure = ApiError.ServerFailure(502)
        val planning = FakePlanning(PlanOutcome.Failure(failure), PlanOutcome.Success(plan, isDemo = false))
        val vm = loadedViewModel(planning)
        val formBefore = vm.form.value

        vm.generateAfterCalendarCheck()
        advanceUntilIdle()
        assertEquals(GenerationState.Failure(failure), vm.generation.value)
        assertEquals(formBefore, vm.form.value)
        assertEquals(QuestionLoadState.Loaded, vm.questionLoad.value)

        vm.retryAfterCalendarCheck()
        advanceUntilIdle()
        assertEquals(2, planning.requests.size)
        assertEquals(planning.requests[0], planning.requests[1])
        assertEquals(GenerationState.Success(plan, isDemo = false), vm.generation.value)
    }

    @Test fun editingAfterFailureBuildsANewRequest() = runTest(dispatcher) {
        val planning = FakePlanning(PlanOutcome.Failure(ApiError.Connection), PlanOutcome.Success(plan, isDemo = false))
        val vm = loadedViewModel(planning)
        vm.generateAfterCalendarCheck()
        advanceUntilIdle()

        vm.stepDuration(Weekday.MONDAY, 1)
        assertEquals(GenerationState.Idle, vm.generation.value)
        vm.retryAfterCalendarCheck() // nothing to retry once inputs changed
        advanceUntilIdle()
        assertEquals(1, planning.requests.size)

        vm.generateAfterCalendarCheck()
        advanceUntilIdle()
        assertEquals(2, planning.requests.size)
        assertEquals(150, planning.requests[1].weeklyAvailability.getValue("monday").single().durationMinutes)
    }

    @Test fun liveErrorsNeverProduceDemoData() = runTest(dispatcher) {
        val errors = listOf(
            ApiError.InvalidInput("exam_date must be after preparation_start"),
            ApiError.Configuration,
            ApiError.ServerUnavailable(null),
            ApiError.ServerFailure(500),
            ApiError.Connection,
            ApiError.InvalidResponse("bad body"),
        )
        for (error in errors) {
            val planning = FakePlanning(PlanOutcome.Failure(error))
            val vm = loadedViewModel(planning)
            vm.generateAfterCalendarCheck()
            advanceUntilIdle()
            assertEquals(GenerationState.Failure(error), vm.generation.value)
            assertEquals(questions, vm.form.value.questions)
        }

        val failedQuestions = viewModel(FakeQuestions(QuestionOutcome.Failure(ApiError.ServerFailure(500))), FakePlanning())
        failedQuestions.fillBeforeAssessment()
        failedQuestions.loadQuestions()
        advanceUntilIdle()
        assertTrue(failedQuestions.form.value.questions.isEmpty())
        failedQuestions.generateAfterCalendarCheck()
        advanceUntilIdle()
        assertFalse(failedQuestions.generation.value is GenerationState.Success)
        assertEquals(GenerationState.Idle, failedQuestions.generation.value)
    }

    // --- Exam-date edit after a demo shortfall (synthetic JVM checks, not a device route) ---

    private val firstShortfall = PlanOutcome.DemoShortfall(required = 30, available = 1)

    /** [later] equals [earlier] except for exam_date, which is [examDate] in wire form. */
    private fun assertOnlyExamDateChanged(earlier: StudyPlanRequest, later: StudyPlanRequest, examDate: String) {
        assertEquals(examDate, later.examDate)
        assertEquals(earlier.copy(examDate = examDate), later)
    }

    @Test fun changedDateRecalculationKeepsEveryOtherInput() = runTest(dispatcher) {
        val questionRepo = FakeQuestions(QuestionOutcome.Loaded(questions))
        val planning = FakePlanning(firstShortfall, PlanOutcome.DemoShortfall(30, 2), PlanOutcome.Success(plan, isDemo = true))
        val vm = loadedViewModel(planning, questionRepo)
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        val formBefore = vm.form.value

        vm.setExamDate(LocalDate.of(2026, 11, 23))
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(GenerationState.DemoShortfall(30, 2), vm.generation.value)

        vm.setExamDate(LocalDate.of(2026, 12, 14))
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(GenerationState.Success(plan, isDemo = true), vm.generation.value)

        assertEquals(3, planning.requests.size)
        assertOnlyExamDateChanged(planning.requests[0], planning.requests[1], "2026/11/23/00/00")
        assertOnlyExamDateChanged(planning.requests[0], planning.requests[2], "2026/12/14/00/00")
        assertEquals(UNKNOWN_KEY, planning.requests[2].assessmentResults.results.single { it.problemId == 1 }.userAnswer)
        assertEquals(formBefore.copy(examDate = LocalDate.of(2026, 12, 14)), vm.form.value)
        assertEquals(1, questionRepo.calls)
        assertEquals(QuestionLoadState.Loaded, vm.questionLoad.value)
    }

    @Test fun delayedChangedDateRecalculationSendsOneRequest() = runTest(dispatcher) {
        val questionRepo = FakeQuestions(QuestionOutcome.Loaded(questions))
        val planning = FakePlanning(firstShortfall, PlanOutcome.Success(plan, isDemo = true))
        val vm = loadedViewModel(planning, questionRepo)
        vm.generateAfterCalendarCheck()
        advanceUntilIdle()

        planning.gate = CompletableDeferred()
        vm.setExamDate(LocalDate.of(2026, 12, 14))
        assertTrue(vm.generateAfterCalendarCheck())
        assertFalse(vm.generateAfterCalendarCheck())
        advanceUntilIdle() // finish the calendar check before the planning request is held
        vm.setExamDate(LocalDate.of(2027, 1, 4)) // ignored while the request is in flight
        advanceUntilIdle()
        assertEquals(GenerationState.Loading, vm.generation.value)
        planning.gate!!.complete(Unit)
        advanceUntilIdle()

        assertEquals(2, planning.requests.size)
        assertOnlyExamDateChanged(planning.requests[0], planning.requests[1], "2026/12/14/00/00")
        assertEquals(LocalDate.of(2026, 12, 14), vm.form.value.examDate)
        assertEquals(GenerationState.Success(plan, isDemo = true), vm.generation.value)
        assertEquals(1, questionRepo.calls)
    }

    @Test fun changedDateFailureRetriesTheIdenticalRequest() = runTest(dispatcher) {
        val questionRepo = FakeQuestions(QuestionOutcome.Loaded(questions))
        val failure = ApiError.ServerFailure(502)
        val planning = FakePlanning(firstShortfall, PlanOutcome.Failure(failure), PlanOutcome.Success(plan, isDemo = false))
        val vm = loadedViewModel(planning, questionRepo)
        vm.generateAfterCalendarCheck()
        advanceUntilIdle()

        vm.setExamDate(LocalDate.of(2026, 12, 14))
        vm.generateAfterCalendarCheck()
        advanceUntilIdle()
        assertEquals(GenerationState.Failure(failure), vm.generation.value)
        assertEquals(LocalDate.of(2026, 12, 14), vm.form.value.examDate)
        assertTrue(vm.plans.value.isEmpty()) // no fallback plan replaced the failure

        vm.retryAfterCalendarCheck()
        advanceUntilIdle()
        assertEquals(3, planning.requests.size)
        assertOnlyExamDateChanged(planning.requests[0], planning.requests[1], "2026/12/14/00/00")
        assertEquals(planning.requests[1], planning.requests[2])
        assertEquals(GenerationState.Success(plan, isDemo = false), vm.generation.value)
        assertEquals(1, questionRepo.calls)
    }

    // --- Week replacements and retained windows ---

    private val oct12 = LocalDate.of(2026, 10, 12)
    private val oct19 = LocalDate.of(2026, 10, 19)

    /** Two Monday base windows, a two-window replaced week and a replaced week after the exam. */
    private val multiWindowAvailability = StudyAvailability(
        base = mapOf(Weekday.MONDAY to listOf(WindowSpec(LocalTime.of(8, 0), 60), WindowSpec(LocalTime.of(23, 0), 90))),
        overrides = mapOf(
            oct12 to mapOf(Weekday.TUESDAY to listOf(WindowSpec(LocalTime.of(7, 0), 30), WindowSpec(LocalTime.of(20, 0), 60))),
            LocalDate.of(2026, 12, 7) to mapOf(Weekday.FRIDAY to listOf(WindowSpec(LocalTime.of(9, 0), 60))),
        ),
    )

    private suspend fun TestScope.resumeAvailabilityDraft(
        planning: PlanningRepository,
        windows: StudyAvailability,
    ): PlanFormViewModel {
        val store = emptyStore()
        val form = TestFixtures.completeState(availability = windows.base.toEditorDays()).copy(
            availabilityOverrides = windows.overrides.mapValues { it.value.toEditorDays() },
        )
        launch {
            assertTrue(store.load() is PlanStoreLoad.Loaded)
            assertTrue(store.save(PlanSnapshot(emptyList(), creationDraft = CreationDraft(form, CreationStep.AVAILABILITY))))
        }
        advanceUntilIdle()
        return viewModel(FakeQuestions(), planning, store).apply {
            advanceUntilIdle()
            assertEquals(CreationStep.AVAILABILITY, resumeDraft())
            assertEquals(windows, this.form.value.studyAvailability)
        }
    }

    @Test fun weekControlsReplaceEmptyAndResetOnlyPreparationWeeks() = runTest(dispatcher) {
        val planning = FakePlanning(PlanOutcome.Success(plan, false))
        val vm = resumeAvailabilityDraft(planning, multiWindowAvailability)
        val weeks = vm.form.value.studyWeeks
        assertEquals(LocalDate.of(2026, 10, 5), weeks.first())
        assertEquals(LocalDate.of(2026, 11, 9), weeks.last()) // the exam's own week has no study day
        assertEquals(weeks.first(), vm.form.value.shownWeek(vm.availabilityWeek.value))

        // Weeks outside the preparation period cannot be shown, replaced, emptied or edited.
        val before = vm.form.value
        for (outside in listOf(LocalDate.of(2026, 9, 28), LocalDate.of(2026, 11, 16), LocalDate.of(2026, 12, 7))) {
            assertFalse(vm.showAvailabilityWeek(outside))
            assertFalse(vm.replaceWeek(outside))
            assertFalse(vm.clearWeek(outside))
            assertFalse(vm.resetWeek(outside))
        }
        vm.setDayEnabled(Weekday.MONDAY, true, LocalDate.of(2026, 12, 7))
        assertEquals(before, vm.form.value)

        // Replacing starts from the base, every window included, and edits only that week.
        assertTrue(vm.replaceWeek(oct19))
        assertEquals(oct19, vm.availabilityWeek.value)
        assertEquals(WeekSource.REPLACED, vm.form.value.weekSource(oct19))
        assertEquals(multiWindowAvailability.base, vm.form.value.studyAvailability.overrides.getValue(oct19))
        assertFalse(vm.setDuration(Weekday.WEDNESDAY, 1440, oct19))
        assertTrue(vm.setDuration(Weekday.WEDNESDAY, 90, oct19))
        assertEquals(listOf(WindowSpec(LocalTime.of(18, 0), 90)), vm.form.value.studyAvailability.overrides.getValue(oct19)[Weekday.WEDNESDAY])
        assertEquals(multiWindowAvailability.base, vm.form.value.studyAvailability.base)

        // An empty week has no windows of its own; reset removes the key and inherits the base.
        assertTrue(vm.clearWeek(oct19))
        assertEquals(WeekSource.EMPTY, vm.form.value.weekSource(oct19))
        assertEquals(emptyMap<Weekday, List<WindowSpec>>(), vm.form.value.studyAvailability.overrides.getValue(oct19))
        assertTrue(vm.form.value.studyAvailability.windowsStarting(oct19).isEmpty())
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        val sent = AvailabilityWire.context(planning.requests.single())!!
        assertEquals(emptyMap<Weekday, List<WindowSpec>>(), sent.overrides.getValue(oct19))
        assertTrue(LocalDate.of(2026, 12, 7) in sent.overrides) // kept, though never shown

        assertTrue(vm.resetWeek(oct19))
        assertEquals(WeekSource.BASE, vm.form.value.weekSource(oct19))
        assertFalse(oct19 in vm.form.value.studyAvailability.overrides)
        assertEquals(multiWindowAvailability.base[Weekday.MONDAY], vm.form.value.studyAvailability.windowsStarting(oct19))
        assertEquals(multiWindowAvailability, vm.form.value.studyAvailability)
    }

    @Test fun editingPrimaryWindowsKeepsExtraWindowsThroughGeneration() = runTest(dispatcher) {
        val planning = FakePlanning(PlanOutcome.Success(plan, false))
        val vm = resumeAvailabilityDraft(planning, multiWindowAvailability)

        // The primary is the earliest window; the base Monday shows 08:00 and keeps 23:00.
        vm.stepDuration(Weekday.MONDAY, 1)
        vm.setDayEnabled(Weekday.TUESDAY, false, oct12)
        val monday = vm.form.value.availability.getValue(Weekday.MONDAY)
        assertEquals(1, monday.extras.size)
        assertEquals(1, vm.form.value.availabilityOverrides.getValue(oct12).getValue(Weekday.TUESDAY).extras.size)
        val expected = StudyAvailability(
            base = mapOf(Weekday.MONDAY to listOf(WindowSpec(LocalTime.of(8, 0), 90), WindowSpec(LocalTime.of(23, 0), 90))),
            overrides = multiWindowAvailability.overrides + (oct12 to mapOf(Weekday.TUESDAY to listOf(WindowSpec(LocalTime.of(20, 0), 60)))),
        )
        assertEquals(expected, vm.form.value.studyAvailability)

        // Disabling the base primary still leaves its extra window.
        vm.setDayEnabled(Weekday.MONDAY, false)
        assertEquals(listOf(WindowSpec(LocalTime.of(23, 0), 90)), vm.form.value.studyAvailability.base[Weekday.MONDAY])
        vm.setDayEnabled(Weekday.MONDAY, true)
        assertEquals(expected, vm.form.value.studyAvailability)

        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(expected, AvailabilityWire.context(planning.requests.single()))
        assertEquals(1, vm.plans.value.size)
    }

    @Test fun crossMidnightConflictBlocksGeneration() = runTest(dispatcher) {
        val planning = FakePlanning()
        val vm = loadedViewModel(planning)
        vm.setDayStart(Weekday.MONDAY, LocalTime.of(23, 0))
        vm.setDuration(Weekday.MONDAY, 90)
        vm.setDuration(Weekday.TUESDAY, 60)
        vm.setDayStart(Weekday.TUESDAY, LocalTime.of(0, 15))
        val draft = vm.form.value
        assertTrue(draft.availabilityError != null)
        assertFalse(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertTrue(planning.requests.isEmpty())
        assertEquals(draft, vm.form.value) // both windows stay as entered

        vm.setDayStart(Weekday.TUESDAY, LocalTime.of(0, 30)) // adjacent to the Monday spill
        assertEquals(null, vm.form.value.availabilityError)
    }

    @Test fun fullListEditsStayScopedAndRejectStaleTargets() = runTest(dispatcher) {
        val vm = loadedViewModel(FakePlanning())
        val original = vm.form.value
        val append = vm.captureWindow(Weekday.MONDAY, null)!!
        assertEquals(original, vm.form.value)
        assertTrue(vm.applyWindow(append, LocalTime.of(22, 0), 60))
        assertFalse(vm.applyWindow(append, LocalTime.of(23, 0), 60))
        val second = vm.captureWindow(Weekday.MONDAY, 1)!!
        assertTrue(vm.applyWindow(second, LocalTime.of(8, 0), 60))
        assertEquals(listOf(LocalTime.of(8, 0), LocalTime.of(18, 0)), vm.form.value.availability.getValue(Weekday.MONDAY).windows().map { it.start })
        val base = vm.form.value.availability
        assertTrue(vm.replaceWeek(oct12))
        val replacement = vm.captureWindow(Weekday.MONDAY, 0, oct12)!!
        assertTrue(vm.removeWindow(replacement))
        assertEquals(base, vm.form.value.availability)
        assertEquals(listOf(LocalTime.of(18, 0)), vm.form.value.availabilityOverrides.getValue(oct12).getValue(Weekday.MONDAY).windows().map { it.start })
        assertTrue(vm.removeWindow(vm.captureWindow(Weekday.MONDAY, 0, oct12)!!))
        assertEquals(WeekSource.EMPTY, vm.form.value.weekSource(oct12))
        assertTrue(oct12 in vm.form.value.availabilityOverrides)
        val before = vm.form.value
        val canceled = vm.captureWindow(Weekday.MONDAY, null, oct12)!!
        assertEquals(before, vm.form.value)
        assertTrue(vm.showAvailabilityWeek(oct19))
        assertFalse(vm.applyWindow(canceled, LocalTime.of(9, 0), 60))
        assertFalse(vm.removeWindow(second))
        assertEquals(before, vm.form.value)
        assertEquals(original.availabilityOverrides, vm.form.value.availabilityOverrides - oct12)
    }

    @Test fun fullListInvalidDurationsAndOverlapsRemainCorrectableWithoutSending() = runTest(dispatcher) {
        val planning = FakePlanning()
        val vm = loadedViewModel(planning)
        val append = vm.captureWindow(Weekday.MONDAY, null)!!
        val before = vm.form.value
        for (minutes in listOf(0, -1, 1440, Int.MAX_VALUE)) {
            assertFalse(vm.applyWindow(append, LocalTime.of(20, 0), minutes))
            assertEquals(before, vm.form.value)
        }
        assertFalse(vm.applyWindow(append, LocalTime.of(20, 0, 1), 60))
        assertTrue(vm.applyWindow(append, LocalTime.of(19, 0), 60))
        assertTrue(vm.form.value.availabilityError != null)
        assertFalse(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertTrue(planning.requests.isEmpty())
        assertEquals(2, vm.form.value.availability.getValue(Weekday.MONDAY).windows().size)
        assertTrue(vm.applyWindow(vm.captureWindow(Weekday.MONDAY, 1)!!, LocalTime.of(20, 0), 60))
        assertEquals(null, vm.form.value.availabilityError)
    }

    @Test fun oneWindowIsAddedToSeveralWeekdaysAtOnce() = runTest(dispatcher) {
        val vm = loadedViewModel(FakePlanning())
        vm.setDayEnabled(Weekday.MONDAY, false)
        val days = setOf(Weekday.MONDAY, Weekday.WEDNESDAY, Weekday.FRIDAY)
        assertEquals(emptyList<Weekday>(), vm.applyWindowToDays(vm.captureWindow(Weekday.MONDAY, null)!!, LocalTime.of(19, 0), 90, days))
        val availability = vm.form.value.availability
        for (day in Weekday.entries) {
            val expected = if (day in days) listOf(WindowSpec(LocalTime.of(19, 0), 90)) else emptyList()
            assertEquals(day.name, expected, availability.getValue(day).windows())
        }
        val totals = weekTotals(availability.toWeekWindows())
        assertEquals(3, totals.days)
        assertEquals("4시간 30분", PlanGrouping.formatDuration(totals.minutes.toLong()))
    }

    @Test fun anOverlapOnAnySelectedWeekdayAddsNothingAndNamesThatDay() = runTest(dispatcher) {
        val vm = loadedViewModel(FakePlanning())
        vm.setDayEnabled(Weekday.MONDAY, false)
        assertTrue(vm.applyWindow(vm.captureWindow(Weekday.WEDNESDAY, null)!!, LocalTime.of(19, 0), 60))
        val before = vm.form.value
        val conflicts = vm.applyWindowToDays(vm.captureWindow(Weekday.MONDAY, null)!!, LocalTime.of(19, 0), 90,
            setOf(Weekday.MONDAY, Weekday.WEDNESDAY, Weekday.FRIDAY))
        assertEquals(listOf(Weekday.WEDNESDAY), conflicts)
        assertEquals(listOf("수요일"), conflicts!!.map { it.fullLabel })
        assertEquals(before, vm.form.value)
    }

    @Test fun aSundayCopySpillingIntoMondayAddsNothingAndNamesSunday() = runTest(dispatcher) {
        val vm = loadedViewModel(FakePlanning())
        vm.setDayStart(Weekday.MONDAY, LocalTime.of(0, 30))
        assertTrue(vm.setDuration(Weekday.MONDAY, 60))
        val before = vm.form.value
        val conflicts = vm.applyWindowToDays(vm.captureWindow(Weekday.SUNDAY, null)!!, LocalTime.of(23, 0), 120,
            setOf(Weekday.SUNDAY, Weekday.MONDAY))
        assertEquals(listOf("일요일"), conflicts!!.map { it.fullLabel })
        assertEquals(before, vm.form.value)
    }

    @Test fun severalWeekdaysOfAReplacementWeekChangeOnlyThatWeek() = runTest(dispatcher) {
        val vm = loadedViewModel(FakePlanning())
        assertTrue(vm.replaceWeek(oct19))
        assertTrue(vm.replaceWeek(oct12))
        val before = vm.form.value
        val target = vm.captureWindow(Weekday.SATURDAY, null, oct12)!!
        assertEquals(emptyList<Weekday>(),
            vm.applyWindowToDays(target, LocalTime.of(10, 0), 120, setOf(Weekday.SATURDAY, Weekday.SUNDAY)))
        val after = vm.form.value
        assertEquals(before.availability, after.availability)
        assertEquals(before.availabilityOverrides - oct12, after.availabilityOverrides - oct12)
        val week = after.availabilityOverrides.getValue(oct12)
        val added = WindowSpec(LocalTime.of(10, 0), 120)
        assertEquals(listOf(added), week.getValue(Weekday.SATURDAY).windows())
        assertEquals(listOf(added), week.getValue(Weekday.SUNDAY).windows())
        assertEquals(before.availabilityOverrides.getValue(oct12) - Weekday.SATURDAY - Weekday.SUNDAY,
            week - Weekday.SATURDAY - Weekday.SUNDAY)
    }

    @Test fun addingForOnlyTheOpenedDayBehavesLikeTheSingleWindowApply() = runTest(dispatcher) {
        val vm = loadedViewModel(FakePlanning())
        val target = vm.captureWindow(Weekday.MONDAY, null)!!
        val before = vm.form.value
        assertEquals(null, vm.applyWindowToDays(target, LocalTime.of(20, 0), 0, setOf(Weekday.MONDAY)))
        assertEquals(before, vm.form.value)
        // An overlap stays correctable in the form, exactly as a single-window apply leaves it.
        assertEquals(emptyList<Weekday>(), vm.applyWindowToDays(target, LocalTime.of(19, 0), 60, setOf(Weekday.MONDAY)))
        val viaDays = vm.form.value
        val reference = loadedViewModel(FakePlanning())
        assertTrue(reference.applyWindow(reference.captureWindow(Weekday.MONDAY, null)!!, LocalTime.of(19, 0), 60))
        assertEquals(reference.form.value, viaDays)
        assertTrue(viaDays.availabilityError != null)
        // A used target is stale, and an existing window cannot be copied to other days.
        assertEquals(null, vm.applyWindowToDays(target, LocalTime.of(8, 0), 60, setOf(Weekday.MONDAY)))
        assertEquals(null, vm.applyWindowToDays(vm.captureWindow(Weekday.MONDAY, 0)!!, LocalTime.of(8, 0), 60,
            setOf(Weekday.MONDAY, Weekday.TUESDAY)))
        assertEquals(viaDays, vm.form.value)
    }

    @Test fun splitWindowsSurviveDraftResumeAndRequestWithExplicitEmptyWeek() = runTest(dispatcher) {
        val windows = StudyAvailability(
            base = mapOf(
                Weekday.MONDAY to listOf(WindowSpec(LocalTime.of(8, 0), 60), WindowSpec(LocalTime.of(19, 0), 120)),
                Weekday.SUNDAY to listOf(WindowSpec(LocalTime.of(23, 30), 60)),
            ),
            overrides = mapOf(
                oct12 to mapOf(Weekday.MONDAY to listOf(WindowSpec(LocalTime.of(9, 0), 60), WindowSpec(LocalTime.of(19, 0), 120))),
                oct19 to emptyMap(),
            ),
        )
        val planning = FakePlanning(PlanOutcome.Success(plan, false))
        val vm = resumeAvailabilityDraft(planning, windows)
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        val sent = planning.requests.single()
        assertEquals(2, sent.studyDaysPerWeek)
        assertEquals(windows, AvailabilityWire.context(sent))
        assertEquals(windows, AvailabilityWire.context(vm.plans.value.single().original))
    }

    /** A generated plan 1 whose inputs are still held, as its view shows them. */
    private suspend fun TestScope.generatedFirstPlan(planning: PlanningRepository): PlanFormViewModel =
        loadedViewModel(planning).apply {
            assertTrue(generateAfterCalendarCheck())
            advanceUntilIdle()
            assertEquals(1, generatedPlan.value)
        }

    @Test fun reopenedInputsNameTheirPlanThroughEditsAndEarlierSteps() = runTest(dispatcher) {
        val vm = generatedFirstPlan(FakePlanning(PlanOutcome.Success(plan, false)))
        assertEquals(null, vm.inputEditSource.value)
        assertFalse(vm.startInputEdit(2))
        assertEquals(null, vm.inputEditSource.value)

        assertTrue(vm.startInputEdit(1))
        assertEquals(1, vm.inputEditSource.value)
        vm.stepDuration(Weekday.MONDAY, 1)
        assertEquals(null, vm.generatedPlan.value)
        assertEquals(1, vm.inputEditSource.value)
        // Back to the results step and forward again is navigation only.
        vm.reachCreationStep(CreationStep.RESULTS)
        vm.reachCreationStep(CreationStep.AVAILABILITY)
        assertEquals(1, vm.inputEditSource.value)
    }

    @Test fun registeringTheNewPlanEndsTheInputEdit() = runTest(dispatcher) {
        val planning = FakePlanning(PlanOutcome.Success(plan, false), PlanOutcome.Success(plan, false))
        val vm = generatedFirstPlan(planning)
        assertTrue(vm.startInputEdit(1))
        vm.stepDuration(Weekday.MONDAY, 1)
        assertTrue(vm.generateAfterCalendarCheck())
        advanceUntilIdle()
        assertEquals(listOf(1, 2), vm.plans.value.map { it.ordinal })
        assertEquals(2, vm.generatedPlan.value)
        assertEquals(null, vm.inputEditSource.value)
    }

    @Test fun newCreationFromHomeIsOrdinary() = runTest(dispatcher) {
        val vm = generatedFirstPlan(FakePlanning(PlanOutcome.Success(plan, false)))
        assertTrue(vm.startInputEdit(1))
        assertTrue(vm.discardDraft(DraftContinuation.NewCreation))
        advanceUntilIdle()
        assertEquals(null, vm.inputEditSource.value)
        assertEquals(PlanFormState(preparationStart = LocalDate.of(2026, 10, 5)), vm.form.value)
    }

    @Test fun resumingASavedDraftIsOrdinaryCreation() = runTest(dispatcher) {
        val vm = generatedFirstPlan(FakePlanning(PlanOutcome.Success(plan, false)))
        assertTrue(vm.startInputEdit(1))
        vm.stepDuration(Weekday.MONDAY, 1)
        assertTrue(vm.saveDraftAndExit())
        advanceUntilIdle()
        vm.draftDecisionHandled()
        assertEquals(1, vm.inputEditSource.value)
        assertEquals(CreationStep.AVAILABILITY, vm.resumeDraft())
        assertEquals(null, vm.inputEditSource.value)
    }

}
