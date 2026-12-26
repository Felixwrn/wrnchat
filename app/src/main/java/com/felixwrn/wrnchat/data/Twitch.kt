package com.felixwrn.wrnchat.data

import com.felixwrn.wrnchat.core.Badge
import com.felixwrn.wrnchat.core.Emote
import com.felixwrn.wrnchat.core.EmoteParsers
import com.felixwrn.wrnchat.core.objects
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

class TwitchException(message: String) : Exception(message)

data class DeviceCode(val deviceCode: String, val userCode: String, val url: String, val interval: Int, val expiresIn: Int)

/** Anmeldung per Gerätecode: kein Passwort in der App, kein geheimer Schlüssel nötig. */
class TwitchAuth(private val http: Http, private val endpoints: Endpoints, private val store: SettingsStore) {
    private val refreshLock = Mutex()

    suspend fun begin(clientId: String): DeviceCode {
        val result = post("device", "client_id" to clientId, "scopes" to SCOPES)
        val json = result.json()
        if (!result.ok) throw TwitchException("Twitch lehnt die Client-ID ab: ${json.optString("message", "HTTP ${result.code}")}")
        return DeviceCode(json.getString("device_code"), json.getString("user_code"), json.getString("verification_uri"),
            json.optInt("interval", 5), json.optInt("expires_in", 1800))
    }

    /** Wartet, bis der Code auf twitch.tv bestätigt wurde. */
    suspend fun finish(clientId: String, code: DeviceCode) {
        val end = System.nanoTime() + code.expiresIn * 1_000_000_000L
        while (System.nanoTime() < end) {
            delay(code.interval * 1000L)
            val result = try {
                post("token", "client_id" to clientId, "scopes" to SCOPES, "device_code" to code.deviceCode,
                    "grant_type" to "urn:ietf:params:oauth:grant-type:device_code")
            } catch (_: IOException) { continue } // kurz kein Netz
            val json = result.json()
            if (result.ok) {
                val token = json.getString("access_token")
                val who = validate(token) ?: throw TwitchException("Twitch hat das Login nicht bestätigt")
                store.update { it.copy(account = Account(who.first, who.second, token, json.optString("refresh_token"))) }
                return
            }
            val message = json.optString("message")
            if (message != "authorization_pending" && message != "slow_down") throw TwitchException("Login fehlgeschlagen: $message")
        }
        throw TwitchException("Der Code ist abgelaufen")
    }

    /** Login und User-ID, oder null bei ungültigem Token. */
    private suspend fun validate(token: String): Pair<String, String>? {
        val result = http.send(Request.Builder().url("${endpoints.auth}/validate").header("Authorization", "OAuth $token").build())
        if (result.code == 401) return null
        if (!result.ok) throw IOException("HTTP ${result.code}")
        return result.json().let { it.getString("login") to it.getString("user_id") }
    }

    /** Twitch verlangt eine regelmäßige Prüfung des Tokens. */
    suspend fun check() {
        val account = store.value.account ?: return
        if (validate(account.token) == null) refresh(account.token)
    }

    /** Erneuert das Token. Refresh-Tokens gelten nur einmal, deshalb die Sperre. */
    suspend fun refresh(expired: String): Account? = refreshLock.withLock {
        val account = store.value.account ?: return null
        if (account.token != expired) return account // war schon jemand schneller
        val result = post("token", "client_id" to store.value.clientId, "grant_type" to "refresh_token",
            "refresh_token" to account.refreshToken)
        if (result.code in listOf(400, 401)) {
            store.update { it.copy(account = null) }
            return null
        }
        if (!result.ok) throw IOException("HTTP ${result.code}")
        val json = result.json()
        val next = account.copy(token = json.getString("access_token"),
            refreshToken = json.optString("refresh_token").ifEmpty { account.refreshToken })
        store.update { it.copy(account = next) }
        next
    }

    private suspend fun post(path: String, vararg fields: Pair<String, String>): HttpResult {
        val form = FormBody.Builder().apply { fields.forEach { add(it.first, it.second) } }.build()
        return http.send(Request.Builder().url("${endpoints.auth}/$path").post(form).build())
    }

    companion object {
        const val SCOPES = "user:write:chat user:read:emotes user:read:moderated_channels " +
            "moderator:manage:banned_users moderator:manage:chat_messages moderator:manage:chat_settings " +
            "moderator:manage:announcements moderator:manage:shoutouts"
    }
}

fun HttpResult.json(): JSONObject = runCatching { JSONObject(body) }.getOrDefault(JSONObject())

data class StreamInfo(val viewers: Int, val title: String)

