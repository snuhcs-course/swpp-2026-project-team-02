package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.data.model.QuestionBankResponse
import com.swpp.licenseplanner.data.model.QuestionDto
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.domain.CarriedWork
import com.swpp.licenseplanner.domain.Certifications
import com.swpp.licenseplanner.domain.CreationDraft
import com.swpp.licenseplanner.domain.CreationStep
import com.swpp.licenseplanner.domain.CurrentLevel
import com.swpp.licenseplanner.domain.DayAvailability
import com.swpp.licenseplanner.domain.FollowUpLink
import com.swpp.licenseplanner.domain.FollowUpPending
import com.swpp.licenseplanner.domain.PlanFormState
import com.swpp.licenseplanner.domain.PlanRecovery
import com.swpp.licenseplanner.domain.Question
import com.swpp.licenseplanner.domain.ReassessmentRecord
import com.swpp.licenseplanner.domain.ReassessmentRecordAnswer
import com.swpp.licenseplanner.domain.ReassessmentResult
import com.swpp.licenseplanner.domain.ReassessmentTopicScore
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.StudyCheckIn
import com.swpp.licenseplanner.domain.StudyCheckInStatus
import com.swpp.licenseplanner.domain.UNKNOWN_KEY
import com.swpp.licenseplanner.domain.Weekday
import com.swpp.licenseplanner.domain.WindowSpec
import com.swpp.licenseplanner.domain.WireDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.security.MessageDigest
import java.time.LocalDate
import kotlin.math.roundToInt
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle

/**
 * The generated-plan collection as saved on the device, oldest first.
 * [inFlightAdjustmentOrdinal] names the plan whose live adjustment may have been sent without a
 * recorded result; restoring it requires a reload of that plan. [creationDraft] is the one
 * explicitly saved unfinished creation of this storage scope, kept in the same file so a generated
 * plan and the removal of its draft are committed together.
 */
data class PlanSnapshot(
    val plans: List<SessionPlan>,
    val inFlightAdjustmentOrdinal: Int? = null,
    val creationDraft: CreationDraft? = null,
    val nextOrdinal: Int = (plans.maxOfOrNull { it.ordinal } ?: 0) + 1,
    /** In-memory save instruction; deliberately excluded from the versioned plan JSON. */
    val newSessionReminder: com.swpp.licenseplanner.domain.NewSessionReminder? = null,
) {
    companion object {
        val EMPTY = PlanSnapshot(emptyList())
    }
}

/**
 * Which collection a build reads: the demo flavor, or the live flavor for one public API base URL.
 * Another backend URL gets its own collection; switching back restores the earlier one.
 */
object PlanStorageScope {
    const val DEMO = "demo"

    fun of(demo: Boolean, apiBaseUrl: String): String = if (demo) DEMO else "live " + apiBaseUrl.trimEnd('/') + "/"

    /**
     * The earlier scope of the same backend, read while [scope] has no file yet. The public API moved
     * from the HTTP sslip.io host to HTTPS on 2026-11-30; plans saved under the old URL stay visible.
     */
    fun predecessor(scope: String): String? = PREDECESSORS[scope]

    private val PREDECESSORS = mapOf(
        "live https://team2.swpp-2026-b.snu.ac.kr/api/v1/" to "live http://swpp26t02.147-46-242-174.sslip.io/api/v1/",
    )

    /** A file name derived from [scope], so no URL appears in the path. */
    fun fileName(scope: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(scope.encodeToByteArray())
        return "plans-" + digest.joinToString("") { "%02x".format(it) } + ".json"
    }
}

