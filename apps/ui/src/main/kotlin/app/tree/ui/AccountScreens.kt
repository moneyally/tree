package app.tree.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.tree.shared.AccountPrivacy
import app.tree.shared.AppModel
import app.tree.shared.Lang
import app.tree.shared.Strings
import app.tree.shared.UiState
import kotlinx.coroutines.launch
import uniffi.tree_ffi.BirthdayDate
import uniffi.tree_ffi.PrivacyRuleInfo

/*
 * Wave B4 screens (reference: UserInfoActivity, ChangeUsernameActivity,
 * AlertsCreator.createBirthdayPickerDialog, PrivacySettingsActivity,
 * PrivacyControlActivity, PrivacyUsersActivity, AutoDeleteMessagesActivity,
 * AutoDeletePopupWrapper). Strings are the reference's English
 * (res/values/strings.xml, line in each comment); Korean is ours.
 */

/** Screens reached through [Route.Account]. */
@Composable
fun AccountScreen(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, page: String) {
    LaunchedEffect(page) { model.account.load(); model.loadContacts(); model.loadFeatures() }
    when {
        page.startsWith("rule:") -> PrivacyControlScreen(model, nav, state, page.removePrefix("rule:"))
        page == "blocked" -> BlockedUsersScreen(model, nav, state)
        page == "autodelete" -> AutoDeleteScreen(model, nav)
        page.startsWith("ttlchats:") -> TtlChatsScreen(model, nav, state, page.removePrefix("ttlchats:").toLongOrNull() ?: 0L)
        page == "username" -> UsernameScreen(model, nav, state)
    }
}

// --- shared pieces ---

/** A caption whose `**bold**` part is the link (reference replaceSingleTag + replaceArrows). */
@Composable
internal fun LinkCaption(text: String, onClick: (() -> Unit)?) {
    val parts = text.split("**")
    val s = buildAnnotatedString {
        parts.forEachIndexed { i, p ->
            if (i % 2 == 1) withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)) { append(p) } else append(p)
        }
    }
    // TextInfoPrivacyCell: 14 sp grey, 21 dp in, 10 dp over, 17 dp under (PARITY_SCREENS 0).
    Text(s, style = MaterialTheme.typography.bodySmall.copy(fontSize = 14.sp, lineHeight = 19.sp), color = extra.muted,
        modifier = Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(start = 30.dp, end = 30.dp, top = 4.dp, bottom = 8.dp))
}

/** A row with a value on the right in the accent colour (TextSettingsCell / TextCell value). */
@Composable
internal fun ValueRow(title: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, tile: androidx.compose.ui.graphics.Color = TreeColors.TileGrey, enabled: Boolean = true, onClick: () -> Unit) {
    SettingsRow(title, null, icon, tile, titleColor = if (enabled) MaterialTheme.colorScheme.onSurface else extra.muted, onClick = if (enabled) onClick else null, trailing = {
        Text(value, style = TgText.settingsTitle, color = if (enabled) MaterialTheme.colorScheme.primary else extra.muted, maxLines = 1)
    })
}

/** RadioColorCell: a radio, the text, 50 dp. */
@Composable
internal fun RadioRow(text: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).heightIn(min = Dims.settingsRow).padding(start = 8.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick, enabled = enabled, colors = RadioButtonDefaults.colors(selectedColor = MaterialTheme.colorScheme.primary))
        Spacer(Modifier.width(6.dp))
        Text(text, style = TgText.settingsTitle, color = if (enabled) MaterialTheme.colorScheme.onSurface else extra.muted)
    }
}

/** EditTextCell: borderless, hint inside, 16 sp; an optional limit shows what is left (setShowLimitWhenEmpty). */
@Composable
private fun EditCell(value: String, onChange: (String) -> Unit, hint: String, limit: Int? = null, single: Boolean = true, start: androidx.compose.ui.unit.Dp = 20.dp) {
    Row(Modifier.fillMaxWidth().heightIn(min = Dims.settingsRow).padding(start = start, end = 20.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(hint, style = TgText.settingsTitle, color = extra.muted)
            BasicTextField(
                value, { v -> onChange(if (limit != null) v.take(limit) else v.take(64)) }, singleLine = single,
                textStyle = TgText.settingsTitle.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), modifier = Modifier.fillMaxWidth(),
            )
        }
        if (limit != null) {
            Spacer(Modifier.width(10.dp))
            Text("${limit - value.length}", style = TgText.settingsValue, color = extra.muted)
        }
    }
}

private fun ko() = Strings.lang == Lang.KO

/** The audience words (LastSeenEverybody/Contacts/Nobody, strings.xml:3655-3658). */
private fun audienceName(a: String) = when (a) {
    "everybody" -> t("모든 사람", "Everybody")
    "contacts" -> t("내 연락처", "My Contacts")
    else -> t("아무도", "Nobody")
}

/** Users_one / Users_other (4791-4792), or EmpryUsersPlaceholder "Add Users" (3698). */
private fun usersValue(n: Int) = if (n == 0) t("사람 추가", "Add Users") else if (ko()) "${n}명" else if (n == 1) "1 user" else "$n users"

/** Screen title of a rule (PrivacyControlActivity.java:542-566). */
internal fun ruleTitle(kind: String) = when (kind) {
    "last_seen" -> t("마지막 접속 및 온라인", "Last Seen & Online")
    "photo" -> t("프로필 사진", "Profile Photo")
    "forwards" -> t("전달된 메시지", "Forwarded Messages")
    "messages" -> t("메시지", "Messages")
    "birthday" -> t("생일", "Date of Birth")
    "bio" -> t("소개", "Bio")
    "invites" -> t("초대", "Invites")
    "calls" -> t("통화", "Calls") // Calls
    "p2p" -> t("통화 시 P2P", "Peer-to-Peer in Calls") // PrivacyP2P (title, PrivacyControlActivity.java:552)
    else -> kind
}

// --- Edit profile (UserInfoActivity) ---

/**
 * The account screen (UserInfoActivity.fillItems, 341-451; title
 * `EditAccountInfo2` "Account", Save button 276): your name, bio, your
 * info (username, birthday). Secretgram's own account rows ([ours]: recovery,
 * account id, delete) follow below. Leaving with changes saves them, as the
 * reference does (onFragmentDestroy → processDone(false), 107-109).
 */
