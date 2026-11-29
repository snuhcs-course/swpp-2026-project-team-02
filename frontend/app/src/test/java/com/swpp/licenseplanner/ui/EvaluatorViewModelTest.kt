package com.swpp.licenseplanner.ui

import com.swpp.licenseplanner.diagnostics.ActiveDayLog
import com.swpp.licenseplanner.diagnostics.EvaluatorCollector
import com.swpp.licenseplanner.diagnostics.MemoryActiveDayLog
import com.swpp.licenseplanner.diagnostics.TaskResult
import com.swpp.licenseplanner.diagnostics.TaskTelemetry
import com.swpp.licenseplanner.diagnostics.TelemetryEvent
import com.swpp.licenseplanner.diagnostics.TrackedTask
import com.swpp.licenseplanner.ui.components.usageDiagnosticsLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The evaluator participation entry and its usage-diagnostics choice, with a fake collector. */
class EvaluatorViewModelTest {
    /** What survives a process restart on one device, plus what the collector SDK was told. */
    private class Device {
        var choice = false
        var collectionEnabled = false
        var resets = 0
        val events = mutableListOf<TelemetryEvent>()
        val activeDays = MemoryActiveDayLog()
    }

    private class FakeCollector(
        private val device: Device,
        override val phase: String = "alpha",
        override val available: Boolean = true,
        private val failEnable: Boolean = false,
    ) : EvaluatorCollector {
        override val usageDiagnosticsEnabled: Boolean get() = device.choice
        override val activeDays: ActiveDayLog get() = device.activeDays

        override fun setUsageDiagnostics(enabled: Boolean) {
            device.choice = enabled
            if (enabled) {
                if (failEnable) {
                    device.choice = false
                    error("collection could not start")
                }
                device.collectionEnabled = true
            } else {
                device.collectionEnabled = false
                device.resets++
            }
        }

        override fun emit(event: TelemetryEvent) {
            device.events += event
        }
    }

    private val device = Device()

    private fun launch(collector: EvaluatorCollector? = FakeCollector(device)) = EvaluatorViewModel(collector, demo = false)

    /** Completes one tracked task, as a feature would. */
    private fun EvaluatorViewModel.completeTask() {
        telemetry.finish(telemetry.start(TrackedTask.Assessment), TaskResult.Success)
    }

    @Test
    fun freshInstallShowsTheEntryWithDiagnosticsOffAndSendsNothing() {
        val model = launch()

        assertEquals(EvaluatorPanel("alpha", UsageDiagnostics.Off), model.panel.value)
        model.completeTask()
        model.telemetry.activeDay(LocalDate.of(2026, 11, 30))
        assertTrue(device.events.isEmpty())
        assertFalse(device.collectionEnabled)
        assertEquals(0, device.resets)
    }

    @Test
    fun enablingRecordsTasksAndTheChoiceSurvivesRestart() {
        val model = launch()
        model.setUsageDiagnostics(true)

        assertEquals(UsageDiagnostics.On, model.panel.value?.usageDiagnostics)
        assertTrue(device.collectionEnabled)
        model.completeTask()
        assertEquals(listOf(TaskTelemetry.START, TaskTelemetry.RESULT), device.events.map { it.name })

        val restarted = launch()
        assertEquals(UsageDiagnostics.On, restarted.panel.value?.usageDiagnostics)
        restarted.completeTask()
        assertEquals(4, device.events.size)
    }

    @Test
    fun withdrawalStopsEventsClearsCollectorDataAndHoldsAcrossRestart() {
        val model = launch()
        model.setUsageDiagnostics(true)
        val open = model.telemetry.start(TrackedTask.Generate)
        val before = device.events.size

        model.setUsageDiagnostics(false)

        assertEquals(UsageDiagnostics.Off, model.panel.value?.usageDiagnostics)
        assertFalse(device.collectionEnabled)
        assertEquals(1, device.resets)
        model.telemetry.finish(open, TaskResult.Success)
        model.completeTask()
        assertEquals(before, device.events.size)

        // An attempt started before withdrawal stays discarded after opting in again.
        model.setUsageDiagnostics(true)
        model.telemetry.finish(open, TaskResult.Success)
        assertEquals(before, device.events.size)
        model.setUsageDiagnostics(false)

        val restarted = launch()
        assertEquals(UsageDiagnostics.Off, restarted.panel.value?.usageDiagnostics)
        restarted.completeTask()
        restarted.telemetry.activeDay(LocalDate.of(2026, 12, 1))
        assertEquals(before, device.events.size)
        assertEquals(2, device.resets)
    }

    @Test
    fun unavailableCollectorNeverClaimsActiveDiagnosticsAndCannotBeEnabled() {
        device.choice = true
        val model = launch(FakeCollector(device, available = false))

        assertEquals(UsageDiagnostics.Unavailable, model.panel.value?.usageDiagnostics)
        assertEquals("사용할 수 없음", usageDiagnosticsLabel(UsageDiagnostics.Unavailable))
        model.setUsageDiagnostics(true)
        model.completeTask()

        assertEquals(UsageDiagnostics.Unavailable, model.panel.value?.usageDiagnostics)
        assertFalse(device.collectionEnabled)
        assertTrue(device.events.isEmpty())
    }

    @Test
    fun aCollectorThatFailsToStartLeavesDiagnosticsOff() {
        val model = launch(FakeCollector(device, failEnable = true))

        model.setUsageDiagnostics(true)

        assertEquals(UsageDiagnostics.Off, model.panel.value?.usageDiagnostics)
        model.completeTask()
        assertTrue(device.events.isEmpty())
    }

    @Test
    fun onlyBetaOffersAProblemReport() {
        assertFalse(launch(FakeCollector(device, phase = "alpha")).panel.value!!.offersProblemReport)
        assertFalse(launch(FakeCollector(device, phase = "verify")).panel.value!!.offersProblemReport)
        assertTrue(launch(FakeCollector(device, phase = "beta")).panel.value!!.offersProblemReport)
    }

    @Test
    fun ordinaryBuildHasNoEntryAndRecordsNothing() {
        val model = launch(collector = null)

        assertNull(model.panel.value)
        assertSame(TaskTelemetry.Off, model.telemetry)
        model.setUsageDiagnostics(true)
        assertNull(model.panel.value)
        assertTrue(device.events.isEmpty())
    }
}
