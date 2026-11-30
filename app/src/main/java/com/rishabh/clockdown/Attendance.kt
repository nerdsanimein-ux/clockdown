package com.rishabh.clockdown

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.datetime.toJavaLocalDate

// Attendance data lives only on this phone: in the app's private preferences (excluded from backups), never in a log,
// a crash report or any other network call. The only thing that ever leaves is a failure TYPE (see AttendanceSync).

/**
 * null = nothing to say (course not in the list, or not tracked). Today's class with no row yet is [ClassMark.NOT_MARKED].
 * Amizone's per-class timetable mark ([Event.amizoneMark]) wins: a history row covers back-to-back periods together
 * (present 1, absent 1 for a double period), so on its own it can't say WHICH period was missed.
 */
fun AttSnapshot.markFor(e: Event): ClassMark? {
    val c = course(e.courseCode)?.takeIf { it.tracked } ?: return null
    val at = java.time.Instant.ofEpochMilli(e.startMillis).atZone(AMIZONE_ZONE)
    val hhmm = at.toLocalTime().format(HHMM)
    val r = c.records.firstOrNull { it.date.toJavaLocalDate() == at.toLocalDate() && it.slots.any { s -> s.startsWith(hhmm) } }
    when (e.amizoneMark) {
        "A" -> return ClassMark.ABSENT
        "P" -> return if (r?.od == true) ClassMark.OD else ClassMark.PRESENT
    }
    if (r == null) return ClassMark.NOT_MARKED
    // A grouped row with both present and absent periods, and no per-class mark yet: don't guess.
    if (r.present > 0 && r.absent > 0 && r.slots.size > 1) return ClassMark.NOT_MARKED
    return when (r.mark) { Mark.PRESENT -> ClassMark.PRESENT; Mark.OD -> ClassMark.OD; Mark.ABSENT -> ClassMark.ABSENT; null -> ClassMark.NOT_MARKED }
}


val AMIZONE_ZONE: java.time.ZoneId = java.time.ZoneId.of("Asia/Kolkata")
private val HHMM = DateTimeFormatter.ofPattern("HH:mm")


/** The minimum to stay above (75 by default; 80 and 85 are one tap away). Every "classes needed" and "can miss" number uses it. */
val Context.attTarget get() = prefs.getInt("attTarget", 75)
/** The colour lines, as on Amizone's own chart: green above 85, yellow from 75, red below. */
val Context.attGreen get() = prefs.getInt("attGreen", 85)
val Context.attYellow get() = prefs.getInt("attYellow", 75)
val Context.attNotifyDontSkip get() = prefs.getBoolean("attNotifyDontSkip", true)
val Context.attNotifyMarks get() = prefs.getBoolean("attNotifyMarks", true)
val Context.attNotifyZone get() = prefs.getBoolean("attNotifyZone", true)
val Context.attUpdatedAt get() = prefs.getLong("attUpdated", 0)

/** The reason the last attendance refresh didn't work ("network", "format"), or null. Never any content. */
val Context.attFailure: String? get() = prefs.getString("attFailure", null)

fun Context.zoneOf(c: CourseAtt) = AttMath.zone(c.attended, c.total, attGreen, attYellow)

/** The one line that matters for a subject: what to attend to get back to the target, or how many can be missed. Short enough for a widget. */
fun attendanceAdvice(ctx: Context, c: CourseAtt): String {
    val t = ctx.attTarget
    return if (c.attended * 100 < t * c.total) AttMath.toReach(c.attended, c.total, t).let { "attend the next $it to reach $t%" }
    else AttMath.canMiss(c.attended, c.total, t).let { if (it == 0) "can't miss a class" else "can miss $it" }
}


/** Reading and writing the saved snapshot. */
object AttendanceStore {
    private const val KEY = "attJson"

    fun load(ctx: Context): AttSnapshot? = try {
        ctx.prefs.getString(KEY, null)?.let { fromJson(JSONObject(it)) }
    } catch (e: Exception) { null }

    fun save(ctx: Context, s: AttSnapshot) { ctx.prefs.edit().putString(KEY, toJson(s).toString()).putLong("attUpdated", s.updatedAt).apply() }

    fun clear(ctx: Context) {
        ctx.prefs.edit().remove(KEY).remove("attUpdated").remove("attFailure").remove("attTriedAt").remove("attRefreshing").apply()
    }

