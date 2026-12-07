@file:OptIn(ExperimentalMaterial3Api::class, kotlinx.cinterop.ExperimentalForeignApi::class)

package com.rishabh.clockdown

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSHTTPCookie
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.WebKit.WKNavigation
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.darwin.NSObject
import kotlin.coroutines.resume

/** The scripts Android's sign-in uses on Amizone's login page (LoginScripts), the same on the iPhone. */
private object Scripts {
    const val READ_STATE = """(function () {
  var u = document.getElementsByName('_UserName')[0];
  var p = document.getElementsByName('_Password')[0];
  var t = document.getElementById('RecaptchaToken');
  var c = document.querySelector('input[name="cf-turnstile-response"]');
  return JSON.stringify({ fields: !!(u && p), id: u ? u.value : '', pw: p ? p.value : '',
    token: !!(t && t.value && c && c.value), active: (typeof userActive !== 'undefined') && userActive === true });
})()"""

    const val READ_ERROR = """(function () {
  var e = document.querySelector('.validation-summary-errors, .text-danger, .field-validation-error, .alert-danger, .ajs-message');
  return e ? e.innerText.trim().slice(0, 200) : '';
})()"""

    /** Presses the page's own Login button, so its own checks run (never form.submit()). */
    const val CLICK_LOGIN = """(function () {
  var b = document.querySelector('#loginform button[type="submit"], form[name="loginform"] button[type="submit"]');
  if (!b) return false; b.click(); return true;
})()"""

    /** Fills the saved login in, only into empty fields. JSON quoting makes any character safe. */
    fun prefill(id: String, pw: String) = """(function () {
  var u = document.getElementsByName('_UserName')[0];
  var p = document.getElementsByName('_Password')[0];
  if (!u || !p || u.value || p.value) return false;
  function fill(el, v) { el.value = v; el.dispatchEvent(new Event('input', { bubbles: true })); el.dispatchEvent(new Event('change', { bubbles: true })); }
  fill(u, ${JsonPrimitive(id)}); fill(p, ${JsonPrimitive(pw)}); return true;
})()"""
}

private class PageState(val fields: Boolean, val id: String, val pw: String, val token: Boolean, val active: Boolean)

private suspend fun WKWebView.js(script: String): Any? = suspendCancellableCoroutine { cont ->
    evaluateJavaScript(script) { result, _ -> if (cont.isActive) cont.resume(result) }
}

private suspend fun WKWebView.state(): PageState? = try {
    val o = Json.parseToJsonElement(js(Scripts.READ_STATE) as? String ?: return null).jsonObject
    fun b(k: String) = (o[k] as? JsonPrimitive)?.booleanOrNull ?: false
    fun s(k: String) = (o[k] as? JsonPrimitive)?.content.orEmpty()
    PageState(b("fields"), s("id"), s("pw"), b("token"), b("active"))
} catch (e: Exception) { null }

/**
 * Signing in to Amizone on the iPhone: Amizone's own login page in Apple's web view. The student types their login and
 * solves the captcha there. Once Amizone lands on its Home page with its sign-in cookie (.ASPXAUTH), the cookies and the web
 * view's user agent go to [onSignedIn] (Android's LoginDetector rule).
 *
 * Auto-login, as on Android: what was typed is remembered (memory only) and saved to the Keychain once the sign-in works.
 * Next time it is filled in, and Login is pressed for the student once the captcha is done and they have touched the page
 * (Amizone's page checks for a real touch). At most once per screen; if Amizone says the details are wrong they are forgotten.
 */
@Composable
fun IosSignIn(onSignedIn: (cookies: String, userAgent: String) -> Unit, onClose: () -> Unit, onDemo: () -> Unit) {
    val saved = remember { IosStore.loginId?.let { id -> IosStore.loginPassword?.let { id to it } } }
    var note by remember {
        mutableStateOf(if (saved != null) "Your saved login is filled in. Complete the captcha if it asks, then touch the page to sign in." else "Sign in as you do on Amizone's website. Clockdown keeps you signed in after that.")
    }
    var done by remember { mutableStateOf(false) }
    var web by remember { mutableStateOf<WKWebView?>(null) }
    var typed by remember { mutableStateOf<Pair<String, String>?>(null) }
    var submitted by remember { mutableStateOf(false) }
    var loads by remember { mutableStateOf(0) }

    val delegate = remember {
        LoginNavigation { w ->
            loads++
            if (done || w.URL?.path?.equals("/Home", ignoreCase = true) != true) return@LoginNavigation
            w.configuration.websiteDataStore.httpCookieStore.getAllCookies { list ->
                val amizone = list.orEmpty().filterIsInstance<NSHTTPCookie>().filter { it.domain.contains("amizone.net") }
                if (done || amizone.none { it.name == ".ASPXAUTH" }) return@getAllCookies
                done = true
                note = "Signed in. Reading your timetable…"
                typed?.let { (id, pw) -> IosStore.loginId = id; IosStore.loginPassword = pw } // it worked: keep it for next time
                val cookies = amizone.joinToString("; ") { it.name + "=" + it.value }
                w.evaluateJavaScript("navigator.userAgent") { ua, _ -> onSignedIn(cookies, (ua as? String) ?: IosAmizone.FALLBACK_UA) }
            }
        }
    }

    // Watch the login page: remember what is typed, fill in the saved login, press Login once when allowed.
    LaunchedEffect(web) {
        val w = web ?: return@LaunchedEffect
        var filled = false
        var seenLoads = 0
        repeat(240) {
            delay(500)
            if (done) return@LaunchedEffect
            val s = w.state() ?: return@repeat
            if (!s.fields) return@repeat
            if (s.id.isNotEmpty() && s.pw.isNotEmpty()) typed = s.id to s.pw
            // Sent back to the login page after pressing Login: Amizone's own words say why.
            if (submitted && loads > seenLoads + 1) {
                val err = (w.js(Scripts.READ_ERROR) as? String).orEmpty()
                if (err.contains("credential", ignoreCase = true)) { IosStore.forgetLogin(); note = "Amizone says the saved login is wrong, so it was forgotten. Please type your ID and password." }
                else note = "Amizone didn't accept the sign-in. Complete the captcha if it asks, then press Login."
                return@LaunchedEffect
            }
            if (saved == null) return@repeat
            if (!filled && s.id.isEmpty() && s.pw.isEmpty()) { filled = true; w.js(Scripts.prefill(saved.first, saved.second)) }
            if (!submitted && s.id == saved.first && s.pw == saved.second && s.token && s.active) {
                submitted = true; seenLoads = loads
                note = "Signing in…"
                w.js(Scripts.CLICK_LOGIN)
            }
        }
    }

    PlatformBack(onBack = onClose)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sign in to Amizone", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close") } },
                actions = { TextButton(onClick = onDemo) { Text("See a demo") } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
            UIKitView(
                factory = {
                    WKWebView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0), configuration = WKWebViewConfiguration()).apply {
                        navigationDelegate = delegate
                        loadRequest(NSURLRequest(uRL = NSURL(string = "https://s.amizone.net/")))
                        web = this
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Tells the sign-in screen each time a page has finished loading. */
private class LoginNavigation(private val onFinished: (WKWebView) -> Unit) : NSObject(), WKNavigationDelegateProtocol {
    override fun webView(webView: WKWebView, didFinishNavigation: WKNavigation?) = onFinished(webView)
}
