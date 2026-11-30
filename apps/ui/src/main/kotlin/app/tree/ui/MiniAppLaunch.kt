package app.tree.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tree.shared.AppModel
import app.tree.shared.Chat
import app.tree.shared.UiState
import app.tree.shared.pressButton
import app.tree.shared.webapp.LaunchKind
import app.tree.shared.webapp.MiniJson
import app.tree.shared.webapp.miniApps
import app.tree.shared.webapp.optObj
import app.tree.shared.webapp.optString
import kotlinx.coroutines.launch
import uniffi.tree_ffi.Bot
import uniffi.tree_ffi.Message

/**
 * Where mini apps open from (BOTFATHER_SPEC 3.1): the menu button of a
 * bot's chat, a web_app inline button, a direct link
 * `tree://app/<bot>/<short>`, a bot's main app ("Open App" on its profile).
 */

/** The bot of a 1:1 chat, if the other member is one (the server's label). */
fun botOfChat(state: UiState, chat: Chat): String? =
    if (chat.others == 1) state.members.firstOrNull { it.bot != null }?.bot else null

/** The menu button this chat shows: (text, url) of a web_app menu button, or null. */
suspend fun AppModel.menuWebApp(bot: Bot, group: String): Pair<String, String>? {
    val own = runCatching { session?.botChatMenu(bot.account, group) }.getOrNull()?.let { MiniJson.obj(it) }
    if (own != null && own.optString("type") == "web_app") {
        val url = own.optObj("web_app")?.optString("url") ?: return null
        return (own.optString("text") ?: "") to url
    }
    if (own != null && own.optString("type") == "commands") return null
    return if (bot.menuType == "web_app" && bot.menuUrl != null) (bot.menuText ?: "") to bot.menuUrl!! else null
}

/**
 * The bot menu button left of the composer when the bot set a web_app menu
 * button (reference `ui/bots/BotCommandsMenuView.java`: 32 dp high, corners
 * 16, 40 dp plus the text, text 15 sp at 34 dp; chat_messagePanelVoiceBackground
 * #229AF0 day / #448BCC night, text white: ThemeColors.java:555-557, night.attheme:95,157).
 */
