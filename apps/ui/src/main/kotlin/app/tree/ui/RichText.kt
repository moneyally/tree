package app.tree.ui

import uniffi.tree_ffi.TextEntity

/*
 * Rich text as the reference app keeps it: the plain text, and ranges over it
 * (its Spannable spans in the editor, MessageEntity on the wire; here RSpan,
 * sent as uniffi TextEntity, APP_PROTOCOL.md 1.1b). Offsets are Kotlin
 * string indices = UTF-16 units, as entity offsets are.
 *
 * This file is the logic only (no drawing): the editor's operations
 * (EditTextCaption.makeSelected*), how typing moves the ranges (Android
 * SPAN_EXCLUSIVE_EXCLUSIVE), the markdown shortcuts converted on send
 * (MediaDataController.getEntities) and the entities that come out.
 */

/** Entity type names (the Bot API's, as tree-client's `entities::Kind`). */
object EK {
    const val BOLD = "bold"
    const val ITALIC = "italic"
    const val UNDERLINE = "underline"
    const val STRIKE = "strikethrough"
    const val SPOILER = "spoiler"
    const val CODE = "code"
    const val PRE = "pre"
    const val LINK = "text_link"
    const val MENTION_NAME = "text_mention"
    const val DATE = "date_time"
    const val QUOTE = "blockquote"
    const val QUOTE_EXPANDABLE = "expandable_blockquote"
    const val URL = "url"
    const val EMAIL = "email"
    const val PHONE = "phone_number"
    const val MENTION = "mention"
    const val HASHTAG = "hashtag"
    const val CASHTAG = "cashtag"
    const val COMMAND = "bot_command"

    val STYLES = setOf(BOLD, ITALIC, UNDERLINE, STRIKE, SPOILER)
    val QUOTES = setOf(QUOTE, QUOTE_EXPANDABLE)
    val CODES = setOf(CODE, PRE)
    val KNOWN = STYLES + QUOTES + setOf(CODE, PRE, LINK, MENTION_NAME, DATE, URL, EMAIL, PHONE, MENTION, HASHTAG, CASHTAG, COMMAND)
}

/** One range of a rich text: [start, end) with its type and fields. */
data class RSpan(
    val kind: String, val start: Int, val end: Int,
    val url: String? = null, val language: String? = null, val user: String? = null,
    val unix: Long? = null, val dateFormat: String? = null,
) {
    val length get() = end - start
    fun overlaps(s: Int, e: Int) = start < e && s < end
    fun inside(o: RSpan) = o.start <= start && end <= o.end
}

fun TextEntity.toSpan() = RSpan(kind, offset.toInt(), (offset + length).toInt(), url, language, user, unixTime, dateTimeFormat)
fun RSpan.toEntity() = TextEntity(kind, start.toUInt(), (end - start).toUInt(), url, language, user, unix, dateFormat)
fun List<TextEntity>.toSpans() = map { it.toSpan() }

/** A text and its ranges, as the editor holds them. */
data class Rich(val text: String, val spans: List<RSpan> = emptyList())

/** Text copied inside the app keeps its formatting (reference copies with entities). */
object RichClipboard {
    @Volatile var last: Rich? = null
    /** The formatting of [text] if it is what was copied here last. */
    fun spansFor(text: String): List<RSpan>? = last?.takeIf { it.text == text && it.spans.isNotEmpty() }?.spans
}

object RichText {

    // --- how edits move the ranges -----------------------------------------

    /**
     * [old] became [new]: the changed part found by the common prefix and
     * suffix, the ranges moved as Android moves SPAN_EXCLUSIVE_EXCLUSIVE
     * spans (text typed at a range's edge stays outside it, inside it
     * grows it). Quotes also take text typed at their end, except a new
     * line. Pasting text copied in the app brings its formatting along.
     */
    fun adjust(old: String, new: String, spans: List<RSpan>): List<RSpan> {
        if (old == new) return spans
        var p = 0
        val max = minOf(old.length, new.length)
        while (p < max && old[p] == new[p]) p++
        var s = 0
        while (s < max - p && old[old.length - 1 - s] == new[new.length - 1 - s]) s++
        val oldEnd = old.length - s
        val inserted = new.substring(p, new.length - s)
        var out = replace(spans, p, oldEnd, inserted)
        RichClipboard.spansFor(inserted)?.let { pasted -> out = mergeSame(out + pasted.map { it.copy(start = it.start + p, end = it.end + p) }) }
        return out
    }

