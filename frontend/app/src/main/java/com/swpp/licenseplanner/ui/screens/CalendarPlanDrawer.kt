package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.theme.UiColors
import com.swpp.licenseplanner.ui.theme.UiMetrics
import androidx.compose.ui.draw.rotate

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swpp.licenseplanner.domain.Certifications
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.ui.components.SecondaryButton
import com.swpp.licenseplanner.ui.reloadMessage
import com.swpp.licenseplanner.domain.WireDateTime
import com.swpp.licenseplanner.ui.PlanStorage
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.launch

@Composable
internal fun CalendarPlanDrawer(
    plans: List<SessionPlan>,
    savedPlanCount: Int,
    hidden: Set<Int>,
    storage: PlanStorage,
    view: CalendarView,
    currentDate: () -> LocalDate,
    phoneNote: String?,
    onView: (CalendarView) -> Unit,
    onOpen: (Int) -> Unit,
    onCreate: () -> Unit,
    onManage: () -> Unit,
    onToggle: (Int, Boolean) -> Unit,
    /** The reload a plan awaits, if any; see [planReload]. */
    reload: (SessionPlan) -> PlanReload? = { null },
    onReload: (Int) -> Unit = {},
    conflictCount: Int = 0,
    onConflicts: () -> Unit = {},
    onOverview: () -> Unit = {},
    onSettings: () -> Unit = {},
    openRequested: Boolean = false,
    onOpenHandled: () -> Unit = {},
    /** Evaluator builds only: opens 테스트 참여 및 피드백. */
    onEvaluator: (() -> Unit)? = null,
    onVisibilityChanged: (Boolean) -> Unit = {},
    content: @Composable (() -> Unit) -> Unit,
) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    LaunchedEffect(drawer.currentValue, drawer.targetValue) {
        onVisibilityChanged(drawer.currentValue != DrawerValue.Closed || drawer.targetValue != DrawerValue.Closed)
    }
    val scope = rememberCoroutineScope()
    var displayDate by remember { mutableStateOf(currentDate()) }
    LaunchedEffect(openRequested) {
        if (openRequested) { displayDate = currentDate(); drawer.open(); onOpenHandled() }
    }
    fun close(next: () -> Unit = {}) { scope.launch { drawer.close(); next() } }
    BackHandler(drawer.isOpen) { close() }
    ModalNavigationDrawer(drawerState = drawer, gesturesEnabled = drawer.isOpen, scrimColor = Color(0x6617221C), drawerContent = {
        val width = (LocalConfiguration.current.screenWidthDp * 0.86f).coerceAtMost(350f).dp
        ModalDrawerSheet(
            modifier = (if (drawer.isOpen) Modifier else Modifier.clearAndSetSemantics {}).width(width),
            drawerContainerColor = UiColors.Background,
            drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
            windowInsets = WindowInsets(0, 0, 0, 0),
        ) {
            var listOpen by rememberSaveable { mutableStateOf(true) }
            Row(Modifier.fillMaxWidth().statusBarsPadding().height(UiMetrics.ToolbarHeight).padding(start = UiMetrics.PageInset, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("계획 목록", Modifier.weight(1f), fontSize = UiMetrics.ToolbarTitle, fontWeight = FontWeight.Medium,
                    color = UiColors.Ink)
                IconButton(onClick = { close(onSettings) }, modifier = Modifier.size(44.dp)
                    .semantics { contentDescription = "설정" }) {
                    CalendarIconGlyph(CalendarIcon.Settings)
                }
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(44.dp).clip(CircleShape).clickable { close() }
                    .semantics { contentDescription = "계획 목록 닫기" }, contentAlignment = Alignment.Center) {
                    CalendarIconGlyph(CalendarIcon.Close)
                }
            }
            LazyColumn(contentPadding = PaddingValues(start = UiMetrics.PageInset, end = UiMetrics.PageInset, bottom = 30.dp)) {
                item {
                    Column(Modifier.padding(bottom = 16.dp)) {
                        DrawerSectionLabel("달력 보기")
                        // One segmented row, so the view choice takes a single line.
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(UiColors.Surface).padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            CalendarView.entries.forEach { option ->
                                ViewChoice(option, selected = view == option) { close { onView(option) } }
                            }
                        }
                    }
                }
                item {
                    DrawerOverviewButton { close(onOverview) }
                    Spacer(Modifier.height(10.dp))
                    DrawerConflictButton(conflictCount) { close(onConflicts) }
                    Spacer(Modifier.height(24.dp))
                }
                item {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { listOpen = !listOpen }
                        .padding(vertical = 8.dp).semantics { contentDescription = if (listOpen) "학습 계획 접기" else "학습 계획 펼치기" },
                        verticalAlignment = Alignment.CenterVertically) {
                        val label = if (storage == PlanStorage.Loading || storage == PlanStorage.LoadFailure) "학습 계획"
                            else "학습 계획 $savedPlanCount"
                        Text(label, Modifier.weight(1f), fontSize = 13.sp, color = UiColors.Muted, fontWeight = FontWeight.Medium)
                        CalendarIconGlyph(CalendarIcon.Next, UiColors.Muted, 18.dp, Modifier.rotate(if (listOpen) -90f else 90f))
                    }
                }
                if (listOpen) {
                    item {
                        Row(Modifier.padding(top = 14.dp, bottom = 6.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(if (storage == PlanStorage.Ready) UiColors.Surface else Color(0xFFF1F1F3))
                            .heightIn(min = UiMetrics.ButtonHeight).clickable(enabled = storage == PlanStorage.Ready) { close(onCreate) }.padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            val tint = if (storage == PlanStorage.Ready) UiColors.Action else Color(0xFFAAAAAA)
                            Text("+", fontSize = 22.sp, color = tint)
                            Text("학습 계획 생성하기", Modifier.padding(start = 5.dp), fontSize = UiMetrics.Body, fontWeight = FontWeight.SemiBold, color = tint)
                        }
                        val note = planCountNote(storage, plans.size, savedPlanCount)
                        if (note != null) Text(note, Modifier.padding(top = 8.dp), fontSize = 11.sp, color = UiColors.Muted)
                        if (phoneNote != null) Text(phoneNote, Modifier.padding(top = 8.dp), fontSize = 11.sp, lineHeight = 18.sp,
                            color = UiColors.Muted)
                    }
                    items(plans, key = { it.ordinal }) { plan ->
                        DrawerPlanRow(plan, visible = plan.ordinal !in hidden, today = displayDate,
                            onOpen = { close { onOpen(plan.ordinal) } }, onToggle = { onToggle(plan.ordinal, it) },
                            reload = reload(plan), onReload = { onReload(plan.ordinal) })
                    }
                }
                onEvaluator?.let { open ->
                    item {
                        HorizontalDivider(Modifier.padding(top = 20.dp, bottom = 16.dp), color = Color(0xFFE6E7E9))
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, Color(0xFFDCE3DE), RoundedCornerShape(12.dp))
                            .clickable(role = androidx.compose.ui.semantics.Role.Button) { close(open) }.padding(vertical = 13.dp),
                            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            Text(com.swpp.licenseplanner.ui.components.EVALUATOR_ENTRY, fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold, color = Color(0xFF52685A))
                        }
                    }
                }
            }
        }
    }) {
        Box(if (drawer.isOpen) Modifier.clearAndSetSemantics {} else Modifier) {
            content {
                displayDate = currentDate()
                scope.launch { drawer.open() }
            }
        }
    }
}

