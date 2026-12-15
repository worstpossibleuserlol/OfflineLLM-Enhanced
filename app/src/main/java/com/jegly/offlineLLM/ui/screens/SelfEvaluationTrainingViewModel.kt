package com.jegly.offlineLLM.ui.screens

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jegly.offlineLLM.ai.GeneratedSelfEvaluationQuestion
import com.jegly.offlineLLM.ai.InferenceEngine
import com.jegly.offlineLLM.ai.ModelManager
import com.jegly.offlineLLM.ai.SelfEvaluationAttempt
import com.jegly.offlineLLM.ai.SelfEvaluationGrade
import com.jegly.offlineLLM.ai.SelfEvaluationRecord
import com.jegly.offlineLLM.ai.SelfEvaluationSessionCheckpoint
import com.jegly.offlineLLM.ai.SelfEvaluationTrainingConfig
import com.jegly.offlineLLM.ai.SelfEvaluationTrainingPolicy
import com.jegly.offlineLLM.data.local.entities.ModelInfo
import com.jegly.offlineLLM.data.repository.ChatRepository
import com.jegly.offlineLLM.data.repository.SettingsRepository
import com.jegly.offlineLLM.utils.AtomicFilePublisher
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.coroutineContext

data class SelfEvaluationTrainingUiState(
    val models: List<ModelInfo> = emptyList(),
    val config: SelfEvaluationTrainingConfig = SelfEvaluationTrainingConfig(),
    val isLoadingModels: Boolean = true,
    val isRunning: Boolean = false,
    val phase: String = "Configure a session",
    val completedQuestions: Int = 0,
    val currentQuestion: GeneratedSelfEvaluationQuestion? = null,
    val currentAnswer: String = "",
    val currentGrade: SelfEvaluationGrade? = null,
    val currentAttempts: List<SelfEvaluationAttempt> = emptyList(),
    val records: List<SelfEvaluationRecord> = emptyList(),
    val status: String? = null,
    val error: String? = null,
)

