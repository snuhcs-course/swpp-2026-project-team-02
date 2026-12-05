package com.swpp.licenseplanner.ui

import com.swpp.licenseplanner.data.CalendarDestination

data class CalendarSyncSelection(
    val calendars: List<CalendarDestination> = emptyList(),
    val selected: Set<Long> = emptySet(),
    val loading: Boolean = false,
    val applying: Boolean = false,
    val needsPermission: Boolean = false,
    val error: String? = null,
)
