@file:OptIn(kotlinx.cinterop.BetaInteropApi::class, kotlinx.cinterop.ExperimentalForeignApi::class, ExperimentalMaterial3Api::class)

package com.rishabh.clockdown

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask
import platform.Foundation.URLByAppendingPathComponent
import platform.Foundation.lastPathComponent
import platform.Foundation.stringByRemovingPercentEncoding
import platform.Foundation.writeToURL
import platform.QuickLook.QLPreviewController
import platform.QuickLook.QLPreviewControllerDataSourceProtocol
import platform.QuickLook.QLPreviewItemProtocol
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIViewController
import platform.UIKit.popoverPresentationController
import platform.WebKit.WKNavigation
import platform.WebKit.WKNavigationAction
import platform.WebKit.WKNavigationActionPolicy
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKUserScript
import platform.WebKit.WKUserScriptInjectionTime
import platform.darwin.NSObject
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import platform.CoreGraphics.CGRectMake
import platform.Foundation.HTTPBody
import platform.Foundation.HTTPMethod
import platform.Foundation.HTTPShouldHandleCookies
import platform.Foundation.NSHTTPCookie
import platform.Foundation.NSHTTPCookieDomain
import platform.Foundation.NSHTTPCookieName
import platform.Foundation.NSHTTPCookiePath
import platform.Foundation.NSHTTPCookieSecure
import platform.Foundation.NSHTTPCookieValue
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDefaults
import platform.Foundation.create
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.dataUsingEncoding
import platform.Foundation.setValue
import platform.UIKit.UIApplication
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import kotlin.coroutines.resume

/** One HTTP answer: the final address (after any redirects), its body, and the cookies it set. */
class IosHttpReply(val code: Int, val url: String?, val body: String, val newCookies: Map<String, String>)

/** One request. [handleCookies] lets an ephemeral session keep its own cookie jar (the LMS sign-on). */
suspend fun iosRequest(
    url: String, cookie: String?, ua: String, headers: Map<String, String> = emptyMap(), method: String = "GET", body: String? = null,
    session: NSURLSession = NSURLSession.sharedSession, handleCookies: Boolean = false,
): IosHttpReply? = suspendCancellableCoroutine { cont ->
    val req = NSMutableURLRequest(uRL = NSURL(string = url))
    req.HTTPMethod = method
    req.HTTPShouldHandleCookies = handleCookies
    if (body != null) req.HTTPBody = (body as NSString).dataUsingEncoding(NSUTF8StringEncoding)
    req.setValue(ua, forHTTPHeaderField = "User-Agent")
    if (cookie != null) req.setValue(cookie, forHTTPHeaderField = "Cookie")
    headers.forEach { (k, v) -> req.setValue(v, forHTTPHeaderField = k) }
    val task = session.dataTaskWithRequest(req) { data, response, error ->
        val http = response as? NSHTTPURLResponse
        if (error != null || http == null) { if (cont.isActive) cont.resume(null); return@dataTaskWithRequest }
        val text = data?.let { NSString.create(data = it, encoding = NSUTF8StringEncoding)?.toString() }.orEmpty()
        @Suppress("UNCHECKED_CAST")
        val fresh = http.URL?.let { u -> NSHTTPCookie.cookiesWithResponseHeaderFields(http.allHeaderFields as Map<Any?, *>, forURL = u) }
            .orEmpty().filterIsInstance<NSHTTPCookie>().associate { it.name to it.value }
        if (cont.isActive) cont.resume(IosHttpReply(http.statusCode.toInt(), http.URL?.absoluteString, text, fresh))
    }
    task.resume()
    cont.invokeOnCancellation { task.cancel() }
}

/** Ends LMS work early with an outcome. */
class IosLmsStop(val result: LmsResult) : Exception(result.name)

/**
 * The LMS on the iPhone, the same way as Android (LmsSso, LmsClient, LmsSync): single sign-on from Amizone's Home page,
 * then Moodle's own AJAX calls and pages, read with the shared parsers.
 */
