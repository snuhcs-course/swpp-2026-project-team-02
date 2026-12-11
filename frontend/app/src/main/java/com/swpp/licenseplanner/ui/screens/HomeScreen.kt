package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.reloadMessage

import com.swpp.licenseplanner.ui.components.DialogDismissButton
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.WireDateTime
import com.swpp.licenseplanner.domain.Certifications
import com.swpp.licenseplanner.ui.AdjustmentSelection
import com.swpp.licenseplanner.ui.PlanConflictNotice
import com.swpp.licenseplanner.ui.PlanStorage
import com.swpp.licenseplanner.ui.components.AlertCard
import com.swpp.licenseplanner.ui.components.DemoBadge
import com.swpp.licenseplanner.ui.components.PrimaryButton
import com.swpp.licenseplanner.ui.components.SecondaryButton
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Calendar-first home adapted from calendar-prototype. Every displayed session comes from the
 * current plan snapshot; the prototype's example plans and in-memory actions are not used.
 */
@Composable
internal fun HomeScreen(
    calendar: CalendarHomeState,
    currentDate: () -> LocalDate,
    plans: List<SessionPlan>,
    savedPlans: List<SessionPlan>,
    storage: PlanStorage,
    hasDraft: Boolean,
    onResume: () -> Unit,
    onCreate: () -> Unit,
    onAdjust: () -> Unit,
    onOpenPlan: (Int) -> Unit,
    /** Reads back plan [ordinal] when its last change may not have been saved. */
    onReloadPlan: (Int) -> Unit = {},
    onRetryLoad: () -> Unit,
    onRetrySave: () -> Unit,
    conflictNotices: @Composable () -> Unit = {},
    onEvaluator: (() -> Unit)? = null,
    phoneDisplay: CalendarDisplay = CalendarDisplay.PermissionMissing,
    notices: Map<Int, PlanConflictNotice> = emptyMap(),
    onOpenEntry: (CalendarEntry) -> Unit = { it.planOrdinal?.let(onOpenPlan) },
    onSearch: () -> Unit = {},
    onOverview: () -> Unit = {},
    onSettings: () -> Unit = {},
    currentMinute: () -> LocalDateTime = { currentDate().atStartOfDay() },
    adjustment: AdjustmentSelection = AdjustmentSelection(),
    reviewingMove: Boolean = false,
    /** Sends a confirmed calendar move through the adjustment flow; null disables dragging. */
    onMoveSubmit: ((ordinal: Int, scheduleId: String, start: LocalDateTime) -> Boolean)? = null,
    onTimeEditsApply: suspend (List<SessionPlan>, List<com.swpp.licenseplanner.domain.CalendarTimeEdit>, Boolean) ->
        com.swpp.licenseplanner.domain.CalendarTimeApplyResult = { _, _, _ ->
            com.swpp.licenseplanner.domain.CalendarTimeApplyResult(false, "시간 조정을 저장할 수 없어요.") },
    conflictBatch: com.swpp.licenseplanner.ui.ConflictBatchState? = null,
    onBatchStart: (List<Pair<Int, String>>) -> Boolean = { false },
    onBatchConfirm: () -> Unit = {}, onBatchClose: () -> Unit = {}, onBatchRetry: () -> Unit = {}, onBatchPermission: () -> Unit = {},
    onBatchStage: (Int, String, LocalDateTime) -> Boolean = { _, _, _ -> false },
    onBatchConsent: () -> Unit = {}, onBatchDismissConsent: () -> Unit = {},
    onMoveConfirmOutside: () -> Unit = {},
    onMoveRecheck: () -> Unit = {},
    onMoveRetry: () -> Unit = {},
    onMoveCancel: () -> Unit = {},
    /** The learner closed the move editor, whether or not a time was sent. */
    onMoveClosed: () -> Unit = {},
    /** Returns to a session's detail after a move opened from its conflict notice ends. */
    onReturnToSession: (ordinal: Int, scheduleId: String) -> Unit = { _, _ -> },
    onReturnToPlan: (routes: List<String>) -> Unit = {},
    /** An unsaved exam-date change shown on the calendar until it is applied or cancelled. */
    examPreview: CalendarExamPreview? = null,
    /** A plan just generated, shown blinking on the calendar until it is kept or deleted. */
    newPlan: CalendarNewPlanPreview? = null,
    /** The session hidden until its deletion is sent, with undo meanwhile. */
    deletedSession: Pair<Int, String>? = null,
    sendingDeletions: Set<Pair<Int, String>> = emptySet(),
    onUndoDelete: () -> Unit = {},
    /** A plan was just deleted and can still be restored. */
    deletedPlan: Boolean = false,
    onUndoPlanDelete: () -> Unit = {},
    /** Why the last session addition or deletion was not saved. */
    editNotice: String? = null,
    onDismissEditNotice: () -> Unit = {},
    /** Opens the 학습 일정 추가 dialog for the shown date; null hides the menu item. */
    onAddSession: ((LocalDate) -> Unit)? = null,
    /** Records a percent from 오늘의 일정; null hides it. */
    onQuickReport: (suspend (Map<Pair<Int, String>, Int>) -> Boolean)? = null,
    onDiagnose: ((Int) -> Boolean)? = null,
    diagnosisBlockReason: (Int) -> String? = { null },
    canReport: (Int, String) -> Boolean = { _, _ -> false },
    /** False while another navigation destination or an external result dialog covers home. */
    completionAllowed: Boolean = true,
) {
    val today = currentDate()
    val lifecycleState by androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val calendarNow = currentMinute()
    val selectedDate = calendar.selectedDate
    val hidden = calendar.hiddenPlans
    val activePlans = remember(plans, hidden) { plans.filter { it.ordinal !in hidden } }
    var choosingDiagnosis by remember { mutableStateOf(false) }
    var dayEdit by remember { mutableStateOf<CalendarDayEdit?>(null) }
    var dayEditSaving by remember { mutableStateOf(false) }
    var dayEditError by remember { mutableStateOf<String?>(null) }
    var dayEditApiError by remember { mutableStateOf<com.swpp.licenseplanner.data.ApiError?>(null) }
    var calendarApiDetails by remember { mutableStateOf<com.swpp.licenseplanner.data.ApiError?>(null) }
    var dayEditConsent by remember { mutableStateOf<String?>(null) }
    val displayedPhone = (phoneDisplay as? CalendarDisplay.Ready)?.events.orEmpty()
    // Use the same fresh phone intervals as the batch solver, not a previous display window.
    val phone = remember(displayedPhone, conflictBatch?.ready, conflictBatch?.phone) {
        if (conflictBatch?.ready != true) displayedPhone else conflictBatch.phone.map { occurrence ->
            com.swpp.licenseplanner.data.CalendarDisplayEvent(occurrence.key,
                displayedPhone.firstOrNull { it.key == occurrence.key || (it.start == occurrence.start && it.end == occurrence.end) }?.title ?: "휴대폰 일정",
                occurrence.start, occurrence.end, occurrence.allDay)
        }
    }
    var conflictBatchExpanded by remember(conflictBatch?.targets) { mutableStateOf(true) }
    val located = calendar.spotlight?.first?.takeIf { it in hidden }
    val listed = remember(activePlans, notices, phone, located, calendar.spotlight, examPreview, newPlan?.ordinal, deletedSession,
        sendingDeletions, conflictBatch?.edits, conflictBatch?.ready, calendarNow) {
        // An unsaved exam change shows its proposed rows; a new plan blinks whole until it is confirmed.
        val previewPlan = examPreview?.let { preview -> plans.firstOrNull { it.ordinal == preview.ordinal } }
            ?.let { it.copy(current = it.current.copy(schedules = examPreview.rows)) }
            ?: newPlan?.let { preview -> plans.firstOrNull { it.ordinal == preview.ordinal } }
        val blinking = examPreview?.placed ?: previewPlan?.current?.schedules?.map { it.scheduleId }?.toSet().orEmpty()
        val originalVisible = if (previewPlan == null) activePlans
            else activePlans.filter { it.ordinal != previewPlan.ordinal } + previewPlan
        val visiblePlans = com.swpp.licenseplanner.domain.plansAfterTimeEdits(originalVisible, conflictBatch?.edits.orEmpty())
        val batchKeys = conflictBatch?.edits.orEmpty().map { it.ordinal to it.scheduleId }.toSet()
        val shown = calendarEntries(visiblePlans, if (conflictBatch?.ready == true) emptyMap() else notices, phone, now = calendarNow).map { entry ->
            if ((entry.planOrdinal to entry.id) in batchKeys) entry.copy(conflict = false, preview = true, previewLabel = "자동 수정 예정")
            else if (previewPlan != null && entry.planOrdinal == previewPlan.ordinal && entry.id in blinking) {
                entry.copy(preview = true, previewLabel = if (examPreview != null) "바뀔 일정 미리보기" else "새 계획 미리보기")
            } else entry
        }
        // A session of a hidden plan located from its detail screen is shown alone while outlined.
        val extra = plans.firstOrNull { it.ordinal == located }?.let { plan ->
            calendarEntries(listOf(plan), notices, now = calendarNow).filter { it.id == calendar.spotlight?.second }
        }.orEmpty()
        (shown + extra).filterNot {
            it.planOrdinal != null && (it.planOrdinal to it.id).let { key -> key == deletedSession || key in sendingDeletions }
        }
            .sortedWith(compareBy({ it.start }, { it.planOrdinal }, { it.id }))
    }
    val conflicts = remember(listed, calendarNow) { calendarConflicts(listed, calendarNow).sortedBy { it.entry.start } }
    val spotlight = calendar.spotlight
    DisposableEffect(calendar) {
        onDispose {
            calendar.dismissLocation()
        }
    }
    val baseEntries = remember(listed, conflicts, spotlight) {
        withConflictMarks(listed, conflicts).map { if (spotlight == it.planOrdinal to it.id) it.copy(spotlight = true) else it }
    }
    val entries = remember(baseEntries, dayEdit) { dayEdit?.entries(baseEntries) ?: baseEntries }
    val editedPlans = remember(plans, dayEdit, conflictBatch?.edits) {
        val staged = com.swpp.licenseplanner.domain.plansAfterTimeEdits(plans, conflictBatch?.edits.orEmpty())
        dayEdit?.let { com.swpp.licenseplanner.domain.plansAfterTimeEdits(staged, it.edits) } ?: staged
    }
    val exams = remember(activePlans, examPreview) {
        activePlans.filter { it.ordinal != examPreview?.ordinal }
            .mapNotNull { WireDateTime.parseOrNull(it.original.examDate)?.toLocalDate() }.toSet() +
            listOfNotNull(examPreview?.after)
    }
    var createMenuOpen by remember { mutableStateOf(false) }
    var timedZoom by remember { mutableStateOf<CalendarViewZoom?>(null) }
    var timelineFocusRequest by remember { mutableStateOf<Pair<CalendarView, LocalDate>?>(null) }
    LaunchedEffect(calendar.view, calendar.anchor) {
        timedZoom?.let { if (calendar.view != it.fromView || calendar.anchor != it.fromAnchor) timedZoom = null }
    }
    val planLoadFeedback = rememberPlanLoadFeedback(storage)
    var drawerVisible by remember { mutableStateOf(false) }
    var actionsBounds by remember { mutableStateOf(Rect.Zero) }
    val createMenuRotation by animateFloatAsState(if (createMenuOpen) 45f else 0f,
        animationSpec = tween(240), label = "calendar menu rotation")
    val createMenuReveal by animateFloatAsState(if (createMenuOpen) 1f else 0f,
        animationSpec = tween(240), label = "calendar menu reveal")
    val move = rememberCalendarMoveState()
    // A drag keeps the bottom panel as it was: collapsed stays collapsed, expanded stays expanded.
    LaunchedEffect(calendar.agendaExpanded, calendar.overviewOpen, move.draft == null) {
        if (move.draft == null) move.sheetExpanded = calendar.agendaExpanded || calendar.overviewOpen
    }
    val density = LocalDensity.current
    val edgeDwell = remember { Animatable(0f) }
    val animationResolver = LocalContext.current.contentResolver
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val bottomContentState = rememberSaveableStateHolder()
    val plansByOrdinal = remember(editedPlans) { editedPlans.associateBy { it.ordinal } }
    val draft = move.draft
    val preferredOwner = draft?.entry?.planOrdinal ?: dayEdit?.edits?.lastOrNull()?.ordinal
    val movingAvailability = remember(preferredOwner, plansByOrdinal) {
        preferredOwner?.let(plansByOrdinal::get)?.original?.let(com.swpp.licenseplanner.data.AvailabilityWire::context)
    }
    val movingExam = draft?.entry?.planOrdinal?.let { ordinal ->
        if (examPreview?.ordinal == ordinal) examPreview.after
        else plansByOrdinal[ordinal]?.original?.examDate?.let { WireDateTime.parseOrNull(it)?.toLocalDate() }
    }
    val periodEnd = studyPeriodEnd(exams, moving = draft != null, movingExam = movingExam)
    val shownEntries = remember(entries, draft, conflictBatch != null, calendarNow) { draft?.let { calendarMovePreviewEntries(entries, it, actualConflicts = conflictBatch != null, now = calendarNow) } ?: entries }
    val problem = draft?.let { current -> plansByOrdinal[current.entry.planOrdinal]?.let { calendarMoveProblem(current, it, currentMinute()) } }
    val monthTimeReview = draft?.takeIf { calendar.view == CalendarView.Month &&
        (problem == null || problem == CalendarMoveProblem.StudyOverlap) }?.let { current ->
        plansByOrdinal[current.entry.planOrdinal]?.let { calendarMoveTimeReview(current, it, entries) }
    }
    val dateOnlyProblem = draft?.let { current -> plansByOrdinal[current.entry.planOrdinal]?.let { owner ->
        calendarMoveProblem(dateOnlyCalendarMove(current), owner, calendarNow)
    } }
    var askTimeReview by remember(draft) { mutableStateOf(false) }
    var dateOnlySaving by remember { mutableStateOf(false) }
    val dateOnlyEnabled = !dateOnlySaving && storage == PlanStorage.Ready && dateOnlyProblem == null
    var dateOnlyError by remember(draft) { mutableStateOf<String?>(null) }
    var dateOnlyApiError by remember(draft) { mutableStateOf<com.swpp.licenseplanner.data.ApiError?>(null) }
    var reportResetPrompt by remember { mutableStateOf<CalendarReportResetPrompt?>(null) }
    var approvedReportReset by remember { mutableStateOf<CalendarReportResetConsent?>(null) }
    fun withReportResetConsent(sources: List<SessionPlan>, edits: List<com.swpp.licenseplanner.domain.CalendarTimeEdit>, proceed: () -> Unit) {
        val consent = calendarReportResetConsent(sources, edits, currentMinute().toLocalDate())
        if (consent == null || consent == approvedReportReset) proceed()
        else reportResetPrompt = CalendarReportResetPrompt(consent, proceed)
    }
    val moveReload = move.submission?.ordinal?.let { ordinal -> plans.firstOrNull { it.ordinal == ordinal } }
        ?.let { planReload(it, adjustment) }
    val rawProgress = move.submission?.let { calendarMoveProgress(it, adjustment, reviewingMove) }
    val progress = if (moveReload != null) CalendarMoveProgress.Failed(
        when (moveReload) {
            PlanReload.Reloading -> "최신 계획을 불러오고 있어요."
            is PlanReload.Failed -> moveReload.error.reloadMessage()
            else -> (rawProgress as? CalendarMoveProgress.Failed)?.message ?: "최신 계획을 불러와 확인해 주세요."
        }, (moveReload as? PlanReload.Failed)?.error ?: (rawProgress as? CalendarMoveProgress.Failed)?.error)
        else rawProgress
    val shortenedAsk = adjustment.manual?.shortened.orEmpty()
    if (move.submission != null && shortenedAsk.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = onMoveCancel,
            title = { Text("30분보다 짧아지는 일정이 생겨요.") },
            text = { Column { shortenedAsk.forEach { Text(shortenedSessionLine(it)) } } },
            confirmButton = { TextButton(onClick = onMoveRecheck) { Text("이동하기") } },
            dismissButton = { DialogDismissButton(onClick = onMoveCancel) { Text("취소") } },
        )
    }
    val previewing = examPreview != null || newPlan != null || move.active || dayEdit != null || conflictBatch != null
    val completionFeedback = rememberCalendarCompletionFeedback(calendar.completion,
        completionAllowed && lifecycleState == androidx.lifecycle.Lifecycle.State.RESUMED &&
            !previewing && !calendar.todayOpen && !drawerVisible && !calendar.conflictListOpen && calendar.view != CalendarView.Year &&
            storage == PlanStorage.Ready && deletedSession == null && !deletedPlan, calendar::consumeCompletion)
    val monthDragging = calendar.view == CalendarView.Month && move.dragging
    val monthMinimum = calendar.view == CalendarView.Month && draft != null && move.sheetMinimal
    val overviewShown = calendar.overviewOpen && overviewOffered(calendar.view, previewing && !monthMinimum)
    LaunchedEffect(previewing, monthMinimum) { if (previewing && !monthMinimum) calendar.closeOverview() }
    val movesEnabled = onMoveSubmit != null && storage == PlanStorage.Ready && examPreview == null && newPlan == null && !dayEditSaving && (conflictBatch == null || (conflictBatch.ready && !conflictBatch.applying && !conflictBatch.needsRebuild))
    val canMove: (CalendarEntry) -> Boolean = { entry ->
        movesEnabled && move.submission == null &&
            (if (conflictBatch != null) (draft == null || entry.preview) && canStartCalendarMove(entry, plansByOrdinal[entry.planOrdinal], currentMinute())
            else if (dayEdit != null) entry.covers(dayEdit!!.date) && canStartCalendarMove(entry, plansByOrdinal[entry.planOrdinal], currentMinute())
            else entry.preview || (draft == null && canStartCalendarMove(entry, plansByOrdinal[entry.planOrdinal], currentMinute())))
    }
    val openEntry: (CalendarEntry) -> Unit = { entry -> if (!move.active && dayEdit == null && conflictBatch == null) onOpenEntry(entry) }
    // While a session is moved, dates it cannot be moved to are dimmed as in the prototype.
    val unavailableDate: (LocalDate) -> Boolean = { date ->
        val current = move.draft
        val owner = current?.entry?.planOrdinal?.let(plansByOrdinal::get)
        current != null && owner != null &&
            // Only reported historical sessions stay on their own date; today and future sessions stay from today onward.
            ((if (owner.checkInFor(current.entry.id) != null && current.entry.start.toLocalDate() < today) date != current.entry.start.toLocalDate() else date < today) ||
                calendarMoveProblem(current.copy(start = monthMoveStart(current.entry, date)), owner, LocalDate.MIN.atStartOfDay()) in
                setOf(CalendarMoveProblem.BeforePreparation, CalendarMoveProblem.AfterExam))
    }
    fun finishMove(moved: CalendarMoveDraft?) {
        move.cancel()
        val ordinal = moved?.entry?.planOrdinal
        if (moved?.origin == CalendarMoveOrigin.Detail && ordinal != null) onReturnToSession(ordinal, moved.entry.id)
    }
    fun closeMove() {
        reportResetPrompt = null; approvedReportReset = null
        if (move.submission != null) onMoveCancel()
        onMoveClosed()
        finishMove(move.draft)
    }
    // Only explicit browsing abandons a proposal. Guided time review below deliberately
    // uses calendar.show directly, and paging within the same view keeps the move alive.
    fun browseView(view: CalendarView, date: LocalDate, preserveTime: Boolean = false) {
        if (view != calendar.view) {
            if (progress == CalendarMoveProgress.Sending || dateOnlySaving || dayEditSaving) return
            reportResetPrompt = null; approvedReportReset = null
            if (move.submission != null) onMoveCancel()
            move.cancel()
            askTimeReview = false
            dateOnlyError = null; dateOnlyApiError = null
            dayEdit = null
            dayEditError = null; dayEditApiError = null
            dayEditConsent = null
        }
        calendar.show(view, date)
        timelineFocusRequest = if (!preserveTime && view in setOf(CalendarView.Week, CalendarView.Day)) view to date else null
    }
    fun pageCalendar(periods: Long) {
        calendar.page(periods)
        // Ordinary paging focuses the new period. A held move keeps its pointer/time alignment.
        timelineFocusRequest = if (!move.active && dayEdit == null &&
            calendar.view in setOf(CalendarView.Week, CalendarView.Day)) calendar.view to calendar.anchor else null
    }
    LaunchedEffect(timelineFocusRequest, entries, storage) {
        val request = timelineFocusRequest ?: return@LaunchedEffect
        if (storage == PlanStorage.Loading) return@LaunchedEffect
        if (calendar.view != request.first || calendar.anchor != request.second) {
            timelineFocusRequest = null
            return@LaunchedEffect
        }
        val minute = calendarInitialTimeMinute(request.first.range(request.second), entries, currentMinute())
        val scroll = if (request.first == CalendarView.Week) calendar.weekScroll else calendar.dayScroll
        withFrameNanos { }
        val target = with(density) { (minute.dp * calendar.timeScale).toPx() }.toInt().coerceIn(0, scroll.maxValue)
        if (calendarAnimationsEnabled(animationResolver)) {
            scroll.animateScrollTo(target, animationSpec = tween(380, easing = FastOutSlowInEasing))
        } else scroll.scrollTo(target)
        timelineFocusRequest = null
    }
    fun adjustMoveTime() {
        val current = move.draft ?: return
        if (calendar.view == CalendarView.Month) {
            dayEdit = CalendarDayEdit(plans, current.start.toLocalDate()).stage(current.entry, current.start)
            dayEditError = null; dayEditApiError = null
            move.cancel()
        } else move.adjustTime()
        calendar.show(CalendarView.Day, current.start.toLocalDate())
        scope.launch {
            withFrameNanos { }
            val minute = current.start.hour * 60 + current.start.minute
            calendar.dayScroll.animateScrollTo(with(density) { ((minute - 90).coerceAtLeast(0).dp * calendar.timeScale).toPx() }.toInt())
        }
    }
    suspend fun showTimeEditResult(result: com.swpp.licenseplanner.domain.CalendarTimeApplyResult) {
        val message = result.message ?: return
        val action = snackbar.showSnackbar(message.replace(" 세부 메시지를 확인해 주세요.", ""),
            actionLabel = if (result.apiError != null) "세부 메시지" else null)
        if (action == androidx.compose.material3.SnackbarResult.ActionPerformed) calendarApiDetails = result.apiError
    }
    fun closeDayEdit() {
        reportResetPrompt = null; approvedReportReset = null
        val date = dayEdit?.date ?: return
        move.cancel()
        dayEdit = null
        dayEditError = null; dayEditApiError = null
        dayEditConsent = null
        calendar.show(CalendarView.Day, date)
    }
    fun applyDayEdit(acceptWarnings: Boolean) {
        val edit = dayEdit ?: return
        if (dayEditSaving || move.active) return
        dayEditSaving = true
        dayEditError = null; dayEditApiError = null
        scope.launch {
            try {
                val result = onTimeEditsApply(edit.sources, edit.edits, acceptWarnings)
                when {
                    result.needsConsent -> dayEditConsent = result.message
                    result.applied -> {
                        closeDayEdit()
                        if (edit.edits.isNotEmpty() && result.message == null) calendar.complete(CalendarSuccess.ScheduleAdjusted)
                        showTimeEditResult(result)
                    }
                    else -> { dayEditError = result.message; dayEditApiError = result.apiError }
                }
            } finally { dayEditSaving = false }
        }
    }
    fun moveDateOnly() {
        val current = move.draft ?: return
        if (!dateOnlyEnabled) return
        val dateOnly = dateOnlyCalendarMove(current)
        val ordinal = dateOnly.entry.planOrdinal ?: return
        if (dateOnly.unchanged) {
            askTimeReview = false
            move.cancel()
            calendar.show(CalendarView.Month, dateOnly.start.toLocalDate())
            return
        }
        dateOnlySaving = true
        dateOnlyError = null; dateOnlyApiError = null
        scope.launch {
            try {
                val result = onTimeEditsApply(plans, listOf(com.swpp.licenseplanner.domain.CalendarTimeEdit(
                    ordinal, dateOnly.entry.id, dateOnly.start)), true)
                if (result.applied) {
                    askTimeReview = false
                    move.cancel()
                    calendar.show(CalendarView.Month, dateOnly.start.toLocalDate())
                    if (result.message == null) calendar.complete(CalendarSuccess.ScheduleMoved)
                    showTimeEditResult(result)
                } else { dateOnlyError = result.message; dateOnlyApiError = result.apiError }
            } finally { dateOnlySaving = false }
        }
    }
    LaunchedEffect(dayEdit != null, move.dragging, draft) {
        val edit = dayEdit ?: return@LaunchedEffect
        val current = draft ?: return@LaunchedEffect
        if (move.dragging) return@LaunchedEffect
        when {
            current.start.toLocalDate() != edit.date -> dayEditError = "이 화면에서는 해당 날짜 안에서 시간을 조정해 주세요."
            problem != null && problem != CalendarMoveProblem.StudyOverlap -> dayEditError = problem.message
            else -> { dayEdit = edit.stage(current.entry, current.start); dayEditError = null; dayEditApiError = null }
        }
        move.cancel()
    }
    calendarApiDetails?.let { ErrorDetailsDialog(it) { calendarApiDetails = null } }
    reportResetPrompt?.let { prompt -> CalendarReportResetDialog(prompt.consent.count,
        onCancel = { reportResetPrompt = null },
        onMove = {
            val pending = reportResetPrompt
            reportResetPrompt = null
            if (pending != null) { approvedReportReset = pending.consent; pending.proceed() }
        }) }
    dayEditConsent?.let { message -> AlertDialog(
        onDismissRequest = { dayEditConsent = null }, title = { Text("조정한 시간을 적용할까요?") }, text = { Text(message) },
        confirmButton = { TextButton(onClick = { dayEditConsent = null; applyDayEdit(true) }) { Text("적용하기") } },
        dismissButton = { DialogDismissButton(onClick = { dayEditConsent = null }) { Text("계속 조정하기") } },
    ) }
    if (askTimeReview && reportResetPrompt == null && monthTimeReview != null) AlertDialog(
        onDismissRequest = { if (!dateOnlySaving) askTimeReview = false },
        title = { Text("일 보기에서 조정할까요?") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(monthTimeReview.message)
            Text(dateOnlyProblem?.let { "기존 시간으로는 날짜만 이동할 수 없어요. ${it.message} 일 보기에서 시간을 조정해 주세요." }
                ?: "‘날짜만 이동’을 누르면 기존 시간을 유지해 이동해요.", fontSize = 12.sp,
                color = if (dateOnlyProblem == null) CalendarMuted else Color(0xFFC44F5B))
            dateOnlyError?.let { Text(it.replace(" 세부 메시지를 확인해 주세요.", ""), color = Color(0xFFC44F5B)) }
            dateOnlyApiError?.let { ErrorDetailsLink(it) }
        } },
        confirmButton = { TextButton(enabled = !dateOnlySaving && storage == PlanStorage.Ready,
            onClick = { askTimeReview = false; adjustMoveTime() }) { Text("시간 조정하기") } },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DialogDismissButton(enabled = !dateOnlySaving, onClick = { askTimeReview = false }) { Text("취소") }
                TextButton(enabled = dateOnlyEnabled,
                    colors = ButtonDefaults.textButtonColors(disabledContainerColor = Color(0xFFE5E5E8), disabledContentColor = Color(0xFFAAAAAA)),
                    onClick = {
                        val current = move.draft
                        val ordinal = current?.entry?.planOrdinal
                        if (current != null && ordinal != null) withReportResetConsent(plans,
                            listOf(com.swpp.licenseplanner.domain.CalendarTimeEdit(ordinal, current.entry.id,
                                monthMoveStart(current.entry, current.start.toLocalDate()))), ::moveDateOnly)
                    }) {
                    Text(if (dateOnlySaving) "이동하는 중…" else "날짜만 이동")
                }
            }
        },
    )
    // 직접 수정하기 and 자동 수정하기 on a session's conflict notice open the move here.
    LaunchedEffect(calendar.pendingMove, listed) {
        val request = calendar.pendingMove ?: return@LaunchedEffect
        val entry = listed.firstOrNull { it.planOrdinal == request.ordinal && it.id == request.scheduleId }
        if (entry == null) {
            // Home may still be loading the plan's rows; wait for them, but drop a request that never matches.
            kotlinx.coroutines.delay(5_000)
            if (calendar.pendingMove === request) calendar.pendingMove = null
            return@LaunchedEffect
        }
        calendar.pendingMove = null
        if (!canStartCalendarMove(entry, plansByOrdinal[request.ordinal], currentMinute())) return@LaunchedEffect
        val start = request.start ?: entry.start
        calendar.show(CalendarView.Week, start.toLocalDate())
        move.open(CalendarMoveDraft(entry, start, timed = true,
            origin = CalendarMoveOrigin.Detail, auto = request.start != null))
        scope.launch {
            withFrameNanos { }
            val minute = start.hour * 60 + start.minute
            calendar.weekScroll.animateScrollTo(with(density) { ((minute - 60).coerceAtLeast(0).dp * calendar.timeScale).toPx() }.toInt())
        }
    }
    // Start plan-change and new-plan previews at their first study session, rather than midnight.
    LaunchedEffect(examPreview?.ordinal, newPlan?.ordinal, calendar.view) {
        if ((examPreview == null && newPlan == null) || calendar.view != CalendarView.Week) return@LaunchedEffect
        val first = entries.filter { it.preview }.minByOrNull { it.start } ?: return@LaunchedEffect
        withFrameNanos { }
        val minute = first.start.hour * 60 + first.start.minute
        calendar.weekScroll.animateScrollTo(with(density) { ((minute - 60).coerceAtLeast(0).dp * calendar.timeScale).toPx() }.toInt())
    }
    // A session located from the conflict list is scrolled into view and outlined for 4 seconds.
    LaunchedEffect(conflictBatch?.ready) {
        if (conflictBatch?.ready != true) return@LaunchedEffect
        val first = conflictBatch.edits.minByOrNull { it.start } ?: entries.filter {
            (it.planOrdinal to it.id) in conflictBatch.targets }.minByOrNull { it.start }?.let {
                com.swpp.licenseplanner.domain.CalendarTimeEdit(it.planOrdinal!!, it.id, it.start) } ?: return@LaunchedEffect
        calendar.show(CalendarView.Week, first.start.toLocalDate())
        withFrameNanos { }
        calendar.weekScroll.animateScrollTo(with(density) { ((first.start.hour * 60 + first.start.minute - 60).coerceAtLeast(0).dp * calendar.timeScale).toPx() }.toInt())
    }
    LaunchedEffect(conflictBatch?.completed) {
        if (conflictBatch?.completed == true) {
            calendar.complete(CalendarSuccess.ConflictAdjusted)
            onBatchClose()
        }
    }
    LaunchedEffect(spotlight) {
        val key = spotlight ?: return@LaunchedEffect
        val entry = listed.firstOrNull { it.planOrdinal == key.first && it.id == key.second }
        if (entry != null) {
            withFrameNanos { }
            val minute = entry.start.hour * 60 + entry.start.minute
            calendar.weekScroll.animateScrollTo(with(density) { ((minute - 90).coerceAtLeast(0).dp * calendar.timeScale).toPx() }.toInt())
        }
        delay(4000)
        if (calendar.spotlight == key) calendar.spotlight = null
    }
    LaunchedEffect(progress) {
        when (move.follow(progress)) {
            CalendarMoveFollow.Moved -> {
                val moved = move.draft
                finishMove(moved)
                if (moved != null && !moved.entry.preview && examPreview == null && newPlan == null && conflictBatch == null)
                    calendar.complete(CalendarSuccess.ScheduleMoved)
            }
            CalendarMoveFollow.Close -> finishMove(move.draft)
            CalendarMoveFollow.Reopen -> move.reopen()
            CalendarMoveFollow.Stay -> Unit
        }
    }
    // A page change or scroll moves the drop targets under a still finger.
    LaunchedEffect(move) {
        snapshotFlow { Triple(move.dateCells.toMap(), move.timeColumns.toMap(), move.dragging) }.collect { move.retarget() }
    }
    LaunchedEffect(move.dragging, move.edge) {
        edgeDwell.snapTo(0f)
        if (!move.dragging || move.edge == 0 || dayEdit != null) return@LaunchedEffect
        while (true) {
            if (calendarAnimationsEnabled(animationResolver)) {
                edgeDwell.animateTo(1f, tween(CALENDAR_EDGE_DWELL_MS.toInt(), easing = LinearEasing))
            } else delay(CALENDAR_EDGE_DWELL_MS)
            calendar.page(move.edge.toLong())
            edgeDwell.snapTo(0f)
        }
    }
    val timedScroll = when (calendar.view) {
        CalendarView.Week -> calendar.weekScroll
        CalendarView.Day -> calendar.dayScroll
        else -> null
    }
    move.edgeWidth = with(density) { 28.dp.toPx() }
    LaunchedEffect(move.dragging, timedScroll) {
        val scroll = timedScroll ?: return@LaunchedEffect
        if (!move.dragging) return@LaunchedEffect
        val zone = with(density) { 44.dp.toPx() }
        val speed = with(density) { 9.dp.toPx() }
        while (true) {
            withFrameNanos { }
            val viewport = move.timeViewport
            val y = move.pointer.y
            if (viewport.isEmpty || move.pointer == Offset.Unspecified) continue
            val delta = when {
                y < viewport.top + zone -> -speed
                y > viewport.bottom - zone -> speed
                else -> 0f
            }
            if (delta != 0f) scroll.scrollBy(delta)
        }
    }
    fun confirmMove() {
        val current = move.draft ?: return
        val ordinal = current.entry.planOrdinal
        if (conflictBatch != null && ordinal != null) {
            if (onBatchStage(ordinal, current.entry.id, current.start)) move.cancel()
            else scope.launch { snackbar.showSnackbar("이 위치로는 조정할 수 없어요. 날짜와 학습 기록을 확인해 주세요.") }
        } else if (monthTimeReview != null) {
            askTimeReview = true
        } else if (ordinal != null) {
            withReportResetConsent(plans, listOf(com.swpp.licenseplanner.domain.CalendarTimeEdit(ordinal, current.entry.id, current.start))) {
                if (onMoveSubmit?.invoke(ordinal, current.entry.id, current.start) == true)
                    move.submitted(CalendarMoveSubmission(ordinal, current.entry.id, current.start))
                else scope.launch { snackbar.showSnackbar("지금은 옮길 수 없어요. 진행 중인 작업이 끝난 뒤 다시 확인해 주세요.") }
            }
        }
    }
    BackHandler(enabled = overviewShown) { calendar.closeOverview() }
    BackHandler(enabled = createMenuOpen) { createMenuOpen = false }
    BackHandler(enabled = move.active && progress != CalendarMoveProgress.Sending) { closeMove() }
    BackHandler(enabled = examPreview != null && !examPreview.saving && !move.active) { examPreview?.onCancel?.invoke() }
    BackHandler(enabled = newPlan != null && examPreview == null && !newPlan.deleting) { (newPlan?.onBack ?: newPlan?.onConfirm)?.invoke() }
    BackHandler(enabled = conflictBatch != null && !move.active) {
        if (conflictBatch?.applying != true) { onBatchClose(); calendar.conflictListOpen = true }
    }
    BackHandler(enabled = dayEdit != null) { if (!dayEditSaving) closeDayEdit() }
    if (choosingDiagnosis) TodayDiagnosisDialog(activePlans, diagnosisBlockReason,
        onSelect = { ordinal ->
            if (onDiagnose?.invoke(ordinal) == true) { choosingDiagnosis = false; calendar.todayOpen = false }
        }, onClose = { choosingDiagnosis = false })
    if (calendar.todayOpen && !choosingDiagnosis && storage in setOf(PlanStorage.Ready, PlanStorage.Saving, PlanStorage.SaveFailure) && onQuickReport != null) {
        val todayEntries = todayCalendarEntries(entries, today)
        val todayExams = activePlans.filter { WireDateTime.parseOrNull(it.original.examDate)?.toLocalDate() == today }
            .map { "${Certifications.nameFor(it.original.certificationId)} ${it.displayName}" }
        TodaySessionsDialog(today, todayEntries, todayExams, canReport,
            planName = { plansByOrdinal[it]?.displayName ?: "계획 $it" },
            percentFor = { ordinal, id -> plansByOrdinal[ordinal]?.checkInFor(id)?.percent },
            onReport = onQuickReport,
            storage = storage,
            onRetrySave = onRetrySave,
            onDiagnose = onDiagnose?.let { { choosingDiagnosis = true } },
            diagnosisEnabled = activePlans.isNotEmpty(),
            onOpen = { entry -> calendar.todayOpen = false; openEntry(entry) },
            onClose = { calendar.todayOpen = false })
    }
    if (conflictBatch != null && !conflictBatch.completed && (conflictBatch.loading || conflictBatch.applying || !conflictBatch.ready))
        ConflictBatchDialog(conflictBatch, onClose = { onBatchClose(); calendar.conflictListOpen = true }, onRetry = onBatchRetry, onPermission = onBatchPermission)
    conflictBatch?.confirmationMessage?.let { message -> AlertDialog(
        onDismissRequest = onBatchDismissConsent, title = { Text("선호 시간 밖의 변경을 적용할까요?") },
        text = { Text(message) }, confirmButton = { TextButton(onClick = onBatchConsent) { Text("확인") } },
        dismissButton = { DialogDismissButton(onClick = onBatchDismissConsent) { Text("계속 조정하기") } }) }
    if (calendar.conflictListOpen) CalendarConflictList(conflicts, onLocate = calendar::locate,
        onClose = { calendar.conflictListOpen = false }, scrollState = calendar.conflictScroll,
        onAutoFix = if (conflictBatch == null) ({
            val keys = conflicts.mapNotNull { conflict -> conflict.entry.planOrdinal?.let { it to conflict.entry.id } }
            if (onBatchStart(keys)) { calendar.dismissLocation(); calendar.conflictListOpen = false }
        }) else null)
    CalendarPlanDrawer(plans, savedPlans.size, hidden, storage, calendar.view, currentDate, phoneDisplay.drawerNote(),
        { browseView(it, selectedDate) },
        onOpenPlan, onCreate, onAdjust, onToggle = calendar::setPlanVisible,
        reload = { planReload(it, adjustment) }, onReload = onReloadPlan, conflictCount = conflicts.size,
        onConflicts = { calendar.conflictListOpen = true }, onOverview = onOverview, onEvaluator = onEvaluator,
        onSettings = onSettings, openRequested = calendar.settingsDrawerReturn, onVisibilityChanged = { drawerVisible = it },
        onOpenHandled = { calendar.settingsDrawerReturn = false }) { openList ->
    val timeline = calendar.view == CalendarView.Week || calendar.view == CalendarView.Day
    val batchShown = conflictBatch != null && conflictBatch.ready && !conflictBatch.completed && draft == null
    val hasPreview = batchShown || dayEdit != null || examPreview != null || newPlan != null || draft != null
    val calendarActions: @Composable (Boolean, Modifier) -> Unit = { floating, actionModifier ->
        Row(actionModifier.fillMaxWidth().onGloballyPositioned { actionsBounds = it.boundsInRoot() }
            .padding(start = 20.dp, end = 20.dp, top = if (floating) 0.dp else 20.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.Start, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                PlanLoadFeedback(if (completionFeedback != null) PlanLoadPhase.Complete else planLoadFeedback,
                    createMenuOpen, floating, completionMessage = completionFeedback?.success?.message)
            }
            Box {
            // Keep the popup mounted through the exit animation. Animate only its drawing,
            // so the menu stays anchored above + without changing the calendar's layout.
            if (createMenuOpen || createMenuReveal > 0f) Popup(
                alignment = Alignment.BottomEnd,
                offset = IntOffset(0, -with(density) { 68.dp.roundToPx() }),
                onDismissRequest = { createMenuOpen = false },
                properties = PopupProperties(focusable = true),
            ) {
                Column(Modifier.padding(6.dp).graphicsLayer {
                    alpha = createMenuReveal
                    translationY = (1f - createMenuReveal) * 18.dp.toPx()
                    scaleX = 0.96f + 0.04f * createMenuReveal
                    scaleY = 0.96f + 0.04f * createMenuReveal
                    transformOrigin = TransformOrigin(1f, 1f)
                }, horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CalendarQuickAction(CalendarIcon.Edit, "학습 계획 생성", storage == PlanStorage.Ready) {
                        createMenuOpen = false
                        onCreate()
                    }
                    if (hasDraft) CalendarQuickAction(CalendarIcon.Clock, "이어서 만들기", storage == PlanStorage.Ready) {
                        createMenuOpen = false
                        onResume()
                    }
                    if (onAddSession != null) CalendarQuickAction(CalendarIcon.Calendar, "학습 일정 생성", storage == PlanStorage.Ready) {
                        createMenuOpen = false
                        onAddSession(calendar.selectedDate)
                    }
                    if (overviewOffered(calendar.view, previewing)) {
                        CalendarQuickActionLabel("전체 학습 현황", calendar::toggleOverview) {
                            QuickOverviewButton(overviewShown, onClick = calendar::toggleOverview)
                        }
                    }
                    if (onQuickReport != null) CalendarQuickActionLabel("오늘의 일정", { calendar.todayOpen = true }) {
                        Surface(onClick = { calendar.todayOpen = true }, shape = CircleShape,
                            color = if (calendar.todayOpen) CalendarActionStyle.selectedBackground else CalendarActionStyle.background,
                            shadowElevation = CalendarActionStyle.elevation,
                            modifier = Modifier.size(CalendarActionStyle.size).testTag("today-schedule-button")
                                .semantics { contentDescription = "오늘의 일정" }) {
                            Box(contentAlignment = Alignment.Center) {
                                CalendarIconGlyph(CalendarIcon.CalendarCheck, if (calendar.todayOpen) CalendarActionStyle.selectedForeground else CalendarActionStyle.foreground)
                            }
                        }
                    }
                }
            }
            Surface(onClick = { createMenuOpen = !createMenuOpen }, shape = CircleShape,
                color = if (createMenuOpen) CalendarActionStyle.selectedBackground else CalendarActionStyle.background,
                shadowElevation = CalendarActionStyle.elevation,
                modifier = Modifier.size(CalendarActionStyle.toggleSize).testTag("calendar-actions-toggle").semantics {
                    contentDescription = if (createMenuOpen) "빠른 메뉴 닫기" else "빠른 메뉴 열기"
                    stateDescription = if (createMenuOpen) "펼쳐짐" else "접힘"
                }) {
                Box(contentAlignment = Alignment.Center) {
                    Text("+", Modifier.graphicsLayer { rotationZ = createMenuRotation }, fontSize = 32.sp,
                        color = if (createMenuOpen) CalendarActionStyle.selectedForeground else CalendarActionStyle.foreground)
                }
            }
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
    Scaffold(
        modifier = Modifier.testTag("calendar-home").pointerInput(calendar) {
            // Observe without consuming: dates, entries, scrolling and return buttons keep their gestures.
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val dismissMenu = createMenuOpen && !actionsBounds.contains(down.position)
                val locationRevision = calendar.locationRevision
                do {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                } while (event.changes.any { it.pressed })
                if (calendar.locationRevision == locationRevision) calendar.dismissLocation()
                if (dismissMenu) createMenuOpen = false
            }
        },
        containerColor = Color.White,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            Row(
                Modifier.fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .height(68.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                // Recovery warnings also need attention when the affected plan is hidden from the calendar.
                val recoveryPending = plans.any { !it.isDemo && it.recovery == com.swpp.licenseplanner.domain.PlanRecovery.ReloadRequired }
                CalendarIconButton(CalendarIcon.Menu, "계획 목록", dot = conflicts.isNotEmpty() || recoveryPending,
                    enabled = dayEdit == null,
                    attentionDescription = listOfNotNull("충돌 일정 있음".takeIf { conflicts.isNotEmpty() },
                        "최신 계획 확인 필요".takeIf { recoveryPending }).joinToString(", "), onClick = openList)
                val title = periodTitle(calendar.view, calendar.anchor)
                Text(toolbarTitle(calendar.view, calendar.anchor),
                    Modifier.testTag("calendar-period-title").semantics { contentDescription = title }
                        .clickable(enabled = dayEdit == null) { calendar.show(calendar.view, currentDate()) }.padding(4.dp),
                    fontSize = if (calendar.view == CalendarView.Month || calendar.view == CalendarView.Week) 25.sp else 24.sp,
                    fontWeight = FontWeight.SemiBold, letterSpacing = (-1.2).sp, maxLines = 1, color = Color(0xFF202124))
                Column(Modifier.weight(1f)) {
                    if (calendar.view != CalendarView.Year) Text(calendar.anchor.year.toString(), fontSize = 11.sp, color = Color(0xFF858585))
                    DemoBadge()
                }
                val unit = if (calendar.view == CalendarView.Month) "달" else calendar.view.label
                CalendarIconButton(CalendarIcon.Prev, "이전 $unit", enabled = dayEdit == null) { pageCalendar(-1) }
                CalendarIconButton(CalendarIcon.Next, "다음 $unit", enabled = dayEdit == null) { pageCalendar(1) }
                CalendarIconButton(CalendarIcon.Search, "일정 검색", enabled = dayEdit == null, onClick = onSearch)
                TodayButton(currentDate(), enabled = dayEdit == null) { calendar.show(calendar.view, currentDate()) }
                ContextHelpButton(ContextHelpTopic.CALENDAR)
            }
        },
        bottomBar = {
            val mainContentKey = when {
                batchShown -> "batch"
                dayEdit != null -> "day-edit"
                examPreview != null && draft == null -> "exam"
                newPlan != null && draft == null -> "new-plan"
                draft != null -> "move"
                else -> "actions"
            }
            CalendarBottomContainer(visible = calendar.view != CalendarView.Year || hasPreview, preview = hasPreview,
                navigationPadding = !timeline || hasPreview || overviewShown,
                topOverlay = { if (draft != null) CalendarMoveHandle(move,
                    calendar.view == CalendarView.Week || calendar.view == CalendarView.Day) }) {
                if (calendar.view != CalendarView.Year && (!hasPreview || monthMinimum)) {
                    bottomContentState.SaveableStateProvider("base") {
                val sheet = when {
                    overviewShown -> CalendarBottomSheet.Overview
                    calendar.view == CalendarView.Month && calendar.agendaExpanded -> CalendarBottomSheet.Agenda
                    else -> CalendarBottomSheet.None
                }
                AnimatedContent(targetState = sheet, modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                    contentAlignment = Alignment.TopCenter,
                    transitionSpec = {
                        (fadeIn(tween(200, delayMillis = 70)) togetherWith fadeOut(tween(130)))
                            .using(SizeTransform(clip = true, sizeAnimationSpec = { _, _ -> snap() }))
                    }, label = "calendar bottom sheet") { shown ->
                    when (shown) {
                        CalendarBottomSheet.Overview -> Column {
                            QuickOverviewSheet(
                                remember(plans, hidden, today) { quickOverviewProgress(plans, hidden, today) },
                                onOpenPage = onOverview, onClose = calendar::closeOverview)
                            // Floating controls stay at the screen bottom, just like the month actions.
                            if (timeline) Box(Modifier.fillMaxWidth().height(90.dp))
                        }
                        // Keep the outgoing sheet's full layout until the shared transition finishes.
                        CalendarBottomSheet.Agenda -> CalendarAgenda(calendar, entries, plans.size, storage, openEntry,
                            expanded = true)
                        CalendarBottomSheet.None -> Box(Modifier.fillMaxWidth().height(0.dp))
                    }
                }
                    }
                }
                bottomContentState.SaveableStateProvider(mainContentKey) {
            if (conflictBatch != null && conflictBatch.ready && !conflictBatch.completed && draft == null) {
                val recoveryTarget = plans.firstOrNull { owner -> conflictBatch.sources.any { it.ordinal == owner.ordinal } && planReload(owner, adjustment) != null }
                ConflictBatchSheet(conflictBatch, reload = recoveryTarget?.let { planReload(it, adjustment) },
                    onReload = { recoveryTarget?.ordinal?.let(onReloadPlan) }, expanded = conflictBatchExpanded, onExpandedChange = { conflictBatchExpanded = it }, onConfirm = {
                        withReportResetConsent(conflictBatch.sources, conflictBatch.edits, onBatchConfirm)
                    },
                    onCancel = {
                        reportResetPrompt = null; approvedReportReset = null
                        onBatchClose(); calendar.conflictListOpen = true
                    }, onRetry = onBatchRetry,
                    onLocate = { edit ->
                        calendar.show(CalendarView.Week, edit.start.toLocalDate())
                        scope.launch { calendar.weekScroll.animateScrollTo(with(density) {
                            ((edit.start.hour * 60 + edit.start.minute - 60).coerceAtLeast(0).dp * calendar.timeScale).toPx() }.toInt()) }
                    })
            } else if (dayEdit != null) {
                CalendarDayEditSheet(dayEdit!!, dayEditSaving, move.active, dayEditError, apiError = dayEditApiError,
                    onConfirm = { dayEdit?.let { edit -> withReportResetConsent(edit.sources, edit.edits) { applyDayEdit(false) } } }, onCancel = ::closeDayEdit)
            } else if (examPreview != null && draft == null) Box(Modifier.fillMaxWidth()) {
                ExamPreviewSheet(examPreview)
            } else if (newPlan != null && draft == null) Box(Modifier.fillMaxWidth()) {
                NewPlanSheet(newPlan)
            // A preview sheet replaces the day agenda and the + button instead of stacking on them.
            } else if (draft != null) Box(Modifier.fillMaxWidth()) {
                CalendarMoveSheet(
                    state = move,
                    draft = draft,
                    entries = entries,
                    problem = problem.takeUnless { it == CalendarMoveProblem.StudyOverlap && (monthTimeReview != null || conflictBatch != null) },
                    progress = progress,
                    timeline = calendar.view == CalendarView.Week || calendar.view == CalendarView.Day,
                    onConfirm = ::confirmMove,
                    onCancel = ::closeMove,
                    onConfirmOutside = onMoveConfirmOutside,
                    onRecheck = onMoveRecheck,
                    onRetry = onMoveRetry,
                    reload = moveReload,
                    onReload = { move.submission?.ordinal?.let(onReloadPlan) },
                    onChooseAgain = {
                        onMoveCancel()
                        move.reopen()
                    },
                )
            } else if (calendar.view == CalendarView.Month) calendarActions(false, Modifier)
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().calendarMoveTracking(move)) {
            conflictNotices()
            if (storage == PlanStorage.LoadFailure || storage == PlanStorage.SaveFailure) {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StorageAlert(storage, onRetryLoad, onRetrySave)
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
            CalendarSwipePager(calendar.view, calendar.anchor, Modifier.fillMaxSize().calendarMovePager(move), ::pageCalendar,
                onEmptyTap = { if (calendar.view == CalendarView.Month) calendar.expandAgenda(false) },
                onSwipeUp = if (calendar.view == CalendarView.Month) ({ calendar.expandAgenda(true) }) else null,
                onSwipeDown = if (overviewShown || (calendar.view == CalendarView.Month && calendar.agendaExpanded)) ({
                    calendar.expandAgenda(false)
                    calendar.closeOverview()
                }) else null,
                enabled = !move.active && dayEdit == null && timedZoom == null, dragPaging = move.dragging && dayEdit == null) { anchor, adjacent ->
                val pageMove = if (adjacent) null else move
                val page = Modifier.fillMaxSize()
                val scroll = when (calendar.view) {
                    CalendarView.Year -> calendar.yearScroll
                    CalendarView.Week -> calendar.weekScroll
                    CalendarView.Day -> calendar.dayScroll
                    CalendarView.Month -> calendar.agendaScroll
                }
                val pageScroll = if (adjacent) remember(anchor) { ScrollState(scroll.value) } else scroll
                when (calendar.view) {
                    CalendarView.Year -> CalendarYear(anchor.year, today, shownEntries, exams, pageScroll,
                        page, onMonth = { browseView(CalendarView.Month, it.atDay(1)) },
                        onDay = { browseView(CalendarView.Day, it) }, periodEnd = periodEnd)
                    CalendarView.Month -> CalendarMonth(YearMonth.from(anchor), anchor, today, shownEntries, exams, page,
                        onSelect = { date ->
                            if (move.active) move.pickDate(date) else {
                                calendar.show(CalendarView.Month, date)
                                calendar.expandAgenda(true)
                            }
                        }, onEntry = openEntry, move = pageMove, canMove = canMove, unavailable = unavailableDate,
                        compact = if (monthMinimum) calendar.agendaExpanded || overviewShown else if (draft != null) move.sheetExpanded else
                            (calendar.agendaExpanded || overviewShown) && !previewing, periodEnd = periodEnd,
                        layoutEntries = if (monthMinimum || monthDragging) entries else shownEntries)
                    CalendarView.Week, CalendarView.Day -> TimedCalendar(calendar.view.range(anchor), today,
                        shownEntries, exams, pageScroll, page, onDay = { if (!move.active) browseView(CalendarView.Day, it) },
                        onEntry = openEntry, move = pageMove, canMove = canMove, now = currentMinute(), periodEnd = periodEnd,
                        preferredAvailability = movingAvailability,
                        timeScale = calendar.timeScale, onTimeScale = { calendar.timeScale = it },
                        onZoomToDay = { date ->
                            if (timedZoom == null) timedZoom = CalendarViewZoom(date, true, calendar.view, calendar.anchor, calendar.weekScroll.value)
                        },
                        onZoomToWeek = { date ->
                            if (dayEdit == null && timedZoom == null) {
                                timedZoom = CalendarViewZoom(date, false, calendar.view, calendar.anchor, calendar.dayScroll.value)
                            }
                        }, zoomTransition = timedZoom.takeUnless { adjacent },
                        onZoomFinished = { finished ->
                            if (timedZoom === finished) {
                                if (calendar.view == finished.fromView && calendar.anchor == finished.fromAnchor) {
                                    val targetScroll = if (finished.toDay) calendar.dayScroll else calendar.weekScroll
                                    targetScroll.dispatchRawDelta((finished.scroll - targetScroll.value).toFloat())
                                    browseView(if (finished.toDay) CalendarView.Day else CalendarView.Week, finished.date, preserveTime = true)
                                    scope.launch { withFrameNanos { }; targetScroll.scrollTo(finished.scroll) }
                                }
                                timedZoom = null
                            }
                        })
                }
            }
            if (examPreview != null || newPlan != null) Box(Modifier.align(Alignment.BottomEnd).padding(end = 22.dp, bottom = 12.dp)) {
                AgentCommentButton(examPreview?.agentSummary ?: newPlan?.agentSummary,
                    enabled = examPreview?.saving != true && newPlan?.deleting != true)
            }
            if (move.dragging && dayEdit == null) CalendarEdgeZones(move.edge, edgeDwell.value, Modifier.matchParentSize())
            if (calendar.conflictReturn && !move.active) ConflictReturnNotice(
                Modifier.align(Alignment.BottomCenter).padding(start = 20.dp, end = 20.dp, top = 16.dp,
                    bottom = if (timeline && !hasPreview) 84.dp else 16.dp),
                onReturn = { calendar.dismissLocation(); calendar.conflictListOpen = true },
                onDismiss = calendar::dismissLocation)
            if (deletedPlan && !move.active) SessionUndoNotice(
                Modifier.align(Alignment.BottomCenter).padding(start = 20.dp, end = 20.dp, top = 16.dp,
                    bottom = if (timeline && !hasPreview) 84.dp else 16.dp), onUndoPlanDelete,
                "계획을 삭제했어요")
            else if (deletedSession != null && !move.active) SessionUndoNotice(
                Modifier.align(Alignment.BottomCenter).padding(start = 20.dp, end = 20.dp, top = 16.dp,
                    bottom = if (timeline && !hasPreview) 84.dp else 16.dp), onUndoDelete)
            else if (editNotice != null && !move.active) SessionEditNotice(
                Modifier.align(Alignment.BottomCenter).padding(start = 20.dp, end = 20.dp, top = 16.dp,
                    bottom = if (timeline && !hasPreview) 84.dp else 16.dp), editNotice, onDismissEditNotice)
            val planReturn = calendar.planReturn
            if (planReturn != null && !calendar.conflictReturn && !move.active) ConflictReturnNotice(
                Modifier.align(Alignment.BottomCenter).padding(start = 20.dp, end = 20.dp, top = 16.dp,
                    bottom = if (timeline && !hasPreview) 84.dp else 16.dp),
                label = "계획 상세로 돌아가기",
                onReturn = { calendar.dismissLocation(); onReturnToPlan(planReturn) },
                onDismiss = calendar::dismissLocation)
            }
            // Evaluator builds show 테스트 참여 및 피드백 at the end of the side panel instead.
        }
    }
    // Anchor to the whole screen, so opening the overview never lifts the action row.
    if (timeline && !hasPreview) calendarActions(true,
        Modifier.align(Alignment.BottomCenter).navigationBarsPadding().testTag("floating-calendar-actions"))
    }
    }
}

@Composable
private fun CalendarQuickAction(icon: CalendarIcon, label: String, enabled: Boolean, onClick: () -> Unit) {
    CalendarQuickActionLabel(label, onClick, enabled) {
        Surface(onClick = onClick, enabled = enabled, shape = CircleShape, color = CalendarActionStyle.background,
            shadowElevation = CalendarActionStyle.elevation,
            modifier = Modifier.size(CalendarActionStyle.size).semantics { contentDescription = label }) {
            Box(contentAlignment = Alignment.Center) {
                CalendarIconGlyph(icon, color = if (enabled) CalendarActionStyle.foreground else Color(0xFFAAAAAA))
            }
        }
    }
}

@Composable
private fun CalendarQuickActionLabel(label: String, onClick: () -> Unit, enabled: Boolean = true,
    icon: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(12.dp),
            color = CalendarActionStyle.background, shadowElevation = CalendarActionStyle.elevation) {
            Text(label, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), fontSize = 14.sp,
                color = if (enabled) CalendarActionStyle.foreground else Color(0xFFAAAAAA))
        }
        icon()
    }
}

