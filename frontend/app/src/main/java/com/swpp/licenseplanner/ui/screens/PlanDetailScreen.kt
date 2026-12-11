package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.theme.UiColors
import com.swpp.licenseplanner.ui.theme.UiMetrics

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swpp.licenseplanner.domain.Certifications
import com.swpp.licenseplanner.domain.PlanGrouping
import com.swpp.licenseplanner.domain.PlanStatistics
import com.swpp.licenseplanner.domain.PlanStudy
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.data.ApiError
import com.swpp.licenseplanner.domain.PlanRecovery
import com.swpp.licenseplanner.ui.AdjustmentSelection
import com.swpp.licenseplanner.ui.AdjustmentState
import com.swpp.licenseplanner.ui.components.AlertCard
import com.swpp.licenseplanner.ui.components.PrimaryButton
import com.swpp.licenseplanner.ui.reloadMessage
import com.swpp.licenseplanner.domain.StudyCheckInStatus
import com.swpp.licenseplanner.domain.StudyProgress
import com.swpp.licenseplanner.domain.TopicProgress
import com.swpp.licenseplanner.domain.WireDateTime
import com.swpp.licenseplanner.ui.theme.CalendarStudyDone
import com.swpp.licenseplanner.ui.theme.CalendarStudyMissed
import com.swpp.licenseplanner.ui.theme.CalendarStudyPartly
import com.swpp.licenseplanner.ui.theme.CalendarStudyUnreported
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlin.math.atan2
import kotlin.math.hypot

/** Actions of the plan detail screen; a null reason means the action is available. */
internal class PlanDetailActions(
    val onBack: () -> Unit,
    val onManage: () -> Unit,
    val onRemainingStudy: () -> Unit,
    val remainingStudyReason: String?,
    val onReassess: () -> Unit,
    val reassessmentReason: String?,
    val onExport: () -> Unit,
    val exportEnabled: Boolean,
    val onTopics: () -> Unit,
    val onTopic: (String) -> Unit,
    val onReassessmentRecord: (Int) -> Unit,
    val onReassessmentHistory: () -> Unit,
    val onLocate: (PlanStudy) -> Unit,
    /** Opens the exam-date dialog; null where the exam cannot be changed. */
    val onEditExam: (() -> Unit)? = null,
    /** Opens the study-time editor; null where the times cannot be changed. */
    val onEditStudyTimes: (() -> Unit)? = null,
    val studyTimeReason: String? = null,
    val onRename: (() -> Unit)? = null,
    val onDelete: (() -> Unit)? = null,
    val onRegenerate: (() -> Unit)? = null,
    val regenerationReason: String? = null,
    /** Copies the saved inputs to make another plan while retaining this plan and its records. */
    val onEditInputs: (() -> Unit)? = null,
    val inputEditReason: String? = null,
    /** Set only while a live plan must be read back from the server before it can be edited. */
    val reload: PlanReload? = null,
    val onReload: () -> Unit = {},
    val onStatuses: (StudyState?) -> Unit = {},
)

/** Where reading back a live plan stands; shown beside a plan whose edit actions wait for it. */
internal sealed interface PlanReload {
    data object Idle : PlanReload
    data object Reloading : PlanReload
    data class Failed(val error: ApiError) : PlanReload
}

/** The reload a plan's views offer: only a live plan awaiting reload has one; [adjustment] carries its progress. */
internal fun planReload(plan: SessionPlan, adjustment: AdjustmentSelection): PlanReload? {
    if (plan.isDemo || plan.recovery != PlanRecovery.ReloadRequired) return null
    if (adjustment.planOrdinal != plan.ordinal) return PlanReload.Idle
    return when (val state = adjustment.state) {
        AdjustmentState.Reloading -> PlanReload.Reloading
        is AdjustmentState.ReloadFailure -> PlanReload.Failed(state.error)
        else -> PlanReload.Idle
    }
}

internal val DetailBackground = UiColors.Background
internal val DetailGreen = Color(0xFF2B8A57)
private val ReferenceBlue = Color(0xFF516D94)
internal val NoteGray = Color(0xFF999999)
internal val TopicColors = listOf(
    Color(0xFF559C6D), Color(0xFF668DB7), Color(0xFFB7985B), Color(0xFF987DB3), Color(0xFFC17F7F), Color(0xFF77A6A4),
)

/** The prototype's study states, with unreported sessions as their own state. */
internal enum class StudyState(val status: StudyCheckInStatus?, val label: String) {
    Done(StudyCheckInStatus.Done, "다 했어요"),
    Partly(StudyCheckInStatus.Partly, "일부 했어요"),
    Missed(StudyCheckInStatus.Missed, "못 했어요"),
    Unknown(null, "미확인");

