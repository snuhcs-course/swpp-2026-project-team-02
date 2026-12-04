package com.swpp.licenseplanner.domain

import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SessionPlanTest {
    private val today = LocalDate.of(2026, 11, 16)

    private fun report(percent: Int) = StudyCheckIn(StudyCheckIn.statusFor(percent), percent)

    /** A study row on [day] of November 2026 starting at 09:00 and lasting [minutes]. */
    private fun row(id: String, day: Int, minutes: Int, topic: String = "함수"): ScheduleRow {
        val end = 9 * 60 + minutes
        return ScheduleRow(id, "2026/11/%02d/09/00".format(day), "2026/11/%02d/%02d/%02d".format(day, end / 60, end % 60), topic)
    }

    private fun plan(
        vararg rows: ScheduleRow,
        reports: Map<String, Int> = emptyMap(),
        carried: Map<String, CarriedWork> = emptyMap(),
        links: Map<String, FollowUpLink> = emptyMap(),
    ) = SessionPlan.register(1, RemainingStudyFixtures.original, StudyPlanResponse(rows.toList()), true)
        .copy(checkIns = reports.mapValues { report(it.value) }, carriedWork = carried, followUps = links)

    private fun progress(plan: SessionPlan) = PlanStats.of(plan, today).overall

    private fun assertTotals(plan: SessionPlan, minutes: Long, credited: Double) {
        val overall = progress(plan)
        assertEquals(minutes, overall.minutes)
        assertEquals(credited, overall.completedMinutes, 1e-9)
    }

    private fun link(source: String, minutes: Int, pending: FollowUpPending = FollowUpPending.NONE) = FollowUpLink(source, minutes, pending)

    @Test fun aRemovedReportedRowCarriesItsFlooredCredit() {
        val before = plan(row("study-1", 15, 60), reports = mapOf("study-1" to 50))
        val after = before.withRows(listOf(row("study-2", 20, 30)))
        assertEquals(mapOf("study-1" to CarriedWork("함수", 30)), after.carriedWork)
        assertTotals(after, 60, 30.0)
        assertEquals(50, progress(after).progress)
        val finished = after.copy(checkIns = mapOf("study-2" to report(100)))
        assertEquals(100, progress(finished).progress)
    }

    @Test fun removedRowsWithoutProgressCarryNothing() {
        val before = plan(row("study-1", 15, 60), row("study-2", 16, 60), reports = mapOf("study-2" to 0))
        val after = before.withRows(listOf(row("study-3", 20, 120)))
        assertTrue(after.carriedWork.isEmpty())
        assertTotals(after, 120, 0.0)
    }

    @Test fun carriedMinutesAreCappedByTheRowsWorkload() {
        val before = plan(row("study-1", 15, 60), row("study-2", 16, 20), reports = mapOf("study-1" to 90),
            links = mapOf("study-2" to link("study-1", 30)))
        val after = before.withRows(listOf(row("study-2", 16, 20)))
        assertEquals(30, after.carriedWork.getValue("study-1").minutes)
    }

    @Test fun twoReplansKeepWorkloadAndCredit() {
        val first = plan(row("study-1", 15, 60), reports = mapOf("study-1" to 50)).withRows(listOf(row("study-2", 20, 30)))
        val reported = first.copy(checkIns = mapOf("study-2" to report(20)))
        assertTotals(reported, 60, 36.0)
        val second = reported.withRows(listOf(row("study-3", 20, 24)))
        assertEquals(setOf("study-1", "study-2"), second.carriedWork.keys)
        assertEquals(6, second.carriedWork.getValue("study-2").minutes)
        assertTotals(second, 60, 36.0)
        assertEquals(60, progress(second).progress)
    }

    @Test fun anOddRemainderKeepsTotalsExactAcrossReplans() {
        var plan = plan(row("study-1", 15, 82), reports = mapOf("study-1" to 50))
        plan = plan.withRows(listOf(row("study-2", 20, 41)))
        assertTotals(plan, 82, 41.0)
        plan = plan.copy(checkIns = mapOf("study-2" to report(50))).withRows(listOf(row("study-3", 20, 21)))
        assertTotals(plan, 82, 61.0)
        plan = plan.copy(checkIns = mapOf("study-3" to report(50))).withRows(listOf(row("study-4", 20, 11)))
        assertTotals(plan, 82, 71.0)
    }

    @Test fun aRoundedRowLosesLessThanOneMinutePerReplacement() {
        val reported = plan(row("study-1", 15, 61), reports = mapOf("study-1" to 50))
        assertEquals(50, progress(reported).progress)
        val first = reported.withRows(listOf(row("study-2", 20, 31)))
        assertTotals(first, 61, 30.0)
        assertEquals(49, progress(first).progress)
        val second = first.copy(checkIns = mapOf("study-2" to report(50))).withRows(listOf(row("study-3", 20, 16)))
        assertEquals(30, second.carriedWork.getValue("study-1").minutes)
        assertEquals(15, second.carriedWork.getValue("study-2").minutes)
        assertTotals(second, 61, 45.0)
    }

    @Test fun aRemainderAsOneOrSeveralRowsKeepsTheTotal() {
        val before = plan(row("study-1", 15, 120), reports = mapOf("study-1" to 50))
        val split = before.withRows(listOf(row("study-2", 20, 30), row("study-3", 21, 30)))
        assertEquals(60, split.carriedWork.getValue("study-1").minutes)
        assertTotals(split, 120, 60.0)
        val single = plan(row("study-1", 15, 60), reports = mapOf("study-1" to 50)).withRows(listOf(row("study-2", 20, 30)))
        assertTotals(single, 60, 30.0)
    }

    @Test fun rowsThatStayKeepTheirReportsAndEverythingElse() {
        val before = plan(row("study-1", 15, 60), row("study-2", 16, 60), reports = mapOf("study-1" to 50),
            links = mapOf("study-2" to link("study-1", 20)))
        val moved = before.withRows(listOf(row("study-1", 22, 60), row("study-2", 23, 60)))
        assertEquals(before.checkIns, moved.checkIns)
        assertEquals(before.followUps, moved.followUps)
        assertTrue(moved.carriedWork.isEmpty())
        assertEquals(progress(before).minutes, progress(moved).minutes)
        assertEquals(progress(before).completedMinutes, progress(moved).completedMinutes, 0.0)
        assertEquals(before, before.withRows(before.current.schedules))
    }

    @Test fun aWholeResponseKeepsItsOtherFieldsAndExternalRowsAreIgnored() {
        val before = plan(row("study-1", 15, 60), ScheduleRow("external-1", "2026/11/15/12/00", "2026/11/15/13/00", "수업"),
            reports = mapOf("study-1" to 50))
        val response = StudyPlanResponse(listOf(ScheduleRow("external-1", "2026/11/15/12/00", "2026/11/15/13/00", "수업"),
            row("study-2", 20, 30)), scheduleCsvFile = "plan.csv")
        val after = before.withRows(response)
        assertEquals("plan.csv", after.current.scheduleCsvFile)
        assertEquals(setOf("study-1"), after.carriedWork.keys)
    }

    @Test fun aCarriedEntryIsDroppedWhenItsRowIsShownAgain() {
        val before = plan(row("study-2", 20, 30), carried = mapOf("study-1" to CarriedWork("함수", 30)),
            reports = mapOf("study-1" to 50))
        val after = before.withRows(listOf(row("study-1", 15, 60), row("study-2", 20, 30)))
        assertTrue(after.carriedWork.isEmpty())
        assertTotals(after, 90, 30.0)
    }

    @Test fun aReloadThatDropsAndRestoresARowCountsItOnce() {
        val shown = plan(row("study-1", 15, 60), row("study-2", 16, 60), reports = mapOf("study-1" to 50))
        val dropped = shown.withRows(listOf(row("study-2", 16, 60)))
        assertTotals(dropped, 90, 30.0)
        val restored = dropped.withRows(shown.current.schedules)
        assertTrue(restored.carriedWork.isEmpty())
        assertTotals(restored, 120, 30.0)
        assertEquals(progress(shown).progress, progress(restored).progress)
    }

    @Test fun deletingARowKeepsOnlyCreditedMinutes() {
        val reported = plan(row("study-1", 15, 60), row("study-2", 16, 60), reports = mapOf("study-1" to 50))
        val afterReported = reported.withRows(listOf(row("study-2", 16, 60)), deleted = setOf("study-1"))
        assertEquals(30, afterReported.carriedWork.getValue("study-1").minutes)
        assertTotals(afterReported, 90, 30.0)
        val unreported = plan(row("study-1", 15, 60), row("study-2", 16, 60))
        val afterUnreported = unreported.withRows(listOf(row("study-2", 16, 60)), deleted = setOf("study-1"))
        assertTrue(afterUnreported.carriedWork.isEmpty())
        assertTotals(afterUnreported, 60, 0.0)
    }

    @Test fun replacingAReportedFollowUpKeepsTheSourceReduced() {
        val before = plan(row("study-1", 15, 60), row("study-2", 16, 30), reports = mapOf("study-1" to 50, "study-2" to 50),
            links = mapOf("study-2" to link("study-1", 30)))
        assertTotals(before, 60, 45.0)
        val after = before.withRows(listOf(row("study-1", 15, 60), row("study-3", 20, 15)))
        assertEquals(15, after.carriedWork.getValue("study-2").minutes)
        assertEquals(link("study-1", 30), after.followUps.getValue("study-2"))
        assertTotals(after, 60, 45.0)
        assertEquals(75, progress(after).progress)
        assertEquals(0, StudyMinutes.remaining(60, 50, 30))
    }

    @Test fun replacingAnUnreportedFollowUpKeepsTotalsAndItsReservedId() {
        val before = plan(row("study-1", 15, 60), row("study-2", 16, 30), reports = mapOf("study-1" to 50),
            links = mapOf("study-2" to link("study-1", 30)))
        assertTotals(before, 60, 30.0)
        val replaced = before.withRows(listOf(row("study-1", 15, 60), row("study-3", 20, 30)))
        assertTrue(replaced.carriedWork.isEmpty())
        assertTrue("study-2" in replaced.followUps)
        assertTotals(replaced, 60, 30.0)
        val again = replaced.withRows(listOf(row("study-1", 15, 60), row("study-4", 21, 30)))
        assertEquals(replaced.followUps, again.followUps)
        assertTotals(again, 60, 30.0)
        val pieces = replaced.withRows(listOf(row("study-1", 15, 60), row("study-5", 20, 15), row("study-6", 21, 15)))
        assertTotals(pieces, 60, 30.0)
    }

    @Test fun aFollowUpReplacedByLongPiecesKeepsItsCredit() {
        val before = plan(row("study-1", 15, 60), row("study-2", 16, 120), reports = mapOf("study-1" to 50, "study-2" to 50),
            links = mapOf("study-2" to link("study-1", 30)))
        assertTotals(before, 150, 90.0)
        val after = before.withRows(listOf(row("study-1", 15, 60), row("study-3", 20, 30), row("study-4", 21, 30)))
        assertEquals(60, after.carriedWork.getValue("study-2").minutes)
        assertTotals(after, 150, 90.0)
    }

    @Test fun deletingAReportedFollowUpReturnsTheUncreditedPartToItsSource() {
        val before = plan(row("study-1", 15, 60), row("study-2", 16, 30), reports = mapOf("study-1" to 50, "study-2" to 50),
            links = mapOf("study-2" to link("study-1", 30)))
        val after = before.withRows(listOf(row("study-1", 15, 60)), deleted = setOf("study-2"))
        assertEquals(15, after.carriedWork.getValue("study-2").minutes)
        assertEquals(link("study-1", 15), after.followUps.getValue("study-2"))
        assertTotals(after, 60, 45.0)
        assertEquals(15, StudyMinutes.remaining(60, 50, after.followUps.getValue("study-2").minutes))
    }

    @Test fun deletingAnUnreportedFollowUpRemovesItsLink() {
        val before = plan(row("study-1", 15, 60), row("study-2", 16, 30), reports = mapOf("study-1" to 50),
            links = mapOf("study-2" to link("study-1", 30)))
        val after = before.withRows(listOf(row("study-1", 15, 60)), deleted = setOf("study-2"))
        assertTrue(after.followUps.isEmpty())
        assertTotals(after, 60, 30.0)
        assertEquals(30, StudyMinutes.remaining(60, 50, 0))
    }

    @Test fun aReloadThatDropsAndRestoresAFollowUpChangesNothingAfterward() {
        val shown = plan(row("study-1", 15, 60), row("study-2", 16, 20), reports = mapOf("study-1" to 50),
            links = mapOf("study-2" to link("study-1", 20)))
        val dropped = shown.withRows(listOf(row("study-1", 15, 60)))
        assertEquals(shown.followUps, dropped.followUps)
        assertTotals(dropped, 40, 30.0)
        val restored = dropped.withRows(shown.current.schedules)
        assertEquals(shown.followUps, restored.followUps)
        assertTotals(restored, 60, 30.0)
    }

    @Test fun aSourceRemovedWhileItsFollowUpStaysComesBackExactly() {
        val shown = plan(row("study-1", 15, 60), row("study-2", 16, 20), reports = mapOf("study-1" to 50),
            links = mapOf("study-2" to link("study-1", 20)))
        assertTotals(shown, 60, 30.0)
        val dropped = shown.withRows(listOf(row("study-2", 16, 20)))
        assertEquals(30, dropped.carriedWork.getValue("study-1").minutes)
        assertEquals(shown.followUps, dropped.followUps)
        assertTotals(dropped, 50, 30.0)
        val restored = dropped.withRows(shown.current.schedules)
        assertTrue(restored.carriedWork.isEmpty())
        assertTotals(restored, 60, 30.0)
        assertEquals(10, StudyMinutes.remaining(60, 50, restored.followUps.getValue("study-2").minutes))
    }

    @Test fun deletingASourceKeepsItsLinksDormantAndAReloadWithItChangesNothing() {
        val shown = plan(row("study-1", 15, 60), row("study-2", 16, 30), reports = mapOf("study-1" to 50),
            links = mapOf("study-2" to link("study-1", 30)))
        val deleted = shown.withRows(listOf(row("study-2", 16, 30)), deleted = setOf("study-1"))
        assertEquals(30, deleted.carriedWork.getValue("study-1").minutes)
        assertEquals(shown.followUps, deleted.followUps)
        assertTotals(deleted, 60, 30.0)
        val lostResponse = shown.withRows(listOf(row("study-2", 16, 30)))
        assertEquals(deleted, lostResponse)
        assertEquals(shown, shown.withRows(shown.current.schedules))
        val restored = deleted.withRows(shown.current.schedules)
        assertTrue(restored.carriedWork.isEmpty())
        assertTotals(restored, 60, 30.0)
    }

    @Test fun aPendingAdditionIsConfirmedWhenItsRowIsShownAndDroppedOtherwise() {
        val sent = plan(row("study-1", 15, 60), reports = mapOf("study-1" to 50),
            links = mapOf("study-2" to link("study-1", 30, FollowUpPending.ADD)))
        assertTotals(sent, 60, 30.0)
        val added = sent.withRows(listOf(row("study-1", 15, 60), row("study-2", 16, 30)))
        assertEquals(link("study-1", 30), added.followUps.getValue("study-2"))
        assertTotals(added, 60, 30.0)
        val absent = sent.withRows(listOf(row("study-1", 15, 60)))
        assertTrue(absent.followUps.isEmpty())
    }

    @Test fun aPendingAdditionDoesNotLowerTheCreditOfASourceThatLeaves() {
        val sent = plan(row("study-1", 15, 60), reports = mapOf("study-1" to 50),
            links = mapOf("study-2" to link("study-1", 30, FollowUpPending.ADD)))
        val dropped = sent.withRows(listOf(row("study-3", 20, 30)))
        assertEquals(30, dropped.carriedWork.getValue("study-1").minutes)
        assertTrue(dropped.followUps.isEmpty())
    }

    @Test fun aPendingDeletionIsReleasedWhenItsRowIsAbsentAndConfirmedWhenShown() {
        val unreported = plan(row("study-1", 15, 60), row("study-2", 16, 30), reports = mapOf("study-1" to 50),
            links = mapOf("study-2" to link("study-1", 30, FollowUpPending.DELETE)))
        assertTotals(unreported, 60, 30.0)
        assertTrue(unreported.withRows(listOf(row("study-1", 15, 60))).followUps.isEmpty())
        assertEquals(link("study-1", 30), unreported.withRows(unreported.current.schedules).followUps.getValue("study-2"))

        val credited = plan(row("study-1", 15, 60), row("study-2", 16, 30), reports = mapOf("study-1" to 50, "study-2" to 50),
            links = mapOf("study-2" to link("study-1", 30, FollowUpPending.DELETE)))
        val released = credited.withRows(listOf(row("study-1", 15, 60)))
        assertEquals(link("study-1", 15), released.followUps.getValue("study-2"))
        assertEquals(15, released.carriedWork.getValue("study-2").minutes)
        assertTotals(released, 60, 45.0)
    }

    @Test fun helperKeepsWorkloadExactForEveryDurationPercentAndLink() {
        for (scheduled in 1..120) for (percent in 1..99) {
            for (linked in setOf(0, 1, scheduled / 3, scheduled / 2, scheduled - 1, scheduled).filter { it in 0..scheduled }) {
                val workload = StudyMinutes.workload(scheduled, linked)
                val carried = StudyMinutes.carried(scheduled, percent, linked)
                val remaining = StudyMinutes.remaining(scheduled, percent, linked)
                assertEquals("$scheduled $percent $linked", workload, carried + remaining)
                assertTrue(carried <= StudyMinutes.credited(scheduled, percent))
            }
            assertEquals(((scheduled * (100 - percent) + 99) / 100), StudyMinutes.unfinished(scheduled, percent))
        }
        assertEquals(0, StudyMinutes.unfinished(30, 100))
        assertEquals(30, StudyMinutes.unfinished(30, 0))
    }

    @Test fun withRowsLeavesReportsRecoveryAndLegacyReportsAlone() {
        val before = plan(row("study-1", 15, 60), reports = mapOf("study-1" to 50))
            .copy(recovery = PlanRecovery.ReloadRequired, recoveryScheduleId = "study-1", legacyReportMinutes = mapOf("study-9" to 10))
        val after = before.withRows(listOf(row("study-2", 20, 30)))
        assertEquals(before.checkIns, after.checkIns)
        assertEquals(before.legacyReportMinutes, after.legacyReportMinutes)
        assertEquals(PlanRecovery.ReloadRequired, after.recovery)
        assertNull(after.checkInFor("study-1"))
        assertFalse(after.isStudy("study-1"))
    }
}
