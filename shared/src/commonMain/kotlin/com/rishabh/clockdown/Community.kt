@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalResourceApi::class)

package com.rishabh.clockdown

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rishabh.clockdown.ui.theme.ClockdownTheme
import kotlinx.coroutines.delay
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.decodeToImageBitmap

// The Community tab: an event-booking-app look (always dark, amber accent, posters first) with an Events | Rooms switch.

private object C {
    val bg = Color(0xFF0F0F12)
    val card = Color(0xFF18181D)
    val field = Color(0xFF1F1F25)
    val line = Color(0xFF2A2A33)
    val amber = Color(0xFFFAC775)
    val onAmber = Color(0xFF412402)
    val text = Color(0xFFF2F2F2)
    val muted = Color(0xFF9A9AA2)
    val green = Color(0xFF0F6E56)
    val onGreen = Color(0xFFE1F5EE)
    val liveDot = Color(0xFF5DCAA5)
}

/**
 * [campus] is the student's campus (null: ask); [load] reads the feed (the demo passes made-up posts); [onLoaded] lets the
 * app mark what was shown as seen; [onAdd] opens the timer editor filled in from an event; [chat] seeds a room's messages
 * (rooms aren't connected to a server yet: what you send stays on this screen).
 */
@Composable
fun CommunityTab(
    campus: String?,
    onCampus: (String) -> Unit,
    debug: Boolean,
    onAdd: (CommunityPost) -> Unit,
    load: suspend () -> List<CommunityPost>? = { Community.fetch() },
    onLoaded: (List<CommunityPost>) -> Unit = {},
    chat: (String) -> List<ChatMessage> = { emptyList() },
    /** Live rooms (the chat server); null = the made-up demo chat, nothing sent anywhere. */
    access: ChatAccess? = null,
) = ClockdownTheme(darkTheme = true) {
    var picking by remember { mutableStateOf(campus == null) }
    var posts by remember { mutableStateOf<List<CommunityPost>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var rooms by remember { mutableStateOf(false) }
    var category by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<CommunityPost?>(null) }
    var room by remember { mutableStateOf<CommunityPost?>(null) }
    LaunchedEffect(reload) {
        loading = true
        load()?.let { posts = it; onLoaded(it) }
        loading = false
    }
    val now by produceState(nowMillis()) { while (true) { delay(30_000); value = nowMillis() } }
    val shown = posts?.let { Community.visible(it, campus, debug, now) }
    PlatformBack(enabled = room != null || open != null) { if (room != null) room = null else open = null }

    Box(Modifier.fillMaxSize().background(C.bg)) {
        when {
            picking -> CampusPicker(campus) { onCampus(it); picking = false }
            shown == null && loading -> BusyIndicator(Modifier.align(Alignment.Center))
            shown == null -> Message("📡", "Couldn't load events", "Check your internet and try again.", "Try again") { reload++ }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Header(campus, rooms, shown.count { it.live(now) }, onCampus = { picking = true }, onRooms = { rooms = it }, onRefresh = { reload++ })
                }
                if (rooms) roomsList(shown, now, onJoin = { room = it }, onRemind = onAdd)
                else eventsList(shown, now, category, onCategory = { category = it }, onOpen = { open = it }, onJoin = { room = it }, onAdd = onAdd)
            }
        }
        AnimatedVisibility(open != null, enter = slideInVertically { it / 3 } + fadeIn(), exit = slideOutVertically { it / 3 } + fadeOut()) {
            open?.let { p -> EventPage(p, now, onBack = { open = null }, onAdd = { onAdd(p) }, onJoin = { room = p }) }
        }
        AnimatedVisibility(room != null, enter = slideInVertically { it / 3 } + fadeIn(), exit = slideOutVertically { it / 3 } + fadeOut()) {
            room?.let { p -> RoomScreen(p, now, remember(p.id) { chat(p.id) }, access, onBack = { room = null }) }
        }
    }
}

// ---------- Header ----------

