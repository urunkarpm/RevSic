package com.revsic.app.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.UUID

class LocalAudioAnalysisRepository(
    context: Context,
    private val contentResolver: ContentResolver,
) : AudioAnalysisDataSource {
    private val appContext = context.applicationContext
    private val decoder = LocalAudioDecoder(contentResolver)
    private val historyFile = File(appContext.filesDir, HISTORY_FILENAME)
    private val lock = Any()

    init {
        appContext.cacheDir.listFiles { file ->
            file.name.startsWith("revsic-") && file.name.endsWith(".pcm")
        }?.forEach { it.delete() }
    }

    override suspend fun submit(uri: Uri): AnalysisJob = withContext(Dispatchers.IO) {
        val filename = queryDisplayName(uri)
        val sourceSize = queryFileSize(uri)
        require(sourceSize == null || sourceSize in 1..MAX_SOURCE_BYTES) {
            "Choose an audio file smaller than 50 MB."
        }
        require(filename.substringAfterLast('.', "").lowercase() in SUPPORTED_EXTENSIONS) {
            "Unsupported file format. Choose WAV, MP3, FLAC, M4A or OGG."
        }
        val pcm = File(appContext.cacheDir, "revsic-${UUID.randomUUID()}.pcm")
        try {
            val decoded = decoder.decode(uri, pcm)
            val json = runLocalAnalysis(pcm, decoded, filename)
            val result = AnalysisResult.fromJson(JSONObject(json))
            val now = Instant.now().toString()
            val job = AnalysisJob(
                id = UUID.randomUUID().toString(), filename = filename,
                status = AnalysisJobStatus.COMPLETED, stage = "completed", result = result,
                error = null, createdAt = now, updatedAt = now,
            )
            save(job, JSONObject(json))
            job
        } finally {
            pcm.delete()
        }
    }

    override suspend fun get(jobId: String): AnalysisJob = withContext(Dispatchers.IO) {
        load().firstOrNull { it.id == jobId } ?: throw IOException("This local analysis is no longer available.")
    }

    override suspend fun list(): List<AnalysisJob> = withContext(Dispatchers.IO) { load() }

    override suspend fun cancel(jobId: String): AnalysisJob =
        throw IOException("This local analysis is no longer running.")

    override suspend fun delete(jobId: String) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val jobs = readStoredJobs()
            val remaining = jobs.filterNot { it.first.id == jobId }
            require(remaining.size != jobs.size) { "Analysis not found." }
            writeStoredJobs(remaining)
        }
    }

    private fun runLocalAnalysis(pcm: File, audio: DecodedAudio, filename: String): String {
        synchronized(PYTHON_LOCK) {
            if (!Python.isStarted()) Python.start(AndroidPlatform(appContext))
            return Python.getInstance().getModule("revsic_local.analyzer").callAttr(
                "analyze_pcm", pcm.absolutePath, audio.sampleRateHz, audio.channels, filename,
            ).toJava(String::class.java)
        }
    }

    private fun queryFileSize(uri: Uri): Long? {
        contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (cursor.moveToFirst() && index >= 0 && !cursor.isNull(index)) return cursor.getLong(index)
        }
        return null
    }

    private fun queryDisplayName(uri: Uri): String {
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && index >= 0) return cursor.getString(index) ?: "audio"
        }
        return "audio"
    }

    private fun save(job: AnalysisJob, result: JSONObject) {
        synchronized(lock) {
            val jobs = readStoredJobs().toMutableList()
            jobs.add(0, job to result)
            writeStoredJobs(jobs.take(MAX_HISTORY_ITEMS))
        }
    }

    private fun load(): List<AnalysisJob> = synchronized(lock) { readStoredJobs().map { it.first } }

    private fun readStoredJobs(): List<Pair<AnalysisJob, JSONObject>> {
        if (!historyFile.exists()) return emptyList()
        val items = runCatching { JSONArray(historyFile.readText()) }.getOrElse { JSONArray() }
        return buildList {
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index) ?: continue
                runCatching {
                    val job = AnalysisJob.fromJson(item)
                    add(job to (item.optJSONObject("result") ?: JSONObject()))
                }
            }
        }
    }

    private fun writeStoredJobs(jobs: List<Pair<AnalysisJob, JSONObject>>) {
        val items = JSONArray()
        jobs.forEach { (job, result) ->
            items.put(JSONObject()
                .put("id", job.id).put("filename", job.filename)
                .put("status", "completed").put("stage", "completed")
                .put("result", result).put("error", JSONObject.NULL)
                .put("created_at", job.createdAt).put("updated_at", job.updatedAt))
        }
        val temporary = File(historyFile.parentFile, "$HISTORY_FILENAME.tmp")
        temporary.writeText(items.toString())
        if (!temporary.renameTo(historyFile)) {
            temporary.copyTo(historyFile, overwrite = true)
            temporary.delete()
        }
    }

    companion object {
        private const val HISTORY_FILENAME = "analysis-history.json"
        private const val MAX_HISTORY_ITEMS = 100
        private const val MAX_SOURCE_BYTES = 50L * 1024 * 1024
        private val SUPPORTED_EXTENSIONS = setOf("wav", "mp3", "flac", "m4a", "ogg")
        private val PYTHON_LOCK = Any()
    }
}
