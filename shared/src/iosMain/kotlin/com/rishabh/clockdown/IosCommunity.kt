@file:OptIn(kotlin.experimental.ExperimentalNativeApi::class)

package com.rishabh.clockdown

/** The iPhone side of Community: whether the tab shows, and the background check for new events. */
object IosCommunity {
    val debug get() = Platform.isDebugBinary
    /** Debug builds (Xcode runs) always; release builds from launch day ([Community.LIVE]). */
    val shown get() = Community.LIVE || debug

    /** What the tab just showed won't be announced later. */
    fun markSeen(posts: List<CommunityPost>) {
        IosStore.communitySeen = Community.visible(posts, IosStore.communityCampus, debug, nowMillis()).map { it.id }.toSet()
    }

    /** From background refresh: a notification for each new event (the moderator ticked "Notify"). */
    suspend fun check() {
        val campus = IosStore.communityCampus ?: return
        if (!shown) return
        val posts = Community.fetch() ?: return
        val (news, seen) = Community.fresh(posts, campus, debug, nowMillis(), IosStore.communitySeen)
        IosStore.communitySeen = seen
        news.forEach { IosReminders.announce("c-${it.id}", it.title, Community.whenText(it) + (if (it.venue.isBlank()) "" else " · " + it.venue), "community") }
    }
}

/** Live rooms on iPhone: NSURLSession's WebSocket, the Amizone session for the one-time check, token and consent in IosStore. */
object IosChat {
    val access = ChatAccess(
        connector = { url, l -> IosChatSocket(url, l) },
        amizone = { IosStore.cookies?.let { it to (IosStore.userAgent ?: IosAmizone.FALLBACK_UA) } },
        token = { IosStore.chatToken },
        saveToken = { IosStore.chatToken = it },
        consented = { IosStore.chatConsent },
        consent = { IosStore.chatConsent = true },
    )
}

private class IosChatSocket(url: String, private val l: ChatListener) : ChatSocket {
    private val task = platform.Foundation.NSURLSession.sharedSession.webSocketTaskWithURL(platform.Foundation.NSURL(string = url))
    private var closed = false

    init { task.resume(); receive() }

    private fun receive() {
        task.receiveMessageWithCompletionHandler { message, error ->
            if (error != null) {
                if (!closed) {
                    closed = true
                    val http = (task.response as? platform.Foundation.NSHTTPURLResponse)?.statusCode?.toInt()
                    val ws = task.closeCode.toInt()
                    l.onClosed(when { ws >= 4000 -> ws.toString(); http != null && http >= 400 -> http.toString(); else -> "network" })
                }
                return@receiveMessageWithCompletionHandler
            }
            message?.string?.let(l::onText)
            receive()
        }
    }

    override fun send(text: String) {
        task.sendMessage(platform.Foundation.NSURLSessionWebSocketMessage(string = text)) { _ -> }
    }

    override fun close() { closed = true; task.cancelWithCloseCode(1000, null) }
}
