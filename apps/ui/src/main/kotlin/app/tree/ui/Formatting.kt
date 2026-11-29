package app.tree.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.roundToInt

/*
 * The message field as the reference app's rich editor (EditTextCaption):
 * formatting is applied in the field itself, no marks in the text. With
 * text selected, the emoji button turns into the format button (pencil,
 * ChatActivityEnterViewAnimatedIconView.setFormatMode) and opens the
 * formatting menu (ChatActivity.fillActionModeMenu:28480-28527).
 */

/** The formatting menu's items, in the reference order (ChatActivity.java:28488-28526). */
enum class FormatAction { Quote, Spoiler, Bold, Italic, Mono, Strike, Underline, Link, Date, Regular }

/**
 * The format menu (reference ItemOptions from MenuToItemOptions, max 280 dp,
 * shown above the button — ChatActivityEnterView.toggleFormatOptions:13136-13158).
 * Labels are drawn in their own style (Bold in bold, Italic in italic, ...).
 */
@Composable
internal fun FormatMenu(expanded: Boolean, onDismiss: () -> Unit, onAction: (FormatAction) -> Unit) {
    DropdownMenu(expanded, onDismiss, modifier = Modifier.heightIn(max = 280.dp), offset = androidx.compose.ui.unit.DpOffset(0.dp, 0.dp)) {
        FormatMenuItems(onDismiss, onAction)
    }
}

/** The menu's items (also drawn alone for screenshots: popups are not in off-screen pictures). */
@Composable
fun FormatMenuItems(onDismiss: () -> Unit, onAction: (FormatAction) -> Unit) {
    Column {
        @Composable fun item(a: FormatAction, label: AnnotatedString) =
            DropdownMenuItem({ Text(label, fontSize = 16.sp, fontWeight = FontWeight.Normal) }, onClick = { onDismiss(); onAction(a) })
        fun s(text: String, style: SpanStyle = SpanStyle()) = buildAnnotatedString { withStyle(style) { append(text) } }
        item(FormatAction.Quote, s(t("인용", "Quote")))
        item(FormatAction.Spoiler, s(t("스포일러", "Spoiler")))
        item(FormatAction.Bold, s(t("굵게", "Bold"), SpanStyle(fontWeight = FontWeight.Medium)))
        item(FormatAction.Italic, s(t("기울임", "Italic"), SpanStyle(fontStyle = FontStyle.Italic)))
        item(FormatAction.Mono, s(t("고정폭", "Mono"), SpanStyle(fontFamily = FontFamily.Monospace)))
        item(FormatAction.Strike, s(t("취소선", "Strikethrough"), SpanStyle(textDecoration = TextDecoration.LineThrough)))
        item(FormatAction.Underline, s(t("밑줄", "Underline"), SpanStyle(textDecoration = TextDecoration.Underline)))
        item(FormatAction.Link, s(t("링크 만들기", "Create Link")))
        item(FormatAction.Date, s(t("날짜", "Date")))
        item(FormatAction.Regular, s(t("서식 없음", "Regular")))
    }
}

/** The field's text with its formatting, and what typing does to it. */
class RichFieldState(initial: Rich) {
    var value by mutableStateOf(TextFieldValue(initial.text, TextRange(initial.text.length)))
    var spans by mutableStateOf(initial.spans)
    val rich: Rich get() = Rich(value.text, spans)

    /** The new field value: ranges move with the edit (RichText.adjust). */
    fun change(v: TextFieldValue) {
        if (v.text != value.text) spans = RichText.adjust(value.text, v.text, spans)
        value = v
    }

    /** Replaces everything (sent, cleared, a draft or a message to edit). */
    fun set(r: Rich, cursor: Int = r.text.length) {
        value = TextFieldValue(r.text, TextRange(cursor.coerceIn(0, r.text.length)))
        spans = r.spans
    }

