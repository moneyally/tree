package app.tree.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PersonAddAlt
import androidx.compose.material.icons.outlined.WebStories
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tree.shared.AppModel
import app.tree.shared.Chat
import app.tree.shared.ChatNotify
import app.tree.shared.Notifies
import app.tree.shared.Notify
import app.tree.shared.NotifyPrefs
import app.tree.shared.NotifyType
import app.tree.shared.UiState
import kotlinx.coroutines.launch

// Notifications and Sounds, as the reference lays it out
// (NotificationsSettingsActivity.onFragmentCreate:181-225): chats by type,
// voice calls, badge counter, in-app, events, other, reset. Then one type
// (NotificationsCustomSettingsActivity) and one chat (ProfileNotificationsActivity).

/** Opens this device's settings files beside the profile (with Looks). */
fun openDeviceSettings(profilePath: String) {
    Notifies.open(profilePath)
    app.tree.shared.DataStore.open(profilePath)
    app.tree.shared.AutoLock.open(profilePath)
}

private fun now() = System.currentTimeMillis() / 1000

private fun typeTitle(type: NotifyType) = when (type) {
    NotifyType.PRIVATE -> t("개인 대화", "Private Chats")
    NotifyType.GROUP -> t("그룹", "Groups")
    NotifyType.CHANNEL -> t("채널", "Channels")
    NotifyType.STORIES -> t("스토리", "Stories")
    NotifyType.REACTIONS -> t("반응", "Reactions")
}

private fun typeIcon(t: NotifyType): ImageVector = when (t) {
    NotifyType.PRIVATE -> Icons.Outlined.Person
    NotifyType.GROUP -> Icons.Outlined.Group
    NotifyType.CHANNEL -> Icons.Outlined.Campaign
    NotifyType.STORIES -> Icons.Outlined.WebStories
    NotifyType.REACTIONS -> Icons.Outlined.FavoriteBorder
}

internal fun vibrateLabel(v: Int) = when (v) {
    1 -> t("짧게", "Short"); 2 -> t("사용 안 함", "Disabled"); 3 -> t("길게", "Long"); 4 -> t("무음일 때만", "Only if silent"); else -> t("기본값", "Default")
}

internal fun priorityLabel(v: Int) = when (v) {
    0 -> t("높음", "High"); 1, 2 -> t("긴급", "Urgent"); 3 -> t("설정과 같게", "Same as in Settings"); 4 -> t("낮음", "Low"); else -> t("보통", "Medium")
}

private fun popupLabel(v: Int) = when (v) {
    1 -> t("화면이 켜져 있을 때만", "Only when screen \"on\""); 2 -> t("화면이 꺼져 있을 때만", "Only when screen \"off\""); 3 -> t("항상 팝업 표시", "Always show popup"); else -> t("팝업 없음", "No popup")
}

internal fun soundLabel(s: String) = if (s == Notify.SOUND_NONE) t("소리 없음", "No sound") else t("기본값", "Default")

private fun minutes(n: Int) = t("${n}분", if (n == 1) "1 minute" else "$n minutes")
private fun hours(n: Int) = t("${n}시간", if (n == 1) "1 hour" else "$n hours")

/** "5 minutes", "3 hours", "2 days" (UserCell.setException:395-401). */
private fun untilLabel(d: Long) = when {
    d < 3600 -> minutes((d / 60).toInt().coerceAtLeast(1))
    d < 86400 -> hours(Math.ceil(d / 3600.0).toInt())
    else -> Math.ceil(d / 86400.0).toInt().let { t("${it}일", if (it == 1) "1 day" else "$it days") }
}

private fun repeatLabel(m: Int) = when {
    m == 0 -> t("안 함", "Never")
    m < 60 -> minutes(m)
    else -> hours(m / 60)
}

/** "On" / "Off" / "Off until …", then the exceptions (NotificationsSettingsActivity.java:1106-1150). */
private fun typeSummary(p: NotifyPrefs, type: NotifyType, exceptions: Int): String {
    val tp = p.type(type)
    val n = now()
    val state = when {
        tp.on(n) -> t("켬", "On")
        tp.offUntil - 365L * 86400 >= n -> t("끔", "Off")
        else -> t("${Format.listTime(tp.offUntil)}까지 끔", "Off until ${Format.listTime(tp.offUntil)}")
    }
    return if (exceptions > 0) "$state, " + t("예외 ${exceptions}개", if (exceptions == 1) "1 exception" else "$exceptions exceptions") else t("눌러서 바꾸기", "Tap to change")
}

