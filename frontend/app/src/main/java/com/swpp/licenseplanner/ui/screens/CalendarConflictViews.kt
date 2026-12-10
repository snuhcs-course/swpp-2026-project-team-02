package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.reloadMessage

import com.swpp.licenseplanner.ui.theme.UiColors
import com.swpp.licenseplanner.ui.components.DialogDismissButton
import com.swpp.licenseplanner.ui.theme.ButtonIntent
import com.swpp.licenseplanner.ui.theme.UiButtonColors
import com.swpp.licenseplanner.ui.theme.UiMetrics

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

private val ConflictRed = Color(0xFFB44A54)

/**
 * calendar-prototype's 충돌 일정 dialog: each conflicting session with its date and time and
 * what it overlaps. Choosing one closes the dialog and shows it in week view.
 */
@Composable
internal fun CalendarConflictList(conflicts: List<CalendarConflict>, onLocate: (CalendarEntry) -> Unit, onClose: () -> Unit,
    onAutoFix: (() -> Unit)? = null, scrollState: androidx.compose.foundation.ScrollState = rememberScrollState()) {
    Dialog(onDismissRequest = onClose) {
        Surface(shape = RoundedCornerShape(22.dp), color = Color.White, modifier = Modifier.testTag("calendar-conflict-list")) {
            Column(Modifier.padding(start = 22.dp, end = 22.dp, top = 20.dp, bottom = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("충돌 일정", Modifier.weight(1f), fontSize = UiMetrics.DialogTitle, fontWeight = FontWeight.SemiBold, color = Color(0xFF202124))
                    PopupHelpButton(PopupHelpTopic.CONFLICTS)
                    Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClose)
                        .semantics { contentDescription = "충돌 일정 닫기" }, contentAlignment = Alignment.Center) {
                        CalendarIconGlyph(CalendarIcon.Close, Color(0xFF777777))
                    }
                }
                Column(Modifier.weight(1f, fill = false).heightIn(max = 420.dp).verticalScroll(scrollState)) {
                    if (conflicts.isEmpty()) Text("지금은 충돌 일정이 없어요.", Modifier.padding(vertical = 18.dp),
                        fontSize = 13.sp, color = Color(0xFF999999))
                    conflicts.forEachIndexed { index, conflict ->
                        val entry = conflict.entry
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button) { onLocate(entry) }
                            .semantics { contentDescription = "${entry.title} 주 보기에서 확인" }
                            .padding(horizontal = 8.dp, vertical = 13.dp)) {
                            Text(entry.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF202124))
                            Text("${calendarLongDate(entry.start.toLocalDate())} · ${calendarMoveTimes(entry.start, entry.end)}",
                                Modifier.padding(vertical = 8.dp), fontSize = 11.sp, color = Color(0xFF888888))
                            val lines = conflict.overlaps.map(::calendarConflictLine)
                                .ifEmpty { listOf("휴대폰 캘린더 일정과 시간이 겹쳐요") }
                            lines.forEach { Text(it, fontSize = 11.sp, lineHeight = 20.sp, color = ConflictRed) }
                        }
                        if (index < conflicts.lastIndex) HorizontalDivider(color = Color(0xFFEEEEEE))
                    }
                }
                if (onAutoFix != null && conflicts.isNotEmpty()) CreationButton("한 번에 자동 수정하기",
                    Modifier.fillMaxWidth().padding(top = 12.dp), Color(0xFF2B8A57), Color.White, true, intent = ButtonIntent.Preview, accentOverride = UiColors.Error, onClick = onAutoFix)
                CreationButton("닫기", Modifier.fillMaxWidth().padding(top = 12.dp), Color.White, Color(0xFF202124),
                    enabled = true, intent = ButtonIntent.Dismiss, onClick = onClose)
            }
        }
    }
}

