package app.tree.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import app.tree.shared.createChannel
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.automirrored.rounded.Note
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.luminance
import app.tree.shared.AppModel
import app.tree.shared.Chat
import app.tree.shared.UiState
import app.tree.shared.typersIn
import app.tree.shared.qr.CodeKind
import kotlinx.coroutines.launch

@Composable
fun ChatListScreen(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState) {
    val scope = rememberCoroutineScope()
    var searching by remember { mutableStateOf(nav.startSearch != null) }
    var query by remember { mutableStateOf(nav.startSearch ?: "") }
    LaunchedEffect(Unit) { nav.startSearch?.takeIf { it.isNotBlank() }?.let { model.device.search(it) }; nav.startSearch = null }
    val botFatherLines by model.botFather.lines.collectAsState()
    var fabMenu by remember { mutableStateOf(false) }
    var joinDialog by remember { mutableStateOf(false) }
    var channelDialog by remember { mutableStateOf(false) }
    val search by model.device.search.collectAsState()
    val requests = state.chats.filter { it.status == "request" }
    // Chats waiting behind the undo bar are already out of the list.
    var pending by remember { mutableStateOf<Pending?>(null) }
    var hidden by remember { mutableStateOf(setOf<String>()) }
    val list = model.visibleChats(state).filter { it.status != "request" && it.status != "declined" && it.id !in hidden }
    var picked by remember { mutableStateOf(setOf<String>()) }
    var muteFor by remember { mutableStateOf<Chat?>(null) }
    var folderFor by remember { mutableStateOf<List<Chat>>(emptyList()) }
    var deleteFor by remember { mutableStateOf<Pair<List<Chat>, Boolean>?>(null) }
    val pickedChats = state.chats.filter { it.id in picked }
    fun closePick() { picked = emptySet() }
    // Deleting or archiving waits behind the undo bar (reference UndoView).
    fun later(text: String, ids: List<String>, commit: suspend () -> Unit) {
        hidden = hidden + ids
        pending = Pending(text, commit = { commit(); hidden = hidden - ids.toSet() }, undo = { hidden = hidden - ids.toSet() })
    }
    val swipe = app.tree.shared.Looks.state.collectAsState().value.swipeAction
    fun swiped(c: Chat) {
        when (swipe) {
            "pin" -> scope.launch { model.pin(c.id, !c.pinned) }
            "read" -> scope.launch { if (c.unread > 0 || c.markedUnread) model.markChatRead(c.id) else model.markUnread(c.id, true) }
            "mute" -> if (c.muted) scope.launch { model.unmute(c.id) } else muteFor = c
            "delete" -> deleteFor = listOf(c) to false
            "folders" -> folderFor = listOf(c)
            else -> if (c.archived) scope.launch { model.archive(c.id, false) } else later(t("보관했어요", "Archived"), listOf(c.id)) { model.archive(c.id, true) }
        }
    }

    // The compose button hides while scrolling down and comes back on the way up (CHATLIST_SPEC §8).
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var fabShown by remember { mutableStateOf(true) }
    androidx.compose.runtime.LaunchedEffect(listState) {
        var last = 0
        androidx.compose.runtime.snapshotFlow { listState.firstVisibleItemIndex * 10_000 + listState.firstVisibleItemScrollOffset }.collect { pos ->
            if (pos > last + 8) fabShown = false else if (pos < last - 8 || pos == 0) fabShown = true
            last = pos
        }
    }
    // The chat list is on windowBackgroundWhite: #FFFFFF by day, #181819 at night (CHATLIST_SPEC §1).
    val listBg = if (MaterialTheme.colorScheme.background.luminance() < 0.4f) MaterialTheme.colorScheme.background else Color.White
    Box(Modifier.fillMaxSize().background(listBg)) {
        Column(Modifier.fillMaxSize()) {
            if (picked.isNotEmpty()) {
                ChatSelectionBar(model, state, pickedChats, ::closePick,
                    onMute = { muteFor = pickedChats.first() }, onDelete = { deleteFor = pickedChats to false },
                    onClear = { deleteFor = pickedChats to true }, onFolder = { folderFor = pickedChats })
            } else if (searching) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    Box(Modifier.weight(1f)) {
                        SearchField(query, { query = it; scope.launch { model.device.search(it) } }, t("메시지 검색", "Search messages"))
                    }
                    IconButton(onClick = { searching = false; query = ""; model.device.clearSearch() }) { Icon(Icons.Rounded.Close, t("닫기", "Close")) }
                }
            } else {
                // Reference header (CHATLIST_SPEC §2): 56 dp, our logo and name where the
                // reference has its wordmark, and ⋮ only (the search pill below replaces the icon).
                var topMenu by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Logo(26.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Secretgram", fontSize = 20.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Box {
                        IconButton(onClick = { topMenu = true }) { Icon(Icons.Rounded.MoreVert, t("더 보기", "More")) }
                        DropdownMenu(topMenu, { topMenu = false }) {
                            DropdownMenuItem({ Text(t("QR로 친구 추가", "Add friend by QR")) }, leadingIcon = { Icon(Icons.Rounded.QrCodeScanner, null) }, onClick = { topMenu = false; nav.push(Route.Scan(CodeKind.USERNAME)) })
                            DropdownMenuItem({ Text(t("모두 읽음으로 표시", "Mark all as read")) }, leadingIcon = { Icon(Icons.Rounded.DoneAll, null) }, onClick = {
                                topMenu = false; scope.launch { list.filter { it.unread > 0 || it.markedUnread }.forEach { model.markChatRead(it.id) } }
                            })
                        }
                    }
                }
                FolderChips(model, state) { nav.push(Route.FolderEdit(it)) }
                // Search pill (§3): 40 dp, 11 dp from the edges, radius 20, text colour at 7 % (night) / 5 % (day).
                val ink = MaterialTheme.colorScheme.onSurface
                val night = MaterialTheme.colorScheme.background.luminance() < 0.4f
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 4.dp).height(40.dp).clip(RoundedCornerShape(20.dp))
                        .background(ink.copy(alpha = if (night) 0.07f else 0.05f)).clickable { searching = true }.padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Search, null, tint = ink.copy(alpha = 0.6f), modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(t("대화 검색", "Search Chats"), fontSize = 15.sp, color = ink.copy(alpha = 0.5f))
                }
            }
            // Reference search pager (SearchViewPager: tabs, recent, chats, messages; SearchAndMedia.kt).
            if (searching) {
                SearchPager(model, platform, nav, state, query, search.results) {
                    if (query.isNotBlank() && botFatherMatches(query)) BotFatherRow(model) { nav.push(Route.BotFather) }
                }
                return@Column
            }
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 110.dp)) {
                if (requests.isNotEmpty() && !state.showArchived) {
                    item {
                        RequestsBanner(requests.size) { model.showArchived(false); scope.launch { model.openChat(requests.first().id) }; nav.push(Route.Chat(requests.first().id)) }
                    }
                }
                if (state.showArchived) {
                    item {
                        Row(Modifier.fillMaxWidth().clickable { model.showArchived(false) }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Archive, null, tint = extra.muted)
                            Spacer(Modifier.width(12.dp))
                            Text(t("보관된 대화 · 목록으로 돌아가기", "Archived chats · back to list"), color = extra.muted)
                        }
                    }
                } else if (state.chats.any { it.archived }) {
                    item {
                        // Reference archive row: same measures as a chat; hold for its menu.
                        var archMenu by remember { mutableStateOf(false) }
                        Box {
                            Row(
                                Modifier.fillMaxWidth().combinedClickable(onClick = { model.showArchived(true) }, onLongClick = { archMenu = true })
                                    .height(Dims.dialogRow).padding(start = 11.dp, end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(Dims.dialogAvatar).clip(CircleShape).background(extra.archive), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Archive, null, tint = Color.White) }
                                Spacer(Modifier.width(13.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(t("보관한 대화", "Archived Chats"), style = TgText.dialogName)
                                    Text(state.chats.filter { it.archived }.joinToString(", ") { it.title }, style = TgText.dialogMessage, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                val n = state.chats.count { it.archived && (it.unread > 0 || it.markedUnread) }
                                if (n > 0) CountBadge(n, true)
                            }
                            DropdownMenu(archMenu, { archMenu = false }) {
                                DropdownMenuItem({ Text(t("보관함 설정", "Archive settings")) }, leadingIcon = { Icon(Icons.Rounded.Settings, null) }, onClick = { archMenu = false; nav.push(Route.Settings("archive")) })
                            }
                        }
                    }
                }
                if (!state.showArchived && botFatherLines.isNotEmpty()) item(key = "botFather") { BotFatherRow(model) { nav.push(Route.BotFather) } }
                items(list, key = { it.id }) { c ->
                    SwipeToAct(enabled = picked.isEmpty() && c.id != state.notes, onAct = { swiped(c) }) {
                        ChatRow(model, platform, nav, state, c, selecting = picked.isNotEmpty(), selected = c.id in picked) {
                            picked = if (c.id in picked) picked - c.id else picked + c.id
                        }
                    }
                }
                if (list.isEmpty() && requests.isEmpty()) {
                    item {
                        EmptyState(
                            Icons.Outlined.ChatBubbleOutline, t("아직 대화가 없어요", "No chats yet"),
                            t("친구의 QR을 찍거나 아이디로 초대해서 첫 대화를 시작해 보세요.", "Scan a friend's QR code or invite them by username to start."),
                        ) { PillButton(t("친구 추가", "Add a friend"), { nav.push(Route.Scan(CodeKind.USERNAME)) }) }
                    }
                }
            }
        }
        // New chat: pencil button with a small menu.
        TabsFade(Modifier.align(Alignment.BottomCenter), listBg)
        // Reference compose button: 48 dp, 20 dp from the right, 14 dp above the tab bar.
        androidx.compose.animation.AnimatedVisibility(fabShown, Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 20.dp, bottom = 64.4.dp + 14.dp),
            enter = androidx.compose.animation.scaleIn() + androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.scaleOut() + androidx.compose.animation.fadeOut()) {
        Box {
            FloatingActionButton(
                onClick = { fabMenu = true }, shape = CircleShape, modifier = Modifier.size(48.dp),
                containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
            ) { Icon(Icons.Rounded.Edit, t("새 대화", "New chat"), modifier = Modifier.size(24.dp)) }
            DropdownMenu(fabMenu, { fabMenu = false }) {
                DropdownMenuItem({ Text(t("새 그룹", "New group")) }, leadingIcon = { Icon(Icons.Rounded.GroupAdd, null) }, onClick = { fabMenu = false; nav.push(Route.NewGroup) })
                DropdownMenuItem({ Text(t("QR로 친구 추가", "Add friend by QR")) }, leadingIcon = { Icon(Icons.Rounded.QrCodeScanner, null) }, onClick = { fabMenu = false; nav.push(Route.Scan(CodeKind.USERNAME)) })
                DropdownMenuItem({ Text(t("새 채널", "New channel")) }, leadingIcon = { Icon(Icons.Rounded.Campaign, null) }, onClick = { fabMenu = false; channelDialog = true })
                DropdownMenuItem({ Text(t("초대 링크로 참여", "Join with a link")) }, leadingIcon = { Icon(Icons.Rounded.Link, null) }, onClick = { fabMenu = false; joinDialog = true })
                DropdownMenuItem({ Text(t("나에게 메모", "Note to self")) }, leadingIcon = { Icon(Icons.Rounded.Bookmark, null) }, onClick = {
                    fabMenu = false
                    scope.launch { model.openNotes()?.let { nav.push(Route.Chat(it)) } }
                })
            }
        }
        }
    }
    UndoBarHost(pending) { pending = null }
    muteFor?.let { c -> MuteDialog(model, c) { val others = pickedChats.filter { it.id != c.id }; muteFor = null; scope.launch { others.forEach { o -> model.mute(o.id, null) } }; closePick() } }
    folderFor.firstOrNull()?.let { c -> FolderPickDialog(model, state, c) { folderFor = emptyList(); closePick() } }
    deleteFor?.let { (chats, clearOnly) ->
        DeleteChatsDialog(chats, clearOnly, onDismiss = { deleteFor = null }) { both ->
            deleteFor = null
            closePick()
            val ids = chats.map { it.id }
            if (clearOnly) scope.launch { ids.forEach { model.clearHistory(it, both) } }
            else later(if (ids.size == 1) t("대화를 삭제했어요", "Chat deleted") else t("대화 ${ids.size}개를 삭제했어요", "${ids.size} chats deleted"), ids) { ids.forEach { model.deleteChat(it, both) } }
        }
    }
    if (joinDialog) JoinDialog(model) { joinDialog = false }
    if (channelDialog) {
        var name by remember { mutableStateOf("") }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { channelDialog = false },
            title = { Text(t("새 채널", "New channel")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.OutlinedTextField(name, { name = it.take(64) }, placeholder = { Text(t("채널 이름", "Channel name")) }, singleLine = true, shape = RoundedCornerShape(14.dp))
                    Text(t("관리자만 글을 쓰고, 구독자는 읽어요. 끝단 암호화돼요.", "Admins post, subscribers read. End-to-end encrypted."), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }
            },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { channelDialog = false; scope.launch { model.createChannel(name)?.let { nav.push(Route.Chat(it)) } } }, enabled = name.isNotBlank()) { Text(t("만들기", "Create"), fontWeight = androidx.compose.ui.text.font.FontWeight.Medium) } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { channelDialog = false }) { Text(t("취소", "Cancel")) } },
        )
    }
}