/**
 * JSON form of a [PlanSnapshot]. Version 8 adds, to each entry, the minutes that removed study rows
 * had credited (`carried_work`), the unfinished minutes that follow-up rows took over from their
 * source rows (`follow_ups`, with an optional `pending` of `add` or `delete` while the outcome of
 * the edit is unknown) and the confirmed reassessments (`reassessments`, oldest first); versions 1
 * to 7 hold none of them, load with empty values and are not rewritten until the next save, and a
 * file of an earlier version that carries them is invalid.
 * Version 7 stores each study report as a status and a percent;
 * a partly report that an older version saved as actual minutes for a row that is no longer shown
 * is kept as its minutes, and becomes a percent report when its row is shown again. Versions 3 to 6
 * hold minutes reports, which load as percent reports (done 100, missed 0, partly by the row's
 * scheduled duration) without rewriting the file.
 * Version 6 stores the next plan number across deletions.
 * Version 5 introduced timing-only kept conflict digests.
 * Version 4 added an optional `creation_draft`
 * next to the entries; each entry carries its study reports (`check_ins`), and creation requests
 * may carry `start` + `duration_minutes` windows and week replacements. Versions 3 (no draft),
 * 2 (also no reports) and 1 (also only same-day `start` + `end` windows, no replacements) are still
 * read, without a draft and without rewriting the file; each creation request is kept exactly as it
 * was accepted. Decoding checks the version, the scope, every entry and the draft; anything it
 * cannot trust is a failure, never an empty or repaired collection. A report whose study row is no
 * longer shown is kept as saved. A draft is checked only for shapes the input screens can hold, not
 * for readiness to generate.
 */
internal object PlanSnapshotCodec {
    const val PROGRESS_VERSION = 8
    const val VERSION = PROGRESS_VERSION
    const val PERCENT_VERSION = 7
    const val NEXT_ORDINAL_VERSION = 6
    const val KEPT_CONFLICTS_VERSION = 5
    const val DRAFT_VERSION = 4
    const val CHECK_IN_VERSION = 3
    const val NO_CHECK_IN_VERSION = 2
    const val LEGACY_VERSION = 1
    private val SUPPORTED_VERSIONS = setOf(LEGACY_VERSION, NO_CHECK_IN_VERSION, CHECK_IN_VERSION, DRAFT_VERSION,
        KEPT_CONFLICTS_VERSION, NEXT_ORDINAL_VERSION, PERCENT_VERSION, PROGRESS_VERSION)

    // Unlike the API JSON, unknown keys are rejected: this file is only ever written by this codec.
    private val json = Json {
        encodeDefaults = true
        explicitNulls = false
    }


    fun encode(snapshot: PlanSnapshot, scope: String): String = json.encodeToString(
        Envelope.serializer(),
        Envelope(
            version = VERSION,
            scope = scope,
            entries = snapshot.plans.map { plan ->
                Entry(
                    ordinal = plan.ordinal,
                    original = plan.original,
                    isDemo = plan.isDemo,
                    current = plan.current,
                    scheduleCsvFile = plan.scheduleCsvFile,
                    recovery = StoredRecovery.of(plan.recovery),
                    recoveryScheduleId = plan.recoveryScheduleId,
                    checkIns = plan.legacyReportMinutes.mapValues { (_, minutes) -> StoredCheckIn.legacy(minutes) } +
                        plan.checkIns.mapValues { (_, checkIn) -> StoredCheckIn.of(checkIn) },
                    keptConflicts = plan.keptConflicts.mapValues { (_, digests) -> digests.sorted() },
                    name = plan.name,
                    followUps = plan.followUps.mapValues { (_, link) -> StoredFollowUp.of(link) },
                    carriedWork = plan.carriedWork.mapValues { (_, carried) -> StoredCarried(carried.topic, carried.minutes) },
                    reassessments = plan.reassessments.map { StoredReassessment.of(it) },
                    uncertainContextEdit = plan.uncertainContextEdit,
                    originalScoringMode = plan.originalScoringMode,
                )
            },
            inFlightAdjustmentOrdinal = snapshot.inFlightAdjustmentOrdinal,
            creationDraft = snapshot.creationDraft?.let { StoredDraft.of(it) },
            nextOrdinal = snapshot.nextOrdinal,
        ),
    )

