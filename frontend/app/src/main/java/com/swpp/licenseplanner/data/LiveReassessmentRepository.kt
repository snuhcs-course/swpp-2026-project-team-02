package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.data.model.ReassessmentRequest
import com.swpp.licenseplanner.data.model.ReassessmentResponse
import com.swpp.licenseplanner.data.model.ReassessmentStudyReport
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.diagnostics.ApiOperation
import com.swpp.licenseplanner.diagnostics.RequestTimer
import com.swpp.licenseplanner.domain.Reassessment
import com.swpp.licenseplanner.domain.ReassessmentFailure
import com.swpp.licenseplanner.domain.StudyCheckIn
import com.swpp.licenseplanner.domain.WireDateTime
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import java.time.Duration
import java.util.Locale

/**
 * `GET <base>/certifications/{id}/reassessment-questions` and `POST <base>/schedules/adjust` in
 * reassessment mode. A server without the route or mode is reported as needing an update; failures
 * never fall back to demo questions or a local re-split. [requests] times each call.
 */
class LiveReassessmentRepository(
    private val baseUrl: String,
    client: OkHttpClient = createApiHttpClient(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val requests: RequestTimer = RequestTimer.Off,
) : ReassessmentRepository {
    private val client = client.newBuilder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()

    override suspend fun questions(certificationId: String): ReassessmentQuestionsOutcome {
        val request = Request.Builder().url(apiUrl(baseUrl, "/certifications/$certificationId/reassessment-questions")).get().build()
        return when (val outcome = client.executeApi(request, io, operation = ApiOperation.ReassessQuestions, timer = requests)) {
            is HttpOutcome.Failed -> when {
                outcome.routeNotFound -> ReassessmentQuestionsOutcome.ServerNeedsUpdate
                outcome.error == ApiError.Configuration ->
                    ReassessmentQuestionsOutcome.Failure(ApiError.UnknownFailure(status = 404, rawDiagnostic = null))
                else -> ReassessmentQuestionsOutcome.Failure(outcome.error)
            }
            is HttpOutcome.Ok -> try {
                ReassessmentQuestionsOutcome.Loaded(parseQuestions(outcome.body, certificationId))
            } catch (error: InvalidQuestionDataException) {
                ReassessmentQuestionsOutcome.Failure(ApiError.InvalidResponse(error.message))
            }
        }
    }

    override suspend fun preview(input: ReassessmentInput): ReassessmentOutcome =
        send(input, commit = false, previewed = null)

    override suspend fun commit(input: ReassessmentInput, previewed: List<ScheduleRow>): ReassessmentOutcome =
        send(input, commit = true, previewed = previewed)

    /**
     * Reports for current rows only, in the server's actual-minutes form: each progress percent is
     * converted against its own row's scheduled length. A row whose times cannot be read is not sent.
     */
    private fun studyReports(rows: List<ScheduleRow>, checkIns: Map<String, StudyCheckIn>): Map<String, ReassessmentStudyReport> =
        checkIns.mapNotNull { (id, report) ->
            val row = rows.firstOrNull { it.scheduleId == id } ?: return@mapNotNull null
            val start = WireDateTime.parseOrNull(row.startDate) ?: return@mapNotNull null
            val end = WireDateTime.parseOrNull(row.endDate) ?: return@mapNotNull null
            id to ReassessmentStudyReport(report.status.name.lowercase(Locale.ROOT),
                report.creditedMinutes(Duration.between(start, end).toMinutes()))
        }.toMap()

    private suspend fun send(input: ReassessmentInput, commit: Boolean, previewed: List<ScheduleRow>?): ReassessmentOutcome {
        if (commit && input.previewToken.isNullOrBlank()) {
            return ReassessmentOutcome.Rejected(ReassessmentFailure.PreviewExpired)
        }
        val source = input.source
        val file = source.scheduleCsvFile?.takeIf { it.isNotBlank() }
            ?: return ReassessmentOutcome.Failure(ApiError.InvalidInput("서버 계획 파일 정보가 없어요."))
        val request = ReassessmentRequest(commit = commit, scheduleCsvFile = file, schedules = source.current.schedules,
            weeklyAvailability = source.original.weeklyAvailability, availabilityOverrides = source.original.availabilityOverrides,
            preparationStart = source.original.preparationStart, examDate = source.original.examDate,
            replanFrom = WireDateTime.format(input.replanFrom), keepScheduleIds = input.keep.sorted(),
            firstNewStudyId = input.firstNewStudyId, assessmentResults = input.assessmentResults(source.original.certificationId),
            studyReports = studyReports(source.current.schedules, source.checkIns),
            previewToken = if (commit) input.previewToken else null,
            previewedSchedules = previewed)
        val body = OneShotBody(ApiJson.encodeToString(ReassessmentRequest.serializer(), request)
            .toRequestBody(LivePlanningRepository.JSON_MEDIA_TYPE))
        val http = Request.Builder().url(apiUrl(baseUrl, "/schedules/adjust")).post(body).build()
        return when (val outcome = client.executeApi(http, io, planErrors = true,
            operation = if (commit) ApiOperation.ReassessApply else ApiOperation.ReassessPreview, timer = requests)) {
            is HttpOutcome.Failed -> failure(outcome.error)
            is HttpOutcome.Ok -> {
                val parsed = runCatching { ApiJson.decodeFromString(ReassessmentResponse.serializer(), outcome.body) }.getOrNull()
                    ?: return ReassessmentOutcome.Failure(ApiError.InvalidResponse("다시 진단 응답을 읽을 수 없어요."))
                val response = StudyPlanResponse(parsed.schedules, parsed.scheduleCsv, parsed.agentSummary,
                    parsed.scheduleCsvFile, parsed.availabilitySnapshot, parsed.timeAdjustment)
                val problem = when {
                    parsed.action != if (commit) "reassessed" else "reassessment_preview" -> "unexpected reassessment action"
                    !commit && parsed.previewToken.isNullOrBlank() -> "missing signed agent preview"
                    else -> reassessmentResponseProblem(input, response) ?: "result differs from the preview".takeIf {
                        previewed != null && previewed.associateBy { it.scheduleId } != response.schedules.associateBy { it.scheduleId }
                    }
                }
                when {
                    problem != null -> ReassessmentOutcome.Failure(ApiError.InvalidResponse(problem))
                    commit -> ReassessmentOutcome.Committed(response)
                    else -> ReassessmentOutcome.Previewed(Reassessment.preview(source.original.certificationId, source.current.schedules, input.keep,
                        input.replanFrom, response.schedules).copy(previewToken = parsed.previewToken, rationale = parsed.agentSummary,
                            timeAdjustment = parsed.timeAdjustment))
                }
            }
        }
    }

    private fun failure(error: ApiError): ReassessmentOutcome {
        val message = (error as? ApiError.InvalidInput)?.message.orEmpty()
        return when {
            error == ApiError.ReassessmentPreviewExpired -> ReassessmentOutcome.Rejected(ReassessmentFailure.PreviewExpired)
            message.startsWith("NOTHING_TO_REVISE:") -> ReassessmentOutcome.Rejected(ReassessmentFailure.NothingToRevise)
            message == MISSING_STORED_CONTEXT -> ReassessmentOutcome.Rejected(ReassessmentFailure.MissingPlanContext)
            message.startsWith("NOT_ENOUGH_TIME") -> ReassessmentOutcome.Rejected(ReassessmentFailure.NotEnoughTime)
            message.startsWith("mode must be") -> ReassessmentOutcome.ServerNeedsUpdate
            else -> ReassessmentOutcome.Failure(error)
        }
    }

    /** The onboarding question checks, plus a non-blank topic and explanation for every item. */
    private fun parseQuestions(body: String, certificationId: String): List<ReassessmentQuestion> {
        val questions = QuestionAdapter.parse(body, certificationId)
        val items = runCatching { ApiJson.parseToJsonElement(body).jsonObject.getValue("questions").jsonArray }.getOrNull()
            ?: throw InvalidQuestionDataException("questions must be an array")
        return questions.zip(items) { question, item ->
            fun text(key: String): String = ((item as? JsonObject)?.get(key) as? JsonPrimitive)
                ?.takeIf { it.isString && it.content.isNotBlank() }?.content
                ?: throw InvalidQuestionDataException("$key is missing for id ${question.id}")
            ReassessmentQuestion(question, text("topic"), text("explanation"))
        }
    }

    private class OneShotBody(private val delegate: RequestBody) : RequestBody() {
        override fun contentType() = delegate.contentType()
        override fun contentLength() = delegate.contentLength()
        override fun writeTo(sink: BufferedSink) = delegate.writeTo(sink)
        override fun isOneShot() = true
    }
}

private const val MISSING_STORED_CONTEXT = "This saved plan has no stored preparation period and study times. " +
    "Create a new plan before re-planning remaining sessions."