object IosLms {
    private const val PAUSE_MS = 400L
    private const val TIMELINE_BACK_S = 14 * 86_400L
    private const val MAX_UPDATES = 40

    /** Posts the current semester's LMS form from Amizone's Home page, in a private session that collects Moodle's cookies. */
    private suspend fun signOn(ua: String) {
        val amizone = IosStore.cookies ?: throw IosLmsStop(LmsResult.NO_SESSION)
        val home = IosAmizone.fetch("/Home", emptyMap(), amizone, ua, xhr = false) ?: throw IosLmsStop(LmsResult.FAILED)
        if (home.body.contains("name=\"_UserName\"") || home.body.contains("id=\"loginform\"")) throw IosLmsStop(LmsResult.EXPIRED)
        val form = LmsParse.currentSemester(LmsParse.ssoForms(home.body)) ?: throw IosLmsStop(LmsResult.NO_LMS)
        val base = LmsParse.ssoBase(form.action) ?: throw IosLmsStop(LmsResult.FAILED)
        val config = NSURLSessionConfiguration.ephemeralSessionConfiguration
        val session = NSURLSession.sessionWithConfiguration(config)
        val body = form.fields.joinToString("&") { (k, v) -> enc(k) + "=" + enc(v) }
        val r = iosRequest(
            form.action, null, ua, method = "POST", body = body, session = session, handleCookies = true,
            headers = mapOf("Content-Type" to "application/x-www-form-urlencoded", "Referer" to "https://s.amizone.net/Home", "Origin" to "https://s.amizone.net"),
        ) ?: throw IosLmsStop(LmsResult.FAILED)
        // Moodle's cookie path is the folder with a slash ("/moodle_26odd/"); asking without it would match nothing.
        val jar = session.configuration.HTTPCookieStorage?.cookiesForURL(NSURL(string = "$base/")).orEmpty().filterIsInstance<NSHTTPCookie>()
        val uid = LmsParse.userId(r.body)
        // It must land on the LMS's own host ("https://alms06.amizone.net"), never somewhere else the redirects went.
        val origin = base.substring(0, base.indexOf('/', 8).let { if (it < 0) base.length else it })
        val onHost = r.url?.startsWith(origin) == true
        if (uid == null || uid <= 0 || jar.none { it.name == "MoodleSession" } || !onHost) throw IosLmsStop(LmsResult.FAILED)
        IosStore.lmsBase = base
        IosStore.lmsCookie = jar.joinToString("; ") { it.name + "=" + it.value }
        IosStore.lmsLabel = form.label
    }

    /** A fresh LMS session (the old one died); false if it can't be had. */
    suspend fun signOnAgain(ua: String): Boolean = try { signOn(ua); true } catch (e: IosLmsStop) { false }

