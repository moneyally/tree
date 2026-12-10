package app.tree.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.luminance
import app.tree.shared.AppModel
import app.tree.shared.UiState
import app.tree.shared.qr.CodeKind
import kotlinx.coroutines.delay

/** Where the person is: one of the main tabs, or an inner screen on top. */
sealed class Route {
    data object Home : Route()
    data class Chat(val id: String) : Route()
    data class ChatInfo(val id: String) : Route()
    data class Settings(val page: String) : Route()
    data class Scan(val kind: CodeKind) : Route()
    data object NewGroup : Route()
    /** New channel, the reference's three steps (GroupCreate.kt). */
    data object NewChannel : Route()
    data class ChatSearch(val id: String) : Route()
    data class Safety(val chat: String, val account: String) : Route()
    data class GroupAdmin(val chat: String, val page: String) : Route()
    data class Comments(val chat: String, val post: String) : Route()
    data object Public : Route()
    data class PublicSpace(val id: String) : Route()
    data object BotFather : Route()
    /** Chat Background list (WallpapersListActivity); `chat`: for one chat. `colors`: the "Set a color" grid. */
    data class Wallpapers(val chat: String? = null, val colors: Boolean = false) : Route()
    /** Wallpaper preview (ThemePreviewActivity) of [spec]; a photo comes through [WallpaperDraft]. */
    data class WallpaperPreview(val chat: String?, val spec: String) : Route()
    data class FolderEdit(val name: String) : Route()
    /** Stickers and Emoji settings (StickersActivity): "stickers", "emoji", "archived", "archivedEmoji". */
    data class Stickers(val page: String = "stickers") : Route()
    /** Account and privacy screens (AccountScreens.kt): `rule:<kind>`, `blocked`, `autodelete`, `ttlchats:<s>`, `username`. */
    data class Account(val page: String) : Route()
    /** The 1:1 call screen (VoIPFragment, CallScreens.kt). */
    data object Call : Route()
    /** The call log (CallLogActivity), from Contacts' "Recent Calls". */
    data object CallLog : Route()
    /** The group call screen (GroupCallActivity). */
    data object GroupCall : Route()
    /** Stories (StoriesUi.kt): `view:<owner>`, `item:<owner>/<id>`, `new`, `new:<channel>`, `archive`, `posts:<owner>`, `close`, `hidefrom`. */
    data class Story(val page: String) : Route()
}

enum class Tab(val ko: String, val en: String, val on: ImageVector, val off: ImageVector) {
    CHATS("대화", "Chats", Icons.Rounded.ChatBubble, Icons.Outlined.ChatBubbleOutline),
    CONTACTS("연락처", "Contacts", Icons.Rounded.Person, Icons.Outlined.PersonOutline),
    /** Shown instead of Settings while "Show Calls Tab" is on (MainTabsActivity.java:1111-1114). */
    CALLS("통화", "Calls", Icons.Rounded.Call, Icons.Outlined.Call),
    SETTINGS("설정", "Settings", Icons.Rounded.Settings, Icons.Outlined.Settings),
    PROFILE("프로필", "Profile", Icons.Rounded.AccountCircle, Icons.Outlined.AccountCircle),
}

/** The screen stack; the app's back button pops it. */
class TreeNav {
    val stack = mutableStateListOf<Route>(Route.Home)
    var tab by mutableStateOf(Tab.CHATS)
    /** A message to scroll to when its chat shows next (from search). */
    var focusMessage by mutableStateOf<String?>(null)
    /** A message of another chat to answer in the chat opened next ("Reply in Another Chat"). */
    var extReply by mutableStateOf<uniffi.tree_ffi.ExtReplyInfo?>(null)
    /** The emoji panel opens with the next chat (screenshots; reference: the panel state survives). */
    var panelOpen by mutableStateOf(false)
    /** Opens the chat-list search with this text when the list shows next (tests, deep links). */
    var startSearch by mutableStateOf<String?>(null)
    val top: Route get() = stack.last()
    val canPop: Boolean get() = stack.size > 1
    fun push(r: Route) { stack.add(r) }
    fun pop() { if (canPop) stack.removeAt(stack.lastIndex) }
    fun home() { while (canPop) pop() }
}

