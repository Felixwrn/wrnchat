package com.felixwrn.wrnchat.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.felixwrn.wrnchat.core.ChatMessage
import com.felixwrn.wrnchat.core.Command
import com.felixwrn.wrnchat.core.Emote

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MessageSheet(
    message: ChatMessage, canWrite: Boolean, canModerate: Boolean, onDismiss: () -> Unit, onReply: () -> Unit,
    onMention: () -> Unit, onIgnore: () -> Unit, onCommand: (Command) -> Unit, onDelete: () -> Unit,
) {
    val context = LocalContext.current
    var confirmBan by remember { mutableStateOf(false) }
    fun close(action: () -> Unit): () -> Unit = { action(); onDismiss() }

    if (confirmBan) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("${message.name} dauerhaft bannen?") },
            confirmButton = { TextButton(close { onCommand(Command.Ban(message.login, "")) }) { Text("Bannen", color = Danger) } },
            dismissButton = { TextButton(onDismiss) { Text("Abbrechen") } },
        )
        return
    }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            Text(message.name, fontWeight = FontWeight.Bold, fontSize = 22.sp)
            if (message.text.isNotEmpty()) Text(message.text, Modifier.padding(top = 4.dp, bottom = 12.dp), color = Muted, maxLines = 4)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canWrite) {
                    if (message.source?.tag("id").orEmpty().isNotEmpty()) OutlinedButton(close(onReply)) { Text("Antworten") }
                    OutlinedButton(close(onMention)) { Text("Erwähnen") }
                }
                OutlinedButton(close {
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Nachricht", message.text))
                }) { Text("Text kopieren") }
                OutlinedButton(close(onIgnore)) { Text("Ausblenden") }
            }
            if (canModerate) {
                Text("Moderieren", Modifier.padding(top = 16.dp, bottom = 4.dp), fontWeight = FontWeight.Bold)
                val red = ButtonDefaults.outlinedButtonColors(contentColor = Danger)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!message.deleted) OutlinedButton(close(onDelete), colors = red) { Text("Nachricht löschen") }
                    for ((label, seconds) in listOf("1 min" to 60, "10 min" to 600, "1 h" to 3600, "1 Tag" to 86400)) {
                        OutlinedButton(close { onCommand(Command.Timeout(message.login, seconds, "")) }, colors = red) { Text("Timeout $label") }
                    }
                    OutlinedButton({ confirmBan = true }, colors = red) { Text("Bannen") }
                    OutlinedButton(close { onCommand(Command.Unban(message.login)) }) { Text("Entsperren") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmoteSheet(groups: List<Pair<String, List<Emote>>>, onDismiss: () -> Unit, onPick: (Emote) -> Unit) {
    var query by remember { mutableStateOf("") }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 12.dp)) {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Emote suchen") }, singleLine = true)
            val shown = remember(groups, query) {
                groups.map { (title, list) -> title to list.filter { query.isBlank() || it.name.contains(query.trim(), true) }.sortedBy { it.name.lowercase() } }
                    .filter { it.second.isNotEmpty() }
            }
            LazyVerticalGrid(GridCells.Adaptive(56.dp), Modifier.fillMaxWidth().height(380.dp).padding(top = 8.dp)) {
                if (shown.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Text("Keine Emotes gefunden", color = Muted) }
                for ((title, list) in shown) {
                    item(span = { GridItemSpan(maxLineSpan) }) { Text(title, Modifier.padding(vertical = 8.dp), fontWeight = FontWeight.Bold) }
                    items(list) { e ->
                        NetImage(e.url, e.name, false, Modifier.size(56.dp).clickable { onPick(e) }.padding(8.dp))
                    }
                }
            }
        }
    }
}
