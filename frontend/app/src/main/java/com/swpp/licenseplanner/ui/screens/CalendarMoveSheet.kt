package com.swpp.licenseplanner.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val SheetInk = Color(0xFF202124)
private val SheetMuted = Color(0xFF6B716D)
private val SheetWarning = Color(0xFFB52E3C)

/** Copy of the move preview's actions, shared with tests. */
internal object CalendarMoveText {
    const val EYEBROW = "이동 미리보기"
    const val CANCEL = "취소"
    const val CONFIRM = "확인"
    const val SENDING = "옮기는 중…"
    const val CONFIRM_OUTSIDE = "이번 한 번만 옮기기"
    const val RECHECK = "겹치는 시간 다시 확인"
    const val RETRY = "다시 시도"
    const val CHOOSE_AGAIN = "다시 옮기기"
    const val CLOSE = "닫기"
    const val OUTSIDE = "설정한 공부 시간 밖이에요. 이번 한 번만 이 시간으로 옮길까요? 설정한 공부 시간은 그대로예요."
    const val SENDING_NOTE = "일정을 옮기는 중이에요. 결과가 올 때까지 기다려 주세요."
}

/**
 * The bottom sheet of a calendar move, adapted from calendar-prototype's move preview: the
 * target date, the session's before and after times, that date's other entries in month view,
 * and cancel and confirm. Once confirmed, it follows [progress] instead: sending, a refusal, the
 * one-time outside-window question or a failure with retry. The handle collapses the details.
 */
@Composable
internal fun CalendarMoveSheet(
    state: CalendarMoveState,
    draft: CalendarMoveDraft,
    entries: List<CalendarEntry>,
    problem: CalendarMoveProblem?,
    progress: CalendarMoveProgress?,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onConfirmOutside: () -> Unit,
    onRecheck: () -> Unit,
    onRetry: () -> Unit,
    onChooseAgain: () -> Unit,
) {
    val dragging = state.dragging
    val overlaps = remember(draft, entries) { calendarMoveOverlaps(draft, entries) }
    val target = draft.start.toLocalDate()
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("calendar-move-sheet"),
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
        color = Color.White,
        shadowElevation = 12.dp,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
            val label = if (state.sheetExpanded) "상세 일정 접기" else "상세 일정 펼치기"
            Box(Modifier.fillMaxWidth().height(28.dp)
                .pointerInput(Unit) {
                    var total = 0f
                    detectVerticalDragGestures(
                        onDragStart = { total = 0f },
                        onDragEnd = { if (total > 24f) state.sheetExpanded = false else if (total < -24f) state.sheetExpanded = true },
                        onVerticalDrag = { change, amount -> change.consume(); total += amount },
                    )
                }
                .clickable { state.sheetExpanded = !state.sheetExpanded }
                .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(36.dp, 4.dp).background(Color(0xFFDFDFDF), RoundedCornerShape(3.dp)))
            }
            Text(CalendarMoveText.EYEBROW, fontSize = 11.sp, color = SheetMuted)
            Text(calendarMoveHeading(target), Modifier.testTag("calendar-move-heading"), fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold, color = SheetInk)
            Text(calendarMoveSummary(draft, problem, dragging), fontSize = 12.sp, color = SheetMuted,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (state.sheetExpanded && !dragging) {
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MoveTimeBox("변경 전", calendarMoveDate(draft.entry.start.toLocalDate()),
                        calendarMoveTimes(draft.entry.start, draft.entry.end), Modifier.weight(1f))
                    MoveTimeBox("변경 후", calendarMoveDate(target), calendarMoveTimes(draft.start, draft.end),
                        Modifier.weight(1f), highlighted = true)
                }
                if (!draft.timed) MoveDayEntries(draft, entries, overlaps)
            }
            MoveStatus(draft, problem, overlaps.isNotEmpty(), dragging, progress)
            // As in calendar-prototype, cancel and confirm appear once the session is dropped.
            if (!dragging) MoveActions(draft, problem, false, progress, onConfirm, onCancel, onConfirmOutside, onRecheck, onRetry, onChooseAgain)
        }
    }
}

@Composable
private fun MoveTimeBox(label: String, date: String, times: String, modifier: Modifier, highlighted: Boolean = false) {
    Column(modifier.background(if (highlighted) Color(0xFFEFF6F1) else Color(0xFFF4F5F6), RoundedCornerShape(10.dp))
        .padding(horizontal = 12.dp, vertical = 8.dp)) {
        Text(label, fontSize = 11.sp, color = SheetMuted)
        Text(date, fontSize = 11.sp, color = SheetMuted)
        Text(times, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = SheetInk)
    }
}

