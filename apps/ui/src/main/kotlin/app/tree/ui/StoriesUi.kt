@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.tree.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tree.shared.AppModel
import app.tree.shared.StoriesModel
import app.tree.shared.UiState
import app.tree.shared.media.EditOp
import app.tree.shared.media.MediaEdit
import app.tree.shared.media.Pt
import app.tree.shared.media.Raster
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.tree_ffi.StoryInfo
import uniffi.tree_ffi.StoryPeerInfo
import uniffi.tree_ffi.StoryPrivacyInfo

// Stories (reference ui/Stories/*; PROTOCOL.md 8.17, engine stories.rs).
// Values below carry the reference file:line they come from.

/** Ring colours (ThemeColors.java:873-876 day; night.attheme:532-535). */
internal object StoryRing {
    fun unread(dark: Boolean) = if (dark) listOf(Color(0xFF4AED55), Color(0xFF4DC3FF)) else listOf(Color(0xFF2C9EFC), Color(0xFF2FC183))
    fun closeFriends(dark: Boolean) = if (dark) listOf(Color(0xFFC9EB38), Color(0xFF09C167)) else listOf(Color(0xFF81CE2D), Color(0xFF18BD36))

    /** Seen stories: the bar colour 20 % to black by day, to white at night (StoriesUtilities.checkStoryCellGrayPaint 614-636). */
    fun seen(bg: Color): Color {
        val dark = bg.luminance() < 0.5f
        return if (!dark) lerp(bg, Color.Black, 0.2f) else lerp(bg, Color.White, if (bg.luminance() < 0.25f) 0.2f else 0.44f)
    }
}

enum class RingState { NONE, UNREAD, CLOSE, SEEN }

/**
 * An avatar with the story ring (StoriesUtilities.drawAvatarWithStory): the
 * unread ring is a 2 dp diagonal gradient 4 dp outside the picture (line
 * 251, 771), the seen ring 1.3 dp grey (line 620).
 */
@Composable
fun StoryAvatar(name: String, seed: String, image: androidx.compose.ui.graphics.ImageBitmap?, size: Dp, ring: RingState, plus: Boolean = false, onClick: (() -> Unit)? = null) {
    val bg = MaterialTheme.colorScheme.background
    val dark = bg.luminance() < 0.4f
    val listBg = if (dark) bg else Color.White
    Box(Modifier.size(size + 8.dp).let { if (onClick != null) it.clip(CircleShape).clickable(onClick = onClick) else it }, contentAlignment = Alignment.Center) {
        Avatar(name, seed, size, image = image)
        Canvas(Modifier.matchParentSize()) {
            val r = size.toPx() / 2 + 4.dp.toPx() - 1.dp.toPx()
            when (ring) {
                RingState.UNREAD, RingState.CLOSE -> {
                    val c = if (ring == RingState.CLOSE) StoryRing.closeFriends(dark) else StoryRing.unread(dark)
                    drawCircle(Brush.linearGradient(c, Offset(0f, this.size.height), Offset(this.size.width, 0f)), r, style = Stroke(2.dp.toPx()))
                }
                RingState.SEEN -> drawCircle(StoryRing.seen(listBg), r, style = Stroke(1.3.dp.toPx()))
                RingState.NONE -> {}
            }
            // "Add story" plus (DialogStoriesCell.drawPlus 1913-1922): 11 dp bar-coloured disc, 9 dp blue, at +16 dp.
            if (plus) {
                val c = Offset(this.size.width / 2 + 16.dp.toPx() * size.value / 48f, this.size.height / 2 + 16.dp.toPx() * size.value / 48f)
                drawCircle(listBg, 11.dp.toPx(), c)
                drawCircle(Color(0xFF229AF0), 9.dp.toPx(), c)
                val l = 4.5.dp.toPx(); val w = 1.6.dp.toPx()
                drawLine(Color.White, Offset(c.x - l, c.y), Offset(c.x + l, c.y), w)
                drawLine(Color.White, Offset(c.x, c.y - l), Offset(c.x, c.y + l), w)
            }
        }
    }
}

private fun ringOf(p: StoryPeerInfo): RingState = when {
    p.count == 0u -> RingState.NONE
    p.unread > 0u && p.closeFriends -> RingState.CLOSE
    p.unread > 0u -> RingState.UNREAD
    else -> RingState.SEEN
}

/**
 * The stories row above the chat list (DialogStoriesCell): 85 dp
 * (HEIGHT_IN_DP 81 + FAKE_TOP_PADDING 4, line 1018), cells 70 dp wide
 * (ITEM_WIDTH, 112), avatars 48 dp, names 11 sp ("My Story" 10 sp,
 * 1620-1625) 7 dp under the picture (1830). `archive`: the hidden ones
 * (ArchivePeerStories), in the archive folder.
 */
