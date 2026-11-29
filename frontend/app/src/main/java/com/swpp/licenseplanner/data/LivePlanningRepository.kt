package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.diagnostics.ApiOperation
import com.swpp.licenseplanner.diagnostics.RequestTimer
import com.swpp.licenseplanner.domain.WireDateTime
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * `POST <base>/study-plans` with the target assessment contract.
 * Failures are returned as-is: no legacy-payload retry and no demo fallback. [requests] times each call.
 */
class LivePlanningRepository(
    private val baseUrl: String,
    private val client: OkHttpClient = createApiHttpClient(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val requests: RequestTimer = RequestTimer.Off,
) : PlanningRepository {
    override suspend fun generate(request: StudyPlanRequest): PlanOutcome {
        val body = ApiJson.encodeToString(StudyPlanRequest.serializer(), request)
            .toRequestBody(JSON_MEDIA_TYPE)
        val httpRequest = Request.Builder()
            .url(apiUrl(baseUrl, "/study-plans"))
            .post(body)
            .build()
        return when (val outcome = client.executeApiCancellable(httpRequest, io, operation = ApiOperation.Generate, timer = requests)) {
            is HttpOutcome.Failed -> PlanOutcome.Failure(outcome.error)
            is HttpOutcome.Ok -> parse(outcome.body, request)
        }
    }

    private fun parse(body: String, request: StudyPlanRequest): PlanOutcome {
        val response = try {
            ApiJson.decodeFromString(StudyPlanResponse.serializer(), body)
        } catch (error: Exception) {
            return PlanOutcome.Failure(ApiError.InvalidResponse(error.message))
        }
        val badRow = response.schedules.firstOrNull { row ->
            val start = WireDateTime.parseOrNull(row.startDate)
            val end = WireDateTime.parseOrNull(row.endDate)
            start == null || end == null || !end.isAfter(start)
        }
        if (badRow != null) return PlanOutcome.Failure(ApiError.InvalidResponse("invalid schedule row ${badRow.scheduleId}"))
        // A returned context must be exactly the submitted one; an older server may omit it.
        val snapshot = response.availabilitySnapshot
        if (snapshot != null && AvailabilityWire.context(snapshot).let { it == null || it != AvailabilityWire.context(request) }) {
            return PlanOutcome.Failure(ApiError.InvalidResponse("availability snapshot does not match the request"))
        }
        return PlanOutcome.Success(response, isDemo = false)
    }

    companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
