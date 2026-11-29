package app.tree.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Help
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tree.shared.AppModel
import app.tree.shared.UiState
import app.tree.shared.cleanStorage
import kotlinx.coroutines.launch

/**
 * The top of 설정 (reference SettingsActivity): action bar with search, QR and ⋮ → Log out, then
 * the big header — a 90 dp photo (top 26 dp, centred) with the 32 dp camera button 60 dp right
 * and down of its corner, the name in 22 sp at 126 dp and the @username in 13 sp at 156 dp
 * (SettingsActivity.java:370-457, 658-676).
 */
@Composable
internal fun SettingsTop(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, query: String?, onQuery: (String?) -> Unit) {
    val scope = rememberCoroutineScope()
    var more by remember { mutableStateOf(false) }
    if (query != null) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SearchField(query, { onQuery(it) }, t("검색", "Search")) }
            IconButton(onClick = { onQuery(null) }) { Icon(Icons.Rounded.Close, t("닫기", "Close")) }
        }
        return
    }
    Row(Modifier.fillMaxWidth().height(Dims.actionBar).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        // The main tab has no back: the left button is the QR code (SettingsActivity.java:271).
        IconButton(onClick = { nav.tab = Tab.PROFILE }) { Icon(Icons.Rounded.QrCode2, t("QR 코드", "QR Code")) }
        Spacer(Modifier.weight(1f))
        IconButton(onClick = { onQuery("") }) { Icon(Icons.Rounded.Search, t("검색", "Search")) }
        Box {
            IconButton(onClick = { more = true }) { Icon(Icons.Rounded.MoreVert, t("더 보기", "More")) }
            DropdownMenu(more, { more = false }) {
                DropdownMenuItem({ Text(t("로그아웃", "Log out")) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Logout, null) }, onClick = { more = false; nav.push(Route.Settings("logout")) })
            }
        }
    }
    val myPhoto = rememberPhoto(platform, "me", model.rich.state.collectAsState().value.myPhoto?.bytes, 256)
    val username by produceState<String?>(null, state.usernameLink) { value = runCatching { model.session?.username() }.getOrNull() }
    Column(Modifier.fillMaxWidth().height(188.dp - Dims.actionBar), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(90.dp + 34.dp - 30.dp)) {
            Box(Modifier.size(90.dp).clip(CircleShape).clickable { nav.tab = Tab.PROFILE }) { Avatar(state.name, state.account, 90.dp, image = myPhoto) }
            // Camera button: 32 dp circle in the page colour, a 30 dp blue circle inside.
            Box(
                Modifier.offset(60.dp, 60.dp).size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.background).padding(1.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary).clickable {
                        platform.pickImage { b, m -> scope.launch { if (model.rich.setPhoto(b, m)) model.notice(t("사진을 바꿨어요", "Photo updated")) } }
                    },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.PhotoCamera, t("사진 설정", "Set Profile Photo"), tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp)) }
        }
        Spacer(Modifier.height(8.dp))
        Text(state.name, fontSize = 22.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 16.dp))
        Text(username?.let { "@$it" } ?: "", fontSize = 13.sp, color = extra.muted, maxLines = 1)
    }
}

/** One thing settings search can find: its name, where it is, and how to go there (ProfileActivity.SearchAdapter.SearchResult). */
internal data class SettingHit(val title: String, val path: String, val go: (TreeNav) -> Unit)

/** Every setting by name, in the order of the pages (reference onCreateSearchArray). */
internal fun settingsIndex(): List<SettingHit> {
    val set = t("설정", "Settings")
    fun page(p: String, name: String) = SettingHit(name, set, { it.push(Route.Settings(p)) })
    fun row(p: String, parent: String, name: String) = SettingHit(name, "$set > $parent", { it.push(Route.Settings(p)) })
    val chat = t("대화 설정", "Chat Settings"); val priv = t("개인정보 및 보안", "Privacy & Security"); val notif = t("알림", "Notifications")
    val data = t("데이터 및 저장공간", "Data and Storage"); val folders = t("대화 폴더", "Chat Folders"); val acc = t("계정", "Account")
    return listOf(
        page("account", acc), row("account", acc, t("아이디", "Username")), row("account", acc, t("복구 문구", "Recovery phrase")), row("account", acc, t("계정 삭제", "Delete account")),
        row("logout", acc, t("로그아웃", "Log out")),
        page("chats", chat), row("chats", chat, t("메시지 글자 크기", "Message text size")),
        SettingHit(t("대화 배경 바꾸기", "Change Chat Background"), "$set > $chat", { it.push(Route.Wallpapers()) }),
        row("chats", chat, t("색 테마", "Color theme")), row("themes", chat, t("테마 둘러보기", "Browse Themes")), row("chats", chat, t("메시지 모서리", "Message corners")),
        row("chats", chat, t("대화 목록 보기", "Chat list view")), row("chats", chat, t("대화 목록 밀기", "Chat list swipe gesture")),
        row("night", chat, t("자동 밤 모드", "Auto-Night Mode")), row("power", chat, t("애니메이션", "Animations")), row("chats", chat, t("거리 단위", "Distance Units")),
        row("chats", chat, t("Enter로 보내기", "Send by Enter")), row("chats", chat, t("링크 미리보기", "Link previews")), row("chats", chat, t("임시 저장", "Drafts")),
        page("privacy", priv), row("privacy", priv, t("읽음 표시", "Read receipts")), row("privacy", priv, t("마지막 접속 표시", "Last seen")),
        row("privacy", priv, t("입력 중 표시", "Typing indicator")), row("privacy", priv, t("그룹 초대", "Groups")), row("privacy", priv, t("메시지 요청함", "Message requests")),
        row("privacy", priv, t("앱 잠금", "App lock")), row("privacy", priv, t("모든 대화 키 새로 고침", "Refresh keys in all chats")),
        page("notifications", notif), row("notifications", notif, t("알림에 내용 보이기", "Show text in notifications")),
        page("data", data), row("data", data, t("자동 다운로드", "Auto-download")), row("data", data, t("저장 공간 자동 정리", "Auto clean storage")),
        page("folders", folders), row("folders", folders, t("새 폴더", "Create New Folder")), row("folders", folders, t("폴더 태그 보이기", "Show Folder Tags")),
        page("devices", t("기기", "Devices")), page("power", t("절전", "Power Saving")), page("language", t("언어", "Language")),
        page("archive", t("보관함 설정", "Archive Settings")), page("ghost", t("고스트 모드", "Ghost Mode")), page("premium", "Secretgram Premium"),
        page("faq", t("Secretgram 자주 묻는 질문", "Secretgram FAQ")), page("policy", t("개인정보 처리방침", "Privacy Policy")),
    )
}

