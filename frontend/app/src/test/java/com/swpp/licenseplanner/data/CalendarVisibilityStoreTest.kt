package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.ui.screens.CalendarHomeState
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarVisibilityStoreTest {
    private val today = LocalDate.of(2026, 11, 29)

    @Test fun allPlansAreVisibleWhenTheScopeHasNoChoices() {
        val store = CalendarVisibilityStore(MemoryPlanBytes())

        assertTrue(CalendarHomeState(today, store).hiddenPlans.isEmpty())
    }

    @Test fun hideAndShowSurviveAReopenedScope() {
        val bytes = MemoryPlanBytes()
        val store = CalendarVisibilityStore(bytes)
        CalendarHomeState(today, store).setPlanVisible(2, false)

        val reopened = CalendarHomeState(today, CalendarVisibilityStore(bytes))
        assertEquals(setOf(2), reopened.hiddenPlans)
        reopened.setPlanVisible(2, true)
        assertTrue(CalendarVisibilityStore(bytes).load().isEmpty())
    }

    @Test fun unreadableOrMalformedChoicesLeaveEveryPlanVisible() {
        val bytes = MemoryPlanBytes("malformed".encodeToByteArray())
        val store = CalendarVisibilityStore(bytes)
        assertTrue(store.load().isEmpty())

        bytes.failReads = true
        assertTrue(store.load().isEmpty())
    }

    @Test fun anotherBaseUrlUsesAnIndependentVisibilityFile() {
        val files = mutableMapOf<String, MemoryPlanBytes>()
        fun openScope(url: String): CalendarVisibilityStore {
            val name = CalendarVisibilityStore.fileName(PlanStorageScope.of(false, url))
            return CalendarVisibilityStore(files.getOrPut(name) { MemoryPlanBytes() })
        }

        CalendarHomeState(today, openScope("https://planner.example/api/v1")).setPlanVisible(1, false)
        assertTrue(openScope("https://other.example/api/v1").load().isEmpty())
        assertEquals(setOf(1), openScope("https://planner.example/api/v1/").load())
    }

    @Test fun removingAPlanPrunesOnlyItsVisibilityChoice() {
        val store = CalendarVisibilityStore(MemoryPlanBytes())
        val home = CalendarHomeState(today, store)
        home.setPlanVisible(1, false)
        home.setPlanVisible(2, false)

        home.retainPlans(setOf(2, 3))

        assertEquals(setOf(2), home.hiddenPlans)
        assertEquals(setOf(2), store.load())
    }

    @Test fun aFailedWriteKeepsTheCurrentDisplayChoiceInMemory() {
        val store = CalendarVisibilityStore(MemoryPlanBytes().apply { failWrites = true })
        val home = CalendarHomeState(today, store)
        home.setPlanVisible(2, false)

        assertEquals(setOf(2), home.hiddenPlans)
        assertTrue(store.load().isEmpty())
    }
}
