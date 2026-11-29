package com.swpp.licenseplanner.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Collections

/** Records every emitted event in order, from any thread. */
internal class RecordingSink : TelemetrySink {
    val events: MutableList<TelemetryEvent> = Collections.synchronizedList(mutableListOf())
    override fun emit(event: TelemetryEvent) {
        events += event
    }

    fun named(name: String) = events.filter { it.name == name }

    /** `task:result[:reason]` for every result, in order. */
    fun results() = named(TaskTelemetry.RESULT).map {
        listOfNotNull(it.params[TaskTelemetry.TASK], it.params[TaskTelemetry.RESULT_KEY], it.params[TaskTelemetry.REASON])
            .joinToString(":")
    }

    /** `task[:context]` for every start, in order. */
    fun starts() = named(TaskTelemetry.START).map {
        listOfNotNull(it.params[TaskTelemetry.TASK], it.params[TaskTelemetry.CONTEXT]).joinToString(":")
    }

    /** `operation:outcome` for every timed request, in order. */
    fun requests() = named(TaskTelemetry.REQUEST_RESULT).map {
        "${it.params[TaskTelemetry.OPERATION]}:${it.params[TaskTelemetry.OUTCOME]}"
    }
}

/** The only parameter keys and label values an event may carry. */
internal fun assertAllowlisted(events: List<TelemetryEvent>) {
    val labels = TrackedTask.entries.map { it.label } + TaskResult.entries.map { it.label } +
        TaskReason.entries.map { it.label } + TaskContext.entries.map { it.label } + ApiOperation.entries.map { it.label } +
        RequestOutcome.entries.map { it.label } + listOf("demo", "live", "alpha", "beta", "verify")
    val keys = mapOf(
        TaskTelemetry.START to setOf("phase", "task", "variant", "context"),
        TaskTelemetry.RESULT to setOf("phase", "task", "variant", "result", "reason", "elapsed_ms"),
        TaskTelemetry.ACTIVE_DAY to setOf("phase"),
        TaskTelemetry.REQUEST_RESULT to setOf("phase", "operation", "outcome", "elapsed_ms"),
    )
    events.forEach { event ->
        val allowed = keys[event.name] ?: error("unexpected event ${event.name}")
        assertTrue("${event.name} keys ${event.params.keys}", allowed.containsAll(event.params.keys))
        event.params.forEach { (key, value) ->
            if (key == "elapsed_ms") {
                assertTrue(value is Long && value in 0..TaskTelemetry.MAX_ELAPSED_MS)
            } else {
                assertTrue("$key=$value", value is String && value in labels)
            }
        }
    }
}

class TaskTelemetryTest {
    private val sink = RecordingSink()
    private var now = 0L
    private var consent = true

    private fun telemetry(log: ActiveDayLog = MemoryActiveDayLog()) =
        TaskTelemetry(sink, "alpha", "live", consented = { consent }, clock = { now }, activeDays = log)

    @Test fun declinedDiagnosticsRecordNothingAndGiveNoHandle() {
        consent = false
        val telemetry = telemetry()
        assertNull(telemetry.start(TrackedTask.Generate))
        telemetry.finish(null, TaskResult.Success)
        telemetry.activeDay(LocalDate.of(2026, 11, 30))
        assertTrue(sink.events.isEmpty())
    }

    @Test fun oneAttemptHasOneStartAndOneBoundedResult() {
        val telemetry = telemetry()
        val attempt = telemetry.start(TrackedTask.Generate, TaskContext.CalendarApplied)
        now += 1_500_000_000L
        telemetry.finish(attempt, TaskResult.Success)
        telemetry.finish(attempt, TaskResult.Failure, TaskReason.Timeout) // duplicate callback
        assertEquals(
            listOf(
                TelemetryEvent("lp_task_start", mapOf("phase" to "alpha", "task" to "generate", "variant" to "live", "context" to "calendar_applied")),
                TelemetryEvent("lp_task_result", mapOf("phase" to "alpha", "task" to "generate", "variant" to "live", "result" to "success", "elapsed_ms" to 1500L)),
            ),
            sink.events,
        )
        assertAllowlisted(sink.events)
    }

