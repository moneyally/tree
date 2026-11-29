package app.tree.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.runtime.produceState
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.KeyOff
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Label
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Pageview
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tree.shared.AppModel
import app.tree.shared.Lang
import app.tree.shared.Strings
import app.tree.shared.UiState
import app.tree.shared.cleanStorage
import app.tree.shared.qr.CodeKind
import kotlinx.coroutines.launch
import uniffi.tree_ffi.Feature

/** What each user setting is called and what it does, in plain words. */
private data class Meta(val ko: String, val en: String, val koDesc: String, val enDesc: String, val icon: ImageVector, val tile: Color)

private val META = mapOf(
    "user.read_receipts" to Meta("읽음 표시", "Read receipts", "끄면 상대가 읽었는지도 안 보여요", "Off: you see no reads either", Icons.Rounded.DoneAll, TreeColors.TileBlue),
    "user.typing" to Meta("입력 중 표시", "Typing indicator", "입력 중 표시를 주고받아요", "Share that you are typing", Icons.Rounded.Keyboard, TreeColors.TileSky),
    "user.last_seen" to Meta("마지막 접속 표시", "Last seen", "끄면 상대 접속 시간도 안 보여요", "Off: you see no one\'s either", Icons.Rounded.Schedule, TreeColors.TileIndigo),
    "user.link_preview" to Meta("링크 미리보기", "Link previews", "보내는 기기에서만 만들어요", "Made by the sender only", Icons.Rounded.Link, TreeColors.TileTeal),
    "user.message_requests" to Meta("메시지 요청함", "Message requests", "모르는 사람은 요청함으로 먼저", "Strangers land in requests", Icons.Rounded.MailOutline, TreeColors.TileAmber),
    "user.stranger_block" to Meta("모르는 사람 막기", "Block strangers", "모르는 사람 대화를 받지 않아요", "Refuse chats from strangers", Icons.Rounded.Block, TreeColors.TileRed),
    "user.stranger_labels" to Meta("낯선 상대 표시", "Stranger labels", "‘연락처 아님’ 같은 경고 표시", "Warn about strangers", Icons.Rounded.Label, TreeColors.TileOrange),
    "user.group_add" to Meta("그룹 초대", "Groups", "나를 그룹에 넣을 수 있는 사람", "Who can add me to groups", Icons.Rounded.GroupAdd, TreeColors.TileGreen),
    "user.group_safety_notice" to Meta("모르는 그룹 안내", "Unknown group notice", "모르는 그룹에서 주의 안내", "Safety tips in unknown groups", Icons.Rounded.Policy, TreeColors.TileViolet),
    "user.discoverable" to Meta("아이디로 찾기 허용", "Findable by username", "끄면 @아이디로 못 찾아요", "Off: nobody finds your @name", Icons.Rounded.Search, TreeColors.TileBlue),
    "user.app_lock" to Meta("앱 잠금", "App lock", "앱을 나가면 다시 잠가요", "Lock when you leave", Icons.Rounded.Lock, TreeColors.TileGreen),
    "user.app_switcher_blur" to Meta("앱 전환 화면 가리기", "Hide in app switcher", "최근 앱 목록에서 가려요", "Hide in recent apps", Icons.Rounded.Visibility, TreeColors.TileGrey),
    "user.incognito_keyboard" to Meta("키보드 학습 막기", "Incognito keyboard", "키보드가 글을 배우지 않게", "Keyboard does not learn", Icons.Rounded.Keyboard, TreeColors.TileGrey),
    "user.pc_screen_security" to Meta("PC 화면 보호", "Computer screen protection", "PC 화면 캡처에 안 찍히게", "Keep chats out of captures", Icons.Rounded.Screenshot, TreeColors.TileGrey),
    "user.notification_content" to Meta("알림에 내용 보이기", "Show text in notifications", "끄면 알림에 이름만 보여요", "Off: names only", Icons.Rounded.Notifications, TreeColors.TileRed),
    "user.auto_download" to Meta("자동 다운로드", "Auto-download", "고른 네트워크에서 자동으로 받아요", "On chosen networks", Icons.Rounded.Download, TreeColors.TileBlue),
    "user.storage_clean" to Meta("저장 공간 자동 정리", "Auto clean storage", "오래된 받은 파일을 지워요", "Delete old downloads", Icons.Rounded.CleaningServices, TreeColors.TileOrange),
    "user.search_index" to Meta("기기 안 검색", "On-device search", "색인은 이 기기에만 있어요", "Index stays on this device", Icons.Rounded.Pageview, TreeColors.TileTeal),
    "user.drafts" to Meta("임시 저장", "Drafts", "보내지 않은 글을 남겨둬요", "Keep unsent text", Icons.Rounded.Edit, TreeColors.TileAmber),
    "user.folders" to Meta("대화 폴더", "Chat folders", "대화를 폴더별로 정리해요", "Sort chats into folders", Icons.Rounded.Folder, TreeColors.TileBlue),
    "user.default_folders" to Meta("기본 폴더", "Default folders", "안 읽음 · 1:1 · 그룹 폴더", "Unread · 1:1 · Groups", Icons.Rounded.Folder, TreeColors.TileSky),
    "user.quiet_folder" to Meta("조용한 대화 폴더", "Quiet folder", "알림 끈 대화를 따로 모아요", "Muted chats in one place", Icons.Rounded.Folder, TreeColors.TileGrey),
    "user.profile_photo_visibility" to Meta("프로필 사진", "Profile photos", "프로필 사진을 볼 수 있는 사람", "Who sees your photo", Icons.Rounded.Photo, TreeColors.TilePink),
    "user.username_link" to Meta("아이디 링크·QR", "Username link & QR", "링크·QR로 친구 추가", "Add by link or QR", Icons.Rounded.QrCode2, TreeColors.TileIndigo),
    "user.peek" to Meta("안 읽고 보기", "Peek", "읽음 표시 없이 미리 보기", "Preview without a receipt", Icons.Rounded.Visibility, TreeColors.TileViolet),
    "user.ghost_no_read" to Meta("읽음 안 보내기", "Don't send read receipts", "읽어도 상대에게 읽음 표시가 가지 않아요", "Others don't see that you read", Icons.Rounded.DoneAll, TreeColors.TileBlue),
    "user.ghost_no_typing" to Meta("입력 중 안 보내기", "Don't send typing", "글을 써도 입력 중 표시가 가지 않아요", "Others don't see you typing", Icons.Rounded.Keyboard, TreeColors.TileSky),
    "user.ghost_offline" to Meta("오프라인으로 보이기", "Appear offline", "앱을 켜도 접속 중으로 보이지 않아요", "You never show as online", Icons.Rounded.VisibilityOff, TreeColors.TileIndigo),
    "user.ghost_keep_deleted" to Meta("지운 메시지 보기", "Keep deleted messages", "상대가 지운 메시지를 흐리게 남겨요 (이 기기에만)", "What others delete stays, faded (this device only)", Icons.Rounded.Delete, TreeColors.TileRed),
    "user.ghost_keep_edits" to Meta("수정 기록 보기", "Keep edit history", "수정 전 글을 남겨요. ‘수정됨’을 누르면 보여요", "Earlier versions; tap \u2018edited\u2019", Icons.Rounded.Edit, TreeColors.TileAmber),
    "user.unarchive_on_message" to Meta("새 메시지 오면 꺼내기", "Unarchive on new message", "끄면 알림 켠 대화도 보관함에 그대로", "Off: chats stay archived", Icons.Rounded.Unarchive, TreeColors.TileBlue),
    "user.archive_non_contacts" to Meta("모르는 사람 대화 자동 보관", "Archive non-contacts", "연락처가 아닌 사람의 새 대화는 보관함으로", "New chats from non-contacts go to the archive", Icons.Rounded.Archive, TreeColors.TileGrey),
    "user.note_to_self" to Meta("나에게 메모", "Note to self", "나만 보는 대화방", "A chat only you see", Icons.Rounded.Edit, TreeColors.TileGreen),
)

