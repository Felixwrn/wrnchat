package com.felixwrn.wrnchat

import androidx.test.core.app.ApplicationProvider
import com.felixwrn.wrnchat.FakeTwitch.Companion.json
import com.felixwrn.wrnchat.FakeTwitch.Companion.until
import com.felixwrn.wrnchat.core.Kind
import com.felixwrn.wrnchat.core.Part
import com.felixwrn.wrnchat.data.Account
import com.felixwrn.wrnchat.data.ChatRepository
import com.felixwrn.wrnchat.data.DeviceCode
import com.felixwrn.wrnchat.data.SettingsStore
import com.felixwrn.wrnchat.data.TwitchException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ChatRepositoryTest {
    private val twitch = FakeTwitch()
    private val store = SettingsStore(ApplicationProvider.getApplicationContext())
    private val account = Account("felixwrn", "77", "alt", "r1")
    private lateinit var chat: ChatRepository

    private fun start(loggedIn: Boolean = false) {
        if (loggedIn) store.update { it.copy(account = account, clientId = "cid") }
        chat = ChatRepository(store, twitch.endpoints, """{"moderator/1":["Moderator","abc"]}""")
        chat.start()
        until("Kanal verbunden") { chat.channels.value.firstOrNull()?.roomId?.value == "77" && chat.connected.value }
        until("Emotes") { chat.channels.value[0].emotes.value.isNotEmpty() }
    }
    private val channel get() = chat.channels.value[0]
    private fun texts() = channel.messages.value.filter { it.kind == Kind.CHAT }.map { it.text }

    @After fun close() { if (::chat.isInitialized) chat.close(); twitch.close() }

    @Test fun `nachricht mit emote kommt an und wird bei bann markiert`() {
        start()
        val live = AtomicInteger()
        chat.onLive = { _, _ -> live.incrementAndGet() }
        twitch.chat("a", "Anna", "hi peepoHappy", "badges=moderator/1")
        twitch.chat("a", "Anna", "hi peepoHappy")
        twitch.chat("b", "Ben", "hallo")
        until("Nachrichten") { texts().size == 2 }
        val first = channel.messages.value.first { it.id == "a" }
        assertEquals("peepoHappy", first.parts.filterIsInstance<Part.Emotes>().single().stack.single().name)
        assertEquals("Moderator", first.badges.single().title)
        assertEquals(2, live.get())
        twitch.send("@ban-duration=600;tmi-sent-ts=${System.currentTimeMillis() + 5} :tmi CLEARCHAT #felixwrn :anna")
        until("Timeout") { channel.messages.value.any { "10 min" in it.text } }
        assertEquals(listOf("a"), channel.messages.value.filter { it.deleted }.map { it.id })
    }

    @Test fun `nach abbruch werden verpasste nachrichten nachgeladen`() {
        start()
        twitch.chat("a", "Anna", "vorher")
        until("a") { texts() == listOf("vorher") }
        val now = System.currentTimeMillis()
        fun line(id: String, text: String, at: Long) = "\"@id=$id;user-id=1;display-name=Anna;tmi-sent-ts=$at :anna!x@x PRIVMSG #felixwrn :$text\""
        twitch.history = "[${line("a", "vorher", now)},${line("m", "verpasst", now + 1)}]"
        twitch.sockets.last().close(1001, null)
        until("neu verbunden") { twitch.sockets.size == 2 && chat.connected.value }
        until("nachgeladen") { texts() == listOf("vorher", "verpasst") }
    }

    @Test fun `senden, antworten und fehler`() = runBlocking {
        start(loggedIn = true)
        twitch.answers["/helix/chat/messages"] = { json("""{"data":[{"message_id":"x","is_sent":true}]}""") }
        assertNull(chat.send(channel, "hallo", "eltern"))
        val body = twitch.requests.last { it.first == "POST /helix/chat/messages" }.second
        assertTrue(body, listOf("\"message\":\"hallo\"", "\"broadcaster_id\":\"77\"", "\"reply_parent_message_id\":\"eltern\"").all { it in body })
        twitch.answers["/helix/chat/messages"] = { json("""{"data":[{"is_sent":false,"drop_reason":{"message":"Zu schnell"}}]}""") }
        assertEquals("Zu schnell", chat.send(channel, "hallo"))
        assertEquals("ben gibt es auf Twitch nicht", chat.send(channel, "/ban ben"))
        twitch.answers["/helix/users"] = { json("""{"data":[{"id":"9"}]}""") }
        twitch.answers["/helix/moderation/bans"] = { json("""{"data":[]}""") }
        assertNull(chat.send(channel, "/timeout ben 60 ruhe"))
        val ban = twitch.requests.last { "moderation/bans" in it.first }
        assertTrue(ban.first, "broadcaster_id=77&moderator_id=77" in ban.first)
        assertTrue(ban.second, "\"duration\":60" in ban.second && "\"user_id\":\"9\"" in ban.second)
    }

    @Test fun `abgelaufenes token wird genau einmal erneuert`() = runBlocking {
        start(loggedIn = true)
        val refreshed = AtomicInteger()
        twitch.answers["/auth/token"] = { refreshed.incrementAndGet(); json("""{"access_token":"neu","refresh_token":"r2"}""") }
        val all = (1..5).map { async { chat.auth.refresh("alt") } }.awaitAll()
        assertTrue(all.all { it?.token == "neu" && it.refreshToken == "r2" })
        assertEquals(1, refreshed.get())
        twitch.answers["/auth/token"] = { json("""{"message":"Invalid refresh token"}""", 400) }
        assertNull(chat.auth.refresh("neu"))
        assertNull(store.value.account)
    }

    @Test fun `login mit geraetecode`() = runBlocking {
        start()
        val polls = AtomicInteger()
        twitch.answers["/auth/device"] = { json("""{"device_code":"d","user_code":"ABCD","verification_uri":"https://www.twitch.tv/activate","interval":1,"expires_in":60}""") }
        twitch.answers["/auth/token"] = {
            if (polls.incrementAndGet() == 1) json("""{"status":400,"message":"authorization_pending"}""", 400)
            else json("""{"access_token":"t","refresh_token":"r"}""")
        }
        twitch.answers["/auth/validate"] = { json("""{"login":"felixwrn","user_id":"77"}""") }
        val code: DeviceCode = chat.auth.begin("cid")
        assertEquals("ABCD", code.userCode)
        chat.auth.finish("cid", code)
        assertEquals(Account("felixwrn", "77", "t", "r"), store.value.account)
        twitch.answers["/auth/device"] = { json("""{"message":"invalid client"}""", 400) }
        val error = runCatching { chat.auth.begin("falsch") }.exceptionOrNull()
        assertTrue(error is TwitchException && "invalid client" in error.message!!)
    }

    @Test fun `einstellungen ueberleben neustart`() {
        store.update { it.copy(channels = listOf("a", "b"), fontSize = 22, account = account, ignoredUsers = listOf("x")) }
        assertEquals(store.value, SettingsStore(ApplicationProvider.getApplicationContext()).value)
    }
}
