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
    private var completionId = 0L
    var completion by mutableStateOf<CalendarCompletion?>(null)
        private set

    /** Keep the most recent completed operation until the calendar can actually display it. */
    fun complete(success: CalendarSuccess) { completion = CalendarCompletion(++completionId, success) }

    fun consumeCompletion(id: Long) { if (completion?.id == id) completion = null }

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
    /** The month view's combined-progress sheet that replaces the day agenda; not saved. */
    var overviewOpen by mutableStateOf(false)
        private set

    /** Opens once per app session after plans load; survives rotation and calendar navigation. */
    var todayOpen by mutableStateOf(true)

    val yearScroll = ScrollState(0)
    val weekScroll = ScrollState(0)
    val dayScroll = ScrollState(0)
    /** Shared vertical magnification for week/day timelines; kept across view switches. */
    var timeScale by mutableStateOf(1f)
    var agendaScroll by mutableStateOf(ScrollState(0))
        private set
    val searchScroll = LazyListState()
    var searchQuery by mutableStateOf("")
    var followUpReturn by mutableStateOf<CalendarFollowUpReturn?>(null)
    /** A move to open on the calendar, requested from a session's conflict notice. */
    var pendingMove by mutableStateOf<CalendarMoveRequest?>(null)
    /** The session located from the conflict list; it is outlined for a few seconds. */
    var spotlight by mutableStateOf<Pair<Int?, String>?>(null)
    var conflictListOpen by mutableStateOf(false)
    /** Shows the button back to the conflict list after locating a session from it. */
    var conflictReturn by mutableStateOf(false)
    var locationRevision by mutableStateOf(0)
        private set
    val conflictScroll = ScrollState(0)

    fun dismissLocation() {
        if (spotlight != null || planReturn != null || conflictReturn) locationRevision++
        spotlight = null
        planReturn = null
        conflictReturn = false
    }

    /** A just generated plan shown on the calendar until it is confirmed or deleted. */
    var newPlan by mutableStateOf<Int?>(null)
    /** Reopens the drawer after returning from the app's settings screen. */
    var settingsDrawerReturn by mutableStateOf(false)

    /** The plan detail routes, outermost first, to return to after locating one of its sessions. */
    var planReturn by mutableStateOf<List<String>?>(null)

    /** Shows a plan's session from its detail screen: its week, scrolled to its time, outlined. */
    fun locateFromPlan(ordinal: Int, scheduleId: String, date: LocalDate, returnRoutes: List<String>) {
        conflictListOpen = false
        conflictReturn = false
        show(CalendarView.Week, date)
        spotlight = ordinal to scheduleId
        planReturn = returnRoutes
        locationRevision++
    }

    /** Shows [entry] from the conflict list: its week, scrolled to its time, outlined. */
    fun locate(entry: CalendarEntry) {
        conflictListOpen = false
        show(CalendarView.Week, entry.start.toLocalDate())
        spotlight = entry.planOrdinal to entry.id
        planReturn = null
        conflictReturn = true
        locationRevision++
    }

    fun toggleOverview() {
        overviewOpen = !overviewOpen && overviewOffered(view, previewing = false)
        if (overviewOpen) agendaExpanded = false
    }

    fun closeOverview() {
        overviewOpen = false
    }

    fun show(view: CalendarView, date: LocalDate) {
        dismissLocation()
        if (this.view != view || view == CalendarView.Year) overviewOpen = false
        this.view = view
        anchor = date
        if (selectedDate != date) agendaScroll = ScrollState(0)
        selectedDate = date
    }

    fun page(periods: Long) = show(view, view.page(anchor, periods))

    fun expandAgenda(expanded: Boolean) {
        if (expanded) overviewOpen = false
        agendaExpanded = expanded
    }

    fun setPlanVisible(ordinal: Int, visible: Boolean) {
        updateHidden(if (visible) hiddenPlans - ordinal else hiddenPlans + ordinal)
    }

    fun retainPlans(ordinals: Set<Int>) {
        if (newPlan != null && newPlan !in ordinals) newPlan = null
        updateHidden(hiddenPlans intersect ordinals)
    }

    private fun updateHidden(hidden: Set<Int>) {
        if (hidden != hiddenPlans) {
            hiddenPlans = hidden
            visibility?.save(hidden)
        }
    }
}

/** Month, week and day share the overview; moves, previews and year view do not offer it. */
internal fun overviewOffered(view: CalendarView, previewing: Boolean): Boolean = view != CalendarView.Year && !previewing

internal data class CalendarFollowUpReturn(
    val ordinal: Int,
    val source: PlanSession,
    val replacementId: String,
)