/** Folder tabs with unread counts; hold one for its menu (reference FilterTabsView). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderChips(model: AppModel, state: UiState, onEdit: (String) -> Unit) {
    val folders = listOf<Triple<String?, String, List<String>>>(Triple(null, t("전체", "All"), state.chats.map { it.id })) + state.folders.map { f ->
        Triple(f.name, when (f.kind) {
            "unread" -> t("안 읽음", "Unread")
            "direct" -> t("1:1", "1:1")
            "groups" -> t("그룹", "Groups")
            "quiet" -> t("조용한 대화", "Quiet")
            else -> f.name
        }, f.chats)
    }
    if (folders.size <= 1) return
    val unreadIn = { ids: List<String> -> state.chats.count { it.id in ids && !it.muted && !it.archived && (it.unread > 0 || it.markedUnread) } }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        folders.forEach { (key, label, ids) ->
            val on = state.folder == key
            var menu by remember { mutableStateOf(false) }
            Box {
                Row(
                    Modifier.clip(RoundedCornerShape(18.dp))
                        .background(if (on) MaterialTheme.colorScheme.primary else extra.card)
                        .combinedClickable(onClick = { model.showFolder(key) }, onLongClick = { if (key != null) menu = true })
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                    val n = unreadIn(ids)
                    if (n > 0) {
                        Spacer(Modifier.width(6.dp))
                        Box(Modifier.clip(RoundedCornerShape(9.dp)).background(if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary).padding(horizontal = 6.dp)) {
                            Text(n.toString(), style = TgText.badge, color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onPrimary)
                        }
                    }
                }
                if (key != null) FolderTabMenu(model, state, key, menu, { menu = false }) { onEdit(key) }
            }
        }
    }
}

/** The undo bar above the tabs. */
@Composable
private fun UndoBarHost(pending: Pending?, onGone: () -> Unit) {
    Box(Modifier.fillMaxSize()) { UndoBar(pending, onGone, Modifier.align(Alignment.BottomCenter)) }
}

