package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.theme.ButtonIntent
import com.swpp.licenseplanner.ui.theme.UiButtonColors
import com.swpp.licenseplanner.ui.components.PrimaryButton
import com.swpp.licenseplanner.ui.components.SecondaryButton
import com.swpp.licenseplanner.ui.theme.UiColors
import com.swpp.licenseplanner.ui.theme.UiMetrics

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private val ExamGreen = UiColors.Action
private val ExamInk = UiColors.Ink
private val ExamMuted = Color(0xFF777777)

/** The calendar preview sheet's eyebrow and summary for a study-time change. */
internal const val StudyTimePreviewEyebrow = "공부 시간 변경 미리보기"

internal fun studyTimePreviewSummary(moved: Int, placed: Int): String =
    "새 공부 시간에 맞지 않는 일정 ${moved}개를" + (if (placed != moved) " 일정 ${placed}개로" else "") + " 다시 배치해요."

internal fun studyTimeDoneMessage(placed: Int): String =
    if (placed > 0) "공부 시간을 바꾸고 일정 ${placed}개를 다시 배치했어요." else "공부 시간을 바꿨어요. 옮긴 일정은 없어요."

/** Said when the new exam leaves sessions with no remaining study time after it. */
internal const val ExamKeptNotice = "남은 공부 시간이 없는 일정은 시험일 뒤에 있어도 그대로 둬요."

/** What the exam-date dialog says about a picked date. */
internal sealed interface ExamPick {
    data object Unchanged : ExamPick
    data class Invalid(val message: String) : ExamPick
    data class Ready(val beyond: Int) : ExamPick
}

internal fun examPickMessage(pick: ExamPick): String = when (pick) {
    ExamPick.Unchanged -> "지금 시험일과 같아요."
    is ExamPick.Invalid -> pick.message
    is ExamPick.Ready -> if (pick.beyond > 0)
        "변경할 시험일 뒤에 학습 일정 ${pick.beyond}개가 있어요. 확인하면 새 시험일 전으로 다시 배치한 변경 예정을 달력에서 먼저 보여드려요."
    else "학습 일정 이동 마감일도 바뀌어요. 기존 학습 일정은 그대로 유지돼요."
}

/** The prototype's 시험일 변경 dialog: a date, what it would change, and cancel/confirm. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExamDateDialog(
    current: LocalDate,
    today: LocalDate,
    impact: (LocalDate) -> ExamPick,
    busy: Boolean,
    onCancel: () -> Unit,
    onConfirm: (LocalDate) -> Unit,
) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = current.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = remember(today) {
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                    Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().isAfter(today)
            }
        },
    )
    val picked = state.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
    val pick = picked?.let(impact)
    Dialog(onDismissRequest = { if (!busy) onCancel() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(horizontal = 16.dp).fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = Color.White) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 22.dp)) {
                Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("시험일 변경", Modifier.weight(1f), fontSize = UiMetrics.DialogTitle, fontWeight = FontWeight.SemiBold, color = ExamInk)
                    Box(Modifier.size(UiMetrics.IconTarget).clip(RoundedCornerShape(UiMetrics.ControlRadius))
                        .clickable(enabled = !busy, role = Role.Button, onClick = onCancel)
                        .semantics { contentDescription = "시험일 변경 닫기" }, contentAlignment = Alignment.Center) {
                        CalendarIconGlyph(CalendarIcon.Close, if (busy) UiColors.DisabledInk else ExamMuted)
                    }
                }
                Text("지금 시험일 ${calendarLongDate(current)}", Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
                    fontSize = 12.sp, color = Color(0xFF888888))
                DatePicker(state, title = null, headline = null, showModeToggle = false,
                    colors = DatePickerDefaults.colors(containerColor = Color.White, selectedDayContainerColor = ExamGreen,
                        todayDateBorderColor = ExamGreen, todayContentColor = ExamGreen))
                if (pick != null) Text(examPickMessage(pick), Modifier.padding(horizontal = 24.dp).testTag("exam-impact"),
                    fontSize = 12.sp, lineHeight = 20.sp,
                    color = if (pick is ExamPick.Invalid) Color(0xFFC23039) else Color(0xFF888888))
                Spacer(Modifier.height(18.dp))
                Row(Modifier.padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FlatButton("취소", Modifier.weight(1f), Color(0xFFEEEEF1), ExamInk, enabled = !busy, onClick = onCancel)
                    val ready = pick is ExamPick.Ready && !busy
                    FlatButton(if (busy) "확인하는 중…" else if ((pick as? ExamPick.Ready)?.beyond?.let { it > 0 } == true) "변경 예정 보기" else "변경하기",
                        Modifier.weight(1f), ExamGreen, Color.White, enabled = ready, busy = busy,
                        intent = if ((pick as? ExamPick.Ready)?.beyond?.let { it > 0 } == true) ButtonIntent.Preview else ButtonIntent.Commit) { picked?.let(onConfirm) }
                }
            }
        }
    }
}

@Composable
internal fun FlatButton(
    text: String, modifier: Modifier, fill: Color, content: Color, enabled: Boolean, busy: Boolean = false,
    minimumHeight: androidx.compose.ui.unit.Dp = UiMetrics.ButtonHeight,
    labelSize: androidx.compose.ui.unit.TextUnit = 14.sp, intent: ButtonIntent? = null, onClick: () -> Unit,
) {
    val role = intent ?: if (fill == UiColors.Secondary) ButtonIntent.Dismiss else ButtonIntent.Commit
    val buttonFill = UiButtonColors.background(role)
    val buttonInk = UiButtonColors.foreground(role)
    Box(modifier.heightIn(min = minimumHeight).clip(RoundedCornerShape(12.dp))
        .background(if (enabled || busy) buttonFill else UiColors.DisabledSurface)
        .border(1.dp, if (enabled || busy) UiButtonColors.border(role) else Color.Transparent, RoundedCornerShape(UiMetrics.ControlRadius))
        .clickable(enabled = enabled && !busy, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (busy) { CircularProgressIndicator(Modifier.size(15.dp), color = buttonInk, strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
            Text(text, fontSize = labelSize, fontWeight = FontWeight.SemiBold, color = if (enabled || busy) buttonInk else UiColors.DisabledInk)
        }
    }
}

/**
 * An unsaved exam-date change shown on the calendar: [rows] replace the plan's rows, the [placed]
 * rows blink at their proposed places, and nothing changes until [onApply].
 */