private val PAGES = mapOf(
    "privacy" to listOf("user.read_receipts", "user.last_seen", "user.typing", "user.discoverable", "user.group_add", "user.message_requests", "user.stranger_block", "user.stranger_labels", "user.group_safety_notice", "user.profile_photo_visibility", "user.username_link"),
    "security" to listOf("user.app_lock", "user.app_switcher_blur", "user.incognito_keyboard", "user.pc_screen_security"),
    "notifications" to listOf("user.notification_content"),
    "chats" to listOf("user.link_preview", "user.drafts", "user.peek", "user.note_to_self", "user.search_index"),
    "data" to listOf("user.auto_download", "user.storage_clean"),
    "ghost" to listOf("user.ghost_no_read", "user.ghost_no_typing", "user.ghost_offline", "user.ghost_keep_deleted", "user.ghost_keep_edits"),
    "archive" to listOf("user.unarchive_on_message", "user.archive_non_contacts"),
    "folders" to listOf("user.folders", "user.default_folders", "user.quiet_folder"),
)

/** Features the reference privacy rows already show (AccountScreens.kt PrivacySettingsBody). */
private val REFERENCE_ROWS = setOf("user.last_seen", "user.group_add", "user.stranger_block", "user.profile_photo_visibility")

private fun title(p: String) = when (p) {
    "privacy" -> t("개인정보 및 보안", "Privacy & Security")
    "security" -> t("보안", "Security")
    "notifications" -> t("알림과 소리", "Notifications and Sounds")
    "chats" -> t("대화 설정", "Chat Settings")
    "data" -> t("데이터 및 저장공간", "Data and Storage")
    "folders" -> t("대화 폴더", "Chat folders")
    "devices" -> t("기기", "Devices")
    "account" -> t("계정", "Account")
    "language" -> t("언어", "Language")
    "look" -> t("화면", "Appearance")
    "power" -> t("전력 사용", "Power Usage")
    "night" -> t("자동 밤 모드", "Auto-Night Mode")
    "themes" -> t("테마 둘러보기", "Browse Themes")
    "logout" -> t("로그아웃", "Log out")
    "archive" -> t("보관함 설정", "Archive Settings")
    "faq" -> t("자주 묻는 질문", "FAQ")
    "features" -> t("Secretgram 기능", "Secretgram Features")
    "policy" -> t("개인정보 처리방침", "Privacy Policy")
    "ghost" -> t("고스트 모드", "Ghost mode")
    "premium" -> "Secretgram Premium"
    "advanced" -> t("고급: 모든 설정", "Advanced: all settings")
    else -> b5Title(p) ?: p
}