/** Recent searches (SettingsRecent), newest first, for this run of the app. */
internal val recentSettingHits = mutableStateListOf<String>()

/** Search results, or the recent ones while empty (ProfileActivity.SearchAdapter). */
@Composable
internal fun SettingsSearchResults(nav: TreeNav, query: String) {
    val all = remember(app.tree.shared.Strings.lang) { settingsIndex() }
    val q = query.trim()
    val hits = if (q.isEmpty()) recentSettingHits.mapNotNull { r -> all.firstOrNull { it.title == r } }
        else all.filter { h -> h.title.contains(q, ignoreCase = true) || q.split(' ').filter { it.isNotBlank() }.all { w -> h.title.split(' ').any { it.startsWith(w, ignoreCase = true) } } }
    if (q.isNotEmpty() && hits.isEmpty()) { EmptyState(Icons.Rounded.Search, t("결과가 없어요", "No results found"), ""); return }
    if (hits.isEmpty()) return
    CardGroup(title = if (q.isEmpty()) t("최근 검색", "Recent searches") else null) {
        hits.forEach { h ->
            SettingsRow(h.title, h.path, onClick = {
                recentSettingHits.remove(h.title); recentSettingHits.add(0, h.title)
                while (recentSettingHits.size > 20) recentSettingHits.removeAt(recentSettingHits.lastIndex)
                h.go(nav)
            })
        }
    }
}

/**
 * Log out (reference LogoutActivity): "Alternative options" first — app lock, clear cache,
 * contact support — then Log out. Adding another account (no multi-account yet) and changing
 * the phone number (no phone numbers) are not offered. Here logging out closes this device's
 * profile; it stays encrypted on the device and opens again with its passphrase.
 */
@Composable
internal fun LogoutPage(model: AppModel, nav: TreeNav) {
    val scope = rememberCoroutineScope()
    var sure by remember { mutableStateOf(false) }
    val addAccount = rememberAddAccount(nav)
    val accounts = LocalAccounts.current
    CardGroup(title = t("다른 방법", "Alternative options")) {
        // AddAnotherAccount first while fewer than 4 accounts (LogoutActivity.java:81-85, 272).
        if (accounts == null || accounts.canShowAdd) SettingsRow(t("다른 계정 추가", "Add another account"), t("다른 Secretgram 계정을 연결하고 쉽게 바꿔 가며 써요.", "Connect other Secretgram accounts and easily switch between them."), Icons.Rounded.PersonAdd, TreeColors.TileBlue, onClick = addAccount)
        SettingsRow(t("앱 잠금 설정", "Set a Passcode"), t("다른 사람이 앱을 열 수 없게 잠가요.", "Lock the app so that others can't open it."), Icons.Rounded.Lock, TreeColors.TileGreen, onClick = { nav.push(Route.Settings("privacy")) })
        SettingsRow(t("캐시 지우기", "Clear Cache"), t("기기 공간을 비워요. 대화는 그대로예요.", "Free up disk space on your device; your chats stay."), Icons.Rounded.CleaningServices, TreeColors.TileOrange, onClick = {
            scope.launch { model.cleanStorage()?.let { model.notice(t("정리했어요", "Cleaned up")) } }
        })
        SettingsRow(t("문의하기", "Contact Support"), t("문제를 알려 주세요. 보통 로그아웃은 도움이 안 돼요.", "Tell us about any issues; logging out doesn't usually help."), Icons.Rounded.Help, TreeColors.TileBlue, onClick = { nav.push(Route.BotFather) })
    }
    CardGroup {
        SettingsRow(t("로그아웃", "Log out"), null, titleColor = extra.danger, onClick = { sure = true })
    }
    Caption(t("로그아웃하면 이 기기에서 대화가 닫혀요. 다시 열려면 기기 잠금 문장이 필요해요.", "Logging out closes your chats on this device; its passphrase opens them again."))
    if (sure) AlertDialog(
        onDismissRequest = { sure = false },
        title = { Text(t("로그아웃", "Log out")) },
        text = { Text(t("정말 로그아웃할까요?\n\n다른 기기에서는 계속 쓸 수 있어요.", "Are you sure you want to log out?\n\nYou can keep using Secretgram on your other devices."), textAlign = TextAlign.Start) },
        confirmButton = { TextButton(onClick = { sure = false; scope.launch { model.logOut(); nav.home() } }) { Text(t("로그아웃", "Log out"), color = extra.danger, fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = { sure = false }) { Text(t("취소", "Cancel")) } },
    )
}
