package com.swpp.licenseplanner.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import com.swpp.licenseplanner.domain.CERTIFICATION_NAME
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
    content: @Composable (() -> Unit) -> Unit,
) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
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
            drawerContainerColor = Color(0xFFFAFAFB),
            drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
            windowInsets = WindowInsets(0, 0, 0, 0),
        ) {
            var listOpen by rememberSaveable { mutableStateOf(true) }
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 23.dp, end = 12.dp, top = 30.dp, bottom = 19.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("계획 목록", Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.7).sp, color = Color(0xFF202124))
                IconButton(onClick = { close(onSettings) }, modifier = Modifier.size(44.dp)
                    .semantics { contentDescription = "설정" }) {
                    CalendarIconGlyph(CalendarIcon.Settings)
                }
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(40.dp).clip(CircleShape).clickable { close() }
                    .semantics { contentDescription = "계획 목록 닫기" }, contentAlignment = Alignment.Center) {
                    Text("×", fontSize = 28.sp, fontWeight = FontWeight.Light, color = Color(0xFF202124))
                }
            }
            LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 30.dp)) {
                item {
                    Column(Modifier.padding(bottom = 16.dp)) {
                        DrawerSectionLabel("달력 보기")
                        // One segmented row, so the view choice takes a single line.
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFFEFF1F0)).padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            CalendarView.entries.forEach { option ->
                                ViewChoice(option, selected = view == option) { close { onView(option) } }
                            }
                        }
                    }
                    HorizontalDivider(color = Color(0xFFE6E7E9))
                    Spacer(Modifier.height(16.dp))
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
                        Text("학습 계획", Modifier.weight(1f), fontSize = 12.sp, color = Color(0xFF888888), fontWeight = FontWeight.Medium)
                        Text(if (listOpen) "⌃" else "⌄", fontSize = 20.sp, color = Color(0xFF78867C))
                    }
                }
                if (listOpen) {
                    item {
                        Text("달력에서 보고 싶은 학습 계획을 선택하세요.", Modifier.padding(top = 4.dp), fontSize = 12.sp,
                            lineHeight = 21.sp, color = Color(0xFF777777))
                        Row(Modifier.padding(top = 14.dp, bottom = 6.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(if (storage == PlanStorage.Ready) Color(0xFFEDF6F0) else Color(0xFFF1F1F3))
                            .border(1.dp, if (storage == PlanStorage.Ready) Color(0xFFC7DECE) else Color(0xFFE5E5E8), RoundedCornerShape(12.dp))
                            .clickable(enabled = storage == PlanStorage.Ready) { close(onCreate) }.padding(vertical = 13.dp),
                            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            val tint = if (storage == PlanStorage.Ready) Color(0xFF287347) else Color(0xFFAAAAAA)
                            Text("＋", fontSize = 18.sp, color = tint)
                            Text("학습 계획 생성하기", Modifier.padding(start = 5.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tint)
                        }
                        val note = planCountNote(storage, plans.size, savedPlanCount)
                        if (note != null && plans.isNotEmpty()) Text(note, Modifier.padding(top = 8.dp), fontSize = 11.sp, color = Color(0xFF888888))
                        if (phoneNote != null) Text(phoneNote, Modifier.padding(top = 8.dp), fontSize = 11.sp, lineHeight = 18.sp,
                            color = Color(0xFF888888))
                    }
                    items(plans, key = { it.ordinal }) { plan ->
                        DrawerPlanRow(plan, visible = plan.ordinal !in hidden, today = displayDate,
                            onOpen = { close { onOpen(plan.ordinal) } }, onToggle = { onToggle(plan.ordinal, it) },
                            reload = reload(plan), onReload = { onReload(plan.ordinal) })
                    }
                    item {
                        Text("비활성화한 계획의 학습 일정과 시험일은 숨겨집니다. 다시 활성화하면 학습 기록과 함께 돌아와요.",
                            Modifier.padding(top = 4.dp), fontSize = 12.sp, lineHeight = 21.sp, color = Color(0xFF888888))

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

/** The prototype's conflict button: red with the count while a shown session conflicts. */
@Composable
private fun DrawerOverviewButton(onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFFEDF6F0))
        .border(1.dp, Color(0xFFC7DECE), RoundedCornerShape(12.dp))
        .clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("전체 학습 현황", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF287347))
        Spacer(Modifier.weight(1f))
        Text("›", fontSize = 18.sp, color = Color(0xFF287347))
    }
}

