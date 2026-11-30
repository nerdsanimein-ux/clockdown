package com.rishabh.clockdown

import android.annotation.SuppressLint
import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.JsResult
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.rishabh.clockdown.ui.theme.ClockdownTheme
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

/**
 * The only changes made to Moodle's pages: hide the site's own top bar, footer, side-panel buttons and chat bubble (the app has
 * its own bar), and keep wide pages from scrolling sideways. LAYOUT ONLY: Moodle keeps its own colours. Earlier versions
 * repainted Moodle in the app's colours, which left white text on boxes that stayed light in dark mode. Dark mode is now the
 * WebView's own darkening (see [LmsWebActivity]), which darkens every part of the page consistently.
 * It never touches, clicks, fills in or rewires anything; if Moodle changes shape, the page just shows its own bars again.
 */
object LmsStyle {
    val css: String = """
        body{padding-top:0!important;} #page{margin-top:0!important;} #topofscroll{margin-top:0!important;}
        nav.navbar,.navbar.fixed-top,#page-footer,footer,.btn-footer-popover,#ai-tutor-widget,.drawer-toggles,.drawer-left-toggle,.drawer-right-toggle{display:none!important;}
        .breadcrumb,nav[aria-label="Navigation bar"]{display:none!important;}
        html,body{overflow-x:clip!important;} /* clip, not hidden: "hidden" made Moodle's quiz page draw blank (Chromium, with its fixed-drawer layout) */
        .yui3-panel.moodle-dialogue{width:calc(100vw - 16px)!important;max-width:calc(100vw - 16px)!important;left:8px!important;min-width:0!important;}
        .yui3-panel.moodle-dialogue .moodle-dialogue-wrap,.yui3-panel.moodle-dialogue .moodle-dialogue-bd,.yui3-panel.moodle-dialogue .moodle-dialogue-hd{width:auto!important;max-width:100%!important;min-width:0!important;}
        .fp-generallayout > .fp-repo-area,.fp-generallayout > .col-md-3,.fp-generallayout > .col-md-9{flex:0 0 100%!important;max-width:100%!important;width:100%!important;}
        .fp-generallayout .fp-repo-area{display:flex!important;flex-direction:row!important;flex-wrap:wrap!important;gap:6px;}
    """.trimIndent().replace(Regex("\\s*\\n\\s*"), " ")

    /** The script that adds (or refreshes) the stylesheet. Wrapped so that any problem is swallowed and the page is left as it was. */
    val inject: String =
        "(function(){try{var s=document.getElementById('cd-style');if(!s){s=document.createElement('style');s.id='cd-style';(document.head||document.documentElement).appendChild(s);}" +
            "s.textContent=${JSONObject.quote(css)};}catch(e){}})();"
}

/**
 * A quiz page sending answers to the LMS (Next page, or "Submit all and finish"). On 26 Nov 2026 the page after "Submit all
 * and finish" stayed blank and loading, although the LMS had recorded the submit; the student thought it failed. So when the
 * page after a send hasn't finished within [STUCK_MS], the student is offered the quiz's own page, which shows whether it
 * is submitted, and the facts are reported so the cause can be found.
 */
object LmsQuizSend {
    const val STUCK_MS = 20_000L
    fun isSend(url: String) = runCatching { java.net.URI(url).path.orEmpty().endsWith("/mod/quiz/processattempt.php") }.getOrDefault(false)

    /** The quiz's own page ("mod/quiz/view.php?id=5"), from the address of the quiz page that sent (it carries cmid), or null. */
    fun quizPage(sendingPageUrl: String?): String? {
        val q = runCatching { java.net.URI(sendingPageUrl ?: return null).rawQuery }.getOrNull() ?: return null
        val cmid = q.split('&').firstNotNullOfOrNull { p -> p.substringAfter("cmid=", "").takeIf { p.startsWith("cmid=") } }
        return cmid?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }?.let { "mod/quiz/view.php?id=$it" }
    }
}

/**
 * Moodle's own page, in the app, signed in with the LMS session. Used for the upload page, quizzes, wikis, links and "Open in
 * browser". Only amizone.net pages load here; any other address opens in the phone's browser instead.
 */
class LmsWebActivity : ComponentActivity() {
    private var web: WebView? = null
    private var firstUrl = ""
    private var reSignedOn = false
    private var loadProgress by mutableIntStateOf(0)
    private var problem by mutableStateOf<String?>(null)
    private var chooser by mutableStateOf(false)
    private var downloading by mutableStateOf<String?>(null) // name of the attachment being fetched
    private var noViewer by mutableStateOf<File?>(null)
    private var pageTitle by mutableStateOf("")
    private var chooserCallback: ValueCallback<Array<Uri>>? = null
    private var chooserParams: WebChromeClient.FileChooserParams? = null