    /** A menu action over the selection (EditTextCaption.performMenuAction). */
    fun apply(a: FormatAction, url: String? = null, unix: Long? = null) {
        val s = value.selection.min; val e = value.selection.max
        val r = rich
        val out = when (a) {
            FormatAction.Bold -> RichText.addStyle(r, EK.BOLD, s, e)
            FormatAction.Italic -> RichText.addStyle(r, EK.ITALIC, s, e)
            FormatAction.Mono -> RichText.addStyle(r, EK.CODE, s, e)
            FormatAction.Strike -> RichText.addStyle(r, EK.STRIKE, s, e)
            FormatAction.Underline -> RichText.addStyle(r, EK.UNDERLINE, s, e)
            FormatAction.Spoiler -> RichText.addStyle(r, EK.SPOILER, s, e)
            FormatAction.Regular -> RichText.regular(r, s, e)
            FormatAction.Link -> url?.let { RichText.addLink(r, it, s, e) } ?: r
            FormatAction.Date -> unix?.let { RichText.addDate(r, it, s, e) } ?: r
            FormatAction.Quote -> {
                val (q, cursor) = RichText.quote(r, s, e)
                set(q, cursor); return
            }
        }
        spans = out.spans
    }

    /** The selection, with its formatting, for the in-app clipboard. */
    fun selectionRich(): Rich {
        val s = value.selection.min; val e = value.selection.max
        return Rich(value.text.substring(s, e), spans.mapNotNull { sp ->
            val a = maxOf(sp.start, s); val b = minOf(sp.end, e)
            if (a < b) sp.copy(start = a - s, end = b - s) else null
        })
    }
}

/** Colours of the editor's formatting (reference chat_messageLinkIn, quote = chat_inQuote family). */
internal class EditorInk(val text: Color, val link: Color, val quote: Color)

@Composable
internal fun editorInk(text: Color): EditorInk {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.4f
    // ThemeColors.java:360 chat_messageLinkIn 2678b6 / night.attheme:215 79c4fc; quote = the field's accent (EditTextEffects.quoteColor).
    return EditorInk(text, if (dark) Color(0xFF79C4FC) else Color(0xFF2678B6), if (dark) Color(0xFF79C4FC) else Color(0xFF459BD8))
}

/**
 * The field's text as drawn: styles applied, quotes 16 sp with their margin
 * (QuoteSpan.QuoteStyleSpan: edit size 16, leading margin 8 + the 3 dp line),
 * spoilers hidden (their text clear; particles drawn over) unless the
 * selection is in one (EditTextEffects.checkSpoilerTimeout).
 */
internal fun editorText(text: String, spans: List<RSpan>, ink: EditorInk, selection: TextRange): AnnotatedString = buildAnnotatedString {
    // A quote is its own paragraph (for its margin); the new lines on its edges would add empty
    // lines next to a paragraph break, so they are drawn as zero-width spaces (same offsets).
    val chars = text.toCharArray()
    for (q in spans) if (q.kind in EK.QUOTES) {
        val ps = text.lastIndexOf('\n', q.start - 1).let { if (it < 0) 0 else it + 1 }
        val pe = text.indexOf('\n', (q.end - 1).coerceAtLeast(0)).let { if (it < 0) text.length else it }
        if (ps > 0 && chars[ps - 1] == '\n') chars[ps - 1] = '\u200B'
        if (pe < chars.size && chars[pe] == '\n') chars[pe] = '\u200B'
    }
    append(String(chars))
    val n = text.length
    for (sp in spans) {
        val s = sp.start.coerceIn(0, n); val e = sp.end.coerceIn(0, n)
        if (s >= e) continue
        when (sp.kind) {
            EK.BOLD -> addStyle(SpanStyle(fontWeight = FontWeight.Medium), s, e)
            EK.ITALIC -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), s, e)
            EK.UNDERLINE -> addStyle(SpanStyle(textDecoration = TextDecoration.Underline), s, e)
            EK.STRIKE -> addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), s, e)
            EK.CODE, EK.PRE -> addStyle(SpanStyle(fontFamily = FontFamily.Monospace), s, e)
            EK.LINK, EK.DATE, EK.MENTION_NAME -> addStyle(SpanStyle(color = ink.link), s, e)
            EK.SPOILER -> if (!(selection.min < e && selection.max > s) && !(selection.collapsed && selection.min in s..e))
                addStyle(SpanStyle(color = Color.Transparent), s, e)
            in EK.QUOTES -> {
                // ParagraphStyle must cover whole paragraphs: the quote's lines.
                val ps = text.lastIndexOf('\n', s - 1).let { if (it < 0) 0 else it + 1 }
                val pe = text.indexOf('\n', e - 1).let { if (it < 0) n else it }
                addStyle(SpanStyle(fontSize = 16.sp), s, e)
                if (ps < pe) addStyle(ParagraphStyle(textIndent = TextIndent(11.sp, 11.sp)), ps, (pe + 1).coerceAtMost(n))
            }
        }
    }
}

