package com.rishabh.clockdown

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rishabh.clockdown.ui.theme.ThemeMode
import kotlinx.coroutines.launch
import platform.Foundation.NSDate
import platform.WebKit.WKWebsiteDataStore

/**
 * The iPhone app with real data: timers saved on the phone, and the timetable, holidays and attendance from Amizone once
 * signed in. The LMS tab comes next. Shares every screen with Android; only this wiring is the iPhone's own.
 */
@Composable
fun IosApp(startTab: Int = 0, openSignIn: Boolean = false) {
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(startTab.coerceIn(0, 3)) }
    var events by remember { mutableStateOf(IosStore.events()) }
    var attendance by remember { mutableStateOf(IosStore.attendance()) }
    var holidays by remember { mutableStateOf(IosStore.holidays()) }
    var cookies by remember { mutableStateOf(IosStore.cookies) }
    var expired by remember { mutableStateOf(IosStore.expired) }
    var lastSync by remember { mutableStateOf(IosStore.lastSync) }
    var failed by remember { mutableStateOf(false) }
    var attFailure by remember { mutableStateOf<String?>(null) }
    var syncing by remember { mutableStateOf(false) }
    var target by remember { mutableIntStateOf(IosStore.attTarget) }
    var signIn by remember { mutableStateOf(openSignIn) }
    var settings by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Event?>(null) }

    fun reload() {
        events = IosStore.events(); attendance = IosStore.attendance(); holidays = IosStore.holidays()
        cookies = IosStore.cookies; expired = IosStore.expired; lastSync = IosStore.lastSync
        IosReminders.reschedule(events)
    }

    fun sync() {
        val jar = cookies ?: return
        if (syncing) return
        syncing = true
        scope.launch {
            val ua = IosStore.userAgent ?: IosAmizone.FALLBACK_UA
            val (result, renewed) = IosAmizone.syncTimetable(jar, ua)
            IosStore.cookies = renewed
            when (result) {
                IosSyncResult.OK -> {
                    IosStore.expired = false; IosStore.lastSync = nowMillis(); failed = false
                    attFailure = when (IosAmizone.syncAttendance(renewed, ua)) { IosSyncResult.OK -> null; IosSyncResult.SIGNED_OUT -> null; else -> "network" }
                }
                IosSyncResult.SIGNED_OUT -> IosStore.expired = true
                else -> failed = true
            }
            reload()
            syncing = false
        }
    }

    LaunchedEffect(Unit) { IosReminders.askPermission(); reload(); sync() }

    val connected = cookies != null
    val attSettings = AttSettings(target, 85, 75)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    CompositionLocalProvider(LocalUnconfirmed provides (connected && (expired || failed)), LocalAttendance provides attendance) {
                        when (tab) {
                            1 -> AttendanceTab(
                                attendance, events, connected, expired, attFailure, refreshing = syncing,
                                onRefresh = ::sync, onReconnect = { signIn = true }, settings = attSettings,
                                onTarget = { target = it; IosStore.attTarget = it },
                            )
                            2 -> ComingSoon("📚", "LMS on iPhone is next", "Your courses, files and assignments come in the next build.")
                            3 -> CommunityTab()
                            else -> HomeScreen(
                                events = events, now = nowMillis(), connected = connected, syncing = syncing, updateReady = false,
                                expired = connected && expired, unconfirmedSince = if (connected && (expired || failed)) lastSync else null,
                                onSignIn = { signIn = true },
                                attendance = attendance, attFailure = attFailure, attSettings = attSettings, onAttendance = { tab = 1 },
                                holidays = holidays, onHolidays = {},
                                onSync = ::sync, onSettings = { settings = true }, onAddWidget = null,
                                onNew = { editing = Event(name = "", startMillis = nowMillis() + 2 * 3_600_000L) },
                                onEdit = { editing = it }, onTheme = { ThemeMode.show(it) },
                            )
                        }
                    }
                }
                NavigationBar {
                    NavigationBarItem(tab == 0, { tab = 0 }, icon = { Icon(Icons.Filled.Home, contentDescription = null) }, label = { Text("Home") })
                    NavigationBarItem(tab == 1, { tab = 1 }, icon = { Icon(Icons.Filled.CheckCircle, contentDescription = null) }, label = { Text("Attendance") })
                    NavigationBarItem(tab == 2, { tab = 2 }, icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null) }, label = { Text("LMS") })
                    NavigationBarItem(tab == 3, { tab = 3 }, icon = { Icon(Icons.Filled.Face, contentDescription = null) }, label = { Text("Community") })
                }
            }

            editing?.let { e ->
                EditScreen(
                    event = e,
                    onClose = { editing = null },
                    onSave = { saved ->
                        val all = IosStore.events()
                        val id = if (saved.id != 0) saved.id else (all.filter { it.source == MANUAL }.maxOfOrNull { it.id } ?: 0) + 1
                        IosStore.saveEvents(all.filter { it.id != id } + saved.copy(id = id))
                        editing = null; reload()
                    },
                    onDelete = if (e.id == 0) null else ({ IosStore.saveEvents(IosStore.events().filter { it.id != e.id }); editing = null; reload() }),
                )
            }

            if (signIn) IosSignIn(
                onSignedIn = { jar, ua ->
                    IosStore.cookies = jar; IosStore.userAgent = ua; IosStore.expired = false
                    signIn = false; reload(); sync()
                },
                onClose = { signIn = false },
            )

            if (settings) AlertDialog(
                onDismissRequest = { settings = false },
                title = { Text("Clockdown for iPhone") },
                text = {
                    Text(
                        if (connected) "Signed in to Amizone." + (if (lastSync > 0) " Timetable read ${updatedText(lastSync)}." else "")
                        else "Not signed in to Amizone. Your timers still work.",
                    )
                },
                confirmButton = {
                    if (connected) TextButton(onClick = {
                        IosStore.signOut()
                        // Forget the web view's Amizone sign-in too, so the next sign-in starts fresh.
                        WKWebsiteDataStore.defaultDataStore().removeDataOfTypes(WKWebsiteDataStore.allWebsiteDataTypes(), NSDate(timeIntervalSinceReferenceDate = -1e9)) {}
                        settings = false; reload()
                    }) { Text("Sign out of Amizone") }
                    else TextButton(onClick = { settings = false; signIn = true }) { Text("Sign in to Amizone") }
                },
                dismissButton = { TextButton(onClick = { settings = false }) { Text("Close") } },
            )
        }
    }
}

@Composable
private fun ComingSoon(emoji: String, title: String, body: String) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(emoji, fontSize = 56.sp)
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 12.dp), textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp), textAlign = TextAlign.Center)
    }
}
