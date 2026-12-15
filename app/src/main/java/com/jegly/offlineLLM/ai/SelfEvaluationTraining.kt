package com.jegly.offlineLLM.ai

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID

@Serializable
data class SelfEvaluationTrainingConfig(
    val questionGeneratorModelId: Long = -1L,
    val targetModelId: Long = -1L,
    val judgeModelId: Long = -1L,
    val topic: String = "General knowledge",
    val difficulty: String = "Intermediate",
    val questionFormat: String = "Open-ended",
    val questionCount: Int = 5,
    /** Zero means keep retrying until the question passes or the user stops the session. */
    val maxAttemptsPerQuestion: Int = 0,
    val gradingStrictness: String = "Balanced",
    val temperature: Float = 0.7f,
    val customInstructions: String = "",
)

@Serializable
data class GeneratedSelfEvaluationQuestion(
    val id: String = UUID.randomUUID().toString(),
    val question: String,
    val referenceAnswer: String,
    val rubric: String,
)

@Serializable
data class SelfEvaluationGrade(
    val correct: Boolean,
    val score: Int,
    val feedback: String,
    val correction: String,
)

@Serializable
data class SelfEvaluationAttempt(
    val number: Int,
    val answer: String,
    val correct: Boolean,
    val score: Int,
    val feedback: String,
    val correction: String,
    val createdAt: Long = System.currentTimeMillis(),
)

@Serializable
data class SelfEvaluationRecord(
    val id: String = UUID.randomUUID().toString(),
    val question: String,
    val referenceAnswer: String,
    val rubric: String,
    val targetModelName: String,
    val judgeModelName: String,
    val topic: String,
    val attempts: List<SelfEvaluationAttempt>,
    val passed: Boolean,
    val completedAt: Long = System.currentTimeMillis(),
)

@Serializable
data class SelfEvaluationSessionCheckpoint(
    val completedQuestions: Int = 0,
    val currentQuestion: GeneratedSelfEvaluationQuestion? = null,
    val currentAttempts: List<SelfEvaluationAttempt> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis(),
)

object SelfEvaluationTrainingPolicy {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encodeConfig(config: SelfEvaluationTrainingConfig): String =
        json.encodeToString(config)

    fun decodeConfig(raw: String): SelfEvaluationTrainingConfig =
        json.decodeFromString(raw)

    fun parseQuestion(raw: String): GeneratedSelfEvaluationQuestion {
        val objectValue = parseObject(raw)
        val question = value(objectValue, "question")
        val answer = value(objectValue, "reference_answer")
            .ifBlank { value(objectValue, "referenceAnswer") }
            .ifBlank { value(objectValue, "answer") }
        val rubric = value(objectValue, "rubric").ifBlank {
            "Accept answers that communicate the reference answer accurately."
        }
        require(question.isNotBlank()) { "The question generator returned an empty question." }
        require(answer.isNotBlank()) { "The question generator did not provide a reference answer." }
        require(question.length <= 4_000) { "The generated question is too long." }
        require(answer.length <= 4_000) { "The generated reference answer is too long." }
        require(rubric.length <= 4_000) { "The generated grading rubric is too long." }
        return GeneratedSelfEvaluationQuestion(
            question = question,
            referenceAnswer = answer,
            rubric = rubric,
        )
    }

    fun parseGrade(raw: String): SelfEvaluationGrade {
        val objectValue = parseObject(raw)
        val correct = objectValue["correct"]?.let {
            runCatching { it.jsonPrimitive.booleanOrNull }.getOrNull()
        } ?: throw IllegalArgumentException("The judge response is missing a boolean 'correct' field.")
        val score = objectValue["score"]?.let {
            runCatching { it.jsonPrimitive.intOrNull }.getOrNull()
        }?.coerceIn(0, 100) ?: if (correct) 100 else 0
        val feedback = value(objectValue, "feedback")
        val correction = value(objectValue, "correct_answer").ifBlank {
            value(objectValue, "correction")
        }
        require(feedback.isNotBlank()) { "The judge response is missing feedback." }
        return SelfEvaluationGrade(
            correct = correct,
            score = score,
            feedback = feedback.take(4_000),
            correction = correction.take(4_000),
        )
    }

    fun validate(config: SelfEvaluationTrainingConfig) {
        require(config.topic.isNotBlank()) { "Enter a topic for the question generator." }
        require(config.topic.length <= 120) { "Topic must be 120 characters or fewer." }
        require(config.questionCount in 1..50) { "Question count must be between 1 and 50." }
        require(config.maxAttemptsPerQuestion in 0..100) {
            "Maximum attempts must be between 0 and 100. Use 0 for unlimited retries."
        }
        require(config.temperature.isFinite() && config.temperature in 0.1f..1.5f) {
            "Temperature must be between 0.1 and 1.5."
        }
        require(config.customInstructions.length <= 2_000) {
            "Additional instructions must be 2,000 characters or fewer."
        }
        require(config.difficulty in setOf("Beginner", "Intermediate", "Advanced", "Expert")) {
            "Choose a supported difficulty."
        }
        require(config.questionFormat in setOf("Open-ended", "Short answer", "Reasoning")) {
            "Choose a supported question format."
        }
        require(config.gradingStrictness in setOf("Lenient", "Balanced", "Strict")) {
            "Choose a supported grading strictness."
        }
        require(config.questionGeneratorModelId > 0L) { "Choose a question-generator model." }
        require(config.targetModelId > 0L) { "Choose the model to evaluate." }
        require(config.judgeModelId > 0L) { "Choose a judge model." }
    }

    private fun parseObject(raw: String): JsonObject {
        require(raw.length <= 32_000) { "The model response is too large to parse." }
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        require(start >= 0 && end > start) { "The model did not return a JSON object." }
        return json.parseToJsonElement(raw.substring(start, end + 1)).jsonObject
    }

    private fun value(objectValue: JsonObject, key: String): String =
        runCatching { objectValue[key]?.jsonPrimitive?.contentOrNull?.trim().orEmpty() }
            .getOrDefault("")
}
