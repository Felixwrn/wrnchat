package com.felixwrn.wrnchat.core

/** Befehle, die Twitch nur noch über die Helix-API annimmt. */
sealed interface Command {
    data class Say(val text: String) : Command
    data class Timeout(val user: String, val seconds: Int, val reason: String) : Command
    data class Ban(val user: String, val reason: String) : Command
    data class Unban(val user: String) : Command
    data class Announce(val text: String) : Command
    data class Shoutout(val user: String) : Command
    data class Settings(val changes: Map<String, Any>) : Command
    data object Clear : Command
    data class Invalid(val message: String) : Command

    companion object {
        fun parse(input: String): Command {
            val text = input.trim()
            if (!text.startsWith("/")) return Say(text)
            val words = text.split(Regex("\\s+"))
            val user = words.getOrNull(1).orEmpty().removePrefix("@").lowercase()
            val rest = text.substringAfter(' ', "").trim()
            fun needUser(usage: String, build: () -> Command) = if (user.isEmpty()) Invalid("So geht's: $usage") else build()
            return when (words[0].lowercase()) {
                "/me" -> Say(text)
                "/timeout" -> needUser("/timeout Name 10m Grund") {
                    val seconds = words.getOrNull(2)?.let(MessageParser::duration)
                    if (words.size > 2 && seconds == null) Invalid("Dauer nicht verstanden: ${words[2]}")
                    else Timeout(user, seconds ?: 600, words.drop(3).joinToString(" "))
                }
                "/ban" -> needUser("/ban Name Grund") { Ban(user, words.drop(2).joinToString(" ")) }
                "/unban", "/untimeout" -> needUser("${words[0]} Name") { Unban(user) }
                "/clear" -> Clear
                "/announce" -> if (rest.isEmpty()) Invalid("So geht's: /announce Text") else Announce(rest)
                "/shoutout" -> needUser("/shoutout Name") { Shoutout(user) }
                "/slow" -> Settings(mapOf("slow_mode" to true,
                    "slow_mode_wait_time" to (words.getOrNull(1)?.let(MessageParser::duration) ?: 30).coerceIn(3, 120)))
                "/slowoff" -> Settings(mapOf("slow_mode" to false))
                "/followers" -> Settings(mapOf("follower_mode" to true, "follower_mode_duration" to
                    // Zahl ohne Einheit bedeutet hier Minuten
                    (words.getOrNull(1)?.let { it.toIntOrNull() ?: MessageParser.duration(it)?.div(60) } ?: 0).coerceIn(0, 129600)))
                "/followersoff" -> Settings(mapOf("follower_mode" to false))
                "/subscribers" -> Settings(mapOf("subscriber_mode" to true))
                "/subscribersoff" -> Settings(mapOf("subscriber_mode" to false))
                "/emoteonly" -> Settings(mapOf("emote_mode" to true))
                "/emoteonlyoff" -> Settings(mapOf("emote_mode" to false))
                else -> Invalid("Unbekannter Befehl: ${words[0]}")
            }
        }
    }
}
