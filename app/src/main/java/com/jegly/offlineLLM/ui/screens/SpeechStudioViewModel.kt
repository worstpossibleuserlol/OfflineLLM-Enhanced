package com.jegly.offlineLLM.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jegly.offlineLLM.smollm.WhisperRuntime
import com.jegly.offlineLLM.smollm.WhisperWaveFileValidator
import com.jegly.offlineLLM.utils.NeuralTtsEngine
import com.jegly.offlineLLM.utils.NeuralTtsModelPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.UUID

data class SpeechStudioUiState(
    val whisperModelReady: Boolean = false,
    val audioFileReady: Boolean = false,
    val neuralTtsModelReady: Boolean = false,
    val isImporting: Boolean = false,
    val isTranscribing: Boolean = false,
    val isSynthesizing: Boolean = false,
    val isRecording: Boolean = false,
    val recordingDurationSeconds: Int = 0,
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
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var stopRequested = false
    private var recordingJob: Job? = null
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

            val topLevelFiles = tree.listFiles().filter { it.isFile }
            val modelDocuments = topLevelFiles.filter {
                it.name?.endsWith(".onnx", ignoreCase = true) == true
            }
            require(modelDocuments.size == 1) {
                "This VITS profile expects exactly one .onnx model file in the selected folder."
            }
            val tokensDocument = topLevelFiles.firstOrNull {
                it.name.equals("tokens.txt", ignoreCase = true)
            } ?: throw IOException("The selected folder needs tokens.txt at its top level.")
            val lexiconDocument = topLevelFiles.firstOrNull {
                it.name.equals("lexicon.txt", ignoreCase = true)
            }

            val staging = File(root, "tts-import-" + UUID.randomUUID().toString()).apply { mkdirs() }
            try {
                copyDocumentAtomically(modelDocuments.single(), File(staging, "model.onnx"), MAX_TTS_MODEL_BYTES)
                copyDocumentAtomically(tokensDocument, File(staging, "tokens.txt"), MAX_TTS_METADATA_BYTES)
                if (lexiconDocument != null) {
                    copyDocumentAtomically(lexiconDocument, File(staging, "lexicon.txt"), MAX_TTS_METADATA_BYTES)
                }
                NeuralTtsModelPolicy.inspect(staging)

                val backup = File(root, "tts-backup-" + UUID.randomUUID().toString())
                if (ttsModelDirectory.exists() && !ttsModelDirectory.renameTo(backup)) {
                    throw IOException("Could not safely stage the previous neural TTS model.")
                }
                if (!staging.renameTo(ttsModelDirectory)) {
                    if (backup.exists()) backup.renameTo(ttsModelDirectory)
                    throw IOException("Could not finalize the imported neural TTS model.")
                }
                backup.deleteRecursively()
            } catch (e: Exception) {
                staging.deleteRecursively()
                throw e
            }
            refreshState()
            "Neural TTS VITS voice imported into app-private storage."
        }
    }

    @SuppressLint("MissingPermission")
    fun startRecording() {
        if (_state.value.isRecording || _state.value.isImporting || _state.value.isTranscribing) return
        if (recordingJob?.isActive == true) return

        stopRequested = false
        recordingJob = viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            if (ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                _state.update {
                    it.copy(
                        isRecording = false,
                        error = "Microphone permission is not granted. Allow microphone access and try again.",
                        status = null
                    )
                }
                return@launch
            }

            val sampleRate = RECORDING_SAMPLE_RATE
            val minimumBuffer = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minimumBuffer <= 0) {
                _state.update { it.copy(error = "This device cannot initialize 16 kHz PCM recording.") }
                return@launch
            }

            val audioRecord = try {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minimumBuffer, 8_192)
                )
            } catch (e: SecurityException) {
                _state.update {
                    it.copy(
                        isRecording = false,
                        error = "Microphone permission was revoked. Allow microphone access and try again.",
                        status = null
                    )
                }
                return@launch
            }
            if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                audioRecord.release()
                _state.update { it.copy(error = "Microphone recorder could not initialize.") }
                return@launch
            }

            val temporary = File(root, "recording-" + UUID.randomUUID().toString() + ".wav.part")
            var dataBytes = 0L
            val buffer = ByteArray(maxOf(minimumBuffer, 8_192))
            try {
                RandomAccessFile(temporary, "rw").use { output ->
                    output.setLength(0L)
                    output.write(ByteArray(WAV_HEADER_BYTES))
                    recorder = audioRecord
                    audioRecord.startRecording()
                    _state.update {
                        it.copy(
                            isRecording = true,
                            recordingDurationSeconds = 0,
                            error = null,
                            status = "Recording locally. Stop to finish the WAV file."
                        )
                    }

                    var lastUiUpdate = System.currentTimeMillis()
                    while (isActive && !stopRequested && dataBytes < MAX_RECORDING_BYTES) {
                        val count = audioRecord.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
                        if (count < 0) throw IOException("Microphone read failed (code " + count + ").")
                        if (count == 0) continue
                        val writable = minOf(count.toLong(), MAX_RECORDING_BYTES - dataBytes).toInt()
                        output.write(buffer, 0, writable)
                        dataBytes += writable
                        val now = System.currentTimeMillis()
                        if (now - lastUiUpdate >= 500L) {
                            val seconds = (dataBytes / BYTES_PER_SECOND).toInt()
                            _state.update { it.copy(recordingDurationSeconds = seconds) }
                            lastUiUpdate = now
                        }
                    }

                    audioRecord.stop()
                    writeWavHeader(output, dataBytes, sampleRate)
                    output.fd.sync()
                }

                if (dataBytes < MIN_RECORDING_BYTES) {
                    temporary.delete()
                    _state.update {
                        it.copy(
                            isRecording = false,
                            recordingDurationSeconds = 0,
                            error = "Recording was too short. Record at least half a second."
                        )
                    }
                } else {
                    if (wavInput.exists() && !wavInput.delete()) throw IOException("Could not replace the previous WAV recording.")
                    if (!temporary.renameTo(wavInput)) throw IOException("Could not finalize the recorded WAV file.")
                    refreshState()
                    _state.update {
                        it.copy(
                            isRecording = false,
                            recordingDurationSeconds = (dataBytes / BYTES_PER_SECOND).toInt(),
                            status = "Recording saved as a valid local PCM16 WAV file."
                        )
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                temporary.delete()
                throw cancelled
            } catch (e: Exception) {
                temporary.delete()
                _state.update {
                    it.copy(
                        isRecording = false,
                        recordingDurationSeconds = 0,
                        error = if (e is SecurityException) "Microphone permission was revoked. Allow microphone access and try again." else e.message ?: "Audio recording failed.",
                        status = null
                    )
                }
            } finally {
                recorder = null
                runCatching { if (audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) audioRecord.stop() }
                audioRecord.release()
                _state.update { it.copy(isRecording = false) }
            }
        }
    }

    fun stopRecording() {
        // Let the current blocking read return its final PCM block. The recording
        // coroutine writes the WAV header and stops/releases AudioRecord itself.
        stopRequested = true
    }

    private fun writeWavHeader(output: RandomAccessFile, dataBytes: Long, sampleRate: Int) {
        require(dataBytes in 1L..MAX_RECORDING_BYTES && dataBytes <= Int.MAX_VALUE - 36L) {
            "Recorded audio exceeds the supported WAV size."
        }
        output.seek(0L)
        output.writeBytes("RIFF")
        writeLittleEndianInt(output, (dataBytes + 36L).toInt())
        output.writeBytes("WAVE")
        output.writeBytes("fmt ")
        writeLittleEndianInt(output, 16)
        writeLittleEndianShort(output, 1)
        writeLittleEndianShort(output, 1)
        writeLittleEndianInt(output, sampleRate)
        writeLittleEndianInt(output, sampleRate * 2)
        writeLittleEndianShort(output, 2)
        writeLittleEndianShort(output, 16)
        output.writeBytes("data")
        writeLittleEndianInt(output, dataBytes.toInt())
    }

    private fun writeLittleEndianInt(output: RandomAccessFile, value: Int) {
        output.write(value and 0xff)
        output.write((value ushr 8) and 0xff)
        output.write((value ushr 16) and 0xff)
        output.write((value ushr 24) and 0xff)
    }

    private fun writeLittleEndianShort(output: RandomAccessFile, value: Int) {
        output.write(value and 0xff)
        output.write((value ushr 8) and 0xff)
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
        val displayName: String? = resolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
        }
        return displayName.orEmpty()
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

    override fun onCleared() {
        stopRecording()
        recordingJob?.cancel()
        super.onCleared()
    }

    companion object {
        private const val RECORDING_SAMPLE_RATE = 16_000
        private const val BYTES_PER_SECOND = RECORDING_SAMPLE_RATE * 2L
        private const val WAV_HEADER_BYTES = 44
        private const val MIN_RECORDING_BYTES = BYTES_PER_SECOND / 2L
        private const val MAX_RECORDING_BYTES = BYTES_PER_SECOND * 15L * 60L
        private const val MIN_WHISPER_BYTES = 10L * 1024L * 1024L
        private const val MAX_WHISPER_BYTES = 2L * 1024L * 1024L * 1024L
        private const val MAX_TTS_MODEL_BYTES = 1024L * 1024L * 1024L
        private const val MAX_TTS_METADATA_BYTES = 32L * 1024L * 1024L
        private const val STORAGE_RESERVE_BYTES = 32L * 1024L * 1024L
    }
}
