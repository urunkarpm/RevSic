package com.revsic.app

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.revsic.app.data.AnalysisJob
import com.revsic.app.data.AnalysisJobStatus
import com.revsic.app.data.AnalysisResult

@Composable
fun AnalysisScreen(viewModel: AnalysisViewModel) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var selectedName by rememberSaveable { mutableStateOf<String?>(null) }
    var exportJson by rememberSaveable { mutableStateOf<String?>(null) }
    var exportError by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        val json = exportJson
        if (uri != null && json != null) {
            val writeResult = runCatching {
                val output = requireNotNull(context.contentResolver.openOutputStream(uri)) {
                    "Could not open the selected export destination."
                }
                output.use {
                    it.write(json.toByteArray(Charsets.UTF_8))
                }
            }
            exportError = writeResult.exceptionOrNull()?.message
        }
        exportJson = null
    }
    val exportAnalysis: (AnalysisResult) -> Unit = { result ->
        exportError = null
        exportJson = result.toEvaluationJson().toString(2)
        val baseName = result.filename.substringBeforeLast('.', result.filename)
            .replace(Regex("[^A-Za-z0-9._-]+"), "-").trim('-', '.')
            .ifBlank { "revsic-analysis" }
        exportLauncher.launch("$baseName.revsic.json")
    }

    LaunchedEffect(Unit) { viewModel.refreshHistory() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            selectedUri = uri
            selectedName = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
            } ?: "Selected audio"
        }
    }

    val activeStatus = state.activeJob?.status
    val activeJobRunning = activeStatus == AnalysisJobStatus.QUEUED || activeStatus == AnalysisJobStatus.RUNNING

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("RevSic", style = MaterialTheme.typography.displayMedium)
            Text("Understand the architecture of sound.", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Analyse a track privately on this device. No server or internet connection required.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = { picker.launch(arrayOf("audio/*")) },
                enabled = !state.isUploading && !activeJobRunning,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(selectedName ?: "Choose audio file") }
            Button(
                onClick = { selectedUri?.let(viewModel::analyze) },
                enabled = selectedUri != null && !state.isUploading && !activeJobRunning,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (state.isUploading) "Analysing on device…" else "Analyse track") }

            if (state.isUploading) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator()
                    Text("Analysis runs in the background. You can leave RevSic while it works.")
                }
            }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            exportError?.let { Text("Export failed: $it", color = MaterialTheme.colorScheme.error) }
            state.activeJob?.let { job ->
                AnalysisProgressCard(
                    job = job,
                    onCancel = viewModel::cancelAnalysis,
                ) {
                    if (job.result != null) {
                        AnalysisResults(job.result, onExport = exportAnalysis)
                    } else {
                        Text("The local analysis completed without a readable result.")
                    }
                }
            }

            Text("Your analyses", style = MaterialTheme.typography.headlineSmall)
            state.historyError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (state.history.isEmpty()) {
                Text("Your analysis history is stored privately on this device.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                state.history.forEach { job ->
                    HistoryItem(job, onOpen = { viewModel.openAnalysis(job) },
                        onDelete = { viewModel.deleteAnalysis(job.id) })
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun HistoryItem(job: AnalysisJob, onOpen: () -> Unit, onDelete: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(job.filename, style = MaterialTheme.typography.titleSmall)
            Text("On-device · " + job.status.name.lowercase().replaceFirstChar { it.uppercase() },
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onOpen) { Text("Open") }
                if (job.status.isTerminal) OutlinedButton(onClick = onDelete) { Text("Delete") }
            }
        }
    }
}

@Composable
private fun AnalysisResults(result: AnalysisResult, onExport: (AnalysisResult) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Your track, explained", style = MaterialTheme.typography.headlineSmall)
        OutlinedButton(onClick = { onExport(result) }, modifier = Modifier.fillMaxWidth()) {
            Text("Export analysis JSON")
        }
        IncrementalAnalysisDashboard(result)
        Text(
            "These observations describe measurable changes in the finished mix. They do not identify exact instruments or prove where a verse, chorus or drop begins.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MetricCard(label: String, value: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(value, style = MaterialTheme.typography.titleMedium)
        }
    }
}
