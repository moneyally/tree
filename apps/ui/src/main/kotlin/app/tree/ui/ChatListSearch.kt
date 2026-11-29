package app.tree.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tree.shared.AppModel
import app.tree.shared.UiState
import kotlinx.coroutines.launch

/** Chats opened from search lately, newest first (DialogsSearchAdapter recent searches), for this run of the app. */
internal val recentSearchChats = mutableStateListOf<String>()

/**
 * Chat list search, the "Chats" tab of the reference (SearchViewPager / DialogsSearchAdapter):
 * with nothing typed, the recent ones ("Recent", ClearSearch); typing, chats whose name matches,
 * then people from contacts without a chat ("People"), then messages ("Messages", on this device only).
 */
@Composable
internal fun ChatSearch(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, query: String, messages: List<uniffi.tree_ffi.Message>) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { model.loadContacts() }
    var clearing by remember { mutableStateOf(false) }
    val q = query.trim()
    fun open(id: String) {
        recentSearchChats.remove(id); recentSearchChats.add(0, id)
        while (recentSearchChats.size > 20) recentSearchChats.removeAt(recentSearchChats.lastIndex)
        nav.push(Route.Chat(id))
    }
    val chats = if (q.isEmpty()) recentSearchChats.mapNotNull { id -> state.chats.firstOrNull { it.id == id } }
        else state.chats.filter { it.status == "accepted" && it.title.contains(q, ignoreCase = true) }
    val people = if (q.isEmpty()) emptyList() else state.contacts.filter { p -> !p.blocked && p.name.contains(q, ignoreCase = true) && chats.none { it.peer == p.account } }
    if (q.isNotEmpty() && chats.isEmpty() && people.isEmpty() && messages.isEmpty() && !botFatherMatches(q)) {
        EmptyState(Icons.Rounded.Search, t("결과가 없어요", "No results"), t("검색은 이 기기 안에서만 해요. 서버는 검색어를 몰라요.", "Search runs on this device only. The server never sees it."))
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 110.dp)) {
        if (q.isNotEmpty() && botFatherMatches(q)) item { BotFatherRow(model) { nav.push(Route.BotFather) } }
        if (chats.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (q.isEmpty()) t("최근", "Recent") else t("대화", "Chats"), style = TgText.header, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                    if (q.isEmpty()) TextButton(onClick = { clearing = true }) { Text(t("지우기", "Clear"), color = extra.muted) }
                }
            }
            items(chats, key = { "c" + it.id }) { c ->
                Row(Modifier.fillMaxWidth().clickable { open(c.id) }.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(c.title, c.peer ?: c.id, 46.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.title, style = TgText.dialogName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (c.channel) t("채널", "channel") else if (c.others > 1) t("멤버 ${c.others + 1}명", "${c.others + 1} members") else t("대화", "chat"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    }
                }
            }
        }
        if (people.isNotEmpty()) {
            item { Text(t("사람", "People"), style = TgText.header, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)) }
            items(people, key = { "p" + it.account }) { p ->
                Row(Modifier.fillMaxWidth().clickable {
                    scope.launch { (p.chat ?: model.chatWith(p.account))?.let { open(it) } }
                }.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(p.name, p.account, 46.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(p.name, style = TgText.dialogName, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
            }
        }
        if (messages.isNotEmpty()) {
            item { Text(t("메시지", "Messages"), style = TgText.header, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)) }
            items(messages, key = { "m" + it.group + it.id }) { m ->
                val chat = state.chats.firstOrNull { it.id == m.group }
                Row(Modifier.fillMaxWidth().clickable { nav.focusMessage = m.id; open(m.group) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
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
    if (clearing) AlertDialog(
        onDismissRequest = { clearing = false },
        text = { Text(t("최근 검색 기록을 지울까요?", "Clear search history?")) },
        confirmButton = { TextButton(onClick = { clearing = false; recentSearchChats.clear() }) { Text(t("지우기", "Clear"), color = extra.danger, fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = { clearing = false }) { Text(t("취소", "Cancel")) } },
    )
}
