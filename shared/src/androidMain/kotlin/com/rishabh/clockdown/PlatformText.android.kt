package com.rishabh.clockdown

import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

actual fun formatPattern(pattern: String, millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))

actual fun shortTimeText(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
actual fun BusyIndicator(modifier: Modifier) = LoadingIndicator(modifier)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
actual fun ProgressRing(progress: Float, color: Color, trackColor: Color, strokeWidth: Dp, modifier: Modifier) {
    val px = with(LocalDensity.current) { strokeWidth.toPx() }
    CircularWavyProgressIndicator(
        progress = { progress }, color = color, trackColor = trackColor, modifier = modifier,
        stroke = Stroke(width = px, cap = StrokeCap.Round), trackStroke = Stroke(width = px, cap = StrokeCap.Round),
    )
}
