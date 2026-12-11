package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.data.ApiError
import com.swpp.licenseplanner.data.AvailabilityWire
import com.swpp.licenseplanner.data.ShortenedSession
import com.swpp.licenseplanner.domain.ManualMoveRejection
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.WireDateTime
import com.swpp.licenseplanner.ui.AdjustmentSelection
import com.swpp.licenseplanner.ui.AdjustmentState
import com.swpp.licenseplanner.ui.adjustmentMessage
import com.swpp.licenseplanner.ui.message
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/** Calendar drags move study sessions in steps of this many minutes, as in calendar-prototype. */
internal const val CALENDAR_MOVE_STEP_MINUTES = 15

private const val MINUTES_PER_DAY = 24 * 60

/**
 * A study session being moved on the calendar and its proposed start. [timed] is true when the
 * proposal came from the week or day timetable, so its time may differ from the original.
 * Nothing is sent until the learner confirms it.
 */
internal data class CalendarMoveDraft(
    val entry: CalendarEntry,
    val start: LocalDateTime,
    val timed: Boolean,
    /** Where the move was started; a move from a session's conflict notice returns there. */
    val origin: CalendarMoveOrigin = CalendarMoveOrigin.Calendar,
    /** The start was suggested by 자동 수정하기 rather than chosen by the learner. */
    val auto: Boolean = false,
) {
    val duration: Duration get() = Duration.between(entry.start, entry.end)
    val end: LocalDateTime get() = start.plus(duration)
    val unchanged: Boolean get() = start == entry.start
}

internal enum class CalendarMoveOrigin { Calendar, Detail }

/** A move the calendar should open, e.g. from a session's 직접 수정하기 or 자동 수정하기. */
internal data class CalendarMoveRequest(val ordinal: Int, val scheduleId: String, val start: LocalDateTime? = null)

/** Why a proposed destination cannot be confirmed; the server refuses the same destinations. */
internal enum class CalendarMoveProblem(val message: String) {
    Past("오늘·미래 일정은 어제 이전 날짜로 옮길 수 없어요."),
    /** A reported historical session may only move within its own date. */
    OtherDate("지난 날짜에 기록한 일정은 같은 날 안에서만 옮길 수 있어요."),
    /** An unreported session before today cannot be picked up or moved. */
    Started("지난 날짜의 일정은 기록한 뒤에 옮길 수 있어요."),
    BeforePreparation("준비 시작일 이전으로는 학습 일정을 옮길 수 없어요."),
    AfterExam("시험일 이후로는 학습 일정을 옮길 수 없어요."),
    StudyOverlap("같은 계획의 다른 공부 일정과 겹쳐요."),
}

/**
 * Reported sessions can be picked up; unreported sessions can be picked up from today's date onward.
 */
private fun pickupAllowed(plan: SessionPlan, scheduleId: String, start: LocalDateTime, now: LocalDateTime): Boolean =
    plan.checkInFor(scheduleId) != null || !start.toLocalDate().isBefore(now.toLocalDate())

/**
 * Whether [entry] can be picked up: an untimed or phone event never can, and a study session only
 * when its plan is adjustable and it is reported or dated today or later.
 */
internal fun canStartCalendarMove(entry: CalendarEntry, plan: SessionPlan?, now: LocalDateTime): Boolean =
    !entry.phone && !entry.allDay && plan != null && plan.ordinal == entry.planOrdinal && plan.canAdjust &&
        plan.isStudy(entry.id) && pickupAllowed(plan, entry.id, entry.start, now)

/** A month-view drop keeps the session's time and changes only its date. */
internal fun monthMoveStart(entry: CalendarEntry, date: LocalDate): LocalDateTime = LocalDateTime.of(date, entry.start.toLocalTime())

internal fun dateOnlyCalendarMove(draft: CalendarMoveDraft): CalendarMoveDraft = draft.copy(
    start = monthMoveStart(draft.entry, draft.start.toLocalDate()), timed = false,
    origin = CalendarMoveOrigin.Calendar, auto = false,
)

