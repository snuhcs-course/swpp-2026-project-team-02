package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.components.DialogDismissButton
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import com.swpp.licenseplanner.ui.theme.UiColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.swpp.licenseplanner.domain.PlanGrouping
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.ui.SessionAddState
import com.swpp.licenseplanner.ui.SessionDraft
import java.time.LocalDate
import java.time.LocalTime

private val EditGreen = Color(0xFF2B8A57)
private val EditInk = Color(0xFF202124)

/** The prototype's dark undo bar after a session deletion. */
@Composable
internal fun SessionUndoNotice(modifier: Modifier, onUndo: () -> Unit, text: String = "학습 일정을 삭제했어요") {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xEF24272B)).testTag("session-undo"),
        verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 14.dp), fontSize = 13.sp,
            color = Color.White)
        Text("실행 취소", Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onUndo)
            .padding(horizontal = 16.dp, vertical = 14.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFB9E4C7))
    }
}

@Composable
internal fun SessionEditNotice(modifier: Modifier, message: String, onDismiss: () -> Unit) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFFFFF0F1))
        .border(1.dp, Color(0xFFF3D5D7), RoundedCornerShape(14.dp)), verticalAlignment = Alignment.CenterVertically) {
        Text(message, Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 12.dp), fontSize = 12.sp, lineHeight = 18.sp,
            color = Color(0xFFAA2932))
        Box(Modifier.size(44.dp).clickable(onClick = onDismiss).semantics { contentDescription = "안내 닫기" },
            contentAlignment = Alignment.Center) { CalendarIconGlyph(CalendarIcon.Close, Color(0xFFAA2932), 20.dp) }
    }
}

@Composable
internal fun DeleteSessionDialog(title: String, onCancel: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("학습 일정을 삭제할까요?") },
        text = { Text("‘$title’ 일정과 기록한 학습 결과가 삭제됩니다. 삭제 후 8초 동안 실행 취소할 수 있어요.") },
        confirmButton = { TextButton(onClick = onDelete) { Text("삭제하기", color = Color(0xFFC23039)) } },
        dismissButton = { DialogDismissButton(onClick = onCancel) { Text("취소") } },
    )
}

/** The draft the dialog's fields describe; a prefilled follow-up source stays while its plan is chosen. */
internal fun editedSessionDraft(ordinal: Int, topic: String, start: java.time.LocalDateTime, minutes: Int, initial: SessionDraft?) =
    SessionDraft(ordinal, topic, start, start.plusMinutes(minutes.toLong()),
        followUpSource = initial?.takeIf { it.ordinal == ordinal }?.followUpSource)

