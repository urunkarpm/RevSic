package com.revsic.app.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.UUID

class LocalAudioAnalysisRepository(context: Context, private val contentResolver: ContentResolver) : AudioAnalysisDataSource {
    private val appContext = context.applicationContext
    private val decoder = LocalAudioDecoder(contentResolver)
    private val historyFile = File(appContext.filesDir, HISTORY_FILENAME)
    private val metadataFile = File(appContext.filesDir, JOB_METADATA_FILENAME)
    private val lock = Any()
    private val workManager = WorkManager.getInstance(appContext)

    init {
        val staleBefore = System.currentTimeMillis() - STALE_PCM_AGE_MS
        appContext.cacheDir.listFiles { file ->
            file.name.startsWith("revsic-") && file.name.endsWith(".pcm") && file.lastModified() < staleBefore
        }?.forEach { it.delete() }
    }

    override suspend fun submit(uri: Uri): AnalysisJob = withContext(Dispatchers.IO) {
        val filename = queryDisplayName(uri)
        val sourceSize = queryFileSize(uri)
        require(sourceSize == null || sourceSize in 1..MAX_SOURCE_BYTES) { "Choose an audio file smaller than 50 MB." }
        require(filename.substringAfterLast('.', "").lowercase() in SUPPORTED_EXTENSIONS) {
            "Unsupported file format. Choose WAV, MP3, FLAC, M4A or OGG."
        }
        val createdAt = Instant.now().toString()
        val requestId = UUID.randomUUID()
        val request = OneTimeWorkRequestBuilder<LocalAudioAnalysisWorker>()
            .setId(requestId)
            .setInputData(workDataOf(
                LocalAudioAnalysisWorker.KEY_URI to uri.toString(),
                LocalAudioAnalysisWorker.KEY_FILENAME to filename,
                LocalAudioAnalysisWorker.KEY_CREATED_AT to createdAt,
            ))
            .addTag(LocalAudioAnalysisWorker.TAG)
            .build()
        saveMetadata(requestId.toString(), filename, createdAt)
        workManager.enqueueUniqueWork("revsic-analysis-$requestId", ExistingWorkPolicy.KEEP, request)
        AnalysisJob(requestId.toString(), filename, AnalysisJobStatus.QUEUED, "queued", null, null, createdAt, createdAt)
    }

    /** Worker entry point. WorkManager owns this operation's lifetime and retries. */
    suspend fun analyzeNow(
        uri: Uri,
        jobId: String,
        filename: String,
        createdAt: String,
        onStage: suspend (String) -> Unit,
    ): AnalysisJob = withContext(Dispatchers.IO) {
        val sourceSize = queryFileSize(uri)
        require(sourceSize == null || sourceSize in 1..MAX_SOURCE_BYTES) { "Choose an audio file smaller than 50 MB." }
        onStage("Decoding audio")
        val pcm = File(appContext.cacheDir, "revsic-$jobId.pcm")
        try {
            val decoded = decoder.decode(uri, pcm)
            onStage("Analysing signal")
            val json = runLocalAnalysis(pcm, decoded, filename)
            val result = AnalysisResult.fromJson(JSONObject(json))
            onStage("Saving results")
            val now = Instant.now().toString()
            val job = AnalysisJob(
                id = jobId, filename = filename, status = AnalysisJobStatus.COMPLETED,
                stage = "completed", result = result, error = null,
                createdAt = createdAt.ifBlank { now }, updatedAt = now,
            )
            save(job, JSONObject(json))
            job
        } finally {
            pcm.delete()
        }
    }

    override suspend fun get(jobId: String): AnalysisJob = withContext(Dispatchers.IO) {
        val id = runCatching { UUID.fromString(jobId) }.getOrElse {
            return@withContext load().firstOrNull { it.id == jobId }
                ?: throw IOException("This local analysis is no longer available.")
        }
        val info = workManager.getWorkInfoByIdFlow(id).first()
        if (info == null) return@withContext load().firstOrNull { it.id == jobId }
            ?: throw IOException("This local analysis is no longer available.")
        mapWorkInfo(info)
    }

    override suspend fun list(): List<AnalysisJob> = withContext(Dispatchers.IO) {
        val workInfos = workManager.getWorkInfosByTagFlow(LocalAudioAnalysisWorker.TAG).first()
        val stored = load()
        val jobs = workInfos.mapNotNull { info -> runCatching { mapWorkInfo(info) }.getOrNull() }
        val retainedIds = (stored.map { it.id } + workInfos.filterNot { it.state.isFinished }.map { it.id.toString() }).toSet()
        pruneMetadata(retainedIds)
        (jobs + stored).distinctBy { it.id }.sortedByDescending { it.updatedAt }
    }