@Composable
fun StoriesRow(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, archive: Boolean = false) {
    val st by model.stories.state.collectAsState()
    LaunchedEffect(Unit) { model.stories.load() }
    val peers = remember(st) { model.stories.rowPeers(archive) }
    if (peers.isEmpty()) return
    val photos by model.rich.state.collectAsState()
    val myPhoto = rememberPhoto(platform, "me", photos.myPhoto?.bytes, 144)
    LazyRow(Modifier.fillMaxWidth().height(85.dp), contentPadding = PaddingValues(horizontal = 3.dp)) {
        items(peers, key = { it.owner }) { p ->
            val img = if (p.mine) myPhoto else rememberPhoto(platform, p.chat, photos.chatPhotos[p.chat]?.bytes, 144)
            var menu by remember { mutableStateOf(false) }
            Box(Modifier.width(70.dp).fillMaxHeight()) {
                Column(
                    Modifier.fillMaxSize().pointerInput(p.owner, p.count) {
                        detectTapGestures(
                            onTap = {
                                if (p.mine && p.count == 0u) nav.push(Route.Story("new")) else nav.push(Route.Story("view:${p.owner}" + if (archive) ":archive" else ""))
                            },
                            onLongPress = { menu = true },
                        )
                    },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(5.dp))
                    StoryAvatar(p.name, if (p.mine) state.account else seedOf(state, p.chat), img, 48.dp, ringOf(p), plus = p.mine && p.count == 0u)
                    Spacer(Modifier.height(1.dp))
                    Text(
                        if (p.mine) t("내 스토리", "My Story") else p.name.substringBefore(' '),
                        fontSize = if (p.mine) 10.sp else 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (p.unread > 0u || p.mine) MaterialTheme.colorScheme.onSurface else extra.muted,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                PeerStoriesMenu(model, nav, p, menu) { menu = false }
            }
        }
    }
}

/**
 * Long press on a circle (DialogStoriesCell / DialogsActivity story menu):
 * own: "Add Story", "Saved Stories", "Archived Stories"; others:
 * "Send Message", "View Profile", "Mute" / "Unmute", "Hide Stories" /
 * "Unhide Stories".
 */
@Composable
private fun PeerStoriesMenu(model: AppModel, nav: TreeNav, p: StoryPeerInfo, open: Boolean, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    DropdownMenu(open, onDismiss) {
        if (p.mine) {
            DropdownMenuItem({ Text(t("스토리 추가", "Add Story")) }, leadingIcon = { Icon(Icons.Rounded.AddCircleOutline, null) }, onClick = { onDismiss(); nav.push(Route.Story("new")) })
            DropdownMenuItem({ Text(t("저장된 스토리", "Saved Stories")) }, leadingIcon = { Icon(Icons.Rounded.GridView, null) }, onClick = { onDismiss(); nav.push(Route.Story("posts:${p.owner}")) })
            DropdownMenuItem({ Text(t("보관된 스토리", "Archived Stories")) }, leadingIcon = { Icon(Icons.Rounded.Archive, null) }, onClick = { onDismiss(); nav.push(Route.Story("archive")) })
        } else {
            if (p.chat.isNotEmpty()) DropdownMenuItem({ Text(t("메시지 보내기", "Send Message")) }, leadingIcon = { Icon(Icons.Rounded.ChatBubbleOutline, null) }, onClick = { onDismiss(); nav.push(Route.Chat(p.chat)) })
            if (p.chat.isNotEmpty()) DropdownMenuItem({ Text(t("프로필 보기", "View Profile")) }, leadingIcon = { Icon(Icons.Rounded.AccountCircle, null) }, onClick = { onDismiss(); nav.push(Route.ChatInfo(p.chat)) })
            DropdownMenuItem({ Text(if (p.muted) t("알림 켜기", "Unmute") else t("알림 끄기", "Mute")) }, leadingIcon = { Icon(if (p.muted) Icons.Rounded.Notifications else Icons.Rounded.NotificationsOff, null) }, onClick = {
                onDismiss(); scope.launch { model.stories.setMuted(p.owner, !p.muted) }
            })
            DropdownMenuItem({ Text(if (p.hidden) t("스토리 보이기", "Unhide Stories") else t("스토리 숨기기", "Hide Stories")) }, leadingIcon = { Icon(if (p.hidden) Icons.Rounded.Unarchive else Icons.Rounded.Archive, null) }, onClick = {
                onDismiss()
                scope.launch {
                    model.stories.setHidden(p.owner, !p.hidden)
                    // StoriesMovedToContacts / StoriesMovedToDialogs
                    model.notice(if (p.hidden) t("${p.name}님의 스토리를 대화로 옮겼어요.", "Stories of ${p.name} were moved to Chats.") else t("${p.name}님의 스토리를 보관함으로 옮겼어요.", "Stories of ${p.name} were moved to Archive."))
                }
            })
        }
    }
}

/** Pages under Route.Story; the viewer and the camera take the whole window. */
fun storyFullScreen(page: String): Boolean = page.startsWith("view:") || page.startsWith("new") || page.startsWith("item:")

@Composable
fun StoryRoute(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, page: String) {
    when {
        page.startsWith("view:") -> {
            val parts = page.removePrefix("view:").split(":archive")
            StoryViewerScreen(model, platform, nav, state, parts[0], archive = page.endsWith(":archive"))
        }
        page.startsWith("item:") -> {
            val (owner, id) = page.removePrefix("item:").let { it.substringBeforeLast('/') to it.substringAfterLast('/') }
            StoryViewerScreen(model, platform, nav, state, owner, single = id)
        }
        page == "new" -> StoryEditorScreen(model, platform, nav, state, channel = null)
        page.startsWith("new:") -> StoryEditorScreen(model, platform, nav, state, channel = page.removePrefix("new:"))
        page == "archive" -> StoryGridScreen(model, platform, nav, state, owner = state.account, archive = true)
        page.startsWith("posts:") -> StoryGridScreen(model, platform, nav, state, owner = page.removePrefix("posts:"), archive = false)
        page == "close" -> StoryPeoplePicker(model, nav, state, "close")
        page == "hidefrom" -> StoryPeoplePicker(model, nav, state, "hidefrom")
        else -> LaunchedEffect(page) { nav.pop() }
    }
}

/** The avatar colour seed the chat list uses for this chat (its person, else the chat). */
private fun seedOf(state: UiState, chat: String): String = state.chats.firstOrNull { it.id == chat }?.let { it.peer ?: it.id } ?: chat

// --- the viewer (StoryViewer / PeerStoriesView) ---

private val REACTIONS = listOf("👍", "❤", "🔥", "🥰", "👏", "😁", "🎉", "🤩")

private fun ago(at: Long): String {
    val d = System.currentTimeMillis() / 1000 - at
    return when {
        d < 60 -> t("방금", "just now")
        d < 3600 -> t("${d / 60}분 전", "${d / 60}m ago")
        d < 86400 -> t("${d / 3600}시간 전", "${d / 3600}h ago")
        else -> java.time.format.DateTimeFormatter.ofPattern("MMM d").format(java.time.Instant.ofEpochSecond(at).atZone(java.time.ZoneId.systemDefault()))
    }
}

/**
 * Full-screen viewer: progress lines (StoryLinesDrawable: 5 dp sides, 2 dp
 * gap, 2 dp high, round 1 dp, others white 0x55, 78-161), header 17 dp
 * down (avatar 32 at 12, name at 54; PeerStoriesView 1308, 6657-6685),
 * menu 40 dp at the right (1332), tap left third back / right forward,
 * hold to pause, swipe sideways to the next person, swipe down to close,
 * a photo shows 10 s (IMAGE_LIVE_TIME, 227). Bottom: "Reply privately..."
 * and the heart (StoriesLikeButton, 40 dp, 1275) for others; for own
 * stories the views bar (selfView 48 dp, 4563) and the views sheet.
 */
@Composable
fun StoryViewerScreen(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, startOwner: String, archive: Boolean = false, single: String? = null) {
    val scope = rememberCoroutineScope()
    val st by model.stories.state.collectAsState()
    // The people in row order, from the one tapped.
    val owners = remember(startOwner) {
        if (single != null) listOf(startOwner)
        else model.stories.rowPeers(archive).filter { it.count > 0u }.map { it.owner }.let { l -> if (startOwner in l) l.drop(l.indexOf(startOwner)) else listOf(startOwner) }
    }
    var oi by remember { mutableStateOf(0) }
    val owner = owners.getOrElse(oi) { startOwner }
    var items by remember(owner) { mutableStateOf<List<StoryInfo>?>(null) }
    LaunchedEffect(owner, st.version) {
        val l = if (single != null) (model.stories.kept(owner) + model.stories.archive() + model.stories.stories(owner)).filter { it.id == single }.distinctBy { it.id }
        else model.stories.stories(owner)
        items = l
    }
    val list = items
    var idx by remember(owner) { mutableStateOf(-1) }
    LaunchedEffect(list) { if (list != null && idx < 0) idx = list.indexOfFirst { !it.viewed }.takeIf { it >= 0 } ?: 0 }
    var paused by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var sheet by remember { mutableStateOf<String?>(null) }
    var reply by remember { mutableStateOf("") }
    var replying by remember { mutableStateOf(false) }
    fun close() { nav.pop() }
    fun nextPerson() { if (oi + 1 < owners.size) { oi++; progress = 0f } else close() }
    fun next() { val l = list ?: return; if (idx + 1 < l.size) { idx++; progress = 0f } else nextPerson() }
    fun prev() { if (idx > 0) { idx--; progress = 0f } else if (oi > 0) { oi--; progress = 0f } else progress = 0f }
    if (list != null && list.isEmpty()) { LaunchedEffect(owner) { if (oi + 1 < owners.size) oi++ else close() }; Box(Modifier.fillMaxSize().background(Color.Black)); return }
    val cur = list?.getOrNull(idx)
    val peer = st.peers.firstOrNull { it.owner == owner }
    val bytes by produceState<ByteArray?>(null, cur?.id) { value = cur?.let { model.stories.media(it.owner, it.id) } }
    val image = remember(bytes) { bytes?.takeIf { cur?.mime?.startsWith("image/") == true }?.let { platform.decodeImage(it, 2048) } }
    // Seen as soon as it shows; the poster is told (not in stealth mode).
    LaunchedEffect(cur?.id) { if (cur != null && !cur.mine && !cur.viewed) model.stories.view(cur.owner, cur.id) }
    val showMs = cur?.durationMs?.toLong()?.takeIf { cur.mime.startsWith("video/") } ?: StoriesModel.IMAGE_MS
    val hold = paused || sheet != null || replying || reply.isNotEmpty()
    LaunchedEffect(cur?.id, hold, bytes != null) {
        if (cur == null || hold || bytes == null) return@LaunchedEffect
        while (progress < 1f) { delay(50); progress = (progress + 50f / showMs).coerceAtMost(1f) }
        next()
    }
    var view by remember { mutableStateOf(IntSize(1, 1)) }
    var dragX by remember { mutableStateOf(0f) }
    var dragY by remember { mutableStateOf(0f) }
    Box(Modifier.fillMaxSize().background(Color.Black).onSizeChanged { view = it }) {
        Box(
            Modifier.fillMaxSize().statusBarsPadding().padding(bottom = 64.dp).clip(RoundedCornerShape(12.dp))
                .pointerInput(cur?.id) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val t0 = System.currentTimeMillis()
                        paused = true
                        var up = down
                        do {
                            val ev = awaitPointerEvent()
                            up = ev.changes.first()
                        } while (up.pressed)
                        paused = false
                        val moved = up.position - down.position
                        val long = System.currentTimeMillis() - t0 > 300
                        when {
                            moved.y > 160 && kotlin.math.abs(moved.y) > kotlin.math.abs(moved.x) -> close()
                            moved.x < -120 -> nextPerson()
                            moved.x > 120 -> if (oi > 0) { oi--; progress = 0f }
                            !long && kotlin.math.abs(moved.x) < 20 -> if (down.position.x < view.width / 3f) prev() else next()
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            when {
                // Filled like the reference's story container (9:16, cropped to fit).
                image != null -> Image(image, cur?.caption, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                cur?.mime?.startsWith("video/") == true -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.Movie, null, tint = Color.White, modifier = Modifier.size(56.dp))
                    Text(t("동영상", "Video"), color = Color.White.copy(alpha = 0.7f))
                }
                cur != null -> CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(36.dp))
            }
            // Top shade under the lines and header.
            Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(96.dp).background(Brush.verticalGradient(listOf(Color(0x66000000), Color.Transparent))))
            if (cur?.caption?.isNotBlank() == true) {
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000)))).padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 16.dp)) {
                    Text(cur.caption, color = Color.White, fontSize = 15.sp, maxLines = 6, overflow = TextOverflow.Ellipsis)
                }
            }
            // Progress lines.
            val n = list?.size ?: 0
            if (n > 0) Canvas(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(top = 8.dp).height(2.dp)) {
                val gap = (if (n >= 50) 1.dp else 2.dp).toPx()
                val side = 5.dp.toPx()
                val w = (size.width - side * 2 - gap * (n - 1)) / n
                val rr = androidx.compose.ui.geometry.CornerRadius(minOf(w / 2, 1.dp.toPx()))
                for (i in 0 until n) {
                    val x = side + i * (w + gap)
                    drawRoundRect(Color.White.copy(alpha = 0x55 / 255f), Offset(x, 0f), Size(w, size.height), rr)
                    val f = when { i < idx -> 1f; i == idx -> progress; else -> 0f }
                    if (f > 0f) drawRoundRect(Color.White, Offset(x, 0f), Size(w * f, size.height), rr)
                }
            }
            // Header.
            Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(top = 17.dp, start = 12.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                val photos by model.rich.state.collectAsState()
                val mine = cur?.mine == true || peer?.mine == true
                Avatar(peer?.name ?: "", if (mine) state.account else seedOf(state, peer?.chat ?: owner), 32.dp,
                    image = if (mine) rememberPhoto(platform, "me", photos.myPhoto?.bytes, 96) else rememberPhoto(platform, peer?.chat ?: "", photos.chatPhotos[peer?.chat ?: ""]?.bytes, 96))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (mine) t("내 스토리", "My Story") else peer?.name ?: "", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (cur != null) Text(ago(cur.postedAt) + if (cur.expired && cur.keep) " · " + t("만료됨", "expired") else "", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                }
                // Own stories: who can see it (StoryPrivacyButton, 2306).
                if (cur?.mine == true && cur.privacy != null) Box(Modifier.size(width = 60.dp, height = 40.dp).clickable { sheet = "privacy" }, contentAlignment = Alignment.Center) {
                    Icon(privacyIcon(cur.privacy!!.kind), privacyLabel(cur.privacy!!.kind), tint = Color.White, modifier = Modifier.size(22.dp))
                }
                var menu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menu = true; paused = true }, modifier = Modifier.size(40.dp)) { Icon(Icons.Rounded.MoreVert, t("더 보기", "More"), tint = Color.White) }
                    if (cur != null) StoryMenu(model, platform, nav, cur, peer, st.stealth, menu, { menu = false; paused = false }) { sheet = it }
                }
                IconButton(onClick = { close() }, modifier = Modifier.size(40.dp)) { Icon(Icons.Rounded.Close, t("닫기", "Close"), tint = Color.White) }
            }
        }
        // Bottom.
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().height(64.dp)) {
            if (cur?.mine == true) {
                // SelfStoryViewsView: viewers' count, tap for the list.
                Row(Modifier.fillMaxSize().clickable { sheet = "views" }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Visibility, null, tint = Color.White, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (cur.views == 0u) t("아직 본 사람이 없어요", "No views yet") else t("${cur.views}명이 봤어요", "${cur.views} views"), color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    if (cur.reactions > 0u) { Icon(Icons.Rounded.Favorite, null, tint = Color(0xFFFF3B47), modifier = Modifier.size(18.dp)); Text(" ${cur.reactions}", color = Color.White, fontSize = 14.sp); Spacer(Modifier.width(12.dp)) }
                    IconButton(onClick = { sheet = "delete" }) { Icon(Icons.Rounded.DeleteOutline, t("삭제", "Delete"), tint = Color.White) }
                }
            } else if (cur != null) {
                val channel = cur.owner.startsWith("c:")
                var reactions by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxSize().padding(horizontal = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (channel) {
                        // StoryReplyDisabled
                        Text(t("이 스토리에는 답장할 수 없어요", "You can't reply to this story"), color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp, modifier = Modifier.weight(1f).padding(start = 9.dp))
                    } else {
                        Box(Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(22.dp)).border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(22.dp)).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                            if (reply.isEmpty()) Text(t("개인적으로 답장...", "Reply privately..."), color = Color.White.copy(alpha = 0.6f), fontSize = 16.sp)
                            BasicTextField(reply, { reply = it.take(4096) }, textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White), cursorBrush = SolidColor(Color.White), singleLine = true,
                                modifier = Modifier.fillMaxWidth().onFocusChanged { replying = it.isFocused })
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    if (reply.isNotBlank()) IconButton(onClick = {
                        val text = reply; reply = ""
                        scope.launch { if (model.stories.reply(cur.owner, cur.id, text)) model.notice(t("메시지를 보냈어요.", "Message sent.")) }
                    }, modifier = Modifier.size(40.dp)) { Icon(Icons.AutoMirrored.Rounded.Send, t("보내기", "Send"), tint = Color(0xFF229AF0)) }
                    else Box {
                        Box(Modifier.size(40.dp).clip(CircleShape).pointerInput(cur.id, cur.reaction) {
                            detectTapGestures(
                                onTap = { scope.launch { model.stories.react(cur.owner, cur.id, cur.reaction ?: "❤", cur.reaction != null); items = model.stories.stories(owner).ifEmpty { items ?: emptyList() } } },
                                onLongPress = { reactions = true },
                            )
                        }, contentAlignment = Alignment.Center) {
                            if (cur.reaction != null && cur.reaction != "❤") Text(cur.reaction!!, fontSize = 22.sp)
                            else Icon(if (cur.reaction != null) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, t("좋아요", "Like"), tint = if (cur.reaction != null) Color(0xFFFF3B47) else Color.White, modifier = Modifier.size(26.dp))
                        }
                        DropdownMenu(reactions, { reactions = false }) {
                            Row(Modifier.padding(horizontal = 8.dp)) {
                                REACTIONS.forEach { e ->
                                    Text(e, fontSize = 26.sp, modifier = Modifier.clip(CircleShape).clickable {
                                        reactions = false
                                        scope.launch { model.stories.react(cur.owner, cur.id, e, false); model.notice(t("반응을 보냈어요.", "Reaction sent.")); items = model.stories.stories(owner).ifEmpty { items ?: emptyList() } }
                                    }.padding(6.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    when (sheet) {
        "views" -> if (cur != null) StoryViewsSheet(model, platform, cur) { sheet = null }
        "privacy" -> if (cur != null) StoryPrivacySheet(model, nav, state, editing = cur) { sheet = null }
        "stealth" -> StealthSheet(model, st) { sheet = null }
        "caption" -> if (cur != null) {
            var text by remember { mutableStateOf(cur.caption) }
            AlertDialog(
                onDismissRequest = { sheet = null },
                title = { Text(t("스토리 수정", "Edit Story")) },
                text = { OutlinedTextField(text, { text = it }, placeholder = { Text(t("설명 추가...", "Add a caption...")) }, shape = RoundedCornerShape(14.dp)) },
                confirmButton = { TextButton(onClick = { sheet = null; scope.launch { model.stories.edit(cur.id, caption = text); items = null } }) { Text(t("저장", "Save"), fontWeight = FontWeight.Medium) } },
                dismissButton = { TextButton(onClick = { sheet = null }) { Text(t("취소", "Cancel")) } },
            )
        }
        "delete" -> if (cur != null) AlertDialog(
            onDismissRequest = { sheet = null },
            title = { Text(t("스토리 삭제", "Delete Story")) },
            text = { Text(t("이 스토리를 삭제할까요?", "Are you sure you want to delete this story?")) },
            confirmButton = { TextButton(onClick = { sheet = null; scope.launch { model.stories.delete(cur.id); items = null; idx = -1 } }) { Text(t("삭제", "Delete"), color = extra.danger, fontWeight = FontWeight.Medium) } },
            dismissButton = { TextButton(onClick = { sheet = null }) { Text(t("취소", "Cancel")) } },
        )
        else -> {}
    }
}

/**
 * The viewer's ⋮ menu (PeerStoriesView options): others: "Mute",
 * "Hide Stories", "Save to gallery" (premium, if allowed), "Hide My View"
 * (StealthModeButton), "Report"; own: "Edit Story", "Save to Profile" /
 * "Archive Story", "Save to gallery", "Delete".
 */
@Composable
private fun StoryMenu(model: AppModel, platform: TreePlatform, nav: TreeNav, cur: StoryInfo, peer: StoryPeerInfo?, stealth: uniffi.tree_ffi.StealthInfo?, open: Boolean, onDismiss: () -> Unit, onSheet: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    DropdownMenu(open, onDismiss) {
        if (cur.mine) {
            DropdownMenuItem({ Text(t("스토리 수정", "Edit Story")) }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { onDismiss(); onSheet("caption") })
            if (cur.privacy != null) DropdownMenuItem({ Text(t("공개 범위", "Who can see")) }, leadingIcon = { Icon(Icons.Rounded.Lock, null) }, onClick = { onDismiss(); onSheet("privacy") })
            DropdownMenuItem({ Text(if (cur.keep) t("스토리 보관", "Archive Story") else t("프로필에 저장", "Save to Profile")) }, leadingIcon = { Icon(if (cur.keep) Icons.Rounded.Archive else Icons.Rounded.GridView, null) }, onClick = {
                onDismiss()
                scope.launch {
                    model.stories.edit(cur.id, keep = !cur.keep)
                    // StoryArchived_one / StorySavedTitle_one + StorySavedSubtitle
                    model.notice(if (cur.keep) t("스토리를 프로필에서 숨겼어요.", "1 story is hidden from your profile") else t("스토리를 프로필에 저장했어요.", "1 story saved to your profile"))
                }
            })
            DropdownMenuItem({ Text(t("갤러리에 저장", "Save to gallery")) }, leadingIcon = { Icon(Icons.Rounded.Download, null) }, onClick = { onDismiss(); saveStory(model, platform, cur) })
            DropdownMenuItem({ Text(t("삭제", "Delete"), color = extra.danger) }, leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = extra.danger) }, onClick = { onDismiss(); onSheet("delete") })
        } else {
            if (peer != null) {
                DropdownMenuItem({ Text(if (peer.muted) t("알림 켜기", "Unmute") else t("알림 끄기", "Mute")) }, leadingIcon = { Icon(if (peer.muted) Icons.Rounded.Notifications else Icons.Rounded.NotificationsOff, null) }, onClick = { onDismiss(); scope.launch { model.stories.setMuted(peer.owner, !peer.muted) } })
                DropdownMenuItem({ Text(if (peer.hidden) t("스토리 보이기", "Unhide Stories") else t("스토리 숨기기", "Hide Stories")) }, leadingIcon = { Icon(Icons.Rounded.Archive, null) }, onClick = { onDismiss(); scope.launch { model.stories.setHidden(peer.owner, !peer.hidden) } })
            }
            var canSave by remember { mutableStateOf(false) }
            LaunchedEffect(cur.id) { canSave = model.stories.canSave(cur.owner, cur.id) }
            if (cur.allowScreenshots) DropdownMenuItem({ Text(t("갤러리에 저장", "Save to gallery")) }, leadingIcon = { Icon(Icons.Rounded.Download, null) }, onClick = {
                onDismiss()
                if (canSave) saveStory(model, platform, cur)
                // PremiumStoriesSaveToGallery
                else model.notice(t("프리미엄이면 다른 사람의 보호되지 않은 스토리를 저장할 수 있어요.", "Save other people's unprotected stories to your Gallery with Premium."))
            })
            DropdownMenuItem({ Text(t("내가 본 것 숨기기", "Hide My View")) }, leadingIcon = { Icon(Icons.Rounded.VisibilityOff, null) }, onClick = { onDismiss(); onSheet("stealth") })
            if (cur.chat.isNotEmpty() && !cur.owner.startsWith("c:")) DropdownMenuItem({ Text(t("신고", "Report")) }, leadingIcon = { Icon(Icons.Rounded.Flag, null) }, onClick = { onDismiss(); nav.pop(); nav.push(Route.ChatInfo(cur.chat)) })
        }
    }
}

private fun saveStory(model: AppModel, platform: TreePlatform, cur: StoryInfo) {
    kotlinx.coroutines.MainScope().launch {
        val b = model.stories.media(cur.owner, cur.id) ?: return@launch
        val dir = model.downloadDir ?: java.io.File(System.getProperty("user.home"), "Downloads")
        val f = java.io.File(dir, "story-${cur.id.take(8)}." + if (cur.mime.startsWith("video/")) "mp4" else "jpg")
        withContext(Dispatchers.IO) { dir.mkdirs(); f.writeBytes(b) }
        model.notice(t("저장했어요", "Saved"))
    }
}

/**
 * The views list of an own story (SelfStoryViewsPage): viewers newest
 * first with their reaction; "No views yet" (NobodyViews); after the list
 * expired without premium, ExpiredViewsStub and StoryViewsPremiumHint.
 */
@Composable
internal fun StoryViewsSheet(model: AppModel, platform: TreePlatform, cur: StoryInfo, inline: Boolean = false, onDismiss: () -> Unit) {
    val views by produceState<uniffi.tree_ffi.StoryViewsInfo?>(null, cur.id) { value = model.stories.views(cur.id) }
    val photos by model.rich.state.collectAsState()
    StorySheet(inline, onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            val v = views
            Text(if (v == null || v.viewers.isEmpty()) t("본 사람", "Viewers") else t("${v.viewers.size}명이 봤어요", "${v.viewers.size} views"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            when {
                v == null -> {}
                !v.available -> Text(t("스토리가 만료되고 24시간이 지나면 본 사람 목록을 볼 수 없어요. 프리미엄이면 만료된 스토리와 저장된 스토리의 목록도 볼 수 있어요.", "List of viewers isn't available after 24 hours of story expiration. To unlock viewers' lists for expired and saved stories, subscribe to Premium."), color = extra.muted, modifier = Modifier.padding(20.dp), textAlign = TextAlign.Center)
                v.viewers.isEmpty() -> Text(t("아직 이 스토리를 본 사람이 없어요.", "No one has viewed this story so far."), color = extra.muted, modifier = Modifier.fillMaxWidth().padding(28.dp), textAlign = TextAlign.Center)
                else -> v.viewers.forEach { w ->
                    Row(Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(w.name ?: "?", w.chat, 46.dp, image = rememberPhoto(platform, w.chat, photos.chatPhotos[w.chat]?.bytes, 138))
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(w.name ?: w.who.take(8), style = TgText.settingsTitle, maxLines = 1)
                            Text(ago(w.at), style = TgText.settingsValue, color = extra.muted)
                        }
                        w.reaction?.let { r -> if (r == "❤") Icon(Icons.Rounded.Favorite, null, tint = Color(0xFFFF3B47)) else Text(r, fontSize = 22.sp) }
                    }
                }
            }
        }
    }
}

/**
 * Stealth mode (StealthModeAlert): title "Stealth Mode", the hint, the
 * premium hint without premium, "Hide My View"; while active "Stealth Mode
 * On"; during the cooldown StealthModeCooldownHint.
 */
@Composable
internal fun StealthSheet(model: AppModel, st: StoriesModel.Ui, inline: Boolean = false, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val now = System.currentTimeMillis() / 1000
    val s = st.stealth
    val premium = st.limits?.premium == true
    StorySheet(inline, onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(80.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.VisibilityOff, null, tint = Color.White, modifier = Modifier.size(44.dp)) }
            Spacer(Modifier.height(14.dp))
            Text(t("스텔스 모드", "Stealth Mode"), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text(
                if (premium) t("스텔스 모드를 켜면 다른 사람의 스토리를 본 것을 그 사람이 알 수 없어요.", "Turn Stealth Mode on to hide the fact that you viewed peoples' stories from them.")
                else t("프리미엄이면 다른 사람의 스토리를 본 것을 숨길 수 있어요.", "Subscribe to Secretgram Premium to hide the fact that you viewed peoples' stories from them."),
                textAlign = TextAlign.Center, color = extra.muted,
            )
            Spacer(Modifier.height(16.dp))
            Text(t("• 최근 5분 동안 본 것 숨기기\n• 앞으로 25분 동안 볼 것 숨기기", "• Hide recent views\n  Hide my views in the last 5 minutes.\n• Hide next views\n  Hide my views in the next 25 minutes."), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(20.dp))
            val active = s != null && s.activeUntil > now
            val cooling = s != null && !active && s.cooldownUntil > now
            PillButton(
                when {
                    active -> t("스텔스 모드 켜짐", "Stealth Mode On")
                    cooling -> t("${(s!!.cooldownUntil - now + 59) / 60}분 뒤에 다시 쓸 수 있어요", "Available in ${(s!!.cooldownUntil - now + 59) / 60} min")
                    premium -> t("내가 본 것 숨기기", "Hide My View")
                    else -> t("프리미엄으로 열기", "Unlock with Premium")
                },
                onClick = {
                    if (premium && !active && !cooling) scope.launch {
                        if (model.stories.activateStealth() != null) {
                            // StealthModeOn / StealthModeOnHint
                            model.notice(t("스텔스 모드 켜짐 — 최근 5분 동안 보거나 앞으로 25분 동안 볼 스토리의 작성자는 보기 목록에서 나를 볼 수 없어요.", "Stealth Mode On. The creators of stories you viewed in the last 5 minutes or will view in the next 25 minutes won't see you in viewers' lists."))
                        }
                        onDismiss()
                    } else onDismiss()
                },
            )
        }
    }
}

/** A bottom sheet, or (screenshots) the same content laid out in place. */
@Composable
internal fun StorySheet(inline: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    if (inline) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Bottom) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow).padding(top = 22.dp), content = content)
    } else ModalBottomSheet(onDismissRequest = onDismiss, content = content)
}