@Composable
private fun Header(campus: String?, rooms: Boolean, live: Int, onCampus: () -> Unit, onRooms: (Boolean) -> Unit, onRefresh: () -> Unit) {
    Column(Modifier.statusBarsPadding().padding(start = 18.dp, end = 10.dp, top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Community", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = C.text)
            Pill("📍 " + (Community.campusName(campus) ?: "Pick campus").removePrefix("Another "), C.field, C.text, onCampus)
            IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = C.muted) }
        }
        Row(Modifier.padding(top = 12.dp, end = 8.dp).fillMaxWidth().clip(CircleShape).background(C.field).padding(4.dp)) {
            SwitchHalf("Events", !rooms, null) { onRooms(false) }
            SwitchHalf(if (live > 0) "Rooms · $live live" else "Rooms", rooms, live > 0) { onRooms(true) }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.SwitchHalf(label: String, on: Boolean, dot: Boolean?, onClick: () -> Unit) {
    Row(
        Modifier.weight(1f).clip(CircleShape).background(if (on) C.amber else Color.Transparent).clickable(onClick = onClick).padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot == true) Box(Modifier.size(7.dp).clip(CircleShape).background(if (on) C.onAmber else C.liveDot))
        if (dot == true) Spacer(Modifier.width(6.dp))
        Text(label, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = if (on) C.onAmber else C.muted)
    }
}

// ---------- Events ----------

private fun androidx.compose.foundation.lazy.LazyListScope.eventsList(
    shown: List<CommunityPost>, now: Long, category: String?, onCategory: (String?) -> Unit,
    onOpen: (CommunityPost) -> Unit, onJoin: (CommunityPost) -> Unit, onAdd: (CommunityPost) -> Unit,
) {
    if (shown.isEmpty()) { item { Message("🎪", "No events yet", "When clubs post events for your campus, they show up here.", null, null) }; return }
    shown.firstOrNull { it.live(now) }?.let { p ->
        item {
            Row(
                Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.green)
                    .clickable { onJoin(p) }.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF9FE1CB)))
                Text("Live now: ${p.title} room", Modifier.padding(start = 8.dp).weight(1f), color = C.onGreen, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Join →", color = C.onGreen, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
    val featured = shown.filter { it.pinned(now) }.take(3) // pinned ones sort first; 2 is usual, 3 the most
    if (featured.isNotEmpty()) {
        item { Section("⭐ Featured") }
        item { Featured(featured, onOpen) }
    }
    val cats = Community.CATEGORIES.filter { c -> shown.any { it.category == c } }
    if (cats.isNotEmpty()) item {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 16.dp)) {
            item { Chip("All", category == null) { onCategory(null) } }
            items(cats) { c -> Chip(c, category == c) { onCategory(if (category == c) null else c) } }
        }
    }
    val rest = shown.filter { it !in featured && (category == null || it.category == category) }
    val week = rest.filter { it.startsAt - now < 7 * 86_400_000L }
    if (week.isNotEmpty()) {
        item { Section("This week") }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(week, key = { it.id }) { PosterTile(it, now) { onOpen(it) } }
            }
        }
    }
    val later = rest.filter { it !in week }
    if (later.isNotEmpty()) {
        item { Section("All upcoming") }
        items(later, key = { it.id }) { p -> EventRow(p, now, { onOpen(p) }, { onAdd(p) }) }
    }
    if (rest.isEmpty() && category != null) item {
        Text("No $category events right now.", Modifier.padding(20.dp), color = C.muted)
    }
}

/** Pinned events: one or two side by side, three as a bento (one tall on the left, two stacked on the right). */
@Composable
private fun Featured(posts: List<CommunityPost>, onOpen: (CommunityPost) -> Unit) {
    val ring = Modifier.clip(RoundedCornerShape(18.dp)).background(C.card)
    Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(if (posts.size == 3) 290.dp else 300.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (posts.size < 3) posts.forEach { p -> FeaturedCard(p, ring.weight(1f).fillMaxHeight().bouncy { onOpen(p) }) }
        else {
            FeaturedTile(posts[0], ring.weight(1.35f).fillMaxHeight().bouncy { onOpen(posts[0]) })
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                posts.drop(1).forEach { p -> FeaturedTile(p, ring.weight(1f).fillMaxWidth().bouncy { onOpen(p) }) }
            }
        }
    }
}