    val color: Color get() = when (this) {
        Done -> CalendarStudyDone
        Partly -> CalendarStudyPartly
        Missed -> CalendarStudyMissed
        Unknown -> CalendarStudyUnreported
    }

    companion object {
        fun of(study: PlanStudy): StudyState = entries.first { it.status == study.status }
    }
}

internal fun planTimeLabel(minutes: Double): String = PlanGrouping.formatDuration(minutes.roundToInt().toLong())

@Composable
internal fun PlanDetailScreen(plan: SessionPlan, stats: PlanStatistics, today: LocalDate, actions: PlanDetailActions) {
    BackHandler(onBack = actions.onBack)
    var expanded by rememberSaveable(plan.ordinal) { mutableStateOf(false) }
    val overall = stats.overall
    DetailPage("학습 계획 상세", actions.onBack, helpTopic = ContextHelpTopic.PLAN_PROGRESS, trailing = {
        actions.onRename?.let { ToolbarIcon(CalendarIcon.Edit, "계획 이름 변경", onClick = it) }
        actions.onDelete?.let { ToolbarIcon(CalendarIcon.Trash, "계획 삭제", onClick = it) }
    }) {
        PlanHeading(plan, "${plan.displayName}", tag = "${overall.studies.size}개 학습 일정")
        actions.reload?.let { reload ->
            PlanReloadCard(reload, actions.onReload)
            Spacer(Modifier.height(18.dp))
        }
        KeyDates(plan, overall, today, actions.onEditExam)
        ReassessmentScoreChart(plan.reassessments, plan.isDemo, actions.onReassessmentRecord, actions.onReassessmentHistory)
        SectionHeading("계획 관리")
        Card {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                actions.onEditStudyTimes?.let { edit ->
                    OutlineAction("공부 시간 바꾸기", actions.studyTimeReason == null, edit)
                    actions.studyTimeReason?.let { reason ->
                        Text(reason, fontSize = UiMetrics.Caption, lineHeight = 18.sp, color = NoteGray)
                    }
                }
                ReplanButton(overall.behind, actions.remainingStudyReason == null, actions.onRemainingStudy)
                OutlineAction("자가 진단", actions.reassessmentReason == null, actions.onReassess)
                OutlineAction("캘린더로 내보내기", actions.exportEnabled, actions.onExport, icon = CalendarIcon.Calendar)
                actions.onRegenerate?.let { regenerate ->
                    OutlineAction("이 계획 다시 만들기", actions.regenerationReason == null, regenerate)
                    actions.regenerationReason?.let { reason ->
                        Text(reason, fontSize = UiMetrics.Caption, lineHeight = 18.sp, color = NoteGray)
                    }
                }
                actions.onEditInputs?.let { edit ->
                    OutlineAction("입력 바꿔 새 계획 만들기", actions.inputEditReason == null, edit)
                    actions.inputEditReason?.let { Text(it, fontSize = UiMetrics.Caption, lineHeight = 18.sp, color = NoteGray) }
                }
            }
        }
        Spacer(Modifier.height(22.dp))
        Card {
            ProgressComparison(overall, "전체 학습 진행률")
            Spacer(Modifier.height(6.dp))
            StatRow("배정 시간", planTimeLabel(overall.minutes.toDouble()))
            StatRow("학습 반영 시간", planTimeLabel(overall.completedMinutes))
            StatRow("완료 일정", "${overall.done} / ${overall.studies.size}개")
        }
        Spacer(Modifier.height(18.dp))
        StatusCard("전체 일정 상태별 개수", overall, null,
            onDetails = { actions.onStatuses(null) }, onFilter = actions.onStatuses)
        Spacer(Modifier.height(18.dp))
        AllocationCard(stats.topics, overall.minutes, actions.onTopic, onDetails = actions.onTopics)
        ScheduleSection(overall.studies, null, expanded, onToggle = { expanded = !expanded }, onLocate = actions.onLocate)

    }
}

@Composable
internal fun PlanStatusesScreen(plan: SessionPlan, progress: StudyProgress, initialFilter: StudyState?,
    onBack: () -> Unit, onLocate: (PlanStudy, StudyState?) -> Unit) {
    BackHandler(onBack = onBack)
    var filter by rememberSaveable(plan.ordinal) { mutableStateOf(initialFilter) }
    var expanded by rememberSaveable(plan.ordinal) { mutableStateOf(true) }
    DetailPage("전체 일정 상태별 개수", onBack, helpTopic = ContextHelpTopic.PLAN_PROGRESS) {
        PlanHeading(plan, null, overline = plan.displayName)
        StatusCard("전체 일정 상태별 개수", progress, filter) { state ->
            filter = if (state == null || state == filter) null else state
            expanded = true
        }
        ScheduleSection(progress.studies, filter, expanded, onToggle = { expanded = !expanded }, onLocate = { onLocate(it, filter) },
            note = "상태를 누르면 해당 일정만 보여줘요. 다시 누르면 전체 일정이 보여요.")
    }
}

