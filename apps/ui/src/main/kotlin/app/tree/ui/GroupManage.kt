package app.tree.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.AddReaction
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WavingHand
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tree.shared.AppModel
import app.tree.shared.Chat
import app.tree.shared.UiState
import app.tree.shared.ban
import app.tree.shared.createNamedInviteLink
import app.tree.shared.dissolveGroup
import app.tree.shared.makeAdmin
import app.tree.shared.makeBroadcast
import app.tree.shared.revokeInviteLink
import app.tree.shared.setAllowedReactions
import app.tree.shared.setGroupAbout
import app.tree.shared.setHideMembers
import app.tree.shared.setWelcome
import app.tree.shared.transferOwnership
import app.tree.shared.unban
import kotlinx.coroutines.launch

/*
 * Group and channel management in the reference order (ChatEditActivity):
 * the edit page, then Permissions (ChatUsersActivity), Administrators,
 * Removed Users, Reactions (ChatReactionsEditActivity), Invite Links
 * (ManageLinksActivity). Pages of Route.GroupAdmin.
 */

internal val MANAGE_PAGES = setOf("edit", "permissions", "admins", "banned", "reactions", "links")

@Composable
internal fun GroupManageScreen(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, chat: Chat, page: String) {
    val info = state.groups.info
    val channel = info?.channel == true
    val title = when (page) {
        "edit" -> t("편집", "Edit")
        "permissions" -> t("권한", "Permissions")
        "admins" -> t("관리자", "Administrators")
        "banned" -> t("내보낸 사람", "Removed Users")
        "reactions" -> t("반응", "Reactions")
        else -> t("초대 링크", "Invite Links")
    }
    var saveEdit by remember { mutableStateOf<(() -> Unit)?>(null) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        BackHeader(title, { nav.pop() }) {
            saveEdit?.let { s -> IconButton(onClick = s) { Icon(Icons.Rounded.Check, t("저장", "Save"), tint = MaterialTheme.colorScheme.primary) } }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
            when (page) {
                "edit" -> EditPage(model, nav, state, chat, channel) { saveEdit = it }
                "permissions" -> PermissionsPage(model, state, chat)
                "admins" -> AdminsPage(model, state, chat)
                "banned" -> BannedPage(model, state, chat)
                "reactions" -> ReactionsPage(model, state, chat)
                else -> LinksPage(model, platform, state, chat)
            }
        }
    }
}

private fun on(state: UiState, key: String) = state.chatFeatures.any { it.key == key && it.applied }

