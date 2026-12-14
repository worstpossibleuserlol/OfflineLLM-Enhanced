package com.jegly.offlineLLM.ui.screens

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jegly.offlineLLM.smollm.WhisperRuntime
import com.jegly.offlineLLM.smollm.WhisperWaveFileValidator
import com.jegly.offlineLLM.utils.NeuralTtsEngine
import com.jegly.offlineLLM.utils.NeuralTtsModelPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

data class SpeechStudioUiState(
    val whisperModelReady: Boolean = false,
    val audioFileReady: Boolean = false,
    val neuralTtsModelReady: Boolean = false,
    val isImporting: Boolean = false,
    val isTranscribing: Boolean = false,
    val isSynthesizing: Boolean = false,
    val transcript: String = "",
    val ttsText: String = "",
    val outputFile: File? = null,
    val status: String? = null,
    val error: String? = null
)

class SpeechStudioViewModel(application: Application) : AndroidViewModel(application) {
    private val root = File(application.filesDir, "speech-studio").apply { mkdirs() }
    private val whisperModel = File(root, "whisper-model.bin")
    private val wavInput = File(root, "input.wav")
    private val ttsModelDirectory = File(root, "neural-tts")
    private val wavOutput = File(root, "generated-speech.wav")
    private val _state = MutableStateFlow(SpeechStudioUiState())
    val state: StateFlow<SpeechStudioUiState> = _state

    init { refreshState() }

    fun updateTtsText(value: String) {
        _state.update { it.copy(ttsText = value.take(4_000)) }
    }

    fun importWhisperModel(uri: Uri) {
        importOperation("Importing Whisper model…") {
            require(queryName(uri).endsWith(".bin", ignoreCase = true)) {
                "Choose a Whisper GGML .bin model file."
            }
            copyUriAtomically(uri, whisperModel, MIN_WHISPER_BYTES, MAX_WHISPER_BYTES)
            refreshState()
            "Whisper model imported. Transcription runs fully on-device."
        }
    }

    fun importWavAudio(uri: Uri) {
        importOperation("Importing WAV audio…") {
            require(queryName(uri).endsWith(".wav", ignoreCase = true)) {
                "Choose a .wav audio file. This Whisper path does not accept MP3 or compressed audio."
            }
            copyUriAtomically(uri, wavInput, 44L, WhisperWaveFileValidator.MAX_AUDIO_BYTES)
            val info = WhisperWaveFileValidator.inspect(wavInput)
            refreshState()
            "WAV ready: " + info.sampleRate + " Hz, " + info.channels + " channel(s), PCM " + info.bitsPerSample + "-bit."
        }
    }

    fun importNeuralTtsFolder(treeUri: Uri) {
        importOperation("Importing neural TTS voice…") {
            val context = getApplication<Application>()
            val tree = DocumentFile.fromTreeUri(context, treeUri)
                ?: throw IOException("The selected folder could not be opened.")
            require(tree.isDirectory) { "Select a VITS model folder." }
            val modelDocument = tree.findFile("model.onnx")
                ?: throw IOException("The selected folder needs model.onnx at its top level.")
            val tokensDocument = tree.findFile("tokens.txt")
                ?: throw IOException("The selected folder needs tokens.txt at its top level.")
            val lexiconDocument = tree.findFile("lexicon.txt")

            val staging = File(root, "tts-import-" + UUID.randomUUID().toString()).apply { mkdirs() }
            try {
                copyDocumentAtomically(modelDocument, File(staging, "model.onnx"), MAX_TTS_MODEL_BYTES)
                copyDocumentAtomically(tokensDocument, File(staging, "tokens.txt"), MAX_TTS_METADATA_BYTES)
                if (lexiconDocument != null) {
                    copyDocumentAtomically(lexiconDocument, File(staging, "lexicon.txt"), MAX_TTS_METADATA_BYTES)
                }
                NeuralTtsModelPolicy.inspect(staging)
                if (ttsModelDirectory.exists() && !ttsModelDirectory.deleteRecursively()) {
                    throw IOException("Could not replace the previous neural TTS model.")
                }
                if (!staging.renameTo(ttsModelDirectory)) {
                    throw IOException("Could not finalize the imported neural TTS model.")
                }
            } catch (e: Exception) {
                staging.deleteRecursively()
                throw e
            }
            refreshState()
            "Neural TTS VITS voice imported into app-private storage."
        }
    }

    fun transcribe(language: String = "auto", threads: Int = 2) {
        if (_state.value.isTranscribing) return
        if (!whisperModel.isFile || !wavInput.isFile) {
            _state.update { it.copy(error = "Import a Whisper model and a PCM16 WAV file first.") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isTranscribing = true, error = null, status = "Running bundled Whisper locally…") }
            try {
                val result = withContext(Dispatchers.IO) {
                    WhisperRuntime().transcribe(whisperModel, wavInput, language, threads)
                }
                _state.update {
                    it.copy(
                        isTranscribing = false,
                        transcript = result,
                        status = "Transcription complete. Review the text before using it."
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(isTranscribing = false, error = e.message ?: "Whisper transcription failed.", status = null)
                }
            }
        }
    }

