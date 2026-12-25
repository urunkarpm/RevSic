package com.revsic.app

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.revsic.app.data.AnalysisJob
import com.revsic.app.data.AnalysisJobStatus

/**
 * A stable analysis surface: filename and status marker stay anchored while the
 * stage detail changes. No numeric percentage is implied because the DSP stages
 * currently expose milestones, not measurable work fractions.
 */
@Composable
internal fun AnalysisProgressCard(
    job: AnalysisJob,
    onCancel: () -> Unit,
    results: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val reducedMotion = rememberReducedMotion(context)
    val active = job.status == AnalysisJobStatus.QUEUED || job.status == AnalysisJobStatus.RUNNING
    val completed = job.status == AnalysisJobStatus.COMPLETED
    val failed = job.status == AnalysisJobStatus.FAILED
    val stageIndex = analysisStageIndex(job.stage, job.status)
    val pulseAlpha = rememberAnalysisPulse(active && !reducedMotion)

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier.size(42.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        active && !reducedMotion -> CircularProgressIndicator(
                            modifier = Modifier
                                .size(28.dp)
                                .semantics {
                                    progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
                                },
                            strokeWidth = 2.5.dp,
                        )
                        active -> Box(
                            modifier = Modifier
                                .size(28.dp)
                                .border(2.dp, MaterialTheme.colorScheme.outline, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                            )
                        }
                        completed -> Text(
                            "✓",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        failed -> Text(
                            "!",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        else -> Box(
                            modifier = Modifier
                                .size(10.dp)
                                .background(MaterialTheme.colorScheme.outline, CircleShape),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        job.filename,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                    )
                    Text(
                        statusLabel(job.status),
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            failed -> MaterialTheme.colorScheme.error
                            completed -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.semantics {
                            liveRegion = LiveRegionMode.Polite
                        },
                    )
                }
            }

            if (active) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    repeat(3) { index ->
                        val color = when {
                            index < stageIndex -> MaterialTheme.colorScheme.primary
                            index == stageIndex -> MaterialTheme.colorScheme.primary.copy(
                                alpha = if (reducedMotion) 1f else pulseAlpha,
                            )
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(4.dp)
                                .background(color, CircleShape),
                        )
                    }
                }
                Text(
                    if (job.status == AnalysisJobStatus.QUEUED) "Waiting for an analysis worker"
                    else job.stage.ifBlank { "Preparing audio" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                Text(
                    "Working locally · You can leave RevSic open or switch apps.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Cancel analysis") }
            }

            AnimatedVisibility(
                visible = completed,
                enter = if (reducedMotion) EnterTransition.None else fadeIn() + expandVertically(),
                exit = if (reducedMotion) ExitTransition.None else fadeOut() + shrinkVertically(),
            ) {
                Column {
                    Text(
                        "Analysis complete",
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    results()
                }
            }

            if (failed) {
                Text(
                    job.error ?: "Analysis failed. Please try again.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (job.status == AnalysisJobStatus.CANCELLED) {
                Text(
                    "This analysis was cancelled. Your original audio file is unchanged.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (job.status == AnalysisJobStatus.UNKNOWN) {
                Text(
                    "Status unavailable. Refresh your analysis history to check this job.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

internal fun analysisStageIndex(stage: String, status: AnalysisJobStatus): Int {
    // A queued job may retain a previous stage after retry/re-enqueue. Never
    // display that stale stage as current progress until work is running.
    if (status == AnalysisJobStatus.QUEUED) return -1
    if (status == AnalysisJobStatus.COMPLETED) return 3
    return when (stage.trim().lowercase()) {
        "preparing audio", "decoding audio" -> 0
        "analysing signal", "analyzing signal" -> 1
        "saving results" -> 2
        "completed" -> 3
        else -> -1
    }
}

private fun statusLabel(status: AnalysisJobStatus): String = when (status) {
    AnalysisJobStatus.QUEUED -> "Queued on this device"
    AnalysisJobStatus.RUNNING -> "Analysing on this device"
    AnalysisJobStatus.COMPLETED -> "Ready · On-device"
    AnalysisJobStatus.FAILED -> "Analysis failed"
    AnalysisJobStatus.CANCELLED -> "Analysis cancelled"
    AnalysisJobStatus.UNKNOWN -> "Status unavailable"
}

@Composable
private fun rememberAnalysisPulse(enabled: Boolean): Float {
    if (!enabled) return 1f
    val transition = rememberInfiniteTransition(label = "analysis-progress-pulse")
    val alpha by transition.animateFloat(
        initialValue = 0.62f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1_100), RepeatMode.Reverse),
        label = "analysis-progress-alpha",
    )
    return alpha
}

@Composable
private fun rememberReducedMotion(context: android.content.Context): Boolean {
    val state = androidx.compose.runtime.remember(context) {
        mutableStateOf(readReducedMotion(context))
    }
    DisposableEffect(context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                state.value = readReducedMotion(context)
            }
        }
        val setting = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        context.contentResolver.registerContentObserver(setting, false, observer)
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    return state.value
}

private fun readReducedMotion(context: android.content.Context): Boolean =
    runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) == 0f
    }.getOrDefault(false)
