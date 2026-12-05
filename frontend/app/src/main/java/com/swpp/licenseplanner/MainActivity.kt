package com.swpp.licenseplanner

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swpp.licenseplanner.diagnostics.EvaluatorBuild
import com.swpp.licenseplanner.ui.AppNavigation
import com.swpp.licenseplanner.ui.EvaluatorViewModel
import com.swpp.licenseplanner.ui.PlanFormViewModel
import com.swpp.licenseplanner.ui.theme.LicensePlannerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        com.swpp.licenseplanner.ui.theme.ScheduleColors.load(applicationContext)
        setContent {
            LicensePlannerTheme {
                // Ordinary builds have no collector, so their telemetry records nothing.
                val evaluator: EvaluatorViewModel = viewModel(
                    factory = EvaluatorViewModel.factory(BuildConfig.DEMO_MODE) { EvaluatorBuild.collector(applicationContext) },
                )
                // Activity-scoped: one form state for the whole flow.
                val formViewModel: PlanFormViewModel = viewModel(factory = PlanFormViewModel.factory(evaluator.telemetry))
                AppNavigation(formViewModel, evaluator, EvaluatorBuild.diagnosticsExtras)
            }
        }
    }
}
