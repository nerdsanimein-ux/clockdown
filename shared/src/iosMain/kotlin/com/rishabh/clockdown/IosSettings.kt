@file:OptIn(ExperimentalMaterial3Api::class, kotlinx.cinterop.ExperimentalForeignApi::class)

package com.rishabh.clockdown

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.rishabh.clockdown.ui.theme.ThemeMode
import kotlinx.coroutines.delay
import platform.AVFAudio.AVAudioPlayer
import platform.Foundation.NSBundle

/** The iPhone's own Settings: the same choices as Android's, minus the ones that are Android-only (battery, widgets for now). */
@Composable
fun IosSettings(
    signedIn: Boolean, lastSync: Long, onSignIn: () -> Unit, onSignOut: () -> Unit, onChanged: () -> Unit, onBack: () -> Unit, onDemo: () -> Unit,
) {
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
                if (signedIn) OutlinedButton(onClick = onSignOut) { Text("Sign out of Amizone") } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onSignIn) { Text("Sign in to Amizone") }
                    OutlinedButton(onClick = onDemo) { Text("See a demo") }
                }
                if (hasLogin) {
                    Note("Your login is saved on this iPhone (Keychain), so signing in again is one tap.")
                    OutlinedButton(onClick = { IosStore.forgetLogin(); hasLogin = false }) { Text("Forget saved login") }
                }
            }
            Group("LMS") {
                var on by remember { mutableStateOf(IosStore.lmsReminders) }
                Switched(
                    "Deadline reminders",
                    "A notification 24 hours and 3 hours before an assignment is due, only for ones Moodle hasn't marked as submitted.", on,
                ) { on = it; IosStore.lmsReminders = it; onChanged() }
            }
            Group("Theme") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(ThemeMode.SYSTEM to "Follow phone", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark").forEach { (v, label) ->
                        FilterChip(theme == v, { theme = v; IosStore.theme = v; ThemeMode.show(v) }, label = { Text(label) })
                    }
                }
            }
            Group("Class timers") {
                var colour by remember { mutableStateOf(IosStore.classColor) }
                var progress by remember { mutableStateOf(IosStore.classProgress) }
                Note("How every class looks on Home.")
                Text("Colour", style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(colour == null, { colour = null; IosStore.classColor = null; onChanged() }, label = { Text("Automatic") })
                    repeat(PALETTE_SIZE) { i ->
                        val c = paletteColor(i)
                        Box(Modifier.size(36.dp).clip(CircleShape).background(c).clickable { colour = i; IosStore.classColor = i; onChanged() }, contentAlignment = Alignment.Center) {
                            if (colour == i) Icon(Icons.Filled.Check, contentDescription = "Selected", tint = Color(onColor(c.toArgb())), modifier = Modifier.size(20.dp))
                        }
                    }
                }
                Text("Progress", style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf<Pair<Int?, String>>(null to "Automatic", 0 to "Ring", 1 to "Dots", 2 to "Bars", 3 to "None").forEach { (v, label) ->
                        FilterChip(progress == v, { progress = v; IosStore.classProgress = v; onChanged() }, label = { Text(label) })
                    }
                }
            }
            Group("Class alarms") {
                var on by remember { mutableStateOf(IosStore.classAlarms) }
                var minutes by remember { mutableStateOf(IosStore.classMinutes.takeIf { it > 0 }?.toString() ?: "10") }
                Switched("Alarms for classes", null, on) { on = it; IosStore.classAlarms = it; onChanged() }
                OutlinedTextField(
                    minutes,
                    { text ->
                        minutes = text.filter(Char::isDigit).take(3)
                        minutes.toIntOrNull()?.takeIf { it > 0 }?.let { IosStore.classMinutes = it; onChanged() }
                    },
                    label = { Text("Minutes before class") }, singleLine = true, enabled = on,
                    shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Switched(
                    "Ring like an alarm",
                    if (alarmKit) "Class and timer reminders ring like the Clock app, even on silent, until you stop them."
                    else "Needs iOS 26, with alarms allowed for Clockdown in iPhone Settings. Until then reminders are notifications.",
                    loud && alarmKit, enabled = alarmKit,
                ) { loud = it; IosStore.loudAlarms = it; onChanged() }
                IosAlarms.scheduler?.let { s ->
                    var status by remember { mutableStateOf(s.status()) }
                    var tested by remember { mutableIntStateOf(0) }
                    LaunchedEffect(tested) { if (tested > 0) { delay(2_000); status = s.status() } }
                    OutlinedButton(onClick = {
                        s.schedule("test", "Clockdown test alarm", (nowMillis() + 60_000) / 1000.0, IosStore.alertSoundFile); tested++
                    }) { Text("Test: ring in 1 minute") }
                    Note(status)
                }
            }
            Group("Alert sound") {
                var sound by remember { mutableStateOf(IosStore.alertSound) }
                DisposableEffect(Unit) { onDispose { SoundPreview.stop() } }
                Note("Class and timer reminders play this sound. On silent, iPhone shows the notification without it; \"Ring like an alarm\" rings even on silent.")
                ALERT_SOUNDS.forEach { id ->
                    val pick = { sound = id; IosStore.alertSound = id; SoundPreview.play(id); onChanged() }
                    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = pick), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(sound == id, pick)
                        Text(id.replaceFirstChar { it.uppercase() }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        IconButton(onClick = { SoundPreview.play(id) }) { Icon(Icons.Filled.PlayArrow, contentDescription = "Play ${id.replaceFirstChar { it.uppercase() }}") }
                    }
                }
            }
            Group("Attendance") {
                var green by remember { mutableStateOf(IosStore.attGreen.toString()) }
                var yellow by remember { mutableStateOf(IosStore.attYellow.toString()) }
                var marks by remember { mutableStateOf(IosStore.attNotifyMarks) }
                var drops by remember { mutableStateOf(IosStore.attNotifyZone) }
                var dontSkip by remember { mutableStateOf(IosStore.attNotifyDontSkip) }
                fun save(gText: String, yText: String) {
                    val g = gText.toIntOrNull() ?: return
                    val y = yText.toIntOrNull() ?: return
                    if (g in 2..99 && y in 1 until g) { IosStore.attGreen = g; IosStore.attYellow = y; onChanged() }
                }
                val valid = green.toIntOrNull()?.let { g -> g in 2..99 && yellow.toIntOrNull()?.let { it in 1 until g } == true } == true
                Text("Stay above", style = MaterialTheme.typography.titleSmall)
                Note("Every \"attend the next\" and \"you can miss\" number is worked out against this. Amizone's minimum is 75%.")
                TargetChips(target) { target = it; IosStore.attTarget = it; onChanged() }
                Text("Colours", style = MaterialTheme.typography.titleSmall)
                Note("As on Amizone's own chart: green is above 85%, yellow is 75% to 85%, red is below 75%. Change the lines here if you like.")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        green, { green = it.filter(Char::isDigit).take(2); save(green, yellow) }, label = { Text("Green above %") }, singleLine = true,
                        shape = MaterialTheme.shapes.large, modifier = Modifier.weight(1f), isError = !valid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    OutlinedTextField(
                        yellow, { yellow = it.filter(Char::isDigit).take(2); save(green, yellow) }, label = { Text("Yellow from %") }, singleLine = true,
                        shape = MaterialTheme.shapes.large, modifier = Modifier.weight(1f), isError = !valid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
                if (!valid) Text("Both must be between 1 and 99, and yellow lower than green. The last valid numbers are in use.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                Text("Alerts", style = MaterialTheme.typography.titleSmall)
                Switched("Tell me when attendance is marked", null, marks) { marks = it; IosStore.attNotifyMarks = it }
                Switched("Tell me when a subject drops to yellow or red", null, drops) { drops = it; IosStore.attNotifyZone = it }
                Switched("\"Don't skip\" before yellow and red classes", "Sent when the class alarm would go off, for a subject you're at risk in. Needs class alarms on.", dontSkip) {
                    dontSkip = it; IosStore.attNotifyDontSkip = it; onChanged()
                }
                Note("Attendance is refreshed when you open the app, when you pull down on the Attendance tab, and now and then in the background when iOS allows it. It stays on this iPhone.")
            }
            Text(
                "Clockdown ${NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") ?: ""}. Not affiliated with Amity University: " +
                    "Clockdown signs in to Amizone with your own login, and your data stays on this iPhone.",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp),
            )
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

@Composable
private fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Switched(title: String, note: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (note != null) Note(note)
        }
        Switch(checked, onChange, enabled = enabled)
    }
}

/** Plays an alert sound once, for choosing one in Settings. */
private object SoundPreview {
    private var player: AVAudioPlayer? = null // kept, or it stops as soon as it's collected

    fun play(id: String) {
        stop()
        val url = NSBundle.mainBundle.URLForResource("alarm_$id", withExtension = "wav") ?: return
        player = AVAudioPlayer(contentsOfURL = url, error = null).also { it.play() }
    }

    fun stop() { player?.stop(); player = null }
}
