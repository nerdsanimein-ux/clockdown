package com.rishabh.clockdown

import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.Dp
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterNoStyle
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.NSLocale
import platform.Foundation.currentLocale
import platform.Foundation.dateWithTimeIntervalSince1970

private fun date(millis: Long) = NSDate.dateWithTimeIntervalSince1970(millis / 1000.0)

actual fun formatPattern(pattern: String, millis: Long): String =
    NSDateFormatter().apply { locale = NSLocale.currentLocale; dateFormat = pattern }.stringFromDate(date(millis))

actual fun shortTimeText(millis: Long): String =
    NSDateFormatter().apply { locale = NSLocale.currentLocale; dateStyle = NSDateFormatterNoStyle; timeStyle = NSDateFormatterShortStyle }.stringFromDate(date(millis))

// Compose on iPhone keeps Material's expressive indicators internal for now: the standard ones instead.
@Composable
actual fun BusyIndicator(modifier: Modifier) = CircularProgressIndicator(modifier)

@Composable
actual fun ProgressRing(progress: Float, color: Color, trackColor: Color, strokeWidth: Dp, modifier: Modifier) =
    CircularProgressIndicator(progress = { progress }, modifier = modifier, color = color, strokeWidth = strokeWidth, trackColor = trackColor, strokeCap = StrokeCap.Round)
