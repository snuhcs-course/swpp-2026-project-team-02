package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.domain.*
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/** The plan card, plan detail, topic list and topic page show the same figures for one plan, carried minutes included. */
class PlanProgressSurfacesTest {
    private val today = LocalDate.of(2026, 11, 16)

    private fun row(id: String, day: Int, minutes: Int, topic: String): ScheduleRow {
        val end = 9 * 60 + minutes
        return ScheduleRow(id, "2026/11/%02d/09/00".format(day), "2026/11/%02d/%02d/%02d".format(day, end / 60, end % 60), topic)
    }

    /** One 60-minute row at 50% plus 30 carried minutes of the same topic, and an unreported 60-minute row of another. */
    private fun plan(second: String = "차트") = SessionPlan.register(1, RemainingStudyFixtures.original,
        StudyPlanResponse(listOf(row("study-2", 15, 60, "함수"), row("study-3", 17, 60, second))), true)
        .copy(checkIns = mapOf("study-2" to StudyCheckIn(StudyCheckInStatus.Partly, 50)),
            carriedWork = mapOf("study-1" to CarriedWork("함수", 30)))

    @Test fun oneSingleTopicPlanGivesTheSamePercentageOnEverySurface() {
        val plan = plan(second = "함수")
        val card = PlanStats.of(plan, today).overall // plan card in the drawer
        val detail = PlanStats.of(plan, today).overall // plan detail route
        val list = PlanStats.of(plan, today).topics.single().progress // topic list route
        val page = PlanStats.of(plan, today).topic("함수")!!.progress // topic route
        assertEquals(listOf(40), listOf(card, detail, list, page).map { it.progress }.distinct())
        assertEquals(listOf(60), listOf(card, detail, list, page).map { it.expectedProgress }.distinct())
        assertEquals(listOf(150L), listOf(card, detail, list, page).map { it.minutes }.distinct())
    }

    @Test fun detailTotalsAndTopicCardsIncludeCarriedMinutes() {
        val plan = plan()
        val stats = PlanStats.of(plan, today)
        assertEquals("2시간 30분", planTimeLabel(stats.overall.minutes.toDouble()))
        assertEquals("1시간", planTimeLabel(stats.overall.completedMinutes))
        assertEquals(40, stats.overall.progress)
        val topic = stats.topic("함수")!!.progress
        assertEquals("1시간 30분", planTimeLabel(topic.minutes.toDouble()))
        assertEquals("1시간", planTimeLabel(topic.completedMinutes))
        assertEquals(67, topic.progress)
        assertEquals(30L, topic.carriedMinutes)
        assertEquals(topic.progress, PlanStats.of(plan, today).topics.first { it.name == "함수" }.progress.progress)
        assertEquals(0, stats.topic("차트")!!.progress.progress)
    }
}
