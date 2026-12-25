package com.revsic.app

import com.revsic.app.data.EnergyWindow
import com.revsic.app.data.HarmonicFingerprintWindow
import com.revsic.app.data.SoundProfileWindow
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

private const val SEQUENCE_LENGTH = 3
private const val MIN_PASSAGE_GAP_SECONDS = 20.0
private const val CONTIGUITY_TOLERANCE_SECONDS = 1.0
private const val MIN_WINDOW_DURATION_SECONDS = 4.5
private const val MIN_WINDOW_SIMILARITY = 0.84
private const val MIN_SEQUENCE_SIMILARITY = 0.90

internal data class PassageMatch(
    val firstStartSeconds: Double,
    val firstEndSeconds: Double,
    val secondStartSeconds: Double,
    val secondEndSeconds: Double,
    val similarity: Double,
)

private data class SignalScore(val value: Double, val weight: Double)

internal fun findSimilarPassages(
    harmonic: List<HarmonicFingerprintWindow>,
    sound: List<SoundProfileWindow>,
    energy: List<EnergyWindow>,
): List<PassageMatch> {
    val ordered = harmonic
        .filter { it.endSeconds - it.startSeconds >= MIN_WINDOW_DURATION_SECONDS }
        .sortedBy { it.startSeconds }
    val sequences = contiguousSequences(ordered)
    if (sequences.size < 2 || sound.isEmpty()) return emptyList()

    val candidates = mutableListOf<PassageMatch>()
    for (leftIndex in sequences.indices) {
        for (rightIndex in leftIndex + 1 until sequences.size) {
            val left = sequences[leftIndex]
            val right = sequences[rightIndex]
            if (right.first().startSeconds - left.last().endSeconds < MIN_PASSAGE_GAP_SECONDS) continue

            val windowScores = left.indices.map { offset ->
                scoreWindowPair(left[offset], right[offset], sound, energy) ?: return@map null
            }
            if (windowScores.any { it == null }) continue
            val scores = windowScores.filterNotNull()
            if (scores.any { it < MIN_WINDOW_SIMILARITY }) continue

            val combined = scores.average()
            if (combined >= MIN_SEQUENCE_SIMILARITY) {
                candidates += PassageMatch(
                    firstStartSeconds = left.first().startSeconds,
                    firstEndSeconds = left.last().endSeconds,
                    secondStartSeconds = right.first().startSeconds,
                    secondEndSeconds = right.last().endSeconds,
                    similarity = combined,
                )
            }
        }
    }

    return candidates.sortedByDescending { it.similarity }
        .fold(mutableListOf<PassageMatch>()) { selected, candidate ->
            val overlaps = selected.any {
                abs(it.firstStartSeconds - candidate.firstStartSeconds) < 15.0 ||
                    abs(it.secondStartSeconds - candidate.secondStartSeconds) < 15.0 ||
                    abs(it.firstStartSeconds - candidate.secondStartSeconds) < 15.0 ||
                    abs(it.secondStartSeconds - candidate.firstStartSeconds) < 15.0
            }
            if (!overlaps && selected.size < 2) selected += candidate
            selected
        }
}

private fun contiguousSequences(
    windows: List<HarmonicFingerprintWindow>,
): List<List<HarmonicFingerprintWindow>> {
    if (windows.size < SEQUENCE_LENGTH) return emptyList()
    return windows.indices.mapNotNull { start ->
        val sequence = windows.drop(start).take(SEQUENCE_LENGTH)
        if (sequence.size != SEQUENCE_LENGTH) return@mapNotNull null
        val contiguous = sequence.zipWithNext().all { (previous, next) ->
            abs(next.startSeconds - previous.endSeconds) <= CONTIGUITY_TOLERANCE_SECONDS
        }
        sequence.takeIf { contiguous }
    }
}

private fun scoreWindowPair(
    left: HarmonicFingerprintWindow,
    right: HarmonicFingerprintWindow,
    sound: List<SoundProfileWindow>,
    energy: List<EnergyWindow>,
): Double? {
    val harmonicScore = cosineSimilarity(left.chroma, right.chroma)
    if (harmonicScore < 0.88) return null

    val leftSound = closestSoundWindow(sound, left) ?: return null
    val rightSound = closestSoundWindow(sound, right) ?: return null
    val scores = mutableListOf(
        SignalScore(harmonicScore, 0.45),
        SignalScore(
            cosineSimilarity(
                listOf(leftSound.bassShare, leftSound.bodyShare, leftSound.presenceShare, leftSound.airShare),
                listOf(rightSound.bassShare, rightSound.bodyShare, rightSound.presenceShare, rightSound.airShare),
            ),
            0.30,
        ),
        SignalScore(1.0 - abs(leftSound.rhythmicActivity - rightSound.rhythmicActivity), 0.15),
    )

    val leftEnergy = closestEnergyWindow(energy, left)
    val rightEnergy = closestEnergyWindow(energy, right)
    if (leftEnergy != null && rightEnergy != null) {
        scores += SignalScore(exp(-abs(leftEnergy.relativeDb - rightEnergy.relativeDb) / 8.0), 0.10)
    }

    val totalWeight = scores.sumOf { it.weight }
    return scores.sumOf { it.value * it.weight } / totalWeight
}

private fun closestSoundWindow(
    windows: List<SoundProfileWindow>,
    target: HarmonicFingerprintWindow,
): SoundProfileWindow? = windows.minByOrNull {
    abs(windowMidpoint(it.startSeconds, it.endSeconds) - windowMidpoint(target.startSeconds, target.endSeconds))
}?.takeIf {
    abs(windowMidpoint(it.startSeconds, it.endSeconds) - windowMidpoint(target.startSeconds, target.endSeconds)) <= 2.5
}

private fun closestEnergyWindow(
    windows: List<EnergyWindow>,
    target: HarmonicFingerprintWindow,
): EnergyWindow? = windows.minByOrNull {
    abs(windowMidpoint(it.startSeconds, it.endSeconds) - windowMidpoint(target.startSeconds, target.endSeconds))
}?.takeIf {
    abs(windowMidpoint(it.startSeconds, it.endSeconds) - windowMidpoint(target.startSeconds, target.endSeconds)) <= 2.5
}

private fun windowMidpoint(start: Double, end: Double): Double = (start + end) / 2.0

private fun cosineSimilarity(left: List<Double>, right: List<Double>): Double {
    if (left.isEmpty() || left.size != right.size) return 0.0
    val dot = left.zip(right).sumOf { (a, b) -> a * b }
    val leftNorm = sqrt(left.sumOf { it * it })
    val rightNorm = sqrt(right.sumOf { it * it })
    return if (leftNorm > 1e-9 && rightNorm > 1e-9) {
        (dot / (leftNorm * rightNorm)).coerceIn(0.0, 1.0)
    } else {
        0.0
    }
}
