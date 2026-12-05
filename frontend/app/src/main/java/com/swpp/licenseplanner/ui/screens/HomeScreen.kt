package com.swpp.licenseplanner.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.swpp.licenseplanner.ui.components.LoadingBlock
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
    currentMinute: () -> LocalDateTime = { currentDate().atStartOfDay() },
    adjustment: AdjustmentSelection = AdjustmentSelection(),
    reviewingMove: Boolean = false,
    /** Sends a confirmed calendar move through the adjustment flow; null disables dragging. */
    onMoveSubmit: ((ordinal: Int, scheduleId: String, start: LocalDateTime) -> Boolean)? = null,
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
    onQuickReport: ((Int, String, Int) -> Boolean)? = null,
    canReport: (Int, String) -> Boolean = { _, _ -> false },
) {
    val today = currentDate()
    val selectedDate = calendar.selectedDate
    val hidden = calendar.hiddenPlans
    val activePlans = remember(plans, hidden) { plans.filter { it.ordinal !in hidden } }
    val phone = (phoneDisplay as? CalendarDisplay.Ready)?.events.orEmpty()
    val located = calendar.spotlight?.first?.takeIf { it in hidden }
    val listed = remember(activePlans, notices, phone, located, calendar.spotlight, examPreview, newPlan?.ordinal, deletedSession,
        sendingDeletions) {
        // An unsaved exam change shows its proposed rows; a new plan blinks whole until it is confirmed.
        val previewPlan = examPreview?.let { preview -> plans.firstOrNull { it.ordinal == preview.ordinal } }
            ?.let { it.copy(current = it.current.copy(schedules = examPreview.rows)) }
            ?: newPlan?.let { preview -> plans.firstOrNull { it.ordinal == preview.ordinal } }
        val blinking = examPreview?.placed ?: previewPlan?.current?.schedules?.map { it.scheduleId }?.toSet().orEmpty()
        val visiblePlans = if (previewPlan == null) activePlans
            else activePlans.filter { it.ordinal != previewPlan.ordinal } + previewPlan
        val shown = calendarEntries(visiblePlans, notices, phone).map { entry ->
            if (previewPlan != null && entry.planOrdinal == previewPlan.ordinal && entry.id in blinking) {
                entry.copy(preview = true, previewLabel = if (examPreview != null) "바뀔 일정 미리보기" else "새 계획 미리보기")
            } else entry
        }
        // A session of a hidden plan located from its detail screen is shown alone while outlined.
        val extra = plans.firstOrNull { it.ordinal == located }?.let { plan ->
            calendarEntries(listOf(plan), notices).filter { it.id == calendar.spotlight?.second }
        }.orEmpty()
        (shown + extra).filterNot {
            it.planOrdinal != null && (it.planOrdinal to it.id).let { key -> key == deletedSession || key in sendingDeletions }
        }
            .sortedWith(compareBy({ it.start }, { it.planOrdinal }, { it.id }))
    }
    val conflicts = remember(listed) { calendarConflicts(listed, currentMinute()).sortedBy { it.entry.start } }
    val spotlight = calendar.spotlight
    val entries = remember(listed, conflicts, spotlight) {
        withConflictMarks(listed, conflicts).map { if (spotlight == it.planOrdinal to it.id) it.copy(spotlight = true) else it }
    }
    val exams = remember(activePlans, examPreview) {
        activePlans.filter { it.ordinal != examPreview?.ordinal }
            .mapNotNull { WireDateTime.parseOrNull(it.original.examDate)?.toLocalDate() }.toSet() +
            listOfNotNull(examPreview?.after)
    }
    var createMenuOpen by remember { mutableStateOf(false) }
    var todayOpen by rememberSaveable { mutableStateOf(false) }
    val move = rememberCalendarMoveState()
    // A drag keeps the bottom panel as it was: collapsed stays collapsed, expanded stays expanded.
    LaunchedEffect(calendar.agendaExpanded, move.draft == null) {
        if (move.draft == null) move.sheetExpanded = calendar.agendaExpanded
    }
    val density = LocalDensity.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val plansByOrdinal = remember(plans) { plans.associateBy { it.ordinal } }
    val draft = move.draft
    val shownEntries = remember(entries, draft) { draft?.let { calendarMovePreviewEntries(entries, it) } ?: entries }
    val problem = draft?.let { current -> plansByOrdinal[current.entry.planOrdinal]?.let { calendarMoveProblem(current, it, currentMinute()) } }
    val progress = move.submission?.let { calendarMoveProgress(it, adjustment, reviewingMove) }
    val shortenedAsk = adjustment.manual?.shortened.orEmpty()
    if (move.submission != null && shortenedAsk.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = onMoveCancel,
            title = { Text("30분보다 짧아지는 일정이 생겨요.") },
            text = { Column { shortenedAsk.forEach { Text(shortenedSessionLine(it)) } } },
            confirmButton = { TextButton(onClick = onMoveRecheck) { Text("옮기기") } },
            dismissButton = { TextButton(onClick = onMoveCancel) { Text("취소") } },
        )
    }
    val previewing = examPreview != null || newPlan != null || move.active
    val overviewShown = calendar.overviewOpen && overviewOffered(calendar.view, previewing)
    LaunchedEffect(previewing) { if (previewing) calendar.closeOverview() }
    val movesEnabled = onMoveSubmit != null && storage == PlanStorage.Ready && examPreview == null && newPlan == null
    val canMove: (CalendarEntry) -> Boolean = { entry ->
        movesEnabled && move.submission == null &&
            (entry.preview || (draft == null && canStartCalendarMove(entry, plansByOrdinal[entry.planOrdinal], currentMinute())))
    }
    val openEntry: (CalendarEntry) -> Unit = { entry -> if (!move.active) onOpenEntry(entry) }
    // While a session is moved, dates it cannot be moved to are dimmed as in the prototype.
    val unavailableDate: (LocalDate) -> Boolean = { date ->
        val current = move.draft
        val owner = current?.entry?.planOrdinal?.let(plansByOrdinal::get)
        current != null && owner != null &&
            // A reported session stays on its own date; an unreported one may not go to a past date.
            ((if (owner.checkInFor(current.entry.id) != null) date != current.entry.start.toLocalDate() else date < today) ||
                calendarMoveProblem(current.copy(start = monthMoveStart(current.entry, date)), owner, LocalDate.MIN.atStartOfDay()) in
                setOf(CalendarMoveProblem.BeforePreparation, CalendarMoveProblem.AfterExam))
    }
    fun finishMove(moved: CalendarMoveDraft?) {
        move.cancel()
        val ordinal = moved?.entry?.planOrdinal
        if (moved?.origin == CalendarMoveOrigin.Detail && ordinal != null) onReturnToSession(ordinal, moved.entry.id)
    }
    fun closeMove() {
        if (move.submission != null) onMoveCancel()
        onMoveClosed()
        finishMove(move.draft)
    }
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
        calendar.show(CalendarView.Month, start.toLocalDate())
        move.open(CalendarMoveDraft(entry, start, timed = start.toLocalTime() != entry.start.toLocalTime(),
            origin = CalendarMoveOrigin.Detail, auto = request.start != null))
    }
    // A session located from the conflict list is scrolled into view and outlined for 4 seconds.
    LaunchedEffect(spotlight) {
        val key = spotlight ?: return@LaunchedEffect
        val entry = listed.firstOrNull { it.planOrdinal == key.first && it.id == key.second }
        if (entry != null) {
            withFrameNanos { }
            val minute = entry.start.hour * 60 + entry.start.minute
            calendar.weekScroll.animateScrollTo(with(density) { (minute - 90).coerceAtLeast(0).dp.toPx() }.toInt())
        }
        delay(4000)
        if (calendar.spotlight == key) calendar.spotlight = null
    }
    LaunchedEffect(progress) {
        when (move.follow(progress)) {
            CalendarMoveFollow.Moved -> {
                val moved = move.draft
                finishMove(moved)
                if (moved != null && moved.origin == CalendarMoveOrigin.Calendar) snackbar.showSnackbar(
                    "일정을 옮겼어요 · ${calendarMoveHeading(moved.start.toLocalDate())} " + calendarMoveTimes(moved.start, moved.end))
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
        if (!move.dragging || move.edge == 0) return@LaunchedEffect
        while (true) {
            delay(CALENDAR_EDGE_DWELL_MS)
            calendar.page(move.edge.toLong())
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
    BackHandler(enabled = overviewShown) { calendar.closeOverview() }
    BackHandler(enabled = move.active && progress != CalendarMoveProgress.Sending) { closeMove() }
    BackHandler(enabled = examPreview != null && !examPreview.saving && !move.active) { examPreview?.onCancel?.invoke() }
    BackHandler(enabled = newPlan != null && examPreview == null && !newPlan.deleting) { newPlan?.onConfirm?.invoke() }
    if (todayOpen && onQuickReport != null) {
        val todayEntries = entries.filter { it.covers(today) && !it.preview }.sortedBy { it.start }
        val todayExams = activePlans.filter { WireDateTime.parseOrNull(it.original.examDate)?.toLocalDate() == today }
            .map { "${Certifications.nameFor(it.original.certificationId)} ${it.displayName}" }
        TodaySessionsDialog(today, todayEntries, todayExams, canReport,
            planName = { plansByOrdinal[it]?.displayName ?: "계획 $it" },
            percentFor = { ordinal, id -> plansByOrdinal[ordinal]?.checkInFor(id)?.percent },
            onReport = onQuickReport,
            onOpen = { entry -> todayOpen = false; openEntry(entry) },
            onClose = { todayOpen = false })
    }
    if (calendar.conflictListOpen) CalendarConflictList(conflicts, onLocate = calendar::locate,
        onClose = { calendar.conflictListOpen = false })
    CalendarPlanDrawer(plans, savedPlans.size, hidden, storage, calendar.view, currentDate, phoneDisplay.drawerNote(),
        { calendar.show(it, selectedDate) },
        onOpenPlan, onCreate, onAdjust, onToggle = calendar::setPlanVisible,
        reload = { planReload(it, adjustment) }, onReload = onReloadPlan, conflictCount = conflicts.size,
        onConflicts = { calendar.conflictListOpen = true }, onOverview = onOverview, onEvaluator = onEvaluator) { openList ->
    Scaffold(
        modifier = Modifier.testTag("calendar-home"),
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
                // The prototype marks the menu while a shown session has a calendar conflict.
                CalendarIconButton(CalendarIcon.Menu, "계획 목록", dot = conflicts.isNotEmpty(), onClick = openList)
                val title = periodTitle(calendar.view, calendar.anchor)
                Text(toolbarTitle(calendar.view, calendar.anchor),
                    Modifier.testTag("calendar-period-title").semantics { contentDescription = title }
                        .clickable { calendar.show(calendar.view, currentDate()) }.padding(4.dp),
                    fontSize = if (calendar.view == CalendarView.Month || calendar.view == CalendarView.Week) 25.sp else 24.sp,
                    fontWeight = FontWeight.SemiBold, letterSpacing = (-1.2).sp, maxLines = 1, color = Color(0xFF202124))
                Column(Modifier.weight(1f)) {
                    if (calendar.view != CalendarView.Year) Text(calendar.anchor.year.toString(), fontSize = 11.sp, color = Color(0xFF858585))
                    DemoBadge()
                }
                val unit = if (calendar.view == CalendarView.Month) "달" else calendar.view.label
                CalendarIconButton(CalendarIcon.Prev, "이전 $unit") { calendar.page(-1) }
                CalendarIconButton(CalendarIcon.Next, "다음 $unit") { calendar.page(1) }
                CalendarIconButton(CalendarIcon.Search, "일정 검색", onClick = onSearch)
                TodayButton(currentDate()) { calendar.show(calendar.view, currentDate()) }
                ContextHelpButton(ContextHelpTopic.CALENDAR)
            }
        },
        bottomBar = {
            if (examPreview != null && draft == null) Box(Modifier.fillMaxWidth().navigationBarsPadding()) {
                ExamPreviewSheet(examPreview)
            } else if (newPlan != null && draft == null) Box(Modifier.fillMaxWidth().navigationBarsPadding()) {
                NewPlanSheet(newPlan)
            // A preview sheet replaces the day agenda and the + button instead of stacking on them.
            } else if (draft != null) Box(Modifier.fillMaxWidth().navigationBarsPadding()) {
                CalendarMoveSheet(
                    state = move,
                    draft = draft,
                    entries = entries,
                    problem = problem,
                    progress = progress,
                    timeline = calendar.view == CalendarView.Week || calendar.view == CalendarView.Day,
                    onAdjustTime = {
                        move.adjustTime()
                        calendar.show(CalendarView.Day, draft.start.toLocalDate())
                        scope.launch {
                            withFrameNanos { }
                            val minute = draft.start.hour * 60 + draft.start.minute
                            calendar.dayScroll.animateScrollTo(with(density) { (minute - 90).coerceAtLeast(0).dp.toPx() }.toInt())
                        }
                    },
                    onConfirm = {
                        val ordinal = draft.entry.planOrdinal
                        if (ordinal != null && onMoveSubmit?.invoke(ordinal, draft.entry.id, draft.start) == true) {
                            move.submitted(CalendarMoveSubmission(ordinal, draft.entry.id, draft.start))
                        } else if (ordinal != null) {
                            scope.launch { snackbar.showSnackbar("지금은 옮길 수 없어요. 진행 중인 작업이 끝난 뒤 다시 확인해 주세요.") }
                        }
                    },
                    onCancel = ::closeMove,
                    onConfirmOutside = onMoveConfirmOutside,
                    onRecheck = onMoveRecheck,
                    onRetry = onMoveRetry,
                    onChooseAgain = {
                        onMoveCancel()
                        move.reopen()
                    },
                )
            } else Box(Modifier.fillMaxWidth().navigationBarsPadding()) {
                if (overviewShown) {
                    QuickOverviewSheet(remember(plans, hidden, today) { quickOverviewProgress(plans, hidden, today) },
                        onOpenPage = onOverview, onClose = calendar::closeOverview)
                } else if (calendar.view == CalendarView.Month) {
                    CalendarAgenda(calendar, entries, plans.size, storage, openEntry)
                }
                if (overviewOffered(calendar.view, previewing)) {
                    QuickOverviewButton(overviewShown, Modifier.align(Alignment.BottomEnd).padding(end = 90.dp, bottom = 21.dp),
                        onClick = calendar::toggleOverview)
                }
                Box(Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 16.dp)) {
                    Surface(
                        onClick = { createMenuOpen = true },
                        shape = CircleShape,
                        color = Color(0xFFF1F2F4),
                        modifier = Modifier.size(58.dp).semantics { contentDescription = "계획 또는 일정 생성" },
                    ) { Box(contentAlignment = Alignment.Center) { Text("+", fontSize = 32.sp) } }
                    DropdownMenu(expanded = createMenuOpen, onDismissRequest = { createMenuOpen = false }) {
                        DropdownMenuItem(text = { Text("학습 계획 생성") }, enabled = storage == PlanStorage.Ready, onClick = {
                            createMenuOpen = false
                            onCreate()
                        })
                        if (hasDraft) DropdownMenuItem(text = { Text("이어서 만들기") }, enabled = storage == PlanStorage.Ready, onClick = {
                            createMenuOpen = false
                            onResume()
                        })
                        if (onQuickReport != null) DropdownMenuItem(text = { Text("오늘의 일정") }, onClick = {
                            createMenuOpen = false
                            todayOpen = true
                        })
                        if (onAddSession != null) DropdownMenuItem(text = { Text("학습 일정 추가") }, enabled = storage == PlanStorage.Ready,
                            onClick = {
                                createMenuOpen = false
                                onAddSession(calendar.selectedDate)
                            })
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().calendarMoveTracking(move)) {
            conflictNotices()
            if (storage == PlanStorage.Loading) LoadingBlock(LOADING_SAVED_PLANS)
            if (storage == PlanStorage.LoadFailure || storage == PlanStorage.SaveFailure) {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StorageAlert(storage, onRetryLoad, onRetrySave)
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
            CalendarSwipePager(calendar.view, calendar.anchor, Modifier.fillMaxSize().calendarMovePager(move), calendar::page,
                onEmptyTap = { if (calendar.view == CalendarView.Month) calendar.expandAgenda(false) },
                enabled = !move.active) { anchor, adjacent ->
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
                        page, onMonth = { calendar.show(CalendarView.Month, it.atDay(1)) },
                        onDay = { calendar.show(CalendarView.Day, it) })
                    CalendarView.Month -> CalendarMonth(YearMonth.from(anchor), anchor, today, shownEntries, exams, page,
                        onSelect = { date ->
                            if (move.active) move.pickDate(date) else calendar.show(CalendarView.Month, date)
                        }, onEntry = openEntry, move = pageMove, canMove = canMove, unavailable = unavailableDate)
                    CalendarView.Week, CalendarView.Day -> TimedCalendar(calendar.view.range(anchor), today,
                        shownEntries, exams, pageScroll, page, onDay = { if (!move.active) calendar.show(CalendarView.Day, it) },
                        onEntry = openEntry, move = pageMove, canMove = canMove, now = currentMinute())
                }
            }
            if (move.dragging) CalendarEdgeZones(move.edge, Modifier.matchParentSize())
            if (calendar.conflictReturn && !move.active) ConflictReturnNotice(
                Modifier.align(Alignment.BottomCenter).padding(horizontal = 20.dp, vertical = 16.dp),
                onReturn = { calendar.conflictReturn = false; calendar.conflictListOpen = true },
                onDismiss = { calendar.conflictReturn = false })
            if (deletedPlan && !move.active) SessionUndoNotice(
                Modifier.align(Alignment.BottomCenter).padding(horizontal = 20.dp, vertical = 16.dp), onUndoPlanDelete,
                "계획을 삭제했어요")
            else if (deletedSession != null && !move.active) SessionUndoNotice(
                Modifier.align(Alignment.BottomCenter).padding(horizontal = 20.dp, vertical = 16.dp), onUndoDelete)
            else if (editNotice != null && !move.active) SessionEditNotice(
                Modifier.align(Alignment.BottomCenter).padding(horizontal = 20.dp, vertical = 16.dp), editNotice, onDismissEditNotice)
            val planReturn = calendar.planReturn
            if (planReturn != null && !calendar.conflictReturn && !move.active) ConflictReturnNotice(
                Modifier.align(Alignment.BottomCenter).padding(horizontal = 20.dp, vertical = 16.dp),
                label = "계획 상세로 돌아가기",
                onReturn = { calendar.planReturn = null; onReturnToPlan(planReturn) },
                onDismiss = { calendar.planReturn = null })
            }
            // Evaluator builds show 테스트 참여 및 피드백 at the end of the side panel instead.
        }
    }
    }
}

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
internal fun CalendarIconButton(icon: CalendarIcon, label: String, dot: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.size(32.dp, 44.dp).clip(CircleShape).clickable(onClick = onClick)
        .semantics {
            contentDescription = label
            if (dot) stateDescription = "충돌 일정 있음"
        }, contentAlignment = Alignment.Center) {
        CalendarIconGlyph(icon)
        if (dot) Box(Modifier.align(Alignment.Center).offset(10.dp, 9.dp).size(8.dp)
            .background(Color.White, CircleShape).padding(1.dp).background(Color(0xFFC94A55), CircleShape))
    }
}

