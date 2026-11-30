@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.rishabh.clockdown

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlin.time.Instant

// The LMS (Amity's Moodle): its data types, the Due soon logic, and reading Amizone's and Moodle's pages. Shared by both apps.

// The LMS (Amity's Moodle) data lives only on this phone: in the app's private "lms_data" preferences, which backups exclude
// (see backup_rules.xml), wiped on sign-out, never in a log, a crash report or any other network call.

/** What Moodle itself says about a submission, reduced to what the app has to decide on. The words shown are always Moodle's own. */
enum class SubStatus { SUBMITTED, DRAFT, NONE, OTHER }

/** One thing in a course (a file, a link, a quiz, an assignment...). Its page is `mod/<type>/view.php?id=<cmid>`. */
data class LmsItem(
    val cmid: Int, val type: String, val name: String, val badge: String?,
    /** The teacher's short note under the item ("study material", the assignment's question...), as plain text. */
    val note: String? = null,
    /** Moodle's own date lines for it ("Opened: ... · Due: ..."), as plain text. */
    val dates: String? = null,
    /** For a "video" (a YouTube video in a section's description, not a Moodle activity): its YouTube address. */
    val url: String? = null,
) {
    val path get() = "mod/$type/view.php?id=$cmid"
}

data class LmsSection(val number: Int, val title: String, val items: List<LmsItem>)

/** A course's leaderboard, from Amity's rank tracker (the "Leader Board" button on Moodle's course page). Read on demand, never saved. */
data class LmsBoard(val rank: Int?, val students: Int?, val modulesDone: Int?, val modulesTotal: Int?, val percent: String?, val rows: List<LmsBoardRow>)

data class LmsBoardRow(val rank: Int, val name: String, val percent: String, val me: Boolean)

/** [sections] is empty and [readAt] 0 until the course's own page has been read. */
data class LmsCourse(val id: Int, val name: String, val shortName: String, val sections: List<LmsSection>, val readAt: Long)

/**
 * One assignment. The dates come from the course page; everything under them from the assignment's own page, so those are
 * null until it has been read. [statusText] is Moodle's exact words ("Draft (not submitted)"); [status] is only the
 * app's reading of them, and is SUBMITTED only when Moodle says so.
 */
data class LmsAssign(
    val cmid: Int, val courseId: Int, val name: String,
    val openText: String?, val dueText: String?, val openMs: Long?, val dueMs: Long?,
    val statusText: String?, val status: SubStatus?, val gradingText: String?, val remainingText: String?, val modifiedText: String?,
    val comments: Int?, val intro: String, val feedback: List<Pair<String, String>>, val fetchedAt: Long,
    /** "assign", or another activity with a deadline that only Moodle's Timeline told us about ("quiz", ...). */
    val type: String = "assign",
) {
    /** Not submitted as far as Moodle has told us (an unread page counts as not submitted: better a reminder too many). */
    val pending get() = status != SubStatus.SUBMITTED
    val isAssign get() = type == "assign"
    val path get() = "mod/$type/view.php?id=$cmid"
    val uploadPath get() = "mod/assign/view.php?id=$cmid&action=editsubmission"
}

/**
 * One of Moodle's own notifications (the bell on the LMS website): an announcement or forum post, a grade, feedback, a
 * submission receipt. [text] and [title] are Moodle's words; [url] is the page it points to.
 */
data class LmsUpdate(val id: Long, val at: Long, val kind: String, val title: String, val text: String, val url: String?, val read: Boolean)

/** [updatedAt] is when everything was last read cleanly; [partial] means the latest read could not read some page. */
data class LmsSnapshot(
    val base: String, val semester: String, val updatedAt: Long, val partial: Boolean,
    val courses: List<LmsCourse>, val assigns: List<LmsAssign>, val updates: List<LmsUpdate> = emptyList(),
) {
    fun course(id: Int) = courses.firstOrNull { it.id == id }
    fun assign(cmid: Int) = assigns.firstOrNull { it.cmid == cmid }
    fun courseOf(a: LmsAssign) = course(a.courseId)
    fun pendingIn(courseId: Int) = assigns.count { it.courseId == courseId && it.pending }
    fun itemCount() = courses.sumOf { c -> c.sections.sumOf { it.items.size } }
}

