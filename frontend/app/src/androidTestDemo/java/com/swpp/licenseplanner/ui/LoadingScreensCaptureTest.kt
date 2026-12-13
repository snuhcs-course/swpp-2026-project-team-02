package com.swpp.licenseplanner.ui

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.swpp.licenseplanner.data.model.*
import com.swpp.licenseplanner.domain.*
import com.swpp.licenseplanner.ui.screens.*
import com.swpp.licenseplanner.ui.theme.LicensePlannerTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/** Review captures of real UI components with held states; never opens the user's plan store. */
@RunWith(AndroidJUnit4::class)
class LoadingScreensCaptureTest {
    private val compose = CaptureHost()
    @After fun close() { compose.close() }

    @Test fun settingsCardsUseTheSameActionSizeAndReminderOpensWithoutSaving() {
        var refreshes = 0
        var resets = 0
        compose.setContent { LicensePlannerTheme {
            CalendarSettingsScreen(CalendarDisplay.Ready(com.swpp.licenseplanner.data.CalendarReadWindow(today, today.plusDays(7)), emptyList()),
                onBack = {}, onRefresh = { refreshes++ }, onPermissions = {}, onResetColors = { resets++ })
        } }
        val sync = compose.onNodeWithText("캘린더 동기화").buttonBounds()
        compose.onNodeWithText("캘린더 동기화").performClick()
        check(refreshes == 1)
        compose.scrollToAction("기본 학습 일정 알람 설정")
        val reminder = compose.onNodeWithText("기본 학습 일정 알람 설정").buttonBounds()
        check(kotlin.math.abs(sync.left - reminder.left) <= 2 && kotlin.math.abs(sync.right - reminder.right) <= 2 &&
            kotlin.math.abs(sync.height() - reminder.height()) <= 2) { "Settings action bounds: $sync, $reminder" }
        capture("settings-unified-calendar-and-reminder-cards")
        val prefs = com.swpp.licenseplanner.data.StudyReminderPreferences(InstrumentationRegistry.getInstrumentation().targetContext)
        val before = prefs.load()
        compose.onNodeWithText("기본 학습 일정 알람 설정").performClick()
        compose.onNodeWithText("닫기").performClick()
        check(prefs.load() == before)
        val colorLabel = com.swpp.licenseplanner.ui.theme.ScheduleColor.entries.first().label + " 색상 변경"
        compose.scrollToAction(colorLabel)
        val color = compose.onNodeWithText(colorLabel).buttonBounds()
        check(kotlin.math.abs(sync.left - color.left) <= 2 && kotlin.math.abs(sync.right - color.right) <= 2 &&
            kotlin.math.abs(sync.height() - color.height()) <= 2) { "Settings action bounds: $sync, $color" }
        capture("settings-unified-color-card")
        compose.scrollToAction("기본값으로")
        compose.onNodeWithText("기본값으로").performClick()
        check(resets == 1)
    }

