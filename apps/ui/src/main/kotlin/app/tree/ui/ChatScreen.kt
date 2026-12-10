package app.tree.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.text.drawText
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.luminance
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import app.tree.shared.deleteForMe
import app.tree.shared.sendWhenOnline
import app.tree.shared.addPollOption
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tree.shared.AppModel
import app.tree.shared.Chat
import app.tree.shared.UiState
import app.tree.shared.pinChoices
import app.tree.shared.pinMessage
import app.tree.shared.unpinMessage
import app.tree.shared.vote
import app.tree.shared.closePoll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.material.icons.automirrored.rounded.Forward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import app.tree.shared.RichState
import app.tree.shared.typersIn
import app.tree.shared.sendInTopic
import app.tree.shared.deleteAsModerator
import app.tree.shared.Look
import app.tree.shared.Looks
import app.tree.shared.forward
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.AddReaction
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uniffi.tree_ffi.Message
import kotlin.math.roundToInt

internal val QUICK_REACTIONS = listOf("👍", "❤️", "😂", "😮", "😢", "🙏")

@Composable
fun ChatScreen(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, chat: Chat) {
    val scope = rememberCoroutineScope()
    val media by model.rich.state.collectAsState()
    val density = LocalDensity.current
    val me = model.session?.memberId()
    val isNotes = chat.id == state.notes
    val group = chat.others > 1 || chat.channel
    // A topic shown (chat.topics): only its messages.
    val msgs = when {
        state.groups.topic != null -> state.groups.topicMessages
        // A channel shows its posts; comments open from each post.
        state.channel.isChannel -> state.messages.filter { it.replyTo == null }
        else -> state.messages
    }
    val byId = remember(msgs) { msgs.associateBy { it.id } }
    val replies = remember(msgs) { msgs.filter { it.kind != "game_score" }.mapNotNull { it.replyTo }.groupingBy { it }.eachCount() }
    // How many were unread when the chat opened: the "unread" line stays there while it is open.
    val unreadAtOpen = remember(chat.id) { chat.unread }
    var replyTo by remember(chat.id) { mutableStateOf<Message?>(null) }
    var quote by remember(chat.id) { mutableStateOf<String?>(null) }
    // Bots (BotKeyboards.kt): the reply keyboard and ForceReply follow the messages; a game URL opens.
    val botKit by model.botKit.state.collectAsState()
    LaunchedEffect(chat.id, state.messages.size, state.messages.lastOrNull()?.id) { model.botKit.load(chat.id) }
    LaunchedEffect(botKit.chat, botKit.force?.msg) { botKit.force?.msg?.takeIf { botKit.chat == chat.id }?.let { id -> if (replyTo == null) byId[id]?.let { replyTo = it } } }
    GameUrlOpener(model, state)
    var selected by remember(chat.id) { mutableStateOf(setOf<String>()) }
    var forwarding by remember(chat.id) { mutableStateOf<List<String>?>(null) }
    var editing by remember(chat.id) { mutableStateOf<Triple<app.tree.shared.media.Raster, String, Boolean>?>(null) }
    var picked by remember(chat.id) { mutableStateOf<List<PickedPhoto>?>(null) }
    var headerPx by remember { mutableStateOf(0) }
    var footerPx by remember { mutableStateOf(0) }
    val listState = rememberLazyListState()
    val now = rememberNow(state.typingIn[chat.id] != null)
    val typers = state.typersIn(chat.id, now)
    val look by Looks.state.collectAsState()
    // The message just jumped to glows for a moment.
    var flash by remember(chat.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(flash) { if (flash != null) { delay(1600); flash = null } }
    fun jumpTo(id: String) {
        val idx = msgs.asReversed().indexOfFirst { it.id == id }
        if (idx < 0) { model.notice(t("원래 메시지를 찾을 수 없어요", "The original message isn't here")); return }
        scope.launch { listState.animateScrollToItem(idx) }
        flash = id
    }
    val notes = state.notes?.takeIf { it != chat.id && state.rich.forwardingAllowed }

    // New messages: follow them when already at the bottom, or when they are mine.
    LaunchedEffect(msgs.lastOrNull()?.id) {
        val last = msgs.lastOrNull() ?: return@LaunchedEffect
        if (listState.firstVisibleItemIndex <= 2 || last.sender == me) listState.animateScrollToItem(0)
    }
    // Back from search: show the message picked there.
    LaunchedEffect(nav.focusMessage, msgs.size) {
        val id = nav.focusMessage ?: return@LaunchedEffect
        val idx = msgs.asReversed().indexOfFirst { it.id == id }
        if (idx >= 0) { listState.animateScrollToItem(idx); flash = id; nav.focusMessage = null }
    }
    // While scrolling: the day of the oldest message on screen, at the top.
    var showDay by remember { mutableStateOf(false) }
    LaunchedEffect(listState.isScrollInProgress) { if (listState.isScrollInProgress) showDay = true else { delay(1200); showDay = false } }
    val topDay by remember(msgs) { derivedStateOf { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { msgs.asReversed().getOrNull(it)?.receivedAt } } }
    androidx.compose.runtime.CompositionLocalProvider(LocalLooks provides state.looks) {
    ChatWallpaper(model, platform, chat.id, Modifier.fillMaxSize()) {
        // The reference app's fade under its floating bars (MainTabsActivity fadeView, 60 dp):
        // messages scrolling under the bars fade out to the wallpaper, whatever it is.
        val insetTop = if (platform.isPhone) androidx.compose.foundation.layout.WindowInsets.statusBars.getTop(density) else 0
        val insetBottom = if (platform.isPhone) androidx.compose.foundation.layout.WindowInsets.navigationBars.getBottom(density) else 0
        val fadeTop = headerPx + insetTop + with(density) { 22.dp.toPx() }
        val fadeBottom = footerPx + insetBottom + with(density) { 7.dp.toPx() }
        LazyColumn(
            Modifier.fillMaxSize()
                .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    val h = size.height
                    if (h > 0f) {
                        val t = (fadeTop / h).coerceIn(0f, 0.5f)
                        val b = (fadeBottom / h).coerceIn(0f, 0.5f)
                        drawRect(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                0f to Color.Black, t * 0.7f to Color.Black.copy(alpha = 0.85f), t to Color.Transparent,
                                1f - b to Color.Transparent, 1f - b * 0.7f to Color.Black.copy(alpha = 0.85f), 1f to Color.Black,
                            ),
                            blendMode = androidx.compose.ui.graphics.BlendMode.DstOut,
                        )
                    }
                },
            state = listState, reverseLayout = true,
            contentPadding = PaddingValues(
                start = 8.dp, end = 8.dp,
                top = with(density) { headerPx.toDp() } + 6.dp,
                bottom = with(density) { footerPx.toDp() } + 6.dp,
            ),
        ) {
            val rev = msgs.asReversed()
            items(rev.size, key = { rev[it].id }, contentType = { if (isSystem(rev[it])) 1 else 0 }) { i ->
                val m = rev[i]
                // An album (files sent together) shows once, at its oldest item, as one grid.
                val albumId = m.file?.album
                val olderRaw = rev.getOrNull(i + 1)
                if (albumId != null && olderRaw?.file?.album == albumId && olderRaw.sender == m.sender) return@items
                val album = albumId?.let { a -> msgs.filter { it.file?.album == a && it.sender == m.sender } }?.takeIf { it.size > 1 }
                val older = olderRaw
                val newer = if (album != null) rev.getOrNull(i - album.size) else rev.getOrNull(i - 1)
                val firstOfRun = older == null || older.sender != m.sender || m.receivedAt - older.receivedAt > 300 || isSystem(older) || i == unreadAtOpen - 1
                val lastOfRun = newer == null || newer.sender != m.sender || newer.receivedAt - m.receivedAt > 300 || isSystem(newer) || i == unreadAtOpen
                Column {
                    if (older == null || !Format.sameDay(older.receivedAt, m.receivedAt)) DaySeparator(m.receivedAt)
                    if (unreadAtOpen > 0 && i == unreadAtOpen - 1) UnreadLine()
                    if (m.kind == "call") {
                        // Call lines (calls.rs): 1:1 as a bubble with call back, group calls as service lines.
                        val line = parseCallLine(m.text)
                        val mineLine = state.members.any { it.id == m.sender && it.account == state.account } || m.sender == me
                        if (line?.conf == true) SystemLine(groupCallLine(line, state.names[m.sender] ?: state.members.firstOrNull { it.id == m.sender }?.name ?: "", mineLine))
                        else Box(Modifier.fillMaxWidth(), contentAlignment = if (mineLine) Alignment.CenterEnd else Alignment.CenterStart) {
                            CallLineView(m, mineLine) { video -> scope.launch { if (model.calls.start(chat.id, video) != null) nav.push(Route.Call) } }
                        }
                    } else if (m.kind == "game_score") SystemLine(gameScoreLine(m.who?.let { state.names[it]?.ifBlank { state.name } } ?: t("누군가", "Someone"), m.text ?: "0", m.replyTo?.let { byId[it]?.text }))
                    else if (isSystem(m)) SystemLine(Format.preview(m))
                    else MessageBubble(
                        model, platform, state, media, chat, m, byId, replies[m.id] ?: 0,
                        mine = m.sender == me, group = group && !isNotes, firstOfRun = firstOfRun, lastOfRun = lastOfRun,
                        onReply = { replyTo = m; quote = null },
                        onQuote = { q -> replyTo = m; quote = q },
                        selecting = selected.isNotEmpty(), isSelected = m.id in selected,
                        onSelect = { selected = if (m.id in selected) selected - m.id else selected + m.id },
                        onForward = { forwarding = listOf(m.id) },
                        look = look, highlighted = flash == m.id, onJump = ::jumpTo,
                        onSaveToNotes = notes?.let { n -> { scope.launch { if (model.forward(chat.id, m.id, n) != null) model.notice(t("내 메모에 저장했어요", "Saved to your notes")) } } },
                        album = album, nav = nav,
                    )
                    if (m.buttons.isNotEmpty() && (m.via != null || state.members.any { it.id == m.sender && it.bot != null })) BotInlineButtons(model, platform, state, chat, m, nav)
                    if (state.channel.isChannel && !isSystem(m)) CommentsLink(state, nav, chat, m, m.sender == me)
                }
            }
            if (msgs.isEmpty()) item { EmptyChat(isNotes) }
        }

        // The floating bars on top of the messages.
        Column(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().let { if (platform.isPhone) it.statusBarsPadding() else it }
                .onSizeChanged { headerPx = it.height }.padding(top = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (selected.isNotEmpty()) {
                val picked = msgs.filter { it.id in selected }
                SelectionBar(
                    selected.size,
                    canCopy = state.rich.forwardingAllowed && picked.all { it.kind == "text" && !it.deleted },
                    canForward = state.rich.forwardingAllowed && picked.none { it.deleted },
                    canDelete = picked.all { it.sender == me && !it.deleted },
                    onClose = { selected = emptySet() },
                    onCopy = { platform.copy(picked.joinToString("\n") { it.text ?: "" }); model.notice(t("복사했어요", "Copied")); selected = emptySet() },
                    onForward = { forwarding = picked.map { it.id } },
                    onDelete = {
                        val ids = picked.map { it.id }
                        selected = emptySet()
                        scope.launch { ids.forEach { model.deleteForAll(chat.id, it) } }
                    },
                )
            } else ChatTopBar(platform, nav, state, media, chat, isNotes, group, typers, onCall = if (isNotes || (chat.channel && !state.channel.mayPost) || chat.status == "request") null else { { scope.launch {
                // ChatActivity callItem (1:1) / "Start Voice chat" (groups).
                if (chat.peer != null) { if (model.calls.start(chat.id, false) != null) nav.push(Route.Call) }
                else if (model.calls.start(chat.id, false) != null) nav.push(Route.GroupCall)
            } } })
            if ((group || chat.channel) && !isNotes) GroupCallBarView(model, nav, chat.id)
            if (group && !isNotes && (state.groups.topics.isNotEmpty() || state.groups.mayCreateTopics)) TopicBar(model, state, chat, nav)
            if (state.rich.pins.isNotEmpty()) PinnedBar(state, listState, msgs)
            LiveShareBar(model, platform, media, chat)
            ScheduledBar(model, state)
            if (chat.status == "request") RequestBanner(model, chat)
        }

        AnimatedVisibility(
            visible = showDay && topDay != null, enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = with(density) { headerPx.toDp() } + 4.dp),
        ) { topDay?.let { DayChip(it) } }

        // Back to the newest message, with how many are below.
        val below by remember { derivedStateOf { listState.firstVisibleItemIndex } }
        androidx.compose.animation.AnimatedVisibility(
            visible = below > 2,
            enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.scaleIn(),
            exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.scaleOut(),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = with(density) { footerPx.toDp() } + 12.dp),
        ) {
            Box {
                Box(
                    Modifier.padding(top = 12.dp).size(46.dp).shadow(6.dp, CircleShape).clip(CircleShape).background(extra.floating)
                        .clickable { scope.launch { listState.animateScrollToItem(0) } },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.KeyboardArrowDown, t("맨 아래로", "To the newest"), modifier = Modifier.size(28.dp)) }
                Box(Modifier.align(Alignment.TopCenter)) { CountBadge(below, false) }
            }
        }

        if (chat.status != "request") {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .let { if (platform.isPhone) it.navigationBarsPadding().imePadding() else it }
                    .onSizeChanged { footerPx = it.height },
            ) {
                Composer(model, platform, nav, state, media, chat, replyTo, quote, byId, onEdit = { once ->
                    // View once: one picture through the editor. Otherwise several, then the send sheet.
                    if (once) platform.pickPhotoToEdit { r, n -> editing = Triple(r, n, once) }
                    else platform.pickPhotos { picked = it }
                }, onBotFather = { nav.push(Route.BotFather) }) { replyTo = null; quote = null }
            }
        }
    }
    picked?.let { list ->
        SendMediaSheet(model, platform, state, chat, list, onEdit = { p -> picked = null; editing = Triple(p.raster, p.name, false) }) { picked = null }
    }
    editing?.let { (r, n, once) ->
        PhotoEditor(model, platform, chat.id, r, n, viewOnceAllowed = state.chatFeatures.none { it.key == "chat.view_once" && !it.applied }, startOnce = once) { editing = null }
    }
    forwarding?.let { ids -> ForwardDialog(model, platform, state, chat.id, ids) { forwarding = null; selected = emptySet() } }
    }
}

