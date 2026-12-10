package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.data.model.AvailabilitySnapshot
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.data.model.TimeWindow
import com.swpp.licenseplanner.diagnostics.ApiOperation
import com.swpp.licenseplanner.diagnostics.RequestTimer
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.StudyAvailability
import com.swpp.licenseplanner.domain.WireDateTime
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.LocalDateTime

/** One study row to place again with how many of its minutes remain. */
data class PlanEditSource(val scheduleId: String, val minutes: Int)

/** A proposed row for a source; a new ID unless it keeps the whole source. */
data class PlanEditPlacement(
    val scheduleId: String,
    val sourceScheduleId: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val topic: String,
)

/** A future study session the proposal would leave shorter than the minimum session length. */
data class ShortenedSession(val start: String, val end: String, val minutes: Int)

/**
 * An unsaved proposal, valid only while the server plan is still at [revision]. [examDate] is the
 * wire exam time the proposal was made for; [rows] is the whole proposed plan.
 */
data class PlanEditPreview(
    val revision: String,
    val examDate: String,
    val replanFrom: LocalDateTime,
    val sources: List<PlanEditSource>,
    val placements: List<PlanEditPlacement>,
    val shortened: List<ShortenedSession>,
    val rows: List<ScheduleRow>,
    val summary: String?,
)

sealed interface PlanEditOutcome<out T> {
    data class Success<T>(val value: T) : PlanEditOutcome<T>
    data class Failure(
        val error: ApiError,
        /** False when a read-only preflight failed before any edit request; defaults conservatively. */
        val mutationAttempted: Boolean = true,
    ) : PlanEditOutcome<Nothing>
}

/** A busy time the server must keep clear: the phone calendar and other shown plans. */
data class BusyInterval(val start: LocalDateTime, val end: LocalDateTime)

/**
 * Revisioned edits of one saved plan (`remaining_preview` and `batch`). Every call first reads the
 * plan's current revision and refuses when the stored rows differ from the plan shown here, so a
 * change made elsewhere is never overwritten.
 */
interface PlanEditRepository {
    /** Places [sources] again before [examDate], or before the stored exam when it is null. */
    suspend fun previewExamChange(
        plan: SessionPlan, examDate: String?, sources: List<PlanEditSource>, replanFrom: LocalDateTime,
        busy: List<BusyInterval>,
    ): PlanEditOutcome<PlanEditPreview>

    suspend fun previewStudyTimes(plan: SessionPlan, sources: List<PlanEditSource>, replanFrom: LocalDateTime,
        busy: List<BusyInterval>, availability: StudyAvailability): PlanEditOutcome<PlanEditPreview> =
        PlanEditOutcome.Failure(ApiError.InvalidInput("공부 시간을 바꿀 수 없어요."))

    suspend fun applyStudyTimes(plan: SessionPlan, preview: PlanEditPreview?, busy: List<BusyInterval>,
        availability: StudyAvailability): PlanEditOutcome<StudyPlanResponse> =
        PlanEditOutcome.Failure(ApiError.InvalidInput("공부 시간을 바꿀 수 없어요."))

    /**
     * Adds [additions] and deletes [deletions] (current study row IDs) in one revisioned batch.
     * [confirmOutside] and [confirmOverlap] are the learner's consents for the additions.
     */
    suspend fun editSessions(
        plan: SessionPlan, additions: List<PlanEditPlacement>, deletions: List<String>, confirmOutside: Boolean,
        confirmOverlap: Boolean, busy: List<BusyInterval>,
    ): PlanEditOutcome<StudyPlanResponse>

    /**
     * Saves [preview]'s placements with the new [examDate] (null keeps it); a null preview changes only the date.
     * [keepAfterExam] are the untouched study rows that stay after the new exam; they are sent only with an exam date.
     */
    suspend fun applyExamChange(
        plan: SessionPlan, examDate: String?, preview: PlanEditPreview?, keepAfterExam: List<String>, busy: List<BusyInterval>,
    ): PlanEditOutcome<StudyPlanResponse>