/** Tells that the shown plan may be out of date and offers to read the saved plan back. */
@Composable
private fun PlanReloadCard(reload: PlanReload, onReload: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AlertCard("최신 계획을 확인해 주세요",
            (reload as? PlanReload.Failed)?.error?.reloadMessage()
                ?: "마지막 조정 결과를 확인하지 못해 화면의 일정이 이전 계획일 수 있어요. 최신 계획을 불러오면 다시 조정할 수 있어요.", filled = true)
        (reload as? PlanReload.Failed)?.let { ErrorDetailsLink(it.error) }
        PrimaryButton(if (reload == PlanReload.Reloading) "불러오는 중…" else "다시 불러오기", onReload,
            enabled = reload != PlanReload.Reloading)
    }
}

@Composable
internal fun PlanTopicsScreen(plan: SessionPlan, stats: PlanStatistics, onBack: () -> Unit, onTopic: (String) -> Unit) {
    BackHandler(onBack = onBack)
    DetailPage("학습 주제별 시간 배정", onBack, helpTopic = ContextHelpTopic.PLAN_PROGRESS) {
        PlanHeading(plan, null, overline = "${plan.displayName}")
        AllocationCard(stats.topics, stats.overall.minutes, onTopic, onDetails = null)
        SectionHeading("학습 주제별 현황")
        Note("일정 길이에 기록한 학습 진행률을 반영해 계산해요. 미확인 일정은 0%로 계산합니다.")
        if (stats.topics.isEmpty()) EmptyNote("아직 배정된 학습 일정이 없어요.")
        stats.topics.forEach { topic -> TopicCard(topic) { onTopic(topic.name) }; Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
internal fun PlanTopicScreen(plan: SessionPlan, topic: TopicProgress, onBack: () -> Unit, onLocate: (PlanStudy) -> Unit) {
    BackHandler(onBack = onBack)
    var filter by rememberSaveable(plan.ordinal, topic.name) { mutableStateOf<StudyState?>(null) }
    val progress = topic.progress
    DetailPage("학습 주제 상세", onBack, helpTopic = ContextHelpTopic.PLAN_PROGRESS) {
        PlanHeading(plan, topic.name, overline = "${plan.displayName}")
        Card { ProgressComparison(progress, "학습 주제 진행률") }
        Spacer(Modifier.height(18.dp))
        StatusCard("일정 상태별 개수", progress, filter) { state -> filter = if (state == null || state == filter) null else state }
        val shown = progress.studies.filter { filter == null || StudyState.of(it) == filter }
        Row(Modifier.padding(start = 8.dp, end = 8.dp, top = 25.dp, bottom = 12.dp).semantics(mergeDescendants = true) { heading() },
            verticalAlignment = Alignment.Bottom) {
            Text(filter?.let { "${it.label} 일정" } ?: "배정된 일정", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text("${shown.size}개" + if (filter != null) " / 전체 ${progress.studies.size}개" else "",
                Modifier.padding(start = 5.dp, bottom = 2.dp), fontSize = 12.sp, color = Color(0xFF888888))
        }
        Note((if (filter != null) "선택한 상태를 다시 누르면 전체 일정을 보여줘요. " else "범례를 누르면 상태별로 볼 수 있어요. ") +
            "일정을 누르면 해당 주의 달력으로 이동해 잠시 강조해요.")
        Card(vertical = 5.dp) {
            if (shown.isEmpty()) EmptyNote(if (filter != null) "해당 상태의 일정이 없어요." else "배정된 일정이 없어요.")
            shown.forEachIndexed { index, study ->
                if (index > 0) HorizontalDivider(color = Color(0xFFEEEEEE))
                ScheduleRow(study, dot = true) { onLocate(study) }
            }
        }
    }
}

@Composable
internal fun DetailPage(
    title: String, onBack: () -> Unit, trailing: @Composable () -> Unit = {},
    helpTopic: ContextHelpTopic? = null, content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().background(DetailBackground).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().height(UiMetrics.ToolbarHeight).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(UiMetrics.IconTarget).clip(CircleShape).clickable(role = Role.Button, onClick = onBack)
                .semantics { contentDescription = "뒤로 가기" }, contentAlignment = Alignment.Center) {
                CalendarIconGlyph(CalendarIcon.Back)
            }
            Text(title, Modifier.padding(start = 7.dp).weight(1f).semantics { heading() }, fontSize = UiMetrics.ToolbarTitle, fontWeight = FontWeight.Medium)
            helpTopic?.let { ContextHelpButton(it) }
            trailing()
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = UiMetrics.PageInset, vertical = 14.dp)
            .padding(bottom = 25.dp), content = content)
    }
}