@Composable
fun EditAccountScreen(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, ours: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { model.account.load() }
    val acc by model.account.state.collectAsState()
    val p = acc.profile
    val username by produceState<String?>(null, state.usernameLink) { value = runCatching { model.session?.username() }.getOrNull() }
    var first by remember(p) { mutableStateOf(p?.first ?: state.name) }
    var last by remember(p) { mutableStateOf(p?.last ?: "") }
    var bio by remember(p) { mutableStateOf(p?.bio ?: "") }
    var bday by remember(p) { mutableStateOf(p?.birthday) }
    var picking by remember { mutableStateOf(false) }
    val changed = p != null && (first != p.first || last != p.last || bio != p.bio || bday != p.birthday)
    fun save(then: () -> Unit) {
        if (first.isBlank()) { model.notice(t("이름을 입력해 주세요", "Enter your first name")); return }
        scope.launch { if (model.account.saveProfile(first, last, bio, bday)) then() }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        BackHeader(t("계정", "Account"), { if (changed && first.isNotBlank()) save { nav.pop() } else nav.pop() }) {
            TextButton(onClick = { save {} }, enabled = changed) { Text(t("저장", "Save"), fontWeight = FontWeight.Medium) }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
            // EditProfileName "Your name" (8120), EditProfileFirstName / LastName (8121-8122).
            CardGroup(title = t("내 이름", "Your name")) {
                EditCell(first, { first = it }, t("이름", "First name"))
                RowDivider(20.dp)
                EditCell(last, { last = it }, t("성", "Last name"))
            }
            Spacer(Modifier.height(6.dp))
            // Bio (EditProfileBioHint2 8131), limit 70 / 140 (MessagesController 1664-1665).
            CardGroup { EditCell(bio, { bio = it.replace("\n", " ") }, t("소개", "Bio"), limit = (p?.bioLimit ?: 70u).toInt()) }
            LinkCaption(bioInfo(bio, acc.rules["bio"])) { nav.push(Route.Account("rule:bio")) }
            // EditAccountInfoHeader "Your Info" (8115): username (ORANGE), birthday (BLUE).
            CardGroup(title = t("내 정보", "Your Info")) {
                if (username != null) SettingsRow("@$username", t("아이디", "Username"), Icons.Rounded.AlternateEmail, TreeColors.TileAmber, onClick = { nav.push(Route.Account("username")) })
                else SettingsRow(t("아이디 추가", "Add Username"), null, Icons.Rounded.AlternateEmail, TreeColors.TileAmber, onClick = { nav.push(Route.Account("username")) })
                if (bday != null) SettingsRow(AccountPrivacy.birthdayLabel(bday), t("생일", "Birthday"), Icons.Rounded.Cake, TreeColors.TileBlue, onClick = { picking = true })
                else SettingsRow(t("생일 추가", "Add Birthday"), null, Icons.Rounded.Cake, TreeColors.TileBlue, onClick = { picking = true })
            }
            LinkCaption(birthdayInfo(acc.rules["birthday"])) { nav.push(Route.Account("rule:birthday")) }
            // Add Account, the other accounts, Log Out (UserInfoActivity.fillItems 422-447), AccountsUi.kt.
            AccountListAndLogout(model, nav)
            ours()
        }
    }
    if (picking) BirthdayPicker(bday, acc.rules["birthday"], onPrivacy = { picking = false; nav.push(Route.Account("rule:birthday")) }, onDismiss = { picking = false }) { bday = it; picking = false }
}

/** UserInfoActivity.updateBioInfo (116-210): EditProfileBioInfo2 / ...Everyone / ...Contacts / ...Nobody (8132-8138). */
private fun bioInfo(bio: String, r: PrivacyRuleInfo?): String {
    if (bio.isEmpty() || r == null) return t("나를 소개하는 몇 마디.", "A few words about you.")
    val plus = r.always.size
    val minus = r.never.size
    return when (r.audience) {
        "everybody" -> if (minus == 0) t("모든 사람이 내 소개를 볼 수 있어요. **바꾸기 >**", "Everyone can see your bio. **Change >**")
            else t("모든 사람(${minus}명 빼고)이 내 소개를 볼 수 있어요. **바꾸기 >**", "Everyone (except $minus) can see your bio. **Change >**")
        "contacts" -> if (minus == 0 && plus == 0) t("내 연락처만 내 소개를 볼 수 있어요. **바꾸기 >**", "Your contacts can see your bio. **Change >**")
            else { val ex = listOfNotNull(plus.takeIf { it > 0 }?.let { "+$it" }, minus.takeIf { it > 0 }?.let { "-$it" }).joinToString(", ")
                t("내 연락처($ex)가 내 소개를 볼 수 있어요. **바꾸기 >**", "Your contacts ($ex) can see your bio. **Change >**") }
        else -> if (plus == 0) t("아무도 내 소개를 볼 수 없어요. **바꾸기 >**", "Nobody can see your bio. **Change >**")
            else t("아무도(${plus}명 빼고) 내 소개를 볼 수 없어요. **바꾸기 >**", "Nobody (except $plus) can see your bio. **Change >**")
    }
}

/** UserInfoActivity 373-393: EditProfileBirthdayInfoContacts (8144) while the rule is My Contacts, else EditProfileBirthdayInfo (8145). */
private fun birthdayInfo(r: PrivacyRuleInfo?): String =
    if (r == null || r.audience == "contacts") t("내 연락처만 내 생일을 볼 수 있어요. **바꾸기 >**", "Only your contacts can see your birthday. **Change >**")
    else t("내 생일을 볼 수 있는 사람은 **설정**에서 고를 수 있어요.", "Choose who can see your birthday in **Settings.**")

/**
 * The birthday picker (AlertsCreator.createBirthdayPickerDialog, 5003-5280):
 * title `EditProfileBirthdayTitle` 20 sp, day / month / year wheels
 * (0.25 / 0.5 / 0.25 of the width, 5 rows of 54 dp), the year from 149
 * years ago to now plus "—" (no year), the privacy line 13 sp, a 48 dp
 * Save button (radius 24) and Remove when one is set.
 */
