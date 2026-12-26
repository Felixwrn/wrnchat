package com.felixwrn.wrnchat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.decode.BitmapFactoryDecoder
import coil.request.ImageRequest
import com.felixwrn.wrnchat.core.ChatMessage
import com.felixwrn.wrnchat.core.Kind
import com.felixwrn.wrnchat.core.Part
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val clock = SimpleDateFormat("HH:mm", Locale.GERMANY)

@Composable
fun MessageRow(message: ChatMessage, fontSize: Int, timestamps: Boolean, animate: Boolean, onClick: (() -> Unit)?) {
    val accent = when {
        message.highlighted -> Danger
        message.kind == Kind.EVENT -> Warn
        else -> Color.Transparent
    }
    val clickable = if (onClick != null && message.kind != Kind.SYSTEM) Modifier.clickable(onClickLabel = "Aktionen", onClick = onClick) else Modifier
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min)
            .background(if (accent == Color.Transparent) Color.Transparent else accent.copy(alpha = 0.14f)).then(clickable),
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(accent))
        Column(Modifier.padding(start = 8.dp, end = 12.dp, top = 4.dp, bottom = 4.dp).alpha(if (message.deleted) 0.5f else 1f)) {
            val small = (fontSize - 3).coerceAtLeast(11).sp
            if (message.header.isNotEmpty()) Text(message.header, color = Warn, fontSize = small, fontWeight = FontWeight.Bold)
            if (message.replyTo.isNotEmpty()) {
                Text("↪ ${message.replyTo}", color = Muted, fontSize = small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // Ein Sub ohne eigene Nachricht besteht nur aus der Überschrift
            if (message.kind != Kind.EVENT || message.text.isNotEmpty()) {
                val (text, inline) = remember(message, timestamps, animate) { render(message, timestamps, animate) }
                Text(text, inlineContent = inline, fontSize = fontSize.sp, lineHeight = 1.4.em)
            }
        }
    }
}

private fun render(m: ChatMessage, timestamps: Boolean, animate: Boolean): Pair<AnnotatedString, Map<String, InlineTextContent>> {
    val inline = LinkedHashMap<String, InlineTextContent>()
    val text = buildAnnotatedString {
        if (timestamps) withStyle(SpanStyle(color = Muted, fontSize = 0.8.em)) { append(clock.format(Date(m.time)) + " ") }
        if (m.kind == Kind.SYSTEM) {
            withStyle(SpanStyle(color = Muted)) { append(m.text) }
            return@buildAnnotatedString
        }
        m.badges.forEachIndexed { i, badge ->
            val id = "badge$i"
            inline[id] = image(1.05f, 1f, listOf(badge.url), badge.title, false)
            appendInlineContent(id, "[${badge.title}]")
            append(" ")
        }
        val color = Color(0xFF000000 or m.color.toLong())
        withStyle(SpanStyle(color = color, fontWeight = FontWeight.Bold)) { append(m.name) }
        append(if (m.action) " " else ": ")
        val style = SpanStyle(
            color = if (m.action) color else Paper,
            fontStyle = if (m.action) FontStyle.Italic else null,
            textDecoration = if (m.deleted) TextDecoration.LineThrough else null,
        )
        withStyle(style) {
            m.parts.forEachIndexed { i, part ->
                when (part) {
                    is Part.Text -> append(part.text)
                    is Part.Mention -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part.text) }
                    is Part.Link -> withLink(LinkAnnotation.Url(part.url, TextLinkStyles(SpanStyle(color = LinkBlue, textDecoration = TextDecoration.Underline)))) { append(part.text) }
                    is Part.Emotes -> {
                        val id = "emote$i"
                        inline[id] = image(1.6f, part.stack.first().aspect, part.stack.map { it.url }, part.stack.joinToString(" ") { it.name }, animate)
                        appendInlineContent(id, part.stack.first().name)
                    }
                }
            }
        }
    }
    return text to inline
}

/** Größen relativ zur Schrift, damit Emotes mitwachsen. */
private fun image(height: Float, aspect: Float, urls: List<String>, label: String, animate: Boolean) =
    InlineTextContent(Placeholder((height * aspect).em, height.em, PlaceholderVerticalAlign.TextCenter)) {
        Box(Modifier.fillMaxSize()) {
            urls.forEachIndexed { i, url -> NetImage(url, if (i == 0) label else null, animate, Modifier.fillMaxSize()) }
        }
    }

@Composable
fun NetImage(url: String, label: String?, animate: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val request = remember(url, animate) {
        ImageRequest.Builder(context).data(url).apply {
            // Der einfache Decoder liest nur das erste Bild und spart so Akku
            if (!animate) decoderFactory(BitmapFactoryDecoder.Factory()).memoryCacheKey("$url#still")
        }.build()
    }
    AsyncImage(request, label, modifier, contentScale = ContentScale.Fit)
}
