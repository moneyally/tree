package app.tree.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tree.shared.AppModel
import app.tree.shared.Looks
import app.tree.shared.UiState
import kotlinx.coroutines.launch
import uniffi.tree_ffi.PremiumLook
import kotlin.math.min

/*
 * Name and profile colour (ui/PeerColorActivity.java; docs/WALLPAPER_PREMIUM_SPEC.md B.5).
 * The Name page uses the seven built-in name colours (ids 0-6, avatar_nameInMessage*, TC:184-190,
 * night.attheme) — exactly TreeColors.NamesDay / NamesNight. The reference's further colours
 * (multi-colour ids 7+) and every profile colour come from its server (help.getPeerColors /
 * help.getPeerProfileColors, MessagesController.java:24283, 24300): not in the reference source,
 * so the Profile page's colours are "준비 중". Collectible-gift colours are paid (⛔).
 */

private const val PAGE_PROFILE = 0 // PeerColorActivity.java:164
private const val PAGE_NAME = 1 // :165

/** Chat Settings → "Change Your Color" (ThemeActivity.java:766, 1229; strings:2420). */
@Composable
internal fun ChangeColorRow(nav: TreeNav?) {
    SettingsRow(t("내 색 바꾸기", "Change Your Color"), null, Icons.Rounded.Palette, TreeColors.TileViolet, onClick = { nav?.push(Route.Settings("peer_color")) })
}

@Composable
internal fun PeerColorScreen(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState) {
    LaunchedEffect(Unit) { model.refreshPremium() }
    val th = rememberPremiumTheme()
    val scope = rememberCoroutineScope()
    val premium = state.premium?.active == true
    val saved = state.myLook ?: PremiumLook(null, null, null, null)
    var look by remember(state.myLook) { mutableStateOf(saved) }
    // Opened from Chat Settings it starts on Name; startOnProfile() is the profile's way in (:1569-1572).
    var page by remember { mutableIntStateOf(PAGE_NAME) }
    var picking by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf(false) }
    var unsaved by remember { mutableStateOf(false) }
    val changed = look.color != saved.color || look.replyEmoji != saved.replyEmoji
    fun apply(then: () -> Unit = {}) {
        // Not premium: the Name and Profile Colors sheet (:1885-1888).
        if (!premium) { sheet = true; return }
        scope.launch {
            if (model.setPremiumLook(look)) model.notice(t("이름 색을 바꿨어요!", "Your name color has been updated!")) // UserColorApplied strings:7553
            then()
        }
    }
    fun back() { if (premium && changed) unsaved = true else nav.pop() } // :1845-1872

    Box(Modifier.fillMaxSize().background(th.gray)) {
        Column(Modifier.fillMaxSize()) {
            PeerColorBar(th, page, { page = it }, ::back)
            if (page == PAGE_NAME) NamePage(model, platform, th, state, look, { look = look.copy(color = it.toUByte()) }) { picking = true }
            else ProfilePage(th, state) { page = PAGE_NAME }
        }
        // "Apply Style", with a lock before it for non-premium (:750-756, 1255; strings:7509), in the same
        // 64 glass strip as Premium (:1786-1806); ButtonWithCounterView.setRound → r 24 (ButtonWithCounterView.java:68-71).
        PremiumBottomButton(th, t("스타일 적용", "Apply Style"), Modifier.align(Alignment.BottomCenter), locked = !premium, filled = th.button, round = 24.dp) {
            if (page == PAGE_PROFILE) model.notice(t("프로필 색은 준비 중이에요", "Profile colors are coming soon")) else apply()
        }
        if (sheet) {
            val features = remember(app.tree.shared.Strings.lang) { premiumFeatures() }
            PremiumFeatureSheet(model, state, features, features.indexOfFirst { it.key == "peer_colors" }, onDismiss = { sheet = false }, single = true,
                onAbout = { nav.push(Route.Settings("premium")) })
        }
    }
    if (picking) EmojiPickDialog(t("답장에 아이콘 넣기", "Add Icons to Replies"), { picking = false }) { e -> look = look.copy(replyEmoji = e); picking = false }
    if (unsaved) AlertDialog(
        onDismissRequest = { unsaved = false },
        title = { Text(t("저장하지 않은 변경", "Unsaved Changes")) }, // UserColorUnsaved strings:7548
        text = { Text(t("색이나 아이콘 설정을 바꿨어요. 적용할까요?", "You have changed your color or icon settings. Apply changes?")) }, // strings:7549
        confirmButton = { TextButton(onClick = { unsaved = false; apply { nav.pop() } }) { Text(t("적용", "Apply")) } },
        dismissButton = { TextButton(onClick = { unsaved = false; nav.pop() }) { Text(t("무시", "Dismiss")) } },
    )
}

