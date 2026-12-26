package com.revsic.app.data

import org.json.JSONArray
import org.json.JSONObject

data class AudioMetadata(
    val durationSeconds: Double,
    val sampleRateHz: Int,
    val channels: Int,
)

data class EnergyWindow(
    val startSeconds: Double,
    val endSeconds: Double,
    val levelDbfs: Double,
    val relativeDb: Double,
)

data class TempoCandidate(val bpm: Double, val score: Double)

data class HarmonicFingerprintWindow(
    val startSeconds: Double,
    val endSeconds: Double,
    val chroma: List<Double>,
)

data class StructureBoundary(
    val timeSeconds: Double,
    val novelty: Double,
)

data class RepeatedPassage(
    val firstStartSeconds: Double,
    val firstEndSeconds: Double,
    val secondStartSeconds: Double,
    val secondEndSeconds: Double,
    val similarity: Double,
)

data class ListeningInsight(
    val category: String,
    val title: String,
    val detail: String,
    val confidence: Double,
    val startSeconds: Double?,
    val endSeconds: Double?,
)

data class SoundProfileWindow(
    val startSeconds: Double,
    val endSeconds: Double,
    val bassShare: Double,
    val bodyShare: Double,
    val presenceShare: Double,
    val airShare: Double,
    val rhythmicActivity: Double,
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
    val energyTimeline: List<EnergyWindow>,
    val tempoConfidence: Double? = null,
    val tempoCandidates: List<TempoCandidate> = emptyList(),
    val beatTimesSeconds: List<Double> = emptyList(),
    val soundProfileTimeline: List<SoundProfileWindow> = emptyList(),
    val harmonicFingerprintTimeline: List<HarmonicFingerprintWindow> = emptyList(),
    val listeningInsights: List<ListeningInsight> = emptyList(),
    val structureBoundaries: List<StructureBoundary> = emptyList(),
    val repeatedPassages: List<RepeatedPassage> = emptyList(),
) {
    /** Export only derived measurements; source audio is never included. */
    fun toEvaluationJson(): JSONObject = JSONObject()
        .put("schema_version", 1)
        .put("analysis_source", "revsic_on_device")
        .put("filename", filename)
        .put("audio", JSONObject()
            .put("duration_seconds", audio.durationSeconds)
            .put("sample_rate_hz", audio.sampleRateHz)
            .put("channels", audio.channels))
        .put("tempo_bpm", tempoBpm ?: JSONObject.NULL)
        .put("tempo_confidence", tempoConfidence ?: JSONObject.NULL)
        .put("tempo_candidates", JSONArray().also { array ->
            tempoCandidates.forEach { array.put(JSONObject().put("bpm", it.bpm).put("score", it.score)) }
        })
        .put("beat_times_seconds", JSONArray().also { array -> beatTimesSeconds.forEach { beat -> array.put(beat) } })
        .put("key_estimate", JSONObject()
            .put("label", estimatedKey ?: JSONObject.NULL)
            .put("confidence", estimatedKeyConfidence ?: JSONObject.NULL))
        .put("spectral", JSONObject().put("centroid_mean_hz", spectralCentroidMeanHz ?: JSONObject.NULL))
        .put("loudness", JSONObject().put("rms_dbfs", rmsDbfs ?: JSONObject.NULL))
        .put("harmonic_fingerprint_timeline", JSONArray().also { array ->
            harmonicFingerprintTimeline.forEach { window ->
                array.put(JSONObject()
                    .put("start_seconds", window.startSeconds)
                    .put("end_seconds", window.endSeconds)
                    .put("chroma", JSONArray(window.chroma)))
            }
        })
        .put("sound_profile_timeline", JSONArray().also { array ->
            soundProfileTimeline.forEach { window ->
                array.put(JSONObject()
                    .put("start_seconds", window.startSeconds)
                    .put("end_seconds", window.endSeconds)
                    .put("bass_share", window.bassShare)
                    .put("body_share", window.bodyShare)
                    .put("presence_share", window.presenceShare)
                    .put("air_share", window.airShare)
                    .put("rhythmic_activity", window.rhythmicActivity))
            }
        })
        .put("structure_boundaries", JSONArray().also { array ->
            structureBoundaries.forEach { boundary ->
                array.put(JSONObject()
                    .put("time_seconds", boundary.timeSeconds)
                    .put("novelty", boundary.novelty))
            }
        })
        .put("repeated_passages", JSONArray().also { array ->
            repeatedPassages.forEach { passage ->
                array.put(JSONObject()
                    .put("first_start_seconds", passage.firstStartSeconds)
                    .put("first_end_seconds", passage.firstEndSeconds)
                    .put("second_start_seconds", passage.secondStartSeconds)
                    .put("second_end_seconds", passage.secondEndSeconds)
                    .put("similarity", passage.similarity))
            }
        })
        .put("listening_insights", JSONArray().also { array ->
            listeningInsights.forEach { insight ->
                array.put(JSONObject()
                    .put("category", insight.category)
                    .put("title", insight.title)
                    .put("detail", insight.detail)
                    .put("confidence", insight.confidence)
                    .put("start_seconds", insight.startSeconds ?: JSONObject.NULL)
                    .put("end_seconds", insight.endSeconds ?: JSONObject.NULL))
            }
        })
        .put("energy_timeline", JSONArray().also { array ->
            energyTimeline.forEach { window ->
                array.put(JSONObject()
                    .put("start_seconds", window.startSeconds)
                    .put("end_seconds", window.endSeconds)
                    .put("level_dbfs", window.levelDbfs)
                    .put("relative_db", window.relativeDb))
            }
        })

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
            val rawBeats = json.optJSONArray("beat_times_seconds") ?: JSONArray()
            val beatTimes = buildList {
                for (index in 0 until rawBeats.length()) {
                    val beat = rawBeats.optDouble(index, Double.NaN)
                    if (beat.isFinite() && beat >= 0.0 && beat <= duration) add(beat)
                }
            }.takeIf { it == it.sorted() } ?: emptyList()
            val beats = beatTimes.size
            val tempoConfidence = json.optDouble("tempo_confidence", Double.NaN)
                .takeIf { it.isFinite() && it in 0.0..1.0 }
            val tempoCandidates = buildList {
                val candidates = json.optJSONArray("tempo_candidates") ?: JSONArray()
                for (index in 0 until candidates.length()) {
                    val candidate = candidates.optJSONObject(index) ?: continue
                    val bpm = candidate.optDouble("bpm", Double.NaN)
                    val score = candidate.optDouble("score", Double.NaN)
                    if (bpm.isFinite() && bpm in 30.0..300.0 && score.isFinite() && score in 0.0..1.0) {
                        add(TempoCandidate(bpm, score))
                    }
                }
            }
            val energyTimeline = buildList {
                val windows = json.optJSONArray("energy_timeline") ?: JSONArray()
                for (index in 0 until windows.length()) {
                    val window = windows.optJSONObject(index) ?: continue
                    val start = window.optDouble("start_seconds", Double.NaN)
                    val end = window.optDouble("end_seconds", Double.NaN)
                    val level = window.optDouble("level_dbfs", Double.NaN)
                    val relative = window.optDouble("relative_db", Double.NaN)
                    if (start.isFinite() && end.isFinite() && end > start &&
                        level.isFinite() && relative.isFinite()
                    ) add(EnergyWindow(start, end, level, relative))
                }
            }

            val soundProfileTimeline = buildList {
                val windows = json.optJSONArray("sound_profile_timeline") ?: JSONArray()
                for (index in 0 until windows.length()) {
                    val window = windows.optJSONObject(index) ?: continue
                    val start = window.optDouble("start_seconds", Double.NaN)
                    val end = window.optDouble("end_seconds", Double.NaN)
                    val bass = window.optDouble("bass_share", Double.NaN)
                    val body = window.optDouble("body_share", Double.NaN)
                    val presence = window.optDouble("presence_share", Double.NaN)
                    val air = window.optDouble("air_share", Double.NaN)
                    val rhythm = window.optDouble("rhythmic_activity", Double.NaN)
                    if (start.isFinite() && end.isFinite() && end > start &&
                        listOf(bass, body, presence, air, rhythm).all { it.isFinite() && it in 0.0..1.0 }
                    ) add(SoundProfileWindow(start, end, bass, body, presence, air, rhythm))
                }
            }
            val harmonicFingerprintTimeline = buildList {
                val windows = json.optJSONArray("harmonic_fingerprint_timeline") ?: JSONArray()
                for (index in 0 until windows.length()) {
                    val window = windows.optJSONObject(index) ?: continue
                    val start = window.optDouble("start_seconds", Double.NaN)
                    val end = window.optDouble("end_seconds", Double.NaN)
                    val rawChroma = window.optJSONArray("chroma") ?: continue
                    val chroma = buildList {
                        for (bin in 0 until rawChroma.length()) {
                            add(rawChroma.optDouble(bin, Double.NaN))
                        }
                    }
                    if (start.isFinite() && end.isFinite() && end > start &&
                        chroma.size == 12 && chroma.all { it.isFinite() && it in 0.0..1.0 }
                    ) add(HarmonicFingerprintWindow(start, end, chroma))
                }
            }
            val structureBoundaries = buildList {
                val items = json.optJSONArray("structure_boundaries") ?: JSONArray()
                for (index in 0 until items.length()) {
                    val item = items.optJSONObject(index) ?: continue
                    val time = item.optDouble("time_seconds", Double.NaN)
                    val novelty = item.optDouble("novelty", Double.NaN)
                    if (time.isFinite() && time in 0.0..duration &&
                        novelty.isFinite() && novelty in 0.0..1.0
                    ) add(StructureBoundary(time, novelty))
                }
            }.sortedBy { it.timeSeconds }
            val repeatedPassages = buildList {
                val items = json.optJSONArray("repeated_passages") ?: JSONArray()
                for (index in 0 until items.length()) {
                    val item = items.optJSONObject(index) ?: continue
                    val firstStart = item.optDouble("first_start_seconds", Double.NaN)
                    val firstEnd = item.optDouble("first_end_seconds", Double.NaN)
                    val secondStart = item.optDouble("second_start_seconds", Double.NaN)
                    val secondEnd = item.optDouble("second_end_seconds", Double.NaN)
                    val similarity = item.optDouble("similarity", Double.NaN)
                    if (firstStart.isFinite() && firstEnd.isFinite() &&
                        secondStart.isFinite() && secondEnd.isFinite() &&
                        firstStart >= 0.0 && firstStart < firstEnd && firstEnd <= duration &&
                        secondStart >= 0.0 && secondStart < secondEnd && secondEnd <= duration &&
                        similarity.isFinite() && similarity in 0.0..1.0
                    ) add(RepeatedPassage(firstStart, firstEnd, secondStart, secondEnd, similarity))
                }
            }.take(12)
            val listeningInsights = buildList {
                val items = json.optJSONArray("listening_insights") ?: JSONArray()
                for (index in 0 until items.length()) {
                    val item = items.optJSONObject(index) ?: continue
                    val category = item.optString("category").takeIf { it.isNotBlank() } ?: continue
                    val title = item.optString("title").takeIf { it.isNotBlank() } ?: continue
                    val detail = item.optString("detail").takeIf { it.isNotBlank() } ?: continue
                    val confidence = item.optDouble("confidence", Double.NaN)
                    if (!confidence.isFinite() || confidence !in 0.0..1.0) continue
                    val rawStart = item.optDouble("start_seconds", Double.NaN)
                    val rawEnd = item.optDouble("end_seconds", Double.NaN)
                    val hasValidRange = rawStart.isFinite() && rawEnd.isFinite() &&
                        rawStart >= 0.0 && rawStart < rawEnd && rawEnd <= duration
                    val start = rawStart.takeIf { hasValidRange }
                    val end = rawEnd.takeIf { hasValidRange }
                    add(ListeningInsight(category, title, detail, confidence, start, end))
                }
            }.take(6)
            return AnalysisResult(
                filename = json.optString("filename", "Audio track"),
                audio = AudioMetadata(duration, sampleRate, channels),
                tempoBpm = tempo,
                beatCandidateCount = beats,
                estimatedKey = key,
                estimatedKeyConfidence = keyConfidence,
                spectralCentroidMeanHz = centroid,
                rmsDbfs = rms,
                energyTimeline = energyTimeline,
                tempoConfidence = tempoConfidence,
                tempoCandidates = tempoCandidates,
                beatTimesSeconds = beatTimes,
                soundProfileTimeline = soundProfileTimeline,
                harmonicFingerprintTimeline = harmonicFingerprintTimeline,
                listeningInsights = listeningInsights,
                structureBoundaries = structureBoundaries,
                repeatedPassages = repeatedPassages,
            )
        }
    }
}

