package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.data.CalendarDisplayEvent
import com.swpp.licenseplanner.data.CalendarOccurrence
import com.swpp.licenseplanner.data.model.AssessmentResults
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.domain.CalendarConflict
import com.swpp.licenseplanner.domain.CalendarConflictResult
import com.swpp.licenseplanner.domain.Certifications
import com.swpp.licenseplanner.domain.ConflictTarget
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.StudyCheckIn
import com.swpp.licenseplanner.domain.StudyCheckInStatus
import com.swpp.licenseplanner.domain.StudyInterval
import com.swpp.licenseplanner.domain.Weekday
import com.swpp.licenseplanner.ui.NoticePhase
import com.swpp.licenseplanner.ui.PlanConflictNotice
import com.swpp.licenseplanner.ui.theme.CalendarPhoneFill
import com.swpp.licenseplanner.ui.theme.CalendarStudyDone
import com.swpp.licenseplanner.ui.theme.CalendarStudyMissed
import com.swpp.licenseplanner.ui.theme.CalendarStudyPartly
import com.swpp.licenseplanner.ui.theme.CalendarStudyUnreported
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeCalendarTest {
    private val request = StudyPlanRequest(
        Certifications.all.first().id, "2026/11/01/00/00", "2026/12/01/00/00", "beginner",
        AssessmentResults(Certifications.all.first().id, emptyList()), 1, emptyMap(),
    )

    @Test fun monthGridIncludesAdjacentDaysWithoutLosingLeapDay() {
        val days = calendarDays(YearMonth.of(2028, 2))
        assertEquals(LocalDate.of(2028, 1, 30), days.first())
        assertEquals(LocalDate.of(2028, 2, 29), days[30])
        assertEquals(LocalDate.of(2028, 3, 4), days.last())
        assertEquals(35, days.size)
    }

    @Test fun entriesKeepPlanOwnershipAndRecordedStatus() {
        val rows = listOf(
            ScheduleRow("study-1", "2026/11/25/18/00", "2026/11/25/19/00", "함수"),
            ScheduleRow("external-1", "2026/11/25/12/00", "2026/11/25/13/00", "약속"),
        )
        val first = SessionPlan(1, request, true, StudyPlanResponse(rows), null,
            checkIns = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Done, 100)))
        val second = SessionPlan(2, request, true, StudyPlanResponse(rows.take(1)), null)
        val entries = calendarEntries(listOf(first, second))
        assertEquals(listOf(1, 2), entries.map { it.planOrdinal })
        assertEquals(listOf(StudyCheckInStatus.Done, null), entries.map { it.status })
    }

    @Test fun sessionsAreAnnouncedWithThePlansShownName() {
        val rows = listOf(ScheduleRow("study-1", "2026/11/25/18/00", "2026/11/25/19/00", "함수"))
        val named = SessionPlan(1, request, true, StudyPlanResponse(rows), null).copy(name = "기말 대비")
        val unnamed = SessionPlan(2, request, true, StudyPlanResponse(rows), null)
        assertEquals(listOf("기말 대비, 함수, 2026년 11월 25일 18:00–19:00, 기록 없음", "계획 2, 함수, 2026년 11월 25일 18:00–19:00, 기록 없음"),
            calendarEntries(listOf(named, unnamed)).map { it.accessibilityLabel() })
    }

    @Test fun studyReportsAndCurrentConflictNoticesUseTheCalendarEntryStyle() {
        val date = LocalDate.of(2026, 11, 25)
        val rows = (1..4).map { id -> ScheduleRow("study-$id", "2026/11/25/18/00", "2026/11/25/19/00", "함수 $id") }
        val plan = SessionPlan(1, request, true, StudyPlanResponse(rows), null, checkIns = mapOf(
            "study-1" to StudyCheckIn(StudyCheckInStatus.Done, 100),
            "study-2" to StudyCheckIn(StudyCheckInStatus.Partly, 30),
            "study-3" to StudyCheckIn(StudyCheckInStatus.Missed, 0),
        ))
        val interval = StudyInterval(date.atTime(18, 0), date.atTime(19, 0))
        val phone = CalendarDisplayEvent("phone", "약속", interval.start, interval.end, false)
        val conflict = CalendarConflict(ConflictTarget(interval, Weekday.WEDNESDAY, "study-3"),
            CalendarOccurrence(phone.key, null, phone.start, phone.end, false))
        val notice = PlanConflictNotice(plan, CalendarConflictResult(listOf(conflict)), NoticePhase.Checked)
        val entries = calendarEntries(listOf(plan), mapOf(1 to notice), listOf(phone)).associateBy { it.id }

        assertEquals(CalendarStudyDone, entryColor(entries.getValue("study-1")))
        assertEquals(CalendarStudyPartly, entryColor(entries.getValue("study-2")))
        assertEquals(CalendarStudyMissed, entryColor(entries.getValue("study-3")))
        assertEquals(CalendarStudyUnreported, entryColor(entries.getValue("study-4")))
        assertTrue(entries.getValue("study-3").conflict)
        assertFalse(calendarEntries(listOf(plan), mapOf(1 to notice.copy(phase = NoticePhase.Stale))).any { it.conflict })
        assertEquals(CalendarPhoneFill, entryColor(entries.getValue("phone")))
        assertTrue(entries.getValue("phone").phone)
    }
}
