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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LockReset
import androidx.compose.material.icons.rounded.NoEncryption
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tree.shared.AppModel
import app.tree.shared.TwoStep
import app.tree.shared.UiState
import app.tree.shared.recoverAccount
import app.tree.shared.loginWithPasskey
import kotlinx.coroutines.launch

/**
 * The steps of TwoStepVerificationSetupActivity as Secretgram has them: intro (TYPE_INTRO),
 * create (TYPE_ENTER_FIRST), re-enter (TYPE_ENTER_SECOND), hint (TYPE_ENTER_HINT), recovery
 * email (TYPE_ENTER_EMAIL: not offered, explained, Skip), then ours: the recovery phrase that
 * the password is added to, and done (TYPE_PASSWORD_SET). With a password: enter it first
 * (PleaseEnterCurrentPassword), then TwoStepVerificationActivity's list.
 */
private enum class TsStep { LOADING, INTRO, NEED_PHRASE, ENTER_CURRENT, MENU, CREATE, REENTER, HINT, EMAIL, PHRASE, DONE, VERIFY }

@Composable
internal fun TwoStepScreen(model: AppModel, nav: TreeNav, state: UiState, verify: Boolean = false) {
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(TsStep.LOADING) }
    var current by remember { mutableStateOf<String?>(null) }
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf("") }
    var phrase by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var turnOff by remember { mutableStateOf(false) }
    var savedHint by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val info = model.twoStep.info()
        val rec = model.recoveryStatus()
        savedHint = info?.hint ?: ""
        step = when {
            info != null -> if (verify) TsStep.VERIFY else TsStep.ENTER_CURRENT
            rec?.active != true -> TsStep.NEED_PHRASE
            else -> TsStep.INTRO
        }
    }
    fun back() {
        error = null
        step = when (step) {
            TsStep.REENTER -> TsStep.CREATE
            TsStep.HINT -> TsStep.REENTER
            TsStep.EMAIL -> TsStep.HINT
            TsStep.PHRASE -> if (turnOff) TsStep.MENU else TsStep.EMAIL
            TsStep.CREATE -> if (current != null) TsStep.MENU else TsStep.INTRO
            else -> { nav.pop(); step }
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        BackHeader(t("2단계 인증", "Two-Step Verification"), { back() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            when (step) {
                TsStep.LOADING -> Box(Modifier.fillMaxWidth().padding(top = 80.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                TsStep.NEED_PHRASE -> Intro(Icons.Rounded.Key, t("2단계 인증", "Two-Step Verification"),
                    t("2단계 비밀번호는 복구 문구에 더해져요. 먼저 계정 화면에서 복구 문구를 만들어 주세요.", "The two-step password is added to your recovery phrase. Make a recovery phrase first on the Account screen."),
                    t("복구 문구 만들기", "Make a Recovery Phrase")) { nav.pop(); nav.push(Route.Settings("account")) }
                // SetAdditionalPasswordInfo (strings.xml): "…when you log in on a new device in addition to the code you get in the SMS." — the code is our recovery phrase.
                TsStep.INTRO -> Intro(Icons.Rounded.Password, t("2단계 인증", "Two-Step Verification"),
                    t("새 기기에서 계정을 되찾을 때 복구 문구와 함께 물어볼 비밀번호를 정할 수 있어요.", "You can set a password that will be required when you recover your account on a new device in addition to your recovery phrase."),
                    t("비밀번호 설정", "Set Password")) { step = TsStep.CREATE }
                TsStep.ENTER_CURRENT, TsStep.VERIFY -> {
                    var pw by remember { mutableStateOf("") }
                    Title(Icons.Rounded.Password, t("비밀번호를 입력하세요", "Enter your password"), if (step == TsStep.VERIFY) t("기억하는지 확인해요. 이 기기에서만 확인해요.", "Let's check you remember it. Checked on this device only.") else null)
                    Field(pw, { pw = it; error = null }, savedHint.ifBlank { t("비밀번호", "Password") }, secret = true)
                    Next(t("계속", "Continue"), pw.isNotEmpty(), busy) {
                        scope.launch {
                            busy = true
                            if (model.twoStep.check(pw)) { current = pw; step = if (step == TsStep.VERIFY) { model.notice(t("맞아요!", "Correct!")); nav.pop(); step } else TsStep.MENU }
                            else error = t("비밀번호가 틀렸어요", "Invalid password")
                            busy = false
                        }
                    }
                    if (step == TsStep.ENTER_CURRENT) ForgotLink()
                }
                TsStep.MENU -> {
                    // TwoStepVerificationActivity: Change Password, Turn Password Off, Set Recovery Email + EnabledPasswordText.
                    Spacer(Modifier.height(8.dp))
                    CardGroup(Modifier.padding(horizontal = 0.dp)) {
                        SettingsRow(t("비밀번호 바꾸기", "Change Password"), null, Icons.Rounded.LockReset, TreeColors.TileBlue, onClick = { first = ""; second = ""; hint = ""; turnOff = false; step = TsStep.CREATE })
                        SettingsRow(t("비밀번호 끄기", "Turn Password Off"), null, Icons.Rounded.NoEncryption, TreeColors.TileRed, onClick = { turnOff = true })
                        SettingsRow(t("복구 이메일 설정", "Set Recovery Email"), t("Secretgram은 이메일을 받지 않아요", "Secretgram does not take an email"), Icons.Rounded.AlternateEmail, TreeColors.TileGrey)
                    }
                    Text(
                        t("2단계 인증을 켰어요.\n새 기기에서 Secretgram 계정을 되찾으려면 복구 문구와 함께 여기서 정한 비밀번호가 필요해요.\n\n복구 이메일은 서버가 계정과 연결된 주소를 알게 되므로 쓰지 않아요.",
                            "You have enabled Two-Step verification.\nYou'll need the password you set up here, with your recovery phrase, to recover your Secretgram account on a new device.\n\nThere is no recovery email: the server would learn an address tied to your account."),
                        fontSize = 14.sp, color = extra.muted, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                    )
                }
                TsStep.CREATE -> {
                    Title(Icons.Rounded.Password, t("비밀번호 만들기", "Create a Password"), t("새 기기에서 계정을 되찾을 때 이 비밀번호를 물어봐요.", "This password will be asked when you recover your account on a new device."))
                    Field(first, { first = it; error = null }, t("비밀번호 입력", "Enter password"), secret = true)
                    Next(t("계속", "Continue"), first.isNotEmpty(), false) { step = TsStep.REENTER }
                }
                TsStep.REENTER -> {
                    Title(Icons.Rounded.Password, t("비밀번호 다시 입력", "Re-enter password"), null)
                    Field(second, { second = it; error = null }, t("비밀번호 다시 입력", "Re-enter password"), secret = true)
                    Next(t("계속", "Continue"), second.isNotEmpty(), false) {
                        if (second != first) error = t("비밀번호가 서로 달라요", "Passwords do not match") else step = TsStep.HINT
                    }
                }
                TsStep.HINT -> {
                    Title(Icons.Rounded.Password, t("비밀번호 힌트", "Password Hint"), t("비밀번호 힌트를 만드세요", "Create a hint for your password"))
                    Field(hint, { hint = it.take(64); error = null }, t("힌트", "Hint"))
                    Next(t("계속", "Continue"), true, false) {
                        if (hint.isNotEmpty() && hint == first) error = t("힌트는 비밀번호와 달라야 해요", "Hint must be different from your password") else step = TsStep.EMAIL
                    }
                    TextButton(onClick = { hint = ""; step = TsStep.EMAIL }) { Text(t("건너뛰기", "Skip")) }
                }
                TsStep.EMAIL -> {
                    // RecoveryEmailTitle: Secretgram does not take an email (the server would learn it); only Skip.
                    Title(Icons.Rounded.AlternateEmail, t("복구 이메일", "Recovery Email"),
                        t("Secretgram은 복구 이메일을 받지 않아요. 이메일 주소를 받으면 서버가 계정과 연결된 주소를 알게 되기 때문이에요. 비밀번호를 잊으면, 로그인된 다른 기기에서 새 복구 문구를 만들 수 있어요(7일 뒤 적용).",
                            "Secretgram does not take a recovery email: the server would learn an address tied to your account. If you forget the password, a device that is still signed in can make a new recovery phrase (it takes effect after 7 days)."))
                    Next(t("건너뛰기", "Skip"), true, false) { step = TsStep.PHRASE }
                }
                TsStep.PHRASE -> {
                    Title(Icons.Rounded.Key, t("복구 문구", "Recovery Phrase"),
                        if (turnOff) t("비밀번호를 끄려면 복구 문구를 입력하세요.", "Enter your recovery phrase to turn the password off.")
                        else t("비밀번호는 복구 문구에 더해져요. 지금 복구 문구를 입력하세요. 문구는 저장되지 않아요.", "The password is added to your recovery phrase. Enter the phrase now; it is not stored."))
                    Field(phrase, { phrase = it; error = null }, t("복구 문구 (12~24단어)", "Recovery phrase (12–24 words)"), lines = 4)
                    Next(if (turnOff) t("끄기", "Disable") else t("비밀번호 설정", "Set Password"), phrase.isNotBlank(), busy) {
                        scope.launch {
                            busy = true
                            val ok = model.twoStep.set(phrase, current, if (turnOff) null else first, if (turnOff) "" else hint)
                            busy = false
                            if (ok) { phrase = ""; if (turnOff) { model.notice(t("비밀번호를 껐어요", "Password deactivated")); nav.pop() } else step = TsStep.DONE }
                            else error = state.error?.let { e -> if (e.contains("WRONG_PHRASE_OR_PASSWORD")) t("복구 문구나 비밀번호가 맞지 않아요", "Wrong recovery phrase or password") else friendlyError(e) }.also { model.clearMessages() }
                        }
                    }
                }
                TsStep.DONE -> Intro(Icons.Rounded.CheckCircle, t("비밀번호 설정 완료!", "Password Set!"),
                    t("새 기기에서 계정을 되찾을 때 복구 문구와 함께 이 비밀번호가 필요해요.", "This password will be required when you recover your account on a new device in addition to your recovery phrase."),
                    t("설정으로 돌아가기", "Return to Settings")) { nav.pop() }
            }
            error?.let { Text(it, color = extra.danger, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp)) }
        }
    }
    if (turnOff && step == TsStep.MENU) AlertDialog(
        onDismissRequest = { turnOff = false },
        title = { Text(t("비밀번호 끄기", "Disable password")) },
        text = { Text(t("정말 비밀번호를 끌까요?", "Are you sure you want to disable your password?")) },
        confirmButton = { TextButton(onClick = { step = TsStep.PHRASE }) { Text(t("끄기", "Disable"), color = extra.danger, fontWeight = FontWeight.Medium) } },
        dismissButton = { TextButton(onClick = { turnOff = false }) { Text(t("취소", "Cancel")) } },
    )
}

@Composable
private fun Intro(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, text: String, button: String, onClick: () -> Unit) {
    Spacer(Modifier.height(40.dp))
    Box(Modifier.size(100.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
    }
    Spacer(Modifier.height(20.dp))
    Text(title, fontSize = 24.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    Spacer(Modifier.height(10.dp))
    Text(text, fontSize = 15.sp, color = extra.muted, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 420.dp))
    Spacer(Modifier.height(28.dp))
    PillButton(button, onClick, Modifier.widthIn(max = 420.dp))
}

@Composable
private fun Title(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, text: String?) {
    Spacer(Modifier.height(32.dp))
    Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(64.dp))
    Spacer(Modifier.height(16.dp))
    Text(title, fontSize = 20.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    if (text != null) { Spacer(Modifier.height(8.dp)); Text(text, fontSize = 14.sp, color = extra.muted, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 420.dp)) }
    Spacer(Modifier.height(20.dp))
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, placeholder: String, secret: Boolean = false, lines: Int = 1) {
    OutlinedTextField(
        value, onChange, placeholder = { Text(placeholder) }, singleLine = lines == 1, minLines = lines,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = if (secret) KeyboardOptions(keyboardType = KeyboardType.Password) else KeyboardOptions.Default,
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = extra.card, unfocusedContainerColor = extra.card, unfocusedBorderColor = Color.Transparent, focusedBorderColor = MaterialTheme.colorScheme.primary),
        modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp),
    )
}

