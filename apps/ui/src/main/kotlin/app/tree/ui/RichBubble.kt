package app.tree.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uniffi.tree_ffi.TextEntity

/*
 * A formatted message in its bubble, from its entities (reference
 * MessageObject.addEntitiesToText + ChatMessageCell text blocks): the text
 * split into blocks — plain text, quotes (QuoteSpan, expandable ones
 * collapsed to 3 lines), code blocks (pre: language header, copy button) —
 * each drawn with its inline styles, links, code, dates and spoilers.
 */

/** Colours for formatted text in one bubble (ThemeColors.java / night.attheme values). */
internal class RichInk(
    val text: Color, val link: Color, val quoteLine: Color, val codeLine: Color, val codeBackground: Color, val dark: Boolean, val mine: Boolean,
)

@Composable
internal fun richInk(mine: Boolean, text: Color, quoteLine: Color): RichInk {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.4f
    // chat_messageLinkIn/Out: ThemeColors.java:360-361 (2678b6 both), night.attheme:215 (79c4fc) / :278 (aedfff).
    val link = if (mine) (if (dark) Color(0xFFAEDFFF) else Color(0xFF2678B6)) else (if (dark) Color(0xFF79C4FC) else Color(0xFF2678B6))
    // ReplyMessageLine.check TYPE_CODE (ReplyMessageLine.java:455-470): theirs chat_inCodeBackground
    // (ThemeColors.java:880 6F889E / night.attheme:509 ffffff), mine chat_outReplyLine; background the line
    // at 12 % (night) / 10 % (day); mine at night chat_outCodeBackground (night.attheme:508 333442ca, ChatMessageCell.java:14172).
    val codeLine = if (mine) extra.replyMineLine else (if (dark) Color.White else Color(0xFF6F889E))
    val codeBg = if (mine && dark) Color(0x333442CA) else codeLine.copy(alpha = if (dark) 0.12f else 0.10f)
    return RichInk(text, link, quoteLine, codeLine, codeBg, dark, mine)
}

/** What a tap on formatted text does (the bubble decides: open, ask, copy, send a command). */
internal class RichActions(
    val openUrl: (url: String, hidden: Boolean) -> Unit,
    val copy: (text: String, notice: String) -> Unit,
    val command: ((String) -> Unit)? = null,
)

private sealed interface Block { val s: Int; val e: Int }
private data class PlainBlock(override val s: Int, override val e: Int) : Block
private data class QuoteBlock(override val s: Int, override val e: Int, val expandable: Boolean) : Block
private data class CodeBlock(override val s: Int, override val e: Int, val language: String?) : Block

/** Quotes, then code blocks outside quotes; plain text between, without the new lines that separate blocks. */
private fun blocks(text: String, spans: List<RSpan>): List<Block> {
    val n = text.length
    val quotes = spans.filter { it.kind in EK.QUOTES }.sortedBy { it.start }
    val pres = spans.filter { it.kind == EK.PRE && quotes.none { q -> it.inside(q) } }.sortedBy { it.start }
    val special = (quotes.map { QuoteBlock(it.start, it.end, it.kind == EK.QUOTE_EXPANDABLE) } + pres.map { CodeBlock(it.start, it.end, it.language) })
        .sortedBy { it.s }
    val out = mutableListOf<Block>()
    var at = 0
    for (b in special) {
        if (b.s < at) continue
        var ps = at; var pe = b.s
        if (pe > ps && text[pe - 1] == '\n') pe--
        if (out.isNotEmpty() && out.last() !is PlainBlock && ps < pe && text[ps] == '\n') ps++
        if (ps < pe) out.add(PlainBlock(ps, pe))
        out.add(b)
        at = b.e
    }
    var ps = at
    if (out.isNotEmpty() && ps < n && text[ps] == '\n') ps++
    if (ps < n || out.isEmpty()) out.add(PlainBlock(ps, n))
    return out
}

