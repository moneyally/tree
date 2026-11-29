package app.tree.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.GifBox
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.TrendingUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.tree.shared.AppModel
import app.tree.shared.Chat
import app.tree.shared.RichState
import app.tree.shared.stickerLists
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// The sticker and GIF pages of the panel (EmojiView.java) and the long-press
// preview (ContentPreviewViewer.java).

/** A sticker picture from the shared cache; its emoji while it loads. */
@Composable
internal fun PackSticker(model: AppModel, platform: TreePlatform, pack: String, index: Int, emoji: String?, size: Dp, modifier: Modifier = Modifier) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val img by rememberImage(platform, "sticker:$pack:$index", px) { model.rich.stickerImage(pack, index) }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        val b = img
        if (b != null) Image(b, emoji, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else EmojiGlyph(emoji ?: "🙂", size * 0.5f)
    }
}

private sealed class StickerRow {
    data object Search : StickerRow()
    data class Header(val key: String, val title: String, val pack: String?) : StickerRow()
    data class Item(val pack: String, val index: Int, val emoji: String?, val recent: Boolean) : StickerRow()
}

/** The stickers page: Favorites, Recently Used, then each pack (EmojiView.java:7190-7290). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun StickersPage(
    model: AppModel, platform: TreePlatform, media: RichState, chat: Chat, ink: PanelInk, searchFocus: Int,
    onPack: (String) -> Unit, onBotFather: () -> Unit, onPreview: (PanelPreview) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val lists by model.stickerLists.state.collectAsState()
    val packs = media.packs.filter { !it.emojiPack && !it.archived }
    val known = media.packs.associateBy { it.id }
    var query by remember { mutableStateOf("") }
    var clearAsk by remember { mutableStateOf(false) }
    fun emojiOf(pack: String, i: Int) = known[pack]?.items?.getOrNull(i)?.emoji
    val rows = remember(packs, lists, query) {
        buildList {
            add(StickerRow.Search)
            if (query.isNotBlank()) {
                // Search: stickers whose emoji matches the keywords, and packs whose title matches.
                val emoji = EmojiKeywords.search(query, emptyList()).toSet()
                val q = query.trim().lowercase()
                packs.forEach { p ->
                    val titleHit = p.title.lowercase().contains(q)
                    p.items.forEachIndexed { i, it -> if (titleHit || it.emoji.replace("\uFE0F", "") in emoji) add(StickerRow.Item(p.id, i, it.emoji, false)) }
                }
            } else {
                if (lists.faves.isNotEmpty()) {
                    add(StickerRow.Header("fav", t("즐겨찾기", "Favorites"), null))
                    lists.faves.forEach { add(StickerRow.Item(it.pack, it.index.toInt(), emojiOf(it.pack, it.index.toInt()), false)) }
                }
                if (lists.recent.isNotEmpty()) {
                    add(StickerRow.Header("recent", t("최근 사용", "Recently Used"), null))
                    lists.recent.forEach { add(StickerRow.Item(it.pack, it.index.toInt(), emojiOf(it.pack, it.index.toInt()), true)) }
                }
                packs.forEach { p ->
                    add(StickerRow.Header("p:" + p.id, p.title, p.id))
                    p.items.forEachIndexed { i, it -> add(StickerRow.Item(p.id, i, it.emoji, false)) }
                }
            }
        }
    }
    val starts = remember(rows) { rows.withIndex().filter { it.value is StickerRow.Header }.associate { (it.value as StickerRow.Header).key to it.index } }
    val grid = rememberLazyGridState()
    val current by remember(rows) { derivedStateOf { starts.entries.lastOrNull { it.value <= grid.firstVisibleItemIndex + 1 }?.key } }
    val nothing = packs.isEmpty() && lists.faves.isEmpty() && lists.recent.isEmpty()
    Box(Modifier.fillMaxSize()) {
        if (nothing && query.isBlank()) {
            // No stickers yet: how to get some (kept from the earlier "+" tab; the reference points to its @stickers bot, StickersBotInfo).
            Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
                BotFatherAvatar(56.dp)
                Text(t("스티커 팩은 BotFather에게 만들거나 링크로 추가해요.", "Make sticker packs or add one by link with BotFather."), color = ink.empty, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                PillButton(t("BotFather에게 가기", "Open BotFather"), onBotFather)
            }
            return@Box
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Columns: width / 72 dp (EmojiView.java:7195); top padding 36 for the strip (:2324).
            val span = maxOf(1, (maxWidth / 72.dp).toInt())
            LazyVerticalGrid(GridCells.Fixed(span), Modifier.fillMaxSize().padding(top = if (query.isBlank()) 36.dp else 0.dp), state = grid) {
                rows.forEachIndexed { idx, r ->
                    when (r) {
                        StickerRow.Search -> item(key = "search", span = { GridItemSpan(maxLineSpan) }) {
                            PanelSearchField(ink, t("스티커 팩 검색", "Search sticker sets"), query, { query = it }, searchFocus)
                        }
                        is StickerRow.Header -> item(key = r.key, span = { GridItemSpan(maxLineSpan) }) {
                            when {
                                r.key == "recent" -> SectionTitle(r.title, ink, start = 15.dp, icon = Icons.Rounded.Close, iconLabel = t("최근 스티커 지우기", "Clear recent stickers"), onIcon = { clearAsk = true })
                                r.pack != null -> SectionTitle(r.title, ink, start = 15.dp, onClick = { onPack(r.pack) })
                                else -> SectionTitle(r.title, ink, start = 15.dp)
                            }
                        }
                        is StickerRow.Item -> item(key = "s$idx:${r.pack}:${r.index}") {
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp)).combinedClickable(
                                    onClick = { scope.launch { model.stickerLists.send(chat.id, r.pack, r.index) } },
                                    onLongClick = { onPreview(PanelPreview.Sticker(r.pack, r.index, r.emoji, r.recent)) },
                                ).padding(3.dp),
                                contentAlignment = Alignment.Center,
                            ) { PackSticker(model, platform, r.pack, r.index, r.emoji, 66.dp) }
                        }
                    }
                }
                if (query.isNotBlank() && rows.size == 1) item(span = { GridItemSpan(maxLineSpan) }) { NothingFound(ink, t("스티커가 없어요", "No stickers found")) }
            }
        }
        // The 36 dp strip (StickerTabView 33 × 36, picture 26 dp radius 6, icon 24; container 9.5 dp in).
        if (query.isBlank()) Row(Modifier.fillMaxWidth().height(36.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 9.5.dp), verticalAlignment = Alignment.CenterVertically) {
            fun go(k: String) { starts[k]?.let { scope.launch { grid.scrollToItem(it) } } }
            if (lists.faves.isNotEmpty()) StickerStripTab(current == "fav", ink, t("즐겨찾기", "Favorites"), { go("fav") }) {
                Icon(Icons.Outlined.StarBorder, null, tint = if (current == "fav") ink.iconSelected else ink.icon, modifier = Modifier.size(24.dp))
            }
            if (lists.recent.isNotEmpty()) StickerStripTab(current == "recent", ink, t("최근", "Recent"), { go("recent") }) {
                Icon(Icons.Outlined.AccessTime, null, tint = if (current == "recent") ink.iconSelected else ink.icon, modifier = Modifier.size(24.dp))
            }
            packs.forEach { p ->
                StickerStripTab(current == "p:" + p.id, ink, p.title, { go("p:" + p.id) }) {
                    PackSticker(model, platform, p.id, 0, p.items.firstOrNull()?.emoji, 26.dp, Modifier.clip(RoundedCornerShape(6.dp)))
                }
            }
        }
    }
    if (clearAsk) AlertDialog(
        onDismissRequest = { clearAsk = false },
        title = { Text(t("최근 스티커 지우기", "Clear recent stickers")) },
        text = { Text(t("최근에 쓴 스티커를 모두 지울까요?", "Do you want to clear all your recent stickers?")) },
        confirmButton = { TextButton({ clearAsk = false; scope.launch { model.stickerLists.clearRecent() } }) { Text(t("지우기", "Clear")) } },
        dismissButton = { TextButton({ clearAsk = false }) { Text(t("취소", "Cancel")) } },
    )
}

@Composable
private fun StickerStripTab(selected: Boolean, ink: PanelInk, label: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.width(33.dp).height(36.dp).clickable(onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        if (selected) Box(Modifier.size(30.dp).clip(CircleShape).background(ink.selector))
        content()
    }
}

// --- GIFs ---

private sealed class GifCell {
    data class Saved(val g: uniffi.tree_ffi.SavedGifInfo) : GifCell()
    data class Found(val g: uniffi.tree_ffi.GifResult) : GifCell()
    val aspect: Float get() = when (this) {
        is Saved -> ratio(g.width, g.height)
        is Found -> ratio(g.width, g.height)
    }
    private fun ratio(w: UInt?, h: UInt?): Float = if (w != null && h != null && w > 0u && h > 0u) (w.toFloat() / h.toFloat()).coerceIn(0.4f, 3f) else 1f
}

/**
 * Rows of GIFs about 100 dp high, each row filling the width
 * (ExtendedGridLayoutManager, preferredRowSize 100 dp; 2 dp between,
 * EmojiView.java:2060-2066).
 */