@Composable
private fun RequestsBanner(count: Int, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)).clickable(onClick = onOpen).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.MailOutline, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(t("메시지 요청 ${count}개", "$count message request" + if (count > 1) "s" else ""), style = MaterialTheme.typography.titleSmall)
            Text(t("모르는 사람이 보낸 대화예요. 수락하기 전엔 상대가 읽음 여부를 몰라요.", "Chats from people you don't know. They can't see you read them until you accept."), style = MaterialTheme.typography.bodySmall, color = extra.muted)
        }
        Chevron()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatRow(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, c: Chat, selecting: Boolean = false, selected: Boolean = false, onSelect: () -> Unit = {}) {
    val me = model.session?.memberId()
    val last = c.last
    val isNotes = c.id == state.notes
    Box {
        Row(
            Modifier.fillMaxWidth()
                .background(if (selected || state.open == c.id) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else androidx.compose.ui.graphics.Color.Transparent)
                // Hold to pick chats (reference action mode); while picking, a tap picks.
                .combinedClickable(onClick = { if (selecting) onSelect() else nav.push(Route.Chat(c.id)) }, onLongClick = onSelect)
                // Reference dialog row (two lines): 70 dp high, 52 dp photo 11 dp from the edge, text from 76 dp.
                .height(Dims.dialogRow).padding(start = 11.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isNotes) {
                Box(Modifier.size(Dims.dialogAvatar).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Bookmark, null, tint = MaterialTheme.colorScheme.onPrimary)
                }
            } else {
                Avatar(c.title, c.peer ?: c.id, Dims.dialogAvatar, image = rememberPhoto(platform, c.id, model.rich.state.collectAsState().value.chatPhotos[c.id]?.bytes))
            }
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Text(c.title, style = TgText.dialogName, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (c.channel) { Spacer(Modifier.width(6.dp)); Tag(t("채널", "Channel"), MaterialTheme.colorScheme.primary) }
                        if (c.muted) { Spacer(Modifier.width(4.dp)); Icon(Icons.Rounded.NotificationsOff, t("알림 꺼짐", "Muted"), tint = extra.muted.copy(alpha = 0.7f), modifier = Modifier.size(12.dp)) }
                    }
                    Spacer(Modifier.width(8.dp))
                    if (last != null && last.sender == me) {
                        val tick = when (last.status) {
                            "pending" -> Icons.Rounded.Schedule
                            "failed" -> Icons.Rounded.ErrorOutline
                            else -> if (last.id in state.readMine) Icons.Rounded.DoneAll else Icons.Rounded.Done
                        }
                        // chats_sentCheck: day #46AA36, night #46ADF3 (CHATLIST_SPEC §4-3).
                        val dark = MaterialTheme.colorScheme.background.luminance() < 0.4f
                        Icon(tick, null, tint = if (last.status == "failed") extra.danger else if (dark) Color(0xFF46ADF3) else Color(0xFF46AA36), modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                    }
                    val hot = (c.unread > 0 || c.markedUnread) && !c.muted
                    val timeInk = if (hot) MaterialTheme.colorScheme.primary else extra.muted
                    val time = last?.let { Format.listTime(it.receivedAt) } ?: ""
                    if (c.pinned && time.isNotEmpty()) {
                        // Pinned (§4-4): pin + time in a 17 dp chip, radius 8.5, the time colour at 27/255.
                        Row(Modifier.height(17.dp).clip(RoundedCornerShape(8.5.dp)).background(timeInk.copy(alpha = 27f / 255f)).padding(start = 4.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.PushPin, t("고정됨", "Pinned"), tint = if (hot) MaterialTheme.colorScheme.primary else extra.muted, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(2.dp))
                            Text(time, style = TgText.dialogTime, color = timeInk, fontWeight = if (hot) FontWeight.Medium else null)
                        }
                    } else Text(time, style = TgText.dialogTime, color = timeInk, fontWeight = if (hot) FontWeight.Medium else null)
                }
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val now = rememberNow(state.typingIn[c.id] != null)
                    val typers = state.typersIn(c.id, now)
                    val preview = when {
                        typers.isNotEmpty() -> null
                        c.draft?.isNotBlank() == true -> null
                        last == null -> t("대화를 시작해 보세요", "Say hello")
                        else -> {
                            val who = if (last.sender == me) t("나: ", "You: ") else if (c.others > 1) (state.names[last.sender]?.let { "$it: " } ?: "") else ""
                            who + Format.preview(last)
                        }
                    }
                    if (typers.isNotEmpty()) {
                        TypingLine(if (c.others > 1) typers else emptyList(), Modifier.weight(1f))
                    } else if (preview == null) {
                        Text(t("임시 저장: ", "Draft: "), color = extra.danger, style = TgText.dialogMessage)
                        Text(c.draft ?: "", color = extra.muted, style = TgText.dialogMessage, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    } else {
                        Text(preview, color = extra.muted, style = TgText.dialogMessage, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    }
                    if (c.markedUnread && c.unread == 0) Box(Modifier.size(12.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                    Spacer(Modifier.width(4.dp))
                    CountBadge(c.unread, c.muted)
                }
            }
        }
        // No divider lines between rows in the reference's current design (CHATLIST_SPEC §4-7).
        // The pick mark on the photo.
        if (selected) Box(
            Modifier.align(Alignment.CenterStart).padding(start = 11.dp + Dims.dialogAvatar - 20.dp, top = 30.dp).size(22.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.background).padding(2.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp)) }
    }
}

