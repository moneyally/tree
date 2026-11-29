package app.tree.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.Brightness4
import androidx.compose.material.icons.rounded.Brightness5
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.BrightnessLow
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tree.shared.Look
import app.tree.shared.Looks

/*
 * 대화 설정 = reference ThemeActivity(THEME_TYPE_BASIC), rows in its updateRows order
 * (ThemeActivity.java:765-818): text size, background, your colour, colour theme, message
 * corners, chat list view, (app icon), swipe gesture, auto-night, (browser), animations,
 * stickers, (media and sound), other settings. Rows in brackets are left out, see
 * docs/PARITY_SCREENS.md §4 for why.
 */

/** Picks a theme as the reference list does (ThemesHorizontalListCell.selectTheme): dark ones become the last dark theme, auto-night turns off. */
internal fun pickTheme(key: String, onAutoNightOff: (String) -> Unit = {}) {
    val dark = key in Look.DARK_THEMES
    val was = Looks.state.value.nightMode
    Looks.update { l -> if (dark) l.copy(darkTheme = key, theme = "dark", nightMode = "none") else l.copy(dayTheme = key, theme = "light", nightMode = "none") }
    // Theme.turnOffAutoNight (Theme.java:10247): AutoNightSystemModeOff / AutoNightModeOff.
    if (was != "none") onAutoNightOff(if (was == "system") t("기기 설정 테마를 껐어요", "System Default theme is disabled") else t("자동 밤 모드를 껐어요", "Auto-Night Mode is off"))
}

/** "Adaptive Night"-style value of the Auto-Night row (ThemeActivity.java:2737-2752): type + night theme name, or Off. */
internal fun nightValue(l: Look): String {
    if (l.nightMode == "none") return t("꺼짐", "Off")
    val type = when (l.nightMode) {
        "scheduled" -> t("예약", "Scheduled")
        "system" -> t("기기 설정", "System Default")
        else -> t("자동", "Adaptive")
    }
    return type + " " + Themes.name(l.nightTheme)
}

