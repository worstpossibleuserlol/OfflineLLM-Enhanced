package com.jegly.offlineLLM.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeechStudioScreen(
    onNavigateBack: () -> Unit,
    viewModel: SpeechStudioViewModel = viewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var language by rememberSaveable { mutableStateOf("auto") }
    var speed by rememberSaveable { mutableStateOf(1.0f) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { player?.stop() }
            player?.release()
            player = null
        }
    }

    val microphonePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.startRecording()
    }

    val whisperModelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let(viewModel::importWhisperModel)
    }
    val wavPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let(viewModel::importWavAudio)
    }
    val ttsFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        uri?.let(viewModel::importNeuralTtsFolder)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Speech Studio") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "Offline speech tools. Whisper and neural TTS run locally. Model weights are imported by you and kept in app-private storage; they are not bundled in the APK.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text("Whisper speech-to-text", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                if (state.whisperModelReady) "Whisper model: imported" else "Whisper model: not imported",
                style = MaterialTheme.typography.bodySmall,
                color = if (state.whisperModelReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = { whisperModelPicker.launch(arrayOf("application/octet-stream", "*/*")) },
                enabled = !state.isImporting,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Import Whisper .bin model") }

            Text(
                if (state.audioFileReady) "Input audio: valid PCM16 WAV" else "Input audio: not imported",
                style = MaterialTheme.typography.bodySmall,
                color = if (state.audioFileReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = { wavPicker.launch(arrayOf("audio/wav", "audio/x-wav", "*/*")) },
                enabled = !state.isImporting,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Import PCM16 WAV audio") }

            Button(
                onClick = {
                    if (state.isRecording) {
                        viewModel.stopRecording()
                    } else if (
                        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                        PackageManager.PERMISSION_GRANTED
                    ) {
                        viewModel.startRecording()
                    } else {
                        microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                enabled = !state.isImporting && !state.isTranscribing,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (state.isRecording) {
                        "Stop recording · " + state.recordingDurationSeconds + "s"
                    } else {
                        "Record 16 kHz audio"
                    }
                )
            }
            if (state.isRecording) {
                Text(
                    "Recording locally. The microphone is active until you press Stop.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            OutlinedTextField(
                value = language,
                onValueChange = { value ->
                    language = value.filter(Char::isLetter).take(3).lowercase().ifBlank { "auto" }
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Whisper language code (auto, en, id…)") },
                singleLine = true
            )
            Button(
                onClick = { viewModel.transcribe(language) },
                enabled = state.whisperModelReady && state.audioFileReady && !state.isTranscribing && !state.isRecording,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (state.isTranscribing) "Transcribing…" else "Transcribe offline") }

            if (state.transcript.isNotBlank()) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Transcription", style = MaterialTheme.typography.titleSmall)
                        Text(state.transcript, style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = {
                            val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            clipboard.setPrimaryClip(
                                android.content.ClipData.newPlainText("Whisper transcription", state.transcript)
                            )
                        }) { Text("Copy transcription") }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text("Neural text-to-speech", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                if (state.neuralTtsModelReady) "VITS voice model: imported" else "VITS voice model: not imported",
                style = MaterialTheme.typography.bodySmall,
                color = if (state.neuralTtsModelReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = { ttsFolderPicker.launch(null) },
                enabled = !state.isImporting,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Import VITS model folder") }

            OutlinedTextField(
                value = state.ttsText,
                onValueChange = viewModel::updateTtsText,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Text to speak") },
                minLines = 3,
                maxLines = 7
            )
            Text("Speech speed: " + "%.1f".format(speed) + "×")
            Slider(
                value = speed,
                onValueChange = { speed = it },
                valueRange = 0.5f..2.0f,
                steps = 14
            )
            Button(
                onClick = { viewModel.synthesize(speed) },
                enabled = state.neuralTtsModelReady && state.ttsText.isNotBlank() && !state.isSynthesizing,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (state.isSynthesizing) "Generating speech…" else "Generate neural speech") }

            state.outputFile?.let { file ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Generated WAV · " + (file.length() / 1024) + " KiB",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall
                    )
                    TextButton(onClick = {
                        runCatching { player?.stop() }
                        player?.release()
                        player = MediaPlayer().apply {
                            setDataSource(file.absolutePath)
                            setOnPreparedListener { mediaPlayer -> mediaPlayer.start() }
                            prepareAsync()
                        }
                    }) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                        Text("Play")
                    }
                }
            }

            if (state.isImporting || state.isTranscribing || state.isSynthesizing || state.isRecording) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                CircularProgressIndicator()
            }
            state.status?.let {
                Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
            }
            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
