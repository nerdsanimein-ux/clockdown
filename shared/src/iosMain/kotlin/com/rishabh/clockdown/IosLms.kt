@file:OptIn(kotlinx.cinterop.BetaInteropApi::class, kotlinx.cinterop.ExperimentalForeignApi::class, ExperimentalMaterial3Api::class)

package com.rishabh.clockdown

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

    fun clear() = d.removeObjectForKey("lms")
}

/** The LMS screens' phone actions on the iPhone. Moodle pages (and files, which the web view shows) open in [openWeb]. */
class IosLmsActions(private val ua: () -> String, private val openWeb: (String) -> Unit, private val onChanged: () -> Unit) : LmsActions {
    override fun open(path: String) { IosStore.lmsBase?.let { openWeb("$it/$path") } }
    override fun openInBrowser(path: String) = openUrl("https://s.amizone.net/Home")
    override fun openUrl(url: String) { UIApplication.sharedApplication.openURL(NSURL(string = url), emptyMap<Any?, Any?>(), null) }
    override suspend fun fetchFile(item: LmsItem): LmsFile? = null // the in-app Moodle view shows files itself
    override fun viewFile(f: LmsFile) = false
    override fun shareFile(f: LmsFile) {}
    override fun toast(text: String) {}
    override fun openStore(appId: String) {}
    override suspend fun leaderboard(courseId: Int) = IosLms.leaderboard(ua(), courseId)
    override suspend fun refreshAssign(cmid: Int) = IosLms.refreshAssign(ua(), cmid).also { onChanged() }
}

/** A Moodle page inside the app, signed in with the LMS session (its cookies are handed to the web view first). */
@Composable
fun IosLmsWeb(url: String, onClose: () -> Unit) {
    PlatformBack(onBack = onClose)
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("LMS", style = MaterialTheme.typography.titleLarge) },
            navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close") } },
        )
    }) { padding ->
        UIKitView(
            factory = {
                val web = WKWebView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0), configuration = WKWebViewConfiguration())
                val host = NSURL(string = url).host.orEmpty()
                val cookies = IosStore.lmsCookie.orEmpty().split(";").map { it.trim() }.filter { "=" in it }.mapNotNull { kv ->
                    NSHTTPCookie.cookieWithProperties(mapOf<Any?, Any?>(
                        NSHTTPCookieName to kv.substringBefore("="), NSHTTPCookieValue to kv.substringAfter("="),
                        NSHTTPCookieDomain to host, NSHTTPCookiePath to "/", NSHTTPCookieSecure to "TRUE",
                    ))
                }
                val store = web.configuration.websiteDataStore.httpCookieStore
                fun setNext(i: Int) {
                    if (i >= cookies.size) { web.loadRequest(NSURLRequest(uRL = NSURL(string = url))); return }
                    store.setCookie(cookies[i]) { setNext(i + 1) }
                }
                setNext(0)
                web
            },
            modifier = Modifier.padding(padding).fillMaxSize(),
        )
    }
}
