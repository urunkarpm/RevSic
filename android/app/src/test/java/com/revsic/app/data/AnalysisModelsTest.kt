package com.revsic.app.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class AnalysisModelsTest {
    @Test
    fun parsesCompletedAnalysisJobAndFeatures() {
        val job = AnalysisJob.fromJson(
            JSONObject(
                """
                {
                  "id": "job-123",
                  "filename": "club-track.flac",
                  "status": "completed",
                  "stage": "completed",
                  "result": {
                    "filename": "club-track.flac",
                    "audio": {
                      "duration_seconds": 42.0,
                      "sample_rate_hz": 44100,
                      "channels": 2
                    },
                    "tempo_bpm": 128.0,
                    "tempo_confidence": 0.91,
                    "tempo_candidates": [{"bpm": 128.0, "score": 0.91}, {"bpm": 64.0, "score": 0.88}],
                    "beat_times_seconds": [0.5, 1.0, 1.5],
                    "key_estimate": {"label": "F minor", "confidence": 0.72},
                    "spectral": {"centroid_mean_hz": 2200.0},
                    "loudness": {"rms_dbfs": -12.0},
                    "harmonic_fingerprint_timeline": [
                      {"start_seconds": 0.0, "end_seconds": 5.0, "chroma": [1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0]}
                    ],
                    "sound_profile_timeline": [
                      {"start_seconds": 0.0, "end_seconds": 5.0, "bass_share": 0.4, "body_share": 0.3, "presence_share": 0.2, "air_share": 0.1, "rhythmic_activity": 0.08}
                    ],
                    "energy_timeline": [
                      {"start_seconds": 0.0, "end_seconds": 5.0, "level_dbfs": -8.0, "relative_db": 0.0},
                      {"start_seconds": 5.0, "end_seconds": 10.0, "level_dbfs": -14.0, "relative_db": -6.0}
                    ]
                  },
                  "error": null,
                  "created_at": "2026-12-25T00:00:00Z",
                  "updated_at": "2026-12-25T00:00:01Z"
                }
                """.trimIndent(),
            ),
        )

        assertEquals("job-123", job.id)
        assertEquals(AnalysisJobStatus.COMPLETED, job.status)
        assertEquals(128.0, job.result?.tempoBpm)
        assertEquals(0.91, job.result?.tempoConfidence)
        assertEquals(2, job.result?.tempoCandidates?.size)
        assertEquals("F minor", job.result?.estimatedKey)
        assertEquals(3, job.result?.beatCandidateCount)
        assertEquals(listOf(0.5, 1.0, 1.5), job.result?.beatTimesSeconds)
        assertEquals(2, job.result?.energyTimeline?.size)
        assertEquals(-6.0, job.result?.energyTimeline?.get(1)?.relativeDb)
        assertEquals(1, job.result?.soundProfileTimeline?.size)
        assertEquals(0.4, job.result?.soundProfileTimeline?.first()?.bassShare)
        assertEquals(1, job.result?.harmonicFingerprintTimeline?.size)
        assertEquals(12, job.result?.harmonicFingerprintTimeline?.first()?.chroma?.size)
        assertEquals(1.0, job.result?.harmonicFingerprintTimeline?.first()?.chroma?.first())
    }

    @Test
    fun inconclusiveKeyIsNotPresentedAsARealKey() {
        val result = AnalysisResult.fromJson(
            JSONObject(
                """
                {
                  "filename": "ambient.wav",
                  "audio": {
                    "duration_seconds": 12.0,
                    "sample_rate_hz": 48000,
                    "channels": 2
                  },
                  "tempo_bpm": null,
                  "beat_times_seconds": [],
                  "key_estimate": {"label": "Inconclusive", "confidence": 0.0}
                }
                """.trimIndent(),
            ),
        )

        assertNull(result.tempoBpm)
        assertNull(result.estimatedKey)
        assertEquals(emptyList<Double>(), result.beatTimesSeconds)
    }

    @Test
    fun exportedJsonRetainsBeatGridAndContainsNoAudioPayload() {
        val result = AnalysisResult.fromJson(
            JSONObject(
                """
                {
                  "filename": "reference.wav",
                  "audio": {"duration_seconds": 4.0, "sample_rate_hz": 44100, "channels": 2},
                  "tempo_bpm": 120.0,
                  "beat_times_seconds": [0.25, 0.75, 1.25],
                  "tempo_candidates": [{"bpm": 120.0, "score": 0.8}]
                }
                """.trimIndent(),
            ),
        )

        val exported = result.toEvaluationJson()
        assertEquals(120.0, exported.getDouble("tempo_bpm"), 0.0001)
        assertEquals(3, exported.getJSONArray("beat_times_seconds").length())
        assertEquals(0.75, exported.getJSONArray("beat_times_seconds").getDouble(1), 0.0001)
        assertEquals("revsic_on_device", exported.getString("analysis_source"))
        assertEquals(false, exported.has("audio_data"))
        assertEquals(0, exported.getJSONArray("harmonic_fingerprint_timeline").length())
    }

    @Test
    fun rejectsMissingRequiredAudioMetadata() {
        assertThrows(IllegalArgumentException::class.java) {
            AnalysisResult.fromJson(JSONObject("""{"filename":"broken.wav"}"""))
        }
    }
}
