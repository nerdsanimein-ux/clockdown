@file:OptIn(ExperimentalLayoutApi::class, kotlin.time.ExperimentalTime::class)

package com.rishabh.clockdown

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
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
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rishabh.clockdown.ui.theme.ThemeMode
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import kotlinx.datetime.todayIn

/** True while the class timetable on screen could not be confirmed by the latest sync (see AmizoneSync). */
val LocalUnconfirmed = staticCompositionLocalOf { false }

/** Whatever the phone adds under a class that is on right now (Android: the class-photo button). */
val LocalClassExtra = staticCompositionLocalOf<@Composable (Event) -> Unit> { {} }

private fun shortLeft(ms: Long) = leftText(ms).removeSuffix(" left")
private fun dayText(millis: Long) = formatPattern("EEE d MMM", millis)
private fun LocalDate.millis() = atStartOfDayIn(here).toEpochMilliseconds()
@OptIn(kotlin.time.ExperimentalTime::class)
private fun Event.day() = localTime(startMillis).date

/** "Fri 25 Sep · 9:30 am – 10:25 am · Block A - 101" (the room only when there is one). */
fun Event.subtitle(): String {
    val time = shortTimeText(startMillis) + (endMillis?.let { " – " + shortTimeText(it) } ?: "")
    val extra = when {
        room != null -> " · $room"
        source == MANUAL && alarmMinutes > 0 -> " · 🔔 ${alarmMinutes}m"
        else -> ""
    }
    return "${dayText(startMillis)} · $time$extra"
}

/** "Today", "Tomorrow", "in 12 days". */
fun daysAway(from: LocalDate, to: LocalDate): String = when (val d = from.daysUntil(to)) { 0 -> "Today"; 1 -> "Tomorrow"; else -> "in $d days" }