    /** The ranges after [s, e) was replaced by [ins]. */
    fun replace(spans: List<RSpan>, s: Int, e: Int, ins: String): List<RSpan> {
        val n = ins.length
        val delta = n - (e - s)
        val quoteTakes = n > 0 && '\n' !in ins
        return spans.mapNotNull { sp ->
            val a = when {
                sp.start < s -> sp.start
                sp.start >= e -> sp.start + delta
                else -> s + n
            }
            val b = when {
                sp.end < s -> sp.end
                sp.end == s && s == e -> if (sp.kind in EK.QUOTES && quoteTakes && sp.start < s) sp.end + delta else sp.end
                sp.end == s -> sp.end
                sp.end > e -> sp.end + delta
                sp.end == e && s == e -> sp.end + delta
                else -> s
            }
            if (a < b) sp.copy(start = a, end = b) else null
        }
    }

    /** Takes the parts of the matching ranges inside [s, e) out. */
    fun cut(spans: List<RSpan>, s: Int, e: Int, which: (RSpan) -> Boolean): List<RSpan> = spans.flatMap { sp ->
        if (!which(sp) || !sp.overlaps(s, e)) listOf(sp)
        else listOfNotNull(
            sp.copy(end = s).takeIf { sp.start < s },
            sp.copy(start = e).takeIf { e < sp.end },
        )
    }

    /** Same-type style or code ranges that touch become one. */
    fun mergeSame(spans: List<RSpan>): List<RSpan> {
        val (mergeable, rest) = spans.partition { it.kind in EK.STYLES || it.kind == EK.CODE }
        val merged = mergeable.groupBy { it.kind }.flatMap { (_, list) ->
            val sorted = list.sortedBy { it.start }
            val out = mutableListOf<RSpan>()
            for (sp in sorted) {
                val last = out.lastOrNull()
                if (last != null && sp.start <= last.end) out[out.lastIndex] = last.copy(end = maxOf(last.end, sp.end)) else out.add(sp)
            }
            out
        }
        return (merged + rest).sortedWith(compareBy({ it.start }, { -it.end }))
    }

    // --- the editor's operations (EditTextCaption) --------------------------

    /**
     * Bold, italic, strikethrough, underline, spoiler or mono over [s, e).
     * Mono and the other styles exclude each other (EditTextCaption.java:195-228:
     * "Mono is kept mutually exclusive with every other inline style"); mono
     * also replaces a link or date there.
     */
    fun addStyle(r: Rich, kind: String, s: Int, e: Int): Rich {
        val (a, b) = trimmed(r.text, s, e) ?: return r
        var spans = if (kind == EK.CODE) cut(r.spans, a, b) { it.kind in EK.STYLES || it.kind == EK.LINK || it.kind == EK.DATE || it.kind == EK.PRE }
        else cut(r.spans, a, b) { it.kind in EK.CODES }
        spans = mergeSame(spans + RSpan(kind, a, b))
        return r.copy(spans = spans)
    }

    /** Create Link over [s, e): other ranges there go, except quotes (EditTextCaption.java:338-356). */
    fun addLink(r: Rich, url: String, s: Int, e: Int): Rich {
        if (s >= e) return r
        val spans = cut(r.spans, s, e) { it.kind !in EK.QUOTES }
        return r.copy(spans = (spans + RSpan(EK.LINK, s, e, url = url)).sortedBy { it.start })
    }

    /** Date over [s, e): a date_time with the moment chosen; the text stays as written (flags 0). */
    fun addDate(r: Rich, unix: Long, s: Int, e: Int): Rich {
        if (s >= e) return r
        val spans = cut(r.spans, s, e) { it.kind !in EK.QUOTES && it.kind !in EK.STYLES }
        return r.copy(spans = (spans + RSpan(EK.DATE, s, e, unix = unix, dateFormat = "")).sortedBy { it.start })
    }

    /** Regular: styles, code and links go from [s, e); quotes touching it go whole (EditTextCaption.java:660-690). */
    fun regular(r: Rich, s: Int, e: Int): Rich {
        if (s >= e) return r
        val spans = cut(r.spans, s, e) { it.kind in EK.STYLES || it.kind in EK.CODES || it.kind == EK.LINK }
            .filterNot { it.kind in EK.QUOTES && it.overlaps(s, e) }
        return r.copy(spans = spans)
    }