/**
 * The inline formatting of text[s, e) (reference MessageObject.addEntitiesToText:8340-8600):
 * bold (Medium), italic, underline, strikethrough; code in monospace one
 * size smaller (URLSpanMono, fontSize - 1), tap copies; links in the link
 * colour, not underlined (URLSpanNoUnderline/URLSpanReplacement); a date
 * as its formatted text when it has a format (FormattedDateSpan); mentions,
 * hashtags, cashtags and commands in the link colour; spoilers clear until
 * revealed.
 */
internal fun inlineText(
    text: String, s: Int, e: Int, spans: List<RSpan>, ink: RichInk, link: Color, revealed: Boolean, actions: RichActions?,
    onDate: (RSpan) -> Unit, codeSize: Float = 15f,
): AnnotatedString {
    val local = spans.mapNotNull { sp ->
        val a = maxOf(sp.start, s); val b = minOf(sp.end, e)
        if (a < b && sp.kind !in EK.QUOTES && sp.kind != EK.PRE) sp.copy(start = a - s, end = b - s) else if (a < b && sp.kind == EK.PRE) sp.copy(kind = EK.CODE, start = a - s, end = b - s) else null
    }
    val raw = text.substring(s, e)
    // Dates with a format show their formatted text instead (FormattedDateSpan.rebuildFormatedDateEntities).
    val dates = local.filter { it.kind == EK.DATE && !it.dateFormat.isNullOrEmpty() && it.unix != null }.sortedBy { it.start }
    val reps = dates.mapNotNull { d -> RichText.formatDate(d.unix!!, d.dateFormat)?.let { d to it } }
    fun map(o: Int, end: Boolean): Int {
        var shift = 0
        for ((d, str) in reps) {
            if (o >= d.end) shift += str.length - d.length
            else if (o > d.start) return d.start + shift + if (end) str.length else 0
        }
        return o + shift
    }
    return buildAnnotatedString {
        var at = 0
        for ((d, str) in reps) { append(raw.substring(at, d.start)); append(str); at = d.end }
        append(raw.substring(at))
        val len = length
        for (sp in local) {
            val a = map(sp.start, false).coerceIn(0, len); val b = map(sp.end, true).coerceIn(0, len)
            if (a >= b) continue
            val value = raw.substring(sp.start, sp.end)
            fun clickable(tag: String, style: SpanStyle, act: () -> Unit) =
                addLink(LinkAnnotation.Clickable(tag, TextLinkStyles(style), LinkInteractionListener { act() }), a, b)
            when (sp.kind) {
                EK.BOLD -> addStyle(SpanStyle(fontWeight = FontWeight.Medium), a, b)
                EK.ITALIC -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), a, b)
                EK.UNDERLINE -> addStyle(SpanStyle(textDecoration = TextDecoration.Underline), a, b)
                EK.STRIKE -> addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), a, b)
                EK.SPOILER -> if (!revealed) addStyle(SpanStyle(color = Color.Transparent), a, b)
                EK.CODE -> {
                    val st = SpanStyle(fontFamily = FontFamily.Monospace, fontSize = codeSize.sp)
                    if (actions != null) clickable("code", st) { actions.copy(value, t("복사했어요", "Text copied to clipboard")) } else addStyle(st, a, b)
                }
                EK.LINK -> if (actions != null) clickable("link", SpanStyle(color = link)) { actions.openUrl(sp.url ?: "", sp.url != value) } else addStyle(SpanStyle(color = link), a, b)
                EK.URL -> {
                    val url = if ("://" in value) value else "http://$value"   // MessageObject.java:8526
                    if (actions != null) clickable("url", SpanStyle(color = link)) { actions.openUrl(url, false) } else addStyle(SpanStyle(color = link), a, b)
                }
                EK.EMAIL -> if (actions != null) clickable("mail", SpanStyle(color = link)) { actions.openUrl("mailto:$value", false) } else addStyle(SpanStyle(color = link), a, b)
                EK.PHONE -> if (actions != null) clickable("tel", SpanStyle(color = link)) { actions.openUrl("tel:" + value.filter { it.isDigit() || it == '+' }, false) } else addStyle(SpanStyle(color = link), a, b)
                EK.COMMAND -> {
                    val cmd = actions?.command
                    if (cmd != null) clickable("cmd", SpanStyle(color = link)) { cmd(value) } else addStyle(SpanStyle(color = link), a, b)
                }
                EK.MENTION, EK.HASHTAG, EK.CASHTAG, EK.MENTION_NAME -> addStyle(SpanStyle(color = link), a, b)
                EK.DATE -> if (actions != null) clickable("date", SpanStyle(color = link)) { onDate(sp) } else addStyle(SpanStyle(color = link), a, b)
            }
        }
    }
}