/** The main screen. */
@Composable
internal fun NotificationsPage(model: AppModel, nav: TreeNav, state: UiState) {
    val p by Notifies.state.collectAsState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var dialog by remember { mutableStateOf<String?>(null) }
    var confirmOff by remember { mutableStateOf<NotifyType?>(null) }
    // "Show notifications for" → All Accounts, with two or more accounts (AccountsUi.kt).
    AllAccountsBlock()
    CardGroup(title = t("대화 알림", "Notifications for chats")) {
        listOf(NotifyType.PRIVATE, NotifyType.GROUP, NotifyType.CHANNEL, NotifyType.STORIES, NotifyType.REACTIONS).forEachIndexed { i, type ->
            if (i > 0) RowDivider(64.dp)
            val ex = Notify.exceptions(p, state.chats, type, now())
            val (on, value) = when (type) {
                NotifyType.STORIES -> (p.storiesAll != false) to (if (p.storiesAll == false) t("끔", "Off") else t("켬", "On"))
                NotifyType.REACTIONS -> {
                    val on = p.reactMessages || p.reactStories
                    on to if (!on) t("끔", "Off") else listOfNotNull(if (p.reactMessages) t("메시지", "Messages") else null, if (p.reactStories) t("스토리", "Stories") else null).joinToString(", ")
                }
                else -> p.type(type).on(now()) to typeSummary(p, type, ex.size)
            }
            NotifyCheckRow(typeTitle(type), value, typeIcon(type), on, line = type != NotifyType.REACTIONS, onOpen = { nav.push(Route.Settings("notify/${type.key}")) }) { v ->
                when (type) {
                    NotifyType.STORIES -> Notifies.update { it.copy(storiesAll = if (v) true else false) }
                    NotifyType.REACTIONS -> Notifies.update { it.copy(reactMessages = v, reactStories = v) }
                    // Exceptions are not touched by this switch: the reference says so first (showExceptionsAlert).
                    else -> {
                        if (!v && ex.isNotEmpty()) confirmOff = type
                        else Notifies.update { it.withType(type) { x -> x.copy(offUntil = if (v) 0 else Long.MAX_VALUE / 2) } }
                    }
                }
            }
        }
    }
    CardGroup(title = t("음성 통화", "Voice calls")) {
        ValueRow(t("진동", "Vibrate"), vibrateLabel(p.callsVibrate)) { dialog = "callsVibrate" }
        RowDivider(20.dp)
        ValueRow(t("벨소리", "Ringtone"), soundLabel(p.callsRingtone)) { dialog = "callsRingtone" }
    }
    CardGroup(title = t("배지 카운터", "Badge Counter")) {
        CheckRow(t("사용", "Enabled"), null, p.badgeShow) { v -> Notifies.update { it.copy(badgeShow = v) } }
        RowDivider(20.dp)
        CheckRow(t("알림 끈 대화 포함", "Include Muted Chats"), null, p.badgeMuted) { v -> Notifies.update { it.copy(badgeMuted = v) } }
        RowDivider(20.dp)
        CheckRow(t("안 읽은 메시지 세기", "Count Unread Messages"), null, p.badgeMessages) { v -> Notifies.update { it.copy(badgeMessages = v) } }
    }
    CardGroup(title = t("앱 안 알림", "In-app notifications")) {
        CheckRow(t("앱 안 소리", "In-App Sounds"), null, p.inAppSounds) { v -> Notifies.update { it.copy(inAppSounds = v) } }
        RowDivider(20.dp)
        CheckRow(t("앱 안 진동", "In-App Vibrate"), null, p.inAppVibrate) { v -> Notifies.update { it.copy(inAppVibrate = v) } }
        RowDivider(20.dp)
        CheckRow(t("앱 안 미리보기", "In-App Preview"), null, p.inAppPreview) { v -> Notifies.update { it.copy(inAppPreview = v) } }
        RowDivider(20.dp)
        CheckRow(t("대화방 안 소리", "In-Chat Sounds"), null, p.inChatSound) { v -> Notifies.update { it.copy(inChatSound = v) } }
        RowDivider(20.dp)
        CheckRow(t("앱 안에서 팝업", "In-App Pop on Screen"), t("앱을 쓰는 중에도 팝업 알림을 보여줘요.", "Show pop-up notifications while in app."), p.inAppPopup) { v -> Notifies.update { it.copy(inAppPopup = v) } }
    }
    CardGroup(title = t("이벤트", "Events")) {
        CheckRow(t("연락처가 Secretgram에 가입", "Contact joined Secretgram"), null, p.contactJoined) { v -> Notifies.update { it.copy(contactJoined = v) } }
        RowDivider(20.dp)
        CheckRow(t("고정 메시지", "Pinned Messages"), null, p.pinned) { v -> Notifies.update { it.copy(pinned = v) } }
    }
    CardGroup(title = t("기타", "Other")) {
        CheckRow(t("항상 켜 두기", "Keep-Alive Service"), t("앱이 꺼지면 다시 켜요. 알림을 놓치지 않게 켜 두세요.", "Relaunch app when shut down. Enable for reliable notifications."), p.keepAlive) { v -> Notifies.update { it.copy(keepAlive = v) } }
        RowDivider(20.dp)
        CheckRow(t("백그라운드 연결", "Background Connection"), t("알림을 놓치지 않게 가벼운 연결을 유지해요.", "Keep a low impact background connection to Secretgram for reliable notifications."), p.backgroundConnection) { v -> Notifies.update { it.copy(backgroundConnection = v) } }
        RowDivider(20.dp)
        ValueRow(t("알림 반복", "Repeat Notifications"), repeatLabel(p.repeatMinutes)) { dialog = "repeat" }
    }
    CardGroup(title = t("초기화", "Reset")) {
        SettingsRow(t("모든 알림 초기화", "Reset All Notifications"), t("모든 연락처·그룹·채널의 알림 설정을 기본값으로 되돌려요.", "Undo all custom notification settings for all your contacts, groups and channels."), onClick = { dialog = "reset" })
    }
    when (dialog) {
        "callsVibrate" -> RadioDialog(t("진동", "Vibrate"), Notify.VIBRATE_GLOBAL.map(::vibrateLabel), Notify.VIBRATE_GLOBAL.indexOf(p.callsVibrate), { dialog = null }) { i -> Notifies.update { it.copy(callsVibrate = Notify.VIBRATE_GLOBAL[i]) } }
        "callsRingtone" -> SoundDialog(p.callsRingtone, { dialog = null }) { s -> Notifies.update { it.copy(callsRingtone = s) } }
        "repeat" -> RadioDialog(t("알림 반복", "Repeat Notifications"), Notify.REPEAT.map { if (it == 0) t("끔", "Off") else repeatLabel(it) }, Notify.REPEAT.indexOf(p.repeatMinutes), { dialog = null }) { i -> Notifies.update { it.copy(repeatMinutes = Notify.REPEAT[i]) } }
        "reset" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(t("모든 알림 초기화", "Reset all notifications")) },
            text = { Text(t("모든 알림 설정을 기본값으로 되돌릴까요?", "Are you sure you want to reset all notification settings to default?")) },
            confirmButton = { TextButton(onClick = { dialog = null; Notifies.resetAll(); scope.launch { state.chats.filter { it.muted }.forEach { model.unmute(it.id) } }; model.notice(t("모든 알림 설정을 기본값으로 되돌렸어요", "All notification settings reset to default")) }) { Text(t("초기화", "Reset"), color = extra.danger, fontWeight = FontWeight.Medium) } },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text(t("취소", "Cancel")) } },
        )
    }
    confirmOff?.let { type ->
        val names = Notify.exceptions(p, state.chats, type, now()).take(3).joinToString(", ") { it.title }
        AlertDialog(
            onDismissRequest = { confirmOff = null },
            title = { Text(t("예외", "Exceptions")) },
            text = { Text(t("$names 은(는) 예외로 등록되어 있어 이 변경의 영향을 받지 않아요.", "Please note that $names are listed as exceptions and won't be affected by this change.")) },
            confirmButton = { TextButton(onClick = { confirmOff = null; Notifies.update { it.withType(type) { x -> x.copy(offUntil = Long.MAX_VALUE / 2) } } }) { Text(t("확인", "OK")) } },
            dismissButton = { TextButton(onClick = { confirmOff = null; nav.push(Route.Settings("notify/${type.key}")) }) { Text(t("예외 보기", "View Exceptions")) } },
        )
    }
    Caption(t("알림 설정은 이 기기에만 저장돼요. 알림 끄기(음소거)는 내 다른 기기와 같이 바뀌어요.", "These are saved on this device; muting a chat applies to your other devices too."))
    // Secretgram's own: what the server-free notification may show (user.notification_content).
    NotificationContentCard(model, state)
}

