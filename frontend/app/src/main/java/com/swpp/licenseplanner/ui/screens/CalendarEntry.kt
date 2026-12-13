package com.swpp.licenseplanner.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Constraints
import com.swpp.licenseplanner.data.CalendarDisplayEvent
import com.swpp.licenseplanner.domain.PlanGrouping
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.StudyCheckInStatus
import com.swpp.licenseplanner.ui.NoticePhase
import com.swpp.licenseplanner.ui.PlanConflictNotice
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
    /** Recorded percentage; a null value falls back to the status for unsaved samples. */
    val percent: Int? = null,
    /** A staged time change; remains in the normal timetable lanes while blinking. */
    val staged: Boolean = false,
    val blocksTime: Boolean = true,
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
    now: LocalDateTime = LocalDateTime.MIN,
): List<CalendarEntry> {
    val study = plans.flatMap { plan ->
        val conflicts = notices[plan.ordinal]?.takeIf { it.phase == NoticePhase.Checked && it.source.current == plan.current }
            ?.conflicts?.matches?.filter { it.target.interval.end > now && it.occurrence.end > now }?.mapTo(mutableSetOf()) { it.target.scheduleId }.orEmpty()
        PlanGrouping.sessions(plan.current.schedules).filterNot { it.isExternal }.map { session ->
            CalendarEntry(plan.ordinal, session.scheduleId, session.topic.ifBlank { "학습 일정" }, session.start,
                session.end, plan.checkInFor(session.scheduleId)?.status, session.scheduleId in conflicts, planName = plan.displayName,
                percent = plan.checkInFor(session.scheduleId)?.percent)
        }
    }
    return (study + phone.map { CalendarEntry(null, it.key, it.title, it.start, it.end, allDay = it.allDay, blocksTime = it.blocksTime) })
        .sortedWith(compareBy({ it.start }, { it.planOrdinal }, { it.id }))
}

internal fun entryColor(entry: CalendarEntry): Color = when {
    entry.phone -> CalendarPhoneFill
    entry.status == StudyCheckInStatus.Done -> CalendarStudyDone
    entry.status == StudyCheckInStatus.Partly -> CalendarStudyPartly
    entry.status == StudyCheckInStatus.Missed -> CalendarStudyMissed
    else -> CalendarStudyUnreported
}

internal fun entryProgressPercent(entry: CalendarEntry): Int = when (entry.status) {
    StudyCheckInStatus.Done -> 100
    StudyCheckInStatus.Partly -> (entry.percent ?: 50).coerceIn(0, 100)
    StudyCheckInStatus.Missed, null -> 0
}