@Composable
private fun PlanHeading(plan: SessionPlan, title: String?, overline: String? = null, tag: String? = null) {
    Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 3.dp, bottom = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(Modifier.size(31.dp, 33.dp).clip(RoundedCornerShape(8.dp)).background(Color.White),
                contentAlignment = Alignment.Center) { CertificateIcon() }
            Text(Certifications.nameFor(plan.original.certificationId), fontSize = 12.sp, color = Color(0xFF7C8580))
        }
        Spacer(Modifier.height(12.dp))
        if (overline != null) Text(overline, Modifier.padding(bottom = 8.dp), fontSize = 12.sp, color = Color(0xFF777777))
        if (title != null) Text(title, Modifier.padding(bottom = 9.dp).semantics { heading() }, fontSize = 30.sp,
            fontWeight = FontWeight.SemiBold, letterSpacing = (-1).sp, lineHeight = 36.sp)
        if (tag != null) Text(tag, fontSize = 12.sp, color = Color(0xFF777777))
    }
}

@Composable
private fun KeyDates(plan: SessionPlan, overall: StudyProgress, today: LocalDate, onEditExam: (() -> Unit)?) {
    val first = WireDateTime.parseOrNull(plan.original.preparationStart)?.toLocalDate()
        ?: overall.studies.minOfOrNull { it.session.start.toLocalDate() }
    val exam = WireDateTime.parseOrNull(plan.original.examDate)?.toLocalDate()
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.White)
        .border(1.dp, Color(0xFFDDE8E0), RoundedCornerShape(20.dp)).padding(horizontal = 18.dp, vertical = 19.dp)
        .semantics { contentDescription = "학습 준비 기간" }) {
        DateColumn(Modifier.weight(1f), "준비 시작", first, null)
        Box(Modifier.padding(horizontal = 16.dp).width(1.dp).height(58.dp).background(Color(0xFFDCE6DF)))
        DateColumn(Modifier.weight(1f), "시험일", exam, exam?.let { examBadge(it, today) }, onEditExam)
    }
}

private fun examBadge(exam: LocalDate, today: LocalDate): String {
    val days = java.time.temporal.ChronoUnit.DAYS.between(today, exam)
    return when { days == 0L -> "D-Day"; days > 0 -> "D-$days"; else -> "D+${-days}" }
}

@Composable
private fun DateColumn(modifier: Modifier, label: String, date: LocalDate?, badge: String?, onEdit: (() -> Unit)? = null) {
    Column(modifier) {
        Row(Modifier.height(24.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 12.sp, color = Color(0xFF728176))
            if (badge != null) Text(badge, Modifier.padding(start = 6.dp).clip(RoundedCornerShape(6.dp))
                .background(Color.White).padding(horizontal = 6.dp, vertical = 2.dp),
                fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF427651))
            Spacer(Modifier.weight(1f))
            if (onEdit != null) Text("수정", Modifier.clip(RoundedCornerShape(6.dp)).background(Color.White)
                .border(1.dp, Color(0xFFC2D7C8), RoundedCornerShape(6.dp))
                .clickable(role = Role.Button, onClick = onEdit).padding(horizontal = 7.dp, vertical = 3.dp)
                .semantics { contentDescription = "시험일 수정" }, fontSize = 10.sp, color = Color(0xFF48805A))
        }
        Spacer(Modifier.height(8.dp))
        Text(date?.let { "%d.%02d.%02d".format(it.year, it.monthValue, it.dayOfMonth) } ?: "미설정",
            Modifier.semantics { if (date != null) contentDescription = "$label ${calendarLongDate(date)}" },
            fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp, color = Color(0xFF344E3E),
            maxLines = 1, softWrap = false)
    }
}

