package app.tree.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.QrCode
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tree.shared.AppModel
import app.tree.shared.Chat
import app.tree.shared.UiState
import app.tree.shared.closeTopic
import app.tree.shared.createNamedInviteLink
import app.tree.shared.createTopicWith
import app.tree.shared.deleteRevokedLinks
import app.tree.shared.deleteTopic
import app.tree.shared.editInviteLink
import app.tree.shared.editTopic
import app.tree.shared.hideGeneralTopic
import app.tree.shared.makeBroadcast
import app.tree.shared.markTopicRead
import app.tree.shared.openTopic
import app.tree.shared.pinTopic
import app.tree.shared.primaryInviteLink
import app.tree.shared.replacePrimaryInviteLink
import app.tree.shared.revokeInviteLink
import app.tree.shared.setGroupLook
import app.tree.shared.setGroupPhoto
import app.tree.shared.topicColors
import app.tree.shared.topicLast
import kotlinx.coroutines.launch
import uniffi.tree_ffi.InviteLinkInfo

/*
 * Group pages ported from the reference: ChatEditTypeActivity (type),
 * ManageLinksActivity + LinkEditActivity + InviteLinkBottomSheet (links),
 * GroupColorActivity (look), TopicsFragment + TopicCreateFragment
 * (topics), GigagroupConvertAlert (broadcast group).
 */

private fun on(state: UiState, key: String) = state.chatFeatures.any { it.key == key && it.applied }
private fun nowSec() = System.currentTimeMillis() / 1000

// ---------------------------------------------------------------- type

/** Group/Channel type (ChatEditTypeActivity). */
@Composable
internal fun GroupTypePage(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, chat: Chat) {
    val scope = rememberCoroutineScope()
    val channel = state.groups.info?.channel == true
    val mayInvite = R.INVITE in state.groups.rights.mine
    var primary by remember { mutableStateOf<InviteLinkInfo?>(null) }
    LaunchedEffect(chat.id) { if (mayInvite) primary = model.primaryInviteLink(chat.id) }
    var publicInfo by remember { mutableStateOf(false) }
    CardGroup(title = if (channel) t("채널 종류", "Channel type") else t("그룹 종류", "Group type")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.Top) {
            RadioButton(true, {})
            Column(Modifier.padding(top = 12.dp)) {
                Text(if (channel) t("비공개 채널", "Private Channel") else t("비공개 그룹", "Private Group"), style = TgText.settingsTitle)
                Text(if (channel) t("비공개 채널은 초대 링크로만 들어올 수 있어요.", "Private channels can only be joined via an invite link.")
                    else t("비공개 그룹은 초대받았거나 초대 링크가 있을 때만 들어올 수 있어요.", "Private groups can only be joined if you were invited or have an invite link."),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
        Row(Modifier.fillMaxWidth().clickable { publicInfo = true }.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.Top) {
            RadioButton(false, { publicInfo = true })
            Column(Modifier.padding(top = 12.dp, bottom = 6.dp)) {
                Text(if (channel) t("공개 채널", "Public Channel") else t("공개 그룹", "Public Group"), style = TgText.settingsTitle)
                Text(if (channel) t("공개 채널은 검색으로 찾을 수 있고 누구나 들어올 수 있어요.", "Public channels can be found in search, anyone can join them.")
                    else t("공개 그룹은 검색으로 찾을 수 있고, 대화 기록을 누구나 보며 누구나 들어올 수 있어요.", "Public groups can be found in search, chat history is available to everyone and anyone can join."),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
    }
    if (mayInvite) {
        CardGroup(title = t("초대 링크", "Invite Link")) { PrimaryLinkBox(model, platform, chat, primary) { primary = it } }
        Caption(if (channel) t("이 링크로 채널에 들어올 수 있어요. 언제든 링크를 취소할 수 있어요.", "People can join your channel by following this link. You can revoke the link any time.")
            else t("이 링크로 그룹에 들어올 수 있어요. 언제든 링크를 취소할 수 있어요.", "People can join your group by following this link. You can revoke the link any time."))
        CardGroup { SettingsRow(t("초대 링크 관리", "Manage Invite Links"), null, Icons.Rounded.Link, TreeColors.TileIndigo, onClick = { nav.push(Route.GroupAdmin(chat.id, "links")) }) }
    }
    // Saving content (ChatEditTypeActivity "SavingContentTitle").
    val restrict = !on(state, "chat.forwarding")
    CardGroup(title = t("내용 저장", "Saving content")) {
        SwitchRow(t("내용 저장 막기", "Restrict saving content"), null, restrict) { v ->
            scope.launch { model.setChatFeature(chat.id, "chat.forwarding", !v); model.setChatFeature(chat.id, "chat.screenshot_block", v) }
        }
    }
    Caption(if (channel) t("구독자가 이 채널의 메시지를 전달하거나 미디어를 저장할 수 없어요.", "Subscribers won't be able to forward messages from this channel or save media files.")
        else t("멤버가 이 그룹의 메시지를 전달하거나 미디어를 저장할 수 없어요.", "Members won't be able to forward messages from this group or save media files."))
    if (publicInfo) AlertDialog(
        onDismissRequest = { publicInfo = false },
        title = { Text(if (channel) t("공개 채널", "Public Channel") else t("공개 그룹", "Public Group")) },
        text = { Text(t("이 대화는 끝단 암호화(MLS)라 공개로 바꿀 수 없어요. 공개 대화는 '공개 공간'으로 따로 만들어요.",
            "This chat is end-to-end encrypted (MLS) and can't become public. Make a public space for public conversations."), color = extra.muted) },
        confirmButton = { TextButton(onClick = { publicInfo = false; nav.push(Route.Public) }) { Text(t("공개 공간", "Public spaces")) } },
        dismissButton = { TextButton(onClick = { publicInfo = false }) { Text(t("닫기", "Close")) } },
    )
}

/** The main link with Copy / Share / QR and Revoke (LinkActionView). */
@Composable
private fun PrimaryLinkBox(model: AppModel, platform: TreePlatform, chat: Chat, link: InviteLinkInfo?, onNew: (InviteLinkInfo?) -> Unit) {
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var revoking by remember { mutableStateOf(false) }
    var qr by remember { mutableStateOf(false) }
    val text = link?.link ?: "…"
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(12.dp)).background(extra.muted.copy(alpha = 0.10f)).padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(text.removePrefix("tree://"), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, t("더보기", "More"), tint = extra.muted) }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text(t("QR 코드 보기", "Get QR code")) }, leadingIcon = { Icon(Icons.Rounded.QrCode, null) }, onClick = { menu = false; qr = true })
                DropdownMenuItem({ Text(t("링크 취소", "Revoke Link"), color = extra.danger) }, leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = extra.danger) }, onClick = { menu = false; revoking = true })
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PillButton(t("링크 복사", "Copy Link"), { link?.link?.let { platform.copy(it); model.notice(t("링크를 복사했어요", "Link copied")) } }, Modifier.weight(1f))
        PillButton(t("링크 공유", "Share Link"), { link?.link?.let { platform.copy(it); model.notice(t("링크를 복사했어요. 보낼 곳에 붙여 넣으세요", "Link copied. Paste it where you want to share it")) } }, Modifier.weight(1f))
    }
    Spacer(Modifier.height(6.dp))
    if (revoking) AlertDialog(
        onDismissRequest = { revoking = false },
        text = { Text(t("이 링크를 취소할까요? 취소하면 아무도 이 링크로 들어올 수 없어요.", "Are you sure you want to revoke this link? Once the link is revoked, no one will be able to join using it.")) },
        confirmButton = { TextButton(onClick = { revoking = false; scope.launch { model.replacePrimaryInviteLink(chat.id)?.let { onNew(it); model.notice(t("이전 링크는 이제 쓸 수 없어요. 새 링크를 만들었어요.", "The previous invite link is now inactive. A new link has been generated.")) } } }) { Text(t("취소하기", "Revoke"), color = extra.danger, fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = { revoking = false }) { Text(t("닫기", "Cancel")) } },
    )
    if (qr && link?.link != null) QrDialog(link.link!!, chat.channel) { qr = false }
}