/** The target date's entries with the moved session at its proposed time, overlaps marked. */
@Composable
private fun MoveDayEntries(draft: CalendarMoveDraft, entries: List<CalendarEntry>, overlaps: List<CalendarEntry>) {
    val date = draft.start.toLocalDate()
    val overlapping = overlaps.map { it.planOrdinal to it.id }.toSet()
    val shown = remember(draft, entries) {
        val others = entries.filter { it.covers(date) && !(it.id == draft.entry.id && it.planOrdinal == draft.entry.planOrdinal) }
        (others + draft.entry.copy(start = draft.start, end = draft.end, preview = true))
            .sortedWith(compareBy({ it.start }, { if (it.preview) 1 else 0 }))
    }
    Column(Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(max = 168.dp).verticalScroll(rememberScrollState())
        .testTag("calendar-move-day-entries"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        shown.forEach { entry ->
            val overlap = if (entry.preview) overlaps.isNotEmpty() else (entry.planOrdinal to entry.id) in overlapping
            Row(Modifier.fillMaxWidth()
                .then(if (overlap) Modifier.border(1.dp, SheetWarning, RoundedCornerShape(8.dp)) else Modifier)
                .background(if (entry.preview) Color(0xFFF4F5F6) else Color.Transparent, RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(3.dp).height(30.dp).background(entryColor(entry), RoundedCornerShape(2.dp)))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(entry.title, Modifier.weight(1f, fill = false), fontSize = 12.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, color = SheetInk)
                        if (entry.preview) Text("이동 예정", Modifier.background(SheetInk, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp), fontSize = 9.sp, color = Color.White)
                    }
                    Text(if (entry.allDay) "종일" else calendarMoveTimes(entry.start, entry.end), fontSize = 10.sp, color = SheetMuted)
                }
                if (overlap) Text("!", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = SheetWarning)
            }
        }
    }
}

@Composable
private fun MoveStatus(draft: CalendarMoveDraft, problem: CalendarMoveProblem?, overlap: Boolean, dragging: Boolean,
                       progress: CalendarMoveProgress?) {
    val modifier = Modifier.fillMaxWidth().padding(top = 10.dp).testTag("calendar-move-status")
        .semantics { liveRegion = LiveRegionMode.Polite }
    when (progress) {
        CalendarMoveProgress.Sending -> Row(modifier, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Text(CalendarMoveText.SENDING_NOTE, fontSize = 12.sp, color = SheetInk)
        }
        CalendarMoveProgress.OutsideWindows -> Text(CalendarMoveText.OUTSIDE, modifier, fontSize = 12.sp, color = SheetInk)
        is CalendarMoveProgress.ExternalOverlap -> Text(progress.message, modifier, fontSize = 12.sp, color = SheetWarning)
        is CalendarMoveProgress.Rejected -> Text(progress.message, modifier, fontSize = 12.sp, color = SheetWarning)
        is CalendarMoveProgress.Failed -> Text("일정을 옮기지 못했어요. ${progress.message}", modifier, fontSize = 12.sp, color = SheetWarning)
        else -> {
            val guidance = calendarMoveGuidance(draft, problem, overlap, dragging)
            Text(guidance, modifier, fontSize = 12.sp, color = if (problem != null || overlap) SheetWarning else SheetMuted)
        }
    }
}

@Composable
private fun MoveActions(
    draft: CalendarMoveDraft,
    problem: CalendarMoveProblem?,
    dragging: Boolean,
    progress: CalendarMoveProgress?,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onConfirmOutside: () -> Unit,
    onRecheck: () -> Unit,
    onRetry: () -> Unit,
    onChooseAgain: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val secondary: @Composable (String, Boolean, () -> Unit) -> Unit = { text, enabled, action ->
            OutlinedButton(action, Modifier.weight(1f).height(48.dp), enabled = enabled) { Text(text, color = SheetInk) }
        }
        val primary: @Composable (String, Boolean, () -> Unit) -> Unit = { text, enabled, action ->
            Button(action, Modifier.weight(1f).height(48.dp), enabled = enabled,
                colors = ButtonDefaults.buttonColors(containerColor = SheetInk)) { Text(text) }
        }
        when (progress) {
            CalendarMoveProgress.Sending -> primary(CalendarMoveText.SENDING, false) {}
            CalendarMoveProgress.OutsideWindows -> {
                secondary(CalendarMoveText.CANCEL, true, onCancel)
                primary(CalendarMoveText.CONFIRM_OUTSIDE, true, onConfirmOutside)
            }
            is CalendarMoveProgress.ExternalOverlap -> {
                secondary(CalendarMoveText.CANCEL, true, onCancel)
                primary(CalendarMoveText.RECHECK, true, onRecheck)
            }
            is CalendarMoveProgress.Rejected -> {
                secondary(CalendarMoveText.CLOSE, true, onCancel)
                primary(CalendarMoveText.CHOOSE_AGAIN, true, onChooseAgain)
            }
            is CalendarMoveProgress.Failed -> {
                secondary(CalendarMoveText.CANCEL, true, onCancel)
                primary(CalendarMoveText.RETRY, true, onRetry)
            }
            else -> {
                secondary(CalendarMoveText.CANCEL, !dragging, onCancel)
                primary(CalendarMoveText.CONFIRM, !dragging && problem == null && !draft.unchanged, onConfirm)
            }
        }
    }
}
