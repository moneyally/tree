package app.tree.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Gif
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.StickyNote2
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.tree.shared.LiteMode
import app.tree.shared.Looks

/** A switch with checkboxes under it (LiteModeSettingsActivity.updateItems:243-300). */
private data class LiteItem(val icon: ImageVector, val title: () -> String, val flags: Int, val subs: List<Pair<() -> String, Int>> = emptyList())

private val ITEMS = listOf(
    LiteItem(Icons.Outlined.StickyNote2, { t("움직이는 스티커", "Animated Stickers") }, LiteMode.STICKERS, listOf(
        { t("키보드에서 재생", "Autoplay in keyboard") } to LiteMode.STICKERS_KEYBOARD, { t("대화에서 재생", "Autoplay in chat") } to LiteMode.STICKERS_CHAT,
    )),
    LiteItem(Icons.Outlined.EmojiEmotions, { t("움직이는 이모지", "Animated Emoji") }, LiteMode.EMOJI, listOf(
        { t("키보드에서 재생", "Autoplay in keyboard") } to LiteMode.EMOJI_KEYBOARD, { t("반응 메뉴에서 재생", "Autoplay in reactions menu") } to LiteMode.EMOJI_REACTIONS,
        { t("대화에서 재생", "Autoplay in chat") } to LiteMode.EMOJI_CHAT,
    )),
    LiteItem(Icons.Outlined.Forum, { t("대화 안 애니메이션", "Animations in Chats") }, LiteMode.CHAT, listOf(
        { t("배경 회전", "Background rotation") } to LiteMode.CHAT_BACKGROUND, { t("주제 옆 메뉴", "Side menu in topics") } to LiteMode.CHAT_FORUM_TWOCOLUMN,
        { t("움직이는 스포일러 효과", "Animated spoiler effect") } to LiteMode.CHAT_SPOILER, { t("흐림 효과", "Blur") } to LiteMode.CHAT_BLUR,
        { t("확대 애니메이션", "Zoom animations") } to LiteMode.CHAT_SCALE, { t("먼지처럼 사라지는 삭제", "Dust-effect deletion") } to LiteMode.CHAT_THANOS,
    )),
    LiteItem(Icons.Outlined.Call, { t("통화 애니메이션", "Animations in Calls") }, LiteMode.CALLS),
    LiteItem(Icons.Outlined.Videocam, { t("동영상 자동 재생", "Autoplay Videos") }, LiteMode.AUTOPLAY_VIDEOS),
    LiteItem(Icons.Outlined.Gif, { t("GIF 자동 재생", "Autoplay GIFs") }, LiteMode.AUTOPLAY_GIFS),
    LiteItem(Icons.Outlined.AutoAwesome, { t("반짝이 효과", "Particles") }, LiteMode.PARTICLES),
)