enum class DueGroup(val label: String) { OVERDUE("Overdue"), TODAY("Today"), WEEK("This week"), LATER("Later") }

/** The "Due soon" list: what is pending, grouped by how soon, and what is already handed in. Pure, so every edge can be tested. */
object LmsDue {
    fun group(a: LmsAssign, now: Long, zone: TimeZone): DueGroup {
        val due = a.dueMs ?: return DueGroup.LATER
        if (due < now) return DueGroup.OVERDUE
        val today = Instant.fromEpochMilliseconds(now).toLocalDateTime(zone).date
        val day = Instant.fromEpochMilliseconds(due).toLocalDateTime(zone).date
        return when {
            day == today -> DueGroup.TODAY
            day <= today.plus(7, DateTimeUnit.DAY) -> DueGroup.WEEK
            else -> DueGroup.LATER
        }
    }

    private val order = compareBy<LmsAssign>({ it.dueMs ?: Long.MAX_VALUE }, { it.name })

    fun grouped(assigns: List<LmsAssign>, now: Long, zone: TimeZone): Map<DueGroup, List<LmsAssign>> =
        assigns.filter { it.pending }.sortedWith(order).groupBy { group(it, now, zone) }

    fun submitted(assigns: List<LmsAssign>) = assigns.filter { !it.pending }.sortedWith(order)

    /** The next few not-yet-submitted assignments that are still open to hand in, soonest first (for the widget). */
    fun next(assigns: List<LmsAssign>, now: Long, max: Int) =
        assigns.filter { it.pending && (it.dueMs ?: Long.MAX_VALUE) >= now - OVERDUE_GRACE_MS }.sortedWith(order).take(max)

    /** A just-missed deadline stays visible for a day, so the widget doesn't silently drop what is now overdue. */
    const val OVERDUE_GRACE_MS = 24 * 3_600_000L
}

/** A page that loaded normally but isn't shaped like we expect: Moodle or Amizone changed. [kind] is a short label, never content. */
class LmsFormatException(val kind: String) : Exception(kind)

/** One of the Amizone Home page's "LMS" buttons: a hidden form that signs the student in to one semester's Moodle. */
class SsoForm(val label: String, val action: String, val fields: List<Pair<String, String>>)

/** What an assignment's own page says. Every text is Moodle's own words; nothing is interpreted except [status]. */
class AssignView(
    val statusText: String?, val status: SubStatus?, val gradingText: String?, val remainingText: String?, val modifiedText: String?,
    val comments: Int?, val intro: String, val feedback: List<Pair<String, String>>, val openText: String?, val dueText: String?,
)

class CoursePage(val sections: List<LmsSection>, val assignDates: Map<Int, Pair<String?, String?>>)

/** One entry of Moodle's Timeline (the dashboard's "what's due" list): something the student still has to do, with its deadline. */
class TimelineEvent(val cmid: Int, val courseId: Int, val type: String, val name: String, val dueMs: Long, val action: String?)

/** Reads Amizone's Home page and Moodle's pages. Pure text in, data out; throws [LmsFormatException] on anything unexpected. */
object LmsParse {
    private val tagRx = Regex("<[^>]*>")
    private val spaceRx = Regex("\\s+")

    /** Visible text of a bit of HTML: tags dropped, entities decoded, whitespace squeezed. */
    fun text(html: String): String = decode(tagRx.replace(html.replace(Regex("(?i)<br\\s*/?>|</p>|</div>|</li>"), "\n"), " "))
        .lines().joinToString("\n") { it.replace(spaceRx, " ").trim() }.replace(Regex("\n{3,}"), "\n\n").trim()

