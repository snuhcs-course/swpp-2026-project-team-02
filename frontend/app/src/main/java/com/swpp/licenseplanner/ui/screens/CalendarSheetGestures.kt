package com.swpp.licenseplanner.ui.screens

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp

/** Drag blank sheet space, or pull the list downward once it reaches the top. */
internal fun Modifier.dragDownToDismiss(onProgress: (Float) -> Unit, onDismiss: () -> Unit,
    dismissLabel: String = "날짜 상세 창 닫기"): Modifier = composed {
    var distance by remember { mutableFloatStateOf(0f) }
    val progress by rememberUpdatedState(onProgress)
    val dismiss by rememberUpdatedState(onDismiss)
    val threshold = with(androidx.compose.ui.platform.LocalDensity.current) { 48.dp.toPx() }
    fun drag(delta: Float): Float {
        val before = distance
        distance = (distance + delta).coerceAtLeast(0f)
        progress(distance)
        return distance - before
    }
    fun finish(cancelled: Boolean = false) {
        if (!cancelled && distance >= threshold) dismiss()
        distance = 0f
        progress(0f)
    }
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                if (source == NestedScrollSource.UserInput && distance > 0f && available.y < 0f)
                    Offset(0f, drag(available.y)) else Offset.Zero

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                if (source == NestedScrollSource.UserInput && available.y > 0f)
                    Offset(0f, drag(available.y)) else Offset.Zero

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (distance <= 0f) return Velocity.Zero
                finish()
                return available
            }
        }
    }
    nestedScroll(connection).pointerInput(Unit) {
        detectVerticalDragGestures(
            onDragEnd = { finish() }, onDragCancel = { finish(cancelled = true) },
            onVerticalDrag = { change, amount ->
                if (amount > 0f || distance > 0f) { change.consume(); drag(amount) }
            })
    }.semantics { customActions = listOf(CustomAccessibilityAction(dismissLabel) { dismiss(); true }) }
}
