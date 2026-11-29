package com.swpp.licenseplanner.ui.screens

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.toSize
import java.time.LocalDate
import java.time.LocalDateTime

/** How long a drag must stay in a side zone before the calendar pages, as in calendar-prototype. */
internal const val CALENDAR_EDGE_DWELL_MS = 800L

/**
 * The calendar move being dragged or previewed on the home calendar. Positions are in root
 * coordinates; date cells and timetable columns register their unclipped bounds while shown.
 * Nothing here is saved or sent: only a confirmed draft is handed to the adjustment flow.
 */
@Stable
internal class CalendarMoveState {
    var draft by mutableStateOf<CalendarMoveDraft?>(null)
        private set
    var dragging by mutableStateOf(false)
        private set
    /** -1 or 1 while the pointer is in the previous or next side zone. */
    var edge by mutableIntStateOf(0)
        private set
    /** Follows the agenda's collapsed or expanded state when a drag starts; see HomeScreen. */
    var sheetExpanded by mutableStateOf(false)
    /** The confirmed move whose outcome the sheet follows; null before confirmation. */
    var submission by mutableStateOf<CalendarMoveSubmission?>(null)
        private set
    /**
     * Whether the adjustment flow has shown [submission] in flight or settled. Until then the shared
     * selection may still describe the moment before confirmation, so it cannot close the preview.
     */
    var submissionSeen = false
        private set

    fun submitted(value: CalendarMoveSubmission) {
        submission = value
        submissionSeen = false
    }

    /** Back to the open preview after the confirmed move ended without moving. */
    fun reopen() {
        submission = null
        submissionSeen = false
    }

    /**
     * What [progress] means for the preview: whether it closes, reopens for another confirmation or
     * stays. Closing or reopening states count only after the move was seen in flight or settled.
     */
    fun follow(progress: CalendarMoveProgress?): CalendarMoveFollow {
        if (submission == null || progress == null) return CalendarMoveFollow.Stay
        return when (progress) {
            CalendarMoveProgress.Moved -> CalendarMoveFollow.Moved
            CalendarMoveProgress.Closed -> if (submissionSeen) CalendarMoveFollow.Close else CalendarMoveFollow.Stay
            CalendarMoveProgress.Ready -> if (submissionSeen) CalendarMoveFollow.Reopen else CalendarMoveFollow.Stay
            else -> {
                submissionSeen = true
                CalendarMoveFollow.Stay
            }
        }
    }

    val dateCells = mutableStateMapOf<LocalDate, Rect>()
    val timeColumns = mutableStateMapOf<LocalDate, Rect>()
    var timeViewport by mutableStateOf(Rect.Zero)
    var pagerBounds by mutableStateOf(Rect.Zero)
    var edgeWidth = 0f
    /** Pixels per minute in the timetable. */
    var minutePx = 1f

    private var pointerId: PointerId? = null
    /** The dragging finger's last position in root coordinates. */
    var pointer = Offset.Unspecified
        private set
    private var grabMinute = 0f
    private var overDate = false

    val active: Boolean get() = draft != null

    fun owns(id: PointerId) = dragging && pointerId == id

    /**
     * Picks up [entry] under [id] at [position]. A timetable pickup keeps the minute offset at which
     * the session was grabbed, so the session follows the finger without jumping.
     */
    fun begin(entry: CalendarEntry, id: PointerId, position: Offset, timed: Boolean) {
        if (submission != null) return
        pointerId = id
        pointer = position
        val column = timeColumns.entries.firstOrNull { (_, rect) -> position.x >= rect.left && position.x < rect.right }
        grabMinute = if (timed && column != null) {
            val minute = (position.y - column.value.top) / minutePx
            minute - minutesFrom(column.key, entry.start)
        } else 0f
        val previous = draft?.takeIf { it.entry.id == entry.id && it.entry.planOrdinal == entry.planOrdinal }
        // Dragging makes the time the learner's own choice, also after 자동 수정하기.
        draft = previous?.copy(timed = timed || previous.timed, auto = false) ?: CalendarMoveDraft(entry, entry.start, timed)
        dragging = true
        retarget()
    }

    fun moveTo(position: Offset) {
        pointer = position
        retarget()
    }

    /**
     * Ends the drag. A drop outside any date, or back where it started, closes a preview started on
     * the calendar; one opened from a session's notice stays open at its original time.
     */
    fun release() {
        dragging = false
        pointerId = null
        edge = 0
        val current = draft ?: return
        if (!overDate || current.unchanged) {
            if (current.origin == CalendarMoveOrigin.Detail) draft = current.copy(start = current.entry.start) else cancel()
        }
    }

    /** Opens a preview without a drag, e.g. for 직접 수정하기 or a 자동 수정하기 suggestion. */
    fun open(value: CalendarMoveDraft) {
        if (dragging) return
        draft = value
        submission = null
        submissionSeen = false
        sheetExpanded = true
    }

