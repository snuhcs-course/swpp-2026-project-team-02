package com.swpp.licenseplanner.diagnostics

import android.content.Context
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable

/** Ordinary builds have no evaluator collector. */
object EvaluatorBuild {
    @Suppress("UNUSED_PARAMETER")
    fun collector(context: Context): EvaluatorCollector? = null

    /** Ordinary builds add nothing to the evaluator dialog, which they never show. */
    val diagnosticsExtras: @Composable ColumnScope.() -> Unit = {}
}
