package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.domain.Certifications
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The demo build wires only local repositories and never reads a device credential. */
class DemoFlavorRepositoriesTest {
    private val tokens = DeviceTokenSource { throw AssertionError("demo read the device credential") }

    @Test fun demoRepositoriesAreLocalAndNeverReadTheCredential() {
        assertTrue(FlavorRepositories.questionRepository(tokens) is DemoQuestionRepository)
        assertTrue(FlavorRepositories.planningRepository(tokens) is DemoPlanningRepository)
        assertTrue(FlavorRepositories.adjustmentRepository(tokens) is DemoAdjustmentRepository)
        assertTrue(FlavorRepositories.remainingStudyRepository(tokens) is DemoRemainingStudyRepository)
        assertTrue(FlavorRepositories.reassessmentRepository(tokens) is DemoReassessmentRepository)
    }

    @Test fun demoQuestionsAreSelectedByCertificationAndAnUnmappedIdFails() = runBlocking {
        val id = Certifications.all.first().id
        val expected = DemoQuestionFixture.byCertification.getValue(id)
        assertEquals(QuestionOutcome.Loaded(expected), DemoQuestionRepository().load(id))
        assertEquals(QuestionOutcome.Failure(ApiError.Configuration), DemoQuestionRepository().load("unknown_cert"))
        val reassessment = FlavorRepositories.reassessmentRepository(tokens)
        assertEquals(ReassessmentQuestionsOutcome.Loaded(DemoReassessmentFixture.byCertification.getValue(id)), reassessment.questions(id))
        assertEquals(ReassessmentQuestionsOutcome.Failure(ApiError.Configuration), reassessment.questions("unknown_cert"))
    }
}
