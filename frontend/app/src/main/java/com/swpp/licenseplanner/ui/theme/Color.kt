package com.swpp.licenseplanner.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

// Grayscale tokens from the Figma frames.
val Ink = Color(0xFF1A1A1A)
val InkBody = Color(0xFF3D3D3D)
val InkSecondary = Color(0xFF525252)
val InkMuted = Color(0xFF5A5A5A)
val ControlBorder = Color(0xFF8A8A8A)
val Outline = Color(0xFFC7C7C7)
val Divider = Color(0xFFE2E2E2)
val OnInkSecondary = Color(0xFFE6E6E6)
val MutedSurface = Color(0xFFF3F3F3)
val Paper = Color(0xFFFFFFFF)
val CorrectGreen = Color(0xFF1B7A3A)
val WrongRed = Color(0xFFC62828)

internal val CalendarStudyDone get() = ScheduleColors.color(ScheduleColor.Done)
internal val CalendarStudyPartly get() = ScheduleColors.color(ScheduleColor.Partly)
internal val CalendarStudyMissed get() = ScheduleColors.color(ScheduleColor.Missed)
internal val CalendarStudyUnreported get() = ScheduleColors.color(ScheduleColor.Unknown)
internal val CalendarPhoneStripe get() = if (ScheduleColor.Phone !in ScheduleColors.overrides) Color(0xFFACADB1)
    else androidx.compose.ui.graphics.lerp(CalendarPhoneFill, if (CalendarPhoneFill.luminance() < .4f) Color.White else Color.Black, .28f)
internal val CalendarPhoneFill get() = ScheduleColors.color(ScheduleColor.Phone)
internal val CalendarExamInk get() = ScheduleColors.color(ScheduleColor.Exam)
internal val CalendarExamFill get() = if (ScheduleColor.Exam !in ScheduleColors.overrides) Color(0xFFFFE7E9)
    else androidx.compose.ui.graphics.lerp(CalendarExamInk, Color.White, .86f)
internal val CalendarPastShade = Color(0x1F000000)
internal val CalendarWarning get() = ScheduleColors.color(ScheduleColor.Conflict)
