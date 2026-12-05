package com.swpp.licenseplanner.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Active controls use white with a foreground color, or a filled background with white content.
 * Black and gray are valid foreground colors; neutral actions must not be forced to brand green.
 * Multi-line choices keep white cards with accent outlines/checks. Disabled overlays,
 * calendar study-status fills, preference blocks, period shades and charts retain their semantics.
 */
internal object UiColors {
    val Action = Color(0xFF2B8A57)
    val Preview = Color(0xFF326AC4)
    val Surface = Color.White
    val ActionSelected = Action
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
    val SectionTitle = 17.sp
    val Body = 14.sp
    val Caption = 12.sp
    val CardInset = 18.dp
    val SectionGap = 18.dp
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

/** Color describes the action's outcome, independently of its label or placement. */
enum class ButtonIntent { Commit, Preview, Dismiss }

internal object UiButtonColors {
    fun background(intent: ButtonIntent) = when (intent) {
        ButtonIntent.Commit -> UiColors.Action
        ButtonIntent.Preview -> UiColors.Preview
        ButtonIntent.Dismiss -> UiColors.Surface
    }
    fun foreground(intent: ButtonIntent) = if (intent == ButtonIntent.Dismiss) UiColors.Ink else UiColors.Surface
    fun border(intent: ButtonIntent) = if (intent == ButtonIntent.Dismiss) Color(0xFFD0D2D6) else Color.Transparent
}