/** Red and pulsing-free but bordered while the plan is behind, as in the prototype. */
@Composable
private fun ReplanButton(behind: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val (bg, fg, border) = when {
        !enabled -> Triple(Color(0xFFF1F1F3), Color(0xFFAAAAAA), UiColors.DisabledSurface)
        behind -> Triple(UiColors.Error, Color.White, UiColors.Error)
        else -> Triple(Color.White, UiColors.Action, UiColors.Action)
    }
    Row(Modifier.fillMaxWidth().heightIn(min = UiMetrics.ButtonHeight).clip(shape).background(bg).border(if (behind && enabled) 2.dp else 1.dp, border, shape)
        .semantics(mergeDescendants = true) { if (behind) stateDescription = "예상보다 뒤처짐" }
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(vertical = 13.dp, horizontal = 10.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (behind && enabled) { CalendarIconGlyph(CalendarIcon.Clock, fg, 19.dp); Spacer(Modifier.width(8.dp)) }
        Text("남은 진행도로 일정 다시 짜기", fontSize = 14.sp, fontWeight = if (behind) FontWeight.Bold else FontWeight.SemiBold, color = fg)
    }
}

@Composable
private fun OutlineAction(label: String, enabled: Boolean, onClick: () -> Unit, icon: CalendarIcon? = null) {
    val shape = RoundedCornerShape(UiMetrics.ControlRadius)
    val fg = if (enabled) UiColors.Action else UiColors.DisabledInk
    Row(Modifier.fillMaxWidth().heightIn(min = UiMetrics.ButtonHeight).clip(shape).background(if (enabled) Color.White else Color(0xFFF1F1F3))
        .border(1.dp, UiColors.Border, shape).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .padding(vertical = 13.dp, horizontal = 10.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { CalendarIconGlyph(icon, fg, 18.dp); Spacer(Modifier.width(8.dp)) }
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = fg)
    }
}

/** The prototype's white 20-radius card. */
@Composable
internal fun DetailCard(vertical: Dp = 17.dp, content: @Composable ColumnScope.() -> Unit) = Card(vertical, content)

@Composable
private fun Card(vertical: Dp = 17.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(UiMetrics.CardRadius)).background(Color.White)
        .padding(horizontal = UiMetrics.CardInset, vertical = vertical), content = content)
}

/** Progress with the expected-progress reference line and the lead/lag message. */
@Composable
internal fun ProgressComparison(progress: StudyProgress, label: String, compact: Boolean = false) {
    if (!compact) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 13.sp, color = Color(0xFF666666))
        Text("${progress.progress}%", fontSize = 28.sp, fontWeight = FontWeight.SemiBold, color = DetailGreen)
    }
    ProgressTrack(progress, label, Modifier.padding(top = if (compact) 4.dp else 16.dp, bottom = 14.dp))
    val gap = progress.expectedProgress - progress.progress
    val (message, color) = when {
        gap > 0 -> "예상보다 ${gap}%p 뒤처져 있어요." to Color(0xFFC33D4B)
        gap < 0 -> "예상보다 ${-gap}%p 앞서 있어요." to DetailGreen
        else -> "계획대로 진행하고 있어요." to Color(0xFF85888D)
    }
    Text(message, Modifier.padding(bottom = if (compact) 6.dp else 10.dp), fontSize = if (compact) 11.sp else 12.sp,
        fontWeight = FontWeight.SemiBold, color = color)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(2.dp, 10.dp).background(ReferenceBlue))
        Text("예상 학습 진행률", Modifier.padding(start = 6.dp), fontSize = 11.sp, color = Color(0xFF718198))
        Text("${progress.expectedProgress}%", Modifier.padding(start = 7.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold,
            color = ReferenceBlue)
    }
    if (!compact) Text("오늘까지 배정된 학습 시간 ÷ 전체 배정 시간 기준이에요.", Modifier.padding(top = 8.dp, bottom = 12.dp),
        fontSize = 10.sp, color = NoteGray)
}

@Composable
internal fun ProgressTrack(progress: StudyProgress, label: String, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(20.dp).semantics {
        contentDescription = "$label ${progress.progress}퍼센트, 예상 학습 진행률 ${progress.expectedProgress}퍼센트 기준선"
    }) {
        val bar = 8.dp.toPx()
        val top = (size.height - bar) / 2
        val radius = androidx.compose.ui.geometry.CornerRadius(bar / 2)
        drawRoundRect(Color(0xFFE6EBE7), Offset(0f, top), Size(size.width, bar), radius)
        val filled = size.width * progress.progress.coerceIn(0, 100) / 100f
        if (filled > 0f) drawRoundRect(DetailGreen, Offset(0f, top), Size(filled, bar), radius)
        val x = (size.width * progress.expectedProgress.coerceIn(0, 100) / 100f).coerceIn(1.dp.toPx(), size.width - 1.dp.toPx())
        drawRoundRect(Color.White, Offset(x - 2.dp.toPx(), 0f), Size(4.dp.toPx(), size.height))
        drawRoundRect(ReferenceBlue, Offset(x - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height),
            androidx.compose.ui.geometry.CornerRadius(1.dp.toPx()))
        drawRoundRect(ReferenceBlue, Offset(x - 4.dp.toPx(), 0f), Size(8.dp.toPx(), 4.dp.toPx()),
            androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
    }
}

