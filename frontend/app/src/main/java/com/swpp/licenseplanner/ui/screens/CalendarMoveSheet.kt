package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.theme.UiColors

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swpp.licenseplanner.ui.theme.UiMetrics

private val SheetInk = Color(0xFF202124)
private val SheetMuted = Color(0xFF888888)
private val SheetGreen = Color(0xFF2B8A57)
private val SheetWarning = Color(0xFFC92F3C)

internal fun CalendarMoveProgress?.hasMoveNotice(): Boolean = when (this) {
    CalendarMoveProgress.OutsideWindows, is CalendarMoveProgress.ExternalOverlap,
    is CalendarMoveProgress.Rejected, is CalendarMoveProgress.Failed -> true
    else -> false
}

/** Copy of the move preview's actions, shared with tests. */
internal object CalendarMoveText {
    const val EYEBROW = "이동 미리보기"
    const val CANCEL = "취소"
    const val CONFIRM = "이동하기"
    const val APPLY = "적용하기"
    const val ADJUST_TIME = "일 보기에서 시간 수정"
    const val SENDING = "옮기는 중…"
    const val CONFIRM_OUTSIDE = "이동하기"
    const val RECHECK = "다시 확인"
    const val RETRY = "다시 시도"
    const val CHOOSE_AGAIN = "다시 옮기기"
    const val CLOSE = "닫기"
    const val OUTSIDE = "설정한 공부 시간 밖이에요. 이번 한 번만 이 시간으로 옮길까요? 설정한 공부 시간은 그대로예요."
    const val SENDING_NOTE = "일정을 옮기는 중이에요. 결과가 올 때까지 기다려 주세요."
}

/**
 * The bottom sheet of a calendar move, following calendar-prototype's move preview: a green
 * eyebrow, the target date, the session's before and after times, that date's entries in month
 * view, the guidance and cancel and confirm. Week and day views use the prototype's compact
 * timeline sheet, which shrinks to the heading and guidance while dragging. Once confirmed, it
 * follows [progress] instead. The handle and the heading collapse or expand the details.
 */
