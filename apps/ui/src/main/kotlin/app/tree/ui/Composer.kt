package app.tree.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseOutQuint
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Forward
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tree.shared.AppModel
import app.tree.shared.stickerLists
import app.tree.shared.Chat
import app.tree.shared.Looks
import app.tree.shared.RichState
import app.tree.shared.UiState
import app.tree.shared.sendInTopic
import app.tree.shared.sendWhenOnline
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uniffi.tree_ffi.Message
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * The message composer as the reference app's glass input (docs/COMPOSER_SPEC.md):
 * one rounded "island" 7 dp from the sides and 9 dp above the bottom, radius
 * 22 dp, at least 44 dp high, growing upwards; every button cell 44 × 44;
 * [emoji][text from 52 dp][attach][send/mic as a 38 dp blue circle inside the
 * island]. The reply/edit panel (48 dp) sits inside the same island. Hold the
 * mic to record: slide left to cancel, up to lock. The emoji/sticker panel
 * and the attach sheet open below the island in their own glass.
 */

/** Reference glass colours (spec §9). */
internal class Glass(
    val fill: Color, val rimTop: Color, val rimBottom: Color, val shadow: Boolean,
    val icon: Color, val text: Color, val hint: Color, val input: Color, val cursor: Color,
    val send: Color, val replyIcon: Color, val replyName: Color,
    val recordTime: Color, val recordCancel: Color, val recordDot: Color, val recordCircle: Color, val restricted: Color,
)

@Composable
internal fun glass(): Glass {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.4f
    return if (dark) Glass(
        fill = Color(0xD91E1E1F), rimTop = Color(0x28FFFFFF), rimBottom = Color(0x14FFFFFF), shadow = false,
        icon = Color(0xA0FFFFFF), text = Color(0xA0FFFFFF), hint = Color(0x64FFFFFF), input = Color.White, cursor = Color(0xFF54A1DB),
        send = Color(0xFF229AF0), replyIcon = Color(0xFF229AF0), replyName = Color(0xFF62B4F9),
        recordTime = Color(0x78FFFFFF), recordCancel = Color(0xFF5DA9EC), recordDot = Color(0xFFED5D54), recordCircle = Color(0xFF448BCC), restricted = Color(0x6EFFFFFF),
    ) else Glass(
        fill = Color(0xD8FFFFFF), rimTop = Color.White, rimBottom = Color.White, shadow = true,
        icon = Color(0x991B2227), text = Color(0x991B2227), hint = Color(0xFF858A84), input = Color.Black, cursor = Color(0xFF54A1DB),
        send = Color(0xFF229AF0), replyIcon = Color(0xFF229AF0), replyName = Color(0xFF298ACF),
        recordTime = Color(0xFF8E959B), recordCancel = Color(0xFF3A95D4), recordDot = Color(0xFFDA564D), recordCircle = Color(0xFF229AF0), restricted = Color(0xFF7F7F7F),
    )
}

private val ISLAND = RoundedCornerShape(22.dp)

/** The glass island: fill, 1 dp rim (light at the top), a 1 dp shadow by day only. */
@Composable
internal fun Modifier.glassIsland(g: Glass, shape: androidx.compose.ui.graphics.Shape = ISLAND): Modifier =
    (if (g.shadow) this.shadow(1.dp, shape, ambientColor = Color(0x20000000), spotColor = Color(0x20000000)) else this)
        .clip(shape).background(g.fill).border(1.dp, Brush.verticalGradient(listOf(g.rimTop, g.rimBottom)), shape)

/** One 44 × 44 button cell; ripple a 20 dp circle (reference listSelector). */
@Composable
private fun Cell(onClick: () -> Unit, enabled: Boolean = true, content: @Composable () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) { content() }
}

