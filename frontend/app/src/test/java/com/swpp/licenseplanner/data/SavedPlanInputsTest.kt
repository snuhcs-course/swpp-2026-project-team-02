package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.TestFixtures
import com.swpp.licenseplanner.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class SavedPlanInputsTest {
    private fun request() = (RequestMapper.map(TestFixtures.completeState()) as MappingResult.Ready).request

    @Test fun restoresSavedAnswersDatesAndMinutePreciseWeekReplacementsWithoutARequest() {
        val monday = LocalDate.of(2026, 10, 12)
        val windows = mapOf(Weekday.MONDAY to listOf(WindowSpec(LocalTime.of(17, 55), 65)))
        val original = request().copy(availabilityOverrides = AvailabilityWire.overrides(mapOf(monday to windows, monday.plusWeeks(1) to emptyMap())))
        val form = requireNotNull(savedPlanInputs(original))
        assertTrue(form.allAnswered)
        assertNull(form.attempt)
        assertEquals(original, (RequestMapper.map(form) as MappingResult.Ready).request)
        assertEquals(windows, form.studyAvailability.weekFor(monday))
        assertTrue(form.studyAvailability.weekFor(monday.plusWeeks(1)).isEmpty())
    }

    @Test fun editingTheCopyCannotChangeTheStoredRequest() {
        val original = request()
        val restored = requireNotNull(savedPlanInputs(original))
        val edited = paintAvailability(restored, restored.studyWeeks.first(), AvailabilityBrush.Exclude,
            mapOf(Weekday.MONDAY to setOf(36, 37)), true).copy(examDate = restored.examDate!!.plusDays(7))
        assertNotEquals(edited.examDate, restored.examDate)
        assertNotEquals(edited.studyAvailability, restored.studyAvailability)
        assertEquals(original, (RequestMapper.map(restored) as MappingResult.Ready).request)
    }

    @Test fun adaptiveRequestsRestoreSubmittedBaselineWithoutInventingFollowupAnswersOrTokens() {
        val form = TestFixtures.completeState()
        val qs = form.questions.take(3)
        val original = (RequestMapper.map(form.copy(questions = qs,
            attempt = AssessmentAttempt("adaptive", listOf(AssessmentGroup(qs[0].id, qs[1].id, qs[2].id))),
            answers = mapOf(qs[0].id to qs[0].correctAnswer, qs[2].id to UNKNOWN_KEY))) as MappingResult.Ready).request
        val restored = requireNotNull(savedPlanInputs(original))
        assertEquals(listOf(qs[0].id), restored.questions.map { it.id })
        assertNull(restored.attempt)
        assertTrue(restored.allAnswered)
        assertEquals(original, (RequestMapper.map(restored) as MappingResult.Ready).request)
    }

    @Test fun missingAssessmentOrUnrecognizedLevelStaysEditableInsteadOfFabricatingAnswers() {
        val original = request()
        val restored = requireNotNull(savedPlanInputs(original.copy(selfAssessment = "old custom level",
            assessmentResults = original.assessmentResults.copy(results = emptyList()))))
        assertNull(restored.level)
        assertTrue(restored.questions.isEmpty())
        assertFalse(restored.allAnswered)
    }
}
