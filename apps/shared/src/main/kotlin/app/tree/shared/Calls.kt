package app.tree.shared

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import uniffi.tree_ffi.CallEngine
import uniffi.tree_ffi.CallInfo
import uniffi.tree_ffi.CallLogRowInfo
import uniffi.tree_ffi.CallMediaEvent
import uniffi.tree_ffi.CallPicture
import uniffi.tree_ffi.GroupCallBar
import uniffi.tree_ffi.TreeEvent

/**
 * Microphone, speaker, camera and screen of the platform. The default is a
 * fake device (silence in, nothing out, the test-pattern camera): headless
 * tests and machines without audio still run calls end to end.
 */
interface CallDevices {
    /** Starts capture; `onFrame` gets 960 samples (20 ms, 48 kHz mono) at a time. */
    fun startAudio(onFrame: (ShortArray) -> Unit): Boolean = false
    fun stopAudio() {}
    /** Plays 20 ms of the call (mixed). `speaker`: loudspeaker instead of earpiece (phones). */
    fun play(pcm: ShortArray, speaker: Boolean) {}
    val hasCamera: Boolean get() = false
    /** A camera frame (RGBA), or null: the fake camera's test pattern is used. */
    fun cameraFrame(): CallPicture? = null
    /** A frame of the screen for screen sharing, or null if not possible. */
    fun screenFrame(): CallPicture? = null
    /** "Flip": front / back camera (phones). */
    fun flipCamera() {}
    /** Whether the platform switches between earpiece and loudspeaker. */
    val hasEarpiece: Boolean get() = false
}

/** What the call screens show. */
data class CallUi(
    val call: CallInfo? = null,
    /** The other person (1:1) or the chat (group call). */
    val title: String = "",
    val emoji: List<String> = emptyList(),
    val speaker: Boolean = false,
    /** Newest picture per member (hex) and this device's own preview. */
    val pictures: Map<String, CallPicture> = emptyMap(),
    val ownPicture: CallPicture? = null,
    val log: List<CallLogRowInfo> = emptyList(),
    /** Running group calls by chat (the bar in the chat). */
    val groupCalls: Map<String, GroupCallBar> = emptyMap(),
    /** The Calls tab replaces Settings (`showCallsTab`, MainTabsActivity.java:1111). */
    val showTab: Boolean = false,
    /** "Tap here to hide Calls tab" was seen (CallLogActivity hideCallTabsHintView). */
    val hintSeen: Boolean = false,
    /** The call link of the chat the "Create New Call" sheet made. */
    val link: String? = null,
    val linkGroup: String? = null,
    /** Seconds since connected, for the timer. */
    val now: Long = 0,
)

/**
 * Calls: the engine's state machine (`TreeSession.startCall`, ...), the
 * media engine ([CallEngine]: WebRTC, SFrame, Opus, H.264) and the
 * devices; docs/PROTOCOL.md 8.18.
 */
