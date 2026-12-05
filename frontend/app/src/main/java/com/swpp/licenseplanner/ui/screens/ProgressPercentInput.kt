package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.components.DialogDismissButton
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swpp.licenseplanner.domain.StudyCheckIn

/** The displayed percent opens an explicit, validated editor shared by both quick-report screens. */
@Composable
internal fun ProgressPercentInput(percent: Int, enabled: Boolean, onSubmit: (Int) -> Boolean,
    color: Color, fontSize: TextUnit = 15.sp) {
    var editing by rememberSaveable { mutableStateOf(false) }
    Text("$percent%", Modifier.clickable(enabled = enabled, role = Role.Button) { editing = true }
        .padding(horizontal = 6.dp, vertical = 6.dp)
        .semantics { contentDescription = "학습 진행률 $percent%, 직접 입력" },
        fontSize = fontSize, fontWeight = FontWeight.SemiBold, color = color)
    if (!editing) return
    var input by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(percent.toString(), TextRange(0, percent.toString().length)))
    }
    var refused by remember { mutableStateOf(false) }
    val parsed = StudyCheckIn.parsePercent(input.text)
    val focus = remember { FocusRequester() }
    fun confirm() {
        val value = parsed ?: return
        if (enabled && onSubmit(value)) editing = false else refused = true
    }
    AlertDialog(onDismissRequest = { editing = false },
        title = { Text("학습 진행률 직접 입력") },
        text = {
            Column {
                OutlinedTextField(input, onValueChange = { input = it; refused = false }, singleLine = true,
                    label = { Text("진행률") }, suffix = { Text("%") },
                    isError = input.text.isNotEmpty() && parsed == null,
                    supportingText = { Text("0~100 사이의 정수를 입력해주세요.") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { confirm() }),
                    modifier = Modifier.focusRequester(focus).semantics { contentDescription = "진행률 직접 입력" })
                if (refused) Text("지금은 저장할 수 없어요. 잠시 후 다시 시도해주세요.", color = Color(0xFFC23039))
            }
        },
        confirmButton = { TextButton(onClick = ::confirm, enabled = parsed != null && enabled) { Text("적용하기") } },
        dismissButton = { DialogDismissButton(onClick = { editing = false }) { Text("취소") } })
    LaunchedEffect(Unit) { focus.requestFocus() }
}