@Composable
private fun SearchResults(model: AppModel, nav: TreeNav, state: UiState, results: List<uniffi.tree_ffi.Message>) {
    if (results.isEmpty()) {
        EmptyState(Icons.Rounded.Search, t("찾는 메시지가 없어요", "No messages found"), t("검색은 이 기기 안에서만 해요. 서버는 검색어를 몰라요.", "Search runs on this device only. The server never sees it."))
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 110.dp)) {
        items(results, key = { it.group + it.id }) { m ->
            val chat = state.chats.firstOrNull { it.id == m.group }
            Row(Modifier.fillMaxWidth().clickable { nav.push(Route.Chat(m.group)) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(chat?.title ?: "?", m.group, 46.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row {
                        Text(chat?.title ?: "", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1)
                        Text(Format.listTime(m.receivedAt), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    }
                    Text(Format.preview(m), color = extra.muted, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun JoinDialog(model: AppModel, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(t("초대 링크로 참여", "Join with a link")) },
        text = { OutlinedTextField(link, { link = it }, placeholder = { Text("tree://join/…") }, singleLine = true, shape = RoundedCornerShape(14.dp)) },
        confirmButton = { TextButton(onClick = { scope.launch { if (model.joinLink(link)) onClose() } }, enabled = link.isNotBlank()) { Text(t("참여", "Join"), fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = onClose) { Text(t("취소", "Cancel")) } },
    )
}

/** Whether a search names the app's own helper. */
internal fun botFatherMatches(q: String): Boolean {
    val n = q.trim().removePrefix("@").lowercase()
    return n.length >= 2 && ("botfather".startsWith(n) || "봇파더".startsWith(n))
}

/** The helper as a chat-list row: last line and its time. */
@Composable
internal fun BotFatherRow(model: AppModel, onClick: () -> Unit) {
    val lines by model.botFather.lines.collectAsState()
    val last = lines.lastOrNull()
    // Same measures as ChatRow (reference dialog row).
    Box {
        Row(Modifier.fillMaxWidth().clickable(onClick = onClick).height(Dims.dialogRow).padding(start = 11.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            BotFatherAvatar(Dims.dialogAvatar)
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { BotFatherName(TgText.dialogName) }
                    if (last != null) Text(Format.listTime(last.at), style = TgText.dialogTime, color = extra.muted)
                }
                Spacer(Modifier.height(2.dp))
                Text(last?.text?.lineSequence()?.firstOrNull() ?: ("@" + app.tree.shared.BotFather.USERNAME + " · " + t("봇", "bot")),
                    style = TgText.dialogMessage, color = extra.muted, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
    }
}