@Composable
internal fun BirthdayPicker(current: BirthdayDate?, rule: PrivacyRuleInfo?, onPrivacy: () -> Unit, onDismiss: () -> Unit, onSave: (BirthdayDate?) -> Unit) {
    val now = java.time.LocalDate.now()
    var day by remember { mutableStateOf(current?.day?.toInt() ?: now.dayOfMonth) }
    var month by remember { mutableStateOf(current?.month?.toInt() ?: now.monthValue) }
    var year by remember { mutableStateOf(current?.year?.toInt()) }
    val maxMonth = if (year == now.year) now.monthValue else 12
    if (month > maxMonth) month = maxMonth
    val maxDay = if (year == now.year && month == now.monthValue) now.dayOfMonth else AccountPrivacy.daysIn(month, year)
    if (day > maxDay) day = maxDay
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.clip(RoundedCornerShape(16.dp)).background(extra.card).padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(t("생일", "Date of Birth"), fontSize = 20.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp).fillMaxWidth())
            Row(Modifier.fillMaxWidth().height(270.dp).padding(horizontal = 8.dp)) {
                Wheel((1..maxDay).toList(), day, Modifier.weight(0.25f), { "%02d".format(it) }) { day = it }
                Wheel((1..maxMonth).toList(), month, Modifier.weight(0.5f), { AccountPrivacy.monthName(it) }) { month = it }
                // -1 = "—": no year (setFormatter, 5173).
                Wheel(((now.year - 149)..now.year).toList() + (-1), year ?: -1, Modifier.weight(0.25f), { if (it == -1) "—" else "$it" }) { year = it.takeIf { y -> y > 0 } }
            }
            LinkCaption(birthdayInfo(rule), onPrivacy)
            androidx.compose.material3.Button(
                onClick = { onSave(BirthdayDate(day.toUByte(), month.toUByte(), year?.toUShort())) },
                shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(48.dp),
            ) { Text(t("저장", "Save"), fontSize = 14.sp, fontWeight = FontWeight.Medium) }
            if (current != null) TextButton(onClick = { onSave(null) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(48.dp)) {
                Text(t("지우기", "Remove"), fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/** A number picker column: tap a value; the chosen one is in the accent colour. */
@Composable
private fun Wheel(values: List<Int>, selected: Int, modifier: Modifier, label: (Int) -> String, onPick: (Int) -> Unit) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (values.indexOf(selected) - 2).coerceAtLeast(0))
    LazyColumn(modifier.fillMaxSize(), state = list) {
        itemsIndexed(values) { _, v ->
            val on = v == selected
            Box(Modifier.fillMaxWidth().height(54.dp).clickable { onPick(v) }, contentAlignment = Alignment.Center) {
                Text(label(v), fontSize = if (on) 20.sp else 18.sp, fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
                    color = if (on) MaterialTheme.colorScheme.primary else extra.muted, maxLines = 1)
            }
        }
    }
}

/** ChangeUsernameActivity basics: SetUsernameHeader (5930), the field, UsernameHelp (2081, our wording), UsernameHelpLink. */
@Composable
private fun UsernameScreen(model: AppModel, nav: TreeNav, state: UiState) {
    val scope = rememberCoroutineScope()
    val current by produceState<String?>(null, state.usernameLink) { value = runCatching { model.session?.username() }.getOrNull() }
    var v by remember(current) { mutableStateOf(current ?: "") }
    val err = usernameError(v)
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        BackHeader(t("아이디", "Username"), { nav.pop() }) {
            TextButton(onClick = { scope.launch { model.setUsername(v.trim().removePrefix("@"))?.let { model.loadUsernameLink(); nav.pop() } } }, enabled = v.isNotBlank() && v != current && err == null) {
                Text(t("완료", "Done"), fontWeight = FontWeight.Medium)
            }
        }
        CardGroup(title = t("아이디 정하기", "Set username")) {
            Row(Modifier.padding(start = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("@", style = TgText.settingsTitle, color = extra.muted)
                Box(Modifier.weight(1f)) { EditCell(v, { v = it.removePrefix("@").take(32) }, t("아이디", "Username"), start = 2.dp) }
            }
        }
        if (v.isNotEmpty() && err != null) Text(err, color = extra.danger, style = MaterialTheme.typography.bodySmall.copy(fontSize = 14.sp), modifier = Modifier.padding(horizontal = 30.dp, vertical = 4.dp))
        LinkCaption(t(
            "Secretgram에서 아이디를 정할 수 있어요. 정하면 다른 사람이 이 아이디로 나를 찾아 대화할 수 있어요.\n\n**a–z**, **0–9**, 밑줄(_)을 쓸 수 있고 **5**자 이상이어야 해요. 아이디는 서버에 해시로만 저장돼요.",
            "You can choose a username on **Secretgram**. If you do, other people will be able to find you by this username and contact you.\n\nYou can use **a–z**, **0–9** and underscores. Minimum length is **5** characters. The server stores only its hash.",
        ), null)
    }
}

/** UsernameInvalidShort / Long / StartNumber / Invalid (2076-2080). */
internal fun usernameError(v: String): String? {
    val s = v.trim().removePrefix("@")
    return when {
        s.isEmpty() -> null
        s.first().isDigit() -> t("아이디는 숫자로 시작할 수 없어요.", "Sorry, a username can't start with a number.")
        !s.all { it in 'a'..'z' || it in 'A'..'Z' || it.isDigit() || it == '_' } -> t("쓸 수 없는 아이디예요.", "Sorry, this username is invalid.")
        s.length < 5 -> t("아이디는 5자 이상이어야 해요.", "A username must have at least 5 characters.")
        s.length > 32 -> t("아이디는 32자를 넘을 수 없어요.", "The username must not exceed 32 characters.")
        else -> null
    }
}

// --- Privacy and Security (PrivacySettingsActivity) ---

/**
 * PrivacySettingsActivity.updateRows (724-817) in order, with what
 * Secretgram has: Security (Auto-Delete Messages, Passcode Lock, Blocked
 * Users, Active Sessions + SessionsSettingsInfo), Privacy (Last Seen &
 * Online, Profile Photo, Forwarded Messages, Messages, Date of Birth, Bio,
 * Invites + PrivacyInvitesInfo), New chats from unknown users, Secret
 * chats (Link Previews). Phone, Calls, Voice Messages, Gifts, Saved Music,
 * Two-Step Verification, Passkeys, delete-if-away, bots and contacts sync
 * are not in Secretgram (docs/PARITY_SCREENS.md 5). [ours] follows.
 */
@Composable
fun PrivacySettingsBody(model: AppModel, nav: TreeNav, state: UiState, platform: TreePlatform? = null, ours: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { model.account.load(); model.loadContacts(); model.loadDevices() }
    val acc by model.account.state.collectAsState()
    val f = { k: String -> state.features.firstOrNull { it.key == k } }
    // PrivacySettingsActivity.updateRows 728-740: Two-Step Verification first (PasswordOn / PasswordOff).
    val twoStep by androidx.compose.runtime.produceState<Boolean?>(null) { value = model.twoStep.info() != null }
    CardGroup(title = t("보안", "Security")) {
        ValueRow(t("2단계 인증", "Two-Step Verification"), when (twoStep) { true -> t("켬", "On"); false -> t("끔", "Off"); null -> "" }, Icons.Rounded.Key, TreeColors.TileOrange) { nav.push(Route.Settings("two_step")) }
        ValueRow(t("메시지 자동 삭제", "Auto-Delete Messages"), acc.defaultTtl?.let { AccountPrivacy.ttlLabel(it) } ?: t("끔", "Off"), Icons.Rounded.Timer, TreeColors.TileIndigo) { nav.push(Route.Account("autodelete")) }
        ValueRow(t("암호 잠금", "Passcode Lock"), if (f("user.app_lock")?.applied == true) t("켬", "On") else t("끔", "Off"), Icons.Rounded.Lock, TreeColors.TileGreen) { nav.push(Route.Settings("security")) }
        // Passkeys only where the system has a passkey manager (PrivacySettingsActivity.java:732), PasskeysUi.kt.
        if (platform?.passkeyProvider != null) {
            val keys by androidx.compose.runtime.produceState<List<uniffi.tree_ffi.PasskeyRow>?>(null) { value = model.passkeys.list() }
            ValueRow(t("패스키", "Passkeys"), keys?.let { k -> if (k.size == 1) k[0].name else if (k.isNotEmpty()) "${k.size}" else t("끔", "Off") } ?: "", Icons.Rounded.Key, TreeColors.TileBlue) { nav.push(Route.Settings("passkeys")) }
        }
        val blocked = state.contacts.count { it.blocked }
        ValueRow(t("차단한 사용자", "Blocked Users"), if (blocked == 0) t("없음", "None") else "$blocked", Icons.Rounded.Block, TreeColors.TileRed) { nav.push(Route.Account("blocked")) }
        ValueRow(t("활성 세션", "Active Sessions"), "${state.devices.size.coerceAtLeast(1)}", Icons.Rounded.Devices, TreeColors.TileSky) { nav.push(Route.Settings("devices")) }
    }
    Caption(t("내 Secretgram 계정에 로그인된 기기 목록을 확인하세요.", "Review the list of devices where you are logged into your Secretgram account."))
    CardGroup(title = t("개인정보", "Privacy")) {
        AccountPrivacy.KINDS.forEach { k ->
            ValueRow(ruleTitle(k), AccountPrivacy.ruleLabel(acc.rules[k])) { nav.push(Route.Account("rule:$k")) }
        }
    }
    Caption(t("나를 그룹과 채널에 추가할 수 있는 사람을 제한할 수 있어요.", "You can restrict which users are allowed to add you to groups and channels."))
    f("user.archive_non_contacts")?.let { a ->
        CardGroup(title = t("모르는 사람의 새 대화", "New chats from unknown users")) {
            SwitchRow(t("보관하기", "Archive"), null, a.applied) { on -> scope.launch { model.setFeature(a.key, on) } }
        }
        // ArchiveAndMuteInfo (3683), without "mute": Secretgram archives only.
        Caption(t("연락처가 아닌 사람의 새 대화, 그룹, 채널을 자동으로 보관해요.", "Automatically archive new chats, groups and channels from non-contacts."))
    }
    f("user.link_preview")?.let { l ->
        CardGroup(title = t("비밀 대화", "Secret chats")) {
            SwitchRow(t("링크 미리보기", "Link Previews"), null, l.applied) { on -> scope.launch { model.setFeature(l.key, on) } }
        }
        // SecretWebPageInfo (2631) says the reference's servers make them; Secretgram's sender device does.
        Caption(t("링크 미리보기는 보내는 기기에서 만들어요. 서버는 보내는 링크를 몰라요.", "Link previews are made on the sending device. The server never sees the links you send."))
    }
    ours()
}

// --- One rule (PrivacyControlActivity) ---

private fun sectionTitle(kind: String) = when (kind) {
    "last_seen" -> t("내 마지막 접속 시간을 볼 수 있는 사람", "Who can see your Last Seen time?") // LastSeenTitle 3688
    "photo" -> t("내 프로필 사진을 볼 수 있는 사람", "Who can see my profile photo?") // 3613
    "forwards" -> t("내 메시지를 전달할 때 내 계정 링크를 붙일 수 있는 사람", "Who can add a link to my account when forwarding my messages?") // 3636
    "messages" -> t("나에게 메시지를 보낼 수 있는 사람", "Who can send me messages?") // 3607
    "birthday" -> t("내 생일을 볼 수 있는 사람", "Who can see my birthday?") // 8178
    "bio" -> t("내 소개를 볼 수 있는 사람", "Who can see my bio?") // 3619
    "invites" -> t("나를 그룹에 추가할 수 있는 사람", "Who can add me to group chats?") // WhoCanAddMe 3702
    "calls" -> t("나에게 전화할 수 있는 사람", "Who can call me?") // WhoCanCallMe
    "p2p" -> t("P2P 사용 대상", "Use peer-to-peer with") // P2PEnabledWith
    else -> ""
}

/** detailRow texts (PrivacyControlActivity onBindViewHolder, case 1). */
private fun detailText(kind: String) = when (kind) {
    "forwards" -> t("다른 사람이 내 메시지를 전달해도 내 계정으로 연결되지 않아요.", "Messages you send will not link back to your account when forwarded by other users.") // 3637
    "photo" -> t("내 프로필 사진을 볼 수 있는 사람을 세세하게 정할 수 있어요.", "You can restrict who can see your profile photo with granular precision.") // 3614
    "bio" -> t("내 소개를 보지 못하게 할 사람을 추가할 수 있어요.", "You can add users or entire groups that will not see your bio.") // PrivacyBioInfo3 3621
    "birthday" -> t("내 생일을 볼 수 있는 사람을 세세하게 정할 수 있어요.", "You can restrict who can see you birthday with granular precision.") // 8179
    "invites" -> t("나를 그룹과 채널에 추가할 수 있는 사람을 세세하게 정할 수 있어요.", "You can restrict who can add you to groups and channels with granular precision.") // 3703
    "messages" -> t("모르는 사람의 대화를 받지 않을 수 있어요.", "You can restrict incoming messages to only contacts.") // PrivacyMessagesInfo 3605, without Premium
    "calls" -> t("나에게 전화할 수 있는 사람을 제한할 수 있어요.", "You can restrict who can call you.") // WhoCanCallMeInfo
    // PrivacyCallsP2PHelp, with Secretgram's relays for the reference's servers.
    "p2p" -> t("P2P를 끄면 IP 주소가 드러나지 않도록 모든 통화가 Secretgram 중계 서버를 거쳐요. 음질이 조금 낮아질 수 있어요.", "Disabling peer-to-peer will relay all calls through Secretgram relays to avoid revealing your IP address, but may slightly decrease audio quality.")
    else -> t("내 마지막 접속과 온라인을 공유하지 않는 사람의 것은 나도 볼 수 없어요.", "You won't see Last Seen and Online statuses for people with whom you don't share yours.") // CustomHelp 3691 (no approximate times)
}

/** shareDetailRow texts. */
private fun shareDetailText(kind: String, audience: String) = when (kind) {
    "forwards" -> t("예외로 위 설정을 덮어쓸 사람을 추가할 수 있어요.", "You can add users or entire groups as exceptions that will override the settings above.") // 3638
    "photo" -> when (audience) {
        "everybody" -> t("내 프로필 사진을 **보지 못할** 사람을 추가할 수 있어요.", "You can add users or entire groups that will **not** see your profile photo.") // 3615
        "nobody" -> t("그래도 내 프로필 사진을 볼 사람을 추가하세요.", "Add users or entire groups that will still see your profile photo.") // 3616
        else -> t("위 설정을 덮어쓸 예외를 추가하세요.", "Add users or entire groups as exceptions that will override the settings above.") // 3617
    }
    "bio" -> t("내 소개를 볼 수 있는 사람을 세세하게 정할 수 있어요.", "You can restrict who can see you bio with granular precision.") // PrivacyBioInfo 3620
    "birthday" -> t("예외로 위 설정을 덮어쓸 사람을 추가할 수 있어요.", "You can add users or entire groups as exception that will override the settings above.") // 8180
    "invites" -> t("이 사람들은 위 설정과 상관없이 나를 그룹과 채널에 추가할 수 있거나 없어요.", "These users will or will not be able to add you to groups and channels regardless of the settings above.") // 3706
    "calls" -> t("이 사람들은 위 설정과 상관없이 나에게 전화할 수 있거나 없어요.", "These users will or will not be able to call you regardless of the settings above.") // CustomCallInfo
    "p2p" -> t("이 사람들과의 통화는 위 설정과 상관없이 P2P를 쓰거나 쓰지 않아요.", "Peer-to-peer in calls will or will not be used with these users regardless of the settings above.") // CustomP2PInfo
    else -> t("예외로 위 설정을 덮어쓸 사람을 추가할 수 있어요.", "You can add users or entire groups as exceptions that will override the settings above.") // CustomShareSettingsHelp 3695
}

/**
 * PrivacyControlActivity.updateRows (1467-1612): [set-birthday line],
 * [forward preview], the section title and Everybody / My Contacts /
 * Nobody (no Nobody for messages), the detail line, "Add exceptions" with
 * Always Share With (under Nobody / Contacts) and Never Share With (under
 * Everybody / Contacts) — Always Allow / Never Allow for invites — and for
 * last seen "Hide Read Time". Save (583) applies; back with changes asks
 * (checkDiscard, 1757-1771).
 */
@Composable
private fun PrivacyControlScreen(model: AppModel, nav: TreeNav, state: UiState, kind: String) {
    val scope = rememberCoroutineScope()
    val acc by model.account.state.collectAsState()
    val r = acc.rules[kind]
    val hideRead by produceState<Boolean?>(null) { value = model.account.hideReadTime() }
    var audience by remember(r) { mutableStateOf(r?.audience ?: "everybody") }
    var always by remember(r) { mutableStateOf(r?.always ?: emptyList()) }
    var never by remember(r) { mutableStateOf(r?.never ?: emptyList()) }
    var hide by remember(hideRead) { mutableStateOf(hideRead ?: false) }
    var picking by remember { mutableStateOf<String?>(null) }
    var discard by remember { mutableStateOf(false) }
    var birthday by remember { mutableStateOf(false) }
    val changed = r != null && (audience != r.audience || always != r.always || never != r.never || (hideRead != null && hide != hideRead))
    fun apply(then: () -> Unit) = scope.launch {
        val shownAlways = if (audience == "everybody") emptyList() else always
        val shownNever = if (audience == "nobody") emptyList() else never
        if (model.account.setRule(kind, audience, shownAlways, shownNever)) {
            if (kind == "last_seen" && hideRead != null && hide != hideRead) model.account.setHideReadTime(hide)
            then()
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        BackHeader(ruleTitle(kind), { if (changed) discard = true else nav.pop() }) {
            TextButton(onClick = { apply {} }, enabled = changed) { Text(t("저장", "Save"), fontWeight = FontWeight.Medium) }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
            if (kind == "birthday" && acc.profile != null && acc.profile?.birthday == null) {
                LinkCaption(t("아직 생일을 입력하지 않았어요.\n**내 생일 추가 >**", "You haven’t entered your date of birth yet.\n**Add my birthday >**")) { birthday = true } // 8181
            }
            if (kind == "forwards") ForwardPreview(state.name)
            CardGroup(title = sectionTitle(kind)) {
                val fixed = kind == "forwards"
                RadioRow(audienceName("everybody"), audience == "everybody", enabled = !fixed) { audience = "everybody" }
                RadioRow(audienceName("contacts"), audience == "contacts", enabled = !fixed) { audience = "contacts" }
                if (kind != "messages") RadioRow(audienceName("nobody"), audience == "nobody") { audience = "nobody" }
            }
            LinkCaption(detailText(kind), null)
            if (r?.exceptions == true) {
                val allow = kind == "invites" || kind == "calls" || kind == "p2p"
                CardGroup(title = t("예외 추가", "Add exceptions")) {
                    if (audience != "everybody") ValueRow(if (allow) t("항상 허용", "Always Allow") else t("항상 공유", "Always Share With"), usersValue(always.size)) { picking = "always" }
                    if (audience != "nobody") ValueRow(if (allow) t("허용 안 함", "Never Allow") else t("공유 안 함", "Never Share With"), usersValue(never.size)) { picking = "never" }
                }
                LinkCaption(shareDetailText(kind, audience), null)
            }
            if (kind == "calls") {
                // PrivacyControlActivity.java:1582-1586: p2pSectionRow, p2pRow ("Use Peer-to-Peer with"), p2pDetailRow.
                CardGroup(title = t("P2P", "Peer-to-Peer")) { // PrivacyP2PHeader
                    ValueRow(t("P2P 사용 대상", "Use Peer-to-Peer with"), AccountPrivacy.ruleLabel(acc.rules["p2p"])) { nav.push(Route.Account("rule:p2p")) } // PrivacyP2P2
                }
            }
            if (kind == "last_seen" && hideRead != null && (audience != "everybody" || never.isNotEmpty())) {
                CardGroup { SwitchRow(t("읽은 시간 숨기기", "Hide Read Time"), null, hide) { hide = it } } // HideReadTime 7689
                LinkCaption(t(
                    "내 마지막 접속을 볼 수 없는 사람에게 내가 메시지를 읽은 시간을 숨겨요. 켜면 그 사람이 읽은 시간도 나에게 보이지 않아요.\n그룹 대화에는 영향이 없어요.",
                    "Hide the time when you read messages from people who can’t see your last seen. If you turn this on, their read time will also be hidden from you.\nThis setting does not affect group chats.",
                ), null) // HideReadTimeInfo 7690
            }
        }
    }
    picking?.let { which ->
        UsersPicker(
            title = when { kind == "invites" && which == "always" -> t("항상 허용", "Always Allow"); kind == "invites" -> t("허용 안 함", "Never Allow"); which == "always" -> t("항상 공유", "Always Share"); else -> t("공유 안 함", "Never Share") },
            state = state, chosen = if (which == "always") always else never, onDismiss = { picking = null },
        ) { list ->
            if (which == "always") { always = list; never = never - list.toSet() } else { never = list; always = always - list.toSet() }
            picking = null
        }
    }
    if (discard) AlertDialog(
        onDismissRequest = { discard = false },
        title = { Text(t("바꾼 내용을 적용할까요?", "Apply Changes?")) }, // UserRestrictionsApplyChanges 804
        text = { Text(t("개인정보 설정을 바꿨어요. 적용할까요?", "You have changed some privacy settings. Apply changes?"), color = extra.muted) }, // 3692
        confirmButton = { TextButton(onClick = { discard = false; apply { nav.pop() } }) { Text(t("적용", "Apply"), fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = { discard = false; nav.pop() }) { Text(t("버리기", "Discard")) } },
    )
    if (birthday) BirthdayPicker(null, acc.rules["birthday"], onPrivacy = { birthday = false }, onDismiss = { birthday = false }) { b ->
        birthday = false
        val p = acc.profile ?: return@BirthdayPicker
        scope.launch { if (model.account.saveProfile(p.first, p.last, p.bio, b)) model.notice(t("생일을 추가했어요.", "Date of birth added.")) } // 8182
    }
}

/** The forward preview of the forwards rule (messageRow): Secretgram never links the sender. */
@Composable
private fun ForwardPreview(name: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(22.dp)).background(extra.card).padding(16.dp)) {
        Column(Modifier.clip(RoundedCornerShape(17.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)).padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(t("전달된 메시지", "Forwarded message"), style = TgText.messageSmall, color = MaterialTheme.colorScheme.primary)
            Text(t("라인하르트, 새 노래 좀 찾아줘야겠어 🎶.", "Reinhardt, we need to find you some new tunes 🎶."), style = TgText.message) // 3639
        }
        Spacer(Modifier.height(6.dp))
        Text(t("내 계정 링크 없음", "Not a link to your account"), style = TgText.settingsValue, color = extra.muted) // PrivacyForwardsNobody 3635
    }
}

/**
 * The people picker for an exception list (GroupCreateActivity in
 * "Always/Never Share" mode + PrivacyUsersActivity): contacts with a
 * check, a search, Done; "Delete All Exceptions" (2623) empties it.
 */
@Composable
internal fun UsersPicker(title: String, state: UiState, chosen: List<String>, onDismiss: () -> Unit, onDone: (List<String>) -> Unit) {
    var picked by remember { mutableStateOf(chosen.toSet()) }
    var q by remember { mutableStateOf("") }
    val people = state.contacts.filter { !it.blocked && (q.isBlank() || it.name.contains(q, ignoreCase = true)) }
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).clip(RoundedCornerShape(16.dp)).background(extra.card).padding(vertical = 10.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 20.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                TextButton(onClick = { onDone(chosen.filter { it in picked } + picked.filter { it !in chosen }) }) { Text(t("완료", "Done"), fontWeight = FontWeight.Medium) }
            }
            SearchField(q, { q = it }, t("검색", "Search"))
            LazyColumn(Modifier.weight(1f, fill = false)) {
                itemsIndexed(people) { _, c ->
                    val on = c.account in picked
                    Row(Modifier.fillMaxWidth().clickable { picked = if (on) picked - c.account else picked + c.account }.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(c.name, c.account, 42.dp)
                        Spacer(Modifier.width(14.dp))
                        Text(c.name, style = TgText.settingsTitle, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Checkbox(on, { picked = if (on) picked - c.account else picked + c.account }, colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary))
                    }
                }
            }
            if (people.isEmpty()) Text(t("아직 연락처가 없어요", "No contacts yet"), color = extra.muted, modifier = Modifier.fillMaxWidth().padding(24.dp), textAlign = TextAlign.Center) // NoContacts 1894
            if (picked.isNotEmpty()) TextButton(onClick = { picked = emptySet() }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text(t("예외 모두 지우기", "Delete All Exceptions"), color = extra.danger)
            }
        }
    }
}

