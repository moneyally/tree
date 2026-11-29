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
    // The small premium star tinted chats_verifiedBackground (PremiumGradient.java:90-94; TC:261, night.attheme:341).
    else Icon(Icons.Rounded.Star, t("프리미엄", "Premium"), tint = if (isDarkTheme) Color(0xFF46AAF7) else Color(0xFF33A8E6), modifier = Modifier.size(size))
}

/** The reply logo emoji repeated faintly behind a quote (reference: reply background emoji). */
@Composable
fun QuotePattern(emoji: String?, modifier: Modifier) {
    emoji ?: return
    Row(modifier.alpha(0.22f), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(4) { i -> Text(emoji, fontSize = if (i % 2 == 0) 13.sp else 10.sp) }
    }
}

// 설정 → Secretgram Premium is PremiumScreen.kt (PremiumPreviewFragment); name colour and reply
// emoji moved to PeerColor.kt (PeerColorActivity), the emoji status to the profile (People.kt).