@Composable
internal fun StatRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 13.sp, color = Color(0xFF777777))
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF333333))
    }
}

@Composable
private fun CardHeading(title: String, onDetails: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(title, Modifier.weight(1f).semantics { heading() }, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        if (onDetails != null) Text("자세히 보기", Modifier.clip(RoundedCornerShape(6.dp))
            .clickable(role = Role.Button, onClick = onDetails).padding(horizontal = 4.dp, vertical = 3.dp),
            fontSize = 11.sp, color = Color(0xFF4E875F))
    }
}

/** Hit-tests the same clockwise arcs drawn by StatusCard, starting at twelve o'clock. */
internal fun statusChartStateAt(point: Offset, diameter: Float, counts: Map<StudyState, Int>,
    selected: StudyState? = null): StudyState? {
    val total = counts.values.sum()
    if (diameter <= 0f || total <= 0) return null
    val x = point.x / diameter - .5f
    val y = point.y / diameter - .5f
    val angle = (Math.toDegrees(atan2(y.toDouble(), x.toDouble())) + 450.0) % 360.0
    var end = 0.0
    val state = StudyState.entries.firstOrNull {
        end += (counts[it] ?: 0) * 360.0 / total
        angle < end
    } ?: return null
    val halfRing = 11.0 / 142 * if (state == selected) 1.2 else 1.0
    val radius = hypot(x.toDouble(), y.toDouble())
    return state.takeIf { radius in (54.0 / 142 - halfRing)..(54.0 / 142 + halfRing) }
}

