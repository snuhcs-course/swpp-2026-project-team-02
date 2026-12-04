package com.swpp.licenseplanner.ui

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.swpp.licenseplanner.data.PlanSnapshot
import com.swpp.licenseplanner.data.model.AssessmentResults
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.data.model.TimeWindow
import com.swpp.licenseplanner.domain.CERTIFICATION_ID
import com.swpp.licenseplanner.domain.CERTIFICATION_NAME
import com.swpp.licenseplanner.domain.CurrentLevel
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.Weekday
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

/**
 * A few end-to-end flows on the demo flavor. They locate things by test tag, content
 * description or the few labels a user must read, so layout changes do not break them.
 */
@RunWith(AndroidJUnit4::class)
class SmokeFlowUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val testName = TestName()

    @Test fun launchShowsTheEmptyCalendarHome() = withApp {
        awaitCalendarHome()
        compose.onNodeWithTag("calendar-home").assertIsDisplayed()
        show("아직 만든 계획이 없어요.")
    }

    @Test fun answeringEveryQuestionAndEnteringStudyTimeCreatesAPlanOnTheCalendar() = withApp { host ->
        createFromCalendar()
        click(CERTIFICATION_NAME)
        click("다음")
        click(CurrentLevel.BEGINNER.label)
        click("예시 문항 풀기")
        compose.waitUntil("Bundled onboarding questions load", 10_000) {
            host.viewModel.questionLoad.value == QuestionLoadState.Loaded
        }
        val questions = host.viewModel.form.value.questions
        assertTrue(questions.isNotEmpty())
        for (index in questions.indices) {
            click(UNKNOWN_CHOICE_LABEL)
            click(if (index == questions.lastIndex) "결과 보기" else "다음")
        }
        click("다음")
        pickDate(0, LocalDate.of(2026, 11, 16))
        pickDate(-1, LocalDate.of(2027, 1, 11))
        click("다음")
        waitForText("나에게 맞는 학습 시간")
        for (day in Weekday.entries.filter { it.dayOfWeek.value <= 5 }) setWeekdayMinutes(day)
        click(GENERATE_PLAN)
        host.awaitSaved()
        awaitCalendarHome()
        assertTrue(host.snapshot().plans.single().current.schedules.isNotEmpty())
    }

    @Test fun exitingCreationSavesADraftThatHomeOffersToResume() = withApp {
        openCalendarMenu()
        compose.onAllNodesWithText("이어서 만들기").assertCountEquals(0)
        pressBack()
        createFromCalendar()
        click(CERTIFICATION_NAME)
        pressBack()
        click("임시 저장하고 나가기")
        awaitCalendarHome()
        openCalendarMenu()
        show("이어서 만들기")
        click("이어서 만들기")
        show("어떤 자격증을 준비하나요?")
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
        CERTIFICATION_ID, "2026/11/09/00/00", "2026/11/30/00/00", "beginner",
        AssessmentResults(CERTIFICATION_ID, emptyList()),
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

    /** [index] counts the date fields in order; a negative index counts from the last one. */
    private fun pickDate(index: Int, date: LocalDate) {
        val fields = hasClickAction() and hasText("›")
        val at = if (index >= 0) index else compose.onAllNodes(fields).fetchSemanticsNodes().size + index
        compose.onAllNodes(fields)[at].performScrollTo().performClick()
        compose.onNodeWithContentDescription("Switch to text input mode").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement(date.format(DateTimeFormatter.ofPattern("MMddyyyy", Locale.US)))
        click("확인")
    }

    private fun setWeekdayMinutes(day: Weekday) {
        val field = hasTestTag("study-duration-${day.key}")
        if (compose.onAllNodes(hasText("분 단위로 직접 입력하기")).fetchSemanticsNodes().isNotEmpty()) click("분 단위로 직접 입력하기")
        if (compose.onAllNodes(field).fetchSemanticsNodes().isEmpty()) clickDescription("${day.label}요일 시간대 추가")
        else compose.onNode(field).performScrollTo().performClick()
        setWindowTime("study-window-start", 18)
        setWindowTime("study-window-end", 19)
        click("확인")
    }

    private fun setWindowTime(field: String, hour: Int) {
        compose.onNodeWithTag(field).performClick()
        compose.onNodeWithTag("time-input-hour").performTextReplacement("%02d".format(hour))
        compose.onNodeWithTag("time-input-minute").performTextReplacement("00")
        compose.onNodeWithTag("study-clock-confirm").performClick()
    }

    private fun waitForText(text: String) = compose.waitUntil("Screen shows $text", 10_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun dialogFirst(matcher: SemanticsMatcher): SemanticsMatcher {
        val dialog = matcher and hasAnyAncestor(isDialog())
        return if (compose.onAllNodes(dialog).fetchSemanticsNodes().isNotEmpty()) dialog else matcher
    }

    private fun show(text: String) {
        val matcher = dialogFirst(hasText(text))
        scrollTo(matcher)
        compose.onNode(matcher).assertIsDisplayed()
    }

    private fun click(text: String) {
        val matcher = dialogFirst(hasText(text) and hasClickAction())
        scrollTo(matcher)
        compose.onNode(matcher).performClick()
    }

    private fun clickDescription(description: String) {
        val matcher = hasContentDescription(description) and hasClickAction()
        scrollTo(matcher)
        compose.onNode(matcher).performClick()
    }

    private fun scrollTo(matcher: SemanticsMatcher) {
        if (compose.onAllNodes(matcher and hasAnyAncestor(isDialog())).fetchSemanticsNodes().isNotEmpty()) {
            if (!compose.onNode(matcher).isDisplayed()) compose.onNode(matcher).performScrollTo()
            return
        }
        if (compose.onNode(matcher).isDisplayed() &&
            compose.onAllNodes(matcher and hasAnyAncestor(hasScrollAction())).fetchSemanticsNodes().isEmpty()) return
        if (compose.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes().isNotEmpty()) {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(matcher)
        } else compose.onNode(matcher).performScrollTo()
    }

    private companion object {
        const val UNKNOWN_CHOICE_LABEL = "잘 모르겠어요"
        const val GENERATE_PLAN = "학습 계획 생성하기"
    }
}
