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
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitView
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSHTTPCookie
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.WebKit.WKNavigation
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.darwin.NSObject

/**
 * Signing in to Amizone on the iPhone: Amizone's own login page in Apple's web view. The student types their login and
 * solves the captcha there; the app never sees the password. Once Amizone lands on its Home page with its sign-in cookie
 * (.ASPXAUTH), the cookies and the web view's user agent are handed to [onSignedIn] (the same test as Android's LoginDetector).
 */
@Composable
fun IosSignIn(onSignedIn: (cookies: String, userAgent: String) -> Unit, onClose: () -> Unit) {
    var note by remember { mutableStateOf("Sign in as you do on Amizone's website. Clockdown keeps you signed in after that.") }
    var done by remember { mutableStateOf(false) }
    // The web view only keeps a weak reference to its delegate, so it lives here.
    val delegate = remember {
        LoginNavigation { web ->
            if (done || web.URL?.path?.equals("/Home", ignoreCase = true) != true) return@LoginNavigation
            web.configuration.websiteDataStore.httpCookieStore.getAllCookies { list ->
                val amizone = list.orEmpty().filterIsInstance<NSHTTPCookie>().filter { it.domain.contains("amizone.net") }
                if (done || amizone.none { it.name == ".ASPXAUTH" }) return@getAllCookies
                done = true
                note = "Signed in. Reading your timetable…"
                val cookies = amizone.joinToString("; ") { it.name + "=" + it.value }
                web.evaluateJavaScript("navigator.userAgent") { ua, _ -> onSignedIn(cookies, (ua as? String) ?: IosAmizone.FALLBACK_UA) }
            }
        }
    }
    PlatformBack(onBack = onClose)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sign in to Amizone", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close") } },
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
