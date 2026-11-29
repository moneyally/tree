package app.tree.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tree.shared.AccountPrivacy
import app.tree.shared.AppModel
import app.tree.shared.UiState
import kotlinx.coroutines.launch
import uniffi.tree_ffi.Message

/*
 * Wave B4: the chat-list search (SearchViewPager / DialogsSearchAdapter /
 * FilteredSearchView) and the shared-media lists of a chat
 * (SharedMediaLayout) that the chat info screen has no list for yet
 * (Music, Voice, GIFs).
 */

/** Search tabs in the reference order (SearchViewPager.ViewPagerAdapter.updateItems, 1531-1560); Apps and Posts are not in Secretgram. */
private enum class SearchTab(val ko: String, val en: String, val kind: String?) {
    CHATS("대화", "Chats", null), // SearchAllChatsShort 391
    CHANNELS("채널", "Channels", null), // ChannelsTab 8266
    MEDIA("미디어", "Media", "media"), // SharedMediaTab2 3175
    DOWNLOADS("받은 파일", "Downloads", null), // DownloadsTabs 5543
    LINKS("링크", "Links", "links"), // SharedLinksTab2 3178
    FILES("파일", "Files", "files"), // SharedFilesTab2 3174
    MUSIC("음악", "Music", "music"), // SharedMusicTab2 3179
    VOICE("음성", "Voice", "voice"), // SharedVoiceTab2 3181
}

/** GraySectionCell: 32 dp, 14 sp Medium, graySection / key_graySectionText (ThemeColors 137-138, night.attheme 481/110). */
@Composable
private fun GraySection(text: String, right: String? = null, onRight: (() -> Unit)? = null) {
    val night = MaterialTheme.colorScheme.background.luminance() < 0.4f
    val ink = if (night) Color(0xFF838384) else Color(0xFF82878A)
    Row(
        Modifier.fillMaxWidth().height(32.dp).background(if (night) Color(0xFF0B0B0C) else Color(0xFFF5F5F5)).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = ink, modifier = Modifier.weight(1f))
        if (right != null) Text(right, fontSize = 14.sp, color = ink, modifier = Modifier.clickable(enabled = onRight != null) { onRight?.invoke() })
    }
}

/**
 * The search screen under the search field: tabs, then for Chats the
 * recent searches ("Recent" + Clear) while nothing is typed, or the chats
 * and people that match and the messages ("Messages"); the other tabs list
 * what this device has of that kind across all chats, filtered by the
 * query. Everything runs on the device.
 */