    @Test fun savedPlanCopyButtonSurvivesClearedCreationInputsAndOpensStoredAnswers() {
        val certification = request.certificationId
        val originalRequest = request.copy(
            selfAssessment = requireNotNull(Certifications.selfAssessment(certification, CurrentLevel.BEGINNER)),
            assessmentResults = AssessmentResults(certification, listOf(AssessmentResult(2, "저장된 진단 문항",
                mapOf("A" to "가", "B" to "나", "UNKNOWN" to "모르겠음"), "B", "B", true, 1.0))))
        val source = SessionPlan.register(1, originalRequest, plan.current.copy(scheduleCsvFile = "plans/copied-source.csv"), false)
            .copy(name = "복원 대상 계획", checkIns = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Partly, 37)))
        var saved = com.swpp.licenseplanner.data.PlanSnapshot(listOf(source), nextOrdinal = 2)
        val store = object : com.swpp.licenseplanner.data.LocalPlanStore {
            override suspend fun load() = com.swpp.licenseplanner.data.PlanStoreLoad.Loaded(saved)
            override suspend fun save(snapshot: com.swpp.licenseplanner.data.PlanSnapshot): Boolean { saved = snapshot; return true }
        }
        var model: PlanFormViewModel? = null
        compose.setContent { LicensePlannerTheme {
            val vm = remember { PlanFormViewModel(
                object : com.swpp.licenseplanner.data.QuestionRepository {
                    override suspend fun load(certificationId: String): com.swpp.licenseplanner.data.QuestionOutcome = error("saved answers must be restored locally")
                }, object : com.swpp.licenseplanner.data.PlanningRepository {
                    override suspend fun generate(request: StudyPlanRequest): com.swpp.licenseplanner.data.PlanOutcome = error("preview not requested")
                }, object : com.swpp.licenseplanner.data.AdjustmentRepository {
                    override suspend fun adjust(input: com.swpp.licenseplanner.data.AdjustmentInput): com.swpp.licenseplanner.data.AdjustmentOutcome = error("source must stay unchanged")
                    override suspend fun reload(scheduleCsvFile: String?): com.swpp.licenseplanner.data.ReloadOutcome = error("copy requires no reload")
                }, today = today, currentDate = { today }, currentMinute = { today.atTime(10, 0) }, planStore = store,
            ).also { it.calendarHome.todayOpen = false } }
            SideEffect { model = vm }
            AppNavigation(vm)
        } }
        check(model!!.generatedPlan.value == null)
        fun openSource() {
            compose.onNodeWithText("계획 목록").performClick()
            compose.onNodeWithText("복원 대상 계획 열기").performClick()
            compose.scrollToText("입력 바꿔 새 계획 만들기")
            compose.onNodeWithText("입력 바꿔 새 계획 만들기").assertIsEnabled()
        }
        openSource()
        capture("saved-plan-input-copy-action")
        compose.onNodeWithText("입력 바꿔 새 계획 만들기").performClick()
        compose.onNodeWithText("공부 선호 시간").assertIsDisplayed()
        compose.onNodeWithText("계획 1은 그대로 두고 새 계획을 만들어요.").assertIsDisplayed()
        check(model!!.form.value.answers == mapOf(2 to "B"))
        check(model!!.form.value.examDate == LocalDate.of(2026, 12, 31))
        check(model!!.generatedPlan.value == null && saved.plans.single() == source)
        capture("saved-plan-input-copy-preferences")
        compose.onNodeWithText("학습 계획 생성 닫기").performClick()
        compose.onNodeWithText("입력 버리고 나가기").performClick()
        openSource()
        check(saved.plans.single() == source && model!!.form.value.certificationId == null)
        compose.onNodeWithText("입력 바꿔 새 계획 만들기").performClick()
        compose.onNodeWithText("공부 선호 시간").assertIsDisplayed()
        check(model!!.form.value.answers == mapOf(2 to "B"))
    }

    @Test fun savedStudyTimeEditorPaintsWeeksAndSubmitsOnlyTheConfirmedDraft() {
        val monday = LocalDate.of(2026, 12, 7)
        val base = Weekday.entries.associateWith { listOf(WindowSpec(java.time.LocalTime.of(18, 0), 120)) }
        val initial = StudyAvailability(base)
        var observed = initial
        var submitted: StudyAvailability? = null
        compose.setContent { LicensePlannerTheme {
            StudyTimeEditor(base, emptyMap(), monday, impact = { next ->
                observed = next
                if (next == initial) StudyTimeImpact.Unchanged else StudyTimeImpact.Ready(next,
                    listOf(com.swpp.licenseplanner.data.PlanEditSource("study-1", 60)))
            }, busy = false, onCancel = {}, onConfirm = { submitted = it },
                preparationStart = monday, examDate = monday.plusWeeks(3),
                existingBusy = listOf(AvailabilityBusy("다른 계획 학습", monday.plusDays(2).atTime(18, 30), monday.plusDays(2).atTime(19, 30))))
        } }
        compose.onNodeWithText("공부 시간 바꾸기").assertIsDisplayed()
        compose.onNodeWithText("변경 예정 보기").assertIsNotEnabled()
        fun stroke(hour: String) {
            // The Sunday date is also "6"; anchor both strokes to the unambiguous 5pm rail.
            val rail = compose.onNodeWithText("5").bounds()
            val metrics = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics
            val x = compose.onNodeWithText("화").bounds().exactCenterX()
            val hourOffset = if (hour == "6") 60 * metrics.density else 0f
            val y = rail.top + hourOffset + 12 * metrics.density
            val end = rail.top + hourOffset + 42 * metrics.density
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            val down = SystemClock.uptimeMillis()
            for ((action, at) in listOf(MotionEvent.ACTION_DOWN to y, MotionEvent.ACTION_MOVE to end, MotionEvent.ACTION_UP to end)) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, at, 0)
                check(automation.injectInputEvent(event, true)); event.recycle()
            }
            SystemClock.sleep(350)
        }
        compose.onNodeWithText("시간 설정 팔레트").performClick()
        compose.onNodeWithText("이번 주 추가").assertIsDisplayed()
        check(observed == initial && submitted == null)
        stroke("5")
        val added = observed
        check(observed.fitsOneWindow(monday.plusDays(1).atTime(17, 0), monday.plusDays(1).atTime(18, 0)))
        compose.onNodeWithText("실행 취소").performClick()
        check(observed == initial)
        stroke("5")
        check(observed == added)
        compose.onNodeWithText("시간 설정 팔레트").performClick()
        compose.onNodeWithText("이번 주 쉬어요").assertIsDisplayed()
        stroke("6")
        check(!observed.fitsOneWindow(monday.plusDays(1).atTime(18, 0), monday.plusDays(1).atTime(19, 0)))
        check(observed.weekFor(monday.plusWeeks(1)) == base && observed.base == base)
        check(submitted == null)
        capture("study-time-editor-week-specific-preferences")
        compose.onNodeWithText("다음 주").performClick()
        compose.onNodeWithText("12월 13일 – 12월 19일").assertIsDisplayed()
        compose.onNodeWithText("이전 주").performClick()
        compose.onNodeWithText("공부 시간 변경 도움말 · 공부 시간 안내").performClick()
        capture("study-time-editor-help")
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        compose.onNodeWithText("변경 예정 보기").assertIsEnabled()
        compose.onNodeWithText("변경 예정 보기").performClick()
        check(submitted == observed)
    }

    @Test fun helpDialogsAndBubblesKeepTheirParentAndResetOnReopen() {
        var todayOpen by mutableStateOf(false)
        var closed = 0
        compose.setContent { LicensePlannerTheme {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.padding(24.dp)) {
                    ContextHelpButton(ContextHelpTopic.AVAILABILITY)
                    androidx.compose.material3.TextButton(onClick = { todayOpen = true }) { Text("오늘 팝업 열기") }
                }
                if (todayOpen) TodaySessionsDialog(today, emptyList(), emptyList(), { _, _ -> false },
                    percentFor = { _, _ -> null }, onReport = { true }, onOpen = {},
                    onClose = { todayOpen = false; closed++ })
            }
        } }
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        fun back() {
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.waitForIdle()
        }
        compose.onNodeWithText(ContextHelpTopic.AVAILABILITY.label).performClick()
        compose.onNodeWithText(ContextHelpTopic.AVAILABILITY.title).assertIsDisplayed()
        capture("help-screen-availability")
        val display = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics
        val down = SystemClock.uptimeMillis()
        for (i in 0..12) {
            val action = when (i) { 0 -> MotionEvent.ACTION_DOWN; 12 -> MotionEvent.ACTION_UP; else -> MotionEvent.ACTION_MOVE }
            val event = MotionEvent.obtain(down, down + i * 25L, action, display.widthPixels * .5f,
                display.heightPixels * (.75f - .48f * i / 12), 0)
            check(automation.injectInputEvent(event, true)); event.recycle()
        }
        compose.waitForIdle()
        back()
        compose.onNodeWithText(ContextHelpTopic.AVAILABILITY.label).performClick()
        compose.onNodeWithText(ContextHelpTopic.AVAILABILITY.title).assertIsDisplayed()
        back()
        compose.onNodeWithText("오늘 팝업 열기").performClick()
        val closeBounds = compose.onNodeWithText("오늘의 일정 닫기").bounds(preferClickable = true)
        compose.onNodeWithText(PopupHelpTopic.TODAY.label).performClick()
        compose.onNodeWithText(PopupHelpTopic.TODAY.body).assertIsDisplayed()
        capture("help-bubble-today")
        val time = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, closeBounds.exactCenterX(), closeBounds.exactCenterY(), 0)
            check(automation.injectInputEvent(event, true)); event.recycle()
        }
        compose.waitForIdle()
        check(closed == 0 && todayOpen) { "Dismissing help must not click the underlying dialog" }
        check(!compose.hasVisibleText(PopupHelpTopic.TODAY.body))
        compose.onNodeWithText(PopupHelpTopic.TODAY.label).performClick()
        compose.onNodeWithText(PopupHelpTopic.TODAY.body).assertIsDisplayed()
        back()
        check(closed == 0 && todayOpen)
        compose.onNodeWithText("오늘의 일정 닫기").performClick()
        check(closed == 1 && !todayOpen)
    }

    /** Raw UI automation avoids Espresso's unavailable InputManager reflection on this AVD. */
    private class CaptureHost {
        private val instrumentation = InstrumentationRegistry.getInstrumentation()
        private var scenario: ActivityScenario<ComponentActivity>? = null
        fun setContent(content: @Composable () -> Unit) {
            // An assertion during a held drag must not leave the emulator's injected
            // pointer down for the next fixture, including a later instrumentation run.
            val now = SystemClock.uptimeMillis()
            val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
            try { instrumentation.uiAutomation.injectInputEvent(cancel, true) } finally { cancel.recycle() }
            scenario = ActivityScenario.launch(ComponentActivity::class.java).also { host ->
                host.onActivity { it.setContent(content = content) }
            }
            waitForIdle()
        }
        fun runOnIdle(action: () -> Unit) { scenario!!.onActivity { action() }; waitForIdle() }
        fun runNow(action: () -> Unit) { scenario!!.onActivity { action() } }
        fun waitForIdle() { instrumentation.waitForIdleSync(); SystemClock.sleep(80) }
        fun close() { scenario?.close() }
        fun onNodeWithText(text: String) = CaptureNode(text)
        private fun freshRoot(): AccessibilityNodeInfo? {
            if (android.os.Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.clearCache()
            return instrumentation.uiAutomation.rootInActiveWindow
        }
        fun hasVisibleLabel(text: String) = nodes(freshRoot()).any {
            it.isVisibleToUser && (it.text?.toString() == text || it.contentDescription?.toString() == text)
        }
        fun hasVisibleText(text: String) = nodes(freshRoot()).any {
            it.isVisibleToUser && it.text?.toString() == text
        }
        fun visibleTextCount(text: String) = nodes(freshRoot()).count {
            it.isVisibleToUser && it.text?.toString() == text
        }
        fun hasPreferredTimeBackground() = nodes(freshRoot()).any {
            it.isVisibleToUser && it.stateDescription?.toString()?.contains("공부 선호 시간: 18:00–22:00") == true
        }
        fun tapCalendarDate(date: LocalDate) {
            val english = date.format(java.time.format.DateTimeFormatter.ofPattern("MMMM d, yyyy", java.util.Locale.US))
                .replace(" ", "")
            val korean = "${date.year}년${date.monthValue}월${date.dayOfMonth}일"
            val deadline = SystemClock.uptimeMillis() + 8_000
            var picked: AccessibilityNodeInfo? = null
            while (picked == null && SystemClock.uptimeMillis() < deadline) {
                picked = nodes(freshRoot()).firstOrNull {
                    val label = (it.contentDescription?.toString().orEmpty() + it.text?.toString().orEmpty()).replace(" ", "")
                    it.isVisibleToUser && (label.contains(english) || label.contains(korean) || it.text?.toString() == date.dayOfMonth.toString())
                }
                if (picked == null) SystemClock.sleep(100)
            }
            val node = picked ?: error("Calendar date unavailable: $date; labels=" + nodes(freshRoot()).map {
                it.text?.toString().orEmpty() + "/" + it.contentDescription?.toString().orEmpty()
            }.joinToString())
            val rect = android.graphics.Rect().also { node.getBoundsInScreen(it) }
            val time = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, rect.exactCenterX(), rect.exactCenterY(), 0)
                check(instrumentation.uiAutomation.injectInputEvent(event, true)); event.recycle()
            }
            waitForIdle()
        }
        fun scrollToText(text: String) {
            repeat(8) {
                val all = nodes(freshRoot())
                if (all.any { it.isVisibleToUser && (it.text?.toString() == text || it.contentDescription?.toString() == text) }) return
                all.firstOrNull { it.isScrollable }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                SystemClock.sleep(180)
            }
        }
        /** Merged Material surfaces can remain accessibility-visible outside a scroll viewport. */
        fun scrollToAction(text: String) {
            val metrics = instrumentation.targetContext.resources.displayMetrics
            repeat(12) {
                val all = nodes(freshRoot())
                val candidates = all.filter { it.text?.toString() == text || it.contentDescription?.toString() == text }
                if (candidates.any { node ->
                    val action = generateSequence(node) { it.parent }.firstOrNull { it.isClickable } ?: node
                    val rect = android.graphics.Rect().also { action.getBoundsInScreen(it) }
                    node.isVisibleToUser && rect.height() > 0 && rect.top >= 88 * metrics.density &&
                        rect.bottom <= metrics.heightPixels - 32 * metrics.density
                }) return
                all.firstOrNull { it.isScrollable }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                SystemClock.sleep(400)
            }
            error("Action not inside the screen: $text")
        }
        private fun nodes(root: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> = if (root == null) emptyList()
            else listOf(root) + (0 until root.childCount).flatMap { nodes(root.getChild(it)) }
        inner class CaptureNode(private val text: String) {
            private fun find(preferClickable: Boolean = false): AccessibilityNodeInfo {
                val until = SystemClock.uptimeMillis() + 8_000
                while (SystemClock.uptimeMillis() < until) {
                    val matches = nodes(freshRoot()).filter {
                        it.isVisibleToUser && (it.text?.toString() == text || it.contentDescription?.toString() == text)
                    }
                    (if (preferClickable) matches.firstOrNull { it.isClickable } ?: matches.lastOrNull() else matches.firstOrNull())?.let { return it }
                    SystemClock.sleep(80)
                }
                error("UI label not found: $text")
            }
            fun assertIsDisplayed() { find() }
            private fun enabledPath(): List<AccessibilityNodeInfo> = generateSequence(find(preferClickable = true)) { it.parent }.take(12).toList()
            fun assertIsNotEnabled() { val path = enabledPath(); check(path.any { !it.isEnabled }) {
                "Expected disabled: $text; ancestors=" + path.joinToString { "${it.className}:${it.isEnabled}:${it.isClickable}" }
            } }
            fun assertIsEnabled() { check(enabledPath().all { it.isEnabled }) { "Expected enabled: $text" } }
            fun stateDescription(): String? = enabledPath().mapNotNull { it.stateDescription?.toString() }.firstOrNull()
            fun bounds(preferClickable: Boolean = false) = android.graphics.Rect().also { find(preferClickable = preferClickable).getBoundsInScreen(it) }
            fun buttonBounds() = android.graphics.Rect().also { rect ->
                (enabledPath().firstOrNull { it.isClickable } ?: find()).getBoundsInScreen(rect)
            }
            fun performClick(wait: Boolean = true) {
                val rect = android.graphics.Rect().also { find(preferClickable = true).getBoundsInScreen(it) }
                val time = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, rect.exactCenterX(), rect.exactCenterY(), 0)
                    check(instrumentation.uiAutomation.injectInputEvent(event, true))
                    event.recycle()
                }
                if (wait) waitForIdle()
            }
        }
    }
    @Test fun shortWeekEntryTitlesAreHidden() = verifyShortEntryTitles(ChipSize.Week)

    @Test fun shortDayEntryTitlesAreHidden() = verifyShortEntryTitles(ChipSize.Day)

    private fun verifyShortEntryTitles(chipSize: ChipSize) {
        val day = LocalDate.of(2026, 12, 15)
        val rows = listOf(5L, 10L, 15L, 60L).map { minutes ->
            CalendarEntry(1, "short-$minutes", "Title $minutes", day.atTime(8, 0), day.atTime(8, 0).plusMinutes(minutes))
        }
        compose.setContent { LicensePlannerTheme {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.padding(24.dp)) {
                    rows.forEach { entry ->
                        CalendarEntryChip(entry, day, day,
                            Modifier.width(180.dp).height(java.time.Duration.between(entry.start, entry.end).toMinutes().toInt().dp),
                            onClick = {}, size = chipSize)
                    }
                }
            }
        } }
        compose.onNodeWithText(rows.last().title).assertIsDisplayed()
        rows.take(3).forEach {
            check(!compose.hasVisibleText(it.title))
            check(compose.hasVisibleLabel(it.accessibilityLabel()))
        }
        capture(if (chipSize == ChipSize.Day) "short-day-actual-height" else "short-week-actual-height")
    }

    @Test fun movingARecordedSessionToTomorrowWaitsForResetConsentAndCancelKeepsPreview() {
        val recorded = plan.copy(checkIns = mapOf("study-2" to StudyCheckIn(StudyCheckInStatus.Partly, 40)))
        val calendar = state().apply { pendingMove = CalendarMoveRequest(1, "study-2", today.plusDays(1).atTime(20, 0)) }
        var submitted = 0
        compose.setContent { LicensePlannerTheme { Calendar(calendar, shownPlans = listOf(recorded),
            moveSubmit = { _, id, _ -> check(id == "study-2"); submitted++; true }) } }
        compose.onNodeWithText("적용하기").performClick()
        compose.onNodeWithText("학습률 초기화 안내").assertIsDisplayed()
        compose.onNodeWithText("미래 일정에는 학습률을 기록할 수 없어요.").assertIsDisplayed()
        check(submitted == 0 && recorded.checkInFor("study-2")!!.percent == 40)
        capture("recorded-session-future-move-warning")
        compose.onNodeWithText("취소").performClick()
        compose.onNodeWithText("적용하기").assertIsDisplayed()
        check(submitted == 0)
        compose.onNodeWithText("적용하기").performClick()
        compose.onNodeWithText("초기화하고 이동하기").performClick()
        check(submitted == 1)
    }

    private val today = LocalDate.of(2026, 12, 5)
    private val request = StudyPlanRequest(Certifications.all.first().id, "2026/12/05/00/00", "2026/12/31/00/00", "beginner",
        AssessmentResults(Certifications.all.first().id, emptyList()), 7,
        Weekday.entries.associate { it.key to listOf(TimeWindow("18:00", "22:00")) })
    private val plan = SessionPlan.register(1, request, StudyPlanResponse(listOf(
        ScheduleRow("study-1", "2026/12/06/18/00", "2026/12/06/19/00", "함수와 데이터 관리"),
        ScheduleRow("study-2", "2026/12/05/18/00", "2026/12/05/19/00", "차트와 분석"),
        ScheduleRow("study-3", "2026/12/08/19/00", "2026/12/08/20/00", "페이지 설정과 인쇄"))), true)

    private fun state() = CalendarHomeState(today).apply { todayOpen = false }

    private fun conflictPlans(): List<SessionPlan> {
        val one = plan.copy(current = plan.current.copy(schedules = plan.current.schedules.filter { it.scheduleId == "study-2" }))
        return listOf(one, one.copy(ordinal = 2))
    }

    @Test fun moveFailureOffersReloadInsteadOfRetryAndDoesNotResubmit() {
        val original = plan.copy(isDemo = false, scheduleCsvFile = "capture-direct-reload.csv")
        var shown by mutableStateOf(original)
        var adjustment by mutableStateOf(AdjustmentSelection())
        var submissions = 0
        var reloads = 0
        val date = today.plusDays(1)
        val state = state().apply { pendingMove = CalendarMoveRequest(1, "study-1", date.atTime(19, 0)) }
        compose.setContent { LicensePlannerTheme {
            Calendar(state, shownPlans = listOf(shown), adjustment = adjustment,
                moveSubmit = { ordinal, id, _ ->
                    submissions++
                    shown = original.copy(recovery = PlanRecovery.ReloadRequired)
                    adjustment = AdjustmentSelection(planOrdinal = ordinal, failedScheduleId = id,
                        state = AdjustmentState.Failure(com.swpp.licenseplanner.data.ApiError.UnknownFailure(rawDiagnostic = "Connection reset")))
                    true
                }, onReload = {
                    reloads++
                    adjustment = adjustment.copy(state = AdjustmentState.Reloading)
                })
        } }
        compose.onNodeWithText("적용하기").performClick()
        compose.onNodeWithText("최신 계획 불러오기").assertIsEnabled()
        check(!compose.hasVisibleText("다시 시도"))
        capture("190-move-error-direct-reload")
        compose.onNodeWithText("최신 계획 불러오기").performClick()
        compose.onNodeWithText("불러오는 중…").assertIsNotEnabled()
        check(submissions == 1 && reloads == 1)
        capture("191-move-error-reloading")
        compose.runOnIdle {
            shown = plansAfterTimeEdits(listOf(original), listOf(CalendarTimeEdit(1, "study-1", date.atTime(19, 0)))).single()
            adjustment = adjustment.copy(failedScheduleId = null, state = AdjustmentState.Idle)
        }
        SystemClock.sleep(500)
        check(!compose.hasVisibleText("최신 계획 불러오기"))
        check(submissions == 1 && reloads == 1)
        capture("192-move-error-reloaded-calendar")
    }

    @Test fun captureNetworkFailureBeforeAndAfterMoveRequest() {
        val originals = conflictPlans().map { it.copy(isDemo = false, scheduleCsvFile = "capture-${it.ordinal}.csv") }
        val state = state().apply { show(CalendarView.Week, today) }
        val keys = originals.map { it.ordinal to "study-2" }.toSet()
        val edits = listOf(CalendarTimeEdit(1, "study-2", today.atTime(19, 0)),
            CalendarTimeEdit(2, "study-2", today.atTime(20, 0)))
        var shown by mutableStateOf(originals)
        var batch by mutableStateOf<ConflictBatchState?>(ConflictBatchState(originals, emptySet(), keys, edits = edits, ready = true))
        var postSent by mutableStateOf(false)
        val error = com.swpp.licenseplanner.data.ApiError.UnknownFailure(rawDiagnostic = "java.net.SocketException: Connection reset")
        compose.setContent { LicensePlannerTheme {
            Calendar(state, shownPlans = shown, batch = batch, onBatchConfirm = {
                if (!postSent) batch = batch!!.copy(apiError = error.copy(requestSent = false), error = error.copy(requestSent = false).previewMessage() + "\n이 계획의 일정 이동 요청은 보내지 않았어요.")
                else {
                    shown = originals.map { if (it.ordinal == 1) it.copy(recovery = PlanRecovery.ReloadRequired) else it }
                    batch = batch!!.copy(sources = shown, needsRebuild = true, apiError = error,
                        error = error.adjustmentMessage() + "\n확인된 변경은 없어요. 최신 계획을 확인해 주세요.")
                }
            })
        } }
        val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        compose.runOnIdle { state.weekScroll.dispatchRawDelta(17 * 60 * density - state.weekScroll.value) }
        compose.onNodeWithText("적용하기").performClick()
        SystemClock.sleep(450)
        compose.onNodeWithText("적용하기").assertIsEnabled()
        check(shown.all { it.recovery == PlanRecovery.Ready })
        capture("179-network-before-mutation-preview")
        compose.onNodeWithText("세부 메시지 보기").performClick()
        compose.onNodeWithText(error.developerMessage()).assertIsDisplayed()
        capture("185-network-error-details")
        compose.onNodeWithText("닫기").performClick()
        compose.runOnIdle { postSent = true; batch = batch!!.copy(error = null, apiError = null) }
        compose.onNodeWithText("적용하기").performClick()
        SystemClock.sleep(450)
        check(!compose.hasVisibleText("적용하기"))
        compose.onNodeWithText("최신 계획 불러오기").assertIsEnabled()
        capture("180-network-after-mutation-preview")
    }

    @Test fun recoveryWarningAppearsBesideDelayClockAndClearsAfterReload() {
        val source = plan.copy(isDemo = false, scheduleCsvFile = "capture-recovery.csv",
            current = plan.current.copy(schedules = plan.current.schedules.map {
                if (it.scheduleId == "study-1") it.copy(startDate = "2026/12/03/18/00", endDate = "2026/12/03/19/00") else it
            }))
        var shown by mutableStateOf(source.copy(recovery = PlanRecovery.ReloadRequired))
        val state = state()
        compose.setContent { LicensePlannerTheme { Calendar(state, shownPlans = listOf(shown)) } }
        check(compose.onNodeWithText("계획 목록").stateDescription().orEmpty().contains("최신 계획 확인 필요"))
        capture("188-network-menu-recovery-dot")
        compose.onNodeWithText("계획 목록").performClick()
        compose.scrollToText("다시 불러오기")
        compose.onNodeWithText("최신 계획 확인 필요").assertIsDisplayed()
        compose.onNodeWithText("학습 진도 지연, 예상 학습 진행률보다 뒤처져 있어요").assertIsDisplayed()
        capture("186-network-sidebar-recovery-warning")
        compose.runOnIdle { shown = source }
        check(!compose.hasVisibleLabel("최신 계획 확인 필요"))
        check(!compose.hasVisibleText("다시 불러오기"))
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        check(compose.onNodeWithText("계획 목록").stateDescription() == null)
        capture("187-network-menu-recovery-cleared")
    }

    @Test fun captureNetworkUncertainPlanReloadAndRecoveredDetail() {
        val original = plan.copy(isDemo = false, scheduleCsvFile = "capture-network.csv")
        var shown by mutableStateOf(original.copy(recovery = PlanRecovery.ReloadRequired))
        var reload by mutableStateOf<PlanReload?>(PlanReload.Idle)
        compose.setContent { LicensePlannerTheme {
            PlanDetailScreen(shown, PlanStats.of(shown, today), today,
                PlanDetailActions({}, {}, {}, if (reload == null) null else "최신 계획을 먼저 불러와 주세요.",
                    {}, null, {}, reload == null, {}, {}, {}, {}, {}, reload = reload,
                    onReload = { reload = PlanReload.Reloading }))
        } }
        compose.onNodeWithText("다시 불러오기").assertIsDisplayed()
        capture("181-network-plan-reload-required")
        compose.onNodeWithText("다시 불러오기").performClick()
        compose.onNodeWithText("불러오는 중…").assertIsNotEnabled()
        capture("182-network-plan-reloading")
        compose.runOnIdle { shown = original; reload = null }
        check(!compose.hasVisibleText("다시 불러오기"))
        capture("183-network-plan-recovered")
    }

    @Test fun conflictBatchPreviewCancelAndConfirmOnCalendar() {
        val state = state().apply { conflictListOpen = true }
        val original = conflictPlans()
        var shown by mutableStateOf(original)
        var batch by mutableStateOf<ConflictBatchState?>(null)
        var confirmations = 0
        compose.setContent { LicensePlannerTheme {
            Calendar(state, shownPlans = shown, batch = batch, onBatchStart = { keys ->
                val proposal = ConflictBatchPlanner.propose(shown, keys.toSet(), emptyList(), today.atTime(12, 0))
                check(proposal.error == null)
                batch = ConflictBatchState(shown, emptySet(), keys.toSet(), edits = proposal.edits, ready = true)
                true
            }, onBatchClose = { batch = null }, onBatchConfirm = {
                confirmations++
                shown = plansAfterTimeEdits(shown, batch!!.edits)
                batch = batch!!.copy(completed = true, applied = batch!!.edits.size)
            })
        } }
        compose.onNodeWithText("한 번에 자동 수정하기").assertIsDisplayed()
        capture("66-conflict-batch-list")
        compose.onNodeWithText("한 번에 자동 수정하기").performClick()
        SystemClock.sleep(600)
        compose.onNodeWithText("충돌 일정 자동 수정 미리보기").assertIsDisplayed()
        check(shown == original && confirmations == 0)
        check(state.view == CalendarView.Week)
        compose.onNodeWithText("변경 내용 보기").performClick()
        capture("67-conflict-batch-preview")
        compose.onNodeWithText("취소").performClick()
        SystemClock.sleep(350)
        check(shown == original && confirmations == 0)
        compose.onNodeWithText("한 번에 자동 수정하기").performClick()
        SystemClock.sleep(350)
        compose.onNodeWithText("적용하기").performClick()
        SystemClock.sleep(500)
        check(confirmations == 1 && shown != original && batch == null)
        val rows = shown.flatMap { PlanGrouping.sessions(it.current.schedules) }
        check(rows[0].end <= rows[1].start || rows[1].end <= rows[0].start)
        capture("68-conflict-batch-confirmed")
    }

    @Test fun conflictBatchProgressAndPartialPlacementRemainEditable() {
        val state = state()
        val old = plan.copy(current = plan.current.copy(schedules = listOf(
            ScheduleRow("old", "2026/12/05/10/00", "2026/12/05/13/00", "기록 확인이 필요한 일정"))))
        val plans = listOf(old) + conflictPlans().map { it.copy(ordinal = it.ordinal + 1) }
        val keys = setOf(1 to "old", 2 to "study-2", 3 to "study-2")
        var batch by mutableStateOf(ConflictBatchState(plans, emptySet(), keys, loading = true, processed = 9, total = 18))
        compose.setContent { LicensePlannerTheme { Calendar(state, shownPlans = plans, batch = batch) } }
        compose.onNodeWithText("50% · 배치 검토 9 / 18").assertIsDisplayed()
        capture("70-conflict-allocation-progress")
        val phone = listOf(com.swpp.licenseplanner.data.CalendarOccurrence("old-phone", null, today.atTime(10, 0), today.atTime(13, 0), false))
        val result = ConflictBatchPlanner.propose(plans, keys, phone, today.atTime(12, 0))
        compose.runOnIdle { batch = batch.copy(loading = false, ready = true, edits = result.edits, unresolved = result.unresolved, phone = phone) }
        SystemClock.sleep(450)
        check(batch.unresolved == setOf(1 to "old") && batch.edits.size == 1)
        compose.onNodeWithText("충돌 일정 자동 수정 미리보기").assertIsDisplayed()
        check(!compose.hasVisibleText("다시 계산"))
        capture("71-conflict-partial-placement")
    }

    @Test fun conflictBatchDragUpdatesOnlyPreviewAndDropCancelKeepsProposal() {
        val state = state()
        val original = conflictPlans()
        val keys = setOf(1 to "study-2", 2 to "study-2")
        val result = ConflictBatchPlanner.propose(original, keys, emptyList(), today.atTime(12, 0))
        var actual by mutableStateOf(original)
        var batch by mutableStateOf<ConflictBatchState?>(ConflictBatchState(original, emptySet(), keys, ready = true, edits = result.edits))
        var staged = 0
        var saved = 0
        compose.setContent { LicensePlannerTheme {
            Calendar(state, shownPlans = actual, batch = batch, onBatchStage = { ordinal, id, start ->
                staged++
                batch = batch!!.copy(edits = batch!!.edits.filterNot { it.ordinal == ordinal && it.scheduleId == id } + CalendarTimeEdit(ordinal, id, start))
                true
            }, onBatchConfirm = { saved++; actual = plansAfterTimeEdits(actual, batch!!.edits); batch = batch!!.copy(completed = true, applied = batch!!.edits.size) },
                onBatchClose = { batch = null })
        } }
        SystemClock.sleep(700)
        val first = result.edits.first { it.ordinal == 1 }
        val entry = calendarEntries(plansAfterTimeEdits(original, result.edits)).first { it.planOrdinal == 1 }
        val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        fun dragHalfHourEarlier() {
            val rect = compose.onNodeWithText(entry.accessibilityLabel() + ", 자동 수정 예정").bounds()
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            val down = SystemClock.uptimeMillis()
            fun send(action: Int, y: Float) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, rect.exactCenterX(), y, 0)
                check(automation.injectInputEvent(event, true)); event.recycle()
            }
            send(MotionEvent.ACTION_DOWN, rect.exactCenterY())
            SystemClock.sleep(650)
            val y = rect.exactCenterY() + 30 * density * state.timeScale
            send(MotionEvent.ACTION_MOVE, y); SystemClock.sleep(150); send(MotionEvent.ACTION_UP, y)
            SystemClock.sleep(250)
        }
        dragHalfHourEarlier()
        compose.onNodeWithText("취소").performClick()
        SystemClock.sleep(250)
        check(staged == 0 && batch!!.edits == result.edits && actual == original)
        dragHalfHourEarlier()
        capture("72-conflict-preview-drag-drop")
        compose.onNodeWithText("이동하기").performClick()
        SystemClock.sleep(300)
        check(staged == 1 && saved == 0 && actual == original)
        check(batch!!.edits.single { it.ordinal == 1 }.start == first.start.plusMinutes(30))
        compose.onNodeWithText("충돌 일정 자동 수정 미리보기").assertIsDisplayed()
        capture("73-conflict-manual-staged")
        compose.onNodeWithText("적용하기").performClick()
        SystemClock.sleep(350)
        check(saved == 1 && batch == null && actual != original)
    }

    @Test fun conflictPreviewUsesFinalPositionsAndSheetCanSwipeWithoutLosingEdits() {
        val state = state()
        val original = conflictPlans()
        val keys = original.map { it.ordinal to "study-2" }.toSet()
        val result = ConflictBatchPlanner.propose(original, keys, emptyList(), today.atTime(12, 0))
        check(result.unresolved.isEmpty() && result.edits.size == 1)
        val batch = ConflictBatchState(original, emptySet(), keys, edits = result.edits, ready = true)
        val oldPhone = com.swpp.licenseplanner.data.CalendarOccurrence("old-phone", null, today.atTime(18, 0), today.atTime(19, 0), false)
        val notices = original.associate { it.ordinal to PlanConflictNotice(it,
            CalendarConflicts.compare(CalendarConflicts.sessions(it.current.schedules), listOf(oldPhone)), NoticePhase.Checked) }
        compose.setContent { LicensePlannerTheme { Calendar(state, shownPlans = original, batch = batch, notices = notices) } }
        SystemClock.sleep(500)
        val unchanged = calendarEntries(original).first { entry -> result.edits.none { it.ordinal == entry.planOrdinal && it.scheduleId == entry.id } }
        compose.onNodeWithText(unchanged.accessibilityLabel()).assertIsDisplayed()
        check(!compose.hasVisibleText(unchanged.copy(conflict = true).accessibilityLabel()))
        val previousHeight = compose.onNodeWithText("자동 수정 미리보기 접기").bounds().top
        fun swipeHeader(label: String, dy: Float) {
            val rect = compose.onNodeWithText(label).bounds()
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            val down = SystemClock.uptimeMillis()
            fun send(action: Int, y: Float) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, rect.exactCenterX(), y, 0)
                check(automation.injectInputEvent(event, true)); event.recycle()
            }
            send(MotionEvent.ACTION_DOWN, rect.exactCenterY())
            repeat(8) { n -> send(MotionEvent.ACTION_MOVE, rect.exactCenterY() + dy * (n + 1) / 8); SystemClock.sleep(20) }
            send(MotionEvent.ACTION_UP, rect.exactCenterY() + dy)
            SystemClock.sleep(450)
        }
        swipeHeader("자동 수정 미리보기 접기", 130f)
        val collapsed = compose.onNodeWithText("자동 수정 미리보기 펼치기").bounds()
        check(collapsed.top > previousHeight)
        check(batch.edits == result.edits)
        capture("74-conflict-preview-collapsed")
        swipeHeader("자동 수정 미리보기 펼치기", -130f)
        compose.onNodeWithText("자동 수정 미리보기 접기").assertIsDisplayed()
        check(batch.edits == result.edits)
        compose.onNodeWithText(unchanged.accessibilityLabel()).assertIsDisplayed()
        capture("75-conflict-preview-expanded-no-stale-warning")
    }

    @Test fun conflictLocationClearsOnReturnOtherTapAndLeavingCalendar() {
        val state = state().apply { conflictListOpen = true }
        var visible by mutableStateOf(true)
        compose.setContent { LicensePlannerTheme { if (visible) Calendar(state, shownPlans = conflictPlans()) } }
        compose.onNodeWithText("차트와 분석 주 보기에서 확인").performClick()
        SystemClock.sleep(450)
        check(state.spotlight != null && state.conflictReturn)
        compose.onNodeWithText("충돌 일정 목록으로 돌아가기").performClick()
        SystemClock.sleep(250)
        check(state.spotlight == null && !state.conflictReturn && state.conflictListOpen)
        compose.onNodeWithText("차트와 분석 주 보기에서 확인").performClick()
        SystemClock.sleep(300)
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val time = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, 500f, 1000f, 0)
            check(automation.injectInputEvent(event, true)); event.recycle()
        }
        SystemClock.sleep(300)
        check(state.spotlight == null && !state.conflictReturn)
        compose.runOnIdle { state.conflictListOpen = true }
        compose.onNodeWithText("차트와 분석 주 보기에서 확인").performClick()
        compose.runOnIdle { visible = false }
        check(state.spotlight == null && !state.conflictReturn)
        compose.runOnIdle { visible = true }
        SystemClock.sleep(250)
        check(state.spotlight == null && !state.conflictReturn)
        capture("69-conflict-location-cleared")
    }

    /** Presentation fixture only: compares proposed floating controls without changing HomeScreen. */
    @Test fun floatingTimelineFeedbackExamples() {
        compose.setContent { LicensePlannerTheme {
            val green = Color(0xFF2B8A57)
            @Composable fun action(icon: CalendarIcon, large: Boolean = false) {
                Surface(Modifier.size(if (large) 56.dp else 40.dp), shape = CircleShape,
                    color = Color.White, shadowElevation = 2.dp) {
                    Box(contentAlignment = Alignment.Center) { CalendarIconGlyph(icon) }
                }
            }
            @Composable fun example(title: String, caption: String, complete: Boolean = false, expanded: Boolean = false) {
                Column {
                    Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF202124))
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth().height(142.dp).clip(RoundedCornerShape(12.dp)).background(Color.White)) {
                        Canvas(Modifier.fillMaxSize()) {
                            val rail = 34.dp.toPx()
                            drawRoundRect(Color(0xFFE2E3E6), topLeft = androidx.compose.ui.geometry.Offset(rail, 0f),
                                size = androidx.compose.ui.geometry.Size((size.width - rail) * .57f, size.height),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx()))
                            repeat(4) { index ->
                                val y = 18.dp.toPx() + index * 42.dp.toPx()
                                drawLine(Color(0xFFD8DADE), androidx.compose.ui.geometry.Offset(rail, y),
                                    androidx.compose.ui.geometry.Offset(size.width, y), 1.dp.toPx())
                            }
                            repeat(6) { index ->
                                val x = rail + (size.width - rail) * index / 5
                                drawLine(Color(0xFFE6E7E9), androidx.compose.ui.geometry.Offset(x, 0f),
                                    androidx.compose.ui.geometry.Offset(x, size.height), 1.dp.toPx())
                            }
                        }
                        Text("6", Modifier.offset(x = 12.dp, y = 10.dp), fontSize = 10.sp, color = Color(0xFF999999))
                        Text("7", Modifier.offset(x = 12.dp, y = 52.dp), fontSize = 10.sp, color = Color(0xFF999999))
                        Text("8", Modifier.offset(x = 12.dp, y = 94.dp), fontSize = 10.sp, color = Color(0xFF999999))
                        Box(Modifier.offset(x = 145.dp, y = 20.dp).size(90.dp, 31.dp).clip(RoundedCornerShape(5.dp))
                            .background(Color.White).border(1.dp, Color(0xFF6E7379), RoundedCornerShape(5.dp)), contentAlignment = Alignment.CenterStart) {
                            Text("기출 풀이", Modifier.padding(start = 7.dp), fontSize = 11.sp, color = Color(0xFF55585F))
                        }
                        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Surface(shape = CircleShape, color = Color.White, shadowElevation = 2.dp) {
                                Row(Modifier.height(40.dp).padding(horizontal = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (!complete) CircularProgressIndicator(Modifier.size(20.dp), color = green, strokeWidth = 2.dp)
                                    else Canvas(Modifier.size(20.dp)) {
                                        drawCircle(green.copy(alpha = .12f))
                                        drawLine(green, androidx.compose.ui.geometry.Offset(size.width * .26f, size.height * .51f),
                                            androidx.compose.ui.geometry.Offset(size.width * .43f, size.height * .68f), 2.dp.toPx(), StrokeCap.Round)
                                        drawLine(green, androidx.compose.ui.geometry.Offset(size.width * .43f, size.height * .68f),
                                            androidx.compose.ui.geometry.Offset(size.width * .76f, size.height * .33f), 2.dp.toPx(), StrokeCap.Round)
                                    }
                                    if (!complete && !expanded) Text("계획 불러오는 중", fontSize = 12.sp, color = Color(0xFF68766D))
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (expanded) {
                                    action(CalendarIcon.Edit)
                                    action(CalendarIcon.Calendar)
                                    Surface(Modifier.size(40.dp), shape = CircleShape, color = Color.White, shadowElevation = 2.dp) {
                                        QuickOverviewButton(false, Modifier.size(40.dp)) {}
                                    }
                                    action(CalendarIcon.CalendarCheck)
                                }
                                Surface(Modifier.size(56.dp), shape = CircleShape, color = if (expanded) Color(0xFFDDEBE1) else Color.White,
                                    shadowElevation = 2.dp) {
                                    Box(contentAlignment = Alignment.Center) {
                                        if (expanded) CalendarIconGlyph(CalendarIcon.Close)
                                        else Text("+", fontSize = 31.sp, color = Color(0xFF202124))
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(caption, fontSize = 11.sp, lineHeight = 17.sp, color = Color(0xFF777E79))
                }
            }
            Column(Modifier.fillMaxSize().background(Color(0xFFF7F7F8)).statusBarsPadding().navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Column {
                    Text("시간표 위의 아이콘", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF202124))
                    Text("주·일 보기 공통 · 적용 전 예시", Modifier.padding(top = 5.dp), fontSize = 12.sp, color = Color(0xFF888888))
                }
                example("불러오는 중", "왼쪽에 회전 아이콘과 짧은 문구를 표시해요.")
                example("불러오기 완료", "문구는 사라지고, 같은 위치에 체크가 잠깐 나타나요.", complete = true)
                example("생성 메뉴를 펼쳤을 때", "로딩은 아이콘만 유지하고, 다른 아이콘은 + 옆에 펼쳐져요.", expanded = true)
            }
        } }
        capture("130-floating-timeline-feedback-examples")
    }

    @Test fun designConsistencyCardOptions() {
        compose.setContent { LicensePlannerTheme {
            CreationFrame(CreationStage.Schedule, title = "정보 카드 스타일 비교", description = "내용과 여백은 같고, 모서리와 테두리만 비교하는 예시예요.",
                onBack = {}, action = null, toolbarTitle = "디자인 비교", showStages = false, eyebrow = "디자인 선택") {
                @Composable fun option(title: String, border: Boolean) {
                    androidx.compose.material3.Text(title, fontSize = androidx.compose.ui.unit.TextUnit.Unspecified,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.height(10.dp))
                    androidx.compose.material3.Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(if (border) 16.dp else 20.dp),
                        color = androidx.compose.ui.graphics.Color.White,
                        border = if (border) androidx.compose.foundation.BorderStroke(1.dp, androidx.compose.ui.graphics.Color(0xFFDCE3DE)) else null) {
                        androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxWidth().padding(18.dp),
                            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                            androidx.compose.material3.Text("전체 학습 진행률", fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                            androidx.compose.material3.Text("실제 42%  ·  예상 50%", color = androidx.compose.ui.graphics.Color(0xFF66736B))
                            androidx.compose.material3.LinearProgressIndicator(progress = { .42f }, modifier = androidx.compose.ui.Modifier.fillMaxWidth(),
                                color = androidx.compose.ui.graphics.Color(0xFF2B8A57), trackColor = androidx.compose.ui.graphics.Color(0xFFEAF0EC))
                            androidx.compose.material3.Text("시험일까지 26일 남았어요.", color = androidx.compose.ui.graphics.Color(0xFF888888))
                        }
                    }
                    androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.height(22.dp))
                }
                option("A · 부드러운 카드  (기존 계획 상세 기준)", false)
                option("B · 테두리 카드  (정보 구분 강조)", true)
            }
        } }
        capture("106-design-card-style-options")
    }

    @Test fun planManagementActionsAreGroupedBeforeProgress() {
        var replans = 0
        var regenerated = 0
        var edited = 0
        compose.setContent { LicensePlannerTheme {
            PlanDetailScreen(plan, PlanStats.of(plan, today), today,
                PlanDetailActions({}, {}, { replans++ }, null, {}, null, {}, true, {}, {}, {}, {}, {},
                    onRegenerate = { regenerated++ }, onEditInputs = { edited++ }))
        } }
        compose.scrollToText("입력 바꿔 새 계획 만들기")
        // Reveal the whole section, including the last button below the initial viewport.
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val down = SystemClock.uptimeMillis()
        fun drag(action: Int, y: Float) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 540f, y, 0)
            check(automation.injectInputEvent(event, true)); event.recycle()
        }
        drag(MotionEvent.ACTION_DOWN, 1500f)
        repeat(12) { step -> drag(MotionEvent.ACTION_MOVE, 1500f - (step + 1) * 37.5f); SystemClock.sleep(16) }
        drag(MotionEvent.ACTION_UP, 1050f)
        SystemClock.sleep(350)
        val replan = compose.onNodeWithText("남은 진행도로 일정 다시 짜기").buttonBounds()
        val regenerate = compose.onNodeWithText("이 계획 다시 만들기").buttonBounds()
        val edit = compose.onNodeWithText("입력 바꿔 새 계획 만들기").buttonBounds()
        check(replan.top < regenerate.top && regenerate.top < edit.top)
        capture("167-plan-management-group")
        check(replan.height() == regenerate.height() && regenerate.height() == edit.height()) {
            "Management action bounds: replan=$replan regenerate=$regenerate edit=$edit"
        }
        compose.onNodeWithText("이 계획 다시 만들기").performClick()
        compose.onNodeWithText("입력 바꿔 새 계획 만들기").performClick()
        compose.onNodeWithText("남은 진행도로 일정 다시 짜기").performClick()
        check(replans == 1 && regenerated == 1 && edited == 1)
        compose.scrollToText("전체 학습 진행률")
        compose.onNodeWithText("전체 학습 진행률").assertIsDisplayed()
    }

    @Test fun planDetailExamEditOpensCancelsAndUpdatesTheDateCard() {
        var shown by mutableStateOf(plan.copy(name = "시험일 수정 확인"))
        var editing by mutableStateOf(false)
        compose.setContent { LicensePlannerTheme {
            PlanDetailScreen(shown, PlanStats.of(shown, today), today,
                PlanDetailActions({}, {}, {}, null, {}, null, {}, true, {}, {}, {}, {}, {},
                    onEditExam = { editing = true }))
            if (editing) ExamDateDialog(WireDateTime.parseOrNull(shown.original.examDate)!!.toLocalDate(), today,
                impact = { date -> if (date == WireDateTime.parseOrNull(shown.original.examDate)!!.toLocalDate())
                    ExamPick.Unchanged else ExamPick.Ready(0) }, busy = false,
                onCancel = { editing = false }, onConfirm = { date ->
                    shown = shown.copy(original = shown.original.copy(examDate = WireDateTime.format(date.atStartOfDay())))
                    editing = false
                })
        } }
        compose.onNodeWithText("시험일 수정").performClick()
        compose.onNodeWithText("시험일 변경").assertIsDisplayed()
        SystemClock.sleep(450)
        capture("104-plan-detail-exam-dialog-opened")
        compose.tapCalendarDate(today.withDayOfMonth(30))
        compose.onNodeWithText("취소").performClick()
        compose.onNodeWithText("시험일 2026년 12월 31일 목요일").assertIsDisplayed()
        compose.onNodeWithText("시험일 수정").performClick()
        compose.tapCalendarDate(today.withDayOfMonth(30))
        capture("104-plan-detail-exam-edit-dialog")
        compose.onNodeWithText("변경하기").performClick()
        SystemClock.sleep(350)
        compose.onNodeWithText("시험일 2026년 12월 30일 수요일").assertIsDisplayed()
        compose.onNodeWithText("D-25").assertIsDisplayed()
        capture("105-plan-detail-exam-edited")
    }

    @Test fun reassessmentGraphOpensCorrectRecordAndBackRestoresPlanScroll() {
        val scores = listOf(5, 9, 11, 12, 10, 14, 15, 17, 18)
        val records = scores.mapIndexed { index, correct ->
            ReassessmentRecord(today.minusDays(8L - index), correct, 20,
                listOf(ReassessmentTopicScore("함수와 데이터 관리", 50, correct * 5)),
                (1..20).map { question -> ReassessmentRecordAnswer(question, "재진단 예시 문항 $question",
                    linkedMapOf("A" to "정답", "B" to "다른 답"), if (question <= correct) "A" else "B", "A",
                    if (question <= correct) ReassessmentResult.CORRECT else ReassessmentResult.WRONG,
                    "함수와 데이터 관리", 1.0, "문항 해설 $question") })
        }
        val shown = plan.copy(name = "재진단 그래프 확인", reassessments = records)
        compose.setContent { LicensePlannerTheme {
            val nav = rememberNavController()
            NavHost(navController = nav, startDestination = "plan") {
                composable("plan") {
                    PlanDetailScreen(shown, PlanStats.of(shown, today), today,
                        PlanDetailActions({}, {}, {}, null, {}, null, {}, true, {}, {},
                            { nav.navigate("record/$it") }, { nav.navigate("history") }, {}))
                }
                composable("record/{index}") { entry ->
                    val index = entry.arguments!!.getString("index")!!.toInt()
                    ReassessmentRecordScreen(shown, index, records[index]) { nav.popBackStack() }
                }
                composable("history") {
                    ReassessmentHistoryScreen(shown, { nav.navigate("record/$it") }) { nav.popBackStack() }
                }
            }
        } }
        val label = "4차 진단 결과 60% 보기"
        compose.scrollToText(label)
        SystemClock.sleep(350)
        compose.onNodeWithText("최근 자가 진단 결과").assertIsDisplayed()
        check(!compose.hasVisibleLabel("1차 진단 결과 25% 보기"))
        val position = compose.onNodeWithText(label).bounds()
        capture("102-reassessment-score-chart")
        compose.onNodeWithText(label).performClick()
        SystemClock.sleep(450)
        compose.onNodeWithText("4차 재진단").assertIsDisplayed()
        compose.onNodeWithText("문항별 결과").assertIsDisplayed()
        capture("103-reassessment-chart-selected-record")
        compose.onNodeWithText("뒤로 가기").performClick()
        SystemClock.sleep(450)
        check(kotlin.math.abs(compose.onNodeWithText(label).bounds().top - position.top) <= 3)
        compose.onNodeWithText("자세히 보기").performClick()
        SystemClock.sleep(450)
        compose.onNodeWithText("전체 진단 기록").assertIsDisplayed()
        compose.onNodeWithText("9차 재진단").assertIsDisplayed()
        compose.onNodeWithText("뒤로 가기").performClick()
        SystemClock.sleep(450)
        check(kotlin.math.abs(compose.onNodeWithText(label).bounds().top - position.top) <= 3)
    }

    @Test fun emptyReassessmentGraphKeepsPositionAndDisablesHistoryLink() {
        compose.setContent { LicensePlannerTheme {
            ReassessmentScoreChart(emptyList(), false, {}, {})
        } }
        compose.onNodeWithText("아직 재진단 기록이 없어요.").assertIsDisplayed()
        compose.onNodeWithText("자세히 보기").assertIsNotEnabled()
    }

    @Test fun todaysEarlierSessionStillOffersMovingWhileYesterdayNeedsAReport() {
        val day = LocalDate.of(2026, 12, 10)
        val minute = day.atTime(20, 0)
        val entry = CalendarEntry(plan.ordinal, "study-today-policy", "오늘 오전 학습", day.atTime(8, 0), day.atTime(9, 0))
        val source = plan.copy(current = StudyPlanResponse(listOf(ScheduleRow(entry.id, WireDateTime.format(entry.start), WireDateTime.format(entry.end), entry.title))))
        check(canStartCalendarMove(entry, source, minute))
        check(!canStartCalendarMove(entry, source, day.plusDays(1).atStartOfDay()))
        check(calendarMoveFinalProblem(source, entry.id, day.plusDays(1).atTime(10, 0), minute) == null)
        var edited = false
        compose.setContent { LicensePlannerTheme {
            SessionDetailScreen(ordinal = source.ordinal,
                session = PlanGrouping.sessions(source.current.schedules).single(), report = null, canReport = true,
                unsaved = false, replacement = null, storage = PlanStorage.Ready, onReport = {}, onRetryLoad = {}, onRetrySave = {}, onBack = {},
                onRecord = { true }, onEditTime = { edited = true }, onAutoMove = {}, started = false)
        } }
        compose.onNodeWithText("날짜·시간 수정").assertIsEnabled()
        compose.onNodeWithText("날짜·시간 수정").performClick()
        check(edited)
        capture("today-session-move-date-cutoff")
    }

    @Test fun aSessionCreationAlarmIsOnlyAppliedWhenTheScheduleIsSaved() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = com.swpp.licenseplanner.data.StudyReminderPreferences(context)
        val previous = prefs.load()
        val store = com.swpp.licenseplanner.data.AtomicFilePlanStore.open(context, com.swpp.licenseplanner.data.StudyReminderController.scope)
        val snapshot = kotlinx.coroutines.runBlocking { (store.load() as com.swpp.licenseplanner.data.PlanStoreLoad.Loaded).snapshot }
        try {
            check(prefs.save(StudyReminderSettings()))
            var submitted: com.swpp.licenseplanner.ui.SessionDraft? = null
            compose.setContent { LicensePlannerTheme {
                AddSessionDialog(listOf(plan), today.plusDays(1), null,
                    onSubmit = { draft, _, _ -> submitted = draft }, onDismiss = {})
            } }
            compose.scrollToText("일정 알람 설정")
            compose.onNodeWithText("일정 알람 설정").performClick()
            compose.onNodeWithText("없음").performClick()
            check(prefs.load() == StudyReminderSettings()) { "Editing the creation draft changed saved alarm settings" }
            capture("study-reminder-creation-choice")
            compose.scrollToText("추가하기")
            compose.onNodeWithText("추가하기").performClick()
            check(checkNotNull(submitted).reminderMinutes == -1)
            val ordinal = maxOf(snapshot.nextOrdinal, 9001)
            val id = "study-creation-alarm"
            val row = plan.current.schedules.first { !it.scheduleId.startsWith("external-") }.copy(scheduleId = id)
            val savedPlan = plan.copy(ordinal = ordinal, current = StudyPlanResponse(listOf(row)))
            val pending = snapshot.copy(plans = snapshot.plans + savedPlan, nextOrdinal = ordinal + 1,
                newSessionReminder = NewSessionReminder(ordinal, id, submitted!!.reminderMinutes))
            check(kotlinx.coroutines.runBlocking { store.save(pending) })
            check(prefs.load().defaultMinutes == 10)
            check(prefs.load().minutes(ordinal, id) == -1)
            check(kotlinx.coroutines.runBlocking { (store.load() as com.swpp.licenseplanner.data.PlanStoreLoad.Loaded).snapshot.newSessionReminder } == null)
        } finally {
            check(prefs.save(previous))
            check(kotlinx.coroutines.runBlocking { store.save(snapshot) })
        }
    }

    @Test fun reminderDefaultsAndOverridesAreSelectable() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = com.swpp.licenseplanner.data.StudyReminderPreferences(context)
        val previous = prefs.load()
        try {
            check(prefs.save(StudyReminderSettings()))
            var individual by mutableStateOf(false)
            compose.setContent { LicensePlannerTheme { Surface(Modifier.fillMaxSize()) {
                if (individual) StudyReminderSetting(9001, "study-alarm-test") else StudyReminderSetting()
            } } }
            compose.onNodeWithText("10분 전").assertIsDisplayed()
            compose.onNodeWithText("10분 전").performClick()
            compose.onNodeWithText("30분 전").performClick()
            SystemClock.sleep(400)
            check(prefs.load().defaultMinutes == 30)
            capture("study-reminder-default-setting")
            compose.runOnIdle { individual = true }
            compose.onNodeWithText("30분 전 · 기본값").assertIsDisplayed()
            compose.onNodeWithText("30분 전 · 기본값").performClick()
            compose.onNodeWithText("없음").performClick()
            SystemClock.sleep(400)
            check(prefs.load().minutes(9001, "study-alarm-test") == -1)
            capture("study-reminder-session-override")
            compose.onNodeWithText("없음").performClick()
            compose.onNodeWithText("기본값 사용 (30분 전)").performClick()
            SystemClock.sleep(400)
            check(!prefs.load().overrides.containsKey(reminderKey(9001, "study-alarm-test")))
        } finally {
            check(prefs.save(previous))
            kotlinx.coroutines.runBlocking { com.swpp.licenseplanner.data.StudyReminderController.refresh(context) }
        }
    }

    @Test fun reminderActuallyNotifiesAndTapOpensTheSavedSession() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val controller = com.swpp.licenseplanner.data.StudyReminderController
        check(controller.ready(context)) { "Grant notification and exact-alarm access to this isolated demo test app before running." }
        val prefs = com.swpp.licenseplanner.data.StudyReminderPreferences(context)
        val previous = prefs.load()
        val store = com.swpp.licenseplanner.data.AtomicFilePlanStore.open(context, controller.scope)
        val original = kotlinx.coroutines.runBlocking { (store.load() as com.swpp.licenseplanner.data.PlanStoreLoad.Loaded).snapshot }
        val start = java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul")).plusMinutes(1).withSecond(0).withNano(0)
        val id = "study-alarm-test"
        val ordinal = maxOf(original.nextOrdinal, 9001)
        val reminderPlan = SessionPlan.register(ordinal, plan.original.copy(
            preparationStart = WireDateTime.formatDate(start.toLocalDate()), examDate = WireDateTime.formatDate(start.toLocalDate().plusDays(1))),
            StudyPlanResponse(listOf(ScheduleRow(id, WireDateTime.format(start), WireDateTime.format(start.plusMinutes(30)), "알람 검증 학습"))), true)
        val notifications = context.getSystemService(android.app.NotificationManager::class.java)
        try {
            check(prefs.save(StudyReminderSettings(-1, mapOf(reminderKey(ordinal, id) to 0))))
            check(kotlinx.coroutines.runBlocking { store.save(original.copy(plans = original.plans + reminderPlan, nextOrdinal = ordinal + 1)) })
            compose.setContent { LicensePlannerTheme { Text("학습 일정 알람 도착 확인 중") } }
            val deadline = SystemClock.uptimeMillis() + 75_000
            var notification: android.service.notification.StatusBarNotification? = null
            while (notification == null && SystemClock.uptimeMillis() < deadline) {
                notification = notifications.activeNotifications.firstOrNull { it.tag == reminderKey(ordinal, id) }
                if (notification == null) SystemClock.sleep(250)
            }
            val delivered = checkNotNull(notification) { "The scheduled AlarmManager notification did not arrive." }
            check(delivered.notification.extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString() == "알람 검증 학습")
            delivered.notification.contentIntent.send()
            SystemClock.sleep(700)
            compose.onNodeWithText("학습 일정").assertIsDisplayed()
            compose.onNodeWithText("알람 검증 학습").assertIsDisplayed()
            capture("study-reminder-notification-opens-session")
        } finally {
            check(prefs.save(previous))
            check(kotlinx.coroutines.runBlocking { store.save(original) })
            notifications.cancel(reminderKey(ordinal, id), 1)
        }
    }

    @Test fun structuredAllocationCommentShowsVerifiedBeforeAfterReasons() {
        val before = listOf(ScheduleRow("study-1", "2026/12/15/18/00", "2026/12/15/19/00", "회계원리"))
        val after = listOf(ScheduleRow("study-2", "2026/12/16/18/00", "2026/12/16/19/30", "회계원리"))
        val reason = "새 진단 정답률 40%를 배분 입력으로 사용했어요."
        val evidence = AllocationExplanation(version = 1, kind = "reassessment", reasonSource = "verified_rules",
            scope = "all_study_schedules", scopeNote = "과거 기록과 유지되는 완료 일정을 포함한 전체 학습 일정의 배정 시간을 비교해요.",
            beforeTotalMinutes = 60, afterTotalMinutes = 90, topics = listOf(AllocationTopicExplanation(
                topic = "회계원리", beforeMinutes = 60, afterMinutes = 90, deltaMinutes = 30, diagnosticPercent = 40.0,
                reasons = listOf(reason, "진단 정답률이 취약 기준 80% 미만이어서 남은 공부에 반드시 포함되는 주제예요."))))
        val comment = allocationComment("진단 결과를 반영한 배정 미리보기예요.", evidence, after, before)
        check(comment != null && comment.contains("60분 → 90분 (+30분)"))
        compose.setContent { LicensePlannerTheme {
            AllocationComparisonScreen("주택관리사보 1차", listOf(AllocationChange("회계원리", 60, 90)), {}, {}, agentSummary = comment)
        } }
        compose.onNodeWithText("AI 코멘트 보기").performClick()
        compose.onNodeWithText("AI 코멘트").assertIsDisplayed()
        compose.onNodeWithText("전체 배정 60분 → 90분").assertIsDisplayed()
        val detail = "회계원리 · 60분 → 90분 (+30분)\n" + evidence.topics.single().reasons.joinToString("\n") { "• $it" }
        compose.scrollToText(detail)
        compose.onNodeWithText(detail).assertIsDisplayed()
        capture("allocation-comment-verified-reasons")
        compose.onNodeWithText("닫기").performClick()
        compose.onNodeWithText("달력에서 변경 예정 일정 보기").assertIsDisplayed()
    }

    @Test fun generatedSummaryCommentOpensScrollsAndResetsAndEmptyValuesAreDisabled() {
        val paragraphs = (1..20).map { "API 코멘트 $it: 학습 주제와 배정 시간을 검증한 서버 안내입니다." }
        var summary by mutableStateOf<String?>(paragraphs.joinToString("\n\n"))
        compose.setContent { LicensePlannerTheme {
            GeneratedPlanSummaryScreen(plan.copy(current = plan.current.copy(agentSummary = summary)), {}, {}, today = today)
        } }
        compose.onNodeWithText("AI 코멘트 보기").assertIsDisplayed()
        check(!compose.hasVisibleText(paragraphs.first()))
        val icon = compose.onNodeWithText("AI 코멘트 보기").bounds()
        val preview = compose.onNodeWithText("일정 미리보기").bounds(preferClickable = true)
        check(icon.right >= preview.right - 3 && icon.bottom < preview.top)
        check(preview.top - icon.bottom < 140) { "Comment icon is not immediately above the footer" }
        capture("82-generated-summary-comment-above-footer")
        compose.onNodeWithText("AI 코멘트 보기").performClick()
        compose.onNodeWithText(paragraphs.first()).assertIsDisplayed()
        compose.scrollToText(paragraphs.last())
        compose.onNodeWithText(paragraphs.last()).assertIsDisplayed()
        capture("78-generated-summary-comment-scrolled")
        compose.onNodeWithText("AI 코멘트 닫기").performClick()
        compose.onNodeWithText("AI 코멘트 보기").performClick()
        compose.onNodeWithText(paragraphs.first()).assertIsDisplayed()
        val height = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.heightPixels
        check(compose.onNodeWithText("닫기").bounds().bottom < height)
        compose.onNodeWithText("닫기").performClick()
        for (empty in listOf<String?>(null, "  \n  ")) {
            compose.runOnIdle { summary = empty }
            compose.onNodeWithText("AI 코멘트 없음").performClick()
            check(!compose.hasVisibleText("AI 코멘트"))
        }
        capture("79-generated-summary-comment-disabled")
    }

    @Test fun planAdjustmentPreviewShowsApiCommentAndNoCommentStaysDisabled() {
        val state = state().apply { show(CalendarView.Week, today.plusDays(1)) }
        val text = "남은 공부 3개, 총 180분을 선호 시간에 맞춰 다시 배치했어요."
        var summary by mutableStateOf<String?>(text)
        var applied = 0
        compose.setContent { LicensePlannerTheme {
            Calendar(state, exam = CalendarExamPreview(1, plan.current.schedules, setOf("study-1"), today.plusDays(26), today.plusDays(26),
                1, 0, false, { applied++ }, {}, remaining = true, agentSummary = summary))
        } }
        val icon = compose.onNodeWithText("AI 코멘트 보기").bounds()
        val panelTitle = compose.onNodeWithText("남은 공부 다시 배치 미리보기").bounds()
        check(icon.bottom < panelTitle.top)
        val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        val width = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.widthPixels
        // Accessibility touch bounds can extend 2dp beyond the 44dp visual circle.
        check(kotlin.math.abs(icon.right - (width - 22 * density)) <= 3 * density + 1) { "icon=$icon width=$width density=$density" }
        capture("83-adjustment-comment-above-panel")
        compose.onNodeWithText("AI 코멘트 보기").performClick()
        compose.onNodeWithText(text).assertIsDisplayed()
        check(applied == 0)
        capture("80-adjustment-preview-api-comment")
        compose.onNodeWithText("닫기").performClick()
        compose.onNodeWithText("남은 공부 다시 배치 미리보기").assertIsDisplayed()
        for (empty in listOf<String?>(null, " ")) {
            compose.runOnIdle { summary = empty }
            compose.onNodeWithText("AI 코멘트 없음").performClick()
            check(!compose.hasVisibleText("AI 코멘트"))
        }
        check(applied == 0)
        capture("81-adjustment-preview-comment-disabled")
    }

    @Test fun allocationComparisonCommentIsAvailableBeforeCalendarPreview() {
        val text = "진단 결과와 학습 기록을 반영한 API 요약입니다."
        compose.setContent { LicensePlannerTheme {
            AllocationComparisonScreen("테스트 계획", listOf(AllocationChange("함수", 120, 180)), {}, {}, agentSummary = text)
        } }
        val icon = compose.onNodeWithText("AI 코멘트 보기").bounds()
        val action = compose.onNodeWithText("달력에서 변경 예정 일정 보기").bounds(preferClickable = true)
        check(icon.bottom < action.top)
        check(action.top - icon.bottom < 140)
        compose.onNodeWithText("AI 코멘트 보기").performClick()
        compose.onNodeWithText(text).assertIsDisplayed()
        compose.onNodeWithText("닫기").performClick()
        capture("84-allocation-comparison-comment-anchor")
    }

    @Test fun generationWaitingCommentKeepsRightAnchorWhenApiSummaryArrives() {
        var state by mutableStateOf<GenerationState>(GenerationState.Loading)
        var storage by mutableStateOf<PlanStorage>(PlanStorage.Ready)
        val text = "3개 주제에 총 180분을 배정했습니다."
        compose.setContent { LicensePlannerTheme {
            GenerateScreen(state, storage, {}, {}, {}, {}, {})
        } }
        val waiting = compose.onNodeWithText("AI 코멘트 받는 중").bounds()
        compose.onNodeWithText("AI 코멘트 받는 중").performClick()
        check(!compose.hasVisibleText("AI 코멘트"))
        capture("85-generation-waiting-comment-anchor")
        compose.runOnIdle {
            storage = PlanStorage.SaveFailure
            state = GenerationState.Success(plan.current.copy(agentSummary = text), false)
        }
        val ready = compose.onNodeWithText("AI 코멘트 보기").bounds()
        check(waiting.right == ready.right)
        compose.onNodeWithText("AI 코멘트 보기").performClick()
        compose.onNodeWithText(text).assertIsDisplayed()
    }

    @Test fun sessionEditAndFollowUpButtonsDisableWhileSavingAndEnableWhenReady() {
        var storage by mutableStateOf<PlanStorage>(PlanStorage.Saving)
        var clicks = 0
        val session = PlanGrouping.sessions(plan.current.schedules).first()
        compose.setContent { LicensePlannerTheme {
            SessionDetailScreen(1, session, null, true, false, null, storage, {}, {}, {}, {},
                onRecord = { true }, onEditTime = { clicks++ }, onAutoMove = { clicks++ },
                followUpMinutes = 30, onFollowUp = { clicks++ })
        } }
        compose.scrollToText("날짜·시간 수정")
        compose.onNodeWithText("날짜·시간 수정").assertIsNotEnabled()
        compose.onNodeWithText("자동으로 옮기기").assertIsNotEnabled()
        compose.onNodeWithText("날짜·시간 수정").performClick()
        compose.onNodeWithText("자동으로 옮기기").performClick()
        capture("86-session-edit-buttons-disabled")
        compose.scrollToText("남은 공부 이어서 계획하기")
        compose.onNodeWithText("남은 공부 이어서 계획하기").assertIsNotEnabled()
        compose.onNodeWithText("남은 공부 이어서 계획하기").performClick()
        check(clicks == 0)
        compose.runOnIdle { storage = PlanStorage.Ready }
        compose.onNodeWithText("남은 공부 이어서 계획하기").assertIsEnabled()
        compose.onNodeWithText("남은 공부 이어서 계획하기").performClick()
        check(clicks == 1)
    }

    @Test fun sessionProgressSavingKeepsActionAppearanceAndBlocksRepeatedInput() {
        var storage by mutableStateOf<PlanStorage>(PlanStorage.Ready)
        var report by mutableStateOf(StudyCheckIn(StudyCheckInStatus.Partly, 35))
        var records = 0
        var edits = 0
        val session = PlanGrouping.sessions(plan.current.schedules).first()
        compose.setContent { LicensePlannerTheme {
            SessionDetailScreen(1, session, report, true, false, null, storage, {}, {}, {}, {},
                onRecord = { percent ->
                    records++
                    report = StudyCheckIn(StudyCheckIn.statusFor(percent), percent)
                    storage = PlanStorage.Saving
                    true
                }, onEditTime = { edits++ }, onAutoMove = { edits++ })
        } }
        compose.scrollToText("날짜·시간 수정")
        fun actionSample(): Int {
            val bounds = compose.onNodeWithText("날짜·시간 수정").buttonBounds()
            val bitmap = requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
            return bitmap.getPixel(bounds.left + 24, bounds.top + 24).also { bitmap.recycle() }
        }
        val readyColor = actionSample()
        compose.runOnIdle { storage = PlanStorage.Saving }
        compose.onNodeWithText("날짜·시간 수정").assertIsNotEnabled()
        compose.onNodeWithText("자동으로 옮기기").assertIsNotEnabled()
        check(actionSample() == readyColor) { "Saving changed the action background" }
        compose.onNodeWithText("날짜·시간 수정").performClick()
        check(edits == 0)
        compose.runOnIdle { storage = PlanStorage.Ready }
        check(actionSample() == readyColor)
        compose.scrollToText("다 했어요")
        compose.onNodeWithText("다 했어요").performClick()
        check(records == 1 && report.percent == 100)
        compose.onNodeWithText("다 했어요").assertIsNotEnabled()
        compose.onNodeWithText("일부 했어요").performClick()
        check(records == 1)
        capture("171-session-progress-saving-stable-actions")
        compose.runOnIdle { storage = PlanStorage.Ready }
        compose.onNodeWithText("일부 했어요").performClick()
        check(records == 2 && report.percent == 50)
        capture("172-session-progress-partly-saving")
    }

    @Test fun sessionConflictAndDeleteKeepTheirAppearanceThroughSaving() {
        var storage by mutableStateOf<PlanStorage>(PlanStorage.Ready)
        var actions = 0
        val entry = calendarEntries(listOf(plan)).first()
        val session = PlanGrouping.sessions(plan.current.schedules).first()
        compose.setContent { LicensePlannerTheme {
            SessionDetailScreen(1, session, StudyCheckIn(StudyCheckInStatus.Partly, 35), true, false,
                null, storage, {}, {}, {}, {}, onRecord = { true }, onDelete = { actions++ },
                conflict = com.swpp.licenseplanner.ui.screens.CalendarConflict(entry, emptyList()),
                conflictFix = ConflictFixUi(canMove = true, onManual = { actions++ },
                    onAuto = { actions++ }, onKeep = { actions++ }))
        } }
        val labels = listOf("학습 일정 삭제", "직접 수정하기", "자동 수정하기", "현재 일정 유지하고 충돌 해제")
        val bounds = labels.map { compose.onNodeWithText(it).buttonBounds() }
        fun pixels(): List<IntArray> {
            val bitmap = requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
            return bounds.map { b -> IntArray(b.width() * b.height()).also {
                bitmap.getPixels(it, 0, b.width(), b.left, b.top, b.width(), b.height())
            } }.also { bitmap.recycle() }
        }
        val before = pixels()
        compose.runOnIdle { storage = PlanStorage.Saving }
        labels.forEach { compose.onNodeWithText(it).assertIsNotEnabled() }
        val saving = pixels()
        check(before.zip(saving).all { (a, b) -> a.contentEquals(b) }) { "Conflict/delete appearance changed while saving" }
        capture("175-session-conflict-delete-saving")
        labels.forEach { compose.onNodeWithText(it).performClick() }
        check(actions == 0)
        check(!compose.hasVisibleText("학습 일정 삭제할까요?"))
        compose.runOnIdle { storage = PlanStorage.Ready }
        labels.forEach { compose.onNodeWithText(it).assertIsEnabled() }
        check(before.zip(pixels()).all { (a, b) -> a.contentEquals(b) })
    }

    @Test fun sessionResultColorsMatchTodayWhileSaving() {
        var storage by mutableStateOf<PlanStorage>(PlanStorage.Ready)
        var report by mutableStateOf(StudyCheckIn(StudyCheckInStatus.Partly, 35))
        val session = PlanGrouping.sessions(plan.current.schedules).first()
        compose.setContent { LicensePlannerTheme {
            SessionDetailScreen(1, session, report, true, false, null, storage, {}, {}, {}, {},
                onRecord = { percent ->
                    report = StudyCheckIn(StudyCheckIn.statusFor(percent), percent)
                    storage = PlanStorage.Saving
                    true
                })
        } }
        compose.scrollToText("못 했어요")
        for ((index, status) in listOf(StudyCheckInStatus.Missed, StudyCheckInStatus.Partly, StudyCheckInStatus.Done).withIndex()) {
            compose.runOnIdle { storage = PlanStorage.Ready }
            val node = compose.onNodeWithText(checkInStatusLabel(status))
            val bounds = node.buttonBounds()
            node.performClick()
            SystemClock.sleep(500)
            node.assertIsNotEnabled()
            fun background(): Int {
                val bitmap = requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
                return bitmap.getPixel(bounds.right - 24, bounds.centerY()).also { bitmap.recycle() }
            }
            check(background() == studyResultAccent(status).toArgb()) { "Wrong result color for $status" }
            capture("${176 + index}-session-result-${status.name.lowercase()}")
            compose.runOnIdle { storage = PlanStorage.Ready }
            check(background() == studyResultAccent(status).toArgb()) { "Result color changed after saving" }
        }
    }

    @Test fun conflictFixButtonsDisableDuringSearchAndBlockedStorage() {
        val entry = calendarEntries(listOf(plan)).first()
        val conflict = com.swpp.licenseplanner.ui.screens.CalendarConflict(entry, emptyList())
        var searching by mutableStateOf(true)
        var enabled by mutableStateOf(true)
        var clicks = 0
        compose.setContent { LicensePlannerTheme {
            ConflictBanner(conflict, ConflictFixUi(canMove = true, searching = searching, enabled = enabled,
                onManual = { clicks++ }, onAuto = { clicks++ }, onKeep = { clicks++ }))
        } }
        compose.onNodeWithText("직접 수정하기").assertIsNotEnabled()
        compose.onNodeWithText("자동 수정하기").assertIsNotEnabled()
        compose.onNodeWithText("직접 수정하기").performClick()
        check(clicks == 0)
        capture("87-conflict-fix-buttons-disabled")
        compose.runOnIdle { searching = false; enabled = false }
        compose.onNodeWithText("현재 일정 유지하고 충돌 해제").assertIsNotEnabled()
        compose.runOnIdle { enabled = true }
        compose.onNodeWithText("직접 수정하기").assertIsEnabled()
        compose.onNodeWithText("직접 수정하기").performClick()
        check(clicks == 1)
    }

    @Test fun generatedSummaryNavigationDisablesDuringDeletion() {
        var deleting by mutableStateOf(true)
        var clicks = 0
        compose.setContent { LicensePlannerTheme {
            GeneratedPlanSummaryScreen(plan, { clicks++ }, { clicks++ }, today = today, deleting = deleting)
        } }
        compose.onNodeWithText("이전 단계").assertIsNotEnabled()
        compose.onNodeWithText("이전 단계").performClick()
        check(clicks == 0)
        capture("88-summary-navigation-disabled")
        compose.runOnIdle { deleting = false }
        compose.onNodeWithText("이전 단계").assertIsEnabled()
    }

    @Test fun monthTimeReviewCancelReturnsToUnappliedPreview() {
        monthDragLayout(expanded = false)
        compose.onNodeWithText("일 보기에서 조정할까요?").assertIsDisplayed()
        compose.onNodeWithText("취소").performClick()
        SystemClock.sleep(350)
        check(!compose.hasVisibleText("일 보기에서 조정할까요?"))
        compose.onNodeWithText("변경 전").assertIsDisplayed()
        compose.onNodeWithText("변경 후").assertIsDisplayed()
        compose.onNodeWithText("상세 일정 접기").assertIsDisplayed()
        compose.onNodeWithText("이동하기").performClick()
        compose.onNodeWithText("일 보기에서 조정할까요?").assertIsDisplayed()
        compose.onNodeWithText("취소").performClick()
        compose.onNodeWithText("취소").performClick()
        SystemClock.sleep(350)
        val original = calendarEntries(listOf(plan)).first { it.id == "study-1" }
        compose.onNodeWithText(original.accessibilityLabel()).assertIsDisplayed()
    }

    @Test fun monthDateOnlyMoveDisablesForSamePlanConflict() {
        monthDragLayout(expanded = false, samePlanOverlap = true)
        compose.onNodeWithText("날짜만 이동").assertIsNotEnabled()
        compose.onNodeWithText("날짜만 이동").performClick()
        check(!compose.hasVisibleText("이동하는 중…"))
        compose.onNodeWithText("일 보기에서 조정할까요?").assertIsDisplayed()
        capture("89-month-date-only-disabled-for-conflict")
        compose.onNodeWithText("시간 조정하기").assertIsEnabled()
        compose.onNodeWithText("시간 조정하기").performClick()
        compose.onNodeWithText("학습 시간 조정").assertIsDisplayed()
    }

    @Test fun scheduleColorPreferencesSurviveReload() {
        val original = com.swpp.licenseplanner.ui.theme.ScheduleColors.overrides
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val prefix = "color-preferences-test-${SystemClock.uptimeMillis()}-"
        val context = object : android.content.ContextWrapper(target) {
            override fun getApplicationContext(): android.content.Context = this
            override fun getSharedPreferences(name: String, mode: Int): android.content.SharedPreferences =
                target.getSharedPreferences(prefix + name, mode)
        }
        try {
            com.swpp.licenseplanner.ui.theme.ScheduleColors.save(context, com.swpp.licenseplanner.ui.theme.ScheduleColor.Done, 0xFF7B61B5)
            com.swpp.licenseplanner.ui.theme.ScheduleColors.replace(emptyMap())
            com.swpp.licenseplanner.ui.theme.ScheduleColors.load(context)
            check(com.swpp.licenseplanner.ui.theme.CalendarStudyDone == androidx.compose.ui.graphics.Color(0xFF7B61B5))
            com.swpp.licenseplanner.ui.theme.ScheduleColors.reset(context)
            com.swpp.licenseplanner.ui.theme.ScheduleColors.load(context)
            check(com.swpp.licenseplanner.ui.theme.ScheduleColors.overrides.isEmpty())
        } finally {
            context.getSharedPreferences("schedule-colors", 0).edit().clear().commit()
            com.swpp.licenseplanner.ui.theme.ScheduleColors.replace(original)
        }
    }

    @Test fun settingsCalendarSelectionOnlySynchronizesAfterConfirmation() {
        var saved = setOf(1L)
        var confirmations = 0
        var dialog by mutableStateOf<CalendarSyncSelection?>(null)
        val calendars = listOf(com.swpp.licenseplanner.data.CalendarDestination(1, "개인 캘린더"),
            com.swpp.licenseplanner.data.CalendarDestination(2, "업무 캘린더"))
        compose.setContent { LicensePlannerTheme {
            CalendarSettingsScreen(CalendarDisplay.Ready(com.swpp.licenseplanner.data.CalendarReadWindow(today, today.plusDays(7)), emptyList()),
                onBack = {}, onRefresh = { dialog = CalendarSyncSelection(calendars, saved) }, onPermissions = {}, sync = dialog,
                onToggleCalendar = { id -> dialog = dialog?.let { it.copy(selected = if (id in it.selected) it.selected - id else it.selected + id) } },
                onCancelSync = { dialog = null }, onConfirmSync = { saved = dialog!!.selected; confirmations++; dialog = null })
        } }
        compose.onNodeWithText("캘린더 동기화").performClick()
        compose.onNodeWithText("동기화할 캘린더 선택").assertIsDisplayed()
        compose.onNodeWithText("업무 캘린더").performClick()
        check(saved == setOf(1L) && confirmations == 0)
        capture("63-calendar-sync-selection")
        compose.onNodeWithText("취소").performClick()
        SystemClock.sleep(250)
        check(saved == setOf(1L) && dialog == null)
        compose.onNodeWithText("캘린더 동기화").performClick()
        compose.onNodeWithText("개인 캘린더").performClick()
        compose.onNodeWithText("동기화").performClick()
        check(confirmations == 0 && dialog != null) // Empty selection disables confirmation.
        compose.onNodeWithText("업무 캘린더").performClick()
        compose.onNodeWithText("동기화").performClick()
        check(confirmations == 1 && saved == setOf(2L))
    }

    @Test fun scheduleColorCanBePreviewedCanceledAppliedAndReset() {
        val before = com.swpp.licenseplanner.ui.theme.ScheduleColors.overrides
        var settings by mutableStateOf(true)
        val calendar = state()
        try {
            compose.setContent { LicensePlannerTheme {
                if (settings) CalendarSettingsScreen(CalendarDisplay.PermissionMissing,
                    onBack = { settings = false }, onRefresh = {}, onPermissions = {},
                    onColorChange = { key, value -> com.swpp.licenseplanner.ui.theme.ScheduleColors.replace(
                        com.swpp.licenseplanner.ui.theme.ScheduleColors.overrides + (key to value)) },
                    onResetColors = { com.swpp.licenseplanner.ui.theme.ScheduleColors.replace(emptyMap()) })
                else Calendar(calendar)
            } }
            compose.scrollToAction("미확인·앞으로의 일정 색상 변경")
            compose.onNodeWithText("미확인·앞으로의 일정 색상 변경").performClick()
            compose.onNodeWithText("#7B61B5 선택").performClick()
            compose.onNodeWithText("취소").performClick()
            SystemClock.sleep(250)
            check(com.swpp.licenseplanner.ui.theme.ScheduleColors.overrides == before)
            compose.onNodeWithText("미확인·앞으로의 일정 색상 변경").performClick()
            compose.onNodeWithText("#7B61B5 선택").performClick()
            capture("64-schedule-color-picker")
            compose.onNodeWithText("적용하기").performClick()
            SystemClock.sleep(250)
            check(StudyState.Unknown.color == androidx.compose.ui.graphics.Color(0xFF7B61B5))
            compose.onNodeWithText("뒤로 가기").performClick()
            SystemClock.sleep(350)
            capture("65-calendar-custom-schedule-colors")
            compose.runOnIdle { settings = true }
            compose.scrollToAction("기본값으로")
            compose.onNodeWithText("기본값으로").performClick()
            check(com.swpp.licenseplanner.ui.theme.ScheduleColors.overrides.isEmpty())
        } finally { compose.runOnIdle { com.swpp.licenseplanner.ui.theme.ScheduleColors.replace(before) } }
    }

    @Test fun drawerSettingsIconOpensSettingsAndBackRestoresDrawer() {
        val calendar = state()
        var refreshes = 0
        compose.setContent { LicensePlannerTheme {
            val nav = rememberNavController()
            NavHost(nav, startDestination = "home") {
                composable("home") { Calendar(calendar, onSettings = { nav.navigate("settings") }) }
                composable("settings") {
                    CalendarSettingsScreen(CalendarDisplay.Ready(com.swpp.licenseplanner.data.CalendarReadWindow(today, today.plusDays(7)), emptyList()),
                        onBack = { calendar.settingsDrawerReturn = true; nav.popBackStack() },
                        onRefresh = { refreshes++ }, onPermissions = {})
                }
            }
        } }
        compose.onNodeWithText("계획 목록").performClick()
        SystemClock.sleep(400)
        val settings = compose.onNodeWithText("설정").bounds()
        val help = compose.onNodeWithText("계획 목록 도움말").bounds()
        check(!compose.hasVisibleLabel("계획 목록 닫기"))
        capture("61-drawer-settings-gear")
        check(help.right <= settings.left + 2 && kotlin.math.abs(settings.centerY() - help.centerY()) <= 2) { "Settings $settings; help $help" }
        compose.onNodeWithText("설정").performClick()
        compose.onNodeWithText("캘린더 권한 설정").assertIsDisplayed()
        capture("62-calendar-settings")
        compose.onNodeWithText("캘린더 동기화").performClick()
        check(refreshes == 1)
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        SystemClock.sleep(800)
        compose.onNodeWithText("계획 목록 도움말").assertIsDisplayed()
        compose.onNodeWithText("설정").performClick()
        compose.onNodeWithText("캘린더 권한 설정").assertIsDisplayed()
        compose.onNodeWithText("뒤로 가기").performClick()
        SystemClock.sleep(800)
        compose.onNodeWithText("계획 목록 도움말").assertIsDisplayed()
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val metrics = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, metrics.widthPixels - 8f, metrics.heightPixels * .5f, 0)
            check(automation.injectInputEvent(event, true)); event.recycle()
        }
        SystemClock.sleep(400)
        check(!compose.hasVisibleLabel("계획 목록 도움말")) { "Outside tap should dismiss the drawer without a close icon" }
    }

    @Test fun generatedPlanSummaryWaitsForPreviewAction() {
        val calendar = state()
        var confirmed = false
        var deletionCalls = 0
        val scrollRef = java.util.concurrent.atomic.AtomicReference<androidx.compose.foundation.ScrollState>()
        val summaryPlan = plan.copy(current = plan.current.copy(schedules = plan.current.schedules +
            ScheduleRow("external-1", "2026/12/05/00/00", "2026/12/06/00/00", "휴대폰 일정")))
        compose.setContent { LicensePlannerTheme {
            val nav = rememberNavController()
            NavHost(nav, startDestination = "summary") {
                composable("summary") {
                    val scroll = androidx.compose.foundation.rememberScrollState()
                    SideEffect { scrollRef.set(scroll) }
                    GeneratedPlanSummaryScreen(summaryPlan, onBack = {}, scrollState = scroll, today = today,
                        onTopicDetails = {}, onDeleteForEdit = {
                            deletionCalls++
                            nav.navigate("preferences") { popUpTo("summary") { inclusive = true } }
                        }, onPreview = {
                            calendar.newPlan = plan.ordinal
                            calendar.show(CalendarView.Week, today)
                            nav.navigate("preview")
                        })
                }
                composable("preferences") { androidx.compose.material3.Text("선호 시간 설정으로 복귀") }
                composable("preview") {
                    Calendar(calendar, newPlan = CalendarNewPlanPreview(
                        1, 3, 180, today, today.plusDays(26), false, null, { confirmed = true }, plan.displayName,
                        certificationName = Certifications.nameFor(plan.original.certificationId),
                        onBack = { if (nav.currentDestination?.route == "preview") {
                            calendar.newPlan = null
                            nav.popBackStack()
                        } }))
                }
            }
        } }
        compose.onNodeWithText("학습 계획 생성하기").assertIsDisplayed()
        compose.onNodeWithText("총 학습 시간").assertIsDisplayed()
        compose.onNodeWithText("3시간").assertIsDisplayed() // External rows are not counted as study.
        check(!compose.hasVisibleText("새 학습 계획 미리보기"))
        compose.runOnIdle { scrollRef.get().dispatchRawDelta(10000f) }
        val savedScroll = scrollRef.get().value
        check(savedScroll > 0)
        compose.onNodeWithText("학습 주제별 시간 배정 자세히 보기").assertIsDisplayed()
        capture("54-summary-shared-allocation-card")
        compose.onNodeWithText("일정 미리보기").performClick()
        SystemClock.sleep(600)
        check(calendar.view == CalendarView.Week)
        compose.onNodeWithText("새 학습 계획 미리보기").assertIsDisplayed()
        compose.onNodeWithText("이전 단계").assertIsDisplayed()
        capture("55-week-preview-return-to-summary")
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        SystemClock.sleep(500)
        compose.onNodeWithText("학습 계획 생성하기").assertIsDisplayed()
        check(!confirmed) { "Back must return to summary without confirming the plan" }
        check(scrollRef.get().value == savedScroll) { "Summary scroll was not restored" }
        capture("56-summary-restored-scroll")
        compose.onNodeWithText("일정 미리보기").performClick()
        SystemClock.sleep(500)
        compose.onNodeWithText("이전 단계").performClick()
        SystemClock.sleep(500)
        compose.onNodeWithText("학습 계획 생성하기").assertIsDisplayed()
        check(scrollRef.get().value == savedScroll && !confirmed && deletionCalls == 0)
        compose.onNodeWithText("이전 단계").performClick()
        compose.onNodeWithText("선호 시간 설정으로 돌아갈까요?").assertIsDisplayed()
        check(deletionCalls == 0)
        capture("59-summary-return-confirmation")
        compose.onNodeWithText("취소").performClick()
        SystemClock.sleep(300)
        check(scrollRef.get().value == savedScroll && deletionCalls == 0)
        compose.onNodeWithText("이전 단계").performClick()
        compose.onNodeWithText("삭제하고 돌아가기").performClick()
        SystemClock.sleep(500)
        check(deletionCalls == 1)
        compose.onNodeWithText("선호 시간 설정으로 복귀").assertIsDisplayed()
    }

    @Test fun fullscreenAvailabilityPaletteAndUndo() {
        val monday = today.plusDays(2)
        val base = Weekday.entries.associateWith { day -> DayAvailability.of(
            if (day in setOf(Weekday.MONDAY, Weekday.WEDNESDAY, Weekday.FRIDAY))
                listOf(WindowSpec(java.time.LocalTime.of(18, 0), 120)) else emptyList()) }
        var form by mutableStateOf(PlanFormState(preparationStart = monday, examDate = monday.plusWeeks(3), availability = base))
        var week by mutableStateOf<LocalDate?>(monday)
        val actions = AvailabilityActions(onCapture = { _, _, _ -> null }, onApply = { _, _, _, _ -> emptyList() },
            onRemove = { false }, onShowWeek = { week = it }, onReplaceWeek = {}, onClearWeek = {}, onResetWeek = {},
            onPaint = { target, brush, cells, paint -> form = com.swpp.licenseplanner.domain.paintAvailability(form, target, brush, cells, paint) },
            onRestorePainting = { form = it.restore(form) })
        compose.setContent { LicensePlannerTheme {
            AvailabilityScreen(form, week, false, true, CalendarReadState.Loaded(1, 0, 0), actions, {}, {}, {}, {}, onClose = {},
                existingBusy = listOf(
                    com.swpp.licenseplanner.domain.AvailabilityBusy("휴대폰 일정", monday.atTime(18, 30), monday.atTime(19, 30)),
                    com.swpp.licenseplanner.domain.AvailabilityBusy("다른 계획 학습", monday.plusDays(2).atTime(19, 0), monday.plusDays(2).atTime(20, 0))))
        } }
        val hintText = "빈칸은 칠하기 · 칠한 칸은 지우기\n시간 눈금을 끌어 위아래로 이동"
        val hintBounds = compose.onNodeWithText(hintText).bounds()
        val paletteBounds = compose.onNodeWithText("시간 설정 팔레트").bounds()
        check(hintBounds.right + 32 <= paletteBounds.left)
        val dayColumns = listOf("일", "월", "화", "수", "목", "금", "토").map { compose.onNodeWithText(it).bounds() }
        check(dayColumns.zipWithNext().all { (left, right) -> left.left < right.left })
        compose.onNodeWithText("12월 6일 – 12월 12일").assertIsDisplayed()
        check(!compose.hasVisibleText("이번 주 휴식")) { "The persistent legend should be in help, not above the calendar" }
        compose.onNodeWithText("공부 시간 안내").performClick()
        listOf("매주 반복", "이번 주 추가", "이번 주 휴식").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onNodeWithText("빨강 · 매주 반복: 준비 기간의 모든 주에 같은 기본 시간으로 적용해요.").assertIsDisplayed()
        capture("50-availability-help-legend")
        compose.onNodeWithText("안내 닫기").performClick()
        SystemClock.sleep(300)
        capture("51-availability-compact-header")
        fun cycle(label: String) {
            val before = form
            compose.onNodeWithText("시간 설정 팔레트").performClick()
            SystemClock.sleep(250)
            compose.onNodeWithText(label).assertIsDisplayed()
            check(form == before) { "Cycling the palette must not edit any layer" }
        }
        fun stroke() {
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            // Anchor to the visible hour instead of screen pixels, since the scope and undo
            // rows change the grid's viewport height while the same time cells remain editable.
            val hourTop = compose.onNodeWithText("5").bounds().top
            val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
            val startY = hourTop + 12 * density
            val endY = hourTop + 42 * density
            val x = compose.onNodeWithText("화").bounds().exactCenterX()
            val down = SystemClock.uptimeMillis()
            for ((action, y) in listOf(MotionEvent.ACTION_DOWN to startY, MotionEvent.ACTION_MOVE to endY, MotionEvent.ACTION_UP to endY)) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
                check(automation.injectInputEvent(event, true)); event.recycle()
            }
            SystemClock.sleep(350)
        }
        cycle("이번 주 추가")
        stroke()
        check(form.availability == base)
        check(form.availabilityOverrides.getValue(monday).getValue(Weekday.TUESDAY).windows().isNotEmpty())
        compose.onNodeWithText("실행 취소").performClick()
        SystemClock.sleep(300)
        check(form.availabilityOverrides.isEmpty())
        cycle("이번 주 쉬어요")
        stroke() // Gray can now be painted on an empty Tuesday, not just on red cells.
        check(form.availability == base && form.availabilityOverrides.isEmpty())
        check(form.availabilityRest.getValue(monday).getValue(Weekday.TUESDAY).windows().isNotEmpty())
        val resting = form
        capture("46-availability-gray-on-empty")
        cycle("매주 기본")
        stroke() // Painting red over gray must produce red immediately and after release.
        check(form.availabilityRest.isEmpty())
        check(form.availability.getValue(Weekday.TUESDAY).windows().isNotEmpty())
        capture("47-availability-red-over-gray")
        compose.onNodeWithText("실행 취소").performClick()
        SystemClock.sleep(300)
        check(form == resting) { "Undo must restore every layer of the stroke" }
        cycle("이번 주 추가")
        cycle("이번 주 쉬어요")
        stroke() // Gray begins on gray, so this whole stroke erases it.
        check(form.availabilityRest.isEmpty())
        check(form.availability == base)
        compose.onNodeWithText("다음 주").performClick()
        SystemClock.sleep(350)
        compose.onNodeWithText("12월 13일 – 12월 19일").assertIsDisplayed()
        compose.onNodeWithText("설정").performClick()
        compose.onNodeWithText("공부 시간 추가 설정").assertIsDisplayed()
    }

    @Composable
    private fun Calendar(state: CalendarHomeState, storage: PlanStorage = PlanStorage.Ready,
                         exam: CalendarExamPreview? = null, newPlan: CalendarNewPlanPreview? = null,
                         adjustment: AdjustmentSelection = AdjustmentSelection(), reload: Boolean = false, onSettings: () -> Unit = {},
                         shownPlans: List<SessionPlan>? = null, batch: ConflictBatchState? = null,
                         moveSubmit: ((Int, String, java.time.LocalDateTime) -> Boolean)? = null,
                         completionAllowed: Boolean = true,
                         onReload: (Int) -> Unit = {},
                         onBatchStart: (List<Pair<Int, String>>) -> Boolean = { false },
                         onBatchConfirm: () -> Unit = {}, onBatchClose: () -> Unit = {},
                         onBatchStage: (Int, String, java.time.LocalDateTime) -> Boolean = { _, _, _ -> false }, notices: Map<Int, PlanConflictNotice> = emptyMap()) {
        val shown = if (reload) plan.copy(isDemo = false, scheduleCsvFile = "capture-review.csv", recovery = PlanRecovery.ReloadRequired) else plan
        HomeScreen(state, { today }, shownPlans ?: listOf(shown), shownPlans ?: listOf(shown), storage, false, {}, {}, {}, {},
            onRetryLoad = {}, onRetrySave = {}, onSettings = onSettings, notices = notices, currentMinute = { today.atTime(12, 0) },
            phoneDisplay = CalendarDisplay.Ready(com.swpp.licenseplanner.data.CalendarReadWindow(today.minusMonths(1), today.plusMonths(2)), emptyList()),
            onReloadPlan = onReload, adjustment = adjustment, onMoveSubmit = moveSubmit ?: { _, _, _ -> true },
            onTimeEditsApply = { _, _, _ -> CompletableDeferred<CalendarTimeApplyResult>().await() },
            examPreview = exam, newPlan = newPlan, conflictBatch = batch,
            onBatchStart = onBatchStart, onBatchConfirm = onBatchConfirm, onBatchClose = onBatchClose, onBatchStage = onBatchStage,
            onQuickReport = { true }, canReport = { _, _ -> true }, completionAllowed = completionAllowed)
    }

    private fun capture(name: String, settle: Boolean = true) {
        if (settle) compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val directory = File(instrumentation.targetContext.getExternalFilesDir(null), "loading-captures").apply { mkdirs() }
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    @Test fun initialPlanLoading() {
        val state = state()
        compose.setContent { LicensePlannerTheme { Calendar(state, PlanStorage.Loading) } }
        compose.onNodeWithText(LOADING_SAVED_PLANS).assertIsDisplayed()
        capture("01-initial-loading")
    }

    @Test fun bottomActionButtonsMatchAcrossCalendarViews() {
        val state = state()
        compose.setContent { LicensePlannerTheme { Calendar(state) } }
        var expected: List<android.graphics.Rect>? = null
        val labels = listOf("학습 계획 생성", QUICK_OVERVIEW_LABEL, "오늘의 일정", "빠른 메뉴 닫기")
        fun bounds() = labels.map { compose.onNodeWithText(it).bounds(preferClickable = true) }
        for (view in listOf(CalendarView.Month, CalendarView.Week, CalendarView.Day)) {
            compose.runOnIdle { state.show(view, today) }
            SystemClock.sleep(450)
            if (compose.hasVisibleLabel("빠른 메뉴 열기")) compose.onNodeWithText("빠른 메뉴 열기").performClick()
            SystemClock.sleep(350)
            val positions = bounds()
            println("Action bounds in $view: $positions")
            check(expected == null || expected == positions) { "Bottom action positions differ in $view: $positions vs $expected" }
            expected = positions
            capture("${view.name}-unified-action-style")
            compose.onNodeWithText(QUICK_OVERVIEW_LABEL).performClick()
            SystemClock.sleep(450)
            check(bounds() == positions) { "Overview changes button positions in $view: ${bounds()} vs $positions" }
            compose.onNodeWithText(QUICK_OVERVIEW_LABEL).performClick()
            SystemClock.sleep(450)
            check(bounds() == positions)
            compose.onNodeWithText("빠른 메뉴 닫기").performClick()
            SystemClock.sleep(350)
            check(compose.onNodeWithText("빠른 메뉴 열기").bounds(preferClickable = true) == positions.last()) {
                "Collapsing the menu moves its toggle in $view"
            }
        }
        compose.runOnIdle { state.show(CalendarView.Year, today) }
        SystemClock.sleep(450)
        check(!compose.hasVisibleLabel("빠른 메뉴 열기") && !compose.hasVisibleLabel("빠른 메뉴 닫기"))
        check(!compose.hasVisibleLabel(QUICK_OVERVIEW_LABEL) && !compose.hasVisibleLabel("오늘의 일정"))
        capture("Year-hidden-actions")
    }

    @Test fun planLoadFeedbackLifecycle() = verifyPlanLoadFeedback(CalendarView.Month)

    @Test fun successIsHeldUntilReturningToCalendarAndIsNotRepeatedOnAnotherReturn() {
        val state = state()
        var allowed by mutableStateOf(false)
        compose.setContent { LicensePlannerTheme { Calendar(state, completionAllowed = allowed) } }
        val message = CalendarSuccess.SessionAdded.message
        check(!compose.hasVisibleLabel(message))
        compose.runOnIdle { state.complete(CalendarSuccess.SessionAdded) }
        SystemClock.sleep(2_100)
        check(!compose.hasVisibleLabel(message))
        check(state.completion != null)
        compose.runNow { allowed = true }
        compose.onNodeWithText(message).assertIsDisplayed()
        capture("207-calendar-return-success", settle = false)
        SystemClock.sleep(2_100)
        check(!compose.hasVisibleLabel(message) && state.completion == null)
        compose.runOnIdle { allowed = false }
        compose.runOnIdle { allowed = true }
        check(!compose.hasVisibleLabel(message))
    }

    @Test fun verifiedBatchStillOffersApplyAndShowsCompletionInTheLoadFeedbackPosition() {
        val state = state().apply { show(CalendarView.Week, today) }
        var batch by mutableStateOf<com.swpp.licenseplanner.ui.ConflictBatchState?>(
            com.swpp.licenseplanner.ui.ConflictBatchState(listOf(plan), emptySet(), setOf(1 to "study-1"),
                ready = true, applied = 1, awaitingCompletion = true,
                recoveryNotice = "모든 변경이 서버에 반영됐어요. 적용하기를 눌러 완료해 주세요."))
        var confirmations = 0
        compose.setContent { LicensePlannerTheme {
            Calendar(state, batch = batch, onBatchConfirm = { confirmations++; batch = batch!!.copy(completed = true) },
                onBatchClose = { batch = null })
        } }
        compose.onNodeWithText("적용하기").assertIsEnabled()
        check(!compose.hasVisibleLabel(CONFLICT_ADJUSTMENT_COMPLETE))
        capture("203-verified-batch-awaiting-apply")
        compose.onNodeWithText("적용하기").performClick()
        compose.onNodeWithText(CONFLICT_ADJUSTMENT_COMPLETE).assertIsDisplayed()
        check(confirmations == 1 && batch == null)
        capture("204-conflict-adjustment-complete", settle = false)
        SystemClock.sleep(2_100)
        check(!compose.hasVisibleLabel(CONFLICT_ADJUSTMENT_COMPLETE))
        check(!compose.hasVisibleText("적용하기"))
    }

    @Test fun weekFloatingActionsAndFeedback() = verifyPlanLoadFeedback(CalendarView.Week)

    @Test fun dayFloatingActionsAndFeedback() = verifyPlanLoadFeedback(CalendarView.Day)

    private fun verifyPlanLoadFeedback(view: CalendarView) {
        val state = state().apply { show(view, today) }
        val loadingText = if (view == CalendarView.Month) LOADING_SAVED_PLANS else "계획 불러오는 중"
        var storage by mutableStateOf(PlanStorage.Ready)
        compose.setContent { LicensePlannerTheme { Calendar(state, storage) } }
        check(!compose.hasVisibleLabel("저장된 계획 불러오기 완료"))
        compose.runOnIdle { storage = PlanStorage.Loading }
        SystemClock.sleep(350)
        check(compose.hasVisibleText(loadingText))
        val loadingLeft = compose.onNodeWithText(LOADING_SAVED_PLANS).bounds().left
        val plusBounds = compose.onNodeWithText("빠른 메뉴 열기").bounds(preferClickable = true)
        capture("${view.name}-floating-loading")
        compose.onNodeWithText("빠른 메뉴 열기").performClick()
        SystemClock.sleep(400)
        check(!compose.hasVisibleText(loadingText))
        check(compose.hasVisibleLabel(LOADING_SAVED_PLANS))
        check(compose.onNodeWithText(LOADING_SAVED_PLANS).bounds().left == loadingLeft)
        check(compose.onNodeWithText("빠른 메뉴 닫기").bounds(preferClickable = true) == plusBounds)
        capture("${view.name}-floating-expanded")
        compose.runNow { storage = PlanStorage.Ready }
        SystemClock.sleep(350)
        check(compose.onNodeWithText("저장된 계획 불러오기 완료").bounds().left == loadingLeft)
        capture("${view.name}-floating-complete", settle = false)
        SystemClock.sleep(1_900)
        capture("${view.name}-floating-hidden", settle = false)
        check(!compose.hasVisibleLabel("저장된 계획 불러오기 완료"))
        check(!compose.hasVisibleLabel(LOADING_SAVED_PLANS))
        compose.onNodeWithText(QUICK_OVERVIEW_LABEL).performClick()
        compose.onNodeWithText("전체 학습 현황").assertIsDisplayed()
        SystemClock.sleep(450)
        check(compose.onNodeWithText("빠른 메뉴 닫기").bounds(preferClickable = true) == plusBounds) {
            "Opening overview must keep the action row anchored in $view"
        }
        capture("${view.name}-floating-overview")
        compose.onNodeWithText(QUICK_OVERVIEW_LABEL).performClick()
        SystemClock.sleep(450)
        check(compose.onNodeWithText("빠른 메뉴 닫기").bounds(preferClickable = true) == plusBounds)
        compose.onNodeWithText("오늘의 일정").performClick()
        compose.onNodeWithText("오늘의 일정 닫기").performClick()
        check(compose.hasVisibleLabel("빠른 메뉴 닫기"))
        compose.runOnIdle { storage = PlanStorage.Loading }
        compose.runOnIdle { storage = PlanStorage.LoadFailure }
        SystemClock.sleep(500)
        check(!compose.hasVisibleLabel("저장된 계획 불러오기 완료"))
    }

    @Test fun existingMoveSaving() {
        val start = today.plusDays(2).atTime(20, 0)
        val state = state().apply { pendingMove = CalendarMoveRequest(1, "study-1", start) }
        compose.setContent { LicensePlannerTheme { Calendar(state,
            adjustment = AdjustmentSelection(planOrdinal = 1, failedScheduleId = "study-1", state = AdjustmentState.Loading)) } }
        compose.onNodeWithText("적용하기").performClick()
        compose.onNodeWithText(CalendarMoveText.SENDING_NOTE).assertIsDisplayed()
        capture("02-move-saving")
    }

    private fun openMonthQuestion(): CalendarHomeState {
        val start = today.plusDays(2).atTime(20, 0)
        val state = state().apply { pendingMove = CalendarMoveRequest(1, "study-1", start) }
        compose.setContent { LicensePlannerTheme { Calendar(state) } }
        compose.waitForIdle()
        compose.runOnIdle { state.show(CalendarView.Month, start.toLocalDate()) }
        compose.onNodeWithText("적용하기").performClick()
        compose.onNodeWithText("일 보기에서 조정할까요?").assertIsDisplayed()
        return state
    }

    @Test fun manualViewSwitchCancelsMoveButSameViewAndPagingKeepIt() {
        val state = openMonthQuestion()
        compose.onNodeWithText("취소").performClick()
        compose.onNodeWithText("계획 목록").performClick()
        compose.onNodeWithText("월 보기, 선택됨").performClick()
        compose.onNodeWithText("적용하기").assertIsDisplayed()
        compose.onNodeWithText("다음 달").performClick()
        compose.onNodeWithText("적용하기").assertIsDisplayed()
        compose.onNodeWithText("계획 목록").performClick()
        compose.onNodeWithText("주 보기").performClick()
        SystemClock.sleep(400)
        check(state.view == CalendarView.Week)
        check(!compose.hasVisibleLabel("상세 일정 접기") && !compose.hasVisibleLabel("이동 안내 펼치기"))
        check(!compose.hasVisibleText("적용하기") && !compose.hasVisibleText("이동하기"))
        compose.onNodeWithText("계획 목록").performClick()
        compose.onNodeWithText("월 보기").performClick()
        SystemClock.sleep(350)
        check(state.view == CalendarView.Month)
        check(!compose.hasVisibleText("적용하기") && !compose.hasVisibleText("이동하기"))
    }

    @Test fun dateOnlySaving() {
        openMonthQuestion()
        compose.onNodeWithText("날짜만 이동").performClick()
        compose.onNodeWithText("이동하는 중…").assertIsDisplayed()
        capture("03-date-only-saving")
    }

    @Test fun dayCollectionApplying() {
        openMonthQuestion()
        compose.onNodeWithText("시간 조정하기").performClick()
        compose.onNodeWithText("학습 시간 조정").assertIsDisplayed()
        compose.onNodeWithText("적용하기").performClick()
        compose.onNodeWithText("적용하는 중…").assertIsDisplayed()
        capture("04-day-edits-applying")
    }

    @Test fun planChangeApplying() {
        val state = state().apply { show(CalendarView.Week, today.plusDays(1)) }
        val preview = CalendarExamPreview(1, plan.current.schedules, setOf("study-1"), today.plusDays(26), today.plusDays(26),
            1, 0, true, {}, {}, remaining = true)
        compose.setContent { LicensePlannerTheme { Calendar(state, exam = preview) } }
        compose.onNodeWithText("적용하는 중…").assertIsDisplayed()
        capture("05-replan-applying")
    }

    @Test fun summaryReturnDeletionShowsProgressAndAllowsRetry() {
        var deleting by mutableStateOf(false)
        var error by mutableStateOf<String?>(null)
        var calls = 0
        compose.setContent { LicensePlannerTheme {
            GeneratedPlanSummaryScreen(plan, onBack = {}, onPreview = {},
                onDeleteForEdit = { calls++; deleting = true }, deleting = deleting, returnError = error)
        } }
        compose.onNodeWithText("이전 단계").performClick()
        check(calls == 0)
        compose.onNodeWithText("삭제하고 돌아가기").performClick()
        compose.onNodeWithText("삭제하는 중…").assertIsDisplayed()
        check(calls == 1)
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        compose.onNodeWithText("삭제하는 중…").assertIsDisplayed()
        capture("60-summary-return-deleting")
        compose.runOnIdle { deleting = false; error = "삭제하지 못했어요. 다시 시도해 주세요." }
        compose.onNodeWithText("삭제하지 못했어요. 다시 시도해 주세요.").assertIsDisplayed()
        compose.onNodeWithText("삭제하고 돌아가기").performClick()
        check(calls == 2)
    }

    @Test fun searchExplainsScopeClearsQueryAndOpensResult() {
        val state = state().apply { searchQuery = "함수" }
        var opened: CalendarEntry? = null
        compose.setContent { LicensePlannerTheme {
            CalendarSearchScreen(state, { today }, listOf(plan), emptyMap(), CalendarDisplay.PermissionMissing,
                onEntry = { opened = it }, onBack = {})
        } }
        compose.onNodeWithText("표시 중인 학습 계획의 전체 기간을 검색해요.").assertIsDisplayed()
        compose.onNodeWithText("검색 결과 1개").assertIsDisplayed()
        capture("109-search-results-consistent")
        compose.onNodeWithText("검색어 지우기").performClick()
        check(state.searchQuery.isEmpty())
        compose.onNodeWithText("찾을 일정의 제목을 입력해 주세요.").assertIsDisplayed()
        compose.runOnIdle { state.searchQuery = "존재하지않는제목" }
        compose.onNodeWithText("검색 결과가 없어요. 다른 검색어를 입력해 주세요.").assertIsDisplayed()
        compose.runOnIdle { state.searchQuery = "함수" }
        val entry = calendarSearchEntries(listOf(plan), emptySet(), emptyMap(), CalendarDisplay.PermissionMissing, "함수").single()
        compose.onNodeWithText(entry.accessibilityLabel()).performClick()
        check(opened?.id == "study-1")
    }

    @Test fun addingSessionLocksFieldsUntilSaveFinishes() {
        var state by mutableStateOf<SessionAddState?>(null)
        val draft = SessionDraft(1, "함수와 데이터 관리", today.plusDays(1).atTime(19, 0), today.plusDays(1).atTime(20, 0))
        compose.setContent { LicensePlannerTheme {
            AddSessionDialog(listOf(plan), draft.start.toLocalDate(), state,
                { _, _, _ -> }, {}, initial = draft)
        } }
        compose.runOnIdle { state = SessionAddState.Sending(draft) }
        compose.onNodeWithText("차트와 분석").assertIsNotEnabled()
        compose.onNodeWithText("−").assertIsNotEnabled()
        compose.onNodeWithText("+").assertIsNotEnabled()
        compose.onNodeWithText("학습 일정 추가 닫기").assertIsNotEnabled()
        compose.onNodeWithText("취소").assertIsNotEnabled()
        compose.onNodeWithText("차트와 분석").performClick()
        compose.runOnIdle { state = null }
        compose.onNodeWithText("차트와 분석").assertIsEnabled()
        compose.onNodeWithText("추가하기").assertIsEnabled()
        capture("110-session-add-ready")
    }

    @Test fun captureOutsideNoticeUnfoldingOnTheCalendar() {
        val start = today.plusDays(2).atTime(16, 0)
        val calendar = state().apply { pendingMove = CalendarMoveRequest(1, "study-1", start) }
        var selection by mutableStateOf(AdjustmentSelection())
        compose.setContent { LicensePlannerTheme {
            Calendar(calendar, adjustment = selection, moveSubmit = { ordinal, id, destination ->
                selection = AdjustmentSelection(ordinal, id,
                    AdjustmentState.Failure(com.swpp.licenseplanner.data.ApiError.ManualMoveRejected(ManualMoveRejection.OutsideStudyWindows)),
                    manual = ManualDraft(destination))
                true
            })
        } }
        compose.onNodeWithText("적용하기").assertIsDisplayed()
        compose.onNodeWithText("상세 일정 접기").performClick()
        SystemClock.sleep(400)
        compose.onNodeWithText("이동 안내 펼치기").assertIsDisplayed()
        capture("outside-notice-calendar-before")
        compose.onNodeWithText("적용하기").performClick()
        compose.onNodeWithText(CalendarMoveText.OUTSIDE).assertIsDisplayed()
        SystemClock.sleep(500)
        val oldTime = compose.onNodeWithText("18:00–19:00").bounds()
        val newTime = compose.onNodeWithText("16:00–17:00").bounds()
        val button = compose.onNodeWithText("이동하기").buttonBounds()
        val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        check(oldTime.height() >= 17 * density && newTime.height() >= 17 * density)
        check(oldTime.bottom < button.top && newTime.bottom < button.top)
        compose.onNodeWithText("상세 일정 접기").assertIsDisplayed()
        capture("outside-notice-calendar-after")
    }

    @Test fun outsideMoveNoticeUnfoldsAndKeepsFullTimeCardsAbovePinnedActions() {
        var timeline by mutableStateOf(true)
        var progress by mutableStateOf<CalendarMoveProgress?>(null)
        var confirmations = 0
        val entry = calendarEntries(listOf(plan)).first { it.id == "study-1" }
        val draft = CalendarMoveDraft(entry, entry.start.plusDays(1).minusHours(2), timed = true)
        val state = CalendarMoveState().apply { sheetExpanded = true; resizeSheet(false, true) }
        compose.setContent { LicensePlannerTheme {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                CalendarMoveSheet(state, draft, listOf(entry), null, progress, timeline,
                    {}, {}, { confirmations++ }, {}, {}, {})
            }
        } }
        check(!state.sheetExpanded && state.sheetMinimal)
        compose.runOnIdle { progress = CalendarMoveProgress.OutsideWindows }
        SystemClock.sleep(400)
        val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        fun checkTimes() {
            compose.onNodeWithText(CalendarMoveText.OUTSIDE).assertIsDisplayed()
            val before = compose.onNodeWithText(calendarMoveTimes(entry.start, entry.end)).bounds()
            val after = compose.onNodeWithText(calendarMoveTimes(draft.start, draft.end)).bounds()
            val button = compose.onNodeWithText("이동하기").buttonBounds()
            check(before.height() >= 17 * density && after.height() >= 17 * density) { "Clipped time cards: $before / $after" }
            check(before.bottom <= button.top && after.bottom <= button.top)
        }
        check(state.sheetExpanded && !state.sheetMinimal)
        checkTimes()
        capture("outside-move-notice-expanded-timeline")
        compose.onNodeWithText("이동하기").performClick()
        check(confirmations == 1)
        compose.runOnIdle { timeline = false; progress = null; state.resizeSheet(false, false) }
        compose.runOnIdle { progress = CalendarMoveProgress.OutsideWindows }
        SystemClock.sleep(400)
        check(state.sheetExpanded && !state.sheetMinimal)
        checkTimes()
        capture("outside-move-notice-expanded-month")
    }

    @Test fun moveWarningsShareHeaderAboveTimeComparison() {
        var timeline by mutableStateOf(false)
        var problem by mutableStateOf<CalendarMoveProblem?>(null)
        var progress by mutableStateOf<CalendarMoveProgress?>(null)
        val entry = calendarEntries(listOf(plan)).first { it.id == "study-1" }
        val draft = CalendarMoveDraft(entry, entry.start.plusDays(1), timed = true)
        val state = CalendarMoveState().apply { sheetExpanded = true }
        compose.setContent { LicensePlannerTheme {
            CalendarMoveSheet(state, draft, listOf(entry), problem, progress, timeline,
                {}, {}, {}, {}, {}, {})
        } }
        for (timed in listOf(false, true)) {
            compose.runOnIdle { timeline = timed }
            for (restriction in CalendarMoveProblem.entries) {
                compose.runOnIdle { problem = restriction; progress = null }
                val warning = compose.onNodeWithText(restriction.message).bounds()
                check(compose.visibleTextCount(restriction.message) == 1)
                check(warning.top >= compose.onNodeWithText(calendarLongDate(draft.start.toLocalDate())).bounds().bottom)
                check(warning.bottom <= compose.onNodeWithText("변경 전").bounds().top)
            }
            for ((status, message) in listOf(
                CalendarMoveProgress.ExternalOverlap("휴대폰 일정과 시간이 겹쳐요.") to "휴대폰 일정과 시간이 겹쳐요.",
                CalendarMoveProgress.Rejected("이 시간으로 옮길 수 없어요.") to "이 시간으로 옮길 수 없어요.",
                CalendarMoveProgress.Failed("다시 시도해 주세요.") to "일정을 옮기지 못했어요. 다시 시도해 주세요.",
                CalendarMoveProgress.OutsideWindows to CalendarMoveText.OUTSIDE,
            )) {
                compose.runOnIdle { problem = null; progress = status }
                val warning = compose.onNodeWithText(message).bounds()
                check(warning.top >= compose.onNodeWithText(calendarLongDate(draft.start.toLocalDate())).bounds().bottom)
                check(warning.bottom <= compose.onNodeWithText("변경 전").bounds().top)
            }
        }
        capture("112-move-warnings-under-date")
    }

    @Test fun sessionAdding() {
        val state = state()
        val draft = SessionDraft(1, "함수와 데이터 관리", today.plusDays(1).atTime(19, 0), today.plusDays(1).atTime(20, 0))
        compose.setContent { LicensePlannerTheme {
            Calendar(state)
            AddSessionDialog(listOf(plan), draft.start.toLocalDate(), SessionAddState.Sending(draft), { _, _, _ -> }, {}, initial = draft)
        } }
        compose.onNodeWithText("추가하는 중…").assertIsDisplayed()
        capture("07-session-adding")
    }

    @Test fun todayReportSaving() {
        val state = state().apply { todayOpen = true }
        compose.setContent { LicensePlannerTheme { Calendar(state, PlanStorage.Saving) } }
        compose.onNodeWithText("오늘의 일정").assertIsDisplayed()
        compose.onNodeWithText("학습 진행률 저장 중").assertIsDisplayed()
        SystemClock.sleep(350)
        capture("08-today-report-saving")
    }

    @Test fun todayScheduleListScrollsWhileHeaderAndActionsStayFixed() {
        val original = calendarEntries(listOf(plan)).first { it.id == "study-2" }
        val entries = (1..8).map { original.copy(id = "today-$it", title = "오늘 학습 $it") }
        compose.setContent { LicensePlannerTheme {
            TodaySessionsDialog(today, entries, emptyList(), { _, _ -> true },
                percentFor = { _, _ -> null }, onReport = { true }, onOpen = {}, onClose = {}, onDiagnose = {})
        } }
        val title = compose.onNodeWithText("오늘의 일정").bounds()
        val diagnose = compose.onNodeWithText("자가 진단").buttonBounds()
        val save = compose.onNodeWithText("저장하기").buttonBounds()
        compose.onNodeWithText("오늘 학습 1").assertIsDisplayed()
        compose.scrollToText("오늘 학습 8")
        compose.onNodeWithText("오늘 학습 8").assertIsDisplayed()
        check(title == compose.onNodeWithText("오늘의 일정").bounds())
        check(diagnose == compose.onNodeWithText("자가 진단").buttonBounds())
        check(save == compose.onNodeWithText("저장하기").buttonBounds())
        capture("today-fixed-footer-scrolled-list")
    }

    @Test fun todayDiagnosisSavesStagedProgressBeforeOpeningThePlanPicker() {
        var choosing by mutableStateOf(false)
        var selected: Int? = null
        val saved = mutableMapOf<Pair<Int, String>, Int>()
        val finish = CompletableDeferred<Boolean>()
        val entry = calendarEntries(listOf(plan)).first { it.id == "study-2" }
        compose.setContent { LicensePlannerTheme {
            if (choosing) TodayDiagnosisDialog(listOf(plan), { null }, { selected = it }, { choosing = false })
            else TodaySessionsDialog(today, listOf(entry), emptyList(), { _, _ -> true },
                percentFor = { _, _ -> null }, onReport = { edits -> saved.putAll(edits); finish.await() },
                onOpen = {}, onClose = {}, onDiagnose = { choosing = true })
        } }
        compose.onNodeWithText("일부 했어요").performClick()
        compose.onNodeWithText("자가 진단").assertIsDisplayed()
        compose.onNodeWithText("자가 진단").performClick()
        compose.onNodeWithText("학습 진행률 저장 중").assertIsDisplayed()
        check(!choosing && saved == mapOf((1 to "study-2") to 50))
        compose.runOnIdle { finish.complete(true) }
        SystemClock.sleep(300)
        compose.onNodeWithText("어떤 계획을 진단할까요?").assertIsDisplayed()
        compose.onNodeWithText("취소").performClick()
        compose.onNodeWithText("오늘의 일정").assertIsDisplayed()
        // With no staged changes, the same fixed-label button opens the picker immediately.
        compose.onNodeWithText("자가 진단").performClick()
        compose.onNodeWithText(plan.displayName).performClick()
        check(selected == plan.ordinal)
    }

    @Test fun todayDiagnosisDoesNotNavigateWhenProgressCannotBeSaved() {
        var opened = false
        val entry = calendarEntries(listOf(plan)).first { it.id == "study-2" }
        compose.setContent { LicensePlannerTheme {
            TodaySessionsDialog(today, listOf(entry), emptyList(), { _, _ -> true },
                percentFor = { _, _ -> null }, onReport = { false }, onOpen = {}, onClose = {},
                onDiagnose = { opened = true })
        } }
        compose.onNodeWithText("다 했어요").performClick()
        compose.onNodeWithText("자가 진단").performClick()
        compose.onNodeWithText("저장하지 못했어요. 잠시 후 다시 확인해 주세요.").assertIsDisplayed()
        compose.onNodeWithText("자가 진단").assertIsDisplayed()
        check(!opened)
    }

    @Test fun todayReportsWaitForConfirmationAndKeepSpinnerInButton() {
        var open by mutableStateOf(true)
        val saved = mutableMapOf<Pair<Int, String>, Int>()
        val finish = CompletableDeferred<Boolean>()
        val entry = calendarEntries(listOf(plan)).first { it.id == "study-2" }
        compose.setContent { LicensePlannerTheme {
            if (open) TodaySessionsDialog(today, listOf(entry), emptyList(), { _, _ -> true },
                percentFor = { _, _ -> null }, onReport = { edits -> saved.putAll(edits); finish.await() },
                onOpen = {}, onClose = { open = false })
        } }
        compose.onNodeWithText("못 했어요").performClick()
        capture("168-today-missed-colors")
        compose.onNodeWithText("다 했어요").performClick()
        capture("169-today-done-colors")
        compose.onNodeWithText("일부 했어요").performClick()
        capture("170-today-partly-colors")
        check(saved.isEmpty())
        compose.onNodeWithText("저장하기").performClick()
        compose.onNodeWithText("학습 진행률 저장 중").assertIsDisplayed()
        check(saved == mapOf((1 to "study-2") to 50))
        capture("16-today-confirm-saving")
        compose.runOnIdle { finish.complete(true) }
        SystemClock.sleep(300)
        check(!open)
        check(!compose.hasVisibleText("오늘의 일정"))
    }

    @Test fun sidebarReloading() {
        val state = state()
        compose.setContent { LicensePlannerTheme { Calendar(state, reload = true,
            adjustment = AdjustmentSelection(planOrdinal = 1, state = AdjustmentState.Reloading)) } }
        compose.onNodeWithText("계획 목록").performClick()
        compose.scrollToText("불러오는 중…")
        compose.onNodeWithText("불러오는 중…").assertIsDisplayed()
        capture("09-sidebar-reloading")
    }

    private fun holdProgress(edge: Boolean) {
        val state = state()
        compose.setContent { LicensePlannerTheme { Calendar(state) } }
        val entry = calendarEntries(listOf(plan)).first { it.id == "study-1" }
        val bounds = compose.onNodeWithText(entry.accessibilityLabel()).bounds()
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val down = SystemClock.uptimeMillis()
        fun inject(action: Int, x: Float, y: Float) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
            check(automation.injectInputEvent(event, true))
            event.recycle()
        }
        inject(MotionEvent.ACTION_DOWN, bounds.exactCenterX(), bounds.exactCenterY())
        SystemClock.sleep(if (edge) 650 else 220)
        if (edge) { inject(MotionEvent.ACTION_MOVE, 1060f, 1000f); SystemClock.sleep(380) }
        capture(if (edge) "11-edge-page-progress" else "10-long-press-progress", settle = false)
        inject(MotionEvent.ACTION_UP, if (edge) 1060f else bounds.exactCenterX(), if (edge) 1000f else bounds.exactCenterY())
    }
    @Test fun longPressProgress() = holdProgress(false)
    @Test fun edgePageProgress() = holdProgress(true)

    @Test fun sharedBottomContainerSwitchesAgendaOverviewAndRestoresCalendar() {
        val calendar = state().apply { show(CalendarView.Month, today); expandAgenda(false) }
        compose.setContent { LicensePlannerTheme { Calendar(calendar) } }
        SystemClock.sleep(400)
        val fullGrid = compose.onNodeWithText("8").bounds().top
        compose.onNodeWithText("6").performClick()
        SystemClock.sleep(450)
        compose.onNodeWithText("6일 일요일").assertIsDisplayed()
        val agendaGrid = compose.onNodeWithText("8").bounds().top
        check(agendaGrid < fullGrid) { "Opening the agenda did not resize the calendar" }
        compose.onNodeWithText("빠른 메뉴 열기").performClick()
        SystemClock.sleep(350)
        compose.onNodeWithText(QUICK_OVERVIEW_LABEL).performClick()
        SystemClock.sleep(450)
        compose.onNodeWithText("전체 학습 현황 열기").assertIsDisplayed()
        check(!compose.hasVisibleText("6일 일요일"))
        capture("93-shared-bottom-overview")
        compose.onNodeWithText("8").performClick()
        SystemClock.sleep(450)
        compose.onNodeWithText("8일 화요일").assertIsDisplayed()
        check(!compose.hasVisibleText("전체 학습 현황 열기"))
        check(kotlin.math.abs(compose.onNodeWithText("8").bounds().top - agendaGrid) <= 2)
        capture("94-shared-bottom-back-to-agenda")
        compose.runOnIdle { calendar.expandAgenda(false) }
        SystemClock.sleep(450)
        check(kotlin.math.abs(compose.onNodeWithText("8").bounds().top - fullGrid) <= 2) {
            "Closing the shared panel did not restore the calendar size"
        }
    }

    @Test fun expandedMonthDragLayout() { monthDragLayout(expanded = true) }
    @Test fun expandedMonthConflictNoticeAppearsBelowDate() { monthDragLayout(expanded = true, samePlanOverlap = true) }
    @Test fun collapsedMonthDragGuidance() { monthDragLayout(expanded = false) }
    @Test fun monthMoveMinimalStageOpensDetailsDirectly() {
        monthDragLayout(expanded = false, stopAtMinimal = true)
        capture("91-month-move-minimal-after-drop")
        fun swipe(label: String, up: Boolean) {
            val rect = compose.onNodeWithText(label).bounds()
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            val down = SystemClock.uptimeMillis()
            fun send(action: Int, y: Float) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, rect.exactCenterX(), y, 0)
                check(automation.injectInputEvent(event, true)); event.recycle()
            }
            val dy = if (up) -150f else 150f
            send(MotionEvent.ACTION_DOWN, rect.exactCenterY())
            repeat(8) { n -> send(MotionEvent.ACTION_MOVE, rect.exactCenterY() + dy * (n + 1) / 8); SystemClock.sleep(20) }
            send(MotionEvent.ACTION_UP, rect.exactCenterY() + dy)
            SystemClock.sleep(450)
        }
        swipe("이동 안내 펼치기", true)
        compose.onNodeWithText("상세 일정 접기").assertIsDisplayed()
        compose.onNodeWithText("변경 전").assertIsDisplayed()
        capture("92-month-move-direct-to-details")
        swipe("상세 일정 접기", false)
        compose.onNodeWithText("이동 안내 펼치기").assertIsDisplayed()
        compose.onNodeWithText("취소").performClick()
    }

    @Test fun monthMoveFooterStaysVisibleDuringExpansionAndCollapse() {
        monthDragLayout(expanded = false, stopAtMinimal = true)
        val fixedCancel = compose.onNodeWithText("취소").bounds(preferClickable = true)
        val fixedConfirm = compose.onNodeWithText("이동하기").bounds(preferClickable = true)
        fun checkFooterDuring(label: String) {
            compose.onNodeWithText(label).performClick(wait = false)
            repeat(16) {
                check(compose.hasVisibleText("이동하기") && compose.hasVisibleText("취소")) {
                    "Move actions disappeared during panel resizing"
                }
                check(compose.onNodeWithText("취소").bounds(preferClickable = true) == fixedCancel) { "Cancel moved during resizing" }
                check(compose.onNodeWithText("이동하기").bounds(preferClickable = true) == fixedConfirm) { "Confirm moved during resizing" }
                SystemClock.sleep(12)
            }
            SystemClock.sleep(150)
        }
        checkFooterDuring("이동 안내 펼치기")
        capture("95-panel-resized-with-visible-actions")
        checkFooterDuring("상세 일정 접기")
        compose.onNodeWithText("취소").performClick()
    }

    @Test fun monthMovePreviewCanExpandAgainForMoreListSpace() {
        monthDragLayout(expanded = false)
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        SystemClock.sleep(300)
        val normal = compose.onNodeWithText("상세 일정 접기").bounds().top
        fun swipe(up: Boolean, label: String = "상세 일정 접기") {
            val rect = compose.onNodeWithText(label).bounds()
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            val down = SystemClock.uptimeMillis()
            fun send(action: Int, y: Float) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, rect.exactCenterX(), y, 0)
                check(automation.injectInputEvent(event, true)); event.recycle()
            }
            val dy = if (up) -150f else 150f
            send(MotionEvent.ACTION_DOWN, rect.exactCenterY())
            repeat(10) { n -> send(MotionEvent.ACTION_MOVE, rect.exactCenterY() + dy * (n + 1) / 10); SystemClock.sleep(20) }
            send(MotionEvent.ACTION_UP, rect.exactCenterY() + dy)
            SystemClock.sleep(450)
        }
        swipe(true)
        val tall = compose.onNodeWithText("상세 일정 접기").bounds().top
        check(normal - tall > 250) { "The second upward swipe did not increase the list area" }
        compose.onNodeWithText("변경 전").assertIsDisplayed()
        compose.onNodeWithText("변경 후").assertIsDisplayed()
        compose.onNodeWithText("취소").assertIsDisplayed()
        capture("76-month-move-preview-tall")
        swipe(false)
        check(kotlin.math.abs(compose.onNodeWithText("상세 일정 접기").bounds().top - normal) <= 3)
        swipe(false)
        compose.onNodeWithText("이동 안내 펼치기").assertIsDisplayed()
        swipe(true, "이동 안내 펼치기")
        check(kotlin.math.abs(compose.onNodeWithText("상세 일정 접기").bounds().top - normal) <= 3)
        compose.onNodeWithText("취소").performClick()
    }

    @Test fun monthExpandedPreviewHeightsMatch() {
        val fromOpenAgenda = monthDragLayout(expanded = true)
        compose.close()
        val fromClosedAgenda = monthDragLayout(expanded = false)
        check(kotlin.math.abs(fromOpenAgenda - fromClosedAgenda) <= 1) { "Expanded month preview heights differ" }
    }

    @Test fun weekMoveHidesFooterGuidanceAndKeepsActionsAtBottom() = timedMoveFooter(CalendarView.Week)
    @Test fun dayMoveHidesFooterGuidanceAndKeepsActionsAtBottom() = timedMoveFooter(CalendarView.Day)

    private fun timedMoveFooter(view: CalendarView) {
        val date = today.plusDays(2)
        val calendar = state().apply { pendingMove = CalendarMoveRequest(1, "study-1", date.atTime(19, 0)) }
        compose.setContent { LicensePlannerTheme { Calendar(calendar) } }
        compose.onNodeWithText("적용하기").assertIsDisplayed()
        compose.runOnIdle { calendar.show(view, date) }
        SystemClock.sleep(400)
        val cancel = compose.onNodeWithText("취소").bounds(preferClickable = true)
        val apply = compose.onNodeWithText("적용하기").bounds(preferClickable = true)
        check(!compose.hasVisibleText("학습 길이와 결과는 유지됩니다. 확인할 때 이동해요."))
        compose.onNodeWithText("변경 전").assertIsDisplayed()
        compose.onNodeWithText("변경 후").assertIsDisplayed()
        val handleHeight = compose.onNodeWithText("상세 일정 접기").bounds().height()
        val dateLabels = compose.visibleTextCount(calendarLongDate(date))
        compose.onNodeWithText("상세 일정 접기").performClick()
        SystemClock.sleep(400)
        check(!compose.hasVisibleText("변경 전") && !compose.hasVisibleText("변경 후"))
        check(compose.visibleTextCount(calendarLongDate(date)) == dateLabels - 1)
        check(compose.onNodeWithText("이동 안내 펼치기").bounds().height() == handleHeight)
        check(compose.onNodeWithText("취소").bounds(preferClickable = true) == cancel)
        check(compose.onNodeWithText("적용하기").bounds(preferClickable = true) == apply)
        capture(if (view == CalendarView.Week) "100-week-move-minimal-handle" else "101-day-move-minimal-handle")
        compose.onNodeWithText("이동 안내 펼치기").performClick()
        SystemClock.sleep(400)
        check(compose.onNodeWithText("취소").bounds(preferClickable = true) == cancel)
        check(compose.onNodeWithText("적용하기").bounds(preferClickable = true) == apply)
        capture(if (view == CalendarView.Week) "98-week-move-no-footer-guidance" else "99-day-move-no-footer-guidance")
        compose.onNodeWithText("취소").performClick()
    }

    @Test fun weekMoveShowsPreferredTimes() = preferredTimes(CalendarView.Week)
    @Test fun dayMoveShowsPreferredTimes() = preferredTimes(CalendarView.Day)

    @Test fun weekOverlapPreviewSharesWidths() = overlapPreviewWidths(CalendarView.Week)
    @Test fun dayOverlapPreviewSharesWidths() = overlapPreviewWidths(CalendarView.Day)

    @Test fun weekTitlesUseMoreThanTwoLinesWithoutGrowingTheTimeSlot() { tallChipTitle(CalendarView.Week) }
    @Test fun dayTitlesUseMoreThanTwoLinesWithoutGrowingTheTimeSlot() { tallChipTitle(CalendarView.Day) }

    private fun tallChipTitle(view: CalendarView) {
        val date = today.plusDays(3)
        val title = "데이터베이스 관계형 모델과 정규화 원리 및 SQL 활용을 학습하고 기출 문제 풀이와 오답 분석으로 핵심 개념을 복습합니다."
        val entry = CalendarEntry(1, "long-title", title, date.atTime(18, 0), date.atTime(20, 0))
        val scroll = androidx.compose.foundation.ScrollState(0)
        compose.setContent { LicensePlannerTheme {
            TimedCalendar(view.range(date), today, listOf(entry), emptySet(), scroll, Modifier.fillMaxSize(),
                onDay = {}, onEntry = {}, periodEnd = today.plusMonths(1))
        } }
        val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        compose.runOnIdle { scroll.dispatchRawDelta(17 * 60 * density) }
        val text = compose.onNodeWithText(title).bounds()
        val chip = compose.onNodeWithText(entry.accessibilityLabel()).bounds()
        val lineHeight = if (view == CalendarView.Day) 18.9f else 13.5f
        check(text.height() > 2 * lineHeight * density + 1) { "Still limited to two lines: $text" }
        check(text.top >= chip.top && text.bottom <= chip.bottom) { "Title clipped vertically: $text / $chip" }
        check(kotlin.math.abs(chip.height() - 120 * density) <= 2) { "Time slot height changed: $chip" }
        capture(if (view == CalendarView.Week) "week-title-wraps-to-slot-height" else "day-title-wraps-to-slot-height")
    }

    @Test fun weekTitlesRemainInShortSlotsAndDoNotShowTimes() { timedChipTitles(CalendarView.Week) }
    @Test fun dayTitlesRemainInShortSlotsAndDoNotShowTimes() { timedChipTitles(CalendarView.Day) }

    private fun timedChipTitles(view: CalendarView) {
        val date = today.plusDays(3)
        val shortTitle = "공간이 부족한 짧은 학습 일정"
        val tallTitle = "충분한 높이의 학습 일정"
        val short = CalendarEntry(1, "short", shortTitle, date.atTime(18, 0), date.atTime(18, 15))
        val tall = CalendarEntry(1, "tall", tallTitle, date.atTime(19, 0), date.atTime(20, 0))
        val scroll = androidx.compose.foundation.ScrollState(0)
        compose.setContent { LicensePlannerTheme {
            TimedCalendar(view.range(date), today, listOf(short, tall), emptySet(), scroll,
                androidx.compose.ui.Modifier.fillMaxSize(),
                onDay = {}, onEntry = {}, periodEnd = today.plusMonths(1))
        } }
        val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        compose.runOnIdle { scroll.dispatchRawDelta(17 * 60 * density) }
        check(compose.hasVisibleText(shortTitle))
        check(compose.hasVisibleText(tallTitle))
        check(!compose.hasVisibleText("18:00–18:15") && !compose.hasVisibleText("19:00–20:00"))
        compose.onNodeWithText(short.accessibilityLabel()).assertIsDisplayed()
        val shortBounds = compose.onNodeWithText(short.accessibilityLabel()).bounds()
        check(kotlin.math.abs(shortBounds.height() - 15 * density) <= 2) {
            "Short time slot height changed: $shortBounds"
        }
        capture(if (view == CalendarView.Week) "36-week-chip-titles" else "37-day-chip-titles")
    }

    private fun pinch(first: Pair<Float, Float>, second: Pair<Float, Float>,
                      firstEnd: Pair<Float, Float>, secondEnd: Pair<Float, Float>, settleMs: Long = 700) {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, positions: List<Pair<Float, Float>>) {
            val properties = positions.indices.map { index -> MotionEvent.PointerProperties().apply {
                id = index; toolType = MotionEvent.TOOL_TYPE_FINGER
            } }.toTypedArray()
            val coords = positions.map { point -> MotionEvent.PointerCoords().apply {
                x = point.first; y = point.second; pressure = 1f; size = 1f
            } }.toTypedArray()
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, positions.size, properties, coords,
                0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0)
            check(automation.injectInputEvent(event, true))
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, listOf(first))
        send(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), listOf(first, second))
        repeat(10) { index ->
            val f = (index + 1) / 10f
            fun at(a: Pair<Float, Float>, b: Pair<Float, Float>) = a.first + (b.first - a.first) * f to a.second + (b.second - a.second) * f
            send(MotionEvent.ACTION_MOVE, listOf(at(first, firstEnd), at(second, secondEnd)))
            SystemClock.sleep(30)
        }
        send(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), listOf(firstEnd, secondEnd))
        send(MotionEvent.ACTION_UP, listOf(firstEnd))
        SystemClock.sleep(settleMs)
    }

    @Test fun weekPinchZoomAndDragCoordinates() { timePinch(CalendarView.Week) }
    @Test fun dayPinchZoom() { timePinch(CalendarView.Day) }

    private fun timePinch(view: CalendarView) {
        val date = today.plusDays(3)
        val state = state().apply { show(view, date) }
        compose.setContent { LicensePlannerTheme { Calendar(state) } }
        val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        compose.runOnIdle {
            (if (view == CalendarView.Week) state.weekScroll else state.dayScroll).dispatchRawDelta(17 * 60 * density)
        }
        val entry = calendarEntries(listOf(plan)).first { it.id == "study-3" }
        val before = compose.onNodeWithText(entry.accessibilityLabel()).bounds()
        pinch(600f to 900f, 660f to 1200f, 600f to 750f, 660f to 1350f)
        check(state.timeScale > 1.6f && state.view == view && state.anchor == date)
        val after = compose.onNodeWithText(entry.accessibilityLabel()).bounds()
        check(after.height() > before.height() * 1.6f)
        capture(if (view == CalendarView.Week) "29-week-pinch-zoom" else "30-day-pinch-zoom")
        if (view == CalendarView.Week) {
            // A taller floating-control viewport clamps the initial scroll earlier. Keep this
            // coordinate test away from the edge auto-scroll zone after the zoom settles.
            compose.runOnIdle { state.weekScroll.dispatchRawDelta(120 * density * state.timeScale) }
            val dragBounds = compose.onNodeWithText(entry.accessibilityLabel()).bounds()
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            val down = SystemClock.uptimeMillis()
            fun send(action: Int, y: Float) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, dragBounds.exactCenterX(), y, 0)
                check(automation.injectInputEvent(event, true)); event.recycle()
            }
            send(MotionEvent.ACTION_DOWN, dragBounds.exactCenterY())
            SystemClock.sleep(650)
            val targetY = dragBounds.exactCenterY() + 30 * density * state.timeScale
            send(MotionEvent.ACTION_MOVE, targetY)
            SystemClock.sleep(150)
            send(MotionEvent.ACTION_UP, targetY)
            val moved = entry.copy(start = date.atTime(19, 30), end = date.atTime(20, 30))
            compose.onNodeWithText(moved.accessibilityLabel() + ", 이동 예정").assertIsDisplayed()
            compose.onNodeWithText("취소").performClick()
        }
        pinch(600f to 900f, 660f to 1200f, 600f to 975f, 660f to 1125f)
        check(kotlin.math.abs(state.timeScale - 1f) < .1f)
    }

    @Test fun horizontalWeekPinchOpensFocusedDay() {
        val date = today.plusDays(3)
        val state = state().apply { show(CalendarView.Week, date) }
        compose.setContent { LicensePlannerTheme { Calendar(state) } }
        val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        compose.runOnIdle { state.weekScroll.dispatchRawDelta(17 * 60 * density) }
        val position = state.weekScroll.value
        pinch(300f to 1000f, 500f to 1000f, 150f to 1000f, 650f to 1000f)
        check(state.view == CalendarView.Day && state.anchor == date)
        check(kotlin.math.abs(state.dayScroll.value - position) <= 2)
        check(state.timeScale == 1f)
        capture("31-week-horizontal-pinch-to-day")
    }

    @Test fun horizontalDayPinchReturnsToWeekAtSameDateAndTime() {
        val date = today.plusDays(3)
        val state = state().apply { timeScale = 1.5f; show(CalendarView.Day, date) }
        compose.setContent { LicensePlannerTheme { Calendar(state) } }
        val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        compose.runOnIdle { state.dayScroll.dispatchRawDelta(17 * 60 * density * state.timeScale) }
        val position = state.dayScroll.value
        pinch(300f to 1000f, 800f to 1000f, 450f to 1000f, 650f to 1000f)
        check(state.view == CalendarView.Week && state.anchor == date && state.selectedDate == date)
        check(kotlin.math.abs(state.weekScroll.value - position) <= 2)
        check(state.timeScale == 1.5f)
        capture("32-day-horizontal-pinch-to-week")
        pinch(300f to 1000f, 500f to 1000f, 150f to 1000f, 650f to 1000f)
        check(state.view == CalendarView.Day && state.anchor == date)
        check(kotlin.math.abs(state.dayScroll.value - position) <= 2)
        pinch(300f to 1000f, 800f to 1000f, 320f to 1000f, 780f to 1000f)
        check(state.view == CalendarView.Day && state.timeScale == 1.5f)
    }

    @Test fun weekDayZoomAnimatesColumnWithoutChangingTime() {
        val date = today.plusDays(3)
        val state = state().apply { timeScale = 1.25f; show(CalendarView.Week, date.plusDays(2)) }
        compose.setContent { LicensePlannerTheme { Calendar(state) } }
        val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        compose.runOnIdle { state.weekScroll.dispatchRawDelta(14 * 60 * density * state.timeScale) }
        val position = state.weekScroll.value
        val entry = calendarEntries(listOf(plan)).first { it.id == "study-3" }
        val before = compose.onNodeWithText(entry.accessibilityLabel()).bounds()
        pinch(300f to 1000f, 500f to 1000f, 150f to 1000f, 650f to 1000f, settleMs = 100)
        check(state.view == CalendarView.Week)
        // Accessibility queries wait for window-idle and miss the intermediate animation frame.
        capture("33-week-to-day-mid-animation", settle = false)
        SystemClock.sleep(500)
        check(state.view == CalendarView.Day && state.anchor == date)
        check(kotlin.math.abs(state.dayScroll.value - position) <= 2 && state.timeScale == 1.25f)
        val day = compose.onNodeWithText(entry.accessibilityLabel()).bounds()
        check(day.width() > before.width() * 5)
        check(kotlin.math.abs(day.top - before.top) <= 2)
        pinch(300f to 1000f, 800f to 1000f, 450f to 1000f, 650f to 1000f, settleMs = 100)
        check(state.view == CalendarView.Day)
        capture("34-day-to-week-mid-animation", settle = false)
        SystemClock.sleep(500)
        check(state.view == CalendarView.Week && state.anchor == date)
        check(kotlin.math.abs(state.weekScroll.value - position) <= 2 && state.timeScale == 1.25f)
        val restored = compose.onNodeWithText(entry.accessibilityLabel()).bounds()
        check(kotlin.math.abs(restored.width() - before.width()) <= 2)
        check(kotlin.math.abs(restored.top - before.top) <= 2)
    }

    private fun overlapPreviewWidths(view: CalendarView) {
        val date = today.plusDays(3)
        val state = state().apply { show(view, date) }
        compose.setContent { LicensePlannerTheme { Calendar(state) } }
        val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        fun scrollToEvening() = compose.runOnIdle {
            val scroll = if (view == CalendarView.Week) state.weekScroll else state.dayScroll
            scroll.dispatchRawDelta(17 * 60 * density - scroll.value)
        }
        scrollToEvening()
        val other = calendarEntries(listOf(plan)).first { it.id == "study-3" }
        val originalWidth = compose.onNodeWithText(other.accessibilityLabel()).bounds().width()
        compose.runOnIdle { state.pendingMove = CalendarMoveRequest(1, "study-1", date.atTime(19, 0)) }
        compose.onNodeWithText("적용하기").assertIsDisplayed()
        compose.runOnIdle { state.show(view, date) }
        scrollToEvening()
        SystemClock.sleep(450)
        val existingBounds = compose.onNodeWithText(other.accessibilityLabel() + ", 이동 예정 일정과 시간 겹침").bounds()
        val moved = calendarEntries(listOf(plan)).first { it.id == "study-1" }.copy(start = date.atTime(19, 0), end = date.atTime(20, 0))
        val previewBounds = compose.onNodeWithText(moved.accessibilityLabel() + ", 이동 예정, 다른 일정과 시간 겹침").bounds()
        capture(if (view == CalendarView.Week) "27-week-overlap-preview" else "28-day-overlap-preview")
        check(existingBounds.width() < originalWidth * .6f) { "Existing entry did not shrink" }
        check(kotlin.math.abs(previewBounds.width() - (originalWidth / 2f - density)) <= 3) { "Preview did not receive half of the date column" }
        // Accessibility clips adjacent touch regions in a narrow week column, so its exposed
        // existing-entry bounds can be smaller than the actual drawn chip (verified in captures).
        if (view == CalendarView.Day) {
            check(kotlin.math.abs(existingBounds.width() - previewBounds.width()) <= 2) { "Preview and existing widths differ" }
        } else check(existingBounds.width() <= previewBounds.width() + 2)
        check(existingBounds.right <= previewBounds.left + 2 || previewBounds.right <= existingBounds.left + 2) { "Entry lanes overlap" }
        compose.onNodeWithText("취소").performClick()
        SystemClock.sleep(400)
        check(compose.onNodeWithText(other.accessibilityLabel()).bounds().width() >= originalWidth - 2)
    }

    private fun preferredTimes(view: CalendarView) {
        val date = today.plusDays(2)
        val state = state().apply { pendingMove = CalendarMoveRequest(1, "study-1", date.atTime(19, 0)) }
        compose.setContent { LicensePlannerTheme { Calendar(state) } }
        compose.onNodeWithText("적용하기").assertIsDisplayed()
        compose.runOnIdle { state.show(view, date) }
        val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        compose.runOnIdle {
            val scroll = if (view == CalendarView.Week) state.weekScroll else state.dayScroll
            scroll.dispatchRawDelta(17 * 60 * density - scroll.value)
        }
        SystemClock.sleep(300)
        check(compose.hasPreferredTimeBackground())
        capture(if (view == CalendarView.Week) "25-week-move-preferred-times" else "26-day-move-preferred-times")
        compose.onNodeWithText("취소").performClick()
        SystemClock.sleep(350)
        check(!compose.hasPreferredTimeBackground())
    }

    private fun monthDragLayout(expanded: Boolean, samePlanOverlap: Boolean = false, stopAtMinimal: Boolean = false): Int {
        val state = state().apply {
            show(CalendarView.Month, today.plusDays(1))
            expandAgenda(expanded)
        }
        val shown = if (samePlanOverlap) listOf(plan.copy(current = plan.current.copy(schedules = plan.current.schedules +
            ScheduleRow("occupied", "2026/12/07/18/00", "2026/12/07/19/00", "이미 배정된 같은 계획 학습")))) else listOf(plan)
        compose.setContent { LicensePlannerTheme { Calendar(state, shownPlans = shown) } }
        SystemClock.sleep(450)
        capture(if (expanded) "17-month-agenda-before-drag" else "20-month-collapsed-before-drag")
        val entry = calendarEntries(listOf(plan)).first { it.id == "study-1" }
        val bounds = compose.onNodeWithText(entry.accessibilityLabel()).bounds()
        val otherEntry = calendarEntries(listOf(plan)).first { it.id == "study-3" }
        val otherBefore = compose.onNodeWithText(otherEntry.accessibilityLabel()).bounds()
        val dateBefore = compose.onNodeWithText("8").bounds()
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val down = SystemClock.uptimeMillis()
        fun inject(action: Int, x: Float, y: Float) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
            check(automation.injectInputEvent(event, true))
            event.recycle()
        }
        inject(MotionEvent.ACTION_DOWN, bounds.exactCenterX(), bounds.exactCenterY())
        SystemClock.sleep(650)
        inject(MotionEvent.ACTION_MOVE, bounds.exactCenterX() + 145f, bounds.exactCenterY())
        SystemClock.sleep(450)
        lateinit var otherDuring: android.graphics.Rect
        lateinit var dateDuring: android.graphics.Rect
        try {
            compose.onNodeWithText(if (samePlanOverlap) "같은 시간에 다른 일정이 있어요." else MONTH_MOVE_DRAG_GUIDANCE).assertIsDisplayed()
            if (expanded && samePlanOverlap) compose.onNodeWithText("같은 시간에 다른 일정이 있어요.").assertIsDisplayed()
            capture(if (expanded) "18-month-agenda-during-drag" else "21-month-collapsed-during-drag", settle = false)
            otherDuring = compose.onNodeWithText(otherEntry.accessibilityLabel()).bounds()
            dateDuring = compose.onNodeWithText("8").bounds()
            check(kotlin.math.abs(otherBefore.height() - otherDuring.height()) <= 1) { "Month bars changed thickness" }
            check(kotlin.math.abs(dateBefore.top - dateDuring.top) <= 2) { "Month grid changed height" }
            check(!compose.hasVisibleText("이동하기") && !compose.hasVisibleText("취소"))
            if (expanded) {
                compose.onNodeWithText("상세 일정 접기").assertIsDisplayed()
                check(!compose.hasVisibleLabel("이동 안내 펼치기"))
            } else compose.onNodeWithText("이동 안내 펼치기").assertIsDisplayed()
        } finally {
            inject(MotionEvent.ACTION_UP, bounds.exactCenterX() + 145f, bounds.exactCenterY())
        }
        SystemClock.sleep(400)
        if (expanded) {
            check(!compose.hasVisibleText(MONTH_MOVE_DROP_GUIDANCE))
            if (samePlanOverlap) compose.onNodeWithText("같은 시간에 다른 일정이 있어요.").assertIsDisplayed()
            check(!compose.hasVisibleText("함수와 데이터 관리 · 12월 6일에서 이동 예정"))
        }
        else {
            compose.onNodeWithText("이동 안내 펼치기").assertIsDisplayed()
            check(!compose.hasVisibleText((if (samePlanOverlap) "같은 시간에 다른 일정이 있어요. " else "") + MONTH_MOVE_DROP_GUIDANCE))
        }
        check(kotlin.math.abs(compose.onNodeWithText("8").bounds().top - dateDuring.top) <= 2) { "Month grid resized on drop" }
        check(kotlin.math.abs(compose.onNodeWithText(otherEntry.accessibilityLabel()).bounds().height() - otherDuring.height()) <= 1) { "Event changed thickness on drop" }
        capture(if (expanded) "19-month-agenda-after-drop" else "22-month-collapsed-after-drop")
        compose.onNodeWithText("이동하기").assertIsDisplayed()
        compose.onNodeWithText("취소").assertIsDisplayed()
        if (!expanded) {
            if (stopAtMinimal) return compose.onNodeWithText("이동 안내 펼치기").bounds().top
            compose.onNodeWithText("이동 안내 펼치기").performClick()
            SystemClock.sleep(400)
        } else check(!compose.hasVisibleLabel("이동 안내 펼치기"))
        val expandedTop = compose.onNodeWithText("상세 일정 접기").bounds().top
        capture(if (expanded) "23-month-expanded-from-open" else "24-month-expanded-from-closed")
        compose.onNodeWithText("이동하기").performClick()
        compose.onNodeWithText("일 보기에서 조정할까요?").assertIsDisplayed()
        return expandedTop
    }
}
