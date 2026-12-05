package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.data.model.*
import com.swpp.licenseplanner.domain.ManualMoveRejection
import com.swpp.licenseplanner.domain.RemainingStudyFixtures
import com.swpp.licenseplanner.domain.SessionPlan
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class LivePlanEditRepositoryTest {
    private lateinit var server: MockWebServer
    private val rows = listOf(
        ScheduleRow("study-1", "2026/11/22/18/00", "2026/11/22/19/00", "함수"),
        ScheduleRow("study-2", "2026/11/18/18/00", "2026/11/18/19/00", "차트"),
    )
    private val plan: SessionPlan = SessionPlan.register(1, RemainingStudyFixtures.original,
        StudyPlanResponse(rows, scheduleCsvFile = "plans/a.csv"), false)
    private val newExam = "2026/11/20/00/00"

    @Before fun start() { server = MockWebServer().apply { start() } }
    @After fun stop() { server.shutdown() }

    private fun rowsJson() = ApiJson.encodeToString(ListSerializer(ScheduleRow.serializer()), rows)

    /** The plan list answer of the revision read, then the answer of the batch. */
    private fun enqueueBatch(exam: String) {
        server.enqueue(MockResponse().setBody("""{"plans":[{"schedule_csv_file":"plans/a.csv","revision":"r1","schedules":${rowsJson()}}]}"""))
        server.enqueue(MockResponse().setBody("""{"action":"edited_schedule","schedule_csv_file":"plans/a.csv","revision":"r2",
            |"exam_date":"$exam","schedules":${rowsJson()}}""".trimMargin()))
    }

    private fun applied(examDate: String?, keep: List<String>): kotlinx.serialization.json.JsonObject {
        enqueueBatch(examDate ?: plan.original.examDate)
        val outcome = runBlocking {
            LivePlanEditRepository(server.url("/api/v1").toString()).applyExamChange(plan, examDate, null, keep, emptyList())
        }
        assertTrue(outcome is PlanEditOutcome.Success)
        server.takeRequest()
        return ApiJson.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
    }

    @Test fun examDateBatchNamesTheRowsThatStayAfterTheNewExam() {
        val body = applied(newExam, listOf("study-1"))
        assertEquals(newExam, body.getValue("exam_date").jsonPrimitive.content)
        assertEquals(listOf("study-1"), body.getValue("keep_after_exam_ids").jsonArray.map { it.jsonPrimitive.content })
    }

    @Test fun batchOmitsTheKeepListWithoutKeptRows() {
        assertFalse(applied(newExam, emptyList()).containsKey("keep_after_exam_ids"))
    }

    @Test fun batchOmitsTheKeepListWithoutAnExamDate() {
        assertFalse(applied(null, listOf("study-1")).containsKey("keep_after_exam_ids"))
    }

    @Test fun examDateAndRemainingBatchesCarryNoAvailability() {
        for (body in listOf(applied(newExam, listOf("study-1")), applied(null, emptyList()))) {
            assertFalse(body.containsKey("weekly_availability"))
            assertFalse(body.containsKey("availability_overrides"))
        }
    }

    private val moveBack = "2026/11/18/08/00"
    private val moved = rows.map { if (it.scheduleId == "study-2") it.copy(startDate = moveBack, endDate = "2026/11/18/09/00") else it }

    private fun movedJson(returned: List<ScheduleRow> = moved) =
        ApiJson.encodeToString(ListSerializer(ScheduleRow.serializer()), returned)

    private fun enqueueRevision() {
        server.enqueue(MockResponse().setBody("""{"plans":[{"schedule_csv_file":"plans/a.csv","revision":"r1","schedules":${rowsJson()}}]}"""))
    }

    private fun moveOutcome(confirmOutside: Boolean = false, confirmExternal: Boolean = false,
                            shortened: List<ShortenedSession> = emptyList()) = runBlocking {
        LivePlanEditRepository(server.url("/api/v1").toString())
            .moveSession(plan, "study-2", java.time.LocalDateTime.of(2026, 11, 18, 8, 0), confirmOutside, confirmExternal, shortened)
    }

    @Test fun multipleTimeEditsAreSentInOneRevisionedBatchAndValidateEveryReturnedRow() {
        val changes = listOf(
            com.swpp.licenseplanner.domain.CalendarTimeEdit(1, "study-1", java.time.LocalDateTime.of(2026, 11, 22, 19, 0)),
            com.swpp.licenseplanner.domain.CalendarTimeEdit(1, "study-2", java.time.LocalDateTime.of(2026, 11, 18, 20, 0)))
        val expected = com.swpp.licenseplanner.domain.plansAfterTimeEdits(listOf(plan), changes).single().current.schedules
        enqueueRevision()
        server.enqueue(MockResponse().setBody("""{"action":"edited_schedule","schedule_csv_file":"plans/a.csv","revision":"r2",
            |"exam_date":"${plan.original.examDate}","schedules":${movedJson(expected)}}""".trimMargin()))
        val result = runBlocking {
            LivePlanEditRepository(server.url("/api/v1").toString()).moveSessions(plan, changes, true, true)
        }
        assertEquals(expected, (result as PlanEditOutcome.Success).value.schedules)
        server.takeRequest()
        val body = ApiJson.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("batch", body.getValue("mode").jsonPrimitive.content)
        assertEquals(2, body.getValue("moves").jsonArray.size)
        assertEquals(2, server.requestCount)
    }

    @Test fun pastMoveIsOneBatchRequestWithASingleMoveAndNoManualFields() {
        enqueueRevision()
        server.enqueue(MockResponse().setBody("""{"action":"edited_schedule","schedule_csv_file":"plans/a.csv","revision":"r2",
            |"exam_date":"${plan.original.examDate}","schedules":${movedJson()}}""".trimMargin()))
        val outcome = moveOutcome()

        assertEquals(movedJson(), movedJson((outcome as PlanEditOutcome.Success).value.schedules))
        server.takeRequest()
        val body = ApiJson.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("batch", body.getValue("mode").jsonPrimitive.content)
        assertEquals("r1", body.getValue("base_revision").jsonPrimitive.content)
        assertEquals("plans/a.csv", body.getValue("schedule_csv_file").jsonPrimitive.content)
        val move = body.getValue("moves").jsonArray.single().jsonObject
        assertEquals(setOf("schedule_id", "new_start_date"), move.keys)
        assertEquals("study-2", move.getValue("schedule_id").jsonPrimitive.content)
        assertEquals(moveBack, move.getValue("new_start_date").jsonPrimitive.content)
        assertEquals(0, body.getValue("busy_intervals").jsonArray.size)
        // None of the single-row manual request's fields, and no list that was not confirmed.
        for (field in listOf("schedule_id", "new_start_date", "schedules", "weekly_availability", "confirm_outside_availability",
            "confirm_external_overlap", "confirm_shortened_sessions", "additions", "deletions", "remaining", "exam_date")) {
            assertFalse(field, body.containsKey(field))
        }
    }

    @Test fun moveSendsTheConsentsAndAConfirmedShortenedListOnlyWhenGiven() {
        enqueueRevision()
        server.enqueue(MockResponse().setBody("""{"action":"edited_schedule","schedule_csv_file":"plans/a.csv","revision":"r2",
            |"exam_date":"${plan.original.examDate}","schedules":${movedJson()}}""".trimMargin()))
        assertTrue(moveOutcome(confirmOutside = true, confirmExternal = true,
            shortened = listOf(ShortenedSession("2026/11/18/18/00", "2026/11/18/18/20", 20))) is PlanEditOutcome.Success)
        server.takeRequest()
        val body = ApiJson.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        val move = body.getValue("moves").jsonArray.single().jsonObject
        assertTrue(move.getValue("confirm_outside_availability").jsonPrimitive.content.toBoolean())
        assertTrue(move.getValue("confirm_external_overlap").jsonPrimitive.content.toBoolean())
        val listed = body.getValue("confirm_shortened_sessions").jsonArray.single().jsonObject
        assertEquals("2026/11/18/18/00", listed.getValue("start_date").jsonPrimitive.content)
        assertEquals("2026/11/18/18/20", listed.getValue("end_date").jsonPrimitive.content)
        assertEquals(20, listed.getValue("duration_minutes").jsonPrimitive.content.toInt())
    }

    @Test fun moveSuccessKeepsEveryOtherRowAndRefusesAnyOtherChange() {
        enqueueRevision()
        server.enqueue(MockResponse().setBody("""{"action":"edited_schedule","schedule_csv_file":"plans/a.csv","revision":"r2",
            |"exam_date":"${plan.original.examDate}","schedules":${movedJson()}}""".trimMargin()))
        val saved = (moveOutcome() as PlanEditOutcome.Success).value
        assertEquals(rows.single { it.scheduleId == "study-1" }, saved.schedules.single { it.scheduleId == "study-1" })
        assertEquals(moveBack, saved.schedules.single { it.scheduleId == "study-2" }.startDate)

        // Another row changed, the target at the wrong time and a lost row are each an invalid response.
        val changedOther = moved.map { if (it.scheduleId == "study-1") it.copy(topic = "다른") else it }
        val wrongTime = moved.map { if (it.scheduleId == "study-2") it.copy(startDate = "2026/11/18/09/00", endDate = "2026/11/18/10/00") else it }
        for (returned in listOf(changedOther, wrongTime, moved.filter { it.scheduleId == "study-2" })) {
            enqueueRevision()
            server.enqueue(MockResponse().setBody("""{"action":"edited_schedule","schedule_csv_file":"plans/a.csv","revision":"r2",
                |"exam_date":"${plan.original.examDate}","schedules":${movedJson(returned)}}""".trimMargin()))
            val outcome = moveOutcome()
            assertTrue(outcome.toString(), (outcome as PlanEditOutcome.Failure).error is ApiError.InvalidResponse)
        }
    }

    @Test fun moveOverlapIsAManualRefusalAndAStaleRevisionIsAPlanConflict() {
        enqueueRevision()
        server.enqueue(MockResponse().setResponseCode(422).setBody(
            """{"error":{"code":"STUDY_SESSION_OVERLAP","message":"overlap"}}"""))
        assertEquals(PlanEditOutcome.Failure(ApiError.ManualMoveRejected(ManualMoveRejection.StudySessionOverlap)), moveOutcome())

        enqueueRevision()
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"error":{"code":"PLAN_CONFLICT","message":"stale"}}"""))
        assertEquals(PlanEditOutcome.Failure(ApiError.PlanConflict), moveOutcome())

        // Stored rows that differ from the rows shown are refused before any batch is sent.
        server.enqueue(MockResponse().setBody(
            """{"plans":[{"schedule_csv_file":"plans/a.csv","revision":"r1","schedules":${movedJson()}}]}"""))
        val before = server.requestCount
        assertEquals(PlanEditOutcome.Failure(ApiError.PlanConflict), moveOutcome())
        assertEquals(1, server.requestCount - before)
    }
    /** Redirects, retry-eligible statuses and a drop after sending: each reaches the server once and is not replayed. */
    private fun unrepeatableResponses(target: MockWebServer) = listOf(
        MockResponse().setResponseCode(307).setHeader("Location", target.url("/api/v1/schedules/adjust")),
        MockResponse().setResponseCode(308).setHeader("Location", target.url("/api/v1/schedules/adjust")),
        MockResponse().setResponseCode(408).setHeader("Retry-After", "0"),
        MockResponse().setResponseCode(503).setHeader("Retry-After", "0"),
        MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST),
    )

    @Test fun everyEditRequestIsSentOnceAndNeverReplayed() {
        val start = java.time.LocalDateTime.of(2026, 11, 18, 8, 0)
        val placement = PlanEditPlacement("study-3", "study-1", start, start.plusHours(1), "함수")
        val calls = mapOf<String, suspend (PlanEditRepository) -> PlanEditOutcome<*>>(
            "preview" to { it.previewExamChange(plan, newExam, listOf(PlanEditSource("study-1", 60)), start, emptyList()) },
            "apply" to { it.applyExamChange(plan, newExam, null, emptyList(), emptyList()) },
            "move" to { it.moveSession(plan, "study-2", start, false, false, emptyList()) },
            "edit" to { it.editSessions(plan, listOf(placement), emptyList(), false, false, emptyList()) },
        )
        for ((name, call) in calls) {
            val count = unrepeatableResponses(server).size
            for (index in 0 until count) {
                val isolated = MockWebServer().apply { start() }
                try {
                    isolated.enqueue(MockResponse().setBody(
                        """{"plans":[{"schedule_csv_file":"plans/a.csv","revision":"r1","schedules":${rowsJson()}}]}"""))
                    isolated.enqueue(unrepeatableResponses(isolated)[index])
                    // A replay would take this answer instead of ending the call.
                    isolated.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
                    val outcome = runBlocking { call(LivePlanEditRepository(isolated.url("/api/v1").toString())) }
                    assertTrue("$name $index -> $outcome", outcome is PlanEditOutcome.Failure)
                    assertEquals("$name $index", 2, isolated.requestCount)
                    assertEquals("GET", isolated.takeRequest().method)
                    assertEquals("POST", isolated.takeRequest().method)
                } finally {
                    isolated.shutdown()
                }
            }
        }
    }
}