internal class CalendarExamPreview(
    val ordinal: Int,
    val rows: List<com.swpp.licenseplanner.data.model.ScheduleRow>,
    val placed: Set<String>,
    val before: LocalDate,
    val after: LocalDate,
    val moved: Int,
    val shortened: Int,
    val saving: Boolean,
    val onApply: () -> Unit,
    val onCancel: () -> Unit,
    /** Only the remaining study moves; the exam date stays. */
    val remaining: Boolean = false,
    /** Sessions with no remaining study time that stay after the new exam. */
    val kept: Int = 0,
    /** Texts for other previews on the same sheet (자가 진단); null keeps the exam or replan texts. */
    val eyebrow: String? = null,
    val summary: String? = null,
    val applyLabel: String = "적용하기",
    val cancelLabel: String = "취소",
    val agentSummary: String? = null,
)

@Composable
internal fun ExamPreviewSheet(preview: CalendarExamPreview) {
    CalendarPanelSurface(Modifier.fillMaxWidth().testTag("exam-preview-sheet"), shape = RoundedCornerShape(topStart = 25.dp, topEnd = 25.dp),
        color = Color.White, shadowElevation = 14.dp) {
        Column(Modifier.calendarPanelNavigationPadding().padding(start = UiMetrics.PageInset, end = UiMetrics.PageInset, top = 18.dp, bottom = UiMetrics.PreviewActionBottomInset)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(preview.eyebrow ?: if (preview.remaining) "남은 공부 다시 배치 미리보기" else "시험일 변경 미리보기", Modifier.weight(1f), fontSize = UiMetrics.PreviewCaption, lineHeight = UiMetrics.PreviewCaptionLine,
                    color = ExamGreen, fontWeight = FontWeight.SemiBold)
            }
            if (!preview.remaining) Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                ExamDateBox("변경 전 시험일", preview.before, Modifier.weight(1f), Color(0xFFF5F5F7), Color(0xFFE8E8EB))
                Text("→", Modifier.padding(horizontal = 10.dp), fontSize = 16.sp, color = ExamMuted)
                ExamDateBox("변경 후 시험일", preview.after, Modifier.weight(1f), Color.White, Color(0xFFBDD7C5))
            } else Text("시험일 ${calendarLongDate(preview.after)}까지", Modifier.padding(top = 4.dp), fontSize = UiMetrics.PreviewTitle, lineHeight = UiMetrics.PreviewTitleLine, letterSpacing = (-0.5).sp,
                fontWeight = FontWeight.SemiBold, color = ExamInk)
            val pieces = if (preview.placed.size != preview.moved) " 일정 ${preview.placed.size}개로" else ""
            Text((preview.summary ?: if (preview.remaining) "남은 공부가 있는 일정 ${preview.moved}개를$pieces 지금부터 다시 배치해요."
                else "새 시험일 뒤의 학습 일정 ${preview.moved}개를$pieces 다시 배치해요.") +
                (if (preview.shortened > 0) " 30분보다 짧아지는 일정 ${preview.shortened}개가 있어요." else ""),
                Modifier.padding(top = 12.dp), fontSize = UiMetrics.PreviewBody, lineHeight = UiMetrics.PreviewBodyLine, color = Color(0xFF555555))
            if (preview.kept > 0) Text(ExamKeptNotice, Modifier.padding(top = 4.dp).testTag("exam-kept-notice"), fontSize = UiMetrics.PreviewBody,
                lineHeight = UiMetrics.PreviewBodyLine, color = Color(0xFF555555))
            Text("깜빡이는 일정이 바뀔 자리예요. ${preview.applyLabel}를 눌러야 실제 일정이 바뀝니다.", Modifier.padding(top = 4.dp),
                fontSize = UiMetrics.PreviewBody, lineHeight = UiMetrics.PreviewBodyLine, color = Color(0xFF999999))
            Row(Modifier.padding(top = UiMetrics.PreviewActionTopInset), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FlatButton(preview.cancelLabel, Modifier.weight(1f), Color(0xFFEEEEF1), ExamInk, enabled = !preview.saving, minimumHeight = UiMetrics.PreviewActionHeight, labelSize = UiMetrics.PreviewActionLabel, onClick = preview.onCancel)
                FlatButton(if (preview.saving) "적용하는 중…" else preview.applyLabel, Modifier.weight(1f), ExamGreen, Color.White,
                    enabled = !preview.saving, busy = preview.saving, minimumHeight = UiMetrics.PreviewActionHeight, labelSize = UiMetrics.PreviewActionLabel, onClick = preview.onApply)
            }
        }
    }
}

