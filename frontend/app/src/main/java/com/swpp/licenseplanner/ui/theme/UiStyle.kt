package com.swpp.licenseplanner.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** App controls use stable brand colors; study-status colors remain separately customizable. */
internal object UiColors {
    val Action = Color(0xFF2B8A57)
    val Ink = Color(0xFF202124)
    val Muted = Color(0xFF888888)
    val Background = Color(0xFFF7F7F8)
    val Border = Color(0xFFDCE3DE)
    val Secondary = Color(0xFFEEEEF1)
    val DisabledSurface = Color(0xFFE5E5E8)
    val DisabledInk = Color(0xFFA0A0A6)
    val Error = Color(0xFFC23039)
}

internal object UiMetrics {
    val CardRadius = 20.dp
    val PageInset = 18.dp
    val PageTitle = 24.sp
    val PageTitleLine = 32.sp
    val DialogTitle = 20.sp
    val ToolbarHeight = 62.dp
    val ToolbarTitle = 19.sp
    val IconTarget = 44.dp
    val IconSize = 23.dp
    val ControlRadius = 12.dp
    val ButtonHeight = 48.dp
    val PreviewActionTopInset = 8.dp
    val PreviewActionHeight = 40.dp
    val PreviewActionBottomInset = 8.dp
    val PreviewTitle = 18.sp
    val PreviewTitleLine = 22.sp
    val PreviewCaption = 11.sp
    val PreviewCaptionLine = 14.sp
    val PreviewBody = 11.sp
    val PreviewBodyLine = 17.sp
    val PreviewActionLabel = 13.sp
}