@Composable
private fun NotificationContentCard(model: AppModel, state: UiState) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val f = state.features.firstOrNull { it.key == "user.notification_content" } ?: return
    CardGroup {
        SwitchRow(t("알림에 내용 보이기", "Show text in notifications"), t("끄면 알림에 이름만 보여요", "Off: names only"), f.applied, Icons.Rounded.Notifications, TreeColors.TileRed,
            locked = if (f.lockedBy != null) t("잠겨 있어요", "Locked") else null) { on -> scope.launch { model.setFeature(f.key, on) } }
    }
}

/** One type: NotificationsCustomSettingsActivity.updateRows:1395-1550. */
@Composable
internal fun NotifyTypePage(model: AppModel, nav: TreeNav, state: UiState, type: NotifyType) {
    val p by Notifies.state.collectAsState()
    val tp = p.type(type)
    var expanded by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    CardGroup(title = t("알림 받을 것", "Notify me about…")) {
        when (type) {
            NotifyType.STORIES -> {
                CheckRow(t("새 스토리", "New Stories"), null, p.storiesAll == true) { v -> Notifies.update { it.copy(storiesAll = if (v) true else null) } }
                if (p.storiesAll != true) { RowDivider(20.dp); CheckRow(t("중요한 스토리", "Important Stories"), null, p.storiesImportant) { v -> Notifies.update { it.copy(storiesImportant = v) } } }
            }
            NotifyType.REACTIONS -> {
                fun from(on: Boolean, contacts: Boolean) = if (!on) t("아무도 안 받음", "Nobody") else if (contacts) t("내 연락처", "My Contacts") else t("모든 사람", "Everyone")
                NotifyCheckRow(t("내 메시지에 달린 반응", "Reactions to my messages"), from(p.reactMessages, p.reactMessagesContacts), null, p.reactMessages, onOpen = { dialog = "reactMessages" }) { v -> Notifies.update { it.copy(reactMessages = v) } }
                RowDivider(20.dp)
                NotifyCheckRow(t("내 스토리에 달린 반응", "Reactions to my stories"), from(p.reactStories, p.reactStoriesContacts), null, p.reactStories, onOpen = { dialog = "reactStories" }) { v -> Notifies.update { it.copy(reactStories = v) } }
            }
            else -> CheckRow(
                when (type) { NotifyType.PRIVATE -> t("개인 대화의 새 메시지", "New Messages in Private Chats"); NotifyType.GROUP -> t("그룹의 새 메시지", "New Messages in Groups"); else -> t("채널의 새 메시지", "New Messages in Channels") },
                null, tp.on(now()),
            ) { v -> Notifies.update { it.withType(type) { x -> x.copy(offUntil = if (v) 0 else Long.MAX_VALUE / 2) } } }
        }
    }
    if (type == NotifyType.STORIES) Caption(t("가장 자주 대화하는 5명의 스토리 알림을 자동으로 켜요.", "Automatically enable story notifications from 5 users you contact most frequently."))
    CardGroup(title = t("설정", "Settings")) {
        when (type) {
            NotifyType.STORIES -> CheckRow(t("보낸 사람 이름 보이기", "Show Senders Name"), null, !p.storiesHideSenders) { v -> Notifies.update { it.copy(storiesHideSenders = !v) } }
            NotifyType.REACTIONS -> CheckRow(t("보낸 사람 이름 보이기", "Show Senders Name"), null, p.reactPreview) { v -> Notifies.update { it.copy(reactPreview = v) } }
            else -> CheckRow(t("메시지 미리보기", "Message Preview"), null, tp.preview) { v -> Notifies.update { it.withType(type) { x -> x.copy(preview = v) } } }
        }
        RowDivider(20.dp)
        ValueRow(t("소리", "Sound"), soundLabel(tp.sound)) { dialog = "sound" }
        if (expanded) {
            RowDivider(20.dp)
            LedRow(t("LED 색", "LED Color"), tp.led) { dialog = "led" }
            RowDivider(20.dp)
            ValueRow(t("진동", "Vibrate"), vibrateLabel(tp.vibrate)) { dialog = "vibrate" }
            if (type == NotifyType.PRIVATE || type == NotifyType.GROUP) {
                RowDivider(20.dp)
                ValueRow(t("팝업 알림", "Popup Notifications"), popupLabel(tp.popup)) { dialog = "popup" }
            }
            RowDivider(20.dp)
            ValueRow(t("중요도", "Importance"), priorityLabel(tp.priority)) { dialog = "priority" }
        }
        RowDivider(20.dp)
        SettingsRow(if (expanded) t("간단히", "Less Options") else t("더 보기", "More Options"), titleColor = MaterialTheme.colorScheme.primary, onClick = { expanded = !expanded })
    }
    if (type != NotifyType.REACTIONS) {
        val ex = Notify.exceptions(p, state.chats, type, now())
        CardGroup {
            SettingsRow(t("예외 추가", "Add an Exception"), null, Icons.Outlined.PersonAddAlt, titleColor = MaterialTheme.colorScheme.primary, onClick = { picking = true })
            ex.forEach { c ->
                RowDivider(70.dp)
                ExceptionRow(c, p) { nav.push(Route.Settings("notify-chat/${c.id}")) }
            }
        }
        if (ex.isNotEmpty()) CardGroup { SettingsRow(t("모든 예외 삭제", "Delete All Exceptions"), titleColor = extra.danger, onClick = { dialog = "deleteAll" }) }
        if (ex.isEmpty()) Caption(t("알림 설정을 바꾼 대화가 여기에 모여요.\n\n대화 정보에서 ‘알림’을 고르면 대화마다 알림을 바꿀 수 있어요.", "This section will list all chats with non-default notification settings.\n\nYou can customize notifications for a chat by opening its profile and choosing 'Notifications'."))
        if (picking) ChatPickDialog(state.chats.filter { Notify.typeOf(it) == type && it.id !in ex.map { e -> e.id } }, { picking = false }) { c -> picking = false; nav.push(Route.Settings("notify-chat/${c.id}?new")) }
    }
    when (dialog) {
        "sound" -> SoundDialog(tp.sound, { dialog = null }) { s -> Notifies.update { it.withType(type) { x -> x.copy(sound = s) } } }
        "vibrate" -> RadioDialog(t("진동", "Vibrate"), Notify.VIBRATE_GLOBAL.map(::vibrateLabel), Notify.VIBRATE_GLOBAL.indexOf(tp.vibrate), { dialog = null }) { i -> Notifies.update { it.withType(type) { x -> x.copy(vibrate = Notify.VIBRATE_GLOBAL[i]) } } }
        "popup" -> RadioDialog(t("팝업 알림", "Popup Notifications"), Notify.POPUP.map(::popupLabel), tp.popup, { dialog = null }) { i -> Notifies.update { it.withType(type) { x -> x.copy(popup = i) } } }
        "priority" -> RadioDialog(t("중요도", "Importance"), Notify.PRIORITY_GLOBAL.map(::priorityLabel), Notify.PRIORITY_GLOBAL.indexOf(if (tp.priority == 2) 1 else tp.priority), { dialog = null }) { i -> Notifies.update { it.withType(type) { x -> x.copy(priority = Notify.PRIORITY_GLOBAL[i]) } } }
        "led" -> LedDialog(tp.led, { dialog = null }) { c -> Notifies.update { it.withType(type) { x -> x.copy(led = c) } } }
        "reactMessages", "reactStories" -> {
            val stories = dialog == "reactStories"
            val on = if (stories) p.reactStories else p.reactMessages
            val contacts = if (stories) p.reactStoriesContacts else p.reactMessagesContacts
            RadioDialog(t("반응 알림 받기", "Notify me about reactions"), listOf(t("모든 사람", "Everyone"), t("내 연락처", "My Contacts")), if (!on) -1 else if (contacts) 1 else 0, { dialog = null }) { i ->
                Notifies.update { if (stories) it.copy(reactStories = true, reactStoriesContacts = i == 1) else it.copy(reactMessages = true, reactMessagesContacts = i == 1) }
            }
        }
        "deleteAll" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(t("모든 예외 삭제", "Delete all exceptions")) },
            text = { Text(t("모든 예외를 삭제할까요?", "Are you sure you want to delete all exceptions?")) },
            confirmButton = {
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                TextButton(onClick = {
                    dialog = null
                    val ex = Notify.exceptions(p, state.chats, type, now())
                    Notifies.update { pr -> ex.fold(pr) { acc, c -> acc.copy(chats = acc.chats - c.id) } }
                    scope.launch { ex.filter { it.muted }.forEach { model.unmute(it.id) } }
                }) { Text(t("삭제", "Delete"), color = extra.danger, fontWeight = FontWeight.Medium) }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text(t("취소", "Cancel")) } },
        )
    }
}

