package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.theme.UiMetrics

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Alignment

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.swpp.licenseplanner.BuildConfig
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.swpp.licenseplanner.ui.theme.CalendarPhoneFill
import com.swpp.licenseplanner.ui.theme.CalendarPhoneStripe
import com.swpp.licenseplanner.ui.theme.CalendarStudyDone
import com.swpp.licenseplanner.ui.theme.CalendarStudyMissed
import com.swpp.licenseplanner.ui.theme.CalendarStudyPartly
import com.swpp.licenseplanner.ui.theme.CalendarStudyUnreported

/** One part of a help sheet: an optional color legend, then short lines. */
internal class HelpSection(val title: String, val lines: List<String>, val legend: List<Pair<HelpSwatch, String>> = emptyList())

internal enum class HelpSwatch { Done, Partly, Missed, Unreported, Phone, Conflict, Exam, WeeklyPreference, WeekAddition, WeekRest }

/** Screen-specific guidance, shown only where the related action is available. */
internal enum class ContextHelpTopic(val label: String, val title: String, val sections: List<HelpSection>) {
    CALENDAR(
        "시작 안내",
        "캘린더 사용하기",
        listOf(
            HelpSection("일정 색", listOf("테두리와 글자 색은 학습 상태예요. 진행률만큼 오른쪽부터 연하게 채워지고, 남은 부분은 흰색이에요."), listOf(
                HelpSwatch.Done to "다 했어요", HelpSwatch.Partly to "일부 했어요", HelpSwatch.Missed to "못 했어요",
                HelpSwatch.Unreported to "기록 없음", HelpSwatch.Phone to "휴대폰 일정", HelpSwatch.Conflict to "다른 일정과 충돌",
                HelpSwatch.Exam to "시험일",
            )),
            HelpSection("이동", listOf(
                "달력 빈 곳을 좌우로 밀면 이전·다음 기간으로 가요.",
                "☰ 계획 목록에서 년·월·주·일 보기와 표시할 계획을 골라요.",
                "월 보기에서 날짜를 누르거나 달력을 위로 밀면 날짜 상세를 열어요. 아래 목록을 좌우로 밀면 하루씩 바뀌어요.",
            )),
            HelpSection("일정 다루기", listOf(
                "일정을 누르면 자세히 보고 기록·삭제할 수 있어요.",
                "오늘 이후 일정을 길게 눌러 끌면 다른 날짜·시간으로 옮겨요. 이동 모드에서는 다시 길게 누르지 않아도 돼요.",
                "어제 이전 일정은 학습 기록을 남긴 뒤 같은 날짜 안에서만 시간을 바꿀 수 있어요. 오늘 일정은 시간이 지났어도 옮길 수 있어요.",
                "오늘부터 시험일까지는 본래 색으로, 그 밖의 기간은 회색으로 표시해요. 이동 중에는 선택한 계획의 시험일을 기준으로 해요.",
                "주·일 보기에서는 두 손가락으로 시간표를 확대·축소해요. 주 보기에서 가로로 벌리면 일 보기, 일 보기에서 모으면 주 보기로 바뀌어요.",
                "+ 버튼으로 학습 계획을 만들거나 학습 일정을 추가해요.",
                if (BuildConfig.DEMO_MODE) "데모 버전은 이 기기에서 시연용으로 계산해요." else "계획 생성과 조정은 서버에서 처리해요.",
            )),
            HelpSection("변경 미리보기", listOf(
                "깜빡이는 일정은 변경 예정이에요. 하단 창을 위로 밀면 상세 내용을 보고 아래로 밀면 접을 수 있어요.",
                "날짜와 시간을 조정한 뒤 ‘이동하기’ 또는 ‘적용하기’를 눌러 반영해요. 취소하면 해당 이동이나 변경을 반영하지 않아요.",
            )),
        ),
    ),
    SAVED_PLANS(
        "저장 안내",
        "저장된 계획",
        listOf(HelpSection("", listOf(
            "이 기기의 앱에 저장된 계획이에요.",
            "계획을 누르면 일정을 확인하고 조정할 수 있어요.",
            "앱의 계획과 휴대폰 캘린더 일정은 따로 관리돼요.",
        ))),
    ),
    AVAILABILITY(
        "공부 시간 안내",
        "공부 시간과 캘린더 읽기",
        listOf(
            HelpSection("팔레트 색상과 적용 범위", listOf(
                "빨강 · 매주 반복: 준비 기간의 모든 주에 같은 기본 시간으로 적용해요.",
                "파랑 · 이번 주 추가: 위에 표시된 주의 날짜 범위에만 공부 시간을 추가해요.",
                "회색 무늬 · 이번 주 휴식: 칠한 시간만 해당 주의 공부 배정에서 제외해요. 빈칸에도 칠할 수 있어요.",
                "팔레트 버튼을 누를 때마다 빨강 → 파랑 → 회색 순서로 바뀌어요. 색을 고르기만 하면 시간표는 바뀌지 않아요.",
            ), listOf(HelpSwatch.WeeklyPreference to "매주 반복", HelpSwatch.WeekAddition to "이번 주 추가", HelpSwatch.WeekRest to "이번 주 휴식")),
            HelpSection("공부 시간", listOf(
                "빈칸에서 끌면 칠하고, 칠한 칸에서 끌면 지워요. 30분 단위예요.",
                "왼쪽 시간 눈금을 끌면 위아래로 움직여요.",
                "첫 칸에서 정해진 칠하기·지우기 동작은 손을 놓을 때까지 유지돼요. ‘실행 취소’는 방금 드래그한 영역 전체를 되돌려요.",
                "분 단위가 필요하면 ‘설정’의 ‘분 단위로 직접 입력하기’를 쓰세요.",
            )),
            HelpSection("휴대폰 캘린더", listOf(
                "회색 일정 카드는 휴대폰 일정과 다른 활성 계획의 학습이에요. 읽기 전용이며, 새 공부 일정은 해당 시간을 피해서 배정해요.",
                "휴대폰 일정을 다시 읽으려면 ‘설정’에서 ‘캘린더 일정 불러오기’를 누르세요.",
                "준비 시작일부터 시험일 전까지의 바쁨·미정 일정만 피해서 계획해요.",
                "반복 일정은 날짜마다, 종일 일정은 그날 전체를 막아요.",
                "일정 제목은 읽거나 서버로 보내지 않아요. 권한 없이도 계획을 만들 수 있어요.",
            )),
        ),
    ),
    ADJUSTMENT(
        "조정 안내",
        "놓친 일정 조정하기",
        listOf(HelpSection("", listOf(
            "놓친 일정 하나를 고르면 시험일 전 가능한 시간으로 옮겨요. 주제와 길이는 그대로예요.",
            "‘시간 직접 옮기기’로 원하는 시간에 옮길 수 있어요.",
            "옮길 시간이 없으면 ‘캘린더에서 빈 시간 찾기’로 이번 한 번만 옮길 수 있어요.",
        ))),
    ),
    CALENDAR_EXPORT(
        "내보내기 안내",
        "캘린더에 일정 추가",
        listOf(HelpSection("", listOf(
            "공부 일정을 고른 휴대폰 캘린더에 새 일정으로 복사해요.",
            "앱에서 계획을 바꿔도 복사본은 바뀌거나 지워지지 않아요.",
            "다시 추가하면 중복될 수 있으니 기존 일정을 먼저 확인하세요.",
        ))),
    ),
    CERTIFICATION("자격증 선택 도움말", "학습 계획 시작하기", listOf(HelpSection("", listOf(
        "준비할 자격증을 선택하고 진단 평가와 공부 시간 설정을 진행해요.",
        "생성한 계획은 요약과 달력 미리보기에서 확인한 뒤 최종 확정해요.",
    )))),
    DIAGNOSIS("진단 평가 도움말", "진단 평가와 결과", listOf(HelpSection("", listOf(
        "모르면 ‘잘 모르겠어요’를 선택하세요. 현재 이해도를 기준으로 학습 시간을 배정해요.",
        "필수 문항 이후 답변에 맞는 맞춤 문항이 이어질 수 있어요. 문항 수 표시에서 구성을 확인하세요.",
        "자가 진단을 마치면 일정 변경 여부와 별개로 진단 기록을 저장해요. 결과를 반영한 재배정은 미리보기 후 선택할 수 있어요.",
    )))),
    SCHEDULE_SETUP("계획 설정 도움말", "기간과 공부 시간 설정", listOf(HelpSection("", listOf(
        "준비 시작일과 시험일, 실제로 공부할 수 있는 시간을 정해요. 시험일 전까지 학습을 배정해요.",
        "선호 시간을 바꾸어도 미리보기의 마지막 적용 전까지 기존 계획은 유지돼요.",
    )))),
    PLAN_SUMMARY("계획 요약 도움말", "계획 요약 확인하기", listOf(HelpSection("", listOf(
        "준비 기간과 학습 주제별 배정 시간을 확인하고 ‘일정 미리보기’로 달력 배치를 확인하세요.",
        "미리보기에서는 일정을 옮겨 조정할 수 있어요. 마지막 적용 전까지 변경 예정 상태예요.",
        "AI 코멘트 아이콘이 활성화되어 있으면 배정 설명을 볼 수 있어요. 내용이 없으면 비활성화돼요.",
    )))),
    PLAN_PROGRESS("학습 현황 도움말", "학습 현황 읽기", listOf(HelpSection("", listOf(
        "진행률 막대는 실제 학습량, 기준선은 현재까지의 예상 진행률이에요. 아래 문구로 앞서거나 뒤처진 정도를 확인해요.",
        "원 그래프의 색상 영역이나 범례를 누르면 해당 상태의 일정을 확인해요. 학습 주제별 시간 배정 그래프에서는 주제 상세로 이동해요.",
        "일정 목록의 항목을 누르면 해당 주의 달력에서 위치를 확인할 수 있어요.",
        "‘입력 바꿔 새 계획 만들기’는 이 계획의 저장된 입력을 불러와 별도 계획을 만들어요. 기존 계획과 학습 기록은 유지돼요.",
    )))),
    SESSION("학습 일정 도움말", "학습 기록과 일정 수정", listOf(HelpSection("", listOf(
        "진행률은 1% 단위로 조절하고 숫자를 눌러 직접 입력할 수 있어요. 0%는 ‘못 했어요’, 100%는 ‘다 했어요’로 선택돼요.",
        "이 화면의 학습 기록은 수정하면 바로 저장돼요. ‘날짜·시간 수정’과 ‘자동으로 옮기기’는 달력에서 변경 예정 위치를 보여줘요.",
        "종 아이콘에서 알람을 설정해요. 알림·정확한 알람 권한이 있어야 설정한 시각에 울릴 수 있어요.",
        "어제 이전 일정은 기록을 남긴 뒤 같은 날짜 안에서만 시간을 바꿀 수 있어요. 삭제 후에는 잠시 표시되는 ‘실행 취소’로 복구할 수 있어요.",
    )))),
    SETTINGS("설정 도움말", "캘린더와 알람 설정", listOf(HelpSection("", listOf(
        "캘린더 동기화는 선택한 휴대폰 일정을 읽어 표시하고 배정·충돌 확인에 반영해요. 앱의 학습 일정을 내보내는 기능과는 달라요.",
        "기본 학습 일정 알람은 개별 알람을 정하지 않은 일정에 적용해요. 초기값은 10분 전이에요.",
        "일정 색상은 학습 상태별로 바꿀 수 있어요. ‘기본값으로’를 누르면 원래 색상으로 돌아가요.",
    )))),
    HISTORY("진단 기록 도움말", "자가 진단 기록", listOf(HelpSection("", listOf(
        "진단 결과는 재배정을 적용하지 않아도 저장돼요. 기록이나 그래프의 점을 누르면 해당 회차 결과를 볼 수 있어요.",
        "점수는 해당 회차의 진단 결과예요. 실제 학습 진행률과는 다른 지표예요.",
    )))),
    ALLOCATION("배정 비교 도움말", "배정 시간 비교하기", listOf(HelpSection("", listOf(
        "주제별로 기존 배정 시간과 새 배정 시간, 늘거나 줄어든 양을 비교해요.",
        "아직 실제 일정은 바뀌지 않았어요. 다음 달력 미리보기에서 배치를 확인한 뒤 적용하세요.",
    )))),
    SEARCH("일정 검색 도움말", "일정 검색 범위", listOf(HelpSection("", listOf(
        "현재 보고 있는 달과 관계없이 활성 계획의 전체 기간 일정을 검색해요.",
        "검색 결과를 누르면 해당 일정이 있는 달력 위치로 이동해요.",
    )))),
    REPLANNING("재배정 도움말", "남은 학습 다시 배정하기", listOf(HelpSection("", listOf(
        "못 했거나 일부만 했거나 기록하지 않은 일정의 남은 분량을 고려해요. 과거 기록과 완료 일정은 유지해요.",
        "필요하면 시험일과 공부 선호 시간을 바꾸고, 주제별 시간 비교와 달력 미리보기를 확인하세요.",
        "미리보기에서 바꾼 날짜·시간은 마지막 ‘적용하기’를 눌러야 반영돼요. 취소하면 기존 계획을 유지해요.",
    )))),
    PLAN_LIST("계획 목록 도움말", "표시할 계획과 현황", listOf(HelpSection("", listOf(
        "스위치로 달력에 표시할 계획을 골라요. 비활성화하면 해당 계획의 학습 일정과 시험일을 숨겨요.",
        "막대는 실제 진행률, 기준선은 예상 진행률이에요. 예상보다 뒤처지면 붉은 시계가 표시돼요.",
        "계획 카드를 누르면 상세 현황을 보고, ‘충돌 일정’에서 시간이 겹치는 일정을 확인할 수 있어요.",
        "오른쪽 위 톱니바퀴에서 캘린더 동기화, 기본 알람, 일정 색상을 설정해요.",
    )))),
    STUDY_TIME("공부 시간 변경 도움말", "공부 시간 바꾸기", listOf(HelpSection("", listOf(
        "빨강은 매주 기본 시간, 파랑은 선택한 주의 추가 시간, 회색 무늬는 선택한 주의 휴식이에요. 주를 바꾸어 각각 편집할 수 있어요.",
        "새 공부 시간에 맞지 않는 앞으로의 일정만 남은 분량으로 다시 배치해요. 맞는 일정과 완료·과거 기록은 유지하고, 늘어난 시간을 새 일정으로 채우지는 않아요.",
        "영향받는 일정이 있으면 달력 미리보기에서 확인한 뒤 적용해요. 옮길 일정이 없으면 ‘저장하기’로 공부 시간만 저장해요.",
        "‘이 계획 다시 만들기’는 기존 입력으로 계획 전체를 새로 생성해 교체해요. 교체하면 이전 공부 기록이 지워지므로 새로 시작할 때 사용하세요.",
    )))),
}