@Composable
fun SettingsHome(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState) {
    LaunchedEffect(Unit) { model.loadFeatures() }
    var query by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 110.dp)) {
        // Action bar (search, QR, ⋮ Log out) and the big header (SettingsActivity), see SettingsExtras.kt.
        SettingsTop(model, platform, nav, state, query) { query = it }
        query?.let { q -> SettingsSearchResults(nav, q); return@Column }
        // The reference app's order (SettingsActivity.fillItems): account, chats,
        // privacy & security, notifications, data, folders, devices, power, language.
        // Suggestion "Your password" (SettingsActivity.java:770-781), TwoStepUi.kt.
        PasswordSuggestionCard(model, nav)
        // The other accounts (SettingsActivity.fillItems 783-789), AccountsUi.kt.
        SettingsAccountsGroup(nav)
        CardGroup {
            SettingsRow(t("계정", "Account"), t("아이디, 소개, 복구 문구", "Username, bio, recovery phrase"), Icons.Rounded.Person, TreeColors.TileBlue, onClick = { nav.push(Route.Settings("account")) })
            SettingsRow(t("대화 설정", "Chat Settings"), t("배경, 밤 모드, 글자 크기", "Wallpaper, night mode, text size"), Icons.Rounded.ChatBubble, TreeColors.TileAmber, onClick = { nav.push(Route.Settings("chats")) })
            SettingsRow(t("개인정보 및 보안", "Privacy & Security"), t("마지막 접속, 앱 잠금, 차단", "Last seen, app lock, blocked"), Icons.Rounded.Key, TreeColors.TileGreen, onClick = { nav.push(Route.Settings("privacy")) })
            SettingsRow(t("알림", "Notifications"), t("소리, 배지, 알림 내용", "Sounds, badges, previews"), Icons.Rounded.Notifications, TreeColors.TileRed, onClick = { nav.push(Route.Settings("notifications")) })
            SettingsRow(t("데이터 및 저장공간", "Data and Storage"), t("미디어 자동 다운로드 설정", "Media download settings"), Icons.Rounded.Storage, TreeColors.TileIndigo, onClick = { nav.push(Route.Settings("data")) })
            SettingsRow(t("대화 폴더", "Chat Folders"), t("대화를 폴더별로 정리", "Sort chats into folders"), Icons.Rounded.Folder, TreeColors.TileSky, onClick = { nav.push(Route.Settings("folders")) })
            SettingsRow(t("기기", "Devices"), t("연결된 기기 관리", "Manage connected devices"), Icons.Rounded.Laptop, TreeColors.TileTeal, onClick = { nav.push(Route.Settings("devices")) })
            SettingsRow(t("절전", "Power Saving"), t("배터리가 적을 때 전력 사용 줄이기", "Reduce power usage on low charge"), Icons.Rounded.BatterySaver, TreeColors.TileOrange, onClick = { nav.push(Route.Settings("power")) })
            SettingsRow(t("언어", "Language"), if (Strings.lang == Lang.KO) "한국어" else "English", Icons.Rounded.Language, TreeColors.TileViolet, onClick = { nav.push(Route.Settings("language")) })
        }
        // The reference app's premium row comes next (SettingsActivity: 0xFFB659FF → 0xFF617CFF).
        CardGroup {
            // Title only, star on 0xFFB659FF → 0xFF617CFF (SettingsActivity.java:815-817).
            SettingsRow("Secretgram Premium", null, Icons.Rounded.Star, TreeColors.TilePink, onClick = { nav.push(Route.Settings("premium")) })
        }
        // Secretgram's own, added after the reference rows.
        CardGroup {
            SettingsRow(t("고스트 모드", "Ghost Mode"), t("읽음·입력 중·접속 숨기기, 지운 메시지 보기", "Hide reads, typing, online; keep deleted"), Icons.Rounded.VisibilityOff, TreeColors.TileGrey, onClick = { nav.push(Route.Settings("ghost")) })
            SettingsRow(t("공개 공간", "Public Spaces"), t("누구나 보는 채널·그룹", "Channels and groups anyone can read"), Icons.Rounded.Public, TreeColors.TileOrange, onClick = { nav.push(Route.Public) })
            SettingsRow(t("BotFather", "BotFather"), t("봇·스티커 팩 만들기", "Make bots and sticker packs"), Icons.Rounded.SmartToy, TreeColors.TileBlue, onClick = { nav.push(Route.BotFather) })
            SettingsRow(t("고급: 모든 설정", "Advanced: All Settings"), t("모든 기능의 적용/해제", "Apply/release every feature"), Icons.Rounded.Tune, TreeColors.TileGrey, onClick = { nav.push(Route.Settings("advanced")) })
        }
        CardGroup(title = t("도움말", "Help")) {
            SettingsRow(t("질문하기", "Ask a Question"), null, Icons.Rounded.ChatBubble, TreeColors.TileAmber, onClick = { nav.push(Route.BotFather) })
            SettingsRow(t("Secretgram 자주 묻는 질문", "Secretgram FAQ"), null, Icons.Rounded.Pageview, TreeColors.TileSky, onClick = { nav.push(Route.Settings("faq")) })
            SettingsRow(t("Secretgram 기능", "Secretgram Features"), null, Icons.Rounded.Tune, TreeColors.TileViolet, onClick = { nav.push(Route.Settings("features")) })
            SettingsRow(t("개인정보 처리방침", "Privacy Policy"), null, Icons.Rounded.Policy, TreeColors.TileGreen, onClick = { nav.push(Route.Settings("policy")) })
        }
        Caption(t("Secretgram은 대화 내용을 서버에 남기지 않아요. 모든 비공개 대화는 끝단 암호화돼요.", "Secretgram keeps no chat content on its server. Every private chat is end-to-end encrypted."))
    }
}

