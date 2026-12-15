@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.rishabh.clockdown

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.HTTPShouldHandleCookies
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.dataUsingEncoding
import platform.Foundation.setHTTPBody
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.posix.memcpy
import kotlin.coroutines.resume

actual suspend fun httpFetch(url: String, body: String?, cookie: String?): ByteArray? = suspendCancellableCoroutine { cont ->
    val req = NSMutableURLRequest(uRL = NSURL(string = url))
    req.setTimeoutInterval(20.0)
    if (cookie != null) { req.HTTPShouldHandleCookies = false; req.setValue(cookie, forHTTPHeaderField = "Cookie") }
    if (body != null) {
        req.setHTTPMethod("POST")
        req.setValue("application/json", forHTTPHeaderField = "Content-Type")
        req.setHTTPBody(NSString.create(string = body).dataUsingEncoding(NSUTF8StringEncoding))
    }
    val task = NSURLSession.sharedSession.dataTaskWithRequest(req) { data, response, error ->
        val code = (response as? NSHTTPURLResponse)?.statusCode?.toInt() ?: 0
        val bytes = if (error != null || code !in 200..299 || data == null) null
        else ByteArray(data.length.toInt()).also { out -> if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) } }
        if (cont.isActive) cont.resume(bytes)
    }
    task.resume()
    cont.invokeOnCancellation { task.cancel() }
}
