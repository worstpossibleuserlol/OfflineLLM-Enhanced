package com.jegly.offlineLLM.ui.screens

import android.os.Build
import com.jegly.offlineLLM.ai.LocalMemoryPolicy
import com.jegly.offlineLLM.ai.ModelPowerMode

import androidx.compose.material3.ExposedDropdownMenu
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jegly.offlineLLM.ai.SystemPrompts
import com.jegly.offlineLLM.ai.ModelCompatibilityAdvisor
import com.jegly.offlineLLM.ai.ModelFitInput
import com.jegly.offlineLLM.ai.RuntimePackageInspector
import com.jegly.offlineLLM.ai.RuntimeAvailability
import com.jegly.offlineLLM.utils.DiagnosticReportFormatter
import com.jegly.offlineLLM.utils.DiagnosticReportInput
import com.jegly.offlineLLM.ui.theme.AppFont
import com.jegly.offlineLLM.ui.theme.CatppuccinAccent
import com.jegly.offlineLLM.ui.theme.CatppuccinFlavor
import com.jegly.offlineLLM.ui.theme.DraculaAccent
import com.jegly.offlineLLM.ui.theme.PtyxisPalette
import com.jegly.offlineLLM.ui.theme.ThemeMode
import com.jegly.offlineLLM.ui.theme.accentColors
import com.jegly.offlineLLM.ui.theme.catppuccinAccentColor
import com.jegly.offlineLLM.ui.theme.catppuccinFlavorFromKey
import com.jegly.offlineLLM.ui.theme.draculaAccentColor
import com.jegly.offlineLLM.utils.FileUtils
import com.jegly.offlineLLM.utils.DeviceRuntimeInspector
import com.jegly.offlineLLM.utils.DeviceRuntimeReport
import com.jegly.offlineLLM.utils.GenerationHistory
import com.jegly.offlineLLM.utils.GenerationSample
import com.jegly.offlineLLM.utils.CrashReportStore
import com.jegly.offlineLLM.utils.UiFramePacingMonitor
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit,
    onNavigateToAbout: () -> Unit = {},
    onNavigateToHelp: () -> Unit = {},
    onNavigateToModelCatalog: () -> Unit = {},
    onNavigateToSpeechStudio: () -> Unit = {},
    onNavigateToSelfEvaluationTraining: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val framePacing by UiFramePacingMonitor.snapshot.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    var runtimeReport by remember { mutableStateOf<DeviceRuntimeReport?>(null) }
    var recentBenchmarks by remember { mutableStateOf<List<GenerationSample>>(emptyList()) }
    var latestCrashReport by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(uiState.backendInfo) {
        val snapshot = withContext(Dispatchers.IO) {
            Triple(
                DeviceRuntimeInspector.inspect(context.applicationContext, uiState.backendInfo),
                GenerationHistory(context.applicationContext).getRecent(5).reversed(),
                CrashReportStore.readLatest(context.applicationContext)
            )
        }
        runtimeReport = snapshot.first
        recentBenchmarks = snapshot.second
        latestCrashReport = snapshot.third
    }

    LaunchedEffect(Unit) {
        viewModel.refreshToolAudit()
    }

    val importModelLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { viewModel.importModel(it) } }

    val importProjectorLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { viewModel.importMultimodalProjector(it) } }

    val importSemanticEmbeddingLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri -> uri?.let { viewModel.importSemanticEmbeddingModelFolder(it) } }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let { viewModel.exportChats(it) } }

    val importChatsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { viewModel.importChats(it) } }

    val exportBenchmarkHistoryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri -> uri?.let { viewModel.exportBenchmarkHistory(it) } }


    val exportAssistantProfilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let { viewModel.exportAssistantProfiles(it) } }

    val importAssistantProfilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { viewModel.importAssistantProfiles(it) } }

    var showClearDialog by remember { mutableStateOf(false) }
    var clearConfirmText by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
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
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // === THEME ===
            SectionHeader("Appearance")
            ThemeMode.entries.forEach { mode ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = uiState.themeMode == mode.name,
                            onClick = { viewModel.setTheme(mode) },
                            role = Role.RadioButton,
                        ),
                    colors = CardDefaults.cardColors(
                        containerColor = if (uiState.themeMode == mode.name)
                            MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant,
                    ),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = uiState.themeMode == mode.name, onClick = null)
                        Text(mode.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }

            // === ACCENT COLOUR ===
            SectionHeader("Accent Colour")
            when (uiState.themeMode) {
                ThemeMode.CATPPUCCIN.name -> {
                    val selectedFlavor = catppuccinFlavorFromKey(uiState.catppuccinFlavor)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CatppuccinFlavor.entries.forEach { flavor ->
                            Button(
                                onClick = { viewModel.setCatppuccinFlavor(flavor.key) },
                                colors = if (selectedFlavor == flavor) ButtonDefaults.buttonColors() else ButtonDefaults.outlinedButtonColors(),
                                modifier = Modifier.weight(1f),
                            ) { Text(flavor.displayName) }
                        }
                    }
                    val catScrollState = rememberScrollState()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(catScrollState)
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CatppuccinAccent.entries.forEach { accent ->
                            val isSelected = uiState.catppuccinAccent == accent.key
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(catppuccinAccentColor(selectedFlavor, accent))
                                    .then(if (isSelected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                                    .clickable { viewModel.setCatppuccinAccent(accent.key) },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isSelected) {
                                    Icon(Icons.Filled.Check, contentDescription = "Selected", tint = Color.Black.copy(alpha = 0.6f), modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                    MonochromeAccentsToggle(uiState.monochromeAccents) { viewModel.setMonochromeAccents(it) }
                }
                ThemeMode.DRACULA.name -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        DraculaAccent.entries.forEach { accent ->
                            val isSelected = uiState.draculaAccent == accent.key
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(draculaAccentColor(dark = true, accent = accent))
                                    .then(if (isSelected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                                    .clickable { viewModel.setDraculaAccent(accent.key) },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isSelected) {
                                    Icon(Icons.Filled.Check, contentDescription = "Selected", tint = Color.Black.copy(alpha = 0.6f), modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                    MonochromeAccentsToggle(uiState.monochromeAccents) { viewModel.setMonochromeAccents(it) }
                }
                ThemeMode.PTYXIS.name -> {
                    val ptyxisScrollState = rememberScrollState()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(ptyxisScrollState)
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PtyxisPalette.entries.forEach { palette ->
                            val isSelected = uiState.ptyxisPalette == palette.key
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(Color(palette.primaryC))
                                    .then(if (isSelected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                                    .clickable { viewModel.setPtyxisPalette(palette.key) },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isSelected) {
                                    Icon(Icons.Filled.Check, contentDescription = "Selected", tint = Color.Black.copy(alpha = 0.6f), modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                    Text(
                        PtyxisPalette.entries.find { it.key == uiState.ptyxisPalette }?.displayName ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        accentColors.forEach { accent ->
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(accent.seed)
                                    .then(if (uiState.accentColor == accent.key) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                                    .clickable { viewModel.setAccentColor(accent.key) },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (uiState.accentColor == accent.key) {
                                    Icon(Icons.Filled.Check, contentDescription = "Selected", tint = Color.White, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            // === FONT ===
            SectionHeader("Font")
            val fontScrollState = rememberScrollState()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(fontScrollState),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppFont.entries.forEach { font ->
                    Button(
                        onClick = { viewModel.setAppFont(font.key) },
                        colors = if (uiState.appFont == font.key) ButtonDefaults.buttonColors() else ButtonDefaults.outlinedButtonColors(),
                    ) { Text(font.displayName) }
                }
            }
            var fontScaleValue by remember { mutableFloatStateOf(uiState.fontScale) }
            ParamSlider(
                label = "Text Size: ${(fontScaleValue * 100).toInt()}%",
                description = "Scales all app text. 100% = default.",
                value = fontScaleValue,
                onValueChange = { fontScaleValue = it },
                onValueChangeFinished = { viewModel.setFontScale(fontScaleValue) },
                valueRange = 0.85f..1.3f,
                steps = 8,
            )

            HorizontalDivider()

            // === MODEL ===
            SectionHeader("Model library · ${uiState.models.size} saved")
            Text(
                "You can keep multiple GGUF models in your library and switch between them. Only one model is loaded into the inference runtime at a time to fit device memory.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    if (uiState.activeModel != null) {
                        Text("Active: ${uiState.activeModel!!.name}", style = MaterialTheme.typography.titleSmall)
                        Text("Size: ${FileUtils.formatFileSize(uiState.activeModel!!.sizeBytes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (uiState.activeModel!!.architecture.isNotBlank()) {
                            Text(
                                "${uiState.activeModel!!.architecture} · ${uiState.activeModel!!.tensorCount} tensors",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (uiState.activeModel!!.sha256.isNotBlank()) {
                            Text(
                                "SHA-256: ${uiState.activeModel!!.sha256.take(16)}…",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Text("No model selected", style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
            Button(onClick = onNavigateToModelCatalog, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Download, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("Browse Hugging Face GGUF models")
            }
            Button(onClick = onNavigateToSpeechStudio, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.FileOpen, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("Open offline Speech Studio")
            }

            HorizontalDivider()
            SectionHeader("Self-Evaluation-Training")
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Enable SET Studio", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Generate questions, test a selected model, grade its answers, and retry missed questions.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = uiState.selfEvaluationTrainingEnabled,
                            onCheckedChange = viewModel::setSelfEvaluationTrainingEnabled,
                        )
                    }
                    Button(
                        onClick = onNavigateToSelfEvaluationTraining,
                        enabled = uiState.selfEvaluationTrainingEnabled && uiState.models.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Open Self-Evaluation-Training Studio")
                    }
                    if (uiState.models.isEmpty()) {
                        Text(
                            "Import a GGUF model before opening SET Studio.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            HorizontalDivider()
            SectionHeader("Semantic document search")
            Text(
                if (uiState.semanticEmbeddingModelReady)
                    "A local ONNX embedding model is installed. Document search combines semantic vectors with lexical ranking."
                else
                    "Import a local sentence-transformer ONNX folder containing model.onnx and vocab.txt to enable semantic vector search. Lexical and hashed-vector search remains available without it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = { importSemanticEmbeddingLauncher.launch(null) },
                enabled = !uiState.isImportingModel,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (uiState.isImportingModel) "Importing model…" else "Import local ONNX embedding model")
            }
            uiState.semanticEmbeddingStatus?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            Text(
                "Stored models · ${uiState.models.size}",
                style = MaterialTheme.typography.titleSmall
            )
            Text(
                "Imported GGUF files stay in this library until you delete them. You can keep multiple models and switch between them; only one model is loaded into memory at a time.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            uiState.models.forEach { model ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (model.id == uiState.activeModel?.id) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(model.name, style = MaterialTheme.typography.bodyLarge)
                            Text("${FileUtils.formatFileSize(model.sizeBytes)} | ctx: ${model.contextSize}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "Power: ${viewModel.savedModelPowerMode(model)?.label ?: "Global settings"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (model.architecture.isNotBlank()) {
                                Text(
                                    "${model.architecture} · ${model.tensorCount} tensors",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                if (model.sha256.isBlank()) "Fingerprint not yet calculated"
                                else "SHA-256: ${model.sha256.take(16)}…",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row {
                            TextButton(onClick = { viewModel.optimizeModel(model) }) { Text("Optimize") }
                            if (model.id != uiState.activeModel?.id) {
                                TextButton(onClick = { viewModel.selectModel(model.id) }) { Text("Use") }
                            }
                            if (!model.isBundled) {
                                IconButton(onClick = { viewModel.deleteModel(model.id) }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Delete")
                                }
                            }
                        }
                    }
                }
            }
            HorizontalDivider()
            SectionHeader("On-device benchmark")
            Text(
                "Runs a short llama.cpp prompt/decode benchmark using the currently loaded model and selected backend. Stop pauses at a safe decode boundary; Resume continues with the unfinished repetition. Reset clears the current result and saved partial progress.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        when {
                            uiState.isBenchmarkStopping -> viewModel.resumeOnDeviceBenchmark()
                            uiState.isBenchmarkRunning -> viewModel.stopOnDeviceBenchmark()
                            uiState.isBenchmarkPaused -> viewModel.resumeOnDeviceBenchmark()
                            else -> viewModel.runOnDeviceBenchmark()
                        }
                    },
                    enabled = uiState.activeModel != null,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        when {
                            uiState.isBenchmarkStopping -> "Resume"
                            uiState.isBenchmarkRunning -> "Stop"
                            uiState.isBenchmarkPaused -> "Resume"
                            else -> "Run device benchmark"
                        }
                    )
                }
                TextButton(
                    onClick = viewModel::resetOnDeviceBenchmark
                ) {
                    Text("Reset")
                }
            }
            if (uiState.isBenchmarkRunning) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            uiState.benchmarkResult?.let { report ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    SelectionContainer {
                        Text(
                            report,
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            if (uiState.benchmarkHistory.isNotEmpty()) {
                Text("Recent device benchmark history", style = MaterialTheme.typography.titleSmall)
                uiState.benchmarkHistory.takeLast(5).asReversed().forEach { record ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                record.manufacturer + " " + record.deviceModel + " · " + record.soc,
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                record.modelName + " · " + record.gpu,
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                (record.androidRelease.ifBlank { "Android unknown" }) +
                                    (if (record.apiLevel > 0) " · API ${record.apiLevel}" else "") +
                                    " · Vulkan " + record.vulkanVersion.ifBlank { "unknown" },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val runtimeSnapshotLabel = if (record.totalRamBytes > 0L) {
                                "Thermal " + record.thermalStatus + " · RAM " +
                                    (record.availableRamBytes / (1024L * 1024L)) + " / " +
                                    (record.totalRamBytes / (1024L * 1024L)) + " MiB available"
                            } else {
                                "Thermal " + record.thermalStatus + " · RAM snapshot unavailable"
                            }
                            Text(
                                runtimeSnapshotLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                record.backend + " · " + java.text.SimpleDateFormat(
                                    "yyyy-MM-dd HH:mm",
                                    configuration.locales[0] ?: java.util.Locale.ROOT
                                ).format(java.util.Date(record.timestampMillis)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                record.nativeResult,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Button(
                    onClick = { exportBenchmarkHistoryLauncher.launch("offline-llm-benchmarks.csv") },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Export benchmark history (CSV)")
                }
            }

            Button(onClick = { importModelLauncher.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.FileOpen, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text("Import GGUF Model")
            }

            Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Vision / Audio Projector (.mmproj)", style = MaterialTheme.typography.titleSmall)
                    Text(
                        uiState.multimodalProjectorPath.takeIf { it.isNotBlank() }?.substringAfter('/') ?: "No projector selected",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "Import the matching mmproj GGUF for a compatible vision/audio model. Reload the model after changing the projector.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { importProjectorLauncher.launch(arrayOf("application/octet-stream", "application/*", "*/*")) }) {
                            Text("Import Projector")
                        }
                        if (uiState.multimodalProjectorPath.isNotBlank()) {
                            TextButton(onClick = { viewModel.clearMultimodalProjector() }) { Text("Clear") }
                        }
                    }
                }
            }

            HorizontalDivider()

            // === PERFORMANCE ===
            SectionHeader("Performance")
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("60 FPS UI target", style = MaterialTheme.typography.titleSmall)
                    val pacingStatus = when {
                        Build.VERSION.SDK_INT < Build.VERSION_CODES.O -> "Frame pacing measurement requires Android 8.0 or newer."
                        framePacing.sampleCount < 30 -> "Collecting active frame samples (${framePacing.sampleCount}/30)."
                        framePacing.meets60FpsTarget == true -> "60 FPS target met during recent UI rendering."
                        else -> "Recent UI rendering is below the 60 FPS target."
                    }
                    Text(pacingStatus, style = MaterialTheme.typography.bodyMedium)
                    Text("Estimated cadence: ${framePacing.estimatedFps?.let { "$it FPS" } ?: "Not measured"}")
                    Text("Intervals within 16.7 ms: ${framePacing.frameBudgetCompliancePercent?.let { "$it%" } ?: "—"}")
                    Text("95th-percentile interval: ${framePacing.p95FrameIntervalMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "—"}")
                    Text(
                        "Measured from active UI frame timestamps; idle gaps are ignored. This does not cap or lower your display refresh rate and does not measure model token speed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("GPU Acceleration (Vulkan)")
                    Text(
                        if (uiState.gpuDeviceName.isNotEmpty()) "GPU: ${uiState.gpuDeviceName}"
                        else "No compatible GPU detected",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = uiState.useGpu, onCheckedChange = { viewModel.setUseGpu(it) })
            }
            if (uiState.useGpu) {
                var gpuLayersValue by remember { mutableFloatStateOf(uiState.gpuLayers.toFloat()) }
                ParamSlider(
                    label = "GPU Layers: ${gpuLayersValue.toInt()}" + if (gpuLayersValue.toInt() >= 99) " (all)" else "",
                    description = "How many model layers to offload to the GPU. 99 = everything. Lower this if GPU loading fails or the device runs out of memory.",
                    value = gpuLayersValue,
                    onValueChange = { gpuLayersValue = it },
                    onValueChangeFinished = { viewModel.setGpuLayers(gpuLayersValue.toInt()) },
                    valueRange = 1f..99f,
                    steps = 97,
                )
            }
            val maxThreads = remember { Runtime.getRuntime().availableProcessors() }
            var threadsValue by remember { mutableFloatStateOf(uiState.numThreads.toFloat()) }
            ParamSlider(
                label = "CPU Threads: ${threadsValue.toInt()}",
                description = "Threads used for inference. More is faster up to a point; too many causes throttling on phones.",
                value = threadsValue,
                onValueChange = { threadsValue = it },
                onValueChangeFinished = { viewModel.setNumThreads(threadsValue.toInt()) },
                valueRange = 1f..maxThreads.toFloat(),
                steps = (maxThreads - 2).coerceAtLeast(0),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Memory-Map Model")
                    Text("Load model pages on demand — lower RAM use, recommended", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = uiState.useMmap, onCheckedChange = { viewModel.setUseMmap(it) })
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Lock Model in RAM")
                    Text("Prevents the model being swapped out; may fail silently on some devices", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = uiState.useMlock, onCheckedChange = { viewModel.setUseMlock(it) })
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Quantized KV Cache (experimental)")
                    Text("Halves memory used by long conversations. Turn off if a model fails to load.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = uiState.kvCacheQ8, onCheckedChange = { viewModel.setKvCacheQ8(it) })
            }
            Text(
                "Changes apply the next time a model is loaded.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Which ggml backend plugin actually won the runtime scoring on this
            // device. Seven CPU variants ship in the APK and only one is chosen;
            // without this there is no way to tell a phone running the fast
            // dotprod/i8mm kernels from one that fell back to the armv8.0
            // baseline, which is several times slower on quantized models.
            // Selectable so it can be pasted into a bug report.
            if (uiState.backendInfo.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text("Active backend", style = MaterialTheme.typography.bodyMedium)
                SelectionContainer {
                    Text(
                        uiState.backendInfo.trim(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "Include this when reporting slow performance. DOTPROD and MATMUL_INT8 " +
                        "mean the fast quantized-matmul kernels are in use.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            runtimeReport?.let { report ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Device diagnostics", style = MaterialTheme.typography.titleSmall)
                        Text("SoC: ${report.soc}")
                        Text("RAM: ${FileUtils.formatFileSize(report.availableRamBytes)} available / ${FileUtils.formatFileSize(report.totalRamBytes)} total")
                        Text("Vulkan: ${if (report.vulkanSupported) "detected" else "not detected"}${report.vulkanVersion?.let { " (version $it)" } ?: ""}")
                        Text("Vulkan physical device / raw driver: ${uiState.gpuDriverInfo.ifBlank { "unavailable" }}", style = MaterialTheme.typography.bodySmall)
                        Text("Backend: ${report.gpuBackend}")
                        Text("Thermal state: ${report.thermalStatus}")
                        Text(report.recommendation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        Text("Inference runtime availability", style = MaterialTheme.typography.titleSmall)
                        RuntimePackageInspector.backends.forEach { backend ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        backend.displayName,
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Text(
                                        when (backend.availability) {
                                            RuntimeAvailability.AVAILABLE -> "Available"
                                            RuntimeAvailability.PACKAGE_REQUIRED -> "Model package required"
                                            RuntimeAvailability.NATIVE_RUNTIME_REQUIRED -> "Native runtime required"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (backend.availability == RuntimeAvailability.AVAILABLE) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                                Text(
                                    backend.requirement,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (recentBenchmarks.isNotEmpty()) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            Text("Recent inference runs", style = MaterialTheme.typography.titleSmall)
                            recentBenchmarks.forEach { sample ->
                                Text(
                                    "${"%.2f".format(sample.tokensPerSecond)} tokens/s · ${sample.durationSeconds}s · context ${sample.contextUsed}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    "${sample.modelId} · ${sample.backend}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            Text("Benchmark history will appear after this app completes a generation.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                        TextButton(
                            onClick = {
                                val model = uiState.activeModel
                                val versionName = runCatching {
                                    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "unknown"
                                }.getOrDefault("unknown")
                                val reportText = DiagnosticReportFormatter.format(
                                    DiagnosticReportInput(
                                        appVersionName = versionName,
                                        androidRelease = android.os.Build.VERSION.RELEASE ?: "unknown",
                                        apiLevel = android.os.Build.VERSION.SDK_INT,
                                        manufacturer = android.os.Build.MANUFACTURER,
                                        device = android.os.Build.DEVICE,
                                        soc = report.soc,
                                        supportedAbis = report.supportedAbis,
                                        cpuCores = Runtime.getRuntime().availableProcessors(),
                                        totalRamBytes = report.totalRamBytes,
                                        availableRamBytes = report.availableRamBytes,
                                        freeStorageBytes = context.filesDir.usableSpace,
                                        vulkanSupported = report.vulkanSupported,
                                        vulkanVersion = report.vulkanVersion ?: "unknown",
                                        gpuBackend = report.gpuBackend,
                                        gpuDriverInfo = uiState.gpuDriverInfo,
                                        thermalStatus = report.thermalStatus,
                                        useGpu = uiState.useGpu,
                                        gpuLayers = uiState.gpuLayers,
                                        threads = uiState.numThreads,
                                        contextSize = uiState.contextSize,
                                        modelName = model?.name ?: "none",
                                        modelArchitecture = model?.architecture ?: "unknown",
                                        modelSizeBytes = model?.sizeBytes ?: 0L,
                                        modelContextSize = model?.contextSize ?: 0,
                                        modelTensorCount = model?.tensorCount ?: 0L,
                                        modelSha256 = model?.sha256 ?: "",
                                        recentRuns = recentBenchmarks.map { sample ->
                                            "${sample.modelId} · ${"%.2f".format(sample.tokensPerSecond)} tokens/s · ${sample.backend}"
                                        },
                                    )
                                )
                                val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                    as android.content.ClipboardManager
                                clipboard.setPrimaryClip(
                                    android.content.ClipData.newPlainText("OfflineLLM diagnostics", reportText)
                                )
                            }
                        ) {
                            Text("Copy diagnostic report")
                        }
                        latestCrashReport?.let { crashReport ->
                            TextButton(
                                onClick = {
                                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                        as android.content.ClipboardManager
                                    clipboard.setPrimaryClip(
                                        android.content.ClipData.newPlainText("OfflineLLM last crash", crashReport)
                                    )
                                }
                            ) {
                                Text("Copy last crash report")
                            }
                        }
                    }
                }
            }

            uiState.activeModel?.let { activeModel ->
                runtimeReport?.let { report ->
                    val fit = ModelCompatibilityAdvisor.assess(
                        ModelFitInput(
                            modelSizeBytes = activeModel.sizeBytes,
                            modelContextSize = activeModel.contextSize,
                            availableRamBytes = report.availableRamBytes,
                            totalRamBytes = report.totalRamBytes,
                            supportedAbis = report.supportedAbis,
                            cpuCores = Runtime.getRuntime().availableProcessors(),
                            vulkanSupported = report.vulkanSupported,
                            gpuEnabled = uiState.useGpu,
                            gpuBackend = uiState.gpuDeviceName,
                            thermalStatus = report.thermalStatus,
                        )
                    )
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("Active model compatibility", style = MaterialTheme.typography.titleSmall)
                            Text("${activeModel.name} · ${fit.level.label}")
                            Text(
                                "Estimated full-weight working set: ${FileUtils.formatFileSize(fit.estimatedWorkingSetBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                "Suggested starting context: ${fit.recommendedContextSize} tokens",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                "Suggested CPU threads: ${fit.recommendedCpuThreads}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            fit.recommendations.forEach { note ->
                                Text(
                                    "• $note",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                "Estimate only, not a compatibility guarantee. Memory-mapped weights may use less resident RAM; KV cache, model architecture and GPU allocations vary.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (uiState.contextSize != fit.recommendedContextSize) {
                                    TextButton(onClick = { viewModel.setContextSize(fit.recommendedContextSize) }) {
                                        Text("Apply context")
                                    }
                                }
                                if (uiState.numThreads != fit.recommendedCpuThreads) {
                                    TextButton(onClick = { viewModel.setNumThreads(fit.recommendedCpuThreads) }) {
                                        Text("Apply threads")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            // === SAMPLING PARAMETERS ===
            SectionHeader("Sampling Parameters")

            // Temperature
            var tempValue by remember { mutableFloatStateOf(uiState.temperature) }
            ParamSlider(
                label = "Temperature: ${String.format("%.2f", tempValue)}",
                description = "Controls randomness. Lower = more focused and deterministic. Higher = more creative and varied.",
                value = tempValue,
                onValueChange = { tempValue = it },
                onValueChangeFinished = { viewModel.setTemperature(tempValue) },
                valueRange = 0.1f..2.0f,
                steps = 38,
            )

            // Top-P (nucleus sampling)
            var topPValue by remember { mutableFloatStateOf(uiState.topP) }
            ParamSlider(
                label = "Top-P: ${String.format("%.2f", topPValue)}",
                description = "Nucleus sampling. Only considers tokens whose cumulative probability exceeds this threshold. Lower = more focused.",
                value = topPValue,
                onValueChange = { topPValue = it },
                onValueChangeFinished = { viewModel.setTopP(topPValue) },
                valueRange = 0.1f..1.0f,
                steps = 18,
            )

            // Top-K
            var topKValue by remember { mutableIntStateOf(uiState.topK) }
            ParamSlider(
                label = "Top-K: $topKValue",
                description = "Limits token selection to the K most likely next tokens. Lower = more focused. 0 = disabled.",
                value = topKValue.toFloat(),
                onValueChange = { topKValue = it.toInt() },
                onValueChangeFinished = { viewModel.setTopK(topKValue) },
                valueRange = 0f..100f,
                steps = 20,
            )

            // Min-P
            var minPValue by remember { mutableFloatStateOf(uiState.minP) }
            ParamSlider(
                label = "Min-P: ${String.format("%.2f", minPValue)}",
                description = "Filters out tokens with probability below this fraction of the top token. Adaptive alternative to Top-K.",
                value = minPValue,
                onValueChange = { minPValue = it },
                onValueChangeFinished = { viewModel.setMinP(minPValue) },
                valueRange = 0.0f..0.5f,
                steps = 10,
            )

            // Repeat Penalty
            var repeatValue by remember { mutableFloatStateOf(uiState.repeatPenalty) }
            ParamSlider(
                label = "Repeat Penalty: ${String.format("%.2f", repeatValue)}",
                description = "Penalises repeating tokens. 1.0 = no penalty. Higher values reduce repetition in output.",
                value = repeatValue,
                onValueChange = { repeatValue = it },
                onValueChangeFinished = { viewModel.setRepeatPenalty(repeatValue) },
                valueRange = 1.0f..2.0f,
                steps = 20,
            )

            // Max tokens
            Text("Max Tokens: ${uiState.maxTokens}", style = MaterialTheme.typography.bodyMedium)
            Text("Maximum number of tokens the model will generate per response.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(256, 512, 1024, 2048).forEach { value ->
                    Button(
                        onClick = { viewModel.setMaxTokens(value) },
                        colors = if (uiState.maxTokens == value) ButtonDefaults.buttonColors() else ButtonDefaults.outlinedButtonColors(),
                        modifier = Modifier.weight(1f),
                    ) { Text("$value") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(3000, 3500, 4000).forEach { value ->
                    Button(
                        onClick = { viewModel.setMaxTokens(value) },
                        colors = if (uiState.maxTokens == value) ButtonDefaults.buttonColors() else ButtonDefaults.outlinedButtonColors(),
                        modifier = Modifier.weight(1f),
                    ) { Text("$value") }
                }
            }

            // Context size slider
            var ctxValue by remember { mutableFloatStateOf(uiState.contextSize.toFloat()) }
            ParamSlider(
                label = "Context Size: ${ctxValue.toInt()}",
                description = "How many tokens of conversation history the model can see. Larger = more memory of past messages but uses more RAM.",
                value = ctxValue,
                onValueChange = { ctxValue = it },
                onValueChangeFinished = { viewModel.setContextSize(ctxValue.toInt()) },
                valueRange = 512f..16384f,
                steps = 31,
            )

            HorizontalDivider()

            // === THINKING TOGGLE ===
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Strip Thinking Tags")
                    Text("Hide <think> blocks from model output", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = uiState.disableThinking, onCheckedChange = { viewModel.setDisableThinking(it) })
            }

            HorizontalDivider()

            // === SYSTEM PROMPT ===
            SectionHeader("System Prompt")
            var promptExpanded by remember { mutableStateOf(false) }
            var customPrompt by rememberSaveable { mutableStateOf(uiState.customSystemPrompt) }
            ExposedDropdownMenuBox(expanded = promptExpanded, onExpandedChange = { promptExpanded = it }) {
                OutlinedTextField(
                    value = SystemPrompts.getLabel(uiState.systemPromptKey),
                    onValueChange = {},
                    readOnly = true,
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = promptExpanded) },
                    modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                )
                ExposedDropdownMenu(expanded = promptExpanded, onDismissRequest = { promptExpanded = false }) {
                    SystemPrompts.options.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option.label) },
                            onClick = { viewModel.setSystemPrompt(option.key); promptExpanded = false }
                        )
                    }
                }
            }
            if (uiState.systemPromptKey == "translator") {
                var fromExpanded by remember { mutableStateOf(false) }
                var toExpanded by remember { mutableStateOf(false) }
                val fromLabel = SystemPrompts.languages.find { it.code == uiState.translatorFrom }?.label ?: "English"
                val toLabel = SystemPrompts.languages.find { it.code == uiState.translatorTo }?.label ?: "Spanish"
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ExposedDropdownMenuBox(
                        expanded = fromExpanded,
                        onExpandedChange = { fromExpanded = it },
                        modifier = Modifier.weight(1f),
                    ) {
                        OutlinedTextField(
                            value = fromLabel,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("From") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = fromExpanded) },
                            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                        )
                        ExposedDropdownMenu(expanded = fromExpanded, onDismissRequest = { fromExpanded = false }) {
                            SystemPrompts.languages.forEach { lang ->
                                DropdownMenuItem(
                                    text = { Text(lang.label) },
                                    onClick = { viewModel.setTranslatorFrom(lang.code); fromExpanded = false },
                                )
                            }
                        }
                    }
                    ExposedDropdownMenuBox(
                        expanded = toExpanded,
                        onExpandedChange = { toExpanded = it },
                        modifier = Modifier.weight(1f),
                    ) {
                        OutlinedTextField(
                            value = toLabel,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("To") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = toExpanded) },
                            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                        )
                        ExposedDropdownMenu(expanded = toExpanded, onDismissRequest = { toExpanded = false }) {
                            SystemPrompts.languages.forEach { lang ->
                                DropdownMenuItem(
                                    text = { Text(lang.label) },
                                    onClick = { viewModel.setTranslatorTo(lang.code); toExpanded = false },
                                )
                            }
                        }
                    }
                }
            }
            if (uiState.systemPromptKey == "custom") {
                OutlinedTextField(value = customPrompt, onValueChange = { customPrompt = it; viewModel.setCustomSystemPrompt(it) }, label = { Text("Custom System Prompt") }, modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 6)
            }

            // === ASSISTANT PROFILES ===
            SectionHeader("Assistant Profiles")
            Text(
                "Save reusable names and system prompts. New chats use the selected profile; existing chats keep the profile they were created with.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            var showAssistantProfileDialog by remember { mutableStateOf(false) }
            var editingAssistantProfileId by remember { mutableStateOf<String?>(null) }
            var assistantProfileName by rememberSaveable { mutableStateOf("") }
            var assistantProfilePrompt by rememberSaveable { mutableStateOf("") }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Use system prompt preset")
                TextButton(onClick = { viewModel.clearAssistantProfileSelection() }) {
                    Text("Clear profile")
                }
            }
            uiState.assistantProfiles.forEach { profile ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (uiState.activeAssistantProfileId == profile.id)
                            MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = uiState.activeAssistantProfileId == profile.id,
                            onClick = { viewModel.activateAssistantProfile(profile.id) }
                        )
                        Column(
                            modifier = Modifier.weight(1f).clickable {
                                viewModel.activateAssistantProfile(profile.id)
                            }
                        ) {
                            Text(profile.name, style = MaterialTheme.typography.titleSmall)
                            Text(
                                profile.systemPrompt,
                                maxLines = 2,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = {
                            editingAssistantProfileId = profile.id
                            assistantProfileName = profile.name
                            assistantProfilePrompt = profile.systemPrompt
                            showAssistantProfileDialog = true
                        }) {
                            Icon(Icons.Filled.Edit, contentDescription = "Edit assistant profile")
                        }
                        IconButton(onClick = { viewModel.deleteAssistantProfile(profile.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete assistant profile")
                        }
                    }
                }
            }
            Button(
                onClick = {
                    editingAssistantProfileId = null
                    assistantProfileName = ""
                    assistantProfilePrompt = ""
                    showAssistantProfileDialog = true
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text("Create assistant profile")
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { exportAssistantProfilesLauncher.launch("offlinellm_assistant_profiles.json") },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors()
                ) {
                    Icon(Icons.Filled.Upload, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                    Text("Export")
                }
                Button(
                    onClick = { importAssistantProfilesLauncher.launch(arrayOf("application/json")) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors()
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                    Text("Import")
                }
            }
            Text(
                "Profile backups contain names and system prompts only. Imported profiles are merged as new entries; the file never replaces existing profile IDs.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (showAssistantProfileDialog) {
                AlertDialog(
                    onDismissRequest = { showAssistantProfileDialog = false },
                    title = { Text(if (editingAssistantProfileId == null) "New assistant profile" else "Edit assistant profile") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = assistantProfileName,
                                onValueChange = { assistantProfileName = it },
                                label = { Text("Name") },
                                singleLine = true,
                            )
                            OutlinedTextField(
                                value = assistantProfilePrompt,
                                onValueChange = { assistantProfilePrompt = it },
                                label = { Text("System prompt") },
                                minLines = 4,
                                maxLines = 8,
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(
                            enabled = assistantProfileName.isNotBlank() && assistantProfilePrompt.isNotBlank(),
                            onClick = {
                                viewModel.saveAssistantProfile(
                                    assistantProfileName,
                                    assistantProfilePrompt,
                                    editingAssistantProfileId
                                )
                                showAssistantProfileDialog = false
                            }
                        ) { Text("Save") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showAssistantProfileDialog = false }) { Text("Cancel") }
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("LaTeX Math Hints")
                    Text("Instruct the model to use \$...\$ notation for math", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = uiState.mathLatexHints, onCheckedChange = { viewModel.setMathLatexHints(it) })
            }


            // === LOCAL MEMORY ===
            SectionHeader("Local Memory")
            Text(
                "Manual notes are stored in encrypted settings. Memory is off by default and is only included in prompts when enabled here.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Include saved notes in prompts")
                    Text(
                        "Only notes you write are stored. Nothing is automatically inferred.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = uiState.localMemoryEnabled,
                    onCheckedChange = { viewModel.setLocalMemoryEnabled(it) }
                )
            }
            Text(
                "\${uiState.localMemoryNotes.size}/\${LocalMemoryPolicy.MAX_NOTES} notes · \${LocalMemoryPolicy.MAX_CONTEXT_CHARS} character context limit",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            var showLocalMemoryDialog by remember { mutableStateOf(false) }
            var editingLocalMemoryId by remember { mutableStateOf<String?>(null) }
            var localMemoryTitle by rememberSaveable { mutableStateOf("") }
            var localMemoryContent by rememberSaveable { mutableStateOf("") }

            uiState.localMemoryNotes.forEach { note ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(note.title, style = MaterialTheme.typography.titleSmall)
                            Text(
                                note.content,
                                maxLines = 3,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = {
                            editingLocalMemoryId = note.id
                            localMemoryTitle = note.title
                            localMemoryContent = note.content
                            showLocalMemoryDialog = true
                        }) {
                            Icon(Icons.Filled.Edit, contentDescription = "Edit local memory note")
                        }
                        IconButton(onClick = { viewModel.deleteLocalMemoryNote(note.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete local memory note")
                        }
                    }
                }
            }
            Button(
                enabled = uiState.localMemoryNotes.size < LocalMemoryPolicy.MAX_NOTES,
                onClick = {
                    editingLocalMemoryId = null
                    localMemoryTitle = ""
                    localMemoryContent = ""
                    showLocalMemoryDialog = true
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text("Add memory note")
            }
            if (showLocalMemoryDialog) {
                AlertDialog(
                    onDismissRequest = { showLocalMemoryDialog = false },
                    title = { Text(if (editingLocalMemoryId == null) "New memory note" else "Edit memory note") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = localMemoryTitle,
                                onValueChange = { localMemoryTitle = it.take(LocalMemoryPolicy.MAX_TITLE_CHARS + 1) },
                                label = { Text("Title") },
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = localMemoryContent,
                                onValueChange = { localMemoryContent = it.take(LocalMemoryPolicy.MAX_NOTE_CHARS + 1) },
                                label = { Text("Note") },
                                minLines = 3,
                                maxLines = 6
                            )
                            Text(
                                "\${localMemoryContent.length}/\${LocalMemoryPolicy.MAX_NOTE_CHARS} characters",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(
                            enabled = localMemoryTitle.isNotBlank() && localMemoryContent.isNotBlank(),
                            onClick = {
                                viewModel.saveLocalMemoryNote(localMemoryTitle, localMemoryContent, editingLocalMemoryId)
                                showLocalMemoryDialog = false
                            }
                        ) { Text("Save") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showLocalMemoryDialog = false }) { Text("Cancel") }
                    }
                )
            }

            // === VOICE OUTPUT ===
            SectionHeader("Voice Output")
            var speechRateValue by remember { mutableFloatStateOf(uiState.ttsSpeechRate) }
            ParamSlider(
                label = "Speech Rate: ${"%.2f".format(speechRateValue)}×",
                description = "Controls the Android text-to-speech engine's speaking speed.",
                value = speechRateValue,
                onValueChange = { speechRateValue = it },
                onValueChangeFinished = { viewModel.setTtsSpeechRate(speechRateValue) },
                valueRange = 0.5f..2.0f,
                steps = 14,
            )
            var pitchValue by remember { mutableFloatStateOf(uiState.ttsPitch) }
            ParamSlider(
                label = "Voice Pitch: ${"%.2f".format(pitchValue)}×",
                description = "Controls pitch for read-aloud responses. Available voices and languages depend on the installed Android TTS engine.",
                value = pitchValue,
                onValueChange = { pitchValue = it },
                onValueChangeFinished = { viewModel.setTtsPitch(pitchValue) },
                valueRange = 0.5f..2.0f,
                steps = 14,
            )

            HorizontalDivider()

            // === SECURITY ===
            SectionHeader("Security")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Biometric Lock")
                Switch(
                    checked = uiState.biometricLock,
                    onCheckedChange = { viewModel.setBiometricLock(it) }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Auto-Lock on Background")
                Switch(
                    checked = uiState.biometricLock && uiState.autoLockOnBackground,
                    enabled = uiState.biometricLock,
                    onCheckedChange = { viewModel.setAutoLockOnBackground(it) }
                )
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Screenshot Protection")
                Switch(
                    checked = uiState.screenshotProtectionEnabled,
                    onCheckedChange = { viewModel.setScreenshotProtectionEnabled(it) }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Tapjacking Protection")
                Switch(
                    checked = uiState.tapjackingProtectionEnabled,
                    onCheckedChange = { viewModel.setTapjackingProtectionEnabled(it) }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Accessibility Data Sensitivity")
                Switch(
                    checked = uiState.sensitiveDataAccessibilityEnabled,
                    onCheckedChange = { viewModel.setSensitiveDataAccessibilityEnabled(it) }
                )
            }
            Text(
                "Applies on Android 16+ to mark chat content as sensitive for accessibility.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Secure Storage Backend")
                Text(uiState.secureStorageBackend)
            }

            HorizontalDivider()
            SectionHeader("Local Tool Audit")
            Text(
                "Recent approval decisions for local functions. Only tool names, timestamps, and outcomes are stored; arguments and results are never recorded.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (uiState.toolAuditEntries.isEmpty()) {
                Text("No local tool executions recorded.", style = MaterialTheme.typography.bodySmall)
            } else {
                uiState.toolAuditEntries.takeLast(8).asReversed().forEach { entry ->
                    Text(
                        entry.toolName + " · " + entry.outcome.name.lowercase() + " · " +
                            java.text.DateFormat.getDateTimeInstance().format(java.util.Date(entry.timestampMillis)),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            TextButton(onClick = viewModel::clearToolAudit, enabled = uiState.toolAuditEntries.isNotEmpty()) {
                Text("Clear local tool audit")
            }

            // === DATA ===
            SectionHeader("Data Management")
            Button(onClick = { exportLauncher.launch("offlinellm_export.json") }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Upload, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text("Export Chats as JSON")
            }
            Button(onClick = { importChatsLauncher.launch(arrayOf("application/json")) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text("Import Chats from JSON")
            }
            Button(onClick = { showClearDialog = true }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text("Clear All Chats")
            }

            HorizontalDivider()

            // === ABOUT & HELP ===
            Button(onClick = onNavigateToHelp, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors()) {
                Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text("Help & Model Guide")
            }
            Button(onClick = onNavigateToAbout, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.outlinedButtonColors()) {
                Icon(Icons.Filled.Info, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text("About OfflineLLM")
            }

            Spacer(modifier = Modifier.height(32.dp))
        }
    }

    // Model import loading dialog
    if (uiState.isImportingModel) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Importing Model") },
            text = {
                Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(48.dp))
                    Text("Copying and validating model file\u2026\nThis may take a moment for large models.", style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {},
        )
    }

    // Choose a persistent runtime profile for the newly imported model.
    uiState.pendingModelOptimization?.let { importedModel ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissPendingModelOptimization() },
            title = { Text("Optimize ${importedModel.name}") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "Choose how much inference workload to allow. This changes context size, CPU threads, GPU layer offload, memory mapping and KV-cache settings for this model only.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    uiState.pendingOptimizationAssessment?.let { fit ->
                        Text("Device fit: ${fit.level.label}", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Suggested context: ${fit.recommendedContextSize} tokens · suggested CPU threads: ${fit.recommendedCpuThreads}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        fit.recommendations.take(2).forEach { note ->
                            Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    ModelPowerMode.values().forEach { mode ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = uiState.selectedModelPowerMode == mode,
                                onClick = { viewModel.selectPendingModelPowerMode(mode) },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(mode.label, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    mode.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    Text(
                        "Maximum still respects memory and thermal safety. It does not overclock or change phone power limits. The GGUF weights are not modified.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.applyPendingModelOptimization() }) {
                    Text("Apply ${uiState.selectedModelPowerMode.label}")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissPendingModelOptimization() }) {
                    Text("Use current settings")
                }
            },
        )
    }

    // Clear all dialog
    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false; clearConfirmText = "" },
            title = { Text("Clear All Chats") },
            text = {
                Column {
                    Text("This will permanently delete all conversations and messages. This cannot be undone.")
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Type DELETE to confirm:")
                    OutlinedTextField(value = clearConfirmText, onValueChange = { clearConfirmText = it }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.clearAllChats(); showClearDialog = false; clearConfirmText = "" }, enabled = clearConfirmText == "DELETE") {
                    Text("Confirm", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false; clearConfirmText = "" }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(text = title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun MonochromeAccentsToggle(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Monochrome Accents")
            Text("Use a single accent colour for primary, secondary, and tertiary", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ParamSlider(
    label: String,
    description: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
) {
    Column {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            steps = steps,
        )
    }
}