@Composable
private fun QrDialog(link: String, channel: Boolean, onClose: () -> Unit) {
    val m = remember(link) { app.tree.shared.qr.QrCode.encode(link) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(t("QR 코드로 초대", "Invite by QR Code")) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                m?.let { Box(Modifier.clip(RoundedCornerShape(18.dp)).background(Color.White).padding(12.dp)) { QrView(it, 200.dp) } }
                Spacer(Modifier.height(10.dp))
                Text(if (channel) t("Secretgram 사용자는 누구나 이 코드를 찍어 채널에 들어올 수 있어요.", "Everyone on Secretgram can scan this code to join your channel.")
                    else t("Secretgram 사용자는 누구나 이 코드를 찍어 그룹에 들어올 수 있어요.", "Everyone on Secretgram can scan this code to join your group."),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted, textAlign = TextAlign.Center)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(t("닫기", "Close")) } },
    )
}

// ---------------------------------------------------------------- links

private fun linkStatus(l: InviteLinkInfo): String {
    val now = nowSec()
    val joined = if (l.uses == 0u) t("아직 아무도 안 들어옴", "No one joined yet") else t("${l.uses}명 들어옴", "${l.uses} people joined")
    val tail = when {
        l.revoked -> t("취소됨", "Revoked")
        l.expiresAt <= now -> t("만료됨", "Expired")
        l.uses >= l.maxUses -> t("다 씀", "Used up")
        l.requests > 0u -> t("${l.requests}명 가입 요청", "${l.requests} requested to join")
        l.maxUses < 10_000u -> t("${l.maxUses - l.uses}명 더 들어올 수 있음", "${l.maxUses - l.uses} can join")
        else -> t("${Format.span(l.expiresAt - now)} 남음", "expires in ${Format.span(l.expiresAt - now)}")
    }
    return "$joined · $tail"
}

