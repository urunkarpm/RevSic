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

private data class EnergyChapter(
    val title: String,
    val startSeconds: Double,
    val endSeconds: Double,
    val description: String,
)

private data class EnergyShift(
    val timeSeconds: Double,
    val rising: Boolean,
    val amountDb: Double,
)

@Composable
internal fun HumanTrackStory(result: AnalysisResult) {
    val chapters = buildEnergyChapters(result.energyTimeline, result.audio.durationSeconds)
    val shift = findLargestEnergyShift(result.energyTimeline)
    val loudest = findSustainedExtreme(result.energyTimeline, loudest = true)
    val quietest = findSustainedExtreme(result.energyTimeline, loudest = false)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TempoStory(result)
        KeyStory(result)
        SoundCharacterStory(result.soundProfileTimeline)
        SimilarPassageStory(result.harmonicFingerprintTimeline)

        if (chapters.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("How the track moves", style = MaterialTheme.typography.titleLarge)
                Text(
                    "A simple listening map based on how the overall level changes—not guessed song sections.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                chapters.forEach { chapter ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(chapter.title, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${formatTrackTime(chapter.startSeconds)}–${formatTrackTime(chapter.endSeconds)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(chapter.description, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        } else {
            StoryCard(
                title = "Track movement",
                body = "There isn't enough energy data to describe how the track changes over time.",
            )
        }

        if (shift != null) {
            StoryCard(
                title = if (shift.rising) "A noticeable lift" else "A noticeable pull-back",
                body = "Around ${formatTrackTime(shift.timeSeconds)}, the overall level ${if (shift.rising) "rises" else "falls"} noticeably compared with the passage just before it. This is a useful moment to listen for an arrangement change.",
            )
        }

        if (loudest != null && quietest != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ExtremeCard(
                    title = "Fullest passage",
                    time = "${formatTrackTime(loudest.first)}–${formatTrackTime(loudest.second)}",
                    modifier = Modifier.weight(1f),
                )
                ExtremeCard(
                    title = "Most pulled-back",
                    time = "${formatTrackTime(quietest.first)}–${formatTrackTime(quietest.second)}",
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}



private data class SimilarPassage(
    val first: HarmonicFingerprintWindow,
    val second: HarmonicFingerprintWindow,
    val similarity: Double,
)

@Composable
private fun SimilarPassageStory(windows: List<HarmonicFingerprintWindow>) {
    val matches = findSimilarPassages(windows)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Passages with a similar harmonic colour", style = MaterialTheme.typography.titleLarge)
        Text(
            "These moments have a similar balance of pitch classes. They may share harmonic material, but this alone cannot confirm a repeated melody, loop or song section.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        when {
            windows.isEmpty() -> StoryCard(
                title = "Passage comparison unavailable",
                body = "Reanalyse the track with the current version to calculate time-local harmonic fingerprints.",
            )
            matches.isEmpty() -> StoryCard(
                title = "No clear harmonic return found",
                body = "The sampled passages do not contain a strong enough, clearly separated match to call out.",
            )
            else -> matches.forEach { match ->
                StoryCard(
                    title = "A similar harmonic colour returns",
                    body = "${formatTrackTime(match.first.startSeconds)}–${formatTrackTime(match.first.endSeconds)} and ${formatTrackTime(match.second.startSeconds)}–${formatTrackTime(match.second.endSeconds)}. Their pitch-class profiles are closely related; listen for whether the arrangement also returns.",
                )
            }
        }
    }
}

private fun findSimilarPassages(windows: List<HarmonicFingerprintWindow>): List<SimilarPassage> {
    if (windows.size < 6) return emptyList()
    val candidates = mutableListOf<SimilarPassage>()
    for (leftIndex in windows.indices) {
        for (rightIndex in leftIndex + 1 until windows.size) {
            val left = windows[leftIndex]
            val right = windows[rightIndex]
            if (right.startSeconds - left.endSeconds < 20.0) continue
            val dot = left.chroma.zip(right.chroma).sumOf { pair -> pair.first * pair.second }
            val leftNorm = kotlin.math.sqrt(left.chroma.sumOf { it * it })
            val rightNorm = kotlin.math.sqrt(right.chroma.sumOf { it * it })
            val similarity = if (leftNorm > 1e-9 && rightNorm > 1e-9) {
                dot / (leftNorm * rightNorm)
            } else 0.0
            if (similarity >= 0.94) candidates += SimilarPassage(left, right, similarity)
        }
    }
    return candidates
        .sortedByDescending { it.similarity }
        .fold(mutableListOf<SimilarPassage>()) { selected, candidate ->
            val overlaps = selected.any {
                kotlin.math.abs(it.first.startSeconds - candidate.first.startSeconds) < 10.0 ||
                    kotlin.math.abs(it.second.startSeconds - candidate.second.startSeconds) < 10.0
            }
            if (!overlaps && selected.size < 2) selected += candidate
            selected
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

private fun buildEnergyChapters(
    windows: List<EnergyWindow>,
    durationSeconds: Double,
): List<EnergyChapter> {
    if (windows.isEmpty() || durationSeconds <= 0.0) return emptyList()
    val boundaries = listOf(0.0, durationSeconds / 3.0, durationSeconds * 2.0 / 3.0, durationSeconds)
    val labels = listOf("Opening", "Middle", "Final stretch")

    return (0 until 3).mapNotNull { index ->
        val start = boundaries[index]
        val end = boundaries[index + 1]
        val values = windows.filter {
            val midpoint = (it.startSeconds + it.endSeconds) / 2.0
            midpoint >= start && (midpoint < end || index == 2 && midpoint <= end)
        }
        if (values.isEmpty()) return@mapNotNull null
        val average = values.map { it.relativeDb }.average()
        EnergyChapter(
            title = labels[index],
            startSeconds = start,
            endSeconds = end,
            description = describeEnergy(average),
        )
    }
}

private fun describeEnergy(relativeDb: Double): String = when {
    relativeDb >= -1.5 -> "This stretch stays close to the track's strongest overall level."
    relativeDb >= -3.5 -> "The track keeps a fairly full, steady level here."
    relativeDb >= -6.0 -> "The overall level pulls back compared with the loudest parts."
    else -> "This is a noticeably quieter stretch of the track."
}

private fun findLargestEnergyShift(windows: List<EnergyWindow>): EnergyShift? {
    if (windows.size < 6) return null
    val smoothed = windows.indices.mapNotNull { index ->
        if (index < 2 || index + 2 >= windows.size) return@mapNotNull null
        windows.subList(index - 2, index + 3).map { it.relativeDb }.average()
            .let { index to it }
    }
    var best: EnergyShift? = null
    for (index in 1 until smoothed.size) {
        val before = smoothed[index - 1]
        val after = smoothed[index]
        val change = after.second - before.second
        if (abs(change) >= (best?.amountDb ?: 1.5)) {
            best = EnergyShift(
                timeSeconds = windows[after.first].startSeconds,
                rising = change > 0,
                amountDb = abs(change),
            )
        }
    }
    return best
}

private fun findSustainedExtreme(
    windows: List<EnergyWindow>,
    loudest: Boolean,
): Pair<Double, Double>? {
    if (windows.size < 3) return null
    val candidates = windows.indices
        .filter { it + 2 < windows.size }
        .map { index ->
            val group = windows.subList(index, index + 3)
            Triple(
                group.map { it.relativeDb }.average(),
                group.first().startSeconds,
                group.last().endSeconds,
            )
        }
    val strongest = candidates.maxOfOrNull { it.first } ?: return null
    val weakest = candidates.minOfOrNull { it.first } ?: return null
    if (strongest - weakest < 1.5) return null
    val selected = if (loudest) candidates.maxByOrNull { it.first }
        else candidates.minByOrNull { it.first }
    return selected?.let { it.second to it.third }
}

private fun formatTrackTime(seconds: Double): String {
    val total = seconds.toInt().coerceAtLeast(0)
    return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
}