@Composable
private fun EditPage(model: AppModel, nav: TreeNav, state: UiState, chat: Chat, channel: Boolean, setSave: ((() -> Unit)?) -> Unit) {
    val scope = rememberCoroutineScope()
    val info = state.groups.info
    var name by remember(info?.name) { mutableStateOf(info?.name ?: chat.title) }
    var about by remember(info?.about) { mutableStateOf(info?.about ?: "") }
    val me = model.session?.memberId()
    val owner = info?.owner == null || info.owner == me
    val changed = name.trim() != (info?.name ?: chat.title) || about.trim() != (info?.about ?: "")
    setSave(if (changed) ({ scope.launch { model.renameGroup(chat.id, name.trim()); model.setGroupAbout(chat.id, about) } }) else null)
    var deleting by remember { mutableStateOf(false) }
    var historyMenu by remember { mutableStateOf(false) }
    var welcoming by remember { mutableStateOf(false) }
    if (welcoming) {
        var text by remember { mutableStateOf(state.groups.welcome ?: "") }
        AlertDialog(
            onDismissRequest = { welcoming = false },
            title = { Text(t("환영 메시지", "Welcome Message")) },
            text = { OutlinedTextField(text, { text = it.take(500) }, placeholder = { Text(t("새로 온 사람에게 보여줄 말", "Shown to new members")) }, shape = RoundedCornerShape(14.dp), minLines = 3) },
            confirmButton = { TextButton(onClick = { welcoming = false; scope.launch { model.setWelcome(chat.id, text) } }) { Text(t("저장", "Save"), fontWeight = FontWeight.Medium) } },
            dismissButton = { TextButton(onClick = { welcoming = false }) { Text(t("취소", "Cancel")) } },
        )
    }

    // 1–3: photo, name, description.
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(name.ifBlank { chat.title }, chat.id, 64.dp)
        Spacer(Modifier.width(14.dp))
        OutlinedTextField(name, { name = it.take(128) }, placeholder = { Text(if (channel) t("채널 이름", "Channel name") else t("그룹 이름", "Group name")) }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f))
    }
    OutlinedTextField(about, { about = it.take(255) }, placeholder = { Text(t("설명 (선택)", "Description (optional)")) }, minLines = 2, shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
    Text("${about.length}/255", style = MaterialTheme.typography.bodySmall, color = extra.muted, modifier = Modifier.padding(start = 20.dp, top = 4.dp))

    CardGroup {
        // 4: type. A private group is end-to-end encrypted; public spaces are made apart (Spaces).
        SettingsRow(if (channel) t("채널 종류", "Channel Type") else t("그룹 종류", "Group Type"), if (channel) t("비공개 채널", "Private Channel") else t("비공개 그룹", "Private Group"),
            Icons.Rounded.Lock, TreeColors.TileBlue, onClick = null)
        RowDivider(62.dp)
        // 9: history for new members.
        if (!channel) {
            val share = on(state, "chat.history_share")
            SettingsRow(t("대화 기록", "Chat History"), if (share) t("보임", "Visible") else t("숨김", "Hidden"), Icons.Rounded.History, TreeColors.TileOrange, onClick = { historyMenu = true })
            RowDivider(62.dp)
        }
        // 10: sign messages (channels).
        if (channel) {
            SwitchRow(t("서명 남기기", "Sign Messages"), null, on(state, "channel.signatures"), Icons.Rounded.Key, TreeColors.TileViolet) { v -> scope.launch { model.setChatFeature(chat.id, "channel.signatures", v) } }
            RowDivider(62.dp)
        }
        // 11: topics (groups).
        if (!channel) {
            SwitchRow(t("주제", "Topics"), t("그룹 대화를 주제별로 나눠요", "Split the group into topics"), on(state, "chat.topics"), Icons.Rounded.Forum, TreeColors.TileGreen) { v -> scope.launch { model.setChatFeature(chat.id, "chat.topics", v) } }
            RowDivider(62.dp)
        }
        // 12: reactions.
        val reactions = when {
            !on(state, "chat.reactions") -> t("없음", "No reactions")
            state.groups.info?.reactions != null -> t("${state.groups.info?.reactions?.size}개", "${state.groups.info?.reactions?.size}")
            else -> t("모두", "All")
        }
        SettingsRow(t("반응", "Reactions"), reactions, Icons.Rounded.AddReaction, TreeColors.TileRed, onClick = { nav.push(Route.GroupAdmin(chat.id, "reactions")) })
        RowDivider(62.dp)
        // 13: welcome (ours keeps it here, as the reference's Welcome Message).
        SettingsRow(t("환영 메시지", "Welcome Message"), state.groups.welcome ?: t("없음", "None"), Icons.Rounded.WavingHand, TreeColors.TileAmber, onClick = { welcoming = true })
    }
    CardGroup {
        // 14–19.
        if (!channel) {
            SettingsRow(t("권한", "Permissions"), null, Icons.Rounded.Key, TreeColors.TileGreen, onClick = { nav.push(Route.GroupAdmin(chat.id, "permissions")) })
            RowDivider(62.dp)
        }
        SettingsRow(t("초대 링크", "Invite Links"), state.groups.inviteLinks.size.takeIf { it > 0 }?.toString(), Icons.Rounded.Link, TreeColors.TileIndigo, onClick = { nav.push(Route.GroupAdmin(chat.id, "links")) })
        RowDivider(62.dp)
        SettingsRow(t("관리자", "Administrators"), info?.admins?.size?.toString(), Icons.Rounded.AdminPanelSettings, TreeColors.TileSky, onClick = { nav.push(Route.GroupAdmin(chat.id, "admins")) })
        RowDivider(62.dp)
        SettingsRow(if (channel) t("구독자", "Subscribers") else t("멤버", "Members"), state.members.size.toString(), Icons.Rounded.Group, TreeColors.TileBlue, onClick = { nav.push(Route.ChatInfo(chat.id)) })
        RowDivider(62.dp)
        SettingsRow(t("내보낸 사람", "Removed Users"), info?.banned?.size?.takeIf { it > 0 }?.toString(), Icons.Rounded.Block, TreeColors.TileRed, onClick = { nav.push(Route.GroupAdmin(chat.id, "banned")) })
        if (on(state, "chat.admin_log")) {
            RowDivider(62.dp)
            SettingsRow(t("최근 활동", "Recent Actions"), null, Icons.Rounded.History, TreeColors.TileGrey, onClick = { nav.push(Route.GroupAdmin(chat.id, "log")) })
        }
    }
    // 24: delete (owner).
    if (owner) CardGroup {
        SettingsRow(if (channel) t("채널 삭제", "Delete Channel") else t("그룹 삭제하고 나가기", "Delete and Leave Group"), null, titleColor = extra.danger, onClick = { deleting = true }, trailing = null)
    }
    if (historyMenu) AlertDialog(
        onDismissRequest = { historyMenu = false },
        title = { Text(t("새 멤버에게 대화 기록", "Chat history for new members")) },
        text = {
            Column {
                listOf(true to t("보임", "Visible"), false to t("숨김", "Hidden")).forEach { (v, l) ->
                    Row(Modifier.fillMaxWidth().clickable { historyMenu = false; scope.launch { model.setChatFeature(chat.id, "chat.history_share", v) } }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(on(state, "chat.history_share") == v, { historyMenu = false; scope.launch { model.setChatFeature(chat.id, "chat.history_share", v) } })
                        Text(l)
                    }
                }
                Text(t("보임: 새 멤버에게 최근 메시지를 기기끼리 암호화해 보내요.", "Visible: new members get recent messages, encrypted device to device."), style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { historyMenu = false }) { Text(t("닫기", "Close")) } },
    )
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text(if (channel) t("채널을 삭제할까요?", "Delete channel?") else t("그룹을 삭제할까요?", "Delete group?")) },
        text = { Text(t("모든 멤버에게서 사라지고 되돌릴 수 없어요.", "It disappears for every member. This can't be undone."), color = extra.muted) },
        confirmButton = { TextButton(onClick = { deleting = false; scope.launch { if (model.dissolveGroup(chat.id)) nav.home() } }) { Text(t("삭제", "Delete"), color = extra.danger, fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text(t("취소", "Cancel")) } },
    )
}

