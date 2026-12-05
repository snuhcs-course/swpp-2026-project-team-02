package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.components.DialogDismissButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.swpp.licenseplanner.domain.CERTIFICATION_ID
import com.swpp.licenseplanner.domain.CERTIFICATION_NAME
import com.swpp.licenseplanner.domain.CurrentLevel
import com.swpp.licenseplanner.domain.PlanFormState
import com.swpp.licenseplanner.domain.Validation
import com.swpp.licenseplanner.ui.components.AppScreen
import com.swpp.licenseplanner.ui.components.ChoiceCard
import com.swpp.licenseplanner.ui.components.FieldLabel
import com.swpp.licenseplanner.ui.components.Heading
import com.swpp.licenseplanner.ui.components.InfoRow
import com.swpp.licenseplanner.ui.components.InputBox
import com.swpp.licenseplanner.ui.components.Note
import com.swpp.licenseplanner.ui.components.OutlinedCard
import com.swpp.licenseplanner.ui.components.PrimaryButton
import com.swpp.licenseplanner.ui.theme.Ink
import com.swpp.licenseplanner.ui.theme.InkSecondary
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** The only supported certification; continue stays disabled until it is selected. */
@Composable
fun CertificationScreen(
    form: PlanFormState, onSelect: (String) -> Unit, onBack: () -> Unit, onContinue: () -> Unit, onClose: (() -> Unit)? = null,
) {
    val selected = form.certificationId == CERTIFICATION_ID
    CreationFrame(
        stage = CreationStage.Certificate,
        title = "어떤 자격증을 준비하나요?",
        description = "목표 자격증을 하나 선택해주세요.",
        onBack = onBack, onClose = onClose,
        action = CreationAction("다음", enabled = selected, onClick = onContinue,
            error = null, note = null),
    ) {
        CreationChoice(selected = selected, onClick = { onSelect(CERTIFICATION_ID) }, title = CERTIFICATION_NAME,
            overline = "국가기술자격 · 필기", body = "컴퓨터 일반, 스프레드시트 일반 · 객관식 40문항, 40분", symbol = "▤")
        Text("지금은 컴퓨터활용능력 2급 필기만 지원해요. 진단 결과를 바탕으로 학습 순서를 구성해요.",
            Modifier.padding(top = 6.dp), fontSize = 12.sp, lineHeight = 20.sp, color = CreationMuted)
    }
}

/**
 * The prototype's 준비 기간 section: preparation start and written exam date. The chosen period,
 * its dates and, when preparation does not start [today], the days left to the exam are shown
 * once the dates are valid.
 */
@Composable
fun DatesScreen(
    form: PlanFormState,
    today: LocalDate,
    onStartChange: (LocalDate) -> Unit,
    onExamChange: (LocalDate) -> Unit,
    onBack: () -> Unit,
    onContinue: () -> Unit,
    onClose: (() -> Unit)? = null,
) {
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    val days = form.preparationDays
    CreationFrame(
        stage = CreationStage.Schedule,
        title = "언제 시험을 보나요?",
        description = "준비 시작일과 필기 시험일을 정해주세요. 시험 전날까지 학습 일정을 만들어요.",
        onBack = onBack, onClose = onClose,
        action = CreationAction("다음", enabled = days != null, onClick = onContinue, note = null),
    ) {
        CreationSection("준비 기간", "이 앱은 필기 시험 준비만 다뤄요. 실기 준비는 포함하지 않아요.") {
            CreationDateField("준비 시작일", form.preparationStart) { picking = START }
            CreationDateField("필기 시험일", form.examDate) { picking = EXAM }
            val error = form.datesError
            val period = Validation.periodText(form.preparationStart, form.examDate, today)
            Spacer(Modifier.height(14.dp))
            when {
                period != null -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.White)
                    .padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(period.period, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF344E3E))
                    Text(period.range, fontSize = 12.sp, color = Color(0xFF5F6F63))
                    period.untilExam?.let { Text(it, fontSize = 12.sp, color = Color(0xFF5F6F63)) }
                }
                form.examDate != null && error != null -> Text(error, fontSize = 12.sp, color = Color(0xFFC23039))
                else -> Text("필기 시험일을 고르면 준비 기간을 알려 드려요.", fontSize = 11.sp, color = Color(0xFF999999))
            }
        }
        CreationSection("필기 시험 안내") {
            InfoRow("과목", "컴퓨터 일반, 스프레드시트 일반")
            InfoRow("형식", "객관식 40문항, 40분")
            InfoRow("합격 기준", "평균 60점 이상, 과목별 40점 이상")
            InfoRow("시험일", "상시 (CBT), 원하는 회차 접수")
        }
    }
    when (picking) {
        START -> DatePickerSheet(form.preparationStart, onDismiss = { picking = null }) { onStartChange(it); picking = null }
        EXAM -> DatePickerSheet(form.examDate ?: form.preparationStart.plusDays(1), onDismiss = { picking = null }) {
            onExamChange(it); picking = null
        }
    }
}

