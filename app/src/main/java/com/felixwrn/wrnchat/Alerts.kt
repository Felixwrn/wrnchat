package com.felixwrn.wrnchat

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.felixwrn.wrnchat.core.ChatMessage
import com.felixwrn.wrnchat.core.Kind
import com.felixwrn.wrnchat.core.Part
import com.felixwrn.wrnchat.data.ReadAloud
import com.felixwrn.wrnchat.data.Settings
import com.felixwrn.wrnchat.data.SettingsStore
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow

/** Vibrieren und Vorlesen, damit man beim IRL-Stream nicht aufs Handy schauen muss. */
class Alerts(private val context: Context, private val store: SettingsStore) {
    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending = 0
    val problem = MutableStateFlow<String?>(null)

    fun onMessage(channel: String, message: ChatMessage) {
        val settings = store.value
        // Der erste Kanal ist der eigene; andere Kanäle sollen nicht dazwischenreden
        val own = channel == settings.channels.firstOrNull()
        if (message.highlighted && settings.vibrate) vibrate()
        if (own && shouldRead(settings, message)) speechText(message, settings.readNames)?.let { say(it) }
    }

    /** Nur auf dem Hauptthread, weil TextToSpeech dorthin zurückmeldet. */
    fun say(text: String) { main.post { speak(text) } }

    private fun speak(text: String) {
        val engine = tts
        if (engine == null) {
            tts = TextToSpeech(context) { status ->
                ready = status == TextToSpeech.SUCCESS
                if (ready) {
                    tts?.language = Locale.GERMAN
                    tts?.setOnUtteranceProgressListener(progress)
                    problem.value = null
                    speak(text)
                } else {
                    problem.value = "Auf diesem Handy ist keine Sprachausgabe eingerichtet"
                    tts = null
                }
            }
            return
        }
        // Bei vollem Chat lieber auslassen als minutenlang hinterherhängen
        if (!ready || pending >= 4) return
        if (engine.speak(text, TextToSpeech.QUEUE_ADD, null, "chat-${System.nanoTime()}") == TextToSpeech.SUCCESS) pending++
    }

    fun silence() { main.post {
        tts?.stop()
        pending = 0
    } }

    private val progress = object : UtteranceProgressListener() {
        override fun onStart(id: String?) = Unit
        override fun onDone(id: String?) = finished()
        @Deprecated("Deprecated in Java") override fun onError(id: String?) = finished()
        override fun onError(id: String?, errorCode: Int) = finished()
        private fun finished() { main.post { if (pending > 0) pending-- } }
    }

    private fun vibrate() {
        val vibrator = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java).defaultVibrator
        else @Suppress("DEPRECATION") (context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator)
        vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 80, 80, 80), -1))
    }

    companion object {
        fun shouldRead(settings: Settings, message: ChatMessage): Boolean = when {
            message.kind == Kind.SYSTEM -> false
            message.login.equals(settings.account?.login, ignoreCase = true) -> false
            settings.readAloud == ReadAloud.ALL -> true
            settings.readAloud == ReadAloud.HIGHLIGHTS -> message.highlighted || message.kind == Kind.EVENT
            else -> false
        }

        /** Vorlesbarer Text ohne Links, Emotes und Bot-Befehle; null = nichts vorzulesen. */
        fun speechText(message: ChatMessage, names: Boolean): String? {
            if (message.text.startsWith("!")) return null
            val body = message.parts.joinToString("") {
                when (it) {
                    is Part.Text -> it.text
                    is Part.Mention -> it.text.removePrefix("@")
                    is Part.Link -> "Link"
                    is Part.Emotes -> " "
                }
            }
                .replace(Regex("(.)\\1{3,}"), "$1$1") // "haaaaaaallo" kürzen
                .replace(Regex("\\s+"), " ").trim().take(200)
            if (message.kind == Kind.EVENT) return listOf(message.header, body).filter { it.isNotBlank() }.joinToString(". ")
            if (body.none { it.isLetterOrDigit() }) return null
            return if (names) "${message.name.substringBefore(" (")} sagt: $body" else body
        }
    }
}
