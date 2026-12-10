package com.swpp.licenseplanner.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.swpp.licenseplanner.data.StudyReminderController
import com.swpp.licenseplanner.data.StudyReminderPreferences
import com.swpp.licenseplanner.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Both the default setting and per-session override use the same choices and permission UI. */
@Composable
internal fun StudyReminderSetting(ordinal: Int? = null, scheduleId: String? = null, enabled: Boolean = true,
    draftMinutes: Int? = null, onDraftChange: ((Int?) -> Unit)? = null) {
    val context = LocalContext.current
    val preferences = remember(context) { StudyReminderPreferences(context) }
    var saved by remember { mutableStateOf(preferences.load()) }
    var dialog by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    val failure by StudyReminderController.failure.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) {
            saved = preferences.load(); revision++; StudyReminderController.requestRefresh(context)
        } }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val allowed = remember(revision) { StudyReminderController.notificationsAllowed(context) }
    val exact = remember(revision) { StudyReminderController.exactAllowed(context) }
    val settingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        revision++; StudyReminderController.requestRefresh(context)
    }
    fun requestExact() {
        if (!StudyReminderController.exactAllowed(context) && Build.VERSION.SDK_INT >= 31) {
            runCatching { settingsLauncher.launch(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))) }
                .onFailure { error = "기기 설정에서 알람 및 리마인더를 허용해 주세요." }
        }
    }
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        revision++; StudyReminderController.requestRefresh(context)
        if (granted) requestExact()
    }
    fun permissions() {
        when {
            !StudyReminderController.notificationsAllowed(context) -> {
                if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else runCatching { settingsLauncher.launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
                    .onFailure { error = "기기 설정에서 학습 일정 알림을 허용해 주세요." }
            }
            !StudyReminderController.exactAllowed(context) -> requestExact()
            else -> StudyReminderController.requestRefresh(context)
        }
    }
    val key = if (ordinal != null && scheduleId != null) reminderKey(ordinal, scheduleId) else null
    val draftMode = onDraftChange != null
    val global = key == null && !draftMode
    val selected = if (draftMode) draftMinutes else key?.let { saved.overrides[it] }
    val minutes = selected ?: saved.defaultMinutes
    val value = reminderLabel(minutes) + if (!global && selected == null) " · 기본값" else ""
    val content: @Composable ColumnScope.() -> Unit = {
        if (global) {
            SettingsActionButton(if (saving) "저장 중…" else value, onClick = { dialog = true },
                enabled = enabled, busy = saving, description = "기본 학습 일정 알람 설정")
        } else {
            Row(Modifier.fillMaxWidth().clickable(enabled = enabled && !saving, role = Role.Button) { dialog = true }
                .heightIn(min = 48.dp).semantics { contentDescription = "일정 알람 설정" },
                verticalAlignment = Alignment.CenterVertically) {
                CalendarIconGlyph(CalendarIcon.Bell, if (enabled && minutes >= 0) Color(0xFF202124) else Color.Gray, 24.dp)
                Text(if (saving) "저장 중…" else value, Modifier.weight(1f).padding(start = 12.dp), fontSize = 14.sp,
                    color = if (enabled) Color(0xFF202124) else Color.Gray)
                Text("›", fontSize = 24.sp, color = Color(0xFF777777))
            }
        }
        if ((minutes >= 0 || (global && saved.overrides.values.any { it >= 0 })) && (!allowed || !exact)) {
            Text(if (!allowed) "알림 권한이 없어 알람이 울리지 않아요." else "정확한 알람 권한이 필요해요.", fontSize = 12.sp, color = Color(0xFFB13C45))
            val permissionLabel = if (!allowed) "알림 허용하기" else "정확한 알람 허용하기"
            val openNotifications = {
                runCatching { settingsLauncher.launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
                    .onFailure { error = "기기 설정에서 알림을 허용해 주세요." }
                Unit
            }
            if (global) {
                SettingsActionButton(permissionLabel, onClick = ::permissions, enabled = enabled && !saving)
                if (!allowed) SettingsActionButton("알림 설정", onClick = openNotifications, enabled = enabled && !saving)
            } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = ::permissions, enabled = enabled && !saving) { Text(permissionLabel) }
                if (!allowed) TextButton(onClick = openNotifications, enabled = enabled && !saving) { Text("알림 설정") }
            }
        }
        (error ?: failure)?.let {
            Text(it, fontSize = 12.sp, color = Color(0xFFB13C45))
            val retry = { error = null; StudyReminderController.requestRefresh(context) }
            if (global) SettingsActionButton("다시 예약하기", onClick = retry, enabled = enabled && !saving, showChevron = false)
            else TextButton(onClick = retry) { Text("다시 예약하기") }
        }
    }
    if (global) SettingsCard(CalendarIcon.Bell, "기본 학습 일정 알람", "개별 설정하지 않은 학습 일정에 적용해요.", content)
    else Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(16.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    if (dialog) AlertDialog(onDismissRequest = { if (!saving) dialog = false },
        title = { PopupHelpTitle(if (global) "기본 학습 일정 알람" else "일정 알람", if (global) PopupHelpTopic.DEFAULT_REMINDER else PopupHelpTopic.REMINDER) },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()).selectableGroup()) {
                val options: List<Int?> = (if (!global) listOf(null) else emptyList()) + REMINDER_MINUTES
                options.forEach { option ->
                    val checked = if (global) option == saved.defaultMinutes else option == selected
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(checked, enabled = !saving, role = Role.RadioButton) {
                        if (onDraftChange != null) {
                            onDraftChange(option)
                            dialog = false
                            return@selectable
                        }
                        val next = if (key == null) saved.copy(defaultMinutes = requireNotNull(option))
                            else saved.copy(overrides = if (option == null) saved.overrides - key else saved.overrides + (key to option))
                        saving = true
                        scope.launch {
                            val success = withContext(Dispatchers.IO) { preferences.save(next) }
                            saving = false; dialog = false
                            if (success) { saved = next; error = null; StudyReminderController.requestRefresh(context)
                                if ((option ?: next.defaultMinutes) >= 0) permissions()
                            } else error = "알람 설정을 저장하지 못했어요. 다시 선택해 주세요."
                        }
                    }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = checked, onClick = null)
                        Text(if (option == null) "기본값 사용 (${reminderLabel(saved.defaultMinutes)})" else reminderLabel(option), Modifier.padding(start = 10.dp))
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { dialog = false }, enabled = !saving) { Text("닫기") } })
}
