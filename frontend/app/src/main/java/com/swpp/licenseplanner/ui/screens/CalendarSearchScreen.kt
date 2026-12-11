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
import androidx.compose.material3.IconButton
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import com.swpp.licenseplanner.ui.theme.UiColors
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
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    fun finishInput() { keyboard?.hide(); focus.clearFocus() }
    AppScreen("일정 검색", onNav = { finishInput(); onBack() }, scrollable = false, trailing = { ContextHelpButton(ContextHelpTopic.SEARCH) }) {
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
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { finishInput() }),
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = {
                calendar.searchQuery = ""
                scope.launch { calendar.searchScroll.scrollToItem(0) }
            }, modifier = Modifier.semantics { contentDescription = "검색어 지우기" }) {
                CalendarIconGlyph(CalendarIcon.Close, UiColors.Muted)
            } },
            modifier = Modifier.fillMaxWidth().testTag("calendar-search-query"),
        )
        Note("표시 중인 학습 계획의 전체 기간을 검색해요.")
        Note(display.searchNote())
        when {
            query.isBlank() -> Note("찾을 일정의 제목을 입력해 주세요.")
            results.isEmpty() -> Note("검색 결과가 없어요. 다른 검색어를 입력해 주세요.")
            else -> Note("검색 결과 ${results.size}개")
        }
        LazyColumn(state = calendar.searchScroll, modifier = Modifier.weight(1f)) {
            items(results, key = { "${it.planOrdinal}/${it.id}" }) { entry ->
                Column(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .clickable { finishInput(); onEntry(entry) }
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