@Composable
fun SearchPager(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, query: String, results: List<Message>, top: @Composable () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(SearchTab.CHATS) }
    val acc by model.account.state.collectAsState()
    LaunchedEffect(Unit) { model.account.load() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            SearchTab.entries.forEach { tb ->
                val on = tb == tab
                Column(Modifier.clickable { tab = tb }.padding(horizontal = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(t(tb.ko, tb.en), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = if (on) MaterialTheme.colorScheme.primary else extra.muted, modifier = Modifier.padding(vertical = 12.dp))
                    Box(Modifier.width(28.dp).height(3.dp).clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)).background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent))
                }
            }
        }
        fun open(chat: String) = scope.launch { model.account.noteRecent(chat); nav.push(Route.Chat(chat)) }
        when (tab) {
            SearchTab.CHATS -> LazyColumn(contentPadding = PaddingValues(bottom = 110.dp)) {
                item { top() }
                if (query.isBlank()) {
                    val recent = acc.recent.mapNotNull { id -> state.chats.firstOrNull { it.id == id } }
                    if (recent.isNotEmpty()) {
                        item { GraySection(t("최근", "Recent"), t("지우기", "Clear")) { scope.launch { model.account.clearRecent(null) } } } // Recent 297, ClearButton 3387
                        items(recent, key = { "r" + it.id }) { c -> ChatHit(platform, model, c) { open(c.id) } }
                    }
                } else {
                    val q = query.trim()
                    val chats = state.chats.filter { it.status != "declined" && it.title.contains(q, ignoreCase = true) }
                    val people = state.contacts.filter { p -> p.chat == null && p.name.contains(q, ignoreCase = true) }
                    if (chats.isNotEmpty() || people.isNotEmpty()) item { GraySection(t("대화", "Chats")) }
                    items(chats, key = { "c" + it.id }) { c -> ChatHit(platform, model, c) { open(c.id) } }
                    items(people, key = { "p" + it.account }) { p ->
                        PersonHit(p.name, p.account) { scope.launch { model.chatWith(p.account)?.let { g -> model.account.noteRecent(g); nav.push(Route.Chat(g)) } } }
                    }
                    if (results.isNotEmpty()) item { GraySection(t("메시지", "Messages")) } // SearchMessages 283
                    items(results, key = { "m" + it.group + it.id }) { m -> MessageHit(state, m) { open(m.group) } }
                    if (chats.isEmpty() && people.isEmpty() && results.isEmpty()) item {
                        EmptyState(Icons.Rounded.Search, t("결과 없음", "No results"), t("\"$q\"에 맞는 결과가 없어요.\n다른 말로 찾아 보세요.", "There were no results for \"$q\".\nTry a new search.")) // NoResult 172, NoResultFoundFor2 175
                    }
                }
            }
            SearchTab.CHANNELS -> {
                val q = query.trim()
                val chans = state.chats.filter { it.channel && (q.isEmpty() || it.title.contains(q, ignoreCase = true)) }
                if (chans.isEmpty()) EmptyState(Icons.Rounded.Search, t("채널 없음", "No channels yet"), t("구독한 채널이 여기에 보여요.", "Channels you join show up here."))
                LazyColumn(contentPadding = PaddingValues(bottom = 110.dp)) { items(chans, key = { it.id }) { c -> ChatHit(platform, model, c) { open(c.id) } } }
            }
            else -> {
                val all by produceState<List<Message>?>(null, tab) { value = model.account.allMessages() }
                val q = query.trim()
                val list = (all ?: emptyList()).filter { m ->
                    val f = m.file ?: state.files[m.id]
                    val kindOk = if (tab == SearchTab.DOWNLOADS) m.kind == "file" && m.id in state.downloaded else AccountPrivacy.sharedKind(m, f) == tab.kind
                    kindOk && (q.isEmpty() || (f?.name ?: "").contains(q, ignoreCase = true) || (m.text ?: "").contains(q, ignoreCase = true))
                }
                if (all != null && list.isEmpty()) EmptyState(Icons.Rounded.Search, t("결과 없음", "No results"), t("이 기기에 있는 것만 찾아요.", "Only what is on this device is searched."))
                else if (tab == SearchTab.MEDIA) Column(Modifier.padding(horizontal = 2.dp)) { ThumbGrid(platform, state, list) }
                else LazyColumn(contentPadding = PaddingValues(bottom = 110.dp)) { items(list, key = { it.group + it.id }) { m -> SharedRow(model, platform, state, m, chatTitle = state.chats.firstOrNull { it.id == m.group }?.title) } }
            }
        }
    }
}

@Composable
private fun ChatHit(platform: TreePlatform, model: AppModel, c: app.tree.shared.Chat, onClick: () -> Unit) {
    val media by model.rich.state.collectAsState()
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(c.title, c.peer ?: c.id, 46.dp, image = rememberPhoto(platform, c.id, media.chatPhotos[c.id]?.bytes, 128))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(c.title, style = TgText.dialogName, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (c.channel) t("채널", "channel") else if (c.others > 1) t("멤버 ${c.others + 1}명", "${c.others + 1} members") else t("대화", "chat"), style = TgText.settingsValue, color = extra.muted)
        }
    }
}

@Composable
private fun PersonHit(name: String, account: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(name, account, 46.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = TgText.dialogName, maxLines = 1)
            Text(t("연락처", "contact"), style = TgText.settingsValue, color = extra.muted)
        }
    }
}

@Composable
private fun MessageHit(state: UiState, m: Message, onClick: () -> Unit) {
    val chat = state.chats.firstOrNull { it.id == m.group }
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(chat?.title ?: "?", chat?.peer ?: m.group, 46.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row {
                Text(chat?.title ?: "", style = TgText.dialogName, modifier = Modifier.weight(1f), maxLines = 1)
                Text(Format.listTime(m.receivedAt), style = TgText.dialogTime, color = extra.muted)
            }
            Text(Format.preview(m), color = extra.muted, maxLines = 2, overflow = TextOverflow.Ellipsis, style = TgText.dialogMessage)
        }
    }
}

