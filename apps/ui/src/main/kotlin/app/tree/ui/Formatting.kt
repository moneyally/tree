package app.tree.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

/*
 * The composer's format bar: shown while text is selected, as the reference
 * app's selection menu (FormatSelection: Bold, Italic, Mono, Strike,
 * Underline, Spoiler, Link, Quote, Regular). It writes Tree markup
 * (APP_PROTOCOL.md 1.1) around the selection.
 */

@Composable
internal fun FormatBar(onWrap: (String, String) -> Unit, onQuote: () -> Unit, onLink: () -> Unit, onPlain: () -> Unit) {
    data class Item(val label: @Composable () -> Unit, val action: () -> Unit)
    val items = listOf(
        Item({ Text(t("굵게", "Bold"), fontWeight = FontWeight.Bold) }) { onWrap("**", "**") },
        Item({ Text(t("기울임", "Italic"), fontStyle = FontStyle.Italic) }) { onWrap("_", "_") },
        Item({ Text(t("고정폭", "Mono"), fontFamily = FontFamily.Monospace) }) { onWrap("`", "`") },
        Item({ Text(t("취소선", "Strike"), textDecoration = TextDecoration.LineThrough) }) { onWrap("~~", "~~") },
        Item({ Text(t("밑줄", "Underline"), textDecoration = TextDecoration.Underline) }) { onWrap("__", "__") },
        Item({ Text(buildAnnotatedString { withStyle(SpanStyle(background = extra.muted.copy(alpha = 0.35f))) { append(t("가리기", "Spoiler")) } }) }) { onWrap("||", "||") },
        Item({ Text(t("링크", "Link"), color = MaterialTheme.colorScheme.primary) }, onLink),
        Item({ Text(t("인용", "Quote")) }, onQuote),
        Item({ Text(t("서식 없음", "Regular")) }, onPlain),
    )
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            Row(Modifier.clip(RoundedCornerShape(14.dp)).background(extra.muted.copy(alpha = 0.12f)).clickable(onClick = item.action).padding(horizontal = 12.dp, vertical = 6.dp)) {
                item.label()
            }
        }
    }
}

/** Wraps the selection in [open]…[close], keeping it selected (inside the marks). */
fun wrapSelection(v: TextFieldValue, open: String, close: String): TextFieldValue {
    val a = v.selection.min; val b = v.selection.max
    if (a == b) return v
    // Marks must hug the text: leading/trailing spaces stay outside.
    val sel = v.text.substring(a, b)
    val lead = sel.length - sel.trimStart().length
    val trail = sel.length - sel.trimEnd().length
    val s = a + lead; val e = b - trail
    if (s >= e) return v
    val text = v.text.substring(0, s) + open + v.text.substring(s, e) + close + v.text.substring(e)
    return TextFieldValue(text, TextRange(s + open.length, e + open.length))
}

/** Makes every selected line a quote line ("> "). */
fun quoteLines(v: TextFieldValue): TextFieldValue {
    val start = v.text.lastIndexOf('\n', (v.selection.min - 1).coerceAtLeast(0)).let { if (it < 0 || v.selection.min == 0) 0 else it + 1 }
    val end = v.text.indexOf('\n', v.selection.max).let { if (it < 0) v.text.length else it }
    val block = v.text.substring(start, end).lines().joinToString("\n") { if (it.startsWith("> ")) it else "> $it" }
    val text = v.text.substring(0, start) + block + v.text.substring(end)
    return TextFieldValue(text, TextRange(start, start + block.length))
}

private val MARKS = Regex("""\*\*|~~|\|\||__|`|(?<![\p{L}\p{N}])_|_(?![\p{L}\p{N}])""")
private val LINK = Regex("""\[([^\]\n]+)\]\((https?://[^\s)]+)\)""")

/** Takes the marks (and links) out of the selection. */
fun plainSelection(v: TextFieldValue): TextFieldValue {
    val a = v.selection.min; val b = v.selection.max
    val plain = v.text.substring(a, b).replace(LINK, "$1").replace(MARKS, "")
    return TextFieldValue(v.text.substring(0, a) + plain + v.text.substring(b), TextRange(a, a + plain.length))
}

/** Turns the selection into a link to [url]: `[text](url)`. */
fun wrapLink(v: TextFieldValue, url: String): TextFieldValue {
    val a = v.selection.min; val b = v.selection.max
    val label = v.text.substring(a, b).trim().replace("]", ")").ifEmpty { url }
    val md = "[$label]($url)"
    return TextFieldValue(v.text.substring(0, a) + md + v.text.substring(b), TextRange(a + md.length))
}

/** Only web addresses: http(s), no spaces; "example.com" gets https://. */
fun cleanUrl(raw: String): String? {
    val u = raw.trim()
    if (u.isEmpty() || u.any { it.isWhitespace() || it == ')' }) return null
    val full = if (u.startsWith("http://") || u.startsWith("https://")) u else if ("://" in u || u.startsWith("javascript:", true)) return null else "https://$u"
    return full.takeIf { Regex("""https?://[^/\s]+\.[^/\s]+.*""").matches(it) && it.length <= 2048 }
}

/** The reference "Add link" dialog: the selected text, and an address for it. */
@Composable
internal fun LinkDialog(text: String, onClose: () -> Unit, onLink: (String) -> Unit) {
    var url by remember { mutableStateOf("") }
    val ok = cleanUrl(url)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(t("링크 넣기", "Add link")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text, style = MaterialTheme.typography.bodyMedium, color = extra.muted, maxLines = 2)
                OutlinedTextField(url, { url = it.take(2048) }, placeholder = { Text("https://") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = { ok?.let(onLink) }, enabled = ok != null) { Text(t("완료", "Done")) } },
        dismissButton = { TextButton(onClick = onClose) { Text(t("취소", "Cancel")) } },
    )
}

/** A link whose text hides its address: show the address and ask first (reference OpenUrlAlert). */
@Composable
internal fun OpenLinkDialog(url: String, onClose: () -> Unit, onOpen: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(t("링크 열기", "Open link")) },
        text = { Text(t("$url 을(를) 열까요?", "Do you want to open $url?"), style = MaterialTheme.typography.bodyMedium) },
        confirmButton = { TextButton(onClick = onOpen) { Text(t("열기", "Open")) } },
        dismissButton = { TextButton(onClick = onClose) { Text(t("취소", "Cancel")) } },
    )
}
