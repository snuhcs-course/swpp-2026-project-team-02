package com.swpp.licenseplanner.ui

import com.swpp.licenseplanner.data.BusyInterval
import com.swpp.licenseplanner.data.PlanEditOutcome
import com.swpp.licenseplanner.data.PlanEditPlacement
import com.swpp.licenseplanner.data.PlanEditPreview
import com.swpp.licenseplanner.data.PlanEditRepository
import com.swpp.licenseplanner.data.PlanEditSource
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.WireDateTime
import java.time.LocalDateTime
import java.util.concurrent.CopyOnWriteArrayList

/** The request a recorded preview call carried. */
internal data class RecordedPreview(val examDate: String?, val sources: List<PlanEditSource>)

/** The request a recorded save call carried. */
internal data class RecordedSave(val examDate: String?, val previewed: Boolean, val keepAfterExam: List<String>)

/**
 * A scripted stand-in for the server's revisioned plan edit: every source is placed again on
 * [placeOn] at [placeAt] in the same order, the rows that are not sources stay, and a save returns
 * the previewed rows (or the plan's own rows when there is no preview). Calls are recorded.
 */
internal class RecordingPlanEdit(
    private val placeOn: java.time.LocalDate,
    private val placeAt: java.time.LocalTime = java.time.LocalTime.of(18, 0),
    private val placedMinutes: Int = 30,
) : PlanEditRepository {
    val previews = CopyOnWriteArrayList<RecordedPreview>()
    val saves = CopyOnWriteArrayList<RecordedSave>()

    override suspend fun previewExamChange(
        plan: SessionPlan, examDate: String?, sources: List<PlanEditSource>, replanFrom: LocalDateTime, busy: List<BusyInterval>,
    ): PlanEditOutcome<PlanEditPreview> {
        previews += RecordedPreview(examDate, sources)
        val sourceIds = sources.map { it.scheduleId }.toSet()
        val placements = sources.mapIndexed { index, source ->
            val start = placeOn.atTime(placeAt).plusMinutes(index * 60L)
            PlanEditPlacement("study-${900 + index}", source.scheduleId, start, start.plusMinutes(placedMinutes.toLong()),
                plan.current.schedules.first { it.scheduleId == source.scheduleId }.topic)
        }
        val rows = plan.current.schedules.filterNot { it.scheduleId in sourceIds } + placements.map {
            ScheduleRow(it.scheduleId, WireDateTime.format(it.start), WireDateTime.format(it.end), it.topic)
        }
        return PlanEditOutcome.Success(PlanEditPreview("revision-1", examDate ?: plan.original.examDate, replanFrom, sources,
            placements, emptyList(), rows, null))
    }

    override suspend fun applyExamChange(
        plan: SessionPlan, examDate: String?, preview: PlanEditPreview?, keepAfterExam: List<String>, busy: List<BusyInterval>,
    ): PlanEditOutcome<StudyPlanResponse> {
        saves += RecordedSave(examDate, preview != null, keepAfterExam)
        return PlanEditOutcome.Success(StudyPlanResponse(preview?.rows ?: plan.current.schedules,
            scheduleCsvFile = plan.scheduleCsvFile))
    }

    override suspend fun editSessions(
        plan: SessionPlan, additions: List<PlanEditPlacement>, deletions: List<String>, confirmOutside: Boolean,
        confirmOverlap: Boolean, busy: List<BusyInterval>,
    ): PlanEditOutcome<StudyPlanResponse> = throw AssertionError("the scripted edit has no session edits")
}
