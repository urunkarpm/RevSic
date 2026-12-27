package com.revsic.app.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.app.ActivityManager
import android.net.Uri
import android.os.Build
import android.os.StatFs
import android.provider.OpenableColumns
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.revsic.app.NativeEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID

/**
 * Generates AI-separated stems locally. The source track is never uploaded.
 * A dedicated worker keeps the expensive native inference away from the UI.
 */
class StemSeparationWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val source = inputData.getString(KEY_SOURCE_URI)
            ?: return Result.failure(workDataOf(KEY_ERROR to "Choose the original audio file again."))
        val filename = inputData.getString(KEY_FILENAME) ?: "Audio track"
        val separationId = inputData.getString(KEY_SEPARATION_ID) ?: id.toString()
        val tempDir = File(applicationContext.cacheDir, "revsic-stems-$separationId")
        val outputDir = File(applicationContext.filesDir, "stem-studio/$separationId")
        val stagingDir = File(applicationContext.filesDir, "stem-studio/.staging-$separationId-$id")
        val pcm16 = File(tempDir, "decoded.pcm")
        val rawFloat = File(tempDir, "input.f32")
        val prepared = File(tempDir, "prepared.f32")

        return try {
            tempDir.mkdirs()
            stagingDir.deleteRecursively()
            check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                "Stem Studio currently requires Android 10 or later on this separation engine."
            }
            val activityManager = applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memory = ActivityManager.MemoryInfo().also(activityManager::getMemoryInfo)
            check(memory.totalMem >= MIN_TOTAL_MEMORY_BYTES && memory.availMem >= MIN_AVAILABLE_MEMORY_BYTES) {
                "This device needs more available memory to separate stems safely. Close a few apps and try again."
            }
            val sourceUri = Uri.parse(source)
            val sourceSize = applicationContext.contentResolver.query(
                sourceUri, arrayOf(OpenableColumns.SIZE), null, null, null,
            )?.use { cursor ->
                val column = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst() && column >= 0 && !cursor.isNull(column)) cursor.getLong(column) else null
            }
            require(sourceSize == null || sourceSize in 1..MAX_SOURCE_BYTES) {
                "Choose an audio file smaller than 50 MB for Stem Studio."
            }

            setStage("Checking separation model", 0f)
            setForeground(foregroundInfo("Checking separation model"))
            val model = StemModelStore(applicationContext).readyModel()
                ?: error("Download the separation model from Settings before creating stems.")

            setStage("Decoding original audio", 0.12f)
            val decoded = LocalAudioDecoder(applicationContext.contentResolver).decode(sourceUri, pcm16)
            val estimatedDiskBytes = (
                decoded.durationSeconds * (
                    44_100.0 * 2 * 4 +
                    44_100.0 * 2 * 2 * 6
                ) * DISK_HEADROOM_FACTOR
            ).toLong() + DISK_FIXED_HEADROOM_BYTES
            check(StatFs(applicationContext.filesDir.absolutePath).availableBytes >= estimatedDiskBytes) {
                "There is not enough free storage for six separated audio files. Free up space and try again."
            }

            setStage("Preparing audio for separation", 0.18f)
            pcm16ToFloat32(pcm16, rawFloat)
            pcm16.delete()
            NativeEngine.prepareInput(rawFloat.absolutePath, decoded.sampleRateHz, decoded.channels,
                prepared.absolutePath, NativeEngine.ProgressListener { fraction, _ ->
                    !isStopped && runCatching {
                        setProgressAsync(workDataOf(KEY_PROGRESS to (0.18f + fraction * 0.12f)))
                    }.isSuccess
                })
            rawFloat.delete()

            setStage("Loading local separation model", 0.30f)
            check(stagingDir.mkdirs() || stagingDir.isDirectory) { "RevSic could not create a temporary stem folder." }
            setStage("Separating vocals, rhythm and instrument layers", 0.32f)
            val selected = setOf("vocals", "drums", "bass", "guitar", "piano", "other")
            // JNI model and cancellation state are process-global. Serialize all
            // model loads and inference, and use the engine's supported CPU path.
            NativeEngineGate.mutex.withLock {
                currentCoroutineContext().ensureActive()
                NativeEngine.loadModel(model.absolutePath)
                NativeEngine.separate(
                    prepared = prepared.absolutePath,
                    outputDirectory = stagingDir.absolutePath,
                    selected = selected,
                    segmentThreads = 1,
                    computeThreads = 0,
                    useGpu = false,
                    listener = NativeEngine.ProgressListener { fraction, stage ->
                        val progress = 0.32f + fraction.coerceIn(0f, 1f) * 0.66f
                        setProgressAsync(workDataOf(KEY_PROGRESS to progress, KEY_STAGE to stage))
                        !isStopped
                    },
                )
            }
            prepared.delete()

            val stems = selected.associateWith { name ->
                File(stagingDir, "$name.wav").also { file ->
                    validateStemWav(file, decoded.durationSeconds, name)
                }
            }
            val manifest = JSONObject()
                .put("id", separationId)
                .put("source_uri", source)
                .put("filename", filename)
                .put("model", StemModelStore.MODEL_VERSION)
                .put("engine", "Demucs v4 htdemucs_6s")
                .put("generated_at", Instant.now().toString())
                .put("duration_seconds", decoded.durationSeconds)
                .put("sample_rate_hz", 44_100)
                .put("channels", 2)
                .put("bit_depth", 16)
                .put("stems", JSONArray().also { array ->
                    stems.forEach { (name, file) ->
                        array.put(JSONObject().put("name", name)
                            .put("path", File(outputDir, file.name).absolutePath).put("bytes", file.length()))
                    }
                })
            // Manifest paths describe the final location, not the staging folder.
            File(stagingDir, MANIFEST_NAME).writeText(manifest.toString(2))
            val backupDir = File(outputDir.parentFile, ".backup-$separationId-$id")
            backupDir.deleteRecursively()
            if (outputDir.exists()) {
                check(outputDir.renameTo(backupDir)) { "The previous stems could not be safely preserved." }
            }
            if (!stagingDir.renameTo(outputDir)) {
                if (backupDir.exists()) backupDir.renameTo(outputDir)
                error("New stems could not be installed; the previous result was preserved.")
            }
            backupDir.deleteRecursively()
            setStage("Stems ready", 1f)
            Result.success(workDataOf(KEY_OUTPUT_DIR to outputDir.absolutePath, KEY_SEPARATION_ID to separationId))
        } catch (cancelled: CancellationException) {
            stagingDir.deleteRecursively()
            throw cancelled
        } catch (error: UnsatisfiedLinkError) {
            stagingDir.deleteRecursively()
            Result.failure(workDataOf(KEY_ERROR to "Stem Studio's native engine is unavailable on this device build."))
        } catch (error: Exception) {
            stagingDir.deleteRecursively()
            Result.failure(workDataOf(KEY_ERROR to (error.message ?: "Stem separation could not be completed.")))
        } finally {
            pcm16.delete()
            rawFloat.delete()
            prepared.delete()
            tempDir.deleteRecursively()
            // Keep outputDir: it is the last successfully promoted result.
        }
    }

    private fun validateStemWav(file: File, expectedDuration: Double, name: String) {
        check(file.isFile && file.length() > WAV_HEADER_BYTES) { "The $name stem is missing or empty." }
        RandomAccessFile(file, "r").use { wav ->
            fun ascii(offset: Long, size: Int): String {
                val bytes = ByteArray(size)
                wav.seek(offset)
                wav.readFully(bytes)
                return bytes.toString(Charsets.US_ASCII)
            }
            fun u16(): Int = wav.readUnsignedByte() or (wav.readUnsignedByte() shl 8)
            fun u32(): Long = wav.readUnsignedByte().toLong() or
                (wav.readUnsignedByte().toLong() shl 8) or
                (wav.readUnsignedByte().toLong() shl 16) or
                (wav.readUnsignedByte().toLong() shl 24)
            check(ascii(0, 4) == "RIFF" && ascii(8, 4) == "WAVE") { "$name is not a WAV file." }
            var cursor = 12L
            var validFormat = false
            var dataBytes = 0L
            while (cursor + 8L <= wav.length()) {
                wav.seek(cursor)
                val chunk = ByteArray(4).also(wav::readFully).toString(Charsets.US_ASCII)
                val size = u32()
                val start = cursor + 8L
                check(start + size <= wav.length()) { "$name has a truncated WAV chunk." }
                if (chunk == "fmt ") {
                    check(size >= 16L) { "$name has an incomplete WAV format chunk." }
                    val format = u16()
                    val channels = u16()
                    val sampleRate = u32()
                    wav.seek(start + 14L)
                    val bits = u16()
                    validFormat = format == 1 && channels == 2 && sampleRate == 44_100L && bits == 16
                } else if (chunk == "data") dataBytes = size
                cursor = start + size + (size and 1L)
            }
            check(validFormat && dataBytes > 0L && dataBytes % 4L == 0L) {
                "$name has an unsupported or malformed PCM WAV format."
            }
            val actualDuration = dataBytes.toDouble() / (44_100.0 * 4.0)
            check(kotlin.math.abs(actualDuration - expectedDuration) <= maxOf(1.0, expectedDuration * 0.03)) {
                "$name duration does not match the source track."
            }
        }
    }

    private suspend fun setStage(stage: String, progress: Float) {
        setProgress(workDataOf(KEY_STAGE to stage, KEY_PROGRESS to progress.coerceIn(0f, 1f)))
    }

    private fun foregroundInfo(stage: String): ForegroundInfo {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Stem separation", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("RevSic is separating stems")
            .setContentText(stage)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(NOTIFICATION_ID, notification)
    }

    private suspend fun pcm16ToFloat32(source: File, destination: File) = withContext(Dispatchers.IO) {
        require(source.isFile && source.length() >= 2L && source.length() % 2L == 0L) {
            "The decoded track contains no valid PCM samples."
        }
        BufferedInputStream(FileInputStream(source)).use { input ->
            BufferedOutputStream(FileOutputStream(destination)).use { output ->
                val bytes = ByteArray(64 * 1024)
                val out = java.nio.ByteBuffer.allocate(bytes.size * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                while (true) {
                    ensureActiveForWorker()
                    val count = input.read(bytes)
                    if (count < 0) break
                    require(count % 2 == 0) { "Decoded audio ended on an incomplete PCM sample." }
                    out.clear()
                    var offset = 0
                    while (offset < count) {
                        val sample = ((bytes[offset].toInt() and 0xff) or (bytes[offset + 1].toInt() shl 8)).toShort()
                        out.putFloat(sample.toFloat() / 32768f)
                        offset += 2
                    }
                    output.write(out.array(), 0, out.position())
                }
            }
        }
    }

    private fun ensureActiveForWorker() {
        if (isStopped) throw CancellationException("Stem separation cancelled.")
    }

    companion object {
        const val KEY_SOURCE_URI = "stem_source_uri"
        const val KEY_FILENAME = "stem_filename"
        const val KEY_SEPARATION_ID = "stem_separation_id"
        const val KEY_STAGE = "stem_stage"
        const val KEY_PROGRESS = "stem_progress"
        const val KEY_OUTPUT_DIR = "stem_output_dir"
        const val KEY_ERROR = "stem_error"
        private const val CHANNEL_ID = "revsic-stem-separation"
        private const val NOTIFICATION_ID = 4202
        private const val MANIFEST_NAME = "manifest.json"
        private const val WAV_HEADER_BYTES = 44L
        private const val MIN_TOTAL_MEMORY_BYTES = 3L * 1024 * 1024 * 1024
        private const val MIN_AVAILABLE_MEMORY_BYTES = 900L * 1024 * 1024
        private const val MAX_SOURCE_BYTES = 50L * 1024 * 1024
        private const val DISK_HEADROOM_FACTOR = 1.25
        private const val DISK_FIXED_HEADROOM_BYTES = 64L * 1024 * 1024
    }
}

