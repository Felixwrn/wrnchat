package com.felixwrn.wrnchat.data

import com.felixwrn.wrnchat.core.Badge
import com.felixwrn.wrnchat.core.ChatMessage
import com.felixwrn.wrnchat.core.Command
import com.felixwrn.wrnchat.core.Emote
import com.felixwrn.wrnchat.core.EmoteParsers
import com.felixwrn.wrnchat.core.IrcMessage
import com.felixwrn.wrnchat.core.Kind
import com.felixwrn.wrnchat.core.MessageParser
import com.felixwrn.wrnchat.core.ParseContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONObject

class ChannelState(val name: String) {
    val messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val roomId = MutableStateFlow("")
    val stream = MutableStateFlow<StreamInfo?>(null)
    /** Eigene Emotes des Kanals (BTTV, FFZ, 7TV) */
    val emotes = MutableStateFlow<Map<String, Emote>>(emptyMap())
    val mentions = MutableStateFlow(0)

    internal val buffer = ArrayDeque<ChatMessage>()
    internal var badges: Map<String, Badge> = emptyMap()
    internal var dirty = false
    internal var loading: Job? = null
}

/** Hält alle Kanäle. Der ganze Zustand wird auf genau einem Thread verändert. */
class ChatRepository(
    private val store: SettingsStore,
    private val endpoints: Endpoints = Endpoints(),
    bundledBadges: String,
    http: Http = Http(),
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val web = http
    val auth = TwitchAuth(http, endpoints, store)
    private val helix = Helix(http, endpoints, store, auth)

    val channels = MutableStateFlow<List<ChannelState>>(emptyList())
    val connected = MutableStateFlow(false)
    val moderated = MutableStateFlow<Set<String>>(emptySet())
    val globalEmotes = MutableStateFlow<Map<String, Emote>>(emptyMap())
    val twitchEmotes = MutableStateFlow<Map<String, Emote>>(emptyMap())
    /** Neue Live-Nachricht (für Vorlesen und Vibration), kommt auf dem Chat-Thread an */
    @Volatile var onLive: ((ChannelState, ChatMessage) -> Unit)? = null
    /** Kanal, der gerade angezeigt wird: dort zählen keine ungelesenen Erwähnungen */
    @Volatile var visibleChannel: String? = null

    private var globalBadges: Map<String, Badge> = JSONObject(bundledBadges).let { o ->
        o.keys().asSequence().associateWith { key ->
            val (title, id) = o.getJSONArray(key).let { it.getString(0) to it.getString(1) }
            Badge(title, "https://static-cdn.jtvnw.net/badges/v1/$id/3")
        }
    }
    private var globalsLoaded = false
    private var running = false
    private val irc = IrcConnection(scope, http.client, endpoints.irc,
        { channels.value.map { it.name } }, ::handle, ::connectionChanged)

    init {
        scope.launch {
            store.flow.map { it.channels }.distinctUntilChanged().collect(::syncChannels)
        }
        scope.launch {
            store.flow.map { listOf(it.highlightWords, it.ignoredUsers) }.distinctUntilChanged().collect { rebuildAll() }
        }
        scope.launch {
            store.flow.map { it.account?.userId }.distinctUntilChanged().collect { accountChanged(it != null) }
        }
        // Gebündelt ausgeben, damit ein voller Chat die Oberfläche nicht bremst
        scope.launch {
            while (true) {
                delay(100)
                channels.value.forEach { if (it.dirty) { it.dirty = false; it.messages.value = it.buffer.toList() } }
            }
        }
        scope.launch {
            while (true) {
                if (running && store.value.account != null) {
                    attempt { auth.check() }
                    channels.value.forEach { c -> attempt { c.stream.value = helix.stream(c.name) } }
                }
                delay(60_000)
            }
        }
    }

    fun start() { scope.launch { if (!running) { running = true; irc.start() } } }
    fun stop() { scope.launch { if (running) { running = false; irc.stop() } } }
    fun networkAvailable() { scope.launch { if (running) irc.retryNow() } }
    fun close() { scope.launch { irc.stop() }.invokeOnCompletion { scope.coroutineContext[Job]?.cancel() } }

    private fun syncChannels(names: List<String>) {
        val old = channels.value.associateBy { it.name }
        channels.value = names.map { old[it] ?: ChannelState(it) }
        old.values.filter { it.name !in names }.forEach { it.loading?.cancel(); irc.part(it.name) }
        names.filter { it !in old }.forEach(irc::join)
    }

    private fun connectionChanged(online: Boolean) {
        val before = connected.value
        connected.value = online
        if (before && !online && running) {
            channels.value.forEach { add(it, MessageParser.system("Verbindung verloren, verbinde neu …", now())) }
        }
    }

    // ---------- Nachrichten ----------

    private fun handle(msg: IrcMessage) {
        val channel = channels.value.find { it.name == msg.channel } ?: return
        when (msg.command) {
            "ROOMSTATE" -> {
                val id = msg.tag("room-id")
                // Vollständiger ROOMSTATE kommt nur beim Beitreten
                if (id.isNotEmpty() && "slow" in msg.tags && "subs-only" in msg.tags) {
                    channel.roomId.value = id
                    channel.loading?.cancel()
                    channel.loading = scope.launch { load(channel, id) }
                }
            }
            "CLEARCHAT", "CLEARMSG" -> clear(channel, msg)
            else -> {
                val message = MessageParser.parse(msg, context(channel)) ?: return
                if (ignored(message) || !add(channel, message)) return
                if (message.highlighted && channel.name != visibleChannel) channel.mentions.value++
                onLive?.invoke(channel, message)
            }
        }
    }

    private fun clear(channel: ChannelState, msg: IrcMessage) {
        val time = msg.tag("tmi-sent-ts").toLongOrNull() ?: msg.tag("rm-received-ts").toLongOrNull() ?: now()
        if (msg.command == "CLEARMSG") {
            mark(channel) { it.id == msg.tag("target-msg-id") }
            return
        }
        val user = msg.params.getOrNull(1)
        if (user == null) {
            mark(channel) { it.kind != Kind.SYSTEM && it.time <= time }
            add(channel, MessageParser.system("Der Chat wurde geleert", time))
            return
        }
        mark(channel) { it.login.equals(user, ignoreCase = true) && it.time <= time }
        val seconds = msg.tag("ban-duration").toIntOrNull()
        add(channel, MessageParser.system(
            if (seconds == null) "$user wurde gebannt" else "$user hat einen Timeout für ${MessageParser.formatDuration(seconds)}", time))
    }

    private fun mark(channel: ChannelState, which: (ChatMessage) -> Boolean) {
        for (i in channel.buffer.indices) {
            val m = channel.buffer[i]
            if (!m.deleted && which(m)) { channel.buffer[i] = m.copy(deleted = true); channel.dirty = true }
        }
    }

    private fun add(channel: ChannelState, message: ChatMessage): Boolean {
        // Nach einem Reconnect können Nachrichten doppelt kommen
        if (message.kind != Kind.SYSTEM && channel.buffer.any { it.id == message.id }) return false
        channel.buffer.addLast(message)
        while (channel.buffer.size > LIMIT) channel.buffer.removeFirst()
        channel.dirty = true
        return true
    }

    private fun ignored(m: ChatMessage) = m.login.lowercase() in store.value.ignoredUsers

    private fun context(channel: ChannelState): ParseContext {
        val own = store.value.account?.login.orEmpty()
        return ParseContext(globalEmotes.value + channel.emotes.value, globalBadges + channel.badges,
            (store.value.highlightWords + own).map { it.lowercase() }.filter { it.isNotBlank() }.toSet(), own)
    }

    private fun rebuildAll() = channels.value.forEach(::rebuild)

    private fun rebuild(channel: ChannelState) {
        val ctx = context(channel)
        val next = channel.buffer.mapNotNull { old ->
            val source = old.source ?: return@mapNotNull old
            MessageParser.parse(source, ctx, old.time)?.takeUnless(::ignored)?.copy(id = old.id, deleted = old.deleted)
        }
        channel.buffer.clear()
        channel.buffer.addAll(next)
        channel.dirty = true
    }

    // ---------- Laden ----------

    private suspend fun load(channel: ChannelState, id: String) = coroutineScope {
        launch { loadHistory(channel) }
        launch {
            if (!globalsLoaded) {
                val lists = emotes(
                    { EmoteParsers.ffzGlobal(web.get("${endpoints.ffz}/set/global")) },
                    { EmoteParsers.bttvGlobal(web.get("${endpoints.bttv}/emotes/global")) },
                    { EmoteParsers.seventvSet(web.get("${endpoints.seventv}/emote-sets/global")) },
                )
                globalsLoaded = lists.all { it != null }
                globalEmotes.value += lists.filterNotNull().flatten().associateBy { it.name }
                rebuildAll()
            }
        }
        launch {
            val found = emotes(
                { EmoteParsers.ffzChannel(web.get("${endpoints.ffz}/room/id/$id")) },
                { EmoteParsers.bttvChannel(web.get("${endpoints.bttv}/users/twitch/$id")) },
                { EmoteParsers.seventvUser(web.get("${endpoints.seventv}/users/twitch/$id")) },
            ).filterNotNull().flatten().associateBy { it.name }
            if (found.isNotEmpty()) channel.emotes.value = found
            rebuild(channel)
        }
        launch { loadBadges(channel, id) }
    }

    /** Fehler einzelner Anbieter sind egal (404 = Kanal nutzt den Dienst nicht). */
    private suspend fun emotes(vararg sources: suspend () -> List<Emote>): List<List<Emote>?> =
        coroutineScope { sources.map { async { attempt { it() } } }.awaitAll() }

    private suspend fun loadBadges(channel: ChannelState, id: String) {
        if (store.value.account == null) return
        attempt { channel.badges = helix.badges(id) }
        attempt { channel.stream.value = helix.stream(channel.name) }
        rebuild(channel)
    }

    /** Holt den Verlauf und nach einem Verbindungsabbruch die verpassten Nachrichten. */
    private suspend fun loadHistory(channel: ChannelState) {
        val body = attempt { web.get("${endpoints.recent}/${channel.name}?limit=200") } ?: return
        val lines = attempt { JSONObject(body).optJSONArray("messages") } ?: return
        val ctx = context(channel)
        val known = channel.buffer.mapTo(HashSet()) { it.id }
        val old = ChannelState(channel.name)
        for (i in 0 until lines.length()) {
            val msg = IrcMessage.parse(lines.getString(i)) ?: continue
            when (msg.command) {
                "CLEARCHAT", "CLEARMSG" -> { clear(old, msg); if (known.isNotEmpty()) clearKnown(channel, msg) }
                "PRIVMSG", "USERNOTICE" -> MessageParser.parse(msg, ctx)
                    ?.takeUnless { ignored(it) || it.id in known }?.let { add(old, it) }
            }
        }
        // Bei einem Reconnect sind Systemzeilen aus dem Verlauf schon bekannt
        val fresh = if (known.isEmpty()) old.buffer else old.buffer.filter { it.kind != Kind.SYSTEM }
        val merged = (channel.buffer + fresh).sortedBy { it.time }.takeLast(LIMIT)
        channel.buffer.clear()
        channel.buffer.addAll(merged)
        channel.dirty = true
    }

    private fun clearKnown(channel: ChannelState, msg: IrcMessage) {
        if (msg.command == "CLEARMSG") return mark(channel) { it.id == msg.tag("target-msg-id") }
        val time = msg.tag("tmi-sent-ts").toLongOrNull() ?: msg.tag("rm-received-ts").toLongOrNull() ?: return
        val user = msg.params.getOrNull(1)
        mark(channel) { it.kind != Kind.SYSTEM && it.time <= time && (user == null || it.login.equals(user, true)) }
    }

    private suspend fun accountChanged(loggedIn: Boolean) {
        rebuildAll()
        if (!loggedIn) {
            moderated.value = emptySet()
            twitchEmotes.value = emptyMap()
            return
        }
        attempt { moderated.value = helix.moderatedRooms() }
        attempt { globalBadges = globalBadges + helix.badges(null) }
        channels.value.forEach { if (it.roomId.value.isNotEmpty()) loadBadges(it, it.roomId.value) }
        attempt { twitchEmotes.value = helix.emotes().associateBy { it.name } }
    }

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    // ---------- Schreiben und Moderieren ----------

    /** null bei Erfolg, sonst eine Fehlermeldung. */
    suspend fun send(channel: ChannelState, input: String, replyTo: String? = null): String? =
        run(channel, Command.parse(input), replyTo)

    suspend fun run(channel: ChannelState, command: Command, replyTo: String? = null): String? {
        val room = channel.roomId.value
        if (room.isEmpty()) return "Noch nicht mit dem Kanal verbunden"
        return try {
            when (command) {
                is Command.Say -> helix.say(room, command.text, replyTo)
                is Command.Timeout -> helix.ban(room, helix.userId(command.user), command.seconds, command.reason)
                is Command.Ban -> helix.ban(room, helix.userId(command.user), null, command.reason)
                is Command.Unban -> helix.unban(room, helix.userId(command.user))
                is Command.Announce -> helix.announce(room, command.text)
                is Command.Shoutout -> helix.shoutout(room, helix.userId(command.user))
                is Command.Settings -> helix.settings(room, command.changes)
                Command.Clear -> helix.delete(room, null)
                is Command.Invalid -> return command.message
            }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: TwitchException) {
            e.message
        } catch (_: Exception) {
            "Keine Verbindung zu Twitch"
        }
    }

    suspend fun deleteMessage(channel: ChannelState, id: String): String? = try {
        helix.delete(channel.roomId.value, id)
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: TwitchException) {
        e.message
    } catch (_: Exception) {
        "Keine Verbindung zu Twitch"
    }

    private fun now() = System.currentTimeMillis()

    companion object { const val LIMIT = 600 }
}
