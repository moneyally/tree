package app.tree.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.automirrored.outlined.StickyNote2
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.EmojiFlags
import androidx.compose.material.icons.outlined.EmojiFoodBeverage
import androidx.compose.material.icons.outlined.EmojiNature
import androidx.compose.material.icons.outlined.EmojiObjects
import androidx.compose.material.icons.outlined.EmojiSymbols
import androidx.compose.material.icons.outlined.EmojiTransportation
import androidx.compose.material.icons.outlined.GifBox
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import app.tree.shared.AppModel
import app.tree.shared.Chat
import app.tree.shared.Look
import app.tree.shared.Looks
import app.tree.shared.RichState
import app.tree.shared.stickerLists
import kotlinx.coroutines.launch

// The emoji / GIF / sticker panel of the reference app (EmojiView.java), in
// its "glass design" (the input bar is glass, docs/COMPOSER_SPEC.md §1.4):
// pages Emoji · GIFs · Stickers chosen by the 48 dp bottom bar
// (EmojiView.java:2672-2776: search 48 left, type tabs centre, backspace or
// sticker settings 48 right), each page with a 36 dp strip on top
// (EmojiView.java:1969, 2508) and a 50 dp search field as its first row
// (EmojiView.java:1594, 1937-1946). Emoji are drawn with the system's emoji
// font (never the reference's pictures); category icons are Material
// stand-ins for the reference's drawables.

/** Colours of the panel in the glass design (EmojiView.getGlassIconColor:10344, glass_defaultIcon). */
internal class PanelInk(
    val icon: Color, val iconSelected: Color, val selector: Color, val header: Color,
    val searchBox: Color, val hint: Color, val empty: Color, val typeIndicator: Color,
    val popup: Color, val listSelector: Color, val accent: Color,
)

@Composable
internal fun panelInk(): PanelInk {
    val dark = isDarkTheme
    // glass_defaultIcon: day 0x991B2227 (ThemeColors.java:912), night 0xA0FFFFFF (night.attheme:527); the alpha is set per use.
    val base = if (dark) Color.White else Color(0xFF1B2227)
    return PanelInk(
        icon = base.copy(alpha = 0.4f), iconSelected = base.copy(alpha = 0.8f),
        selector = base.copy(alpha = 0.05f), // EmojiTabsStrip.selectorColor:744-747
        header = base.copy(alpha = 0.6f), // StickerSetNameCell:81
        searchBox = base.copy(alpha = 0.06f), // EmojiView.java:812
        hint = base.copy(alpha = 0.45f), // EmojiView.java:888
        empty = if (dark) Color(0xFF7D7D7E) else Color(0xFF949BA1), // chat_emojiPanelEmptyText
        // typeTabs indicator: chat_emojiPanelIconSelected at alpha 20 (EmojiView.java:2700).
        typeIndicator = (if (dark) Color(0xFF64B5EF) else Color(0xFF5E6976)).copy(alpha = 20f / 255f),
        popup = if (dark) Color(0xFF1E1E1E) else Color.White, // dialogBackground (EmojiColorPickerWindow:163)
        listSelector = if (dark) Color(0x0DFFFFFF) else Color(0x0F000000), // listSelector / listSelectorSDK21
        accent = if (dark) Color(0xFF64B5EF) else Color(0xFF56ABF0), // chat_emojiPanelStickerPackSelectorLine
    )
}

// --- emoji codes ---

/** CompoundEmoji.skinTones (CompoundEmoji.java:28). */
internal val SKIN_TONES = listOf("🏻", "🏼", "🏽", "🏾", "🏿")

private fun skinToneOf(s: String): Int = if (s.length < 2) -1 else SKIN_TONES.indexOf(s.substring(s.length - 2))

/** CompoundEmoji.isHandshake (CompoundEmoji.java:57-82): the two hands' tones, or null. */
internal fun handshakeTones(code: String): Pair<Int, Int>? {
    if (code.startsWith("🤝") && (code.length == 2 || code.length == 4 && skinToneOf(code) >= 0)) {
        val t = if (code.length == 4) skinToneOf(code) else -1
        return t to t
    }
    val parts = code.split("\u200D")
    if (parts.size == 2 && parts[0].startsWith("🫱") && parts[1].startsWith("🫲") &&
        (parts[0].length == 2 || parts[0].length == 4 && skinToneOf(parts[0]) >= 0) &&
        (parts[1].length == 2 || parts[1].length == 4 && skinToneOf(parts[1]) >= 0)
    ) return (if (parts[0].length == 4) skinToneOf(parts[0]) else -1) to (if (parts[1].length == 4) skinToneOf(parts[1]) else -1)
    return null
}

