package com.felixwrn.wrnchat.core

sealed interface Part {
    data class Text(val text: String) : Part
    data class Link(val text: String, val url: String) : Part
    data class Mention(val text: String) : Part
    /** Mehrere Emotes übereinander (7TV/BTTV „zero width“) */
    data class Emotes(val stack: List<Emote>) : Part
}

data class Badge(val title: String, val url: String)

enum class Kind { CHAT, SYSTEM, EVENT }

data class ChatMessage(
    val id: String,
    val time: Long,
    val kind: Kind,
    val userId: String = "",
    val login: String = "",
    val name: String = "",
    val color: Int = 0xFFFFFF,
    val badges: List<Badge> = emptyList(),
    val parts: List<Part> = emptyList(),
    val text: String = "",
    /** Überschrift bei Subs, Raids und Ankündigungen */
    val header: String = "",
    val replyTo: String = "",
    val action: Boolean = false,
    val highlighted: Boolean = false,
    val deleted: Boolean = false,
    /** Original, um die Nachricht neu aufzubauen, sobald Emotes geladen sind */
    val source: IrcMessage? = null,
)

data class ParseContext(
    val emotes: Map<String, Emote> = emptyMap(),
    val badges: Map<String, Badge> = emptyMap(),
    /** Eigener Name und weitere Wörter, kleingeschrieben */
    val highlightWords: Set<String> = emptySet(),
    val ownLogin: String = "",
)

object MessageParser {
    private val urlRegex = Regex("""(https?://)?([a-z0-9-]+\.)+[a-z]{2,}(:\d+)?(/\S*)?""", RegexOption.IGNORE_CASE)
    private val bareDomains = setOf(
        "com", "de", "tv", "net", "org", "gg", "io", "me", "be", "eu", "at", "ch", "app", "dev", "link", "live", "to", "shop",
    )

    /** PRIVMSG oder USERNOTICE; null, wenn nichts anzuzeigen ist. */
    fun parse(msg: IrcMessage, ctx: ParseContext, now: Long = System.currentTimeMillis()): ChatMessage? = when (msg.command) {
        "PRIVMSG" -> chat(msg, ctx, now, Kind.CHAT, header = if (msg.tag("first-msg") == "1") "Erste Nachricht" else "")
        "USERNOTICE" -> userNotice(msg, ctx, now)
        "NOTICE" -> system(msg.text, time(msg, now), msg.tag("id"))
        else -> null
    }

    fun system(text: String, time: Long, id: String = "") =
        ChatMessage(id.ifEmpty { "sys-$time-${text.hashCode()}" }, time, Kind.SYSTEM, text = text, parts = listOf(Part.Text(text)))

    private fun userNotice(msg: IrcMessage, ctx: ParseContext, now: Long): ChatMessage? {
        var type = msg.tag("msg-id")
        var mirrored = type == "sharedchatnotice"
        if (mirrored) type = msg.tag("source-msg-id")
        else if (msg.tag("source-room-id").isNotEmpty()) mirrored = msg.tag("source-room-id") != msg.tag("room-id")
        // Subs aus fremden Kanälen im Shared Chat würden nur verwirren
        if (mirrored && type != "announcement") return null
        val header = if (type == "announcement") "Ankündigung" else msg.tag("system-msg").trim()
        if (header.isEmpty() && msg.text.isEmpty()) return null
        return chat(msg, ctx, now, Kind.EVENT, header)
    }

    private fun chat(msg: IrcMessage, ctx: ParseContext, now: Long, kind: Kind, header: String): ChatMessage {
        val login = msg.tag("login").ifEmpty { msg.nick }
        val name = displayName(msg.tag("display-name"), login)
        var body = msg.text
        val action = body.startsWith("\u0001ACTION ") && body.endsWith("\u0001")
        if (action) body = body.substring(8, body.length - 1)

        // Führendes "@Name " bei Antworten weglassen, steht schon in der Antwortzeile
        var offset = 0
        val replyName = msg.tag("reply-parent-display-name")
        val prefix = "@$replyName "
        if (replyName.isNotEmpty() && body.length > prefix.length && body.startsWith(prefix)) {
            offset = body.codePointCount(0, prefix.length)
            body = body.substring(prefix.length)
        }
        val replyTo = if (replyName.isEmpty()) "" else "$replyName: ${msg.tag("reply-parent-msg-body")}"

        val fromMe = ctx.ownLogin.isNotEmpty() && login.equals(ctx.ownLogin, ignoreCase = true)
        val repliesToMe = ctx.ownLogin.isNotEmpty() &&
            msg.tag("reply-parent-user-login").equals(ctx.ownLogin, ignoreCase = true)
        val parts = parts(body, msg.tag("emotes"), offset, ctx)
        // Ein Link auf den eigenen Kanal ist keine Erwähnung
        val spoken = parts.joinToString("") { if (it is Part.Text) it.text else if (it is Part.Mention) it.text else " " }
        return ChatMessage(
            id = msg.tag("id").ifEmpty { "$login-$now-${body.hashCode()}" },
            time = time(msg, now),
            kind = kind,
            userId = msg.tag("user-id"),
            login = login,
            name = name,
            color = UserColors.resolve(msg.tag("color"), msg.tag("user-id").ifEmpty { login }),
            // Im Shared Chat stehen die richtigen Abzeichen in source-badges
            badges = msg.tag("badges").split(',').mapNotNull { ctx.badges[it] },
            parts = parts,
            text = body,
            header = header,
            replyTo = replyTo,
            action = action,
            highlighted = !fromMe && (repliesToMe || containsWord(spoken, ctx.highlightWords)),
            source = msg,
        )
    }

