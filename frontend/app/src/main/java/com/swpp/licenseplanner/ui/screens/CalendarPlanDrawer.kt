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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swpp.licenseplanner.domain.CERTIFICATION_NAME
import com.swpp.licenseplanner.domain.SessionPlan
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
    conflictCount: Int = 0,
    onConflicts: () -> Unit = {},
    content: @Composable (() -> Unit) -> Unit,
) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var displayDate by remember { mutableStateOf(currentDate()) }
    fun close(next: () -> Unit = {}) { scope.launch { drawer.close(); next() } }
    BackHandler(drawer.isOpen) { close() }
    ModalNavigationDrawer(drawerState = drawer, gesturesEnabled = drawer.isOpen, drawerContent = {
        ModalDrawerSheet(
            modifier = if (drawer.isOpen) Modifier else Modifier.clearAndSetSemantics {},
            drawerContainerColor = Color.White,
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("계획 목록", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = { close() }) { Text("닫기") }
            }
            LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CalendarView.entries.forEach { option ->
                            FilterChip(selected = view == option, onClick = { close { onView(option) } },
                                label = { Text(option.label) })
                        }
                    }
                }
                item { DrawerConflictButton(conflictCount) { close(onConflicts) } }
                item {
                    TextButton(enabled = storage == PlanStorage.Ready, onClick = { close(onCreate) }) { Text("학습 계획 생성") }
                }
                val note = planCountNote(storage, plans.size, savedPlanCount)
                if (note != null && plans.isNotEmpty()) item { Text(note) }
                if (phoneNote != null) item { Text(phoneNote, style = MaterialTheme.typography.bodySmall) }
                items(plans, key = { it.ordinal }) { plan ->
                    val visible = plan.ordinal !in hidden
                    Surface(shape = RoundedCornerShape(18.dp), color = if (visible) Color.White else Color(0xFFF5F5F5),
                        border = BorderStroke(1.dp, Color(0xFFE8E9EB))) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f).clickable { close { onOpen(plan.ordinal) } }
                                .padding(end = 8.dp).semantics { contentDescription = "계획 ${plan.ordinal} 열기" },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                CertificateIcon()
                                Column {
                                    val behind = remember(plan, displayDate) {
                                        com.swpp.licenseplanner.domain.PlanStats.of(plan, displayDate).overall.behind
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(CERTIFICATION_NAME, style = MaterialTheme.typography.titleSmall)
                                        if (behind) Box(Modifier.padding(start = 6.dp).size(7.dp).clip(CircleShape)
                                            .background(Color(0xFFD7373F)).semantics { contentDescription = "예상보다 뒤처짐" })
                                    }
                                    Text("계획 ${plan.ordinal}", style = MaterialTheme.typography.bodySmall)
                                    val date = WireDateTime.parseOrNull(plan.original.examDate)?.toLocalDate()
                                    val countdown = date?.let { examCountdown(it, displayDate) }
                                    Text("시험일 ${wireDate(plan.original.examDate)}" + countdown?.let { " · $it" }.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            Switch(checked = visible, onCheckedChange = { onToggle(plan.ordinal, it) },
                                modifier = Modifier.semantics { contentDescription = "계획 ${plan.ordinal} 달력에 표시" })
                        }
                    }
                }
                item { TextButton(onClick = { close(onManage) }) { Text("저장된 계획") } }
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
private fun DrawerConflictButton(count: Int, onClick: () -> Unit) {
    val active = count > 0
    val tint = if (active) Color(0xFFCF3E49) else Color(0xFFC7C9CE)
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
