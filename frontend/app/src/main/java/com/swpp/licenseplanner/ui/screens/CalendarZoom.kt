package com.swpp.licenseplanner.ui.screens

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import kotlin.math.roundToInt
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal fun calendarTimeScale(value: Float) = value.coerceIn(.6f, 2.5f)

internal data class CalendarViewZoom(val date: LocalDate, val toDay: Boolean,
                                     val fromView: CalendarView, val fromAnchor: LocalDate, val scroll: Int)

internal data class CalendarZoomColumn(val left: Float, val width: Float)

internal fun calendarZoomColumn(index: Int, count: Int, focus: Int, progress: Float): CalendarZoomColumn {
    val fraction = progress.coerceIn(0f, 1f)
    val width = (1f + (count - 1) * fraction) / count
    return CalendarZoomColumn(index * width - focus * fraction, width)
}

/** Reflow the real date columns; keep the time rail and vertical timeline unscaled. */
@Composable
internal fun CalendarZoomColumns(dates: List<LocalDate>, focus: LocalDate, progress: Float,
                                 modifier: Modifier = Modifier, content: @Composable (LocalDate) -> Unit) {
    val focusIndex = dates.indexOf(focus).coerceAtLeast(0)
    Layout(modifier = modifier.clipToBounds(), content = {
        dates.forEach { date -> key(date) { content(date) } }
    }) { measurables, constraints ->
        val positions = dates.indices.map { calendarZoomColumn(it, dates.size, focusIndex, progress) }
        val children = measurables.mapIndexed { index, measurable ->
            val width = (constraints.maxWidth * positions[index].width).roundToInt().coerceAtLeast(1)
            measurable.measure(constraints.copy(minWidth = width, maxWidth = width, minHeight = 0))
        }
        layout(constraints.maxWidth, constraints.constrainHeight(children.maxOfOrNull { it.height } ?: 0)) {
            children.forEachIndexed { index, child ->
                child.placeRelative((constraints.maxWidth * positions[index].left).roundToInt(), 0)
            }
        }
    }
}

/** 1 opens a day, -1 opens its week; small/reversed gestures keep the current view. */
internal fun calendarHorizontalZoom(week: Boolean, start: Float, current: Float, minimum: Float): Int = when {
    week && current > max(start * 1.45f, start + minimum) -> 1
    !week && current < min(start / 1.45f, start - minimum) -> -1
    else -> 0
}

internal fun calendarZoomDate(dates: List<LocalDate>, x: Float, width: Float, rail: Float, end: Float): LocalDate =
    dates[((x - rail) / max(1f, width - rail - end) * dates.size).toInt().coerceIn(dates.indices)]

/** The focal time stays under the fingers, including while the two-finger centre is moved. */
internal fun calendarZoomScroll(startScroll: Int, startY: Float, currentY: Float, ratio: Float) =
    ((startScroll + startY) * ratio - currentY).coerceAtLeast(0f).toInt()

internal fun Modifier.calendarTimePinch(
    enabled: Boolean,
    scale: () -> Float,
    scroll: () -> Int,
    week: Boolean,
    dates: List<LocalDate>,
    railPx: Float,
    endPx: Float,
    onScale: (Float, Int) -> Unit,
    onDay: (LocalDate) -> Unit,
    onWeek: (LocalDate) -> Unit,
): Modifier = pointerInput(enabled, week, dates) {
    if (!enabled) return@pointerInput
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var initial: Pair<Offset, Offset>? = null
        var firstId: androidx.compose.ui.input.pointer.PointerId? = null
        var secondId: androidx.compose.ui.input.pointer.PointerId? = null
        var initialScale = 1f
        var initialScroll = 0
        var horizontal: Boolean? = null
        var day: LocalDate? = null
        var returnToWeek = false
        var pinching = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val pressed = event.changes.filter { it.pressed }
            if (!pinching && pressed.size >= 2) {
                pinching = true
                firstId = pressed[0].id
                secondId = pressed[1].id
                initial = pressed[0].position to pressed[1].position
                initialScale = scale()
                initialScroll = scroll()
            }
            if (pinching) {
                event.changes.forEach { it.consume() }
                val first = pressed.firstOrNull { it.id == firstId }?.position
                val second = pressed.firstOrNull { it.id == secondId }?.position
                val origin = initial!!
                if (first != null && second != null) {
                    val before = origin.second - origin.first
                    val current = second - first
                    val dx = abs(abs(current.x) - abs(before.x))
                    val dy = abs(abs(current.y) - abs(before.y))
                    if (horizontal == null && max(dx, dy) > viewConfiguration.touchSlop) {
                        horizontal = dx > dy * 1.3f
                    }
                    val centre = (first + second) / 2f
                    val startCentre = (origin.first + origin.second) / 2f
                    if (horizontal == true) {
                        val direction = calendarHorizontalZoom(week, abs(before.x), abs(current.x), 48.dp.toPx())
                        day = if (direction == 1) calendarZoomDate(dates, startCentre.x, size.width.toFloat(), railPx, endPx) else null
                        returnToWeek = direction == -1
                    } else if (horizontal == false) {
                        val ratio = if (abs(before.y) > 24.dp.toPx()) abs(current.y) / abs(before.y)
                            else current.getDistance() / max(1f, before.getDistance())
                        val next = calendarTimeScale(initialScale * ratio)
                        onScale(next, calendarZoomScroll(initialScroll, startCentre.y, centre.y, next / initialScale))
                    }
                }
            }
        } while (event.changes.any { it.pressed })
        // Switch only once both fingers are lifted, so the remaining finger cannot click the new view.
        day?.let(onDay)
        if (returnToWeek) onWeek(dates.single())
    }
}