/** The emoji picker these screens open (the reference: SelectAnimatedEmojiDialog); "Off" removes it. */
@Composable
internal fun EmojiPickDialog(title: String, onDismiss: () -> Unit, onPick: (String?) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { EmojiGrid(Modifier.fillMaxWidth().height(320.dp)) { onPick(it) } },
        confirmButton = { TextButton(onClick = { onPick(null) }) { Text(t("끄기", "Off")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("닫기", "Close")) } },
    )
}

/** The emoji status, set from one's own profile as in the reference (ProfileActivity: tap the status). */
@Composable
internal fun EmojiStatusDialog(model: AppModel, state: UiState, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val look = state.myLook ?: PremiumLook(null, null, null, null)
    EmojiPickDialog(t("이모지 상태", "Emoji Status"), onDismiss) { e ->
        onDismiss()
        scope.launch { model.setPremiumLook(look.copy(statusEmoji = e)) }
    }
}

/**
 * The bar: back 54×54, FilledTabsView "Profile | Name" 40 tall (:1707-1720), day/night 54×54 (:1756-1779;
 * the reference's sun is a Lottie, ours a Material symbol).
 */
@Composable
private fun PeerColorBar(th: PremiumTheme, page: Int, onPage: (Int) -> Unit, onBack: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(56.dp).background(th.actionBar)) {
        Box(Modifier.align(Alignment.CenterStart).size(54.dp).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, t("뒤로", "Back"), tint = th.actionBarIcon)
        }
        FilledTabs(th, listOf(t("프로필", "Profile"), t("이름", "Name")), page, onPage, Modifier.align(Alignment.Center)) // strings:7530, 7529
        Box(Modifier.align(Alignment.CenterEnd).size(54.dp).clickable {
            Looks.update { it.copy(theme = if (th.dark) "light" else "dark") }
        }, contentAlignment = Alignment.Center) {
            Icon(if (th.dark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode, t("낮·밤", "Day / night"), tint = th.actionBarIcon)
        }
    }
}

/**
 * FilledTabsView (Components/FilledTabsView.java:92-140): a 36 pill r 18, tabs 14 bold 24 apart, the
 * selected one a 28 pill r 15. Colours per page (PeerColorActivity.updateTabColors :2186-2202 with
 * ColoredActionBar.getTabsViewBackgroundColor :3275-3290, default colours).
 */
@Composable
private fun FilledTabs(th: PremiumTheme, tabs: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier) {
    val name = selected == PAGE_NAME
    val profileBg = if (th.dark) Color(0xFF0F0F12) else th.blueIcon // adaptHSV(actionBarDefault, +.08, −.08) at night
    val bg = if (name) th.white else profileBg
    val sel = if (name) th.gray else Color.White
    val text = if (name) th.grayText2 else Color.White
    val selText = if (name) th.black else profileBg
    val measurer = rememberTextMeasurer()
    val style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium)
    val widths = tabs.map { measurer.measure(it, style).size.width }
    Canvas(modifier.height(40.dp).width(with(androidx.compose.ui.platform.LocalDensity.current) { (widths.sum()).toDp() } + (8 + 24 * tabs.size).dp)
        .pointerInput(tabs) {
            detectTapGesturesCompat { x ->
                var left = 4.dp.toPx()
                tabs.indices.forEach { i -> val w = widths[i] + 24.dp.toPx(); if (x >= left && x < left + w) onSelect(i); left += w }
            }
        }) {
        val top = (size.height - 36.dp.toPx()) / 2
        drawRoundRect(bg, Offset(0f, top), Size(size.width, 36.dp.toPx()), CornerRadius(18.dp.toPx()))
        var x = 4.dp.toPx() + 12.dp.toPx()
        tabs.forEachIndexed { i, label ->
            val l = x - 16.dp.toPx() + 4.dp.toPx(); val r = x + widths[i] + 16.dp.toPx() - 4.dp.toPx()
            if (i == selected) drawRoundRect(sel, Offset(l, (size.height - 28.dp.toPx()) / 2), Size(r - l, 28.dp.toPx()), CornerRadius(15.dp.toPx()))
            val layout = measurer.measure(label, style.copy(color = if (i == selected) selText else text))
            drawText(layout, topLeft = Offset(x, (size.height - layout.size.height) / 2))
            x += widths[i] + 24.dp.toPx()
        }
    }
}

private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.detectTapGesturesCompat(onTap: (Float) -> Unit) =
    detectTapGestures(onTap = { p -> onTap(p.x) })

