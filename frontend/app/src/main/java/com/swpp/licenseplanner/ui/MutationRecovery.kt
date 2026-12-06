package com.swpp.licenseplanner.ui

import com.swpp.licenseplanner.data.ApiError
import com.swpp.licenseplanner.domain.PlanRecovery

/**
 * The recovery gate a failed live saved-plan mutation leaves on its plan: a plan the server no
 * longer has is missing, and a result that may have changed the stored plan allows only reading
 * it back. An ordinary adjustment may be sent again after a generic 5xx; with
 * [strictServerFailures] such a failure is uncertain too, as for every other saved-plan commit.
 */
internal fun ApiError.recoveryAfterMutation(strictServerFailures: Boolean): PlanRecovery = when {
    this == ApiError.PlanNotFound -> PlanRecovery.Missing
    requiresReload() -> PlanRecovery.ReloadRequired
    strictServerFailures && (this is ApiError.ServerFailure || this is ApiError.ServerUnavailable) -> PlanRecovery.ReloadRequired
    else -> PlanRecovery.Ready
}
