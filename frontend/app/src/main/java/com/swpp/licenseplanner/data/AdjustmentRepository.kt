package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.data.model.AvailabilitySnapshot
import java.time.LocalDateTime

/**
 * One adjustment, captured before sending and reused unchanged on retry.
 * [original] is the selected plan's creation request, so its windows and exam date never
 * come from the current form; [scheduleCsvFile] is the live server identity (null for demo).
 */
data class AdjustmentInput(
    val original: StudyPlanRequest,
    val scheduleCsvFile: String?,
    val schedules: List<ScheduleRow>,
    val scheduleId: String,
    /** A reviewed chosen time; null for the automatic move. */
    val manualMove: ManualMove? = null,
)

/**
 * A chosen start for the target, reviewed by the learner. [confirmOutsideAvailability] is the
 * explicit one-time window exception. External consent is independent; neither waives bounds
 * or overlap with another study session.
 */
data class ManualMove(
    val newStart: LocalDateTime,
    val confirmOutsideAvailability: Boolean = false,
    val confirmExternalOverlap: Boolean = false,
    /** How this move is saved; chosen at the last moment before sending, so the repository never chooses again. */
    val route: MoveRoute = MoveRoute.Manual,
    /** Future study sessions a batch move leaves under 30 minutes, which the learner confirmed; never sent by the manual route. */
    val confirmShortened: List<ShortenedSession> = emptyList(),
)

/** The request kind that saves a chosen-time move: the manual request, or one revisioned batch `moves` entry. */
enum class MoveRoute { Manual, Batch }

sealed interface AdjustmentOutcome {
    /** The validated updated plan; [response] carries rows, CSV and an optional summary. */
    data class Success(val response: StudyPlanResponse) : AdjustmentOutcome
    /** Demo-only: no permitted interval fits before the exam. */
    data object DemoNoSlot : AdjustmentOutcome
    data class Failure(val error: ApiError) : AdjustmentOutcome
}

/** Reading one plan's latest saved rows back from the server. */
sealed interface ReloadOutcome {
    /** The single exactly matching plan's validated rows; may hold no study rows at all. */
    data class Loaded(val schedules: List<ScheduleRow>, val examDate: String? = null,
        val availabilitySnapshot: AvailabilitySnapshot? = null) : ReloadOutcome
    /** A valid plan list without the requested identity. */
    data object Missing : ReloadOutcome
    data class Failure(val error: ApiError) : ReloadOutcome
}

sealed interface DeleteOutcome {
    data object Gone : DeleteOutcome
    data class Rejected(val error: ApiError) : DeleteOutcome
    data object Uncertain : DeleteOutcome
}

/** Failed-study adjustment; live and demo implementations are chosen by flavor. */
interface AdjustmentRepository {
    suspend fun adjust(input: AdjustmentInput): AdjustmentOutcome

    /** Reads the latest saved rows of the plan stored as [scheduleCsvFile]; never changes the server. */
    suspend fun reload(scheduleCsvFile: String?): ReloadOutcome

    /** Deletes a live plan by its stored server identity. Demo plans are deleted locally. */
    suspend fun delete(scheduleCsvFile: String): DeleteOutcome = DeleteOutcome.Uncertain
}
