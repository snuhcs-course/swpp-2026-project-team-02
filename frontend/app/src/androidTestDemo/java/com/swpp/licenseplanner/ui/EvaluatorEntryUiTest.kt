package com.swpp.licenseplanner.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.swpp.licenseplanner.diagnostics.ActiveDayLog
import com.swpp.licenseplanner.diagnostics.EvaluatorCollector
import com.swpp.licenseplanner.diagnostics.MemoryActiveDayLog
import com.swpp.licenseplanner.diagnostics.TelemetryEvent
import com.swpp.licenseplanner.ui.components.EvaluatorDialog
import com.swpp.licenseplanner.ui.screens.CalendarHomeState
import com.swpp.licenseplanner.ui.screens.HomeScreen
import com.swpp.licenseplanner.ui.theme.LicensePlannerTheme
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The plan-list drawer's participation entry and its diagnostics dialog, driven by a fake collector. */
@RunWith(AndroidJUnit4::class)
class EvaluatorEntryUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private class Device {
        var choice = false
        var collectionEnabled = false
        var resets = 0
    }

    private class FakeCollector(
        private val device: Device,
        override val phase: String = "alpha",
        override val available: Boolean = true,
    ) : EvaluatorCollector {
        override val usageDiagnosticsEnabled: Boolean get() = device.choice
        override val activeDays: ActiveDayLog = MemoryActiveDayLog()

        override fun setUsageDiagnostics(enabled: Boolean) {
            device.choice = enabled
            device.collectionEnabled = enabled
            if (!enabled) device.resets++
        }

        override fun emit(event: TelemetryEvent) = Unit
    }

    private val model = mutableStateOf<EvaluatorViewModel?>(null)

    /** Home with the evaluator entry wired as in the app's navigation. */
    @Composable
    private fun Host(evaluator: EvaluatorViewModel) {
        val panel = evaluator.panel.collectAsState().value
        var open by remember { mutableStateOf(false) }
        val today = LocalDate.of(2026, 11, 29)
        HomeScreen(
            calendar = remember { CalendarHomeState(today) },
            currentDate = { today },
            plans = emptyList(),
            savedPlans = emptyList(),
            storage = PlanStorage.Ready,
            hasDraft = false,
            onResume = {},
            onCreate = {},
            onAdjust = {},
            onOpenPlan = {},
            onRetryLoad = {},
            onRetrySave = {},
            onEvaluator = panel?.let { { open = true } },
        )
        if (open && panel != null) EvaluatorDialog(panel, evaluator::setUsageDiagnostics, onClose = { open = false })
    }

    /** Shows Home for a new process on the same device. */
    private fun launch(collector: EvaluatorCollector?) {
        compose.runOnUiThread { model.value = EvaluatorViewModel(collector, demo = true) }
        compose.waitForIdle()
    }

    private fun setUp() {
        compose.setContent {
            LicensePlannerTheme { model.value?.let { current -> key(current) { Host(current) } } }
        }
    }

    private fun openPlanList() {
        compose.onNodeWithContentDescription("계획 목록").performClick()
    }

    private fun openEntry() {
        openPlanList()
        compose.onNodeWithText(ENTRY).assertIsDisplayed().performClick()
        compose.onNodeWithText("사용 진단").assertIsDisplayed()
    }

    @Test
    fun diagnosticsStartOffAndEnableAndWithdrawalHoldAcrossRestart() {
        val device = Device()
        launch(FakeCollector(device))
        setUp()

        openEntry()
        compose.onNodeWithText("꺼짐").assertIsDisplayed()
        compose.onNodeWithText("문제 신고", substring = true).assertDoesNotExist()
        compose.onNodeWithText(ENABLE).performScrollTo().performClick()
        compose.onNodeWithText("켜짐").assertIsDisplayed()
        assertTrue(device.collectionEnabled)

        launch(FakeCollector(device))
        openEntry()
        compose.onNodeWithText("켜짐").assertIsDisplayed()
        compose.onNodeWithText(WITHDRAW).performScrollTo().performClick()
        compose.onNodeWithText("꺼짐").assertIsDisplayed()
        assertFalse(device.collectionEnabled)
        assertEquals(1, device.resets)

        launch(FakeCollector(device))
        openEntry()
        compose.onNodeWithText("꺼짐").assertIsDisplayed()
        compose.onNodeWithText(ENABLE).assertExists()
        compose.onNodeWithText("닫기").performClick()
        compose.onNodeWithText("사용 진단").assertDoesNotExist()
    }

    @Test
    fun unavailableCollectorShowsUnavailableWithoutAnEnableAction() {
        val device = Device().apply { choice = true }
        launch(FakeCollector(device, available = false))
        setUp()

        openEntry()
        compose.onNodeWithText("사용할 수 없음").assertIsDisplayed()
        compose.onNodeWithText("사용 진단을 쓸 수 없어요").assertExists()
        compose.onNodeWithText(ENABLE).assertDoesNotExist()
        compose.onNodeWithText(WITHDRAW).assertDoesNotExist()
        compose.onNodeWithText("켜짐").assertDoesNotExist()
    }

    @Test
    fun ordinaryBuildShowsNoEntry() {
        launch(collector = null)
        setUp()

        compose.onNodeWithContentDescription("계획 또는 일정 생성").assertIsDisplayed()
        openPlanList()
        compose.onNodeWithText("전체 학습 현황").assertIsDisplayed()
        compose.onNodeWithText(ENTRY).assertDoesNotExist()
    }

    private companion object {
        const val ENTRY = "테스트 참여 및 피드백"
        const val ENABLE = "동의하고 사용 진단 켜기"
        const val WITHDRAW = "사용 진단 끄기"
    }
}
