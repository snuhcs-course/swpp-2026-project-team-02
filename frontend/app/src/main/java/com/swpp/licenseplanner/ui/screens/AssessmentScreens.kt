package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.components.DialogDismissButton
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swpp.licenseplanner.R
import com.swpp.licenseplanner.domain.LocalTopics
import com.swpp.licenseplanner.domain.PlanFormState
import com.swpp.licenseplanner.domain.Question
import com.swpp.licenseplanner.domain.QuestionResult
import com.swpp.licenseplanner.domain.Scoring
import com.swpp.licenseplanner.domain.UNKNOWN_KEY
import com.swpp.licenseplanner.domain.UNKNOWN_LABEL
import com.swpp.licenseplanner.domain.formatPoints
import com.swpp.licenseplanner.ui.QuestionLoadState
import com.swpp.licenseplanner.ui.components.AppScreen
import com.swpp.licenseplanner.ui.components.ChoiceCard
import com.swpp.licenseplanner.ui.components.Heading
import com.swpp.licenseplanner.ui.components.LoadingBlock
import com.swpp.licenseplanner.ui.components.NavIcon
import com.swpp.licenseplanner.ui.components.Note
import com.swpp.licenseplanner.ui.components.OutlinedCard
import com.swpp.licenseplanner.ui.components.PrimaryButton
import com.swpp.licenseplanner.ui.components.ProgressTrack
import com.swpp.licenseplanner.ui.components.SecondaryButton
import com.swpp.licenseplanner.ui.theme.Ink
import com.swpp.licenseplanner.ui.theme.CorrectGreen
import com.swpp.licenseplanner.ui.theme.Divider
import com.swpp.licenseplanner.ui.theme.InkBody
import com.swpp.licenseplanner.ui.theme.InkSecondary
import com.swpp.licenseplanner.ui.theme.MonoStyles
import com.swpp.licenseplanner.ui.theme.Outline
import com.swpp.licenseplanner.ui.theme.WrongRed
import com.swpp.licenseplanner.ui.userMessage

/**
 * Adapted from frame 2005:253: one loaded example question at a time with
 * loaded-count progress, the local example label, answer cards, and “모르겠음”.
 * Loading starts on first entry; the ViewModel ignores repeats after success.
 */
@Composable
fun QuestionsScreen(
    form: PlanFormState,
    loadState: QuestionLoadState,
    index: Int,
    onShowQuestion: (Int) -> Unit,
    onLoad: () -> Unit,
    onAnswer: (questionId: Int, choiceKey: String) -> Unit,
    onExit: () -> Unit,
    onFinished: () -> Unit,
    onClose: (() -> Unit)? = null,
    restoredAnswers: Boolean = false,
) {
    LaunchedEffect(Unit) { onLoad() }
    val questions = form.presentedQuestions
    val loaded = loadState == QuestionLoadState.Loaded && questions.isNotEmpty()
    BackHandler(enabled = loaded && index > 0) { onShowQuestion(index - 1) }

    val question = questions.getOrNull(index.coerceAtMost(questions.lastIndex))
    val selected = question?.let { form.answers[it.id] }
    val isLast = index >= questions.lastIndex
    // Close asks first only when loaded questions have at least one answer; answers stay either way.
    var confirmClose by rememberSaveable { mutableStateOf(false) }
    if (confirmClose && loaded && form.answers.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { confirmClose = false },
            title = { Text("예시 문항을 닫을까요?") },
            text = { Text("고른 답은 그대로 남아요. 다시 풀면 1번 문항부터 고른 답이 보여요.") },
            confirmButton = {
                DialogDismissButton(onClick = { confirmClose = false; onExit() }) { Text("닫기") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClose = false }) { Text("계속 풀기") }
            },
        )
    }

    CreationFrame(
        stage = CreationStage.Diagnosis,
        title = if (restoredAnswers) "저장된 진단을 확인해요" else "예시 문항으로 확인해요",
        description = if (restoredAnswers) "계획 생성에 사용한 저장된 문항과 답안을 불러왔어요. 필요한 답을 바꿔 새 계획에 사용할 수 있어요."
            else if (questions.any { it.source != null }) "출처가 표시된 기출 연습 문항이에요. 모르면 ‘잘 모르겠어요’를 골라 주세요."
            else "예시로 만든 문항이에요. 실제 기출이나 검증된 진단이 아니에요. 모르면 ‘잘 모르겠어요’를 골라 주세요. 0점으로 계산돼요.",
        onBack = { if (loaded && form.answers.isNotEmpty()) confirmClose = true else onExit() },
        onClose = onClose,
        action = if (loaded && question != null) CreationAction(
            text = if (isLast) "결과 보기" else "다음",
            enabled = selected != null,
            onClick = { if (isLast) onFinished() else onShowQuestion(index + 1) },
            note = null,
            secondary = if (index > 0) ("이전 문항" to { onShowQuestion(index - 1) }) else null,
        ) else null,
    ) {
        when {
            loadState is QuestionLoadState.Failure -> {
                Text("예시 문항을 불러오지 못했어요", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = CreationInk)
                Text(loadState.error.userMessage(), Modifier.padding(top = 6.dp, bottom = 10.dp), fontSize = 12.sp, color = CreationMuted)
                ErrorDetails(loadState.error)
                Note("입력한 시험, 날짜, 실력은 그대로 있어요.")
                Spacer(Modifier.height(12.dp))
                PrimaryButton("다시 시도", onLoad)
                Spacer(Modifier.height(8.dp))
                SecondaryButton("이전으로", onExit)
            }
            !loaded || question == null -> LoadingBlock("예시 문항을 불러오는 중이에요")
            else -> CreationQuestion(question, index, questions.size, LocalTopics.labelFor(form.certificationId, question.id), selected, onAnswer,
                requiredCount = form.attempt?.takeIf { it.mode == "adaptive" }?.groups?.size)
        }
    }
}

