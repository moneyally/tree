package app.tree.ui

import app.tree.shared.webapp.LaunchKind
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Forward
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ArrowOutward
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tree.shared.AppModel
import app.tree.shared.BotKit
import app.tree.shared.Chat
import app.tree.shared.UiState
import app.tree.shared.urlOpened
import kotlinx.coroutines.launch
import uniffi.tree_ffi.BotButton
import uniffi.tree_ffi.InlineResultInfo
import uniffi.tree_ffi.KeyButtonInfo
import uniffi.tree_ffi.Message

// Bots in the chat, the people's side: inline buttons of every kind, the
// reply keyboard panel (reference BotKeyboardView), ForceReply, inline
// results above the input (MentionsContainerView, ContextLinkCell,
// BotSwitchCell), games, dice and "via @bot". Values from the reference
// source with file:line; the icons are Material icons (never the
// reference's drawables).

/** BotKeyboardView colours (ThemeColors.java:491,507-509; night.attheme:27,47,78,330). */
private class KeyColors(val panel: Color, val button: Color, val pressed: Color, val text: Color)

@Composable
private fun keyColors(): KeyColors = if (extra.dark) KeyColors(Color(0xFF1E1E1F), Color(0xFF2C2C2E), Color(0xFF49494B), Color.White)
else KeyColors(Color(0xFFF0F2F5), Color(0x66BCC3C8), Color(0x66808C94), Color(0xF0444444))

/** BotSwitchCell text (ThemeColors.java:691, night.attheme:164). */
@Composable
private fun switchColor(): Color = if (extra.dark) Color(0xFF79C4FC) else Color(0xFF4391CC)

/** The corner icon of an inline button (BotButton.java:217-238: right - 3dp, top + 3dp). */
private fun buttonIcon(b: BotButton) = when (b.kind) {
    "url" -> Icons.Rounded.ArrowOutward
    "switch" -> Icons.AutoMirrored.Rounded.Forward
    "copy" -> Icons.Rounded.ContentCopy
    "web_app" -> Icons.Rounded.Apps
    "game" -> Icons.Rounded.SportsEsports
    else -> null
}

/**
 * A bot's inline buttons under its message (or a person's message "via
 * @bot"), as [InlineKeyboard] draws them, with the kind's corner icon.
 * A press does what the reference's didPressedBotButton does: callback and
 * game to the bot, url after "Open Link?" (OpenUrlAlert2), copy to the
 * clipboard ("%s" copied to clipboard, ExactTextCopied), switch inline into
 * this chat's input or a chat to pick.
 */
@Composable
fun BotInlineButtons(model: AppModel, platform: TreePlatform, state: UiState, chat: Chat, m: Message, nav: TreeNav) {
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    var opening by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf<BotKit.Press.Switch?>(null) }
    opening?.let { url -> OpenLinkDialog(url, onClose = { opening = null }) { opening = null; runCatching { uri.openUri(url) } } }
    picking?.let { sw -> SwitchPickDialog(state, sw.kinds, onClose = { picking = null }) { target ->
        picking = null
        scope.launch { model.saveDraft(target.id, sw.text); nav.push(Route.Chat(target.id)) }
    } }
    val rows = m.buttons
    // The service background: day as the date chip, night chat_serviceBackground (night.attheme:218).
    val service = if (extra.dark) Color(0x96373737) else Color(0x66000000)
    // Under the bubble: past the avatar column in groups, at the bubble's edge in a 1:1 chat.
    val mine = m.sender == model.session?.memberId()
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.TopEnd else Alignment.TopStart) {
    Column(Modifier.padding(start = if (chat.others > 1 && !mine) 44.dp else 6.dp, end = if (mine) 6.dp else 0.dp).width(300.dp).padding(top = 2.5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                row.forEach { b ->
                    Box(
                        Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(6.75.dp)).background(service)
                            .clickable {
                                scope.launch {
                                    when (val r = model.botKit.press(state, chat.id, m, b)) {
                                        is BotKit.Press.OpenUrl -> opening = r.url
                                        // A mini app (MiniAppLaunch.kt): its sheet, with a query id the bot may answer.
                                        is BotKit.Press.WebApp -> model.openWebAppButton(r.bot, r.url, chat.id, r.text, LaunchKind.INLINE_BUTTON)
                                        is BotKit.Press.Copied -> { platform.copy(r.text); model.notice(t("\"${r.text}\"을(를) 클립보드에 복사했어요", "\"${r.text}\" copied to clipboard")) }
                                        is BotKit.Press.Switch -> if (r.pick) picking = r else model.botKit.setInput(r.text)
                                        else -> {}
                                    }
                                }
                            }.padding(horizontal = 7.5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(b.text, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        buttonIcon(b)?.let { Icon(it, null, tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(top = 3.dp).size(10.dp)) }
                    }
                }
            }
        }
    }
    }
}

