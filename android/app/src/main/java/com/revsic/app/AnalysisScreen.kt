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
    var exportResult by remember { mutableStateOf<AnalysisResult?>(null) }
    var exportError by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        val result = exportResult
        if (uri != null && result != null) {
            val writeResult = runCatching {
                val output = requireNotNull(context.contentResolver.openOutputStream(uri)) {
                    "Could not open the selected export destination."
                }
                output.use {
                    it.write(result.toEvaluationJson().toString(2).toByteArray(Charsets.UTF_8))
                }
            }
            exportError = writeResult.exceptionOrNull()?.message
        }
        exportResult = null
    }
    val exportAnalysis: (AnalysisResult) -> Unit = { result ->
        exportError = null
        exportResult = result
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
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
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
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Analysis results", style = MaterialTheme.typography.headlineSmall)
        OutlinedButton(onClick = { onExport(result) }, modifier = Modifier.fillMaxWidth()) {
            Text("Export analysis JSON")
        }
        MetricCard("Tempo", result.tempoBpm?.let { "%.1f BPM".format(it) } ?: "Inconclusive")
        if (result.tempoCandidates.isNotEmpty()) {
            Text(
                if (result.tempoBpm == null) "Possible tempos · ambiguous" else "Other tempo hypotheses",
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                result.tempoCandidates.joinToString("  ·  ") { "%.1f BPM".format(it.bpm) },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Tempo correlation score: " + (result.tempoConfidence?.let { "%.2f".format(it) } ?: "Unavailable") +
                    " · not a probability",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        MetricCard("Estimated key", result.estimatedKey?.let { key ->
            result.estimatedKeyConfidence?.let { "$key · ${(it * 100).toInt()}% confidence" } ?: key
        } ?: "Inconclusive")
        MetricCard("Duration", "%.1f seconds".format(result.audio.durationSeconds))
        MetricCard("Beat candidates", result.beatCandidateCount.toString())
        MetricCard("Sample rate", "${result.audio.sampleRateHz} Hz")
        MetricCard("Spectral centroid",
            result.spectralCentroidMeanHz?.let { "%.0f Hz".format(it) } ?: "Unavailable")
        MetricCard("RMS loudness", result.rmsDbfs?.let { "%.1f dBFS".format(it) } ?: "Unavailable")
        EnergyTimeline(result)
        Text(
            "On-device estimates are calculated from the mixed audio. They are not recovered MIDI or original production-session data.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}


@Composable
private fun EnergyTimeline(result: AnalysisResult) {
    val windows = result.energyTimeline
    val barColor = MaterialTheme.colorScheme.primary
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Energy over time", style = MaterialTheme.typography.titleMedium)
        if (windows.isEmpty()) {
            Text("Energy timeline unavailable", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .semantics {
                        contentDescription = "Energy timeline with " + windows.size +
                            " five-second windows. " + windows.joinToString {
                                it.startSeconds.toInt().toString() + " to " +
                                    it.endSeconds.toInt().toString() + " seconds: " +
                                    it.levelDbfs + " dBFS"
                            }
                    },
            ) {
                val slotWidth = size.width / windows.size
                windows.forEachIndexed { index, window ->
                    val amplitude = Math.pow(10.0, window.relativeDb / 20.0)
                        .toFloat().coerceIn(0.025f, 1f)
                    val barHeight = size.height * amplitude
                    drawRoundRect(
                        color = barColor,
                        topLeft = androidx.compose.ui.geometry.Offset(
                            x = index * slotWidth + slotWidth * 0.14f,
                            y = size.height - barHeight,
                        ),
                        size = androidx.compose.ui.geometry.Size(
                            width = (slotWidth * 0.72f).coerceAtLeast(1f),
                            height = barHeight,
                        ),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(5.dp.toPx()),
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("0:00", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    "%d:%02d".format(
                        result.audio.durationSeconds.toInt() / 60,
                        result.audio.durationSeconds.toInt() % 60,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "Five-second RMS windows · bar height shows level relative to the loudest window",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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
