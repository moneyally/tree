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
import androidx.compose.material.icons.rounded.Palette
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
import androidx.compose.runtime.collectAsState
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
/** Pages that draw their own header (a Save button, a menu). */
private val OWN_HEADER = setOf("rights", "restrict", "linkedit", "link", "topics", "topic")
private val MORE_PAGES = setOf("type", "look", "members", "pick", "giga")

/** Whether a Route.GroupAdmin page is one of these management pages. */
internal fun isManagePage(page: String) = page in MANAGE_PAGES || page.substringBefore(':') in OWN_HEADER || page.substringBefore(':') in MORE_PAGES

@Composable
internal fun GroupManageScreen(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, chat: Chat, page: String) {
    val info = state.groups.info
    val channel = info?.channel == true
    val kind = page.substringBefore(':')
    val arg = page.substringAfter(':', "")
    if (kind in OWN_HEADER) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            when (kind) {
                "rights" -> AdminRightsPage(model, nav, state, chat, arg)
                "restrict" -> MemberRestrictPage(model, nav, state, chat, arg)
                "linkedit" -> LinkEditPage(model, platform, nav, state, chat, arg)
                "link" -> LinkSheetPage(model, platform, nav, state, chat, arg)
                "topics" -> TopicsPage(model, nav, state, chat)
                else -> TopicEditPage(model, nav, state, chat, arg)
            }
        }
        return
    }
    val title = when (kind) {
        "edit" -> t("편집", "Edit")
        "permissions" -> t("권한", "Permissions")
        "admins" -> t("관리자", "Administrators")
        "banned" -> t("내보낸 사람", "Removed Users")
        "reactions" -> t("반응", "Reactions")
        "type" -> if (channel) t("채널 종류", "Channel Type") else t("그룹 종류", "Group Type")
        "look" -> if (channel) t("모양", "Appearance") else t("모양과 이모지", "Appearance & Emoji")
        "members" -> if (channel) t("구독자", "Subscribers") else t("멤버", "Members")
        "pick" -> if (arg == "admin") t("관리자 추가", "Add Admin") else t("예외 추가", "Add Exception")
        "giga" -> ""
        else -> t("초대 링크", "Invite Links")
    }
    var saveEdit by remember { mutableStateOf<(() -> Unit)?>(null) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        BackHeader(title, { nav.pop() }) {
            if (kind == "edit") saveEdit?.let { s -> IconButton(onClick = s) { Icon(Icons.Rounded.Check, t("저장", "Save"), tint = MaterialTheme.colorScheme.primary) } }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
            when (kind) {
                "edit" -> EditPage(model, platform, nav, state, chat, channel) { saveEdit = it }
                "permissions" -> MemberPermissionsPage(model, nav, state, chat)
                "admins" -> AdminsListPage(model, nav, state, chat)
                "banned" -> BannedPage(model, state, chat)
                "reactions" -> ReactionsPage(model, state, chat)
                "type" -> GroupTypePage(model, platform, nav, state, chat)
                "look" -> GroupLookPage(model, platform, nav, state, chat)
                "members" -> MembersListPage(model, platform, nav, state, chat)
                "pick" -> PickMemberPage(model, nav, state, chat, arg)
                "giga" -> BroadcastConvertPage(model, nav, chat)
                else -> InviteLinksPage(model, platform, nav, state, chat)
            }
        }
    }
}

private fun on(state: UiState, key: String) = state.chatFeatures.any { it.key == key && it.applied }

@Composable
private fun EditPage(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, chat: Chat, channel: Boolean, setSave: ((() -> Unit)?) -> Unit) {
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

    // 1–3: photo, name, description (ChatEditActivity).
    val media = model.rich.state.collectAsState().value
    val mine = state.groups.rights.mine
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(name.ifBlank { chat.title }, chat.id, 64.dp, image = rememberPhoto(platform, chat.id, media.chatPhotos[chat.id]?.bytes, 256))
        Spacer(Modifier.width(14.dp))
        OutlinedTextField(name, { name = it.take(128) }, placeholder = { Text(if (channel) t("채널 이름", "Channel name") else t("그룹 이름", "Group name")) }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f))
    }
    OutlinedTextField(about, { about = it.take(255) }, placeholder = { Text(t("설명 (선택)", "Description (optional)")) }, minLines = 2, shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
    Text("${about.length}/255", style = MaterialTheme.typography.bodySmall, color = extra.muted, modifier = Modifier.padding(start = 20.dp, top = 4.dp))

    CardGroup { GroupPhotoRow(model, platform, chat, "change_info" in mine) }
    CardGroup {
        // 4: type (ChatEditTypeActivity). A private group is end-to-end encrypted; public spaces are made apart.
        SettingsRow(if (channel) t("채널 종류", "Channel Type") else t("그룹 종류", "Group Type"),
            when { channel -> t("비공개 채널", "Private Channel"); info?.broadcast == true -> t("방송 그룹", "Broadcast Group"); else -> t("비공개 그룹", "Private Group") },
            Icons.Rounded.Lock, TreeColors.TileBlue, onClick = { nav.push(Route.GroupAdmin(chat.id, "type")) })
        RowDivider(62.dp)
        // 7: appearance (GroupColorActivity).
        SettingsRow(if (channel) t("모양", "Appearance") else t("모양과 이모지", "Appearance & Emoji"), null, Icons.Rounded.Palette, TreeColors.TileViolet,
            onClick = { nav.push(Route.GroupAdmin(chat.id, "look")) })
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
            SwitchRow(t("주제", "Topics"), t("그룹 대화가 관리자나 멤버가 만든 주제로 나뉘어요.", "The group chat will be divided into topics created by admins or users."), on(state, "chat.topics"), Icons.Rounded.Forum, TreeColors.TileGreen) { v -> scope.launch { model.setChatFeature(chat.id, "chat.topics", v) } }
            RowDivider(62.dp)
            if (on(state, "chat.topics")) {
                SettingsRow(t("주제 목록", "Topics"), state.groups.topics.size.toString(), Icons.Rounded.Forum, TreeColors.TileGreen, onClick = { nav.push(Route.GroupAdmin(chat.id, "topics")) })
                RowDivider(62.dp)
            }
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
        SettingsRow(if (channel) t("구독자", "Subscribers") else t("멤버", "Members"), state.members.size.toString(), Icons.Rounded.Group, TreeColors.TileBlue, onClick = { nav.push(Route.GroupAdmin(chat.id, "members")) })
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