/** A chat to put "@bot query" into (switch_inline_query, `_chosen_chat` limits the kinds). */
@Composable
private fun SwitchPickDialog(state: UiState, kinds: List<String>?, onClose: () -> Unit, onPick: (Chat) -> Unit) {
    val targets = state.chats.filter { it.status == "accepted" }.filter { c ->
        val k = kinds?.filter { it.isNotEmpty() }
        if (k.isNullOrEmpty()) true else (c.others <= 1 && ("users" in k || "bots" in k)) || (c.others > 1 && ("groups" in k || "channels" in k))
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(t("대화 선택", "Choose a chat")) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(targets, key = { it.id }) { c ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onPick(c) }.padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(c.title, c.peer ?: c.id, 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(c.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onClose) { Text(t("취소", "Cancel")) } },
    )
}

/** The input's bot keyboard button (ChatActivityEnterView.java:3940-3984, 11502-11524): a keyboard icon while the panel is open. */
@Composable
internal fun BotKeyboardToggle(model: AppModel, tint: Color) {
    val bk by model.botKit.state.collectAsState()
    if (bk.keyboard == null) return
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(22.dp)).clickable { model.botKit.toggleKeyboard() }, contentAlignment = Alignment.Center) {
        Icon(if (bk.keyboardOpen) Icons.Rounded.Keyboard else Icons.Rounded.GridView, t("봇 키보드", "Bot keyboard"), tint = tint, modifier = Modifier.size(24.dp))
    }
}

/**
 * The reply keyboard (BotKeyboardView.java): rows 8 dp from the edges and
 * 4 dp apart (BORDER_MARGIN, MIDDLE_MARGIN), buttons 44 dp high when
 * `resize_keyboard`, else the rows share the keyboard's height (200 dp by
 * default, ChatActivityEnterView.java:3623); 14 sp Medium text; corners 21 dp
 * on the outside (INPUT_KEYBOARD_RADIUS 29 − 8) and 11 dp inside.
 */
