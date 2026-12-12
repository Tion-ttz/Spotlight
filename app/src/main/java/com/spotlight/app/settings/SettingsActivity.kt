package com.spotlight.app.settings

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import com.spotlight.app.ui.theme.SpotlightTheme

class SettingsActivity : ComponentActivity() {
    private val model: SettingsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            SpotlightTheme(themeMode = model.state.theme) {
                SettingsScreen(model, onBack = { finish() })
            }
        }
    }

    override fun onResume() {
        super.onResume()
        model.onResume()
    }
}
