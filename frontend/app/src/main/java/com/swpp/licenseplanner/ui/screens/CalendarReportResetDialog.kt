package com.swpp.licenseplanner.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.swpp.licenseplanner.domain.CalendarTimeEdit
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.plansAfterTimeEdits
import com.swpp.licenseplanner.ui.components.DialogDismissButton
import com.swpp.licenseplanner.ui.theme.UiColors
import com.swpp.licenseplanner.ui.theme.UiMetrics
import java.time.LocalDate

/** Consent applies only to these source records, destinations and date. Changes require a fresh warning. */
internal data class CalendarReportResetConsent(
    val sources: List<SessionPlan>, val edits: List<CalendarTimeEdit>, val today: LocalDate, val count: Int,
)

internal fun calendarReportResetConsent(sources: List<SessionPlan>, edits: List<CalendarTimeEdit>, today: LocalDate): CalendarReportResetConsent? {
    val candidates = plansAfterTimeEdits(sources, edits).associateBy { it.ordinal }
    val count = sources.sumOf { it.movedReportIds(candidates.getValue(it.ordinal).current, today).size }
    return if (count == 0) null else CalendarReportResetConsent(sources.toList(), edits.toList(), today, count)
}

internal data class CalendarReportResetPrompt(val consent: CalendarReportResetConsent, val proceed: () -> Unit)

@Composable
internal fun CalendarReportResetDialog(count: Int, onCancel: () -> Unit, onMove: () -> Unit) {
    AlertDialog(onDismissRequest = onCancel,
        title = { Text("학습률 초기화 안내") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("미래 일정에는 학습률을 기록할 수 없어요.")
            Text("내일 이후로 이동하면 ${if (count > 1) "${count}개 일정에 " else ""}기록한 학습률이 초기화되어 ‘미확인’으로 바뀝니다.")
        } },
        confirmButton = { Button(onClick = onMove, shape = RoundedCornerShape(UiMetrics.ControlRadius),
            colors = ButtonDefaults.buttonColors(containerColor = UiColors.Action, contentColor = UiColors.Surface)) {
            Text("초기화하고 이동하기")
        } },
        dismissButton = { DialogDismissButton(onClick = onCancel) { Text("취소") } })
}
