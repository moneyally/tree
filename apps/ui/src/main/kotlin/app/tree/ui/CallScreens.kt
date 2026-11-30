package app.tree.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tree.shared.AppModel
import app.tree.shared.Calls
import app.tree.shared.UiState
import kotlinx.coroutines.launch
import uniffi.tree_ffi.CallInfo
import uniffi.tree_ffi.CallPicture
import uniffi.tree_ffi.Message

// Colours of the reference's call screens (fixed, the same by day and night).
// VoIpGradientLayout.java:98-111 (MotionBackgroundDrawable 4 colours).
private val BG_BLUE_VIOLET = listOf(0xB456D8L, 0x8148ECL, 0x20A4D7L, 0x3F8BEAL)
private val BG_GREEN = listOf(0x07A9ACL, 0x07BA63L, 0xA9CC66L, 0x5AB147L)
private val BG_ORANGE_RED = listOf(0xE86958L, 0xE7618FL, 0xDB904CL, 0xDE7238L)
private val END_RED = Color(0xFFF01D2C) // VoIPFragment.java:1292, AcceptDeclineView.java:111
private val ACCEPT_GREEN = Color(0xFF40C749) // AcceptDeclineView.java:108
private val DARK_LIGHT = Color.Black.copy(alpha = 0.14f) // VoIPBackgroundProvider.java:19 DARK_LIGHT_PERCENT
// GroupCallActivity: ThemeColors.java:772-812 (key_voipgroup_*).
private val VG_ACTION_BAR = Color(0xFF191F26)
private val VG_LIST = Color(0xFF222A33)
private val VG_NAME = Color.White
private val VG_LAST_SEEN = Color(0xFF858D94)
private val VG_LISTENING = Color(0xFF4DB8FF)
private val VG_SPEAKING = Color(0xFF77EE7D)
private val VG_MUTED_ICON = Color(0xFF7E868C)
private val VG_MUTED_BY_ADMIN = Color(0xFFFF7070)
private val VG_UNMUTE = Color(0xFF539EF8)
private val VG_MUTE = Color(0xFF77E55C)
private val VG_SOUND = Color(0x7D2C414D)
private val VG_LEAVE = Color(0x7DF75C5C)
private val VG_DISABLED = Color(0xFF1C2229)

/** "1:05" / "1:02:03" (LocaleController.formatShortDuration as the timer shows it). */
internal fun callTimer(seconds: Long): String {
    val h = seconds / 3600
    val m = seconds % 3600 / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** "1 min" / "1 h 3 min" (LocaleController.formatCallDuration). */
internal fun callDuration(seconds: Long): String = when {
    seconds < 60 -> t("${seconds}초", "$seconds sec")
    seconds < 3600 -> t("${seconds / 60}분", "${seconds / 60} min")
    else -> t("${seconds / 3600}시간 ${seconds % 3600 / 60}분", "${seconds / 3600} h ${seconds % 3600 / 60} min")
}

/** The status line under the name (VoIPFragment.updateViewState, 1786-1924). */
internal fun callStatus(c: CallInfo, now: Long): String = when (c.state) {
    "incoming" -> if (c.video) t("Secretgram 영상 통화", "Secretgram Video Call") else t("Secretgram 통화", "Secretgram Call") // VoipInCallBranding (name changed)
    "requesting" -> t("요청 중", "Requesting") // VoipRequesting
    "waiting" -> t("기다리는 중", "Waiting") // VoipWaiting
    "ringing" -> t("벨 울리는 중", "Ringing") // VoipRinging
    "exchanging_keys" -> t("암호화 키 교환 중", "Exchanging encryption keys") // VoipExchangingKeys
    "connecting" -> t("연결 중", "Connecting") // VoipConnecting
    "reconnecting" -> t("다시 연결 중", "Reconnecting") // VoipReconnecting
    "established" -> callTimer((now - (c.connectedAt ?: now)).coerceAtLeast(0))
    "busy" -> t("통화 중", "Line busy") // VoipBusy
    "failed" -> if (c.reason == "privacy" || c.reason == "disabled") t("통화할 수 없어요", "Call not available") else t("연결하지 못했어요", "Failed to connect") // VoipFailed
    else -> if (c.duration > 0u) callTimer(c.duration.toLong()) else t("통화 종료", "Call ended") // VoipCallEnded
}

@Composable
private fun Gradient(colors: List<Long>, modifier: Modifier) {
    val img = remember(colors) { motionGradient(colors, 0, 0, 0f) }
    Image(img, null, modifier, contentScale = ContentScale.FillBounds)
}

/** Pictures go through the platform (`rasterBitmap`): set by the screens. */
internal val LocalCallPlatform = staticCompositionLocalOf<TreePlatform?> { null }

@Composable
private fun PictureView(p: CallPicture, modifier: Modifier) {
    val platform = LocalCallPlatform.current ?: return
    val img = remember(p) { platform.rasterBitmap(rgbaRaster(p)) } ?: return
    Image(img, null, modifier, contentScale = ContentScale.Crop)
}

/** RGBA bytes to an ARGB raster. */
internal fun rgbaRaster(p: CallPicture): app.tree.shared.media.Raster {
    val w = p.width.toInt()
    val h = p.height.toInt()
    val px = IntArray(w * h) { i ->
        val o = i * 4
        (0xFF shl 24) or ((p.rgba[o].toInt() and 0xFF) shl 16) or ((p.rgba[o + 1].toInt() and 0xFF) shl 8) or (p.rgba[o + 2].toInt() and 0xFF)
    }
    return app.tree.shared.media.Raster(w, h, px)
}

/** One round button with its label below (VoIpSwitchLayout: 52 dp, label 11 sp). */
@Composable
private fun RoundButton(icon: ImageVector, label: String, selected: Boolean, bg: Color? = null, size: Int = 52, onClick: () -> Unit) {
    Column(Modifier.width(68.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(size.dp).clip(CircleShape).background(bg ?: if (selected) Color.White else DARK_LIGHT).clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, label, tint = if (bg == null && selected) Color.Black else Color.White, modifier = Modifier.size((size * 0.5f).dp)) }
        Spacer(Modifier.height(6.dp))
        Text(label, color = Color.White, fontSize = 11.sp, maxLines = 1, textAlign = TextAlign.Center)
    }
}