/**
 * The start a timetable drop proposes on [date]: the pointer's minute of day less the minute
 * offset at which the session was grabbed. It moves from [original]'s time of day in whole steps,
 * so a session starting off the quarter hour keeps its minutes, and stays within the day.
 */
internal fun timedMoveStart(date: LocalDate, pointerMinute: Float, grabMinute: Float, original: LocalDateTime): LocalDateTime {
    val base = original.hour * 60 + original.minute
    val steps = ((pointerMinute - grabMinute - base) / CALENDAR_MOVE_STEP_MINUTES).roundToInt()
    var minute = base + steps * CALENDAR_MOVE_STEP_MINUTES
    while (minute < 0) minute += CALENDAR_MOVE_STEP_MINUTES
    while (minute > MINUTES_PER_DAY - CALENDAR_MOVE_STEP_MINUTES) minute -= CALENDAR_MOVE_STEP_MINUTES
    return date.atStartOfDay().plusMinutes(minute.toLong())
}

/**
 * Historical reported sessions stay on their original date. Today's and future sessions can move
 * anywhere from today's midnight onward. Then, in the server's order: not before the
 * preparation start, ending by the exam date, and no overlap with the plan's other study rows.
 */
internal fun calendarMoveProblem(draft: CalendarMoveDraft, plan: SessionPlan, now: LocalDateTime): CalendarMoveProblem? {
    val today = now.toLocalDate()
    val historical = draft.entry.start.toLocalDate() < today
    if (historical && plan.checkInFor(draft.entry.id) != null) {
        if (draft.start.toLocalDate() != draft.entry.start.toLocalDate()) return CalendarMoveProblem.OtherDate
    } else if (draft.start.toLocalDate() < today) {
        return CalendarMoveProblem.Past
    }
    val preparation = WireDateTime.parseOrNull(plan.original.preparationStart)
    if (preparation != null && draft.start < preparation) return CalendarMoveProblem.BeforePreparation
    val exam = WireDateTime.parseOrNull(plan.original.examDate)
    if (exam != null && draft.end > exam) return CalendarMoveProblem.AfterExam
    val overlapsStudy = plan.current.schedules.any { row ->
        row.scheduleId != draft.entry.id && plan.isStudy(row.scheduleId) && run {
            val start = WireDateTime.parseOrNull(row.startDate) ?: return@run false
            val end = WireDateTime.parseOrNull(row.endDate) ?: return@run false
            start < draft.end && end > draft.start
        }
    }
    return if (overlapsStudy) CalendarMoveProblem.StudyOverlap else null
}

/**
 * What stops the session [scheduleId] of [plan] moving to [destination] at [minute], read from the
 * plan as it is now: first whether the session can still be picked up, then the destination rules.
 */
internal fun calendarMoveFinalProblem(
    plan: SessionPlan,
    scheduleId: String,
    destination: LocalDateTime,
    minute: LocalDateTime,
): CalendarMoveProblem? {
    val row = plan.current.schedules.firstOrNull { it.scheduleId == scheduleId && plan.isStudy(it.scheduleId) } ?: return null
    val start = WireDateTime.parseOrNull(row.startDate) ?: return null
    val end = WireDateTime.parseOrNull(row.endDate) ?: return null
    if (!pickupAllowed(plan, scheduleId, start, minute)) return CalendarMoveProblem.Started
    val entry = CalendarEntry(plan.ordinal, scheduleId, row.topic, start, end)
    return calendarMoveProblem(CalendarMoveDraft(entry, destination, timed = destination.toLocalTime() != start.toLocalTime()), plan, minute)
}

/** Timed entries other than the moved session that overlap its proposed interval. */
internal fun calendarMoveOverlaps(draft: CalendarMoveDraft, entries: List<CalendarEntry>): List<CalendarEntry> =
    entries.filter { other ->
        other.blocksTime && !other.allDay && !(other.id == draft.entry.id && other.planOrdinal == draft.entry.planOrdinal) &&
            other.start < draft.end && other.end > draft.start
    }

