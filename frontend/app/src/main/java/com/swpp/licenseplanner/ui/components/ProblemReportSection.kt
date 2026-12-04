package com.swpp.licenseplanner.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import com.swpp.licenseplanner.diagnostics.ReportFormOpener
import com.swpp.licenseplanner.diagnostics.ReportMetadata
import com.swpp.licenseplanner.ui.ProblemReport
import com.swpp.licenseplanner.ui.theme.Ink
import com.swpp.licenseplanner.ui.theme.InkBody

internal const val PROBLEM_REPORT = "문제 신고"
internal const val OPEN_REPORT_FORM = "신고 양식 열기"
internal const val COPY_REPORT_DETAILS = "정보 복사"
internal const val REPORT_FORM_UNAVAILABLE = "신고 양식을 열 수 없어요"

internal const val PROBLEM_REPORT_NOTICE =
    "앱에서 문제가 생기면 신고 양식으로 알려 주세요. 양식을 열기 전에 함께 전달할 정보를 먼저 보여 드려요."

internal const val PROBLEM_REPORT_PREVIEW_NOTICE =
    "신고 양식에 아래 정보만 미리 채워져요. 계획과 일정, 캘린더, 문제 답과 점수, 사용 진단 정보는 전달하지 않아요. " +
        "양식은 브라우저에서 열리고, 내용을 확인한 뒤 직접 제출해야 팀에 보내져요."

/**
 * Beta's 문제 신고: the action, then the details the form will receive, then the browser
 * form or, when it cannot open, the same details to copy.
 */
@Composable
fun ProblemReportSection(
    state: ProblemReport,
    onStart: () -> Unit,
    onOpen: (ReportFormOpener) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    when (state) {
        ProblemReport.Closed -> {
            Note(PROBLEM_REPORT_NOTICE)
            SecondaryButton(PROBLEM_REPORT, onStart)
        }
        is ProblemReport.Preview -> {
            Text("문제 신고에 함께 전달할 정보", style = MaterialTheme.typography.titleSmall, color = Ink)
            MetadataRows(state.metadata)
            Note(PROBLEM_REPORT_PREVIEW_NOTICE)
            PrimaryButton(OPEN_REPORT_FORM, { onOpen(browserOpener(context)) })
            SecondaryButton("취소", onClose)
        }
        is ProblemReport.Opened -> {
            InfoRow(PROBLEM_REPORT, "양식을 열었어요")
            Note("브라우저에서 내용을 확인하고 제출해 주세요. 제출하지 않고 닫으면 아무것도 보내지 않아요.")
            SecondaryButton("완료", onClose)
        }
        is ProblemReport.CannotOpen -> {
            var copied by rememberSaveable { mutableStateOf(false) }
            AlertCard(
                REPORT_FORM_UNAVAILABLE,
                "이 기기에서 양식을 열 앱을 찾지 못했어요. 아래 정보를 복사해 안내받은 곳으로 문제를 알려 주세요. " +
                    "앱의 다른 기능은 그대로 쓸 수 있어요.",
            )
            MutedBox {
                SelectionContainer {
                    Text(state.metadata.copyText, style = MaterialTheme.typography.bodyMedium, color = InkBody)
                }
            }
            PrimaryButton(
                if (copied) "복사했어요" else COPY_REPORT_DETAILS,
                { copied = copyToClipboard(context, state.metadata.copyText) || copied },
            )
            SecondaryButton("완료", onClose)
        }
    }
}

@Composable
private fun MetadataRows(metadata: ReportMetadata) {
    metadata.rows.forEach { (label, value) -> InfoRow(label, value) }
}

/** Opens the form in whatever browsable app the device has; false when none can. */
private fun browserOpener(context: Context) = ReportFormOpener { url ->
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
    }.isSuccess
}

private fun copyToClipboard(context: Context, text: String): Boolean = runCatching {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return false
    clipboard.setPrimaryClip(ClipData.newPlainText(PROBLEM_REPORT, text))
}.isSuccess
