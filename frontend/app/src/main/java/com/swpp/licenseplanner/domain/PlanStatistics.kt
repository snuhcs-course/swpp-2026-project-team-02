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
 * Progress of a set of study sessions. A session's workload is its scheduled minutes less the
 * minutes follow-up sessions took over; its credit is its reported percent of its scheduled
 * minutes, at most its workload, so an unreported session counts as 0%. Minutes carried from
 * sessions that left the plan add to the workload, the credit and the due minutes. The expected
 * progress is the due workload (sessions starting on or before today, plus carried minutes) over
 * the whole workload.
 */
data class StudyProgress(
    val studies: List<PlanStudy>,
    /** Assigned workload, carried minutes included. */
    val minutes: Long,
    /** Credited minutes, carried minutes included. */
    val completedMinutes: Double,
    /** Workload due on or before today, carried minutes included. */
    val expectedMinutes: Long,
    /** The part of [minutes] that sessions no longer in the plan had credited. */
    val carriedMinutes: Long = 0,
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

/** One study session of a plan together with that plan's ordinal and name. */
data class PlanStudyEntry(val planOrdinal: Int, val planName: String, val study: PlanStudy)

/** The summed progress of several plans and every plan's study sessions, in plan order. */
data class CombinedStatistics(val progress: StudyProgress, val entries: List<PlanStudyEntry>)

object PlanStats {
    /** Topics keep the order of their first session, then topics that only carried minutes remain; a blank topic is shown as a generic name. */
    fun of(plan: SessionPlan, today: LocalDate): PlanStatistics {
        val studies = PlanGrouping.sessions(plan.current.schedules).filterNot { it.isExternal }
            .map { PlanStudy(it, plan.checkInFor(it.scheduleId)) }
        val currentIds = studies.map { it.session.scheduleId }.toSet()
        val taken = takenOver(plan, currentIds)
        val carried = plan.carriedWork.filter { (id, work) -> id !in currentIds && work.minutes > 0 }
            .map { (_, work) -> topicName(work.topic) to work.minutes.toLong() }
        val topicNames = (studies.map { topicName(it.session) } + carried.map { it.first }).distinct()
        val topics = topicNames.map { name ->
            val rows = studies.filter { topicName(it.session) == name }
            TopicProgress(name, progress(rows, taken, carried.filter { it.first == name }.sumOf { it.second }, today))
        }
        return PlanStatistics(progress(studies, taken, carried.sumOf { it.second }, today), topics)
    }

    /** The summed progress of [plans] and each plan's study sessions with its ordinal and name. */
    fun combined(plans: List<SessionPlan>, today: LocalDate): CombinedStatistics {
        val each = plans.map { it to of(it, today).overall }
        val entries = each.flatMap { (plan, overall) -> overall.studies.map { PlanStudyEntry(plan.ordinal, plan.displayName, it) } }
        val total = StudyProgress(
            studies = each.flatMap { it.second.studies },
            minutes = each.sumOf { it.second.minutes },
            completedMinutes = each.sumOf { it.second.completedMinutes },
            expectedMinutes = each.sumOf { it.second.expectedMinutes },
            carriedMinutes = each.sumOf { it.second.carriedMinutes },
        )
        return CombinedStatistics(total, entries)
    }

    fun topicName(session: PlanSession): String = topicName(session.topic)

    private fun topicName(topic: String): String = topic.ifBlank { "학습 일정" }

    /** Minutes that follow-up sessions took over, by source row; only links whose source is a current row count. */
    private fun takenOver(plan: SessionPlan, currentIds: Set<String>): Map<String, Long> =
        plan.followUps.values
            .filter { it.pending != FollowUpPending.ADD && it.source in currentIds && it.minutes > 0 }
            .groupBy { it.source }
            .mapValues { (_, links) -> links.sumOf { it.minutes.toLong() } }

    private fun progress(studies: List<PlanStudy>, taken: Map<String, Long>, carried: Long, today: LocalDate): StudyProgress {
        fun scheduled(row: PlanStudy) = row.session.durationMinutes.coerceAtLeast(0)
        fun workload(row: PlanStudy) = (scheduled(row) - (taken[row.session.scheduleId] ?: 0)).coerceAtLeast(0)
        val minutes = studies.sumOf { workload(it) } + carried
        val completed = studies.sumOf { minOf(workload(it).toDouble(), scheduled(it) * it.percent / 100.0) } + carried
        val expected = studies.filter { !it.session.start.toLocalDate().isAfter(today) }.sumOf { workload(it) } + carried
        return StudyProgress(studies, minutes, completed, expected, carried)
    }
}
