package app.tree.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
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
import app.tree.shared.AppModel
import app.tree.shared.Chat
import app.tree.shared.UiState
import app.tree.shared.ban
import app.tree.shared.dismissAdmin
import app.tree.shared.setAdmin
import app.tree.shared.setException
import app.tree.shared.setHideMembers
import app.tree.shared.setMemberPermissions
import app.tree.shared.transferOwnership
import kotlinx.coroutines.launch
import uniffi.tree_ffi.Member

/*
 * Admin rights and member permissions in the reference order:
 * ChatRightsEditActivity.updateRows (ChatRightsEditActivity.java:1384-1472),
 * the Permissions page of ChatUsersActivity (ChatUsersActivity.java:405-500),
 * Administrators and Members (ChatUsersActivity TYPE_ADMIN / TYPE_USERS).
 * Every rule is checked again by every member's device (tree-core
 * group_rights.rs); these pages only offer what the engine accepts.
 */

// Engine names (tree_core::group_rights::right).
internal object R {
    const val CHANGE_INFO = "change_info"; const val POST = "post_messages"; const val EDIT = "edit_messages"
    const val DELETE = "delete_messages"; const val BAN = "ban_users"; const val INVITE = "invite_users"
    const val PIN = "pin_messages"; const val RANKS = "manage_ranks"; const val WELCOME = "manage_welcome_messages"
    const val CALL = "manage_call"; const val ADD_ADMINS = "add_admins"; const val ANON = "anonymous"; const val TOPICS = "manage_topics"
    // Channel stories (ChatRightsEditActivity.java:1398-1402).
    const val POST_STORIES = "post_stories"; const val EDIT_STORIES = "edit_stories"; const val DELETE_STORIES = "delete_stories"
    const val PLAIN = "send_plain"; const val PHOTOS = "send_photos"; const val VIDEOS = "send_videos"; const val DOCS = "send_docs"
    const val AUDIOS = "send_audios"; const val VOICES = "send_voices"; const val ROUND = "send_roundvideos"; const val STICKERS = "send_stickers"
    const val POLLS = "send_polls"; const val LINKS = "embed_links"; const val REACTIONS = "send_reactions"; const val EDIT_RANK = "edit_rank"
}

/** Reference "Send Media" children, ChatUsersActivity.java:411-421 (Permissions page order). */
internal val MEDIA_GROUP = listOf(R.PHOTOS, R.VIDEOS, R.STICKERS, R.AUDIOS, R.DOCS, R.VOICES, R.ROUND, R.LINKS, R.POLLS, R.REACTIONS)
/** The same children in the user-permissions order, ChatRightsEditActivity.java:1452-1461. */
internal val MEDIA_USER = listOf(R.PHOTOS, R.VIDEOS, R.DOCS, R.AUDIOS, R.VOICES, R.ROUND, R.STICKERS, R.POLLS, R.LINKS, R.REACTIONS)

internal fun memberRightLabel(r: String) = when (r) {
    R.PLAIN -> t("메시지 보내기", "Send Messages")
    R.PHOTOS -> t("사진", "Photos")
    R.VIDEOS -> t("동영상", "Videos")
    R.STICKERS -> t("스티커와 GIF", "Stickers & GIFs")
    R.AUDIOS -> t("음악", "Music")
    R.DOCS -> t("파일", "Files")
    R.VOICES -> t("음성 메시지", "Voice Messages")
    R.ROUND -> t("동영상 메시지", "Video Messages")
    R.LINKS -> t("링크 미리보기", "Embed Links")
    R.POLLS -> t("투표", "Polls")
    R.REACTIONS -> t("반응 보내기", "Send Reactions")
    R.INVITE -> t("멤버 추가", "Add Users")
    R.PIN -> t("메시지 고정", "Pin Messages")
    R.EDIT_RANK -> t("내 태그 바꾸기", "Edit Own Tags")
    R.CHANGE_INFO -> t("그룹 정보 바꾸기", "Change Chat Info")
    R.TOPICS -> t("주제 만들기", "Create topics")
    else -> r
}

