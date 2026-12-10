package app.tree.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.tree.shared.*
import app.tree.ui.Route
import app.tree.ui.Tab
import app.tree.ui.TreeNav
import app.tree.ui.TreePlatform
import app.tree.ui.TreeUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Calls on a real server between two apps on this machine: ring, accept,
 * media connected (WebRTC on 127.0.0.1, SFrame keys from MLS), the same
 * emoji on both sides, hang up, call lines, the call log, a group call;
 * then screenshots of every call screen, day and night.
 */
class CallsTest {
    private val url = System.getenv("TREE_URL")!!
    private val out = File(System.getenv("TREE_SHOTS") ?: "build/screenshots").apply { mkdirs() }

    private class Phone(d: DesktopPlatform, override val profilePath: String) : TreePlatform by d {
        override val isPhone = true
    }

    private fun shot(name: String, model: AppModel, platform: TreePlatform, nav: TreeNav, dark: Boolean) {
        ImageComposeScene(width = 412 * 2, height = 900 * 2, density = Density(2f)) { TreeUi(model, platform, nav, dark) }.use { scene ->
            scene.render(0)
            Thread.sleep(400)
            scene.render(500_000_000L)
            Thread.sleep(200)
            val png = scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes
            File(out, "$name.png").writeBytes(png)
            assertTrue(png.size > 1000, name)
        }
    }

    private fun both(name: String, model: AppModel, platform: TreePlatform, nav: () -> TreeNav) {
        shot("$name-day", model, platform, nav(), dark = false)
        shot("$name-night", model, platform, nav(), dark = true)
    }

