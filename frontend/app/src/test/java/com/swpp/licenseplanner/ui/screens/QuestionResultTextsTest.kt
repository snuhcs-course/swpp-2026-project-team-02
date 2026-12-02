package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.domain.QuestionResult
import com.swpp.licenseplanner.domain.UNKNOWN_LABEL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class QuestionResultTextsTest {
    @Test fun anUnknownAnswerShowsTheSameWordingAsItsChoice() {
        assertEquals(Triple("잘 모르겠어요", "잘 모르겠어요", "A. 첫 선택지"),
            questionResultTexts(QuestionResult.Unknown("A. 첫 선택지"), null))
        assertNotEquals(UNKNOWN_LABEL, UNKNOWN_CHOICE_TEXT)
    }

    @Test fun answeredResultsShowTheChosenAndCorrectAnswers() {
        assertEquals(Triple("오답", "B", "A"), questionResultTexts(QuestionResult.Wrong("B", "A"), null))
        assertEquals(Triple("정답", "A", "A"), questionResultTexts(QuestionResult.Correct, "A"))
    }
}
