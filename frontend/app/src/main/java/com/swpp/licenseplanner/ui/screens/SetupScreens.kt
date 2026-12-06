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
import com.swpp.licenseplanner.domain.Certification
import com.swpp.licenseplanner.domain.Certifications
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

/** Lists the catalog; continue stays disabled until a listed certification is selected. */
@Composable
fun CertificationScreen(
    form: PlanFormState, onSelect: (String) -> Unit, onBack: () -> Unit, onContinue: () -> Unit, onClose: (() -> Unit)? = null,
) {
    val available = Certifications.available(com.swpp.licenseplanner.BuildConfig.DEMO_MODE)
    val anySelected = available.any { it.id == form.certificationId }
    CreationFrame(
        stage = CreationStage.Certificate,
        title = "어떤 자격증을 준비하나요?",
        description = "목표 자격증을 하나 선택해주세요.",
        onBack = onBack, onClose = onClose,
        action = CreationAction("다음", enabled = anySelected, onClick = onContinue,
            error = null, note = null),
    ) {
        available.forEach { entry ->
            CreationChoice(selected = form.certificationId == entry.id, onClick = { onSelect(entry.id) }, title = entry.name,
                overline = entry.cardOverline, body = entry.cardBody, symbol = entry.cardSymbol)
        }
        Text(Certifications.supportNote,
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
    val certification = form.certification()
    val days = form.preparationDays
    CreationFrame(
        stage = CreationStage.Schedule,
        title = "언제 시험을 보나요?",
        description = "준비 시작일과 ${certification.examDateLabel}을 정해주세요. 시험 전날까지 학습 일정을 만들어요.",
        onBack = onBack, onClose = onClose,
        action = CreationAction("다음", enabled = days != null, onClick = onContinue, note = null),
    ) {
        CreationSection("준비 기간", certification.scopeNote) {
            CreationDateField("준비 시작일", form.preparationStart) { picking = START }
            CreationDateField(certification.examDateLabel, form.examDate) { picking = EXAM }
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
                else -> Text("${certification.examDateLabel}을 고르면 준비 기간을 알려 드려요.", fontSize = 11.sp, color = Color(0xFF999999))
            }
        }
        CreationSection(certification.examInfoTitle) {
            certification.examInfo.forEach { (label, value) -> InfoRow(label, value) }
        }
    }
    when (picking) {
        START -> DatePickerSheet(form.preparationStart, onDismiss = { picking = null }) { onStartChange(it); picking = null }
        EXAM -> DatePickerSheet(form.examDate ?: form.preparationStart.plusDays(1), onDismiss = { picking = null }) {
            onExamChange(it); picking = null
        }
    }
}

/** The form's catalog entry; the dates step is only reached after a listed certification is chosen. */
private fun PlanFormState.certification(): Certification = Certifications.byId(certificationId) ?: Certifications.all.first()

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
    val certification = form.certification()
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
        CreationSection(certification.examDateLabel) {
            CreationDateField(certification.examDateLabel, draft) { picking = true }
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
        description = Certifications.byId(form.certificationId)?.levelPrompt.orEmpty(),
        onBack = onBack, onClose = onClose,
        action = CreationAction("예시 문항 풀기", enabled = form.level != null, onClick = onContinue, note = null),
    ) {
        CreationCertLabel(Certifications.nameFor(form.certificationId))
        CurrentLevel.entries.forEachIndexed { index, level ->
            CreationChoice(selected = form.level == level, onClick = { onSelect(level) }, title = level.label,
                body = Certifications.selfAssessment(form.certificationId, level).orEmpty(), symbol = "${index + 1}")
        }
    }
}