    /**
     * Quote: the selected lines become one quote. A new line goes before it
     * (unless it starts a line) and after it (unless one is there), and the
     * cursor goes after the quote (QuoteSpan.putQuoteToEditable, QuoteSpan.java:158-184).
     * Returns the text and the new cursor.
     */
    fun quote(r: Rich, s0: Int, e0: Int, collapsed: Boolean = false): Pair<Rich, Int> {
        var text = r.text
        var spans = r.spans
        var s = s0.coerceIn(0, text.length)
        var e = e0.coerceIn(s, text.length)
        if (s > 0 && text[s - 1] != '\n') {
            spans = replace(spans, s, s, "\n"); text = text.substring(0, s) + "\n" + text.substring(s); s++; e++
        }
        val cursor = e + 1
        if (e >= text.length || text[e] != '\n') {
            spans = replace(spans, e, e, "\n"); text = text.substring(0, e) + "\n" + text.substring(e)
        }
        // Quotes do not nest: one it overlaps joins it.
        val touching = spans.filter { it.kind in EK.QUOTES && it.overlaps(s, e) }
        val qs = (touching.map { it.start } + s).min()
        val qe = (touching.map { it.end } + e).max()
        spans = spans - touching.toSet() + RSpan(if (collapsed) EK.QUOTE_EXPANDABLE else EK.QUOTE, qs, qe)
        return Rich(text, spans.sortedBy { it.start }) to cursor.coerceAtMost(text.length)
    }

    /** Collapsed ⇄ expanded quote (the editor's collapse button, QuoteSpan.QuoteCollapseButton). */
    fun toggleCollapse(r: Rich, q: RSpan): Rich =
        r.copy(spans = r.spans.map { if (it == q) it.copy(kind = if (q.kind == EK.QUOTE) EK.QUOTE_EXPANDABLE else EK.QUOTE) else it })

    private fun trimmed(text: String, s: Int, e: Int): Pair<Int, Int>? {
        val a = s.coerceIn(0, text.length); val b = e.coerceIn(a, text.length)
        return if (a < b) a to b else null
    }

    // --- sending (MediaDataController.getEntities) -----------------------------

    private val BOLD_PATTERN = Regex("""\*\*(.+?)\*\*""")      // MediaDataController.java:130
    private val ITALIC_PATTERN = Regex("""__(.+?)__""")        // :131
    private val SPOILER_PATTERN = Regex("""\|\|(.+?)\|\|""")   // :132
    private val STRIKE_PATTERN = Regex("""~~(.+?)~~""")        // :133
    /** Bare web addresses (reference Linkify WEB_URLS on send, MediaDataController.java:7618). */
    val WEB_URL = Regex("""(?i)\b(?:https?://|www\.)[^\s<>"]+[^\s<>".,;:!?)\]'»]""")