/** EmojiView.addColorToCode (EmojiView.java:4480-4507) with CompoundEmoji.applyColor (:84-97). */
internal fun addColorToCode(codeIn: String, color: String?): String {
    if (handshakeTones(codeIn) != null) {
        return when {
            color == null -> "🤝"
            color.contains("\u200D") -> {
                val p = color.split("\u200D")
                "🫱" + p.getOrElse(0) { "" } + "\u200D" + "🫲" + p.getOrElse(1) { "" }
            }
            else -> "🤝$color"
        }
    }
    if (color == null) return codeIn
    var code = codeIn
    var invert = false
    if (code.endsWith("\u200D➡")) { code = code.dropLast(2); invert = true } // Emoji.endsWithRightArrow
    var end: String? = null
    val n = code.length
    if (n > 2 && code[n - 2] == '\u200D') { end = code.substring(n - 2); code = code.substring(0, n - 2) }
    else if (n > 3 && code[n - 3] == '\u200D') { end = code.substring(n - 3); code = code.substring(0, n - 3) }
    code += color
    if (end != null) code += end
    if (invert) code += "\u200D➡"
    return code
}

private fun stripTones(code: String): String = SKIN_TONES.fold(code) { c, t -> c.replace(t, "") }

/**
 * The fully-qualified form the system's emoji font draws in colour: U+FE0F
 * after every text-default code point (not before a skin tone) and before a
 * keycap. The reference adds U+FE0F for its own list (Emoji.fixEmoji,
 * Emoji.java:177-206); a system font needs it for all of them.
 */
internal fun qualifyEmoji(code: String): String {
    val cps = code.replace("\uFE0F", "").codePoints().toArray()
    val sb = StringBuilder()
    for (i in cps.indices) {
        val c = cps[i]
        sb.appendCodePoint(c)
        val next = cps.getOrNull(i + 1)
        val keycap = next == 0x20E3 && (c in '0'.code..'9'.code || c == '#'.code || c == '*'.code)
        if ((c in EMOJI_NEEDS_FE0F || keycap) && (next == null || next !in 0x1F3FB..0x1F3FF)) sb.append('\uFE0F')
    }
    return sb.toString()
}

/** What a tap in the grid sends: the code with the saved skin tone (EmojiView.sendEmoji:1451-1463). */
internal fun codeToSend(code: String, look: Look, recent: Boolean): String =
    if (recent) code else addColorToCode(code, look.emojiColor[code])

/** Reference strings EmojiView.java:1618-1627 (Emoji1..Emoji8). */
internal fun emojiTitles() = listOf(
    t("표정과 사람", "Smileys and people"), t("동물과 자연", "Animals and nature"), t("음식과 음료", "Food and drink"),
    t("활동", "Activity"), t("여행과 장소", "Travel and places"), t("사물", "Objects"), t("기호", "Symbols"), t("국기", "Flags"),
)

/** Stand-ins for EmojiTabsStrip.emojiTabsDrawableIds (EmojiTabsStrip.java:54-64): recent, then the 8 categories. */
private val EMOJI_TAB_ICONS: List<ImageVector> = listOf(
    Icons.Outlined.EmojiEmotions, Icons.Outlined.EmojiNature, Icons.Outlined.EmojiFoodBeverage, Icons.Outlined.EmojiEvents,
    Icons.Outlined.EmojiTransportation, Icons.Outlined.EmojiObjects, Icons.Outlined.EmojiSymbols, Icons.Outlined.EmojiFlags,
)

/** MessagesController.java:1946-1957 gifSearchEmojies (defaults). */
internal val GIF_SEARCH_EMOJI = listOf("👍", "👎", "😍", "😂", "😮", "🙄", "😥", "😡", "🥳", "😎")

// --- the panel ---

