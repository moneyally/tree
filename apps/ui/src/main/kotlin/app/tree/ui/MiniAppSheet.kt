package app.tree.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tree.shared.AppModel
import app.tree.shared.Strings
import app.tree.shared.webapp.BottomButtonState
import app.tree.shared.webapp.LaunchKind
import app.tree.shared.webapp.MiniAppPage
import app.tree.shared.webapp.WebAppBridge
import app.tree.shared.webapp.WebAppDialog
import app.tree.shared.webapp.WebAppTheme
import app.tree.shared.webapp.WebAppUi
import app.tree.shared.webapp.miniApps
import kotlinx.coroutines.launch

/**
 * The mini app sheet, as the reference's (`ui/bots/BotWebViewAttachedSheet.java`,
 * `BotWebViewSheet.java`, `BotButtons.java`): a sheet with 16 dp top
 * corners and a 32x4 dp handle (:1690-1712), the header (close X, or back
 * when the page shows its BackButton; title the bot's name with the
 * verified mark; collapse and ⋯ menu, :1073-1088), the page, and the bottom
 * bar with MainButton and SecondaryButton (BotButtons.java:178-217:
 * 44 dp buttons, corners 9, 7 dp above and below, 8 dp sides, 10 dp gap,
 * 14 sp bold text). Every dialog is the app's own, never the page's.
 */

/** Where the Terms of Use for mini apps live. 정원 결정 필요 + 변호사 확인 필요 (the reference links its own, strings.xml:3757). */
const val MINI_APP_TERMS_URL = "https://secretgram.app/tos/mini-apps"

@Composable
fun MiniAppHost(model: AppModel, platform: TreePlatform, nav: TreeNav, dark: Boolean) {
    val apps = model.miniApps
    val page by apps.page.collectAsState()
    val uri = LocalUriHandler.current
    remember(platform) { apps.device = platform.miniAppDevice }
    LaunchedEffect(dark) { apps.theme = WebAppTheme.params(dark) }
    LaunchedEffect(uri) { apps.openUrl = { u -> runCatching { uri.openUri(u) } } }
    // shareToStory (stories.rs): the page's picture opens the story editor; the sheet waits minimised.
    val story by apps.story.collectAsState()
    LaunchedEffect(story) {
        val d = story ?: return@LaunchedEffect
        apps.takeStory()
        val img = platform.decodeImage(d.bytes, 2560)
        if (img == null) { model.notice(Strings.t("wa_story_unsupported")); return@LaunchedEffect }
        StoryShare.put(rasterOf(img), d.caption)
        nav.push(Route.Story("new"))
    }
    val p = page ?: return
    var accepted by remember(p.bot.account) { mutableStateOf(!apps.needsDisclaimer(p.bot.account)) }
    if (!accepted) {
        MiniAppDisclaimer(p, dark, onCancel = { apps.close() }, onAccept = { apps.acceptDisclaimer(p.bot.account); accepted = true })
        return
    }
    MiniAppSheet(model, platform, nav, p, dark)
}

/** Reference theme colours for the sheet (ThemeColors.java / night.attheme via WebAppTheme). */
private fun col(key: String, dark: Boolean) = Color(WebAppTheme.color(key, dark))

/** Light text on a dark header (AndroidUtilities.computePerceivedBrightness(color) > .721 → dark items). */
private fun onColor(c: Color): Color {
    val b = (0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue)
    return if (b > 0.721f) Color(0xFF1A1D21) else Color.White
}