    fun toJson(s: AttSnapshot) = JSONObject().put("at", s.updatedAt).put("courses", JSONArray(s.courses.map { c ->
        JSONObject().put("code", c.code).put("name", c.name).put("cid", c.cid).put("sgid", c.sgid).put("via", c.via).put("tracked", c.tracked)
            .put("a", c.attended).put("t", c.total).put("records", JSONArray(c.records.map { r ->
                JSONObject().put("d", r.date.toString()).put("s", JSONArray(r.slots)).put("p", r.present).put("x", r.absent).put("od", r.od)
            }))
    }))

    fun fromJson(o: JSONObject) = AttSnapshot(
        (0 until o.getJSONArray("courses").length()).map { o.getJSONArray("courses").getJSONObject(it) }.map { c ->
            CourseAtt(
                c.getString("code"), c.getString("name"), c.optString("cid").ifBlank { null }.takeIf { !c.isNull("cid") },
                c.optString("sgid").ifBlank { null }.takeIf { !c.isNull("sgid") }, c.getBoolean("tracked"), c.getInt("a"), c.getInt("t"),
                c.getJSONArray("records").let { rs ->
                    (0 until rs.length()).map { rs.getJSONObject(it) }.map { r ->
                        ClassRecord(kotlinx.datetime.LocalDate.parse(r.getString("d")), r.getJSONArray("s").let { a -> (0 until a.length()).map(a::getString) }, r.getInt("p"), r.getInt("x"), r.getBoolean("od"))
                    }
                },
                c.optString("via", AttendanceParse.VIA_MY_COURSES), // saved before 2.2: always My Courses
            )
        },
        o.getLong("at"),
    )
}

/** What changed between two snapshots, for the two notifications. Pure. */
object AttendanceChanges {
    class MarkNote(val course: CourseAtt, val mark: Mark)
    class ZoneNote(val course: CourseAtt, val to: Zone)

    /** Rows that are new or changed, dated today or yesterday (a long-offline phone doesn't spray a week of old news). */
    fun marks(old: AttSnapshot, new: AttSnapshot, today: LocalDate): List<MarkNote> = new.courses.filter { it.tracked }.flatMap { c ->
        val before = old.course(c.code)?.records?.associate { it.key to it.mark }.orEmpty()
        c.records.filter { it.mark != null && !it.date.toJavaLocalDate().isBefore(today.minusDays(1)) && before[it.key] != it.mark }
            // A double period with any absence is news about the absence, not "Marked present".
            .map { MarkNote(c, if (it.absent > 0) Mark.ABSENT else it.mark!!) }
    }

    /** Only drops: a subject that moved to a worse zone. */
    fun drops(old: AttSnapshot, new: AttSnapshot, target: Int, yellow: Int): List<ZoneNote> = new.courses.filter { it.tracked && it.total > 0 }.mapNotNull { c ->
        val o = old.course(c.code)?.takeIf { it.tracked && it.total > 0 } ?: return@mapNotNull null
        val zOld = AttMath.zone(o.attended, o.total, target, yellow)
        val zNew = AttMath.zone(c.attended, c.total, target, yellow)
        if (zNew.ordinal > zOld.ordinal) ZoneNote(c, zNew) else null
    }
}

enum class AttResult(val message: String) {
    OK("Attendance updated"),
    NO_SESSION("Not signed in to Amizone"),
    EXPIRED("Amizone sign-in needed"),
    FAILED("Couldn't reach Amizone"),
    UNREADABLE("Attendance couldn't be read right now"),
}

object AttendanceSync {
    private const val PAUSE_MS = 400L // between a course's history requests: gentle on Amizone

    /**
     * Blocking; off the main thread. Gentle by design: ONE request for the course list, then a course's history only when
     * its counts changed since last time. All or nothing: if any step fails, what was last saved stays exactly as it was.
     * [minGapMs] > 0 skips the run if one was tried that recently (background wakeups); user actions pass 0.
     * Locks AmizoneSync before itself, the same order as LmsSync: it calls AmizoneSync.refreshTodayMarks, and taking the
     * two locks in opposite orders deadlocked the background syncs (Sentry ANDROID-A).
     */
    fun run(ctx: Context, minGapMs: Long = 0, force: Boolean = false): AttResult =
        synchronized(AmizoneSync) { synchronized(this) { runLocked(ctx, minGapMs, force) } }