internal fun adminRightLabel(r: String, channel: Boolean) = when (r) {
    R.CHANGE_INFO -> if (channel) t("채널 정보 바꾸기", "Change Channel Info") else t("그룹 정보 바꾸기", "Change Group Info")
    R.POST -> t("메시지 올리기", "Post Messages")
    R.EDIT -> t("다른 사람 메시지 수정", "Edit Messages of Others")
    R.DELETE -> if (channel) t("다른 사람 메시지 삭제", "Delete Messages of Others") else t("메시지 삭제", "Delete Messages")
    R.BAN -> t("사용자 차단", "Ban Users")
    R.INVITE -> if (channel) t("사용자 추가", "Add Users") else t("링크로 사용자 초대", "Invite Users via Link")
    R.PIN -> t("메시지 고정", "Pin Messages")
    R.RANKS -> t("멤버 태그 편집", "Edit Member Tags")
    R.WELCOME -> t("환영 메시지 관리", "Manage Welcome Messages")
    R.CALL -> t("라이브 스트림 관리", "Manage Live Streams")
    R.ADD_ADMINS -> t("새 관리자 추가", "Add New Admins")
    R.ANON -> t("익명으로 보내기", "Send Anonymously")
    R.TOPICS -> t("주제 관리", "Manage topics")
    // EditAdminPostStories / EditAdminEditStories / EditAdminDeleteStories (strings.xml:726-728).
    R.POST_STORIES -> t("스토리 올리기", "Post Stories")
    R.EDIT_STORIES -> t("다른 사람 스토리 수정", "Edit Stories of Others")
    R.DELETE_STORIES -> t("다른 사람 스토리 삭제", "Delete Stories of Others")
    else -> r
}

private fun on(state: UiState, key: String) = state.chatFeatures.any { it.key == key && it.applied }

private fun memberName(state: UiState, id: String, me: String?): String =
    if (id == me) t("나", "You") else state.names[id]?.ifEmpty { null } ?: state.members.firstOrNull { it.id == id }?.name ?: id.take(6)

/** A member at the top of a rights page (avatar, name, a line under it). */
@Composable
private fun MemberHead(name: String, seed: String, line: String?) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(name, seed, 52.dp)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(name, style = TgText.dialogName)
            line?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = extra.muted) }
        }
    }
}

/** A switch row that may be locked with the reference's reason. */
@Composable
private fun RightRow(label: String, checked: Boolean, enabled: Boolean, why: String, onChange: (Boolean) -> Unit) {
    var telling by remember { mutableStateOf(false) }
    SwitchRow(label, null, checked, locked = null) { v -> if (enabled) onChange(v) else telling = true }
    if (telling) AlertDialog(
        onDismissRequest = { telling = false },
        title = { Text(t("바꿀 수 없어요", "Can't Modify This Option")) },
        text = { Text(why, color = extra.muted) },
        confirmButton = { TextButton(onClick = { telling = false }) { Text("OK") } },
    )
}

