package com.revsic.app

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

// Android emulator loopback to the host machine. Use HTTPS for deployed builds.
private const val API_BASE_URL = "http://10.0.2.2:8000"
private val httpClient = OkHttpClient()

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    AnalysisScreen(onAnalyze = { uri -> uploadAndAnalyze(uri) })
                }
            }
        }
    }

    private suspend fun uploadAndAnalyze(uri: Uri): JSONObject = withContext(Dispatchers.IO) {
        val name = contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        } ?: "track.wav"
        val size = contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (index >= 0 && cursor.moveToFirst()) cursor.getLong(index) else -1L
        } ?: -1L
        if (size > 50L * 1024 * 1024) {
            throw IllegalStateException("Choose an audio file smaller than 50 MB.")
        }
        val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("Could not read the selected audio file.")
        if (bytes.size > 50 * 1024 * 1024) {
            throw IllegalStateException("Choose an audio file smaller than 50 MB.")
        }
        val mediaType = contentResolver.getType(uri)?.toMediaType()
            ?: "application/octet-stream".toMediaType()
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", name, bytes.toRequestBody(mediaType))
            .build()
        val request = Request.Builder()
            .url(API_BASE_URL + "/v1/analyze")
            .post(multipart)
            .build()

        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = runCatching { JSONObject(body).optString("detail") }.getOrNull()
                throw IllegalStateException(message?.takeIf { it.isNotBlank() } ?: "Analysis failed (HTTP " + response.code + ").")
            }
            JSONObject(body)
        }
    }
}

@Composable
private fun AnalysisScreen(onAnalyze: suspend (Uri) -> JSONObject) {
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var selectedName by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        selectedUri = uri
        selectedName = uri?.let { selected ->
            context.contentResolver.query(selected, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
            }
        } ?: "Selected audio"
        result = null
        error = null
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("RevSic", style = MaterialTheme.typography.displayMedium)
        Text("Understand the architecture of sound.", style = MaterialTheme.typography.bodyLarge)
        Text(
            "Choose a track to inspect its rhythm, tonality and sonic character.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = { picker.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) {
            Text(selectedName ?: "Choose audio file")
        }
        Button(
            onClick = {
                val uri = selectedUri ?: return@Button
                scope.launch {
                    busy = true
                    error = null
                    result = null
                    try {
                        result = onAnalyze(uri)
                    } catch (exception: Exception) {
                        error = exception.message ?: "Something went wrong."
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = selectedUri != null && !busy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (busy) "Analysing audio…" else "Analyse track")
        }
        if (busy) CircularProgressIndicator()
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        result?.let { AnalysisResults(it) }
        Spacer(modifier = Modifier.height(12.dp))
        Text("Development API: " + API_BASE_URL, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AnalysisResults(data: JSONObject) {
    val tempo = data.optDouble("tempo_bpm", 0.0)
    val key = data.optJSONObject("key_estimate")
    val beatCount = data.optJSONArray("beat_times_seconds")?.length() ?: 0
    val spectral = data.optJSONObject("spectral")
    val audio = data.optJSONObject("audio")
    val loudness = data.optJSONObject("loudness")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Analysis results", style = MaterialTheme.typography.headlineSmall)
        MetricCard("Tempo", if (tempo > 0) "%.1f BPM".format(tempo) else "Inconclusive")
        MetricCard("Estimated key", key?.optString("label", "Inconclusive") ?: "Inconclusive")
        MetricCard("Duration", "%.1f seconds".format(audio?.optDouble("duration_seconds") ?: 0.0))
        MetricCard("Beat candidates", beatCount.toString())
        MetricCard("Sample rate", (audio?.optInt("sample_rate_hz") ?: 0).toString() + " Hz")
        MetricCard("Spectral centroid", "%.0f Hz".format(spectral?.optDouble("centroid_mean_hz") ?: 0.0))
        MetricCard("RMS loudness", "%.1f dBFS".format(loudness?.optDouble("rms_dbfs") ?: 0.0))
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
        Row(modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(value, style = MaterialTheme.typography.titleMedium)
        }
    }
}