    /**
     * What goes out for the editor's [r]: markdown shortcuts typed into the
     * text converted to entities as the reference does on send (``` blocks
     * with a language, `code`, **bold**, __italic__, ||spoiler||, ~~strike~~),
     * bare addresses as url entities, then spaces and new lines trimmed from
     * both ends. [markdown] false: the text as it is (formatting released).
     */
    fun prepare(r: Rich, markdown: Boolean = true): Rich {
        var text = r.text
        var spans = r.spans
        fun edit(s: Int, e: Int, ins: String) { spans = replace(spans, s, e, ins); text = text.substring(0, s) + ins + text.substring(e) }
        if (markdown) {
            // ``` and ` (MediaDataController.java:7376-7461).
            var lastIndex = 0
            var start = -1
            var isPre = false
            while (true) {
                val index = text.indexOf(if (!isPre) "`" else "```", lastIndex)
                if (index < 0) break
                if (start == -1) {
                    isPre = text.length - index > 2 && text[index + 1] == '`' && text[index + 2] == '`'
                    start = index
                    lastIndex = index + if (isPre) 3 else 1
                    continue
                }
                var close = index
                while (close + (if (isPre) 3 else 1) < text.length && text[close + (if (isPre) 3 else 1)] == '`') close++
                if (isPre) {
                    val nl = text.indexOf('\n', start + 3)
                    val language = if (nl in (start + 4)..close) text.substring(start + 3, nl).trim() else ""
                    val contentStart = start + 3 + if (nl in (start + 4)..close) language.length + 1 else 0
                    if (contentStart > close) { start = -1; isPre = false; lastIndex = close + 3; continue }
                    // The closing marks, and a space or new line after them; a new line before what follows.
                    val after = close + 3
                    val eatAfter = after < text.length && (text[after] == ' ' || text[after] == '\n')
                    edit(close, after + if (eatAfter) 1 else 0, if (after + (if (eatAfter) 1 else 0) < text.length) "\n" else "")
                    var content = text.substring(contentStart, close)
                    var cEnd = close
                    if (content.endsWith("\n")) { edit(cEnd - 1, cEnd, ""); cEnd--; content = content.dropLast(1) }
                    if (content.isEmpty()) { start = -1; isPre = false; lastIndex = cEnd; continue }
                    // The opening marks and the language; a new line before, replacing a space or new line.
                    val before = start > 0 && (text[start - 1] == ' ' || text[start - 1] == '\n')
                    val openEnd = contentStart + if (content.length > 1 && text[contentStart] == '\n') 1 else 0
                    val from = if (before) start - 1 else start
                    val prefix = if (from > 0) "\n" else ""
                    edit(from, openEnd, prefix)
                    val ps = from + prefix.length
                    val pe = ps + (cEnd - openEnd)
                    spans = cut(spans, ps, pe) { it.kind in EK.STYLES || it.kind == EK.CODE }
                    spans = spans + RSpan(EK.PRE, ps, pe, language = language.takeIf { it.isNotEmpty() && ' ' !in it })
                    lastIndex = pe
                } else {
                    if (start + 1 != close) {
                        edit(close, close + 1, ""); edit(start, start + 1, "")
                        spans = cut(spans, start, close - 1) { it.kind in EK.STYLES }
                        spans = spans + RSpan(EK.CODE, start, close - 1)
                        lastIndex = close - 1
                    } else lastIndex = close + 1
                }
                start = -1; isPre = false
            }
            // Web addresses (as url entities), before the patterns: marks inside them stay.
            spans = spans + urls(text, spans)
            for ((pattern, kind) in listOf(BOLD_PATTERN to EK.BOLD, ITALIC_PATTERN to EK.ITALIC, SPOILER_PATTERN to EK.SPOILER, STRIKE_PATTERN to EK.STRIKE)) {
                var from = 0
                while (from <= text.length) {
                    val m = pattern.find(text, from) ?: break
                    val g = m.groups[1]!!.range
                    val blocked = spans.any { sp ->
                        (sp.kind in EK.CODES && sp.overlaps(m.range.first, m.range.last + 1)) ||
                            (sp.kind == EK.LINK && sp.overlaps(m.range.first, m.range.last + 1)) ||
                            (sp.kind == EK.URL && (sp.overlaps(m.range.first, g.first) || sp.overlaps(g.last + 1, m.range.last + 1)))
                    }
                    if (blocked) { from = m.range.first + 1; continue }
                    val markLen = g.first - m.range.first
                    edit(g.last + 1, m.range.last + 1, "")
                    edit(m.range.first, g.first, "")
                    spans = spans + RSpan(kind, m.range.first, g.last + 1 - markLen)
                    from = g.last + 1 - markLen + 1 - 1
                }
            }
        }
        // Spaces and new lines off both ends (MediaDataController.java:7671-7688).
        while (text.isNotEmpty() && (text[0] == '\n' || text[0] == ' ')) edit(0, 1, "")
        while (text.isNotEmpty() && (text.last() == '\n' || text.last() == ' ')) edit(text.length - 1, text.length, "")
        return Rich(text, mergeSame(spans))
    }

    /** url entities for bare addresses not already inside a link, code or another url. */
    fun urls(text: String, spans: List<RSpan>): List<RSpan> = WEB_URL.findAll(text).mapNotNull { m ->
        val s = m.range.first; val e = m.range.last + 1
        if (spans.any { it.overlaps(s, e) && it.kind !in EK.STYLES && it.kind !in EK.QUOTES }) null else RSpan(EK.URL, s, e)
    }.toList()

