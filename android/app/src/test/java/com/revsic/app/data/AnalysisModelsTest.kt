package com.revsic.app.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class AnalysisModelsTest {
    @Test
    fun parsesValidAnalysisAndPreservesUnavailableEstimates() {
        val json = JSONObject(
            """
            {
              "filename": "track.flac",
              "audio": {"duration_seconds": 180.0, "sample_rate_hz": 44100, "channels": 2},
              "tempo_bpm": 128.0,
              "beat_times_seconds": [0.5, 0.96875],
              "key_estimate": {"label": "F minor", "confidence": 0.72},
              "spectral": {"centroid_mean_hz": 2400.0},
              "loudness": {"rms_dbfs": -12.5}
            }
            """.trimIndent(),
        )

        val result = AnalysisResult.fromJson(json)

        assertEquals("track.flac", result.filename)
        assertEquals(180.0, result.audio.durationSeconds, 0.0)
        assertEquals(44100, result.audio.sampleRateHz)
        assertEquals(2, result.audio.channels)
        assertEquals(128.0, result.tempoBpm!!, 0.0)
        assertEquals(2, result.beatCandidateCount)
        assertEquals("F minor", result.estimatedKey)
        assertEquals(0.72, result.estimatedKeyConfidence!!, 0.0)
        assertEquals(2400.0, result.spectralCentroidMeanHz!!, 0.0)
        assertEquals(-12.5, result.rmsDbfs!!, 0.0)
    }

    @Test
    fun treatsMissingTempoAndKeyAsInconclusive() {
        val json = JSONObject(
            """{"filename":"ambient.wav","audio":{"duration_seconds":30.0,"sample_rate_hz":48000,"channels":2}}""",
        )

        val result = AnalysisResult.fromJson(json)

        assertNull(result.tempoBpm)
        assertNull(result.estimatedKey)
        assertNull(result.estimatedKeyConfidence)
        assertEquals(0, result.beatCandidateCount)
    }

    @Test
    fun treatsAnInconclusiveKeyEstimateAsUnavailable() {
        val json = JSONObject(
            """{"audio":{"duration_seconds":30.0,"sample_rate_hz":48000,"channels":2},"key_estimate":{"label":"Inconclusive","confidence":0.0}}""",
        )

        val result = AnalysisResult.fromJson(json)

        assertNull(result.estimatedKey)
        assertEquals(0.0, result.estimatedKeyConfidence!!, 0.0)
    }

    @Test
    fun rejectsIncompleteOrInvalidAudioMetadata() {
        val missingAudio = JSONObject("""{"filename":"broken.wav"}""")
        val invalidAudio = JSONObject(
            """{"audio":{"duration_seconds":0,"sample_rate_hz":0,"channels":0}}""",
        )

        assertThrows(IllegalArgumentException::class.java) {
            AnalysisResult.fromJson(missingAudio)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AnalysisResult.fromJson(invalidAudio)
        }
    }
}