/** Power Saving (LiteModeSettingsActivity; title PowerUsage "Power Usage"). */
@Composable
internal fun LiteModePage() {
    val look by Looks.state.collectAsState()
    val saving by LiteMode.saving.collectAsState()
    LaunchedEffect(look.powerSaver) { LiteMode.checkBattery(look) }
    val expanded = remember { mutableStateOf(setOf<Int>()) }
    // Low power mode: Always Disabled (0) … When below N% … Always Enabled (100).
    CardGroup(title = t("저전력 모드", "Low power mode")) {
        val level = look.powerSaver
        Row(Modifier.fillMaxWidth().padding(horizontal = 21.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(t("끔", "Off"), style = TgText.settingsValue, color = extra.muted)
            Text(when {
                level <= 0 -> t("항상 끔", "Always Disabled")
                level >= 100 -> t("항상 켬", "Always Enabled")
                else -> t("배터리 $level% 이하일 때", "When below $level%")
            }, style = TgText.settingsValue, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
            Text(t("켬", "On"), style = TgText.settingsValue, color = extra.muted)
        }
        Slider(level / 100f, { v -> Looks.update { it.copy(powerSaver = Math.round(v * 100)) } }, modifier = Modifier.padding(horizontal = 12.dp),
            colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.primary, activeTrackColor = MaterialTheme.colorScheme.primary))
    }
    Caption(when {
        look.powerSaver <= 0 -> t("배터리가 적어도 전력 사용을 줄이지 않고 모든 애니메이션을 그대로 보여줘요.", "Never reduce power usage and keep all animations even when your battery is low.")
        look.powerSaver >= 100 -> t("배터리 잔량과 상관없이 항상 전력 사용을 줄여요.", "Always reduce power usage regardless of your battery level.")
        else -> t("배터리가 ${look.powerSaver}% 아래로 내려가면 전력 사용과 애니메이션을 자동으로 줄여요.", "Automatically reduce power usage and animations when your battery is below ${look.powerSaver}%.")
    })
    CardGroup(title = t("절전 옵션", "Power saving options")) {
        ITEMS.forEachIndexed { i, item ->
            if (i > 0) RowDivider(64.dp)
            val open = i in expanded.value
            LiteSwitchRow(item, look.lite, saving, open, onExpand = { expanded.value = if (open) expanded.value - i else expanded.value + i }) { on ->
                if (saving) return@LiteSwitchRow
                Looks.update { LiteMode.toggled(it, item.flags, on) }
            }
            if (open) item.subs.forEach { (name, flag) ->
                Row(Modifier.fillMaxWidth().clickable(enabled = !saving) { Looks.update { LiteMode.toggled(it, flag, !LiteMode.setting(it, flag)) } }.heightIn(min = 48.dp).padding(start = 56.dp, end = 21.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(LiteMode.setting(look, flag), { on -> Looks.update { LiteMode.toggled(it, flag, on) } }, enabled = !saving, colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary))
                    Text(name(), style = TgText.settingsTitle)
                }
            }
        }
    }
    if (saving) Caption(t("이 설정을 바꾸려면 저전력 모드를 끄세요.", "Please turn off Low Power Mode to change these settings."))
    Spacer(Modifier.height(6.dp))
    CardGroup {
        CheckRow(t("부드러운 화면 전환", "Enable Smooth Transitions"), null, look.smoothTransitions) { v -> Looks.update { it.copy(smoothTransitions = v) } }
    }
    Caption(t("앱의 화면 사이를 넘길 때 움직이는 전환을 끌 수 있어요.", "You can disable animated transitions between different sections of the apps."))
    // Secretgram's own, kept from before: typing dots and the background stand still.
    CardGroup(title = "Secretgram") {
        SwitchRow(t("애니메이션 줄이기", "Reduce animations"), t("입력 중 점, 배경 같은 움직임을 멈춰요", "Typing dots and the background stand still"), look.reduceMotion,
            Icons.Rounded.BatterySaver, TreeColors.TileOrange) { on -> Looks.update { it.copy(reduceMotion = on) } }
    }
    Caption(t("절전 설정은 이 기기에만 저장돼요. 지금 앱에서 움직이는 것은 대화 배경 회전과 입력 중 점이에요.", "Saved on this device only. What moves in the app today: the chat background rotation and the typing dots."))
}

/** The switch row: icon, title, "n/m" for a group, an arrow, a line and a switch. */
@Composable
private fun LiteSwitchRow(item: LiteItem, lite: Int, saving: Boolean, open: Boolean, onExpand: () -> Unit, onToggle: (Boolean) -> Unit) {
    val on = !saving && (lite and item.flags) != 0
    val group = item.subs.size > 1
    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable { if (group) onExpand() else onToggle(!on) }.heightIn(min = 50.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(item.icon, null, tint = extra.muted, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(20.dp))
            Text(item.title(), style = TgText.settingsTitle)
            if (group) {
                val n = item.subs.count { (lite and it.second) != 0 }
                Spacer(Modifier.width(6.dp))
                Text("$n/${item.subs.size}", style = TgText.header)
                Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = extra.muted, modifier = Modifier.size(20.dp))
            }
        }
        if (group) Box(Modifier.width(1.dp).height(28.dp).background(extra.divider))
        Box(Modifier.padding(start = 14.dp, end = 18.dp)) {
            Switch(on, { onToggle(it) }, enabled = !saving, colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary))
        }
    }
}