/** An exception: photo, name, and what differs (UserCell.setException:370-420). */
@Composable
private fun ExceptionRow(c: Chat, p: NotifyPrefs, onClick: () -> Unit) {
    val cn = p.chats[c.id]
    val n = now()
    val label = when {
        c.muted && c.mutedUntil != null -> t("${untilLabel(c.mutedUntil!! - n)} 후", "In ${untilLabel(c.mutedUntil!! - n)}")
        c.muted || cn?.notify == false -> t("알림 끔", "Muted")
        cn?.custom == true -> t("사용자 지정", "Custom")
        else -> t("알림 켬", "Unmuted")
    }
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).height(58.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(c.title, c.id, 42.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(c.title, style = TgText.dialogName, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(label, style = TgText.settingsValue, color = extra.muted)
        }
    }
}

/**
 * One chat (ProfileNotificationsActivity.updateRows:158-230): General
 * (Notifications for a new exception, Message Preview, Sound, Vibrate,
 * Smart Notifications for groups, Importance), Popup, Voice calls (private
 * chats), LED, Reset.
 */
@Composable
internal fun ChatNotifyPage(model: AppModel, nav: TreeNav, state: UiState, chatId: String, adding: Boolean) {
    val p by Notifies.state.collectAsState()
    val chat = state.chats.firstOrNull { it.id == chatId } ?: return
    val c = p.chat(chatId)
    val type = Notify.typeOf(chat)
    var dialog by remember { mutableStateOf<String?>(null) }
    fun edit(change: (ChatNotify) -> ChatNotify) = Notifies.update { it.withChat(chatId) { x -> change(x).copy(custom = true) } }
    if (adding) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(chat.title, chat.id, 46.dp)
            Spacer(Modifier.width(12.dp))
            Column { Text(chat.title, style = TgText.dialogName); Text(t("새 예외", "New Exception"), style = TgText.settingsValue, color = extra.muted) }
        }
    }
    CardGroup(title = t("일반", "General")) {
        if (adding) {
            CheckRow(t("알림", "Notifications"), null, c.notify ?: true) { v -> Notifies.update { it.withChat(chatId) { x -> x.copy(notify = v) } } }
            RowDivider(20.dp)
        }
        CheckRow(t("메시지 미리보기", "Message Preview"), null, c.preview) { v -> edit { it.copy(preview = v) } }
        RowDivider(20.dp)
        ValueRow(t("소리", "Sound"), soundLabel(c.sound)) { dialog = "sound" }
        RowDivider(20.dp)
        ValueRow(t("진동", "Vibrate"), vibrateLabel(c.vibrate)) { dialog = "vibrate" }
        if (type != NotifyType.PRIVATE) {
            RowDivider(20.dp)
            ValueRow(t("똑똑한 알림", "Smart Notifications"), if (c.smartCount == 0) t("사용 안 함", "Disabled") else "${c.smartCount} / ${minutes(c.smartDelay / 60)}") { dialog = "smart" }
        }
        RowDivider(20.dp)
        ValueRow(t("중요도", "Importance"), priorityLabel(c.priority)) { dialog = "priority" }
    }
    Caption(t("중요도가 높은 알림은 방해 금지 모드에서도 울려요.", "Higher priority notifications will work even if your phone is in Do Not Disturb mode."))
    if (type != NotifyType.CHANNEL) {
        CardGroup(title = t("팝업 알림", "Popup notifications")) {
            RadioRow(t("사용", "Enabled"), c.popup == 1) { edit { it.copy(popup = 1) } }
            RowDivider(20.dp)
            RadioRow(t("사용 안 함", "Disabled"), c.popup == 2) { edit { it.copy(popup = 2) } }
        }
        Caption(t("이 연락처의 새 메시지가 Secretgram을 쓰지 않을 때도 화면에 떠요.", "New messages from this contact will appear on your screen when you are not using Secretgram."))
    }
    if (type == NotifyType.PRIVATE) {
        CardGroup(title = t("음성 통화", "Voice calls")) {
            ValueRow(t("진동", "Vibrate"), vibrateLabel(c.callsVibrate)) { dialog = "callsVibrate" }
            RowDivider(20.dp)
            ValueRow(t("벨소리", "Ringtone"), soundLabel(c.ringtone)) { dialog = "ringtone" }
        }
        Caption(t("이 연락처가 전화할 때 울릴 벨소리를 정할 수 있어요.", "You can customize the ringtone used when this contact calls you on Secretgram."))
    }
    CardGroup(title = "LED") { LedRow(t("색", "Color"), c.led) { dialog = "led" } }
    Caption(t("LED는 일부 기기에서 새 메시지를 알려 주는 작은 불빛이에요.", "LED is a small blinking light on some devices that is used to indicate new messages."))
    if (!adding) CardGroup { SettingsRow(t("기본 설정으로 되돌리기", "Reset to default settings"), titleColor = extra.danger, onClick = { dialog = "reset" }) }
    else CardGroup { SettingsRow(t("저장", "Save"), titleColor = MaterialTheme.colorScheme.primary, onClick = { Notifies.update { it.withChat(chatId) { x -> x.copy(notify = x.notify ?: true, custom = true) } }; nav.pop() }) }
    when (dialog) {
        "sound" -> SoundDialog(c.sound, { dialog = null }) { s -> edit { it.copy(sound = s) } }
        "ringtone" -> SoundDialog(c.ringtone, { dialog = null }) { s -> edit { it.copy(ringtone = s) } }
        "vibrate" -> RadioDialog(t("진동", "Vibrate"), Notify.VIBRATE_CHAT.map(::vibrateLabel), Notify.VIBRATE_CHAT.indexOf(c.vibrate), { dialog = null }) { i -> edit { it.copy(vibrate = Notify.VIBRATE_CHAT[i]) } }
        "callsVibrate" -> RadioDialog(t("진동", "Vibrate"), Notify.VIBRATE_CHAT.map(::vibrateLabel), Notify.VIBRATE_CHAT.indexOf(c.callsVibrate), { dialog = null }) { i -> edit { it.copy(callsVibrate = Notify.VIBRATE_CHAT[i]) } }
        "priority" -> RadioDialog(t("중요도", "Importance"), Notify.PRIORITY_CHAT.map(::priorityLabel), Notify.PRIORITY_CHAT.indexOf(if (c.priority == 2) 1 else c.priority), { dialog = null }) { i -> edit { it.copy(priority = Notify.PRIORITY_CHAT[i]) } }
        "led" -> LedDialog(c.led, { dialog = null }) { v -> edit { it.copy(led = v) } }
        "smart" -> SmartDialog(c.smartCount, c.smartDelay, { dialog = null }) { n, s -> edit { it.copy(smartCount = n, smartDelay = s) } }
        "reset" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(t("알림 초기화", "Reset notifications")) },
            text = { Text(t("이 대화의 알림 설정을 기본값으로 되돌릴까요?", "Are you sure you want to reset notification settings to default?")) },
            confirmButton = { TextButton(onClick = { dialog = null; Notifies.update { it.copy(chats = it.chats - chatId) } }) { Text(t("초기화", "Reset"), color = extra.danger, fontWeight = FontWeight.Medium) } },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text(t("취소", "Cancel")) } },
        )
    }
}

