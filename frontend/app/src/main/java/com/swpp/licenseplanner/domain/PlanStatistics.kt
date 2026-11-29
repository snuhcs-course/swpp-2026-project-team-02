package com.swpp.licenseplanner.domain

import java.time.LocalDate
import kotlin.math.roundToInt

/** One study session of a plan with its current report, or null when it is unreported. */
data class PlanStudy(val session: PlanSession, val checkIn: StudyCheckIn?) {
    /** Reported progress of the session's content; unreported counts as 0. */
    val percent: Int get() = checkIn?.percent ?: 0
    val status: StudyCheckInStatus? get() = checkIn?.status
}

/**
 * Progress of a set of study sessions, as calendar-prototype computes it: each session counts
 * with its scheduled minutes times its reported percent, so an unreported session counts as 0%.
 * The expected progress is the share of minutes scheduled on or before today.
 */
data class StudyProgress(
    val studies: List<PlanStudy>,
    val minutes: Long,
    val completedMinutes: Double,
    val expectedMinutes: Long,
) {
    val progress: Int get() = if (minutes > 0) (completedMinutes / minutes * 100).roundToInt() else 0
    val expectedProgress: Int get() = if (minutes > 0) (expectedMinutes.toDouble() / minutes * 100).roundToInt() else 0
    val done: Int get() = studies.count { it.status == StudyCheckInStatus.Done }
    val behind: Boolean get() = progress < expectedProgress

    fun count(status: StudyCheckInStatus?): Int = studies.count { it.status == status }
}

data class TopicProgress(val name: String, val progress: StudyProgress)

data class PlanStatistics(val overall: StudyProgress, val topics: List<TopicProgress>) {
    fun topic(name: String): TopicProgress? = topics.firstOrNull { it.name == name }
}

object PlanStats {
    /** Topics keep the order of their first session; a blank topic is shown as a generic name. */
    fun of(plan: SessionPlan, today: LocalDate): PlanStatistics {
        val studies = PlanGrouping.sessions(plan.current.schedules).filterNot { it.isExternal }
            .map { PlanStudy(it, plan.checkInFor(it.scheduleId)) }
        val topics = studies.groupBy { topicName(it.session) }
            .map { (name, rows) -> TopicProgress(name, progress(rows, today)) }
        return PlanStatistics(progress(studies, today), topics)
    }

    fun topicName(session: PlanSession): String = session.topic.ifBlank { "학습 일정" }

    private fun progress(studies: List<PlanStudy>, today: LocalDate): StudyProgress {
        val minutes = studies.sumOf { it.session.durationMinutes.coerceAtLeast(0) }
        val completed = studies.sumOf { it.session.durationMinutes.coerceAtLeast(0) * it.percent / 100.0 }
        val expected = studies.filter { !it.session.start.toLocalDate().isAfter(today) }
            .sumOf { it.session.durationMinutes.coerceAtLeast(0) }
        return StudyProgress(studies, minutes, completed, expected)
    }
}