/**
 * The 1:1 call screen (VoIPFragment): gradient, the four emoji of the key,
 * photo, name, status; incoming: Decline / Accept; otherwise Speaker,
 * Video, Mute, End Call.
 */
@Composable
fun VoipScreen(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState) = CompositionLocalProvider(LocalCallPlatform provides platform) {
    val ui by model.calls.state.collectAsState()
    val scope = rememberCoroutineScope()
    val c = ui.call ?: run { LaunchedEffect(Unit) { nav.pop() }; return@CompositionLocalProvider }
    var emojiOpen by remember { mutableStateOf(model.calls.keyOpen) }
    val name = c.peerAccount?.let { a -> state.contacts.firstOrNull { it.account == a }?.name } ?: ui.title
    val peerCam = c.participants.firstOrNull()?.cam == true
    val remote = ui.pictures.values.firstOrNull()
    val colors = when (c.state) {
        "established" -> BG_GREEN
        "failed", "busy" -> BG_ORANGE_RED
        else -> BG_BLUE_VIOLET
    }
    Box(Modifier.fillMaxSize().background(Color(0xFF191F26))) {
        Gradient(colors, Modifier.matchParentSize())
        if (peerCam && remote != null) PictureView(remote, Modifier.matchParentSize())
        // VoIPFragment.java:910-914: 160 dp shadows over the picture.
        Box(Modifier.fillMaxWidth().height(160.dp).background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.3f), Color.Transparent))))
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Box(Modifier.fillMaxWidth().height(56.dp)) {
                IconButton(onClick = { nav.pop() }, Modifier.size(56.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, t("뒤로", "Back"), tint = Color.White) }
                // Emoji of the key (VoIPFragment.java:916-985: 25 dp, 6 dp apart, top 17 dp).
                if (ui.emoji.isNotEmpty() && c.state != "incoming" && !emojiOpen) {
                    Row(Modifier.align(Alignment.TopCenter).padding(top = 17.dp).clickable { emojiOpen = !emojiOpen }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ui.emoji.map(::qualifyEmoji).forEach { Text(it, fontSize = 20.sp, modifier = Modifier.size(25.dp), textAlign = TextAlign.Center) }
                    }
                }
            }
            if (emojiOpen) {
                // The photo moves away while the key is open (VoIPFragment.java:1693).
                Spacer(Modifier.height(320.dp))
            } else if (!(peerCam && remote != null)) {
                Spacer(Modifier.height(37.dp))
                // Photo 135 dp in its 204 dp frame at 93 dp (VoIPFragment.java:1021, 1054).
                Box(Modifier.fillMaxWidth().height(204.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(170.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)))
                    Avatar(name, c.peerAccount ?: c.group, 135.dp)
                }
                Spacer(Modifier.height(12.dp))
            } else Spacer(Modifier.weight(1f))
            val ended = c.state in Calls.ENDED
            // Name 28 sp white, 2 lines; "Call ended" once over (1899).
            Text(
                if (ended && c.state == "ended") t("통화 종료", "Call ended") else name,
                color = Color.White, fontSize = 28.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            )
            Spacer(Modifier.height(6.dp))
            Text(callStatus(c, ui.now), color = Color.White, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            val mutedPeer = c.participants.firstOrNull()?.let { !it.mic } == true && c.state == "established"
            if (mutedPeer) {
                Spacer(Modifier.height(12.dp))
                Text(t("${name}님의 마이크가 꺼져 있어요", "$name's microphone is off"), color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center, // VoipUserMicrophoneIsOff
                    modifier = Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = 0.2f)).padding(horizontal = 12.dp, vertical = 4.dp))
            }
            if (c.state == "failed" && (c.reason == "privacy" || c.reason == "disabled")) {
                Spacer(Modifier.height(12.dp))
                Text(t("${name}님은 전화를 받지 않아요.", "Sorry, $name doesn't accept calls."), color = Color.White, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)) // CallNotAvailable
            }
            Spacer(Modifier.weight(1f))
            if (c.state == "incoming") {
                // AcceptDeclineView: 186 dp, 60 dp buttons 46 dp from the sides.
                Row(Modifier.fillMaxWidth().height(186.dp).padding(horizontal = 46.dp - 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    RoundButton(Icons.Rounded.CallEnd, t("거절", "Decline"), false, END_RED, 60) { scope.launch { model.calls.decline() } } // DeclineCall
                    RoundButton(if (c.video) Icons.Rounded.Videocam else Icons.Rounded.Call, t("받기", "Accept"), false, ACCEPT_GREEN, 60) { scope.launch { model.calls.accept() } } // AcceptCall
                }
            } else if (ended) {
                // EndCloseLayout: "Close" in place of the buttons; rate the call (RateCallLayout).
                RateCall { stars -> scope.launch { model.calls.rate(stars) } }
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 36.dp)) {
                    if (!c.outgoing || c.state == "busy") Spacer(Modifier.weight(1f)) else
                        Button(onClick = { scope.launch { model.calls.dismiss(); model.calls.start(c.group, c.video) } }, colors = ButtonDefaults.buttonColors(containerColor = ACCEPT_GREEN), modifier = Modifier.weight(1f).height(52.dp)) { Text(t("다시 걸기", "Retry")) } // RetryCall
                    Spacer(Modifier.width(12.dp))
                    Button(onClick = { scope.launch { model.calls.dismiss(); nav.pop() } }, colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.25f)), modifier = Modifier.weight(1f).height(52.dp)) { Text(t("닫기", "Close"), color = Color.White) } // Close
                }
            } else {
                // VoIPButtonsLayout: four 68 dp slots (52 dp buttons).
                Row(Modifier.fillMaxWidth().padding(bottom = 24.dp, top = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    if (c.cam) RoundButton(Icons.Rounded.Cameraswitch, t("전환", "Flip"), false) { model.calls.devices.flipCamera() } // VoipFlip
                    else RoundButton(Icons.AutoMirrored.Rounded.VolumeUp, t("스피커", "Speaker"), ui.speaker) { model.calls.toggleSpeaker() } // VoipSpeaker
                    RoundButton(if (c.cam) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff, if (c.cam) t("영상 끄기", "Stop Video") else t("영상 켜기", "Start Video"), !c.cam) { // selected while the camera is off (VoIPFragment.setVideoAction 2714-2761) // VoipStartVideo / VoipStopVideo
                        scope.launch { model.calls.setMedia(c.mic, !c.cam) }
                    }
                    RoundButton(if (c.mic) Icons.Rounded.Mic else Icons.Rounded.MicOff, if (c.mic) t("음소거", "Mute") else t("음소거 해제", "Unmute"), !c.mic) { // VoipMute / VoipUnmute
                        scope.launch { model.calls.setMedia(!c.mic, c.cam) }
                    }
                    RoundButton(Icons.Rounded.CallEnd, t("통화 종료", "End Call"), false, END_RED) { scope.launch { model.calls.hangup() } } // VoipEndCall2
                }
            }
        }
        // Own camera preview (VoIPFloatingLayout), top right.
        ui.ownPicture?.takeIf { c.cam && !emojiOpen }?.let { PictureView(it, Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 72.dp, end = 16.dp).size(width = 100.dp, height = 140.dp).clip(RoundedCornerShape(6.dp))) }
        if (emojiOpen) EmojiKeyPanel(ui.emoji, name) { emojiOpen = false }
    }
}

