package com.swpp.licenseplanner.diagnostics

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import com.swpp.licenseplanner.ui.components.InfoRow
import com.swpp.licenseplanner.ui.components.Note
import com.swpp.licenseplanner.ui.components.SecondaryButton

internal const val QA_CRASH_ACTION = "QA: 앱 강제 종료"
internal const val QA_ANR_ACTION = "QA: 30초 응답 없음"

/** QA builds add the stability triggers to the participation dialog. */
@Composable
fun ColumnScope.EvaluatorDiagnosticsExtras() = EvaluatorQaControls()

/** Each trigger runs only on its own tap; the build's reserved version code marks its reports. */
@Composable
fun EvaluatorQaControls() {
    InfoRow("QA 도구", "QA 빌드 전용")
    Note(
        "앱 강제 종료는 바로 오류로 앱을 닫아요. 응답 없음은 30초 동안 화면을 멈춰요. 누른 뒤 화면을 한 번 더 " +
            "터치하고, 시스템 창이 뜨면 앱 닫기를 고르세요. 다시 열면 보내지 않은 오류 보고를 고를 수 있어요.",
    )
    SecondaryButton(QA_CRASH_ACTION, { QaStabilityTriggers.crash() })
    SecondaryButton(QA_ANR_ACTION, { QaStabilityTriggers.blockMainThread() })
}
