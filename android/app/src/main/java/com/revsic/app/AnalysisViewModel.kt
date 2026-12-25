package com.revsic.app

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.revsic.app.data.AnalysisResult
import com.revsic.app.data.AudioAnalysisRepository
import kotlinx.coroutines.CancellationException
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
    var uiState: kotlinx.coroutines.flow.StateFlow<AnalysisUiState> =
        kotlinx.coroutines.flow.MutableStateFlow<AnalysisUiState>(AnalysisUiState.Idle)
            .let { mutable ->
                mutable
            }
        private set

    private val mutableState
        get() = uiState as kotlinx.coroutines.flow.MutableStateFlow<AnalysisUiState>

    fun analyze(uri: Uri) {
        if (uiState.value == AnalysisUiState.Uploading) return
        viewModelScope.launch {
            mutableState.value = AnalysisUiState.Uploading
            try {
                mutableState.value = AnalysisUiState.Success(repository.analyze(uri))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableState.value = AnalysisUiState.Failure(
                    error.message ?: "Analysis failed. Please try again.",
                )
            }
        }
    }

    fun reset() {
        if (uiState.value != AnalysisUiState.Uploading) {
            mutableState.value = AnalysisUiState.Idle
        }
    }
}
