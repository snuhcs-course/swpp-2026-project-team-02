package com.swpp.licenseplanner.ui.screens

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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.swpp.licenseplanner.domain.StudyCheckIn
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * The prototype's 오늘의 일정: today's exam dates and entries in time order. A study session's slider
 * records how much of it is done (0 못 했어요, 100 다 했어요, between 일부 했어요) when released; a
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
    onReport: (Int, String, Int) -> Boolean,
    onOpen: (CalendarEntry) -> Unit,
    onClose: () -> Unit,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(horizontal = 18.dp).fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = Color.White) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("오늘의 일정", Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF202124))
                    Text("×", Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClose).padding(horizontal = 8.dp)
                        .semantics { contentDescription = "오늘의 일정 닫기" }, fontSize = 26.sp, color = Color(0xFF777777))
                }
                Text(calendarLongDate(today), Modifier.padding(top = 4.dp), fontSize = 12.sp, color = Color(0xFF888888))
                Text("오늘의 학습 진행률을 바로 기록해보세요. 조절한 결과는 달력과 계획 진행률에 반영돼요.",
                    Modifier.padding(top = 6.dp), fontSize = 12.sp, lineHeight = 19.sp, color = Color(0xFF888888))
                for (exam in exams) TodayCard { Text("$exam · 시험일", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFD0414B)) }
                for (entry in entries) TodayCard(Modifier.testTag("today-${entry.id}")) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { onOpen(entry) }) {
                        Text(entry.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF202124))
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
                    var value by remember(entry.id, saved) { mutableFloatStateOf((saved ?: 0).toFloat()) }
                    val percent = value.roundToInt()
                    val status = if (saved == null && percent == 0) null else StudyCheckIn.statusFor(percent)
                    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(
                            status?.let { entryColor(entry.copy(status = it)) } ?: Color(0xFF55585F)))
                        Text(status?.let(::checkInStatusLabel) ?: "기록 없음", Modifier.padding(start = 6.dp).weight(1f), fontSize = 11.sp,
                            color = Color(0xFF55605A))
                        Text("$percent%", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF3F5546))
                    }
                    Slider(value = value, onValueChange = { value = it }, valueRange = 0f..100f, steps = 19,
                        onValueChangeFinished = { onReport(ordinal, entry.id, value.roundToInt()) },
                        modifier = Modifier.semantics { contentDescription = "${entry.title} 진행률" },
                        colors = SliderDefaults.colors(thumbColor = Color(0xFF518967), activeTrackColor = Color(0xFF518967),
                            inactiveTrackColor = Color(0xFFE4EAE6)))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((label, target) in listOf("못 했어요" to 0, "일부" to 50, "다 했어요" to 100)) {
                            Text(label, Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                                .background(if (saved != null && percent == target) Color(0xFFEDF6F0) else Color.White)
                                .border(1.dp, Color(0xFFE4EAE6), RoundedCornerShape(8.dp))
                                .clickable(role = Role.Button) { value = target.toFloat(); onReport(ordinal, entry.id, target) }
                                .padding(vertical = 8.dp), fontSize = 11.sp, color = Color(0xFF4F6B57),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
                if (entries.isEmpty() && exams.isEmpty()) Text("오늘 배정된 일정이 없어요.", Modifier.padding(vertical = 18.dp),
                    fontSize = 13.sp, color = Color(0xFF999999))
                Box(Modifier.padding(top = 16.dp).fillMaxWidth().heightIn(min = 46.dp).clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF2B8A57)).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
                    Text("닫기", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun TodayCard(modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(Color(0xFFFAFCFB))
        .border(1.dp, Color(0xFFE4EAE6), RoundedCornerShape(13.dp)).padding(15.dp), content = content)
}