    /**
     * Moves study row [scheduleId] to [start] in one revisioned batch with one `moves` entry, keeping its
     * duration and topic. [confirmOutside] and [confirmExternal] are the learner's consents for the row;
     * [confirmShortened] are future sessions the move leaves shorter than the minimum, accepted by the learner.
     */
    suspend fun moveSession(
        plan: SessionPlan, scheduleId: String, start: LocalDateTime, confirmOutside: Boolean, confirmExternal: Boolean,
        confirmShortened: List<ShortenedSession> = emptyList(),
    ): PlanEditOutcome<StudyPlanResponse> = PlanEditOutcome.Failure(ApiError.InvalidInput("이 계획에서는 일정을 옮길 수 없어요."))

    suspend fun moveSessions(plan: SessionPlan, moves: List<com.swpp.licenseplanner.domain.CalendarTimeEdit>,
                             confirmOutside: Boolean, confirmExternal: Boolean, busy: List<BusyInterval> = emptyList()): PlanEditOutcome<StudyPlanResponse> =
        PlanEditOutcome.Failure(ApiError.InvalidInput("여러 일정 이동을 지원하지 않는 저장소예요."))
}

/** Demo plans have no server copy to edit. */
object UnavailablePlanEdit : PlanEditRepository {
    private val unsupported = PlanEditOutcome.Failure(ApiError.InvalidInput("데모 계획에서는 시험일을 바꿀 수 없어요."))
    override suspend fun previewExamChange(
        plan: SessionPlan, examDate: String?, sources: List<PlanEditSource>, replanFrom: LocalDateTime, busy: List<BusyInterval>,
    ) = unsupported

    override suspend fun applyExamChange(
        plan: SessionPlan, examDate: String?, preview: PlanEditPreview?, keepAfterExam: List<String>, busy: List<BusyInterval>,
    ) = unsupported

    override suspend fun editSessions(
        plan: SessionPlan, additions: List<PlanEditPlacement>, deletions: List<String>, confirmOutside: Boolean,
        confirmOverlap: Boolean, busy: List<BusyInterval>,
    ) = PlanEditOutcome.Failure(ApiError.InvalidInput("데모 계획에서는 일정을 추가하거나 삭제할 수 없어요."))
}

@Serializable
private data class AdditionWire(
    @SerialName("schedule_id") val scheduleId: String,
    @SerialName("start_date") val startDate: String,
    @SerialName("end_date") val endDate: String,
    val topic: String,
    @SerialName("confirm_outside_availability") val confirmOutsideAvailability: Boolean? = null,
    @SerialName("confirm_external_overlap") val confirmExternalOverlap: Boolean? = null,
)

@Serializable
private data class MoveWire(
    @SerialName("schedule_id") val scheduleId: String,
    @SerialName("new_start_date") val newStartDate: String,
    @SerialName("confirm_outside_availability") val confirmOutsideAvailability: Boolean? = null,
    @SerialName("confirm_external_overlap") val confirmExternalOverlap: Boolean? = null,
)

@Serializable
private data class RevisionedPlanList(val plans: List<RevisionedPlan>)

@Serializable
private data class RevisionedPlan(
    @SerialName("schedule_csv_file") val scheduleCsvFile: String,
    val schedules: List<ScheduleRow>,
    val revision: String? = null,
    @SerialName("exam_date") val examDate: String? = null,
    @SerialName("availability_snapshot") val availabilitySnapshot: AvailabilitySnapshot? = null,
)

@Serializable
private data class SourceWire(
    @SerialName("schedule_id") val scheduleId: String,
    @SerialName("remaining_minutes") val remainingMinutes: Int,
)

@Serializable
private data class BusyWire(@SerialName("start_date") val startDate: String, @SerialName("end_date") val endDate: String)

