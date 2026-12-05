package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.theme.UiMetrics

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun CalendarSettingsScreen(display: CalendarDisplay, onBack: () -> Unit,
    onRefresh: () -> Unit, onPermissions: () -> Unit,
    sync: com.swpp.licenseplanner.ui.CalendarSyncSelection? = null,
    onToggleCalendar: (Long) -> Unit = {}, onCancelSync: () -> Unit = {}, onConfirmSync: () -> Unit = {},
    onRetrySync: () -> Unit = {}, onSyncPermission: () -> Unit = {},
    onColorChange: (com.swpp.licenseplanner.ui.theme.ScheduleColor, Long) -> Unit = { _, _ -> }, onResetColors: () -> Unit = {}) {
    BackHandler(onBack = onBack)
    CreationFrame(CreationStage.Schedule, title = "캘린더", description = null,
        onBack = onBack, action = null, toolbarTitle = "설정", showStages = false, eyebrow = "앱 설정") {
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(UiMetrics.CardRadius)).background(Color.White).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("캘린더 동기화", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = CreationInk)
            Text("휴대폰 일정을 다시 불러오고 학습 일정과 겹치는지 확인해요.", fontSize = 12.sp,
                lineHeight = 20.sp, color = CreationMuted)
            Text(when (display) {
                CalendarDisplay.Loading -> "휴대폰 일정을 불러오는 중이에요."
                CalendarDisplay.PermissionMissing -> "캘린더 읽기 권한이 필요해요."
                CalendarDisplay.Unavailable -> "휴대폰 일정을 불러오지 못했어요. 다시 시도해 주세요."
                is CalendarDisplay.Ready -> "현재 달력 범위의 휴대폰 일정 ${display.events.size}개를 표시하고 있어요."
            }, fontSize = 12.sp, lineHeight = 20.sp, color = CreationMuted)
            CreationButton(if (display == CalendarDisplay.Loading) "동기화 중…" else "캘린더 동기화",
                Modifier.fillMaxWidth(), CreationGreen, Color.White, display != CalendarDisplay.Loading,
                busy = display == CalendarDisplay.Loading, onClick = onRefresh)
            OutlinedButton(onClick = onPermissions, modifier = Modifier.fillMaxWidth().heightIn(min = UiMetrics.ButtonHeight),
                shape = RoundedCornerShape(UiMetrics.ControlRadius)) { Text("캘린더 권한 설정", fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
        }
        ScheduleColorSettings(onColorChange, onResetColors)
        }
    }
    sync?.let { CalendarSyncDialog(it, onToggleCalendar, onCancelSync, onConfirmSync, onRetrySync, onSyncPermission) }
}