/** The four corners as the reference draws them: [l] left, [r] right (QuoteSpan.java:376-399). */
private fun roundRect(rect: Rect, l: Float, r: Float) = RoundRect(rect, CornerRadius(l), CornerRadius(r), CornerRadius(r), CornerRadius(l))

/** Rows [s, e) cover in [layout]: one rectangle per line. */
internal fun lineBoxes(layout: TextLayoutResult, s: Int, e: Int): List<Rect> {
    val n = layout.layoutInput.text.length
    if (s >= e || n == 0) return emptyList()
    val a = s.coerceIn(0, n); val b = e.coerceIn(0, n)
    val first = layout.getLineForOffset(a); val last = layout.getLineForOffset((b - 1).coerceAtLeast(a))
    return (first..last).map { line ->
        val left = if (line == first) layout.getHorizontalPosition(a, true) else layout.getLineLeft(line)
        val right = if (line == last) layout.getHorizontalPosition(b, true).let { if (it <= left) layout.getLineRight(line) else it } else layout.getLineRight(line)
        Rect(minOf(left, right), layout.getLineTop(line), maxOf(left, right), layout.getLineBottom(line))
    }
}

/**
 * The editor (reference EditTextCaption in ChatActivityEnterView): a
 * BasicTextField showing [state]'s formatting. Quotes get their background
 * (the quote colour at 0x1e), 3 dp line with 4 dp left corners, 4 dp right
 * corners and the quote mark at the top right (QuoteSpan.java:369-418); a
 * quote taller than 3 lines shows the collapse button (QuoteSpan.COLLAPSE_LINES,
 * hasButton) that makes it an expandable quote. Spoilers show particles.
 * Ctrl+C / Ctrl+X keep the formatting for pasting inside the app.
 */
