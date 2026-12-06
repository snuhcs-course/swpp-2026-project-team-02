package com.swpp.licenseplanner.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class AssessmentGroup(
    @SerialName("anchor_id") val anchorId: Int,
    @SerialName("easier_id") val easierId: Int,
    @SerialName("harder_id") val harderId: Int,
)

@Serializable
data class AssessmentAttempt(
    val mode: String,
    val groups: List<AssessmentGroup>,
    @SerialName("attempt_token") val token: String? = null,
) {
    fun validFor(questions: List<Question>, requireToken: Boolean = false): Boolean {
        if (requireToken && token.isNullOrBlank()) return false
        val ids = questions.map { it.id }.toSet()
        return when (mode) {
            "fixed" -> groups.isEmpty()
            "adaptive" -> {
                val references = groups.flatMap { listOf(it.anchorId, it.easierId, it.harderId) }
                groups.isNotEmpty() && references.size == ids.size && references.toSet() == ids
            }
            else -> false
        }
    }

    fun baseline(questions: List<Question>): List<Question> = if (mode == "adaptive") {
        val byId = questions.associateBy { it.id }
        groups.mapNotNull { byId[it.anchorId] }
    } else questions

    fun presented(questions: List<Question>, answers: Map<Int, String>): List<Question> {
        if (mode != "adaptive") return questions
        val byId = questions.associateBy { it.id }
        val anchors = baseline(questions)
        if (anchors.any { it.id !in answers }) return anchors
        return anchors + groups.mapNotNull { group ->
            val anchor = byId.getValue(group.anchorId)
            byId[if (Scoring.isCorrect(anchor, answers[anchor.id])) group.harderId else group.easierId]
        }
    }
}
