package com.revsic.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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

@Composable
internal fun HumanTrackStory(result: AnalysisResult) {
    val narrative = buildTrackNarrative(
        result.energyTimeline,
        result.soundProfileTimeline,
        result.audio.durationSeconds,
    )

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
        TempoStory(result)
        KeyStory(result)
        SimilarPassageStory(result.harmonicFingerprintTimeline, result.soundProfileTimeline, result.energyTimeline)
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

@Composable
private fun TempoStory(result: AnalysisResult) {
    val confidence = result.tempoConfidence
    val candidates = result.tempoCandidates.sortedByDescending { it.score }.take(3)
    val uncertain = confidence == null || confidence < 0.25

    StoryCard(
        title = if (uncertain) "Pulse candidates to compare" else "The pulse", 
        body = buildString {
            if (uncertain) {
                append("RevSic's current best reading is ")
                append(result.tempoBpm?.let { "${it.toInt()} BPM" } ?: "no single reading stands out")
                append(". The groove may support more than one beat interpretation. Compare the candidates with the kick, snare and phrase accents by listening.")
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
        "Several pitch centres compete in this mix, so RevSic is holding back a single key label. Recheck a sustained chord or a passage with fewer overlapping sounds."
    } else {
        "A possible centre is $key, but this is only a tentative estimate from the mixed audio."
    }
    StoryCard(title = if (key.isNullOrBlank() || confidence < 0.12) "Harmonic centre to investigate" else "Musical key", body = body)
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

private fun formatTrackTime(seconds: Double): String {
    val total = seconds.toInt().coerceAtLeast(0)
    return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
}
