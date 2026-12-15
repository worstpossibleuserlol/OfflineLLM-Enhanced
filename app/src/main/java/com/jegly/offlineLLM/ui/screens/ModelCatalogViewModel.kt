package com.jegly.offlineLLM.ui.screens

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jegly.offlineLLM.ai.HubModel
import com.jegly.offlineLLM.ai.HubModelFile
import com.jegly.offlineLLM.ai.HuggingFaceModelCatalog
import com.jegly.offlineLLM.ai.ModelDownloadQueueStore
import com.jegly.offlineLLM.ai.ModelDownloadIdentityPolicy
import com.jegly.offlineLLM.ai.ModelManager
import com.jegly.offlineLLM.ai.ResumableHuggingFaceDownloader
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

data class ModelCatalogUiState(
    val query: String = "",
    val models: List<HubModel> = emptyList(),
    val selectedModel: HubModel? = null,
    val files: List<HubModelFile> = emptyList(),
    val downloadQueue: List<HubModelFile> = emptyList(),
    val activeDownload: HubModelFile? = null,
    val isSearching: Boolean = false,
    val isLoadingFiles: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val status: String? = null,
    val error: String? = null
)

@HiltViewModel
class ModelCatalogViewModel @Inject constructor(
    application: Application,
    private val modelManager: ModelManager
) : AndroidViewModel(application) {
    private val catalog = HuggingFaceModelCatalog()
    private val modelsDirectory = File(application.filesDir, "models").apply { mkdirs() }
    private val downloader = ResumableHuggingFaceDownloader(modelsDirectory)
    private val queueStore = ModelDownloadQueueStore(File(application.filesDir, "download-queue.json"))
    private val queueMutex = Mutex()
    private val _state = MutableStateFlow(ModelCatalogUiState(downloadQueue = queueStore.load()))
    val state: StateFlow<ModelCatalogUiState> = _state
    private var downloadJob: Job? = null
    private var searchJob: Job? = null
    private var fileListingJob: Job? = null
    private var fileListingRequestId: Long = 0L

    private fun invalidateFileListing() {
        fileListingRequestId++
        fileListingJob?.cancel()
        fileListingJob = null
    }

    fun setQuery(value: String) {
        _state.update { it.copy(query = value.take(120)) }
    }

    fun search(query: String = _state.value.query) {
        invalidateFileListing()
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isSearching = true,
                    isLoadingFiles = false,
                    error = null,
                    status = null,
                    selectedModel = null,
                    files = emptyList()
                )
            }
            try {
                val results = withContext(Dispatchers.IO) { catalog.search(query) }
                _state.update { it.copy(models = results, isSearching = false) }
                if (results.isEmpty()) _state.update { it.copy(status = "No public GGUF repositories matched this search.") }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                _state.update { it.copy(isSearching = false, error = e.message ?: "Could not reach Hugging Face.") }
            }
        }
    }

    fun selectModel(model: HubModel) {
        invalidateFileListing()
        val requestId = fileListingRequestId
        if (model.gated) {
            _state.update {
                it.copy(
                    selectedModel = model,
                    files = emptyList(),
                    isLoadingFiles = false,
                    error = "This repository is gated. Sign-in and license acceptance are not supported in this public catalogue."
                )
            }
            return
        }
        fileListingJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    selectedModel = model,
                    files = emptyList(),
                    isLoadingFiles = true,
                    error = null,
                    status = null
                )
            }
            try {
                val files = withContext(Dispatchers.IO) { catalog.listGgufFiles(model) }
                if (!ModelCatalogSelectionPolicy.shouldApplyFileResponse(
                        requestId = requestId,
                        activeRequestId = fileListingRequestId,
                        selectedModelId = _state.value.selectedModel?.id,
                        responseModelId = model.id
                    )
                ) return@launch

                _state.update { it.copy(files = files, isLoadingFiles = false) }
                if (files.isEmpty()) {
                    _state.update { it.copy(status = "This repository has no downloadable GGUF files.") }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                if (ModelCatalogSelectionPolicy.shouldApplyFileResponse(
                        requestId = requestId,
                        activeRequestId = fileListingRequestId,
                        selectedModelId = _state.value.selectedModel?.id,
                        responseModelId = model.id
                    )
                ) {
                    _state.update {
                        it.copy(isLoadingFiles = false, error = e.message ?: "Could not read repository files.")
                    }
                }
            }
        }
    }

    /** Add a model to the persistent queue. Downloads remain strictly user initiated. */
    fun download(file: HubModelFile) {
        viewModelScope.launch {
            try {
                queueMutex.withLock {
                    val current = _state.value.downloadQueue
                    if (current.any { ModelDownloadIdentityPolicy.matches(it, file) }) {
                        _state.update { it.copy(status = "That model is already in the download queue.") }
                        return@withLock
                    }
                    val updated = current + file
                    withContext(Dispatchers.IO) { queueStore.save(updated) }
                    _state.update { it.copy(downloadQueue = updated, error = null, status = "Added ${file.filename} to the queue.") }
                }
                startQueue()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: "Could not update the download queue.") }
            }
        }
    }

    /** Resume queued and partially downloaded files after a pause or app restart. */
    fun resumeDownloads() {
        startQueue()
    }

    fun removeQueuedDownload(file: HubModelFile) {
        if (_state.value.activeDownload?.let { ModelDownloadIdentityPolicy.matches(it, file) } == true) return
        viewModelScope.launch {
            try {
                queueMutex.withLock {
                    val updated = _state.value.downloadQueue.filterNot {
                        ModelDownloadIdentityPolicy.matches(it, file)
                    }
                    withContext(Dispatchers.IO) { queueStore.save(updated) }
                    _state.update { it.copy(downloadQueue = updated, status = "Removed ${file.filename} from the queue.") }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: "Could not update the download queue.") }
            }
        }
    }

    private fun startQueue() {
        if (downloadJob?.isActive == true) return
        downloadJob = viewModelScope.launch {
            _state.update { it.copy(isDownloading = true, error = null) }
            try {
                while (true) {
                    val file = _state.value.downloadQueue.firstOrNull() ?: break
                    _state.update { it.copy(activeDownload = file, downloadProgress = 0f) }
                    val localFile = withContext(Dispatchers.IO) {
                        downloader.download(file) { progress ->
                            _state.update { it.copy(downloadProgress = progress) }
                        }
                    }
                    val result = modelManager.registerDownloadedModel(localFile)
                    val model = result.getOrElse { throw it }

                    queueMutex.withLock {
                        val current = _state.value.downloadQueue
                        val updated = current.filterNot {
                            ModelDownloadIdentityPolicy.matches(it, file)
                        }
                        withContext(Dispatchers.IO) { queueStore.save(updated) }
                        _state.update {
                            it.copy(
                                downloadQueue = updated,
                                activeDownload = null,
                                downloadProgress = 0f,
                                status = "Imported ${model.name}. Select it in Settings to load it."
                            )
                        }
                    }
                }
                _state.update {
                    it.copy(
                        isDownloading = false,
                        activeDownload = null,
                        downloadProgress = 0f,
                        status = if (it.downloadQueue.isEmpty()) "Download queue is complete." else it.status
                    )
                }
            } catch (cancelled: CancellationException) {
                _state.update {
                    it.copy(
                        isDownloading = false,
                        activeDownload = null,
                        downloadProgress = 0f,
                        status = "Download paused. Your queue and partial bytes are saved; tap Resume to continue."
                    )
                }
                throw cancelled
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isDownloading = false,
                        activeDownload = null,
                        downloadProgress = 0f,
                        error = e.message ?: "Model download failed.",
                        status = "The failed item remains queued. Fix the issue and tap Resume to retry."
                    )
                }
            }
        }
    }

    fun pauseDownload() {
        downloadJob?.cancel()
    }
}