    /**
     * The restored collection with any unresolved adjustment turned into a reload requirement on
     * its plan, so the result carries no in-flight marker. A retained failed session that is no
     * longer a study row of its plan is dropped; the plan's recovery state stays.
     */
    fun decode(text: String, scope: String): PlanStoreLoad {
        val envelope = try {
            val root = json.parseToJsonElement(text).jsonObject
            val version = root["version"]?.jsonPrimitive?.intOrNull ?: return PlanStoreLoad.Failed(PlanLoadFailure.Malformed)
            if (version !in SUPPORTED_VERSIONS) return PlanStoreLoad.Failed(PlanLoadFailure.Unsupported)
            json.decodeFromJsonElement(Envelope.serializer(), root)
        } catch (_: IllegalArgumentException) {
            // SerializationException is an IllegalArgumentException; so is a non-object root.
            return PlanStoreLoad.Failed(PlanLoadFailure.Malformed)
        }
        if (envelope.scope != scope || !envelope.isValid()) return PlanStoreLoad.Failed(PlanLoadFailure.Invalid)
        val draft = when {
            envelope.creationDraft == null -> null
            envelope.version < DRAFT_VERSION -> return PlanStoreLoad.Failed(PlanLoadFailure.Invalid)
            else -> envelope.creationDraft.domainOrNull() ?: return PlanStoreLoad.Failed(PlanLoadFailure.Invalid)
        }
        val plans = envelope.entries.map { entry ->
            val recovery = if (entry.ordinal == envelope.inFlightAdjustmentOrdinal) PlanRecovery.ReloadRequired else entry.recovery.domain
            val stored = entry.checkIns.orEmpty()
            val plan = SessionPlan(entry.ordinal, entry.original, entry.isDemo, entry.current, entry.scheduleCsvFile, recovery,
                checkIns = stored.mapNotNull { (id, report) -> report.report?.let { id to it } }.toMap(),
                keptConflicts = entry.keptConflicts.orEmpty().mapValues { it.value.toSet() },
                legacyReportMinutes = stored.mapNotNull { (id, report) -> report.minutesOnly?.let { id to it } }.toMap(),
                name = entry.name?.trim()?.takeIf { it.isNotEmpty() && it.length <= SessionPlan.MAX_NAME_LENGTH },
                carriedWork = entry.carriedWork.orEmpty().mapValues { (_, carried) -> CarriedWork(carried.topic, carried.minutes) },
                followUps = entry.followUps.orEmpty().mapValues { (_, link) -> link.domain },
                reassessments = entry.reassessments.orEmpty().map { it.domain },
                uncertainContextEdit = entry.uncertainContextEdit,
                originalScoringMode = entry.originalScoringMode,
            ).withRestoredLegacyReports()
            plan.copy(recoveryScheduleId = entry.recoveryScheduleId?.takeIf { recovery == PlanRecovery.ReloadRequired && plan.isStudy(it) })
        }
        val nextOrdinal = envelope.nextOrdinal ?: ((plans.maxOfOrNull { it.ordinal } ?: 0) + 1)
        return PlanStoreLoad.Loaded(PlanSnapshot(plans, creationDraft = draft, nextOrdinal = nextOrdinal))
    }

    private fun Envelope.isValid(): Boolean {
        val ordinals = entries.map { it.ordinal }
        if (ordinals.any { it <= 0 } || ordinals.toSet().size != ordinals.size) return false
        if (nextOrdinal != null && (version < NEXT_ORDINAL_VERSION || nextOrdinal <= (ordinals.maxOrNull() ?: 0))) return false
        val demo = scope == PlanStorageScope.DEMO
        if (entries.any { it.isDemo != demo || !it.isValid(version) }) return false
        val unresolved = inFlightAdjustmentOrdinal ?: return true
        val entry = entries.firstOrNull { it.ordinal == unresolved } ?: return false
        return !entry.isDemo && entry.scheduleCsvFile != null
    }