@Composable
private fun Next(text: String, enabled: Boolean, busy: Boolean, onClick: () -> Unit) {
    Spacer(Modifier.height(18.dp))
    if (busy) CircularProgressIndicator() else PillButton(text, onClick, Modifier.widthIn(max = 420.dp), enabled = enabled)
}

/** "Forgot password?" (ForgotPassword): the reference resets by email or after 7 days; Secretgram by a new phrase from a signed-in device, after 7 days. */
@Composable
private fun ForgotLink() {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Text(t("비밀번호를 잊으셨나요?", "Forgot password?")) }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(t("비밀번호를 잊으셨나요?", "Forgot password?")) },
        text = { Text(t("로그인된 기기에서 설정 > 계정 > 복구 문구 다시 만들기를 누르세요. 지금 비밀번호 없이 만든 새 문구는 7일 뒤에 적용되고, 그때 비밀번호도 없어져요.", "On a signed-in device open Settings > Account > Make a new recovery phrase. A new phrase made without the password takes effect after 7 days, and the password goes with the old phrase.")) },
        confirmButton = { TextButton(onClick = { open = false }) { Text("OK") } },
    )
}

/** Settings suggestion "Your password / Do you still remember your password?" (SettingsActivity.java:770-781). */
@Composable
internal fun PasswordSuggestionCard(model: AppModel, nav: TreeNav) {
    val scope = rememberCoroutineScope()
    var shown by remember { mutableStateOf(true) }
    val due by produceState(false) { value = model.twoStep.info()?.due == true }
    if (!due || !shown) return
    CardGroup {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(t("내 비밀번호", "Your password"), style = TgText.settingsTitle, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            Text(t("계정이 2단계 인증으로 보호되고 있어요.\n비밀번호를 아직 기억하나요?", "Your account is protected by 2-Step Verification.\nDo you still remember your password?"), fontSize = 14.sp, color = extra.muted)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { nav.push(Route.Settings("two_step_verify")) }) { Text(t("잘 모르겠어요", "Not sure")) }
                TextButton(onClick = { shown = false; scope.launch { model.twoStep.remembered() } }) { Text(t("네, 기억해요", "Yes, definitely"), fontWeight = FontWeight.Medium) }
            }
        }
    }
}

