package com.swpp.licenseplanner.ui.screens

import androidx.compose.ui.graphics.Color
import com.swpp.licenseplanner.domain.StudyCheckInStatus
import com.swpp.licenseplanner.ui.theme.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class ScheduleColorsTest {
    private val original = ScheduleColors.overrides
    @After fun restore() { ScheduleColors.replace(original) }

    @Test fun colorCodesAcceptOnlySixRgbDigitsAndKeepColorsOpaque() {
        assertEquals(0xFF48A66C, parseScheduleColor(" #48a66c "))
        assertEquals(0xFF000000, parseScheduleColor("000000"))
        for (invalid in listOf("#FFF", "#00FF0000", "#GG0000", "", "#1234567")) assertNull(parseScheduleColor(invalid))
    }

    @Test fun overridesReachCalendarInkChartsAndSpecialEventsAndResetExactly() {
        ScheduleColors.replace(emptyMap())
        val defaultInk = calendarStudyInk(StudyCheckInStatus.Done)
        val defaultPartly = CalendarStudyPartly
        ScheduleColors.replace(mapOf(ScheduleColor.Done to 0xFF7B61B5, ScheduleColor.Phone to 0xFF4285C5,
            ScheduleColor.Exam to 0xFF229A9B, ScheduleColor.Conflict to 0xFFE99341))
        assertEquals(Color(0xFF7B61B5), CalendarStudyDone)
        assertEquals(CalendarStudyDone, StudyState.Done.color)
        assertEquals(CalendarStudyDone, calendarStudyInk(StudyCheckInStatus.Done))
        assertNotEquals(calendarStudyInk(StudyCheckInStatus.Done), calendarStudyInk(StudyCheckInStatus.Done, true))
        assertEquals(defaultPartly, CalendarStudyPartly)
        assertEquals(Color(0xFF4285C5), CalendarPhoneFill)
        assertNotEquals(CalendarPhoneFill, CalendarPhoneStripe)
        assertEquals(Color(0xFF229A9B), CalendarExamInk)
        assertEquals(Color(0xFFE99341), CalendarWarning)
        ScheduleColors.replace(mapOf(ScheduleColor.Done to ScheduleColor.Done.defaultArgb))
        assertTrue(ScheduleColors.overrides.isEmpty())
        assertEquals(defaultInk, calendarStudyInk(StudyCheckInStatus.Done))
    }
}