@Composable
internal fun ChatThemeSettings(nav: TreeNav?, platform: TreePlatform?) {
    val look by Looks.state.collectAsState()
    var notice by remember { mutableStateOf<String?>(null) }
    // textSizeHeaderRow + textSizeRow (TextSizeCell: 12..30, value at the right, preview below).
    CardGroup(title = t("메시지 글자 크기", "Message text size")) {
        TgSlider(look.fontSize, 12, 30) { v -> Looks.update { it.copy(fontSize = v) } }
        PreviewMessages(look)
        RowDivider(0.dp)
        // backgroundRow (ThemeActivity.java:2784, msg_background) and changeUserColor.
        SettingsRow(t("대화 배경 바꾸기", "Change Chat Background"), null, Icons.Rounded.Wallpaper, TreeColors.TileTeal, titleColor = MaterialTheme.colorScheme.primary, onClick = { nav?.push(Route.Wallpapers()) })
        SettingsRow(t("내 색 바꾸기", "Change Your Color"), null, Icons.Rounded.ColorLens, TreeColors.TileViolet, titleColor = MaterialTheme.colorScheme.primary, onClick = { nav?.push(Route.Settings("peer_color")) })  // PeerColor.kt
    }
    // themeHeaderRow "Color theme" + themeListRow2 (DefaultThemesPreviewCell: list, Switch to Night/Day Mode, Browse Themes).
    CardGroup(title = t("색 테마", "Color theme")) {
        ThemeCards(look, Themes.all.map { it.key }) { pickTheme(it) { n -> notice = n } }
        val night = isDarkTheme
        SettingsRow(
            if (night) t("낮 모드로 바꾸기", "Switch to Day Mode") else t("밤 모드로 바꾸기", "Switch to Night Mode"), null,
            if (night) Icons.Rounded.Brightness5 else Icons.Rounded.Brightness4, TreeColors.TileIndigo, titleColor = MaterialTheme.colorScheme.primary,
            // DefaultThemesPreviewCell.java:174-265: lastDayTheme "Blue" / lastDarkTheme, then auto-night off.
            onClick = { pickTheme(if (night) look.dayTheme else look.darkTheme) { n -> notice = n } },
        )
        SettingsRow(t("테마 둘러보기", "Browse Themes"), null, Icons.Rounded.Palette, TreeColors.TileBlue, titleColor = MaterialTheme.colorScheme.primary, onClick = { nav?.push(Route.Settings("themes")) })
    }
    // bubbleRadiusHeaderRow + bubbleRadiusRow (BubbleRadiusCell: 0..17).
    CardGroup(title = t("메시지 모서리", "Message corners")) {
        TgSlider(look.bubbleRadius, 0, 17) { v -> Looks.update { it.copy(bubbleRadius = v) } }
    }
    // chatListHeaderRow + chatListRow (ChatListCell).
    CardGroup(title = t("대화 목록 보기", "Chat list view")) { ChatListViewPicker(look.threeLines) { v -> Looks.update { it.copy(threeLines = v) } } }
    // swipeGestureHeaderRow + swipeGestureRow + info.
    SwipeSettingCard()
    Caption(t("대화 목록에서 왼쪽으로 밀 때마다 할 동작을 정해요.", "Set up which action you want to perform each time you swipe to left in the chat list."))
    CardGroup {
        // nightThemeRow (NotificationsCheckCell: value, switch at the right toggles off / adaptive).
        SettingsRow(t("자동 밤 모드", "Auto-Night Mode"), nightValue(look), Icons.Rounded.NightsStay, TreeColors.TileIndigo, onClick = { nav?.push(Route.Settings("night")) }, trailing = {
            Switch(look.nightMode != "none", { on ->
                // The reference switches to Adaptive; a device without a light sensor follows the system instead (ours).
                Looks.update { it.copy(nightMode = if (!on) "none" else if (platform?.ambientLight != null) "adaptive" else "system") }
            }, colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary))
        })
        // liteModeRow "Animations" + LiteModeInfo, stickersRow "Stickers" + StickersNameInfo2.
        SettingsRow(t("애니메이션", "Animations"), t("움직임 효과를 줄여 전력을 아껴요.", "Reduce motion effects to save power."), Icons.Rounded.Animation, TreeColors.TileOrange, onClick = { nav?.push(Route.Settings("power")) })
        SettingsRow(t("스티커", "Stickers"), t("스티커, 이모지, 반응 관리", "Manage stickers, emoji and reactions"), Icons.Rounded.EmojiEmotions, TreeColors.TileAmber, onClick = { nav?.push(Route.Settings("stickers")) })
    }
    // otherHeaderRow: Send by Enter (computer here), Distance Units.
    var distance by remember { mutableStateOf(false) }
    CardGroup(title = t("기타 설정", "Other Settings")) {
        if (platform?.isPhone == false) SwitchRow(t("Enter로 보내기", "Send by Enter"),
            if (look.enterSends) t("줄 바꿈은 Shift+Enter", "Shift+Enter for a new line") else t("보내기는 Ctrl+Enter", "Ctrl+Enter sends"), look.enterSends) { on -> Looks.update { it.copy(enterSends = on) } }
        SettingsRow(t("거리 단위", "Distance Units"), null, onClick = { distance = true }, trailing = { Text(distanceName(look.distanceUnits), style = TgText.settingsTitle, color = MaterialTheme.colorScheme.primary) })
    }
    if (distance) RadioDialog(t("거리 단위", "Distance units"), listOf(0, 1, 2), look.distanceUnits, ::distanceName, { distance = false }) { v -> Looks.update { it.copy(distanceUnits = v) } }
    notice?.let { n -> AlertDialog(onDismissRequest = { notice = null }, text = { Text(n) }, confirmButton = {
        TextButton(onClick = { notice = null; nav?.push(Route.Settings("night")) }) { Text(t("설정", "Settings")) }
    }, dismissButton = { TextButton(onClick = { notice = null }) { Text(t("확인", "OK")) } }) }
}

