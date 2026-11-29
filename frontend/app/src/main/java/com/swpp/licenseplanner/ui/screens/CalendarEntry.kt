package com.swpp.licenseplanner.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swpp.licenseplanner.data.CalendarDisplayEvent
import com.swpp.licenseplanner.domain.PlanGrouping
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.StudyCheckInStatus
import com.swpp.licenseplanner.ui.NoticePhase
import com.swpp.licenseplanner.ui.PlanConflictNotice
import com.swpp.licenseplanner.ui.theme.CalendarPastShade
import com.swpp.licenseplanner.ui.theme.CalendarPhoneFill
import com.swpp.licenseplanner.ui.theme.CalendarPhoneStripe
import com.swpp.licenseplanner.ui.theme.CalendarStudyDone
import com.swpp.licenseplanner.ui.theme.CalendarStudyMissed
import com.swpp.licenseplanner.ui.theme.CalendarStudyPartly
import com.swpp.licenseplanner.ui.theme.CalendarStudyUnreported
import com.swpp.licenseplanner.ui.theme.CalendarWarning
import java.time.LocalDate
import java.time.LocalDateTime

internal data class CalendarEntry(
    val planOrdinal: Int?,
    val id: String,
    val title: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val status: StudyCheckInStatus? = null,
    val conflict: Boolean = false,
    val allDay: Boolean = false,
    /** The session at its proposed place while a calendar move is previewed. */
    val preview: Boolean = false,
    /** Overlaps the interval of the calendar move being previewed. */
    val moveOverlap: Boolean = false,
) {
    val phone: Boolean get() = planOrdinal == null

    fun covers(date: LocalDate): Boolean = start < date.plusDays(1).atStartOfDay() && end > date.atStartOfDay()
}

internal fun CalendarEntry.statusLabel(): String = status?.let(::checkInStatusLabel) ?: "기록 없음"

internal fun calendarEntryTime(start: LocalDateTime, end: LocalDateTime, allDay: Boolean): String {
    val firstDay = start.toLocalDate()
    val lastDay = if (allDay) end.minusNanos(1).toLocalDate() else end.toLocalDate()
    val dates = if (firstDay == lastDay) monthDay(firstDay) else "${monthDay(firstDay)}–${monthDay(lastDay)}"
    return if (allDay) "$dates 종일" else if (firstDay == lastDay) "$dates ${start.toLocalTime()}–${end.toLocalTime()}"
    else "${monthDay(firstDay)} ${start.toLocalTime()}–${monthDay(lastDay)} ${end.toLocalTime()}"
}

internal fun CalendarEntry.accessibilityLabel(): String {
    val time = "${start.year}년 ${calendarEntryTime(start, end, allDay)}"
    return if (phone) "휴대폰 일정, $title, $time"
    else "계획 $planOrdinal, $title, $time, ${statusLabel()}" + if (conflict) ", 충돌" else ""
}

internal fun calendarEntries(
    plans: List<SessionPlan>,
    notices: Map<Int, PlanConflictNotice> = emptyMap(),
    phone: List<CalendarDisplayEvent> = emptyList(),
): List<CalendarEntry> {
    val study = plans.flatMap { plan ->
        val conflicts = notices[plan.ordinal]?.takeIf { it.phase == NoticePhase.Checked && it.source.current == plan.current }
            ?.conflicts?.matches?.mapTo(mutableSetOf()) { it.target.scheduleId }.orEmpty()
        PlanGrouping.sessions(plan.current.schedules).filterNot { it.isExternal }.map { session ->
            CalendarEntry(plan.ordinal, session.scheduleId, session.topic.ifBlank { "학습 일정" }, session.start,
                session.end, plan.checkInFor(session.scheduleId)?.status, session.scheduleId in conflicts)
        }
    }
    return (study + phone.map { CalendarEntry(null, it.key, it.title, it.start, it.end, allDay = it.allDay) })
        .sortedWith(compareBy({ it.start }, { it.planOrdinal }, { it.id }))
}

internal fun entryColor(entry: CalendarEntry): Color = when {
    entry.phone -> CalendarPhoneFill
    entry.status == StudyCheckInStatus.Done -> CalendarStudyDone
    entry.status == StudyCheckInStatus.Partly -> CalendarStudyPartly
    entry.status == StudyCheckInStatus.Missed -> CalendarStudyMissed
    else -> CalendarStudyUnreported
}

@Composable
internal fun CalendarEntryChip(entry: CalendarEntry, date: LocalDate, today: LocalDate,
                               modifier: Modifier, onClick: () -> Unit, lines: Int = 1) {
    val pulse = if (entry.preview && calendarAnimationsEnabled(LocalContext.current.contentResolver)) {
        val transition = rememberInfiniteTransition(label = "move preview")
        transition.animateFloat(1f, 0.45f, infiniteRepeatable(tween(560), RepeatMode.Reverse), label = "move preview alpha").value
    } else 1f
    Box(modifier.alpha(pulse).clip(RoundedCornerShape(3.dp))
        .then(if (entry.preview) Modifier.border(2.dp, Color(0xFF202124), RoundedCornerShape(3.dp)) else Modifier)
        .drawWithContent {
            drawRect(entryColor(entry))
            if (entry.phone) {
                var x = -size.height
                while (x < size.width) {
                    drawLine(CalendarPhoneStripe, Offset(x, size.height), Offset(x + size.height, 0f), 3.dp.toPx())
                    x += 7.dp.toPx()
                }
            }
            drawContent()
            if (!entry.phone && date < today) drawRect(CalendarPastShade)
        }.clickable(onClick = onClick).semantics {
            contentDescription = entry.accessibilityLabel() + when {
                entry.preview -> ", 이동 예정" + if (entry.moveOverlap) ", 다른 일정과 시간 겹침" else ""
                entry.moveOverlap -> ", 이동 예정 일정과 시간 겹침"
                else -> ""
            }
        }
        .padding(horizontal = 3.dp)) {
        Text(entry.title, Modifier.fillMaxWidth().padding(start = if (entry.conflict) 9.dp else 0.dp),
            fontSize = 10.sp, lineHeight = 15.sp, maxLines = lines, overflow = TextOverflow.Ellipsis,
            color = when {
                entry.phone -> Color(0xFF26262A)
                entry.status == StudyCheckInStatus.Partly -> Color(0xFF473900)
                else -> Color.White
            })
        if (entry.conflict) Text("!", Modifier.align(Alignment.TopStart), fontSize = 10.sp,
            color = CalendarWarning, fontWeight = FontWeight.Bold)
        if (entry.moveOverlap) Text("!", Modifier.align(Alignment.TopEnd).background(Color.White, CircleShape)
            .padding(horizontal = 3.dp), fontSize = 9.sp, color = CalendarWarning, fontWeight = FontWeight.Bold)
    }
}