/**
 * The opened key (VoIPFragment.java:940-985, 1700-1711): the emoji 1.72×
 * larger, "This call is end to end encrypted" and the comparison hint.
 */
@Composable
private fun BoxScope.EmojiKeyPanel(emoji: List<String>, name: String, onHide: () -> Unit) {
    Box(Modifier.matchParentSize().clickable(onClick = onHide))
    Column(
        Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 118.dp).width(304.dp).clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = 0.25f))
            .padding(start = 18.dp, end = 18.dp, top = 24.dp, bottom = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { emoji.map(::qualifyEmoji).forEach { Text(it, fontSize = 34.sp) } }
        Spacer(Modifier.height(20.dp))
        Text(t("이 통화는 끝단 암호화돼요", "This call is end to end encrypted"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center) // VoipCallEncryptionEndToEnd
        Spacer(Modifier.height(8.dp))
        Text(t("${name}님 화면의 이모지가 같다면 이 통화는 100% 안전해요.", "If emoji on $name's screen are the same, this call is 100% secure."), color = Color.White, fontSize = 15.sp, textAlign = TextAlign.Center) // CallEmojiKeyTooltip
        Spacer(Modifier.height(16.dp))
        Text(t("이모지 숨기기", "Hide Emoji"), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, // VoipHideEmoji
            modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.2f)).clickable(onClick = onHide).padding(horizontal = 16.dp, vertical = 6.dp))
    }
}

/** RateCallLayout: "Rate this call", five stars (VoIPFeedbackActivity). Kept on this device only (the reference sends it to its servers). */
@Composable
private fun RateCall(onRate: (Int) -> Unit) {
    var stars by remember { mutableStateOf(0) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(t("통화 평가", "Rate this call"), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium) // VoipRateCallTitle
        Text(t("통화 품질을 평가해 주세요.", "Please rate the quality of this call."), color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp) // VoipRateCallDescription
        Row(Modifier.padding(top = 10.dp)) {
            for (i in 1..5) Icon(if (i <= stars) Icons.Rounded.Star else Icons.Rounded.StarBorder, null, tint = Color.White, modifier = Modifier.size(40.dp).clickable { stars = i; onRate(i) })
        }
    }
}

// --- call log (CallLogActivity) ---