    private suspend fun until(what: String, vararg ms: AppModel, cond: suspend () -> Boolean) {
        val start = System.currentTimeMillis()
        while (!cond()) {
            assertTrue(System.currentTimeMillis() - start < 20_000, "timed out: $what " + ms.joinToString(" | ") { "${it.calls.state.value.call?.state} ${it.calls.state.value.call?.participants?.size} err=${it.state.value.error} last=${it.state.value.chats.joinToString { c -> c.last?.kind + ":" + c.last?.text?.take(120)?.replace("\"", "") }}" })
            for (m in ms) m.syncNow()
            delay(40)
        }
    }

    @Test
    fun callsEndToEnd() = runBlocking {
        Strings.lang = Lang.KO
        val dir = Files.createTempDirectory("tree-calls").toString()
        val a = AppModel(this, Dispatchers.IO)
        val b = AppModel(this, Dispatchers.IO)
        val c = AppModel(this, Dispatchers.IO)
        a.createAccount("$dir/a.db", "pw", "정원", url, 8u)
        b.createAccount("$dir/b.db", "pw", "민준", url, 8u)
        c.createAccount("$dir/c.db", "pw", "서연", url, 8u)
        for (m in listOf(a, b, c)) m.calls.loopback = true
        val d = a.newChat()!!
        a.invite(d, b.state.value.account); b.syncNow(); b.accept(d); a.syncNow()

        // a calls b: ringing on b, the same four emoji on both.
        val call = a.calls.start(d, false)
        assertNotNull(call)
        until("ringing", a, b) { b.calls.state.value.call?.state == "incoming" && a.calls.state.value.call?.state == "ringing" }
        val scope = CoroutineScope(Dispatchers.IO)
        val pa = Phone(DesktopPlatform(a, scope), "$dir/pa.db")
        val pb = Phone(DesktopPlatform(b, scope), "$dir/pb.db")
        a.refresh(); b.refresh()
        both("c01-outgoing-ringing", a, pa) { TreeNav().apply { push(Route.Chat(d)); push(Route.Call) } }
        both("c02-incoming", b, pb) { TreeNav().apply { push(Route.Call) } }
        assertEquals(4, a.calls.state.value.emoji.size)
        assertEquals(a.calls.state.value.emoji, b.calls.state.value.emoji)

        // b answers: offer and answer go through MLS, media connects.
        b.calls.accept()
        until("connected", a, b) { a.calls.state.value.call?.state == "established" && b.calls.state.value.call?.state == "established" }
        delay(1200)
        a.calls.setMedia(mic = true, cam = true)
        until("video", a, b) { b.calls.state.value.pictures.isNotEmpty() }
        both("c03-active", a, pa) { TreeNav().apply { push(Route.Call) } }
        both("c04-active-video-received", b, pb) { TreeNav().apply { push(Route.Call) } }
        a.calls.keyOpen = true
        both("c05-emoji-key", a, pa) { TreeNav().apply { push(Route.Call) } }
        a.calls.keyOpen = false
        a.calls.setMedia(mic = false, cam = false)
        until("peer muted", a, b) { b.calls.state.value.call?.participants?.firstOrNull()?.mic == false }
        both("c06-peer-mic-off", b, pb) { TreeNav().apply { push(Route.Call) } }

        // Hang up: lines in the chat, the call log.
        b.calls.hangup()
        until("ended", a, b) { a.calls.state.value.call?.state == "ended" }
        both("c07-ended", a, pa) { TreeNav().apply { push(Route.Call) } }
        a.calls.dismiss(); b.calls.dismiss()
        // A missed call too.
        a.calls.start(d, true)
        until("ring 2", a, b) { b.calls.state.value.call?.state == "incoming" }
        a.calls.hangup()
        until("missed", a, b) { b.calls.state.value.call?.state == "ended" }
        a.calls.dismiss(); b.calls.dismiss()
        a.calls.loadLog(); b.calls.loadLog()
        assertEquals(2, a.calls.state.value.log.size)
        assertTrue(b.calls.state.value.log.first().missed)
        a.syncNow(); a.openChat(d); a.refresh()
        both("c08-chat-call-lines", a, pa) { TreeNav().apply { push(Route.Chat(d)) } }
        both("c09-call-log", b, pb) { TreeNav().apply { push(Route.CallLog) } }
        both("c10-call-log-empty", c, Phone(DesktopPlatform(c, scope), "$dir/pc.db")) { TreeNav().apply { push(Route.CallLog) } }
        b.calls.setShowTab(true)
        both("c11-calls-tab", b, pb) { TreeNav().apply { tab = Tab.CALLS } }
        b.calls.setShowTab(false)
        both("c12-contacts-recent-calls", b, pb) { TreeNav().apply { tab = Tab.CONTACTS } }
        both("c13-profile-call-buttons", a, pa) { TreeNav().apply { push(Route.ChatInfo(d)) } }

        // Privacy: Calls (with Peer-to-Peer) and Peer-to-Peer.
        a.account.load()
        both("c14-privacy-calls", a, pa) { TreeNav().apply { push(Route.Account("rule:calls")) } }
        both("c15-privacy-p2p", a, pa) { TreeNav().apply { push(Route.Account("rule:p2p")) } }

        // A group call with three (c first gets a 1:1 chat with a, as people do).
        val dc = a.newChat()!!
        a.invite(dc, c.state.value.account); c.syncNow(); c.accept(dc); a.syncNow()
        val g = a.newChat()!!
        a.renameGroup(g, "주말 등산 모임")
        a.invite(g, b.state.value.account); a.invite(g, c.state.value.account)
        b.syncNow(); c.syncNow()
        // A group from a contact needs no accepting (no request); accept only a real request.
        for (m in listOf(b, c)) if (m.state.value.chats.firstOrNull { it.id == g }?.status == "request") m.accept(g)
        a.syncNow()
        repeat(3) { a.syncNow(); b.syncNow(); c.syncNow() }
        a.send(g, "산행 공지")
        until("text in group", a, b, c) { b.state.value.chats.firstOrNull { it.id == g }?.last?.text == "산행 공지" }
        val started = a.calls.start(g, false)
        assertTrue(started?.conf == true, "group call: ${started?.conf} ${started?.peerAccount} ${a.state.value.error}")
        until("group call bar", a, b, c) { b.calls.loadGroupCall(g); c.calls.loadGroupCall(g); b.calls.state.value.groupCalls[g] != null && c.calls.state.value.groupCalls[g] != null }
        b.syncNow(); b.openChat(g); b.refresh()
        both("c16-chat-group-call-bar", b, pb) { TreeNav().apply { push(Route.Chat(g)) } }
        b.calls.join(g, false)
        c.calls.join(g, false)
        until("participants", a, b, c) { (a.calls.state.value.call?.participants?.size ?: 0) == 2 && (c.calls.state.value.call?.participants?.size ?: 0) == 2 }
        b.calls.raiseHand(true)
        until("hand", a, b, c) { a.calls.state.value.call?.participants?.any { it.hand } == true }
        a.calls.setMedia(mic = true, cam = false)
        a.calls.recordDir = File(dir, "rec")
        a.calls.setRecording(true)
        until("recording seen", a, b, c) { b.calls.state.value.call?.participants?.any { it.rec } == true }
        both("c17-group-call", a, pa) { TreeNav().apply { push(Route.GroupCall) } }
        a.calls.mute(b.calls.myMemberId(), true)
        until("muted by admin", a, b, c) { b.calls.state.value.call?.mutedByAdmin == true }
        both("c18-group-call-muted-by-admin", b, pb) { TreeNav().apply { push(Route.GroupCall) } }
        assertEquals(a.calls.state.value.emoji, c.calls.state.value.emoji)
        a.calls.setRecording(false)
        assertTrue((a.calls.lastRecording?.length() ?: 0) > 44, "a WAV file on this device")
        a.calls.hangup(endForAll = true)
        until("group ended", a, b, c) { b.calls.state.value.call?.state == "ended" && c.calls.state.value.call?.state == "ended" }
        a.calls.dismiss()
        a.openChat(g); a.refresh()
        both("c19-chat-group-call-lines", a, pa) { TreeNav().apply { push(Route.Chat(g)) } }
        // A call link (an invite link of the chat that opens its call), with its QR code.
        val link = a.calls.createLink(g)
        assertTrue(link?.startsWith("tree://call/") == true)
        both("c20-call-link", a, pa) { TreeNav().apply { push(Route.CallLog) } }
        a.calls.clearLink()
        b.calls.dismiss(); c.calls.dismiss()
        // The call screens' tickers stop with the calls; nothing else may keep the test open.
        coroutineContext.cancelChildren()
    }
}
