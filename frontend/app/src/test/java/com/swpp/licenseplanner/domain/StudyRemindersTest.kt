package com.swpp.licenseplanner.domain

import com.swpp.licenseplanner.data.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class StudyRemindersTest {
    private val row = ScheduleRow("study-1", "2026/11/20/18/00", "2026/11/20/19/00", "함수")
    private val plan = SessionPlan.register(1, RemainingStudyFixtures.original.copy(
        preparationStart = "2026/11/01/00/00", examDate = "2026/11/30/00/00"), StudyPlanResponse(listOf(row)), true)
    private fun reminders(settings: StudyReminderSettings = StudyReminderSettings(), plans: List<SessionPlan> = listOf(plan), hidden: Set<Int> = emptySet()) =
        studyReminders(plans, settings, hidden)

    @Test fun defaultIsTenMinutesAndOverridesAreScopedByPlanAndSession() {
        val settings = StudyReminderSettings(overrides = mapOf(reminderKey(1, "study-1") to 30))
        val second = plan.copy(ordinal = 2)
        val items = reminders(settings, listOf(plan, second)).associateBy { it.ordinal }
        assertEquals(30, items.getValue(1).minutes)
        assertEquals(10, items.getValue(2).minutes)
        assertEquals(10, StudyReminderSettings().defaultMinutes)
        assertEquals(30 * 60_000L, items.getValue(1).startsAt - items.getValue(1).fireAt)
        val expected = LocalDateTime.of(2026, 11, 20, 18, 0).atZone(ZoneId.of("Asia/Seoul")).toInstant().toEpochMilli()
        assertEquals(expected, items.getValue(1).startsAt)
    }
    @Test fun aNewSessionChoiceDoesNotChangeTheDefaultAndInheritClearsAnyOldOverride() {
        val original = StudyReminderSettings(10, mapOf("2|study-1" to 60))
        val custom = NewSessionReminder(1, "study-1", 30).applyTo(original)
        assertEquals(10, custom.defaultMinutes)
        assertEquals(30, custom.minutes(1, "study-1"))
        assertEquals(60, custom.minutes(2, "study-1"))
        assertEquals(original, NewSessionReminder(1, "study-1", null).applyTo(custom))
        assertEquals(-1, NewSessionReminder(1, "study-1", -1).applyTo(original).minutes(1, "study-1"))
    }
    @Test fun changingDefaultKeepsExplicitChoicesIncludingNoneAndResetFollowsDefault() {
        val key = reminderKey(1, "study-1")
        val none = StudyReminderSettings(60, mapOf(key to -1))
        assertTrue(reminders(none).isEmpty())
        assertEquals(60, reminders(none.copy(overrides = emptyMap())).single().minutes)
        assertEquals(0, reminders(StudyReminderSettings(-1, mapOf(key to 0))).single().minutes)
        assertFalse(StudyReminderSettings(7).valid())
    }
    @Test fun externalCompletedHiddenOutOfPeriodAndUncertainPlansAreNotScheduled() {
        assertTrue(reminders(hidden = setOf(1)).isEmpty())
        assertTrue(reminders(plans = listOf(plan.copy(recovery = PlanRecovery.ReloadRequired))).isEmpty())
        assertTrue(reminders(plans = listOf(plan.copy(checkIns = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Done, 100))))).isEmpty())
        assertTrue(reminders(plans = listOf(plan.copy(original = plan.original.copy(examDate = "2026/11/19/00/00")))).isEmpty())
        val external = row.copy(scheduleId = "external-1")
        assertTrue(reminders(plans = listOf(plan.copy(current = StudyPlanResponse(listOf(external))))).isEmpty())
    }
    @Test fun onlyOneNextGroupIsQueuedAndPastAlarmsAreNotReplayed() {
        val first = reminders().single()
        val later = first.copy(scheduleId = "study-2", fireAt = first.fireAt + 60_000)
        val same = first.copy(ordinal = 2)
        assertEquals(2, nextReminderGroup(listOf(first, later, same), first.fireAt - 1).size)
        assertEquals(listOf(later), nextReminderGroup(listOf(first, later, same), first.fireAt))
        assertTrue(nextReminderGroup(listOf(first), first.startsAt).isEmpty())
    }
    @Test fun movedDeletedDisabledCompletedOrLateBroadcastsNeverNotifyOldTime() {
        val first = reminders().single()
        assertEquals(listOf(first), dueReminders(listOf(first), listOf(first), first.fireAt))
        assertTrue(dueReminders(listOf(first), emptyList(), first.fireAt).isEmpty())
        assertTrue(dueReminders(listOf(first), listOf(first.copy(startsAt = first.startsAt + 60_000, fireAt = first.fireAt + 60_000)), first.fireAt).isEmpty())
        assertTrue(dueReminders(listOf(first), listOf(first), first.fireAt - 1).isEmpty())
        assertTrue(dueReminders(listOf(first), listOf(first), first.fireAt + 600_001).isEmpty())
        // Undo restores the same row identity and therefore its explicit alarm choice.
        val settings = StudyReminderSettings(overrides = mapOf(first.key to 5))
        assertEquals(5, reminders(settings).single().minutes)
    }
}