/**
 * The call log: rows of calls with one person (arrow: outgoing / incoming,
 * red when missed; "(n)" when grouped), call back on the right; long press
 * selects, delete with "Delete for everyone".
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CallLogScreen(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState, inTab: Boolean) {
    val ui by model.calls.state.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { model.calls.loadLog(); model.loadContacts() }
    var selected by remember { mutableStateOf(setOf<Int>()) }
    var deleting by remember { mutableStateOf<List<Int>?>(null) }
    var menu by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    val linkGroup = ui.linkGroup
    if (ui.link != null && linkGroup != null && nav.top != Route.GroupCall) CallLinkSheet(model, platform, nav, linkGroup, ui.link ?: "") { model.calls.clearLink() }
    Column(Modifier.fillMaxSize().then(if (inTab) Modifier else Modifier.statusBarsPadding())) {
        val title = if (selected.isEmpty()) t("통화", "Calls") else "${selected.size}"
        val actions: @Composable RowScope.() -> Unit = {
            if (selected.isNotEmpty()) IconButton(onClick = { deleting = selected.toList() }) { Icon(Icons.Rounded.Delete, t("삭제", "Delete")) }
            else Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, t("더 보기", "More options")) }
                DropdownMenu(menu, { menu = false }) {
                    if (ui.log.isNotEmpty()) DropdownMenuItem({ Text(t("모든 통화 기록 삭제", "Delete all calls")) }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, onClick = { menu = false; deleting = ui.log.indices.toList() }) // DeleteAllCalls
                    DropdownMenuItem({ Text(if (ui.showTab) t("통화 탭 숨기기", "Hide Call Tab") else t("통화 탭 보이기", "Show Calls Tab")) }, leadingIcon = { Icon(Icons.Rounded.Tab, null) }, // HideCallTab / GroupCallShowInMainTabs
                        onClick = { menu = false; model.calls.setShowTab(!ui.showTab); if (ui.showTab && nav.tab == Tab.CALLS) nav.tab = Tab.CHATS })
                }
            }
        }
        if (inTab) BigHeader(title, actions) else BackHeader(title, { if (selected.isNotEmpty()) selected = emptySet() else nav.pop() }, actions)
        if (inTab && !ui.hintSeen) {
            // hideCallTabsHintView (CallLogActivity.java:1046-1051): "Tap here to hide **Calls** tab".
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xE6262A2E))
                    .clickable { model.calls.hintSeen(); model.calls.setShowTab(false); nav.tab = Tab.CHATS }.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    androidx.compose.ui.text.buildAnnotatedString {
                        append(t("여기를 누르면 ", "Tap here to hide "))
                        pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Medium)); append(t("통화", "Calls")); pop()
                        append(t(" 탭을 숨겨요", " tab"))
                    },
                    color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f),
                )
                Icon(Icons.Rounded.Close, t("닫기", "Close"), tint = Color.White, modifier = Modifier.size(20.dp).clickable { model.calls.hintSeen() })
            }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 120.dp)) {
            // The top panel's "Create New Call" (CallLogActivity: GroupCallCreate2).
            item {
                Row(Modifier.fillMaxWidth().clickable { creating = true }.height(48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AddIcCall, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(30.dp))
                    Text(t("새 통화 만들기", "Create New Call"), color = MaterialTheme.colorScheme.primary, fontSize = 16.sp)
                }
            }
            if (ui.log.isEmpty()) item {
                // Empty view (CallLogActivity.java:190-216): 110 dp picture, 20 sp, 14 sp.
                Column(Modifier.fillMaxWidth().padding(top = 80.dp, start = 17.dp, end = 17.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.Call, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(110.dp).padding(18.dp))
                    Text(t("첫 통화를 걸어 보세요", "Make your first call"), fontSize = 20.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center) // MakeYourFirstCall
                    Spacer(Modifier.height(10.dp))
                    Text(t("친구와 끝단 암호화 통화를 할 수 있어요.\n그룹 통화는 최대 ${Calls.MAX_PARTICIPANTS}명까지예요.", "You can make end-to-end encrypted calls\nwith up to ${Calls.MAX_PARTICIPANTS} friends at once"), // MakeYourFirstCallHint (our mesh limit)
                        fontSize = 14.sp, color = extra.muted, textAlign = TextAlign.Center, lineHeight = 18.sp)
                }
            }
            items(ui.log.size) { i ->
                val r = ui.log[i]
                val name = r.account?.let { a -> state.contacts.firstOrNull { it.account == a }?.name } ?: state.chats.firstOrNull { it.id == r.group }?.title ?: "?"
                val last = r.calls.first()
                val red = MaterialTheme.colorScheme.error
                Row(
                    Modifier.fillMaxWidth().background(if (i in selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f) else Color.Transparent)
                        .combinedClickable(onClick = { if (selected.isNotEmpty()) selected = if (i in selected) selected - i else selected + i else nav.push(Route.Chat(r.group)) }, onLongClick = { selected = selected + i })
                        .height(64.dp).padding(start = 12.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Avatar(name, r.account ?: r.group, 46.dp)
                    Spacer(Modifier.width(13.dp))
                    Column(Modifier.weight(1f)) {
                        Text(name, style = TgText.dialogName, color = if (r.missed && !r.outgoing) red else MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // mini_call_out / mini_call_in, red when missed (CallLogActivity.java:536-567).
                            Icon(if (r.outgoing) Icons.AutoMirrored.Rounded.CallMade else Icons.AutoMirrored.Rounded.CallReceived, null, tint = if (r.missed) red else Color(0xFF4CB54B), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            val count = if (r.calls.size > 1) "(${r.calls.size}) " else ""
                            Text(count + Format.stamp(last.at), style = TgText.settingsValue, color = extra.muted, maxLines = 1)
                        }
                    }
                    IconButton(onClick = { scope.launch { model.calls.start(r.group, r.video); nav.push(Route.Call) } }, Modifier.size(48.dp)) {
                        Icon(if (r.video) Icons.Rounded.Videocam else Icons.Rounded.Call, t("전화", "Call"), tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
    deleting?.let { rows ->
        var forAll by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(if (rows.size == ui.log.size && rows.size > 1) t("모든 통화 기록 삭제", "Delete all calls") else t("통화 기록 삭제", "Delete calls")) }, // DeleteAllCalls / DeleteCalls
            text = {
                Column {
                    Text(if (rows.size == ui.log.size && rows.size > 1) t("최근 통화를 모두 삭제할까요?", "Do you want to delete all recent calls?") else t("선택한 통화를 최근 기록에서 삭제할까요?", "Do you want to delete selected calls from recent?")) // DeleteAllCallsText / DeleteSelectedCallsText
                    Row(Modifier.clickable { forAll = !forAll }.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(forAll, { forAll = it })
                        Text(t("모두에게서 삭제", "Delete for everyone")) // DeleteCallsForEveryone
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val items = rows.flatMap { ui.log[it].calls.map { c -> c.group to c.msg } }
                    deleting = null; selected = emptySet()
                    scope.launch { model.calls.deleteCalls(items, forAll) }
                }) { Text(t("삭제", "Delete"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(t("취소", "Cancel")) } },
        )
    }
    if (creating) {
        // "Create New Call": a group call in one of the groups.
        val groups = state.chats.filter { it.peer == null && !it.channel && it.others > 0 }
        AlertDialog(
            onDismissRequest = { creating = false },
            title = { Text(t("새 통화 만들기", "Create New Call")) },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    if (groups.isEmpty()) item { Text(t("그룹이 없어요.", "No groups yet.")) }
                    items(groups, key = { it.id }) { g ->
                        Row(Modifier.fillMaxWidth().clickable { creating = false; scope.launch { model.calls.createLink(g.id) } }.height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(g.title, g.id, 40.dp); Spacer(Modifier.width(12.dp)); Text(g.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { creating = false }) { Text(t("취소", "Cancel")) } },
        )
    }
}

// --- group call (GroupCallActivity) ---

/**
 * The group call ("voice chat") screen: dark sheet, title and participant
 * count, the key's emoji, participants (speaking / listening / this is you
 * / wants to speak, muted by admin), "Invite Members"; bottom: camera /
 * screen, the big mute button, leave.
 */