/** Navigation rows share the calendar glyphs and the detail pages' soft surfaces. */
@Composable
private fun DrawerOverviewButton(onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(UiMetrics.ControlRadius)).background(UiColors.Surface)
        .clickable(role = Role.Button, onClick = onClick).heightIn(min = UiMetrics.ButtonHeight)
        .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CalendarOverviewGlyph(color = UiColors.Action)
        Text("전체 학습 현황", Modifier.weight(1f), fontSize = UiMetrics.Body, fontWeight = FontWeight.Medium, color = UiColors.Ink)
        CalendarIconGlyph(CalendarIcon.Next, UiColors.Muted, 18.dp)
    }
}

@Composable
private fun DrawerConflictButton(count: Int, onClick: () -> Unit) {
    val active = count > 0
    val tint = if (active) Color.White else UiColors.DisabledInk
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(UiMetrics.ControlRadius))
        .background(if (active) UiColors.Error else UiColors.Secondary)
        .clickable(enabled = active, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = if (active) "충돌 일정 ${count}개 확인" else "충돌 일정 없음" }
        .heightIn(min = UiMetrics.ButtonHeight).padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CalendarIconGlyph(CalendarIcon.Alert, tint)
        Text("충돌 일정", Modifier.weight(1f), fontSize = UiMetrics.Body, fontWeight = FontWeight.Medium,
            color = tint)
        Text(if (active) "${count}개" else "없음", fontSize = UiMetrics.Caption, color = tint)
        CalendarIconGlyph(CalendarIcon.Next, tint, 18.dp)
    }
}

