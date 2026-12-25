package com.revsic.app.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.revsic.app.work.LocalAnalysisWorker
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
    private val workManager = WorkManager.getInstance(appContext)

    init {
        // WorkManager owns recovery. Only remove abandoned PCM files when no worker is using them.
        appContext.cacheDir.listFiles { file ->
            file.name.startsWith("revsic-") && file.name.endsWith(".pcm")
        }?.forEach { file ->
            if (file.lastModified() < System.currentTimeMillis() - STALE_PCM_AGE_MS) file.delete()
        }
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
        val now = Instant.now().toString()
        val job = AnalysisJob(
            id = UUID.randomUUID().toString(),
            filename = filename,
            status = AnalysisJobStatus.QUEUED,
            stage = "queued",
            result = null,
            error = null,
            createdAt = now,
            updatedAt = now,
        )
        synchronized(lock) { saveOrReplace(job, null) }

        val request = OneTimeWorkRequestBuilder<LocalAnalysisWorker>()
            .setInputData(
                Data.Builder()
                    .putString(LocalAnalysisWorker.KEY_JOB_ID, job.id)
                    .putString(LocalAnalysisWorker.KEY_URI, uri.toString())
                    .build(),
            )
            .addTag(WORK_TAG)
            .build()
        workManager.enqueueUniqueWork(workName(job.id), ExistingWorkPolicy.KEEP, request)
        job
    }

    /**
     * Called only by LocalAnalysisWorker. The persisted job is the source of truth;
     * WorkManager's database is responsible for scheduling and process-death recovery.
     */
    suspend fun processQueuedAnalysis(jobId: String, uri: Uri) = withContext(Dispatchers.IO) {
        val initial = get(jobId)
        if (initial.status == AnalysisJobStatus.CANCELLED) return@withContext
        updateJob(jobId, AnalysisJobStatus.RUNNING, "decoding", null, null)

        val pcm = File(appContext.cacheDir, "revsic-$jobId.pcm")
        try {
            val decoded = decoder.decode(uri, pcm)
            updateJob(jobId, AnalysisJobStatus.RUNNING, "analysing", null, null)
            val json = runLocalAnalysis(pcm, decoded, initial.filename)
            val result = AnalysisResult.fromJson(JSONObject(json))
            updateJob(
                jobId, AnalysisJobStatus.COMPLETED, "completed", result, null,
                JSONObject(json),
            )
        } finally {
            pcm.delete()
        }
    }

    suspend fun markFailed(jobId: String, message: String) = withContext(Dispatchers.IO) {
        val current = runCatching { get(jobId) }.getOrNull() ?: return@withContext
        if (!current.status.isTerminal) {
            updateJob(jobId, AnalysisJobStatus.FAILED, "failed", null, message)
        }
    }

    override suspend fun get(jobId: String): AnalysisJob = withContext(Dispatchers.IO) {
        load().firstOrNull { it.id == jobId }
            ?: throw IOException("This local analysis is no longer available.")
    }

    override suspend fun list(): List<AnalysisJob> = withContext(Dispatchers.IO) { load() }

    override suspend fun cancel(jobId: String): AnalysisJob = withContext(Dispatchers.IO) {
        val current = get(jobId)
        if (current.status.isTerminal) return@withContext current
        workManager.cancelUniqueWork(workName(jobId))
        updateJob(jobId, AnalysisJobStatus.CANCELLED, "cancelled", null, null)
        get(jobId)
    }

    override suspend fun delete(jobId: String) = withContext(Dispatchers.IO) {
        workManager.cancelUniqueWork(workName(jobId))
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

    private fun updateJob(
        jobId: String,
        status: AnalysisJobStatus,
        stage: String,
        result: AnalysisResult?,
        error: String?,
        resultJson: JSONObject? = null,
    ) {
        synchronized(lock) {
            val jobs = readStoredJobs().toMutableList()
            val index = jobs.indexOfFirst { it.first.id == jobId }
            if (index < 0) throw IOException("This local analysis is no longer available.")
            val (old, oldJson) = jobs[index]
            if (old.status.isTerminal) return
            val now = Instant.now().toString()
            val updated = old.copy(
                status = status,
                stage = stage,
                result = result ?: old.result,
                error = error,
                updatedAt = now,
            )
            jobs[index] = updated to (resultJson ?: oldJson)
            writeStoredJobs(jobs)
        }
    }

    private fun saveOrReplace(job: AnalysisJob, result: JSONObject?) {
        val jobs = readStoredJobs().toMutableList()
        jobs.removeAll { it.first.id == job.id }
        jobs.add(0, job to (result ?: JSONObject()))
        writeStoredJobs(jobs.take(MAX_HISTORY_ITEMS))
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
                .put("id", job.id)
                .put("filename", job.filename)
                .put("status", job.status.name.lowercase())
                .put("stage", job.stage)
                .put("result", if (job.result != null) result else JSONObject.NULL)
                .put("error", job.error ?: JSONObject.NULL)
                .put("created_at", job.createdAt)
                .put("updated_at", job.updatedAt))
        }
        val temporary = File(historyFile.parentFile, "$HISTORY_FILENAME.tmp")
        temporary.writeText(items.toString())
        if (!temporary.renameTo(historyFile)) {
            temporary.copyTo(historyFile, overwrite = true)
            temporary.delete()
        }
    }

    private fun workName(jobId: String) = "revsic-local-analysis-$jobId"

    companion object {
        private const val HISTORY_FILENAME = "analysis-history.json"
        private const val MAX_HISTORY_ITEMS = 100
        private const val MAX_SOURCE_BYTES = 50L * 1024 * 1024
        private const val STALE_PCM_AGE_MS = 24L * 60 * 60 * 1000
        private const val WORK_TAG = "revsic-local-analysis"
        private val SUPPORTED_EXTENSIONS = setOf("wav", "mp3", "flac", "m4a", "ogg")
        private val PYTHON_LOCK = Any()
    }
}