/** PrivacyUsersActivity TYPE_BLOCKED: "Block user" (2016), BlockedUsersInfo (2408), the list with Unblock; NoBlocked (2363). */
@Composable
private fun BlockedUsersScreen(model: AppModel, nav: TreeNav, state: UiState) {
    val scope = rememberCoroutineScope()
    var picking by remember { mutableStateOf(false) }
    var unblock by remember { mutableStateOf<app.tree.shared.ContactRow?>(null) }
    val blocked = state.contacts.filter { it.blocked }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        BackHeader(t("차단한 사용자", "Blocked Users"), { nav.pop() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
            CardGroup { SettingsRow(t("사용자 차단", "Block user"), null, Icons.Rounded.PersonAdd, TreeColors.TileRed, onClick = { picking = true }) }
            Caption(t("차단한 사람은 나에게 연락할 수 없고 내 마지막 접속도 볼 수 없어요.", "Blocked users will not be able to contact you and will not see your Last Seen time."))
            if (blocked.isEmpty()) InfoText(t("아직 차단한 사용자가 없어요", "No blocked users yet"))
            else CardGroup(title = if (ko()) "${blocked.size}명" else "${blocked.size} ${if (blocked.size == 1) "user" else "users"}") {
                blocked.forEach { c ->
                    Row(Modifier.fillMaxWidth().clickable { unblock = c }.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(c.name, c.account, 46.dp)
                        Spacer(Modifier.width(14.dp))
                        Text(c.name, style = TgText.dialogName, modifier = Modifier.weight(1f), maxLines = 1)
                    }
                }
            }
        }
    }
    if (picking) {
        val notBlocked = state.copy(contacts = state.contacts.filter { !it.blocked })
        UsersPicker(t("사용자 차단", "Block User"), notBlocked, emptyList(), { picking = false }) { list ->
            picking = false
            scope.launch { list.forEach { model.block(it) } }
        }
    }
    unblock?.let { c ->
        AlertDialog(
            onDismissRequest = { unblock = null },
            title = { Text(c.name) },
            confirmButton = { TextButton(onClick = { unblock = null; scope.launch { model.unblock(c.account) } }) { Text(t("차단 해제", "Unblock"), fontWeight = FontWeight.Medium) } },
            dismissButton = { TextButton(onClick = { unblock = null }) { Text(t("취소", "Cancel")) } },
        )
    }
}