    @Test fun elapsedTimeIsBoundedToOneDayAndNeverNegative() {
        val telemetry = telemetry()
        val long = telemetry.start(TrackedTask.ReassessQuiz)
        now += 3 * 86_400_000_000_000L
        telemetry.finish(long, TaskResult.Success)
        val backwards = telemetry.start(TrackedTask.ReassessQuiz)
        now -= 1_000_000_000L
        telemetry.finish(backwards, TaskResult.Cancelled)
        assertEquals(listOf(TaskTelemetry.MAX_ELAPSED_MS, 0L), sink.named("lp_task_result").map { it.params["elapsed_ms"] })
    }

    @Test fun anInterruptedAttemptHasAStartAndNoResult() {
        telemetry().start(TrackedTask.AdjustAuto)
        assertEquals(listOf("adjust_auto"), sink.starts())
        assertTrue(sink.results().isEmpty())
    }

    @Test fun withdrawalDiscardsOpenAttemptsAndStopsLaterEvents() {
        val telemetry = telemetry()
        val open = telemetry.start(TrackedTask.StudyCheckIn)
        telemetry.withdraw()
        consent = false
        telemetry.finish(open, TaskResult.Success)
        assertNull(telemetry.start(TrackedTask.StudyCheckIn))
        consent = true
        // A handle from before the withdrawal stays discarded after a new opt-in.
        telemetry.finish(open, TaskResult.Success)
        assertEquals(listOf("study_check_in"), sink.starts())
        assertTrue(sink.results().isEmpty())
    }

    @Test fun aTimedRequestRecordsItsFirstOutcomeOnceAndNothingAfterWithdrawal() {
        val telemetry = telemetry()
        val call = telemetry.startRequest(ApiOperation.Generate)
        now += 2_000_000_000L
        call!!.finish(RequestOutcome.Timeout)
        call.finish(RequestOutcome.Success) // a late callback for the same call
        val beforeWithdrawal = telemetry.startRequest(ApiOperation.PlanReload)
        telemetry.withdraw()
        beforeWithdrawal!!.finish(RequestOutcome.Success)
        consent = false
        assertNull(telemetry.startRequest(ApiOperation.PlanReload))
        assertEquals(
            listOf(TelemetryEvent("lp_request_result",
                mapOf("phase" to "alpha", "operation" to "generate", "outcome" to "timeout", "elapsed_ms" to 2000L))),
            sink.events,
        )
        assertAllowlisted(sink.events)
    }

    @Test fun anActiveDayIsRecordedOncePerDayAcrossInstancesSharingTheLog() {
        val log = MemoryActiveDayLog()
        val day = LocalDate.of(2026, 11, 30)
        telemetry(log).activeDay(day)
        telemetry(log).activeDay(day)
        consent = false
        telemetry(log).activeDay(day.plusDays(1)) // declined: neither sent nor claimed
        consent = true
        telemetry(log).activeDay(day.plusDays(1))
        assertEquals(listOf(mapOf("phase" to "alpha"), mapOf("phase" to "alpha")), sink.named("lp_active_day").map { it.params })
        assertAllowlisted(sink.events)
    }

    @Test fun aFailingSinkOrConsentSourceNeverReachesTheCaller() {
        val failing = TaskTelemetry({ throw IllegalStateException("offline") }, "beta", "live", consented = { true })
        assertNotNull(failing.start(TrackedTask.Generate).also { failing.finish(it, TaskResult.Success) })
        failing.activeDay(LocalDate.of(2026, 12, 7))
        val broken = TaskTelemetry(sink, "beta", "live", consented = { throw IllegalStateException("prefs") })
        assertNull(broken.start(TrackedTask.Generate))
        assertTrue(sink.events.isEmpty())
    }
}