/** The Name page (:775-796, 1148-1230): the message preview, the colour grid + reply icon card, the hint. */
@Composable
private fun NamePage(model: AppModel, platform: TreePlatform, th: PremiumTheme, state: UiState, look: PremiumLook, onColor: (Int) -> Unit, onIcon: () -> Unit) {
    val names = extra.names
    // A user with no colour gets id % 7 (:1963); ours picks the slot by id the same way.
    val selected = look.color?.toInt() ?: TreeColors.slot(state.account)
    val c = names[selected.coerceIn(0, names.lastIndex)]
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 84.dp)) {
        // ThemePreviewMessagesCell TYPE_PEER_COLOR in a card: margins 12, r 16, padding 11 top and bottom (:788-796; ThemePreviewMessagesCell.java:98).
        ChatWallpaper(model, platform, null, Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 52.dp, top = 11.dp, bottom = 11.dp), verticalAlignment = Alignment.Bottom) {
                Avatar(state.name, state.account, 42.dp)
                Spacer(Modifier.width(4.dp))
                PreviewBubble(state.name, c, look.replyEmoji)
            }
        }
        // listView padding 16, then the section card: PeerColorGrid + SetReplyIconCell (:330-354, 889-892).
        Spacer(Modifier.height(16.dp))
        Column(Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(th.white)) {
            ColorGrid(th, names, 7, selected, onColor)
            Box(Modifier.fillMaxWidth().padding(start = 20.dp).height(1.dp).background(th.divider))
            // SetReplyIconCell: 50 tall, text 16 at 20; the emoji 24 at 21 from the right, or "Off" 16 in blueText4 at 19 (:928-1000, 1015-1018).
            Row(Modifier.fillMaxWidth().height(50.dp).clickable(onClick = onIcon).padding(start = 20.dp, end = 19.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t("답장에 아이콘 넣기", "Add Icons to Replies"), color = th.black, fontSize = 16.sp, modifier = Modifier.weight(1f)) // UserReplyIcon strings:7511
                val e = look.replyEmoji
                if (e != null) Text(e, fontSize = 20.sp, modifier = Modifier.padding(end = 2.dp))
                else Text(t("끔", "Off"), color = th.blueText4, fontSize = 16.sp) // UserReplyIconOff strings:7515
            }
        }
        InfoText(th, t("이름, 보내는 링크, 내 메시지에 단 답장에 물들일 색을 고를 수 있어요.",
            "You can choose a color to tint your name, the links you send, and replies to your messages.")) // UserColorHint strings:7503
    }
}

/** TextInfoPrivacyCell: 14 gray, 21 in, 10 above and 17 below. */
@Composable
private fun InfoText(th: PremiumTheme, text: String, onClick: (() -> Unit)? = null, link: String? = null) {
    Text(
        androidx.compose.ui.text.buildAnnotatedString {
            append(text)
            if (link != null) { append(" "); pushStyle(androidx.compose.ui.text.SpanStyle(color = th.blueText4)); append(link); pop() }
        },
        color = th.grayText, fontSize = 14.sp, lineHeight = 19.sp,
        modifier = Modifier.padding(start = 21.dp, end = 21.dp, top = 10.dp, bottom = 17.dp).let { if (onClick != null) it.clickable(onClick = onClick) else it },
    )
}

/**
 * PeerColorGrid (:2570-2940): icon = min(54, w / (cols + (cols+1)·.28947)), gaps min(icon·.28947, 8) and
 * min(icon·.315789, 11.33), centred; a selected swatch gets a 2 dp ring in windowBackgroundWhite drawn
 * 4 dp inside its edge (:2689-2697).
 */
@Composable
private fun ColorGrid(th: PremiumTheme, colors: List<Color>, columns: Int, selected: Int, onPick: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val w = maxWidth.value
        val icon = min(54f, w / (columns + (columns + 1) * 0.28947f))
        val hGap = min(icon * 0.28947f, 8f)
        val vGap = min(icon * 0.315789474f, 11.33f)
        val rows = (colors.size + columns - 1) / columns
        val itemsW = icon * columns + hGap * (columns + 1)
        val startX = (w - itemsW) / 2 + hGap
        Box(Modifier.fillMaxWidth().height((icon * rows + vGap * (rows + 1)).dp)) {
            colors.forEachIndexed { i, c ->
                val x = startX + (i % columns) * (icon + hGap)
                val y = vGap + (i / columns) * (icon + vGap)
                Canvas(Modifier.padding(start = x.dp, top = y.dp).size(icon.dp).clip(RoundedCornerShape(50)).clickable { onPick(i) }) {
                    val r = size.minDimension / 2
                    drawCircle(c)
                    if (i == selected) {
                        val sw = 2.dp.toPx()
                        drawCircle(th.white, r + sw * -2f, style = Stroke(sw))
                    }
                }
            }
        }
    }
}