    private fun enc(s: String) = buildString { s.forEach { c -> if (c.isLetterOrDigit() || c in "-._~") append(c) else c.toString().encodeToByteArray().forEach { b -> append("%" + (b.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0')) } } }

    /** Talks to Moodle with the saved session; signs on again ONCE if it has died. */
    private class Client(private val ua: String) {
        private var resigned = false
        private var sesskey: String? = null
        val base get() = IosStore.lmsBase ?: ""
        private val cookie get() = IosStore.lmsCookie

        suspend fun ensure() { if (IosStore.lmsBase == null || IosStore.lmsCookie == null) again() }

        private suspend fun again() {
            if (resigned) throw IosLmsStop(LmsResult.FAILED)
            resigned = true; sesskey = null
            signOn(ua)
        }

        private fun dead(r: IosHttpReply, html: Boolean) =
            r.code == 401 || (html && (LmsParse.isLoginPage(r.body) || LmsParse.userId(r.body) == 0)) || (!html && LmsParse.ajaxSaysSignedOut(r.body))

        private suspend fun send(html: Boolean, call: suspend () -> IosHttpReply?): IosHttpReply {
            var r = call() ?: throw IosLmsStop(LmsResult.FAILED)
            if (dead(r, html)) { again(); r = call() ?: throw IosLmsStop(LmsResult.FAILED); if (dead(r, html)) throw IosLmsStop(LmsResult.FAILED) }
            if (r.code !in 200..299) throw IosLmsStop(LmsResult.FAILED)
            if (r.newCookies.isNotEmpty()) IosStore.lmsCookie = IosAmizone.merge(cookie.orEmpty(), r.newCookies)
            return r
        }

        suspend fun page(path: String): String = send(true) { iosRequest("$base/$path", cookie, ua, mapOf("Accept" to "text/html,*/*;q=0.8")) }.body
            .also { if (sesskey == null) sesskey = LmsParse.sesskey(it) }

        suspend fun json(path: String): String = send(false) { iosRequest("$base/$path", cookie, ua) }.body

        suspend fun ajax(method: String, args: String): String {
            if (sesskey == null) page("my/courses.php")
            return send(false) {
                iosRequest(
                    "$base/lib/ajax/service.php?sesskey=${sesskey.orEmpty()}&info=$method", cookie, ua,
                    mapOf("Content-Type" to "application/json", "X-Requested-With" to "XMLHttpRequest", "Accept" to "application/json"),
                    method = "POST", body = """[{"index":0,"methodname":"$method","args":$args}]""",
                )
            }.body
        }
    }

    private fun needsRead(a: LmsAssign?, now: Long) = a == null || a.fetchedAt == 0L || now - a.fetchedAt > (if (a.pending) 6 else 24) * 3_600_000L

    private fun withView(a: LmsAssign, v: AssignView, now: Long): LmsAssign {
        val open = a.openText ?: v.openText
        val due = a.dueText ?: v.dueText
        return a.copy(
            openText = open, dueText = due, openMs = LmsParse.dateMs(open), dueMs = LmsParse.dateMs(due),
            statusText = v.statusText, status = v.status, gradingText = v.gradingText, remainingText = v.remainingText,
            modifiedText = v.modifiedText, comments = v.comments, intro = v.intro, feedback = v.feedback, fetchedAt = now,
        )
    }

    /** Reads the whole LMS (courses, deadlines, notifications, each course page, assignments that may have changed). */
    suspend fun sync(ua: String): LmsResult = try {
        val old = load()
        val now = nowMillis()
        val client = Client(ua)
        client.ensure()
        var partial = false
        val list = try { LmsParse.courses(client.ajax("core_course_get_enrolled_courses_by_timeline_classification", """{"classification":"all","limit":0,"offset":0,"sort":"fullname"}""")) }
        catch (e: LmsFormatException) { throw IosLmsStop(LmsResult.UNREADABLE) }
        delay(PAUSE_MS)
        val timeline = try { LmsParse.timeline(client.ajax("core_calendar_get_action_events_by_timesort", """{"limitnum":50,"timesortfrom":${now / 1000 - TIMELINE_BACK_S},"limittononsuspendedevents":true}""")) }
        catch (e: LmsFormatException) { partial = true; null }
        delay(PAUSE_MS)
        val updates = try { LmsParse.notifications(client.ajax("message_popup_get_popup_notifications", """{"useridto":0,"newestfirst":true,"limit":$MAX_UPDATES,"offset":0}""")) }
        catch (e: LmsFormatException) { partial = true; old?.updates.orEmpty() }
        val assigns = mutableListOf<LmsAssign>()
        val courses = list.map { (id, name, short) ->
            delay(PAUSE_MS)
            val page = try { LmsParse.coursePage(client.page("course/view.php?id=$id")) }
            catch (e: LmsFormatException) { partial = true; assigns += old?.assigns.orEmpty().filter { it.courseId == id }; return@map old?.course(id) ?: LmsCourse(id, name, short, emptyList(), 0) }
            for (item in page.sections.flatMap { it.items }.filter { it.type == "assign" }) {
                val before = old?.assign(item.cmid)
                val (openT, dueT) = page.assignDates[item.cmid] ?: (null to null)
                var a = (before ?: LmsAssign(item.cmid, id, item.name, null, null, null, null, null, null, null, null, null, null, "", emptyList(), 0))
                    .copy(courseId = id, name = item.name, openText = openT ?: before?.openText, dueText = dueT ?: before?.dueText)
                    .let { it.copy(openMs = LmsParse.dateMs(it.openText), dueMs = LmsParse.dateMs(it.dueText)) }
                if (needsRead(before, now)) {
                    delay(PAUSE_MS)
                    try { a = withView(a, LmsParse.assignView(client.page(a.path)), now) } catch (e: LmsFormatException) { partial = true }
                }
                assigns += a
            }
            LmsCourse(id, name, short, page.sections, now)
        }
        val known = assigns.associateBy { it.cmid }
        for (e in timeline.orEmpty()) {
            val a = known[e.cmid]
            if (a != null) { if (a.dueMs == null) assigns[assigns.indexOf(a)] = a.copy(dueText = LmsParse.moodleText(e.dueMs), dueMs = e.dueMs); continue }
            assigns += LmsAssign(e.cmid, e.courseId, e.name, null, LmsParse.moodleText(e.dueMs), null, e.dueMs, e.action, SubStatus.NONE, null, null, null, null, "", emptyList(), now, e.type)
        }
        save(LmsSnapshot(client.base, IosStore.lmsLabel.orEmpty(), if (partial) old?.updatedAt ?: now else now, partial, courses,
            assigns.distinctBy { it.cmid }.sortedWith(compareBy({ it.dueMs ?: Long.MAX_VALUE }, { it.name })), updates.take(MAX_UPDATES)))
        if (partial) LmsResult.UNREADABLE else LmsResult.OK
    } catch (e: IosLmsStop) { e.result }

    suspend fun leaderboard(ua: String, courseId: Int): LmsBoard? = try {
        val c = Client(ua); c.ensure(); LmsParse.leaderboard(c.json("local/rank_tracker/get_widget.php?courseid=$courseId"))
    } catch (e: Exception) { null }

    suspend fun refreshAssign(ua: String, cmid: Int): LmsResult = try {
        val snap = load() ?: throw IosLmsStop(LmsResult.FAILED)
        val a = snap.assign(cmid) ?: throw IosLmsStop(LmsResult.FAILED)
        val c = Client(ua); c.ensure()
        val fresh = withView(a, LmsParse.assignView(c.page(a.path)), nowMillis())
        save(snap.copy(assigns = snap.assigns.map { if (it.cmid == cmid) fresh else it }))
        LmsResult.OK
    } catch (e: IosLmsStop) { e.result } catch (e: LmsFormatException) { LmsResult.UNREADABLE }

    // ---- the saved snapshot (NSUserDefaults, JSON)
    private val d get() = NSUserDefaults.standardUserDefaults
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content
    private fun JsonObject.i(k: String) = (this[k] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.l(k: String) = (this[k] as? JsonPrimitive)?.longOrNull
    private fun JsonObject.b(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull
    private fun JsonObject.arr(k: String) = (this[k] as? JsonArray).orEmpty().map { it.jsonObject }

    fun load(): LmsSnapshot? = try {
        d.stringForKey("lms")?.let { text ->
            val o = Json.parseToJsonElement(text).jsonObject
            LmsSnapshot(
                o.s("base")!!, o.s("sem").orEmpty(), o.l("at") ?: 0, o.b("partial") ?: false,
                o.arr("courses").map { c ->
                    LmsCourse(c.i("id")!!, c.s("name").orEmpty(), c.s("short").orEmpty(), c.arr("sections").map { s ->
                        LmsSection(s.i("n") ?: 0, s.s("title").orEmpty(), s.arr("items").map { i ->
                            LmsItem(i.i("cmid")!!, i.s("type").orEmpty(), i.s("name").orEmpty(), i.s("badge"), i.s("note"), i.s("dates"), i.s("url"))
                        })
                    }, c.l("readAt") ?: 0)
                },
                o.arr("assigns").map { a ->
                    LmsAssign(
                        a.i("cmid")!!, a.i("course") ?: 0, a.s("name").orEmpty(), a.s("openT"), a.s("dueT"), a.l("open"), a.l("due"),
                        a.s("statusT"), a.s("status")?.let { runCatching { SubStatus.valueOf(it) }.getOrNull() }, a.s("grading"), a.s("remaining"), a.s("modified"),
                        a.i("comments"), a.s("intro").orEmpty(), a.arr("feedback").map { (it.s("l").orEmpty()) to (it.s("v").orEmpty()) }, a.l("fetched") ?: 0,
                        a.s("type") ?: "assign",
                    )
                },
                o.arr("updates").map { u -> LmsUpdate(u.l("id") ?: 0, u.l("at") ?: 0, u.s("kind").orEmpty(), u.s("title").orEmpty(), u.s("text").orEmpty(), u.s("url"), u.b("read") ?: false) },
            )
        }
    } catch (e: Exception) { null }

    fun save(s: LmsSnapshot) = d.setObject(buildJsonObject {
        put("base", s.base); put("sem", s.semester); put("at", s.updatedAt); put("partial", s.partial)
        put("courses", buildJsonArray {
            s.courses.forEach { c ->
                add(buildJsonObject {
                    put("id", c.id); put("name", c.name); put("short", c.shortName); put("readAt", c.readAt)
                    put("sections", buildJsonArray {
                        c.sections.forEach { sec ->
                            add(buildJsonObject {
                                put("n", sec.number); put("title", sec.title)
                                put("items", buildJsonArray {
                                    sec.items.forEach { i ->
                                        add(buildJsonObject {
                                            put("cmid", i.cmid); put("type", i.type); put("name", i.name)
                                            i.badge?.let { put("badge", it) }; i.note?.let { put("note", it) }; i.dates?.let { put("dates", it) }; i.url?.let { put("url", it) }
                                        })
                                    }
                                })
                            })
                        }
                    })
                })
            }
        })
        put("assigns", buildJsonArray {
            s.assigns.forEach { a ->
                add(buildJsonObject {
                    put("cmid", a.cmid); put("course", a.courseId); put("name", a.name); put("type", a.type); put("intro", a.intro); put("fetched", a.fetchedAt)
                    a.openText?.let { put("openT", it) }; a.dueText?.let { put("dueT", it) }; a.openMs?.let { put("open", it) }; a.dueMs?.let { put("due", it) }
                    a.statusText?.let { put("statusT", it) }; a.status?.let { put("status", it.name) }; a.gradingText?.let { put("grading", it) }
                    a.remainingText?.let { put("remaining", it) }; a.modifiedText?.let { put("modified", it) }; a.comments?.let { put("comments", it) }
                    put("feedback", buildJsonArray { a.feedback.forEach { (l, v) -> add(buildJsonObject { put("l", l); put("v", v) }) } })
                })
            }
        })
        put("updates", buildJsonArray {
            s.updates.forEach { u -> add(buildJsonObject { put("id", u.id); put("at", u.at); put("kind", u.kind); put("title", u.title); put("text", u.text); u.url?.let { put("url", it) }; put("read", u.read) }) }
        })
    }.toString(), "lms")

    fun clear() { d.removeObjectForKey("lms"); IosFiles.clear() }
}

/** The LMS screens' phone actions on the iPhone: Moodle pages open in [openWeb]; files are downloaded, then previewed or shared. */
class IosLmsActions(private val ua: () -> String, private val openWeb: (String) -> Unit, private val onChanged: () -> Unit) : LmsActions {
    override fun open(path: String) { IosStore.lmsBase?.let { openWeb("$it/$path") } }
    override fun openInBrowser(path: String) = openUrl("https://s.amizone.net/Home")
    override fun openUrl(url: String) { NSURL.URLWithString(url)?.let { UIApplication.sharedApplication.openURL(it, emptyMap<Any?, Any?>(), null) } }
    override suspend fun fetchFile(item: LmsItem): LmsFile? = IosFiles.fetch(ua(), item)
    override fun viewFile(f: LmsFile) = IosFiles.preview(f.handle as NSURL)
    override fun shareFile(f: LmsFile) = IosFiles.share(f.handle as NSURL)
    override fun toast(text: String) {}
    override fun openStore(appId: String) {}
    override suspend fun leaderboard(courseId: Int) = IosLms.leaderboard(ua(), courseId)
    override suspend fun refreshAssign(cmid: Int) = IosLms.refreshAssign(ua(), cmid).also { onChanged() }
}

/**
 * Course files on the iPhone, as Android's LmsFiles: downloaded with the LMS session into the app's caches (one folder per
 * file), then shown with Quick Look or handed to the share sheet. Only ever from the LMS's own https host.
 */
object IosFiles {
    private val fm get() = NSFileManager.defaultManager
    private fun root(): NSURL? = (fm.URLsForDirectory(NSCachesDirectory, NSUserDomainMask).firstOrNull() as? NSURL)?.URLByAppendingPathComponent("lms")
    private fun dir(cmid: Int) = root()?.URLByAppendingPathComponent(cmid.toString())

    private fun cached(cmid: Int): NSURL? {
        val d = dir(cmid) ?: return null
        val names = fm.contentsOfDirectoryAtPath(d.path ?: return null, null).orEmpty().filterIsInstance<String>()
        return names.firstOrNull()?.let { d.URLByAppendingPathComponent(it) }
    }

    /** Signing out forgets the files too. */
    fun clear() { root()?.let { fm.removeItemAtURL(it, null) } }

    private fun safeName(raw: String?, fallback: String): String {
        val n = (raw ?: "").substringAfterLast('/').substringAfterLast('\\').replace(Regex("[\\u0000-\\u001F<>:\"|?*]"), "_").trim().trim('.')
        return n.take(120).ifBlank { fallback }
    }

    private fun nameFromDisposition(h: String?): String? {
        if (h == null) return null
        Regex("filename\\*\\s*=\\s*[^']*'[^']*'([^;]+)", RegexOption.IGNORE_CASE).find(h)?.let { return (it.groupValues[1].trim() as NSString).stringByRemovingPercentEncoding() }
        return Regex("filename\\s*=\\s*\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(h)?.groupValues?.get(1)?.trim()
    }

    private class Got(val url: NSURL?, val type: String, val disposition: String?, val data: NSData?)

    private suspend fun get(url: String, cookie: String?, ua: String): Got? = suspendCancellableCoroutine { cont ->
        val req = NSMutableURLRequest(uRL = NSURL(string = url))
        req.HTTPShouldHandleCookies = false
        req.setValue(ua, forHTTPHeaderField = "User-Agent")
        if (cookie != null) req.setValue(cookie, forHTTPHeaderField = "Cookie")
        val task = NSURLSession.sharedSession.dataTaskWithRequest(req) { data, response, error ->
            val http = response as? NSHTTPURLResponse
            val got = if (error != null || http == null || http.statusCode !in 200L..299L) null
            else Got(http.URL, (http.valueForHTTPHeaderField("Content-Type") ?: ""), http.valueForHTTPHeaderField("Content-Disposition"), data)
            if (cont.isActive) cont.resume(got)
        }
        task.resume()
        cont.invokeOnCancellation { task.cancel() }
    }

    /** The file, or null when only Moodle's own page can show it (the screen then opens that page). */
    suspend fun fetch(ua: String, item: LmsItem): LmsFile? {
        cached(item.cmid)?.let { return LmsFile(it.lastPathComponent ?: "file", it) }
        val base = IosStore.lmsBase ?: return null
        val host = NSURL(string = base).host
        var url = "$base/${item.path}"
        var reSigned = false
        repeat(4) {
            val r = get(url, IosStore.lmsCookie, ua) ?: return null
            val at = r.url ?: return null
            if (at.scheme != "https" || at.host != host) return null // redirected off the LMS: never follow
            if (at.path.orEmpty().contains("/login/")) { // the session died: sign on again, once
                if (reSigned || !IosLms.signOnAgain(ua)) return null
                reSigned = true; url = "${IosStore.lmsBase}/${item.path}"; return@repeat
            }
            if (r.type.startsWith("text/html", ignoreCase = true)) {
                // The file shown inside a Moodle page: find its real address; with none, only the Moodle page can show it.
                val html = r.data?.let { NSString.create(data = it, encoding = NSUTF8StringEncoding)?.toString() }.orEmpty()
                val link = Regex("(?:href|data|src)=\"([^\"]*pluginfile\\.php[^\"]*)\"").find(html)?.groupValues?.get(1)?.let { LmsParse.decode(it) } ?: return null
                url = NSURL.URLWithString(link, relativeToURL = at)?.absoluteString ?: return null
                return@repeat
            }
            val name = safeName(nameFromDisposition(r.disposition) ?: at.lastPathComponent, "file-${item.cmid}")
            val d = dir(item.cmid) ?: return null
            fm.createDirectoryAtURL(d, withIntermediateDirectories = true, attributes = null, error = null)
            val file = d.URLByAppendingPathComponent(name) ?: return null
            return if (r.data?.writeToURL(file, atomically = true) == true) LmsFile(name, file) else null
        }
        return null
    }

    private fun top(): UIViewController? {
        var vc = UIApplication.sharedApplication.keyWindow?.rootViewController
        while (vc?.presentedViewController != null) vc = vc.presentedViewController
        return vc
    }

    private var source: PreviewSource? = null // Quick Look keeps only a weak reference

    private class PreviewSource(val file: NSURL) : NSObject(), QLPreviewControllerDataSourceProtocol {
        override fun numberOfPreviewItemsInPreviewController(controller: QLPreviewController): Long = 1
        override fun previewController(controller: QLPreviewController, previewItemAtIndex: Long): QLPreviewItemProtocol = file as QLPreviewItemProtocol
    }

    /** Quick Look shows PDFs, Word, PowerPoint, Excel, images and more. False when it can't show this one. */
    fun preview(file: NSURL): Boolean {
        if (!QLPreviewController.canPreviewItem(file as QLPreviewItemProtocol)) return false
        val vc = top() ?: return false
        val ql = QLPreviewController()
        source = PreviewSource(file).also { ql.dataSource = it }
        vc.presentViewController(ql, animated = true, completion = null)
        return true
    }

    fun share(file: NSURL) {
        val vc = top() ?: return
        val sheet = UIActivityViewController(activityItems = listOf(file), applicationActivities = null)
        sheet.popoverPresentationController?.sourceView = vc.view
        vc.presentViewController(sheet, animated = true, completion = null)
    }
}

/**
 * A Moodle page inside the app, signed in with the LMS session (its cookies are handed to the web view first). As on Android:
 * Moodle's own top bar, footer and chat bubble are hidden (LmsStyle), other websites open in Safari, and a quiz page that
 * hangs after sending answers offers the quiz's own page, which shows whether it was submitted.
 */
@Composable
fun IosLmsWeb(url: String, onClose: () -> Unit) {
    PlatformBack(onBack = onClose)
    var stuckQuiz by remember { mutableStateOf<String?>(null) } // the quiz page to check, once a send has hung
    var web by remember { mutableStateOf<WKWebView?>(null) }
    val nav = remember { LmsWebNav { stuckQuiz = it } }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("LMS", style = MaterialTheme.typography.titleLarge) },
            navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close") } },
        )
    }) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            UIKitView(
                factory = {
                    val config = WKWebViewConfiguration()
                    listOf(WKUserScriptInjectionTime.WKUserScriptInjectionTimeAtDocumentStart, WKUserScriptInjectionTime.WKUserScriptInjectionTimeAtDocumentEnd).forEach {
                        config.userContentController.addUserScript(WKUserScript(source = LmsStyle.inject, injectionTime = it, forMainFrameOnly = true))
                    }
                    val w = WKWebView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0), configuration = config)
                    w.navigationDelegate = nav
                    IosStore.userAgent?.let { w.customUserAgent = it }
                    val host = NSURL(string = url).host.orEmpty()
                    val cookies = IosStore.lmsCookie.orEmpty().split(";").map { it.trim() }.filter { "=" in it }.mapNotNull { kv ->
                        NSHTTPCookie.cookieWithProperties(mapOf<Any?, Any?>(
                            NSHTTPCookieName to kv.substringBefore("="), NSHTTPCookieValue to kv.substringAfter("="),
                            NSHTTPCookieDomain to host, NSHTTPCookiePath to "/", NSHTTPCookieSecure to "TRUE",
                        ))
                    }
                    val store = w.configuration.websiteDataStore.httpCookieStore
                    fun setNext(i: Int) {
                        if (i >= cookies.size) { w.loadRequest(NSURLRequest(uRL = NSURL(string = url))); return }
                        store.setCookie(cookies[i]) { setNext(i + 1) }
                    }
                    setNext(0)
                    web = w
                    w
                },
                modifier = Modifier.fillMaxSize(),
            )
            stuckQuiz?.let { page ->
                Surface(
                    Modifier.align(Alignment.BottomCenter).padding(16.dp).fillMaxWidth(), shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.secondaryContainer, shadowElevation = 6.dp,
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("This is taking long. Your answers may already be saved: the quiz page shows whether it's submitted.", style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = {
                            stuckQuiz = null; nav.done()
                            web?.let { w -> w.stopLoading(); IosStore.lmsBase?.let { b -> w.loadRequest(NSURLRequest(uRL = NSURL(string = "$b/$page"))) } }
                        }) { Text("Check the quiz") }
                    }
                }
            }
        }
    }
}

