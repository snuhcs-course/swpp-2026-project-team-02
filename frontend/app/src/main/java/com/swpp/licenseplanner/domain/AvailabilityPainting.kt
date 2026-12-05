package com.swpp.licenseplanner.domain

import java.time.LocalDate
import java.time.LocalTime

enum class AvailabilityBrush { Weekly, Add, Exclude;
    fun next() = entries[(ordinal + 1) % entries.size]
}

/** All editable layers, captured together for one-stroke undo. */
data class AvailabilityPaintState(
    val base: Map<Weekday, DayAvailability>,
    val overrides: Map<LocalDate, Map<Weekday, DayAvailability>>,
    val rest: Map<LocalDate, Map<Weekday, DayAvailability>>,
) {
    fun restore(form: PlanFormState) = form.copy(availability = base, availabilityOverrides = overrides, availabilityRest = rest)
}

fun PlanFormState.paintState() = AvailabilityPaintState(availability, availabilityOverrides, availabilityRest)

/** Minute-precise interval edits; untouched and overnight portions retain their original endpoints. */
internal fun preferenceWindows(windows: List<WindowSpec>, ranges: List<Pair<Int, Int>>, paint: Boolean): List<WindowSpec> {
    if (ranges.isEmpty()) return windows
    var spans = windows.map { it.start.toSecondOfDay() / 60 to it.start.toSecondOfDay() / 60 + it.durationMinutes }
    if (paint) spans = spans + ranges
    else ranges.forEach { (from, until) ->
        spans = spans.flatMap { (a, b) ->
            if (until <= a || b <= from) listOf(a to b)
            else listOfNotNull((a to minOf(b, from)).takeIf { it.first < it.second },
                (maxOf(a, until) to b).takeIf { it.first < it.second })
        }
    }
    val merged = mutableListOf<Pair<Int, Int>>()
    spans.sortedBy { it.first }.forEach { span ->
        val last = merged.lastOrNull()
        if (last != null && span.first <= last.second) merged[merged.lastIndex] = last.first to maxOf(last.second, span.second)
        else merged += span
    }
    return merged.filter { it.first < 1440 }.flatMap { (a, b) ->
        if (b - a <= 1439) listOf(WindowSpec(LocalTime.MIN.plusMinutes(a.toLong()), b - a))
        else listOf(WindowSpec(LocalTime.MIN.plusMinutes(a.toLong()), 1439 - a), WindowSpec(LocalTime.of(23, 59), b - 1439))
    }
}

/** Rest is an independent paint layer, including on empty cells. Resolve it only for scheduling. */
fun PlanFormState.effectivePreferenceOverrides(): Map<LocalDate, Map<Weekday, DayAvailability>> {
    val weeks = availabilityOverrides.keys + availabilityRest.keys + availabilityRest.keys.map { it.minusWeeks(1) }
    val spill = mutableListOf<Pair<LocalDate, WindowSpec>>()
    val resolved = weeks.associateWith { week ->
        val raw = availabilityOverrides[week] ?: availability
        Weekday.entries.associateWith { day ->
            val date = week.plusDays(day.ordinal.toLong())
            val blocks = (0L..1L).flatMap { offset ->
                val d = date.plusDays(offset)
                availabilityRest[StudyAvailability.mondayOf(d)]?.get(Weekday.of(d.dayOfWeek))?.windows().orEmpty().map {
                    val from = it.start.toSecondOfDay() / 60 + offset.toInt() * 1440
                    from to from + it.durationMinutes
                }
            }
            val windows = raw[day]?.windows().orEmpty()
            if (blocks.isEmpty()) raw[day] ?: DayAvailability()
            else {
                var pieces = windows.map { it.start.toSecondOfDay() / 60 to it.start.toSecondOfDay() / 60 + it.durationMinutes }
                blocks.forEach { (a, b) -> pieces = pieces.flatMap { (from, until) ->
                    if (b <= from || until <= a) listOf(from to until)
                    else listOfNotNull((from to minOf(until, a)).takeIf { it.first < it.second },
                        (maxOf(from, b) to until).takeIf { it.first < it.second })
                } }
                pieces.filter { it.first >= 1440 }.forEach { (a, b) ->
                    spill += date.plusDays(1) to WindowSpec(LocalTime.MIN.plusMinutes((a - 1440).toLong()), b - a)
                }
                DayAvailability.of(pieces.filter { it.first < 1440 }.map { (a, b) -> WindowSpec(LocalTime.MIN.plusMinutes(a.toLong()), b - a) })
            }
        }
    }.toMutableMap()
    spill.forEach { (date, window) ->
        val week = StudyAvailability.mondayOf(date)
        val day = Weekday.of(date.dayOfWeek)
        val days = resolved[week] ?: availabilityOverrides[week] ?: availability
        val from = window.start.toSecondOfDay() / 60
        resolved[week] = days + (day to DayAvailability.of(preferenceWindows(days[day]?.windows().orEmpty(), listOf(from to from + window.durationMinutes), true)))
    }
    return resolved
}

