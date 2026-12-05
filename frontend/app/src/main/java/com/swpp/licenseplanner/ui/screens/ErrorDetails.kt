package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.components.DialogDismissButton
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp
import com.swpp.licenseplanner.data.ApiError
import com.swpp.licenseplanner.ui.developerMessage
import com.swpp.licenseplanner.ui.components.MutedBox
import com.swpp.licenseplanner.ui.components.SecondaryButton
import com.swpp.licenseplanner.ui.theme.Ink
import com.swpp.licenseplanner.ui.theme.InkBody
import com.swpp.licenseplanner.ui.theme.MonoStyles

/** Opt-in disclosure for the original diagnostic; it is hidden from the normal user-facing error. */
@Composable
fun ErrorDetails(error: ApiError) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    SecondaryButton(
        text = if (expanded) "세부 메시지 닫기" else "세부 메시지 보기",
        onClick = { expanded = !expanded },
    )
    if (expanded) {
        MutedBox {
            Text("개발자용 원본 오류 메시지", style = MaterialTheme.typography.titleSmall, color = Ink)
            SelectionContainer {
                Text(error.developerMessage(), style = MonoStyles.tag, color = InkBody)
            }
        }
    }
}

/** The original diagnostic in a dialog, for surfaces too small to expand it in place. */
@Composable
internal fun ErrorDetailsDialog(error: ApiError, onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("세부 메시지") },
        text = {
            androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                Text("개발자용 원본 오류 메시지예요. 길게 눌러 복사할 수 있어요.", style = MaterialTheme.typography.bodySmall, color = InkBody)
                SelectionContainer {
                    Text(error.developerMessage(), style = MonoStyles.tag, color = Ink,
                        modifier = androidx.compose.ui.Modifier.padding(top = 10.dp))
                }
            }
        },
        confirmButton = { DialogDismissButton(onClick = onDismiss) { Text("닫기") } },
    )
}

/** The same opt-in error dialog used by compact calendar and generation surfaces. */
@Composable
internal fun ErrorDetailsLink(error: ApiError) {
    var showing by rememberSaveable(error) { mutableStateOf(false) }
    androidx.compose.material3.TextButton(onClick = { showing = true },
        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = com.swpp.licenseplanner.ui.theme.UiColors.Ink)) {
        Text("세부 메시지 보기")
    }
    if (showing) ErrorDetailsDialog(error) { showing = false }
}
