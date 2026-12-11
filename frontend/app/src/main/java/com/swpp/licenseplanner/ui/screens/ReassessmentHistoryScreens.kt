package com.swpp.licenseplanner.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swpp.licenseplanner.domain.QuestionResult
import com.swpp.licenseplanner.domain.ReassessmentRecord
import com.swpp.licenseplanner.domain.ReassessmentRecordAnswer
import com.swpp.licenseplanner.domain.ReassessmentResult
import com.swpp.licenseplanner.domain.ReassessmentTopicScore
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.UNKNOWN_KEY
import java.time.LocalDate

/** How many of the newest records the plan detail lists; the full list shows every one. */
internal const val REASSESSMENT_SECTION_LIMIT = 5

internal const val REASSESSMENT_HISTORY_EMPTY = "아직 재진단 기록이 없어요."
internal const val REASSESSMENT_DEMO_RECORD = "예시 기록"
internal const val REASSESSMENT_RECORD_NOTE = "이 기록은 이 기기에 저장된 결과예요. 보기만 할 수 있고, 계획을 바꾸거나 서버에 요청하지 않아요."

private val HistoryGreen = Color(0xFF2B8A57)
private val HistoryGray = Color(0xFF999999)
private val HistoryDivider = Color(0xFFEEEEEE)

/** One record as a list row; [index] is its position in the plan's history, oldest first. */
internal data class ReassessmentRow(
    val index: Int,
    val title: String,
    val date: String,
    val score: String,
    val isDemo: Boolean,
) {
    /** What a screen reader says for the row. */
    val accessibleName: String get() = "$title, $date, 점수 $score" + if (isDemo) ", $REASSESSMENT_DEMO_RECORD" else ""
}

/** “1차 재진단” for the record at zero-based [index] of a plan's history. */
internal fun reassessmentTitle(index: Int): String = "${index + 1}차 재진단"

/** “12/18 (67%)”. */
internal fun reassessmentScoreText(record: ReassessmentRecord): String = "${record.correct}/${record.total} (${record.scorePercent}%)"

internal fun reassessmentDateText(date: LocalDate): String = "%d.%02d.%02d".format(date.year, date.monthValue, date.dayOfMonth)

/** The newest [limit] records as rows, newest first, each numbered from the oldest record. */
internal fun reassessmentRows(records: List<ReassessmentRecord>, isDemo: Boolean, limit: Int = Int.MAX_VALUE): List<ReassessmentRow> =
    records.withIndex().toList().takeLast(limit).reversed().map { (index, record) ->
        ReassessmentRow(index, reassessmentTitle(index), reassessmentDateText(record.date), reassessmentScoreText(record), isDemo)
    }

/** “처음 진단 50% → 이번 진단 75%”, or “기록 없음” where the first diagnostic did not cover the topic. */
internal fun reassessmentTopicText(topic: ReassessmentTopicScore): String =
    "처음 진단 ${topic.beforePercent?.let { "$it%" } ?: "기록 없음"} → 이번 진단 ${topic.afterPercent}%"

private fun ReassessmentRecordAnswer.optionText(key: String): String = "$key. ${options[key] ?: key}"

/** The saved question's result as the live results show it. */
internal fun ReassessmentRecordAnswer.questionResult(): QuestionResult = when (result) {
    ReassessmentResult.CORRECT -> QuestionResult.Correct
    ReassessmentResult.WRONG -> QuestionResult.Wrong(optionText(chosen), optionText(correctAnswer))
    ReassessmentResult.UNKNOWN -> QuestionResult.Unknown(optionText(correctAnswer))
}

/** The correct option as text, which the results row shows for a correct answer too. */
internal fun ReassessmentRecordAnswer.correctOptionText(): String = optionText(correctAnswer)

/** Every option in the order it was shown, with the learner's choice and the correct one marked in words. */
internal fun ReassessmentRecordAnswer.optionLines(): List<String> = options.keys.map { key ->
    val marks = listOfNotNull("내 답".takeIf { key == chosen }, "정답".takeIf { key == correctAnswer })
    optionText(key) + if (marks.isEmpty()) "" else " (${marks.joinToString(", ")})"
}.let { lines -> if (chosen == UNKNOWN_KEY) lines + "잘 모르겠어요 (내 답)" else lines }

/** The plan detail's history card: the newest records and the way to the full list. */
@Composable
internal fun ReassessmentHistorySection(
    records: List<ReassessmentRecord>,
    isDemo: Boolean,
    onOpenRecord: (Int) -> Unit,
    onShowAll: () -> Unit,
) {
    HistoryHeading("재진단 기록")
    DetailCard(vertical = 6.dp) {
        if (records.isEmpty()) Text(REASSESSMENT_HISTORY_EMPTY, Modifier.padding(vertical = 15.dp).testTag("reassessment-history-empty"),
            fontSize = 13.sp, color = HistoryGray)
        reassessmentRows(records, isDemo, REASSESSMENT_SECTION_LIMIT).forEachIndexed { position, row ->
            if (position > 0) HorizontalDivider(color = HistoryDivider)
            ReassessmentRowView(row) { onOpenRecord(row.index) }
        }
        if (records.isNotEmpty()) {
            HorizontalDivider(color = HistoryDivider)
            Row(Modifier.fillMaxWidth().testTag("reassessment-history-all").clickable(role = Role.Button, onClick = onShowAll)
                .padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("전체 진단 기록", Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF202124))
                Text("›", fontSize = 18.sp, color = Color(0xFFAAAAAA))
            }
        }
    }
}

