package com.revsic.app.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import com.revsic.app.BuildConfig
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class AudioAnalysisRepository(
    private val contentResolver: ContentResolver,
    private val apiBaseUrl: String = API_BASE_URL,
    private val client: OkHttpClient = defaultHttpClient(),
) {
    suspend fun analyze(uri: Uri): AnalysisResult {
        val metadata = queryMetadata(contentResolver, uri)
        require(metadata.sizeBytes == null || metadata.sizeBytes <= MAX_UPLOAD_BYTES) {
            "Choose an audio file smaller than 50 MB."
        }

        val requestBody = ContentUriRequestBody(
            resolver = contentResolver,
            uri = uri,
            mediaType = metadata.mimeType?.toMediaTypeOrNull()
                ?: "application/octet-stream".toMediaType(),
            sizeBytes = metadata.sizeBytes,
        )
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", metadata.displayName, requestBody)
            .build()
        val request = Request.Builder()
            .url("$apiBaseUrl/v1/analyze")
            .post(multipart)
            .build()

        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, error: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(
                        IOException(
                            if (call.isCanceled()) "Upload cancelled." else
                                "Could not reach the RevSic analysis service. Check your connection and try again.",
                            error,
                        ),
                    )
                }

                override fun onResponse(call: Call, response: okhttp3.Response) {
                    response.use {
                        val body = it.body?.string().orEmpty()
                        if (!it.isSuccessful) {
                            val detail = runCatching {
                                JSONObject(body).optString("detail")
                            }.getOrNull()?.takeIf(String::isNotBlank)
                            if (continuation.isActive) continuation.resumeWithException(
                                IOException(detail ?: "Analysis failed (HTTP ${it.code})."),
                            )
                            return
                        }
                        try {
                            val result = AnalysisResult.fromJson(JSONObject(body))
                            if (continuation.isActive) continuation.resume(result)
                        } catch (error: Exception) {
                            if (continuation.isActive) continuation.resumeWithException(
                                IOException("The analysis service returned an invalid response.", error),
                            )
                        }
                    }
                }
            })
        }
    }

    private data class FileMetadata(
        val displayName: String,
        val mimeType: String?,
        val sizeBytes: Long?,
    )

    private fun queryMetadata(resolver: ContentResolver, uri: Uri): FileMetadata {
        var name = "audio"
        var size: Long? = null
        resolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0) name = cursor.getString(nameIndex) ?: name
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
            }
        }
        val extension = name.substringAfterLast('.', "").lowercase()
        require(extension in SUPPORTED_EXTENSIONS) {
            "Unsupported file format. Choose WAV, MP3, FLAC, M4A or OGG."
        }
        return FileMetadata(name, resolver.getType(uri), size)
    }

    private class ContentUriRequestBody(
        private val resolver: ContentResolver,
        private val uri: Uri,
        private val mediaType: MediaType,
        private val sizeBytes: Long?,
    ) : RequestBody() {
        override fun contentType(): MediaType = mediaType
        override fun contentLength(): Long = sizeBytes ?: -1L

        override fun writeTo(sink: BufferedSink) {
            val input = resolver.openInputStream(uri)
                ?: throw IOException("Could not open the selected audio file.")
            input.use { stream ->
                val source = stream.source()
                source.use {
                    val buffer = ByteArray(8 * 1024)
                    var totalBytes = 0L
                    while (true) {
                        val count = it.read(buffer)
                        if (count == -1) break
                        totalBytes += count
                        if (totalBytes > MAX_UPLOAD_BYTES) {
                            throw IOException("Choose an audio file smaller than 50 MB.")
                        }
                        sink.write(buffer, 0, count)
                    }
                }
            }
        }
    }

    companion object {
        private const val API_BASE_URL = BuildConfig.API_BASE_URL
        private const val MAX_UPLOAD_BYTES = 50L * 1024 * 1024
        private val SUPPORTED_EXTENSIONS = setOf("wav", "mp3", "flac", "m4a", "ogg")

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(2, TimeUnit.MINUTES)
            .readTimeout(2, TimeUnit.MINUTES)
            .callTimeout(3, TimeUnit.MINUTES)
            .build()
    }
}
