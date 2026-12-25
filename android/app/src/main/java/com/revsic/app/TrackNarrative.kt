package com.revsic.app

import com.revsic.app.data.EnergyWindow
import com.revsic.app.data.SoundProfileWindow
import kotlin.math.abs

internal data class TrackMoment(
    val title: String,
    val startSeconds: Double,
    val endSeconds: Double,
    val explanation: String,
    val strength: Double,
)

internal data class TrackNarrative(
    val overview: String,
    val moments: List<TrackMoment>,
)

private enum class EnergyDirection { QUIETER, FULLER }

private data class EnergyRun(
    val direction: EnergyDirection,
    val windows: MutableList<EnergyWindow>,
)

private data class ProfileRun(
    val title: String,
    val explanation: String,
    val windows: MutableList<SoundProfileWindow>,
    val strength: Double,
)

internal fun buildTrackNarrative(
    energyWindows: List<EnergyWindow>,
    soundWindows: List<SoundProfileWindow>,
    durationSeconds: Double,
): TrackNarrative {
    val energy = energyWindows
        .filter { it.startSeconds.isFinite() && it.endSeconds.isFinite() &&
            it.relativeDb.isFinite() && it.endSeconds > it.startSeconds }
        .sortedBy { it.startSeconds }
    val sound = soundWindows
        .filter { it.startSeconds.isFinite() && it.endSeconds.isFinite() &&
            it.endSeconds > it.startSeconds }
        .sortedBy { it.startSeconds }

    if (energy.isEmpty() && sound.isEmpty()) {
        return TrackNarrative(
            overview = "There isn't enough timeline data to describe this track's overall shape yet.",
            moments = emptyList(),
        )
    }

    val energyBaseline = median(energy.map { it.relativeDb })
    val steadyShare = if (energyBaseline != null) {
        energy.count { abs(it.relativeDb - energyBaseline) <= 1.5 }.toDouble() / energy.size
    } else {
        0.0
    }
    val finalWindows = energy.filter {
        durationSeconds > 0.0 && it.endSeconds >= durationSeconds * 0.82
    }
    val finalAverage = finalWindows.takeIf { it.isNotEmpty() }?.map { it.relativeDb }?.average()
    val finalPullback = energyBaseline != null && finalAverage != null &&
        finalAverage <= energyBaseline - 3.5

    val overviewParts = mutableListOf<String>()
    if (energy.isNotEmpty()) {
        overviewParts += when {
            finalPullback -> "The track holds its level for much of the runtime, then clearly pulls back near the end."
            steadyShare >= 0.65 -> "The overall level stays fairly consistent for most of the track."
            else -> "The overall level moves between fuller and quieter passages."
        }
    }

    if (sound.isNotEmpty()) {
        val bass = median(sound.map { it.bassShare })
        val body = median(sound.map { it.bodyShare })
        val presence = median(sound.map { it.presenceShare })
        val air = median(sound.map { it.airShare })
        overviewParts += when {
            bass != null && bass >= 0.55 -> "Its overall mix balance is weighted toward the low-frequency range."
            presence != null && air != null && presence + air >= 0.35 ->
                "There is a strong amount of upper-frequency detail in the overall balance."
            body != null && body >= 0.45 ->
                "The midrange body is a prominent part of its overall sound."
            else -> "Its frequency balance is relatively spread across the low, middle and upper ranges."
        }
    }

    val moments = mutableListOf<TrackMoment>()
    if (energyBaseline != null) {
        moments += buildEnergyMoments(energy, energyBaseline)
    }
    moments += buildProfileMoments(sound)
    val selectedMoments = moments
        .sortedByDescending { it.strength }
        .take(4)
        .sortedBy { it.startSeconds }

    return TrackNarrative(
        overview = overviewParts.joinToString(" "),
        moments = selectedMoments,
    )
}