/** A featured poster with its name, time and Register below. */
@Composable
private fun FeaturedCard(p: CommunityPost, modifier: Modifier) {
    val uri = LocalUriHandler.current
    Column(modifier.border(1.5.dp, C.amber, RoundedCornerShape(18.dp))) {
        Poster(p.posterUrl, Modifier.fillMaxWidth().weight(1f), crop = true)
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(p.title, color = C.text, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(dayName(p) + " · " + clock(localTime(p.startsAt)) + " · " + p.priceText, color = C.muted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (p.registerUrl.isBlank()) "Details" else "Register",
                Modifier.padding(top = 7.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.amber)
                    .clickable { if (p.registerUrl.isNotBlank()) runCatching { uri.openUri(p.registerUrl) } }.padding(vertical = 7.dp),
                color = C.onAmber, fontWeight = FontWeight.Bold, fontSize = 13.sp, textAlign = TextAlign.Center,
            )
        }
    }
}

/** A featured poster filling its frame, its name over the bottom (the bento). */
@Composable
private fun FeaturedTile(p: CommunityPost, modifier: Modifier) {
    Box(modifier.border(1.5.dp, C.amber, RoundedCornerShape(18.dp))) {
        Poster(p.posterUrl, Modifier.fillMaxSize(), crop = true)
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color(0xE00F0F12)).padding(horizontal = 10.dp, vertical = 7.dp)) {
            Text(p.title, color = C.text, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(dayName(p) + " · " + p.priceText, color = C.muted, fontSize = 11.sp, maxLines = 1)
        }
    }
}

@Composable
private fun PosterTile(p: CommunityPost, now: Long, onOpen: () -> Unit) {
    Column(Modifier.width(132.dp).bouncy(onOpen)) {
        Box {
            Poster(p.posterUrl, Modifier.width(132.dp).height(165.dp).clip(RoundedCornerShape(14.dp)), crop = true)
            DateBadge(p, Modifier.padding(6.dp))
        }
        Text(p.title, Modifier.padding(top = 6.dp), color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(dayName(p) + " · " + p.priceText, color = C.muted, fontSize = 11.5.sp, maxLines = 1)
    }
}

@Composable
private fun EventRow(p: CommunityPost, now: Long, onOpen: () -> Unit, onAdd: () -> Unit) {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clickable(onClick = onOpen), verticalAlignment = Alignment.CenterVertically) {
        Poster(p.posterUrl, Modifier.width(76.dp).height(95.dp).clip(RoundedCornerShape(12.dp)), crop = true)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(p.title, color = C.text, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(shortWhen(p, now) + if (p.venue.isBlank()) "" else " · " + p.venue, color = C.muted, fontSize = 12.sp, maxLines = 2)
            Text(p.priceText + " · " + Community.inText(p, now), Modifier.padding(top = 4.dp), color = C.amber, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
        }
        SquareIcon(onAdd) { Icon(Icons.Filled.Notifications, contentDescription = "Add a countdown", tint = C.amber, modifier = Modifier.size(20.dp)) }
    }
}

// ---------- Event page ----------

@Composable
private fun EventPage(p: CommunityPost, now: Long, onBack: () -> Unit, onAdd: () -> Unit, onJoin: () -> Unit) {
    val uri = LocalUriHandler.current
    Box(Modifier.fillMaxSize().background(C.bg)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 96.dp)) {
            Box {
                Poster(p.posterUrl, Modifier.fillMaxWidth(), crop = false)
                RoundIcon(onBack, Modifier.statusBarsPadding().padding(12.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White) }
            }
            Column(Modifier.padding(18.dp)) {
                val tags = listOfNotNull(p.category.ifBlank { null }, if (p.campus == "all") "All Amity" else null, if (p.pinned(now)) "Featured" else null)
                if (tags.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { tags.forEach { Pill(it, if (it == "Featured") C.amber else C.line, if (it == "Featured") C.onAmber else C.text, null) } }
                Text(p.title, Modifier.padding(top = 10.dp), color = C.text, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 30.sp)
                if (p.organiser.isNotBlank()) Text("by " + p.organiser, color = C.amber, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                InfoLine("📅", Community.whenText(p))
                if (p.venue.isNotBlank()) InfoLine("📍", p.venue)
                InfoLine("⏳", if (p.live(now)) "Happening now" else "Starts " + Community.inText(p, now), C.amber)
                if (p.description.isNotBlank()) {
                    Text("About", Modifier.padding(top = 20.dp), color = C.text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(p.description, Modifier.padding(top = 6.dp), color = Color(0xFFBDBDC4), fontSize = 14.sp, lineHeight = 21.sp)
                }
                if (p.live(now)) Row(
                    Modifier.padding(top = 20.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.green).clickable(onClick = onJoin).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("💬  The room is open. Chat with everyone here.", Modifier.weight(1f), color = C.onGreen, fontSize = 13.5.sp)
                    Text("Join →", Modifier.padding(start = 10.dp), color = C.onGreen, fontWeight = FontWeight.Bold)
                }
            }
        }
        // The bar fixed at the bottom: price, countdown, register.
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(C.card).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(p.priceText, color = C.text, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(if (p.registerUrl.isBlank()) "No sign-up needed" else "Register on the club's form", color = C.muted, fontSize = 11.5.sp)
            }
            if (p.startsAt > now) SquareIcon(onAdd) { Icon(Icons.Filled.Notifications, contentDescription = "Add a countdown", tint = C.amber, modifier = Modifier.size(20.dp)) }
            if (p.registerUrl.isNotBlank()) { Spacer(Modifier.width(10.dp)); AmberButton("Register") { runCatching { uri.openUri(p.registerUrl) } } }
        }
    }
}

@Composable
private fun InfoLine(icon: String, text: String, color: Color = C.text) {
    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(C.field), contentAlignment = Alignment.Center) { Text(icon, fontSize = 17.sp) }
        Text(text, Modifier.padding(start = 12.dp), color = color, fontSize = 14.sp)
    }
}