@Composable
internal fun ConflictBatchDialog(state: com.swpp.licenseplanner.ui.ConflictBatchState, onClose: () -> Unit,
    onRetry: () -> Unit, onPermission: () -> Unit) {
    AlertDialog(onDismissRequest = { if (!state.applying) onClose() }, title = {
        Text(if (state.applying) "충돌 일정을 수정하고 있어요" else if (state.loading) "가능한 시간을 배치하고 있어요" else "자동 수정 안내")
    }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (state.applying) CircularProgressIndicator(Modifier.size(28.dp).align(Alignment.CenterHorizontally))
            if (state.loading) {
                val fraction = if (state.total == 0) 0f else state.processed.toFloat() / state.total
                val animated by animateFloatAsState(fraction, tween(180), label = "conflict allocation progress")
                LinearProgressIndicator(progress = { animated }, modifier = Modifier.fillMaxWidth())
                Text(if (state.total == 0) "0% · 휴대폰 일정과 배치 조건 확인 중" else
                    "${(fraction * 100).toInt()}% · 배치 검토 ${state.processed} / ${state.total}", fontSize = 13.sp)
                Text("${state.targets.size}개 일정을 여러 순서로 비교해 가능한 배치를 찾아요.", fontSize = 11.sp, color = Color(0xFF777777))
            }
            Text(state.error?.replace(" 세부 메시지를 확인해 주세요.", "") ?: if (state.applying) "확인한 변경 내용을 저장하고 있어요." else "모든 계획의 선호 시간과 시험일을 확인해요. 실제 일정은 아직 바뀌지 않아요.",
                fontSize = 13.sp, lineHeight = 21.sp)
            state.apiError?.let { ErrorDetailsLink(it) }
            if (!state.loading && !state.applying && state.needsPermission) TextButton(onClick = onPermission, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = UiColors.Error)) { Text("캘린더 권한 확인") }
        }
    }, confirmButton = {
        if (!state.loading && !state.applying) CreationButton("다시 계산", Modifier, UiColors.Preview, Color.White,
            enabled = true, intent = ButtonIntent.Preview, accentOverride = UiColors.Error, onClick = onRetry)
    }, dismissButton = { if (!state.applying) DialogDismissButton(onClick = onClose) { Text("취소") } })
}

