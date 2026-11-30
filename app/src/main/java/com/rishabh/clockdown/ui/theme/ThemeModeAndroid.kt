package com.rishabh.clockdown.ui.theme

import android.app.UiModeManager
import android.content.Context
import android.os.Build

// ThemeMode itself is shared with the iPhone app; saving the choice is Android's part. On Android 12+ it is also handed to
// the system (per-app night mode), so the LMS pages and the status bar follow it too.

fun ThemeMode.init(ctx: Context) {
    show(ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE).getString("theme", ThemeMode.SYSTEM) ?: ThemeMode.SYSTEM)
}

fun ThemeMode.set(ctx: Context, mode: String) {
    show(mode)
    ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE).edit().putString("theme", mode).apply()
    if (Build.VERSION.SDK_INT >= 31) runCatching {
        ctx.getSystemService(UiModeManager::class.java).setApplicationNightMode(
            when (mode) { ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO; ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES; else -> UiModeManager.MODE_NIGHT_AUTO },
        )
    }
}
