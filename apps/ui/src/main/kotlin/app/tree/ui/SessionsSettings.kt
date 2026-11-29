package app.tree.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tree.shared.AppModel
import app.tree.shared.AutoLock
import app.tree.shared.UiState
import app.tree.shared.qr.CodeKind
import kotlinx.coroutines.launch
import uniffi.tree_ffi.DeviceInfo

// Devices (SessionsActivity.updateRows:795-865) and its sheet
// (SessionBottomSheet), and the passcode's Auto-lock (PasscodeActivity).

private fun deviceIcon(d: DeviceInfo): ImageVector = when (d.platform.lowercase()) {
    "android" -> Icons.Rounded.PhoneAndroid
    "ios" -> Icons.Rounded.PhoneIphone
    "" -> Icons.Rounded.Devices
    else -> Icons.Rounded.Computer
}

/**
 * SessionCell.createDrawable (SessionCell.java:320-405): a round top→bottom
 * gradient by platform: Android green, iOS blue, Windows / macOS / any
 * "desktop" app cyan, otherwise pink. Colours: ThemeColors.java:167-174.
 */
private fun deviceGradient(d: DeviceInfo): Pair<Color, Color> {
    val p = d.platform.lowercase()
    return when {
        p.contains("android") -> Color(0xFF9AD164) to Color(0xFF46BA43)
        p.contains("ios") -> Color(0xFF5CAFFA) to Color(0xFF408ACF)
        p.contains("windows") || p.contains("macos") || d.app.lowercase().contains("desktop") -> Color(0xFF5BCBE3) to Color(0xFF359AD4)
        else -> Color(0xFFFF8AAC) to Color(0xFFD95574)
    }
}

@Composable
private fun DeviceBadge(d: DeviceInfo, size: androidx.compose.ui.unit.Dp, icon: androidx.compose.ui.unit.Dp) {
    val (top, bottom) = deviceGradient(d)
    Box(Modifier.size(size).clip(CircleShape).background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(top, bottom))), contentAlignment = Alignment.Center) {
        Icon(deviceIcon(d), null, tint = Color.White, modifier = Modifier.size(icon))
    }
}

private fun deviceName(d: DeviceInfo) = d.model.ifBlank { listOf(d.platform, d.system).filter { it.isNotBlank() }.joinToString(" ").ifBlank { t("Secretgram 기기", "Secretgram device") } }

private fun appLine(d: DeviceInfo) = listOf(listOf(d.app, d.version).filter { it.isNotBlank() }.joinToString(" "), listOf(d.platform, d.system).filter { it.isNotBlank() }.joinToString(" "))
    .filter { it.isNotBlank() }.joinToString(", ").ifBlank { d.deviceId.take(10) + "…" }

private fun activeLine(d: DeviceInfo) = when {
    d.current -> t("온라인", "online")
    d.active <= 0 -> t("기기 정보 없음", "No details from this device")
    else -> Format.stamp(d.active)
}

private fun weeksMonths(days: Int) = when {
    days == 365 -> t("1년", "1 year")
    days > 30 -> (days / 30).let { t("${it}개월", if (it == 1) "1 month" else "$it months") }
    else -> (days / 7).let { t("${it}주", if (it == 1) "1 week" else "$it weeks") }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SessionsPage(model: AppModel, nav: TreeNav, state: UiState) {
    val scope = rememberCoroutineScope()
    val s by model.sessions.state.collectAsState()
    var sheet by remember { mutableStateOf<DeviceInfo?>(null) }
    var dialog by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state.devices) { model.sessions.load() }
    // Scan QR Code (qrCodeRow): our device link.
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(22.dp)).background(extra.card).padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(84.dp).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Devices, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(44.dp))
        }
        Text(
            t("새 기기(PC·다른 폰)에서 Secretgram을 열고 ‘이미 쓰는 기기가 있어요’를 누르면 QR이 나와요. 그 QR을 찍으세요.", "Open Secretgram on the new computer or phone and choose \"I already use Secretgram\". Scan the QR code it shows."),
            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
        )
        PillButton(t("QR 코드 찍기", "Scan QR Code"), { nav.push(Route.Scan(CodeKind.DEVICE_LINK)) }, icon = Icons.Rounded.QrCodeScanner)
    }
    val current = s.devices.firstOrNull { it.current }
    val others = s.devices.filter { !it.current }
    CardGroup(title = t("현재 세션", "Current session")) {
        current?.let { SessionCell(it) { sheet = it } } ?: Text("…", modifier = Modifier.padding(20.dp), color = extra.muted)
        if (others.isNotEmpty()) {
            RowDivider(20.dp)
            SettingsRow(t("다른 세션 모두 종료", "Terminate All Other Sessions"), titleColor = extra.danger, onClick = { dialog = "all" })
        }
    }
    if (others.isNotEmpty()) Caption(t("이 기기를 뺀 모든 기기에서 로그아웃해요.", "Logs out all devices except for this one."))
    if (others.isNotEmpty()) {
        CardGroup(title = t("활성 세션", "Active sessions")) {
            others.forEachIndexed { i, d ->
                if (i > 0) RowDivider(72.dp)
                SessionCell(d) { sheet = d }
            }
        }
        Caption(t("세션을 누르면 자세히 보고 종료할 수 있어요.", "Tap a session for details or to terminate it."))
    }
    CardGroup(title = t("오래된 세션 자동 종료", "Automatically terminate old sessions")) {
        ValueRow(t("이 기간 동안 쓰지 않으면", "If inactive for"), weeksMonths(s.ttlDays)) { dialog = "ttl" }
    }
    Caption(t("기기를 연결할 땐 두 기기에 같은 6자리 숫자가 나와야 해요. 누가 숫자를 불러 달라고 하면 사기예요.", "Linking always shows the same six digits on both devices. Anyone asking for them is a scammer."))
    when (dialog) {
        "ttl" -> {
            val choices = model.sessions.choices()
            RadioDialog(t("세션 자동 종료", "Sessions self-destruct"), choices.map(::weeksMonths), choices.indexOf(s.ttlDays), { dialog = null }) { i -> scope.launch { model.sessions.setTtl(choices[i]) } }
        }
        "all" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(t("세션 종료", "Terminate sessions")) },
            text = { Text(t("다른 세션을 모두 종료할까요?", "Are you sure you want to terminate all other sessions?")) },
            confirmButton = { TextButton(onClick = { dialog = null; scope.launch { model.sessions.terminateOthers()?.let { model.notice(t("다른 세션을 모두 종료했어요.", "All other sessions terminated.")) } } }) { Text(t("종료", "Terminate"), color = extra.danger, fontWeight = FontWeight.Medium) } },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text(t("취소", "Cancel")) } },
        )
    }
    sheet?.let { d ->
        var ask by remember(d) { mutableStateOf(false) }
        ModalBottomSheet(onDismissRequest = { sheet = null }, containerColor = MaterialTheme.colorScheme.surface) {
            SessionSheet(d, onTerminate = { ask = true })
        }
        if (ask) AlertDialog(
            onDismissRequest = { ask = false },
            title = { Text(t("세션 종료", "Terminate session")) },
            text = { Text(t("이 세션을 종료할까요?", "Are you sure you want to terminate this session?")) },
            confirmButton = { TextButton(onClick = { ask = false; sheet = null; scope.launch { model.sessions.terminate(d.deviceId) } }) { Text(t("종료", "Terminate"), color = extra.danger, fontWeight = FontWeight.Medium) } },
            dismissButton = { TextButton(onClick = { ask = false }) { Text(t("취소", "Cancel")) } },
        )
    }
}

