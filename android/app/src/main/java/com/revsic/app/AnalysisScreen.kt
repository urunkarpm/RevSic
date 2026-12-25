package com.revsic.app

import android.net.Uri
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.revsic.app.data.AnalysisResult

@Composable
fun AnalysisScreen(viewModel: AnalysisViewModel) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var selectedName by rememberSaveable { mutableStateOf<String?>(null) }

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
                val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
            } ?: "Selected audio"
            viewModel.reset()
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("RevSic", style = MaterialTheme.typography.displayMedium)
            Text("Understand the architecture of sound.", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Choose an audio file to analyse its rhythm, tonality and sonic character.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = { picker.launch(arrayOf("audio/*")) },
                enabled = state != AnalysisUiState.Uploading,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(selectedName ?: "Choose audio file")
            }
            Button(
                onClick = { selectedUri?.let(viewModel::analyze) },
                enabled = selectedUri != null && state != AnalysisUiState.Uploading,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (state == AnalysisUiState.Uploading) "Analysing…" else "Analyse track")
            }

            when (val current = state) {
                AnalysisUiState.Idle -> Unit
                AnalysisUiState.Uploading -> {
                    CircularProgressIndicator()
                    Text("Uploading and analysing your audio. Keep the app open.")
                    OutlinedButton(
                        onClick = viewModel::cancelAnalysis,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Cancel analysis") }
                }
                is AnalysisUiState.Failure -> {
                    Text(current.message, color = MaterialTheme.colorScheme.error)
                    OutlinedButton(
                        onClick = { selectedUri?.let(viewModel::analyze) },
                        enabled = selectedUri != null,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Retry analysis") }
                }
                is AnalysisUiState.Success -> AnalysisResults(current.result)
            }
            Spacer(Modifier.height(8.dp))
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
