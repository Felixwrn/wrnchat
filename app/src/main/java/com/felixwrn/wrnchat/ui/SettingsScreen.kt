package com.felixwrn.wrnchat.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.felixwrn.wrnchat.Alerts
import com.felixwrn.wrnchat.BuildConfig
import com.felixwrn.wrnchat.data.ChatRepository
import com.felixwrn.wrnchat.data.DeviceCode
import com.felixwrn.wrnchat.data.ReadAloud
import com.felixwrn.wrnchat.data.Settings
import com.felixwrn.wrnchat.data.SettingsStore
import com.felixwrn.wrnchat.data.TwitchException
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(chat: ChatRepository, store: SettingsStore, alerts: Alerts, onBack: () -> Unit) {
    val s by store.flow.collectAsStateWithLifecycle()
    val problem by alerts.problem.collectAsStateWithLifecycle()
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(Ink).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().background(Plate), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück", tint = Paper) }
            Text("Einstellungen", fontWeight = FontWeight.Bold, fontSize = 20.sp)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp)) {
            Title("Twitch-Konto")
            Login(chat, store, s)

            Title("Vorlesen")
            for (mode in ReadAloud.entries) Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(s.readAloud == mode, role = Role.RadioButton) {
                    store.update { it.copy(readAloud = mode) }
                    if (mode == ReadAloud.OFF) alerts.silence()
                }, verticalAlignment = Alignment.CenterVertically,
            ) { RadioButton(s.readAloud == mode, null, Modifier.padding(end = 12.dp)); Text(mode.label) }
            Text("Gelesen wird nur dein erster Kanal. Subs und Raids zählen als Erwähnung.", color = Muted, fontSize = 14.sp)
            Toggle("Namen mitlesen", s.readNames) { v -> store.update { it.copy(readNames = v) } }
            OutlinedButton({ alerts.say("So klingt der Chat") }) { Text("Stimme testen") }
            problem?.let { Text(it, color = Danger) }

            Title("Unterwegs")
            Toggle("Im Hintergrund weiterlaufen", s.background) { v -> store.update { it.copy(background = v) } }
            Toggle("Bildschirm anlassen", s.keepScreenOn) { v -> store.update { it.copy(keepScreenOn = v) } }
            Toggle("Bei Erwähnungen vibrieren", s.vibrate) { v -> store.update { it.copy(vibrate = v) } }

            Title("Anzeige")
            Text("Schriftgröße: ${s.fontSize}")
            Slider(s.fontSize.toFloat(), { v -> store.update { it.copy(fontSize = v.roundToInt()) } }, valueRange = 12f..32f)
            Toggle("Uhrzeit anzeigen", s.timestamps) { v -> store.update { it.copy(timestamps = v) } }
            Toggle("Emotes bewegen", s.animate) { v -> store.update { it.copy(animate = v) } }

            Title("Hervorheben")
            Words("Wörter, mit Komma getrennt", s.highlightWords) { v -> store.update { it.copy(highlightWords = v) } }
            Title("Ausgeblendete Nutzer")
            Words("Namen, mit Komma getrennt", s.ignoredUsers) { v -> store.update { it.copy(ignoredUsers = v.map(String::lowercase)) } }

            Title("Über WRNchat")
            Text("Version ${BuildConfig.VERSION_NAME}. Die Chat-Logik ist von Chatterino 2 übernommen (MIT-Lizenz, " +
                "© Contributors to Chatterino). WRNchat ist kein offizielles Chatterino und gehört nicht zu Twitch.", color = Muted, fontSize = 14.sp)
        }
    }
}

@Composable
private fun Title(text: String) = Text(text, Modifier.padding(top = 28.dp, bottom = 8.dp), fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Warn)

@Composable
private fun Toggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(value, role = Role.Switch, onValueChange = onChange),
    verticalAlignment = Alignment.CenterVertically,
) { Text(label, Modifier.weight(1f)); Switch(value, null) }

@Composable
private fun Words(label: String, value: List<String>, onChange: (List<String>) -> Unit) {
    var text by remember { mutableStateOf(value.joinToString(", ")) }
    OutlinedTextField(text, {
        text = it
        onChange(it.split(',').map(String::trim).filter(String::isNotEmpty))
    }, Modifier.fillMaxWidth(), label = { Text(label) },
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false))
}

@Composable
private fun Login(chat: ChatRepository, store: SettingsStore, settings: Settings) {
    val scope = rememberCoroutineScope()
    val browser = LocalUriHandler.current
    var code by remember { mutableStateOf<DeviceCode?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }

    settings.account?.let { account ->
        Text("Angemeldet als ${account.login}")
        OutlinedButton({ store.update { it.copy(account = null) } }, Modifier.padding(top = 8.dp)) { Text("Abmelden") }
        return
    }
    val waiting = code
    if (waiting != null) {
        Text("Öffne Twitch und bestätige diesen Code:")
        SelectionContainer { Text(waiting.userCode, Modifier.padding(vertical = 8.dp), fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Warn) }
        Button({ runCatching { browser.openUri(waiting.url) } }) { Text("Twitch öffnen") }
        Text("Danach hierher zurückkommen. Die App meldet sich von selbst an.", Modifier.padding(top = 8.dp), color = Muted, fontSize = 14.sp)
        TextButton({ job?.cancel(); code = null }) { Text("Abbrechen") }
        return
    }
    var clientId by remember { mutableStateOf(settings.clientId) }
    OutlinedTextField(clientId, { clientId = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Client-ID") }, singleLine = true,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false))
    Text("Die Client-ID bekommst du kostenlos auf dev.twitch.tv/console: Anwendung registrieren, Client-Typ „Öffentlich“.",
        Modifier.padding(vertical = 8.dp), color = Muted, fontSize = 14.sp)
    Button({
        error = null
        store.update { it.copy(clientId = clientId) }
        job = scope.launch {
            try {
                val next = chat.auth.begin(clientId)
                code = next
                chat.auth.finish(clientId, next)
            } catch (e: CancellationException) {
                throw e
            } catch (e: TwitchException) {
                error = e.message
            } catch (_: Exception) {
                error = "Keine Verbindung zu Twitch"
            }
            code = null
        }
    }, enabled = clientId.isNotEmpty() && job?.isActive != true) { Text("Mit Twitch anmelden") }
    error?.let { Text(it, Modifier.padding(top = 8.dp), color = Danger) }
}