enum class AnalysisJobStatus {
    QUEUED,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED,
    UNKNOWN;

    val isTerminal: Boolean
        get() = this in setOf(COMPLETED, FAILED, CANCELLED)

    companion object {
        fun fromApi(value: String): AnalysisJobStatus = when (value.lowercase()) {
            "queued" -> QUEUED
            "running" -> RUNNING
            "completed" -> COMPLETED
            "failed" -> FAILED
            "cancelled" -> CANCELLED
            else -> UNKNOWN
        }
    }
}

data class AnalysisJob(
    val id: String,
    val filename: String,
    val status: AnalysisJobStatus,
    val stage: String,
    val result: AnalysisResult?,
    val error: String?,
    val createdAt: String,
    val updatedAt: String,
    val sourceUri: String? = null,
) {
    companion object {
        fun fromJson(json: JSONObject): AnalysisJob {
            val id = json.optString("id")
            require(id.isNotBlank() && id != "null") { "The server returned an invalid analysis ID." }
            val resultJson = json.optJSONObject("result")
            return AnalysisJob(
                id = id,
                filename = json.optString("filename", "Audio track"),
                status = AnalysisJobStatus.fromApi(json.optString("status")),
                stage = json.optString("stage"),
                result = resultJson?.let(AnalysisResult::fromJson),
                error = json.optString("error").takeIf { it.isNotBlank() && it != "null" },
                createdAt = json.optString("created_at"),
                updatedAt = json.optString("updated_at"),
                sourceUri = json.optString("source_uri").takeIf { it.isNotBlank() && it != "null" },
            )
        }

        fun listFromJson(json: JSONObject): List<AnalysisJob> {
            val items = requireNotNull(json.optJSONArray("items")) {
                "The server returned an invalid analysis history."
            }
            return buildList(items.length()) {
                for (index in 0 until items.length()) {
                    val item = items.optJSONObject(index) ?: continue
                    add(fromJson(item))
                }
            }
        }
    }
}

class AnalysisApiException(
    val statusCode: Int,
    message: String,
) : java.io.IOException(message)