@Composable
private fun HistoryHeading(text: String) {
    Text(text, Modifier.padding(start = 8.dp, end = 8.dp, top = 25.dp, bottom = 12.dp)
        .semantics { heading() }, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun DemoTag() {
    Text(REASSESSMENT_DEMO_RECORD, Modifier.clip(RoundedCornerShape(6.dp)).background(Color.White)
        .padding(horizontal = 6.dp, vertical = 2.dp), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF427651))
}

@Composable
private fun ReassessmentRowView(row: ReassessmentRow, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().testTag("reassessment-record-${row.index + 1}").clickable(role = Role.Button, onClick = onOpen)
        .padding(vertical = 13.dp).semantics(mergeDescendants = true) { contentDescription = row.accessibleName },
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(row.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF202124))
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(row.date, fontSize = 11.sp, color = HistoryGray)
                if (row.isDemo) DemoTag()
            }
        }
        Text(row.score, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = HistoryGreen)
        Text("›", Modifier.padding(start = 10.dp), fontSize = 18.sp, color = Color(0xFFAAAAAA))
    }
}

/** 「전체 진단 기록」: every record of [plan], newest first. */
@Composable
internal fun ReassessmentHistoryScreen(plan: SessionPlan, onOpenRecord: (Int) -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val rows = reassessmentRows(plan.reassessments, plan.isDemo)
    DetailPage("전체 진단 기록", onBack, helpTopic = ContextHelpTopic.HISTORY) {
        Text(plan.displayName, Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp), fontSize = 12.sp, color = Color(0xFF777777))
        Text(if (rows.isEmpty()) REASSESSMENT_HISTORY_EMPTY else "총 ${rows.size}회 · 기록을 누르면 그날의 결과를 볼 수 있어요.",
            Modifier.padding(start = 8.dp, end = 8.dp, bottom = 14.dp), fontSize = 11.sp, lineHeight = 20.sp, color = HistoryGray)
        if (rows.isNotEmpty()) DetailCard(vertical = 6.dp) {
            rows.forEachIndexed { position, row ->
                if (position > 0) HorizontalDivider(color = HistoryDivider)
                ReassessmentRowView(row) { onOpenRecord(row.index) }
            }
        }
    }
}

/**
 * One saved reassessment, read-only: its date and score, the topics before and after, and every
 * question as it was shown. Everything comes from [record]; nothing here changes the plan or
 * sends a request.
 */
@Composable
internal fun ReassessmentRecordScreen(plan: SessionPlan, index: Int, record: ReassessmentRecord, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val title = reassessmentTitle(index)
    DetailPage(title, onBack, helpTopic = ContextHelpTopic.HISTORY) {
        Row(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(plan.displayName, fontSize = 12.sp, color = Color(0xFF777777))
            if (plan.isDemo) DemoTag()
        }
        DetailCard {
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
                contentDescription = "$title, ${reassessmentDateText(record.date)}, 점수 ${reassessmentScoreText(record)}"
            }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("진단 결과", fontSize = 13.sp, color = Color(0xFF666666))
                    Text(reassessmentDateText(record.date), Modifier.padding(top = 4.dp), fontSize = 11.sp, color = HistoryGray)
                }
                Text(reassessmentScoreText(record), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = HistoryGreen)
            }
        }
        Text(REASSESSMENT_RECORD_NOTE, Modifier.padding(start = 8.dp, end = 8.dp, top = 10.dp), fontSize = 11.sp, lineHeight = 20.sp,
            color = HistoryGray)
        if (record.topics.isNotEmpty()) {
            HistoryHeading("단원별 점수")
            DetailCard {
                record.topics.forEachIndexed { position, topic ->
                    if (position > 0) HorizontalDivider(color = HistoryDivider, modifier = Modifier.padding(vertical = 10.dp))
                    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(topic.topic, fontSize = 13.sp, color = Color(0xFF333333))
                            Text(reassessmentTopicText(topic), Modifier.padding(top = 3.dp), fontSize = 11.sp, color = HistoryGray)
                        }
                        Text("${topic.afterPercent}%", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = HistoryGreen)
                    }
                }
            }
        }
        HistoryHeading("문항별 결과")
        DetailCard(vertical = 6.dp) {
            record.answers.forEachIndexed { number, answer ->
                if (number > 0) HorizontalDivider(color = HistoryDivider)
                QuestionResultRow(number + 1, answer.prompt, answer.questionResult(), correctAnswer = answer.correctOptionText(),
                    explanation = answer.explanation.ifBlank { null })
                answer.source?.let { Text("출처: $it", fontSize = 11.sp, color = HistoryGray) }
                Column(Modifier.padding(start = 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    answer.optionLines().forEach { line -> Text(line, fontSize = 12.sp, lineHeight = 18.sp, color = Color(0xFF666666)) }
                }
            }
        }
    }
}
