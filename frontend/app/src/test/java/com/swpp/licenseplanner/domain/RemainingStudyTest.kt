package com.swpp.licenseplanner.domain

import com.swpp.licenseplanner.data.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime

internal object RemainingStudyFixtures {
    val now: LocalDateTime = LocalDateTime.of(2026, 11, 16, 17, 0)
    val original = StudyPlanRequest(Certifications.all.first().id, "2026/11/09/00/00", "2026/11/30/00/00", "beginner",
        AssessmentResults(Certifications.all.first().id, emptyList()), 7,
        Weekday.entries.associate { it.key to listOf(TimeWindow("18:00", durationMinutes = 240)) })
    fun row(id: Int, start: String = "2026/11/16/18/00", end: String = "2026/11/16/19/00") =
        ScheduleRow("study-$id", start, end, "함수, \"복습\"\n다음")
    fun plan(demo: Boolean = true): SessionPlan {
        val rows = (1..4).map { row(it, "2026/11/${11 + it}/18/00", "2026/11/${11 + it}/19/00") }
        return SessionPlan.register(1, original, StudyPlanResponse(rows, scheduleCsvFile = if (demo) null else "plans/a.csv"), demo).copy(
            checkIns = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Done, 100),
                "study-2" to StudyCheckIn(StudyCheckInStatus.Partly, 34),
                "study-3" to StudyCheckIn(StudyCheckInStatus.Missed, 0)))
    }
}

class RemainingStudyTest {
    private val fixture = RemainingStudyFixtures

    @Test fun countsStatusesAndPercentsAndRetainsWholeMaps() {
        val source = fixture.plan().copy(keptConflicts = mapOf("study-90" to setOf("a".repeat(64))))
        val work = RemainingStudy.calculate(source)
        assertEquals(listOf(0, 40, 60, 60), work.contributions.map { it.remainingMinutes })
        assertEquals(160L, work.totalMinutes)
        assertEquals(listOf("study-91", "study-92", "study-4"), work.instructions.map { it.replacementScheduleId })
        assertEquals(3, source.checkIns.size)
        assertEquals(setOf("study-90"), source.keptConflicts.keys)
        assertEquals(work, RemainingStudy.calculate(source.copy(ordinal = 2)))
    }

    @Test fun newIdsAvoidReportsKeptAsMinutesAndAReloadStillRestoresTheOriginalRow() {
        val source = fixture.plan().copy(legacyReportMinutes = mapOf("study-90" to 20))
        val work = RemainingStudy.calculate(source)
        assertEquals(listOf("study-91", "study-92", "study-4"), work.instructions.map { it.replacementScheduleId })

        val rows = RemainingStudy.place(source, work, fixture.now.plusMinutes(1), fixture.now)!!
        val accepted = source.copy(current = StudyPlanResponse(rows)).withRestoredLegacyReports()
        assertEquals(mapOf("study-90" to 20), accepted.legacyReportMinutes)
        assertNull(accepted.checkInFor("study-91"))
        assertNull(accepted.checkInFor("study-90"))

        val restoredRow = fixture.row(90, "2026/11/30/18/00", "2026/11/30/18/40")
        val reloaded = accepted.copy(current = StudyPlanResponse(rows + restoredRow)).withRestoredLegacyReports()
        assertEquals(StudyCheckIn(StudyCheckInStatus.Partly, 50), reloaded.checkInFor("study-90"))
        assertNull(reloaded.checkInFor("study-91"))
        assertTrue(reloaded.legacyReportMinutes.isEmpty())
    }