    /** Same, on one line. */
    fun oneLine(html: String): String = text(html).replace(spaceRx, " ").trim()

    fun decode(s: String): String = s.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&#039;", "'").replace("&#39;", "'").replace("&apos;", "'")
        .replace(Regex("&#(\\d+);")) { m -> m.groupValues[1].toIntOrNull()?.let(::codePoint) ?: m.value }
        .replace(Regex("&#x([0-9a-fA-F]+);")) { m -> m.groupValues[1].toIntOrNull(16)?.let(::codePoint) ?: m.value }
        .replace("&amp;", "&")

    /** One Unicode code point as text, or null when it isn't a valid one. */
    private fun codePoint(cp: Int): String? = when {
        cp < 0 || cp > 0x10FFFF || cp in 0xD800..0xDFFF -> null
        cp <= 0xFFFF -> cp.toChar().toString()
        else -> (cp - 0x10000).let { charArrayOf((0xD800 + (it shr 10)).toChar(), (0xDC00 + (it and 0x3FF)).toChar()).concatToString() }
    }

    /** An attribute of one opening tag, quoted either way (Amizone writes 'single', Moodle "double"). */
    fun attr(tag: String, name: String): String? =
        Regex("\\s${Regex.escape(name)}\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))", RegexOption.IGNORE_CASE).find(tag)
            ?.let { m -> (m.groups[1] ?: m.groups[2] ?: m.groups[3])!!.value }?.let { decode(it) }

    // ------------------------------------------------------------ Amizone Home: the LMS buttons

    private val formRx = Regex("(?s)<form\\b([^>]*)>(.*?)</form>", RegexOption.IGNORE_CASE)
    private val inputRx = Regex("<input\\b[^>]*>", RegexOption.IGNORE_CASE)

    /** Every form on the page that posts to a `.../submit.php` (the LMS buttons), in page order. */
    fun ssoForms(html: String): List<SsoForm> = formRx.findAll(html).mapNotNull { m ->
        val tag = "<form" + m.groupValues[1]
        val action = attr(tag, "action") ?: return@mapNotNull null
        if (!action.substringBefore('?').endsWith("/submit.php")) return@mapNotNull null
        val fields = inputRx.findAll(m.groupValues[2]).mapNotNull { i ->
            val name = attr(i.value, "name") ?: return@mapNotNull null
            if (!(attr(i.value, "type") ?: "text").equals("hidden", true)) null else name to (attr(i.value, "value") ?: "")
        }.toList()
        SsoForm(oneLine(m.groupValues[2]), action, fields)
    }.toList()

    private val semesterRx = Regex("(\\d{4})\\s*-\\s*(\\d{4})\\s*/\\s*(Odd|Even)", RegexOption.IGNORE_CASE)

    /** Within an academic year, Odd (July to December) comes before Even (January to June). Higher = more recent. */
    fun semesterRank(label: String): Int? = semesterRx.find(label)?.let {
        it.groupValues[1].toInt() * 10 + if (it.groupValues[3].equals("odd", true)) 0 else 1
    }

    /** The current semester's form: the most recent labelled one. Never a fixed path. */
    fun currentSemester(forms: List<SsoForm>): SsoForm? = forms.maxByOrNull { semesterRank(it.label) ?: -1 }

    /**
     * Where posting this form is allowed to go: https, an amizone.net host, one folder, `/submit.php`. The Home page decides
     * the folder, but it can never send us to some other site. Returns the folder's address ("https://host/moodle_26odd"), or null.
     */
    fun ssoBase(action: String): String? {
        // https, a host with no port or sign-in part, a path, and no query or fragment.
        val u = Regex("^https://([A-Za-z0-9.-]+)(/[^?#]*)$").matchEntire(action) ?: return null
        val host = u.groupValues[1].lowercase()
        if (!(host == "amizone.net" || host.endsWith(".amizone.net"))) return null
        val m = Regex("^/([A-Za-z0-9_.-]+)/submit\\.php$").matchEntire(u.groupValues[2]) ?: return null
        return "https://$host/${m.groupValues[1]}"
    }