/** The whole guidance as plain text: legend labels, then every line. */
internal val ContextHelpTopic.body: String
    get() = sections.joinToString("\n\n") { section ->
        (section.legend.map { it.second } + section.lines).joinToString(" ")
    }

@Composable
internal fun ContextHelpButton(topic: ContextHelpTopic, vararg additionalTopics: ContextHelpTopic) {
    var showing by rememberSaveable(topic) { mutableStateOf(false) }
    val topics = listOf(topic) + additionalTopics
    if (topic == ContextHelpTopic.CALENDAR) {
        IconButton(onClick = { showing = true }, modifier = Modifier.size(40.dp, 44.dp)
            .semantics { contentDescription = topic.label }) { CalendarIconGlyph(CalendarIcon.Help) }
    } else {
        IconButton(onClick = { showing = true }, modifier = Modifier.size(40.dp, 44.dp)
            .semantics { contentDescription = topics.joinToString(" · ") { it.label } }) {
            CalendarIconGlyph(CalendarIcon.Help, Color(0xFF5F6368), 21.dp)
        }
    }
    if (showing) Dialog(onDismissRequest = { showing = false }) {
        val scroll = rememberScrollState()
        Surface(modifier = Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * .82f).dp),
            shape = RoundedCornerShape(24.dp), color = Color.White) {
            Column(Modifier.helpScrollIndicator(scroll).verticalScroll(scroll).padding(horizontal = 24.dp, vertical = 22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (additionalTopics.isEmpty()) topic.title else "계획 안내", Modifier.weight(1f), fontSize = UiMetrics.DialogTitle,
                        fontWeight = FontWeight.SemiBold, color = Color(0xFF202124))
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).clickable(enabled = true, onClick = { showing = false })
                        .semantics { contentDescription = "안내 닫기" }, contentAlignment = Alignment.Center) {
                        CalendarIconGlyph(CalendarIcon.Close, if (true) Color(0xFF777777) else Color(0xFFA0A0A6))
                    }
                }
                for (entry in topics) {
                    if (topics.size > 1) Text(entry.title, Modifier.padding(top = 16.dp), fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold, color = Color(0xFF202124))
                    for (section in entry.sections) HelpSectionView(section)
                }
                Box(Modifier.padding(top = 22.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF2B8A57))
                    .clickable { showing = false }.padding(vertical = 13.dp), contentAlignment = Alignment.Center) {
                    Text("확인", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            }
        }
    }
}

