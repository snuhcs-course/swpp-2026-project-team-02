package com.swpp.licenseplanner.ui

import com.swpp.licenseplanner.diagnostics.TelemetryEvent
import com.swpp.licenseplanner.diagnostics.TaskTelemetry
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertCountEquals
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.swpp.licenseplanner.data.PlanSnapshot
import com.swpp.licenseplanner.data.model.AssessmentResults
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.data.model.TimeWindow
import com.swpp.licenseplanner.domain.Certifications
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.Weekday
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

/**
 * Smoke coverage for the demo calendar and the state that survives leaving a flow.
 */
@RunWith(AndroidJUnit4::class)
class SmokeFlowUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val testName = TestName()

    @Test fun launchShowsTheEmptyCalendarHome() = withApp { host ->
        awaitCalendarHome()
        compose.onNodeWithTag("calendar-home").assertIsDisplayed()
        assertTrue(host.viewModel.plans.value.isEmpty())
    }

    @Test fun exitingCreationSavesADraftThatHomeOffersToResume() = withApp { host ->
        openCalendarMenu()
        compose.onAllNodesWithContentDescription("이어서 만들기").assertCountEquals(0)
        clickDescription("빠른 메뉴 닫기")
        createFromCalendar()
        click(Certifications.all.first().name)
        pressBack()
        click("임시 저장하고 나가기")
        awaitCalendarHome()
        openCalendarMenu()
        clickDescription("이어서 만들기")
        compose.onNodeWithText(Certifications.all.first().name).assertIsDisplayed()
        assertEquals(Certifications.all.first().id, host.viewModel.form.value.certificationId)
    }

    @Test fun hidingAPlanRemovesItsSessionsFromTheCalendarAndSurvivesRelaunch() = withApp { host ->
        host.deviceDate = LocalDate.of(2026, 11, 28)
        val topics = listOf("공통 주제 첫 계획", "공통 주제 둘째 계획")
        val plans = topics.mapIndexed { index, topic ->
            val row = ScheduleRow("study-1", "2026/11/28/18/00", "2026/11/28/19/00", topic)
            SessionPlan.register(index + 1, seededRequest(), StudyPlanResponse(listOf(row)), true)
        }
        host.seedSnapshot(PlanSnapshot(plans))
        host.recreate()
        dismissStartupToday()
        // Month cells deliberately collapse overflow into +N on smaller displays.
        // Verify the date's complete entry count, not which chip fits in the cell.
        val bothPlans = "2026년 11월 28일, 일정 2개"
        val visiblePlan = "2026년 11월 28일, 일정 1개"
        compose.waitUntil("Both plans contribute to the calendar date", 10_000) {
            compose.onAllNodesWithContentDescription(bothPlans).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription(bothPlans).assertIsDisplayed()

        clickDescription("계획 목록")
        compose.onNodeWithContentDescription("계획 2 달력에 표시").performScrollTo()
            .assertIsDisplayed().assertIsOn().performClick().assertIsOff()
        // The drawer no longer has an X. Dispatch Back to the test Activity
        // after dismissing its startup modal, then await the closed drawer.
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil("Plan drawer closes and the visible plan returns", 10_000) {
            compose.onAllNodesWithContentDescription("계획 목록 도움말").fetchSemanticsNodes().isEmpty() &&
                compose.onAllNodesWithContentDescription(visiblePlan).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription(visiblePlan).assertIsDisplayed()
        compose.onAllNodesWithText(topics[1]).assertCountEquals(0)

        host.recreate()
        dismissStartupToday()
        compose.onNodeWithContentDescription(visiblePlan).assertIsDisplayed()
        compose.onAllNodesWithText(topics[1]).assertCountEquals(0)
        clickDescription("계획 목록")
        compose.onNodeWithContentDescription("계획 2 달력에 표시").performScrollTo().assertIsDisplayed().assertIsOff()
    }

    @Test fun automaticMoveIsCountedFromItsExposureAndEndsOnceWhenTheEditorIsClosed() = withApp { host ->
        val events = java.util.Collections.synchronizedList(mutableListOf<TelemetryEvent>())
        host.telemetry = TaskTelemetry({ events += it }, "alpha", "demo", consented = { true })
        fun stages() = events.filter { it.name == TaskTelemetry.STAGE }.map {
            listOf("task", "source", "stage", "outcome").joinToString(":") { key -> it.params[key].toString() }
        }
        fun cancelled() = events.filter { it.name == TaskTelemetry.RESULT && it.params["source"] == "calendar_auto" }.map {
            "${it.params["task"]}:${it.params["source"]}:${it.params["result"]}"
        }
        host.deviceDate = LocalDate.of(2026, 11, 16)
        host.deviceMinute = LocalDate.of(2026, 11, 16).atTime(9, 0)
        val row = ScheduleRow("study-1", "2026/11/17/18/00", "2026/11/17/19/00", "자동 이동 주제")
        host.seedSnapshot(PlanSnapshot(listOf(SessionPlan.register(1, seededRequest(), StudyPlanResponse(listOf(row)), true))))
        host.recreate()
        compose.onAllNodesWithText("자동 이동 주제").onFirst().performClick()
        compose.waitUntil("The automatic action is shown", 10_000) {
            compose.onAllNodesWithText("자동으로 옮기기").fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        assertEquals(listOf("adjust_auto:calendar_auto:presentation:eligible"), stages())

        click("자동으로 옮기기")
        compose.waitUntil("The suggestion opens on the calendar", 10_000) {
            compose.onAllNodesWithText("취소").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(listOf("adjust_auto:calendar_auto:presentation:eligible", "adjust_auto:calendar_auto:search:suggested"), stages())
        assertTrue(events.none { it.name == TaskTelemetry.RESULT })

        click("취소")
        compose.waitForIdle()
        // Closing the editor returns to the session, a newly opened detail that counts as a new exposure.
        compose.waitUntil("The session detail is shown again", 10_000) {
            compose.onAllNodesWithText("자동으로 옮기기").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(listOf("presentation:eligible", "search:suggested", "review:dismissed", "presentation:eligible"),
            stages().map { it.substringAfter("calendar_auto:") })
        assertEquals(listOf("adjust_auto:calendar_auto:cancelled"), cancelled())
        assertEquals(1, events.filter { it.name == TaskTelemetry.START }.count { it.params["task"] == "adjust_auto" })
    }

    private fun seededRequest() = StudyPlanRequest(
        Certifications.all.first().id, "2026/11/09/00/00", "2026/11/30/00/00", "beginner",
        AssessmentResults(Certifications.all.first().id, emptyList()),
        7, Weekday.entries.associate { it.key to listOf(TimeWindow("18:00", durationMinutes = 240)) })

    private fun withApp(block: (DemoUiHost) -> Unit) {
        val host = DemoUiHost(compose, testName.methodName)
        try {
            host.start()
            block(host)
        } catch (thrown: Throwable) {
            try { host.capture("failure") } catch (diagnostic: Throwable) { thrown.addSuppressed(diagnostic) }
            throw thrown
        } finally {
            host.close()
        }
    }

    private fun awaitCalendarHome() = compose.waitUntil("Calendar home is shown", 10_000) {
        compose.onAllNodesWithTag("calendar-home").fetchSemanticsNodes().isNotEmpty()
    }

    private fun dismissStartupToday() {
        compose.waitUntil("Today's startup popup is shown", 10_000) {
            compose.onAllNodesWithContentDescription("오늘의 일정 닫기").fetchSemanticsNodes().isNotEmpty()
        }
        clickDescription("오늘의 일정 닫기")
        compose.waitUntil("Today's popup is dismissed", 10_000) {
            compose.onAllNodesWithContentDescription("오늘의 일정 닫기").fetchSemanticsNodes().isEmpty()
        }
        awaitCalendarHome()
    }

    private fun openCalendarMenu() = clickDescription("빠른 메뉴 열기")

    private fun createFromCalendar() {
        openCalendarMenu()
        clickDescription("학습 계획 생성")
    }

    private fun pressBack() {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
    }

    private fun click(text: String) {
        compose.onNodeWithText(text).performClick()
    }

    private fun clickDescription(description: String) {
        compose.onNodeWithContentDescription(description).performClick()
    }
}