/** Spoiler ranges of an inline text, in its own offsets (for drawing particles). */
private fun spoilerRanges(spans: List<RSpan>, s: Int, e: Int): List<IntRange> = spans.filter { it.kind == EK.SPOILER }.mapNotNull { sp ->
    val a = maxOf(sp.start, s); val b = minOf(sp.end, e)
    if (a < b) (a - s) until (b - s) else null
}

/** A text with spoiler particles drawn over its hidden ranges. */
@Composable
private fun SpoilerText(
    text: AnnotatedString, spoilers: List<IntRange>, revealed: Boolean, color: Color, modifier: Modifier = Modifier,
    fontSize: androidx.compose.ui.unit.TextUnit = androidx.compose.ui.unit.TextUnit.Unspecified,
    lineHeight: androidx.compose.ui.unit.TextUnit = androidx.compose.ui.unit.TextUnit.Unspecified,
    style: androidx.compose.ui.text.TextStyle = TgText.message, maxLines: Int = Int.MAX_VALUE, fontFamily: FontFamily? = null,
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var frame by remember { mutableLongStateOf(0L) }
    val draw = spoilers.isNotEmpty() && !revealed
    if (draw) LaunchedEffect(Unit) { while (true) withFrameMillis { frame = it } }
    Text(
        text, color = color, style = style, fontSize = fontSize, lineHeight = lineHeight, maxLines = maxLines, overflow = TextOverflow.Clip, fontFamily = fontFamily,
        onTextLayout = { layout = it },
        modifier = modifier.drawWithContent {
            drawContent()
            val l = layout ?: return@drawWithContent
            if (draw) for (r in spoilers) for (b in lineBoxes(l, r.first, r.last + 1)) drawSpoiler(b, color, frame, r.first)
        },
    )
}

/**
 * The formatted message body: its blocks in order; the last plain block
 * keeps room for the time at its end (as TextWithMeta), else the time goes
 * under the last block. [reserve]: an invisible copy of the time text.
 */
@Composable
internal fun RichMessageBody(
    text: String, entities: List<TextEntity>, ink: RichInk, revealed: Boolean, actions: RichActions,
    reserve: String, meta: @Composable (Modifier) -> Unit,
) {
    val spans = remember(text, entities) { val e = entities.toSpans(); e + RichText.detected(text, e) }
    val list = remember(text, spans) { blocks(text, spans) }
    var dateMenu by remember { mutableStateOf<RSpan?>(null) }
    Box {
        Column {
            list.forEachIndexed { i, b ->
                val last = i == list.lastIndex
                when (b) {
                    is PlainBlock -> {
                        val body = inlineText(text, b.s, b.e, spans, ink, ink.link, revealed, actions, { dateMenu = it })
                        val shown = if (last) buildAnnotatedString {
                            append(body)
                            withStyle(SpanStyle(color = Color.Transparent, fontSize = 12.sp)) { append("  $reserve") }
                        } else body
                        if (last) Box {
                            SpoilerText(shown, spoilerRanges(spans, b.s, b.e), revealed, ink.text)
                            meta(Modifier.align(Alignment.BottomEnd))
                        } else SpoilerText(shown, spoilerRanges(spans, b.s, b.e), revealed, ink.text)
                    }
                    is QuoteBlock -> {
                        QuoteBox(text, b, spans, ink, revealed, actions, whole = list.size == 1, first = i == 0) { dateMenu = it }
                        if (last) meta(Modifier.align(Alignment.End))
                    }
                    is CodeBlock -> {
                        CodeBox(text.substring(b.s, b.e), b.language, ink, actions, first = i == 0)
                        if (last) meta(Modifier.align(Alignment.End))
                    }
                }
            }
        }
        dateMenu?.let { d ->
            // The date's menu (ChatActivity.didLongPressFormattedDate:45363-45440): the full date, Copy Date.
            val full = RichText.formatDate(d.unix ?: 0, d.dateFormat, full = true) ?: ""
            DropdownMenu(true, { dateMenu = null }) {
                Text(full, style = MaterialTheme.typography.labelLarge, color = ink.link, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                DropdownMenuItem({ Text(t("날짜 복사", "Copy Date")) }, leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) }, onClick = {
                    dateMenu = null; actions.copy(full, t("날짜를 복사했어요", "Date copied to clipboard"))
                })
            }
        }
    }
}

