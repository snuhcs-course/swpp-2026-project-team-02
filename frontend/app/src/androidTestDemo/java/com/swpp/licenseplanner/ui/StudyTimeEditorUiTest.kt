package com.swpp.licenseplanner.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.swpp.licenseplanner.data.PlanEditSource
import com.swpp.licenseplanner.data.model.AssessmentResults
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.domain.Certifications
import com.swpp.licenseplanner.domain.PlanStats
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.StudyAvailability
import com.swpp.licenseplanner.domain.WeekWindows
import com.swpp.licenseplanner.domain.Weekday
import com.swpp.licenseplanner.domain.WindowSpec
import com.swpp.licenseplanner.ui.screens.CalendarExamPreview
import com.swpp.licenseplanner.ui.screens.ExamPreviewSheet
import com.swpp.licenseplanner.ui.screens.PlanDetailActions
import com.swpp.licenseplanner.ui.screens.PlanDetailScreen
import com.swpp.licenseplanner.ui.screens.StudyTimeEditor
import com.swpp.licenseplanner.ui.screens.StudyTimePreviewEyebrow
import com.swpp.licenseplanner.ui.screens.studyTimePreviewSummary
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.LocalTime

/** The study-time editor, the plan detail action and the preview sheet, rendered on their own. */
@RunWith(AndroidJUnit4::class)
class StudyTimeEditorUiTest {
    @get:Rule val compose = createComposeRule()

    private val today = LocalDate.of(2026, 11, 16)
    private val initial: WeekWindows = mapOf(
        Weekday.MONDAY to listOf(WindowSpec(LocalTime.of(19, 0), 120)),
        Weekday.WEDNESDAY to listOf(WindowSpec(LocalTime.of(20, 0), 120)),
    )

    private fun ready(week: WeekWindows) = StudyTimeImpact.Ready(StudyAvailability(week), emptyList<PlanEditSource>())

    private fun show(
        overrides: Map<LocalDate, WeekWindows> = emptyMap(),
        impact: (WeekWindows) -> StudyTimeImpact = { week ->
            when {
                week.isEmpty() -> StudyTimeImpact.Invalid("공부 시간을 한 곳 이상 넣어 주세요.")
                week == initial -> StudyTimeImpact.Unchanged
                else -> ready(week)
            }
        },
        onCancel: () -> Unit = {},
        onConfirm: (WeekWindows) -> Unit = {},
    ) = compose.setContent { StudyTimeEditor(initial, overrides, today, { impact(it.base) }, busy = false, onCancel = onCancel, onConfirm = { onConfirm(it.base) }) }

    @Test fun opensWithExactlyTheCurrentTimesAndClosingChangesNothing() {
        var cancelled = 0
        var confirmed = 0
        show(onCancel = { cancelled++ }, onConfirm = { confirmed++ })
        compose.onNodeWithContentDescription("주간 공부 시간표: 월 19:00–21:00; 수 20:00–22:00").assertIsDisplayed()
        compose.onNodeWithText("주 2일 · 4시간").assertIsDisplayed()
        compose.onNodeWithTag("study-time-impact").assertTextContains("지금 공부 시간과 같아요.")
        compose.onNodeWithText("변경 예정 보기").assertIsNotEnabled()
        compose.onNodeWithContentDescription("계획으로 돌아가기").performClick()
        compose.runOnIdle {
            assertEquals(1, cancelled)
            assertEquals(0, confirmed)
        }
    }

    @Test fun anEmptyWeekIsExplainedAndNothingIsConfirmed() {
        var confirmed = 0
        var cancelled = 0
        show(onCancel = { cancelled++ }, onConfirm = { confirmed++ })
        compose.onNodeWithText("설정").performClick()
        compose.onNodeWithContentDescription("월요일 시간대 1 삭제").performScrollTo().performClick()
        compose.onNodeWithContentDescription("수요일 시간대 1 삭제").performScrollTo().performClick()
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        compose.onNodeWithTag("study-time-impact").assertTextContains("공부 시간을 한 곳 이상 넣어 주세요.")
        compose.onNodeWithText("변경 예정 보기").assertIsNotEnabled()
        compose.runOnIdle {
            assertEquals(0, confirmed)
            assertEquals(0, cancelled)
        }
    }