/** The chat info row that opens [ChatNotifyPage] ("Notifications" → "Customize"). */
@Composable
fun ChatNotifyRow(nav: TreeNav, chat: Chat) {
    val p by Notifies.state.collectAsState()
    val c = p.chats[chat.id]
    CardGroup {
        SettingsRow(t("알림", "Notifications"),
            when { chat.muted -> t("알림 끔", "Muted"); c?.custom == true -> t("사용자 지정", "Custom"); else -> t("기본값", "Default") },
            Icons.Rounded.Notifications, TreeColors.TileRed, onClick = { nav.push(Route.Settings("notify-chat/${chat.id}")) })
    }
}

// --- rows and dialogs shared by the B5 settings screens ---

/** NotificationsCheckCell (64 dp, grey icon, value under, a line and a switch on the right). */
@Composable
internal fun NotifyCheckRow(title: String, value: String, icon: ImageVector?, checked: Boolean, line: Boolean = true, onOpen: () -> Unit, onCheck: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(onClick = onOpen).heightIn(min = 64.dp).padding(start = if (icon != null) 20.dp else 21.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, tint = extra.muted, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(20.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = TgText.settingsTitle)
                Text(value, style = TgText.settingsValue, color = extra.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (line) Box(Modifier.width(1.dp).height(32.dp).background(extra.divider))
        Box(Modifier.clickable { onCheck(!checked) }.padding(start = 14.dp, end = 18.dp), contentAlignment = Alignment.Center) {
            Switch(checked, onCheck, colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary))
        }
    }
}

