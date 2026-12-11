package com.swpp.licenseplanner.domain

import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import java.time.Duration
import java.time.LocalDate

/** Whether a session plan's shown rows may be sent for adjustment. */
enum class PlanRecovery {
    Ready,
    /** The server may hold other rows; the latest saved plan must be read back first. */
    ReloadRequired,
    /** The server no longer has this plan; the local rows stay viewable for the rest of the session. */
    Missing,
}

/** Minutes of [topic] that a removed study row had credited. */
data class CarriedWork(val topic: String, val minutes: Int)

/** Whether a follow-up link waits for the outcome of the edit that adds or deletes its follow-up row. */
enum class FollowUpPending {
    /** The link is confirmed. */
    NONE,
    /** The follow-up row is being added; the link is ignored until the outcome is known. */
    ADD,
    /** The follow-up row is being deleted; the link still counts until the outcome is known. */
    DELETE,
}

/** [minutes] of unfinished work that a follow-up row took over from the study row [source]. */
data class FollowUpLink(val source: String, val minutes: Int, val pending: FollowUpPending = FollowUpPending.NONE)

/**
 * Whole-minute arithmetic for a study row of [scheduled] minutes reported at [percent], less
 * [linked] minutes that follow-up rows took over. Credit rounds down and the unfinished side absorbs
 * the fraction, so `carried + remaining == workload` for every row and nothing is rounded twice.
 */
internal object StudyMinutes {
    /** Minutes a row of [scheduled] minutes has credited at [percent]. */
    fun credited(scheduled: Int, percent: Int): Int = (scheduled.toLong() * percent.coerceIn(0, 100) / 100).toInt()

    /** Minutes of the row not credited at [percent], before follow-ups. */
    fun unfinished(scheduled: Int, percent: Int): Int = scheduled - credited(scheduled, percent)

    /** The row's own workload: its scheduled minutes less what follow-up rows took over. */
    fun workload(scheduled: Int, linked: Int): Int = (scheduled - linked).coerceAtLeast(0)

    /** Credited minutes that stay with the plan when the row leaves it, at most the row's workload. */
    fun carried(scheduled: Int, percent: Int, linked: Int): Int = minOf(credited(scheduled, percent), workload(scheduled, linked))

    /** Unfinished minutes still to be studied for the row once follow-up rows took [linked] over. */
    fun remaining(scheduled: Int, percent: Int, linked: Int): Int = (unfinished(scheduled, percent) - linked).coerceAtLeast(0)
}

/**
 * One successful generation kept for the app process. [ordinal] is the
 * local key for lists and navigation; it is never sent to a server. [original] is the immutable
 * creation request, so later form edits never change this plan's windows or exam date.
 * [scheduleCsvFile] is the exact nonblank server identity from generation (live only).
 * [recovery] lives on the entry, so changing selection or plan never clears it.
 * [recoveryScheduleId] is the failed session whose uncertain adjustment requires the reload;
 * it is set only while [recovery] is [PlanRecovery.ReloadRequired].
 * [checkIns] holds this plan's study reports by study-row ID; IDs repeat across plans, so a report
 * belongs only to its own plan. A report whose row is no longer shown is kept but never treated as
 * a current session's report.
 * [legacyReportMinutes] holds partly reports saved as actual minutes by an older version whose row
 * is not shown. They are never shown or counted, keep their IDs reserved, and become percent
 * reports when their row is shown again ([withRestoredLegacyReports]).
 * [carriedWork] holds, by the ID of a study row that left the plan, the minutes it had credited.
 * They stay part of this plan's workload, credit and due minutes; an entry is dropped when its row
 * is shown again. [followUps] holds, by follow-up row ID, the unfinished minutes that row took over
 * from its source row. [reassessments] holds this plan's confirmed reassessments, oldest first.
 */