@Composable
fun SettingsPage(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, page: String) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(page) { model.loadFeatures(); if (page == "devices") model.loadDevices() }
    // Full-screen pages of their own (PremiumScreen.kt, PeerColor.kt): "premium", "premium:<feature key>", "peer_color".
    if (page == "premium" || page.startsWith("premium:")) { PremiumScreen(model, nav, state, page.substringAfter(':', "").ifEmpty { null }); return }
    if (page == "peer_color") { PeerColorScreen(model, platform, nav, state); return }
    // Two-step verification (TwoStepUi.kt): its own screens; "two_step_verify" from the "Your password" card.
    if (page == "two_step" || page == "two_step_verify") { TwoStepScreen(model, nav, state, verify = page == "two_step_verify"); return }
    if (page == "passkeys") { PasskeysScreen(model, platform, nav); return }
    // The reference's Account screen (UserInfoActivity), with ours below (AccountScreens.kt).
    if (page == "account") { EditAccountScreen(model, platform, nav, state) { AccountPage(model, nav, state) }; return }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        BackHeader(title(page), { nav.pop() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
            if (B5Pages.handles(page)) B5Pages.Show(model, nav, state, page) else when (page) {
                "account" -> AccountPage(model, nav, state)
                "devices" -> DevicesPage(model, nav, state)
                "language" -> LanguagePage(model)
                "look" -> LookPage(nav, platform)
                "night" -> NightModePage(platform)
                "themes" -> BrowseThemesPage()
                "logout" -> LogoutPage(model, nav)
                "ghost" -> GhostPage(model, state)
                "advanced" -> CardGroup {
                    state.features.filter { it.key.startsWith("user.") }.forEach { f -> FeatureRow(model, f) }
                }
                "security" -> SecurityBlock(model, platform, state)
                // The reference rows first (PrivacySettingsActivity, AccountScreens.kt), ours below.
                "privacy" -> PrivacySettingsBody(model, nav, state, platform) {
                    CardGroup(title = "Secretgram") { PAGES.getValue("privacy").filter { it !in REFERENCE_ROWS }.forEach { k -> state.features.firstOrNull { it.key == k }?.let { FeatureRow(model, it) } } }
                    CardGroup { SettingsRow(t("고스트 모드", "Ghost Mode"), t("읽음·입력 중·접속 숨기기", "Hide reads, typing, online"), Icons.Rounded.VisibilityOff, TreeColors.TileGrey, onClick = { nav.push(Route.Settings("ghost")) }) }
                    SecurityBlock(model, platform, state)
                }
                "chats" -> {
                    LookPage(nav, platform)
                    CardGroup(title = t("대화", "Chats")) { PAGES.getValue("chats").forEach { k -> state.features.firstOrNull { it.key == k }?.let { FeatureRow(model, it) } } }
                }
                "power" -> PowerPage()
                "folders" -> FiltersSetupPage(model, nav, state) {
                    // Secretgram's own folder switches, below the reference rows.
                    CardGroup(title = "Secretgram") { PAGES.getValue("folders").forEach { k -> state.features.firstOrNull { it.key == k }?.let { FeatureRow(model, it) } } }
                }
                "faq", "features", "policy" -> HelpPage(page)
                else -> CardGroup {
                    PAGES[page]?.forEach { k -> state.features.firstOrNull { it.key == k }?.let { FeatureRow(model, it) } }
                }
            }
            if (page == "chats") ChatHandlingCard(platform)
            // "지금 정리하기" (user.storage_clean) moved to Data → Storage Usage (DataStorageSettings.kt StoragePage).
        }
    }
}

