package com.swpp.licenseplanner.ui.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerId
import com.swpp.licenseplanner.data.ApiError
import com.swpp.licenseplanner.data.model.AssessmentResults
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.domain.Certifications
import com.swpp.licenseplanner.domain.ManualMoveRejection
import com.swpp.licenseplanner.domain.PlanRecovery
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.StudyCheckIn
import com.swpp.licenseplanner.domain.StudyCheckInStatus
import com.swpp.licenseplanner.ui.AdjustmentSelection
import com.swpp.licenseplanner.ui.AdjustmentState
import com.swpp.licenseplanner.ui.ManualDraft
import com.swpp.licenseplanner.ui.SessionMove
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarMoveTest {
    private val request = StudyPlanRequest(
        Certifications.all.first().id, "2026/11/20/00/00", "2026/12/05/00/00", "beginner",
        AssessmentResults(Certifications.all.first().id, emptyList()), 1, emptyMap(),
    )
    private val rows = listOf(
        ScheduleRow("study-1", "2026/11/27/18/00", "2026/11/27/19/00", "함수"),
        ScheduleRow("study-2", "2026/11/28/18/00", "2026/11/28/19/30", "차트"),
        ScheduleRow("external-1", "2026/11/29/10/00", "2026/11/29/11/00", ""),
    )
    private val plan = SessionPlan(1, request, false, StudyPlanResponse(rows, scheduleCsvFile = "plan.csv"), "plan.csv")
    private val now = LocalDateTime.of(2026, 11, 26, 9, 0)
    private val entries = calendarEntries(listOf(plan))
    private val study1 = entries.single { it.id == "study-1" }

    private fun draft(start: LocalDateTime, timed: Boolean = true) = CalendarMoveDraft(study1, start, timed)

    @Test fun dateOnlyMoveKeepsTheOriginalTimeAndDurationOnTheChosenDate() {
        val original = draft(LocalDateTime.of(2026, 12, 1, 21, 30)).copy(origin = CalendarMoveOrigin.Detail, auto = true)
        val dateOnly = dateOnlyCalendarMove(original)
        assertEquals(LocalDateTime.of(2026, 12, 1, 18, 0), dateOnly.start)
        assertEquals(LocalDateTime.of(2026, 12, 1, 19, 0), dateOnly.end)
        assertEquals(original.duration, dateOnly.duration)
        assertEquals(CalendarMoveOrigin.Calendar, dateOnly.origin)
        assertFalse(dateOnly.timed)
        assertFalse(dateOnly.auto)
        assertTrue(dateOnlyCalendarMove(draft(study1.start.plusHours(2))).unchanged)
    }

    @Test fun monthTimeReviewIncludesSamePlanConflictsEvenWithoutVisibleEntries() {
        val owner = plan.copy(original = request.copy(weeklyAvailability = mapOf(
            "saturday" to listOf(com.swpp.licenseplanner.data.model.TimeWindow("18:00", "21:00")))))
        val proposal = draft(LocalDateTime.of(2026, 11, 28, 18, 0), timed = false)
        assertEquals(CalendarMoveTimeReview(overlap = true, outside = false), calendarMoveTimeReview(proposal, owner, emptyList()))
    }

    @Test fun monthTimeReviewDistinguishesOutsideWindowsAndCombinedProblems() {
        val owner = plan.copy(original = request.copy(weeklyAvailability = mapOf(
            "saturday" to listOf(com.swpp.licenseplanner.data.model.TimeWindow("09:00", "10:00")))))
        assertEquals(CalendarMoveTimeReview(overlap = true, outside = true),
            calendarMoveTimeReview(draft(LocalDateTime.of(2026, 11, 28, 18, 0), false), owner, emptyList()))
        assertEquals(CalendarMoveTimeReview(overlap = false, outside = true),
            calendarMoveTimeReview(draft(LocalDateTime.of(2026, 11, 29, 16, 0), false), owner, emptyList()))
    }

    @Test fun monthTimeReviewAlwaysOffersDayEditingIncludingClearMoves() {
        val owner = plan.copy(original = request.copy(weeklyAvailability = mapOf(
            "sunday" to listOf(com.swpp.licenseplanner.data.model.TimeWindow("18:00", "21:00")))))
        val proposal = draft(LocalDateTime.of(2026, 11, 29, 18, 0), false)
        val other = study1.copy(planOrdinal = 2, start = proposal.start, end = proposal.end)
        assertEquals(CalendarMoveTimeReview(true, false), calendarMoveTimeReview(proposal, owner, listOf(other)))
        assertEquals(CalendarMoveTimeReview(true, false), calendarMoveTimeReview(proposal, owner, listOf(other.copy(planOrdinal = null))))
        assertEquals(CalendarMoveTimeReview(false, false), calendarMoveTimeReview(proposal, owner,
            listOf(other.copy(start = proposal.end, end = proposal.end.plusHours(1)))))
        val clear = calendarMoveTimeReview(proposal, owner, emptyList())
        assertEquals(CalendarMoveTimeReview(false, false), clear)
        assertTrue(clear.message.contains("일 보기"))
        assertFalse(clear.message.startsWith("\n"))
    }

    @Test fun onlyUpcomingStudyOfAnAdjustablePlanCanBePickedUp() {
        assertTrue(canStartCalendarMove(study1, plan, now))
        assertFalse(canStartCalendarMove(study1, plan, study1.start)) // already started
        assertFalse(canStartCalendarMove(study1, plan.copy(recovery = PlanRecovery.ReloadRequired), now))
        assertFalse(canStartCalendarMove(study1, plan.copy(scheduleCsvFile = null), now)) // live plan without identity
        assertFalse(canStartCalendarMove(study1, null, now))
        val phone = CalendarEntry(null, "phone", "약속", study1.start, study1.end)
        assertFalse(canStartCalendarMove(phone, plan, now))
        assertFalse(canStartCalendarMove(study1.copy(planOrdinal = 2), plan, now))
    }

    private fun reported(status: StudyCheckInStatus, percent: Int, id: String = "study-1") =
        plan.copy(checkIns = mapOf(id to StudyCheckIn(status, percent)))

    private val reports = listOf(
        StudyCheckInStatus.Done to 100, StudyCheckInStatus.Partly to 40, StudyCheckInStatus.Missed to 0,
    )

    @Test fun pickupFollowsTheReportAndTheStart() {
        val started = study1.start.plusMinutes(5)
        // Not started: picked up with or without a report.
        assertTrue(canStartCalendarMove(study1, plan, now))
        reports.forEach { (status, percent) -> assertTrue(canStartCalendarMove(study1, reported(status, percent), now)) }
        // Started and unreported: no. Started and reported before or after the start: yes.
        assertFalse(canStartCalendarMove(study1, plan, started))
        reports.forEach { (status, percent) -> assertTrue(canStartCalendarMove(study1, reported(status, percent), started)) }
        // A reported row moved into the past can be picked up again.
        val moved = reported(StudyCheckInStatus.Partly, 40)
        val earlier = LocalDateTime.of(2026, 11, 27, 8, 0)
        val movedEntry = study1.copy(start = earlier, end = earlier.plusHours(1))
        assertTrue(canStartCalendarMove(movedEntry, moved, LocalDateTime.of(2026, 11, 27, 15, 0)))
        assertFalse(canStartCalendarMove(movedEntry, plan, LocalDateTime.of(2026, 11, 27, 15, 0)))
    }

    @Test fun aReportedSessionMovesOnlyWithinItsOwnDate() {
        val today = LocalDateTime.of(2026, 11, 27, 15, 0)
        reports.forEach { (status, percent) ->
            val owner = reported(status, percent)
            // Earlier and later on its own date, even before now.
            assertNull(calendarMoveProblem(draft(LocalDateTime.of(2026, 11, 27, 8, 0)), owner, today))
            assertNull(calendarMoveProblem(draft(LocalDateTime.of(2026, 11, 27, 21, 0)), owner, today))
            // Another date, past or future, is refused with the same-date reason.
            assertEquals(CalendarMoveProblem.OtherDate, calendarMoveProblem(draft(LocalDateTime.of(2026, 11, 29, 18, 0)), owner, today))
            assertEquals(CalendarMoveProblem.OtherDate, calendarMoveProblem(draft(LocalDateTime.of(2026, 11, 26, 18, 0)), owner, today))
        }
        assertEquals("기록한 일정은 같은 날 안에서만 옮길 수 있어요.", CalendarMoveProblem.OtherDate.message)
        assertEquals("이미 시작한 일정은 기록한 뒤에 옮길 수 있어요.", CalendarMoveProblem.Started.message)
    }

    @Test fun otherBoundsStillApplyAfterTheReportRule() {
        val today = LocalDateTime.of(2026, 11, 27, 15, 0)
        val owner = reported(StudyCheckInStatus.Done, 100, "study-2").copy(original = request.copy(preparationStart = "2026/11/28/09/00"))
        val study2 = entries.single { it.id == "study-2" }
        fun problem(start: LocalDateTime) = calendarMoveProblem(CalendarMoveDraft(study2, start, true), owner, today)
        assertEquals(CalendarMoveProblem.BeforePreparation, problem(LocalDateTime.of(2026, 11, 28, 8, 0)))
        assertNull(problem(LocalDateTime.of(2026, 11, 28, 9, 0)))
        // Overlap with another study row of the plan still counts on the own date.
        val overlapPlan = reported(StudyCheckInStatus.Done, 100).copy(
            current = plan.current.copy(schedules = rows + ScheduleRow("study-3", "2026/11/27/10/00", "2026/11/27/11/00", "표")),
        )
        assertEquals(CalendarMoveProblem.StudyOverlap, calendarMoveProblem(draft(LocalDateTime.of(2026, 11, 27, 10, 30)), overlapPlan, today))
        // Exam bound: a reported session cannot end after the exam on its own date.
        val lateRows = rows + ScheduleRow("study-4", "2026/12/04/10/00", "2026/12/04/11/00", "마무리")
        val latePlan = plan.copy(current = plan.current.copy(schedules = lateRows), checkIns = mapOf("study-4" to StudyCheckIn(StudyCheckInStatus.Done, 100)))
        val study4 = calendarEntries(listOf(latePlan)).single { it.id == "study-4" }
        assertEquals(CalendarMoveProblem.AfterExam,
            calendarMoveProblem(CalendarMoveDraft(study4, LocalDateTime.of(2026, 12, 4, 23, 30), true), latePlan, LocalDateTime.of(2026, 12, 4, 20, 0)))
    }

    @Test fun anUnreportedSessionKeepsTheCurrentMinuteRule() {
        val today = LocalDateTime.of(2026, 11, 27, 15, 0)
        assertNull(calendarMoveProblem(draft(LocalDateTime.of(2026, 11, 30, 9, 0)), plan, today)) // later date
        assertEquals(CalendarMoveProblem.Past, calendarMoveProblem(draft(LocalDateTime.of(2026, 11, 27, 8, 0)), plan, today))
        assertEquals(CalendarMoveProblem.Past, calendarMoveProblem(draft(LocalDateTime.of(2026, 11, 26, 18, 0)), plan, today))
    }

    @Test fun theFinalCheckReadsTheSessionAsThePlanHoldsIt() {
        val minute = LocalDateTime.of(2026, 11, 27, 18, 5) // study-1 (18:00) has started
        val future = LocalDateTime.of(2026, 11, 29, 20, 0)
        val sameDay = LocalDateTime.of(2026, 11, 27, 21, 0)
        // Unreported and started: refused for a future time, another date and a past time alike.
        assertEquals(CalendarMoveProblem.Started, calendarMoveFinalProblem(plan, "study-1", sameDay, minute))
        assertEquals(CalendarMoveProblem.Started, calendarMoveFinalProblem(plan, "study-1", future, minute))
        assertEquals(CalendarMoveProblem.Started, calendarMoveFinalProblem(plan, "study-1", LocalDateTime.of(2026, 11, 27, 8, 0), minute))
        // Reported: its own date is accepted at any time, another date gets the same-date reason.
        reports.forEach { (status, percent) ->
            val owner = reported(status, percent)
            assertNull(calendarMoveFinalProblem(owner, "study-1", sameDay, minute))
            assertNull(calendarMoveFinalProblem(owner, "study-1", LocalDateTime.of(2026, 11, 27, 8, 0), minute))
            assertEquals(CalendarMoveProblem.OtherDate, calendarMoveFinalProblem(owner, "study-1", future, minute))
        }
        // Not started: the destination rules decide.
        val early = LocalDateTime.of(2026, 11, 27, 17, 0)
        assertNull(calendarMoveFinalProblem(plan, "study-1", future, early))
        assertEquals(CalendarMoveProblem.Past, calendarMoveFinalProblem(plan, "study-1", LocalDateTime.of(2026, 11, 27, 16, 0), early))
        // The same unreported session on another day and past the exam.
        assertEquals(CalendarMoveProblem.AfterExam, calendarMoveFinalProblem(plan, "study-1", LocalDateTime.of(2026, 12, 4, 23, 30), early))
        assertEquals(CalendarMoveProblem.StudyOverlap, calendarMoveFinalProblem(plan, "study-1", LocalDateTime.of(2026, 11, 28, 19, 0), early))
    }

    @Test fun timetableDropsMoveInQuarterHoursFromTheOriginalTime() {
        val date = LocalDate.of(2026, 11, 30)
        val original = LocalDateTime.of(2026, 11, 27, 18, 0)
        // Grabbed 20 minutes into the session; the finger at 19:27 proposes 19:07, which rounds to 19:00.
        assertEquals(date.atTime(19, 0), timedMoveStart(date, 19 * 60 + 27f, 20f, original))
        assertEquals(date.atTime(19, 15), timedMoveStart(date, 19 * 60 + 28f, 20f, original))
        // A session starting at 18:05 keeps its minutes.
        assertEquals(date.atTime(18, 50), timedMoveStart(date, 18 * 60 + 50f, 0f, original.withMinute(5)))
        // Kept within the day.
        assertEquals(date.atTime(0, 0), timedMoveStart(date, -40f, 0f, original))
        assertEquals(date.atTime(23, 45), timedMoveStart(date, 24 * 60 + 30f, 0f, original))
        assertEquals(date.atTime(0, 5), timedMoveStart(date, -40f, 0f, original.withMinute(5)))
    }

    @Test fun monthDropsKeepTheTime() {
        assertEquals(LocalDateTime.of(2026, 12, 2, 18, 0), monthMoveStart(study1, LocalDate.of(2026, 12, 2)))
    }

    @Test fun problemsFollowTheServerRules() {
        assertNull(calendarMoveProblem(draft(LocalDateTime.of(2026, 11, 30, 18, 0)), plan, now))
        assertEquals(CalendarMoveProblem.Past, calendarMoveProblem(draft(LocalDateTime.of(2026, 11, 26, 8, 45)), plan, now))
        val earlyPlan = plan.copy(original = request.copy(preparationStart = "2026/11/30/00/00"))
        assertEquals(CalendarMoveProblem.BeforePreparation,
            calendarMoveProblem(draft(LocalDateTime.of(2026, 11, 29, 18, 0)), earlyPlan, now))
        // The exam date is a time: a session ending at it is allowed, one ending after it is not.
        assertNull(calendarMoveProblem(draft(LocalDateTime.of(2026, 12, 4, 23, 0)), plan, now))
        assertEquals(CalendarMoveProblem.AfterExam, calendarMoveProblem(draft(LocalDateTime.of(2026, 12, 4, 23, 15)), plan, now))
        // Another study row of the plan overlaps; its own old time and imported rows do not count.
        assertEquals(CalendarMoveProblem.StudyOverlap, calendarMoveProblem(draft(LocalDateTime.of(2026, 11, 28, 19, 0)), plan, now))
        assertNull(calendarMoveProblem(draft(LocalDateTime.of(2026, 11, 27, 18, 30)), plan, now))
        assertNull(calendarMoveProblem(draft(LocalDateTime.of(2026, 11, 29, 10, 30)), plan, now))
        assertNull(calendarMoveProblem(draft(LocalDateTime.of(2026, 11, 28, 19, 30)), plan, now)) // adjacent
    }

    @Test fun previewHidesTheOriginalAndMarksOverlaps() {
        val phone = CalendarEntry(null, "phone-1", "팀 회의", LocalDateTime.of(2026, 11, 30, 18, 30), LocalDateTime.of(2026, 11, 30, 19, 30))
        val allDay = CalendarEntry(null, "phone-2", "휴가", LocalDate.of(2026, 11, 30).atStartOfDay(),
            LocalDate.of(2026, 12, 1).atStartOfDay(), allDay = true)
        val withPhone = entries + phone + allDay
        val move = draft(LocalDateTime.of(2026, 11, 30, 18, 0))
        assertEquals(listOf(phone), calendarMoveOverlaps(move, withPhone))

        val shown = calendarMovePreviewEntries(withPhone, move)
        assertEquals(withPhone.size, shown.size)
        val moved = shown.single { it.id == "study-1" }
        assertEquals(LocalDateTime.of(2026, 11, 30, 18, 0) to LocalDateTime.of(2026, 11, 30, 19, 0), moved.start to moved.end)
        assertTrue(moved.preview && moved.moveOverlap)
        assertTrue(shown.single { it.id == "phone-1" }.moveOverlap)
        assertFalse(shown.single { it.id == "phone-2" }.moveOverlap)
        assertFalse(shown.single { it.id == "study-2" }.moveOverlap)
        assertFalse(shown.any { it.id == "study-1" && it.start == study1.start })
    }

    @Test fun sheetCopyFollowsThePrototype() {
        val target = LocalDateTime.of(2026, 12, 1, 18, 0)
        assertEquals("12월 1일 화요일", calendarMoveHeading(target.toLocalDate()))
        assertEquals("2026.12.01", calendarMoveDate(target.toLocalDate()))
        assertEquals("23:30–다음 날 00:30", calendarMoveTimes(target.withHour(23).withMinute(30), target.plusDays(1).withHour(0).withMinute(30)))
        assertEquals("23:00–00:00", calendarMoveTimes(target.withHour(23), target.plusDays(1).withHour(0)))

        val month = draft(target, timed = false)
        assertEquals("함수 · 11월 27일에서 이동 예정", calendarMoveSummary(month, null, dragging = false))
        assertEquals("함수 · 원래 날짜에 유지 예정", calendarMoveSummary(draft(study1.start, timed = false), null, false))
        assertEquals("함수 · 18:00–19:00", calendarMoveSummary(draft(target), null, dragging = true))
        assertEquals("함수 · 변경 내용을 확인해주세요", calendarMoveSummary(draft(target), null, dragging = false))
        assertEquals("함수 · 옮길 수 없는 시간 미리보기", calendarMoveSummary(month, CalendarMoveProblem.AfterExam, false))

        assertEquals(MONTH_MOVE_DROP_GUIDANCE, calendarMoveGuidance(month, null, false, false))
        assertEquals("15분 단위로 시간을 조절해요. 손을 놓으면 변경 내용을 확인해요.", calendarMoveGuidance(draft(target), null, false, true))
        assertEquals("같은 시간에 다른 일정이 있어요. " + MONTH_MOVE_DROP_GUIDANCE, calendarMoveGuidance(month, null, true, false))
        assertTrue(calendarMoveGuidance(month, CalendarMoveProblem.Past, true, false).startsWith(CalendarMoveProblem.Past.message))
    }

    @Test fun conflictsAreNoticesOrUpcomingOverlapsWithOtherPlansAndPhoneEvents() {
        val other = SessionPlan(2, request, false, StudyPlanResponse(listOf(
            ScheduleRow("study-1", "2026/11/27/18/30", "2026/11/27/19/30", "차트"))), "other.csv")
        val phone = CalendarEntry(null, "phone-1", "팀 회의", LocalDateTime.of(2026, 11, 28, 19, 0), LocalDateTime.of(2026, 11, 28, 20, 0))
        val past = CalendarEntry(null, "phone-2", "지난 약속", LocalDateTime.of(2026, 11, 20, 9, 0), LocalDateTime.of(2026, 11, 20, 10, 0))
        val pastStudy = CalendarEntry(3, "study-9", "지난 공부", LocalDateTime.of(2026, 11, 20, 9, 30), LocalDateTime.of(2026, 11, 20, 10, 30))
        val noticed = CalendarEntry(4, "study-4", "알림", LocalDateTime.of(2026, 12, 1, 9, 0), LocalDateTime.of(2026, 12, 1, 10, 0), conflict = true)
        val listed = calendarEntries(listOf(plan, other)) + phone + past + pastStudy + noticed

        val conflicts = calendarConflicts(listed, now)
        assertEquals(setOf(1 to "study-1", 2 to "study-1", 1 to "study-2", 4 to "study-4"),
            conflicts.map { it.entry.planOrdinal to it.entry.id }.toSet())
        assertEquals(listOf("팀 회의 · 오후 7:00–오후 8:00"),
            conflicts.single { it.entry.id == "study-2" }.overlaps.map(::calendarConflictLine))
        assertTrue(conflicts.single { it.entry.id == "study-4" }.overlaps.isEmpty())
        assertTrue(withConflictMarks(listed, conflicts).single { it.planOrdinal == 1 && it.id == "study-2" }.conflict)
    }

    @Test fun aMoveFromASessionNoticeStaysOpenUntilCancelled() {
        val state = monthState()
        state.open(CalendarMoveDraft(study1, study1.start, timed = false, origin = CalendarMoveOrigin.Detail))
        val opened = state.draft!!
        assertEquals("함수 · 이동할 날짜를 선택해주세요", calendarMoveSummary(opened, null, false))
        // Dropping outside the dates keeps the preview at the original time.
        state.begin(study1, pointer, Offset(250f, 150f), timed = false)
        state.moveTo(Offset(250f, 500f))
        state.release()
        assertEquals(study1.start, state.draft!!.start)
        state.pickDate(LocalDate.of(2026, 12, 1))
        assertEquals(LocalDateTime.of(2026, 12, 1, 18, 0), state.draft!!.start)
        state.adjustTime()
        assertTrue(state.draft!!.timed)

        val auto = CalendarMoveDraft(study1, LocalDateTime.of(2026, 12, 1, 20, 0), timed = true, origin = CalendarMoveOrigin.Detail, auto = true)
        assertEquals("함수 · 자동 수정 제안", calendarMoveSummary(auto, null, false))
    }

    // --- Following a confirmed move ---

    private val chosen = LocalDateTime.of(2026, 11, 30, 18, 0)
    private val submission = CalendarMoveSubmission(1, "study-1", chosen)
    private val open = AdjustmentSelection(1, "study-1", AdjustmentState.Idle, ManualDraft(chosen))

    private fun progress(selection: AdjustmentSelection, reviewing: Boolean = false) = calendarMoveProgress(submission, selection, reviewing)

    @Test fun progressReadsTheSharedAdjustmentFlow() {
        assertEquals(CalendarMoveProgress.Sending, progress(open, reviewing = true))
        assertEquals(CalendarMoveProgress.Sending, progress(open.copy(state = AdjustmentState.Loading)))
        assertEquals(CalendarMoveProgress.Ready, progress(open)) // review cancelled, draft kept
        assertEquals(CalendarMoveProgress.Closed, progress(open.copy(manual = null)))
        assertEquals(CalendarMoveProgress.Closed, progress(open.copy(failedScheduleId = "study-2")))
        assertEquals(CalendarMoveProgress.Closed, progress(open.copy(planOrdinal = 2)))

        val outside = open.copy(state = AdjustmentState.Failure(ApiError.ManualMoveRejected(ManualMoveRejection.OutsideStudyWindows)))
        assertEquals(CalendarMoveProgress.OutsideWindows, progress(outside))
        val external = open.copy(state = AdjustmentState.Failure(ApiError.ManualMoveRejected(ManualMoveRejection.ExternalEventOverlap)))
        assertTrue(progress(external) is CalendarMoveProgress.ExternalOverlap)
        val overlap = open.copy(state = AdjustmentState.Failure(ApiError.ManualMoveRejected(ManualMoveRejection.StudySessionOverlap)))
        assertEquals(CalendarMoveProgress.Rejected("다른 공부 일정과 겹쳐요. 다른 시간을 골라 주세요."), progress(overlap))
        assertTrue(progress(open.copy(state = AdjustmentState.Failure(ApiError.Connection))) is CalendarMoveProgress.Failed)
    }

    @Test fun onlyThisMovesSuccessCountsAsMoved() {
        val before = rows[0]
        val after = before.copy(startDate = "2026/11/30/18/00", endDate = "2026/11/30/19/00")
        assertEquals(CalendarMoveProgress.Moved, progress(open.copy(state = AdjustmentState.Success("study-1", SessionMove(before, after)))))
        assertEquals(CalendarMoveProgress.Moved, progress(open.copy(state = AdjustmentState.Success("study-1"))))
        // An earlier move of the same session to another time is still shown.
        val earlier = before.copy(startDate = "2026/11/29/18/00", endDate = "2026/11/29/19/00")
        assertEquals(CalendarMoveProgress.Closed, progress(open.copy(state = AdjustmentState.Success("study-1", SessionMove(before, earlier)))))
    }

    // --- Drag state ---

    private val pointer = PointerId(7)

    private fun monthState() = CalendarMoveState().apply {
        pagerBounds = Rect(0f, 0f, 700f, 600f)
        edgeWidth = 40f
        // Week of Nov 29 – Dec 5 in one row of 100-pixel cells.
        (0..6).forEach { day -> dateCells[LocalDate.of(2026, 11, 29).plusDays(day.toLong())] = Rect(day * 100f, 100f, day * 100f + 100f, 200f) }
    }

    @Test fun monthDragProposesTheDateUnderTheFingerAndDropsThere() {
        val state = monthState()
        state.begin(study1, pointer, Offset(250f, 150f), timed = false)
        assertTrue(state.dragging && state.owns(pointer))
        state.moveTo(Offset(350f, 150f))
        assertEquals(LocalDateTime.of(2026, 12, 2, 18, 0), state.draft!!.start)
        state.release()
        assertFalse(state.dragging)
        assertEquals(LocalDateTime.of(2026, 12, 2, 18, 0), state.draft!!.start)

        state.pickDate(LocalDate.of(2026, 12, 3))
        assertEquals(LocalDateTime.of(2026, 12, 3, 18, 0), state.draft!!.start)
    }

    @Test fun droppingOutsideTheDatesOrWhereItStartedClosesThePreview() {
        val outside = monthState()
        outside.begin(study1, pointer, Offset(250f, 150f), timed = false)
        outside.moveTo(Offset(350f, 400f))
        outside.release()
        assertNull(outside.draft)

        val unchanged = monthState()
        // Nov 27 is not in the registered week; dropping on it keeps the original date.
        unchanged.dateCells[LocalDate.of(2026, 11, 27)] = Rect(0f, 300f, 100f, 400f)
        unchanged.begin(study1, pointer, Offset(50f, 350f), timed = false)
        unchanged.moveTo(Offset(60f, 360f))
        unchanged.release()
        assertNull(unchanged.draft)
    }

    @Test fun sideZonesAskForThePreviousOrNextPage() {
        val state = monthState()
        state.begin(study1, pointer, Offset(250f, 150f), timed = false)
        state.moveTo(Offset(20f, 150f))
        assertEquals(-1, state.edge)
        state.moveTo(Offset(690f, 150f))
        assertEquals(1, state.edge)
        state.moveTo(Offset(350f, 150f))
        assertEquals(0, state.edge)
        state.release()
        assertEquals(0, state.edge)
    }

    @Test fun timetableDragKeepsTheGrabOffset() {
        val state = CalendarMoveState().apply {
            minutePx = 1f
            timeColumns[LocalDate.of(2026, 11, 27)] = Rect(0f, -600f, 100f, 840f)
            timeColumns[LocalDate.of(2026, 11, 28)] = Rect(100f, -600f, 200f, 840f)
        }
        // study-1 runs 18:00–19:00, i.e. y 480..540; grabbed 30 minutes in.
        state.begin(study1, pointer, Offset(50f, 510f), timed = true)
        assertEquals(study1.start, state.draft!!.start)
        state.moveTo(Offset(150f, 560f)) // 19:20 under the finger → 18:50 → 18:45 on the 28th
        assertEquals(LocalDateTime.of(2026, 11, 28, 18, 45), state.draft!!.start)
        assertTrue(state.draft!!.timed)
    }

    @Test fun aSubmittedMoveClosesOrReopensOnlyAfterItWasSeen() {
        val state = monthState()
        state.begin(study1, pointer, Offset(250f, 150f), timed = false)
        state.moveTo(Offset(350f, 150f))
        state.release()
        state.submitted(CalendarMoveSubmission(1, "study-1", state.draft!!.start))
        // The selection may still show the moment before confirmation.
        assertEquals(CalendarMoveFollow.Stay, state.follow(CalendarMoveProgress.Closed))
        assertEquals(CalendarMoveFollow.Stay, state.follow(CalendarMoveProgress.Ready))
        assertEquals(CalendarMoveFollow.Stay, state.follow(CalendarMoveProgress.Sending))
        assertEquals(CalendarMoveFollow.Reopen, state.follow(CalendarMoveProgress.Ready))
        state.reopen()
        assertEquals(CalendarMoveFollow.Stay, state.follow(CalendarMoveProgress.Ready)) // nothing submitted
        state.submitted(CalendarMoveSubmission(1, "study-1", state.draft!!.start))
        assertEquals(CalendarMoveFollow.Moved, state.follow(CalendarMoveProgress.Moved))
        // A new pickup is refused while a move is submitted.
        state.begin(study1, PointerId(8), Offset(250f, 150f), timed = false)
        assertFalse(state.dragging)
        state.cancel()
        assertNull(state.draft)
        assertNull(state.submission)
    }

    @Test fun shortenedSessionLineShowsDateTimesAndMinutes() {
        val session = com.swpp.licenseplanner.data.ShortenedSession("2031/03/05/18/00", "2031/03/05/18/20", 20)
        assertEquals("3/5 18:00–18:20 (20분)", shortenedSessionLine(session))
    }

    @Test fun anOpenShortenedQuestionKeepsTheMoveSheetWaiting() {
        val submission = CalendarMoveSubmission(1, "study-1", LocalDateTime.of(2031, 3, 5, 13, 0))
        val ask = AdjustmentSelection(1, "study-1", manual = ManualDraft(submission.start,
            shortened = listOf(com.swpp.licenseplanner.data.ShortenedSession("2031/03/05/18/00", "2031/03/05/18/20", 20))))
        assertEquals(CalendarMoveProgress.Sending, calendarMoveProgress(submission, ask, reviewing = false))
        assertEquals(CalendarMoveProgress.Ready, calendarMoveProgress(submission,
            ask.copy(manual = ask.manual?.copy(shortened = emptyList())), reviewing = false))
    }
    @Test fun batchDraggingRecomputesBothSidesOfTheOldConflictAtProposedTimes() {
        val start = LocalDateTime.of(2031, 3, 3, 18, 0)
        val one = CalendarEntry(1, "one", "하나", start, start.plusHours(1), conflict = true)
        val two = CalendarEntry(2, "two", "둘", start, start.plusHours(1), conflict = true)
        val draft = CalendarMoveDraft(one, start.plusHours(1), true)
        val free = calendarMovePreviewEntries(listOf(one, two), draft, actualConflicts = true)
        assertTrue(free.none { it.conflict })
        val overlap = calendarMovePreviewEntries(listOf(one, two), draft.copy(start = start.plusMinutes(30)), actualConflicts = true)
        assertTrue(overlap.all { it.conflict })
    }

    @Test fun endedConflictsAndEndedOverlapPartnersAreIgnored() {
        val now = LocalDateTime.of(2031, 3, 3, 19, 0)
        val past = CalendarEntry(1, "past", "지난 학습", now.minusHours(1), now, conflict = true)
        val active = CalendarEntry(2, "active", "진행 중", now.minusMinutes(30), now.plusMinutes(30))
        assertTrue(calendarConflicts(listOf(past, active), now).isEmpty())
        assertEquals(listOf("active"), calendarConflicts(listOf(past, active.copy(conflict = true)), now).map { it.entry.id })
    }

}
