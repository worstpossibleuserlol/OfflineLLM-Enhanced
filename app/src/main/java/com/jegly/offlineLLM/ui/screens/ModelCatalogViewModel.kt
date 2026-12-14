package com.jegly.offlineLLM.ui.screens

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jegly.offlineLLM.ai.HubModel
import com.jegly.offlineLLM.ai.HubModelFile
import com.jegly.offlineLLM.ai.HuggingFaceModelCatalog
import com.jegly.offlineLLM.ai.ModelManager
import com.jegly.offlineLLM.ai.ResumableHuggingFaceDownloader
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

data class ModelCatalogUiState(
    val query: String = "",
    val models: List<HubModel> = emptyList(),
    val selectedModel: HubModel? = null,
    val files: List<HubModelFile> = emptyList(),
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
    private val _state = MutableStateFlow(ModelCatalogUiState())
    val state: StateFlow<ModelCatalogUiState> = _state
    private var downloadJob: Job? = null
    private var searchJob: Job? = null

    init {
        search("")
    }

    fun setQuery(value: String) {
        _state.update { it.copy(query = value.take(120)) }
    }

    fun search(query: String = _state.value.query) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _state.update { it.copy(isSearching = true, error = null, status = null, selectedModel = null, files = emptyList()) }
            try {
                val results = withContext(Dispatchers.IO) { catalog.search(query) }
                _state.update { it.copy(models = results, isSearching = false) }
                if (results.isEmpty()) _state.update {
                    it.copy(status = "No public GGUF repositories matched this search.")
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                _state.update { it.copy(isSearching = false, error = e.message ?: "Could not reach Hugging Face.") }
            }
        }
    }

    fun selectModel(model: HubModel) {
        if (model.gated) {
            _state.update { it.copy(selectedModel = model, files = emptyList(), error = "This repository is gated. Sign-in and license acceptance are not supported in this public catalogue.") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(selectedModel = model, files = emptyList(), isLoadingFiles = true, error = null, status = null) }
            try {
                val files = withContext(Dispatchers.IO) { catalog.listGgufFiles(model) }
                _state.update { it.copy(files = files, isLoadingFiles = false) }
                if (files.isEmpty()) _state.update { it.copy(status = "This repository has no downloadable GGUF files.") }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                _state.update { it.copy(isLoadingFiles = false, error = e.message ?: "Could not read repository files.") }
            }
        }
    }

    fun download(file: HubModelFile) {
        if (downloadJob?.isActive == true) return
        downloadJob = viewModelScope.launch {
            _state.update { it.copy(isDownloading = true, downloadProgress = 0f, error = null, status = "Starting download…") }
            try {
                val localFile = withContext(Dispatchers.IO) {
                    downloader.download(file) { progress ->
                        _state.update { it.copy(downloadProgress = progress) }
                    }
                }
                val result = withContext(Dispatchers.IO) { modelManager.registerDownloadedModel(localFile) }
                val model = result.getOrElse { throw it }
                _state.update {
                    it.copy(
                        isDownloading = false,
                        downloadProgress = 1f,
                        status = "Imported " + model.name + ". Select it in Settings to load it."
                    )
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                _state.update { it.copy(isDownloading = false, status = "Download paused. Tap resume to continue from saved partial bytes.") }
                throw cancelled
            } catch (e: Exception) {
                _state.update { it.copy(isDownloading = false, error = e.message ?: "Model download failed.") }
            }
        }
    }

    fun pauseDownload() {
        downloadJob?.cancel()
    }
}