internal fun distanceName(v: Int) = when (v) { 1 -> t("킬로미터", "Kilometers"); 2 -> t("마일", "Miles"); else -> t("자동", "Automatic") }

/** Browse Themes (ThemeActivity THEME_TYPE_THEMES_BROWSER, ThemeActivity.java:740-760): preview, built-in themes, accents. */
@Composable
internal fun BrowseThemesPage() {
    val look by Looks.state.collectAsState()
    val current = look.currentTheme(isDarkTheme)
    CardGroup { PreviewMessages(look) }
    CardGroup(title = t("색 테마", "Color theme")) {
        ThemeCards(look, Themes.all.map { it.key }) { pickTheme(it) }
        AccentRow(current, look.accents[current])
    }
}

/** Auto-Night Mode (ThemeActivity THEME_TYPE_NIGHT, ThemeActivity.java:791-824). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NightModePage(platform: TreePlatform) {
    val look by Looks.state.collectAsState()
    CardGroup {
        listOf("none" to t("사용 안 함", "Disabled"), "scheduled" to t("예약", "Scheduled"), "adaptive" to t("자동", "Adaptive"), "system" to t("기기 설정", "System Default")).forEach { (k, label) ->
            Row(Modifier.fillMaxWidth().clickable { Looks.update { it.copy(nightMode = k) } }.height(Dims.settingsRow).padding(start = 21.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = TgText.settingsTitle, modifier = Modifier.weight(1f))
                if (look.nightMode == k) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
    var pick by remember { mutableStateOf<Boolean?>(null) }
    when (look.nightMode) {
        "scheduled" -> {
            CardGroup(title = t("예약", "Schedule")) {
                SwitchRow(t("현지 일몰·일출 시간 사용", "Use Local Sunset & Sunrise"), null, look.nightByLocation) { on ->
                    Looks.update { it.copy(nightByLocation = on) }
                    if (on && look.nightLat == null) updateLocation(platform)
                }
                if (look.nightByLocation) {
                    SettingsRow(t("위치 업데이트", "Update Location"), null, onClick = { updateLocation(platform) }, trailing = {
                        look.nightLat?.let { Text("%.2f, %.2f".format(it, look.nightLon ?: 0.0), style = TgText.settingsTitle, color = MaterialTheme.colorScheme.primary) }
                    })
                } else {
                    SettingsRow(t("시작", "From"), null, onClick = { pick = true }, trailing = { Text(hhmm(look.nightFrom), style = TgText.settingsTitle, color = MaterialTheme.colorScheme.primary) })
                    SettingsRow(t("끝", "To"), null, onClick = { pick = false }, trailing = { Text(hhmm(look.nightTo), style = TgText.settingsTitle, color = MaterialTheme.colorScheme.primary) })
                }
            }
            if (look.nightByLocation) {
                // AutoNightUpdateLocationInfo (ThemeActivity.java:1915-1930).
                val sun = if (look.nightLat != null && look.nightLon != null) app.tree.shared.SunTimes.minutes(look.nightLat!!, look.nightLon!!) else null
                Caption(t("일몰·일출 시간을 계산하려면 대략적인 위치를 한 번 확인해야 해요. 위치는 이 기기에만 저장돼요.", "Calculating sunset & sunrise times requires a one-time check of your approximate location. Note that this location is only stored locally on your device.") +
                    "\n\n" + t("일몰", "Sunset") + ": " + (sun?.let { hhmm(it.second) } ?: "—") + "\n" + t("일출", "Sunrise") + ": " + (sun?.let { hhmm(it.first) } ?: "—") +
                    if (!platform.hasLocation) "\n\n" + t("이 기기는 위치를 알 수 없어요.", "This device can't tell where it is.") else "")
            }
        }
        "adaptive" -> {
            CardGroup(title = t("밝기 기준", "Brightness threshold")) {
                // BrightnessControlCell: a dim sun, the bar, a bright sun.
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.BrightnessLow, null, tint = extra.muted)
                    Slider(look.nightBrightness, { v -> Looks.update { it.copy(nightBrightness = v) } }, Modifier.weight(1f).padding(horizontal = 8.dp),
                        colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.primary, activeTrackColor = MaterialTheme.colorScheme.primary))
                    Icon(Icons.Rounded.BrightnessHigh, null, tint = extra.muted)
                }
            }
            Caption(t("주변 밝기가 ${(100 * look.nightBrightness).toInt()}%보다 어두우면 밤 테마로 바꿔요.", "Switch to your preferred night theme when ambient lighting falls below ${(100 * look.nightBrightness).toInt()}%.") +
                if (platform.ambientLight == null) "\n" + t("이 기기에는 밝기 센서가 없어서 낮 테마로 있어요.", "This device has no light sensor, so the day theme stays.") else "")
        }
    }
    if (look.nightMode != "none") {
        // preferedHeaderRow "Preferred night theme" + dark themes + their accents.
        CardGroup(title = t("밤에 쓸 테마", "Preferred night theme")) {
            ThemeCards(look, Themes.all.filter { it.dark }.map { it.key }, night = true) { k -> Looks.update { it.copy(nightTheme = k) } }
            AccentRow(look.nightTheme, look.accents[look.nightTheme])
        }
    }
    pick?.let { from ->
        val start = if (from) look.nightFrom else look.nightTo
        val st = rememberTimePickerState(start / 60, start % 60, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pick = null },
            text = { TimePicker(st) },
            confirmButton = { TextButton(onClick = {
                val v = st.hour * 60 + st.minute
                Looks.update { if (from) it.copy(nightFrom = v) else it.copy(nightTo = v) }
                pick = null
            }) { Text(t("확인", "OK"), fontWeight = FontWeight.Medium) } },
            dismissButton = { TextButton(onClick = { pick = null }) { Text(t("취소", "Cancel")) } },
        )
    }
}

private fun updateLocation(platform: TreePlatform) {
    platform.currentLocation { at -> at?.let { (lat, lon, _) -> Looks.update { it.copy(nightLat = lat, nightLon = lon) } } }
}

internal fun hhmm(min: Int) = "%02d:%02d".format(min / 60, min % 60)

/** A stepped bar with the value at the right (TextSizeCell / BubbleRadiusCell: bar 38 dp from 5 dp, value 16 sp 39 dp from the right). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TgSlider(value: Int, from: Int, to: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().height(48.dp).padding(start = 12.dp, end = 21.dp), verticalAlignment = Alignment.CenterVertically) {
        // SeekBarView: a round thumb on a thin bar.
        val ink = MaterialTheme.colorScheme.primary
        Slider(value.toFloat(), { v -> onChange(Math.round(v)) }, Modifier.weight(1f), valueRange = from.toFloat()..to.toFloat(), steps = to - from - 1,
            thumb = { Box(Modifier.size(18.dp).clip(CircleShape).background(ink)) },
            track = { st ->
                val f = ((st.value - st.valueRange.start) / (st.valueRange.endInclusive - st.valueRange.start)).coerceIn(0f, 1f)
                Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                    drawRoundRect(ink.copy(alpha = 0.2f), cornerRadius = CornerRadius(2.dp.toPx()))
                    drawRoundRect(ink, size = Size(size.width * f, size.height), cornerRadius = CornerRadius(2.dp.toPx()))
                }
            })
        Text(value.toString(), fontSize = 16.sp, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.End, modifier = Modifier.width(30.dp))
    }
}

/**
 * ThemePreviewMessagesCell (type 0): Bob Harris's "Good morning! 👋" answered by "Do you know
 * what time it is?", and mine "It's morning in Tokyo 😎", in the chosen size and corners.
 */