@Composable
internal fun BotKeyboardPanel(model: AppModel, platform: TreePlatform, state: UiState, chat: Chat) {
    val bk by model.botKit.state.collectAsState()
    val kb = bk.keyboard ?: return
    if (!bk.keyboardOpen) return
    val c = keyColors()
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    var asking by remember { mutableStateOf<KeyButtonInfo?>(null) }
    var polling by remember { mutableStateOf(false) }
    val full = 200.dp
    val rowsN = kb.rows.size
    val buttonH = if (kb.resize) 44.dp else maxOf(44.dp, (full - 16.dp - 4.dp * (rowsN - 1)) / rowsN)
    val height = if (kb.resize) buttonH * rowsN + 16.dp + 4.dp * (rowsN - 1) else full
    Column(
        Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(29.dp)).background(c.panel).heightIn(max = height)
            .verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        kb.rows.forEachIndexed { r, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEachIndexed { col, b ->
                    val top = r == 0; val bottom = r == rowsN - 1; val left = col == 0; val right = col == row.lastIndex
                    val shape = RoundedCornerShape(
                        topStart = if (top && left) 21.dp else 11.dp, topEnd = if (top && right) 21.dp else 11.dp,
                        bottomEnd = if (bottom && right) 21.dp else 11.dp, bottomStart = if (bottom && left) 21.dp else 11.dp,
                    )
                    // Styles (BotKeyboardView.java:244-255): primary, danger, success at 80 %, white text.
                    val bg = when (b.style) {
                        "primary" -> Color(0xFF3390EC).copy(alpha = 0.8f)
                        "danger" -> Color(0xFFDB4646).copy(alpha = 0.8f)
                        "success" -> Color(0xFF40B135).copy(alpha = 0.8f)
                        else -> c.button
                    }
                    Box(
                        Modifier.weight(1f).height(buttonH).clip(shape).background(bg).clickable {
                            when (b.request) {
                                "" -> scope.launch { model.botKit.pressKey(chat.id, r, col) }
                                // A keyboard button's mini app: sendData goes back to this chat (MiniAppLaunch.kt).
                                "web_app" -> b.url?.let { u -> scope.launch { botOfChat(state, chat)?.let { bot -> model.openWebAppButton(bot, u, chat.id, b.text, LaunchKind.KEYBOARD) } } }
                                "poll" -> polling = true
                                else -> asking = b
                            }
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(b.text, color = if (b.style != null) Color.White else c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 6.dp))
                        if (b.request == "web_app") Icon(Icons.Rounded.Apps, null, tint = c.text, modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 8.dp).size(12.dp))
                    }
                }
            }
        }
    }
    asking?.let { b -> KeyRequestDialog(model, platform, state, chat, b) { asking = null } }
    if (polling) PollDialog(model, state, chat) { polling = false }
}

