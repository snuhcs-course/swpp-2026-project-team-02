package com.swpp.licenseplanner.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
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
import com.swpp.licenseplanner.ui.components.PrimaryButton

@Composable
internal fun SessionCertificate(ordinal: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CertificateIcon()
        Text("계획 $ordinal · $CERTIFICATION_NAME")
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
) {
    AppScreen("학습 일정", onNav = onBack) {
        StorageAlert(storage, onRetryLoad, onRetrySave)
        when {
            storage == PlanStorage.Loading -> LoadingBlock("저장된 계획을 불러오는 중이에요.")
            session == null -> Note("학습 일정을 더 이상 찾을 수 없어요.")
            else -> {
                SessionCertificate(ordinal)
                Heading(session.topic.ifBlank { "학습 일정" })
                InfoRow("시간", freeTimeLabel(session.start, session.end))
                InfoRow("계획한 공부 시간", PlanGrouping.formatDuration(session.durationMinutes))
                Note(checkInSummary(report))
                if (unsaved) Note(UNSAVED_REPORT)
                replacement?.let { InfoRow("추가한 이어서 공부할 시간", freeTimeLabel(it.start, it.end)) }
                if (canReport) {
                    PrimaryButton(if (report == null) "공부 기록하기" else "기록 수정하기", onReport,
                        enabled = storage == PlanStorage.Ready)
                } else if (report == null) {
                    Note("${monthDay(session.start.toLocalDate())}부터 기록할 수 있어요.")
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
                Heading(event.title)
                InfoRow("시간", calendarEntryTime(event.start, event.end, event.allDay))
            }
            display == CalendarDisplay.Loading -> LoadingBlock("휴대폰 일정을 불러오는 중이에요.")
            else -> Note("휴대폰 일정을 더 이상 찾을 수 없어요.")
        }
    }
}