/** The preview message: name, a quoted reply to you, the text and a link preview, all in the chosen colour. */
@Composable
private fun PreviewBubble(name: String, c: Color, emoji: String?) {
    val shape = remember { BubbleShape(mine = false, first = true, last = true) }
    Column(
        Modifier.widthIn(max = 300.dp).clip(shape).background(extra.bubbleTheirs)
            .padding(start = 10.dp + shape.tail, end = 10.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Text(name, color = c, style = TgText.messageSmall)
        Spacer(Modifier.height(3.dp))
        QuoteBlock(c, emoji) {
            Text(name, color = c, style = TgText.messageSmall)
            Text(t("내 메시지에 단 답장", "Reply to your message"), color = extra.bubbleTheirsText, style = TgText.messageSmall.copy(fontWeight = FontWeight.Normal)) // UserColorPreviewReply strings:7505
        }
        Spacer(Modifier.height(4.dp))
        Text(t("이름과 내 메시지에 단 답장이 고른 색으로 보여요.", "Your name and replies to your messages will be shown in the selected color."), // UserColorPreview strings:7504
            color = extra.bubbleTheirsText, style = TgText.message)
        Spacer(Modifier.height(4.dp))
        QuoteBlock(c, null) {
            Text("Secretgram", color = c, style = TgText.messageSmall) // site_name AppName
            Text(t("링크 미리보기", "Link Preview"), color = extra.bubbleTheirsText, style = TgText.messageSmall) // strings:7506
            Text(t("고른 색이 링크 미리보기에도 물들어요.", "Your selected color will also tint the link preview."), // strings:7507
                color = extra.bubbleTheirsText, style = TgText.messageSmall.copy(fontWeight = FontWeight.Normal))
        }
        Text(Format.clock(System.currentTimeMillis() / 1000 - 3600 + 60), color = extra.bubbleMeta, style = TgText.messageTime, modifier = Modifier.align(Alignment.End))
    }
}

@Composable
private fun QuoteBlock(c: Color, emoji: String?, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(c.copy(alpha = 0.10f)).drawBehind {
        drawRect(c, size = Size(3.dp.toPx(), size.height))
    }) {
        QuotePattern(emoji, Modifier.align(Alignment.TopEnd).padding(end = 8.dp, top = 4.dp))
        Column(Modifier.padding(start = 9.dp, end = 8.dp, top = 3.dp, bottom = 4.dp)) { content() }
    }
}

/**
 * The Profile page (ProfilePreview :3290-3640): a 230 header (avatar 86 at 82 from the bottom, name 20
 * at 40.33, "online" 14 at 20.66), then the colours. Profile colours are server data we do not have.
 */
@Composable
private fun ProfilePage(th: PremiumTheme, state: UiState, onName: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 84.dp)) {
        Box(Modifier.fillMaxWidth().height(230.dp - 56.dp).background(th.actionBar)) {
            Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(state.name, state.account, 86.dp)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(state.name, color = th.black, fontSize = 20.sp, fontWeight = FontWeight.Medium)
                    PremiumMark(if (state.premium?.active == true) state.myLook ?: PremiumLook(null, null, null, null) else null, 20.dp)
                }
                Text(t("온라인", "online"), color = th.blueIcon, fontSize = 14.sp) // Online strings:1901
            }
        }
        Spacer(Modifier.height(16.dp))
        Column(Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(th.white)) {
            Row(Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t("프로필 색", "Profile color"), color = th.black, fontSize = 16.sp, modifier = Modifier.weight(1f))
                Text(t("준비 중", "Coming soon"), color = th.grayText, fontSize = 16.sp)
            }
            Box(Modifier.fillMaxWidth().padding(start = 20.dp).height(1.dp).background(th.divider))
            Row(Modifier.fillMaxWidth().height(50.dp).padding(start = 20.dp, end = 19.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t("프로필에 아이콘 넣기", "Add Icons to Profile"), color = th.grayText, fontSize = 16.sp, modifier = Modifier.weight(1f)) // UserProfileIcon strings:7512
                Text(t("끔", "Off"), color = th.grayText, fontSize = 16.sp)
            }
        }
        // UserProfileHint2 strings:7514 — "Change >" goes to the Name page (:464-471).
        InfoText(th, t("이름 색을 바꾸고 나에게 온 답장을 꾸밀 수도 있어요.", "You can also change color of your name and customize replies to you."), onName, t("바꾸기 >", "Change >"))
    }
}
