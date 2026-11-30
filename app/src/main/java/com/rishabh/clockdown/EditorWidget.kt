package com.rishabh.clockdown

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/** The editor's "Widget style" section on Android: the look of the home-screen Timer widget, previewed with the real widget. */
@Composable
fun AndroidWidgetStyleSection(preview: Event, onWidgetStyle: (String) -> Unit) {
    var backdrop by remember { mutableStateOf(Backdrop.DARK) }
    val widget = WidgetStyle.of(preview.widgetStyle) ?: WidgetStyle.CARD
    BackdropChooser(backdrop) { backdrop = it }
    val now = nowMillis()
    StylePicker(widget, { it?.let { s -> onWidgetStyle(s.id) } }, backdrop) { c, st, light -> Widgets.timerView(c, preview, st, now, null, light) }
    Text(widget.blurb, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
