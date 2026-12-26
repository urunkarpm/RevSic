package com.revsic.app

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.revsic.app.data.AnalysisApiException
import com.revsic.app.data.AnalysisJob
import com.revsic.app.data.AnalysisJobStatus
import com.revsic.app.data.AnalysisRecovery
import com.revsic.app.data.AudioAnalysisDataSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.IOException

data class AnalysisUiState(
    val isUploading: Boolean = false,
    val activeJob: AnalysisJob? = null,
    val history: List<AnalysisJob> = emptyList(),
    val error: String? = null,
    val historyError: String? = null,
)

class AnalysisViewModel(
    private val repository: AudioAnalysisDataSource,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val mutableState = MutableStateFlow(AnalysisUiState())
    private val mutableSoundEvents = MutableSharedFlow<UiSound>(extraBufferCapacity = 4)
    internal val soundEvents = mutableSoundEvents.asSharedFlow()
    val uiState = mutableState.asStateFlow()
    private var pollingJob: Job? = null

    init {
        savedStateHandle.get<String>(ACTIVE_JOB_ID)?.let(::watch)
    }

    fun analyze(uri: Uri) {
        val current = mutableState.value
        val activeStatus = current.activeJob?.status
        if (current.isUploading || activeStatus == AnalysisJobStatus.QUEUED ||
            activeStatus == AnalysisJobStatus.RUNNING
        ) return

        viewModelScope.launch {
            mutableState.update { it.copy(isUploading = true, activeJob = null, error = null) }
            try {
                val job = repository.submit(uri)
                savedStateHandle[ACTIVE_JOB_ID] = job.id
                mutableState.update { it.copy(isUploading = false, activeJob = job) }
                watch(job.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableSoundEvents.tryEmit(UiSound.FAILURE)
                mutableState.update {
                    it.copy(
                        isUploading = false,
                        error = error.message ?: "Could not upload this audio. Please retry.",
                    )
                }
            }
        }
    }

    fun refreshHistory() {
        viewModelScope.launch {
            try {
                val history = repository.list()
                val preferredJobId = savedStateHandle.get<String>(ACTIVE_JOB_ID)
                val resumable = AnalysisRecovery.findResumable(history, preferredJobId)
                val restoredTerminalJob = preferredJobId?.let { id ->
                    history.firstOrNull { it.id == id && it.status.isTerminal }
                }
                mutableState.update {
                    it.copy(
                        history = history,
                        historyError = null,
                        activeJob = resumable ?: restoredTerminalJob ?: if (preferredJobId != null) null else it.activeJob,
                    )
                }
                if (resumable != null) {
                    savedStateHandle[ACTIVE_JOB_ID] = resumable.id
                    watch(resumable.id)
                } else if (preferredJobId != null) {
                    // The saved ID may outlive WorkManager's job after it reaches a terminal
                    // state. Keep its persisted result visible, but stop polling stale work.
                    savedStateHandle.remove<String>(ACTIVE_JOB_ID)
                    pollingJob?.cancel()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableState.update {
                    it.copy(historyError = error.message ?: "Could not load analysis history.")
                }
            }
        }
    }

    fun openAnalysis(job: AnalysisJob) {
        pollingJob?.cancel()
        savedStateHandle[ACTIVE_JOB_ID] = job.id
        mutableState.update { it.copy(activeJob = job, error = null) }
        if (job.status == AnalysisJobStatus.QUEUED || job.status == AnalysisJobStatus.RUNNING) {
            watch(job.id)
        } else {
            savedStateHandle.remove<String>(ACTIVE_JOB_ID)
        }
    }

    fun cancelAnalysis() {
        val jobId = mutableState.value.activeJob?.id ?: return
        pollingJob?.cancel()
        viewModelScope.launch {
            try {
                val updated = repository.cancel(jobId)
                mutableState.update { it.copy(activeJob = updated, error = null) }
                if (updated.status.isTerminal) {
                    savedStateHandle.remove<String>(ACTIVE_JOB_ID)
                    refreshHistory()
                } else {
                    watch(jobId)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableState.update {
                    it.copy(error = error.message ?: "Could not cancel this analysis.")
                }
                watch(jobId)
            }
        }
    }

    fun deleteAnalysis(jobId: String) {
        viewModelScope.launch {
            try {
                repository.delete(jobId)
                mutableState.update {
                    it.copy(
                        history = it.history.filterNot { job -> job.id == jobId },
                        activeJob = it.activeJob?.takeUnless { job -> job.id == jobId },
                    )
                }
                if (savedStateHandle.get<String>(ACTIVE_JOB_ID) == jobId) {
                    savedStateHandle.remove<String>(ACTIVE_JOB_ID)
                }
                refreshHistory()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableState.update {
                    it.copy(error = error.message ?: "Could not delete this analysis.")
                }
            }
        }
    }

    private fun watch(jobId: String) {
        pollingJob?.cancel()
        pollingJob = viewModelScope.launch {
            var hasObservedActiveWork = mutableState.value.activeJob
                ?.takeIf { it.id == jobId }
                ?.status
                ?.let { it == AnalysisJobStatus.QUEUED || it == AnalysisJobStatus.RUNNING }
                ?: false
            var retryDelayMs = POLL_INTERVAL_MS
            while (isActive) {
                try {
                    val job = repository.get(jobId)
                    // A repository response can race with a library selection change.
                    // Never let an older poll replace the currently selected analysis.
                    if (savedStateHandle.get<String>(ACTIVE_JOB_ID) != jobId) break
                    if (hasObservedActiveWork && job.status == AnalysisJobStatus.COMPLETED) {
                        mutableSoundEvents.tryEmit(UiSound.SUCCESS)
                    } else if (hasObservedActiveWork && job.status == AnalysisJobStatus.FAILED) {
                        mutableSoundEvents.tryEmit(UiSound.FAILURE)
                    }
                    hasObservedActiveWork = job.status == AnalysisJobStatus.QUEUED ||
                        job.status == AnalysisJobStatus.RUNNING
                    mutableState.update { it.copy(isUploading = false, activeJob = job, error = null) }
                    if (job.status.isTerminal) {
                        savedStateHandle.remove<String>(ACTIVE_JOB_ID)
                        refreshHistory()
                        break
                    }
                    retryDelayMs = POLL_INTERVAL_MS
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: AnalysisApiException) {
                    if (error.statusCode in 400..499 && error.statusCode !in RETRYABLE_CLIENT_STATUS_CODES) {
                        mutableSoundEvents.tryEmit(UiSound.FAILURE)
                        savedStateHandle.remove<String>(ACTIVE_JOB_ID)
                        mutableState.update {
                            it.copy(isUploading = false, activeJob = null, error = error.message)
                        }
                        break
                    }
                    mutableState.update {
                        it.copy(error = "Connection interrupted. Reconnecting to the analysis…")
                    }
                    retryDelayMs = (retryDelayMs * 2).coerceAtMost(MAX_RETRY_DELAY_MS)
                } catch (error: IOException) {
                    mutableState.update {
                        it.copy(error = "Connection interrupted. Reconnecting to the analysis…")
                    }
                    retryDelayMs = (retryDelayMs * 2).coerceAtMost(MAX_RETRY_DELAY_MS)
                } catch (error: Exception) {
                    mutableState.update {
                        it.copy(error = error.message ?: "Could not retrieve analysis status.")
                    }
                    retryDelayMs = (retryDelayMs * 2).coerceAtMost(MAX_RETRY_DELAY_MS)
                }
                delay(retryDelayMs)
            }
        }
    }

    companion object {
        private const val ACTIVE_JOB_ID = "active_analysis_job_id"
        private const val POLL_INTERVAL_MS = 1_500L
        private const val MAX_RETRY_DELAY_MS = 15_000L
        private val RETRYABLE_CLIENT_STATUS_CODES = setOf(408, 425, 429)
    }
}
