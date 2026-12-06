package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.TestFixtures
import com.swpp.licenseplanner.data.model.AssessmentResult
import com.swpp.licenseplanner.data.model.AssessmentResults
import com.swpp.licenseplanner.data.model.AvailabilitySnapshot
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.data.model.TimeWindow
import com.swpp.licenseplanner.domain.CarriedWork
import com.swpp.licenseplanner.domain.Certifications
import com.swpp.licenseplanner.domain.CreationStep
import com.swpp.licenseplanner.domain.FollowUpLink
import com.swpp.licenseplanner.domain.FollowUpPending
import com.swpp.licenseplanner.domain.PlanRecovery
import com.swpp.licenseplanner.domain.ReassessmentRecord
import com.swpp.licenseplanner.domain.ReassessmentRecordAnswer
import com.swpp.licenseplanner.domain.ReassessmentResult
import com.swpp.licenseplanner.domain.ReassessmentTopicScore
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.StudyCheckIn
import com.swpp.licenseplanner.domain.StudyCheckInStatus
import com.swpp.licenseplanner.domain.UNKNOWN_KEY
import java.time.LocalDate
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanSnapshotTest {
    private val urlX = "http://10.0.2.2:8765/api/v1"
    private val liveX = PlanStorageScope.of(demo = false, apiBaseUrl = urlX)
    private val demo = PlanStorageScope.of(demo = true, apiBaseUrl = "")

    @Test fun adaptiveRecordAndSourcedDraftRoundTripWithLegacyHistory() {
        val answer = { id: Int, role: String -> ReassessmentRecordAnswer(id, "문항 $id", mapOf("A" to "정답", "B" to "오답"),
            "A", "A", ReassessmentResult.CORRECT, "민법", 1.0, "설명", "출처", role) }
        val adaptive = ReassessmentRecord(LocalDate.of(2026, 11, 20), 6, 6,
            listOf(ReassessmentTopicScore("민법", null, 100)),
            (1..6).map { answer(it, "baseline") } + (7..12).map { answer(it, "follow_up") }, "adaptive")
        val legacy = ReassessmentRecord(LocalDate.of(2026, 11, 19), 1, 1,
            listOf(ReassessmentTopicScore("민법", 50, 100)), listOf(answer(30, "baseline").copy(source = null)))
        val saved = planA.copy(reassessments = listOf(legacy, adaptive), originalScoringMode = "fixed")
        val questions = (1..3).map { com.swpp.licenseplanner.domain.Question(it, "문항 $it", mapOf("A" to "정답", "B" to "오답"), "A", 1.0, "출처") }
        val attempt = com.swpp.licenseplanner.domain.AssessmentAttempt("adaptive", listOf(com.swpp.licenseplanner.domain.AssessmentGroup(1, 2, 3)))
        val form = com.swpp.licenseplanner.domain.PlanFormState(certificationId = Certifications.all.first().id,
            preparationStart = LocalDate.of(2026, 11, 18), questions = questions, attempt = attempt, answers = mapOf(1 to "B", 2 to "A"))
        val draft = com.swpp.licenseplanner.domain.CreationDraft(form, CreationStep.QUESTIONS, questionIndex = 1)
        val snapshot = PlanSnapshot(listOf(saved), creationDraft = draft)
        val restored = (decode(encoded(snapshot)) as PlanStoreLoad.Loaded).snapshot
        assertEquals(saved, restored.plans.single())
        assertEquals(draft, restored.creationDraft)
        assertEquals(listOf(1, 2), restored.creationDraft!!.form.presentedQuestions.map { it.id })
        assertEquals(6, restored.plans.single().reassessments.last().total)
        assertEquals(12, restored.plans.single().reassessments.last().answers.size)
        val oldDraft = encoded(PlanSnapshot(emptyList(), creationDraft = draft.copy(form = form.copy(attempt = null))))
            .replace(",\"source\":\"출처\"", "")
        val oldRestored = (decode(oldDraft) as PlanStoreLoad.Loaded).snapshot.creationDraft!!
        assertTrue(oldRestored.form.questions.all { it.source == null })
        assertEquals(listOf(1, 2, 3), oldRestored.form.presentedQuestions.map { it.id })
    }

    @Test fun professionalPlansRetainCertificationAndAdaptiveCivilLawBaseline() {
        for (cert in listOf("real_estate_agent_first_exam", "housing_manager_assistant_first_exam")) {
            val result = AssessmentResult(20251062, "저당권", mapOf("A" to "가", "B" to "나"), "A", "A", true, 1.0)
            val original = planA.original.copy(certificationId = cert, assessmentResults = AssessmentResults(cert, listOf(result)))
            val saved = planA.copy(original = original, originalScoringMode = "adaptive")
            val restored = (decode(encoded(PlanSnapshot(listOf(saved)))) as PlanStoreLoad.Loaded).snapshot.plans.single()
            assertEquals(cert, restored.original.certificationId)
            assertEquals("adaptive", restored.originalScoringMode)
            if (cert == "real_estate_agent_first_exam") {
                val topic = "민법 및 민사특별법 중 부동산중개에 관련되는 규정"
                assertEquals(topic, com.swpp.licenseplanner.domain.LocalTopics.labelFor(cert, restored.original.assessmentResults.results.single().problemId))
                val question = com.swpp.licenseplanner.domain.Question(111, "문항", mapOf("A" to "가", "B" to "나"), "A", 1.0)
                val attempt = com.swpp.licenseplanner.domain.AssessmentAttempt("adaptive", listOf(com.swpp.licenseplanner.domain.AssessmentGroup(111, 112, 113)))
                val comparison = com.swpp.licenseplanner.ui.topicComparisons(restored,
                    listOf(ReassessmentQuestion(question, topic, "설명")), mapOf(111 to "A"), attempt).single()
                assertEquals(topic, comparison.topic)
                assertEquals(100, comparison.firstPercent)
            }
        }
    }

    private val mondayWindows = mapOf("monday" to listOf(TimeWindow("18:00", "20:00")))
    private val wednesdayWindows = mapOf("wednesday" to listOf(TimeWindow("18:00", "19:00")))

    private fun request(windows: Map<String, List<TimeWindow>>) = StudyPlanRequest(
        certificationId = Certifications.all.first().id,
        preparationStart = "2026/10/05/00/00",
        examDate = "2026/11/16/00/00",
        selfAssessment = "intermediate",
        assessmentResults = AssessmentResults(
            Certifications.all.first().id,
            listOf(
                AssessmentResult(1, "합계 함수는?", mapOf("A" to "=COUNT", "B" to "=SUM"), "B", "B", true, 1.0),
                AssessmentResult(2, "새 문항", mapOf("A" to "가", "B" to "나"), "A", "unknown", false, 1.5),
            ),
        ),
        studyDaysPerWeek = 1,
        weeklyAvailability = windows,
    )

    private val fileA = "license_planner/output/study_plan_a.csv"
    private val rowsA = listOf(
        ScheduleRow("study-1", "2026/10/05/18/00", "2026/10/05/19/00", "함수"),
        ScheduleRow("study-2", "2026/10/12/18/00", "2026/10/12/19/00", "아주 긴 주제 이름이 그대로 저장되고 복원되는지 확인하는 차트 작성 연습"),
        ScheduleRow("external-1", "2026/10/06/18/00", "2026/10/06/19/00", ""),
    )
    private val rowsB = listOf(
        ScheduleRow("study-1", "2026/10/07/18/00", "2026/10/07/19/00", "셀 참조"),
        ScheduleRow("study-2", "2026/10/14/18/00", "2026/10/14/19/00", "셀 참조"),
    )

    /** A awaits a reload of study-2; B shares A's file and IDs; C is missing; D has no identity or rows. */
    private val planA = SessionPlan(1, request(mondayWindows), false, StudyPlanResponse(rowsA, "csv-a", "요약 A", fileA), fileA, PlanRecovery.ReloadRequired, "study-2")
    private val planB = SessionPlan(2, request(wednesdayWindows), false, StudyPlanResponse(rowsB, "", null, fileA), fileA)
    private val planC = SessionPlan(4, request(mondayWindows), false, StudyPlanResponse(rowsB, "csv-c", null, "c.csv"), "c.csv", PlanRecovery.Missing)
    private val planD = SessionPlan(5, request(mondayWindows), false, StudyPlanResponse(emptyList()), null)
    private val live = PlanSnapshot(listOf(planA, planB, planC, planD))

    private val demoPlans = PlanSnapshot(
        listOf(
            SessionPlan(1, request(mondayWindows), true, StudyPlanResponse(rowsA, "csv", null, null), null),
            SessionPlan(2, request(wednesdayWindows), true, StudyPlanResponse(rowsB, "csv", null, null), null),
        ),
    )

    private fun decode(text: String, scope: String = liveX) = PlanSnapshotCodec.decode(text, scope)
    private fun encoded(snapshot: PlanSnapshot = live, scope: String = liveX) = PlanSnapshotCodec.encode(snapshot, scope)

    private fun TestScope.store(bytes: MemoryPlanBytes, scope: String = liveX) =
        BytesPlanStore(bytes, scope, StandardTestDispatcher(testScheduler))

    // --- JSON editing helpers for corrupted fixtures ---

    private fun JsonElement.with(key: String, value: JsonElement): JsonObject = JsonObject(jsonObject + (key to value))

    private fun edit(text: String, change: (JsonObject) -> JsonObject): String =
        change(Json.parseToJsonElement(text).jsonObject).toString()

    private fun editEntry(text: String, index: Int, change: (JsonObject) -> JsonObject): String = edit(text) { root ->
        val entries = root.getValue("entries").jsonArray.toMutableList()
        entries[index] = change(entries[index].jsonObject)
        root.with("entries", JsonArray(entries))
    }

    /** An entry as a build before version 8 wrote it, without the progress and history fields. */
    private fun JsonElement.withoutProgressFields(): JsonObject = JsonObject(jsonObject - "follow_ups" - "carried_work" - "reassessments")

    /** The collection as a build before version 8 wrote it, at [version]. */
    private fun beforeProgress(text: String, version: Int): String = edit(text) { root ->
        root.with("version", JsonPrimitive(version)).with("entries", JsonArray(root.getValue("entries").jsonArray.map { it.withoutProgressFields() }))
    }

    private fun JsonObject.withRow(index: Int, key: String, value: String): JsonObject {
        val current = getValue("current")
        val rows = current.jsonObject.getValue("schedules").jsonArray.toMutableList()
        rows[index] = rows[index].with(key, JsonPrimitive(value))
        return with("current", current.with("schedules", JsonArray(rows)))
    }

    private fun JsonObject.withOriginal(key: String, value: JsonElement): JsonObject =
        with("original", getValue("original").with(key, value))

    private fun windows(vararg pairs: Pair<String, List<Pair<String, String>>>): JsonElement = JsonObject(
        pairs.associate { (day, list) ->
            day to JsonArray(list.map { (start, end) -> JsonObject(mapOf("start" to JsonPrimitive(start), "end" to JsonPrimitive(end))) })
        },
    )

    // --- Round trip and ordinals ---

    @Test fun roundTripKeepsEveryEntryWithItsOriginalContext() {
        val restored = (decode(encoded()) as PlanStoreLoad.Loaded).snapshot
        assertEquals(live, restored)
        assertEquals(listOf(1, 2, 4, 5), restored.plans.map { it.ordinal })
        assertEquals(mondayWindows, restored.plans[0].original.weeklyAvailability)
        assertEquals(wednesdayWindows, restored.plans[1].original.weeklyAvailability)
        assertEquals(listOf(fileA, fileA, "c.csv", null), restored.plans.map { it.scheduleCsvFile })
        assertEquals(1.5, restored.plans[0].original.assessmentResults.results[1].possibleScore, 0.0)
        assertEquals(planA.current, restored.plans[0].current)

        assertEquals(demoPlans, (decode(encoded(demoPlans, demo), demo) as PlanStoreLoad.Loaded).snapshot)
    }

    @Test fun nextOrdinalFollowsTheLargestSavedOrdinal() {
        assertEquals(1, PlanSnapshot.EMPTY.nextOrdinal)
        assertEquals(6, live.nextOrdinal)
        assertEquals(3, demoPlans.nextOrdinal)
    }

    @Test fun versionFiveDefaultsTheNextOrdinalAndDeletionKeepsItOnReload() {
        val legacy = edit(encoded(demoPlans, demo)) { root ->
            JsonObject(root - "next_plan_ordinal").with("version", JsonPrimitive(5)).with("entries",
                JsonArray(root.getValue("entries").jsonArray.map { it.withoutProgressFields() }))
        }
        val restored = (decode(legacy, demo) as PlanStoreLoad.Loaded).snapshot
        assertEquals(3, restored.nextOrdinal)
        val deletedNewest = restored.copy(plans = restored.plans.dropLast(1))
        assertEquals(PlanStoreLoad.Loaded(deletedNewest), decode(encoded(deletedNewest, demo), demo))
        assertEquals(3, deletedNewest.nextOrdinal)
    }

    @Test fun keptDigestsRoundTripWithReportsRecoveryAndHistoricalStudyIds() {
        val kept = planA.copy(keptConflicts = mapOf("study-1" to setOf("a".repeat(64)), "historical" to setOf("b".repeat(64))),
            checkIns = mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Done, 100)))
        val snapshot = live.copy(plans = listOf(kept, planB))
        assertEquals(PlanStoreLoad.Loaded(snapshot), decode(encoded(snapshot)))
        for (value in listOf(JsonNull, JsonObject(mapOf("study-1" to JsonArray(emptyList()))),
            JsonObject(mapOf("external-1" to JsonArray(listOf(JsonPrimitive("a".repeat(64)))))),
            JsonObject(mapOf("study-1" to JsonArray(listOf(JsonPrimitive("raw-event-id"))))),
            JsonObject(mapOf("study-1" to JsonArray(listOf(JsonPrimitive("a".repeat(64)), JsonPrimitive("a".repeat(64)))))))) {
            assertEquals(PlanStoreLoad.Failed(PlanLoadFailure.Invalid), decode(editEntry(encoded(snapshot), 0) { it.with("kept_conflicts", value) }))
        }
    }

    @Test fun versionFourLoadsWithoutKeptDigestsAndWithoutRewritingBytes() = runTest {
        val old = edit(encoded()) { root -> JsonObject(root - "next_plan_ordinal").with("version", JsonPrimitive(4)).with("entries",
            JsonArray(root.getValue("entries").jsonArray.map { JsonObject(it.withoutProgressFields() - "kept_conflicts") })) }
        val bytes = MemoryPlanBytes(old.encodeToByteArray())
        assertEquals(PlanStoreLoad.Loaded(live), store(bytes).load())
        assertEquals(0, bytes.writes)
        assertArrayEquals(old.encodeToByteArray(), bytes.committed)
        assertEquals(PlanStoreLoad.Failed(PlanLoadFailure.Invalid), decode(beforeProgress(encoded(), 4)))
    }

    // --- Scope ---

    @Test fun scopesSeparateFlavorsAndBackendUrls() {
        assertEquals(liveX, PlanStorageScope.of(false, "$urlX/"))
        val liveY = PlanStorageScope.of(false, "http://192.168.0.7:8000/api/v1")
        val scopes = listOf(demo, liveX, liveY)
        assertEquals(3, scopes.toSet().size)
        assertEquals(3, scopes.map(PlanStorageScope::fileName).toSet().size)
        assertEquals(PlanStorageScope.fileName(liveX), PlanStorageScope.fileName(PlanStorageScope.of(false, "$urlX/")))
        for (scope in scopes) {
            val name = PlanStorageScope.fileName(scope)
            assertTrue(name, Regex("plans-[0-9a-f]{64}\\.json").matches(name))
        }

        val savedX = encoded()
        assertTrue(decode(savedX, liveX) is PlanStoreLoad.Loaded)
        assertEquals(PlanStoreLoad.Failed(PlanLoadFailure.Invalid), decode(savedX, liveY))
        assertEquals(PlanStoreLoad.Failed(PlanLoadFailure.Invalid), decode(savedX, demo))
        assertEquals(PlanStoreLoad.Failed(PlanLoadFailure.Invalid), decode(encoded(demoPlans, demo), liveX))
    }

    // --- Unresolved adjustment and retained targets ---

    @Test fun unresolvedAdjustmentRestoresAReloadGateWithItsTarget() {
        val pending = planB.copy(recovery = PlanRecovery.ReloadRequired, recoveryScheduleId = "study-1")
        for (stored in listOf(pending, planB.copy(recoveryScheduleId = "study-1"))) {
            val snapshot = PlanSnapshot(listOf(planA, stored, planC), inFlightAdjustmentOrdinal = 2)
            val restored = (decode(encoded(snapshot)) as PlanStoreLoad.Loaded).snapshot
            assertNull(restored.inFlightAdjustmentOrdinal)
            assertEquals(listOf(planA, pending, planC), restored.plans)
        }
    }

    @Test fun staleTargetIsDroppedWhileTheGateStays() {
        for (target in listOf("external-1", "study-9")) {
            val restored = (decode(encoded(PlanSnapshot(listOf(planA.copy(recoveryScheduleId = target), planB.copy(recoveryScheduleId = "study-1"))))) as PlanStoreLoad.Loaded).snapshot
            assertEquals(PlanRecovery.ReloadRequired, restored.plans[0].recovery)
            assertNull(restored.plans[0].recoveryScheduleId)
            assertEquals(planB, restored.plans[1]) // a ready plan carries no target
        }
        val unresolved = PlanSnapshot(listOf(planB.copy(recoveryScheduleId = "study-9")), inFlightAdjustmentOrdinal = 2)
        val restored = (decode(encoded(unresolved)) as PlanStoreLoad.Loaded).snapshot.plans.single()
        assertEquals(PlanRecovery.ReloadRequired, restored.recovery)
        assertNull(restored.recoveryScheduleId)
    }

    // --- Rejected data ---

    @Test fun invalidEssentialDataIsAFailureNotAFallback() {
        val text = encoded()
        val invalid = mapOf(
            "duplicate ordinal" to editEntry(text, 1) { it.with("ordinal", JsonPrimitive(1)) },
            "zero ordinal" to editEntry(text, 0) { it.with("ordinal", JsonPrimitive(0)) },
            "demo entry in live scope" to editEntry(text, 3) { it.with("is_demo", JsonPrimitive(true)) },
            "blank identity" to editEntry(text, 1) { it.with("schedule_csv_file", JsonPrimitive(" ")) },
            "gate without identity" to editEntry(text, 3) { it.with("recovery", JsonPrimitive("reload_required")) },
            "end before start" to editEntry(text, 0) { it.withRow(0, "end_date", "2026/10/05/17/00") },
            "unparseable row time" to editEntry(text, 0) { it.withRow(1, "start_date", "2026-10-12 18:00") },
            "duplicate row id" to editEntry(text, 1) { it.withRow(1, "schedule_id", "study-1") },
            "blank row id" to editEntry(text, 1) { it.withRow(0, "schedule_id", "") },
            "exam before preparation" to editEntry(text, 0) { it.withOriginal("exam_date", JsonPrimitive("2026/10/01/00/00")) },
            "unparseable exam date" to editEntry(text, 0) { it.withOriginal("exam_date", JsonPrimitive("2026/11/31/00/00")) },
            "unknown weekday" to editEntry(text, 0) { it.withOriginal("weekly_availability", windows("funday" to listOf("18:00" to "20:00"))) },
            "window ends before start" to editEntry(text, 0) { it.withOriginal("weekly_availability", windows("monday" to listOf("18:00" to "17:00"))) },
            "window time format" to editEntry(text, 0) { it.withOriginal("weekly_availability", windows("monday" to listOf("18:00" to "24:00"))) },
            "no windows" to editEntry(text, 0) { it.withOriginal("weekly_availability", windows("monday" to emptyList())) },
            "unresolved plan absent" to edit(text) { it.with("in_flight_adjustment_ordinal", JsonPrimitive(99)) },
            "unresolved plan without identity" to edit(text) { it.with("in_flight_adjustment_ordinal", JsonPrimitive(5)) },
        )
        for ((case, corrupted) in invalid) {
            assertEquals(case, PlanStoreLoad.Failed(PlanLoadFailure.Invalid), decode(corrupted))
        }

        val demoText = encoded(demoPlans, demo)
        val invalidDemo = mapOf(
            "demo identity" to editEntry(demoText, 0) { it.with("schedule_csv_file", JsonPrimitive(fileA)) },
            "demo gate" to editEntry(demoText, 0) { it.with("recovery", JsonPrimitive("missing")) },
            "live entry in demo scope" to editEntry(demoText, 1) { it.with("is_demo", JsonPrimitive(false)) },
            "unresolved demo plan" to edit(demoText) { it.with("in_flight_adjustment_ordinal", JsonPrimitive(1)) },
        )
        for ((case, corrupted) in invalidDemo) {
            assertEquals(case, PlanStoreLoad.Failed(PlanLoadFailure.Invalid), decode(corrupted, demo))
        }

        val malformed = mapOf(
            "unknown recovery" to editEntry(text, 0) { it.with("recovery", JsonPrimitive("pending")) },
            "missing rows" to editEntry(text, 0) { it.with("current", JsonObject(emptyMap())) },
            "unknown field" to edit(text) { it.with("plan_id", JsonPrimitive("x")) },
            "null entries" to edit(text) { it.with("entries", JsonNull) },
            "missing version" to edit(text) { JsonObject(it - "version") },
            "array root" to "[]",
            "not json" to "plans",
            "truncated" to text.dropLast(20),
        )
        for ((case, corrupted) in malformed) {
            assertEquals(case, PlanStoreLoad.Failed(PlanLoadFailure.Malformed), decode(corrupted))
        }
        for (version in listOf(0, 9)) {
            assertEquals("version $version", PlanStoreLoad.Failed(PlanLoadFailure.Unsupported), decode(edit(text) { it.with("version", JsonPrimitive(version)) }))
        }
    }

    // --- Store over committed bytes ---

    @Test fun missingFileIsAnEmptyCollection() = runTest {
        val bytes = MemoryPlanBytes()
        assertEquals(PlanStoreLoad.Loaded(PlanSnapshot.EMPTY), store(bytes).load())
        assertEquals(0, bytes.writes)
    }

    @Test fun unusableSavedDataKeepsItsBytesAndRefusesSaving() = runTest {
        val text = encoded()
        val cases = listOf(
            Triple("unreadable", text.encodeToByteArray(), PlanLoadFailure.Unreadable),
            Triple("malformed", "{\"version\":1,".encodeToByteArray(), PlanLoadFailure.Malformed),
            Triple("invalid utf-8", byteArrayOf(0x7b, 0xff.toByte(), 0x7d), PlanLoadFailure.Malformed),
            Triple("future version", edit(text) { it.with("version", JsonPrimitive(9)) }.encodeToByteArray(), PlanLoadFailure.Unsupported),
            Triple("other scope", encoded(scope = PlanStorageScope.of(false, "http://other/api/v1")).encodeToByteArray(), PlanLoadFailure.Invalid),
        )
        for ((case, saved, reason) in cases) {
            val bytes = MemoryPlanBytes(saved.copyOf()).apply { failReads = case == "unreadable" }
            val store = store(bytes)
            assertEquals(case, PlanStoreLoad.Failed(reason), store.load())
            assertFalse(case, store.save(PlanSnapshot.EMPTY))
            assertFalse(case, store.save(live))
            assertEquals(case, 0, bytes.writes)
            assertArrayEquals(case, saved, bytes.committed)
        }
    }

    @Test fun savesReplaceTheWholeSnapshotAndFailedWritesKeepTheEarlierOne() = runTest {
        val bytes = MemoryPlanBytes()
        val first = store(bytes)
        assertFalse(first.save(live)) // never before a successful load
        assertEquals(0, bytes.writes)
        first.load()
        assertTrue(first.save(live))
        val committed = bytes.committed

        val restarted = store(bytes)
        assertEquals(PlanStoreLoad.Loaded(live), restarted.load())
        bytes.failWrites = true
        assertFalse(restarted.save(PlanSnapshot(listOf(planB))))
        assertArrayEquals(committed, bytes.committed)
        assertEquals(PlanStoreLoad.Loaded(live), store(bytes).load())

        bytes.failWrites = false
        assertTrue(restarted.save(PlanSnapshot(listOf(planB))))
        assertEquals(PlanStoreLoad.Loaded(PlanSnapshot(listOf(planB))), store(bytes).load())
        assertNotEquals(committed?.toList(), bytes.committed?.toList())
    }

    // --- Version 1 compatibility and retained availability context ---

    /** The reports as minutes of a 60-minute row, the way versions 3 to 6 stored them. */
    private fun minutesReports(reports: JsonElement): JsonElement = JsonObject(reports.jsonObject.mapValues { (_, report) ->
        val percent = report.jsonObject["percent"]?.jsonPrimitive?.intOrNull ?: return@mapValues report
        val minutes = if (report.jsonObject.getValue("status").jsonPrimitive.content == "done") 20 else percent * 60 / 100
        JsonObject(report.jsonObject - "percent" + ("actual_minutes" to JsonPrimitive(minutes)))
    })

    /** The same collection as an earlier build wrote it: version 3, without a creation draft. */
    private fun versionThree(text: String = encoded()): String = edit(text) { root ->
        JsonObject(root - "creation_draft" - "next_plan_ordinal").with("version", JsonPrimitive(3)).with("entries",
            JsonArray(root.getValue("entries").jsonArray.map { entry ->
                JsonObject(entry.withoutProgressFields() - "kept_conflicts").with("check_ins", minutesReports(entry.jsonObject.getValue("check_ins")))
            }))
    }

    /** The same collection as an earlier build wrote it: version 2, without study reports. */
    private fun versionTwo(text: String = encoded()): String = edit(versionThree(text)) { root ->
        val entries = root.getValue("entries").jsonArray.map { JsonObject(it.jsonObject - "check_ins") }
        root.with("version", JsonPrimitive(2)).with("entries", JsonArray(entries))
    }

    /** The same collection as the first build wrote it: version 1, start/end windows, no replacement map or reports. */
    private fun versionOne(text: String = encoded()): String = edit(versionTwo(text)) { root ->
        val entries = root.getValue("entries").jsonArray.map { entry ->
            val original = entry.jsonObject.getValue("original").jsonObject
            entry.with("original", JsonObject(original - "availability_overrides"))
        }
        root.with("version", JsonPrimitive(1)).with("entries", JsonArray(entries))
    }

    private val contextPlan = SessionPlan(
        6,
        request(
            mapOf(
                "monday" to listOf(TimeWindow("08:00", durationMinutes = 60), TimeWindow("19:00", durationMinutes = 120)),
                "sunday" to listOf(TimeWindow("23:00", durationMinutes = 90)),
            ),
        ).copy(
            availabilityOverrides = mapOf(
                "2026/10/19" to emptyMap(),
                "2026/10/26" to mapOf("tuesday" to listOf(TimeWindow("20:00", durationMinutes = 60))),
            ),
        ),
        false,
        StudyPlanResponse(
            rowsB, "csv", null, "d.csv",
            AvailabilitySnapshot(
                mapOf("monday" to listOf(TimeWindow("08:00", "09:00", 60), TimeWindow("19:00", "21:00", 120)),
                    "sunday" to listOf(TimeWindow("23:00", "00:30", 90))),
                mapOf("2026/10/19" to emptyMap(), "2026/10/26" to mapOf("tuesday" to listOf(TimeWindow("20:00", "21:00", 60)))),
            ),
        ),
        "d.csv",
    )

    @Test fun versionOneCollectionLoadsWithoutRewriteAndTheNextSaveIsVersionEight() = runTest {
        val legacy = versionOne().encodeToByteArray()
        val bytes = MemoryPlanBytes(legacy.copyOf())
        val first = store(bytes)
        assertEquals(PlanStoreLoad.Loaded(live.copy(inFlightAdjustmentOrdinal = null)), first.load())
        assertEquals(0, bytes.writes)
        assertArrayEquals(legacy, bytes.committed)

        val updated = PlanSnapshot(live.plans + contextPlan)
        assertTrue(first.save(updated))
        val saved = Json.parseToJsonElement(bytes.committed!!.decodeToString()).jsonObject
        assertEquals(JsonPrimitive(8), saved["version"])
        assertEquals(PlanStoreLoad.Loaded(updated), store(bytes).load())
    }

    @Test fun versionTwoCollectionLoadsUnreportedWithoutRewriteAndTheNextSaveIsVersionEight() = runTest {
        val legacy = versionTwo(encoded(PlanSnapshot(live.plans + contextPlan))).encodeToByteArray()
        val bytes = MemoryPlanBytes(legacy.copyOf())
        val first = store(bytes)
        val loaded = first.load() as PlanStoreLoad.Loaded
        assertEquals(PlanSnapshot(live.plans + contextPlan), loaded.snapshot)
        assertTrue(loaded.snapshot.plans.all { it.checkIns.isEmpty() })
        assertEquals(0, bytes.writes)
        assertArrayEquals(legacy, bytes.committed)
        assertEquals(PlanStoreLoad.Loaded(loaded.snapshot), store(bytes).load())
        assertArrayEquals(legacy, bytes.committed)

        val reported = PlanSnapshot(loaded.snapshot.plans.map { plan ->
            if (plan.ordinal == 2) plan.withCheckIn("study-1", StudyCheckIn(StudyCheckInStatus.Done, 100))!! else plan
        })
        assertTrue(first.save(reported))
        val saved = Json.parseToJsonElement(bytes.committed!!.decodeToString()).jsonObject
        assertEquals(JsonPrimitive(8), saved["version"])
        assertEquals(PlanStoreLoad.Loaded(reported), store(bytes).load())
    }

    @Test fun versionThreeCollectionLoadsWithReportsAndNoDraftWithoutRewriteAndTheNextSaveIsVersionEight() = runTest {
        val reportedPlans = PlanSnapshot(live.plans.map { plan ->
            if (plan.ordinal == 2) plan.withCheckIn("study-1", StudyCheckIn(StudyCheckInStatus.Partly, 45))!! else plan
        }, inFlightAdjustmentOrdinal = 2)
        val legacy = versionThree(encoded(reportedPlans)).encodeToByteArray()
        assertTrue(legacy.decodeToString().contains("\"version\":3"))
        val bytes = MemoryPlanBytes(legacy.copyOf())
        val first = store(bytes)
        val loaded = (first.load() as PlanStoreLoad.Loaded).snapshot
        assertNull(loaded.creationDraft)
        assertEquals(StudyCheckIn(StudyCheckInStatus.Partly, 45), loaded.plans[1].checkInFor("study-1"))
        assertEquals(PlanRecovery.ReloadRequired, loaded.plans[1].recovery)
        assertEquals(0, bytes.writes)
        assertArrayEquals(legacy, bytes.committed)

        assertTrue(first.save(loaded))
        val saved = Json.parseToJsonElement(bytes.committed!!.decodeToString()).jsonObject
        assertEquals(JsonPrimitive(8), saved["version"])
        assertFalse("creation_draft" in saved)
        assertEquals(PlanStoreLoad.Loaded(loaded), store(bytes).load())
    }

    // --- Version 6 minutes reports ---

    private val versionSixFixture get() = TestFixtures.versionSixPlanStore()

    private val sixReports = mapOf(
        "study-1" to StudyCheckIn(StudyCheckInStatus.Done, 100),
        "study-2" to StudyCheckIn(StudyCheckInStatus.Partly, 33),
        "study-3" to StudyCheckIn(StudyCheckInStatus.Partly, 99),
        "study-4" to StudyCheckIn(StudyCheckInStatus.Missed, 0),
    )

    @Test fun versionSixStoreConvertsReportsKeepsEverythingElseAndLeavesItsBytesUntilTheNextSave() = runTest {
        val legacy = versionSixFixture.encodeToByteArray()
        val bytes = MemoryPlanBytes(legacy.copyOf())
        val first = store(bytes)
        val loaded = (first.load() as PlanStoreLoad.Loaded).snapshot
        assertEquals(0, bytes.writes)
        assertArrayEquals(legacy, bytes.committed)

        assertEquals(listOf(1, 3, 4), loaded.plans.map { it.ordinal })
        assertEquals(9, loaded.nextOrdinal)
        assertEquals(CreationStep.QUESTIONS, loaded.creationDraft!!.step)
        assertEquals(1, loaded.creationDraft!!.questionIndex)
        val (one, three) = loaded.plans
        assertEquals(sixReports, one.checkIns)
        assertEquals(sixReports, sixReports.keys.associateWith { one.checkInFor(it) })
        assertEquals(mapOf("study-5" to 20), one.legacyReportMinutes)
        assertNull(one.checkInFor("study-5"))
        assertEquals(mapOf("study-2" to setOf("a".repeat(64))), one.keptConflicts)
        assertEquals(mapOf("study-1" to setOf("b".repeat(64), "c".repeat(64))), three.keptConflicts)
        assertEquals(mapOf("study-1" to StudyCheckIn(StudyCheckInStatus.Missed, 0)), three.checkIns)

        assertTrue(first.save(loaded))
        val saved = Json.parseToJsonElement(bytes.committed!!.decodeToString()).jsonObject
        assertEquals(JsonPrimitive(8), saved["version"])
        assertEquals(JsonPrimitive(9), saved["next_plan_ordinal"])
        val reports = saved.getValue("entries").jsonArray[0].jsonObject.getValue("check_ins").jsonObject
        assertEquals(Json.parseToJsonElement("""{"status":"partly","percent":33}"""), reports["study-2"])
        assertEquals(Json.parseToJsonElement("""{"status":"partly","actual_minutes":20}"""), reports["study-5"])
        assertEquals(PlanStoreLoad.Loaded(loaded), store(bytes).load())
    }

    @Test fun versionSixKeepsItsNextOrdinalAcrossADeletion() {
        val loaded = (decode(versionSixFixture) as PlanStoreLoad.Loaded).snapshot
        assertEquals(9, loaded.nextOrdinal)
        val withoutNewest = loaded.copy(plans = loaded.plans.dropLast(1))
        assertEquals(9, withoutNewest.nextOrdinal)
        assertEquals(PlanStoreLoad.Loaded(withoutNewest), decode(encoded(withoutNewest)))
    }

    @Test fun versionSixRejectsPercentsAndMalformedMinutes() {
        val invalid = mapOf(
            "percent" to """{"study-1":{"status":"done","percent":100}}""",
            "done with zero minutes" to """{"study-1":{"status":"done","actual_minutes":0}}""",
            "missed with minutes" to """{"study-4":{"status":"missed","actual_minutes":30}}""",
            "missing minutes" to """{"study-1":{"status":"done"}}""",
        )
        for ((case, raw) in invalid) {
            assertEquals(case, PlanStoreLoad.Failed(PlanLoadFailure.Invalid),
                decode(editEntry(versionSixFixture, 0) { it.with("check_ins", Json.parseToJsonElement(raw)) }))
        }
    }

    @Test fun reportOfAnAbsentRowConvertsWhenItsRowIsShownAgain() {
        val reloaded = (decode(encoded((decode(versionSixFixture) as PlanStoreLoad.Loaded).snapshot)) as PlanStoreLoad.Loaded).snapshot
        val one = reloaded.plans[0]
        assertEquals(mapOf("study-5" to 20), one.legacyReportMinutes)
        assertNull(one.checkInFor("study-5"))

        val restoredRow = ScheduleRow("study-5", "2026/11/02/18/00", "2026/11/02/18/40", "복원")
        val back = one.copy(current = one.current.copy(schedules = one.current.schedules + restoredRow)).withRestoredLegacyReports()
        assertEquals(StudyCheckIn(StudyCheckInStatus.Partly, 50), back.checkInFor("study-5"))
        assertTrue(back.legacyReportMinutes.isEmpty())
        assertEquals(sixReports, back.checkIns - "study-5")
        assertEquals(one, one.withRestoredLegacyReports())

        val saved = (decode(encoded(PlanSnapshot(listOf(back)))) as PlanStoreLoad.Loaded).snapshot.plans.single()
        assertEquals(back, saved)
    }

    @Test fun anotherRowWithAnotherIdNeverInheritsALegacyReport() {
        val one = (decode(versionSixFixture) as PlanStoreLoad.Loaded).snapshot.plans[0]
        val fresh = ScheduleRow("study-6", "2026/11/02/18/00", "2026/11/02/18/40", "새 일정")
        val shown = one.copy(current = one.current.copy(schedules = one.current.schedules + fresh)).withRestoredLegacyReports()
        assertNull(shown.checkInFor("study-6"))
        assertEquals(mapOf("study-5" to 20), shown.legacyReportMinutes)
    }

    @Test fun versionSevenAcceptsALegacyMinutesEntryOnlyForAnAbsentRow() {
        val text = encoded((decode(versionSixFixture) as PlanStoreLoad.Loaded).snapshot)
        assertTrue(decode(text) is PlanStoreLoad.Loaded)
        val shown = editEntry(text, 0) { entry ->
            val reports = entry.getValue("check_ins").jsonObject
            entry.with("check_ins", JsonObject(reports - "study-5" + ("study-4" to Json.parseToJsonElement("""{"status":"partly","actual_minutes":20}"""))))
        }
        assertEquals(PlanStoreLoad.Failed(PlanLoadFailure.Invalid), decode(shown))
    }

    @Test fun legacyVersionsCarryingReportsAreInvalid() {
        val reports = JsonObject(mapOf("study-1" to JsonObject(mapOf("status" to JsonPrimitive("missed"), "actual_minutes" to JsonPrimitive(0)))))
        for ((case, legacy) in mapOf("version 1" to versionOne(), "version 2" to versionTwo())) {
            val corrupted = editEntry(legacy, 1) { it.with("check_ins", reports) }
            assertEquals(case, PlanStoreLoad.Failed(PlanLoadFailure.Invalid), decode(corrupted))
        }
    }

    // --- Study reports ---

    private fun report(status: StudyCheckInStatus, minutes: Int) = StudyCheckIn(status, minutes)

    /** A and B share study IDs; A awaits a reload and keeps a report for a row it no longer shows. */
    private val reported = PlanSnapshot(
        listOf(
            planA.copy(checkIns = mapOf("study-1" to report(StudyCheckInStatus.Partly, 45), "study-9" to report(StudyCheckInStatus.Done, 100))),
            planB.copy(checkIns = mapOf("study-1" to report(StudyCheckInStatus.Missed, 0), "study-2" to report(StudyCheckInStatus.Done, 100))),
            planC,
            planD,
        ),
    )

    @Test fun reportsRoundTripPerPlanWithRecoveryAndHiddenRows() {
        val text = encoded(reported)
        val restored = (decode(text) as PlanStoreLoad.Loaded).snapshot
        assertEquals(reported, restored)
        val (a, b) = restored.plans
        assertEquals(PlanRecovery.ReloadRequired, a.recovery)
        assertEquals("study-2", a.recoveryScheduleId)
        assertEquals(report(StudyCheckInStatus.Partly, 45), a.checkInFor("study-1"))
        assertEquals(report(StudyCheckInStatus.Missed, 0), b.checkInFor("study-1"))
        assertEquals(report(StudyCheckInStatus.Done, 100), a.checkIns["study-9"])
        assertNull(a.checkInFor("study-9"))
        assertEquals(rowsA, a.current.schedules)

        val entries = Json.parseToJsonElement(text).jsonObject.getValue("entries").jsonArray
        assertEquals(
            Json.parseToJsonElement("""{"study-1":{"status":"missed","percent":0},"study-2":{"status":"done","percent":100}}"""),
            entries[1].jsonObject["check_ins"],
        )
        assertEquals(JsonObject(emptyMap()), entries[2].jsonObject["check_ins"])
    }

    @Test fun unresolvedAdjustmentKeepsThePlansReports() {
        val pending = PlanSnapshot(reported.plans, inFlightAdjustmentOrdinal = 2)
        val restored = (decode(encoded(pending)) as PlanStoreLoad.Loaded).snapshot
        assertEquals(PlanRecovery.ReloadRequired, restored.plans[1].recovery)
        assertEquals(reported.plans.map { it.checkIns }, restored.plans.map { it.checkIns })
    }

    @Test fun malformedOrInvalidReportsAreAFailureNotARepair() {
        val text = encoded(reported)
        fun withReports(raw: String) = editEntry(text, 1) { it.with("check_ins", Json.parseToJsonElement(raw)) }
        val invalid = mapOf(
            "external key" to withReports("""{"external-1":{"status":"done","percent":100}}"""),
            "blank key" to withReports("""{" ":{"status":"done","percent":100}}"""),
            "done below 100" to withReports("""{"study-1":{"status":"done","percent":99}}"""),
            "partly zero" to withReports("""{"study-1":{"status":"partly","percent":0}}"""),
            "partly 100" to withReports("""{"study-1":{"status":"partly","percent":100}}"""),
            "partly negative" to withReports("""{"study-1":{"status":"partly","percent":-5}}"""),
            "missed with percent" to withReports("""{"study-1":{"status":"missed","percent":30}}"""),
            "missing percent" to withReports("""{"study-1":{"status":"done"}}"""),
            "done with minutes only" to withReports("""{"study-1":{"status":"done","actual_minutes":20}}"""),
            "percent with minutes" to withReports("""{"study-1":{"status":"partly","percent":40,"actual_minutes":20}}"""),
            "minutes for a shown row" to withReports("""{"study-1":{"status":"partly","actual_minutes":20}}"""),
            "minutes of zero" to withReports("""{"study-9":{"status":"partly","actual_minutes":0}}"""),
            "missing reports" to editEntry(text, 1) { JsonObject(it - "check_ins") },
            "null reports" to editEntry(text, 1) { it.with("check_ins", JsonNull) },
        )
        for ((case, corrupted) in invalid) {
            assertEquals(case, PlanStoreLoad.Failed(PlanLoadFailure.Invalid), decode(corrupted))
        }
        val malformed = mapOf(
            "unknown status" to withReports("""{"study-1":{"status":"skipped","percent":0}}"""),
            "fractional percent" to withReports("""{"study-1":{"status":"partly","percent":1.5}}"""),
            "overflowing percent" to withReports("""{"study-1":{"status":"done","percent":2147483648}}"""),
            "unknown report field" to withReports("""{"study-1":{"status":"done","percent":100,"mastery":1}}"""),
            "report list" to editEntry(text, 1) { it.with("check_ins", JsonArray(emptyList())) },
        )
        for ((case, corrupted) in malformed) {
            assertEquals(case, PlanStoreLoad.Failed(PlanLoadFailure.Malformed), decode(corrupted))
        }
    }

    @Test fun overnightExtraAndEmptyWeekContextsRoundTrip() {
        val restored = (decode(encoded(PlanSnapshot(listOf(contextPlan)))) as PlanStoreLoad.Loaded).snapshot.plans.single()
        assertEquals(contextPlan, restored)
        assertEquals(emptyMap<String, List<TimeWindow>>(), restored.original.availabilityOverrides.getValue("2026/10/19"))
        assertEquals(2, restored.original.weeklyAvailability.getValue("monday").size)
    }

    @Test fun contextsTheServerWouldRejectAreInvalid() {
        val text = encoded(PlanSnapshot(listOf(contextPlan)))
        val overlapping = JsonObject(mapOf("monday" to JsonArray(listOf(
            JsonObject(mapOf("start" to JsonPrimitive("23:00"), "duration_minutes" to JsonPrimitive(90))))),
            "tuesday" to JsonArray(listOf(
                JsonObject(mapOf("start" to JsonPrimitive("00:15"), "duration_minutes" to JsonPrimitive(60)))))))
        val cases = mapOf(
            "next-day overlap" to editEntry(text, 0) { it.withOriginal("weekly_availability", overlapping) },
            "non-Monday week" to editEntry(text, 0) {
                it.withOriginal("availability_overrides", JsonObject(mapOf("2026/10/20" to JsonObject(emptyMap()))))
            },
            "duration in version 1" to versionOne(text),
            "replacement weeks in version 1" to edit(versionOne()) { root ->
                val entries = root.getValue("entries").jsonArray.toMutableList()
                entries[0] = entries[0].jsonObject.withOriginal("availability_overrides", JsonObject(mapOf("2026/10/19" to JsonObject(emptyMap()))))
                root.with("entries", JsonArray(entries))
            },
        )
        for ((case, corrupted) in cases) {
            assertEquals(case, PlanStoreLoad.Failed(PlanLoadFailure.Invalid), decode(corrupted))
        }
    }

    // --- Version 8 progress and history fields ---

    private val record = ReassessmentRecord(
        date = LocalDate.of(2026, 11, 20),
        correct = 1,
        total = 3,
        topics = listOf(
            ReassessmentTopicScore("스프레드시트 함수", beforePercent = null, afterPercent = 40),
            ReassessmentTopicScore("차트", beforePercent = 20, afterPercent = 60),
        ),
        answers = listOf(
            ReassessmentRecordAnswer(7, "합계를 구하는 함수는?", linkedMapOf("D" to "=SUM", "A" to "=COUNT", "C" to "=AVERAGE", "B" to "=MAX"),
                "D", "D", ReassessmentResult.CORRECT, "스프레드시트 함수", 2.0, "SUM은 합계를 구합니다."),
            ReassessmentRecordAnswer(8, "막대 차트의 용도는?", linkedMapOf("A" to "비교", "B" to "추세"),
                "B", "A", ReassessmentResult.WRONG, "차트", 1.5, "막대는 값을 비교합니다."),
            ReassessmentRecordAnswer(9, "새 문항", linkedMapOf("A" to "가", "B" to "나"),
                UNKNOWN_KEY, "B", ReassessmentResult.UNKNOWN, "차트", 1.0, ""),
        ),
    )

    private val progressPlan = planB.copy(
        carriedWork = mapOf("study-7" to CarriedWork("이어서 공부할 주제", 25)),
        followUps = mapOf(
            "study-2" to FollowUpLink("study-1", 30),
            "study-9" to FollowUpLink("study-1", 15, FollowUpPending.ADD),
            "study-3" to FollowUpLink("study-2", 10, FollowUpPending.DELETE),
        ),
        reassessments = listOf(record, record.copy(date = LocalDate.of(2026, 11, 27))),
    )
    private val progressSnapshot = PlanSnapshot(listOf(planA, progressPlan, planC))

    private fun progressEntry(change: (JsonObject) -> JsonObject) = editEntry(encoded(progressSnapshot), 1, change)

    @Test fun progressAndHistoryRoundTripWithOptionOrderAndPendingLinks() {
        val text = encoded(progressSnapshot)
        val restored = (decode(text) as PlanStoreLoad.Loaded).snapshot
        assertEquals(progressSnapshot, restored)
        val plan = restored.plans[1]
        assertEquals(listOf("D", "A", "C", "B"), plan.reassessments[0].answers[0].options.keys.toList())
        assertEquals("스프레드시트 함수", plan.reassessments[1].topics[0].topic)
        assertEquals(FollowUpPending.ADD, plan.followUps.getValue("study-9").pending)
        assertEquals(FollowUpPending.DELETE, plan.followUps.getValue("study-3").pending)
        // A link whose follower is not a current row is kept as saved.
        assertFalse(plan.isStudy("study-9"))
        val entry = Json.parseToJsonElement(text).jsonObject.getValue("entries").jsonArray[1].jsonObject
        assertEquals(Json.parseToJsonElement("""{"source":"study-1","minutes":30}"""), entry.getValue("follow_ups").jsonObject["study-2"])
        assertEquals(Json.parseToJsonElement("""{"source":"study-1","minutes":15,"pending":"add"}"""), entry.getValue("follow_ups").jsonObject["study-9"])
        assertEquals(Json.parseToJsonElement("""{"topic":"이어서 공부할 주제","minutes":25}"""), entry.getValue("carried_work").jsonObject["study-7"])
        assertEquals(JsonPrimitive("2026-11-20"), entry.getValue("reassessments").jsonArray[0].jsonObject["date"])
        assertNull(entry.getValue("reassessments").jsonArray[0].jsonObject.getValue("topics").jsonArray[0].jsonObject["before_percent"])
        assertEquals(PlanStoreLoad.Loaded(progressSnapshot), decode(encoded(restored)))
    }

    @Test fun everyEntryWritesTheThreeFieldsEvenWhenEmpty() {
        for (entry in Json.parseToJsonElement(encoded()).jsonObject.getValue("entries").jsonArray) {
            assertEquals(JsonObject(emptyMap()), entry.jsonObject["follow_ups"])
            assertEquals(JsonObject(emptyMap()), entry.jsonObject["carried_work"])
            assertEquals(JsonArray(emptyList()), entry.jsonObject["reassessments"])
        }
    }

    @Test fun versionSevenStoreLoadsWithoutProgressDataAndTheNextSaveWritesVersionEight() = runTest {
        val legacy = TestFixtures.versionSevenPlanStore().encodeToByteArray()
        val bytes = MemoryPlanBytes(legacy.copyOf())
        val first = store(bytes)
        val loaded = (first.load() as PlanStoreLoad.Loaded).snapshot
        assertEquals(0, bytes.writes)
        assertArrayEquals(legacy, bytes.committed)
        assertEquals(listOf(1, 3, 4), loaded.plans.map { it.ordinal })
        assertEquals("자격증 대비", loaded.plans[0].name)
        assertEquals(9, loaded.nextOrdinal)
        assertTrue(loaded.plans.all { it.carriedWork.isEmpty() && it.followUps.isEmpty() && it.reassessments.isEmpty() })
        assertEquals(StudyCheckIn(StudyCheckInStatus.Done, 100), loaded.plans[0].checkInFor("study-1"))
        assertEquals(mapOf("study-5" to 20), loaded.plans[0].legacyReportMinutes)
        assertEquals(setOf("study-2"), loaded.plans[0].keptConflicts.keys)

        assertTrue(first.save(loaded))
        val saved = Json.parseToJsonElement(bytes.committed!!.decodeToString()).jsonObject
        assertEquals(JsonPrimitive(8), saved["version"])
        assertTrue(saved.getValue("entries").jsonArray.all { it.jsonObject["follow_ups"] == JsonObject(emptyMap()) })
        assertEquals(PlanStoreLoad.Loaded(loaded), store(bytes).load())
    }

    @Test fun versionSixStoreLoadsWithoutProgressDataAndKeepsItsBytes() = runTest {
        val legacy = versionSixFixture.encodeToByteArray()
        val bytes = MemoryPlanBytes(legacy.copyOf())
        val loaded = (store(bytes).load() as PlanStoreLoad.Loaded).snapshot
        assertEquals(0, bytes.writes)
        assertArrayEquals(legacy, bytes.committed)
        assertTrue(loaded.plans.all { it.carriedWork.isEmpty() && it.followUps.isEmpty() && it.reassessments.isEmpty() })
    }

    @Test fun progressFieldsAreRejectedBeforeVersionEightAndRequiredFromIt() {
        val fixture = TestFixtures.versionSevenPlanStore()
        assertTrue(decode(fixture) is PlanStoreLoad.Loaded)
        val withFields = mapOf(
            "follow_ups" to Json.parseToJsonElement("""{"study-2":{"source":"study-1","minutes":30}}"""),
            "carried_work" to Json.parseToJsonElement("""{"study-7":{"topic":"주제","minutes":25}}"""),
            "reassessments" to JsonArray(emptyList()),
        )
        for ((key, value) in withFields) {
            assertEquals(key, PlanStoreLoad.Failed(PlanLoadFailure.Invalid), decode(editEntry(fixture, 0) { it.with(key, value) }))
        }
        val current = encoded()
        for (key in withFields.keys) {
            assertEquals("missing $key", PlanStoreLoad.Failed(PlanLoadFailure.Invalid), decode(editEntry(current, 0) { JsonObject(it - key) }))
            assertEquals("null $key", PlanStoreLoad.Failed(PlanLoadFailure.Invalid), decode(editEntry(current, 0) { it.with(key, JsonNull) }))
        }
    }

    private fun JsonObject.withFollowUps(raw: String) = with("follow_ups", Json.parseToJsonElement(raw))
    private fun JsonObject.withCarried(raw: String) = with("carried_work", Json.parseToJsonElement(raw))

    private fun JsonObject.withRecord(change: (JsonObject) -> JsonObject): JsonObject {
        val records = getValue("reassessments").jsonArray.toMutableList()
        records[0] = change(records[0].jsonObject)
        return with("reassessments", JsonArray(records))
    }

    private fun JsonObject.withAnswer(index: Int, change: (JsonObject) -> JsonObject): JsonObject = withRecord { r ->
        val answers = r.getValue("answers").jsonArray.toMutableList()
        answers[index] = change(answers[index].jsonObject)
        r.with("answers", JsonArray(answers))
    }

    @Test fun invalidProgressDataIsRejectedWithoutRepair() {
        val invalid = mapOf(
            "link source equals follower" to progressEntry { it.withFollowUps("""{"study-2":{"source":"study-2","minutes":30}}""") },
            "link with zero minutes" to progressEntry { it.withFollowUps("""{"study-2":{"source":"study-1","minutes":0}}""") },
            "link with negative minutes" to progressEntry { it.withFollowUps("""{"study-2":{"source":"study-1","minutes":-5}}""") },
            "unknown pending value" to progressEntry { it.withFollowUps("""{"study-2":{"source":"study-1","minutes":30,"pending":"confirmed"}}""") },
            "link follower is an external event" to progressEntry { it.withFollowUps("""{"external-1":{"source":"study-1","minutes":30}}""") },
            "link source is an external event" to progressEntry { it.withFollowUps("""{"study-2":{"source":"external-1","minutes":30}}""") },
            "link source is blank" to progressEntry { it.withFollowUps("""{"study-2":{"source":"","minutes":30}}""") },
            "carried work with an external ID" to progressEntry { it.withCarried("""{"external-1":{"topic":"주제","minutes":25}}""") },
            "carried work with zero minutes" to progressEntry { it.withCarried("""{"study-7":{"topic":"주제","minutes":0}}""") },
            "stored score above the answers" to progressEntry { it.withRecord { r -> r.with("correct", JsonPrimitive(2)) } },
            "stored total below the answers" to progressEntry { it.withRecord { r -> r.with("total", JsonPrimitive(2)) } },
            "unparsable date" to progressEntry { it.withRecord { r -> r.with("date", JsonPrimitive("2026-02-30")) } },
            "wire date format" to progressEntry { it.withRecord { r -> r.with("date", JsonPrimitive("2026/11/20")) } },
            "result disagrees with the choice" to progressEntry { it.withAnswer(0) { a -> a.with("result", JsonPrimitive("wrong")) } },
            "wrong choice marked correct" to progressEntry { it.withAnswer(1) { a -> a.with("result", JsonPrimitive("correct")) } },
            "unknown choice marked wrong" to progressEntry { it.withAnswer(2) { a -> a.with("result", JsonPrimitive("wrong")) } },
            "unrecognised result" to progressEntry { it.withAnswer(0) { a -> a.with("result", JsonPrimitive("right")) } },
            "chosen key is not an option" to progressEntry { it.withAnswer(1) { a -> a.with("chosen", JsonPrimitive("Z")) } },
            "correct answer is not an option" to progressEntry { it.withAnswer(1) { a -> a.with("correct_answer", JsonPrimitive("Z")) } },
            "percent above 100" to progressEntry { it.withRecord { r ->
                r.with("topics", Json.parseToJsonElement("""[{"topic":"차트","after_percent":101}]"""))
            } },
        )
        for ((case, corrupted) in invalid) {
            assertEquals(case, PlanStoreLoad.Failed(PlanLoadFailure.Invalid), decode(corrupted))
        }
        assertTrue(decode(encoded(progressSnapshot)) is PlanStoreLoad.Loaded)
    }

    @Test fun invalidProgressDataKeepsItsBytesAndRefusesSaving() = runTest {
        val saved = progressEntry { it.withFollowUps("""{"study-2":{"source":"study-2","minutes":30}}""") }.encodeToByteArray()
        val bytes = MemoryPlanBytes(saved.copyOf())
        val store = store(bytes)
        assertEquals(PlanStoreLoad.Failed(PlanLoadFailure.Invalid), store.load())
        assertFalse(store.save(progressSnapshot))
        assertEquals(0, bytes.writes)
        assertArrayEquals(saved, bytes.committed)
    }

    @Test fun failedWriteKeepsTheEarlierFileAndALaterSaveWritesProgressAndHistory() = runTest {
        val bytes = MemoryPlanBytes()
        val store = store(bytes)
        store.load()
        assertTrue(store.save(live))
        val committed = bytes.committed
        bytes.failWrites = true
        assertFalse(store.save(progressSnapshot))
        assertArrayEquals(committed, bytes.committed)
        assertEquals(PlanStoreLoad.Loaded(live), store(bytes).load())

        bytes.failWrites = false
        assertTrue(store.save(progressSnapshot))
        assertEquals(PlanStoreLoad.Loaded(progressSnapshot), store(bytes).load())
    }
}
