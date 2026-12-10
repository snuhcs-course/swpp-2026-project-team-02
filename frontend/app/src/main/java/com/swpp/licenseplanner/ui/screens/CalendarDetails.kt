package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.theme.UiColors
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import com.swpp.licenseplanner.domain.Certifications
import com.swpp.licenseplanner.domain.PlanGrouping
import com.swpp.licenseplanner.domain.PlanSession
import com.swpp.licenseplanner.domain.StudyCheckIn
import com.swpp.licenseplanner.ui.PlanStorage
import com.swpp.licenseplanner.ui.components.AppScreen
import com.swpp.licenseplanner.ui.components.Heading
import com.swpp.licenseplanner.ui.components.InfoRow
import com.swpp.licenseplanner.ui.components.LoadingBlock
import com.swpp.licenseplanner.ui.components.Note
import com.swpp.licenseplanner.ui.components.OutlinedCard
import com.swpp.licenseplanner.ui.components.PrimaryButton

@Composable
internal fun SessionCertificate(ordinal: Int, name: String? = null, certificationId: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CertificateIcon()
        Text("${name ?: "계획 $ordinal"} · ${Certifications.nameFor(certificationId)}")
    }
}

/**
 * calendar-prototype's 학습 일정 page: the plan and topic with its status, a card with the date and
 * time (날짜·시간 수정 while it can still move), the progress bar and 얼마나 학습했나요? choices,
 * which record the report at once, and delete in the toolbar.
 */