/**
 * One feature. Without options: a switch. With options (who can, which
 * networks...): the chosen value on the right, as the reference app's privacy
 * rows show it, and a menu of the options plus "off". Locked: a lock and why.
 */
@Composable
private fun FeatureRow(model: AppModel, f: Feature) {
    val scope = rememberCoroutineScope()
    val m = META[f.key]
    var options by remember { mutableStateOf(false) }
    val name = m?.let { t(it.ko, it.en) } ?: f.key
    val desc = f.releasePendingUntil?.let { model.pendingNote(f) } ?: (m?.let { t(it.koDesc, it.enDesc) } ?: "")
    Box {
        if (f.choices.isEmpty() || f.lockedBy != null) {
            SwitchRow(name, desc, f.applied, m?.icon, m?.tile ?: TreeColors.TileGrey, locked = f.lockedBy?.let { lockText(it) }) { on -> scope.launch { model.setFeature(f.key, on) } }
        } else {
            SettingsRow(name, desc, m?.icon, m?.tile ?: TreeColors.TileGrey, onClick = { options = true }, trailing = {
                Text(if (f.applied) optionLabel(f.option ?: f.choices.first()) else t("끔", "Off"), style = TgText.settingsTitle, color = MaterialTheme.colorScheme.primary)
            })
        }
        DropdownMenu(options, { options = false }) {
            f.choices.forEach { c ->
                DropdownMenuItem({ Text(optionLabel(c)) }, onClick = { options = false; scope.launch { model.setFeature(f.key, true, c) } })
            }
            DropdownMenuItem({ Text(t("끔", "Off")) }, onClick = { options = false; scope.launch { model.setFeature(f.key, false) } })
        }
    }
}