/** The whole app: onboarding until signed in, then the tabs and inner screens. */
@Composable
fun TreeUi(model: AppModel, platform: TreePlatform, nav: TreeNav, dark: Boolean? = null) {
    val state by model.state.collectAsState()
    remember(platform.profilePath) { app.tree.shared.Looks.open(platform.profilePath); openDeviceSettings(platform.profilePath) }
    val look by app.tree.shared.Looks.state.collectAsState()
    val system = androidx.compose.foundation.isSystemInDarkTheme()
    // Auto-night (Theme.checkAutoNightThemeConditions): the clock for a schedule, the light sensor for adaptive.
    val minutes by androidx.compose.runtime.produceState(nowMinutes(), look.nightMode) {
        while (look.nightMode == "scheduled") { value = nowMinutes(); kotlinx.coroutines.delay(30_000) }
    }
    val light = platform.ambientLight?.collectAsState()?.value
    val sun = remember(look.nightByLocation, look.nightLat, look.nightLon, minutes / 60) {
        if (look.nightByLocation && look.nightLat != null && look.nightLon != null) app.tree.shared.SunTimes.minutes(look.nightLat!!, look.nightLon!!) else null
    }
    val night = dark ?: look.isNight(system, minutes, light, sun)
    androidx.compose.runtime.CompositionLocalProvider(LocalMessageSize provides look.fontSize) {
        TreeTheme(dark = night, font = platform.font, theme = look.currentTheme(night), accent = look.accents[look.currentTheme(night)]) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Box(Modifier.fillMaxSize()) { ProvideMiniAppLinks(model) {
                    if (!state.signedIn) {
                        Onboarding(model, platform)
                        // "Add Account" (LoginActivity for a free account): back returns to the account it came from.
                        LocalAccounts.current?.let { acc -> if (acc.state.collectAsState().value.adding != null) AddingBar(acc) }
                    } else Signed(model, platform, nav, state)
                    if (state.signedIn) MiniAppHost(model, platform, nav, night)
                    Toast(model, state)
                } }
            }
        }
    }
}

@Composable
private fun Signed(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState) {
    // Receiving runs whenever a profile is open. Started here, not by the
    // sign-in screen: that screen's own coroutines end as it closes.
    LaunchedEffect(Unit) { model.ensureSyncLoop() }
    // "Seen" for the others (user.last_seen), now and while the app stays open.
    LaunchedEffect(Unit) { while (true) { model.announceSeen(); kotlinx.coroutines.delay(150_000) } }
    // A device link in progress takes the whole screen until it ends.
    state.link?.let { LinkScreen(model, it, newDevice = false); return }
    val top = nav.top
    // The chat screen keeps the model's open chat in step with the stack.
    LaunchedEffect(top) {
        val want = (top as? Route.Chat)?.id ?: (top as? Route.ChatInfo)?.id ?: (top as? Route.ChatSearch)?.id ?: (top as? Route.GroupAdmin)?.chat ?: (top as? Route.Comments)?.chat
        if (state.open != want) model.openChat(want)
        if (top is Route.Home && nav.tab == Tab.CONTACTS) model.loadContacts()
    }
    // The story viewer and camera take the whole window, as in the reference (StoryViewer).
    if (top is Route.Story && storyFullScreen(top.page)) { StoryRoute(model, platform, nav, state, top.page); return }
    // Responsive, as the reference app on tablets and computers: from 720 dp
    // wide, the tabs stay on the left and whatever is opened shows on the right.
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth
        val wide = w >= 720.dp
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.width(if (w >= 1000.dp) 400.dp else 340.dp).fillMaxHeight()) { HomeTabs(model, platform, nav, state) }
                VerticalDivider(color = extra.divider)
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    if (top is Route.Home) EmptyState(Icons.Outlined.ChatBubbleOutline, t("대화를 골라 주세요", "Pick a chat"), t("왼쪽에서 대화를 고르면 여기에 열립니다.", "Choose a chat on the left to open it here."), Modifier.fillMaxSize().padding(top = 120.dp))
                    else RouteContent(model, platform, nav, state, top)
                }
            }
        } else RouteContent(model, platform, nav, state, top)
    }
}

