package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.theme.ButtonIntent
import com.swpp.licenseplanner.ui.theme.UiButtonColors
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.domain.PlanGrouping
import com.swpp.licenseplanner.ui.components.*

internal data class AllocationChange(val topic: String, val before: Long, val after: Long) {
    val delta: Long get() = after - before
}

internal fun allocationChanges(before: List<ScheduleRow>, after: List<ScheduleRow>): List<AllocationChange> {
    val old = PlanGrouping.topicTotals(before).associate { it.topic to it.minutes }
    val next = PlanGrouping.topicTotals(after).associate { it.topic to it.minutes }
    return (old.keys + next.keys).map { AllocationChange(it, old[it] ?: 0, next[it] ?: 0) }
}

@Composable
internal fun AllocationComparisonScreen(name: String, changes: List<AllocationChange>, onBack: () -> Unit,
                                        onPreview: () -> Unit, agentSummary: String? = null) {
    BackHandler(onBack = onBack)
    val beforeColor = Color(0xFF9CA4AE)
    val afterColor = Color(0xFF518967)
    val maximum = changes.maxOfOrNull { maxOf(it.before, it.after) }?.coerceAtLeast(1) ?: 1L
    AppScreen("주제별 배정 시간 비교", trailing = { ContextHelpButton(ContextHelpTopic.ALLOCATION) }, onNav = onBack, aboveAction = { AgentCommentButton(agentSummary) }, footer = {
        PrimaryButton("달력에서 변경 예정 일정 보기", onPreview, intent = ButtonIntent.Preview)
        Note("마지막 적용 전까지 실제 일정은 바뀌지 않아요.")
    }) {
        Heading(name)
        Text("배정 시간이 이렇게 달라져요", fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
        Note("기존 일정과 변경 예정 일정을 주제별로 비교해요. 과거 기록과 유지되는 완료 일정도 합계에 포함돼요.")
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Text("● 변경 전", color = beforeColor, fontSize = 12.sp)
            Text("● 변경 후", color = afterColor, fontSize = 12.sp)
        }
        for (change in changes) OutlinedCard {
            Text(change.topic, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            for ((label, minutes, color) in listOf(Triple("변경 전", change.before, beforeColor), Triple("변경 후", change.after, afterColor))) {
                Row(Modifier.fillMaxWidth().semantics {
                    contentDescription = "${change.topic}, $label ${PlanGrouping.formatDuration(minutes)}"
                }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(label, fontSize = 11.sp, color = Color(0xFF777777))
                    Canvas(Modifier.weight(1f).height(10.dp)) {
                        drawRoundRect(Color(0xFFEEF0F2), cornerRadius = CornerRadius(size.height / 2))
                        if (minutes > 0) drawRoundRect(color, size = Size(size.width * minutes / maximum, size.height),
                            cornerRadius = CornerRadius(size.height / 2))
                    }
                    Text(PlanGrouping.formatDuration(minutes), Modifier.width(94.dp), fontSize = 12.sp)
                }
            }
            Text(when {
                change.delta > 0 -> "+${PlanGrouping.formatDuration(change.delta)}"
                change.delta < 0 -> "−${PlanGrouping.formatDuration(-change.delta)}"
                else -> "변화 없음"
            }, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = when {
                change.delta > 0 -> afterColor
                change.delta < 0 -> Color(0xFFC44F5B)
                else -> Color(0xFF888888)
            })
        }
        Text("전체 배정 시간 ${PlanGrouping.formatDuration(changes.sumOf { it.before })} → ${PlanGrouping.formatDuration(changes.sumOf { it.after })}",
            fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Note("다음 화면에서 변경 예정 일정을 주 보기로 확인할 수 있어요.")
    }
}