// --- privacy (StoryPrivacyBottomSheet) ---

private fun privacyIcon(kind: String) = when (kind) {
    "contacts" -> Icons.Rounded.Group
    "close_friends" -> Icons.Rounded.Star
    "selected" -> Icons.Rounded.People
    else -> Icons.Rounded.Public
}

private fun privacyLabel(kind: String) = when (kind) {
    "contacts" -> t("연락처", "Contacts")
    "close_friends" -> t("친한 친구", "Close Friends")
    "selected" -> t("선택한 연락처", "Selected Contacts")
    else -> t("모두", "Everyone")
}

/**
 * "Share story" (StoryPrivacyBottomSheet, PAGE_TYPE_SHARE): the four
 * options (StoryPrivacyOption*), their detail lines, "Allow Screenshots",
 * "Keep on My Page" with StoryKeepInfo, and "Post Story"; when editing, the
 * title StoryPrivacyAlertEditTitle and "Save Settings".
 */
@Composable
fun StoryPrivacySheet(
    model: AppModel,
    nav: TreeNav,
    state: UiState,
    editing: StoryInfo? = null,
    period: Long = StoriesModel.DEFAULT_PERIOD,
    onPost: ((StoryPrivacyInfo, Boolean, Boolean) -> Unit)? = null,
    inline: Boolean = false,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val st by model.stories.state.collectAsState()
    LaunchedEffect(Unit) { model.loadContacts() }
    var kind by remember { mutableStateOf(editing?.privacy?.kind ?: "everyone") }
    var except by remember { mutableStateOf(editing?.privacy?.except ?: emptyList()) }
    var selected by remember { mutableStateOf(editing?.privacy?.selected ?: emptyList()) }
    var shots by remember { mutableStateOf(editing?.allowScreenshots ?: true) }
    var keep by remember { mutableStateOf(editing?.keep ?: false) }
    var pick by remember { mutableStateOf<String?>(null) }
    StorySheet(inline, onDismiss) {
        if (pick != null) {
            PeopleList(
                state,
                title = when (pick) { "close" -> t("친한 친구", "Close Friends"); "selected" -> t("연락처 선택", "Select Contacts"); else -> t("제외할 연락처", "Excluded Contacts") },
                initial = when (pick) { "close" -> st.closeFriends; "selected" -> selected; else -> except },
                button = when (pick) { "close" -> t("목록 저장", "Save List"); "selected" -> t("저장", "Save"); else -> t("연락처 제외", "Exclude Contacts") },
            ) { chosen ->
                when (pick) {
                    "close" -> scope.launch { model.stories.setCloseFriends(chosen) }
                    "selected" -> selected = chosen
                    else -> except = chosen
                }
                pick = null
            }
            return@StorySheet
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text(if (editing != null) t("공개 범위 수정", "Edit Privacy Settings") else t("스토리 공유", "Share story"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp))
            Text(t("내 스토리를 볼 수 있는 사람을 고르세요", "Choose who can view your story"), color = extra.muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            Spacer(Modifier.height(8.dp))
            fun people(n: Int) = t("${n}명", if (n == 1) "1 person" else "$n people")
            val opts = listOf(
                Triple("everyone", t("모두", "Everyone"), if (except.isEmpty()) t("사람 제외", "exclude people") else t("${except.size}명 제외", if (except.size == 1) "except 1 person" else "except ${except.size} people")),
                Triple("contacts", t("연락처", "Contacts"), if (except.isEmpty()) t("사람 제외", "exclude people") else t("${except.size}명 제외", if (except.size == 1) "except 1 person" else "except ${except.size} people")),
                Triple("close_friends", t("친한 친구", "Close Friends"), if (st.closeFriends.isEmpty()) t("목록 수정", "edit list") else people(st.closeFriends.size)),
                Triple("selected", t("선택한 연락처", "Selected Contacts"), if (selected.isEmpty()) t("목록 수정", "edit list") else people(selected.size)),
            )
            opts.forEach { (k, title, detail) ->
                Row(Modifier.fillMaxWidth().height(56.dp).clickable { kind = k }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(when (k) { "contacts" -> Color(0xFFC468F2); "close_friends" -> Color(0xFF6BD063); "selected" -> Color(0xFFFFA742); else -> Color(0xFF36A8F2) }), contentAlignment = Alignment.Center) {
                        Icon(privacyIcon(k), null, tint = Color.White, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, style = TgText.settingsTitle)
                        Text(detail, style = TgText.settingsValue, color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable {
                            kind = k
                            pick = when (k) { "close_friends" -> "close"; "selected" -> "selected"; else -> "except" }
                        })
                    }
                    RadioButton(kind == k, { kind = k })
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 6.dp), color = extra.divider)
            SwitchRow(t("캡처 허용", "Allow Screenshots"), null, shots) { shots = it }
            SwitchRow(t("내 페이지에 남기기", "Keep on My Page"), null, keep) { keep = it }
            Text(
                if (keep) t("이 스토리를 볼 수 있는 사람은 만료된 뒤에도 내 페이지에서 볼 수 있어요.", "Users allowed to view your story will see it on your page after it expires.")
                else t("이 스토리를 ${period / 3600}시간 뒤 만료된 뒤에도 내 페이지에 남겨요. 공개 범위 설정이 적용돼요.", "Keep this story on your page even after it expires in ${period / 3600} hours. Privacy settings will apply."),
                color = extra.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
            // "Hide my stories from" (StoryPrivacyAlertBlocklistTitle / StoryBlockList).
            Text(
                if (st.hideFrom.isEmpty()) t("내 스토리를 보지 못하게 할 사람 고르기", "Select people who won't see your stories.")
                else t("${st.hideFrom.size}명은 내 스토리를 볼 수 없어요.", if (st.hideFrom.size == 1) "1 person won't see your stories." else "${st.hideFrom.size} people won't see your stories."),
                color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp).clickable { onDismiss(); nav.push(Route.Story("hidefrom")) },
            )
            Spacer(Modifier.height(10.dp))
            Box(Modifier.padding(horizontal = 16.dp)) {
                PillButton(if (editing != null) t("설정 저장", "Save Settings") else t("스토리 올리기", "Post Story"), onClick = {
                    val p = StoryPrivacyInfo(kind, if (kind == "everyone" || kind == "contacts") except else emptyList(), if (kind == "selected") selected else emptyList())
                    if (editing != null) scope.launch { model.stories.edit(editing.id, privacy = p, keep = keep, allowScreenshots = shots); onDismiss() }
                    else onPost?.invoke(p, shots, keep)
                })
            }
        }
    }
}

