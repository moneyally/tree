package app.tree.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tree.shared.AppModel
import app.tree.shared.UiState
import kotlinx.coroutines.launch
import uniffi.tree_ffi.PremiumLook

/** Premium looks of the open chat's members (member id), for names and quotes. */
val LocalLooks = compositionLocalOf<Map<String, PremiumLook>> { emptyMap() }

/** The gradient of the premium star (reference SettingsActivity premium row: 0xFFB659FF → 0xFF617CFF). */
private val StarGradient = listOf(Color(0xFFB659FF), Color(0xFF617CFF))

/**
 * What a premium member shows after the name, as the reference app does:
 * the status emoji, or else the premium star. Nothing for others.
 */
@Composable
fun PremiumMark(look: PremiumLook?, size: Dp = 16.dp) {
    look ?: return
    Spacer(Modifier.width(4.dp))
    val status = look.statusEmoji
    if (status != null) Text(status, fontSize = (size.value * 0.95f).sp)
    else Icon(Icons.Rounded.Star, t("프리미엄", "Premium"), tint = StarGradient.first(), modifier = Modifier.size(size))
}

/** The reply logo emoji repeated faintly behind a quote (reference: reply background emoji). */
@Composable
fun QuotePattern(emoji: String?, modifier: Modifier) {
    emoji ?: return
    Row(modifier.alpha(0.22f), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(4) { i -> Text(emoji, fontSize = if (i % 2 == 0) 13.sp else 10.sp) }
    }
}

/** 설정 → Secretgram 프리미엄: what it gives, the subscription, and the look (colour, reply emoji, status). */
@Composable
internal fun PremiumPage(model: AppModel, state: UiState) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { model.refreshPremium() }
    val st = state.premium
    val active = st?.active == true
    var look by remember(state.myLook) { mutableStateOf(state.myLook ?: PremiumLook(null, null, null, null)) }
    var picking by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(84.dp).clip(CircleShape).background(Brush.linearGradient(StarGradient)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Star, null, tint = Color.White, modifier = Modifier.size(52.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text("Secretgram Premium", style = MaterialTheme.typography.titleLarge)
        Text(
            if (active) t("${Format.day(st!!.until)}까지 이용 중", "Active until ${Format.day(st!!.until)}") else t("이름 색, 답장 꾸미기, 이모지 상태와 더 많은 기능", "Name colour, reply style, emoji status and more"),
            style = MaterialTheme.typography.bodyMedium, color = extra.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp),
        )
    }
    if (!active) {
        Box(Modifier.padding(horizontal = 16.dp)) {
            PillButton(t("구독하기", "Subscribe"), { model.notice(t("결제는 아직 준비 중이에요", "Payments are not available yet")) })
        }
    }
    if (active) {
        CardGroup(title = t("이름과 답장 색", "Name and reply colour")) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                extra.names.forEachIndexed { i, c ->
                    val on = look.color?.toInt() == i
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(c)
                            .border(if (on) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = if (on) 0.9f else 0f), CircleShape)
                            .clickable { look = look.copy(color = i.toUByte()) },
                        contentAlignment = Alignment.Center,
                    ) { if (on) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
                }
            }
            // How a reply to me looks to others.
            val c = look.color?.let { extra.names[it.toInt()] } ?: MaterialTheme.colorScheme.primary
            Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp).clip(RoundedCornerShape(8.dp)).background(c.copy(alpha = 0.14f))) {
                QuotePattern(look.replyEmoji, Modifier.align(Alignment.CenterEnd).padding(end = 10.dp))
                Row {
                    Box(Modifier.width(3.dp).height(44.dp).background(c))
                    Column(Modifier.padding(horizontal = 10.dp, vertical = 5.dp)) {
                        Text(state.name, color = c, style = TgText.messageSmall)
                        Text(t("내 메시지에 단 답장은 이렇게 보여요", "Replies to you look like this"), style = TgText.messageSmall.copy(fontWeight = FontWeight.Normal))
                    }
                }
            }
            SettingsRow(t("답장 배경 이모지", "Reply background emoji"), look.replyEmoji ?: t("없음", "None"), onClick = { picking = "reply" })
            RowDivider(18.dp)
            SettingsRow(t("이모지 상태", "Emoji status"), look.statusEmoji ?: t("없음", "None"), onClick = { picking = "status" })
        }
        Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            PillButton(t("저장", "Save"), { scope.launch { if (model.setPremiumLook(look)) model.notice(t("저장했어요. 대화 상대에게 보내요.", "Saved; sent to your chats.")) } })
        }
    }
    CardGroup(title = t("프리미엄에서 쓸 수 있어요", "Included")) {
        listOf(
            t("이름과 답장 색", "Name and reply colour") to t("이름 색과 답장 배경 이모지를 골라요", "Pick your name colour and reply emoji"),
            t("이모지 상태", "Emoji status") to t("이름 옆에 이모지를 달아요", "An emoji next to your name"),
            t("프리미엄 배지", "Premium badge") to t("이름 옆 별 표시", "A star next to your name"),
            t("움직이는 이모지", "Animated emoji") to t("메시지에 움직이는 이모지를 넣어요", "Animated emoji in messages"),
            t("더 큰 파일", "Bigger uploads") to t("파일 한 개 4GB까지", "Files up to 4 GB"),
            t("한도 2배", "Doubled limits") to t("폴더·고정·공개 링크를 더 많이", "More folders, pins and links"),
        ).forEach { (a, b) -> SettingsRow(a, b, Icons.Rounded.Star, TreeColors.TilePink) }
    }
    Caption(t("결제와 환불은 준비 중이에요. 꾸미기는 대화 안에서만 끝단 암호화돼 전해지고, 서버는 누가 언제까지 이용하는지만 알아요.", "Payments are coming. Your look travels end-to-end encrypted inside chats; the server knows only who subscribes until when."))

    picking?.let { which ->
        AlertDialog(
            onDismissRequest = { picking = null },
            title = { Text(if (which == "reply") t("답장 배경 이모지", "Reply emoji") else t("이모지 상태", "Emoji status")) },
            text = { EmojiGrid(Modifier.fillMaxWidth().height(320.dp)) { e -> look = if (which == "reply") look.copy(replyEmoji = e) else look.copy(statusEmoji = e); picking = null } },
            confirmButton = {
                TextButton(onClick = { look = if (which == "reply") look.copy(replyEmoji = null) else look.copy(statusEmoji = null); picking = null }) { Text(t("없애기", "Remove")) }
            },
            dismissButton = { TextButton(onClick = { picking = null }) { Text(t("닫기", "Close")) } },
        )
    }
}
