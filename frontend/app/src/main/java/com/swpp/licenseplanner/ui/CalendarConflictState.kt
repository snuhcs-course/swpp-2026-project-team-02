package com.swpp.licenseplanner.ui

import com.swpp.licenseplanner.data.AvailabilityWire
import com.swpp.licenseplanner.data.CalendarBusySnapshot
import com.swpp.licenseplanner.data.CalendarReadOutcome
import com.swpp.licenseplanner.data.CalendarReadWindow
import com.swpp.licenseplanner.data.InvalidQuestionDataException
import com.swpp.licenseplanner.data.PlanSnapshot
import com.swpp.licenseplanner.data.QuestionAdapter
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.QuestionBankResponse
import com.swpp.licenseplanner.data.model.QuestionDto
import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.domain.CalendarConflictResult
import com.swpp.licenseplanner.domain.Certifications
import com.swpp.licenseplanner.domain.ConflictTarget
import com.swpp.licenseplanner.domain.PlanFormState
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.UNKNOWN_KEY
import com.swpp.licenseplanner.domain.WireDateTime
import java.time.LocalDateTime

enum class NoticePhase { Checking, Checked, Unchecked, Stale }

data class PlanConflictNotice(
    val source: SessionPlan,
    val conflicts: CalendarConflictResult = CalendarConflictResult(emptyList()),
    val phase: NoticePhase = NoticePhase.Unchecked,
    val checkedAt: LocalDateTime? = null,
    val failure: CalendarReadOutcome? = null,
) {
    val recovery: CalendarReadOutcome?
        get() = failure.takeIf { phase == NoticePhase.Unchecked || phase == NoticePhase.Stale }
}

data class NoticeCheckFeedback(val sequence: Int, val message: String)

internal fun PlanConflictNotice.checkedSummary(): String {
    val count = conflicts.matches.map { it.target.scheduleId }.distinct().size
    val result = if (count == 0) "겹치는 일정 없음" else "겹치는 공부 ${count}개"
    val time = checkedAt?.let { " · ${it.toLocalDate()} ${it.toLocalTime()} 확인" }.orEmpty()
    return "확인 완료 · $result$time"
}

data class KeepFeedback(val id: Int, val ordinal: Int, val scheduleId: String, val save: MoveSave = MoveSave.Saving)

/** Where a chosen-time move was started: the calendar, or the move screen of a session. */
enum class ManualMoveOrigin { MoveScreen, Calendar }

/** Captured manual destination and timing observation; never stored or sent over HTTP. */
data class ManualConflictReview(
    val id: Int,
    val source: SessionPlan,
    val scheduleId: String,
    val start: LocalDateTime,
    val window: CalendarReadWindow,
    val targets: List<ConflictTarget>,
    val retained: List<ScheduleRow>,
    val phase: ConflictPhase = ConflictPhase.RequestingPermission,
    val outcome: CalendarReadOutcome? = null,
    val conflicts: CalendarConflictResult = CalendarConflictResult(emptyList()),
    val externalConsent: Boolean = false,
    val outsideConsent: Boolean = false,
    val unchecked: Boolean = false,
    val origin: ManualMoveOrigin = ManualMoveOrigin.MoveScreen,
)

enum class ConflictKind { Creation, Replacement, Export }
enum class ConflictPhase { ReplacementConsent, RequestingPermission, AwaitingPermission, Reading, Review, Details, Unchecked, Generating, Saving, Unsaved, Replaced, Failed }

/** One explicit action's captured inputs and timing-only observation. Never persisted. */
data class CalendarConflictState(
    val id: Int,
    val kind: ConflictKind,
    val request: StudyPlanRequest,
    val window: CalendarReadWindow,
    val targets: List<ConflictTarget>,
    val phase: ConflictPhase,
    val form: PlanFormState? = null,
    val source: SessionPlan? = null,
    val envelope: PlanSnapshot? = null,
    val outcome: CalendarReadOutcome? = null,
    val conflicts: CalendarConflictResult = CalendarConflictResult(emptyList()),
    val exportConfirmation: CalendarExportPhase.Confirming? = null,
    val exportId: Int? = null,
) {
    val snapshot: CalendarBusySnapshot? get() = (outcome as? CalendarReadOutcome.Loaded)?.snapshot
    val running: Boolean get() = phase in setOf(ConflictPhase.Reading, ConflictPhase.Generating, ConflictPhase.Saving)
}

/** Validate retained assessment data without reconstructing or fetching a different assessment. */
internal fun StudyPlanRequest.canRegenerate(): Boolean {
    val start = WireDateTime.parseOrNull(preparationStart) ?: return false
    val exam = WireDateTime.parseOrNull(examDate) ?: return false
    val context = AvailabilityWire.context(this) ?: return false
    if (Certifications.byId(certificationId) == null || assessmentResults.certificationId != certificationId ||
        exam <= start || !context.hasWindows() || studyDaysPerWeek != context.weekdaysWithWindows().size) return false
    val results = assessmentResults.results
    return try {
        QuestionAdapter.validate(QuestionBankResponse(certificationId, questions = results.map {
            QuestionDto(it.problemId, it.question, it.choices, it.correctAnswer, it.possibleScore)
        }), certificationId)
        results.all { it.userAnswer in it.choices && it.isCorrect == (it.userAnswer != UNKNOWN_KEY && it.userAnswer == it.correctAnswer) }
    } catch (_: InvalidQuestionDataException) {
        false
    }
}
