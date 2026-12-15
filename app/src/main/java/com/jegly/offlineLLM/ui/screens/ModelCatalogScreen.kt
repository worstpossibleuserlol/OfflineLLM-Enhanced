package com.jegly.offlineLLM.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jegly.offlineLLM.ai.HubModel
import com.jegly.offlineLLM.ai.HubModelFile
import com.jegly.offlineLLM.utils.FileUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelCatalogScreen(
    onNavigateBack: () -> Unit,
    viewModel: ModelCatalogViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Hugging Face GGUF catalogue") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "Browse public GGUF repositories. Downloads are explicit, resumable, and stored in this app's private model folder.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = viewModel::setQuery,
                    modifier = Modifier.weight(1f),
                    label = { Text("Search models") },
                    singleLine = true
                )
                Button(onClick = { viewModel.search() }, enabled = !state.isSearching) { Text("Search") }
            }

            if (state.downloadQueue.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Download queue · ${state.downloadQueue.size} model(s)",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall
                    )
                    if (!state.isDownloading) {
                        TextButton(onClick = viewModel::resumeDownloads) { Text("Resume") }
                    }
                }
                state.downloadQueue.take(3).forEachIndexed { index, file ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${index + 1}. ${file.filename}",
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall
                        )
                        TextButton(
                            onClick = { viewModel.removeQueuedDownload(file) },
                            enabled = file != state.activeDownload
                        ) { Text("Remove") }
                    }
                }
                if (state.downloadQueue.size > 3) {
                    Text(
                        "And ${state.downloadQueue.size - 3} more queued model(s).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (state.isSearching || state.isLoadingFiles) CircularProgressIndicator()
            if (state.models.isEmpty() && !state.isSearching && state.error == null && state.status == null) {
                Text(
                    "Search only starts when you tap Search. No catalogue request is made automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            state.status?.let {
                Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
            }
            if (state.isDownloading) {
                LinearProgressIndicator(
                    progress = { state.downloadProgress },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Downloading " + (state.downloadProgress * 100).toInt() + "%",
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = viewModel::pauseDownload) { Text("Pause") }
                }
            }
            state.selectedModel?.let { selected ->
                Text("GGUF files in " + selected.id, style = MaterialTheme.typography.titleSmall)
                state.files.forEach { file ->
                    ModelFileRow(file = file, onDownload = { viewModel.download(file) })
                }
            }
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(state.models, key = { it.id }) { model ->
                    ModelRepositoryRow(model, model.id == state.selectedModel?.id) {
                        viewModel.selectModel(model)
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelRepositoryRow(model: HubModel, selected: Boolean, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(model.id, style = MaterialTheme.typography.titleSmall)
            val gatedText = if (model.gated) " · gated (not downloadable here)" else ""
            Text(
                model.downloads.toString() + " downloads · " + model.likes + " likes" + gatedText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (selected) Text("Selected", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun ModelFileRow(file: HubModelFile, onDownload: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(file.filename, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                Text(
                    file.sizeBytes?.let(FileUtils::formatFileSize) ?: "Size not reported by Hub",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = onDownload, enabled = file.repositoryId.isNotBlank()) {
                Icon(Icons.Filled.Download, contentDescription = null)
                Text("Queue")
            }
        }
    }
}