    /**
     * The entities of [r] as sent: quotes whole; links, code and dates cut at
     * quote edges; styles in runs between every edge (as the reference's
     * TextStyleSpan runs → MediaDataController.addStyle) and never inside
     * code; neighbouring runs of one style joined where that breaks no rule.
     * Only entities the Bot API nesting rules allow are kept.
     */
    fun entities(r: Rich): List<RSpan> {
        val n = r.text.length
        val spans = r.spans.mapNotNull { sp -> sp.copy(start = sp.start.coerceIn(0, n), end = sp.end.coerceIn(0, n)).takeIf { it.start < it.end && it.kind in EK.KNOWN } }
        val quotes = spans.filter { it.kind in EK.QUOTES }
        val qEdges = quotes.flatMap { listOf(it.start, it.end) }.toSortedSet()
        val atoms = spans.filter { it.kind !in EK.STYLES && it.kind !in EK.QUOTES }.flatMap { a ->
            val cuts = (listOf(a.start) + qEdges.filter { it > a.start && it < a.end } + a.end)
            cuts.zipWithNext().map { (s, e) -> a.copy(start = s, end = e) }
        }
        val styles = spans.filter { it.kind in EK.STYLES }
        val edges = (styles.flatMap { listOf(it.start, it.end) } + atoms.flatMap { listOf(it.start, it.end) } + qEdges).toSortedSet().toList()
        val runs = mutableListOf<RSpan>()
        for ((s, e) in edges.zipWithNext()) {
            if (atoms.any { it.kind in EK.CODES && it.overlaps(s, e) }) continue
            for (k in listOf(EK.SPOILER, EK.BOLD, EK.ITALIC, EK.STRIKE, EK.UNDERLINE)) if (styles.any { it.kind == k && it.start <= s && e <= it.end }) runs.add(RSpan(k, s, e))
        }
        val fixed = quotes + atoms
        // Join neighbouring runs of one style while no partial overlap comes of it.
        val joined = mutableListOf<RSpan>()
        for (k in EK.STYLES) {
            for (run in runs.filter { it.kind == k }.sortedBy { it.start }) {
                val i = joined.indexOfLast { it.kind == k }
                val last = joined.getOrNull(i)
                if (last != null && last.end == run.start) {
                    val cand = last.copy(end = run.end)
                    val others = fixed + joined.filterIndexed { j, _ -> j != i }
                    if (others.all { compatible(cand, it) }) { joined[i] = cand; continue }
                }
                joined.add(run)
            }
        }
        val all = (fixed + joined).sortedWith(compareBy({ it.start }, { -it.end }, { it.kind }))
        val kept = mutableListOf<RSpan>()
        for (e in all) if (kept.none { it == e || !compatible(it, e) }) kept.add(e)
        return kept
    }

    /** The Bot API nesting rules for two entities (tree-client entities.rs `pair_error`). */
    fun compatible(a: RSpan, b: RSpan): Boolean {
        if (!a.overlaps(b.start, b.end)) return true
        fun contains(outer: String, inner: String) = when {
            inner in EK.STYLES -> outer !in EK.CODES
            outer in EK.STYLES -> inner !in EK.CODES
            outer in EK.QUOTES -> inner !in EK.QUOTES
            else -> false
        }
        return (a.inside(b) && contains(b.kind, a.kind)) || (b.inside(a) && contains(a.kind, b.kind))
    }

    /** What the editor opens with for a message being edited: its text and entities (or markup read as such). */
    fun ofMessage(text: String, entities: List<TextEntity>): Rich = Rich(text, entities.toSpans().filter { it.kind !in DETECTED })

    /** Types the reader's app finds by itself; not kept as editor ranges. */
    val DETECTED = setOf(EK.URL, EK.EMAIL, EK.PHONE, EK.MENTION, EK.HASHTAG, EK.CASHTAG, EK.COMMAND)

    // --- what readers' apps find by themselves (MessageObject.addLinks) --------

    private val EMAIL = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val MENTION = Regex("""(?<![\p{L}\p{N}_])@[\p{L}\p{N}_]+""")
    private val HASHTAG = Regex("""(?<![\p{L}\p{N}_&#])#[\p{L}\p{N}_]*\p{L}[\p{L}\p{N}_]*""")
    private val CASHTAG = Regex("""(?<![\p{L}\p{N}_$])\$[A-Z]{1,8}(?![\p{L}\p{N}_])""")
    private val COMMAND = Regex("""(?<![\p{L}\p{N}_/])/[A-Za-z][A-Za-z0-9_]{0,31}(?:@[A-Za-z0-9_]+)?(?![\p{L}\p{N}_/])""")

    /** Links, e-mail, @mentions, #hashtags, $cashtags and /commands in [text] not covered by [spans]. */
    fun detected(text: String, spans: List<RSpan>): List<RSpan> {
        val out = mutableListOf<RSpan>()
        fun free(s: Int, e: Int) = (spans + out).none { it.overlaps(s, e) && it.kind !in EK.STYLES && it.kind !in EK.QUOTES }
        for (m in WEB_URL.findAll(text)) if (free(m.range.first, m.range.last + 1)) out.add(RSpan(EK.URL, m.range.first, m.range.last + 1))
        for (m in EMAIL.findAll(text)) if (free(m.range.first, m.range.last + 1)) out.add(RSpan(EK.EMAIL, m.range.first, m.range.last + 1))
        for ((re, k) in listOf(MENTION to EK.MENTION, HASHTAG to EK.HASHTAG, CASHTAG to EK.CASHTAG, COMMAND to EK.COMMAND))
            for (m in re.findAll(text)) if (free(m.range.first, m.range.last + 1)) out.add(RSpan(k, m.range.first, m.range.last + 1))
        return out
    }

