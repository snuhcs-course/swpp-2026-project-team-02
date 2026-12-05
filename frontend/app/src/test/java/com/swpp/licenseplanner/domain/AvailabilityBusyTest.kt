package com.swpp.licenseplanner.domain

import com.swpp.licenseplanner.TestFixtures
import com.swpp.licenseplanner.data.DemoPlanner
import com.swpp.licenseplanner.data.DemoResult
import com.swpp.licenseplanner.data.MappingResult
import com.swpp.licenseplanner.data.RequestMapper
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class AvailabilityBusyTest {
    private val day = LocalDate.of(2031, 3, 3)
    private val request = (RequestMapper.map(TestFixtures.completeState(start = day, exam = day.plusWeeks(52),
        availability = Weekday.entries.associateWith { DayAvailability.of(if (it == Weekday.MONDAY)
            listOf(WindowSpec(LocalTime.of(18, 0), 240)) else emptyList()) })) as MappingResult.Ready).request
    private fun row(id: String, start: String, end: String) = ScheduleRow(id, start, end, "개인 주제")
    private val plan = SessionPlan.register(1, request, StudyPlanResponse(listOf(
        row("study-1", "2031/03/03/17/00", "2031/03/03/19/00"),
        row("study-2", "2031/03/03/19/00", "2031/03/03/20/00"),
        row("external-7", "2031/03/04/00/00", "2031/03/05/00/00"),
    )), true)

    @Test fun currentStudyAndPhoneIntervalsMergeWithoutLeakingMetadata() {
        val phone = listOf(row("7", "2031/03/03/19/30", "2031/03/03/21/00"))
        val busy = generationBusy(phone, listOf(plan), emptySet(), day.atTime(18, 0), day.plusDays(1).atStartOfDay())
        assertEquals(listOf(ScheduleRow("1", "2031/03/03/18/00", "2031/03/03/21/00")), busy)
        assertEquals(phone, generationBusy(phone, listOf(plan), setOf(1), day.atStartOfDay(), day.plusDays(3).atStartOfDay()))
        assertEquals(phone, generationBusy(phone, listOf(plan), emptySet(), day.atStartOfDay(), day.plusDays(3).atStartOfDay(), exclude = 1))
        assertEquals(2, availabilityBusy(emptyList(), listOf(plan), emptySet()).size)
    }

    @Test fun demoAllocatesAroundOtherPlansAndPhoneSchedules() {
        val busy = generationBusy(listOf(row("7", "2031/03/03/19/30", "2031/03/03/21/00")),
            listOf(plan), emptySet(), day.atStartOfDay(), day.plusWeeks(52).atStartOfDay())
        val generated = DemoPlanner.plan(request.copy(busySchedules = busy))
        assertTrue(generated is DemoResult.Plan)
        val study = PlanGrouping.sessions((generated as DemoResult.Plan).response.schedules).filterNot { it.isExternal }
        assertTrue(study.isNotEmpty())
        assertTrue(study.none { session -> PlanGrouping.sessions(busy).any { session.start < it.end && it.start < session.end } })
    }
}
