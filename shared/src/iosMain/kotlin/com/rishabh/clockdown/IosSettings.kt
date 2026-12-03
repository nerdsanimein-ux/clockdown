@file:OptIn(ExperimentalMaterial3Api::class)

package com.rishabh.clockdown

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rishabh.clockdown.ui.theme.ThemeMode

/** The iPhone's own Settings: Amizone, reminders, alarms, attendance target and theme. */
@Composable
fun IosSettings(
    signedIn: Boolean, lastSync: Long, onSignIn: () -> Unit, onSignOut: () -> Unit, onChanged: () -> Unit, onBack: () -> Unit,
) {
    var minutes by remember { mutableIntStateOf(IosStore.classMinutes) }
    var loud by remember { mutableStateOf(IosStore.loudAlarms) }
    var target by remember { mutableIntStateOf(IosStore.attTarget) }
    var theme by remember { mutableStateOf(IosStore.theme) }
    var hasLogin by remember { mutableStateOf(IosStore.loginId != null) }
    val alarmKit = IosAlarms.scheduler?.isAvailable() == true

    PlatformBack(onBack = onBack)
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Settings", style = MaterialTheme.typography.headlineSmall) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Group("Amizone") {
                Text(
                    if (signedIn) "Signed in." + (if (lastSync > 0) " Timetable read ${updatedText(lastSync)}." else "") else "Not signed in. Your own timers still work.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (signedIn) OutlinedButton(onClick = onSignOut) { Text("Sign out of Amizone") } else Button(onClick = onSignIn) { Text("Sign in to Amizone") }
                if (hasLogin) {
                    Text("Your login is saved on this iPhone (Keychain), so signing in again is one tap.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = { IosStore.forgetLogin(); hasLogin = false }) { Text("Forget saved login") }
                }
            }
            Group("Class reminders") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to "Off", 5 to "5m", 10 to "10m", 15 to "15m", 30 to "30m").forEach { (m, label) ->
                        FilterChip(minutes == m, { minutes = m; IosStore.classMinutes = m; onChanged() }, label = { Text(label) })
                    }
                }
                Text("How long before each class it reminds you.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Group("Alarms") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Ring like an alarm", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (alarmKit) "Reminders ring like the Clock app, even on silent, until you stop them."
                            else "Needs iOS 26, with alarms allowed for Clockdown in iPhone Settings. Until then reminders are notifications.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(loud && alarmKit, { loud = it; IosStore.loudAlarms = it; onChanged() }, enabled = alarmKit)
                }
            }
            Group("Attendance") {
                Text("Stay above", style = MaterialTheme.typography.labelLarge)
                TargetChips(target) { target = it; IosStore.attTarget = it; onChanged() }
            }
            Group("Theme") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(ThemeMode.SYSTEM to "Follow phone", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark").forEach { (v, label) ->
                        FilterChip(theme == v, { theme = v; IosStore.theme = v; ThemeMode.show(v) }, label = { Text(label) })
                    }
                }
            }
            Text("Clockdown for iPhone · test build", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}
