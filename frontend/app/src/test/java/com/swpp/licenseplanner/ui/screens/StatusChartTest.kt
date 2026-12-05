package com.swpp.licenseplanner.ui.screens

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StatusChartTest {
    private val quarters = StudyState.entries.associateWith { 1 }

    @Test fun coloredArcsFollowClockwiseDrawingOrder() {
        assertEquals(StudyState.Done, statusChartStateAt(Offset(109f, 33f), 142f, quarters))
        assertEquals(StudyState.Partly, statusChartStateAt(Offset(109f, 109f), 142f, quarters))
        assertEquals(StudyState.Missed, statusChartStateAt(Offset(33f, 109f), 142f, quarters))
        assertEquals(StudyState.Unknown, statusChartStateAt(Offset(33f, 33f), 142f, quarters))
    }

    @Test fun countsControlArcSizeAndEmptyStatusesHaveNoTapTarget() {
        val counts = mapOf(StudyState.Partly to 1, StudyState.Unknown to 3)
        assertEquals(StudyState.Partly, statusChartStateAt(Offset(109f, 33f), 142f, counts))
        assertEquals(StudyState.Unknown, statusChartStateAt(Offset(125f, 71f), 142f, counts))
        assertEquals(StudyState.Unknown, statusChartStateAt(Offset(71f, 125f), 142f, counts))
        assertEquals(StudyState.Unknown, statusChartStateAt(Offset(17f, 71f), 142f, counts))
    }

    @Test fun centerAndOutsideTheRingDoNotSelectAStatus() {
        for (point in listOf(Offset(71f, 71f), Offset(71f, 40f), Offset(0f, 0f))) {
            assertNull(statusChartStateAt(point, 142f, quarters))
        }
        assertNull(statusChartStateAt(Offset(71f, 17f), 142f, emptyMap()))
        assertNull(statusChartStateAt(Offset.Zero, 0f, quarters))
    }

    @Test fun hitTestingScalesAndIncludesTheSelectedThickerArc() {
        assertEquals(StudyState.Done, statusChartStateAt(Offset(218f, 66f), 284f, quarters))
        val counts = mapOf(StudyState.Done to 1)
        assertNull(statusChartStateAt(Offset(137f, 71f), 142f, counts))
        assertEquals(StudyState.Done, statusChartStateAt(Offset(137f, 71f), 142f, counts, StudyState.Done))
    }
}