/** The screen for one place in the stack. */
@Composable
private fun RouteContent(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, top: Route) {
    // An incoming call opens the call screen (VoIPService -> VoIPFragment).
    val ringing = model.calls.state.collectAsState().value.call?.takeIf { it.state == "incoming" }
    LaunchedEffect(ringing?.id) { if (ringing != null && nav.top != Route.Call) nav.push(Route.Call) }
    when (top) {
        is Route.Home -> HomeTabs(model, platform, nav, state)
        is Route.Chat -> state.chats.firstOrNull { it.id == top.id }?.let { ChatScreen(model, platform, nav, state, it) }
            ?: LaunchedEffect(top) { nav.pop() }
        is Route.ChatInfo -> state.chats.firstOrNull { it.id == top.id }?.let { ChatInfoScreen(model, platform, nav, state, it) }
            ?: LaunchedEffect(top) { nav.pop() }
        is Route.Settings -> SettingsPage(model, platform, nav, state, top.page)
        is Route.Scan -> platform.Scanner(top.kind) { nav.pop() }
        is Route.Comments -> state.chats.firstOrNull { it.id == top.chat }?.let { CommentsScreen(model, nav, state, it, top.post) }
            ?: LaunchedEffect(top) { nav.pop() }
        is Route.Public -> PublicScreen(model, nav, state)
        is Route.PublicSpace -> PublicSpaceScreen(model, nav, state, top.id)
        is Route.BotFather -> BotFatherScreen(model, platform, nav)
        is Route.Wallpapers -> WallpapersScreen(model, platform, nav, state, top.chat, top.colors)
        is Route.WallpaperPreview -> WallpaperPreviewScreen(model, platform, nav, state, top.chat, top.spec)
        is Route.FolderEdit -> FolderEditScreen(model, nav, state, top.name)
        is Route.Stickers -> StickersScreen(model, platform, nav, state, top.page)
        is Route.Account -> AccountScreen(model, platform, nav, state, top.page)
        is Route.Call -> VoipScreen(model, platform, nav, state)
        is Route.CallLog -> CallLogScreen(model, platform, nav, state, inTab = false)
        is Route.GroupCall -> GroupCallScreen(model, platform, nav, state)
        is Route.Story -> StoryRoute(model, platform, nav, state, top.page)
        is Route.NewGroup -> GroupCreateFlow(model, platform, nav, state)
        is Route.NewChannel -> ChannelCreateFlow(model, platform, nav, state)
        is Route.GroupAdmin -> state.chats.firstOrNull { it.id == top.chat }?.let {
            if (isManagePage(top.page)) GroupManageScreen(model, platform, nav, state, it, top.page) else GroupAdminScreen(model, nav, state, it, top.page)
        }
            ?: LaunchedEffect(top) { nav.pop() }
        is Route.Safety -> SafetyScreen(model, platform, nav, state, top.account, state.chats.firstOrNull { it.id == top.chat }?.title ?: "")
        is Route.ChatSearch -> state.chats.firstOrNull { it.id == top.id }?.let { ChatSearchScreen(model, nav, state, it) }
            ?: LaunchedEffect(top) { nav.pop() }
    }
}

@Composable
private fun HomeTabs(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState) {
    LaunchedEffect(state.account) { model.calls.loadSettings() }
    Box(Modifier.fillMaxSize().statusBarsPadding()) {
        when (nav.tab) {
            Tab.CHATS -> ChatListScreen(model, platform, nav, state)
            Tab.CONTACTS -> ContactsScreen(model, platform, nav, state)
            Tab.SETTINGS -> SettingsHome(model, platform, nav, state)
            Tab.CALLS -> CallLogScreen(model, platform, nav, state, inTab = true)
            Tab.PROFILE -> ProfileScreen(model, platform, nav, state)
        }
        // The reference app's 60 dp fade under the tabs (MainTabsActivity fadeView): lists end softly instead of showing through.
        // The chat list draws its own, under its compose button (the button sits above the fade).
        if (nav.tab != Tab.CHATS) TabsFade(Modifier.align(Alignment.BottomCenter))
        FloatingTabBar(model, platform, nav, state, Modifier.align(Alignment.BottomCenter))
        // "Long tap to switch accounts" above the profile tab (AccountsUi.kt).
        AccountSwitchHint(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(bottom = 72.dp, end = 8.dp))
    }
}