@Composable
internal fun CalendarMoveSheet(
    state: CalendarMoveState,
    draft: CalendarMoveDraft,
    entries: List<CalendarEntry>,
    problem: CalendarMoveProblem?,
    progress: CalendarMoveProgress?,
    timeline: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onConfirmOutside: () -> Unit,
    onRecheck: () -> Unit,
    onRetry: () -> Unit,
    onChooseAgain: () -> Unit,
    includeNavigationPadding: Boolean = true,
    reload: PlanReload? = null,
    onReload: () -> Unit = {},
) {
    LaunchedEffect(state, progress) {
        if (progress.hasMoveNotice()) state.revealNotice()
    }
    val dragging = state.dragging
    val minimal = state.sheetMinimal || (timeline && !state.sheetExpanded)
    val collapsed = !state.sheetExpanded
    val overlaps = remember(draft, entries) { calendarMoveOverlaps(draft, entries) }
    val target = draft.start.toLocalDate()
    val compact = timeline || collapsed
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    val normalMonthHeight = calendarAgendaExpandedHeight(screenHeight) + 90.dp
    val fixedHeight: Dp? = when {
        minimal -> 90.dp
        !timeline && !collapsed && state.sheetFullyExpanded ->
            maxOf(normalMonthHeight + 160.dp, screenHeight * .7f).coerceAtMost(maxOf(normalMonthHeight, screenHeight - 180.dp))
        LocalDensity.current.fontScale > 1.15f -> null
        timeline && dragging -> 104.dp
        // Confirmations can span several lines. Let the header and full time cards set the height.
        timeline && progress.hasMoveNotice() -> null
        timeline -> 232.dp
        // One expanded month height, independent of the agenda's state before pickup.
        // Match the normal expanded agenda plus its 90dp action bar to keep that grid stable.
        else -> normalMonthHeight
    }
    val animatedHeight by animateDpAsState(fixedHeight ?: 0.dp, tween(280), label = "move sheet size")
    val dayScroll = rememberScrollState()
    val noticeScroll = rememberScrollState()
    val hosted = LocalCalendarBottomContainer.current
    val swipeThreshold = with(LocalDensity.current) { 28.dp.toPx() }
    CalendarPanelSurface(
        modifier = Modifier.fillMaxWidth().testTag("calendar-move-sheet"),
        shape = RoundedCornerShape(topStart = 25.dp, topEnd = 25.dp),
        color = Color.White,
        shadowElevation = if (includeNavigationPadding) 14.dp else 0.dp,
    ) {
        Column(Modifier.fillMaxWidth().then(if (includeNavigationPadding) Modifier.calendarPanelNavigationPadding() else Modifier)
            .then(if (fixedHeight != null) Modifier.height(if (timeline && !hosted) animatedHeight else fixedHeight) else Modifier)) {
            val toggle = Modifier.pointerInput(timeline, swipeThreshold) {
                var total = 0f
                detectVerticalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = { if (total > swipeThreshold) state.resizeSheet(up = false, timeline) else if (total < -swipeThreshold) state.resizeSheet(up = true, timeline) },
                    onVerticalDrag = { change, amount -> change.consume(); total += amount },
                )
            }
            // The shared frame owns the handle so its top inset stays fixed during resizing too.
            if (hosted) Spacer(Modifier.height(21.dp)) else CalendarMoveHandle(state, timeline)
            if (minimal) {
                Column(Modifier.fillMaxWidth().weight(1f).then(toggle).clipToBounds()
                    .padding(horizontal = 18.dp), verticalArrangement = Arrangement.Center) {
                    if (dragging) {
                        MoveStatus(draft, problem, overlaps.isNotEmpty(), dragging, progress, true, timeline, tight = true)
                    }
                }
            } else {
            // Reserve the footer first while the shared container remeasures intermediate heights.
            Column(Modifier.fillMaxWidth().then(when {
                fixedHeight != null -> Modifier.weight(1f)
                timeline -> Modifier.weight(1f, fill = false).verticalScroll(noticeScroll)
                else -> Modifier
            }).clipToBounds()) {
            // Header
            Column(Modifier.fillMaxWidth().then(toggle).padding(start = 18.dp, end = 18.dp, bottom = 4.dp)) {
                Text(CalendarMoveText.EYEBROW, Modifier.padding(bottom = 4.dp), fontSize = UiMetrics.PreviewCaption, lineHeight = UiMetrics.PreviewCaptionLine,
                    color = SheetGreen, fontWeight = FontWeight.SemiBold)
                Text(calendarLongDate(target), Modifier.testTag("calendar-move-heading"),
                    fontSize = UiMetrics.PreviewTitle, lineHeight = UiMetrics.PreviewTitleLine, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp,
                    color = SheetInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (dragging || progress != null || problem != null || overlaps.isNotEmpty()) {
                    Box(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        MoveStatus(draft, problem, overlaps.isNotEmpty(), dragging, progress, compact, timeline, tight = true)
                    }
                }
                if (!(timeline && dragging) && !collapsed && draft.timed) MoveTimePair(draft)
            }
            if (!timeline && !collapsed) {
                HorizontalDivider(color = Color(0xFFF0F0F0))
                if (!draft.timed) Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 10.dp)) { MoveTimePair(draft, top = 0.dp) }
                MoveDayEntries(draft, entries, overlaps, Modifier.weight(1f), dayScroll)
            } else if (fixedHeight != null) Spacer(Modifier.weight(1f))
            }
            }
            // Keep the same action row mounted across all panel sizes.
            if (!dragging) Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = UiMetrics.PreviewActionTopInset, bottom = UiMetrics.PreviewActionBottomInset)) {
                MoveActions(draft, problem, progress, onConfirm, onCancel, onConfirmOutside,
                    onRecheck, onRetry, onChooseAgain, reload, onReload)
            }
        }
    }
}

/** Anchored to the shared frame rather than the content whose height is changing. */
@Composable
internal fun CalendarMoveHandle(state: CalendarMoveState, timeline: Boolean) {
    val minimal = state.sheetMinimal || (timeline && !state.sheetExpanded)
    val threshold = with(LocalDensity.current) { 28.dp.toPx() }
    Box(Modifier.fillMaxWidth().height(21.dp).pointerInput(state, timeline, threshold) {
        var distance = 0f
        detectVerticalDragGestures(onDragStart = { distance = 0f },
            onDragEnd = { if (distance > threshold) state.resizeSheet(false, timeline)
                else if (distance < -threshold) state.resizeSheet(true, timeline) },
            onVerticalDrag = { change, amount -> change.consume(); distance += amount })
    }.clickable { state.resizeSheet(up = !state.sheetExpanded, timeline) }.semantics {
        contentDescription = if (minimal) "이동 안내 펼치기" else "상세 일정 접기"
        stateDescription = if (minimal) "접힘" else if (state.sheetFullyExpanded && !timeline) "크게 펼쳐짐" else "펼쳐짐"
        role = Role.Button
    }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(36.dp, 4.dp).background(Color(0xFFD8DADD), RoundedCornerShape(4.dp)))
    }
}

@Composable
private fun MoveTimePair(draft: CalendarMoveDraft, top: Dp = 8.dp) {
    Row(Modifier.fillMaxWidth().padding(top = top), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MoveTimeBox("변경 전", calendarMoveDate(draft.entry.start.toLocalDate()), calendarMoveTimes(draft.entry.start, draft.entry.end),
            Modifier.weight(1f), Color(0xFFF4F4F6), Color(0xFFECECEF))
        MoveTimeBox("변경 후", calendarMoveDate(draft.start.toLocalDate()), calendarMoveTimes(draft.start, draft.end),
            Modifier.weight(1f), Color(0xFFEDF5F0), Color(0xFFC5DDCE))
    }
}