@Composable
fun GroupCallScreen(model: AppModel, platform: TreePlatform, nav: TreeNav, state: UiState) = CompositionLocalProvider(LocalCallPlatform provides platform) {
    val ui by model.calls.state.collectAsState()
    val scope = rememberCoroutineScope()
    val c = ui.call ?: run { LaunchedEffect(Unit) { nav.pop() }; return@CompositionLocalProvider }
    val chat = state.chats.firstOrNull { it.id == c.group }
    val me = remember { mutableStateOf("") }
    LaunchedEffect(Unit) { me.value = model.calls.myMemberId() }
    val names = remember(c.group) { mutableStateMapOf<String, String>() }
    var admin by remember { mutableStateOf(false) }
    LaunchedEffect(c.group, c.participants.size) {
        val ms = model.calls.groupMembers(c.group)
        ms.forEach { m -> m.name?.let { names[m.id] = it } }
        admin = ms.any { it.id == me.value && it.admin }
    }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var linkSheet by remember { mutableStateOf(false) }
    if (linkSheet) CallLinkSheet(model, platform, nav, c.group, ui.link ?: "") { linkSheet = false; model.calls.clearLink() }
    if (recording) AlertDialog(
        onDismissRequest = { recording = false },
        title = { Text(t("녹음 시작", "Start recording")) }, // VoipGroupStartRecordingTitle
        text = { Text(t("이 대화를 녹음해 이 기기에 소리 파일로 저장할까요?\n\n다른 참가자들에게 녹음 중임이 보여요.", "Do you want to start recording this chat and save the result into an audio file on this device?\n\nOther members will see that the chat is being recorded.")) }, // VoipGroupStartRecordingText (on this device)
        confirmButton = { TextButton(onClick = { recording = false; scope.launch { model.calls.setRecording(true) } }) { Text(t("시작", "Start")) } },
        dismissButton = { TextButton(onClick = { recording = false }) { Text(t("취소", "Cancel")) } },
    )
    val ended = c.state in Calls.ENDED
    Column(Modifier.fillMaxSize().background(VG_ACTION_BAR).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { nav.pop() }) { Icon(Icons.Rounded.KeyboardArrowDown, t("최소화", "Minimize"), tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text(chat?.title ?: t("음성 채팅", "Voice Chat"), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) // VoipGroupVoiceChat
                val n = c.participants.size + 1
                Text(if (ended) t("통화 종료", "Call ended") else t("참가자 ${n}명", if (n == 1) "1 participant" else "$n participants"), color = VG_LAST_SEEN, fontSize = 13.sp)
            }
            // The key's emoji (conference calls: ConferenceEncrypted).
            Row(Modifier.clickable { info = true }.padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) { ui.emoji.map(::qualifyEmoji).forEach { Text(it, fontSize = 16.sp) } }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, t("더 보기", "More options"), tint = Color.White) }
                DropdownMenu(menu, { menu = false }) {
                    if (admin) {
                        // VoipGroupAllCanSpeak / VoipGroupOnlyAdminsCanSpeak.
                        DropdownMenuItem({ Text(if (c.mutedNew) t("새 참가자도 말할 수 있게", "New participants can speak") else t("새 참가자는 음소거", "New participants are muted")) }, leadingIcon = { Icon(Icons.Rounded.MicOff, null) }, onClick = { menu = false; scope.launch { model.calls.setMutedNew(!c.mutedNew) } })
                    }
                    // VoipGroupRecordCall / VoipGroupStopRecordCall: recorded on this device only.
                    DropdownMenuItem({ Text(if (c.rec) t("녹음 끝내기", "Stop recording") else t("녹음 시작", "Start recording")) }, leadingIcon = { Icon(Icons.Rounded.FiberManualRecord, null) }, onClick = { menu = false; if (c.rec) scope.launch { model.calls.setRecording(false) } else recording = true })
                    if (admin) DropdownMenuItem({ Text(t("초대 링크 공유", "Share invite link")) }, leadingIcon = { Icon(Icons.Rounded.Link, null) }, onClick = { menu = false; scope.launch { model.calls.createLink(c.group)?.let { linkSheet = true } } }) // VoipGroupShareInviteLink
                    if (admin) DropdownMenuItem({ Text(t("음성 채팅 끝내기", "End voice chat"), color = MaterialTheme.colorScheme.error) }, leadingIcon = { Icon(Icons.Rounded.CallEnd, null) }, onClick = { menu = false; scope.launch { model.calls.hangup(true); model.calls.dismiss(); nav.pop() } }) // VoipGroupEndChat
                }
            }
        }
        if (c.rec || c.participants.any { it.rec }) {
            // VoipGroupRecording.
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFFFF4D4D)))
                Spacer(Modifier.width(8.dp))
                Text(t("음성 채팅을 녹음하고 있어요", "Voice chat is being recorded"), color = VG_LAST_SEEN, fontSize = 13.sp)
            }
        }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 14.dp).clip(RoundedCornerShape(12.dp)).background(VG_LIST)) {
            item {
                // Invite Members (GroupCallInvitedCell / VoipGroupInviteMember).
                Row(Modifier.fillMaxWidth().clickable { nav.push(Route.ChatInfo(c.group)) }.height(48.dp).padding(start = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.PersonAdd, null, tint = VG_LAST_SEEN)
                    Spacer(Modifier.width(30.dp))
                    Text(t("멤버 초대", "Invite Members"), color = VG_LAST_SEEN, fontSize = 16.sp)
                }
            }
            item { ParticipantRow(state.name, state.account, t("나", "this is you"), VG_LISTENING, mic = c.mic, mutedByAdmin = c.mutedByAdmin, hand = c.hand, video = ui.ownPicture?.takeIf { c.cam }) {} } // ThisIsYou
            items(c.participants, key = { it.member }) { p ->
                val status = when {
                    p.hand -> t("말하고 싶어 해요", "wants to speak") to VG_LISTENING // WantsToSpeak
                    p.mic -> t("말하는 중", "speaking") to VG_SPEAKING // Speaking
                    else -> t("듣는 중", "listening") to VG_LISTENING // Listening
                }
                Box {
                    ParticipantRow(names[p.member] ?: p.member.take(8), p.member, status.first, status.second, p.mic, p.mutedByAdmin, p.hand, ui.pictures[p.member]?.takeIf { p.cam || p.screen }) { menuFor = p.member }
                    DropdownMenu(menuFor == p.member, { menuFor = null }) {
                        if (admin) {
                            if (p.mutedByAdmin) DropdownMenuItem({ Text(t("말하기 허용", "Allow to speak")) }, leadingIcon = { Icon(Icons.Rounded.Mic, null) }, onClick = { menuFor = null; scope.launch { model.calls.mute(p.member, false) } }) // VoipGroupAllowToSpeak
                            else DropdownMenuItem({ Text(t("음소거", "Mute")) }, leadingIcon = { Icon(Icons.Rounded.MicOff, null) }, onClick = { menuFor = null; scope.launch { model.calls.mute(p.member, true) } }) // VoipGroupMute
                        }
                        DropdownMenuItem({ Text(t("프로필 열기", "Open Profile")) }, leadingIcon = { Icon(Icons.Rounded.Person, null) }, onClick = { menuFor = null; nav.push(Route.ChatInfo(c.group)) }) // VoipGroupOpenProfile
                    }
                }
            }
        }
        // Bottom: 50 dp side buttons, the big mute button (GroupCallActivity.java:4357-4515).
        Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SideButton(if (c.cam) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff, t("카메라", "Camera"), if (c.cam) VG_UNMUTE.copy(alpha = 0.5f) else VG_SOUND) { scope.launch { model.calls.setMedia(c.mic, !c.cam, c.screen) } } // VoipCamera
                    SideButton(Icons.Rounded.ScreenShare, if (c.screen) t("공유 중지", "Stop sharing") else t("화면 공유", "Share screen"), if (c.screen) VG_UNMUTE.copy(alpha = 0.5f) else VG_SOUND) { scope.launch { model.calls.setMedia(c.mic, c.cam, !c.screen) } } // VoipChatStartScreenCapture
                }
            }
            val (bigColor, bigLabel) = when {
                ended -> VG_DISABLED to t("종료됨", "Ended")
                c.mutedByAdmin && c.hand -> VG_DISABLED to t("기다리는 중...", "Wait...") // VoipMutedTapedForSpeakShort
                c.mutedByAdmin -> Color(0xFF57A4FE) to t("음소거됨", "Muted") // VoipMutedByAdminShort
                c.mic -> VG_MUTE to t("말하는 중", "You're Live") // VoipTapToMuteShort
                else -> VG_UNMUTE to t("음소거 해제", "Unmute") // VoipGroupUnmuteShort
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(110.dp).clip(CircleShape).background(bigColor).clickable(enabled = !ended) {
                        scope.launch { if (c.mutedByAdmin) model.calls.raiseHand(!c.hand) else model.calls.setMedia(!c.mic, c.cam, c.screen) }
                    },
                    contentAlignment = Alignment.Center,
                ) { Icon(if (c.mic) Icons.Rounded.Mic else if (c.mutedByAdmin) Icons.Rounded.PanTool else Icons.Rounded.MicOff, bigLabel, tint = Color.White, modifier = Modifier.size(48.dp)) }
                Spacer(Modifier.height(8.dp))
                Text(bigLabel, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                if (c.mutedByAdmin && !c.hand) Text(t("말하고 싶으면 누르세요", "tap if you want to speak"), color = VG_LAST_SEEN, fontSize = 12.sp) // VoipMutedTapForSpeak
            }
            SideButton(Icons.Rounded.CallEnd, t("나가기", "Leave"), VG_LEAVE) { if (ended) scope.launch { model.calls.dismiss(); nav.pop() } else leaving = true } // VoipGroupLeave
        }
    }
    if (leaving) {
        var endAll by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Text(t("음성 채팅 나가기", "Leave voice chat")) }, // VoipGroupLeaveAlertTitle
            text = {
                Column {
                    Text(t("이 음성 채팅에서 나갈까요?", "Do you want to leave this voice chat?")) // VoipGroupLeaveAlertText
                    Row(Modifier.clickable { endAll = !endAll }.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(endAll, { endAll = it }); Text(t("음성 채팅 끝내기", "End voice chat")) // VoipGroupLeaveAlertEndChat
                    }
                }
            },
            confirmButton = { TextButton(onClick = { leaving = false; scope.launch { model.calls.hangup(endAll); model.calls.dismiss(); nav.pop() } }) { Text(t("나가기", "Leave"), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { leaving = false }) { Text(t("취소", "Cancel")) } },
        )
    }
    if (info) AlertDialog(
        onDismissRequest = { info = false },
        title = { Row { ui.emoji.map(::qualifyEmoji).forEach { Text(it, fontSize = 28.sp) } } },
        text = {
            Column {
                Text(t("끝단 암호화", "End-to-End Encrypted"), fontWeight = FontWeight.Medium) // ConferenceEncrypted
                Spacer(Modifier.height(6.dp))
                Text(t("이 네 개의 이모지는 통화의 암호화 키예요. 모든 참가자에게 같아야 하고, 누가 들어오거나 나가면 바뀌어요.", "These four emojis represent the call's encryption key. They must match for all participants and change when someone joins or leaves.")) // ConferenceEncryptedInfo
            }
        },
        confirmButton = { TextButton(onClick = { info = false }) { Text(t("닫기", "Close")) } },
    )
}

