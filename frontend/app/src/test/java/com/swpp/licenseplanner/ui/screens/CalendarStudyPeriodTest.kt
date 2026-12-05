package com.swpp.licenseplanner.ui.screens

import java.time.LocalDate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarStudyPeriodTest {
    private val today = LocalDate.of(2026, 12, 5)
    private val exam = LocalDate.of(2026, 12, 31)

    @Test fun movingUsesOnlyTheOwningPlansExamAndLeavingMoveRestoresTheLatestExam() {
        val earlier = today.plusDays(5)
        val exams = setOf(earlier, exam)
        assertTrue(isInStudyPeriod(exam, today, studyPeriodEnd(exams, false, earlier)))
        assertFalse(isInStudyPeriod(earlier.plusDays(1), today, studyPeriodEnd(exams, true, earlier)))
        assertTrue(isInStudyPeriod(earlier, today, studyPeriodEnd(exams, true, earlier)))
        assertTrue(isInStudyPeriod(exam, today, studyPeriodEnd(exams, false, null)))
        assertFalse(isInStudyPeriod(today, today, studyPeriodEnd(exams, true, null)))
    }

    @Test fun todayAndExamAreIncludedButYesterdayAndTheDayAfterExamAreMuted() {
        assertTrue(isInStudyPeriod(today, today, exam))
        assertTrue(isInStudyPeriod(exam, today, exam))
        assertFalse(isInStudyPeriod(today.minusDays(1), today, exam))
        assertFalse(isInStudyPeriod(exam.plusDays(1), today, exam))
    }

    @Test fun multipleActivePlansKeepThePeriodThroughTheLatestExam() {
        val firstExam = today.plusDays(5)
        val lastExam = listOf(firstExam, exam).maxOrNull()
        assertTrue(isInStudyPeriod(firstExam.plusDays(1), today, lastExam))
        assertTrue(isInStudyPeriod(exam, today, lastExam))
    }

    @Test fun missingOrExpiredExamsLeaveNoActivePeriodAndAnExamTodayStillIncludesToday() {
        assertFalse(isInStudyPeriod(today, today, null))
        assertFalse(isInStudyPeriod(today, today, today.minusDays(1)))
        assertTrue(isInStudyPeriod(today, today, today))
        assertFalse(isInStudyPeriod(today.plusDays(1), today, today))
    }
}
