package com.revsic.app

import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.revsic.app.data.LocalAudioAnalysisRepository

class MainActivity : ComponentActivity() {
    private val preferences by lazy { getSharedPreferences("revsic_preferences", MODE_PRIVATE) }
    private var themeMode by mutableStateOf(AppThemeMode.SYSTEM)
    private var soundEffectsEnabled by mutableStateOf(true)
    private val viewModel: AnalysisViewModel by viewModels {
        AnalysisViewModelFactory(this, LocalAudioAnalysisRepository(applicationContext, contentResolver))
    }

    override fun onResume() {
        super.onResume()
        applyPreferredRefreshRate()
    }

    private fun applyPreferredRefreshRate() {
        val supports120Hz = windowManager.defaultDisplay.supportedModes.any { it.refreshRate >= 119f }
        val powerManager = getSystemService(PowerManager::class.java)
        val shouldPrefer120Hz = supports120Hz && powerManager?.isPowerSaveMode == false
        window.attributes = window.attributes.apply {
            preferredRefreshRate = if (shouldPrefer120Hz) 120f else 0f
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyPreferredRefreshRate()
        themeMode = runCatching { AppThemeMode.valueOf(preferences.getString("theme_mode", "SYSTEM") ?: "SYSTEM") }
            .getOrDefault(AppThemeMode.SYSTEM)
        soundEffectsEnabled = preferences.getBoolean("sound_effects_enabled", true)
        setContent {
            RevSicTheme(themeMode = themeMode) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AnalysisScreen(
                        viewModel = viewModel,
                        themeMode = themeMode,
                        soundEffectsEnabled = soundEffectsEnabled,
                        onThemeModeChange = { mode ->
                            themeMode = mode
                            preferences.edit().putString("theme_mode", mode.name).apply()
                        },
                        onSoundEffectsChange = { enabled ->
                            soundEffectsEnabled = enabled
                            preferences.edit().putBoolean("sound_effects_enabled", enabled).apply()
                        },
                    )
                }
            }
        }
    }
}