internal fun calendarStudyInk(status: StudyCheckInStatus?, past: Boolean = false): Color {
    val key = when (status) {
        StudyCheckInStatus.Done -> com.swpp.licenseplanner.ui.theme.ScheduleColor.Done
        StudyCheckInStatus.Partly -> com.swpp.licenseplanner.ui.theme.ScheduleColor.Partly
        StudyCheckInStatus.Missed -> com.swpp.licenseplanner.ui.theme.ScheduleColor.Missed
        null -> com.swpp.licenseplanner.ui.theme.ScheduleColor.Unknown
    }
    if (key in com.swpp.licenseplanner.ui.theme.ScheduleColors.overrides) {
        val custom = com.swpp.licenseplanner.ui.theme.ScheduleColors.color(key)
        val readable = if (custom.luminance() > .5f) androidx.compose.ui.graphics.lerp(custom, Color.Black, .4f) else custom
        return if (past) androidx.compose.ui.graphics.lerp(readable, Color.Black, .25f) else readable
    }
    return when (status) {
    StudyCheckInStatus.Done -> if (past) Color(0xFF2D7448) else Color(0xFF348553)
    StudyCheckInStatus.Partly -> if (past) Color(0xFF8D6913) else Color(0xFFA57C16)
    StudyCheckInStatus.Missed -> if (past) Color(0xFFAD444C) else Color(0xFFC84F58)
    null -> if (past) Color(0xFF45484E) else Color(0xFF55585F)
}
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
                               modifier: Modifier, onClick: () -> Unit, size: ChipSize = ChipSize.Month,
                               compactFraction: Float = 0f) {
    val motion = calendarAnimationsEnabled(LocalContext.current.contentResolver)
    val fill = animateFloatAsState(entryProgressPercent(entry) / 100f,
        animationSpec = if (motion) tween(240) else snap(), label = "schedule progress fill").value
    val pulse = if ((entry.preview || entry.staged) && motion) {
        val transition = rememberInfiniteTransition(label = "move preview")
        transition.animateFloat(1f, 0.55f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "move preview alpha").value
    } else 1f
    val corner = if (size == ChipSize.Day) 7.dp else 3.dp
    val shape = RoundedCornerShape(corner)
    val textColor = when {
        entry.phone -> if (CalendarPhoneFill.luminance() < .4f) Color.White else Color(0xFF26262A)
        else -> calendarStudyInk(entry.status, date < today)
    }
    val warningOverlap = entry.preview && entry.moveOverlap
    BoxWithConstraints(modifier
        .clickable(onClick = onClick)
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
            if (entry.preview || entry.staged) {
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
                entry.staged -> ", 시간 수정 예정"
                entry.moveOverlap -> ", 이동 예정 일정과 시간 겹침"
                else -> ""
            }
        }) {
        Box(Modifier.matchParentSize().alpha(pulse).clip(shape)
            .drawWithContent {
                drawRect(if (entry.phone) entryColor(entry) else Color.White)
                if (entry.phone) {
                    var x = -this.size.height
                    while (x < this.size.width) {
                        drawLine(CalendarPhoneStripe, Offset(x, this.size.height), Offset(x + this.size.height, 0f), 3.dp.toPx())
                        x += 7.dp.toPx()
                    }
                } else {
                    val width = this.size.width * fill
                    if (width > 0f) drawRect(textColor.copy(alpha = .24f),
                        topLeft = Offset(this.size.width - width, 0f),
                        size = androidx.compose.ui.geometry.Size(width, this.size.height))
                    val stroke = 1.dp.toPx()
                    drawRoundRect(textColor, topLeft = Offset(stroke / 2, stroke / 2),
                        size = androidx.compose.ui.geometry.Size((this.size.width - stroke).coerceAtLeast(0f),
                            (this.size.height - stroke).coerceAtLeast(0f)),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius((corner.toPx() - stroke / 2).coerceAtLeast(0f)),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
                }
                drawContent()
                if (entry.moveOverlap && !entry.preview) drawRoundRect(CalendarWarning,
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner.toPx()),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx()))
            })
        val titleSize = when (size) { ChipSize.Month -> 9.5.sp; ChipSize.Week -> 10.sp; ChipSize.Day -> 14.sp }
        val lineHeight = with(LocalDensity.current) { (titleSize * 1.35f).toDp() }
        val verticalSpace = ((maxHeight - lineHeight) / 2).coerceAtLeast(0.dp)
        val padding = when (size) {
            ChipSize.Month -> Modifier.padding(horizontal = 3.dp)
            ChipSize.Week -> Modifier.padding(horizontal = 3.dp, vertical = minOf(5.dp, verticalSpace))
            ChipSize.Day -> Modifier.padding(horizontal = 12.dp, vertical = minOf(10.dp, verticalSpace))
        }
        Column(Modifier.matchParentSize().clipToBounds().alpha(pulse * (1f - compactFraction)).then(padding)
            .padding(end = if (entry.moveOverlap && size != ChipSize.Month) 13.dp else 0.dp)) {
            val titleModifier = Modifier.fillMaxWidth()
                .then(if (entry.phone) Modifier.background(Color(0xBDF4F4F5), RoundedCornerShape(1.dp)) else Modifier)
            if (size == ChipSize.Month) {
                Text(entry.title, titleModifier, fontSize = titleSize, lineHeight = 19.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, color = textColor)
            } else {
                val measurer = rememberTextMeasurer()
                val style = LocalTextStyle.current.merge(TextStyle(fontSize = titleSize,
                    lineHeight = titleSize * 1.35f, fontWeight = FontWeight.Medium))
                // Keep wrapping complete lines, but always draw a title even in a short slot.
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val titleConstraints = Constraints(maxWidth = constraints.maxWidth)
                    val wrapped = measurer.measure(entry.title, style = style, constraints = titleConstraints)
                    val completeLines = (0 until wrapped.lineCount)
                        .takeWhile { wrapped.getLineBottom(it) <= constraints.maxHeight }.size
                    // Prefer complete lines without growing the time-based event bounds.
                    val shown = fittingTitleLines(completeLines) { count ->
                        measurer.measure(entry.title, style = style, maxLines = count, overflow = TextOverflow.Ellipsis,
                            constraints = titleConstraints).size.height <= constraints.maxHeight
                    }
                    Text(entry.title, titleModifier.wrapContentHeight(Alignment.CenterVertically, unbounded = true),
                        style = style, maxLines = shown,
                        overflow = TextOverflow.Ellipsis, color = textColor)
                }
            }
        }
        val compactBadge = (13 - 6 * compactFraction).dp
        if (entry.conflict && !entry.moveOverlap) WarningBadge(Modifier.align(Alignment.TopStart)
            .offset((-4 + 2 * compactFraction).dp, (-7 + 4 * compactFraction).dp), compactBadge)
        if (entry.moveOverlap) WarningBadge(
            if (size == ChipSize.Month) Modifier.align(Alignment.TopStart)
                .offset((-4 + 2 * compactFraction).dp, (-7 + 4 * compactFraction).dp)
            else Modifier.align(Alignment.TopEnd).offset((-2).dp, 2.dp),
            if (size == ChipSize.Month) compactBadge else 16.dp)
    }
}

/**
 * The most title lines, from [maxLines] down to one, whose ellipsized text [fits] the entry;
 * Always retain one line in short slots; the chip clips the text to its actual time bounds.
 */
internal fun fittingTitleLines(maxLines: Int, fits: (Int) -> Boolean): Int =
    (maxLines downTo 1).firstOrNull(fits) ?: 1

/** The prototype's red circular warning with a white rim. */
@Composable
internal fun WarningBadge(modifier: Modifier, diameter: androidx.compose.ui.unit.Dp) {
    Canvas(modifier.requiredSize(diameter)) {
        val d = size.minDimension
        drawCircle(Color.White, radius = d / 2)
        drawCircle(CalendarWarning, radius = d * .39f)
        drawLine(Color.White, Offset(center.x, center.y - d * .24f), Offset(center.x, center.y + d * .01f),
            strokeWidth = d * .12f, cap = StrokeCap.Round)
        drawCircle(Color.White, radius = d * .06f, center = Offset(center.x, center.y + d * .20f))
    }
}