/**
 * Explicit, user-initiated model download. Keeping this separate from separation
 * means the app can explain the download and show its progress in Settings.
 */
class StemModelDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        return try {
            var lastPublishedProgress = -1
            setForeground(notification(0))
            StemModelStore(applicationContext).ensureModel { fraction ->
                val progress = (fraction * 100f).toInt().coerceIn(0, 100)
                // Avoid thousands of foreground-notification updates for a large model.
                if (progress != lastPublishedProgress) {
                    lastPublishedProgress = progress
                    setProgress(workDataOf(KEY_PROGRESS to progress))
                    setForeground(notification(progress))
                }
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(workDataOf(KEY_ERROR to (error.message ?: "The model download failed.")))
        }
    }

    private fun notification(progress: Int): ForegroundInfo {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "RevSic downloads", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloading RevSic separation model")
            .setContentText("HTDemucs 6-stem model · ${progress}%")
            .setProgress(100, progress, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(NOTIFICATION_ID, notification)
    }

    companion object {
        const val KEY_PROGRESS = "model_download_progress"
        const val KEY_ERROR = "model_download_error"
        private const val CHANNEL_ID = "revsic-model-download"
        private const val NOTIFICATION_ID = 4203
    }
}

internal class StemModelStore(context: Context) {
    private val modelFile = File(context.filesDir, "models/$MODEL_FILENAME")