@Composable
internal fun Composer(
    model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, media: RichState, chat: Chat,
    replyTo: Message?, quote: String?, byId: Map<String, Message>, onEdit: (Boolean) -> Unit, onBotFather: () -> Unit, clearReply: () -> Unit,
) {
    val g = glass()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    // The rich editor (Formatting.kt): selecting text turns the emoji button into the format button.
    val rich = remember(chat.id) { RichFieldState(Rich(chat.draft ?: "")) }
    val field = rich.value
    val text = field.text
    fun setText(v: String) { rich.change(TextFieldValue(v, TextRange(v.length))) }
    var linking by remember { mutableStateOf<TextRange?>(null) }
    var dating by remember { mutableStateOf<TextRange?>(null) }
    var formatMenu by remember { mutableStateOf(false) }
    var attach by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf(nav.panelOpen) }
    var packSheet by remember { mutableStateOf<String?>(null) }
    var scheduling by remember(chat.id) { mutableStateOf<String?>(null) }
    var silentChannel by remember(chat.id) { mutableStateOf(false) }
    // Recording (spec §5): since when, how far slid left/up, locked.
    var recordingSince by remember(chat.id) { mutableStateOf<Long?>(null) }
    var slideX by remember { mutableFloatStateOf(0f) }
    var slideY by remember { mutableFloatStateOf(0f) }
    var locked by remember { mutableStateOf(false) }

    val outer = Modifier.fillMaxWidth().padding(start = 7.dp, end = 7.dp, top = 4.dp, bottom = 9.dp)
    val isAdmin = state.groups.admin
    // Who may not write here: a channel or broadcast group for members (reference: Mute/Unmute pill).
    val readOnly = (state.channel.isChannel && !state.channel.mayPost) || (state.groups.info?.broadcast == true && !isAdmin)
    if (readOnly) {
        Box(outer.height(44.dp).glassIsland(g).clickable { scope.launch { if (chat.muted) model.unmute(chat.id) else model.mute(chat.id, null) } }, contentAlignment = Alignment.Center) {
            Text(if (chat.muted) t("알림 켜기", "Unmute") else t("알림 끄기", "Mute"), color = g.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
        return
    }
    // Restricted by the admins (spec §3.2): the text sits where the island is.
    state.groups.restrictedUntil?.let { until ->
        Box(outer.heightIn(min = 44.dp).glassIsland(g).padding(horizontal = 24.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
            Text(t("관리자가 ${Format.stamp(until)}까지 이 그룹에서 글쓰기를 제한했어요", "The admins of this group have restricted you from writing here until ${Format.stamp(until)}"),
                color = g.restricted, fontSize = 14.sp, maxLines = 2, textAlign = TextAlign.Center)
        }
        return
    }

    fun send(silent: Boolean) {
        // Markdown shortcuts become entities, ends trimmed (RichText.prepare = MediaDataController.getEntities).
        val formattingOn = state.chatFeatures.none { it.key == "chat.formatting" && !it.applied }
        val out = RichText.prepare(rich.rich, markdown = formattingOn)
        val v = out.text
        if (v.isBlank()) return
        val entities = if (formattingOn) RichText.entities(out).map { it.toEntity() } else emptyList()
        val r = replyTo
        val q = quote
        val x = if (r == null) nav.extReply else null
        nav.extReply = null
        rich.set(Rich(""))
        clearReply()
        // Mentions by the names shown here.
        val (mentions, all) = if (chat.others > 1) mentionsIn(v, state.names) else emptyList<String>() to false
        scope.launch {
            // The link preview this device made (LinkPreviews.kt): its picture goes up encrypted first.
            val preview = if (state.groups.topic == null) model.links.take(chat.id, v) else null.also { model.links.clear(chat.id) }
            if (state.groups.topic != null) model.sendInTopic(chat.id, v)
            else model.send(chat.id, v, silent = silent || silentChannel, mentions = mentions, all = all, replyTo = r?.id, quote = q, extReply = x, entities = entities, preview = preview)
            model.typing(chat.id, false)
            model.saveDraft(chat.id, "")
        }
    }
    fun finishRecording(cancel: Boolean) {
        val started = recordingSince ?: return
        recordingSince = null; locked = false; slideX = 0f; slideY = 0f
        val wav = platform.stopRecording(cancel)
        if (!cancel && wav != null) scope.launch {
            model.sendMedia(chat.id, wav, "voice.wav", "audio/wav", AppModel.plainFile().copy(voice = true, durationMs = (System.currentTimeMillis() - started).toULong()))
        }
    }

    Column(outer) {
        Column(Modifier.fillMaxWidth().glassIsland(g)) {
            // Top panel (spec §6): reply, quote, reply from another chat; 48 dp, inside the island.
            val ext = nav.extReply
            // The link of the text (ChatActivity searchLinks): fetched by this device, shown as the web page panel.
            LaunchedEffect(platform) { model.links.shrink = linkShrink(platform) }
            LaunchedEffect(chat.id, text) { delay(300); model.links.onText(chat.id, text) }
            val linkDraft = model.links.state.collectAsState().value[chat.id]?.takeIf { !it.removed }
            var linkOptions by remember(chat.id) { mutableStateOf(false) }
            if (linkOptions && linkDraft != null) LinkOptionsSheet(model, platform, chat.id, linkDraft, text) { linkOptions = false }
            when {
                replyTo != null -> TopPanel(g,
                    if (quote != null) Icons.Rounded.FormatQuote else Icons.AutoMirrored.Rounded.Reply,
                    (state.names[replyTo.sender]?.takeIf { it.isNotBlank() } ?: state.name).let { n -> if (quote != null) t("${n}의 인용에 답장", "Reply to quote by $n") else t("${n}에게 답장", "Reply to $n") },
                    quote ?: Format.preview(replyTo), clearReply)
                ext != null -> TopPanel(g, Icons.AutoMirrored.Rounded.Forward, t("${ext.name}에게 답장", "Reply to ${ext.name}") + (ext.chat?.let { " · $it" } ?: ""), ext.text) { nav.extReply = null }
                linkDraft != null -> LinkTopPanel(g, linkDraft, onOpen = { linkOptions = true }) { model.links.remove(chat.id) }
            }
            // Inline mode (BotKeyboards.kt): "@bot query" asks the bot; its results sit above the input.
            val botKit by model.botKit.state.collectAsState()
            LaunchedEffect(chat.id, text) { model.botKit.onInput(chat.id, text) }
            LaunchedEffect(botKit.input) { model.botKit.takeInput()?.let { setText(it) } }
            InlineResultsPanel(model, platform, replyTo?.id) { setText(""); clearReply(); scope.launch { model.saveDraft(chat.id, "") } }
            if (chat.others > 1 && botKit.inline == null) mentionQuery(text)?.let { q -> MentionBar(state, q) { name -> setText(text.substring(0, text.lastIndexOf('@')) + "@" + name + " ") } }
            // Suggest stickers by emoji (StickersActivity SuggestStickers): the text is one emoji.
            StickerSuggestions(model, platform, media, text) { pack, index ->
                setText("")
                scope.launch { model.stickerLists.send(chat.id, pack, index); model.saveDraft(chat.id, "") }
            }
            val formatting = state.chatFeatures.none { it.key == "chat.formatting" && !it.applied }
            val formatMode = formatting && !field.selection.collapsed
            val enterSends = Looks.state.collectAsState().value.enterSends
            val voiceOk = platform.canRecord && state.chatFeatures.none { (it.key == "chat.voice" || it.key == "chat.media") && !it.applied }
            val recording = recordingSince != null
            val slow = state.groups.slowWait?.takeIf { it > 0 && !isAdmin }
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.Bottom) {
                if (!recording && text.isEmpty()) BotMenuPill(model, state, chat)
                // Emoji (spec §2.1): 44 × 44 at 2 dp; keyboard icon while the panel is open.
                // With text selected it is the format button (ChatActivityEnterView.java:2755-2758).
                Box(Modifier.padding(start = 2.dp).size(44.dp).padding(horizontal = 1.dp, vertical = 3.dp).clip(RoundedCornerShape(19.dp))
                    .clickable(enabled = !recording) { if (formatMode) formatMenu = !formatMenu else { panel = !panel; attach = false } }, contentAlignment = Alignment.Center) {
                    FormatButtonIcon(formatMode, if (panel) Icons.Rounded.Keyboard else Icons.Outlined.EmojiEmotions, g.icon)
                    FormatMenu(formatMenu && formatMode, { formatMenu = false }) { a ->
                        when (a) {
                            FormatAction.Link -> linking = field.selection
                            FormatAction.Date -> dating = field.selection
                            else -> rich.apply(a)
                        }
                    }
                }
                Spacer(Modifier.width(6.dp))
                Box(Modifier.weight(1f).heightIn(min = 44.dp).padding(top = 9.dp, bottom = 11.5.dp), contentAlignment = Alignment.BottomStart) {
                    if (recording) RecordStrip(g, recordingSince!!, locked, slideX) { finishRecording(cancel = true) }
                    else {
                        // Hint (spec §3.1): channel admin "Broadcast"/"Silent Broadcast", else "Message".
                        // A bot's placeholder: ForceReply / the reply keyboard (ChatActivityEnterView.java:6957-6967), inline after "@bot " (/setinline).
                        val inlinePh = botKit.inline?.takeIf { it.query.isEmpty() }?.bot?.inlinePlaceholder?.takeIf { it.isNotEmpty() }
                        if (inlinePh != null) Text(text + inlinePh, color = g.hint, fontSize = 18.sp, maxLines = 1)
                        else if (text.isEmpty()) Text(
                            when {
                                botKit.force != null && replyTo?.id == botKit.force?.msg && botKit.force?.placeholder != null -> botKit.force!!.placeholder!!
                                botKit.keyboardOpen && botKit.keyboard?.placeholder != null -> botKit.keyboard!!.placeholder!!
                                state.channel.isChannel -> if (silentChannel) t("조용히 방송", "Silent Broadcast") else t("방송", "Broadcast")
                                else -> t("메시지", "Message")
                            }, color = g.hint, fontSize = 18.sp, maxLines = 1,
                        )
                        RichTextField(
                            rich, { v ->
                                val was = text.isNotEmpty()
                                val changed = v.text != text
                                rich.change(v)
                                if (changed) scope.launch { model.saveDraft(chat.id, v.text); if (was != v.text.isNotEmpty()) model.typing(chat.id, v.text.isNotEmpty()) }
                            },
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = g.input, fontSize = 18.sp),
                            cursorBrush = SolidColor(g.cursor), maxLines = 6,
                            modifier = Modifier.fillMaxWidth(),
                            // Computer: Enter sends, Shift+Enter breaks the line (or Ctrl+Enter sends, per 대화 설정).
                            onKey = if (platform.isPhone) null else { e ->
                                if (e.key != Key.Enter && e.key != Key.NumPadEnter) false
                                else {
                                    val sends = if (enterSends) !e.isShiftPressed && !e.isCtrlPressed else (e.isCtrlPressed || e.isMetaPressed)
                                    if (sends && e.type == KeyEventType.KeyDown) send(false)
                                    sends
                                }
                            },
                        )
                    }
                }
                // Channel admins: the silent bell (spec §2.3), only while nothing is typed.
                AnimatedVisibility(text.isEmpty() && !recording && state.channel.isChannel && slow == null, enter = fadeIn(tween(100)) + scaleIn(tween(100), 0.5f), exit = fadeOut(tween(100)) + scaleOut(tween(100), 0.5f)) {
                    Cell({ silentChannel = !silentChannel; model.notice(if (silentChannel) t("구독자가 소리 없이 받아요", "Subscribers will receive a silent notification") else t("구독자가 알림을 받아요", "Subscribers will be notified")) }) {
                        Icon(if (silentChannel) Icons.Rounded.NotificationsOff else Icons.Rounded.Notifications, null, tint = g.icon, modifier = Modifier.size(24.dp))
                    }
                }
                // The bot keyboard button, left of attach (ChatActivityEnterView.java:3956: attachLayout index 0).
                AnimatedVisibility(text.isEmpty() && !recording, enter = fadeIn(tween(100)) + scaleIn(tween(100), 0.5f), exit = fadeOut(tween(100)) + scaleOut(tween(100), 0.5f)) {
                    BotKeyboardToggle(model, g.icon)
                }
                // Attach (spec §2.2): hidden while typing, recording or in slow mode.
                AnimatedVisibility(text.isEmpty() && !recording && slow == null, enter = fadeIn(tween(100)) + scaleIn(tween(100), 0.5f), exit = fadeOut(tween(100)) + scaleOut(tween(100), 0.5f)) {
                    Cell({ attach = !attach; panel = false }) { Icon(Icons.Rounded.AttachFile, t("첨부", "Attach"), tint = if (attach) g.send else g.icon, modifier = Modifier.size(24.dp)) }
                }
                if (slow != null) {
                    // Slow mode (spec §7.1): the wait in m:ss where the send button was.
                    LaunchedEffect(slow) { delay(1000); model.refresh() }
                    Box(Modifier.width(74.dp).height(44.dp), contentAlignment = Alignment.Center) {
                        Text("%d:%02d".format(slow / 60, slow % 60), color = g.icon, fontSize = 16.sp)
                    }
                } else SendCell(
                    g, mic = text.isBlank() && voiceOk && !recording, recording = recording, locked = locked, slideX = slideX, canSend = text.isNotBlank(),
                    onSend = { send(false) },
                    onSendMenu = { },
                    menu = { close ->
                        // Reference order (spec §4.1): Schedule, Send When Online, Send without sound.
                        DropdownMenuItem({ Text(t("예약 메시지", "Schedule message")) }, leadingIcon = { Icon(Icons.Rounded.Schedule, null) }, onClick = { close(); scheduling = text.trim() })
                        val peerSeen = state.seen.values.singleOrNull()?.takeIf { it.exact }
                        if (chat.others == 1 && peerSeen != null && !Format.online(peerSeen)) DropdownMenuItem({ Text(t("접속하면 보내기", "Send When Online")) }, leadingIcon = { Icon(Icons.Rounded.Wifi, null) }, onClick = {
                            close()
                            val v = text.trim(); setText("")
                            scope.launch { if (model.sendWhenOnline(chat.id, v) != null) model.notice(t("상대가 접속하면 보내요", "Will send when they're online")); model.saveDraft(chat.id, "") }
                        })
                        if (state.notes != chat.id) DropdownMenuItem({ Text(t("소리 없이 보내기", "Send without sound")) }, leadingIcon = { Icon(Icons.Rounded.NotificationsOff, null) }, onClick = { close(); send(true) })
                    },
                    onTapMic = { model.notice(t("길게 눌러 음성을 녹음하세요.", "Hold to record audio.")) },
                    onStartRecording = {
                        platform.startRecording { ok ->
                            if (ok) { recordingSince = System.currentTimeMillis(); locked = false; slideX = 0f; slideY = 0f }
                            else model.notice(t("마이크를 쓸 수 없어요", "Can't use the microphone"))
                        }
                    },
                    onSlide = { x, y ->
                        slideX = x; slideY = y
                        val cancelAt = with(density) { 140.dp.toPx() }
                        if (-x >= cancelAt) finishRecording(cancel = true)
                        else if (-y >= with(density) { 57.dp.toPx() }) locked = true
                    },
                    onRelease = {
                        if (!locked && recordingSince != null) {
                            val cancelAt = with(density) { 140.dp.toPx() }
                            val progress = 1f - (-slideX / cancelAt)
                            finishRecording(cancel = progress < 0.45f)
                        }
                    },
                    onLockedSend = { finishRecording(cancel = false) },
                )
            }
        }
        // Emoji/sticker panel and attach sheet: their own glass below the island (spec §1.4).
        if (panel) Box(Modifier.fillMaxWidth().padding(top = 6.dp).glassIsland(g, RoundedCornerShape(topStart = 29.dp, topEnd = 29.dp, bottomStart = 22.dp, bottomEnd = 22.dp))) {
            // The reference panel (EmojiView): emoji at the cursor, backspace, GIFs and stickers (EmojiPanel.kt).
            EmojiPanel(
                model, platform, media, chat,
                gifAllowed = model.rich.gifAvailable(state), stickersAllowed = model.rich.allowed(state, "chat.stickers"),
                onEmoji = { e -> rich.change(insertAtCursor(rich.value, e)) },
                onBackspace = { rich.change(backspace(rich.value)) },
                onSettings = { nav.push(Route.Stickers()) },
                onPack = { packSheet = it },
                onBotFather = onBotFather,
            )
        }
        packSheet?.let { id -> StickerPackSheet(model, platform, id) { packSheet = null } }
        if (!panel && !attach) BotKeyboardPanel(model, platform, state, chat)
        if (attach) Box(Modifier.fillMaxWidth().padding(top = 6.dp).glassIsland(g)) {
            AttachSheet(model, platform, state, chat, onEdit = onEdit) { attach = false }
        }
        scheduling?.let { v -> ScheduleDialog(model, chat, v) { ok -> scheduling = null; if (ok) { setText(""); scope.launch { model.saveDraft(chat.id, "") } } } }
        linking?.let { sel -> LinkDialog(text.substring(sel.min, sel.max.coerceAtMost(text.length)), onClose = { linking = null }) { url -> linking = null; rich.value = rich.value.copy(selection = sel); rich.apply(FormatAction.Link, url = url) } }
        dating?.let { sel -> DateDialog(onClose = { dating = null }) { unix -> dating = null; rich.value = rich.value.copy(selection = sel); rich.apply(FormatAction.Date, unix = unix) } }
    }
}