/** The preview shown over everything after a long press (ContentPreviewViewer). */
internal sealed class PanelPreview {
    data class Sticker(val pack: String, val index: Int, val emoji: String?, val recent: Boolean) : PanelPreview()
    data class SavedGif(val gif: uniffi.tree_ffi.SavedGifInfo) : PanelPreview()
    data class FoundGif(val gif: uniffi.tree_ffi.GifResult) : PanelPreview()
}

/**
 * The whole panel. `onEmoji` types an emoji at the cursor, `onBackspace`
 * deletes one before it, `onSettings` opens Stickers and Emoji settings.
 */
@Composable
internal fun EmojiPanel(
    model: AppModel, platform: TreePlatform, media: RichState, chat: Chat, gifAllowed: Boolean, stickersAllowed: Boolean,
    onEmoji: (String) -> Unit, onBackspace: () -> Unit, onSettings: () -> Unit, onPack: (String) -> Unit, onBotFather: () -> Unit,
    /** Words already in the emoji search (screenshots). */
    initialSearch: String = "",
) {
    val look by Looks.state.collectAsState()
    val ink = panelInk()
    val lists = model.stickerLists
    LaunchedEffect(Unit) { lists.load() }
    // Pages: 0 emoji, 1 GIFs, 2 stickers; remembered (EmojiView.java:2840 selected_page).
    val pages = listOfNotNull(0, if (gifAllowed) 1 else null, if (stickersAllowed) 2 else null)
    val page = look.panelPage.takeIf { it in pages } ?: 0
    var preview by remember { mutableStateOf<PanelPreview?>(null) }
    // Recent emoji are sorted again once the emoji page is not on screen (EmojiView.java:4747-4750).
    DisposableEffect(page) { onDispose { if (page == 0) Looks.update { it.sortEmoji() } } }
    var searchFocus by remember { mutableStateOf(0) }
    Column(Modifier.fillMaxWidth().height(300.dp)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (page) {
                0 -> EmojiPage(look, ink, searchFocus, initialSearch, onEmoji)
                1 -> GifPage(model, platform, chat, ink, searchFocus) { preview = it }
                else -> StickersPage(model, platform, media, chat, ink, searchFocus, onPack, onBotFather) { preview = it }
            }
        }
        // Bottom bar (EmojiView.java:2672-2776).
        Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(2.dp))
            BarButton(Icons.Outlined.Search, t("검색", "Search"), ink.icon) { searchFocus++ }
            Spacer(Modifier.weight(1f))
            // Type tabs: padding 4/11, tab padding 11 (EmojiView.java:2697-2705).
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                pages.forEach { p ->
                    val (icon, label) = when (p) {
                        0 -> Icons.Outlined.EmojiEmotions to t("이모지", "Emoji")
                        1 -> Icons.Outlined.GifBox to "GIF"
                        else -> Icons.AutoMirrored.Outlined.StickyNote2 to t("스티커", "Stickers")
                    }
                    val on = p == page
                    Box(Modifier.height(48.dp).clickable(onClickLabel = label) { Looks.update { it.copy(panelPage = p) } }.padding(horizontal = 11.dp), contentAlignment = Alignment.Center) {
                        Icon(icon, label, tint = if (on) ink.iconSelected else ink.icon, modifier = Modifier.size(24.dp))
                        if (on) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp).width(26.dp).height(3.dp).background(ink.typeIndicator))
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            when (page) {
                0 -> BarButton(Icons.AutoMirrored.Outlined.Backspace, t("지우기", "Backspace"), ink.icon, onBackspace)
                2 -> BarButton(Icons.Outlined.Settings, t("설정", "Settings"), ink.icon, onSettings)
                else -> Spacer(Modifier.width(48.dp))
            }
            Spacer(Modifier.width(2.dp))
        }
    }
    preview?.let { p -> ContentPreview(model, platform, chat, p, ink, onPack) { preview = null } }
}

@Composable
private fun BarButton(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(24.dp))
    }
}

/**
 * The search field row: 50 dp, a 36 dp box of radius 18 at 10/6/10/8
 * (EmojiView.java:812-819), search icon, hint, clear; `trailing` holds the
 * category chips the reference puts inside the box.
 */
