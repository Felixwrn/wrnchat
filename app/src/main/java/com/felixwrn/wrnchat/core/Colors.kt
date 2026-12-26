package com.felixwrn.wrnchat.core

object UserColors {
    // Reihenfolge wie bei Chatterino, damit Namen dort und hier gleich aussehen
    private val defaults = intArrayOf(
        0xFF0000, 0x0000FF, 0x00FF00, 0xB22222, 0xFF7F50, 0x9ACD32, 0xFF4500, 0x2E8B57,
        0xDAA520, 0xD2691E, 0x5F9EA0, 0x1E90FF, 0xFF69B4, 0x8A2BE2, 0x00FF7F,
    )

    /** Farbe als 0xRRGGBB, auf dunklem Grund lesbar gemacht. */
    fun resolve(tag: String, userId: String): Int {
        val own = tag.removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16)
        val seed = userId.toLongOrNull() ?: userId.sumOf { it.code.toLong() }
        return readable(own ?: defaults[(seed.mod(defaults.size.toLong())).toInt()])
    }

    /** Mischt so lange Weiß dazu, bis der Kontrast zum Hintergrund reicht. */
    fun readable(color: Int): Int {
        var c = color
        repeat(12) {
            if ((luminance(c) + 0.05) / (BACKGROUND + 0.05) >= 4.5) return c
            c = channels(c).map { it + (255 - it) / 8 + 1 }.map { it.coerceAtMost(255) }
                .let { (r, g, b) -> (r shl 16) or (g shl 8) or b }
        }
        return c
    }

    private const val BACKGROUND = 0.0065 // Helligkeit von #121316

    private fun channels(c: Int) = listOf(c shr 16 and 255, c shr 8 and 255, c and 255)

    fun luminance(c: Int): Double {
        val (r, g, b) = channels(c).map { v ->
            val s = v / 255.0
            if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }
}