/** Reply / quote / other-chat panel (spec §6.1): 52 dp icon cell, 14 dp bold name at 6, 14 dp text at 24, 52 dp close. */
@Composable
private fun TopPanel(g: Glass, icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(48.dp)) {
        Box(Modifier.width(52.dp).height(46.dp), contentAlignment = Alignment.Center) { Icon(icon, null, tint = g.replyIcon, modifier = Modifier.size(24.dp)) }
        Column(Modifier.weight(1f).padding(top = 6.dp)) {
            Text(title, color = g.replyName, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
            Text(body.replace('\n', ' '), color = g.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
        }
        Box(Modifier.width(52.dp).height(46.dp).clip(CircleShape).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Close, t("닫기", "Close"), tint = g.icon, modifier = Modifier.size(24.dp))
        }
    }
}

/**
 * The send / mic cell (spec §1.7, §2.4, §5): a 38 dp blue circle inside a 44 dp
 * cell, white icon; mic ⇄ send scale 0.1 ↔ 1 (220 ms ease-out-quint). Hold
 * the mic: after 150 ms recording starts; a big 82 dp circle shows; slide
 * left cancels, up 57 dp locks; while locked, the circle sends.
 */
@Composable
private fun SendCell(
    g: Glass, mic: Boolean, recording: Boolean, locked: Boolean, slideX: Float, canSend: Boolean,
    onSend: () -> Unit, onSendMenu: () -> Unit, menu: @Composable (close: () -> Unit) -> Unit,
    onTapMic: () -> Unit, onStartRecording: () -> Unit, onSlide: (Float, Float) -> Unit, onRelease: () -> Unit, onLockedSend: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val sendScale by animateFloatAsState(if (mic) 0.1f else 1f, tween(if (mic) 150 else 220, easing = EaseOutQuint))
    val micScale by animateFloatAsState(if (mic) 1f else 0.1f, tween(if (mic) 150 else 220, easing = EaseOutQuint))
    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
        if (recording) {
            // The big recording circle (82 dp) over the island's corner; a lock above it until locked.
            if (!locked) Box(Modifier.offset { IntOffset(0, (-96).dp.roundToPx()) }.requiredSize(36.dp, 56.dp).glassIsland(g, RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Lock, t("위로 밀어 고정", "Slide up to lock"), tint = g.icon, modifier = Modifier.size(18.dp))
            }
            Box(Modifier.offset { IntOffset(slideX.roundToInt().coerceAtLeast(-40), 0) }.requiredSize(82.dp).clip(CircleShape).background(g.recordCircle)
                .clickable(enabled = locked, onClick = onLockedSend), contentAlignment = Alignment.Center) {
                Icon(if (locked) Icons.AutoMirrored.Rounded.Send else Icons.Rounded.Mic, if (locked) t("보내기", "Send") else null, tint = Color.White, modifier = Modifier.size(32.dp))
            }
        }
        // Send circle (only with something to send).
        if (!mic && !recording && canSend) Box(
            Modifier.size(38.dp).scale(sendScale).clip(CircleShape).background(g.send)
                .combinedClickable(enabled = canSend, onClick = onSend, onLongClick = { if (canSend) menuOpen = true }),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.AutoMirrored.Rounded.Send, t("보내기", "Send"), tint = Color.White, modifier = Modifier.size(22.dp)) }
        // Mic circle: tap = hint, hold = record.
        if (mic && !recording) Box(
            Modifier.size(38.dp).scale(micScale).clip(CircleShape).background(g.send).pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val up = withTimeoutOrNull(150L) { waitForUpOrCancellation() }
                    if (up != null) { onTapMic(); return@awaitEachGesture }
                    onStartRecording()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull() ?: break
                        if (!ch.pressed) { onRelease(); break }
                        val d = ch.position - down.position
                        onSlide(min(0f, d.x), min(0f, d.y))
                        ch.consume()
                    }
                }
            },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Mic, t("길게 눌러 녹음", "Hold to record"), tint = Color.White, modifier = Modifier.size(22.dp)) }
        // Nothing typed and no voice here (no microphone, or voice released): the
        // reference's disabled mic — outlined, grey, half transparent, no circle.
        if (!mic && !recording && !canSend) Icon(Icons.Outlined.Mic, t("음성 메시지를 보낼 수 없어요", "Voice messages are unavailable"), tint = g.icon.copy(alpha = g.icon.alpha * 0.5f), modifier = Modifier.size(26.dp))
        DropdownMenu(menuOpen, { menuOpen = false }) { menu { menuOpen = false } }
    }
}

/** Recording strip in the text area (spec §5.3): blinking 5 dp red dot, m:ss,d timer, "Slide to cancel" or CANCEL when locked. */
@Composable
private fun RecordStrip(g: Glass, since: Long, locked: Boolean, slideX: Float, onCancel: () -> Unit) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(since) { while (true) { now = System.currentTimeMillis(); delay(100) } }
    val ms = now - since
    val blink = (now % 1200) < 600
    Row(Modifier.fillMaxWidth().height(23.5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(g.recordDot.copy(alpha = if (blink) 1f else 0.2f)))
        Spacer(Modifier.width(8.dp))
        Text("%d:%02d,%d".format(ms / 60000, (ms / 1000) % 60, (ms / 100) % 10), color = g.recordTime, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.weight(1f))
        if (locked) Text(t("취소", "CANCEL"), color = g.recordCancel, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onCancel).padding(horizontal = 8.dp))
        else Text("‹ " + t("밀어서 취소", "Slide to cancel"), color = g.recordTime, fontSize = 15.sp, modifier = Modifier.offset { IntOffset((slideX / 2).roundToInt(), 0) })
        Spacer(Modifier.weight(1f))
        Spacer(Modifier.width(30.dp))
    }
}
