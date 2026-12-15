package com.jegly.offlineLLM.ui.screens

import android.app.Application
import android.os.Build
import android.net.Uri
import android.widget.Toast
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jegly.offlineLLM.ai.ModelManager
import com.jegly.offlineLLM.ai.ModelPowerMode
import com.jegly.offlineLLM.ai.ModelOptimizationPolicy
import com.jegly.offlineLLM.ai.ModelFitAssessment
import com.jegly.offlineLLM.ai.AssistantProfile
import com.jegly.offlineLLM.ai.AssistantProfileArchiveCodec
import com.jegly.offlineLLM.ai.LocalMemoryNote
import com.jegly.offlineLLM.ai.LocalMemoryPolicy
import com.jegly.offlineLLM.data.local.entities.ModelInfo
import com.jegly.offlineLLM.data.repository.ChatRepository
import com.jegly.offlineLLM.data.repository.ExportData
import com.jegly.offlineLLM.data.repository.ExportedChat
import com.jegly.offlineLLM.data.repository.ExportedMessage
import com.jegly.offlineLLM.data.repository.SettingsRepository
import com.jegly.offlineLLM.ui.theme.ThemeMode
import com.jegly.offlineLLM.utils.FileUtils
import com.jegly.offlineLLM.utils.LocalAttachmentStore
import com.jegly.offlineLLM.utils.DeviceBenchmarkHistoryStore
import com.jegly.offlineLLM.utils.DeviceBenchmarkRecord
import com.jegly.offlineLLM.utils.DeviceBenchmarkHistoryExport
import com.jegly.offlineLLM.utils.DeviceRuntimeInspector
import com.jegly.offlineLLM.utils.DeviceRuntimeReport
import com.jegly.offlineLLM.utils.LocalKnowledgeBase
import com.jegly.offlineLLM.utils.OnnxSentenceEmbeddingEngine
import com.jegly.offlineLLM.utils.ToolExecutionAuditEntry
import com.jegly.offlineLLM.utils.ToolExecutionAuditStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class SettingsUiState(
    val models: List<ModelInfo> = emptyList(),
    val activeModel: ModelInfo? = null,
    val temperature: Float = 0.7f,
    val maxTokens: Int = 2048,
    val contextSize: Int = 4096,
    val topP: Float = 0.9f,
    val topK: Int = 40,
    val minP: Float = 0.1f,
    val repeatPenalty: Float = 1.1f,
    val biometricLock: Boolean = false,
    val autoLockOnBackground: Boolean = false,
    val screenshotProtectionEnabled: Boolean = false,
    val tapjackingProtectionEnabled: Boolean = true,
    val sensitiveDataAccessibilityEnabled: Boolean = true,
    val secureStorageBackend: String = "Unknown",
    val systemPromptKey: String = "default",
    val customSystemPrompt: String = "",
    val themeMode: String = "PTYXIS",
    val accentColor: String = "dynamic",
    val disableThinking: Boolean = true,
    val mathLatexHints: Boolean = false,
    val translatorFrom: String = "en",
    val translatorTo: String = "es",
    val catppuccinAccent: String = "mauve",
    val draculaAccent: String = "purple",
    val catppuccinFlavor: String = "mocha",
    val ptyxisPalette: String = "cobalt_neon",
    val monochromeAccents: Boolean = false,
    val appFont: String = "turret_road",
    val fontScale: Float = 1.0f,
    val gpuLayers: Int = 99,
    val useGpu: Boolean = false,
    val useMmap: Boolean = true,
    val useMlock: Boolean = false,
    val kvCacheQ8: Boolean = false,
    val numThreads: Int = 4,
    val gpuDeviceName: String = "",
    val gpuDriverInfo: String = "",
    val backendInfo: String = "",
    val isImportingModel: Boolean = false,
    val pendingModelOptimization: ModelInfo? = null,
    val selectedModelPowerMode: ModelPowerMode = ModelPowerMode.BALANCED,
    val pendingOptimizationAssessment: ModelFitAssessment? = null,
    val assistantProfiles: List<AssistantProfile> = emptyList(),
    val activeAssistantProfileId: String = "",
    val localMemoryEnabled: Boolean = false,
    val localMemoryNotes: List<LocalMemoryNote> = emptyList(),
    val ttsSpeechRate: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val neuralTtsEnabled: Boolean = false,
    val neuralTtsModelReady: Boolean = false,
    val semanticEmbeddingModelReady: Boolean = false,
    val semanticEmbeddingStatus: String? = null,
    val whisperModelReady: Boolean = false,
    val multimodalProjectorPath: String = "",
    val isBenchmarkRunning: Boolean = false,
    val isBenchmarkPaused: Boolean = false,
    val isBenchmarkStopping: Boolean = false,
    val benchmarkResult: String? = null,
    val benchmarkHistory: List<DeviceBenchmarkRecord> = emptyList(),
    val toolAuditEntries: List<ToolExecutionAuditEntry> = emptyList(),
    val selfEvaluationTrainingEnabled: Boolean = false,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val application: Application,
    private val settingsRepository: SettingsRepository,
    private val chatRepository: ChatRepository,
    private val modelManager: ModelManager,
) : AndroidViewModel(application) {

    private val attachmentStore = LocalAttachmentStore(application)
    private val knowledgeBase = LocalKnowledgeBase(application)
    private val benchmarkHistoryStore = DeviceBenchmarkHistoryStore(application)
    private var benchmarkJob: Job? = null
    @Volatile private var benchmarkStopRequested = false
    @Volatile private var benchmarkResetRequested = false
    @Volatile private var benchmarkResumeRequested = false
    private val toolExecutionAuditStore = ToolExecutionAuditStore(File(application.filesDir, "tool-execution-audit.json"))
    private val _uiState = MutableStateFlow(loadState().copy(
        benchmarkHistory = benchmarkHistoryStore.load(),
        toolAuditEntries = toolExecutionAuditStore.load()
    ))
    val uiState: StateFlow<SettingsUiState> = _uiState

    init {
        viewModelScope.launch {
            chatRepository.getAllModels().collect { models ->
                val activeId = settingsRepository.activeModelId
                _uiState.update {
                    it.copy(
                        models = models,
                        activeModel = models.find { m -> m.id == activeId }
                    )
                }
            }
        }
        // Off the main thread: first call may initialise the Vulkan instance.
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val gpuName = modelManager.getGpuDeviceInfo()
            // Same backend registry, already loaded by the call above.
            val backends = modelManager.getBackendInfo()
            val driverInfo = modelManager.getGpuDriverInfo()
            _uiState.update {
                it.copy(gpuDeviceName = gpuName, gpuDriverInfo = driverInfo, backendInfo = backends)
            }
        }
    }

    override fun onCleared() {
        knowledgeBase.close()
        super.onCleared()
    }


    private fun loadState(): SettingsUiState {
        return SettingsUiState(
            temperature = settingsRepository.temperature,
            maxTokens = settingsRepository.maxTokens,
            contextSize = settingsRepository.contextSize,
            topP = settingsRepository.topP,
            topK = settingsRepository.topK,
            minP = settingsRepository.minP,
            repeatPenalty = settingsRepository.repeatPenalty,
            biometricLock = settingsRepository.biometricLock,
            autoLockOnBackground = settingsRepository.autoLockOnBackgroundEnabled,
            screenshotProtectionEnabled = settingsRepository.screenshotProtectionEnabled,
            tapjackingProtectionEnabled = settingsRepository.tapjackingProtectionEnabled,
            sensitiveDataAccessibilityEnabled = settingsRepository.sensitiveDataAccessibilityEnabled,
            secureStorageBackend = settingsRepository.secureStorageBackend,
            systemPromptKey = settingsRepository.systemPromptKey,
            customSystemPrompt = settingsRepository.customSystemPrompt,
            themeMode = settingsRepository.themeMode,
            accentColor = settingsRepository.accentColor,
            disableThinking = settingsRepository.disableThinking,
            mathLatexHints = settingsRepository.mathLatexHints,
            translatorFrom = settingsRepository.translatorFrom,
            translatorTo = settingsRepository.translatorTo,
            catppuccinAccent = settingsRepository.catppuccinAccent,
            draculaAccent = settingsRepository.draculaAccent,
            catppuccinFlavor = settingsRepository.catppuccinFlavor,
            ptyxisPalette = settingsRepository.ptyxisPalette,
            monochromeAccents = settingsRepository.monochromeAccents,
            appFont = settingsRepository.appFont,
            fontScale = settingsRepository.fontScale,
            gpuLayers = settingsRepository.gpuLayers,
            useGpu = settingsRepository.useGpu,
            useMmap = settingsRepository.useMmap,
            useMlock = settingsRepository.useMlock,
            kvCacheQ8 = settingsRepository.kvCacheQ8,
            numThreads = settingsRepository.numThreads,
            assistantProfiles = settingsRepository.assistantProfiles,
            activeAssistantProfileId = settingsRepository.activeAssistantProfileId,
            localMemoryEnabled = settingsRepository.localMemoryEnabled,
            localMemoryNotes = settingsRepository.localMemoryNotes,
            ttsSpeechRate = settingsRepository.ttsSpeechRate,
            ttsPitch = settingsRepository.ttsPitch,
            neuralTtsEnabled = settingsRepository.neuralTtsEnabled,
            neuralTtsModelReady = com.jegly.offlineLLM.utils.NeuralTtsModelPolicy.runCatchingInspect(settingsRepository.neuralTtsModelPath),
            semanticEmbeddingModelReady = File(application.filesDir, "knowledge/semantic-embedding/model.onnx").isFile && File(application.filesDir, "knowledge/semantic-embedding/vocab.txt").isFile,
            whisperModelReady = File(settingsRepository.whisperModelPath).let { it.isFile && it.length() in 10L * 1024L * 1024L..2L * 1024L * 1024L * 1024L },
            multimodalProjectorPath = settingsRepository.multimodalProjectorPath,
            selfEvaluationTrainingEnabled = settingsRepository.selfEvaluationTrainingEnabled,
        )
    }

    fun setTemperature(value: Float) {
        settingsRepository.temperature = value
        _uiState.update { it.copy(temperature = value) }
    }

    fun setMaxTokens(value: Int) {
        settingsRepository.maxTokens = value
        _uiState.update { it.copy(maxTokens = value) }
    }

    fun setContextSize(value: Int) {
        settingsRepository.contextSize = value
        _uiState.update { it.copy(contextSize = value) }
    }

    fun setTopP(value: Float) {
        settingsRepository.topP = value
        _uiState.update { it.copy(topP = value) }
    }

    fun setTopK(value: Int) {
        settingsRepository.topK = value
        _uiState.update { it.copy(topK = value) }
    }

    fun setMinP(value: Float) {
        settingsRepository.minP = value
        _uiState.update { it.copy(minP = value) }
    }

    fun setRepeatPenalty(value: Float) {
        settingsRepository.repeatPenalty = value
        _uiState.update { it.copy(repeatPenalty = value) }
    }

    fun setBiometricLock(enabled: Boolean) {
        settingsRepository.biometricLock = enabled
        _uiState.update { it.copy(biometricLock = enabled) }
    }

    fun setAutoLockOnBackground(enabled: Boolean) {
        settingsRepository.autoLockOnBackgroundEnabled = enabled
        _uiState.update { it.copy(autoLockOnBackground = enabled) }
    }

    fun setScreenshotProtectionEnabled(enabled: Boolean) {
        settingsRepository.screenshotProtectionEnabled = enabled
        _uiState.update { it.copy(screenshotProtectionEnabled = enabled) }
    }

    fun setTapjackingProtectionEnabled(enabled: Boolean) {
        settingsRepository.tapjackingProtectionEnabled = enabled
        _uiState.update { it.copy(tapjackingProtectionEnabled = enabled) }
    }

    fun setSensitiveDataAccessibilityEnabled(enabled: Boolean) {
        settingsRepository.sensitiveDataAccessibilityEnabled = enabled
        _uiState.update { it.copy(sensitiveDataAccessibilityEnabled = enabled) }
    }

    fun refreshToolAudit() {
        viewModelScope.launch(Dispatchers.IO) {
            val entries = toolExecutionAuditStore.load()
            _uiState.update { it.copy(toolAuditEntries = entries) }
        }
    }

    fun clearToolAudit() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { toolExecutionAuditStore.clear() }.onSuccess {
                _uiState.update { it.copy(toolAuditEntries = emptyList()) }
            }.onFailure { error ->
                android.util.Log.e("SettingsViewModel", "Could not clear local tool audit", error)
            }
        }
    }


    fun runOnDeviceBenchmark() {
        val current = _uiState.value
        if (current.isBenchmarkRunning || current.isBenchmarkStopping) return
        if (current.activeModel == null) {
            _uiState.update { it.copy(benchmarkResult = "Select and load a model before benchmarking.") }
            return
        }

        benchmarkStopRequested = false
        benchmarkResetRequested = false
        benchmarkResumeRequested = false
        modelManager.prepareBenchmark()
        _uiState.update {
            it.copy(
                isBenchmarkRunning = true,
                isBenchmarkPaused = false,
                isBenchmarkStopping = false,
                benchmarkResult = if (it.isBenchmarkPaused) it.benchmarkResult else null
            )
        }
        benchmarkJob = viewModelScope.launch {
            try {
                val runtimeSnapshot = withContext(Dispatchers.IO) {
                    DeviceRuntimeInspector.inspect(
                        application.applicationContext,
                        _uiState.value.backendInfo
                    )
                }
                if (benchmarkStopRequested) {
                    if (benchmarkResetRequested) finishBenchmarkReset()
                    else finishBenchmarkPause()
                    return@launch
                }

                val gpuDriverInfo = withContext(Dispatchers.IO) {
                    modelManager.getGpuDriverInfo()
                }
                _uiState.update { it.copy(gpuDriverInfo = gpuDriverInfo) }
                if (benchmarkStopRequested) {
                    if (benchmarkResetRequested) finishBenchmarkReset()
                    else finishBenchmarkPause()
                    return@launch
                }

                val nativeResult = withContext(Dispatchers.IO) {
                    modelManager.runBenchmark(
                        promptTokens = 128,
                        generationTokens = 32,
                        parallelSequences = 1,
                        repetitions = 2
                    )
                }
                if (nativeResult == "__BENCHMARK_PAUSED__") {
                    if (benchmarkResetRequested) finishBenchmarkReset()
                    else finishBenchmarkPause()
                    return@launch
                }
                if (benchmarkResetRequested) {
                    finishBenchmarkReset()
                    return@launch
                }

                val device = listOf(Build.MANUFACTURER, Build.MODEL)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                val soc = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else Build.HARDWARE
                val vulkanVersion = runtimeSnapshot.vulkanVersion ?: "not detected"
                val activeModel = _uiState.value.activeModel
                val report = buildString {
                    append("Device: ").append(device).append('\n')
                    append("SoC: ").append(soc).append('\n')
                    append("Android: ").append(Build.VERSION.RELEASE)
                        .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
                    append("Vulkan feature version: ").append(vulkanVersion).append('\n')
                    append("Vulkan physical device / raw driver: ")
                        .append(gpuDriverInfo.ifBlank { "not available" }).append('\n')
                    append("Thermal state: ").append(runtimeSnapshot.thermalStatus).append('\n')
                    append("RAM at benchmark start: ")
                        .append(runtimeSnapshot.availableRamBytes / (1024L * 1024L))
                        .append(" MiB available / ")
                        .append(runtimeSnapshot.totalRamBytes / (1024L * 1024L))
                        .append(" MiB total\n")
                    append("Model: ").append(activeModel?.name ?: "Unknown").append('\n')
                    append("GPU: ").append(_uiState.value.gpuDeviceName.ifBlank { "No GPU backend reported" }).append('\n')
                    append("Backend: ").append(_uiState.value.backendInfo.ifBlank { "Unavailable" }).append('\n')
                    append("Test: 128 prompt tokens / 32 generation tokens / 2 repetitions\n\n")
                    append(nativeResult)
                    append("\n\nThis is a measurement from this device and selected backend, not a cross-device ranking.")
                }
                val record = DeviceBenchmarkRecord(
                    timestampMillis = System.currentTimeMillis(),
                    manufacturer = Build.MANUFACTURER,
                    deviceModel = Build.MODEL,
                    soc = soc,
                    androidRelease = Build.VERSION.RELEASE,
                    apiLevel = Build.VERSION.SDK_INT,
                    vulkanVersion = vulkanVersion,
                    gpuDriverInfo = gpuDriverInfo,
                    modelSha256 = activeModel?.sha256.orEmpty(),
                    modelSizeBytes = activeModel?.sizeBytes ?: 0L,
                    contextSize = settingsRepository.contextSize,
                    thermalStatus = runtimeSnapshot.thermalStatus,
                    totalRamBytes = runtimeSnapshot.totalRamBytes,
                    availableRamBytes = runtimeSnapshot.availableRamBytes,
                    modelName = activeModel?.name ?: "Unknown",
                    gpu = _uiState.value.gpuDeviceName.ifBlank { "No GPU backend reported" },
                    backend = _uiState.value.backendInfo.ifBlank { "Unavailable" },
                    promptTokens = 128,
                    generationTokens = 32,
                    repetitions = 2,
                    nativeResult = nativeResult
                )
                val updatedHistory = withContext(Dispatchers.IO) {
                    benchmarkHistoryStore.append(record)
                }
                // Reset can be requested while the completed report is being saved.
                // Re-check before publishing the result so the latest user action wins.
                if (benchmarkResetRequested) {
                    finishBenchmarkReset()
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        isBenchmarkRunning = false,
                        isBenchmarkPaused = false,
                        isBenchmarkStopping = false,
                        benchmarkResult = report,
                        benchmarkHistory = updatedHistory
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (benchmarkResetRequested) {
                    finishBenchmarkReset()
                } else if (benchmarkStopRequested) {
                    finishBenchmarkPause()
                } else {
                    _uiState.update {
                        it.copy(
                            isBenchmarkRunning = false,
                            isBenchmarkPaused = false,
                            isBenchmarkStopping = false,
                            benchmarkResult = "Benchmark failed: " + (e.message ?: "unknown error")
                        )
                    }
                }
            } finally {
                benchmarkJob = null
                // A Resume tap received while native code was reaching its safe
                // pause boundary is honored as soon as this run releases the job.
                if (benchmarkResumeRequested &&
                    _uiState.value.isBenchmarkPaused &&
                    !benchmarkResetRequested
                ) {
                    benchmarkResumeRequested = false
                    runOnDeviceBenchmark()
                }
            }
        }
    }

    fun stopOnDeviceBenchmark() {
        if (!_uiState.value.isBenchmarkRunning || _uiState.value.isBenchmarkStopping) return
        benchmarkStopRequested = true
        _uiState.update { it.copy(isBenchmarkStopping = true) }
        modelManager.requestBenchmarkStop()
    }

    fun resumeOnDeviceBenchmark() {
        val state = _uiState.value
        when {
            state.isBenchmarkStopping -> benchmarkResumeRequested = true
            state.isBenchmarkPaused && !state.isBenchmarkRunning -> runOnDeviceBenchmark()
        }
    }

    fun resetOnDeviceBenchmark() {
        benchmarkResumeRequested = false
        if (_uiState.value.isBenchmarkRunning) {
            benchmarkResetRequested = true
            benchmarkStopRequested = true
            _uiState.update { it.copy(isBenchmarkStopping = true) }
            modelManager.requestBenchmarkStop()
            return
        }
        viewModelScope.launch {
            runCatching { modelManager.resetBenchmark() }
            _uiState.update {
                it.copy(
                    isBenchmarkRunning = false,
                    isBenchmarkPaused = false,
                    isBenchmarkStopping = false,
                    benchmarkResult = null
                )
            }
            benchmarkStopRequested = false
            benchmarkResetRequested = false
        }
    }

    private suspend fun finishBenchmarkPause() {
        _uiState.update {
            it.copy(
                isBenchmarkRunning = false,
                isBenchmarkPaused = true,
                isBenchmarkStopping = false,
                benchmarkResult = "Benchmark paused. Resume to continue from the last completed repetition."
            )
        }
    }

    private suspend fun finishBenchmarkReset() {
        runCatching { modelManager.resetBenchmark() }
        benchmarkStopRequested = false
        benchmarkResetRequested = false
        benchmarkResumeRequested = false
        _uiState.update {
            it.copy(
                isBenchmarkRunning = false,
                isBenchmarkPaused = false,
                isBenchmarkStopping = false,
                benchmarkResult = null
            )
        }
    }

    fun setNeuralTtsEnabled(enabled: Boolean) {
        if (enabled && !_uiState.value.neuralTtsModelReady) {
            Toast.makeText(application, "Import a compatible neural TTS model folder first.", Toast.LENGTH_LONG).show()
            return
        }
        settingsRepository.neuralTtsEnabled = enabled
        _uiState.update { it.copy(neuralTtsEnabled = enabled) }
    }

    fun importSemanticEmbeddingModelFolder(uri: Uri) {
        if (_uiState.value.isImportingModel) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isImportingModel = true,
                    semanticEmbeddingStatus = "Importing and validating a local ONNX embedding model…"
                )
            }
            try {
                val indexedCount = withContext(Dispatchers.IO) {
                    val resolver = application.contentResolver
                    val tree = DocumentFile.fromTreeUri(application, uri)
                        ?: throw IOException("The selected embedding folder could not be opened.")
                    require(tree.isDirectory) { "Select a sentence-embedding model folder." }

                    val files = tree.listFiles().filter { it.isFile }
                    val modelFile = files.firstOrNull { it.name.equals("model.onnx", ignoreCase = true) }
                        ?: throw IOException("The selected folder must contain model.onnx.")
                    val vocabFile = files.firstOrNull { it.name.equals("vocab.txt", ignoreCase = true) }
                        ?: throw IOException("The selected folder must contain vocab.txt (WordPiece vocabulary).")

                    val parent = File(application.filesDir, "knowledge")
                    if (!parent.exists() && !parent.mkdirs()) {
                        throw IOException("Could not create the private knowledge model folder.")
                    }
                    val staging = File(parent, "semantic-import-" + java.util.UUID.randomUUID().toString())
                    val destination = File(parent, "semantic-embedding")
                    val backup = File(parent, "semantic-backup-" + java.util.UUID.randomUUID().toString())
                    if (!staging.mkdirs()) throw IOException("Could not create a temporary embedding import folder.")

                    var totalBytes = 0L
                    fun copyModelPart(document: DocumentFile, targetName: String, maximumBytes: Long) {
                        val reportedSize = document.length()
                        if (reportedSize > 0L && reportedSize > maximumBytes) {
                            throw IOException(targetName + " exceeds its import size limit.")
                        }
                        val temporary = File(staging, targetName + ".part")
                        val target = File(staging, targetName)
                        var copied = 0L
                        try {
                            val input = resolver.openInputStream(document.uri)
                                ?: throw IOException("Could not read " + targetName + ".")
                            input.use { source ->
                                FileOutputStream(temporary).use { output ->
                                    val buffer = ByteArray(128 * 1024)
                                    while (true) {
                                        val count = source.read(buffer)
                                        if (count < 0) break
                                        copied += count
                                        totalBytes += count
                                        if (copied > maximumBytes || totalBytes > 720L * 1024L * 1024L) {
                                            throw IOException("Embedding model folder exceeds the configured size limit.")
                                        }
                                        output.write(buffer, 0, count)
                                    }
                                    output.flush()
                                    output.fd.sync()
                                }
                            }
                            require(temporary.isFile && temporary.length() > 0L) {
                                targetName + " is empty."
                            }
                            if (!temporary.renameTo(target)) {
                                throw IOException("Could not finalize " + targetName + ".")
                            }
                        } finally {
                            temporary.delete()
                        }
                    }

                    try {
                        copyModelPart(modelFile, "model.onnx", 700L * 1024L * 1024L)
                        copyModelPart(vocabFile, "vocab.txt", 16L * 1024L * 1024L)

                        // Run real local inference before replacing the currently working model.
                        OnnxSentenceEmbeddingEngine(staging).use { engine ->
                            val vector = engine.embed("local embedding model validation")
                            require(vector.isNotEmpty() && vector.any { it != 0 }) {
                                "The ONNX model did not produce a usable sentence embedding."
                            }
                        }

                        knowledgeBase.close()
                        if (destination.exists() && !destination.renameTo(backup)) {
                            throw IOException("Could not safely stage the previous semantic embedding model.")
                        }
                        if (!staging.renameTo(destination)) {
                            if (backup.exists()) backup.renameTo(destination)
                            throw IOException("Could not finalize the imported semantic embedding model.")
                        }

                        try {
                            val count = knowledgeBase.rebuildSemanticEmbeddings()
                            backup.deleteRecursively()
                            count
                        } catch (e: Exception) {
                            knowledgeBase.close()
                            if (destination.exists() && !destination.deleteRecursively()) {
                                throw IOException("Re-index failed and the new embedding folder could not be removed.", e)
                            }
                            if (backup.exists() && !backup.renameTo(destination)) {
                                throw IOException("Re-index failed and the previous embedding model could not be restored.", e)
                            }
                            throw e
                        }
                    } catch (e: Exception) {
                        staging.deleteRecursively()
                        throw e
                    }
                }

                _uiState.update {
                    it.copy(
                        isImportingModel = false,
                        semanticEmbeddingModelReady = true,
                        semanticEmbeddingStatus = "Semantic search enabled. Rebuilt " + indexedCount + " document chunks."
                    )
                }
                Toast.makeText(
                    application,
                    "Local semantic model imported. " + indexedCount + " chunks re-indexed.",
                    Toast.LENGTH_LONG
                ).show()
            } catch (e: Exception) {
                val directory = File(application.filesDir, "knowledge/semantic-embedding")
                val stillReady = File(directory, "model.onnx").isFile && File(directory, "vocab.txt").isFile
                _uiState.update {
                    it.copy(
                        isImportingModel = false,
                        semanticEmbeddingModelReady = stillReady,
                        semanticEmbeddingStatus = e.message ?: "Semantic embedding import failed."
                    )
                }
                Toast.makeText(
                    application,
                    e.message ?: "Semantic embedding import failed.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    fun importNeuralTtsModelFolder(uri: Uri) {
        if (_uiState.value.isImportingModel) return
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingModel = true) }
            try {
                val importedDirectory = withContext(Dispatchers.IO) {
                    val resolver = application.contentResolver
                    val root = DocumentFile.fromTreeUri(application, uri)
                        ?: throw IOException("The selected model folder could not be opened.")
                    require(root.isDirectory) { "Select a VITS model folder." }

                    val files = root.listFiles().filter { it.isFile }
                    val modelFiles = files.filter { it.name?.endsWith(".onnx", ignoreCase = true) == true }
                    require(modelFiles.size == 1) {
                        "This VITS profile expects exactly one .onnx model file in the selected folder."
                    }
                    val tokensFile = files.firstOrNull { it.name.equals("tokens.txt", ignoreCase = true) }
                        ?: throw IOException("Selected folder must contain tokens.txt.")
                    val lexiconFile = files.firstOrNull { it.name.equals("lexicon.txt", ignoreCase = true) }

                    val destination = File(application.filesDir, "speech/neural-tts")
                    val parent = destination.parentFile ?: throw IOException("Invalid TTS model destination.")
                    if (!parent.exists() && !parent.mkdirs()) {
                        throw IOException("Could not create the app-private TTS model folder.")
                    }
                    val staging = File(parent, "neural-tts-import-" + java.util.UUID.randomUUID().toString())
                    val backup = File(parent, "neural-tts-backup-" + java.util.UUID.randomUUID().toString())
                    if (!staging.mkdirs()) throw IOException("Could not create a temporary TTS import folder.")
                    var totalBytes = 0L

                    fun copyDocument(document: DocumentFile, target: File, maximumBytes: Long) {
                        val reported = document.length()
                        if (reported > 0L && reported > maximumBytes) {
                            throw IOException(target.name + " exceeds its supported size limit.")
                        }
                        val temporary = File(staging, target.name + ".part")
                        var copiedForFile = 0L
                        try {
                            val input = resolver.openInputStream(document.uri)
                                ?: throw IOException("Could not read " + target.name + ".")
                            input.use { sourceStream ->
                                temporary.outputStream().buffered().use { output ->
                                    val buffer = ByteArray(128 * 1024)
                                    while (true) {
                                        val count = sourceStream.read(buffer)
                                        if (count < 0) break
                                        copiedForFile += count
                                        totalBytes += count
                                        if (copiedForFile > maximumBytes) {
                                            throw IOException(target.name + " exceeds its supported size limit.")
                                        }
                                        if (totalBytes > 2L * 1024L * 1024L * 1024L) {
                                            throw IOException("Neural TTS model folder exceeds the 2 GiB import limit.")
                                        }
                                        output.write(buffer, 0, count)
                                    }
                                }
                            }
                            require(temporary.isFile && temporary.length() > 0L) {
                                target.name + " is empty."
                            }
                            if (target.exists() && !target.delete()) {
                                throw IOException("Could not replace " + target.name + ".")
                            }
                            if (!temporary.renameTo(target)) {
                                throw IOException("Could not finalize " + target.name + ".")
                            }
                        } finally {
                            temporary.delete()
                        }
                    }

                    try {
                        copyDocument(modelFiles.single(), File(staging, "model.onnx"), 1024L * 1024L * 1024L)
                        copyDocument(tokensFile, File(staging, "tokens.txt"), 32L * 1024L * 1024L)
                        if (lexiconFile != null) {
                            copyDocument(lexiconFile, File(staging, "lexicon.txt"), 32L * 1024L * 1024L)
                        }
                        com.jegly.offlineLLM.utils.NeuralTtsModelPolicy.inspect(staging)

                        if (destination.exists() && !destination.renameTo(backup)) {
                            throw IOException("Could not safely stage the previous neural TTS model.")
                        }
                        if (!staging.renameTo(destination)) {
                            if (backup.exists()) backup.renameTo(destination)
                            throw IOException("Could not finalize the imported neural TTS model.")
                        }
                        backup.deleteRecursively()
                    } catch (e: Exception) {
                        staging.deleteRecursively()
                        throw e
                    }
                    destination
                }

                settingsRepository.neuralTtsModelPath = importedDirectory.canonicalPath
                _uiState.update {
                    it.copy(
                        isImportingModel = false,
                        neuralTtsModelReady = true
                    )
                }
                Toast.makeText(application, "Neural TTS model imported locally.", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                val previousModelStillReady =
                    com.jegly.offlineLLM.utils.NeuralTtsModelPolicy.runCatchingInspect(settingsRepository.neuralTtsModelPath)
                _uiState.update {
                    it.copy(
                        isImportingModel = false,
                        neuralTtsModelReady = previousModelStillReady,
                        neuralTtsEnabled = it.neuralTtsEnabled && previousModelStillReady
                    )
                }
                Toast.makeText(
                    application,
                    e.message ?: "Neural TTS model import failed.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    fun importWhisperModel(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val resolver = application.contentResolver
            val name = resolver.query(uri, null, null, null, null)?.use { cursor ->
                val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
            } ?: "whisper-model.bin"
            if (!name.endsWith(".bin", true)) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(application, "Select a Whisper GGML .bin model file.", Toast.LENGTH_LONG).show()
                }
                return@launch
            }
            val directory = File(application.filesDir, "speech/whisper").apply { mkdirs() }
            val temp = File(directory, "whisper-model.bin.part")
            val destination = File(directory, "whisper-model.bin")
            try {
                resolver.openInputStream(uri)?.use { input ->
                    temp.outputStream().buffered().use { output ->
                        val buffer = ByteArray(128 * 1024)
                        var total = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > 2L * 1024L * 1024L * 1024L) throw IOException("Whisper model exceeds 2 GiB.")
                            output.write(buffer, 0, count)
                        }
                        if (total !in 10L * 1024L * 1024L..2L * 1024L * 1024L * 1024L) {
                            throw IOException("Whisper model must be between 10 MiB and 2 GiB.")
                        }
                    }
                } ?: throw IOException("Could not read the selected Whisper model.")
                if (destination.exists() && !destination.delete()) throw IOException("Could not replace the previous Whisper model.")
                if (!temp.renameTo(destination)) throw IOException("Could not finish Whisper model import.")
                settingsRepository.whisperModelPath = destination.canonicalPath
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(whisperModelReady = true) }
                    Toast.makeText(application, "Whisper model imported locally.", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                temp.delete()
                withContext(Dispatchers.Main) {
                    Toast.makeText(application, "Whisper model import failed: " + (e.message ?: "unknown error"), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun setTtsSpeechRate(value: Float) {
        val safe = value.coerceIn(0.5f, 2.0f)
        settingsRepository.ttsSpeechRate = safe
        _uiState.update { it.copy(ttsSpeechRate = safe) }
    }

    fun setTtsPitch(value: Float) {
        val safe = value.coerceIn(0.5f, 2.0f)
        settingsRepository.ttsPitch = safe
        _uiState.update { it.copy(ttsPitch = safe) }
    }

    fun setSystemPrompt(key: String) {
        settingsRepository.systemPromptKey = key
        _uiState.update { it.copy(systemPromptKey = key) }
    }

    fun setCustomSystemPrompt(value: String) {
        settingsRepository.customSystemPrompt = value
        _uiState.update { it.copy(customSystemPrompt = value) }
    }


    fun saveAssistantProfile(name: String, systemPrompt: String, editingId: String? = null) {
        val cleanName = name.trim().take(60)
        val cleanPrompt = systemPrompt.trim().take(12000)
        if (cleanName.isBlank() || cleanPrompt.isBlank()) return

        val current = settingsRepository.assistantProfiles
        val existing = editingId?.let { id -> current.find { it.id == id } }
        val saved = existing?.copy(
            name = cleanName,
            systemPrompt = cleanPrompt,
            updatedAt = System.currentTimeMillis()
        ) ?: AssistantProfile(name = cleanName, systemPrompt = cleanPrompt)
        val updated = if (existing == null) current + saved else current.map { if (it.id == saved.id) saved else it }
        settingsRepository.assistantProfiles = updated
        settingsRepository.activeAssistantProfileId = saved.id
        _uiState.update { it.copy(assistantProfiles = updated, activeAssistantProfileId = saved.id) }
    }

    fun activateAssistantProfile(id: String) {
        if (settingsRepository.assistantProfiles.none { it.id == id }) return
        settingsRepository.activeAssistantProfileId = id
        _uiState.update { it.copy(activeAssistantProfileId = id) }
    }

    fun clearAssistantProfileSelection() {
        settingsRepository.activeAssistantProfileId = ""
        _uiState.update { it.copy(activeAssistantProfileId = "") }
    }

    fun deleteAssistantProfile(id: String) {
        val updated = settingsRepository.assistantProfiles.filterNot { it.id == id }
        settingsRepository.assistantProfiles = updated
        val activeId = if (settingsRepository.activeAssistantProfileId == id) "" else settingsRepository.activeAssistantProfileId
        settingsRepository.activeAssistantProfileId = activeId
        _uiState.update { it.copy(assistantProfiles = updated, activeAssistantProfileId = activeId) }
    }

    fun setLocalMemoryEnabled(enabled: Boolean) {
        settingsRepository.localMemoryEnabled = enabled
        _uiState.update { it.copy(localMemoryEnabled = enabled) }
    }

    fun saveLocalMemoryNote(title: String, content: String, editingId: String? = null) {
        val validated = LocalMemoryPolicy.validateNote(title, content)
        if (validated == null) {
            Toast.makeText(
                application,
                "Use a title up to 60 characters and a note up to 1,200 characters.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val current = settingsRepository.localMemoryNotes
        val existing = editingId?.let { id -> current.find { it.id == id } }
        if (existing == null && current.size >= LocalMemoryPolicy.MAX_NOTES) {
            Toast.makeText(application, "Local memory is limited to 20 notes.", Toast.LENGTH_LONG).show()
            return
        }

        val (cleanTitle, cleanContent) = validated
        val saved = existing?.copy(
            title = cleanTitle,
            content = cleanContent,
            updatedAt = System.currentTimeMillis()
        ) ?: LocalMemoryNote(title = cleanTitle, content = cleanContent)

        val updated = if (existing == null) current + saved
        else current.map { if (it.id == saved.id) saved else it }

        if (LocalMemoryPolicy.formatForPrompt(updated).length > LocalMemoryPolicy.MAX_CONTEXT_CHARS) {
            Toast.makeText(application, "Those notes exceed the 8,000-character memory context limit.", Toast.LENGTH_LONG).show()
            return
        }

        settingsRepository.localMemoryNotes = updated
        _uiState.update { it.copy(localMemoryNotes = settingsRepository.localMemoryNotes) }
    }

    fun deleteLocalMemoryNote(id: String) {
        val updated = settingsRepository.localMemoryNotes.filterNot { it.id == id }
        settingsRepository.localMemoryNotes = updated
        _uiState.update { it.copy(localMemoryNotes = updated) }
    }

    fun setTheme(mode: ThemeMode) {
        settingsRepository.themeMode = mode.name
        _uiState.update { it.copy(themeMode = mode.name) }
    }

    fun setAccentColor(key: String) {
        settingsRepository.accentColor = key
        _uiState.update { it.copy(accentColor = key) }
    }

    fun setDisableThinking(disabled: Boolean) {
        settingsRepository.disableThinking = disabled
        _uiState.update { it.copy(disableThinking = disabled) }
    }

    fun setMathLatexHints(enabled: Boolean) {
        settingsRepository.mathLatexHints = enabled
        _uiState.update { it.copy(mathLatexHints = enabled) }
    }

    fun setTranslatorFrom(code: String) {
        settingsRepository.translatorFrom = code
        _uiState.update { it.copy(translatorFrom = code) }
    }

    fun setTranslatorTo(code: String) {
        settingsRepository.translatorTo = code
        _uiState.update { it.copy(translatorTo = code) }
    }

    fun setCatppuccinAccent(key: String) {
        settingsRepository.catppuccinAccent = key
        _uiState.update { it.copy(catppuccinAccent = key) }
    }

    fun setDraculaAccent(key: String) {
        settingsRepository.draculaAccent = key
        _uiState.update { it.copy(draculaAccent = key) }
    }

    fun setCatppuccinFlavor(key: String) {
        settingsRepository.catppuccinFlavor = key
        _uiState.update { it.copy(catppuccinFlavor = key) }
    }

    fun setPtyxisPalette(key: String) {
        settingsRepository.ptyxisPalette = key
        _uiState.update { it.copy(ptyxisPalette = key) }
    }

    fun setMonochromeAccents(enabled: Boolean) {
        settingsRepository.monochromeAccents = enabled
        _uiState.update { it.copy(monochromeAccents = enabled) }
    }

    fun setAppFont(key: String) {
        settingsRepository.appFont = key
        _uiState.update { it.copy(appFont = key) }
    }

    fun setFontScale(value: Float) {
        settingsRepository.fontScale = value
        _uiState.update { it.copy(fontScale = value) }
    }

    fun setGpuLayers(value: Int) {
        settingsRepository.gpuLayers = value
        _uiState.update { it.copy(gpuLayers = value) }
    }

    fun setUseGpu(enabled: Boolean) {
        settingsRepository.useGpu = enabled
        _uiState.update { it.copy(useGpu = enabled) }
    }

    fun setUseMmap(enabled: Boolean) {
        settingsRepository.useMmap = enabled
        _uiState.update { it.copy(useMmap = enabled) }
    }

    fun setUseMlock(enabled: Boolean) {
        settingsRepository.useMlock = enabled
        _uiState.update { it.copy(useMlock = enabled) }
    }

    fun setKvCacheQ8(enabled: Boolean) {
        settingsRepository.kvCacheQ8 = enabled
        _uiState.update { it.copy(kvCacheQ8 = enabled) }
    }

    fun setNumThreads(value: Int) {
        settingsRepository.numThreads = value
        _uiState.update { it.copy(numThreads = value) }
    }

    fun setSelfEvaluationTrainingEnabled(enabled: Boolean) {
        settingsRepository.selfEvaluationTrainingEnabled = enabled
        _uiState.update { it.copy(selfEvaluationTrainingEnabled = enabled) }
    }

    fun selectModel(modelId: Long) {
        val selected = _uiState.value.models.firstOrNull { it.id == modelId } ?: return
        if (settingsRepository.activeModelId != modelId) {
            settingsRepository.activeModelId = modelId
            // ChatScreen reloads the selected GGUF when Settings is popped.
            settingsRepository.pendingChatModelRestore = true
        }
        _uiState.update { it.copy(activeModel = selected) }
    }

    fun deleteModel(modelId: Long) {
        viewModelScope.launch {
            val wasActive = settingsRepository.activeModelId == modelId
            val deletedModel = _uiState.value.models.firstOrNull { it.id == modelId }
            modelManager.deleteModel(modelId)
            deletedModel?.let { model ->
                settingsRepository.clearModelPowerMode(ModelOptimizationPolicy.modelKey(model))
            }
            // If the active file was actually deleted, keep the chat usable by
            // selecting another stored model. The model library itself is retained.
            if (wasActive && settingsRepository.activeModelId != modelId) {
                val remaining = modelManager.getAvailableModels()
                val fallback = remaining.firstOrNull()
                settingsRepository.activeModelId = fallback?.id ?: -1L
                settingsRepository.pendingChatModelRestore = fallback != null
                _uiState.update { it.copy(activeModel = fallback) }
            }
        }
    }


    fun importMultimodalProjector(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val resolver = application.contentResolver
            val name = resolver.query(uri, null, null, null, null)?.use { cursor ->
                val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
            } ?: "mmproj.gguf"
            if (!name.endsWith(".gguf", true) || !name.contains("mmproj", true)) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(application, "Select a matching mmproj GGUF sidecar.", Toast.LENGTH_LONG).show()
                }
                return@launch
            }
            val directory = File(application.filesDir, "models/mmproj").apply { mkdirs() }
            val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(140)
            val temp = File(directory, "$safe.part")
            val destination = File(directory, safe)
            try {
                resolver.openInputStream(uri)?.use { input ->
                    temp.outputStream().buffered().use { output ->
                        val buffer = ByteArray(65536)
                        var total = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > 8L * 1024L * 1024L * 1024L) throw IOException("Projector exceeds 8 GiB.")
                            output.write(buffer, 0, count)
                        }
                        if (total < 8L) throw IOException("Projector is too small to be GGUF.")
                    }
                } ?: throw IOException("Could not read selected file.")
                val isGguf = temp.inputStream().use { input ->
                    val magic = ByteArray(4)
                    input.read(magic) == 4 && magic.contentEquals(byteArrayOf(71,71,85,70).map { it.toByte() }.toByteArray())
                }
                if (!isGguf) throw IOException("Invalid GGUF magic.")
                if (destination.exists() && !destination.delete()) throw IOException("Could not replace existing projector.")
                if (!temp.renameTo(destination)) throw IOException("Could not finalise projector import.")
                settingsRepository.multimodalProjectorPath = destination.absolutePath
                _uiState.update { it.copy(multimodalProjectorPath = destination.absolutePath) }
                withContext(Dispatchers.Main) {
                    Toast.makeText(application, "Projector imported. Reload the model to activate it.", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                temp.delete()
                withContext(Dispatchers.Main) {
                    Toast.makeText(application, "Projector import failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun clearMultimodalProjector() {
        settingsRepository.multimodalProjectorPath = ""
        _uiState.update { it.copy(multimodalProjectorPath = "") }
    }

    fun importModel(uri: Uri) {
        viewModelScope.launch {
            val previouslyActiveModelId = settingsRepository.activeModelId
            _uiState.update { it.copy(isImportingModel = true) }
            try {
                val result = modelManager.importModel(uri)
                result.fold(
                    onSuccess = { model ->
                        // The first imported model becomes active in ModelManager.
                        // Tell the chat destination to create its native context on return.
                        if (settingsRepository.activeModelId != previouslyActiveModelId) {
                            settingsRepository.pendingChatModelRestore = true
                        }
                        prepareModelOptimization(model)
                        Toast.makeText(
                            application,
                            "Model imported: ${model.name}. Choose its inference power profile.",
                            Toast.LENGTH_LONG
                        ).show()
                    },
                    onFailure = { e ->
                        Toast.makeText(application, "Import failed: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                )
            } finally {
                _uiState.update { it.copy(isImportingModel = false) }
            }
        }
    }

    private suspend fun prepareModelOptimization(model: ModelInfo) {
        val fit = try {
            withContext(Dispatchers.IO) {
                val report = DeviceRuntimeInspector.inspect(application, modelManager.getGpuDeviceInfo())
                ModelOptimizationPolicy.assess(model, report)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        val savedMode = savedModelPowerMode(model)
        _uiState.update {
            it.copy(
                pendingModelOptimization = model,
                selectedModelPowerMode = savedMode ?: ModelPowerMode.BALANCED,
                pendingOptimizationAssessment = fit,
            )
        }
    }

    fun optimizeModel(model: ModelInfo) {
        viewModelScope.launch {
            try {
                prepareModelOptimization(model)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Toast.makeText(
                    application,
                    "Could not inspect device for model optimization: ${error.message ?: "unknown error"}",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    fun selectPendingModelPowerMode(mode: ModelPowerMode) {
        _uiState.update { state ->
            if (state.pendingModelOptimization == null) state
            else state.copy(selectedModelPowerMode = mode)
        }
    }

    fun applyPendingModelOptimization() {
        val state = _uiState.value
        val model = state.pendingModelOptimization ?: return
        val mode = state.selectedModelPowerMode
        settingsRepository.setModelPowerMode(ModelOptimizationPolicy.modelKey(model), mode.name)
        if (settingsRepository.activeModelId == model.id) {
            // The next return to Chat recreates the native context with this model's profile.
            settingsRepository.pendingChatModelRestore = true
        }
        _uiState.update {
            it.copy(
                pendingModelOptimization = null,
                pendingOptimizationAssessment = null,
            )
        }
        Toast.makeText(application, "${mode.label} profile saved for ${model.name}.", Toast.LENGTH_LONG).show()
    }

    fun useGlobalSettingsForPendingModel() {
        val model = _uiState.value.pendingModelOptimization ?: return
        settingsRepository.clearModelPowerMode(ModelOptimizationPolicy.modelKey(model))
        if (settingsRepository.activeModelId == model.id) {
            settingsRepository.pendingChatModelRestore = true
        }
        dismissPendingModelOptimization()
        Toast.makeText(application, "Global inference settings will be used for ${model.name}.", Toast.LENGTH_LONG).show()
    }

    fun dismissPendingModelOptimization() {
        _uiState.update {
            it.copy(
                pendingModelOptimization = null,
                pendingOptimizationAssessment = null,
            )
        }
    }

    fun savedModelPowerMode(model: ModelInfo): ModelPowerMode? =
        settingsRepository.getModelPowerMode(ModelOptimizationPolicy.modelKey(model))
            ?.let { ModelPowerMode.fromStorage(it) }

    fun exportChats(uri: Uri) {
        viewModelScope.launch {
            try {
                val jsonString = withContext(Dispatchers.IO) { chatRepository.exportChatsToJson() }
                FileUtils.writeTextToUri(application, uri, jsonString)
                Toast.makeText(application, "Chats exported", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(application, "Export failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun exportBenchmarkHistory(uri: Uri) {
        viewModelScope.launch {
            try {
                val csv = withContext(Dispatchers.IO) {
                    val records = benchmarkHistoryStore.load()
                    if (records.isEmpty()) throw IOException("There are no device benchmark results to export.")
                    DeviceBenchmarkHistoryExport.toCsv(records)
                }
                withContext(Dispatchers.IO) {
                    val output = application.contentResolver.openOutputStream(uri)
                        ?: throw IOException("The selected export destination could not be opened.")
                    output.use { it.write(csv.toByteArray(Charsets.UTF_8)) }
                }
                Toast.makeText(application, "Device benchmark history exported", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(application, "Benchmark export failed: " + (e.message ?: "unknown error"), Toast.LENGTH_LONG).show()
            }
        }
    }

    fun importChats(uri: Uri) {
        viewModelScope.launch {
            try {
                val jsonString = FileUtils.readTextFromUriBounded(application, uri, ChatRepository.MAX_CHAT_BACKUP_BYTES)
                if (jsonString != null) {
                    val result = chatRepository.importChatsFromJson(jsonString)
                    result.fold(
                        onSuccess = { count ->
                            Toast.makeText(application, "Imported $count chats", Toast.LENGTH_SHORT).show()
                        },
                        onFailure = { e ->
                            Toast.makeText(application, "Import failed: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    )
                }
            } catch (e: Exception) {
                Toast.makeText(application, "Import failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun exportAssistantProfiles(uri: Uri) {
        viewModelScope.launch {
            try {
                val serialized = withContext(Dispatchers.IO) {
                    AssistantProfileArchiveCodec.encode(settingsRepository.assistantProfiles)
                }
                val written = withContext(Dispatchers.IO) {
                    val output = application.contentResolver.openOutputStream(uri)
                        ?: throw IOException("The selected destination could not be opened.")
                    output.use { it.write(serialized.toByteArray(Charsets.UTF_8)) }
                    true
                }
                if (!written) throw IOException("The selected destination could not be opened.")
                Toast.makeText(application, "Assistant profiles exported", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(application, "Profile export failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun importAssistantProfiles(uri: Uri) {
        viewModelScope.launch {
            try {
                val serialized = withContext(Dispatchers.IO) {
                    val input = application.contentResolver.openInputStream(uri)
                        ?: throw IOException("The selected file could not be opened.")
                    input.use { stream ->
                        val output = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val count = stream.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > AssistantProfileArchiveCodec.MAX_ARCHIVE_BYTES) {
                                throw IOException("The profile archive exceeds the 2 MiB import limit.")
                            }
                            output.write(buffer, 0, count)
                        }
                        output.toString(Charsets.UTF_8.name())
                    }
                }

                val current = settingsRepository.assistantProfiles
                val merged = AssistantProfileArchiveCodec.merge(serialized, current)
                val importedCount = merged.size - current.size
                settingsRepository.assistantProfiles = merged
                _uiState.update { it.copy(assistantProfiles = merged) }
                val message = if (importedCount == 0) {
                    "All profiles in that archive are already present"
                } else {
                    "Imported $importedCount assistant profile(s)"
                }
                Toast.makeText(application, message, Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(application, "Profile import failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun clearAllChats() {
        viewModelScope.launch(Dispatchers.IO) {
            val conversations = chatRepository.getAllConversationsSync()
            for (conversation in conversations) {
                val messages = chatRepository.getMessagesSync(conversation.id)
                for (message in messages) {
                    val attachments = LocalAttachmentStore.decodeAttachments(message.attachmentsJson)
                    for (attachment in attachments) {
                        try { attachmentStore.delete(attachment) } catch (_: Exception) { }
                        try { knowledgeBase.remove(attachment.id) } catch (_: Exception) { }
                    }
                }
            }
            chatRepository.deleteAllConversations()
            withContext(Dispatchers.Main) {
                Toast.makeText(application, "All chats and their local attachments cleared", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
