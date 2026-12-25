package com.revsic.app.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.revsic.app.R
import com.revsic.app.data.LocalAudioAnalysisRepository
import kotlinx.coroutines.CancellationException

class LocalAnalysisWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val jobId = inputData.getString(KEY_JOB_ID) ?: return Result.failure()
        val uriValue = inputData.getString(KEY_URI) ?: return Result.failure()
        val uri = runCatching { Uri.parse(uriValue) }.getOrNull() ?: return Result.failure()
        val repository = LocalAudioAnalysisRepository(applicationContext, applicationContext.contentResolver)

        return try {
            setForeground(createForegroundInfo())
            repository.processQueuedAnalysis(jobId, uri)
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            repository.markFailed(jobId, error.message ?: "Analysis failed. Please try again.")
            Result.failure()
        }
    }

    private fun createForegroundInfo(): ForegroundInfo {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Audio analysis", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Shows active RevSic audio analysis." },
            )
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("RevSic is analysing audio")
            .setContentText("You can keep using your phone while analysis runs.")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val KEY_JOB_ID = "job_id"
        const val KEY_URI = "audio_uri"
        private const val CHANNEL_ID = "revsic_audio_analysis"
        private const val NOTIFICATION_ID = 4107
    }
}
