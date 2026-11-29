package app.tree.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Reorder
import androidx.compose.material.icons.rounded.SentimentSatisfied
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import app.tree.shared.Looks
import app.tree.shared.UiState
import app.tree.shared.stickerLists
import kotlinx.coroutines.launch
import uniffi.tree_ffi.Pack
import kotlin.math.roundToInt

// "Stickers and Emoji" (StickersActivity.java fillItems:332-430), its
// emoji-pack page (TYPE_EMOJIPACKS), archived sets (ArchivedStickersActivity)
// and the pack sheet (StickersAlert.java). Rows that need the reference's
// servers (Trending Stickers, featured packs, Quick Reaction, masks) are not
// here: see docs/PARITY_SCREENS.md §23.

private fun countText(n: Int, emoji: Boolean) =
    if (emoji) t("이모지 ${n}개", if (n == 1) "$n emoji" else "$n emoji") else t("스티커 ${n}개", if (n == 1) "$n sticker" else "$n stickers")

/** Reference HeaderCell: 15 medium, blue, 21 dp in. */
@Composable
private fun BlueHeader(text: String) {
    Text(text, color = MaterialTheme.colorScheme.primary, fontSize = 15.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.fillMaxWidth().background(extra.card).padding(start = 21.dp, top = 15.dp, end = 21.dp, bottom = 8.dp))
}

/** Reference TextInfoPrivacyCell: 14, grey, on the page background. */
@Composable
private fun InfoShadow(text: String?) {
    Text(text ?: "", color = extra.muted, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().padding(start = 21.dp, top = 10.dp, end = 21.dp, bottom = if (text == null) 6.dp else 17.dp))
}