/**
 * A quote block (QUOTE_SPEC §2, ChatMessageCell.java:14083-14156): background
 * the line colour at 10 % (12 % in my bubble at night), corners 5, 3 dp
 * line, 14 sp text (fontSize - 2, QuoteStyleSpan), the quote mark top right;
 * links inside take the quote colour in others' bubbles. An expandable quote
 * shows 3 lines and an arrow; a tap opens or closes it.
 */
@Composable
private fun QuoteBox(text: String, b: QuoteBlock, spans: List<RSpan>, ink: RichInk, revealed: Boolean, actions: RichActions, whole: Boolean, first: Boolean, onDate: (RSpan) -> Unit) {
    var expanded by remember(b) { mutableStateOf(false) }
    var tall by remember(b) { mutableStateOf(false) }
    val line = ink.quoteLine
    val link = if (ink.mine) ink.link else line
    val body = inlineText(text, b.s, b.e, spans, ink, link, revealed, actions, onDate, codeSize = 13f)
    val collapsible = b.expandable && tall
    Box(
        Modifier.padding(top = if (whole) 2.dp else if (first) 4.dp else 3.dp, bottom = if (whole) 2.dp else 4.dp)
            .clip(RoundedCornerShape(5.dp)).background(line.copy(alpha = if (ink.mine && ink.dark) 0.12f else 0.10f))
            .then(if (b.expandable) Modifier.clickable { if (tall || expanded) expanded = !expanded } else Modifier),
    ) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(line))
            Column {
                SpoilerTextMeasured(body, spoilerRanges(spans, b.s, b.e), revealed, ink.text, maxLines = if (b.expandable && !expanded) QUOTE_COLLAPSE_LINES else Int.MAX_VALUE,
                    modifier = Modifier.padding(start = 7.dp, end = 24.dp, top = 1.5.dp, bottom = 4.dp)) { _, overflow ->
                    if (overflow) tall = true
                }
            }
        }
        Icon(Icons.Rounded.FormatQuote, null, tint = line, modifier = Modifier.align(Alignment.TopEnd).padding(top = 3.dp, end = 3.dp).size(16.dp))
        // The arrow (ChatMessageCell.java:14129-14152): 16 dp at the bottom right, turned when open.
        if (collapsible) Icon(Icons.Rounded.KeyboardArrowDown, if (expanded) t("접기", "Collapse") else t("펼치기", "Expand"), tint = line,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 7.dp, bottom = 2.dp).size(16.dp).rotate(if (expanded) 180f else 0f))
    }
}

/** A [SpoilerText] at 14 sp that reports its line count and whether lines were cut. */
@Composable
private fun SpoilerTextMeasured(
    text: AnnotatedString, spoilers: List<IntRange>, revealed: Boolean, color: Color, maxLines: Int, modifier: Modifier, onLines: (Int, Boolean) -> Unit,
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var frame by remember { mutableLongStateOf(0L) }
    val draw = spoilers.isNotEmpty() && !revealed
    if (draw) LaunchedEffect(Unit) { while (true) withFrameMillis { frame = it } }
    Text(
        text, color = color, fontSize = 14.sp, lineHeight = 19.sp, maxLines = maxLines, overflow = TextOverflow.Clip,
        onTextLayout = { layout = it; onLines(it.lineCount, it.hasVisualOverflow) },
        modifier = modifier.drawWithContent {
            drawContent()
            val l = layout ?: return@drawWithContent
            if (draw) for (r in spoilers) for (bx in lineBoxes(l, r.first, r.last + 1)) drawSpoiler(bx, color, frame, r.first)
        },
    )
}