    private fun runLocked(ctx: Context, minGapMs: Long, force: Boolean): AttResult {
        val p = ctx.prefs
        val now = System.currentTimeMillis()
        val cookies = Session.cookies(ctx) ?: return AttResult.NO_SESSION
        if (!force && ctx.sessionExpired) return AttResult.EXPIRED
        if (minGapMs > 0 && now - p.getLong("attTriedAt", 0) < minGapMs) return AttResult.OK
        p.edit().putLong("attTriedAt", now).apply()
        val ua = Session.userAgent(ctx) ?: android.webkit.WebSettings.getDefaultUserAgent(ctx)
        val old = AttendanceStore.load(ctx)

        try {
            var page = AmizoneSync.fetch("/Academics/MyCourses", emptyMap(), cookies, ua, xhr = false)
            // Gwalior's My Courses sends its students on to its Flexi Courses page: follow that one hop.
            page.academicsRedirect()?.let { page = AmizoneSync.fetch(it, emptyMap(), cookies, ua, xhr = false) }
            when (page.verdict(AttendanceParse.LIST_MARKER)) {
                Verdict.EXPIRED -> return if (AmizoneSync.signedOut(cookies, ua)) AmizoneSync.expired(ctx).let { AttResult.EXPIRED } else unreadable(ctx, "list-${page.shape()}")
                Verdict.PROBLEM -> return failed(ctx, "network")
                Verdict.OK -> Session.renew(ctx, page.setCookies)
                null -> return unreadable(ctx, "list-format")
            }
            val fresh = try { AttendanceParse.courses(page.body) } catch (e: AttendanceParse.AttendanceFormatException) { return unreadable(ctx, e.kind) }

            val courses = fresh.mapIndexed { i, c ->
                val same = old?.course(c.code)
                // History is only fetched when it could have changed: a different count, or nothing saved for a course that has classes.
                val unchanged = same != null && same.tracked && same.attended == c.attended && same.total == c.total && (same.records.isNotEmpty() || c.total == 0)
                when {
                    !c.tracked || c.cid == null -> c
                    unchanged -> c.copy(records = same!!.records)
                    else -> {
                        if (i > 0) Thread.sleep(PAUSE_MS)
                        val (path, query) = AttendanceParse.historyRequest(c)
                        val h = AmizoneSync.fetch(path, query, cookies, ua, xhr = true)
                        when (h.verdict(AttendanceParse.HISTORY_MARKER, AttendanceParse.NO_RECORD)) {
                            Verdict.EXPIRED -> return if (AmizoneSync.signedOut(cookies, ua)) AmizoneSync.expired(ctx).let { AttResult.EXPIRED } else unreadable(ctx, "history-${h.shape()}")
                            Verdict.PROBLEM -> return failed(ctx, "network")
                            Verdict.OK -> {}
                            null -> return unreadable(ctx, "history-format")
                        }
                        c.copy(records = try { AttendanceParse.history(h.body) } catch (e: AttendanceParse.AttendanceFormatException) { return unreadable(ctx, e.kind) })
                    }
                }
            }
            val snap = AttSnapshot(courses, System.currentTimeMillis())
            AttendanceStore.save(ctx, snap)
            // Something was just marked: fetch today's per-class marks too, so a double period shows which half was missed.
            if (old != null && courses.any { c -> old.course(c.code).let { it == null || it.attended != c.attended || it.total != c.total } })
                AmizoneSync.refreshTodayMarks(ctx, cookies, ua)
            p.edit().remove("attFailure").apply()
            if (old != null) notify(ctx, old, snap)
            Scheduler.refreshWidget(ctx)
            return AttResult.OK
        } catch (e: IOException) {
            return failed(ctx, "network")
        }
    }

    private fun failed(ctx: Context, why: String): AttResult {
        ctx.prefs.edit().putString("attFailure", why).apply()
        Scheduler.refreshWidget(ctx)
        return AttResult.FAILED
    }

    /** The page changed shape. Shows "couldn't be read" and tells the developer the failure TYPE only (at most once every 6 hours). */
    private fun unreadable(ctx: Context, kind: String): AttResult {
        val p = ctx.prefs
        p.edit().putString("attFailure", "format").apply()
        val now = System.currentTimeMillis()
        if (now - p.getLong("attReported:$kind", 0) > 6 * 3_600_000L) {
            p.edit().putLong("attReported:$kind", now).apply()
            CrashReporting.noteAttendanceFailure(kind)
        }
        Scheduler.refreshWidget(ctx)
        return AttResult.UNREADABLE
    }

    // ------------------------------------------------------------ notifications (each has its own switch in Settings)

