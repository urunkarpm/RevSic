package com.revsic.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * App-private terminal job history. Kept independent from WorkManager retention so
 * completed, failed and cancelled jobs remain visible after WorkManager prunes work.
 */
internal class AnalysisJobHistoryStore(
    private val file: File,
    private val maxItems: Int = 100,
) {
    private val lock = Any()

    init {
        require(maxItems > 0) { "History capacity must be positive." }
    }

    fun save(job: AnalysisJob, result: JSONObject) = synchronized(lock) {
        val jobs = readStoredJobs().toMutableList()
        jobs.removeAll { it.first.id == job.id }
        jobs.add(0, job to result)
        writeStoredJobs(jobs.take(maxItems))
    }

    fun load(): List<AnalysisJob> = synchronized(lock) {
        readStoredJobs().map { it.first }
    }

    fun delete(jobId: String) = synchronized(lock) {
        val jobs = readStoredJobs()
        val remaining = jobs.filterNot { it.first.id == jobId }
        require(remaining.size != jobs.size) { "Analysis not found." }
        writeStoredJobs(remaining)
    }

    private fun readStoredJobs(): List<Pair<AnalysisJob, JSONObject>> {
        if (!file.exists()) return emptyList()
        val items = runCatching { JSONArray(file.readText()) }.getOrElse { JSONArray() }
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
                .put("created_at", job.createdAt).put("updated_at", job.updatedAt)
                .put("source_uri", job.sourceUri ?: JSONObject.NULL))
        }
        file.parentFile?.mkdirs()
        val temporary = File(file.parentFile, "${file.name}.tmp")
        temporary.writeText(items.toString())
        if (!temporary.renameTo(file)) {
            temporary.copyTo(file, overwrite = true)
            temporary.delete()
        }
    }
}
