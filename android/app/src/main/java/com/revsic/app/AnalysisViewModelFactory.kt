package com.revsic.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.revsic.app.data.AudioAnalysisRepository

class AnalysisViewModelFactory(
    private val repository: AudioAnalysisRepository,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(AnalysisViewModel::class.java))
        return AnalysisViewModel(repository) as T
    }
}
