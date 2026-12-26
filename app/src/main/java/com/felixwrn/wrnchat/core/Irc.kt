package com.felixwrn.wrnchat.core

/** Eine Zeile aus dem Twitch-IRC. */
data class IrcMessage(
    val tags: Map<String, String>,
    val prefix: String,
    val command: String,
    val params: List<String>,
) {
    fun tag(name: String): String = tags[name].orEmpty()
    val nick: String get() = prefix.substringBefore('!')
    val channel: String get() = params.firstOrNull().orEmpty().removePrefix("#").lowercase()
    val text: String get() = params.getOrNull(1).orEmpty()

    companion object {
        fun parse(line: String): IrcMessage? {
            var rest = line.trimEnd('\r', '\n')
            val tags = HashMap<String, String>()
            if (rest.startsWith("@")) {
                val end = rest.indexOf(' ')
                if (end < 0) return null
                for (pair in rest.substring(1, end).split(';')) {
                    val eq = pair.indexOf('=')
                    if (eq < 0) tags[pair] = "" else tags[pair.substring(0, eq)] = unescape(pair.substring(eq + 1))
                }
                rest = rest.substring(end + 1)
            }
            var prefix = ""
            if (rest.startsWith(":")) {
                val end = rest.indexOf(' ')
                if (end < 0) return null
                prefix = rest.substring(1, end)
                rest = rest.substring(end + 1)
            }
            val colon = rest.indexOf(" :")
            val words = (if (colon < 0) rest else rest.substring(0, colon)).split(' ').filter { it.isNotEmpty() }
            if (words.isEmpty()) return null
            val params = words.drop(1) + if (colon >= 0) listOf(rest.substring(colon + 2)) else emptyList()
            return IrcMessage(tags, prefix, words[0], params)
        }

        private fun unescape(value: String): String {
            if ('\\' !in value) return value
            val out = StringBuilder(value.length)
            var i = 0
            while (i < value.length) {
                val c = value[i++]
                if (c != '\\') { out.append(c); continue }
                if (i >= value.length) break
                when (val next = value[i++]) {
                    's' -> out.append(' ')
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    ':' -> out.append(';')
                    else -> out.append(next)
                }
            }
            return out.toString()
        }
    }
}
