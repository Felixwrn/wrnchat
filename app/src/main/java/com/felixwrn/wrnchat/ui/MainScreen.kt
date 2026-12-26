package com.felixwrn.wrnchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.felixwrn.wrnchat.Alerts
import com.felixwrn.wrnchat.core.ChatMessage
import com.felixwrn.wrnchat.core.Emote
import com.felixwrn.wrnchat.data.ChannelState
import com.felixwrn.wrnchat.data.ChatRepository
import com.felixwrn.wrnchat.data.ReadAloud
import com.felixwrn.wrnchat.data.Settings
import com.felixwrn.wrnchat.data.SettingsStore
import kotlinx.coroutines.launch

@Composable
fun MainScreen(chat: ChatRepository, store: SettingsStore, alerts: Alerts, pip: Boolean, onPip: () -> Unit) {
    val settings by store.flow.collectAsStateWithLifecycle()
    val channels by chat.channels.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val channel = channels.find { it.name == selected } ?: channels.firstOrNull()

    LaunchedEffect(channel) {
        chat.visibleChannel = channel?.name
        channel?.mentions?.value = 0
    }
    if (pip) {
        Box(Modifier.fillMaxSize().background(Ink)) {
            channel?.let { MessageList(it, settings.copy(timestamps = false, fontSize = 13), null) }
        }
        return
    }
    if (showSettings) {
        SettingsScreen(chat, store, alerts) { showSettings = false }
        return
    }

    val snackbar = remember { SnackbarHostState() }
    Box(Modifier.fillMaxSize().background(Ink).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxSize()) {
            TopBar(chat, store, alerts, channels, channel, { selected = it }, onPip) { showSettings = true }
            HorizontalDivider(color = PlateHigh)
            if (channel == null) {
                Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), Alignment.Center) {
                    Text("Tippe oben auf +, um einen Kanal hinzuzufügen.", color = Muted)
                }
            } else {
                ChatPane(Modifier.weight(1f), chat, store, settings, channel, snackbar) { showSettings = true }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 72.dp))
    }
}

@Composable
private fun TopBar(
    chat: ChatRepository, store: SettingsStore, alerts: Alerts, channels: List<ChannelState>, current: ChannelState?,
    onSelect: (String) -> Unit, onPip: () -> Unit, onSettings: () -> Unit,
) {
    val settings by store.flow.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    Row(Modifier.fillMaxWidth().background(Plate), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            items(channels, key = { it.name }) { c ->
                Tab(c, c === current, { onSelect(c.name) }) { removing = c.name }
            }
            item { IconButton({ adding = true }) { Icon(Icons.Default.Add, "Kanal hinzufügen", tint = Paper) } }
        }
        val reading = settings.readAloud != ReadAloud.OFF
        IconButton({
            store.update { it.copy(readAloud = if (reading) ReadAloud.OFF else ReadAloud.ALL) }
            if (reading) alerts.silence() else alerts.say("Vorlesen an")
        }) {
            Icon(if (reading) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                if (reading) "Vorlesen ausschalten" else "Vorlesen einschalten", tint = if (reading) Warn else Paper)
        }
        IconButton(onPip) { Icon(Icons.Default.PictureInPictureAlt, "Als kleines Fenster anzeigen", tint = Paper) }
        IconButton(onSettings) { Icon(Icons.Default.Settings, "Einstellungen", tint = Paper) }
    }

    if (adding) AddChannelDialog({ adding = false }) { name ->
        store.update { if (name in it.channels) it else it.copy(channels = it.channels + name) }
        onSelect(name)
        adding = false
    }
    removing?.let { name ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("$name schließen?") },
            confirmButton = { TextButton({ store.update { it.copy(channels = it.channels - name) }; removing = null }) { Text("Schließen") } },
            dismissButton = { TextButton({ removing = null }) { Text("Abbrechen") } },
        )
    }
}

