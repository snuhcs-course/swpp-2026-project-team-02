package com.swpp.licenseplanner.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.swpp.licenseplanner.diagnostics.EvaluatorCollector
import com.swpp.licenseplanner.diagnostics.StabilityReports
import com.swpp.licenseplanner.diagnostics.TaskTelemetry
import com.swpp.licenseplanner.diagnostics.taskTelemetry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The usage-diagnostics state the tester sees. */
enum class UsageDiagnostics { Off, On, Unavailable }

/** Crash and ANR reports awaiting the tester's choice on this launch. */
enum class PendingReports {
    /** Nothing waiting, or the collector is unavailable. */
    None,

    /** Reports are waiting for 보내기 or 삭제. */
    Pending,

    /** The last 보내기 or 삭제 failed; the reports are still waiting. */
    ActionFailed,

    /** The tester sent the reports. */
    Sent,

    /** The tester deleted the reports. */
    Discarded,
}

/** What the evaluator's `테스트 참여 및 피드백` dialog shows. */
data class EvaluatorPanel(
    val phase: String,
    val usageDiagnostics: UsageDiagnostics,
    val pendingReports: PendingReports = PendingReports.None,
) {
    /** Only Beta offers an in-app problem report; Alpha problems go on the observer sheet. */
    val offersProblemReport: Boolean get() = phase == BETA_PHASE

    private companion object {
        const val BETA_PHASE = "beta"
    }
}

/**
 * Owns this build's evaluator collector and the task telemetry built on it, so that one
 * telemetry instance serves the whole activity and a withdrawal reaches every open attempt.
 * Ordinary builds have no collector: no panel and [TaskTelemetry.Off].
 */
class EvaluatorViewModel(private val collector: EvaluatorCollector?, demo: Boolean) : ViewModel() {
    val telemetry: TaskTelemetry = collector.taskTelemetry(demo)

    private var reports = PendingReports.None

    private val _panel = MutableStateFlow(collector?.let(::panelOf))

    /** Null in ordinary builds, which show no evaluator entry. */
    val panel: StateFlow<EvaluatorPanel?> = _panel.asStateFlow()

    private val _reportPrompt = MutableStateFlow(false)

    /** True while Home should offer the waiting reports; closing it leaves them waiting. */
    val reportPrompt: StateFlow<Boolean> = _reportPrompt.asStateFlow()

    init {
        // Each launch asks once; an unavailable collector offers nothing.
        val launched = collector
        if (launched != null && launched.available) {
            runCatching {
                launched.stabilityReports.checkPending { found ->
                    if (found && reports == PendingReports.None) {
                        reports = PendingReports.Pending
                        _reportPrompt.value = true
                        _panel.value = panelOf(launched)
                    }
                }
            }
        }
    }

    /**
     * Saves the tester's choice. Withdrawal discards open attempts before the collector clears
     * its data; an unavailable collector cannot be turned on.
     */
    fun setUsageDiagnostics(enabled: Boolean) {
        val collector = collector ?: return
        if (enabled && !collector.available) return
        if (!enabled) telemetry.withdraw()
        runCatching { collector.setUsageDiagnostics(enabled) }
        _panel.value = panelOf(collector)
    }

    /** Uploads the waiting reports, independently of the usage-diagnostics choice. */
    fun sendReports() = decideReports(PendingReports.Sent) { it.send() }

    /** Deletes the waiting reports without uploading them. */
    fun discardReports() = decideReports(PendingReports.Discarded) { it.discard() }

    /** Closes the Home prompt; the reports stay waiting in the participation dialog. */
    fun closeReportPrompt() {
        _reportPrompt.value = false
    }

    private fun decideReports(outcome: PendingReports, action: (StabilityReports) -> Unit) {
        val collector = collector ?: return
        if (reports != PendingReports.Pending && reports != PendingReports.ActionFailed) return
        reports = if (runCatching { action(collector.stabilityReports) }.isSuccess) outcome else PendingReports.ActionFailed
        if (reports == outcome) _reportPrompt.value = false
        _panel.value = panelOf(collector)
    }

    private fun panelOf(collector: EvaluatorCollector): EvaluatorPanel {
        val diagnostics = when {
            !collector.available -> UsageDiagnostics.Unavailable
            runCatching { collector.usageDiagnosticsEnabled }.getOrDefault(false) -> UsageDiagnostics.On
            else -> UsageDiagnostics.Off
        }
        return EvaluatorPanel(collector.phase, diagnostics, reports)
    }

    companion object {
        /** Creates the [collector] once, when the activity's view model is first created. */
        fun factory(demo: Boolean, collector: () -> EvaluatorCollector?): ViewModelProvider.Factory = viewModelFactory {
            initializer { EvaluatorViewModel(collector(), demo) }
        }
    }
}
