package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.data.CalendarDisplayEvent
import com.swpp.licenseplanner.data.CalendarDisplayOutcome
import com.swpp.licenseplanner.data.CalendarReadRepository
import com.swpp.licenseplanner.data.CalendarReadWindow
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal sealed interface CalendarDisplay {
    data object PermissionMissing : CalendarDisplay
    data object Loading : CalendarDisplay
    data object Unavailable : CalendarDisplay
    data class Ready(val window: CalendarReadWindow, val events: List<CalendarDisplayEvent>) : CalendarDisplay
}

internal fun calendarDisplayWindow(view: CalendarView, anchor: LocalDate): CalendarReadWindow {
    if (view == CalendarView.Year) {
        val year = view.range(anchor)
        return CalendarReadWindow(year.start, year.endInclusive.plusDays(1))
    }
    val first = view.range(view.page(anchor, -1)).start
    val last = view.range(view.page(anchor, 1)).endInclusive
    return CalendarReadWindow(first, last.plusDays(1))
}

/** Owns the current display range and drops results for a superseded range or permission grant. */
internal class CalendarDisplayReader(
    private val scope: CoroutineScope,
    private val repository: CalendarReadRepository,
) {
    private val current = MutableStateFlow<CalendarDisplay>(CalendarDisplay.PermissionMissing)
    val display = current.asStateFlow()
    private var requestId = 0L
    private var pending: CalendarReadWindow? = null
    private var requestedView: CalendarView? = null

    fun invalidatePending() {
        requestId++
        pending = null
    }

    fun refresh(view: CalendarView, anchor: LocalDate, readGranted: Boolean, refreshExisting: Boolean = false) {
        if (!readGranted) {
            invalidatePending()
            current.value = CalendarDisplay.PermissionMissing
            return
        }
        val request = calendarDisplayWindow(view, anchor)
        val visible = view.range(anchor)
        val loaded = current.value as? CalendarDisplay.Ready
        if (!refreshExisting && requestedView == view && (pending == request || loaded?.window?.let {
                visible.start >= it.start && visible.endInclusive < it.endExclusive
            } == true)) return
        val id = ++requestId
        requestedView = view
        pending = request
        current.value = CalendarDisplay.Loading
        scope.launch {
            val outcome = repository.readDisplay(request)
            if (id != requestId) return@launch
            pending = null
            current.value = when (outcome) {
                is CalendarDisplayOutcome.Loaded -> CalendarDisplay.Ready(request, outcome.events)
                CalendarDisplayOutcome.PermissionMissing -> CalendarDisplay.PermissionMissing
                CalendarDisplayOutcome.Unavailable -> CalendarDisplay.Unavailable
            }
        }
    }
}

internal fun CalendarDisplay.event(key: String): CalendarDisplayEvent? =
    (this as? CalendarDisplay.Ready)?.events?.firstOrNull { it.key == key }

internal fun CalendarDisplay.drawerNote(): String? = when (this) {
    CalendarDisplay.PermissionMissing -> "휴대폰 일정을 보려면 캘린더 읽기 권한이 필요해요."
    CalendarDisplay.Unavailable -> "휴대폰 일정을 불러오지 못했어요."
    CalendarDisplay.Loading, is CalendarDisplay.Ready -> null
}
