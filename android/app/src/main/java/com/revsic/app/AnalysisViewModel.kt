package com.revsic.app

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.revsic.app.data.AnalysisResult
import com.revsic.app.data.AudioAnalysisRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface AnalysisUiState {
    data object Idle : AnalysisUiState
    data object Uploading : AnalysisUiState
    data class Success(val result: AnalysisResult) : AnalysisUiState
    data class Failure(val message: String) : AnalysisUiState
}

class AnalysisViewModel(
    private val repository: AudioAnalysisRepository,
) : ViewModel() {
    private val mutableState = MutableStateFlow<AnalysisUiState>(AnalysisUiState.Idle)
    val uiState = mutableState.asStateFlow()
    private var activeJob: Job? = null

    fun analyze(uri: Uri) {
        if (mutableState.value == AnalysisUiState.Uploading) return
        activeJob = viewModelScope.launch {
            mutableState.value = AnalysisUiState.Uploading
            try {
                mutableState.value = AnalysisUiState.Success(repository.analyze(uri))
            } catch (cancelled: CancellationException) {
                mutableState.value = AnalysisUiState.Idle
                throw cancelled
            } catch (error: Exception) {
                mutableState.value = AnalysisUiState.Failure(
                    error.message ?: "Analysis failed. Please try again.",
                )
            } finally {
                activeJob = null
            }
        }
    }

    fun cancelAnalysis() {
        activeJob?.cancel()
    }

    fun reset() {
        if (mutableState.value != AnalysisUiState.Uploading) {
            mutableState.value = AnalysisUiState.Idle
        }
    }
}
