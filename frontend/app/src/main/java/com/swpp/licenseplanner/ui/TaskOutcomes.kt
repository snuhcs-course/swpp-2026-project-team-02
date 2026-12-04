package com.swpp.licenseplanner.ui

import com.swpp.licenseplanner.data.ApiError
import com.swpp.licenseplanner.diagnostics.TaskReason
import com.swpp.licenseplanner.diagnostics.TaskResult

/** The terminal result and fixed reason a task reports for a typed failure. */
internal data class TaskOutcome(val result: TaskResult, val reason: TaskReason)

/** Maps [error] to a fixed category; no message, status or diagnostic text is carried over. */
internal fun taskOutcome(error: ApiError): TaskOutcome = when (error) {
    is ApiError.InvalidInput -> if (error.message?.startsWith("NOT_ENOUGH_TIME") == true) {
        TaskOutcome(TaskResult.ExpectedRejection, TaskReason.NoCapacity)
    } else {
        TaskOutcome(TaskResult.ExpectedRejection, TaskReason.InvalidInput)
    }
    is ApiError.ManualMoveRejected -> TaskOutcome(TaskResult.ExpectedRejection, TaskReason.InvalidInput)
    ApiError.PlanConflict, ApiError.PlanNotFound, ApiError.ReassessmentPreviewExpired ->
        TaskOutcome(TaskResult.Failure, TaskReason.StalePlan)
    ApiError.RateLimited -> TaskOutcome(TaskResult.Failure, TaskReason.RateLimited)
    is ApiError.RequestTimeout -> TaskOutcome(TaskResult.Failure, TaskReason.Timeout)
    ApiError.Connection, is ApiError.NetworkUnavailable, is ApiError.ServerUnreachable ->
        TaskOutcome(TaskResult.Failure, TaskReason.Offline)
    ApiError.Configuration, is ApiError.ServerUnavailable, is ApiError.ServerFailure, is ApiError.InvalidResponse ->
        TaskOutcome(TaskResult.Failure, TaskReason.Upstream)
    ApiError.DeviceTokenRejected, ApiError.DeviceTokenUnavailable, is ApiError.UnknownFailure ->
        TaskOutcome(TaskResult.Failure, TaskReason.Unknown)
}

internal val NoCapacityOutcome = TaskOutcome(TaskResult.ExpectedRejection, TaskReason.NoCapacity)