/** The 60 dp fade above the tab bar (MainTabsActivity fadeView). */
@Composable
internal fun TabsFade(modifier: Modifier, bg: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.background) {
    Box(
        modifier.fillMaxWidth()
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to androidx.compose.ui.graphics.Color.Transparent, 0.35f to bg, 1f to bg))
            .navigationBarsPadding().height(Dims.mainTabs + 16.dp + 24.dp),
    )
}

/**
 * The floating glass tab bar (CHATLIST_SPEC §7): a pill about 329 × 57 dp, radius 28,
 * 7.7 dp above the navigation bar, centred; selected tab a pill at 9 %; chats badge
 * 16 dp (radius 8, 10 sp bold) 11 dp right of the tab centre; profile shows my photo.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun FloatingTabBar(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, modifier: Modifier) {
    val unread = state.chats.count { (it.unread > 0 || it.markedUnread) && !it.muted && !it.archived }
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.4f
    val fill = if (dark) androidx.compose.ui.graphics.Color(0xD9232324) else androidx.compose.ui.graphics.Color(0xD9FFFFFF)
    val rimTop = if (dark) androidx.compose.ui.graphics.Color(0x06FFFFFF) else androidx.compose.ui.graphics.Color(0x11000000)
    val rimBottom = if (dark) androidx.compose.ui.graphics.Color(0x11FFFFFF) else androidx.compose.ui.graphics.Color(0x20000000)
    val unselected = if (dark) androidx.compose.ui.graphics.Color.White else androidx.compose.ui.graphics.Color(0xFF1A1D21)
    val selIcon = if (dark) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color(0xFF1A91E6)
    val selText = if (dark) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color(0xFF0D7FCF)
    val shape = RoundedCornerShape(28.dp)
    val myPhoto = rememberPhoto(platform, "me", model.rich.state.collectAsState().value.myPhoto?.bytes, 96)
    Row(
        modifier.navigationBarsPadding().padding(start = 8.dp, end = 8.dp, bottom = 7.7.dp).widthIn(max = 329.dp).fillMaxWidth().height(56.7.dp)
            .shadow(2.667.dp, shape, ambientColor = androidx.compose.ui.graphics.Color(0x20000000), spotColor = androidx.compose.ui.graphics.Color(0x20000000))
            .clip(shape).background(fill)
            .border(0.4.dp, androidx.compose.ui.graphics.Brush.verticalGradient(listOf(rimTop, rimBottom)), shape)
            .padding(horizontal = 4.33.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val callsTab = model.calls.state.collectAsState().value.showTab
        Tab.entries.filter { if (callsTab) it != Tab.SETTINGS else it != Tab.CALLS }.forEach { tab ->
            val selected = nav.tab == tab
            var menu by remember { mutableStateOf(false) }
            Box(
                Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(24.dp))
                    .background(if (selected) selIcon.copy(alpha = 0.09f) else androidx.compose.ui.graphics.Color.Transparent)
                    // Long press (MainTabsActivity.java:335-338): chats → folders, contacts → its menu.
                    .combinedClickable(onClick = { nav.tab = tab; nav.home() }, onLongClick = { if (tab == Tab.CHATS || tab == Tab.CONTACTS || tab == Tab.PROFILE || tab == Tab.CALLS) menu = true }),
            ) {
                TabLongMenu(model, nav, state, tab, menu) { menu = false }
                if (tab == Tab.PROFILE) Box(Modifier.align(Alignment.TopCenter).padding(top = 5.dp)) { Avatar(state.name, state.account, 22.dp, image = myPhoto) }
                else Icon(
                    if (selected) tab.on else tab.off, contentDescription = t(tab.ko, tab.en),
                    tint = if (selected) selIcon else unselected,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 4.dp).size(24.dp),
                )
                Text(
                    t(tab.ko, tab.en), fontSize = 12.sp, fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium, maxLines = 1,
                    color = if (selected) selText else unselected,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 28.33.dp),
                )
                if (tab == Tab.CHATS && unread > 0) {
                    Box(
                        Modifier.align(Alignment.TopCenter).offset(x = 11.dp + 8.dp, y = 2.dp).height(16.dp).widthIn(min = 16.dp)
                            .clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.primary).padding(horizontal = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("%,d".format(unread), color = androidx.compose.ui.graphics.Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, lineHeight = 12.sp)
                    }
                }
            }
        }
    }
}

internal fun nowMinutes(): Int = java.time.LocalTime.now().let { it.hour * 60 + it.minute }

/**
 * A tab's long-press menu (MainTabsActivity): Chats lists "All Chats" and the folders
 * (FilterAllChats); Contacts offers "New Contact" (its "Recent calls" needs calls, which
 * Secretgram does not have yet). The profile tab's account list needs several accounts (not yet).
 */