    // ------------------------------------------------------------ Moodle: signed-in checks

    fun sesskey(html: String): String? = Regex("\"sesskey\"\\s*:\\s*\"([^\"]+)\"").find(html)?.groupValues?.get(1)

    /** Moodle's own page config says who is signed in: 0 for a guest, null when the page has no such config. */
    fun userId(html: String): Int? = Regex("\"userId\"\\s*:\\s*(\\d+)").find(html)?.groupValues?.get(1)?.toInt()

    fun isLoginPage(html: String) = html.contains("name=\"logintoken\"")

    /** The enrolled-courses answer of Moodle's own AJAX service: (id, full name, short name). */
    fun courses(json: String): List<Triple<Int, String, String>> {
        val root = ajaxFirst(json) ?: throw LmsFormatException("courses-api")
        if (root.optBoolean("error", true)) throw LmsFormatException("courses-api")
        val arr = root.obj("data")?.arr("courses") ?: throw LmsFormatException("courses-api")
        return arr.map { it as? JsonObject ?: throw LmsFormatException("courses-api") }.map { c ->
            Triple(c.optInt("id") ?: throw LmsFormatException("courses-api"), oneLine(c.optString("fullname")).ifBlank { c.optString("shortname") }, oneLine(c.optString("shortname")))
        }
    }

    /** True when Moodle's AJAX answer says the session is gone (or its key is stale), so signing on again is the fix. */
    fun ajaxSaysSignedOut(json: String): Boolean = try {
        val code = (Json.parseToJsonElement(json.trim().removePrefix("[").removeSuffix("]")) as JsonObject).obj("exception")?.optString("errorcode").orEmpty()
        code == "servicerequireslogin" || code == "requireloginerror" || code == "invalidsesskey" || code == "sessionerroruser"
    } catch (e: Exception) { false }

    /**
     * Moodle's Timeline answer (core_calendar_get_action_events_by_timesort). Moodle itself drops an entry once it is done (a
     * quiz attempted, an assignment handed in), so being in here means "still to do". One entry per activity: its last deadline.
     */
    fun timeline(json: String): List<TimelineEvent> {
        val root = ajaxFirst(json) ?: throw LmsFormatException("timeline-api")
        if (root.optBoolean("error", true)) throw LmsFormatException("timeline-api")
        val arr = root.obj("data")?.arr("events") ?: throw LmsFormatException("timeline-api")
        return arr.mapNotNull { it as? JsonObject }.mapNotNull { e ->
            val type = e.optString("modulename").ifBlank { return@mapNotNull null }
            val cmid = Regex("[?&]id=(\\d+)").find(e.optString("url"))?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
            val courseId = e.obj("course")?.let { it.optInt("id") ?: 0 } ?: return@mapNotNull null
            val name = oneLine(e.optString("activityname")).ifBlank { oneLine(e.optString("name")) }
            TimelineEvent(cmid, courseId, type, name, (e.optLong("timesort") ?: 0) * 1000, e.obj("action")?.optString("name")?.let { oneLine(it) }?.ifBlank { null })
        }.groupBy { it.cmid }.map { (_, list) -> list.maxBy { it.dueMs } }
    }

