package com.swpp.licenseplanner.ui

import com.swpp.licenseplanner.diagnostics.ActiveDayLog
import com.swpp.licenseplanner.diagnostics.EvaluatorCollector
import com.swpp.licenseplanner.diagnostics.MemoryActiveDayLog
import com.swpp.licenseplanner.diagnostics.StabilityReports
import com.swpp.licenseplanner.diagnostics.TaskResult
import com.swpp.licenseplanner.diagnostics.TelemetryEvent
import com.swpp.licenseplanner.diagnostics.TrackedTask
import com.swpp.licenseplanner.ui.components.pendingReportsLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pending crash and ANR reports offered after a launch, with a fake collector. */
class PendingReportsViewModelTest {
    /** What survives a process restart on one device, plus what the collector SDK was asked. */
    private class Device {
        var pending = 0
        var uploaded = 0
        var checks = 0
        var usageChoice = false
        var failNextAction = false
        val events = mutableListOf<TelemetryEvent>()
        val activeDays = MemoryActiveDayLog()

        /** Holds the check's answer until [answerCheck] when the SDK answers later. */
        var answerLater = false
        private var waiting: ((Boolean) -> Unit)? = null

        fun answerCheck() {
            waiting?.invoke(pending > 0)
            waiting = null
        }

        val reports = object : StabilityReports {
            override fun checkPending(onResult: (Boolean) -> Unit) {
                checks++
                if (answerLater) waiting = onResult else onResult(pending > 0)
            }

            override fun send() {
                failIfAsked()
                uploaded += pending
                pending = 0
            }

            override fun discard() {
                failIfAsked()
                pending = 0
            }

            private fun failIfAsked() {
                if (failNextAction) {
                    failNextAction = false
                    error("collector refused")
                }
            }
        }
    }

    private class FakeCollector(private val device: Device, override val available: Boolean = true) : EvaluatorCollector {
        override val phase: String = "alpha"
        override val usageDiagnosticsEnabled: Boolean get() = device.usageChoice
        override val activeDays: ActiveDayLog get() = device.activeDays
        override val stabilityReports: StabilityReports get() = device.reports

        override fun setUsageDiagnostics(enabled: Boolean) {
            device.usageChoice = enabled
        }

        override fun emit(event: TelemetryEvent) {
            device.events += event
        }
    }

    private val device = Device()

    private fun launch(available: Boolean = true) = EvaluatorViewModel(FakeCollector(device, available), demo = false)

    private val EvaluatorViewModel.reports get() = panel.value!!.pendingReports

    @Test
    fun noWaitingReportShowsNoPromptAndIgnoresChoices() {
        val model = launch()

        assertEquals(PendingReports.None, model.reports)
        assertFalse(model.reportPrompt.value)
        model.sendReports()
        model.discardReports()
        assertEquals(PendingReports.None, model.reports)
        assertEquals(0, device.uploaded)
    }

    @Test
    fun sendingUploadsTheWaitingReportWhileUsageDiagnosticsStayOff() {
        device.pending = 1
        val model = launch()

        assertEquals(PendingReports.Pending, model.reports)
        assertTrue(model.reportPrompt.value)
        assertEquals(UsageDiagnostics.Off, model.panel.value!!.usageDiagnostics)

        model.sendReports()

        assertEquals(1, device.uploaded)
        assertEquals(PendingReports.Sent, model.reports)
        assertEquals("보냈어요", pendingReportsLabel(model.reports))
        assertFalse(model.reportPrompt.value)
        assertFalse(device.usageChoice)
        model.telemetry.finish(model.telemetry.start(TrackedTask.Assessment), TaskResult.Success)
        assertTrue(device.events.isEmpty())
        assertEquals(PendingReports.None, launch().reports)
    }

    @Test
    fun closingThePromptUploadsNothingAndTheReportReturnsAfterRestart() {
        device.pending = 1
        val model = launch()

        model.closeReportPrompt()

        assertFalse(model.reportPrompt.value)
        assertEquals(PendingReports.Pending, model.reports)
        assertEquals(0, device.uploaded)
        assertEquals(1, device.pending)

        val restarted = launch()
        assertTrue(restarted.reportPrompt.value)
        assertEquals(PendingReports.Pending, restarted.reports)
        assertEquals(0, device.uploaded)
    }

    @Test
    fun discardingRemovesTheReportWithoutUploadingIt() {
        device.pending = 2
        val model = launch()

        model.discardReports()

        assertEquals(PendingReports.Discarded, model.reports)
        assertFalse(model.reportPrompt.value)
        assertEquals(0, device.pending)
        assertEquals(0, device.uploaded)
        model.sendReports()
        assertEquals(0, device.uploaded)

        val restarted = launch()
        assertEquals(PendingReports.None, restarted.reports)
        assertFalse(restarted.reportPrompt.value)
    }

    @Test
    fun theUsageDiagnosticsChoiceLeavesWaitingReportsAlone() {
        device.pending = 1
        val model = launch()

        model.setUsageDiagnostics(true)
        model.setUsageDiagnostics(false)

        assertEquals(PendingReports.Pending, model.reports)
        assertTrue(model.reportPrompt.value)
        assertEquals(0, device.uploaded)
        assertEquals(1, device.pending)
    }

    @Test
    fun aFailedChoiceKeepsTheReportWaitingForAnotherTry() {
        device.pending = 1
        device.failNextAction = true
        val model = launch()

        model.sendReports()

        assertEquals(PendingReports.ActionFailed, model.reports)
        assertTrue(model.reportPrompt.value)
        assertEquals(1, device.pending)

        model.discardReports()
        assertEquals(PendingReports.Discarded, model.reports)
        assertEquals(0, device.uploaded)
    }

    @Test
    fun aLaterAnswerFromTheCollectorStillOpensThePrompt() {
        device.pending = 1
        device.answerLater = true
        val model = launch()

        assertEquals(PendingReports.None, model.reports)
        assertFalse(model.reportPrompt.value)

        device.answerCheck()

        assertEquals(PendingReports.Pending, model.reports)
        assertTrue(model.reportPrompt.value)
    }

    @Test
    fun unavailableCollectorNeverChecksSendsOrPrompts() {
        device.pending = 1
        val model = launch(available = false)

        model.sendReports()

        assertEquals(0, device.checks)
        assertEquals(PendingReports.None, model.reports)
        assertFalse(model.reportPrompt.value)
        assertEquals(0, device.uploaded)
        assertEquals(1, device.pending)
    }
}