// ---------- Rooms ----------

private fun androidx.compose.foundation.lazy.LazyListScope.roomsList(shown: List<CommunityPost>, now: Long, onJoin: (CommunityPost) -> Unit, onRemind: (CommunityPost) -> Unit) {
    item {
        Text(
            "💬  Every event gets a room while it's on. Everyone in it is anonymous.",
            Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.green).padding(12.dp),
            color = C.onGreen, fontSize = 13.sp,
        )
    }
    val live = shown.filter { it.live(now) }
    val soon = shown.filter { !it.live(now) && it.startsAt - now < 7 * 86_400_000L }
    item { Section("Live now") }
    if (live.isEmpty()) item { Text("No rooms open right now.", Modifier.padding(horizontal = 18.dp), color = C.muted, fontSize = 13.sp) }
    items(live, key = { "l" + it.id }) { p -> RoomRow(p, "Live now · tap to join", true, { onJoin(p) }) }
    if (soon.isNotEmpty()) {
        item { Section("Opens soon") }
        items(soon, key = { "s" + it.id }) { p -> RoomRow(p, "Opens " + shortWhen(p, now), false, { onRemind(p) }) }
    }
    item { Text("Rooms close a day after the event and messages are deleted.", Modifier.fillMaxWidth().padding(20.dp), color = C.muted, fontSize = 12.sp, textAlign = TextAlign.Center) }
}

@Composable
private fun RoomRow(p: CommunityPost, sub: String, live: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card).clickable(onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Poster(p.posterUrl, Modifier.width(56.dp).height(70.dp).clip(RoundedCornerShape(10.dp)), crop = true)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(p.title, color = if (live) C.text else C.muted, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (live) { Box(Modifier.size(7.dp).clip(CircleShape).background(C.liveDot)); Spacer(Modifier.width(5.dp)) }
                Text(sub, color = C.muted, fontSize = 12.sp)
            }
        }
        if (live) Pill("Join", C.amber, C.onAmber, onClick) else Text("🔔", fontSize = 18.sp)
    }
}


// The chat server's animals (tools/community/chat): keep the two lists the same.
private val ANIMALS = listOf("🦊" to "Fox", "🦦" to "Otter", "🦉" to "Owl", "🐼" to "Panda", "🐯" to "Tiger", "🐧" to "Penguin", "🐨" to "Koala", "🦁" to "Lion",
    "🐬" to "Dolphin", "🦅" to "Falcon", "🐰" to "Rabbit", "🦌" to "Deer", "🐻" to "Bear", "🦅" to "Hawk", "🦭" to "Seal", "🐱" to "Lynx")
private val MOODS = listOf("Quiet", "Calm", "Wise", "Kind", "Red", "Swift", "Brave", "Sunny")
private val TINTS = listOf(0xFF993556, 0xFF0F6E56, 0xFF854F0B, 0xFF3C3489, 0xFF185FA5, 0xFF712B13)