@Composable
fun MiniAppSheet(model: AppModel, platform: TreePlatform, nav: TreeNav, page: MiniAppPage, dark: Boolean) {
    val apps = model.miniApps
    val ui by page.bridge.ui.collectAsState()
    val pick by apps.pick.collectAsState()
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var menu by remember { mutableStateOf(false) }
    val collapsed by apps.collapsed.collectAsState()
    LaunchedEffect(ui.closed) { if (ui.closed) apps.close() }
    LaunchedEffect(collapsed) { page.bridge.visibility(!collapsed) }

    val white = col("windowBackgroundWhite", dark)
    val headerBg = ui.headerColor?.let { Color(it) } ?: when (ui.headerColorKey) {
        // BotWebViewContainer.java:1865-1873: bg_color → windowBackgroundWhite, secondary_bg_color → windowBackgroundGray.
        "secondary_bg_color" -> col("windowBackgroundGray", dark)
        else -> white
    }
    val headerFg = if (ui.headerColor != null) onColor(headerBg) else col("windowBackgroundWhiteBlackText", dark)
    val pageBg = ui.backgroundColor?.let { Color(it) } ?: white

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (collapsed) 0f else 0.5f))) {
        val wide = maxWidth >= 720.dp
        val full = ui.fullscreen || ui.expanded || page.mode != "compact" || wide
        val sheetH = if (ui.fullscreen) maxHeight else if (full) maxHeight - (if (wide) 40.dp else 24.dp) else maxHeight * 0.6f
        if (collapsed) {
            // Minimised: a bar at the bottom with the bot's name (reference BottomSheetTabs).
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(48.dp).background(headerBg).clickable { apps.collapse(false) }.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(page.bot.name.ifEmpty { page.bot.username }, color = headerFg, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                IconButton({ if (page.bridge.requestClose()) apps.close() }) { Icon(Icons.Rounded.Close, null, tint = headerFg) }
            }
            return@BoxWithConstraints
        }
        Box(Modifier.fillMaxSize().clickable(enabled = !full, indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { if (page.bridge.requestClose()) apps.close() })
        Column(
            Modifier.align(Alignment.BottomCenter).widthIn(max = if (wide) 560.dp else maxWidth).fillMaxWidth().height(sheetH)
                .clip(RoundedCornerShape(topStart = if (ui.fullscreen) 0.dp else 16.dp, topEnd = if (ui.fullscreen) 0.dp else 16.dp))
                .background(pageBg),
        ) {
            if (!ui.fullscreen) {
                Box(Modifier.fillMaxWidth().background(headerBg)) {
                    // The handle (BotWebViewAttachedSheet.java:1712, sheet_scrollUp).
                    if (!full) Box(Modifier.align(Alignment.TopCenter).padding(top = 6.dp).size(32.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFFE1E4E8)))
                    MiniAppHeader(page, ui, headerFg, menu, onMenu = { menu = it },
                        onBack = { if (!page.bridge.pressBack()) { if (page.bridge.requestClose()) apps.close() } },
                        onCollapse = { apps.collapse(true) },
                        menuContent = {
                            MiniAppMenu(model, platform, nav, page, ui, onDismiss = { menu = false })
                        })
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                platform.MiniAppWebView(page, covered = menu || ui.dialog != null || pick != null, modifier = Modifier.fillMaxSize())
                if (!ui.ready) CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp), color = col("windowBackgroundWhiteHintText", dark), strokeWidth = 2.dp)
            }
            BottomButtons(page, ui, ui.bottomBarColor?.let { Color(it) } ?: white)
        }
        ui.dialog?.let { d -> MiniAppDialog(page, d, dark) { focus.clearFocus() } }
        pick?.let { pk -> ChatPicker(model, pk) }
    }
}

