package com.swpp.licenseplanner.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.ui.PlanConflictNotice
import com.swpp.licenseplanner.ui.components.AppScreen
import com.swpp.licenseplanner.ui.components.Note
import java.time.LocalDate
import kotlinx.coroutines.launch

internal fun CalendarDisplay.searchNote(): String = when (this) {
    CalendarDisplay.PermissionMissing -> "읽기 권한이 없어 휴대폰 일정은 검색하지 않아요."
    CalendarDisplay.Loading -> "휴대폰 일정을 불러오는 중이에요."
    CalendarDisplay.Unavailable -> "휴대폰 일정을 검색할 수 없어요."
    is CalendarDisplay.Ready -> "휴대폰 일정은 ${monthDay(window.start)}–${monthDay(window.endExclusive.minusDays(1))}만 검색돼요"
}

internal fun calendarSearchEntries(
    plans: List<SessionPlan>,
    hidden: Set<Int>,
    notices: Map<Int, PlanConflictNotice>,
    display: CalendarDisplay,
    query: String,
): List<CalendarEntry> {
    val term = query.trim()
    if (term.isEmpty()) return emptyList()
    return calendarEntries(plans.filter { it.ordinal !in hidden }, notices,
        (display as? CalendarDisplay.Ready)?.events.orEmpty()).filter {
        it.title.contains(term, ignoreCase = true)
    }
}

@Composable
internal fun CalendarSearchScreen(
    calendar: CalendarHomeState,
    currentDate: () -> LocalDate,
    plans: List<SessionPlan>,
    notices: Map<Int, PlanConflictNotice>,
    display: CalendarDisplay,
    onEntry: (CalendarEntry) -> Unit,
    onBack: () -> Unit,
) {
    val query = calendar.searchQuery
    val hidden = calendar.hiddenPlans
    val results = remember(query, plans, hidden, notices, display) {
        calendarSearchEntries(plans, hidden, notices, display, query)
    }
    val scope = rememberCoroutineScope()
    AppScreen("일정 검색", onNav = onBack, scrollable = false) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(periodTitle(calendar.view, calendar.anchor), Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall)
            val unit = if (calendar.view == CalendarView.Month) "달" else calendar.view.label
            CalendarNavButton("‹", "이전 $unit") { calendar.page(-1) }
            CalendarNavButton("›", "다음 $unit") { calendar.page(1) }
            CalendarNavButton("오늘", "오늘로 이동", fontSize = 12) { calendar.show(calendar.view, currentDate()) }
        }
        OutlinedTextField(
            value = query,
            onValueChange = {
                calendar.searchQuery = it
                scope.launch { calendar.searchScroll.scrollToItem(0) }
            },
            label = { Text("일정 검색어") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("calendar-search-query"),
        )
        Note(display.searchNote())
        if (query.isNotBlank() && results.isEmpty()) Note("검색 결과가 없어요.")
        LazyColumn(state = calendar.searchScroll, modifier = Modifier.weight(1f)) {
            items(results, key = { "${it.planOrdinal}/${it.id}" }) { entry ->
                Column(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .clickable { onEntry(entry) }
                        .semantics { contentDescription = entry.accessibilityLabel() }
                        .padding(vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(entry.title, style = MaterialTheme.typography.titleSmall)
                    Note(calendarEntryTime(entry.start, entry.end, entry.allDay))
                    Note(entry.planOrdinal?.let { "계획 $it · ${entry.statusLabel()}" } ?: "휴대폰 일정")
                }
            }
        }
    }
}
