@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package com.rishabh.clockdown

import android.Manifest
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.ui.draw.rotate
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Face
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.rishabh.clockdown.ui.theme.ThemeMode
import com.rishabh.clockdown.ui.theme.set
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.material3.AssistChip
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.roundToInt

internal val zone: ZoneId get() = ZoneId.systemDefault()
internal fun Long.toLocal(): LocalDateTime = Instant.ofEpochMilli(this).atZone(zone).toLocalDateTime()

// The Home screen itself (and Event.subtitle) is in the shared module: HomeScreen.kt.

/**
 * [editEventId]: a Timer widget's own click landed us straight on that timer's editor.
 * [bindWidgetId]: "Create new timer" was tapped from an empty Timer widget; saving the new timer binds it to that
 * exact widget instead of asking "add to home screen?" (it's already going there).
 */
@Composable
fun App(editEventId: Int? = null, bindWidgetId: Int? = null, openAttendance: Boolean = false, openLms: Boolean = false, lmsCmid: Int? = null, openCommunity: Boolean = false) {
    val ctx = LocalContext.current
    val dao = remember { AppDb.get(ctx) }
    val scope = rememberCoroutineScope()
    val events by remember { dao.all() }.collectAsState(emptyList())
    // Re-evaluated periodically so past events drop off the lists while the app is open.
    val now by produceState(System.currentTimeMillis()) {
        while (true) { delay(15_000); value = System.currentTimeMillis() }
    }
    var tick by remember { mutableIntStateOf(0) } // bump to re-read connection state / last sync from prefs
    var syncing by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf<Event?>(null) } // kept after closing so the exit animation still has content
    var editorOpen by remember { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) } // saveable: changing the theme recreates the screen
    var holidaysOpen by remember { mutableStateOf(false) }
    var pinEvent by remember { mutableStateOf<Event?>(null) } // a timer that was just saved: offer to put it on the home screen
    var addWidgetOpen by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(if (openCommunity && CommunityAndroid.shown) 3 else if (openLms) 2 else if (openAttendance) 1 else 0) } // 0 = Home, 1 = Attendance, 2 = LMS, 3 = Community
    var campus by remember { mutableStateOf(with(CommunityAndroid) { ctx.communityCampus }) }
    var attSyncing by remember { mutableStateOf(false) }
    var lmsSyncing by remember { mutableStateOf(false) }
    var updatePrompt by remember { mutableStateOf<UpdateInfo?>(null) } // the "new version" dialog shown on app open
    var updateChecks by remember { mutableIntStateOf(0) }              // bumped after every finished update check
    // null while we check whether this is a first run; nothing is asked of the person until then.
    var onboarding by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) { onboarding = withContext(Dispatchers.IO) { Onboarding.needed(ctx) } }
    val connected = remember(tick) { ctx.amizoneConnected }

    // Manual = user pressed the sync button (always runs, always reports); otherwise skip if synced under a minute ago.
    fun sync(manual: Boolean) {
        if (!ctx.amizoneConnected || syncing) return
        if (!manual && System.currentTimeMillis() - ctx.prefs.getLong("lastSync", 0) < 60_000) return
        syncing = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                // Attendance follows the timetable (same sign-in, so a dead sign-in is found once and not twice).
                AmizoneSync.run(ctx, force = manual).also {
                    if (it == SyncResult.OK) AttendanceSync.run(ctx, minGapMs = if (manual) 0 else 60_000, force = manual)
                    // The LMS rides along too, but gently: on opening the app at most every 15 minutes (pull down on the LMS tab to force it).
                    // Its own session often outlives Amizone's, so it is tried even when Amizone's sign-in has lapsed.
                    if (it != SyncResult.NO_SESSION) LmsSync.run(ctx, force = manual, minGapMs = if (manual) 0 else 15 * 60_000L)
                }
            }
            syncing = false
            tick++
            if (manual) Toast.makeText(ctx, result.message, Toast.LENGTH_SHORT).show()
        }
    }
    // Pull-to-refresh on the Attendance screen: attendance only, always runs.
    fun refreshAttendance() {
        if (!ctx.amizoneConnected || attSyncing) return
        attSyncing = true
        scope.launch {
            val r = withContext(Dispatchers.IO) { AttendanceSync.run(ctx, force = true).also { ProfileSync.run(ctx, force = true) } }
            attSyncing = false
            tick++
            if (r == AttResult.FAILED) Toast.makeText(ctx, r.message, Toast.LENGTH_SHORT).show()
        }
    }
    // Pull-to-refresh on the LMS screen: the LMS only, always runs.
    fun refreshLms() {
        if (!ctx.amizoneConnected || lmsSyncing) return
        lmsSyncing = true
        scope.launch {
            val r = withContext(Dispatchers.IO) { LmsSync.run(ctx, force = true) }
            lmsSyncing = false
            tick++
            if (r != LmsResult.OK && r != LmsResult.UNREADABLE) Toast.makeText(ctx, r.message, Toast.LENGTH_SHORT).show()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        Battery.refresh(ctx) // remembers if the exemption is on, so losing it later can be reported
        tick++; sync(manual = false)
        // Cheap: never asks GitHub more than once a minute. An update we already know about is re-checked every time
        // (conditional), so a withdrawn release loses its badge.
        scope.launch {
            withContext(Dispatchers.IO) {
                UpdateChecker.check(ctx, if (UpdateChecker.available(ctx) != null) CheckMode.REVALIDATE else CheckMode.MANUAL)
            }
            if (UpdateChecker.available(ctx) == null) UpdateNotice.cancel(ctx)
            tick++; updateChecks++
        }
    }
    // Offer a newer version, only once a check has finished (so a withdrawn release is never offered) and the welcome flow is over.
    // Every time the app is opened while a newer version exists; "Later" only closes it until the next time. Other dialogs
    // (battery) come up after this one, so they sit on top of it and it is there as soon as they are closed.
    LaunchedEffect(onboarding, updateChecks) {
        if (onboarding != false || updatePrompt != null) return@LaunchedEffect
        updatePrompt = UpdateChecker.available(ctx)
    }
    updatePrompt?.let { UpdateDialog(it) { updatePrompt = null; tick++ } }
    val updateReady = remember(tick) { UpdateChecker.available(ctx) != null }

    var batteryDialog by remember { mutableStateOf(false) }
    val askBatteryOnce = { if (Battery.shouldAskNow(ctx)) batteryDialog = true }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { askBatteryOnce() }
    LaunchedEffect(onboarding) {
        if (onboarding != false) return@LaunchedEffect // permission prompts wait until the welcome flow is done
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS) else askBatteryOnce()
        withContext(Dispatchers.IO) { Widgets.publishPreviews(ctx) }
    }
    if (batteryDialog) BatteryDialog { batteryDialog = false; tick++ }
    pinEvent?.let { AddTimerWidgetDialog(it) { pinEvent = null } }
    if (addWidgetOpen) AddWidgetDialog { addWidgetOpen = false }

    fun openEditor(e: Event) { editor = e; editorOpen = true }

    var pendingBind by remember { mutableStateOf(bindWidgetId) }
    var openedDeepLink by remember { mutableStateOf(false) }
    LaunchedEffect(editEventId, events) {
        if (editEventId != null && !openedDeepLink) {
            events.firstOrNull { it.id == editEventId }?.let { openEditor(it); openedDeepLink = true }
        }
    }
    LaunchedEffect(pendingBind) {
        if (pendingBind != null && editor == null) {
            val start = LocalDateTime.now().plusHours(2).truncatedTo(java.time.temporal.ChronoUnit.HOURS)
            openEditor(Event(name = "", startMillis = start.atZone(zone).toInstant().toEpochMilli()))
        }
    }

    // Surface (not a bare Box) so text defaults to onBackground instead of black.
    val batteryRevoked = remember(tick) { Battery.revoked(ctx) }
    val unconfirmedSince = remember(tick) { ctx.unconfirmedSince }
    val expired = remember(tick) { ctx.sessionExpired }
    val attendance = remember(tick) { AttendanceStore.load(ctx) }
    val attFailure = remember(tick) { ctx.attFailure }
    val lms = remember(tick) { LmsStore.load(ctx) }
    val holidays = remember(tick) { HolidayStore.load(ctx) }
    val profile = remember(tick) { ProfileStore.load(ctx) }
    val lmsProblem = remember(tick) { ctx.lmsFailure }
    BackHandler(enabled = tab != 0) { tab = 0 } // the Attendance screens inside close first, then this goes back to Home
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Box {
      Column(Modifier.fillMaxSize()) { Box(Modifier.weight(1f)) {
        CompositionLocalProvider(LocalUnconfirmed provides (unconfirmedSince != null), LocalAttendance provides attendance) { if (tab == 3) { if (CommunityAndroid.shown) CommunityTab(
            campus ?: profile?.campusId, onCampus = { campus = it; with(CommunityAndroid) { ctx.communityCampus = it } }, debug = BuildConfig.DEBUG,
            onAdd = { openEditor(it.toTimer()) }, onLoaded = { CommunityAndroid.markSeen(ctx, it) },
            // ponytail: made-up events until the Firebase project exists (debug builds only), so the screen can be tried
            load = if (Community.PROJECT == "FILL_ME") ({ Demo.community() }) else ({ Community.fetch() }),
            chat = { if (Community.PROJECT == "FILL_ME") Demo.chat(it) else emptyList() },
        ) else CommunityComingSoon() } else if (tab == 2) LmsTab(
            snap = lms, connected = connected, expired = expired, failure = lmsProblem, refreshing = lmsSyncing || syncing,
            onRefresh = ::refreshLms, onReconnect = { ctx.startActivity(Intent(ctx, LoginActivity::class.java)) }, onChanged = { tick++ }, openCmid = lmsCmid, actions = remember { AndroidLmsActions(ctx) },
        ) else if (tab == 1) AttendanceTab(
            snap = attendance, events = events, connected = connected, expired = expired, failure = attFailure, refreshing = attSyncing,
            onRefresh = ::refreshAttendance, onReconnect = { ctx.startActivity(Intent(ctx, LoginActivity::class.java)) },
            settings = tick.let { ctx.attSettings }, // read again after a change (tick)
            onTarget = { ctx.prefs.edit().putInt("attTarget", it).apply(); tick++; kotlin.concurrent.thread { Scheduler.refreshWidget(ctx) } },
            profile = profile, onAddTimer = ::openEditor,
        ) else HomeScreen(
            events = events, now = now, connected = connected, syncing = syncing,
            expired = expired, unconfirmedSince = unconfirmedSince,
            attendance = attendance, attFailure = attFailure, onAttendance = { tab = 1 },
            holidays = holidays, onHolidays = { holidaysOpen = true },
            battery = if (batteryRevoked) ({ BatteryWarning({ ctx.startActivity(Battery.requestIntent(ctx)) }, { Battery.dismissWarning(ctx); tick++ }) }) else null,
            movedToPlay = if (BuildConfig.SELF_UPDATE) ({ MovedToPlayCard() }) else null, // GitHub build only
            classExtra = { ClassPhotoButton(it) },
            onTheme = { ThemeMode.set(ctx, it) },
            attSettings = tick.let { ctx.attSettings },
            onSignIn = { ctx.startActivity(Intent(ctx, LoginActivity::class.java)) },
            onSync = { sync(manual = true) },
            onSettings = { settingsOpen = true },
            onAddWidget = { addWidgetOpen = true },
            updateReady = updateReady,
            onNew = {
                // Default: the top of the hour after next, in local time (not UTC, which is off by 30 min in India).
                val start = LocalDateTime.now().plusHours(2).truncatedTo(java.time.temporal.ChronoUnit.HOURS)
                openEditor(Event(name = "", startMillis = start.atZone(zone).toInstant().toEpochMilli()))
            },
            onEdit = ::openEditor,
        ) }
      }
        com.rishabh.clockdown.ui.theme.ClockdownTheme(darkTheme = (tab == 3 && CommunityAndroid.shown) || MaterialTheme.colorScheme.background.luminance() < 0.5f) { // dark under Community, which is always dark
            NavigationBar {
                NavigationBarItem(tab == 0, { tab = 0 }, icon = { Icon(Icons.Filled.Home, contentDescription = null) }, label = { Text("Home") })
                NavigationBarItem(tab == 1, { tab = 1 }, icon = { Icon(Icons.Filled.CheckCircle, contentDescription = null) }, label = { Text("Attendance") })
                NavigationBarItem(tab == 2, { tab = 2 }, icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null) }, label = { Text("LMS") })
                NavigationBarItem(tab == 3, { tab = 3 }, icon = { Icon(Icons.Filled.Face, contentDescription = null) }, label = { Text("Community") })
            }
        }
      }

        // Fade content out under the status bar so the clock and icons stay readable while scrolling.
        // Community is always dark, so there the fade is dark and the status bar icons light.
        val barBg = if (tab == 3 && CommunityAndroid.shown) androidx.compose.ui.graphics.Color(0xFF0F0F12) else MaterialTheme.colorScheme.background
        val view = androidx.compose.ui.platform.LocalView.current
        androidx.compose.runtime.SideEffect {
            (view.context as? android.app.Activity)?.window?.let { w ->
                androidx.core.view.WindowCompat.getInsetsController(w, view).run {
                isAppearanceLightStatusBars = barBg.luminance() > 0.5f
                isAppearanceLightNavigationBars = barBg.luminance() > 0.5f
                }
            }
        }
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth()
                .height(WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 20.dp)
                .background(
                    Brush.verticalGradient(
                        0f to barBg,
                        0.65f to barBg, // solid behind the clock and icons
                        1f to Color.Transparent,
                    ),
                ),
        )

        if (onboarding == true) {
            OnboardingScreen(
                connected = connected,
                onSignIn = { ctx.startActivity(Intent(ctx, LoginActivity::class.java)) },
                onDone = { Onboarding.finish(ctx); onboarding = false; sync(manual = false) },
            )
        }

        val spatial = spring<androidx.compose.ui.unit.IntOffset>(dampingRatio = 0.85f, stiffness = 380f)
        AnimatedVisibility(
            editorOpen,
            enter = slideInVertically(spring(dampingRatio = 0.85f, stiffness = 380f)) { it / 3 } + fadeIn(),
            exit = slideOutVertically(spring(stiffness = 500f)) { it / 3 } + fadeOut(),
        ) {
            editor?.let { e ->
                EditScreen(
                    event = e,
                    onClose = { editorOpen = false; pendingBind = null },
                    onSave = { saved ->
                        editorOpen = false
                        val bindTo = pendingBind
                        pendingBind = null
                        scope.launch(Dispatchers.IO) {
                            // The time or alarm may have changed: drop the old alarms first, rescheduleAll sets the new ones.
                            if (saved.id != 0) Scheduler.cancel(ctx, saved.id)
                            val row = dao.upsert(saved) // the new id for an insert, -1 for an update
                            Scheduler.rescheduleAll(ctx)
                            when {
                                // This editor only opened to fill an empty widget: bind it, no need to also ask.
                                bindTo != null && saved.id == 0 && row > 0 ->
                                    WidgetPrefs.set(ctx, bindTo, WidgetPrefs.TIMER_EVENT + row, saved.title()).also { Scheduler.refreshWidget(ctx) }
                                // Only new timers ask; an edited one has its own "Add to home screen" button in the editor.
                                saved.id == 0 && row > 0 -> withContext(Dispatchers.Main) { pinEvent = saved.copy(id = row.toInt()) }
                            }
                        }
                    },
                    onAddToHome = { pinEvent = it },
                    initialWidgetStyle = (WidgetStyle.of(e.widgetStyle) ?: WidgetStyle.CARD).id,
                    widgetSection = { preview, set -> AndroidWidgetStyleSection(preview, set) },
                    onDelete = if (e.id == 0) null else {
                        {
                            editorOpen = false
                            scope.launch(Dispatchers.IO) { Scheduler.cancel(ctx, e.id); dao.delete(e); Scheduler.rescheduleAll(ctx) }
                        }
                    },
                )
            }
        }

        AnimatedVisibility(
            holidaysOpen,
            enter = slideInHorizontally(spatial) { it } + fadeIn(),
            exit = slideOutHorizontally(spatial) { it } + fadeOut(),
        ) {
            HolidaysScreen(holidays, remember(tick) { HolidayStore.updatedAt(ctx) }, onBack = { holidaysOpen = false })
        }

        AnimatedVisibility(
            settingsOpen,
            enter = slideInHorizontally(spatial) { it } + fadeIn(),
            exit = slideOutHorizontally(spatial) { it } + fadeOut(),
        ) {
            val lastSync = remember(tick) { ctx.prefs.getLong("lastSync", 0) }
            SettingsScreen(
                connected = connected,
                lastSync = lastSync,
                onBack = { settingsOpen = false; tick++ }, // tick: re-read the update badge
                expired = expired,
                onConnect = { ctx.startActivity(Intent(ctx, LoginActivity::class.java)) },
                onDisconnect = {
                    AmizoneSync.wipeWebView(ctx) // the browser's own cookies, storage and cache (main thread)
                    scope.launch(Dispatchers.IO) { AmizoneSync.signOut(ctx); withContext(Dispatchers.Main) { tick++ } }
                },
            )
        }
    } }
}