/** Invite Links (ManageLinksActivity). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun InviteLinksPage(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, chat: Chat) {
    val scope = rememberCoroutineScope()
    var primary by remember { mutableStateOf<InviteLinkInfo?>(null) }
    LaunchedEffect(chat.id) { primary = model.primaryInviteLink(chat.id) }
    var deleting by remember { mutableStateOf(false) }
    val channel = state.groups.info?.channel == true
    CardGroup(title = t("초대 링크", "Invite Link")) { PrimaryLinkBox(model, platform, chat, primary) { primary = it } }
    Caption(if (channel) t("이 링크로 누구나 채널에 들어올 수 있어요. (서버가 링크를 30일까지 지켜요; 끝나면 새로 만들어요.)", "Anyone on Secretgram will be able to join your channel by following this link. (The server keeps a link 30 days at most.)")
        else t("이 링크로 누구나 그룹에 들어올 수 있어요. (서버가 링크를 30일까지 지켜요; 끝나면 새로 만들어요.)", "Anyone on Secretgram will be able to join your group by following this link. (The server keeps a link 30 days at most.)"))
    val links = state.groups.inviteLinks.filter { !it.primary }
    CardGroup(title = t("추가 링크", "Additional links")) {
        SettingsRow(t("새 링크 만들기", "Create a New Link"), null, Icons.Rounded.Add, TreeColors.TileBlue, titleColor = MaterialTheme.colorScheme.primary,
            onClick = { nav.push(Route.GroupAdmin(chat.id, "linkedit:new")) }, trailing = null)
        links.filter { !it.revoked }.forEach { l -> LinkRow(l) { nav.push(Route.GroupAdmin(chat.id, "link:${l.id}")) } }
    }
    Caption(t("이름·기간·사용 횟수가 다른 링크를 만들 수 있어요. 링크는 이 기기에 저장되고, 다른 관리자가 만든 링크는 그 관리자의 기기에만 있어요.",
        "You can create additional invite links that are limited by time or number of users. Links live on the device that made them; other admins' links are on their devices."))
    val revoked = links.filter { it.revoked }
    if (revoked.isNotEmpty()) {
        CardGroup(title = t("취소한 링크", "Revoked Links")) {
            SettingsRow(t("취소한 링크 모두 지우기", "Delete All Revoked Links"), null, Icons.Rounded.Delete, TreeColors.TileRed, titleColor = extra.danger, onClick = { deleting = true }, trailing = null)
            revoked.forEach { l -> LinkRow(l) { nav.push(Route.GroupAdmin(chat.id, "link:${l.id}")) } }
        }
    }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        text = { Text(t("취소한 링크를 모두 지워요.", "This will delete all revoked links.")) },
        confirmButton = { TextButton(onClick = { deleting = false; scope.launch { model.deleteRevokedLinks(chat.id) } }) { Text(t("지우기", "Delete"), color = extra.danger, fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text(t("취소", "Cancel")) } },
    )
}

@Composable
private fun LinkRow(l: InviteLinkInfo, onClick: () -> Unit) {
    val dead = l.revoked || l.expiresAt <= nowSec() || l.uses >= l.maxUses
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(if (dead) extra.muted else if (l.approve) TreeColors.TileOrange else TreeColors.TileBlue), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Link, null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(l.name ?: l.link?.removePrefix("tree://join/")?.take(22) ?: t("초대 링크", "Invite link"), style = TgText.dialogName, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(linkStatus(l), style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Reference LinkEditActivity.java:117-119: 1 hour, 1 day, 1 week; 1, 10, 100; then No limit and Custom. */
private val TIME_STOPS = listOf(3600L to t("1시간", "1 hour"), 86400L to t("1일", "1 day"), 7 * 86400L to t("1주", "1 week"), 30 * 86400L to t("제한 없음", "No limit"))
private val USE_STOPS = listOf(1 to "1", 10 to "10", 100 to "100", 10_000 to t("제한 없음", "No limit"))