/** `page`: "stickers" (StickersActivity TYPE_IMAGE), "emoji" (TYPE_EMOJIPACKS), "archived", "archivedEmoji". */
@Composable
fun StickersScreen(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, page: String) {
    val media by model.rich.state.collectAsState()
    val look by Looks.state.collectAsState()
    val scope = rememberCoroutineScope()
    var sheet by remember { mutableStateOf<String?>(null) }
    var suggestAsk by remember { mutableStateOf(false) }
    val emoji = page == "emoji" || page == "archivedEmoji"
    val all = media.packs.filter { it.emojiPack == emoji }
    val active = all.filter { !it.archived }
    val archived = all.filter { it.archived }
    val title = when (page) {
        "emoji" -> t("이모지", "Emoji")
        "archived" -> t("보관한 스티커", "Archived Stickers")
        "archivedEmoji" -> t("보관한 이모지 팩", "Archived Emoji Packs")
        else -> t("스티커와 이모지", "Stickers and Emoji")
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding()) {
        BackHeader(title, { nav.pop() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            if (page == "archived" || page == "archivedEmoji") {
                // ArchivedStickersActivity: the archived sets with an Add button, then the limit text.
                if (archived.isEmpty()) InfoShadow(t("보관한 스티커가 없어요", "No archived stickers"))
                else Column(Modifier.background(extra.card)) {
                    archived.forEachIndexed { i, p ->
                        PackRow(model, platform, p, divider = i < archived.lastIndex, onClick = { sheet = p.id }) {
                            Text(t("추가", "Add"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primary)
                                    .clickable { scope.launch { model.stickerLists.archive(p.id, false) } }.padding(horizontal = 14.dp, vertical = 5.dp))
                        }
                    }
                }
                if (!emoji) InfoShadow(t("스티커 팩은 200개까지 추가할 수 있어요.\n쓰지 않는 팩은 더 추가할 때 보관돼요.", "You can add up to 200 sticker sets.\nUnused sets are archived when you add more."))
                return@Column
            }
            Column(Modifier.background(extra.card)) {
                if (archived.isNotEmpty()) {
                    SettingsRow(if (emoji) t("보관한 이모지 팩", "Archived Emoji Packs") else t("보관한 스티커", "Archived Stickers"), icon = Icons.Outlined.Archive, tile = TreeColors.TileOrange,
                        onClick = { nav.push(Route.Stickers(if (emoji) "archivedEmoji" else "archived")) }) { Text("${archived.size}", color = extra.muted, fontSize = 16.sp) }
                    if (!emoji) RowDivider()
                }
                if (!emoji) {
                    val n = media.packs.count { it.emojiPack && !it.archived }
                    SettingsRow(t("이모지", "Emoji"), icon = Icons.Outlined.EmojiEmotions, tile = TreeColors.TileAmber, onClick = { nav.push(Route.Stickers("emoji")) }) {
                        if (n > 0) Text("$n", color = extra.muted, fontSize = 16.sp)
                    }
                }
            }
            if (!emoji) {
                // StickersBotInfo: our packs are made with BotFather (/newpack).
                InfoShadow(t("BotFather에게 /newpack 이라고 보내 직접 스티커 팩을 만들 수 있어요.", "Artists are welcome to add their own sticker sets using BotFather (/newpack)."))
                BlueHeader(t("설정", "Settings"))
                Column(Modifier.background(extra.card)) {
                    val names = listOf(t("모든 팩", "All Sets"), t("내 팩", "My Sets"), t("안 함", "None"))
                    SettingsRow(t("이모지로 스티커 추천", "Suggest stickers by emoji"), onClick = { suggestAsk = true }) {
                        Text(names[look.suggestStickers], color = MaterialTheme.colorScheme.primary, fontSize = 16.sp)
                    }
                    RowDivider(0.dp)
                    SwitchRow(t("이모지 크게 보기", "Large Emoji"), null, look.bigEmoji) { on -> Looks.update { it.copy(bigEmoji = on) } }
                    RowDivider(0.dp)
                    SwitchRow(t("최근 쓴 팩 앞으로", "Dynamic Pack Order"), null, look.dynamicPackOrder) { on -> Looks.update { it.copy(dynamicPackOrder = on) } }
                }
                InfoShadow(t("최근에 쓴 스티커 팩을 패널 앞쪽에 자동으로 놓아요.", "Automatically place recently used sticker packs at the front of the panel."))
            } else {
                BlueHeader(t("내 이모지 팩", "My emoji packs"))
            }
            if (active.isNotEmpty()) ReorderablePacks(model, platform, active, onOpen = { sheet = it })
            if (emoji) InfoShadow(t("BotFather에게 /newpack 이라고 보내 직접 이모지 팩을 만들 수 있어요.", "Artists are welcome to add their own emoji packs using BotFather (/newpack)."))
            else if (active.isNotEmpty()) InfoShadow(null)
        }
    }
    if (suggestAsk) AlertDialog(
        onDismissRequest = { suggestAsk = false },
        title = { Text(t("이모지로 스티커 추천", "Suggest stickers by emoji")) },
        text = {
            Column {
                listOf(t("모든 팩", "All Sets"), t("내 팩", "My Sets"), t("안 함", "None")).forEachIndexed { i, n ->
                    Row(Modifier.fillMaxWidth().clickable { Looks.update { it.copy(suggestStickers = i) }; suggestAsk = false }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(look.suggestStickers == i, { Looks.update { it.copy(suggestStickers = i) }; suggestAsk = false })
                        Text(n)
                    }
                }
            }
        },
        confirmButton = { TextButton({ suggestAsk = false }) { Text(t("취소", "Cancel")) } },
    )
    sheet?.let { id -> StickerPackSheet(model, platform, id) { sheet = null } }
}

/** StickerSetCell: 58 dp, picture 40 at 13/9, name 16 at 71/9, count 13 at 71/32, options 40 on the right. */
@Composable
private fun PackRow(model: AppModel, platform: TreePlatform, p: Pack, divider: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit, trailing: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().background(extra.card)) {
        Row(Modifier.fillMaxWidth().height(58.dp).clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(13.dp))
            PackSticker(model, platform, p.id, 0, p.items.firstOrNull()?.emoji, 40.dp)
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(p.title, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Text(countText(p.items.size, p.emojiPack), fontSize = 13.sp, color = extra.muted, maxLines = 1)
            }
            trailing()
            Spacer(Modifier.width(10.dp))
        }
        if (divider) HorizontalDivider(Modifier.padding(start = 71.dp), thickness = 0.6.dp, color = extra.divider)
    }
}

