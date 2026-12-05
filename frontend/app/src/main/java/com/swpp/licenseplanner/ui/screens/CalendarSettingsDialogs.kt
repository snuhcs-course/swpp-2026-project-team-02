package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.components.DialogDismissButton
import com.swpp.licenseplanner.ui.theme.UiMetrics

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swpp.licenseplanner.ui.CalendarSyncSelection
import com.swpp.licenseplanner.ui.theme.*

@Composable
internal fun CalendarSyncDialog(state: CalendarSyncSelection, onToggle: (Long) -> Unit, onCancel: () -> Unit,
    onSync: () -> Unit, onRetry: () -> Unit, onPermission: () -> Unit) {
    AlertDialog(onDismissRequest = { if (!state.applying) onCancel() }, title = { Text("동기화할 캘린더 선택") },
        text = {
            Column(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * .6f).dp)
                .verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("선택한 캘린더의 일정만 표시하고, 공부 시간 배정과 충돌 확인에 반영해요.", fontSize = 13.sp, lineHeight = 20.sp)
                when {
                    state.loading -> CircularProgressIndicator(Modifier.size(28.dp).align(Alignment.CenterHorizontally))
                    state.needsPermission -> {
                        Text("휴대폰 캘린더 목록을 보려면 읽기 권한이 필요해요.")
                        TextButton(onClick = onPermission) { Text("권한 허용") }
                    }
                    state.calendars.isEmpty() && state.error == null -> Text("동기화할 캘린더가 없어요. 휴대폰의 캘린더 계정을 확인해 주세요.")
                }
                state.calendars.forEach { calendar ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .toggleable(calendar.id in state.selected, enabled = !state.applying, role = Role.Checkbox,
                            onValueChange = { onToggle(calendar.id) }).padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(calendar.id in state.selected, onCheckedChange = null, enabled = !state.applying)
                        Text(calendar.label, Modifier.weight(1f).padding(start = 8.dp), fontSize = 14.sp)
                    }
                }
                state.error?.let { Text(it, color = Color(0xFFC23039), fontSize = 12.sp) }
                if (state.error != null && !state.applying) TextButton(onClick = onRetry) { Text("다시 불러오기") }
            }
        }, confirmButton = {
            TextButton(onClick = onSync, enabled = !state.loading && !state.applying && !state.needsPermission && state.selected.isNotEmpty()) {
                if (state.applying) CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp)
                Text(if (state.applying) "동기화 중…" else "동기화", Modifier.padding(start = if (state.applying) 8.dp else 0.dp))
            }
        }, dismissButton = { DialogDismissButton(onClick = onCancel, enabled = !state.applying) { Text("취소") } })
}

@Composable
internal fun ScheduleColorSettings(onChange: (ScheduleColor, Long) -> Unit, onReset: () -> Unit) {
    var editing by rememberSaveable { mutableStateOf<ScheduleColor?>(null) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(UiMetrics.CardRadius)).background(Color.White).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("일정 색상", Modifier.weight(1f), fontSize = UiMetrics.SectionTitle, fontWeight = FontWeight.SemiBold, color = CreationInk)
            TextButton(onClick = onReset) { Text("기본값으로", fontSize = 12.sp) }
        }
        Text("상태별 색상을 선택해 변경하세요.",
            fontSize = 12.sp, lineHeight = 20.sp, color = CreationMuted)
        ScheduleColor.entries.forEach { key ->
            val color = ScheduleColors.color(key)
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { editing = key }
                .semantics(mergeDescendants = true) { contentDescription = "${key.label} 색상 변경" }.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(30.dp).clip(CircleShape).background(color).border(1.dp, Color(0x22000000), CircleShape))
                Text(key.label, Modifier.weight(1f), fontSize = 13.sp, color = CreationInk)
                Text("#%06X".format(color.toArgb() and 0xFFFFFF), fontSize = 11.sp, color = CreationMuted)
            }
        }
    }
    editing?.let { key ->
        androidx.compose.runtime.key(key) { ScheduleColorDialog(key, onCancel = { editing = null }, onApply = { value -> onChange(key, value); editing = null }) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduleColorDialog(key: ScheduleColor, onCancel: () -> Unit, onApply: (Long) -> Unit) {
    var hex by rememberSaveable { mutableStateOf("#%06X".format(ScheduleColors.color(key).toArgb() and 0xFFFFFF)) }
    val parsed = parseScheduleColor(hex)
    val color = parsed?.let { Color(it) } ?: ScheduleColors.color(key)
    val swatches = listOf(0xFF48A66C, 0xFF4285C5, 0xFF7B61B5, 0xFF229A9B, 0xFFF2CE55, 0xFFE99341,
        0xFFD85A61, 0xFFCA6599, 0xFF8C6D52, 0xFF55585F, 0xFF8F969E, 0xFFE2E2E5)
    AlertDialog(onDismissRequest = onCancel, title = { Text("${key.label} 색상") }, text = {
        Column(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * .6f).dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(10.dp)).background(Color.White).border(1.dp, color, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxWidth(.5f).fillMaxHeight().align(Alignment.CenterEnd).background(color.copy(alpha = .24f)))
                Text("일정 색상 미리보기", color = if (color.luminance() > .5f) Color(0xFF444444) else color, fontSize = 13.sp)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                swatches.forEach { argb ->
                    val label = "#%06X".format(argb and 0xFFFFFF)
                    Box(Modifier.size(38.dp).clip(CircleShape).background(Color(argb))
                        .clickable(role = Role.Button) { hex = label }.semantics { contentDescription = "$label 선택" }, contentAlignment = Alignment.Center) {
                        if (parsed == argb) Text("✓", color = if (Color(argb).luminance() > .5f) Color.Black else Color.White)
                    }
                }
            }
            OutlinedTextField(hex, onValueChange = { hex = it.take(7).uppercase() }, singleLine = true,
                label = { Text("색상 코드 (#RRGGBB)") }, isError = parsed == null, modifier = Modifier.fillMaxWidth(),
                supportingText = { if (parsed == null) Text("6자리 색상 코드를 입력해 주세요. 예: #48A66C") })
            TextButton(onClick = { hex = "#%06X".format(key.defaultArgb and 0xFFFFFF) }) { Text("이 색상 기본값") }
        }
    }, confirmButton = { TextButton(onClick = { parsed?.let(onApply) }, enabled = parsed != null) { Text("적용하기") } },
        dismissButton = { DialogDismissButton(onClick = onCancel) { Text("취소") } })
}
