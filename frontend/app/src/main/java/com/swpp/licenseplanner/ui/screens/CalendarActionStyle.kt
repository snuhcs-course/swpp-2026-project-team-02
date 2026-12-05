package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.theme.UiColors
import androidx.compose.ui.unit.dp

/** Shared appearance for calendar actions, independent of calendar view or placement. */
internal object CalendarActionStyle {
    val size = 40.dp
    val toggleSize = 56.dp
    val elevation = 2.dp
    val foreground = UiColors.Ink
    val selectedForeground = UiColors.Surface
    val background = UiColors.Surface
    val selectedBackground = UiColors.ActionSelected
}