class Helix(private val http: Http, private val endpoints: Endpoints, private val store: SettingsStore, private val auth: TwitchAuth) {
    private suspend fun call(method: String, path: String, query: List<Pair<String, String>>, body: JSONObject? = null): JSONObject {
        var account = store.value.account ?: throw TwitchException("Nicht angemeldet")
        repeat(2) { attempt ->
            val url = "${endpoints.helix}/$path".toHttpUrl().newBuilder()
                .apply { query.forEach { addQueryParameter(it.first, it.second) } }.build()
            val payload = body?.toString()?.toRequestBody("application/json".toMediaType())
                ?: if (method == "POST") ByteArray(0).toRequestBody() else null
            val result = http.send(Request.Builder().url(url).method(method, payload)
                .header("Authorization", "Bearer ${account.token}").header("Client-Id", store.value.clientId).build())
            if (result.ok) return result.json()
            val message = result.json().optString("message", "HTTP ${result.code}")
            // 401 heißt auch "Berechtigung fehlt", das behebt ein neues Token nicht
            if (result.code == 401 && attempt == 0 && !message.contains("scope", ignoreCase = true)) {
                account = auth.refresh(account.token) ?: throw TwitchException("Login abgelaufen, bitte neu anmelden")
            } else throw TwitchException(message)
        }
        throw TwitchException("Login abgelaufen, bitte neu anmelden")
    }

    private val me get() = store.value.account?.userId.orEmpty()
    private fun moderator(room: String) = listOf("broadcaster_id" to room, "moderator_id" to me)

    suspend fun say(room: String, text: String, replyTo: String?) {
        val body = JSONObject().put("broadcaster_id", room).put("sender_id", me).put("message", text)
        if (replyTo != null) body.put("reply_parent_message_id", replyTo)
        val sent = call("POST", "chat/messages", emptyList(), body).optJSONArray("data")?.optJSONObject(0)
        if (sent != null && !sent.optBoolean("is_sent", true)) {
            throw TwitchException(sent.optJSONObject("drop_reason")?.optString("message") ?: "Nachricht wurde nicht gesendet")
        }
    }

    suspend fun userId(login: String): String =
        call("GET", "users", listOf("login" to login)).optJSONArray("data")?.optJSONObject(0)?.getString("id")
            ?: throw TwitchException("$login gibt es auf Twitch nicht")

    /** Ohne [seconds] ist es ein dauerhafter Bann. */
    suspend fun ban(room: String, user: String, seconds: Int?, reason: String) {
        val data = JSONObject().put("user_id", user).put("reason", reason)
        if (seconds != null) data.put("duration", seconds)
        call("POST", "moderation/bans", moderator(room), JSONObject().put("data", data))
    }

    suspend fun unban(room: String, user: String) { call("DELETE", "moderation/bans", moderator(room) + ("user_id" to user)) }

    /** Ohne [message] wird der ganze Chat geleert. */
    suspend fun delete(room: String, message: String?) {
        call("DELETE", "moderation/chat", moderator(room) + listOfNotNull(message?.let { "message_id" to it }))
    }

    suspend fun settings(room: String, changes: Map<String, Any>) {
        call("PATCH", "chat/settings", moderator(room), JSONObject(changes))
    }

    suspend fun announce(room: String, text: String) {
        call("POST", "chat/announcements", moderator(room), JSONObject().put("message", text))
    }

    suspend fun shoutout(room: String, user: String) {
        call("POST", "chat/shoutouts", listOf("from_broadcaster_id" to room, "to_broadcaster_id" to user, "moderator_id" to me))
    }

    suspend fun stream(login: String): StreamInfo? =
        call("GET", "streams", listOf("user_login" to login)).optJSONArray("data")?.optJSONObject(0)
            ?.let { StreamInfo(it.optInt("viewer_count"), it.optString("title")) }

    suspend fun moderatedRooms(): Set<String> =
        pages("moderation/channels", listOf("user_id" to me, "first" to "100")).map { it.getString("broadcaster_id") }.toSet() + me

    suspend fun emotes(): List<Emote> = pages("chat/emotes/user", listOf("user_id" to me))
        .map { EmoteParsers.twitch(it.getString("id"), it.getString("name")) }

    /** Schlüssel wie im IRC: "subscriber/12" */
    suspend fun badges(room: String?): Map<String, Badge> {
        val json = if (room == null) call("GET", "chat/badges/global", emptyList())
        else call("GET", "chat/badges", listOf("broadcaster_id" to room))
        return json.optJSONArray("data")?.objects().orEmpty().flatMap { set ->
            set.getJSONArray("versions").objects().map {
                "${set.getString("set_id")}/${it.getString("id")}" to Badge(it.optString("title"), it.getString("image_url_4x"))
            }
        }.toMap()
    }

    private suspend fun pages(path: String, query: List<Pair<String, String>>): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        var cursor = ""
        repeat(50) {
            val json = call("GET", path, if (cursor.isEmpty()) query else query + ("after" to cursor))
            out += json.optJSONArray("data")?.objects().orEmpty()
            cursor = json.optJSONObject("pagination")?.optString("cursor").orEmpty()
            if (cursor.isEmpty()) return out
        }
        return out
    }
}