    /** Moodle's notifications (message_popup_get_popup_notifications), newest first. "New sign in" notices are left out: they say nothing about a course. */
    fun notifications(json: String): List<LmsUpdate> {
        val root = ajaxFirst(json) ?: throw LmsFormatException("notifications-api")
        if (root.optBoolean("error", true)) throw LmsFormatException("notifications-api")
        val arr = root.obj("data")?.arr("notifications") ?: throw LmsFormatException("notifications-api")
        return arr.map { it as? JsonObject ?: throw LmsFormatException("notifications-api") }.filterNot { n ->
            n.optBoolean("deleted", false) || (n.optString("component") == "moodle" && n.optString("eventtype") == "newlogin")
        }.map { n ->
            LmsUpdate(
                id = n.optLong("id") ?: throw LmsFormatException("notifications-api"), at = (n.optLong("timecreated") ?: 0) * 1000, kind = n.optString("component"),
                // A forum post is named by its topic; anything else (a submission receipt, a grade) by Moodle's whole sentence,
                // so "You have submitted ... for Assignment" never reads like an assignment still to do.
                title = (if (n.optString("component") == "mod_forum") oneLine(n.optString("contexturlname")) else "").ifBlank { oneLine(n.optString("subject")) },
                text = oneLine(n.optString("smallmessage")).ifBlank { oneLine(n.optString("subject")) },
                url = n.optString("contexturl").takeIf { it.startsWith("https://") }, read = n.optBoolean("read", false),
            )
        }.sortedByDescending { it.at }
            // Moodle re-sends the same post's notification day after day: one row per page, the newest, unread if any copy is.
            .groupBy { it.url ?: "id:${it.id}" }.values.map { same -> same.first().copy(read = same.all { it.read }) }
    }

    private val weekdays = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
    private val months = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")

    /** A deadline written the way Moodle writes it ("Thursday, 22 October 2026, 4:20 PM"), so it reads the same as dates taken from pages. */
    fun moodleText(ms: Long, zone: TimeZone = AMIZONE_TZ): String {
        val t = Instant.fromEpochMilliseconds(ms).toLocalDateTime(zone)
        val h12 = (t.hour % 12).let { if (it == 0) 12 else it }
        return "${weekdays[t.dayOfWeek.ordinal]}, ${t.dayOfMonth} ${months[t.month.ordinal]} ${t.year}, $h12:${t.minute.toString().padStart(2, '0')} ${if (t.hour < 12) "AM" else "PM"}"
    }

    // ------------------------------------------------------------ Moodle: a course page