private enum class CalendarBottomSheet { None, Agenda, Overview }

private val CalendarMuted = Color(0xFF777E79)
private val CalendarToday = Color(0xFF2B8A57)

/** The toolbar title of calendar-prototype: the month, the date in day view, the year in year view. */
internal fun toolbarTitle(view: CalendarView, anchor: LocalDate): String = when (view) {
    CalendarView.Year -> "${anchor.year}년"
    CalendarView.Day -> "${anchor.monthValue}월 ${anchor.dayOfMonth}일"
    CalendarView.Month, CalendarView.Week -> "${anchor.monthValue}월"
}

/** A 32×44 toolbar icon button; [dot] adds the prototype's small red mark. */
@Composable
internal fun CalendarIconButton(icon: CalendarIcon, label: String, dot: Boolean = false, enabled: Boolean = true,
    attentionDescription: String = "충돌 일정 있음", onClick: () -> Unit) {
    Box(Modifier.size(32.dp, 44.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick)
        .semantics {
            contentDescription = label
            if (dot) stateDescription = attentionDescription
        }, contentAlignment = Alignment.Center) {
        CalendarIconGlyph(icon, color = if (enabled) CalendarActionStyle.foreground else Color(0xFFBBBBBF))
        if (dot) Box(Modifier.align(Alignment.Center).offset(10.dp, 9.dp).size(8.dp)
            .background(Color.White, CircleShape).padding(1.dp).background(Color(0xFFC94A55), CircleShape))
    }
}