/** CodeHighlighting.getTextSizeDecrement (CodeHighlighting.java:46-50). */
private fun codeDecrement(length: Int) = when { length > 120 -> 5; length > 50 -> 3; else -> 2 }

/**
 * A code block (pre; ChatMessageCell.java:14167-14198, MessageObject.TextLayoutBlock.layoutCode):
 * background and 3 dp line of the code colours, corners 5; the language in
 * a header (Medium, fontSize - 1 - decrement/2, the line colour; header
 * height = text size × 1.714 + 4 dp, its background again at 80 % / 60 %
 * at night); the code in monospace at fontSize - decrement, coloured by
 * token (CodeHighlighting colours); 75 characters or more: a COPY CODE strip
 * of 38 dp at the bottom.
 */
@Composable
private fun CodeBox(code: String, language: String?, ink: RichInk, actions: RichActions, first: Boolean) {
    val dec = codeDecrement(code.length)
    val codeSize = 16 - dec
    val langSize = 16 - 1 - dec / 2
    val corner = RoundedCornerShape(topStart = 5.dp, topEnd = if (first) (17f / 3f * 2f).dp else 5.dp, bottomEnd = 5.dp, bottomStart = 5.dp)
    val copyButton = code.length >= 75   // MessageObject.java:1139
    Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().clip(corner).background(ink.codeBackground)) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(ink.codeLine))
            Column(Modifier.weight(1f)) {
                if (!language.isNullOrBlank()) Box(
                    Modifier.fillMaxWidth().height((langSize * 1.714f + 4).dp).background(ink.codeBackground.copy(alpha = ink.codeBackground.alpha * if (ink.dark) 0.60f else 0.80f)),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(capitalizeLanguage(language), color = ink.codeLine, fontSize = langSize.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 7.dp, end = 12.dp))
                }
                Text(
                    highlight(code, language, ink), color = ink.text, fontFamily = FontFamily.Monospace, fontSize = codeSize.sp, lineHeight = (codeSize * 1.35f).sp,
                    modifier = Modifier.padding(start = 7.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                )
                if (copyButton) {
                    Box(Modifier.fillMaxWidth().padding(start = 7.dp, end = 3.66.dp).height(1.dp).background(ink.codeBackground.copy(alpha = 0x26 / 255f)))
                    Row(
                        Modifier.fillMaxWidth().height(38.dp).clickable { actions.copy(code, t("코드를 복사했어요", "Code copied to clipboard")) },
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.ContentCopy, null, tint = ink.codeLine, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(t("코드 복사", "COPY CODE"), color = ink.codeLine, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/** MessageObject.TextLayoutBlock.capitalizeLanguage (MessageObject.java:1205-1280). */
internal fun capitalizeLanguage(lng: String): String {
    val l = lng.lowercase().replace(Regex("""\W|lang$"""), "")
    return when (l) {
        "js", "javascript" -> "JavaScript"
        "ts", "typescript" -> "TypeScript"
        "objc", "objectivec" -> "Objective-C"
        "md", "markdown" -> "Markdown"
        "rb", "ruby" -> "Ruby"
        "py", "python" -> "Python"
        "visual-basic" -> "Visual Basic"
        "vbnet" -> "VB.NET"
        "gdscript" -> "GDScript"
        "bbcode" -> "BBCode"
        "actionscript" -> "ActionScript"
        "autohotkey" -> "AutoHotKey"
        "cpp" -> "C++"
        "csharp", "cs" -> "C#"
        "fsharp" -> "F#"
        "aspnet" -> "ASP.NET"
        "http", "html", "css", "scss", "less", "asm", "nasm", "wasm", "xml", "yaml", "yml", "php", "json", "json5", "r", "ini", "glsl", "hlsl",
        "csv", "cobol", "jsx", "tsx", "tl", "sql", "qml", "sass", "matlab", "jsonp" -> lng.uppercase()
        "tl-b", "tlb" -> "TL-B"
        "func" -> "FunC"
        else -> lng.substring(0, 1).uppercase() + lng.substring(1).lowercase()
    }
}

/**
 * Code colours (CodeHighlighting.ColorSpan → Theme.key_code_*; ThemeColors.java:897-903,
 * night.attheme:507-516). The reference tokenizes with libprisma per language;
 * this is a small common tokenizer (comments, strings, numbers, keywords,
 * constants, function names, operators) — the grammar is approximate, the
 * colours are the reference's.
 */
private fun highlight(code: String, language: String?, ink: RichInk): AnnotatedString {
    if (language.isNullOrBlank()) return AnnotatedString(code)
    val d = ink.dark
    val keyword = if (d) Color(0xFFFF9380) else Color(0xFFE05356)
    val operator = if (d) Color(0x7FFFFFFF) else Color(0xFF4DBBFF)
    val constant = if (d) Color(0xFFFF9380) else Color(0xFF7F79F3)
    val string = if (d) Color(0xFF88E378) else Color(0xFF37C123)
    val number = if (d) Color(0xFF59DED7) else Color(0xFF327FE5)
    val comment = if (d) Color(0x7FFFFFFF) else Color(0x80000000)
    val function = if (d) Color(0xFFFF9380) else Color(0xFFF28C39)
    val hashComments = language.lowercase() in setOf("py", "python", "rb", "ruby", "sh", "bash", "shell", "yaml", "yml", "r", "perl", "toml", "ini", "dockerfile", "makefile")
    val token = Regex(
        (if (hashComments) """(#[^\n]*)""" else """(//[^\n]*|/\*[\s\S]*?\*/)""") +
            """|("(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*'|`(?:\\.|[^`\\])*`)""" +
            """|(\b0[xX][0-9a-fA-F_]+\b|\b\d[\d_]*(?:\.\d+)?(?:[eE][+-]?\d+)?\b)""" +
            """|(\b[A-Za-z_][A-Za-z0-9_]*\b)""" +
            """|([+\-*/%=<>!&|^~?:]+)""",
    )
    return buildAnnotatedString {
        append(code)
        for (m in token.findAll(code)) {
            val r = m.range
            val c = when {
                m.groups[1] != null -> comment
                m.groups[2] != null -> string
                m.groups[3] != null -> number
                m.groups[4] != null -> {
                    val w = m.value
                    when {
                        w in KEYWORDS -> keyword
                        w in CONSTANTS || (w.length > 1 && w.all { it.isUpperCase() || it == '_' || it.isDigit() }) -> constant
                        r.last + 1 < code.length && code[r.last + 1] == '(' -> function
                        else -> null
                    }
                }
                else -> operator
            } ?: continue
            addStyle(SpanStyle(color = c), r.first, r.last + 1)
        }
    }
}

private val KEYWORDS = setOf(
    "abstract", "as", "async", "await", "break", "case", "catch", "class", "const", "continue", "def", "default", "defer", "del", "do", "elif",
    "else", "enum", "export", "extends", "extern", "final", "finally", "fn", "for", "from", "fun", "func", "function", "go", "goto", "if", "impl",
    "implements", "import", "in", "interface", "is", "lambda", "let", "loop", "match", "mod", "module", "mut", "namespace", "new", "not", "object",
    "or", "and", "override", "package", "pass", "private", "protected", "pub", "public", "raise", "return", "select", "static", "struct", "super",
    "switch", "then", "throw", "throws", "trait", "try", "type", "typedef", "typeof", "union", "unsafe", "use", "using", "val", "var", "virtual",
    "void", "when", "where", "while", "with", "yield", "int", "char", "float", "double", "long", "short", "bool", "string", "self", "this",
)
private val CONSTANTS = setOf("true", "false", "null", "nil", "None", "True", "False", "undefined", "NaN", "Infinity")
