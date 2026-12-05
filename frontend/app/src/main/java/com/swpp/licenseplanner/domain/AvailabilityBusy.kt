package com.swpp.licenseplanner.domain

import com.swpp.licenseplanner.data.model.ScheduleRow
import java.time.LocalDateTime

/** Local display metadata; only anonymous timing rows are sent to the planner. */
data class AvailabilityBusy(val title: String, val start: LocalDateTime, val end: LocalDateTime)

fun availabilityBusy(phone: List<ScheduleRow>, plans: List<SessionPlan>, hidden: Set<Int>, exclude: Int? = null): List<AvailabilityBusy> =
    PlanGrouping.sessions(phone).map { AvailabilityBusy("휴대폰 일정", it.start, it.end) } +
        plans.filter { it.ordinal !in hidden && it.ordinal != exclude }.flatMap { plan ->
            PlanGrouping.sessions(plan.current.schedules).filterNot { it.isExternal }
                .map { AvailabilityBusy("${it.topic} · ${plan.displayName}", it.start, it.end) }
        }

/** Union half-open busy intervals, clipped to the requested preparation period. */
fun generationBusy(phone: List<ScheduleRow>, plans: List<SessionPlan>, hidden: Set<Int>,
    start: LocalDateTime, end: LocalDateTime, exclude: Int? = null): List<ScheduleRow> {
    val study = availabilityBusy(emptyList(), plans, hidden, exclude)
        .filter { it.start < end && start < it.end }
    // Preserve the established phone import payload when there are no additional study constraints.
    if (study.isEmpty()) return phone
    val intervals = (availabilityBusy(phone, emptyList(), emptySet()) + study).mapNotNull {
        val from = maxOf(start, it.start)
        val until = minOf(end, it.end)
        (from to until).takeIf { until.isAfter(from) }
    }.sortedBy { it.first }
    val merged = mutableListOf<Pair<LocalDateTime, LocalDateTime>>()
    intervals.forEach { interval ->
        val last = merged.lastOrNull()
        if (last != null && !interval.first.isAfter(last.second))
            merged[merged.lastIndex] = last.first to maxOf(last.second, interval.second)
        else merged += interval
    }
    return merged.mapIndexed { index, (from, until) ->
        ScheduleRow((index + 1).toString(), WireDateTime.format(from), WireDateTime.format(until))
    }
}
