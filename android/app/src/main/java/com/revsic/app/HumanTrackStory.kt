package com.revsic.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.revsic.app.data.AnalysisResult
import com.revsic.app.data.EnergyWindow
import com.revsic.app.data.HarmonicFingerprintWindow
import com.revsic.app.data.SoundProfileWindow
import kotlin.math.abs

@Composable
internal fun HumanTrackStory(result: AnalysisResult) {
    val narrative = buildTrackNarrative(
        result.energyTimeline,
        result.soundProfileTimeline,
        result.audio.durationSeconds,
    )

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TempoStory(result)
        KeyStory(result)
        SoundCharacterStory(result.soundProfileTimeline)
        SimilarPassageStory(result.harmonicFingerprintTimeline, result.soundProfileTimeline, result.energyTimeline)

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("The track at a glance", style = MaterialTheme.typography.titleLarge)
            StoryCard(title = "Overall character", body = narrative.overview)
            if (narrative.moments.isNotEmpty()) {
                Text("Moments worth hearing", style = MaterialTheme.typography.titleMedium)
                narrative.moments.forEach { moment ->
                    StoryCard(
                        title = moment.title,
                        body = "${formatTrackTime(moment.startSeconds)}–${formatTrackTime(moment.endSeconds)} · ${moment.explanation}",
                    )
                }
            } else {
                StoryCard(
                    title = "No standout moment detected",
                    body = "The measured changes do not form a strong enough sustained pattern to call out confidently.",
                )
            }
        }
    }
}



@Composable
private fun SimilarPassageStory(
    harmonic: List<HarmonicFingerprintWindow>,
    sound: List<SoundProfileWindow>,
    energy: List<EnergyWindow>,
) {
    val matches = findSimilarPassages(harmonic, sound, energy)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Passages that feel similar", style = MaterialTheme.typography.titleLarge)
        Text(
            "RevSic compares three consecutive five-second windows at a time. It looks for a similar progression in harmonic balance, broad sound texture and short-term activity. This is a similarity clue—not proof of a repeated melody, loop or song section.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        when {
            harmonic.size < 3 || sound.isEmpty() -> StoryCard(
                title = "Passage comparison unavailable",
                body = "Reanalyse the track with the current version to calculate the signals needed for passage comparison.",
            )
            matches.isEmpty() -> StoryCard(
                title = "No convincing return found",
                body = "No pair of three consecutive passages matched strongly across the measured signals. That does not mean the song has no repeating sections.",
            )
            else -> matches.forEach { match ->
                StoryCard(
                    title = "A similar musical feel returns",
                    body = "${formatTrackTime(match.firstStartSeconds)}–${formatTrackTime(match.firstEndSeconds)} and ${formatTrackTime(match.secondStartSeconds)}–${formatTrackTime(match.secondEndSeconds)}. The pitch balance, broad frequency mix and short-term activity are alike; listen for whether the arrangement or melody also returns.",
                )
            }
        }
    }
}

private data class SoundMoment(
    val title: String,
    val detail: String,
    val startSeconds: Double,
    val endSeconds: Double,
    val strength: Double,
)

@Composable
private fun SoundCharacterStory(windows: List<SoundProfileWindow>) {
    val moments = buildSoundMoments(windows)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("What changes in the sound", style = MaterialTheme.typography.titleLarge)
        Text(
            "RevSic compares each passage with this track's own overall sound. These are clues about the mix, not isolated instruments.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (windows.isEmpty()) {
            StoryCard(
                title = "Sound profile unavailable",
                body = "This analysis result does not contain the detailed sound profile yet. Reanalyse the track with the current on-device analysis.",
            )
        } else if (moments.isEmpty()) {
            StoryCard(
                title = "No standout texture shift",
                body = "The sampled passages don't show a strong enough change in bass weight, brightness or short-term activity to call out confidently.",
            )
        } else {
            moments.forEach { moment ->
                StoryCard(
                    title = moment.title,
                    body = "${formatTrackTime(moment.startSeconds)}–${formatTrackTime(moment.endSeconds)} · ${moment.detail}",
                )
            }
        }
    }
}

