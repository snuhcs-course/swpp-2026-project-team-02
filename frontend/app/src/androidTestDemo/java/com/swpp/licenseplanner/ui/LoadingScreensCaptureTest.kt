package com.swpp.licenseplanner.ui

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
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
            fun bounds(preferClickable: Boolean = false) = android.graphics.Rect().also { find(preferClickable = preferClickable).getBoundsInScreen(it) }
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
    private val today = LocalDate.of(2026, 12, 5)
    private val request = StudyPlanRequest(CERTIFICATION_ID, "2026/12/05/00/00", "2026/12/31/00/00", "beginner",
        AssessmentResults(CERTIFICATION_ID, emptyList()), 7,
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
            compose.scrollToText("미확인·앞으로의 일정 색상 변경")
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
            compose.onNodeWithText("뒤로").performClick()
            SystemClock.sleep(350)
            capture("65-calendar-custom-schedule-colors")
            compose.runOnIdle { settings = true }
            compose.scrollToText("기본값으로")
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
        val close = compose.onNodeWithText("계획 목록 닫기").bounds()
        capture("61-drawer-settings-gear")
        check(settings.right <= close.left + 2 && kotlin.math.abs(settings.centerY() - close.centerY()) <= 2) { "Settings $settings; close $close" }
        compose.onNodeWithText("설정").performClick()
        compose.onNodeWithText("캘린더 권한 설정").assertIsDisplayed()
        capture("62-calendar-settings")
        compose.onNodeWithText("캘린더 동기화").performClick()
        check(refreshes == 1)
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        SystemClock.sleep(800)
        compose.onNodeWithText("계획 목록 닫기").assertIsDisplayed()
        compose.onNodeWithText("설정").performClick()
        compose.onNodeWithText("캘린더 권한 설정").assertIsDisplayed()
        compose.onNodeWithText("뒤로").performClick()
        SystemClock.sleep(800)
        compose.onNodeWithText("계획 목록 닫기").assertIsDisplayed()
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
            val down = SystemClock.uptimeMillis()
            for ((action, y) in listOf(MotionEvent.ACTION_DOWN to startY, MotionEvent.ACTION_MOVE to endY, MotionEvent.ACTION_UP to endY)) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 300f, y, 0)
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
        compose.onNodeWithText("12월 14일 – 12월 20일").assertIsDisplayed()
        compose.onNodeWithText("설정").performClick()
        compose.onNodeWithText("공부 시간 추가 설정").assertIsDisplayed()
    }

    @Composable
    private fun Calendar(state: CalendarHomeState, storage: PlanStorage = PlanStorage.Ready,
                         exam: CalendarExamPreview? = null, newPlan: CalendarNewPlanPreview? = null,
                         adjustment: AdjustmentSelection = AdjustmentSelection(), reload: Boolean = false, onSettings: () -> Unit = {},
                         shownPlans: List<SessionPlan>? = null, batch: ConflictBatchState? = null,
                         onBatchStart: (List<Pair<Int, String>>) -> Boolean = { false },
                         onBatchConfirm: () -> Unit = {}, onBatchClose: () -> Unit = {},
                         onBatchStage: (Int, String, java.time.LocalDateTime) -> Boolean = { _, _, _ -> false }, notices: Map<Int, PlanConflictNotice> = emptyMap()) {
        val shown = if (reload) plan.copy(isDemo = false, scheduleCsvFile = "capture-review.csv", recovery = PlanRecovery.ReloadRequired) else plan
        HomeScreen(state, { today }, shownPlans ?: listOf(shown), shownPlans ?: listOf(shown), storage, false, {}, {}, {}, {},
            onRetryLoad = {}, onRetrySave = {}, onSettings = onSettings, notices = notices, currentMinute = { today.atTime(12, 0) },
            phoneDisplay = CalendarDisplay.Ready(com.swpp.licenseplanner.data.CalendarReadWindow(today.minusMonths(1), today.plusMonths(2)), emptyList()),
            onReloadPlan = {}, adjustment = adjustment, onMoveSubmit = { _, _, _ -> true },
            onTimeEditsApply = { _, _, _ -> CompletableDeferred<CalendarTimeApplyResult>().await() },
            examPreview = exam, newPlan = newPlan, conflictBatch = batch,
            onBatchStart = onBatchStart, onBatchConfirm = onBatchConfirm, onBatchClose = onBatchClose, onBatchStage = onBatchStage,
            onQuickReport = { true }, canReport = { _, _ -> true })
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

    @Test fun planLoadFeedbackLifecycle() {
        val state = state()
        var storage by mutableStateOf(PlanStorage.Ready)
        compose.setContent { LicensePlannerTheme { Calendar(state, storage) } }
        check(!compose.hasVisibleLabel("저장된 계획 불러오기 완료"))
        compose.runOnIdle { storage = PlanStorage.Loading }
        SystemClock.sleep(350)
        check(compose.hasVisibleText(LOADING_SAVED_PLANS))
        val loadingLeft = compose.onNodeWithText(LOADING_SAVED_PLANS).bounds().left
        val plusBounds = compose.onNodeWithText("빠른 메뉴 열기").bounds(preferClickable = true)
        capture("12-load-bar-collapsed")
        compose.onNodeWithText("빠른 메뉴 열기").performClick()
        SystemClock.sleep(400)
        check(!compose.hasVisibleText(LOADING_SAVED_PLANS))
        check(compose.hasVisibleLabel(LOADING_SAVED_PLANS))
        check(compose.onNodeWithText(LOADING_SAVED_PLANS).bounds().left == loadingLeft)
        check(compose.onNodeWithText("빠른 메뉴 닫기").bounds(preferClickable = true) == plusBounds)
        capture("13-load-bar-expanded")
        compose.runNow { storage = PlanStorage.Ready }
        SystemClock.sleep(350)
        check(compose.onNodeWithText("저장된 계획 불러오기 완료").bounds().left == loadingLeft)
        capture("14-load-bar-complete", settle = false)
        SystemClock.sleep(1_900)
        capture("15-load-bar-hidden", settle = false)
        check(!compose.hasVisibleLabel("저장된 계획 불러오기 완료"))
        check(!compose.hasVisibleLabel(LOADING_SAVED_PLANS))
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
        compose.onNodeWithText("일부").performClick()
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

    @Test fun weekTitlesHideWhenTooShortAndDoNotShowTimes() { timedChipTitles(CalendarView.Week) }
    @Test fun dayTitlesHideWhenTooShortAndDoNotShowTimes() { timedChipTitles(CalendarView.Day) }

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
        check(!compose.hasVisibleText(shortTitle))
        check(compose.hasVisibleText(tallTitle))
        check(!compose.hasVisibleText("18:00–18:15") && !compose.hasVisibleText("19:00–20:00"))
        compose.onNodeWithText(short.accessibilityLabel()).assertIsDisplayed()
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
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            val down = SystemClock.uptimeMillis()
            fun send(action: Int, y: Float) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, after.exactCenterX(), y, 0)
                check(automation.injectInputEvent(event, true)); event.recycle()
            }
            send(MotionEvent.ACTION_DOWN, after.exactCenterY())
            SystemClock.sleep(650)
            val targetY = after.exactCenterY() + 30 * density * state.timeScale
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