private fun buildEnergyMoments(
    windows: List<EnergyWindow>,
    baseline: Double,
): List<TrackMoment> {
    val runs = mutableListOf<EnergyRun>()
    windows.forEach { window ->
        val deviation = window.relativeDb - baseline
        val direction = when {
            deviation <= -3.0 -> EnergyDirection.QUIETER
            deviation >= 2.0 -> EnergyDirection.FULLER
            else -> null
        }
        if (direction == null) return@forEach
        val previous = runs.lastOrNull()
        if (previous != null && previous.direction == direction &&
            window.startSeconds <= previous.windows.last().endSeconds + 1.5
        ) {
            previous.windows += window
        } else {
            runs += EnergyRun(direction, mutableListOf(window))
        }
    }

    return runs.filter { it.windows.size >= 2 }.map { run ->
        val average = run.windows.map { it.relativeDb }.average()
        val quieter = run.direction == EnergyDirection.QUIETER
        TrackMoment(
            title = if (quieter) "A quieter stretch" else "A fuller stretch",
            startSeconds = run.windows.first().startSeconds,
            endSeconds = run.windows.last().endSeconds,
            explanation = if (quieter) {
                "The overall level sits noticeably below this track's usual level here. Listen for the arrangement becoming more restrained or spacious."
            } else {
                "The overall level is noticeably fuller than elsewhere in the track. Listen for layers or intensity becoming more prominent."
            },
            strength = abs(average - baseline),
        )
    }
}

private fun buildProfileMoments(windows: List<SoundProfileWindow>): List<TrackMoment> {
    if (windows.size < 3) return emptyList()
    val bassMedian = median(windows.map { it.bassShare }) ?: return emptyList()
    val bodyMedian = median(windows.map { it.bodyShare }) ?: return emptyList()
    val presenceMedian = median(windows.map { it.presenceShare }) ?: return emptyList()
    val airMedian = median(windows.map { it.airShare }) ?: return emptyList()
    val activityMedian = median(windows.map { it.rhythmicActivity }) ?: return emptyList()

    data class Signal(
        val title: String,
        val explanation: String,
        val deviation: (SoundProfileWindow) -> Double,
        val threshold: Double,
    )

    val signals = listOf(
        Signal(
            "More low-end weight",
            "The low-frequency share is stronger than this track's usual balance. That can come from bass, kick or other low sounds.",
            { it.bassShare - bassMedian },
            0.07,
        ),
        Signal(
            "More midrange body",
            "The middle-frequency range is more prominent than usual, giving this passage a fuller midrange balance.",
            { it.bodyShare - bodyMedian },
            0.06,
        ),
        Signal(
            "Brighter upper detail",
            "There is more upper-frequency content than usual. Listen for brighter percussion, cymbal-like sounds or effects.",
            { it.presenceShare + it.airShare - presenceMedian - airMedian },
            0.05,
        ),
        Signal(
            "More transient activity",
            "Short-term level changes are more active here. This can suggest sharper or denser attacks, but it is not a drum transcription.",
            { it.rhythmicActivity - activityMedian },
            0.02,
        ),
    )

    val moments = mutableListOf<TrackMoment>()
    signals.forEach { signal ->
        var run = mutableListOf<SoundProfileWindow>()
        var deviations = mutableListOf<Double>()
        fun flush() {
            if (run.size >= 2) {
                moments += TrackMoment(
                    title = signal.title,
                    startSeconds = run.first().startSeconds,
                    endSeconds = run.last().endSeconds,
                    explanation = signal.explanation,
                    strength = deviations.average(),
                )
            }
            run = mutableListOf()
            deviations = mutableListOf()
        }
        windows.forEach { window ->
            val deviation = signal.deviation(window)
            if (deviation >= signal.threshold) {
                if (run.isNotEmpty() && window.startSeconds > run.last().endSeconds + 1.5) flush()
                run += window
                deviations += deviation
            } else {
                flush()
            }
        }
        flush()
    }
    return moments
}

private fun median(values: List<Double>): Double? {
    if (values.isEmpty()) return null
    val sorted = values.filter { it.isFinite() }.sorted()
    if (sorted.isEmpty()) return null
    val middle = sorted.size / 2
    return if (sorted.size % 2 == 0) {
        (sorted[middle - 1] + sorted[middle]) / 2.0
    } else {
        sorted[middle]
    }
}
