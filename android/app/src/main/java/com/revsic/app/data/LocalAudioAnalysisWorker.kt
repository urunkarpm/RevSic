package com.revsic.app.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf

/**
 * The worker's narrow execution boundary. Keeping WorkManager orchestration separate from
 * the concrete repository lets runtime tests exercise success/failure without Android codecs.
 */
internal interface LocalAudioAnalysisRunner {
    suspend fun analyzeNow(
        uri: Uri,
        jobId: String,
        filename: String,
        createdAt: String,
        onStage: suspend (String) -> Unit,
    ): AnalysisJob
}

open class LocalAudioAnalysisWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val uriString = inputData.getString(KEY_URI)
            ?: return Result.failure(workDataOf(KEY_ERROR to "The selected audio file is unavailable."))
        val filename = inputData.getString(KEY_FILENAME) ?: "Audio track"
        val createdAt = inputData.getString(KEY_CREATED_AT).orEmpty()
        val jobId = id.toString()
        return try {
            setProgress(workDataOf(KEY_STAGE to "Preparing audio"))
            setForeground(createForegroundInfo("Preparing audio"))
            val result = createAnalysisRunner().analyzeNow(Uri.parse(uriString), jobId, filename, createdAt) { stage ->
                setProgress(workDataOf(KEY_STAGE to stage))
                setForeground(createForegroundInfo(stage))
            }
            check(result.id == jobId && result.status == AnalysisJobStatus.COMPLETED && result.result != null) {
                "Audio analysis finished without a valid completed result."
            }
            Result.success(workDataOf(KEY_RESULT_READY to true, KEY_JOB_ID to result.id))
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val message = error.message ?: "Audio analysis failed."
            if (AnalysisRetryPolicy.shouldRetry(error, runAttemptCount)) {
                setProgress(workDataOf(KEY_STAGE to "Temporary read issue — retrying"))
                Result.retry()
            } else {
                Result.failure(workDataOf(KEY_ERROR to message, KEY_JOB_ID to jobId))
            }
        }
    }

    internal open fun createAnalysisRunner(): LocalAudioAnalysisRunner {
        val repository = LocalAudioAnalysisRepository(applicationContext, applicationContext.contentResolver)
        return object : LocalAudioAnalysisRunner {
            override suspend fun analyzeNow(
                uri: Uri,
                jobId: String,
                filename: String,
                createdAt: String,
                onStage: suspend (String) -> Unit,
            ): AnalysisJob = repository.analyzeNow(uri, jobId, filename, createdAt, onStage)
        }
    }

    private fun createForegroundInfo(stage: String): ForegroundInfo {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Audio analysis", NotificationManager.IMPORTANCE_LOW))
        }
        val notification: Notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("RevSic is analysing audio")
            .setContentText(stage)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(NOTIFICATION_ID, notification)
    }

    companion object {
        const val KEY_URI = "audio_uri"
        const val KEY_FILENAME = "audio_filename"
        const val KEY_CREATED_AT = "created_at"
        const val KEY_STAGE = "stage"
        const val KEY_ERROR = "error"
        const val KEY_RESULT_READY = "result_ready"
        const val KEY_JOB_ID = "job_id"
        const val TAG = "revsic-local-analysis"
        private const val CHANNEL_ID = "revsic-analysis"
        private const val NOTIFICATION_ID = 4201
    }
}