internal data class CalendarMoveTimeReview(val overlap: Boolean, val outside: Boolean) {
    val message: String get() = listOfNotNull(
        "같은 시간에 다른 일정이 있어요.".takeIf { overlap },
        "설정한 공부 선호 시간 밖이에요.".takeIf { outside },
        "선택한 날짜의 일 보기에서 학습 시간을 조정할 수 있어요. 아직 일정은 이동하지 않았어요.",
    ).joinToString("\n")
}

/** Includes same-plan rows even when they aren't currently displayed on the calendar. */
internal fun calendarMoveTimeReview(draft: CalendarMoveDraft, plan: SessionPlan,
                                    entries: List<CalendarEntry>): CalendarMoveTimeReview {
    val samePlanOverlap = plan.current.schedules.any { row ->
        row.scheduleId != draft.entry.id && plan.isStudy(row.scheduleId) && run {
            val start = WireDateTime.parseOrNull(row.startDate) ?: return@run false
            val end = WireDateTime.parseOrNull(row.endDate) ?: return@run false
            start < draft.end && end > draft.start
        }
    }
    val overlap = samePlanOverlap || calendarMoveOverlaps(draft, entries).isNotEmpty()
    val outside = AvailabilityWire.context(plan.original)?.let { !it.fitsOneWindow(draft.start, draft.end) } ?: false
    return CalendarMoveTimeReview(overlap, outside)
}

/**
 * What the calendar shows while [draft] is previewed: the session only at its proposed time,
 * marked as a preview, and every overlapping entry marked as well. The original place is hidden.
 */
internal fun calendarMovePreviewEntries(entries: List<CalendarEntry>, draft: CalendarMoveDraft, actualConflicts: Boolean = false, now: LocalDateTime = LocalDateTime.MIN): List<CalendarEntry> {
    val overlapping = calendarMoveOverlaps(draft, entries).map { it.planOrdinal to it.id }.toSet()
    val moved = entries.map { entry ->
        when {
            entry.id == draft.entry.id && entry.planOrdinal == draft.entry.planOrdinal ->
                entry.copy(start = draft.start, end = draft.end, preview = true, moveOverlap = overlapping.isNotEmpty())
            (entry.planOrdinal to entry.id) in overlapping -> entry.copy(moveOverlap = true)
            else -> entry
        }
    }.sortedWith(compareBy({ it.start }, { it.planOrdinal }, { it.id }))
    if (!actualConflicts) return moved
    val clean = moved.map { it.copy(conflict = false) }
    return withConflictMarks(clean, calendarConflicts(clean, now))
}

/** `11월 27일 금요일`, the preview sheet's heading. */
internal fun calendarMoveHeading(date: LocalDate): String =
    "${date.monthValue}월 ${date.dayOfMonth}일 ${date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.KOREAN)}"

/** `14:00–15:00`, with `다음 날` when the interval ends after midnight. */
internal fun calendarMoveTimes(start: LocalDateTime, end: LocalDateTime): String {
    val endText = WireDateTime.formatTime(end.toLocalTime())
    val nextDay = end.toLocalDate() > start.toLocalDate() && end.toLocalTime() != LocalTime.MIDNIGHT
    return "${WireDateTime.formatTime(start.toLocalTime())}–" + if (nextDay) "다음 날 $endText" else endText
}

/** `2026.11.27`, the date line of the before/after comparison. */
internal fun calendarMoveDate(date: LocalDate): String =
    "${date.year}.${date.monthValue.toString().padStart(2, '0')}.${date.dayOfMonth.toString().padStart(2, '0')}"