@Composable
private fun TabLongMenu(model: AppModel, nav: TreeNav, state: UiState, tab: Tab, open: Boolean, onDismiss: () -> Unit) {
    if (tab != Tab.PROFILE) androidx.compose.material3.DropdownMenu(open, onDismiss) {
        when (tab) {
            Tab.CHATS -> {
                (listOf<Pair<String?, String>>(null to t("모든 대화", "All Chats")) + state.folders.map { it.name to folderLabel(it) }).forEach { (key, label) ->
                    androidx.compose.material3.DropdownMenuItem({ Text(label, fontWeight = if (state.folder == key) FontWeight.Medium else null) }, onClick = {
                        onDismiss(); nav.tab = Tab.CHATS; nav.home(); model.showArchived(false); model.showFolder(key)
                    })
                }
            }
            Tab.CONTACTS -> {
                androidx.compose.material3.DropdownMenuItem({ Text(t("새 연락처", "New Contact")) }, leadingIcon = { Icon(androidx.compose.material.icons.Icons.Rounded.PersonAdd, null) }, onClick = {
                    onDismiss(); nav.push(Route.Scan(CodeKind.USERNAME))
                })
                // VoipChatRecentCalls (openContactsSelector).
                androidx.compose.material3.DropdownMenuItem({ Text(t("최근 통화", "Recent calls")) }, leadingIcon = { Icon(Icons.Rounded.Call, null) }, onClick = {
                    onDismiss(); nav.push(Route.CallLog)
                })
            }
            // openCallsSelector (MainTabsActivity.java:456-470).
            Tab.CALLS -> androidx.compose.material3.DropdownMenuItem({ Text(t("통화 탭 숨기기", "Hide Call Tab")) }, onClick = {
                onDismiss(); model.calls.setShowTab(false); nav.tab = Tab.CHATS
            })
            else -> {}
        }
    }
    // Profile: the account selector (MainTabsActivity.java:338, openAccountSelector), AccountsUi.kt.
    if (tab == Tab.PROFILE) AccountSelector(open, nav, onDismiss)
}

/** A folder's name as the tabs show it (built-in folders by their kind). */
internal fun folderLabel(f: uniffi.tree_ffi.ChatFolder): String = when (f.kind) {
    "unread" -> t("안 읽음", "Unread")
    "direct" -> t("1:1", "1:1")
    "groups" -> t("그룹", "Groups")
    "quiet" -> t("조용한 대화", "Quiet")
    else -> f.name
}

/** Errors and notices slide in at the top for a few seconds instead of a dialog. */
@Composable
private fun Toast(model: AppModel, state: UiState) {
    val msg = state.error ?: state.notice
    LaunchedEffect(msg) { if (msg != null) { delay(3500); model.clearMessages() } }
    AnimatedVisibility(
        visible = msg != null,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                .background(if (state.error != null) extra.danger.copy(alpha = 0.92f) else MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable { model.clearMessages() }.padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            Text(
                friendlyError(msg ?: ""),
                color = if (state.error != null) androidx.compose.ui.graphics.Color.White else MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** Error codes from the core in words people understand. */
fun friendlyError(code: String): String = when {
    code.startsWith("LOCKED_BY_CHAT") -> t("이 대화방 설정 때문에 할 수 없어요.", "This chat's settings don't allow that.")
    code.startsWith("LOCKED_BY_SERVER") -> t("지금은 서버에서 막아 둔 기능이에요.", "The server has this switched off right now.")
    code.startsWith("LOCKED_ALWAYS") || code.startsWith("RELEASED_ALWAYS") -> t("보안상 바꿀 수 없는 설정이에요.", "This setting can't be changed, for safety.")
    code.startsWith("RATE_LIMITED") -> t("너무 빨라요. 잠시 후 다시 해 주세요.", "Too fast. Try again in a moment.")
    code.contains("error sending request") || code.contains("connect") -> t("서버에 연결할 수 없어요. 인터넷 연결을 확인해 주세요.", "Can't reach the server. Check your connection.")
    else -> code
}