/** New Link / Edit link (LinkEditActivity). */
@Composable
internal fun LinkEditPage(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, chat: Chat, id: String) {
    val scope = rememberCoroutineScope()
    val editing = state.groups.inviteLinks.firstOrNull { it.id == id }
    var approve by remember(id) { mutableStateOf(editing?.approve ?: false) }
    var time by remember(id) { mutableStateOf(editing?.let { TIME_STOPS.lastOrNull { s -> it.expiresAt - nowSec() >= s.first - 60 }?.first ?: -1L } ?: 86400L) }
    var customDays by remember { mutableStateOf("") }
    var uses by remember(id) { mutableStateOf(editing?.let { e -> USE_STOPS.firstOrNull { it.first.toUInt() == e.maxUses }?.first ?: -1 } ?: 10_000) }
    var customUses by remember(id) { mutableStateOf(editing?.maxUses?.toString() ?: "") }
    var name by remember(id) { mutableStateOf(editing?.name ?: "") }
    var revoking by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        BackHeader(if (editing == null) t("새 링크", "New Link") else t("링크 편집", "Edit link"), { nav.pop() })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
            CardGroup { SwitchRow(t("새 멤버 승인", "Approve New Members"), null, approve) { approve = it } }
            Caption(t("켜면 관리자가 승인한 뒤에만 들어올 수 있어요.", "Turn this on if you want users to join only after they are approved by an admin."))
            CardGroup(title = t("기간 제한", "Limit by time period")) {
                Chips(TIME_STOPS + (-1L to t("직접", "Custom")), time) { time = it }
                if (time == -1L) OutlinedTextField(customDays, { customDays = it.filter(Char::isDigit).take(2) }, singleLine = true, shape = RoundedCornerShape(14.dp),
                    placeholder = { Text(t("며칠 (30일까지)", "Days (up to 30)")) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp))
            }
            Caption(t("링크가 일정 시간 뒤에 끝나게 할 수 있어요. (서버는 링크를 길어야 30일 지켜요: '제한 없음'도 30일)", "You can make the link expire after a certain time. (The server keeps a link 30 days at most: \"No limit\" is 30 days.)"))
            if (!approve) {
                CardGroup(title = t("사용 횟수 제한", "Limit number of uses")) {
                    Chips(USE_STOPS + (-1 to t("직접", "Custom")), uses) { uses = it }
                    if (uses == -1) OutlinedTextField(customUses, { customUses = it.filter(Char::isDigit).take(5) }, singleLine = true, shape = RoundedCornerShape(14.dp),
                        placeholder = { Text(t("몇 명까지", "Number of users")) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp))
                }
                Caption(t("정한 횟수만큼 쓰이면 링크가 끝나게 할 수 있어요.", "You can make the link expire after it has been used for a certain number of times."))
            }
            CardGroup {
                OutlinedTextField(name, { name = it.take(32) }, singleLine = true, shape = RoundedCornerShape(14.dp), placeholder = { Text(t("링크 이름 (선택)", "Link Name (Optional)")) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp))
            }
            Caption(t("링크 이름은 이 링크를 만든 기기의 관리자만 봐요.", "Only you will see this name (it stays on this device)."))
            Spacer(Modifier.height(8.dp))
            val seconds = if (time == -1L) (customDays.toLongOrNull()?.coerceIn(1, 30) ?: 1) * 86400 else time
            val max = if (approve) 10_000 else if (uses == -1) (customUses.toIntOrNull()?.coerceIn(1, 10_000) ?: 1) else uses
            PillButton(if (editing == null) t("링크 만들기", "Create Link") else t("링크 저장", "Save Link"), {
                scope.launch {
                    if (editing == null) {
                        val link = model.createNamedInviteLink(chat.id, seconds, max, name)
                        if (link != null) {
                            model.state.value.groups.inviteLinks.firstOrNull { it.link == link }?.let { l -> if (approve) model.editInviteLink(chat.id, l.id, name, l.expiresAt, l.maxUses.toInt(), true) }
                            platform.copy(link); model.notice(t("링크를 만들고 복사했어요", "Link created and copied")); nav.pop()
                        }
                    } else {
                        val exp = minOf(editing.expiresAt, nowSec() + seconds).takeIf { time != TIME_STOPS.last().first } ?: editing.expiresAt
                        if (model.editInviteLink(chat.id, editing.id, name, exp, minOf(max, editing.maxUses.toInt()), approve)) nav.pop()
                    }
                }
            }, Modifier.padding(horizontal = 16.dp))
            if (editing != null) {
                Caption(t("기간과 횟수는 줄이기만 할 수 있어요(서버가 처음 정한 한도를 지켜요). 늘리려면 새 링크를 만드세요.", "Limits can only be tightened (the server keeps the limits it registered). Make a new link for more."))
                if (!editing.revoked) CardGroup { SettingsRow(t("링크 취소", "Revoke Link"), titleColor = extra.danger, onClick = { revoking = true }) }
            }
        }
    }
    if (revoking && editing != null) AlertDialog(
        onDismissRequest = { revoking = false },
        text = { Text(t("이 링크를 취소할까요? 취소하면 아무도 이 링크로 들어올 수 없어요.", "Are you sure you want to revoke this link? Once the link is revoked, no one will be able to join using it.")) },
        confirmButton = { TextButton(onClick = { revoking = false; scope.launch { if (model.revokeInviteLink(chat.id, editing.id)) nav.pop() } }) { Text(t("취소하기", "Revoke"), color = extra.danger, fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = { revoking = false }) { Text(t("닫기", "Cancel")) } },
    )
}

@Composable
private fun <T> Chips(items: List<Pair<T, String>>, value: T, onPick: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { (v, l) ->
            val sel = v == value
            Text(l, style = MaterialTheme.typography.labelMedium, maxLines = 1, color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(if (sel) MaterialTheme.colorScheme.primary else extra.muted.copy(alpha = 0.12f)).clickable { onPick(v) }.padding(horizontal = 9.dp, vertical = 6.dp))
        }
    }
}

