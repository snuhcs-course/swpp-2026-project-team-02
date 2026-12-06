package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.data.model.QuestionBankResponse
import com.swpp.licenseplanner.domain.Question
import com.swpp.licenseplanner.domain.AssessmentAttempt
import com.swpp.licenseplanner.domain.UNKNOWN_KEY
import com.swpp.licenseplanner.domain.UNKNOWN_LABEL
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

class InvalidQuestionDataException(message: String) : Exception(message)

/** Decodes and validates the public question response. */
object QuestionAdapter {
    /** @throws InvalidQuestionDataException for malformed JSON or data that breaks the question rules. */
    fun parse(body: String, expectedCertificationId: String): List<Question> {
        val response = try {
            val element = ApiJson.parseToJsonElement(body)
            checkJsonTypes(element)
            ApiJson.decodeFromJsonElement(QuestionBankResponse.serializer(), element)
        } catch (error: SerializationException) {
            throw InvalidQuestionDataException("question response could not be parsed: ${error.message}")
        } catch (error: IllegalArgumentException) {
            throw InvalidQuestionDataException("question response could not be parsed: ${error.message}")
        }
        return validate(response, expectedCertificationId)
    }

    /**
     * kotlinx.serialization coerces quoted numbers (`"1"`) into numeric fields; the backend
     * requires real JSON types, so check them on the tree before decoding.
     */
    private fun checkJsonTypes(element: JsonElement) {
        fun invalid(message: String): Nothing = throw InvalidQuestionDataException(message)
        fun JsonElement?.isString() = this is JsonPrimitive && isString
        fun JsonElement?.isNumber() = this is JsonPrimitive && !isString && content != "null" &&
            content != "true" && content != "false"
        val root = element as? JsonObject ?: invalid("response must be an object")
        if (!root["certification_id"].isString()) invalid("certification_id must be a string")
        val questions = root["questions"] as? JsonArray ?: invalid("questions must be an array")
        for (item in questions) {
            val question = item as? JsonObject ?: invalid("each question must be an object")
            val id = question["id"]
            if (!id.isNumber() || (id as JsonPrimitive).content.toIntOrNull() == null) invalid("id must be an integer")
            if (!question["prompt"].isString()) invalid("prompt must be a string")
            val choices = question["choices"] as? JsonObject ?: invalid("choices must be an object")
            if (!choices.values.all { it.isString() }) invalid("choice labels must be strings")
            if (!question["correct_answer"].isString()) invalid("correct_answer must be a string")
            if (!question["possible_score"].isNumber()) invalid("possible_score must be a number")
            question["source"]?.let { if (!it.isString()) invalid("source must be a string") }
        }
    }

    fun validate(response: QuestionBankResponse, expectedCertificationId: String): List<Question> {
        fun invalid(message: String): Nothing = throw InvalidQuestionDataException(message)
        if (response.certificationId != expectedCertificationId) invalid("certification_id does not match")
        if (response.questions.isEmpty()) invalid("questions is empty")
        val seen = HashSet<Int>()
        val questions = response.questions.map { dto ->
            if (dto.id < 1) invalid("question id must be positive: ${dto.id}")
            if (!seen.add(dto.id)) invalid("duplicate question id: ${dto.id}")
            if (dto.prompt.isBlank()) invalid("prompt is blank for id ${dto.id}")
            if (dto.choices.isEmpty() || dto.choices.any { (key, label) -> key.isBlank() || label.isBlank() }) {
                invalid("choices are invalid for id ${dto.id}")
            }
            if (dto.choices.keys.count { it != UNKNOWN_KEY } < 2) invalid("fewer than two normal choices for id ${dto.id}")
            if (dto.correctAnswer !in dto.choices) invalid("correct_answer is not a choice for id ${dto.id}")
            if (dto.correctAnswer == UNKNOWN_KEY) invalid("correct_answer uses the reserved UNKNOWN key for id ${dto.id}")
            dto.choices[UNKNOWN_KEY]?.let { label ->
                if (label != UNKNOWN_LABEL) invalid("choice UNKNOWN conflicts with the reserved label for id ${dto.id}")
            }
            if (!dto.possibleScore.isFinite() || dto.possibleScore <= 0) invalid("possible_score must be positive for id ${dto.id}")
            Question(dto.id, dto.prompt, LinkedHashMap(dto.choices), dto.correctAnswer, dto.possibleScore, dto.source)
        }
        if (!questions.sumOf { it.possibleScore }.isFinite()) invalid("total possible_score is not finite")
        return questions
    }

    fun attempt(body: String, questions: List<Question>, requireToken: Boolean = false): AssessmentAttempt? {
        val root = try { ApiJson.parseToJsonElement(body) as JsonObject } catch (_: Exception) {
            throw InvalidQuestionDataException("invalid response")
        }
        val element = root["attempt"] ?: return null
        try {
            val obj = element as? JsonObject ?: throw IllegalArgumentException()
            val mode = obj["mode"] as? JsonPrimitive ?: throw IllegalArgumentException()
            if (!mode.isString || obj["groups"] !is JsonArray) throw IllegalArgumentException()
            for (group in obj["groups"] as JsonArray) {
                val values = group as? JsonObject ?: throw IllegalArgumentException()
                for (key in listOf("anchor_id", "easier_id", "harder_id")) {
                    val value = values[key] as? JsonPrimitive ?: throw IllegalArgumentException()
                    if (value.isString || value.content.toIntOrNull()?.let { it > 0 } != true) throw IllegalArgumentException()
                }
            }
            obj["attempt_token"]?.let { if (it !is JsonPrimitive || !it.isString) throw IllegalArgumentException() }
            val attempt = ApiJson.decodeFromJsonElement(AssessmentAttempt.serializer(), element)
            if (!attempt.validFor(questions, requireToken)) throw IllegalArgumentException()
            return attempt
        } catch (_: Exception) {
            throw InvalidQuestionDataException("invalid attempt metadata")
        }
    }
}