class Calls internal constructor(private val model: AppModel, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(CallUi())
    val state: StateFlow<CallUi> = _state.asStateFlow()
    var devices: CallDevices = object : CallDevices {}
    /** The call screen opens with the key's emoji enlarged (screenshots). */
    var keyOpen = false
    /** Where recordings of calls are saved (on this device only). */
    var recordDir: java.io.File = java.io.File(System.getProperty("java.io.tmpdir"))
    /** The last recording saved. */
    var lastRecording: java.io.File? = null
    /** A call link was used: join the chat's group call when the chat arrives. */
    private var joinWhenArrived = false
    /** Bind media to 127.0.0.1 (tests on one machine). */
    var loopback = false
    private var engine: CallEngine? = null
    private var engineCall: String? = null
    private var loop: Job? = null
    private var memberIndex: Map<String, UInt> = emptyMap()
    private var me: String = ""

    private fun set(c: CallInfo?) = _state.update { it.copy(call = c) }

    /** Calls the other person of a 1:1 chat, or starts / joins a group call. */
    suspend fun start(group: String, video: Boolean): CallInfo? {
        val c = model.call { it.startCall(group, video) } ?: return null
        open(c)
        if (c.conf) startMedia(c)
        return c
    }

    suspend fun join(group: String, video: Boolean): CallInfo? {
        val c = model.call { it.joinGroupCall(group, video) } ?: return null
        open(c)
        startMedia(c)
        return c
    }

    suspend fun accept() {
        val id = state.value.call?.id ?: return
        val c = model.call { it.acceptCall(id) } ?: return
        set(c)
        startMedia(c)
    }

    suspend fun decline() {
        val id = state.value.call?.id ?: return
        model.call { it.declineCall(id) }
        refresh()
        stopMedia()
    }

    suspend fun hangup(endForAll: Boolean = false) {
        val id = state.value.call?.id ?: return
        model.call { it.hangupCall(id, endForAll) }
        refresh()
        stopMedia()
        loadLog()
    }

    /** The call screen closed after the call ended. */
    suspend fun dismiss() {
        model.call { it.dismissCall() }
        _state.update { it.copy(call = null, emoji = emptyList(), pictures = emptyMap(), ownPicture = null) }
    }

    suspend fun setMedia(mic: Boolean, cam: Boolean, screen: Boolean = false) {
        val id = state.value.call?.id ?: return
        val c = model.call { it.setCallMedia(id, mic, cam, screen) } ?: return
        engine?.setMic(mic)
        set(c)
    }

    fun toggleSpeaker() = _state.update { it.copy(speaker = !it.speaker) }

    suspend fun raiseHand(up: Boolean) {
        val id = state.value.call?.id ?: return
        model.call { it.raiseHand(id, up) }?.let { set(it) }
    }

    suspend fun mute(member: String, on: Boolean) {
        val id = state.value.call?.id ?: return
        model.call { it.muteParticipant(id, member, on) }
        refresh()
    }

    suspend fun loadLog() {
        val log = model.call { it.callLog() } ?: return
        _state.update { it.copy(log = log) }
    }

    /** `items`: (group, message id). */
    suspend fun deleteCalls(items: List<Pair<String, String>>, forEveryone: Boolean) {
        model.call { it.deleteCalls(items.map { (g, m) -> "$g:$m" }, forEveryone) }
        loadLog()
    }

    suspend fun loadGroupCall(group: String) {
        val bar = model.call { it.groupCall(group) }
        _state.update { s -> s.copy(groupCalls = if (bar == null) s.groupCalls - group else s.groupCalls + (group to bar)) }
    }

    suspend fun myMemberId(): String = model.call { it.memberId() } ?: ""
    suspend fun groupMembers(group: String): List<uniffi.tree_ffi.Member> = model.call { it.members(group) } ?: emptyList()

    fun setShowTab(on: Boolean) {
        _state.update { it.copy(showTab = on) }
        scope.launch { model.call { it.setCallUiSetting("show_tab", if (on) "1" else null) } }
    }

    fun hintSeen() {
        _state.update { it.copy(hintSeen = true) }
        scope.launch { model.call { it.setCallUiSetting("hint_seen", "1") } }
    }

    /** Reads the Calls tab settings kept on this device. */
    suspend fun loadSettings() {
        val tab = model.call { it.callUiSetting("show_tab") } != null
        val hint = model.call { it.callUiSetting("hint_seen") } != null
        _state.update { it.copy(showTab = tab, hintSeen = hint) }
    }

    /** Records the call on this device (`VoipGroupRecordCall`); the others see that it is recorded. */
    suspend fun setRecording(on: Boolean) {
        val c = state.value.call ?: return
        val e = engine
        if (on) {
            val f = java.io.File(recordDir, "Secretgram call ${java.time.LocalDateTime.now().toString().replace(':', '-').take(19)}.wav")
            recordDir.mkdirs()
            if (e != null) runCatching { e.startRecording(f.path) }
            lastRecording = f
        } else if (e != null) runCatching { e.stopRecording() }
        model.call { it.setCallRecording(c.id, on) }?.let { set(it) }
    }

    /** An admin: new participants join muted, or may speak. */
    suspend fun setMutedNew(muted: Boolean) {
        val c = state.value.call ?: return
        model.call { it.setCallMutedNew(c.id, muted) }?.let { set(it) }
    }

    /** A call link for a group (an invite link that opens its call). */
    suspend fun createLink(group: String): String? {
        val l = model.call { it.createCallLink(group) } ?: return null
        _state.update { it.copy(link = l, linkGroup = group) }
        return l
    }

    fun clearLink() = _state.update { it.copy(link = null, linkGroup = null) }

    /** Uses a call link: joins the chat, then its call when the chat arrives. */
    suspend fun joinByLink(link: String): Boolean {
        val ok = model.call { it.joinCallLink(link) } != null
        if (ok) joinWhenArrived = true
        return ok
    }

    /** The rating stays on this device (the reference sends it to its servers). */
    suspend fun rate(stars: Int) {
        val c = state.value.call ?: return
        model.call { it.rateCall(c.id, stars.toUByte()) }
    }

    private suspend fun open(c: CallInfo) {
        val chat = model.state.value.chats.firstOrNull { it.id == c.group }
        val emoji = model.call { it.callEmoji(c.id) } ?: emptyList()
        me = model.call { it.memberId() } ?: ""
        _state.update { it.copy(call = c, title = chat?.title ?: "", emoji = emoji, speaker = c.video) }
        ensureTicker()
    }

    private suspend fun refresh() {
        val c = model.call { it.activeCall() }
        set(c)
    }

    private fun ensureTicker() {
        if (loop?.isActive == true) return
        loop = scope.launch {
            var n = 0
            while (isActive) {
                val c = state.value.call ?: break
                if (n % 50 == 0) {
                    model.call { it.callTick() }?.let { set(it) }
                    _state.update { it.copy(now = System.currentTimeMillis() / 1000) }
                }
                pumpMedia(n)
                if (state.value.call?.let { it.state in ENDED } == true) stopMedia()
                n++
                delay(20)
                if (c.state in ENDED && engine == null && n > 100) break
            }
        }
    }

    private suspend fun startMedia(c: CallInfo) {
        if (engine != null && engineCall == c.id) return
        val keys = model.call { it.callKeys(c.id) } ?: return
        memberIndex = keys.members.zip(keys.indices).toMap()
        val ice = model.call { it.callIceServers() } ?: emptyList()
        // Video is always negotiated, so the camera can be turned on during a voice call.
        val e = model.call { CallEngine(keys, true, c.p2p || loopback, ice, loopback, c.sfu) } ?: return
        engine = e
        engineCall = c.id
        if (!c.mic) e.setMic(false)
        devices.startAudio { pcm -> runCatching { e.pushAudio(pcm.toList()) } }
        if (c.sfu) {
            // Through the relay: one link, this side offers.
            e.addPeer(SFU, true)
        } else if (c.conf) {
            // Group calls: of two participants the one with the lower id offers.
            for (p in c.participants) if (p.member != me && me < p.member) e.addPeer(p.member, true)
        }
        model.call { it.callConnecting(c.id, false) }?.let { set(it) }
    }

    private fun stopMedia() {
        devices.stopAudio()
        engine?.destroy()
        engine = null
        engineCall = null
    }

    private suspend fun pumpMedia(n: Int) {
        val e = engine ?: return
        val c = state.value.call ?: return
        for (ev in e.poll()) when (ev) {
            is CallMediaEvent.Signal -> if (ev.peer == SFU) {
                if (ev.kind == "offer") model.call { it.callSfuJoin(c.id, ev.data) }?.let { answer -> runCatching { e.signal(SFU, "answer", answer) } }
            } else model.call { it.callSignal(c.id, ev.peer, ev.kind, ev.data) }
            is CallMediaEvent.Connected -> model.call { it.callConnected(c.id) }?.let { set(it) }
            is CallMediaEvent.Disconnected -> model.call { it.callConnecting(c.id, true) }?.let { set(it) }
            is CallMediaEvent.Failed -> if (!c.conf) { model.call { it.callFailed(c.id) }; refresh(); stopMedia(); return }
        }
        val out = e.pullAudio()
        devices.play(out.toShortArray(), state.value.speaker)
        // Video at 15 frames a second.
        if (n % 3 == 0) {
            val cur = state.value.call ?: return
            if (cur.cam || cur.screen) {
                val f = (if (cur.screen) devices.screenFrame() else devices.cameraFrame()) ?: uniffi.tree_ffi.callTestPattern(320u, 240u, n.toUInt())
                runCatching { e.pushVideo(f.width, f.height, f.rgba) }
                _state.update { it.copy(ownPicture = f) }
            }
            val pics = memberIndex.mapNotNull { (m, i) -> if (m == me) null else e.picture(i)?.let { m to it } }.toMap()
            if (pics.isNotEmpty()) _state.update { it.copy(pictures = pics) }
        }
    }

    /** Engine events from sync (AppModel.onEvent). */
    internal suspend fun onEvent(e: TreeEvent) {
        when (e) {
            is TreeEvent.CallIncoming -> model.call { it.activeCall() }?.let { open(it) }
            is TreeEvent.CallAccepted -> {
                refresh()
                val c = state.value.call ?: return
                startMedia(c)
                engine?.addPeer(e.by, true)
            }
            is TreeEvent.CallSignal -> if (e.call == engineCall) runCatching { engine?.signal(e.from, e.kind, e.data) }
            is TreeEvent.CallParticipant -> {
                refresh()
                if (e.call == engineCall && state.value.call?.sfu != true) {
                    if (!e.joined) engine?.removePeer(e.member) else if (me < e.member) engine?.addPeer(e.member, true)
                }
            }
            is TreeEvent.CallChanged -> {
                if (state.value.call?.id == e.call) refresh()
                loadGroupCall(e.group)
                if (state.value.call?.state in ENDED) { stopMedia(); loadLog() }
            }
            is TreeEvent.GroupCallStarted -> loadGroupCall(e.group)
            is TreeEvent.Joined -> if (joinWhenArrived) {
                // Joined the chat by a call link: into its call.
                loadGroupCall(e.group)
                if (state.value.groupCalls[e.group] != null) { joinWhenArrived = false; join(e.group, false) }
            }
            is TreeEvent.CallLogChanged -> loadLog()
            is TreeEvent.Changed -> {
                // A new MLS epoch: new SFrame keys and emoji.
                val c = state.value.call ?: return
                if (c.group == e.group && engine != null) {
                    model.call { it.callKeys(c.id) }?.let { k -> engine?.setKeys(k); memberIndex = k.members.zip(k.indices).toMap() }
                    val emoji = model.call { it.callEmoji(c.id) } ?: return
                    _state.update { it.copy(emoji = emoji) }
                }
            }
            else -> {}
        }
    }

    companion object {
        val ENDED = setOf("ended", "busy", "failed")
        /** The relay's peer name in the media engine. */
        const val SFU = "sfu"
        /** calls.rs MAX_PARTICIPANTS (mesh). */
        const val MAX_PARTICIPANTS = 8
    }
}