private fun flowRows(cells: List<GifCell>, widthDp: Float, gap: Float = 2f): List<Pair<Float, List<Pair<GifCell, Float>>>> {
    val out = ArrayList<Pair<Float, List<Pair<GifCell, Float>>>>()
    var row = ArrayList<GifCell>()
    var sum = 0f
    fun flush(fill: Boolean) {
        if (row.isEmpty()) return
        val gaps = gap * (row.size - 1)
        val h = if (fill) (widthDp - gaps) / row.sumOf { it.aspect.toDouble() }.toFloat() else 100f
        out.add(h to row.map { it to it.aspect * h })
        row = ArrayList(); sum = 0f
    }
    for (c in cells) {
        row.add(c); sum += c.aspect * 100f
        if (sum + gap * (row.size - 1) >= widthDp) flush(true)
    }
    flush(false)
    return out
}

/** The GIF page: saved GIFs, Trending GIFs, a search with the reference's emoji categories (EmojiView.java:990-1030, 5836-5880). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GifPage(model: AppModel, platform: TreePlatform, chat: Chat, ink: PanelInk, searchFocus: Int, onPreview: (PanelPreview) -> Unit) {
    val scope = rememberCoroutineScope()
    val lists by model.stickerLists.state.collectAsState()
    val media by model.rich.state.collectAsState()
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { model.stickerLists.loadTrending() }
    val words = query.ifBlank { category ?: "" }
    var searched by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(words) {
        if (words.isBlank()) { searched = null; return@LaunchedEffect }
        delay(350)
        model.rich.searchGifs(words)
        searched = words
    }
    val list = rememberLazyListState()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth.value
        val searching = words.isNotBlank()
        val savedRows = remember(lists.savedGifs, w) { flowRows(lists.savedGifs.map { GifCell.Saved(it) }, w) }
        val trendRows = remember(lists.trending, w) { flowRows(lists.trending.map { GifCell.Found(it) }, w) }
        val foundRows = remember(media.gifs, w) { flowRows(media.gifs.map { GifCell.Found(it) }, w) }
        LazyColumn(Modifier.fillMaxSize(), state = list) {
            item(key = "search") {
                PanelSearchField(ink, t("GIF 검색", "Search GIFs"), query, { query = it; category = null }, searchFocus) {
                    // Categories inside the box: Recent, Trending, then the GIF emoji (StickerCategoriesListView / gifSearchEmojies).
                    Row(Modifier.widthIn(max = 220.dp).horizontalScroll(rememberScrollState()).padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (lists.savedGifs.isNotEmpty()) StripTab(!searching && category == null, ink, t("최근", "Recent"), { category = null; scope.launch { list.scrollToItem(0) } }) {
                            Icon(Icons.Outlined.AccessTime, null, tint = ink.icon, modifier = Modifier.size(20.dp))
                        }
                        StripTab(false, ink, t("인기 GIF", "Trending GIFs"), { category = null; scope.launch { list.scrollToItem(1 + savedRows.size) } }) {
                            Icon(Icons.Outlined.TrendingUp, null, tint = ink.icon, modifier = Modifier.size(20.dp))
                        }
                        GIF_SEARCH_EMOJI.forEach { e ->
                            StripTab(category == e, ink, e, { category = if (category == e) null else e }) { EmojiGlyph(e, 20.dp) }
                        }
                    }
                }
            }
            fun rows(r: List<Pair<Float, List<Pair<GifCell, Float>>>>, tag: String) = r.forEachIndexed { i, (h, cells) ->
                item(key = "$tag$i") {
                    Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        cells.forEach { (c, cw) -> GifTile(model, platform, c, cw.dp, h.dp, chat, onPreview) }
                    }
                }
            }
            if (searching) {
                rows(foundRows, "f")
                if (searched == words && media.gifs.isEmpty()) item { NothingFound(ink, t("GIF가 없어요", "No GIFs found")) }
            } else {
                rows(savedRows, "s")
                item(key = "trendTitle") { SectionTitle(t("인기 GIF", "Trending GIFs"), ink, start = 15.dp) }
                rows(trendRows, "t")
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GifTile(model: AppModel, platform: TreePlatform, c: GifCell, w: Dp, h: Dp, chat: Chat, onPreview: (PanelPreview) -> Unit) {
    val scope = rememberCoroutineScope()
    val px = with(LocalDensity.current) { maxOf(w, h).roundToPx() }
    val (key, load) = when (c) {
        is GifCell.Saved -> "gifsaved:${c.g.id}" to suspend { model.stickerLists.gifBytes(c.g.id, true) }
        is GifCell.Found -> ("gif:" + (c.g.preview ?: c.g.media)) to suspend { model.rich.gifPreview(c.g) }
    }
    val img by rememberImage(platform, key, px) { load() }
    Box(
        Modifier.size(w, h).background(panelInk().searchBox).combinedClickable(
            onClick = {
                scope.launch {
                    when (c) {
                        is GifCell.Saved -> model.stickerLists.sendSavedGif(chat.id, c.g.id)
                        is GifCell.Found -> model.stickerLists.sendGif(chat.id, c.g)
                    }
                }
            },
            onLongClick = { onPreview(if (c is GifCell.Saved) PanelPreview.SavedGif(c.g) else PanelPreview.FoundGif((c as GifCell.Found).g)) },
        ),
    ) { img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
}

// --- the long-press preview ---

/** Places a popup at the window's top-left corner (the preview covers the whole window). */
private object WindowTopLeft : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) = IntOffset.Zero
}