/** TextCheckCell: a title (and description) with a switch, no icon. */
@Composable
internal fun CheckRow(title: String, desc: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }.heightIn(min = if (desc != null) 64.dp else 50.dp).padding(start = 21.dp, end = 18.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = TgText.settingsTitle, color = if (enabled) MaterialTheme.colorScheme.onSurface else extra.muted)
            if (desc != null) Text(desc, style = TgText.settingsValue, color = extra.muted)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked, onChange, enabled = enabled, colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary))
    }
}

/** TextSettingsCell: a title and its value on the right, in blue. */
@Composable
internal fun ValueRow(title: String, value: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 50.dp).padding(start = 21.dp, end = 21.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = TgText.settingsTitle, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(value, style = TgText.settingsTitle, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun RadioRow(title: String, on: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 50.dp).padding(start = 8.dp, end = 21.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(on, onClick, colors = RadioButtonDefaults.colors(selectedColor = MaterialTheme.colorScheme.primary))
        Spacer(Modifier.width(8.dp))
        Text(title, style = TgText.settingsTitle)
    }
}

@Composable
private fun LedRow(title: String, color: Int, onClick: () -> Unit) {
    val shown = Notify.LED_SHOWN.getOrNull(Notify.LED_SAVED.indexOf(color)) ?: color
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 50.dp).padding(start = 21.dp, end = 21.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = TgText.settingsTitle, modifier = Modifier.weight(1f))
        Box(Modifier.size(24.dp).clip(CircleShape).background(Color(shown)))
    }
}

