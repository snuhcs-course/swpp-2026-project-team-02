package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.diagnostics.ApiOperation
import com.swpp.licenseplanner.diagnostics.RequestTimer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * `GET <base>/certifications/{id}/questions`. Returns the validated set in
 * response order; failures never fall back to bundled questions. [requests] times each call.
 */
class LiveQuestionRepository(
    private val baseUrl: String,
    private val client: OkHttpClient = createApiHttpClient(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val requests: RequestTimer = RequestTimer.Off,
) : QuestionRepository {
    override suspend fun load(certificationId: String): QuestionOutcome {
        val request = Request.Builder()
            .url(apiUrl(baseUrl, "/certifications/$certificationId/questions?attempt=1"))
            .get()
            .build()
        return when (val outcome = client.executeApi(request, io, operation = ApiOperation.QuestionLoad, timer = requests)) {
            is HttpOutcome.Failed -> QuestionOutcome.Failure(outcome.error)
            is HttpOutcome.Ok -> try {
                val questions = QuestionAdapter.parse(outcome.body, certificationId)
                QuestionOutcome.Loaded(questions, QuestionAdapter.attempt(outcome.body, questions))
            } catch (error: InvalidQuestionDataException) {
                QuestionOutcome.Failure(ApiError.InvalidResponse(error.message))
            }
        }
    }
}