/** request_location (ShareYouLocationTitle/Info), request_contact (our contact card), request_users, request_chat. */
@Composable
private fun KeyRequestDialog(model: AppModel, platform: TreePlatform, state: UiState, chat: Chat, b: KeyButtonInfo, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    when (b.request) {
        "location" -> AlertDialog(
            onDismissRequest = onDone,
            title = { Text(t("위치를 공유할까요?", "Share your location?")) },
            text = { Text(t("현재 위치를 봇에게 보냅니다.", "This will send your current location to the bot.")) },
            confirmButton = { TextButton(onClick = {
                onDone()
                platform.currentLocation { loc ->
                    if (loc == null) model.notice(t("현재 위치를 확인할 수 없어요", "App was unable to determine your current location"))
                    else scope.launch { model.botKit.shareLocation(chat.id, loc.first, loc.second, loc.third) }
                }
            }) { Text("OK") } },
            dismissButton = { TextButton(onClick = onDone) { Text(t("취소", "Cancel")) } },
        )
        // The reference shares a phone number; Secretgram has none: the person's own contact card.
        "contact" -> AlertDialog(
            onDismissRequest = onDone,
            title = { Text(t("연락처를 공유할까요?", "Share your contact?")) },
            text = { Text(t("봇이 내 Secretgram 계정을 알게 됩니다. 전화번호는 없어요.", "The bot will know your Secretgram account. There is no phone number.")) },
            confirmButton = { TextButton(onClick = {
                onDone()
                val kb = model.botKit.state.value.keyboard ?: return@TextButton
                val r = kb.rows.indexOfFirst { it.contains(b) }
                if (r >= 0) scope.launch { model.botKit.pressKey(chat.id, r, kb.rows[r].indexOf(b)) }
            }) { Text("OK") } },
            dismissButton = { TextButton(onClick = onDone) { Text(t("취소", "Cancel")) } },
        )
        "users" -> {
            var picked by remember { mutableStateOf(setOf<String>()) }
            val people = state.contacts
            AlertDialog(
                onDismissRequest = onDone,
                title = { Text(if (b.maxUsers > 1u) t("사용자 선택", "Choose Users") else t("사용자 선택", "Choose User")) },
                text = {
                    LazyColumn(Modifier.heightIn(max = 420.dp)) {
                        items(people, key = { it.account }) { p ->
                            Row(Modifier.fillMaxWidth().clickable {
                                picked = if (p.account in picked) picked - p.account else if (picked.size < b.maxUsers.toInt()) picked + p.account else picked
                            }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(p.account in picked, null)
                                Spacer(Modifier.width(8.dp))
                                Avatar(p.name.ifBlank { p.account.take(6) }, p.account, 36.dp)
                                Spacer(Modifier.width(10.dp))
                                Text(p.name.ifBlank { p.account.take(8) }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                },
                confirmButton = { TextButton(enabled = picked.isNotEmpty(), onClick = {
                    val list = people.filter { it.account in picked }
                    onDone()
                    scope.launch { model.botKit.shareUsers(chat.id, b.requestId, list.map { it.account }, list.map { it.name }) }
                }) { Text(t("보내기", "Send")) } },
                dismissButton = { TextButton(onClick = onDone) { Text(t("취소", "Cancel")) } },
            )
        }
        "chat" -> SwitchPickDialog(state, if (b.channel) listOf("channels") else listOf("groups"), onClose = onDone) { c ->
            onDone()
            scope.launch { model.botKit.shareChat(chat.id, b.requestId, c.id, c.title) }
        }
        else -> onDone()
    }
}

/** "via @bot" (reference ViaBot "via"), in the name line's colour. */
@Composable
internal fun ViaLine(model: AppModel, account: String, color: Color) {
    var name by remember(account) { mutableStateOf<String?>(null) }
    LaunchedEffect(account) { name = model.botKit.viaName(account) }
    name?.let { Text(t("via @$it", "via @$it"), color = color, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
}

/** A die: the emoji large, its face under it (the server-signed value; unchecked ones say so). */
@Composable
internal fun DiceContent(model: AppModel, chat: Chat, m: Message, textColor: Color) {
    val bk by model.botKit.state.collectAsState()
    LaunchedEffect(m.id) { model.botKit.dice(chat.id, m.id) }
    val d = bk.dice[m.id]
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(min = 96.dp)) {
        Text(m.text ?: d?.emoji ?: "🎲", fontSize = 64.sp, lineHeight = 72.sp)
        if (d != null) Text(d.value.toString() + if (d.verified) "" else " ?", color = textColor, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

/** A game message (ChatMessageCell game block): a coloured line, the title in Medium, the description, the photo. */
@Composable
internal fun GameContent(model: AppModel, platform: TreePlatform, chat: Chat, m: Message, textColor: Color, accent: Color) {
    val bk by model.botKit.state.collectAsState()
    LaunchedEffect(m.id) { model.botKit.game(chat.id, m.id) }
    val g = bk.games[m.id]
    var photo by remember(g?.photo) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(g?.photo) { photo = g?.photo?.let { ref -> model.botKit.picture(ref) }?.let { platform.decodeImage(it, 640) } }
    Row(Modifier.padding(top = 2.dp)) {
        Box(Modifier.width(2.dp).height(if (photo != null) 220.dp else 44.dp).clip(RoundedCornerShape(1.dp)).background(accent))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.widthIn(max = 280.dp)) {
            Text(g?.title ?: m.text ?: "", color = accent, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            g?.description?.takeIf { it.isNotBlank() }?.let { Text(it, color = textColor, fontSize = 14.sp) }
            photo?.let { Spacer(Modifier.height(6.dp)); androidx.compose.foundation.Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(6.dp))) }
        }
    }
}

/** The best scores under a game, as a service line ("un1 scored %1$s in un2", ActionUserScoredInGame). */
fun gameScoreLine(who: String, score: String, game: String?): String =
    if (game != null) t("${who}님이 ${game}에서 ${score}점", "$who scored $score in $game") else t("${who}님이 ${score}점", "$who scored $score")

/**
 * Inline results above the input (MentionsContainerView): a list of
 * ContextLinkCell rows (68 dp at least, 52 dp picture at 8 dp, title 15 sp
 * Medium at 72 dp / 7 dp, description 13 sp grey at 27 dp,
 * ContextLinkCell.java:102-105,442-448, Theme.java:8516-8517) or, for
 * pictures, a grid with 2 dp gaps (MentionsContainerView.java:751-756); the
 * answer's button on top as a BotSwitchCell (36 dp, 15 sp Medium,
 * BotSwitchCell.java:31-46).
 */
@Composable
internal fun InlineResultsPanel(model: AppModel, platform: TreePlatform, replyTo: String?, onSent: () -> Unit) {
    val bk by model.botKit.state.collectAsState()
    val inl = bk.inline ?: return
    val a = inl.answer ?: return
    if (a.results.isEmpty() && a.buttonText == null) return
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    val gallery = a.results.isNotEmpty() && a.results.all { it.kind in setOf("photo", "gif", "mpeg4_gif", "sticker") }
    Column(Modifier.fillMaxWidth().heightIn(max = 238.dp)) {
        a.buttonText?.let { label ->
            Box(Modifier.fillMaxWidth().height(36.dp).clickable {
                // answerInlineQuery's web_app button: the bot's mini app (inline mode; switchInlineQuery returns here).
                a.buttonWebApp?.let { u -> scope.launch { model.openWebAppButton(inl.bot.account, u, null, label, LaunchKind.INLINE_MODE) } } ?: scope.launch {
                    // "start_parameter": the bot's 1:1 chat opens with /start <parameter>.
                    model.botKit.leaveInline()
                    model.notice("/start " + (a.buttonStart ?: ""))
                }
            }.padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                Text(label, color = switchColor(), fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (gallery) LazyRow(Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            items(a.results, key = { it.id }) { r ->
                val img = rememberThumb(model, platform, r.thumb)
                Box(Modifier.size(100.dp).clip(RoundedCornerShape(4.dp)).background(placeholder()).clickable { scope.launch { if (model.botKit.choose(r, replyTo)) onSent() } }) {
                    img?.let { androidx.compose.foundation.Image(it, r.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(100.dp)) }
                }
            }
        } else LazyColumn(Modifier.fillMaxWidth()) {
            items(a.results, key = { it.id }) { r -> ResultRow(model, platform, r) { scope.launch { if (model.botKit.choose(r, replyTo)) onSent() } } }
        }
    }
}

@Composable
private fun placeholder(): Color = if (extra.dark) Color(0xFF2C2C2E) else Color(0xFFEDF3F7)

@Composable
private fun rememberThumb(model: AppModel, platform: TreePlatform, ref: String?): ImageBitmap? {
    var img by remember(ref) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(ref) { img = ref?.let { r -> model.botKit.picture(r) }?.let { platform.decodeImage(it, 200) } }
    return img
}

@Composable
private fun ResultRow(model: AppModel, platform: TreePlatform, r: InlineResultInfo, onClick: () -> Unit) {
    val img = rememberThumb(model, platform, r.thumb)
    Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).clickable(onClick = onClick)) {
        Box(Modifier.padding(start = 8.dp, top = 8.dp).size(52.dp).clip(RoundedCornerShape(4.dp)).background(placeholder()), contentAlignment = Alignment.Center) {
            if (img != null) androidx.compose.foundation.Image(img, null, contentScale = ContentScale.Crop, modifier = Modifier.size(52.dp))
            else Text((r.title ?: r.kind).take(1).uppercase(), color = Color.White.copy(alpha = 0.9f), fontSize = 22.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.size(52.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)).padding(top = 10.dp), textAlign = TextAlign.Center)
        }
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp, top = 7.dp, bottom = 8.dp)) {
            Text(r.title ?: r.text ?: "", color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            (r.description ?: r.text?.takeIf { r.title != null })?.let { Text(it, color = if (extra.dark) Color(0x6EFDFDFF) else Color(0xFF82868A), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            r.url?.let { Text(it, color = if (extra.dark) Color(0xFF57A7E0) else MaterialTheme.colorScheme.primary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** Opens a game URL the bot answered with (answerCallbackQuery `url`) in the mini app sheet (MiniAppLaunch.kt). */
@Composable
internal fun GameUrlOpener(model: AppModel, state: UiState) {
    val uri = LocalUriHandler.current
    val url = state.bots.openUrl
    LaunchedEffect(url) {
        if (url != null) {
            val bot = state.members.firstOrNull { it.bot != null }?.bot
            if (bot == null || !model.openGame(bot, url, state.open)) runCatching { uri.openUri(url) }
            model.urlOpened()
        }
    }
}

@Suppress("unused")
private fun Modifier.hairline(c: Color) = this.border(0.5.dp, c, RoundedCornerShape(6.dp))
