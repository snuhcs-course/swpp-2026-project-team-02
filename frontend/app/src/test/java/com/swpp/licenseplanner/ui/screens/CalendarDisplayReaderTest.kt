package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.data.CalendarDisplayEvent
import com.swpp.licenseplanner.data.CalendarDisplayOutcome
import com.swpp.licenseplanner.data.CalendarReadOutcome
import com.swpp.licenseplanner.data.CalendarReadRepository
import com.swpp.licenseplanner.data.CalendarReadWindow
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CalendarDisplayReaderTest {
    private val today = LocalDate.of(2026, 11, 27)
    private val entry = CalendarDisplayEvent("event-1", "테스트 일정", today.atTime(10, 0), today.atTime(11, 0), false)

    private class DisplayRepository : CalendarReadRepository {
        val queries = mutableListOf<CalendarReadWindow>()
        val answers = mutableListOf<CompletableDeferred<CalendarDisplayOutcome>>()
        override suspend fun read(window: CalendarReadWindow) = CalendarReadOutcome.Unavailable
        override suspend fun readDisplay(window: CalendarReadWindow): CalendarDisplayOutcome {
            queries += window
            val next = CompletableDeferred<CalendarDisplayOutcome>()
            answers += next
            return next.await()
        }
    }

    @Test fun lateReadCannotReplaceNewerRangeOrARevokedGrant() = runTest {
        val repository = DisplayRepository()
        val reader = CalendarDisplayReader(backgroundScope, repository)
        reader.refresh(CalendarView.Month, today, readGranted = true)
        runCurrent()
        reader.refresh(CalendarView.Month, today.plusMonths(5), readGranted = true)
        runCurrent()
        repository.answers[0].complete(CalendarDisplayOutcome.Loaded(listOf(entry)))
        runCurrent()
        assertEquals(CalendarDisplay.Loading, reader.display.value)

        reader.refresh(CalendarView.Month, today, readGranted = false)
        repository.answers[1].complete(CalendarDisplayOutcome.Loaded(listOf(entry)))
        runCurrent()
        assertEquals(CalendarDisplay.PermissionMissing, reader.display.value)
        assertNull(reader.display.value.event(entry.key))
        assertEquals(2, repository.queries.size)
    }

    @Test fun failureAndMissingOccurrenceRemoveThePreviousDetails() = runTest {
        val repository = DisplayRepository()
        val reader = CalendarDisplayReader(backgroundScope, repository)
        reader.refresh(CalendarView.Month, today, readGranted = true)
        runCurrent()
        repository.answers[0].complete(CalendarDisplayOutcome.Loaded(listOf(entry)))
        runCurrent()
        assertEquals(entry, reader.display.value.event(entry.key))

        reader.refresh(CalendarView.Month, today, readGranted = true, refreshExisting = true)
        runCurrent()
        assertNull(reader.display.value.event(entry.key))
        repository.answers[1].complete(CalendarDisplayOutcome.Unavailable)
        runCurrent()
        assertEquals(CalendarDisplay.Unavailable, reader.display.value)
        assertNull(reader.display.value.event(entry.key))

        reader.refresh(CalendarView.Month, today, readGranted = true)
        runCurrent()
        repository.answers[2].complete(CalendarDisplayOutcome.Loaded(emptyList()))
        runCurrent()
        assertNull(reader.display.value.event(entry.key))
    }

    @Test fun readWindowCoversAdjacentPeriodsExceptInTheYearView() {
        assertEquals(CalendarReadWindow(LocalDate.of(2026, 10, 1), LocalDate.of(2027, 1, 1)),
            calendarDisplayWindow(CalendarView.Month, today))
        assertEquals(CalendarReadWindow(LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1)),
            calendarDisplayWindow(CalendarView.Year, today))
    }

    @Test fun searchLosesThePreviousRangeAndTitlesDuringAJumpOrFailedRead() = runTest {
        val repository = DisplayRepository()
        val reader = CalendarDisplayReader(backgroundScope, repository)
        fun note() = reader.display.value.searchNote()
        fun results() = calendarSearchEntries(emptyList(), emptySet(), emptyMap(), reader.display.value, "테스트")
        assertEquals("읽기 권한이 없어 휴대폰 일정은 검색하지 않아요.", note())
        reader.refresh(CalendarView.Month, today, readGranted = true)
        runCurrent()
        repository.answers[0].complete(CalendarDisplayOutcome.Loaded(listOf(entry)))
        runCurrent()
        assertEquals("휴대폰 일정은 10월 1일–12월 31일만 검색돼요", note())
        assertEquals(listOf(entry.key), results().map { it.id })

        val nextYear = today.plusYears(1)
        reader.refresh(CalendarView.Year, nextYear, readGranted = true)
        runCurrent()
        assertEquals("휴대폰 일정을 불러오는 중이에요.", note())
        assertEquals(emptyList<CalendarEntry>(), results())
        val next = CalendarDisplayEvent("event-2", "테스트 새 일정", nextYear.atTime(10, 0), nextYear.atTime(11, 0), false)
        repository.answers[1].complete(CalendarDisplayOutcome.Loaded(listOf(next)))
        runCurrent()
        assertEquals("휴대폰 일정은 1월 1일–12월 31일만 검색돼요", note())
        assertEquals(listOf(next.key), results().map { it.id })

        reader.refresh(CalendarView.Year, nextYear.plusYears(1), readGranted = true)
        runCurrent()
        assertEquals("휴대폰 일정을 불러오는 중이에요.", note())
        assertEquals(emptyList<CalendarEntry>(), results())
        repository.answers[2].complete(CalendarDisplayOutcome.Unavailable)
        runCurrent()
        assertEquals("휴대폰 일정을 검색할 수 없어요.", note())
        assertEquals(emptyList<CalendarEntry>(), results())
    }
}
