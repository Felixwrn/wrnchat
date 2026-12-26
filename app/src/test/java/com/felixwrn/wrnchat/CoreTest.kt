package com.felixwrn.wrnchat

import com.felixwrn.wrnchat.core.Badge
import com.felixwrn.wrnchat.core.Command
import com.felixwrn.wrnchat.core.Emote
import com.felixwrn.wrnchat.core.EmoteParsers
import com.felixwrn.wrnchat.core.IrcMessage
import com.felixwrn.wrnchat.core.Kind
import com.felixwrn.wrnchat.core.MessageParser
import com.felixwrn.wrnchat.core.ParseContext
import com.felixwrn.wrnchat.core.Part
import com.felixwrn.wrnchat.core.UserColors
import com.felixwrn.wrnchat.data.ReadAloud
import com.felixwrn.wrnchat.data.Settings
import com.felixwrn.wrnchat.ui.channelName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class CoreTest {
    private fun chat(text: String, tags: String = "", ctx: ParseContext = ParseContext()) =
        MessageParser.parse(IrcMessage.parse("@id=1;user-id=5;display-name=Anna;$tags :anna!anna@x PRIVMSG #felixwrn :$text")!!, ctx, 0)!!

    @Test fun `irc tags und text`() {
        val m = IrcMessage.parse("@a=x\\sy\\:z;b= :nick!u@h PRIVMSG #Chan :hi : du\r\n")!!
        assertEquals("x y;z", m.tag("a"))
        assertEquals(listOf("nick", "chan", "hi : du"), listOf(m.nick, m.channel, m.text))
        assertNull(IrcMessage.parse(""))
        assertNull(IrcMessage.parse("@kaputt"))
    }

    @Test fun `twitch emotes nach emoji zaehlen codepoints`() {
        // 😀 ist ein Codepoint, aber zwei Chars
        val parts = chat("😀 Kappa hi", "emotes=25:2-6").parts
        assertEquals(Part.Text("😀 "), parts[0])
        assertEquals("Kappa", (parts[1] as Part.Emotes).stack.single().name)
        assertEquals(Part.Text(" hi"), parts[2])
    }

    @Test fun `kaputte emote positionen stuerzen nicht ab`() {
        for (tag in listOf("25:0-99", "25:5-2", "25:x-y", "25:", "25:0-1,0-1")) chat("hallo", "emotes=$tag")
    }

    @Test fun `antwort ohne namen und emote verschoben`() {
        val m = chat("@Ben Kappa", "emotes=25:5-9;reply-parent-display-name=Ben;reply-parent-msg-body=hey;reply-parent-user-login=ben",
            ParseContext(ownLogin = "ben"))
        assertEquals("Ben: hey", m.replyTo)
        assertEquals("Kappa", (m.parts.single() as Part.Emotes).stack.single().name)
        assertTrue(m.highlighted)
    }

    @Test fun `drittanbieter emotes mentions und links`() {
        val ctx = ParseContext(mapOf("OMEGALUL" to Emote("OMEGALUL", "u", "FFZ"), "Hut" to Emote("Hut", "h", "7TV", zeroWidth = true)))
        val parts = chat("OMEGALUL Hut @Felix twitch.tv/felixwrn. ok.So datei.txt", ctx = ctx).parts
        assertEquals(listOf("OMEGALUL", "Hut"), (parts[0] as Part.Emotes).stack.map { it.name })
        assertTrue(parts.contains(Part.Mention("@Felix")))
        assertEquals("https://twitch.tv/felixwrn", parts.filterIsInstance<Part.Link>().single().url)
    }

    @Test fun `hervorhebung nur bei ganzen woertern und nicht bei mir selbst`() {
        val words = ParseContext(highlightWords = setOf("felix"))
        assertTrue(chat("hey Felix!", ctx = words).highlighted)
        assertFalse(chat("felixwrn", ctx = words).highlighted)
        assertFalse(chat("https://x.de/felix", ctx = words).highlighted)
        assertFalse(chat("felix", ctx = words.copy(ownLogin = "anna")).highlighted)
    }

    @Test fun `subs ja, shared chat subs nein`() {
        fun notice(tags: String) = MessageParser.parse(IrcMessage.parse("@login=ben;$tags :tmi USERNOTICE #felixwrn")!!, ParseContext(), 0)
        val sub = notice("msg-id=sub;system-msg=Ben\\ssubscribed")!!
        assertEquals(Kind.EVENT to "Ben subscribed", sub.kind to sub.header)
        assertNull(notice("msg-id=sharedchatnotice;source-msg-id=sub;system-msg=x"))
    }

    @Test fun `me und abzeichen`() {
        val m = chat("\u0001ACTION tanzt\u0001", "badges=moderator/1,x/2", ParseContext(badges = mapOf("moderator/1" to Badge("Mod", "u"))))
        assertTrue(m.action)
        assertEquals("tanzt", m.text)
        assertEquals("Mod", m.badges.single().title)
    }

    @Test fun `namensfarben sind lesbar`() {
        for (hex in listOf("#0000FF", "#000000", "#8A2BE2", "#FF0000", "", "#zzz")) {
            val l = UserColors.luminance(UserColors.resolve(hex, "123"))
            assertTrue("$hex $l", (l + 0.05) / 0.0565 >= 4.5)
        }
    }

    @Test fun `befehle`() {
        assertEquals(Command.Timeout("ben", 5400, "zu laut"), Command.parse("/timeout @Ben 1h30m zu laut"))
        assertEquals(Command.Timeout("ben", 600, ""), Command.parse("/timeout ben"))
        assertEquals(Command.Say("hallo /ban"), Command.parse(" hallo /ban "))
        assertTrue(Command.parse("/ban") is Command.Invalid)
        assertTrue(Command.parse("/timeout ben spam") is Command.Invalid)
        assertTrue(Command.parse("/quatsch") is Command.Invalid)
        assertEquals(10, (Command.parse("/followers 10m") as Command.Settings).changes["follower_mode_duration"])
        assertEquals(10, (Command.parse("/followers 10") as Command.Settings).changes["follower_mode_duration"])
    }

    @Test fun `kanalnamen aus eingaben`() {
        for (ok in listOf("Felixwrn", " #felixwrn ", "https://www.twitch.tv/Felixwrn/", "twitch.tv/felixwrn?sr=a")) assertEquals("felixwrn", channelName(ok))
        for (bad in listOf("", "x", "zwei worte", "https://", "a-b")) assertNull(bad, channelName(bad))
    }

    @Test fun `emote anbieter`() {
        val b = EmoteParsers.bttvChannel("""{"channelEmotes":[{"id":"a","code":"A"}],"sharedEmotes":[{"id":"b","code":"B"}]}""")
        assertEquals(listOf("A", "B"), b.map { it.name })
        val f = EmoteParsers.ffzGlobal("""{"default_sets":[3],"sets":{"3":{"id":3,"emoticons":[{"name":"Z","width":56,"height":28,"urls":{"1":"//cdn/1","4":null}}]},"4":{"id":4,"emoticons":[{"name":"N","urls":{"1":"//x"}}]}}}""")
        assertEquals(listOf("Z", "https://cdn/1", 2f), f.single().let { listOf(it.name, it.url, it.aspect) })
        fun entry(name: String, listed: Boolean, flags: Long) = """{"name":"$name","flags":1,"data":{"listed":$listed,"flags":$flags,"host":{"url":"//c/$name","files":[{"name":"1x.avif","format":"AVIF"},{"name":"1x.webp","format":"WEBP","width":32,"height":32},{"name":"2x.webp","format":"WEBP","width":64,"height":32}]}}}"""
        val s = EmoteParsers.seventvSet("""{"emotes":[${entry("ok", true, 0)},${entry("versteckt", false, 0)},${entry("verboten", true, 1L shl 24)}]}""").single()
        assertEquals(listOf("ok", "https://c/ok/2x.webp", true, 2f), listOf(s.name, s.url, s.zeroWidth, s.aspect))
        assertTrue(EmoteParsers.seventvUser("""{"emote_set":null}""").isEmpty())
    }

    @Test fun `vorlesen`() {
        assertEquals("Anna sagt: haalloo schau Link", Alerts.speechText(chat("haaaaaalloo schau https://x.de/abc"), true))
        assertNull(Alerts.speechText(chat("!drop"), true))
        assertNull(Alerts.speechText(chat("Kappa", "emotes=25:0-4"), true))
        val s = Settings(readAloud = ReadAloud.HIGHLIGHTS)
        assertFalse(Alerts.shouldRead(s, chat("hi")))
        assertTrue(Alerts.shouldRead(s, chat("felix", ctx = ParseContext(highlightWords = setOf("felix")))))
    }
}
