package com.rishabh.clockdown

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.rishabh.clockdown.ui.theme.ThemeMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import platform.Foundation.NSDate
import platform.WebKit.WKWebsiteDataStore

/**
 * The iPhone app with real data: timers saved on the phone, and the timetable, holidays, attendance and LMS from Amizone
 * once signed in. Every screen is shared with Android; only this wiring is the iPhone's own.
 */
@Composable
fun IosApp(startTab: Int = 0, openSignIn: Boolean = false, openSettings: Boolean = false) {
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(startTab.coerceIn(0, if (IosCommunity.shown) 3 else 2)) }
    var campus by remember { mutableStateOf(IosStore.communityCampus) }
    var profile by remember { mutableStateOf(IosStore.profile) }
    var events by remember { mutableStateOf(IosStore.events()) }
    var attendance by remember { mutableStateOf(IosStore.attendance()) }
    var holidays by remember { mutableStateOf(IosStore.holidays()) }
    var lms by remember { mutableStateOf(IosLms.load()) }
    var cookies by remember { mutableStateOf(IosStore.cookies) }
    var expired by remember { mutableStateOf(IosStore.expired) }
    var lastSync by remember { mutableStateOf(IosStore.lastSync) }
    var failed by remember { mutableStateOf(false) }
    var attFailure by remember { mutableStateOf<String?>(null) }
    var lmsFailure by remember { mutableStateOf<String?>(null) }
    var syncing by remember { mutableStateOf(false) }
    var lmsSyncing by remember { mutableStateOf(false) }
    var target by remember { mutableIntStateOf(IosStore.attTarget) }
    var green by remember { mutableIntStateOf(IosStore.attGreen) }
    var yellow by remember { mutableIntStateOf(IosStore.attYellow) }
    var signIn by remember { mutableStateOf(openSignIn) }
    var settings by remember { mutableStateOf(openSettings) }
    var editing by remember { mutableStateOf<Event?>(null) }
    var lmsPage by remember { mutableStateOf<String?>(null) }
    var holidaysOpen by remember { mutableStateOf(false) }
    var demo by remember { mutableStateOf(false) } // "See a demo": made-up data, for App Store review and the curious
    var lmsOpen by remember { mutableStateOf<Int?>(null) } // an assignment a notification asked for
    var lmsKey by remember { mutableIntStateOf(0) } // bumped to open the LMS tab afresh on it
    val ua = { IosStore.userAgent ?: IosAmizone.FALLBACK_UA }
    // Ticks so countdowns move and past timers drop off while the app is open (as on Android).
    val now by produceState(nowMillis()) { while (true) { delay(15_000); value = nowMillis() } }

    fun reload() {
        events = IosStore.events(); attendance = IosStore.attendance(); holidays = IosStore.holidays(); lms = IosLms.load()
        cookies = IosStore.cookies; expired = IosStore.expired; lastSync = IosStore.lastSync; target = IosStore.attTarget
        green = IosStore.attGreen; yellow = IosStore.attYellow; profile = IosStore.profile
        ClassDefaults.update(IosStore.classColor, IosStore.classProgress)
        IosReminders.reschedule(events)
    }

    fun lmsWord(r: LmsResult) = when (r) { LmsResult.OK -> null; LmsResult.NO_LMS -> "nolms"; LmsResult.EXPIRED, LmsResult.NO_SESSION -> "signin"; LmsResult.UNREADABLE -> "format"; LmsResult.FAILED -> "network" }

    fun syncLms() {
        if (cookies == null || lmsSyncing) return
        lmsSyncing = true
        scope.launch { lmsFailure = lmsWord(IosLms.sync(ua())); reload(); lmsSyncing = false }
    }

    fun sync() {
        if (cookies == null || syncing) return
        syncing = true
        scope.launch {
            val out = IosSync.run(ua())
            when (out?.result) {
                IosSyncResult.OK -> { failed = false; attFailure = out.attFailure }
                IosSyncResult.SIGNED_OUT -> if (IosStore.loginId != null) signIn = true // a saved login: straight back to a one-tap sign-in
                null, IosSyncResult.NO_SESSION -> Unit
                else -> failed = true
            }
            reload()
            syncing = false
            if (out?.result == IosSyncResult.OK) syncLms()
        }
    }

    LaunchedEffect(Unit) { ThemeMode.show(IosStore.theme); IosReminders.askPermission(); reload(); sync() }

    // A tapped notification: Attendance for attendance news, the assignment for a deadline reminder, Home otherwise.
    LaunchedEffect(IosOpen.target) {
        val t = IosOpen.target ?: return@LaunchedEffect
        IosOpen.target = null
        settings = false; editing = null; lmsPage = null; holidaysOpen = false
        when {
            t == "att" -> tab = 1
            t == "community" && IosCommunity.shown -> tab = 3
            t.startsWith("lms:") -> { lmsOpen = t.substringAfter(':').toIntOrNull(); lmsKey++; tab = 2 }
            else -> tab = 0
        }
    }

    if (demo) { DemoApp(onExit = { demo = false }, community = IosCommunity.shown); return }

    val connected = cookies != null
    val attSettings = AttSettings(target, green, yellow)
    val actions = remember { IosLmsActions(ua, openWeb = { lmsPage = it }, onChanged = { lms = IosLms.load() }) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    CompositionLocalProvider(LocalUnconfirmed provides (connected && (expired || failed)), LocalAttendance provides attendance) {
                        when (tab) {
                            3 -> CommunityTab(
                                campus ?: profile?.campusId, onCampus = { campus = it; IosStore.communityCampus = it }, debug = IosCommunity.debug,
                                onAdd = { editing = it.toTimer() }, onLoaded = { IosCommunity.markSeen(it) },
                                access = IosChat.access,
                            )
                            1 -> AttendanceTab(
                                attendance, events, connected, expired, attFailure, refreshing = syncing,
                                onRefresh = ::sync, onReconnect = { signIn = true }, settings = attSettings,
                                onTarget = { target = it; IosStore.attTarget = it },
                                profile = profile, onAddTimer = { editing = it },
                            )
                            2 -> key(lmsKey) {
                                LmsTab(
                                    lms, connected, expired, lmsFailure, refreshing = lmsSyncing || syncing,
                                    onRefresh = ::syncLms, onReconnect = { signIn = true }, onChanged = { lms = IosLms.load() }, openCmid = lmsOpen, actions = actions,
                                )
                            }
                            else -> HomeScreen(
                                events = events, now = now, connected = connected, syncing = syncing, updateReady = false,
                                expired = connected && expired, unconfirmedSince = if (connected && (expired || failed)) lastSync else null,
                                onSignIn = { signIn = true },
                                attendance = attendance, attFailure = attFailure, attSettings = attSettings, onAttendance = { tab = 1 },
                                holidays = holidays, onHolidays = { holidaysOpen = true },
                                onSync = ::sync, onSettings = { settings = true }, onAddWidget = null,
                                onNew = { editing = Event(name = "", startMillis = nowMillis() + 2 * 3_600_000L) },
                                onEdit = { editing = it }, onTheme = { ThemeMode.show(it); IosStore.theme = it },
                            )
                        }
                    }
                }
                NavigationBar {
                    NavigationBarItem(tab == 0, { tab = 0 }, icon = { Icon(Icons.Filled.Home, contentDescription = null) }, label = { Text("Home") })
                    NavigationBarItem(tab == 1, { tab = 1 }, icon = { Icon(Icons.Filled.CheckCircle, contentDescription = null) }, label = { Text("Attendance") })
                    NavigationBarItem(tab == 2, { tab = 2 }, icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null) }, label = { Text("LMS") })
                    if (IosCommunity.shown) NavigationBarItem(tab == 3, { tab = 3 }, icon = { Icon(Icons.Filled.Face, contentDescription = null) }, label = { Text("Community") })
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

            if (settings) IosSettings(
                signedIn = connected, lastSync = lastSync,
                onSignIn = { settings = false; signIn = true },
                onSignOut = {
                    IosStore.signOut(); IosLms.clear()
                    // Forget the web view's Amizone sign-in too, so the next sign-in starts fresh.
                    WKWebsiteDataStore.defaultDataStore().removeDataOfTypes(WKWebsiteDataStore.allWebsiteDataTypes(), NSDate(timeIntervalSinceReferenceDate = -1e9)) {}
                    reload()
                },
                onChanged = ::reload,
                onBack = { settings = false; reload() },
                onDemo = { settings = false; demo = true },
            )

            if (holidaysOpen) HolidaysScreen(holidays, lastSync) { holidaysOpen = false }

            lmsPage?.let { url -> IosLmsWeb(url) { lmsPage = null; syncLms() } }

            if (signIn) IosSignIn(
                onSignedIn = { jar, agent ->
                    IosStore.cookies = jar; IosStore.userAgent = agent; IosStore.expired = false
                    signIn = false; reload(); sync()
                },
                onClose = { signIn = false },
                onDemo = { signIn = false; demo = true },
            )
        }
    }
}