@Composable
internal fun PanelSearchField(
    ink: PanelInk, hint: String, value: String, onChange: (String) -> Unit, focus: Int,
    trailing: (@Composable () -> Unit)? = null,
) {
    val requester = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(focus) { if (focus > 0) runCatching { requester.requestFocus() } }
    Box(Modifier.fillMaxWidth().height(50.dp).padding(start = 10.dp, top = 6.dp, end = 10.dp, bottom = 8.dp)) {
        Row(Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)).background(ink.searchBox), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Outlined.Search, null, tint = ink.icon, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(hint, color = ink.hint, fontSize = 16.sp, maxLines = 1)
                BasicTextField(
                    value, onChange, singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(color = ink.iconSelected, fontSize = 16.sp),
                    cursorBrush = SolidColor(ink.accent),
                    modifier = Modifier.fillMaxWidth().focusRequester(requester),
                )
            }
            if (value.isNotEmpty()) Box(Modifier.size(36.dp).clip(CircleShape).clickable { onChange("") }, contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Close, t("지우기", "Clear"), tint = ink.icon, modifier = Modifier.size(18.dp))
            } else if (trailing != null) trailing()
        }
    }
}

/** One tab of a 36 dp strip: 30 dp, a pill behind the chosen one (EmojiTabsStrip.java:197, 255-275). */
@Composable
internal fun StripTab(selected: Boolean, ink: PanelInk, label: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(30.dp).clip(CircleShape).background(if (selected) ink.selector else Color.Transparent).clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** A section title in a grid: 27 dp, 15 medium, 5 dp in (StickerSetNameCell.java:84-95, 240). */
@Composable
internal fun SectionTitle(text: String, ink: PanelInk, start: androidx.compose.ui.unit.Dp = 5.dp, icon: ImageVector? = null, iconLabel: String? = null, onIcon: (() -> Unit)? = null, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().height(27.dp).let { if (onClick != null) it.clickable(onClick = onClick) else it }, verticalAlignment = Alignment.Top) {
        Text(text, color = ink.header, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = start, top = 5.dp, end = 15.dp))
        if (icon != null && onIcon != null) Box(Modifier.size(24.dp).clip(CircleShape).clickable(onClickLabel = iconLabel, onClick = onIcon), contentAlignment = Alignment.Center) {
            Icon(icon, iconLabel, tint = ink.icon, modifier = Modifier.size(16.dp))
        }
    }
}

/** An emoji drawn by the system font: 32 dp (EmojiView.java:2821 emojiSize), not scaled with the text size. */
@Composable
internal fun EmojiGlyph(code: String, size: androidx.compose.ui.unit.Dp = 32.dp) {
    val sp = with(LocalDensity.current) { (size * 0.84f).toSp() }
    Text(qualifyEmoji(code), fontSize = sp, lineHeight = sp, maxLines = 1, softWrap = false)
}

// --- emoji page ---