/**
 * The prototype's 학습 일정 추가 dialog: plan, topic (one of the plan's or typed), date, start time
 * and length. A refused time shows the server's question with 그래도 추가 for consent.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AddSessionDialog(
    plans: List<SessionPlan>,
    initialDate: LocalDate,
    state: SessionAddState?,
    onSubmit: (SessionDraft, Boolean, Boolean) -> Unit,
    onDismiss: () -> Unit,
    /** Prefills every field, as for the rest of a partly session. */
    initial: SessionDraft? = null,
    title: String = "학습 일정 추가",
) {
    var ordinal by rememberSaveable { mutableStateOf(initial?.ordinal ?: plans.firstOrNull()?.ordinal ?: 0) }
    val plan = plans.firstOrNull { it.ordinal == ordinal } ?: plans.firstOrNull()
    val topics = plan?.let { p -> PlanGrouping.sessions(p.current.schedules).filterNot { it.isExternal }.map { it.topic }
        .filter { it.isNotBlank() }.distinct() }.orEmpty()
    var topic by rememberSaveable(ordinal) {
        mutableStateOf(initial?.takeIf { it.ordinal == ordinal }?.topic ?: topics.firstOrNull().orEmpty())
    }
    var dateDay by rememberSaveable { mutableStateOf((initial?.start?.toLocalDate() ?: initialDate).toEpochDay()) }
    var startMinute by rememberSaveable { mutableStateOf(initial?.start?.let { it.hour * 60 + it.minute } ?: (19 * 60)) }
    var minutes by rememberSaveable {
        mutableStateOf(initial?.let { java.time.Duration.between(it.start, it.end).toMinutes().toInt() } ?: 60)
    }
    var reminderMinutes by rememberSaveable { mutableStateOf(initial?.reminderMinutes) }
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    val date = LocalDate.ofEpochDay(dateDay)
    val start = date.atStartOfDay().plusMinutes(startMinute.toLong())
    val draft = plan?.let { editedSessionDraft(it.ordinal, topic, start, minutes, initial).copy(reminderMinutes = reminderMinutes) }
    val sending = state is SessionAddState.Sending
    val consent = state as? SessionAddState.NeedsConsent
    val failure = (state as? SessionAddState.Failed)?.message
    Dialog(onDismissRequest = { if (!sending) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(horizontal = 18.dp).fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = Color.White) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = EditInk)
                    PopupHelpButton(PopupHelpTopic.ADD_SESSION)
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).clickable(enabled = !sending, onClick = onDismiss)
                        .semantics { contentDescription = "학습 일정 추가 닫기" }, contentAlignment = Alignment.Center) {
                        CalendarIconGlyph(CalendarIcon.Close, if (sending) Color(0xFFA0A0A6) else Color(0xFF777777))
                    }
                }
                if (plans.size > 1) {
                    FieldTitle("계획")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        plans.forEach { option -> Chip("${option.displayName}", option.ordinal == plan?.ordinal, enabled = !sending) { ordinal = option.ordinal } }
                    }
                }
                FieldTitle("학습 주제")
                if (plan?.isDemo == true) Text("UI 확인용 데모 일정이에요. 이 기기에만 저장되며 서버에는 전송되지 않아요.",
                    Modifier.padding(bottom = 10.dp), fontSize = 11.sp, lineHeight = 17.sp, color = Color(0xFF7C8580))
                if (topics.isNotEmpty()) FlowRow(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    topics.forEach { option -> Chip(option, option == topic, enabled = !sending) { topic = option } }
                }
                OutlinedTextField(topic, { topic = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true, enabled = !sending,
                    placeholder = { Text("주제를 입력하거나 위에서 고르세요") })
                FieldTitle("날짜")
                ValueBox("%d.%02d.%02d (%s)".format(date.year, date.monthValue, date.dayOfMonth,
                    date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.KOREAN)), enabled = !sending) { picking = "date" }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        FieldTitle("시작")
                        ValueBox(calendarTimeLabel(start), enabled = !sending) { picking = "time" }
                    }
                    Column(Modifier.weight(1f)) {
                        FieldTitle("길이")
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).border(1.dp, Color(0xFFDDDDDD), RoundedCornerShape(9.dp)),
                            verticalAlignment = Alignment.CenterVertically) {
                            Stepper("−", !sending && minutes > 30) { minutes = maxOf(30, minutes - 30) }
                            Text(PlanGrouping.formatDuration(minutes.toLong()), Modifier.weight(1f), fontSize = 13.sp,
                                color = EditInk, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            Stepper("+", !sending && minutes < 6 * 60) { minutes = minOf(6 * 60, minutes + 30) }
                        }
                    }
                }
                Text("${calendarTimeLabel(start)} – ${calendarTimeLabel(start.plusMinutes(minutes.toLong()))}",
                    Modifier.padding(top = 10.dp), fontSize = 12.sp, color = Color(0xFF888888))
                Spacer(Modifier.height(18.dp))
                StudyReminderSetting(enabled = !sending, draftMinutes = reminderMinutes, onDraftChange = { reminderMinutes = it })
                val message = consent?.message ?: failure
                if (message != null) Text(message, Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .background(if (consent != null) Color(0xFFFFF6E5) else Color(0xFFFFF0F1)).padding(10.dp),
                    fontSize = 12.sp, lineHeight = 18.sp, color = if (consent != null) Color(0xFF8A6100) else Color(0xFFAA2932))
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CreationButton("취소", Modifier.weight(1f), Color(0xFFEEEEF1), EditInk, enabled = !sending, onClick = onDismiss)
                    val ready = draft != null && topic.isNotBlank() && !sending
                    CreationButton(when { sending -> "추가하는 중…"; consent != null -> "그래도 추가"; else -> "추가하기" },
                        Modifier.weight(1f), EditGreen, Color.White, enabled = ready, busy = sending) {
                        if (draft != null) {
                            // Consent applies only to the time it was asked for.
                            val same = consent?.draft == draft
                            onSubmit(draft, same && consent!!.outside, same && consent!!.overlap)
                        }
                    }
                }
            }
        }
    }
    when (picking) {
        "date" -> DatePickerSheet(date, onDismiss = { picking = null }) { dateDay = it.toEpochDay(); picking = null }
        "time" -> StartTimeDialog(LocalTime.of(startMinute / 60, startMinute % 60), onDismiss = { picking = null }) {
            startMinute = it.hour * 60 + it.minute
            picking = null
        }
    }
}

