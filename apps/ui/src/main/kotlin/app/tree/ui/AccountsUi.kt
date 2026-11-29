package app.tree.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tree.shared.AccountHints
import app.tree.shared.Accounts
import kotlinx.coroutines.launch

/** The device's accounts (Accounts.kt); null where the app runs one model only (tests of other screens). */
val LocalAccounts = staticCompositionLocalOf<Accounts?> { null }

/** "Add Account": a new slot, or the limit sheet (UserInfoActivity.java:472-490, LimitReachedBottomSheet TYPE_ACCOUNTS). */
@Composable
internal fun rememberAddAccount(nav: TreeNav): () -> Unit {
    val accounts = LocalAccounts.current
    var limit by remember { mutableStateOf(false) }
    if (limit) AlertDialog(
        onDismissRequest = { limit = false },
        icon = { Icon(Icons.Rounded.PersonAdd, null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text(t("한도에 도달했어요", "Limit Reached")) },
        // LimitReachedAccounts (strings.xml:5782), limits 3 / 4 (LimitReachedBottomSheet.java:2475-2481).
        text = { Text(t("계정은 ${Accounts.MAX_DEFAULT}개보다 많이 추가할 수 없어요. **Secretgram Premium**으로 업그레이드하면 ${Accounts.MAX}개까지 늘릴 수 있어요.", "Sorry, you can't add more than ${Accounts.MAX_DEFAULT} accounts. You can increase this limit to ${Accounts.MAX} by upgrading to Secretgram Premium.").replace("**", "")) },
        confirmButton = { TextButton(onClick = { limit = false; nav.push(Route.Settings("premium:double_limits")) }) { Text(t("한도 늘리기", "Increase Limit"), fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = { limit = false }) { Text(t("취소", "Cancel")) } },
    )
    return { if (accounts != null && accounts.startAdding() == null) limit = true }
}

/**
 * The profile tab's long-press menu (MainTabsActivity.openAccountSelector 622-696):
 * "Add Account" while fewer than 4 accounts, a gap, then every account by login
 * time, each 230 × 48 (accountView 698-750: avatar 32 in a 34 box 12 in, a 1.33
 * ring in featuredStickers_addButton around the selected one with the photo at
 * 0.833, the name 16 sp, 13 / 14 margins, two lines at most). Popup radius 28.
 */
@Composable
internal fun AccountSelector(open: Boolean, nav: TreeNav, onDismiss: () -> Unit) {
    val accounts = LocalAccounts.current ?: return
    val st by accounts.state.collectAsState()
    val add = rememberAddAccount(nav)
    var unlocking by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(open) { if (open) AccountHints.doNotShowAgain(accounts.dir) }
    DropdownMenu(open, onDismiss, shape = RoundedCornerShape(28.dp), containerColor = extra.card) {
        SelectorItems(accounts, st, nav, onDismiss, add) { unlocking = it }
    }
    unlocking?.let { slot -> UnlockAccountDialog(accounts, slot, nav) { unlocking = null } }
}

/** The selector's rows (also drawn without the popup for screenshots). */
@Composable
private fun SelectorItems(accounts: Accounts, st: Accounts.Ui, nav: TreeNav, onDismiss: () -> Unit, add: () -> Unit, onLocked: (Int) -> Unit) {
        if (accounts.canShowAdd) {
            Row(Modifier.width(230.dp).height(48.dp).clickable { onDismiss(); add() }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.PersonAdd, null, tint = extra.muted, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(20.dp))
                Text(t("계정 추가", "Add Account"), fontSize = 16.sp)
            }
        }
        if (st.rows.isNotEmpty()) {
            if (accounts.canShowAdd) Box(Modifier.width(230.dp).height(8.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)))
            st.rows.forEach { r ->
                Row(
                    Modifier.width(230.dp).height(48.dp).clickable {
                        if (r.active) return@clickable
                        onDismiss()
                        if (r.unlocked) { accounts.switchTo(r.slot); nav.home() } else onLocked(r.slot)
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Spacer(Modifier.width(12.dp))
                    Box(Modifier.size(34.dp).let { if (r.active) it.border(1.33.dp, MaterialTheme.colorScheme.primary, CircleShape) else it }, contentAlignment = Alignment.Center) {
                        Box(Modifier.size(32.dp).scale(if (r.active) 0.833f else 1f)) { AccountAvatar(r, 32) }
                    }
                    Text(
                        r.name ?: lockedName(r.slot), fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(start = 13.dp, end = 14.dp),
                    )
                }
            }
        }
}

/** A locked account's line: its profile is encrypted, so not even its name is known until it opens. */
internal fun lockedName(slot: Int) = t("잠긴 계정 ${slot + 1}", "Locked account ${slot + 1}")

@Composable
private fun AccountAvatar(r: Accounts.Row, size: Int) {
    if (r.unlocked) Avatar(r.name ?: "", r.account ?: r.path, size.dp)
    else Box(Modifier.size(size.dp).clip(CircleShape).background(extra.muted.copy(alpha = 0.25f)), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Lock, null, tint = extra.muted, modifier = Modifier.size((size * 0.55f).dp))
    }
}

