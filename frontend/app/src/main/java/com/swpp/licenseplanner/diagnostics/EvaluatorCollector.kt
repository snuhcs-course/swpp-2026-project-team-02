package com.swpp.licenseplanner.diagnostics

/** Opt-in diagnostics collector present only in evaluator builds. */
interface EvaluatorCollector : TelemetrySink {
    /** Evaluator phase label: `alpha`, `beta` or `verify`. */
    val phase: String

    /** False when the collector could not initialize; diagnostics must then show as unavailable. */
    val available: Boolean

    /** Whether the tester has opted in to usage diagnostics on this device. */
    val usageDiagnosticsEnabled: Boolean

    /** Where this device remembers its recorded active days. */
    val activeDays: ActiveDayLog

    /**
     * Records the tester's usage-diagnostics choice on this device. Turning it on saves the
     * choice and then enables collection, leaving the choice off if collection cannot start.
     * Turning it off saves the choice first, so app events stop at once, then disables
     * collection and clears the collector's pending data and app-instance state.
     */
    fun setUsageDiagnostics(enabled: Boolean)

    /**
     * Crash and ANR reports saved on this device and not yet sent. They are chosen separately
     * from usage diagnostics; none are offered when the collector is unavailable.
     */
    val stabilityReports: StabilityReports get() = StabilityReports.None

    /**
     * Beta's problem-report form, or null when none is configured. Opening it needs no
     * collector, so it is offered even when diagnostics are unavailable.
     */
    val problemReportForm: ProblemReportForm? get() = null
}

/**
 * Crash and ANR reports that the collector keeps on the device until the tester decides.
 * Nothing is uploaded automatically: only [send] uploads, and only [discard] removes them.
 */
interface StabilityReports {
    /** Reports whether any unsent report is waiting; [onResult] may run later, on the main thread. */
    fun checkPending(onResult: (Boolean) -> Unit)

    /** Uploads every waiting report. */
    fun send()

    /** Deletes every waiting report without uploading it. */
    fun discard()

    /** No reports to offer. */
    object None : StabilityReports {
        override fun checkPending(onResult: (Boolean) -> Unit) = onResult(false)
        override fun send() = Unit
        override fun discard() = Unit
    }
}

/** The task telemetry for this build: [TaskTelemetry.Off] without a collector. */
fun EvaluatorCollector?.taskTelemetry(demo: Boolean): TaskTelemetry {
    val collector = this ?: return TaskTelemetry.Off
    return TaskTelemetry(
        sink = collector,
        phase = collector.phase,
        variant = if (demo) "demo" else "live",
        consented = { collector.available && collector.usageDiagnosticsEnabled },
        activeDays = collector.activeDays,
    )
}
