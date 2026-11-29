package app.tree.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.automirrored.rounded.KeyboardReturn
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.tree.shared.Look
import app.tree.shared.Looks

/** 화면: theme, text size and how chats look, on this device. */
@Composable
internal fun LookPage(nav: TreeNav? = null) {
    val look by Looks.state.collectAsState()
    CardGroup(title = t("테마", "Theme")) {
        Choices(
            listOf("system" to t("기기 설정", "System"), "dark" to t("어둡게", "Dark"), "light" to t("밝게", "Light")),
            look.theme,
        ) { v -> Looks.update { it.copy(theme = v) } }
    }
    val sizeNames = listOf(t("작게", "Small"), t("보통", "Normal"), t("크게", "Large"), t("더 크게", "Larger"), t("가장 크게", "Largest"))
    CardGroup(title = t("글자 크기", "Text size") + " · " + (sizeNames.getOrNull(Look.SCALES.indexOf(look.textScale)) ?: "")) {
        // Each option is a 가 in its own size, kept the same whatever size is chosen, so the row always fits.
        val density = LocalDensity.current
        Choices(Look.SCALES.map { it to "" }, look.textScale, label = { v, on ->
            Text(t("가", "A"), fontSize = with(density) { (15 * v).dp.toSp() }, fontWeight = if (on) FontWeight.Medium else null,
                color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
        }) { v -> Looks.update { it.copy(textScale = v) } }
        Preview(look)
    }
    CardGroup(title = t("대화 화면", "Chats")) {
        // Reference: Chat Settings → "Change Chat Background" (ThemeActivity.java:2784).
        SettingsRow(t("대화 배경 바꾸기", "Change Chat Background"), null, Icons.Rounded.Wallpaper, TreeColors.TileTeal, onClick = { nav?.push(Route.Wallpapers()) })
        RowDivider()
        // Then "Change Your Color" (ThemeActivity.java:766, changeUserColor after backgroundRow).
        ChangeColorRow(nav)
        RowDivider()
        SwitchRow(t("배경 무늬", "Background pattern"), t("끄면 단색 배경이에요", "Off: a plain background"), look.wallpaper, Icons.Rounded.Wallpaper, TreeColors.TileTeal) { on -> Looks.update { it.copy(wallpaper = on) } }
        RowDivider()
        SwitchRow(t("촘촘하게 보기", "Compact"), t("한 화면에 더 많은 메시지", "More messages on screen"), look.compact, Icons.Rounded.ViewAgenda, TreeColors.TileIndigo) { on -> Looks.update { it.copy(compact = on) } }
        RowDivider()
        SwitchRow(t("이모지 크게 보기", "Large emoji"), t("이모지만 보내면 크게", "Emoji alone show large"), look.bigEmoji, Icons.Rounded.EmojiEmotions, TreeColors.TileAmber) { on -> Looks.update { it.copy(bigEmoji = on) } }
        RowDivider()
        // Reference: Chat Settings → StickersName / StickersNameInfo2 → StickersActivity.
        SettingsRow(t("스티커와 이모지", "Stickers"), t("스티커, 이모지 관리", "Manage stickers, emoji and reactions"), Icons.Rounded.EmojiEmotions, TreeColors.TileOrange, onClick = { nav?.push(Route.Stickers()) })
    }
    Caption(t("화면 설정은 이 기기에만 저장돼요.", "These are saved on this device only."))
}

/** The device-only handling rows on the 대화 설정 page. */
@Composable
internal fun ChatHandlingCard(platform: TreePlatform) {
    val look by Looks.state.collectAsState()
    CardGroup(title = t("이 기기에서", "On this device")) {
        SwitchRow(t("밀어서 답장", "Swipe to reply"), t("말풍선을 오른쪽으로 밀면 답장해요", "Swipe a bubble right to answer it"), look.swipeReply, Icons.AutoMirrored.Rounded.Reply, TreeColors.TileBlue) { on -> Looks.update { it.copy(swipeReply = on) } }
        if (!platform.isPhone) {
            RowDivider()
            SwitchRow(
                t("Enter로 보내기", "Enter sends"),
                if (look.enterSends) t("줄 바꿈은 Shift+Enter", "Shift+Enter for a new line") else t("보내기는 Ctrl+Enter", "Ctrl+Enter sends"),
                look.enterSends, Icons.AutoMirrored.Rounded.KeyboardReturn, TreeColors.TileGrey,
            ) { on -> Looks.update { it.copy(enterSends = on) } }
        }
    }
}

/** A row of pills; the chosen one filled. */
@Composable
private fun <T> Choices(
    options: List<Pair<T, String>>, current: T,
    label: @Composable (T, Boolean) -> Unit = { v, on ->
        Text(options.first { it.first == v }.second, style = MaterialTheme.typography.labelLarge, maxLines = 1, fontWeight = if (on) FontWeight.Medium else null,
            color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
    },
    onPick: (T) -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (v, _) ->
            val on = v == current
            Box(
                Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(21.dp))
                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
                    .clickable { onPick(v) },
                contentAlignment = Alignment.Center,
            ) { label(v, on) }
        }
    }
}