/** On the home screen: the next holiday at a glance. Opens the Holidays screen. */
@Composable
fun HolidaysCard(list: List<Holiday>, onClick: () -> Unit) {
    @OptIn(kotlin.time.ExperimentalTime::class)
    val today = kotlin.time.Clock.System.todayIn(AMIZONE_TZ)
    val next = list.firstOrNull { it.date >= today }
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerLow).clickable(onClick = onClick).padding(16.dp)) {
        Text("Holidays", style = MaterialTheme.typography.titleMedium)
        Text(
            if (next != null) "${next.name}, ${daysAway(today, next.date).replaceFirstChar { it.lowercase() }}" else if (list.isEmpty()) "Tap to see upcoming holidays" else "No more holidays listed",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * The Home tab. The phone-specific parts come in as slots: [movedToPlay] (Android's GitHub build only), [battery] (Android's
 * battery-saver warning) and [classExtra] (under a class that is on now).
 */
@Composable
fun HomeScreen(
    events: List<Event>, now: Long, connected: Boolean, syncing: Boolean, updateReady: Boolean,
    expired: Boolean, unconfirmedSince: Long?, onSignIn: () -> Unit,
    attendance: AttSnapshot?, attFailure: String?, attSettings: AttSettings, onAttendance: () -> Unit, holidays: List<Holiday>, onHolidays: () -> Unit,
    onSync: () -> Unit, onSettings: () -> Unit, onAddWidget: (() -> Unit)?, onNew: () -> Unit, onEdit: (Event) -> Unit, onTheme: (String) -> Unit,
    movedToPlay: (@Composable () -> Unit)? = null, battery: (@Composable () -> Unit)? = null, classExtra: @Composable (Event) -> Unit = {},
) = CompositionLocalProvider(LocalClassExtra provides classExtra) {
    val upcoming = events.filter { it.startMillis > now }
    val hero = upcoming.firstOrNull()
    val today = todayHere()
    // Classes (today's one in progress included) drive the timelines and the weekly agenda; only my own events are timers.
    val classes = events.filter { it.source == AMIZONE && (it.endMillis ?: it.startMillis) > now }
    val timers = upcoming.filter { it.source == MANUAL }
    val week = classes.groupBy { it.day() }.entries.sortedBy { it.key }.associate { it.key to it.value }
    var weekOpen by rememberSaveable { mutableStateOf(false) }
    // Timers whose time has come, newest first. Nothing was ever deleted when a timer passed, so this goes back to the first one.
    val past = events.filter { it.source == MANUAL && it.startMillis <= now }.sortedByDescending { it.startMillis }
    var pastOpen by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        containerColor = Color.Transparent,
        // A real bar, not a floating button: content ends above it, so "New" can never cover a card.
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.background) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${timers.size} timer${if (timers.size == 1) "" else "s"} · ${classes.size} upcoming classes",
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    ExtendedFloatingActionButton(
                        onClick = onNew,
                        icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                        text = { Text("New timer", style = MaterialTheme.typography.titleMedium) },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        shape = RoundedCornerShape(24.dp),
                        elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
                    )
                }
            }
        },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            // The list itself starts below the status bar (padding, not contentPadding), so nothing scrolls underneath it.
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().padding(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding()),
        ) {
            val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
            item(key = "header", span = full) { Header(connected, syncing, updateReady, onSync, onSettings, onTheme) }
            if (onAddWidget != null) item(key = "add-widget", span = full) {
                AssistChip(onClick = onAddWidget, label = { Text("Add widget to home screen") }, leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp)) })
            }

            if (movedToPlay != null) item(key = "moved-to-play", span = full) { movedToPlay() }

            // Not signed in yet (a new install, or after signing out): the way in, right on Home.
            if (!connected) item(key = "connect", span = full) { ConnectCard(onSignIn) }
            if (connected) item(key = "attendance", span = full) { AttendanceCard(attendance, attFailure, expired, attSettings, onAttendance) }
            // Only when Amizone lists some: Gwalior's calendar has none, and "Tap to see" would open an empty page.
            if (connected && holidays.isNotEmpty()) item(key = "holidays", span = full) { HolidaysCard(holidays, onHolidays) }

            if (battery != null) item(key = "battery", span = full) { battery() }

            if (connected && (expired || unconfirmedSince != null)) {
                item(key = "banner", span = full) { TimetableBanner(expired, unconfirmedSince ?: 0L, onSignIn, onSync) }
            }

            if (hero == null) {
                item(key = "empty", span = full) { EmptyState() }
            } else {
                item(key = "hero", span = full) {
                    HeroCard(hero, Modifier.enter(0), onClick = if (hero.source == MANUAL) ({ onEdit(hero) }) else null)
                }
            }

            // The whole day, classes already over included: each shows whether it was marked.
            timeline("Today", today, events.filter { it.source == AMIZONE && it.day() == today }, connected, now, "No classes today")
            timeline("Tomorrow", today.plus(1, DateTimeUnit.DAY), classes.filter { it.day() == today.plus(1, DateTimeUnit.DAY) }, connected, now, "No classes tomorrow")

            // My timers: only my own events, soonest first. Classes never appear here.
            item(key = "h-timers", span = full) { SectionHeader("My timers", if (timers.isEmpty()) "" else "${timers.size}") }
            if (timers.isEmpty()) {
                item(key = "e-timers", span = full) {
                    Text(
                        "⏳  Nothing to count down to yet. Tap New timer to add a trip, a deadline, a birthday.",
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
                    )
                }
            }
            items(timers, key = { "m${it.id}" }) { e ->
                EventCard(e, now, Modifier.animateItem().enter(timers.indexOf(e) + 2), onClick = { onEdit(e) })
            }

            // Past timers, newest first. Collapsed by default.
            if (past.isNotEmpty()) {
                item(key = "h-past", span = full) { FoldHeader("Past timers", "${past.size}", pastOpen) { pastOpen = !pastOpen } }
                if (pastOpen) items(past, key = { "p${it.id}" }, span = { GridItemSpan(maxLineSpan) }) { e -> PastRow(e, Modifier.animateItem()) { onEdit(e) } }
            }

            // This week: a compact agenda of every upcoming class by day, collapsed by default.
            if (classes.isNotEmpty()) {
                item(key = "h-week", span = full) { FoldHeader("This week", "${classes.size} classes", weekOpen) { weekOpen = !weekOpen } }
                if (weekOpen) {
                    week.forEach { (day, list) ->
                        item(key = "wd$day", span = full) { DayLabel(day, today) }
                        items(list, key = { "wc${it.id}" }, span = { GridItemSpan(maxLineSpan) }) { e -> WeekRow(e, Modifier.animateItem()) }
                    }
                }
            }
        }
    }
}

@Composable
private fun FoldHeader(title: String, detail: String, open: Boolean, onToggle: () -> Unit) {
    val turn by animateFloatAsState(if (open) 180f else 0f, spring(dampingRatio = 0.7f, stiffness = 400f), label = "chevron")
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp).clip(MaterialTheme.shapes.medium).clickable(onClick = onToggle).padding(start = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.width(10.dp))
        Text(detail, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = if (open) "Collapse" else "Expand", modifier = Modifier.rotate(turn).size(32.dp))
    }
}

