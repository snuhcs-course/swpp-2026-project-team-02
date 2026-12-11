package com.swpp.licenseplanner.ui

import com.swpp.licenseplanner.ui.screens.CalendarSuccess

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.swpp.licenseplanner.data.CalendarAccess
import com.swpp.licenseplanner.data.CalendarReadOutcome
import com.swpp.licenseplanner.domain.CalendarExport
import com.swpp.licenseplanner.domain.Certifications
import com.swpp.licenseplanner.domain.CreationStep
import com.swpp.licenseplanner.domain.PlanGrouping
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.ui.components.CalendarConflictDialog
import com.swpp.licenseplanner.ui.components.CalendarNoticeRecovery
import com.swpp.licenseplanner.ui.components.ManualConflictDialog
import com.swpp.licenseplanner.ui.components.PlanConflictNotices
import com.swpp.licenseplanner.ui.components.Note
import com.swpp.licenseplanner.ui.components.CalendarExportDialog
import com.swpp.licenseplanner.domain.PlanStats
import com.swpp.licenseplanner.domain.PlanStudy
import com.swpp.licenseplanner.ui.screens.ActivePlansOverviewScreen
import com.swpp.licenseplanner.ui.screens.AllocationComparisonScreen
import com.swpp.licenseplanner.ui.screens.allocationChanges
import com.swpp.licenseplanner.ui.screens.StudyState
import com.swpp.licenseplanner.ui.screens.locateOverviewEntry
import com.swpp.licenseplanner.ui.screens.shownPlans
import com.swpp.licenseplanner.ui.screens.PlanDetailActions
import com.swpp.licenseplanner.ui.screens.planReload
import com.swpp.licenseplanner.ui.screens.ReassessmentHistoryScreen
import com.swpp.licenseplanner.ui.screens.ReassessmentRecordScreen
import com.swpp.licenseplanner.ui.screens.CalendarExamPreview
import com.swpp.licenseplanner.ui.screens.HomeCalendarNotice
import com.swpp.licenseplanner.ui.screens.RenamePlanDialog
import com.swpp.licenseplanner.ui.screens.reassessmentChangedText
import com.swpp.licenseplanner.ui.screens.reassessmentStopText
import com.swpp.licenseplanner.ui.screens.DeletePlanDialog
import com.swpp.licenseplanner.ui.screens.AddSessionDialog
import com.swpp.licenseplanner.ui.screens.CalendarNewPlanPreview
import com.swpp.licenseplanner.ui.screens.ExamDateDialog
import com.swpp.licenseplanner.ui.screens.ReplanDiagnosisDialog
import com.swpp.licenseplanner.ui.screens.RemainingReplanDialog
import com.swpp.licenseplanner.data.AvailabilityWire
import com.swpp.licenseplanner.ui.screens.ExamKeptNotice
import com.swpp.licenseplanner.ui.screens.StudyTimeEditor
import com.swpp.licenseplanner.ui.screens.StudyTimePreviewEyebrow
import com.swpp.licenseplanner.ui.screens.studyTimeDoneMessage
import com.swpp.licenseplanner.ui.screens.studyTimePreviewSummary
import com.swpp.licenseplanner.ui.screens.ExamPick
import com.swpp.licenseplanner.ui.screens.calendarLongDate
import com.swpp.licenseplanner.domain.WireDateTime
import com.swpp.licenseplanner.ui.screens.CalendarView
import com.swpp.licenseplanner.ui.screens.PlanDetailScreen
import com.swpp.licenseplanner.ui.screens.PlanTopicScreen
import com.swpp.licenseplanner.ui.screens.PlanTopicsScreen
import com.swpp.licenseplanner.ui.screens.PlanStatusesScreen
import com.swpp.licenseplanner.ui.components.CreationExitDialog
import com.swpp.licenseplanner.ui.screens.AvailabilityActions
import com.swpp.licenseplanner.ui.screens.CheckInRows
import com.swpp.licenseplanner.ui.screens.CalendarEntry
import com.swpp.licenseplanner.ui.screens.CalendarDisplay
import com.swpp.licenseplanner.ui.screens.CalendarMoveRequest
import com.swpp.licenseplanner.ui.screens.ConflictFixUi
import com.swpp.licenseplanner.ui.screens.calendarConflicts
import com.swpp.licenseplanner.ui.screens.calendarEntries
import com.swpp.licenseplanner.ui.screens.canStartCalendarMove
import com.swpp.licenseplanner.ui.screens.CalendarFollowUpReturn
import com.swpp.licenseplanner.ui.screens.CalendarSearchScreen
import com.swpp.licenseplanner.ui.screens.calendarAnimationsEnabled
import com.swpp.licenseplanner.ui.screens.AvailabilityScreen
import com.swpp.licenseplanner.ui.screens.CertificationScreen
import com.swpp.licenseplanner.ui.screens.DatesScreen
import com.swpp.licenseplanner.ui.screens.ExamDateEditScreen
import com.swpp.licenseplanner.ui.screens.GenerateScreen
import com.swpp.licenseplanner.ui.screens.GeneratedPlanSummaryScreen
import com.swpp.licenseplanner.ui.screens.CalendarSettingsScreen
import com.swpp.licenseplanner.ui.screens.HomeScreen
import com.swpp.licenseplanner.ui.screens.PhoneEventDetailScreen
import com.swpp.licenseplanner.ui.components.EvaluatorDialog
import com.swpp.licenseplanner.ui.components.PendingReportsDialog
import com.swpp.licenseplanner.ui.components.PendingReportsSection
import com.swpp.licenseplanner.ui.components.ProblemReportSection
import com.swpp.licenseplanner.ui.screens.LevelScreen
import com.swpp.licenseplanner.ui.screens.PlanAdjustmentScreen
import com.swpp.licenseplanner.ui.screens.PlanListScreen
import com.swpp.licenseplanner.ui.screens.RemainingStudyScreen
import com.swpp.licenseplanner.ui.screens.ReassessmentScreen
import com.swpp.licenseplanner.ui.screens.PlanScreen
import com.swpp.licenseplanner.ui.screens.QuestionsScreen
import com.swpp.licenseplanner.ui.screens.ResultsScreen
import com.swpp.licenseplanner.ui.screens.ShortfallScreen
import com.swpp.licenseplanner.ui.screens.StudyCheckInScreen
import com.swpp.licenseplanner.ui.screens.SessionDetailScreen

/** One route per step, plus home, plan list, one plan view per plan ordinal, and adjustment. */
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

private object Routes {
    const val HOME = "home"
    const val SETTINGS = "settings"
    const val PLAN_LIST = "plan_list"
    const val ADJUST = "adjust"
    const val CERTIFICATION = "certification"
    const val DATES = "dates"
    const val LEVEL = "level"
    const val QUESTIONS = "questions"
    const val RESULTS = "results"
    const val AVAILABILITY = "availability"
    const val GENERATE = "generate"
    const val PLAN_ORDINAL = "ordinal"
    const val GENERATED_PREVIEW = "generated-plan-preview"
    const val GENERATED_SUMMARY = "generated-summary/{$PLAN_ORDINAL}"
    fun generatedSummary(ordinal: Int) = "generated-summary/$ordinal"
    const val PLAN = "plan/{$PLAN_ORDINAL}"
    fun plan(ordinal: Int) = "plan/$ordinal"
    const val TOPIC = "topic"
    const val ACTIVE_OVERVIEW = "active-overview"
    const val PLAN_DETAIL = "plan-detail/{$PLAN_ORDINAL}"
    fun planDetail(ordinal: Int) = "plan-detail/$ordinal"
    const val PLAN_TOPICS = "plan-topics/{$PLAN_ORDINAL}"
    const val STATUS = "status"
    const val PLAN_STATUSES = "plan-status/{$PLAN_ORDINAL}/{$STATUS}"
    fun planStatuses(ordinal: Int, state: StudyState? = null) = "plan-status/$ordinal/${state?.name ?: "all"}"
    fun planTopics(ordinal: Int) = "plan-topics/$ordinal"
    const val PLAN_TOPIC = "plan-topic/{$PLAN_ORDINAL}/{$TOPIC}"
    fun planTopic(ordinal: Int, topic: String) = "plan-topic/$ordinal/${Uri.encode(topic)}"
    const val REASSESSMENT_INDEX = "index"
    const val REASSESSMENT_HISTORY = "reassessment-history/{$PLAN_ORDINAL}"
    fun reassessmentHistory(ordinal: Int) = "reassessment-history/$ordinal"
    const val REASSESSMENT_RECORD = "reassessment-record/{$PLAN_ORDINAL}/{$REASSESSMENT_INDEX}"
    fun reassessmentRecord(ordinal: Int, index: Int) = "reassessment-record/$ordinal/$index"
    const val SHORTFALL = "shortfall"
    const val EDIT_EXAM_DATE = "edit-exam-date"
    const val CHECK_IN = "check-in"
    const val SCHEDULE_ID = "scheduleId"
    const val EVENT_KEY = "eventKey"
    const val CALENDAR_SEARCH = "calendar-search"
    const val SESSION = "session/{$PLAN_ORDINAL}/{$SCHEDULE_ID}"
    const val PHONE_EVENT = "phone-event/{$EVENT_KEY}"
    const val REMAINING_STUDY = "remaining-study"
    const val FROM_SESSION = "fromSession"
    const val REASSESSMENT = "reassessment"
}

private fun NavHostController.go(route: String) = navigate(route) { launchSingleTop = true }

private fun NavHostController.canGoBack(entry: NavBackStackEntry?): Boolean =
    // The entry must still be on top, which already turns a second tap after a navigation into a
    // no-op. Requiring RESUMED as well dropped taps made while the enter transition was settling.
    entry != null && currentBackStackEntry === entry && entry.destination.route != Routes.HOME &&
        entry.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

private fun NavHostController.goBack(entry: NavBackStackEntry?, route: String? = null) {
    if (!canGoBack(entry)) return
    if (route == null) popBackStack() else popBackStack(route, inclusive = false)
}

private suspend fun NavHostController.goBackAfterResume(entry: NavBackStackEntry, route: String? = null) {
    entry.lifecycle.currentStateFlow.first { it == Lifecycle.State.RESUMED || it == Lifecycle.State.DESTROYED }
    goBack(entry, route)
}

/** Screen-specific handlers are composed inside this one and take precedence. */
private fun NavGraphBuilder.screen(
    nav: NavHostController,
    route: String,
    arguments: List<NamedNavArgument> = emptyList(),
    calendarMotion: ContentResolver? = null,
    content: @Composable (NavBackStackEntry) -> Unit,
) = composable(
    route, arguments,
    enterTransition = calendarMotion?.let { resolver -> { calendarEnter(resolver, 1) } },
    exitTransition = calendarMotion?.let { resolver -> { calendarExit(resolver, -1) } },
    popEnterTransition = calendarMotion?.let { resolver -> { calendarEnter(resolver, -1) } },
    popExitTransition = calendarMotion?.let { resolver -> { calendarExit(resolver, 1) } },
) { entry ->
    BackHandler { nav.goBack(entry) }
    content(entry)
}

private fun calendarEnter(resolver: ContentResolver, direction: Int): EnterTransition =
    if (calendarAnimationsEnabled(resolver)) {
        fadeIn(tween(300)) + slideInHorizontally(tween(300)) { width -> direction * width / 4 }
    } else EnterTransition.None

private fun calendarExit(resolver: ContentResolver, direction: Int): ExitTransition =
    if (calendarAnimationsEnabled(resolver)) {
        fadeOut(tween(300)) + slideOutHorizontally(tween(300)) { width -> direction * width / 4 }
    } else ExitTransition.None

/** Replaces the transient generate step with its result, so back returns to availability. */
private fun NavHostController.showResult(route: String) = navigate(route) {
    popUpTo(Routes.GENERATE) { inclusive = true }
    launchSingleTop = true
}

/** Home and list sit at the bottom of the stack, so back from either flow returns home. */
private fun NavHostController.fromHome(route: String) = navigate(route) {
    popUpTo(Routes.HOME)
    launchSingleTop = true
}

/** Rebuild only ordinary input destinations; requests and result routes never resume. */
private fun NavHostController.resumeCreation(step: CreationStep) {
    fromHome(Routes.CERTIFICATION)
    val routes = listOf(Routes.CERTIFICATION, Routes.LEVEL, Routes.QUESTIONS, Routes.RESULTS, Routes.DATES, Routes.AVAILABILITY)
    for (route in routes.drop(1).take(step.ordinal)) go(route)
}

