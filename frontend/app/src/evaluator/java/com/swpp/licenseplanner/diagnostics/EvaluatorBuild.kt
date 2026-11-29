package com.swpp.licenseplanner.diagnostics

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import com.google.firebase.FirebaseApp
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.swpp.licenseplanner.BuildConfig
import java.time.LocalDate

/** Evaluator builds supply a Firebase-backed collector; collection stays off until opt-in. */
object EvaluatorBuild {
    fun collector(context: Context): EvaluatorCollector {
        val application = context.applicationContext
        val available = runCatching {
            FirebaseApp.getApps(application).isNotEmpty() || FirebaseApp.initializeApp(application) != null
        }.getOrDefault(false)
        return FirebaseEvaluatorCollector(
            application,
            BuildConfig.EVALUATOR_PHASE,
            available,
            application.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE),
        ).apply { matchCollectionToChoice() }
    }

    /** Supplied by the distribution (nothing) or the QA source set (stability triggers). */
    val diagnosticsExtras: @Composable ColumnScope.() -> Unit = { EvaluatorDiagnosticsExtras() }

    private const val PREFERENCES = "evaluator_diagnostics"
}

/**
 * Crashlytics keeps crash and ANR reports on the device while automatic collection is off (the
 * manifest default, never changed here). The SDK answers the unsent-report check once per
 * process, so the answer is kept for later activities in the same process.
 */
private object CrashlyticsStabilityReports : StabilityReports {
    private var pending: Boolean? = null
    private var checking = false
    private val waiting = mutableListOf<(Boolean) -> Unit>()

    override fun checkPending(onResult: (Boolean) -> Unit) {
        pending?.let { onResult(it); return }
        waiting += onResult
        if (checking) return
        checking = true
        FirebaseCrashlytics.getInstance().checkForUnsentReports().addOnCompleteListener { task ->
            val found = task.isSuccessful && task.result == true
            pending = found
            checking = false
            val callbacks = waiting.toList()
            waiting.clear()
            callbacks.forEach { it(found) }
        }
    }

    override fun send() {
        FirebaseCrashlytics.getInstance().sendUnsentReports()
        pending = false
    }

    override fun discard() {
        FirebaseCrashlytics.getInstance().deleteUnsentReports()
        pending = false
    }
}

private class FirebaseEvaluatorCollector(
    private val context: Context,
    override val phase: String,
    override val available: Boolean,
    private val preferences: SharedPreferences,
) : EvaluatorCollector {
    override val usageDiagnosticsEnabled: Boolean
        get() = preferences.getBoolean(USAGE_DIAGNOSTICS, false)

    override val stabilityReports: StabilityReports =
        if (available) CrashlyticsStabilityReports else StabilityReports.None

    override val problemReportForm: ProblemReportForm? = ProblemReportForm.of(
        BuildConfig.EVALUATOR_FEEDBACK_URL,
        BuildConfig.EVALUATOR_FEEDBACK_BUILD_FIELD,
        BuildConfig.EVALUATOR_FEEDBACK_DEVICE_FIELD,
    )

    override val activeDays: ActiveDayLog = object : ActiveDayLog {
        override fun claim(phase: String, day: LocalDate): Boolean {
            val key = ACTIVE_DAY_PREFIX + phase
            if (preferences.getString(key, null) == day.toString()) return false
            preferences.edit().putString(key, day.toString()).apply()
            return true
        }
    }

    /** Collection follows the saved choice; the manifest keeps it off until then. */
    fun matchCollectionToChoice() {
        if (!available) return
        runCatching { analytics().setAnalyticsCollectionEnabled(usageDiagnosticsEnabled) }
    }

    override fun setUsageDiagnostics(enabled: Boolean) {
        if (enabled) {
            check(available) { "diagnostics unavailable" }
            preferences.edit().putBoolean(USAGE_DIAGNOSTICS, true).commit()
            runCatching { analytics().setAnalyticsCollectionEnabled(true) }.onFailure {
                preferences.edit().putBoolean(USAGE_DIAGNOSTICS, false).commit()
                throw it
            }
        } else {
            preferences.edit().putBoolean(USAGE_DIAGNOSTICS, false).commit()
            if (!available) return
            analytics().run {
                setAnalyticsCollectionEnabled(false)
                resetAnalyticsData()
            }
        }
    }

    private fun analytics(): FirebaseAnalytics = FirebaseAnalytics.getInstance(context)

    override fun emit(event: TelemetryEvent) {
        if (!available) return
        val bundle = Bundle()
        event.params.forEach { (key, value) ->
            when (value) {
                is String -> bundle.putString(key, value)
                is Long -> bundle.putLong(key, value)
            }
        }
        analytics().logEvent(event.name, bundle)
    }

    private companion object {
        const val USAGE_DIAGNOSTICS = "usage_diagnostics"
        const val ACTIVE_DAY_PREFIX = "active_day_"
    }
}