@Composable
private fun MiniAppHeader(
    page: MiniAppPage, ui: WebAppUi, fg: Color, menu: Boolean, onMenu: (Boolean) -> Unit,
    onBack: () -> Unit, onCollapse: () -> Unit, menuContent: @Composable () -> Unit,
) {
    // ActionBar: 56 dp, title 20 (ActionBar.java:1634), BackDrawable X / ← (BotWebViewAttachedSheet.java:710).
    Row(Modifier.fillMaxWidth().height(Dims.actionBar), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack, Modifier.padding(start = 4.dp)) {
            Icon(if (ui.backVisible) Icons.AutoMirrored.Rounded.ArrowBack else Icons.Rounded.Close, null, tint = fg)
        }
        Row(Modifier.weight(1f).padding(start = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(page.bot.name.ifEmpty { page.bot.username }, color = fg, fontSize = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            // The bot's mark, so a page cannot pass for the app (BOTFATHER_SPEC 7.2.5): verified_profile, 20 dp, 2 dp apart (:1025-1058).
            Spacer(Modifier.width(2.dp))
            Icon(Icons.Rounded.Verified, null, tint = Color(0xFF229AF0), modifier = Modifier.size(20.dp))
        }
        IconButton(onCollapse) { Icon(Icons.Rounded.KeyboardArrowDown, null, tint = fg) }
        Box {
            IconButton({ onMenu(true) }) { Icon(Icons.Rounded.MoreVert, null, tint = fg) }
            DropdownMenu(menu, { onMenu(false) }) { menuContent() }
        }
    }
}

@Composable
private fun MiniAppMenu(model: AppModel, platform: TreePlatform, nav: TreeNav, page: MiniAppPage, ui: WebAppUi, onDismiss: () -> Unit) {
    val apps = model.miniApps
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    @Composable fun item(icon: androidx.compose.ui.graphics.vector.ImageVector, key: String, action: () -> Unit) =
        DropdownMenuItem({ Text(Strings.t(key), fontSize = 16.sp) }, leadingIcon = { Icon(icon, null) }, onClick = { onDismiss(); action() })
    // Order: BotWebViewAttachedSheet.java:1075-1088.
    item(Icons.Outlined.SmartToy, "wa_open_bot") {
        scope.launch {
            val g = model.session?.botChat(page.bot.account)
            apps.close()
            if (g != null) nav.push(Route.Chat(g))
        }
    }
    if (ui.settingsVisible) item(Icons.Outlined.Settings, "wa_settings") { page.bridge.pressSettings() }
    item(Icons.Outlined.Refresh, "wa_reload") { apps.reload() }
    if (page.bot.mainAppUrl != null) item(Icons.Outlined.Home, "wa_add_home") {
        platform.miniAppDevice.addToHomeScreen(page.bot.account, page.bot.name, "tree://app/${page.bot.username}") { ok -> if (ok) model.notice(Strings.t("wa_home_added")) }
    }
    item(Icons.Outlined.Share, "wa_share") {
        // ShareAlert with the bot's link (:1137-1141): our link form.
        val link = "tree://app/${page.bot.username}"
        platform.copy(link)
        model.notice(link)
    }
    item(Icons.Outlined.Description, "wa_terms") { runCatching { uri.openUri(MINI_APP_TERMS_URL) } }
    // Shown only when the bot has a privacy policy: here its /privacy command (hasPrivacy / openPrivacy).
    if (page.bot.commands.any { it.command == "privacy" }) item(Icons.Outlined.PrivacyTip, "wa_privacy") {
        scope.launch {
            val g = model.session?.botChat(page.bot.account) ?: return@launch
            model.session?.sendText(g, "/privacy")
            apps.close(); nav.push(Route.Chat(g))
        }
    }
    item(Icons.Outlined.Flag, "wa_report") {
        scope.launch {
            val g = model.session?.botChat(page.bot.account)
            apps.close()
            if (g != null) nav.push(Route.ChatInfo(g))
        }
    }
}

/** MainButton and SecondaryButton (BotButtons.java:144-217, 304-317). */
@Composable
private fun BottomButtons(page: MiniAppPage, ui: WebAppUi, bg: Color) {
    val m = ui.main
    val s = ui.secondary
    if (!m.visible && !s.visible) return
    val both = m.visible && s.visible
    val pos = s.position.lowercase()
    Column(Modifier.fillMaxWidth().background(bg)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color.Black.copy(alpha = 0.1f)))
        @Composable fun btn(b: BottomButtonState, main: Boolean, modifier: Modifier) {
            val color = b.color?.let { Color(it) } ?: Color(0xFF229AF0)
            val text = b.textColor?.let { Color(it) } ?: Color.White
            Box(
                modifier.height(44.dp).clip(RoundedCornerShape(9.dp)).background(color)
                    .clickable(enabled = b.active && !b.progress) { if (main) page.bridge.pressMain() else page.bridge.pressSecondary() },
                contentAlignment = Alignment.Center,
            ) {
                if (b.progress) CircularProgressIndicator(Modifier.size(20.dp), color = text, strokeWidth = 2.dp)
                else Text(b.text, color = text.copy(alpha = if (b.active) 1f else 0.5f), fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp))
            }
        }
        if (both && (pos == "top" || pos == "bottom")) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                if (pos == "top") { btn(s, false, Modifier.fillMaxWidth()); btn(m, true, Modifier.fillMaxWidth()) }
                else { btn(m, true, Modifier.fillMaxWidth()); btn(s, false, Modifier.fillMaxWidth()) }
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    both && pos == "right" -> { btn(m, true, Modifier.weight(1f)); btn(s, false, Modifier.weight(1f)) }
                    both -> { btn(s, false, Modifier.weight(1f)); btn(m, true, Modifier.weight(1f)) }
                    m.visible -> btn(m, true, Modifier.fillMaxWidth())
                    else -> btn(s, false, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** Text with **bold** parts, as AndroidUtilities.replaceTags. */
private fun tags(s: String) = buildAnnotatedString {
    s.split("**").forEachIndexed { i, part -> if (i % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.Medium)) { append(part) } else append(part) }
}