    /** Lets the timetable adjust the time of a month-view proposal on its date. */
    fun adjustTime() {
        val current = draft?.takeIf { !dragging && submission == null } ?: return
        draft = current.copy(timed = true)
    }

    /** Proposes [date] for a month-view preview that is open but not being dragged. */
    fun pickDate(date: LocalDate) {
        val current = draft?.takeIf { !dragging && submission == null } ?: return
        draft = current.copy(start = if (current.timed) LocalDateTime.of(date, current.start.toLocalTime())
        else monthMoveStart(current.entry, date))
    }

    fun cancel() {
        draft = null
        dragging = false
        pointerId = null
        edge = 0
        submission = null
        submissionSeen = false
    }

    /** Recomputes the proposal from the last pointer position, e.g. after the calendar paged. */
    fun retarget() {
        val current = draft ?: return
        if (!dragging || pointer == Offset.Unspecified) return
        edge = when {
            pagerBounds.isEmpty || !pagerBounds.contains(pointer) -> 0
            pointer.x < pagerBounds.left + edgeWidth -> -1
            pointer.x > pagerBounds.right - edgeWidth -> 1
            else -> 0
        }
        val column = timeColumns.entries.firstOrNull { (_, rect) -> pointer.x >= rect.left && pointer.x < rect.right }
        val cell = dateCells.entries.firstOrNull { (_, rect) -> rect.contains(pointer) }
        when {
            column != null && current.timed -> {
                overDate = true
                val minute = (pointer.y - column.value.top) / minutePx
                draft = current.copy(start = timedMoveStart(column.key, minute, grabMinute, current.entry.start))
            }
            cell != null && !current.timed -> {
                overDate = true
                draft = current.copy(start = monthMoveStart(current.entry, cell.key))
            }
            cell != null -> {
                overDate = true
                draft = current.copy(start = LocalDateTime.of(cell.key, current.start.toLocalTime()))
            }
            else -> overDate = false
        }
    }

    private fun minutesFrom(date: LocalDate, time: LocalDateTime): Float =
        java.time.Duration.between(date.atStartOfDay(), time).toMinutes().toFloat()
}

internal enum class CalendarMoveFollow { Stay, Moved, Close, Reopen }

/** Rect of [coordinates] in root coordinates without clipping by scrolling parents. */
internal fun unclippedBounds(coordinates: LayoutCoordinates): Rect = Rect(coordinates.positionInRoot(), coordinates.size.toSize())

/** Registers this layout as the drop cell or timetable column for [date] while it is shown. */
internal fun Modifier.calendarDropTarget(state: CalendarMoveState?, date: LocalDate, timed: Boolean): Modifier =
    if (state == null) this else composed {
        val cells = if (timed) state.timeColumns else state.dateCells
        val holder = remember(date, timed) { arrayOfNulls<Rect>(1) }
        DisposableEffect(date, timed) {
            onDispose { holder[0]?.let { written -> if (cells[date] == written) cells.remove(date) } }
        }
        onGloballyPositioned { coordinates ->
            val bounds = unclippedBounds(coordinates)
            holder[0] = bounds
            cells[date] = bounds
        }
    }

/**
 * Picks up [entry] after a long press when [enabled]. The rest of the gesture is followed by
 * [calendarMoveTracking] on an ancestor, so it continues when this chip leaves the page.
 */
internal fun Modifier.calendarMoveHandle(
    state: CalendarMoveState?,
    entry: CalendarEntry,
    timed: Boolean,
    enabled: Boolean,
): Modifier = if (state == null || !enabled) this else composed {
    val layout = remember { arrayOfNulls<LayoutCoordinates>(1) }
    onGloballyPositioned { layout[0] = it }.pointerInput(entry, timed) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val pressed = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
            val coordinates = layout[0]?.takeIf { it.isAttached } ?: return@awaitEachGesture
            pressed.consume()
            state.begin(entry, pressed.id, coordinates.localToRoot(pressed.position), timed)
        }
    }
}

/**
 * Follows an active calendar drag before any child sees it: the finger's moves change the
 * proposal and lifting it ends the drag. The events are consumed, so the calendar does not
 * scroll, page or open an entry meanwhile.
 */
internal fun Modifier.calendarMoveTracking(state: CalendarMoveState): Modifier = composed {
    val layout = remember { arrayOfNulls<LayoutCoordinates>(1) }
    onGloballyPositioned { layout[0] = it }.pointerInput(state) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { state.owns(it.id) } ?: continue
                change.consume()
                val coordinates = layout[0]?.takeIf { it.isAttached }
                if (coordinates != null) state.moveTo(coordinates.localToRoot(change.position))
                if (!change.pressed) state.release()
            }
        }
    }
}

/** Registers the pager area whose sides page the calendar during a drag. */
internal fun Modifier.calendarMovePager(state: CalendarMoveState): Modifier =
    onGloballyPositioned { state.pagerBounds = it.boundsInRoot() }

@Composable
internal fun rememberCalendarMoveState(): CalendarMoveState = remember { CalendarMoveState() }