@Serializable
private data class PreviewRequest(
    val mode: String = "remaining_preview",
    @SerialName("schedule_csv_file") val scheduleCsvFile: String,
    @SerialName("base_revision") val baseRevision: String,
    val sources: List<SourceWire>,
    @SerialName("replan_from") val replanFrom: String,
    @SerialName("first_new_study_id") val firstNewStudyId: String,
    @SerialName("exam_date") val examDate: String? = null,
    @SerialName("busy_intervals") val busyIntervals: List<BusyWire>,
    @SerialName("weekly_availability") val weeklyAvailability: Map<String, List<TimeWindow>>? = null,
    @SerialName("availability_overrides") val availabilityOverrides: Map<String, Map<String, List<TimeWindow>>>? = null,
)

@Serializable
private data class PlacementWire(
    @SerialName("schedule_id") val scheduleId: String,
    @SerialName("source_schedule_id") val sourceScheduleId: String,
    @SerialName("start_date") val startDate: String,
    @SerialName("end_date") val endDate: String,
    val topic: String? = null,
)

@Serializable
private data class ShortenedWire(
    @SerialName("start_date") val startDate: String,
    @SerialName("end_date") val endDate: String,
    @SerialName("duration_minutes") val durationMinutes: Int,
)

@Serializable
private data class EditResponse(
    val schedules: List<ScheduleRow>,
    @SerialName("schedule_csv") val scheduleCsv: String = "",
    @SerialName("schedule_csv_file") val scheduleCsvFile: String,
    val revision: String,
    @SerialName("exam_date") val examDate: String,
    @SerialName("availability_snapshot") val availabilitySnapshot: AvailabilitySnapshot? = null,
    val action: String,
    @SerialName("agent_summary") val agentSummary: String? = null,
    val placements: List<PlacementWire> = emptyList(),
    @SerialName("shortened_sessions") val shortenedSessions: List<ShortenedWire> = emptyList(),
    @SerialName("allocation_explanation") val allocationExplanation: com.swpp.licenseplanner.data.model.AllocationExplanation? = null,
)

@Serializable
private data class RemainingWire(
    @SerialName("replan_from") val replanFrom: String,
    val sources: List<SourceWire>,
    val placements: List<PlacementWire>,
)

@Serializable
private data class BatchRequest(
    val mode: String = "batch",
    @SerialName("schedule_csv_file") val scheduleCsvFile: String,
    @SerialName("base_revision") val baseRevision: String,
    @SerialName("exam_date") val examDate: String? = null,
    val remaining: RemainingWire? = null,
    val moves: List<MoveWire>? = null,
    val additions: List<AdditionWire>? = null,
    val deletions: List<String>? = null,
    @SerialName("busy_intervals") val busyIntervals: List<BusyWire>,
    @SerialName("confirm_shortened_sessions") val confirmShortenedSessions: List<ShortenedWire>? = null,
    @SerialName("keep_after_exam_ids") val keepAfterExamIds: List<String>? = null,
    @SerialName("weekly_availability") val weeklyAvailability: Map<String, List<TimeWindow>>? = null,
    @SerialName("availability_overrides") val availabilityOverrides: Map<String, Map<String, List<TimeWindow>>>? = null,
)