@Composable
private fun ExamDateBox(label: String, date: LocalDate, modifier: Modifier, fill: Color, border: Color) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(fill).border(1.dp, border, RoundedCornerShape(12.dp))
        .padding(horizontal = 12.dp, vertical = 9.dp)) {
        Text(label, fontSize = 10.sp, color = Color(0xFF888888))
        Text("%d.%02d.%02d".format(date.year, date.monthValue, date.dayOfMonth), Modifier.padding(top = 3.dp),
            fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF344E3E))
    }
}

/** Offer an optional diagnosis before the existing remaining-study confirmation. */
@Composable
internal fun ReplanDiagnosisDialog(
    planName: String,
    diagnosisReason: String?,
    replanReason: String?,
    onDiagnose: () -> Unit,
    onReplan: () -> Unit,
    onCancel: () -> Unit,
) {
    Dialog(onDismissRequest = onCancel) {
        Surface(shape = RoundedCornerShape(24.dp), color = Color.White) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(26.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("자가 진단을 먼저 할까요?", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = ExamInk)
                Text(planName, fontSize = 13.sp, color = ExamMuted)
                Text("현재 이해도를 확인하면 부족한 학습 주제를 고려해 남은 일정을 다시 배정할 수 있어요.",
                    fontSize = 13.sp, lineHeight = 21.sp, color = ExamMuted)
                PrimaryButton("자가 진단하기", onDiagnose, enabled = diagnosisReason == null, intent = ButtonIntent.Preview)
                diagnosisReason?.let { Text(it, fontSize = 12.sp, lineHeight = 18.sp, color = ExamMuted) }
                PrimaryButton("바로 재배정하기", onReplan, enabled = replanReason == null, intent = ButtonIntent.Preview)
                replanReason?.let { Text(it, fontSize = 12.sp, lineHeight = 18.sp, color = ExamMuted) }
                SecondaryButton("취소", onCancel)
            }
        }
    }
}