/** One link (InviteLinkBottomSheet): copy, QR, joined people, requests, edit, revoke. */
@Composable
internal fun LinkSheetPage(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, chat: Chat, id: String) {
    val l = state.groups.inviteLinks.firstOrNull { it.id == id } ?: run { Caption(t("링크가 없어요", "No such link")); return }
    var qr by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        BackHeader(l.name ?: t("초대 링크", "Invite Link"), { nav.pop() }) {
            if (!l.revoked) TextButton(onClick = { nav.push(Route.GroupAdmin(chat.id, "linkedit:${l.id}")) }) { Text(t("편집", "Edit")) }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
            CardGroup {
                Text(l.link?.removePrefix("tree://") ?: "", maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).clip(RoundedCornerShape(12.dp)).background(extra.muted.copy(alpha = 0.10f)).padding(12.dp))
                if (!l.revoked) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton(t("링크 복사", "Copy Link"), { l.link?.let { platform.copy(it); model.notice(t("링크를 복사했어요", "Link copied")) } }, Modifier.weight(1f))
                    PillButton(t("QR 코드", "QR code"), { qr = true }, Modifier.weight(1f), icon = Icons.Rounded.QrCode)
                }
                Text(linkStatus(l), style = MaterialTheme.typography.bodySmall, color = extra.muted, modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
            }
            CardGroup(title = if (l.uses == 0u) t("아직 아무도 안 들어옴", "No one joined yet") else t("${l.uses}명 들어옴", "${l.uses} people joined")) {
                l.joined.asReversed().forEach { j ->
                    val known = state.contacts.firstOrNull { it.account == j.account }?.name ?: (j.account.take(10) + "…")
                    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(known, j.account, 38.dp); Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(known, style = TgText.dialogName)
                            Text(Format.listTime(j.at), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                        }
                    }
                }
            }
            if (l.requests > 0u) CardGroup {
                SettingsRow(t("${l.requests}명 가입 요청", "${l.requests} requested to join"), onClick = { nav.pop() })
            }
            CardGroup(title = t("링크를 만든 사람", "Link created by")) {
                SettingsRow(t("나", "You"), Format.listTime(l.createdAt))
            }
        }
    }
    if (qr && l.link != null) QrDialog(l.link!!, chat.channel) { qr = false }
}

// ---------------------------------------------------------------- look

/** Appearance (GroupColorActivity / ChannelColorActivity), without boost levels. */
@Composable
internal fun GroupLookPage(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, chat: Chat) {
    val scope = rememberCoroutineScope()
    val look = state.groups.rights.look ?: uniffi.tree_ffi.GroupLook(null, null, null, null, null, false)
    var picking by remember { mutableStateOf<String?>(null) }
    val nameColor = look.nameColor?.toInt()?.let { extra.names.getOrNull(it) } ?: MaterialTheme.colorScheme.onSurface
    val cover = look.profileColor?.toInt()?.let { extra.names.getOrNull(it) }
    val media = model.rich.state.collectAsState().value
    val channel = chat.channel
    val set = { l: uniffi.tree_ffi.GroupLook -> scope.launch { model.setGroupLook(chat.id, l) }; Unit }
    @Composable
    fun ProfilePreview() {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(22.dp)).background(cover ?: extra.card).padding(vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Box {
                Avatar(chat.title, chat.id, 78.dp, image = rememberPhoto(platform, chat.id, media.chatPhotos[chat.id]?.bytes, 256))
                look.profileEmoji?.let { Text(it, fontSize = 22.sp, modifier = Modifier.align(Alignment.TopEnd)) }
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(chat.title, style = MaterialTheme.typography.titleLarge, color = if (cover != null) Color.White else MaterialTheme.colorScheme.onSurface)
                look.statusEmoji?.let { Text(" $it", fontSize = 18.sp) }
            }
        }
    }
    @Composable
    fun ProfileRows() {
        CardGroup {
            ColorDots(look.profileColor?.toInt()) { set(look.copy(profileColor = it?.toUByte())) }
            RowDivider(18.dp)
            SettingsRow(t("프로필 로고", "Profile Logo"), look.profileEmoji ?: t("없음", "None"), onClick = { picking = "profile" })
            if (look.profileColor != null || look.profileEmoji != null) {
                RowDivider(18.dp)
                SettingsRow(t("프로필 색 초기화", "Reset Profile Color"), titleColor = MaterialTheme.colorScheme.primary, onClick = { set(look.copy(profileColor = null, profileEmoji = null)) })
            }
        }
        Caption(if (channel) t("채널 프로필의 색과 로고를 골라요.", "Choose a color and a logo for the channel's profile.") else t("그룹 프로필의 색과 로고를 골라요.", "Choose a color and a logo for the group's profile."))
    }
    @Composable
    fun StatusRow() {
        CardGroup { SettingsRow(if (channel) t("채널 이모지 상태", "Channel Emoji Status") else t("그룹 이모지 상태", "Group Emoji Status"), look.statusEmoji ?: t("없음", "None"), onClick = { picking = "status" }) }
        Caption(if (channel) t("채널 이름 옆에 보일 상태를 골라요.", "Choose a status that will be shown next to the channel's name.") else t("그룹 이름 옆에 보일 상태를 골라요.", "Choose a status that will be shown next to the group's name."))
    }
    if (channel) {
        // ChannelColorActivity.updateRows: messages preview, reply colour, reply logo, then the profile.
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(22.dp)).background(extra.card).padding(16.dp)) {
            Row(Modifier.clip(RoundedCornerShape(10.dp)).background(nameColor.copy(alpha = 0.14f)).padding(end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(3.dp).height(38.dp).background(nameColor))
                Column(Modifier.padding(start = 8.dp, top = 4.dp, bottom = 4.dp)) {
                    Text(chat.title, color = nameColor, style = TgText.messageSmall)
                    Text(t("답장은 이렇게 보여요", "Replies look like this"), style = MaterialTheme.typography.bodySmall)
                }
                look.replyEmoji?.let { Text(" $it", fontSize = 16.sp) }
            }
        }
        CardGroup {
            ColorDots(look.nameColor?.toInt()) { set(look.copy(nameColor = it?.toUByte())) }
            RowDivider(18.dp)
            SettingsRow(t("답장 로고", "Reply Logo"), look.replyEmoji ?: t("없음", "None"), onClick = { picking = "reply" })
        }
        Caption(t("채널 이름, 보내는 링크, 메시지에 단 답장의 색을 골라요.", "Choose a color for the name of your channel, the links it sends, and replies to its messages."))
        ProfilePreview()
        ProfileRows()
        StatusRow()
    } else {
        // GroupColorActivity.updateRows: profile preview, colour, logo, emoji status.
        ProfilePreview()
        ProfileRows()
        StatusRow()
    }
    Caption(t("기준 앱은 이 모양을 부스트 수준으로 잠그지만 Secretgram은 잠그지 않아요(부스트는 유료라 만들지 않음). 그룹 이모지 팩·스티커 팩·배경은 아직 없어요.",
        "The reference locks these behind boost levels; Secretgram does not (boosts are paid, not built). Group emoji and sticker packs and the wallpaper are not built yet."))
    picking?.let { which ->
        AlertDialog(
            onDismissRequest = { picking = null },
            title = { Text(when (which) { "reply" -> t("답장 로고", "Reply Logo"); "profile" -> t("프로필 로고", "Profile Logo"); else -> t("이모지 상태", "Emoji Status") }) },
            text = {
                EmojiGrid(Modifier.fillMaxWidth().height(300.dp)) { e ->
                    picking = null
                    set(when (which) { "reply" -> look.copy(replyEmoji = e); "profile" -> look.copy(profileEmoji = e); else -> look.copy(statusEmoji = e) })
                }
            },
            confirmButton = { TextButton(onClick = {
                picking = null
                set(when (which) { "reply" -> look.copy(replyEmoji = null); "profile" -> look.copy(profileEmoji = null); else -> look.copy(statusEmoji = null) })
            }) { Text(t("없애기", "Remove")) } },
            dismissButton = { TextButton(onClick = { picking = null }) { Text(t("취소", "Cancel")) } },
        )
    }
}

