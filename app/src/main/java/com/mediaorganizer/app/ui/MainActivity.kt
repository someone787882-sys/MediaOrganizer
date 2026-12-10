package com.mediaorganizer.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mediaorganizer.app.MediaOrganizerApp
import com.mediaorganizer.app.domain.models.AppSettings
import com.mediaorganizer.app.domain.models.ThemeMode
import com.mediaorganizer.app.ui.theme.MediaOrganizerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as MediaOrganizerApp).container
        setContent {
            val settings: AppSettings? by container.settings.settings.collectAsStateWithLifecycle(initialValue = null)
            val dark = (settings?.themeMode ?: ThemeMode.DARK) == ThemeMode.DARK
            DisposableEffect(dark) {
                val transparent = android.graphics.Color.TRANSPARENT
                val style = if (dark) SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent, transparent)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose { }
            }
            MediaOrganizerTheme(darkTheme = dark) {
                AppNavigation(container)
            }
        }
    }
}
