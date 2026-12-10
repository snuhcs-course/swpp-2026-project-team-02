package com.swpp.licenseplanner.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.swpp.licenseplanner.data.ApiError
import com.swpp.licenseplanner.domain.Certifications
import com.swpp.licenseplanner.domain.PlanGrouping
import com.swpp.licenseplanner.domain.PlanRecovery
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.PlanSession
import com.swpp.licenseplanner.data.AvailabilityWire
import com.swpp.licenseplanner.domain.WeekPlan
import com.swpp.licenseplanner.domain.WeeklyTimeUsageCalculator
import com.swpp.licenseplanner.domain.WireDateTime
import com.swpp.licenseplanner.ui.AdjustmentSelection
import com.swpp.licenseplanner.ui.AdjustmentState
import com.swpp.licenseplanner.ui.PlanStorage
import com.swpp.licenseplanner.ui.RemovedStudySchedule
import com.swpp.licenseplanner.ui.adjustmentMessage
import com.swpp.licenseplanner.ui.components.AlertCard
import com.swpp.licenseplanner.ui.components.AppScreen
import com.swpp.licenseplanner.ui.components.Heading
import com.swpp.licenseplanner.ui.components.LoadingBlock
import com.swpp.licenseplanner.ui.components.MutedBox
import com.swpp.licenseplanner.ui.components.NavIcon
import com.swpp.licenseplanner.ui.components.Note
import com.swpp.licenseplanner.ui.components.OutlinedCard
import com.swpp.licenseplanner.ui.components.PrimaryButton
import com.swpp.licenseplanner.ui.components.SecondaryButton
import com.swpp.licenseplanner.ui.components.Tag
import com.swpp.licenseplanner.ui.reloadMessage
import com.swpp.licenseplanner.ui.theme.Ink
import java.time.LocalDateTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

/**
 * What the adjustment screen offers. Recovery comes from the stored plan, so reopening a plan
 * shows its reload or missing state even after the transient outcome was cleared.
 */
internal enum class AdjustmentMode { Missing, ReloadNeeded, Reloading, ReloadFailed, NoIdentity, NoStudy, Adjustable }

internal fun adjustmentMode(plan: SessionPlan, state: AdjustmentState): AdjustmentMode = when {
    plan.recovery == PlanRecovery.Missing -> AdjustmentMode.Missing
    plan.recovery == PlanRecovery.ReloadRequired -> when (state) {
        AdjustmentState.Reloading -> AdjustmentMode.Reloading
        is AdjustmentState.ReloadFailure -> AdjustmentMode.ReloadFailed
        else -> AdjustmentMode.ReloadNeeded
    }
    !plan.hasIdentity -> AdjustmentMode.NoIdentity
    plan.studyCount == 0 -> AdjustmentMode.NoStudy
    else -> AdjustmentMode.Adjustable
}

internal fun AdjustmentState.isNoFit(): Boolean = this == AdjustmentState.DemoNoSlot ||
    (this is AdjustmentState.Failure && error is ApiError.InvalidInput &&
        error.message?.startsWith("NOT_ENOUGH_TIME") == true)

/**
 * The study row moved by the current successful adjustment, or null. Derived from the transient
 * outcome only, so a new selection, reload or plan switch clears it.
 */
internal fun movedScheduleId(plan: SessionPlan, state: AdjustmentState): String? =
    (state as? AdjustmentState.Success)?.targetScheduleId?.takeIf { plan.isStudy(it) }

/**
 * The current plan's nonblank summary while it is adjustable and either untouched (as when a
 * saved plan is reopened) or just adjusted, or null. Other outcomes show their own guidance.
 */
internal fun shownSummary(plan: SessionPlan, state: AdjustmentState): String? =
    plan.current.commentSummary?.takeIf {
        it.isNotBlank() && adjustmentMode(plan, state) == AdjustmentMode.Adjustable &&
            (state == AdjustmentState.Idle || state is AdjustmentState.Success)
    }

/** Index of the week holding [scheduleId], or -1. */
private fun weekIndexOf(weeks: List<WeekPlan>, scheduleId: String?): Int =
    weeks.indexOfFirst { week -> week.days.any { day -> day.sessions.any { it.scheduleId == scheduleId } } }