/** A list of contacts with checkboxes (the privacy sheet's people pages). */
@Composable
private fun PeopleList(state: UiState, title: String, initial: List<String>, button: String, onDone: (List<String>) -> Unit) {
    var chosen by remember { mutableStateOf(initial.toSet()) }
    var q by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp))
        SearchField(q, { q = it }, t("검색", "Search"))
        val people = state.contacts.filter { !it.blocked && (q.isBlank() || it.name.contains(q, true)) }
        if (people.isEmpty()) Text(t("연락처가 없어요", "No contacts yet"), color = extra.muted, modifier = Modifier.padding(20.dp))
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            people.forEach { c ->
                Row(Modifier.fillMaxWidth().height(58.dp).clickable { chosen = if (c.account in chosen) chosen - c.account else chosen + c.account }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(c.name, c.account, 46.dp)
                    Spacer(Modifier.width(14.dp))
                    Text(c.name, style = TgText.settingsTitle, modifier = Modifier.weight(1f))
                    Checkbox(c.account in chosen, { chosen = if (it) chosen + c.account else chosen - c.account })
                }
            }
        }
        Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { PillButton(button, { onDone(chosen.toList()) }) }
    }
}

/** "Close Friends" / "Hide my stories from" as their own pages. */
@Composable
private fun StoryPeoplePicker(model: AppModel, nav: TreeNav, state: UiState, which: String) {
    val scope = rememberCoroutineScope()
    val st by model.stories.state.collectAsState()
    LaunchedEffect(Unit) { model.loadContacts(); model.stories.load() }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackHeader(if (which == "close") t("친한 친구", "Close Friends") else t("내 스토리 숨길 사람", "Hide my stories from"), { nav.pop() })
        PeopleList(state, if (which == "close") t("친한 친구 고르기", "Choose close friends") else t("사람 고르기", "Select people"),
            if (which == "close") st.closeFriends else st.hideFrom, if (which == "close") t("목록 저장", "Save List") else t("저장", "Save")) { chosen ->
            scope.launch { if (which == "close") model.stories.setCloseFriends(chosen) else model.stories.setHideFrom(chosen); nav.pop() }
        }
    }
}

