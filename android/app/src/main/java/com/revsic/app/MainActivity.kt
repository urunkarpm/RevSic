package com.revsic.app

import android.os.Bundle
import android.content.pm.PackageManager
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
    private var firstRunComplete by mutableStateOf(false)
    private val viewModel: AnalysisViewModel by viewModels {
        AnalysisViewModelFactory(this, LocalAudioAnalysisRepository(applicationContext, contentResolver))
    }

    override fun onResume() {
        super.onResume()
        applyPreferredRefreshRate()
    }

    private fun applyPreferredRefreshRate() {
        val supportedRates = windowManager.defaultDisplay.supportedModes
            .map { it.refreshRate }
            .filter { it in MIN_REFRESH_RATE..MAX_REFRESH_RATE }
            .distinct()

        // Prefer the panel's highest supported rate normally. In battery saver,
        // target 60 Hz, but never request a rate below 60 Hz.
        val powerManager = getSystemService(PowerManager::class.java)
        val targetRate = if (powerManager?.isPowerSaveMode == true) {
            MIN_REFRESH_RATE
        } else {
            MAX_REFRESH_RATE
        }
        val preferredRate = supportedRates
            .filter { it <= targetRate }
            .maxOrNull()
            ?: supportedRates.minOrNull()
            ?: MIN_REFRESH_RATE

        window.attributes = window.attributes.apply {
            preferredRefreshRate = preferredRate
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyPreferredRefreshRate()
        themeMode = runCatching { AppThemeMode.valueOf(preferences.getString("theme_mode", "SYSTEM") ?: "SYSTEM") }
            .getOrDefault(AppThemeMode.SYSTEM)
        soundEffectsEnabled = preferences.getBoolean("sound_effects_enabled", true)
        firstRunComplete = preferences.getBoolean("first_run_complete", false)
        setContent {
            RevSicTheme(themeMode = themeMode) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    if (!firstRunComplete) {
                        FirstRunScreen(onComplete = {
                            preferences.edit().putBoolean("first_run_complete", true).apply()
                            firstRunComplete = true
                        })
                    } else AnalysisScreen(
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

    private companion object {
        const val MIN_REFRESH_RATE = 60f
        const val MAX_REFRESH_RATE = 120f
    }
}