    @Test fun aChangedWeekIsConfirmedWithTheDrawnTimes() {
        var confirmed: WeekWindows? = null
        show(onConfirm = { confirmed = it })
        compose.onNodeWithText("설정").performClick()
        compose.onNodeWithContentDescription("수요일 시간대 1 삭제").performScrollTo().performClick()
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        compose.onNodeWithText("저장하기").performClick()
        compose.runOnIdle { assertEquals(mapOf(Weekday.MONDAY to initial.getValue(Weekday.MONDAY)), confirmed) }
    }

    @Test fun weeksWithTheirOwnTimesCanBeViewedAndEdited() {
        show(overrides = mapOf(today.plusWeeks(1) to initial))
        compose.onNodeWithContentDescription("다음 주").performClick()
        compose.onNodeWithTag("availability-palette").performClick()
        compose.onNodeWithText("이번 주 추가").assertIsDisplayed()
        compose.onNodeWithTag("availability-palette").performClick()
        compose.onNodeWithText("이번 주 쉬어요").assertIsDisplayed()
        compose.onNodeWithContentDescription("이전 주").performClick()
    }

    @Test fun paletteSelectionAloneDoesNotSubmitChanges() {
        var submitted = 0
        show(onConfirm = { submitted++ })
        repeat(3) { compose.onNodeWithTag("availability-palette").performClick() }
        compose.onNodeWithText("변경 예정 보기").assertIsNotEnabled()
        compose.runOnIdle { assertEquals(0, submitted) }
    }

    private fun plan(demo: Boolean) = SessionPlan.register(1,
        StudyPlanRequest(Certifications.all.first().id, "2026/11/09/00/00", "2026/11/30/00/00", "beginner",
            AssessmentResults(Certifications.all.first().id, emptyList()), 1, emptyMap()),
        StudyPlanResponse(listOf(ScheduleRow("study-1", "2026/11/18/18/00", "2026/11/18/19/00", "함수")),
            scheduleCsvFile = if (demo) null else "plans/a.csv"), demo)

    private fun detail(plan: SessionPlan, actions: PlanDetailActions) = compose.setContent {
        PlanDetailScreen(plan, PlanStats.of(plan, today), today, actions)
    }

    private fun actions(edit: (() -> Unit)?, reason: String? = null) = PlanDetailActions(
        onBack = {}, onManage = {}, onRemainingStudy = {}, remainingStudyReason = null, onReassess = {}, reassessmentReason = null,
        onExport = {}, exportEnabled = false, onTopics = {}, onTopic = {}, onReassessmentRecord = {}, onReassessmentHistory = {},
        onLocate = {}, onEditStudyTimes = edit, studyTimeReason = reason)

    @Test fun planDetailOffersTheActionOnlyWhereItIsGiven() {
        detail(plan(demo = true), actions(edit = null))
        compose.onAllNodesWithText("공부 시간 바꾸기").assertCountEquals(0)
    }

    @Test fun planDetailActionOpensTheEditorAndShowsABlockReason() {
        var opened = 0
        detail(plan(demo = false), actions(edit = { opened++ }))
        compose.onNodeWithText("공부 시간 바꾸기").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test fun planDetailActionIsDisabledWithTheBlockReason() {
        detail(plan(demo = false), actions(edit = {}, reason = "최신 계획을 확인하거나 새 계획을 만들어 주세요."))
        compose.onNodeWithText("공부 시간 바꾸기").assertIsNotEnabled()
        compose.onNodeWithText("최신 계획을 확인하거나 새 계획을 만들어 주세요.").assertIsDisplayed()
    }

    @Test fun previewSheetNamesTheStudyTimeChangeAndShortenedSessions() {
        val preview = CalendarExamPreview(1, emptyList(), setOf("study-4", "study-5"), LocalDate.of(2026, 11, 30), LocalDate.of(2026, 11, 30),
            moved = 2, shortened = 1, saving = false, onApply = {}, onCancel = {}, remaining = true,
            eyebrow = StudyTimePreviewEyebrow, summary = studyTimePreviewSummary(2, 2))
        compose.setContent { ExamPreviewSheet(preview) }
        compose.onNodeWithText(StudyTimePreviewEyebrow).assertIsDisplayed()
        compose.onNode(hasText("새 공부 시간에 맞지 않는 일정 2개를 다시 배치해요.", substring = true)).assertIsDisplayed()
        compose.onNode(hasText("30분보다 짧아지는 일정 1개가 있어요.", substring = true)).assertIsDisplayed()
    }
}
