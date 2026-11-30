package app.tree.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tree.shared.AppModel
import app.tree.shared.NoPasskeyApp
import kotlinx.coroutines.launch
import uniffi.tree_ffi.PasskeyRow

/**
 * Passkeys (PasskeysActivity.fillItems 100-114): top view with PasskeyTopInfo, one row per
 * passkey (name, "Created %s" / "Last used %s", ⋮ → Delete with PasskeyDeleteTitle/Text),
 * "Add Passkey" (accent) while under the limit, then PasskeyInfo. Without a provider:
 * "No Passkey App" (PasskeyNoOptionsTitle/Text, 168-169). Added: "Passkey Added!".
 */
@Composable
internal fun PasskeysScreen(model: AppModel, platform: TreePlatform, nav: TreeNav, rows: List<PasskeyRow>? = null) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf(rows) }
    var noApp by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<PasskeyRow?>(null) }
    LaunchedEffect(Unit) { if (rows == null) list = model.passkeys.list() }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        BackHeader(t("패스키", "Passkeys"), { nav.pop() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Column(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(90.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Key, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
                }
                Spacer(Modifier.height(14.dp))
                Text(t("원하는 클라우드 서비스에 안전하게 저장된 패스키를 관리하세요.", "Manage your passkey, stored safely in the cloud service you choose."),
                    fontSize = 14.sp, color = extra.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 40.dp))
            }
            CardGroup {
                list.orEmpty().forEach { p ->
                    var menu by remember { mutableStateOf(false) }
                    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(start = 18.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconTile(Icons.Rounded.Key, TreeColors.TileBlue)
                        Spacer(Modifier.width(18.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.name.ifBlank { t("패스키", "Passkey") }, style = TgText.settingsTitle)
                            Text(p.lastUsed?.let { t("마지막 사용 ${Format.stamp(it)}", "Last used ${Format.stamp(it)}") } ?: t("만든 날 ${Format.stamp(p.created)}", "Created ${Format.stamp(p.created)}"), style = TgText.settingsValue, color = extra.muted)
                        }
                        Box {
                            androidx.compose.material3.IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, null, tint = extra.muted) }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem({ Text(t("삭제", "Delete"), color = extra.danger) }, leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = extra.danger) }, onClick = { menu = false; deleting = p })
                            }
                        }
                    }
                }
                if (list.orEmpty().size < 10) Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable {
                    val provider = platform.passkeyProvider
                    if (provider == null) { noApp = true; return@clickable }
                    scope.launch {
                        try {
                            if (model.passkeys.add(provider)) { list = model.passkeys.list(); model.notice(t("패스키를 추가했어요!", "Passkey Added!")) }
                        } catch (_: NoPasskeyApp) { noApp = true }
                    }
                }.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.width(18.dp))
                    Text(t("패스키 추가", "Add Passkey"), style = TgText.settingsTitle, color = MaterialTheme.colorScheme.primary)
                }
            }
            Caption(t("패스키는 비밀번호 관리자에 안전하게 저장돼요. 서버는 공개 키만 가지고 있어서, 새 기기에서 계정에 들어갈 때 패스키로 확인해요.",
                "Your passkey is stored securely in your password manager. The server keeps only its public key and checks it when a new device logs in to your account."))
        }
    }
    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(t("패스키 삭제", "Delete Passkey")) },
            text = { Text(t("삭제하면 이 패스키로 로그인할 수 없어요.\n\n비밀번호 관리자에서도 지우는 걸 잊지 마세요.", "Once deleted, this passkey can't be used to log in.\n\nDon't forget to remove it from your password manager too.")) },
            confirmButton = { TextButton(onClick = { deleting = null; scope.launch { if (model.passkeys.delete(p.id)) list = model.passkeys.list() } }) { Text(t("삭제", "Delete"), color = extra.danger, fontWeight = FontWeight.Medium) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(t("취소", "Cancel")) } },
        )
    }
    if (noApp) AlertDialog(
        onDismissRequest = { noApp = false },
        title = { Text(t("패스키 앱 없음", "No Passkey App")) },
        text = { Text(t("휴대폰이나 실물 보안 키에 패스키를 저장할 수 있는 앱을 설치하세요.", "Install app that supports saving passkeys on your phone or physical ledgers.")) },
        confirmButton = { TextButton(onClick = { noApp = false }) { Text("OK") } },
    )
}
