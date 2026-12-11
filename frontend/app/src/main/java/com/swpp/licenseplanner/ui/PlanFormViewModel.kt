package com.swpp.licenseplanner.ui

import com.swpp.licenseplanner.ui.screens.CalendarSuccess

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.swpp.licenseplanner.BuildConfig
import com.swpp.licenseplanner.data.RemainingStudyInput
import com.swpp.licenseplanner.diagnostics.AdjustmentStage
import com.swpp.licenseplanner.diagnostics.RequestSource
import com.swpp.licenseplanner.diagnostics.StageOutcome
import com.swpp.licenseplanner.diagnostics.TaskContext
import com.swpp.licenseplanner.diagnostics.TaskReason
import com.swpp.licenseplanner.diagnostics.TaskResult
import com.swpp.licenseplanner.diagnostics.TaskSource
import com.swpp.licenseplanner.diagnostics.TaskTelemetry
import com.swpp.licenseplanner.diagnostics.TrackedTask
import com.swpp.licenseplanner.data.RemainingStudyRepository
import com.swpp.licenseplanner.data.ReassessmentInput
import com.swpp.licenseplanner.data.ReassessmentOutcome
import com.swpp.licenseplanner.data.ReassessmentQuestionsOutcome
import com.swpp.licenseplanner.data.reassessmentResponseProblem
import com.swpp.licenseplanner.data.ReassessmentRepository
import com.swpp.licenseplanner.data.UnavailableReassessment
import com.swpp.licenseplanner.data.remainingResponseProblem
import com.swpp.licenseplanner.domain.FollowUpLink
import com.swpp.licenseplanner.domain.Certifications
import com.swpp.licenseplanner.domain.FollowUpPending
import com.swpp.licenseplanner.domain.calendarTimeCommitOrder
import com.swpp.licenseplanner.domain.CalendarTimeEdit
import com.swpp.licenseplanner.domain.ConflictBatchPlanner
import com.swpp.licenseplanner.domain.plansAfterTimeEdits
import com.swpp.licenseplanner.domain.FreeTime
import com.swpp.licenseplanner.domain.RemainingContribution
import com.swpp.licenseplanner.domain.RemainingWork
import com.swpp.licenseplanner.ui.screens.CalendarHomeState
import com.swpp.licenseplanner.ui.screens.CalendarDisplayReader
import com.swpp.licenseplanner.ui.screens.calendarMoveFinalProblem
import com.swpp.licenseplanner.ui.screens.isNoFit
import com.swpp.licenseplanner.data.CalendarVisibilityStore
import com.swpp.licenseplanner.domain.RemainingStudy
import com.swpp.licenseplanner.domain.Reassessment
import com.swpp.licenseplanner.domain.ReassessmentFailure
import com.swpp.licenseplanner.data.AdjustmentInput
import com.swpp.licenseplanner.data.AdjustmentOutcome
import com.swpp.licenseplanner.data.AdjustmentRepository
import com.swpp.licenseplanner.data.ApiError
import com.swpp.licenseplanner.data.CalendarOccurrence
import com.swpp.licenseplanner.data.AvailabilityWire
import com.swpp.licenseplanner.data.AndroidCalendarExportRepository
import com.swpp.licenseplanner.data.AndroidCalendarReadRepository
import com.swpp.licenseplanner.data.AtomicFilePlanStore
import com.swpp.licenseplanner.data.CalendarBusySnapshot
import com.swpp.licenseplanner.data.CalendarDestination
import com.swpp.licenseplanner.data.CalendarExportRepository
import com.swpp.licenseplanner.data.CalendarListOutcome
import com.swpp.licenseplanner.data.CalendarReadOutcome
import com.swpp.licenseplanner.data.CalendarReadRepository
import com.swpp.licenseplanner.data.CalendarReadWindow
import com.swpp.licenseplanner.data.CalendarWriteOutcome
import com.swpp.licenseplanner.data.ExportNotStarted
import com.swpp.licenseplanner.data.DemoRemainingStudyRepository
import com.swpp.licenseplanner.data.DeleteOutcome
import com.swpp.licenseplanner.data.DeviceTokenSource
import com.swpp.licenseplanner.data.DeviceTokenStore
import com.swpp.licenseplanner.data.FlavorRepositories
import com.swpp.licenseplanner.data.BusyInterval
import com.swpp.licenseplanner.data.PlanEditOutcome
import com.swpp.licenseplanner.data.PlanEditPreview
import com.swpp.licenseplanner.data.PlanEditRepository
import com.swpp.licenseplanner.data.PlanEditSource
import com.swpp.licenseplanner.data.UnavailablePlanEdit
import com.swpp.licenseplanner.data.LocalPlanStore
import com.swpp.licenseplanner.data.ManualMove
import com.swpp.licenseplanner.data.MoveRoute
import com.swpp.licenseplanner.data.MappingResult
import com.swpp.licenseplanner.data.PlanOutcome
import com.swpp.licenseplanner.data.ShortenedSession
import com.swpp.licenseplanner.data.PlanSnapshot
import com.swpp.licenseplanner.data.PlanStorageScope
import com.swpp.licenseplanner.data.PlanStoreLoad
import com.swpp.licenseplanner.data.PlanningRepository
import com.swpp.licenseplanner.data.QuestionOutcome
import com.swpp.licenseplanner.data.QuestionRepository
import com.swpp.licenseplanner.data.ReloadOutcome
import com.swpp.licenseplanner.data.RequestMapper
import com.swpp.licenseplanner.data.UnavailableCalendarExport
import com.swpp.licenseplanner.data.scheduleRowProblem
import com.swpp.licenseplanner.data.UnavailableCalendarRead
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.domain.CalendarConflicts
import com.swpp.licenseplanner.domain.CalendarConflictResult
import com.swpp.licenseplanner.domain.ConflictTarget
import com.swpp.licenseplanner.domain.WireDateTime
import com.swpp.licenseplanner.domain.CalendarExport
import com.swpp.licenseplanner.domain.AvailabilityWindowTarget
import com.swpp.licenseplanner.domain.CreationDraft
import com.swpp.licenseplanner.domain.CreationStep
import com.swpp.licenseplanner.domain.CurrentLevel
import com.swpp.licenseplanner.domain.PlanSession
import com.swpp.licenseplanner.domain.DayAvailability
import com.swpp.licenseplanner.domain.ManualMoveRejection
import com.swpp.licenseplanner.domain.PlanGrouping
import com.swpp.licenseplanner.domain.StudySessions
import com.swpp.licenseplanner.domain.PlanFormState
import com.swpp.licenseplanner.domain.PlanRecovery
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.UNKNOWN_KEY
import com.swpp.licenseplanner.domain.StudyCheckIn
import com.swpp.licenseplanner.domain.StudyAvailability
import com.swpp.licenseplanner.domain.StudyTimeSplit
import com.swpp.licenseplanner.domain.WeekWindows
import com.swpp.licenseplanner.domain.StudyCheckInStatus
import com.swpp.licenseplanner.domain.Weekday
import com.swpp.licenseplanner.domain.WindowSpec
import com.swpp.licenseplanner.domain.emptyWeek
import com.swpp.licenseplanner.domain.hasInputBeyondDefaults
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

data class PlanDeletion(val ordinal: Int, val status: PlanDeletionStatus)

sealed interface PlanDeletionStatus {
    data object Deleting : PlanDeletionStatus
    data object Deleted : PlanDeletionStatus
    data class Failed(val title: String, val body: String) : PlanDeletionStatus
}

/** Example-question loading: loaded once per form flow, retried only after failure. */
sealed interface QuestionLoadState {
    data object Idle : QuestionLoadState
    data object Loading : QuestionLoadState
    data object Loaded : QuestionLoadState
    data class Failure(val error: ApiError) : QuestionLoadState
}

/** Plan generation lifecycle. */
sealed interface GenerationState {
    data object Idle : GenerationState
    data object Loading : GenerationState
    data class Success(val response: StudyPlanResponse, val isDemo: Boolean) : GenerationState
    data class Failure(val error: ApiError) : GenerationState
    data class DemoShortfall(val required: Int, val available: Int) : GenerationState
}

/** Reading busy occurrences from the device calendar for the current preparation period. */
sealed interface CalendarReadState {
    data object Idle : CalendarReadState
    data object RequestingPermission : CalendarReadState
    data object AwaitingPermission : CalendarReadState
    data object Loading : CalendarReadState
    data class Loaded(
        val count: Int,
        val recurringOccurrences: Int,
        val allDayOccurrences: Int,
    ) : CalendarReadState
    data object Empty : CalendarReadState
    data object PermissionDenied : CalendarReadState
    data object Unavailable : CalendarReadState
}

/** Failed-session adjustment lifecycle. */
data class RemovedStudySchedule(val original: PlanSession, val destination: PlanSession?)

sealed interface AdjustmentState {
    data object Idle : AdjustmentState
    data object Loading : AdjustmentState
    /**
     * The selected plan was replaced; [targetScheduleId] is the moved row. [move] is the row as it
     * was sent and as accepted, and [save] tells whether this outcome is saved on this device.
     * Both exist only while this result is shown; they are never saved or rebuilt from a summary.
     */
    data class Success(
        val targetScheduleId: String,
        val move: SessionMove? = null,
        val save: MoveSave = MoveSave.Saving,
        val removedSessions: List<RemovedStudySchedule> = emptyList(),
    ) : AdjustmentState {
        init {
            require(move == null || move.after.scheduleId == targetScheduleId)
        }
    }
    data class Failure(val error: ApiError) : AdjustmentState
    /** Demo-only: no permitted interval fits before the exam. */
    data object DemoNoSlot : AdjustmentState
    /** Reading the selected plan's latest saved rows. */
    data object Reloading : AdjustmentState
    /** The reload failed; the plan still needs one before it can be adjusted. */
    data class ReloadFailure(val error: ApiError) : AdjustmentState
    /** The latest saved rows replaced the plan; a fresh selection is needed. */
    data object Reloaded : AdjustmentState
}

/**
 * One accepted move of a study row: [before] is the row from the plan's rows as they were sent,
 * so an earlier move is the starting point, and [after] is the same row from the accepted
 * response, whose topic is authoritative.
 */
data class SessionMove(val before: ScheduleRow, val after: ScheduleRow) {
    init {
        require(before.scheduleId == after.scheduleId)
    }
}

/** Whether the plan changed by a shown move is part of the saved collection. */
enum class MoveSave {
    /** The changed plan is being written; nothing is known about its durability yet. */
    Saving,
    /** The changed plan is part of the collection saved on this device. */
    Saved,
    /** The changed plan is shown but its save failed; only a local retry may follow. */
    Unsaved,
}

/**
 * The device-local plan collection: restored once at start, then saved after every accepted change.
 * Plan-changing actions wait for [Ready]; viewing works in every state.
 */
enum class PlanStorage {
    /** Reading the saved collection; nothing is known about saved plans yet. */
    Loading,
    Ready,
    /** The saved collection could not be read; it is kept as it was for a local retry. */
    LoadFailure,
    Saving,
    /** The shown collection is newer than the saved one; only a local save may follow. */
    SaveFailure,
}

/** What the learner chose for unfinished creation input. */
enum class DraftChoice { Save, Discard }

/** Where creation continues once the chosen draft change is saved on this device. */
enum class DraftContinuation {
    /** Leave creation for home. */
    Home,
    /** Start a new creation from fresh inputs in place of the saved draft. */
    NewCreation,
}

enum class DraftPhase {
    /** The draft change is being written; nothing is known about its durability yet. */
    Writing,
    /** The write failed; the earlier saved data and the shown inputs stay, and only [PlanFormViewModel.retrySave] or staying may follow. */
    Failed,
    /** The draft change is saved; navigation follows once, then reports it handled. */
    Done,
}

/** A save or discard of the creation draft and how far it has got. */
data class DraftDecision(val choice: DraftChoice, val continuation: DraftContinuation, val phase: DraftPhase)

/** The plan and failed study row chosen for adjustment, with its outcome. */
data class AdjustmentSelection(
    val planOrdinal: Int? = null,
    val failedScheduleId: String? = null,
    val state: AdjustmentState = AdjustmentState.Idle,
    /** An open chosen-time move for [failedScheduleId]; null when none is being edited. */
    val manual: ManualDraft? = null,
) {
    /** Only a refusal for being outside the study windows may be confirmed, and only for that same destination. */
    val canConfirmOutsideAvailability: Boolean
        get() = manual?.newStart != null && !manual.confirmOutsideAvailability &&
            (state as? AdjustmentState.Failure)?.error == ApiError.ManualMoveRejected(ManualMoveRejection.OutsideStudyWindows)

    /** The server or demo policy refused the current chosen time. */
    val manualRejected: Boolean
        get() = (state as? AdjustmentState.Failure)?.error is ApiError.ManualMoveRejected
}

/**
 * The chosen start being reviewed. [confirmOutsideAvailability] is the one-time window exception
 * for this exact destination; choosing another time clears it. [origin] is where the move started
 * and decides whether the final checks run; only the calendar sets it. [refusal] is why a calendar
 * move was refused before it was sent, shown until the draft is replaced. [shortened] are the
 * future study sessions this move would leave under 30 minutes; while it is not empty the learner
 * is asked, and nothing is saved or sent until they confirm.
 */
data class ManualDraft(
    val newStart: LocalDateTime? = null,
    val confirmOutsideAvailability: Boolean = false,
    val origin: ManualMoveOrigin = ManualMoveOrigin.MoveScreen,
    val refusal: String? = null,
    val shortened: List<ShortenedSession> = emptyList(),
)

/** The result of looking for a 자동 수정하기 time; see [PlanFormViewModel.calendarAutoFix]. */
sealed interface CalendarAutoFix {
    data class Suggested(val start: LocalDateTime, val outsideWindows: Boolean) : CalendarAutoFix
    /** No free time fits before the exam. */
    data object NoTime : CalendarAutoFix
    /** The plan cannot be adjusted as it stands. */
    data object Unavailable : CalendarAutoFix
}

/** Why the report being edited cannot be saved as entered. */
enum class CheckInInputError {
    /** No status has been chosen yet. */
    StatusRequired,
    /** The typed progress is not a whole percent from 0 to 100. */
    InvalidPercent,
}

/** Where the explicit save of an edited report stands. */
enum class CheckInSave {
    /** Nothing has been written; cancelling keeps the earlier report. */
    Editing,
    Saving,
    /** The edited report is part of the saved collection. */
    Saved,
    /** The edited report is shown but the save failed; only a local retry may follow. */
    Unsaved,
}

/**
 * The report editor for one study row of one plan, captured when it opened. [committed] is the
 * saved report it started from (null: unreported). [percent] is the last valid progress shown on
 * the bar and [percentText] what the field holds, which may be invalid until saving. [status] is
 * null until the learner gives any input; every input selects the status of its resulting percent.
 */
data class CheckInEditor(
    val planOrdinal: Int,
    val scheduleId: String,
    val committed: StudyCheckIn?,
    val status: StudyCheckInStatus?,
    val percent: Int,
    val percentText: String,
    val error: CheckInInputError? = null,
    val save: CheckInSave = CheckInSave.Editing,
    val followUp: RemainingContribution? = null,
) {
    /** The report the current input would save, or null when it cannot be saved. */
    val candidate: StudyCheckIn? get() {
        val typed = StudyCheckIn.parsePercent(percentText) ?: return null
        return status?.let { StudyCheckIn(it, typed) }?.takeIf { it.isValid }
    }
}

/**
 * Whether plan [ordinal]'s report for [scheduleId] is shown in [shown] but differs from the saved
 * collection [saved], so it must not be presented as saved.
 */
fun isCheckInUnsaved(shown: List<SessionPlan>, saved: List<SessionPlan>, ordinal: Int, scheduleId: String): Boolean {
    val report = shown.firstOrNull { it.ordinal == ordinal }?.checkInFor(scheduleId)
    return report != saved.firstOrNull { it.ordinal == ordinal }?.checkInFor(scheduleId)
}

/**
 * Activity-scoped state for the whole input flow and the generated plans.
 * Form inputs survive back navigation and configuration changes, not process death; the plans
 * are restored from [planStore] and saved there after each accepted change. Repositories come
 * from the build flavor, with no runtime fallback; [calendarExportRepository] writes to the device
 * calendar and [calendarReadRepository] reads only busy times in both flavors.
 */