    private fun Entry.isValid(version: Int): Boolean {
        if (originalScoringMode !in setOf("fixed", "adaptive")) return false
        val identityOk = if (isDemo) {
            scheduleCsvFile == null && recovery == StoredRecovery.Ready
        } else {
            scheduleCsvFile?.isNotBlank() ?: (recovery == StoredRecovery.Ready)
        }
        val legacyShapeOk = version != LEGACY_VERSION || (
            original.availabilityOverrides.isEmpty() && current.availabilitySnapshot == null &&
                original.weeklyAvailability.values.flatten().all { it.durationMinutes == null && it.end != null }
            )
        val checkInsOk = if (version in setOf(LEGACY_VERSION, NO_CHECK_IN_VERSION)) {
            checkIns == null
        } else {
            checkIns != null && checkIns.all { (id, stored) ->
                SessionPlan.isStudyId(id) && stored.isValid(version, rowShown = current.schedules.any { it.scheduleId == id })
            }
        }
        val keepsOk = if (version >= KEPT_CONFLICTS_VERSION) {
            keptConflicts != null && keptConflicts.all { (id, digests) ->
                SessionPlan.isStudyId(id) && digests.isNotEmpty() && digests.distinct().size == digests.size &&
                    digests.all { it.matches(Regex("[0-9a-f]{64}")) }
            }
        } else keptConflicts == null
        val progressOk = if (version >= PROGRESS_VERSION) {
            followUps != null && carriedWork != null && reassessments != null &&
                followUps.all { (id, link) -> SessionPlan.isStudyId(id) && link.isValid(id) } &&
                carriedWork.all { (id, carried) -> SessionPlan.isStudyId(id) && carried.minutes > 0 } &&
                reassessments.all { it.isValid() }
        } else followUps == null && carriedWork == null && reassessments == null
        return identityOk && legacyShapeOk && checkInsOk && keepsOk && progressOk && scheduleRowProblem(current.schedules) == null && original.isValid()
    }

    /** Dates and the complete availability context of an accepted creation request, which later adjustments resend. */
    private fun StudyPlanRequest.isValid(): Boolean {
        val start = WireDateTime.parseOrNull(preparationStart) ?: return false
        val exam = WireDateTime.parseOrNull(examDate) ?: return false
        if (!exam.isAfter(start)) return false
        val context = AvailabilityWire.context(this) ?: return false
        return context.hasWindows()
    }

    @Serializable
    private data class Envelope(
        val version: Int,
        val scope: String,
        val entries: List<Entry>,
        @SerialName("in_flight_adjustment_ordinal") val inFlightAdjustmentOrdinal: Int? = null,
        /** Only from version 4 on. */
        @SerialName("creation_draft") val creationDraft: StoredDraft? = null,
        @SerialName("next_plan_ordinal") val nextOrdinal: Int? = null,
    )

    @Serializable
    private data class Entry(
        val ordinal: Int,
        val original: StudyPlanRequest,
        @SerialName("is_demo") val isDemo: Boolean,
        val current: StudyPlanResponse,
        @SerialName("schedule_csv_file") val scheduleCsvFile: String? = null,
        val recovery: StoredRecovery,
        @SerialName("recovery_schedule_id") val recoveryScheduleId: String? = null,
        /** Required from version 3 on and absent before it. */
        @SerialName("check_ins") val checkIns: Map<String, StoredCheckIn>? = null,
        @SerialName("kept_conflicts") val keptConflicts: Map<String, List<String>>? = null,
        /** The learner's own name for the plan; kept only on this device. */
        val name: String? = null,
        /** Required from version 8 on and absent before it. */
        @SerialName("follow_ups") val followUps: Map<String, StoredFollowUp>? = null,
        @SerialName("carried_work") val carriedWork: Map<String, StoredCarried>? = null,
        val reassessments: List<StoredReassessment>? = null,
        @SerialName("uncertain_context_edit") val uncertainContextEdit: Boolean = false,
        @SerialName("original_scoring_mode") val originalScoringMode: String = "fixed",
    )

    /** A follow-up row's link to its source; `pending` is absent once the link is confirmed. */
    @Serializable
    private data class StoredFollowUp(val source: String, val minutes: Int, val pending: String? = null) {
        val domain: FollowUpLink
            get() = FollowUpLink(source, minutes, when (pending) {
                "add" -> FollowUpPending.ADD
                "delete" -> FollowUpPending.DELETE
                else -> FollowUpPending.NONE
            })