@Composable
private fun SideButton(icon: ImageVector, label: String, bg: Color, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(64.dp)) {
        Box(Modifier.size(50.dp).clip(CircleShape).background(bg).clickable(onClick = onClick), contentAlignment = Alignment.Center) { Icon(icon, label, tint = Color.White) }
        Spacer(Modifier.height(6.dp))
        Text(label, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/** GroupCallUserCell: 58 dp, 46 dp photo at 11 dp, name 16, status 15, mic on the right. */
@Composable
private fun ParticipantRow(name: String, seed: String, status: String, statusColor: Color, mic: Boolean, mutedByAdmin: Boolean, hand: Boolean, video: CallPicture?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).height(58.dp).padding(start = 11.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (video != null) PictureView(video, Modifier.size(46.dp).clip(CircleShape)) else Avatar(name, seed, 46.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = VG_NAME, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(status, color = statusColor, fontSize = 15.sp, maxLines = 1)
        }
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Icon(
                if (hand) Icons.Rounded.PanTool else if (mic) Icons.Rounded.Mic else Icons.Rounded.MicOff, null,
                tint = if (mutedByAdmin) VG_MUTED_BY_ADMIN else if (mic) VG_SPEAKING else VG_MUTED_ICON,
            )
        }
    }
}

/** The bar on top of a chat with a running group call (FragmentContextView): title, count, Join. */
@Composable
fun GroupCallBarView(model: AppModel, nav: TreeNav, group: String) {
    val ui by model.calls.state.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(group) { model.calls.loadGroupCall(group) }
    val bar = ui.groupCalls[group] ?: return
    if (ui.call?.id == bar.id && ui.call?.state !in Calls.ENDED) return
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).height(48.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(t("음성 채팅", "Voice Chat"), fontWeight = FontWeight.Medium, fontSize = 15.sp) // VoipGroupVoiceChat
            Text(t("참가자 ${bar.participants.size}명", "${bar.participants.size} participants"), fontSize = 13.sp, color = extra.muted)
        }
        Button(onClick = { scope.launch { model.calls.join(group, false)?.let { nav.push(Route.GroupCall) } } }, shape = RoundedCornerShape(16.dp), contentPadding = PaddingValues(horizontal = 14.dp)) {
            Text(t("참여", "Join")) // VoipChatJoin
        }
    }
}