@Composable
private fun RoomScreen(p: CommunityPost, now: Long, seed: List<ChatMessage>, access: ChatAccess?, onBack: () -> Unit) {
    var agreed by remember { mutableStateOf(access?.consented() ?: true) }
    if (!agreed) { ConsentScreen(p, onJoin = { access?.consent(); agreed = true }, onBack = onBack); return }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val live = remember(p.id) { access?.let { LiveRoom(it, p.id, scope) } }
    androidx.compose.runtime.DisposableEffect(p.id) { live?.start(); onDispose { live?.close() } }
    // The demo: made-up messages, and what you send stays on this screen.
    val demoMe = remember { MOODS.random() + " " + ANIMALS.random().second }
    val demo = remember(p.id) { mutableStateListOf<ChatMessage>().apply { addAll(seed) } }
    val messages = live?.messages ?: demo
    val me = live?.me ?: if (live == null) demoMe else "…"
    var draft by remember { mutableStateOf("") }
    var reporting by remember { mutableStateOf<ChatMessage?>(null) }
    val list = rememberLazyListState()
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) list.animateScrollToItem(messages.size - 1) }
    LaunchedEffect(live?.posted) { if ((live?.posted ?: 0) > 0) draft = "" }
    LaunchedEffect(live?.notice) { if (live?.notice != null) { kotlinx.coroutines.delay(3500); live.notice = null } }
    reporting?.let { m ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { reporting = null },
            title = { Text("Report this message?") },
            text = { Text("\"${m.text}\"\n\nIf 3 people report it, it's hidden and a moderator looks at it.") },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { live?.report(m.id); reporting = null }) { Text("Report") } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { reporting = null }) { Text("Cancel") } },
        )
    }
    Column(Modifier.fillMaxSize().background(C.bg).imePadding()) {
        Row(Modifier.statusBarsPadding().padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = C.text) }
            Poster(p.posterUrl, Modifier.width(38.dp).height(48.dp).clip(RoundedCornerShape(8.dp)), crop = true)
            Column(Modifier.padding(start = 10.dp).weight(1f)) {
                Text(p.title, color = C.text, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    when {
                        live == null -> "Demo · you're $me"
                        live.me == null -> if (live.connecting) "Connecting…" else "Not connected"
                        else -> "${live.here} here · you're $me"
                    },
                    color = C.muted, fontSize = 12.sp, maxLines = 1,
                )
            }
        }
        Text(
            "📌 Be kind. No names, no numbers, no links. Long-press a message to report it.",
            Modifier.padding(horizontal = 14.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF26215C)).padding(11.dp),
            color = Color(0xFFCECBF6), fontSize = 12.5.sp,
        )
        val problem = live?.problem
        if (problem != null) {
            Column(Modifier.weight(1f).fillMaxWidth().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("💬", fontSize = 48.sp)
                Text(problem, Modifier.padding(top = 10.dp), color = C.text, fontSize = 15.sp, textAlign = TextAlign.Center)
                Pill("Try again", C.amber, C.onAmber, { live.start() }, Modifier.padding(top = 16.dp))
            }
            return@Column
        }
        LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (messages.isEmpty() && live?.connecting != true) item { Text("No messages yet. Say hi 👋", Modifier.fillMaxWidth().padding(top = 40.dp), color = C.muted, textAlign = TextAlign.Center) }
            items(messages) { m -> Bubble(m, onReport = if (live != null && !m.mine && m.id.isNotEmpty()) ({ reporting = m }) else null) }
        }
        live?.notice?.let { Text(it, Modifier.fillMaxWidth().background(C.field).padding(horizontal = 16.dp, vertical = 8.dp), color = C.amber, fontSize = 13.sp) }
        if (live != null && !live.open) {
            Text("This room is closed. Messages are deleted a day after the event.", Modifier.fillMaxWidth().background(C.card).padding(16.dp), color = C.muted, fontSize = 13.sp, textAlign = TextAlign.Center)
            return@Column
        }
        Row(Modifier.background(C.card).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                draft, { draft = it.take(300) }, Modifier.weight(1f),
                textStyle = TextStyle(color = C.text, fontSize = 14.sp), cursorBrush = SolidColor(C.amber),
                decorationBox = { field ->
                    Box(Modifier.clip(CircleShape).background(C.field).padding(horizontal = 16.dp, vertical = 13.dp)) {
                        if (draft.isEmpty()) Text("Message as $me", color = C.muted, fontSize = 14.sp)
                        field()
                    }
                },
            )
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(46.dp).clip(CircleShape).background(C.amber).clickable {
                    val t = draft.trim()
                    if (t.isEmpty()) return@clickable
                    // Live: the box empties once the server posts it, so a blocked message keeps its words to edit.
                    if (live != null) live.send(t) else { demo += ChatMessage(me, t, mine = true); draft = "" }
                },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = C.onAmber, modifier = Modifier.size(20.dp)) }
        }
    }
}