private fun isSystem(m: Message) = m.kind == "left" || m.kind == "removed" || m.kind == "welcome" || m.kind == "migrated" || m.kind == "game_score" || m.kind == "call"

@Composable
private fun EmptyChat(isNotes: Boolean) {
    Box(Modifier.fillMaxWidth().padding(top = 60.dp, bottom = 60.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.clip(RoundedCornerShape(22.dp)).background(extra.floating).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(if (isNotes) Icons.Rounded.Bookmark else Icons.Rounded.Lock, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
            Text(if (isNotes) t("나에게 보내는 메모", "Notes to yourself") else t("끝단 암호화된 대화", "End-to-end encrypted"), style = MaterialTheme.typography.titleSmall)
            Text(
                if (isNotes) t("생각, 링크, 파일을 여기에 모아 두세요.\n내 기기들끼리만 보여요.", "Keep thoughts, links and files here.\nOnly your devices see them.")
                else t("이 대화는 나와 상대의 기기만 읽을 수 있어요.\n서버도 내용을 볼 수 없어요.", "Only your devices and theirs can read this chat.\nNot even the server."),
                style = MaterialTheme.typography.bodySmall, color = extra.muted, textAlign = TextAlign.Center,
            )
        }
    }
}

/** Back, the chat's name and state in a floating pill, and the menu. */
@Composable
private fun ChatTopBar(platform: TreePlatform, nav: TreeNav, state: UiState, media: RichState, chat: Chat, isNotes: Boolean, group: Boolean, typers: List<String>, onCall: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (platform.isPhone) {
            RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, t("뒤로", "Back")) { nav.pop() }
            Spacer(Modifier.width(8.dp))
        }
        Row(
            Modifier.weight(1f).height(56.dp).shadow(4.dp, RoundedCornerShape(28.dp)).clip(RoundedCornerShape(28.dp)).background(extra.floating)
                .clickable(enabled = !isNotes) { nav.push(Route.ChatInfo(chat.id)) }.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isNotes) {
                Box(Modifier.size(42.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Bookmark, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(22.dp))
                }
            } else Avatar(chat.title, chat.peer ?: chat.id, 42.dp, image = rememberPhoto(platform, chat.id, media.chatPhotos[chat.id]?.bytes))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(chat.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (!group) PremiumMark(state.looks.entries.firstOrNull { state.names[it.key] != "" }?.value, 16.dp)
                    if (chat.muted) { Spacer(Modifier.width(4.dp)); Icon(Icons.Rounded.NotificationsOff, t("알림 꺼짐", "Muted"), tint = extra.muted, modifier = Modifier.size(15.dp)) }
                }
                if (typers.isNotEmpty() && !isNotes) {
                    TypingLine(if (group) typers else emptyList())
                } else {
                    val now = rememberNow(true) / 1000
                    val onlineCount = state.seen.values.count { Format.online(it, now) }
                    val peerSeen = state.seen.values.singleOrNull()
                    val sub = when {
                        isNotes -> t("내 기기에만 보여요", "Only on your devices")
                        chat.channel -> t("구독자 ${chat.others + 1}명", "${chat.others + 1} subscribers")
                        group -> t("멤버 ${chat.others + 1}명", "${chat.others + 1} members") +
                            if (onlineCount > 0) t(", 온라인 ${onlineCount}명", ", $onlineCount online") else ""
                        chat.status == "request" -> t("메시지 요청", "Message request")
                        else -> Format.seenLabel(peerSeen, now)
                    }
                    val live = !group && !isNotes && Format.online(peerSeen, now)
                    Text(sub, style = MaterialTheme.typography.bodySmall, color = if (live) MaterialTheme.colorScheme.primary else extra.muted, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        if (onCall != null) {
            RoundButton(if (chat.peer != null) Icons.Rounded.Call else Icons.Rounded.RecordVoiceOver, if (chat.peer != null) t("전화", "Call") else t("음성 채팅 시작", "Start Voice chat"), onCall)
            Spacer(Modifier.width(8.dp))
        }
        RoundButton(Icons.Rounded.Search, t("대화에서 찾기", "Search in chat")) { nav.push(Route.ChatSearch(chat.id)) }
        // On a phone the name pill already opens the chat info: no room for both.
        if (!isNotes && !platform.isPhone) {
            Spacer(Modifier.width(8.dp))
            RoundButton(Icons.Rounded.MoreVert, t("대화 정보", "Chat info")) { nav.push(Route.ChatInfo(chat.id)) }
        }
    }
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(50.dp).shadow(4.dp, CircleShape).clip(CircleShape).background(extra.floating).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label) }
}

