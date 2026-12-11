package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.theme.UiColors

import com.swpp.licenseplanner.ui.theme.UiMetrics

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.swpp.licenseplanner.domain.StudyCheckIn
import com.swpp.licenseplanner.ui.PlanStorage
import com.swpp.licenseplanner.ui.components.SecondaryButton
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Today's summary keeps overlap warnings visible even after a session has ended. */
internal fun todayCalendarEntries(entries: List<CalendarEntry>, today: LocalDate): List<CalendarEntry> {
    val shown = entries.filter { it.covers(today) && !it.preview }
    return withConflictMarks(shown, calendarConflicts(shown, today.atStartOfDay())).sortedBy { it.start }
}

/**
 * The prototype's 오늘의 일정: today's exam dates and entries in time order. A study session's slider
 * stages how much of it is done (0 못 했어요, 100 다 했어요, between 일부 했어요); a
 * session that cannot be reported yet shows why. Tapping an entry opens its detail.
 */
@Composable
internal fun TodaySessionsDialog(
    today: LocalDate,
    entries: List<CalendarEntry>,
    exams: List<String>,
    canReport: (Int, String) -> Boolean,
    planName: (Int) -> String = { "계획 $it" },
    percentFor: (Int, String) -> Int?,
    onReport: suspend (Map<Pair<Int, String>, Int>) -> Boolean,
    onOpen: (CalendarEntry) -> Unit,
    onClose: () -> Unit,
    storage: PlanStorage = PlanStorage.Ready,
    onRetrySave: () -> Unit = {},
    onDiagnose: (() -> Unit)? = null,
    diagnosisEnabled: Boolean = true,
) {
    val edits = remember { mutableStateMapOf<Pair<Int, String>, Int>() }
    var submitting by remember { mutableStateOf(false) }
    var submitError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val saving = storage == PlanStorage.Saving || submitting
    val enabled = storage == PlanStorage.Ready && !submitting
    fun saveThen(action: () -> Unit) {
        val changes = edits.filter { (key, percent) -> percentFor(key.first, key.second) != percent }
        if (changes.isEmpty()) action()
        else {
            submitting = true
            submitError = false
            scope.launch {
                try {
                    if (onReport(changes)) action() else submitError = true
                } finally { submitting = false }
            }
        }
    }
    Dialog(onDismissRequest = { if (!saving) onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(horizontal = 18.dp, vertical = 24.dp).fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = Color.White) {
            Column(Modifier.padding(24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("오늘의 일정", Modifier.weight(1f), fontSize = UiMetrics.DialogTitle, fontWeight = FontWeight.SemiBold, color = Color(0xFF202124))
                    PopupHelpButton(PopupHelpTopic.TODAY)
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).clickable(enabled = !saving, onClick = onClose)
                        .semantics { contentDescription = "오늘의 일정 닫기" }, contentAlignment = Alignment.Center) {
                        CalendarIconGlyph(CalendarIcon.Close, if (!saving) Color(0xFF777777) else Color(0xFFA0A0A6))
                    }
                }
                Text(calendarLongDate(today), Modifier.padding(top = 4.dp), fontSize = 12.sp, color = Color(0xFF888888))
                Text("변경한 진행률은 ‘저장하기’를 누르면 반영돼요.",
                    Modifier.padding(top = 6.dp), fontSize = 12.sp, lineHeight = 19.sp, color = Color(0xFF888888))
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                    .testTag("today-session-list")) {
                StorageAlert(storage, onRetryLoad = {}, onRetrySave = onRetrySave)
                if (submitError && storage != PlanStorage.SaveFailure) Text("저장하지 못했어요. 잠시 후 다시 확인해 주세요.",
                    Modifier.padding(top = 10.dp), fontSize = 12.sp, color = Color(0xFFC44F5B))
                for (exam in exams) TodayCard { Text("$exam · 시험일", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFD0414B)) }
                for (entry in entries) TodayCard(Modifier.testTag("today-${entry.id}")) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = !saving, role = Role.Button) { onOpen(entry) }) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (entry.conflict) WarningBadge(Modifier.semantics { contentDescription = "충돌 일정" }, 17.dp)
                            Text(entry.title, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF202124))
                        }
                        Text(calendarTimeLabel(entry.start) + " – " + calendarTimeLabel(entry.end) +
                            (entry.planOrdinal?.let { " · " + planName(it) } ?: " · 휴대폰 일정"),
                            Modifier.padding(top = 6.dp), fontSize = 11.sp, color = Color(0xFF818B84))
                    }
                    val ordinal = entry.planOrdinal ?: return@TodayCard
                    if (!canReport(ordinal, entry.id)) {
                        Text("${calendarTimeLabel(entry.start)}부터 기록할 수 있어요.", Modifier.padding(top = 10.dp), fontSize = 11.sp,
                            color = Color(0xFF999999))
                        return@TodayCard
                    }
                    val saved = percentFor(ordinal, entry.id)
                    val key = ordinal to entry.id
                    var value by remember(key, saved) { mutableFloatStateOf((edits[key] ?: saved ?: 0).toFloat()) }
                    val percent = value.roundToInt()
                    val status = if (saved == null && key !in edits && percent == 0) null else StudyCheckIn.statusFor(percent)
                    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(
                            status?.let { entryColor(entry.copy(status = it)) } ?: com.swpp.licenseplanner.ui.theme.CalendarStudyUnreported))
                        Text(status?.let(::checkInStatusLabel) ?: "기록 없음", Modifier.padding(start = 6.dp).weight(1f), fontSize = 11.sp,
                            color = Color(0xFF55605A))
                        ProgressPercentInput(percent, enabled, onSubmit = { target ->
                            value = target.toFloat(); edits[key] = target; true
                        }, color = Color(0xFF3F5546), fontSize = 13.sp)
                    }
                    StudyProgressSlider(value = value, onValueChange = { value = it }, enabled = enabled, saving = saving,
                        onValueChangeFinished = { edits[key] = value.roundToInt() },
                        modifier = Modifier.semantics { contentDescription = "${entry.title} 진행률" },
                        accent = Color(0xFF518967))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((label, target) in listOf("못 했어요" to 0, "일부 했어요" to 50, "다 했어요" to 100)) {
                            val chosen = status != null && when (target) {
                                0 -> percent == 0
                                100 -> percent == 100
                                else -> percent in 1..99
                            }
                            val accent = studyResultAccent(StudyCheckIn.statusFor(target))
                            val filled = chosen
                            Text(label, Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                                .background(if (!enabled) UiColors.DisabledSurface else if (filled) accent else Color.White)
                                .border(if (chosen) 2.dp else 1.dp, if (!enabled) UiColors.DisabledSurface else accent.copy(alpha = if (chosen) 1f else .55f), RoundedCornerShape(8.dp))
                                .clickable(enabled = enabled, role = Role.Button) { value = target.toFloat(); edits[key] = target }
                                .semantics { selected = chosen }
                                .padding(vertical = 8.dp), fontSize = 11.sp,
                                fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (!enabled) UiColors.DisabledInk else if (filled) Color.White else accent,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
                if (entries.isEmpty() && exams.isEmpty()) Text("오늘 배정된 일정이 없어요.", Modifier.padding(vertical = 18.dp),
                    fontSize = 13.sp, color = Color(0xFF999999))
                }
                if (onDiagnose != null) Column(Modifier.padding(top = 16.dp)) {
                    SecondaryButton("자가 진단",
                        onClick = { saveThen(onDiagnose) }, enabled = enabled && diagnosisEnabled)
                    if (!diagnosisEnabled) Text("활성화된 학습 계획이 없어요.", Modifier.padding(top = 6.dp),
                        fontSize = 12.sp, color = Color(0xFF888888))
                }
                Box(Modifier.padding(top = 16.dp).fillMaxWidth().heightIn(min = 46.dp).clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF2B8A57)).clickable(enabled = enabled, role = Role.Button) {
                        saveThen(onClose)
                    }.semantics {
                        if (saving) {
                            contentDescription = "학습 진행률 저장 중"
                            liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite
                        }
                    }, contentAlignment = Alignment.Center) {
                    Row(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (saving) CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                        Text(if (saving) "저장하는 중…" else "저장하기", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
internal fun TodayDiagnosisDialog(plans: List<com.swpp.licenseplanner.domain.SessionPlan>,
                                 reason: (Int) -> String?, onSelect: (Int) -> Unit, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose) {
        Surface(shape = RoundedCornerShape(24.dp), color = Color.White) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("어떤 계획을 진단할까요?", fontSize = UiMetrics.DialogTitle,
                    fontWeight = FontWeight.SemiBold, color = Color(0xFF202124))
                plans.forEach { plan ->
                    val blocked = reason(plan.ordinal)
                    Column {
                        SecondaryButton(plan.displayName, { onSelect(plan.ordinal) }, enabled = blocked == null)
                        Text(com.swpp.licenseplanner.domain.Certifications.nameFor(plan.original.certificationId),
                            Modifier.padding(top = 4.dp), fontSize = 12.sp, color = Color(0xFF888888))
                        blocked?.let { Text(it, Modifier.padding(top = 4.dp), fontSize = 12.sp, color = Color(0xFF888888)) }
                    }
                }
                SecondaryButton("취소", onClose)
            }
        }
    }
}

@Composable
private fun TodayCard(modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Color.White)
        .border(1.dp, Color(0xFFE4EAE6), RoundedCornerShape(13.dp)).padding(15.dp), content = content)
}