/** Two bubbles as the chat draws them, in the chosen size, so the change shows right away. */
@Composable
private fun Preview(look: Look) {
    val dark = isDarkTheme
    val w = if (look.wallpaper) look.wallpaper(dark) else app.tree.shared.Wallpaper("c", listOf(0), 0, 0, 0)
    val box = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp).clip(RoundedCornerShape(18.dp))
    Box(box.let { if (look.wallpaper) it else it.background(extra.chatBackground) }) {
        if (look.wallpaper) WallpaperBox(w, null, Modifier.matchParentSize())
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(if (look.compact) 3.dp else 6.dp)) {
            Bubble(t("글자 크기는 이 정도가 어때요?", "How does this size look?"), mine = false)
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) { Bubble(t("읽기 편해요", "Easy to read"), mine = true) }
        }
    }

}

@Composable
private fun Bubble(text: String, mine: Boolean) {
    val shape = remember(mine) { BubbleShape(mine, first = true, last = true) }
    Text(
        text, style = MaterialTheme.typography.bodyLarge, color = if (mine) extra.bubbleMineText else extra.bubbleTheirsText,
        modifier = Modifier.widthIn(max = 260.dp).clip(shape).background(if (mine) extra.bubbleMine else extra.bubbleTheirs)
            .padding(start = 12.dp + if (mine) 0.dp else shape.tail, end = 12.dp + if (mine) shape.tail else 0.dp, top = 7.dp, bottom = 7.dp),
    )
}

/** 절전 (reference: Power Saving): fewer animations on this device. */
@Composable
internal fun PowerPage() {
    val look by Looks.state.collectAsState()
    CardGroup {
        SwitchRow(t("애니메이션 줄이기", "Reduce animations"), t("입력 중 점, 부드러운 스크롤 같은 움직임을 멈춰요", "Typing dots and smooth scrolling stop"), look.reduceMotion,
            Icons.Rounded.BatterySaver, TreeColors.TileOrange) { on -> Looks.update { it.copy(reduceMotion = on) } }
    }
    Caption(t("절전 설정은 이 기기에만 저장돼요.", "Saved on this device only."))
}