/** Includes the removed source row for the duration of the successful adjustment state. */
private fun adjustmentWeeks(plan: SessionPlan, removedSessions: List<RemovedStudySchedule>): List<WeekPlan> {
    val sessions = (PlanGrouping.sessions(plan.current.schedules) + removedSessions.map { it.original }).sortedBy { it.start }
    if (sessions.isEmpty()) return emptyList()
    val byDate = sessions.groupBy { it.start.toLocalDate() }
    val firstMonday = sessions.minOf { it.start.toLocalDate() }.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
    val lastMonday = sessions.maxOf { it.start.toLocalDate() }.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
    return generateSequence(firstMonday) { it.plusWeeks(1) }
        .takeWhile { !it.isAfter(lastMonday) }
        .map { monday ->
            WeekPlan(monday, (0L..6L).map { offset ->
                val date = monday.plusDays(offset)
                com.swpp.licenseplanner.domain.DayPlan(date, byDate[date].orEmpty())
            })
        }
        .toList()
}

/**
 * The selected plan's schedules by week with one selectable failed study
 * session, then progress, error with retry, or the updated rows. After an uncertain result the
 * shown rows stay as an unconfirmed copy and only reading the latest saved plan is offered.
 * An accepted move shows its old and new times and whether it is saved on this device; a failed
 * save keeps the result and is retried only through the storage alert.
 * Day and session cards reuse the plan screen's rendering (frame 2007:253). While a request
 * runs, back and every other action are held so it is neither abandoned nor repeated.
 * Requests wait while the plans are being saved or after a failed save; viewing does not.
 * The selected session can instead be moved to a chosen time ([onManual]); while that draft is
 * open its editor replaces this screen, and the shown week is kept for the return.
 * Each study session also has a separate report action ([checkIns]) that leaves the selection
 * alone; it waits while a request runs. Tapping the chosen row again drops a choice that was
 * never sent ([onClearSelection]) and says that nothing was sent.
 */