/** A 1:1 call line in the chat (ChatMessageCell, MessageObject.java:5785-5823). */
@Composable
fun CallLineView(m: Message, outgoing: Boolean, onCall: (Boolean) -> Unit) {
    val line = parseCallLine(m.text) ?: return
    val red = MaterialTheme.colorScheme.error
    val title = callLineTitle(line, outgoing)
    Row(
        Modifier.padding(horizontal = 8.dp, vertical = 2.dp).clip(RoundedCornerShape(17.dp)).background(if (outgoing) extra.bubbleMine else extra.bubbleTheirs).padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val missed = line.reason == "missed" || line.reason == "busy"
                Icon(if (outgoing) Icons.AutoMirrored.Rounded.CallMade else Icons.AutoMirrored.Rounded.CallReceived, null, tint = if (missed) red else Color(0xFF4CB54B), modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(Format.clock(m.receivedAt) + if (line.duration > 0) ", " + callDuration(line.duration) else "", fontSize = 13.sp, color = extra.muted)
            }
        }
        Spacer(Modifier.width(12.dp))
        IconButton(onClick = { onCall(line.video) }) { Icon(if (line.video) Icons.Rounded.Videocam else Icons.Rounded.Call, t("다시 걸기", "Call back"), tint = MaterialTheme.colorScheme.primary) }
    }
}

