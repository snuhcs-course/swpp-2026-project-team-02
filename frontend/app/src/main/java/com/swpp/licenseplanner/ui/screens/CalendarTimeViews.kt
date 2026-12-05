package com.swpp.licenseplanner.ui.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.style.TextAlign
import java.time.LocalDateTime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import com.swpp.licenseplanner.domain.StudyAvailability
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private fun LocalDate.monthDay() = "${monthValue}월 ${dayOfMonth}일"
private fun LocalDate.dayLabel() = "${year}년 ${monthDay()}"

internal fun periodTitle(view: CalendarView, anchor: LocalDate): String = when (view) {
    CalendarView.Year -> "${anchor.year}년"
    CalendarView.Month -> "${anchor.year}년 ${anchor.monthValue}월"
    CalendarView.Week -> view.range(anchor).let { "${it.start.monthDay()} – ${it.endInclusive.monthDay()}" }
    CalendarView.Day -> anchor.dayLabel()
}

@Composable
internal fun CalendarYear(
    year: Int,
    today: LocalDate,
    entries: List<CalendarEntry>,
    exams: Set<LocalDate>,
    scroll: ScrollState,
    modifier: Modifier,
    onMonth: (YearMonth) -> Unit,
    onDay: (LocalDate) -> Unit,
    periodEnd: LocalDate? = exams.maxOrNull(),
) {
    val monthsInYear = remember(year) { miniMonths(year) }
    val datesWithEvents = remember(monthsInYear, entries) {
        monthsInYear.flatMap { (_, days) -> days.filterNotNull() }
            .filterTo(mutableSetOf()) { day -> entries.any { it.covers(day) } }
    }
    // calendar-prototype's year view: three mini months per row; weekends red and blue, today a green
    // circle, an exam date a red ring, and a dot under a date that has entries.
    Column(modifier.verticalScroll(scroll).padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)) {
        monthsInYear.chunked(3).forEach { months ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                months.forEach { (month, days) ->
                    Column(Modifier.weight(1f)) {
                        Text("${month.monthValue}월", Modifier.clickable { onMonth(month) }
                            .semantics { contentDescription = "${year}년 ${month.monthValue}월 보기" }
                            .padding(bottom = 10.dp), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF202124))
                        Row(Modifier.fillMaxWidth().padding(bottom = 5.dp)) {
                            listOf("일", "월", "화", "수", "목", "금", "토").forEachIndexed { index, label ->
                                Text(label, Modifier.weight(1f), fontSize = 8.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    color = when (index) { 0 -> CalendarSunday; 6 -> CalendarSaturday; else -> Color(0xFF999999) })
                            }
                        }
                        days.chunked(7).forEachIndexed { weekIndex, week ->
                            Row(Modifier.fillMaxWidth()) {
                                week.forEachIndexed { dayIndex, day ->
                                    val cell = Modifier.weight(1f).height(19.dp)
                                    if (day == null) Box(cell) else {
                                        fun shaded(index: Int) = days.getOrNull(index)?.let { !isInStudyPeriod(it, today, periodEnd) } == true
                                        val index = weekIndex * 7 + dayIndex
                                        val left = dayIndex == 0 || !shaded(index - 1)
                                        val right = dayIndex == 6 || !shaded(index + 1)
                                        val top = !shaded(index - 7)
                                        val bottom = !shaded(index + 7)
                                        val shadeShape = RoundedCornerShape(
                                            topStart = if (left && top) 4.dp else 0.dp,
                                            topEnd = if (right && top) 4.dp else 0.dp,
                                            bottomEnd = if (right && bottom) 4.dp else 0.dp,
                                            bottomStart = if (left && bottom) 4.dp else 0.dp)
                                        val exam = day in exams
                                        val isToday = day == today
                                        Box(cell.clip(shadeShape).studyPeriodShade(!isInStudyPeriod(day, today, periodEnd)).clickable { onDay(day) }.semantics {
                                            contentDescription = "${day.dayLabel()} 일 보기" + if (exam) ", 시험일" else ""
                                        }, contentAlignment = Alignment.Center) {
                                            Box(Modifier.size(18.dp).clip(CircleShape)
                                                .background(if (isToday) CalendarGreen else Color.Transparent)
                                                .then(if (exam && !isToday) Modifier.border(1.dp, com.swpp.licenseplanner.ui.theme.CalendarExamInk, CircleShape) else Modifier),
                                                contentAlignment = Alignment.Center) {
                                                Text(day.dayOfMonth.toString(), fontSize = 9.sp, lineHeight = 9.sp,
                                                    color = when {
                                                        isToday -> Color.White
                                                        exam -> com.swpp.licenseplanner.ui.theme.CalendarExamInk
                                                        else -> calendarDayColor(day, Color(0xFF202124))
                                                    },
                                                    fontWeight = if (exam || isToday) FontWeight.Bold else FontWeight.Normal)
                                            }
                                            if (day in datesWithEvents) Box(Modifier.align(Alignment.BottomCenter).size(2.dp).clip(CircleShape)
                                                .background(if (exam) com.swpp.licenseplanner.ui.theme.CalendarExamInk else Color(0xFF8F9691)))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                repeat(3 - months.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

private val TimeMuted = Color(0xFF999999)
private val TimeGrid = Color(0xFFEEEEEF)
internal val CalendarSunday = Color(0xFFD94C52)
internal val CalendarSaturday = Color(0xFF4C79B7)
private val CalendarGreen = Color(0xFF2B8A57)
private val NowLine = Color(0xFFDB5259)

/** `2026년 11월 25일 수요일`, as calendar-prototype's long date. */
internal fun calendarLongDate(date: LocalDate): String =
    "${date.year}년 ${date.monthValue}월 ${date.dayOfMonth}일 ${date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.KOREAN)}"

/** The prototype's hour rail: 오전 12, 1 … 11, 오후 12, 1 … 11. */
internal fun calendarHourLabel(hour: Int): String = when (hour) {
    0 -> "오전 12"
    12 -> "오후 12"
    else -> (if (hour < 12) hour else hour - 12).toString()
}

internal fun calendarDayColor(date: LocalDate, default: Color): Color = when (date.dayOfWeek) {
    java.time.DayOfWeek.SUNDAY -> CalendarSunday
    java.time.DayOfWeek.SATURDAY -> CalendarSaturday
    else -> default
}

/**
 * Week or day timetable of calendar-prototype: a caption, weekday headings with today in green,
 * an all-day row for exam dates and all-day events, and a 24-hour grid with the current time.
 * Move previews share the same overlap lanes as existing entries, so both show their final widths.
 */
@Composable
internal fun TimedCalendar(
    range: ClosedRange<LocalDate>,
    today: LocalDate,
    entries: List<CalendarEntry>,
    exams: Set<LocalDate>,
    scroll: ScrollState,
    modifier: Modifier,
    onDay: (LocalDate) -> Unit,
    onEntry: (CalendarEntry) -> Unit,
    move: CalendarMoveState? = null,
    canMove: (CalendarEntry) -> Boolean = { false },
    now: LocalDateTime? = null,
    periodEnd: LocalDate? = exams.maxOrNull(),
    preferredAvailability: StudyAvailability? = null,
    timeScale: Float = 1f,
    onTimeScale: (Float) -> Unit = {},
    onZoomToDay: (LocalDate) -> Unit = onDay,
    onZoomToWeek: (LocalDate) -> Unit = {},
    zoomTransition: CalendarViewZoom? = null,
    onZoomFinished: (CalendarViewZoom) -> Unit = {},
) {
    val dates = remember(range) {
        generateSequence(range.start) { it.plusDays(1).takeIf { next -> next <= range.endInclusive } }.toList()
    }
    val single = dates.size == 1
    val motion = calendarAnimationsEnabled(LocalContext.current.contentResolver)
    val focus = zoomTransition?.date ?: dates.first()
    val displayDates = remember(dates, zoomTransition?.date) {
        if (zoomTransition == null) dates else CalendarView.Week.range(zoomTransition.date).let { week ->
            List(7) { week.start.plusDays(it.toLong()) }
        }
    }
    val zoomProgress by animateFloatAsState(if (zoomTransition?.toDay ?: single) 1f else 0f,
        animationSpec = if (motion) tween(360, easing = FastOutSlowInEasing) else snap(),
        finishedListener = { zoomTransition?.let(onZoomFinished) }, label = "calendar week day zoom")
    val datedEntries = remember(displayDates, entries) { displayDates.associateWith { day -> entries.filter { it.covers(day) } } }
    val rail = 38.dp
    val hourHeight = 60.dp * calendarTimeScale(timeScale)
    val minuteHeight = hourHeight / 60f
    val latestScale by rememberUpdatedState(timeScale)
    val scope = rememberCoroutineScope()
    var zoomScroll by remember { mutableStateOf<Job?>(null) }
    val caption = if (single) calendarLongDate(dates.single())
    else "${dates.first().monthDay()} – ${dates.last().monthDay()}"
    Column(modifier) {
        Text(caption, Modifier.padding(start = 20.dp, top = 3.dp, end = 20.dp, bottom = 12.dp), fontSize = 12.sp, color = Color(0xFF858585))
        CalendarZoomColumns(displayDates, focus, zoomProgress, Modifier.fillMaxWidth().padding(start = rail, end = 9.dp)
            .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))) { date ->
                val left = date == displayDates.first() || isInStudyPeriod(date.minusDays(1), today, periodEnd)
                val right = date == displayDates.last() || isInStudyPeriod(date.plusDays(1), today, periodEnd)
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = if (left) 12.dp else 0.dp,
                    topEnd = if (right) 12.dp else 0.dp)).studyPeriodShade(!isInStudyPeriod(date, today, periodEnd)).clickable(enabled = zoomTransition == null) { onDay(date) }
                    .semantics { contentDescription = "${date.dayLabel()} 일 보기" }.padding(bottom = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.KOREAN), fontSize = 10.sp, color = Color(0xFF888888))
                    Box(Modifier.size(28.dp).background(if (date == today) CalendarGreen else Color.Transparent, CircleShape),
                        contentAlignment = Alignment.Center) {
                        Text(date.dayOfMonth.toString(), fontSize = 17.sp, lineHeight = 17.sp,
                            color = if (date == today) Color.White else calendarDayColor(date, Color(0xFF202124)))
                    }
                }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 27.dp).padding(end = 9.dp)) {
            Text("종일", Modifier.width(rail).padding(vertical = 5.dp), fontSize = 9.sp, color = TimeMuted, textAlign = TextAlign.Center)
            CalendarZoomColumns(displayDates, focus, zoomProgress, Modifier.weight(1f).heightIn(min = 27.dp)) { date ->
                Column(Modifier.fillMaxWidth().heightIn(min = 27.dp)
                    .studyPeriodShade(!isInStudyPeriod(date, today, periodEnd))
                    .padding(horizontal = 1.dp, vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (date in exams) ExamDateTag()
                    datedEntries[date].orEmpty().filter(CalendarEntry::allDay).forEach { entry ->
                        CalendarEntryChip(entry, date, today, Modifier.fillMaxWidth().height(17.dp), onClick = { onEntry(entry) })
                    }
                }
            }
        }
        HorizontalDivider(color = Color(0xFFE8E9EB))
        val density = LocalDensity.current
        if (move != null) move.minutePx = with(density) { hourHeight.toPx() } / 60f
        Row(Modifier.weight(1f).fillMaxWidth().padding(bottom = 8.dp)
            .studyPeriodViewportEdges(displayDates, focus, zoomProgress, today, periodEnd, rail, 9.dp)
            .testTag("calendar-time-grid")
            .then(if (move != null) Modifier.onGloballyPositioned { move.timeViewport = it.boundsInRoot() } else Modifier)
            .calendarTimePinch(move?.dragging != true && zoomTransition == null, { latestScale }, { scroll.value }, !single, dates,
                with(density) { rail.toPx() }, with(density) { 9.dp.toPx() },
                onScale = { next, position ->
                    onTimeScale(next)
                    zoomScroll?.cancel()
                    zoomScroll = scope.launch { withFrameNanos { }; scroll.scrollTo(position) }
                }, onDay = onZoomToDay, onWeek = onZoomToWeek)
            // The viewport already has an 8dp gap above the action area, like month view.
            // Extra scrollable bottom padding made that gap much larger at the end of day.
            .verticalScroll(scroll, enabled = zoomTransition == null).padding(end = 9.dp)) {
            Box(Modifier.width(rail).height(hourHeight * 24)) {
                repeat(24) { hour ->
                    Text(calendarHourLabel(hour),
                        Modifier.align(Alignment.TopEnd).offset(y = hourHeight * hour - 4.dp).padding(end = 5.dp)
                            .testTag("calendar-hour-$hour"),
                        fontSize = 9.sp, lineHeight = 10.sp, color = TimeMuted, maxLines = 1)
                }
            }
            // Round the actual 24:00 content edge as well as the viewport cut-off.
            CalendarZoomColumns(displayDates, focus, zoomProgress, Modifier.weight(1f).height(hourHeight * 24)
                .studyPeriodViewportEdges(displayDates, focus, zoomProgress, today, periodEnd, 0.dp, 0.dp)) { date ->
                val startOfDay = date.atStartOfDay()
                val endOfDay = date.plusDays(1).atStartOfDay()
                val onDate = datedEntries[date].orEmpty().filterNot(CalendarEntry::allDay)
                val preferred = remember(preferredAvailability, date) { calendarPreferredBands(preferredAvailability, date) }
                val intervals = onDate.map { maxOf(startOfDay, it.start) to minOf(endOfDay, it.end) }
                BoxWithConstraints(Modifier.fillMaxWidth().height(hourHeight * 24)
                    .studyPeriodShade(!isInStudyPeriod(date, today, periodEnd)).calendarDropTarget(move, date, timed = true)
                    .semantics {
                        if (preferredAvailability != null) stateDescription = "공부 선호 시간: " +
                            preferred.joinToString { "${it.startMinute / 60}:${(it.startMinute % 60).toString().padStart(2, '0')}–${it.endMinute / 60}:${(it.endMinute % 60).toString().padStart(2, '0')}" }
                    }
                    .drawBehind {
                        val minute = hourHeight.toPx() / 60f
                        for (band in preferred) drawRect(Color(0xFFFBE4E6),
                            Offset(0f, band.startMinute * minute), Size(size.width, (band.endMinute - band.startMinute) * minute))
                        val grid = if (isInStudyPeriod(date, today, periodEnd)) TimeGrid else Color(0xFFC8C9CE)
                        drawLine(grid, Offset(0f, 0f), Offset(0f, size.height), 1.dp.toPx())
                        val hour = hourHeight.toPx()
                        repeat(24) { index ->
                            val y = hour * (index + 1) - 1.dp.toPx() / 2
                            drawLine(grid, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                        }
                    }) {
                    val width = maxWidth
                    val chipSize = if (single) ChipSize.Day else ChipSize.Week
                    // Include the proposed position in the usual layout; paint the preview last.
                    for ((entryIndex, laneIndex, laneCount) in calendarLanes(intervals).sortedBy { onDate[it.entryIndex].preview }) {
                        val entry = onDate[entryIndex]
                        key(entry.planOrdinal, entry.id) {
                        val (start, end) = intervals[entryIndex]
                        val top = minuteHeight * ChronoUnit.MINUTES.between(startOfDay, start).toInt()
                        val height = (minuteHeight * ChronoUnit.MINUTES.between(start, end).toInt() - 2.dp).coerceAtLeast(28.dp)
                        val laneWidth = width / laneCount
                        val left by animateDpAsState(laneWidth * laneIndex + 1.dp,
                            if (motion && zoomTransition == null) tween(180) else snap(), label = "calendar lane position")
                        val chipWidth by animateDpAsState((laneWidth - 2.dp).coerceAtLeast(1.dp),
                            if (motion && zoomTransition == null) tween(180) else snap(), label = "calendar lane width")
                        CalendarEntryChip(entry, date, today, Modifier.offset(x = left, y = top)
                            .width(chipWidth).height(height)
                            .calendarMoveHandle(move, entry, timed = true, enabled = canMove(entry)),
                            onClick = { onEntry(entry) }, lines = 2, size = chipSize)
                        }
                    }
                    if (now != null && now.toLocalDate() == date) {
                        val y = minuteHeight * ChronoUnit.MINUTES.between(startOfDay, now).toInt()
                        Box(Modifier.offset(y = y).fillMaxWidth().height(1.dp).background(NowLine))
                        Box(Modifier.offset(x = (-3).dp, y = y - 2.dp).size(5.dp).background(NowLine, CircleShape))
                    }
                }
            }
        }
    }
}

@Composable
internal fun ExamDateTag(modifier: Modifier = Modifier, monthChip: Boolean = false, bottomGap: androidx.compose.ui.unit.Dp = 3.dp) {
    if (monthChip) {
        Box(modifier.fillMaxWidth().padding(bottom = bottomGap)
            .height((19 * LocalDensity.current.fontScale).dp)
            .background(com.swpp.licenseplanner.ui.theme.CalendarExamFill, RoundedCornerShape(3.dp)), contentAlignment = Alignment.Center) {
            Text("시험일", fontSize = 9.5.sp, lineHeight = 19.sp, color = com.swpp.licenseplanner.ui.theme.CalendarExamInk,
                fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        return
    }
    Text("시험일", modifier.fillMaxWidth().padding(bottom = 3.dp).background(com.swpp.licenseplanner.ui.theme.CalendarExamFill, RoundedCornerShape(4.dp)),
        fontSize = 10.sp, lineHeight = 15.sp, color = com.swpp.licenseplanner.ui.theme.CalendarExamInk, fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center, maxLines = 1)
}