private fun buildSoundMoments(windows: List<SoundProfileWindow>): List<SoundMoment> {
    if (windows.size < 3) return emptyList()
    fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        return sorted[sorted.size / 2]
    }
    val bassMedian = median(windows.map { it.bassShare })
    val airMedian = median(windows.map { it.airShare })
    val presenceMedian = median(windows.map { it.presenceShare })
    val rhythmMedian = median(windows.map { it.rhythmicActivity })
    val candidates = mutableListOf<SoundMoment>()
    windows.forEach { window ->
        if (window.bassShare - bassMedian >= 0.07) {
            candidates += SoundMoment(
                "More low-end weight",
                "The low-frequency share is noticeably stronger than elsewhere in this track. That can come from bass, kick or other low sounds.",
                window.startSeconds, window.endSeconds, window.bassShare - bassMedian,
            )
        }
        if (window.airShare - airMedian >= 0.025) {
            candidates += SoundMoment(
                "Brighter, airier texture",
                "There is more high-frequency content than the track's usual level. Listen for brighter percussion, cymbals or effects.",
                window.startSeconds, window.endSeconds, window.airShare - airMedian,
            )
        }
        if (window.presenceShare - presenceMedian >= 0.06) {
            candidates += SoundMoment(
                "More upper-mid detail",
                "This passage carries more upper-mid energy than the track's typical passage. Several sources can contribute to this range.",
                window.startSeconds, window.endSeconds, window.presenceShare - presenceMedian,
            )
        }
        if (window.rhythmicActivity >= maxOf(0.025, rhythmMedian * 1.6) &&
            window.rhythmicActivity - rhythmMedian >= 0.012
        ) {
            candidates += SoundMoment(
                "More transient activity",
                "Short-term level changes are more active here. That can come from sharper attacks or denser sounds, but it is not a drum transcription.",
                window.startSeconds, window.endSeconds, window.rhythmicActivity - rhythmMedian,
            )
        }
    }
    return candidates
        .sortedByDescending { it.strength }
        .distinctBy { it.title }
        .take(3)
}

@Composable
private fun TempoStory(result: AnalysisResult) {
    val confidence = result.tempoConfidence
    val candidates = result.tempoCandidates.sortedByDescending { it.score }.take(3)
    val uncertain = confidence == null || confidence < 0.25

    StoryCard(
        title = if (uncertain) "The pulse is not clear yet" else "The pulse",
        body = buildString {
            if (uncertain) {
                append("RevSic's current best reading is ")
                append(result.tempoBpm?.let { "${it.toInt()} BPM" } ?: "inconclusive")
                append(", but the evidence is weak. Treat this as a clue, not the track's confirmed tempo.")
            } else {
                append("The strongest tempo reading is about ${result.tempoBpm?.let { it.toInt() } ?: "unknown"} BPM. It is still an estimate from the finished mix.")
            }
            if (candidates.isNotEmpty()) {
                append("\nOther plausible readings: ")
                append(candidates.joinToString(" · ") { "${it.bpm.toInt()} BPM" })
                append(".")
            }
        },
    )
}

@Composable
private fun KeyStory(result: AnalysisResult) {
    val confidence = result.estimatedKeyConfidence ?: 0.0
    val key = result.estimatedKey
    val body = if (key.isNullOrBlank() || confidence < 0.12) {
        "The harmony isn't clear enough for RevSic to name a reliable key. That's better than showing a confident-looking guess."
    } else {
        "A possible centre is $key, but this is only a tentative estimate from the mixed audio."
    }
    StoryCard(title = "Musical key", body = body)
}

@Composable
private fun StoryCard(title: String, body: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun ExtremeCard(title: String, time: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(time, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private fun formatTrackTime(seconds: Double): String {
    val total = seconds.toInt().coerceAtLeast(0)
    return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
}
