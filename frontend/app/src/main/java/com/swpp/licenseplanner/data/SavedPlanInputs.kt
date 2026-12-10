package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.domain.*

/** Rebuild an independent creation form from the request saved with a plan, never its moved rows. */
fun savedPlanInputs(request: StudyPlanRequest): PlanFormState? {
    if (Certifications.byId(request.certificationId) == null) return null
    val start = WireDateTime.parseOrNull(request.preparationStart)?.toLocalDate() ?: return null
    val exam = WireDateTime.parseOrNull(request.examDate)?.toLocalDate() ?: return null
    val windows = AvailabilityWire.context(request) ?: return null
    val results = request.assessmentResults.results
    // A saved request contains the assessment rows actually submitted (adaptive baseline only).
    // It does not contain the rest of an adaptive question bank or an expiring attempt token.
    val questions = results.map { Question(it.problemId, it.question, it.choices.filterKeys { key -> key != UNKNOWN_KEY }, it.correctAnswer, it.possibleScore) }
    val level = CurrentLevel.fromSelfAssessment(request.certificationId, request.selfAssessment)
        ?: CurrentLevel.entries.firstOrNull { it.name.equals(request.selfAssessment, ignoreCase = true) }
    val form = PlanFormState(certificationId = request.certificationId, preparationStart = start, examDate = exam,
        level = level, questions = questions, answers = results.associate { it.problemId to it.userAnswer },
        availability = windows.base.toEditorDays(), availabilityOverrides = windows.overrides.mapValues { it.value.toEditorDays() },
        busySchedules = request.busySchedules.toList())
    return form.takeIf { CreationDraft(it, CreationStep.AVAILABILITY).isValid }
}
