package com.felixwrn.wrnchat.core

import org.json.JSONArray
import org.json.JSONObject

data class Emote(
    val name: String,
    val url: String,
    val provider: String,
    /** Breite geteilt durch Höhe */
    val aspect: Float = 1f,
    /** Wird über das vorherige Emote gelegt */
    val zeroWidth: Boolean = false,
)

/** Liest die Antworten von BetterTTV, FrankerFaceZ und 7TV (Logik nach Chatterino). */
object EmoteParsers {
    private val bttvZeroWidth = setOf(
        "SoSnowy", "IceCold", "SantaHat", "TopHat", "ReinDeer", "CandyCane", "cvMask", "cvHazmat",
    )

    fun twitch(id: String, name: String) =
        Emote(name, "https://static-cdn.jtvnw.net/emoticons/v2/$id/default/dark/3.0", "Twitch")

    fun bttvGlobal(json: String): List<Emote> = JSONArray(json).objects().map { bttv(it, true) }

    fun bttvChannel(json: String): List<Emote> {
        val root = JSONObject(json)
        return listOf("channelEmotes", "sharedEmotes")
            .flatMap { root.optJSONArray(it)?.objects().orEmpty() }.map { bttv(it, false) }
    }

    private fun bttv(o: JSONObject, global: Boolean) = o.getString("code").let { code ->
        Emote(
            code, "https://cdn.betterttv.net/emote/${o.getString("id")}/3x.webp", "BTTV",
            aspect(o.optDouble("width", 0.0), o.optDouble("height", 0.0)), global && code in bttvZeroWidth,
        )
    }

    fun ffzGlobal(json: String): List<Emote> {
        val root = JSONObject(json)
        val defaults = root.optJSONArray("default_sets") ?: return emptyList()
        val ids = (0 until defaults.length()).map { defaults.getInt(it) }.toSet()
        return ffzSets(root) { it.optInt("id") in ids }
    }

    fun ffzChannel(json: String): List<Emote> = ffzSets(JSONObject(json)) { true }

    private fun ffzSets(root: JSONObject, include: (JSONObject) -> Boolean): List<Emote> {
        val sets = root.optJSONObject("sets") ?: return emptyList()
        return sets.keys().asSequence().map { sets.getJSONObject(it) }.filter(include)
            .flatMap { it.optJSONArray("emoticons")?.objects().orEmpty() }
            .mapNotNull { o ->
                val urls = o.optJSONObject("animated") ?: o.optJSONObject("urls") ?: return@mapNotNull null
                val url = listOf("4", "2", "1").firstNotNullOfOrNull { key ->
                    urls.optString(key).takeIf { it.isNotEmpty() && it != "null" }
                } ?: return@mapNotNull null
                Emote(o.getString("name"), https(url), "FFZ", aspect(o.optDouble("width"), o.optDouble("height")))
            }.toList()
    }

    fun seventvSet(json: String): List<Emote> = seventv(JSONObject(json).optJSONArray("emotes"))

    fun seventvUser(json: String): List<Emote> =
        seventv(JSONObject(json).optJSONObject("emote_set")?.optJSONArray("emotes"))

    private fun seventv(emotes: JSONArray?): List<Emote> = emotes?.objects().orEmpty().mapNotNull { active ->
        val data = active.optJSONObject("data") ?: return@mapNotNull null
        val blockedOnTwitch = data.optLong("flags") and (1L shl 24) != 0L
        if (!data.optBoolean("listed") || blockedOnTwitch) return@mapNotNull null
        val host = data.optJSONObject("host") ?: return@mapNotNull null
        // Größen sind aufsteigend sortiert, 3x reicht fürs Handy
        val file = host.optJSONArray("files")?.objects().orEmpty()
            .filter { it.optString("format") == "WEBP" }.take(3).lastOrNull() ?: return@mapNotNull null
        Emote(
            active.getString("name"), https("${host.getString("url")}/${file.getString("name")}"), "7TV",
            aspect(file.optDouble("width"), file.optDouble("height")),
            zeroWidth = active.optInt("flags") and 1 != 0,
        )
    }

    private fun https(url: String) = "https://" + url.substringAfter("//")

    private fun aspect(width: Double, height: Double): Float =
        if (width > 0 && height > 0) (width / height).toFloat().coerceIn(0.3f, 5f) else 1f
}

fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
