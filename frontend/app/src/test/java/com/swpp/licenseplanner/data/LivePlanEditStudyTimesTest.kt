package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.data.model.*
import com.swpp.licenseplanner.domain.RemainingStudyFixtures
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.StudyAvailability
import com.swpp.licenseplanner.domain.Weekday
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime

class LivePlanEditStudyTimesTest {
    private lateinit var server: MockWebServer
    private val rows = listOf(
        ScheduleRow("study-1", "2026/11/22/18/00", "2026/11/22/19/00", "함수"),
        ScheduleRow("study-2", "2026/11/18/18/00", "2026/11/18/19/00", "차트"),
    )
    private val plan: SessionPlan = SessionPlan.register(1, RemainingStudyFixtures.original,
        StudyPlanResponse(rows, scheduleCsvFile = "plans/a.csv"), false)
    private val current = AvailabilityWire.context(plan.original)!!
    private val next = StudyAvailability(current.base - Weekday.WEDNESDAY, current.overrides)
    private val exam = plan.original.examDate
    private val now = LocalDateTime.of(2026, 11, 16, 12, 0)

    @Before fun start() { server = MockWebServer().apply { start() } }
    @After fun stop() { server.shutdown() }

    private fun repository() = LivePlanEditRepository(server.url("/api/v1").toString())
    private fun rowsJson(list: List<ScheduleRow> = rows) = ApiJson.encodeToString(ListSerializer(ScheduleRow.serializer()), list)
    private fun snapshotJson(context: StudyAvailability) = ApiJson.encodeToString(AvailabilitySnapshot.serializer(),
        AvailabilitySnapshot(AvailabilityWire.week(context.base), AvailabilityWire.overrides(context.overrides)))

    private fun enqueueReadback(examDate: String? = exam, snapshot: String? = snapshotJson(current), list: List<ScheduleRow> = rows) {
        val context = listOfNotNull(examDate?.let { "\"exam_date\":\"$it\"" }, snapshot?.let { "\"availability_snapshot\":$it" })
            .joinToString(",").let { if (it.isEmpty()) "" else "$it," }
        server.enqueue(MockResponse().setBody(
            """{"plans":[{"schedule_csv_file":"plans/a.csv","revision":"r1",$context"schedules":${rowsJson(list)}}]}"""))
    }

    private val placed = rows.map {
        if (it.scheduleId == "study-2") it.copy(startDate = "2026/11/19/18/00", endDate = "2026/11/19/19/00") else it
    }

    private fun enqueueEdit(action: String, snapshot: String? = snapshotJson(next), list: List<ScheduleRow> = placed) {
        val context = snapshot?.let { ",\"availability_snapshot\":$it" }.orEmpty()
        server.enqueue(MockResponse().setBody("""{"action":"$action","schedule_csv_file":"plans/a.csv","revision":"r2",
            |"exam_date":"$exam","schedules":${rowsJson(list)},"placements":[{"schedule_id":"study-2","source_schedule_id":"study-2",
            |"start_date":"2026/11/19/18/00","end_date":"2026/11/19/19/00","topic":"차트"}]$context}""".trimMargin()))
    }

    private fun preview() = runBlocking {
        repository().previewStudyTimes(plan, listOf(PlanEditSource("study-2", 60)), now, emptyList(), next)
    }

    private fun body(index: Int): JsonObject {
        repeat(index) { server.takeRequest() }
        return ApiJson.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
    }

    @Test fun previewAndBatchCarryTheNewWindowsAndTheKeptReplacementWeeks() {
        enqueueReadback()
        enqueueEdit("remaining_preview")
        val proposal = (preview() as PlanEditOutcome.Success).value
        val previewBody = body(1)
        assertEquals("remaining_preview", previewBody.getValue("mode").toString().trim('"'))
        val expected = ApiJson.parseToJsonElement(snapshotJson(next)).jsonObject
        assertEquals(expected.getValue("weekly_availability"), previewBody.getValue("weekly_availability"))
        assertEquals(expected.getValue("availability_overrides"), previewBody.getValue("availability_overrides"))
        assertFalse(previewBody.getValue("weekly_availability").jsonObject.containsKey(Weekday.WEDNESDAY.key))

        enqueueEdit("edited_schedule")
        val saved = runBlocking { repository().applyStudyTimes(plan, proposal, emptyList(), next) }
        assertTrue(saved is PlanEditOutcome.Success)
        val batchBody = body(0)
        assertEquals(previewBody.getValue("weekly_availability"), batchBody.getValue("weekly_availability"))
        assertEquals(previewBody.getValue("availability_overrides"), batchBody.getValue("availability_overrides"))
        assertTrue(batchBody.containsKey("remaining"))
        assertEquals(3, server.requestCount)
    }

    @Test fun savingWithNothingToMoveSendsOnlyTheWindows() {
        enqueueReadback()
        enqueueEdit("edited_schedule", list = rows)
        val saved = runBlocking { repository().applyStudyTimes(plan, null, emptyList(), next) }
        assertTrue(saved is PlanEditOutcome.Success)
        val sent = body(1)
        assertTrue(sent.containsKey("weekly_availability"))
        assertTrue(sent.containsKey("availability_overrides"))
        assertFalse(sent.containsKey("remaining"))
        assertFalse(sent.containsKey("exam_date"))
    }

    @Test fun anApplyWithoutAMatchingReturnedContextIsAnInvalidResponse() {
        val malformed = """{"weekly_availability":{"monday":[{"start":"99:99","duration_minutes":60}]},"availability_overrides":{}}"""
        for (snapshot in listOf(null, snapshotJson(current), malformed)) {
            enqueueReadback()
            enqueueEdit("edited_schedule", snapshot, rows)
            val outcome = runBlocking { repository().applyStudyTimes(plan, null, emptyList(), next) }
            assertTrue("$snapshot -> $outcome", (outcome as PlanEditOutcome.Failure).error is ApiError.InvalidResponse)
        }
    }

    @Test fun aReadbackWithOtherRowsOrAnotherContextIsAConflictBeforeAnyEdit() {
        val otherExam = "2026/12/05/00/00"
        val otherWindows = snapshotJson(StudyAvailability(current.base - Weekday.MONDAY, current.overrides))
        val cases = listOf<() -> Unit>(
            { enqueueReadback(list = placed) },
            { enqueueReadback(examDate = otherExam) },
            { enqueueReadback(snapshot = otherWindows) },
            { enqueueReadback(snapshot = null) },
            { enqueueReadback(examDate = null) },
        )
        for (case in cases) {
            case()
            val before = server.requestCount
            assertEquals(PlanEditOutcome.Failure(ApiError.PlanConflict), preview().also { })
            assertEquals(1, server.requestCount - before)
            case()
            val direct = runBlocking { repository().applyStudyTimes(plan, null, emptyList(), next) }
            assertEquals(PlanEditOutcome.Failure(ApiError.PlanConflict), direct)
            assertEquals(2, server.requestCount - before)
        }
    }
}