/** The pinned messages: the one shown, tap for the next and jump to it. */
@Composable
private fun PinnedBar(state: UiState, listState: androidx.compose.foundation.lazy.LazyListState, msgs: List<Message>) {
    val scope = rememberCoroutineScope()
    val pins = state.rich.pins
    var at by remember(pins.size) { mutableStateOf(0) }
    val p = pins[at.coerceIn(0, pins.lastIndex)]
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp).shadow(3.dp, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp))
            .background(extra.floating).clickable {
                val idx = msgs.asReversed().indexOfFirst { it.id == p.messageId }
                if (idx >= 0) scope.launch { listState.animateScrollToItem(idx) }
                at = (at + 1) % pins.size
            }.padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // One segment per pin; the shown one is bright.
        Column(Modifier.height(36.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            pins.take(4).indices.forEach { i ->
                Box(Modifier.width(3.dp).weight(1f).clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = if (i == at.coerceAtMost(3)) 1f else 0.35f)))
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (pins.size > 1) t("고정된 메시지 ${at + 1}/${pins.size}", "Pinned ${at + 1}/${pins.size}") else t("고정된 메시지", "Pinned message"),
                color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge,
            )
            Text(p.text ?: t("메시지", "Message"), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        }
        Icon(Icons.Rounded.PushPin, null, tint = extra.muted, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun UnreadLine() {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp).background(Color(0x55000000)).padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
        Text(t("안 읽은 메시지", "Unread messages"), color = Color.White, style = MaterialTheme.typography.labelLarge)
    }
}

/** A colour per member for names in groups. */
/** A sender's name colour: their premium pick, or the slot of their id (reference avatar_nameInMessage*). */
@Composable
private fun nameColor(id: String): Color {
    val pick = LocalLooks.current[id]?.color?.toInt()
    return extra.names[pick ?: TreeColors.slot(id)]
}

private fun roleColor(hex: String, fallback: Color): Color =
    runCatching { Color(("FF" + hex.removePrefix("#")).toLong(16)) }.getOrDefault(fallback)