/** Confirms what a remaining-study replan will place again before its preview is made. */
@Composable
internal fun RemainingReplanDialog(
    sources: Int, minutes: Long, unreportedPast: Int, busy: Boolean, onCancel: () -> Unit, onConfirm: () -> Unit,
) {
    Dialog(onDismissRequest = { if (!busy) onCancel() }) {
        Surface(shape = RoundedCornerShape(24.dp), color = Color.White) {
            Column(Modifier.padding(26.dp)) {
                Text("남은 진행도로 일정 다시 짜기", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = ExamInk)
                Text("남은 공부가 있는 일정 ${sources}개, 총 ${com.swpp.licenseplanner.domain.PlanGrouping.formatDuration(minutes)}을 " +
                    "지금부터 시험일 전까지의 빈 공부 시간에 다시 배치해요. 다 한 일정은 그대로 두고, 일부 한 일정은 남은 분량만 옮겨요.",
                    Modifier.padding(top = 14.dp), fontSize = 13.sp, lineHeight = 21.sp, color = Color(0xFF666666))
                if (unreportedPast > 0) Text("기록하지 않은 지난 일정 ${unreportedPast}개는 하나도 못 한 것으로 계산해요. " +
                    "먼저 기록하면 더 정확하게 배치할 수 있어요.", Modifier.padding(top = 10.dp).clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFFFFF6E5)).padding(horizontal = 12.dp, vertical = 10.dp),
                    fontSize = 12.sp, lineHeight = 19.sp, color = Color(0xFF8A6100))
                Text("변경 예정은 달력에서 먼저 확인하고, 적용하기를 눌러야 실제 일정이 바뀌어요.", Modifier.padding(top = 10.dp),
                    fontSize = 11.sp, lineHeight = 18.sp, color = Color(0xFF999999))
                Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FlatButton("취소", Modifier.weight(1f), Color(0xFFEEEEF1), ExamInk, enabled = !busy, onClick = onCancel)
                    FlatButton(if (busy) "만드는 중…" else "변경 예정 보기", Modifier.weight(1f), ExamGreen, Color.White, intent = ButtonIntent.Preview,
                        enabled = !busy, busy = busy, onClick = onConfirm)
                }
            }
        }
    }
}

/** A generated plan: previous returns to its summary; confirmation keeps the plan. */
internal class CalendarNewPlanPreview(
    val ordinal: Int,
    val sessions: Int,
    val minutes: Long,
    val first: LocalDate?,
    val exam: LocalDate?,
    val deleting: Boolean,
    val error: String?,
    val onConfirm: () -> Unit,
    val name: String = "계획 $ordinal",
    val certificationName: String,
    val onBack: (() -> Unit)? = null,
    val agentSummary: String? = null,
)

@Composable
internal fun NewPlanSheet(preview: CalendarNewPlanPreview) {
    CalendarPanelSurface(Modifier.fillMaxWidth().testTag("new-plan-sheet"), shape = RoundedCornerShape(topStart = 25.dp, topEnd = 25.dp),
        color = Color.White, shadowElevation = 14.dp) {
        Column(Modifier.calendarPanelNavigationPadding().padding(start = UiMetrics.PageInset, end = UiMetrics.PageInset, top = 18.dp, bottom = UiMetrics.PreviewActionBottomInset)) {
            Text("새 학습 계획 미리보기", fontSize = UiMetrics.PreviewCaption, lineHeight = UiMetrics.PreviewCaptionLine, color = ExamGreen, fontWeight = FontWeight.SemiBold)
            Text("${preview.certificationName} · ${preview.name}", Modifier.padding(top = 4.dp),
                fontSize = UiMetrics.PreviewTitle, lineHeight = UiMetrics.PreviewTitleLine, letterSpacing = (-0.5).sp, fontWeight = FontWeight.SemiBold, color = ExamInk)
            val period = listOfNotNull(preview.first, preview.exam).takeIf { it.size == 2 }
                ?.let { (from, to) -> " · ${from.monthValue}월 ${from.dayOfMonth}일 – 시험일 ${to.monthValue}월 ${to.dayOfMonth}일" }.orEmpty()
            Text("학습 일정 ${preview.sessions}개 · 총 ${com.swpp.licenseplanner.domain.PlanGrouping.formatDuration(preview.minutes)}$period",
                Modifier.padding(top = 8.dp), fontSize = UiMetrics.PreviewBody, lineHeight = UiMetrics.PreviewBodyLine, color = Color(0xFF555555))
            Text("깜빡이는 일정이 새로 만든 계획이에요. 이전 단계로 돌아가 요약을 다시 확인하거나 확정할 수 있어요.",
                Modifier.padding(top = 4.dp), fontSize = UiMetrics.PreviewBody, lineHeight = UiMetrics.PreviewBodyLine, color = Color(0xFF999999))
            if (preview.error != null) Text(preview.error, Modifier.padding(top = 4.dp), fontSize = UiMetrics.PreviewBody, lineHeight = UiMetrics.PreviewBodyLine, color = Color(0xFFC23039))
            Row(Modifier.padding(top = UiMetrics.PreviewActionTopInset), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FlatButton("이전 단계", Modifier.weight(1f), Color(0xFFEEEEF1), ExamInk, enabled = !preview.deleting,
                    minimumHeight = UiMetrics.PreviewActionHeight, labelSize = UiMetrics.PreviewActionLabel, onClick = preview.onBack ?: preview.onConfirm)
                FlatButton("확정", Modifier.weight(1f), ExamGreen, Color.White, enabled = !preview.deleting, minimumHeight = UiMetrics.PreviewActionHeight, labelSize = UiMetrics.PreviewActionLabel, onClick = preview.onConfirm)
            }
        }
    }
}