@Composable
private fun FieldTitle(text: String) {
    Text(text, Modifier.padding(top = 16.dp, bottom = 6.dp), fontSize = 13.sp, color = Color(0xFF555555))
}

@Composable
private fun ValueBox(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).border(1.dp, Color(0xFFDDDDDD), RoundedCornerShape(9.dp))
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp)) {
        Text(text, fontSize = 14.sp, color = if (enabled) EditInk else UiColors.DisabledInk)
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Text(text, Modifier.clip(RoundedCornerShape(8.dp)).background(if (!enabled) UiColors.DisabledSurface else if (selected) UiColors.Action else Color.White)
        .border(1.dp, if (selected) Color(0xFF84A88C) else Color(0xFFE5E5E8), RoundedCornerShape(8.dp))
        .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick).padding(horizontal = 10.dp, vertical = 7.dp),
        fontSize = 12.sp, color = if (!enabled) UiColors.DisabledInk else if (selected) Color.White else Color(0xFF555555), maxLines = 1)
}

@Composable
private fun Stepper(text: String, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(40.dp, 44.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Text(text, fontSize = 18.sp, color = if (enabled) EditInk else Color(0xFFCCCCCC))
    }
}

/** Renames a plan on this device: 1 to 40 characters; clearing the field restores 계획 N. */
@Composable
internal fun RenamePlanDialog(current: String, onCancel: () -> Unit, onSave: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(current) }
    val tooLong = name.trim().length > com.swpp.licenseplanner.domain.SessionPlan.MAX_NAME_LENGTH
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("계획 이름 변경") },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true,
                    isError = tooLong, label = { Text("계획 이름") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (!tooLong) onSave(name) }))
                Text(if (tooLong) "계획 이름을 1~40자로 입력해주세요." else "이름은 이 기기에만 저장돼요. 비우면 기본 이름으로 돌아가요.",
                    Modifier.padding(top = 8.dp), fontSize = 12.sp, color = if (tooLong) Color(0xFFC23039) else Color(0xFF888888))
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name) }, enabled = !tooLong) { Text("저장하기") } },
        dismissButton = { DialogDismissButton(onClick = onCancel) { Text("취소") } },
    )
}

@Composable
internal fun DeletePlanDialog(name: String, sessions: Int, blocked: String?, onCancel: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("계획을 삭제할까요?") },
        text = {
            Text(blocked ?: "‘$name’ 계획을 삭제할까요? 학습 기록을 포함한 ${sessions}개의 학습 일정과 시험일도 함께 삭제됩니다. " +
                "삭제 후 8초 동안 실행 취소할 수 있어요.")
        },
        confirmButton = { TextButton(onClick = onDelete, enabled = blocked == null,
            colors = ButtonDefaults.textButtonColors(contentColor = UiColors.Error)) { Text("삭제하기") } },
        dismissButton = { DialogDismissButton(onClick = onCancel) { Text("취소") } },
    )
}
