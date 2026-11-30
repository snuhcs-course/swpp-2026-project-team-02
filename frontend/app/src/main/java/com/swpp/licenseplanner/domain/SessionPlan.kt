package com.swpp.licenseplanner.domain

import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import java.time.Duration

/** Whether a session plan's shown rows may be sent for adjustment. */
enum class PlanRecovery {
    Ready,
    /** The server may hold other rows; the latest saved plan must be read back first. */
    ReloadRequired,
    /** The server no longer has this plan; the local rows stay viewable for the rest of the session. */
    Missing,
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

    companion object {
        const val MAX_NAME_LENGTH = 40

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