// --- the camera and editor (StoryRecorder) ---

/** The paint palette (PersistColorPalette.java:17-25). */
private val STORY_INKS = listOf(0xFFFFFFFF, 0xFF000000, 0xFFFF453A, 0xFFFF8A00, 0xFFFFD60A, 0xFF34C759, 0xFF63E6E2, 0xFF0A84FF, 0xFFBF5AF2).map { it.toInt() }

private enum class StoryTool { NONE, DRAW, TEXT }

/**
 * New story (StoryRecorder, "New Story"): gallery and camera, then the
 * editor on a 9:16 canvas with draw and text (the reference's paint and
 * text tools; its stickers and widgets are art we do not copy), a caption
 * ("Add a caption..."), the lifetime (StoryPeriodHint: 6/12/24/48 h, other
 * than 24 h with premium), and the privacy sheet before "Post Story".
 */
@Composable
fun StoryEditorScreen(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, channel: String?, start: Raster? = null) {
    val scope = rememberCoroutineScope()
    val st by model.stories.state.collectAsState()
    LaunchedEffect(Unit) { model.stories.load() }
    // A mini app's shareToStory (MiniAppLaunch.kt StoryShare): its picture and text.
    val shared = remember { if (start == null && channel == null) StoryShare.take() else null }
    var original by remember { mutableStateOf(start ?: shared?.first) }
    val ops = remember { mutableStateListOf<EditOp>() }
    var tool by remember { mutableStateOf(StoryTool.NONE) }
    var ink by remember { mutableStateOf(STORY_INKS[0]) }
    var caption by remember { mutableStateOf(shared?.second ?: "") }
    var period by remember { mutableStateOf(StoriesModel.DEFAULT_PERIOD) }
    var periodMenu by remember { mutableStateOf(false) }
    var share by remember { mutableStateOf(false) }
    var posting by remember { mutableStateOf(false) }
    var textAt by remember { mutableStateOf<Pt?>(null) }
    var drag by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var view by remember { mutableStateOf(IntSize(1, 1)) }
    val maxCaption = (st.limits?.maxCaption ?: 200u).toInt()
    val premium = st.limits?.premium == true
    Box(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding()) {
        val src = original
        if (src == null) {
            // Nothing picked yet: the gallery and the camera.
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { nav.pop() }) { Icon(Icons.Rounded.Close, t("닫기", "Close"), tint = Color.White) }
                    Text(t("새 스토리", "New Story"), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                }
                Spacer(Modifier.weight(1f))
                Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(64.dp))
                Spacer(Modifier.height(12.dp))
                Text(t("사진을 고르거나 찍어 스토리를 올려 보세요", "Pick or take a photo for your story"), color = Color.White.copy(alpha = 0.7f), textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 32.dp))
                Spacer(Modifier.weight(1f))
                Row(Modifier.padding(bottom = 36.dp), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                    RecorderButton(Icons.Rounded.PhotoLibrary, t("갤러리", "Gallery")) { platform.pickPhotoToEdit { r, _ -> original = r } }
                    if (platform.hasCamera) Box(Modifier.size(82.dp).clip(CircleShape).border(4.dp, Color.White, CircleShape).padding(8.dp).clip(CircleShape).background(Color.White).clickable { platform.takePhoto { r -> if (r != null) original = r } })
                }
            }
            return@Box
        }
        val edited = remember(src, ops.toList()) { MediaEdit.apply(src, ops, platform.textPainter) }
        val bitmap = remember(edited) { platform.rasterBitmap(edited) }
        val scale = minOf(view.width.toFloat() / edited.width, view.height.toFloat() / edited.height)
        val ox = (view.width - edited.width * scale) / 2
        val oy = (view.height - edited.height * scale) / 2
        fun toPicture(p: Offset) = Pt((p.x - ox) / scale, (p.y - oy) / scale)
        Column(Modifier.fillMaxSize()) {
            // The 9:16 story canvas.
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.aspectRatio(9f / 16f).clip(RoundedCornerShape(12.dp)).background(Color(0xFF1C1C1E))
                        .onSizeChanged { view = it }
                        .pointerInput(tool, ink, edited) {
                            when (tool) {
                                StoryTool.TEXT -> detectTapGestures { p -> textAt = toPicture(p) }
                                StoryTool.DRAW -> detectDragGestures(
                                    onDragStart = { p -> drag = listOf(p) },
                                    onDrag = { c, _ -> drag = drag + c.position },
                                    onDragEnd = { val pts = drag.map(::toPicture); drag = emptyList(); if (pts.size >= 2) ops += EditOp.Stroke(pts, ink, maxOf(4f, edited.width / 90f)) },
                                )
                                StoryTool.NONE -> {}
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    bitmap?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                    Canvas(Modifier.fillMaxSize()) {
                        if (drag.size >= 2) for (i in 1 until drag.size) drawLine(Color(ink), drag[i - 1], drag[i], strokeWidth = maxOf(4f, edited.width / 90f) * scale)
                    }
                    // Top: close and the tools (StoryRecorder PREVIEW: ... draw, text).
                    Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { if (ops.isEmpty()) original = null else ops.clear() }) { Icon(Icons.Rounded.Close, t("닫기", "Close"), tint = Color.White) }
                        Spacer(Modifier.weight(1f))
                        if (ops.isNotEmpty()) IconButton(onClick = { ops.removeAt(ops.lastIndex) }) { Icon(Icons.AutoMirrored.Rounded.Undo, t("되돌리기", "Undo"), tint = Color.White) }
                        IconButton(onClick = { tool = if (tool == StoryTool.DRAW) StoryTool.NONE else StoryTool.DRAW }) { Icon(Icons.Rounded.Brush, t("그리기", "Draw"), tint = if (tool == StoryTool.DRAW) Color(0xFF0A84FF) else Color.White) }
                        IconButton(onClick = { tool = if (tool == StoryTool.TEXT) StoryTool.NONE else StoryTool.TEXT }) { Icon(Icons.Rounded.TextFields, t("글자", "Text"), tint = if (tool == StoryTool.TEXT) Color(0xFF0A84FF) else Color.White) }
                        IconButton(onClick = { ops += EditOp.Rotate(1) }) { Icon(Icons.Rounded.RotateRight, t("돌리기", "Rotate"), tint = Color.White) }
                    }
                    if (tool != StoryTool.NONE) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        STORY_INKS.forEach { c ->
                            Box(Modifier.size(24.dp).clip(CircleShape).background(Color(c)).border(if (c == ink) 3.dp else 1.dp, Color.White.copy(alpha = if (c == ink) 1f else 0.5f), CircleShape).clickable { ink = c })
                        }
                    }
                }
            }
            // Caption, lifetime and next (CaptionStory).
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp)).background(Color.White.copy(alpha = 0.12f)).padding(horizontal = 16.dp, vertical = 10.dp)) {
                    if (caption.isEmpty()) Text(t("설명 추가...", "Add a caption..."), color = Color.White.copy(alpha = 0.6f), fontSize = 16.sp)
                    BasicTextField(caption, { caption = it.take(maxCaption) }, textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White), cursorBrush = SolidColor(Color.White), maxLines = 4, modifier = Modifier.fillMaxWidth())
                }
                Box {
                    Box(Modifier.padding(start = 6.dp).size(44.dp).clip(CircleShape).clickable { periodMenu = true }, contentAlignment = Alignment.Center) {
                        // The lifetime in hours in a ring (CaptionStory period button).
                        Box(Modifier.size(26.dp).border(2.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
                            Text("${period / 3600}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, lineHeight = 11.sp)
                        }
                    }
                    DropdownMenu(periodMenu, { periodMenu = false }) {
                        Text(t("스토리를 보여 줄 시간을 고르세요.", "Choose how long the story will be visible."), style = MaterialTheme.typography.bodySmall, color = extra.muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).widthIn(max = 220.dp))
                        StoriesModel.PERIODS.forEach { p ->
                            val locked = !premium && p != StoriesModel.DEFAULT_PERIOD
                            DropdownMenuItem({ Text(t("${p / 3600}시간", "${p / 3600} hours")) }, trailingIcon = { if (locked) Icon(Icons.Rounded.Lock, null, Modifier.size(16.dp)) else if (p == period) Icon(Icons.Rounded.Check, null) }, onClick = {
                                periodMenu = false
                                // StoryPeriodPremium
                                if (locked) model.notice(t("프리미엄이면 스토리가 ${p / 3600}시간 뒤 사라지게 할 수 있어요.", "Subscribe to Secretgram Premium to make your stories disappear after ${p / 3600} hours.")) else period = p
                            })
                        }
                    }
                }
                Box(Modifier.padding(start = 6.dp).size(44.dp).clip(CircleShape).background(Color(0xFF229AF0)).clickable(enabled = !posting) { share = true }, contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, t("다음", "Next"), tint = Color.White)
                }
            }
        }
        if (posting) Box(Modifier.fillMaxSize().background(Color(0x88000000)), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = Color.White)
                Spacer(Modifier.height(10.dp))
                Text(t("스토리 올리는 중…", "Uploading story…"), color = Color.White)
            }
        }
        fun post(p: StoryPrivacyInfo, shots: Boolean, keep: Boolean) {
            share = false
            posting = true
            scope.launch {
                val out = withContext(Dispatchers.Default) { export(platform, edited) }
                val id = out?.let { model.stories.post(it.first, "image/jpeg", caption, emptyList(), StoriesModel.options(p, period, keep, shots, width = edited.width, height = edited.height), channel) }
                posting = false
                if (id != null) nav.pop()
            }
        }
        if (share) {
            if (channel != null) LaunchedEffect(Unit) { post(StoryPrivacyInfo("everyone", emptyList(), emptyList()), true, false) }
            else StoryPrivacySheet(model, nav, state, period = period, onPost = ::post) { share = false }
        }
        textAt?.let { at ->
            var text by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { textAt = null },
                title = { Text(t("글자 넣기", "Add text")) },
                text = { OutlinedTextField(text, { text = it.take(80) }, singleLine = true, shape = RoundedCornerShape(14.dp)) },
                confirmButton = { TextButton(onClick = { if (text.isNotBlank()) ops += EditOp.Text(text, at.x.toInt(), at.y.toInt(), maxOf(24f, edited.height / 16f), ink); textAt = null }) { Text(t("넣기", "Add"), fontWeight = FontWeight.Medium) } },
                dismissButton = { TextButton(onClick = { textAt = null }) { Text(t("취소", "Cancel")) } },
            )
        }
    }
}