/** A list of choices with radio buttons (the reference's RadioColorCell dialogs). */
@Composable
internal fun RadioDialog(title: String, options: List<String>, selected: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEachIndexed { i, o -> RadioRow(o, i == selected) { onPick(i); onDismiss() } }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("취소", "Cancel")) } },
    )
}

/** The sound picker (NotificationsSoundActivity, System tones: No sound, Default). */
@Composable
private fun SoundDialog(current: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val opts = listOf(Notify.SOUND_NONE, Notify.SOUND_DEFAULT)
    RadioDialog(t("알림 소리", "Notification Sound"), opts.map(::soundLabel), opts.indexOf(current), onDismiss) { i -> onPick(opts[i]) }
}

@Composable
private fun LedDialog(current: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("LED 색", "LED Color")) },
        text = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Notify.LED_SAVED.forEachIndexed { i, c ->
                    Box(Modifier.size(28.dp).clip(CircleShape).background(Color(Notify.LED_SHOWN[i])).clickable { onPick(c); onDismiss() }, contentAlignment = Alignment.Center) {
                        if (c == current) Box(Modifier.size(10.dp).clip(CircleShape).background(Color.White))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("취소", "Cancel")) } },
    )
}

/** Smart notifications: sound at most N times within M minutes (AlertsCreator.createSoundFrequencyPickerDialog). */
@Composable
private fun SmartDialog(count: Int, delay: Int, onDismiss: () -> Unit, onPick: (Int, Int) -> Unit) {
    var n by remember { mutableStateOf(if (count == 0) 2 else count) }
    var m by remember { mutableStateOf((delay / 60).coerceAtLeast(1)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("똑똑한 알림", "Smart Notifications")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t("소리는 최대", "Sound at most"))
                Stepper("$n " + t("번", if (n == 1) "time" else "times"), { n = (n - 1).coerceAtLeast(1) }, { n = (n + 1).coerceAtMost(10) })
                Text(t("이 시간 안에", "within"))
                Stepper(minutes(m), { m = (m - 1).coerceAtLeast(1) }, { m = (m + 1).coerceAtMost(10) })
            }
        },
        confirmButton = { TextButton(onClick = { onPick(n, m * 60); onDismiss() }) { Text(t("확인", "OK"), fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = { onPick(0, delay); onDismiss() }) { Text(t("사용 안 함", "Disable")) } },
    )
}

@Composable
private fun Stepper(label: String, minus: () -> Unit, plus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = minus) { Text("−") }
        Text(label, style = TgText.settingsTitle, modifier = Modifier.width(120.dp))
        TextButton(onClick = plus) { Text("+") }
    }
}

/** Picks a chat for a new exception (the reference opens its chat picker). */
@Composable
internal fun ChatPickDialog(chats: List<Chat>, onDismiss: () -> Unit, onPick: (Chat) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("대화 고르기", "Select Chat")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (chats.isEmpty()) Text(t("고를 대화가 없어요", "No chats to choose"), color = extra.muted)
                chats.forEach { c ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(c) }.height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(c.title, c.id, 36.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(c.title, style = TgText.dialogName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("취소", "Cancel")) } },
    )
}