@Composable
private fun InfoText(text: String) {
    Text(text, color = extra.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(28.dp))
}

// --- Auto-delete (AutoDeleteMessagesActivity, AutoDeletePopupWrapper) ---

/**
 * AutoDeleteMessagesActivity (60-300): a 170 dp header picture, then
 * `MessageLifetime` with Off / After 1 day / After 1 week / After 1 month
 * (and "After %s" for a custom time), Set Custom Time, and
 * GlobalAutoDeleteInfo whose link applies it to existing chats. Turning it
 * on from Off asks first (AutoDeleteConfirmMessage).
 */
@Composable
private fun AutoDeleteScreen(model: AppModel, nav: TreeNav) {
    val scope = rememberCoroutineScope()
    val acc by model.account.state.collectAsState()
    val cur = acc.defaultTtl ?: 0L
    var confirm by remember { mutableStateOf<Long?>(null) }
    var custom by remember { mutableStateOf(false) }
    fun pick(s: Long) {
        scope.launch {
            if (model.account.setDefaultTtl(s) && s > 0) model.notice(t("내가 시작하는 새 대화의 메시지는 ${AccountPrivacy.ttlLabel(s)} 뒤에 자동으로 지워져요.", "Messages in all new chats you start will be automatically deleted after ${AccountPrivacy.ttlLabel(s)}."))
        }
    }
    fun choose(s: Long) { if (cur == 0L && s > 0) confirm = s else pick(s) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        BackHeader(t("메시지 자동 삭제", "Auto-Delete Messages"), { nav.pop() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
            // The reference shows its animated sticker (130 dp in 170 dp); ours is a Material icon.
            Box(Modifier.fillMaxWidth().height(170.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(110.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Timer, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(64.dp))
                }
            }
            val presets = listOf(0L, AccountPrivacy.DAY, AccountPrivacy.WEEK, AccountPrivacy.MONTH)
            CardGroup(title = t("자동 삭제 타이머", "Self-Destruct Timer")) {
                RadioRow(t("끔", "Off"), cur == 0L) { choose(0) }
                RadioRow(t("1일 뒤", "After 1 day"), cur == AccountPrivacy.DAY) { choose(AccountPrivacy.DAY) }
                RadioRow(t("1주 뒤", "After 1 week"), cur == AccountPrivacy.WEEK) { choose(AccountPrivacy.WEEK) }
                RadioRow(t("1개월 뒤", "After 1 month"), cur == AccountPrivacy.MONTH) { choose(AccountPrivacy.MONTH) }
                if (cur !in presets) RadioRow(t("${AccountPrivacy.ttlLabel(cur)} 뒤", "After ${AccountPrivacy.ttlLabel(cur)}"), true) {}
                Text(t("직접 시간 정하기", "Set Custom Time"), style = TgText.settingsTitle, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth().clickable { custom = true }.heightIn(min = Dims.settingsRow).padding(start = 20.dp, top = 14.dp))
            }
            LinkCaption(t(
                "켜면 내가 시작하는 모든 새 대화의 메시지가 보낸 뒤 정한 시간이 지나면 모두에게서 자동으로 지워져요. **지금 있는 대화에도 적용할 수 있어요.**",
                "If enabled, all new messages in chats you start will be automatically deleted for everyone at some point after they have been sent. You can also **apply this setting for your existing chats.**",
            )) { nav.push(Route.Account("ttlchats:$cur")) } // GlobalAutoDeleteInfo 6066
        }
    }
    confirm?.let { s ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(t("자동 삭제 타이머", "Self-Destruct Timer")) },
            text = { Text(t("내가 시작하는 새 대화의 모든 메시지를 보낸 지 ${AccountPrivacy.ttlLabel(s)} 뒤에 모두에게서 자동으로 지울까요?", "Are you sure you want all messages in new chats started by you to be automatically deleted for everyone ${AccountPrivacy.ttlLabel(s)} after they have been sent?"), color = extra.muted) }, // 6068
            confirmButton = { TextButton(onClick = { confirm = null; pick(s) }) { Text(t("켜기", "Enable"), fontWeight = FontWeight.Medium) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(t("취소", "Cancel")) } },
        )
    }
    if (custom) TtlPicker(cur, onDismiss = { custom = false }) { s -> custom = false; choose(s) }
}