        fun isValid(followUpId: String): Boolean =
            SessionPlan.isStudyId(source) && source != followUpId && minutes > 0 && (pending == null || pending == "add" || pending == "delete")

        companion object {
            fun of(link: FollowUpLink) = StoredFollowUp(
                link.source,
                link.minutes,
                when (link.pending) {
                    FollowUpPending.NONE -> null
                    FollowUpPending.ADD -> "add"
                    FollowUpPending.DELETE -> "delete"
                },
            )
        }
    }

    /** Minutes that a study row which left the plan had credited. */
    @Serializable
    private data class StoredCarried(val topic: String, val minutes: Int)

    /** A confirmed reassessment as saved; its score and results must agree with its answers. */
    @Serializable
    private data class StoredReassessment(
        val date: String,
        val correct: Int,
        val total: Int,
        val topics: List<StoredTopicScore>,
        val answers: List<StoredAnswer>,
        @SerialName("scoring_mode") val scoringMode: String = "fixed",
    ) {
        val domain: ReassessmentRecord
            get() = ReassessmentRecord(
                date = requireNotNull(dateOrNull(date)),
                correct = correct,
                total = total,
                topics = topics.map { ReassessmentTopicScore(it.topic, it.beforePercent, it.afterPercent) },
                answers = answers.map { it.domain },
                scoringMode = scoringMode,
            )

        fun isValid(): Boolean =
            dateOrNull(date) != null && scoringMode in setOf("fixed", "adaptive") &&
                (scoringMode != "fixed" || answers.all { it.role == "baseline" }) &&
                total == answers.count { it.role == "baseline" } &&
                correct == answers.count { it.role == "baseline" && it.result == "correct" } &&
                topics.all { it.isValid() } && answers.all { it.isValid() } &&
                (scoringMode != "adaptive" || adaptiveTopicsValid())

        private fun adaptiveTopicsValid(): Boolean {
            val baseline = answers.filter { it.role == "baseline" }.groupBy { it.topic }
            if (topics.map { it.topic }.toSet() != baseline.keys || topics.size != baseline.size) return false
            return topics.all { topic ->
                val items = baseline.getValue(topic.topic)
                val possible = items.sumOf { it.possibleScore }
                possible > 0 && topic.afterPercent == (items.filter { it.result == "correct" }
                    .sumOf { it.possibleScore } / possible * 100).roundToInt()
            }
        }

        companion object {
            fun of(record: ReassessmentRecord) = StoredReassessment(
                date = record.date.format(draftDate),
                correct = record.correct,
                total = record.total,
                topics = record.topics.map { StoredTopicScore(it.topic, it.beforePercent, it.afterPercent) },
                answers = record.answers.map { StoredAnswer.of(it) },
                scoringMode = record.scoringMode,
            )
        }
    }

    @Serializable
    private data class StoredTopicScore(
        val topic: String,
        @SerialName("before_percent") val beforePercent: Int? = null,
        @SerialName("after_percent") val afterPercent: Int,
    ) {
        fun isValid(): Boolean = (beforePercent == null || beforePercent in 0..100) && afterPercent in 0..100
    }

    /** One question as it was shown: its options in order, the chosen key or [UNKNOWN_KEY], and the result. */
    @Serializable
    private data class StoredAnswer(
        @SerialName("question_id") val questionId: Int,
        val prompt: String,
        val options: Map<String, String>,
        val chosen: String,
        @SerialName("correct_answer") val correctAnswer: String,
        val result: String,
        val topic: String,
        @SerialName("possible_score") val possibleScore: Double,
        val explanation: String,
        val source: String? = null,
        val role: String = "baseline",
    ) {
        val domain: ReassessmentRecordAnswer
            get() = ReassessmentRecordAnswer(
                questionId, prompt, options, chosen, correctAnswer,
                when (result) {
                    "correct" -> ReassessmentResult.CORRECT
                    "wrong" -> ReassessmentResult.WRONG
                    else -> ReassessmentResult.UNKNOWN
                },
                topic, possibleScore, explanation, source, role,
            )

        fun isValid(): Boolean {
            if (role !in setOf("baseline", "follow_up") || correctAnswer !in options || (chosen != UNKNOWN_KEY && chosen !in options) || !possibleScore.isFinite()) return false
            val expected = when {
                chosen == UNKNOWN_KEY -> "unknown"
                chosen == correctAnswer -> "correct"
                else -> "wrong"
            }
            return result == expected
        }

        companion object {
            fun of(answer: ReassessmentRecordAnswer) = StoredAnswer(
                answer.questionId, answer.prompt, answer.options, answer.chosen, answer.correctAnswer,
                when (answer.result) {
                    ReassessmentResult.CORRECT -> "correct"
                    ReassessmentResult.WRONG -> "wrong"
                    ReassessmentResult.UNKNOWN -> "unknown"
                },
                answer.topic, answer.possibleScore, answer.explanation, answer.source, answer.role,
            )
        }
    }