/** Reference slow mode stops: Off, 10s, 30s, 1m, 5m, 15m, 1h. */
private val SLOW = listOf(null to t("끔", "Off"), "10s" to t("10초", "10s"), "30s" to t("30초", "30s"), "1m" to t("1분", "1m"), "5m" to t("5분", "5m"), "15m" to t("15분", "15m"), "1h" to t("1시간", "1h"))

@Composable
private fun PermissionsPage(model: AppModel, state: UiState, chat: Chat) {
    val scope = rememberCoroutineScope()
    val info = state.groups.info
    var converting by remember { mutableStateOf(false) }
    val set = { key: String, v: Boolean -> scope.launch { model.setChatFeature(chat.id, key, v) }; Unit }
    CardGroup(title = t("멤버가 할 수 있는 일", "What can members of this group do?")) {
        SwitchRow(t("메시지 보내기", "Send Messages"), if (info?.broadcast == true) t("방송 그룹: 관리자만 보내요", "Broadcast group: admins only") else null, info?.broadcast != true,
            locked = if (info?.broadcast == true) t("방송 그룹은 되돌릴 수 없어요", "A broadcast group can't go back") else null) { if (!it) converting = true }
        listOf(
            "chat.media" to t("미디어 보내기", "Send Media"),
            "chat.voice" to t("음성 메시지", "Voice"),
            "chat.video_notes" to t("영상 메시지", "Video Messages"),
            "chat.stickers" to t("스티커", "Stickers"),
            "chat.gifs" to t("GIF", "GIFs"),
            "chat.polls" to t("투표", "Polls"),
            "chat.reactions" to t("반응 보내기", "Send Reactions"),
            "chat.member_adds" to t("멤버 추가", "Add Users"),
            "chat.pins" to t("메시지 고정", "Pin Messages"),
        ).forEach { (k, l) -> SwitchRow(l, null, on(state, k)) { v -> set(k, v) } }
    }
    // Slow mode (reference: a stepped bar under the switches).
    val slow = state.chatFeatures.firstOrNull { it.key == "chat.slow_mode" }?.let { if (it.applied) it.option ?: "30s" else null }
    CardGroup(title = t("느린 모드", "Slow Mode")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            SLOW.forEach { (opt, label) ->
                val sel = slow == opt
                Text(label, style = MaterialTheme.typography.labelMedium, color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(if (sel) MaterialTheme.colorScheme.primary else extra.muted.copy(alpha = 0.12f))
                        .clickable { scope.launch { model.setChatFeature(chat.id, "chat.slow_mode", opt != null, opt) } }.padding(horizontal = 8.dp, vertical = 6.dp))
            }
        }
    }
    Caption(if (slow == null) t("멤버가 다음 메시지를 보내기 전에 기다릴 시간을 정해요.", "Choose how long each member must wait before sending their next message.")
        else t("멤버는 ${SLOW.first { it.first == slow }.second}마다 한 번 보낼 수 있어요.", "Members will be able to send only one message per ${SLOW.first { it.first == slow }.second}."))
    CardGroup {
        SwitchRow(t("멤버 숨기기", "Hide Members"), null, info?.hideMembers == true, Icons.Rounded.Visibility, TreeColors.TileViolet) { v -> scope.launch { model.setHideMembers(chat.id, v) } }
    }
    Caption(t("켜면 멤버 목록을 숨겨요. 관리자는 계속 보여요. (앱에서 숨기는 것이고, 멤버의 기기는 MLS 멤버를 알아요.)", "Switch on to hide the list of members in this group. Admins will remain visible. (The apps hide it; members' devices still know the MLS members.)"))
    if (info?.broadcast != true) CardGroup {
        SettingsRow(t("방송 그룹으로 바꾸기", "Convert to Broadcast Group"), null, Icons.Rounded.Campaign, TreeColors.TileOrange, onClick = { converting = true }, trailing = null)
    }
    if (converting) AlertDialog(
        onDismissRequest = { converting = false },
        title = { Text(t("방송 그룹", "Broadcast Groups")) },
        text = { Text(t("관리자만 메시지를 보낼 수 있게 돼요. 되돌릴 수 없어요.", "Only admins will be able to send messages. This can't be undone."), color = extra.muted) },
        confirmButton = { TextButton(onClick = { converting = false; scope.launch { model.makeBroadcast(chat.id) } }) { Text(t("바꾸기", "Convert"), color = extra.danger, fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = { converting = false }) { Text(t("일반 그룹으로 두기", "Leave as regular group")) } },
    )
}