/** The line under the heading, following calendar-prototype's wording. */
internal fun calendarMoveSummary(draft: CalendarMoveDraft, problem: CalendarMoveProblem?, dragging: Boolean): String {
    val title = draft.entry.title
    return when {
        draft.origin == CalendarMoveOrigin.Detail && draft.unchanged && !dragging -> "$title · 이동할 날짜를 선택해주세요"
        problem != null -> "$title · 옮길 수 없는 시간 미리보기"
        draft.auto && !dragging -> "$title · 자동 수정 제안"
        draft.timed -> "$title · " + if (dragging) calendarMoveTimes(draft.start, draft.end) else "변경 내용을 확인해주세요"
        draft.start.toLocalDate() == draft.entry.start.toLocalDate() -> "$title · 원래 날짜에 유지 예정"
        else -> "$title · ${draft.entry.start.monthValue}월 ${draft.entry.start.dayOfMonth}일에서 이동 예정"
    }
}

/** The guidance above the buttons, following calendar-prototype's wording. */
internal const val MONTH_MOVE_DRAG_GUIDANCE = "원하는 날짜로 드래그해주세요. 손을 놓으면 변경 내용을 확인할 수 있어요."
internal const val MONTH_MOVE_DROP_GUIDANCE = "변경 내용을 확인해주세요. 확인 전에는 일정이 바뀌지 않아요."

internal fun calendarMoveGuidance(draft: CalendarMoveDraft, problem: CalendarMoveProblem?, overlap: Boolean, dragging: Boolean): String = when {
    draft.origin == CalendarMoveOrigin.Detail && draft.unchanged && !dragging ->
        "날짜를 누르거나 깜빡이는 일정을 드래그해주세요. 확인 전에는 일정이 바뀌지 않아요."
    problem != null -> "${problem.message} 다른 날짜나 시간으로 다시 옮겨주세요."
    !draft.timed -> (if (overlap) "같은 시간에 다른 일정이 있어요. " else "") +
        if (dragging) MONTH_MOVE_DRAG_GUIDANCE else MONTH_MOVE_DROP_GUIDANCE
    overlap -> "같은 시간에 다른 일정이 있어요. " + when {
        dragging -> "손을 놓으면 이동 여부를 선택할 수 있어요."
        else -> "확인하면 이 날짜와 시간으로 이동합니다."
    }
    dragging -> "15분 단위로 시간을 조절해요. 손을 놓으면 변경 내용을 확인해요."
    else -> "학습 길이와 결과는 유지됩니다. 확인할 때 이동해요."
}

/** A confirmed calendar move of one session, while its outcome is followed on the calendar. */
internal data class CalendarMoveSubmission(val ordinal: Int, val scheduleId: String, val start: LocalDateTime)

/** Where a confirmed calendar move stands, read from the shared adjustment selection. */
internal sealed interface CalendarMoveProgress {
    /** The calendar review or the request is running. */
    data object Sending : CalendarMoveProgress
    /** The session moved and the plan was replaced. */
    data object Moved : CalendarMoveProgress
    /** Outside the study windows: this exact time may be confirmed once. */
    data object OutsideWindows : CalendarMoveProgress
    /** An imported calendar event overlaps; checking the overlap again may send it with consent. */
    data class ExternalOverlap(val message: String) : CalendarMoveProgress
    /** The destination was refused; another time must be chosen. */
    data class Rejected(val message: String) : CalendarMoveProgress
    /** The request failed; the same request may be retried. */
    /** [error] is kept for the opt-in 세부 메시지. */
    data class Failed(val message: String, val error: ApiError? = null) : CalendarMoveProgress
    /** The review was cancelled before sending; the draft can be confirmed again. */
    data object Ready : CalendarMoveProgress
    /** The move is no longer open, so the preview closes. */
    data object Closed : CalendarMoveProgress
}

/**
 * The progress of [submission] in [selection]. [reviewing] is true while the calendar overlap
 * review for the chosen time is open.
 */