private fun lockText(by: String) = when {
    by.startsWith("always") -> t("보안상 항상 켜져 있어요", "Always on, for safety")
    by == "server" -> t("서버에서 꺼 둔 기능이에요", "Switched off by the server")
    by == "chat" -> t("이 대화방 설정이 정해요", "Set by the chat")
    else -> by
}

private fun optionLabel(o: String) = when (o) {
    "contacts" -> t("연락처만", "Contacts only")
    "nobody" -> t("아무도", "Nobody")
    "chats" -> t("대화 상대", "My chats")
    "wifi" -> t("와이파이", "Wi-Fi")
    "never" -> t("안 함", "Never")
    "passphrase" -> t("잠금 문장", "Passphrase")
    "pin" -> "PIN"
    "bio" -> t("지문·얼굴", "Biometric")
    else -> o.replace("wifi+mobile", t("와이파이+모바일", "Wi-Fi+mobile")).replace("wifi", t("와이파이", "Wi-Fi"))
}

@Composable
internal fun AccountPage(model: AppModel, nav: TreeNav, state: UiState) {
    val scope = rememberCoroutineScope()
    var phrase by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    val current by produceState<String?>(null, state.usernameLink) { value = runCatching { model.session?.username() }.getOrNull() }
    var recovery by remember { mutableStateOf<uniffi.tree_ffi.Recovery?>(null) }
    var releasing by remember { mutableStateOf(false) }
    LaunchedEffect(phrase) { recovery = model.recoveryStatus() }
    CardGroup(title = t("아이디", "Username")) {
        current?.let { u ->
            SettingsRow("@$u", t("지금 쓰는 아이디", "Your username"), Icons.Rounded.AlternateEmail, TreeColors.TileBlue,
                trailing = { TextButton(onClick = { scope.launch { if (model.releaseUsername()) model.notice(t("아이디를 지웠어요", "Username removed")) } }) { Text(t("지우기", "Remove"), color = extra.danger) } })
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(username, { username = it }, placeholder = { Text("@username") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f))
            TextButton(onClick = { scope.launch { model.setUsername(username.trim().removePrefix("@"))?.let { model.notice(t("아이디를 정했어요: @$it", "Username set: @$it")) } } }, enabled = username.isNotBlank()) { Text(t("저장", "Save")) }
        }
        Text(
            t("아이디는 서버에 해시로만 저장돼요. 다만 흔한 아이디는 추측될 수 있어요.", "Stored on the server as a hash only; common names can still be guessed."),
            style = MaterialTheme.typography.bodySmall, color = extra.muted, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
        )
    }
    CardGroup(title = t("복구", "Recovery")) {
        val r = recovery
        val pendingNote = r?.pending?.let { kind ->
            val at = r.pendingAt?.let { Format.listTime(it) } ?: ""
            if (kind == "release") t("복구 끄기 대기 중 · $at", "Turning off · $at") else t("새 문구로 바꾸는 중 · $at", "Replacing · $at")
        }
        SettingsRow(
            if (r?.active == true) t("복구 문구 다시 만들기", "Make a new recovery phrase") else t("복구 문구 만들기", "Make a recovery phrase"),
            pendingNote ?: if (r?.active == true) t("켜져 있어요", "On") else t("기기를 모두 잃어도 계정을 되찾는 24단어", "24 words to get your account back"),
            Icons.Rounded.Key, TreeColors.TileAmber, onClick = { scope.launch { phrase = model.recoveryPhrase(Strings.lang == Lang.KO) } },
        )
        if (r?.active == true && r.pending == null) {
            RowDivider()
            SettingsRow(t("복구 끄기", "Turn off recovery"), t("문구로 계정을 되찾을 수 없게 돼요", "The phrase stops working"), Icons.Rounded.KeyOff, TreeColors.TileGrey, onClick = { releasing = true })
        }
    }
    if (releasing) {
        var words by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { releasing = false },
            title = { Text(t("복구를 끌까요?", "Turn off recovery?")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(t("지금 문구를 넣으면 바로 꺼져요. 비워 두면 며칠 뒤에 꺼지고, 그 사이 다른 기기에 알려요.", "With the current phrase it turns off now; without it, after a few days, and your other devices are told."), color = extra.muted)
                    OutlinedTextField(words, { words = it }, placeholder = { Text(t("지금 복구 문구 (선택)", "Current phrase (optional)")) }, shape = RoundedCornerShape(14.dp))
                }
            },
            confirmButton = { TextButton(onClick = { releasing = false; scope.launch { recovery = model.releaseRecovery(words) ?: recovery } }) { Text(t("끄기", "Turn off"), color = extra.danger, fontWeight = FontWeight.Medium) } },
            dismissButton = { TextButton(onClick = { releasing = false }) { Text(t("취소", "Cancel")) } },
        )
    }
    CardGroup(title = t("계정 정보", "Account info")) {
        SettingsRow(t("계정 ID", "Account ID"), state.account, Icons.Rounded.Badge, TreeColors.TileGrey)
    }
    CardGroup {
        SettingsRow(t("계정 삭제", "Delete account"), t("모든 기기와 서버에서 지워요. 되돌릴 수 없어요.", "Removes it everywhere. Cannot be undone."), Icons.Rounded.Delete, TreeColors.TileRed, titleColor = extra.danger, onClick = { confirmDelete = true })
    }
    phrase?.let { words ->
        AlertDialog(
            onDismissRequest = { phrase = null },
            title = { Text(t("복구 문구", "Recovery phrase")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(t("종이에 순서대로 적어 안전한 곳에 두세요. 이 화면은 다시 볼 수 없고, 누구에게도 보여주면 안 돼요.", "Write these down in order and keep them safe. They won't be shown again; never show them to anyone."), color = extra.warning)
                    Box(Modifier.clip(RoundedCornerShape(14.dp)).background(extra.card).padding(14.dp)) {
                        Text(words.split(" ").mapIndexed { i, w -> "${i + 1}. $w" }.chunked(3).joinToString("\n") { it.joinToString("   ") }, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { phrase = null }) { Text(t("다 적었어요", "I wrote them down"), fontWeight = FontWeight.Medium) } },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(t("정말 계정을 지울까요?", "Delete your account?")) },
            text = { Text(t("모든 대화와 연결된 기기가 사라지고 되돌릴 수 없어요.", "All chats and linked devices go away. This cannot be undone.")) },
            confirmButton = { TextButton(onClick = { confirmDelete = false; scope.launch { model.deleteAccount() } }) { Text(t("삭제", "Delete"), color = extra.danger, fontWeight = FontWeight.Medium) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(t("취소", "Cancel")) } },
        )
    }
}