private sealed class EmojiRow {
    data object Search : EmojiRow()
    data class Header(val section: Int) : EmojiRow()
    data class Item(val code: String, val recent: Boolean) : EmojiRow()
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EmojiPage(look: Look, ink: PanelInk, searchFocus: Int, initialSearch: String, onEmoji: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf(initialSearch) }
    var clearAsk by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf<String?>(null) }
    val titles = emojiTitles()
    val recent = look.panelRecent
    // The rows: search, recent (no title), then each category with its title (EmojiView.java:7885-7920).
    val found = remember(query, recent) { if (query.isBlank()) null else EmojiKeywords.search(query, recent) }
    val rows = remember(recent, found) {
        buildList {
            add(EmojiRow.Search)
            if (found != null) found.forEach { add(EmojiRow.Item(it, false)) }
            else {
                recent.forEach { add(EmojiRow.Item(it, true)) }
                EMOJI_DATA.forEachIndexed { i, g -> add(EmojiRow.Header(i)); g.forEach { add(EmojiRow.Item(it, false)) } }
            }
        }
    }
    val sectionStart = remember(rows) { rows.withIndex().filter { it.value is EmojiRow.Header }.map { it.index } }
    val grid = rememberLazyGridState()
    val current by remember(rows) { derivedStateOf { sectionOf(grid, sectionStart) } }
    fun pick(code: String, isRecent: Boolean) {
        val send = codeToSend(code, look, isRecent)
        Looks.update { it.addRecentEmoji(send, sort = false) }
        onEmoji(qualifyEmoji(send))
    }
    Box(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Columns: width / 45 dp (EmojiView.java:3016); padding 5 / 36 / 5 / 44 (:1758) — the 44 dp bottom is our bar, outside.
            val span = maxOf(1, ((maxWidth - 10.dp) / 45.dp).toInt())
            // The strip stays above the grid (its own 36 dp), so nothing scrolls under its icons.
            LazyVerticalGrid(GridCells.Fixed(span), Modifier.fillMaxSize().padding(top = if (found == null) 36.dp else 0.dp), state = grid, contentPadding = PaddingValues(start = 5.dp, end = 5.dp)) {
                rows.forEachIndexed { idx, r ->
                    when (r) {
                        EmojiRow.Search -> item(key = "search", span = { GridItemSpan(maxLineSpan) }) {
                            PanelSearchField(ink, t("이모지 검색", "Search emoji"), query, { query = it }, searchFocus)
                        }
                        is EmojiRow.Header -> item(key = "h${r.section}", span = { GridItemSpan(maxLineSpan) }) { SectionTitle(titles[r.section], ink) }
                        is EmojiRow.Item -> item(key = "e$idx") {
                            val shown = if (r.recent) r.code else addColorToCode(r.code, look.emojiColor[r.code])
                            Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                                Box(
                                    Modifier.fillMaxSize().clip(RoundedCornerShape(2.dp)).combinedClickable(
                                        onClick = { pick(r.code, r.recent) },
                                        onLongClick = {
                                            // EmojiView.java:1675-1735: recent → clear; a toned or handshake emoji → the picker.
                                            if (r.recent && found == null) clearAsk = true
                                            else if (handshakeTones(stripTones(r.code)) != null || stripTones(r.code) in EMOJI_COLORED) picker = r.code
                                        },
                                    ),
                                    contentAlignment = Alignment.Center,
                                ) { EmojiGlyph(shown) }
                                if (picker == r.code) SkinTonePopup(r.code, look, ink, onDismiss = { picker = null }) { chosen ->
                                    picker = null
                                    pick(chosen, true)
                                }
                            }
                        }
                    }
                }
                if (found != null && found.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { NothingFound(ink, t("이모지가 없어요", "No emoji found")) }
            }
        }
        // The 36 dp strip: recent + 8 categories, spread over the width, 11 dp in (EmojiTabsStrip.java:197, 656).
        if (found == null) Row(
            Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 11.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
        ) {
            if (recent.isNotEmpty()) StripTab(current < 0, ink, t("최근 사용", "Recently Used"), { scope.launch { grid.scrollToItem(1) } }) {
                Icon(Icons.Outlined.AccessTime, null, tint = if (current < 0) ink.iconSelected else ink.icon, modifier = Modifier.size(24.dp))
            }
            EMOJI_TAB_ICONS.forEachIndexed { i, icon ->
                StripTab(current == i, ink, titles[i], { scope.launch { grid.scrollToItem(sectionStart[i]) } }) {
                    Icon(icon, null, tint = if (current == i) ink.iconSelected else ink.icon, modifier = Modifier.size(24.dp))
                }
            }
        }
    }
    if (clearAsk) AlertDialog(
        onDismissRequest = { clearAsk = false },
        title = { Text(t("최근 이모지 지우기", "Clear recent emoji")) },
        text = { Text(t("최근에 쓴 이모지를 모두 지울까요?", "Do you want to clear all your recent emoji?")) },
        confirmButton = { TextButton({ clearAsk = false; Looks.update { it.clearRecentEmoji() } }) { Text(t("지우기", "Clear")) } },
        dismissButton = { TextButton({ clearAsk = false }) { Text(t("취소", "Cancel")) } },
    )
}

/** Which section the top of the grid is in: -1 recent. */
private fun sectionOf(grid: LazyGridState, starts: List<Int>): Int {
    val first = grid.firstVisibleItemIndex
    return starts.indexOfLast { it <= first + 1 }
}

@Composable
internal fun NothingFound(ink: PanelInk, text: String) {
    Column(Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Outlined.Search, null, tint = ink.empty, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(10.dp))
        Text(text, color = ink.empty, fontSize = 16.sp)
    }
}

/**
 * The skin-tone picker (EmojiColorPickerWindow): 6 emoji of 32 dp at
 * 5 + 4·i dp (no tone and the 5 tones), 47 dp high; for the handshake two
 * rows of 5 (one per hand) beside the plain one, 75.66 dp high. Above the
 * emoji, an arrow under it.
 */