internal fun examCountdown(exam: LocalDate, today: LocalDate): String =
    when (val days = ChronoUnit.DAYS.between(today, exam)) {
        0L -> "D-DAY"
        in 1L..Long.MAX_VALUE -> "D-$days"
        else -> "시험 종료"
    }

@Composable
internal fun CertificateIcon() {
    val tint = MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(22.dp)) {
        val stroke = 1.5.dp.toPx()
        drawRoundRect(tint, Offset(size.width * .16f, size.height * .08f),
            Size(size.width * .68f, size.height * .84f), CornerRadius(3.dp.toPx()), style = Stroke(stroke))
        for (fraction in listOf(.36f, .54f, .72f)) {
            drawLine(tint, Offset(size.width * .31f, size.height * fraction),
                Offset(size.width * .69f, size.height * fraction), stroke)
        }
    }
}


@Composable
private fun DrawerSectionLabel(text: String) {
    Text(text, Modifier.padding(bottom = 10.dp), fontSize = 13.sp, color = UiColors.Muted, fontWeight = FontWeight.Medium)
}

/** One segment of the view choice: a small grid glyph above its label, green when selected. */
@Composable
private fun RowScope.ViewChoice(view: CalendarView, selected: Boolean, onClick: () -> Unit) {
    val tint = if (selected) UiColors.Surface else Color(0xFF5F6368)
    Column(Modifier.weight(1f).clip(RoundedCornerShape(9.dp)).background(if (selected) UiColors.ActionSelected else Color.Transparent)
        .clickable(onClick = onClick).padding(vertical = 7.dp)
        .semantics { contentDescription = "${view.label} 보기" + if (selected) ", 선택됨" else "" },
        horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(16.dp, 15.dp)) {
            val line = tint.copy(alpha = 0.75f)
            drawRoundRect(line, cornerRadius = CornerRadius(2.5.dp.toPx()), style = Stroke(1.3.dp.toPx()))
            val step = 4.dp.toPx()
            when (view) {
                CalendarView.Year -> {
                    var y = step * 0.9f
                    while (y < size.height - 1f) {
                        var x = step * 0.9f
                        while (x < size.width - 1f) { drawCircle(line, 1.dp.toPx(), Offset(x, y)); x += step }
                        y += step
                    }
                }
                CalendarView.Month -> {
                    var x = step; while (x < size.width) { drawLine(line, Offset(x, 0f), Offset(x, size.height), 0.9.dp.toPx()); x += step }
                    var y = step; while (y < size.height) { drawLine(line, Offset(0f, y), Offset(size.width, y), 0.9.dp.toPx()); y += step }
                }
                CalendarView.Week -> {
                    var x = step; while (x < size.width) { drawLine(line, Offset(x, 0f), Offset(x, size.height), 0.9.dp.toPx()); x += step }
                }
                CalendarView.Day -> {
                    var y = step; while (y < size.height) { drawLine(line, Offset(0f, y), Offset(size.width, y), 0.9.dp.toPx()); y += step }
                }
            }
        }
        Text(view.label, Modifier.padding(top = 4.dp), fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, color = tint)
    }
}