@Composable
private fun ColorDots(selected: Int?, onPick: (Int?) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(extra.muted.copy(alpha = 0.15f)).clickable { onPick(null) }, contentAlignment = Alignment.Center) {
            if (selected == null) Icon(Icons.Rounded.Check, null, modifier = Modifier.size(18.dp)) else Icon(Icons.Rounded.Close, null, tint = extra.muted, modifier = Modifier.size(16.dp))
        }
        extra.names.forEachIndexed { i, c ->
            Box(Modifier.size(36.dp).clip(CircleShape).background(c).clickable { onPick(i) }, contentAlignment = Alignment.Center) {
                if (selected == i) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
    }
}

// ---------------------------------------------------------------- topics

internal fun topicColor(c: UInt): Color = Color(0xFF000000 or c.toLong())

/** A topic's icon: its emoji, or a coloured bubble with the first letter (ForumBubbleDrawable). */
@Composable
internal fun TopicIcon(name: String, color: UInt, icon: String?, size: androidx.compose.ui.unit.Dp = 36.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(if (icon == null) topicColor(color) else Color.Transparent), contentAlignment = Alignment.Center) {
        if (icon != null) Text(icon, fontSize = (size.value * 0.62f).sp)
        else Text(name.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Medium, fontSize = (size.value * 0.42f).sp)
    }
}

