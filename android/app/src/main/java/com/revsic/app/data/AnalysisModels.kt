package com.revsic.app.data

import org.json.JSONObject

data class AudioMetadata(
    val durationSeconds: Double,
    val sampleRateHz: Int,
    val channels: Int,
)

data class AnalysisResult(
    val filename: String,
    val audio: AudioMetadata,
    val tempoBpm: Double?,
    val beatCandidateCount: Int,
    val estimatedKey: String?,
    val estimatedKeyConfidence: Double?,
    val spectralCentroidMeanHz: Double?,
    val rmsDbfs: Double?,
) {
    companion object {
        fun fromJson(json: JSONObject): AnalysisResult {
            val audio = requireNotNull(json.optJSONObject("audio")) {
                "The server returned an incomplete analysis result."
            }
            val duration = audio.optDouble("duration_seconds", Double.NaN)
            val sampleRate = audio.optInt("sample_rate_hz", -1)
            val channels = audio.optInt("channels", -1)
            require(duration.isFinite() && duration > 0.0 && sampleRate > 0 && channels > 0) {
                "The server returned invalid audio metadata."
            }

            val tempo = json.optDouble("tempo_bpm", Double.NaN).takeIf {
                it.isFinite() && it > 0.0
            }
            val keyEstimate = json.optJSONObject("key_estimate")
            val key = keyEstimate
                ?.optString("label")
                ?.takeIf { it.isNotBlank() && it != "null" && it != "Inconclusive" }
            val keyConfidence = keyEstimate
                ?.optDouble("confidence", Double.NaN)
                ?.takeIf { it.isFinite() && it in 0.0..1.0 }
            val centroid = json.optJSONObject("spectral")
                ?.optDouble("centroid_mean_hz", Double.NaN)
                ?.takeIf { it.isFinite() && it >= 0.0 }
            val rms = json.optJSONObject("loudness")
                ?.optDouble("rms_dbfs", Double.NaN)
                ?.takeIf { it.isFinite() }
            val beats = json.optJSONArray("beat_times_seconds")?.length() ?: 0

            return AnalysisResult(
                filename = json.optString("filename", "Audio track"),
                audio = AudioMetadata(duration, sampleRate, channels),
                tempoBpm = tempo,
                beatCandidateCount = beats,
                estimatedKey = key,
                estimatedKeyConfidence = keyConfidence,
                spectralCentroidMeanHz = centroid,
                rmsDbfs = rms,
            )
        }
    }
}