@Composable
internal fun ConflictBatchSheet(state: com.swpp.licenseplanner.ui.ConflictBatchState, expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit, onConfirm: () -> Unit,
    onCancel: () -> Unit, onRetry: () -> Unit, onLocate: (com.swpp.licenseplanner.domain.CalendarTimeEdit) -> Unit,
    reload: PlanReload? = null, onReload: () -> Unit = {}) {
    var detailsExpanded by androidx.compose.runtime.saveable.rememberSaveable(state.targets) { androidx.compose.runtime.mutableStateOf(state.unresolved.isNotEmpty()) }
    val detailsScroll = rememberScrollState()
    val threshold = with(LocalDensity.current) { 28.dp.toPx() }
    val gesture = Modifier.pointerInput(state.targets, threshold) {
        var distance = 0f
        detectVerticalDragGestures(onDragStart = { distance = 0f },
            onDragEnd = { if (distance > threshold) onExpandedChange(false) else if (distance < -threshold) onExpandedChange(true) },
            onVerticalDrag = { change, amount -> change.consume(); distance += amount })
    }
    CalendarPanelSurface(Modifier.fillMaxWidth(), color = Color.White, shadowElevation = 10.dp,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)) {
        Column(Modifier.calendarPanelNavigationPadding().then(gesture).padding(start = UiMetrics.PageInset, end = UiMetrics.PageInset, top = 18.dp, bottom = UiMetrics.PreviewActionBottomInset), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable { onExpandedChange(!expanded) }
                .semantics { contentDescription = if (expanded) "자동 수정 미리보기 접기" else "자동 수정 미리보기 펼치기" }
                .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("충돌 일정 자동 수정 미리보기", Modifier.weight(1f), fontSize = UiMetrics.PreviewTitle, lineHeight = UiMetrics.PreviewTitleLine, letterSpacing = (-0.5).sp, fontWeight = FontWeight.SemiBold)
                Text(if (expanded) "접기" else "펼치기", fontSize = UiMetrics.PreviewBody, lineHeight = UiMetrics.PreviewBodyLine, color = Color(0xFF52705D))
            }
            Text(if (state.awaitingCompletion && state.edits.isEmpty()) "${state.applied}개 일정 반영 확인 완료"
                else "${state.edits.size}개 일정 · ${state.edits.map { it.ordinal }.distinct().size}개 계획 수정 예정",
                fontSize = UiMetrics.PreviewBody, lineHeight = UiMetrics.PreviewBodyLine, color = Color(0xFF52705D))
            if (!expanded && state.unresolved.isNotEmpty()) Text("남은 충돌 ${state.unresolved.size}개 · 펼쳐서 직접 조정할 일정을 확인하세요.", fontSize = UiMetrics.PreviewBody, lineHeight = UiMetrics.PreviewBodyLine, color = ConflictRed)
            val errorMessage = state.error?.replace(" 세부 메시지를 확인해 주세요.", "") ?: state.recoveryNotice
            if (!expanded && errorMessage != null) Text(errorMessage, fontSize = UiMetrics.PreviewBody, lineHeight = UiMetrics.PreviewBodyLine, color = if (state.error == null) Color(0xFF777777) else ConflictRed)
            AnimatedVisibility(expanded, enter = expandVertically(if (LocalCalendarBottomContainer.current) androidx.compose.animation.core.snap() else tween(280)) + fadeIn(tween(180)),
                exit = shrinkVertically(if (LocalCalendarBottomContainer.current) androidx.compose.animation.core.snap() else tween(280)) + fadeOut(tween(140))) {
            Column(Modifier.fillMaxWidth().then(if (LocalCalendarBottomContainer.current) Modifier else Modifier.animateContentSize(tween(280))), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.related > 0) Text("학습 시간 유지를 위해 관련 일정 ${state.related}개도 함께 조정해요.", fontSize = UiMetrics.PreviewBody, lineHeight = UiMetrics.PreviewBodyLine, color = Color(0xFF777777))
            if (state.unresolved.isNotEmpty()) Text("미리보기에 충돌 일정 ${state.unresolved.size}개가 남아 있어요. 아래 일정을 눌러 확인하고, 달력에서 길게 눌러 직접 조정해 주세요. 이미 시작한 미기록 일정은 학습 기록을 먼저 확인해 주세요.",
                fontSize = UiMetrics.PreviewBody, lineHeight = UiMetrics.PreviewBodyLine, color = ConflictRed)
            Text(errorMessage ?: "일정을 길게 눌러 직접 조정할 수 있어요. 이동 확인도 미리보기에만 반영되고, 아래 마지막 ‘적용하기’ 전까지 실제 일정과 기록은 바뀌지 않아요.",
                fontSize = UiMetrics.PreviewBody, lineHeight = UiMetrics.PreviewBodyLine, color = if (state.error == null) Color(0xFF888888) else Color(0xFFB44A54))
            Text("변경 내용 ${if (detailsExpanded) "접기" else "보기"}", Modifier.clip(RoundedCornerShape(6.dp)).clickable { detailsExpanded = !detailsExpanded }
                .padding(vertical = 5.dp), fontSize = UiMetrics.PreviewBody, lineHeight = UiMetrics.PreviewBodyLine, color = Color(0xFF2B8A57))
            if (detailsExpanded) Column(Modifier.heightIn(max = 180.dp).verticalScroll(detailsScroll)) {
                state.unresolved.forEach { (ordinal, id) ->
                    val plan = state.sources.firstOrNull { it.ordinal == ordinal }
                    val row = plan?.current?.schedules?.firstOrNull { it.scheduleId == id }
                    val edited = state.edits.firstOrNull { it.ordinal == ordinal && it.scheduleId == id }
                    val start = edited?.start ?: row?.startDate?.let(com.swpp.licenseplanner.domain.WireDateTime::parseOrNull)
                    Text("직접 조정 필요 · ${row?.topic.orEmpty()} · ${plan?.displayName.orEmpty()}\n${start?.let { "${monthDay(it.toLocalDate())} ${it.toLocalTime()}" }.orEmpty()}",
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable(enabled = start != null) {
                            start?.let { onLocate(com.swpp.licenseplanner.domain.CalendarTimeEdit(ordinal, id, it)) }
                        }.padding(vertical = 8.dp), fontSize = UiMetrics.PreviewBody, lineHeight = UiMetrics.PreviewBodyLine, color = ConflictRed)
                }
                state.edits.sortedBy { it.start }.forEach { edit ->
                    val plan = state.sources.firstOrNull { it.ordinal == edit.ordinal }
                    val row = plan?.current?.schedules?.firstOrNull { it.scheduleId == edit.scheduleId }
                    val old = row?.startDate?.let(com.swpp.licenseplanner.domain.WireDateTime::parseOrNull)
                    Text("${row?.topic.orEmpty()} · ${plan?.displayName.orEmpty()}\n${old?.let { "${monthDay(it.toLocalDate())} ${it.toLocalTime()}" }.orEmpty()} → ${monthDay(edit.start.toLocalDate())} ${edit.start.toLocalTime()}",
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable { onLocate(edit) }.padding(vertical = 8.dp),
                        fontSize = UiMetrics.PreviewBody, lineHeight = UiMetrics.PreviewBodyLine)
                }
            }
            if (state.unresolved.isNotEmpty() && state.edits.isNotEmpty()) Text("적용하면 변경 예정 ${state.edits.size}개만 적용해요. 남은 충돌 일정은 원래 위치를 유지해요.", fontSize = UiMetrics.PreviewBody, lineHeight = UiMetrics.PreviewBodyLine, color = Color(0xFF777777))
            }
            }
            state.apiError?.let { ErrorDetailsLink(it) }
            if (state.needsRebuild && reload != null) {
                (reload as? PlanReload.Failed)?.let { Text(it.error.reloadMessage(), color = ConflictRed, fontSize = UiMetrics.PreviewBody) }
            } else if (state.needsRebuild) TextButton(onClick = onRetry) { Text("다시 계산", fontSize = UiMetrics.PreviewActionLabel) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FlatButton(if (state.applied > 0) "닫기" else "취소", Modifier.weight(1f), Color(0xFFEEEEF1), Color(0xFF202124),
                    enabled = !state.applying, minimumHeight = UiMetrics.PreviewActionHeight, labelSize = UiMetrics.PreviewActionLabel, onClick = onCancel)
                if (state.needsRebuild && reload != null) FlatButton(
                    if (reload == PlanReload.Reloading) "불러오는 중…" else "최신 계획 불러오기",
                    Modifier.weight(1f), Color(0xFF2B8A57), Color.White,
                    enabled = reload != PlanReload.Reloading, busy = reload == PlanReload.Reloading,
                    intent = ButtonIntent.Preview, minimumHeight = UiMetrics.PreviewActionHeight,
                    labelSize = UiMetrics.PreviewActionLabel, onClick = onReload)
                else FlatButton(if (state.applying) "저장하는 중…" else "적용하기", Modifier.weight(1f), Color(0xFF2B8A57), Color.White,
                    enabled = state.canConfirm, busy = state.applying, minimumHeight = UiMetrics.PreviewActionHeight, labelSize = UiMetrics.PreviewActionLabel, onClick = onConfirm)
            }
        }
    }
}