    private val liRx = Regex("<li\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val typeRx = Regex("\\bmodtype_([a-z0-9_]+)")

    fun coursePage(html: String): CoursePage {
        val tags = liRx.findAll(html).filter { attr(it.value, "data-for").let { f -> f == "section" || f == "cmitem" } }.toList()
        if (tags.none { attr(it.value, "data-for") == "section" }) throw LmsFormatException("course-format")

        class Open(val number: Int, val title: String, val items: MutableList<LmsItem> = mutableListOf())
        val done = mutableListOf<Open>()
        val videos = mutableSetOf<String>() // each video once per course, even if two sections show it
        var cur: Open? = null
        val dates = mutableMapOf<Int, Pair<String?, String?>>()
        for ((n, t) in tags.withIndex()) {
            val region = html.substring(t.range.last + 1, tags.getOrNull(n + 1)?.range?.first ?: html.length)
            if (attr(t.value, "data-for") == "section") {
                val number = attr(t.value, "data-number")?.toIntOrNull() ?: done.size + (if (cur != null) 1 else 0)
                cur?.let { done += it }
                cur = Open(number, sectionTitle(region)).also { s ->
                    // YouTube videos the teacher put in the section's own description (they aren't activities).
                    sectionVideos(region).filter { videos.add(it.first) }.forEach { (id, title) ->
                        s.items += LmsItem(-(id.hashCode().mod(1_000_000_000) + 1), "video", title, null, url = "https://www.youtube.com/watch?v=$id")
                    }
                }
                continue
            }
            val section = cur ?: continue
            val cmid = attr(t.value, "data-id")?.toIntOrNull() ?: continue
            val type = typeRx.find(t.value)?.groupValues?.get(1) ?: continue
            val name = Regex("(?s)class=\"[^\"]*\\binstancename\\b[^\"]*\"[^>]*>(.*?)</span>\\s*</a>").find(region)
                ?.groupValues?.get(1)?.let { oneLine(it.replace(Regex("(?s)<span class=\"[^\"]*accesshide[^\"]*\".*?</span>"), "")) }
            // A label or a bare text block has no link and nothing to open: leave it out.
            if (name.isNullOrBlank() || !Regex("href=\"[^\"]*mod/$type/view\\.php").containsMatchIn(region)) continue
            val badge = Regex("(?s)class=\"[^\"]*\\bactivitybadge\\b[^\"]*\"[^>]*>(.*?)</span>").find(region)?.groupValues?.get(1)?.let { oneLine(it) }?.ifBlank { null }
            val shownDates = activityDates(region)
            section.items += LmsItem(cmid, type, name, badge, itemNote(region), shownDates.entries.joinToString(" · ") { (k, v) -> k.replaceFirstChar(Char::uppercase) + ": " + v }.ifBlank { null })
            if (type == "assign") dates[cmid] = shownDates.let { it["opened"] to it["due"] }
        }
        cur?.let { done += it }
        return CoursePage(done.map { LmsSection(it.number, it.title, it.items.toList()) }, dates)
    }

    /** The heading of a section: its `sectionname` heading (the rest of the header is screen-reader labels and buttons). */
    private fun sectionTitle(region: String): String {
        val end = listOf("data-for=\"sectioninfo\"", "data-for=\"cmlist\"").map { region.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: region.length
        val h = Regex("(?s)<h\\d\\b[^>]*\\bsectionname\\b[^>]*>(.*?)</h\\d>").find(region.substring(0, end))
        return h?.let { oneLine(it.groupValues[1]) }.orEmpty().take(120)
    }

    // ------------------------------------------------------------ Amity's rank tracker: a course's leaderboard

    private fun classText(html: String, cls: String) =
        Regex("(?s)class=\"[^\"]*\\b${Regex.escape(cls)}\\b[^\"]*\"[^>]*>(.*?)</(?:div|span)>").find(html)?.groupValues?.get(1)?.let { oneLine(it) }

    /** `local/rank_tracker/get_widget.php`: `{"success":true,"html":"..."}`, the panel Moodle shows. */
    fun leaderboard(json: String): LmsBoard {
        val html = try { (Json.parseToJsonElement(json) as? JsonObject)?.takeIf { it.optBoolean("success", false) }?.optString("html") } catch (e: Exception) { null }
            ?: throw LmsFormatException("leaderboard-api")
        val modules = Regex("(\\d+)\\s*/\\s*(\\d+)\\s*modules").find(html)
        val medals = mapOf("🥇" to 1, "🥈" to 2, "🥉" to 3)
        val rows = html.split(Regex("(?=<div class=\"rkt-all-row)")).drop(1).mapIndexedNotNull { i, row ->
            // The page's own "you" tag sits inside the name; the app marks you itself.
            val name = classText(row.replace(Regex("<span class=\"rkt-you-tag\"[^>]*>.*?</span>"), ""), "rkt-all-name") ?: return@mapIndexedNotNull null
            val rank = classText(row, "rkt-rank-sm")?.toIntOrNull() ?: medals[classText(row, "rkt-medal")] ?: (i + 1)
            LmsBoardRow(rank, name.trimEnd('-', '.', ' '), classText(row, "rkt-all-score").orEmpty(), "rkt-lb-me" in row.substringBefore('>'))
        }
        val rank = classText(html, "rkt-rank-num")?.filter(Char::isDigit)?.toIntOrNull()
        if (rank == null && rows.isEmpty()) throw LmsFormatException("leaderboard-format")
        return LmsBoard(
            rank, classText(html, "rkt-rank-sub")?.filter(Char::isDigit)?.toIntOrNull(),
            modules?.groupValues?.get(1)?.toIntOrNull(), modules?.groupValues?.get(2)?.toIntOrNull(),
            classText(html, "rkt-score-line")?.let { Regex("[\\d.]+%").find(it)?.value }, rows,
        )
    }

    // A YouTube address in any of the shapes Moodle's pages hold it (a link, an embed, or video.js's escaped `\/` JSON).
    private val youtubeRx = Regex("""(?:youtube\.com\\?/(?:watch\?v=|embed\\?/)|youtu\.be\\?/)([A-Za-z0-9_-]{11})""")

    /** (YouTube id, title) for each video in a section's description. The title is the "YouTube video: ..." line before it, if any. */
    fun sectionVideos(region: String): List<Pair<String, String>> {
        var from = 0
        return youtubeRx.findAll(region).mapNotNull { m ->
            val before = region.substring(from, m.range.first)
            from = m.range.last + 1
            val title = Regex("YouTube video:\\s*([^<]{3,160})", RegexOption.IGNORE_CASE).findAll(before).lastOrNull()?.groupValues?.get(1)?.let { oneLine(it) }
            m.groupValues[1] to (title ?: "Video")
        }.distinctBy { it.first }.toList()
    }

    /** The teacher's note under an item (Moodle's `activity-description`), as one line of plain text, or null. */
    fun itemNote(region: String): String? {
        val at = region.indexOf("activity-altcontent")
        if (at < 0) return null
        return oneLine(region.substring(region.indexOf('>', at) + 1)).take(400).ifBlank { null }
    }

    /** `<strong>Due:</strong> Wednesday, 14 October 2026, 2:00 PM` pairs, keyed by lower-case label ("opened", "due"). */
    fun activityDates(region: String): Map<String, String> {
        val at = region.indexOf("data-region=\"activity-dates\"")
        if (at < 0) return emptyMap()
        val block = region.substring(at, minOf(region.length, at + 1500))
        return Regex("(?s)<strong>\\s*([^<:]*?)\\s*:\\s*</strong>\\s*([^<]*?)\\s*</div>").findAll(block)
            .associate { it.groupValues[1].lowercase() to oneLine(it.groupValues[2]) }.filterValues { it.isNotBlank() }
    }

    // ------------------------------------------------------------ Moodle: an assignment page

    private val moodleDateRx = Regex("^([A-Za-z]+), (\\d{1,2}) ([A-Za-z]+) (\\d{4}), (\\d{1,2}):(\\d{2}) ([AaPp][Mm])$")

    /** "Wednesday, 14 October 2026, 2:00 PM" as Moodle prints it (Amity's site runs on Indian time), or null if it isn't that shape. */
    fun dateMs(text: String?, zone: TimeZone = AMIZONE_TZ): Long? = try {
        text?.replace('\u202F', ' ')?.replace('\u00A0', ' ')?.trim()?.let { s ->
            val m = moodleDateRx.matchEntire(s) ?: return null
            val (wd, d, mon, y, h, mi, ampm) = m.destructured
            val month = months.indexOfFirst { it.equals(mon, true) }.takeIf { it >= 0 } ?: return null
            val hour = h.toInt().takeIf { it in 1..12 } ?: return null
            val at = LocalDateTime(y.toInt(), month + 1, d.toInt(), hour % 12 + if (ampm.equals("pm", true)) 12 else 0, mi.toInt())
            // The weekday has to match the date, as java.time insisted.
            if (!weekdays[at.dayOfWeek.ordinal].equals(wd, true)) return null
            at.toInstant(zone).toEpochMilliseconds()
        }
    } catch (e: Exception) { null }

    /**
     * Moodle's words for the submission, read strictly. "Draft (not submitted)" contains the word "submitted", so a loose
     * match would show a draft as handed in; SUBMITTED needs Moodle's own "Submitted ..." wording (or its own CSS class for it).
     */
    fun statusOf(text: String?, cellClass: String? = null): SubStatus? {
        if (text == null) return null
        val t = text.lowercase().replace(spaceRx, " ").trim()
        return when {
            t.isEmpty() -> null
            "draft" in t -> SubStatus.DRAFT
            "not submitted" in t || "no submission" in t || "no attempt" in t || "have been made yet" in t || "nothing submitted" in t -> SubStatus.NONE
            t.startsWith("submitted") || cellClass?.contains("submissionstatussubmitted") == true -> SubStatus.SUBMITTED
            else -> SubStatus.OTHER
        }
    }

    private val rowRx = Regex("(?s)<tr\\b[^>]*>\\s*<th\\b[^>]*>(.*?)</th>\\s*<td\\b([^>]*)>(.*?)</td>", RegexOption.IGNORE_CASE)

    private fun rows(block: String) = rowRx.findAll(block).map { Triple(oneLine(it.groupValues[1]), it.groupValues[2], it.groupValues[3]) }.toList()

    /** A `<div ...>` block, found by its opening text, balanced over nested divs. */
    private fun divAt(html: String, marker: String): String? {
        val at = html.indexOf(marker)
        if (at < 0) return null
        val start = html.lastIndexOf("<div", at)
        if (start < 0) return null
        var depth = 0
        for (m in Regex("<div\\b|</div>", RegexOption.IGNORE_CASE).findAll(html, start)) {
            depth += if (m.value.startsWith("</")) -1 else 1
            if (depth == 0) return html.substring(start, m.range.last + 1)
        }
        return html.substring(start)
    }

    fun assignView(html: String): AssignView {
        val table = divAt(html, "submissionstatustable") ?: throw LmsFormatException("assign-format")
        val r = rows(table)
        val status = r.firstOrNull { it.first.equals("Submission status", true) } ?: throw LmsFormatException("assign-format")
        val statusText = oneLine(status.third)
        fun row(label: String) = r.firstOrNull { it.first.startsWith(label, true) }?.let { oneLine(it.third) }?.ifBlank { null }
        val comments = r.firstOrNull { it.first.startsWith("Submission comments", true) }?.let { Regex("\\((\\d+)\\)").find(oneLine(it.third))?.groupValues?.get(1)?.toIntOrNull() }
        val feedback = divAt(html, "class=\"feedback")?.let { rows(it).map { (l, _, v) -> l to oneLine(v) }.filter { it.second.isNotBlank() } }.orEmpty()
        val dates = activityDates(html)
        return AssignView(
            statusText = statusText.ifBlank { null }, status = statusOf(statusText, status.second),
            gradingText = row("Grading status"), remainingText = row("Time remaining"), modifiedText = row("Last modified")?.takeUnless { it == "-" },
            comments = comments, intro = divAt(html, "id=\"intro\"")?.let { text(it) }.orEmpty(), feedback = feedback,
            openText = dates["opened"], dueText = dates["due"],
        )
    }
}

// org.json's "opt" readings on kotlinx's JSON: missing or null gives the default, and a quoted number or boolean still counts.
private fun JsonObject.prim(key: String) = (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }
private fun JsonObject.optString(key: String) = prim(key)?.content.orEmpty()
private fun JsonObject.optBoolean(key: String, default: Boolean) = prim(key)?.booleanOrNull ?: default
private fun JsonObject.optInt(key: String) = prim(key)?.intOrNull
private fun JsonObject.optLong(key: String) = prim(key)?.longOrNull
private fun JsonObject.obj(key: String) = this[key] as? JsonObject
private fun JsonObject.arr(key: String) = this[key] as? JsonArray
/** The first answer of a Moodle AJAX call (`[{"error":false,"data":...}]`), or null when the reply isn't that. */
private fun ajaxFirst(json: String): JsonObject? = try { (Json.parseToJsonElement(json) as? JsonArray)?.firstOrNull() as? JsonObject } catch (e: Exception) { null }
