package app.tree.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.tree.shared.AppModel
import app.tree.shared.UiState
import app.tree.shared.createChannel
import app.tree.shared.primaryInviteLink
import app.tree.shared.setGroupAbout
import app.tree.shared.setGroupPhoto
import kotlinx.coroutines.launch

/*
 * New group: GroupCreateActivity (pick members) then GroupCreateFinalActivity
 * (photo, name, auto-delete, topics, the members). New channel:
 * ChannelCreateActivity step 1 (photo, name, description), step 2 (type and
 * invite link), then "Add Subscribers" (GroupCreateActivity in channel mode).
 */

/** Reference basic group size, MessagesController.java:1583 (`maxGroupCount` 200). */
private const val GROUP_MAX = 200

/** Reference auto-delete choices: Off, 1 day, 1 week, 1 month (AutoDeletePopupWrapper). */
private val AUTO_DELETE = listOf(null to t("끔", "Off"), "1d" to t("1일", "1 day"), "7d" to t("1주", "1 week"), "30d" to t("1달", "1 month"))

/** Step 1 of both: pick people among the contacts, with chips and search. */
@Composable
private fun PickPeople(state: UiState, picked: MutableList<String>, query: String, onQuery: (String) -> Unit, limit: Int?, onLimit: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        if (picked.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            picked.forEach { acc ->
                val n = state.contacts.firstOrNull { it.account == acc }?.name ?: acc
                Row(Modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)).clickable { picked.remove(acc) }.padding(end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Avatar(n, acc, 28.dp); Spacer(Modifier.width(6.dp)); Text(n, style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.width(4.dp)); Icon(Icons.Rounded.Close, null, modifier = Modifier.size(14.dp))
                }
            }
        }
        SearchField(query, onQuery, t("사람 추가...", "Add people..."), modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        val list = state.contacts.filter { !it.blocked && (query.isBlank() || it.name.contains(query, true)) }
        CardGroup {
            list.forEach { c ->
                val sel = c.account in picked
                Row(Modifier.fillMaxWidth().clickable {
                    if (sel) picked.remove(c.account) else if (limit != null && picked.size >= limit) onLimit() else picked.add(c.account)
                }.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(c.name, c.account, 46.dp)
                    Spacer(Modifier.width(14.dp))
                    Text(c.name, style = TgText.dialogName, modifier = Modifier.weight(1f))
                    Checkbox(sel, null)
                }
            }
            // "Global search": an @username that is not a contact.
            if (query.startsWith("@") && query.length > 2) SettingsRow(t("전체 검색: $query", "Global search: $query"), null, onClick = {
                if (query !in picked) picked.add(query.trim()); onQuery("")
            })
        }
        if (list.isEmpty() && query.isBlank()) Caption(t("연락처가 없어요. @아이디를 입력해 찾을 수 있어요.", "No contacts. Type an @username to find someone."))
    }
}

@Composable
private fun NextFab(icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.CenterEnd) {
        FloatingActionButton(onClick = { if (enabled) onClick() }, containerColor = if (enabled) MaterialTheme.colorScheme.primary else extra.muted, shape = CircleShape) {
            Icon(icon, null, tint = Color.White)
        }
    }
}

/** The photo circle of the final steps ("Choose photo"). */
@Composable
private fun PhotoPick(platform: TreePlatform, bytes: ByteArray?, onPick: (ByteArray) -> Unit) {
    val img = rememberPhoto(platform, "new-group", bytes, 256)
    Box(Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).clickable { platform.pickImage { b, _ -> onPick(b) } }, contentAlignment = Alignment.Center) {
        if (img != null) androidx.compose.foundation.Image(img, null, Modifier.size(64.dp).clip(CircleShape), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        else Icon(Icons.Rounded.AddAPhoto, t("사진 고르기", "Choose photo"), tint = Color.White)
    }
}