/** The donut's colored arcs and legend filter by state; the center selects all. */
@Composable
internal fun StatusCard(title: String, progress: StudyProgress, filter: StudyState?, onDetails: (() -> Unit)? = null,
    onFilter: (StudyState?) -> Unit) {
    val total = progress.studies.size
    val counts = StudyState.entries.associateWith { state -> progress.studies.count { StudyState.of(it) == state } }
    val select by rememberUpdatedState(onFilter)
    Card {
        CardHeading(title, onDetails)
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(130.dp),
                contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize().pointerInput(counts, filter) {
                    detectTapGestures { point ->
                        statusChartStateAt(point, size.width.toFloat(), counts, filter)?.let { select(it) }
                    }
                }.semantics {
                    contentDescription = "일정 상태별 원 그래프"
                    customActions = StudyState.entries.filter { counts.getValue(it) > 0 }.map { state ->
                        CustomAccessibilityAction("${state.label} ${counts.getValue(state)}개 일정 보기") { select(state); true }
                    }
                }) {
                    val ring = size.width * 22f / 142f
                    val inset = ring / 2 + size.width * 6f / 142f
                    val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                    if (total == 0) {
                        drawCircle(Color(0xFFE8EBE9), arcSize.width / 2, style = Stroke(ring))
                    } else {
                        var start = -90f
                        StudyState.entries.forEach { state ->
                            val count = counts.getValue(state)
                            if (count == 0) return@forEach
                            val sweep = count * 360f / total
                            val muted = filter != null && filter != state
                            drawArc(state.color.copy(alpha = if (muted) 0.28f else 1f), start, sweep, false,
                                Offset(inset, inset), arcSize, style = Stroke(if (filter == state) ring * 1.2f else ring))
                            start += sweep
                        }
                    }
                }
                Column(Modifier.size(78.dp).clip(CircleShape).clickable(role = Role.Button) { select(null) }
                    .semantics { contentDescription = "전체 ${total}개 일정 보기"; stateDescription = if (filter == null) "선택됨" else "" },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text("$total", fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                    Text("전체 일정", fontSize = 10.sp, color = NoteGray)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                StudyState.entries.forEach { state ->
                    val selected = filter == state
                    val shape = RoundedCornerShape(7.dp)
                    Row(Modifier.fillMaxWidth().clip(shape).background(Color.White)
                        .border(1.dp, if (selected) Color(0xFFC3DCCB) else Color.Transparent, shape)
                        .clickable(role = Role.Button) { onFilter(state) }.padding(horizontal = 5.dp, vertical = 8.dp)
                        .semantics(mergeDescendants = true) { stateDescription = if (selected) "선택됨" else "" },
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(state.color))
                        Text(state.label, Modifier.padding(start = 6.dp).weight(1f), fontSize = 11.sp, color = Color(0xFF777777),
                            maxLines = 1)
                        Text("${counts.getValue(state)}개", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** Returns the topic index only for a point within the allocation chart's colored ring. */
internal fun allocationChartIndexAt(point: Offset, diameter: Float, minutes: List<Long>, total: Long): Int? {
    if (diameter <= 0f || total <= 0) return null
    val x = point.x / diameter - .5f
    val y = point.y / diameter - .5f
    if (hypot(x.toDouble(), y.toDouble()) !in (54.0 / 180)..(78.0 / 180)) return null
    val angle = (Math.toDegrees(atan2(y.toDouble(), x.toDouble())) + 450.0) % 360.0
    var end = 0.0
    return minutes.indices.firstOrNull { index ->
        val duration = minutes[index]
        if (duration <= 0) false else {
            end += duration * 360.0 / total
            angle < end
        }
    }
}

@Composable
internal fun AllocationCard(topics: List<TopicProgress>, total: Long, onTopic: (String) -> Unit, onDetails: (() -> Unit)?) {
    val openTopic by rememberUpdatedState(onTopic)
    Card {
        CardHeading("학습 주제별 시간 배정", onDetails)
        Row(Modifier.padding(top = 17.dp, bottom = 22.dp)) {
            Text("전체 배정 시간", fontSize = 11.sp, color = Color(0xFF929798))
            Text(planTimeLabel(total.toDouble()), Modifier.padding(start = 6.dp), fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold, color = Color(0xFF58625C))
        }
        Box(Modifier.size(180.dp).align(Alignment.CenterHorizontally), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().pointerInput(topics, total) {
                detectTapGestures { point ->
                    allocationChartIndexAt(point, size.width.toFloat(), topics.map { it.progress.minutes }, total)
                        ?.let { openTopic(topics[it].name) }
                }
            }.semantics {
                contentDescription = "학습 주제별 배정 시간: " + topics.joinToString(", ") {
                    "${it.name} ${planTimeLabel(it.progress.minutes.toDouble())}"
                }.ifEmpty { "배정된 학습 일정 없음" }
                customActions = topics.filter { it.progress.minutes > 0 }.map { topic ->
                    CustomAccessibilityAction("${topic.name} 학습 주제 상세 보기") { openTopic(topic.name); true }
                }
            }) {
                val ring = size.width * 24f / 180f
                val inset = size.width * 24f / 180f
                val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                drawCircle(Color(0xFFEDF0EE), arcSize.width / 2, style = Stroke(ring))
                var start = -90f
                topics.forEachIndexed { index, topic ->
                    if (total <= 0 || topic.progress.minutes <= 0) return@forEachIndexed
                    val sweep = topic.progress.minutes * 360f / total
                    drawArc(TopicColors[index % TopicColors.size], start, sweep, false, Offset(inset, inset), arcSize,
                        style = Stroke(ring))
                    start += sweep
                }
            }
            Column(Modifier.size(104.dp).clip(CircleShape).then(
                if (onDetails != null) Modifier.clickable(role = Role.Button, onClick = onDetails)
                    .semantics { contentDescription = "학습 주제별 시간 배정 자세히 보기" }
                else Modifier
            ), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterVertically)) {
                Text("전체 배정 시간", fontSize = 10.sp, color = Color(0xFF929798))
                Text(planTimeLabel(total.toDouble()), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF4B5650))
            }
        }
        Spacer(Modifier.height(20.dp))
        if (topics.isEmpty()) EmptyNote("아직 배정된 학습 일정이 없어요.")
        topics.forEachIndexed { index, topic ->
            val share = if (total > 0) topic.progress.minutes.toFloat() / total else 0f
            val percent = (share * 100).roundToInt()
            Column(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button) { onTopic(topic.name) }.padding(vertical = 5.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = "${topic.name} 학습 주제 상세 보기, ${planTimeLabel(topic.progress.minutes.toDouble())}, $percent%"
                }) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(topic.name, Modifier.weight(1f), fontSize = 11.sp, color = Color(0xFF68716C), lineHeight = 16.sp)
                    Text(planTimeLabel(topic.progress.minutes.toDouble()), Modifier.padding(start = 14.dp), fontSize = 11.sp,
                        fontWeight = FontWeight.Medium, color = Color(0xFF4B5650))
                    Text(" · $percent%", fontSize = 10.sp, color = NoteGray)
                }
                Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(8.dp).clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFFEDF0EE))) {
                    Box(Modifier.fillMaxWidth(share.coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(6.dp))
                        .background(TopicColors[index % TopicColors.size]))
                }
            }
        }
    }
}