/** Topics (TopicsFragment): General, pinned first, menus on long press. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TopicsPage(model: AppModel, nav: TreeNav, state: UiState, chat: Chat) {
    val scope = rememberCoroutineScope()
    val g = state.groups
    val last by produceState(emptyMap<String, uniffi.tree_ffi.Message>(), g.topics) { value = model.topicLast(chat.id) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<uniffi.tree_ffi.TopicInfo?>(null) }
    val open = { id: String? -> scope.launch { model.openTopic(id); nav.pop(); if (nav.top !is Route.Chat) nav.push(Route.Chat(chat.id)) }; Unit }
    Column(Modifier.fillMaxWidth()) {
        BackHeader(t("주제", "Topics"), { nav.pop() }) {
            var menu by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, t("더보기", "More")) }
                DropdownMenu(menu, { menu = false }) {
                    if (g.mayCreateTopics) DropdownMenuItem({ Text(t("주제 만들기", "Create topic")) }, onClick = { menu = false; nav.push(Route.GroupAdmin(chat.id, "topic:new")) })
                    DropdownMenuItem({ Text(t("메시지로 보기", "View as messages")) }, onClick = { menu = false; open(null) })
                }
            }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
            if (g.topics.isEmpty()) {
                EmptyState(Icons.Rounded.Tag, t("아직 주제가 없어요", "No topics here yet"), t("아래 단추를 눌러 첫 주제를 시작하세요.", "Tap the button below to start your first topic.")) {
                    if (g.mayCreateTopics) PillButton(t("주제 만들기", "Create topic"), { nav.push(Route.GroupAdmin(chat.id, "topic:new")) }, Modifier.padding(horizontal = 40.dp))
                }
            }
            CardGroup {
                if (!g.rights.generalHidden || g.mayManageTopics) TopicRow(t("일반", "General"), 0x8E8E93u, "#", last[""]?.let { Format.preview(it) }, 0u, closed = false, pinned = false,
                    hidden = g.rights.generalHidden, onClick = { open(null) }, onLong = { if (g.mayManageTopics) menuFor = "general" })
                g.topics.filter { !it.closed || g.mayManageTopics || it.createdBy == model.session?.memberId() }.forEach { tp ->
                    Box {
                        TopicRow(tp.name.ifBlank { tp.id }, tp.color, tp.icon, last[tp.id]?.let { Format.preview(it) }, tp.unread, tp.closed, tp.pinned, false,
                            onClick = { open(tp.id) }, onLong = { menuFor = tp.id })
                        DropdownMenu(menuFor == tp.id, { menuFor = null }) {
                            val manager = g.mayManageTopics
                            val creator = tp.createdBy == model.session?.memberId()
                            if (manager) DropdownMenuItem({ Text(if (tp.pinned) t("고정 해제", "Unpin") else t("고정", "Pin")) }, leadingIcon = { Icon(Icons.Rounded.PushPin, null) },
                                onClick = { menuFor = null; scope.launch { model.pinTopic(chat.id, tp.id, !tp.pinned) } })
                            if (tp.unread > 0u) DropdownMenuItem({ Text(t("읽음으로 표시", "Mark as read")) }, onClick = { menuFor = null; scope.launch { model.markTopicRead(chat.id, tp.id) } })
                            if (manager || creator) {
                                DropdownMenuItem({ Text(t("주제 편집", "Edit topic")) }, onClick = { menuFor = null; nav.push(Route.GroupAdmin(chat.id, "topic:${tp.id}")) })
                                DropdownMenuItem({ Text(if (tp.closed) t("주제 다시 열기", "Reopen topic") else t("주제 닫기", "Close topic")) }, leadingIcon = { Icon(Icons.Rounded.Lock, null) },
                                    onClick = { menuFor = null; scope.launch { model.closeTopic(chat.id, tp.id, !tp.closed) } })
                            }
                            if (manager) DropdownMenuItem({ Text(t("주제 삭제", "Delete topic"), color = extra.danger) }, leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = extra.danger) },
                                onClick = { menuFor = null; deleting = tp })
                        }
                    }
                }
            }
            DropdownMenu(menuFor == "general", { menuFor = null }) {
                DropdownMenuItem({ Text(if (g.rights.generalHidden) t("보이기", "Show") else t("숨기기", "Hide")) },
                    onClick = { menuFor = null; scope.launch { model.hideGeneralTopic(chat.id, !g.rights.generalHidden) } })
            }
        }
    }
    deleting?.let { tp ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(t("주제 삭제", "Delete topic")) },
            text = { Text(t("'${tp.name}' 주제를 삭제할까요? 모든 멤버에게서 메시지도 지워져요.", "Are you sure you want delete ${tp.name}? Its messages go for every member."), color = extra.muted) },
            confirmButton = { TextButton(onClick = { deleting = null; scope.launch { model.deleteTopic(chat.id, tp.id) } }) { Text(t("삭제", "Delete"), color = extra.danger, fontWeight = FontWeight.Medium) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(t("취소", "Cancel")) } },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TopicRow(name: String, color: UInt, icon: String?, preview: String?, unread: UInt, closed: Boolean, pinned: Boolean, hidden: Boolean, onClick: () -> Unit, onLong: () -> Unit) {
    Row(Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLong).padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon == "#") Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) { Text("#", fontSize = 26.sp, color = extra.muted) }
        else TopicIcon(name, color, icon)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = TgText.dialogName, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (closed) Icon(Icons.Rounded.Lock, t("닫힘", "Closed"), tint = extra.muted, modifier = Modifier.padding(start = 4.dp).size(14.dp))
                if (hidden) Text(t("  숨김", "  hidden"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
            Text(preview ?: t("메시지 없음", "No messages"), style = TgText.dialogMessage, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (pinned) Icon(Icons.Rounded.PushPin, t("고정됨", "Pinned"), tint = extra.muted, modifier = Modifier.size(16.dp))
        if (unread > 0u) { Spacer(Modifier.width(6.dp)); CountBadge(unread.toInt(), false) }
    }
}

/** New Topic / Edit topic (TopicCreateFragment): title and icon (colour bubble or emoji). */
@Composable
internal fun TopicEditPage(model: AppModel, nav: TreeNav, state: UiState, chat: Chat, id: String) {
    val scope = rememberCoroutineScope()
    val editing = state.groups.topics.firstOrNull { it.id == id }
    val colors = remember { topicColors() }
    var name by remember(id) { mutableStateOf(editing?.name ?: "") }
    var color by remember(id) { mutableStateOf(editing?.color ?: colors[(Math.random() * colors.size).toInt().coerceIn(0, colors.size - 1)]) }
    var icon by remember(id) { mutableStateOf(editing?.icon) }
    Column(Modifier.fillMaxWidth()) {
        BackHeader(if (editing == null) t("새 주제", "New Topic") else t("주제 편집", "Edit topic"), { nav.pop() }) {
            TextButton(onClick = {
                scope.launch {
                    val ok = if (editing == null) model.createTopicWith(chat.id, name, color, icon)?.also { model.openTopic(it) } != null
                    else model.editTopic(chat.id, editing.id, name, color, icon)
                    if (ok) nav.pop()
                }
            }, enabled = name.isNotBlank()) { Text(if (editing == null) t("만들기", "Create") else t("완료", "Done"), fontWeight = FontWeight.Medium) }
        }
        CardGroup(title = t("주제 이름과 아이콘을 골라요", "Choose topic title and icon")) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                // Tapping the bubble moves to the next colour (TopicCreateFragment.java:434).
                Box(Modifier.clip(CircleShape).clickable { icon = null; color = colors[(colors.indexOf(color) + 1) % colors.size] }) { TopicIcon(name.ifBlank { "?" }, color, icon, 44.dp) }
                Spacer(Modifier.width(12.dp))
                OutlinedTextField(name, { name = it.take(64) }, singleLine = true, shape = RoundedCornerShape(14.dp), placeholder = { Text(t("무엇을 이야기할까요?", "What do you want to discuss?")) }, modifier = Modifier.weight(1f))
            }
        }
        CardGroup {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                colors.forEach { c ->
                    Box(Modifier.size(32.dp).clip(CircleShape).background(topicColor(c)).clickable { color = c; icon = null }, contentAlignment = Alignment.Center) {
                        if (icon == null && c == color) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
                    }
                }
            }
            EmojiGrid(Modifier.fillMaxWidth().height(260.dp)) { e -> icon = e }
        }
    }
}

