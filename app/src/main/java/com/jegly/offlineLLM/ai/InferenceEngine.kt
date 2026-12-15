package com.jegly.offlineLLM.ai

import com.jegly.offlineLLM.smollm.SmolLM
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean
import java.io.File
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.time.measureTime

class InferenceEngine {

    private val instance = SmolLM()
    private val stateLock = ReentrantLock()
    // All operations that touch the single SmolLM JNI instance are serialized.
    private val nativeMutex = Mutex()

    @Volatile
    private var generationJob: Job? = null

    @Volatile
    private var loadJob: Job? = null

    val isModelLoaded = AtomicBoolean(false)

    // Reserve the native context before launching the coroutine. Without this guard,
    // two rapid send actions could cancel one coroutine and enter the same JNI model
    // instance concurrently while the first completion loop is still unwinding.
    private val generationReserved = AtomicBoolean(false)

    @Volatile
    var isGenerating = false
        private set

    data class GenerationResult(
        val response: String,
        val tokensPerSecond: Float,
        val durationSeconds: Int,
        val contextLengthUsed: Int,
    )

    /** Loads ggml backend plugins (best CPU variant + Vulkan) from the app's lib dir. */
    fun initBackends(nativeLibDir: String) = instance.loadBackends(nativeLibDir)

    /** GPU device description from the ggml backend registry, or "" if none. */
    fun getGpuDeviceInfo(): String = instance.getGpuDeviceInfo()
    fun getGpuDriverInfo(): String = instance.getVulkanDeviceInfo()

    /** Registered backends and the CPU feature variant selected for this device. */
    fun getBackendInfo(): String = instance.getBackendInfo()

