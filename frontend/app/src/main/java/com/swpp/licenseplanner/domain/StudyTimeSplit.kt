package com.swpp.licenseplanner.domain

import com.swpp.licenseplanner.data.PlanEditSource
import java.time.LocalDateTime

/** Remaining future study that no longer fits a single effective window. */
object StudyTimeSplit {
    fun sources(plan: SessionPlan, availability: StudyAvailability, now: LocalDateTime): List<PlanEditSource>? =
        runCatching {
            RemainingStudy.calculate(plan).contributions.mapNotNull { contribution ->
                val start = requireNotNull(WireDateTime.parseOrNull(contribution.source.startDate))
                val end = requireNotNull(WireDateTime.parseOrNull(contribution.source.endDate))
                if (start >= now && contribution.remainingMinutes > 0 && !availability.fitsOneWindow(start, end)) {
                    PlanEditSource(contribution.source.scheduleId, contribution.remainingMinutes)
                } else null
            }
        }.getOrNull()
}