    override suspend fun cancel(jobId: String): AnalysisJob {
        val id = UUID.fromString(jobId)
        workManager.cancelWorkById(id)
        val info = workManager.getWorkInfoByIdFlow(id).first { it?.state?.isFinished == true }
            ?: throw IOException("The analysis job could not be found.")
        return mapWorkInfo(info)
    }

    override suspend fun delete(jobId: String) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val jobs = readStoredJobs()
            val remaining = jobs.filterNot { it.first.id == jobId }
            require(remaining.size != jobs.size) { "Analysis not found." }
            writeStoredJobs(remaining)
            removeMetadata(jobId)
        }
    }

    private fun mapWorkInfo(info: WorkInfo): AnalysisJob {
        val id = info.id.toString()
        val metadata = readMetadata(id)
        val filename = metadata.optString("filename", "Audio track")
        val createdAt = metadata.optString("created_at", "")
        if (info.state == WorkInfo.State.SUCCEEDED) {
            return load().firstOrNull { it.id == id }
                ?: throw IOException("The completed analysis result is not available.")
        }
        val status = when (info.state) {
            WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> AnalysisJobStatus.QUEUED
            WorkInfo.State.RUNNING -> AnalysisJobStatus.RUNNING
            WorkInfo.State.CANCELLED -> AnalysisJobStatus.CANCELLED
            WorkInfo.State.FAILED -> AnalysisJobStatus.FAILED
            WorkInfo.State.SUCCEEDED -> AnalysisJobStatus.COMPLETED
        }
        val stage = info.progress.getString(LocalAudioAnalysisWorker.KEY_STAGE)
            ?: if (status == AnalysisJobStatus.QUEUED) "queued" else status.name.lowercase()
        val error = info.outputData.getString(LocalAudioAnalysisWorker.KEY_ERROR)
        val updatedAt = Instant.now().toString()
        val job = AnalysisJob(id, filename, status, stage, null, error, createdAt, updatedAt)
        if (status.isTerminal) {
            load().firstOrNull { it.id == id }?.let { return it }
            if (metadata.length() == 0) {
                throw IOException("This local analysis is no longer available.")
            }
            return job.also {
                save(it, JSONObject())
                removeMetadata(id)
            }
        }
        return job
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

    private fun saveMetadata(id: String, filename: String, createdAt: String) {
        synchronized(lock) {
            val root = readMetadataRoot()
            root.put(id, JSONObject().put("filename", filename).put("created_at", createdAt))
            writeMetadataRoot(root)
        }
    }

    private fun readMetadata(id: String): JSONObject = synchronized(lock) {
        readMetadataRoot().optJSONObject(id) ?: JSONObject()
    }

    private fun removeMetadata(id: String) = synchronized(lock) {
        val root = readMetadataRoot()
        root.remove(id)
        writeMetadataRoot(root)
    }

    private fun pruneMetadata(retainedIds: Set<String>) = synchronized(lock) {
        val root = readMetadataRoot()
        val iterator = root.keys()
        val staleIds = mutableListOf<String>()
        while (iterator.hasNext()) {
            val id = iterator.next()
            if (id !in retainedIds) staleIds += id
        }
        staleIds.forEach(root::remove)
        writeMetadataRoot(root)
    }

    private fun writeMetadataRoot(root: JSONObject) {
        val temp = File(metadataFile.parentFile, "$JOB_METADATA_FILENAME.tmp")
        temp.writeText(root.toString())
        if (!temp.renameTo(metadataFile)) {
            temp.copyTo(metadataFile, overwrite = true)
            temp.delete()
        }
    }

    private fun readMetadataRoot(): JSONObject {
        if (!metadataFile.exists()) return JSONObject()
        return runCatching { JSONObject(metadataFile.readText()) }.getOrElse { JSONObject() }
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
                .put("status", job.status.name.lowercase()).put("stage", job.stage)
                .put("result", if (result.length() > 0) result else JSONObject.NULL)
                .put("error", job.error ?: JSONObject.NULL)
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
        private const val JOB_METADATA_FILENAME = "analysis-jobs.json"
        private const val MAX_HISTORY_ITEMS = 100
        private const val MAX_SOURCE_BYTES = 50L * 1024 * 1024
        private const val STALE_PCM_AGE_MS = 24L * 60 * 60 * 1000
        private val SUPPORTED_EXTENSIONS = setOf("wav", "mp3", "flac", "m4a", "ogg")
        private val PYTHON_LOCK = Any()
    }
}
