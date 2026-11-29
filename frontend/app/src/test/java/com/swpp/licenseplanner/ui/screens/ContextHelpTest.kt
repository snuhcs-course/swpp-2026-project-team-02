package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.BuildConfig
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextHelpTest {
    @Test
    fun calendarHelpDescribesTheLegendPagingAndPlannerForThisBuild() {
        val body = ContextHelpTopic.CALENDAR.body
        assertTrue(body.contains("줄무늬 회색"))
        assertTrue(body.contains("달력의 빈 곳을 좌우로 밀면"))
        assertFalse(body.contains("일정을 끌어"))
        if (BuildConfig.DEMO_MODE) {
            assertTrue(body.contains("이 기기에서"))
            assertFalse(body.contains("서버에서 처리해요"))
        } else {
            assertTrue(body.contains("서버에서 처리해요"))
            assertFalse(body.contains("이 기기에서"))
        }
    }

    @Test
    fun adjustmentHelpNamesEveryAdjustmentActionAndNoPlanViewAction() {
        val body = ContextHelpTopic.ADJUSTMENT.body
        assertTrue(body.contains("시험일 전 가능한 시간으로 옮겨요"))
        assertTrue(body.contains("시간 직접 옮기기"))
        assertTrue(body.contains("캘린더에서 빈 시간 찾기"))
        assertFalse(body.contains("남은 공부 다시 계획하기"))
    }
}
