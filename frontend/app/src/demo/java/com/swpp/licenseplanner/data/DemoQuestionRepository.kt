package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.domain.Question

/** Demo flavor: returns the bundled fixture for the certification without any network call. */
class DemoQuestionRepository(
    private val byCertification: Map<String, List<Question>> = DemoQuestionFixture.byCertification,
) : QuestionRepository {
    override suspend fun load(certificationId: String): QuestionOutcome =
        byCertification[certificationId]?.let { QuestionOutcome.Loaded(it) } ?: QuestionOutcome.Failure(ApiError.Configuration)
}
