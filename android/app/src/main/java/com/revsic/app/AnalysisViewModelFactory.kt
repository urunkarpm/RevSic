package com.revsic.app

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.createSavedStateHandle
import com.revsic.app.data.AudioAnalysisDataSource

class AnalysisViewModelFactory(
    private val repository: AudioAnalysisDataSource,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(AnalysisViewModel::class.java))
        return AnalysisViewModel(repository, SavedStateHandle()) as T
    }

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        require(modelClass.isAssignableFrom(AnalysisViewModel::class.java))
        return AnalysisViewModel(repository, extras.createSavedStateHandle()) as T
    }
}
