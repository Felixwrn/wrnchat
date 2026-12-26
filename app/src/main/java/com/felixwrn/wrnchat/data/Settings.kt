package com.felixwrn.wrnchat.data

import android.content.Context
import com.felixwrn.wrnchat.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class Account(val login: String, val userId: String, val token: String, val refreshToken: String)

enum class ReadAloud(val label: String) { OFF("Aus"), HIGHLIGHTS("Nur Erwähnungen"), ALL("Alle Nachrichten") }

data class Settings(
    val channels: List<String> = listOf("felixwrn"),
    val clientId: String = BuildConfig.TWITCH_CLIENT_ID,
    val account: Account? = null,
    val fontSize: Int = 17,
    val timestamps: Boolean = true,
    val animate: Boolean = true,
    val keepScreenOn: Boolean = true,
    val background: Boolean = true,
    val vibrate: Boolean = true,
    val readAloud: ReadAloud = ReadAloud.OFF,
    val readNames: Boolean = true,
    val highlightWords: List<String> = listOf("felixwrn"),
    val ignoredUsers: List<String> = emptyList(),
)

class SettingsStore(context: Context) {
    // Liegt im privaten App-Speicher und ist vom Backup ausgenommen (enthält das Login-Token)
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(load())
    val flow: StateFlow<Settings> = state.asStateFlow()
    val value: Settings get() = state.value

    @Synchronized
    fun update(change: (Settings) -> Settings) {
        val next = change(state.value)
        state.value = next
        prefs.edit().putString("json", toJson(next).toString()).apply()
    }

    private fun load(): Settings {
        val json = prefs.getString("json", null) ?: return Settings()
        return runCatching { fromJson(JSONObject(json)) }.getOrDefault(Settings())
    }

    private fun toJson(s: Settings) = JSONObject().apply {
        put("channels", JSONArray(s.channels))
        put("clientId", s.clientId)
        s.account?.let {
            put("account", JSONObject().put("login", it.login).put("userId", it.userId)
                .put("token", it.token).put("refreshToken", it.refreshToken))
        }
        put("fontSize", s.fontSize)
        put("timestamps", s.timestamps)
        put("animate", s.animate)
        put("keepScreenOn", s.keepScreenOn)
        put("background", s.background)
        put("vibrate", s.vibrate)
        put("readAloud", s.readAloud.name)
        put("readNames", s.readNames)
        put("highlightWords", JSONArray(s.highlightWords))
        put("ignoredUsers", JSONArray(s.ignoredUsers))
    }

    private fun fromJson(o: JSONObject): Settings {
        val d = Settings()
        fun list(key: String, default: List<String>) =
            o.optJSONArray(key)?.let { a -> (0 until a.length()).map(a::getString) } ?: default
        return Settings(
            channels = list("channels", d.channels),
            clientId = o.optString("clientId").ifEmpty { d.clientId },
            account = o.optJSONObject("account")?.let {
                Account(it.getString("login"), it.getString("userId"), it.getString("token"), it.getString("refreshToken"))
            },
            fontSize = o.optInt("fontSize", d.fontSize),
            timestamps = o.optBoolean("timestamps", d.timestamps),
            animate = o.optBoolean("animate", d.animate),
            keepScreenOn = o.optBoolean("keepScreenOn", d.keepScreenOn),
            background = o.optBoolean("background", d.background),
            vibrate = o.optBoolean("vibrate", d.vibrate),
            readAloud = ReadAloud.entries.find { it.name == o.optString("readAloud") } ?: d.readAloud,
            readNames = o.optBoolean("readNames", d.readNames),
            highlightWords = list("highlightWords", d.highlightWords),
            ignoredUsers = list("ignoredUsers", d.ignoredUsers),
        )
    }
}