/** The "Send Media" group: a switch for all of it and its children under an arrow. */
@Composable
private fun MediaGroup(order: List<String>, allowed: (String) -> Boolean, enabled: (String) -> Boolean, why: String, onSet: (List<String>, Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val count = order.count(allowed)
    SettingsRow(t("미디어 보내기", "Send Media"), null, onClick = { open = !open }) {
        Text("$count/${order.size}", style = MaterialTheme.typography.bodyMedium, color = extra.muted)
        Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = extra.muted)
        androidx.compose.material3.Switch(count > 0, { v -> onSet(order.filter(enabled), v) })
    }
    if (open) order.forEach { r ->
        Row(Modifier.fillMaxWidth().clickable { if (enabled(r)) onSet(listOf(r), !allowed(r)) }.padding(start = 40.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(allowed(r), { v -> if (enabled(r)) onSet(listOf(r), v) }, enabled = enabled(r))
            Text(memberRightLabel(r), style = TgText.settingsTitle, color = if (enabled(r)) MaterialTheme.colorScheme.onSurface else extra.muted)
        }
    }
}

/** Admin Rights for one member (new or existing admin). */
@Composable
internal fun AdminRightsPage(model: AppModel, nav: TreeNav, state: UiState, chat: Chat, member: String) {
    val scope = rememberCoroutineScope()
    val info = state.groups.info ?: return
    val rights = state.groups.rights
    val me = model.session?.memberId()
    val channel = info.channel
    val current = rights.admins.firstOrNull { it.member == member }
    val targetOwner = info.owner == member
    val iOwn = info.owner == me
    val mine = rights.mine.toSet()
    val editable = when {
        targetOwner -> member == me
        current != null -> current.editable
        else -> R.ADD_ADMINS in mine
    }
    val chosen = remember(member, current) { mutableStateListOf(*(current?.rights ?: rights.defaults).toTypedArray()) }
    var title by remember(member, current) { mutableStateOf(current?.title ?: "") }
    var transferring by remember { mutableStateOf(false) }
    var dismissing by remember { mutableStateOf(false) }
    val name = memberName(state, member, me)
    val grantable = { r: String -> editable && (iOwn || r in mine) && !(targetOwner && r != R.ANON) }
    val save = {
        scope.launch {
            val ok = model.setAdmin(chat.id, member, if (targetOwner) chosen.filter { it == R.ANON } else chosen.toList(), title.takeIf { !channel })
            if (ok) nav.pop()
        }
        Unit
    }
    Column(Modifier.fillMaxWidth()) {
        BackHeader(t("관리자 권한", "Admin Rights"), { nav.pop() }) {
            if (editable) TextButton(onClick = save) { Text(t("저장", "Save"), fontWeight = FontWeight.Medium) }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
            val by = current?.by?.let { memberName(state, it, me) }
            MemberHead(name, member, when {
                targetOwner -> t("소유자", "Owner")
                current?.by == me -> t("내가 지정", "Promoted by you")
                by != null -> t("${by} 님이 지정", "Promoted by $by")
                else -> null
            })
            // ChatRightsEditActivity.java:1390-1446.
            val order = if (channel) listOf(R.CHANGE_INFO, R.POST, R.EDIT, R.DELETE, R.POST_STORIES, R.EDIT_STORIES, R.DELETE_STORIES, R.WELCOME, R.INVITE, R.CALL, R.ADD_ADMINS, R.BAN)
            else listOfNotNull(R.CHANGE_INFO, R.DELETE, R.BAN, R.INVITE, R.PIN, R.RANKS, R.WELCOME, R.CALL, R.ADD_ADMINS, R.ANON, R.TOPICS.takeIf { on(state, "chat.topics") })
            CardGroup(title = t("이 관리자가 할 수 있는 일", "What can this admin do?")) {
                order.forEach { r ->
                    val has = if (targetOwner && r != R.ANON) true else r in chosen
                    RightRow(adminRightLabel(r, channel), has, grantable(r), if (editable) t("내가 가진 권한만 줄 수 있어요.", "You can only grant rights you have.") else t("이 관리자의 권한은 바꿀 수 없어요.", "You cannot edit the rights of this admin.")) { v ->
                        if (v) { if (r !in chosen) chosen.add(r) } else chosen.remove(r)
                    }
                }
            }
            if (R.CALL in order) Caption(t("라이브 스트림은 아직 없어요(통화 기능 전). 권한만 저장돼요.", "Live streams are not built yet; only the right is stored."))
            if (!editable) Caption(t("이 관리자의 권한은 바꿀 수 없어요.", "You cannot edit the rights of this admin."))
            // Custom title, ChatRightsEditActivity.java:1477-1480 (groups only).
            if (!channel && (editable || title.isNotEmpty())) {
                CardGroup(title = t("직함", "Custom title")) {
                    OutlinedTextField(title, { title = it.take(16) }, enabled = editable, singleLine = true, shape = RoundedCornerShape(14.dp),
                        placeholder = { Text(if (targetOwner) t("소유자", "Owner") else t("관리자", "Admin")) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp))
                }
                Caption(t("모든 멤버에게 '${if (targetOwner) "소유자" else "관리자"}' 대신 보일 직함이에요. (16자까지)",
                    "A custom title that will be shown to all members instead of '${if (targetOwner) "Owner" else "Admin"}'."))
            }
            // Transfer ownership: the owner, an admin target holding every right (ChatRightsEditActivity.java:1482).
            val hasAll = order.filter { it != R.ANON && it != R.TOPICS }.all { it in chosen }
            if (iOwn && !targetOwner && member != me && hasAll) CardGroup {
                SettingsRow(if (channel) t("채널 소유권 넘기기", "Transfer Channel Ownership") else t("그룹 소유권 넘기기", "Transfer Group Ownership"),
                    titleColor = MaterialTheme.colorScheme.primary, onClick = { transferring = true })
            }
            if (current != null && !targetOwner && editable) CardGroup {
                SettingsRow(t("관리자 해제", "Dismiss Admin"), titleColor = extra.danger, onClick = { dismissing = true })
            }
        }
    }
    if (transferring) AlertDialog(
        onDismissRequest = { transferring = false },
        title = { Text(if (channel) t("채널 소유권 넘기기", "Transfer Channel Ownership") else t("그룹 소유권 넘기기", "Transfer Group Ownership")) },
        text = { Text(t("${chat.title}의 소유자 권한을 모두 ${name} 님에게 넘겨요. 모든 멤버의 기기가 이 넘김을 확인해요.",
            "This will transfer the full owner rights for ${chat.title} to $name. Every member's device checks the transfer."), color = extra.muted) },
        confirmButton = { TextButton(onClick = { transferring = false; scope.launch { if (model.transferOwnership(chat.id, member)) nav.pop() } }) { Text(t("소유자 바꾸기", "Change Owner"), fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = { transferring = false }) { Text(t("취소", "Cancel")) } },
    )
    if (dismissing) AlertDialog(
        onDismissRequest = { dismissing = false },
        title = { Text(t("관리자 해제", "Dismiss Admin")) },
        text = { Text(t("$name 님은 더 이상 관리자가 아니에요.", "$name will no longer be an admin."), color = extra.muted) },
        confirmButton = { TextButton(onClick = { dismissing = false; scope.launch { if (model.dismissAdmin(chat.id, member)) nav.pop() } }) { Text(t("해제", "Dismiss"), color = extra.danger, fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = { dismissing = false }) { Text(t("취소", "Cancel")) } },
    )
}

/** Reference durations: Forever, 1 day, 1 week, 1 month, Custom (ChatRightsEditActivity.java:762-777). */
private val DURATIONS = listOf(0L to t("영원히", "Forever"), 86400L to t("1일", "1 day"), 7 * 86400L to t("1주", "1 week"), 30 * 86400L to t("1달", "1 month"))

/** User Permissions for one member: an exception on top of the group's permissions. */
@Composable
internal fun MemberRestrictPage(model: AppModel, nav: TreeNav, state: UiState, chat: Chat, member: String) {
    val scope = rememberCoroutineScope()
    val rights = state.groups.rights
    val me = model.session?.memberId()
    val groupDeny = rights.memberDeny.toSet()
    val current = rights.exceptions.firstOrNull { it.member == member }
    val denied = remember(member, current) { mutableStateListOf(*(current?.denied ?: emptyList()).toTypedArray()) }
    var duration by remember(member, current) { mutableStateOf(current?.until?.let { if (it == 0L) 0L else -1L } ?: 0L) }
    var customDays by remember { mutableStateOf("") }
    var banning by remember { mutableStateOf(false) }
    val name = memberName(state, member, me)
    val m = state.members.firstOrNull { it.id == member }
    val allowed = { r: String -> r !in groupDeny && r !in denied }
    val enabled = { r: String -> r !in groupDeny }
    val setRights = { list: List<String>, v: Boolean -> list.forEach { r -> if (v) denied.remove(r) else if (r !in denied) denied.add(r) } }
    val until = {
        val now = System.currentTimeMillis() / 1000
        when (duration) {
            0L -> 0L
            -1L -> current?.until ?: 0L
            -2L -> customDays.toLongOrNull()?.takeIf { it in 1..3650 }?.let { now + it * 86400 } ?: 0L
            else -> now + duration
        }
    }
    Column(Modifier.fillMaxWidth()) {
        BackHeader(t("사용자 권한", "User Permissions"), { nav.pop() }) {
            TextButton(onClick = { scope.launch { if (model.setException(chat.id, member, denied.toList(), until())) nav.pop() } }) { Text(t("저장", "Save"), fontWeight = FontWeight.Medium) }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
            MemberHead(name, member, null)
            val why = t("모든 멤버에게 꺼져 있어요. 그룹 권한에서 바꾸세요.", "This action is disabled for all members. Please change it in Group Permissions.")
            CardGroup(title = t("이 사용자가 할 수 있는 일", "What can this user do?")) {
                RightRow(memberRightLabel(R.PLAIN), allowed(R.PLAIN), enabled(R.PLAIN), why) { setRights(listOf(R.PLAIN), it) }
                MediaGroup(MEDIA_USER, allowed, enabled, why) { l, v -> setRights(l, v) }
                listOfNotNull(R.INVITE, R.PIN, R.EDIT_RANK, R.CHANGE_INFO, R.TOPICS.takeIf { on(state, "chat.topics") }).forEach { r ->
                    RightRow(memberRightLabel(r), allowed(r), enabled(r), why) { setRights(listOf(r), it) }
                }
            }
            CardGroup(title = t("기간", "Duration")) {
                (DURATIONS + (-2L to t("직접 입력", "Custom"))).let { list -> if (current != null && current.until != 0L) list + (-1L to t("지금 그대로", "As now")) else list }.forEach { (v, l) ->
                    Row(Modifier.fillMaxWidth().clickable { duration = v }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(duration == v, { duration = v }); Text(l, style = TgText.settingsTitle)
                    }
                }
                if (duration == -2L) OutlinedTextField(customDays, { customDays = it.filter(Char::isDigit).take(4) }, singleLine = true, shape = RoundedCornerShape(14.dp),
                    placeholder = { Text(t("며칠 동안", "Days")) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp))
            }
            if (m?.account != null) CardGroup {
                SettingsRow(t("그룹에서 차단하고 내보내기", "Ban and remove from group"), titleColor = extra.danger, onClick = { banning = true })
            }
        }
    }
    if (banning) AlertDialog(
        onDismissRequest = { banning = false },
        title = { Text(t("$name 님을 내보낼까요?", "Remove $name?")) },
        text = { Text(t("다시 허용할 때까지 초대 링크로도 들어올 수 없어요.", "They can't rejoin via invite links until unbanned."), color = extra.muted) },
        confirmButton = { TextButton(onClick = { banning = false; scope.launch { if (model.ban(chat.id, m!!.account!!)) nav.pop() } }) { Text(t("내보내기", "Remove"), color = extra.danger, fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = { banning = false }) { Text(t("취소", "Cancel")) } },
    )
}

/** Reference slow mode stops: Off, 10s, 30s, 1m, 5m, 15m, 1h. */
private val SLOW_STOPS = listOf(null to t("끔", "Off"), "10s" to t("10초", "10s"), "30s" to t("30초", "30s"), "1m" to t("1분", "1m"), "5m" to t("5분", "5m"), "15m" to t("15분", "15m"), "1h" to t("1시간", "1h"))

/** Permissions (ChatUsersActivity TYPE_KICKED), ChatUsersActivity.java:405-500. */
@Composable
internal fun MemberPermissionsPage(model: AppModel, nav: TreeNav, state: UiState, chat: Chat) {
    val scope = rememberCoroutineScope()
    val info = state.groups.info
    val rights = state.groups.rights
    val me = model.session?.memberId()
    val deny = rights.memberDeny.toSet()
    val canBan = R.BAN in rights.mine
    val set = { list: List<String>, allow: Boolean ->
        val next = if (allow) deny - list.toSet() else deny + list
        scope.launch { model.setMemberPermissions(chat.id, next.toList()) }
        Unit
    }
    val why = t("사용자 차단 권한이 있는 관리자만 바꿔요.", "Only admins who may ban users change this.")
    val allowed = { r: String -> r !in deny && !(r == R.LINKS && R.PLAIN in deny) }
    CardGroup(title = t("이 그룹의 멤버가 할 수 있는 일", "What can members of this group do?")) {
        if (info?.broadcast == true) SettingsRow(t("메시지 보내기", "Send Messages"), t("방송 그룹: 관리자만 보내요", "Broadcast group: admins only"))
        else RightRow(memberRightLabel(R.PLAIN), allowed(R.PLAIN), canBan, why) { set(listOf(R.PLAIN), it) }
        MediaGroup(MEDIA_GROUP, allowed, { canBan }, why) { l, v -> set(l, v) }
        listOfNotNull(R.INVITE, R.PIN, R.EDIT_RANK, R.CHANGE_INFO, R.TOPICS.takeIf { on(state, "chat.topics") }).forEach { r ->
            RightRow(memberRightLabel(r), allowed(r), canBan, why) { set(listOf(r), it) }
        }
    }
    // Slow mode (ChatUsersActivity.java:461-463).
    val slow = state.chatFeatures.firstOrNull { it.key == "chat.slow_mode" }?.let { if (it.applied) it.option ?: "30s" else null }
    CardGroup(title = t("느린 모드", "Slow Mode")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            SLOW_STOPS.forEach { (opt, label) ->
                val sel = slow == opt
                Text(label, style = MaterialTheme.typography.labelMedium, color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(if (sel) MaterialTheme.colorScheme.primary else extra.muted.copy(alpha = 0.12f))
                        .clickable(enabled = canBan) { scope.launch { model.setChatFeature(chat.id, "chat.slow_mode", opt != null, opt) } }.padding(horizontal = 8.dp, vertical = 6.dp))
            }
        }
    }
    Caption(if (slow == null) t("멤버가 다음 메시지를 보내기 전에 기다릴 시간을 정해요.", "Choose how long each member must wait before sending their next message.")
        else t("멤버는 ${SLOW_STOPS.first { it.first == slow }.second}마다 한 번 보낼 수 있어요.", "Members will be able to send only one message per ${SLOW_STOPS.first { it.first == slow }.second}."))
    // Removed users, then exceptions (ChatUsersActivity.java:481-510).
    CardGroup {
        SettingsRow(t("내보낸 사람", "Removed Users"), info?.banned?.size?.takeIf { it > 0 }?.toString(), Icons.Rounded.Block, TreeColors.TileRed, onClick = { nav.push(Route.GroupAdmin(chat.id, "banned")) })
    }
    CardGroup(title = t("예외", "Exceptions")) {
        if (canBan) SettingsRow(t("예외 추가", "Add Exception"), null, Icons.Rounded.PersonAdd, TreeColors.TileBlue, onClick = { nav.push(Route.GroupAdmin(chat.id, "pick:restrict")) })
        rights.exceptions.forEach { e ->
            val n = memberName(state, e.member, me)
            val left = e.until.takeIf { it > 0 }?.let { Format.span(it - System.currentTimeMillis() / 1000) }
            Row(Modifier.fillMaxWidth().clickable(enabled = canBan) { nav.push(Route.GroupAdmin(chat.id, "restrict:${e.member}")) }.padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(n, e.member, 40.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(n, style = TgText.dialogName)
                    Text(e.denied.joinToString(", ") { memberRightLabel(it) } + " · " + (left?.let { t("$it 남음", "$it left") } ?: t("영원히", "Forever")),
                        style = MaterialTheme.typography.bodySmall, color = extra.muted, maxLines = 2)
                }
            }
        }
    }
    // Ours, kept under the reference rows: the broadcast group conversion
    // (the reference shows it only near its member limit) and hiding members.
    if (info?.broadcast != true && info?.channel != true) CardGroup {
        SettingsRow(t("방송 그룹으로 바꾸기", "Convert to Broadcast Group"), null, Icons.Rounded.Campaign, TreeColors.TileOrange, onClick = { nav.push(Route.GroupAdmin(chat.id, "giga")) })
    }
}

/** Administrators (ChatUsersActivity TYPE_ADMIN). */
@Composable
internal fun AdminsListPage(model: AppModel, nav: TreeNav, state: UiState, chat: Chat) {
    val scope = rememberCoroutineScope()
    val info = state.groups.info ?: return
    val rights = state.groups.rights
    val me = model.session?.memberId()
    if (R.ADD_ADMINS in rights.mine) CardGroup {
        SettingsRow(t("관리자 추가", "Add Admin"), null, Icons.Rounded.PersonAdd, TreeColors.TileBlue, onClick = { nav.push(Route.GroupAdmin(chat.id, "pick:admin")) }, trailing = null)
    }
    CardGroup {
        rights.admins.filter { a -> a.member == me || state.members.any { it.id == a.member } }.sortedBy { if (it.owner) 0 else 1 }.forEach { a ->
            val n = memberName(state, a.member, me)
            Row(Modifier.fillMaxWidth().clickable { nav.push(Route.GroupAdmin(chat.id, "rights:${a.member}")) }.padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(n, a.member, 42.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(n, style = TgText.dialogName)
                    val by = a.by?.let { memberName(state, it, me) }
                    Text(if (a.owner) t("소유자", "Owner") else if (a.by == me) t("내가 지정", "Promoted by you") else if (by != null) t("$by 님이 지정", "Promoted by $by") else t("관리자", "Admin"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }
                Text(a.title ?: if (a.owner) t("소유자", "Owner") else t("관리자", "Admin"), style = MaterialTheme.typography.bodySmall, color = extra.muted)
            }
        }
    }
    Caption(t("관리자를 추가해 그룹 관리를 도와 달라고 할 수 있어요.", "You can add administrators to help you manage your group."))
    if (info.channel) {
        CardGroup {
            SwitchRow(t("서명 남기기", "Sign Messages"), null, on(state, "channel.signatures")) { v ->
                scope.launch { model.setChatFeature(chat.id, "channel.signatures", v) }
            }
        }
        Caption(t("켜면 올린 관리자의 이름이 게시물에 보여요.", "Enable to add the admin's name to each message."))
    }
}

/** Members (ChatUsersActivity TYPE_USERS): search, sections, add, invite via link. */
@Composable
internal fun MembersListPage(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, chat: Chat) {
    val scope = rememberCoroutineScope()
    val info = state.groups.info
    val rights = state.groups.rights
    val me = model.session?.memberId()
    var query by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<Member?>(null) }
    var adding by remember { mutableStateOf(false) }
    val admin = state.groups.admin
    androidx.compose.runtime.LaunchedEffect(Unit) { model.loadContacts() }
    SearchField(query, { query = it }, t("멤버 검색", "Search members"), modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
    if (admin && info?.channel != true && query.isEmpty()) {
        CardGroup {
            SwitchRow(t("멤버 숨기기", "Hide Members"), null, info?.hideMembers == true, Icons.Rounded.Visibility, TreeColors.TileViolet) { v -> scope.launch { model.setHideMembers(chat.id, v) } }
        }
        Caption(t("켜면 이 그룹의 멤버 목록을 숨겨요. 관리자는 계속 보여요. (앱이 숨기는 것이고, 멤버의 기기는 MLS 멤버를 알아요.)",
            "Switch on to hide the list of members in this group. Admins will remain visible. (The apps hide it; members' devices still know the MLS members.)"))
    }
    if (query.isEmpty() && (state.groups.mayAdd || R.INVITE in rights.mine)) CardGroup {
        if (state.groups.mayAdd) SettingsRow(if (info?.channel == true) t("구독자 추가", "Add Subscribers") else t("멤버 추가", "Add Member"), null, Icons.Rounded.PersonAdd, TreeColors.TileBlue, onClick = { adding = true }, trailing = null)
        if (R.INVITE in rights.mine) SettingsRow(t("링크로 초대", "Invite via Link"), null, Icons.Rounded.Link, TreeColors.TileIndigo, onClick = { nav.push(Route.GroupAdmin(chat.id, "links")) }, trailing = null)
    }
    val hidden = info?.hideMembers == true && !admin
    val list = state.members.filter { m -> (!hidden || m.admin || m.id == me) && (query.isBlank() || (m.name ?: "").contains(query, true) || m.id.startsWith(query)) }
    val contacts = list.filter { m -> m.bot == null && m.account != null && state.contacts.any { it.account == m.account } }
    val bots = list.filter { it.bot != null }
    val others = list - contacts.toSet() - bots.toSet()
    @Composable
    fun Section(title: String?, l: List<Member>) {
        if (l.isEmpty()) return
        CardGroup(title = title) {
            l.forEach { m ->
                val n = memberName(state, m.id, me)
                val tag = rights.admins.firstOrNull { it.member == m.id }?.let { a -> a.title ?: if (a.owner) t("소유자", "Owner") else t("관리자", "Admin") }
                Row(Modifier.fillMaxWidth().clickable { if (m.id != me) open = m }.padding(horizontal = 18.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(n, m.account ?: m.id, 42.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(n, style = TgText.dialogName)
                        Text(if (m.bot != null) t("봇", "bot") else Format.seenLabel(state.seen[m.id]), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                    }
                    tag?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = extra.muted) }
                }
            }
        }
    }
    Section(if (contacts.isNotEmpty()) t("이 그룹의 연락처", "Contacts in this group") else null, contacts)
    Section(t("봇", "Bots"), bots)
    Section(if (contacts.isNotEmpty() || bots.isNotEmpty()) t("다른 멤버", "Other members") else null, others)
    if (list.isEmpty()) Caption(t("찾는 멤버가 없어요", "No members found"))
    open?.let { m -> MemberDialog(model, platform, nav, state, chat, m) { open = null } }
    if (adding) {
        var who by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text(t("멤버 추가", "Add Member")) },
            text = { OutlinedTextField(who, { who = it }, placeholder = { Text("@username") }, singleLine = true, shape = RoundedCornerShape(14.dp)) },
            confirmButton = { TextButton(onClick = { adding = false; scope.launch { model.invite(chat.id, who) } }, enabled = who.isNotBlank()) { Text(t("추가", "Add"), fontWeight = FontWeight.Medium) } },
            dismissButton = { TextButton(onClick = { adding = false }) { Text(t("취소", "Cancel")) } },
        )
    }
}

/** Picks a member for "Add Admin" or "Add Exception". */
@Composable
internal fun PickMemberPage(model: AppModel, nav: TreeNav, state: UiState, chat: Chat, purpose: String) {
    val me = model.session?.memberId()
    val info = state.groups.info
    var query by remember { mutableStateOf("") }
    SearchField(query, { query = it }, t("멤버 검색", "Search members"), modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
    val list = state.members.filter { m ->
        m.id != me && m.id != info?.owner && (purpose != "admin" || !m.admin) && (purpose != "restrict" || !m.admin) &&
            (query.isBlank() || (m.name ?: "").contains(query, true))
    }
    CardGroup {
        list.forEach { m ->
            val n = memberName(state, m.id, me)
            Row(Modifier.fillMaxWidth().clickable { nav.pop(); nav.push(Route.GroupAdmin(chat.id, (if (purpose == "admin") "rights:" else "restrict:") + m.id)) }
                .padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(n, m.account ?: m.id, 40.dp); Spacer(Modifier.width(12.dp)); Text(n, style = TgText.dialogName)
            }
        }
    }
    if (list.isEmpty()) Caption(t("고를 멤버가 없어요", "No members to choose"))
}
