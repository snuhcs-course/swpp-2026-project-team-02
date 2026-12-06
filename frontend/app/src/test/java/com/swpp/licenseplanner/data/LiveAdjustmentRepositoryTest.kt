package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.TestFixtures
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.data.model.TimeWindow
import com.swpp.licenseplanner.domain.DayAvailability
import com.swpp.licenseplanner.domain.Weekday
import com.swpp.licenseplanner.domain.defaultAvailability
import com.swpp.licenseplanner.ui.adjustmentMessage
import com.swpp.licenseplanner.ui.requiresReload
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/** Transport against a local mock server; not backend verification. */
class LiveAdjustmentRepositoryTest {
    private lateinit var server: MockWebServer

    private fun requestFor(availability: Map<Weekday, DayAvailability>, exam: LocalDate = LocalDate.of(2026, 11, 16)): StudyPlanRequest =
        (RequestMapper.map(TestFixtures.completeState(availability = availability, exam = exam)) as MappingResult.Ready).request

    /** Plan A was created with Monday windows; the form later moved to B's Wednesday windows and exam date. */
    private val originalA = requestFor(defaultAvailability() + (Weekday.MONDAY to DayAvailability(true, LocalTime.of(18, 0), 120)))
    private val formB = requestFor(
        defaultAvailability() + (Weekday.WEDNESDAY to DayAvailability(true, LocalTime.of(9, 0), 60)),
        LocalDate.of(2026, 12, 14),
    )

    private val file = "license_planner/output/study_plan_20261016T180000000000+0900_abcdef12.csv"
    private val rows = listOf(
        ScheduleRow("study-1", "2026/10/05/18/00", "2026/10/05/19/00", "함수와 데이터 관리"),
        ScheduleRow("study-2", "2026/10/07/18/00", "2026/10/07/19/00", "새 서버 토픽, \"따옴표\""),
        ScheduleRow("external-1", "2026/10/08/18/00", "2026/10/08/19/00", ""),
    )
    private val input = AdjustmentInput(originalA, file, rows, "study-1")

    @Before fun setUp() { server = MockWebServer().apply { start() } }
    @After fun tearDown() { server.shutdown() }

    private fun repository(client: OkHttpClient = createApiHttpClient(), base: String = server.url("/api/v1/").toString()) =
        LiveAdjustmentRepository(base, client)