internal data class CallLineUi(val call: String, val video: Boolean, val conf: Boolean, val reason: String, val duration: Long)

/** The call line's JSON (`calls.rs` `CallLine`: c, v, conf, r, d). */
internal fun parseCallLine(json: String?): CallLineUi? {
    if (json == null) return null
    fun str(k: String) = Regex("\"$k\"\\s*:\\s*\"([^\"]*)\"").find(json)?.groupValues?.get(1)
    fun bool(k: String) = Regex("\"$k\"\\s*:\\s*(true|false)").find(json)?.groupValues?.get(1) == "true"
    fun num(k: String) = Regex("\"$k\"\\s*:\\s*(\\d+)").find(json)?.groupValues?.get(1)?.toLong() ?: 0
    return CallLineUi(str("c") ?: return null, bool("v"), bool("conf"), str("r") ?: "", num("d"))
}

/** The reference's words for a call line. */
internal fun callLineTitle(l: CallLineUi, outgoing: Boolean): String = when {
    outgoing && l.reason == "missed" -> if (l.video) t("취소된 영상 통화", "Cancelled Video Call") else t("취소된 통화", "Cancelled Call")
    outgoing -> if (l.video) t("발신 영상 통화", "Outgoing Video Call") else t("발신 통화", "Outgoing Call")
    l.reason == "missed" -> if (l.video) t("부재중 영상 통화", "Missed Video Call") else t("부재중 통화", "Missed Call")
    l.reason == "busy" -> if (l.video) t("거절한 영상 통화", "Declined Video Call") else t("거절한 통화", "Declined Call")
    else -> if (l.video) t("수신 영상 통화", "Incoming Video Call") else t("수신 통화", "Incoming Call")
}

/** A group call's service line: "X started a voice chat" / "X ended the voice chat (5 min)". */
internal fun groupCallLine(l: CallLineUi, who: String, mine: Boolean): String = when {
    l.reason == "start" && mine -> t("음성 채팅을 시작했습니다", "You started a voice chat") // ActionGroupCallStartedByYou
    l.reason == "start" -> t("${who}님이 음성 채팅을 시작했습니다", "$who started a voice chat") // ActionGroupCallStarted
    mine -> t("음성 채팅을 끝냈습니다 (${callDuration(l.duration)})", "You ended the voice chat (${callDuration(l.duration)})") // ActionGroupCallEndedByYou
    else -> t("${who}님이 음성 채팅을 끝냈습니다 (${callDuration(l.duration)})", "$who ended the voice chat (${callDuration(l.duration)})") // ActionGroupCallEndedBy
}


/**
 * The call link sheet (CreateGroupCallSheet / CallLogActivity
 * `GroupCallCreatedLink*`): title, text, the link, Copy, Share, QR code,
 * "or" and "Open Call". The link is an invite link of the chat: whoever
 * uses it joins the chat's MLS group first, so the call stays end-to-end.
 */
@Composable
fun CallLinkSheet(model: AppModel, platform: TreePlatform, nav: TreeNav, group: String, link: String, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var qr by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        icon = { Box(Modifier.size(80.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Link, null, tint = Color.White, modifier = Modifier.size(40.dp)) } },
        title = { Text(t("통화 링크", "Call Link"), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }, // GroupCallCreatedLinkTitle
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(t("아래 링크로 누구나 이 대화에 들어와 통화에 참여할 수 있어요. 들어오면 대화의 끝단 암호화에 함께해요.", "Anyone on Secretgram can join your call by following the link below. They join the chat first, so the call stays end-to-end encrypted."), textAlign = TextAlign.Center) // GroupCallCreatedLinkText (+ our E2E note)
                Spacer(Modifier.height(12.dp))
                Text(link, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(10.dp))
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { platform.copy(link); model.notice(t("링크를 복사했어요", "Link copied")) }) { Text(t("복사", "Copy")) } // GroupCallCreatedLinkCopy, LinkCopied
                    OutlinedButton(onClick = { qr = !qr }) { Text(t("QR 코드", "QR Code")) } // GetQRCode
                }
                if (qr) app.tree.shared.qr.QrCode.encode(link)?.let { m -> Spacer(Modifier.height(10.dp)); QrView(m, 200.dp) }
                Spacer(Modifier.height(10.dp))
                Text(t("또는", "or"), color = extra.muted) // GroupCallCreatedLinkJoinOr
                TextButton(onClick = { onClose(); scope.launch { if (model.calls.start(group, false) != null) nav.push(Route.GroupCall) } }) {
                    Text(t("먼저 통화에 들어가 사람을 추가하세요. 통화 열기 >", "Be the first to join the call and add people from there. Open Call >"), textAlign = TextAlign.Center) // GroupCallCreatedLinkJoinText
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(t("닫기", "Close")) } },
    )
}