data class SessionPlan(
    val ordinal: Int,
    val original: StudyPlanRequest,
    val isDemo: Boolean,
    val current: StudyPlanResponse,
    val scheduleCsvFile: String?,
    val recovery: PlanRecovery = PlanRecovery.Ready,
    val recoveryScheduleId: String? = null,
    val checkIns: Map<String, StudyCheckIn> = emptyMap(),
    /** Timing-only digests for exact acknowledged conflicts, scoped to this plan and study row. */
    val keptConflicts: Map<String, Set<String>> = emptyMap(),
    val legacyReportMinutes: Map<String, Int> = emptyMap(),
    /** The learner's name for this plan, kept only on this device; null shows 계획 N. */
    val name: String? = null,
    val carriedWork: Map<String, CarriedWork> = emptyMap(),
    val followUps: Map<String, FollowUpLink> = emptyMap(),
    val reassessments: List<ReassessmentRecord> = emptyList(),
    val uncertainContextEdit: Boolean = false,
    val originalScoringMode: String = "fixed",
) {
    /** The name shown everywhere for this plan. */
    val displayName: String get() = name ?: "계획 $ordinal"

    val studyCount: Int get() = current.schedules.count { !it.scheduleId.startsWith(EXTERNAL_PREFIX) }

    /** A live plan without a server identity can be viewed but not adjusted. */
    val hasIdentity: Boolean get() = isDemo || scheduleCsvFile != null

    /** Whether a new adjustment may be built from the shown rows. */
    val canAdjust: Boolean get() = hasIdentity && recovery == PlanRecovery.Ready

    fun isStudy(scheduleId: String): Boolean =
        !scheduleId.startsWith(EXTERNAL_PREFIX) && current.schedules.any { it.scheduleId == scheduleId }

    /** The report for a study row currently shown in this plan, or null when it is unreported. */
    fun checkInFor(scheduleId: String): StudyCheckIn? = checkIns[scheduleId]?.takeIf { isStudy(scheduleId) }

    /**
     * This plan with [checkIn] replacing only [scheduleId]'s report, or null when the row is not a
     * current study row or the report is invalid. Rows, recovery and other reports stay unchanged.
     */
    fun withCheckIn(scheduleId: String, checkIn: StudyCheckIn): SessionPlan? {
        if (!isStudy(scheduleId) || !checkIn.isValid) return null
        return copy(checkIns = checkIns + (scheduleId to checkIn), legacyReportMinutes = legacyReportMinutes - scheduleId)
    }

    /** The scheduled minutes of study row [scheduleId], or null when it is not a current row with a readable span. */
    fun scheduledMinutes(scheduleId: String): Long? {
        val row = current.schedules.firstOrNull { it.scheduleId == scheduleId } ?: return null
        val start = WireDateTime.parseOrNull(row.startDate) ?: return null
        val end = WireDateTime.parseOrNull(row.endDate) ?: return null
        return Duration.between(start, end).toMinutes().takeIf { it > 0 }
    }

    /**
     * This plan with every legacy minutes report whose row is now a current study row turned into a
     * percent report by that row's scheduled duration. Reports of other rows, and legacy reports of
     * rows that are still absent, are unchanged; this plan itself is returned when nothing restores.
     */
    fun withRestoredLegacyReports(): SessionPlan {
        val restored = legacyReportMinutes.mapNotNull { (id, minutes) ->
            if (!isStudy(id)) null else scheduledMinutes(id)?.let { id to StudyCheckIn.partlyFromMinutes(minutes, it) }
        }.toMap()
        if (restored.isEmpty()) return this
        return copy(checkIns = checkIns + restored, legacyReportMinutes = legacyReportMinutes - restored.keys)
    }

    /**
     * This plan after its rows become [next] (see the overload taking a response). Only the rows
     * change; the rest of the shown response stays.
     */
    fun withRows(next: List<ScheduleRow>, deleted: Set<String> = emptySet()): SessionPlan =
        withRows(current.copy(schedules = next), deleted)

    /** Recorded rows whose date change to the future needs consent before their reports are cleared. */
    fun movedReportIds(response: StudyPlanResponse, today: LocalDate): Set<String> {
        val previous = current.schedules.associateBy { it.scheduleId }
        return response.schedules.mapNotNull { next ->
            if (next.scheduleId !in checkIns && next.scheduleId !in legacyReportMinutes) return@mapNotNull null
            val before = previous[next.scheduleId]?.takeIf { isStudy(it.scheduleId) } ?: return@mapNotNull null
            val oldDate = WireDateTime.parseOrNull(before.startDate)?.toLocalDate() ?: return@mapNotNull null
            val newDate = WireDateTime.parseOrNull(next.startDate)?.toLocalDate() ?: return@mapNotNull null
            next.scheduleId.takeIf { newDate != oldDate && newDate > today }
        }.toSet()
    }

    /** Adopt confirmed rows; a recorded session moved to a different future date becomes unreported. */
    fun withMovedRows(response: StudyPlanResponse, today: LocalDate, deleted: Set<String> = emptySet()): SessionPlan {
        val reset = movedReportIds(response, today)
        val adopted = withRows(response, deleted)
        return if (reset.isEmpty()) adopted else adopted.copy(
            checkIns = adopted.checkIns - reset,
            legacyReportMinutes = adopted.legacyReportMinutes - reset,
        )
    }

    /**
     * This plan after it adopts [response] as its shown rows, the one place where rows replace rows.
     * A study row that is no longer shown carries the minutes it had credited (at most its workload)
     * so that work still counts; a carried entry whose row is shown again is dropped. A follow-up link
     * stays with its source, also while the source is absent, and with a follow-up row that was
     * replaced or dropped. [deleted] names study rows the learner deleted: the link of a deleted
     * follow-up row keeps only the minutes that row had credited (removed at none), so the rest is
     * offered again for its source; a follow-up row whose deletion was pending is treated the same
     * when it is no longer shown. A link waiting for an addition becomes confirmed when its row is
     * shown and is dropped otherwise; one waiting for a deletion becomes confirmed again when its row
     * is still shown. Reports and recovery are unchanged.
     */
    fun withRows(response: StudyPlanResponse, deleted: Set<String> = emptySet()): SessionPlan {
        val oldRows = current.schedules.filterNot { it.scheduleId.startsWith(EXTERNAL_PREFIX) }
        val nextIds = response.schedules.filterNot { it.scheduleId.startsWith(EXTERNAL_PREFIX) }.map { it.scheduleId }.toSet()
        fun counts(follower: String, link: FollowUpLink) = link.pending != FollowUpPending.ADD || follower in nextIds
        fun linked(source: String) = followUps.filter { (follower, link) -> link.source == source && counts(follower, link) }
            .values.sumOf { it.minutes.toLong() }.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

        val removedCredit = mutableMapOf<String, Int>()
        for (row in oldRows) {
            if (row.scheduleId in nextIds) continue
            val percent = checkIns[row.scheduleId]?.percent ?: 0
            val scheduled = scheduledMinutes(row.scheduleId)?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt() ?: 0
            removedCredit[row.scheduleId] = StudyMinutes.carried(scheduled, percent, linked(row.scheduleId))
        }
        val nextCarried = carriedWork.filterKeys { it !in nextIds && it !in removedCredit }.toMutableMap()
        for (row in oldRows) {
            val credit = removedCredit[row.scheduleId] ?: continue
            if (credit > 0) nextCarried[row.scheduleId] = CarriedWork(row.topic, credit)
        }

        val released = (deleted + followUps.filterValues { it.pending == FollowUpPending.DELETE }.keys) - nextIds
        val nextLinks = followUps.mapNotNull { (follower, link) ->
            when {
                follower in nextIds -> follower to link.copy(pending = FollowUpPending.NONE)
                link.pending == FollowUpPending.ADD -> null
                follower in released -> {
                    val credit = removedCredit[follower] ?: carriedWork[follower]?.minutes ?: 0
                    val minutes = minOf(link.minutes, credit)
                    if (minutes > 0) follower to link.copy(minutes = minutes, pending = FollowUpPending.NONE) else null
                }
                else -> follower to link
            }
        }.toMap()
        return copy(current = response, carriedWork = nextCarried, followUps = nextLinks)
    }

    /**
     * The highest study number this plan has used, so that a fresh `study-N` never repeats an ID that
     * a row, report, conflict, follow-up link (follower or source, pending ones included) or carried
     * entry still names. Zero when none does.
     */
    fun highestReservedStudyNumber(): Long {
        val keys = current.schedules.map { it.scheduleId }.filter(::isStudyId) + checkIns.keys + legacyReportMinutes.keys +
            keptConflicts.keys + followUps.keys + followUps.values.map { it.source } + carriedWork.keys
        return keys.mapNotNull { STUDY_ID.matchEntire(it)?.groupValues?.get(1)?.toLongOrNull() }.maxOrNull() ?: 0L
    }

    companion object {
        const val MAX_NAME_LENGTH = 40

        private val STUDY_ID = Regex("study-([0-9]+)")

        private const val EXTERNAL_PREFIX = "external-"

        /** Whether [scheduleId] could name a study row at all: nonblank and not an external event. */
        fun isStudyId(scheduleId: String): Boolean = scheduleId.isNotBlank() && !scheduleId.startsWith(EXTERNAL_PREFIX)

        fun register(ordinal: Int, request: StudyPlanRequest, response: StudyPlanResponse, isDemo: Boolean) = SessionPlan(
            ordinal = ordinal,
            original = request,
            isDemo = isDemo,
            current = response,
            scheduleCsvFile = if (isDemo) null else response.scheduleCsvFile?.takeIf { it.isNotBlank() },
        )
    }
}
