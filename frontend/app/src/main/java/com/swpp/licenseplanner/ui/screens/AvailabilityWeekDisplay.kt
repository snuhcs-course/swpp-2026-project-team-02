package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.domain.*
import java.time.LocalDate

/** Presentation order only; wire weekdays and override keys keep their Monday-based identity. */
internal val availabilityDisplayDays = listOf(Weekday.SUNDAY) + Weekday.entries.filter { it != Weekday.SUNDAY }
internal fun availabilitySunday(date: LocalDate): LocalDate = date.minusDays((date.dayOfWeek.value % 7).toLong())
internal fun availabilityDisplayDate(sunday: LocalDate, day: Weekday): LocalDate =
    sunday.plusDays(availabilityDisplayDays.indexOf(day).toLong())

internal fun availabilityDisplayWeeks(form: PlanFormState): List<LocalDate> {
    if (form.studyWeeks.isEmpty()) return emptyList()
    val last = availabilitySunday(requireNotNull(form.examDate).minusDays(1))
    return generateSequence(availabilitySunday(form.preparationStart)) { it.plusWeeks(1) }
        .takeWhile { it <= last }.toList()
}

/** A displayed Sunday–Saturday week can touch two stored Monday-based weeks. */
internal fun availabilityStrokeWeeks(form: PlanFormState, sunday: LocalDate,
                                    cells: Map<Weekday, Set<Int>>, brush: AvailabilityBrush): Map<LocalDate, Map<Weekday, Set<Int>>> =
    cells.entries.groupBy {
        val stored = StudyAvailability.mondayOf(availabilityDisplayDate(sunday, it.key))
        if (brush == AvailabilityBrush.Weekly && stored !in form.studyWeeks) form.studyWeeks.firstOrNull() ?: stored else stored
    }
        .filterKeys { it in form.studyWeeks }.mapValues { (_, entries) -> entries.associate { it.toPair() } }

internal fun paintDisplayedAvailability(form: PlanFormState, sunday: LocalDate, brush: AvailabilityBrush,
                                      cells: Map<Weekday, Set<Int>>, paint: Boolean): PlanFormState =
    availabilityStrokeWeeks(form, sunday, cells, brush).entries.fold(form) { current, (week, touched) ->
        paintAvailability(current, week, brush, touched, paint)
    }