@Composable
internal fun RichTextField(
    state: RichFieldState, onChange: (TextFieldValue) -> Unit, textStyle: TextStyle, cursorBrush: Brush, maxLines: Int,
    modifier: Modifier = Modifier, onKey: ((androidx.compose.ui.input.key.KeyEvent) -> Boolean)? = null,
) {
    val ink = editorInk(textStyle.color)
    val density = LocalDensity.current
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val spans = state.spans
    val sel = state.value.selection
    val transformation = remember(spans, ink, sel) {
        VisualTransformation { t -> TransformedText(editorText(t.text, spans, ink, sel), OffsetMapping.Identity) }
    }
    val quotes = spans.filter { it.kind in EK.QUOTES }
    val spoilers = spans.filter { it.kind == EK.SPOILER && !(sel.min < it.end && sel.max > it.start) }
    var frame by remember { mutableLongStateOf(0L) }
    if (spoilers.isNotEmpty()) LaunchedEffect(Unit) { while (true) withFrameMillis { frame = it } }
    Box(modifier) {
        BasicTextField(
            state.value, { v -> onChange(v) },
            textStyle = textStyle, cursorBrush = cursorBrush, maxLines = maxLines,
            visualTransformation = transformation,
            onTextLayout = { layout = it },
            modifier = Modifier.fillMaxWidth()
                .onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && (e.isCtrlPressed || e.isMetaPressed) && (e.key == Key.C || e.key == Key.X) && !state.value.selection.collapsed)
                        RichClipboard.last = state.selectionRich()
                    onKey?.invoke(e) ?: false
                }
                .drawBehind {
                    val l = layout ?: return@drawBehind
                    for (q in quotes) {
                        val boxes = lineBoxes(l, q.start, q.end)
                        if (boxes.isEmpty()) continue
                        val top = boxes.first().top + 1.dp.toPx(); val bottom = boxes.last().bottom - 1.dp.toPx()
                        drawPath(Path().apply { addRoundRect(roundRect(Rect(0f, top, size.width, bottom), 0f, 4.dp.toPx())) }, ink.quote.copy(alpha = 0x1e / 255f))
                        drawPath(Path().apply { addRoundRect(roundRect(Rect(0f, top, 3.dp.toPx(), bottom), 4.dp.toPx(), 0f)) }, ink.quote)
                    }
                }
                .drawWithContent {
                    drawContent()
                    val l = layout ?: return@drawWithContent
                    for (sp in spoilers) for (b in lineBoxes(l, sp.start, sp.end)) drawSpoiler(b, ink.text, frame, sp.start)
                },
        )
        // The quote mark top right and, past 3 lines, the collapse button.
        val l = layout
        if (l != null) for (q in quotes) {
            val boxes = lineBoxes(l, q.start, q.end)
            if (boxes.isEmpty()) continue
            val topPx = boxes.first().top
            val bottomPx = boxes.last().bottom
            Icon(Icons.Rounded.FormatQuote, null, tint = ink.quote, modifier = Modifier.align(Alignment.TopEnd)
                .offset { IntOffset(-4.dp.roundToPx(), (topPx + 2.dp.toPx()).roundToInt()) }.size(14.dp))
            val lines = l.getLineForOffset((q.end - 1).coerceAtLeast(q.start)) - l.getLineForOffset(q.start) + 1
            if (lines > QUOTE_COLLAPSE_LINES) Box(
                Modifier.align(Alignment.TopEnd).offset { IntOffset(-3.dp.roundToPx(), (bottomPx - with(density) { 22.dp.toPx() }).roundToInt()) }
                    .size(22.dp).clip(RoundedCornerShape(11.dp)).background(ink.quote.copy(alpha = 0.15f))
                    .clickable { state.spans = RichText.toggleCollapse(state.rich, q).spans },
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (q.kind == EK.QUOTE_EXPANDABLE) Icons.Rounded.UnfoldMore else Icons.Rounded.UnfoldLess,
                    if (q.kind == EK.QUOTE_EXPANDABLE) t("펼치기", "Expand") else t("접기", "Collapse"), tint = ink.quote, modifier = Modifier.size(14.dp))
            }
        }
    }
}

/** Lines a quote shows before it can collapse (QuoteSpan.COLLAPSE_LINES = 3, QuoteSpan.java:52). */
const val QUOTE_COLLAPSE_LINES = 3