@Composable
private fun DrawerConflictButton(count: Int, onClick: () -> Unit) {
    val active = count > 0
    val tint = if (active) com.swpp.licenseplanner.ui.theme.CalendarWarning else Color(0xFFC7C9CE)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(if (active) Color(0xFFFFF0F1) else Color(0xFFF7F7F8))
        .border(1.dp, if (active) Color(0xFFF3D5D7) else Color(0xFFEEEEEE), RoundedCornerShape(12.dp))
        .clickable(enabled = active, onClick = onClick)
        .semantics { contentDescription = if (active) "충돌 일정 ${count}개 확인" else "충돌 일정 없음" }
        .padding(horizontal = 12.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CalendarIconGlyph(CalendarIcon.Alert, tint, 21.dp)
        Text("충돌 일정", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (active) tint else Color(0xFF9A9DA2))
        Spacer(Modifier.weight(1f))
        Text(if (active) "${count}개" else "없음", fontSize = 11.sp, color = if (active) tint else Color(0xFF9A9DA2))
    }
}

internal fun examCountdown(exam: LocalDate, today: LocalDate): String? =
    when (val days = ChronoUnit.DAYS.between(today, exam)) {
        0L -> "D-DAY"
        in 1L..Long.MAX_VALUE -> "D-$days"
        else -> null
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
    Text(text, Modifier.padding(bottom = 10.dp), fontSize = 12.sp, color = Color(0xFF888888), fontWeight = FontWeight.Medium)
}

/** One segment of the view choice: a small grid glyph above its label, green when selected. */
@Composable
private fun RowScope.ViewChoice(view: CalendarView, selected: Boolean, onClick: () -> Unit) {
    val tint = if (selected) Color(0xFF267348) else Color(0xFF5F6368)
    Column(Modifier.weight(1f).clip(RoundedCornerShape(9.dp)).background(if (selected) Color.White else Color.Transparent)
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

/** A plan card: certificate badge, name, progress against the expected line, exam date and the visibility switch. */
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
        .background(if (visible) Color.White else Color(0xFFF7F7F8), RoundedCornerShape(18.dp)).border(1.dp, Color(0xFFE8E9EB), RoundedCornerShape(18.dp))
        .clickable(onClick = onOpen).semantics { contentDescription = "${plan.displayName} 열기" }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 17.dp).then(if (visible) Modifier else Modifier.alpha(0.5f))) {
            Row(Modifier.padding(end = 58.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(27.dp, 29.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFFE6F1E9)),
                    contentAlignment = Alignment.Center) { CertificateIcon() }
                Column(Modifier.padding(start = 8.dp).weight(1f)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(CERTIFICATION_NAME, Modifier.weight(1f, fill = false), fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold, color = Color(0xFF202124), maxLines = 1)
                        CalendarIconGlyph(CalendarIcon.Next, color = Color(0xFF999999), size = 16.dp)
                    }
                    Text("${plan.displayName}", fontSize = 11.sp, color = Color(0xFF888888))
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
                    Text("시험일 " + (exam?.let { "%d.%02d.%02d".format(it.year, it.monthValue, it.dayOfMonth) } ?: "-"),
                        fontSize = 11.sp, color = Color(0xFF777777))
                    val countdown = exam?.let { examCountdown(it, today) }
                    if (countdown != null) Text(countdown, Modifier.padding(start = 4.dp).clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFFDEECE2)).padding(horizontal = 5.dp, vertical = 2.dp),
                        fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF427651))
                }
                if (progress.behind) Box(Modifier.size(21.dp)
                    .background(Color(0xFFFFF4F4), CircleShape).border(1.dp, Color(0xFFEDC4C8), CircleShape)
                    .semantics { contentDescription = "학습 진도 지연, 예상 학습 진행률보다 뒤처져 있어요" },
                    contentAlignment = Alignment.Center) {
                    CalendarIconGlyph(CalendarIcon.Clock, color = Color(0xFFC44F5B), size = 14.dp)
                }
            }
            if (reload != null) {
                Text("최신 계획을 확인해야 일정을 조정할 수 있어요.", Modifier.padding(top = 12.dp, bottom = 8.dp), fontSize = 11.sp,
                    lineHeight = 17.sp, color = Color(0xFFAA2932))
                if (reload is PlanReload.Failed) Text(reload.error.reloadMessage(), Modifier.padding(bottom = 8.dp), fontSize = 11.sp,
                    lineHeight = 17.sp, color = Color(0xFF8E3A41))
                SecondaryButton(if (reload == PlanReload.Reloading) "불러오는 중…" else "다시 불러오기", onReload,
                    enabled = reload != PlanReload.Reloading)
            }
        }
        Switch(checked = visible, onCheckedChange = onToggle,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 14.dp)
                .semantics { contentDescription = "${plan.displayName} 달력에 표시" },
            colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF2B8A57), checkedThumbColor = Color.White,
                uncheckedTrackColor = Color(0xFFD0D2D6), uncheckedThumbColor = Color.White, uncheckedBorderColor = Color.Transparent))
    }
}
