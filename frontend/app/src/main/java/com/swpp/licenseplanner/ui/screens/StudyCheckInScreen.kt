package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.theme.ButtonIntent
import com.swpp.licenseplanner.ui.theme.UiButtonColors
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.Slider
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.input.ImeAction
import kotlin.math.roundToInt
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.swpp.licenseplanner.R
import com.swpp.licenseplanner.domain.Certifications
import com.swpp.licenseplanner.domain.PlanGrouping
import com.swpp.licenseplanner.domain.PlanSession
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.StudyCheckIn
import com.swpp.licenseplanner.domain.StudyCheckInStatus
import com.swpp.licenseplanner.ui.CheckInEditor
import com.swpp.licenseplanner.ui.CheckInInputError
import com.swpp.licenseplanner.ui.CheckInSave
import com.swpp.licenseplanner.ui.components.AlertCard
import com.swpp.licenseplanner.ui.components.AppScreen
import com.swpp.licenseplanner.ui.components.ChoiceCard
import com.swpp.licenseplanner.ui.components.FieldLabel
import com.swpp.licenseplanner.ui.components.Heading
import com.swpp.licenseplanner.ui.components.InfoRow
import com.swpp.licenseplanner.ui.components.LoadingBlock
import com.swpp.licenseplanner.ui.components.NavIcon
import com.swpp.licenseplanner.ui.components.Note
import com.swpp.licenseplanner.ui.components.OutlinedCard
import com.swpp.licenseplanner.ui.components.PrimaryButton
import com.swpp.licenseplanner.ui.components.SecondaryButton
import com.swpp.licenseplanner.ui.components.Tag
import com.swpp.licenseplanner.ui.theme.Ink
import com.swpp.licenseplanner.ui.theme.InkBody
import com.swpp.licenseplanner.ui.theme.InkSecondary
import com.swpp.licenseplanner.ui.theme.Divider
import com.swpp.licenseplanner.ui.theme.Paper
import java.time.format.TextStyle
import java.util.Locale

internal const val UNREPORTED = "아직 기록하지 않았어요"
internal const val NOT_YET_REPORTABLE = "일정 당일부터 기록할 수 있어요"
internal const val UNSAVED_REPORT = "저장 안 됨"
internal const val PROGRESS_FIELD = "progress-field"
internal const val PROGRESS_BAR = "progress-bar"

internal fun checkInStatusLabel(status: StudyCheckInStatus) = when (status) {
    StudyCheckInStatus.Done -> "다 했어요"
    StudyCheckInStatus.Partly -> "일부 했어요"
    StudyCheckInStatus.Missed -> "못 했어요"
}

/** “일부 · 45%”: the reported status and its progress percent. */
internal fun checkInSummary(report: StudyCheckIn?): String =
    report?.let { "${checkInSummaryLabel(it.status)} · ${it.percent}%" } ?: UNREPORTED

private fun checkInSummaryLabel(status: StudyCheckInStatus) =
    if (status == StudyCheckInStatus.Partly) "일부" else checkInStatusLabel(status)

/**
 * Reporting entries for the study rows of one shown plan. [canOpen] is false for an unreported
 * session scheduled after the current date; it is read each time a row is composed.
 */
class CheckInRows(
    val reportFor: (String) -> StudyCheckIn?,
    val isUnsaved: (String) -> Boolean,
    val enabled: Boolean,
    val onOpen: (String) -> Unit,
    val canOpen: (String) -> Boolean,
)

/**
 * Below a study row: its report (or that none exists), an unsaved mark, and a separate action that
 * opens the report editor. The action never selects the row for adjustment. An unreported row that
 * cannot be reported yet shows when it can be recorded instead of the action.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CheckInRowAction(session: PlanSession, rowLabel: String, rows: CheckInRows) {
    val report = rows.reportFor(session.scheduleId)
    val unsaved = rows.isUnsaved(session.scheduleId)
    val openable = rows.canOpen(session.scheduleId)
    val action = if (report == null) "공부 기록하기" else "기록 수정하기"
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (report == null) MutedTag(if (openable) UNREPORTED else NOT_YET_REPORTABLE)
            else Text(checkInSummary(report), style = MaterialTheme.typography.labelMedium, color = InkBody)
            if (unsaved) Tag(UNSAVED_REPORT)
        }
        if (openable) Surface(
            onClick = { rows.onOpen(session.scheduleId) },
            enabled = rows.enabled,
            shape = MaterialTheme.shapes.small,
            color = Paper,
            contentColor = if (rows.enabled) Ink else InkSecondary,
            border = BorderStroke(1.dp, if (rows.enabled) Ink else Divider),
            modifier = Modifier.heightIn(min = 44.dp).semantics { contentDescription = "$rowLabel $action" },
        ) {
            Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                Text(action, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** Gray tag for a session without a report. */
