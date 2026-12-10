package com.swpp.licenseplanner.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class AssessmentCountLabelTest {
    @Test fun requiredStageAnnouncesTheSixFollowUpsFromTheBeginning() {
        assertEquals("1/6(필수)+6(맞춤)", assessmentQuestionCountLabel(0, 6, 6))
        assertEquals("6/6(필수)+6(맞춤)", assessmentQuestionCountLabel(5, 12, 6))
    }
    @Test fun followUpStageShowsItsOwnProgress() {
        assertEquals("6(필수)+1/6(맞춤)", assessmentQuestionCountLabel(6, 12, 6))
        assertEquals("6(필수)+6/6(맞춤)", assessmentQuestionCountLabel(11, 12, 6))
    }
    @Test fun fixedAssessmentsKeepTheOriginalCount() {
        assertEquals("1 / 18", assessmentQuestionCountLabel(0, 18, null))
    }
}
