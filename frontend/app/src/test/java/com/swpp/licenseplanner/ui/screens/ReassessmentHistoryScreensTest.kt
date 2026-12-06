package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.domain.QuestionResult
import com.swpp.licenseplanner.domain.ReassessmentRecord
import com.swpp.licenseplanner.domain.ReassessmentRecordAnswer
import com.swpp.licenseplanner.domain.ReassessmentResult
import com.swpp.licenseplanner.domain.ReassessmentTopicScore
import com.swpp.licenseplanner.domain.UNKNOWN_KEY
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReassessmentHistoryScreensTest {
    private fun record(day: Int, correct: Int, total: Int = 18) =
        ReassessmentRecord(LocalDate.of(2026, 11, day), correct, total, emptyList(), emptyList())

    private fun records(count: Int) = (1..count).map { record(it, it) }

    private fun answer(chosen: String, result: ReassessmentResult) = ReassessmentRecordAnswer(
        questionId = 4, prompt = "SUM 함수는 무엇을 하나요?", options = linkedMapOf("A" to "평균", "B" to "개수", "C" to "합계"),
        chosen = chosen, correctAnswer = "C", result = result, topic = "함수", possibleScore = 5.0, explanation = "SUM은 합계를 구해요.",
    )

    @Test fun chartUsesSevenRecentValidScoresInChronologicalOrderWithOriginalIndices() {
        val points = reassessmentChartPoints(records(9))
        assertEquals((2..8).toList(), points.map { it.historyIndex })
        assertEquals((3..9).toList(), points.map { it.attempt })
        assertEquals(records(9).takeLast(7).map { it.scorePercent }, points.map { it.percent })
        assertTrue(reassessmentChartPoints(emptyList()).isEmpty())
        assertEquals(1, reassessmentChartPoints(records(1)).size)
    }

    @Test fun chartKeepsFixedAndAdaptiveScoresInSeparateSeries() {
        val points = reassessmentChartPoints(listOf(record(1, 10), record(2, 4, 6).copy(scoringMode = "adaptive"), record(3, 11)))
        val series = reassessmentChartSeries(points)
        assertEquals(listOf(0, 2), series.getValue("fixed").map { it.index })
        assertEquals(listOf(1), series.getValue("adaptive").map { it.index })
    }

    @Test fun sevenRecordsShowTheFiveNewestFirstNumberedFromTheOldest() {
        val rows = reassessmentRows(records(7), isDemo = false, limit = REASSESSMENT_SECTION_LIMIT)
        assertEquals(listOf("7차 재진단", "6차 재진단", "5차 재진단", "4차 재진단", "3차 재진단"), rows.map { it.title })
        assertEquals(listOf(6, 5, 4, 3, 2), rows.map { it.index })
    }

    @Test fun theFullListHoldsEveryRecordFromTheNewestToTheOldest() {
        val rows = reassessmentRows(records(7), isDemo = false)
        assertEquals((7 downTo 1).map { "${it}차 재진단" }, rows.map { it.title })
    }

    @Test fun fewerRecordsThanTheLimitAreAllShownAndNoRecordsGiveNoRows() {
        assertEquals(listOf("2차 재진단", "1차 재진단"), reassessmentRows(records(2), false, REASSESSMENT_SECTION_LIMIT).map { it.title })
        assertTrue(reassessmentRows(emptyList(), false, REASSESSMENT_SECTION_LIMIT).isEmpty())
    }

    @Test fun aRowCarriesTheDateAndTheScoreWithItsPercent() {
        val row = reassessmentRows(listOf(record(8, 12)), isDemo = false).single()
        assertEquals("2026.11.08", row.date)
        assertEquals("12/18 (67%)", row.score)
    }

    @Test fun theAccessibleNameHoldsTitleDateAndScoreAndTheDemoLabelOnlyForDemoPlans() {
        val plain = reassessmentRows(listOf(record(8, 12)), isDemo = false).single()
        assertEquals("1차 재진단, 2026.11.08, 점수 12/18 (67%)", plain.accessibleName)
        assertFalse(REASSESSMENT_DEMO_RECORD in plain.accessibleName)
        val demo = reassessmentRows(listOf(record(8, 12)), isDemo = true).single()
        assertTrue(demo.isDemo && demo.accessibleName.endsWith(REASSESSMENT_DEMO_RECORD))
    }

    @Test fun aTopicTheFirstDiagnosticDidNotCoverHasNoBeforeValue() {
        assertEquals("처음 진단 50% → 이번 진단 75%", reassessmentTopicText(ReassessmentTopicScore("함수", 50, 75)))
        assertEquals("처음 진단 기록 없음 → 이번 진단 100%", reassessmentTopicText(ReassessmentTopicScore("차트", null, 100)))
    }

    @Test fun aWrongAnswerShowsTheChosenAndTheCorrectOptionAndMarksThemInTheOptionList() {
        val wrong = answer("B", ReassessmentResult.WRONG)
        assertEquals(QuestionResult.Wrong("B. 개수", "C. 합계"), wrong.questionResult())
        assertEquals(listOf("A. 평균", "B. 개수 (내 답)", "C. 합계 (정답)"), wrong.optionLines())
    }

    @Test fun anUnknownAnswerShowsTheUnknownResultAndTheDontKnowChoice() {
        val unknown = answer(UNKNOWN_KEY, ReassessmentResult.UNKNOWN)
        assertEquals(QuestionResult.Unknown("C. 합계"), unknown.questionResult())
        assertEquals(listOf("A. 평균", "B. 개수", "C. 합계 (정답)", "잘 모르겠어요 (내 답)"), unknown.optionLines())
    }

    @Test fun aCorrectAnswerIsCorrectAndMarksTheOneOptionAsBoth() {
        val right = answer("C", ReassessmentResult.CORRECT)
        assertEquals(QuestionResult.Correct, right.questionResult())
        assertEquals("C. 합계", right.correctOptionText())
        assertEquals("C. 합계 (내 답, 정답)", right.optionLines().last())
    }
}