    /**
     * A report as saved: versions 3 to 6 hold `actual_minutes`, version 7 holds `percent`, and a
     * version 7 file may also keep a partly report of a row that is not shown as its minutes.
     */
    @Serializable
    private data class StoredCheckIn(
        val status: StoredCheckInStatus,
        val percent: Int? = null,
        @SerialName("actual_minutes") val actualMinutes: Int? = null,
    ) {
        /** The percent report of a valid entry; null for a partly report that still holds only minutes. */
        val report: StudyCheckIn? get() = percent?.let { StudyCheckIn(status.domain, it) } ?: when (status) {
            StoredCheckInStatus.Done -> StudyCheckIn(StudyCheckInStatus.Done, 100)
            StoredCheckInStatus.Missed -> StudyCheckIn(StudyCheckInStatus.Missed, 0)
            StoredCheckInStatus.Partly -> null
        }

        /** The minutes of a partly report that is not a percent yet, converted once its row is shown. */
        val minutesOnly: Int? get() = actualMinutes.takeIf { status == StoredCheckInStatus.Partly && percent == null }

        /** Whether this entry is well formed for a file of [version]; [rowShown] tells whether its row is a current row. */
        fun isValid(version: Int, rowShown: Boolean): Boolean {
            if (version < PERCENT_VERSION) {
                if (percent != null || actualMinutes == null) return false
                return when (status) {
                    StoredCheckInStatus.Done, StoredCheckInStatus.Partly -> actualMinutes > 0
                    StoredCheckInStatus.Missed -> actualMinutes == 0
                }
            }
            if (percent != null) return actualMinutes == null && StudyCheckIn.isValid(status.domain, percent)
            return status == StoredCheckInStatus.Partly && actualMinutes != null && actualMinutes > 0 && !rowShown
        }

        companion object {
            fun of(checkIn: StudyCheckIn) = StoredCheckIn(StoredCheckInStatus.of(checkIn.status), percent = checkIn.percent)

            fun legacy(minutes: Int) = StoredCheckIn(StoredCheckInStatus.Partly, actualMinutes = minutes)
        }
    }

    /** Saved names stay fixed even if the domain enum is renamed. */
    @Serializable
    private enum class StoredCheckInStatus(val domain: StudyCheckInStatus) {
        @SerialName("done") Done(StudyCheckInStatus.Done),
        @SerialName("partly") Partly(StudyCheckInStatus.Partly),
        @SerialName("missed") Missed(StudyCheckInStatus.Missed),
        ;

        companion object {
            fun of(status: StudyCheckInStatus) = entries.single { it.domain == status }
        }
    }

    /** Saved names stay fixed even if the domain enum is renamed. */
    @Serializable
    private enum class StoredRecovery(val domain: PlanRecovery) {
        @SerialName("ready") Ready(PlanRecovery.Ready),
        @SerialName("reload_required") ReloadRequired(PlanRecovery.ReloadRequired),
        @SerialName("missing") Missing(PlanRecovery.Missing),
        ;

        companion object {
            fun of(recovery: PlanRecovery) = entries.single { it.domain == recovery }
        }
    }