    // --- dates (LocaleController.formatEntityFormattedDate) --------------------

    /**
     * A date_time as shown: [format] "" (what the editor's Date makes, flags 0)
     * keeps the written text (FormattedDateSpan.needReplaceText); otherwise
     * the Bot API letters r / w / d D / t T. [full]: the long form used by the
     * date's menu (LocaleController.java:4658-4718, forceFull).
     */
    fun formatDate(unix: Long, format: String?, full: Boolean = false, now: Long = System.currentTimeMillis() / 1000): String? {
        val f = format.orEmpty()
        if (f == "r" && !full) return relative(unix - now)
        if (f.isEmpty() && !full) return null
        val z = java.time.Instant.ofEpochSecond(unix).atZone(java.time.ZoneId.systemDefault())
        val ko = app.tree.shared.Strings.lang == app.tree.shared.Lang.KO
        val everything = full || f == "r"
        val week = if ('w' in f) (if (ko) listOf("월", "화", "수", "목", "금", "토", "일")[z.dayOfWeek.value - 1] + "요일" else z.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.US)) else ""
        val en = { p: String -> java.time.format.DateTimeFormatter.ofPattern(p, java.util.Locale.US).format(z) }
        val date = when {
            everything -> if (ko) "${z.year}년 ${z.monthValue}월 ${z.dayOfMonth}일" else en("dd MMM yyyy")            // formatterGiveawayCard
            'D' in f -> if (ko) "${z.year}년 ${z.monthValue}월 ${z.dayOfMonth}일" else en("MMMM d, yyyy")             // chatFullDate
            'd' in f -> en("dd.MM.yy")                                                                              // formatterYear
            else -> ""
        }
        val clock = Format.clock(unix)
        val sec = ":" + z.second.toString().padStart(2, '0')
        val time = when {
            everything -> if (z.second != 0) (if (ko) clock + sec else en("h:mm:ss a")) else (if (ko) clock else en("h:mm a"))
            'T' in f -> if (ko) clock + sec else en("h:mm:ss a")
            't' in f -> if (ko) clock else en("h:mm a")
            else -> ""
        }
        if (date.isEmpty() && time.isEmpty()) return week
        val dt = if (date.isNotEmpty() && time.isNotEmpty()) t("$date $time", "$date at $time") else date + time   // formatDateAtTime "%1$s at %2$s"
        return if (week.isNotEmpty()) "$week, $dt" else dt                                                       // RelativeDateFormatterWeek2 "%1$s, %2$s"
    }

    /** "in 3 days" / "5 minutes ago" (LocaleController RelativeIcu: seconds, minutes, hours, days < 30, months < 365, years). */
    fun relative(diff: Long): String {
        val abs = maxOf(1L, kotlin.math.abs(diff))
        val (v, ko, en) = when {
            abs < 60 -> Triple(abs, "초", "second")
            abs < 3600 -> Triple(Math.round(abs / 60.0), "분", "minute")
            abs < 86400 -> Triple(Math.round(abs / 3600.0), "시간", "hour")
            abs < 86400L * 30 -> Triple(Math.round(abs / 86400.0), "일", "day")
            abs < 86400L * 365 -> Triple(Math.round(abs / (86400.0 * 30)), "개월", "month")
            else -> Triple(Math.round(abs / (86400.0 * 365)), "년", "year")
        }
        val unit = if (v == 1L) en else en + "s"
        return if (diff > 0) t("${v}${ko} 후", "in $v $unit") else t("${v}${ko} 전", "$v $unit ago")
    }

    /** One-line preview: the text, spoilers hidden (reference dialog cell draws particles there). */
    fun preview(text: String, entities: List<TextEntity>): String {
        val sp = entities.filter { it.kind == EK.SPOILER }.map { it.offset.toInt() to (it.offset + it.length).toInt() }.sortedByDescending { it.first }
        var s = text
        for ((a, b) in sp) if (b <= s.length) s = s.substring(0, a) + "▒".repeat((b - a).coerceAtMost(8)) + s.substring(b)
        return s
    }
}