/** Keep the scroll affordance visible while there is overflow, including when idle. */
internal fun Modifier.helpScrollIndicator(scroll: ScrollState, color: Color = Color(0xFF969A9E)): Modifier = drawWithContent {
    drawContent()
    if (scroll.maxValue > 0) {
        val inset = 14.dp.toPx()
        val track = (size.height - 2 * inset).coerceAtLeast(0f)
        val thumb = (track * size.height / (size.height + scroll.maxValue)).coerceAtLeast(24.dp.toPx()).coerceAtMost(track)
        val y = inset + (track - thumb) * scroll.value / scroll.maxValue
        drawLine(color.copy(alpha = .18f), androidx.compose.ui.geometry.Offset(size.width - 5.dp.toPx(), inset),
            androidx.compose.ui.geometry.Offset(size.width - 5.dp.toPx(), inset + track), 3.dp.toPx(), StrokeCap.Round)
        drawLine(color, androidx.compose.ui.geometry.Offset(size.width - 5.dp.toPx(), y),
            androidx.compose.ui.geometry.Offset(size.width - 5.dp.toPx(), y + thumb), 3.dp.toPx(), StrokeCap.Round)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HelpSectionView(section: HelpSection) {
    if (section.title.isNotEmpty()) Text(section.title, Modifier.padding(top = 18.dp, bottom = 8.dp), fontSize = 11.sp,
        fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp, color = Color(0xFF6D8273))
    else Spacer(Modifier.height(12.dp))
    if (section.legend.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)) {
        for ((swatch, label) in section.legend) Row(verticalAlignment = Alignment.CenterVertically) {
            HelpSample(swatch)
            Text(label, Modifier.padding(start = 6.dp), fontSize = 12.sp, color = Color(0xFF555555))
        }
    }
    for (line in section.lines) Row(Modifier.padding(top = 6.dp)) {
        Text("·", Modifier.padding(end = 6.dp), fontSize = 13.sp, color = Color(0xFF999999))
        Text(line, fontSize = 13.sp, lineHeight = 20.sp, color = Color(0xFF444444))
    }
}

@Composable
private fun HelpSample(swatch: HelpSwatch) {
    val shape = RoundedCornerShape(3.dp)
    val base = Modifier.size(22.dp, 12.dp).clip(shape)
    when (swatch) {
        HelpSwatch.WeeklyPreference, HelpSwatch.WeekAddition, HelpSwatch.WeekRest -> {
            val color = when (swatch) {
                HelpSwatch.WeeklyPreference -> TimeBrush.Weekly.color
                HelpSwatch.WeekAddition -> TimeBrush.Add.color
                else -> TimeBrush.Exclude.color
            }
            androidx.compose.foundation.Canvas(base.background(color.copy(alpha = .28f))) {
                if (swatch == HelpSwatch.WeekRest) for (line in 1..3) drawLine(color.copy(alpha = .6f),
                    androidx.compose.ui.geometry.Offset(0f, size.height * line / 4),
                    androidx.compose.ui.geometry.Offset(size.width, size.height * line / 4), 1.dp.toPx())
            }
        }
        HelpSwatch.Done, HelpSwatch.Partly, HelpSwatch.Missed, HelpSwatch.Unreported -> {
            val status = when (swatch) {
                HelpSwatch.Done -> com.swpp.licenseplanner.domain.StudyCheckInStatus.Done
                HelpSwatch.Partly -> com.swpp.licenseplanner.domain.StudyCheckInStatus.Partly
                HelpSwatch.Missed -> com.swpp.licenseplanner.domain.StudyCheckInStatus.Missed
                else -> null
            }
            val ink = calendarStudyInk(status)
            val filled = if (swatch == HelpSwatch.Done) 1f else if (swatch == HelpSwatch.Partly) .5f else 0f
            androidx.compose.foundation.Canvas(base.background(Color.White).border(1.dp, ink, shape)) {
                drawRect(ink.copy(alpha = .24f), androidx.compose.ui.geometry.Offset(size.width * (1 - filled), 0f),
                    androidx.compose.ui.geometry.Size(size.width * filled, size.height))
            }
        }
        HelpSwatch.Phone -> androidx.compose.foundation.Canvas(base.background(CalendarPhoneFill)) {
            var x = -size.height
            while (x < size.width) {
                drawLine(CalendarPhoneStripe, androidx.compose.ui.geometry.Offset(x, size.height),
                    androidx.compose.ui.geometry.Offset(x + size.height, 0f), 2.dp.toPx())
                x += 5.dp.toPx()
            }
        }
        HelpSwatch.Conflict -> WarningBadge(Modifier, 13.dp)
        HelpSwatch.Exam -> Text("시험일", Modifier.clip(shape).background(com.swpp.licenseplanner.ui.theme.CalendarExamFill).padding(horizontal = 4.dp, vertical = 1.dp),
            fontSize = 9.sp, fontWeight = FontWeight.Bold, color = com.swpp.licenseplanner.ui.theme.CalendarExamInk)
    }
}