/** What the Moodle web view may load, and the watch on quiz sends (see IosLmsWeb). */
private class LmsWebNav(private val onStuck: (String?) -> Unit) : NSObject(), WKNavigationDelegateProtocol {
    private var timer: Job? = null

    fun done() { timer?.cancel(); timer = null }

    override fun webView(webView: WKWebView, decidePolicyForNavigationAction: WKNavigationAction, decisionHandler: (WKNavigationActionPolicy) -> Unit) {
        val req = decidePolicyForNavigationAction.request
        val u = req.URL
        val host = u?.host.orEmpty().lowercase()
        if ((u?.scheme == "http" || u?.scheme == "https") && host != "amizone.net" && !host.endsWith(".amizone.net")) {
            UIApplication.sharedApplication.openURL(u!!, emptyMap<Any?, Any?>(), null) // another website: Safari, never inside the app
            decisionHandler(WKNavigationActionPolicy.WKNavigationActionPolicyCancel)
            return
        }
        if (req.HTTPMethod == "POST" && u?.path.orEmpty().endsWith("/mod/quiz/processattempt.php")) {
            // The quiz's own page, from the address of the page that sent (it carries cmid).
            val cmid = webView.URL?.query.orEmpty().split('&').firstOrNull { it.startsWith("cmid=") }?.substringAfter('=')?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
            done()
            timer = MainScope().launch { delay(20_000); onStuck(cmid?.let { "mod/quiz/view.php?id=$it" }) }
        }
        decisionHandler(WKNavigationActionPolicy.WKNavigationActionPolicyAllow)
    }

    override fun webView(webView: WKWebView, didFinishNavigation: WKNavigation?) { done(); onStuck(null) }
}