/** The prototype's today button: today's date in a rounded square. */
@Composable
private fun TodayButton(today: LocalDate, onClick: () -> Unit) {
    Box(Modifier.size(32.dp, 44.dp).clip(CircleShape).clickable(onClick = onClick)
        .semantics { contentDescription = "오늘로 이동" }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(25.dp).drawBehind { todayBox(Color(0xFF202124)) }, contentAlignment = Alignment.Center) {
            Text(today.dayOfMonth.toString(), fontSize = 11.sp, lineHeight = 11.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF202124))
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
) {
    val dates = remember(month) { calendarDays(month) }
    val byDate = remember(dates, entries) { dates.associateWith { date -> entries.filter { it.covers(date) } } }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(35.dp).padding(horizontal = 10.dp)) {
            listOf("일", "월", "화", "수", "목", "금", "토").forEachIndexed { index, day ->
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    Text(day, fontSize = 12.sp, color = when (index) { 0 -> CalendarSunday; 6 -> CalendarSaturday; else -> Color(0xFF888888) })
                }
            }
        }
        dates.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 10.dp)) {
                week.forEach { date ->
                    val dayEntries = byDate[date].orEmpty()
                    val inMonth = YearMonth.from(date) == month
                    val target = move?.draft?.takeIf { it.start.toLocalDate() == date } != null
                    val blocked = unavailable(date)
                    Column(
                        Modifier.weight(1f).fillMaxHeight().calendarDropTarget(move, date, timed = false)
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
                            Modifier.padding(top = 3.dp, bottom = 6.dp).size(32.dp, 34.dp).alpha(if (blocked) 0.32f else 1f)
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
                            Text(date.dayOfMonth.toString(), fontSize = 17.sp,
                                color = when {
                                    date == today -> Color.White
                                    // Outside the month the weekend colors stay, faded like the other days.
                                    !inMonth -> calendarDayColor(date, Color(0xFFC6C7C9)).let { if (it == Color(0xFFC6C7C9)) it else it.copy(alpha = 0.4f) }
                                    date in examDates -> Color(0xFFB52E3C)
                                    else -> calendarDayColor(date, Color(0xFF202124))
                                }, fontWeight = if (date in examDates && date != today) FontWeight.Bold else FontWeight.Normal)
                        }
                        if (date in examDates) {
                            ExamDateTag(Modifier.clickable { onSelect(date) })
                        }
                        val visible = dayEntries.sortedByDescending { it.preview }.take(3).sortedBy { it.start }
                        visible.forEach { entry ->
                            CalendarEntryChip(entry, date, today, Modifier.padding(bottom = 4.dp).fillMaxWidth()
                                .height(if (entry.preview) 17.dp else 19.dp)
                                .alpha(if (blocked && !entry.preview) 0.32f else 1f)
                                .calendarMoveHandle(move, entry, timed = false, enabled = canMove(entry)),
                                onClick = { onEntry(entry) })
                        }
                        if (dayEntries.size > 3) Text("+${dayEntries.size - 3}개 더", fontSize = 8.sp, color = CalendarMuted, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarAgenda(
    calendar: CalendarHomeState,
    entries: List<CalendarEntry>,
    planCount: Int,
    storage: PlanStorage,
    onEntry: (CalendarEntry) -> Unit,
) {
    val date = calendar.selectedDate
    val collapsed = 153.dp
    val expanded = (LocalConfiguration.current.screenHeightDp.dp / 2).coerceAtLeast(collapsed)
    val motion = calendarAnimationsEnabled(LocalContext.current.contentResolver)
    val animatedHeight by animateDpAsState(if (calendar.agendaExpanded) expanded else collapsed,
        if (motion) tween(320) else snap(), label = "day sheet height")
    var dragHeight by remember { mutableStateOf<Dp?>(null) }
    Column(Modifier.fillMaxWidth().height(dragHeight ?: animatedHeight).testTag("calendar-day-sheet")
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
        val label = if (calendar.agendaExpanded) "선택 날짜 일정 접기" else "선택 날짜 일정 펼치기"
        Box(Modifier.fillMaxWidth().height(48.dp)
            .pointerInput(collapsed, expanded) {
                detectVerticalDragGestures(
                    onDragStart = { dragHeight = animatedHeight },
                    onDragEnd = {
                        calendar.expandAgenda((dragHeight ?: animatedHeight) > (collapsed + expanded) / 2)
                        dragHeight = null
                    },
                    onDragCancel = { dragHeight = null },
                    onVerticalDrag = { change, amount ->
                        change.consume()
                        dragHeight = ((dragHeight ?: animatedHeight) - amount.toDp()).coerceIn(collapsed, expanded)
                    },
                )
            }.clickable { calendar.expandAgenda(!calendar.agendaExpanded) }
            .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(36.dp, 4.dp).background(Color(0xFFDFDFDF), RoundedCornerShape(3.dp)))
        }
        Crossfade(targetState = date to calendar.agendaScroll, animationSpec = if (motion) tween(240) else snap(),
            modifier = Modifier.weight(1f), label = "day sheet date") { (shown, scroll) ->
            val dateEntries = remember(shown, entries) { entries.filter { it.covers(shown) } }
            Row(Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Column(Modifier.width(128.dp)) {
                    Text("${shown.dayOfMonth}일 ${shown.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.KOREAN)}",
                        fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text("${shown.year}년 ${shown.monthValue}월", Modifier.padding(top = 10.dp),
                        fontSize = 11.sp, color = CalendarMuted)
                }
                Column(Modifier.weight(1f).verticalScroll(scroll).padding(end = 98.dp)) {
                    if (dateEntries.isEmpty()) {
                        Text(if (planCount == 0 && storage == PlanStorage.Ready) "아직 만든 계획이 없어요." else "일정이 없습니다",
                            Modifier.padding(top = 15.dp), fontSize = 13.sp, color = Color(0xFF999999))
                    } else dateEntries.forEach { entry ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onEntry(entry) }
                            .semantics { contentDescription = entry.accessibilityLabel() }.padding(bottom = 11.dp),
                            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            Box(Modifier.width(3.dp).height(36.dp).background(entryColor(entry), RoundedCornerShape(2.dp)))
                            Column {
                                Text(if (entry.conflict) "! ${entry.title}" else entry.title,
                                    fontSize = 11.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
private fun CalendarEdgeZones(edge: Int, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.SpaceBetween) {
        listOf(-1 to ("‹" to "이전"), 1 to ("›" to "다음")).forEach { (side, label) ->
            Column(Modifier.width(28.dp).fillMaxHeight()
                .background(if (edge == side) Color(0x332B8A57) else Color(0x14000000)),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label.first, fontSize = 18.sp, color = Color(0xFF34373A))
                Text(label.second, fontSize = 9.sp, color = Color(0xFF34373A))
            }
        }
    }
}

/**
 * The plan count under the home actions. Only a saved collection is called saved; before the
 * saved plans are read nothing is claimed, and after a failed save the shown and saved counts differ.
 */
internal fun planCountNote(storage: PlanStorage, shown: Int, saved: Int): String? = when (storage) {
    PlanStorage.Loading, PlanStorage.LoadFailure -> null
    PlanStorage.Saving -> "계획 ${shown}개를 기기에 저장하는 중이에요."
    PlanStorage.SaveFailure ->
        if (shown == saved) "계획 ${shown}개의 마지막 변경을 기기에 저장하지 못했어요."
        else "지금 화면에는 계획 ${shown}개가 있지만, 기기에 저장된 계획은 ${saved}개예요."
    PlanStorage.Ready -> if (shown == 0) "아직 만든 계획이 없어요." else "저장된 계획 ${shown}개가 있어요."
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