@Composable
internal fun SessionDetailScreen(
    ordinal: Int,
    session: PlanSession?,
    report: StudyCheckIn?,
    canReport: Boolean,
    unsaved: Boolean,
    replacement: PlanSession?,
    storage: PlanStorage,
    onReport: () -> Unit,
    onRetryLoad: () -> Unit,
    onRetrySave: () -> Unit,
    onBack: () -> Unit,
    conflict: CalendarConflict? = null,
    conflictFix: ConflictFixUi = ConflictFixUi(),
    /** Deletes the session with undo; null where it cannot be deleted. */
    onDelete: (() -> Unit)? = null,
    planName: String? = null,
    certificationId: String? = null,
    /** Records the report at once from the percent; null falls back to [onReport]. */
    onRecord: ((Int) -> Boolean)? = null,
    /** Opens the session on the calendar to move it; null when it can no longer move. */
    onEditTime: (() -> Unit)? = null,
    /** Finds a free time and opens it as a move proposal on the calendar. */
    onAutoMove: (() -> Unit)? = null,
    autoMoving: Boolean = false,
    autoMessage: String? = null,
    /** The rest of a partly or missed session to study later, and how to schedule it. */
    followUpMinutes: Int? = null,
    onFollowUp: (() -> Unit)? = null,
    /** Whether the session is dated before today; the archived-record note applies only then. */
    started: Boolean = true,
    reminder: (@Composable () -> Unit)? = null,
) {
    val editsEnabled = !autoMoving && storage == PlanStorage.Ready
    val followUpEnabled = storage == PlanStorage.Ready
    // Saving is a transient busy state; keep action colors stable while blocking repeat input.
    val editsAppearanceEnabled = !autoMoving && (editsEnabled || storage == PlanStorage.Saving)
    val followUpAppearanceEnabled = followUpEnabled || storage == PlanStorage.Saving
    val disabledInk = Color(0xFFAAAAAA)
    val disabledFill = Color(0xFFF1F1F3)
    var confirmDelete by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    if (confirmDelete && session != null && onDelete != null) DeleteSessionDialog(session.topic.ifBlank { "학습 일정" },
        onCancel = { confirmDelete = false }, onDelete = { confirmDelete = false; onDelete() })
    DetailPage("학습 일정", onBack, helpTopic = ContextHelpTopic.SESSION, trailing = {
        if (onDelete != null && session != null) ToolbarIcon(CalendarIcon.Trash, "학습 일정 삭제",
            enabled = storage == PlanStorage.Ready, busy = storage == PlanStorage.Saving) { confirmDelete = true }
    }) {
        StorageAlert(storage, onRetryLoad, onRetrySave)
        when {
            storage == PlanStorage.Loading -> LoadingBlock("저장된 계획을 불러오는 중이에요.")
            session == null -> Note("학습 일정을 더 이상 찾을 수 없어요.")
            else -> {
                if (conflict != null) { ConflictBanner(conflict, conflictFix.copy(enabled = conflictFix.enabled && storage == PlanStorage.Ready), saving = storage == PlanStorage.Saving); androidx.compose.foundation.layout.Spacer(Modifier.height(16.dp)) }
                val title = session.topic.ifBlank { "학습 일정" }
                Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 3.dp, bottom = 20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        Box(Modifier.size(31.dp, 33.dp).clip(RoundedCornerShape(8.dp)).background(Color.White),
                            contentAlignment = Alignment.Center) { CertificateIcon() }
                        Text("${planName ?: "계획 $ordinal"} · ${Certifications.nameFor(certificationId)}", fontSize = 12.sp, color = Color(0xFF7C8580))
                    }
                    Text(title, Modifier.padding(top = 12.dp, bottom = 9.dp), fontSize = 30.sp, lineHeight = 36.sp,
                        fontWeight = FontWeight.SemiBold, letterSpacing = (-1).sp, color = Color(0xFF202124))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (replacement != null) "보충 학습 있음" else "학습 계획 일정", fontSize = 12.sp, color = Color(0xFF777777))
                        val status = report?.status
                        val partial = status == com.swpp.licenseplanner.domain.StudyCheckInStatus.Partly
                        val amber = Color(0xFF856000)
                        Text(status?.let(::checkInStatusLabel) ?: "기록 없음", Modifier.padding(start = 7.dp).clip(RoundedCornerShape(5.dp))
                            .background(if (partial) Color.White else statusColor(status))
                            .border(1.dp, if (partial) amber else Color.Transparent, RoundedCornerShape(5.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp), fontSize = 11.sp,
                            color = if (partial) amber else Color.White)
                    }
                }
                DetailCard {
                    TimeRow(CalendarIcon.Calendar, calendarLongDate(session.start.toLocalDate()), null)
                    androidx.compose.foundation.layout.Spacer(Modifier.height(20.dp))
                    TimeRow(CalendarIcon.Clock, "${calendarTimeLabel(session.start)} – ${calendarTimeLabel(session.end)}",
                        PlanGrouping.formatDuration(session.durationMinutes))
                    replacement?.let {
                        androidx.compose.foundation.layout.Spacer(Modifier.height(16.dp))
                        Text("이어서 공부할 시간 · ${freeTimeLabel(it.start, it.end)}", fontSize = 12.sp, color = Color(0xFF4F775A))
                    }
                    androidx.compose.foundation.layout.Spacer(Modifier.height(16.dp))
                    if (onEditTime != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("날짜·시간 수정", Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                .background(if (editsAppearanceEnabled) Color.White else disabledFill).border(1.dp, Color(0xFFDCE3DE), RoundedCornerShape(10.dp)).clickable(enabled = editsEnabled, role = Role.Button, onClick = onEditTime)
                                .padding(vertical = 11.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (editsAppearanceEnabled) Color(0xFF52685A) else disabledInk,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            if (onAutoMove != null) Box(Modifier.weight(1f)
                                .clip(RoundedCornerShape(10.dp)).background(if (editsAppearanceEnabled) Color.White else disabledFill).border(1.dp, Color(0xFFDCE3DE), RoundedCornerShape(10.dp))
                                .clickable(enabled = editsEnabled, role = Role.Button, onClick = onAutoMove)
                                .padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                                BusyLabel("자동으로 옮기기", autoMoving, if (editsAppearanceEnabled) Color(0xFF52685A) else disabledInk)
                            }
                        }
                        if (autoMessage != null) Text(autoMessage, Modifier.padding(top = 8.dp), fontSize = 12.sp, color = Color(0xFFC23039))
                    } else pastSessionNote(started)?.let { Text(it, fontSize = 11.sp, color = Color(0xFF999999)) }
                }
                reminder?.let {
                    androidx.compose.foundation.layout.Spacer(Modifier.height(com.swpp.licenseplanner.ui.theme.UiMetrics.SectionGap))
                    it()
                }
                if (unsaved && storage != PlanStorage.Saving) Note(UNSAVED_REPORT, Modifier.padding(top = 10.dp, start = 8.dp))
                if (!canReport) {
                    Text("${monthDay(session.start.toLocalDate())}부터 학습 결과를 기록할 수 있어요.",
                        Modifier.padding(start = 8.dp, top = 24.dp), fontSize = 13.sp, color = Color(0xFF888888))
                } else if (onRecord == null) {
                    androidx.compose.foundation.layout.Spacer(Modifier.height(20.dp))
                    PrimaryButton(if (report == null) "공부 기록하기" else "기록 수정하기", onReport, enabled = storage == PlanStorage.Ready)
                } else {
                    SessionResults(report, storage == PlanStorage.Ready, storage == PlanStorage.Saving, onRecord)
                    if (followUpMinutes != null && onFollowUp != null) Row(Modifier.padding(top = 16.dp).fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp)).background(if (followUpAppearanceEnabled) Color.White else disabledFill).border(1.dp, Color(0xFFBDD7C5), RoundedCornerShape(14.dp))
                        .clickable(enabled = followUpEnabled, role = Role.Button, onClick = onFollowUp)
                        .semantics { contentDescription = "남은 공부 이어서 계획하기" }
                        .padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("남은 ${PlanGrouping.formatDuration(followUpMinutes.toLong())} 이어서 공부하기", fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold, color = if (!followUpAppearanceEnabled) disabledInk else Color(0xFF317247))
                            Text("빈 시간을 찾아 새 학습 일정으로 추가해요.", Modifier.padding(top = 3.dp), fontSize = 11.sp,
                                color = if (!followUpAppearanceEnabled) disabledInk else Color(0xFF5F7A66))
                        }
                        Text("›", fontSize = 20.sp, color = if (!followUpAppearanceEnabled) disabledInk else Color(0xFF6E9A7B))
                    }
                }
            }
        }
    }
}