@Composable
private fun MoveTimeBox(label: String, date: String, times: String, modifier: Modifier, fill: Color, border: Color) {
    Column(modifier.clip(RoundedCornerShape(10.dp)).background(fill).border(1.dp, border, RoundedCornerShape(10.dp))
        .padding(horizontal = 12.dp, vertical = 6.dp)) {
        Text(label, Modifier.padding(bottom = 2.dp), fontSize = 10.sp, lineHeight = 14.sp,
            color = SheetMuted, fontWeight = FontWeight.Medium)
        Text(date, Modifier.padding(bottom = 2.dp), fontSize = 11.sp, lineHeight = 16.sp, color = SheetInk)
        Text(times, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, color = SheetInk, maxLines = 1)
    }
}

/** The target date's entries with the moved session at its proposed time, overlaps marked. */
@Composable
private fun MoveDayEntries(draft: CalendarMoveDraft, entries: List<CalendarEntry>, overlaps: List<CalendarEntry>, modifier: Modifier, scroll: androidx.compose.foundation.ScrollState) {
    val date = draft.start.toLocalDate()
    val overlapping = overlaps.map { it.planOrdinal to it.id }.toSet()
    val shown = remember(draft, entries) {
        val others = entries.filter { it.covers(date) && !(it.id == draft.entry.id && it.planOrdinal == draft.entry.planOrdinal) }
        (others + draft.entry.copy(start = draft.start, end = draft.end, preview = true))
            .sortedWith(compareBy({ it.start }, { if (it.preview) 1 else 0 }))
    }
    Column(modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 18.dp, vertical = 12.dp)
        .testTag("calendar-move-day-entries"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        shown.forEach { entry ->
            val overlap = if (entry.preview) overlaps.isNotEmpty() else (entry.planOrdinal to entry.id) in overlapping
            val shape = RoundedCornerShape(11.dp)
            Row(Modifier.fillMaxWidth().clip(shape)
                .background(when { entry.preview -> Color.White; overlap -> Color.White; else -> Color.Transparent })
                .then(when {
                    entry.preview -> Modifier.drawBehind {
                        drawRoundRect(Color(0xFF75A989), cornerRadius = CornerRadius(11.dp.toPx()),
                            style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
                    }
                    overlap -> Modifier.border(1.dp, Color(0xFFF0B7BD), shape)
                    else -> Modifier
                })
                .padding(horizontal = 10.dp, vertical = 11.dp),
                horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                Box(Modifier.width(4.dp).heightIn(min = 30.dp).height(30.dp).background(entryColor(entry), RoundedCornerShape(4.dp)))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (overlap) Text("! ", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = SheetWarning)
                        Text(entry.title, Modifier.weight(1f, fill = false), fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, color = SheetInk)
                        if (entry.preview) Text("이동 예정", Modifier.padding(start = 7.dp).background(Color.White, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 2.dp), fontSize = 9.sp, color = SheetGreen)
                    }
                    Text(if (entry.allDay) "종일" else "${calendarTimeLabel(entry.start)} – ${calendarTimeLabel(entry.end)}",
                        Modifier.padding(top = 5.dp), fontSize = 11.sp, color = Color(0xFF777777))
                }
            }
        }
    }
}

/** `오후 6:30`, the prototype's time label in the move preview's entry list. */
internal fun calendarTimeLabel(time: java.time.LocalDateTime): String {
    val hour = time.hour % 12
    return "${if (time.hour < 12) "오전" else "오후"} ${if (hour == 0) 12 else hour}:${time.minute.toString().padStart(2, '0')}"
}