/** Photos and videos (and GIFs), three to a row (SharedMediaLayout photo grid). */
@Composable
private fun ThumbGrid(platform: TreePlatform, state: UiState, list: List<Message>) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        list.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                row.forEach { m ->
                    val f = m.file ?: state.files[m.id]
                    val img by rememberImage(platform, "thumb:" + m.id, 320) { f?.thumbnail }
                    Box(Modifier.weight(1f).aspectRatio(1f).background(extra.divider).clickable { f?.let { platform.saveAs(m.id, it.name) } }) {
                        img?.let { androidx.compose.foundation.Image(it, f?.name, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop) }
                        if (f?.mime?.startsWith("video/") == true || f?.gif == true) {
                            Text(if (f.gif) "GIF" else f.durationMs?.toLong()?.let { d -> "%d:%02d".format(d / 60000, (d / 1000) % 60) } ?: "",
                                color = Color.White, fontSize = 12.sp, modifier = Modifier.align(Alignment.BottomStart).padding(4.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x66000000)).padding(horizontal = 4.dp))
                        }
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** One row of the Files / Links / Music / Voice lists (SharedDocumentCell, SharedLinkCell, SharedAudioCell). */
@Composable
private fun SharedRow(model: AppModel, platform: TreePlatform, state: UiState, m: Message, chatTitle: String? = null) {
    val f = m.file ?: state.files[m.id]
    val sub = listOfNotNull(chatTitle, f?.size?.let { Format.size(it.toLong()) }.takeIf { f?.voice != true }, f?.durationMs?.toLong()?.let { d -> "%d:%02d".format(d / 60000, (d / 1000) % 60) }, Format.listTime(m.receivedAt)).joinToString(" · ")
    when (AccountPrivacy.sharedKind(m, f)) {
        "links" -> {
            val url = AccountPrivacy.LINK.find(m.text ?: "")?.value ?: ""
            SettingsRow(url, sub, Icons.Rounded.Link, TreeColors.TileIndigo, onClick = { platform.copy(url); model.notice(t("링크를 복사했어요", "Link copied")) })
        }
        "music" -> SettingsRow(f?.name?.substringBeforeLast('.') ?: t("음악", "Music"), sub, Icons.Rounded.MusicNote, TreeColors.TileViolet, onClick = { f?.let { platform.saveAs(m.id, it.name) } })
        "voice" -> SettingsRow(if (f?.videoNote == true) t("영상 메시지", "Video message") else t("음성 메시지", "Voice message"), sub,
            if (f?.videoNote == true) Icons.Rounded.Videocam else Icons.Rounded.Mic, TreeColors.TileBlue, onClick = { f?.let { platform.saveAs(m.id, it.name) } })
        else -> SettingsRow(f?.name ?: t("파일", "File"), sub, Icons.Rounded.Description, TreeColors.TileSky, onClick = { f?.let { platform.saveAs(m.id, it.name) } })
    }
}

/**
 * The Music, Voice and GIFs tabs of a chat (SharedMediaLayout), newest
 * first; empty texts NoSharedAudio (3187), NoSharedVoice (3190),
 * NoSharedGifSecret (3196).
 */
@Composable
fun SharedMediaList(model: AppModel, platform: TreePlatform, state: UiState, kind: String, messages: List<Message>) {
    val list = messages.filter { AccountPrivacy.sharedKind(it, it.file ?: state.files[it.id]) == kind }.asReversed()
    if (list.isEmpty()) {
        Text(
            when (kind) {
                "music" -> t("이 대화에서 음악을 주고받으면 여기에 보여요.", "Share music in this chat and access it on any of your devices.")
                "voice" -> t("이 대화에서 음성 메시지를 주고받으면 여기에 보여요.", "Share voice messages in this chat and access them on any of your devices.")
                else -> t("이 대화의 GIF가 여기에 보여요.", "GIFs from this chat will be shown here.")
            },
            color = extra.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(28.dp),
        )
        return
    }
    if (kind == "gifs") Column(Modifier.padding(4.dp)) { ThumbGrid(platform, state, list) }
    else list.forEach { m -> SharedRow(model, platform, state, m) }
}
