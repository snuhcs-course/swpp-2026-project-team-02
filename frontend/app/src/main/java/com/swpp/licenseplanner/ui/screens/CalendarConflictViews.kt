package com.swpp.licenseplanner.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

private val ConflictRed = Color(0xFFB44A54)

/**
 * calendar-prototype's 충돌 일정 dialog: each conflicting session with its date and time and
 * what it overlaps. Choosing one closes the dialog and shows it in week view.
 */
@Composable
internal fun CalendarConflictList(conflicts: List<CalendarConflict>, onLocate: (CalendarEntry) -> Unit, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose) {
        Surface(shape = RoundedCornerShape(22.dp), color = Color.White, modifier = Modifier.testTag("calendar-conflict-list")) {
            Column(Modifier.padding(start = 22.dp, end = 22.dp, top = 20.dp, bottom = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("충돌 일정", Modifier.weight(1f), fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF202124))
                    Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onClose)
                        .semantics { contentDescription = "충돌 일정 닫기" }, contentAlignment = Alignment.Center) {
                        Text("×", fontSize = 24.sp, color = Color(0xFF777777))
                    }
                }
                Text("활성화된 계획에서 시간이 겹치는 일정이에요.", Modifier.padding(top = 4.dp, bottom = 6.dp),
                    fontSize = 12.sp, color = Color(0xFF777777))
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    if (conflicts.isEmpty()) Text("지금은 충돌 일정이 없어요.", Modifier.padding(vertical = 18.dp),
                        fontSize = 13.sp, color = Color(0xFF999999))
                    conflicts.forEachIndexed { index, conflict ->
                        val entry = conflict.entry
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button) { onLocate(entry) }
                            .semantics { contentDescription = "${entry.title} 주 보기에서 확인" }
                            .padding(horizontal = 8.dp, vertical = 13.dp)) {
                            Text(entry.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF202124))
                            Text("${calendarLongDate(entry.start.toLocalDate())} · ${calendarMoveTimes(entry.start, entry.end)}",
                                Modifier.padding(vertical = 8.dp), fontSize = 11.sp, color = Color(0xFF888888))
                            val lines = conflict.overlaps.map(::calendarConflictLine)
                                .ifEmpty { listOf("휴대폰 캘린더 일정과 시간이 겹쳐요") }
                            lines.forEach { Text(it, fontSize = 11.sp, lineHeight = 20.sp, color = ConflictRed) }
                        }
                        if (index < conflicts.lastIndex) HorizontalDivider(color = Color(0xFFEEEEEE))
                    }
                }
                Box(Modifier.fillMaxWidth().padding(top = 12.dp).height(46.dp).clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF2B8A57)).clickable(role = Role.Button, onClick = onClose),
                    contentAlignment = Alignment.Center) {
                    Text("닫기", color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** The prototype's bottom button back to the conflict list after a session was located. */
@Composable
internal fun ConflictReturnNotice(
    modifier: Modifier,
    label: String = "충돌 일정 목록으로 돌아가기",
    onReturn: () -> Unit,
    onDismiss: () -> Unit,
) {
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFFEAF5ED))
        .border(1.dp, Color(0xFFC9DECF), RoundedCornerShape(14.dp)).testTag("calendar-conflict-return"),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(role = Role.Button, onClick = onReturn).padding(vertical = 14.dp, horizontal = 12.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            CalendarIconGlyph(CalendarIcon.Back, Color(0xFF357548), 19.dp)
            Text(label, Modifier.padding(start = 9.dp), fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold, color = Color(0xFF357548))
        }
        Box(Modifier.size(44.dp).clickable(onClick = onDismiss).semantics { contentDescription = "돌아가기 안내 닫기" },
            contentAlignment = Alignment.Center) { Text("×", fontSize = 20.sp, color = Color(0xFF357548)) }
    }
}

/**
 * The calendar home's one-line phone-calendar notice: why conflicts could not be checked and the
 * one action that fixes it, in the prototype's soft banner style. × hides it until the app restarts.
 */
@Composable
internal fun HomeCalendarNotice(failure: com.swpp.licenseplanner.data.CalendarReadOutcome?, enabled: Boolean, onCheck: () -> Unit) {
    var dismissed by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val (text, action) = when (failure) {
        com.swpp.licenseplanner.data.CalendarReadOutcome.PermissionMissing -> "휴대폰 일정과 겹치는지 확인하려면 캘린더 권한이 필요해요." to "허용"
        com.swpp.licenseplanner.data.CalendarReadOutcome.Unavailable -> "휴대폰 캘린더를 불러오지 못했어요." to "다시 확인"
        else -> return
    }
    if (dismissed) return
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(Color(0xFFF0F6F2)).border(1.dp, Color(0xFFDDE8E0), RoundedCornerShape(12.dp))
        .padding(start = 12.dp).testTag("calendar-permission-notice"), verticalAlignment = Alignment.CenterVertically) {
        CalendarIconGlyph(CalendarIcon.Calendar, Color(0xFF52685A), 17.dp)
        Text(text, Modifier.weight(1f).padding(horizontal = 9.dp, vertical = 10.dp), fontSize = 12.sp, lineHeight = 17.sp,
            color = Color(0xFF3F5546))
        Text(action, Modifier.clip(RoundedCornerShape(8.dp)).background(if (enabled) Color(0xFF2B8A57) else Color(0xFFE5E5E8))
            .clickable(enabled = enabled, role = Role.Button, onClick = onCheck).padding(horizontal = 11.dp, vertical = 6.dp),
            fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (enabled) Color.White else Color(0xFFA0A0A6))
        Box(Modifier.size(40.dp).clickable { dismissed = true }.semantics { contentDescription = "안내 닫기" },
            contentAlignment = Alignment.Center) { Text("×", fontSize = 18.sp, color = Color(0xFF52685A)) }
    }
}