@Composable
fun PlanAdjustmentScreen(
    plan: SessionPlan,
    selection: AdjustmentSelection,
    storage: PlanStorage,
    onSelect: (String) -> Unit,
    onClearSelection: () -> Boolean,
    onSubmit: () -> Unit,
    onRetry: () -> Unit,
    onReload: () -> Unit,
    onBack: () -> Unit,
    onList: () -> Unit,
    onCreate: () -> Unit,
    onRetrySave: () -> Unit,
    onManual: () -> Unit,
    onManualPick: (LocalDateTime) -> Unit,
    onManualSubmit: () -> Unit,
    onManualConfirm: () -> Unit,
    onManualRevise: () -> Unit,
    onManualCancel: () -> Unit,
    checkIns: CheckInRows,
    manualSending: Boolean = false,
    onManualStopWaiting: () -> Unit = {},
    conflictNotices: @Composable () -> Unit = {},
    freeTimeSearch: com.swpp.licenseplanner.ui.FreeTimeSearch? = null,
    canSearchFreeTime: Boolean = false,
    onSearchFreeTime: () -> Unit = {},
    onFreeTimeSelect: (Int) -> Unit = {},
    onFreeTimeConfirm: () -> Unit = {},
    onFreeTimeManual: () -> Unit = {},
    onFreeTimeRetry: () -> Unit = {},
    onFreeTimeBack: () -> Unit = {},
) {
    if (freeTimeSearch != null) {
        CalendarFreeTimeScreen(freeTimeSearch, onFreeTimeSelect, onFreeTimeConfirm, onFreeTimeManual, onFreeTimeRetry, onFreeTimeBack)
        return
    }
    val state = selection.state
    val noFit = state.isNoFit()
    val loading = state == AdjustmentState.Loading
    val busy = loading || state == AdjustmentState.Reloading
    val canSend = storage == PlanStorage.Ready
    BackHandler(enabled = busy) {}
    val mode = adjustmentMode(plan, state)

    val removedSessions = (state as? AdjustmentState.Success)?.removedSessions.orEmpty()
    val weeks = remember(plan.current.schedules, removedSessions) { adjustmentWeeks(plan, removedSessions) }
    val weeklyTimeUsage = remember(plan.original, plan.current.schedules) {
        WeeklyTimeUsageCalculator.calculate(plan.original, plan.current.schedules)
    }
    val scrollState = rememberScrollState()
    val dayPositions = remember { mutableStateMapOf<java.time.LocalDate, Pair<Int, Int>>() }
    var destinationToReveal by remember { mutableStateOf<PlanSession?>(null) }
    var highlightedDestination by remember { mutableStateOf<PlanSession?>(null) }
    // Entering a plan that awaits reload opens its failed session's week; later browsing is free.
    var weekIndex by rememberSaveable(plan.ordinal) {
        val target = selection.failedScheduleId.takeIf { plan.recovery == PlanRecovery.ReloadRequired }
        mutableIntStateOf(weekIndexOf(weeks, target).coerceAtLeast(0))
    }
    val shownIndex = weekIndex.coerceIn(0, (weeks.size - 1).coerceAtLeast(0))
    // Reloaded rows start from their first week; a successful adjustment keeps the current week.
    LaunchedEffect(state, weeks) {
        when (state) {
            AdjustmentState.Reloaded -> weekIndex = 0
            else -> Unit
        }
    }
    val manualSession = manualSession(plan, selection, mode)
    if (manualSession != null) {
        ManualMoveScreen(
            plan = plan,
            session = manualSession,
            selection = selection,
            storage = storage,
            onPick = onManualPick,
            onSubmit = onManualSubmit,
            onConfirm = onManualConfirm,
            onRevise = onManualRevise,
            onRetry = onRetry,
            onCancel = onManualCancel,
            onRetrySave = onRetrySave,
            sending = manualSending,
            onStopWaiting = onManualStopWaiting,
        )
        return
    }
    LaunchedEffect(destinationToReveal, weeks) {
        val destination = destinationToReveal ?: return@LaunchedEffect
        val destinationDate = destination.start.toLocalDate()
        val destinationWeek = weeks.indexOfFirst { week ->
            week.days.any { day -> day.date == destinationDate && day.sessions.any { it == destination } }
        }
        if (destinationWeek < 0) return@LaunchedEffect
        if (shownIndex != destinationWeek) {
            // Animate to the edge of the currently visible week before replacing its rows.
            scrollState.animateScrollTo(
                if (destinationWeek > shownIndex) scrollState.maxValue else 0,
            )
            dayPositions.remove(destinationDate)
            weekIndex = destinationWeek
        }
        highlightedDestination = destination
        val measured = snapshotFlow { dayPositions[destinationDate] }
            .first { it?.first == destinationWeek }
            ?: return@LaunchedEffect
        scrollState.animateScrollTo(measured.second.coerceAtLeast(0))
        delay(1600)
        highlightedDestination = null
        destinationToReveal = null
    }
    val week = weeks.getOrNull(shownIndex)
    val summary = shownSummary(plan, state)
    // Set only by a tap that dropped the choice; a new choice or leaving the flow forgets it.
    var clearedByTap by rememberSaveable(plan.ordinal) { mutableStateOf(false) }
    val chosen = selection.failedScheduleId?.let { id -> PlanGrouping.sessions(plan.current.schedules).firstOrNull { it.scheduleId == id && !it.isExternal } }
    val choose: (String) -> Unit = { id ->
        if (id == selection.failedScheduleId) clearedByTap = onClearSelection()
        else {
            clearedByTap = false
            onSelect(id)
        }
    }
    // A separate action on the same selected study session; never offered while a request runs.
    val manualAction: @Composable () -> Unit = {
        SecondaryButton("시간 직접 옮기기", onManual, enabled = !loading && selection.failedScheduleId != null && canSend)
    }

    val detailFooter: @Composable ColumnScope.() -> Unit = {
        when (mode) {
            AdjustmentMode.Missing -> {
                PrimaryButton("새 계획 만들기", onCreate, enabled = canSend)
                SecondaryButton("목록으로", onList)
            }
            AdjustmentMode.ReloadNeeded -> {
                PrimaryButton("최신 계획 불러오기", onReload, enabled = canSend)
                SecondaryButton("목록으로", onList)
            }
            AdjustmentMode.Reloading -> PrimaryButton("불러오는 중…", onReload, enabled = false)
            AdjustmentMode.ReloadFailed -> {
                PrimaryButton("최신 계획 다시 불러오기", onReload, enabled = canSend)
                SecondaryButton("목록으로", onList)
            }
            AdjustmentMode.NoIdentity -> {
                PrimaryButton("새 계획 만들기", onCreate, enabled = canSend)
                SecondaryButton("목록으로", onList)
            }
            AdjustmentMode.NoStudy -> SecondaryButton("목록으로", onList)
            AdjustmentMode.Adjustable -> if (state is AdjustmentState.Failure && !noFit) {
                PrimaryButton("다시 시도", onRetry, enabled = canSend)
                manualAction()
            } else if (noFit) {
                // The same selection would give the same result; another session or a new plan can.
                if (canSearchFreeTime) PrimaryButton("캘린더에서 빈 시간 찾기", onSearchFreeTime, enabled = canSend)
                manualAction()
            } else {
                PrimaryButton(
                    if (loading) "조정하는 중…" else "선택한 일정 조정하기",
                    onSubmit,
                    enabled = !loading && selection.failedScheduleId != null && canSend,
                )
                manualAction()
            }
        }
    }

    AppScreen(
        title = "일정 조정",
        navIcon = if (busy) null else NavIcon.Back,
        onNav = onBack,
        scrollState = scrollState,
        trailing = { ContextHelpButton(ContextHelpTopic.ADJUSTMENT) },
        footer = if (mode == AdjustmentMode.Adjustable && selection.failedScheduleId == null) null else detailFooter,
    ) {
        Heading(
            "${plan.displayName} · ${Certifications.nameFor(plan.original.certificationId)}",
            "준비 ${wireDate(plan.original.preparationStart)} – 시험 ${wireDate(plan.original.examDate)}",
        )
        OriginalPlanInputs(plan)
        if (plan.isDemo) {
            MutedBox {
                Text("로컬 시연 계산", style = MaterialTheme.typography.titleSmall, color = Ink)
                Note("일정을 기기 안에서 옮겨요. 서버에 저장되지 않고 AI 결과도 아니에요.")
            }
        }
        StorageAlert(storage, onRetryLoad = {}, onRetrySave = onRetrySave)
        conflictNotices()
        if (state == AdjustmentState.Reloaded && mode != AdjustmentMode.Missing) {
            MutedBox {
                Text("최신 저장 계획을 불러왔어요", style = MaterialTheme.typography.titleSmall, color = Ink)
                Note("조정할 일정을 다시 선택해 주세요.")
            }
        }
        when (mode) {
            AdjustmentMode.Missing -> {
                AlertCard("이 계획은 더 이상 조정할 수 없어요", ApiError.PlanNotFound.adjustmentMessage())
                ErrorDetails(ApiError.PlanNotFound)
            }
            AdjustmentMode.ReloadNeeded -> {
                val error = (state as? AdjustmentState.Failure)?.error
                AlertCard(
                    "최신 계획을 확인해 주세요",
                    error?.adjustmentMessage()
                        ?: "최신 계획을 불러와야 이 계획을 다시 조정할 수 있어요. 화면에는 이전 계획이 남아 있어요.",
                )
                if (error != null) ErrorDetails(error)
            }
            AdjustmentMode.Reloading -> LoadingBlock(
                "최신 계획을 불러오는 중이에요",
                "저장된 계획을 읽기만 해요. 조정 요청은 다시 보내지 않아요.",
            )
            AdjustmentMode.ReloadFailed -> {
                val error = (state as AdjustmentState.ReloadFailure).error
                AlertCard("최신 계획을 불러오지 못했어요", error.reloadMessage())
                ErrorDetails(error)
            }
            AdjustmentMode.NoIdentity -> AlertCard(
                "이 계획은 조정할 수 없어요",
                "서버가 계획 파일 정보를 보내지 않았어요. 일정은 볼 수 있지만, 조정하려면 새 계획을 만들어 주세요.",
            )
            AdjustmentMode.NoStudy -> OutlinedCard {
                Text("조정할 공부 일정이 없어요", style = MaterialTheme.typography.titleSmall, color = Ink)
                Note("이 계획에는 옮길 수 있는 공부 일정이 없어요. 목록으로 돌아가 다른 계획을 골라 주세요.")
            }
            AdjustmentMode.Adjustable -> when {
                loading -> LoadingBlock(
                    "일정을 조정하는 중이에요",
                    if (plan.isDemo) "로컬 시연 계산이에요." else "서버가 일정을 조정하는 데 최대 2분까지 걸릴 수 있어요.",
                )
                state is AdjustmentState.Success -> {
                    state.move?.let { MoveResult(it, state.save) }
                    if (removedSessions.isNotEmpty()) Note("취소선 표시는 조정 전 위치예요. 이동 위치가 보이면 눌러서 옮긴 일정으로 갈 수 있어요.")
                    if (summary != null) PlanSummary(summary)
                }
                state is AdjustmentState.Failure && !noFit -> {
                    AlertCard("일정을 조정하지 못했어요", state.error.adjustmentMessage())
                    ErrorDetails(state.error)
                    Note("선택한 일정은 그대로예요. 다시 시도하면 같은 요청을 다시 보내요.")
                }
                noFit -> AlertCard(
                    "옮길 수 있는 시간이 없어요",
                    "이 계획은 입력한 공부 시간을 모두 쓰고 있어서 시험 전까지 비어 있는 시간이 없어요. 기존 계획은 그대로예요. " +
                        "'시간 직접 옮기기'에서 다른 시간을 골라 옮길 수 있어요." +
                        if (canSearchFreeTime) " 캘린더에서 비어 있는 시간을 찾아 이번 한 번만 옮길 수도 있어요." else "",
                )
                state == AdjustmentState.Reloaded -> Unit
                else -> if (summary != null) PlanSummary(summary)
            }
        }
        // Whenever study rows can be chosen, explain that existing calendar rows cannot be.
        if (mode == AdjustmentMode.Adjustable && !loading) {
            Note(SELECTION_INSTRUCTION)
            when {
                chosen != null -> SelectionStatus(selectionStatus(chosen))
                clearedByTap && state == AdjustmentState.Idle -> SelectionStatus(SELECTION_CLEARED)
            }
        }
        if (week != null) {
            WeekNavigator(
                week = week,
                index = shownIndex,
                count = weeks.size,
                onPrevious = { weekIndex = shownIndex - 1 },
                onNext = { weekIndex = shownIndex + 1 },
            )
            val selectedWeekUsage = weeklyTimeUsage.firstOrNull { it.monday == week.monday }
            if (selectedWeekUsage != null) WeeklyTimeUsageChart(selectedWeekUsage)
            // Selection stays visible but disabled while loading or awaiting a reload; the ViewModel ignores changes then.
            val selectable = mode == AdjustmentMode.Adjustable && !loading
            val showChoices = selectable || selection.failedScheduleId != null
            val movedId = movedScheduleId(plan, state)
            val reports = CheckInRows(checkIns.reportFor, checkIns.isUnsaved, checkIns.enabled && !busy, checkIns.onOpen, checkIns.canOpen)
            val preparationStart = WireDateTime.parseOrNull(plan.original.preparationStart)?.toLocalDate()
            val examDate = WireDateTime.parseOrNull(plan.original.examDate)?.toLocalDate()
            for (day in week.days) {
                val availabilityLabel = dateAvailabilityLabel(AvailabilityWire.context(plan.original), day.date)
                val dateMarkers = buildList {
                    if (day.date == preparationStart) add("준비 시작일")
                    if (day.date == examDate) add("시험일")
                }
                DaySection(
                    day,
                    selection.failedScheduleId,
                    if (showChoices) choose else null,
                    selectionEnabled = selectable,
                    movedId = movedId,
                    checkIns = reports,
                    availabilityLabel = availabilityLabel,
                    dateMarkers = dateMarkers,
                    removedSchedules = removedSessions,
                    highlightedDestination = highlightedDestination,
                    onNavigateToDestination = { scheduleId ->
                        destinationToReveal = PlanGrouping.sessions(plan.current.schedules)
                            .firstOrNull { it.scheduleId == scheduleId }
                    },
                    modifier = androidx.compose.ui.Modifier.onGloballyPositioned { coordinates ->
                        dayPositions[day.date] = shownIndex to coordinates.positionInParent().y.roundToInt()
                    },
                )
            }
        }
    }
}

