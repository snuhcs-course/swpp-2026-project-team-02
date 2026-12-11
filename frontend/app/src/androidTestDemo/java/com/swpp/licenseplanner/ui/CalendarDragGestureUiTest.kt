package com.swpp.licenseplanner.ui

import android.os.SystemClock
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.swpp.licenseplanner.ui.screens.CalendarEntry
import com.swpp.licenseplanner.ui.screens.CalendarMoveDraft
import com.swpp.licenseplanner.ui.screens.CalendarMoveState
import com.swpp.licenseplanner.ui.screens.calendarMoveHandle
import com.swpp.licenseplanner.ui.screens.calendarMoveTracking
import java.time.LocalDateTime
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Real touch events avoid Espresso's InputManager reflection on newer Android images. */
@RunWith(AndroidJUnit4::class)
class CalendarDragGestureUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var host: ActivityScenario<ComponentActivity>? = null
    private var bounds = Rect.Zero
    private val start = LocalDateTime.of(2026, 12, 15, 10, 0)
    private val entry = CalendarEntry(1, "study-1", "Study", start, start.plusHours(1))

    @After fun close() { host?.close() }

    private fun show(open: Boolean): CalendarMoveState {
        val state = CalendarMoveState()
        if (open) state.open(CalendarMoveDraft(entry, start, timed = true))
        state.timeColumns[start.toLocalDate()] = Rect(0f, 0f, 4000f, 4000f)
        state.minutePx = 1f
        host = ActivityScenario.launch(ComponentActivity::class.java).also { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    Box(Modifier.fillMaxSize().calendarMoveTracking(state)) {
                        Box(Modifier.size(200.dp).onGloballyPositioned { bounds = it.boundsInWindow() }
                            .calendarMoveHandle(state, entry, timed = true, enabled = true))
                    }
                }
            }
        }
        instrumentation.waitForIdleSync()
        SystemClock.sleep(150)
        return state
    }

    private fun gesture(drag: Boolean) {
        assertFalse(bounds.isEmpty)
        val down = SystemClock.uptimeMillis()
        val x = bounds.center.x
        val y = bounds.top + bounds.height / 4
        fun send(action: Int, targetY: Float) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, targetY, 0)
            try { check(instrumentation.uiAutomation.injectInputEvent(event, true)) }
            finally { event.recycle() }
        }
        send(MotionEvent.ACTION_DOWN, y)
        if (drag) for (step in 1..4) {
            SystemClock.sleep(16)
            send(MotionEvent.ACTION_MOVE, y + bounds.height / 2 * step / 4)
        }
        send(MotionEvent.ACTION_UP, if (drag) y + bounds.height / 2 else y)
        instrumentation.waitForIdleSync()
    }

    @Test fun openMoveCanBeDraggedWithoutHolding() {
        val state = show(open = true)
        gesture(drag = true)
        host!!.onActivity {
            assertNotNull(state.draft)
            assertTrue(state.draft!!.start > start)
            assertFalse(state.dragging)
            assertNull(state.holdFeedback)
        }
    }

    @Test fun ordinaryCalendarStillRequiresHolding() {
        val state = show(open = false)
        gesture(drag = true)
        host!!.onActivity { assertNull(state.draft) }
    }

    @Test fun tappingOpenMoveKeepsItsPreview() {
        val state = show(open = true)
        gesture(drag = false)
        host!!.onActivity {
            assertEquals(start, state.draft?.start)
            assertFalse(state.dragging)
        }
    }
}