fun paintAvailability(form: PlanFormState, week: LocalDate, brush: AvailabilityBrush,
    cells: Map<Weekday, Set<Int>>, paint: Boolean): PlanFormState {
    val valid = cells.mapValues { (_, values) -> values.filter { it in 0..47 }.map { it * 30 to (it + 1) * 30 } }.filterValues { it.isNotEmpty() }
    if (valid.isEmpty()) return form
    fun edit(days: Map<Weekday, DayAvailability>, value: Boolean) = days + valid.mapValues { (day, ranges) ->
        DayAvailability.of(preferenceWindows(days[day]?.windows().orEmpty(), ranges, value))
    }
    var base = form.availability
    var overrides = form.availabilityOverrides
    var rest = form.availabilityRest
    when (brush) {
        AvailabilityBrush.Weekly -> {
            base = edit(base, paint)
            // Base edits must stay red in weeks with prior blue/gray changes too.
            overrides = overrides.mapValues { edit(it.value, paint) }
        }
        AvailabilityBrush.Add -> {
            val raw = overrides[week] ?: base
            val eligible = valid.mapValues { (day, ranges) -> ranges.filter { (a, _) ->
                base[day]?.windows().orEmpty().none { a >= it.start.toSecondOfDay() / 60 && a < it.start.toSecondOfDay() / 60 + it.durationMinutes }
            } }
            val updated = raw + eligible.mapValues { (day, ranges) -> DayAvailability.of(preferenceWindows(raw[day]?.windows().orEmpty(), ranges, paint)) }
            if (updated != raw) overrides = overrides + (week to updated)
        }
        AvailabilityBrush.Exclude -> {
            rest = rest + (week to edit(rest[week] ?: Weekday.entries.associateWith { DayAvailability() }, paint))
            // Erasing legacy exclusions restores those base cells as well.
            if (!paint && week in overrides) {
                val raw = overrides.getValue(week)
                val updated = raw + valid.mapValues { (day, ranges) ->
                    val baseWindows = base[day]?.windows().orEmpty()
                    val restore = ranges.flatMap { (a, b) -> baseWindows.mapNotNull {
                        val from = maxOf(a, it.start.toSecondOfDay() / 60)
                        val until = minOf(b, it.start.toSecondOfDay() / 60 + it.durationMinutes)
                        (from to until).takeIf { from < until }
                    } }
                    DayAvailability.of(preferenceWindows(raw[day]?.windows().orEmpty(), restore, true))
                }
                overrides = overrides + (week to updated)
            }
        }
    }
    if (brush != AvailabilityBrush.Exclude && paint && week in rest) rest = rest + (week to edit(rest.getValue(week), false))
    rest = rest.filterValues { days -> days.values.any { it.windows().isNotEmpty() } }
    return form.copy(availability = base, availabilityOverrides = overrides, availabilityRest = rest)
}