@Composable
private fun DayLabel(day: LocalDate, today: LocalDate) {
    val label = when (day) {
        today -> "Today"
        today.plus(1, DateTimeUnit.DAY) -> "Tomorrow"
        else -> dayText(day.millis())
    }
    Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
}

/** A timer whose time has come: what it was and when. Tap to open it (to delete it, say). */
@Composable
private fun PastRow(e: Event, modifier: Modifier, onClick: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.medium, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            EmojiBadge(e.emojiOrDefault(), paletteColor(e.colorIndex()), 36.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(e.title(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(dayText(e.startMillis) + " · " + shortTimeText(e.startMillis), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** One class in the weekly agenda: a compact row, not a card. */
@Composable
private fun WeekRow(e: Event, modifier: Modifier = Modifier) {
    val accent = paletteColor(e.colorIndex())
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.medium, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(4.dp).height(34.dp).clip(CircleShape).background(accent))
            Spacer(Modifier.width(12.dp))
            Text(shortTimeText(e.startMillis), style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(72.dp))
            Column(Modifier.weight(1f)) {
                Text(e.title(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val room = e.room
                if (room != null) Text(room, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (LocalUnconfirmed.current) Text("\u26A0 Unconfirmed", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                if (e.day() == todayHere()) MarkLabel(LocalAttendance.current?.markFor(e))
            }
        }
    }
}

private fun LazyGridScope.timeline(
    title: String, date: LocalDate, rows: List<Event>, connected: Boolean, now: Long, emptyText: String,
) {
    if (rows.isEmpty() && !connected) return
    item(key = "h-$title", span = { GridItemSpan(maxLineSpan) }) { SectionHeader(title, dayText(date.millis())) }
    if (rows.isEmpty()) {
        item(key = "e-$title", span = { GridItemSpan(maxLineSpan) }) {
            Text(
                "🎉  $emptyText", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
            )
        }
    }
    items(rows, key = { "t$title${it.id}" }, span = { GridItemSpan(maxLineSpan) }) { e ->
        TimelineRow(e, now, first = e == rows.first(), last = e == rows.last(), modifier = Modifier.animateItem())
    }
}

@Composable
private fun Header(connected: Boolean, syncing: Boolean, updateReady: Boolean, onSync: () -> Unit, onSettings: () -> Unit, onTheme: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Clockdown", style = MaterialTheme.typography.displaySmall)
            Text(
                formatPattern("EEEE, d MMMM", nowMillis()),
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Night mode in one tap: flips between light and dark (Settings also has "Follow phone").
        val dark = ThemeMode.isDark()
        FilledTonalIconButton(onClick = { onTheme(if (dark) ThemeMode.LIGHT else ThemeMode.DARK) }, modifier = Modifier.size(48.dp)) {
            Text(if (dark) "☀️" else "🌙", fontSize = 20.sp, modifier = Modifier.semantics { contentDescription = if (dark) "Switch to light mode" else "Switch to dark mode" })
        }
        Spacer(Modifier.width(8.dp))
        if (connected) {
            FilledTonalIconButton(onClick = onSync, enabled = !syncing, modifier = Modifier.size(48.dp)) {
                if (syncing) BusyIndicator(Modifier.size(28.dp)) else Icon(Icons.Filled.Refresh, contentDescription = "Sync now")
            }
            Spacer(Modifier.width(8.dp))
        }
        BadgedBox(badge = { if (updateReady) Badge() }) {
            FilledTonalIconButton(onClick = onSettings, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Filled.Settings, contentDescription = if (updateReady) "Settings, an update is available" else "Settings")
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, detail: String) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, start = 4.dp), verticalAlignment = Alignment.Bottom) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.width(10.dp))
        Text(detail, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 3.dp))
    }
}

@Composable
private fun EmptyState() {
    Column(Modifier.fillMaxWidth().padding(vertical = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("⏳", fontSize = 64.sp)
        Spacer(Modifier.height(12.dp))
        Text("Nothing coming up", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Tap New to add an event, or connect Amizone in Settings to see your classes.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp, start = 32.dp, end = 32.dp),
        )
    }
}

@Composable
private fun Pill(text: String, fg: Color, modifier: Modifier = Modifier) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = modifier.clip(CircleShape).background(fg.copy(alpha = 0.16f)).padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** Ticks once a second, aligned to whole seconds so digits flip exactly when the clock does. Read only where the
 *  second actually matters (the countdown, the progress ring) so the rest of a card doesn't recompose with it. */
@Composable
private fun tickingNow(): Long {
    val now by produceState(nowMillis()) {
        while (true) { delay(1000 - nowMillis() % 1000); value = nowMillis() }
    }
    return now
}

/** The next event, big: a live countdown that ticks every second, and a wavy progress ring. */
@Composable
private fun HeroCard(e: Event, modifier: Modifier = Modifier, onClick: (() -> Unit)?) {
    val bg = paletteColor(e.colorIndex())
    val fg = Color(onColor(bg.toArgb()))

    Box(modifier.bouncy(onClick).fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(bg)) {
        // A huge, faint copy of the emoji as a watermark.
        Text(e.emojiOrDefault(), fontSize = 150.sp, modifier = Modifier.align(Alignment.BottomEnd).offset(x = 28.dp, y = 34.dp).alpha(0.09f))
        Column(Modifier.padding(22.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                EmojiBadge(e.emojiOrDefault(), fg, 56.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (e.source == AMIZONE) "NEXT CLASS" else "NEXT UP",
                        style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.7f),
                    )
                    Text(e.title(), style = MaterialTheme.typography.titleLarge, color = fg, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(8.dp))
                HeroProgress(e.startMillis, fg)
            }
            Spacer(Modifier.height(18.dp))
            HeroCountdown(e.startMillis, fg)
            Spacer(Modifier.height(14.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(dayText(e.startMillis), fg)
                Pill("🕘 " + shortTimeText(e.startMillis) + (e.endMillis?.let { " – " + shortTimeText(it) } ?: ""), fg)
                e.room?.let { Pill("📍 $it", fg) }
                if (e.source == AMIZONE && LocalUnconfirmed.current) Pill("\u26A0 Unconfirmed", fg)
            }
        }
    }
}

@Composable
private fun HeroProgress(startMillis: Long, fg: Color) {
    val p = progress(startMillis - tickingNow())
    Box(contentAlignment = Alignment.Center) {
        ProgressRing(p, fg, fg.copy(alpha = 0.25f), 7.dp, Modifier.size(76.dp))
        Text("${(p * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge, color = fg)
    }
}

@Composable
private fun HeroCountdown(startMillis: Long, fg: Color) {
    val left = startMillis - tickingNow()
    Countdown(left, fg, if (left >= 24 * 3_600_000L) 44.sp else 58.sp)
}

/** Timeline entry: time, a rail with a dot, and the class card. */
@Composable
private fun TimelineRow(e: Event, now: Long, first: Boolean, last: Boolean, modifier: Modifier = Modifier) {
    val accent = paletteColor(e.colorIndex())
    val ended = (e.endMillis ?: Long.MAX_VALUE) <= now
    val live = now >= e.startMillis && !ended
    val rail = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
    Row(modifier.height(IntrinsicSize.Min)) {
        Column(Modifier.width(58.dp).padding(top = 14.dp), horizontalAlignment = Alignment.End) {
            Text(formatPattern("h:mm", e.startMillis), style = MaterialTheme.typography.titleMedium)
            Text(formatPattern("a", e.startMillis).lowercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Canvas(Modifier.width(30.dp).fillMaxHeight()) {
            val x = size.width / 2
            val dotY = 26.dp.toPx()
            drawLine(rail, Offset(x, if (first) dotY else 0f), Offset(x, if (last) dotY else size.height), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
            if (live) drawCircle(accent.copy(alpha = 0.3f), 12.dp.toPx(), Offset(x, dotY))
            drawCircle(rail, 8.5.dp.toPx(), Offset(x, dotY)) // outline, so pale colours stay visible on a pale background
            drawCircle(accent, 7.dp.toPx(), Offset(x, dotY))
        }
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.weight(1f).padding(bottom = 12.dp),
        ) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                EmojiBadge(e.emojiOrDefault(), accent, 44.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(e.title(), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val range = shortTimeText(e.startMillis) + (e.endMillis?.let { " – " + shortTimeText(it) } ?: "")
                    Text(range, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    e.room?.let { Text("📍 $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    e.faculty?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (LocalUnconfirmed.current) Text("\u26A0 Unconfirmed", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                    if (e.day() == todayHere()) MarkLabel(LocalAttendance.current?.markFor(e))
                    // Only while the class is on, so there's never more than one: photos go straight into its folder.
                    if (live) LocalClassExtra.current(e)
                }
                Spacer(Modifier.width(8.dp))
                if (ended) {
                    Text("Done", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (live) {
                    Text("LIVE", style = MaterialTheme.typography.labelSmall, color = Color.White,
                        modifier = Modifier.clip(CircleShape).background(accent).padding(horizontal = 10.dp, vertical = 5.dp))
                } else {
                    Text(shortLeft(e.startMillis - now), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Colourful card: emoji, relative time and a progress visual (ring, dots or bars) chosen per event. */
@Composable
fun EventCard(e: Event, now: Long, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val bg = paletteColor(e.colorIndex())
    val fg = Color(onColor(bg.toArgb()))
    val left = e.startMillis - now
    Column(modifier.bouncy(onClick).clip(RoundedCornerShape(32.dp)).background(bg).padding(16.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            EmojiBadge(e.emojiOrDefault(), fg, 44.dp)
            Spacer(Modifier.weight(1f))
            if (e.source == AMIZONE) Pill("Class", fg)
        }
        Spacer(Modifier.height(12.dp))
        Text(e.title().ifBlank { "Event name" }, style = MaterialTheme.typography.titleMedium, color = fg, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(leftText(left), style = MaterialTheme.typography.headlineSmall, color = fg)
        if (e.styleIndex() != 3) {
            Spacer(Modifier.height(12.dp))
            ProgressVisual(e.styleIndex(), progress(left), fg)
        }
        Spacer(Modifier.height(12.dp))
        Text(e.subtitle(), style = MaterialTheme.typography.bodySmall, color = fg.copy(alpha = 0.85f), maxLines = 3, overflow = TextOverflow.Ellipsis)
        e.faculty?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = fg.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** Home's sign-in card while Amizone isn't connected. */
@Composable
private fun ConnectCard(onSignIn: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.primaryContainer).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("🎓  Connect Amizone", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
        Text(
            "Sign in once and your timetable, attendance and LMS show up here, with an alarm before every class.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        androidx.compose.material3.Button(onClick = onSignIn, Modifier.padding(top = 6.dp).fillMaxWidth()) { Text("Sign in to Amizone") }
    }
}

/** Shown above the timetable when it can't currently be confirmed: sign in again, or just a failed refresh. */
@Composable
private fun TimetableBanner(expired: Boolean, since: Long, onSignIn: () -> Unit, onRetry: () -> Unit) {
    val date = if (since == 0L) "never" else formatPattern("d MMM, h:mm a", since)
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.tertiaryContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            if (expired) "Amizone sign-in needed" else "Couldn't refresh your timetable",
            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onTertiaryContainer,
        )
        Text(
            if (expired) "Showing your last known timetable and attendance, confirmed on $date. Your alarms keep working. Tap to reconnect Amizone."
            else "Showing your classes as last confirmed on $date. Your alarms keep working.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onTertiaryContainer,
        )
        androidx.compose.material3.TextButton(onClick = if (expired) onSignIn else onRetry) {
            Text(if (expired) "Reconnect Amizone" else "Try again", color = MaterialTheme.colorScheme.onTertiaryContainer, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** On the home screen: overall attendance at a glance, and what needs a look. Opens the Attendance screen. */
@Composable
private fun AttendanceCard(snap: AttSnapshot?, failure: String?, expired: Boolean, s: AttSettings, onClick: () -> Unit) {
    val watch = snap?.counted?.count { s.zoneOf(it) != Zone.GREEN } ?: 0
    val z = snap?.takeIf { it.total > 0 }?.let { AttMath.zone(it.attended, it.total, s.green, s.yellow) }
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerLow).clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Attendance", style = MaterialTheme.typography.titleMedium)
            Text(
                when {
                    snap == null -> if (expired) "Tap to reconnect Amizone" else "Tap to load your attendance"
                    failure == "newsem" -> "New semester · last semester's numbers until Amizone lists your courses"
                    failure == "format" -> "Couldn't be read right now. Last numbers from ${updatedText(snap.updatedAt)}"
                    watch == 0 -> "Every subject is in the green"
                    else -> "$watch subject${if (watch == 1) "" else "s"} to watch"
                },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (snap != null && z != null) Text(AttMath.percent(snap.attended, snap.total) + "%", style = MaterialTheme.typography.headlineSmall, color = zoneColor(z))
    }
}