@Composable
fun BotMenuPill(model: AppModel, state: UiState, chat: Chat) {
    val account = botOfChat(state, chat) ?: return
    val scope = rememberCoroutineScope()
    var bot by remember(account) { mutableStateOf<Bot?>(null) }
    var menu by remember(account, chat.id) { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(account, chat.id) {
        bot = runCatching { model.session?.botInfo(account) }.getOrNull()
        menu = bot?.let { model.menuWebApp(it, chat.id) }
    }
    val (text, url) = menu ?: return
    val b = bot ?: return
    val bg = if (extra.dark) Color(0xFF448BCC) else Color(0xFF229AF0)
    Box(Modifier.padding(start = 6.dp, bottom = 6.dp).height(32.dp).clip(RoundedCornerShape(16.dp)).background(bg)
        .clickable { scope.launch { model.miniApps.open(b, url, LaunchKind.MENU, group = chat.id) } }) {
        Row(Modifier.padding(start = 8.dp, end = 10.dp).height(32.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Apps, null, tint = Color.White, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(text, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A web_app inline button (InlineKeyboardButton.web_app) opens the bot's mini app; others are pressed. */
suspend fun AppModel.pressBotButton(group: String, m: Message, row: Int, col: Int, state: UiState): Boolean {
    val b = m.buttons.getOrNull(row)?.getOrNull(col) ?: return false
    if (b.kind != "web_app") return pressButton(group, m.id, b.data)
    val account = m.via ?: state.members.firstOrNull { it.id == m.sender }?.bot ?: return false
    return openWebAppButton(account, b.url ?: return false, group, b.text, LaunchKind.INLINE_BUTTON)
}

/**
 * A web_app button of bot [account]: an inline button (its query the bot
 * may answer), a reply keyboard button (sendData back to [group]), the
 * inline mode's results button (no chat).
 */
suspend fun AppModel.openWebAppButton(account: String, url: String, group: String?, text: String, kind: LaunchKind): Boolean {
    val bot = runCatching { session?.botInfo(account) }.getOrNull() ?: return false
    return miniApps.open(bot, url, kind, group = group, buttonText = text)
}

/** A game's URL (answerCallbackQuery `url`) in the mini app sheet. */
suspend fun AppModel.openGame(account: String, url: String, group: String?): Boolean {
    val bot = runCatching { session?.botInfo(account) }.getOrNull() ?: return false
    return miniApps.openGame(bot, url, group)
}

/** A story started from a mini app (shareToStory), for the story editor (StoriesUi.kt). */
object StoryShare {
    @Volatile private var pending: Pair<app.tree.shared.media.Raster, String>? = null
    fun put(r: app.tree.shared.media.Raster, caption: String) { pending = r to caption }
    fun take(): Pair<app.tree.shared.media.Raster, String>? = pending.also { pending = null }
}

/** An ImageBitmap's pixels as the editor's Raster (at most what decodeImage gave). */
fun rasterOf(b: androidx.compose.ui.graphics.ImageBitmap): app.tree.shared.media.Raster {
    val px = IntArray(b.width * b.height)
    b.readPixels(px, 0, 0, b.width, b.height)
    return app.tree.shared.media.Raster(b.width, b.height, px)
}

/** "Open App" for a bot with a main mini app (profile, BotFather Configure Mini App). */
@Composable
fun OpenAppButton(model: AppModel, bot: Bot, modifier: Modifier = Modifier) {
    if (bot.mainAppUrl == null) return
    val scope = rememberCoroutineScope()
    Box(modifier.height(44.dp).clip(RoundedCornerShape(10.dp)).background(if (extra.dark) Color(0xFF448BCC) else Color(0xFF229AF0)).clickable { scope.launch { model.openMainMiniApp(bot) } },
        contentAlignment = Alignment.Center) {
        // strings.xml:6539 BotWebAppInstantViewOpen "Open App".
        Text(app.tree.shared.Strings.t("wa_open_app"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/** "Open App" under a bot's profile header when it has a main mini app (reference ProfileActivity). */
@Composable
fun BotProfileOpenApp(model: AppModel, state: UiState, chat: Chat) {
    val account = botOfChat(state, chat) ?: return
    var bot by remember(account) { mutableStateOf<Bot?>(null) }
    LaunchedEffect(account) { bot = runCatching { model.session?.botInfo(account) }.getOrNull() }
    bot?.let { OpenAppButton(model, it, Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).fillMaxWidth()) }
}

/** Links `tree://app/<bot>[/<short>]` open the mini app; every other link goes to the platform. */
class MiniAppUriHandler(private val model: AppModel, private val parent: androidx.compose.ui.platform.UriHandler, private val scope: kotlinx.coroutines.CoroutineScope) : androidx.compose.ui.platform.UriHandler {
    override fun openUri(uri: String) {
        if (uri.startsWith("tree://app/")) scope.launch { model.miniApps.openLink(uri) } else parent.openUri(uri)
    }
}

@Composable
fun ProvideMiniAppLinks(model: AppModel, content: @Composable () -> Unit) {
    val parent = androidx.compose.ui.platform.LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val h = remember(parent) { MiniAppUriHandler(model, parent, scope) }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalUriHandler provides h, content = content)
}

/**
 * The attachment menu's mini app bots (BotFather /setattach, reference
 * ChatAttachAlert bot tiles): bots this person has a chat with that offer
 * their main mini app there.
 */
@Composable
fun rememberAttachBots(model: AppModel): List<Bot> {
    var bots by remember { mutableStateOf<List<Bot>>(emptyList()) }
    LaunchedEffect(Unit) {
        bots = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val s = model.session ?: return@withContext emptyList()
            runCatching { s.botChatAccounts() }.getOrDefault(emptyList()).distinct()
                .mapNotNull { a -> runCatching { s.botInfo(a) }.getOrNull() }
                .filter { "attach_menu" in it.settings && it.mainAppUrl != null }
        }
    }
    return bots
}

/** Opens an attachment-menu bot in [group]: its answer is sent to that chat (answerWebAppQuery). */
suspend fun AppModel.openAttachBot(bot: Bot, group: String): Boolean =
    bot.mainAppUrl?.let { miniApps.open(bot, it, LaunchKind.ATTACH, group = group) } ?: false