    private const val CH = "attendance"
    private val title = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())

    private fun open(ctx: Context) = PendingIntent.getActivity(
        ctx, 77, Intent(ctx, MainActivity::class.java).putExtra(EXTRA_OPEN_ATTENDANCE, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun notify(ctx: Context, old: AttSnapshot, new: AttSnapshot) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Attendance", NotificationManager.IMPORTANCE_DEFAULT))
        fun post(id: Int, heading: String, text: String) = nm.notify(id, Notification.Builder(ctx, CH)
            .setSmallIcon(android.R.drawable.stat_notify_more).setContentTitle(heading).setContentText(text)
            .setContentIntent(open(ctx)).setAutoCancel(true).build())
        val name = { c: CourseAtt -> titleCase(c.name) }
        if (ctx.attNotifyMarks) AttendanceChanges.marks(old, new, LocalDate.now(AMIZONE_ZONE)).take(4).forEach { n ->
            val what = when (n.mark) { Mark.PRESENT -> "present"; Mark.OD -> "present (OD)"; Mark.ABSENT -> "absent" }
            post(2_000_000 + Math.floorMod(n.course.code.hashCode(), 100_000), "Marked $what", "Marked $what in ${name(n.course)}")
        }
        if (ctx.attNotifyZone) AttendanceChanges.drops(old, new, ctx.attGreen, ctx.attYellow).forEach { n ->
            val z = if (n.to == Zone.RED) "red" else "yellow"
            post(3_000_000 + Math.floorMod(n.course.code.hashCode(), 100_000), "Attendance dropped to $z",
                "${name(n.course)} dropped to $z (${AttMath.percent(n.course.attended, n.course.total)}%)")
        }
    }

    /** "11:41 am" or "yesterday, 6:02 pm": when the numbers on screen were last confirmed. */
    fun updatedText(millis: Long): String {
        if (millis == 0L) return "never"
        val at = Instant.ofEpochMilli(millis).atZone(zone)
        val day = if (at.toLocalDate() == LocalDate.now(zone)) "" else at.format(DateTimeFormatter.ofPattern("d MMM, ", Locale.getDefault()))
        return day + at.toLocalTime().format(title).lowercase()
    }
}

/** Carried by anything that should land on the Attendance screen: the widget, a notification. */
const val EXTRA_OPEN_ATTENDANCE = "openAttendance"

/** Runs one attendance refresh as a one-off job (never periodic): it waits for a connection and doesn't tie up a broadcast. */
class AttendanceWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        try { AttendanceSync.run(applicationContext, minGapMs = inputData.getLong("gap", 0)) }
        finally { applicationContext.prefs.edit().remove("attRefreshing").apply(); Scheduler.refreshWidget(applicationContext) }
        return Result.success()
    }
}

/**
 * The only moments attendance is refreshed without you opening the app. All of them ride on wakeups that already exist:
 * the class-start alarm, the alarm that refreshes the widgets (which also fires a few minutes after a class ends), and the
 * timetable's own 6-hourly check. Android may delay any of them on a phone with a strict battery saver; opening the app
 * or tapping the widget always works.
 */
object AttendanceWakeups {
    private const val MIN = 60_000L

    fun enqueue(ctx: Context, gapMs: Long, name: String = "attendance") {
        if (!ctx.amizoneConnected || ctx.sessionExpired) return
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            name, ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<AttendanceWorker>().setInputData(Data.Builder().putLong("gap", gapMs).build())
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
        )
    }

    /** A class just started: teachers often mark at the start. */
    fun classStarted(ctx: Context) = enqueue(ctx, 5 * MIN)

    /** The widget-refresh alarm fired: a class ended in the last few minutes (look again soon), or it is just a day/midnight tick (rarely). */
    fun refreshTick(ctx: Context) {
        val now = System.currentTimeMillis()
        val justEnded = AppDb.get(ctx).classesBetween(now - 3 * 3_600_000L, now).any { (it.endMillis ?: 0) > now - 10 * MIN }
        enqueue(ctx, if (justEnded) 2 * MIN else 3 * 3_600_000L)
    }

    /** Tapping the widget's refresh: always runs (a short guard against a double tap), and the widget shows "Refreshing…" meanwhile. */
    fun widgetTap(ctx: Context) {
        val p = ctx.prefs
        if (!ctx.amizoneConnected) return
        if (System.currentTimeMillis() - p.getLong("attTriedAt", 0) < 5_000) return
        p.edit().putBoolean("attRefreshing", true).apply()
        Scheduler.refreshWidget(ctx)
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            "attendance-tap", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<AttendanceWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
        )
    }
}
