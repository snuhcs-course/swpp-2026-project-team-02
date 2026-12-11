package com.swpp.licenseplanner.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties

/** Short guidance belongs to the current dialog; never open a second modal help dialog. */
internal enum class PopupHelpTopic(val label: String, val body: String) {
    TODAY("오늘의 일정 도움말", "진행률을 조절하고 ‘저장하기’를 누르면 반영돼요. 일정을 누르면 상세 화면을 열어요. 저장 전 변경은 닫으면 반영되지 않아요."),
    ADD_SESSION("일정 추가 도움말", "계획과 학습명, 날짜·시간을 정해 일정을 추가해요. 종 아이콘에서 개별 알람을 고를 수 있어요. 겹치는 일정이 있으면 추가 전에 확인해요."),
    EXAM("시험일 변경 도움말", "새 시험일을 고른 뒤 변경해요. 남은 학습 일정 조정이 필요한 경우 변경 예정을 먼저 확인해요. 마지막 적용 전까지 기존 일정을 유지해요."),
    REPLAN_CHOICE("재배정 방식 도움말", "‘자가 진단하기’는 현재 이해도를 확인한 뒤 재배정으로 이어져요. ‘바로 재배정하기’는 새 진단 없이 남은 학습량으로 진행해요."),
    REMAINING("남은 학습 재배정 도움말", "완료한 분량과 과거 기록은 유지하고 남은 분량을 다시 배정해요. 지난 미확인 일정은 미완료로 계산해요. 미리보기의 마지막 적용 전에는 일정이 바뀌지 않아요."),
    CONFLICTS("충돌 일정 도움말", "같은 시간에 겹치는 일정을 모아 보여줘요. 항목을 누르면 주 보기에서 확인해요. 자동 수정은 배치 가능한 만큼 미리 보여주며, 직접 조정한 뒤 적용할 수 있어요."),
    SYNC("캘린더 동기화 도움말", "선택한 캘린더의 일정을 읽어 표시하고 공부 시간 배정과 충돌 확인에 사용해요. 학습 일정을 휴대폰 캘린더에 추가하지는 않아요."),
    EXPORT("캘린더 내보내기 도움말", "학습 일정을 선택한 캘린더에 복사해요. 앱에서 변경해도 복사본은 바뀌지 않아요. 다시 내보내면 중복될 수 있어요."),
    REMINDER("알람 설정 도움말", "‘기본값 사용’은 설정 화면의 기본 알람을 따라요. 개별 시간을 고르면 이 일정에만 적용돼요. 알림·정확한 알람 권한이 필요하며 이미 지난 알람은 울리지 않아요."),
    DEFAULT_REMINDER("기본 알람 도움말", "개별 알람을 정하지 않은 모든 학습 일정에 적용해요. 초기값은 10분 전이에요. ‘없음’을 고르면 기본 알람을 끄며, 개별 알람 설정은 유지해요."),
    STUDY_TIME("공부 시간 변경 도움말", "매주 반복되는 공부 시간을 바꿔요. 새 시간에 맞지 않는 앞으로의 일정만 다시 배치해요. 완료·과거 일정은 유지하고 늘어난 시간을 새 일정으로 채우지는 않아요."),
}

@Composable
internal fun PopupHelpButton(topic: PopupHelpTopic) {
    var showing by remember(topic) { mutableStateOf(false) }
    val offset = with(LocalDensity.current) { 44.dp.roundToPx() }
    val maxHeight = (LocalConfiguration.current.screenHeightDp * .38f).dp
    Box(Modifier.size(40.dp, 44.dp)) {
        IconButton(onClick = { showing = !showing }, modifier = Modifier.fillMaxSize()
            .semantics { contentDescription = topic.label }) {
            CalendarIconGlyph(CalendarIcon.Help, Color(0xFF5F6368), 21.dp)
        }
        if (showing) Popup(alignment = Alignment.TopEnd, offset = IntOffset(0, offset),
            onDismissRequest = { showing = false },
            properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true)) {
            // The focusable popup consumes outside dismissal: it cannot submit or close its parent.
            Box(Modifier.widthIn(max = 280.dp).padding(horizontal = 8.dp)) {
                Surface(Modifier.padding(top = 7.dp), color = Color(0xFF303438),
                    shape = RoundedCornerShape(12.dp), shadowElevation = 6.dp) {
                    Text(topic.body, Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState()).padding(14.dp),
                        color = Color.White, fontSize = 12.sp, lineHeight = 20.sp)
                }
                Canvas(Modifier.align(Alignment.TopEnd).padding(end = 9.dp).size(14.dp, 8.dp)) {
                    drawPath(Path().apply { moveTo(0f, size.height); lineTo(size.width / 2, 0f)
                        lineTo(size.width, size.height); close() }, Color(0xFF303438))
                }
            }
        }
    }
}

@Composable
internal fun PopupHelpTitle(title: String, topic: PopupHelpTopic) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = com.swpp.licenseplanner.ui.theme.UiMetrics.DialogTitle,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        PopupHelpButton(topic)
    }
}
