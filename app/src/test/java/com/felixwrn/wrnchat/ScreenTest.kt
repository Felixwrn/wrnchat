package com.felixwrn.wrnchat

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.ColorDrawable
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import coil.Coil
import coil.ImageLoader
import com.felixwrn.wrnchat.FakeTwitch.Companion.json
import com.felixwrn.wrnchat.data.Account
import com.felixwrn.wrnchat.data.ChatRepository
import com.felixwrn.wrnchat.data.SettingsStore
import com.felixwrn.wrnchat.ui.MainScreen
import com.felixwrn.wrnchat.ui.WrnTheme
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w411dp-h800dp-420dpi")
class ScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val twitch = FakeTwitch()
    private val store = SettingsStore(ApplicationProvider.getApplicationContext())
    private lateinit var chat: ChatRepository
    private val pip = mutableStateOf(false)

    private fun open(loggedIn: Boolean) {
        // Farbflächen statt echter Emote-Bilder
        Coil.setImageLoader(ImageLoader.Builder(ApplicationProvider.getApplicationContext())
            .placeholder(ColorDrawable(0xFF3F7F5F.toInt())).error(ColorDrawable(0xFF3F7F5F.toInt())).build())
        if (loggedIn) store.update { it.copy(account = Account("felixwrn", "77", "t", "r"), clientId = "c") }
        chat = ChatRepository(store, twitch.endpoints, """{"moderator/1":["Moderator","abc"]}""")
        chat.start()
        val alerts = Alerts(ApplicationProvider.getApplicationContext(), store)
        rule.setContent { WrnTheme { MainScreen(chat, store, alerts, pip.value) {} } }
        rule.waitUntil(8000) { chat.channels.value.firstOrNull()?.emotes?.value?.isNotEmpty() == true }
    }

    private fun waitFor(text: String) = rule.waitUntil(8000) {
        chat.channels.value[0].messages.value.any { text in it.text || text in it.header }
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        val view = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(bitmap)) }
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @After fun close() { chat.close(); twitch.close() }

    @Test fun `chat lesen, antworten und moderieren`() {
        twitch.answers["/helix/chat/messages"] = { json("""{"data":[{"is_sent":true}]}""") }
        twitch.answers["/helix/streams"] = { json("""{"data":[{"viewer_count":128,"title":"IRL"}]}""") }
        open(loggedIn = true)
        twitch.chat("1", "Anna", "Hey, wo bist du gerade unterwegs? peepoHappy", "color=#0000FF;badges=moderator/1")
        twitch.chat("2", "Ben_der_Lange", "Das ist eine lange Nachricht, die über mehrere Zeilen geht, damit man sieht, wie der Umbruch aussieht peepoHappy peepoHappy")
        twitch.chat("3", "Cem", "schau mal https://www.twitch.tv/felixwrn")
        twitch.send("@id=4;login=dana;display-name=Dana;user-id=4;msg-id=resub;system-msg=Dana\\ssubscribed\\sfor\\s7\\smonths! :tmi USERNOTICE #felixwrn :weiter so!")
        twitch.chat("5", "Emil", "@felixwrn pass auf die Straße auf!")
        twitch.chat("6", "Troll", "böse Nachricht")
        waitFor("böse")
        twitch.send("@ban-duration=600;tmi-sent-ts=${System.currentTimeMillis() + 5} :tmi CLEARCHAT #felixwrn :troll")
        twitch.chat("7", "Fatma", "\u0001ACTION winkt\u0001")
        waitFor("winkt")
        rule.waitUntil(8000) { chat.channels.value[0].stream.value != null }
        rule.onNodeWithText("128 Zuschauer").assertIsDisplayed()
        shot("chat")

        rule.onNodeWithText("böse Nachricht", substring = true).assertExists()
        rule.onNodeWithText("Anna", substring = true).performClick()
        rule.waitUntil(8000) { chat.moderated.value.isNotEmpty() }
        rule.onNodeWithText("Timeout 10 min").assertExists()
        rule.onNodeWithText("Antworten").performClick()
        rule.onNodeWithText("Nachricht an felixwrn").performTextInput("danke dir")
        rule.waitForIdle()
        shot("antwort")
        rule.onNodeWithContentDescription("Senden").performClick()
        rule.waitUntil(8000) { twitch.requests.any { it.first == "POST /helix/chat/messages" } }
        val body = twitch.requests.last { it.first == "POST /helix/chat/messages" }.second
        assertTrue(body, "danke dir" in body && "\"reply_parent_message_id\":\"1\"" in body)

        pip.value = true
        shot("fenster")
    }

    @Test fun `ohne konto, zweiter kanal, einstellungen`() {
        open(loggedIn = false)
        rule.onNodeWithText("Du liest nur mit.").assertIsDisplayed()
        // Der Dialog selbst kommt unter Robolectric nie zur Ruhe, siehe CoreTest für channelName
        store.update { it.copy(channels = it.channels + "zweiter") }
        rule.waitUntil(8000) { chat.channels.value.size == 2 }
        rule.onNodeWithText("zweiter").performClick()
        rule.waitForIdle()
        twitch.chat("1", "Anna", "hallo felixwrn")
        rule.waitUntil(8000) { chat.channels.value[0].mentions.value == 1 }
        rule.onNodeWithText("felixwrn").performClick()
        rule.waitForIdle()
        assertEquals(0, chat.channels.value[0].mentions.value)
        rule.onNodeWithText("Anmelden zum Schreiben").performClick()
        rule.onNodeWithText("Mit Twitch anmelden").assertExists()
        shot("einstellungen")
    }
}
