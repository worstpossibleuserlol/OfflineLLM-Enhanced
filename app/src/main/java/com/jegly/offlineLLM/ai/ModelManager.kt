package com.jegly.offlineLLM.ai

import android.content.Context
import android.net.Uri
import com.jegly.offlineLLM.data.local.entities.ModelInfo
import com.jegly.offlineLLM.data.repository.ChatRepository
import com.jegly.offlineLLM.data.repository.SettingsRepository
import com.jegly.offlineLLM.utils.DeviceRuntimeInspector
import com.jegly.offlineLLM.smollm.GGUFReader
import com.jegly.offlineLLM.smollm.SmolLM
import com.jegly.offlineLLM.utils.ModelOptimizationPolicy
import com.jegly.offlineLLM.ai.ModelPowerMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

class ModelManager(
    private val context: Context,
    private val chatRepository: ChatRepository,
    private val settingsRepository: SettingsRepository,
    private val inferenceEngine: InferenceEngine,
) {
    private val modelsDir = File(context.filesDir, "models").apply { mkdirs() }

    // Serialize only the final duplicate-check/register/rename phase so two
    // simultaneous imports of the same bytes cannot create duplicate rows.
    private val modelRegistryMutex = Mutex()

    private val _copyProgress = MutableStateFlow(0f)
    val copyProgress: StateFlow<Float> = _copyProgress

    sealed class ModelState {
        data object NotLoaded : ModelState()
        data object Loading : ModelState()
        data object Ready : ModelState()
        data class Error(val message: String) : ModelState()
    }

    private val _modelState = MutableStateFlow<ModelState>(ModelState.NotLoaded)
    val modelState: StateFlow<ModelState> = _modelState

    init {
        // Process death can leave temporary copies behind. Remove only our
        // app-private import/bundled staging files; preserve queued HF .part files.
        modelsDir.listFiles()?.forEach { candidate ->
            if (ModelImportPolicy.isAbandonedImportStagingFile(candidate, modelsDir)) {
                runCatching { candidate.delete() }
            }
        }
    }

    suspend fun copyBundledModelIfNeeded(): Result<File> = withContext(Dispatchers.IO) {
        var stagedFile: File? = null
        try {
            val assetModels = try {
                context.assets.list("model")
                    ?.filter { it.endsWith(".gguf", ignoreCase = true) }
                    ?.sorted()
                    ?: emptyList()
            } catch (_: Exception) {
                emptyList()
            }

            if (assetModels.isEmpty()) {
                return@withContext Result.failure(Exception("No bundled model found in assets/model/"))
            }

            val assetFileName = ModelImportPolicy.sanitizeGgufFileName(assetModels.first())
                ?: return@withContext Result.failure(Exception("Bundled model has an invalid filename."))
            val modelFile = File(modelsDir, assetFileName).canonicalFile
            require(modelFile.parentFile == modelsDir.canonicalFile) {
                "Bundled model destination escaped the private models directory."
            }

            // Reuse this path directly only when the database already identifies it
            // as the app-owned bundled asset. A user-imported or unregistered file
            // with the same filename must never be overwritten or reclassified.
            val existingAtPreferredPath = chatRepository.getModelByPath(modelFile.absolutePath)
            if (existingAtPreferredPath?.isBundled == true &&
                modelFile.isFile && validateGGUF(modelFile)
            ) {
                val fingerprint = calculateSha256(modelFile)
                val registeredFile = registerBundledModel(modelFile, fingerprint)
                _copyProgress.value = 1f
                return@withContext Result.success(registeredFile)
            }

            val staging = File(modelsDir, ".bundled-model-${UUID.randomUUID()}.part")
            stagedFile = staging
            val assetPath = "model/${assetModels.first()}"
            val declaredLength = runCatching {
                context.assets.openFd(assetPath).use { descriptor -> descriptor.length }
            }.getOrNull()?.takeIf { it > 0L }
            val digest = MessageDigest.getInstance("SHA-256")
            var copied = 0L
            context.assets.open(assetPath).use { input ->
                FileOutputStream(staging).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        copied += count
                        if (modelsDir.usableSpace < 8L * 1024L * 1024L) {
                            throw IOException("Bundled model copy stopped to preserve 8 MiB of free storage.")
                        }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        if (declaredLength != null) {
                            _copyProgress.value =
                                (copied.toDouble() / declaredLength.toDouble()).coerceIn(0.0, 1.0).toFloat()
                        }
                    }
                    output.flush()
                    output.fd.sync()
                }
            }
            if (declaredLength != null && copied != declaredLength) {
                throw IOException("Bundled model copy was incomplete: copied $copied of $declaredLength bytes.")
            }
            if (!validateGGUF(staging)) {
                throw IOException("Bundled model asset does not contain a valid GGUF header.")
            }

            val fingerprint = digest.digest().joinToString("") { byte ->
                "%02x".format(byte.toInt() and 0xff)
            }
            val registeredFile = publishBundledModel(staging, modelFile, fingerprint)
            stagedFile = null
            _copyProgress.value = 1f
            Result.success(registeredFile)
        } catch (e: kotlinx.coroutines.CancellationException) {
            stagedFile?.delete()
            _copyProgress.value = 0f
            throw e
        } catch (e: Exception) {
            stagedFile?.delete()
            _copyProgress.value = 0f
            Result.failure(e)
        }
    }

    suspend fun importModel(uri: Uri): Result<ModelInfo> = withContext(Dispatchers.IO) {
        val displayName = getFileNameFromUri(uri)
        val safeFileName = ModelImportPolicy.sanitizeGgufFileName(displayName)
            ?: return@withContext Result.failure(Exception("Select a valid GGUF model file."))

        // Each import gets its own staging file. Never derive a temporary path from
        // a provider-supplied display name and never overwrite an existing model.
        val tempFile = File(modelsDir, ".model-import-" + UUID.randomUUID().toString() + ".part")
        var committedFile: File? = null
        try {
            val expectedSize = getSizeFromUri(uri)
            if (expectedSize != null && expectedSize < 4L) {
                return@withContext Result.failure(Exception("Selected file is too small to be GGUF."))
            }

            val reserveBytes = 8L * 1024L * 1024L
            val availableBeforeCopy = modelsDir.usableSpace
            if (expectedSize != null && expectedSize > (availableBeforeCopy - reserveBytes).coerceAtLeast(0L)) {
                return@withContext Result.failure(
                    Exception("Not enough free storage to import this model. Free space and try again.")
                )
            }

            val copyResult = context.contentResolver.openInputStream(uri)?.use { input ->
                java.io.FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    val digest = MessageDigest.getInstance("SHA-256")
                    var copied = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        copied += count
                        if (modelsDir.usableSpace < reserveBytes) {
                            throw java.io.IOException("Import stopped to preserve 8 MiB of free storage.")
                        }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        if (expectedSize != null && expectedSize > 0L) {
                            _copyProgress.value = (copied.toDouble() / expectedSize.toDouble())
                                .coerceIn(0.0, 1.0).toFloat()
                        }
                    }
                    output.flush()
                    output.fd.sync()
                    val fingerprint = digest.digest().joinToString("") { byte ->
                        "%02x".format(byte.toInt() and 0xff)
                    }
                    copied to fingerprint
                }
            } ?: return@withContext Result.failure(Exception("Could not read selected file."))

            val copiedBytes = copyResult.first
            val copiedSha256 = copyResult.second
            if (expectedSize != null && copiedBytes != expectedSize) {
                throw java.io.IOException(
                    "Import incomplete: copied $copiedBytes of $expectedSize bytes. Check the source file and free storage."
                )
            }
            if (!validateGGUF(tempFile)) {
                throw java.io.IOException("Invalid GGUF file format.")
            }

            val modelInfo = modelRegistryMutex.withLock {
                val duplicate = chatRepository.getAllModelsSync().firstOrNull { existing ->
                    File(existing.path).isFile &&
                        ModelImportPolicy.hasSameFingerprint(existing.sha256, copiedSha256)
                }
                if (duplicate != null) {
                    throw java.io.IOException("This exact model is already imported as ${duplicate.name}.")
                }

                val destination = ModelImportPolicy.nextAvailableFile(modelsDir, safeFileName)
                if (!tempFile.renameTo(destination)) {
                    throw java.io.IOException("Could not finalise imported file.")
                }
                committedFile = destination

                try {
                    registerModelIfNeeded(destination, isBundled = false, sha256Override = copiedSha256)
                } catch (e: Exception) {
                    destination.delete()
                    committedFile = null
                    throw e
                }
            }

            _copyProgress.value = 1f
            Result.success(modelInfo)
        } catch (e: kotlinx.coroutines.CancellationException) {
            tempFile.delete()
            committedFile?.delete()
            _copyProgress.value = 0f
            throw e
        } catch (e: Exception) {
            tempFile.delete()
            committedFile?.delete()
            _copyProgress.value = 0f
            Result.failure(e)
        } finally {
            tempFile.delete()
        }
    }

    /** Size in bytes the source content provider declares for [uri], or null if unknown. */
    private fun getSizeFromUri(uri: Uri): Long? {
        return try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val sizeIndex = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                if (sizeIndex >= 0 && cursor.moveToFirst() && !cursor.isNull(sizeIndex)) {
                    cursor.getLong(sizeIndex).takeIf { it > 0 }
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    /** Register a completed Hub download staged inside the app-private models directory. */
    suspend fun registerDownloadedModel(file: File): Result<ModelInfo> = withContext(Dispatchers.IO) {
        try {
            val root = modelsDir.canonicalFile
            val candidate = file.canonicalFile
            require(candidate.parentFile == root && candidate.extension.equals("gguf", ignoreCase = true)) {
                "Downloaded model must be a GGUF inside the app-private models directory."
            }
            require(candidate.isFile && candidate.length() >= 4L) { "Downloaded model is empty." }
            require(validateGGUF(candidate)) { "Downloaded file failed GGUF header validation." }
            val fingerprint = calculateSha256(candidate)
            modelRegistryMutex.withLock {
                val duplicate = chatRepository.getAllModelsSync().firstOrNull { existing ->
                    ModelImportPolicy.hasSameFingerprint(existing.sha256, fingerprint)
                }
                if (duplicate != null && File(duplicate.path).isFile) {
                    // Queue recovery is idempotent: a crash after registration but before
                    // queue removal must not leave the completed item permanently failing.
                    if (File(duplicate.path).canonicalFile != candidate) {
                        require(candidate.delete()) { "Could not remove the already-imported duplicate download." }
                    }
                    Result.success(duplicate)
                } else {
                    Result.success(registerModelIfNeeded(candidate, isBundled = false, sha256Override = fingerprint))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun loadModel(
        modelId: Long,
        systemPrompt: String = "",
        conversationHistory: List<Pair<String, String>> = emptyList(),
        onSuccess: () -> Unit = {},
        onError: (Exception) -> Unit = {},
    ) {
        _modelState.value = ModelState.Loading

        val model = chatRepository.getModel(modelId)
        if (model == null) {
            _modelState.value = ModelState.Error("Model not found")
            onError(Exception("Model not found"))
            return
        }

        if (!File(model.path).exists()) {
            _modelState.value = ModelState.Error("Model file missing")
            onError(Exception("Model file missing at ${model.path}"))
            return
        }

        inferenceEngine.unloadModel()
        ensureBackendsLoaded()

        val savedPowerMode = settingsRepository.getModelPowerMode(ModelOptimizationPolicy.modelKey(model))
            ?.let(ModelPowerMode::fromStorage)
        val modelTuning = savedPowerMode?.let { mode ->
            runCatching {
                val runtimeReport = DeviceRuntimeInspector.inspect(context, getGpuDeviceInfo())
                ModelOptimizationPolicy.resolve(
                    model = model,
                    report = runtimeReport,
                    mode = mode,
                )
            }.onFailure { error ->
                android.util.Log.w(
                    "ModelManager",
                    "Could not resolve saved model power profile; using global inference settings.",
                    error,
                )
            }.getOrNull()
        }

        val params = SmolLM.InferenceParams(
            temperature = settingsRepository.temperature,
            topP = settingsRepository.topP,
            topK = settingsRepository.topK,
            minP = settingsRepository.minP,
            repeatPenalty = settingsRepository.repeatPenalty,
            contextSize = (modelTuning?.contextSize ?: settingsRepository.contextSize).toLong(),
            numThreads = modelTuning?.numThreads ?: settingsRepository.numThreads,
            numThreadsBatch = (modelTuning?.numThreads ?: settingsRepository.numThreads).coerceIn(
                1,
                Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            ),
            nGpuLayers = modelTuning?.gpuLayers ?: if (settingsRepository.useGpu) settingsRepository.gpuLayers else 0,
            useMmap = modelTuning?.useMmap ?: settingsRepository.useMmap,
            useMlock = modelTuning?.useMlock ?: settingsRepository.useMlock,
            kvCacheQ8 = modelTuning?.kvCacheQ8 ?: settingsRepository.kvCacheQ8,
            mmprojPath = settingsRepository.multimodalProjectorPath,
        )

        inferenceEngine.loadModel(
            modelPath = model.path,
            params = params,
            systemPrompt = systemPrompt,
            conversationHistory = conversationHistory,
            onSuccess = {
                _modelState.value = ModelState.Ready
                settingsRepository.activeModelId = modelId
                onSuccess()
            },
            onError = { e ->
                _modelState.value = ModelState.Error(e.message ?: "Unknown error")
                onError(e)
            }
        )
    }

    private fun ensureBackendsLoaded() {
        inferenceEngine.initBackends(context.applicationInfo.nativeLibraryDir ?: "")
    }

    /** GPU device description (e.g. "Adreno (TM) 640"), or "" if no usable GPU backend. */
    fun getGpuDeviceInfo(): String {
        ensureBackendsLoaded()
        return inferenceEngine.getGpuDeviceInfo()
    }

    /** Raw Vulkan driver and physical-device identifiers; empty when unavailable. */
    fun getGpuDriverInfo(): String {
        ensureBackendsLoaded()
        return inferenceEngine.getGpuDriverInfo()
    }

    /**
     * Registered ggml backends and the CPU feature variant picked for this device.
     * Intended for the settings/about screen so slow-inference reports can name the
     * variant that was actually selected.
     */
    fun getBackendInfo(): String {
        ensureBackendsLoaded()
        return inferenceEngine.getBackendInfo()
    }

    fun requestBenchmarkStop() = inferenceEngine.requestBenchmarkStop()

    fun prepareBenchmark() = inferenceEngine.prepareBenchmark()

    suspend fun resetBenchmark() = inferenceEngine.resetBenchmark()

    suspend fun runBenchmark(
        promptTokens: Int = 128,
        generationTokens: Int = 32,
        parallelSequences: Int = 1,
        repetitions: Int = 2
    ): String = inferenceEngine.runBenchmark(
        promptTokens = promptTokens,
        generationTokens = generationTokens,
        parallelSequences = parallelSequences,
        repetitions = repetitions
    )

    suspend fun unloadModel() {
        inferenceEngine.unloadModel()
        _modelState.value = ModelState.NotLoaded
    }

    suspend fun getAvailableModels(): List<ModelInfo> {
        val models = chatRepository.getAllModelsSync()
        for (model in models) {
            if (!File(model.path).exists()) {
                chatRepository.deleteModel(model.id)
            }
        }
        return chatRepository.getAllModelsSync()
    }

    suspend fun deleteModel(modelId: Long) {
        val model = chatRepository.getModel(modelId) ?: return
        if (model.isBundled) return

        val modelsRoot = modelsDir.canonicalFile
        val modelFile = File(model.path).canonicalFile
        // A database row must never make the app delete arbitrary files.
        if (modelFile.parentFile != modelsRoot || modelFile == modelsRoot) return

        if (settingsRepository.activeModelId == modelId) {
            unloadModel()
        }

        if (modelFile.exists() && !modelFile.delete()) return
        chatRepository.deleteModel(modelId)
        if (settingsRepository.activeModelId == modelId) {
            settingsRepository.activeModelId = -1
        }
    }

    /**
     * Serializes bundled registration with user imports and completed downloads.
     * If identical bytes already exist at another registered path, reuse that
     * model record instead of creating a duplicate database entry.
     */
    private suspend fun registerBundledModel(file: File, sha256: String): File =
        modelRegistryMutex.withLock {
            val canonicalFile = file.canonicalFile
            val duplicate = chatRepository.getAllModelsSync().firstOrNull { existing ->
                File(existing.path).isFile &&
                    ModelImportPolicy.hasSameFingerprint(existing.sha256, sha256)
            }
            if (duplicate != null) {
                // Keep existing user-owned model metadata unchanged, even when it
                // happens to be the exact same bytes as the bundled asset.
                File(duplicate.path).canonicalFile
            } else {
                val existingAtPath = chatRepository.getModelByPath(canonicalFile.absolutePath)
                if (existingAtPath != null && !existingAtPath.isBundled) {
                    canonicalFile
                } else {
                    registerModelIfNeeded(canonicalFile, isBundled = true, sha256Override = sha256)
                    canonicalFile
                }
            }
        }

    /**
     * Selects a safe destination, atomically publishes verified bytes, then registers
     * them under the same mutex used by user imports and Hub downloads. A file or
     * database row owned by a user is never overwritten by the bundled asset.
     */
    private suspend fun publishBundledModel(
        staging: File,
        preferredDestination: File,
        sha256: String
    ): File = modelRegistryMutex.withLock {
        val duplicate = chatRepository.getAllModelsSync().firstOrNull { existing ->
            File(existing.path).isFile &&
                ModelImportPolicy.hasSameFingerprint(existing.sha256, sha256)
        }
        if (duplicate != null) {
            if (!staging.delete() && staging.exists()) {
                throw IOException("Could not remove the duplicate staged bundled model.")
            }
            return@withLock File(duplicate.path).canonicalFile
        }

        val preferred = preferredDestination.canonicalFile
        val existingAtPath = chatRepository.getModelByPath(preferred.absolutePath)
        val pathIsUserOwned = (preferred.exists() || existingAtPath != null) &&
            existingAtPath?.isBundled != true
        val destination = if (pathIsUserOwned) {
            ModelImportPolicy.nextAvailableFile(modelsDir, preferred.name)
        } else {
            preferred
        }

        ModelImportPolicy.atomicReplaceStagedFile(staging, destination)
        try {
            registerModelIfNeeded(destination, isBundled = true, sha256Override = sha256)
            destination.canonicalFile
        } catch (failure: Exception) {
            destination.delete()
            throw failure
        }
    }

    private suspend fun registerModelIfNeeded(
        file: File,
        isBundled: Boolean,
        sha256Override: String? = null
    ): ModelInfo {
        var contextSize = 2048
        var chatTemplate = ""
        var architecture = ""
        var tensorCount = 0L
        try {
            GGUFReader().use { reader ->
                reader.load(file.absolutePath)
                contextSize = reader.getContextSize()
                    ?.coerceIn(1L, Int.MAX_VALUE.toLong())?.toInt() ?: 2048
                chatTemplate = reader.getChatTemplate() ?: ""
                architecture = reader.getArchitecture() ?: ""
                tensorCount = reader.getTensorCount()
            }
        } catch (_: Exception) {}

        val sha256 = sha256Override ?: calculateSha256(file)
        val existing = chatRepository.getModelByPath(file.absolutePath)
        val modelInfo = ModelInfo(
            id = existing?.id ?: 0L,
            name = file.nameWithoutExtension.replace("_", " ").replace("-", " "),
            path = file.absolutePath,
            sizeBytes = file.length(),
            contextSize = contextSize,
            chatTemplate = chatTemplate,
            architecture = architecture,
            tensorCount = tensorCount,
            sha256 = sha256,
            isBundled = isBundled
        )
        val id = chatRepository.addModel(modelInfo)
        val savedModel = modelInfo.copy(id = id)

        if (settingsRepository.activeModelId == -1L) {
            settingsRepository.activeModelId = id
        }

        return savedModel
    }

    private fun calculateSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { byte ->
            "%02x".format(byte.toInt() and 0xff)
        }
    }

    private fun validateGGUF(file: File): Boolean {
        return try {
            file.inputStream().use { input ->
                val magic = ByteArray(4)
                if (input.read(magic) != 4) return false
                magic[0] == 'G'.code.toByte() &&
                    magic[1] == 'G'.code.toByte() &&
                    magic[2] == 'U'.code.toByte() &&
                    magic[3] == 'F'.code.toByte()
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun getFileNameFromUri(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && cursor.moveToFirst()) {
                    cursor.getString(nameIndex)
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }
}
