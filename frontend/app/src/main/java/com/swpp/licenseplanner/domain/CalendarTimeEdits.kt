package com.swpp.licenseplanner.domain

import java.time.Duration
import java.time.LocalDateTime

data class CalendarTimeEdit(val ordinal: Int, val scheduleId: String, val start: LocalDateTime)
data class CalendarTimeApplyResult(val applied: Boolean, val message: String? = null, val needsConsent: Boolean = false,
    val apiError: com.swpp.licenseplanner.data.ApiError? = null)

/** Apply all destinations together, allowing swaps without an intermediate overlapping plan. */
internal fun plansAfterTimeEdits(plans: List<SessionPlan>, edits: List<CalendarTimeEdit>): List<SessionPlan> {
    val destinations = edits.associateBy { it.ordinal to it.scheduleId }
    return plans.map { plan ->
        val rows = plan.current.schedules.map { row ->
            val edit = destinations[plan.ordinal to row.scheduleId] ?: return@map row
            val start = requireNotNull(WireDateTime.parseOrNull(row.startDate))
            val end = requireNotNull(WireDateTime.parseOrNull(row.endDate))
            row.copy(startDate = WireDateTime.format(edit.start), endDate = WireDateTime.format(edit.start.plus(Duration.between(start, end))))
        }
        if (rows == plan.current.schedules) plan else plan.copy(current = plan.current.copy(schedules = rows))
    }
}

/** A plan may use another plan's old slot only after that plan has released it. */
internal fun calendarTimeCommitOrder(plans: List<SessionPlan>, edits: List<CalendarTimeEdit>): List<Int>? {
    val touched = edits.map { it.ordinal }.toSet()
    if (plans.filter { it.ordinal in touched }.all { it.isDemo }) return touched.sorted()
    val keys = edits.map { it.ordinal to it.scheduleId }.toSet()
    val originals = plans.flatMap { owner -> PlanGrouping.sessions(owner.current.schedules).map { Triple(owner.ordinal, it.scheduleId, it) } }
    val dependencies = touched.associateWith { mutableSetOf<Int>() }
    for (edit in edits) {
        val own = originals.firstOrNull { it.first == edit.ordinal && it.second == edit.scheduleId }?.third ?: return null
        val end = edit.start.plusMinutes(own.durationMinutes)
        originals.filter { it.first != edit.ordinal && (it.first to it.second) in keys && it.third.start < end && it.third.end > edit.start }
            .forEach { dependencies.getValue(edit.ordinal) += it.first }
    }
    val order = mutableListOf<Int>()
    while (order.size < touched.size) {
        val next = touched.sorted().firstOrNull { it !in order && dependencies.getValue(it).all { before -> before in order } } ?: return null
        order += next
    }
    return order
}