/** Before the first room: what joining means (DPDP: a clear notice, and the choice). */
@Composable
private fun ConsentScreen(p: CommunityPost, onJoin: () -> Unit, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(C.bg).statusBarsPadding().padding(24.dp), verticalArrangement = Arrangement.Center) {
        Text("💬", fontSize = 52.sp)
        Text("Event rooms", Modifier.padding(top = 10.dp), color = C.text, fontWeight = FontWeight.Bold, fontSize = 26.sp)
        listOf(
            "Rooms are for Amity students aged 18 and over.",
            "To keep them safe, Clockdown checks once with Amizone who you are. Your Amizone session is used for that one check and never kept.",
            "Your enrolment number is stored on Clockdown's chat server, so a moderator can act if someone reports a message.",
            "Everyone else only sees a random name, like \"Calm Otter\", new in every room.",
            "Messages are deleted a day after the event. Reported messages are kept for 30 days.",
        ).forEach { Text("•  $it", Modifier.padding(top = 10.dp), color = Color(0xFFCFCFD6), fontSize = 14.5.sp, lineHeight = 21.sp) }
        Row(Modifier.padding(top = 28.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill("Join rooms", C.amber, C.onAmber, onJoin, Modifier.height(42.dp))
            Pill("Not now", C.field, C.text, onBack, Modifier.height(42.dp))
        }
    }
}

@Composable
private fun Bubble(m: ChatMessage, onReport: (() -> Unit)? = null) {
    if (m.mine) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Text(
            m.text, Modifier.widthIn(max = 280.dp).clip(RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp)).background(C.amber).padding(horizontal = 13.dp, vertical = 9.dp),
            color = C.onAmber, fontSize = 14.sp,
        )
    } else {
        val animal = ANIMALS.firstOrNull { m.from.endsWith(it.second) }?.first ?: "🙂"
        val tint = Color(TINTS[m.from.hashCode().mod(TINTS.size)])
        Row(verticalAlignment = Alignment.Bottom) {
            Box(Modifier.size(32.dp).clip(CircleShape).background(tint), contentAlignment = Alignment.Center) { Text(animal, fontSize = 16.sp) }
            Column(Modifier.padding(start = 8.dp)) {
                Text(m.from, color = tint.copy(red = (tint.red + 0.4f).coerceAtMost(1f), green = (tint.green + 0.4f).coerceAtMost(1f), blue = (tint.blue + 0.4f).coerceAtMost(1f)), fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                Text(
                    m.text, Modifier.padding(top = 2.dp).widthIn(max = 260.dp).clip(RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp)).background(C.field)
                        .then(if (onReport != null) Modifier.pointerInput(m.id) { detectTapGestures(onLongPress = { onReport() }) } else Modifier)
                        .padding(horizontal = 13.dp, vertical = 9.dp),
                    color = C.text, fontSize = 14.sp,
                )
            }
        }
    }
}

// ---------- Small parts ----------

@Composable
private fun Section(title: String) =
    Text(title, Modifier.padding(start = 18.dp, end = 18.dp, top = 22.dp, bottom = 10.dp), color = C.text, fontWeight = FontWeight.Bold, fontSize = 18.sp)

@Composable
private fun Pill(text: String, bg: Color, fg: Color, onClick: (() -> Unit)?, modifier: Modifier = Modifier) = Text(
    text, modifier.clip(CircleShape).background(bg).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 11.dp, vertical = 5.dp),
    color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
)

@Composable
private fun Chip(text: String, on: Boolean, onClick: () -> Unit) = Pill(text, if (on) C.text else C.field, if (on) C.bg else Color(0xFFCCCCD2), onClick, Modifier.height(32.dp))

@Composable
private fun AmberButton(text: String, onClick: () -> Unit) = Text(
    text, Modifier.clip(RoundedCornerShape(13.dp)).background(C.amber).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 11.dp),
    color = C.onAmber, fontWeight = FontWeight.Bold, fontSize = 14.sp,
)

