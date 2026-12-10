package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.theme.ButtonIntent
import com.swpp.licenseplanner.ui.theme.UiButtonColors
import androidx.activity.compose.BackHandler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.swpp.licenseplanner.BuildConfig
import com.swpp.licenseplanner.ui.GenerationState
import com.swpp.licenseplanner.ui.PlanStorage
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swpp.licenseplanner.ui.userMessage

/**
 * Loading while the single request is in flight; back asks whether to cancel generation or stay.
 * Errors offer retry of the same request and a way back to edit.
 * A new plan's summary is shown once it is saved on the device; the navigation host routes success and
 * the demo shortfall away. If saving fails, the plan can be saved again or viewed unsaved.
 */
@Composable
fun GenerateScreen(
    state: GenerationState,
    storage: PlanStorage,
    onRetry: () -> Unit,
    onEdit: () -> Unit,
    onRetrySave: () -> Unit,
    onShowPlan: () -> Unit,
    onCancelGeneration: () -> Unit,
) {
    val saving = state is GenerationState.Success && storage == PlanStorage.Saving
    var showCancelDialog by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = state == GenerationState.Loading || saving) {
        if (state == GenerationState.Loading) showCancelDialog = true
    }
    if (showCancelDialog && state == GenerationState.Loading) {
        AlertDialog(
            onDismissRequest = { showCancelDialog = false },
            title = { Text("계획 생성을 취소할까요?") },
            text = { Text("계획 생성을 취소하고 공부 시간 입력 화면으로 돌아가요. 입력한 내용은 유지돼요.") },
            confirmButton = {
                TextButton(onClick = onCancelGeneration) { Text("계획 생성 취소") }
            },
            dismissButton = {
                TextButton(onClick = { showCancelDialog = false }) { Text("뒤로 돌아가기 취소") }
            },
        )
    }
    val failure = state as? GenerationState.Failure
    val unsaved = state is GenerationState.Success && storage == PlanStorage.SaveFailure
    var details by rememberSaveable { mutableStateOf(false) }
    CreationFrame(
        stage = CreationStage.Schedule,
        navigationEnabled = state == GenerationState.Loading || failure != null,
        aboveAction = { AgentCommentButton((state as? GenerationState.Success)?.response?.commentSummary,
            waiting = state == GenerationState.Loading) },
        title = when {
            failure != null -> "계획을 만들지 못했어요"
            unsaved -> "계획을 만들었지만 저장하지 못했어요"
            saving -> "계획을 저장하고 있어요"
            else -> "학습 계획을 만들고 있어요"
        },
        description = when {
            failure != null -> "입력한 내용은 그대로 있어요. 다시 시도하면 같은 요청을 다시 보내요."
            unsaved -> "앱을 닫으면 이 계획이 사라질 수 있어요. 다시 저장해도 계획을 다시 만들지 않아요."
            saving -> "이 기기에 계획을 저장하는 중이에요."
            BuildConfig.DEMO_MODE -> "로컬 시연 계산이에요."
            else -> "진단 결과와 공부 시간에 맞춰 일정을 짜고 있어요. 최대 2분까지 걸릴 수 있어요."
        },
        onBack = {
            when {
                state == GenerationState.Loading -> showCancelDialog = true
                failure != null -> onEdit()
                else -> Unit
            }
        },
        action = when {
            failure != null -> CreationAction("다시 시도", enabled = storage == PlanStorage.Ready, onClick = onRetry, note = null,
                secondary = "입력 수정하기" to onEdit)
            unsaved -> CreationAction("다시 저장하기", onClick = onRetrySave, note = "저장하기 전에는 다른 계획을 만들거나 조정할 수 없어요.",
                secondary = "저장 안 하고 보기" to onShowPlan)
            state == GenerationState.Loading -> CreationAction("생성 취소", intent = ButtonIntent.Dismiss, onClick = { showCancelDialog = true }, note = null)
            else -> null
        },
    ) {
        when {
            failure != null -> {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFFFFF0F1))
                    .border(1.dp, Color(0xFFF3D5D7), RoundedCornerShape(14.dp)).padding(16.dp)) {
                    Text(failure.error.userMessage().replace(" 세부 메시지를 확인해 주세요.", ""), fontSize = 13.sp, lineHeight = 21.sp,
                        color = Color(0xFFAA2932))
                    Text("세부 메시지 보기", Modifier.padding(top = 10.dp).clip(RoundedCornerShape(6.dp))
                        .clickable(role = Role.Button) { details = true }.padding(vertical = 3.dp),
                        fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = CreationGreen)
                }
                if (details) ErrorDetailsDialog(failure.error) { details = false }
            }
            unsaved -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFFFFF6E5)).padding(16.dp)) {
                Text("기기에 계획을 저장하지 못했어요", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF8A6100))
                Text("다시 저장하기를 눌러 주세요. 계획은 서버에 이미 만들어져 있어요.", Modifier.padding(top = 6.dp), fontSize = 12.sp,
                    lineHeight = 19.sp, color = Color(0xFF8A6100))
            }
            else -> GeneratingIllustration()
        }
    }
}

/** A calm progress card: a green ring and the steps the plan goes through. */
@Composable
private fun GeneratingIllustration() {
    Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White)
        .border(1.dp, Color(0xFFE9E9EC), RoundedCornerShape(18.dp)).padding(vertical = 34.dp, horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(Modifier.size(44.dp), color = CreationGreen, trackColor = Color(0xFFE5F1E9), strokeWidth = 4.dp)
        Spacer(Modifier.height(22.dp))
        for ((index, step) in listOf("진단 결과로 학습 순서 정하기", "공부 시간에 일정 배치하기", "시험일까지 복습 시간 확보하기").withIndex()) {
            Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(18.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
                    Text("${index + 1}", fontSize = 10.sp, color = Color(0xFF2B8050))
                }
                Text(step, Modifier.padding(start = 9.dp), fontSize = 12.sp, color = Color(0xFF555555))
            }
        }
    }
}

/**
 * Adapted from frame 2005:474 (frame 2123:2 shows it again after an exam-date change):
 * demo-only insufficient-time result with the topic count and free minutes and
 * ways back to the exam-date editor (frames 2122:2/2122:58) or availability. No
 * partial plan.
 */
@Composable
fun ShortfallScreen(required: Int, available: Int, onEditDates: () -> Unit, onEditAvailability: () -> Unit) {
    val text = shortfallText(required, available)
    CreationFrame(
        stage = CreationStage.Schedule,
        title = "시험일 전에 시간이 부족해요",
        description = "모의고사 답안과 공부 시간은 유지돼요. 시험일을 늦추거나 공부하는 요일을 늘려 보세요.",
        onBack = onEditAvailability,
        action = CreationAction("시험 일정 바꾸기", onClick = onEditDates, note = "데모 플래너의 로컬 시연 계산이에요.",
            secondary = "공부 시간 늘리기" to onEditAvailability),
    ) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFFFFF6E5)).padding(16.dp)) {
            Text(text.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF8A6100))
            Text(text.body, Modifier.padding(top = 6.dp), fontSize = 12.sp, lineHeight = 19.sp, color = Color(0xFF8A6100))
        }
    }
}

internal data class ShortfallText(val title: String, val body: String)

internal fun shortfallText(required: Int, available: Int) = ShortfallText(
    title = "공부 주제 ${required}개에 비어 있는 시간이 ${available}분뿐이에요",
    body = "데모 계획은 주제마다 최소 1분이 필요해요. 시험일 전까지 입력한 공부 시간 중 캘린더 일정과 겹치지 않는 시간은 ${available}분이에요.",
)