/** A plan card: certificate badge, name, progress against the expected line, exam countdown and the visibility switch. */
@Composable
private fun DrawerPlanRow(
    plan: SessionPlan, visible: Boolean, today: LocalDate, onOpen: () -> Unit, onToggle: (Boolean) -> Unit,
    reload: PlanReload? = null, onReload: () -> Unit = {},
) {
    val progress = remember(plan, today) { com.swpp.licenseplanner.domain.PlanStats.of(plan, today).overall }
    val (fill, track) = when {
        progress.progress < progress.expectedProgress -> Color(0xFFC94E59) to Color(0xFFF5E1E4)
        progress.progress > progress.expectedProgress -> Color(0xFF559C6D) to Color(0xFFE4EFE7)
        else -> Color(0xFF92979D) to Color(0xFFE9ECEF)
    }
    val exam = WireDateTime.parseOrNull(plan.original.examDate)?.toLocalDate()
    Box(Modifier.padding(vertical = 10.dp).fillMaxWidth()
        .clip(RoundedCornerShape(UiMetrics.CardRadius)).background(UiColors.Surface)
        .clickable(onClick = onOpen).semantics { contentDescription = "${plan.displayName} 열기" }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 17.dp).then(if (visible) Modifier else Modifier.alpha(0.5f))) {
            Row(Modifier.padding(end = 58.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(27.dp, 29.dp).clip(RoundedCornerShape(8.dp)).background(Color.White),
                    contentAlignment = Alignment.Center) { CertificateIcon() }
                Column(Modifier.padding(start = 8.dp).weight(1f)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(Certifications.nameFor(plan.original.certificationId), Modifier.weight(1f, fill = false), fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold, color = UiColors.Ink, maxLines = 1)
                        CalendarIconGlyph(CalendarIcon.Next, color = Color(0xFF999999), size = 16.dp)
                    }
                    Text("${plan.displayName}", fontSize = UiMetrics.Caption, color = UiColors.Muted)
                }
            }
            Canvas(Modifier.padding(top = 20.dp, bottom = 17.dp).fillMaxWidth().height(20.dp)) {
                val bar = 7.dp.toPx()
                val top = (size.height - bar) / 2
                drawRoundRect(track, Offset(0f, top), Size(size.width, bar), CornerRadius(bar / 2))
                val filled = size.width * progress.progress.coerceIn(0, 100) / 100f
                if (filled > 0f) drawRoundRect(fill, Offset(0f, top), Size(filled, bar), CornerRadius(bar / 2))
                val x = (size.width * progress.expectedProgress.coerceIn(0, 100) / 100f).coerceIn(1.dp.toPx(), size.width - 1.dp.toPx())
                drawRect(Color.White, Offset(x - 2.dp.toPx(), 0f), Size(4.dp.toPx(), size.height))
                drawRect(Color(0xFF516D94), Offset(x - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
                drawRoundRect(Color(0xFF516D94), Offset(x - 4.dp.toPx(), 0f), Size(8.dp.toPx(), 4.dp.toPx()), CornerRadius(2.dp.toPx()))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    val countdown = exam?.let { examCountdown(it, today) }
                    val ended = exam?.isBefore(today) == true
                    if (countdown != null) Text(countdown, Modifier.clip(RoundedCornerShape(6.dp))
                        .background(if (ended) Color(0xFFEEEEF1) else Color.White).padding(horizontal = 5.dp, vertical = 2.dp),
                        fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        color = if (ended) Color(0xFF777777) else Color(0xFF427651))
                }
                if (progress.behind) Box(Modifier.size(21.dp)
                    .background(UiColors.Error, CircleShape)
                    .semantics { contentDescription = "학습 진도 지연, 예상 학습 진행률보다 뒤처져 있어요" },
                    contentAlignment = Alignment.Center) {
                    CalendarIconGlyph(CalendarIcon.Clock, color = Color.White, size = 14.dp)
                }
                if (reload != null) WarningBadge(Modifier.padding(start = if (progress.behind) 6.dp else 0.dp)
                    .semantics { contentDescription = "최신 계획 확인 필요" }, 21.dp)
            }
            if (reload != null) {
                Text("최신 계획을 확인해야 일정을 조정할 수 있어요.", Modifier.padding(top = 12.dp, bottom = 8.dp), fontSize = 11.sp,
                    lineHeight = 17.sp, color = Color(0xFFAA2932))
                if (reload is PlanReload.Failed) Text(reload.error.reloadMessage(), Modifier.padding(bottom = 8.dp), fontSize = 11.sp,
                    lineHeight = 17.sp, color = Color(0xFF8E3A41))
                (reload as? PlanReload.Failed)?.let { ErrorDetailsLink(it.error) }
                SecondaryButton(if (reload == PlanReload.Reloading) "불러오는 중…" else "다시 불러오기", onReload,
                    enabled = reload != PlanReload.Reloading)
            }
        }
        Switch(checked = visible, onCheckedChange = onToggle,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 14.dp)
                .semantics { contentDescription = "${plan.displayName} 달력에 표시" },
            colors = SwitchDefaults.colors(checkedTrackColor = UiColors.Action, checkedThumbColor = Color.White,
                uncheckedTrackColor = Color(0xFFD0D2D6), uncheckedThumbColor = Color.White, uncheckedBorderColor = Color.Transparent))
    }
}