/** The prototype's bottom button back to the conflict list after a session was located. */
@Composable
internal fun ConflictReturnNotice(
    modifier: Modifier,
    label: String = "충돌 일정 목록으로 돌아가기",
    onReturn: () -> Unit,
    onDismiss: () -> Unit,
) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White)
        .border(1.dp, Color(0xFFC9DECF), RoundedCornerShape(14.dp)).testTag("calendar-conflict-return"),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(role = Role.Button, onClick = onReturn).padding(vertical = 14.dp, horizontal = 12.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            CalendarIconGlyph(CalendarIcon.Back, Color(0xFF357548), 19.dp)
            Text(label, Modifier.padding(start = 9.dp), fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold, color = Color(0xFF357548))
        }
        Box(Modifier.size(44.dp).clickable(onClick = onDismiss).semantics { contentDescription = "돌아가기 안내 닫기" },
            contentAlignment = Alignment.Center) { CalendarIconGlyph(CalendarIcon.Close, Color(0xFF357548), 20.dp) }
    }
}

/**
 * The calendar home's one-line phone-calendar notice: why conflicts could not be checked and the
 * one action that fixes it, in the prototype's soft banner style. × hides it until the app restarts.
 */
@Composable
internal fun HomeCalendarNotice(failure: com.swpp.licenseplanner.data.CalendarReadOutcome?, enabled: Boolean, onCheck: () -> Unit) {
    var dismissed by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val (text, action) = when (failure) {
        com.swpp.licenseplanner.data.CalendarReadOutcome.PermissionMissing -> "휴대폰 일정과 겹치는지 확인하려면 캘린더 권한이 필요해요." to "허용"
        com.swpp.licenseplanner.data.CalendarReadOutcome.Unavailable -> "휴대폰 캘린더를 불러오지 못했어요." to "다시 확인"
        else -> return
    }
    if (dismissed) return
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(Color.White).border(1.dp, Color(0xFFDDE8E0), RoundedCornerShape(12.dp))
        .padding(start = 12.dp).testTag("calendar-permission-notice"), verticalAlignment = Alignment.CenterVertically) {
        CalendarIconGlyph(CalendarIcon.Calendar, Color(0xFF52685A), 17.dp)
        Text(text, Modifier.weight(1f).padding(horizontal = 9.dp, vertical = 10.dp), fontSize = 12.sp, lineHeight = 17.sp,
            color = Color(0xFF3F5546))
        Text(action, Modifier.clip(RoundedCornerShape(8.dp)).background(if (enabled) Color(0xFF2B8A57) else Color(0xFFE5E5E8))
            .clickable(enabled = enabled, role = Role.Button, onClick = onCheck).padding(horizontal = 11.dp, vertical = 6.dp),
            fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (enabled) Color.White else Color(0xFFA0A0A6))
        Box(Modifier.size(40.dp).clickable { dismissed = true }.semantics { contentDescription = "안내 닫기" },
            contentAlignment = Alignment.Center) { CalendarIconGlyph(CalendarIcon.Close, Color(0xFF52685A), 18.dp) }
    }
}
