package com.swpp.licenseplanner.ui.screens

import androidx.compose.animation.animateBounds
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val LocalCalendarBottomContainer = staticCompositionLocalOf { false }
internal val LocalCalendarBottomDirectResize = staticCompositionLocalOf<(Boolean) -> Unit> { {} }

/** One surface owns the background, system inset and height for every calendar bottom mode. */
@Composable
internal fun CalendarBottomContainer(visible: Boolean, preview: Boolean, navigationPadding: Boolean = true, topOverlay: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit) {
    var directResize by remember { mutableStateOf(false) }
    val motion = calendarAnimationsEnabled(LocalContext.current.contentResolver)
    val corner by animateDpAsState(if (preview) 25.dp else 0.dp, if (motion) tween(280) else snap(), label = "bottom corner")
    val shadow by animateDpAsState(if (preview) 14.dp else 0.dp, if (motion) tween(280) else snap(), label = "bottom shadow")
    Surface(Modifier.fillMaxWidth().testTag("calendar-bottom-container"), color = Color.White,
        shape = RoundedCornerShape(topStart = corner, topEnd = corner), shadowElevation = shadow) {
        Box {
        CompositionLocalProvider(LocalCalendarBottomContainer provides true,
            LocalCalendarBottomDirectResize provides { directResize = it }) {
            // Remeasure the contents at the current height instead of clipping a final-size layout.
            // Anchor shorter incoming content at the bottom, including the first collapse frame.
            LookaheadScope {
                Column(Modifier.fillMaxWidth().animateBounds(this, boundsTransform = { _, _ ->
                    if (motion && !directResize) tween(280) else snap()
                }), verticalArrangement = Arrangement.Bottom) {
                    if (visible) Column(Modifier.fillMaxWidth().then(if (navigationPadding) Modifier.navigationBarsPadding() else Modifier), content = content)
                }
            }
        }
        topOverlay?.invoke()
        }
    }
}

/** Standalone previews retain their original frame; hosted content delegates framing to the owner. */
@Composable
internal fun CalendarPanelSurface(modifier: Modifier = Modifier, shape: Shape = RectangleShape,
    color: Color = Color.White, shadowElevation: Dp = 0.dp, content: @Composable () -> Unit) {
    if (LocalCalendarBottomContainer.current) Box(modifier) { content() }
    else Surface(modifier, shape = shape, color = color, shadowElevation = shadowElevation, content = content)
}

@Composable
internal fun Modifier.calendarPanelNavigationPadding(): Modifier =
    if (LocalCalendarBottomContainer.current) this else navigationBarsPadding()
