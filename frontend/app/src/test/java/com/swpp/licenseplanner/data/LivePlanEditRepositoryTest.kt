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

}
