package com.revsic.app

import androidx.lifecycle.AbstractSavedStateViewModelFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.savedstate.SavedStateRegistryOwner
import com.revsic.app.data.AudioAnalysisDataSource

class AnalysisViewModelFactory(
    owner: SavedStateRegistryOwner,
    private val repository: AudioAnalysisDataSource,
) : AbstractSavedStateViewModelFactory(owner, null) {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(
        key: String,
        modelClass: Class<T>,
        handle: SavedStateHandle,
    ): T {
        require(modelClass.isAssignableFrom(AnalysisViewModel::class.java))
        return AnalysisViewModel(repository, handle) as T
    }
}
