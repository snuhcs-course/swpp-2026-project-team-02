package com.swpp.licenseplanner.ui.screens

import android.content.ContentResolver
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

internal fun calendarSwipePage(horizontal: Float, vertical: Float, startsOnItem: Boolean): Long = when {
    startsOnItem || abs(horizontal) < 50f || abs(horizontal) <= abs(vertical) -> 0L
    horizontal < 0 -> 1L
    else -> -1L
}

internal fun calendarAnimationsEnabled(resolver: ContentResolver): Boolean =
    Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f

@Composable
internal fun CalendarSwipePager(
    view: CalendarView,
    anchor: LocalDate,
    modifier: Modifier,
    onPage: (Long) -> Unit,
    onEmptyTap: () -> Unit,
    /** False while a calendar move is open: empty space then neither pages nor taps. */
    enabled: Boolean = true,
    /** Edge-dwell paging slides even though ordinary swiping is blocked during a move. */
    dragPaging: Boolean = false,
    onSwipeUp: (() -> Unit)? = null,
    onSwipeDown: (() -> Unit)? = null,
    content: @Composable (date: LocalDate, adjacent: Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val resolver = LocalContext.current.contentResolver
    var offset by remember(view, anchor) { mutableFloatStateOf(0f) }
    var settling by remember(view, anchor) { mutableStateOf(false) }
    BoxWithConstraints(modifier.clipToBounds().pointerInput(view, anchor, enabled, onSwipeUp != null, onSwipeDown != null) {
        awaitEachGesture {
            val first = awaitFirstDown(requireUnconsumed = false)
            // The date and entry controls consume their own down events before the parent.
            val startsOnItem = first.isConsumed
            if ((startsOnItem && onSwipeUp == null && onSwipeDown == null) || settling || !enabled) return@awaitEachGesture
            var total = Offset.Zero
            var dragging = false
            var vertical = false
            var released = false
            while (true) {
                // Month sheet gestures take priority over the month's optional internal scroll.
                // An active schedule move has already consumed the event in the ancestor tracker.
                val pass = if (onSwipeUp != null || onSwipeDown != null) PointerEventPass.Initial else PointerEventPass.Main
                val event = awaitPointerEvent(pass)
                if (event.changes.count { it.pressed } > 1) break
                val change = event.changes.firstOrNull { it.id == first.id } ?: break
                if (change.isConsumed) break
                total = change.position - first.position
                if (!dragging && !vertical && abs(total.y) > viewConfiguration.touchSlop && abs(total.y) >= abs(total.x)) {
                    if ((onSwipeUp != null && total.y < 0) || (onSwipeDown != null && total.y > 0)) vertical = true else break
                }
                if (!startsOnItem && !dragging && !vertical && abs(total.x) > viewConfiguration.touchSlop && abs(total.x) > abs(total.y)) {
                    dragging = true
                }
                if (dragging) {
                    change.consume()
                    offset = total.x.coerceIn(-size.width.toFloat(), size.width.toFloat())
                }
                if (vertical) change.consume()
                if (!change.pressed) {
                    released = true
                    break
                }
            }
            if (vertical) {
                if (released && total.y < -40 * density) onSwipeUp?.invoke()
                if (released && total.y > 40 * density) onSwipeDown?.invoke()
                return@awaitEachGesture
            }
            if (!dragging) {
                if (!startsOnItem && released && total.getDistance() <= viewConfiguration.touchSlop) onEmptyTap()
                return@awaitEachGesture
            }
            val page = if (released) calendarSwipePage(total.x / density, total.y / density, false) else 0L
            val target = -page * size.width.toFloat()
            settling = true
            scope.launch {
                if (calendarAnimationsEnabled(resolver)) animate(offset, target, animationSpec = tween(if (page == 0L) 260 else 300)) { value, _ ->
                    offset = value
                }
                offset = 0f
                settling = false
                if (page != 0L) onPage(page)
            }
        }
    }) {
        val width = with(LocalDensity.current) { maxWidth.roundToPx() }
        AnimatedContent(targetState = anchor,
            modifier = Modifier.fillMaxSize().offset { IntOffset(offset.roundToInt(), 0) },
            transitionSpec = {
                if (dragPaging && calendarAnimationsEnabled(resolver)) {
                    val direction = if (targetState > initialState) 1 else -1
                    slideInHorizontally(tween(300)) { direction * it } togetherWith
                        slideOutHorizontally(tween(300)) { -direction * it }
                } else EnterTransition.None togetherWith ExitTransition.None
            }, label = "drag edge page") { pageAnchor ->
            content(pageAnchor, pageAnchor != anchor)
        }
        val page = when {
            offset < 0 -> 1L
            offset > 0 -> -1L
            else -> 0L
        }
        if (page != 0L) Box(Modifier.fillMaxSize()
            .offset { IntOffset((offset + page * width).roundToInt(), 0) }
            .clearAndSetSemantics { }) {
            content(view.page(anchor, page), true)
        }
    }
}
