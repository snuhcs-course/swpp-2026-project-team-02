package com.swpp.licenseplanner.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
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
    /** Located from the conflict list and outlined for a few seconds. */
    val spotlight: Boolean = false,
    /** The plan's shown name for accessibility; null falls back to 계획 N. */
    val planName: String? = null,
    /** What a [preview] entry is announced as: a proposed move unless a plan preview says otherwise. */
    val previewLabel: String = "이동 예정",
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
    else "${planName ?: "계획 $planOrdinal"}, $title, $time, ${statusLabel()}" + if (conflict) ", 충돌" else ""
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
                session.end, plan.checkInFor(session.scheduleId)?.status, session.scheduleId in conflicts, planName = plan.displayName)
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

/** Chip sizes of calendar-prototype: month cells, week columns and the single day column. */
internal enum class ChipSize { Month, Week, Day }

private val PreviewOutline = Color(0xFF496C55)

/**
 * One entry as calendar-prototype draws it: status color or the phone stripes, a darker overlay
 * for past study, a red badge for a conflict notice, and in the timetable a time line. A move
 * preview blinks inside a dashed outline; an entry overlapping it gets a red inset and badge.
 */
@Composable
internal fun CalendarEntryChip(entry: CalendarEntry, date: LocalDate, today: LocalDate,
                               modifier: Modifier, onClick: () -> Unit, lines: Int = 1, size: ChipSize = ChipSize.Month) {
    val pulse = if (entry.preview && calendarAnimationsEnabled(LocalContext.current.contentResolver)) {
        val transition = rememberInfiniteTransition(label = "move preview")
        transition.animateFloat(1f, 0.55f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "move preview alpha").value
    } else 1f
    val corner = if (size == ChipSize.Day) 7.dp else 3.dp
    val shape = RoundedCornerShape(corner)
    val textColor = when {
        entry.phone -> Color(0xFF26262A)
        entry.status == StudyCheckInStatus.Partly -> Color(0xFF473900)
        else -> Color.White
    }
    val warningOverlap = entry.preview && entry.moveOverlap
    Box(modifier
        .drawWithContent {
            drawContent()
            if (entry.spotlight) {
                val inset = (-2).dp.toPx()
                drawRoundRect(Color(0x5573B88D), topLeft = Offset(inset * 2.5f, inset * 2.5f),
                    size = androidx.compose.ui.geometry.Size(this.size.width - 5 * inset, this.size.height - 5 * inset),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner.toPx() + 5.dp.toPx()),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(5.dp.toPx()))
                drawRoundRect(Color(0xFF2B8A57), topLeft = Offset(inset, inset),
                    size = androidx.compose.ui.geometry.Size(this.size.width - 2 * inset, this.size.height - 2 * inset),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner.toPx() + 2.dp.toPx()),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
            }
            if (entry.preview) {
                val inset = (-3).dp.toPx()
                drawRoundRect(if (warningOverlap) CalendarWarning else PreviewOutline,
                    topLeft = Offset(inset, inset), size = androidx.compose.ui.geometry.Size(this.size.width - 2 * inset, this.size.height - 2 * inset),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner.toPx() + 2.dp.toPx()),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(),
                        pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
            }
        }
        .semantics {
            contentDescription = entry.accessibilityLabel() + when {
                entry.preview -> ", ${entry.previewLabel}" + if (entry.moveOverlap) ", 다른 일정과 시간 겹침" else ""
                entry.moveOverlap -> ", 이동 예정 일정과 시간 겹침"
                else -> ""
            }
        }) {
        Box(Modifier.matchParentSize().alpha(pulse).clip(shape)
            .drawWithContent {
                drawRect(entryColor(entry))
                if (entry.phone) {
                    var x = -this.size.height
                    while (x < this.size.width) {
                        drawLine(CalendarPhoneStripe, Offset(x, this.size.height), Offset(x + this.size.height, 0f), 3.dp.toPx())
                        x += 7.dp.toPx()
                    }
                }
                drawContent()
                if (!entry.phone && date < today) drawRect(CalendarPastShade)
                if (entry.moveOverlap && !entry.preview) drawRoundRect(CalendarWarning,
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner.toPx()),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx()))
            }.clickable(onClick = onClick))
        val padding = when (size) {
            ChipSize.Month -> Modifier.padding(horizontal = 3.dp)
            ChipSize.Week -> Modifier.padding(horizontal = 3.dp, vertical = 5.dp)
            ChipSize.Day -> Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
        }
        Column(Modifier.matchParentSize().alpha(pulse).then(padding)
            .padding(end = if (entry.moveOverlap && size != ChipSize.Month) 13.dp else 0.dp)) {
            val titleSize = when (size) { ChipSize.Month -> 9.5.sp; ChipSize.Week -> 10.sp; ChipSize.Day -> 14.sp }
            Text(entry.title, Modifier.fillMaxWidth()
                .then(if (entry.phone) Modifier.background(Color(0xBDF4F4F5), RoundedCornerShape(1.dp)) else Modifier),
                fontSize = titleSize,
                lineHeight = if (size == ChipSize.Month) 19.sp else titleSize * 1.35f, fontWeight = FontWeight.Medium,
                maxLines = if (size == ChipSize.Month) 1 else maxOf(lines, 2), overflow = TextOverflow.Ellipsis,
                color = textColor)
            if (size != ChipSize.Month && !entry.allDay) {
                Text(calendarMoveTimes(entry.start, entry.end), Modifier.padding(top = if (size == ChipSize.Day) 3.dp else 5.dp).alpha(0.8f),
                    fontSize = if (size == ChipSize.Day) 11.sp else 8.sp, lineHeight = if (size == ChipSize.Day) 14.sp else 10.sp,
                    maxLines = 1, overflow = TextOverflow.Clip, color = textColor)
            }
        }
        if (entry.conflict && !entry.moveOverlap) WarningBadge(Modifier.align(Alignment.TopStart).offset((-4).dp, (-7).dp), 13.dp, 10.sp)
        if (entry.moveOverlap) WarningBadge(
            if (size == ChipSize.Month) Modifier.align(Alignment.TopStart).offset((-4).dp, (-7).dp)
            else Modifier.align(Alignment.TopEnd).offset((-2).dp, 2.dp),
            if (size == ChipSize.Month) 13.dp else 16.dp, if (size == ChipSize.Month) 10.sp else 11.sp)
    }
}

/** The prototype's red circular warning with a white rim. */
@Composable
internal fun WarningBadge(modifier: Modifier, diameter: androidx.compose.ui.unit.Dp, fontSize: androidx.compose.ui.unit.TextUnit) {
    Box(modifier.size(diameter).background(Color.White, CircleShape).padding(1.5.dp).background(CalendarWarning, CircleShape),
        contentAlignment = Alignment.Center) {
        Text("!", color = Color.White, fontSize = fontSize, fontWeight = FontWeight.ExtraBold, lineHeight = fontSize)
    }
}