@Composable
private fun DevicesPage(model: AppModel, nav: TreeNav, state: UiState) {
    val scope = rememberCoroutineScope()
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(22.dp)).background(extra.card).padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(84.dp).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Devices, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(44.dp))
        }
        Text(
            t("새 기기(PC·다른 폰)에서 Secretgram을 열고 ‘이미 쓰는 기기가 있어요’를 누르면 QR이 나와요. 그 QR을 찍으세요.", "Open Secretgram on the new computer or phone and choose \"I already use Secretgram\". Scan the QR code it shows."),
            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
        )
        PillButton(t("기기 연결 (QR 찍기)", "Link a device (scan QR)"), { nav.push(Route.Scan(CodeKind.DEVICE_LINK)) }, icon = Icons.Rounded.QrCodeScanner)
    }
    CardGroup(title = t("이 계정의 기기", "Devices on this account")) {
        state.devices.forEachIndexed { i, d ->
            SettingsRow(
                if (i == 0) t("이 기기", "This device") else t("연결된 기기", "Linked device"), d.take(10) + "…",
                if (i == 0) Icons.Rounded.Devices else Icons.Rounded.Laptop, if (i == 0) TreeColors.TileGreen else TreeColors.TileSky,
                trailing = if (i > 0) ({ TextButton(onClick = { scope.launch { model.removeDevice(d) } }) { Text(t("연결 해제", "Unlink"), color = extra.danger) } }) else null,
            )
            if (i < state.devices.lastIndex) RowDivider()
        }
    }
    Caption(t("기기를 연결할 땐 두 기기에 같은 6자리 숫자가 나와야 해요. 누가 숫자를 불러 달라고 하면 사기예요.", "Linking always shows the same six digits on both devices. Anyone asking for them is a scammer."))
}

