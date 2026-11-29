package com.swpp.licenseplanner.ui

import com.swpp.licenseplanner.diagnostics.ActiveDayLog
import com.swpp.licenseplanner.diagnostics.EvaluatorCollector
import com.swpp.licenseplanner.diagnostics.MemoryActiveDayLog
import com.swpp.licenseplanner.diagnostics.ProblemReportForm
import com.swpp.licenseplanner.diagnostics.ReportFormOpener
import com.swpp.licenseplanner.diagnostics.ReportMetadata
import com.swpp.licenseplanner.diagnostics.TaskResult
import com.swpp.licenseplanner.diagnostics.TaskTelemetry
import com.swpp.licenseplanner.diagnostics.TelemetryEvent
import com.swpp.licenseplanner.diagnostics.TrackedTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Beta's problem report: preview, browser handoff and the copyable fallback, with fakes. */
class ProblemReportViewModelTest {
    private class FakeCollector(
        override val phase: String = "beta",
        override val available: Boolean = true,
        override val problemReportForm: ProblemReportForm? = FORM,
    ) : EvaluatorCollector {
        var choice = false
        var choiceChanges = 0
        val events = mutableListOf<TelemetryEvent>()
        override val usageDiagnosticsEnabled: Boolean get() = choice
        override val activeDays: ActiveDayLog = MemoryActiveDayLog()

        override fun setUsageDiagnostics(enabled: Boolean) {
            choice = enabled
            choiceChanges++
        }

        override fun emit(event: TelemetryEvent) {
            events += event
        }
    }

    /** Records each form the app asked to open; [opens] is false when no browser is installed. */
    private class Browser(private val opens: Boolean = true, private val fails: Boolean = false) : ReportFormOpener {
        val opened = mutableListOf<String>()

        override fun open(url: String): Boolean {
            if (fails) error("no activity for $url")
            opened += url
            return opens
        }
    }

    private val metadata = ReportMetadata("0.1.0", 12, "samsung SM-S918N", "14 (API 34)")

    private fun launch(collector: EvaluatorCollector?) = EvaluatorViewModel(collector, demo = false) { metadata }

    private fun EvaluatorViewModel.report() = panel.value?.problemReport

    @Test
    fun betaPreviewsTheDetailsBeforeOpeningAnything() {
        val collector = FakeCollector()
        val model = launch(collector)
        val browser = Browser()

        assertEquals(ProblemReport.Closed, model.report())
        model.startProblemReport()

        assertEquals(ProblemReport.Preview(metadata), model.report())
        assertTrue(browser.opened.isEmpty())
        assertTrue(collector.events.isEmpty())
    }

    @Test
    fun openingPassesOnlyThePreviewedDetailsAndSubmitsNothing() {
        val collector = FakeCollector()
        collector.choice = true
        val model = launch(collector)
        val browser = Browser()

        model.startProblemReport()
        model.openReportForm(browser)

        assertEquals(listOf(FORM.prefilledUrl(metadata)), browser.opened)
        assertEquals(ProblemReport.Opened(metadata), model.report())
        // Neither the preview nor the handoff records an event or changes the diagnostics choice.
        assertTrue(collector.events.isEmpty())
        assertEquals(0, collector.choiceChanges)
        assertEquals(UsageDiagnostics.On, model.panel.value?.usageDiagnostics)
    }

    @Test
    fun closingTheOpenedFormWithoutSubmittingLeavesNothingSent() {
        val collector = FakeCollector()
        val model = launch(collector)
        val browser = Browser()

        model.startProblemReport()
        model.openReportForm(browser)
        model.closeProblemReport()

        assertEquals(ProblemReport.Closed, model.report())
        assertEquals(1, browser.opened.size)
        assertTrue(collector.events.isEmpty())
        // A closed report cannot be reopened without a new preview.
        model.openReportForm(browser)
        assertEquals(1, browser.opened.size)
    }

    @Test
    fun cancellingThePreviewOpensNoForm() {
        val model = launch(FakeCollector())
        val browser = Browser()

        model.startProblemReport()
        model.closeProblemReport()
        model.openReportForm(browser)

        assertEquals(ProblemReport.Closed, model.report())
        assertTrue(browser.opened.isEmpty())
    }

    @Test
    fun withoutABrowserTheDetailsAreOfferedForCopyingAndTheAppStaysUsable() {
        val collector = FakeCollector()
        val model = launch(collector)

        model.startProblemReport()
        model.openReportForm(Browser(opens = false))

        val fallback = model.report() as ProblemReport.CannotOpen
        assertEquals(metadata, fallback.metadata)
        assertEquals(
            "앱 버전: 0.1.0\n빌드: 12\n휴대폰 모델: samsung SM-S918N\nAndroid 버전: 14 (API 34)",
            fallback.metadata.copyText,
        )
        model.setUsageDiagnostics(true)
        model.telemetry.finish(model.telemetry.start(TrackedTask.Assessment), TaskResult.Success)
        assertEquals(listOf(TaskTelemetry.START, TaskTelemetry.RESULT), collector.events.map { it.name })
        model.closeProblemReport()
        assertEquals(ProblemReport.Closed, model.report())
    }

    @Test
    fun aFailedOpenOrMissingFormAlsoFallsBackToCopying() {
        val failing = launch(FakeCollector())
        failing.startProblemReport()
        failing.openReportForm(Browser(fails = true))
        assertEquals(ProblemReport.CannotOpen(metadata), failing.report())

        val unconfigured = launch(FakeCollector(problemReportForm = null))
        val browser = Browser()
        unconfigured.startProblemReport()
        unconfigured.openReportForm(browser)
        assertEquals(ProblemReport.CannotOpen(metadata), unconfigured.report())
        assertTrue(browser.opened.isEmpty())
    }

    @Test
    fun betaOffersTheReportEvenWhenDiagnosticsAreUnavailable() {
        val model = launch(FakeCollector(available = false))
        val browser = Browser()

        model.startProblemReport()
        model.openReportForm(browser)

        assertEquals(UsageDiagnostics.Unavailable, model.panel.value?.usageDiagnostics)
        assertEquals(ProblemReport.Opened(metadata), model.report())
        assertEquals(1, browser.opened.size)
    }

    @Test
    fun alphaAndVerifyBuildsOfferNoProblemReport() {
        for (phase in listOf("alpha", "verify")) {
            val model = launch(FakeCollector(phase = phase))
            val browser = Browser()

            model.startProblemReport()
            model.openReportForm(browser)

            assertFalse(model.panel.value!!.offersProblemReport)
            assertEquals(ProblemReport.Closed, model.report())
            assertTrue(browser.opened.isEmpty())
        }
    }

    @Test
    fun ordinaryBuildsHaveNoReport() {
        val model = launch(collector = null)
        val browser = Browser()

        model.startProblemReport()
        model.openReportForm(browser)

        assertNull(model.panel.value)
        assertTrue(browser.opened.isEmpty())
    }

    private companion object {
        val FORM = ProblemReportForm("https://example.invalid/form/viewform?usp=pp_url", "entry.111", "entry.222")
    }
}