class PlanFormViewModel(
    private val questionRepository: QuestionRepository,
    private val planningRepository: PlanningRepository,
    private val adjustmentRepository: AdjustmentRepository,
    private val today: LocalDate = LocalDate.now(),
    private val planStore: LocalPlanStore,
    private val calendarExportRepository: CalendarExportRepository = UnavailableCalendarExport,
    private val calendarReadRepository: CalendarReadRepository = UnavailableCalendarRead,
    /**
     * The device's current date, read whenever a report gate is checked. Separate from [today],
     * which is captured once for the creation form.
     */
    private val currentDate: () -> LocalDate = { LocalDate.now() },
    /** Refuses live input, so it never stands in for the live repository. */
    private val remainingStudyRepository: RemainingStudyRepository = DemoRemainingStudyRepository(),
    private val currentMinute: () -> LocalDateTime = {
        LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul")).withSecond(0).withNano(0)
    },
    /** Never substitutes questions, so it cannot stand in for either flavor's repository. */
    private val reassessmentRepository: ReassessmentRepository = UnavailableReassessment,
    /** Opt-in evaluator task diagnostics; it never changes a request, save, result or screen. */
    private val telemetry: TaskTelemetry = TaskTelemetry.Off,
    calendarVisibility: CalendarVisibilityStore? = null,
    /** Revisioned exam-date edits; demo plans cannot use them. */
    private val planEditRepository: PlanEditRepository = UnavailablePlanEdit,
) : ViewModel() {
    /** Open attempts by task; a new start of the same task replaces (and abandons) the earlier one. */
    private val attempts = mutableMapOf<TrackedTask, TaskTelemetry.Attempt>()

    /** The saved plan whose reopen attempt waits for its rows to render. */
    private var reopenOrdinal: Int? = null

    private fun startTask(task: TrackedTask, context: TaskContext? = null, source: TaskSource? = null): TaskTelemetry.Attempt? {
        attempts.remove(task)
        return telemetry.start(task, context, source)?.also { attempts[task] = it }
    }

    /** One 자동으로 옮기기 journey from its tap to its terminal result; it exists only while diagnostics are on. */
    private class AutoMoveJourney(val ordinal: Int, val scheduleId: String, val attempt: TaskTelemetry.Attempt) {
        var offered: LocalDateTime? = null
        var reviewed = false
        var sent = false
    }

    private var autoMove: AutoMoveJourney? = null

    /** The origin of the chosen-time move in progress; a retry after a failure keeps it. */
    private var moveSource = TaskSource.UserChosen

    private fun autoStage(stage: AdjustmentStage, outcome: StageOutcome, attempt: TaskTelemetry.Attempt? = null, timed: Boolean = false) =
        telemetry.stage(TrackedTask.AdjustAuto, TaskSource.CalendarAuto, stage, outcome, attempt, timed)

    /** Counts one eligibility exposure when the enabled automatic-move action is first shown. */
    fun autoMoveShown() = autoStage(AdjustmentStage.Presentation, StageOutcome.Eligible)

    /**
     * Looks for the 자동으로 옮기기 time like [calendarAutoFix] and records the attempt, its search and
     * how the search ended. A suggestion keeps the attempt open for the review on the calendar.
     */
    suspend fun searchAutoMove(ordinal: Int, scheduleId: String): CalendarAutoFix {
        val attempt = startTask(TrackedTask.AdjustAuto, source = TaskSource.CalendarAuto)
        autoMove = attempt?.let { AutoMoveJourney(ordinal, scheduleId, it) }
        val result = try {
            calendarAutoFix(ordinal, scheduleId)
        } catch (cancelled: CancellationException) {
            autoStage(AdjustmentStage.Search, StageOutcome.Cancelled, attempt, timed = true)
            finishTask(attempt, TaskResult.Cancelled)
            autoMove = null
            throw cancelled
        }
        when (result) {
            is CalendarAutoFix.Suggested -> {
                autoMove?.offered = result.start
                autoStage(AdjustmentStage.Search, StageOutcome.Suggested, attempt, timed = true)
            }
            CalendarAutoFix.NoTime -> {
                autoStage(AdjustmentStage.Search, StageOutcome.NoCapacity, attempt, timed = true)
                finishTask(attempt, NoCapacityOutcome)
                autoMove = null
            }
            CalendarAutoFix.Unavailable -> {
                autoStage(AdjustmentStage.Search, StageOutcome.Unavailable, attempt, timed = true)
                finishTask(attempt, TaskResult.ExpectedRejection, TaskReason.Unavailable)
                autoMove = null
            }
        }
        return result
    }

    /**
     * Ends an automatic-move journey whose suggestion was left without a request being sent: the
     * calendar editor was closed, or the move was dropped before it left the device.
     */
    fun dismissAutoMove() {
        val journey = autoMove?.takeIf { !it.sent } ?: return
        autoMove = null
        if (!journey.reviewed) autoStage(AdjustmentStage.Review, StageOutcome.Dismissed, journey.attempt)
        finishTask(journey.attempt, TaskResult.Cancelled)
    }

    private fun recordAutoReview(ordinal: Int, scheduleId: String, start: LocalDateTime): Boolean {
        val journey = autoMove?.takeIf { !it.sent && it.ordinal == ordinal && it.scheduleId == scheduleId }
        if (journey == null) {
            dismissAutoMove()
            return false
        }
        if (!journey.reviewed) {
            journey.reviewed = true
            autoStage(AdjustmentStage.Review, if (start == journey.offered) StageOutcome.Accepted else StageOutcome.Edited, journey.attempt)
        }
        return true
    }

    /** The follow-up for one reported session, or the whole plan's remaining study placed again. */
    private fun remainingSource(input: RemainingStudyInput) =
        if (input.followUpScheduleId != null) TaskSource.CheckInFollowUp else TaskSource.WholePlanReplan

    private fun remainingStage(source: TaskSource, stage: AdjustmentStage, outcome: StageOutcome, attempt: TaskTelemetry.Attempt? = null) =
        telemetry.stage(TrackedTask.RemainingStudy, source, stage, outcome, attempt)

    private fun finishTask(attempt: TaskTelemetry.Attempt?, result: TaskResult, reason: TaskReason? = null) {
        if (attempt == null) return
        if (attempts[attempt.task] === attempt) attempts.remove(attempt.task)
        telemetry.finish(attempt, result, reason)
    }

    private fun finishTask(task: TrackedTask, result: TaskResult, reason: TaskReason? = null) =
        finishTask(attempts[task], result, reason)

    private fun finishTask(attempt: TaskTelemetry.Attempt?, outcome: TaskOutcome) = finishTask(attempt, outcome.result, outcome.reason)

    private fun finishTask(task: TrackedTask, outcome: TaskOutcome) = finishTask(attempts[task], outcome.result, outcome.reason)

    /** Leaves the open attempt of [task] without a result, as an interruption does. */
    private fun abandonTask(task: TrackedTask) {
        attempts.remove(task)
    }

    private val _form = MutableStateFlow(PlanFormState(preparationStart = today))
    val form: StateFlow<PlanFormState> = _form.asStateFlow()

    /** The device's current local date, read on every call. */
    fun currentLocalDate(): LocalDate = currentDate()

    /** The current minute in Seoul, as used to check that a chosen time has not passed. */
    fun currentLocalDateTime(): LocalDateTime = currentMinute()

    internal val calendarHome = CalendarHomeState(currentDate(), calendarVisibility)
    internal val calendarDisplay = CalendarDisplayReader(viewModelScope, calendarReadRepository)

    private val _questionLoad = MutableStateFlow<QuestionLoadState>(QuestionLoadState.Idle)
    val questionLoad: StateFlow<QuestionLoadState> = _questionLoad.asStateFlow()

    private val _generation = MutableStateFlow<GenerationState>(GenerationState.Idle)
    val generation: StateFlow<GenerationState> = _generation.asStateFlow()

    private var generationJob: Job? = null

    /** Every successful generation saved on this device, oldest first; never removed. */
    private val _plans = MutableStateFlow<List<SessionPlan>>(emptyList())
    val plans: StateFlow<List<SessionPlan>> = _plans.asStateFlow()
    private var nextOrdinal = 1

    /** Ordinal of the plan shown by the generated-result screen; null after form edits. */
    private val _generatedPlan = MutableStateFlow<Int?>(null)
    val generatedPlan: StateFlow<Int?> = _generatedPlan.asStateFlow()

    /**
     * Ordinal of the plan whose inputs the current creation started from through 「입력 바꿔 새 계획
     * 만들기」, or null for an ordinary creation. Form edits keep it; a new creation from home, a
     * resumed or discarded draft and a newly registered plan clear it. Session state only.
     */
    private val _inputEditSource = MutableStateFlow<Int?>(null)
    val inputEditSource: StateFlow<Int?> = _inputEditSource.asStateFlow()
    private val _restoredInputAnswers = MutableStateFlow(false)
    val restoredInputAnswers: StateFlow<Boolean> = _restoredInputAnswers.asStateFlow()

    private val _remainingStudy = MutableStateFlow<RemainingStudyState?>(null)
    val remainingStudy: StateFlow<RemainingStudyState?> = _remainingStudy.asStateFlow()

    private val _reassessment = MutableStateFlow<ReassessmentState?>(null)
    val reassessment: StateFlow<ReassessmentState?> = _reassessment.asStateFlow()
    private var reassessmentAttempt = 0

    private val _adjustment = MutableStateFlow(AdjustmentSelection())
    val adjustment: StateFlow<AdjustmentSelection> = _adjustment.asStateFlow()

    /**
     * Plan ordinal and input of the latest adjustment; retry resends exactly this. Dropped once
     * the server's copy is uncertain, so a possibly applied or stale mutation is never resent.
     */
    private var pendingAdjustment: Pair<Int, AdjustmentInput>? = null

    /** Advances with every adjustment request; a response is applied only while its id is still current. */
    private var adjustmentRequest = 0
    private var adjustmentJob: Job? = null

    private val _manualMoveSending = MutableStateFlow(false)

    /** A live manual move was sent and its response is awaited; only then may [stopWaitingForManualMove] act. */
    val manualMoveSending: StateFlow<Boolean> = _manualMoveSending.asStateFlow()

    private val _storage = MutableStateFlow(PlanStorage.Loading)
    val storage: StateFlow<PlanStorage> = _storage.asStateFlow()

    private val _planDeletion = MutableStateFlow<PlanDeletion?>(null)
    val planDeletion: StateFlow<PlanDeletion?> = _planDeletion.asStateFlow()

    /** The collection as last saved; it differs from [plans] only while a save is pending or failed. */
    private val _savedPlans = MutableStateFlow<List<SessionPlan>>(emptyList())
    val savedPlans: StateFlow<List<SessionPlan>> = _savedPlans.asStateFlow()

    /** The open calendar export flow, or null. It is never saved, so a restart never resumes it. */
    private val _calendarExport = MutableStateFlow<CalendarExportState?>(null)
    val calendarExport: StateFlow<CalendarExportState?> = _calendarExport.asStateFlow()
    private var nextExportId = 1

    private val _availabilityWeek = MutableStateFlow<LocalDate?>(null)

    /** The week the availability editor last showed; [PlanFormState.shownWeek] resolves it. */
    val availabilityWeek: StateFlow<LocalDate?> = _availabilityWeek.asStateFlow()

    private val _calendarRead = MutableStateFlow<CalendarReadState>(CalendarReadState.Idle)
    val calendarRead: StateFlow<CalendarReadState> = _calendarRead.asStateFlow()
    private var calendarReadId = 0

    /** The open study report editor, or null. It is never saved, so a restart never resumes it. */
    private val _checkIn = MutableStateFlow<CheckInEditor?>(null)
    val checkIn: StateFlow<CheckInEditor?> = _checkIn.asStateFlow()

    /**
     * The creation draft as last saved on this device, or null. It changes only when a write
     * succeeds (or on restore), so it always matches the stored bytes.
     */
    private val _committedDraft = MutableStateFlow<CreationDraft?>(null)
    val committedDraft: StateFlow<CreationDraft?> = _committedDraft.asStateFlow()

    /**
     * The input screen a saved draft reopens. Progress moves it forward and an actual edit moves it
     * to the edited screen; going back through earlier screens leaves it where it was.
     */
    private val _creationStep = MutableStateFlow(CreationStep.CERTIFICATION)
    val creationStep: StateFlow<CreationStep> = _creationStep.asStateFlow()

    /** The question the assessment shows now. */
    private val _questionIndex = MutableStateFlow(0)
    val questionIndex: StateFlow<Int> = _questionIndex.asStateFlow()

    /** The question a saved draft reopens; follows [_creationStep]'s rules, not going back. */
    private var checkpointQuestion = 0

    /** The open draft save or discard, or null. */
    private val _draftDecision = MutableStateFlow<DraftDecision?>(null)
    val draftDecision: StateFlow<DraftDecision?> = _draftDecision.asStateFlow()

    /** One complete immutable envelope and only the operations included in that write. */
    private data class PendingLocalWrite(
        val snapshot: PlanSnapshot,
        val completion: CalendarSuccess? = null,
        val checkIn: CheckInEditor? = null,
        val move: AdjustmentSelection? = null,
        val draft: DraftDecision? = null,
        val replacementId: Int? = null,
        val replacementOrdinal: Int? = null,
        val keep: KeepFeedback? = null,
        val remaining: RemainingStudyState.Success? = null,
        val deletionOrdinal: Int? = null,
        val reassessment: ReassessmentState.Done? = null,
        val reassessmentResult: ReassessmentState.Results? = null,
        /** Attempts whose result is this write's outcome. */
        val attempts: List<TaskTelemetry.Attempt> = emptyList(),
        /** Whether a failure leaves a shown result unsaved, so a local retry recovers it. */
        val recoversResult: Boolean = attempts.isNotEmpty(),
    )

    private var pendingWrite: PendingLocalWrite? = null
    private var committedSnapshot = PlanSnapshot.EMPTY

    private val _calendarConflict = MutableStateFlow<CalendarConflictState?>(null)
    val calendarConflict: StateFlow<CalendarConflictState?> = _calendarConflict.asStateFlow()
    private var nextConflictId = 1
    private var lastGenerationReview: CalendarConflictState? = null

    private val _notices = MutableStateFlow<Map<Int, PlanConflictNotice>>(emptyMap())
    val notices: StateFlow<Map<Int, PlanConflictNotice>> = combine(_notices, _savedPlans) { notices, saved ->
        notices.mapValues { (ordinal, notice) ->
            val owner = saved.firstOrNull { it.ordinal == ordinal }
            when {
                owner == null -> notice
                owner.current != notice.source.current -> PlanConflictNotice(owner, phase = NoticePhase.Stale)
                else -> notice.copy(conflicts = CalendarConflicts.unacknowledged(owner, notice.conflicts))
            }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    private val _keepFeedback = MutableStateFlow<KeepFeedback?>(null)
    val keepFeedback: StateFlow<KeepFeedback?> = _keepFeedback.asStateFlow()
    private val _noticePermission = MutableStateFlow<ConflictPhase?>(null)
    val noticePermission: StateFlow<ConflictPhase?> = _noticePermission.asStateFlow()
    private val _noticeCheckFeedback = MutableStateFlow<NoticeCheckFeedback?>(null)
    val noticeCheckFeedback: StateFlow<NoticeCheckFeedback?> = _noticeCheckFeedback.asStateFlow()
    private var explicitNoticeCheck = false

    private fun noticeFeedback(message: String) {
        _noticeCheckFeedback.value = NoticeCheckFeedback((_noticeCheckFeedback.value?.sequence ?: 0) + 1, message)
    }
    private val _freeTimeSearch = MutableStateFlow<FreeTimeSearch?>(null)
    val freeTimeSearch: StateFlow<FreeTimeSearch?> = _freeTimeSearch.asStateFlow()
    private val _manualReview = MutableStateFlow<ManualConflictReview?>(null)
    val manualReview: StateFlow<ManualConflictReview?> = _manualReview.asStateFlow()
    private var acceptedManualReview: ManualConflictReview? = null
    /** The reviewed calendar move that waits for the answer to the shortened-sessions question. */
    private var awaitingShortened: ManualConflictReview? = null
    private val calendarQuery = Mutex()
    private var foreground = false
    private var foregroundGrant = false
    private var foregroundEpoch = 0
    private var noticePending = false
    private val _noticeReading = MutableStateFlow(false)
    private var noticeReading: Boolean
        get() = _noticeReading.value
        set(value) { _noticeReading.value = value }

    private val generating get() = _generation.value == GenerationState.Loading
    private val adjusting get() = _adjustment.value.state == AdjustmentState.Loading
    private val reloading get() = _adjustment.value.state == AdjustmentState.Reloading
    private val exporting get() = _calendarExport.value != null
    private val readingCalendar get() = _calendarRead.value in activeCalendarReads
    private val deleting get() = _planDeletion.value?.status == PlanDeletionStatus.Deleting

    /**
     * An adjustment or reload is in flight, or a calendar export holds its plan; each must finish
     * on the plan it started from.
     */
    private var calendarTimeSaving = false
    private val busy get() = calendarTimeSaving || deleting || adjusting || reloading || exporting || readingCalendar || _calendarConflict.value != null ||
        _manualReview.value != null || _freeTimeSearch.value != null || _remainingStudy.value.holdsSource ||
        _reassessment.value != null || sessionEditSending

    /** A session addition or deletion is on its way to the server. */
    private val sessionEditSending get() = _deletionsSending.value.isNotEmpty() || _sessionAdd.value is SessionAddState.Sending

    /** A request that changes a plan on the server is out; a deletion is sent only after it is answered. */
    private val planRequestInFlight get() = calendarTimeSaving || deleting || adjusting || reloading || _sessionAdd.value is SessionAddState.Sending ||
        _reassessment.value is ReassessmentState.Committing || _remainingStudy.value is RemainingStudyState.Loading ||
        _examChange.value is ExamChangeState.Saving

    /** Plans may change only once restored and while nothing is waiting to be saved. */
    private val storageReady get() = _storage.value == PlanStorage.Ready

    /**
     * Each plan's calendar export availability by ordinal (null: it may start now). It applies the
     * same rules as [startCalendarExport] and updates whenever plans, storage, generation,
     * adjustment, reload, an export or a calendar read changes.
     */
    val exportBlocks: StateFlow<Map<Int, ExportBlock?>> = combine(
        _plans, _storage, _generation, _adjustment, combine(_calendarExport, _calendarRead, combine(_calendarConflict, _remainingStudy, _manualReview, _noticeReading, combine(_noticePermission, _freeTimeSearch) { permission, search -> permission != null || search != null }) { conflict, remaining, manual, notice, permission ->
            conflict != null || remaining.holdsSource || manual != null || notice || permission
        }) { export, read, conflict -> Triple(export, read, conflict) },
    ) { plans, storage, generation, adjustment, (export, read, conflict) ->
        plans.associate { it.ordinal to exportBlockOf(it, storage, generation, adjustment, export, read, conflictBusy = conflict) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, _plans.value.associate { it.ordinal to currentExportBlock(it) })

    init {
        viewModelScope.launch { restore() }
        viewModelScope.launch {
            combine(_plans, _adjustment) { _, _ -> Unit }.collect {
                _freeTimeSearch.value?.let { if (!freeTimeSourceCurrent(it)) cancelFreeTimeSearch() }
                val followUp = _remainingStudy.value as? RemainingStudyState.CalendarSearch
                if (followUp?.input?.followUpScheduleId != null &&
                    plan(followUp.input.source.ordinal) != followUp.input.source) {
                    _remainingStudy.value = RemainingStudyState.Invalid("계획이 바뀌었어요. 다시 검토해 주세요.")
                }
            }
        }
        viewModelScope.launch {
            combine(_plans, _storage, _generation, _adjustment,
                combine(_calendarExport, _calendarRead, _calendarConflict, _draftDecision, _remainingStudy) { _, _, _, _, _ -> Unit },
            ) { _, _, _, _, _ -> Unit }.collect { refreshNoticesWhenIdle() }
        }
    }

    private suspend fun readCalendar(window: CalendarReadWindow): CalendarReadOutcome =
        calendarQuery.withLock { calendarReadRepository.read(window) }

    /** Real foreground entry, independent of route recomposition and rotation. Never prompts. */
    fun enterForeground(readGranted: Boolean) {
        telemetry.activeDay(currentDate())
        if (foreground && foregroundGrant == readGranted) return
        foreground = true
        foregroundGrant = readGranted
        foregroundEpoch++
        calendarDisplay.refresh(calendarHome.view, calendarHome.anchor, readGranted, refreshExisting = true)
        noticePending = true
        refreshNoticesWhenIdle()
    }

    fun leaveForeground() {
        foreground = false
        foregroundEpoch++
        calendarDisplay.invalidatePending()
    }

    internal fun updateCalendarDisplay(readGranted: Boolean) {
        if (foreground) calendarDisplay.refresh(calendarHome.view, calendarHome.anchor, readGranted)
    }

    fun requestNoticeCheck(): Boolean {
        if (!storageReady || busy || generating || noticeReading || _noticePermission.value != null) {
            noticeFeedback(when {
                !storageReady -> "계획을 불러오거나 저장한 뒤 다시 확인해 주세요."
                noticeReading || _noticePermission.value != null -> "캘린더를 확인하는 중이에요. 잠시 기다려 주세요."
                else -> "진행 중인 작업을 마친 뒤 캘린더를 다시 확인해 주세요."
            })
            return false
        }
        explicitNoticeCheck = true
        _noticePermission.value = ConflictPhase.RequestingPermission
        return true
    }

    fun noticePermissionPrompted() {
        if (_noticePermission.value == ConflictPhase.RequestingPermission) _noticePermission.value = ConflictPhase.AwaitingPermission
    }

    fun onNoticePermission(granted: Boolean) {
        if (_noticePermission.value == null) return
        _noticePermission.value = null
        foregroundGrant = granted
        updateCalendarDisplay(granted)
        noticePending = true
        refreshNoticesWhenIdle()
    }

    private fun noticeSourceCurrent(source: SessionPlan): Boolean = plan(source.ordinal)?.let {
        it.current == source.current && it.original == source.original && it.scheduleCsvFile == source.scheduleCsvFile
    } == true

    private fun refreshNoticesWhenIdle() {
        if (!foreground || !noticePending || noticeReading || !storageReady || busy || generating ||
            _draftDecision.value != null || _checkIn.value?.save == CheckInSave.Saving) return
        noticePending = false
        val epoch = foregroundEpoch
        val now = currentMinute()
        val sources = _plans.value.map { source -> source to CalendarConflicts.sessions(source.current.schedules)
            .filter { it.interval.end > now } }
        fun unchecked(source: SessionPlan, failure: CalendarReadOutcome): PlanConflictNotice {
            val previous = _notices.value[source.ordinal]?.takeIf { noticeSourceCurrent(it.source) }
            return previous?.copy(phase = NoticePhase.Stale, conflicts = CalendarConflictResult(
                previous.conflicts.matches.filter { it.target.interval.end > currentMinute() && it.occurrence.end > currentMinute() }), failure = failure)
                ?: PlanConflictNotice(source, failure = failure)
        }
        if (!foregroundGrant) {
            _notices.value = sources.associate { (source, _) -> source.ordinal to unchecked(source, CalendarReadOutcome.PermissionMissing) }
            if (explicitNoticeCheck) {
                explicitNoticeCheck = false
                noticeFeedback("캘린더 권한이 없어 확인하지 못했어요. 권한을 허용한 뒤 다시 확인해 주세요.")
            }
            return
        }
        noticeReading = true
        viewModelScope.launch {
            try {
                val groups = sources.groupBy { (_, targets) ->
                    if (targets.isEmpty()) null else CalendarReadWindow(
                        maxOf(now, targets.minOf { it.interval.start }).toLocalDate(),
                        targets.maxOf { it.interval.end }.toLocalDate().plusDays(1))
                }
                for ((window, owners) in groups) {
                    if (!foreground || epoch != foregroundEpoch) break
                    for ((source, _) in owners) _notices.update { it + (source.ordinal to
                        (it[source.ordinal]?.copy(phase = NoticePhase.Checking) ?: PlanConflictNotice(source, phase = NoticePhase.Checking))) }
                    val outcome = if (window == null) CalendarReadOutcome.Loaded(CalendarBusySnapshot(emptyList(), 0, 0)) else readCalendar(window)
                    if (!foreground || epoch != foregroundEpoch) break
                    for ((source, targets) in owners) {
                        if (!noticeSourceCurrent(source)) { noticePending = true; continue }
                        val snapshot = (outcome as? CalendarReadOutcome.Loaded)?.snapshot
                        val result = if (snapshot != null) PlanConflictNotice(source,
                            CalendarConflicts.compare(targets.filter { it.interval.end > currentMinute() }, snapshot.occurrences.filter { it.end > currentMinute() }), NoticePhase.Checked, currentMinute())
                        else unchecked(source, outcome)
                        _notices.update { it + (source.ordinal to result) }
                    }
                }
                if (explicitNoticeCheck && foreground && epoch == foregroundEpoch && !noticePending) {
                    explicitNoticeCheck = false
                    val results = sources.mapNotNull { (source, _) -> _notices.value[source.ordinal]?.takeIf { noticeSourceCurrent(it.source) } }
                    noticeFeedback(if (results.size == sources.size && results.all { it.phase == NoticePhase.Checked }) {
                        val count = results.sumOf { notice -> notice.conflicts.matches.map { it.target.scheduleId }.distinct().size }
                        if (count == 0) "확인 완료 · 겹치는 일정 없음" else "확인 완료 · 겹치는 공부 ${count}개"
                    } else "캘린더를 확인하지 못했어요. 잠시 후 다시 확인해 주세요.")
                }
            } finally {
                noticeReading = false
                refreshNoticesWhenIdle()
            }
        }
    }

    /** Saves only the exact currently checked set; no HTTP or provider write. */
    fun keepCurrentConflict(ordinal: Int, scheduleId: String): Boolean {
        if (!regenerationSaveReady() || busy || generating || noticeReading) return false
        val source = plan(ordinal) ?: return false
        val notice = _notices.value[ordinal]?.takeIf { it.phase == NoticePhase.Checked && noticeSourceCurrent(it.source) } ?: return false
        val current = CalendarConflictResult(CalendarConflicts.unacknowledged(source, notice.conflicts).matches
            .filter { it.target.scheduleId == scheduleId && it.target.interval.end > currentMinute() })
        if (current.matches.isEmpty()) return false
        val candidate = CalendarConflicts.acknowledge(source, current)
        val feedback = KeepFeedback(nextConflictId++, ordinal, scheduleId)
        _keepFeedback.value = feedback
        updatePlan(ordinal) { candidate }
        val pending = PendingLocalWrite(PlanSnapshot(_plans.value, creationDraft = _committedDraft.value,
            nextOrdinal = nextOrdinal), keep = feedback)
        _storage.value = PlanStorage.Saving
        viewModelScope.launch { write(pending) }
        return true
    }

    fun closeKeepFeedback() {
        if (_keepFeedback.value?.save != MoveSave.Saving) _keepFeedback.value = null
    }

    /** A different certification discards the loaded questions and answers; dates, level and availability stay. */
    fun selectCertification(id: String) {
        val before = _form.value.certificationId
        edit(CreationStep.CERTIFICATION) {
            if (Certifications.available(BuildConfig.DEMO_MODE).none { certification -> certification.id == id }) it
            else if (it.certificationId == id) it.copy(certificationId = id)
            else it.copy(certificationId = id, questions = emptyList(), attempt = null, answers = emptyMap())
        }
        if (_form.value.certificationId != before) {
            _restoredInputAnswers.value = false
            _questionLoad.value = QuestionLoadState.Idle
            _questionIndex.value = 0
            checkpointQuestion = 0
        }
    }
    fun setPreparationStart(date: LocalDate) = editDates { it.copy(preparationStart = date) }
    fun setExamDate(date: LocalDate) = editDates { it.copy(examDate = date) }
    fun setLevel(level: CurrentLevel) = edit(CreationStep.LEVEL) { it.copy(level = level) }

    fun answer(questionId: Int, choiceKey: String) = edit(CreationStep.QUESTIONS, _form.value.presentedQuestions.indexOfFirst { it.id == questionId }) { state ->
        if (state.questions.none { it.id == questionId }) state
        else {
            val changed = state.answers + (questionId to choiceKey)
            val group = state.attempt?.groups?.firstOrNull { it.anchorId == questionId }
            val answers = if (group != null && state.answers[questionId] != null &&
                com.swpp.licenseplanner.domain.Scoring.isCorrect(state.questions.first { it.id == questionId }, state.answers[questionId]) !=
                com.swpp.licenseplanner.domain.Scoring.isCorrect(state.questions.first { it.id == questionId }, choiceKey))
                changed - group.easierId - group.harderId else changed
            state.copy(answers = answers)
        }
    }

    /*
     * Primary-window setters: they change only the day's primary entry and keep its other windows.
     * The availability screen edits identified list entries through [captureWindow] instead. A null
     * [week] edits the recurring base; a Monday edits that week's replacement, if it has one.
     */
    fun setDayEnabled(day: Weekday, enabled: Boolean, week: LocalDate? = null) = editDay(day, week) { it.copy(enabled = enabled) }
    fun setDayStart(day: Weekday, start: LocalTime, week: LocalDate? = null) = editDay(day, week) { it.copy(start = start) }

    /** Steps the duration by [DayAvailability.STEP_MINUTES] within the allowed range. */
    fun stepDuration(day: Weekday, steps: Int, week: LocalDate? = null) = editDay(day, week) {
        val minutes = (it.durationMinutes + steps * DayAvailability.STEP_MINUTES)
            .coerceIn(DayAvailability.MIN_DURATION_MINUTES, DayAvailability.MAX_DURATION_MINUTES)
        it.copy(durationMinutes = minutes)
    }

    /** Sets an entered duration and turns the day on; a value outside 1–1439 minutes is refused. */
    fun setDuration(day: Weekday, minutes: Int, week: LocalDate? = null): Boolean {
        if (generating || !WindowSpec.isValidDuration(minutes)) return false
        editDay(day, week) { it.copy(enabled = true, durationMinutes = minutes) }
        return true
    }

    /** Captures the exact list entry, or an append target, without editing the form. */
    fun captureWindow(day: Weekday, index: Int?, week: LocalDate? = null): AvailabilityWindowTarget? {
        if (!canEditWindow()) return null
        val state = _form.value
        val days = if (week == null) state.availability else {
            if (week !in state.studyWeeks) return null
            state.availabilityOverrides[week] ?: return null
        }
        val windows = days[day]?.windows().orEmpty()
        if (index != null && index !in windows.indices) return null
        return AvailabilityWindowTarget(day, week, windows, index, state.shownWeek(_availabilityWeek.value))
    }

    /** Applies only to the captured scope and list. Overlap stays editable in the form. */
    fun applyWindow(target: AvailabilityWindowTarget, start: LocalTime, durationMinutes: Int): Boolean {
        if (!WindowSpec.isValidDuration(durationMinutes) || start.second != 0 || start.nano != 0 || !windowTargetIsCurrent(target)) return false
        val window = WindowSpec(start, durationMinutes)
        editDay(target.day, target.week) { day ->
            if (target.index == null) day.appendWindow(window) else day.replaceWindow(target.index, window) ?: day
        }
        return true
    }

    /**
     * Adds the window to the captured day and every other day in [days], in the captured scope, all
     * or nothing. Returns the weekdays whose new window would overlap another effective window, with
     * nothing added; an empty list once added; or null when it cannot apply (an invalid window, a
     * stale target, or other days for an existing window). Without other days it is [applyWindow].
     */
    fun applyWindowToDays(target: AvailabilityWindowTarget, start: LocalTime, durationMinutes: Int, days: Set<Weekday>): List<Weekday>? {
        val others = days - target.day
        if (others.isEmpty()) return if (applyWindow(target, start, durationMinutes)) emptyList() else null
        if (target.index != null || !WindowSpec.isValidDuration(durationMinutes) || start.second != 0 || start.nano != 0 ||
            !windowTargetIsCurrent(target)) return null
        val window = WindowSpec(start, durationMinutes)
        val conflicts = _form.value.studyAvailability.additionConflicts(window, others + target.day, target.week)
        if (conflicts.isNotEmpty()) return conflicts.toList()
        editDays(others + target.day, target.week) { it.appendWindow(window) }
        return emptyList()
    }

    /**
     * Replaces whole window lists of [windows]' days in one form update, as the study-time grid
     * commits a stroke. A null [week] edits the recurring base; a Monday edits that week's replacement.
     */
    fun setDayWindows(week: LocalDate?, windows: Map<Weekday, List<WindowSpec>>): Boolean {
        if (!canEditWindow() || windows.isEmpty() || windows.values.flatten().any { !WindowSpec.isValidDuration(it.durationMinutes) }) return false
        edit(CreationStep.AVAILABILITY) { state ->
            if (week == null) {
                state.copy(availability = state.availability + windows.mapValues { DayAvailability.of(it.value) })
            } else {
                if (week !in state.studyWeeks) return@edit state
                val current = state.availabilityOverrides[week] ?: state.availability
                state.copy(availabilityOverrides = state.availabilityOverrides +
                    (week to current + windows.mapValues { DayAvailability.of(it.value) }))
            }
        }
        return true
    }

    fun paintAvailability(week: LocalDate, brush: com.swpp.licenseplanner.domain.AvailabilityBrush,
        cells: Map<Weekday, Set<Int>>, paint: Boolean) {
        if (!canEditWindow() || week !in _form.value.studyWeeks) return
        edit(CreationStep.AVAILABILITY) { com.swpp.licenseplanner.domain.paintAvailability(it, week, brush, cells, paint) }
    }

    fun restoreAvailabilityPainting(before: com.swpp.licenseplanner.domain.AvailabilityPaintState) {
        if (!canEditWindow()) return
        edit(CreationStep.AVAILABILITY) { before.restore(it) }
    }

    /** Removing the last window keeps an explicit replacement week present. */
    fun removeWindow(target: AvailabilityWindowTarget): Boolean {
        val index = target.index ?: return false
        if (!windowTargetIsCurrent(target)) return false
        editDay(target.day, target.week) { it.removeWindow(index) ?: it }
        return true
    }

    private fun canEditWindow(): Boolean =
        storageReady && !generating && !busy && _draftDecision.value == null

    private fun windowTargetIsCurrent(target: AvailabilityWindowTarget): Boolean =
        captureWindow(target.day, target.index, target.week) == target

    fun showAvailabilityWeek(monday: LocalDate): Boolean {
        if (monday !in _form.value.studyWeeks) return false
        _availabilityWeek.value = monday
        advanceCreationStep(CreationStep.AVAILABILITY)
        return true
    }

    /**
     * Records that the learner moved forward to [step]. The resume position only moves forward
     * here; going back through earlier screens never calls this.
     */
    fun reachCreationStep(step: CreationStep) {
        advanceCreationStep(step)
        // Only the learner's own step changes are task checkpoints.
        when (step) {
            CreationStep.QUESTIONS -> if (TrackedTask.Assessment !in attempts) startTask(TrackedTask.Assessment)
            CreationStep.RESULTS -> finishTask(TrackedTask.Assessment, TaskResult.Success)
            CreationStep.AVAILABILITY -> if (TrackedTask.Availability !in attempts) startTask(TrackedTask.Availability)
            else -> Unit
        }
    }

    private fun advanceCreationStep(step: CreationStep) {
        if (step.ordinal > _creationStep.value.ordinal) _creationStep.value = step
    }

    /**
     * Shows question [index] of the loaded set. Moving forward also moves the resume position;
     * going back to earlier questions only changes the shown one. Returns whether it changed.
     */
    fun showQuestion(index: Int): Boolean {
        if (index !in _form.value.presentedQuestions.indices) return false
        _questionIndex.value = index
        when {
            _creationStep.value.ordinal < CreationStep.QUESTIONS.ordinal -> {
                _creationStep.value = CreationStep.QUESTIONS
                checkpointQuestion = index
            }
            _creationStep.value == CreationStep.QUESTIONS && index > checkpointQuestion -> checkpointQuestion = index
        }
        return true
    }

    /** Gives the week its own times, starting from a copy of the base week with every window. */
    fun replaceWeek(monday: LocalDate): Boolean = editWeek(monday) { it.availability }

    /** Makes the week an explicit no-study week; windows starting the previous day still run into it. */
    fun clearWeek(monday: LocalDate): Boolean = editWeek(monday) { emptyWeek() }

    /** Removes the week's replacement so it inherits the base again. */
    fun resetWeek(monday: LocalDate): Boolean = editWeek(monday) { null }

    private fun editWeek(monday: LocalDate, days: (PlanFormState) -> Map<Weekday, DayAvailability>?): Boolean {
        if (generating || monday !in _form.value.studyWeeks) return false
        edit(CreationStep.AVAILABILITY) { state ->
            val replacement = days(state)
            state.copy(
                availabilityOverrides = if (replacement == null) state.availabilityOverrides - monday
                else state.availabilityOverrides + (monday to replacement),
                availabilityRest = if (replacement == null) state.availabilityRest - monday else state.availabilityRest,
            )
        }
        _availabilityWeek.value = monday
        return true
    }

    private val _calendarSync = MutableStateFlow<CalendarSyncSelection?>(null)
    val calendarSync = _calendarSync.asStateFlow()
    private var calendarSyncId = 0

    fun openCalendarSync() {
        if (_calendarSync.value?.applying == true) return
        val id = ++calendarSyncId
        _calendarSync.value = CalendarSyncSelection(loading = true)
        viewModelScope.launch {
            val result = calendarReadRepository.calendars()
            if (id != calendarSyncId) return@launch
            _calendarSync.value = when (result) {
                is CalendarListOutcome.Loaded -> {
                    val calendars = result.calendars.distinctBy { it.id }
                    val available = calendars.map { it.id }.toSet()
                    CalendarSyncSelection(calendars, calendarReadRepository.selectedCalendarIds()?.intersect(available) ?: available)
                }
                CalendarListOutcome.PermissionMissing -> CalendarSyncSelection(needsPermission = true)
                CalendarListOutcome.Unavailable -> CalendarSyncSelection(error = "캘린더 목록을 불러오지 못했어요. 다시 시도해 주세요.")
            }
        }
    }

    fun toggleSyncCalendar(id: Long) {
        _calendarSync.update { state -> state?.takeUnless { it.loading || it.applying || it.calendars.none { c -> c.id == id } }
            ?.copy(selected = if (id in state.selected) state.selected - id else state.selected + id, error = null) ?: state }
    }

    fun closeCalendarSync() {
        if (_calendarSync.value?.applying == true) return
        calendarSyncId++
        _calendarSync.value = null
    }

    fun confirmCalendarSync() {
        val state = _calendarSync.value ?: return
        if (state.loading || state.applying || state.selected.isEmpty()) return
        if (busy || generating) { _calendarSync.value = state.copy(error = "진행 중인 작업이 끝난 뒤 다시 시도해 주세요."); return }
        val id = calendarSyncId
        _calendarSync.value = state.copy(applying = true, error = null)
        viewModelScope.launch {
            if (!calendarReadRepository.selectCalendars(state.selected)) {
                if (id == calendarSyncId) _calendarSync.value = state.copy(error = "선택한 캘린더를 연결하지 못했어요. 권한과 캘린더 목록을 다시 확인해 주세요.")
                return@launch
            }
            if (id != calendarSyncId) return@launch
            calendarReadId++
            clearBusySchedules()
            _calendarRead.value = CalendarReadState.Idle
            foregroundEpoch++ // Discard an in-flight conflict check for the earlier selection.
            foregroundGrant = true
            _notices.value = emptyMap()
            noticePending = true
            calendarDisplay.refresh(calendarHome.view, calendarHome.anchor, true, refreshExisting = true)
            refreshNoticesWhenIdle()
            _calendarSync.value = null
            calendarHome.complete(CalendarSuccess.CalendarSynced)
        }
    }

    /** Reads without opening a permission prompt; entering the editor refreshes granted calendars. */
    fun refreshAvailabilityCalendar() {
        if (_calendarRead.value in setOf(CalendarReadState.Loading, CalendarReadState.RequestingPermission, CalendarReadState.AwaitingPermission)) return
        if (startCalendarRead()) onCalendarReadPermission(true)
    }

    /** Starts an explicit device-calendar import. */
    fun startCalendarRead(): Boolean {
        val examDate = _form.value.examDate ?: return false
        if (generating || busy || !examDate.isAfter(_form.value.preparationStart)) return false
        clearBusySchedules()
        calendarReadId += 1
        _calendarRead.value = CalendarReadState.RequestingPermission
        startTask(TrackedTask.CalendarImport)
        return true
    }

    /** Marks the Android permission prompt as launched, preventing a duplicate prompt on recomposition. */
    fun calendarReadPermissionPrompted(): Boolean {
        if (_calendarRead.value != CalendarReadState.RequestingPermission) return false
        _calendarRead.value = CalendarReadState.AwaitingPermission
        return true
    }

    /** Continues the import after Android resolves READ_CALENDAR permission. */
    fun onCalendarReadPermission(granted: Boolean) {
        if (_calendarRead.value !in setOf(CalendarReadState.RequestingPermission, CalendarReadState.AwaitingPermission)) return
        if (!granted) {
            clearBusySchedules()
            _calendarRead.value = CalendarReadState.PermissionDenied
            finishTask(TrackedTask.CalendarImport, TaskResult.ExpectedRejection, TaskReason.CalendarUnavailable)
            return
        }
        val form = _form.value
        val examDate = form.examDate
        if (examDate == null || !examDate.isAfter(form.preparationStart)) {
            _calendarRead.value = CalendarReadState.Unavailable
            finishTask(TrackedTask.CalendarImport, TaskResult.Failure, TaskReason.CalendarUnavailable)
            return
        }
        val requestId = calendarReadId
        val window = CalendarReadWindow(form.preparationStart, examDate)
        _calendarRead.value = CalendarReadState.Loading
        viewModelScope.launch {
            val outcome = readCalendar(window)
            if (requestId != calendarReadId || _form.value.preparationStart != window.start || _form.value.examDate != window.endExclusive) {
                return@launch
            }
            when (outcome) {
                is CalendarReadOutcome.Loaded -> {
                    acceptBusySchedules(outcome.snapshot)
                    finishTask(TrackedTask.CalendarImport, TaskResult.Success)
                }
                CalendarReadOutcome.PermissionMissing -> {
                    clearBusySchedules()
                    _calendarRead.value = CalendarReadState.PermissionDenied
                    finishTask(TrackedTask.CalendarImport, TaskResult.ExpectedRejection, TaskReason.CalendarUnavailable)
                }
                CalendarReadOutcome.Unavailable -> {
                    clearBusySchedules()
                    _calendarRead.value = CalendarReadState.Unavailable
                    finishTask(TrackedTask.CalendarImport, TaskResult.Failure, TaskReason.CalendarUnavailable)
                }
            }
        }
    }

    private fun acceptBusySchedules(snapshot: CalendarBusySnapshot) {
        edit(CreationStep.AVAILABILITY) { it.copy(busySchedules = snapshot.schedules) }
        _calendarRead.value = if (snapshot.schedules.isEmpty()) {
            CalendarReadState.Empty
        } else {
            CalendarReadState.Loaded(
                snapshot.schedules.size,
                snapshot.recurringOccurrences,
                snapshot.allDayOccurrences,
            )
        }
    }

    private fun clearBusySchedules() {
        edit(CreationStep.AVAILABILITY) { if (it.busySchedules.isEmpty()) it else it.copy(busySchedules = emptyList()) }
    }

    /**
     * Loads the example questions on first entry to the assessment. Ignored while loading
     * or after a successful load, so returning to the questions never refetches.
     */
    fun loadQuestions() {
        val state = _questionLoad.value
        if (state == QuestionLoadState.Loading || state == QuestionLoadState.Loaded) return
        val certificationId = _form.value.certificationId ?: return
        _questionLoad.value = QuestionLoadState.Loading
        viewModelScope.launch {
            val outcome = questionRepository.load(certificationId)
            if (_form.value.certificationId != certificationId) return@launch
            when (outcome) {
                is QuestionOutcome.Loaded -> {
                    _restoredInputAnswers.value = false
                    _form.update { it.copy(questions = outcome.questions, attempt = outcome.attempt, answers = emptyMap()) }
                    _questionLoad.value = QuestionLoadState.Loaded
                    _questionIndex.value = 0
                    checkpointQuestion = 0
                    advanceCreationStep(CreationStep.QUESTIONS)
                }
                is QuestionOutcome.Failure -> _questionLoad.value = QuestionLoadState.Failure(outcome.error)
            }
        }
    }

    /** Starts a fresh calendar check for the complete creation input before any planning request. */
    fun generate(): Boolean {
        if (generating || busy || !storageReady || _draftDecision.value != null) return false
        val form = _form.value
        val request = (RequestMapper.map(form) as? MappingResult.Ready)?.request ?: return false
        finishTask(TrackedTask.Availability, TaskResult.Success)
        openGenerationReview(request, form = form)
        return true
    }

    /** Every deliberate network retry obtains a new calendar observation and decision. */
    fun retryGeneration() {
        if (_generation.value !is GenerationState.Failure || !storageReady) return
        val previous = lastGenerationReview ?: return
        if (previous.kind == ConflictKind.Replacement) {
            if (!regenerationSaveReady() || !reviewSourceCurrent(previous)) return
            if (_calendarConflict.value?.phase != ConflictPhase.Failed) return
            _calendarConflict.value = null
        } else if (busy) return
        openGenerationReview(previous.request, previous.form, previous.source, previous.envelope)
    }

    /** Cancels an in-flight generation while keeping the user's form values available to edit. */
    fun cancelGeneration(): Boolean {
        if (_generation.value != GenerationState.Loading) return false
        generationJob?.cancel()
        generationJob = null
        finishTask(TrackedTask.Generate, TaskResult.Cancelled)
        lastGenerationReview = null
        _generatedPlan.value = null
        _generation.value = GenerationState.Idle
        return true
    }

    /** Null only when every accepted local edit is committed and this source can be regenerated. */
    fun regenerationBlockReason(ordinal: Int): String? {
        if (!regenerationSaveReady()) return "먼저 이 기기에 저장해 주세요. 저장하지 못한 변경이 있어요."
        val source = plan(ordinal) ?: return "계획을 찾을 수 없어요."
        if (!source.original.canRegenerate()) return "이 계획의 원래 입력으로 다시 만들 수 없어요. 새 계획을 만들어 주세요."
        val ownExport = _calendarExport.value?.source?.planOrdinal == ordinal &&
            _calendarConflict.value?.kind == ConflictKind.Export &&
            _calendarConflict.value?.phase in setOf(ConflictPhase.Review, ConflictPhase.Details, ConflictPhase.Unchecked)
        if (deleting || generating || adjusting || reloading || readingCalendar || _questionLoad.value == QuestionLoadState.Loading ||
            _remainingStudy.value.holdsSource || _reassessment.value != null || _freeTimeSearch.value != null || noticeReading || _manualReview.value != null ||
            (_calendarConflict.value != null && !ownExport) || (exporting && !ownExport)) return "진행 중인 작업을 마친 뒤 다시 시도해 주세요."
        return null
    }

    private fun regenerationSaveReady(): Boolean = storageReady && pendingWrite == null &&
        (_remainingStudy.value as? RemainingStudyState.Success)?.save !in setOf(MoveSave.Saving, MoveSave.Unsaved) &&
        (_reassessment.value as? ReassessmentState.Done)?.save !in setOf(MoveSave.Saving, MoveSave.Unsaved) &&
        _keepFeedback.value?.save !in setOf(MoveSave.Saving, MoveSave.Unsaved) &&
        _checkIn.value?.save !in setOf(CheckInSave.Saving, CheckInSave.Unsaved) &&
        (_adjustment.value.state as? AdjustmentState.Success)?.save !in setOf(MoveSave.Saving, MoveSave.Unsaved) &&
        _draftDecision.value == null &&
        PlanSnapshot(_plans.value, creationDraft = _committedDraft.value, nextOrdinal = nextOrdinal) == committedSnapshot

    /** Leaves an export only after the global save-first gate succeeds. No read or POST yet. */
    fun startRegeneration(ordinal: Int): Boolean {
        if (regenerationBlockReason(ordinal) != null) return false
        val source = plan(ordinal) ?: return false
        val review = generationReview(source.original, source = source, envelope = committedSnapshot) ?: return false
        _calendarExport.value = null
        _calendarConflict.value = review.copy(phase = ConflictPhase.ReplacementConsent)
        return true
    }

    fun confirmRegeneration(): Boolean {
        val review = _calendarConflict.value?.takeIf { it.phase == ConflictPhase.ReplacementConsent } ?: return false
        if (!regenerationSaveReady() || !reviewSourceCurrent(review)) return false
        _calendarConflict.value = review.copy(phase = ConflictPhase.RequestingPermission)
        return true
    }

    private fun generationReview(
        request: StudyPlanRequest,
        form: PlanFormState? = null,
        source: SessionPlan? = null,
        envelope: PlanSnapshot? = null,
    ): CalendarConflictState? {
        val start = WireDateTime.parseOrNull(request.preparationStart)?.toLocalDate() ?: return null
        val exam = WireDateTime.parseOrNull(request.examDate)?.toLocalDate() ?: return null
        val availability = AvailabilityWire.context(request) ?: return null
        return CalendarConflictState(
            nextConflictId++, if (source == null) ConflictKind.Creation else ConflictKind.Replacement,
            request, CalendarReadWindow(start, exam), CalendarConflicts.windows(availability, start, exam),
            ConflictPhase.RequestingPermission, form, source, envelope,
        )
    }

    private fun openGenerationReview(
        request: StudyPlanRequest,
        form: PlanFormState? = null,
        source: SessionPlan? = null,
        envelope: PlanSnapshot? = null,
    ) {
        if (source == null) _generation.value = GenerationState.Idle
        _calendarConflict.value = generationReview(request, form, source, envelope)
    }

    fun continueGenerationWithoutCalendar(operationId: Int): Boolean {
        val review = _calendarConflict.value?.takeIf {
            it.id == operationId && it.kind != ConflictKind.Export &&
                it.phase == ConflictPhase.RequestingPermission && it.outcome == null
        } ?: return false
        if (!reviewSourceCurrent(review) || (review.kind == ConflictKind.Replacement && !regenerationSaveReady())) return false
        sendReviewed(review.copy(outcome = CalendarReadOutcome.PermissionMissing), unchecked = true)
        return true
    }

    fun conflictPermissionPrompted(): Boolean {
        val review = _calendarConflict.value?.takeIf { it.phase == ConflictPhase.RequestingPermission } ?: return false
        _calendarConflict.value = review.copy(phase = ConflictPhase.AwaitingPermission)
        return true
    }

    fun onConflictPermission(granted: Boolean, operationId: Int? = _calendarConflict.value?.id) {
        val review = _calendarConflict.value?.takeIf {
            it.phase in setOf(ConflictPhase.RequestingPermission, ConflictPhase.AwaitingPermission)
        } ?: return
        if (review.id != operationId) return
        if (!reviewSourceCurrent(review)) return cancelCalendarConflict()
        if (granted) readConflict(review, final = false)
        else _calendarConflict.value = review.copy(phase = ConflictPhase.Unchecked, outcome = CalendarReadOutcome.PermissionMissing)
    }

    fun retryCalendarConflict() {
        val review = _calendarConflict.value?.takeIf { it.phase == ConflictPhase.Unchecked } ?: return
        if (!reviewSourceCurrent(review)) return cancelCalendarConflict()
        _calendarConflict.value = review.copy(phase = ConflictPhase.RequestingPermission)
    }

    fun showConflictDetails() {
        _calendarConflict.update { if (it?.phase == ConflictPhase.Review) it.copy(phase = ConflictPhase.Details) else it }
    }

    fun showConflictSummary() {
        _calendarConflict.update { if (it?.phase == ConflictPhase.Details) it.copy(phase = ConflictPhase.Review) else it }
    }

    /** A review/edit dismissal has no continuation and cannot dispatch. */
    fun cancelCalendarConflict() {
        val review = _calendarConflict.value ?: return
        if (review.phase in setOf(ConflictPhase.Generating, ConflictPhase.Saving)) return
        _calendarConflict.value = null
        if (review.kind == ConflictKind.Export) _calendarExport.value = null
    }

    /** Consent belongs to this observation. A final read either dispatches once or replaces review. */
    fun continueCalendarConflict(unchecked: Boolean = false): Boolean {
        val review = _calendarConflict.value ?: return false
        if (review.phase != if (unchecked) ConflictPhase.Unchecked else ConflictPhase.Review) return false
        if (review.kind == ConflictKind.Export && review.outcome == CalendarReadOutcome.PermissionMissing) return false
        if (!reviewSourceCurrent(review) || (review.kind == ConflictKind.Replacement && !regenerationSaveReady())) return false
        if (review.kind == ConflictKind.Export) {
            val export = _calendarExport.value?.takeIf { it.id == review.exportId } ?: return false
            _calendarExport.value = export.copy(phase = review.exportConfirmation ?: return false, checked = review.outcome, unchecked = unchecked)
            _calendarConflict.value = null
        } else readConflict(review, final = true, unchecked = unchecked)
        return true
    }

    private fun reviewSourceCurrent(review: CalendarConflictState): Boolean = when (review.kind) {
        ConflictKind.Creation -> review.form == _form.value
        ConflictKind.Replacement -> review.source == review.source?.ordinal?.let(::plan) &&
            review.envelope == committedSnapshot && regenerationSaveReady()
        ConflictKind.Export -> review.source == review.source?.ordinal?.let(::plan) &&
            _calendarExport.value?.id == review.exportId
    }

    private fun readConflict(review: CalendarConflictState, final: Boolean, unchecked: Boolean = false) {
        if (!reviewSourceCurrent(review)) return
        _calendarConflict.value = review.copy(phase = ConflictPhase.Reading)
        viewModelScope.launch {
            val outcome = readCalendar(review.window)
            if (_calendarConflict.value?.id != review.id || !reviewSourceCurrent(review)) return@launch
            val snapshot = (outcome as? CalendarReadOutcome.Loaded)?.snapshot
            val updated = review.copy(
                outcome = outcome,
                conflicts = CalendarConflicts.compare(review.targets, snapshot?.occurrences.orEmpty()),
                phase = if (snapshot == null) ConflictPhase.Unchecked else ConflictPhase.Review,
            )
            _calendarConflict.value = updated
            if (final) {
                if (outcome != review.outcome) return@launch
                if (snapshot == null && !unchecked) return@launch
                if (review.kind == ConflictKind.Export) writeCalendarExport(updated)
                else sendReviewed(updated, unchecked)
            } else if (snapshot != null && (updated.conflicts.matches.isEmpty() ||
                    (review.kind == ConflictKind.Creation && updated.conflicts.matches.all {
                        CalendarConflicts.isImported(it.occurrence, review.request.busySchedules)
                    }))) {
                if (review.kind == ConflictKind.Export) continueCalendarConflict()
                else readConflict(updated, final = true)
            }
        }
    }

    private fun sendReviewed(review: CalendarConflictState, unchecked: Boolean) {
        if (!reviewSourceCurrent(review) || !storageReady) return
        val reviewed = review.request.copy(busySchedules = if (unchecked) review.request.busySchedules else review.snapshot!!.schedules)
        lastGenerationReview = review.copy(request = reviewed)
        val timed = plannedFromNow(reviewed)
        val request = timed.copy(busySchedules = com.swpp.licenseplanner.domain.generationBusy(
            timed.busySchedules, _plans.value, calendarHome.hiddenPlans,
            WireDateTime.parseOrNull(timed.preparationStart)!!, WireDateTime.parseOrNull(timed.examDate)!!,
            review.source?.ordinal,
        ))
        if (review.kind == ConflictKind.Creation) {
            advanceCreationStep(CreationStep.AVAILABILITY)
            _calendarConflict.value = null
        } else _calendarConflict.value = review.copy(phase = ConflictPhase.Generating)
        _generation.value = GenerationState.Loading
        val attempt = startTask(TrackedTask.Generate, TaskContext.CalendarApplied.takeIf { request.busySchedules.isNotEmpty() })
        generationJob = viewModelScope.launch {
            val outcome = planningRepository.generate(request)
            currentCoroutineContext().ensureActive()
            when (outcome) {
                is PlanOutcome.Success -> {
                    if (review.kind == ConflictKind.Replacement) {
                        if (!reviewSourceCurrent(review) || outcome.isDemo != review.source!!.isDemo ||
                            scheduleRowProblem(outcome.response.schedules) != null ||
                            (!outcome.isDemo && (outcome.response.scheduleCsvFile.isNullOrBlank() ||
                                outcome.response.scheduleCsvFile == review.source.scheduleCsvFile))) {
                            _generation.value = GenerationState.Failure(ApiError.InvalidResponse(null))
                            _calendarConflict.update { it?.copy(phase = ConflictPhase.Failed) }
                            finishTask(attempt, taskOutcome(ApiError.InvalidResponse(null)))
                            return@launch
                        }
                        val replacement = SessionPlan.register(review.source.ordinal, request, outcome.response, review.source.isDemo)
                            .copy(originalScoringMode = review.source.originalScoringMode)
                        val candidate = review.envelope!!.copy(plans = review.envelope.plans.map {
                            if (it.ordinal == replacement.ordinal) replacement else it
                        })
                        _calendarConflict.update { it?.copy(phase = ConflictPhase.Saving) }
                        write(PendingLocalWrite(candidate, replacementId = review.id, replacementOrdinal = review.source.ordinal,
                            attempts = listOfNotNull(attempt), completion = CalendarSuccess.PlanUpdated))
                        _generation.value = GenerationState.Idle
                    } else {
                        val plan = SessionPlan.register(nextOrdinal++, request, outcome.response, outcome.isDemo)
                            .copy(originalScoringMode = _form.value.attempt?.mode ?: "fixed")
                        _plans.update { it + plan }
                        _generatedPlan.value = plan.ordinal
                        _inputEditSource.value = null
                        _generation.value = GenerationState.Success(outcome.response, outcome.isDemo)
                        completeCreation(PlanSnapshot(_plans.value, nextOrdinal = nextOrdinal), attempt)
                    }
                }
                is PlanOutcome.DemoShortfall -> {
                    _generation.value = GenerationState.DemoShortfall(outcome.required, outcome.available)
                    if (review.kind == ConflictKind.Replacement) _calendarConflict.update { it?.copy(phase = ConflictPhase.Failed) }
                    finishTask(attempt, NoCapacityOutcome)
                }
                is PlanOutcome.Failure -> {
                    _generation.value = GenerationState.Failure(outcome.error)
                    if (review.kind == ConflictKind.Replacement) _calendarConflict.update { it?.copy(phase = ConflictPhase.Failed) }
                    finishTask(attempt, taskOutcome(outcome.error))
                }
            }
        }
    }

    /**
     * A plan starting today never places study before it is made: its start is sent as the next
     * 5-minute mark after now, which the plan then keeps as its start.
     */
    private fun plannedFromNow(request: StudyPlanRequest): StudyPlanRequest {
        val start = WireDateTime.parseOrNull(request.preparationStart) ?: return request
        val exam = WireDateTime.parseOrNull(request.examDate) ?: return request
        val now = currentMinute()
        if (start.toLocalDate() != now.toLocalDate()) return request
        val next = now.withSecond(0).withNano(0).plusMinutes(1)
        val from = next.plusMinutes(((5 - next.minute % 5) % 5).toLong())
        return if (start.isBefore(from) && from.isBefore(exam)) request.copy(preparationStart = WireDateTime.format(from)) else request
    }

    private fun finishReplacement(id: Int, saved: Boolean) {
        _calendarConflict.update { if (it?.id == id) it.copy(phase = if (saved) ConflictPhase.Replaced else ConflictPhase.Unsaved) else it }
    }

    /** The learner chose saved plan [ordinal] from the plan list; its view has not rendered yet. */
    fun openSavedPlan(ordinal: Int) {
        if (plan(ordinal) == null) return
        reopenOrdinal = ordinal
        startTask(TrackedTask.PlanReopen)
    }

    /** Plan [ordinal]'s committed rows are shown. Only the plan chosen from the list completes its reopen, once. */
    fun savedPlanShown(ordinal: Int) {
        if (reopenOrdinal != ordinal) return
        reopenOrdinal = null
        finishTask(TrackedTask.PlanReopen, TaskResult.Success)
    }

    /**
     * Opens [ordinal] for adjustment. A different plan starts with no outcome and no selection,
     * except that a plan awaiting reload shows its own failed session again; the same plan keeps
     * both except a shown move, and every plan keeps its [SessionPlan.recovery].
     * Refused while an adjustment or reload is in flight.
     */
    fun selectPlan(ordinal: Int): Boolean {
        if (_adjustment.value.planOrdinal != ordinal) _freeTimeSearch.value = null
        if (busy) return false
        val plan = plan(ordinal) ?: return false
        if (_adjustment.value.planOrdinal != ordinal) {
            val retained = plan.recoveryScheduleId
                ?.takeIf { plan.recovery == PlanRecovery.ReloadRequired && plan.isStudy(it) }
            _adjustment.value = AdjustmentSelection(planOrdinal = ordinal, failedScheduleId = retained)
            pendingAdjustment = null
        } else if (_adjustment.value.state is AdjustmentState.Success) {
            // A shown move describes the last visit only; reopening the plan starts without it.
            _adjustment.update { it.copy(state = AdjustmentState.Idle) }
        }
        return true
    }

    /**
     * Marks one study row of the selected plan as failed, replacing any earlier choice.
     * Ignored while the plan needs a reload or is missing, so the recovery state stays.
     */
    fun selectFailedSession(scheduleId: String) {
        val selection = _adjustment.value
        if (selection.failedScheduleId != scheduleId) _freeTimeSearch.value = null
        if (busy || selection.failedScheduleId == scheduleId) return
        val plan = selectedPlan() ?: return
        if (plan.recovery != PlanRecovery.Ready || !plan.isStudy(scheduleId)) return
        _adjustment.value = selection.copy(failedScheduleId = scheduleId, state = AdjustmentState.Idle, manual = null)
        pendingAdjustment = null
    }

    /**
     * Drops the chosen study row before anything was sent for it. Returns whether a choice was
     * dropped; a request in flight, an outcome with retry, an open chosen-time draft and a plan
     * awaiting reload keep their selection.
     */
    fun clearFailedSession(): Boolean {
        if (busy || !idleSelection()) return false
        _adjustment.update { it.copy(failedScheduleId = null) }
        pendingAdjustment = null
        return true
    }

    /**
     * Leaving 「일정 조정」 drops a choice that was never sent, so reopening starts without one.
     * Every other selection keeps its existing handling, including a reload's recovery target.
     */
    fun leaveAdjustment() {
        if (!idleSelection()) return
        _adjustment.update { it.copy(failedScheduleId = null) }
        pendingAdjustment = null
    }

    private fun idleSelection(): Boolean {
        val selection = _adjustment.value
        return selection.failedScheduleId != null && selection.state == AdjustmentState.Idle && selection.manual == null &&
            selectedPlan()?.recovery == PlanRecovery.Ready
    }

    fun canSearchFreeTime(): Boolean {
        val source = selectedPlan()?.takeIf { it.canAdjust } ?: return false
        return _adjustment.value.state.isNoFit() && source.isStudy(_adjustment.value.failedScheduleId ?: "") &&
            AvailabilityWire.context(source.original)?.let(FreeTime::band) != null
    }

    fun startFreeTimeSearch(): Boolean {
        if (busy || generating || !regenerationSaveReady() || !canSearchFreeTime()) return false
        _freeTimeSearch.value = FreeTimeSearch(nextConflictId++, selectedPlan()!!, _adjustment.value.failedScheduleId!!)
        return true
    }

    private fun freeTimeSourceCurrent(search: FreeTimeSearch): Boolean = selectedPlan() == search.source &&
        _adjustment.value.failedScheduleId == search.targetId && _adjustment.value.state.isNoFit() && regenerationSaveReady()

    fun freeTimePermissionPrompted() {
        _freeTimeSearch.update { if (it?.phase == FreeTimePhase.RequestingPermission) it.copy(phase = FreeTimePhase.AwaitingPermission) else it }
    }

    fun onFreeTimePermission(granted: Boolean, id: Int? = _freeTimeSearch.value?.id) {
        val search = _freeTimeSearch.value?.takeIf { it.id == id && it.phase in
            setOf(FreeTimePhase.RequestingPermission, FreeTimePhase.AwaitingPermission) } ?: return
        if (!freeTimeSourceCurrent(search)) return cancelFreeTimeSearch()
        if (!granted) {
            _freeTimeSearch.value = search.copy(phase = FreeTimePhase.PermissionDenied)
            return
        }
        _freeTimeSearch.value = search.copy(phase = FreeTimePhase.Reading)
        viewModelScope.launch {
            val original = search.source.original
            val exam = requireNotNull(WireDateTime.parseOrNull(original.examDate))
            val outcome = readCalendar(CalendarReadWindow(currentMinute().toLocalDate(), exam.toLocalDate().plusDays(1)))
            if (_freeTimeSearch.value?.id != search.id) return@launch
            if (!freeTimeSourceCurrent(search)) { cancelFreeTimeSearch(); return@launch }
            _freeTimeSearch.value = when (outcome) {
                CalendarReadOutcome.PermissionMissing -> search.copy(phase = FreeTimePhase.PermissionDenied)
                CalendarReadOutcome.Unavailable -> search.copy(phase = FreeTimePhase.Unavailable)
                is CalendarReadOutcome.Loaded -> {
                    val suggestions = FreeTime.suggest(requireNotNull(AvailabilityWire.context(original)),
                        search.source.current.schedules, search.targetId, outcome.snapshot.occurrences,
                        requireNotNull(WireDateTime.parseOrNull(original.preparationStart)), exam, currentMinute())
                    search.copy(phase = if (suggestions.isEmpty()) FreeTimePhase.NoTime else FreeTimePhase.Results,
                        suggestions = suggestions)
                }
            }
        }
    }

    fun selectFreeTime(index: Int) {
        _freeTimeSearch.update { if (it?.phase == FreeTimePhase.Results && index in it.suggestions.indices) it.copy(selected = index) else it }
    }

    fun cancelFreeTimeSearch() { _freeTimeSearch.value = null; refreshNoticesWhenIdle() }

    fun retryFreeTimeSearch() {
        _freeTimeSearch.update { if (it?.phase in setOf(FreeTimePhase.Unavailable, FreeTimePhase.NoTime))
            it?.copy(id = nextConflictId++, phase = FreeTimePhase.RequestingPermission) else it }
    }

    fun chooseTimeManually(): Boolean {
        val search = _freeTimeSearch.value ?: return false
        val current = freeTimeSourceCurrent(search)
        _freeTimeSearch.value = null
        return current && startManualMove()
    }

    fun confirmFreeTime(): Boolean {
        val search = _freeTimeSearch.value?.takeIf { it.phase == FreeTimePhase.Results } ?: return false
        val suggestion = search.selected?.let(search.suggestions::getOrNull) ?: return false
        if (!freeTimeSourceCurrent(search)) { cancelFreeTimeSearch(); return false }
        _freeTimeSearch.value = null
        if (!startManualMove()) return false
        setManualStart(suggestion.start)
        return sendManual(confirmOutsideAvailability = suggestion.outsideWindows)
    }

    fun canSearchRemainingFreeTime(): Boolean {
        val failure = _remainingStudy.value as? RemainingStudyState.Failure ?: return false
        return (failure.noFit || failure.error is ApiError.ManualMoveRejected) &&
            plan(failure.input.source.ordinal) == failure.input.source && failure.input.source.canAdjust &&
            AvailabilityWire.context(failure.input.source.original)?.let(FreeTime::band) != null
    }

    fun startRemainingFreeTimeSearch(): Boolean {
        val failure = _remainingStudy.value as? RemainingStudyState.Failure ?: return false
        if (!canSearchRemainingFreeTime() || busy || generating || !regenerationSaveReady()) return false
        _remainingStudy.value = RemainingStudyState.CalendarSearch(nextConflictId++, failure.input.copy(destinations = null, confirmOutside = false))
        return true
    }

    fun remainingFreeTimePermissionPrompted() {
        val search = _remainingStudy.value as? RemainingStudyState.CalendarSearch ?: return
        if (search.phase == FreeTimePhase.RequestingPermission) _remainingStudy.value = search.copy(phase = FreeTimePhase.AwaitingPermission)
    }

    fun onRemainingFreeTimePermission(granted: Boolean, id: Int?) {
        val search = (_remainingStudy.value as? RemainingStudyState.CalendarSearch)?.takeIf { it.id == id &&
            it.phase in setOf(FreeTimePhase.RequestingPermission, FreeTimePhase.AwaitingPermission) } ?: return
        if (granted) readRemainingFreeTime(search, final = false)
        else _remainingStudy.value = search.copy(phase = FreeTimePhase.PermissionDenied)
    }

    fun retryRemainingFreeTimeSearch() {
        val search = _remainingStudy.value as? RemainingStudyState.CalendarSearch ?: return
        if (search.phase !in setOf(FreeTimePhase.Unavailable, FreeTimePhase.NoTime)) return
        _remainingStudy.value = search.copy(id = nextConflictId++, phase = FreeTimePhase.RequestingPermission)
    }

    fun selectFollowUpTime(index: Int) {
        val search = _remainingStudy.value as? RemainingStudyState.CalendarSearch ?: return
        if (search.phase == FreeTimePhase.Results && index in search.suggestions.indices) {
            _remainingStudy.value = search.copy(selected = index)
        }
    }

    fun confirmRemainingFreeTime(): Boolean {
        val search = (_remainingStudy.value as? RemainingStudyState.CalendarSearch)?.takeIf { it.phase == FreeTimePhase.Results } ?: return false
        if (search.input.followUpScheduleId != null && search.selected == null) return false
        readRemainingFreeTime(search, final = true)
        return true
    }

    private fun readRemainingFreeTime(search: RemainingStudyState.CalendarSearch, final: Boolean) {
        if (plan(search.input.source.ordinal) != search.input.source || !regenerationSaveReady()) {
            _remainingStudy.value = RemainingStudyState.Invalid("계획이 바뀌었어요. 다시 검토해 주세요.")
            return
        }
        val original = search.input.source.original
        val exam = requireNotNull(WireDateTime.parseOrNull(original.examDate))
        if (search.input.followUpScheduleId != null && currentMinute().plusMinutes(1) >= exam) {
            remainingStage(remainingSource(search.input), AdjustmentStage.Search, StageOutcome.NoCapacity)
            _remainingStudy.value = search.copy(phase = FreeTimePhase.NoTime, suggestions = emptyList(), selected = null)
            return
        }
        _remainingStudy.value = search.copy(phase = FreeTimePhase.Reading)
        viewModelScope.launch {
            val source = search.input.source
            val outcome = readCalendar(CalendarReadWindow(currentMinute().toLocalDate(), exam.toLocalDate().plusDays(1)))
            if ((_remainingStudy.value as? RemainingStudyState.CalendarSearch)?.id != search.id) return@launch
            if (plan(source.ordinal) != source || !regenerationSaveReady()) {
                _remainingStudy.value = RemainingStudyState.Invalid("계획이 바뀌었어요. 다시 검토해 주세요.")
                return@launch
            }
            when (outcome) {
                CalendarReadOutcome.PermissionMissing -> {
                    remainingStage(remainingSource(search.input), AdjustmentStage.Search, StageOutcome.Unavailable)
                    _remainingStudy.value = search.copy(phase = FreeTimePhase.PermissionDenied)
                }
                CalendarReadOutcome.Unavailable -> {
                    remainingStage(remainingSource(search.input), AdjustmentStage.Search, StageOutcome.Unavailable)
                    _remainingStudy.value = search.copy(phase = FreeTimePhase.Unavailable)
                }
                is CalendarReadOutcome.Loaded -> {
                    if (search.input.followUpScheduleId != null) {
                        applyFollowUpCalendarRead(search, outcome.snapshot, final)
                        return@launch
                    }
                    val placed = FreeTime.placeBatch(requireNotNull(AvailabilityWire.context(original)), source.current.schedules,
                        search.input.work.instructions, outcome.snapshot.occurrences,
                        requireNotNull(WireDateTime.parseOrNull(original.preparationStart)), exam, search.input.replanFrom, currentMinute())
                    if (placed == null) {
                        remainingStage(TaskSource.WholePlanReplan, AdjustmentStage.Search, StageOutcome.NoCapacity)
                        _remainingStudy.value = search.copy(phase = FreeTimePhase.NoTime, placements = emptyList())
                    } else if (final && placed == search.placements) {
                        sendRemainingStudy(search.input.copy(destinations = placed.associate { it.sourceId to
                            requireNotNull(WireDateTime.parseOrNull(it.row.startDate)) }, confirmOutside = placed.any { it.outsideWindows }))
                    } else {
                        if (!final) remainingStage(TaskSource.WholePlanReplan, AdjustmentStage.Search, StageOutcome.Suggested)
                        _remainingStudy.value = search.copy(phase = FreeTimePhase.Results, placements = placed, changed = final)
                    }
                }
            }
        }
    }

    private fun applyFollowUpCalendarRead(search: RemainingStudyState.CalendarSearch, snapshot: CalendarBusySnapshot, final: Boolean) {
        val input = search.input
        val contribution = input.work.contributions.single()
        val original = input.source.original
        val availability = requireNotNull(AvailabilityWire.context(original))
        val earliest = maxOf(input.replanFrom, currentMinute().withSecond(0).withNano(0).plusMinutes(1))
        val chosen = if (final) search.selected?.let(search.suggestions::getOrNull) else null
        // With the source held constant, only the current time and the fresh calendar can invalidate this choice.
        if (chosen != null && chosen.start >= earliest &&
            snapshot.occurrences.none { it.start < chosen.end && chosen.start < it.end }) {
            sendRemainingStudy(input.copy(destinations = mapOf(contribution.source.scheduleId to chosen.start),
                confirmOutside = chosen.outsideWindows))
            return
        }
        val suggestions = FreeTime.suggest(availability, input.source.current.schedules, contribution.source.scheduleId,
            snapshot.occurrences, requireNotNull(WireDateTime.parseOrNull(original.preparationStart)),
            requireNotNull(WireDateTime.parseOrNull(original.examDate)), earliest, remainingMinutes = contribution.remainingMinutes)
        if (suggestions.isEmpty() || !final) {
            remainingStage(TaskSource.CheckInFollowUp, AdjustmentStage.Search,
                if (suggestions.isEmpty()) StageOutcome.NoCapacity else StageOutcome.Suggested)
        }
        _remainingStudy.value = search.copy(phase = if (suggestions.isEmpty()) FreeTimePhase.NoTime else FreeTimePhase.Results,
            suggestions = suggestions, selected = null, changed = final)
    }

    /** The same entry rule is used by rendered controls and direct calls. */
    fun remainingStudyBlockReason(ordinal: Int): String? {
        if (!regenerationSaveReady()) return "먼저 이 기기에 저장해 주세요. 저장하지 못한 변경이 있어요."
        val source = plan(ordinal) ?: return "계획을 찾을 수 없어요."
        if (!source.canAdjust) return "최신 계획을 확인하거나 새 계획을 만들어 주세요."
        if (busy || generating || noticeReading || _noticePermission.value != null ||
            _questionLoad.value == QuestionLoadState.Loading || _adjustment.value.manual != null ||
            _checkIn.value?.save == CheckInSave.Editing) return "진행 중인 작업을 마친 뒤 다시 시도해 주세요."
        return null
    }

    fun startRemainingStudy(ordinal: Int): Boolean {
        if (remainingStudyBlockReason(ordinal) != null) return false
        val source = plan(ordinal) ?: return false
        _remainingStudy.value = try {
            RemainingStudyState.Review(RemainingStudyInput(source, RemainingStudy.calculate(source),
                currentMinute().withSecond(0).withNano(0).plusMinutes(1)))
        } catch (_: IllegalArgumentException) {
            RemainingStudyState.Invalid("공부 시간이나 일정 번호를 처리할 수 없어요. 계획을 확인해 주세요.")
        } catch (_: ArithmeticException) {
            RemainingStudyState.Invalid("공부 시간이나 일정 번호가 처리 가능한 범위를 넘었어요.")
        }
        return true
    }

    /** Cancelling or leaving a result never writes or resumes a mutation. */
    fun closeRemainingStudy(): Boolean {
        if (_remainingStudy.value is RemainingStudyState.Loading ||
            (_remainingStudy.value as? RemainingStudyState.Success)?.save == MoveSave.Saving) return false
        when (val state = _remainingStudy.value) {
            is RemainingStudyState.Review -> remainingStage(remainingSource(state.input), AdjustmentStage.Review, StageOutcome.Dismissed)
            is RemainingStudyState.CalendarSearch -> remainingStage(remainingSource(state.input), AdjustmentStage.Review, StageOutcome.Dismissed)
            else -> Unit
        }
        _remainingStudy.value = null
        refreshNoticesWhenIdle()
        return true
    }

    /**
     * The remaining-study entry rule, then the plan's own retained context and at least one
     * unreported study row from now on. The same rule guards rendered controls and direct calls.
     */
    fun reassessmentBlockReason(ordinal: Int): String? {
        remainingStudyBlockReason(ordinal)?.let { return it }
        val source = plan(ordinal) ?: return "계획을 찾을 수 없어요."
        val original = source.original
        val start = WireDateTime.parseOrNull(original.preparationStart)
        val exam = WireDateTime.parseOrNull(original.examDate)
        if (start == null || exam == null || AvailabilityWire.context(original)?.hasWindows() != true) {
            return "최신 계획을 확인하거나 새 계획을 만들어 주세요."
        }
        val now = currentMinute()
        if (!exam.isAfter(now) || !Reassessment.hasRevisable(source, now)) return REASSESSMENT_NOTHING_LEFT
        return null
    }

    /** Opens the quiz for [ordinal]'s plan and loads its questions; nothing is read before this. */
    fun startReassessment(ordinal: Int): Boolean {
        if (reassessmentBlockReason(ordinal) != null) return false
        val source = plan(ordinal) ?: return false
        loadReassessmentQuestions(source)
        return true
    }

    fun retryReassessmentQuestions(): Boolean {
        val failed = _reassessment.value as? ReassessmentState.LoadFailure ?: return false
        loadReassessmentQuestions(failed.source)
        return true
    }

    private fun loadReassessmentQuestions(source: SessionPlan) {
        val loading = ReassessmentState.Loading(source, ++reassessmentAttempt)
        _reassessment.value = loading
        val attempt = startTask(TrackedTask.ReassessQuiz)
        viewModelScope.launch {
            val outcome = reassessmentRepository.questions(source.original.certificationId)
            if (_reassessment.value != loading) return@launch
            _reassessment.value = when (outcome) {
                is ReassessmentQuestionsOutcome.Loaded ->
                    if (outcome.questions.isEmpty()) ReassessmentState.LoadFailure(source, ApiError.InvalidResponse("no questions"))
                    else ReassessmentState.Quiz(source, outcome.questions, assessmentAttempt = outcome.attempt)
                ReassessmentQuestionsOutcome.ServerNeedsUpdate -> ReassessmentState.ServerNeedsUpdate(source)
                is ReassessmentQuestionsOutcome.Failure -> ReassessmentState.LoadFailure(source, outcome.error)
            }
            when (val state = _reassessment.value) {
                is ReassessmentState.LoadFailure -> finishTask(attempt, taskOutcome(state.error))
                is ReassessmentState.ServerNeedsUpdate -> finishTask(attempt, TaskResult.Failure, TaskReason.Upstream)
                else -> Unit
            }
        }
    }

    fun answerReassessment(questionId: Int, choiceKey: String) {
        val quiz = _reassessment.value as? ReassessmentState.Quiz ?: return
        val question = quiz.questions.firstOrNull { it.question.id == questionId }?.question ?: return
        if (choiceKey != UNKNOWN_KEY && choiceKey !in question.answerChoices) return
        var answers = quiz.answers + (questionId to choiceKey)
        val group = quiz.assessmentAttempt?.groups?.firstOrNull { it.anchorId == questionId }
        if (group != null && quiz.answers[questionId] != null &&
            com.swpp.licenseplanner.domain.Scoring.isCorrect(question, quiz.answers[questionId]) !=
            com.swpp.licenseplanner.domain.Scoring.isCorrect(question, choiceKey)) {
            answers = answers - group.easierId - group.harderId
        }
        _reassessment.value = quiz.copy(answers = answers)
    }

    fun showReassessmentQuestion(index: Int) {
        val quiz = _reassessment.value as? ReassessmentState.Quiz ?: return
        if (index in quiz.presented.indices) _reassessment.value = quiz.copy(index = index)
    }

    /** Shows results only when every question is answered; otherwise shows the first unanswered one. */
    fun finishReassessmentQuiz(): Boolean {
        val quiz = _reassessment.value as? ReassessmentState.Quiz ?: return false
        quiz.firstUnanswered?.let {
            _reassessment.value = quiz.copy(index = it)
            return false
        }
        if (plan(quiz.source.ordinal) != quiz.source || !regenerationSaveReady()) {
            _reassessment.value = ReassessmentState.Invalid(quiz.source, REASSESSMENT_PLAN_CHANGED)
            return false
        }
        if (!quiz.allAnswered) return false
        val input = ReassessmentInput(quiz.source, quiz.presented, quiz.answers, currentMinute(), attempt = quiz.assessmentAttempt)
        val record = reassessmentRecord(input, currentDate())
        val savedSource = quiz.source.copy(reassessments = quiz.source.reassessments + record)
        updatePlan(savedSource.ordinal) { savedSource }
        val results = ReassessmentState.Results(savedSource, quiz.presented, quiz.answers, MoveSave.Saving, quiz.assessmentAttempt)
        _reassessment.value = results
        _storage.value = PlanStorage.Saving
        val pending = PendingLocalWrite(PlanSnapshot(_plans.value, creationDraft = _committedDraft.value, nextOrdinal = nextOrdinal),
            reassessmentResult = results, recoversResult = true)
        viewModelScope.launch { write(pending) }
        finishTask(TrackedTask.ReassessQuiz, TaskResult.Success)
        return true
    }

    /**
     * Asks how the shown results would change future study, or asks again with the same answers
     * after an out-of-date preview or a retryable failure. A preview can revise study from the
     * current minute and only saves recovery status if the server reports a stale or missing plan.
     * Returns whether a request started.
     */
    fun previewReassessment(): Boolean {
        val results = _reassessment.value as? ReassessmentState.Results
        if (results != null && results.save != MoveSave.Saved) return false
        val prior = when (val state = _reassessment.value) {
            is ReassessmentState.Results -> ReassessmentInput(state.source, state.questions, state.answers, currentMinute(), attempt = state.assessmentAttempt)
            is ReassessmentState.Stopped -> if (state.canPreviewAgain) {
                state.input
            } else return false
            else -> return false
        }
        val source = prior.source
        val start = WireDateTime.parseOrNull(source.original.preparationStart)
        if (start == null || plan(source.ordinal) != source || !regenerationSaveReady()) {
            _reassessment.value = ReassessmentState.Invalid(source, REASSESSMENT_PLAN_CHANGED)
            return false
        }
        val input = ReassessmentInput(source, prior.questions, prior.answers,
            maxOf(currentMinute().withSecond(0).withNano(0), start), attempt = prior.attempt)
        val previewing = ReassessmentState.Previewing(input, ++reassessmentAttempt)
        _reassessment.value = previewing
        val attempt = startTask(TrackedTask.ReassessPreview)
        viewModelScope.launch {
            val outcome = reassessmentRepository.preview(input)
            if (_reassessment.value != previewing) return@launch
            when (outcome) {
                is ReassessmentOutcome.Previewed -> finishTask(attempt, TaskResult.Success)
                is ReassessmentOutcome.Rejected -> finishTask(attempt, rejectionOutcome(outcome.failure))
                is ReassessmentOutcome.Failure -> finishTask(attempt, taskOutcome(outcome.error))
                else -> finishTask(attempt, TaskResult.Failure, TaskReason.Upstream)
            }
            _reassessment.value = when (outcome) {
                is ReassessmentOutcome.Previewed -> ReassessmentState.Preview(input, outcome.preview)
                is ReassessmentOutcome.Rejected -> ReassessmentState.Stopped(input, stopFor(outcome.failure))
                ReassessmentOutcome.ServerNeedsUpdate -> ReassessmentState.ServerNeedsUpdate(source)
                is ReassessmentOutcome.Failure -> {
                    val recovery = when (outcome.error) {
                        ApiError.PlanConflict -> PlanRecovery.ReloadRequired
                        ApiError.PlanNotFound -> PlanRecovery.Missing
                        else -> null
                    }
                    if (recovery != null) {
                        updatePlan(source.ordinal) { it.copy(recovery = recovery, recoveryScheduleId = null) }
                        _reassessment.value = ReassessmentState.Stopped(input, ReassessmentStop.PlanUnavailable, outcome.error)
                        commit(_plans.value)
                        return@launch
                    }
                    ReassessmentState.Stopped(input, ReassessmentStop.PreviewFailed, outcome.error)
                }
                is ReassessmentOutcome.Committed ->
                    ReassessmentState.Stopped(input, ReassessmentStop.PreviewFailed, ApiError.InvalidResponse("unexpected update"))
            }
        }
        return true
    }

    private fun rejectionOutcome(failure: ReassessmentFailure): TaskOutcome = when (failure) {
        ReassessmentFailure.NotEnoughTime -> NoCapacityOutcome
        ReassessmentFailure.PreviewExpired -> TaskOutcome(TaskResult.ExpectedRejection, TaskReason.StalePlan)
        ReassessmentFailure.NothingToRevise, ReassessmentFailure.MissingPlanContext ->
            TaskOutcome(TaskResult.ExpectedRejection, TaskReason.InvalidInput)
    }

    private fun stopFor(failure: ReassessmentFailure): ReassessmentStop = when (failure) {
        ReassessmentFailure.NothingToRevise -> ReassessmentStop.NothingLeft
        ReassessmentFailure.MissingPlanContext -> ReassessmentStop.MissingPlanContext
        ReassessmentFailure.NotEnoughTime -> ReassessmentStop.NotEnoughTime
        ReassessmentFailure.PreviewExpired -> ReassessmentStop.Expired
    }

    /**
     * Sends the shown preview's one update. Like remaining study, a live plan first saves its
     * recovery gate, then only a result equal to the preview is applied and saved; any other
     * result may have changed the server, so the plan then needs an explicit reload. A definite
     * rejection clears the gate and changes nothing. Returns whether the update was sent.
     */
    fun confirmReassessment(): Boolean {
        val shown = _reassessment.value as? ReassessmentState.Preview ?: return false
        if (!shown.preview.hasChanges) return false
        val input = shown.input
        val ordinal = input.source.ordinal
        if (!regenerationSaveReady() || plan(ordinal) != input.source || deleting ||
            adjusting || reloading || exporting || readingCalendar || generating || noticeReading ||
            _calendarConflict.value != null || _manualReview.value != null || _noticePermission.value != null ||
            _freeTimeSearch.value != null || _remainingStudy.value.holdsSource ||
            _adjustment.value.manual != null || _checkIn.value?.save == CheckInSave.Editing) {
            _reassessment.value = ReassessmentState.Invalid(input.source, REASSESSMENT_PLAN_CHANGED)
            return false
        }
        _reassessment.value = ReassessmentState.Committing(input, shown.preview)
        val attempt = startTask(TrackedTask.ReassessApply)
        viewModelScope.launch {
            val live = !input.source.isDemo
            if (live && !commit(unresolved(ordinal, null), inFlightAdjustment = ordinal)) {
                pendingWrite = PendingLocalWrite(committedSnapshot)
                _reassessment.value = ReassessmentState.Invalid(input.source,
                    "이 기기에 저장하지 못해 요청을 보내지 않았어요. 다시 저장한 뒤 다시 진단해 주세요.")
                finishTask(attempt, TaskResult.Failure, TaskReason.LocalStorage)
                return@launch
            }
            val received = reassessmentRepository.commit(input.copy(previewToken = shown.preview.previewToken), shown.preview.rows)
            val outcome = if (received is ReassessmentOutcome.Committed) {
                (reassessmentResponseProblem(input, received.response) ?: "result differs from the preview".takeIf {
                    received.response.schedules.associateBy { it.scheduleId } != shown.preview.rows.associateBy { it.scheduleId }
                })?.let { ReassessmentOutcome.Failure(ApiError.InvalidResponse(it)) } ?: received
            } else received
            when (outcome) {
                is ReassessmentOutcome.Committed -> {
                    updatePlan(ordinal) {
                        val adopted = it.withAppliedRows(outcome.response)
                        adopted.copy(recovery = PlanRecovery.Ready, recoveryScheduleId = null)
                    }
                    if (_adjustment.value.planOrdinal == ordinal) _adjustment.value = AdjustmentSelection(planOrdinal = ordinal)
                    pendingAdjustment = null
                    acceptedManualReview = null
                    val done = ReassessmentState.Done(input, shown.preview)
                    _reassessment.value = done
                    write(PendingLocalWrite(PlanSnapshot(_plans.value, creationDraft = _committedDraft.value,
                        nextOrdinal = nextOrdinal), reassessment = done, attempts = listOfNotNull(attempt)))
                }
                is ReassessmentOutcome.Failure -> {
                    finishTask(attempt, taskOutcome(outcome.error))
                    val recovery = if (live) outcome.error.recoveryAfterMutation(strictServerFailures = true) else PlanRecovery.Ready
                    updatePlan(ordinal) { it.copy(recovery = recovery, recoveryScheduleId = null) }
                    _reassessment.value = ReassessmentState.Stopped(input, ReassessmentStop.CommitFailed, outcome.error)
                    if (live) commit(_plans.value)
                }
                else -> {
                    if (outcome is ReassessmentOutcome.Rejected) finishTask(attempt, rejectionOutcome(outcome.failure))
                    else finishTask(attempt, TaskResult.Failure, TaskReason.Upstream)
                    updatePlan(ordinal) { it.copy(recovery = PlanRecovery.Ready, recoveryScheduleId = null) }
                    _reassessment.value = when (outcome) {
                        is ReassessmentOutcome.Rejected -> ReassessmentState.Stopped(input, stopFor(outcome.failure))
                        is ReassessmentOutcome.Previewed ->
                            ReassessmentState.Stopped(input, ReassessmentStop.PreviewFailed, ApiError.InvalidResponse("unexpected preview"))
                        else -> ReassessmentState.ServerNeedsUpdate(input.source)
                    }
                    if (live) commit(_plans.value)
                }
            }
        }
        return true
    }

    /**
     * Leaving discards answers, results and any preview. While the update or its save is in
     * progress the flow cannot be left, as with remaining study.
     */
    fun closeReassessment(): Boolean {
        if (_reassessment.value == null || _reassessment.value.holdsCommit) return false
        finishTask(TrackedTask.ReassessQuiz, TaskResult.Cancelled)
        finishTask(TrackedTask.ReassessPreview, TaskResult.Cancelled)
        _reassessment.value = null
        refreshNoticesWhenIdle()
        return true
    }

    fun confirmRemainingStudy(): Boolean {
        val review = _remainingStudy.value as? RemainingStudyState.Review ?: return false
        return sendRemainingStudy(review.input)
    }

    private fun sendRemainingStudy(input: RemainingStudyInput): Boolean {
        if (input.work.totalMinutes == 0L) return false
        if (!regenerationSaveReady() || plan(input.source.ordinal) != input.source ||
            adjusting || reloading || exporting || readingCalendar || generating || noticeReading ||
            _calendarConflict.value != null || _manualReview.value != null || _noticePermission.value != null ||
            _adjustment.value.manual != null || _checkIn.value?.save == CheckInSave.Editing) {
            _remainingStudy.value = RemainingStudyState.Invalid("계획이 바뀌었거나 저장할 변경이 있어요. 다시 검토해 주세요.")
            return false
        }
        _remainingStudy.value = RemainingStudyState.Loading(input)
        val source = remainingSource(input)
        val attempt = startTask(TrackedTask.RemainingStudy, source = source)
        remainingStage(source, AdjustmentStage.Review, StageOutcome.Accepted, attempt)
        viewModelScope.launch {
            val ordinal = input.source.ordinal
            val live = !input.source.isDemo
            if (live && !commit(unresolved(ordinal, null), inFlightAdjustment = ordinal)) {
                pendingWrite = PendingLocalWrite(committedSnapshot)
                _remainingStudy.value = RemainingStudyState.Invalid("이 기기에 저장하지 못해 요청을 보내지 않았어요. 다시 저장한 뒤 새로 검토해 주세요.")
                finishTask(attempt, TaskResult.Failure, TaskReason.LocalStorage)
                return@launch
            }
            val received = withContext(RequestSource(source)) { remainingStudyRepository.replan(input) }
            val outcome = if (received is AdjustmentOutcome.Success) {
                remainingResponseProblem(input, received.response)?.let { AdjustmentOutcome.Failure(ApiError.InvalidResponse(it)) } ?: received
            } else received
            when (outcome) {
                is AdjustmentOutcome.Success -> {
                    updatePlan(ordinal) { it.withAppliedRows(outcome.response).copy(recovery = PlanRecovery.Ready, recoveryScheduleId = null) }
                    if (_adjustment.value.planOrdinal == ordinal) _adjustment.value = AdjustmentSelection(planOrdinal = ordinal)
                    pendingAdjustment = null
                    acceptedManualReview = null
                    val result = RemainingStudyState.Success(input, outcome.response.schedules)
                    _remainingStudy.value = result
                    write(PendingLocalWrite(PlanSnapshot(_plans.value, creationDraft = _committedDraft.value,
                        nextOrdinal = nextOrdinal), remaining = result, attempts = listOfNotNull(attempt)))
                }
                AdjustmentOutcome.DemoNoSlot -> {
                    _remainingStudy.value = RemainingStudyState.Failure(input, noFit = true)
                    finishTask(attempt, NoCapacityOutcome)
                }
                is AdjustmentOutcome.Failure -> {
                    finishTask(attempt, taskOutcome(outcome.error))
                    val recovery = if (live) outcome.error.recoveryAfterMutation(strictServerFailures = true) else PlanRecovery.Ready
                    updatePlan(ordinal) { it.copy(recovery = recovery, recoveryScheduleId = null) }
                    _remainingStudy.value = RemainingStudyState.Failure(input, outcome.error,
                        noFit = outcome.error is ApiError.InvalidInput && outcome.error.message?.startsWith("NOT_ENOUGH_TIME") == true)
                    if (live) commit(_plans.value)
                }
            }
        }
        return true
    }

    /**
     * Sends a move confirmed on the calendar: [scheduleId] of plan [ordinal] to [start], with its
     * duration kept. It goes through the same chosen-time flow as 「시간 직접 옮기기」, so the
     * calendar overlap review, the one-time outside-window question, the server's checks and the
     * save all apply; the outcome is followed in [adjustment]. Returns whether the move was opened.
     */
    internal suspend fun applyCalendarTimeEdits(sources: List<SessionPlan>, edits: List<com.swpp.licenseplanner.domain.CalendarTimeEdit>,
                                               acceptWarnings: Boolean, requireConflictFree: Boolean = false): com.swpp.licenseplanner.domain.CalendarTimeApplyResult {
        fun rejected(message: String, consent: Boolean = false) =
            com.swpp.licenseplanner.domain.CalendarTimeApplyResult(false, message, consent)
        if (busy || generating || !regenerationSaveReady()) return rejected("진행 중인 작업이나 저장을 마친 뒤 다시 확인해 주세요.")
        if (edits.isEmpty()) return com.swpp.licenseplanner.domain.CalendarTimeApplyResult(true)
        if (edits.map { it.ordinal to it.scheduleId }.distinct().size != edits.size) return rejected("중복된 일정 변경이 있어요.")
        val touched = edits.map { it.ordinal }.toSet()
        val originals = sources.filter { it.ordinal in touched }.associateBy { it.ordinal }
        if (touched.any { originals[it] == null || originals[it] != plan(it) }) return rejected("계획이나 기록이 바뀌었어요. 취소하고 다시 조정해 주세요.")
        val candidates = com.swpp.licenseplanner.domain.plansAfterTimeEdits(_plans.value, edits).associateBy { it.ordinal }
        val minute = currentMinute()
        var outside = 0
        var overlaps = 0
        for (edit in edits) {
            val source = originals.getValue(edit.ordinal)
            val row = source.current.schedules.firstOrNull { it.scheduleId == edit.scheduleId && source.isStudy(it.scheduleId) }
                ?: return rejected("학습 일정을 찾을 수 없어요.")
            val entry = com.swpp.licenseplanner.ui.screens.CalendarEntry(source.ordinal, row.scheduleId, row.topic,
                requireNotNull(WireDateTime.parseOrNull(row.startDate)), requireNotNull(WireDateTime.parseOrNull(row.endDate)))
            if (!com.swpp.licenseplanner.ui.screens.canStartCalendarMove(entry, source, minute)) return rejected("지금은 옮길 수 없는 학습 일정이 있어요.")
            val draft = com.swpp.licenseplanner.ui.screens.CalendarMoveDraft(entry, edit.start, true)
            com.swpp.licenseplanner.ui.screens.calendarMoveProblem(draft, candidates.getValue(edit.ordinal), minute)?.let {
                return rejected(it.message)
            }
            if (AvailabilityWire.context(source.original)?.fitsOneWindow(draft.start, draft.end) != true) outside++
            val busyRows = candidates.values.filter { it.ordinal !in calendarHome.hiddenPlans }
                .flatMap { owner -> PlanGrouping.sessions(owner.current.schedules).filter { owner.ordinal != edit.ordinal || it.isExternal } }
            if (busyRows.any { it.start < draft.end && it.end > draft.start }) overlaps++
        }
        if (requireConflictFree && touched.any { ordinal ->
                !StudySessions.keepsSessions(PlanGrouping.sessions(candidates.getValue(ordinal).current.schedules),
                    edits.filter { it.ordinal == ordinal }.map { it.scheduleId }.toSet(),
                    PlanGrouping.sessions(originals.getValue(ordinal).current.schedules), minute)
            }) return rejected("30분보다 짧아지는 학습 구간이 있어요. 이어지는 일정도 함께 조정해 주세요.")
        if (requireConflictFree && overlaps > 0)
            return rejected("선호 시간 밖이거나 다른 일정과 겹치는 변경이 있어요. 다시 계산한 뒤 확인해 주세요.")
        if (!acceptWarnings && (outside > 0 || overlaps > 0)) return rejected(listOfNotNull(
            "선호 시간 밖의 일정 ${outside}개".takeIf { outside > 0 },
            "다른 계획·기존 일정과 겹치는 일정 ${overlaps}개".takeIf { overlaps > 0 }
        ).joinToString("\n") + "\n그래도 이번 시간 조정을 적용할까요?", true)
        val commitOrder = if (requireConflictFree) calendarTimeCommitOrder(_plans.value, edits)
            ?: return rejected("일정들이 서로의 원래 자리를 사용하고 있어요. 하나를 빈 시간으로 조정한 뒤 다시 확인해 주세요.") else touched.toList()
        calendarTimeSaving = true
        try {
            val destinations = edits.map { edit ->
                PlanGrouping.sessions(candidates.getValue(edit.ordinal).current.schedules).single { it.scheduleId == edit.scheduleId }
            }
            val freshPhone = readCalendar(CalendarReadWindow(destinations.minOf { it.start }.toLocalDate(),
                destinations.maxOf { it.end }.toLocalDate().plusDays(1)))
            if (requireConflictFree && freshPhone !is CalendarReadOutcome.Loaded)
                return rejected("휴대폰 일정을 새로 확인하지 못했어요. 캘린더 권한과 연결을 확인하고 다시 계산해 주세요.")
            val phone = (freshPhone as? CalendarReadOutcome.Loaded)?.snapshot?.occurrences.orEmpty()
                .filter { requireConflictFree || !it.allDay }.map { BusyInterval(it.start, it.end) }
            if ((requireConflictFree || !acceptWarnings) && destinations.any { session -> phone.any { it.start < session.end && it.end > session.start } })
                return if (requireConflictFree) rejected("휴대폰 일정이 바뀌어 다시 겹쳐요. 다시 계산한 뒤 확인해 주세요.")
                    else rejected("휴대폰 캘린더 일정과 시간이 겹쳐요. 그래도 이번 시간 조정을 적용할까요?", true)
            val live = originals.values.filterNot { it.isDemo }
            var accepted = 0
            val saveOrder = if (requireConflictFree) commitOrder.mapNotNull(originals::get) else live + originals.values.filter { it.isDemo }
            for (source in saveOrder) {
                if (source.isDemo) {
                    updatePlan(source.ordinal) { it.withAppliedRows(it.current.copy(schedules = candidates.getValue(source.ordinal).current.schedules,
                        scheduleCsv = "", agentSummary = null, allocationExplanation = null)) }
                    accepted++
                    continue
                }
                // Persist a recovery guard only for the request about to be sent. This snapshot also
                // checkpoints earlier successes; a process death must not lock an unsent plan or
                // restore the old rows of a plan whose response has already been accepted.
                if (!commit(_plans.value.map { if (it.ordinal == source.ordinal)
                        it.copy(recovery = PlanRecovery.ReloadRequired, recoveryScheduleId = null) else it })) {
                    // No request was sent for this plan. A retry of local saving must persist the
                    // known current rows, not the speculative guard captured by the failed write.
                    val saved = commit(_plans.value)
                    return com.swpp.licenseplanner.domain.CalendarTimeApplyResult(accepted > 0,
                        (if (accepted > 0) "${accepted}개 계획은 반영됐어요. " else "") +
                            "기기에 저장하지 못해 남은 변경 요청을 보내지 않았어요. " +
                            if (saved) "다시 시도해 주세요." else "먼저 다시 저장해 주세요.")
                }
                val otherBusy = candidates.values.filter { it.ordinal != source.ordinal && it.ordinal !in calendarHome.hiddenPlans }
                    .flatMap { PlanGrouping.sessions(it.current.schedules) }.map { BusyInterval(it.start, it.end) }
                when (val result = planEditRepository.moveSessions(source, edits.filter { it.ordinal == source.ordinal },
                    confirmOutside = acceptWarnings, confirmExternal = acceptWarnings, busy = phone + otherBusy)) {
                    is PlanEditOutcome.Success -> {
                        updatePlan(source.ordinal) { it.withAppliedRows(result.value).copy(recovery = PlanRecovery.Ready, recoveryScheduleId = null) }
                        accepted++
                    }
                    is PlanEditOutcome.Failure -> {
                        // A failed revision GET cannot have moved anything. A revision conflict still
                        // requires a reload because it proves the displayed rows are already stale.
                        val uncertain = result.error == ApiError.PlanConflict || (result.mutationAttempted &&
                            (result.error.requiresReload() || result.error is ApiError.ServerFailure || result.error is ApiError.ServerUnavailable))
                        if (uncertain || result.error == ApiError.PlanNotFound) updatePlan(source.ordinal) {
                            it.copy(recovery = if (result.error == ApiError.PlanNotFound) PlanRecovery.Missing else PlanRecovery.ReloadRequired)
                        }
                        commit(_plans.value)
                        val message = if (!result.mutationAttempted && !uncertain && result.error != ApiError.PlanNotFound)
                            result.error.previewMessage() + "\n이 계획의 일정 이동 요청은 보내지 않았어요."
                            else result.error.adjustmentMessage()
                        return com.swpp.licenseplanner.domain.CalendarTimeApplyResult(accepted > 0 || uncertain,
                            (if (accepted > 0) "${accepted}개 계획은 반영됐어요. " else "") + message, apiError = result.error)
                    }
                }
            }
            val saved = commit(_plans.value)
            return com.swpp.licenseplanner.domain.CalendarTimeApplyResult(true,
                if (saved) null else "조정한 일정이 아직 기기에 저장되지 않았어요. 다시 저장해 주세요.")
        } finally {
            calendarTimeSaving = false
        }
    }

    private val _conflictBatch = MutableStateFlow<ConflictBatchState?>(null)
    val conflictBatch = _conflictBatch.asStateFlow()
    private var conflictBatchId = 0

    fun startConflictBatch(keys: List<Pair<Int, String>>): Boolean {
        if (_conflictBatch.value?.applying == true) return false
        val id = ++conflictBatchId
        val nowAtStart = currentMinute()
        val upcoming = keys.filter { (ordinal, id) -> plan(ordinal)?.current?.schedules?.firstOrNull { it.scheduleId == id }
            ?.endDate?.let(WireDateTime::parseOrNull)?.let { it > nowAtStart } == true }.toSet()
        val state = ConflictBatchState(_plans.value.toList(), calendarHome.hiddenPlans.toSet(), upcoming, loading = true)
        _conflictBatch.value = state
        if (busy || generating || !storageReady) {
            _conflictBatch.value = state.copy(loading = false, error = "진행 중인 작업이나 저장을 마친 뒤 다시 계산해 주세요.")
            return true
        }
        viewModelScope.launch {
            if (id != conflictBatchId) return@launch
            if (state.targets.isEmpty()) {
                _conflictBatch.value = state.copy(loading = false, ready = true)
                return@launch
            }
            val owners = state.sources.filter { it.ordinal in state.targets.map { key -> key.first } }
            val exam = owners.mapNotNull { WireDateTime.parseOrNull(it.original.examDate)?.toLocalDate() }.maxOrNull()
            val first = owners.flatMap { owner -> PlanGrouping.sessions(owner.current.schedules)
                .filter { (owner.ordinal to it.scheduleId) in state.targets } }.minOfOrNull { it.start.toLocalDate() }
            val now = currentMinute()
            if (exam == null || first == null || !exam.plusDays(1).isAfter(minOf(first, now.toLocalDate()))) {
                _conflictBatch.value = state.copy(loading = false, error = "다시 배치할 충돌 일정과 시험일을 확인해 주세요.")
                return@launch
            }
            val phone = readCalendar(CalendarReadWindow(minOf(first, now.toLocalDate()), exam.plusDays(1)))
            if (id != conflictBatchId) return@launch
            if (phone !is CalendarReadOutcome.Loaded) {
                _conflictBatch.value = state.copy(loading = false, needsPermission = phone == CalendarReadOutcome.PermissionMissing,
                    error = "휴대폰 일정을 확인하지 못했어요. 캘린더 권한과 연결을 확인한 뒤 다시 계산해 주세요. 실제 일정은 바뀌지 않았어요.")
                return@launch
            }
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val computation = kotlin.coroutines.coroutineContext
                com.swpp.licenseplanner.domain.ConflictBatchPlanner.propose(state.sources.filter { it.ordinal !in state.hidden },
                    state.targets, phone.snapshot.occurrences, now) { processed, total ->
                    computation.ensureActive()
                    _conflictBatch.update { current -> if (id == conflictBatchId) current?.copy(processed = processed, total = total) else current }
                }
            }
            if (id != conflictBatchId) return@launch
            _conflictBatch.value = if (state.sources != _plans.value || state.hidden != calendarHome.hiddenPlans)
                state.copy(loading = false, error = "계획이나 표시 상태가 바뀌었어요. 다시 계산해 주세요.")
            else state.copy(loading = false, ready = result.error == null, edits = result.edits, error = result.error, related = result.related,
                unresolved = result.unresolved, phone = phone.snapshot.occurrences,
                processed = state.targets.size * (state.targets.size + 1) * 6, total = state.targets.size * (state.targets.size + 1) * 6)
        }
        return true
    }

    fun closeConflictBatch() {
        if (_conflictBatch.value?.applying == true) return
        conflictBatchId++
        _conflictBatch.value = null
    }

    /** Reconcile the proposal against verified rows; never send a mutation during recovery. */
    private fun resumeConflictBatchAfterReload() {
        val state = _conflictBatch.value?.takeIf { it.needsRebuild && !it.applying } ?: return
        val sources = _plans.value.toList()
        // Multiple uncertain plans must each be verified before the proposal becomes editable.
        if (state.edits.any { edit -> sources.firstOrNull { it.ordinal == edit.ordinal }?.recovery != PlanRecovery.Ready }) return
        val rows = sources.flatMap { owner -> owner.current.schedules.map { (owner.ordinal to it.scheduleId) to it } }.toMap()
        // A deleted row needs an explicit new proposal rather than silently losing the user's edit.
        if (state.edits.any { (it.ordinal to it.scheduleId) !in rows }) return
        val remaining = state.edits.filter { edit ->
            WireDateTime.parseOrNull(rows.getValue(edit.ordinal to edit.scheduleId).startDate) != edit.start
        }
        val candidates = plansAfterTimeEdits(sources, remaining).filter { it.ordinal !in calendarHome.hiddenPlans }
        val targets = candidates.flatMap { owner -> PlanGrouping.sessions(owner.current.schedules)
            .filterNot { it.isExternal }.map { owner.ordinal to it.scheduleId } }.toSet()
        _conflictBatch.value = state.copy(sources = sources, hidden = calendarHome.hiddenPlans.toSet(),
            edits = remaining, applied = state.applied + state.edits.size - remaining.size,
            needsRebuild = false, error = null, apiError = null, confirmationMessage = null,
            unresolved = ConflictBatchPlanner.unresolved(candidates, targets, state.phone, currentMinute()),
            completed = false, awaitingCompletion = remaining.isEmpty(),
            recoveryNotice = if (remaining.isEmpty()) "모든 변경이 서버에 반영됐어요. 적용하기를 눌러 완료해 주세요."
                else "최신 계획을 확인했어요. 남은 변경 ${remaining.size}개를 확인해 주세요.")
    }

    /** Only updates the proposal. The final confirm is the only path to the repository. */
    fun stageConflictBatch(ordinal: Int, scheduleId: String, start: LocalDateTime): Boolean {
        val state = _conflictBatch.value ?: return false
        if (!state.ready || state.loading || state.applying || state.needsRebuild || state.completed) return false
        fun reject(message: String): Boolean { _conflictBatch.value = state.copy(error = message); return false }
        if (state.sources != _plans.value || state.hidden != calendarHome.hiddenPlans) return reject("계획이 바뀌었어요. 최신 계획을 확인해 주세요.")
        val owner = state.sources.firstOrNull { it.ordinal == ordinal } ?: return false
        val row = PlanGrouping.sessions(owner.current.schedules).firstOrNull { it.scheduleId == scheduleId && !it.isExternal } ?: return false
        val entry = com.swpp.licenseplanner.ui.screens.CalendarEntry(ordinal, scheduleId, row.topic, row.start, row.end)
        if (!com.swpp.licenseplanner.ui.screens.canStartCalendarMove(entry, owner, currentMinute()))
            return reject("이미 시작한 미기록 일정은 옮길 수 없어요. 해당 일정의 학습 기록을 먼저 확인해 주세요.")
        val candidateEdits = state.edits.filterNot { it.ordinal == ordinal && it.scheduleId == scheduleId } +
            listOfNotNull(CalendarTimeEdit(ordinal, scheduleId, start).takeIf { start != row.start })
        val candidates = plansAfterTimeEdits(state.sources, candidateEdits)
        val draft = com.swpp.licenseplanner.ui.screens.CalendarMoveDraft(entry, start, true)
        com.swpp.licenseplanner.ui.screens.calendarMoveProblem(draft, candidates.single { it.ordinal == ordinal }, currentMinute())?.let {
            if (it != com.swpp.licenseplanner.ui.screens.CalendarMoveProblem.StudyOverlap) return reject(it.message)
        }
        _conflictBatch.value = state.copy(edits = candidateEdits, error = null, apiError = null, recoveryNotice = null,
            unresolved = ConflictBatchPlanner.unresolved(candidates.filter { it.ordinal !in state.hidden },
                candidates.filter { it.ordinal !in state.hidden }.flatMap { plan -> PlanGrouping.sessions(plan.current.schedules)
                    .filterNot { it.isExternal }.map { plan.ordinal to it.scheduleId } }.toSet(), state.phone, currentMinute()))
        return true
    }

    fun dismissConflictBatchConsent() { _conflictBatch.update { it?.copy(confirmationMessage = null) } }

    fun confirmConflictBatch(acceptOutside: Boolean = false) {
        val state = _conflictBatch.value ?: return
        if (!state.canConfirm) return
        if (state.sources != _plans.value || state.hidden != calendarHome.hiddenPlans) {
            _conflictBatch.value = state.copy(needsRebuild = true, error = "계획이나 표시 상태가 바뀌었어요. 다시 계산해 주세요.")
            return
        }
        if (state.edits.isEmpty()) {
            if (!regenerationSaveReady() || busy || generating) return
            _conflictBatch.value = state.copy(completed = true, awaitingCompletion = false)
            return
        }
        _conflictBatch.value = state.copy(applying = true, error = null, apiError = null, confirmationMessage = null, recoveryNotice = null)
        viewModelScope.launch {
            val result = applyCalendarTimeEdits(state.sources, state.edits, acceptOutside, requireConflictFree = true)
            if (!result.applied && state.sources == _plans.value) {
                _conflictBatch.value = state.copy(applying = false, error = result.message, apiError = result.apiError,
                    confirmationMessage = result.message.takeIf { result.needsConsent })
                return@launch
            }
            val remaining = state.edits.filter { edit -> plan(edit.ordinal)?.current?.schedules?.firstOrNull { it.scheduleId == edit.scheduleId }
                ?.startDate?.let(WireDateTime::parseOrNull) != edit.start }
            val applied = state.applied + state.edits.size - remaining.size
            _conflictBatch.value = if (result.applied && result.message == null && remaining.isEmpty()) state.copy(applying = false, completed = true, applied = applied)
                else state.copy(sources = _plans.value.toList(), applying = false, edits = remaining, applied = applied, needsRebuild = true,
                    apiError = result.apiError, error = (result.message ?: "수정 결과를 확인하지 못했어요. 최신 계획을 확인한 뒤 다시 계산해 주세요.") +
                        if (applied > 0) "\n${applied}개 일정은 이미 반영됐어요. 남은 일정은 다시 계산해 주세요." else "\n확인된 변경은 없어요. 최신 계획을 확인해 주세요.")
            noticePending = true
            refreshNoticesWhenIdle()
        }
    }

    fun moveFromCalendar(ordinal: Int, scheduleId: String, start: LocalDateTime): Boolean {
        if (generating || busy || !regenerationSaveReady()) return false
        val plan = plan(ordinal)?.takeIf { it.canAdjust && it.isStudy(scheduleId) } ?: return false
        if (!selectPlan(plan.ordinal)) return false
        selectFailedSession(scheduleId)
        if (_adjustment.value.failedScheduleId != scheduleId || !startManualMove()) return false
        setManualStart(start)
        _adjustment.update { it.copy(manual = it.manual?.copy(origin = ManualMoveOrigin.Calendar)) }
        val auto = autoMove?.let { it.ordinal == ordinal && it.scheduleId == scheduleId && !it.sent } == true
        moveSource = if (auto) TaskSource.CalendarAuto else TaskSource.UserChosen
        if (submitManualMove()) {
            recordAutoReview(ordinal, scheduleId, start)
            return true
        }
        cancelManualMove()
        return false
    }

    /**
     * The earliest free start for 자동 수정하기 on the calendar: inside the plan's study windows when
     * possible, before the exam, avoiding the plan's other rows, the other shown plans' sessions and,
     * when calendar access is already granted, phone events. Nothing is sent or saved; the learner
     * previews the time and applies it through [moveFromCalendar], where the server checks it again.
     */
    suspend fun calendarAutoFix(ordinal: Int, scheduleId: String): CalendarAutoFix {
        val plan = plan(ordinal)?.takeIf { it.canAdjust && it.isStudy(scheduleId) } ?: return CalendarAutoFix.Unavailable
        val original = plan.original
        val availability = AvailabilityWire.context(original) ?: return CalendarAutoFix.Unavailable
        val exam = WireDateTime.parseOrNull(original.examDate) ?: return CalendarAutoFix.Unavailable
        val preparation = WireDateTime.parseOrNull(original.preparationStart) ?: return CalendarAutoFix.Unavailable
        val now = currentMinute()
        // A reported historical session stays on its own date; today's reported sessions may also use future dates.
        val ownDate = plan.checkInFor(scheduleId)?.let {
            PlanGrouping.sessions(plan.current.schedules).firstOrNull { session -> session.scheduleId == scheduleId }?.start?.toLocalDate()
                ?.takeIf { date -> date < now.toLocalDate() }
        }
        val readFrom = ownDate?.let { minOf(now.toLocalDate(), it.minusDays(1)) } ?: now.toLocalDate()
        // Never prompts: without access the phone calendar is simply not considered.
        val phone = (readCalendar(CalendarReadWindow(readFrom, exam.toLocalDate().plusDays(1))) as? CalendarReadOutcome.Loaded)
            ?.snapshot?.occurrences.orEmpty()
        val otherPlans = _plans.value.filter { it.ordinal != ordinal && it.ordinal !in calendarHome.hiddenPlans }
            .flatMap { other -> PlanGrouping.sessions(other.current.schedules) }
            .mapIndexed { index, session -> CalendarOccurrence("plan-session-$index", null, session.start, session.end, false) }
        val suggestions = FreeTime.suggest(availability, plan.current.schedules, scheduleId, phone + otherPlans,
            preparation, exam, now, limit = 7, onlyDate = ownDate)
        val pick = suggestions.firstOrNull { !it.outsideWindows } ?: suggestions.firstOrNull() ?: return CalendarAutoFix.NoTime
        return CalendarAutoFix.Suggested(pick.start, pick.outsideWindows)
    }

    private val _examChange = MutableStateFlow<ExamChangeState?>(null)
    /** The exam-date change in progress, from its preview to the saved result. */
    val examChange: StateFlow<ExamChangeState?> = _examChange.asStateFlow()

    /** What changing [ordinal]'s exam to [date] would do, or why it cannot be done. */
    fun examChangeImpact(ordinal: Int, date: LocalDate): ExamChangeImpact {
        val plan = plan(ordinal) ?: return ExamChangeImpact.Invalid("계획을 찾을 수 없어요.")
        val current = WireDateTime.parseOrNull(plan.original.examDate) ?: return ExamChangeImpact.Invalid("시험일을 읽을 수 없어요.")
        val preparation = WireDateTime.parseOrNull(plan.original.preparationStart)?.toLocalDate()
        val today = currentLocalDateTime().toLocalDate()
        return when {
            !plan.canAdjust -> ExamChangeImpact.Invalid("계획을 다시 불러온 뒤 바꿀 수 있어요.")
            date == current.toLocalDate() -> ExamChangeImpact.Unchanged
            !date.isAfter(today) -> ExamChangeImpact.Invalid("시험일은 내일 이후로 선택해주세요.")
            preparation != null && !date.isAfter(preparation) -> ExamChangeImpact.Invalid("시험일은 준비 시작일 뒤로 선택해주세요.")
            else -> examSplit(plan, date.atTime(current.toLocalTime()))
                ?.let { ExamChangeImpact.Ready(it.sources.size, it.keep.size) }
                ?: ExamChangeImpact.Invalid(UNREADABLE_REPORT)
        }
    }

    /**
     * The study rows ending after [exam], split by their remaining study: those with minutes left are
     * placed again, the others stay where they are. Null when a report or time cannot be read.
     */
    private fun examSplit(plan: SessionPlan, exam: LocalDateTime): ExamSplit? {
        val beyond = PlanGrouping.sessions(plan.current.schedules).filter { !it.isExternal && it.end > exam }
            .map { it.scheduleId }.toSet()
        if (beyond.isEmpty()) return ExamSplit(emptyList(), emptyList())
        val work = runCatching { RemainingStudy.calculate(plan) }.getOrNull() ?: return null
        val rows = work.contributions.filter { it.source.scheduleId in beyond }
        return ExamSplit(rows.filter { it.remainingMinutes > 0 }.map { PlanEditSource(it.source.scheduleId, it.remainingMinutes) },
            rows.filter { it.remainingMinutes <= 0 }.map { it.source.scheduleId })
    }

    /** The sources a remaining-study replan would place again, or null when a report cannot be read. */
    private fun remainingSplit(plan: SessionPlan): ExamSplit? {
        val work = runCatching { RemainingStudy.calculate(plan) }.getOrNull() ?: return null
        return ExamSplit(work.contributions.filter { it.remainingMinutes > 0 }
            .map { PlanEditSource(it.source.scheduleId, it.remainingMinutes) }, emptyList())
    }

    /**
     * Changes [ordinal]'s exam date. With no session ending after the new date it is saved at once;
     * otherwise those sessions are first placed again before it, as an unsaved preview.
     */
    fun startExamChange(ordinal: Int, date: LocalDate): Boolean {
        if (examChangeImpact(ordinal, date) !is ExamChangeImpact.Ready || busy || !storageReady ||
            _examChange.value.let { it is ExamChangeState.Loading || it is ExamChangeState.Saving }) return false
        val plan = plan(ordinal) ?: return false
        val exam = date.atTime(WireDateTime.parseOrNull(plan.original.examDate)!!.toLocalTime())
        val wire = WireDateTime.format(exam)
        val split = examSplit(plan, exam) ?: return false
        startTask(TrackedTask.ExamChange)
        if (split.sources.isEmpty()) {
            saveExamChange(plan, wire, date, null, split.keep)
            return true
        }
        _examChange.value = ExamChangeState.Loading(ordinal, date)
        viewModelScope.launch {
            val now = currentMinute()
            val busyTimes = examChangeBusy(ordinal, now, exam)
            if (plan.isDemo) {
                val proposed = demoExamPreview(plan, wire, split, now, busyTimes)
                if (proposed == null) {
                    finishTask(TrackedTask.ExamChange, TaskResult.ExpectedRejection)
                    _examChange.value = ExamChangeState.Failed(ordinal, date, "새 시험일 전까지 남은 공부를 배치할 시간이 부족해요. 시험일이나 선호 시간을 조정해 주세요.")
                } else {
                    _examChange.value = ExamChangeState.Preview(ordinal, date, proposed,
                        split.sources.map { it.scheduleId }.toSet(), split)
                }
                return@launch
            }
            when (val outcome = planEditRepository.previewExamChange(plan, wire, split.sources, now, busyTimes)) {
                is PlanEditOutcome.Success -> if (plan(ordinal) == plan) {
                    _examChange.value = ExamChangeState.Preview(ordinal, date, outcome.value,
                        split.sources.map { it.scheduleId }.toSet(), split)
                } else {
                    finishTask(TrackedTask.ExamChange, TaskResult.ExpectedRejection, TaskReason.StalePlan)
                    _examChange.value = ExamChangeState.Failed(ordinal, date, "계획이 바뀌었어요. 다시 시도해주세요.")
                }
                is PlanEditOutcome.Failure -> {
                    finishTask(TrackedTask.ExamChange, taskOutcome(outcome.error))
                    _examChange.value = ExamChangeState.Failed(ordinal, date, examChangeMessage(outcome.error))
                }
            }
        }
        return true
    }

    /** What replacing [ordinal]'s weekly study times with [weekly] would do, or why it cannot be done. */
    fun studyTimeImpact(ordinal: Int, weekly: WeekWindows): StudyTimeImpact {
        val current = plan(ordinal)?.let { AvailabilityWire.context(it.original) }
            ?: return StudyTimeImpact.Invalid("공부 시간을 읽을 수 없어요.")
        return studyTimeImpact(ordinal, StudyAvailability(weekly, current.overrides))
    }

    /** Judges the complete edited preference, including week-specific additions and rest. */
    fun studyTimeImpact(ordinal: Int, availability: StudyAvailability): StudyTimeImpact {
        val plan = plan(ordinal) ?: return StudyTimeImpact.Invalid("계획을 찾을 수 없어요.")
        val current = AvailabilityWire.context(plan.original) ?: return StudyTimeImpact.Invalid("공부 시간을 읽을 수 없어요.")
        fun canonical(week: WeekWindows) = week.mapValues { (_, windows) -> windows.sortedWith(compareBy({ it.start }, { it.durationMinutes })) }
            .filterValues { it.isNotEmpty() }
        val next = StudyAvailability(canonical(availability.base), availability.overrides.mapValues { canonical(it.value) })
        return when {
            plan.isDemo -> StudyTimeImpact.Invalid("데모 계획에서는 공부 시간을 바꿀 수 없어요.")
            !plan.canAdjust -> StudyTimeImpact.Invalid("계획을 다시 불러온 뒤 바꿀 수 있어요.")
            !next.hasWindows() -> StudyTimeImpact.Invalid("공부 시간을 한 곳 이상 넣어 주세요.")
            AvailabilityWire.context(AvailabilityWire.week(next.base), AvailabilityWire.overrides(next.overrides)) == null ->
                StudyTimeImpact.Invalid("겹치거나 올바르지 않은 공부 시간이 있어요. 시간을 조정해 주세요.")
            next == current -> StudyTimeImpact.Unchanged
            else -> StudyTimeSplit.sources(plan, next, currentMinute())
                ?.let { StudyTimeImpact.Ready(next, it) } ?: StudyTimeImpact.Invalid(UNREADABLE_REPORT)
        }
    }

    /**
     * Replaces [ordinal]'s study times. With no session
     * that stops fitting they are saved at once; otherwise those sessions are first placed again
     * under the new times, as an unsaved preview.
     */
    fun startStudyTimeChange(ordinal: Int, weekly: WeekWindows): Boolean {
        val current = plan(ordinal)?.let { AvailabilityWire.context(it.original) } ?: return false
        return startStudyTimeChange(ordinal, StudyAvailability(weekly, current.overrides))
    }

    fun startStudyTimeChange(ordinal: Int, availability: StudyAvailability): Boolean {
        val impact = studyTimeImpact(ordinal, availability) as? StudyTimeImpact.Ready ?: return false
        if (busy || !storageReady || _examChange.value.let { it is ExamChangeState.Loading || it is ExamChangeState.Saving }) return false
        val plan = plan(ordinal) ?: return false
        val exam = WireDateTime.parseOrNull(plan.original.examDate) ?: return false
        val date = exam.toLocalDate()
        if (impact.sources.isEmpty()) {
            saveExamChange(plan, null, date, null, emptyList(), impact.availability)
            return true
        }
        _examChange.value = ExamChangeState.Loading(ordinal, date, PlanEditKind.StudyTimes)
        viewModelScope.launch {
            val now = currentMinute()
            val outcome = planEditRepository.previewStudyTimes(plan, impact.sources, now, examChangeBusy(ordinal, now, exam), impact.availability)
            when (outcome) {
                is PlanEditOutcome.Success -> _examChange.value = if (plan(ordinal) == plan) {
                    ExamChangeState.Preview(ordinal, date, outcome.value, impact.sources.map { it.scheduleId }.toSet(),
                        ExamSplit(impact.sources, emptyList()), PlanEditKind.StudyTimes, impact.availability)
                } else {
                    ExamChangeState.Failed(ordinal, date, "계획이 바뀌었어요. 다시 시도해주세요.", PlanEditKind.StudyTimes)
                }
                is PlanEditOutcome.Failure -> {
                    val recovery = when (outcome.error) {
                        ApiError.PlanConflict -> PlanRecovery.ReloadRequired
                        ApiError.PlanNotFound -> PlanRecovery.Missing
                        else -> null
                    }
                    if (recovery != null) {
                        updatePlan(ordinal) { it.copy(recovery = recovery, recoveryScheduleId = null) }
                        commit(_plans.value)
                    }
                    _examChange.value = ExamChangeState.Failed(ordinal, date, examChangeMessage(outcome.error, PlanEditKind.StudyTimes),
                        PlanEditKind.StudyTimes)
                }
            }
        }
        return true
    }

    /** Demo uses the same remaining-work allocator with the new exam and read-only busy times. */
    private fun demoExamPreview(plan: SessionPlan, exam: String, split: ExamSplit, now: LocalDateTime,
        busy: List<com.swpp.licenseplanner.data.BusyInterval>): PlanEditPreview? {
        val ids = split.sources.map { it.scheduleId }.toSet()
        val contributions = RemainingStudy.calculate(plan).contributions.filter { it.source.scheduleId in ids }
        val work = com.swpp.licenseplanner.domain.RemainingWork(contributions, contributions.sumOf { it.remainingMinutes.toLong() })
        val occupied = plan.current.schedules.map { it.scheduleId }.toMutableSet()
        val blockers = busy.mapIndexed { index, interval ->
            var id = "external-demo-exam-$index"
            while (!occupied.add(id)) id += "-"
            ScheduleRow(id, WireDateTime.format(interval.start), WireDateTime.format(interval.end))
        }
        val source = plan.copy(original = plan.original.copy(examDate = exam),
            current = plan.current.copy(schedules = plan.current.schedules + blockers))
        val blockerIds = blockers.map { it.scheduleId }.toSet()
        val rows = RemainingStudy.place(source, work, now.plusMinutes(1), now)?.filterNot { it.scheduleId in blockerIds } ?: return null
        val placements = contributions.map { contribution ->
            val row = rows.single { it.scheduleId == contribution.replacementId }
            com.swpp.licenseplanner.data.PlanEditPlacement(row.scheduleId, contribution.source.scheduleId,
                requireNotNull(WireDateTime.parseOrNull(row.startDate)), requireNotNull(WireDateTime.parseOrNull(row.endDate)), row.topic)
        }
        return PlanEditPreview(plan.hashCode().toString(), exam, now, split.sources, placements, emptyList(), rows, null)
    }

    /** Saves the shown preview; the server refuses it when the plan changed since. */
    fun applyExamChange(): Boolean {
        val preview = _examChange.value as? ExamChangeState.Preview ?: return false
        val plan = plan(preview.ordinal) ?: return false
        if (busy || !storageReady) return false
        if (plan.isDemo && preview.kind == PlanEditKind.Remaining) {
            if (preview.preview.revision != plan.current.hashCode().toString() || remainingSplit(plan) != preview.split) {
                _examChange.value = ExamChangeState.Failed(plan.ordinal, preview.examDate, "계획이 바뀌었어요. 다시 미리 보기 해 주세요.", preview.kind)
                return false
            }
            _examChange.value = ExamChangeState.Saving(plan.ordinal, preview.examDate, preview, preview.kind)
            viewModelScope.launch {
                updatePlan(plan.ordinal) { it.withAppliedRows(it.current.copy(schedules = preview.preview.rows,
                    scheduleCsv = "", agentSummary = null, allocationExplanation = null)) }
                if (!commit(_plans.value)) {
                    finishTask(TrackedTask.RemainingStudy, TaskResult.Failure, TaskReason.LocalStorage)
                    _examChange.value = ExamChangeState.Failed(plan.ordinal, preview.examDate, "이 기기에 저장하지 못했어요. 다시 저장해 주세요.", preview.kind)
                    return@launch
                }
                finishTask(TrackedTask.RemainingStudy, TaskResult.Success)
                _examChange.value = ExamChangeState.Done(plan.ordinal, preview.examDate, preview.preview.placements.size, preview.kind)
            }
            return true
        }
        if (plan.isDemo && preview.preview.revision != plan.hashCode().toString()) {
            finishTask(editTask(preview.kind), TaskResult.ExpectedRejection, TaskReason.StalePlan)
            _examChange.value = ExamChangeState.Failed(plan.ordinal, preview.examDate, "계획이 바뀌었어요. 시험일을 다시 선택해 주세요.")
            return false
        }
        val current = when (preview.kind) {
            PlanEditKind.Remaining -> remainingSplit(plan)
            PlanEditKind.StudyTimes -> preview.availability?.let { StudyTimeSplit.sources(plan, it, preview.preview.replanFrom) }
                ?.let { ExamSplit(it, emptyList()) }
            PlanEditKind.ExamDate -> WireDateTime.parseOrNull(preview.preview.examDate)?.let { examSplit(plan, it) }
        }
        if (current != preview.split) {
            finishEdit(preview.kind, TaskResult.ExpectedRejection, TaskReason.StalePlan)
            _examChange.value = ExamChangeState.Failed(preview.ordinal, preview.examDate,
                "기록이 바뀌어 미리 본 배치를 쓸 수 없어요. " +
                    if (preview.kind == PlanEditKind.ExamDate) "시험일을 다시 선택해 주세요." else "다시 미리 보기 해 주세요.",
                preview.kind)
            return false
        }
        saveExamChange(plan, preview.preview.examDate.takeIf { preview.kind == PlanEditKind.ExamDate },
            preview.examDate, preview, preview.split.keep, preview.availability)
        return true
    }

    fun closeExamChange() {
        val state = _examChange.value
        if (state is ExamChangeState.Loading || state is ExamChangeState.Saving) return
        // Closing an unapplied preview cancels the attempt; Done and Failed already finished it.
        if (state is ExamChangeState.Preview) {
            if (state.kind == PlanEditKind.Remaining) {
                remainingStage(TaskSource.WholePlanReplan, AdjustmentStage.Review, StageOutcome.Dismissed, attempts[TrackedTask.RemainingStudy])
            }
            finishEdit(state.kind, TaskResult.Cancelled)
        }
        _examChange.value = null
    }

    private fun editTask(kind: PlanEditKind) =
        if (kind == PlanEditKind.Remaining) TrackedTask.RemainingStudy else TrackedTask.ExamChange

    /** Finishes the telemetry attempt of an edit; a study-time change has none. */
    private fun finishEdit(kind: PlanEditKind, result: TaskResult, reason: TaskReason? = null) {
        if (kind != PlanEditKind.StudyTimes) finishTask(editTask(kind), result, reason)
    }

    private fun finishEdit(kind: PlanEditKind, outcome: TaskOutcome) = finishEdit(kind, outcome.result, outcome.reason)

    private fun saveExamChange(
        plan: SessionPlan, wire: String?, date: LocalDate, preview: ExamChangeState.Preview?, keep: List<String>,
        availability: StudyAvailability? = null,
    ) {
        val ordinal = plan.ordinal
        val kind = preview?.kind ?: if (availability != null) PlanEditKind.StudyTimes else PlanEditKind.ExamDate
        val changesContext = wire != null || availability != null
        _examChange.value = ExamChangeState.Saving(ordinal, date, preview, kind)
        val replan = kind == PlanEditKind.Remaining
        if (replan) remainingStage(TaskSource.WholePlanReplan, AdjustmentStage.Review, StageOutcome.Accepted, attempts[TrackedTask.RemainingStudy])
        viewModelScope.launch {
            if (plan.isDemo) {
                updatePlan(ordinal) { source ->
                    val updated = preview?.let { source.withAppliedRows(source.current.copy(schedules = it.preview.rows,
                        scheduleCsv = "", agentSummary = null, allocationExplanation = null)) } ?: source
                    updated.copy(original = if (wire == null) updated.original else updated.original.copy(examDate = wire))
                }
                val saved = commit(_plans.value)
                if (saved) finishTask(editTask(kind), TaskResult.Success)
                else finishTask(editTask(kind), TaskResult.Failure, TaskReason.LocalStorage)
                _examChange.value = if (saved) ExamChangeState.Done(ordinal, date, preview?.preview?.placements?.size ?: 0, kind, keep.size)
                    else ExamChangeState.Failed(ordinal, date, "이 기기에 저장하지 못했어요. 다시 저장해 주세요.", kind)
                return@launch
            }
            val inFlight = unresolved(ordinal, null).map {
                if (changesContext && it.ordinal == ordinal) it.copy(uncertainContextEdit = true) else it
            }
            if (!commit(inFlight, inFlightAdjustment = ordinal)) {
                pendingWrite = PendingLocalWrite(committedSnapshot)
                finishEdit(kind, TaskResult.Failure, TaskReason.LocalStorage)
                _examChange.value = ExamChangeState.Failed(ordinal, date, "이 기기에 저장하지 못해 요청을 보내지 않았어요.", kind)
                return@launch
            }
            val now = currentMinute()
            val exam = WireDateTime.parseOrNull(wire ?: plan.original.examDate)!!
            val busyTimes = if (preview == null) emptyList() else examChangeBusy(ordinal, now, exam)
            val applied = when {
                availability != null -> planEditRepository.applyStudyTimes(plan, preview?.preview, busyTimes, availability)
                replan -> withContext(RequestSource(TaskSource.WholePlanReplan)) {
                    planEditRepository.applyExamChange(plan, wire, preview?.preview, keep, busyTimes)
                }
                else -> planEditRepository.applyExamChange(plan, wire, preview?.preview, keep, busyTimes)
            }
            when (val outcome = applied) {
                is PlanEditOutcome.Success -> {
                    updatePlan(ordinal) {
                        it.withAppliedRows(outcome.value).copy(
                            original = when {
                                availability != null -> it.original.withWindows(availability)
                                wire != null -> it.original.copy(examDate = wire)
                                else -> it.original
                            },
                            recovery = PlanRecovery.Ready, recoveryScheduleId = null, uncertainContextEdit = false)
                    }
                    if (_adjustment.value.planOrdinal == ordinal) _adjustment.value = AdjustmentSelection(planOrdinal = ordinal)
                    pendingAdjustment = null
                    acceptedManualReview = null
                    finishEdit(kind, TaskResult.Success)
                    _examChange.value = ExamChangeState.Done(ordinal, date, preview?.preview?.placements?.size ?: 0, kind, keep.size)
                    write(PendingLocalWrite(PlanSnapshot(_plans.value, creationDraft = _committedDraft.value, nextOrdinal = nextOrdinal)))
                }
                is PlanEditOutcome.Failure -> {
                    val error = outcome.error
                    val recovery = error.recoveryAfterMutation(strictServerFailures = true)
                    updatePlan(ordinal) {
                        it.copy(recovery = recovery, recoveryScheduleId = null,
                            uncertainContextEdit = recovery == PlanRecovery.ReloadRequired && (changesContext || it.uncertainContextEdit))
                    }
                    commit(_plans.value)
                    finishEdit(kind, taskOutcome(error))
                    _examChange.value = ExamChangeState.Failed(ordinal, date, examChangeMessage(error, kind), kind)
                }
            }
        }
    }

    /** The remaining study of [ordinal] that a replan would place again, or null when there is none. */
    fun remainingReplanSummary(ordinal: Int): RemainingReplanSummary? {
        val plan = plan(ordinal) ?: return null
        val work = runCatching { RemainingStudy.calculate(plan) }.getOrNull() ?: return null
        val pending = work.contributions.filter { it.remainingMinutes > 0 }
        if (pending.isEmpty()) return null
        val now = currentMinute()
        val unreported = pending.count { contribution ->
            contribution.report == null && (WireDateTime.parseOrNull(contribution.source.endDate)?.let { it <= now } == true)
        }
        return RemainingReplanSummary(pending.size, pending.sumOf { it.remainingMinutes.toLong() }, unreported)
    }

    /**
     * Places every session's remaining study again from now on, as an unsaved preview on the
     * calendar; done sessions stay, and a partly session keeps its report and is replaced by its rest.
     */
    fun startRemainingReplan(ordinal: Int): Boolean {
        if (remainingStudyBlockReason(ordinal) != null || !storageReady ||
            _examChange.value.let { it is ExamChangeState.Loading || it is ExamChangeState.Saving }) return false
        val plan = plan(ordinal) ?: return false
        val exam = WireDateTime.parseOrNull(plan.original.examDate)?.toLocalDate() ?: return false
        val work = runCatching { RemainingStudy.calculate(plan) }.getOrNull() ?: return false
        val pending = work.contributions.filter { it.remainingMinutes > 0 }
        if (pending.isEmpty()) return false
        startTask(TrackedTask.RemainingStudy, source = TaskSource.WholePlanReplan)
        _examChange.value = ExamChangeState.Loading(ordinal, exam, PlanEditKind.Remaining)
        viewModelScope.launch {
            val now = currentMinute()
            val examTime = WireDateTime.parseOrNull(plan.original.examDate)!!
            val sources = pending.map { PlanEditSource(it.source.scheduleId, it.remainingMinutes) }
            if (plan.isDemo) {
                val rows = RemainingStudy.place(plan, work, now.plusMinutes(1), now)
                if (rows == null) {
                    finishTask(TrackedTask.RemainingStudy, TaskResult.ExpectedRejection)
                    _examChange.value = ExamChangeState.Failed(ordinal, exam, "시험일 전까지 남은 공부를 배치할 시간이 부족해요.", PlanEditKind.Remaining)
                } else {
                    val placements = pending.map { contribution ->
                        val row = rows.single { it.scheduleId == contribution.replacementId }
                        com.swpp.licenseplanner.data.PlanEditPlacement(row.scheduleId, contribution.source.scheduleId,
                            requireNotNull(WireDateTime.parseOrNull(row.startDate)), requireNotNull(WireDateTime.parseOrNull(row.endDate)), row.topic)
                    }
                    val preview = PlanEditPreview(plan.current.hashCode().toString(), plan.original.examDate, now.plusMinutes(1),
                        sources, placements, emptyList(), rows, null)
                    _examChange.value = ExamChangeState.Preview(ordinal, exam, preview, sources.map { it.scheduleId }.toSet(),
                        ExamSplit(sources, emptyList()), PlanEditKind.Remaining)
                }
                return@launch
            }
            val previewed = withContext(RequestSource(TaskSource.WholePlanReplan)) {
                planEditRepository.previewExamChange(plan, null, sources, now, examChangeBusy(ordinal, now, examTime))
            }
            when (val outcome = previewed) {
                is PlanEditOutcome.Success -> _examChange.value = if (plan(ordinal) == plan) {
                    ExamChangeState.Preview(ordinal, exam, outcome.value, sources.map { it.scheduleId }.toSet(),
                        ExamSplit(sources, emptyList()), PlanEditKind.Remaining)
                } else {
                    finishTask(TrackedTask.RemainingStudy, TaskResult.ExpectedRejection, TaskReason.StalePlan)
                    ExamChangeState.Failed(ordinal, exam, "계획이 바뀌었어요. 다시 시도해주세요.", PlanEditKind.Remaining)
                }
                is PlanEditOutcome.Failure -> {
                    finishTask(TrackedTask.RemainingStudy, taskOutcome(outcome.error))
                    _examChange.value = ExamChangeState.Failed(ordinal, exam, examChangeMessage(outcome.error), PlanEditKind.Remaining)
                }
            }
        }
        return true
    }

    /** The phone calendar (only when access is already granted) and the other shown plans' sessions. */
    private suspend fun examChangeBusy(ordinal: Int, from: LocalDateTime, until: LocalDateTime): List<BusyInterval> {
        val phone = (readCalendar(CalendarReadWindow(from.toLocalDate(), until.toLocalDate().plusDays(1))) as? CalendarReadOutcome.Loaded)
            ?.snapshot?.occurrences.orEmpty().filter { !it.allDay }.map { BusyInterval(it.start, it.end) }
        val others = _plans.value.filter { it.ordinal != ordinal && it.ordinal !in calendarHome.hiddenPlans }
            .flatMap { PlanGrouping.sessions(it.current.schedules) }.map { BusyInterval(it.start, it.end) }
        return (phone + others).filter { it.end > from && it.start < until && it.end > it.start }.distinct()
    }

    private fun examChangeMessage(error: ApiError, kind: PlanEditKind = PlanEditKind.ExamDate): String = when (error) {
        ApiError.PlanConflict -> "다른 곳에서 계획이 바뀌었어요. 계획을 다시 불러온 뒤 시도해주세요."
        is ApiError.InvalidInput -> when {
            error.message?.startsWith("NOT_ENOUGH_TIME") == true && kind == PlanEditKind.StudyTimes ->
                "새 공부 시간에는 시험일 전까지 옮길 일정이 다 들어가지 않아요. 공부 시간을 더 넣거나 시험일을 바꿔 보세요."
            error.message?.startsWith("NOT_ENOUGH_TIME") == true -> "시험일 전까지 남은 공부를 배치할 시간이 부족해요."
            else -> error.message ?: error.userMessage()
        }
        else -> error.adjustmentMessage().let { message ->
            // These dialogs have no details control, so the original diagnostic goes inline.
            if ("세부 메시지" in message) message.replace(" 세부 메시지를 확인해 주세요.", "") + "\n세부 메시지: " + error.developerMessage()
            else message
        }
    }

    private val _sessionDeletion = MutableStateFlow<PendingSessionDeletion?>(null)
    /** A study session hidden on the calendar whose deletion is sent once its undo time is over. */
    val sessionDeletion: StateFlow<PendingSessionDeletion?> = _sessionDeletion.asStateFlow()
    private var sessionDeletionJob: kotlinx.coroutines.Job? = null

    private val _deletionsSending = MutableStateFlow<List<PendingSessionDeletion>>(emptyList())
    /** Deletions past their undo time: hidden on the calendar, no longer undoable, sent one at a time. */
    val deletionsSending: StateFlow<List<PendingSessionDeletion>> = _deletionsSending.asStateFlow()
    private val deletionSendLock = Mutex()

    private val _sessionEditNotice = MutableStateFlow<String?>(null)
    /** Why the last session addition or deletion was not saved, until it is dismissed. */
    val sessionEditNotice: StateFlow<String?> = _sessionEditNotice.asStateFlow()

    private val _sessionAdd = MutableStateFlow<SessionAddState?>(null)
    val sessionAdd: StateFlow<SessionAddState?> = _sessionAdd.asStateFlow()

    /** Plans that may receive a study session; demo additions are saved locally without a request. */
    fun sessionEditablePlans(): List<SessionPlan> = _plans.value.filter { it.canAdjust }

    /** Keep the delete affordance present through a local progress save, but do not allow deletion yet. */
    fun canOfferSessionDeletion(ordinal: Int, scheduleId: String): Boolean =
        plan(ordinal)?.let { it.canAdjust && it.isStudy(scheduleId) } == true &&
            (storageReady || _storage.value == PlanStorage.Saving) && !busy

    fun canDeleteSession(ordinal: Int, scheduleId: String): Boolean =
        canOfferSessionDeletion(ordinal, scheduleId) && storageReady

    /**
     * Hides the session at once and offers undo for [SESSION_UNDO_MS]; only then is the deletion
     * sent, so undo never needs the server. A second deletion sends the first one right away.
     */
    fun deleteSession(ordinal: Int, scheduleId: String, title: String): Boolean {
        if (!canDeleteSession(ordinal, scheduleId)) return false
        _sessionDeletion.value?.let { flushSessionDeletion(it) }
        val pending = PendingSessionDeletion(ordinal, scheduleId, title)
        _sessionDeletion.value = pending
        _sessionEditNotice.value = null
        sessionDeletionJob = viewModelScope.launch {
            kotlinx.coroutines.delay(SESSION_UNDO_MS)
            flushSessionDeletion(pending)
        }
        return true
    }

    /** Brings back the session whose undo time is not over; a deletion already sent is not undone. */
    fun undoSessionDeletion() {
        sessionDeletionJob?.cancel()
        sessionDeletionJob = null
        _sessionDeletion.value = null
    }

    /**
     * Sends [pending] once no other change of a plan is in flight, so two edits never race on one plan;
     * the session stays hidden meanwhile. A plan that can no longer take the deletion shows it again.
     */
    private fun flushSessionDeletion(pending: PendingSessionDeletion) {
        if (_sessionDeletion.value != pending) return
        sessionDeletionJob?.cancel()
        sessionDeletionJob = null
        _sessionDeletion.value = null
        _deletionsSending.update { it + pending }
        viewModelScope.launch {
            val saved = deletionSendLock.withLock {
                while (planRequestInFlight) kotlinx.coroutines.delay(SESSION_SEND_POLL_MS)
                val plan = plan(pending.ordinal)
                if (plan != null && plan.canAdjust && plan.isStudy(pending.scheduleId)) {
                    if (plan.isDemo) {
                        // Undo only hid the row; after its deadline, save this demo edit locally.
                        updatePlan(pending.ordinal) { current ->
                            current.withAppliedRows(current.current.copy(
                                schedules = current.current.schedules.filterNot { it.scheduleId == pending.scheduleId },
                                scheduleCsv = "", agentSummary = null, allocationExplanation = null), setOf(pending.scheduleId))
                        }
                        if (commit(_plans.value)) SessionEditResult.Saved
                        else SessionEditResult.Failed("이 기기에 저장하지 못했어요. 다시 저장하기를 눌러주세요.")
                    } else sendSessionEdit(pending.ordinal, emptyList(), listOf(pending.scheduleId), false, false)
                } else SessionEditResult.Failed("계획을 다시 불러온 뒤 다시 시도해 주세요.")
            }
            _deletionsSending.update { it - pending }
            if (saved is SessionEditResult.Failed) _sessionEditNotice.value = "‘${pending.title}’ 일정을 삭제하지 못했어요. ${saved.message}"
            else if (saved == SessionEditResult.Saved) calendarHome.complete(CalendarSuccess.SessionDeleted)
        }
    }

    fun dismissSessionEditNotice() { _sessionEditNotice.value = null }

    /** Adds one study session; a refused time asks for consent through [sessionAdd]. */
    fun addSession(draft: SessionDraft, confirmOutside: Boolean = false, confirmOverlap: Boolean = false): Boolean {
        val plan = plan(draft.ordinal)?.takeIf { it.canAdjust } ?: return false
        if (plan.isDemo && draft.followUpSource != null) return false
        if (draft.reminderMinutes != null && draft.reminderMinutes !in com.swpp.licenseplanner.domain.REMINDER_MINUTES) return false
        if (!storageReady || busy || _sessionAdd.value is SessionAddState.Sending || !draft.end.isAfter(draft.start) ||
            draft.topic.isBlank()) return false
        _sessionAdd.value = SessionAddState.Sending(draft)
        viewModelScope.launch {
            val id = "study-${com.swpp.licenseplanner.data.highestReservedStudyId(plan) + 1}"
            val addition = com.swpp.licenseplanner.data.PlanEditPlacement(id, id, draft.start, draft.end, draft.topic.trim())
            val reminder = com.swpp.licenseplanner.domain.NewSessionReminder(draft.ordinal, id, draft.reminderMinutes)
            val result = if (plan.isDemo) addDemoSession(plan, addition, confirmOutside, confirmOverlap, reminder)
                else sendSessionEdit(draft.ordinal, listOf(addition), emptyList(), confirmOutside, confirmOverlap, draft.followUpSource, reminder)
            _sessionAdd.value = when (result) {
                SessionEditResult.Saved -> SessionAddState.Done(draft.ordinal, id, draft.start)
                is SessionEditResult.Consent -> SessionAddState.NeedsConsent(draft,
                    outside = confirmOutside || result.outside, overlap = confirmOverlap || result.overlap, message = result.message)
                is SessionEditResult.Failed -> SessionAddState.Failed(draft, result.message)
            }
        }
        return true
    }

    /** UI-only demo additions never enter the server edit/revision/recovery flow. */
    private suspend fun addDemoSession(plan: SessionPlan, addition: com.swpp.licenseplanner.data.PlanEditPlacement,
        confirmOutside: Boolean, confirmOverlap: Boolean, reminder: com.swpp.licenseplanner.domain.NewSessionReminder): SessionEditResult {
        val row = com.swpp.licenseplanner.data.model.ScheduleRow(addition.scheduleId,
            WireDateTime.format(addition.start), WireDateTime.format(addition.end), addition.topic)
        val checked = com.swpp.licenseplanner.domain.DemoScheduleAdjuster.moveManually(plan.original,
            plan.current.schedules + row, addition.scheduleId, addition.start, currentMinute(), confirmOutside, confirmOverlap)
        when (checked) {
            is com.swpp.licenseplanner.domain.DemoManualAdjustment.Rejected -> return when (checked.reason) {
                ManualMoveRejection.OutsideStudyWindows -> SessionEditResult.Consent(true, false,
                    "설정한 공부 시간 밖이에요. 그래도 이 시간에 추가할까요?")
                ManualMoveRejection.ExternalEventOverlap -> SessionEditResult.Consent(false, true,
                    "다른 일정과 겹쳐요. 그래도 추가할까요?")
                else -> SessionEditResult.Failed(checked.reason.message())
            }
            com.swpp.licenseplanner.domain.DemoManualAdjustment.InvalidTarget ->
                return SessionEditResult.Failed("추가할 일정의 날짜와 시간을 확인해주세요.")
            is com.swpp.licenseplanner.domain.DemoManualAdjustment.Moved -> {
                if (!confirmOverlap && examChangeBusy(plan.ordinal, addition.start, addition.end)
                        .any { it.start < addition.end && addition.start < it.end }) {
                    return SessionEditResult.Consent(false, true, "휴대폰 캘린더나 다른 계획의 일정과 겹쳐요. 그래도 추가할까요?")
                }
                updatePlan(plan.ordinal) { it.withAppliedRows(it.current.copy(schedules = checked.schedules,
                    scheduleCsv = checked.csv, agentSummary = null, allocationExplanation = null)) }
                return if (commit(_plans.value, newSessionReminder = reminder)) SessionEditResult.Saved
                    else SessionEditResult.Failed("이 기기에 저장하지 못했어요. 다시 저장하기를 눌러주세요.")
            }
        }
    }

    /** The remaining minutes of a partly or missed session that a follow-up session would cover. */
    fun followUpMinutes(ordinal: Int, scheduleId: String): Int? {
        val plan = plan(ordinal)?.takeIf { !it.isDemo && it.canAdjust } ?: return null
        val report = plan.checkInFor(scheduleId) ?: return null
        if (report.status == StudyCheckInStatus.Done) return null
        return runCatching { RemainingStudy.calculate(plan, scheduleId) }.getOrNull()
            ?.contributions?.singleOrNull()?.remainingMinutes?.takeIf { it > 0 }
    }

    /**
     * A new session for the rest of [scheduleId]: its topic and remaining minutes at the first free
     * time (study windows first, then any free time), or tomorrow evening when none is found.
     */
    suspend fun followUpDraft(ordinal: Int, scheduleId: String): SessionDraft? {
        val minutes = followUpMinutes(ordinal, scheduleId) ?: return null
        val plan = plan(ordinal) ?: return null
        val topic = PlanGrouping.sessions(plan.current.schedules).firstOrNull { it.scheduleId == scheduleId }?.topic.orEmpty()
        val now = currentMinute()
        val availability = AvailabilityWire.context(plan.original)
        val exam = WireDateTime.parseOrNull(plan.original.examDate)
        val preparation = WireDateTime.parseOrNull(plan.original.preparationStart)
        val pick = if (availability != null && exam != null && preparation != null) {
            val phone = (readCalendar(CalendarReadWindow(now.toLocalDate(), exam.toLocalDate().plusDays(1))) as? CalendarReadOutcome.Loaded)
                ?.snapshot?.occurrences.orEmpty()
            val otherPlans = _plans.value.filter { it.ordinal != ordinal && it.ordinal !in calendarHome.hiddenPlans }
                .flatMap { other -> PlanGrouping.sessions(other.current.schedules) }
                .mapIndexed { index, session -> CalendarOccurrence("plan-session-$index", null, session.start, session.end, false) }
            // The source session stays, so it blocks its own time too.
            val source = PlanGrouping.sessions(plan.current.schedules).filter { it.scheduleId == scheduleId }
                .map { CalendarOccurrence("source", null, it.start, it.end, false) }
            FreeTime.suggest(availability, plan.current.schedules, scheduleId, phone + otherPlans + source, preparation, exam, now,
                limit = 5, remainingMinutes = minutes).let { list -> list.firstOrNull { !it.outsideWindows } ?: list.firstOrNull() }
        } else null
        val start = pick?.start ?: now.toLocalDate().plusDays(1).atTime(19, 0)
        return SessionDraft(ordinal, topic, start, start.plusMinutes(minutes.toLong()), followUpSource = scheduleId)
    }

    fun closeSessionAdd() { if (_sessionAdd.value !is SessionAddState.Sending) _sessionAdd.value = null }

    private suspend fun sendSessionEdit(
        ordinal: Int, additions: List<com.swpp.licenseplanner.data.PlanEditPlacement>, deletions: List<String>,
        confirmOutside: Boolean, confirmOverlap: Boolean, followUpSource: String? = null,
        reminder: com.swpp.licenseplanner.domain.NewSessionReminder? = null,
    ): SessionEditResult {
        val plan = plan(ordinal) ?: return SessionEditResult.Failed("계획을 찾을 수 없어요.")
        val attempt = startTask(TrackedTask.SessionEdit)
        // The links this request depends on are saved with the unresolved snapshot, before sending.
        val staged = stagedFollowUps(ordinal, plan, additions, deletions, followUpSource)
        if (!commit(unresolved(ordinal, null).map {
                if (it.ordinal == ordinal) it.copy(followUps = it.followUps + staged) else it
            }, inFlightAdjustment = ordinal)) {
            pendingWrite = PendingLocalWrite(committedSnapshot)
            finishTask(attempt, TaskResult.Failure, TaskReason.LocalStorage)
            return SessionEditResult.Failed("이 기기에 저장하지 못해 요청을 보내지 않았어요.")
        }
        updatePlan(ordinal) { it.copy(followUps = it.followUps + staged) }
        val now = currentMinute()
        val until = WireDateTime.parseOrNull(plan.original.examDate) ?: now.plusDays(1)
        val busyTimes = if (additions.isEmpty()) emptyList() else examChangeBusy(ordinal, now, until)
        return when (val outcome = planEditRepository.editSessions(plan, additions, deletions, confirmOutside, confirmOverlap, busyTimes)) {
            is PlanEditOutcome.Success -> {
                updatePlan(ordinal) { it.withAppliedRows(outcome.value, deletions.toSet()).copy(recovery = PlanRecovery.Ready, recoveryScheduleId = null) }
                if (_adjustment.value.planOrdinal == ordinal) _adjustment.value = AdjustmentSelection(planOrdinal = ordinal)
                pendingAdjustment = null
                acceptedManualReview = null
                write(PendingLocalWrite(PlanSnapshot(_plans.value, creationDraft = _committedDraft.value, nextOrdinal = nextOrdinal,
                    newSessionReminder = reminder)))
                finishTask(attempt, TaskResult.Success)
                SessionEditResult.Saved
            }
            is PlanEditOutcome.Failure -> {
                val error = outcome.error
                val reason = (error as? ApiError.ManualMoveRejected)?.reason
                finishTask(attempt, taskOutcome(error))
                val recovery = error.recoveryAfterMutation(strictServerFailures = true)
                updatePlan(ordinal) {
                    // A definitive answer means the request changed nothing, so its pending links go back.
                    val links = if (recovery == PlanRecovery.Ready) it.followUps.mapNotNull { (follower, link) ->
                        when (link.pending) {
                            FollowUpPending.ADD -> if (follower in staged) null else follower to link
                            FollowUpPending.DELETE -> follower to if (follower in staged) link.copy(pending = FollowUpPending.NONE) else link
                            FollowUpPending.NONE -> follower to link
                        }
                    }.toMap() else it.followUps
                    it.copy(recovery = recovery, recoveryScheduleId = null, followUps = links)
                }
                commit(_plans.value)
                when (reason) {
                    ManualMoveRejection.OutsideStudyWindows -> SessionEditResult.Consent(outside = true, overlap = false,
                        message = "설정한 공부 시간 밖이에요. 그래도 이 시간에 추가할까요?")
                    ManualMoveRejection.ExternalEventOverlap -> SessionEditResult.Consent(outside = false, overlap = true,
                        message = "휴대폰 캘린더나 다른 계획의 일정과 겹쳐요. 그래도 추가할까요?")
                    ManualMoveRejection.StudySessionOverlap -> SessionEditResult.Failed("이 계획의 다른 학습 일정과 겹쳐요.")
                    ManualMoveRejection.InPast -> SessionEditResult.Failed("이미 지난 시간에는 추가할 수 없어요.")
                    ManualMoveRejection.BeforePreparationStart -> SessionEditResult.Failed("준비 시작일보다 이른 시간이에요.")
                    ManualMoveRejection.ExamBoundExceeded -> SessionEditResult.Failed("시험일 뒤로 넘어가는 시간이에요.")
                    ManualMoveRejection.ShortenedSessionsChanged -> SessionEditResult.Failed(ManualMoveRejection.ShortenedSessionsChanged.message())
                    null -> SessionEditResult.Failed(examChangeMessage(error))
                }
            }
        }
    }

    /**
     * The follow-up links that a session edit records before it is sent: a pending addition that
     * hands over the smaller of the added minutes and the source's unfinished minutes (none when
     * nothing is left or the source is gone), and a pending deletion for each deleted follow-up row.
     */
    private fun stagedFollowUps(
        ordinal: Int, plan: SessionPlan, additions: List<com.swpp.licenseplanner.data.PlanEditPlacement>, deletions: List<String>,
        followUpSource: String?,
    ): Map<String, FollowUpLink> {
        val staged = mutableMapOf<String, FollowUpLink>()
        deletions.forEach { id -> plan.followUps[id]?.let { staged[id] = it.copy(pending = FollowUpPending.DELETE) } }
        val addition = additions.singleOrNull()
        if (followUpSource != null && addition != null && plan.isStudy(followUpSource)) {
            val added = java.time.Duration.between(addition.start, addition.end).toMinutes().coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            val minutes = minOf(added, followUpMinutes(ordinal, followUpSource) ?: 0)
            if (minutes > 0) staged[addition.scheduleId] = FollowUpLink(followUpSource, minutes, FollowUpPending.ADD)
        }
        return staged
    }

    /** Opens a chosen-time move for the selected study row. Nothing is sent until [submitManualMove]. */
    fun startManualMove(): Boolean {
        if (generating || busy || !regenerationSaveReady()) return false
        val plan = selectedPlan()?.takeIf { it.canAdjust } ?: return false
        _adjustment.value.failedScheduleId?.takeIf { plan.isStudy(it) } ?: return false
        _adjustment.update { it.copy(state = AdjustmentState.Idle, manual = ManualDraft()) }
        pendingAdjustment = null
        acceptedManualReview = null
        moveSource = TaskSource.UserChosen
        return true
    }

    /** Chooses the destination start; any earlier outside-window confirmation no longer applies. */
    fun setManualStart(start: LocalDateTime) {
        if (busy) return
        val draft = _adjustment.value.manual ?: return
        if (draft.newStart == start) return
        _adjustment.update { it.copy(state = AdjustmentState.Idle, manual = ManualDraft(start)) }
        pendingAdjustment = null
        acceptedManualReview = null
    }

    /** Discards the draft without sending anything. */
    fun cancelManualMove() {
        if (busy) return
        if (_adjustment.value.manual?.shortened?.isNotEmpty() == true) return declineShortenedMove()
        _adjustment.update { it.copy(state = AdjustmentState.Idle, manual = null) }
    }

    /**
     * Stops waiting for the sent live manual move and closes its draft. The server may already have
     * applied it, so the plan requires a reload with the moved row as its target, and the response
     * is ignored whenever it arrives. Nothing is sent again. Does nothing unless [manualMoveSending].
     */
    fun stopWaitingForManualMove() {
        if (!_manualMoveSending.value) return
        val (ordinal, input) = pendingAdjustment ?: return
        adjustmentRequest++
        adjustmentJob?.cancel()
        adjustmentJob = null
        finishTask(TrackedTask.AdjustManual, TaskResult.Cancelled)
        finishTask(TrackedTask.AdjustAuto, TaskResult.Cancelled)
        _manualMoveSending.value = false
        pendingAdjustment = null
        acceptedManualReview = null
        updatePlan(ordinal) { it.copy(recovery = PlanRecovery.ReloadRequired, recoveryScheduleId = input.scheduleId) }
        _adjustment.update { it.copy(state = AdjustmentState.Idle, manual = null) }
        val collection = _plans.value
        viewModelScope.launch { commit(collection) }
    }

    /**
     * Declines the one-time window exception and returns to editing with the chosen time kept.
     * Nothing is sent; sending the same time again is checked by the server from the start.
     */
    fun reviseManualMove() {
        if (busy || !_adjustment.value.canConfirmOutsideAvailability) return
        _adjustment.update { it.copy(state = AdjustmentState.Idle) }
        pendingAdjustment = null
    }

    /**
     * Sends the reviewed destination once. Returns whether a request was sent. A destination the
     * server refused is not sent again; choosing another time makes it sendable.
     */
    fun submitManualMove(): Boolean =
        if (_adjustment.value.manual?.shortened?.isNotEmpty() == true) confirmShortenedMove()
        else (!_adjustment.value.manualRejected || (_adjustment.value.state as? AdjustmentState.Failure)?.error ==
            ApiError.ManualMoveRejected(ManualMoveRejection.ExternalEventOverlap)) && sendManual(confirmOutsideAvailability = false)

    /**
     * After an outside-study-windows refusal of this exact destination, sends it again with the
     * one-time exception. Bounds and overlaps are still checked by the server.
     */
    fun confirmOutsideAvailability(): Boolean =
        _adjustment.value.canConfirmOutsideAvailability && sendManual(confirmOutsideAvailability = true)

    private fun sendManual(confirmOutsideAvailability: Boolean): Boolean {
        if (generating || busy || !regenerationSaveReady()) return false
        val draft = _adjustment.value.manual
        val start = draft?.newStart ?: return false
        val origin = draft.origin
        val plan = selectedPlan()?.takeIf { it.canAdjust } ?: return false
        val target = _adjustment.value.failedScheduleId?.takeIf { plan.isStudy(it) } ?: return false
        val row = plan.current.schedules.single { it.scheduleId == target }
        val oldStart = WireDateTime.parseOrNull(row.startDate) ?: return false
        val oldEnd = WireDateTime.parseOrNull(row.endDate) ?: return false
        val end = start.plus(java.time.Duration.between(oldStart, oldEnd))
        val targets = CalendarConflicts.sessions(listOf(row.copy(startDate = WireDateTime.format(start), endDate = WireDateTime.format(end))))
        val retained = plan.current.schedules.filter { it.scheduleId.startsWith("external-") &&
            targets.single().interval.overlaps(WireDateTime.parseOrNull(it.startDate) ?: end,
                WireDateTime.parseOrNull(it.endDate) ?: start) }
        val previous = acceptedManualReview?.takeIf { it.source == plan && it.scheduleId == target && it.start == start && it.origin == origin }
        _adjustment.update { it.copy(manual = ManualDraft(start, confirmOutsideAvailability, origin)) }
        _manualReview.value = ManualConflictReview(
            nextConflictId++, plan, target, start, CalendarReadWindow(start.toLocalDate(), end.toLocalDate().plusDays(1)),
            targets, retained, outcome = previous?.outcome, conflicts = previous?.conflicts ?: CalendarConflictResult(emptyList()),
            externalConsent = previous?.externalConsent == true, outsideConsent = confirmOutsideAvailability,
            unchecked = previous?.unchecked == true, origin = origin,
        )
        return true
    }

    fun manualPermissionPrompted() {
        _manualReview.update { if (it?.phase == ConflictPhase.RequestingPermission) it.copy(phase = ConflictPhase.AwaitingPermission) else it }
    }

    fun onManualPermission(granted: Boolean, id: Int? = _manualReview.value?.id) {
        val review = _manualReview.value?.takeIf { it.id == id &&
            it.phase in setOf(ConflictPhase.RequestingPermission, ConflictPhase.AwaitingPermission) } ?: return
        if (granted) readManual(review, final = review.outcome != null)
        else _manualReview.value = review.copy(phase = ConflictPhase.Unchecked, outcome = CalendarReadOutcome.PermissionMissing,
            externalConsent = false, unchecked = false)
    }

    fun cancelManualReview() {
        val review = _manualReview.value ?: return
        _manualReview.value = null
        acceptedManualReview = null
        if (review.origin == ManualMoveOrigin.Calendar) dismissAutoMove()
        // A move started on the calendar has no adjustment screen to return to, so it ends here.
        val draft = if (review.origin == ManualMoveOrigin.Calendar) null else ManualDraft(review.start, origin = review.origin)
        _adjustment.update { it.copy(state = AdjustmentState.Idle, manual = draft) }
        refreshNoticesWhenIdle()
    }

    fun retryManualRead() {
        _manualReview.update { if (it?.phase == ConflictPhase.Unchecked) it.copy(phase = ConflictPhase.RequestingPermission) else it }
    }

    fun continueManualUnchecked(): Boolean {
        val review = _manualReview.value?.takeIf { it.phase == ConflictPhase.Unchecked } ?: return false
        val updated = review.copy(unchecked = true)
        if (review.retained.isNotEmpty()) _manualReview.value = updated.copy(phase = ConflictPhase.Review)
        else readManual(updated, final = true)
        return true
    }

    fun confirmManualExternalOverlap(): Boolean {
        val review = _manualReview.value?.takeIf { it.phase == ConflictPhase.Review } ?: return false
        readManual(review.copy(externalConsent = true), final = true)
        return true
    }

    private fun manualSourceCurrent(review: ManualConflictReview): Boolean =
        selectedPlan() == review.source && _adjustment.value.failedScheduleId == review.scheduleId &&
            _adjustment.value.manual?.newStart == review.start && regenerationSaveReady()

    private fun readManual(review: ManualConflictReview, final: Boolean) {
        if (!manualSourceCurrent(review)) return cancelManualReview()
        _manualReview.value = review.copy(phase = ConflictPhase.Reading)
        viewModelScope.launch {
            val outcome = if (review.outcome == CalendarReadOutcome.PermissionMissing && review.unchecked)
                CalendarReadOutcome.PermissionMissing else readCalendar(review.window)
            if (_manualReview.value?.id != review.id || !manualSourceCurrent(review)) return@launch
            val snapshot = (outcome as? CalendarReadOutcome.Loaded)?.snapshot
            val conflicts = CalendarConflicts.compare(review.targets, snapshot?.occurrences.orEmpty())
            val changed = final && (outcome != review.outcome || conflicts != review.conflicts)
            val updated = review.copy(outcome = outcome, conflicts = conflicts,
                phase = if (snapshot == null && !review.unchecked) ConflictPhase.Unchecked else ConflictPhase.Review,
                externalConsent = review.externalConsent && !changed,
                unchecked = review.unchecked && !changed)
            _manualReview.value = updated
            // A changed read clears consent above, so it stops below only when something overlaps.
            if (snapshot == null && !updated.unchecked) return@launch
            val overlap = conflicts.matches.isNotEmpty() || review.retained.isNotEmpty()
            if (overlap && !updated.externalConsent) return@launch
            if (!final) { readManual(updated, final = true); return@launch }
            if (updated.origin == ManualMoveOrigin.Calendar) {
                val minute = currentMinute()
                val problem = calendarMoveFinalProblem(review.source, review.scheduleId, review.start, minute)
                if (problem == null && review.source.scheduleCsvFile != null && review.start < minute) {
                    val shortened = shortenedByMove(review.source, review.scheduleId, review.start, minute)
                    if (shortened.isNotEmpty()) {
                        _manualReview.value = null
                        acceptedManualReview = null
                        pendingAdjustment = null
                        awaitingShortened = updated
                        _adjustment.update {
                            it.copy(state = AdjustmentState.Idle,
                                manual = ManualDraft(review.start, updated.outsideConsent, updated.origin, shortened = shortened))
                        }
                        return@launch
                    }
                }
                if (problem != null) {
                    _manualReview.value = null
                    acceptedManualReview = null
                    pendingAdjustment = null
                    _adjustment.update {
                        it.copy(state = AdjustmentState.Idle,
                            manual = ManualDraft(review.start, updated.outsideConsent, updated.origin, problem.message))
                    }
                    return@launch
                }
            }
            acceptedManualReview = updated
            _manualReview.value = null
            _adjustment.update { it.copy(manual = ManualDraft(review.start, updated.outsideConsent, updated.origin)) }
            sendAdjustment(review.source.ordinal, AdjustmentInput(review.source.original, review.source.scheduleCsvFile,
                review.source.current.schedules, review.scheduleId, ManualMove(review.start, updated.outsideConsent, updated.externalConsent)),
                updated.origin)
        }
    }

    /**
     * Sends the selected plan's identity, failed row, current rows and original windows; a second
     * call while loading does nothing. After a demo no-slot result the same selection would give the
     * same result, so nothing is sent until another session is chosen. Returns whether a request was sent.
     */
    fun submitAdjustment(): Boolean {
        if (generating || busy || !storageReady || _adjustment.value.state == AdjustmentState.DemoNoSlot) return false
        val plan = selectedPlan()?.takeIf { it.canAdjust } ?: return false
        val target = _adjustment.value.failedScheduleId?.takeIf { plan.isStudy(it) } ?: return false
        sendAdjustment(plan.ordinal, AdjustmentInput(plan.original, plan.scheduleCsvFile, plan.current.schedules, target))
        return true
    }

    /**
     * Resends the identical snapshot after a confirmed failure; the plan and selection are untouched.
     * Does nothing for a plan that needs a reload or is missing.
     */
    fun retryAdjustment() {
        if (_adjustment.value.state !is AdjustmentState.Failure || generating || busy || !storageReady) return
        if (_adjustment.value.manualRejected) return
        val (ordinal, input) = pendingAdjustment ?: return
        if (plan(ordinal)?.recovery != PlanRecovery.Ready) return
        if (input.manualMove != null) {
            sendManual(input.manualMove.confirmOutsideAvailability)
            return
        }
        sendAdjustment(ordinal, input)
    }

    /**
     * Reads the selected plan's latest saved rows when it needs a reload; a second call while
     * reading does nothing. Never resends the adjustment. Returns whether a request was sent.
     * [fromAdjustment] is false for a reload started elsewhere, which leaves no 불러왔어요 for the
     * adjustment screen to show later.
     */
    fun reloadPlan(fromAdjustment: Boolean = true): Boolean {
        _freeTimeSearch.value = null
        if (generating || busy || !storageReady) return false
        val plan = selectedPlan()?.takeIf { it.recovery == PlanRecovery.ReloadRequired } ?: return false
        val ordinal = plan.ordinal
        val reloadingBatchId = conflictBatchId
        _adjustment.update { it.copy(state = AdjustmentState.Reloading) }
        viewModelScope.launch {
            when (val outcome = adjustmentRepository.reload(plan.scheduleCsvFile)) {
                is ReloadOutcome.Loaded -> {
                    // The list has no CSV text or summary for these rows, so the old ones are dropped.
                    val storedContext = outcome.availabilitySnapshot?.let { AvailabilityWire.context(it) }
                    if (storedContext == null && plan.uncertainContextEdit) {
                        // Without the stored date and times the outcome of the earlier edit cannot be told.
                        _adjustment.update {
                            it.copy(state = AdjustmentState.ReloadFailure(ApiError.InvalidInput(
                                "저장된 시험일과 공부 시간을 확인할 수 없어요. 새 계획을 만들어 주세요.")))
                        }
                        return@launch
                    }
                    updatePlan(ordinal) {
                        val reloaded = it.withAppliedRows(it.current.copy(schedules = outcome.schedules, scheduleCsv = "", agentSummary = null, allocationExplanation = null)).copy(
                            recovery = PlanRecovery.Ready,
                            recoveryScheduleId = null,
                            uncertainContextEdit = false,
                        )
                        if (storedContext == null || outcome.examDate == null) reloaded
                        else reloaded.copy(original = reloaded.original.withWindows(storedContext).copy(examDate = outcome.examDate))
                    }
                    pendingAdjustment = null
                    _adjustment.update {
                        it.copy(failedScheduleId = null, state = if (fromAdjustment) AdjustmentState.Reloaded else AdjustmentState.Idle)
                    }
                    if (commit(_plans.value) && reloadingBatchId == conflictBatchId) resumeConflictBatchAfterReload()
                }
                ReloadOutcome.Missing -> {
                    updatePlan(ordinal) { it.copy(recovery = PlanRecovery.Missing, recoveryScheduleId = null) }
                    _adjustment.update { it.copy(state = AdjustmentState.Idle) }
                    commit(_plans.value)
                }
                is ReloadOutcome.Failure -> _adjustment.update { it.copy(state = AdjustmentState.ReloadFailure(outcome.error)) }
            }
        }
        return true
    }

    /**
     * Whether study row [scheduleId] of plan [ordinal] may be reported: it already has a report,
     * or its scheduled start date is on or before the current date (by date, not time of day).
     * External and unknown rows are false. The current date is read on every call.
     */
    fun canReport(ordinal: Int, scheduleId: String): Boolean {
        val plan = plan(ordinal)?.takeIf { it.isStudy(scheduleId) } ?: return false
        if (plan.checkInFor(scheduleId) != null) return true
        val session = PlanGrouping.sessions(plan.current.schedules).firstOrNull { it.scheduleId == scheduleId } ?: return false
        return !session.start.toLocalDate().isAfter(currentDate())
    }

    /**
     * Opens the report editor for study row [scheduleId] of plan [ordinal], prefilled with its saved
     * report or with no status for an unreported row. External rows, unknown rows, rows that
     * [canReport] refuses (an unreported session on a later date) and plans that are being changed
     * or not yet saved are refused. Opening writes nothing and leaves the adjustment selection and
     * recovery state alone; a plan awaiting reload or missing may still be reported.
     */
    fun startCheckIn(ordinal: Int, scheduleId: String): Boolean {
        if (generating || busy || !storageReady || _checkIn.value?.save == CheckInSave.Saving) return false
        if (!canReport(ordinal, scheduleId)) return false
        val plan = plan(ordinal) ?: return false
        if (PlanGrouping.sessions(plan.current.schedules).none { it.scheduleId == scheduleId }) return false
        val committed = plan.checkInFor(scheduleId)
        val percent = committed?.percent ?: 0
        _checkIn.value = CheckInEditor(
            planOrdinal = ordinal,
            scheduleId = scheduleId,
            committed = committed,
            status = committed?.status,
            percent = percent,
            percentText = percent.toString(),
        )
        return true
    }

    /**
     * Chooses the status being edited: done is 100, missed is 0, and partly keeps a shown 1 to 99
     * or becomes 50.
     */
    fun chooseCheckInStatus(status: StudyCheckInStatus) = _checkIn.update { editor ->
        if (editor == null || editor.save != CheckInSave.Editing) return@update editor
        val percent = StudyCheckIn.onStatus(status, editor.percent)
        editor.copy(status = status, percent = percent, percentText = percent.toString(), error = null)
    }

    /**
     * Applies a bar value from 0 to 100. It selects the status of that value even when the value is
     * unchanged, so input at 0 records missed.
     */
    fun setCheckInPercent(percent: Int) = _checkIn.update { editor ->
        if (editor == null || editor.save != CheckInSave.Editing) return@update editor
        val value = percent.coerceIn(0, 100)
        editor.copy(status = StudyCheckIn.statusFor(value), percent = value, percentText = value.toString(), error = null)
    }

    /** Selects the status of the percent the editor already shows, for a bar tap that moves nothing. */
    fun confirmCheckInPercent() {
        _checkIn.value?.let { setCheckInPercent(it.percent) }
    }

    /**
     * Replaces the typed percent. A valid whole percent moves the bar and selects its status; any
     * other text keeps the earlier percent and status and is reported only when saving.
     */
    fun setCheckInPercentText(text: String) = _checkIn.update { editor ->
        if (editor == null || editor.save != CheckInSave.Editing) return@update editor
        val value = StudyCheckIn.parsePercent(text)
        if (value == null) editor.copy(percentText = text, error = null)
        else editor.copy(status = StudyCheckIn.statusFor(value), percent = value, percentText = text, error = null)
    }

    /**
     * Saves the edited report once, replacing only this plan's report for that row, through the
     * whole-collection save. Invalid input shows its error and keeps the saved report; a row that
     * left the plan, a second tap and any running plan change are refused. Nothing is sent to a
     * server. On failure the edit stays shown as unsaved and [retrySave] saves it locally.
     * Returns whether a save started.
     */
    fun saveCheckIn(): Boolean {
        val editor = _checkIn.value?.takeIf { it.save == CheckInSave.Editing } ?: return false
        if (generating || busy || !storageReady) return false
        if (editor.status == null) {
            _checkIn.value = editor.copy(error = CheckInInputError.StatusRequired)
            return false
        }
        val report = editor.candidate ?: run {
            _checkIn.value = editor.copy(error = CheckInInputError.InvalidPercent)
            return false
        }
        val updated = plan(editor.planOrdinal)?.withCheckIn(editor.scheduleId, report) ?: return false
        updatePlan(editor.planOrdinal) { updated }
        _checkIn.value = editor.copy(save = CheckInSave.Saving, error = null)
        val candidate = _plans.value
        val participant = _checkIn.value
        _storage.value = PlanStorage.Saving
        val attempt = startTask(TrackedTask.StudyCheckIn)
        viewModelScope.launch { commit(candidate, checkIn = participant, attempt = attempt, completion = CalendarSuccess.ProgressSaved) }
        return true
    }

    /**
     * Records [percent] for one study row from 오늘의 일정, with the status that percent implies, through
     * the same whole-collection save as the report editor. Refused while anything else is editing.
     */
    fun quickCheckIn(ordinal: Int, scheduleId: String, percent: Int): Boolean {
        return quickCheckIns(mapOf((ordinal to scheduleId) to percent))
    }

    /** Saves all edits from today's popup in one collection write; validation precedes mutation. */
    fun quickCheckIns(edits: Map<Pair<Int, String>, Int>): Boolean {
        if (generating || busy || !storageReady || _checkIn.value != null) return false
        if (edits.keys.any { (ordinal, id) -> !canReport(ordinal, id) }) return false
        var candidate = _plans.value
        for ((key, percent) in edits) {
            val (ordinal, id) = key
            val value = percent.coerceIn(0, 100)
            val report = StudyCheckIn(StudyCheckIn.statusFor(value), value)
            val source = candidate.firstOrNull { it.ordinal == ordinal } ?: return false
            val updated = source.withCheckIn(id, report) ?: return false
            candidate = candidate.map { if (it.ordinal == ordinal) updated else it }
        }
        if (candidate == _plans.value) return true
        _plans.value = candidate
        _storage.value = PlanStorage.Saving
        val attempt = startTask(TrackedTask.StudyCheckIn)
        viewModelScope.launch { commit(candidate, attempt = attempt, completion = CalendarSuccess.ProgressSaved) }
        return true
    }

    /** The popup stays open until its single write has completed, including very fast writes. */
    suspend fun confirmTodayCheckIns(edits: Map<Pair<Int, String>, Int>): Boolean {
        if (!quickCheckIns(edits)) return false
        return _storage.first { it != PlanStorage.Saving } == PlanStorage.Ready
    }

    /**
     * Closes the editor. Before saving this discards the edit and writes nothing; after a save
     * (confirmed or failed) the shown collection stays as it is. Refused while saving.
     */
    fun closeCheckIn() = _checkIn.update { if (it?.save == CheckInSave.Saving) it else null }

    private fun checkInFollowUp(source: SessionPlan, editor: CheckInEditor): RemainingContribution? {
        if (!source.canAdjust || AvailabilityWire.context(source.original)?.let(FreeTime::band) == null ||
            WireDateTime.parseOrNull(source.original.preparationStart) == null ||
            WireDateTime.parseOrNull(source.original.examDate) == null) return null
        return runCatching { RemainingStudy.calculate(source, editor.scheduleId) }.getOrNull()
            ?.contributions?.singleOrNull()?.takeIf { it.report != null && it.remainingMinutes > 0 }
    }

    fun startCheckInFollowUp(): Boolean {
        val editor = _checkIn.value?.takeIf { it.save == CheckInSave.Saved } ?: return false
        val contribution = editor.followUp ?: return false
        if (remainingStudyBlockReason(editor.planOrdinal) != null) return false
        val source = plan(editor.planOrdinal) ?: return false
        if (checkInFollowUp(source, editor) != contribution) return false
        val input = RemainingStudyInput(source, RemainingWork(listOf(contribution), contribution.remainingMinutes.toLong()),
            currentMinute().withSecond(0).withNano(0).plusMinutes(1), followUpScheduleId = editor.scheduleId)
        _remainingStudy.value = RemainingStudyState.CalendarSearch(nextConflictId++, input)
        _checkIn.value = null
        return true
    }

    /**
     * Opens a calendar export of plan [ordinal]'s current study rows, captured now. Refused unless the
     * plan has study rows, is saved, needs no reload and nothing else runs. Writes nothing; while the
     * flow is open the plan is held against generation, adjustment, reload and plan switching.
     */
    fun startCalendarExport(ordinal: Int): Boolean {
        val plan = plan(ordinal) ?: return false
        if (deleting || currentExportBlock(plan) != null) return false
        val events = CalendarExport.events(plan.current.schedules, plan.ordinal, plan.isDemo, plan.original.certificationId)
        val phase = if (events == null) CalendarExportPhase.InvalidRows else CalendarExportPhase.RequestingPermission
        _calendarExport.value = CalendarExportState(nextExportId++, ExportSource(plan.ordinal, plan.isDemo, events.orEmpty(), plan), phase)
        if (events != null) startTask(TrackedTask.CalendarExport)
        return true
    }

    /** Marks the system permission prompt as shown; true only once per request, so it is never shown twice. */
    fun calendarPermissionPrompted(): Boolean {
        val state = _calendarExport.value?.takeIf { it.phase == CalendarExportPhase.RequestingPermission } ?: return false
        _calendarExport.value = state.copy(phase = CalendarExportPhase.AwaitingPermission)
        return true
    }

    /** Access granted leads to the calendar list, never to a write; denial ends the flow without a write. */
    fun onCalendarPermission(granted: Boolean) {
        val state = _calendarExport.value ?: return
        if (state.phase != CalendarExportPhase.RequestingPermission && state.phase != CalendarExportPhase.AwaitingPermission) return
        if (!granted) {
            _calendarExport.value = state.copy(phase = CalendarExportPhase.PermissionDenied)
            return
        }
        _calendarExport.value = state.copy(phase = CalendarExportPhase.LoadingCalendars)
        viewModelScope.launch {
            val phase = when (val outcome = calendarExportRepository.calendars()) {
                is CalendarListOutcome.Loaded ->
                    if (outcome.calendars.isEmpty()) CalendarExportPhase.NoCalendars else CalendarExportPhase.Choosing(outcome.calendars)
                CalendarListOutcome.PermissionMissing -> CalendarExportPhase.PermissionDenied
                CalendarListOutcome.Unavailable -> CalendarExportPhase.CalendarsUnavailable
            }
            _calendarExport.update { if (it?.id == state.id && it.phase == CalendarExportPhase.LoadingCalendars) it.copy(phase = phase) else it }
        }
    }

    fun chooseCalendar(destination: CalendarDestination) = _calendarExport.update { state ->
        val phase = state?.phase as? CalendarExportPhase.Choosing
        if (phase == null || destination !in phase.calendars) state else state.copy(phase = phase.copy(selected = destination))
    }

    /** Reads all current study dates before the copy confirmation. */
    fun reviewCalendarExport() {
        val export = _calendarExport.value ?: return
        val choosing = export.phase as? CalendarExportPhase.Choosing ?: return
        val destination = choosing.selected ?: return
        val confirmation = CalendarExportPhase.Confirming(choosing.calendars, destination)
        val review = exportReview(export, confirmation) ?: return
        _calendarExport.value = export.copy(phase = CalendarExportPhase.Checking)
        readConflict(review, final = false)
    }

    private fun exportReview(export: CalendarExportState, confirmation: CalendarExportPhase.Confirming): CalendarConflictState? {
        val source = export.source.capturedPlan ?: return null
        val targets = CalendarConflicts.sessions(source.current.schedules)
        val start = targets.minOfOrNull { it.interval.start.toLocalDate() } ?: return null
        val end = targets.maxOf { it.interval.end.toLocalDate() }.plusDays(1)
        return CalendarConflictState(
            nextConflictId++, ConflictKind.Export, source.original, CalendarReadWindow(start, end), targets,
            ConflictPhase.Reading, source = source, outcome = export.checked,
            exportConfirmation = confirmation, exportId = export.id,
        )
    }

    fun chooseAnotherCalendar() = _calendarExport.update { state ->
        val phase = state?.phase as? CalendarExportPhase.Confirming ?: return@update state
        state.copy(phase = CalendarExportPhase.Choosing(phase.calendars, phase.destination))
    }

    /**
     * Writes the captured events to the confirmed calendar, once: the flow leaves confirmation before
     * the write starts, so a second call sends nothing. If the plan changed or may no longer be
     * exported, nothing is written. Returns whether the write started.
     */
    fun confirmCalendarExport(): Boolean {
        val state = _calendarExport.value ?: return false
        val destination = (state.phase as? CalendarExportPhase.Confirming)?.destination ?: return false
        val source = state.source
        val plan = plan(source.planOrdinal)
        val eligible = plan != null && currentExportBlock(plan, ownExport = state.id) == null &&
            CalendarExport.events(plan.current.schedules, plan.ordinal, plan.isDemo, plan.original.certificationId) == source.events
        if (!eligible) {
            val outcome = CalendarWriteOutcome.NotStarted(ExportNotStarted.PlanUnavailable)
            _calendarExport.value = state.copy(phase = CalendarExportPhase.Finished(destination, outcome))
            finishTask(TrackedTask.CalendarExport, TaskResult.Failure, TaskReason.StalePlan)
            return false
        }
        val confirmation = state.phase
        val review = exportReview(state, confirmation) ?: return false
        _calendarExport.value = state.copy(phase = CalendarExportPhase.Checking)
        readConflict(review, final = true, unchecked = state.unchecked)
        return true
    }

    private fun writeCalendarExport(review: CalendarConflictState) {
        val export = _calendarExport.value?.takeIf { it.id == review.exportId } ?: return
        val source = plan(export.source.planOrdinal) ?: return
        val destination = review.exportConfirmation?.destination ?: return
        if (source != export.source.capturedPlan ||
            exportBlockOf(source, _storage.value, _generation.value, _adjustment.value, export, _calendarRead.value, export.id) != null) return
        if (review.outcome == CalendarReadOutcome.PermissionMissing) return
        _calendarConflict.value = null
        _calendarExport.value = export.copy(phase = CalendarExportPhase.Writing(destination))
        viewModelScope.launch {
            val outcome = calendarExportRepository.export(destination, export.source.events)
            _calendarExport.update { if (it?.id == export.id) it.copy(phase = CalendarExportPhase.Finished(destination, outcome)) else it }
            if (outcome is CalendarWriteOutcome.Complete) finishTask(TrackedTask.CalendarExport, TaskResult.Success)
            else finishTask(TrackedTask.CalendarExport, TaskResult.Failure, TaskReason.CalendarUnavailable)
        }
    }

    /** Cancels or dismisses the flow and releases its plan; refused while writing. */
    fun closeCalendarExport() {
        if (_calendarExport.value?.phase is CalendarExportPhase.Writing || _calendarConflict.value?.phase in setOf(ConflictPhase.Generating, ConflictPhase.Saving)) return
        val finished = _calendarExport.value?.phase as? CalendarExportPhase.Finished
        if (finished?.outcome is CalendarWriteOutcome.Complete) calendarHome.complete(CalendarSuccess.CalendarExported)
        if (_calendarConflict.value?.kind == ConflictKind.Export) _calendarConflict.value = null
        when (_calendarExport.value?.phase) {
            CalendarExportPhase.PermissionDenied, CalendarExportPhase.CalendarsUnavailable, CalendarExportPhase.NoCalendars ->
                finishTask(TrackedTask.CalendarExport, TaskResult.Failure, TaskReason.CalendarUnavailable)
            else -> finishTask(TrackedTask.CalendarExport, TaskResult.Cancelled)
        }
        _calendarExport.value = null
    }

    /** [plan]'s export block from the current state; [ownExport] is a confirming flow, which does not block itself. */
    private fun currentExportBlock(plan: SessionPlan, ownExport: Int? = null): ExportBlock? =
        exportBlockOf(plan, _storage.value, _generation.value, _adjustment.value, _calendarExport.value, _calendarRead.value, ownExport, _calendarConflict.value != null || _remainingStudy.value.holdsSource ||
            _manualReview.value != null || _freeTimeSearch.value != null || noticeReading || _noticePermission.value != null)

    private fun selectedPlan(): SessionPlan? = _adjustment.value.planOrdinal?.let(::plan)

    private fun plan(ordinal: Int): SessionPlan? = _plans.value.firstOrNull { it.ordinal == ordinal }

    fun planDeletionBlockReason(ordinal: Int): String? = when {
        !storageReady && !(_storage.value == PlanStorage.SaveFailure && pendingWrite?.deletionOrdinal == ordinal) ->
            when (_storage.value) {
                PlanStorage.Loading -> "저장된 계획을 불러오는 중이에요."
                PlanStorage.LoadFailure -> "저장된 계획을 불러오지 못했어요."
                PlanStorage.Saving -> "기기에 저장하는 중이에요."
                else -> "먼저 이 기기에 저장해 주세요. 저장하지 못한 변경이 있어요."
            }
        busy || generating || noticeReading || _noticePermission.value != null ||
            _adjustment.value.manual != null || _checkIn.value != null || _draftDecision.value != null ->
            "이 계획에서 진행 중인 작업이 끝나면 삭제할 수 있어요."
        else -> null
    }

    fun deletePlan(ordinal: Int): Boolean {
        val source = plan(ordinal) ?: return false
        if (planDeletionBlockReason(ordinal) != null) return false
        _planDeletion.value = PlanDeletion(ordinal, PlanDeletionStatus.Deleting)
        viewModelScope.launch {
            val identity = source.scheduleCsvFile?.takeUnless { source.isDemo }
            when (val outcome = identity?.let { adjustmentRepository.delete(it) } ?: DeleteOutcome.Gone) {
                DeleteOutcome.Gone -> {
                    val candidate = committedSnapshot.copy(plans = committedSnapshot.plans.filterNot { it.ordinal == ordinal })
                    write(PendingLocalWrite(candidate, deletionOrdinal = ordinal))
                }
                is DeleteOutcome.Rejected -> _planDeletion.value = PlanDeletion(ordinal,
                    PlanDeletionStatus.Failed("계획을 삭제하지 못했어요.", outcome.error.userMessage()))
                DeleteOutcome.Uncertain -> _planDeletion.value = PlanDeletion(ordinal, PlanDeletionStatus.Failed(
                    "서버에서 삭제됐는지 확인하지 못했어요.", "계획은 그대로예요. 다시 시도해 주세요."))
            }
            refreshNoticesWhenIdle()
        }
        return true
    }

    /** Renames a plan on this device; 1 to [SessionPlan.MAX_NAME_LENGTH] characters, blank restores 계획 N. */
    fun renamePlan(ordinal: Int, name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.length > SessionPlan.MAX_NAME_LENGTH || !storageReady || busy || generating) return false
        val plan = plan(ordinal) ?: return false
        val value = trimmed.takeIf { it.isNotEmpty() && it != "계획 $ordinal" }
        if (plan.name == value) return true
        updatePlan(ordinal) { it.copy(name = value) }
        val candidate = _plans.value
        _storage.value = PlanStorage.Saving
        viewModelScope.launch { commit(candidate, completion = CalendarSuccess.PlanUpdated) }
        return true
    }

    private val _pendingPlanDeletion = MutableStateFlow<Int?>(null)
    /** A plan hidden everywhere whose deletion is sent once its undo time is over. */
    val pendingPlanDeletion: StateFlow<Int?> = _pendingPlanDeletion.asStateFlow()
    private var planDeletionJob: kotlinx.coroutines.Job? = null

    /**
     * Hides the plan at once with [SESSION_UNDO_MS] of undo; only then does [deletePlan] delete it
     * from the server and this device, so undo needs no request. A second one sends the first now.
     */
    fun deletePlanWithUndo(ordinal: Int): Boolean {
        if (plan(ordinal) == null || planDeletionBlockReason(ordinal) != null) return false
        _pendingPlanDeletion.value?.let { flushPlanDeletion(it) }
        _pendingPlanDeletion.value = ordinal
        planDeletionJob = viewModelScope.launch {
            kotlinx.coroutines.delay(SESSION_UNDO_MS)
            planDeletionJob = null
            flushPlanDeletion(ordinal)
        }
        return true
    }

    fun undoPlanDeletion() {
        planDeletionJob?.cancel()
        planDeletionJob = null
        _pendingPlanDeletion.value = null
    }

    private fun flushPlanDeletion(ordinal: Int) {
        if (_pendingPlanDeletion.value != ordinal) return
        planDeletionJob?.cancel()
        planDeletionJob = null
        _pendingPlanDeletion.value = null
        if (!deletePlan(ordinal)) {
            showPlanDeletionNotice(ordinal, "계획을 삭제하지 못했어요. " + (planDeletionBlockReason(ordinal) ?: "다시 시도해 주세요."))
            return
        }
        // The plan stays hidden while it is being deleted; a failure shows it again with the reason.
        viewModelScope.launch {
            val settled = _planDeletion.first { it?.ordinal != ordinal || it.status != PlanDeletionStatus.Deleting }
            val failed = settled?.takeIf { it.ordinal == ordinal }?.status as? PlanDeletionStatus.Failed
            if (failed != null) showPlanDeletionNotice(ordinal, "${failed.title} ${failed.body}")
            else if (settled?.ordinal == ordinal && settled.status == PlanDeletionStatus.Deleted) {
                dismissDeletionNotice()
                calendarHome.complete(CalendarSuccess.PlanDeleted)
            }
        }
    }

    /** The notice about a failed deletion of one plan, so it can be cleared once that plan is gone. */
    private var planDeletionNotice: Pair<Int, String>? = null

    private fun showPlanDeletionNotice(ordinal: Int, text: String) {
        planDeletionNotice = ordinal to text
        _sessionEditNotice.value = text
    }

    private fun clearPlanDeletionNotice(ordinal: Int) {
        val (noticed, text) = planDeletionNotice ?: return
        if (noticed != ordinal) return
        planDeletionNotice = null
        if (_sessionEditNotice.value == text) _sessionEditNotice.value = null
    }

    fun dismissDeletionNotice() {
        if (_planDeletion.value?.status == PlanDeletionStatus.Deleted) _planDeletion.value = null
    }

    private fun settleDeletion(ordinal: Int, saved: Boolean) {
        if (!saved) {
            val serverGone = plan(ordinal)?.let { !it.isDemo && it.scheduleCsvFile != null } == true
            _planDeletion.value = PlanDeletion(ordinal, PlanDeletionStatus.Failed(
                if (serverGone) "서버에서는 삭제했지만 이 기기에서 지우지 못했어요." else "이 기기에서 계획을 지우지 못했어요.",
                "다시 시도해 주세요."))
            return
        }
        _plans.value = committedSnapshot.plans
        clearPlanDeletionNotice(ordinal)
        calendarHome.retainPlans(committedSnapshot.plans.mapTo(mutableSetOf()) { it.ordinal })
        _notices.update { it - ordinal }
        if (_generatedPlan.value == ordinal) _generatedPlan.value = null
        if (_adjustment.value.planOrdinal == ordinal) {
            _adjustment.value = AdjustmentSelection()
            pendingAdjustment = null
        }
        if (_keepFeedback.value?.ordinal == ordinal) _keepFeedback.value = null
        val remainingOrdinal = when (val remaining = _remainingStudy.value) {
            is RemainingStudyState.Success -> remaining.input.source.ordinal
            is RemainingStudyState.Failure -> remaining.input.source.ordinal
            else -> null
        }
        if (remainingOrdinal == ordinal) _remainingStudy.value = null
        _planDeletion.value = PlanDeletion(ordinal, PlanDeletionStatus.Deleted)
    }

    /** Only confirmed results and verified reloads adopt rows; previews retain their reports. */
    private fun SessionPlan.withAppliedRows(response: StudyPlanResponse, deleted: Set<String> = emptySet()): SessionPlan =
        withMovedRows(response, currentMinute().toLocalDate(), deleted)

    /**
     * Changes only the entry [ordinal]; every other plan stays as it is. A legacy minutes report whose
     * row the change shows again becomes a percent report in the same update.
     */
    private fun updatePlan(ordinal: Int, transform: (SessionPlan) -> SessionPlan) =
        _plans.update { plans -> plans.map { if (it.ordinal == ordinal) transform(it).withRestoredLegacyReports() else it } }

    /**
     * A live request is sent only after a snapshot that treats it as unresolved has been saved,
     * so a process that ends before the result is saved restores a reload requirement, never a
     * resend. If that save fails nothing is sent, and the selection waits for a new submission.
     */
    private fun sendAdjustment(ordinal: Int, planned: AdjustmentInput, origin: ManualMoveOrigin = ManualMoveOrigin.MoveScreen) {
        val request = ++adjustmentRequest
        pendingAdjustment = ordinal to planned
        _adjustment.update { it.copy(state = AdjustmentState.Loading) }
        adjustmentJob = viewModelScope.launch {
            val live = planned.scheduleCsvFile != null
            if (live && !commit(unresolved(ordinal, planned.scheduleId), inFlightAdjustment = ordinal)) {
                pendingWrite = PendingLocalWrite(committedSnapshot)
                pendingAdjustment = null
                acceptedManualReview = null
                // Nothing was sent; a chosen time keeps its draft but must be confirmed again if needed.
                _adjustment.update { it.copy(state = AdjustmentState.Idle, manual = it.manual?.copy(confirmOutsideAvailability = false)) }
                return@launch
            }
            // The last check and the route come from one minute read right before the request.
            val input = if (origin == ManualMoveOrigin.Calendar && planned.manualMove != null) {
                chooseMoveRoute(ordinal, planned, planned.manualMove, live) ?: return@launch
            } else planned
            pendingAdjustment = ordinal to input
            _manualMoveSending.value = live && input.manualMove != null
            val source = when {
                input.manualMove == null -> TaskSource.LegacyAuto
                else -> moveSource
            }
            val journey = autoMove?.takeIf { input.manualMove != null && !it.sent && it.attempt.isOpen &&
                it.ordinal == ordinal && it.scheduleId == input.scheduleId }
            journey?.sent = true
            val attempt = journey?.attempt ?: startTask(
                if (source == TaskSource.UserChosen) TrackedTask.AdjustManual else TrackedTask.AdjustAuto, source = source)
            // Every request the move needs, such as the reload and the batch, carries the one origin.
            val outcome = withContext(RequestSource(source)) {
                if (live && input.manualMove?.route == MoveRoute.Batch) moveInBatch(ordinal, input, input.manualMove)
                else adjustmentRepository.adjust(input)
            }
            // The learner stopped waiting; the plan already requires a reload, so nothing here applies.
            if (request != adjustmentRequest) return@launch
            _manualMoveSending.value = false
            when (outcome) {
                is AdjustmentOutcome.Success -> {
                    // Replace only the captured plan; keep its ordinal, identity and creation request.
                    updatePlan(ordinal) { it.withAppliedRows(outcome.response.copy(scheduleCsvFile = it.current.scheduleCsvFile)) }
                    if (_keepFeedback.value?.let { it.ordinal == ordinal && it.scheduleId == input.scheduleId } == true) {
                        _keepFeedback.value = null
                    }
                    val review = acceptedManualReview?.takeIf { input.manualMove != null && it.source.ordinal == ordinal &&
                        it.scheduleId == input.scheduleId && it.start == input.manualMove.newStart }
                    val keep = review?.takeIf { it.externalConsent && it.conflicts.matches.isNotEmpty() }?.let {
                        updatePlan(ordinal) { source -> CalendarConflicts.acknowledge(source, it.conflicts) }
                        KeepFeedback(nextConflictId++, ordinal, input.scheduleId).also { feedback -> _keepFeedback.value = feedback }
                    }
                    acceptedManualReview = null
                    pendingAdjustment = null
                    val updatedSessions = PlanGrouping.sessions(outcome.response.schedules)
                    val removedSessions = PlanGrouping.sessions(input.schedules).filterNot { it.isExternal }.mapNotNull { old ->
                        val oldRow = input.schedules.firstOrNull { it.scheduleId == old.scheduleId } ?: return@mapNotNull null
                        val wasRemoved = outcome.response.schedules.none { row ->
                            row.scheduleId == old.scheduleId &&
                                row.startDate == oldRow.startDate &&
                                row.endDate == oldRow.endDate
                        }
                        if (!wasRemoved) return@mapNotNull null
                        val destination = updatedSessions.singleOrNull { it.scheduleId == old.scheduleId && it != old }
                        RemovedStudySchedule(old, destination)
                    }
                    val success = AdjustmentState.Success(input.scheduleId, sessionMove(input, outcome.response.schedules), removedSessions = removedSessions)
                    _adjustment.update { it.copy(failedScheduleId = null, state = success, manual = null) }
                    commit(_plans.value, move = _adjustment.value, keep = keep, attempt = attempt)
                }
                AdjustmentOutcome.DemoNoSlot -> {
                    _adjustment.update { it.copy(state = AdjustmentState.DemoNoSlot) }
                    finishTask(attempt, NoCapacityOutcome)
                }
                is AdjustmentOutcome.Failure -> {
                    finishTask(attempt, taskOutcome(outcome.error))
                    val recovery = recoveryAfter(outcome.error, input)
                    if (outcome.error != ApiError.ManualMoveRejected(ManualMoveRejection.OutsideStudyWindows)) acceptedManualReview = null
                    if (recovery != PlanRecovery.Ready) {
                        pendingAdjustment = null
                        // The failed session is kept with the gate so returning to this plan shows it again.
                        val target = input.scheduleId.takeIf { recovery == PlanRecovery.ReloadRequired }
                        updatePlan(ordinal) { it.copy(recovery = recovery, recoveryScheduleId = target) }
                    }
                    // An uncertain or gone plan needs a fresh reviewed choice after reload, never a replay.
                    _adjustment.update {
                        it.copy(state = AdjustmentState.Failure(outcome.error), manual = it.manual.takeIf { recovery == PlanRecovery.Ready })
                    }
                    // Replaces the unresolved snapshot with the confirmed state.
                    if (live) commit(_plans.value)
                }
            }
        }
    }

    /**
     * Runs the last check of a calendar move at the current minute and fixes the route from that same
     * minute: a start before it is saved as one batch move, any other start by the manual request.
     * A refused move sends nothing; the saved in-flight record and reload marker are replaced by the
     * confirmed plan, the request state is cleared and the draft is kept with the reason. Returns the
     * input to send, or null when refused.
     */
    private suspend fun chooseMoveRoute(ordinal: Int, input: AdjustmentInput, move: ManualMove, live: Boolean): AdjustmentInput? {
        val minute = currentMinute()
        val plan = plan(ordinal)
        val problem = plan?.let { calendarMoveFinalProblem(it, input.scheduleId, move.newStart, minute) }
        // Only a batch move on a server plan has a list to confirm; the manual route sends none.
        val batch = problem == null && move.newStart < minute
        val shortened = if (batch && live && plan != null) shortenedByMove(plan, input.scheduleId, move.newStart, minute) else emptyList()
        if (problem == null && (shortened.isEmpty() || shortened == move.confirmShortened)) {
            val route = if (batch) MoveRoute.Batch else MoveRoute.Manual
            return input.copy(manualMove = move.copy(route = route, confirmShortened = shortened))
        }
        // The blocks differ from the confirmed ones: nothing is sent, and the question is asked again.
        awaitingShortened = acceptedManualReview?.takeIf { shortened.isNotEmpty() }
        pendingAdjustment = null
        acceptedManualReview = null
        _manualMoveSending.value = false
        _adjustment.update {
            it.copy(state = AdjustmentState.Idle,
                manual = ManualDraft(move.newStart, move.confirmOutsideAvailability, ManualMoveOrigin.Calendar,
                    problem?.message, shortened.takeIf { problem == null }.orEmpty()))
        }
        if (live) commit(_plans.value)
        return null
    }

    /** The future study sessions that moving [scheduleId] to [start] would leave under 30 minutes, as the server lists them. */
    private fun shortenedByMove(plan: SessionPlan, scheduleId: String, start: LocalDateTime, now: LocalDateTime): List<ShortenedSession> {
        val rows = plan.current.schedules
        val row = rows.firstOrNull { it.scheduleId == scheduleId } ?: return emptyList()
        val oldStart = WireDateTime.parseOrNull(row.startDate) ?: return emptyList()
        val oldEnd = WireDateTime.parseOrNull(row.endDate) ?: return emptyList()
        val end = start.plus(java.time.Duration.between(oldStart, oldEnd))
        val moved = rows.map {
            if (it.scheduleId == scheduleId) it.copy(startDate = WireDateTime.format(start), endDate = WireDateTime.format(end)) else it
        }
        return StudySessions.shortened(PlanGrouping.sessions(moved), PlanGrouping.sessions(rows), now).map {
            ShortenedSession(WireDateTime.format(it.start), WireDateTime.format(it.end),
                java.time.Duration.between(it.start, it.end).toMinutes().toInt())
        }
    }

    /**
     * Sends the move whose shortened sessions the learner just accepted, with exactly the listed
     * ones. The list is computed again right before the request; if it changed, nothing is sent
     * and the question is asked again. Returns whether a request was started.
     */
    fun confirmShortenedMove(): Boolean {
        val shortened = _adjustment.value.manual?.shortened?.takeIf { it.isNotEmpty() } ?: return false
        val review = awaitingShortened ?: return false
        if (generating || busy || !manualSourceCurrent(review)) return false
        awaitingShortened = null
        acceptedManualReview = review
        _adjustment.update { it.copy(manual = ManualDraft(review.start, review.outsideConsent, review.origin)) }
        sendAdjustment(review.source.ordinal, AdjustmentInput(review.source.original, review.source.scheduleCsvFile,
            review.source.current.schedules, review.scheduleId,
            ManualMove(review.start, review.outsideConsent, review.externalConsent, confirmShortened = shortened)), review.origin)
        return true
    }

    /** Leaves the move unsent and unsaved; the chosen time stays so it can be confirmed again. */
    fun declineShortenedMove() {
        val draft = _adjustment.value.manual?.takeIf { it.shortened.isNotEmpty() } ?: return
        awaitingShortened = null
        acceptedManualReview = null
        _adjustment.update { it.copy(state = AdjustmentState.Idle, manual = draft.copy(shortened = emptyList())) }
    }

    /** Saves a live move as one revisioned batch move and reports it as the manual route does. */
    private suspend fun moveInBatch(ordinal: Int, input: AdjustmentInput, move: ManualMove): AdjustmentOutcome {
        val plan = plan(ordinal) ?: return AdjustmentOutcome.Failure(ApiError.InvalidInput(null))
        return when (val outcome = planEditRepository.moveSession(plan, input.scheduleId, move.newStart,
            move.confirmOutsideAvailability, move.confirmExternalOverlap, move.confirmShortened)) {
            is PlanEditOutcome.Success -> AdjustmentOutcome.Success(outcome.value)
            is PlanEditOutcome.Failure -> AdjustmentOutcome.Failure(outcome.error)
        }
    }

    /** The collection as it must be restored if [ordinal]'s request may have changed the server. */
    private fun unresolved(ordinal: Int, scheduleId: String?): List<SessionPlan> = _plans.value.map {
        if (it.ordinal == ordinal) it.copy(recovery = PlanRecovery.ReloadRequired, recoveryScheduleId = scheduleId) else it
    }

    /** Reads the saved collection again after a failed restore; local storage only. */
    fun retryLoad() {
        if (_storage.value != PlanStorage.LoadFailure) return
        _storage.value = PlanStorage.Loading
        viewModelScope.launch { restore() }
    }

    /**
     * Saves the shown collection again after a failed save; never repeats a request. After a failed
     * draft save or discard it writes that same snapshot again and continues it once.
     */
    fun retrySave() {
        if (_storage.value != PlanStorage.SaveFailure) return
        val pending = pendingWrite ?: return
        pending.deletionOrdinal?.let {
            deletePlan(it)
            return
        }
        _storage.value = PlanStorage.Saving
        val retry = if (pending.recoversResult) {
            pending.copy(attempts = listOfNotNull(startTask(TrackedTask.LocalSaveRecovery, TaskContext.LocalRetry)))
                .also { pendingWrite = it }
        } else pending
        settleParticipants(retry, saved = null)
        retry.replacementId?.let { id ->
            _calendarConflict.update { if (it?.id == id) it.copy(phase = ConflictPhase.Saving) else it }
        }
        viewModelScope.launch { performWrite(retry) }
    }

    /**
     * Whether leaving creation for home needs the save, discard or stay decision: any input beyond
     * a fresh creation's defaults does. Untouched defaults leave directly.
     */
    fun creationExitNeedsDecision(): Boolean = _form.value.hasInputBeyondDefaults(today)

    /** Copying inputs does not edit the source plan, require its server identity or require a recent generation. */
    fun inputEditBlockReason(ordinal: Int): String? = when {
        plan(ordinal) == null -> "계획을 찾을 수 없어요."
        !canDecideDraft() || _examChange.value.let { it is ExamChangeState.Loading || it is ExamChangeState.Saving } ->
            "진행 중인 작업을 마치고 저장한 뒤 사용할 수 있어요."
        com.swpp.licenseplanner.data.savedPlanInputs(plan(ordinal)!!.original) == null -> "저장된 입력을 읽을 수 없어요."
        else -> null
    }

    /** Restore this saved plan's inputs into a separate creation, without writing plans or records. */
    fun startInputEdit(ordinal: Int): Boolean {
        if (inputEditBlockReason(ordinal) != null) return false
        val restored = com.swpp.licenseplanner.data.savedPlanInputs(plan(ordinal)!!.original) ?: return false
        abandonTask(TrackedTask.Assessment)
        abandonTask(TrackedTask.Availability)
        clearCreationResults()
        _form.value = restored
        _questionLoad.value = if (restored.questions.isEmpty()) QuestionLoadState.Idle else QuestionLoadState.Loaded
        _questionIndex.value = 0
        checkpointQuestion = 0
        _creationStep.value = when {
            restored.level == null -> CreationStep.LEVEL
            !restored.allAnswered -> CreationStep.QUESTIONS
            restored.datesError != null || restored.examDate?.isAfter(currentDate()) != true -> CreationStep.DATES
            else -> CreationStep.AVAILABILITY
        }
        _availabilityWeek.value = restored.studyWeeks.firstOrNull { it >= StudyAvailability.mondayOf(currentDate()) }
            ?: restored.studyWeeks.lastOrNull()
        _calendarRead.value = if (restored.busySchedules.isEmpty()) CalendarReadState.Idle
            else CalendarReadState.Loaded(restored.busySchedules.size, 0, 0)
        _inputEditSource.value = ordinal
        _restoredInputAnswers.value = restored.questions.isNotEmpty()
        return true
    }

    /**
     * After the plan shown in the new-plan preview was deleted, frees the held inputs for another
     * generation: the outcome of the deleted plan is dropped and no input-edit source is kept, while
     * the form, answers, dates and availability stay as entered and nothing is stored. Returns
     * whether there is entered content to reopen.
     */
    fun reopenInputsAfterNewPlanDeleted(): Boolean {
        if (generating) return false
        _generation.value = GenerationState.Idle
        _inputEditSource.value = null
        return _form.value.hasInputBeyondDefaults(today)
    }

    /**
     * Saves the current inputs and resume position as this device's only creation draft, then
     * leaves for home once it is saved. Saving what is already saved writes nothing. Refused while
     * anything that changes the inputs or the stored collection runs. Returns whether it started.
     */
    fun saveDraftAndExit(): Boolean {
        if (!canDecideDraft()) return false
        val draft = CreationDraft(_form.value, _creationStep.value, checkpointQuestion, _availabilityWeek.value)
        if (!draft.isValid) return false
        val decision = DraftDecision(DraftChoice.Save, DraftContinuation.Home, DraftPhase.Writing)
        if (draft == _committedDraft.value) {
            _draftDecision.value = decision.copy(phase = DraftPhase.Done)
            return true
        }
        writeDraft(PlanSnapshot(_savedPlans.value, creationDraft = draft, nextOrdinal = nextOrdinal), decision)
        return true
    }

    /**
     * Removes the saved draft and, once that is saved, resets the inputs, questions, shown
     * question and week to a fresh creation; saved plans and their reports stay. Then continues
     * to [continuation]. With no saved draft nothing is written. Returns whether it started.
     */
    fun discardDraft(continuation: DraftContinuation = DraftContinuation.Home): Boolean {
        if (!canDecideDraft()) return false
        val decision = DraftDecision(DraftChoice.Discard, continuation, DraftPhase.Writing)
        if (_committedDraft.value == null) {
            resetCreation()
            _draftDecision.value = decision.copy(phase = DraftPhase.Done)
            return true
        }
        writeDraft(PlanSnapshot(_savedPlans.value, nextOrdinal = nextOrdinal), decision)
        return true
    }

    /**
     * Keeps creation open with its inputs. After a failed draft write this drops that write; the
     * stored collection is unchanged, so plan changes may continue. Refused while writing.
     */
    fun stayInCreation(): Boolean {
        val decision = _draftDecision.value ?: return true
        if (decision.phase != DraftPhase.Failed) return false
        pendingWrite = null
        _draftDecision.value = null
        _storage.value = PlanStorage.Ready
        return true
    }

    /** Reports that navigation followed a saved draft decision, so it is not followed again. */
    fun draftDecisionHandled() {
        if (_draftDecision.value?.phase == DraftPhase.Done) _draftDecision.value = null
    }

    /**
     * Reopens the saved draft as the current inputs, at its screen, question and week (or the first
     * study week when that week no longer is one). Nothing is sent and the loaded questions are kept.
     * Returns the screen to open, or null when there is nothing to resume or something still runs.
     */
    fun resumeDraft(): CreationStep? {
        val draft = _committedDraft.value ?: return null
        if (!canDecideDraft()) return null
        _form.value = draft.form
        _questionLoad.value = if (draft.form.questions.isEmpty()) QuestionLoadState.Idle else QuestionLoadState.Loaded
        _creationStep.value = draft.step
        checkpointQuestion = draft.questionIndex
        _questionIndex.value = draft.questionIndex
        // No saved week still means the first; a week that is no longer selectable falls back to it.
        _availabilityWeek.value = draft.availabilityWeek?.let { draft.shownWeek }
        clearCreationResults()
        // Busy rows were imported with consent before saving; their per-kind counts were not kept.
        _calendarRead.value = if (draft.form.busySchedules.isEmpty()) {
            CalendarReadState.Idle
        } else {
            CalendarReadState.Loaded(draft.form.busySchedules.size, 0, 0)
        }
        return draft.step
    }

    /**
     * A draft decision or resume waits for the stored collection, any generation, adjustment,
     * reload, question load, calendar read, and any other draft decision.
     */
    private fun canDecideDraft(): Boolean =
        storageReady && !generating && !busy &&
            _questionLoad.value != QuestionLoadState.Loading && _draftDecision.value == null

    private fun writeDraft(snapshot: PlanSnapshot, decision: DraftDecision) {
        val pending = PendingLocalWrite(snapshot, draft = decision)
        pendingWrite = pending
        _draftDecision.value = decision.copy(phase = DraftPhase.Writing)
        _storage.value = PlanStorage.Saving
        viewModelScope.launch { performWrite(pending) }
    }

    /** Fresh creation inputs; saved plans, their reports and the stored draft are untouched. */
    private fun resetCreation() {
        abandonTask(TrackedTask.Assessment)
        abandonTask(TrackedTask.Availability)
        _form.value = PlanFormState(preparationStart = today)
        _questionLoad.value = QuestionLoadState.Idle
        _creationStep.value = CreationStep.CERTIFICATION
        checkpointQuestion = 0
        _questionIndex.value = 0
        _availabilityWeek.value = null
        clearCreationResults()
        _calendarRead.value = CalendarReadState.Idle
    }

    /** Drops results, notices and the input-edit source that describe earlier inputs; never a stored plan. */
    private fun clearCreationResults() {
        _generation.value = GenerationState.Idle
        _generatedPlan.value = null
        _inputEditSource.value = null
        _restoredInputAnswers.value = false
        calendarReadId += 1
    }

    /** The target row as sent and as accepted; null only if a validated response lacked it. */
    private fun sessionMove(input: AdjustmentInput, returned: List<ScheduleRow>): SessionMove? {
        val before = input.schedules.firstOrNull { it.scheduleId == input.scheduleId } ?: return null
        val after = returned.firstOrNull { it.scheduleId == input.scheduleId } ?: return null
        return SessionMove(before, after)
    }

    private suspend fun restore() {
        when (val result = planStore.load()) {
            is PlanStoreLoad.Loaded -> {
                committedSnapshot = result.snapshot
                calendarHome.retainPlans(result.snapshot.plans.mapTo(mutableSetOf()) { it.ordinal })
                _plans.value = result.snapshot.plans
                _savedPlans.value = result.snapshot.plans
                nextOrdinal = result.snapshot.nextOrdinal
                _committedDraft.value = result.snapshot.creationDraft
                _storage.value = PlanStorage.Ready
            }
            is PlanStoreLoad.Failed -> _storage.value = PlanStorage.LoadFailure
        }
    }

    /**
     * Saves [plans] as the whole collection with the saved draft unchanged; [inFlightAdjustment]
     * marks a live request about to be sent. Callers hold the operation locks, so saves never
     * overlap. Returns whether it was saved.
     */
    private suspend fun commit(
        plans: List<SessionPlan>,
        inFlightAdjustment: Int? = null,
        checkIn: CheckInEditor? = null,
        move: AdjustmentSelection? = null,
        keep: KeepFeedback? = null,
        attempt: TaskTelemetry.Attempt? = null,
        completion: CalendarSuccess? = null,
        newSessionReminder: com.swpp.licenseplanner.domain.NewSessionReminder? = null,
    ): Boolean = write(PendingLocalWrite(PlanSnapshot(plans, inFlightAdjustment, _committedDraft.value, nextOrdinal, newSessionReminder),
        checkIn = checkIn, move = move, keep = keep, attempts = listOfNotNull(attempt), completion = completion))

    private suspend fun completeCreation(snapshot: PlanSnapshot, attempt: TaskTelemetry.Attempt?): Boolean =
        write(PendingLocalWrite(snapshot, attempts = listOfNotNull(attempt)))

    private suspend fun write(pending: PendingLocalWrite): Boolean {
        pendingWrite = pending
        return performWrite(pending)
    }

    private fun settleParticipants(pending: PendingLocalWrite, saved: Boolean?) {
        pending.reassessmentResult?.let { captured ->
            _reassessment.update { current ->
                if (current is ReassessmentState.Results && current.copy(save = captured.save) == captured) {
                    current.copy(save = when (saved) { null -> MoveSave.Saving; true -> MoveSave.Saved; false -> MoveSave.Unsaved })
                } else current
            }
        }
        pending.reassessment?.let { captured ->
            _reassessment.update { current ->
                if (current is ReassessmentState.Done && current.copy(save = captured.save) == captured) {
                    current.copy(save = when (saved) { null -> MoveSave.Saving; true -> MoveSave.Saved; false -> MoveSave.Unsaved })
                } else current
            }
        }
        pending.remaining?.let { captured ->
            _remainingStudy.update { current ->
                if (current is RemainingStudyState.Success && current.copy(save = captured.save) == captured) {
                    current.copy(save = when (saved) { null -> MoveSave.Saving; true -> MoveSave.Saved; false -> MoveSave.Unsaved })
                } else current
            }
        }
        pending.keep?.let { captured ->
            _keepFeedback.update { current ->
                if (current?.id == captured.id) current.copy(save = when (saved) {
                    null -> MoveSave.Saving
                    true -> MoveSave.Saved
                    false -> MoveSave.Unsaved
                }) else current
            }
        }
        pending.checkIn?.let { captured ->
            _checkIn.update { current ->
                if (current?.copy(save = captured.save) == captured) {
                    val followUp = if (saved == true) pending.snapshot.plans.firstOrNull { it.ordinal == captured.planOrdinal }
                        ?.let { checkInFollowUp(it, captured) } else null
                    current.copy(save = when (saved) {
                        null -> CheckInSave.Saving
                        true -> CheckInSave.Saved
                        false -> CheckInSave.Unsaved
                    }, followUp = followUp)
                } else current
            }
        }
        pending.move?.let { captured ->
            _adjustment.update { current ->
                val result = current.state as? AdjustmentState.Success
                val owner = captured.state as? AdjustmentState.Success
                if (result != null && owner != null && result.move === owner.move &&
                    current.copy(state = owner) == captured) {
                    current.copy(state = result.copy(save = when (saved) {
                        null -> MoveSave.Saving
                        true -> MoveSave.Saved
                        false -> MoveSave.Unsaved
                    }))
                } else current
            }
        }
        pending.draft?.let { captured ->
            if (_draftDecision.value?.copy(phase = captured.phase) == captured) {
                _draftDecision.value = captured.copy(phase = when (saved) {
                    null -> DraftPhase.Writing
                    true -> DraftPhase.Done
                    false -> DraftPhase.Failed
                })
            }
        }
    }

    private suspend fun performWrite(pending: PendingLocalWrite): Boolean {
        _storage.value = PlanStorage.Saving
        settleParticipants(pending, saved = null)
        val saved = planStore.save(pending.snapshot)
        if (saved) {
            committedSnapshot = pending.snapshot
            _savedPlans.value = pending.snapshot.plans
            _committedDraft.value = pending.snapshot.creationDraft
            if (pending.replacementId != null) {
                _plans.value = pending.snapshot.plans
                if (_adjustment.value.planOrdinal == pending.replacementOrdinal) {
                    _adjustment.value = AdjustmentSelection(planOrdinal = pending.replacementOrdinal)
                    pendingAdjustment = null
                }
                if (_checkIn.value?.planOrdinal == pending.replacementOrdinal) _checkIn.value = null
                if (_keepFeedback.value?.ordinal == pending.replacementOrdinal) _keepFeedback.value = null
            }
            if (pending.draft?.choice == DraftChoice.Discard) resetCreation()
        }
        settleParticipants(pending, saved)
        pending.attempts.forEach {
            if (saved) finishTask(it, TaskResult.Success) else finishTask(it, TaskResult.Failure, TaskReason.LocalStorage)
        }
        pending.replacementId?.let { finishReplacement(it, saved) }
        if (saved && pendingWrite === pending) pendingWrite = null
        _storage.value = if (saved) PlanStorage.Ready else PlanStorage.SaveFailure
        if (saved) pending.completion?.let(calendarHome::complete)
        pending.deletionOrdinal?.let { settleDeletion(it, saved) }
        return saved
    }

    /** A live failure that leaves the server's copy unknown or gone blocks further adjustment of that plan. */
    private fun recoveryAfter(error: ApiError, input: AdjustmentInput): PlanRecovery =
        if (input.scheduleCsvFile == null) PlanRecovery.Ready else error.recoveryAfterMutation(strictServerFailures = false)

    /**
     * Form edits are ignored during generation and clear any earlier result, never the stored plans.
     * A change made on [step] moves the resume position there ([question] for an answer).
     */
    private fun edit(step: CreationStep, question: Int = checkpointQuestion, transform: (PlanFormState) -> PlanFormState) {
        if (generating || _remainingStudy.value.holdsSource || _calendarConflict.value?.kind == ConflictKind.Replacement) return
        val before = _form.value
        _form.update(transform)
        if (_form.value != before) {
            if (_calendarConflict.value?.kind == ConflictKind.Creation) _calendarConflict.value = null
            _creationStep.value = step
            if (step == CreationStep.QUESTIONS) checkpointQuestion = question
            _generation.value = GenerationState.Idle
            _generatedPlan.value = null
        }
    }

    private fun editDates(transform: (PlanFormState) -> PlanFormState) {
        val before = _form.value
        val changed = transform(before)
        if (changed == before) return
        edit(CreationStep.DATES) { changed.copy(busySchedules = emptyList()) }
        if (_form.value == before) return
        calendarReadId += 1
        _calendarRead.value = CalendarReadState.Idle
    }

    private fun editDay(day: Weekday, week: LocalDate?, transform: (DayAvailability) -> DayAvailability) =
        editDays(setOf(day), week, transform)

    /** Changes each of [days] in one form update. */
    private fun editDays(days: Set<Weekday>, week: LocalDate?, transform: (DayAvailability) -> DayAvailability) = edit(CreationStep.AVAILABILITY) { state ->
        if (week == null) {
            state.copy(availability = state.availability + days.associateWith { transform(state.availability[it] ?: DayAvailability()) })
        } else {
            val current = state.availabilityOverrides[week]?.takeIf { week in state.studyWeeks } ?: return@edit state
            state.copy(availabilityOverrides = state.availabilityOverrides +
                (week to current + days.associateWith { transform(current[it] ?: DayAvailability()) }))
        }
    }

    companion object {
        /** Uses the flavor's repositories, this build's plan storage scope and the device calendar. */
        val Factory: ViewModelProvider.Factory = factory(TaskTelemetry.Off)

        /** [Factory] with the build's task [telemetry], which also times live requests. */
        fun factory(telemetry: TaskTelemetry): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = checkNotNull(this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY])
                val scope = PlanStorageScope.of(BuildConfig.DEMO_MODE, BuildConfig.API_BASE_URL)
                // Opened on the first live request's worker thread; demo never reads it.
                val tokens = DeviceTokenSource { DeviceTokenStore.open(application).token() }
                PlanFormViewModel(
                    FlavorRepositories.questionRepository(tokens, telemetry),
                    FlavorRepositories.planningRepository(tokens, telemetry),
                    FlavorRepositories.adjustmentRepository(tokens, telemetry),
                    planStore = AtomicFilePlanStore.open(application, scope),
                    calendarExportRepository = AndroidCalendarExportRepository.create(application),
                    calendarReadRepository = AndroidCalendarReadRepository.create(application),
                    remainingStudyRepository = FlavorRepositories.remainingStudyRepository(tokens, telemetry),
                    reassessmentRepository = FlavorRepositories.reassessmentRepository(tokens, telemetry),
                    planEditRepository = FlavorRepositories.planEditRepository(tokens, telemetry),
                    telemetry = telemetry,
                    calendarVisibility = CalendarVisibilityStore.open(application, scope),
                )
            }
        }
    }
}

