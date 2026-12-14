@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalResourceApi::class)

package com.rishabh.clockdown

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.decodeToImageBitmap

/**
 * The Community tab: campus events from the moderator. The student picks a campus once ([campus], saved by the app);
 * [load] reads the feed (the demo passes made-up posts); [onLoaded] lets the app mark what was shown as seen, so the
 * background check won't announce it again; [onAdd] opens the timer editor filled in from the event.
 */
@Composable
fun CommunityTab(
    campus: String?,
    onCampus: (String) -> Unit,
    debug: Boolean,
    onAdd: (CommunityPost) -> Unit,
    load: suspend () -> List<CommunityPost>? = { Community.fetch() },
    onLoaded: (List<CommunityPost>) -> Unit = {},
) {
    var picking by remember { mutableStateOf(campus == null) }
    var posts by remember { mutableStateOf<List<CommunityPost>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) {
        loading = true
        val got = load()
        failed = got == null
        if (got != null) { posts = got; onLoaded(got) }
        loading = false
    }
    val now = nowMillis()
    val shown = posts?.let { Community.visible(it, campus, debug, now) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Community", style = MaterialTheme.typography.headlineMedium)
                        Community.campusName(campus)?.let {
                            Text(
                                "$it · Change", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.clickable { picking = true },
                            )
                        }
                    }
                },
                actions = {
                    if (!picking) IconButton(onClick = { reload++ }, enabled = !loading) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh") }
                },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                picking -> CampusPicker(campus) { onCampus(it); picking = false }
                shown == null && loading -> BusyIndicator(Modifier.align(Alignment.Center))
                shown == null -> Message("📡", "Couldn't load events", "Check your internet and try again.", "Try again") { reload++ }
                shown.isEmpty() -> Message("🎪", "No events right now", "When clubs post events for your campus, they show up here.", null, null)
                else -> LazyColumn(contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (failed) item { Text("Offline: showing what was loaded earlier.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    items(shown, key = { it.id }) { PostCard(it, now, onAdd) }
                }
            }
        }
    }
}

@Composable
private fun CampusPicker(current: String?, onPick: (String) -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("🎓", fontSize = 56.sp)
        Spacer(Modifier.height(12.dp))
        Text("Which campus are you at?", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(
            "You'll see events for your campus and for all of Amity. This stays on your phone.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 20.dp),
        )
        Community.CAMPUSES.forEach { (id, name) ->
            val pick = { onPick(id) }
            if (id == current) Button(onClick = pick, Modifier.fillMaxWidth().padding(vertical = 4.dp)) { Text(name) }
            else OutlinedButton(onClick = pick, Modifier.fillMaxWidth().padding(vertical = 4.dp)) { Text(name) }
        }
    }
}

@Composable
private fun Message(emoji: String, title: String, text: String, action: String?, onAction: (() -> Unit)?) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(emoji, fontSize = 56.sp)
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        if (action != null && onAction != null) TextButton(onClick = onAction, Modifier.padding(top = 8.dp)) { Text(action) }
    }
}

@Composable
private fun PostCard(p: CommunityPost, now: Long, onAdd: (CommunityPost) -> Unit) {
    val uri = LocalUriHandler.current
    var open by remember(p.id) { mutableStateOf(false) }
    val start = localTime(p.startsAt)
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (p.posterUrl.isNotBlank()) Poster(p.posterUrl)
        Column(Modifier.padding(16.dp)) {
            val tags = listOfNotNull(
                if (p.pinned(now)) "📌 Pinned" else null,
                if (p.campus == "all") "All Amity" else null,
                if (p.campus == "test") "Test" else null,
                if (p.startsAt <= now) "Happening now" else null,
            )
            if (tags.isNotEmpty()) Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) { tags.forEach { Tag(it) } }
            Row(verticalAlignment = Alignment.Top) {
                // A calendar-page tile: the day and month at a glance.
                Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(14.dp), modifier = Modifier.width(56.dp)) {
                    Column(Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(start.date.day.toString(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        Text(dayMonth(start.date).substringAfter(' ').uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
                Column(Modifier.padding(start = 14.dp).weight(1f)) {
                    Text(p.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    if (p.organiser.isNotBlank()) Text(p.organiser, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    Text("🕒 " + Community.whenText(p), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    if (p.venue.isNotBlank()) Text("📍 " + p.venue, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (p.description.isNotBlank()) Text(
                p.description, style = MaterialTheme.typography.bodyMedium,
                maxLines = if (open) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 12.dp).clickable { open = !open },
            )
            val canAdd = p.startsAt > now
            if (canAdd || p.registerUrl.isNotBlank()) Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canAdd) OutlinedButton(onClick = { onAdd(p) }) {
                    Icon(Icons.Filled.Add, contentDescription = null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Add to Clockdown")
                }
                if (p.registerUrl.isNotBlank()) Button(onClick = { runCatching { uri.openUri(p.registerUrl) } }) { Text("Register") }
            }
        }
    }
}

@Composable
private fun Tag(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/** Posters already loaded while the app is open. */
private val posterCache = mutableMapOf<String, ImageBitmap>()

@Composable
private fun Poster(url: String) {
    val img by produceState(posterCache[url], url) {
        if (value == null) value = httpFetch(url)?.let { runCatching { it.decodeToImageBitmap() }.getOrNull() }?.also { posterCache[url] = it }
    }
    val shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    img?.let {
        Image(
            it, contentDescription = null, contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(shape),
        )
    } ?: Box(Modifier.fillMaxWidth().height(160.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest))
}

/** What the Community tab shows until it launches (Android release builds still have the tab). */
@Composable
fun CommunityComingSoon() {
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { TopAppBar(title = { Text("Community", style = MaterialTheme.typography.headlineMedium) }) },
    ) { padding ->
        Box(Modifier.padding(padding)) { Message("👋", "Coming soon", "A place for your campus is on its way.", null, null) }
    }
}