    suspend fun ensureModel(onProgress: suspend (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val coroutineContext = currentCoroutineContext()
        downloadMutex.withLock {
        if (isValidModel(modelFile)) return@withLock modelFile
        modelFile.parentFile?.mkdirs()
        val partial = File(modelFile.parentFile, "$MODEL_FILENAME.download")
        partial.delete()
        val connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "RevSic-Android")
        }
        try {
            connection.connect()
            check(connection.responseCode in 200..299) { "The separation model download failed (HTTP ${connection.responseCode})." }
            val expectedLength = connection.contentLengthLong
            check(expectedLength in 1..MAX_MODEL_BYTES) { "The separation model download has an unexpected size." }
            connection.inputStream.use { input ->
                FileOutputStream(partial).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var copied = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        copied += count
                        onProgress((copied.toFloat() / expectedLength).coerceIn(0f, 1f))
                    }
                    output.fd.sync()
                }
            }
            check(partial.length() == expectedLength) { "The separation model download was incomplete." }
            check(sha256(partial) == MODEL_SHA256) { "The separation model failed its integrity check. Please download it again." }
            if (!partial.renameTo(modelFile)) {
                partial.copyTo(modelFile, overwrite = true)
                partial.delete()
            }
            synchronized(validationLock) { verifiedModelIdentity = modelIdentity(modelFile) }
            modelFile
        } catch (error: Exception) {
            partial.delete()
            throw error
        } finally {
            connection.disconnect()
        }
        }
    }

    fun isModelReady(): Boolean = isValidModel(modelFile)

    fun readyModel(): File? = modelFile.takeIf(::isValidModel)

    private fun isValidModel(file: File): Boolean {
        if (!file.isFile || file.length() !in 1..MAX_MODEL_BYTES) return false
        val identity = modelIdentity(file)
        synchronized(validationLock) {
            if (verifiedModelIdentity == identity) return true
            val valid = runCatching { sha256(file) == MODEL_SHA256 }.getOrDefault(false)
            if (valid) verifiedModelIdentity = identity
            return valid
        }
    }

    private fun modelIdentity(file: File): String =
        "${file.absolutePath}:${file.length()}:${file.lastModified()}"

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private val downloadMutex = Mutex()
        private val validationLock = Any()
        @Volatile private var verifiedModelIdentity: String? = null
        const val MODEL_VERSION = "htdemucs_6s-v4.1.0"
        private const val MODEL_FILENAME = "5c90dfd2.safetensors"
        private const val MODEL_URL = "https://huggingface.co/adefossez/HTDemucs-6s/resolve/3c5ee475be622df764938de97e4281a7b07ffa58/5c90dfd2.safetensors"
        private const val MODEL_SHA256 = "d2a1745f0744721f6b8ca5bf469b67c651ea5ed1b52998cab033b2158609d411"
        private const val MAX_MODEL_BYTES = 100L * 1024 * 1024
    }
}

/** Shared JNI model/cancellation state: never run two native jobs concurrently. */
private object NativeEngineGate {
    val mutex = Mutex()
}

/** Enqueue one persistent separation job for the source file already selected by the user. */
internal object StemSeparationScheduler {
    fun enqueue(context: Context, uri: Uri, filename: String, separationId: String = UUID.randomUUID().toString()): UUID {
        val request = OneTimeWorkRequestBuilder<StemSeparationWorker>()
            .setInputData(Data.Builder()
                .putString(StemSeparationWorker.KEY_SOURCE_URI, uri.toString())
                .putString(StemSeparationWorker.KEY_FILENAME, filename)
                .putString(StemSeparationWorker.KEY_SEPARATION_ID, separationId)
                .build())
            .addTag(TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "revsic-stem-separation-$separationId", ExistingWorkPolicy.KEEP, request,
        )
        return request.id
    }

    private const val TAG = "revsic-stem-separation"
}