@Composable
internal fun PreviewMessages(look: Look) {
    val dark = isDarkTheme
    val w = if (look.wallpaper) look.wallpaper(dark) else app.tree.shared.Wallpaper("c", listOf(0), 0, 0, 0)
    Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp).clip(RoundedCornerShape(18.dp)).let { if (look.wallpaper) it else it.background(extra.chatBackground) }) {
        if (look.wallpaper) WallpaperBox(w, null, Modifier.matchParentSize())
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(if (look.compact) 3.dp else 6.dp)) {
            PreviewBubble(t("지금 몇 시인지 알아요?", "Do you know what time it is?"), mine = false, radius = look.bubbleRadius,
                reply = t("밥 해리스", "Bob Harris") to t("좋은 아침! 👋", "Good morning! 👋"), time = "15:56")
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) { PreviewBubble(t("도쿄는 아침이에요 😎", "It's morning in Tokyo 😎"), mine = true, radius = look.bubbleRadius, time = "16:02") }
        }
    }
}

@Composable
private fun PreviewBubble(text: String, mine: Boolean, radius: Int, reply: Pair<String, String>? = null, time: String) {
    val shape = remember(mine, radius) { BubbleShape(mine, first = true, last = true, radius = radius.dp) }
    val ink = if (mine) extra.bubbleMineText else extra.bubbleTheirsText
    Column(
        Modifier.widthIn(max = 280.dp).clip(shape).background(if (mine) extra.bubbleMine else extra.bubbleTheirs)
            .padding(start = 10.dp + if (mine) 0.dp else shape.tail, end = 10.dp + if (mine) shape.tail else 0.dp, top = 6.dp, bottom = 6.dp),
    ) {
        reply?.let { (who, what) ->
            val line = extra.names[5]
            Row(Modifier.padding(bottom = 4.dp).clip(RoundedCornerShape(4.dp)).background(line.copy(alpha = 0.1f))) {
                Box(Modifier.width(3.dp).height(38.dp).background(line))
                Column(Modifier.padding(horizontal = 7.dp, vertical = 2.dp)) {
                    Text(who, style = TgText.messageSmall, color = line, maxLines = 1)
                    Text(what, style = TgText.messageSmall.copy(fontWeight = FontWeight.Normal), color = ink, maxLines = 1)
                }
            }
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(text, style = TgText.message, color = ink, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(8.dp))
            Text(time, style = TgText.messageTime, color = if (mine) extra.bubbleMineMeta else extra.bubbleMeta)
            if (mine) Icon(Icons.Rounded.DoneAll, null, tint = extra.readTick, modifier = Modifier.padding(start = 2.dp).size(15.dp))
        }
    }
}