    @Test fun deleteMapsGoneRejectionAndUncertaintyWithoutReplaying() = runBlocking {
        val gone = """{"error":{"code":"PLAN_NOT_FOUND","message":"gone"}}"""
        val throttled = """{"error":{"code":"RATE_LIMITED","message":"wait"}}"""
        val token = "b".repeat(64)
        val base = server.url("/api/v1/").toString()
        val repo = repository(createApiHttpClient().withDeviceCredential(base) { token }, base)
        val examples = listOf(
            MockResponse().setResponseCode(204) to DeleteOutcome.Gone,
            MockResponse().setResponseCode(404).setBody(gone) to DeleteOutcome.Gone,
            MockResponse().setResponseCode(404) to DeleteOutcome.Rejected(ApiError.Configuration),
            MockResponse().setResponseCode(429).setBody(throttled) to DeleteOutcome.Rejected(ApiError.RateLimited),
            MockResponse().setResponseCode(503).setHeader("Retry-After", "0") to DeleteOutcome.Uncertain,
            MockResponse().setResponseCode(200).setBody("unexpected success") to DeleteOutcome.Uncertain,
            MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST) to DeleteOutcome.Uncertain,
        )
        for ((index, example) in examples.withIndex()) {
            val (response, expected) = example
            server.enqueue(response)
            assertEquals(expected, repo.delete(file))
            assertEquals(index + 1, server.requestCount)
            val sent = server.takeRequest(1, TimeUnit.SECONDS)!!
            assertEquals("DELETE", sent.method)
            assertEquals("/api/v1/study-plans/${file.substringAfterLast('/')}", sent.path)
            assertEquals("Bearer $token", sent.getHeader("Authorization"))
            assertEquals(0L, sent.bodySize)
        }
    }

    private fun adjust(repo: LiveAdjustmentRepository = repository(), with: AdjustmentInput = input) =
        runBlocking { repo.adjust(with) }

    private fun body(
        rowsJson: String = """
            {"schedule_id":"study-1","start_date":"2026/10/12/18/00","end_date":"2026/10/12/19/00","topic":"함수와 데이터 관리"},
            {"schedule_id":"study-2","start_date":"2026/10/07/18/00","end_date":"2026/10/07/19/00","topic":"새 서버 토픽, \"따옴표\""},
            {"schedule_id":"external-1","start_date":"2026/10/08/18/00","end_date":"2026/10/08/19/00","topic":""}
        """.trimIndent(),
        action: String = "rescheduled_study",
        target: String = "study-1",
        extra: String = "",
    ) = """{"schedules":[$rowsJson],"schedule_csv":"schedule_id,start_date,end_date,topic\n","action":"$action",
           "target_schedule_id":"$target","agent_summary":"study-1을 옮겼어요","tool_calls":[{"name":"t"}],"debug":1$extra}"""

    @Test
    fun postsCreationWindowsAndExamDate() {
        server.enqueue(MockResponse().setBody(body()))
        adjust()
        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/api/v1/schedules/adjust", recorded.path)
        assertEquals("application/json; charset=utf-8", recorded.getHeader("Content-Type"))
        val sent = ApiJson.parseToJsonElement(recorded.body.readUtf8()).jsonObject
        val expected = ApiJson.parseToJsonElement("""
            {"schedule_csv_file":"$file","schedule_id":"study-1",
             "schedules":[
              {"schedule_id":"study-1","start_date":"2026/10/05/18/00","end_date":"2026/10/05/19/00","topic":"함수와 데이터 관리"},
              {"schedule_id":"study-2","start_date":"2026/10/07/18/00","end_date":"2026/10/07/19/00","topic":"새 서버 토픽, \"따옴표\""},
              {"schedule_id":"external-1","start_date":"2026/10/08/18/00","end_date":"2026/10/08/19/00","topic":""}],
             "weekly_availability":{"monday":[{"start":"18:00","duration_minutes":120}]},
             "exam_date":"${originalA.examDate}","availability_overrides":{}}
        """).jsonObject
        assertEquals(expected, sent)
        // A's windows and exam date, not the edited form's.
        assertTrue(formB.weeklyAvailability != originalA.weeklyAvailability)
        assertEquals("2026/11/16/00/00", originalA.examDate)
        assertTrue(formB.examDate != originalA.examDate)
        assertEquals(setOf("schedule_csv_file", "schedule_id", "schedules", "weekly_availability", "exam_date", "availability_overrides"), sent.keys)
    }

    @Test
    fun baseUrlWithoutTrailingSlashJoinsOnce() {
        server.enqueue(MockResponse().setBody(body()))
        adjust(repository(base = server.url("/api/v1").toString()))
        assertEquals("/api/v1/schedules/adjust", server.takeRequest().path)
    }

    @Test
    fun successKeepsRequestedIdentityWhenResponseOmitsIt() {
        server.enqueue(MockResponse().setBody(body()))
        val success = adjust() as AdjustmentOutcome.Success
        assertEquals(file, success.response.scheduleCsvFile)
        assertEquals("2026/10/12/18/00", success.response.schedules.first().startDate)
        assertEquals(rows[1], success.response.schedules[1]) // unknown topic unchanged
        assertEquals("study-1을 옮겼어요", success.response.agentSummary)
    }

    @Test
    fun successAcceptsMatchingIdentity() {
        server.enqueue(MockResponse().setBody(body(extra = ""","schedule_csv_file":"$file"""")))
        assertEquals(file, (adjust() as AdjustmentOutcome.Success).response.scheduleCsvFile)
    }

    @Test
    fun invalidResponsesAreRejected() {
        val study2 = """{"schedule_id":"study-2","start_date":"2026/10/07/18/00","end_date":"2026/10/07/19/00","topic":"x"}"""
        val cases = mapOf(
            "malformed" to "{\"schedules\": [oops",
            "missing action" to """{"schedules":[$study2],"schedule_csv":"","target_schedule_id":"study-1"}""",
            "cancelled_external" to body(action = "cancelled_external"),
            "unknown action" to body(action = "moved_somewhere"),
            "other target" to body(target = "study-2"),
            "other file" to body(extra = ""","schedule_csv_file":"license_planner/output/other.csv""""),
            "blank file" to body(extra = ""","schedule_csv_file":"""""),
            "missing target row" to body(rowsJson = study2),
            "duplicate id" to body(rowsJson = """
                {"schedule_id":"study-1","start_date":"2026/10/12/18/00","end_date":"2026/10/12/19/00","topic":"a"},
                {"schedule_id":"study-1","start_date":"2026/10/13/18/00","end_date":"2026/10/13/19/00","topic":"a"}"""),
            "blank id" to body(rowsJson = """
                {"schedule_id":"study-1","start_date":"2026/10/12/18/00","end_date":"2026/10/12/19/00","topic":"a"},
                {"schedule_id":"","start_date":"2026/10/13/18/00","end_date":"2026/10/13/19/00","topic":"a"}"""),
            "invalid date" to body(rowsJson = """
                {"schedule_id":"study-1","start_date":"2026-10-12 18:00","end_date":"2026/10/12/19/00","topic":"a"}"""),
            "end before start" to body(rowsJson = """
                {"schedule_id":"study-1","start_date":"2026/10/12/19/00","end_date":"2026/10/12/19/00","topic":"a"}"""),
        )
        for ((name, response) in cases) {
            server.enqueue(MockResponse().setBody(response))
            val outcome = adjust()
            assertTrue("$name: $outcome", (outcome as? AdjustmentOutcome.Failure)?.error is ApiError.InvalidResponse)
        }
        assertEquals(cases.size, server.requestCount)
    }

    @Test
    fun statusMappingWithoutRetry() {
        server.enqueue(MockResponse().setResponseCode(422)
            .setBody("""{"error":{"code":"INVALID_INPUT","message":"schedule_id must name a study row"}}"""))
        assertEquals(AdjustmentOutcome.Failure(ApiError.InvalidInput("schedule_id must name a study row")), adjust())
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":{"code":"NOT_FOUND","message":"API route not found"}}"""))
        assertEquals(AdjustmentOutcome.Failure(ApiError.Configuration), adjust())
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"error":{"code":"INTERNAL_ERROR","message":"x"}}"""))
        assertEquals(AdjustmentOutcome.Failure(ApiError.ServerFailure(500, "x")), adjust())
        server.enqueue(MockResponse().setResponseCode(502).setBody("""{"error":{"code":"UPSTREAM_ERROR","message":"Agent did not apply a schedule adjustment"}}"""))
        assertEquals(AdjustmentOutcome.Failure(ApiError.ServerFailure(502, "Agent did not apply a schedule adjustment")), adjust())
        server.enqueue(MockResponse().setResponseCode(503).setBody("not json"))
        assertEquals(AdjustmentOutcome.Failure(ApiError.ServerUnavailable(null, "not json")), adjust())
        assertEquals(5, server.requestCount)
    }

    @Test
    fun status422WindowDetailIsShownInKoreanWithNewPlanAdvice() {
        server.enqueue(MockResponse().setResponseCode(422)
            .setBody("""{"error":{"code":"INVALID_INPUT","message":"monday availability windows cannot overlap"}}"""))
        val error = (adjust() as AdjustmentOutcome.Failure).error
        assertEquals(ApiError.InvalidInput("monday availability windows cannot overlap"), error)
        assertFalse(error.requiresReload())
        assertEquals(
            "월요일 공부 시간이 서로 겹쳐요.\n이 계획에 저장된 입력은 바꿀 수 없어요. 목록으로 돌아가 월요일 시간을 올바르게 넣어 새 계획을 만들어 주세요.",
            error.adjustmentMessage(),
        )
        assertEquals(1, server.requestCount)
    }

    /**
     * One call sends once and reports [first]'s failure even with another response queued; only an
     * explicit retry sends the unchanged snapshot again.
     */
    private fun assertNotReplayed(first: MockResponse, expected: ApiError) {
        server.enqueue(first)
        server.enqueue(MockResponse().setResponseCode(422).setBody("""{"error":{"code":"INVALID_INPUT","message":"second"}}"""))
        val firstOutcome = adjust()
        if (expected is ApiError.UnknownFailure && expected.status == null) {
            assertTrue((firstOutcome as AdjustmentOutcome.Failure).error is ApiError.UnknownFailure)
        } else {
            assertEquals(AdjustmentOutcome.Failure(expected), firstOutcome)
        }
        assertEquals(1, server.requestCount)
        assertEquals(AdjustmentOutcome.Failure(ApiError.InvalidInput("second")), adjust())
        assertEquals(2, server.requestCount)
        assertEquals(server.takeRequest().body.readUtf8(), server.takeRequest().body.readUtf8())
    }

    @Test
    fun requestTimeoutIsNotReplayed() = assertNotReplayed(
        MockResponse().setResponseCode(408).setHeader("Retry-After", "0"),
        ApiError.RequestTimeout("HTTP 408\nNo response body"),
    )

    @Test
    fun unavailableWithZeroRetryAfterIsNotReplayed() = assertNotReplayed(
        MockResponse().setResponseCode(503).setHeader("Retry-After", "0")
            .setBody("""{"error":{"code":"SERVICE_UNAVAILABLE","message":"busy"}}"""),
        ApiError.ServerUnavailable("busy", "busy"),
    )

    /**
     * A redirect could have reached the deployed proxy. Adjustment deliberately exposes it instead
     * of replaying a state-changing POST, so the user can explicitly retry the unchanged snapshot.
     */
    @Test
    fun redirectIsNotFollowedOrReplayed() = assertNotReplayed(
        MockResponse().setResponseCode(307)
            .setHeader("Location", server.url("/api/v1/schedules/adjust-redirected")),
        ApiError.UnknownFailure(307, "No response body"),
    )

    @Test
    fun disconnectAfterSendingIsNotReplayed() = assertNotReplayed(
        MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST),
        ApiError.UnknownFailure(rawDiagnostic = ""),
    )

    private fun failureFor(status: Int, body: String): ApiError {
        server.enqueue(MockResponse().setResponseCode(status).setBody(body))
        return (adjust() as AdjustmentOutcome.Failure).error
    }

    @Test
    fun storedPlanCodesMapOnlyForTheirExactStatus() {
        assertEquals(ApiError.PlanNotFound, failureFor(404, """{"error":{"code":"PLAN_NOT_FOUND","message":"$file not found"}}"""))
        assertEquals(ApiError.PlanConflict, failureFor(409, """{"error":{"code":"PLAN_CONFLICT","message":"plan changed"}}"""))
        // Unknown fields around a recognized code are tolerated.
        assertEquals(ApiError.PlanConflict, failureFor(409, """{"error":{"code":"PLAN_CONFLICT","detail":1},"trace":"x"}"""))
        // A code with the wrong status keeps that status's generic category.
        assertTrue(failureFor(409, """{"error":{"code":"PLAN_NOT_FOUND","message":"x"}}""") is ApiError.UnknownFailure)
        assertEquals(ApiError.Configuration, failureFor(404, """{"error":{"code":"PLAN_CONFLICT","message":"x"}}"""))
        assertEquals(ApiError.InvalidInput("x"), failureFor(422, """{"error":{"code":"PLAN_CONFLICT","message":"x"}}"""))
        assertEquals(ApiError.ServerFailure(500, "x"), failureFor(500, """{"error":{"code":"PLAN_NOT_FOUND","message":"x"}}"""))
        assertEquals(7, server.requestCount)
    }

    @Test
    fun otherNotFoundBodiesAreRouteErrors() {
        val bodies = listOf(
            """{"error":{"code":"NOT_FOUND","message":"API route not found"}}""",
            """{"error":{"code":"plan_not_found","message":"x"}}""",
            """{"error":{"code":"","message":"x"}}""",
            """{"error":{"message":"plan file not found"}}""",
            """{"error":null}""",
            """{}""",
            "<html>Not Found</html>",
            "",
        )
        for (body in bodies) assertEquals(body, ApiError.Configuration, failureFor(404, body))
        assertEquals(bodies.size, server.requestCount)
    }

    @Test
    fun otherConflictBodiesStayGenericConflicts() {
        val bodies = listOf(
            """{"error":{"code":"CONFLICT","message":"plan file changed"}}""",
            """{"error":{"code":" PLAN_CONFLICT","message":"x"}}""",
            """{"error":{"message":"x"}}""",
            """{"error":"PLAN_CONFLICT"}""",
            "not json",
            "",
        )
        for (body in bodies) {
            val error = failureFor(409, body)
            assertTrue("$body: $error", error is ApiError.UnknownFailure)
        }
        assertEquals(bodies.size, server.requestCount)
    }

    /** Each recovery status reports its failure from a single POST, even with another response queued. */
    @Test
    fun recoveryStatusesAreNotReplayed() {
        for ((response, expected) in listOf(
            MockResponse().setResponseCode(404).setBody("""{"error":{"code":"PLAN_NOT_FOUND","message":"x"}}""") to ApiError.PlanNotFound,
            MockResponse().setResponseCode(409).setBody("""{"error":{"code":"PLAN_CONFLICT","message":"x"}}""") to ApiError.PlanConflict,
            MockResponse().setResponseCode(409).setHeader("Retry-After", "0") to ApiError.UnknownFailure(409, "No response body"),
        )) {
            server.enqueue(response)
            server.enqueue(MockResponse().setBody(body()))
            val before = server.requestCount
            assertEquals(AdjustmentOutcome.Failure(expected), adjust())
            assertEquals(before + 1, server.requestCount)
            assertEquals("POST", server.takeRequest().method)
            // Drain the unused success so the next case starts clean.
            assertTrue(adjust() is AdjustmentOutcome.Success)
            server.takeRequest()
        }
    }

    @Test
    fun missingIdentitySendsNothing() {
        for (missing in listOf(null, "", "   ")) {
            val outcome = adjust(with = input.copy(scheduleCsvFile = missing))
            assertTrue((outcome as AdjustmentOutcome.Failure).error is ApiError.InvalidInput)
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun refusedConnectionIsConnectionError() {
        val base = server.url("/api/v1/").toString()
        server.shutdown()
        assertTrue((adjust(repository(base = base)) as AdjustmentOutcome.Failure).error is ApiError.ServerUnreachable)
    }

    @Test
    fun timeoutIsConnectionError() {
        server.enqueue(MockResponse().setBody(body()).setHeadersDelay(2, TimeUnit.SECONDS))
        val shortClient = createApiHttpClient().newBuilder()
            .readTimeout(200, TimeUnit.MILLISECONDS).callTimeout(300, TimeUnit.MILLISECONDS).build()
        assertTrue((adjust(repository(client = shortClient)) as AdjustmentOutcome.Failure).error is ApiError.RequestTimeout)
        assertEquals(1, server.requestCount)
    }

    // --- Reading one plan back ---

    private val fileB = "license_planner/output/study_plan_20261016T190000000000+0900_bbbbbbbb.csv"
    private val rowsJsonA = """
        {"schedule_id":"study-1","start_date":"2026/10/12/18/00","end_date":"2026/10/12/19/00","topic":"함수와 데이터 관리","extra":1},
        {"schedule_id":"study-2","start_date":"2026/10/07/18/00","end_date":"2026/10/07/19/00","topic":"\uc0c8 \"따옴표\", 토픽"},
        {"schedule_id":"external-1","start_date":"2026/10/08/18/00","end_date":"2026/10/08/19/00","topic":""}
    """.trimIndent()
    private val rowsJsonB = """
        {"schedule_id":"study-1","start_date":"2026/10/20/18/00","end_date":"2026/10/20/19/00","topic":"B"}
    """.trimIndent()

    private fun item(file: String, rowsJson: String) =
        """{"schedule_csv_file":"$file","schedule_csv_url":"/api/v1/study-plans/x.csv","schedules":[$rowsJson],"future":{}}"""

    private fun reload(listJson: String?, identity: String? = file, repo: LiveAdjustmentRepository = repository()): ReloadOutcome {
        if (listJson != null) server.enqueue(MockResponse().setBody(listJson))
        return runBlocking { repo.reload(identity) }
    }

    /** The identity travels once-encoded (`/` and `+` included) and decodes back to the exact value. */
    @Test
    fun reloadGetsThePlanListFilteredToTheIdentityWithoutBody() {
        val filtered = "/api/v1/study-plans?schedule_csv_file=" +
            "license_planner%2Foutput%2Fstudy_plan_20261016T180000000000%2B0900_abcdef12.csv"
        reload("""{"plans":[${item(file, rowsJsonA)}]}""")
        val recorded = server.takeRequest()
        assertEquals("GET", recorded.method)
        assertEquals(filtered, recorded.path)
        assertEquals(listOf(file), recorded.requestUrl!!.queryParameterValues("schedule_csv_file"))
        assertEquals(1, recorded.requestUrl!!.querySize)
        assertEquals(0L, recorded.bodySize)
        reload("""{"plans":[]}""", repo = repository(base = server.url("/api/v1").toString()))
        assertEquals(filtered, server.takeRequest().path)
    }

    /** A server that ignores the filter answers with every plan; only the exact match is used, with no second request. */
    @Test
    fun reloadOfAnUnfilteredListUsesOnlyTheExactMatch() {
        val list = """{"plans":[${item(fileB, rowsJsonB)},${item(file, rowsJsonA)}]}"""
        val loaded = reload(list) as ReloadOutcome.Loaded
        assertEquals(listOf("study-1", "study-2", "external-1"), loaded.schedules.map { it.scheduleId })
        assertEquals("2026/10/12/18/00", loaded.schedules.first().startDate)
        assertEquals(ReloadOutcome.Missing, reload("""{"plans":[${item(fileB, rowsJsonB)}]}"""))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun reloadKeepsOnlyTheExactIdentityAmongSeveralPlans() {
        val similar = file.removePrefix("license_planner/output/")
        val list = """{"plans":[${item(fileB, rowsJsonB)},${item(similar, rowsJsonB)},${item("$file.bak", rowsJsonB)},
            ${item(file, rowsJsonA)},${item("license_planner/output/other.csv", "")}],"count":5}"""
        val loaded = reload(list) as ReloadOutcome.Loaded
        assertEquals(
            listOf(
                ScheduleRow("study-1", "2026/10/12/18/00", "2026/10/12/19/00", "함수와 데이터 관리"),
                ScheduleRow("study-2", "2026/10/07/18/00", "2026/10/07/19/00", "새 \"따옴표\", 토픽"),
                ScheduleRow("external-1", "2026/10/08/18/00", "2026/10/08/19/00", ""),
            ),
            loaded.schedules,
        )
        assertEquals(1, server.requestCount)
    }

    @Test
    fun reloadAcceptsEmptyAndExternalOnlyPlans() {
        assertEquals(ReloadOutcome.Loaded(emptyList()), reload("""{"plans":[${item(file, "")}]}"""))
        val external = """{"schedule_id":"external-1","start_date":"2026/10/08/18/00","end_date":"2026/10/08/19/00","topic":"회의"}"""
        assertEquals(
            ReloadOutcome.Loaded(listOf(ScheduleRow("external-1", "2026/10/08/18/00", "2026/10/08/19/00", "회의"))),
            reload("""{"plans":[${item(file, external)}]}"""),
        )
    }

    private val storedContext = """"exam_date":"2026/12/05/00/00","availability_snapshot":{"weekly_availability":""" +
        """{"monday":[{"start":"19:00","duration_minutes":120}]},"availability_overrides":{}}"""

    private fun itemWith(context: String) = item(file, rowsJsonA).replace("\"future\":{}", context)

    @Test
    fun reloadCarriesTheStoredExamDateAndAvailabilityWhenPresent() {
        val loaded = reload("""{"plans":[${itemWith(storedContext)}]}""") as ReloadOutcome.Loaded
        assertEquals("2026/12/05/00/00", loaded.examDate)
        assertEquals(mapOf("monday" to listOf(TimeWindow("19:00", durationMinutes = 120))), loaded.availabilitySnapshot?.weeklyAvailability)
        assertEquals(emptyMap<String, Map<String, List<TimeWindow>>>(), loaded.availabilitySnapshot?.availabilityOverrides)
    }

    @Test
    fun reloadWithoutStoredContextCarriesNeitherField() {
        val loaded = reload("""{"plans":[${item(file, rowsJsonA)}]}""") as ReloadOutcome.Loaded
        assertNull(loaded.examDate)
        assertNull(loaded.availabilitySnapshot)
    }

    @Test
    fun reloadWithPartialOrInvalidStoredContextIsAFailure() {
        val windows = storedContext.substringAfter("\"availability_snapshot\":")
        for (context in listOf(
            "\"exam_date\":\"2026/12/05/00/00\"",
            "\"availability_snapshot\":$windows",
            storedContext.replace("2026/12/05/00/00", "soon"),
            storedContext.replace("19:00", "25:00"),
        )) {
            val outcome = reload("""{"plans":[${itemWith(context)}]}""")
            assertTrue("$context -> $outcome", outcome is ReloadOutcome.Failure && outcome.error is ApiError.InvalidResponse)
        }
    }

    @Test
    fun reloadWithoutTheExactIdentityIsMissing() {
        assertEquals(ReloadOutcome.Missing, reload("""{"plans":[]}"""))
        assertEquals(ReloadOutcome.Missing, reload("""{"plans":[${item(fileB, rowsJsonA)},${item(file.uppercase(), rowsJsonA)}]}"""))
        assertEquals(ReloadOutcome.Missing, reload("""{"plans":[${item("$file ", rowsJsonA)}]}"""))
        assertEquals(3, server.requestCount)
    }

    /** Only the matched plan's rows are checked; an unrelated stored plan cannot block the reload. */
    @Test
    fun reloadIgnoresProblemsInOtherPlansRows() {
        val bad = """{"schedule_id":"study-1","start_date":"bad","end_date":"bad","topic":""}"""
        val list = """{"plans":[${item(fileB, "$bad,$bad")},${item(file, rowsJsonA)}]}"""
        assertTrue(reload(list) is ReloadOutcome.Loaded)
    }

    @Test
    fun invalidReadbackIsAFailure() {
        val row1 = """{"schedule_id":"study-1","start_date":"2026/10/12/18/00","end_date":"2026/10/12/19/00","topic":"a"}"""
        val cases = mapOf(
            "malformed" to "{\"plans\": [oops",
            "not an object" to "[]",
            "missing plans" to """{"items":[]}""",
            "null plans" to """{"plans":null}""",
            "missing schedules" to """{"plans":[{"schedule_csv_file":"$file"}]}""",
            "null schedules" to """{"plans":[{"schedule_csv_file":"$file","schedules":null}]}""",
            "missing identity" to """{"plans":[{"schedules":[]}]}""",
            "duplicate match" to """{"plans":[${item(file, rowsJsonA)},${item(file, rowsJsonA)}]}""",
            "blank id" to """{"plans":[${item(file, row1.replace("study-1", ""))}]}""",
            "duplicate id" to """{"plans":[${item(file, "$row1,$row1")}]}""",
            "invalid date" to """{"plans":[${item(file, row1.replace("2026/10/12/18/00", "2026-10-12 18:00"))}]}""",
            "end not after start" to """{"plans":[${item(file, row1.replace("2026/10/12/19/00", "2026/10/12/18/00"))}]}""",
        )
        for ((name, body) in cases) {
            val outcome = reload(body)
            assertTrue("$name: $outcome", (outcome as? ReloadOutcome.Failure)?.error is ApiError.InvalidResponse)
        }
        assertEquals(cases.size, server.requestCount)
    }

    /** HTTP and transport failures never read as an absent plan; a route 404 stays a route error. */
    @Test
    fun reloadHttpFailuresAreNotMissing() {
        val cases = listOf(
            MockResponse().setResponseCode(404).setBody("""{"error":{"code":"NOT_FOUND","message":"API route not found"}}""") to ApiError.Configuration,
            MockResponse().setResponseCode(404).setBody("""{"error":{"code":"PLAN_NOT_FOUND","message":"x"}}""") to ApiError.Configuration,
            MockResponse().setResponseCode(500).setBody("""{"error":{"code":"STORAGE_ERROR","message":"bad stored plan"}}""") to ApiError.ServerFailure(500, "bad stored plan"),
            MockResponse().setResponseCode(503).setBody("not json") to ApiError.ServerUnavailable(null, "not json"),
        )
        for ((response, expected) in cases) {
            server.enqueue(response)
            assertEquals(ReloadOutcome.Failure(expected), reload(null))
        }
        assertEquals(cases.size, server.requestCount)
    }

    /** OkHttp may recover a dropped GET at transport level; either way it is a connection error. */
    @Test
    fun reloadDisconnectIsUnknownTransportError() {
        repeat(2) { server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)) }
        assertTrue((reload(null) as ReloadOutcome.Failure).error is ApiError.UnknownFailure)
        assertTrue(server.requestCount in 1..2)
        assertEquals("GET", server.takeRequest().method)
    }

    @Test
    fun reloadRefusedAndTimedOutAreConnectionErrors() {
        server.enqueue(MockResponse().setBody("""{"plans":[]}""").setHeadersDelay(2, TimeUnit.SECONDS))
        val shortClient = createApiHttpClient().newBuilder()
            .readTimeout(200, TimeUnit.MILLISECONDS).callTimeout(300, TimeUnit.MILLISECONDS).build()
        assertTrue((reload(null, repo = repository(client = shortClient)) as ReloadOutcome.Failure).error is ApiError.RequestTimeout)
        val base = server.url("/api/v1/").toString()
        server.shutdown()
        assertTrue((reload(null, repo = repository(base = base)) as ReloadOutcome.Failure).error is ApiError.ServerUnreachable)
    }

    @Test
    fun reloadWithoutIdentitySendsNothing() {
        for (missing in listOf(null, "", "   ")) {
            val outcome = reload(null, identity = missing)
            assertTrue((outcome as ReloadOutcome.Failure).error is ApiError.InvalidInput)
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun reloadNeverPosts() {
        reload("""{"plans":[${item(file, rowsJsonA)}]}""")
        reload("""{"plans":[]}""")
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"error":{"code":"PLAN_CONFLICT","message":"x"}}"""))
        reload(null)
        assertEquals(listOf("GET", "GET", "GET"), List(server.requestCount) { server.takeRequest().method })
    }

    // --- Manual mode ---

    private val chosen = java.time.LocalDateTime.of(2026, 10, 13, 14, 0)
    private val manualInput = input.copy(manualMove = ManualMove(chosen, confirmOutsideAvailability = true, confirmExternalOverlap = true))
    private val movedRow = """{"schedule_id":"study-1","start_date":"2026/10/13/14/00","end_date":"2026/10/13/15/00","topic":"함수와 데이터 관리"}"""
    private val otherRows = """
        {"schedule_id":"study-2","start_date":"2026/10/07/18/00","end_date":"2026/10/07/19/00","topic":"새 서버 토픽, \"따옴표\""},
        {"schedule_id":"external-1","start_date":"2026/10/08/18/00","end_date":"2026/10/08/19/00","topic":""}
    """.trimIndent()

    @Test
    fun manualMoveSendsTheReviewedDestinationOnceAndAcceptsOnlyThatResult() {
        server.enqueue(MockResponse().setBody(body("$movedRow,$otherRows", extra = ""","tool_calls":[]""")))
        val success = adjust(with = manualInput) as AdjustmentOutcome.Success
        assertEquals("2026/10/13/15/00", success.response.schedules.single { it.scheduleId == "study-1" }.endDate)
        val sent = ApiJson.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("manual", sent["mode"]!!.toString().trim('"'))
        assertEquals("2026/10/13/14/00", sent["new_start_date"]!!.toString().trim('"'))
        assertEquals("true", sent["confirm_outside_availability"].toString())
        assertEquals("true", sent["confirm_external_overlap"].toString())
        assertEquals(originalA.preparationStart, sent["preparation_start"]!!.toString().trim('"'))
        assertEquals(1, server.requestCount)
        // The automatic request carries none of the manual fields.
        server.enqueue(MockResponse().setBody(body()))
        adjust()
        val automatic = ApiJson.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertTrue(listOf("mode", "new_start_date", "confirm_outside_availability", "confirm_external_overlap", "preparation_start").none { it in automatic })
    }

    @Test
    fun manualSuccessThatDiffersFromTheReviewedActionIsUncertain() {
        val otherDestination = movedRow.replace("13/14/00", "13/16/00").replace("13/15/00", "13/17/00")
        val longer = movedRow.replace("2026/10/13/15/00", "2026/10/13/15/30")
        val otherTopic = movedRow.replace("함수와 데이터 관리", "다른 주제")
        val otherRowMoved = otherRows.replace("2026/10/07/18/00", "2026/10/07/20/00").replace("2026/10/07/19/00", "2026/10/07/21/00")
        val cases = listOf(
            "$otherDestination,$otherRows", "$longer,$otherRows", "$otherTopic,$otherRows",
            "$movedRow,$otherRowMoved", movedRow,
        )
        for (rowsJson in cases) {
            server.enqueue(MockResponse().setBody(body(rowsJson)))
            val error = (adjust(with = manualInput) as AdjustmentOutcome.Failure).error
            assertTrue(rowsJson, error is ApiError.InvalidResponse)
            assertTrue(error.requiresReload())
        }
    }

    @Test
    fun manualRejectionCodesStayDistinctAndOnlyExactPairsAreTyped() {
        for (reason in com.swpp.licenseplanner.domain.ManualMoveRejection.entries) {
            server.enqueue(MockResponse().setResponseCode(422).setBody("""{"error":{"code":"${reason.code}","message":"x"}}"""))
            val error = (adjust(with = manualInput) as AdjustmentOutcome.Failure).error
            assertEquals(ApiError.ManualMoveRejected(reason), error)
            assertFalse(error.requiresReload())
        }
        server.enqueue(MockResponse().setResponseCode(422).setBody("""{"error":{"code":"INVALID_INPUT","message":"bad"}}"""))
        assertEquals(ApiError.InvalidInput("bad"), (adjust(with = manualInput) as AdjustmentOutcome.Failure).error)
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"error":{"code":"OUTSIDE_STUDY_WINDOWS","message":"x"}}"""))
        assertEquals(ApiError.UnknownFailure(409, "x"), (adjust(with = manualInput) as AdjustmentOutcome.Failure).error)
    }

    @Test
    fun returnedSnapshotMustBeThePlansOriginalContext() {
        val original = """"availability_snapshot":{"weekly_availability":{"monday":[{"start":"18:00","duration_minutes":120,"end":"20:00"}]},"availability_overrides":{}}"""
        server.enqueue(MockResponse().setBody(body(extra = ",$original")))
        assertTrue(adjust() is AdjustmentOutcome.Success)
        server.enqueue(MockResponse().setBody(body(extra = ",${original.replace("\"duration_minutes\":120,\"end\":\"20:00\"", "\"duration_minutes\":60,\"end\":\"19:00\"")}")))
        assertTrue((adjust() as AdjustmentOutcome.Failure).error is ApiError.InvalidResponse)
    }
}