private fun openAppSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // The dialog already says where to allow access.
    }
}

/**
 * Report entries for [plan]'s study rows: the shown report, whether it differs from the saved
 * collection, and the action that opens the editor on its own route above the originating screen.
 */
private fun checkInRows(
    viewModel: PlanFormViewModel,
    nav: NavHostController,
    plan: SessionPlan,
    plans: List<SessionPlan>,
    savedPlans: List<SessionPlan>,
    storage: PlanStorage,
) = CheckInRows(
    reportFor = { plan.checkInFor(it) },
    isUnsaved = { isCheckInUnsaved(plans, savedPlans, plan.ordinal, it) },
    enabled = storage == PlanStorage.Ready,
    onOpen = { scheduleId -> if (viewModel.startCheckIn(plan.ordinal, scheduleId)) nav.go(Routes.CHECK_IN) },
    canOpen = { viewModel.canReport(plan.ordinal, it) },
)

/** Study sessions a plan's export would add. */
private fun exportCount(plan: SessionPlan) = CalendarExport.studyRows(plan.current.schedules).size

/**
 * The whole app flow; [viewModel] is activity-scoped, so state survives back and rotation, and
 * its plans are restored from and saved on the device. The calendar export dialog sits above
 * every screen; the permission prompt is shown only after an explicit export, once per request.
 * Evaluator builds pass [evaluator] and their build-specific [evaluatorExtras] for its dialog.
 */