internal fun calendarMoveProgress(
    submission: CalendarMoveSubmission,
    selection: AdjustmentSelection,
    reviewing: Boolean,
): CalendarMoveProgress {
    if (selection.planOrdinal != submission.ordinal || selection.failedScheduleId != submission.scheduleId) {
        return CalendarMoveProgress.Closed
    }
    val state = selection.state
    return when {
        // An earlier move of the same session may still be shown until this one is under way.
        state is AdjustmentState.Success -> if (state.targetScheduleId == submission.scheduleId &&
            (state.move == null || WireDateTime.parseOrNull(state.move.after.startDate) == submission.start)) CalendarMoveProgress.Moved
        else CalendarMoveProgress.Closed
        reviewing || state == AdjustmentState.Loading -> CalendarMoveProgress.Sending
        // The shortened-sessions question is open; nothing is sent or saved until it is answered.
        selection.manual?.shortened?.isNotEmpty() == true -> CalendarMoveProgress.Sending
        // Refused at the last check before sending: the draft is kept and the reason shown.
        selection.manual?.refusal != null && selection.manual.newStart == submission.start ->
            CalendarMoveProgress.Rejected(selection.manual.refusal)
        selection.canConfirmOutsideAvailability -> CalendarMoveProgress.OutsideWindows
        state is AdjustmentState.Failure -> when (val error = state.error) {
            ApiError.ManualMoveRejected(ManualMoveRejection.ExternalEventOverlap) ->
                CalendarMoveProgress.ExternalOverlap(ManualMoveRejection.ExternalEventOverlap.message())
            is ApiError.ManualMoveRejected -> CalendarMoveProgress.Rejected(error.reason.message())
            else -> CalendarMoveProgress.Failed(error.adjustmentMessage(), error)
        }
        selection.manual?.newStart == submission.start -> CalendarMoveProgress.Ready
        else -> CalendarMoveProgress.Closed
    }
}

/** `12/3 18:00–18:20 (20분)`, one future session a move would leave under 30 minutes. */
internal fun shortenedSessionLine(session: ShortenedSession): String {
    val start = WireDateTime.parseOrNull(session.start)
    val end = WireDateTime.parseOrNull(session.end)
    if (start == null || end == null) return "${session.start}–${session.end} (${session.minutes}분)"
    return "${start.monthValue}/${start.dayOfMonth} ${WireDateTime.formatTime(start.toLocalTime())}–" +
        "${WireDateTime.formatTime(end.toLocalTime())} (${session.minutes}분)"
}

/** A study session that overlaps other entries, with what it overlaps. */
internal data class CalendarConflict(val entry: CalendarEntry, val overlaps: List<CalendarEntry>)

/**
 * The shown study sessions that conflict, as in the prototype: a session with a current calendar
 * conflict notice, or an upcoming session overlapping an entry of another plan or a phone event
 * shown on the calendar. Within one plan the server never lets study sessions overlap.
 */
internal fun calendarConflicts(entries: List<CalendarEntry>, now: LocalDateTime): List<CalendarConflict> =
    entries.filter { !it.phone && !it.allDay && it.end > now }.mapNotNull { entry ->
        val overlaps = entries.filter { other ->
            other.blocksTime && other.end > now && (!other.allDay || other.phone) && (other.planOrdinal to other.id) != (entry.planOrdinal to entry.id) && other.start < entry.end && other.end > entry.start
        }
        when {
            entry.conflict -> CalendarConflict(entry, overlaps)
            entry.end > now && overlaps.isNotEmpty() -> CalendarConflict(entry, overlaps)
            else -> null
        }
    }

/** [entries] with every conflicting session marked, so the calendar shows its warning. */
internal fun withConflictMarks(entries: List<CalendarEntry>, conflicts: List<CalendarConflict>): List<CalendarEntry> {
    val keys = conflicts.map { it.entry.planOrdinal to it.entry.id }.toSet()
    return entries.map { if (!it.conflict && (it.planOrdinal to it.id) in keys) it.copy(conflict = true) else it }
}

/** `팀 회의 · 오후 6:30–오후 7:30`, one overlapped entry in the prototype's conflict text. */
internal fun calendarConflictLine(entry: CalendarEntry): String =
    if (entry.allDay) "${entry.title} · 종일" else "${entry.title} · ${calendarTimeLabel(entry.start)}–${calendarTimeLabel(entry.end)}"
