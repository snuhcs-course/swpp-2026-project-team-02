package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.data.model.*
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class AllocationExplanationTest {
    private val cases = ApiJson.parseToJsonElement(javaClass.getResource("/allocation_explanation_examples.json")!!.readText()).jsonArray
    private fun rows(item: JsonElement, key: String) = ApiJson.decodeFromJsonElement(ListSerializer(ScheduleRow.serializer()), item.jsonObject.getValue(key))
    private fun evidence(item: JsonElement) = ApiJson.decodeFromJsonElement(AllocationExplanation.serializer(), item.jsonObject.getValue("explanation"))

    @Test fun pythonProducedEvidenceMatchesAndroidScheduleTotalsAndFormatsReasons() {
        cases.forEach { item ->
            val explanation = evidence(item)
            val before = rows(item, "before")
            val after = rows(item, "after")
            assertTrue(explanation.validFor(after, before))
            val text = allocationComment("요약", explanation, after, before)!!
            assertTrue(text.contains("회계원리"))
            assertTrue(text.contains(explanation.topics.single().reasons.first()))
            if (explanation.kind != "generation") assertTrue(text.contains("60분 → 90분 (+30분)"))
            val response = StudyPlanResponse(after, agentSummary = "요약", allocationExplanation = explanation)
            val restored = ApiJson.decodeFromString(StudyPlanResponse.serializer(), ApiJson.encodeToString(StudyPlanResponse.serializer(), response))
            assertEquals(response.commentSummary, restored.commentSummary)
        }
    }

    @Test fun invalidOptionalEvidenceFallsBackToSummary() {
        val item = cases.last()
        val good = evidence(item)
        val before = rows(item, "before")
        val after = rows(item, "after")
        val topic = good.topics.single()
        val invalid = listOf(
            good.copy(version = 2), good.copy(afterTotalMinutes = 1), good.copy(beforeTotalMinutes = 1),
            good.copy(topics = emptyList()), good.copy(topics = listOf(topic, topic)),
            good.copy(topics = listOf(topic.copy(deltaMinutes = 0))),
            good.copy(topics = listOf(topic.copy(diagnosticPercent = 101.0))),
            good.copy(topics = listOf(topic.copy(reasons = emptyList()))),
            good.copy(topics = listOf(topic.copy(beforeMinutes = 0, deltaMinutes = 90)), beforeTotalMinutes = 0)
        )
        invalid.forEach { assertEquals("기존 요약", allocationComment("기존 요약", it, after, before)) }
        assertFalse(good.validFor(after + ScheduleRow("study-3", "2026/12/14/18/00", "2026/12/14/19/00", "다른 주제"), before))
    }

    @Test fun oldResponsesAndAbsentCommentRemainCompatible() {
        val old = ApiJson.decodeFromString(StudyPlanResponse.serializer(), """{"schedules":[],"agent_summary":"기존 요약"}""")
        assertEquals("기존 요약", old.commentSummary)
        assertNull(StudyPlanResponse(emptyList()).commentSummary)
        assertEquals(" ", allocationComment(" ", null, emptyList()))
    }
}