/** One to three emoji and nothing else: shown large, without a bubble. */
internal fun bigEmoji(text: String?): Boolean {
    if (text == null || text.isBlank() || text.length > 16) return false
    var count = 0
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        i += Character.charCount(cp)
        when {
            cp == 0x200D || cp in 0xFE00..0xFE0F || cp in 0x1F3FB..0x1F3FF || cp in 0xE0020..0xE007F -> {}
            cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x2B00..0x2BFF || cp in 0x2190..0x21FF || cp in 0x1F1E6..0x1F1FF -> count++
            cp == ' '.code -> {}
            else -> return false
        }
    }
    return count in 1..3
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    model: AppModel, platform: TreePlatform, state: UiState, media: RichState, chat: Chat, m: Message,
    byId: Map<String, Message>, replyCount: Int,
    mine: Boolean, group: Boolean, firstOfRun: Boolean, lastOfRun: Boolean, onReply: () -> Unit, onQuote: (String) -> Unit = {},
    selecting: Boolean = false, isSelected: Boolean = false, onSelect: () -> Unit = {}, onForward: () -> Unit = {},
    look: Look = Look(), highlighted: Boolean = false, onJump: (String) -> Unit = {}, onSaveToNotes: (() -> Unit)? = null,
    album: List<Message>? = null, nav: TreeNav? = null,
) {
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var revealed by remember(m.id) { mutableStateOf(false) }
    var reminding by remember { mutableStateOf(false) }
    if (reminding) RemindDialog(model, chat, m.id) { reminding = false }
    var editing by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var whoReacted by remember { mutableStateOf(false) }
    var quoting by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf(false) }
    var seenBy by remember { mutableStateOf(false) }
    var openingLink by remember { mutableStateOf<String?>(null) }
    var replyElsewhere by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    openingLink?.let { url -> OpenLinkDialog(url, onClose = { openingLink = null }) { openingLink = null; runCatching { uriHandler.openUri(url) } } }
    val sticker = if (m.kind == "sticker" && !m.deleted) media.stickers[m.id] else null
    val bare = sticker != null || (look.bigEmoji && m.kind == "text" && !m.deleted && m.replyTo == null && bigEmoji(m.text))
    val bubble = if (mine) extra.bubbleMine else extra.bubbleTheirs
    val textColor = if (mine) extra.bubbleMineText else extra.bubbleTheirsText
    val shape = remember(mine, firstOfRun, lastOfRun) { BubbleShape(mine, firstOfRun, lastOfRun) }
    val tail = shape.tail
    val member = state.members.firstOrNull { it.id == m.sender }
    val senderName = state.names[m.sender] ?: member?.name ?: m.sender.take(6)
    val glow by animateColorAsState(
        when {
            isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
            highlighted -> MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
            else -> Color.Transparent
        },
    )
    // Swipe right to answer: the bubble follows the finger, a reply arrow shows behind it.
    val swipeOk = look.swipeReply && !selecting && !m.deleted && chat.status != "request"
    val reach = with(LocalDensity.current) { 72.dp.toPx() }
    var dx by remember(m.id) { mutableFloatStateOf(0f) }
    Box(Modifier.fillMaxWidth()) {
    if (dx > 0f) Box(
        Modifier.align(Alignment.CenterStart).padding(start = 10.dp).size(34.dp).alpha((dx / reach).coerceIn(0f, 1f))
            .clip(CircleShape).background(extra.floating),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.AutoMirrored.Rounded.Reply, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp)) }
    Row(
        Modifier.fillMaxWidth()
            .offset { IntOffset(dx.roundToInt(), 0) }
            .draggable(
                rememberDraggableState { d -> dx = (dx + d).coerceIn(0f, reach) }, Orientation.Horizontal, enabled = swipeOk,
                onDragStopped = {
                    if (dx >= reach * 0.8f) onReply()
                    animate(dx, 0f) { v, _ -> dx = v }
                },
            )
            .background(glow)
            .let { if (selecting) it.clickable(onClick = onSelect) else it }
            .padding(top = if (firstOfRun) (if (look.compact) 3.dp else 6.dp) else (if (look.compact) 1.dp else 2.dp)),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (group && !mine) {
            if (lastOfRun) Avatar(senderName, member?.account ?: m.sender, 38.dp, image = rememberPhoto(platform, "m:" + m.sender, media.photos[m.sender]?.bytes, 128))
            else Spacer(Modifier.width(38.dp))
            Spacer(Modifier.width(2.dp))
        }
        Box {
            val click = if (selecting) Modifier.clickable(onClick = onSelect)
                else Modifier.combinedClickable(onClick = { revealed = true }, onDoubleClick = onReply, onLongClick = { menu = true })
            if (bare) {
                Column(click.padding(4.dp), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                    if (group && !mine && firstOfRun) Text(senderName, color = nameColor(m.sender), style = TgText.messageSmall)
                    if (sticker != null) StickerImage(model, platform, sticker.pack, sticker.index.toInt(), m.text, 150.dp)
                    else Text(m.text ?: "", fontSize = 46.sp, lineHeight = 54.sp)
                    MetaPill(m, mine, state, replyCount)
                }
            } else {
                Column(
                    Modifier.widthIn(min = 64.dp, max = 336.dp)
                        // A reply panel spans the bubble's content width (QUOTE_SPEC §1), not the whole screen.
                        .then(if (m.replyTo != null || m.extReply != null) Modifier.width(androidx.compose.foundation.layout.IntrinsicSize.Max) else Modifier)
                        .clip(shape).background(bubble).then(click)
                        .padding(start = 12.dp + if (mine) 0.dp else tail, end = 12.dp + if (mine) tail else 0.dp, top = if (look.compact) 5.dp else 7.dp, bottom = if (look.compact) 5.dp else 7.dp),
                ) {
                    if (group && !mine && firstOfRun) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(senderName, color = nameColor(m.sender), style = TgText.messageSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            PremiumMark(LocalLooks.current[m.sender], 14.dp)
                            val role = member?.roles?.firstOrNull()
                            val tag = role?.name ?: if (member?.admin == true) t("관리자", "Admin") else null
                            if (member?.bot != null) { Spacer(Modifier.width(6.dp)); RoleTag(t("봇", "Bot"), extra.botBadge) }
                            if (tag != null) { Spacer(Modifier.width(8.dp)); RoleTag(tag, role?.let { roleColor(it.color, MaterialTheme.colorScheme.primary) } ?: MaterialTheme.colorScheme.primary) }
                        }
                        Spacer(Modifier.height(1.dp))
                    }
                    if (m.forwarded) Text(t("전달된 메시지", "Forwarded"), style = MaterialTheme.typography.labelMedium, color = if (mine) extra.bubbleMineMeta else extra.bubbleMeta)
                    m.via?.let { ViaLine(model, it, if (mine) extra.replyMineName else nameColor(m.sender)) }
                    m.sharedBy?.let { Text(t("$it 님이 공유", "Shared by $it"), style = MaterialTheme.typography.labelMedium, color = if (mine) extra.bubbleMineMeta else extra.bubbleMeta) }
                    m.extReply?.let { x -> ExtReplyQuote(x, mine) }
                    m.replyTo?.let { id -> ReplyQuote(byId[id], state, mine, m.quote, model.session?.memberId(), platform) { if (!selecting) onJump(id) } }
                    when {
                        // Ghost mode: what someone else deleted, faded, with a bin mark.
                        m.deleted && state.ghosts[m.id]?.any { it.kind == "deleted" } == true -> {
                            val was = state.ghosts[m.id]!!.last { it.kind == "deleted" }.text ?: Format.preview(m)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Delete, null, tint = extra.danger.copy(alpha = 0.7f), modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(t("상대가 삭제함", "Deleted by sender"), style = MaterialTheme.typography.labelMedium, color = extra.danger.copy(alpha = 0.8f))
                            }
                            TextWithMeta(AnnotatedString(was), textColor.copy(alpha = 0.5f), m, mine, state, replyCount)
                        }
                        m.deleted -> TextWithMeta(AnnotatedString(t("삭제된 메시지입니다", "This message was deleted")), extra.bubbleMeta, m, mine, state, replyCount)
                        m.kind == "file" && (m.file?.viewOnce == true || (m.file == null && state.files[m.id] == null && m.text == null)) -> { ViewOnceContent(model, platform, m, mine, textColor); MetaRow(m, mine, state, replyCount, Modifier.align(Alignment.End)) }
                        m.kind == "file" && m.file?.voice == true -> { VoiceContent(model, platform, m, mine, textColor); MetaRow(m, mine, state, replyCount, Modifier.align(Alignment.End)) }
                        m.kind == "file" -> {
                            if (album != null) AlbumContent(platform, state, album) else FileContent(model, platform, state, m, textColor)
                            // The caption (reference: under the picture or album, in the bubble).
                            val cap = (album ?: listOf(m)).firstNotNullOfOrNull { it.file?.caption }
                            if (cap != null) {
                                val capFmt = (album ?: listOf(m)).firstOrNull { it.file?.caption != null }?.file?.captionFormatted == true &&
                                    state.chatFeatures.none { it.key == "chat.formatting" && !it.applied }
                                val uri = LocalUriHandler.current
                                val ink = TextInk(
                                    mention = if (mine) textColor else MaterialTheme.colorScheme.primary, code = textColor.copy(alpha = 0.10f),
                                    spoiler = textColor.copy(alpha = 0.55f), quote = MaterialTheme.colorScheme.primary,
                                    link = if (mine) extra.replyMineName else MaterialTheme.colorScheme.primary,
                                    onLink = { url, hidden -> if (hidden) openingLink = url else runCatching { uri.openUri(url) } },
                                )
                                val capEnts = (album ?: listOf(m)).firstOrNull { it.file?.caption != null }?.file?.captionEntities.orEmpty()
                                if (capEnts.isNotEmpty() && state.chatFeatures.none { it.key == "chat.formatting" && !it.applied }) Box(Modifier.padding(top = 6.dp)) {
                                    val actions = RichActions(
                                        openUrl = { url, hidden -> if (hidden) openingLink = url else runCatching { uri.openUri(url) } },
                                        copy = { v, notice -> platform.copy(v); model.notice(notice) },
                                    )
                                    RichMessageBody(cap, capEnts, richInk(mine, textColor, if (mine) extra.replyMineLine else nameColor(m.sender)), revealed, actions,
                                        reserve = metaText(m, replyCount) + if (mine) "    ." else "") { mod -> MetaRow(m, mine, state, replyCount, mod) }
                                }
                                else Box(Modifier.padding(top = 6.dp)) { TextWithMeta(messageText(cap, capFmt, ink, revealed), textColor, m, mine, state, replyCount) }
                            } else MetaRow(m, mine, state, replyCount, Modifier.align(Alignment.End))
                        }
                        m.kind == "dice" -> { DiceContent(model, chat, m, textColor); MetaRow(m, mine, state, replyCount, Modifier.align(Alignment.End)) }
                        m.kind == "game" -> { GameContent(model, platform, chat, m, textColor, if (mine) extra.replyMineName else MaterialTheme.colorScheme.primary); MetaRow(m, mine, state, replyCount, Modifier.align(Alignment.End)) }
                        m.kind == "location" -> { LocationContent(model, platform, media, m, textColor); MetaRow(m, mine, state, replyCount, Modifier.align(Alignment.End)) }
                        m.kind == "event" -> { EventContent(model, chat, media, m, textColor); MetaRow(m, mine, state, replyCount, Modifier.align(Alignment.End)) }
                        m.kind == "todo" -> { state.rich.todos[m.id]?.let { TodoContent(model, state, chat.id, it, textColor, if (mine) extra.replyMineName else MaterialTheme.colorScheme.primary) } ?: Text(Format.preview(m), color = textColor); MetaRow(m, mine, state, replyCount, Modifier.align(Alignment.End)) }
                        m.kind == "contact" -> { ContactContent(model, m, textColor, if (mine) extra.replyMineName else MaterialTheme.colorScheme.primary); MetaRow(m, mine, state, replyCount, Modifier.align(Alignment.End)) }
                        m.kind == "poll" -> { state.rich.polls[m.id]?.let { PollContent(model, state, chat.id, it, textColor, if (mine) extra.replyMineName else MaterialTheme.colorScheme.primary) } ?: Text(Format.preview(m), color = textColor); MetaRow(m, mine, state, replyCount, Modifier.align(Alignment.End)) }
                        else -> {
                            val formatted = m.formatted && state.chatFeatures.none { it.key == "chat.formatting" && !it.applied }
                            val uri = LocalUriHandler.current
                            val ink = TextInk(
                                mention = if (mine) textColor else MaterialTheme.colorScheme.primary,
                                code = textColor.copy(alpha = 0.10f), spoiler = textColor.copy(alpha = 0.55f), quote = MaterialTheme.colorScheme.primary,
                                link = if (mine) extra.replyMineName else MaterialTheme.colorScheme.primary,
                                onLink = { url, hidden -> if (hidden) openingLink = url else runCatching { uri.openUri(url) } },
                            )
                            // The sender's link preview (LinkPreviewUi.kt): above the text with "Move Up", else under it.
                            val lp = m.preview
                            val lpAccent = if (mine) extra.replyMineLine else nameColor(m.sender)
                            if (lp != null && lp.above) MessageLinkPreview(model, platform, lp, lpAccent, textColor) { runCatching { uri.openUri(lp.url) } }
                            // Entities (the rich editor's, APP_PROTOCOL.md 1.1b) where the chat allows formatting; else markup or plain.
                            if (m.entities.isNotEmpty() && state.chatFeatures.none { it.key == "chat.formatting" && !it.applied }) {
                                val actions = RichActions(
                                    openUrl = { url, hidden -> if (hidden) openingLink = url else runCatching { uri.openUri(url) } },
                                    copy = { v, notice -> platform.copy(v); model.notice(notice) },
                                    command = if (chat.status != "request") { cmd -> scope.launch { model.send(chat.id, cmd) } } else null,
                                )
                                RichMessageBody(m.text ?: "", m.entities, richInk(mine, textColor, if (mine) extra.replyMineLine else nameColor(m.sender)), revealed, actions,
                                    reserve = metaText(m, replyCount) + if (mine) "    ." else "") { mod -> MetaRow(m, mine, state, replyCount, mod) }
                            } else MessageBody(m, formatted, ink, revealed, textColor, mine, state, replyCount)
                            if (lp != null && !lp.above) MessageLinkPreview(model, platform, lp, lpAccent, textColor) { runCatching { uri.openUri(lp.url) } }
                        }
                    }
                }
            }
            DropdownMenu(menu, { menu = false }) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Recent ones first, then the usual six.
                    (look.recentEmoji + QUICK_REACTIONS).distinct().take(6).forEach { e ->
                        Text(e, style = MaterialTheme.typography.titleLarge, modifier = Modifier.clip(CircleShape).clickable {
                            menu = false; Looks.update { it.usedEmoji(e) }; scope.launch { model.react(chat.id, m.id, e) }
                        }.padding(6.dp))
                    }
                    IconButton(onClick = { menu = false; picking = true }) { Icon(Icons.Rounded.AddReaction, t("다른 반응", "More reactions"), tint = extra.muted) }
                }
                HorizontalDivider()
                if (!m.deleted && onSaveToNotes != null) DropdownMenuItem({ Text(t("내 메모에 저장", "Save to notes")) }, leadingIcon = { Icon(Icons.Rounded.Bookmark, null) }, onClick = { menu = false; onSaveToNotes() })
                if (!m.deleted && chat.status != "request") DropdownMenuItem({ Text(t("답장", "Reply")) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Reply, null) }, onClick = { menu = false; onReply() })
                if (!m.deleted && chat.status != "request" && m.kind == "text" && !m.text.isNullOrBlank()) DropdownMenuItem({ Text(t("인용", "Quote")) }, leadingIcon = { Icon(Icons.Rounded.FormatQuote, null) }, onClick = { menu = false; quoting = true })
                if (!m.deleted && m.kind == "text" && !m.text.isNullOrBlank() && state.rich.forwardingAllowed) DropdownMenuItem({ Text(t("다른 대화에 답장", "Reply in Another Chat")) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Reply, null) }, onClick = { menu = false; replyElsewhere = true })
                if (!m.deleted && state.rich.forwardingAllowed) DropdownMenuItem({ Text(t("전달", "Forward")) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Forward, null) }, onClick = { menu = false; onForward() })
                DropdownMenuItem({ Text(t("선택", "Select")) }, leadingIcon = { Icon(Icons.Rounded.CheckCircle, null) }, onClick = { menu = false; onSelect() })
                if (!m.deleted) DropdownMenuItem({ Text(t("나중에 알림", "Remind me")) }, leadingIcon = { Icon(Icons.Rounded.Alarm, null) }, onClick = { menu = false; reminding = true })
                if (m.kind == "text" && state.rich.forwardingAllowed) DropdownMenuItem({ Text(t("복사", "Copy")) }, leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) }, onClick = {
                    menu = false; platform.copy(m.text ?: "")
                    // Inside the app the copy keeps its formatting (reference copies with entities).
                    RichClipboard.last = RichText.ofMessage(m.text ?: "", m.entities)
                    model.notice(t("복사했어요", "Copied"))
                })
                if (state.rich.mayPin) DropdownMenuItem({ Text(if (state.rich.pins.any { it.messageId == m.id }) t("고정 해제", "Unpin") else t("고정", "Pin")) }, leadingIcon = { Icon(Icons.Rounded.PushPin, null) }, onClick = {
                    menu = false
                    scope.launch { if (state.rich.pins.any { it.messageId == m.id }) model.unpinMessage(chat.id, m.id) else model.pinMessage(chat.id, m.id, model.pinChoices().firstOrNull()?.second) }
                })
                if (mine && m.kind == "text" && !m.deleted) DropdownMenuItem({ Text(t("수정", "Edit")) }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { menu = false; editing = true })
                if (mine && m.status == "failed") DropdownMenuItem({ Text(t("다시 보내기", "Retry")) }, leadingIcon = { Icon(Icons.Rounded.Refresh, null) }, onClick = { menu = false; scope.launch { model.retrySend(m.id) } })
                if (mine && group && !m.deleted && m.status != "failed" && m.status != "pending") DropdownMenuItem({ Text(t("읽은 사람", "Seen by")) }, leadingIcon = { Icon(Icons.Rounded.DoneAll, null) }, onClick = { menu = false; seenBy = true })
                DropdownMenuItem({ Text(t("삭제", "Delete"), color = extra.danger) }, leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = extra.danger) }, onClick = {
                    menu = false
                    if (m.status == "failed" || m.status == "pending") scope.launch { model.cancelSend(m.id) } else deleting = true
                })
                if (!mine && !m.deleted && state.groups.mayDelete) DropdownMenuItem({ Text(t("삭제 (관리자)", "Delete (admin)"), color = extra.danger) }, leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = extra.danger) }, onClick = {
                    menu = false
                    scope.launch { model.deleteAsModerator(chat.id, m.id) }
                })
                if (!mine) DropdownMenuItem({ Text(t("신고", "Report"), color = extra.danger) }, leadingIcon = { Icon(Icons.Rounded.Flag, null, tint = extra.danger) }, onClick = { menu = false; reporting = true })
            }
        }
    }
    }
    if (picking) androidx.compose.material3.AlertDialog(
        onDismissRequest = { picking = false },
        title = { Text(t("반응 고르기", "Pick a reaction")) },
        text = { EmojiGrid(Modifier.fillMaxWidth().height(320.dp)) { e -> picking = false; scope.launch { model.react(chat.id, m.id, e) } } },
        confirmButton = {},
        dismissButton = { androidx.compose.material3.TextButton(onClick = { picking = false }) { Text(t("닫기", "Close")) } },
    )
    if (whoReacted) WhoReactedDialog(state, m, model.session?.memberId()) { whoReacted = false }
    if (quoting) QuoteDialog(m.text ?: "", onClose = { quoting = false }) { q -> quoting = false; onQuote(q) }
    if (deleting) DeleteMessageDialog(mine, !m.deleted, if (chat.others == 1) chat.title else null, onClose = { deleting = false }) { forAll ->
        deleting = false
        scope.launch { if (forAll) model.deleteForAll(chat.id, m.id) else model.deleteForMe(chat.id, m.id) }
    }
    if (reporting) ReportDialog(onClose = { reporting = false }) { reason ->
        reporting = false
        scope.launch { if (model.report(chat.id, listOf(m.id), reason) != null) model.notice(t("신고했어요. 운영팀이 확인해요.", "Reported. The team will review it.")) }
    }
    if (seenBy) ReadByDialog(model, state, chat.id, m.id) { seenBy = false }
    if (replyElsewhere) ChatPickDialog(state, t("어느 대화에 답장할까요?", "Reply in…"), chat.id, onClose = { replyElsewhere = false }) { target ->
        replyElsewhere = false
        val who = if (mine) state.name else state.names[m.sender]?.takeIf { it.isNotBlank() } ?: m.sender.take(6)
        nav?.extReply = uniffi.tree_ffi.ExtReplyInfo(who.take(64), Format.stripMarkup(m.text ?: "").take(1024), chat.title.take(128))
        nav?.push(Route.Chat(target.id))
    }
    if (m.reactions.isNotEmpty()) {
        Row(
            Modifier.fillMaxWidth().padding(top = 3.dp, start = if (group && !mine) 44.dp else 0.dp),
            horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        ) {
            m.reactions.forEach { rx ->
                val own = model.session?.memberId() in rx.members
                Row(
                    Modifier.padding(end = 4.dp).clip(RoundedCornerShape(14.dp))
                        .background(if (own) MaterialTheme.colorScheme.primary.copy(alpha = 0.30f) else extra.floating)
                        // Tap: add or take back mine. Hold: who reacted.
                        .combinedClickable(onLongClick = { whoReacted = true }) { scope.launch { model.react(chat.id, m.id, rx.emoji, remove = own) } }
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(rx.emoji)
                    if (rx.members.size > 1) { Spacer(Modifier.width(3.dp)); Text(rx.members.size.toString(), style = MaterialTheme.typography.labelMedium) }
                }
            }
        }
    }
    if (editing) RichEditDialog(RichText.ofMessage(m.text ?: "", m.entities), formatting = state.chatFeatures.none { it.key == "chat.formatting" && !it.applied }, onClose = { editing = false }) { r ->
        // Editing keeps the formatting: the new text's entities go with it.
        val ents = RichText.entities(r).map { it.toEntity() }
        scope.launch { if (ents.isNotEmpty() || m.entities.isNotEmpty()) model.editRich(chat.id, m.id, r.text, ents) else model.edit(chat.id, m.id, r.text) }
        editing = false
    }
}