/**
 * Spoiler particles over [box] (an approximation of the reference
 * SpoilerEffect, drawn without its art): 10 particles per 6 dp of width,
 * at most 100 (SpoilerEffect.java:113-133, 173), three alphas 0.3 / 0.6 /
 * 1.0, 1.4 dp dots living 1–3 s and drifting 4–10 dp/s, inset 2.5 dp from
 * the top and bottom (VERTICAL_PADDING_DP).
 */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSpoiler(box: Rect, color: Color, timeMs: Long, seed: Int) {
    val inset = 2.5.dp.toPx()
    val r = Rect(box.left, box.top + inset, box.right, (box.bottom - inset).coerceAtLeast(box.top + inset + 1f))
    val count = ((r.width / 6.dp.toPx()).toInt() * 10).coerceIn(10, 100)
    val alphas = floatArrayOf(0.3f, 0.6f, 1.0f)
    val stroke = 1.4.dp.toPx()
    val rnd = java.util.Random((seed * 7919L) xor box.top.toLong() * 31 xor box.left.toLong())
    for (i in 0 until count) {
        val life = 1000 + rnd.nextInt(2000)
        val phase = rnd.nextInt(life)
        val x0 = rnd.nextFloat(); val y0 = rnd.nextFloat()
        val angle = rnd.nextFloat() * 6.2832f
        val speed = (4f + rnd.nextFloat() * 6f) * density
        val a = alphas[rnd.nextInt(3)]
        val age = ((timeMs + phase) % life) / 1000f
        val x = r.left + x0 * r.width + kotlin.math.cos(angle) * speed * age
        val y = r.top + y0 * r.height + kotlin.math.sin(angle) * speed * age
        if (x < r.left || x > r.right || y < r.top || y > r.bottom) continue
        // Fade in and out over the particle's life.
        val f = (age * 1000f / life).let { p -> 1f - kotlin.math.abs(p * 2f - 1f) }
        drawCircle(color.copy(alpha = color.alpha * a * (0.4f + 0.6f * f)), stroke / 2f, Offset(x, y))
    }
}

// --- old markup (APP_PROTOCOL.md 1.1): still read, and typed into captions ---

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

// --- dialogs ---------------------------------------------------------------

/**
 * The reference "Create Link" dialog (EditTextCaption.makeSelectedUrl /
 * showInputDialog:316-500): title Create Link, a URL field starting with
 * "http://", a Paste button, OK and Cancel.
 */
@Composable
internal fun LinkDialog(text: String, onClose: () -> Unit, onLink: (String) -> Unit) {
    var url by remember { mutableStateOf("http://") }
    val clip = LocalClipboardManager.current
    val ok = cleanUrl(url)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(t("링크 만들기", "Create Link")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text, style = MaterialTheme.typography.bodyMedium, color = extra.muted, maxLines = 2)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(url, { url = it.take(2048) }, placeholder = { Text("URL") }, label = { Text("URL") }, singleLine = true,
                        shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f))
                    TextButton(onClick = { clip.getText()?.text?.trim()?.let { url = it.take(2048) } }) { Text(t("붙여넣기", "Paste")) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { ok?.let(onLink) }, enabled = ok != null) { Text(t("확인", "OK")) } },
        dismissButton = { TextButton(onClick = onClose) { Text(t("취소", "Cancel")) } },
    )
}

/** A link whose text hides its address: show the address and ask first (reference OpenUrlTitle / OpenUrlAlert2). */
@Composable
internal fun OpenLinkDialog(url: String, onClose: () -> Unit, onOpen: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(t("링크 열기", "Open Link")) },
        text = { Text(t("$url 을(를) 열까요?", "Do you want to open $url?"), style = MaterialTheme.typography.bodyMedium) },
        confirmButton = { TextButton(onClick = onOpen) { Text(t("열기", "Open")) } },
        dismissButton = { TextButton(onClick = onClose) { Text(t("취소", "Cancel")) } },
    )
}

/**
 * The reference "Add Date" sheet (AlertsCreator.createFormattedDatePickerDialog:5294-5500):
 * day, month (ten years either way), hour and minute; the button shows the
 * moment chosen ("Today, 15:30" / "Mar 3, 15:30" / "Mar 3 2027, 15:30",
 * getFormatterScheduleSend 9-11). Past dates are allowed.
 */
