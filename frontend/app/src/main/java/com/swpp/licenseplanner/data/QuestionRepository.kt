package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.domain.Question
import com.swpp.licenseplanner.domain.AssessmentAttempt

sealed interface QuestionOutcome {
    data class Loaded(val questions: List<Question>, val attempt: AssessmentAttempt? = null) : QuestionOutcome
    data class Failure(val error: ApiError) : QuestionOutcome
}

/** Example-question source; live GET or the demo fixture, chosen by flavor. */
interface QuestionRepository {
    suspend fun load(certificationId: String): QuestionOutcome
}
