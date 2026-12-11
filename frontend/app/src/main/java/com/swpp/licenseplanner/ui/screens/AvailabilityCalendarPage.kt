package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.theme.ButtonIntent
import com.swpp.licenseplanner.ui.theme.UiButtonColors
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swpp.licenseplanner.domain.*
import com.swpp.licenseplanner.ui.CalendarReadState
import java.time.LocalDate

/** Saved plans reuse the same calendar, palette, undo and minute editor as creation. */
data class AvailabilityEditorOptions(
    val title: String, val actionLabel: String, val actionEnabled: Boolean, val note: String,
    val intent: ButtonIntent = ButtonIntent.Preview,
)

/** A full-height week editor; the palette and optional tools stay outside the painting surface. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AvailabilityCalendarPage(
    form: PlanFormState, selectedWeek: LocalDate?, generating: Boolean, plansSaved: Boolean,
    calendarRead: CalendarReadState, actions: AvailabilityActions,
    onBack: () -> Unit, onGenerate: () -> Unit, onReadCalendar: () -> Unit, onOpenCalendarSettings: () -> Unit,
    inputEditSource: Int?, onClose: (() -> Unit)?, onEditWindow: (AvailabilityWindowTarget) -> Unit,
    existingBusy: List<AvailabilityBusy> = emptyList(),
    editor: AvailabilityEditorOptions? = null,
) {
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var brush by rememberSaveable { mutableStateOf(TimeBrush.Weekly) }
    val weeks = availabilityDisplayWeeks(form)
    var selectedSunday by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val week = selectedSunday?.takeIf { it in weeks }
        ?: availabilitySunday(maxOf(selectedWeek ?: form.preparationStart, form.preparationStart)).takeIf { it in weeks }
        ?: weeks.firstOrNull()
    fun showWeek(sunday: LocalDate) {
        selectedSunday = sunday
        val stored = sunday.plusDays(1).takeIf { it in form.studyWeeks }
            ?: StudyAvailability.mondayOf(maxOf(sunday, form.preparationStart))
        actions.onShowWeek(stored)
    }
    val reading = calendarRead == CalendarReadState.RequestingPermission ||
        calendarRead == CalendarReadState.AwaitingPermission || calendarRead == CalendarReadState.Loading
    val enabled = !generating && !reading && plansSaved
    val totals = weekTotals(week?.let { sunday -> availabilityDisplayDays.mapNotNull { day ->
        val date = availabilityDisplayDate(sunday, day)
        form.studyAvailability.weekFor(StudyAvailability.mondayOf(date))[day]?.let { day to it }
    }.toMap() } ?: form.studyAvailability.base)
    val color by animateColorAsState(brush.color,
        animationSpec = tween(280, easing = FastOutSlowInEasing), label = "availability-palette-color")
    val error = form.availabilityError
    val conflict = if (error != null) conflictText(form.studyAvailability) else null

    Column(Modifier.fillMaxSize().background(Color.White).statusBarsPadding().testTag("availability-calendar-page")) {
        Row(Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CalendarIconButton(CalendarIcon.Back, if (editor == null) "이전 단계" else "계획으로 돌아가기", enabled = !generating, onClick = onBack)
            Text(editor?.title ?: "공부 선호 시간", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { settingsOpen = true }, enabled = !generating) { Text("설정", color = Color(0xFF50715B)) }
            if (editor == null) ContextHelpButton(ContextHelpTopic.AVAILABILITY)
            else ContextHelpButton(ContextHelpTopic.STUDY_TIME, ContextHelpTopic.AVAILABILITY)
            if (onClose != null) TextButton(onClick = onClose, enabled = !generating,
                contentPadding = PaddingValues(0.dp), modifier = Modifier.width(36.dp).semantics { contentDescription = "학습 계획 생성 닫기" }) {
                CalendarIconGlyph(CalendarIcon.Close, Color(0xFF55585F))
            }
        }
        if (week != null) {
            val index = weeks.indexOf(week)
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                WeekArrow("‹", "이전 주", enabled && index > 0) { showWeek(weeks[index - 1]) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${week.year}년 ${week.monthValue}월", fontSize = 12.sp, color = Color(0xFF8A8D8B))
                    Text("${monthDay(week)} – ${monthDay(week.plusDays(6))}", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
                WeekArrow("›", "다음 주", enabled && index < weeks.lastIndex) { showWeek(weeks[index + 1]) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            Crossfade(targetState = brush, modifier = Modifier.padding(start = 6.dp).weight(1f),
                animationSpec = tween(280, easing = FastOutSlowInEasing), label = "availability-palette-label") { selected ->
                Text(selected.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = color)
            }
            Text(if (reading) "일정 불러오는 중…" else "주 ${totals.days}일 · ${PlanGrouping.formatDuration(totals.minutes.toLong())}",
                fontSize = 11.sp, color = Color(0xFF818B85))
        }
        if (error != null) Text(conflict?.let { "${it.title} ${it.body}" } ?: error, Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            fontSize = 12.sp, color = Color(0xFFBD4252))
        week?.let { shown ->
            form.incomingWindows(shown.plusDays(1)).forEach { incoming ->
                Text(incomingText(incoming).replace("지난주 설정", "이전 날짜 설정"), Modifier.padding(horizontal = 20.dp, vertical = 3.dp), fontSize = 10.sp, color = Color(0xFF888888))
            }
        }
        StudyTimeGrid(form, week, enabled,
                onPaint = actions.onPaint,
                onRestore = actions.onRestorePainting, modifier = Modifier.weight(1f), fullscreen = true,
                brush = brush, existingBusy = existingBusy,
                paintColor = color.copy(alpha = .28f), footerAction = {
            Box {
                Surface(onClick = { brush = brush.next() }, enabled = enabled, shape = CircleShape,
                    color = Color.White, border = BorderStroke(1.dp, color.copy(alpha = .4f)),
                    modifier = Modifier.size(56.dp).testTag("availability-palette").semantics {
                        contentDescription = "시간 설정 팔레트"
                        stateDescription = "${brush.label}, 누르면 ${brush.next().label}"
                    }) {
                    Box(contentAlignment = Alignment.Center) { CalendarIconGlyph(CalendarIcon.Palette, color = color, size = 27.dp) }
                }
            }
        })
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            HorizontalDivider(color = Color(0xFFEEEEEE))
            Column(Modifier.padding(horizontal = 18.dp, vertical = 10.dp)) {
                if (editor == null && inputEditSource != null) Text(inputEditNote(inputEditSource), Modifier.padding(bottom = 6.dp),
                    fontSize = 11.sp, lineHeight = 17.sp, color = Color(0xFF777777))
                editor?.let { Text(it.note, Modifier.padding(bottom = 6.dp).testTag("study-time-impact"),
                    fontSize = 11.sp, lineHeight = 17.sp, color = Color(0xFF777777)) }
                if (!plansSaved && !generating) Text("저장된 계획을 확인한 뒤 만들 수 있어요", fontSize = 11.sp, color = Color(0xFFBD4252))
                CreationButton(when {
                    generating -> if (editor == null) "계획을 만드는 중…" else "변경 예정을 확인하는 중…"
                    editor != null -> editor.actionLabel
                    inputEditSource != null -> "새 계획 만들기"
                    else -> "학습 계획 생성하기"
                }, Modifier.fillMaxWidth(), Color(0xFF2B8A57), Color.White, enabled && error == null && editor?.actionEnabled != false,
                    generating, intent = editor?.intent ?: ButtonIntent.Preview, onClick = onGenerate)
            }
        }
    }

    if (settingsOpen) ModalBottomSheet(onDismissRequest = { settingsOpen = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Color.White) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("공부 시간 추가 설정", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text("분 단위로 직접 입력하기", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            availabilityDisplayDays.forEach { day ->
                val stored = week?.let { StudyAvailability.mondayOf(availabilityDisplayDate(it, day)) }
                val source = stored?.let(form::weekSource) ?: WeekSource.BASE
                val editWeek = stored?.takeIf { source != WeekSource.BASE }
                val days = editWeek?.let(form.availabilityOverrides::get) ?: form.availability
                DayRow(day, days[day] ?: DayAvailability(), enabled && source != WeekSource.EMPTY,
                    onEdit = { index -> actions.onCapture(day, index, editWeek)?.let(onEditWindow) },
                    onRemove = { index -> actions.onCapture(day, index, editWeek)?.let(actions.onRemove) })
            }
            if (editor == null) {
            HorizontalDivider()
            Text("휴대폰 캘린더", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(when (calendarRead) {
                is CalendarReadState.Loaded -> "${calendarRead.count}개 일정을 반영했어요. 일정 제목은 읽거나 전송하지 않아요."
                CalendarReadState.Empty -> "준비 기간에 겹치는 캘린더 일정이 없어요."
                CalendarReadState.PermissionDenied -> "캘린더 권한이 없어요. 권한 없이도 계획을 만들 수 있어요."
                CalendarReadState.Unavailable -> "캘린더를 읽지 못했어요. 다시 시도하거나 그대로 계획을 만들 수 있어요."
                else -> "준비 기간의 개인 일정을 읽어 공부 계획과 겹치지 않게 해요."
            }, fontSize = 12.sp, color = Color(0xFF858585))
            OutlinedButton(onClick = onReadCalendar, enabled = !generating && !reading, modifier = Modifier.fillMaxWidth()) {
                Text(if (reading) "캘린더 일정을 읽는 중…" else "캘린더 일정 불러오기")
            }
            if (calendarRead == CalendarReadState.PermissionDenied) TextButton(onClick = onOpenCalendarSettings) { Text("앱 설정 열기") }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
