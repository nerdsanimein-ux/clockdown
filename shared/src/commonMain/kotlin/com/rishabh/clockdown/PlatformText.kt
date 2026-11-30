package com.rishabh.clockdown

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp

/** [millis] written with a date pattern ("EEE d MMM"), in the phone's language and time zone. */
expect fun formatPattern(pattern: String, millis: Long): String

/** The phone's own short time ("9:30 AM", or "09:30" where that's the custom). */
expect fun shortTimeText(millis: Long): String

/** A busy spinner: Material's expressive loading indicator where available, the standard spinner elsewhere. */
@Composable
expect fun BusyIndicator(modifier: Modifier = Modifier)

/** A progress ring: wavy on Android (Material expressive), plain where that isn't available yet. */
@Composable
expect fun ProgressRing(progress: Float, color: Color, trackColor: Color, strokeWidth: Dp, modifier: Modifier = Modifier)
