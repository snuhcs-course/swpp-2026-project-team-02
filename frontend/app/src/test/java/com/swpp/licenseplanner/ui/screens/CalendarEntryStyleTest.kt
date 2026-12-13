package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.domain.StudyCheckInStatus
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CalendarEntryStyleTest {
    private val start = LocalDateTime.of(2026, 12, 5, 18, 0)
    private val entry = CalendarEntry(1, "study-1", "공부", start, start.plusHours(1))

    @Test fun recordedPartialPercentageIsUsedWithoutFivePercentRounding() {
        for (percent in listOf(1, 23, 49, 76, 99)) {
            assertEquals(percent, entryProgressPercent(entry.copy(status = StudyCheckInStatus.Partly, percent = percent)))
        }
    }

    @Test fun doneFillsTheWholeChipAndMissedAndUnknownKeepAWhiteBackground() {
        assertEquals(100, entryProgressPercent(entry.copy(status = StudyCheckInStatus.Done, percent = 25)))
        assertEquals(0, entryProgressPercent(entry.copy(status = StudyCheckInStatus.Missed, percent = 25)))
        assertEquals(0, entryProgressPercent(entry.copy(percent = 25)))
        assertEquals(50, entryProgressPercent(entry.copy(status = StudyCheckInStatus.Partly)))
    }

    @Test fun eachStatusHasItsOwnInkAndPastRecordsUseDarkerInk() {
        val statuses = listOf(StudyCheckInStatus.Done, StudyCheckInStatus.Partly, StudyCheckInStatus.Missed, null)
        assertEquals(4, statuses.map { calendarStudyInk(it) }.toSet().size)
        for (status in statuses) assertNotEquals(calendarStudyInk(status), calendarStudyInk(status, past = true))
    }

    @Test fun aTitleThatOnlyFitsOneLineIsShownOnOneLineInsteadOfDisappearing() {
        assertEquals(1, fittingTitleLines(2) { lines -> lines == 1 })
        assertEquals(2, fittingTitleLines(2) { true })
        assertEquals(1, fittingTitleLines(2) { false })
        assertEquals(1, fittingTitleLines(0) { error("No complete line to measure") })
    }

    @Test fun theMostLinesThatFitAreUsedAndNoMoreThanAllowedAreTried() {
        val tried = mutableListOf<Int>()
        assertEquals(2, fittingTitleLines(3) { lines -> tried += lines; lines <= 2 })
        assertEquals(listOf(3, 2), tried)
    }
}
