package com.swpp.licenseplanner.ui

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
        compose.onAllNodesWithText("이어서 만들기").assertCountEquals(0)
        pressBack()
        createFromCalendar()
        click(Certifications.all.first().name)
        pressBack()
        click("임시 저장하고 나가기")
        awaitCalendarHome()
        openCalendarMenu()
        click("이어서 만들기")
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
        compose.onAllNodesWithText(topics[1]).onFirst().assertExists()

        clickDescription("계획 목록")
        compose.onNodeWithContentDescription("계획 2 달력에 표시").assertIsOn().performClick().assertIsOff()
        clickDescription("계획 목록 닫기")
        compose.onAllNodesWithText(topics[0]).onFirst().assertExists()
        compose.onAllNodesWithText(topics[1]).assertCountEquals(0)

        host.recreate()
        compose.onAllNodesWithText(topics[1]).assertCountEquals(0)
        clickDescription("계획 목록")
        compose.onNodeWithContentDescription("계획 2 달력에 표시").assertIsOff()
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

    private fun openCalendarMenu() = clickDescription("계획 또는 일정 생성")

    private fun createFromCalendar() {
        openCalendarMenu()
        click("학습 계획 생성")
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
