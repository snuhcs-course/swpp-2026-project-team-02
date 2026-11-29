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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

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
) {
    val monthsInYear = remember(year) { miniMonths(year) }
    val datesWithEvents = remember(monthsInYear, entries) {
        monthsInYear.flatMap { (_, days) -> days.filterNotNull() }
            .filterTo(mutableSetOf()) { day -> entries.any { it.covers(day) } }
    }
    Column(modifier.verticalScroll(scroll).padding(10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        monthsInYear.chunked(2).forEach { months ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                months.forEach { (month, days) ->
                    Column(Modifier.weight(1f)) {
                        Text("${month.monthValue}월", Modifier.fillMaxWidth().clickable { onMonth(month) }
                            .semantics { contentDescription = "${year}년 ${month.monthValue}월 보기" }
                            .padding(5.dp), fontWeight = FontWeight.SemiBold)
                        days.chunked(7).forEach { week ->
                            Row(Modifier.fillMaxWidth()) {
                                week.forEach { day ->
                                    val cell = Modifier.weight(1f).height(30.dp)
                                    if (day == null) Box(cell) else Box(
                                        cell.clickable { onDay(day) }.semantics {
                                            contentDescription = "${day.dayLabel()} 일 보기" + if (day in exams) ", 시험일" else ""
                                        },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(day.dayOfMonth.toString(), fontSize = 11.sp,
                                            color = if (day in exams) Color(0xFFB52E3C) else Color(0xFF202124),
                                            fontWeight = if (day == today || day in datesWithEvents) FontWeight.Bold else FontWeight.Normal)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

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
) {
    val dates = remember(range) {
        generateSequence(range.start) { it.plusDays(1).takeIf { next -> next <= range.endInclusive } }.toList()
    }
    val datedEntries = remember(dates, entries) { dates.associateWith { day -> entries.filter { it.covers(day) } } }
    val rail = 38.dp
    val hourHeight = 60.dp
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(start = rail)) {
            dates.forEach { date ->
                Column(Modifier.weight(1f).clickable { onDay(date) }
                    .semantics { contentDescription = "${date.dayLabel()} 일 보기" }.padding(vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(date.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.KOREAN), fontSize = 11.sp)
                    Text(date.dayOfMonth.toString(), fontWeight = if (date == today) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
        if (dates.any { it in exams || datedEntries[it].orEmpty().any(CalendarEntry::allDay) }) {
            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                Text("종일", Modifier.width(rail).padding(start = 3.dp), fontSize = 10.sp)
                dates.forEach { date ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (date in exams) ExamDateTag()
                        datedEntries[date].orEmpty().filter(CalendarEntry::allDay).forEach { entry ->
                            CalendarEntryChip(entry, date, today, Modifier.fillMaxWidth(), onClick = { onEntry(entry) })
                        }
                    }
                }
            }
        }
        val density = LocalDensity.current
        if (move != null) move.minutePx = with(density) { hourHeight.toPx() } / 60f
        Row(Modifier.weight(1f).fillMaxWidth().testTag("calendar-time-grid")
            .then(if (move != null) Modifier.onGloballyPositioned { move.timeViewport = it.boundsInRoot() } else Modifier)
            .verticalScroll(scroll)) {
            Column(Modifier.width(rail)) {
                repeat(24) { hour ->
                    Text(hour.toString().padStart(2, '0') + ":00", Modifier.height(hourHeight).padding(start = 3.dp),
                        fontSize = 9.sp, color = Color(0xFF777E79))
                }
            }
            dates.forEach { date ->
                val startOfDay = date.atStartOfDay()
                val endOfDay = date.plusDays(1).atStartOfDay()
                val onDate = datedEntries[date].orEmpty().filterNot(CalendarEntry::allDay)
                val intervals = onDate.map { maxOf(startOfDay, it.start) to minOf(endOfDay, it.end) }
                BoxWithConstraints(Modifier.weight(1f).height(hourHeight * 24).calendarDropTarget(move, date, timed = true)) {
                    val width = maxWidth
                    Column(Modifier.fillMaxWidth()) {
                        repeat(24) {
                            Box(Modifier.height(hourHeight).fillMaxWidth()) {
                                HorizontalDivider(color = Color(0xFFE9EBEA))
                            }
                        }
                    }
                    for ((entryIndex, laneIndex, laneCount) in calendarLanes(intervals)) {
                        val entry = onDate[entryIndex]
                        val (start, end) = intervals[entryIndex]
                        val top = ChronoUnit.MINUTES.between(startOfDay, start).toInt().dp
                        val height = ChronoUnit.MINUTES.between(start, end).toInt().dp
                        val laneWidth = width / laneCount
                        CalendarEntryChip(entry, date, today, Modifier.offset(x = laneWidth * laneIndex, y = top)
                            .width(laneWidth).height(height).padding(end = 1.dp)
                            .calendarMoveHandle(move, entry, timed = true, enabled = canMove(entry)),
                            onClick = { onEntry(entry) }, lines = 2)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ExamDateTag(modifier: Modifier = Modifier) {
    Text("시험일", modifier.fillMaxWidth().background(Color(0xFFFFE7E9), RoundedCornerShape(4.dp))
        .padding(horizontal = 2.dp, vertical = 1.dp), fontSize = 9.sp, color = Color(0xFFB52E3C), maxLines = 1)
}