/**
 * The other accounts as settings rows (SettingsActivity.AccountCell 1095-1265): 48 dp,
 * avatar 28 dp 18 in, name 15 sp bold, unread counter 11 sp bold on a 20 dp pill
 * (radius 10, featuredStickers_addButton), arrow 24 dp 12 from the end.
 */
@Composable
internal fun AccountCells(nav: TreeNav) {
    val accounts = LocalAccounts.current ?: return
    val st by accounts.state.collectAsState()
    var unlocking by remember { mutableStateOf<Int?>(null) }
    st.rows.filter { !it.active }.forEach { r ->
        Row(
            Modifier.fillMaxWidth().height(48.dp).clickable { if (r.unlocked) { accounts.switchTo(r.slot); nav.home() } else unlocking = r.slot },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(18.dp))
            AccountAvatar(r, 28)
            Spacer(Modifier.width(18.dp))
            Text(r.name ?: lockedName(r.slot), fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (r.unread > 0) {
                Box(Modifier.height(20.dp).widthIn(min = 20.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.primary).padding(horizontal = 6.66.dp), contentAlignment = Alignment.Center) {
                    Text("%,d".format(r.unread), color = androidx.compose.ui.graphics.Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium, lineHeight = 13.sp)
                }
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = extra.muted, modifier = Modifier.padding(end = 12.dp).size(24.dp))
        }
    }
    unlocking?.let { slot -> UnlockAccountDialog(accounts, slot, nav) { unlocking = null } }
}

/** Settings: "Accounts" header with the other accounts (SettingsActivity.fillItems 783-789), only when there are some. */
@Composable
internal fun SettingsAccountsGroup(nav: TreeNav) {
    val accounts = LocalAccounts.current ?: return
    val st by accounts.state.collectAsState()
    if (st.rows.none { !it.active }) return
    CardGroup(title = t("계정", "Accounts")) { AccountCells(nav) }
}

/**
 * The Account screen's end (UserInfoActivity.fillItems 422-447): "Add Account"
 * (accent) while fewer than 4, the other accounts ("Accounts" header only when
 * Add Account is gone), "You can add N additional accounts. Subscribe to
 * Premium to use up to 4 accounts." without Premium, then Log Out (red).
 */
@Composable
internal fun AccountListAndLogout(model: app.tree.shared.AppModel, nav: TreeNav) {
    val accounts = LocalAccounts.current
    val st = accounts?.state?.collectAsState()?.value
    val add = rememberAddAccount(nav)
    val others = st?.rows?.filter { !it.active }.orEmpty()
    CardGroup(title = if (accounts != null && !accounts.canShowAdd && others.isNotEmpty()) t("계정", "Accounts") else null) {
        if (accounts == null || accounts.canShowAdd) {
            Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable { if (accounts != null) add() }.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.PersonAdd, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(20.dp))
                Text(t("계정 추가", "Add Account"), style = TgText.settingsTitle, color = MaterialTheme.colorScheme.primary)
            }
        }
        if (others.isNotEmpty()) AccountCells(nav)
    }
    if (st != null && others.isNotEmpty() && st.rows.none { it.premium }) {
        val more = (Accounts.MAX_DEFAULT - st.count).coerceAtLeast(0)
        // AddAccountInfo1 / AddAccountInfo2 (strings.xml:10650-10653), the link opens Premium.
        val first = if (more > 0) t("계정을 ${more}개 더 추가할 수 있어요. ", if (more == 1) "You can add $more additional account. " else "You can add $more additional accounts. ") else ""
        LinkCaption(first + t("**Secretgram Premium**을 구독하면 계정을 ${Accounts.MAX}개까지 쓸 수 있어요.", "Subscribe to **Secretgram Premium** to use up to ${Accounts.MAX} accounts.")) { nav.push(Route.Settings("premium:double_limits")) }
    }
    CardGroup {
        Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable { nav.push(Route.Settings("logout")) }.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Rounded.Logout, null, tint = extra.danger, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(20.dp))
            Text(t("로그아웃", "Log Out"), style = TgText.settingsTitle, color = extra.danger)
        }
    }
}