/** Calendar read phases that hold the device calendar; no export may start during them. */
private val activeCalendarReads = setOf(
    CalendarReadState.RequestingPermission,
    CalendarReadState.AwaitingPermission,
    CalendarReadState.Loading,
)

/**
 * The one export rule for both plan screens, start and confirmation: generation, adjustment,
 * reload, an active calendar read and any export flow other than [ownExport] keep [plan] busy.
 */
private fun exportBlockOf(
    plan: SessionPlan,
    storage: PlanStorage,
    generation: GenerationState,
    adjustment: AdjustmentSelection,
    export: CalendarExportState?,
    read: CalendarReadState,
    ownExport: Int? = null,
    conflictBusy: Boolean = false,
): ExportBlock? {
    val operationBusy = conflictBusy || generation == GenerationState.Loading ||
        adjustment.state == AdjustmentState.Loading || adjustment.state == AdjustmentState.Reloading ||
        read in activeCalendarReads || (export != null && export.id != ownExport)
    return exportBlock(plan, storage, operationBusy)
}

sealed interface ExamChangeImpact {
    data object Unchanged : ExamChangeImpact
    data class Invalid(val message: String) : ExamChangeImpact
    /** [sources] study sessions end after the new exam with study left and are placed again; [kept] stay. */
    data class Ready(val sources: Int, val kept: Int) : ExamChangeImpact
}

