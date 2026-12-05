package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.data.model.ScheduleRow
import org.junit.Assert.assertEquals
import org.junit.Test

class AllocationComparisonTest {
    @Test fun comparisonIncludesKeptWorkAndNewAndRemovedTopics() {
        val kept = ScheduleRow("study-1", "2026/12/01/18/00", "2026/12/01/19/00", "기록 유지")
        val old = ScheduleRow("study-2", "2026/12/06/18/00", "2026/12/06/19/30", "이전 주제")
        val revised = ScheduleRow("study-3", "2026/12/07/18/00", "2026/12/07/19/00", "새 주제")
        val result = allocationChanges(listOf(kept, old), listOf(kept, revised))
        assertEquals(AllocationChange("기록 유지", 60, 60), result[0])
        assertEquals(AllocationChange("이전 주제", 90, 0), result[1])
        assertEquals(AllocationChange("새 주제", 0, 60), result[2])
        assertEquals(-30L, result.sumOf { it.delta })
    }

    @Test fun unchangedAllocationHasZeroDeltaAndEmptyPlansAreSupported() {
        val row = ScheduleRow("study-1", "2026/12/06/18/00", "2026/12/06/19/00", "유지")
        assertEquals(0L, allocationChanges(listOf(row), listOf(row)).single().delta)
        assertEquals(emptyList<AllocationChange>(), allocationChanges(emptyList(), emptyList()))
    }
}