@Composable
private fun SquareIcon(onClick: () -> Unit, icon: @Composable () -> Unit) =
    Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(C.field).clickable(onClick = onClick), contentAlignment = Alignment.Center) { icon() }

@Composable
private fun RoundIcon(onClick: () -> Unit, modifier: Modifier, icon: @Composable () -> Unit) =
    Box(modifier.size(40.dp).clip(CircleShape).background(Color(0x88000000)).clickable(onClick = onClick), contentAlignment = Alignment.Center) { icon() }

@Composable
private fun DateBadge(p: CommunityPost, modifier: Modifier) {
    val d = localTime(p.startsAt).date
    Column(modifier.clip(RoundedCornerShape(9.dp)).background(C.bg).padding(horizontal = 7.dp, vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(d.day.toString(), color = C.text, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 15.sp)
        Text(dayMonth(d).substringAfter(' ').uppercase(), color = C.text, fontSize = 9.sp, lineHeight = 10.sp)
    }
}

/** "Fri", or "Today" / "Tomorrow". */
private fun dayName(p: CommunityPost): String {
    val d = localTime(p.startsAt).date
    val today = todayHere()
    return when (d) { today -> "Today"; today.plus(1, DateTimeUnit.DAY) -> "Tomorrow"; else -> shortDay(d).substringBefore(' ') }
}

/** "Today · 4:00 pm", "Fri 18 Dec · 9:00 am". */
private fun shortWhen(p: CommunityPost, now: Long): String {
    val t = localTime(p.startsAt)
    val day = dayName(p).let { if (it == "Today" || it == "Tomorrow") it else shortDay(t.date) }
    return day + " · " + clock(t)
}

@Composable
private fun CampusPicker(current: String?, onPick: (String) -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("🎓", fontSize = 56.sp)
        Text("Which campus are you at?", Modifier.padding(top = 12.dp), color = C.text, fontWeight = FontWeight.Bold, fontSize = 22.sp, textAlign = TextAlign.Center)
        Text(
            "You'll see events for your campus and for all of Amity. This stays on your phone.",
            Modifier.padding(top = 6.dp, bottom = 20.dp), color = C.muted, fontSize = 14.sp, textAlign = TextAlign.Center,
        )
        Community.CAMPUSES.forEach { (id, name) ->
            Text(
                name, Modifier.padding(vertical = 5.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (id == current) C.amber else C.field)
                    .clickable { onPick(id) }.padding(16.dp),
                color = if (id == current) C.onAmber else C.text, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun Message(emoji: String, title: String, text: String, action: String?, onAction: (() -> Unit)?) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(emoji, fontSize = 56.sp)
        Text(title, Modifier.padding(top = 12.dp), color = C.text, fontWeight = FontWeight.Bold, fontSize = 20.sp, textAlign = TextAlign.Center)
        Text(text, Modifier.padding(top = 6.dp), color = C.muted, fontSize = 14.sp, textAlign = TextAlign.Center)
        if (action != null && onAction != null) Pill(action, C.amber, C.onAmber, onAction, Modifier.padding(top = 16.dp))
    }
}

/** Posters already loaded while the app is open. */
private val posterCache = mutableMapOf<String, ImageBitmap>()

/** A club's poster. [crop] fills the frame (tiles); otherwise the whole poster shows at its own shape (the event page). */
@Composable
private fun Poster(url: String, modifier: Modifier, crop: Boolean) {
    val img by produceState(posterCache[url], url) {
        if (value == null && url.isNotBlank()) value = Community.posterBytes(url)?.let { runCatching { it.decodeToImageBitmap() }.getOrNull() }?.also { posterCache[url] = it }
    }
    val bmp = img
    when {
        bmp == null -> Box(if (crop) modifier.background(C.field) else modifier.aspectRatio(0.8f).background(C.field))
        crop -> Image(bmp, null, modifier, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
        else -> Image(bmp, null, modifier.aspectRatio(bmp.width.toFloat() / bmp.height), contentScale = ContentScale.FillWidth)
    }
}

/** What the Community tab shows until it launches (Android release builds still have the tab). */
@Composable
fun CommunityComingSoon() = ClockdownTheme(darkTheme = true) {
    Box(Modifier.fillMaxSize().background(C.bg)) { Message("👋", "Coming soon", "A place for your campus is on its way.", null, null) }
}