@Composable
private fun AdminsPage(model: AppModel, state: UiState, chat: Chat) {
    val scope = rememberCoroutineScope()
    val info = state.groups.info ?: return
    val me = model.session?.memberId()
    var adding by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<uniffi.tree_ffi.Member?>(null) }
    val name = { id: String -> if (id == me) t("나", "You") else state.names[id] ?: state.members.firstOrNull { it.id == id }?.name ?: id.take(6) }
    CardGroup {
        SettingsRow(t("관리자 추가", "Add Admin"), null, Icons.Rounded.PersonAdd, TreeColors.TileBlue, onClick = { adding = true }, trailing = null)
    }
    CardGroup {
        info.admins.filter { a -> state.members.any { it.id == a } || a == me }.forEach { a ->
            Row(Modifier.fillMaxWidth().clickable { picked = state.members.firstOrNull { it.id == a } }.padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(name(a), a, 42.dp)
                Spacer(Modifier.width(14.dp))
                Text(name(a), style = TgText.dialogName, modifier = Modifier.weight(1f))
                Text(if (info.owner == a) t("소유자", "Owner") else t("관리자", "Admin"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
    }
    Caption(t("관리자는 이 그룹을 관리할 수 있어요.", "You can add admins to help you manage your group."))
    if (adding) AlertDialog(
        onDismissRequest = { adding = false },
        title = { Text(t("관리자 추가", "Add Admin")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                state.members.filter { it.id !in info.admins && it.id != me }.forEach { m ->
                    Row(Modifier.fillMaxWidth().clickable { adding = false; scope.launch { model.makeAdmin(chat.id, m.id, true) } }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(m.name ?: m.id.take(6), m.id, 36.dp); Spacer(Modifier.width(12.dp)); Text(m.name ?: m.id.take(6))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { adding = false }) { Text(t("취소", "Cancel")) } },
    )
    picked?.let { m ->
        val iOwn = info.owner == me
        AlertDialog(
            onDismissRequest = { picked = null },
            title = { Text(m.name ?: m.id.take(6)) },
            text = {
                Column {
                    if (iOwn && m.id != me) Text(t("소유권 넘기기", "Transfer Ownership"), color = extra.danger, modifier = Modifier.fillMaxWidth().clickable {
                        picked = null; scope.launch { model.transferOwnership(chat.id, m.id) }
                    }.padding(vertical = 12.dp))
                    if (info.owner != m.id && m.id != me) Text(t("관리자 해제", "Dismiss Admin"), modifier = Modifier.fillMaxWidth().clickable {
                        picked = null; scope.launch { model.makeAdmin(chat.id, m.id, false) }
                    }.padding(vertical = 12.dp))
                    if (info.owner == m.id) Text(t("이 그룹의 소유자예요.", "The owner of this group."), color = extra.muted)
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { picked = null }) { Text(t("닫기", "Close")) } },
        )
    }
}

@Composable
private fun BannedPage(model: AppModel, state: UiState, chat: Chat) {
    val scope = rememberCoroutineScope()
    val info = state.groups.info ?: return
    var removing by remember { mutableStateOf(false) }
    val me = model.session?.memberId()
    CardGroup {
        SettingsRow(t("멤버 내보내기", "Remove User"), null, Icons.Rounded.Block, TreeColors.TileRed, onClick = { removing = true }, trailing = null)
    }
    if (info.banned.isNotEmpty()) CardGroup {
        info.banned.forEach { acc ->
            val known = state.contacts.firstOrNull { it.account == acc }?.name ?: acc.take(10) + "…"
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(known, acc, 40.dp); Spacer(Modifier.width(12.dp))
                Text(known, style = TgText.dialogName, modifier = Modifier.weight(1f))
                TextButton(onClick = { scope.launch { model.unban(chat.id, acc) } }) { Text(t("다시 허용", "Unban")) }
            }
        }
    }
    Caption(t("관리자가 내보낸 사람은 초대 링크로 다시 들어올 수 없어요.", "Users removed from the group by the admins can't rejoin via invite links."))
    if (removing) AlertDialog(
        onDismissRequest = { removing = false },
        title = { Text(t("멤버 내보내기", "Remove User")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                state.members.filter { it.id != me && it.id != info.owner && it.account != null }.forEach { m ->
                    Row(Modifier.fillMaxWidth().clickable { removing = false; scope.launch { model.ban(chat.id, m.account!!) } }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(m.name ?: m.id.take(6), m.id, 36.dp); Spacer(Modifier.width(12.dp)); Text(m.name ?: m.id.take(6))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { removing = false }) { Text(t("취소", "Cancel")) } },
    )
}

@Composable
private fun ReactionsPage(model: AppModel, state: UiState, chat: Chat) {
    val scope = rememberCoroutineScope()
    val info = state.groups.info
    val enabled = on(state, "chat.reactions")
    val mode = when { !enabled -> 2; info?.reactions != null -> 1; else -> 0 }
    val chosen = remember(info?.reactions) { mutableStateListOf(*(info?.reactions ?: QUICK_REACTIONS).toTypedArray()) }
    CardGroup(title = t("사용할 수 있는 반응", "Available reactions")) {
        listOf(t("모든 반응", "All reactions"), t("일부 반응", "Some reactions"), t("반응 없음", "No reactions")).forEachIndexed { i, label ->
            Row(Modifier.fillMaxWidth().clickable {
                scope.launch {
                    when (i) {
                        0 -> { if (!enabled) model.setChatFeature(chat.id, "chat.reactions", true); model.setAllowedReactions(chat.id, null) }
                        1 -> { if (!enabled) model.setChatFeature(chat.id, "chat.reactions", true); model.setAllowedReactions(chat.id, chosen.toList().ifEmpty { QUICK_REACTIONS }) }
                        else -> model.setChatFeature(chat.id, "chat.reactions", false)
                    }
                }
            }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(mode == i, null); Text(label, style = TgText.settingsTitle)
            }
        }
    }
    Caption(when (mode) {
        0 -> t("멤버가 어떤 이모지로든 반응할 수 있어요.", "Members of the group can use any emoji as reactions to messages.")
        1 -> t("멤버가 허용한 이모지로만 반응할 수 있어요.", "Members of the group can use only some allowed emoji as reactions to messages.")
        else -> t("멤버가 메시지에 반응할 수 없어요.", "Members of the group can't add any reactions to messages.")
    })
    if (mode == 1) {
        CardGroup(title = t("이 반응만 허용", "Only allow this reactions")) {
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                chosen.forEach { e -> Text(e, fontSize = 24.sp, modifier = Modifier.clip(CircleShape).clickable { chosen.remove(e) }.padding(4.dp)) }
            }
            EmojiGrid(Modifier.fillMaxWidth().height(260.dp)) { e -> if (e !in chosen && chosen.size < 100) chosen.add(e) }
        }
        Spacer(Modifier.height(8.dp))
        PillButton(t("저장", "Save"), { scope.launch { model.setAllowedReactions(chat.id, chosen.toList()) } }, Modifier.padding(horizontal = 16.dp))
    }
}

/** Reference link limits: time 1 hour / 1 day / 1 week / no limit; uses 1 / 10 / 100 / no limit. */
private val LINK_TIMES = listOf(3600L to t("1시간", "1 hour"), 86400L to t("1일", "1 day"), 7 * 86400L to t("1주", "1 week"), 30 * 86400L to t("제한 없음(30일)", "No limit (30 days)"))
private val LINK_USES = listOf(1 to "1", 10 to "10", 100 to "100", 10_000 to t("제한 없음", "No limit"))

@Composable
private fun LinksPage(model: AppModel, platform: TreePlatform, state: UiState, chat: Chat) {
    val scope = rememberCoroutineScope()
    var creating by remember { mutableStateOf(false) }
    CardGroup {
        SettingsRow(t("새 링크 만들기", "Create a New Link"), null, Icons.Rounded.Link, TreeColors.TileIndigo, onClick = { creating = true }, trailing = null)
    }
    if (state.groups.inviteLinks.isNotEmpty()) CardGroup(title = t("내가 만든 링크", "Your links")) {
        state.groups.inviteLinks.forEach { l ->
            val expired = l.expiresAt <= System.currentTimeMillis() / 1000
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(l.name ?: l.link?.take(28) ?: t("초대 링크", "Invite link"), style = TgText.dialogName)
                    Text((if (expired) t("만료됨", "Expired") else t("${Format.span(l.expiresAt - System.currentTimeMillis() / 1000)} 남음", "${Format.span(l.expiresAt - System.currentTimeMillis() / 1000)} left")) +
                        " · " + if (l.maxUses >= 10_000u) t("제한 없음", "No limit") else t("${l.maxUses}명까지", "up to ${l.maxUses}"),
                        style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }
                l.link?.let { link -> TextButton(onClick = { platform.copy(link); model.notice(t("링크를 복사했어요", "Link copied")) }) { Text(t("복사", "Copy")) } }
                TextButton(onClick = { scope.launch { model.revokeInviteLink(chat.id, l.id) } }) { Text(t("취소", "Revoke"), color = extra.danger) }
            }
        }
    }
    Caption(t("링크를 가진 사람은 누구나 들어올 수 있어요. 링크는 언제든 취소할 수 있어요.", "Anyone who has the link can join. You can revoke a link at any time."))
    if (creating) {
        var name by remember { mutableStateOf("") }
        var time by remember { mutableStateOf(LINK_TIMES[1].first) }
        var uses by remember { mutableStateOf(LINK_USES[3].first) }
        AlertDialog(
            onDismissRequest = { creating = false },
            title = { Text(t("새 링크", "New Link")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(t("기간 제한", "Limit by time period"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    ChoiceRow(LINK_TIMES, time) { time = it }
                    Text(t("사용 횟수 제한", "Limit number of uses"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    ChoiceRow(LINK_USES, uses) { uses = it }
                    OutlinedTextField(name, { name = it.take(32) }, placeholder = { Text(t("링크 이름 (선택)", "Link Name (Optional)")) }, singleLine = true, shape = RoundedCornerShape(14.dp))
                    Text(t("링크 이름은 나만 봐요.", "Only you will see the link name."), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }
            },
            confirmButton = { TextButton(onClick = {
                creating = false
                scope.launch { model.createNamedInviteLink(chat.id, time, uses, name)?.let { platform.copy(it); model.notice(t("링크를 만들고 복사했어요", "Link created and copied")) } }
            }) { Text(t("만들기", "Create Link"), fontWeight = FontWeight.Medium) } },
            dismissButton = { TextButton(onClick = { creating = false }) { Text(t("취소", "Cancel")) } },
        )
    }
}

@Composable
private fun <T> ChoiceRow(items: List<Pair<T, String>>, value: T, onPick: (T) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { (v, l) ->
            val sel = v == value
            Text(l, style = MaterialTheme.typography.labelMedium, color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(if (sel) MaterialTheme.colorScheme.primary else extra.muted.copy(alpha = 0.12f)).clickable { onPick(v) }.padding(horizontal = 10.dp, vertical = 6.dp))
        }
    }
}