/** New Group: step 1 members, step 2 name/photo/auto-delete/topics. */
@Composable
fun GroupCreateFlow(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState) {
    val scope = rememberCoroutineScope()
    val picked = remember { mutableStateListOf<String>() }
    var step by remember { mutableStateOf(1) }
    var query by remember { mutableStateOf("") }
    var limitAlert by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var photo by remember { mutableStateOf<ByteArray?>(null) }
    var autoDelete by remember { mutableStateOf<String?>(null) }
    var autoMenu by remember { mutableStateOf(false) }
    var topics by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { model.loadContacts() }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        BackHeader(t("새 그룹", "New Group"), { if (step == 2) step = 1 else nav.pop() }) {
            if (step == 1) Text(if (picked.isEmpty()) t("${GROUP_MAX}명까지", "up to $GROUP_MAX") else "${picked.size}/$GROUP_MAX", color = extra.muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 8.dp))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (step == 1) PickPeople(state, picked, query, { query = it }, GROUP_MAX) { limitAlert = true }
            else {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    PhotoPick(platform, photo) { photo = it }
                    Spacer(Modifier.width(14.dp))
                    OutlinedTextField(name, { name = it.take(128) }, singleLine = true, shape = RoundedCornerShape(14.dp), placeholder = { Text(t("그룹 이름 입력", "Enter group name")) }, modifier = Modifier.weight(1f))
                }
                CardGroup {
                    Box {
                        SettingsRow(t("메시지 자동 삭제", "Auto-Delete Messages"), null, Icons.Rounded.Timer, TreeColors.TileViolet, onClick = { autoMenu = true }) {
                            Text(AUTO_DELETE.first { it.first == autoDelete }.second, color = MaterialTheme.colorScheme.primary, style = TgText.settingsTitle)
                        }
                        DropdownMenu(autoMenu, { autoMenu = false }) {
                            AUTO_DELETE.forEach { (v, l) -> DropdownMenuItem({ Text(l) }, onClick = { autoDelete = v; autoMenu = false }) }
                        }
                    }
                }
                Caption(t("일정 시간이 지나면 이 그룹의 메시지를 모두에게서 자동으로 지워요.", "Automatically delete messages in this group for everyone after a period of time."))
                CardGroup { SwitchRow(t("주제", "Topics"), null, topics, Icons.Rounded.Forum, TreeColors.TileGreen) { topics = it } }
                Caption(t("그룹 대화가 관리자나 멤버가 만든 주제로 나뉘어요.", "The group chat will be divided into topics created by admins or users."))
                CardGroup(title = t("멤버 ${picked.size}명", "${picked.size} members")) {
                    picked.forEach { acc ->
                        val n = state.contacts.firstOrNull { it.account == acc }?.name ?: acc
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(n, acc, 42.dp); Spacer(Modifier.width(14.dp)); Text(n, style = TgText.dialogName)
                        }
                    }
                }
            }
        }
        if (step == 1) NextFab(Icons.AutoMirrored.Rounded.ArrowForward, picked.isNotEmpty()) { step = 2 }
        else NextFab(Icons.Rounded.Check, name.isNotBlank() && !busy) {
            busy = true
            scope.launch {
                val g = model.newChat()
                if (g != null) {
                    model.renameGroup(g, name.trim())
                    photo?.let { model.setGroupPhoto(g, it) }
                    autoDelete?.let { model.setChatFeature(g, "chat.disappearing", true, it) }
                    if (topics) model.setChatFeature(g, "chat.topics", true)
                    picked.forEach { model.invite(g, it) }
                    nav.pop(); nav.push(Route.Chat(g))
                }
                busy = false
            }
        }
    }
    if (limitAlert) AlertDialog(
        onDismissRequest = { limitAlert = false },
        text = { Text(t("그룹을 만든 뒤 슈퍼그룹으로 바뀌면 더 추가할 수 있어요.", "You will be able to add more users after you finish creating the group and convert it to a supergroup.")) },
        confirmButton = { TextButton(onClick = { limitAlert = false }) { Text("OK") } },
    )
}

