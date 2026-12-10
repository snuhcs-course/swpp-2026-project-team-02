package com.swpp.licenseplanner.data

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.swpp.licenseplanner.BuildConfig
import com.swpp.licenseplanner.MainActivity
import com.swpp.licenseplanner.R
import com.swpp.licenseplanner.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

class StudyReminderPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("study-reminders-" + PlanStorageScope.fileName(StudyReminderController.scope), Context.MODE_PRIVATE)
    fun load(): StudyReminderSettings = runCatching {
        ApiJson.decodeFromString(StudyReminderSettings.serializer(), prefs.getString("settings", null) ?: return StudyReminderSettings())
            .takeIf { it.valid() } ?: StudyReminderSettings()
    }.getOrDefault(StudyReminderSettings())
    fun save(settings: StudyReminderSettings): Boolean = settings.valid() && prefs.edit()
        .putString("settings", ApiJson.encodeToString(StudyReminderSettings.serializer(), settings)).commit()
    internal fun queue(): ReminderQueue? = runCatching { ApiJson.decodeFromString(ReminderQueue.serializer(), prefs.getString("queue", null) ?: return null) }.getOrNull()
    internal fun queue(value: ReminderQueue): Boolean = prefs.edit().putString("queue", ApiJson.encodeToString(ReminderQueue.serializer(), value)).commit()
}

@Serializable
internal data class ReminderQueue(val token: String, val reminders: List<StudyReminder>)

/** No server calls and no writes to the plan format. Only committed schedules are eligible. */
object StudyReminderController {
    val scope: String get() = PlanStorageScope.of(BuildConfig.DEMO_MODE, BuildConfig.API_BASE_URL)
    private val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val _failure = MutableStateFlow<String?>(null)
    val failure = _failure.asStateFlow()
    private const val CHANNEL = "study-schedule-reminders"
    private const val TOKEN = "reminder_token"
    const val PLAN = "reminder_plan"
    const val SCHEDULE = "reminder_schedule"

    fun notificationsAllowed(context: Context): Boolean {
        ensureChannel(context)
        return (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            context.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }
    fun exactAllowed(context: Context) = Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    fun ready(context: Context) = notificationsAllowed(context) && exactAllowed(context)
    private fun ensureChannel(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "학습 일정 알람", NotificationManager.IMPORTANCE_HIGH).apply { description = "설정한 시각에 학습 일정을 알려줘요." })
    }
    private fun pending(context: Context, token: String = ""): PendingIntent = PendingIntent.getBroadcast(context, 0,
        Intent(context, StudyReminderReceiver::class.java).setAction("${context.packageName}.STUDY_REMINDER").putExtra(TOKEN, token),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun requestRefresh(context: Context) { val app = context.applicationContext; worker.launch { refresh(app) } }
    suspend fun refresh(context: Context) = withContext(Dispatchers.IO) {
        mutex.withLock { runCatching { scheduleNext(context) }.onFailure { _failure.value = "알람을 예약하지 못했어요. 다시 시도해 주세요." } }
        Unit
    }
    private suspend fun current(context: Context): List<StudyReminder>? {
        val snapshot = (AtomicFilePlanStore.open(context, scope).load() as? PlanStoreLoad.Loaded)?.snapshot ?: return null
        return studyReminders(snapshot.plans, StudyReminderPreferences(context).load(), CalendarVisibilityStore.open(context, scope).load())
    }
    private suspend fun scheduleNext(context: Context) {
        val manager = context.getSystemService(AlarmManager::class.java)
        val prefs = StudyReminderPreferences(context)
        val items = current(context)
        // An unreadable snapshot is not replaced. Cancel delivery until it can be restored.
        val group = if (items != null && ready(context)) nextReminderGroup(items, System.currentTimeMillis()) else emptyList()
        val queue = ReminderQueue(UUID.randomUUID().toString(), group)
        manager.cancel(pending(context))
        check(prefs.queue(queue))
        if (group.isNotEmpty() && (Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms())) manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, group.first().fireAt, pending(context, queue.token))
        _failure.value = if (items == null) "일정을 불러온 뒤 알람을 다시 예약해 주세요." else null
    }
    internal suspend fun receive(context: Context, token: String?) = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val prefs = StudyReminderPreferences(context)
                val queue = prefs.queue() ?: return@runCatching
                if (token == null || queue.token != token) return@runCatching
                // Consume first; a duplicate broadcast cannot display the same reminder twice.
                check(prefs.queue(ReminderQueue(UUID.randomUUID().toString(), emptyList())))
                val current = current(context)
                if (current != null && ready(context)) dueReminders(queue.reminders, current, System.currentTimeMillis()).forEach { item ->
                    val click = Intent(context, MainActivity::class.java).setData(Uri.parse("licenseplanner://study/${item.ordinal}/${Uri.encode(item.scheduleId)}"))
                        .putExtra(PLAN, item.ordinal).putExtra(SCHEDULE, item.scheduleId)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    val intent = PendingIntent.getActivity(context, 0, click, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                    val clock = Instant.ofEpochMilli(item.startsAt).atZone(ZoneId.of("Asia/Seoul")).format(DateTimeFormatter.ofPattern("M월 d일 HH:mm"))
                    val notification = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_stat_study_reminder)
                        .setContentTitle(item.title).setContentText("$clock · ${item.planName}")
                        .setStyle(NotificationCompat.BigTextStyle().bigText("$clock · ${item.planName}\n학습할 시간이에요."))
                        .setCategory(NotificationCompat.CATEGORY_EVENT).setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setAutoCancel(true).setContentIntent(intent).build()
                    if (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
                        NotificationManagerCompat.from(context).notify(item.key, 1, notification)
                }
                scheduleNext(context)
            }.onFailure { _failure.value = "알람을 확인하지 못했어요. 앱에서 다시 예약해 주세요." }
        }
        Unit
    }
}

class StudyReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (intent.action == "${context.packageName}.STUDY_REMINDER") StudyReminderController.receive(context.applicationContext, intent.getStringExtra("reminder_token"))
                else StudyReminderController.refresh(context.applicationContext)
            } finally { pending.finish() }
        }
    }
}
