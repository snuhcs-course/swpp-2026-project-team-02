package com.swpp.licenseplanner.ui.screens

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AllocationChartTest {
    @Test fun tapsFollowTopicOrderAndAllocatedTimeProportions() {
        val minutes = listOf(30L, 60L, 30L)
        assertEquals(0, allocationChartIndexAt(Offset(137f, 43f), 180f, minutes, 120))
        assertEquals(1, allocationChartIndexAt(Offset(90f, 156f), 180f, minutes, 120))
        assertEquals(2, allocationChartIndexAt(Offset(43f, 43f), 180f, minutes, 120))
        assertEquals(1, allocationChartIndexAt(Offset(156f, 90f), 180f, minutes, 120))
    }

    @Test fun zeroTimeTopicsHaveNoArcAndSingleTopicUsesTheWholeRing() {
        assertEquals(1, allocationChartIndexAt(Offset(24f, 90f), 180f, listOf(0L, 60L, 0L), 60))
        assertEquals(1, allocationChartIndexAt(Offset(90f, 24f), 180f, listOf(0L, 60L, 0L), 60))
    }

    @Test fun centerMarginsAndEmptyChartsDoNotNavigate() {
        for (point in listOf(Offset(90f, 90f), Offset(90f, 45f), Offset(0f, 0f))) {
            assertNull(allocationChartIndexAt(point, 180f, listOf(60L), 60))
        }
        assertNull(allocationChartIndexAt(Offset(90f, 24f), 180f, emptyList(), 0))
        assertNull(allocationChartIndexAt(Offset.Zero, 0f, listOf(60L), 60))
    }

    @Test fun chartHitTargetsScaleWithDisplaySize() {
        assertEquals(0, allocationChartIndexAt(Offset(274f, 86f), 360f, listOf(30L, 90L), 120))
    }
}