@Composable
private fun LanguagePage(model: AppModel) {
    val scope = rememberCoroutineScope()
    CardGroup {
        listOf(Lang.KO to "한국어", Lang.EN to "English").forEach { (l, label) ->
            SettingsRow(label, null, trailing = { if (Strings.lang == l) Icon(Icons.Rounded.DoneAll, null, tint = MaterialTheme.colorScheme.primary) }, onClick = {
                Strings.lang = l
                app.tree.shared.Looks.update { it.copy(lang = if (l == Lang.KO) "ko" else "en") }
                scope.launch { model.refresh() }
            })
        }
    }
}

/** 고스트 모드: each part its own check, and forgetting what was kept. */
@Composable
private fun GhostPage(model: AppModel, state: UiState) {
    val scope = rememberCoroutineScope()
    CardGroup {
        PAGES.getValue("ghost").forEachIndexed { i, k ->
            val f = state.features.firstOrNull { it.key == k } ?: return@forEachIndexed
            val m = META.getValue(k)
            if (i > 0) RowDivider()
            Row(
                Modifier.fillMaxWidth().clickable(enabled = f.lockedBy == null) { scope.launch { model.setFeature(k, !f.applied) } }
                    .padding(horizontal = 18.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconTile(m.icon, m.tile)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(t(m.ko, m.en), style = MaterialTheme.typography.bodyLarge)
                    Text(f.lockedBy?.let { lockText(it) } ?: t(m.koDesc, m.enDesc), style = MaterialTheme.typography.bodySmall, color = extra.muted)
                }
                androidx.compose.material3.Checkbox(
                    f.applied, { on -> scope.launch { model.setFeature(k, on) } }, enabled = f.lockedBy == null,
                    colors = androidx.compose.material3.CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
    Caption(t(
        "읽음·입력 중·접속을 숨겨도 상대의 표시는 그대로 보여요. 지운 메시지와 수정 기록은 이 기기에만 남고 어디에도 보내지 않아요.",
        "Hiding reads, typing and online still shows the others'. Kept messages stay on this device and are never sent.",
    ))
    CardGroup {
        SettingsRow(t("보관한 기록 모두 지우기", "Clear everything kept"), null, Icons.Rounded.CleaningServices, TreeColors.TileOrange, titleColor = extra.danger, onClick = {
            scope.launch { val n = model.clearGhosts(null); model.notice(t("${n}개를 지웠어요", "Cleared $n")) }
        })
    }
}

/** App lock, screen protection, keyboard, key refresh: under 개인정보 및 보안 (and the old 보안 page). */
@Composable
private fun SecurityBlock(model: AppModel, platform: TreePlatform, state: UiState) {
    val scope = rememberCoroutineScope()
    CardGroup(title = t("보안", "Security")) { PAGES.getValue("security").forEach { k -> state.features.firstOrNull { it.key == k }?.let { FeatureRow(model, it) } } }
    platform.AppLockSettings()
    AutoLockCard(state)
    var refresh by remember { mutableStateOf(false) }
    CardGroup {
        SettingsRow(t("모든 대화 키 새로 고침", "Refresh keys in all chats"), t("기기를 잃었거나 누가 봤다고 의심될 때", "If a device was lost or you suspect someone saw it"),
            Icons.Rounded.Autorenew, TreeColors.TileIndigo, onClick = { refresh = true })
    }
    if (refresh) AlertDialog(
        onDismissRequest = { refresh = false },
        title = { Text(t("키를 새로 고칠까요?", "Refresh keys?")) },
        text = { Text(t("모든 대화의 암호 키를 지금 바꿔요. 예전 키로는 앞으로의 메시지를 읽을 수 없어요.", "Every chat gets new keys now. Old keys can't read anything sent from now on."), color = extra.muted) },
        confirmButton = { TextButton(onClick = { refresh = false; scope.launch { model.refreshAllKeys()?.let { n -> model.notice(t("대화 ${n}개의 키를 바꿨어요", "New keys in $n chats")) } } }) { Text(t("새로 고침", "Refresh"), fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = { refresh = false }) { Text(t("취소", "Cancel")) } },
    )
    Caption(t("앱 잠금을 켜면 앱을 나갈 때 대화가 잠기고, 기기 잠금 문장·PIN·지문으로만 다시 열려요.", "With app lock on, leaving the app locks your chats until you unlock again."))
}