/** The packs with their menu (StickersActivity.openStickerSetOptions:628-665) and drag to reorder (StickersReorder). */
@Composable
private fun ReorderablePacks(model: AppModel, platform: TreePlatform, packs: List<Pack>, onOpen: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var reordering by remember { mutableStateOf(false) }
    var order by remember(packs) { mutableStateOf(packs.map { it.id }) }
    var dragging by remember { mutableStateOf<String?>(null) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val rowPx = with(LocalDensity.current) { 58.dp.toPx() }
    val byId = packs.associateBy { it.id }
    Column {
        order.mapNotNull { byId[it] }.forEachIndexed { i, p ->
            val lifted = dragging == p.id
            PackRow(model, platform, p, divider = i < order.lastIndex,
                modifier = if (lifted) Modifier.offset { IntOffset(0, dragY.roundToInt()) } else Modifier,
                onClick = { if (!reordering) onOpen(p.id) }) {
                if (reordering) {
                    Box(Modifier.size(58.dp).pointerInput(p.id) {
                        detectDragGestures(
                            onDragStart = { dragging = p.id; dragY = 0f },
                            onDragEnd = { dragging = null; dragY = 0f; scope.launch { model.stickerLists.reorder(order) } },
                            onDragCancel = { dragging = null; dragY = 0f },
                        ) { change, amount ->
                            change.consume()
                            dragY += amount.y
                            val from = order.indexOf(p.id)
                            val to = (from + (dragY / rowPx).roundToInt()).coerceIn(0, order.lastIndex)
                            if (to != from) {
                                order = order.toMutableList().apply { add(to, removeAt(from)) }
                                dragY -= (to - from) * rowPx
                            }
                        }
                    }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.DragHandle, t("끌어서 순서 바꾸기", "Drag to reorder"), tint = extra.muted) }
                } else {
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        Box(Modifier.size(40.dp).clip(CircleShape).clickable { menu = true }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.MoreVert, t("메뉴", "Options"), tint = extra.muted)
                        }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text(t("보관", "Archive")) }, leadingIcon = { Icon(Icons.Outlined.Archive, null) }, onClick = {
                                menu = false
                                scope.launch { if (model.stickerLists.archive(p.id, true)) model.notice(t("스티커를 보관했어요.", "Stickers archived.")) }
                            })
                            DropdownMenuItem({ Text(t("링크 복사", "Copy link")) }, leadingIcon = { Icon(Icons.Outlined.Link, null) }, onClick = {
                                menu = false; platform.copy(p.link); model.notice(t("링크를 복사했어요", "Link copied to clipboard"))
                            })
                            DropdownMenuItem({ Text(t("순서 바꾸기", "Reorder")) }, leadingIcon = { Icon(Icons.Rounded.Reorder, null) }, onClick = { menu = false; reordering = true })
                            DropdownMenuItem({ Text(t("삭제", "Remove"), color = extra.danger) }, leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = extra.danger) }, onClick = {
                                menu = false
                                scope.launch { if (model.rich.removePack(p.id)) model.notice(t("스티커를 지웠어요.", "Stickers removed.")) }
                            })
                        }
                    }
                }
            }
        }
        if (reordering) TextButton({ reordering = false; scope.launch { model.stickerLists.reorder(order) } }, Modifier.align(Alignment.End).padding(end = 8.dp)) { Text(t("완료", "Done")) }
    }
}

private object BottomOfWindow : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) = IntOffset.Zero
}

/**
 * The pack sheet (StickersAlert): the title, its menu (Share / Copy Link,
 * StickersAlert.java:1124-1125), the stickers 5 to a row 82 dp high
 * (:745-751), and the bottom button "Remove N stickers" in red, or "Add N
 * stickers" for an archived set (:1550-1630).
 */
@Composable
internal fun StickerPackSheet(model: AppModel, platform: TreePlatform, id: String, onClose: () -> Unit) {
    val media by model.rich.state.collectAsState()
    val scope = rememberCoroutineScope()
    val p = media.packs.firstOrNull { it.id == id } ?: return
    var menu by remember { mutableStateOf(false) }
    Popup(popupPositionProvider = BottomOfWindow, onDismissRequest = onClose, properties = PopupProperties(focusable = true)) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.3f)).clickable(onClick = onClose), contentAlignment = Alignment.BottomCenter) {
            Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)).background(extra.card).clickable(enabled = false) {}.navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().height(50.dp).padding(start = 17.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(p.title, fontSize = 20.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Box {
                        Box(Modifier.size(48.dp).clip(CircleShape).clickable { menu = true }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.MoreVert, t("메뉴", "Options"), tint = extra.muted) }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text(t("링크 복사", "Copy Link")) }, leadingIcon = { Icon(Icons.Outlined.Link, null) }, onClick = {
                                menu = false; platform.copy(p.link); model.notice(t("링크를 복사했어요", "Link copied to clipboard"))
                            })
                        }
                    }
                }
                HorizontalDivider(thickness = 0.6.dp, color = extra.divider)
                LazyVerticalGrid(GridCells.Fixed(5), Modifier.weight(1f, fill = false).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)) {
                    items(p.items.size) { i ->
                        Box(Modifier.height(82.dp), contentAlignment = Alignment.Center) { PackSticker(model, platform, p.id, i, p.items[i].emoji, 66.dp) }
                    }
                }
                HorizontalDivider(thickness = 0.6.dp, color = extra.divider)
                val n = p.items.size
                val add = p.archived
                val label = if (p.emojiPack) {
                    if (add) t("이모지 ${n}개 추가", if (n == 1) "Add emoji" else "Add $n emoji") else t("이모지 ${n}개 삭제", if (n == 1) "Remove emoji" else "Remove $n emoji")
                } else {
                    if (add) t("스티커 ${n}개 추가", if (n == 1) "Add sticker" else "Add $n stickers") else t("스티커 ${n}개 삭제", if (n == 1) "Remove sticker" else "Remove $n stickers")
                }
                Box(Modifier.fillMaxWidth().height(48.dp).clickable {
                    onClose()
                    scope.launch {
                        if (add) model.stickerLists.archive(p.id, false)
                        else if (model.rich.removePack(p.id)) model.notice(t("스티커를 지웠어요.", "Stickers removed."))
                    }
                }, contentAlignment = Alignment.Center) {
                    // featuredStickers_addButton (blue) to add, text_RedBold to remove.
                    Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (add) MaterialTheme.colorScheme.primary else if (isDarkTheme) Color(0xFFEE686F) else Color(0xFFCC4747))
                }
            }
        }
    }
}