@Composable
private fun RoleTag(text: String, color: Color) {
    Text(
        text, color = color, style = MaterialTheme.typography.labelMedium, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(color.copy(alpha = 0.16f)).padding(horizontal = 7.dp, vertical = 1.dp),
    )
}

/** Each reaction and who gave it. */
@Composable
private fun WhoReactedDialog(state: UiState, m: Message, me: String?, onClose: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onClose,
        title = { Text(t("반응한 사람", "Reactions")) },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                m.reactions.forEach { rx ->
                    Row(verticalAlignment = Alignment.Top) {
                        Text(rx.emoji, fontSize = 22.sp, modifier = Modifier.width(40.dp))
                        Text(
                            rx.members.joinToString(", ") { id -> if (id == me) t("나", "You") else state.names[id] ?: state.members.firstOrNull { it.id == id }?.name ?: id.take(6) },
                            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onClose) { Text(t("닫기", "Close")) } },
    )
}

/**
 * The answered message above the reply (docs/QUOTE_SPEC.md §1): full bubble
 * width, corners 5/4/4/5, a 3 dp line, background the line colour at 10 %
 * (12 % in my bubble at night), name and text 14, a 31 dp thumbnail, a quote
 * reply up to 5 lines with a 16 dp quote mark top-right, and the premium
 * reply emoji pattern. A deleted original shows no panel at all.
 */