private const val START = "start"
private const val EXAM = "exam"

/**
 * Frames 2122:2/2122:58: changes only the exam date after a demo shortfall. The draft
 * (epoch day) is committed only by [onConfirm]; back leaves it uncommitted.
 */
@Composable
fun ExamDateEditScreen(form: PlanFormState, onBack: () -> Unit, onConfirm: (LocalDate) -> Unit) {
    var draftDay by rememberSaveable { mutableStateOf(form.examDate?.toEpochDay()) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val draft = draftDay?.let(LocalDate::ofEpochDay)
    val error = Validation.datesError(form.preparationStart, draft)
    CreationFrame(
        stage = CreationStage.Schedule,
        title = "시험 일정 바꾸기",
        description = "모의고사 답안과 공부 시간은 그대로예요. 바꾼 날짜로 계획을 다시 확인해요.",
        onBack = onBack,
        action = CreationAction("변경한 날짜로 계획 확인", enabled = error == null, onClick = { if (draft != null) onConfirm(draft) },
            note = "모의고사를 다시 풀지 않아요"),
    ) {
        CreationSection("필기 시험일") {
            CreationDateField("필기 시험일", draft) { picking = true }
            if (draft != null && error != null) Text(error, Modifier.padding(top = 10.dp), fontSize = 12.sp, color = Color(0xFFC23039))
        }
    }
    if (picking) {
        DatePickerSheet(draft ?: form.preparationStart.plusDays(1), onDismiss = { picking = false }) {
            draftDay = it.toEpochDay()
            picking = false
        }
    }
}

@Composable
private fun DateField(label: String, date: LocalDate?, onClick: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(label)
        InputBox(date?.toString() ?: "날짜 선택", onClick, Modifier.testTag("date-$label"))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DatePickerSheet(initial: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = initial.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
            }) { Text("확인", color = Ink) }
        },
        dismissButton = { DialogDismissButton(onClick = onDismiss) { Text("취소", color = Ink) } },
    ) {
        DatePicker(state = state)
    }
}

/** Three level choices; each carries the fixed self-assessment sentence. */
@Composable
fun LevelScreen(
    form: PlanFormState, onSelect: (CurrentLevel) -> Unit, onBack: () -> Unit, onContinue: () -> Unit, onClose: (() -> Unit)? = null,
) {
    CreationFrame(
        stage = CreationStage.Diagnosis,
        title = "지금 실력을 확인해볼까요?",
        description = "엑셀은 어느 정도 다뤄 봤나요? 고른 설명은 자기 평가 문장으로 계획 요청에 함께 보내요.",
        onBack = onBack, onClose = onClose,
        action = CreationAction("예시 문항 풀기", enabled = form.level != null, onClick = onContinue, note = null),
    ) {
        CreationCertLabel(CERTIFICATION_NAME)
        CurrentLevel.entries.forEachIndexed { index, level ->
            CreationChoice(selected = form.level == level, onClick = { onSelect(level) }, title = level.label,
                body = level.selfAssessment, symbol = "${index + 1}")
        }
    }
}
