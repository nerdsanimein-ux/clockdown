package com.rishabh.clockdown

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

// Live event rooms: the Cloudflare chat server in tools/community/chat. Each platform supplies the WebSocket.

/** An open room connection. */
interface ChatSocket { fun send(text: String); fun close() }

/** Called on any thread. [onClosed]'s [error] is null for a normal close. */
interface ChatListener { fun onText(text: String); fun onClosed(error: String?) }

fun interface ChatConnector { fun connect(url: String, listener: ChatListener): ChatSocket }

/**
 * What the app gives the rooms: the WebSocket, the Amizone session (cookie and user agent, for the one-time check),
 * and where the chat token and the student's consent are kept.
 */
class ChatAccess(
    val connector: ChatConnector,
    val amizone: () -> Pair<String, String>?,
    val token: () -> String?,
    val saveToken: (String?) -> Unit,
    val consented: () -> Boolean,
    val consent: () -> Unit,
)

object Chat {
    const val SERVER = "https://clockdown-chat.elocent-mail-inbound.workers.dev"

    /** The one-time check: the server reads Amizone with this session (and keeps none of it), and returns a token or why not. */
    suspend fun auth(cookie: String, ua: String): Pair<String?, String?> {
        val body = JsonObject(mapOf("cookie" to JsonPrimitive(cookie), "ua" to JsonPrimitive(ua))).toString()
        val reply = httpFetch("$SERVER/auth", body)?.decodeToString() ?: return null to "network"
        val o = runCatching { Json.parseToJsonElement(reply).jsonObject }.getOrNull() ?: return null to "network"
        return if (o["ok"]?.jsonPrimitive?.booleanOrNull == true) o["token"]?.jsonPrimitive?.content to null
        else null to (o["error"]?.jsonPrimitive?.content ?: "network")
    }

    fun roomUrl(eventId: String, token: String) = SERVER.replace("https://", "wss://") + "/room/$eventId?token=$token"

    /** Why a room can't be joined, in plain words. */
    fun problem(code: String): String = when (code) {
        "signin" -> "Sign in to Amizone first: rooms are for Amity students."
        "under18" -> "Rooms are for students aged 18 and over."
        "age" -> "Couldn't confirm your age from Amizone, so rooms aren't available yet."
        "banned" -> "You can't join rooms for now: a moderator paused your access."
        "blocked" -> "Couldn't check with Amizone right now. Try again in a bit."
        "closed" -> "This room isn't open, or it's for another campus."
        else -> "Couldn't connect. Check your internet and try again."
    }
}

/** One live room's state, for the room screen. All changes happen on [scope] (the screen's, so the main thread). */
class LiveRoom(private val access: ChatAccess, private val eventId: String, private val scope: CoroutineScope) {
    val messages = mutableStateListOf<ChatMessage>()
    var me by mutableStateOf<String?>(null)
    var here by mutableIntStateOf(0)
    var open by mutableStateOf(true)
    var problem by mutableStateOf<String?>(null)
    var notice by mutableStateOf<String?>(null)
    var connecting by mutableStateOf(true)
    /** Goes up each time one of my messages is posted (the server echoed it): the screen then clears the text box. */
    var posted by mutableIntStateOf(0)
    private var socket: ChatSocket? = null
    private var retried = false

    fun start() {
        connecting = true; problem = null
        scope.launch {
            var token = access.token()
            if (token == null) {
                val (cookie, ua) = access.amizone() ?: run { problem = Chat.problem("signin"); connecting = false; return@launch }
                val (t, err) = Chat.auth(cookie, ua)
                if (t == null) { problem = Chat.problem(err ?: "network"); connecting = false; return@launch }
                access.saveToken(t); token = t
            }
            socket = access.connector.connect(Chat.roomUrl(eventId, token), object : ChatListener {
                override fun onText(text: String) { scope.launch { handle(text) } }
                override fun onClosed(error: String?) {
                    scope.launch {
                        connecting = false
                        if (error == null) return@launch
                        if (error == "4001") { open = false; notice = "This room was closed."; return@launch }
                        if (error == "4000") { notice = "This room is open on another device."; return@launch }
                        // An expired or refused token: get a new one once.
                        if (error == "401" && !retried) { retried = true; access.saveToken(null); start() }
                        else if (error == "403") problem = Chat.problem("closed")
                        else if (me == null) problem = Chat.problem("network")
                        else notice = "Disconnected. Reopen the room to reconnect."
                    }
                }
            })
        }
    }

    private fun handle(text: String) {
        val o = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
        fun s(k: String) = o[k]?.jsonPrimitive?.content
        when (s("t")) {
            "hello" -> {
                connecting = false; me = s("me"); open = o["open"]?.jsonPrimitive?.booleanOrNull != false
                messages.clear()
                o["history"]?.jsonArray?.forEach { m -> message(m.jsonObject)?.let { messages += it } }
            }
            "msg" -> message(o)?.let { messages += it; if (it.mine) posted++ }
            "here" -> here = s("n")?.toIntOrNull() ?: here
            "hide" -> messages.removeAll { it.id == s("id") }
            "err" -> notice = s("text")
        }
    }

    private fun message(o: JsonObject): ChatMessage? {
        val name = o["name"]?.jsonPrimitive?.content ?: return null
        return ChatMessage(name, o["text"]?.jsonPrimitive?.content.orEmpty(), mine = name == me, id = o["id"]?.jsonPrimitive?.content.orEmpty(),
            at = o["ts"]?.jsonPrimitive?.longOrNull ?: 0)
    }

    fun send(text: String) { socket?.send(JsonObject(mapOf("t" to JsonPrimitive("send"), "text" to JsonPrimitive(text))).toString()) }
    fun report(id: String) { socket?.send(JsonObject(mapOf("t" to JsonPrimitive("report"), "id" to JsonPrimitive(id))).toString()) }
    fun close() { socket?.close(); socket = null }
}