@Composable
private fun MutedTag(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = InkBody,
        modifier = Modifier
            .background(Divider, MaterialTheme.shapes.extraSmall)
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

private fun inputErrorText(error: CheckInInputError) = when (error) {
    CheckInInputError.StatusRequired -> "다 했어요, 일부 했어요, 못 했어요 중 하나를 골라 주세요."
    CheckInInputError.InvalidPercent -> "진행률을 0에서 100 사이의 정수(%)로 적어 주세요."
}

/** The correction for [error], shown beside the input it concerns and announced when it appears. */
@Composable
private fun InputErrorText(error: CheckInInputError) {
    Text(
        inputErrorText(error),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/**
 * Report editor for one study session of one plan, adapted from the study-record frames: the
 * session card with its scheduled time and duration, a progress bar with a typed percent beside
 * it, a status choice that follows them, and an explicit save. Cancel writes nothing. A failed save keeps the
 * edit visible as unsaved and offers the local retry. Skip, mastery and calendar-connection
 * actions from the frames are not offered.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudyCheckInScreen(
    plan: SessionPlan,
    editor: CheckInEditor,
    onStatus: (StudyCheckInStatus) -> Unit,
    onPercent: (Int) -> Unit,
    onPercentConfirmed: () -> Unit,
    onPercentText: (String) -> Unit,
    onSave: () -> Unit,
    onRetrySave: () -> Unit,
    onClose: () -> Unit,
    onFollowUp: () -> Unit,
    fromSession: Boolean = false,
) {
    val session = PlanGrouping.sessions(plan.current.schedules).firstOrNull { it.scheduleId == editor.scheduleId }
    val saving = editor.save == CheckInSave.Saving
    val editing = editor.save == CheckInSave.Editing
    val keyboardVisible = WindowInsets.isImeVisible
    val screenTitle = if (fromSession) "학습 일정" else "공부 기록"
    val returnLabel = if (fromSession) "일정으로 돌아가기" else "계획으로 돌아가기"
    // Back cancels like the top-bar arrow; while saving it is held so the write is not abandoned.
    BackHandler { if (!saving) onClose() }

    val followUp = editor.followUp
    if (followUp != null && session != null) {
        AppScreen(screenTitle, onNav = onClose, footer = {
            PrimaryButton("빈 시간에 이어서 공부하기", onFollowUp)
            SecondaryButton("나중에", onClose)
        }) {
            Heading("기록을 저장했어요.")
            if (fromSession) SessionCertificate(plan.ordinal, plan.displayName, plan.original.certificationId)
            OutlinedCard {
                InfoRow("공부 일정", session.topic)
                InfoRow("시간", freeTimeLabel(session.start, session.end))
                InfoRow("계획한 공부 시간", PlanGrouping.formatDuration(session.durationMinutes))
            }
            Note(checkInSummary(followUp.report))
            Note("${session.topic} · 남은 공부 ${followUp.remainingMinutes}분")
        }
        return
    }

    val actions: @Composable ColumnScope.() -> Unit = {
        when (editor.save) {
            CheckInSave.Editing -> {
                PrimaryButton(if (editor.committed == null) "기록 저장하기" else "기록 수정하기", onSave)
                SecondaryButton("취소", onClose)
            }
            CheckInSave.Saving -> PrimaryButton("저장하는 중…", {}, enabled = false)
            CheckInSave.Unsaved -> {
                PrimaryButton("다시 저장하기", onRetrySave)
                SecondaryButton(returnLabel, onClose)
            }
            CheckInSave.Saved -> PrimaryButton(returnLabel, onClose, intent = ButtonIntent.Dismiss)
        }
    }
    AppScreen(
        title = screenTitle,
        navIcon = if (saving) null else NavIcon.Back,
        onNav = onClose,
        footer = if (keyboardVisible) null else actions,
    ) {
        val date = session?.start?.toLocalDate()
        val day = date?.let { "${monthDay(it)} ${it.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.KOREAN)}" }
        if (fromSession) {
            SessionCertificate(plan.ordinal, plan.displayName, plan.original.certificationId)
            day?.let { Heading(it) }
        } else {
            Heading(day ?: "공부 기록", "${plan.displayName} · ${Certifications.nameFor(plan.original.certificationId)}")
        }
        OutlinedCard {
            Text("공부 일정", style = MaterialTheme.typography.labelMedium, color = InkBody)
            Text(session?.topic.orEmpty(), style = MaterialTheme.typography.titleMedium, color = Ink)
            if (editor.committed == null) MutedTag(UNREPORTED)
            else Text("저장된 기록: ${checkInSummary(editor.committed)}", style = MaterialTheme.typography.labelMedium, color = InkBody)
            if (session != null) {
                InfoRow("시간", sessionTime(session))
                InfoRow("계획한 공부 시간", PlanGrouping.formatDuration(session.durationMinutes))
            }
        }
        val percentInvalid = editor.error == CheckInInputError.InvalidPercent
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldLabel("진행률")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                // The bar is one semantic node whose decrease at 0 still reports the value 0.
                Box(
                    Modifier
                        .weight(1f)
                        .clearAndSetSemantics {
                            testTag = PROGRESS_BAR
                            contentDescription = "진행률"
                            stateDescription = "진행률 ${editor.percent}%"
                            progressBarRangeInfo = ProgressBarRangeInfo(editor.percent.toFloat(), 0f..100f, 99)
                            if (editing) setProgress { value -> onPercent(value.roundToInt()); true } else disabled()
                        },
                ) {
                    Slider(
                        value = editor.percent.toFloat(),
                        onValueChange = { onPercent(it.roundToInt()) },
                        onValueChangeFinished = onPercentConfirmed,
                        enabled = editing,
                        valueRange = 0f..100f,
                        steps = 99,
                    )
                }
                OutlinedTextField(
                    value = editor.percentText,
                    onValueChange = onPercentText,
                    enabled = editing,
                    singleLine = true,
                    isError = percentInvalid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onPercentText(editor.percentText) }),
                    modifier = Modifier
                        .width(84.dp)
                        .testTag(PROGRESS_FIELD)
                        .semantics {
                            contentDescription = "진행률 직접 입력"
                            if (percentInvalid) error(inputErrorText(CheckInInputError.InvalidPercent))
                        },
                )
                Text("%", style = MaterialTheme.typography.titleMedium, color = Ink)
            }
            if (percentInvalid) InputErrorText(CheckInInputError.InvalidPercent)
            else Note("막대를 움직이거나 숫자를 입력하면 공부 결과가 정해져요. 0%는 못 했어요, 100%는 다 했어요로 기록돼요.")
        }
        Text("공부는 어땠나요?", style = MaterialTheme.typography.titleMedium, color = Ink)
        if (editor.error == CheckInInputError.StatusRequired) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Image(painterResource(R.drawable.ic_alert), contentDescription = null, modifier = Modifier.padding(top = 1.dp).size(16.dp))
                InputErrorText(CheckInInputError.StatusRequired)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (status in StudyCheckInStatus.entries) {
                val label = checkInStatusLabel(status)
                ChoiceCard(
                    selected = editor.status == status,
                    onClick = { onStatus(status) },
                    choiceLabel = label,
                    enabled = editing,
                ) {
                    Text(label, style = MaterialTheme.typography.titleSmall, color = Ink, modifier = Modifier.weight(1f))
                }
            }
        }
        when (editor.save) {
            CheckInSave.Saving -> LoadingBlock("기록을 저장하는 중이에요", "이 기기에만 저장해요. 서버에 요청을 보내지 않아요.")
            CheckInSave.Unsaved -> AlertCard(
                "공부 기록을 저장하지 못했어요",
                "고른 기록은 화면에 그대로 있지만 아직 저장되지 않았어요. 다시 저장해도 서버에 요청을 보내지 않아요.",
            )
            CheckInSave.Saved -> Note("기록을 저장했어요.")
            CheckInSave.Editing -> Note(if (plan.isDemo) {
                "기록은 이 기기에만 저장돼요. 계획 일정은 바뀌지 않아요."
            } else {
                "저장할 때는 이 기기에 기록해요. 재진단 후 AI 미리 보기에 동의하면 학습 기록을 서버에 보내요."
            })
        }
        if (keyboardVisible) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), content = actions)
        }
    }
}
