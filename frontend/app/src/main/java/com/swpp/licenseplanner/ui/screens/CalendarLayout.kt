package com.swpp.licenseplanner.ui.screens

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Month
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters.previousOrSame

internal enum class CalendarView(val label: String) {
    Year("년"), Month("월"), Week("주"), Day("일");

    fun range(anchor: LocalDate): ClosedRange<LocalDate> = when (this) {
        Year -> anchor.withDayOfYear(1)..anchor.withDayOfYear(anchor.lengthOfYear())
        Month -> YearMonth.from(anchor).let { it.atDay(1)..it.atEndOfMonth() }
        // Sunday to Saturday, like the month grid and calendar-prototype.
        Week -> anchor.with(previousOrSame(DayOfWeek.SUNDAY)).let { it..it.plusDays(6) }
        Day -> anchor..anchor
    }

    fun page(anchor: LocalDate, periods: Long): LocalDate = when (this) {
        Year -> anchor.plusYears(periods)
        Month -> anchor.plusMonths(periods)
        Week -> anchor.plusWeeks(periods)
        Day -> anchor.plusDays(periods)
    }
}

internal fun calendarDays(month: YearMonth): List<LocalDate> {
    val first = month.atDay(1)
    val leading = first.dayOfWeek.value % 7
    val count = ((leading + month.lengthOfMonth() + 6) / 7) * 7
    return List(count) { first.plusDays((it - leading).toLong()) }
}

internal fun miniMonths(year: Int): List<Pair<YearMonth, List<LocalDate?>>> = Month.values().map { month ->
    val yearMonth = YearMonth.of(year, month)
    yearMonth to calendarDays(yearMonth).map { date -> date.takeIf { it.month == month } }
}

internal data class CalendarLane(val entryIndex: Int, val laneIndex: Int, val laneCount: Int)

/** Place intersecting entries side by side, reusing a lane after its entry ends. */
internal fun calendarLanes(entries: List<Pair<LocalDateTime, LocalDateTime>>): List<CalendarLane> {
    val sorted = entries.withIndex().sortedWith(compareBy({ it.value.first }, { it.value.second }))
    val result = mutableListOf<CalendarLane>()
    val group = mutableListOf<Pair<Int, Int>>()
    val laneEnds = mutableListOf<LocalDateTime>()
    var groupEnd: LocalDateTime? = null

    fun finishGroup() {
        group.mapTo(result) { (entry, lane) -> CalendarLane(entry, lane, laneEnds.size) }
        group.clear()
        laneEnds.clear()
    }

    for ((index, interval) in sorted) {
        val (start, end) = interval
        if (groupEnd?.let { start >= it } == true) {
            finishGroup()
            groupEnd = null
        }
        val freeLane = laneEnds.indexOfFirst { it <= start }
        val lane = if (freeLane >= 0) {
            laneEnds[freeLane] = end
            freeLane
        } else {
            laneEnds.add(end)
            laneEnds.lastIndex
        }
        group += index to lane
        groupEnd = maxOf(groupEnd ?: end, end)
    }
    finishGroup()
    return result
}

/** Focus ordinary timeline navigation on the earliest visible timed event, with an hour of context. */
internal fun calendarInitialTimeMinute(range: ClosedRange<LocalDate>, entries: List<CalendarEntry>, now: LocalDateTime): Int {
    val firstMinute = entries.asSequence().filter { !it.allDay }.flatMap { entry ->
        generateSequence(range.start) { it.plusDays(1).takeIf { day -> day <= range.endInclusive } }
            .filter(entry::covers).map { day ->
                if (entry.start.toLocalDate() < day) 0 else entry.start.hour * 60 + entry.start.minute
            }
    }.minOrNull()
    if (firstMinute != null) return (firstMinute - 60).coerceAtLeast(0)
    return if (now.toLocalDate() in range) (now.hour * 60 + now.minute - 60).coerceAtLeast(0) else 9 * 60
}