// ---------------------------------------------------------------- broadcast group

/** Broadcast Groups (GigagroupConvertAlert) and its "Are you sure?". */
@Composable
internal fun BroadcastConvertPage(model: AppModel, nav: TreeNav, chat: Chat) {
    val scope = rememberCoroutineScope()
    var sure by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(96.dp).clip(CircleShape).background(TreeColors.TileOrange), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Campaign, null, tint = Color.White, modifier = Modifier.size(52.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text(t("방송 그룹", "Broadcast Groups"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(14.dp))
        listOf(
            t("멤버 수에 제한이 없어요.", "No limit on the number of members."),
            t("관리자만 메시지를 보낼 수 있어요.", "Only admins can send messages."),
            t("일반 그룹으로 되돌릴 수 없어요.", "Can't be turned back into a regular group."),
        ).forEach { line ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
                Text("•", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(end = 10.dp)); Text(line, style = MaterialTheme.typography.bodyLarge)
            }
        }
        Caption(t("Secretgram의 그룹은 모두 끝단 암호화(MLS) 그룹이라 기기 수가 많아지면 느려져요. '제한 없음'은 기준 앱의 문구예요.", "Every Secretgram group is end-to-end encrypted (MLS) and slows down with very many devices; \"no limit\" is the reference's wording."))
        Spacer(Modifier.height(16.dp))
        PillButton(t("방송 그룹으로 바꾸기", "Convert to Broadcast Group"), { sure = true })
        TextButton(onClick = { nav.pop() }) { Text(t("일반 그룹으로 두기", "Leave as regular group")) }
    }
    if (sure) AlertDialog(
        onDismissRequest = { sure = false },
        title = { Text(t("정말 바꿀까요?", "Are you sure?")) },
        text = { Text(t("관리자가 아닌 멤버는 이 그룹에 메시지를 보낼 권리를 되돌릴 수 없게 잃어요.\n\n이 동작은 되돌릴 수 없어요.", "Regular members of the group (non-admins) will irrevocably lose their right to post messages in the group.\n\nThis action can't be undone."), color = extra.muted) },
        confirmButton = { TextButton(onClick = { sure = false; scope.launch { if (model.makeBroadcast(chat.id)) { model.notice(t("이제 관리자만 이 그룹에 메시지를 보내요.", "Only admins can send messages in this group.")); nav.pop() } } }) { Text(t("바꾸기", "CONVERT"), color = extra.danger, fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = { sure = false }) { Text(t("취소", "Cancel")) } },
    )
}

/** Group photo row for the edit page: set, change or remove (ChatSetPhotoOrVideo). */
@Composable
internal fun GroupPhotoRow(model: AppModel, platform: TreePlatform, chat: Chat, enabled: Boolean) {
    val scope = rememberCoroutineScope()
    val has = state(model).groups.rights.look?.hasPhoto == true
    SettingsRow(if (has) t("새 사진 정하기", "Set New Photo") else t("사진 정하기", "Set Photo or Video"), null, Icons.Rounded.AddAPhoto, TreeColors.TileBlue,
        titleColor = MaterialTheme.colorScheme.primary, onClick = if (enabled) ({ platform.pickImage { bytes, _ -> scope.launch { model.setGroupPhoto(chat.id, bytes) } } }) else null, trailing = null)
    if (has && enabled) {
        RowDivider(62.dp)
        SettingsRow(t("사진 지우기", "Remove Photo"), null, Icons.Rounded.Delete, TreeColors.TileRed, titleColor = extra.danger,
            onClick = { scope.launch { model.setGroupPhoto(chat.id, null) } }, trailing = null)
    }
}

@Composable
private fun state(model: AppModel) = model.state.collectAsState().value
