package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.domain.FreeTimeBand
import com.swpp.licenseplanner.domain.StudyAvailability
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Effective windows, clipped to a civil date and merged for a single, uniformly red background. */
internal fun calendarPreferredBands(availability: StudyAvailability?, date: LocalDate): List<FreeTimeBand> {
    val start = date.atStartOfDay()
    val end = date.plusDays(1).atStartOfDay()
    val result = mutableListOf<FreeTimeBand>()
    for (window in availability?.windowsFor(date).orEmpty()) {
        val band = FreeTimeBand(ChronoUnit.MINUTES.between(start, maxOf(start, window.start)).toInt(),
            ChronoUnit.MINUTES.between(start, minOf(end, window.end)).toInt())
        if (band.startMinute >= band.endMinute) continue
        val previous = result.lastOrNull()
        if (previous != null && band.startMinute <= previous.endMinute) {
            result[result.lastIndex] = previous.copy(endMinute = maxOf(previous.endMinute, band.endMinute))
        } else result += band
    }
    return result
}
