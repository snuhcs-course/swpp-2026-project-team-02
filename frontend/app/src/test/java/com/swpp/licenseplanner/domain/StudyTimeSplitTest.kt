package com.swpp.licenseplanner.domain

import com.swpp.licenseplanner.data.PlanEditSource
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class StudyTimeSplitTest {
    private val fixture = RemainingStudyFixtures
    private val now = LocalDateTime.of(2026, 11, 16, 12, 0)

    private fun row(id: Int, start: String, end: String) = ScheduleRow("study-$id", start, end, "함수")
    private fun plan(vararg rows: ScheduleRow) =
        SessionPlan.register(1, fixture.original, StudyPlanResponse(rows.toList()), true)

    private fun window(hour: Int, minutes: Int, minute: Int = 0) = WindowSpec(LocalTime.of(hour, minute), minutes)
    private fun week(vararg days: Pair<Weekday, WindowSpec>): WeekWindows = days.groupBy({ it.first }, { it.second })
    private fun everyDay(spec: WindowSpec): WeekWindows = Weekday.entries.associateWith { listOf(spec) }
    private fun ids(sources: List<PlanEditSource>?) = sources?.map { it.scheduleId }

    private val monday = row(1, "2026/11/16/18/00", "2026/11/16/19/00")
    private val wednesday = row(2, "2026/11/18/20/00", "2026/11/18/22/00")
    private val saturday = row(3, "2026/11/21/18/00", "2026/11/21/19/00")

    @Test fun removedWeekdayMakesItsSessionsTheOnlySources() {
        val next = StudyAvailability(everyDay(window(18, 240)) - Weekday.WEDNESDAY)
        val sources = StudyTimeSplit.sources(plan(monday, wednesday, saturday), next, now)
        assertEquals(listOf(PlanEditSource("study-2", 120)), sources)
    }

    @Test fun shortenedWindowNoLongerContainsTheSession() {
        val current = everyDay(window(20, 120))
        val kept = StudyTimeSplit.sources(plan(wednesday), StudyAvailability(current), now)
        assertEquals(emptyList<PlanEditSource>(), kept)
        val shortened = StudyTimeSplit.sources(plan(wednesday), StudyAvailability(current + (Weekday.WEDNESDAY to listOf(window(20, 60)))), now)
        assertEquals(listOf(PlanEditSource("study-2", 120)), shortened)
    }

    @Test fun overnightWindowContainsASessionAcrossMidnight() {
        val late = row(4, "2026/11/16/23/30", "2026/11/17/00/30")
        assertEquals(emptyList<PlanEditSource>(),
            StudyTimeSplit.sources(plan(late), StudyAvailability(week(Weekday.MONDAY to window(22, 180))), now))
        assertEquals(listOf("study-4"),
            ids(StudyTimeSplit.sources(plan(late), StudyAvailability(week(Weekday.MONDAY to window(22, 90))), now)))
    }

    @Test fun weekReplacementKeepsItsOwnWindows() {
        val replaced = mapOf(LocalDate.of(2026, 11, 16) to everyDay(window(20, 120)))
        val next = StudyAvailability(week(Weekday.MONDAY to window(18, 60)), replaced)
        assertEquals(emptyList<PlanEditSource>(), StudyTimeSplit.sources(plan(wednesday), next, now))
        val later = row(5, "2026/11/25/20/00", "2026/11/25/22/00")
        assertEquals(listOf("study-5"), ids(StudyTimeSplit.sources(plan(later), next, now)))
    }

    @Test fun doneAndPastAndStartedRowsAreNotSources() {
        val done = wednesday.copy(scheduleId = "study-6")
        val past = row(7, "2026/11/15/20/00", "2026/11/15/21/00")
        val started = row(8, "2026/11/16/11/30", "2026/11/16/12/30")
        val source = plan(done, past, started, saturday).copy(checkIns = mapOf("study-6" to StudyCheckIn(StudyCheckInStatus.Done, 100)))
        val next = StudyAvailability(week(Weekday.MONDAY to window(18, 60)))
        assertEquals(listOf("study-3"), ids(StudyTimeSplit.sources(source, next, now)))
    }

    @Test fun partlySessionSendsItsRemainingMinutes() {
        val source = plan(monday).copy(checkIns = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Partly, 25)))
        val sources = StudyTimeSplit.sources(source, StudyAvailability(week(Weekday.TUESDAY to window(18, 60))), now)
        assertEquals(listOf(PlanEditSource("study-1", 45)), sources)
    }

    @Test fun unreadableReportGivesNull() {
        val source = plan(monday).copy(checkIns = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Partly, 0)))
        assertNull(StudyTimeSplit.sources(source, StudyAvailability(week(Weekday.TUESDAY to window(18, 60))), now))
    }
}