@Composable
fun AppNavigation(
    viewModel: PlanFormViewModel,
    evaluator: EvaluatorViewModel? = null,
    evaluatorExtras: @Composable ColumnScope.() -> Unit = {},
    reminderTarget: Pair<Int, String>? = null,
) {
    val nav = rememberNavController()
    val currentEntry by nav.currentBackStackEntryAsState()
    var reminderOpened by rememberSaveable(reminderTarget) { mutableStateOf(false) }
    val reminderPlans by viewModel.savedPlans.collectAsStateWithLifecycle()
    val reminderStorage by viewModel.storage.collectAsStateWithLifecycle()
    LaunchedEffect(reminderTarget, reminderPlans, reminderStorage) {
        if (!reminderOpened && reminderTarget != null && reminderStorage == PlanStorage.Ready) {
            reminderOpened = true
            viewModel.calendarHome.todayOpen = false
            val (ordinal, id) = reminderTarget
            if (reminderPlans.any { it.ordinal == ordinal && it.isStudy(id) }) nav.go("session/$ordinal/${Uri.encode(id)}")
        }
    }
    val form by viewModel.form.collectAsStateWithLifecycle()
    val questionLoad by viewModel.questionLoad.collectAsStateWithLifecycle()
    val remainingStudy by viewModel.remainingStudy.collectAsStateWithLifecycle()
    val reassessment by viewModel.reassessment.collectAsStateWithLifecycle()
    val freeTimeSearch by viewModel.freeTimeSearch.collectAsStateWithLifecycle()
    var remainingFocus by rememberSaveable { mutableStateOf<String?>(null) }
    val storage by viewModel.storage.collectAsStateWithLifecycle()
    val deletion by viewModel.planDeletion.collectAsStateWithLifecycle()
    // The plan whose new-plan preview was last shown; a finished deletion has already cleared the calendar's own copy.
    var previewedNewPlan by remember { mutableStateOf<Int?>(null) }
    val shownNewPlan = viewModel.calendarHome.newPlan
    SideEffect { if (shownNewPlan != null) previewedNewPlan = shownNewPlan }
    // A finished deletion stays where it is; a screen of the deleted plan returns to the calendar.
    LaunchedEffect(deletion) {
        val done = deletion?.takeIf { it.status == PlanDeletionStatus.Deleted } ?: return@LaunchedEffect
        val route = nav.currentBackStackEntry?.destination?.route
        val ordinalArg = nav.currentBackStackEntry?.arguments?.getInt(Routes.PLAN_ORDINAL, -1)
        if (route in setOf(Routes.PLAN, Routes.PLAN_DETAIL, Routes.PLAN_TOPICS, Routes.PLAN_STATUSES, Routes.PLAN_TOPIC, Routes.SESSION,
                Routes.REASSESSMENT_HISTORY, Routes.REASSESSMENT_RECORD) &&
            ordinalArg == done.ordinal) nav.popBackStack(Routes.HOME, false)
        // The new-plan preview reads this deletion itself and dismisses it once it has reopened the inputs.
        if (previewedNewPlan != done.ordinal) viewModel.dismissDeletionNotice()
    }
    val calendarExport by viewModel.calendarExport.collectAsStateWithLifecycle()
    val calendarRead by viewModel.calendarRead.collectAsStateWithLifecycle()
    val calendarConflict by viewModel.calendarConflict.collectAsStateWithLifecycle()
    val notices by viewModel.notices.collectAsStateWithLifecycle()
    val noticeCheckFeedback by viewModel.noticeCheckFeedback.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(noticeCheckFeedback) {
        noticeCheckFeedback?.let { snackbar.showSnackbar(it.message, actionLabel = "닫기") }
    }
    val keepFeedback by viewModel.keepFeedback.collectAsStateWithLifecycle()
    val noticePermission by viewModel.noticePermission.collectAsStateWithLifecycle()
    val manualReview by viewModel.manualReview.collectAsStateWithLifecycle()
    val generationForConflict by viewModel.generation.collectAsStateWithLifecycle()
    val exportBlocks by viewModel.exportBlocks.collectAsStateWithLifecycle()
    val committedDraft by viewModel.committedDraft.collectAsStateWithLifecycle()
    val draftDecision by viewModel.draftDecision.collectAsStateWithLifecycle()
    // A draft write leaves the plan collection unchanged and owns its feedback in the dialog.
    val planStorage = if (draftDecision == null) storage else PlanStorage.Ready
    fun locateFromPlan(ordinal: Int, study: PlanStudy, returnRoutes: List<String>) {
        viewModel.calendarHome.locateFromPlan(ordinal, study.session.scheduleId, study.session.start.toLocalDate(), returnRoutes)
        nav.popBackStack(Routes.HOME, false)
    }
    // The overview's filter and expansion outlive its screen, so returning from a located session finds them again.
    var overviewFilter by rememberSaveable { mutableStateOf<StudyState?>(null) }
    var overviewExpanded by rememberSaveable { mutableStateOf(false) }
    fun openCalendarEntry(entry: CalendarEntry) {
        val ordinal = entry.planOrdinal
        if (ordinal == null) {
            nav.go("phone-event/${Uri.encode(entry.id)}")
        } else {
            viewModel.calendarHome.followUpReturn = null
            nav.go("session/$ordinal/${Uri.encode(entry.id)}")
        }
    }
    val questionIndex by viewModel.questionIndex.collectAsStateWithLifecycle()
    var draftPrompt by rememberSaveable { mutableStateOf<String?>(null) }
    var draftWaiting by rememberSaveable { mutableStateOf(false) }
    var creationWaiting by rememberSaveable { mutableStateOf(false) }

    fun resumeDraft() {
        val step = viewModel.resumeDraft()
        if (step == null) draftWaiting = true
        else {
            draftPrompt = null
            draftWaiting = false
            nav.resumeCreation(step)
        }
    }
    fun createPlan() {
        draftWaiting = false
        if (committedDraft != null) draftPrompt = "new"
        else if (!viewModel.discardDraft(DraftContinuation.NewCreation)) creationWaiting = true
    }
    fun leaveCreation(entry: NavBackStackEntry) {
        if (!nav.canGoBack(entry)) return
        if (viewModel.creationExitNeedsDecision()) {
            draftWaiting = false
            draftPrompt = "exit"
        } else nav.goBack(entry)
    }
    // × leaves the whole creation flow, asking first whether to keep the draft as back does.
    fun closeCreation(entry: NavBackStackEntry) {
        if (!nav.canGoBack(entry)) return
        if (viewModel.creationExitNeedsDecision()) {
            draftWaiting = false
            draftPrompt = "exit"
        } else nav.goBack(entry, Routes.HOME)
    }
    LaunchedEffect(draftDecision) {
        val decision = draftDecision ?: return@LaunchedEffect
        if (decision.phase != DraftPhase.Done) return@LaunchedEffect
        draftPrompt = null
        draftWaiting = false
        if (decision.continuation == DraftContinuation.NewCreation) nav.fromHome(Routes.CERTIFICATION)
        else nav.currentBackStackEntry?.let { nav.goBackAfterResume(it, Routes.HOME) }
        viewModel.draftDecisionHandled()
    }
    if (draftPrompt != null || draftDecision != null) {
        val startingNew = draftPrompt == "new" || draftDecision?.continuation == DraftContinuation.NewCreation
        CreationExitDialog(
            startingNew = startingNew,
            decision = draftDecision,
            waiting = draftWaiting,
            onSave = { draftWaiting = !viewModel.saveDraftAndExit() },
            onDiscard = { draftWaiting = !viewModel.discardDraft(if (startingNew) DraftContinuation.NewCreation else DraftContinuation.Home) },
            onResume = ::resumeDraft,
            onRetry = viewModel::retrySave,
            onStay = {
                if (viewModel.stayInCreation()) {
                    draftPrompt = null
                    draftWaiting = false
                }
            },
        )
    }
    if (creationWaiting) {
        AlertDialog(
            onDismissRequest = { creationWaiting = false },
            text = { Text("진행 중인 작업이 끝나거나 권한 창을 닫은 뒤 다시 선택해 주세요.") },
            confirmButton = { TextButton(onClick = { creationWaiting = false }) { Text("확인") } },
        )
    }

    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, context, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.enterForeground(CalendarAccess.READ.isGranted(context))
                Lifecycle.Event.ON_STOP -> if ((context as? android.app.Activity)?.isChangingConfigurations != true) viewModel.leaveForeground()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) viewModel.enterForeground(CalendarAccess.READ.isGranted(context))
        onDispose { lifecycle.removeObserver(observer) }
    }
    val selectedNotices: @Composable (Int) -> Unit = { ordinal ->
        PlanConflictNotices(notices[ordinal], keepFeedback, storage == PlanStorage.Ready,
            onCheck = { viewModel.requestNoticeCheck() },
            onKeep = { viewModel.keepCurrentConflict(ordinal, it) },
            onMove = { id ->
                if (viewModel.selectPlan(ordinal)) {
                    viewModel.selectFailedSession(id)
                    if (viewModel.startManualMove()) nav.go(Routes.ADJUST)
                }
            })
    }
    val noticeCounts: @Composable () -> Unit = {
        for ((ordinal, notice) in notices.toSortedMap()) {
            val count = notice.conflicts.matches.map { it.target.scheduleId }.distinct().size
            Note("계획 $ordinal · " + when (notice.phase) {
                NoticePhase.Checked -> "캘린더와 겹치는 공부 ${count}개"
                NoticePhase.Checking -> "캘린더 확인 중"
                NoticePhase.Stale -> "이전 캘린더 확인 결과"
                NoticePhase.Unchecked -> "캘린더 확인 안 됨"
            })
            if (notice.phase == NoticePhase.Checked) Note(notice.checkedSummary())
        }
        val failures = notices.values.mapNotNull { it.recovery }
        val recovery = failures.firstOrNull { it == CalendarReadOutcome.PermissionMissing } ?: failures.firstOrNull()
        CalendarNoticeRecovery(recovery, storage == PlanStorage.Ready) { viewModel.requestNoticeCheck() }
    }
    val noticePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.onNoticePermission(CalendarAccess.READ.isGranted(context))
    }
    LaunchedEffect(noticePermission) {
        if (noticePermission != ConflictPhase.RequestingPermission) return@LaunchedEffect
        if (CalendarAccess.READ.isGranted(context)) viewModel.onNoticePermission(true)
        else {
            viewModel.noticePermissionPrompted()
            noticePermissionLauncher.launch(CalendarAccess.READ.permissions.single())
        }
    }
    var manualPermissionOwner by rememberSaveable { mutableStateOf<Int?>(null) }
    val manualPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.onManualPermission(CalendarAccess.READ.isGranted(context), manualPermissionOwner)
    }
    LaunchedEffect(manualReview?.id, manualReview?.phase) {
        if (manualReview?.phase != ConflictPhase.RequestingPermission) return@LaunchedEffect
        if (CalendarAccess.READ.isGranted(context)) viewModel.onManualPermission(true, manualReview?.id)
        else {
            manualPermissionOwner = manualReview?.id
            viewModel.manualPermissionPrompted()
            manualPermissionLauncher.launch(CalendarAccess.READ.permissions.single())
        }
    }
    var freeTimePermissionOwner by rememberSaveable { mutableStateOf<Int?>(null) }
    val freeTimePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.onFreeTimePermission(CalendarAccess.READ.isGranted(context), freeTimePermissionOwner)
    }
    LaunchedEffect(freeTimeSearch?.id, freeTimeSearch?.phase) {
        if (freeTimeSearch?.phase != FreeTimePhase.RequestingPermission) return@LaunchedEffect
        if (CalendarAccess.READ.isGranted(context)) viewModel.onFreeTimePermission(true, freeTimeSearch?.id)
        else {
            freeTimePermissionOwner = freeTimeSearch?.id
            viewModel.freeTimePermissionPrompted()
            freeTimePermissionLauncher.launch(CalendarAccess.READ.permissions.single())
        }
    }
    val remainingSearch = remainingStudy as? RemainingStudyState.CalendarSearch
    var remainingPermissionOwner by rememberSaveable { mutableStateOf<Int?>(null) }
    val remainingPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.onRemainingFreeTimePermission(CalendarAccess.READ.isGranted(context), remainingPermissionOwner)
    }
    LaunchedEffect(remainingSearch?.id, remainingSearch?.phase) {
        if (remainingSearch?.phase != FreeTimePhase.RequestingPermission) return@LaunchedEffect
        if (CalendarAccess.READ.isGranted(context)) viewModel.onRemainingFreeTimePermission(true, remainingSearch?.id)
        else {
            remainingPermissionOwner = remainingSearch?.id
            viewModel.remainingFreeTimePermissionPrompted()
            remainingPermissionLauncher.launch(CalendarAccess.READ.permissions.single())
        }
    }
    manualReview?.let { state -> ManualConflictDialog(state,
        onConfirm = { viewModel.confirmManualExternalOverlap() }, onCancel = viewModel::cancelManualReview,
        onUnchecked = { viewModel.continueManualUnchecked() }, onRetry = viewModel::retryManualRead) }
    // The answer arrives here also after rotation; access is read again rather than taken from the result.
    val exportPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        viewModel.onCalendarPermission(CalendarAccess.EXPORT.isGranted(context))
    }
    val readPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.onCalendarReadPermission(CalendarAccess.READ.isGranted(context))
    }
    var conflictPermissionOwner by rememberSaveable { mutableStateOf<Int?>(null) }
    val conflictPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.onConflictPermission(CalendarAccess.READ.isGranted(context), conflictPermissionOwner)
    }
    LaunchedEffect(calendarConflict?.id, calendarConflict?.phase) {
        val review = calendarConflict?.takeIf { it.phase == ConflictPhase.RequestingPermission } ?: return@LaunchedEffect
        if (CalendarAccess.READ.isGranted(context)) viewModel.onConflictPermission(true, review.id)
        else if (review.kind != ConflictKind.Export) {
            if (!viewModel.continueGenerationWithoutCalendar(review.id)) viewModel.onConflictPermission(false, review.id)
        }
        else if (viewModel.conflictPermissionPrompted()) {
            conflictPermissionOwner = review.id
            conflictPermissionLauncher.launch(CalendarAccess.READ.permissions.single())
        }
    }
    calendarConflict?.let { state ->
        val reviewEntry = currentEntry
        fun closeReview() {
            if (state.kind == ConflictKind.Creation && !nav.canGoBack(reviewEntry)) return
            viewModel.cancelCalendarConflict()
            if (state.kind == ConflictKind.Creation && viewModel.calendarConflict.value == null) {
                nav.goBack(reviewEntry, Routes.AVAILABILITY)
            }
        }
        CalendarConflictDialog(
            state = state,
            generation = generationForConflict,
            onContinue = { viewModel.continueCalendarConflict(it) },
            onDetails = viewModel::showConflictDetails,
            onSummary = viewModel::showConflictSummary,
            onEdit = ::closeReview,
            onRegenerate = { state.source?.let { viewModel.startRegeneration(it.ordinal) } },
            regenerationReason = state.source?.let { viewModel.regenerationBlockReason(it.ordinal) },
            onConfirmReplacement = { viewModel.confirmRegeneration() },
            onRetryRead = viewModel::retryCalendarConflict,
            onRetryGeneration = viewModel::retryGeneration,
            onManual = { id ->
                val ordinal = state.source?.ordinal
                viewModel.cancelCalendarConflict()
                if (ordinal != null && viewModel.selectPlan(ordinal)) {
                    viewModel.selectFailedSession(id)
                    if (viewModel.startManualMove()) nav.go(Routes.ADJUST)
                }
            },
            onSettings = { openAppSettings(context) },
            onClose = ::closeReview,
        )
    }
    val examChange by viewModel.examChange.collectAsStateWithLifecycle()
    // The plan whose 자가 진단 preview is shown on the calendar, to return to afterwards.
    var reassessReturn by rememberSaveable { mutableStateOf<Int?>(null) }
    fun finishReassessPreview() {
        val ordinal = reassessReturn
        val saved = (reassessment as? ReassessmentState.Done)?.save == MoveSave.Saved
        if (viewModel.closeReassessment() || reassessment == null) {
            reassessReturn = null
            if (ordinal != null && viewModel.plans.value.any { it.ordinal == ordinal }) nav.go(Routes.planDetail(ordinal))
            if (saved) viewModel.calendarHome.complete(CalendarSuccess.StudyReassigned)
        }
    }
    if (reassessReturn != null) when (val state = reassessment) {
        is ReassessmentState.Done -> AlertDialog(
            onDismissRequest = {},
            confirmButton = { TextButton(onClick = ::finishReassessPreview, enabled = state.save != MoveSave.Saving) { Text("확인") } },
            dismissButton = if (state.save == MoveSave.Unsaved) ({ TextButton(onClick = viewModel::retrySave) { Text("다시 저장하기") } }) else null,
            title = { Text("자가 진단을 반영했어요") },
            text = {
                Text((if (state.preview.timeAdjustment == null) reassessmentChangedText(changedPieces(state.preview).size)
                    else "남은 공부 시간을 ${state.preview.totalMinutes}분으로 줄였어요") + ". " + when (state.save) {
                    MoveSave.Saving -> "기기에 저장하는 중이에요."
                    MoveSave.Saved -> "기기에 저장했어요."
                    MoveSave.Unsaved -> "기기에 저장하지 못했어요. 다시 저장해 주세요."
                })
            },
        )
        is ReassessmentState.Stopped, is ReassessmentState.Invalid -> AlertDialog(
            onDismissRequest = ::finishReassessPreview,
            confirmButton = { TextButton(onClick = ::finishReassessPreview) { Text("확인") } },
            title = { Text("자가 진단을 반영하지 못했어요") },
            text = {
                Text(when (state) {
                    is ReassessmentState.Stopped -> reassessmentStopText(state).let { "${it.first}. ${it.second}" }
                    is ReassessmentState.Invalid -> state.message
                    else -> ""
                })
            },
        )
        null -> LaunchedEffect(Unit) { reassessReturn = null }
        else -> Unit
    }
    val sessionDeletion by viewModel.sessionDeletion.collectAsStateWithLifecycle()
    val deletionsSending by viewModel.deletionsSending.collectAsStateWithLifecycle()
    val pendingPlanDeletion by viewModel.pendingPlanDeletion.collectAsStateWithLifecycle()
    val sessionEditNotice by viewModel.sessionEditNotice.collectAsStateWithLifecycle()
    val sessionAdd by viewModel.sessionAdd.collectAsStateWithLifecycle()
    var addSessionDay by rememberSaveable { mutableStateOf<Long?>(null) }
    // Set for the rest of a partly session; null for an ordinary 학습 일정 추가.
    var addSessionPrefill by remember { mutableStateOf<SessionDraft?>(null) }
    LaunchedEffect(sessionAdd) {
        val done = sessionAdd as? SessionAddState.Done ?: return@LaunchedEffect
        addSessionDay = null
        addSessionPrefill = null
        viewModel.closeSessionAdd()
        viewModel.calendarHome.show(CalendarView.Week, done.start.toLocalDate())
        viewModel.calendarHome.spotlight = done.ordinal to done.scheduleId
        viewModel.calendarHome.complete(CalendarSuccess.SessionAdded)
    }
    addSessionDay?.let { day ->
        val editable = viewModel.sessionEditablePlans()
        if (editable.isEmpty()) addSessionDay = null
        else AddSessionDialog(editable, java.time.LocalDate.ofEpochDay(day), sessionAdd,
            onSubmit = { draft, outside, overlap -> viewModel.addSession(draft, outside, overlap) },
            onDismiss = { addSessionDay = null; addSessionPrefill = null; viewModel.closeSessionAdd() },
            initial = addSessionPrefill,
            title = if (addSessionPrefill != null) "남은 공부 이어서 하기" else "학습 일정 추가")
    }
    // Returning from the generated summary deletes the candidate and reopens the held preferences.
    LaunchedEffect(deletion) {
        val done = deletion?.takeIf { it.status == PlanDeletionStatus.Deleted } ?: return@LaunchedEffect
        if (previewedNewPlan == done.ordinal) {
            previewedNewPlan = null
            viewModel.calendarHome.newPlan = null
            viewModel.dismissDeletionNotice()
            if (viewModel.reopenInputsAfterNewPlanDeleted() && !nav.popBackStack(Routes.AVAILABILITY, false))
                nav.resumeCreation(CreationStep.AVAILABILITY)
        }
    }
    // The plan detail to return to once an exam preview shown on the calendar ends.
    var examReturn by rememberSaveable { mutableStateOf<Int?>(null) }
    val examPreviewState = (examChange as? ExamChangeState.Preview)
        ?: (examChange as? ExamChangeState.Saving)?.preview
    LaunchedEffect(examPreviewState?.preview) {
        val shown = examPreviewState ?: return@LaunchedEffect
        if (examReturn == shown.ordinal) return@LaunchedEffect
        examReturn = shown.ordinal
        nav.go("allocation-comparison/exam")
    }
    fun finishExamChange() {
        val ordinal = examReturn
        val done = examChange as? ExamChangeState.Done
        viewModel.closeExamChange()
        examReturn = null
        if (ordinal != null && viewModel.plans.value.any { it.ordinal == ordinal }) nav.go(Routes.planDetail(ordinal))
        if (done != null) viewModel.calendarHome.complete(
            when (done.kind) {
                PlanEditKind.Remaining -> CalendarSuccess.StudyReassigned
                PlanEditKind.ExamDate -> CalendarSuccess.ExamChanged
                PlanEditKind.StudyTimes -> CalendarSuccess.PlanUpdated
            })
    }
    when (val state = examChange) {
        is ExamChangeState.Done -> AlertDialog(
            onDismissRequest = ::finishExamChange,
            confirmButton = { TextButton(onClick = ::finishExamChange) { Text("확인") } },
            title = { Text(when (state.kind) {
                PlanEditKind.Remaining -> "남은 공부를 다시 배치했어요"
                PlanEditKind.StudyTimes -> "공부 시간을 변경했어요"
                PlanEditKind.ExamDate -> "시험일을 변경했어요"
            }) },
            text = {
                Text(if (state.kind == PlanEditKind.StudyTimes) studyTimeDoneMessage(state.placed)
                else if (state.kind == PlanEditKind.Remaining) "남은 공부를 일정 ${state.placed}개로 배치했어요."
                else "새 시험일은 ${calendarLongDate(state.examDate)}이에요." +
                    (if (state.placed > 0) " 학습 일정 ${state.placed}개를 새 시험일 전으로 옮겼어요." else "") +
                    (if (state.kept > 0) " $ExamKeptNotice" else ""))
            },
        )
        is ExamChangeState.Failed -> AlertDialog(
            onDismissRequest = ::finishExamChange,
            confirmButton = { TextButton(onClick = ::finishExamChange) { Text("확인") } },
            title = { Text(when (state.kind) {
                PlanEditKind.Remaining -> "남은 공부를 다시 배치하지 못했어요"
                PlanEditKind.StudyTimes -> "공부 시간을 바꾸지 못했어요"
                PlanEditKind.ExamDate -> "시험일을 바꾸지 못했어요"
            }) },
            text = { Text(state.message) },
        )
        else -> Unit
    }
    val requestingPermission = calendarExport?.phase == CalendarExportPhase.RequestingPermission
    LaunchedEffect(requestingPermission) {
        if (!requestingPermission) return@LaunchedEffect
        if (CalendarAccess.EXPORT.isGranted(context)) viewModel.onCalendarPermission(true)
        else if (viewModel.calendarPermissionPrompted()) exportPermissionLauncher.launch(CalendarAccess.EXPORT.permissions.toTypedArray())
    }
    val requestingReadPermission = calendarRead == CalendarReadState.RequestingPermission
    LaunchedEffect(requestingReadPermission) {
        if (!requestingReadPermission) return@LaunchedEffect
        if (CalendarAccess.READ.isGranted(context)) viewModel.onCalendarReadPermission(true)
        else if (viewModel.calendarReadPermissionPrompted()) readPermissionLauncher.launch(CalendarAccess.READ.permissions.single())
    }
    calendarExport?.takeIf { calendarConflict == null }?.let { state ->
        CalendarExportDialog(
            state = state,
            onChoose = viewModel::chooseCalendar,
            onReview = viewModel::reviewCalendarExport,
            onChooseAnother = viewModel::chooseAnotherCalendar,
            onConfirm = { viewModel.confirmCalendarExport() },
            onOpenSettings = { openAppSettings(context) },
            onClose = viewModel::closeCalendarExport,
        )
    }

    LaunchedEffect(viewModel.calendarHome.view, viewModel.calendarHome.anchor) {
        viewModel.updateCalendarDisplay(CalendarAccess.READ.isGranted(context))
    }
    // Both destinations share the calendar UI; the preview keeps the summary on its back stack.
    @Composable
    fun CalendarPage(onNewPlanBack: (() -> Unit)? = null, onNewPlanConfirmed: (() -> Unit)? = null) {
            val conflictBatch by viewModel.conflictBatch.collectAsStateWithLifecycle()
            val plans by viewModel.plans.collectAsStateWithLifecycle()
            val savedPlans by viewModel.savedPlans.collectAsStateWithLifecycle()
            val phoneDisplay by viewModel.calendarDisplay.display.collectAsStateWithLifecycle()
            val evaluatorPanel = evaluator?.panel?.collectAsStateWithLifecycle()?.value
            var evaluatorOpen by rememberSaveable { mutableStateOf(false) }
            val homeAdjustment by viewModel.adjustment.collectAsStateWithLifecycle()
            HomeScreen(
                calendar = viewModel.calendarHome,
                completionAllowed = currentEntry?.destination?.route == Routes.HOME && addSessionDay == null &&
                    examChange !is ExamChangeState.Done && examChange !is ExamChangeState.Failed &&
                    !(reassessReturn != null && (reassessment is ReassessmentState.Done || reassessment is ReassessmentState.Stopped || reassessment is ReassessmentState.Invalid)),
                currentDate = viewModel::currentLocalDate,
                // A plan waiting out its undo, or being deleted after it, is hidden everywhere on the calendar.
                plans = plans.filter { it.ordinal != pendingPlanDeletion &&
                    !(deletion?.ordinal == it.ordinal && deletion?.status == PlanDeletionStatus.Deleting) },
                deletedPlan = pendingPlanDeletion != null,
                onUndoPlanDelete = viewModel::undoPlanDeletion,
                savedPlans = savedPlans,
                storage = planStorage,
                hasDraft = committedDraft != null,
                onResume = ::resumeDraft,
                onCreate = ::createPlan,
                onAdjust = { nav.fromHome(Routes.PLAN_LIST) },
                onReloadPlan = { ordinal -> if (viewModel.selectPlan(ordinal)) viewModel.reloadPlan(fromAdjustment = false) },
                onOpenPlan = { ordinal ->
                    viewModel.openSavedPlan(ordinal)
                    nav.go(Routes.planDetail(ordinal))
                },
                onRetryLoad = viewModel::retryLoad,
                onRetrySave = viewModel::retrySave,
                conflictNotices = {
                    val failures = notices.values.mapNotNull { it.recovery }
                    HomeCalendarNotice(failures.firstOrNull { it == CalendarReadOutcome.PermissionMissing } ?: failures.firstOrNull(),
                        storage == PlanStorage.Ready) { viewModel.requestNoticeCheck() }
                },
                phoneDisplay = phoneDisplay,
                notices = notices,
                onEvaluator = evaluatorPanel?.let { { evaluatorOpen = true } },
                onOpenEntry = ::openCalendarEntry,
                onDiagnose = { ordinal ->
                    viewModel.startReassessment(ordinal).also { if (it) nav.go(Routes.REASSESSMENT) }
                },
                diagnosisBlockReason = viewModel::reassessmentBlockReason,
                onSearch = { nav.go(Routes.CALENDAR_SEARCH) },
                onSettings = { nav.go(Routes.SETTINGS) },
                onOverview = {
                    overviewFilter = null
                    overviewExpanded = false
                    nav.go(Routes.ACTIVE_OVERVIEW)
                },
                currentMinute = viewModel::currentLocalDateTime,
                adjustment = homeAdjustment,
                reviewingMove = manualReview != null,
                onMoveSubmit = viewModel::moveFromCalendar,
                onTimeEditsApply = { sources, edits, accept -> viewModel.applyCalendarTimeEdits(sources, edits, accept) },
                conflictBatch = conflictBatch, onBatchStart = viewModel::startConflictBatch,
                onBatchConfirm = { viewModel.confirmConflictBatch() }, onBatchClose = viewModel::closeConflictBatch,
                onBatchRetry = { viewModel.conflictBatch.value?.targets?.toList()?.let(viewModel::startConflictBatch) },
                onBatchPermission = { viewModel.requestNoticeCheck() },
                onBatchStage = viewModel::stageConflictBatch,
                onBatchConsent = { viewModel.confirmConflictBatch(true) },
                onBatchDismissConsent = viewModel::dismissConflictBatchConsent,
                onMoveConfirmOutside = { viewModel.confirmOutsideAvailability() },
                onMoveRecheck = { viewModel.submitManualMove() },
                onMoveRetry = viewModel::retryAdjustment,
                onMoveCancel = viewModel::cancelManualMove,
                onMoveClosed = viewModel::dismissAutoMove,
                onReturnToSession = { ordinal, id -> nav.go("session/$ordinal/${Uri.encode(id)}") },
                onReturnToPlan = { routes -> routes.forEach { nav.go(it) } },
                deletedSession = sessionDeletion?.let { it.ordinal to it.scheduleId },
                sendingDeletions = deletionsSending.mapTo(mutableSetOf()) { it.ordinal to it.scheduleId },
                onUndoDelete = viewModel::undoSessionDeletion,
                editNotice = sessionEditNotice,
                onDismissEditNotice = viewModel::dismissSessionEditNotice,
                onQuickReport = { changes -> viewModel.confirmTodayCheckIns(changes) },
                canReport = viewModel::canReport,
                onAddSession = if (viewModel.sessionEditablePlans().isNotEmpty()) ({ date -> addSessionDay = date.toEpochDay() }) else null,
                newPlan = viewModel.calendarHome.newPlan?.let { ordinal ->
                    plans.firstOrNull { it.ordinal == ordinal }?.let { plan ->
                        val sessions = com.swpp.licenseplanner.domain.PlanGrouping.sessions(plan.current.schedules).filterNot { it.isExternal }
                        CalendarNewPlanPreview(ordinal, sessions.size, sessions.sumOf { it.durationMinutes },
                            sessions.firstOrNull()?.start?.toLocalDate(),
                            WireDateTime.parseOrNull(plan.original.examDate)?.toLocalDate(),
                            deleting = false,
                            error = null,
                            onConfirm = { viewModel.calendarHome.newPlan = null; previewedNewPlan = null;
                                viewModel.calendarHome.complete(CalendarSuccess.PlanCreated); onNewPlanConfirmed?.invoke() },
                            name = plan.displayName,
                            certificationName = Certifications.nameFor(plan.original.certificationId),
                            onBack = onNewPlanBack, agentSummary = plan.current.commentSummary)
                    }
                },
                examPreview = reassessReturn?.let { ordinal ->
                    val state = reassessment
                    val preview = (state as? ReassessmentState.Preview)?.preview ?: (state as? ReassessmentState.Committing)?.preview
                    preview?.let {
                        val changed = changedPieces(it)
                        val exam = viewModel.plans.value.firstOrNull { plan -> plan.ordinal == ordinal }
                            ?.let { plan -> WireDateTime.parseOrNull(plan.original.examDate)?.toLocalDate() } ?: viewModel.currentLocalDate()
                        CalendarExamPreview(ordinal, it.rows, changed.map { piece -> piece.second.scheduleId }.toSet(), exam, exam,
                            changed.size, 0, saving = state is ReassessmentState.Committing,
                            onApply = { viewModel.confirmReassessment() }, onCancel = ::finishReassessPreview, remaining = true,
                            eyebrow = "자가 진단 반영 미리보기",
                            summary = (if (it.timeAdjustment == null) "새 진단 점수에 맞춰 남은 공부 일정 ${changed.size}개의 주제를 바꿔요."
                                else "새 진단 점수에 맞춰 남은 공부를 ${it.totalMinutes}분으로 줄이고 주제를 바꿔요."),
                            agentSummary = it.rationale,
                            applyLabel = "이대로 바꾸기", cancelLabel = "바꾸지 않기")
                    }
                } ?: examPreviewState?.let { shown ->
                    val before = viewModel.plans.value.firstOrNull { it.ordinal == shown.ordinal }
                        ?.let { WireDateTime.parseOrNull(it.original.examDate)?.toLocalDate() } ?: shown.examDate
                    CalendarExamPreview(shown.ordinal, shown.preview.rows, shown.preview.placements.map { it.scheduleId }.toSet(),
                        before, shown.examDate, shown.moved.size, shown.preview.shortened.size,
                        saving = examChange is ExamChangeState.Saving,
                        onApply = { viewModel.applyExamChange() }, onCancel = ::finishExamChange,
                        remaining = shown.kind != PlanEditKind.ExamDate, kept = shown.split.keep.size,
                        eyebrow = StudyTimePreviewEyebrow.takeIf { shown.kind == PlanEditKind.StudyTimes },
                        summary = studyTimePreviewSummary(shown.moved.size, shown.preview.placements.size)
                            .takeIf { shown.kind == PlanEditKind.StudyTimes },
                        agentSummary = shown.preview.summary)
                },
            )
            val reportPrompt = evaluator?.reportPrompt?.collectAsStateWithLifecycle()?.value == true
            if (evaluator != null && evaluatorOpen && evaluatorPanel != null) {
                EvaluatorDialog(
                    panel = evaluatorPanel,
                    onUsageDiagnostics = { enabled -> evaluator.setUsageDiagnostics(enabled) },
                    onClose = {
                        evaluator.closeProblemReport()
                        evaluatorOpen = false
                    },
                    pendingReports = {
                        PendingReportsSection(evaluatorPanel.pendingReports, evaluator::sendReports, evaluator::discardReports)
                    },
                    problemReport = {
                        ProblemReportSection(
                            state = evaluatorPanel.problemReport,
                            onStart = evaluator::startProblemReport,
                            onOpen = evaluator::openReportForm,
                            onClose = evaluator::closeProblemReport,
                        )
                    },
                    extras = evaluatorExtras,
                )
            } else if (evaluator != null && reportPrompt && evaluatorPanel != null) {
                PendingReportsDialog(
                    state = evaluatorPanel.pendingReports,
                    onSend = evaluator::sendReports,
                    onDiscard = evaluator::discardReports,
                    onClose = evaluator::closeReportPrompt,
                )
            }
    }
    Box(Modifier.fillMaxSize()) {
    NavHost(navController = nav, startDestination = Routes.HOME) {
        composable(Routes.HOME) { CalendarPage() }
        screen(nav, Routes.GENERATED_PREVIEW, calendarMotion = context.contentResolver) { entry ->
            val previewOrdinal = viewModel.calendarHome.newPlan
            LaunchedEffect(previewOrdinal) {
                if (previewOrdinal == null && nav.currentBackStackEntry === entry) nav.goBackAfterResume(entry)
            }
            CalendarPage(onNewPlanBack = {
                if (nav.canGoBack(entry)) {
                    viewModel.calendarHome.newPlan = null
                    previewedNewPlan = null
                    nav.goBack(entry)
                }
            }, onNewPlanConfirmed = { nav.popBackStack(Routes.HOME, false) })
        }
        screen(nav, Routes.SETTINGS, calendarMotion = context.contentResolver) { entry ->
            val display by viewModel.calendarDisplay.display.collectAsStateWithLifecycle()
            val sync by viewModel.calendarSync.collectAsStateWithLifecycle()
            var colorsChanged by rememberSaveable { mutableStateOf(false) }
            val syncPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { viewModel.openCalendarSync() }
            CalendarSettingsScreen(display, onBack = {
                if (nav.canGoBack(entry)) {
                    viewModel.calendarHome.settingsDrawerReturn = true
                    nav.goBack(entry)
                    if (colorsChanged) viewModel.calendarHome.complete(CalendarSuccess.SettingsSaved)
                }
            }, onRefresh = viewModel::openCalendarSync, onPermissions = { openAppSettings(context) }, sync = sync,
                onToggleCalendar = viewModel::toggleSyncCalendar, onCancelSync = viewModel::closeCalendarSync,
                onConfirmSync = viewModel::confirmCalendarSync, onRetrySync = viewModel::openCalendarSync,
                onSyncPermission = { syncPermission.launch(CalendarAccess.READ.permissions.single()) },
                onColorChange = { key, argb -> com.swpp.licenseplanner.ui.theme.ScheduleColors.save(context, key, argb); colorsChanged = true },
                onResetColors = { com.swpp.licenseplanner.ui.theme.ScheduleColors.reset(context); colorsChanged = true })
        }
        screen(nav, Routes.CALENDAR_SEARCH, calendarMotion = context.contentResolver) { entry ->
            val plans by viewModel.plans.collectAsStateWithLifecycle()
            val display by viewModel.calendarDisplay.display.collectAsStateWithLifecycle()
            CalendarSearchScreen(viewModel.calendarHome, viewModel::currentLocalDate, plans, notices, display,
                onEntry = ::openCalendarEntry, onBack = { nav.goBack(entry) })
        }
        screen(nav, Routes.PHONE_EVENT, listOf(navArgument(Routes.EVENT_KEY) { type = NavType.StringType }),
            calendarMotion = context.contentResolver) { entry ->
            val display by viewModel.calendarDisplay.display.collectAsStateWithLifecycle()
            PhoneEventDetailScreen(entry.arguments?.getString(Routes.EVENT_KEY).orEmpty(), display) { nav.goBack(entry) }
        }
        screen(nav, Routes.SESSION, listOf(
            navArgument(Routes.PLAN_ORDINAL) { type = NavType.IntType },
            navArgument(Routes.SCHEDULE_ID) { type = NavType.StringType },
        ), calendarMotion = context.contentResolver) { entry ->
            val ordinal = entry.arguments?.getInt(Routes.PLAN_ORDINAL) ?: return@screen
            val scheduleId = entry.arguments?.getString(Routes.SCHEDULE_ID) ?: return@screen
            val plans by viewModel.plans.collectAsStateWithLifecycle()
            val savedPlans by viewModel.savedPlans.collectAsStateWithLifecycle()
            val editor by viewModel.checkIn.collectAsStateWithLifecycle()
            val plan = plans.firstOrNull { it.ordinal == ordinal }
            val current = editor?.takeIf { it.planOrdinal == ordinal && it.scheduleId == scheduleId }
            LaunchedEffect(current?.save, current?.followUp) {
                if (current?.save == CheckInSave.Saved && current.followUp == null) viewModel.closeCheckIn()
            }
            if (plan != null && current != null) {
                StudyCheckInScreen(
                    plan = plan,
                    editor = current,
                    onStatus = viewModel::chooseCheckInStatus,
                    onPercent = viewModel::setCheckInPercent,
                    onPercentConfirmed = viewModel::confirmCheckInPercent,
                    onPercentText = viewModel::setCheckInPercentText,
                    onSave = { viewModel.saveCheckIn() },
                    onRetrySave = viewModel::retrySave,
                    onClose = { if (nav.canGoBack(entry)) viewModel.closeCheckIn() },
                    onFollowUp = {
                        if (nav.canGoBack(entry) && viewModel.startCheckInFollowUp()) {
                            nav.go("${Routes.REMAINING_STUDY}?${Routes.FROM_SESSION}=true")
                        }
                    },
                    fromSession = true,
                )
            } else {
                val sessions = remember(plan?.current) { PlanGrouping.sessions(plan?.current?.schedules.orEmpty()) }
                val receipt = viewModel.calendarHome.followUpReturn
                    ?.takeIf { it.ordinal == ordinal && it.source.scheduleId == scheduleId && plan != null }
                val savedPlan = savedPlans.firstOrNull { it.ordinal == ordinal }
                val report = plan?.checkIns?.get(scheduleId)
                val replacement = receipt?.let { placed ->
                    sessions.firstOrNull { it.scheduleId == placed.replacementId &&
                        savedPlan?.isStudy(placed.replacementId) == true }
                }
                // The same conflicts as the calendar: notices, other shown plans and shown phone events.
                val display by viewModel.calendarDisplay.display.collectAsStateWithLifecycle()
                val hidden = viewModel.calendarHome.hiddenPlans
                val shown = remember(plans, hidden) { plans.filter { it.ordinal !in hidden } }
                val phone = (display as? CalendarDisplay.Ready)?.events.orEmpty()
                val listed = remember(shown, notices, phone) { calendarEntries(shown, notices, phone) }
                val conflictDate = viewModel.currentLocalDate()
                val conflict = remember(listed, ordinal, scheduleId, conflictDate) {
                    // Keep today's ended overlaps visible when opening from today's summary.
                    calendarConflicts(listed, conflictDate.atStartOfDay())
                        .firstOrNull { it.entry.planOrdinal == ordinal && it.entry.id == scheduleId }
                }
                var fixSearching by remember(ordinal, scheduleId) { mutableStateOf(false) }
                var fixMessage by remember(ordinal, scheduleId) { mutableStateOf<String?>(null) }
                val fixScope = rememberCoroutineScope()
                fun openOnCalendar(start: java.time.LocalDateTime?) {
                    viewModel.calendarHome.pendingMove = CalendarMoveRequest(ordinal, scheduleId, start)
                    nav.popBackStack(Routes.HOME, inclusive = false)
                }
                val fix = ConflictFixUi(
                    canMove = conflict != null && canStartCalendarMove(conflict.entry, plan, viewModel.currentLocalDateTime()) &&
                        (storage == PlanStorage.Ready || storage == PlanStorage.Saving),
                    searching = fixSearching,
                    message = fixMessage,
                    onManual = { if (nav.canGoBack(entry)) openOnCalendar(null) },
                    onAuto = {
                        fixSearching = true
                        fixMessage = null
                        fixScope.launch {
                            val result = try {
                                viewModel.searchAutoMove(ordinal, scheduleId)
                            } finally {
                                fixSearching = false
                            }
                            when (result) {
                                is CalendarAutoFix.Suggested ->
                                    if (nav.canGoBack(entry)) openOnCalendar(result.start) else viewModel.dismissAutoMove()
                                CalendarAutoFix.NoTime -> fixMessage = "시험일 전까지 옮길 빈 시간을 찾지 못했어요. 직접 수정해 주세요."
                                CalendarAutoFix.Unavailable -> fixMessage = "지금은 이 학습 일정을 옮길 수 없어요."
                            }
                        }
                    },
                    // Only a calendar conflict notice can be kept; overlaps with other plans are moved.
                    onKeep = conflict?.takeIf { notices[ordinal]?.conflicts?.matches?.any { match -> match.target.scheduleId == scheduleId } == true }
                        ?.let { { viewModel.keepCurrentConflict(ordinal, scheduleId); Unit } },
                )
                val movable = listed.firstOrNull { it.planOrdinal == ordinal && it.id == scheduleId }
                    ?.let { canStartCalendarMove(it, plan, viewModel.currentLocalDateTime()) &&
                        (storage == PlanStorage.Ready || storage == PlanStorage.Saving) } == true
                // One exposure each time the enabled automatic action is shown for a newly opened detail.
                val autoShown = movable || fix.canMove
                LaunchedEffect(ordinal, scheduleId, autoShown) { if (autoShown) viewModel.autoMoveShown() }
                SessionDetailScreen(
                    reminder = { com.swpp.licenseplanner.ui.screens.StudyReminderSetting(ordinal, scheduleId,
                        enabled = plan != null && plan.isStudy(scheduleId) && storage == PlanStorage.Ready) },
                    conflict = conflict,
                    conflictFix = fix,
                    ordinal = ordinal,
                    planName = plan?.displayName,
                    certificationId = plan?.original?.certificationId,
                    session = sessions.firstOrNull { it.scheduleId == scheduleId && !it.isExternal } ?: receipt?.source,
                    report = report,
                    canReport = viewModel.canReport(ordinal, scheduleId),
                    unsaved = report != savedPlan?.checkIns?.get(scheduleId),
                    replacement = replacement,
                    storage = storage,
                    onReport = { viewModel.startCheckIn(ordinal, scheduleId) },
                    onRetryLoad = viewModel::retryLoad,
                    onRetrySave = viewModel::retrySave,
                    onBack = { nav.goBack(entry) },
                    onRecord = { percent -> viewModel.quickCheckIn(ordinal, scheduleId, percent) },
                    onEditTime = if (movable) ({ if (nav.canGoBack(entry)) openOnCalendar(null) }) else null,
                    onAutoMove = if (movable) fix.onAuto else null,
                    autoMoving = fixSearching,
                    autoMessage = fixMessage.takeIf { conflict == null },
                    started = (sessions.firstOrNull { it.scheduleId == scheduleId && !it.isExternal } ?: receipt?.source)
                        ?.let { it.start.toLocalDate() < viewModel.currentLocalDateTime().toLocalDate() } ?: true,
                    followUpMinutes = viewModel.followUpMinutes(ordinal, scheduleId),
                    onFollowUp = {
                        fixScope.launch {
                            viewModel.followUpDraft(ordinal, scheduleId)?.let { draft ->
                                addSessionPrefill = draft
                                addSessionDay = draft.start.toLocalDate().toEpochDay()
                            }
                        }
                    },
                    onDelete = if (viewModel.canOfferSessionDeletion(ordinal, scheduleId)) ({
                        val title = sessions.firstOrNull { it.scheduleId == scheduleId }?.topic?.ifBlank { null } ?: "학습 일정"
                        if (viewModel.deleteSession(ordinal, scheduleId, title)) nav.goBack(entry)
                    }) else null,
                )
            }
        }
        screen(nav, Routes.PLAN_LIST) { entry ->
            val plans by viewModel.plans.collectAsStateWithLifecycle()
            val savedPlans by viewModel.savedPlans.collectAsStateWithLifecycle()
            fun back() {
                if (!nav.canGoBack(entry)) return
                viewModel.dismissDeletionNotice()
                nav.goBack(entry)
            }
            BackHandler(onBack = ::back)
            PlanListScreen(
                plans = plans,
                savedPlans = savedPlans,
                storage = planStorage,
                onOpen = { ordinal ->
                    viewModel.dismissDeletionNotice()
                    viewModel.openSavedPlan(ordinal)
                    nav.go(Routes.planDetail(ordinal))
                },
                onCreate = { viewModel.dismissDeletionNotice(); createPlan() },
                onBack = ::back,
                onRetryLoad = viewModel::retryLoad,
                onRetrySave = viewModel::retrySave,
                conflictNotices = noticeCounts,
                deletionNotice = deletion?.status == PlanDeletionStatus.Deleted,
            )
        }
        screen(nav, Routes.ADJUST) { entry ->
            val plans by viewModel.plans.collectAsStateWithLifecycle()
            val savedPlans by viewModel.savedPlans.collectAsStateWithLifecycle()
            val selection by viewModel.adjustment.collectAsStateWithLifecycle()
            val manualSending by viewModel.manualMoveSending.collectAsStateWithLifecycle()
            val plan = plans.firstOrNull { it.ordinal == selection.planOrdinal }
            if (plan == null) {
                LaunchedEffect(entry) { nav.goBackAfterResume(entry) }
            } else {
                var resetApproval by remember { mutableStateOf<com.swpp.licenseplanner.ui.screens.CalendarReportResetConsent?>(null) }
                var resetPrompt by remember(plan, selection.manual?.newStart, freeTimeSearch?.selected) {
                    mutableStateOf<com.swpp.licenseplanner.ui.screens.CalendarReportResetPrompt?>(null)
                }
                fun withMoveResetWarning(target: String?, start: java.time.LocalDateTime?, proceed: () -> Unit) {
                    val consent = if (target != null && start != null)
                        com.swpp.licenseplanner.ui.screens.calendarReportResetConsent(listOf(plan),
                            listOf(com.swpp.licenseplanner.domain.CalendarTimeEdit(plan.ordinal, target, start)),
                            viewModel.currentLocalDateTime().toLocalDate()) else null
                    if (consent != null && consent != resetApproval)
                        resetPrompt = com.swpp.licenseplanner.ui.screens.CalendarReportResetPrompt(consent, proceed)
                    else proceed()
                }
                resetPrompt?.let { prompt -> com.swpp.licenseplanner.ui.screens.CalendarReportResetDialog(prompt.consent.count,
                    onCancel = { resetPrompt = null }, onMove = {
                        val pending = resetPrompt
                        resetPrompt = null
                        if (pending != null) {
                            resetApproval = pending.consent
                            pending.proceed()
                        }
                    }) }
                // Going back leaves the flow; a check-in or the chosen-time editor opened from here does not.
                fun leave() {
                    if (!nav.canGoBack(entry)) return
                    val saved = (selection.state as? AdjustmentState.Success)?.save == MoveSave.Saved
                    viewModel.leaveAdjustment()
                    nav.goBack(entry)
                    if (saved) viewModel.calendarHome.complete(CalendarSuccess.ScheduleAdjusted)
                }
                BackHandler(onBack = ::leave)
                PlanAdjustmentScreen(
                    plan = plan,
                    selection = selection,
                    storage = planStorage,
                    onSelect = viewModel::selectFailedSession,
                    onClearSelection = viewModel::clearFailedSession,
                    onSubmit = { viewModel.submitAdjustment() },
                    onRetry = viewModel::retryAdjustment,
                    onReload = { viewModel.reloadPlan() },
                    onBack = ::leave,
                    onList = {
                        val saved = (selection.state as? AdjustmentState.Success)?.save == MoveSave.Saved
                        viewModel.leaveAdjustment()
                        nav.popBackStack(Routes.HOME, false)
                        if (saved) viewModel.calendarHome.complete(CalendarSuccess.ScheduleAdjusted)
                    },
                    onCreate = ::createPlan,
                    onRetrySave = viewModel::retrySave,
                    freeTimeSearch = freeTimeSearch,
                    canSearchFreeTime = viewModel.canSearchFreeTime(),
                    onSearchFreeTime = { viewModel.startFreeTimeSearch() },
                    onFreeTimeSelect = viewModel::selectFreeTime,
                    onFreeTimeConfirm = {
                        val search = freeTimeSearch
                        val suggestion = search?.selected?.let { search.suggestions.getOrNull(it) }
                        withMoveResetWarning(search?.targetId, suggestion?.start) { viewModel.confirmFreeTime() }
                    },
                    onFreeTimeManual = { viewModel.chooseTimeManually() },
                    onFreeTimeRetry = viewModel::retryFreeTimeSearch,
                    onFreeTimeBack = viewModel::cancelFreeTimeSearch,
                    onManual = { viewModel.startManualMove() },
                    onManualPick = viewModel::setManualStart,
                    onManualSubmit = { withMoveResetWarning(selection.failedScheduleId, selection.manual?.newStart) { viewModel.submitManualMove() } },
                    onManualConfirm = { viewModel.confirmOutsideAvailability() },
                    onManualRevise = viewModel::reviseManualMove,
                    onManualCancel = viewModel::cancelManualMove,
                    checkIns = checkInRows(viewModel, nav, plan, plans, savedPlans, storage),
                    manualSending = manualSending,
                    // Leaving closes only the editor; the adjustment view then asks for a reload.
                    onManualStopWaiting = { if (nav.canGoBack(entry)) viewModel.stopWaitingForManualMove() },
                    conflictNotices = { selectedNotices(plan.ordinal) },
                )
            }
        }
        // The top-bar back, like system back, returns home from the first input step.
        screen(nav, Routes.CERTIFICATION) { entry ->
            BackHandler { leaveCreation(entry) }
            CertificationScreen(form, viewModel::selectCertification, onBack = { leaveCreation(entry) },
                onClose = { closeCreation(entry) }, onContinue = {
                    viewModel.reachCreationStep(CreationStep.LEVEL)
                    nav.go(Routes.LEVEL)
                })
        }
        screen(nav, Routes.DATES) { entry ->
            DatesScreen(
                form = form,
                today = viewModel.currentLocalDate(),
                onStartChange = viewModel::setPreparationStart,
                onExamChange = viewModel::setExamDate,
                onBack = { nav.goBack(entry) },
                onContinue = { viewModel.reachCreationStep(CreationStep.AVAILABILITY); nav.go(Routes.AVAILABILITY) },
                onClose = { closeCreation(entry) },
            )
        }
        screen(nav, Routes.LEVEL) { entry ->
            LevelScreen(form, viewModel::setLevel, onBack = { nav.goBack(entry) }, onClose = { closeCreation(entry) }, onContinue = {
                viewModel.showQuestion(0)
                viewModel.reachCreationStep(CreationStep.QUESTIONS)
                nav.go(Routes.QUESTIONS)
            })
        }
        screen(nav, Routes.QUESTIONS) { entry ->
            val restoredAnswers by viewModel.restoredInputAnswers.collectAsStateWithLifecycle()
            QuestionsScreen(
                form = form,
                loadState = questionLoad,
                index = questionIndex,
                onShowQuestion = { nav.canGoBack(entry) && viewModel.showQuestion(it) },
                onLoad = viewModel::loadQuestions,
                onAnswer = viewModel::answer,
                onExit = { nav.goBack(entry, Routes.LEVEL) },
                onFinished = { viewModel.reachCreationStep(CreationStep.RESULTS); nav.go(Routes.RESULTS) },
                onClose = { closeCreation(entry) },
                restoredAnswers = restoredAnswers,
            )
        }
        screen(nav, Routes.RESULTS) { entry ->
            ResultsScreen(form, onBack = { nav.goBack(entry) }, onClose = { closeCreation(entry) }, onContinue = {
                viewModel.reachCreationStep(CreationStep.DATES)
                nav.go(Routes.DATES)
            })
        }
        screen(nav, Routes.AVAILABILITY) { entry ->
            LaunchedEffect(form.preparationStart, form.examDate) { viewModel.refreshAvailabilityCalendar() }
            val existingPlans by viewModel.plans.collectAsStateWithLifecycle()
            val generation by viewModel.generation.collectAsStateWithLifecycle()
            val availabilityWeek by viewModel.availabilityWeek.collectAsStateWithLifecycle()
            val inputEditSource by viewModel.inputEditSource.collectAsStateWithLifecycle()
            AvailabilityScreen(
                form = form,
                existingBusy = com.swpp.licenseplanner.domain.availabilityBusy(form.busySchedules, existingPlans, viewModel.calendarHome.hiddenPlans),
                selectedWeek = availabilityWeek,
                generating = generation == GenerationState.Loading,
                plansSaved = storage == PlanStorage.Ready,
                calendarRead = calendarRead,
                actions = AvailabilityActions(
                    onCapture = viewModel::captureWindow,
                    onApply = viewModel::applyWindowToDays,
                    onRemove = viewModel::removeWindow,
                    onShowWeek = { viewModel.showAvailabilityWeek(it) },
                    onReplaceWeek = { viewModel.replaceWeek(it) },
                    onClearWeek = { viewModel.clearWeek(it) },
                    onResetWeek = { viewModel.resetWeek(it) },
                    onSetDays = { week, windows -> viewModel.setDayWindows(week, windows) },
                    onPaint = viewModel::paintAvailability,
                    onRestorePainting = viewModel::restoreAvailabilityPainting,
                ),
                onBack = { nav.goBack(entry) },
                onGenerate = { if (viewModel.generate()) nav.go(Routes.GENERATE) },
                onReadCalendar = { viewModel.startCalendarRead() },
                onOpenCalendarSettings = { openAppSettings(context) },
                inputEditSource = inputEditSource,
                onClose = { closeCreation(entry) },
            )
        }
        // Each result destination collects the flow itself, so its first frame sees the
        // current value (a host-level collector could still hold the previous result).
        // A successful generation first opens its read-only summary; calendar preview is explicit.
        screen(nav, Routes.GENERATE) { entry ->
            val generation by viewModel.generation.collectAsStateWithLifecycle()
            fun showGeneratedSummary() {
                if (nav.currentBackStackEntry !== entry) return
                val ordinal = viewModel.generatedPlan.value ?: return
                nav.showResult(Routes.generatedSummary(ordinal))
            }
            LaunchedEffect(generation, storage) {
                when (generation) {
                    is GenerationState.Success -> if (storage == PlanStorage.Ready) showGeneratedSummary()
                    is GenerationState.DemoShortfall -> nav.showResult(Routes.SHORTFALL)
                    else -> Unit
                }
            }
            GenerateScreen(
                state = generation,
                storage = storage,
                onRetry = viewModel::retryGeneration,
                onEdit = { nav.goBack(entry, Routes.AVAILABILITY) },
                onRetrySave = viewModel::retrySave,
                onShowPlan = ::showGeneratedSummary,
                onCancelGeneration = {
                    if (nav.canGoBack(entry)) {
                        viewModel.cancelGeneration()
                        nav.goBack(entry, Routes.AVAILABILITY)
                    }
                },
            )
        }
        screen(nav, Routes.GENERATED_SUMMARY,
            arguments = listOf(navArgument(Routes.PLAN_ORDINAL) { type = NavType.IntType }), calendarMotion = context.contentResolver) { entry ->
            val summaryScroll = rememberScrollState()
            val plans by viewModel.plans.collectAsStateWithLifecycle()
            val ordinal = entry.arguments?.getInt(Routes.PLAN_ORDINAL)
            val plan = plans.firstOrNull { it.ordinal == ordinal }
            if (plan == null) {
                LaunchedEffect(storage) { if (storage == PlanStorage.Ready) nav.goBackAfterResume(entry) }
            } else GeneratedPlanSummaryScreen(plan, onBack = { nav.goBack(entry) },
                onDeleteForEdit = {
                    if (nav.currentBackStackEntry === entry && viewModel.deletePlan(plan.ordinal)) previewedNewPlan = plan.ordinal
                },
                deleting = deletion?.let { it.ordinal == plan.ordinal && it.status == PlanDeletionStatus.Deleting } == true,
                returnError = (deletion?.takeIf { it.ordinal == plan.ordinal }?.status as? PlanDeletionStatus.Failed)?.let { "${it.title} ${it.body}" },
                returnBlockReason = viewModel.planDeletionBlockReason(plan.ordinal),
                scrollState = summaryScroll, today = viewModel.currentLocalDate(),
                onTopic = { nav.go(Routes.planTopic(plan.ordinal, it)) },
                onTopicDetails = { nav.go(Routes.planTopics(plan.ordinal)) }, onPreview = {
                if (nav.currentBackStackEntry === entry) {
                    val first = com.swpp.licenseplanner.domain.PlanGrouping.sessions(plan.current.schedules)
                        .firstOrNull { !it.isExternal }?.start?.toLocalDate()
                    viewModel.calendarHome.planReturn = null
                    viewModel.calendarHome.conflictReturn = false
                    viewModel.calendarHome.newPlan = plan.ordinal
                    viewModel.calendarHome.show(CalendarView.Week, first ?: viewModel.currentLocalDate())
                    nav.go(Routes.GENERATED_PREVIEW)
                }
            })
        }
        screen(nav, Routes.ACTIVE_OVERVIEW) { entry ->
            val plans by viewModel.plans.collectAsStateWithLifecycle()
            val hidden = viewModel.calendarHome.hiddenPlans
            val shown = remember(plans, hidden) { shownPlans(plans, hidden) }
            ActivePlansOverviewScreen(shown, viewModel.currentLocalDate(), overviewFilter, overviewExpanded,
                onFilter = { overviewFilter = it },
                onToggle = { overviewExpanded = !overviewExpanded },
                onLocate = {
                    locateOverviewEntry(viewModel.calendarHome, it, Routes.ACTIVE_OVERVIEW)
                    nav.popBackStack(Routes.HOME, false)
                },
                onBack = { nav.goBack(entry) })
        }
        // The plan detail screens read the stored plan by ordinal; a missing plan returns.
        screen(nav, Routes.PLAN_DETAIL, arguments = listOf(navArgument(Routes.PLAN_ORDINAL) { type = NavType.IntType })) { entry ->
            val plans by viewModel.plans.collectAsStateWithLifecycle()
            val detailAdjustment by viewModel.adjustment.collectAsStateWithLifecycle()
            val ordinal = entry.arguments?.getInt(Routes.PLAN_ORDINAL)
            val plan = plans.firstOrNull { it.ordinal == ordinal }
            if (plan == null) {
                LaunchedEffect(entry) { nav.goBackAfterResume(entry) }
            } else {
                val today = viewModel.currentLocalDate()
                val stats = remember(plan, today) { PlanStats.of(plan, today) }
                val route = Routes.planDetail(plan.ordinal)
                var examDialog by rememberSaveable { mutableStateOf(false) }
                var studyTimeDialog by rememberSaveable { mutableStateOf(false) }
                var replanDialog by rememberSaveable { mutableStateOf(false) }
                var replanDiagnosisDialog by rememberSaveable { mutableStateOf(false) }
                var renameDialog by rememberSaveable { mutableStateOf(false) }
                var deleteDialog by rememberSaveable { mutableStateOf(false) }
                val replanSummary = remember(plan, today) { viewModel.remainingReplanSummary(plan.ordinal) }
                val remainingStudyReason = viewModel.remainingStudyBlockReason(plan.ordinal)
                    ?: if (replanSummary == null) "남은 공부가 없어요." else null
                val reassessmentReason = viewModel.reassessmentBlockReason(plan.ordinal)
                PlanDetailScreen(plan, stats, today, PlanDetailActions(
                    onBack = { nav.goBack(entry) },
                    onManage = { nav.go(Routes.plan(plan.ordinal)) },
                    onRemainingStudy = { replanDiagnosisDialog = true },
                    remainingStudyReason = remainingStudyReason,
                    onReassess = { if (viewModel.startReassessment(plan.ordinal)) nav.go(Routes.REASSESSMENT) },
                    reassessmentReason = reassessmentReason,
                    onExport = { viewModel.startCalendarExport(plan.ordinal) },
                    exportEnabled = exportBlocks.blockFor(plan.ordinal) == null && exportCount(plan) > 0,
                    onTopics = { nav.go(Routes.planTopics(plan.ordinal)) },
                    onStatuses = { nav.go(Routes.planStatuses(plan.ordinal, it)) },
                    onTopic = { nav.go(Routes.planTopic(plan.ordinal, it)) },
                    onReassessmentRecord = { nav.go(Routes.reassessmentRecord(plan.ordinal, it)) },
                    onReassessmentHistory = { nav.go(Routes.reassessmentHistory(plan.ordinal)) },
                    onLocate = { locateFromPlan(plan.ordinal, it, listOf(route)) },
                    onEditExam = { examDialog = true },
                    onEditStudyTimes = if (plan.isDemo) null else ({ studyTimeDialog = true }),
                    studyTimeReason = viewModel.remainingStudyBlockReason(plan.ordinal),
                    onRegenerate = { viewModel.startRegeneration(plan.ordinal) },
                    regenerationReason = viewModel.regenerationBlockReason(plan.ordinal),
                    onEditInputs = {
                        if (viewModel.startInputEdit(plan.ordinal)) nav.resumeCreation(viewModel.creationStep.value)
                    },
                    inputEditReason = viewModel.inputEditBlockReason(plan.ordinal),
                    onRename = { renameDialog = true },
                    onDelete = { deleteDialog = true },
                    reload = planReload(plan, detailAdjustment),
                    onReload = { if (viewModel.selectPlan(plan.ordinal)) viewModel.reloadPlan(fromAdjustment = false) },
                ))
                if (renameDialog) RenamePlanDialog(plan.displayName, onCancel = { renameDialog = false }) { name ->
                    if (viewModel.renamePlan(plan.ordinal, name)) renameDialog = false
                }
                if (deleteDialog) DeletePlanDialog(plan.displayName, plan.studyCount, viewModel.planDeletionBlockReason(plan.ordinal),
                    onCancel = { deleteDialog = false }) {
                    deleteDialog = false
                    if (viewModel.deletePlanWithUndo(plan.ordinal)) nav.popBackStack(Routes.HOME, false)
                }
                val exam = WireDateTime.parseOrNull(plan.original.examDate)?.toLocalDate()
                LaunchedEffect(examChange) {
                    if (examChange.let { it is ExamChangeState.Preview || it is ExamChangeState.Done || it is ExamChangeState.Failed }) {
                        examDialog = false
                        studyTimeDialog = false
                        replanDialog = false
                    }
                }
                if (replanDiagnosisDialog) ReplanDiagnosisDialog(plan.displayName,
                    diagnosisReason = reassessmentReason, replanReason = remainingStudyReason,
                    onCancel = { replanDiagnosisDialog = false },
                    onDiagnose = {
                        if (viewModel.startReassessment(plan.ordinal)) {
                            replanDiagnosisDialog = false
                            nav.go(Routes.REASSESSMENT)
                        }
                    },
                    onReplan = {
                        replanDiagnosisDialog = false
                        replanDialog = true
                    })
                if (replanDialog && replanSummary != null) RemainingReplanDialog(replanSummary.sources, replanSummary.minutes,
                    replanSummary.unreportedPast, busy = examChange is ExamChangeState.Loading,
                    onCancel = { replanDialog = false }, onConfirm = { viewModel.startRemainingReplan(plan.ordinal) })
                val studyTimeContext = remember(plan) { AvailabilityWire.context(plan.original) }
                if (studyTimeDialog && !plan.isDemo && studyTimeContext != null) StudyTimeEditor(
                    initial = studyTimeContext.base, overrides = studyTimeContext.overrides, today = today,
                    impact = { week -> viewModel.studyTimeImpact(plan.ordinal, week) },
                    busy = examChange.let { it is ExamChangeState.Loading || it is ExamChangeState.Saving },
                    onCancel = { studyTimeDialog = false },
                    onConfirm = { availability -> viewModel.startStudyTimeChange(plan.ordinal, availability) },
                    preparationStart = WireDateTime.parseOrNull(plan.original.preparationStart)?.toLocalDate() ?: today,
                    examDate = exam ?: today.plusDays(1),
                    existingBusy = com.swpp.licenseplanner.domain.availabilityBusy(plan.original.busySchedules, plans,
                        viewModel.calendarHome.hiddenPlans, exclude = plan.ordinal))
                if (examDialog && exam != null) ExamDateDialog(exam, today,
                    impact = { date ->
                        when (val impact = viewModel.examChangeImpact(plan.ordinal, date)) {
                            ExamChangeImpact.Unchanged -> ExamPick.Unchanged
                            is ExamChangeImpact.Invalid -> ExamPick.Invalid(impact.message)
                            is ExamChangeImpact.Ready -> ExamPick.Ready(impact.sources)
                        }
                    },
                    busy = examChange.let { it is ExamChangeState.Loading || it is ExamChangeState.Saving },
                    onCancel = { examDialog = false },
                    onConfirm = { date -> viewModel.startExamChange(plan.ordinal, date) })
            }
        }
        screen(nav, Routes.PLAN_STATUSES, arguments = listOf(navArgument(Routes.PLAN_ORDINAL) { type = NavType.IntType },
            navArgument(Routes.STATUS) { type = NavType.StringType })) { entry ->
            val plans by viewModel.plans.collectAsStateWithLifecycle()
            val plan = plans.firstOrNull { it.ordinal == entry.arguments?.getInt(Routes.PLAN_ORDINAL) }
            if (plan == null) {
                LaunchedEffect(entry) { nav.goBackAfterResume(entry) }
            } else {
                val today = viewModel.currentLocalDate()
                val stats = remember(plan, today) { PlanStats.of(plan, today) }
                val initial = StudyState.entries.firstOrNull { it.name == entry.arguments?.getString(Routes.STATUS) }
                PlanStatusesScreen(plan, stats.overall, initial, onBack = { nav.goBack(entry) }, onLocate = { study, filter ->
                    locateFromPlan(plan.ordinal, study, listOf(Routes.planDetail(plan.ordinal), Routes.planStatuses(plan.ordinal, filter)))
                })
            }
        }
        screen(nav, Routes.PLAN_TOPICS, arguments = listOf(navArgument(Routes.PLAN_ORDINAL) { type = NavType.IntType })) { entry ->
            val plans by viewModel.plans.collectAsStateWithLifecycle()
            val plan = plans.firstOrNull { it.ordinal == entry.arguments?.getInt(Routes.PLAN_ORDINAL) }
            if (plan == null) {
                LaunchedEffect(entry) { nav.goBackAfterResume(entry) }
            } else {
                val today = viewModel.currentLocalDate()
                val stats = remember(plan, today) { PlanStats.of(plan, today) }
                PlanTopicsScreen(plan, stats, onBack = { nav.goBack(entry) },
                    onTopic = { nav.go(Routes.planTopic(plan.ordinal, it)) })
            }
        }
        // Both history routes read the stored plan; a missing plan or record returns to the previous screen.
        screen(nav, Routes.REASSESSMENT_HISTORY, arguments = listOf(navArgument(Routes.PLAN_ORDINAL) { type = NavType.IntType })) { entry ->
            val plans by viewModel.plans.collectAsStateWithLifecycle()
            val plan = plans.firstOrNull { it.ordinal == entry.arguments?.getInt(Routes.PLAN_ORDINAL) }
            if (plan == null) {
                LaunchedEffect(entry) { nav.goBackAfterResume(entry) }
            } else {
                ReassessmentHistoryScreen(plan, onOpenRecord = { nav.go(Routes.reassessmentRecord(plan.ordinal, it)) },
                    onBack = { nav.goBack(entry) })
            }
        }
        screen(nav, Routes.REASSESSMENT_RECORD, arguments = listOf(navArgument(Routes.PLAN_ORDINAL) { type = NavType.IntType },
            navArgument(Routes.REASSESSMENT_INDEX) { type = NavType.IntType })) { entry ->
            val plans by viewModel.plans.collectAsStateWithLifecycle()
            val plan = plans.firstOrNull { it.ordinal == entry.arguments?.getInt(Routes.PLAN_ORDINAL) }
            val index = entry.arguments?.getInt(Routes.REASSESSMENT_INDEX) ?: -1
            val record = plan?.reassessments?.getOrNull(index)
            if (plan == null || record == null) {
                LaunchedEffect(entry) { nav.goBackAfterResume(entry) }
            } else {
                ReassessmentRecordScreen(plan, index, record, onBack = { nav.goBack(entry) })
            }
        }
        screen(nav, Routes.PLAN_TOPIC, arguments = listOf(navArgument(Routes.PLAN_ORDINAL) { type = NavType.IntType },
            navArgument(Routes.TOPIC) { type = NavType.StringType })) { entry ->
            val plans by viewModel.plans.collectAsStateWithLifecycle()
            val plan = plans.firstOrNull { it.ordinal == entry.arguments?.getInt(Routes.PLAN_ORDINAL) }
            val name = entry.arguments?.getString(Routes.TOPIC)
            val today = viewModel.currentLocalDate()
            val topic = plan?.let { remember(it, today) { PlanStats.of(it, today) } }?.topic(name.orEmpty())
            if (plan == null || topic == null) {
                LaunchedEffect(entry) { nav.goBackAfterResume(entry) }
            } else {
                PlanTopicScreen(plan, topic, onBack = { nav.goBack(entry) }, onLocate = {
                    val routes = listOf(Routes.PLAN_DETAIL, Routes.PLAN_TOPICS).mapNotNull { route ->
                        val stacked = runCatching { nav.getBackStackEntry(route) }.getOrNull()
                        stacked?.destination?.route?.let {
                            if (it == Routes.PLAN_DETAIL) Routes.planDetail(plan.ordinal) else Routes.planTopics(plan.ordinal)
                        }
                    }
                    locateFromPlan(plan.ordinal, it, routes + Routes.planTopic(plan.ordinal, topic.name))
                })
            }
        }
        // The route names the plan, so every plan view on the stack keeps its own plan; it reads
        // the stored plan, so an adjustment made above it is shown on return.
        screen(nav, Routes.PLAN, arguments = listOf(navArgument(Routes.PLAN_ORDINAL) { type = NavType.IntType })) { entry ->
            val plans by viewModel.plans.collectAsStateWithLifecycle()
            val savedPlans by viewModel.savedPlans.collectAsStateWithLifecycle()
            val ordinal = entry.arguments?.getInt(Routes.PLAN_ORDINAL)
            val plan = plans.firstOrNull { it.ordinal == ordinal }
            if (plan == null) {
                LaunchedEffect(entry) {
                    if (viewModel.planDeletion.value?.status != PlanDeletionStatus.Deleted) nav.goBackAfterResume(entry)
                }
            } else {
                LaunchedEffect(entry) { viewModel.savedPlanShown(plan.ordinal) }
                PlanScreen(
                    plan = plan,
                    exportCount = exportCount(plan),
                    exportBlock = exportBlocks.blockFor(plan.ordinal),
                    onExport = { viewModel.startCalendarExport(plan.ordinal) },
                    onRegenerate = { viewModel.startRegeneration(plan.ordinal) },
                    regenerationReason = viewModel.regenerationBlockReason(plan.ordinal),
                    onBack = { nav.goBack(entry) },
                    onEditInputs = { if (viewModel.startInputEdit(plan.ordinal)) nav.resumeCreation(viewModel.creationStep.value) },
                    inputEditReason = viewModel.inputEditBlockReason(plan.ordinal),
                    onHome = { nav.goBack(entry, Routes.HOME) },
                    onAdjust = { if (viewModel.selectPlan(plan.ordinal)) nav.go(Routes.ADJUST) },
                    checkIns = checkInRows(viewModel, nav, plan, plans, savedPlans,
                        if (deletion?.status == PlanDeletionStatus.Deleting) PlanStorage.Saving else storage),
                    storage = storage,
                    onRetrySave = viewModel::retrySave,
                    conflictNotices = { selectedNotices(plan.ordinal) },
                    onRemainingStudy = { if (viewModel.startRemainingStudy(plan.ordinal)) nav.go(Routes.REMAINING_STUDY) },
                    remainingStudyReason = viewModel.remainingStudyBlockReason(plan.ordinal),
                    onReassess = { if (viewModel.startReassessment(plan.ordinal)) nav.go(Routes.REASSESSMENT) },
                    reassessmentReason = viewModel.reassessmentBlockReason(plan.ordinal),
                    initialScheduleId = remainingFocus,
                    onFocusApplied = { remainingFocus = null },
                    deletion = deletion?.takeIf { it.ordinal == plan.ordinal }?.status,
                    deletionBlockReason = viewModel.planDeletionBlockReason(plan.ordinal),
                    onDelete = { viewModel.deletePlan(plan.ordinal) },
                )
            }
        }
        screen(nav, "${Routes.REMAINING_STUDY}?${Routes.FROM_SESSION}={${Routes.FROM_SESSION}}",
            listOf(navArgument(Routes.FROM_SESSION) { type = NavType.BoolType; defaultValue = false })) { entry ->
            val current = remainingStudy
            val fromSession = entry.arguments?.getBoolean(Routes.FROM_SESSION) == true
            fun close(showResult: Boolean = false) {
                if (!nav.canGoBack(entry) || !viewModel.closeRemainingStudy()) return
                val result = current as? RemainingStudyState.Success
                if (result?.save == MoveSave.Saved) viewModel.calendarHome.complete(CalendarSuccess.StudyReassigned)
                if (fromSession && result != null) {
                    val original = result.input.source
                    val source = PlanGrouping.sessions(original.current.schedules)
                        .firstOrNull { it.scheduleId == result.input.followUpScheduleId }
                    val replacement = result.input.work.instructions.singleOrNull()
                    if (source != null && replacement != null) {
                        viewModel.calendarHome.followUpReturn =
                            CalendarFollowUpReturn(original.ordinal, source, replacement.replacementScheduleId)
                    }
                } else if (showResult && result != null) {
                    val ids = result.input.work.instructions.map { it.replacementScheduleId }.toSet()
                    remainingFocus = result.rows.firstOrNull { it.scheduleId in ids }?.scheduleId
                } else if (showResult) {
                    remainingFocus = null
                }
                nav.goBack(entry)
            }
            if (current == null) {
                LaunchedEffect(entry) { nav.goBackAfterResume(entry) }
            } else {
                RemainingStudyScreen(current, storage,
                    onConfirm = { viewModel.confirmRemainingStudy() }, onClose = { close() },
                    canSearchFreeTime = viewModel.canSearchRemainingFreeTime(),
                    onSearchFreeTime = { viewModel.startRemainingFreeTimeSearch() },
                    onFreeTimeSelect = viewModel::selectFollowUpTime,
                    onFreeTimeConfirm = { viewModel.confirmRemainingFreeTime() },
                    onFreeTimeRetry = viewModel::retryRemainingFreeTimeSearch,
                    onRetrySave = viewModel::retrySave,
                    onShowPlan = { close(showResult = true) },
                    fromSession = fromSession)
            }
        }
        // Reassessment also sits above the plan view it was started from; every step shares this
        // one entry, so each exit pops straight back and leaving discards the answers. A finished
        // update shows the week of its first changed session there.
        screen(nav, "allocation-comparison/{kind}") { entry ->
            val plans by viewModel.plans.collectAsStateWithLifecycle()
            val isReassessment = entry.arguments?.getString("kind") == "reassessment"
            val revised = reassessment as? ReassessmentState.Preview
            val exam = examChange as? ExamChangeState.Preview
            val source = if (isReassessment) revised?.source else plans.firstOrNull { it.ordinal == exam?.ordinal }
            val rows = if (isReassessment) revised?.preview?.rows else exam?.preview?.rows
            if (source == null || rows == null) {
                LaunchedEffect(entry) { nav.goBackAfterResume(entry) }
            } else {
                val changes = remember(source.current.schedules, rows) { allocationChanges(source.current.schedules, rows) }
                AllocationComparisonScreen(source.displayName, changes,
                    agentSummary = if (isReassessment) revised?.preview?.rationale else exam?.preview?.summary,
                    onBack = { if (isReassessment) finishReassessPreview() else finishExamChange() },
                    onPreview = {
                        if (nav.canGoBack(entry)) {
                            val first = if (isReassessment) revised?.preview?.let { preview ->
                                changedPieces(preview).mapNotNull { WireDateTime.parseOrNull(it.second.startDate) }.minOrNull()?.toLocalDate()
                            } else exam?.preview?.placements?.minOfOrNull { it.start }?.toLocalDate()
                            viewModel.calendarHome.planReturn = null
                            viewModel.calendarHome.conflictReturn = false
                            viewModel.calendarHome.show(CalendarView.Week, first ?: viewModel.currentLocalDate())
                            nav.popBackStack(Routes.HOME, false)
                        }
                    })
            }
        }
        screen(nav, Routes.REASSESSMENT) { entry ->
            val current = reassessment
            fun close() {
                if (nav.canGoBack(entry) && viewModel.closeReassessment()) {
                    nav.goBack(entry)
                    if ((current as? ReassessmentState.Results)?.save == MoveSave.Saved)
                        viewModel.calendarHome.complete(CalendarSuccess.AssessmentSaved)
                    else if ((current as? ReassessmentState.Done)?.save == MoveSave.Saved)
                        viewModel.calendarHome.complete(CalendarSuccess.StudyReassigned)
                }
            }
            // A preview with changes is shown on the calendar, like the other plan previews.
            LaunchedEffect(current) {
                val shown = current as? ReassessmentState.Preview ?: return@LaunchedEffect
                if (!shown.preview.hasChanges || !nav.canGoBack(entry)) return@LaunchedEffect
                reassessReturn = shown.source.ordinal
                nav.go("allocation-comparison/reassessment")
            }
            if (current == null) {
                LaunchedEffect(entry) { nav.goBackAfterResume(entry) }
            } else {
                ReassessmentScreen(current,
                    onRetryLoad = { viewModel.retryReassessmentQuestions() },
                    onAnswer = viewModel::answerReassessment,
                    onShowQuestion = viewModel::showReassessmentQuestion,
                    onFinishQuiz = { viewModel.finishReassessmentQuiz() },
                    onApply = { viewModel.previewReassessment() },
                    onClose = ::close,
                    storage = storage,
                    onConfirm = { viewModel.confirmReassessment() },
                    onRetrySave = viewModel::retrySave,
                    onShowPlan = {
                        val focus = (current as? ReassessmentState.Done)?.let { firstChangedScheduleId(it.preview) }
                        if (nav.canGoBack(entry) && viewModel.closeReassessment()) {
                            remainingFocus = focus
                            nav.goBack(entry)
                            if ((current as? ReassessmentState.Done)?.save == MoveSave.Saved)
                                viewModel.calendarHome.complete(CalendarSuccess.StudyReassigned)
                        }
                    })
            }
        }
        // A saved report either closes the editor or offers a follow-up. The follow-up
        // flow sits immediately above the plan view, even when the report began in adjustment.
        screen(nav, Routes.CHECK_IN) { entry ->
            val editor by viewModel.checkIn.collectAsStateWithLifecycle()
            val plans by viewModel.plans.collectAsStateWithLifecycle()
            val current = editor
            val plan = current?.let { open -> plans.firstOrNull { it.ordinal == open.planOrdinal } }
            LaunchedEffect(current?.save, current?.followUp) {
                if (current?.save == CheckInSave.Saved && current.followUp == null) viewModel.closeCheckIn()
            }
            if (current == null || plan == null) {
                LaunchedEffect(Unit) {
                    viewModel.closeCheckIn()
                    nav.goBackAfterResume(entry)
                }
            } else {
                fun returnToPlan() {
                    val route = Routes.plan(plan.ordinal)
                    val fromAdjustment = nav.previousBackStackEntry?.destination?.route == Routes.ADJUST
                    if (!nav.popBackStack(route, inclusive = false)) {
                        nav.navigate(route) {
                            popUpTo(if (fromAdjustment) Routes.ADJUST else Routes.CHECK_IN) { inclusive = true }
                            launchSingleTop = true
                        }
                    }
                }
                StudyCheckInScreen(
                    plan = plan,
                    editor = current,
                    onStatus = viewModel::chooseCheckInStatus,
                    onPercent = viewModel::setCheckInPercent,
                    onPercentConfirmed = viewModel::confirmCheckInPercent,
                    onPercentText = viewModel::setCheckInPercentText,
                    onSave = { viewModel.saveCheckIn() },
                    onRetrySave = viewModel::retrySave,
                    onClose = {
                        if (nav.canGoBack(entry)) {
                            viewModel.closeCheckIn()
                            if (current.followUp != null) returnToPlan()
                        }
                    },
                    onFollowUp = {
                        if (nav.canGoBack(entry) && viewModel.startCheckInFollowUp()) {
                            returnToPlan()
                            nav.go(Routes.REMAINING_STUDY)
                        }
                    },
                )
            }
        }
        screen(nav, Routes.SHORTFALL) { entry ->
            val generation by viewModel.generation.collectAsStateWithLifecycle()
            val shortfall = generation as? GenerationState.DemoShortfall
            if (shortfall == null) {
                LaunchedEffect(entry) { nav.goBackAfterResume(entry, Routes.AVAILABILITY) }
            } else {
                ShortfallScreen(
                    required = shortfall.required,
                    available = shortfall.available,
                    onEditDates = { nav.go(Routes.EDIT_EXAM_DATE) },
                    onEditAvailability = { nav.goBack(entry, Routes.AVAILABILITY) },
                )
            }
        }
        // A changed date commits and recalculates once,
        // replacing the old warning and this editor; back or an unchanged date returns to the warning.
        // A tap that lands after the editor started leaving is ignored, so it cannot pop the new result.
        screen(nav, Routes.EDIT_EXAM_DATE) { entry ->
            ExamDateEditScreen(form, onBack = { nav.goBack(entry) }) { date ->
                when {
                    !nav.canGoBack(entry) -> Unit
                    date == form.examDate -> nav.goBack(entry)
                    else -> {
                        viewModel.setExamDate(date)
                        if (viewModel.generate()) {
                            nav.navigate(Routes.GENERATE) {
                                popUpTo(Routes.SHORTFALL) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    }
                }
            }
        }
    }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp))
    }
}
