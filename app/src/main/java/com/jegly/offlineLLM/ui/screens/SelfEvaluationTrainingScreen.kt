package com.jegly.offlineLLM.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jegly.offlineLLM.data.local.entities.ModelInfo

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelfEvaluationTrainingScreen(
    onNavigateBack: () -> Unit,
    viewModel: SelfEvaluationTrainingViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val config = state.config
    val enabled = !state.isRunning && !state.isLoadingModels
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/x-ndjson")
    ) { uri -> uri?.let(viewModel::exportJsonl) }
    val scope = rememberCoroutineScope()
    var isLeaving by remember { mutableStateOf(false) }
    val leaveStudio: () -> Unit = {
        if (!isLeaving) {
            isLeaving = true
            scope.launch {
                viewModel.stopTrainingAndWait()
                onNavigateBack()
            }
        }
    }
    BackHandler(enabled = !isLeaving) { leaveStudio() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Self-Evaluation-Training") },
                navigationIcon = {
                    androidx.compose.material3.IconButton(onClick = leaveStudio, enabled = !isLeaving) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("SET Studio", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        "A question model creates a hidden answer key. The target model answers without seeing it. A judge model grades the answer; missed questions are corrected and retried before the session advances.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Answer keys are model-generated and can be wrong. Review saved examples before using them for fine-tuning; a separate judge model improves independence.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            SectionTitle("Model roles")
            if (state.isLoadingModels) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Loading imported GGUF models…", style = MaterialTheme.typography.bodySmall)
            } else if (state.models.isEmpty()) {
                Text(
                    "No usable imported GGUF models were found. Import at least one model from Settings before creating a session.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                ModelSelector(
                    label = "Question generator",
                    models = state.models,
                    selectedId = config.questionGeneratorModelId,
                    enabled = enabled,
                    onSelect = { viewModel.updateConfig(config.copy(questionGeneratorModelId = it)) },
                )
                ModelSelector(
                    label = "Target model · the AI being evaluated",
                    models = state.models,
                    selectedId = config.targetModelId,
                    enabled = enabled,
                    onSelect = { viewModel.updateConfig(config.copy(targetModelId = it)) },
                )
                ModelSelector(
                    label = "Judge model · checks answers",
                    models = state.models,
                    selectedId = config.judgeModelId,
                    enabled = enabled,
                    onSelect = { viewModel.updateConfig(config.copy(judgeModelId = it)) },
                )
                if (config.judgeModelId == config.targetModelId) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "The target and judge are the same model. This works for experimentation, but grading is not independent. Select a different judge model for a stronger evaluation.",
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            HorizontalDivider()
            SectionTitle("Question setup")
            OutlinedTextField(
                value = config.topic,
                onValueChange = { viewModel.updateConfig(config.copy(topic = it.take(120))) },
                label = { Text("Topic or subject") },
                supportingText = { Text("Examples: algebra, Android development, biology, world history.") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = enabled,
            )
            ChoiceSelector(
                label = "Difficulty",
                selected = config.difficulty,
                options = listOf("Beginner", "Intermediate", "Advanced", "Expert"),
                enabled = enabled,
                onSelect = { viewModel.updateConfig(config.copy(difficulty = it)) },
            )
            ChoiceSelector(
                label = "Question format",
                selected = config.questionFormat,
                options = listOf("Open-ended", "Short answer", "Reasoning"),
                enabled = enabled,
                onSelect = { viewModel.updateConfig(config.copy(questionFormat = it)) },
            )
            Text("Questions per session: ${config.questionCount}", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = config.questionCount.toFloat(),
                onValueChange = { viewModel.updateConfig(config.copy(questionCount = it.toInt().coerceIn(1, 50))) },
                valueRange = 1f..50f,
                steps = 48,
                enabled = enabled,
            )

            HorizontalDivider()
            SectionTitle("Retry and grading")
            ChoiceSelector(
                label = "Maximum attempts per question",
                selected = if (config.maxAttemptsPerQuestion == 0) "Unlimited · retry until correct"
                    else "${config.maxAttemptsPerQuestion} attempts",
                options = listOf(
                    "Unlimited · retry until correct",
                    "1 attempt",
                    "2 attempts",
                    "3 attempts",
                    "5 attempts",
                    "10 attempts",
                ),
                enabled = enabled,
                onSelect = { selected ->
                    val count = when (selected) {
                        "1 attempt" -> 1
                        "2 attempts" -> 2
                        "3 attempts" -> 3
                        "5 attempts" -> 5
                        "10 attempts" -> 10
                        else -> 0
                    }
                    viewModel.updateConfig(config.copy(maxAttemptsPerQuestion = count))
                },
            )
            ChoiceSelector(
                label = "Grading strictness",
                selected = config.gradingStrictness,
                options = listOf("Lenient", "Balanced", "Strict"),
                enabled = enabled,
                onSelect = { viewModel.updateConfig(config.copy(gradingStrictness = it)) },
            )
            Text("Generation temperature: ${"%.2f".format(config.temperature)}", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = config.temperature,
                onValueChange = { viewModel.updateConfig(config.copy(temperature = it)) },
                valueRange = 0.1f..1.5f,
                steps = 13,
                enabled = enabled,
            )
            OutlinedTextField(
                value = config.customInstructions,
                onValueChange = { viewModel.updateConfig(config.copy(customInstructions = it.take(2_000))) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Additional question instructions") },
                supportingText = { Text("Optional · up to 2,000 characters.") },
                minLines = 2,
                maxLines = 6,
                enabled = enabled,
            )

            HorizontalDivider()
            SectionTitle("Session")
            Text(
                "${state.completedQuestions.coerceAtMost(config.questionCount)} / ${config.questionCount} questions passed",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            LinearProgressIndicator(
                progress = { (state.completedQuestions.toFloat() / config.questionCount.coerceAtLeast(1)).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(state.phase, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = if (state.isRunning) viewModel::stopTraining else viewModel::startTraining,
                    enabled = if (state.isRunning) true else !state.isLoadingModels && state.models.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        if (state.isRunning) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                        contentDescription = null,
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(if (state.isRunning) "Stop" else if (state.currentQuestion != null) "Resume session" else "Start session")
                }
                OutlinedButton(
                    onClick = viewModel::resetProgress,
                    enabled = !state.isRunning && (state.completedQuestions > 0 || state.currentQuestion != null),
                ) { Text("Reset") }
            }

            state.currentQuestion?.let { question ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Current question", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(question.question, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Attempts: ${state.currentAttempts.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (state.currentAnswer.isNotBlank()) {
                            HorizontalDivider()
                            Text("Target model answer", style = MaterialTheme.typography.titleSmall)
                            Text(state.currentAnswer, style = MaterialTheme.typography.bodyMedium)
                        }
                        state.currentGrade?.let { grade ->
                            HorizontalDivider()
                            Text(
                                if (grade.correct) "Passed · ${grade.score}/100" else "Not passed · ${grade.score}/100",
                                color = if (grade.correct) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(grade.feedback, style = MaterialTheme.typography.bodyMedium)
                            if (!grade.correct) {
                                Text("Correct answer", style = MaterialTheme.typography.titleSmall)
                                Text(grade.correction, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        state.currentAttempts.forEach { attempt ->
                            Text(
                                "Attempt ${attempt.number}: ${if (attempt.correct) "passed" else "incorrect"} · ${attempt.score}/100",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            state.status?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }
            state.error?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }

            if (state.records.isNotEmpty()) {
                HorizontalDivider()
                SectionTitle("Passed evaluations")
                Text(
                    "${state.records.count { it.passed }} verified question-answer pairs are stored locally.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = { exportLauncher.launch("set-training-dataset.jsonl") },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null)
                    Spacer(Modifier.size(8.dp))
                    Text("Export passed examples · JSONL")
                }
                state.records.take(5).forEach { record ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(record.question, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                "${record.topic} · ${record.targetModelName} · ${record.attempts.size} attempt(s)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            HorizontalDivider()
            Text(
                "Important: SET evaluates models and creates a JSONL dataset from passed questions. It does not update GGUF model weights or perform on-device fine-tuning. The exported dataset can be used by a separate compatible supervised fine-tuning workflow. Models are loaded one at a time in this app's existing llama.cpp runtime.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ModelSelector(
    label: String,
    models: List<ModelInfo>,
    selectedId: Long,
    enabled: Boolean,
    onSelect: (Long) -> Unit,
) {
    val selected = models.firstOrNull { it.id == selectedId }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        var expanded by remember { mutableStateOf(false) }
        Box(Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(selected?.name ?: "Select an imported model", modifier = Modifier.weight(1f))
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                models.forEach { model ->
                    DropdownMenuItem(
                        text = { Text(model.name) },
                        onClick = {
                            onSelect(model.id)
                            expanded = false
                        },
                    )
                }
            }
        }
        selected?.let {
            Text(
                "${it.architecture.ifBlank { "GGUF model" }} · ${it.sizeBytes / (1024 * 1024)} MiB · context ${it.contextSize}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ChoiceSelector(
    label: String,
    selected: String,
    options: List<String>,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        var expanded by remember { mutableStateOf(false) }
        Box(Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(selected, modifier = Modifier.weight(1f))
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option) },
                        onClick = {
                            onSelect(option)
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(value: String) {
    Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
}
