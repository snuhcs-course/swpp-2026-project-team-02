package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.components.DialogDismissButton
import com.swpp.licenseplanner.ui.theme.ButtonIntent
import com.swpp.licenseplanner.ui.theme.UiButtonColors
import androidx.compose.foundation.background
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swpp.licenseplanner.domain.Certifications
import com.swpp.licenseplanner.domain.PlanGrouping
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.WireDateTime
import com.swpp.licenseplanner.domain.PlanStats
import java.time.LocalDate
import com.swpp.licenseplanner.ui.theme.UiMetrics

/** Read-only generation result, before the learner opens the existing calendar preview. */
@Composable
internal fun GeneratedPlanSummaryScreen(plan: SessionPlan, onBack: () -> Unit, onPreview: () -> Unit,
    scrollState: ScrollState = rememberScrollState(), today: LocalDate = LocalDate.now(),
    onTopic: (String) -> Unit = {}, onTopicDetails: (() -> Unit)? = null,
    onDeleteForEdit: (() -> Unit)? = null, deleting: Boolean = false, returnError: String? = null,
    returnBlockReason: String? = null) {
    var confirmReturn by rememberSaveable(plan.ordinal) { mutableStateOf(false) }
    val requestBack = {
        if (!deleting) {
            if (onDeleteForEdit == null) onBack() else confirmReturn = true
        }
    }
    BackHandler(enabled = onDeleteForEdit != null) { requestBack() }
    val studies = remember(plan.current) { PlanGrouping.sessions(plan.current.schedules).filterNot { it.isExternal } }
    val topics = remember(plan.current) { PlanGrouping.topicTotals(plan.current.schedules) }
    val minutes = studies.sumOf { it.durationMinutes }
    val stats = remember(plan, today) { PlanStats.of(plan, today) }
    fun date(wire: String) = WireDateTime.parseOrNull(wire)?.toLocalDate()?.let {
        "%04d.%02d.%02d".format(it.year, it.monthValue, it.dayOfMonth)
    } ?: "—"

    CreationFrame(stage = CreationStage.Schedule, helpTopic = ContextHelpTopic.PLAN_SUMMARY, toolbarTitle = "학습 계획 생성하기",
        stageLabels = listOf("선호 시간 설정", "학습 계획 요약", "일정 미리보기"), stageIndex = 1, title = plan.displayName,
        description = null, onBack = requestBack, scrollState = scrollState,
        aboveAction = { AgentCommentButton(plan.current.commentSummary, enabled = !deleting) }, navigationEnabled = !deleting,
        action = CreationAction("일정 미리보기", intent = ButtonIntent.Preview, enabled = !deleting, onClick = onPreview, secondary = "이전 단계" to requestBack, secondaryEnabled = !deleting,
            note = null)) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SummaryCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CertificateIcon()
                    Text(Certifications.nameFor(plan.original.certificationId), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = CreationInk)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    SummaryValue("준비 시작", date(plan.original.preparationStart), Modifier.weight(1f))
                    SummaryValue("시험일", date(plan.original.examDate), Modifier.weight(1f))
                }
            }
            SummaryCard {
                Text("총 학습 시간", fontSize = 12.sp, color = CreationMuted)
                Text(PlanGrouping.formatDuration(minutes), fontSize = 27.sp, fontWeight = FontWeight.SemiBold, color = CreationGreen)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SummaryValue("학습 일정", "${studies.size}개", Modifier.weight(1f))
                    SummaryValue("학습 주제", "${topics.size}개", Modifier.weight(1f))
                    SummaryValue("학습일", "${studies.map { it.start.toLocalDate() }.distinct().size}일", Modifier.weight(1f))
                }
            }
            AllocationCard(stats.topics, stats.overall.minutes, onTopic, onTopicDetails)
        }
    }
    if (confirmReturn && onDeleteForEdit != null) AlertDialog(
        onDismissRequest = { if (!deleting) confirmReturn = false },
        title = { Text("선호 시간 설정으로 돌아갈까요?") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("만든 계획을 삭제하고 이전 단계로 돌아가요. 자격증·진단 결과·날짜·선호 시간은 그대로 유지돼요.")
            (returnError ?: returnBlockReason)?.let { Text(it, color = Color(0xFFC23039), fontSize = 12.sp) }
        } },
        confirmButton = {
            TextButton(onClick = onDeleteForEdit, enabled = !deleting && returnBlockReason == null) {
                if (deleting) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = CreationGreen)
                Text(if (deleting) "삭제하는 중…" else "삭제하고 돌아가기", Modifier.padding(start = if (deleting) 8.dp else 0.dp))
            }
        },
        dismissButton = { DialogDismissButton(onClick = { confirmReturn = false }, enabled = !deleting) { Text("취소") } },
    )
}

@Composable
private fun SummaryCard(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(UiMetrics.CardRadius)).background(Color.White).padding(UiMetrics.PageInset),
        verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
}

@Composable
private fun SummaryValue(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, fontSize = 11.sp, color = CreationMuted)
        Text(value, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = CreationInk)
    }
}
