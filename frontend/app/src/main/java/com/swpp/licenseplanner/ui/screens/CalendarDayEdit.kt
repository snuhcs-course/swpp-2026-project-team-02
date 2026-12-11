package com.swpp.licenseplanner.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swpp.licenseplanner.domain.*
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

internal data class CalendarDayEdit(val sources: List<SessionPlan>, val date: LocalDate,
                                    val edits: List<CalendarTimeEdit> = emptyList()) {
    fun stage(entry: CalendarEntry, start: LocalDateTime): CalendarDayEdit {
        val ordinal = entry.planOrdinal ?: return this
        val original = sources.firstOrNull { it.ordinal == ordinal }?.current?.schedules
            ?.firstOrNull { it.scheduleId == entry.id } ?: return this
        val others = edits.filterNot { it.ordinal == ordinal && it.scheduleId == entry.id }
        return copy(edits = if (WireDateTime.parseOrNull(original.startDate) == start) others
            else others + CalendarTimeEdit(ordinal, entry.id, start))
    }

    fun entries(entries: List<CalendarEntry>): List<CalendarEntry> {
        val byKey = edits.associateBy { it.ordinal to it.scheduleId }
        val shown = entries.map { entry ->
            val edit = byKey[entry.planOrdinal to entry.id] ?: return@map entry
            entry.copy(start = edit.start, end = edit.start.plus(Duration.between(entry.start, entry.end)),
                staged = true)
        }
        return shown.map { entry ->
            if (!entry.covers(date)) entry else entry.copy(conflict = !entry.phone && !entry.allDay && shown.any { other ->
                other.blocksTime && !other.allDay && (other.planOrdinal to other.id) != (entry.planOrdinal to entry.id) &&
                    other.start < entry.end && other.end > entry.start
            })
        }
    }
}

@Composable
internal fun CalendarDayEditSheet(edit: CalendarDayEdit, busy: Boolean, dragging: Boolean, error: String?,
                                  apiError: com.swpp.licenseplanner.data.ApiError? = null, onConfirm: () -> Unit, onCancel: () -> Unit) {
    CalendarPanelSurface(color = Color.White, shadowElevation = 8.dp) {
        Column(Modifier.fillMaxWidth().calendarPanelNavigationPadding().padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("학습 시간 조정", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text("${edit.edits.size}개 일정 수정 예정 · 다른 학습 일정도 연속해서 드래그할 수 있어요.", fontSize = 12.sp, color = Color(0xFF66736B))
            Text(error?.replace(" 세부 메시지를 확인해 주세요.", "") ?: "마지막 적용 전까지 실제 일정은 바뀌지 않아요. 취소하면 이번 조정을 모두 되돌려요.",
                fontSize = 11.sp, color = if (error == null) Color(0xFF888888) else Color(0xFFC44F5B))
            if (error != null) apiError?.let { ErrorDetailsLink(it) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FlatButton("취소", Modifier.weight(1f), Color(0xFFEEEEF1), Color(0xFF202124), enabled = !busy && !dragging, onClick = onCancel)
                FlatButton(if (busy) "적용하는 중…" else "적용하기", Modifier.weight(1f), Color(0xFF2B8A57), Color.White,
                    enabled = !busy && !dragging, busy = busy, onClick = onConfirm)
            }
        }
    }
}