sealed interface StudyTimeImpact {
    data object Unchanged : StudyTimeImpact
    data class Invalid(val message: String) : StudyTimeImpact
    /** The new [availability] needs [sources] to be placed again; none means it is saved at once. */
    data class Ready(val availability: StudyAvailability, val sources: List<PlanEditSource>) : StudyTimeImpact
}

/** The sessions a preview places again ([sources], with their remaining minutes) and the rows left at their time ([keep]). */
data class ExamSplit(val sources: List<PlanEditSource>, val keep: List<String>)

private const val UNREADABLE_REPORT = "공부 기록을 읽을 수 없어요."

sealed interface ExamChangeState {
    val ordinal: Int
    val examDate: LocalDate
    val kind: PlanEditKind

    data class Loading(override val ordinal: Int, override val examDate: LocalDate,
        override val kind: PlanEditKind = PlanEditKind.ExamDate) : ExamChangeState
    /** [moved] are the source rows the preview places again; [split] is what it was made from. */
    data class Preview(
        override val ordinal: Int, override val examDate: LocalDate, val preview: PlanEditPreview, val moved: Set<String>,
        val split: ExamSplit, override val kind: PlanEditKind = PlanEditKind.ExamDate,
        /** The weekly study times a [PlanEditKind.StudyTimes] preview was made for. */
        val availability: StudyAvailability? = null,
    ) : ExamChangeState
    data class Saving(override val ordinal: Int, override val examDate: LocalDate, val preview: Preview?,
        override val kind: PlanEditKind = PlanEditKind.ExamDate) : ExamChangeState
    data class Failed(override val ordinal: Int, override val examDate: LocalDate, val message: String,
        override val kind: PlanEditKind = PlanEditKind.ExamDate) : ExamChangeState
    data class Done(override val ordinal: Int, override val examDate: LocalDate, val placed: Int,
        override val kind: PlanEditKind = PlanEditKind.ExamDate, val kept: Int = 0) : ExamChangeState
}