/** New Channel: name/photo/description, type and link, then subscribers. */
@Composable
fun ChannelCreateFlow(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState) {
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(1) }
    var name by remember { mutableStateOf("") }
    var about by remember { mutableStateOf("") }
    var photo by remember { mutableStateOf<ByteArray?>(null) }
    var channel by remember { mutableStateOf<String?>(null) }
    var link by remember { mutableStateOf<String?>(null) }
    var publicInfo by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val picked = remember { mutableStateListOf<String>() }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { model.loadContacts() }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        BackHeader(when (step) { 1 -> t("새 채널", "New Channel"); 2 -> t("채널 설정", "Channel Settings"); else -> t("구독자 추가", "Add Subscribers") }, {
            if (step == 1 || channel != null && step == 2) { if (channel != null) { nav.pop(); nav.push(Route.Chat(channel!!)) } else nav.pop() } else step -= 1
        })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            when (step) {
                1 -> {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        PhotoPick(platform, photo) { photo = it }
                        Spacer(Modifier.width(14.dp))
                        OutlinedTextField(name, { name = it.take(128) }, singleLine = true, shape = RoundedCornerShape(14.dp), placeholder = { Text(t("채널 이름", "Channel name")) }, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(about, { about = it.take(255) }, minLines = 2, shape = RoundedCornerShape(14.dp), placeholder = { Text(t("설명", "Description")) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                    Caption(t("채널 설명을 적을 수 있어요(선택).", "You can provide an optional description for your channel."))
                }
                2 -> {
                    CardGroup(title = t("채널 종류", "Channel type")) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.Top) {
                            RadioButton(true, {})
                            Column(Modifier.padding(top = 12.dp)) {
                                Text(t("비공개 채널", "Private Channel"), style = TgText.settingsTitle)
                                Text(t("비공개 채널은 초대 링크로만 들어올 수 있어요.", "Private channels can only be joined via an invite link."), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                            }
                        }
                        Row(Modifier.fillMaxWidth().clickable { publicInfo = true }.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.Top) {
                            RadioButton(false, { publicInfo = true })
                            Column(Modifier.padding(top = 12.dp, bottom = 6.dp)) {
                                Text(t("공개 채널", "Public Channel"), style = TgText.settingsTitle)
                                Text(t("공개 채널은 검색으로 찾을 수 있고 누구나 들어올 수 있어요.", "Public channels can be found in search, anyone can join them."), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                            }
                        }
                    }
                    CardGroup(title = t("초대 링크", "Invite Link")) {
                        Text(link?.removePrefix("tree://") ?: "…", maxLines = 1, style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(12.dp)).background(extra.muted.copy(alpha = 0.10f)).padding(12.dp))
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                            PillButton(t("링크 복사", "Copy Link"), { link?.let { platform.copy(it); model.notice(t("링크를 복사했어요", "Link copied")) } })
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    Caption(t("이 링크로 채널에 들어올 수 있어요. 언제든 링크를 취소할 수 있어요.", "People can join your channel by following this link. You can revoke the link any time."))
                }
                else -> {
                    Caption(t("연락처를 채널에 추가해요", "Add contacts to your channel"))
                    PickPeople(state, picked, query, { query = it }, null) {}
                }
            }
        }
        NextFab(if (step == 3) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.ArrowForward, !busy && (step != 1 || name.isNotBlank())) {
            when (step) {
                1 -> {
                    busy = true
                    scope.launch {
                        val c = channel ?: model.createChannel(name.trim())
                        if (c != null) {
                            channel = c
                            if (about.isNotBlank()) model.setGroupAbout(c, about)
                            photo?.let { model.setGroupPhoto(c, it) }
                            link = model.primaryInviteLink(c)?.link
                            step = 2
                        }
                        busy = false
                    }
                }
                2 -> step = 3
                else -> {
                    busy = true
                    scope.launch {
                        val c = channel
                        if (c != null) {
                            picked.forEach { model.invite(c, it) }
                            nav.pop(); nav.push(Route.Chat(c))
                        }
                        busy = false
                    }
                }
            }
        }
    }
    if (publicInfo) AlertDialog(
        onDismissRequest = { publicInfo = false },
        title = { Text(t("공개 채널", "Public Channel")) },
        text = { Text(t("이 채널은 끝단 암호화(MLS)라 공개로 만들 수 없어요. 공개 채널은 '공개 공간'으로 따로 만들어요.",
            "This channel is end-to-end encrypted (MLS) and can't be public. Make a public space for a public channel."), color = extra.muted) },
        confirmButton = { TextButton(onClick = { publicInfo = false; nav.push(Route.Public) }) { Text(t("공개 공간", "Public spaces"), fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = { publicInfo = false }) { Text(t("닫기", "Close")) } },
    )
}
