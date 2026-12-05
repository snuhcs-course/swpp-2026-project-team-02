package com.swpp.licenseplanner.ui

import com.swpp.licenseplanner.data.PlanEditSource
import com.swpp.licenseplanner.domain.StudyAvailability
import com.swpp.licenseplanner.domain.Weekday
import com.swpp.licenseplanner.domain.WindowSpec
import com.swpp.licenseplanner.ui.screens.studyTimeDoneMessage
import com.swpp.licenseplanner.ui.screens.studyTimeImpactText
import com.swpp.licenseplanner.ui.screens.studyTimeOverrideNotice
import com.swpp.licenseplanner.ui.screens.studyTimePreviewSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class StudyTimeCopyTest {
    @Test fun previewSummaryNamesTheMovedAndPlacedSessions() {
        assertEquals("새 공부 시간에 맞지 않는 일정 2개를 다시 배치해요.", studyTimePreviewSummary(2, 2))
        assertEquals("새 공부 시간에 맞지 않는 일정 2개를 일정 3개로 다시 배치해요.", studyTimePreviewSummary(2, 3))
    }

    @Test fun doneMessageNamesTheMovedSessionsOrSaysNoneMoved() {
        assertEquals("공부 시간을 바꾸고 일정 2개를 다시 배치했어요.", studyTimeDoneMessage(2))
        assertEquals("공부 시간을 바꿨어요. 옮긴 일정은 없어요.", studyTimeDoneMessage(0))
    }

    @Test fun editorTextFollowsTheImpact() {
        val week = mapOf(Weekday.MONDAY to listOf(WindowSpec(LocalTime.of(18, 0), 60)))
        val sources = listOf(PlanEditSource("study-1", 60), PlanEditSource("study-2", 30))
        assertEquals("지금 공부 시간과 같아요.", studyTimeImpactText(StudyTimeImpact.Unchanged))
        assertEquals("안 돼요", studyTimeImpactText(StudyTimeImpact.Invalid("안 돼요")))
        assertEquals("새 공부 시간에 맞지 않는 일정 2개가 있어요. 확인하면 다시 배치한 변경 예정을 달력에서 먼저 보여드려요.",
            studyTimeImpactText(StudyTimeImpact.Ready(StudyAvailability(week), sources)))
        assertEquals("맞지 않게 되는 일정이 없어요. 확인하면 새 공부 시간을 바로 저장해요.",
            studyTimeImpactText(StudyTimeImpact.Ready(StudyAvailability(week), emptyList())))
    }

    @Test fun overrideNoticeCountsOnlyWeeksThatStillApply() {
        val today = LocalDate.of(2026, 11, 18)
        val week = mapOf(Weekday.MONDAY to listOf(WindowSpec(LocalTime.of(18, 0), 60)))
        assertNull(studyTimeOverrideNotice(emptyMap(), today))
        assertNull(studyTimeOverrideNotice(mapOf(LocalDate.of(2026, 11, 9) to week), today))
        val notice = studyTimeOverrideNotice(mapOf(LocalDate.of(2026, 11, 16) to week, LocalDate.of(2026, 12, 7) to emptyMap()), today)
        assertEquals("따로 공부 시간을 정한 주 2개는 그 시간을 그대로 써요. 여기서 바꾸는 시간은 나머지 주에 적용돼요.", notice)
    }
}