@Composable
private fun ReplyQuote(original: Message?, state: UiState, mine: Boolean, quote: String? = null, me: String? = null, platform: TreePlatform? = null, onClick: () -> Unit) {
    if (original?.deleted == true) return
    // As in the reference theme: in my bubble one fixed colour (chat_outReply*), in others' the sender's colour.
    val accent = if (mine) extra.replyMineLine else if (original != null) nameColor(original.sender) else extra.bubbleMeta
    val nameInk = if (mine) extra.replyMineName else accent
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.4f
    val bg = accent.copy(alpha = if (mine && dark) 0.12f else 0.10f)
    val emoji = original?.let { LocalLooks.current[it.sender] }?.replyEmoji
    val shape = RoundedCornerShape(topStart = 5.dp, topEnd = 4.dp, bottomEnd = 4.dp, bottomStart = 5.dp)
    val f = original?.file ?: original?.let { state.files[it.id] }
    val thumb = f?.thumbnail?.takeIf { f.mime.startsWith("image/") && !f.spoiler }
    val bmp = remember(original?.id, thumb) { thumb?.let { platform?.decodeImage(it) } }
    Box(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp).clip(shape).background(bg).clickable(enabled = original != null, onClick = onClick)) {
        if (emoji != null) ReplyEmojiPattern(emoji, accent, quote != null, Modifier.matchParentSize())
        Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().background(accent))
            if (bmp != null) Image(bmp, null, contentScale = ContentScale.Crop, modifier = Modifier.padding(start = 5.dp, top = 5.dp, bottom = 5.dp).size(31.dp).clip(RoundedCornerShape(4.dp)))
            Column(Modifier.weight(1f).padding(start = 8.dp, end = if (quote != null) 22.dp else 8.dp, top = 3.dp, bottom = 5.dp)) {
                Text(original?.let { o -> state.names[o.sender]?.takeIf { it.isNotBlank() } ?: if (o.sender == me) state.name else o.sender.take(6) } ?: t("메시지", "Message"),
                    color = nameInk, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (quote != null) quote else original?.let { Format.preview(it) } ?: t("이전 메시지", "Earlier message"),
                    fontSize = 14.sp, lineHeight = 18.sp, maxLines = if (quote != null) 5 else 1, overflow = TextOverflow.Ellipsis,
                    color = if (mine) extra.replyMineText else extra.replyTheirsText)
            }
        }
        if (quote != null) Icon(Icons.Rounded.FormatQuote, null, tint = accent, modifier = Modifier.align(Alignment.TopEnd).padding(top = 3.dp, end = 3.dp).size(16.dp))
    }
}

/** Reference reply emoji pattern (QUOTE_SPEC §1.11): 7 copies (dx, dy, scale, alpha) from right−15 / top+21, at 30 %. */
private val REPLY_EMOJI_SPOTS = listOf(
    floatArrayOf(4f, -6.33f, 1f, 1f), floatArrayOf(30f, 3f, 0.78f, 0.9f), floatArrayOf(46f, -17f, 0.6f, 0.6f), floatArrayOf(69.66f, -0.666f, 0.87f, 0.7f),
    floatArrayOf(98f, -12.6f, 1.03f, 0.3f), floatArrayOf(51f, 24f, 1f, 0.5f), floatArrayOf(6.33f, 20f, 0.77f, 0.7f),
)

@Composable
private fun ReplyEmojiPattern(emoji: String, tint: Color, quoteIcon: Boolean, modifier: Modifier) {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    Box(modifier.drawBehind {
        val x0 = maxOf(size.width - (if (quoteIcon) 27.dp else 15.dp).toPx(), size.width / 2)
        val y0 = minOf(size.height / 2, 21.dp.toPx())
        REPLY_EMOJI_SPOTS.forEach { (dx, dy, scale, a) ->
            val layout = measurer.measure(emoji, androidx.compose.ui.text.TextStyle(fontSize = (14f * scale).sp, color = tint))
            drawText(layout, alpha = 0.30f * a, topLeft = androidx.compose.ui.geometry.Offset(
                x0 - dx.dp.toPx() - layout.size.width / 2f, y0 + dy.dp.toPx() - layout.size.height / 2f))
        }
    })
}

/**
 * Message text with block quotes (QUOTE_SPEC §2): each run of "> " lines is a
 * block — 14 sp text 10 dp right of a 3 dp line, background the line colour at
 * 10 % (12 % in my bubble at night), corners 5, a 16 dp quote mark top-right.
 */
@Composable
private fun MessageBody(m: Message, formatted: Boolean, ink: TextInk, revealed: Boolean, textColor: Color, mine: Boolean, state: UiState, replyCount: Int) {
    val text = m.text ?: Format.preview(m)
    if (!formatted || text.lines().none { it.startsWith("> ") }) {
        TextWithMeta(remember(text, formatted, revealed, ink) { messageText(text, formatted, ink, revealed) }, textColor, m, mine, state, replyCount)
        return
    }
    val blocks = mutableListOf<Pair<Boolean, MutableList<String>>>()
    text.lines().forEach { l ->
        val q = l.startsWith("> ")
        if (blocks.isEmpty() || blocks.last().first != q) blocks.add(q to mutableListOf())
        blocks.last().second.add(if (q) l.removePrefix("> ") else l)
    }
    val line = if (mine) extra.replyMineLine else nameColor(m.sender)
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.4f
    Column {
        blocks.forEachIndexed { i, (quote, lines) ->
            val body = lines.joinToString("\n")
            val last = i == blocks.lastIndex
            if (!quote) {
                if (last) TextWithMeta(messageText(body, true, ink, revealed), textColor, m, mine, state, replyCount)
                else Text(messageText(body, true, ink, revealed), color = textColor, style = TgText.message)
            } else {
                val whole = blocks.size == 1
                Box(Modifier.padding(top = if (whole) 2.dp else if (i == 0) 4.dp else 3.dp, bottom = if (whole) 2.dp else 4.dp)
                    .clip(RoundedCornerShape(5.dp)).background(line.copy(alpha = if (mine && dark) 0.12f else 0.10f))) {
                    Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
                        Box(Modifier.width(3.dp).fillMaxHeight().background(line))
                        Text(messageText(body, true, ink, revealed), color = textColor, fontSize = 14.sp, lineHeight = 19.sp,
                            modifier = Modifier.padding(start = 7.dp, end = 24.dp, top = 1.5.dp, bottom = 4.dp))
                    }
                    Icon(Icons.Rounded.FormatQuote, null, tint = line, modifier = Modifier.align(Alignment.TopEnd).padding(top = 3.dp, end = 3.dp).size(16.dp))
                }
                if (last) MetaRow(m, mine, state, replyCount, Modifier.align(Alignment.End))
            }
        }
    }
}

