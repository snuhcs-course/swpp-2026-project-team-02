package com.swpp.licenseplanner.ui

import com.swpp.licenseplanner.domain.CalendarTimeEdit
import com.swpp.licenseplanner.domain.SessionPlan

data class ConflictBatchState(
    val sources: List<SessionPlan>,
    val hidden: Set<Int>,
    val targets: Set<Pair<Int, String>>,
    val edits: List<CalendarTimeEdit> = emptyList(),
    val ready: Boolean = false,
    val unresolved: Set<Pair<Int, String>> = emptySet(),
    val phone: List<com.swpp.licenseplanner.data.CalendarOccurrence> = emptyList(),
    val processed: Int = 0,
    val total: Int = 0,
    val loading: Boolean = false,
    val applying: Boolean = false,
    val needsPermission: Boolean = false,
    val error: String? = null,
    val apiError: com.swpp.licenseplanner.data.ApiError? = null,
    val confirmationMessage: String? = null,
    val related: Int = 0,
    val needsRebuild: Boolean = false,
    val applied: Int = 0,
    val completed: Boolean = false,
    val recoveryNotice: String? = null,
    /** All proposed moves were verified on the server; the user still finishes with Apply. */
    val awaitingCompletion: Boolean = false,
) {
    val canConfirm: Boolean get() = ready && !loading && !applying && !needsRebuild && !completed &&
        (edits.isNotEmpty() || (awaitingCompletion && applied > 0))
}