@Composable
private fun Tab(channel: ChannelState, active: Boolean, onClick: () -> Unit, onClose: () -> Unit) {
    val mentions by channel.mentions.collectAsStateWithLifecycle()
    val stream by channel.stream.collectAsStateWithLifecycle()
    Column(Modifier.clickable(onClick = onClick).background(if (active) Ink else Plate)) {
        Row(Modifier.padding(start = 14.dp, end = if (active) 0.dp else 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.padding(vertical = if (stream == null) 14.dp else 5.dp)) {
                Text(channel.name, color = if (active) Warn else Paper, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 20.sp)
                stream?.let { Text("${it.viewers} Zuschauer", color = Muted, fontSize = 12.sp, lineHeight = 16.sp) }
            }
            if (mentions > 0) {
                Box(Modifier.padding(start = 6.dp).clip(CircleShape).background(Danger).padding(horizontal = 7.dp, vertical = 1.dp)) {
                    Text("$mentions", color = Ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (active) IconButton(onClose) { Icon(Icons.Default.Close, "${channel.name} schließen", Modifier.size(18.dp), tint = Muted) }
        }
    }
}

/** Versteht auch eingefügte Links wie https://www.twitch.tv/name?x=1; null, wenn ungültig. */
fun channelName(input: String): String? = input.trim().substringBefore('?').trimEnd('/').substringAfterLast('/')
    .removePrefix("#").removePrefix("@").lowercase().takeIf { Regex("[a-z0-9_]{2,25}").matches(it) }

@Composable
private fun AddChannelDialog(onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val name = channelName(text)
    val valid = name != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Kanal hinzufügen") },
        text = {
            OutlinedTextField(text, { text = it }, label = { Text("Twitch-Name oder Link") }, singleLine = true,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { name?.let(onAdd) }))
        },
        confirmButton = { TextButton({ name?.let(onAdd) }, enabled = valid) { Text("Hinzufügen") } },
        dismissButton = { TextButton(onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
private fun ChatPane(
    modifier: Modifier, chat: ChatRepository, store: SettingsStore, settings: Settings, channel: ChannelState,
    snackbar: SnackbarHostState, onLogin: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val connected by chat.connected.collectAsStateWithLifecycle()
    val moderated by chat.moderated.collectAsStateWithLifecycle()
    val room by channel.roomId.collectAsStateWithLifecycle()
    var acting by remember(channel) { mutableStateOf<ChatMessage?>(null) }
    var replyTo by remember(channel) { mutableStateOf<ChatMessage?>(null) }
    var draft by remember(channel) { mutableStateOf(TextFieldValue()) }
    fun report(error: String?) { if (error != null) scope.launch { snackbar.showSnackbar(error) } }

    Column(modifier) {
        if (!connected) Text("Verbinde mit Twitch …", Modifier.fillMaxWidth().background(Warn).padding(horizontal = 14.dp, vertical = 6.dp), color = Ink, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Box(Modifier.weight(1f)) { MessageList(channel, settings) { acting = it } }
        HorizontalDivider(color = PlateHigh)
        if (settings.account == null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Du liest nur mit.", Modifier.weight(1f), color = Muted)
                Button(onLogin) { Text("Anmelden zum Schreiben") }
            }
        } else {
            InputBar(chat, channel, draft, { draft = it }, replyTo, { replyTo = null }) {
                val text = draft.text.trim()
                val reply = replyTo?.id
                if (text.isNotEmpty()) {
                    draft = TextFieldValue()
                    replyTo = null
                    scope.launch {
                        val error = chat.send(channel, text, reply)
                        // Text zurückgeben, falls inzwischen nichts Neues getippt wurde
                        if (error != null && draft.text.isEmpty()) draft = TextFieldValue(text, TextRange(text.length))
                        report(error)
                    }
                }
            }
        }
    }
    acting?.let { message ->
        MessageSheet(
            message, canWrite = settings.account != null, canModerate = room in moderated,
            onDismiss = { acting = null },
            onReply = { replyTo = message },
            onMention = { val t = draft.text.trimEnd() + (if (draft.text.isBlank()) "" else " ") + "@${message.login} "; draft = TextFieldValue(t, TextRange(t.length)) },
            onIgnore = { store.update { it.copy(ignoredUsers = (it.ignoredUsers + message.login.lowercase()).distinct()) } },
            onCommand = { command -> scope.launch { report(chat.run(channel, command)) } },
            onDelete = { scope.launch { report(chat.deleteMessage(channel, message.id)) } },
        )
    }
}

@Composable
fun MessageList(channel: ChannelState, settings: Settings, onMessage: ((ChatMessage) -> Unit)?) {
    val messages by channel.messages.collectAsStateWithLifecycle()
    // Eigene Liste je Kanal, damit die Scrollposition nicht wandert
    val state = remember(channel) { LazyListState() }
    val scope = rememberCoroutineScope()
    // Umgekehrte Liste: Index 0 ist unten, neue Nachrichten schieben nach oben
    val atBottom by remember(state) { derivedStateOf { state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset < 40 } }
    var follow by remember(channel) { mutableStateOf(true) }
    LaunchedEffect(state.isScrollInProgress, atBottom) {
        if (state.isScrollInProgress && !atBottom) follow = false
        if (atBottom) follow = true
    }
    LaunchedEffect(messages.lastOrNull()?.id, messages.size, follow) { if (follow) state.scrollToItem(0) }
    val newestFirst = remember(messages) { messages.asReversed() }
    Box(Modifier.fillMaxSize()) {
        if (messages.isEmpty()) Text("Noch keine Nachrichten", Modifier.align(Alignment.Center), color = Muted)
        LazyColumn(Modifier.fillMaxSize(), state, reverseLayout = true) {
            items(newestFirst, key = { it.id }, contentType = { it.kind }) { m ->
                MessageRow(m, settings.fontSize, settings.timestamps, settings.animate, onMessage?.let { { it(m) } })
            }
        }
        if (!follow && onMessage != null) {
            Button({ follow = true; scope.launch { state.scrollToItem(0) } }, Modifier.align(Alignment.BottomCenter).padding(12.dp)) {
                Text("Zu den neuesten Nachrichten")
            }
        }
    }
}

@Composable
private fun InputBar(
    chat: ChatRepository, channel: ChannelState, draft: TextFieldValue, onDraft: (TextFieldValue) -> Unit,
    replyTo: ChatMessage?, onCancelReply: () -> Unit, onSend: () -> Unit,
) {
    val twitch by chat.twitchEmotes.collectAsStateWithLifecycle()
    val global by chat.globalEmotes.collectAsStateWithLifecycle()
    val own by channel.emotes.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf(false) }

    // Vorschläge wie Chatterinos Tab-Vervollständigung: ":emo" oder "@nam"
    val word = draft.text.take(draft.selection.start).substringAfterLast(' ')
    val suggestions: List<Pair<String, Emote?>> = remember(word, own, global, twitch) {
        val query = word.drop(1).lowercase()
        when {
            word.startsWith(":") && query.length >= 2 -> (own + global + twitch).values
                .filter { query in it.name.lowercase() }
                .sortedWith(compareBy({ !it.name.lowercase().startsWith(query) }, { it.name.length })).take(20).map { it.name to it }
            word.startsWith("@") -> channel.messages.value.asReversed().map { it.login }
                .filter { it.isNotEmpty() && it.lowercase().startsWith(query) }.distinct().take(10).map { "@$it" to null }
            else -> emptyList()
        }
    }
    fun insert(text: String, replace: Int = 0) {
        val at = draft.selection.start
        val before = draft.text.take(at).dropLast(replace)
        val space = if (before.isEmpty() || before.endsWith(' ')) "" else " "
        onDraft(TextFieldValue("$before$space$text ${draft.text.drop(at).trimStart()}", TextRange(before.length + space.length + text.length + 1)))
    }

    Column {
        if (replyTo != null) Row(Modifier.fillMaxWidth().background(Plate).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Antwort an ${replyTo.name}: ${replyTo.text}", Modifier.weight(1f), color = Muted, fontSize = 14.sp, maxLines = 1)
            IconButton(onCancelReply) { Icon(Icons.Default.Close, "Antwort verwerfen", tint = Muted) }
        }
        if (suggestions.isNotEmpty()) LazyRow(Modifier.fillMaxWidth().background(Plate), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(suggestions) { (text, emote) ->
                Row(Modifier.clickable { insert(text, word.length) }.padding(horizontal = 10.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (emote != null) NetImage(emote.url, null, false, Modifier.size(28.dp).padding(end = 4.dp))
                    Text(text)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ picking = true }) { Icon(Icons.Default.EmojiEmotions, "Emotes", tint = Paper) }
            OutlinedTextField(draft, { if (it.text.length <= 500) onDraft(it) }, Modifier.weight(1f), placeholder = { Text("Nachricht an ${channel.name}") },
                maxLines = 4, shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }))
            IconButton(onSend, enabled = draft.text.isNotBlank()) {
                Icon(Icons.AutoMirrored.Filled.Send, "Senden", tint = if (draft.text.isBlank()) Muted else Warn)
            }
        }
    }
    if (picking) EmoteSheet(
        listOf("Kanal" to own.values.toList(), "Twitch" to twitch.values.toList(), "Global" to global.values.toList()),
        { picking = false },
    ) { insert(it.name) }
}