@Composable
private fun RecorderButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) { Icon(icon, label, tint = Color.White) }
        Spacer(Modifier.height(4.dp))
        Text(label, color = Color.White, fontSize = 12.sp)
    }
}

// --- "Posts" and the archive ---

/**
 * A grid of stories (ProfileStoriesView / SharedMediaLayout "Posts", and
 * "Archived Stories"): 3 columns of 9:16 tiles, newest first, the empty
 * texts NoPublicStoriesTitle2 / NoArchivedStoriesTitle.
 */
@Composable
fun StoryGridScreen(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, owner: String, archive: Boolean) {
    val st by model.stories.state.collectAsState()
    var album by remember { mutableStateOf<String?>(null) }
    val items by produceState<List<StoryInfo>>(emptyList(), owner, archive, st.version) { value = if (archive) model.stories.archive() else model.stories.kept(owner) }
    val mine = owner == state.account
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackHeader(if (archive) t("보관된 스토리", "Archived Stories") else if (mine) t("내 스토리", "My Stories") else t("게시물", "Posts"), { nav.pop() }) {
            if (mine && !archive) IconButton(onClick = { nav.push(Route.Story("archive")) }) { Icon(Icons.Rounded.Archive, t("보관된 스토리", "Archived Stories")) }
        }
        if (archive) Text(t("보관된 스토리는 프로필에 저장하지 않으면 나만 볼 수 있어요.", "Only you can see archived stories unless you choose to save them to your profile."), color = extra.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        val albums = items.flatMap { it.albums }.distinct()
        if (!archive && albums.isNotEmpty()) Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(album == null, { album = null }, { Text(t("전체", "All")) })
            albums.forEach { a -> FilterChip(album == a, { album = a }, { Text(a) }) }
        }
        StoryGrid(model, platform, nav, items.filter { album == null || album in it.albums }, mine, archive)
    }
}

