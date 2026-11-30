package com.rishabh.clockdown

import androidx.compose.runtime.Composable

// iPhone has no system back button; every sub-screen has its own back arrow in the top bar.
@Composable
actual fun PlatformBack(enabled: Boolean, onBack: () -> Unit) {}
