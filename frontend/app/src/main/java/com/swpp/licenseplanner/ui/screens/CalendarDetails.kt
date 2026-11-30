package com.swpp.licenseplanner.ui.screens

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
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import com.swpp.licenseplanner.domain.CERTIFICATION_NAME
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
internal fun SessionCertificate(ordinal: Int, name: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CertificateIcon()
        Text("${name ?: "계획 $ordinal"} · $CERTIFICATION_NAME")
    }
}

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
) {
    var confirmDelete by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    if (confirmDelete && session != null && onDelete != null) DeleteSessionDialog(session.topic.ifBlank { "학습 일정" },
        onCancel = { confirmDelete = false }, onDelete = { confirmDelete = false; onDelete() })
    AppScreen("학습 일정", onNav = onBack) {
        StorageAlert(storage, onRetryLoad, onRetrySave)
        when {
            storage == PlanStorage.Loading -> LoadingBlock("저장된 계획을 불러오는 중이에요.")
            session == null -> Note("학습 일정을 더 이상 찾을 수 없어요.")
            else -> {
                if (conflict != null) ConflictBanner(conflict, conflictFix)
                SessionCertificate(ordinal, planName)
                Heading(session.topic.ifBlank { "학습 일정" })
                val status = report?.status
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).clip(RoundedCornerShape(5.dp)).background(when (status) {
                        com.swpp.licenseplanner.domain.StudyCheckInStatus.Done -> com.swpp.licenseplanner.ui.theme.CalendarStudyDone
                        com.swpp.licenseplanner.domain.StudyCheckInStatus.Partly -> com.swpp.licenseplanner.ui.theme.CalendarStudyPartly
                        com.swpp.licenseplanner.domain.StudyCheckInStatus.Missed -> com.swpp.licenseplanner.ui.theme.CalendarStudyMissed
                        null -> com.swpp.licenseplanner.ui.theme.CalendarStudyUnreported
                    }))
                    Text(checkInSummary(report), Modifier.padding(start = 7.dp), fontSize = 13.sp, color = Color(0xFF555555))
                }
                OutlinedCard {
                    InfoRow("시간", freeTimeLabel(session.start, session.end))
                    InfoRow("계획한 공부 시간", PlanGrouping.formatDuration(session.durationMinutes))
                    replacement?.let { InfoRow("추가한 이어서 공부할 시간", freeTimeLabel(it.start, it.end)) }
                }
                if (unsaved) Note(UNSAVED_REPORT)
                if (canReport) {
                    PrimaryButton(if (report == null) "공부 기록하기" else "기록 수정하기", onReport,
                        enabled = storage == PlanStorage.Ready)
                } else if (report == null) {
                    Note("${monthDay(session.start.toLocalDate())}부터 기록할 수 있어요.")
                }
                if (onDelete != null) androidx.compose.material3.TextButton(onClick = { confirmDelete = true }) {
                    Text("이 학습 일정 삭제", color = androidx.compose.ui.graphics.Color(0xFFC23039))
                }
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
)

/**
 * calendar-prototype's conflict banner at the top of a session: what it overlaps, and
 * 직접 수정하기 and 자동 수정하기 when the session can still be moved. X keeps the current time.
 */
@Composable
internal fun ConflictBanner(conflict: CalendarConflict, fix: ConflictFixUi) {
    val shape = RoundedCornerShape(18.dp)
    Box(Modifier.fillMaxWidth().clip(shape).background(Color(0xFFFFF0F1)).border(1.dp, Color(0xFFF3D5D7), shape)
        .testTag("session-conflict-banner")) {
        Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 19.dp, bottom = 17.dp)) {
            Text("다른 일정과 겹쳐요", Modifier.padding(end = 32.dp, bottom = 10.dp), fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold, color = Color(0xFFA82B35))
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
                Box(Modifier.weight(1f).height(44.dp).clip(button).background(Color.White).border(1.dp, Color(0xFFE6B7BD), button)
                    .clickable(enabled = !fix.searching, role = Role.Button, onClick = fix.onManual), contentAlignment = Alignment.Center) {
                    Text("직접 수정하기", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFA02F39))
                }
                Box(Modifier.weight(1f).height(44.dp).clip(button).background(Color(0xFFA93944))
                    .clickable(enabled = !fix.searching, role = Role.Button, onClick = fix.onAuto), contentAlignment = Alignment.Center) {
                    Text(if (fix.searching) "빈 시간 찾는 중…" else "자동 수정하기", fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            }
        }
        fix.onKeep?.let { keep ->
            Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(36.dp).clip(CircleShape).clickable(onClick = keep)
                .semantics { contentDescription = "현재 일정 유지하고 충돌 해제" }, contentAlignment = Alignment.Center) {
                Text("×", fontSize = 26.sp, color = Color(0xFF99686D))
            }
        }
    }
}