/** Why a session cannot be moved: only a session dated before today is kept as a record. */
internal fun pastSessionNote(started: Boolean): String? =
    if (started) "어제까지의 일정은 기록으로 보관되어 날짜와 시간을 수정할 수 없어요." else null

private fun statusColor(status: com.swpp.licenseplanner.domain.StudyCheckInStatus?): Color = when (status) {
    com.swpp.licenseplanner.domain.StudyCheckInStatus.Done -> com.swpp.licenseplanner.ui.theme.CalendarStudyDone
    com.swpp.licenseplanner.domain.StudyCheckInStatus.Partly -> com.swpp.licenseplanner.ui.theme.CalendarStudyPartly
    com.swpp.licenseplanner.domain.StudyCheckInStatus.Missed -> com.swpp.licenseplanner.ui.theme.CalendarStudyMissed
    null -> com.swpp.licenseplanner.ui.theme.CalendarStudyUnreported
}

@Composable
private fun TimeRow(icon: CalendarIcon, text: String, small: String?) {
    Row(verticalAlignment = Alignment.Top) {
        CalendarIconGlyph(icon, Color(0xFF202124), 23.dp)
        Column(Modifier.padding(start = 17.dp)) {
            Text(text, fontSize = 15.sp, lineHeight = 24.sp, color = Color(0xFF202124))
            if (small != null) Text(small, Modifier.padding(top = 2.dp), fontSize = 11.sp, color = Color(0xFF888888))
        }
    }
}

