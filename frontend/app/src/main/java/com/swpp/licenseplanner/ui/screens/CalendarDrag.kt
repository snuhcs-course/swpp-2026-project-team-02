package com.swpp.licenseplanner.ui.screens

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import java.time.LocalDate
import java.time.LocalDateTime

/** How long a drag must stay in a side zone before the calendar pages, as in calendar-prototype. */
internal const val CALENDAR_EDGE_DWELL_MS = 800L

internal data class CalendarHoldFeedback(val position: Offset, val duration: Long, val completed: Boolean = false)

/**
 * The calendar move being dragged or previewed on the home calendar. Positions are in root
 * coordinates; date cells and timetable columns register their unclipped bounds while shown.
 * Nothing here is saved or sent: only a confirmed draft is handed to the adjustment flow.
 */
@Stable
internal class CalendarMoveState {
    var holdFeedback by mutableStateOf<CalendarHoldFeedback?>(null)
        private set

    fun startHold(position: Offset, duration: Long): CalendarHoldFeedback =
        CalendarHoldFeedback(position, duration).also { holdFeedback = it }

    fun endHold(feedback: CalendarHoldFeedback, completed: Boolean = false) {
        if (holdFeedback === feedback) holdFeedback = if (completed) feedback.copy(completed = true) else null
    }
    var draft by mutableStateOf<CalendarMoveDraft?>(null)
        private set
    var dragging by mutableStateOf(false)
        private set
    /** -1 or 1 while the pointer is in the previous or next side zone. */
    var edge by mutableIntStateOf(0)
        private set
    /** Follows the agenda's collapsed or expanded state when a drag starts; see HomeScreen. */
    var sheetExpanded by mutableStateOf(false)
    var sheetMinimal by mutableStateOf(false)
        private set
    var sheetFullyExpanded by mutableStateOf(false)
        private set

    /** A confirmation/refusal must be readable even when the learner last folded the preview. */
    fun revealNotice() {
        sheetMinimal = false
        sheetExpanded = true
    }

    /** Month previews have minimal, normal and tall list sizes. Timelines keep two sizes. */
    fun resizeSheet(up: Boolean, timeline: Boolean) {
        if (up) {
            if (sheetMinimal) { sheetMinimal = false; sheetExpanded = true; return }
            if (sheetExpanded && !timeline) sheetFullyExpanded = true
            sheetExpanded = true
        } else if (sheetExpanded && sheetFullyExpanded && !timeline) {
            sheetFullyExpanded = false
        } else {
            sheetMinimal = true
            sheetFullyExpanded = false
            sheetExpanded = false
        }
    }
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
        val continuingPreview = draft != null
        val previous = draft?.takeIf { it.entry.id == entry.id && it.entry.planOrdinal == entry.planOrdinal }
        // Dragging makes the time the learner's own choice, also after 자동 수정하기.
        draft = previous?.copy(timed = timed || previous.timed, auto = false) ?: CalendarMoveDraft(entry, entry.start, timed)
        // A new month move follows the panel it was picked up from. Re-pickup keeps its chosen size.
        if (!timed && !continuingPreview) sheetMinimal = !sheetExpanded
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
        sheetMinimal = false
        sheetFullyExpanded = false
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
        sheetMinimal = false
        sheetFullyExpanded = false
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
 * Picks up [entry] after a long press, or an ordinary drag while a move is already open.
 * A tap in move mode stays a tap. The rest of the gesture is followed by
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
            val initial = layout[0]?.takeIf { it.isAttached } ?: return@awaitEachGesture
            if (state.active) {
                val origin = initial.localToRoot(down.position)
                val dragged = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                    ?: return@awaitEachGesture
                val coordinates = layout[0]?.takeIf { it.isAttached } ?: return@awaitEachGesture
                // Keep the original grab offset, including the movement that passed touch slop.
                state.begin(entry, dragged.id, origin, timed)
                state.moveTo(coordinates.localToRoot(dragged.position))
                return@awaitEachGesture
            }
            val feedback = state.startHold(initial.localToRoot(down.position), viewConfiguration.longPressTimeoutMillis)
            try {
                val pressed = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                val coordinates = layout[0]?.takeIf { it.isAttached } ?: return@awaitEachGesture
                pressed.consume()
                state.endHold(feedback, completed = true)
                state.begin(entry, pressed.id, coordinates.localToRoot(pressed.position), timed)
            } finally {
                state.endHold(feedback)
            }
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
    val progress = remember { Animatable(0f) }
    val finish = remember { Animatable(0f) }
    val feedback = state.holdFeedback
    val resolver = LocalContext.current.contentResolver
    LaunchedEffect(feedback) {
        val current = feedback ?: return@LaunchedEffect
        finish.snapTo(0f)
        if (current.completed) {
            progress.snapTo(1f)
            if (calendarAnimationsEnabled(resolver)) finish.animateTo(1f, tween(180))
            state.endHold(current)
        } else {
            progress.snapTo(0f)
            if (calendarAnimationsEnabled(resolver)) progress.animateTo(1f, tween(current.duration.toInt(), easing = LinearEasing))
        }
    }
    onGloballyPositioned { layout[0] = it }.drawWithContent {
        drawContent()
        val current = state.holdFeedback ?: return@drawWithContent
        val coordinates = layout[0]?.takeIf { it.isAttached } ?: return@drawWithContent
        val center = current.position - coordinates.positionInRoot()
        val radius = 18.dp.toPx() * (1f + .2f * finish.value)
        val alpha = 1f - finish.value
        val stroke = 3.dp.toPx()
        drawCircle(Color.White.copy(alpha = .9f * alpha), radius, center)
        drawCircle(Color(0xFFDCE5DF).copy(alpha = alpha), radius - stroke / 2, center, style = Stroke(stroke))
        drawArc(Color(0xFF2B8A57).copy(alpha = alpha), -90f, progress.value * 360f, false,
            topLeft = center - Offset(radius - stroke / 2, radius - stroke / 2),
            size = androidx.compose.ui.geometry.Size(2 * radius - stroke, 2 * radius - stroke),
            style = Stroke(stroke, cap = StrokeCap.Round))
    }.pointerInput(state) {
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