@Composable
private fun TopicCard(topic: TopicProgress, onOpen: () -> Unit) {
    val progress = topic.progress
    Card {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen)
            .semantics(mergeDescendants = true) { contentDescription = "${topic.name} 상태와 일정 보기" },
            verticalAlignment = Alignment.CenterVertically) {
            Text(topic.name, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text("${progress.progress}%", Modifier.padding(start = 12.dp), fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                color = Color(0xFF43895A))
            Text("›", Modifier.padding(start = 6.dp), fontSize = 20.sp, color = Color(0xFFAAAAAA))
        }
        Spacer(Modifier.height(4.dp))
        ProgressComparison(progress, "${topic.name} 학습 진행률", compact = true)
        Spacer(Modifier.height(12.dp))
        StatRow("배정 시간", planTimeLabel(progress.minutes.toDouble()))
        StatRow("학습 반영 시간", planTimeLabel(progress.completedMinutes))
        Text("${progress.studies.size}개 일정 중 ${progress.done}개 완료", Modifier.padding(top = 10.dp), fontSize = 10.sp,
            color = NoteGray)
    }
}

@Composable
private fun ScheduleSection(
    studies: List<PlanStudy>, filter: StudyState?, expanded: Boolean, onToggle: () -> Unit,
    onLocate: (PlanStudy) -> Unit, note: String? = null,
) {
    val shown = studies.filter { filter == null || StudyState.of(it) == filter }
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 25.dp, bottom = 12.dp).clip(RoundedCornerShape(8.dp))
        .clickable(role = Role.Button, onClick = onToggle).padding(vertical = 4.dp)
        .semantics(mergeDescendants = true) { heading(); stateDescription = if (expanded) "펼쳐짐" else "접힘" },
        verticalAlignment = Alignment.CenterVertically) {
        Text(filter?.let { "${it.label} 일정" } ?: "전체 학습 일정", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text("${shown.size}개" + if (filter != null) " / 전체 ${studies.size}개" else "", Modifier.padding(start = 5.dp).weight(1f),
            fontSize = 12.sp, color = Color(0xFF888888))
        Text(if (expanded) "⌃" else "⌄", fontSize = 18.sp, color = Color(0xFF777777))
    }
    Column(Modifier.animateContentSize()) {
        if (expanded) {
            note?.let { Note(it) }
            Card(vertical = 2.dp) {
                if (shown.isEmpty()) EmptyNote(if (filter != null) "해당 상태의 일정이 없어요." else "배정된 학습 일정이 없어요.")
                shown.forEachIndexed { index, study ->
                    if (index > 0) HorizontalDivider(color = Color(0xFFEEEEEE))
                    ScheduleRow(study, dot = false) { onLocate(study) }
                }
            }
        }
    }
}

@Composable
internal fun ScheduleRow(study: PlanStudy, dot: Boolean, planName: String? = null, onClick: () -> Unit) {
    val state = StudyState.of(study)
    val session = study.session
    val time = "${calendarTimeLabel(session.start)}–${calendarTimeLabel(session.end)}"
    val status = state.label + if (state == StudyState.Partly) " · ${study.percent}%" else ""
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = if (dot) 17.dp else 14.dp)
        .semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        if (dot) { Box(Modifier.size(9.dp).clip(CircleShape).background(state.color)); Spacer(Modifier.width(11.dp)) }
        Column(Modifier.weight(1f)) {
            if (planName != null) Text(planName, Modifier.padding(bottom = 3.dp), fontSize = 10.sp, color = DetailGreen, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text(PlanStatsName(session.topic), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            Text(if (dot) "${calendarLongDate(session.start.toLocalDate())}\n$time · ${PlanGrouping.formatDuration(session.durationMinutes)}"
                else "${calendarLongDate(session.start.toLocalDate())} · $time",
                Modifier.padding(top = 5.dp), fontSize = 10.sp, color = NoteGray, lineHeight = 18.sp)
            Text(status, Modifier.padding(top = 5.dp), fontSize = 10.sp,
                color = if (state == StudyState.Partly) Color(0xFFB08F12) else state.color)
        }
        Text("›", Modifier.padding(start = 10.dp), fontSize = 18.sp, color = Color(0xFFAAAAAA))
    }
}

private fun PlanStatsName(topic: String) = topic.ifBlank { "학습 일정" }

@Composable
private fun SectionHeading(text: String) {
    Text(text, Modifier.padding(start = 8.dp, end = 8.dp, top = 25.dp, bottom = 12.dp).semantics { heading() },
        fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun Note(text: String) {
    Text(text, Modifier.padding(start = 8.dp, end = 8.dp, bottom = 14.dp), fontSize = 11.sp, lineHeight = 20.sp, color = NoteGray)
}

@Composable
private fun EmptyNote(text: String) {
    Text(text, Modifier.padding(vertical = 15.dp), fontSize = 13.sp, color = NoteGray)
}

@Composable
internal fun ToolbarIcon(icon: CalendarIcon, label: String, enabled: Boolean = true, busy: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.size(UiMetrics.IconTarget).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        CalendarIconGlyph(icon, color = if (enabled || busy) UiColors.Ink else UiColors.DisabledInk, size = 21.dp)
    }
}