/** What the learner sees for the reserved unknown choice; the submitted label stays [UNKNOWN_LABEL]. */
internal const val UNKNOWN_CHOICE_TEXT = "잘 모르겠어요"

/** A result row's status, the learner's answer and the correct answer as shown on screen. */
internal fun questionResultTexts(result: QuestionResult, correctAnswer: String?): Triple<String, String?, String?> = when (result) {
    QuestionResult.Correct -> Triple("정답", correctAnswer, correctAnswer)
    is QuestionResult.Wrong -> Triple("오답", result.chosen, result.correct)
    is QuestionResult.Unknown -> Triple(UNKNOWN_CHOICE_TEXT, UNKNOWN_CHOICE_TEXT, result.correct)
}

/** Keep adaptive stages explicit even before the follow-up questions have been selected. */
internal fun assessmentQuestionCountLabel(index: Int, count: Int, requiredCount: Int?): String {
    val required = requiredCount?.takeIf { it > 0 } ?: return "${index + 1} / $count"
    return if (index < required) "${index + 1}/$required(필수)+$required(맞춤)"
    else "$required(필수)+${index - required + 1}/$required(맞춤)"
}

/** The prototype's diagnosis question: a numbered legend and radio-style answer rows, ending with 잘 모르겠어요. */
@Composable
internal fun CreationQuestion(
    question: Question, index: Int, count: Int, topic: String, selected: String?, onAnswer: (Int, String) -> Unit,
    requiredCount: Int? = null,
) {
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        CreationCertLabel("예시 단원 · $topic")
        Spacer(Modifier.weight(1f))
        Text(assessmentQuestionCountLabel(index, count, requiredCount), Modifier.padding(top = 6.dp), fontSize = 11.sp, color = CreationMuted)
    }
    val total = requiredCount?.takeIf { it > 0 }?.times(2) ?: count
    ProgressTrack((index + 1).toFloat() / total)
    Row(Modifier.padding(top = 22.dp, bottom = 12.dp)) {
        Text("%02d".format(index + 1), Modifier.padding(end = 6.dp, top = 2.dp), fontSize = 12.sp, color = Color(0xFF4B8B61),
            fontWeight = FontWeight.SemiBold)
        Text(question.prompt, fontSize = 15.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold, color = CreationInk)
    }
    question.source?.let { Text("출처: $it", fontSize = 11.sp, color = CreationMuted, modifier = Modifier.padding(bottom = 8.dp)) }
    Column(Modifier.selectableGroup()) {
        (question.answerChoices.toList() + (UNKNOWN_KEY to UNKNOWN_CHOICE_TEXT)).forEach { (key, choice) ->
            val chosen = selected == key
            val shape = RoundedCornerShape(9.dp)
            Row(Modifier.padding(bottom = 7.dp).fillMaxWidth().clip(shape).background(Color.White)
                .border(1.dp, if (chosen) Color(0xFF78AA88) else Color(0xFFE6E6E9), shape)
                .selectable(chosen, role = Role.RadioButton) { onAnswer(question.id, key) }
                .padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(16.dp).clip(CircleShape).border(1.5.dp, if (chosen) CreationGreen else Color(0xFFBBBBBB), CircleShape),
                    contentAlignment = Alignment.Center) {
                    if (chosen) Box(Modifier.size(8.dp).clip(CircleShape).background(CreationGreen))
                }
                Text(choice, Modifier.padding(start = 9.dp),
                    style = if (choice.all { it.code < 128 }) MonoStyles.answer.copy(fontSize = 13.sp)
                        else MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp), color = CreationInk)
            }
        }
    }
}