private fun fmt(key: String, vararg a: Any) = Strings.t(key).let { s -> runCatching { String.format(s, *a) }.getOrDefault(s) }

@Composable
private fun MiniAppDialog(page: MiniAppPage, d: WebAppDialog, dark: Boolean, hideKeyboard: () -> Unit) {
    val b = page.bridge
    val name = page.bot.name.ifEmpty { page.bot.username }
    val red = col("text_RedRegular", dark)
    @Composable fun yesNo(title: String?, text: androidx.compose.ui.text.AnnotatedString, yes: String, no: String) = AlertDialog(
        onDismissRequest = { b.answer(d, false) },
        title = if (title != null) { { Text(title, fontWeight = FontWeight.Medium) } } else null,
        text = { Text(text) },
        confirmButton = { TextButton({ b.answer(d, true) }) { Text(yes) } },
        dismissButton = { TextButton({ b.answer(d, false) }) { Text(no) } },
    )
    when (d) {
        is WebAppDialog.Popup -> AlertDialog(
            // BotWebViewContainer.java:1724-1800: positive, negative, neutral in that order.
            onDismissRequest = { b.popupClosed(null) },
            title = if (!d.title.isNullOrEmpty()) { { Text(d.title, fontWeight = FontWeight.Medium) } } else null,
            text = { Text(d.message) },
            confirmButton = {
                Row {
                    d.buttons.drop(1).reversed().forEach { pb -> TextButton({ b.popupClosed(pb.id) }) { Text(pb.text, color = if (pb.destructive) red else MaterialTheme.colorScheme.primary) } }
                    d.buttons.firstOrNull()?.let { pb -> TextButton({ b.popupClosed(pb.id) }) { Text(pb.text, color = if (pb.destructive) red else MaterialTheme.colorScheme.primary) } }
                }
            },
        )
        WebAppDialog.WriteAccess -> yesNo(Strings.t("wa_write_title"), tags(Strings.t("wa_write_message")), Strings.t("wa_allow"), Strings.t("wa_dont_allow"))
        WebAppDialog.Phone -> yesNo(Strings.t("wa_phone_title"), tags(fmt("wa_phone_message", name)), Strings.t("wa_share_contact"), Strings.t("wa_cancel"))
        is WebAppDialog.Biometry -> if (d.reason.isNullOrEmpty()) yesNo(Strings.t("wa_biometry_title"), tags(fmt("wa_biometry_message", name)), Strings.t("wa_allow"), Strings.t("wa_cancel"))
            else yesNo(fmt("wa_biometry_message", name).replace("**", ""), tags(d.reason), Strings.t("wa_allow"), Strings.t("wa_cancel"))
        WebAppDialog.EmojiAccess -> yesNo(null, tags(fmt("wa_emoji_access", name, name)), Strings.t("wa_allow"), Strings.t("wa_decline"))
        is WebAppDialog.EmojiStatus -> yesNo(null, tags(fmt("wa_emoji_set", name)), Strings.t("wa_emoji_confirm"), Strings.t("wa_cancel"))
        WebAppDialog.LocationAccess -> yesNo(null, tags(fmt("wa_location_access", name, name)), Strings.t("wa_allow"), Strings.t("wa_decline"))
        is WebAppDialog.Download -> yesNo(Strings.t("wa_download_title"), tags(fmt("wa_download_text", name) + "\n\n" + d.fileName), Strings.t("wa_download"), Strings.t("wa_cancel"))
        is WebAppDialog.ShareMessage -> yesNo(Strings.t("wa_share_message"), tags(fmt("wa_share_info", name)), Strings.t("wa_share_with"), Strings.t("wa_cancel"))
        is WebAppDialog.RequestChat -> yesNo(null, tags(Strings.t("wa_choose_chat")), Strings.t("wa_open"), Strings.t("wa_cancel"))
        WebAppDialog.CloseConfirm -> yesNo(name, tags(Strings.t("wa_changes_lost")), Strings.t("wa_close_anyway"), Strings.t("wa_cancel"))
        is WebAppDialog.QrScan -> {
            // The scanner: the camera where the platform has one; on computers a field for the code's text.
            var text by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { b.answer(d, false) },
                title = { Text(d.text?.takeIf { it.isNotEmpty() } ?: Strings.t("wa_scan_qr"), fontWeight = FontWeight.Medium) },
                text = { OutlinedTextField(text, { text = it }, singleLine = true) },
                confirmButton = { TextButton({ if (text.isNotEmpty()) b.qrText(text) }) { Text(Strings.t("wa_ok")) } },
                dismissButton = { TextButton({ b.answer(d, false) }) { Text(Strings.t("wa_close")) } },
            )
        }
    }
}