    @Test fun eachStatusContributesItsOwnRemainder() {
        val source = fixture.plan().copy(checkIns = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Done, 100),
            "study-2" to StudyCheckIn(StudyCheckInStatus.Partly, 25), "study-3" to StudyCheckIn(StudyCheckInStatus.Missed, 0)))
        val work = RemainingStudy.calculate(source)
        assertEquals(listOf(0, 45, 60, 60), work.contributions.map { it.remainingMinutes })
        assertEquals(165L, work.totalMinutes)
    }

    @Test fun partialRemainderRoundsUpWithoutChangingTheReport() {
        val report = StudyCheckIn(StudyCheckInStatus.Partly, 33)
        val source = unreported(fixture.row(1, "2026/11/16/18/00", "2026/11/16/18/45")).copy(checkIns = mapOf("study-1" to report))
        assertEquals(31, RemainingStudy.calculate(source).contributions.single().remainingMinutes)
        assertEquals(report, source.checkIns.getValue("study-1"))
    }

    @Test fun convertedOvertimeReportsStillLeaveADurationBasedRemainder() {
        val short = StudyCheckIn.partlyFromMinutes(75, 60)
        val long = StudyCheckIn.partlyFromMinutes(150, 120)
        assertEquals(StudyCheckIn(StudyCheckInStatus.Partly, 99), short)
        assertEquals(StudyCheckIn(StudyCheckInStatus.Partly, 99), long)
        val source = unreported(fixture.row(1), fixture.row(2, "2026/11/17/18/00", "2026/11/17/19/00"), fixture.row(3, "2026/11/18/18/00", "2026/11/18/20/00"))
            .copy(checkIns = mapOf("study-2" to short, "study-3" to long))
        val work = RemainingStudy.calculate(source)
        assertEquals(listOf(60, 1, 2), work.contributions.map { it.remainingMinutes })
        val placed = RemainingStudy.place(source, work, fixture.now.plusMinutes(1), fixture.now)!!
        assertEquals(3, placed.size)
        assertEquals(listOf(1L, 2L, 60L), placed.map { java.time.Duration.between(WireDateTime.parseOrNull(it.startDate), WireDateTime.parseOrNull(it.endDate)).toMinutes() }.sorted())
    }

    @Test fun partialRemainderIsCountedOnceAcrossTwoReplansAndALaterReport() {
        val source = unreported(fixture.row(1)).copy(checkIns = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Partly, 25)))
        val first = RemainingStudy.calculate(source)
        assertEquals(45L, first.totalMinutes)
        val accepted = source.copy(current = StudyPlanResponse(RemainingStudy.place(source, first, fixture.now.plusMinutes(1), fixture.now)!!))
        val remainder = first.instructions.single().replacementScheduleId
        val second = RemainingStudy.calculate(accepted)
        assertEquals(listOf(remainder), second.contributions.map { it.source.scheduleId })
        assertEquals(45L, second.totalMinutes)
        assertEquals(StudyCheckIn(StudyCheckInStatus.Partly, 25), accepted.checkIns["study-1"])
        val reported = accepted.withCheckIn(remainder, StudyCheckIn(StudyCheckInStatus.Partly, 20))!!
        assertEquals(36L, RemainingStudy.calculate(reported).totalMinutes)
        assertEquals(StudyCheckIn(StudyCheckInStatus.Partly, 25), reported.checkIns["study-1"])
    }

    @Test fun overdueInProgressAndFutureUnreportedRowsAreIncludedButExternalAndAbsentReportsAreNot() {
        val rows = listOf(fixture.row(1, "2026/11/09/18/00", "2026/11/09/19/00"),
            fixture.row(2, "2026/11/16/16/30", "2026/11/16/17/30"), fixture.row(3, "2026/11/20/18/00", "2026/11/20/19/00"),
            fixture.row(4).copy(scheduleId = "external-1"))
        val source = fixture.plan().copy(current = StudyPlanResponse(rows), checkIns = mapOf("study-80" to StudyCheckIn(StudyCheckInStatus.Partly, 20)))
        assertEquals(listOf(60, 60, 60), RemainingStudy.calculate(source).contributions.map { it.remainingMinutes })
        assertEquals(180L, RemainingStudy.calculate(source).totalMinutes)
        assertEquals(setOf("study-80"), source.checkIns.keys)
    }

    @Test fun secondReplanSubtractsOnlyANewRemainderReport() {
        val source = fixture.plan()
        val first = RemainingStudy.calculate(source)
        val rows = RemainingStudy.place(source, first, fixture.now.plusMinutes(1), fixture.now)!!
        val accepted = source.copy(current = StudyPlanResponse(rows))
        assertEquals(160L, RemainingStudy.calculate(accepted).totalMinutes)
        val remainder = first.instructions.first().replacementScheduleId
        assertNull(accepted.checkInFor(remainder))
        val reported = accepted.withCheckIn(remainder, StudyCheckIn(StudyCheckInStatus.Partly, 38))!!
        val second = RemainingStudy.calculate(reported)
        assertEquals(145L, second.totalMinutes)
        assertEquals(25, second.contributions.single { it.source.scheduleId == remainder }.remainingMinutes)
        assertTrue(second.instructions.filter { it.scheduleId == remainder }.all { it.replacementScheduleId !in reported.checkIns })
        assertEquals(source.checkIns, accepted.checkIns)
    }

    @Test fun sortingUsesNumericSuffixForSimultaneousSourcesAndAvoidsHistoricalReports() {
        val source = fixture.plan().copy(current = StudyPlanResponse(listOf(fixture.row(10), fixture.row(2))),
            checkIns = mapOf("study-2" to StudyCheckIn(StudyCheckInStatus.Missed, 0), "study-80" to StudyCheckIn(StudyCheckInStatus.Done, 100)))
        assertEquals(listOf("study-2", "study-10"), RemainingStudy.calculate(source).contributions.map { it.source.scheduleId })
        assertEquals("study-81", RemainingStudy.calculate(source).instructions.first().replacementScheduleId)
    }

    @Test fun refusesUnrepresentableDurationAndExhaustedIds() {
        val source = fixture.plan()
        for (bad in listOf(source.copy(keptConflicts = mapOf("study-${Long.MAX_VALUE}" to setOf("a".repeat(64)))),
            source.copy(current = StudyPlanResponse(listOf(fixture.row(1, "0001/01/01/00/00", "9999/01/01/00/00")))))) {
            assertTrue(runCatching { RemainingStudy.calculate(bad) }.isFailure)
        }
    }

    private fun external(id: Int, start: String, end: String) = ScheduleRow("external-$id", start, end, "")
    private fun unreported(vararg rows: ScheduleRow, exam: String = fixture.original.examDate) =
        SessionPlan.register(1, fixture.original.copy(examDate = exam), StudyPlanResponse(rows.toList()), true)
    private fun placeAll(source: SessionPlan, now: LocalDateTime = fixture.now) =
        RemainingStudy.place(source, RemainingStudy.calculate(source), now.plusMinutes(1), now)

    @Test fun shortRemainderSkipsAnIsolatedGapAndJoinsAnEarlierPlacement() {
        val source = unreported(fixture.row(1, "2026/11/12/18/00", "2026/11/12/19/00"),
            fixture.row(2, "2026/11/12/19/00", "2026/11/12/19/20"),
            external(1, "2026/11/16/18/00", "2026/11/16/18/20"), external(2, "2026/11/16/18/40", "2026/11/16/22/00"))
        val placed = placeAll(source)!!.associateBy { it.scheduleId }
        // Monday's 18:20–18:40 gap would be a 20-minute session; Tuesday's placement can be joined.
        assertEquals("2026/11/17/18/00" to "2026/11/17/19/00", placed.getValue("study-1").let { it.startDate to it.endDate })
        assertEquals("2026/11/17/19/00" to "2026/11/17/19/20", placed.getValue("study-2").let { it.startDate to it.endDate })
    }

    @Test fun shortRemainderWithNowhereToJoinDoesNotFit() {
        val source = unreported(fixture.row(1, "2026/11/12/18/00", "2026/11/12/18/20"),
            external(1, "2026/11/16/18/20", "2026/11/16/22/00"), exam = "2026/11/17/00/00")
        assertNull(placeAll(source))
    }

    @Test fun removingASourceMayNotLeaveALaterSessionShort() {
        val now = LocalDateTime.of(2026, 11, 16, 18, 1)
        val rows = arrayOf(fixture.row(1, "2026/11/16/18/00", "2026/11/16/18/40"),
            fixture.row(2, "2026/11/16/18/40", "2026/11/16/18/55"))
        val done = mapOf("study-2" to StudyCheckIn(StudyCheckInStatus.Done, 100))
        // Rejoining the 15-minute study-2 keeps one 55-minute session.
        val rejoined = placeAll(unreported(*rows).copy(checkIns = done), now)!!.single { it.scheduleId == "study-1" }
        assertEquals("2026/11/16/18/55" to "2026/11/16/19/35", rejoined.startDate to rejoined.endDate)
        // With study-2 boxed in, every placement would leave it as a 15-minute session.
        val boxed = unreported(*rows, external(1, "2026/11/16/18/55", "2026/11/16/19/30")).copy(checkIns = done)
        assertNull(placeAll(boxed, now))
    }

    private fun withLinks(links: Map<String, FollowUpLink>, vararg rows: ScheduleRow, reports: Map<String, StudyCheckIn> = emptyMap()) =
        unreported(*rows).copy(checkIns = reports, followUps = links)

    @Test fun aSourceCoveredByItsFollowUpHasNothingLeftToPlan() {
        val source = withLinks(mapOf("study-2" to FollowUpLink("study-1", 30)),
            fixture.row(1, "2026/11/16/18/00", "2026/11/16/19/00"), fixture.row(2, "2026/11/17/18/00", "2026/11/17/18/30"),
            reports = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Partly, 50)))
        val work = RemainingStudy.calculate(source)
        assertEquals(listOf(0, 30), work.contributions.map { it.remainingMinutes })
        assertEquals(30L, work.totalMinutes)
        assertEquals(listOf("study-2"), work.instructions.map { it.scheduleId })
        assertEquals("study-1", work.contributions.first().replacementId)
        assertEquals(0, RemainingStudy.calculate(source, "study-1").contributions.single().remainingMinutes)
    }

    @Test fun aShorterFollowUpLeavesTheRestOfTheSource() {
        val report = StudyCheckIn(StudyCheckInStatus.Partly, 50)
        val source = withLinks(mapOf("study-2" to FollowUpLink("study-1", 20)),
            fixture.row(1, "2026/11/16/18/00", "2026/11/16/19/00"), fixture.row(2, "2026/11/17/18/00", "2026/11/17/18/20"),
            reports = mapOf("study-1" to report))
        val contribution = RemainingStudy.calculate(source, "study-1").contributions.single()
        assertEquals(10, contribution.remainingMinutes)
        assertEquals("study-3", contribution.replacementId)
    }

    @Test fun linkedMinutesComeOffAnUnreportedSourceWithoutChangingItsId() {
        val source = withLinks(mapOf("study-2" to FollowUpLink("study-1", 25)), fixture.row(1))
        val contribution = RemainingStudy.calculate(source).contributions.single()
        assertEquals(35, contribution.remainingMinutes)
        assertEquals("study-1", contribution.replacementId)
    }

    @Test fun aLinkStillCountsWhenItsFollowUpRowIsGoneAndIgnoresPendingAdditions() {
        val rows = arrayOf(fixture.row(1))
        val reports = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Missed, 0))
        fun remaining(link: FollowUpLink) = RemainingStudy.calculate(withLinks(mapOf("study-9" to link), *rows, reports = reports))
            .contributions.single().remainingMinutes
        assertEquals(30, remaining(FollowUpLink("study-1", 30)))
        assertEquals(30, remaining(FollowUpLink("study-1", 30, FollowUpPending.DELETE)))
        assertEquals(60, remaining(FollowUpLink("study-1", 30, FollowUpPending.ADD)))
        assertEquals(0, remaining(FollowUpLink("study-1", 90)))
    }

    @Test fun aLinkWhoseSourceIsNotShownChangesNothing() {
        val source = withLinks(mapOf("study-2" to FollowUpLink("study-7", 30)), fixture.row(1), fixture.row(2, "2026/11/17/18/00", "2026/11/17/19/00"))
        assertEquals(listOf(60, 60), RemainingStudy.calculate(source).contributions.map { it.remainingMinutes })
    }

    @Test fun aFreshIdNeverRepeatsAnIdThatALinkOrCarriedEntryStillNames() {
        val reports = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Missed, 0))
        // The follow-up study-9 was the highest ID; a reload dropped its row while the source stays.
        val dropped = withLinks(mapOf("study-9" to FollowUpLink("study-1", 20)), fixture.row(1), reports = reports)
        assertEquals(9L, dropped.highestReservedStudyNumber())
        assertEquals(10, com.swpp.licenseplanner.data.highestReservedStudyId(dropped) + 1)
        assertEquals("study-10", RemainingStudy.calculate(dropped).contributions.single().replacementId)
        assertEquals("study-10", Reassessment.firstNewStudyId(dropped))
        assertEquals("study-10", com.swpp.licenseplanner.data.ReassessmentInput(dropped, emptyList(), emptyMap(),
            LocalDateTime.of(2026, 11, 16, 12, 0)).firstNewStudyId)

        // A source that is no longer shown still reserves its ID, as does a carried entry.
        val sourceGone = withLinks(mapOf("study-3" to FollowUpLink("study-12", 20)), fixture.row(3))
            .copy(carriedWork = mapOf("study-15" to CarriedWork("함수", 10)))
        assertEquals(15L, sourceGone.highestReservedStudyNumber())
        assertEquals("study-16", Reassessment.firstNewStudyId(sourceGone))
        assertEquals(0L, unreported().highestReservedStudyNumber())
    }
}