@Composable
private fun SkinTonePopup(code: String, look: Look, ink: PanelInk, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val density = LocalDensity.current
    val compound = handshakeTones(stripTones(code)) != null
    val h = if (compound) 11.66.dp + 32.dp * 2 else 15.dp + 32.dp
    val w = 32.dp * 6 + (10 + 4 * 5 + if (compound) 3 else 0).dp
    val dy = with(density) { -(h + 6.dp).roundToPx() }
    val dx = with(density) { -(w / 2 - 22.dp).roundToPx() }
    Popup(offset = IntOffset(dx, dy), onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        SkinTonePicker(code, look, ink, onPick)
    }
}

/** The picker's content (also drawn alone in the screenshots). */
@Composable
internal fun SkinTonePicker(code: String, look: Look, ink: PanelInk, onPick: (String) -> Unit) {
    val base = stripTones(code)
    val compound = handshakeTones(base) != null
    Column(horizontalAlignment = Alignment.Start) {
        Box(Modifier.clip(RoundedCornerShape(8.dp)).background(ink.popup).padding(top = if (compound) 3.dp else 5.dp, bottom = if (compound) 3.dp else 5.dp, start = 5.dp, end = 5.dp)) {
            if (!compound) {
                val sel = SKIN_TONES.indexOf(look.emojiColor[base]) + 1
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    (0..5).forEach { i ->
                        val tone = if (i == 0) null else SKIN_TONES[i - 1]
                        Box(Modifier.size(32.dp).clip(RoundedCornerShape(4.dp)).background(if (i == sel) ink.listSelector else Color.Transparent).clickable {
                            Looks.update { l -> l.copy(emojiColor = if (tone == null) l.emojiColor - base else l.emojiColor + (base to tone)) }
                            onPick(addColorToCode(base, tone))
                        }, contentAlignment = Alignment.Center) { EmojiGlyph(addColorToCode(base, tone), 28.dp) }
                    }
                }
            } else {
                val saved = look.emojiColor[base]?.split("\u200D")
                var left by remember { mutableStateOf(saved?.getOrNull(0)?.let { SKIN_TONES.indexOf(it) } ?: -1) }
                var right by remember { mutableStateOf(saved?.getOrNull(1)?.let { SKIN_TONES.indexOf(it) } ?: -1) }
                fun save() {
                    // EmojiView.java:2823-2836.
                    Looks.update { l ->
                        if (left == -1 && right == -1) l.copy(emojiColor = l.emojiColor - base)
                        else l.copy(emojiColor = l.emojiColor + (base to ((if (left >= 0) SKIN_TONES[left] else "") + "\u200D" + (if (right >= 0) SKIN_TONES[right] else ""))))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(32.dp).clip(RoundedCornerShape(4.dp)).background(if (left == -1 && right == -1) ink.listSelector else Color.Transparent).clickable { left = -1; right = -1; save() },
                        contentAlignment = Alignment.Center) { EmojiGlyph("🤝", 28.dp) }
                    Spacer(Modifier.width(3.dp))
                    Box(Modifier.width(1.dp).height(64.dp).background(ink.listSelector))
                    Spacer(Modifier.width(3.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        listOf(0, 1).forEach { side ->
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                (0..4).forEach { i ->
                                    val on = (if (side == 0) left else right) == i
                                    // Each hand of the handshake in tone i (CompoundEmoji drawables 1-10).
                                    val shown = if (side == 0) "🫱" + SKIN_TONES[i] else "🫲" + SKIN_TONES[i]
                                    Box(Modifier.size(32.dp).clip(RoundedCornerShape(4.dp)).background(if (on) ink.listSelector else Color.Transparent).clickable {
                                        if (side == 0) left = i else right = i
                                        save()
                                    }, contentAlignment = Alignment.Center) { EmojiGlyph(shown, 28.dp) }
                                }
                            }
                        }
                    }
                }
            }
        }
        // The arrow (EmojiColorPickerWindow:188-189): 18 × 6.34 dp under the emoji.
        Box(Modifier.offset(x = 22.dp - 9.dp).size(18.dp, 6.34.dp).clip(androidx.compose.foundation.shape.GenericShape { s, _ ->
            moveTo(0f, 0f); lineTo(s.width, 0f); lineTo(s.width / 2, s.height); close()
        }).background(ink.popup))
    }
}
