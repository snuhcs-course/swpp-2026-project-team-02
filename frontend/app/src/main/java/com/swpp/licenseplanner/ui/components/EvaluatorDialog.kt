package com.swpp.licenseplanner.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.swpp.licenseplanner.ui.EvaluatorPanel
import com.swpp.licenseplanner.ui.PendingReports
import com.swpp.licenseplanner.ui.UsageDiagnostics
import com.swpp.licenseplanner.ui.theme.Paper

internal const val EVALUATOR_ENTRY = "테스트 참여 및 피드백"

internal fun usageDiagnosticsLabel(state: UsageDiagnostics) = when (state) {
    UsageDiagnostics.Off -> "꺼짐"
    UsageDiagnostics.On -> "켜짐"
    UsageDiagnostics.Unavailable -> "사용할 수 없음"
}

internal val USAGE_DIAGNOSTICS_NOTICE = listOf(
    "사용 진단을 켜면 기능을 시작하고 마친 결과, 걸린 시간, 앱 버전과 테스트 단계를 Google Firebase로 보내요. " +
        "팀은 기능별 사용 횟수와 성공 여부를 확인하는 데만 써요.",
    "계획과 일정, 캘린더, 문제 답과 점수, 직접 입력한 글은 보내지 않아요. 켜지 않아도 모든 기능을 그대로 쓸 수 있어요.",
    "언제든 여기서 끌 수 있어요. 끄면 바로 보내지 않고, 아직 보내지 않은 진단 정보를 기기에서 지워요. " +
        "이미 보낸 정보는 팀이 정한 기간 동안 따로 관리한 뒤 삭제해요.",
)

internal const val PENDING_REPORTS_TITLE = "보내지 않은 오류 보고가 있어요"
internal const val SEND_REPORTS = "보내기"
internal const val DISCARD_REPORTS = "삭제"

internal fun pendingReportsLabel(state: PendingReports) = when (state) {
    PendingReports.None -> "없음"
    PendingReports.Pending, PendingReports.ActionFailed -> "보내지 않음"
    PendingReports.Sent -> "보냈어요"
    PendingReports.Discarded -> "삭제했어요"
}

internal const val PENDING_REPORTS_NOTICE =
    "앱이 갑자기 닫히거나 응답하지 않았을 때 기기에 남은 보고예요. 보내기를 누를 때만 기기 모델, Android 버전, " +
        "앱 버전과 오류가 난 코드 위치를 Google Firebase로 보내요. 사용 진단 설정과는 따로 정해요."

/**
 * Crash and ANR reports awaiting the tester's choice: nothing while none are waiting, otherwise
 * the notice with 보내기 and 삭제, then the outcome once the tester has chosen.
 */
@Composable
fun PendingReportsSection(state: PendingReports, onSend: () -> Unit, onDiscard: () -> Unit) {
    if (state == PendingReports.None) return
    InfoRow("오류 보고", pendingReportsLabel(state))
    if (state == PendingReports.Pending || state == PendingReports.ActionFailed) {
        Note(PENDING_REPORTS_NOTICE)
        if (state == PendingReports.ActionFailed) {
            AlertCard("오류 보고를 처리하지 못했어요", "보고는 기기에 그대로 있어요. 다시 골라 주세요.")
        }
        PrimaryButton(SEND_REPORTS, onSend)
        SecondaryButton(DISCARD_REPORTS, onDiscard)
    }
}

/**
 * Offered on Home when a launch finds waiting reports. Closing leaves them waiting; the
 * participation dialog still offers them.
 */
@Composable
fun PendingReportsDialog(state: PendingReports, onSend: () -> Unit, onDiscard: () -> Unit, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose) {
        Surface(shape = MaterialTheme.shapes.large, color = Paper) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Heading(PENDING_REPORTS_TITLE, "닫으면 보고는 기기에 남고, ${EVALUATOR_ENTRY}에서 다시 고를 수 있어요.")
                PendingReportsSection(state, onSend, onDiscard)
                SecondaryButton("닫기", onClose)
            }
        }
    }
}

/**
 * The evaluator build's participation dialog: the opt-in usage diagnostics notice and choice,
 * followed by [pendingReports] (any crash or freeze report awaiting the tester's choice) and,
 * when the panel offers it, [problemReport], then any build-specific [extras]. Content scrolls at large text or in landscape.
 */
@Composable
fun EvaluatorDialog(
    panel: EvaluatorPanel,
    onUsageDiagnostics: (Boolean) -> Unit,
    onClose: () -> Unit,
    pendingReports: @Composable ColumnScope.() -> Unit = {},
    problemReport: @Composable ColumnScope.() -> Unit = {},
    extras: @Composable ColumnScope.() -> Unit = {},
) {
    Dialog(onDismissRequest = onClose) {
        Surface(shape = MaterialTheme.shapes.large, color = Paper) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Heading(EVALUATOR_ENTRY, "평가용 앱에서만 보여요.")
                USAGE_DIAGNOSTICS_NOTICE.forEach { Note(it) }
                InfoRow("사용 진단", usageDiagnosticsLabel(panel.usageDiagnostics))
                when (panel.usageDiagnostics) {
                    UsageDiagnostics.Off -> PrimaryButton("동의하고 사용 진단 켜기", { onUsageDiagnostics(true) })
                    UsageDiagnostics.On -> SecondaryButton("사용 진단 끄기", { onUsageDiagnostics(false) })
                    UsageDiagnostics.Unavailable -> AlertCard(
                        "사용 진단을 쓸 수 없어요",
                        "진단 도구를 시작하지 못해 아무것도 보내지 않아요. 앱의 다른 기능은 그대로 쓸 수 있어요.",
                    )
                }
                pendingReports()
                if (panel.offersProblemReport) problemReport()
                extras()
                SecondaryButton("닫기", onClose)
            }
        }
    }
}