/** 도움말 pages: what Secretgram is, the questions people ask, and what it keeps. */
@Composable
internal fun HelpPage(page: String) {
    val items: List<Pair<String, String>> = when (page) {
        "faq" -> listOf(
            t("서버가 내 대화를 볼 수 있나요?", "Can the server read my chats?") to t("아니요. 1:1, 그룹, 비공개 채널은 끝단 암호화(MLS)돼서 내 기기와 상대 기기만 읽어요. 공개 공간만 서버에 그대로 있어요.", "No. 1:1 chats, groups and private channels are end-to-end encrypted (MLS); only your devices and theirs read them. Only public spaces are kept as is on the server."),
            t("전화번호가 필요한가요?", "Do I need a phone number?") to t("아니요. 이름과 기기 잠금 문장만으로 시작하고, 아이디·QR·링크로 친구를 찾아요.", "No. Start with a name and a passphrase; find people by username, QR code or link."),
            t("폰을 잃어버리면요?", "What if I lose my phone?") to t("복구 문구(24단어)로 계정을 되찾아요. 설정 → 계정에서 만들어 두세요. 다른 기기를 연결해 두어도 돼요.", "Get your account back with the 24-word recovery phrase (Settings → Account), or from another linked device."),
            t("상대가 진짜 그 사람인지 어떻게 알아요?", "How do I know it's really them?") to t("대화 정보 → 안전 번호에서 숫자나 QR을 서로 비교하세요. 같으면 중간에 누가 끼어들지 않은 거예요.", "Compare the safety number or QR under chat info. If they match, nobody is in between."),
            t("고스트 모드는 무엇인가요?", "What is ghost mode?") to t("읽음·입력 중·접속 표시를 보내지 않고, 남이 지우거나 고친 메시지를 이 기기에만 남겨 보는 기능이에요. 설정 → 고스트 모드.", "It sends no read, typing or online signals and keeps what others delete or edit on this device only. Settings → Ghost Mode."),
            t("봇과 스티커 팩은 어떻게 만들어요?", "How do I make bots and sticker packs?") to t("BotFather(@BotFather)에게 /newbot, /newpack 이라고 보내세요.", "Send /newbot or /newpack to BotFather (@BotFather)."),
        )
        "features" -> listOf(
            t("끝단 암호화 그룹·채널", "End-to-end groups and channels") to t("작은 대화부터 큰 그룹, 비공개 채널까지 같은 표준 암호화(MLS, 양자 내성 키 교환 포함)를 써요.", "From small chats to large groups and private channels, all use the same standard encryption (MLS, with post-quantum key exchange)."),
            t("고스트 모드", "Ghost mode") to t("표시를 숨기고, 지운 메시지와 수정 기록을 기기에 남겨요.", "Hide your signals; keep deleted messages and edit history on your device."),
            t("폴더·보관함·고정", "Folders, archive, pins") to t("대화를 폴더로 나누고, 보관하고, 위에 고정해요.", "Sort chats into folders, archive them, pin them on top."),
            t("예약·조용히 보내기·리마인더", "Schedule, silent send, reminders") to t("보내기 버튼을 길게 누르세요.", "Hold the send button."),
            t("사진 편집·음성 메시지·투표·위치", "Photo editor, voice, polls, location") to t("첨부 버튼에서 골라요.", "From the attach button."),
            t("기기 연결", "Linked devices") to t("PC와 다른 폰을 QR로 연결해요. 두 기기에 같은 숫자가 나와야 해요.", "Link a computer or another phone by QR; both show the same digits."),
        )
        else -> listOf(
            t("초안", "Draft") to t("아래는 지금 앱이 실제로 하는 일이에요. 정식 처리방침은 법률 검토 후 나와요(변호사 확인 필요).", "What the app does today. The formal policy follows a legal review."),
            t("서버가 가진 것", "What the server holds") to t("계정 공개키, 아이디의 해시(켰을 때만), 전달을 기다리는 암호화된 메시지(30일 뒤 삭제), 암호화된 첨부 파일. 대화 내용과 연락처 목록은 없어요.", "Account public keys, a hash of your username (if set), encrypted messages waiting for delivery (deleted after 30 days), encrypted attachments. No chat content or contact list."),
            t("기기에만 있는 것", "Only on your device") to t("대화 기록, 연락처, 검색 색인, 고스트 모드 기록, 화면 설정. 기기 잠금 문장으로 암호화된 DB에 있어요.", "History, contacts, search index, ghost mode copies, display settings — in a database encrypted with your passphrase."),
            t("기록하지 않는 것", "Not logged") to t("IP 주소와 요청 내용은 서버 로그에 남기지 않아요.", "IP addresses and request bodies are not logged."),
        )
    }
    items.forEach { (q, a) ->
        CardGroup(title = q) { Text(a, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp)) }
    }
}