/**
 * One Amizone refresh, for the app and for background refresh: the timetable, then attendance (with its alerts), then the
 * reminders set again. Null when one is already running.
 */
object IosSync {
    class Outcome(val result: IosSyncResult, val attFailure: String?)

    private var running = false

    suspend fun run(ua: String, manual: Boolean = false): Outcome? {
        val jar = IosStore.cookies ?: return Outcome(IosSyncResult.NO_SESSION, null)
        if (running) return null
        running = true
        try {
            val (result, renewed) = IosAmizone.syncTimetable(jar, ua)
            IosStore.cookies = renewed
            var attFailure: String? = null
            when (result) {
                IosSyncResult.OK -> {
                    IosStore.expired = false; IosStore.lastSync = nowMillis()
                    val old = IosStore.attendance()
                    attFailure = when (IosAmizone.syncAttendance(renewed, ua)) { IosSyncResult.OK -> null; IosSyncResult.NEW_SEMESTER -> "newsem"; else -> "network" }
                    if (attFailure == null) IosReminders.attendanceChanged(old, IosStore.attendance())
                    IosProfile.sync(renewed, ua, force = manual)
                }
                IosSyncResult.SIGNED_OUT -> IosStore.expired = true
                else -> Unit
            }
            IosReminders.reschedule(IosStore.events())
            return Outcome(result, attFailure)
        } finally { running = false }
    }
}
