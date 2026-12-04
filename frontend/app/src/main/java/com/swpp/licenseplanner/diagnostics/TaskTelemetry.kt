package com.swpp.licenseplanner.diagnostics

import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean

/** One app-defined diagnostic event. Parameter values are only fixed labels (String) or bounded numbers (Long). */
data class TelemetryEvent(val name: String, val params: Map<String, Any>)

/** Receives allowlisted events. It must return quickly and never throw into the caller's flow. */
fun interface TelemetrySink {
    fun emit(event: TelemetryEvent)
}

/** A tracked user task; [label] is the only value sent. */
enum class TrackedTask(val label: String) {
    Generate("generate"),
    Assessment("assessment"),
    Availability("availability"),
    CalendarImport("calendar_import"),
    CalendarExport("calendar_export"),
    AdjustAuto("adjust_auto"),
    AdjustManual("adjust_manual"),
    PlanReopen("plan_reopen"),
    StudyCheckIn("study_check_in"),
    RemainingStudy("remaining_study"),
    ReassessQuiz("reassess_quiz"),
    ReassessPreview("reassess_preview"),
    ReassessApply("reassess_apply"),
    LocalSaveRecovery("local_save_recovery"),
    ExamChange("exam_change"),
    SessionEdit("session_edit"),
}

enum class TaskResult(val label: String) {
    Success("success"),
    ExpectedRejection("expected_rejection"),
    Failure("failure"),
    Cancelled("cancelled"),
}

/** Fixed failure categories; anything unrecognized is [Unknown]. */
enum class TaskReason(val label: String) {
    NoCapacity("no_capacity"),
    InvalidInput("invalid_input"),
    Timeout("timeout"),
    Offline("offline"),
    RateLimited("rate_limited"),
    StalePlan("stale_plan"),
    Upstream("upstream_failure"),
    CalendarUnavailable("calendar_unavailable"),
    LocalStorage("local_storage"),
    Unknown("unknown"),
}

enum class TaskContext(val label: String) {
    CalendarApplied("calendar_applied"),
    LocalRetry("local_retry"),
}

/** Remembers, on this device, the last day an active-day event was recorded for each phase. */
interface ActiveDayLog {
    /** True, recording [day], only when [day] was not yet recorded for [phase]. */
    fun claim(phase: String, day: LocalDate): Boolean
}

/** Process-local [ActiveDayLog]; it forgets every day when the process ends. */
class MemoryActiveDayLog : ActiveDayLog {
    private val days = mutableMapOf<String, LocalDate>()

    override fun claim(phase: String, day: LocalDate): Boolean {
        if (days[phase] == day) return false
        days[phase] = day
        return true
    }
}

/**
 * Records task attempts, their single terminal result, live request times and active days, only
 * while [consented] holds. Events go to [sink] best-effort: a failing sink never changes the
 * caller's flow, and no attempt handle leaves the device. [clock] is a monotonic nanosecond
 * source. Request times may finish on any thread.
 */
class TaskTelemetry(
    private val sink: TelemetrySink,
    private val phase: String,
    private val variant: String,
    private val consented: () -> Boolean,
    private val clock: () -> Long = System::nanoTime,
    private val activeDays: ActiveDayLog = MemoryActiveDayLog(),
) : RequestTimer {
    /** A process-local handle for one started attempt; it accepts one result. */
    class Attempt internal constructor(
        val task: TrackedTask,
        internal val startedAt: Long,
        internal val epoch: Int,
    ) {
        internal var finished = false
    }

    /** Advances on withdrawal so that every earlier handle is discarded. */
    @Volatile private var epoch = 0

    /** Starts one attempt of [task], or returns null when diagnostics are off. */
    fun start(task: TrackedTask, context: TaskContext? = null): Attempt? {
        if (!allowed()) return null
        val attempt = Attempt(task, clock(), epoch)
        send(START, buildMap {
            put(PHASE, phase)
            put(TASK, task.label)
            put(VARIANT, variant)
            context?.let { put(CONTEXT, it.label) }
        })
        return attempt
    }

    /**
     * Records [attempt]'s terminal [result] once. Later calls, a null handle and a handle from
     * before a withdrawal record nothing.
     */
    fun finish(attempt: Attempt?, result: TaskResult, reason: TaskReason? = null) {
        if (attempt == null || attempt.finished || attempt.epoch != epoch) return
        attempt.finished = true
        if (!allowed()) return
        send(RESULT, buildMap {
            put(PHASE, phase)
            put(TASK, attempt.task.label)
            put(VARIANT, variant)
            put(RESULT_KEY, result.label)
            reason?.let { put(REASON, it.label) }
            put(ELAPSED_MS, elapsedMillis(attempt.startedAt))
        })
    }

    /**
     * Starts timing one dispatched call of [operation], or returns null when diagnostics are off.
     * Its first finish records the outcome and elapsed time; a call started before a withdrawal
     * records nothing.
     */
    override fun startRequest(operation: ApiOperation): TimedRequest? {
        if (!allowed()) return null
        val startedAt = clock()
        val startEpoch = epoch
        val finished = AtomicBoolean(false)
        return TimedRequest { outcome ->
            if (!finished.compareAndSet(false, true) || startEpoch != epoch || !allowed()) return@TimedRequest
            send(REQUEST_RESULT, mapOf(
                PHASE to phase,
                OPERATION to operation.label,
                OUTCOME to outcome.label,
                ELAPSED_MS to elapsedMillis(startedAt),
            ))
        }
    }

    /** Records [day] as active at most once per phase, while opted in. */
    fun activeDay(day: LocalDate) {
        if (!allowed() || !runCatching { activeDays.claim(phase, day) }.getOrDefault(false)) return
        send(ACTIVE_DAY, mapOf(PHASE to phase))
    }

    /** Discards every open attempt; called when the tester withdraws. */
    fun withdraw() {
        epoch++
    }

    private fun allowed(): Boolean = runCatching(consented).getOrDefault(false)

    private fun elapsedMillis(startedAt: Long): Long =
        ((clock() - startedAt) / 1_000_000L).coerceIn(0L, MAX_ELAPSED_MS)

    private fun send(name: String, params: Map<String, Any>) {
        runCatching { sink.emit(TelemetryEvent(name, params)) }
    }

    companion object {
        const val START = "lp_task_start"
        const val RESULT = "lp_task_result"
        const val ACTIVE_DAY = "lp_active_day"
        const val REQUEST_RESULT = "lp_request_result"

        const val PHASE = "phase"
        const val TASK = "task"
        const val VARIANT = "variant"
        const val CONTEXT = "context"
        const val RESULT_KEY = "result"
        const val REASON = "reason"
        const val ELAPSED_MS = "elapsed_ms"
        const val OPERATION = "operation"
        const val OUTCOME = "outcome"

        /** Elapsed times are capped at one day. */
        const val MAX_ELAPSED_MS = 86_400_000L

        /** Records nothing; ordinary builds and tests without diagnostics use it. */
        val Off = TaskTelemetry(TelemetrySink { }, phase = "", variant = "", consented = { false })
    }
}
