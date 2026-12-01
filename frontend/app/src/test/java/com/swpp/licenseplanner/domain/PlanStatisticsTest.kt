package com.swpp.licenseplanner.domain

import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PlanStatisticsTest {
    private val today = LocalDate.of(2026, 11, 16)
    private val partly50 = StudyCheckIn(StudyCheckInStatus.Partly, 50)
    private val done = StudyCheckIn(StudyCheckInStatus.Done, 100)

    /** A study row on [day] of November 2026 starting at 09:00 and lasting [minutes]. */
    private fun row(id: String, day: Int, minutes: Int, topic: String = "함수"): ScheduleRow {
        val end = 9 * 60 + minutes
        val start = "2026/11/%02d/09/00".format(day)
        val finish = "2026/11/%02d/%02d/%02d".format(day, end / 60, end % 60)
        return ScheduleRow(id, start, finish, topic)
    }

    private fun plan(
        vararg rows: ScheduleRow,
        reports: Map<String, StudyCheckIn> = emptyMap(),
        carried: Map<String, CarriedWork> = emptyMap(),
        links: Map<String, FollowUpLink> = emptyMap(),
        ordinal: Int = 1,
    ) = SessionPlan.register(ordinal, RemainingStudyFixtures.original, StudyPlanResponse(rows.toList()), true)
        .copy(checkIns = reports, carriedWork = carried, followUps = links)

    private fun overall(plan: SessionPlan) = PlanStats.of(plan, today).overall

    @Test fun plansWithoutCarriedWorkOrLinksKeepTheShippedNumbers() {
        val progress = overall(
            plan(row("study-1", 15, 60), row("study-2", 17, 60), reports = mapOf("study-1" to partly50)),
        )
        assertEquals(120, progress.minutes)
        assertEquals(30.0, progress.completedMinutes, 0.0)
        assertEquals(60, progress.expectedMinutes)
        assertEquals(25, progress.progress)
        assertEquals(50, progress.expectedProgress)
    }

    @Test fun rowsDueTodayAndEarlierAreBothDue() {
        val progress = overall(
            plan(row("study-1", 15, 60), row("study-2", 16, 60), reports = mapOf("study-1" to partly50)),
        )
        assertEquals(25, progress.progress)
        assertEquals(100, progress.expectedProgress)
    }

    @Test fun futureRowsAreNotYetDue() {
        val progress = overall(
            plan(row("study-1", 15, 60), row("study-2", 17, 60), reports = mapOf("study-1" to done)),
        )
        assertEquals(50, progress.progress)
        assertEquals(50, progress.expectedProgress)
        assertEquals(false, progress.behind)
    }

    @Test fun noWorkloadShowsZeroPercent() {
        val progress = overall(plan())
        assertEquals(0, progress.minutes)
        assertEquals(0, progress.progress)
        assertEquals(0, progress.expectedProgress)
    }

    @Test fun carriedMinutesCountAsWorkloadCreditAndDue() {
        val remaining = plan(row("study-4", 20, 30), carried = mapOf("study-3" to CarriedWork("함수", 30)))
        val progress = overall(remaining)
        assertEquals(60, progress.minutes)
        assertEquals(30.0, progress.completedMinutes, 0.0)
        assertEquals(30, progress.expectedMinutes)
        assertEquals(30, progress.carriedMinutes)
        assertEquals(50, progress.progress)
        assertEquals(50, progress.expectedProgress)
        val finished = overall(remaining.copy(checkIns = mapOf("study-4" to done)))
        assertEquals(100, finished.progress)
    }

    @Test fun replannedRowsKeepTheirCreditThroughTwoReplans() {
        val first = plan(row("study-4", 20, 30), reports = mapOf("study-4" to StudyCheckIn(StudyCheckInStatus.Partly, 20)),
            carried = mapOf("study-3" to CarriedWork("함수", 30)))
        assertEquals(60, overall(first).minutes)
        assertEquals(36.0, overall(first).completedMinutes, 1e-9)
        val second = plan(row("study-5", 20, 24), carried = mapOf("study-3" to CarriedWork("함수", 30), "study-4" to CarriedWork("함수", 6)))
        val progress = overall(second)
        assertEquals(60, progress.minutes)
        assertEquals(36.0, progress.completedMinutes, 0.0)
        assertEquals(60, progress.progress)
    }

    @Test fun aFollowUpTakesOverTheSourcesUnfinishedMinutes() {
        val followed = plan(
            row("study-1", 15, 60), row("study-9", 20, 30),
            reports = mapOf("study-1" to partly50),
            links = mapOf("study-9" to FollowUpLink("study-1", 30)),
        )
        val progress = overall(followed)
        assertEquals(60, progress.minutes)
        assertEquals(30.0, progress.completedMinutes, 0.0)
        assertEquals(50, progress.progress)
        assertEquals(30, progress.expectedMinutes)
        val finished = overall(followed.copy(checkIns = followed.checkIns + ("study-9" to done)))
        assertEquals(100, finished.progress)
    }

    @Test fun aSourceWithItsFollowUpHasWorkloadAndCreditOfTheUnfinishedSplit() {
        val topic = PlanStats.of(
            plan(row("study-1", 15, 60), row("study-9", 20, 30), reports = mapOf("study-1" to partly50),
                links = mapOf("study-9" to FollowUpLink("study-1", 30))),
            today,
        ).topic("함수")!!.progress
        assertEquals(60, topic.minutes)
        assertEquals(30.0, topic.completedMinutes, 0.0)
    }

    @Test fun replanningAFollowUpKeepsTheSourceReducedAndCarriesItsCredit() {
        val progress = overall(
            plan(
                row("study-1", 15, 60), row("study-10", 20, 15),
                reports = mapOf("study-1" to partly50),
                carried = mapOf("study-9" to CarriedWork("함수", 15)),
                links = mapOf("study-9" to FollowUpLink("study-1", 30)),
            ),
        )
        assertEquals(60, progress.minutes)
        assertEquals(45.0, progress.completedMinutes, 0.0)
        assertEquals(75, progress.progress)
    }

    @Test fun anUnreportedFollowUpReplacedUnderANewIdCountsOnce() {
        val progress = overall(
            plan(
                row("study-1", 15, 60), row("study-10", 20, 30),
                reports = mapOf("study-1" to partly50),
                links = mapOf("study-9" to FollowUpLink("study-1", 30)),
            ),
        )
        assertEquals(60, progress.minutes)
        assertEquals(30.0, progress.completedMinutes, 0.0)
        assertEquals(50, progress.progress)
    }

    @Test fun aFollowUpLongerThanTheRestAddsNewWork() {
        val progress = overall(
            plan(
                row("study-1", 15, 60), row("study-9", 20, 45),
                reports = mapOf("study-1" to partly50),
                links = mapOf("study-9" to FollowUpLink("study-1", 30)),
            ),
        )
        assertEquals(75, progress.minutes)
        assertEquals(30.0, progress.completedMinutes, 0.0)
        assertEquals(40, progress.progress)
    }

    @Test fun aReportedFollowUpDeletedLeavesTheCreditAndDropsTheRest() {
        val progress = overall(
            plan(
                row("study-1", 15, 60),
                reports = mapOf("study-1" to partly50),
                carried = mapOf("study-9" to CarriedWork("함수", 15)),
                links = mapOf("study-9" to FollowUpLink("study-1", 15)),
            ),
        )
        assertEquals(60, progress.minutes)
        assertEquals(45.0, progress.completedMinutes, 0.0)
    }

    @Test fun aLinkWhoseSourceIsAbsentIsDormantAndCountsAgainWhenTheSourceReturns() {
        val links = mapOf("study-9" to FollowUpLink("study-1", 20))
        val carried = mapOf("study-1" to CarriedWork("함수", 30))
        val dropped = overall(plan(row("study-9", 20, 20), carried = carried, links = links))
        assertEquals(50, dropped.minutes)
        assertEquals(30.0, dropped.completedMinutes, 0.0)

        val restored = overall(plan(row("study-1", 15, 60), row("study-9", 20, 20), reports = mapOf("study-1" to partly50),
            carried = carried, links = links))
        assertEquals(60, restored.minutes)
        assertEquals(30.0, restored.completedMinutes, 0.0)
    }

    @Test fun carriedWorkOfAReappearingRowIsCountedOnceByItsOwnReport() {
        val progress = overall(
            plan(row("study-3", 15, 60), reports = mapOf("study-3" to partly50), carried = mapOf("study-3" to CarriedWork("함수", 30))),
        )
        assertEquals(60, progress.minutes)
        assertEquals(30.0, progress.completedMinutes, 0.0)
        assertEquals(0, progress.carriedMinutes)
    }

    @Test fun pendingAddLinksAreIgnoredAndPendingDeleteLinksCount() {
        val rows = arrayOf(row("study-1", 15, 60), row("study-9", 20, 30))
        val reports = mapOf("study-1" to partly50)
        val adding = overall(plan(*rows, reports = reports, links = mapOf("study-9" to FollowUpLink("study-1", 30, FollowUpPending.ADD))))
        assertEquals(90, adding.minutes)
        val deleting = overall(plan(*rows, reports = reports, links = mapOf("study-9" to FollowUpLink("study-1", 30, FollowUpPending.DELETE))))
        assertEquals(60, deleting.minutes)
    }

    @Test fun aConfirmedLinkCountsEvenWhenItsFollowUpRowIsNotCurrent() {
        val progress = overall(plan(row("study-1", 15, 60), reports = mapOf("study-1" to partly50),
            links = mapOf("study-9" to FollowUpLink("study-1", 30))))
        assertEquals(30, progress.minutes)
        assertEquals(30.0, progress.completedMinutes, 0.0)
    }

    @Test fun creditNeverExceedsWorkload() {
        val progress = overall(
            plan(
                row("study-1", 15, 60), row("study-9", 20, 30),
                reports = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Partly, 80)),
                links = mapOf("study-9" to FollowUpLink("study-1", 30)),
            ),
        )
        assertEquals(30.0, progress.completedMinutes, 0.0)
    }

    @Test fun currentRowsAreNotRoundedButCarriedMinutesAreWhole() {
        val single = plan(row("study-1", 15, 61), reports = mapOf("study-1" to partly50))
        assertEquals(50, overall(single).progress)
        val replanned = plan(row("study-2", 20, 31), carried = mapOf("study-1" to CarriedWork("함수", 30)))
        assertEquals(61, overall(replanned).minutes)
        assertEquals(49, overall(replanned).progress)
    }

    @Test fun aCarriedOnlyTopicIsListedAfterTheCurrentTopics() {
        val statistics = PlanStats.of(
            plan(row("study-5", 20, 30, "차트"), carried = mapOf("study-1" to CarriedWork("함수", 30), "study-2" to CarriedWork("", 10))),
            today,
        )
        assertEquals(listOf("차트", "함수", "학습 일정"), statistics.topics.map { it.name })
        assertEquals(30, statistics.topic("함수")!!.progress.minutes)
        assertEquals(100, statistics.topic("함수")!!.progress.progress)
        assertEquals(0, statistics.topic("함수")!!.progress.studies.size)
        assertEquals(10, statistics.topic("학습 일정")!!.progress.minutes)
    }

    @Test fun topicsAddUpToTheOverallFigures() {
        val statistics = PlanStats.of(
            plan(
                row("study-1", 15, 60, "함수"), row("study-2", 16, 45, "차트"), row("study-3", 20, 30, "함수"),
                reports = mapOf("study-1" to partly50, "study-2" to done),
                carried = mapOf("study-7" to CarriedWork("차트", 20), "study-8" to CarriedWork("서식", 10)),
                links = mapOf("study-3" to FollowUpLink("study-1", 30)),
            ),
            today,
        )
        assertEquals(statistics.overall.minutes, statistics.topics.sumOf { it.progress.minutes })
        assertEquals(statistics.overall.completedMinutes, statistics.topics.sumOf { it.progress.completedMinutes }, 1e-9)
        assertEquals(statistics.overall.expectedMinutes, statistics.topics.sumOf { it.progress.expectedMinutes })
        assertEquals(statistics.overall.carriedMinutes, statistics.topics.sumOf { it.progress.carriedMinutes })
    }

    @Test fun countsStayPerCurrentRow() {
        val progress = overall(plan(row("study-1", 15, 60), row("study-2", 17, 60), reports = mapOf("study-1" to done),
            carried = mapOf("study-7" to CarriedWork("함수", 20))))
        assertEquals(2, progress.studies.size)
        assertEquals(1, progress.done)
        assertEquals(1, progress.count(null))
    }

    @Test fun combinedSumsPlansAndKeepsEachStudysPlan() {
        val first = plan(row("study-1", 15, 60), reports = mapOf("study-1" to done), ordinal = 1)
        val second = plan(row("study-1", 17, 60), carried = mapOf("study-9" to CarriedWork("함수", 20)), ordinal = 2)
            .copy(name = "두 번째")
        val combined = PlanStats.combined(listOf(first, second), today)
        assertEquals(140, combined.progress.minutes)
        assertEquals(80.0, combined.progress.completedMinutes, 0.0)
        assertEquals(80, combined.progress.expectedMinutes)
        assertEquals(listOf(1, 2), combined.entries.map { it.planOrdinal })
        assertEquals(listOf("계획 1", "두 번째"), combined.entries.map { it.planName })
        assertEquals(2, combined.progress.studies.size)
        assertTrue(PlanStats.combined(emptyList(), today).entries.isEmpty())
        assertEquals(0, PlanStats.combined(emptyList(), today).progress.progress)
    }
}