@Composable
private fun MoveStatus(draft: CalendarMoveDraft, problem: CalendarMoveProblem?, overlap: Boolean, dragging: Boolean,
                       progress: CalendarMoveProgress?, compact: Boolean, timeline: Boolean, tight: Boolean = false) {
    val size = UiMetrics.PreviewBody
    val lineHeight = UiMetrics.PreviewBodyLine
    val modifier = Modifier.fillMaxWidth().padding(bottom = if (dragging || tight) 0.dp else if (compact) 6.dp else 10.dp)
        .testTag("calendar-move-status").semantics { liveRegion = LiveRegionMode.Polite }
    when (progress) {
        CalendarMoveProgress.Sending -> Row(modifier, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = SheetGreen)
            Text(CalendarMoveText.SENDING_NOTE, fontSize = size, lineHeight = lineHeight, color = SheetMuted)
        }
        CalendarMoveProgress.OutsideWindows -> Text(CalendarMoveText.OUTSIDE, modifier, fontSize = size, lineHeight = lineHeight, color = SheetWarning)
        is CalendarMoveProgress.ExternalOverlap -> Text(progress.message, modifier, fontSize = size, lineHeight = lineHeight, color = SheetWarning)
        is CalendarMoveProgress.Rejected -> Text(progress.message, modifier, fontSize = size, lineHeight = lineHeight, color = SheetWarning)
        is CalendarMoveProgress.Failed -> Column(modifier) {
            var details by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
            Text("일정을 옮기지 못했어요. " + progress.message.replace(" 세부 메시지를 확인해 주세요.", ""), fontSize = size,
                lineHeight = lineHeight, color = SheetWarning, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (progress.error != null) {
                Text("세부 메시지 보기", Modifier.clip(RoundedCornerShape(6.dp)).clickable(role = Role.Button) { details = true }
                    .padding(vertical = 3.dp), fontSize = size, fontWeight = FontWeight.SemiBold, color = SheetGreen)
                if (details) ErrorDetailsDialog(progress.error) { details = false }
            }
        }
        else -> {
            // All destination warnings share the same header slot. Prefer a blocking
            // date restriction over an overlap; don't repeat general drop instructions.
            val warning = when {
                problem != null && problem != CalendarMoveProblem.StudyOverlap -> problem.message
                overlap -> "같은 시간에 다른 일정이 있어요."
                else -> problem?.message
            }
            if (warning != null || dragging) Text(warning ?: calendarMoveGuidance(draft, null, false, true),
                modifier, fontSize = size, lineHeight = lineHeight, color = if (warning != null) SheetWarning else SheetMuted,
                maxLines = if (timeline || tight) 2 else 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun MoveActions(
    draft: CalendarMoveDraft,
    problem: CalendarMoveProblem?,
    progress: CalendarMoveProgress?,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onConfirmOutside: () -> Unit,
    onRecheck: () -> Unit,
    onRetry: () -> Unit,
    onChooseAgain: () -> Unit,
    reload: PlanReload?,
    onReload: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val buttonHeight = UiMetrics.PreviewActionHeight
        val fontSize = UiMetrics.PreviewActionLabel
        val secondary: @Composable (String, () -> Unit) -> Unit = { text, action ->
            SheetButton(text, action, Modifier.weight(1f).height(buttonHeight), fontSize, Color(0xFFEEEEF1), SheetInk, FontWeight.Normal)
        }
        val primary: @Composable (String, Boolean, () -> Unit) -> Unit = { text, enabled, action ->
            SheetButton(text, action, Modifier.weight(1f).height(buttonHeight), fontSize,
                if (enabled) SheetGreen else Color(0xFFE5E5E8), if (enabled) Color.White else Color(0xFFA0A0A6), FontWeight.SemiBold, enabled)
        }
        when (progress) {
            CalendarMoveProgress.Sending -> primary(CalendarMoveText.SENDING, false) {}
            CalendarMoveProgress.OutsideWindows -> {
                secondary(CalendarMoveText.CANCEL, onCancel)
                primary(CalendarMoveText.CONFIRM_OUTSIDE, true, onConfirmOutside)
            }
            is CalendarMoveProgress.ExternalOverlap -> {
                secondary(CalendarMoveText.CANCEL, onCancel)
                primary(CalendarMoveText.RECHECK, true, onRecheck)
            }
            is CalendarMoveProgress.Rejected -> {
                secondary(CalendarMoveText.CLOSE, onCancel)
                primary(CalendarMoveText.CHOOSE_AGAIN, true, onChooseAgain)
            }
            is CalendarMoveProgress.Failed -> {
                secondary(CalendarMoveText.CANCEL, onCancel)
                if (reload != null) primary(if (reload == PlanReload.Reloading) "불러오는 중…" else "최신 계획 불러오기",
                    reload != PlanReload.Reloading, onReload)
                else primary(CalendarMoveText.RETRY, true, onRetry)
            }
            else -> {
                secondary(CalendarMoveText.CANCEL, onCancel)
                primary(if (draft.auto) CalendarMoveText.APPLY else CalendarMoveText.CONFIRM, problem == null && !draft.unchanged, onConfirm)
            }
        }
    }
}

/** The prototype's flat 12-radius sheet buttons. */
@Composable
private fun SheetButton(text: String, onClick: () -> Unit, modifier: Modifier, fontSize: androidx.compose.ui.unit.TextUnit,
                        fill: Color, content: Color, weight: FontWeight, enabled: Boolean = true) {
    val secondary = fill == UiColors.Secondary
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(if (secondary) Color.White else fill)
        .border(1.dp, if (secondary) Color(0xFFD0D2D6) else Color.Transparent, RoundedCornerShape(12.dp))
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Text(text, fontSize = fontSize, fontWeight = weight, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 8.dp))
    }
}