@Composable
internal fun DateDialog(onClose: () -> Unit, onPick: (Long) -> Unit) {
    val zone = ZoneId.systemDefault()
    var at by remember { mutableStateOf(LocalDateTime.now(zone).withSecond(0).withNano(0)) }
    val now = LocalDateTime.now(zone)
    val ko = app.tree.shared.Strings.lang == app.tree.shared.Lang.KO
    val hm = "%02d:%02d".format(at.hour, at.minute)
    val label = when {
        at.toLocalDate() == now.toLocalDate() -> t("오늘, $hm", "Today, $hm")
        at.year == now.year -> if (ko) "${at.monthValue}월 ${at.dayOfMonth}일, $hm" else java.time.format.DateTimeFormatter.ofPattern("MMM d", java.util.Locale.US).format(at) + ", $hm"
        else -> if (ko) "${at.year}년 ${at.monthValue}월 ${at.dayOfMonth}일, $hm" else java.time.format.DateTimeFormatter.ofPattern("MMM d yyyy", java.util.Locale.US).format(at) + ", $hm"
    }
    fun set(v: LocalDateTime) { if (!v.isBefore(now.minusYears(10)) && !v.isAfter(now.plusYears(10))) at = v }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(t("날짜 넣기", "Add Date"), fontSize = 20.sp) },
        text = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Stepper(at.dayOfMonth.toString(), { set(at.plusDays(1)) }, { set(at.minusDays(1)) })
                Stepper(if (ko) (if (at.year == now.year) "${at.monthValue}월" else "${at.year}년 ${at.monthValue}월")
                    else java.time.format.DateTimeFormatter.ofPattern(if (at.year == now.year) "MMMM" else "MMM yyyy", java.util.Locale.US).format(at),
                    { set(at.plusMonths(1)) }, { set(at.minusMonths(1)) })
                Stepper("%02d".format(at.hour), { set(at.plusHours(1)) }, { set(at.minusHours(1)) })
                Stepper("%02d".format(at.minute), { set(at.plusMinutes(1)) }, { set(at.minusMinutes(1)) })
            }
        },
        confirmButton = { TextButton(onClick = { onPick(at.atZone(zone).toEpochSecond()) }) { Text(label, fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = onClose) { Text(t("취소", "Cancel")) } },
    )
}

@Composable
private fun Stepper(value: String, up: () -> Unit, down: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.KeyboardArrowUp, null, modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = up).padding(4.dp))
        Text(value, fontSize = 18.sp, modifier = Modifier.padding(vertical = 6.dp))
        Icon(Icons.Rounded.KeyboardArrowDown, null, modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = down).padding(4.dp))
    }
}

/**
 * The emoji button's icon, or the format pencil while text is selected:
 * the two cross-fade, scaling 0.4 ⇄ 1 (ChatActivityEnterViewAnimatedIconView.onDraw:111-145, msg_edit).
 */
@Composable
internal fun FormatButtonIcon(format: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color) {
    val p by androidx.compose.animation.core.animateFloatAsState(if (format) 1f else 0f)
    Box(contentAlignment = Alignment.Center) {
        if (p < 1f) Icon(icon, t("이모지와 스티커", "Emoji and stickers"), tint = tint, modifier = Modifier.size(26.dp)
            .graphicsLayer { val sc = 0.4f + 0.6f * (1f - p); scaleX = sc; scaleY = sc; alpha = 1f - p })
        if (p > 0f) Icon(Icons.Rounded.Edit, t("서식", "Formatting"), tint = tint, modifier = Modifier.size(24.dp)
            .graphicsLayer { val sc = 0.4f + 0.6f * p; scaleX = sc; scaleY = sc; alpha = p })
    }
}

/**
 * A rich text box for dialogs (editing a message, a caption): the field
 * with the format button that shows while text is selected, the same menu
 * and dialogs as the composer.
 */