/** 학습 진행률 and 얼마나 학습했나요?: both record the report as soon as they change. */
@Composable
private fun SessionResults(report: StudyCheckIn?, enabled: Boolean, saving: Boolean, onRecord: (Int) -> Boolean) {
    val saved = report?.percent
    var value by androidx.compose.runtime.remember(saved) { androidx.compose.runtime.mutableFloatStateOf((saved ?: 0).toFloat()) }
    val percent = value.toInt()
    androidx.compose.foundation.layout.Spacer(Modifier.height(18.dp))
    DetailCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("학습 진행률", Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF202124))
            ProgressPercentInput(percent, enabled, onSubmit = { target ->
                if (onRecord(target)) { value = target.toFloat(); true } else false
            }, color = Color(0xFF2B8A57))
        }
        StudyProgressSlider(value = value, onValueChange = { value = it },
            enabled = enabled, onValueChangeFinished = { onRecord(value.toInt()) },
            saving = saving, modifier = Modifier.semantics { contentDescription = "학습 진행률 막대" })
        Text("숫자를 누르면 직접 입력할 수 있어요.", fontSize = 11.sp, lineHeight = 17.sp,
            color = Color(0xFF999999))
    }
    Text("얼마나 학습했나요?", Modifier.padding(start = 8.dp, top = 24.dp, bottom = 7.dp), fontSize = 18.sp,
        fontWeight = FontWeight.SemiBold, color = Color(0xFF202124))
    if (report == null) Text("학습한 만큼, 결과를 선택해주세요.",
        Modifier.padding(start = 8.dp, bottom = 15.dp), fontSize = 12.sp, color = Color(0xFF777777))
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        for (status in com.swpp.licenseplanner.domain.StudyCheckInStatus.entries) {
            val selected = (report != null || percent > 0) && StudyCheckIn.statusFor(percent) == status
            val appearanceEnabled = enabled || saving
            val accent = studyResultAccent(status)
            val foreground = if (!appearanceEnabled) UiColors.DisabledInk else if (selected) Color.White else accent
            val outline = if (!appearanceEnabled) UiColors.DisabledSurface else accent.copy(alpha = if (selected) 1f else .55f)
            Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(RoundedCornerShape(16.dp))
                .background(if (!appearanceEnabled) UiColors.DisabledSurface else if (selected) accent else Color.White)
                .border(if (selected) 2.dp else 1.dp, outline, RoundedCornerShape(16.dp))
                .selectable(selected, enabled = enabled, role = Role.RadioButton) {
                    val target = StudyCheckIn.onStatus(status, percent)
                    value = target.toFloat()
                    onRecord(target)
                }.padding(horizontal = 17.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(22.dp).clip(CircleShape).border(1.5.dp, foreground, CircleShape), contentAlignment = Alignment.Center) {
                    if (selected) Box(Modifier.size(12.dp).clip(CircleShape).background(foreground))
                }
                Text(checkInStatusLabel(status), Modifier.padding(start = 18.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    color = foreground)
            }
        }
    }
}

@Composable
internal fun PhoneEventDetailScreen(key: String, display: CalendarDisplay, onBack: () -> Unit) {
    val event = display.event(key)
    AppScreen("휴대폰 일정", onNav = onBack) {
        when {
            event != null -> {
                Heading(event.title, "휴대폰 캘린더 일정이에요. 앱에서는 바꿀 수 없어요.")
                OutlinedCard { InfoRow("시간", calendarEntryTime(event.start, event.end, event.allDay)) }
            }
            display == CalendarDisplay.Loading -> LoadingBlock("휴대폰 일정을 불러오는 중이에요.")
            else -> Note("휴대폰 일정을 더 이상 찾을 수 없어요.")
        }
    }
}

/** What the conflict notice on a session can do: move it by hand or automatically, or keep it. */
internal data class ConflictFixUi(
    val canMove: Boolean = false,
    val searching: Boolean = false,
    val message: String? = null,
    val onManual: () -> Unit = {},
    val onAuto: () -> Unit = {},
    /** Keeps the current time for a calendar conflict notice; null when it cannot be kept here. */
    val onKeep: (() -> Unit)? = null,
    val enabled: Boolean = true,
)