    fun synthesize(speed: Float = 1.0f, threads: Int = 2) {
        if (_state.value.isSynthesizing) return
        val text = _state.value.ttsText
        if (!ttsModelDirectory.isDirectory) {
            _state.update { it.copy(error = "Import a neural TTS VITS voice folder first.") }
            return
        }
        if (text.isBlank()) {
            _state.update { it.copy(error = "Enter text to synthesize.") }
            return
        }
        viewModelScope.launch {
            _state.update {
                it.copy(isSynthesizing = true, error = null, status = "Generating speech locally…", outputFile = null)
            }
            try {
                val output = withContext(Dispatchers.IO) {
                    NeuralTtsEngine.synthesize(ttsModelDirectory, text, wavOutput, speed, threads)
                }
                _state.update {
                    it.copy(
                        isSynthesizing = false,
                        outputFile = output,
                        status = "Neural speech generated as a local WAV file."
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(isSynthesizing = false, error = e.message ?: "Neural TTS failed.", status = null)
                }
            }
        }
    }

    private fun importOperation(label: String, operation: suspend () -> String) {
        if (_state.value.isImporting) return
        viewModelScope.launch {
            _state.update { it.copy(isImporting = true, error = null, status = label) }
            try {
                val result = withContext(Dispatchers.IO) { operation() }
                _state.update { it.copy(isImporting = false, status = result) }
            } catch (e: Exception) {
                _state.update { it.copy(isImporting = false, error = e.message ?: "Import failed.", status = null) }
            }
        }
    }

    private fun refreshState() {
        _state.update {
            it.copy(
                whisperModelReady = whisperModel.isFile && whisperModel.length() in MIN_WHISPER_BYTES..MAX_WHISPER_BYTES,
                audioFileReady = wavInput.isFile && runCatching { WhisperWaveFileValidator.inspect(wavInput) }.isSuccess,
                neuralTtsModelReady = runCatching { NeuralTtsModelPolicy.inspect(ttsModelDirectory) }.isSuccess,
                outputFile = wavOutput.takeIf { file -> file.isFile && file.length() > 44L }
            )
        }
    }

    private fun queryName(uri: Uri): String {
        val resolver = getApplication<Application>().contentResolver
        return resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (column >= 0 && cursor.moveToFirst()) cursor.getString(column).orEmpty() else ""
        }
    }

    private fun copyUriAtomically(uri: Uri, destination: File, minimumBytes: Long, maximumBytes: Long) {
        val context = getApplication<Application>()
        val resolver = context.contentResolver
        val size = resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            val column = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (column >= 0 && cursor.moveToFirst()) cursor.getLong(column).takeIf { it >= 0L } else null
        }
        if (size != null) {
            require(size in minimumBytes..maximumBytes) { "Selected file is outside the supported size range." }
            require(context.filesDir.usableSpace >= size + STORAGE_RESERVE_BYTES) {
                "Not enough free storage for this file and the safety reserve."
            }
        }

        val temporary = File(root, destination.name + ".import-" + UUID.randomUUID().toString())
        var total = 0L
        try {
            val input = resolver.openInputStream(uri) ?: throw IOException("The selected file could not be opened.")
            input.use { source ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= maximumBytes) { "Selected file exceeds the import limit." }
                        require(context.filesDir.usableSpace >= STORAGE_RESERVE_BYTES) {
                            "Storage reserve reached during import."
                        }
                        output.write(buffer, 0, count)
                    }
                    output.flush()
                    output.fd.sync()
                }
            }
            require(total in minimumBytes..maximumBytes) { "Selected file is outside the supported size range." }
            if (destination.exists() && !destination.delete()) throw IOException("Could not replace the previous file.")
            if (!temporary.renameTo(destination)) throw IOException("Could not finalize the imported file.")
        } catch (e: Exception) {
            temporary.delete()
            throw e
        }
    }

    private fun copyDocumentAtomically(document: DocumentFile, destination: File, maximumBytes: Long) {
        require(document.isFile) { "Expected a regular file in the selected TTS folder." }
        val reportedSize = document.length()
        if (reportedSize >= 0L) require(reportedSize in 1L..maximumBytes) {
            "TTS file exceeds its allowed size."
        }
        val temporary = File(destination.parentFile, destination.name + ".tmp")
        var total = 0L
        try {
            val input = getApplication<Application>().contentResolver.openInputStream(document.uri)
                ?: throw IOException("Could not read " + destination.name + ".")
            input.use { source ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= maximumBytes) { destination.name + " exceeds its allowed size." }
                        output.write(buffer, 0, count)
                    }
                    output.flush()
                    output.fd.sync()
                }
            }
            require(total > 0L) { destination.name + " is empty." }
            if (destination.exists() && !destination.delete()) throw IOException("Could not replace " + destination.name + ".")
            if (!temporary.renameTo(destination)) throw IOException("Could not finalize " + destination.name + ".")
        } catch (e: Exception) {
            temporary.delete()
            throw e
        }
    }

    companion object {
        private const val MIN_WHISPER_BYTES = 10L * 1024L * 1024L
        private const val MAX_WHISPER_BYTES = 2L * 1024L * 1024L * 1024L
        private const val MAX_TTS_MODEL_BYTES = 1024L * 1024L * 1024L
        private const val MAX_TTS_METADATA_BYTES = 32L * 1024L * 1024L
        private const val STORAGE_RESERVE_BYTES = 32L * 1024L * 1024L
    }
}
