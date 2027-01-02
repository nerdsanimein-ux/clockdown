@file:OptIn(kotlinx.cinterop.BetaInteropApi::class, kotlin.time.ExperimentalTime::class)

package com.rishabh.clockdown

import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.todayIn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import platform.Foundation.NSHTTPCookie
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.HTTPShouldHandleCookies
import platform.Foundation.setValue
import kotlin.coroutines.resume
import kotlin.time.Clock

/** What one request to Amizone returned. */
class IosReply(val code: Int, val contentType: String?, val body: String, val newCookies: Map<String, String>)

/** How a sync went, in words the screens can show. */
enum class IosSyncResult { OK, SIGNED_OUT, FAILED, NO_SESSION, NEW_SEMESTER }

/**
 * Amizone on the iPhone: the same requests the Android app makes (see AmizoneSync, AttendanceSync), with the session the
 * sign-in screen saved, read with the shared parsers. Sends nothing anywhere but Amizone.
 */
object IosAmizone {
    private const val SITE = "https://s.amizone.net"
    const val FALLBACK_UA = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148"

    private fun enc(s: String) = buildString { s.forEach { c -> if (c.isLetterOrDigit() || c in "-._~") append(c) else c.toString().encodeToByteArray().forEach { b -> append("%" + (b.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0')) } } }

    /** One GET with the saved session. Redirects are followed: a dead session then shows up as the login page itself. */
    suspend fun fetch(path: String, query: Map<String, String>, cookies: String, ua: String, xhr: Boolean, json: Boolean = false): IosReply? =
        suspendCancellableCoroutine { cont ->
            val url = SITE + path + if (query.isEmpty()) "" else "?" + query.entries.joinToString("&") { enc(it.key) + "=" + enc(it.value) }
            val req = NSMutableURLRequest(uRL = NSURL(string = url))
            req.HTTPShouldHandleCookies = false // we send the saved session ourselves
            req.setValue(if (json) "application/json, text/javascript, */*; q=0.01" else "text/html,*/*;q=0.8", forHTTPHeaderField = "Accept")
            if (xhr) req.setValue("XMLHttpRequest", forHTTPHeaderField = "X-Requested-With")
            req.setValue("$SITE/Home", forHTTPHeaderField = "Referer")
            req.setValue(ua, forHTTPHeaderField = "User-Agent")
            req.setValue(cookies, forHTTPHeaderField = "Cookie")
            val task = NSURLSession.sharedSession.dataTaskWithRequest(req) { data, response, error ->
                val http = response as? NSHTTPURLResponse
                if (error != null || http == null) { if (cont.isActive) cont.resume(null); return@dataTaskWithRequest }
                val body = data?.let { NSString.create(data = it, encoding = NSUTF8StringEncoding)?.toString() }.orEmpty()
                @Suppress("UNCHECKED_CAST")
                val fresh = NSHTTPCookie.cookiesWithResponseHeaderFields(http.allHeaderFields as Map<Any?, *>, forURL = NSURL(string = SITE))
                    .filterIsInstance<NSHTTPCookie>().associate { it.name to it.value }
                if (cont.isActive) cont.resume(IosReply(http.statusCode.toInt(), http.valueForHTTPHeaderField("Content-Type"), body, fresh))
            }
            task.resume()
            cont.invokeOnCancellation { task.cancel() }
        }

    /** The saved cookie string with any cookies Amizone just renewed. */
    fun merge(cookies: String, fresh: Map<String, String>): String {
        if (fresh.isEmpty()) return cookies
        val map = LinkedHashMap<String, String>()
        cookies.split(";").map { it.trim() }.filter { "=" in it }.forEach { map[it.substringBefore("=")] = it.substringAfter("=") }
        map.putAll(fresh)
        return map.entries.joinToString("; ") { it.key + "=" + it.value }
    }

    private fun trim(body: String) = body.trimStart('﻿', ' ', '\n', '\r', '\t')

    /** The timetable feed's answer: a JSON list means signed in; the login page (or a refusal) means signed out. Same rules as Android. */
    private fun feedVerdict(r: IosReply): IosSyncResult {
        if (r.code == 401 || r.code == 403) return IosSyncResult.SIGNED_OUT
        if (r.code !in 200..299) return IosSyncResult.FAILED
        val text = trim(r.body)
        if (r.contentType?.contains("html", true) == true || text.startsWith("<") || text.contains("name=\"_UserName\"")) return IosSyncResult.SIGNED_OUT
        return try { Json.parseToJsonElement(text) as JsonArray; IosSyncResult.OK } catch (e: Exception) { IosSyncResult.SIGNED_OUT }
    }

    /** An HTML page's answer: the login page means signed out; null means a normal page without [markers] (it changed shape). */
    private fun pageVerdict(r: IosReply, vararg markers: String): IosSyncResult? {
        if (r.code == 401 || r.code == 403) return IosSyncResult.SIGNED_OUT
        if (r.code !in 200..299) return IosSyncResult.FAILED
        if (r.body.contains("id=\"loginform\"") || r.body.contains("name=\"_UserName\"")) return IosSyncResult.SIGNED_OUT
        return if (markers.any { r.body.contains(it) }) IosSyncResult.OK else null
    }

    /**
     * The timetable for today and the next 7 days, and the holidays. All days must answer properly before anything is
     * replaced: a failure keeps what was last saved. Returns the result and the (possibly renewed) cookies.
     */
    suspend fun syncTimetable(cookies: String, ua: String): Pair<IosSyncResult, String> {
        var jar = cookies
        val today = Clock.System.todayIn(AMIZONE_TZ)
        val rows = mutableListOf<String>()
        for (i in 0..7) {
            val day = today.plus(i, DateTimeUnit.DAY)
            val r = fetch("/Calendar/home/GetDiaryEvents", mapOf("start" to day.toString(), "end" to day.plus(1, DateTimeUnit.DAY).toString()), jar, ua, xhr = true, json = true)
                ?: return IosSyncResult.FAILED to jar
            when (val v = feedVerdict(r)) { IosSyncResult.OK -> Unit; else -> return v to jar }
            jar = merge(jar, r.newCookies)
            rows += trim(r.body)
        }
        val from = today.atStartOfDayIn(AMIZONE_TZ).toEpochMilliseconds()
        val end = today.plus(8, DateTimeUnit.DAY).atStartOfDayIn(AMIZONE_TZ).toEpochMilliseconds()
        val fresh = try { rows.flatMap { parseClasses(it) } } catch (e: Exception) { return IosSyncResult.FAILED to jar }
            .distinctBy { it.amizoneId }.filter { it.startMillis in from until end }
        // Classes get ids of their own, apart from the timers'; timers are never touched.
        val timers = IosStore.events().filter { it.source == MANUAL }
        IosStore.saveEvents(timers + fresh.mapIndexed { i, e -> e.copy(id = 1_000_000 + i) })

        val first = kotlinx.datetime.LocalDate(today.year, today.month, 1)
        fetch("/Calendar/home/GetDiaryEvents", mapOf("start" to first.toString(), "end" to first.plus(12, DateTimeUnit.MONTH).toString()), jar, ua, xhr = true, json = true)
            ?.takeIf { feedVerdict(it) == IosSyncResult.OK }
            ?.let { r -> runCatching { IosStore.saveHolidays(parseHolidays(trim(r.body))) } }
        return IosSyncResult.OK to jar
    }

    /** The attendance list, then each subject's history (gently, one at a time). All or nothing, like Android. */
    suspend fun syncAttendance(cookies: String, ua: String): IosSyncResult {
        val page = fetch("/Academics/MyCourses", emptyMap(), cookies, ua, xhr = false) ?: return IosSyncResult.FAILED
        // A new semester with no courses listed yet: keep last semester's numbers (the app says so).
        if (AttendanceParse.emptySemester(page.body) != null) return IosSyncResult.NEW_SEMESTER
        when (pageVerdict(page, AttendanceParse.LIST_MARKER)) { IosSyncResult.OK -> Unit; null -> return IosSyncResult.FAILED; else -> return IosSyncResult.SIGNED_OUT }
        val list = try { AttendanceParse.courses(page.body) } catch (e: Exception) { return IosSyncResult.FAILED }
        val courses = list.mapIndexed { i, c ->
            if (!c.tracked || c.total == 0 || c.cid == null) return@mapIndexed c
            if (i > 0) delay(400)
            val (path, query) = AttendanceParse.historyRequest(c)
            val h = fetch(path, query, cookies, ua, xhr = true) ?: return IosSyncResult.FAILED
            when (pageVerdict(h, AttendanceParse.HISTORY_MARKER, AttendanceParse.NO_RECORD)) { IosSyncResult.OK -> Unit; else -> return IosSyncResult.FAILED }
            c.copy(records = try { AttendanceParse.history(h.body) } catch (e: Exception) { return IosSyncResult.FAILED })
        }
        IosStore.saveAttendance(AttSnapshot(courses, nowMillis()))
        return IosSyncResult.OK
    }
}
