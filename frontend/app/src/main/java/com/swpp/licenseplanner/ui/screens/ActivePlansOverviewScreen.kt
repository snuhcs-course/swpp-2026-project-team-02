package com.swpp.licenseplanner.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swpp.licenseplanner.domain.PlanStats
import com.swpp.licenseplanner.domain.PlanStudyEntry
import com.swpp.licenseplanner.domain.SessionPlan
import java.time.LocalDate

internal const val NO_SHOWN_PLANS = "달력에 표시 중인 계획이 없어요."

/** The plans a calendar switch leaves visible. */
internal fun shownPlans(plans: List<SessionPlan>, hidden: Set<Int>): List<SessionPlan> = plans.filter { it.ordinal !in hidden }

/** The sessions of every shown plan in time order, narrowed to one state when [filter] is set. */
internal fun overviewRows(entries: List<PlanStudyEntry>, filter: StudyState?): List<PlanStudyEntry> =
    entries.filter { filter == null || StudyState.of(it.study) == filter }
        .sortedWith(compareBy({ it.study.session.start }, { it.planOrdinal }, { it.study.session.scheduleId }))

/** Shows a listed session's week on the calendar, outlined, with a button back to [returnRoute]. */
internal fun locateOverviewEntry(calendar: CalendarHomeState, entry: PlanStudyEntry, returnRoute: String) {
    calendar.locateFromPlan(entry.planOrdinal, entry.study.session.scheduleId, entry.study.session.start.toLocalDate(),
        listOf(returnRoute))
}

/** The combined progress, status counts and time-ordered session list of the plans shown on the calendar. */
@Composable
internal fun ActivePlansOverviewScreen(
    plans: List<SessionPlan>,
    today: LocalDate,
    filter: StudyState?,
    expanded: Boolean,
    onFilter: (StudyState?) -> Unit,
    onToggle: () -> Unit,
    onLocate: (PlanStudyEntry) -> Unit,
    onBack: () -> Unit,
) {
    DetailPage("전체 학습 현황", onBack, helpTopic = ContextHelpTopic.PLAN_PROGRESS) {
        if (plans.isEmpty()) {
            Text(NO_SHOWN_PLANS, Modifier.padding(top = 24.dp, start = 8.dp).testTag("overview-empty"), fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold)
            Text("서랍에서 계획을 표시하면 학습 현황을 합산해서 보여줘요.", Modifier.padding(top = 8.dp, start = 8.dp),
                fontSize = 12.sp, lineHeight = 20.sp, color = NoteGray)
            return@DetailPage
        }
        val combined = remember(plans, today) { PlanStats.combined(plans, today) }
        val progress = combined.progress
        val rows = remember(combined, filter) { overviewRows(combined.entries, filter) }
        Text("${plans.size}개 계획의 학습 일정을 합산했어요.", Modifier.padding(start = 8.dp, bottom = 14.dp), fontSize = 12.sp,
            color = NoteGray)
        DetailCard {
            ProgressComparison(progress, "전체 학습 진행률")
            StatRow("배정 시간", planTimeLabel(progress.minutes.toDouble()))
            StatRow("학습 반영 시간", planTimeLabel(progress.completedMinutes))
            StatRow("완료 일정", "${progress.done} / ${progress.studies.size}개")
        }
        Spacer(Modifier.height(18.dp))
        StatusCard("전체 일정 상태별 개수", progress, filter) { state ->
            onFilter(if (state == null || state == filter) null else state)
            if (!expanded) onToggle()
        }
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 25.dp, bottom = 12.dp).clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onToggle).padding(vertical = 4.dp)
            .semantics(mergeDescendants = true) { heading(); stateDescription = if (expanded) "펼쳐짐" else "접힘" },
            verticalAlignment = Alignment.CenterVertically) {
            Text(filter?.let { "${it.label} 일정" } ?: "전체 학습 일정", fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold)
            Text("${rows.size}개" + if (filter != null) " / 전체 ${combined.entries.size}개" else "",
                Modifier.padding(start = 5.dp).weight(1f), fontSize = 12.sp, color = Color(0xFF888888))
            Text(if (expanded) "⌃" else "⌄", fontSize = 18.sp, color = Color(0xFF777777))
        }
        Column(Modifier.animateContentSize()) {
            if (expanded) {
                Text(if (filter != null) "선택한 상태를 다시 누르면 전체 일정을 보여줘요. 일정을 누르면 해당 주 보기로 이동해요."
                    else "상태별 개수를 누르면 상태별 일정을 볼 수 있어요. 일정을 누르면 해당 주 보기로 이동해요.",
                    Modifier.padding(start = 8.dp, end = 8.dp, bottom = 14.dp), fontSize = 11.sp, lineHeight = 20.sp, color = NoteGray)
                DetailCard(vertical = 2.dp) {
                    if (rows.isEmpty()) Text(if (filter != null) "해당 상태의 일정이 없어요." else "배정된 학습 일정이 없어요.",
                        Modifier.padding(vertical = 15.dp), fontSize = 13.sp, color = NoteGray)
                    rows.forEachIndexed { index, entry ->
                        if (index > 0) HorizontalDivider(color = Color(0xFFEEEEEE))
                        ScheduleRow(entry.study, dot = false, planName = entry.planName) { onLocate(entry) }
                    }
                }
            }
        }
    }
}
