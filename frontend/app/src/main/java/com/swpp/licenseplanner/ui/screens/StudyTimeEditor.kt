package com.swpp.licenseplanner.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.swpp.licenseplanner.domain.AvailabilityWindowTarget
import com.swpp.licenseplanner.domain.DayAvailability
import com.swpp.licenseplanner.domain.PlanGrouping
import com.swpp.licenseplanner.domain.StudyAvailability
import com.swpp.licenseplanner.domain.PlanFormState
import com.swpp.licenseplanner.domain.WeekWindows
import com.swpp.licenseplanner.domain.Weekday
import com.swpp.licenseplanner.domain.WindowSpec
import com.swpp.licenseplanner.domain.paintAvailability
import com.swpp.licenseplanner.domain.toEditorDays
import com.swpp.licenseplanner.domain.toWeekWindows
import com.swpp.licenseplanner.ui.StudyTimeImpact
import java.time.LocalDate

/** What the study-time editor says about the times drawn so far. */
internal fun studyTimeImpactText(impact: StudyTimeImpact): String = when (impact) {
    StudyTimeImpact.Unchanged -> "지금 공부 시간과 같아요."
    is StudyTimeImpact.Invalid -> impact.message
    is StudyTimeImpact.Ready ->
        if (impact.sources.isNotEmpty()) "새 공부 시간에 맞지 않는 일정 ${impact.sources.size}개가 있어요. 확인하면 다시 배치한 변경 예정을 달력에서 먼저 보여드려요."
        else "맞지 않게 되는 일정이 없어요. 확인하면 새 공부 시간을 바로 저장해요."
}

/** Said when future weeks keep their own study times. */
internal fun studyTimeOverrideNotice(overrides: Map<LocalDate, WeekWindows>, today: LocalDate): String? {
    val kept = overrides.keys.count { !it.plusDays(6).isBefore(today) }
    return if (kept == 0) null else "따로 공부 시간을 정한 주 ${kept}개는 그 시간을 그대로 써요. 여기서 바꾸는 시간은 나머지 주에 적용돼요."
}

/**
 * The weekly study-time editor of a saved plan: the plan's current times in the half-hour grid, plus
 * exact-minute editing. [impact] judges the drawn times; only a ready change is passed to [onConfirm].
 */
@Composable
internal fun StudyTimeEditor(
    initial: WeekWindows,
    overrides: Map<LocalDate, WeekWindows>,
    today: LocalDate,
    impact: (WeekWindows) -> StudyTimeImpact,
    busy: Boolean,
    onCancel: () -> Unit,
    onConfirm: (WeekWindows) -> Unit,
) {
    var days by remember { mutableStateOf(initial.toEditorDays()) }
    var exactOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<AvailabilityWindowTarget?>(null) }
    val monday = StudyAvailability.mondayOf(today)
    val gridForm = PlanFormState(preparationStart = today, availability = days)
    val week = days.toWeekWindows()
    val verdict = impact(week)
    val totals = weekTotals(week)

    fun capture(day: Weekday, index: Int?): AvailabilityWindowTarget? {
        val windows = days[day]?.windows().orEmpty()
        return if (index != null && index !in windows.indices) null else AvailabilityWindowTarget(day, null, windows, index, null)
    }

    Dialog(onDismissRequest = { if (!busy) onCancel() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().statusBarsPadding(), color = Color.White) {
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)) {
                Text("공부 시간 바꾸기", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF202124))
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Text("매주 반복되는 공부 시간을 바꿔요. 새 시간에 맞지 않는 앞으로의 일정만 다시 배치하고, 끝낸 일정과 지난 일정은 그대로 둬요. " +
                        "늘어난 시간은 채우지 않아요. 전체를 다시 짜려면 ‘남은 진행도로 일정 다시 짜기’를 쓰세요.",
                        Modifier.padding(top = 8.dp), fontSize = 12.sp, lineHeight = 19.sp, color = Color(0xFF666666))
                    studyTimeOverrideNotice(overrides, today)?.let {
                        Text(it, Modifier.padding(top = 10.dp).testTag("study-time-override-notice").clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFFFFF6E5)).padding(horizontal = 12.dp, vertical = 10.dp),
                            fontSize = 12.sp, lineHeight = 19.sp, color = Color(0xFF8A6100))
                    }
                    StudyTimeGrid(gridForm, monday, enabled = !busy,
                        onPaint = { brush, cells, paint ->
                            days = paintAvailability(gridForm, monday, brush, cells, paint).availability
                        },
                        onRestore = { days = it.base }, showDates = false)
                    if (totals.days > 0) Text("주 ${totals.days}일 · ${PlanGrouping.formatDuration(totals.minutes.toLong())}",
                        Modifier.padding(top = 10.dp).testTag("study-time-total"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF4F775A))
                    Text(if (exactOpen) "분 단위 편집 닫기" else "분 단위로 직접 입력하기", Modifier.padding(top = 10.dp)
                        .clip(RoundedCornerShape(6.dp)).clickable { exactOpen = !exactOpen }.padding(vertical = 4.dp),
                        fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF4E875F))
                    if (exactOpen) Column {
                        for (day in Weekday.entries) {
                            DayRow(day, days[day] ?: DayAvailability(), enabled = !busy,
                                onEdit = { index -> editing = capture(day, index) },
                                onRemove = { index ->
                                    days = days + (day to (days[day]?.removeWindow(index) ?: days.getValue(day)))
                                })
                        }
                    }
                    Text(studyTimeImpactText(verdict), Modifier.padding(top = 12.dp).testTag("study-time-impact"), fontSize = 12.sp,
                        lineHeight = 19.sp, color = if (verdict is StudyTimeImpact.Invalid) Color(0xFFC23039) else Color(0xFF888888))
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FlatButton("취소", Modifier.weight(1f), Color(0xFFEEEEF1), Color(0xFF202124), enabled = !busy, onClick = onCancel)
                    FlatButton(if (busy) "확인하는 중…" else "확인", Modifier.weight(1f), Color(0xFF2B8A57), Color.White,
                        enabled = !busy, busy = busy) {
                        when (verdict) {
                            StudyTimeImpact.Unchanged -> onCancel()
                            is StudyTimeImpact.Invalid -> Unit
                            is StudyTimeImpact.Ready -> onConfirm(week)
                        }
                    }
                }
            }
        }
    }

    editing?.let { target ->
        key(target) {
            StudyWindowDialog(target, onDismiss = { editing = null }, onConfirm = { start, minutes, chosen ->
                val window = WindowSpec(start, minutes)
                val overlapping = if (target.index != null) emptyList() else
                    StudyAvailability(week).additionConflicts(window, chosen + target.day).toList()
                if (overlapping.isEmpty()) {
                    val index = target.index
                    days = if (index != null) {
                        days + (target.day to (days[target.day]?.replaceWindow(index, window) ?: days.getValue(target.day)))
                    } else days + (chosen + target.day).associateWith { (days[it] ?: DayAvailability()).appendWindow(window) }
                    editing = null
                }
                overlapping
            })
        }
    }
}