/**
 * calendar-prototype's conflict banner at the top of a session: what it overlaps, and
 * 직접 수정하기 and 자동 수정하기 when the session can still be moved. X keeps the current time.
 */
@Composable
internal fun ConflictBanner(conflict: CalendarConflict, fix: ConflictFixUi, saving: Boolean = false) {
    val buttonsEnabled = fix.enabled && !fix.searching
    val appearanceEnabled = buttonsEnabled || (saving && !fix.searching)
    val disabledInk = Color(0xFFAAAAAA)
    val disabledFill = Color(0xFFE5E5E8)
    val shape = RoundedCornerShape(18.dp)
    Box(Modifier.fillMaxWidth().clip(shape).background(Color.White).border(1.dp, Color(0xFFF3D5D7), shape)
        .testTag("session-conflict-banner")) {
        Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 19.dp, bottom = 17.dp)) {
            Row(Modifier.padding(end = 32.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                WarningBadge(Modifier.semantics { contentDescription = "충돌 일정" }, 20.dp)
                Text("다른 일정과 겹쳐요", fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold, color = Color(0xFFA82B35))
            }
            val lines = conflict.overlaps.map(::calendarConflictLine).ifEmpty { listOf("휴대폰 캘린더 일정과 시간이 겹쳐요") }
            lines.forEach { Text(it, fontSize = 12.sp, lineHeight = 21.sp, color = Color(0xFF87545A)) }
            Text(when {
                !fix.canMove -> "지금은 이 학습 일정의 날짜와 시간을 수정할 수 없어요."
                fix.onKeep != null -> "학습 시간을 수정하거나, X를 눌러 현재 일정을 유지하세요."
                else -> "학습 시간을 수정해 겹치지 않게 할 수 있어요."
            }, Modifier.padding(top = 6.dp), fontSize = 12.sp, lineHeight = 21.sp, color = Color(0xFF87545A))
            fix.message?.let { Text(it, Modifier.padding(top = 6.dp), fontSize = 12.sp, lineHeight = 21.sp,
                fontWeight = FontWeight.SemiBold, color = Color(0xFFA82B35)) }
            if (fix.canMove) Row(Modifier.fillMaxWidth().padding(top = 15.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                val button = RoundedCornerShape(11.dp)
                Box(Modifier.weight(1f).height(44.dp).clip(button).background(if (appearanceEnabled) Color.White else disabledFill).border(1.dp, if (appearanceEnabled) UiColors.Error else Color(0xFFD5D5D8), button)
                    .clickable(enabled = buttonsEnabled, role = Role.Button, onClick = fix.onManual), contentAlignment = Alignment.Center) {
                    Text("직접 수정하기", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (appearanceEnabled) UiColors.Error else disabledInk)
                }
                Box(Modifier.weight(1f).height(44.dp).clip(button).background(if (appearanceEnabled) UiColors.Error else disabledFill)
                    .clickable(enabled = buttonsEnabled, role = Role.Button, onClick = fix.onAuto), contentAlignment = Alignment.Center) {
                    BusyLabel("자동 수정하기", fix.searching, if (appearanceEnabled) Color.White else disabledInk)
                }
            }
        }
        fix.onKeep?.let { keep ->
            Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(36.dp).clip(CircleShape).clickable(enabled = fix.enabled, onClick = keep)
                .semantics { contentDescription = "현재 일정 유지하고 충돌 해제" }, contentAlignment = Alignment.Center) {
                CalendarIconGlyph(CalendarIcon.Close, if (fix.enabled || saving) Color(0xFF99686D) else disabledInk)
            }
        }
    }
}

/** A button label that keeps its text while busy and shows a small spinner beside it. */
@Composable
private fun BusyLabel(text: String, busy: Boolean, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (busy) androidx.compose.material3.CircularProgressIndicator(Modifier.size(13.dp), color = color, strokeWidth = 1.5.dp)
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = color.copy(alpha = if (busy) 0.75f else 1f))
    }
}