/**
 * AlertsCreator.createAutoDeleteDatePickerDialog (5924-6040): "Auto-delete
 * after..." 20 sp, one wheel of [AccountPrivacy.CUSTOM], and the button
 * "Set Auto-Delete" / "Disable Auto-Delete" for Never.
 */
@Composable
internal fun TtlPicker(current: Long, onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    var v by remember { mutableStateOf(AccountPrivacy.CUSTOM.minByOrNull { kotlin.math.abs(it - current) } ?: 0L) }
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.clip(RoundedCornerShape(16.dp)).background(extra.card).padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(t("자동 삭제 시간...", "Auto-delete after..."), fontSize = 20.sp, fontWeight = FontWeight.Medium, modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 6.dp))
            val idx = AccountPrivacy.CUSTOM.indices.toList()
            Box(Modifier.fillMaxWidth().height(270.dp)) {
                Wheel(idx, AccountPrivacy.CUSTOM.indexOf(v), Modifier.fillMaxWidth(), { AccountPrivacy.pickerLabel(AccountPrivacy.CUSTOM[it]) }) { v = AccountPrivacy.CUSTOM[it] }
            }
            androidx.compose.material3.Button(onClick = { onPick(v) }, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(48.dp)) {
                Text(if (v == 0L) t("자동 삭제 끄기", "Disable Auto-Delete") else t("자동 삭제 설정", "Set Auto-Delete"), fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/** UsersSelectActivity TYPE_AUTO_DELETE_EXISTING_CHATS: "Select Chats" (276), then AutodeleteTimerEnabledForChats / DisabledForChats (6072-6073). */
@Composable
private fun TtlChatsScreen(model: AppModel, nav: TreeNav, state: UiState, seconds: Long) {
    val scope = rememberCoroutineScope()
    var picked by remember { mutableStateOf(setOf<String>()) }
    val chats = state.chats.filter { it.status != "request" && it.status != "declined" }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        BackHeader(t("대화 고르기", "Select Chats"), { nav.pop() }) {
            TextButton(enabled = picked.isNotEmpty(), onClick = {
                scope.launch {
                    val n = model.account.applyTtlTo(picked.toList(), seconds)
                    val chatsWord = if (ko()) "대화 ${n}개" else if (n == 1) "1 chat" else "$n chats"
                    model.notice(if (seconds > 0) t("$chatsWord 에 ${AccountPrivacy.ttlLabel(seconds)} 자동 삭제를 켰어요.", "Self-destruct timer for ${AccountPrivacy.ttlLabel(seconds)} has been enabled in $chatsWord.")
                        else t("$chatsWord 에서 자동 삭제를 껐어요.", "Self-destruct timer has been disabled in $chatsWord."))
                    nav.pop()
                }
            }) { Text(t("완료", "Done"), fontWeight = FontWeight.Medium) }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(chats) { _, c ->
                val on = c.id in picked
                Row(Modifier.fillMaxWidth().clickable { picked = if (on) picked - c.id else picked + c.id }.padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(c.title, c.peer ?: c.id, 46.dp)
                    Spacer(Modifier.width(14.dp))
                    Text(c.title, style = TgText.dialogName, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Checkbox(on, { picked = if (on) picked - c.id else picked + c.id }, colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary))
                }
            }
        }
    }
}

/**
 * A chat's own timer (AutoDeletePopupWrapper, 37-130): 1 day, 1 week,
 * 1 month, Custom, Disable, and AutoDeletePopupDescription (5569) with the
 * link to the default timer (AutoDeletePopupDescription2, 6074). Admins only.
 */
@Composable
fun ChatAutoDeleteRow(model: AppModel, nav: TreeNav, state: UiState, chat: app.tree.shared.Chat) {
    val scope = rememberCoroutineScope()
    val f = state.chatFeatures.firstOrNull { it.key == "chat.disappearing" } ?: return
    if (f.lockedBy != null) return
    val secs = if (f.applied) AccountPrivacy.optionSeconds(f.option ?: "1d") else null
    var menu by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf(false) }
    fun set(s: Long?) = scope.launch {
        if (model.account.setChatTtl(chat.id, s)) model.notice(
            if (s != null) t("이 대화의 새 메시지는 ${AccountPrivacy.ttlLabel(s)} 뒤에 자동으로 지워져요.", "New messages in this chat will be automatically deleted in ${AccountPrivacy.ttlLabel(s)}.") // AutoDeleteHintOnText 227
            else t("자동 삭제를 껐어요", "Auto-delete is off"),
        )
        model.openChat(chat.id)
    }
    CardGroup {
        Box {
            ValueRow(t("메시지 자동 삭제", "Auto-Delete Messages"), secs?.let { AccountPrivacy.ttlLabel(it) } ?: t("끔", "Off"), Icons.Rounded.Timer, TreeColors.TileIndigo) { menu = true }
            androidx.compose.material3.DropdownMenu(menu, { menu = false }) {
                listOf(AccountPrivacy.DAY to t("1일", "1 day"), AccountPrivacy.WEEK to t("1주", "1 week"), AccountPrivacy.MONTH to t("1개월", "1 month")).forEach { (s, label) ->
                    androidx.compose.material3.DropdownMenuItem({ Text(label) }, trailingIcon = { if (secs == s) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary) }, onClick = { menu = false; set(s) })
                }
                androidx.compose.material3.DropdownMenuItem({ Text(if (secs != null && secs !in listOf(AccountPrivacy.DAY, AccountPrivacy.WEEK, AccountPrivacy.MONTH)) t("직접 정하기", "Set custom time") else t("직접", "Custom")) }, onClick = { menu = false; custom = true })
                if (secs != null) androidx.compose.material3.DropdownMenuItem({ Text(t("끄기", "Disable"), color = extra.danger) }, onClick = { menu = false; set(null) })
                Text(t("이 대화에서 보낸 메시지를 정한 시간이 지나면 자동으로 지워요.", "Automatically delete messages sent in this chat after a certain period of time."),
                    style = MaterialTheme.typography.bodySmall, color = extra.muted, modifier = Modifier.width(240.dp).padding(horizontal = 14.dp, vertical = 8.dp))
                LinkCaption(t("설정에서 모든 대화의 기본 **자동 삭제 타이머**를 정할 수도 있어요.", "You can also set your default **self-destruct timer** for all chats in Settings.")) { menu = false; nav.push(Route.Account("autodelete")) }
            }
        }
    }
    if (custom) TtlPicker(secs ?: 0L, { custom = false }) { s -> custom = false; set(s.takeIf { it > 0 }) }
}

