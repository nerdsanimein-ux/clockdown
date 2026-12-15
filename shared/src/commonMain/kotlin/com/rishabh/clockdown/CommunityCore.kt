@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.rishabh.clockdown

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.time.Instant

/** One message in an event room: [from] is the sender's anonymous name ("Calm Otter"). */
data class ChatMessage(val from: String, val text: String, val mine: Boolean = false, val id: String = "", val at: Long = 0)

/** One event in the Community feed, as the moderator posted it (see tools/community). */
data class CommunityPost(
    val id: String,
    val campus: String,
    val title: String,
    val organiser: String = "",
    val venue: String = "",
    val description: String = "",
    val startsAt: Long,
    val endsAt: Long? = null,
    val posterUrl: String = "",
    val registerUrl: String = "",
    val pinnedUntil: Long? = null,
    val notify: Boolean = false,
    /** One of [Community.CATEGORIES], or blank. */
    val category: String = "",
    /** As the moderator wrote it: "Free", "₹199 fest pass"; blank means free. */
    val price: String = "",
) {
    fun pinned(now: Long) = (pinnedUntil ?: 0) > now
    private val end get() = endsAt ?: (startsAt + 3 * 3_600_000L)
    /** Still worth showing: not over yet (an event with no end counts as three hours long). */
    fun current(now: Long) = end > now
    /** Happening right now: its room is open. */
    fun live(now: Long) = startsAt <= now && now < end
    val priceText get() = price.ifBlank { "Free" }
    /** "Add to Clockdown": a new timer filled in from the event, opened in the editor so the student can change it first. */
    fun toTimer() = Event(name = title, startMillis = startsAt, endMillis = endsAt, room = venue.ifBlank { null }, emoji = "🎉")
}

/**
 * The Community feed: campus events posted by a moderator, read straight from Firestore's web API. Students never sign in
 * and nothing about them is sent: the app only reads.
 */
object Community {
    /** On in release builds from launch day. Until then the tab shows only in debug builds. */
    const val LIVE = false
    /** The Firebase project (Firebase console → Project settings). */
    const val PROJECT = "clockdown-44250"

    /** Campuses a student can pick ("other" sees only All Amity posts). */
    val CAMPUSES = listOf("gurugram" to "Amity Gurugram", "other" to "Another Amity campus")
    fun campusName(id: String?) = CAMPUSES.firstOrNull { it.first == id }?.second
    val CATEGORIES = listOf("Fests", "Music", "Tech", "Sports", "Arts", "Workshops")

    /** "in 3 days", "in 2h 14m", "in 5m", or "Live now". */
    fun inText(p: CommunityPost, now: Long): String {
        val ms = p.startsAt - now
        val days = ms / 86_400_000L
        val h = ms % 86_400_000L / 3_600_000L
        val m = ms % 3_600_000L / 60_000L
        return when {
            p.live(now) -> "Live now"
            days == 1L -> "in 1 day"
            days > 1 -> "in $days days"
            h > 0 -> "in ${h}h ${m}m"
            else -> "in ${m.coerceAtLeast(1)}m"
        }
    }

    private const val QUERY = """{"structuredQuery":{"from":[{"collectionId":"events"}],"where":{"fieldFilter":{"field":{"fieldPath":"status"},"op":"EQUAL","value":{"stringValue":"live"}}},"limit":300}}"""
    private val url get() = "https://firestore.googleapis.com/v1/projects/$PROJECT/databases/(default)/documents:runQuery"

    /** Every live post, or null if the feed couldn't be read (offline, or the project isn't set up yet). */
    suspend fun fetch(): List<CommunityPost>? =
        if (PROJECT == "FILL_ME") null else httpFetch(url, QUERY)?.decodeToString()?.let { runCatching { parse(it) }.getOrNull() }

    /** A poster's bytes: "fs:<id>" is a JPEG data URL in Firestore's posters collection (free plan); else a web address. */
    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    suspend fun posterBytes(url: String): ByteArray? {
        if (!url.startsWith("fs:")) return httpFetch(url)
        val json = httpFetch("https://firestore.googleapis.com/v1/projects/$PROJECT/databases/(default)/documents/posters/${url.drop(3)}")?.decodeToString() ?: return null
        val data = runCatching { Json.parseToJsonElement(json).jsonObject["fields"]!!.jsonObject["data"]!!.jsonObject["stringValue"]!!.jsonPrimitive.content }.getOrNull() ?: return null
        return runCatching { kotlin.io.encoding.Base64.decode(data.substringAfter("base64,")) }.getOrNull()
    }

    /** Firestore's runQuery answer: a JSON array of {document: {name, fields}} (plus a bare {readTime} when nothing matched). */
    fun parse(json: String): List<CommunityPost> = Json.parseToJsonElement(json).jsonArray.mapNotNull { row ->
        val d = row.jsonObject["document"]?.jsonObject ?: return@mapNotNull null
        val f = d["fields"]?.jsonObject ?: return@mapNotNull null
        fun value(k: String, type: String) = (f[k] as? JsonObject)?.get(type)?.jsonPrimitive?.content
        fun s(k: String) = value(k, "stringValue").orEmpty()
        fun t(k: String) = value(k, "timestampValue")?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() }
        CommunityPost(
            id = d["name"]!!.jsonPrimitive.content.substringAfterLast('/'),
            campus = s("campus"), title = s("title").ifBlank { return@mapNotNull null },
            organiser = s("organiser"), venue = s("venue"), description = s("description"),
            startsAt = t("startsAt") ?: return@mapNotNull null, endsAt = t("endsAt"),
            posterUrl = s("posterUrl"), registerUrl = s("registerUrl"), pinnedUntil = t("pinnedUntil"),
            notify = value("notify", "booleanValue") == "true",
            category = s("category"), price = s("price"),
        )
    }

    /** What a student at [campus] sees: their campus and All Amity (and test posts in debug builds), current ones only,
     * pinned first, then soonest first. */
    fun visible(posts: List<CommunityPost>, campus: String?, debug: Boolean, now: Long): List<CommunityPost> =
        posts.filter { (it.campus == "all" || it.campus == campus || (debug && it.campus == "test")) && it.current(now) }
            .sortedWith(compareBy({ !it.pinned(now) }, { it.startsAt }))

    /**
     * The background check: which visible posts to announce, and the ids to remember as seen. The very first check
     * ([seen] null) announces nothing, so a student doesn't get every existing event at once.
     */
    fun fresh(posts: List<CommunityPost>, campus: String?, debug: Boolean, now: Long, seen: Set<String>?): Pair<List<CommunityPost>, Set<String>> {
        val shown = visible(posts, campus, debug, now)
        val ids = shown.map { it.id }.toSet()
        if (seen == null) return emptyList<CommunityPost>() to ids
        return shown.filter { it.notify && it.id !in seen }.take(3) to ids
    }

    /** "Sat 20 Dec, 10:00 am – 1:00 pm" (the end only when it's the same day). */
    fun whenText(p: CommunityPost): String {
        val s = localTime(p.startsAt)
        val e = p.endsAt?.let { localTime(it) }
        val end = when {
            e == null -> ""
            e.date == s.date -> " – " + clock(e)
            else -> " – " + shortDay(e.date) + ", " + clock(e)
        }
        return shortDay(s.date) + ", " + clock(s) + end
    }
}

/** One HTTPS request ([body] null = GET, else a JSON POST; [cookie] sent as the Cookie header). Null on any failure. */
expect suspend fun httpFetch(url: String, body: String? = null, cookie: String? = null): ByteArray?