    fun loadModel(
        modelPath: String,
        params: SmolLM.InferenceParams = SmolLM.InferenceParams(),
        systemPrompt: String = "",
        conversationHistory: List<Pair<String, String>> = emptyList(),
        onSuccess: () -> Unit,
        onError: (Exception) -> Unit,
        onPerformanceUpdate: (Float) -> Unit = {},
        mediaInputs: List<SmolLM.MediaInput> = emptyList(),
    ) {
        stateLock.withLock {
            loadJob?.cancel()

            loadJob = CoroutineScope(Dispatchers.Default).launch {
                try {
                    nativeMutex.withLock {
                        try {
                            instance.load(modelPath, params)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            // GPU offload can fail on flaky Vulkan drivers or when VRAM
                            // allocation is refused — retry once fully on CPU before
                            // giving up, so the app stays usable with GPU toggled on.
                            if (params.nGpuLayers > 0) {
                                android.util.Log.w(
                                    "InferenceEngine",
                                    "GPU-accelerated load failed (${e.message}); retrying on CPU"
                                )
                                instance.load(modelPath, params.copy(nGpuLayers = 0))
                            } else {
                                throw e
                            }
                        }

                        if (systemPrompt.isNotBlank()) {
                            instance.addSystemPrompt(systemPrompt)
                        }

                        for ((role, content) in conversationHistory) {
                            instance.addChatMessage(role, content)
                        }
                    }

                    withContext(Dispatchers.Main) {
                        isModelLoaded.set(true)
                        onSuccess()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    isModelLoaded.set(false)
                    withContext(Dispatchers.Main) {
                        onError(e)
                    }
                }
            }
        }
    }

    suspend fun unloadModel() {
        val loadToJoin: Job?
        val generationToJoin: Job?
        stateLock.withLock {
            loadToJoin = loadJob
            generationToJoin = generationJob
            loadToJoin?.cancel()
            generationToJoin?.cancel()
            isModelLoaded.set(false)
            isGenerating = false
        }

        // Ask the native loop to stop, then wait for both jobs to leave JNI.
        // Do not free the native context after a timeout: a still-running JNI
        // call may be using it. NonCancellable ensures caller cancellation cannot
        // interrupt native cleanup halfway through.
        try { instance.stop() } catch (_: Exception) {}
        withContext(NonCancellable) {
            try { loadToJoin?.join() } catch (_: Exception) {}
            try { generationToJoin?.join() } catch (_: Exception) {}
            nativeMutex.withLock {
                try { instance.close() } catch (_: Exception) {}
            }
            generationReserved.set(false)
        }
    }

    fun generateResponse(
        query: String,
        onToken: (String) -> Unit,
        onComplete: (GenerationResult) -> Unit,
        onCancelled: () -> Unit,
        onError: (Exception) -> Unit,
        onPerformanceUpdate: (Float) -> Unit = {},
        mediaInputs: List<SmolLM.MediaInput> = emptyList(),
        grammar: String = "",
    ) {
        stateLock.withLock {
            if (!isModelLoaded.get()) {
                mediaInputs.filter { it.deleteAfterUse }.forEach { media ->
                    runCatching { File(media.path).delete() }
                }
                onError(IllegalStateException("Model not loaded"))
                return
            }

            if (!generationReserved.compareAndSet(false, true)) {
                mediaInputs.filter { it.deleteAfterUse }.forEach { media ->
                    runCatching { File(media.path).delete() }
                }
                onError(IllegalStateException("A response is already active. Stop the current response before starting another."))
                return
            }

            val cancellationCallbackDelivered = AtomicBoolean(false)
            val notifyCancelled: () -> Unit = {
                if (cancellationCallbackDelivered.compareAndSet(false, true)) onCancelled()
            }
            val launchedJob = CoroutineScope(Dispatchers.Default).launch {
                try {
                    isGenerating = true
                    val fullResponse = StringBuilder()
                    var stopRequested = false
                    var tokensSinceLastEmit = 0
                    var lastUiEmitNanos = 0L

                    val (duration, finalSpeed, contextLengthUsed) = nativeMutex.withLock {
                        instance.setGrammar(grammar)
                        val duration = try { measureTime {
                            instance.getResponseAsFlow(query, mediaInputs).collect { piece ->
                                if (stopRequested) return@collect

                                fullResponse.append(piece)

                                // Only scan the tail for stop sequences — avoids full-string scan every token
                                val tail = if (fullResponse.length > 200) fullResponse.substring(fullResponse.length - 200) else fullResponse.toString()
                                if (containsStopSequence(tail)) {
                                    stopRequested = true
                                    return@collect
                                }

                                // Cap streaming UI work at roughly 20 updates/second.
                                // The complete text is still accumulated for the final message.
                                tokensSinceLastEmit++
                                val nowNanos = System.nanoTime()
                                if (tokensSinceLastEmit >= 3 &&
                                    (lastUiEmitNanos == 0L || nowNanos - lastUiEmitNanos >= 50_000_000L)
                                ) {
                                    tokensSinceLastEmit = 0
                                    lastUiEmitNanos = nowNanos
                                    val displayResponse = cleanModelOutput(fullResponse.toString(), isFinal = false)
                                    val speed = instance.getResponseGenerationSpeed()
                                    withContext(Dispatchers.Main) {
                                        if (displayResponse.isNotBlank() || fullResponse.isEmpty()) {
                                            onToken(displayResponse)
                                        }
                                        onPerformanceUpdate(speed)
                                    }
                                }
                            }
                        } } finally {
                            instance.setGrammar("")
                        }
                        Triple(
                            duration,
                            instance.getResponseGenerationSpeed(),
                            instance.getContextLengthUsed()
                        )
                    }

                    // Final cleanup
                    val fullResponseStr = fullResponse.toString()
                    val finalResponse = cleanModelOutput(fullResponseStr, isFinal = true).let {
                        if (it.isBlank()) {
                            if (fullResponseStr.isNotBlank()) "(No visible content produced)" else "(Empty response)"
                        } else it
                    }

                    generationReserved.set(false)
                    withContext(Dispatchers.Main) {
                        isGenerating = false
                        onComplete(
                            GenerationResult(
                                response = finalResponse,
                                tokensPerSecond = finalSpeed,
                                durationSeconds = duration.inWholeSeconds.toInt(),
                                contextLengthUsed = contextLengthUsed,
                            )
                        )
                    }
                } catch (e: CancellationException) {
                    isGenerating = false
                    generationReserved.set(false)
                    // The native mutex has been released before the UI can start another turn.
                    withContext(NonCancellable + Dispatchers.Main) { notifyCancelled() }
                } catch (e: Exception) {
                    isGenerating = false
                    generationReserved.set(false)
                    withContext(Dispatchers.Main) { onError(e) }
                } finally {
                    mediaInputs.filter { it.deleteAfterUse }.forEach { media ->
                        runCatching { File(media.path).delete() }
                    }
                    generationReserved.set(false)
                }
            }
            generationJob = launchedJob
            launchedJob.invokeOnCompletion { cause ->
                generationReserved.set(false)
                if (cause is CancellationException) {
                    // Covers cancellation before the coroutine body has started.
                    CoroutineScope(NonCancellable + Dispatchers.Main).launch { notifyCancelled() }
                }
            }
        }
    }

    private fun containsStopSequence(text: String): Boolean {
        val stops = listOf("<turn|", "<|turn_end|>", "<turn_end|>", "<start_of_turn>", "<end_of_turn>")
        return stops.any { text.contains(it, ignoreCase = true) }
    }

    private fun cleanModelOutput(raw: String, isFinal: Boolean): String {
        var cleaned = raw
            .replace(Regex("<think>.*?</think>", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("<think>.*", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("<turn\\|.*?\\|>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<\\|turn_end\\|>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<turn_end\\|>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<start_of_turn>.*?\\n", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<end_of_turn>", RegexOption.IGNORE_CASE), "")
            .replace("System instruction:", "")

        if (!isFinal) {
            // Buffer to prevent tag fragments from flickering
            val potentialTagStart = listOf("<turn", "<|turn", "<|", "<start", "<")
            for (p in potentialTagStart) {
                if (cleaned.endsWith(p, ignoreCase = true)) {
                    return cleaned.substring(0, cleaned.length - p.length).trim()
                }
            }
        } else {
            // Final pass to remove any trailing tag fragments
            cleaned = cleaned.replace(Regex("<.*$", RegexOption.IGNORE_CASE), "")
        }

        return cleaned.trim()
    }

    fun stopGeneration() {
        try { instance.stop() } catch (_: Exception) {}
        stateLock.withLock {
            generationJob?.cancel()
            isGenerating = false
        }
    }

    /**
     * Runs the pinned llama.cpp benchmark on the already-loaded model/backend.
     * The call is serialized with generation and never changes GPU settings.
     */
    /** Signal the native benchmark loop to pause at its next safe decode boundary. */
    fun requestBenchmarkStop() {
        if (isModelLoaded.get()) instance.requestBenchmarkStop()
    }

    /** Clear the native pause signal before starting or resuming a benchmark. */
    fun prepareBenchmark() {
        if (isModelLoaded.get()) instance.prepareBenchmark()
    }

    /** Clear any retained partial benchmark session before a fresh run. */
    suspend fun resetBenchmark() {
        nativeMutex.withLock {
            if (isModelLoaded.get()) instance.resetBenchmark()
        }
    }

    suspend fun runBenchmark(
        promptTokens: Int = 128,
        generationTokens: Int = 32,
        parallelSequences: Int = 1,
        repetitions: Int = 2
    ): String {
        require(promptTokens in 16..512) { "Prompt benchmark size must be 16–512 tokens." }
        require(generationTokens in 8..256) { "Generation benchmark size must be 8–256 tokens." }
        require(parallelSequences == 1) { "Mobile benchmark currently supports one sequence." }
        require(repetitions in 1..5) { "Benchmark repetitions must be 1–5." }
        check(isModelLoaded.get()) { "Load a model before running the benchmark." }
        check(!generationReserved.get() && !isGenerating) {
            "Stop the active response before running a benchmark."
        }
        return nativeMutex.withLock {
            check(isModelLoaded.get()) { "Model was unloaded before the benchmark started." }
            check(!generationReserved.get() && !isGenerating) {
                "A response started before the benchmark could acquire the native runtime."
            }
            instance.benchModel(promptTokens, generationTokens, parallelSequences, repetitions)
        }
    }

    /** Append a user-approved tool result while holding the native context lock. */
    suspend fun appendConversationMessage(role: String, content: String) {
        require(role in setOf("user", "assistant", "system", "tool")) { "Unsupported conversation role." }
        require(content.length <= 32_768) { "Conversation message is too long." }
        check(isModelLoaded.get()) { "Model is not loaded." }
        check(!generationReserved.get() && !isGenerating) { "Cannot append while generation is active." }
        nativeMutex.withLock {
            check(isModelLoaded.get()) { "Model was unloaded before the message could be appended." }
            instance.addChatMessage(role, content)
        }
    }

    fun isReady(): Boolean = isModelLoaded.get() && !isGenerating
}
