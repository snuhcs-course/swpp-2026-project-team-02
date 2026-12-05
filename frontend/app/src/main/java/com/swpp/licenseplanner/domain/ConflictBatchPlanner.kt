package com.swpp.licenseplanner.domain

import com.swpp.licenseplanner.data.AvailabilityWire
import com.swpp.licenseplanner.data.CalendarOccurrence
import java.time.Duration
import java.time.LocalDateTime

data class ConflictBatchPlacement(val edits: List<CalendarTimeEdit> = emptyList(), val error: String? = null, val related: Int = 0,
    val unresolved: Set<Pair<Int, String>> = emptySet())

/** Pure proposal: does not change rows or records. Every proposed slot is reserved for later rows. */
object ConflictBatchPlanner {
    private data class Unit(val plan: SessionPlan, val rows: List<PlanSession>, val windows: StudyAvailability,
        val preparation: LocalDateTime, val exam: LocalDateTime) {
        val start = rows.minOf { it.start }
        val end = rows.maxOf { it.end }
        val duration = Duration.between(start, end).toMinutes().toInt()
        val capacity = windows.base.values.flatten().sumOf { it.durationMinutes }
    }

    fun propose(plans: List<SessionPlan>, targets: Set<Pair<Int, String>>, phone: List<CalendarOccurrence>,
        now: LocalDateTime, onProgress: (Int, Int) -> kotlin.Unit = { _, _ -> }): ConflictBatchPlacement {
        val currentTargets = targets.filterTo(mutableSetOf()) { (ordinal, id) ->
            plans.firstOrNull { it.ordinal == ordinal }?.let { owner ->
                PlanGrouping.sessions(owner.current.schedules).firstOrNull { it.scheduleId == id }?.end?.let { it > now }
            } != false
        }
        if (currentTargets.isEmpty()) { onProgress(0, 0); return ConflictBatchPlacement() }
        val all = plans.associate { it.ordinal to PlanGrouping.sessions(it.current.schedules) }
        if (currentTargets.any { (ordinal, id) -> all[ordinal]?.none { it.scheduleId == id && !it.isExternal } != false })
            return ConflictBatchPlacement(error = "충돌 일정이 바뀌었어요. 목록을 다시 확인해 주세요.")
        fun units(groupRuns: Boolean): List<Unit>? = plans.flatMap { plan ->
            val rows = all.getValue(plan.ordinal).filterNot { it.isExternal }
            val selected = rows.filter { (plan.ordinal to it.scheduleId) in currentTargets }
            if (selected.isEmpty()) emptyList() else {
                if (!plan.canAdjust) return@flatMap emptyList()
                val windows = AvailabilityWire.context(plan.original) ?: return@flatMap emptyList()
                val preparation = WireDateTime.parseOrNull(plan.original.preparationStart) ?: return@flatMap emptyList()
                val exam = WireDateTime.parseOrNull(plan.original.examDate) ?: return@flatMap emptyList()
                val groups = if (!groupRuns) selected.map { listOf(it) } else StudySessions.runs(rows)
                    .filter { run -> selected.any { run.start <= it.start && it.end <= run.end } }
                    .map { run -> rows.filter { run.start <= it.start && it.end <= run.end } }
                groups.map { group -> Unit(plan, group, windows, preparation, exam) }
            }
        }
        val passBudget = currentTargets.size * (currentTargets.size + 1)
        val total = passBudget * 6
        var processed = 0
        onProgress(0, total)
        fun attempt(units: List<Unit>, strategy: Int): ConflictBatchPlacement {
            val edits = mutableListOf<CalendarTimeEdit>()
            val ordered = when (strategy) {
                1 -> units.sortedWith(compareBy<Unit> { it.capacity }.thenBy { it.exam }.thenByDescending { it.duration }.thenBy { it.plan.ordinal })
                2 -> units.sortedWith(compareBy<Unit> { it.duration }.thenBy { it.exam }.thenBy { it.plan.ordinal })
                else -> units.sortedWith(compareBy<Unit> { it.exam }.thenBy { it.capacity }.thenByDescending { it.duration }.thenBy { it.start }.thenBy { it.plan.ordinal })
            }
            val attemptStart = processed
            val pending = ordered.toMutableList()
            var changed: Boolean
            do {
            changed = false
            val iterator = pending.iterator()
            while (iterator.hasNext()) {
                val unit = iterator.next()
                val keys = unit.rows.map { unit.plan.ordinal to it.scheduleId }.toSet()
                val targetKeys = keys.intersect(currentTargets)
                fun place(): Boolean {
                    if (unit.duration <= 0 || unit.rows.any { it.start < now && unit.plan.checkInFor(it.scheduleId) == null }) return false
                    // Keep all unresolved originals occupied. A failed row never becomes a free slot.
                    val current = plansAfterTimeEdits(plans, edits)
                    val blocked = current.flatMap { owner -> PlanGrouping.sessions(owner.current.schedules)
                        .filter { (owner.ordinal to it.scheduleId) !in keys }.map { StudyInterval(it.start, it.end) } } +
                        phone.map { StudyInterval(it.start, it.end) }
                    val reportedOnly = unit.rows.all { unit.plan.checkInFor(it.scheduleId) != null }
                    val lower = maxOf(unit.preparation, if (reportedOnly) unit.start.toLocalDate().atStartOfDay() else FreeTime.roundUp10(now.plusMinutes(1)))
                    fun valid(start: LocalDateTime): Boolean {
                        val proposed = unit.rows.map { row -> CalendarTimeEdit(unit.plan.ordinal, row.scheduleId,
                            start.plus(Duration.between(unit.start, row.start))) }
                        if (!unit.rows.all { row ->
                            val from = proposed.single { it.scheduleId == row.scheduleId }.start
                            val until = from.plusMinutes(row.durationMinutes)
                            from >= unit.preparation && until <= unit.exam &&
                                (if (unit.plan.checkInFor(row.scheduleId) != null) from.toLocalDate() == row.start.toLocalDate() else from >= now) &&
                                unit.windows.fitsOneWindow(from, until)
                        }) return false
                        val combined = edits.filterNot { (it.ordinal to it.scheduleId) in keys } + proposed
                        if (calendarTimeCommitOrder(plans, combined) == null) return false
                        val candidate = plansAfterTimeEdits(plans, combined).single { it.ordinal == unit.plan.ordinal }
                        return StudySessions.keepsSessions(PlanGrouping.sessions(candidate.current.schedules),
                            combined.filter { it.ordinal == unit.plan.ordinal }.map { it.scheduleId }.toSet(), all.getValue(unit.plan.ordinal), now)
                    }
                    val originalFree = unit.start >= lower && blocked.none { it.overlaps(unit.start, unit.end) } && valid(unit.start)
                    val start = if (originalFree) unit.start else {
                        val band = FreeTime.band(unit.windows) ?: return false
                        FreeTime.earliestStart(band, blocked, lower, unit.duration, unit.exam, lower.toLocalDate(),
                            if (reportedOnly) unit.end.toLocalDate() else unit.exam.toLocalDate(), blocked.map { it.end }, ::valid) ?: return false
                    }
                    edits.removeAll { (it.ordinal to it.scheduleId) in keys }
                    unit.rows.forEach { row ->
                        val next = start.plus(Duration.between(unit.start, row.start))
                        if (next != row.start) edits += CalendarTimeEdit(unit.plan.ordinal, row.scheduleId, next)
                    }
                    return true
                }
                if (place()) { iterator.remove(); changed = true }
                processed += targetKeys.size
                onProgress(processed, total)
            }
            // Successful moves free their old intervals for previously blocked rows.
            } while (changed && pending.isNotEmpty())
            processed = attemptStart + passBudget
            onProgress(processed, total)
            // A skipped original can become free after another row moves away. Only the final
            // proposed intervals decide whether it still conflicts.
            val remaining = unresolved(plansAfterTimeEdits(plans, edits), currentTargets, phone, now)
            return ConflictBatchPlacement(edits, related = edits.count { (it.ordinal to it.scheduleId) !in currentTargets }, unresolved = remaining)
        }
        var best: ConflictBatchPlacement? = null
        for (groupRuns in listOf(false, true)) {
            val candidates = units(groupRuns).orEmpty()
            for (strategy in 0..2) {
                val result = attempt(candidates, strategy)
                if (best == null || result.unresolved.size < best.unresolved.size ||
                    (result.unresolved.size == best.unresolved.size && result.edits.size < best.edits.size)) best = result
            }
        }
        onProgress(total, total)
        return best ?: ConflictBatchPlacement(unresolved = currentTargets)
    }

    /** Remaining target overlaps in the staged calendar, including untouched/unplaceable rows. */
    fun unresolved(plans: List<SessionPlan>, targets: Set<Pair<Int, String>>, phone: List<CalendarOccurrence>, now: LocalDateTime = LocalDateTime.MIN): Set<Pair<Int, String>> {
        val rows = plans.flatMap { owner -> PlanGrouping.sessions(owner.current.schedules).map { (owner.ordinal to it.scheduleId) to it } }
        return targets.filterTo(mutableSetOf()) { key ->
            val row = rows.firstOrNull { it.first == key }?.second ?: return@filterTo true
            row.end > now && (rows.any { (otherKey, other) -> otherKey != key && other.end > now && other.start < row.end && other.end > row.start } ||
                phone.any { it.end > now && it.start < row.end && it.end > row.start })
        }
    }
}