    private fun displayName(display: String, login: String) = when {
        display.isEmpty() -> login
        display.equals(login, ignoreCase = true) -> display
        else -> "$display ($login)" // z. B. koreanische Anzeigenamen
    }

    private fun time(msg: IrcMessage, now: Long) =
        msg.tag("tmi-sent-ts").toLongOrNull() ?: msg.tag("rm-received-ts").toLongOrNull() ?: now

    fun containsWord(text: String, words: Set<String>): Boolean {
        if (words.isEmpty()) return false
        val lower = text.lowercase()
        return words.any { word ->
            var at = lower.indexOf(word)
            while (at >= 0) {
                val before = lower.getOrNull(at - 1)
                val after = lower.getOrNull(at + word.length)
                if (!isWordChar(before) && !isWordChar(after)) return@any true
                at = lower.indexOf(word, at + 1)
            }
            false
        }
    }

    private fun isWordChar(c: Char?) = c != null && (c.isLetterOrDigit() || c == '_')

    /** Zerlegt den Text. Twitch zählt Emote-Positionen in Codepoints, nicht in Chars. */
    private fun parts(body: String, emoteTag: String, offset: Int, ctx: ParseContext): List<Part> {
        data class Range(val from: Int, val to: Int, val id: String)

        val count = body.codePointCount(0, body.length)
        val ranges = emoteTag.split('/').filter { ':' in it }.flatMap { entry ->
            val id = entry.substringBefore(':')
            entry.substringAfter(':').split(',').mapNotNull { r ->
                val from = r.substringBefore('-').toIntOrNull() ?: return@mapNotNull null
                val to = r.substringAfter('-').toIntOrNull() ?: return@mapNotNull null
                Range(from - offset, to - offset, id)
            }
        }.filter { it.from in 0..it.to && it.to < count }.sortedBy { it.from }

        val out = ArrayList<Part>()
        fun text(s: String) {
            val last = out.lastOrNull()
            if (last is Part.Text) out[out.size - 1] = Part.Text(last.text + s) else if (s.isNotEmpty()) out += Part.Text(s)
        }
        fun emote(e: Emote) {
            // Zero-width-Emotes auf das vorherige Emote legen (nur Leerzeichen dazwischen)
            if (e.zeroWidth) {
                val last = out.lastOrNull()
                val at = if (last is Part.Text && last.text.isBlank()) out.size - 2 else out.size - 1
                val target = out.getOrNull(at)
                if (target is Part.Emotes) {
                    out[at] = Part.Emotes(target.stack + e)
                    while (out.size > at + 1) out.removeAt(out.size - 1)
                    return
                }
            }
            out += Part.Emotes(listOf(e))
        }
        fun words(s: String) {
            var i = 0
            while (i < s.length) {
                val space = s[i] == ' '
                var end = i
                while (end < s.length && (s[end] == ' ') == space) end++
                val word = s.substring(i, end)
                val known = ctx.emotes[word]
                when {
                    space -> text(word)
                    known != null -> emote(known)
                    word.length > 1 && word[0] == '@' -> out += Part.Mention(word)
                    else -> link(word)?.let { out += it } ?: text(word)
                }
                i = end
            }
        }

        var char = 0
        var point = 0
        for (r in ranges) {
            if (r.from < point) continue
            val start = body.offsetByCodePoints(char, r.from - point)
            val end = body.offsetByCodePoints(start, r.to - r.from + 1)
            words(body.substring(char, start))
            emote(EmoteParsers.twitch(r.id, body.substring(start, end)))
            char = end
            point = r.to + 1
        }
        words(body.substring(char))
        return out
    }

    private fun link(word: String): Part.Link? {
        if ('.' !in word) return null
        val clean = word.trimEnd('.', ',', '!', '?', ')', ';')
        val match = urlRegex.matchEntire(clean) ?: return null
        val hasScheme = match.groupValues[1].isNotEmpty()
        val tld = clean.substringAfter("://").substringBefore('/').substringBefore(':').substringAfterLast('.').lowercase()
        if (!hasScheme && tld !in bareDomains) return null
        return Part.Link(word, if (hasScheme) clean else "https://$clean")
    }

    /** Dauer wie "10m", "1h30m" oder "600" in Sekunden. */
    fun duration(text: String): Int? {
        text.toIntOrNull()?.let { return it.takeIf { s -> s > 0 } }
        val units = mapOf('s' to 1, 'm' to 60, 'h' to 3600, 'd' to 86400, 'w' to 604800)
        if (!Regex("""(\d{1,6}[smhdw])+""").matches(text)) return null
        return Regex("""(\d+)([smhdw])""").findAll(text)
            .sumOf { it.groupValues[1].toLong() * units.getValue(it.groupValues[2][0]) }
            .takeIf { it in 1..1209600 }?.toInt()
    }

    fun formatDuration(seconds: Int): String = when {
        seconds < 60 -> "$seconds s"
        seconds < 3600 -> "${seconds / 60} min"
        seconds < 86400 -> "${seconds / 3600} h"
        else -> "${seconds / 86400} Tage"
    }
}