/** SessionCell (type 1): 42 dp round icon at 16 dp, name 16 sp, details 14 sp (SessionCell.java:97-159). */
@Composable
private fun SessionCell(d: DeviceInfo, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        DeviceBadge(d, 42.dp, 24.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(deviceName(d), style = TgText.dialogName, modifier = Modifier.weight(1f, fill = false))
                if (!d.current && d.active > 0) { Spacer(Modifier.width(8.dp)); Text(Format.listTime(d.active), style = TgText.dialogTime, color = extra.muted) }
            }
            Text(appLine(d), style = TgText.settingsValue)
            Text(if (d.current) t("온라인", "online") else activeLine(d), style = TgText.settingsValue, color = if (d.current) MaterialTheme.colorScheme.primary else extra.muted)
        }
    }
}

/** SessionBottomSheet: 70 dp picture, name 20 sp, time 13 sp, Application, Terminate Session. */
@Composable
private fun SessionSheet(d: DeviceInfo, onTerminate: () -> Unit) {
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.padding(top = 16.dp)) { DeviceBadge(d, 70.dp, 40.dp) }
        Text(deviceName(d), fontSize = 20.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, modifier = Modifier.padding(start = 21.dp, end = 21.dp, top = 12.dp))
        Text(activeLine(d), fontSize = 13.sp, color = extra.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(start = 21.dp, end = 21.dp, top = 4.dp, bottom = 21.dp))
        SheetItem(Icons.Rounded.Devices, appLine(d), t("앱", "Application"))
        if (d.created > 0) SheetItem(Icons.Rounded.Schedule, Format.stamp(d.created), t("처음 연결", "First linked"))
        if (!d.current) {
            Spacer(Modifier.height(16.dp))
            Box(Modifier.padding(horizontal = 16.dp)) {
                androidx.compose.material3.Button(
                    onClick = onTerminate, modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(8.dp),
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = extra.danger),
                ) { Text(t("세션 종료", "Terminate Session"), fontWeight = FontWeight.Medium, color = Color.White) }
            }
        }
        Text(t("Secretgram은 IP 주소와 위치를 모아 두지 않아서 보여줄 수 없어요.", "Secretgram keeps no IP addresses or locations, so there are none to show."),
            style = TgText.settingsValue, color = extra.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
    }
}

@Composable
private fun SheetItem(icon: ImageVector, value: String, desc: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 21.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = extra.muted, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(24.dp))
        Column {
            Text(value, style = TgText.settingsTitle)
            Text(desc, style = TgText.settingsValue, color = extra.muted)
        }
    }
}

private fun autoLockLabel(s: Int) = when {
    s == 0 -> t("사용 안 함", "Disabled")
    s < 3600 -> t("${s / 60}분 후", if (s == 60) "in 1 minute" else "in ${s / 60} minutes")
    else -> t("${s / 3600}시간 후", if (s == 3600) "in 1 hour" else "in ${s / 3600} hours")
}

/** Passcode → Auto-lock (PasscodeActivity.java:341-385) + AutoLockInfo. Shown while app lock is on. */
@Composable
internal fun AutoLockCard(state: UiState) {
    if (state.features.none { it.key == "user.app_lock" && it.applied }) return
    val v by AutoLock.state.collectAsState()
    var open by remember { mutableStateOf(false) }
    CardGroup {
        ValueRow(t("자동 잠금", "Auto-lock"), autoLockLabel(v)) { open = true }
    }
    Caption(t("일정 시간 자리를 비우면 잠금을 다시 풀어야 해요.", "Require passcode if away for a time."))
    if (open) RadioDialog(t("자동 잠금", "Auto-lock"), AutoLock.CHOICES.map(::autoLockLabel), AutoLock.CHOICES.indexOf(v), { open = false }) { i -> AutoLock.set(AutoLock.CHOICES[i]) }
}
