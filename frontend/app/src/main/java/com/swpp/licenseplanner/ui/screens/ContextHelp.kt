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
                "월 보기 아래 목록은 손잡이를 끌어 펼치고, 좌우로 밀면 하루씩 바뀌어요.",
            )),
            HelpSection("일정 다루기", listOf(
                "일정을 누르면 자세히 보고 기록·삭제할 수 있어요.",
                "앞으로의 일정을 길게 눌러 끌면 다른 날짜·시간으로 옮겨요.",
                "+ 버튼으로 학습 계획을 만들거나 학습 일정을 추가해요.",
                if (BuildConfig.DEMO_MODE) "데모 버전은 이 기기에서 시연용으로 계산해요." else "계획 생성과 조정은 서버에서 처리해요.",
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
        Surface(shape = RoundedCornerShape(24.dp), color = Color.White) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 22.dp)) {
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