@Composable
internal fun RichInputBox(state: RichFieldState, formatting: Boolean, placeholder: String? = null, maxLines: Int = 12, limit: Int = Int.MAX_VALUE) {
    var menu by remember { mutableStateOf(false) }
    var linking by remember { mutableStateOf<TextRange?>(null) }
    var dating by remember { mutableStateOf<TextRange?>(null) }
    val formatMode = formatting && !state.value.selection.collapsed
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(start = 4.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).clickable(enabled = formatMode) { menu = !menu }, contentAlignment = Alignment.Center) {
            if (formatMode) FormatButtonIcon(true, Icons.Rounded.Edit, extra.muted)
            FormatMenu(menu && formatMode, { menu = false }) { a ->
                when (a) {
                    FormatAction.Link -> linking = state.value.selection
                    FormatAction.Date -> dating = state.value.selection
                    else -> state.apply(a)
                }
            }
        }
        Box(Modifier.weight(1f)) {
            if (placeholder != null && state.value.text.isEmpty()) Text(placeholder, color = extra.muted, style = MaterialTheme.typography.bodyLarge)
            RichTextField(state, { if (it.text.length <= limit) state.change(it) }, MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary), maxLines = maxLines)
        }
    }
    linking?.let { sel -> LinkDialog(state.value.text.substring(sel.min, sel.max.coerceAtMost(state.value.text.length)), onClose = { linking = null }) { url -> linking = null; state.value = state.value.copy(selection = sel); state.apply(FormatAction.Link, url = url) } }
    dating?.let { sel -> DateDialog(onClose = { dating = null }) { unix -> dating = null; state.value = state.value.copy(selection = sel); state.apply(FormatAction.Date, unix = unix) } }
}

/**
 * Editing a sent text keeps its formatting: the field opens with the
 * message's entities, the format button works as in the composer, and
 * Save sends the new text with its entities (RichText.prepare/entities).
 */
@Composable
internal fun RichEditDialog(initial: Rich, formatting: Boolean, onClose: () -> Unit, onSave: (Rich) -> Unit) {
    val state = remember { RichFieldState(initial) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(t("메시지 수정", "Edit Message")) },
        text = { RichInputBox(state, formatting) },
        confirmButton = {
            TextButton(onClick = { onSave(RichText.prepare(state.rich, markdown = formatting)) }, enabled = state.value.text.isNotBlank()) {
                Text(t("저장", "Save"), fontWeight = FontWeight.Medium)
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(t("취소", "Cancel")) } },
    )
}

/**
 * The composer's field alone, for screenshots: the glass island with the
 * format button and [r] in the editor, [selection] selected, the format
 * menu open when [menu].
 */
@Composable
fun RichEditorPreview(r: Rich, selection: TextRange, menu: Boolean) {
    val g = glass()
    val state = remember(r, selection) { RichFieldState(r).also { it.value = it.value.copy(selection = selection) } }
    Column {
        if (menu) Box(Modifier.padding(start = 9.dp, bottom = 4.dp).width(200.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(vertical = 8.dp)) {
            FormatMenuItems({}) {}
        }
        Column(Modifier.fillMaxWidth().padding(start = 7.dp, end = 7.dp, top = 4.dp, bottom = 9.dp).glassIsland(g)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.Bottom) {
                Box(Modifier.padding(start = 2.dp).size(44.dp), contentAlignment = Alignment.Center) {
                    FormatButtonIcon(!selection.collapsed, androidx.compose.material.icons.Icons.Outlined.EmojiEmotions, g.icon)
                }
                Box(Modifier.weight(1f).padding(start = 6.dp, end = 12.dp, top = 9.dp, bottom = 11.5.dp)) {
                    RichTextField(state, { state.change(it) }, MaterialTheme.typography.bodyLarge.copy(color = g.input, fontSize = 18.sp),
                        androidx.compose.ui.graphics.SolidColor(g.cursor), maxLines = 12)
                }
            }
        }
    }
}