/** A person's profile rows (ProfileActivity: `UserBio` "Bio" 2038, `ContactBirthday` "Birthday" 2031), value 16 over label 13. */
@Composable
fun PeerAboutCard(model: AppModel, chat: app.tree.shared.Chat, members: List<uniffi.tree_ffi.Member>) {
    val about by produceState<uniffi.tree_ffi.MemberAboutInfo?>(null, chat.id, members.map { it.id }) {
        value = members.firstNotNullOfOrNull { m -> model.account.memberAbout(chat.id, m.id) }
    }
    val a = about ?: return
    if (a.bio == null && a.birthday == null) return
    CardGroup {
        a.bio?.let { b -> InfoPair(b, t("소개", "Bio")) }
        a.birthday?.let { d ->
            val age = d.year?.let { y -> java.time.Period.between(java.time.LocalDate.of(y.toInt(), d.month.toInt(), d.day.toInt()), java.time.LocalDate.now()).years }
            InfoPair(AccountPrivacy.birthdayLabel(d) + (age?.let { t(" (${it}세)", " ($it years old)") } ?: ""), t("생일", "Birthday"))
        }
    }
}

@Composable
private fun InfoPair(value: String, label: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text(value, style = TgText.settingsTitle)
        Text(label, style = TgText.settingsValue, color = extra.muted)
    }
}
