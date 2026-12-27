package com.revsic.app

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.revsic.app.data.StemModelDownloadWorker
import com.revsic.app.data.StemModelStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collect
import com.revsic.app.data.AnalysisJob
import com.revsic.app.data.AnalysisJobStatus
import com.revsic.app.data.AnalysisResult

@Composable
fun AnalysisScreen(
    viewModel: AnalysisViewModel,
    themeMode: AppThemeMode,
    soundEffectsEnabled: Boolean,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onSoundEffectsChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var selectedUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var selectedName by rememberSaveable { mutableStateOf<String?>(null) }
    var exportJson by rememberSaveable { mutableStateOf<String?>(null) }
    var exportError by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        val json = exportJson
        if (uri != null && json != null) {
            val writeResult = runCatching {
                val output = requireNotNull(context.contentResolver.openOutputStream(uri)) {
                    "Could not open the selected export destination."
                }
                output.use {
                    it.write(json.toByteArray(Charsets.UTF_8))
                }
            }
            exportError = writeResult.exceptionOrNull()?.message
        }
        exportJson = null
    }
    val exportAnalysis: (AnalysisResult) -> Unit = { result ->
        exportError = null
        exportJson = result.toEvaluationJson().toString(2)
        val baseName = result.filename.substringBeforeLast('.', result.filename)
            .replace(Regex("[^A-Za-z0-9._-]+"), "-").trim('-', '.')
            .ifBlank { "revsic-analysis" }
        exportLauncher.launch("$baseName.revsic.json")
    }

    LaunchedEffect(Unit) { viewModel.refreshHistory() }
    LaunchedEffect(viewModel, soundEffectsEnabled) {
        viewModel.soundEvents.collect { sound -> if (soundEffectsEnabled) UiSoundEffects.play(context, sound) }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            selectedUri = uri
            selectedName = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
            } ?: "Selected audio"
        }
    }

    val activeAnalysisId = state.activeJob?.id
    // A display-name match is not proof of source identity: unrelated files can
    // share a filename. Legacy history entries without a persisted URI require
    // an explicit relink action instead of silently attaching the current picker.
    var explicitRelinkUri by remember(activeAnalysisId) { mutableStateOf<Uri?>(null) }
    val playbackUri = state.activeJob?.takeIf { it.result != null }?.let { job ->
        job.sourceUri?.let(Uri::parse) ?: explicitRelinkUri
    }
    // A player belongs to one analysis selection, not merely to a URI. Keying by both
    // prevents a previous analysis' ExoPlayer instance surviving a library switch,
    // including relinked/reused content URIs.
    val playbackController = remember(activeAnalysisId, playbackUri) {
        playbackUri?.let { TrackPlaybackController(context, it) }
    }
    DisposableEffect(playbackController) {
        onDispose { playbackController?.release() }
    }

    val activeStatus = state.activeJob?.status
    val activeJobRunning = activeStatus == AnalysisJobStatus.QUEUED || activeStatus == AnalysisJobStatus.RUNNING

    val canStartAnalysis = selectedUri != null && !state.isUploading && !activeJobRunning

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize()
                .statusBarsPadding()
                .then(if (selectedTab == 1) Modifier else Modifier.verticalScroll(rememberScrollState()))
                .padding(start = RevSicGrid.x3, end = RevSicGrid.x3, top = 16.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(RevSicGrid.x3),
        ) {
            if (selectedTab == 0) {
            Column(verticalArrangement = Arrangement.spacedBy(RevSicGrid.x2)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(RevSicGrid.x1)) {
                        Image(
                            painter = painterResource(R.drawable.ic_revsic_mark),
                            contentDescription = "RevSic",
                            modifier = Modifier.size(34.dp),
                        )
                        Text("RevSic", style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                    }

                }
            }

            RevSicGlassSurface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp)) {
                Column(modifier = Modifier.fillMaxWidth().padding(RevSicGrid.x3),
                    verticalArrangement = Arrangement.spacedBy(RevSicGrid.x2)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(verticalArrangement = Arrangement.spacedBy(RevSicGrid.x1)) {
                            Text("NEW ANALYSIS", style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            Text("Analyse a track", style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Text(
                        "Explore pulse, energy and tonal character in your mix.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    PianoAccent()
                    if (selectedName != null) {
                        Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface) {
                            Row(modifier = Modifier.padding(horizontal = RevSicGrid.x2, vertical = RevSicGrid.x1),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(RevSicGrid.x1)) {
                                Text("♪", color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.titleLarge)
                                Text(selectedName.orEmpty(), modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                                Text("Ready", style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        Text(
                            "Choose a mix, demo or reference track. RevSic will map its pulse, energy, tonal centre and arrangement changes.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(onClick = { if (soundEffectsEnabled) UiSoundEffects.play(context, UiSound.TAP); picker.launch(arrayOf("audio/*")) },
                        enabled = !state.isUploading && !activeJobRunning,
                        modifier = Modifier.fillMaxWidth()) {
                        Text(if (selectedName == null) "Choose audio file" else "Choose a different file")
                    }
                    Button(onClick = { UiSoundEffects.play(context, UiSound.TAP); selectedUri?.let(viewModel::analyze) },
                        enabled = canStartAnalysis,
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                        shape = RoundedCornerShape(16.dp)) {
                        Text(if (state.isUploading) "Preparing analysis…" else "Analyse track")
                    }
                    Text("Your audio stays on this device during analysis.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (state.isUploading) {
                RevSicGlassSurface(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(RevSicGrid.x2),
                        horizontalArrangement = Arrangement.spacedBy(RevSicGrid.x2),
                        verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(25.dp), strokeWidth = 2.5.dp)
                        Column(verticalArrangement = Arrangement.spacedBy(RevSicGrid.x1)) {
                            Text("Preparing your analysis", style = MaterialTheme.typography.titleSmall)
                            Text("You can leave RevSic while the background job runs.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            state.error?.let { InlineNotice(it, isError = true) }
            exportError?.let { InlineNotice("Export failed: $it", isError = true) }
            state.activeJob?.let { job ->
                AnalysisProgressCard(job = job, onCancel = viewModel::cancelAnalysis) {
                    if (job.result != null) AnalysisResults(
                        job.result, playbackController, job.id, job.filename, playbackUri,
                        canRelink = job.sourceUri == null && selectedUri != null,
                        onRelink = { explicitRelinkUri = selectedUri },
                        onExport = exportAnalysis,
                    )
                    else InlineNotice("The local analysis completed without a readable result.", isError = true)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            } else if (selectedTab == 1) {
                HistoryScreen(
                    history = state.history,
                    historyError = state.historyError,
                    onOpen = { job -> viewModel.openAnalysis(job); selectedTab = 0 },
                    onDelete = viewModel::deleteAnalysis,
                )
            } else {
                SettingsScreen(
                    historyCount = state.history.size,
                    themeMode = themeMode,
                    soundEffectsEnabled = soundEffectsEnabled,
                    onThemeModeChange = onThemeModeChange,
                    onSoundEffectsChange = onSoundEffectsChange,
                )
            }
        }
        if (playbackController != null && state.activeJob?.result != null) {
            Box(
                modifier = Modifier.align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = RevSicGrid.x3, top = RevSicGrid.x1, end = RevSicGrid.x3, bottom = RevSicGrid.x1)
                    .padding(bottom = 72.dp),
            ) {
                TrackPlaybackPanel(playbackController)
            }
        }
        Surface(
            modifier = Modifier.align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = RevSicGrid.x1),
            shape = CircleShape,
            color = RevSicColors.ivory.copy(alpha = 0.94f),
            contentColor = RevSicColors.carbon,
            shadowElevation = 10.dp,
            border = androidx.compose.foundation.BorderStroke(
                1.dp, Color.White.copy(alpha = 0.52f),
            ),
        ) {
            Row(
                modifier = Modifier.padding(RevSicGrid.x1),
                horizontalArrangement = Arrangement.spacedBy(RevSicGrid.x1),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RevSicNavigationItem(
                    label = "Analyse",
                    selected = selectedTab == 0,
                    activeColor = RevSicColors.chartreuse,
                    icon = Icons.Outlined.GraphicEq,
                    onClick = {
                        if (selectedTab != 0 && soundEffectsEnabled) UiSoundEffects.play(context, UiSound.TAP)
                        selectedTab = 0
                    },
                )
                RevSicNavigationItem(
                    label = "History",
                    selected = selectedTab == 1,
                    activeColor = RevSicColors.cyan,
                    icon = Icons.Outlined.History,
                    onClick = {
                        if (selectedTab != 1 && soundEffectsEnabled) UiSoundEffects.play(context, UiSound.TAP)
                        selectedTab = 1
                    },
                )
                RevSicNavigationItem(
                    label = "Settings",
                    selected = selectedTab == 2,
                    activeColor = RevSicColors.coral,
                    icon = Icons.Outlined.Settings,
                    onClick = {
                        if (selectedTab != 2 && soundEffectsEnabled) UiSoundEffects.play(context, UiSound.TAP)
                        selectedTab = 2
                    },
                )
            }
        }
        }
    }
}

@Composable
private fun RevSicNavigationItem(
    label: String,
    selected: Boolean,
    activeColor: Color,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    val itemWidth by animateDpAsState(
        targetValue = if (selected) 132.dp else 56.dp,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "navigation-item-width",
    )
    val iconTint = if (selected) RevSicColors.carbon else RevSicColors.subtleSage
    Row(
        modifier = Modifier
            .width(itemWidth)
            .height(56.dp)
            .clip(CircleShape)
            .background(if (selected) activeColor else Color.Transparent)
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics {
                contentDescription = label
                this.selected = selected
            }
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(22.dp),
        )
        AnimatedVisibility(
            visible = selected,
            enter = fadeIn(tween(180, delayMillis = 60)) + expandHorizontally(animationSpec = tween(240)),
            exit = fadeOut(tween(90)) + shrinkHorizontally(animationSpec = tween(180)),
        ) {
            Text(
                text = label,
                modifier = Modifier.padding(start = RevSicGrid.x1),
                color = RevSicColors.carbon,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SettingsScreen(
    historyCount: Int,
    themeMode: AppThemeMode,
    soundEffectsEnabled: Boolean,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onSoundEffectsChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val modelWorkInfos by WorkManager.getInstance(context)
        .getWorkInfosForUniqueWorkFlow("revsic-stem-model-download")
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val modelWork = modelWorkInfos.firstOrNull()
    var modelReady by remember { mutableStateOf(false) }
    LaunchedEffect(context) {
        modelReady = withContext(Dispatchers.IO) { StemModelStore(context).isModelReady() }
    }
    LaunchedEffect(modelWork?.state) {
        if (modelWork?.state == WorkInfo.State.SUCCEEDED) modelReady = true
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(RevSicGrid.x1)) {
            Text("Settings", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            Text(
                "Make RevSic work the way you listen.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SettingsGroup(title = "APPEARANCE", subtitle = "Carbon Pulse theme") {
            Text("Theme", style = MaterialTheme.typography.titleSmall)
            Text(
                "Choose how RevSic looks. System follows your device setting.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = themeMode == mode,
                        onClick = { onThemeModeChange(mode) },
                        label = {
                            Text(
                                when (mode) {
                                    AppThemeMode.SYSTEM -> "System"
                                    AppThemeMode.DARK -> "Dark"
                                    AppThemeMode.LIGHT -> "Light"
                                },
                            )
                        },
                    )
                }
            }
        }

        SettingsGroup(title = "SOUND & FEEDBACK", subtitle = "Small interface details") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(RevSicGrid.x1)) {
                    Text("Interface sounds", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Subtle tones for taps and analysis outcomes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = soundEffectsEnabled,
                    onCheckedChange = onSoundEffectsChange,
                )
            }
        }

        SettingsGroup(title = "STEM SEPARATION MODEL", subtitle = "Download once, use offline") {
            Text("HTDemucs 6-stem model", style = MaterialTheme.typography.titleSmall)
            Text(
                "This verified model is used to estimate vocals, drums, bass, guitar, piano and other parts from your selected mix. The download stays in RevSic's private app storage; your music is not uploaded.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when {
                modelReady -> {
                    SettingsInfoRow("Model", StemModelStore.MODEL_VERSION)
                    Text("Ready for offline separation.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary)
                }
                modelWork?.state == WorkInfo.State.RUNNING ||
                    modelWork?.state == WorkInfo.State.ENQUEUED ||
                    modelWork?.state == WorkInfo.State.BLOCKED -> {
                    val progress = modelWork.progress.getInt(StemModelDownloadWorker.KEY_PROGRESS, 0)
                    Text("Downloading model · $progress%", style = MaterialTheme.typography.labelMedium)
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { progress.coerceIn(0, 100) / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(
                        onClick = { WorkManager.getInstance(context).cancelUniqueWork("revsic-stem-model-download") },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Cancel download") }
                }
                else -> {
                    if (modelWork?.state == WorkInfo.State.FAILED) {
                        Text(
                            modelWork.outputData.getString(StemModelDownloadWorker.KEY_ERROR)
                                ?: "The model download failed. Check your connection and try again.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Button(
                        onClick = {
                            val request = OneTimeWorkRequestBuilder<StemModelDownloadWorker>()
                                .setConstraints(
                                    Constraints.Builder()
                                        .setRequiredNetworkType(NetworkType.CONNECTED)
                                        .build(),
                                )
                                .build()
                            WorkManager.getInstance(context).enqueueUniqueWork(
                                "revsic-stem-model-download",
                                ExistingWorkPolicy.KEEP,
                                request,
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (modelWork?.state == WorkInfo.State.FAILED) "Retry model download" else "Download model") }
                }
            }
        }

        SettingsGroup(title = "ANALYSIS", subtitle = "Local-first by design") {
            SettingsInfoRow("Processing", "On-device")
            SettingsInfoRow("Audio handling", "Temporary PCM is cleaned up after processing")
            SettingsInfoRow("History limit", "Up to 100 completed analyses")
        }

        SettingsGroup(title = "STORAGE & HISTORY", subtitle = "Your saved work") {
            SettingsInfoRow("Saved analyses", historyCount.toString())
            SettingsInfoRow("Storage location", "Private app storage")
            Text(
                "Manage individual entries from the History tab. Export a result from its analysis page before removing it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SettingsGroup(title = "ABOUT REVSIC", subtitle = "Product information") {
            SettingsInfoRow("Version", BuildConfig.VERSION_NAME)
            SettingsInfoRow("Platform", "Android")
            SettingsInfoRow("Design system", "Carbon Pulse")
        }

        Text(
            "More playback and analysis controls will appear here when they can be applied consistently across every supported audio format.",
            modifier = Modifier.padding(horizontal = RevSicGrid.x1),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit,
) {
    RevSicGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(RevSicGrid.x2),
            verticalArrangement = Arrangement.spacedBy(RevSicGrid.x2),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(RevSicGrid.x1)) {
                Text(
                    title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                Text(subtitle, style = MaterialTheme.typography.titleMedium)
            }
            content()
        }
    }
}

@Composable
private fun SettingsInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            modifier = Modifier.widthIn(max = 190.dp),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
        )
    }
}

@Composable
private fun HistoryScreen(
    history: List<AnalysisJob>,
    historyError: String?,
    onOpen: (AnalysisJob) -> Unit,
    onDelete: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(RevSicGrid.x2),
    ) {
        item(key = "history-header") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("History", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                Text(
                    if (history.isEmpty()) "Your analysed tracks will be kept here on this device."
                    else "${history.size} saved ${if (history.size == 1) "analysis" else "analyses"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (historyError != null) {
            item(key = "history-error") { InlineNotice(historyError, isError = true) }
        }
        if (history.isEmpty()) {
            item(key = "history-empty") {
                RevSicGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                ) {
                    Column(Modifier.fillMaxWidth().padding(RevSicGrid.x3), verticalArrangement = Arrangement.spacedBy(RevSicGrid.x1)) {
                        Text("No analysed tracks yet", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "When you analyse a song, it will appear here so you can return to its results.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(history, key = { it.id }) { job ->
                HistoryItem(job, onOpen = { onOpen(job) }, onDelete = { onDelete(job.id) })
            }
        }
    }
}
@Composable
private fun WaveformAccent() {
    val bars = listOf(0.28f, 0.44f, 0.34f, 0.62f, 0.48f, 0.78f, 0.55f, 0.88f, 0.67f,
        0.42f, 0.72f, 0.96f, 0.64f, 0.82f, 0.51f, 0.74f, 0.40f, 0.61f,
        0.86f, 0.57f, 0.76f, 0.46f, 0.66f, 0.35f, 0.54f, 0.30f)
    Canvas(modifier = Modifier.fillMaxWidth().height(66.dp)
        .semantics { contentDescription = "Decorative audio waveform" }) {
        val gap = 4.dp.toPx()
        val barWidth = (size.width - gap * (bars.size - 1)) / bars.size
        bars.forEachIndexed { index, level ->
            val barHeight = size.height * level
            val color = when {
                index % 7 == 0 -> RevSicColors.coral
                index % 5 == 0 -> RevSicColors.cyan
                else -> RevSicColors.chartreuse
            }
            drawRoundRect(color = color.copy(alpha = 0.88f),
                topLeft = Offset(index * (barWidth + gap), (size.height - barHeight) / 2f),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f))
        }
    }
}

@Composable
private fun InlineNotice(message: String, isError: Boolean) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
        color = if (isError) MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.surfaceContainer) {
        Text(message, modifier = Modifier.padding(RevSicGrid.x2), style = MaterialTheme.typography.bodyMedium,
            color = if (isError) MaterialTheme.colorScheme.onErrorContainer
                else MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun HistoryItem(job: AnalysisJob, onOpen: () -> Unit, onDelete: () -> Unit) {
    RevSicGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
    ) {
        Column(
            modifier = Modifier.padding(RevSicGrid.x2),
            verticalArrangement = Arrangement.spacedBy(RevSicGrid.x1),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    job.filename,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                )
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Text(
                        job.status.name.lowercase().replaceFirstChar { it.uppercase() },
                        modifier = Modifier.padding(horizontal = RevSicGrid.x1, vertical = RevSicGrid.x1),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpen, modifier = Modifier.weight(1f)) {
                    Text("Open analysis")
                }
                if (job.status.isTerminal) {
                    OutlinedButton(onClick = onDelete) { Text("Delete") }
                }
            }
        }
    }
}

@Composable
private fun AnalysisResults(
    result: AnalysisResult,
    playbackController: TrackPlaybackController?,
    analysisId: String,
    filename: String,
    sourceUri: Uri?,
    canRelink: Boolean,
    onRelink: () -> Unit,
    onExport: (AnalysisResult) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(RevSicGrid.x2)) {
        Text("Your track, explained", style = MaterialTheme.typography.headlineSmall)
        if (playbackController == null) {
            InlineNotice(
                "The original audio file is not linked. Select the exact source file, then explicitly confirm it below.",
                isError = false,
            )
            if (canRelink) {
                OutlinedButton(onClick = onRelink, modifier = Modifier.fillMaxWidth()) {
                    Text("Use selected file for this analysis")
                }
            }
        }
        OutlinedButton(onClick = { onExport(result) }, modifier = Modifier.fillMaxWidth()) {
            Text("Export analysis JSON")
        }
        IncrementalAnalysisDashboard(result, onPlayRange = { start, end -> playbackController?.playAt(start, end) })
        StemStudioSection(
            analysisId = analysisId,
            filename = filename,
            sourceUri = sourceUri,
            originalIsPlaying = playbackController?.isPlaying == true,
            onStemPlaybackStarted = {
                if (playbackController?.isPlaying == true) playbackController.togglePlayback()
            },
        )
        Text(
            "These observations describe measurable changes in the finished mix. They do not identify exact instruments or prove where a verse, chorus or drop begins.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MetricCard(label: String, value: String) {
    RevSicGlassSurface(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth().padding(RevSicGrid.x2),
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(value, style = MaterialTheme.typography.titleMedium)
        }
    }
}
