package com.swpp.licenseplanner.diagnostics

/** A timed live API operation; [label] is the only value sent. */
enum class ApiOperation(val label: String) {
    QuestionLoad("question_load"),
    Generate("generate"),
    AdjustAuto("adjust_auto"),
    AdjustManual("adjust_manual"),
    PlanReload("plan_reload"),
    PlanDelete("plan_delete"),
    RemainingStudy("remaining_study"),
    ReassessQuestions("reassess_questions"),
    ReassessPreview("reassess_preview"),
    ReassessApply("reassess_apply"),
    PlanEditPreview("plan_edit_preview"),
    PlanEditApply("plan_edit_apply"),
}

/** How one dispatched call ended, judged at the HTTP exchange before the app reads the result. */
enum class RequestOutcome(val label: String) {
    /** A 2xx response with its whole body. */
    Success("success"),

    /** A 4xx response other than a timeout status. */
    Rejected("rejected"),

    /** A read, connect or call timeout, or a 408/504 status. */
    Timeout("timeout"),

    /** Any other status or transport error. */
    Failure("failure"),

    /** The caller stopped waiting before the exchange ended. */
    Cancelled("cancelled"),
}

/** One started call; only its first [finish] counts. */
fun interface TimedRequest {
    fun finish(outcome: RequestOutcome)
}

/** Times dispatched live API calls. */
fun interface RequestTimer {
    /** Starts timing one call of [operation] at dispatch, or returns null when nothing is recorded. */
    fun startRequest(operation: ApiOperation): TimedRequest?

    companion object {
        /** Records nothing; demo builds, tests and builds without diagnostics use it. */
        val Off = RequestTimer { null }
    }
}
