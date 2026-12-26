package com.felixwrn.wrnchat.data

import com.felixwrn.wrnchat.core.IrcMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/**
 * Liest anonym mit. Geschrieben wird über Helix, deshalb kommen auch eigene
 * Nachrichten hier wieder an. Alle Zustände liegen auf dem Dispatcher von [scope],
 * der nur einen Thread nutzen darf.
 */
class IrcConnection(
    private val scope: CoroutineScope,
    private val client: OkHttpClient,
    private val url: String,
    private val channels: () -> List<String>,
    private val onMessage: (IrcMessage) -> Unit,
    private val onConnected: (Boolean) -> Unit,
) {
    private var socket: WebSocket? = null
    private var watchdog: Job? = null
    private var reconnect: Job? = null
    private var lastData = 0L
    private var failures = 0

    fun start() {
        if (socket != null) return
        reconnect?.cancel()
        reconnect = null
        lastData = System.nanoTime()
        val listener = Listener()
        socket = client.newWebSocket(Request.Builder().url(url).build(), listener)
        watchdog?.cancel()
        // Im Mobilfunk reißen Verbindungen oft still ab, deshalb eigener Ping
        watchdog = scope.launch {
            while (true) {
                delay(15_000)
                if (System.nanoTime() - lastData > 35_000_000_000L) { lost(socket); break }
                socket?.send("PING :wrnchat")
            }
        }
    }

    fun stop() {
        reconnect?.cancel()
        reconnect = null
        watchdog?.cancel()
        socket?.cancel()
        socket = null
        onConnected(false)
    }

    /** Netz ist wieder da: nicht auf den nächsten Versuch warten. */
    fun retryNow() {
        if (socket == null && reconnect != null) { failures = 0; start() }
    }

    fun join(channel: String) { socket?.send("JOIN #$channel") }
    fun part(channel: String) { socket?.send("PART #$channel") }

    private fun lost(which: WebSocket?) {
        if (which == null || which !== socket) return // schon ersetzt
        which.cancel()
        socket = null
        onConnected(false)
        val wait = minOf(30_000L, 1000L shl minOf(failures++, 5))
        reconnect = scope.launch {
            delay(wait)
            reconnect = null
            start()
        }
        watchdog?.cancel()
    }

    private inner class Listener : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            scope.launch {
                if (webSocket !== socket) return@launch
                webSocket.send("CAP REQ :twitch.tv/tags twitch.tv/commands")
                webSocket.send("NICK justinfan${(10000..89999).random()}")
                channels().forEach(::join)
            }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            scope.launch {
                if (webSocket !== socket) return@launch
                lastData = System.nanoTime()
                for (line in text.split("\r\n")) {
                    val msg = IrcMessage.parse(line) ?: continue
                    when (msg.command) {
                        "PING" -> webSocket.send("PONG :${msg.params.firstOrNull().orEmpty()}")
                        "RECONNECT" -> { lost(webSocket); return@launch }
                        "001" -> { failures = 0; onConnected(true) }
                        else -> onMessage(msg)
                    }
                }
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { scope.launch { lost(webSocket) } }
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { scope.launch { lost(webSocket) } }
    }
}