    // A quiz send in flight: when it started (0 = none), whether a page appeared since, the LMS's HTTP status if it sent one,
    // the quiz's own page, and the other websites the page loaded from since (host names only, to spot one that hangs).
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var sendStartedAt = 0L
    private var sendShown = false
    private var sendStatus: Int? = null
    private var sendQuizPage: String? = null
    private val sendHosts = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var sendStuck by mutableStateOf(false)
    private val sendCheck = Runnable {
        if (sendStartedAt == 0L) return@Runnable
        sendStuck = true
        CrashReporting.noteQuizSendStuck(this, (System.currentTimeMillis() - sendStartedAt) / 1000, sendStatus, sendShown, loadProgress, sendHosts.sorted())
    }

    private fun sendDone() { sendStartedAt = 0L; sendStuck = false; handler.removeCallbacks(sendCheck) }

    /** "Check the quiz": stop the stuck page and open the quiz's own page, which says whether the attempt is submitted. */
    private fun checkQuiz() {
        sendDone()
        val w = web ?: return
        val page = sendQuizPage
        val base = LmsSession.base(this)
        if (page == null || base == null) { openInBrowser(this, firstUrl.substringAfter("$base/")); return }
        w.stopLoading()
        w.loadUrl("$base/$page")
    }

    private val pickFile = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        deliver(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
    }
    private val scan = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        deliver(if (r.resultCode == Activity.RESULT_OK) r.data?.data?.let { arrayOf(it) } else null)
    }

    /** The WebView wants exactly ONE answer per file chooser: the files, or null for none. */
    private fun deliver(uris: Array<Uri>?) {
        chooserCallback?.onReceiveValue(uris)
        chooserCallback = null; chooserParams = null; chooser = false
    }

    @SuppressLint("SetJavaScriptEnabled") // Moodle's pages (and its file picker) don't work without it
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        firstUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
        val base = LmsSession.base(this)
        val cookie = LmsSession.cookie(this)
        if (base == null || cookie == null || !firstUrl.startsWith(base)) { finish(); return } // only ever the signed-in LMS
        setResult(Activity.RESULT_OK)
        putCookies(base, cookie)

        val w = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            // Moodle's video player (video.js) starts its YouTube frame by script after the tap on its own play button; with the
            // default "needs a tap inside the frame" rule the video sat loading forever.
            settings.mediaPlaybackRequiresUserGesture = false
            // Dark mode: the WebView darkens Moodle itself (needs this activity's night theme, Theme.Clockdown.Web). Android 13+;
            // older phones show Moodle in its normal light colours, which stay readable.
            if (android.os.Build.VERSION.SDK_INT >= 33) settings.isAlgorithmicDarkeningAllowed = true
            Session.userAgent(this@LmsWebActivity)?.let { settings.userAgentString = it }
            setDownloadListener { url, ua, cd, mime, _ -> download(url, ua, cd, mime) }
            webViewClient = client()
            webChromeClient = chrome()
        }
        web = w
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (fullScreen != null) leaveFullScreen() else if (w.canGoBack()) w.goBack() else finish() }
        })
        setContent {
            ClockdownTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { finish() }) { Icon(Icons.Filled.Close, contentDescription = "Close") }
                            Text(pageTitle.ifBlank { "Moodle" }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            IconButton(onClick = { problem = null; w.reload() }) { Icon(Icons.Filled.Refresh, contentDescription = "Reload") }
                        }
                        if (loadProgress in 1..99) LinearProgressIndicator(progress = { loadProgress / 100f }, Modifier.fillMaxWidth())
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            AndroidView(factory = { w }, modifier = Modifier.fillMaxSize())
                            problem?.let { message ->
                                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                                    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(message, style = MaterialTheme.typography.titleMedium)
                                        Button(onClick = { problem = null; w.reload() }, Modifier.padding(top = 16.dp)) { Text("Try again") }
                                        OutlinedButton(onClick = { finish() }, Modifier.padding(top = 8.dp)) { Text("Close") }
                                    }
                                }
                            }
                        }
                    }
                    if (chooser) FileChooserDialog()
                    downloading?.let { name ->
                        AlertDialog(onDismissRequest = {}, confirmButton = {}, title = { Text("Opening file") }, text = {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Text(name); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                        })
                    }
                    noViewer?.let { NoViewerDialog(LmsFile(it.name, it), AndroidLmsActions(this@LmsWebActivity)) { noViewer = null } }
                    if (sendStuck) AlertDialog(
                        onDismissRequest = { sendStuck = false },
                        title = { Text("The quiz page is taking too long") },
                        text = {
                            Text("The page after your quiz hasn't finished loading for 20 seconds. Your quiz may already be submitted.\n\n" +
                                "Tap Check the quiz to see its status before you try again.")
                        },
                        confirmButton = { Button(onClick = ::checkQuiz) { Text("Check the quiz") } },
                        dismissButton = { TextButton(onClick = { sendStuck = false }) { Text("Keep waiting") } },
                    )
                }
            }
        }
        w.loadUrl(firstUrl)
    }

    override fun onDestroy() {
        // A pending chooser must still be answered, or the page's own file button would stop working until reload.
        chooserCallback?.onReceiveValue(null); chooserCallback = null
        handler.removeCallbacksAndMessages(null)
        web?.destroy(); web = null
        super.onDestroy()
    }

    /** Sets the saved LMS cookies for the WebView, scoped to the semester's folder like the site itself does. */
    private fun putCookies(base: String, cookie: String) {
        val path = java.net.URI(base).path.trimEnd('/') + "/"
        val cm = CookieManager.getInstance()
        cookie.split(';').map { it.trim() }.filter { '=' in it }.forEach { cm.setCookie(base, "$it; Path=$path; Secure; HttpOnly") }
        cm.flush()
    }

    private var shownAPage = false // false until a Moodle page has actually been drawn here

    private fun client() = object : WebViewClient() {
        // Watched from the moment the request leaves: onPageStarted only comes once the LMS starts answering, so a send that
        // gets no answer at all would never be noticed there. Called on a background thread; nothing is changed or blocked.
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (request.isForMainFrame && LmsQuizSend.isSend(request.url.toString())) handler.post {
                sendStartedAt = System.currentTimeMillis(); sendShown = false; sendStatus = null; sendHosts.clear()
                sendQuizPage = LmsQuizSend.quizPage(view.url)
                handler.removeCallbacks(sendCheck)
                handler.postDelayed(sendCheck, LmsQuizSend.STUCK_MS)
            } else if (sendStartedAt > 0) request.url.host?.lowercase()?.takeIf { !it.endsWith("amizone.net") }?.let { sendHosts.add(it) }
            return null
        }
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            // Inside a frame (a YouTube player in a section, say) the frame does its own thing: the page itself stays here.
            if (!request.isForMainFrame || LoginDetector.allowedPage(url)) return false
            // Anything that isn't Amity's own site (a link in a course, a mailto) opens outside the app.
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
            // A course link opened straight through (Moodle redirects to it) leaves nothing to show here: don't stay behind as a blank page.
            if (!shownAPage) finish()
            return true
        }
        override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) { problem = null }
        override fun onPageCommitVisible(view: WebView, url: String) {
            shownAPage = true; if (sendStartedAt > 0) sendShown = true
            view.evaluateJavascript(LmsStyle.inject, null)
        }
        override fun onPageFinished(view: WebView, url: String) {
            sendDone() // only a page that fully loaded counts: a blank page still loading is exactly what students saw
            view.evaluateJavascript(LmsStyle.inject, null)
            pageTitle = view.title.orEmpty().substringBefore('|').trim()
            if (url.substringBefore('?').endsWith("/login/index.php")) signedOut(view)
        }
        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) problem = "Couldn't reach the LMS. Check your connection and try again."
        }
        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
            if (request.isForMainFrame && sendStartedAt > 0) sendStatus = errorResponse.statusCode
            if (request.isForMainFrame && errorResponse.statusCode >= 500) problem = "The LMS had a problem (HTTP ${errorResponse.statusCode}). Please try again."
        }
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel() // never proceed past a certificate error
            problem = "Couldn't verify the LMS's security certificate, so the page was not loaded."
        }
    }

    /** The page we asked for sent us to the login page: sign on again ONCE, then go back to what was asked for. */
    private fun signedOut(view: WebView) {
        if (reSignedOn) { problem = "Your LMS sign-in has expired. Open the LMS tab and pull down to refresh, then try again."; return }
        reSignedOn = true
        thread {
            val r = LmsSso.signOn(applicationContext)
            runOnUiThread {
                if (r is SsoResult.Ok) {
                    LmsSession.save(applicationContext, r.base, r.cookie, r.label)
                    putCookies(r.base, r.cookie)
                    view.loadUrl(firstUrl)
                } else problem = if (r is SsoResult.AmizoneExpired) "Amizone sign-in needed. Reconnect Amizone from the app, then try again." else "Couldn't sign in to the LMS right now. Please try again later."
            }
        }
    }

    /** A video gone full screen (the player's own button): shown over everything until it closes or Back is pressed. */
    private var fullScreen: Pair<android.view.View, WebChromeClient.CustomViewCallback>? = null

    private fun leaveFullScreen() {
        val (view, callback) = fullScreen ?: return
        fullScreen = null
        (window.decorView as android.widget.FrameLayout).removeView(view)
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        callback.onCustomViewHidden()
    }

    private fun chrome() = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) { loadProgress = newProgress }
        override fun onShowCustomView(view: android.view.View, callback: CustomViewCallback) {
            leaveFullScreen()
            fullScreen = view to callback
            (window.decorView as android.widget.FrameLayout).addView(view, android.widget.FrameLayout.LayoutParams(-1, -1))
            androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
        override fun onHideCustomView() = leaveFullScreen()
        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            chooserCallback?.onReceiveValue(null) // a new request replaces an unanswered one
            chooserCallback = callback; chooserParams = params; chooser = true
            return true
        }
        override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean {
            android.app.AlertDialog.Builder(this@LmsWebActivity).setMessage(message).setPositiveButton("OK") { _, _ -> result.confirm() }.setOnCancelListener { result.cancel() }.show(); return true
        }
        override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean {
            android.app.AlertDialog.Builder(this@LmsWebActivity).setMessage(message)
                .setPositiveButton("OK") { _, _ -> result.confirm() }.setNegativeButton("Cancel") { _, _ -> result.cancel() }.setOnCancelListener { result.cancel() }.show(); return true
        }
    }

    /** "Add a file": from the phone, scan pages into a PDF, or one of the PDFs scanned earlier. Nothing is chosen until the student taps. */
    @androidx.compose.runtime.Composable
    private fun FileChooserDialog() {
        val scans = remember { recentScans(this) }
        AlertDialog(
            onDismissRequest = { deliver(null) },
            title = { Text("Add a file") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { chooserParams?.let { pickFile.launch(it.createIntent()) } }, Modifier.fillMaxWidth()) { Text("Choose from this phone") }
                    OutlinedButton(onClick = { scan.launch(Intent(this@LmsWebActivity, ScanActivity::class.java)) }, Modifier.fillMaxWidth()) { Text("Scan pages to PDF") }
                    Text("Moodle takes one file each time. To add more, tap its Add button again. Several pages scanned together become one PDF.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (scans.isNotEmpty()) {
                        Text("Scanned earlier", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
                        scans.take(4).forEach { f ->
                            Text(f.name, Modifier.fillMaxWidth().clickable { deliver(arrayOf(androidx.core.content.FileProvider.getUriForFile(this@LmsWebActivity, "$packageName.files", f))) }.padding(vertical = 8.dp),
                                style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { deliver(null) }) { Text("Cancel") } },
        )
    }

    /**
     * A file linked from a Moodle page (an attachment in an announcement, a slide deck): fetched with this page's sign-in and
     * opened at once, the same way course files are. A silent download into a hidden folder looked like "nothing happened".
     */
    private fun download(url: String, ua: String?, cd: String?, mime: String?) {
        if (!LoginDetector.allowedPage(url) || downloading != null) return
        val name = LmsFiles.safeName(URLUtil.guessFileName(url, cd, mime), "file")
        downloading = name
        val cookie = CookieManager.getInstance().getCookie(url).orEmpty()
        thread {
            val f = try { LmsFiles.fetchUrl(applicationContext, url, cookie, ua.orEmpty(), name) } catch (e: Exception) { null }
            runOnUiThread {
                downloading = null
                when {
                    f == null -> problem = "Couldn't download \"$name\". Check your connection and try again."
                    !viewFile(this, f) -> noViewer = f
                }
            }
        }
    }

    companion object {
        private const val EXTRA_URL = "url"

        /** [path] is relative to the semester's folder ("mod/assign/view.php?id=5"); the address is built from the saved LMS session. */
        fun open(ctx: Context, path: String) {
            val base = LmsSession.base(ctx) ?: return
            ctx.startActivity(Intent(ctx, LmsWebActivity::class.java).putExtra(EXTRA_URL, "$base/$path"))
        }

        /**
         * Amizone in the phone's own browser (Chrome etc.), where the LMS opens from Amizone's own LMS button. The browser keeps its
         * own Amizone sign-in, separate from the app's: once signed in there, it stays signed in. [path] is the in-app fallback.
         */
        fun openInBrowser(ctx: Context, path: String) {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://s.amizone.net/Home")).addCategory(Intent.CATEGORY_BROWSABLE)) }
                .onFailure { open(ctx, path) } // no browser on the phone: the in-app view still works
        }

        /** PDFs the scanner made earlier, newest first. */
        fun recentScans(ctx: Context): List<File> =
            File(ctx.filesDir, LmsStore.SCANS).listFiles { f -> f.isFile && f.name.endsWith(".pdf") }?.sortedByDescending { it.lastModified() }.orEmpty()
    }
}
