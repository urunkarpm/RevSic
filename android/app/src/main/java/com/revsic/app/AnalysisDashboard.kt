package com.revsic.app

import android.animation.ValueAnimator
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import com.revsic.app.data.AnalysisResult
import com.revsic.app.data.EnergyWindow
import com.revsic.app.data.ListeningInsight
import com.revsic.app.data.SoundProfileWindow
import kotlin.math.abs
import kotlin.math.roundToInt

private val dashboardTabs = listOf("Overview", "Energy", "Texture", "Patterns")

@Composable
internal fun IncrementalAnalysisDashboard(result: AnalysisResult) {
    var selectedTab by rememberSaveable(result.filename) { mutableIntStateOf(0) }
    val narrative = remember(result.energyTimeline, result.soundProfileTimeline, result.audio.durationSeconds) {
        buildTrackNarrative(result.energyTimeline, result.soundProfileTimeline, result.audio.durationSeconds)
    }
    val matches = remember(result.harmonicFingerprintTimeline, result.soundProfileTimeline, result.energyTimeline) {
        findSimilarPassages(result.harmonicFingerprintTimeline, result.soundProfileTimeline, result.energyTimeline)
    }
    val animationDuration = if (ValueAnimator.areAnimatorsEnabled()) 180 else 0

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("Your track, in layers", style = MaterialTheme.typography.titleLarge)
            Text(
                result.filename,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            dashboardTabs.forEachIndexed { index, label ->
                FilterChip(
                    selected = selectedTab == index,
                    onClick = { selectedTab = index },
                    label = { Text(label) },
                )
            }
        }

        Crossfade(
            targetState = selectedTab,
            animationSpec = tween(durationMillis = animationDuration),
            label = "analysis-section",
        ) { tab ->
            when (tab) {
                0 -> OverviewSection(result, narrative.overview, narrative.moments)
                1 -> EnergySection(result.energyTimeline, narrative.moments)
                2 -> TextureSection(result.soundProfileTimeline, narrative.moments)
                else -> PatternsSection(result, matches)
            }
        }

        Text(
            "These are clues from the finished mix, not isolated stems. RevSic does not claim to identify exact instruments or prove where a verse, chorus or drop begins.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun OverviewSection(
    result: AnalysisResult,
    overview: String,
    moments: List<TrackMoment>,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        DashboardCard {
            Text("The overall feel", style = MaterialTheme.typography.titleMedium)
            Text(overview, style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickFact("Length", formatDashboardTime(result.audio.durationSeconds), Modifier.weight(1f))
                QuickFact("Audio", "${result.audio.sampleRateHz / 1000} kHz", Modifier.weight(1f))
            }
        }
        ListeningInsightsCard(result.listeningInsights)
        SoundBalanceCard(result.soundProfileTimeline)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Start with these moments", style = MaterialTheme.typography.titleMedium)
            if (moments.isEmpty()) {
                DashboardCard {
                    Text("No strong change stands out yet.", style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                moments.take(2).forEach { moment -> MomentCard(moment) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SignalMiniCard(
                title = "Tempo",
                value = result.tempoBpm?.let { "${it.roundToInt()} BPM" } ?: "Unclear",
                note = if ((result.tempoConfidence ?: 0.0) < 0.25) "Low confidence" else "Estimate",
                modifier = Modifier.weight(1f),
            )
            SignalMiniCard(
                title = "Key",
                value = if ((result.estimatedKeyConfidence ?: 0.0) < 0.12) "Unclear" else result.estimatedKey ?: "Unclear",
                note = "Mix estimate",
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ListeningInsightsCard(insights: List<ListeningInsight>) {
    var showAllInsights by rememberSaveable(insights.size) { mutableStateOf(false) }
    val orderedInsights = remember(insights) { insights.sortedByDescending { it.confidence } }
    val visibleInsights = if (showAllInsights) orderedInsights else orderedInsights.take(2)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("What RevSic hears", style = MaterialTheme.typography.titleMedium)
            if (orderedInsights.isNotEmpty()) {
                Text(
                    "${orderedInsights.size} listening clues · strongest first",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (insights.isEmpty()) {
            DashboardCard {
                Text(
                    "There isn't enough clear signal evidence to make additional listening observations for this track.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        } else {
            visibleInsights.forEachIndexed { index, insight ->
                DashboardCard {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                insight.category.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val time = if (insight.startSeconds != null && insight.endSeconds != null) {
                                "${formatDashboardTime(insight.startSeconds)}–${formatDashboardTime(insight.endSeconds)}"
                            } else null
                            if (time != null) {
                                Text(
                                    time,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                )
                            }
                        }
                        Text(
                            insight.title,
                            style = if (index == 0) MaterialTheme.typography.titleMedium
                                else MaterialTheme.typography.titleSmall,
                        )
                        Text(insight.detail, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Evidence strength · " + when {
                                insight.confidence >= 0.78 -> "strong"
                                insight.confidence >= 0.62 -> "moderate"
                                else -> "tentative"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (orderedInsights.size > 2) {
                TextButton(onClick = { showAllInsights = !showAllInsights }) {
                    Text(if (showAllInsights) "Show fewer clues" else "Show all ${orderedInsights.size} clues")
                }
            }
        }
    }
}

@Composable
private fun EnergySection(
    windows: List<EnergyWindow>,
    moments: List<TrackMoment>,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("How the track moves", style = MaterialTheme.typography.titleMedium)
        EnergyTimelineCard(windows)
        val energyMoments = moments.filter {
            it.title == "A quieter stretch" || it.title == "A fuller stretch"
        }
        Text("Notable shifts", style = MaterialTheme.typography.titleMedium)
        if (energyMoments.isEmpty()) {
            DashboardCard {
                Text(
                    "The overall level stays within a fairly narrow range. There isn't a sustained rise or pull-back strong enough to call out.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        } else {
            energyMoments.forEach { MomentCard(it) }
        }
        Text(
            "The curve compares each passage with this track's own average. It is not a loudness rating across different songs.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TextureSection(
    windows: List<SoundProfileWindow>,
    moments: List<TrackMoment>,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("What makes up the sound", style = MaterialTheme.typography.titleMedium)
        SoundBalanceCard(windows)
        val textureMoments = moments.filterNot {
            it.title == "A quieter stretch" || it.title == "A fuller stretch"
        }
        Text("Where the balance changes", style = MaterialTheme.typography.titleMedium)
        if (textureMoments.isEmpty()) {
            DashboardCard {
                Text(
                    "The broad frequency balance stays fairly consistent. RevSic hasn't found a sustained texture change worth highlighting.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        } else {
            textureMoments.forEach { MomentCard(it) }
        }
        Text(
            "Bass, body and presence describe broad frequency regions. They do not identify individual instruments or separate the mix into stems.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PatternsSection(
    result: AnalysisResult,
    matches: List<PassageMatch>,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Patterns that return", style = MaterialTheme.typography.titleMedium)
        when {
            result.harmonicFingerprintTimeline.size < 3 || result.soundProfileTimeline.isEmpty() ->
                DashboardCard {
                    Text("Passage comparison is unavailable for this analysis. Reanalyse with the current version to calculate the required signals.")
                }
            matches.isEmpty() -> DashboardCard {
                Text("No convincing return found. That doesn't mean the song has no repeating sections; the measured signals simply didn't produce a strong match.")
            }
            else -> matches.forEach { match -> PassageMatchCard(match, result.audio.durationSeconds) }
        }
        Text("A similar measured texture is a listening clue, not proof of a repeated melody, loop or chorus.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("The pulse", style = MaterialTheme.typography.titleMedium)
        TempoDetailCard(result)
        Text("Musical key", style = MaterialTheme.typography.titleMedium)
        KeyDetailCard(result)
    }
}

@Composable
private fun EnergyTimelineCard(windows: List<EnergyWindow>) {
    var selectedIndex by rememberSaveable(windows.size) { mutableIntStateOf(0) }
    val ordered = remember(windows) { windows.sortedBy { it.startSeconds } }
    if (ordered.isEmpty()) {
        DashboardCard { Text("Energy timeline isn't available for this track yet.") }
        return
    }
    val activeIndex = selectedIndex.coerceIn(0, ordered.lastIndex)
    val selected = ordered[activeIndex]
    val primaryColor = MaterialTheme.colorScheme.primary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val surfaceColor = MaterialTheme.colorScheme.surface

    DashboardCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Track energy", style = MaterialTheme.typography.titleMedium)
                Text(
                    "${formatDashboardTime(selected.startSeconds)}–${formatDashboardTime(selected.endSeconds)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "${selected.levelDbfs.roundToInt()} dBFS",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        val density = LocalDensity.current
        val touchSlop = with(density) { 8.dp.toPx() }
        Canvas(
            modifier = Modifier.fillMaxWidth().height(166.dp)
                .semantics {
                    contentDescription = "Interactive track energy graph. Drag or tap to inspect passages. Use accessibility actions to move between passages."
                    customActions = listOf(
                        CustomAccessibilityAction("Previous passage") {
                            selectedIndex = (selectedIndex - 1).coerceAtLeast(0)
                            true
                        },
                        CustomAccessibilityAction("Next passage") {
                            selectedIndex = (selectedIndex + 1).coerceAtMost(ordered.lastIndex)
                            true
                        },
                    )
                }
                .pointerInput(ordered, touchSlop) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var currentX = down.position.x
                        var dragged = false
                        do {
                            val event = awaitPointerEvent()
                            val change = event.changes.first()
                            currentX = change.position.x
                            if (change.pressed && abs(currentX - down.position.x) > touchSlop) {
                                dragged = true
                                val fraction = (currentX / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                selectedIndex = (fraction * (ordered.lastIndex)).roundToInt()
                                change.consume()
                            }
                        } while (event.changes.any { it.pressed })
                        if (!dragged) {
                            val fraction = (currentX / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            selectedIndex = (fraction * ordered.lastIndex).roundToInt()
                        }
                    }
                },
        ) {
            val values = ordered.map { it.relativeDb }
            val minValue = values.minOrNull() ?: 0.0
            val maxValue = values.maxOrNull() ?: 1.0
            val range = (maxValue - minValue).coerceAtLeast(1.0)
            val points = values.mapIndexed { index, value ->
                Offset(
                    x = if (ordered.size == 1) size.width / 2f else size.width * index / (ordered.size - 1),
                    y = size.height - ((value - minValue) / range).toFloat() * (size.height - 16.dp.toPx()) - 8.dp.toPx(),
                )
            }
            for (line in 0..3) {
                val y = size.height * line / 3f
                drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
            }
            val linePath = Path().apply {
                points.forEachIndexed { index, point ->
                    if (index == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y)
                }
            }
            val areaPath = Path().apply {
                moveTo(points.first().x, size.height)
                points.forEach { lineTo(it.x, it.y) }
                lineTo(points.last().x, size.height)
                close()
            }
            drawPath(
                areaPath,
                Brush.verticalGradient(
                    listOf(primaryColor.copy(alpha = 0.30f), primaryColor.copy(alpha = 0.015f)),
                ),
            )
            drawPath(
                linePath,
                primaryColor,
                style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round),
            )
            val active = points[activeIndex]
            drawLine(
                tertiaryColor.copy(alpha = 0.9f),
                Offset(active.x, 0f),
                Offset(active.x, size.height),
                strokeWidth = 1.5.dp.toPx(),
            )
            drawCircle(surfaceColor, 7.dp.toPx(), active)
            drawCircle(primaryColor, 4.dp.toPx(), active)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(formatDashboardTime(ordered.first().startSeconds), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Drag or tap to explore", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(formatDashboardTime(ordered.last().endSeconds), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { selectedIndex = (activeIndex - 1).coerceAtLeast(0) }, enabled = activeIndex > 0) {
                Text("Previous")
            }
            Text("${activeIndex + 1} of ${ordered.size}", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { selectedIndex = (activeIndex + 1).coerceAtMost(ordered.lastIndex) },
                enabled = activeIndex < ordered.lastIndex) {
                Text("Next")
            }
        }
    }
}

@Composable
private fun SoundBalanceCard(windows: List<SoundProfileWindow>) {
    if (windows.isEmpty()) {
        DashboardCard {
            Text("Sound balance is not available in this analysis yet.", style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    val bass = windows.map { it.bassShare }.average().coerceAtLeast(0.0)
    val body = windows.map { it.bodyShare }.average().coerceAtLeast(0.0)
    val presence = windows.map { it.presenceShare }.average().coerceAtLeast(0.0)
    val air = windows.map { it.airShare }.average().coerceAtLeast(0.0)
    val total = (bass + body + presence + air).coerceAtLeast(0.0001)
    val segments = listOf(
        "Bass" to (bass / total).toFloat(),
        "Body" to (body / total).toFloat(),
        "Presence" to (presence / total).toFloat(),
        "Air" to (air / total).toFloat(),
    )
    val colors = listOf(
        RevSicColors.chartreuse,
        RevSicColors.coral,
        RevSicColors.cyan,
        RevSicColors.sonicBlue,
    )
    DashboardCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Sound balance", style = MaterialTheme.typography.titleMedium)
                Text("Where the track's frequency energy sits overall", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(
                modifier = Modifier.fillMaxWidth().height(15.dp).clip(CircleShape),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                segments.forEachIndexed { index, segment ->
                    Box(
                        modifier = Modifier.weight(segment.second.coerceAtLeast(0.01f))
                            .height(15.dp).background(colors[index]),
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                segments.forEachIndexed { index, segment ->
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(colors[index]))
                        Text(segment.first, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
            Text(
                when {
                    bass / total >= 0.55 -> "The mix leans heavily toward its low end."
                    (presence + air) / total >= 0.35 -> "There is a noticeable amount of upper-frequency detail."
                    body / total >= 0.40 -> "The midrange carries a large share of the mix."
                    else -> "Energy is spread across several frequency regions."
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun PassageMatchCard(match: PassageMatch, duration: Double) {
    DashboardCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("A similar feel returns", style = MaterialTheme.typography.titleMedium)
                Text("${(match.similarity * 100).roundToInt()}% signal match",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            PassageMap(match, duration)
            Text(
                "${formatDashboardTime(match.firstStartSeconds)}–${formatDashboardTime(match.firstEndSeconds)}  ·  ${formatDashboardTime(match.secondStartSeconds)}–${formatDashboardTime(match.secondEndSeconds)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("The measured pitch balance, broad texture and activity are alike. Listen for whether the arrangement or melody also returns.",
                style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun PassageMap(match: PassageMatch, duration: Double) {
    val safeDuration = duration.coerceAtLeast(1.0)
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val firstColor = MaterialTheme.colorScheme.primary
    val secondColor = RevSicColors.sonicBlue
    Canvas(Modifier.fillMaxWidth().height(54.dp).semantics {
        contentDescription = "Two similar passages mapped across the full track duration."
    }) {
        val trackHeight = 9.dp.toPx()
        val left = 0f
        val width = size.width
        val firstTop = 8.dp.toPx()
        val secondTop = 34.dp.toPx()
        drawRoundRect(trackColor, Offset(left, firstTop), Size(width, trackHeight), CornerRadius(trackHeight))
        drawRoundRect(trackColor, Offset(left, secondTop), Size(width, trackHeight), CornerRadius(trackHeight))
        fun range(start: Double, end: Double, top: Float, color: androidx.compose.ui.graphics.Color) {
            val x = (start / safeDuration).toFloat().coerceIn(0f, 1f) * width
            val endX = (end / safeDuration).toFloat().coerceIn(0f, 1f) * width
            drawRoundRect(color, Offset(x, top), Size((endX - x).coerceAtLeast(3.dp.toPx()), trackHeight), CornerRadius(trackHeight))
        }
        range(match.firstStartSeconds, match.firstEndSeconds, firstTop, firstColor)
        range(match.secondStartSeconds, match.secondEndSeconds, secondTop, secondColor)
    }
}

@Composable
private fun TempoDetailCard(result: AnalysisResult) {
    val confidence = result.tempoConfidence ?: 0.0
    val candidates = result.tempoCandidates.sortedByDescending { it.score }.take(3)
    DashboardCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                result.tempoBpm?.let { "${it.roundToInt()} BPM" } ?: "No reliable reading",
                style = MaterialTheme.typography.headlineSmall,
            )
            ConfidenceMeter(confidence, if (confidence < 0.25) "Weak evidence" else "Confidence")
            if (candidates.isNotEmpty()) {
                Text("Other plausible readings: ${candidates.joinToString(" · ") { "${it.bpm.roundToInt()} BPM" }}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("Tempo is estimated from the finished mix. Half-time and double-time interpretations can both be musically valid.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun KeyDetailCard(result: AnalysisResult) {
    val confidence = result.estimatedKeyConfidence ?: 0.0
    DashboardCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (confidence < 0.12 || result.estimatedKey.isNullOrBlank()) "Not clear enough to name" else result.estimatedKey!!,
                style = MaterialTheme.typography.titleLarge,
            )
            ConfidenceMeter(confidence, if (confidence < 0.12) "Weak harmonic evidence" else "Confidence")
            Text("A mixed recording can contain several overlapping harmonic centres, so treat this as a clue rather than a confirmed key.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ConfidenceMeter(value: Double, label: String) {
    val fraction = value.coerceIn(0.0, 1.0).toFloat()
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("${(fraction * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium)
        }
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
            Box(Modifier.fillMaxWidth(fraction).height(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
        }
    }
}

@Composable
private fun MomentCard(moment: TrackMoment) {
    DashboardCard {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text(moment.title, style = MaterialTheme.typography.titleSmall)
                Text(
                    "${formatDashboardTime(moment.startSeconds)}–${formatDashboardTime(moment.endSeconds)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(moment.explanation, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun SignalMiniCard(
    title: String,
    value: String,
    note: String,
    modifier: Modifier = Modifier,
) {
    DashboardCard(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium)
            Text(note, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun QuickFact(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun DashboardCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            content()
        }
    }
}

private fun formatDashboardTime(seconds: Double): String {
    val total = seconds.toInt().coerceAtLeast(0)
    return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
}