@Composable
fun StoryGrid(model: AppModel, platform: TreePlatform, nav: TreeNav, items: List<StoryInfo>, mine: Boolean, archive: Boolean, max: Int = Int.MAX_VALUE) {
    if (items.isEmpty()) {
        EmptyState(
            Icons.Rounded.AutoAwesome,
            if (archive) t("아직 스토리가 없어요…", "No stories yet…") else t("아직 게시물이 없어요…", "No posts yet…"),
            if (archive) t("새 스토리를 올리면 여기서 볼 수 있어요.", "Upload a new story to view it here.") else if (mine) t("사진과 동영상을 올려 프로필 페이지에 보여 주세요", "Publish photos and videos to display on your profile page") else "",
            Modifier.fillMaxWidth().padding(top = 40.dp),
            action = if (mine) ({ PillButton(t("게시물 추가", "Add a post"), { nav.push(Route.Story("new")) }, Modifier.padding(horizontal = 40.dp)) }) else null,
        )
        return
    }
    Column(Modifier.fillMaxWidth().padding(1.dp)) {
        items.take(max).chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { s ->
                    val bytes by produceState<ByteArray?>(null, s.id) { value = model.stories.media(s.owner, s.id) }
                    val img = remember(bytes) { bytes?.takeIf { s.mime.startsWith("image/") }?.let { platform.decodeImage(it, 360) } }
                    Box(Modifier.weight(1f).aspectRatio(9f / 16f).padding(1.dp).background(Color(0xFF2C2C2E)).clickable { nav.push(Route.Story("item:${s.owner}/${s.id}")) }) {
                        img?.let { Image(it, s.caption, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                        if (s.mime.startsWith("video/")) Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.align(Alignment.Center))
                        if (mine) Row(Modifier.align(Alignment.BottomStart).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Visibility, null, tint = Color.White, modifier = Modifier.size(14.dp))
                            Text(" ${s.views}", color = Color.White, fontSize = 12.sp)
                        }
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * A profile's stories (ProfileActivity: the avatar ring opens them;
 * "Posts" tab, ProfileStories). For this account also "Add Story" and
 * "Archived Posts".
 */
@Composable
fun ProfileStoriesCard(model: AppModel, platform: TreePlatform, nav: TreeNav, owner: String, mine: Boolean, postTo: String? = null) {
    val st by model.stories.state.collectAsState()
    LaunchedEffect(Unit) { model.stories.load() }
    val kept by produceState<List<StoryInfo>>(emptyList(), owner, st.version) { value = model.stories.kept(owner) }
    val live = st.peers.firstOrNull { it.owner == owner }?.count ?: 0u
    if (!mine && postTo == null && kept.isEmpty() && live == 0u) return
    CardGroup(title = t("게시물", "Posts")) {
        if (live > 0u) SettingsRow(t("스토리 보기", "View Story"), t("${live}개", if (live == 1u) "1 story" else "$live stories"), Icons.Rounded.AutoAwesome, TreeColors.TileGrey, onClick = { nav.push(Route.Story("view:$owner")) })
        if (mine) {
            SettingsRow(t("스토리 추가", "Add Story"), null, Icons.Rounded.AddCircleOutline, Color(0xFF229AF0), onClick = { nav.push(Route.Story("new")) })
            SettingsRow(t("보관된 게시물", "Archived Posts"), null, Icons.Rounded.Archive, Color(0xFFF09F1B), onClick = { nav.push(Route.Story("archive")) })
            SettingsRow(t("친한 친구", "Close Friends"), null, Icons.Rounded.Star, Color(0xFF6BD063), onClick = { nav.push(Route.Story("close")) })
        }
        // A channel admin posts to the channel (ChannelManageStories, post_stories).
        if (postTo != null) SettingsRow(t("스토리 추가", "Add Story"), null, Icons.Rounded.AddCircleOutline, Color(0xFF229AF0), onClick = { nav.push(Route.Story("new:$postTo")) })
        if (kept.isNotEmpty()) {
            StoryGrid(model, platform, nav, kept, mine, false, max = 6)
            if (kept.size > 6) TextButton(onClick = { nav.push(Route.Story("posts:$owner")) }, modifier = Modifier.padding(horizontal = 8.dp)) { Text(t("모두 보기", "Show all")) }
        }
    }
}
