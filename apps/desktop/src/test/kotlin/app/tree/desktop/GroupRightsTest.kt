package app.tree.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.tree.shared.*
import app.tree.ui.Route
import app.tree.ui.TreeNav
import app.tree.ui.TreePlatform
import app.tree.ui.TreeUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Wave 6b on a real server: admin rights, member permissions and
 * exceptions, invite links, topics, the group's look, then screenshots of
 * every group page (day and night).
 */
class GroupRightsTest {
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

    @Test
    fun rightsPermissionsLinksTopicsLook() = runBlocking {
        Strings.lang = Lang.KO
        val dir = Files.createTempDirectory("tree-rights").toString()
        val a = AppModel(this, Dispatchers.IO)
        val b = AppModel(this, Dispatchers.IO)
        val c = AppModel(this, Dispatchers.IO)
        a.createAccount("$dir/a.db", "pw", "정원", url, 8u)
        b.createAccount("$dir/b.db", "pw", "민준", url, 8u)
        c.createAccount("$dir/c.db", "pw", "서연", url, 8u)
        for (o in listOf(b, c)) {
            val d = a.newChat()!!; a.invite(d, o.state.value.account); o.syncNow(); o.accept(d); a.syncNow()
        }
        val g = a.newChat()!!
        a.renameGroup(g, "주말 등산 모임 🌲")
        a.invite(g, b.state.value.account); a.invite(g, c.state.value.account)
        b.syncNow(); b.accept(g); c.syncNow(); c.accept(g); a.syncNow()
        a.openChat(g)
        val bm = a.state.value.members.first { it.name == "민준" }.id
        val cm = a.state.value.members.first { it.name == "서연" }.id

        // Admin rights with a custom title; the others see them.
        assertTrue(a.setAdmin(g, bm, listOf("change_info", "pin_messages", "add_admins"), "총무"))
        assertEquals("총무", a.state.value.groups.rights.admins.first { it.member == bm }.title)
        b.syncNow(); b.openChat(g)
        assertEquals(listOf("change_info", "pin_messages", "add_admins"), b.state.value.groups.rights.mine)
        assertEquals(listOf("change_info", "pin_messages"), b.state.value.groups.rights.defaults, "reference default: without add admins")
        assertFalse(b.setMemberPermissions(g, listOf("send_photos")), "no ban_users right")

        // Member permissions and an exception.
        assertTrue(a.setMemberPermissions(g, listOf("send_photos", "send_videos", "pin_messages", "change_info", "edit_rank", "manage_topics")))
        assertTrue("send_photos" in a.state.value.groups.rights.memberDeny)
        assertTrue(a.setException(g, cm, listOf("send_plain"), System.currentTimeMillis() / 1000 + 86400))
        assertEquals(listOf("send_plain"), a.state.value.groups.rights.exceptions.single().denied)
        c.syncNow(); c.openChat(g)
        assertFalse(c.send(g, "보낼 수 없어요"), "the exception holds on the sending side")

        // Invite links: approval, edit, revoke, delete revoked; the main link.
        val link = a.createNamedInviteLink(g, 86400L, 10, "카톡방")
        assertNotNull(link)
        val made = a.state.value.groups.inviteLinks.first { it.link == link }
        assertTrue(a.editInviteLink(g, made.id, "카톡방 공유", made.expiresAt, 5, true))
        assertTrue(a.state.value.groups.inviteLinks.first { it.id == made.id }.approve)
        val primary = a.primaryInviteLink(g)
        assertNotNull(primary)
        assertTrue(a.state.value.groups.inviteLinks.any { it.primary })

        // Topics with icons and pins.
        assertTrue(a.setChatFeature(g, "chat.topics", true))
        val colors = topicColors()
        val t1 = a.createTopicWith(g, "공지", colors[1], "📢")!!
        val t2 = a.createTopicWith(g, "산행 일정", colors[0], null)!!
        a.createTopicWith(g, "사진 나눔", colors[4], null)
        assertTrue(a.pinTopic(g, t1, true))
        assertTrue(a.state.value.groups.topics.first().pinned)
        a.openTopic(t2); a.sendInTopic(g, "토요일 9시 구파발역"); a.openTopic(null)

        // Look and photo.
        assertTrue(a.setGroupLook(g, a.state.value.groups.rights.look!!.copy(nameColor = 2u, statusEmoji = "⛰️", replyEmoji = "🌲")))
        assertEquals(2.toUByte(), a.state.value.groups.rights.look?.nameColor)
        assertTrue(a.setGroupAbout(g, "매주 토요일 북한산·도봉산 산행 모임"))

        // Screenshots of every page, day and night.
        val scope = CoroutineScope(Dispatchers.IO)
        val pa = Phone(DesktopPlatform(a, scope), "$dir/phone.db")
        a.syncNow(); a.openChat(g)
        val pages = listOf(
            "edit", "type", "look", "permissions", "admins", "rights:$bm", "restrict:$cm", "members",
            "links", "linkedit:new", "link:${made.id}", "topics", "topic:new", "giga", "pick:admin",
        )
        pages.forEachIndexed { i, p ->
            val name = "g%02d-%s".format(i + 1, p.substringBefore(':'))
            shot("$name-day", a, pa, TreeNav().apply { push(Route.ChatInfo(g)); push(Route.GroupAdmin(g, p)) }, dark = false)
            shot("$name-night", a, pa, TreeNav().apply { push(Route.ChatInfo(g)); push(Route.GroupAdmin(g, p)) }, dark = true)
        }
        a.openChat(null)
        shot("g20-new-group-day", a, pa, TreeNav().apply { push(Route.NewGroup) }, dark = false)
        shot("g20-new-group-night", a, pa, TreeNav().apply { push(Route.NewGroup) }, dark = true)
        shot("g21-new-channel-day", a, pa, TreeNav().apply { push(Route.NewChannel) }, dark = false)
        shot("g21-new-channel-night", a, pa, TreeNav().apply { push(Route.NewChannel) }, dark = true)
        a.openChat(g)
        shot("g22-chat-topics-day", a, pa, TreeNav().apply { push(Route.Chat(g)) }, dark = false)

        // A broadcast group, then deleting a topic and the revoked list.
        assertTrue(a.revokeInviteLink(g, made.id))
        assertTrue(a.state.value.groups.inviteLinks.first { it.id == made.id }.revoked)
        shot("g23-links-revoked-night", a, pa, TreeNav().apply { push(Route.GroupAdmin(g, "links")) }, dark = true)
        assertTrue(a.deleteRevokedLinks(g))
        assertFalse(a.state.value.groups.inviteLinks.any { it.id == made.id })
        assertTrue(a.deleteTopic(g, t2))
        assertFalse(a.state.value.groups.topics.any { it.id == t2 })
        assertTrue(a.hideGeneralTopic(g, true))
        assertTrue(a.state.value.groups.rights.generalHidden)
        a.stop(); b.stop(); c.stop()
    }
}