internal const val SELECTION_INSTRUCTION = "조정할 공부 일정을 하나 골라 주세요. 고른 일정을 다시 누르면 선택이 풀려요. 기존 일정은 고를 수 없어요."
internal const val SELECTION_CLEARED = "선택을 풀었어요. 아직 아무것도 보내지 않았어요."

/** Names the study session chosen for adjustment by its date, weekday, time and topic. */
internal fun selectionStatus(session: PlanSession): String {
    val date = session.start.toLocalDate()
    return "조정할 일정: ${monthDay(date)}(${dayLabel(date)}) ${sessionTime(session)} ${session.topic}"
}

/** A line about the current choice, read out when it changes. */
@Composable
private fun SelectionStatus(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = Ink,
        modifier = androidx.compose.ui.Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** The immutable inputs from plan creation that are reused when the plan is adjusted. */
@Composable
private fun OriginalPlanInputs(plan: SessionPlan) {
    val availability = originalAvailabilityLabels(AvailabilityWire.context(plan.original))
    MutedBox {
        Text("처음 설정한 조건", style = MaterialTheme.typography.titleSmall, color = Ink)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Tag("시작 ${wireDate(plan.original.preparationStart)}")
            Tag("시험 ${wireDate(plan.original.examDate)}")
        }
        availability.forEach { Note(it) }
    }
}