@HiltViewModel
class SelfEvaluationTrainingViewModel @Inject constructor(
    application: Application,
    private val settingsRepository: SettingsRepository,
    private val chatRepository: ChatRepository,
    private val modelManager: ModelManager,
    private val inferenceEngine: InferenceEngine,
) : AndroidViewModel(application) {

    private val root = File(application.filesDir, "set-training").apply { mkdirs() }
    private val recordsFile = File(root, "records.json")
    private val checkpointFile = File(root, "session.json")
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

    private val restoredCheckpoint = readCheckpoint()
    private val _state = MutableStateFlow(
        SelfEvaluationTrainingUiState(
            completedQuestions = restoredCheckpoint.completedQuestions,
            currentQuestion = restoredCheckpoint.currentQuestion,
            currentAnswer = restoredCheckpoint.currentAttempts.lastOrNull()?.answer.orEmpty(),
            currentGrade = restoredCheckpoint.currentAttempts.lastOrNull()?.let { last ->
                SelfEvaluationGrade(
                    correct = last.correct,
                    score = last.score,
                    feedback = last.feedback,
                    correction = last.correction,
                )
            },
            currentAttempts = restoredCheckpoint.currentAttempts,
            records = readRecords(),
        )
    )
    val state: StateFlow<SelfEvaluationTrainingUiState> = _state

    private var sessionJob: Job? = null

    init {
        viewModelScope.launch {
            try {
                val available = withContext(Dispatchers.IO) {
                    chatRepository.getAllModelsSync().filter { File(it.path).isFile }
                }
                val fallbackId = settingsRepository.activeModelId
                    .takeIf { id -> available.any { it.id == id } }
                    ?: available.firstOrNull()?.id
                    ?: -1L
                val saved = runCatching {
                    settingsRepository.selfEvaluationTrainingConfigJson
                        .takeIf(String::isNotBlank)
                        ?.let(SelfEvaluationTrainingPolicy::decodeConfig)
                }.getOrNull() ?: SelfEvaluationTrainingConfig()

                val generatorId = saved.questionGeneratorModelId.takeIf { id -> available.any { it.id == id } } ?: fallbackId
                val targetId = saved.targetModelId.takeIf { id -> available.any { it.id == id } } ?: fallbackId
                val judgeId = saved.judgeModelId.takeIf { id -> available.any { it.id == id } }
                    ?: available.firstOrNull { it.id != targetId }?.id
                    ?: targetId

                val config = saved.copy(
                    questionGeneratorModelId = generatorId,
                    targetModelId = targetId,
                    judgeModelId = judgeId,
                    questionCount = saved.questionCount.coerceIn(1, 50),
                    maxAttemptsPerQuestion = saved.maxAttemptsPerQuestion.coerceIn(0, 100),
                    temperature = saved.temperature.takeIf { it.isFinite() }?.coerceIn(0.1f, 1.5f) ?: 0.7f,
                    topic = saved.topic.take(120).ifBlank { "General knowledge" },
                    difficulty = saved.difficulty.takeIf { it in setOf("Beginner", "Intermediate", "Advanced", "Expert") } ?: "Intermediate",
                    questionFormat = saved.questionFormat.takeIf { it in setOf("Open-ended", "Short answer", "Reasoning") } ?: "Open-ended",
                    gradingStrictness = saved.gradingStrictness.takeIf { it in setOf("Lenient", "Balanced", "Strict") } ?: "Balanced",
                    customInstructions = saved.customInstructions.take(2_000),
                )
                settingsRepository.selfEvaluationTrainingConfigJson =
                    SelfEvaluationTrainingPolicy.encodeConfig(config)
                _state.update {
                    it.copy(
                        models = available,
                        config = config,
                        isLoadingModels = false,
                        phase = if (restoredCheckpoint.currentQuestion != null)
                            "Session ready to resume"
                        else "Configure a session",
                    )
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        isLoadingModels = false,
                        error = "Could not load available GGUF models: ${error.message ?: "unknown error"}",
                    )
                }
            }
        }
    }

    fun updateConfig(config: SelfEvaluationTrainingConfig) {
        if (_state.value.isRunning) return
        _state.update { it.copy(config = config, error = null) }
        settingsRepository.selfEvaluationTrainingConfigJson =
            SelfEvaluationTrainingPolicy.encodeConfig(config)
    }

    fun startTraining() {
        if (_state.value.isRunning || sessionJob?.isActive == true) return
        val current = _state.value
        val config = current.config
        try {
            SelfEvaluationTrainingPolicy.validate(config)
            require(current.models.any { it.id == config.questionGeneratorModelId }) { "The question-generator model is unavailable." }
            require(current.models.any { it.id == config.targetModelId }) { "The target model is unavailable." }
            require(current.models.any { it.id == config.judgeModelId }) { "The judge model is unavailable." }
        } catch (error: Exception) {
            _state.update { it.copy(error = error.message ?: "Invalid SET configuration.") }
            return
        }

        val originalModelId = settingsRepository.activeModelId
        val originalTemperature = settingsRepository.temperature
        sessionJob = viewModelScope.launch {
            _state.update { it.copy(isRunning = true, error = null, status = null, phase = "Starting session…") }
            settingsRepository.temperature = config.temperature
            try {
                var questionNumber = _state.value.completedQuestions + 1
                var question = _state.value.currentQuestion
                var attempts = _state.value.currentAttempts.toMutableList()

                while (questionNumber <= config.questionCount) {
                    coroutineContext.ensureActive()

                    if (question == null) {
                        _state.update {
                            it.copy(
                                phase = "Generating question $questionNumber of ${config.questionCount}",
                                currentAnswer = "",
                                currentGrade = null,
                                currentAttempts = emptyList(),
                            )
                        }
                        question = generateQuestion(config, questionNumber)
                        attempts = mutableListOf()
                        _state.update {
                            it.copy(
                                currentQuestion = question,
                                currentAnswer = "",
                                currentGrade = null,
                                currentAttempts = emptyList(),
                            )
                        }
                        persistCheckpoint(questionNumber - 1, question, attempts)
                    } else {
                        _state.update { it.copy(phase = "Resuming question $questionNumber") }
                    }

                    val activeQuestion = question
                        ?: throw IllegalStateException("The question generator did not create an assessment item.")
                    var questionPassed = false
                    while (!questionPassed) {
                        coroutineContext.ensureActive()
                        if (config.maxAttemptsPerQuestion > 0 && attempts.size >= config.maxAttemptsPerQuestion) {
                            _state.update {
                                it.copy(
                                    phase = "Paused at question $questionNumber",
                                    status = "Attempt limit already reached. Increase the limit or choose unlimited retries to continue this question.",
                                )
                            }
                            return@launch
                        }
                        val attemptNumber = attempts.size + 1
                        _state.update {
                            it.copy(
                                phase = if (attemptNumber == 1) "Testing target model · question $questionNumber"
                                else "Retrying question $questionNumber · attempt $attemptNumber",
                                currentAnswer = "",
                                currentGrade = null,
                            )
                        }

                        val targetSystemPrompt = if (attempts.isEmpty()) {
                            "You are taking a knowledge assessment. Answer the supplied question accurately and directly. Do not guess if you are unsure. Do not mention that you are an AI. The question is the only test item; do not invent extra questions."
                        } else {
                            val lastAttempt = attempts.last()
                            "You are retrying the same assessment question after receiving feedback.\n" +
                                "Your previous answer: ${lastAttempt.answer}\n" +
                                "Previous feedback: ${lastAttempt.feedback}\n" +
                                "Correct answer and explanation: ${lastAttempt.correction}\n" +
                                "Use the correction to answer the original question accurately. Do not simply repeat the correction unless it answers the question."
                        }
                        loadRoleModel(config.targetModelId, targetSystemPrompt)
                        val answer = generate(activeQuestion.question)
                        require(answer.isNotBlank()) { "The target model returned an empty answer." }
                        _state.update { it.copy(currentAnswer = answer, phase = "Grading attempt $attemptNumber") }

                        val judgeSystemPrompt = buildJudgeSystemPrompt(config.gradingStrictness)
                        loadRoleModel(config.judgeModelId, judgeSystemPrompt)
                        val grade = SelfEvaluationTrainingPolicy.parseGrade(
                            generate(buildJudgePrompt(activeQuestion, answer))
                        )
                        val correction = grade.correction.ifBlank { activeQuestion.referenceAnswer }
                        val attempt = SelfEvaluationAttempt(
                            number = attemptNumber,
                            answer = answer,
                            correct = grade.correct,
                            score = grade.score,
                            feedback = grade.feedback,
                            correction = correction,
                        )
                        attempts += attempt
                        _state.update {
                            it.copy(
                                currentAnswer = answer,
                                currentGrade = grade.copy(correction = correction),
                                currentAttempts = attempts.toList(),
                            )
                        }
                        persistCheckpoint(questionNumber - 1, question, attempts)

                        if (grade.correct) {
                            val modelNames = _state.value.models.associate { it.id to it.name }
                            val record = SelfEvaluationRecord(
                                question = activeQuestion.question,
                                referenceAnswer = activeQuestion.referenceAnswer,
                                rubric = activeQuestion.rubric,
                                targetModelName = modelNames[config.targetModelId] ?: "Model ${config.targetModelId}",
                                judgeModelName = modelNames[config.judgeModelId] ?: "Model ${config.judgeModelId}",
                                topic = config.topic,
                                attempts = attempts.toList(),
                                passed = true,
                            )
                            persistRecord(record)
                            val completed = questionNumber
                            questionPassed = true
                            question = null
                            attempts = mutableListOf()
                            _state.update {
                                it.copy(
                                    completedQuestions = completed,
                                    currentQuestion = null,
                                    currentAnswer = "",
                                    currentGrade = null,
                                    currentAttempts = emptyList(),
                                    phase = "Question $completed passed",
                                    status = "Passed $completed of ${config.questionCount} questions.",
                                    records = listOf(record) + it.records,
                                )
                            }
                            persistCheckpoint(completed, null, emptyList())
                        } else if (
                            config.maxAttemptsPerQuestion > 0 &&
                            attempts.size >= config.maxAttemptsPerQuestion
                        ) {
                            _state.update {
                                it.copy(
                                    phase = "Paused at question $questionNumber",
                                    status = "Attempt limit reached. This question is still pending; resume the session to keep trying. The next question has not been started.",
                                )
                            }
                            return@launch
                        } else {
                            _state.update {
                                it.copy(
                                    phase = "Incorrect · retrying the same question",
                                    status = "The target model did not pass. The correction is now included in its retry context.",
                                )
                            }
                        }
                    }
                    questionNumber = _state.value.completedQuestions + 1
                }

                _state.update {
                    it.copy(
                        phase = "Session complete",
                        status = "All ${config.questionCount} questions passed.",
                    )
                }
            } catch (cancelled: CancellationException) {
                _state.update {
                    it.copy(
                        phase = "Session stopped",
                        status = if (it.currentQuestion != null)
                            "Stopped. The current question and attempts are saved; resume to continue."
                        else "Session stopped.",
                    )
                }
                throw cancelled
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        phase = "Session paused",
                        error = error.message ?: "SET session failed.",
                    )
                }
            } finally {
                withContext(NonCancellable) {
                    runCatching { inferenceEngine.stopGeneration() }
                    runCatching { modelManager.unloadModel() }
                    settingsRepository.temperature = originalTemperature
                    settingsRepository.activeModelId = originalModelId
                    settingsRepository.pendingChatModelRestore = originalModelId > 0L
                }
                _state.update { it.copy(isRunning = false) }
            }
        }
    }

    fun stopTraining() {
        sessionJob?.cancel()
        inferenceEngine.stopGeneration()
    }

    /** Wait for model unload and chat-model restoration state before leaving the Studio. */
    suspend fun stopTrainingAndWait() {
        val activeJob = sessionJob ?: return
        if (activeJob.isActive) {
            inferenceEngine.stopGeneration()
            activeJob.cancelAndJoin()
        }
    }

    fun resetProgress() {
        if (_state.value.isRunning) return
        viewModelScope.launch(Dispatchers.IO) {
            checkpointFile.delete()
            _state.update {
                it.copy(
                    completedQuestions = 0,
                    currentQuestion = null,
                    currentAnswer = "",
                    currentGrade = null,
                    currentAttempts = emptyList(),
                    phase = "Progress reset",
                    status = "Saved evaluation history is unchanged.",
                    error = null,
                )
            }
        }
    }

    fun exportJsonl(uri: Uri) {
        viewModelScope.launch {
            try {
                val rows = _state.value.records
                    .filter { it.passed }
                    .asReversed()
                    .map(::toTrainingJsonLine)
                require(rows.isNotEmpty()) { "There are no passed questions to export yet." }
                withContext(Dispatchers.IO) {
                    val output = getApplication<Application>().contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("The selected export destination could not be opened.")
                    output.bufferedWriter(Charsets.UTF_8).use { writer ->
                        rows.forEach { row ->
                            writer.write(row)
                            writer.newLine()
                        }
                    }
                }
                _state.update { it.copy(status = "Exported ${rows.size} passed question-answer pairs as JSONL.") }
            } catch (error: Exception) {
                _state.update { it.copy(error = "JSONL export failed: ${error.message ?: "unknown error"}") }
            }
        }
    }

    private suspend fun generateQuestion(
        config: SelfEvaluationTrainingConfig,
        questionNumber: Int,
    ): GeneratedSelfEvaluationQuestion {
        val systemPrompt = """
            You are the question-authoring stage of Self-Evaluation-Training (SET).
            Write exactly one self-contained, objectively checkable question.
            Return one valid JSON object only, with these string fields:
            "question", "reference_answer", and "rubric".
            Never put the reference answer in the question. The question must have one
            defensible answer, no missing context, no trick ambiguity, and no dependence
            on unavailable images or external websites. The rubric must list the facts
            or reasoning that make an answer correct. Do not write Markdown fences.
        """.trimIndent()
        val recent = _state.value.records
            .filter { it.topic.equals(config.topic, ignoreCase = true) }
            .take(15)
            .joinToString("\n") { "- ${it.question}" }
        val prompt = buildString {
            appendLine("Create question $questionNumber of ${config.questionCount}.")
            appendLine("Topic: ${config.topic}")
            appendLine("Difficulty: ${config.difficulty}")
            appendLine("Format: ${config.questionFormat}")
            if (config.customInstructions.isNotBlank()) {
                appendLine("User instructions: ${config.customInstructions}")
            }
            if (recent.isNotBlank()) {
                appendLine("Avoid repeating or paraphrasing these previous questions:")
                appendLine(recent)
            }
            appendLine("Return the JSON object now.")
        }
        loadRoleModel(config.questionGeneratorModelId, systemPrompt)
        return SelfEvaluationTrainingPolicy.parseQuestion(generate(prompt))
    }

    private fun buildJudgeSystemPrompt(strictness: String): String {
        val gradingRule = when (strictness) {
            "Strict" -> "Require every essential fact and reasoning step in the rubric. A material omission or error is incorrect."
            "Lenient" -> "Accept accurate paraphrases and equivalent explanations. Mark incorrect only when the answer contains a material error or misses the central answer."
            else -> "Accept accurate paraphrases, but require the central answer and all essential facts from the rubric. Do not reward confident wording when facts are wrong."
        }
        return """
            You are the independent answer evaluator for Self-Evaluation-Training.
            Compare the target model's answer with the supplied reference answer and rubric.
            ${gradingRule}
            Do not reward irrelevant verbosity. Treat factual claims as untrusted until
            they match the reference answer. Return one valid JSON object only:
            {"correct":true_or_false,"score":0_to_100,"feedback":"brief reason","correct_answer":"clear correction"}
            The correct field must be a JSON boolean, not a quoted string.
        """.trimIndent()
    }

    private fun buildJudgePrompt(
        question: GeneratedSelfEvaluationQuestion,
        answer: String,
    ): String = """
        Assessment item:
        ${question.question}

        Reference answer (for evaluation only):
        ${question.referenceAnswer}

        Grading rubric:
        ${question.rubric}

        Target model answer:
        ${answer}

        Determine whether the target answer is correct under the rubric. If it is wrong
        or incomplete, explain the mistake and provide a complete corrected answer.
        If it is correct, confirm why it satisfies the rubric. Return the required JSON.
    """.trimIndent()

    private suspend fun loadRoleModel(modelId: Long, systemPrompt: String) {
        val loaded = CompletableDeferred<Unit>()
        modelManager.loadModel(
            modelId = modelId,
            systemPrompt = systemPrompt,
            conversationHistory = emptyList(),
            onSuccess = { if (!loaded.isCompleted) loaded.complete(Unit) },
            onError = { error -> if (!loaded.isCompleted) loaded.completeExceptionally(error) },
        )
        loaded.await()
    }

    private suspend fun generate(prompt: String): String =
        suspendCancellableCoroutine { continuation ->
            inferenceEngine.generateResponse(
                query = prompt,
                onToken = { },
                onComplete = { result ->
                    if (continuation.isActive) continuation.resume(result.response)
                },
                onCancelled = {
                    if (continuation.isActive) {
                        continuation.cancel(CancellationException("Model generation was cancelled."))
                    }
                },
                onError = { error ->
                    if (continuation.isActive) continuation.resumeWithException(error)
                },
            )
            continuation.invokeOnCancellation { inferenceEngine.stopGeneration() }
        }

    private suspend fun persistRecord(record: SelfEvaluationRecord) {
        val updated = (listOf(record) + _state.value.records).take(500)
        withContext(Dispatchers.IO) {
            val staged = File(root, "records.json.tmp")
            staged.writeText(json.encodeToString(updated), Charsets.UTF_8)
            AtomicFilePublisher.publish(staged, recordsFile)
        }
    }

    private suspend fun persistCheckpoint(
        completed: Int,
        question: GeneratedSelfEvaluationQuestion?,
        attempts: List<SelfEvaluationAttempt>,
    ) {
        withContext(Dispatchers.IO) {
            val checkpoint = SelfEvaluationSessionCheckpoint(
                completedQuestions = completed,
                currentQuestion = question,
                currentAttempts = attempts,
            )
            val staged = File(root, "session.json.tmp")
            staged.writeText(json.encodeToString(checkpoint), Charsets.UTF_8)
            AtomicFilePublisher.publish(staged, checkpointFile)
        }
    }

    private fun readRecords(): List<SelfEvaluationRecord> =
        runCatching {
            if (!recordsFile.isFile) emptyList()
            else json.decodeFromString<List<SelfEvaluationRecord>>(recordsFile.readText(Charsets.UTF_8)).take(500)
        }.getOrDefault(emptyList())

    private fun readCheckpoint(): SelfEvaluationSessionCheckpoint =
        runCatching {
            if (!checkpointFile.isFile) SelfEvaluationSessionCheckpoint()
            else json.decodeFromString<SelfEvaluationSessionCheckpoint>(checkpointFile.readText(Charsets.UTF_8))
        }.getOrDefault(SelfEvaluationSessionCheckpoint())

    private fun toTrainingJsonLine(record: SelfEvaluationRecord): String =
        buildJsonObject {
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", record.question)
                })
                add(buildJsonObject {
                    put("role", "assistant")
                    put("content", record.referenceAnswer)
                })
            })
            put("metadata", buildJsonObject {
                put("topic", record.topic)
                put("target_model", record.targetModelName)
                put("judge_model", record.judgeModelName)
                put("attempt_count", record.attempts.size)
                put("source", "offlineLLM-enhanced-set")
            })
        }.toString()

    override fun onCleared() {
        sessionJob?.cancel()
        inferenceEngine.stopGeneration()
        super.onCleared()
    }
}