/**
 * ContentPreviewViewer: the window dims (black 0x71 at alpha 180,
 * ContentPreviewViewer.java:345, 2067), the sticker shows at
 * min(width, height) / 1.8 (a GIF at min − 40 dp, :2075-2082) with its
 * emoji 24 dp above it (:1804, :2137-2141), and the menu under it in the
 * reference order (:714-770 stickers, :1029-1062 GIFs).
 */
@Composable
internal fun ContentPreview(model: AppModel, platform: TreePlatform, chat: Chat, p: PanelPreview, ink: PanelInk, onPack: (String) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val lists by model.stickerLists.state.collectAsState()
    val media by model.rich.state.collectAsState()
    Popup(popupPositionProvider = WindowTopLeft, onDismissRequest = onClose, properties = PopupProperties(focusable = true)) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black.copy(alpha = (0x71 / 255f) * (180 / 255f))).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
            val side = minOf(maxWidth, maxHeight)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val items = ArrayList<Triple<ImageVector, String, () -> Unit>>()
                when (p) {
                    is PanelPreview.Sticker -> {
                        p.emoji?.let { EmojiGlyph(it, 28.dp); Spacer(Modifier.height(6.dp)) }
                        PackSticker(model, platform, p.pack, p.index, p.emoji, side / 1.8f)
                        val inFavs = lists.faves.any { it.pack == p.pack && it.index.toInt() == p.index }
                        items += Triple(Icons.AutoMirrored.Rounded.Send, t("스티커 보내기", "Send Sticker")) { scope.launch { model.stickerLists.send(chat.id, p.pack, p.index) } }
                        items += Triple(if (inFavs) Icons.Rounded.StarBorder else Icons.Rounded.Star, if (inFavs) t("즐겨찾기에서 빼기", "Delete from Favorites") else t("즐겨찾기에 추가", "Add to Favorites")) {
                            scope.launch {
                                val replaced = model.stickerLists.fave(p.pack, p.index, remove = inFavs)
                                model.notice(when {
                                    inFavs -> t("즐겨찾기에서 뺐어요", "Sticker was removed from Favorites")
                                    replaced == true -> t("스티커 ${lists.faveLimit}개 한도에 닿았어요. 가장 오래된 것을 바꿨어요", "Limit of ${lists.faveLimit} Stickers Reached. An older sticker was replaced with this one")
                                    else -> t("즐겨찾기에 추가했어요", "Sticker was added to Favorites")
                                })
                            }
                        }
                        if (media.packs.any { it.id == p.pack }) items += Triple(Icons.Outlined.Collections, t("팩 보기", "View Pack")) { onPack(p.pack) }
                        if (p.recent) items += Triple(Icons.Outlined.Delete, t("최근에서 지우기", "Delete from Recent")) {
                            scope.launch { model.stickerLists.removeRecent(p.pack, p.index); model.notice(t("최근에서 지웠어요", "Sticker was removed from Recent")) }
                        }
                    }
                    is PanelPreview.SavedGif -> {
                        GifBig(model, platform, "gifsaved:${p.gif.id}", side - 40.dp, p.gif.width, p.gif.height) { model.stickerLists.gifBytes(p.gif.id, false) }
                        items += Triple(Icons.AutoMirrored.Rounded.Send, t("GIF 보내기", "Send GIF")) { scope.launch { model.stickerLists.sendSavedGif(chat.id, p.gif.id) } }
                        items += Triple(Icons.Outlined.Delete, t("삭제", "Delete")) { scope.launch { model.stickerLists.removeSavedGif(p.gif.id) } }
                    }
                    is PanelPreview.FoundGif -> {
                        GifBig(model, platform, "gif:" + p.gif.media, side - 40.dp, p.gif.width, p.gif.height) { model.rich.gifPreview(p.gif) }
                        items += Triple(Icons.AutoMirrored.Rounded.Send, t("GIF 보내기", "Send GIF")) { scope.launch { model.stickerLists.sendGif(chat.id, p.gif) } }
                        items += Triple(Icons.Outlined.GifBox, t("GIF에 저장", "Save to GIFs")) { scope.launch { model.stickerLists.saveFound(p.gif) } }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Column(Modifier.widthIn(min = 196.dp).clip(RoundedCornerShape(10.dp)).background(ink.popup).padding(vertical = 6.dp)) {
                    items.forEach { (icon, label, act) ->
                        Row(Modifier.widthIn(min = 196.dp).height(48.dp).clickable { onClose(); act() }.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(icon, null, tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), modifier = Modifier.size(24.dp))
                            Spacer(Modifier.width(18.dp))
                            Text(label, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GifBig(model: AppModel, platform: TreePlatform, key: String, side: Dp, w: UInt?, h: UInt?, load: suspend () -> ByteArray?) {
    val ratio = if (w != null && h != null && w > 0u && h > 0u) w.toFloat() / h.toFloat() else 1f
    val (bw, bh) = if (ratio >= 1f) side to side / ratio else side * ratio to side
    val px = with(LocalDensity.current) { side.roundToPx() }
    val img by rememberImage(platform, key, px) { load() }
    Box(Modifier.size(bw, bh).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.2f))) {
        img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}