/** The prototype's today button: today's date in a rounded square. */
@Composable
private fun TodayButton(today: LocalDate, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.size(32.dp, 44.dp).alpha(if (enabled) 1f else .35f).clip(CircleShape).clickable(enabled = enabled, onClick = onClick)
        .semantics { contentDescription = "오늘로 이동" }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(25.dp).drawBehind { todayBox(CalendarActionStyle.foreground) }, contentAlignment = Alignment.Center) {
            Text(today.dayOfMonth.toString(), fontSize = 11.sp, lineHeight = 11.sp, fontWeight = FontWeight.SemiBold, color = CalendarActionStyle.foreground)
        }
    }
}

@Composable
internal fun CalendarNavButton(symbol: String, label: String, fontSize: Int = 22, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = MaterialTheme.shapes.small, color = Color.White, modifier = Modifier.size(48.dp).semantics { contentDescription = label }) {
        Box(contentAlignment = Alignment.Center) { Text(symbol, fontSize = fontSize.sp, color = Color(0xFF34373A)) }
    }
}

@Composable
private fun CalendarMonth(
    month: YearMonth,
    selected: LocalDate,
    today: LocalDate,
    entries: List<CalendarEntry>,
    examDates: Set<LocalDate>,
    modifier: Modifier = Modifier,
    onSelect: (LocalDate) -> Unit,
    onEntry: (CalendarEntry) -> Unit,
    move: CalendarMoveState? = null,
    canMove: (CalendarEntry) -> Boolean = { false },
    unavailable: (LocalDate) -> Boolean = { false },
    compact: Boolean = false,
    periodEnd: LocalDate? = examDates.maxOrNull(),
    layoutEntries: List<CalendarEntry> = entries,
) {
    val dates = remember(month) { calendarDays(month) }
    val motion = calendarAnimationsEnabled(LocalContext.current.contentResolver)
    val compactFraction by animateFloatAsState(if (compact) 1f else 0f,
        animationSpec = if (motion) tween(320) else snap(), label = "month event compactness")
    val byDate = remember(dates, entries) { dates.associateWith { date -> entries.filter { it.covers(date) } } }
    val layoutByDate = remember(dates, layoutEntries) { dates.associateWith { date -> layoutEntries.filter { it.covers(date) } } }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(35.dp).padding(horizontal = 10.dp)) {
            listOf("일", "월", "화", "수", "목", "금", "토").forEachIndexed { index, day ->
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    Text(day, fontSize = 12.sp, color = when (index) { 0 -> CalendarSunday; 6 -> CalendarSaturday; else -> Color(0xFF888888) })
                }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(bottom = 8.dp)) {
        val weeks = dates.chunked(7)
        val fontScale = LocalDensity.current.fontScale
        val rowHeights = weeks.map { week ->
            val needed = week.maxOf { date -> monthCellMinimumHeight(layoutByDate[date].orEmpty().size,
                date in examDates, compactFraction, fontScale) }.dp
            (maxHeight / weeks.size).coerceAtLeast(needed)
        }
        val monthScroll = rememberScrollState()
        Column(Modifier.fillMaxWidth().verticalScroll(monthScroll,
            enabled = rowHeights.fold(0.dp) { sum, height -> sum + height } > maxHeight)) {
        weeks.forEachIndexed { weekIndex, week ->
            Row(Modifier.fillMaxWidth().height(rowHeights[weekIndex]).padding(horizontal = 10.dp)) {
                week.forEachIndexed { dayIndex, date ->
                    val outsidePeriod = !isInStudyPeriod(date, today, periodEnd)
                    val leftEdge = dayIndex == 0 || isInStudyPeriod(date.minusDays(1), today, periodEnd)
                    val rightEdge = dayIndex == 6 || isInStudyPeriod(date.plusDays(1), today, periodEnd)
                    val topEdge = weekIndex == 0 || isInStudyPeriod(date.minusWeeks(1), today, periodEnd)
                    val bottomEdge = weekIndex == weeks.lastIndex || isInStudyPeriod(date.plusWeeks(1), today, periodEnd)
                    val shadeShape = RoundedCornerShape(
                        topStart = if (leftEdge && topEdge) 12.dp else 0.dp,
                        topEnd = if (rightEdge && topEdge) 12.dp else 0.dp,
                        bottomEnd = if (rightEdge && bottomEdge) 12.dp else 0.dp,
                        bottomStart = if (leftEdge && bottomEdge) 12.dp else 0.dp)
                    val dayEntries = byDate[date].orEmpty()
                    val inMonth = YearMonth.from(date) == month
                    val target = move?.draft?.takeIf { it.start.toLocalDate() == date } != null
                    val blocked = unavailable(date)
                    val capacity = monthCellEventCapacity(rowHeights[weekIndex].value, dayEntries.size,
                        date in examDates, compactFraction, fontScale)
                    Column(
                        Modifier.weight(1f).fillMaxHeight()
                            .then(if (outsidePeriod) Modifier.clip(shadeShape) else Modifier)
                            .studyPeriodShade(outsidePeriod)
                            .calendarDropTarget(move, date, timed = false)
                            .then(when {
                                target && blocked -> Modifier.background(Color(0xFFFFF0F1), RoundedCornerShape(8.dp))
                                    .border(2.dp, Color(0xFFD85A61), RoundedCornerShape(8.dp))
                                target -> Modifier.background(Color(0xFFEDF5F0), RoundedCornerShape(5.dp))
                                blocked -> Modifier.background(Color(0xFFF6F6F7), RoundedCornerShape(6.dp))
                                else -> Modifier
                            })
                            .padding(horizontal = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.padding(top = (3 - compactFraction).dp, bottom = (6 - 4 * compactFraction).dp)
                                .size((32 - 8 * compactFraction).dp,
                                    maxOf(34 - 10 * compactFraction, (22 - 4 * compactFraction) * fontScale).dp)
                                .alpha(if (blocked) 0.32f else 1f)
                                .background(if (date == today) CalendarToday else Color.Transparent, CircleShape)
                                .then(when {
                                    date == today -> Modifier
                                    date in examDates && inMonth -> Modifier.border(1.dp, Color(0xFFE4A7AF), CircleShape)
                                    date == selected -> Modifier.border(1.dp, Color(0xFFD2D3D5), CircleShape)
                                    else -> Modifier
                                })
                                .clickable { onSelect(date) }
                                .semantics { contentDescription = "${date.year}년 ${date.monthValue}월 ${date.dayOfMonth}일, 일정 ${dayEntries.size}개" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(date.dayOfMonth.toString(), fontSize = (17 - 3 * compactFraction).sp,
                                lineHeight = (22 - 4 * compactFraction).sp,
                                color = when {
                                    date == today -> Color.White
                                    // Outside the month the weekend colors stay, faded like the other days.
                                    !inMonth -> calendarDayColor(date, Color(0xFFC6C7C9)).let { if (it == Color(0xFFC6C7C9)) it else it.copy(alpha = 0.4f) }
                                    date in examDates -> Color(0xFFB52E3C)
                                    else -> calendarDayColor(date, Color(0xFF202124))
                                }, fontWeight = if (date in examDates && date != today) FontWeight.Bold else FontWeight.Normal)
                        }
                        if (date in examDates) {
                            ExamDateTag(Modifier.clickable { onSelect(date) }, monthChip = true,
                                bottomGap = (4 - 2 * compactFraction).dp)
                        }
                        val visible = dayEntries.sortedByDescending { it.preview }
                            .take(capacity).sortedBy { it.start }
                        visible.forEachIndexed { index, entry ->
                            val extra = if (index >= 3) compactFraction else 1f
                            val normalHeight = if (entry.preview) 17f else 19f
                            CalendarEntryChip(entry, date, today, Modifier.padding(bottom = ((4 - 2 * compactFraction) * extra).dp).fillMaxWidth()
                                .height(((normalHeight + (4 - normalHeight) * compactFraction) * extra).dp)
                                .alpha(extra)
                                .alpha(if (blocked && !entry.preview) 0.32f else 1f)
                                .calendarMoveHandle(move, entry, timed = false, enabled = canMove(entry)),
                                onClick = { onEntry(entry) }, compactFraction = compactFraction)
                        }
                        val hidden = dayEntries.size - capacity
                        if (hidden > 0) Text("+${hidden}개 더", Modifier.clickable { onSelect(date) }
                            .semantics { contentDescription = "${calendarLongDate(date)} 숨겨진 일정 ${hidden}개 더 보기" },
                            fontSize = 8.sp, lineHeight = 10.sp, color = CalendarMuted, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        }
        }
    }
}

/** Minimum for the fixed labels; events adapt to the remaining height instead of expanding the row. */
internal fun monthCellMinimumHeight(count: Int, exam: Boolean, fraction: Float, fontScale: Float): Float {
    val compact = fraction.coerceIn(0f, 1f)
    val date = 9f - 5f * compact + maxOf(34f - 10f * compact, (22f - 4f * compact) * fontScale)
    return date + (if (exam) 19f * fontScale + 4f - 2f * compact else 0f) +
        (if (count > 0) 10f * fontScale else 0f) + 5f
}

/** Reserve the exam label and +N line before choosing up to three chips or five compact bars. */
internal fun monthCellEventCapacity(height: Float, count: Int, exam: Boolean, fraction: Float, fontScale: Float): Int {
    val compact = fraction.coerceIn(0f, 1f)
    val maximum = minOf(count, if (compact > 0f) 5 else 3)
    val fixed = monthCellMinimumHeight(0, exam, compact, fontScale)
    return (maximum downTo 0).firstOrNull { visible ->
        val events = minOf(visible, 3) * (23f - 17f * compact) +
            (visible - minOf(visible, 3)) * compact * (23f - 17f * compact)
        fixed + events + (if (count > visible) 10f * fontScale else 0f) <= height + .01f
    } ?: 0
}

internal fun calendarAgendaExpandedHeight(screenHeight: Dp) = (screenHeight * .32f).coerceIn(180.dp, 280.dp)

@Composable
private fun CalendarAgenda(
    calendar: CalendarHomeState,
    entries: List<CalendarEntry>,
    planCount: Int,
    storage: PlanStorage,
    onEntry: (CalendarEntry) -> Unit,
    expanded: Boolean = calendar.agendaExpanded,
) {
    val date = calendar.selectedDate
    val collapsed = 0.dp
    val expandedHeight = calendarAgendaExpandedHeight(LocalConfiguration.current.screenHeightDp.dp)
    val motion = calendarAnimationsEnabled(LocalContext.current.contentResolver)
    val hosted = LocalCalendarBottomContainer.current
    val directResize = LocalCalendarBottomDirectResize.current
    val sheetDensity = LocalDensity.current.density
    var dragOffset by remember { mutableStateOf(0f) }
    val targetHeight = if (expanded) (expandedHeight - dragOffset.dp).coerceAtLeast(0.dp) else collapsed
    val animatedHeight by animateDpAsState(targetHeight,
        if (motion && dragOffset == 0f) tween(320) else snap(), label = "day sheet height")
    Column(Modifier.fillMaxWidth().height(if (hosted) targetHeight else animatedHeight).clipToBounds().testTag("calendar-day-sheet")
        .dragDownToDismiss(onProgress = { dragOffset = it / sheetDensity; directResize(it > 0f) },
            onDismiss = { calendar.expandAgenda(false) })
        .pointerInput(date) {
            var dx = 0f
            detectHorizontalDragGestures(
                onDragStart = { dx = 0f },
                onDragEnd = {
                    val days = calendarSwipePage(dx / density, 0f, false)
                    if (days != 0L) calendar.show(CalendarView.Month, date.plusDays(days))
                },
                onHorizontalDrag = { change, amount ->
                    change.consume()
                    dx += amount
                },
            )
        }) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFFEEEEEE)))
        Crossfade(targetState = date to calendar.agendaScroll, animationSpec = if (motion) tween(240) else snap(),
            modifier = Modifier.weight(1f), label = "day sheet date") { (shown, scroll) ->
            val dateEntries = remember(shown, entries) { entries.filter { it.covers(shown) } }
            Row(Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Column(Modifier.width(128.dp)) {
                    Text("${shown.dayOfMonth}일 ${shown.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.KOREAN)}",
                        fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text("${shown.year}년 ${shown.monthValue}월", Modifier.padding(top = 10.dp),
                        fontSize = 11.sp, color = CalendarMuted)
                }
                Column(Modifier.weight(1f).verticalScroll(scroll)) {
                    if (dateEntries.isEmpty()) {
                        Text(if (planCount == 0 && storage == PlanStorage.Ready) "아직 만든 계획이 없어요." else "일정이 없습니다",
                            Modifier.padding(top = 15.dp), fontSize = 13.sp, color = Color(0xFF999999))
                    } else dateEntries.forEach { entry ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onEntry(entry) }
                            .semantics { contentDescription = entry.accessibilityLabel() }.padding(bottom = 11.dp),
                            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            Box(Modifier.width(3.dp).height(36.dp).background(entryColor(entry), RoundedCornerShape(2.dp)))
                            Column {
                                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    if (entry.conflict) WarningBadge(Modifier.padding(top = 1.dp), 14.dp)
                                    Text(entry.title, modifier = Modifier.weight(1f),
                                        fontSize = 11.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                Text(if (entry.allDay) "종일" else "${entry.start.toLocalTime()} – ${entry.end.toLocalTime()}",
                                    fontSize = 10.sp, color = CalendarMuted)
                                if (!entry.phone) Text(entry.statusLabel(), fontSize = 10.sp, color = CalendarMuted)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The side zones that page the calendar after a drag rests in them, as in calendar-prototype. */
@Composable
private fun CalendarEdgeZones(edge: Int, progress: Float, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.SpaceBetween) {
        listOf(-1 to ("‹" to "이전"), 1 to ("›" to "다음")).forEach { (side, label) ->
            Box(Modifier.width(28.dp).fillMaxHeight()
                .background(if (edge == side) Color(0x332B8A57) else Color(0x14000000))) {
                if (edge == side) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .fillMaxHeight(progress.coerceIn(0f, 1f)).background(Color(0x55438D60)))
                Column(Modifier.align(Alignment.Center), verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label.first, fontSize = 18.sp, color = Color(0xFF34373A))
                    Text(label.second, fontSize = 9.sp, color = Color(0xFF34373A))
                }
            }
        }
    }
}

/**
 * Storage notices beneath the drawer actions. The saved count lives in the section heading;
 * only in-progress saves and failed changes need an additional message.
 */
internal fun planCountNote(storage: PlanStorage, shown: Int, saved: Int): String? = when (storage) {
    PlanStorage.Loading, PlanStorage.LoadFailure -> null
    PlanStorage.Saving -> "계획 ${shown}개를 기기에 저장하는 중이에요."
    PlanStorage.SaveFailure ->
        if (shown == saved) "계획 ${shown}개의 마지막 변경을 기기에 저장하지 못했어요."
        else "지금 화면에는 계획 ${shown}개가 있지만, 기기에 저장된 계획은 ${saved}개예요."
    PlanStorage.Ready -> null
}

/** Ordinals whose shown entry is not the saved one, e.g. a new plan or result whose save failed. */
internal fun unsavedOrdinals(plans: List<SessionPlan>, savedPlans: List<SessionPlan>): Set<Int> {
    val saved = savedPlans.associateBy { it.ordinal }
    return plans.filter { saved[it.ordinal] != it }.mapTo(mutableSetOf()) { it.ordinal }
}

/**
 * A failed read or save of the device's plans, with its retry. Both retries use local storage
 * only; nothing is sent to the server.
 */
@Composable
internal fun StorageAlert(storage: PlanStorage, onRetryLoad: () -> Unit, onRetrySave: () -> Unit) {
    when (storage) {
        PlanStorage.LoadFailure -> {
            AlertCard(
                "저장된 계획을 불러오지 못했어요",
                "기기에 저장된 계획은 지우거나 바꾸지 않았어요. 불러오기 전에는 계획을 만들거나 조정할 수 없어요.",
            )
            PrimaryButton("다시 불러오기", onRetryLoad)
        }
        PlanStorage.SaveFailure -> {
            AlertCard(
                "기기에 계획을 저장하지 못했어요",
                "화면에 보이는 마지막 변경은 아직 저장되지 않아 앱을 닫으면 사라질 수 있어요. " +
                    "저장하기 전에는 계획을 만들거나 조정할 수 없어요. 다시 저장해도 서버에 요청을 다시 보내지 않아요.",
            )
            PrimaryButton("다시 저장하기", onRetrySave)
        }
        else -> Unit
    }
}

internal const val LOADING_SAVED_PLANS = "저장된 계획을 불러오는 중이에요"