/** What a revisioned plan edit changes: the exam date, only where the remaining study goes, or the weekly study times. */
enum class PlanEditKind { ExamDate, Remaining, StudyTimes }

/** The remaining study a replan would place again, for the confirmation before its preview. */
data class RemainingReplanSummary(val sources: Int, val minutes: Long, val unreportedPast: Int)

private const val SESSION_UNDO_MS = 8_000L
private const val SESSION_SEND_POLL_MS = 250L

data class PendingSessionDeletion(val ordinal: Int, val scheduleId: String, val title: String)

/** A study session to add to [ordinal]'s plan. */
/**
 * A study session about to be added. [followUpSource] names the study row whose unfinished minutes
 * the session takes over; editing the time, length or topic keeps it.
 */
data class SessionDraft(
    val ordinal: Int, val topic: String, val start: LocalDateTime, val end: LocalDateTime,
    val followUpSource: String? = null,
    val reminderMinutes: Int? = null,
)

sealed interface SessionAddState {
    data class Sending(val draft: SessionDraft) : SessionAddState
    /** The server asked for consent; [outside] and [overlap] are the consents to send on retry. */
    data class NeedsConsent(val draft: SessionDraft, val outside: Boolean, val overlap: Boolean, val message: String) : SessionAddState
    data class Failed(val draft: SessionDraft, val message: String) : SessionAddState
    data class Done(val ordinal: Int, val scheduleId: String, val start: LocalDateTime) : SessionAddState
}

private sealed interface SessionEditResult {
    data object Saved : SessionEditResult
    data class Consent(val outside: Boolean, val overlap: Boolean, val message: String) : SessionEditResult
    data class Failed(val message: String) : SessionEditResult
}

/** This request with its weekly study times and per-week replacements replaced by [availability]. */
private fun StudyPlanRequest.withWindows(availability: StudyAvailability) = copy(
    weeklyAvailability = AvailabilityWire.week(availability.base),
    availabilityOverrides = AvailabilityWire.overrides(availability.overrides),
    studyDaysPerWeek = availability.weekdaysWithWindows().size,
)
