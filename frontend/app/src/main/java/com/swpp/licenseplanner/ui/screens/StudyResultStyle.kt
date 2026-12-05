package com.swpp.licenseplanner.ui.screens

import androidx.compose.ui.graphics.Color
import com.swpp.licenseplanner.domain.StudyCheckInStatus
import com.swpp.licenseplanner.ui.theme.UiColors

/** Shared result-action colors; calendar schedule colors remain independently customizable. */
internal fun studyResultAccent(status: StudyCheckInStatus): Color = when (status) {
    StudyCheckInStatus.Missed -> UiColors.Error
    StudyCheckInStatus.Partly -> Color(0xFFB58A16)
    StudyCheckInStatus.Done -> UiColors.Action
}
