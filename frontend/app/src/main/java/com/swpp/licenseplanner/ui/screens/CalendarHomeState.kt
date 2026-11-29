package com.swpp.licenseplanner.ui.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.swpp.licenseplanner.data.CalendarVisibilityStore
import com.swpp.licenseplanner.domain.PlanSession
import java.time.LocalDate

/** The activity ViewModel keeps this across rotation and back-stack navigation. */
internal class CalendarHomeState(today: LocalDate, private val visibility: CalendarVisibilityStore? = null) {
    var view by mutableStateOf(CalendarView.Month)
        private set
    var anchor by mutableStateOf(today)
        private set
    var selectedDate by mutableStateOf(today)
        private set
    var hiddenPlans by mutableStateOf(visibility?.load().orEmpty())
        private set
    var agendaExpanded by mutableStateOf(false)
        private set

    val yearScroll = ScrollState(0)
    val weekScroll = ScrollState(0)
    val dayScroll = ScrollState(0)
    var agendaScroll by mutableStateOf(ScrollState(0))
        private set
    val searchScroll = LazyListState()
    var searchQuery by mutableStateOf("")
    var followUpReturn by mutableStateOf<CalendarFollowUpReturn?>(null)

    fun show(view: CalendarView, date: LocalDate) {
        this.view = view
        anchor = date
        if (selectedDate != date) agendaScroll = ScrollState(0)
        selectedDate = date
    }

    fun page(periods: Long) = show(view, view.page(anchor, periods))

    fun expandAgenda(expanded: Boolean) {
        agendaExpanded = expanded
    }

    fun setPlanVisible(ordinal: Int, visible: Boolean) {
        updateHidden(if (visible) hiddenPlans - ordinal else hiddenPlans + ordinal)
    }

    fun retainPlans(ordinals: Set<Int>) = updateHidden(hiddenPlans intersect ordinals)

    private fun updateHidden(hidden: Set<Int>) {
        if (hidden != hiddenPlans) {
            hiddenPlans = hidden
            visibility?.save(hidden)
        }
    }
}

internal data class CalendarFollowUpReturn(
    val ordinal: Int,
    val source: PlanSession,
    val replacementId: String,
)
