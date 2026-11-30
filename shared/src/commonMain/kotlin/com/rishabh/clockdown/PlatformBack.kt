package com.rishabh.clockdown

import androidx.compose.runtime.Composable

/** The phone's own "back" (Android's back gesture or button) closes a sub-screen. On iPhone screens use their own back arrow. */
@Composable
expect fun PlatformBack(enabled: Boolean = true, onBack: () -> Unit)