    private val draftDate = DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT)
    private val draftTime = DateTimeFormatter.ofPattern("HH:mm").withResolverStyle(ResolverStyle.STRICT)

    private fun dateOrNull(value: String): LocalDate? = try {
        LocalDate.parse(value, draftDate)
    } catch (_: DateTimeParseException) {
        null
    }

    private fun timeOrNull(value: String): LocalTime? = try {
        LocalTime.parse(value, draftTime)
    } catch (_: DateTimeParseException) {
        null
    }

    /**
     * Unfinished creation input in its own stored shape, independent of the generation request:
     * any field may still be missing and the windows need not be ready for a plan.
     */
    @Serializable
    private data class StoredDraft(
        val step: StoredStep,
        @SerialName("question_index") val questionIndex: Int,
        @SerialName("availability_week") val availabilityWeek: String? = null,
        @SerialName("certification_id") val certificationId: String? = null,
        @SerialName("preparation_start") val preparationStart: String,
        @SerialName("exam_date") val examDate: String? = null,
        val level: StoredLevel? = null,
        val questions: List<StoredQuestion>,
        val attempt: com.swpp.licenseplanner.domain.AssessmentAttempt? = null,
        /** Selected choice key by decimal question ID. */
        val answers: Map<String, String>,
        val availability: Map<String, StoredDay>,
        /** Replacement weeks by Monday; every week lists all seven days, possibly none enabled. */
        @SerialName("availability_overrides") val availabilityOverrides: Map<String, Map<String, StoredDay>>,
        @SerialName("busy_schedules") val busySchedules: List<ScheduleRow>,
        @SerialName("availability_rest") val availabilityRest: Map<String, Map<String, StoredDay>> = emptyMap(),
    ) {
        /** The draft, or null when any stored value is not one the input screens could hold. */
        fun domainOrNull(): CreationDraft? {
            val start = dateOrNull(preparationStart) ?: return null
            val exam = examDate?.let { dateOrNull(it) ?: return null }
            val week = availabilityWeek?.let { dateOrNull(it) ?: return null }
            val loaded = if (questions.isEmpty()) {
                emptyList()
            } else {
                // A draft saved before a certification was chosen holds the first catalog entry's questions.
                val bankId = certificationId ?: Certifications.all.first().id
                val bank = QuestionBankResponse(bankId, null, questions.map { it.dto })
                try {
                    QuestionAdapter.validate(bank, bankId)
                } catch (_: InvalidQuestionDataException) {
                    return null
                }
            }
            val answerMap = answers.entries.associate { (key, choice) ->
                val id = key.toIntOrNull()?.takeIf { it.toString() == key } ?: return null
                id to choice
            }
            val base = days(availability) ?: return null
            val overrides = availabilityOverrides.entries.associate { (key, days) ->
                (dateOrNull(key) ?: return null) to (days(days) ?: return null)
            }
            val rest = availabilityRest.entries.associate { (key, days) ->
                (dateOrNull(key) ?: return null) to (days(days) ?: return null)
            }
            if (scheduleRowProblem(busySchedules) != null) return null
            val form = PlanFormState(
                certificationId = certificationId,
                preparationStart = start,
                examDate = exam,
                level = level?.domain,
                questions = loaded,
                attempt = attempt,
                answers = answerMap,
                availability = base,
                availabilityOverrides = overrides,
                availabilityRest = rest,
                busySchedules = busySchedules,
            )
            return CreationDraft(form, step.domain, questionIndex, week).takeIf { it.isValid }
        }

        private fun days(raw: Map<String, StoredDay>): Map<Weekday, DayAvailability>? {
            val byKey = Weekday.entries.associateBy { it.key }
            if (raw.keys != byKey.keys) return null
            return raw.entries.associate { (key, day) -> byKey.getValue(key) to (day.domainOrNull() ?: return null) }
        }

        companion object {
            fun of(draft: CreationDraft): StoredDraft {
                val form = draft.form
                return StoredDraft(
                    step = StoredStep.of(draft.step),
                    questionIndex = draft.questionIndex,
                    availabilityWeek = draft.availabilityWeek?.format(draftDate),
                    certificationId = form.certificationId,
                    preparationStart = form.preparationStart.format(draftDate),
                    examDate = form.examDate?.format(draftDate),
                    level = form.level?.let { StoredLevel.of(it) },
                    questions = form.questions.map { StoredQuestion.of(it) },
                    attempt = form.attempt,
                    answers = form.answers.entries.sortedBy { it.key }.associate { (id, choice) -> id.toString() to choice },
                    availability = days(form.availability),
                    availabilityOverrides = form.availabilityOverrides.toSortedMap()
                        .map { (monday, days) -> monday.format(draftDate) to days(days) }.toMap(),
                    busySchedules = form.busySchedules,
                    availabilityRest = form.availabilityRest.toSortedMap().map { (monday, rest) ->
                        monday.format(draftDate) to days(Weekday.entries.associateWith { rest[it] ?: com.swpp.licenseplanner.domain.DayAvailability() })
                    }.toMap(),
                )
            }

            private fun days(days: Map<Weekday, DayAvailability>): Map<String, StoredDay> =
                Weekday.entries.mapNotNull { day -> days[day]?.let { day.key to StoredDay.of(it) } }.toMap()
        }
    }

    /** One editor day: the visible primary window, on or off, plus the day's extra windows. */
    @Serializable
    private data class StoredDay(
        val enabled: Boolean,
        val start: String,
        @SerialName("duration_minutes") val durationMinutes: Int,
        val extras: List<StoredWindow>,
    ) {
        fun domainOrNull(): DayAvailability? {
            val time = timeOrNull(start) ?: return null
            if (!WindowSpec.isValidDuration(durationMinutes)) return null
            return DayAvailability(enabled, time, durationMinutes, extras.map { it.domainOrNull() ?: return null })
        }

        companion object {
            fun of(day: DayAvailability) = StoredDay(
                day.enabled,
                day.start.format(draftTime),
                day.durationMinutes,
                day.extras.map { StoredWindow(it.start.format(draftTime), it.durationMinutes) },
            )
        }
    }

    @Serializable
    private data class StoredWindow(val start: String, @SerialName("duration_minutes") val durationMinutes: Int) {
        fun domainOrNull(): WindowSpec? {
            val time = timeOrNull(start) ?: return null
            return WindowSpec(time, durationMinutes).takeIf { WindowSpec.isValidDuration(durationMinutes) }
        }
    }

    /** A loaded example question exactly as it was shown, choice order included. */
    @Serializable
    private data class StoredQuestion(
        val id: Int,
        val prompt: String,
        val choices: Map<String, String>,
        @SerialName("correct_answer") val correctAnswer: String,
        @SerialName("possible_score") val possibleScore: Double,
        val source: String? = null,
    ) {
        val dto: QuestionDto get() = QuestionDto(id, prompt, choices, correctAnswer, possibleScore, source)

        companion object {
            fun of(question: Question) =
                StoredQuestion(question.id, question.prompt, question.choices, question.correctAnswer, question.possibleScore, question.source)
        }
    }

    /** Saved names stay fixed even if the domain enum is renamed. */
    @Serializable
    private enum class StoredStep(val domain: CreationStep) {
        @SerialName("certification") Certification(CreationStep.CERTIFICATION),
        @SerialName("dates") Dates(CreationStep.DATES),
        @SerialName("level") Level(CreationStep.LEVEL),
        @SerialName("questions") Questions(CreationStep.QUESTIONS),
        @SerialName("results") Results(CreationStep.RESULTS),
        @SerialName("availability") Availability(CreationStep.AVAILABILITY),
        ;

        companion object {
            fun of(step: CreationStep) = entries.single { it.domain == step }
        }
    }

    /** Saved names stay fixed even if the domain enum is renamed. */
    @Serializable
    private enum class StoredLevel(val domain: CurrentLevel) {
        @SerialName("beginner") Beginner(CurrentLevel.BEGINNER),
        @SerialName("intermediate") Intermediate(CurrentLevel.INTERMEDIATE),
        @SerialName("advanced") Advanced(CurrentLevel.ADVANCED),
        ;

        companion object {
            fun of(level: CurrentLevel) = entries.single { it.domain == level }
        }
    }
}
