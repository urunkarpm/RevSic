package com.revsic.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import com.revsic.app.data.AudioAnalysisRepository

class MainActivity : ComponentActivity() {
    private val viewModel: AnalysisViewModel by viewModels {
        AnalysisViewModelFactory(this, AudioAnalysisRepository(contentResolver))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AnalysisScreen(viewModel)
                }
            }
        }
    }
}
