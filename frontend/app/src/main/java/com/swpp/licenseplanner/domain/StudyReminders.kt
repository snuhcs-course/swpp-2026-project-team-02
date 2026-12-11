package com.swpp.licenseplanner.domain

import kotlinx.serialization.Serializable
import java.time.ZoneId

/** Device-local only; absent overrides follow the default, -1 explicitly disables a reminder. */
@Serializable
data class StudyReminderSettings(val defaultMinutes: Int = 10, val overrides: Map<String, Int> = emptyMap()) {
    fun minutes(ordinal: Int, scheduleId: String): Int = overrides[reminderKey(ordinal, scheduleId)] ?: defaultMinutes
    fun valid() = defaultMinutes in REMINDER_MINUTES && overrides.values.all { it in REMINDER_MINUTES }
}
val REMINDER_MINUTES = listOf(-1, 0, 5, 10, 30, 60)
fun reminderKey(ordinal: Int, scheduleId: String) = "$ordinal|$scheduleId"
fun reminderLabel(minutes: Int) = when (minutes) { -1 -> "없음"; 0 -> "시작 시각"; 60 -> "1시간 전"; else -> "${minutes}분 전" }

@Serializable
data class StudyReminder(val ordinal: Int, val scheduleId: String, val title: String, val planName: String,
    val startsAt: Long, val fireAt: Long, val minutes: Int) {
    val key: String get() = reminderKey(ordinal, scheduleId)
}

/** The API and app use Korea-local timestamps, regardless of the phone's current timezone. */
fun studyReminders(plans: List<SessionPlan>, settings: StudyReminderSettings, hidden: Set<Int>): List<StudyReminder> {
    if (!settings.valid()) return emptyList()
    val zone = ZoneId.of("Asia/Seoul")
    return plans.filter { it.ordinal !in hidden && it.recovery == PlanRecovery.Ready }.flatMap { plan ->
        val exam = WireDateTime.parseOrNull(plan.original.examDate)?.toLocalDate() ?: return@flatMap emptyList()
        val start = WireDateTime.parseOrNull(plan.original.preparationStart)?.toLocalDate() ?: return@flatMap emptyList()
        PlanGrouping.sessions(plan.current.schedules).filter { !it.isExternal &&
            it.start.toLocalDate() in start..exam && plan.checkInFor(it.scheduleId)?.status != StudyCheckInStatus.Done
        }.mapNotNull { row ->
            val minutes = settings.minutes(plan.ordinal, row.scheduleId)
            if (minutes < 0) null else {
                val epoch = row.start.atZone(zone).toInstant().toEpochMilli()
                StudyReminder(plan.ordinal, row.scheduleId, row.topic.ifBlank { "학습 일정" }, plan.displayName,
                    epoch, epoch - minutes * 60_000L, minutes)
            }
        }
    }
}

/** Reserve one system alarm for the next group, so a large plan cannot exceed AlarmManager limits. */
fun nextReminderGroup(reminders: List<StudyReminder>, now: Long): List<StudyReminder> {
    val next = reminders.filter { it.fireAt > now }.minOfOrNull { it.fireAt } ?: return emptyList()
    return reminders.filter { it.fireAt == next }.sortedBy { it.key }
}

/** A delayed/stale broadcast must not notify a moved, deleted, disabled, completed or expired row. */
fun dueReminders(queued: List<StudyReminder>, current: List<StudyReminder>, now: Long): List<StudyReminder> {
    val active = current.associateBy { it.key }
    return queued.mapNotNull { old -> active[old.key]?.takeIf {
        it.fireAt == old.fireAt && it.startsAt == old.startsAt && now >= it.fireAt && now - it.fireAt <= 10 * 60_000L
    } }
}

/** A new row's alarm preference, published locally with the accepted schedule save. Null inherits the default. */
data class NewSessionReminder(val ordinal: Int, val scheduleId: String, val minutes: Int?) {
    fun applyTo(settings: StudyReminderSettings): StudyReminderSettings {
        require(minutes == null || minutes in REMINDER_MINUTES)
        val key = reminderKey(ordinal, scheduleId)
        return settings.copy(overrides = if (minutes == null) settings.overrides - key else settings.overrides + (key to minutes))
    }
}
