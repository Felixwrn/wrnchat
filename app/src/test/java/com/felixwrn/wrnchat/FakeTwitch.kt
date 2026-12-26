package com.felixwrn.wrnchat

import com.felixwrn.wrnchat.data.Endpoints
import java.util.concurrent.CopyOnWriteArrayList
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

/** Spielt Twitch, die Emote-Dienste und den Verlauf nach. */
class FakeTwitch {
    val requests = CopyOnWriteArrayList<Pair<String, String>>()
    val sockets = CopyOnWriteArrayList<WebSocket>()
    val answers = HashMap<String, () -> MockResponse>()
    var history = "[]"

    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                if (path == "/irc") return MockResponse().withWebSocketUpgrade(Irc())
                requests += "${request.method} $path" to request.body.readUtf8()
                val route = path.substringBefore('?')
                answers[route]?.let { return it() }
                return when {
                    route.startsWith("/recent/") -> json("""{"messages":$history}""")
                    route == "/ffz/set/global" -> json("""{"default_sets":[],"sets":{}}""")
                    route == "/bttv/emotes/global" -> json("[]")
                    route.startsWith("/7tv/users") -> json("""{"emote_set":{"emotes":[{"name":"peepoHappy","flags":0,"data":{"listed":true,"flags":0,"host":{"url":"//cdn.test/p","files":[{"name":"2x.webp","format":"WEBP","width":64,"height":64}]}}}]}}""")
                    route == "/helix/moderation/channels" -> json("""{"data":[],"pagination":{}}""")
                    route.startsWith("/helix") && request.method == "GET" -> json("""{"data":[]}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        start()
    }
    private val base = "http://localhost:${server.port}"
    val endpoints = Endpoints("ws://localhost:${server.port}/irc", "$base/auth", "$base/helix", "$base/bttv", "$base/ffz", "$base/7tv", "$base/recent")

    fun send(line: String) { sockets.last().send("$line\r\n") }
    fun chat(id: String, name: String, text: String, tags: String = "") =
        send("@id=$id;user-id=${name.hashCode() and 0xffff};display-name=$name;tmi-sent-ts=${System.currentTimeMillis()};$tags :${name.lowercase()}!x@x PRIVMSG #felixwrn :$text")
    fun close() = server.shutdown()

    private inner class Irc : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) { sockets += webSocket }
        override fun onMessage(webSocket: WebSocket, text: String) {
            if (text.startsWith("NICK")) webSocket.send(":tmi.twitch.tv 001 justinfan :Welcome\r\n")
            if (text.startsWith("JOIN")) webSocket.send("@emote-only=0;followers-only=-1;r9k=0;room-id=77;slow=0;subs-only=0 :tmi.twitch.tv ROOMSTATE ${text.substringAfter(' ')}\r\n")
        }
    }

    companion object {
        fun json(body: String, code: Int = 200) = MockResponse().setResponseCode(code).setBody(body)
        fun until(what: String, check: () -> Boolean) {
            val end = System.nanoTime() + 8_000_000_000L
            while (!check()) {
                if (System.nanoTime() > end) throw AssertionError("Zeit abgelaufen: $what")
                Thread.sleep(20)
            }
        }
    }
}
