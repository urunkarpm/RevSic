package com.revsic.app

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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

    LaunchedEffect(Unit) { viewModel.refreshHistory() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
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
    val activeJobRunning = activeStatus == AnalysisJobStatus.QUEUED ||
        activeStatus == AnalysisJobStatus.RUNNING

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("RevSic", style = MaterialTheme.typography.displayMedium)
            Text("Understand the architecture of sound.", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Choose a track to inspect its rhythm, tonality and sonic character.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedButton(
                onClick = { picker.launch(arrayOf("audio/*")) },
                enabled = !state.isUploading && !activeJobRunning,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(selectedName ?: "Choose audio file")
            }
            Button(
                onClick = { selectedUri?.let(viewModel::analyze) },
                enabled = selectedUri != null && !state.isUploading && !activeJobRunning,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (state.isUploading) "Uploading audio…" else "Analyse track")
            }

            if (state.isUploading) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator()
                    Text("Uploading securely. The analysis will continue on the server.")
                }
            }

            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
            }

            state.activeJob?.let { job ->
                ActiveAnalysis(job, viewModel)
            }

            Text("Your analyses", style = MaterialTheme.typography.headlineSmall)
            state.historyError?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
            }
            if (state.history.isEmpty()) {
                Text(
                    "Your completed and in-progress analyses will appear here.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                state.history.forEach { job ->
                    HistoryItem(
                        job = job,
                        onOpen = { viewModel.openAnalysis(job) },
                        onDelete = { viewModel.deleteAnalysis(job.id) },
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun ActiveAnalysis(job: AnalysisJob, viewModel: AnalysisViewModel) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(job.filename, style = MaterialTheme.typography.titleMedium)
            Text(
                when (job.status) {
                    AnalysisJobStatus.QUEUED -> "Queued"
                    AnalysisJobStatus.RUNNING -> "Analysing · ${job.stage.replace('_', ' ')}"
                    AnalysisJobStatus.COMPLETED -> "Analysis complete"
                    AnalysisJobStatus.FAILED -> "Analysis failed"
                    AnalysisJobStatus.CANCELLED -> "Analysis cancelled"
                    AnalysisJobStatus.UNKNOWN -> "Status unavailable"
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (job.status) {
                AnalysisJobStatus.QUEUED, AnalysisJobStatus.RUNNING -> {
                    CircularProgressIndicator()
                    Text("The server is processing this track. You can leave the app and return later.")
                    OutlinedButton(
                        onClick = viewModel::cancelAnalysis,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Cancel analysis") }
                }
                AnalysisJobStatus.COMPLETED -> {
                    if (job.result != null) {
                        AnalysisResults(job.result)
                    } else {
                        Text("The server completed this job without a readable result.")
                    }
                }
                AnalysisJobStatus.FAILED -> {
                    Text(job.error ?: "Analysis failed. Please try again.", color = MaterialTheme.colorScheme.error)
                }
                AnalysisJobStatus.CANCELLED -> Text("This analysis was cancelled.")
                AnalysisJobStatus.UNKNOWN -> Text("Refresh the analysis history to check its status.")
            }
        }
    }
}

@Composable
private fun HistoryItem(job: AnalysisJob, onOpen: () -> Unit, onDelete: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(job.filename, style = MaterialTheme.typography.titleSmall)
            Text(
                job.status.name.lowercase().replaceFirstChar { it.uppercase() },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onOpen) { Text("Open") }
                if (job.status.isTerminal) {
                    OutlinedButton(onClick = onDelete) { Text("Delete") }
                }
            }
        }
    }
}

@Composable
private fun AnalysisResults(result: AnalysisResult) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Analysis results", style = MaterialTheme.typography.headlineSmall)
        MetricCard("Tempo", result.tempoBpm?.let { "%.1f BPM".format(it) } ?: "Inconclusive")
        MetricCard(
            "Estimated key",
            result.estimatedKey?.let { key ->
                result.estimatedKeyConfidence?.let { confidence ->
                    "$key · ${(confidence * 100).toInt()}% confidence"
                } ?: key
            } ?: "Inconclusive",
        )
        MetricCard("Duration", "%.1f seconds".format(result.audio.durationSeconds))
        MetricCard("Beat candidates", result.beatCandidateCount.toString())
        MetricCard("Sample rate", "${result.audio.sampleRateHz} Hz")
        MetricCard(
            "Spectral centroid",
            result.spectralCentroidMeanHz?.let { "%.0f Hz".format(it) } ?: "Unavailable",
        )
        MetricCard("RMS loudness", result.rmsDbfs?.let { "%.1f dBFS".format(it) } ?: "Unavailable")
        Text(
            "Tempo, beats and key are estimates from the mixed audio, not recovered source-session data.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MetricCard(label: String, value: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(value, style = MaterialTheme.typography.titleMedium)
        }
    }
}