/**
 * The text with the time tucked into its last line: an invisible copy of the
 * time at the end reserves the room, so the real one sits beside short
 * lines and drops below only when the line is full.
 */
@Composable
private fun TextWithMeta(text: AnnotatedString, color: Color, m: Message, mine: Boolean, state: UiState, replyCount: Int) {
    val reserve = metaText(m, replyCount) + if (mine) "    " else ""
    Box {
        Text(
            buildAnnotatedString {
                append(text)
                withStyle(SpanStyle(color = Color.Transparent, fontSize = 12.sp)) { append("  $reserve") }
            },
            color = color, style = TgText.message,
        )
        MetaRow(m, mine, state, replyCount, Modifier.align(Alignment.BottomEnd))
    }
}

private fun metaText(m: Message, replyCount: Int): String =
    (if (replyCount > 0) "↩ $replyCount  " else "") + (if (m.edited) t("수정됨 ", "edited ") else "") + Format.clock(m.receivedAt)

@Composable
private fun MetaRow(m: Message, mine: Boolean, state: UiState, replyCount: Int, modifier: Modifier = Modifier, color: Color = if (mine) extra.bubbleMineMeta else extra.bubbleMeta) {
    Row(modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        if (replyCount > 0) {
            Icon(Icons.AutoMirrored.Rounded.Reply, t("답장", "Replies"), tint = color, modifier = Modifier.size(13.dp))
            Text(" $replyCount  ", style = TgText.messageTime, color = color)
        }
        if (m.edited) {
            // Ghost mode: earlier versions kept; tap to see them.
            val earlier = state.ghosts[m.id]?.filter { it.kind == "edit" }.orEmpty()
            var history by remember { mutableStateOf(false) }
            Text(t("수정됨 ", "edited "), style = TgText.messageTime, color = color,
                textDecoration = if (earlier.isNotEmpty()) androidx.compose.ui.text.style.TextDecoration.Underline else null,
                modifier = if (earlier.isNotEmpty()) Modifier.clickable { history = true } else Modifier)
            if (history) androidx.compose.material3.AlertDialog(
                onDismissRequest = { history = false },
                title = { Text(t("수정 기록", "Edit history")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        earlier.forEach { e ->
                            Column {
                                Text(Format.stamp(e.at), style = MaterialTheme.typography.labelMedium, color = extra.muted)
                                Text(e.text ?: "", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        Column {
                            Text(t("지금", "Now"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(m.text ?: "", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                },
                confirmButton = { androidx.compose.material3.TextButton(onClick = { history = false }) { Text(t("닫기", "Close")) } },
            )
        }
        Text(Format.clock(m.receivedAt), style = TgText.messageTime, color = color)
        if (mine) {
            Spacer(Modifier.width(3.dp))
            when (m.status) {
                "pending" -> Icon(Icons.Rounded.Schedule, t("보내는 중", "Sending"), tint = color, modifier = Modifier.size(14.dp))
                "failed" -> Icon(Icons.Rounded.ErrorOutline, t("보내지 못함", "Not sent"), tint = extra.danger, modifier = Modifier.size(14.dp))
                else -> Icon(if (m.id in state.readMine) Icons.Rounded.DoneAll else Icons.Rounded.Done, if (m.id in state.readMine) t("읽음", "Read") else t("보냄", "Sent"),
                    tint = if (m.id in state.readMine && color != Color.White) extra.readTick else color, modifier = Modifier.size(15.dp))
            }
        }
    }
}

/** Time on its own small pill (stickers and big emoji have no bubble). */
@Composable
private fun MetaPill(m: Message, mine: Boolean, state: UiState, replyCount: Int) {
    Box(Modifier.padding(top = 2.dp).clip(RoundedCornerShape(10.dp)).background(Color(0x66000000)).padding(horizontal = 7.dp, vertical = 1.dp)) {
        MetaRow(m, mine, state, replyCount, color = Color.White)
    }
}

/** A sticker picture, from the shared cache; its emoji while it loads or if it cannot. */
@Composable
private fun StickerImage(model: AppModel, platform: TreePlatform, pack: String, index: Int, emoji: String?, size: androidx.compose.ui.unit.Dp) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val img by rememberImage(platform, "sticker:$pack:$index", px) { model.rich.stickerImage(pack, index) }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        val b = img
        if (b != null) Image(b, emoji, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else Text(emoji ?: "🙂", fontSize = (size.value * 0.45f).sp)
    }
}

/** The floating composer: emoji and stickers, the field, attach, send. */
@OptIn(ExperimentalFoundationApi::class)
/** Emoji to type, and the installed sticker packs (a recycling grid: only what is on screen is held). */
@Composable
internal fun StickerPanel(model: AppModel, platform: TreePlatform, media: RichState, chat: Chat, onBotFather: () -> Unit, onEmoji: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val packs = media.packs.filter { !it.emojiPack }
    // Tabs: emoji, GIF (when the server relays them), each pack, then managing packs.
    val gif = media.relays.gif
    var tab by remember { mutableStateOf("emoji") }
    Column(Modifier.fillMaxWidth().height(300.dp)) {
        HorizontalDivider(color = extra.divider)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PanelTab(t("이모지", "Emoji"), tab == "emoji") { tab = "emoji" }
            if (gif) PanelTab("GIF", tab == "gif") { tab = "gif" }
            packs.forEach { p -> PanelTab(p.title, tab == p.id) { tab = p.id } }
            PanelTab("+", tab == "packs") { tab = "packs" }
        }
        when (tab) {
            "emoji" -> EmojiGrid(Modifier.fillMaxSize(), onPick = onEmoji)
            "gif" -> GifTab(model, platform, media, chat)
            "packs" -> Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BotFatherAvatar(56.dp)
                Text(t("스티커 팩은 BotFather에게 만들거나 링크로 추가해요.", "Make sticker packs or add one by link with BotFather."), color = extra.muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                PillButton(t("BotFather에게 가기", "Open BotFather"), onBotFather)
            }
            else -> {
                val p = packs.firstOrNull { it.id == tab }
                if (p != null) LazyVerticalGrid(GridCells.Adaptive(84.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp)) {
                    items(p.items.size, key = { "${p.id}:$it" }) { i ->
                        Box(Modifier.padding(4.dp).clip(RoundedCornerShape(14.dp)).clickable { scope.launch { model.rich.sendSticker(chat.id, p.id, i) } }.padding(4.dp)) {
                            StickerImage(model, platform, p.id, i, p.items[i].emoji, 72.dp)
                        }
                    }
                }
            }
        }
    }
}

/** GIF search through the server's relay; the pick is fetched by this device and sent encrypted. */
@Composable
private fun GifTab(model: AppModel, platform: TreePlatform, media: RichState, chat: Chat) {
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    LaunchedEffect(q) { kotlinx.coroutines.delay(350); model.rich.searchGifs(q.ifBlank { "hello" }) }
    Column {
        SearchField(q, { q = it }, t("GIF 검색", "Search GIFs"))
        LazyVerticalGrid(GridCells.Adaptive(110.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp)) {
            items(media.gifs.size, key = { media.gifs[it].media }) { i ->
                val g = media.gifs[i]
                val img by rememberImage(platform, "gif:" + (g.preview ?: g.media), 240) { model.rich.gifPreview(g) }
                Box(Modifier.padding(3.dp).height(90.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(extra.divider)
                    .clickable { scope.launch { model.rich.sendGif(chat.id, g) } }) {
                    img?.let { Image(it, g.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                }
            }
        }
    }
}

@Composable
private fun PanelTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label, style = MaterialTheme.typography.labelLarge, maxLines = 1,
        color = if (selected) MaterialTheme.colorScheme.primary else extra.muted,
        modifier = Modifier.clip(RoundedCornerShape(14.dp))
            .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
private fun RequestBanner(model: AppModel, chat: Chat) {
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp).clip(RoundedCornerShape(22.dp)).background(extra.floating).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(t("메시지 요청", "Message request"), style = MaterialTheme.typography.titleSmall)
        val labels = chat.labels.map {
            when (it) {
                "not_contact" -> t("연락처 아님", "Not a contact")
                "no_common_group" -> t("함께 있는 그룹 없음", "No groups in common")
                "name_unverified" -> t("이름 확인 안 됨", "Name not verified")
                else -> it
            }
        }
        if (labels.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { labels.forEach { Tag(it, extra.warning) } }
        Text(t("수락하기 전에는 상대가 내가 읽었는지 알 수 없어요. 모르는 사람이 돈이나 코드를 요구하면 사기를 조심하세요.", "Until you accept, they can't tell you read it. Be careful if a stranger asks for money or codes."), style = MaterialTheme.typography.bodySmall, color = extra.muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { PillButton(t("수락", "Accept"), { scope.launch { model.accept(chat.id) } }) }
            OutlinedButton(onClick = { scope.launch { model.decline(chat.id, false) } }, modifier = Modifier.height(54.dp), shape = RoundedCornerShape(27.dp)) { Text(t("거절", "Decline")) }
            OutlinedButton(onClick = { scope.launch { model.decline(chat.id, true) } }, modifier = Modifier.height(54.dp), shape = RoundedCornerShape(27.dp)) {
                Icon(Icons.Rounded.Block, null, tint = extra.danger, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("차단", "Block"), color = extra.danger)
            }
        }
    }
}

@Composable
private fun DaySeparator(at: Long) {
    Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) { DayChip(at) }
}

@Composable
private fun DayChip(at: Long) {
    Text(
        Format.day(at), style = MaterialTheme.typography.labelMedium, color = Color.White,
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0x66000000)).padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

@Composable
private fun SystemLine(text: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = extra.muted,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)).padding(horizontal = 12.dp, vertical = 5.dp))
    }
}

@Composable
private fun FileContent(model: AppModel, platform: TreePlatform, state: UiState, m: Message, textColor: Color) {
    val f = m.file ?: state.files[m.id]
    val image = f?.mime?.startsWith("image/") == true
    val thumb = f?.thumbnail
    val bitmap = remember(m.id, thumb) { thumb?.let { platform.decodeImage(it) } }
    if (image && bitmap != null) {
        SpoilerImage(bitmap, f.name, f.spoiler, Modifier.widthIn(max = 280.dp).heightIn(max = 300.dp).clip(RoundedCornerShape(12.dp))) { platform.saveAs(m.id, f.name) }
        return
    }
    // Music (an audio file, not a voice note): the reference audio row, title from the name.
    val music = f?.mime?.startsWith("audio/") == true && !f.voice
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { f?.let { platform.saveAs(m.id, it.name) } }) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
            Icon(if (music) Icons.Rounded.MusicNote else if (image) Icons.Rounded.Image else if (m.id in state.downloaded) Icons.Rounded.InsertDriveFile else Icons.Rounded.Download, null, tint = MaterialTheme.colorScheme.onPrimary)
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text((if (music) f?.name?.substringBeforeLast('.') else f?.name) ?: m.text ?: t("파일", "File"), color = textColor, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(f?.let { (if (music) t("음악 · ", "Music · ") else "") + Format.size(it.size.toLong()) } ?: "", color = textColor.copy(alpha = 0.6f), style = MaterialTheme.typography.bodySmall)
        }
    }
    state.transfers[m.id]?.let { tr ->
        val scope = rememberCoroutineScope()
        val p = if (tr.total.toLong() > 0) tr.done.toFloat() / tr.total.toFloat() else 0f
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(170.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(textColor.copy(alpha = 0.15f))) {
                Box(Modifier.fillMaxWidth(p).height(5.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.primary))
            }
            Spacer(Modifier.width(8.dp))
            // Large files can wait: pause and pick up where it stopped.
            val paused = tr.state == "paused" || tr.state == "failed"
            Text(if (paused) t("계속", "Resume") else t("멈춤", "Pause"), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { scope.launch { if (paused) model.resumeTransfer(m.id) else model.pauseTransfer(m.id) } }.padding(4.dp))
        }
    }
}