/**
 * The built-in themes side by side (ThemesHorizontalListCell.InnerThemeView): a 76 × 97 dp card,
 * radius 6, the theme's preview background with an in and an out bubble (43 × 14 at 6,22 and
 * 27,41), a check at the top right, the name in 13 sp below.
 */
@Composable
internal fun ThemeCards(look: Look, keys: List<String>, night: Boolean = false, onPick: (String) -> Unit) {
    val current = if (night) look.nightTheme else look.currentTheme(isDarkTheme)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 22.dp, end = 7.dp, top = 11.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(15.dp)) {
        keys.forEach { k ->
            val info = Themes.info(k)
            val c = remember(k, look.accents[k]) { Themes.colors(k, look.accents[k]) }
            val on = k == current
            Column(Modifier.width(76.dp).clickable { onPick(k) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(76.dp, 97.dp).clip(RoundedCornerShape(6.dp)).background(Color(info.previewBg))
                    .border(if (on) 2.dp else 0.5.dp, if (on) MaterialTheme.colorScheme.primary else extra.divider, RoundedCornerShape(6.dp))) {
                    Box(Modifier.offset(6.dp, 22.dp).size(43.dp, 14.dp).clip(RoundedCornerShape(7.dp)).background(Color(c.getValue("chat_inBubble"))))
                    Box(Modifier.offset(27.dp, 41.dp).size(43.dp, 14.dp).clip(RoundedCornerShape(7.dp)).background(Color(c.getValue("chat_outBubble"))))
                    Box(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp).size(20.dp).clip(CircleShape)
                        .background(if (on) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
                        if (on) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(Themes.name(k), fontSize = 13.sp, maxLines = 1, color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

/**
 * The accent circles of a theme (ThemeActivity.InnerAccentView: 62 dp cells, radius 20; picked:
 * a 3 dp ring and three white dots; one with its own bubble colour shows it as an 8 dp dot).
 */
@Composable
internal fun AccentRow(theme: String, picked: Int?) {
    val list = Themes.accents.getValue(theme)
    val current = picked ?: Themes.defaultAccent(theme)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 11.dp)) {
        list.forEach { a ->
            val on = a.id == current
            Canvas(Modifier.size(62.dp).clickable { Looks.update { it.copy(accents = it.accents + (theme to a.id)) } }) {
                val r = 20.dp.toPx(); val ctr = Offset(size.width / 2, size.height / 2)
                val col = Color(a.color)
                if (on) drawCircle(col, r - 1.5.dp.toPx(), ctr, style = Stroke(3.dp.toPx()))
                drawCircle(col, if (on) r - 5.dp.toPx() else r, ctr)
                if (on) listOf(-7f, 0f, 7f).forEach { dx -> drawCircle(Color.White, 2.dp.toPx(), Offset(ctr.x + dx.dp.toPx(), ctr.y)) }
                else if (a.myMessages != 0) drawCircle(Color(a.myMessages), 8.dp.toPx(), ctr)
            }
        }
    }
}

/**
 * Chat list view (ChatListCell): two pictures, two and three lines, each a rounded 74 dp box with
 * two rows (a circle of 11 dp at 22 dp, bars from 41 dp), a radio at the top right, the name in 13 sp below.
 */
@Composable
internal fun ChatListViewPicker(three: Boolean, onPick: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 21.dp, end = 21.dp, top = 10.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(false, true).forEach { v ->
            val on = v == three
            val ink = extra.muted
            val accent = MaterialTheme.colorScheme.primary
            Column(Modifier.weight(1f).clickable { onPick(v) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(74.dp)) {
                    Canvas(Modifier.matchParentSize()) {
                        drawRoundRect(if (on) accent else ink.copy(alpha = 0.4f), cornerRadius = CornerRadius(6.dp.toPx()), style = Stroke(if (on) 2.dp.toPx() else 1.dp.toPx()))
                        listOf(21f, 53f).forEach { cy0 ->
                            val cy = cy0.dp.toPx()
                            drawCircle(ink.copy(alpha = 0.35f), 11.dp.toPx(), Offset(22.dp.toPx(), cy))
                            val lines = if (v) 3 else 2
                            for (i in 0 until lines) {
                                val (top, h) = if (v) (cy - (8.3f - i * 7).dp.toPx()) to 3.dp.toPx() else (cy - (7 - i * 10).dp.toPx()) to 4.dp.toPx()
                                val right = size.width - (if (i == 0) 72 else 48).dp.toPx()
                                drawRoundRect(ink.copy(alpha = if (i == 0) 0.5f else 0.3f), Offset(41.dp.toPx(), top), Size((right - 41.dp.toPx()).coerceAtLeast(4f), h), CornerRadius(2.dp.toPx()))
                            }
                        }
                    }
                    RadioButton(on, { onPick(v) }, Modifier.align(Alignment.TopEnd).size(22.dp).padding(2.dp))
                }
                Spacer(Modifier.height(8.dp))
                Text(if (v) t("세 줄", "Three lines") else t("두 줄", "Two lines"), fontSize = 13.sp, color = if (on) accent else MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

/** A list of choices with radio marks (RadioColorCell dialogs: distance units). */
@Composable
internal fun <T> RadioDialog(title: String, options: List<T>, current: T, label: (T) -> String, onDismiss: () -> Unit, onPick: (T) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { o ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onPick(o); onDismiss() }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(o == current, { onPick(o); onDismiss() })
                        Text(label(o), style = TgText.settingsTitle)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(t("취소", "Cancel")) } },
    )
}
