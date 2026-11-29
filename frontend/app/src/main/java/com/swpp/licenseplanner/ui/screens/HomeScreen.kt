package com.swpp.licenseplanner.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.WireDateTime
import com.swpp.licenseplanner.ui.PlanConflictNotice
import com.swpp.licenseplanner.ui.PlanStorage
import com.swpp.licenseplanner.ui.components.AlertCard
import com.swpp.licenseplanner.ui.components.DemoBadge
import com.swpp.licenseplanner.ui.components.EVALUATOR_ENTRY
import com.swpp.licenseplanner.ui.components.LoadingBlock
import com.swpp.licenseplanner.ui.components.PrimaryButton
import com.swpp.licenseplanner.ui.components.SecondaryButton
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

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
    onRetryLoad: () -> Unit,
    onRetrySave: () -> Unit,
    conflictNotices: @Composable () -> Unit = {},
    onEvaluator: (() -> Unit)? = null,
    phoneDisplay: CalendarDisplay = CalendarDisplay.PermissionMissing,
    notices: Map<Int, PlanConflictNotice> = emptyMap(),
    onOpenEntry: (CalendarEntry) -> Unit = { it.planOrdinal?.let(onOpenPlan) },
    onSearch: () -> Unit = {},
) {
    val today = currentDate()
    val selectedDate = calendar.selectedDate
    val hidden = calendar.hiddenPlans
    val activePlans = remember(plans, hidden) { plans.filter { it.ordinal !in hidden } }
    val phone = (phoneDisplay as? CalendarDisplay.Ready)?.events.orEmpty()
    val entries = remember(activePlans, notices, phone) { calendarEntries(activePlans, notices, phone) }
    val exams = remember(activePlans) {
        activePlans.mapNotNull { WireDateTime.parseOrNull(it.original.examDate)?.toLocalDate() }.toSet()
    }
    var createMenuOpen by remember { mutableStateOf(false) }
    CalendarPlanDrawer(plans, savedPlans.size, hidden, storage, calendar.view, currentDate, phoneDisplay.drawerNote(),
        { calendar.show(it, selectedDate) },
        onOpenPlan, onCreate, onAdjust, onToggle = calendar::setPlanVisible) { openList ->
    Scaffold(
        modifier = Modifier.testTag("calendar-home"),
        containerColor = Color.White,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            Row(
                Modifier.fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .height(68.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CalendarNavButton("☰", "계획 목록", onClick = openList)
                Column(Modifier.weight(1f)) {
                    val title = periodTitle(calendar.view, calendar.anchor)
                    Text(title, Modifier.testTag("calendar-period-title").semantics { contentDescription = title },
                        fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                    DemoBadge()
                }
                val unit = if (calendar.view == CalendarView.Month) "달" else calendar.view.label
                CalendarNavButton("‹", "이전 $unit") { calendar.page(-1) }
                CalendarNavButton("›", "다음 $unit") { calendar.page(1) }
                CalendarNavButton("오늘", "오늘로 이동", fontSize = 12) { calendar.show(calendar.view, currentDate()) }
                CalendarNavButton("⌕", "일정 검색", onClick = onSearch)
                ContextHelpButton(ContextHelpTopic.CALENDAR)
            }
        },
        bottomBar = {
            Box(Modifier.fillMaxWidth().navigationBarsPadding()) {
                if (calendar.view == CalendarView.Month) {
                    CalendarAgenda(calendar, entries, plans.size, storage, onOpenEntry)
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
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            conflictNotices()
            if (storage == PlanStorage.Loading) LoadingBlock(LOADING_SAVED_PLANS)
            if (storage == PlanStorage.LoadFailure || storage == PlanStorage.SaveFailure) {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StorageAlert(storage, onRetryLoad, onRetrySave)
                }
            }
            CalendarSwipePager(calendar.view, calendar.anchor, Modifier.weight(1f), calendar::page,
                onEmptyTap = { if (calendar.view == CalendarView.Month) calendar.expandAgenda(false) }) { anchor, adjacent ->
                val page = Modifier.fillMaxSize()
                val scroll = when (calendar.view) {
                    CalendarView.Year -> calendar.yearScroll
                    CalendarView.Week -> calendar.weekScroll
                    CalendarView.Day -> calendar.dayScroll
                    CalendarView.Month -> calendar.agendaScroll
                }
                val pageScroll = if (adjacent) remember(anchor) { ScrollState(scroll.value) } else scroll
                when (calendar.view) {
                    CalendarView.Year -> CalendarYear(anchor.year, today, entries, exams, pageScroll,
                        page, onMonth = { calendar.show(CalendarView.Month, it.atDay(1)) },
                        onDay = { calendar.show(CalendarView.Day, it) })
                    CalendarView.Month -> CalendarMonth(YearMonth.from(anchor), anchor, today, entries, exams, page,
                        onSelect = { date -> calendar.show(CalendarView.Month, date) }, onEntry = onOpenEntry)
                    CalendarView.Week, CalendarView.Day -> TimedCalendar(calendar.view.range(anchor), today,
                        entries, exams, pageScroll, page, onDay = { calendar.show(CalendarView.Day, it) }, onEntry = onOpenEntry)
                }
            }
            // Evaluator builds only; ordinary builds pass no handler and show no entry.
            onEvaluator?.let { open ->
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { SecondaryButton(EVALUATOR_ENTRY, open) }
            }
        }
    }
    }
}

private val CalendarMuted = Color(0xFF777E79)
private val CalendarToday = Color(0xFF2B8A57)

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
) {
    val dates = remember(month) { calendarDays(month) }
    val byDate = remember(dates, entries) { dates.associateWith { date -> entries.filter { it.covers(date) } } }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(35.dp).padding(horizontal = 10.dp)) {
            listOf("일", "월", "화", "수", "목", "금", "토").forEach { day ->
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    Text(day, fontSize = 12.sp, color = CalendarMuted)
                }
            }
        }
        dates.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 10.dp)) {
                week.forEach { date ->
                    val dayEntries = byDate[date].orEmpty()
                    val inMonth = YearMonth.from(date) == month
                    Column(
                        Modifier.weight(1f).fillMaxHeight().padding(horizontal = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.padding(top = 3.dp, bottom = 6.dp).size(32.dp, 34.dp)
                                .background(if (date == today) CalendarToday else Color.Transparent, CircleShape)
                                .then(if (date == selected && date != today) Modifier.background(Color(0xFFF1F2F4), CircleShape) else Modifier)
                                .clickable { onSelect(date) }
                                .semantics { contentDescription = "${date.year}년 ${date.monthValue}월 ${date.dayOfMonth}일, 일정 ${dayEntries.size}개" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(date.dayOfMonth.toString(), fontSize = 17.sp,
                                color = when { date == today -> Color.White; !inMonth -> Color(0xFFC6C7C9); else -> Color(0xFF202124) })
                        }
                        if (date in examDates) {
                            ExamDateTag(Modifier.clickable { onSelect(date) })
                        }
                        dayEntries.take(3).forEach { entry ->
                            CalendarEntryChip(entry, date, today, Modifier.fillMaxWidth().padding(bottom = 3.dp),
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
                Column(Modifier.weight(1f).verticalScroll(scroll).padding(end = 42.dp)) {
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