class LivePlanEditRepository(
    private val baseUrl: String,
    client: OkHttpClient = createApiHttpClient(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val requests: RequestTimer = RequestTimer.Off,
) : PlanEditRepository {
    private val client = client.newBuilder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()

    override suspend fun previewExamChange(
        plan: SessionPlan, examDate: String?, sources: List<PlanEditSource>, replanFrom: LocalDateTime, busy: List<BusyInterval>,
    ): PlanEditOutcome<PlanEditPreview> = preview(plan, examDate, sources, replanFrom, busy, null)

    override suspend fun previewStudyTimes(plan: SessionPlan, sources: List<PlanEditSource>, replanFrom: LocalDateTime,
        busy: List<BusyInterval>, availability: StudyAvailability) = preview(plan, null, sources, replanFrom, busy, availability)

    private suspend fun preview(plan: SessionPlan, examDate: String?, sources: List<PlanEditSource>, replanFrom: LocalDateTime,
        busy: List<BusyInterval>, availability: StudyAvailability?): PlanEditOutcome<PlanEditPreview> {
        val file = plan.scheduleCsvFile ?: return missingIdentity
        val revision = when (val read = revision(plan, file, availability != null)) {
            is PlanEditOutcome.Failure -> return read
            is PlanEditOutcome.Success -> read.value
        }
        val highest = highestReservedStudyId(plan)
        val request = PreviewRequest(scheduleCsvFile = file, baseRevision = revision,
            sources = sources.map { SourceWire(it.scheduleId, it.minutes) }, replanFrom = WireDateTime.format(replanFrom),
            firstNewStudyId = "study-${highest + 1}", examDate = examDate, busyIntervals = busy.map(::wire),
            weeklyAvailability = availability?.let { AvailabilityWire.week(it.base) },
            availabilityOverrides = availability?.let { AvailabilityWire.overrides(it.overrides) })
        val body = ApiJson.encodeToString(PreviewRequest.serializer(), request)
        val response = when (val sent = post(body, ApiOperation.PlanEditPreview)) {
            is PlanEditOutcome.Failure -> return sent
            is PlanEditOutcome.Success -> sent.value
        }
        val expectedExam = examDate ?: plan.original.examDate
        responseProblem(response, file, expectedExam, "remaining_preview")?.let { return invalid(it) }
        val placements = response.placements.map { item ->
            val start = WireDateTime.parseOrNull(item.startDate) ?: return invalid("placement start")
            val end = WireDateTime.parseOrNull(item.endDate) ?: return invalid("placement end")
            PlanEditPlacement(item.scheduleId, item.sourceScheduleId, start, end, item.topic.orEmpty())
        }
        if (placements.map { it.sourceScheduleId }.toSet() != sources.map { it.scheduleId }.toSet()) return invalid("placement sources")
        return PlanEditOutcome.Success(PlanEditPreview(revision, expectedExam, replanFrom, sources, placements,
            response.shortenedSessions.map { ShortenedSession(it.startDate, it.endDate, it.durationMinutes) },
            response.schedules, com.swpp.licenseplanner.data.model.allocationComment(response.agentSummary,
                response.allocationExplanation, response.schedules, plan.current.schedules)))
    }

    override suspend fun applyExamChange(
        plan: SessionPlan, examDate: String?, preview: PlanEditPreview?, keepAfterExam: List<String>, busy: List<BusyInterval>,
    ): PlanEditOutcome<StudyPlanResponse> = apply(plan, examDate, preview, keepAfterExam, busy, null)

    override suspend fun applyStudyTimes(plan: SessionPlan, preview: PlanEditPreview?, busy: List<BusyInterval>,
        availability: StudyAvailability) = apply(plan, null, preview, emptyList(), busy, availability)

    private suspend fun apply(plan: SessionPlan, examDate: String?, preview: PlanEditPreview?, keepAfterExam: List<String>,
        busy: List<BusyInterval>, availability: StudyAvailability?): PlanEditOutcome<StudyPlanResponse> {
        val file = plan.scheduleCsvFile ?: return missingIdentity
        val revision = preview?.revision ?: when (val read = revision(plan, file, availability != null)) {
            is PlanEditOutcome.Failure -> return read
            is PlanEditOutcome.Success -> read.value
        }
        val remaining = preview?.takeIf { it.placements.isNotEmpty() }?.let { proposal ->
            RemainingWire(WireDateTime.format(proposal.replanFrom), proposal.sources.map { SourceWire(it.scheduleId, it.minutes) },
                proposal.placements.map {
                    PlacementWire(it.scheduleId, it.sourceScheduleId, WireDateTime.format(it.start), WireDateTime.format(it.end))
                })
        }
        val request = BatchRequest(scheduleCsvFile = file, baseRevision = revision, examDate = examDate, remaining = remaining,
            busyIntervals = busy.map(::wire),
            confirmShortenedSessions = preview?.shortened?.takeIf { it.isNotEmpty() }
                ?.map { ShortenedWire(it.start, it.end, it.minutes) },
            keepAfterExamIds = keepAfterExam.takeIf { examDate != null && it.isNotEmpty() },
            weeklyAvailability = availability?.let { AvailabilityWire.week(it.base) },
            availabilityOverrides = availability?.let { AvailabilityWire.overrides(it.overrides) })
        val body = ApiJson.encodeToString(BatchRequest.serializer(), request)
        val response = when (val sent = post(body, ApiOperation.PlanEditApply)) {
            is PlanEditOutcome.Failure -> return sent
            is PlanEditOutcome.Success -> sent.value
        }
        responseProblem(response, file, examDate ?: plan.original.examDate, "edited_schedule")?.let { return invalid(it) }
        if (availability != null && response.availabilitySnapshot?.let { AvailabilityWire.context(it) } != availability) return invalid("windows changed")
        if (preview != null && response.schedules.toSet() != preview.rows.toSet()) return invalid("saved rows differ from the preview")
        return PlanEditOutcome.Success(StudyPlanResponse(response.schedules, response.scheduleCsv, response.agentSummary,
            response.scheduleCsvFile, response.availabilitySnapshot,
            allocationExplanation = response.allocationExplanation?.takeIf { it.validFor(response.schedules, plan.current.schedules) }))
    }

    override suspend fun editSessions(
        plan: SessionPlan, additions: List<PlanEditPlacement>, deletions: List<String>, confirmOutside: Boolean,
        confirmOverlap: Boolean, busy: List<BusyInterval>,
    ): PlanEditOutcome<StudyPlanResponse> {
        val file = plan.scheduleCsvFile ?: return missingIdentity
        val revision = when (val read = revision(plan, file)) {
            is PlanEditOutcome.Failure -> return read
            is PlanEditOutcome.Success -> read.value
        }
        val request = BatchRequest(scheduleCsvFile = file, baseRevision = revision,
            additions = additions.map {
                AdditionWire(it.scheduleId, WireDateTime.format(it.start), WireDateTime.format(it.end), it.topic,
                    confirmOutside.takeIf { c -> c }, confirmOverlap.takeIf { c -> c })
            }.takeIf { it.isNotEmpty() },
            deletions = deletions.takeIf { it.isNotEmpty() }, busyIntervals = busy.map(::wire))
        val response = when (val sent = post(ApiJson.encodeToString(BatchRequest.serializer(), request), ApiOperation.PlanEditApply)) {
            is PlanEditOutcome.Failure -> return sent
            is PlanEditOutcome.Success -> sent.value
        }
        responseProblem(response, file, plan.original.examDate, "edited_schedule")?.let { return invalid(it) }
        val expected = plan.current.schedules.map { it.scheduleId }.toSet() - deletions.toSet() + additions.map { it.scheduleId }
        if (response.schedules.map { it.scheduleId }.toSet() != expected) return invalid("saved rows differ from the edit")
        return PlanEditOutcome.Success(StudyPlanResponse(response.schedules, response.scheduleCsv, response.agentSummary,
            response.scheduleCsvFile, response.availabilitySnapshot,
            allocationExplanation = response.allocationExplanation?.takeIf { it.validFor(response.schedules, plan.current.schedules) }))
    }

    override suspend fun moveSession(
        plan: SessionPlan, scheduleId: String, start: LocalDateTime, confirmOutside: Boolean, confirmExternal: Boolean,
        confirmShortened: List<ShortenedSession>,
    ): PlanEditOutcome<StudyPlanResponse> {
        val file = plan.scheduleCsvFile ?: return missingIdentity
        val revision = when (val read = revision(plan, file)) {
            is PlanEditOutcome.Failure -> return read
            is PlanEditOutcome.Success -> read.value
        }
        val request = BatchRequest(scheduleCsvFile = file, baseRevision = revision,
            moves = listOf(MoveWire(scheduleId, WireDateTime.format(start), confirmOutside.takeIf { it },
                confirmExternal.takeIf { it })),
            busyIntervals = emptyList(),
            confirmShortenedSessions = confirmShortened.takeIf { it.isNotEmpty() }?.map { ShortenedWire(it.start, it.end, it.minutes) })
        val response = when (val sent = post(ApiJson.encodeToString(BatchRequest.serializer(), request), ApiOperation.PlanEditApply)) {
            is PlanEditOutcome.Failure -> return sent
            is PlanEditOutcome.Success -> sent.value
        }
        responseProblem(response, file, plan.original.examDate, "edited_schedule")?.let { return invalid(it) }
        moveProblem(plan, scheduleId, start, response.schedules)?.let { return invalid(it) }
        return PlanEditOutcome.Success(StudyPlanResponse(response.schedules, response.scheduleCsv, response.agentSummary,
            response.scheduleCsvFile, response.availabilitySnapshot,
            allocationExplanation = response.allocationExplanation?.takeIf { it.validFor(response.schedules, plan.current.schedules) }))
    }

    override suspend fun moveSessions(plan: SessionPlan, moves: List<com.swpp.licenseplanner.domain.CalendarTimeEdit>,
                                      confirmOutside: Boolean, confirmExternal: Boolean, busy: List<BusyInterval>): PlanEditOutcome<StudyPlanResponse> {
        if (moves.isEmpty() || moves.any { it.ordinal != plan.ordinal || !plan.isStudy(it.scheduleId) } ||
            moves.map { it.scheduleId }.distinct().size != moves.size) return invalid("invalid batch moves").copy(mutationAttempted = false)
        val file = plan.scheduleCsvFile ?: return missingIdentity.copy(mutationAttempted = false)
        val revision = when (val read = revision(plan, file)) {
            is PlanEditOutcome.Failure -> return read.copy(mutationAttempted = false)
            is PlanEditOutcome.Success -> read.value
        }
        val request = BatchRequest(scheduleCsvFile = file, baseRevision = revision,
            moves = moves.map { MoveWire(it.scheduleId, WireDateTime.format(it.start), confirmOutside.takeIf { it },
                confirmExternal.takeIf { it }) }, busyIntervals = busy.map(::wire))
        val response = when (val sent = post(ApiJson.encodeToString(BatchRequest.serializer(), request), ApiOperation.PlanEditApply)) {
            is PlanEditOutcome.Failure -> return sent
            is PlanEditOutcome.Success -> sent.value
        }
        responseProblem(response, file, plan.original.examDate, "edited_schedule")?.let { return invalid(it) }
        val expected = com.swpp.licenseplanner.domain.plansAfterTimeEdits(listOf(plan), moves).single().current.schedules
        if (response.schedules.associateBy { it.scheduleId } != expected.associateBy { it.scheduleId }) return invalid("saved rows differ from batch moves")
        return PlanEditOutcome.Success(StudyPlanResponse(response.schedules, response.scheduleCsv, response.agentSummary,
            response.scheduleCsvFile, response.availabilitySnapshot,
            allocationExplanation = response.allocationExplanation?.takeIf { it.validFor(response.schedules, plan.current.schedules) }))
    }

    /** A move succeeds only as the reviewed action: the target at the chosen start with its duration and topic, every other row unchanged. */
    private fun moveProblem(plan: SessionPlan, scheduleId: String, start: LocalDateTime, returned: List<ScheduleRow>): String? {
        val sent = plan.current.schedules.associateBy { it.scheduleId }
        val back = returned.associateBy { it.scheduleId }
        if (sent.keys != back.keys) return "move changed the set of rows"
        if (sent.any { (id, row) -> id != scheduleId && back[id] != row }) return "move changed another row"
        val before = sent[scheduleId] ?: return "moved row is missing"
        val after = back.getValue(scheduleId)
        val oldStart = WireDateTime.parseOrNull(before.startDate)
        val oldEnd = WireDateTime.parseOrNull(before.endDate)
        val expectedEnd = if (oldStart != null && oldEnd != null) start.plus(java.time.Duration.between(oldStart, oldEnd)) else null
        if (after.topic != before.topic || after.startDate != WireDateTime.format(start) ||
            expectedEnd == null || after.endDate != WireDateTime.format(expectedEnd)
        ) return "move does not match the chosen time"
        return null
    }

    /** The server's revision of [plan], refused when its stored rows are not the rows shown here. */
    private suspend fun revision(plan: SessionPlan, file: String, checkContext: Boolean = false): PlanEditOutcome<String> {
        val url = apiUrl(baseUrl, "/study-plans").toHttpUrl().newBuilder().addQueryParameter("schedule_csv_file", file).build()
        val http = Request.Builder().url(url).get().build()
        val body = when (val outcome = client.executeApi(http, io, operation = ApiOperation.PlanReload, timer = requests)) {
            is HttpOutcome.Failed -> return PlanEditOutcome.Failure(outcome.error)
            is HttpOutcome.Ok -> outcome.body
        }
        val list = runCatching { ApiJson.decodeFromString(RevisionedPlanList.serializer(), body) }.getOrNull()
            ?: return invalid("plan list")
        val stored = list.plans.singleOrNull { it.scheduleCsvFile == file } ?: return PlanEditOutcome.Failure(ApiError.PlanNotFound)
        if (stored.schedules.toSet() != plan.current.schedules.toSet()) return PlanEditOutcome.Failure(ApiError.PlanConflict)
        if (checkContext && (stored.examDate == null || WireDateTime.parseOrNull(stored.examDate) == null ||
                WireDateTime.parseOrNull(stored.examDate) != WireDateTime.parseOrNull(plan.original.examDate) ||
                stored.availabilitySnapshot?.let { AvailabilityWire.context(it) } != AvailabilityWire.context(plan.original) ||
                AvailabilityWire.context(plan.original) == null)) return PlanEditOutcome.Failure(ApiError.PlanConflict)
        val revision = stored.revision ?: return PlanEditOutcome.Failure(ApiError.InvalidInput(
            "이 계획은 저장된 준비 기간 정보가 없어 시험일을 바꿀 수 없어요. 새 계획을 만들어 주세요."))
        return PlanEditOutcome.Success(revision)
    }

    private suspend fun post(json: String, operation: ApiOperation): PlanEditOutcome<EditResponse> {
        val http = Request.Builder().url(apiUrl(baseUrl, "/schedules/adjust"))
            .post(OneShotBody(json.toRequestBody(LivePlanningRepository.JSON_MEDIA_TYPE))).build()
        return when (val outcome = client.executeApi(http, io, planErrors = true, operation = operation, timer = requests)) {
            is HttpOutcome.Failed -> PlanEditOutcome.Failure(outcome.error)
            is HttpOutcome.Ok -> runCatching { ApiJson.decodeFromString(EditResponse.serializer(), outcome.body) }.getOrNull()
                ?.let { PlanEditOutcome.Success(it) } ?: invalid("edit response")
        }
    }

    private fun responseProblem(response: EditResponse, file: String, examDate: String, action: String): String? {
        if (response.action != action) return "unexpected action ${response.action}"
        if (response.scheduleCsvFile != file) return "plan identity changed"
        if (WireDateTime.parseOrNull(response.examDate) != WireDateTime.parseOrNull(examDate)) return "exam date changed"
        return scheduleRowProblem(response.schedules)
    }

    private fun wire(busy: BusyInterval) = BusyWire(WireDateTime.format(busy.start), WireDateTime.format(busy.end))

    private fun invalid(detail: String) = PlanEditOutcome.Failure(ApiError.InvalidResponse(detail))

    private val missingIdentity = PlanEditOutcome.Failure(ApiError.InvalidInput("이 계획에는 서버 계획 파일 정보가 없어 바꿀 수 없어요."))
}

/** The highest study number in use; reports, conflicts, follow-up links and carried work reserve the IDs of rows no longer shown. */
fun highestReservedStudyId(plan: SessionPlan): Int = plan.highestReservedStudyNumber().coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
