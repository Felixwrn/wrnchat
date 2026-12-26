package com.felixwrn.wrnchat.data

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Adressen aller Dienste, in Tests durch einen lokalen Server ersetzt. */
data class Endpoints(
    val irc: String = "wss://irc-ws.chat.twitch.tv:443",
    val auth: String = "https://id.twitch.tv/oauth2",
    val helix: String = "https://api.twitch.tv/helix",
    val bttv: String = "https://api.betterttv.net/3/cached",
    val ffz: String = "https://api.frankerfacez.com/v1",
    val seventv: String = "https://7tv.io/v3",
    val recent: String = "https://recent-messages.robotty.de/api/v2/recent-messages",
)

class HttpResult(val code: Int, val body: String) {
    val ok get() = code in 200..299
}

class Http(
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build(),
) {
    suspend fun send(request: Request): HttpResult = suspendCancellableCoroutine { cont ->
        val call = client.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (cont.isActive) cont.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) {
                val result = runCatching { response.use { HttpResult(it.code, it.body?.string().orEmpty()) } }
                if (!cont.isActive) return
                result.fold({ cont.resume(it) }, { cont.resumeWithException(it) })
            }
        })
    }

    suspend fun get(url: String): String {
        val result = send(Request.Builder().url(url).build())
        if (!result.ok) throw IOException("HTTP ${result.code}")
        return result.body
    }
}
