package com.rishabh.clockdown.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Light, dark, or follow the phone: the Settings choice and the Home screen's moon/sun button. Every Compose screen reads
 * [current]. Saving the choice (and handing it to the system) is each app's own job: see ThemeModeAndroid.kt.
 */
object ThemeMode {
    const val SYSTEM = "system"
    const val LIGHT = "light"
    const val DARK = "dark"

    var current by mutableStateOf(SYSTEM)
        private set

    /** Shows [mode] on every screen. Only the platform's save-and-apply code calls this. */
    fun show(mode: String) { current = mode }

    @Composable
    fun isDark(): Boolean = when (current) { LIGHT -> false; DARK -> true; else -> isSystemInDarkTheme() }
}