/**
 * Onboarding: recover an account on this device with its recovery phrase, then, if it has
 * two-step verification, its password (LoginActivity password view: YourPassword,
 * LoginPasswordText, the hint in the field, ForgotPassword).
 */
@Composable
internal fun RecoverAccountScreen(model: AppModel, platform: TreePlatform, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var phrase by remember { mutableStateOf("") }
    var server by remember { mutableStateOf(platform.defaultServer) }
    var needs by remember { mutableStateOf<uniffi.tree_ffi.PasswordHint?>(null) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        BackHeader(if (needs?.needed == true) t("내 비밀번호", "Your Password") else t("복구 문구로 되찾기", "Recover with phrase"), { if (needs != null) needs = null else onBack() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val n = needs
            if (n?.needed == true) {
                Title(Icons.Rounded.Password, t("내 비밀번호", "Your Password"), t("2단계 인증이 켜져 있어서 계정이 비밀번호로 한 번 더 보호돼요.", "You have Two-Step Verification enabled, so your account is protected with an additional password."))
                Field(password, { password = it }, n.hint.ifBlank { t("비밀번호", "Password") }, secret = true)
                Next(t("다음", "Next"), password.isNotEmpty(), busy) {
                    scope.launch { busy = true; if (model.recoverAccount(platform.profilePath, pass, name.trim(), server, phrase, password)) model.startSyncLoop(); busy = false }
                }
                ForgotLink()
            } else {
                Text(t("복구 문구를 입력하면 이 기기가 계정에 새 기기로 들어가요. 예전 대화는 돌아오지 않고, 상대에게는 키가 바뀐 것으로 보여요.", "Enter your recovery phrase and this device joins your account as a new device. Old chats don't come back; contacts see a key change."), fontSize = 14.sp, color = extra.muted)
                Field(name, { name = it }, t("이름", "Name"))
                Field(pass, { pass = it }, t("기기 잠금 문장", "Device passphrase"), secret = true)
                Field(phrase, { phrase = it }, t("복구 문구 (12~24단어)", "Recovery phrase (12–24 words)"), lines = 4)
                if (platform.defaultServer.isBlank() || platform.defaultServer == "https://") Field(server, { server = it }, t("서버 주소", "Server address"))
                // "log in using passkey" (StartTextPasskey) where the system has a passkey manager.
                platform.passkeyProvider?.let { provider ->
                    TextButton(enabled = name.isNotBlank() && pass.length >= 6 && !busy, onClick = {
                        scope.launch { busy = true; if (model.loginWithPasskey(provider, platform.profilePath, pass, name.trim(), server)) model.startSyncLoop(); busy = false }
                    }) { Text(t("패스키로 로그인", "Log in using passkey")) }
                }
                Next(t("계속", "Continue"), name.isNotBlank() && pass.length >= 6 && phrase.isNotBlank(), busy) {
                    scope.launch {
                        busy = true
                        val h = TwoStep.hint(model, server, phrase)
                        if (h != null) {
                            if (h.needed) needs = h
                            else if (model.recoverAccount(platform.profilePath, pass, name.trim(), server, phrase, null)) model.startSyncLoop()
                        }
                        busy = false
                    }
                }
            }
        }
    }
}
