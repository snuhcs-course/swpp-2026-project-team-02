package com.swpp.licenseplanner.data.model

import com.swpp.licenseplanner.domain.PlanGrouping
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Optional, versioned evidence. Unknown versions fall back to the legacy summary. */
@Serializable
data class AllocationExplanation(
    val version: Int = 0,
    val kind: String = "",
    @SerialName("reason_source") val reasonSource: String = "",
    val scope: String = "",
    @SerialName("scope_note") val scopeNote: String = "",
    @SerialName("before_total_minutes") val beforeTotalMinutes: Long? = null,
    @SerialName("after_total_minutes") val afterTotalMinutes: Long = -1,
    val topics: List<AllocationTopicExplanation> = emptyList(),
    val constraints: List<String> = emptyList(),
) {
    fun validFor(after: List<ScheduleRow>, before: List<ScheduleRow>? = null): Boolean {
        if (version != 1 || reasonSource != "verified_rules" || scope != "all_study_schedules" ||
            kind !in setOf("generation", "reassessment", "remaining_replan", "exam_change", "study_time_change", "batch_edit") ||
            topics.isEmpty() || topics.map { it.topic }.toSet().size != topics.size) return false
        if (kind == "generation" && before?.isNotEmpty() == true) return false
        if (kind != "generation" && (beforeTotalMinutes == null || beforeTotalMinutes < 0)) return false
        if (scopeNote.isBlank() || constraints.any(String::isBlank)) return false
        val current = PlanGrouping.topicTotals(after).associate { it.topic to it.minutes }
        val previous = before?.let { PlanGrouping.topicTotals(it).associate { row -> row.topic to row.minutes } }
        if (!topics.map { it.topic }.containsAll(current.keys + previous.orEmpty().keys)) return false
        if (topics.any { row ->
            row.topic.isBlank() || row.afterMinutes < 0 || row.afterMinutes != (current[row.topic] ?: 0L) ||
                row.reasons.isEmpty() || row.reasons.any(String::isBlank) ||
                row.diagnosticPercent?.let { !it.isFinite() || it !in 0.0..100.0 } == true ||
                row.completedMinutes?.let { it < 0 } == true || row.remainingMinutes?.let { it < 0 } == true ||
                if (kind == "generation") row.beforeMinutes != null || row.deltaMinutes != null
                else row.beforeMinutes == null || row.beforeMinutes < 0 || row.deltaMinutes != row.afterMinutes - row.beforeMinutes ||
                    (previous != null && row.beforeMinutes != (previous[row.topic] ?: 0L))
        }) return false
        // Checked sums avoid trusting an overflowing/mismatched optional explanation.
        val afterSum = runCatching { topics.fold(0L) { sum, row -> Math.addExact(sum, row.afterMinutes) } }.getOrNull()
        if (afterSum != afterTotalMinutes || afterSum != current.values.sum()) return false
        return if (kind == "generation") beforeTotalMinutes == null
        else runCatching { topics.fold(0L) { sum, row -> Math.addExact(sum, row.beforeMinutes!!) } }.getOrNull() == beforeTotalMinutes
    }
}

@Serializable
data class AllocationTopicExplanation(
    val topic: String = "",
    @SerialName("before_minutes") val beforeMinutes: Long? = null,
    @SerialName("after_minutes") val afterMinutes: Long = -1,
    @SerialName("delta_minutes") val deltaMinutes: Long? = null,
    @SerialName("diagnostic_percent") val diagnosticPercent: Double? = null,
    @SerialName("completed_minutes") val completedMinutes: Long? = null,
    @SerialName("remaining_minutes") val remainingMinutes: Long? = null,
    val reasons: List<String> = emptyList(),
)

/** The same comment popup can display structured evidence and still read old server responses. */
fun allocationComment(summary: String?, explanation: AllocationExplanation?, after: List<ScheduleRow>,
    before: List<ScheduleRow>? = null): String? {
    val accepted = explanation?.takeIf { it.validFor(after, before) } ?: return summary
    val details = buildList {
        summary?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
        add("주제별 시간 배정 근거\n${accepted.scopeNote}")
        add(if (accepted.beforeTotalMinutes == null) "전체 새 배정 ${accepted.afterTotalMinutes}분"
            else "전체 배정 ${accepted.beforeTotalMinutes}분 → ${accepted.afterTotalMinutes}분")
        accepted.topics.forEach { topic ->
            val allocation = if (topic.beforeMinutes == null) "새 배정 ${topic.afterMinutes}분" else {
                val change = when {
                    topic.deltaMinutes!! > 0 -> "+${topic.deltaMinutes}분"
                    topic.deltaMinutes < 0 -> "${topic.deltaMinutes}분"
                    else -> "변화 없음"
                }
                "${topic.beforeMinutes}분 → ${topic.afterMinutes}분 ($change)"
            }
            add("${topic.topic} · $allocation\n" + topic.reasons.joinToString("\n") { "• $it" })
        }
        if (accepted.constraints.isNotEmpty()) add("배치 조건\n" + accepted.constraints.joinToString("\n") { "• $it" })
    }
    return details.joinToString("\n\n")
}