/** Opens a locked account with its own passphrase, then switches to it. */
@Composable
private fun UnlockAccountDialog(accounts: Accounts, slot: Int, nav: TreeNav, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var pass by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(lockedName(slot)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(t("이 계정은 다른 기기 잠금 문장으로 잠겨 있어요.", "This account is locked with another device passphrase."), color = extra.muted)
                OutlinedTextField(
                    pass, { pass = it; wrong = false }, placeholder = { Text(t("기기 잠금 문장", "Device passphrase")) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    isError = wrong, shape = RoundedCornerShape(14.dp),
                )
                if (wrong) Text(t("잠금 문장이 맞지 않아요", "Wrong passphrase"), color = extra.danger, fontSize = 13.sp)
            }
        },
        confirmButton = {
            TextButton(enabled = pass.isNotEmpty(), onClick = {
                scope.launch {
                    if (accounts.unlock(slot, pass)) { onDismiss(); accounts.switchTo(slot); nav.home() } else wrong = true
                }
            }) { Text(t("열기", "Open"), fontWeight = FontWeight.Medium) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("취소", "Cancel")) } },
    )
}

/** Notifications and Sounds, first block with two or more accounts (NotificationsSettingsActivity.java:170-178, 1010, 1046, 1200). */
@Composable
internal fun AllAccountsBlock() {
    val accounts = LocalAccounts.current ?: return
    val st by accounts.state.collectAsState()
    if (st.count < 2) return
    CardGroup(title = t("알림 받을 계정", "Show notifications for")) {
        Row(Modifier.fillMaxWidth().height(50.dp).clickable { accounts.setAllAccounts(!st.allAccounts) }.padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(t("모든 계정", "All Accounts"), style = TgText.settingsTitle, modifier = Modifier.weight(1f))
            Checkbox(st.allAccounts, { accounts.setAllAccounts(it) })
        }
    }
    Caption(t("지금 쓰는 계정의 알림만 받으려면 꺼 두세요.", "Turn this off if you want to receive notifications only from your active account."))
}

/**
 * "Long tap to switch accounts" above the profile tab (MainTabsActivity.showAccountChangeHint
 * 1180-1207): 1.5 s after the tabs show, 8 s, with a close button, at most 3 times
 * (HintsController AccountSwitchHint "accountswitchhint", 3); never again once the selector opened.
 */
@Composable
internal fun AccountSwitchHint(modifier: Modifier) {
    val accounts = LocalAccounts.current ?: return
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!AccountHints.shouldShow(accounts.dir)) return@LaunchedEffect
        kotlinx.coroutines.delay(1500)
        AccountHints.increment(accounts.dir)
        show = true
        kotlinx.coroutines.delay(8000)
        show = false
    }
    if (!show) return
    Row(
        modifier.padding(horizontal = 7.33.dp).clip(RoundedCornerShape(8.dp)).background(androidx.compose.ui.graphics.Color(0xE6000000).copy(alpha = 0.75f)).padding(start = 11.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(t("길게 누르면 계정을 바꿔요", "Long tap to switch accounts"), color = androidx.compose.ui.graphics.Color.White, fontSize = 14.sp)
        Icon(Icons.Rounded.Close, t("닫기", "Close"), tint = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(start = 6.dp).size(20.dp).clickable { show = false })
    }
}

/** Back from the add-account screens (LoginActivity's back arrow while another account exists). */
@Composable
internal fun AddingBar(accounts: Accounts) {
    Row(Modifier.statusBarsPadding().padding(start = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.IconButton(onClick = { accounts.cancelAdding() }) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, t("뒤로", "Back"))
        }
    }
}

/** The selector opened over an empty screen (screenshots: popups are not drawn there). */
@Composable
internal fun AccountSelectorPreview(nav: TreeNav) {
    val accounts = LocalAccounts.current ?: return
    val st by accounts.state.collectAsState()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 90.dp).clip(RoundedCornerShape(28.dp)).background(extra.card).padding(vertical = 8.dp)) {
            SelectorItems(accounts, st, nav, {}, {}) {}
        }
    }
}