/** One example question: count and topic, progress, the prompt, answer cards, “모르겠음” and its label note. */
@Composable
internal fun QuizQuestion(
    question: Question,
    index: Int,
    count: Int,
    topic: String,
    selected: String?,
    label: String,
    onAnswer: (questionId: Int, choiceKey: String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Text(
                "${count}문항 중 ${index + 1}번째",
                style = MaterialTheme.typography.bodySmall,
                color = InkBody,
                modifier = Modifier.weight(1f),
            )
            Text("예시 단원: $topic", style = MaterialTheme.typography.bodySmall, color = InkBody)
        }
        ProgressTrack((index + 1).toFloat() / count)
    }
    Text(question.prompt, style = MaterialTheme.typography.titleLarge, color = Ink)
    question.source?.let { Text("출처: $it", style = MaterialTheme.typography.bodySmall, color = InkBody) }
    // The answer cards and “모르겠음” form one single-choice group driven by the caller's answers.
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((key, choice) in question.answerChoices) {
                ChoiceCard(selected = selected == key, onClick = { onAnswer(question.id, key) }, choiceLabel = choice) {
                    Text(
                        choice,
                        style = if (choice.all { it.code < 128 }) MonoStyles.answer else MaterialTheme.typography.bodyLarge,
                        color = Ink,
                    )
                }
            }
        }
        SecondaryButton(UNKNOWN_CHOICE_TEXT, onClick = { onAnswer(question.id, UNKNOWN_KEY) }, selected = selected == UNKNOWN_KEY)
    }
    Note(label)
}

/**
 * Adapted from frame 2005:287: earned/possible points per local example label.
 * The AI time, practical readiness and estimate cards are intentionally omitted.
 */
@Composable
fun ResultsScreen(form: PlanFormState, onBack: () -> Unit, onContinue: () -> Unit, onClose: (() -> Unit)? = null) {
    val questions = form.baselineQuestions
    val presented = form.presentedQuestions
    val correct = questions.count { Scoring.isCorrect(it, form.answers[it.id]) }
    CreationFrame(
        stage = CreationStage.Diagnosis,
        title = "진단 결과예요",
        description = "${questions.size}문항 중 ${correct}문항 정답. ‘잘 모르겠어요’는 0점이에요.",
        onBack = onBack, onClose = onClose,
        action = CreationAction("다음", onClick = onContinue, note = null),
    ) {
        DiagnosisSummary("진단 결과 · $correct / ${questions.size}",
            when {
                questions.isNotEmpty() && correct == questions.size -> "실전 문제로 실력을 다져요"
                correct == 0 -> "기초부터 차근차근 시작해요"
                else -> "헷갈리는 개념부터 보완해요"
            },
            "진단에서 점수가 낮은 단원을 먼저 학습하도록 구성해요.")
        CreationSection("단원별 점수", "단원별 예시 문항 점수예요. 공부 계획의 단원 구분은 이 결과와 다를 수 있어요.") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (score in Scoring.topicScores(form.certificationId, questions, form.answers)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(score.topic, fontSize = 12.sp, color = CreationInk, modifier = Modifier.weight(1f))
                            Text("${formatPoints(score.earned)}/${formatPoints(score.possible)}", style = MonoStyles.number, color = CreationInk)
                        }
                        ProgressTrack((score.earned / score.possible).toFloat())
                    }
                }
            }
        }
        if (form.allAnswered) {
            CreationSection("문항별 결과") {
                presented.forEachIndexed { index, question ->
                    if (index > 0) HorizontalDivider(color = Divider)
                    if (question !in questions) Text("추가 확인 문항", fontSize = 11.sp, color = CreationMuted)
                    QuestionResultRow(index + 1, question.prompt, Scoring.questionResult(question, form.answers.getValue(question.id)))
                    question.source?.let { Text("출처: $it", fontSize = 11.sp, color = CreationMuted) }
                }
            }
        }
    }
}

/**
 * One question's result. [correctAnswer] also shows the answers of a correct question, and
 * [explanation] adds the authored explanation below them.
 */
@Composable
internal fun QuestionResultRow(number: Int, prompt: String, result: QuestionResult, correctAnswer: String? = null,
                               explanation: String? = null) {
    val (status, chosen, correct) = questionResultTexts(result, correctAnswer)
    val color = if (result == QuestionResult.Correct) CorrectGreen else WrongRed
    val icon = if (result == QuestionResult.Correct) R.drawable.ic_result_correct else R.drawable.ic_result_wrong
    Column(
        Modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = "문항 $number $status" +
                (chosen?.let { ", 내 답 $it, 정답 $correct" } ?: "") + ", $prompt" +
                (explanation?.let { ", 해설 $it" } ?: "")
        }.padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("문항 $number", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = Ink)
            Text(prompt, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = InkBody)
            Row(
                Modifier.border(1.dp, color, RoundedCornerShape(4.dp))
                    .padding(start = 4.dp, end = 6.dp, top = 1.dp, bottom = 1.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(icon), contentDescription = null, Modifier.size(14.dp), tint = color)
                Text(status, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = color)
            }
        }
        if (chosen != null && correct != null) {
            val style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, color = InkSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("내 답 $chosen", Modifier.weight(1f, fill = false), style = style,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("·", style = style)
                Text("정답 $correct", Modifier.weight(1f, fill = false), style = style,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (explanation != null) {
            Text("해설: $explanation", style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = InkBody)
        }
    }
}