/** Chooses chats for shareMessage and requestChat (reference BotShareSheet / DialogsActivity picker). */
@Composable
private fun ChatPicker(model: AppModel, pick: app.tree.shared.webapp.ChatPick) {
    val state by model.state.collectAsState()
    val chosen = remember { mutableStateListOf<String>() }
    AlertDialog(
        onDismissRequest = { pick.done(null) },
        title = { Text(pick.title, fontWeight = FontWeight.Medium) },
        text = {
            LazyColumn(Modifier.height(320.dp)) {
                items(state.chats.filter(pick.allow), key = { it.id }) { c ->
                    Row(Modifier.fillMaxWidth().clickable { if (c.id in chosen) chosen.remove(c.id) else { if (!pick.multiple) chosen.clear(); chosen.add(c.id) } }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(c.title, c.id, 40.dp)
                        Text(c.title, Modifier.weight(1f).padding(start = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Checkbox(c.id in chosen, { if (it) { if (!pick.multiple) chosen.clear(); chosen.add(c.id) } else chosen.remove(c.id) })
                    }
                }
            }
        },
        confirmButton = { TextButton({ pick.done(chosen.toList()) }, enabled = chosen.isNotEmpty()) { Text(Strings.t("wa_share")) } },
        dismissButton = { TextButton({ pick.done(null) }) { Text(Strings.t("wa_cancel")) } },
    )
}

/** First launch of a bot's mini app (strings.xml:7391-7392, BotWebAppDisclaimer). */
@Composable
internal fun MiniAppDisclaimer(page: MiniAppPage, dark: Boolean, onCancel: () -> Unit, onAccept: () -> Unit) {
    var agree by remember { mutableStateOf(false) }
    val bg = col("dialogBackground", dark)
    val fg = col("windowBackgroundWhiteBlackText", dark)
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)).clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { onCancel() }) {
        Column(
            Modifier.align(Alignment.BottomCenter).widthIn(max = 560.dp).fillMaxWidth().clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)).background(bg)
                .clickable(enabled = false) {}.padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Avatar(page.bot.name.ifEmpty { page.bot.username }, page.bot.account, 80.dp)
            Spacer(Modifier.height(12.dp))
            Text(page.bot.name.ifEmpty { page.bot.username }, color = fg, fontSize = 20.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(12.dp))
            Text(tags(Strings.t("wa_disclaimer_subtitle")), color = fg, fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.clickable { agree = !agree }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(agree, { agree = it })
                Text(tags(Strings.t("wa_disclaimer_check")), color = fg, fontSize = 14.sp)
            }
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF229AF0).copy(alpha = if (agree) 1f else 0.5f)).clickable(enabled = agree) { onAccept() },
                contentAlignment = Alignment.Center,
            ) { Text(Strings.t("wa_open_app"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
        }
    }
}

/** WebView not available (strings.xml:5638 BotWebViewNotAvailablePlaceholder). */
@Composable
fun MiniAppUnavailable(modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
            Icon(Icons.Rounded.Public, null, tint = extra.muted, modifier = Modifier.size(48.dp))
            Spacer(Modifier.height(12.dp))
            Text(Strings.t("wa_not_available"), color = extra.muted, fontSize = 15.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

/** Opens a bot's main mini app ("Open App" on its profile). */
suspend fun AppModel.openMainMiniApp(bot: uniffi.tree_ffi.Bot): Boolean =
    bot.mainAppUrl?.let { miniApps.open(bot, it, LaunchKind.MAIN, mode = bot.mainAppMode) } ?: false