@Composable
private fun PollContent(model: AppModel, state: UiState, group: String, p: uniffi.tree_ffi.PollInfo, textColor: Color, accent: Color) {
    val scope = rememberCoroutineScope()
    val total = p.counts.sum().toInt().coerceAtLeast(1)
    val me = model.session?.memberId()
    var adding by remember(p.id) { mutableStateOf<String?>(null) }
    Column(Modifier.width(260.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(p.question, color = textColor, style = MaterialTheme.typography.titleSmall)
        // Reference labels: Anonymous Quiz / Quiz / Anonymous Poll / Public Poll, and "ends in".
        val kind = when {
            p.quiz && p.anonymous -> t("익명 퀴즈", "Anonymous quiz")
            p.quiz -> t("퀴즈", "Quiz")
            p.anonymous -> t("익명 투표", "Anonymous poll")
            else -> t("공개 투표", "Public poll")
        }
        val left = p.closesAt?.let { it - System.currentTimeMillis() / 1000 }?.takeIf { it > 0 && !p.closed }
        Text(
            kind + " · " + t("${p.voters}명 참여", "${p.voters} voted") + when {
                p.closed -> t(" · 마감", " · closed")
                left != null -> " · " + t("${Format.span(left)} 후 마감", "ends in ${Format.span(left)}")
                else -> ""
            },
            color = textColor.copy(alpha = 0.6f), style = MaterialTheme.typography.bodySmall,
        )
        val answered = p.mine.isNotEmpty()
        val locked = p.closed || (p.noRevote && answered)
        p.order.map { it.toInt() }.filter { it < p.options.size }.forEach { i ->
            val o = p.options[i]
            val n = p.counts.getOrNull(i)?.toInt() ?: 0
            val chosen = i.toUInt() in p.mine
            // A quiz shows right (green) and a wrong pick (red) once answered.
            val right = p.correct == i.toUInt()
            val quizInk = when {
                p.quiz && p.correct != null && right -> TreeColors.TileGreen
                p.quiz && chosen && !right && p.correct != null -> extra.danger
                else -> null
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(enabled = !locked) {
                val now = if (p.multi) (if (chosen) p.mine - i.toUInt() else p.mine + i.toUInt()) else listOf(i.toUInt())
                scope.launch { model.vote(group, p.id, now.map { it.toInt() }) }
            }.padding(vertical = 2.dp)) {
                Row {
                    val mark = when { quizInk == TreeColors.TileGreen -> "✓ "; quizInk != null -> "✕ "; chosen -> "✓ "; else -> "" }
                    Text(mark + o, color = quizInk ?: textColor, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    if (!p.resultsHidden) Text("${n * 100 / total}%", color = textColor.copy(alpha = 0.6f), style = MaterialTheme.typography.bodySmall)
                }
                // Reference PollAddedByAtTime: "Added by X".
                p.addedBy.getOrNull(i)?.let { by ->
                    Text(t("${if (by == me) "나" else state.names[by] ?: by.take(6)} 추가", "Added by ${if (by == me) "you" else state.names[by] ?: by.take(6)}"), color = textColor.copy(alpha = 0.5f), style = MaterialTheme.typography.labelSmall)
                }
                if (!p.resultsHidden) Box(Modifier.fillMaxWidth().padding(top = 4.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(textColor.copy(alpha = 0.12f))) {
                    Box(Modifier.fillMaxWidth(n.toFloat() / total).height(6.dp).clip(RoundedCornerShape(3.dp)).background(quizInk ?: if (chosen) accent else textColor.copy(alpha = 0.45f)))
                }
            }
        }
        if (p.mayAdd) {
            val a = adding
            if (a == null) Text(t("선택지 추가", "Add an Option"), color = accent, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { adding = "" }.padding(vertical = 4.dp))
            else Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.OutlinedTextField(a, { adding = it.take(100) }, singleLine = true, placeholder = { Text(t("선택지…", "Option...")) }, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                androidx.compose.material3.TextButton(onClick = { scope.launch { if (a.isNotBlank()) model.addPollOption(group, p.id, a); adding = null } }) { Text(t("추가", "Add")) }
            }
        }
        if (p.resultsHidden) Text(t("결과는 마감 후에 보여요", "Results appear when it closes"), color = textColor.copy(alpha = 0.6f), style = MaterialTheme.typography.bodySmall)
        if (p.quiz && p.explanation != null && p.correct != null) Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(textColor.copy(alpha = 0.08f)).padding(8.dp),
        ) { Text("💡 " + p.explanation, color = textColor, style = MaterialTheme.typography.bodySmall) }
        // The one who asked can close it for everyone.
        if (!p.closed && p.creator == me) {
            Text(t("투표 마감", "Close poll"), color = accent, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { scope.launch { model.closePoll(group, p.id) } }.padding(vertical = 4.dp))
        }
    }
}

