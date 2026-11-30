package app.tree.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.tree.shared.*
import app.tree.shared.media.Raster
import app.tree.ui.Route
import app.tree.ui.Tab
import app.tree.ui.TreeNav
import app.tree.ui.TreePlatform
import app.tree.ui.TreeTheme
import app.tree.ui.TreeUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import uniffi.tree_ffi.StoryPrivacyInfo
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Stories end to end through the app model (PROTOCOL.md 8.17): posting,
 * the row, viewing, views, reactions, replies, privacy, "Posts", the
 * archive; then the screens day and night (stories-*.png).
 */
class StoriesTest {
    private val out = File(System.getenv("TREE_SHOTS") ?: "build/screenshots").apply { mkdirs() }

    private class Phone(d: DesktopPlatform, override val profilePath: String) : TreePlatform by d {
        override val isPhone = true
    }

    private fun render(name: String, tall: Int = 900, content: @Composable () -> Unit) {
        ImageComposeScene(width = 412 * 2, height = tall * 2, density = Density(2f)) { content() }.use { scene ->
            scene.render(0)
            Thread.sleep(600)
            scene.render(500_000_000L)
            Thread.sleep(800)
            scene.render(1_000_000_000L)
            Thread.sleep(800)
            val png = scene.render(1_500_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes
            File(out, "$name.png").writeBytes(png)
            assertTrue(png.size > 1000, name)
        }
    }

    private fun shot(name: String, model: AppModel, platform: TreePlatform, nav: TreeNav, dark: Boolean, tall: Int = 900) = render(name, tall) { TreeUi(model, platform, nav, dark) }

    private fun themed(name: String, platform: TreePlatform, dark: Boolean, content: @Composable () -> Unit) = render(name) {
        TreeTheme(dark = dark, font = platform.font) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() } }
    }

    /** A 1080 × 1920 picture: a diagonal gradient with a light disc, as a story photo. */
    private fun picture(a: Int, b: Int): Raster {
        val w = 540; val h = 960
        val r = Raster(w, h)
        for (y in 0 until h) for (x in 0 until w) {
            val f = (x + y).toFloat() / (w + h)
            fun ch(s: Int) = (((a shr s) and 255) * (1 - f) + ((b shr s) and 255) * f).toInt()
            val d = (x - w / 2) * (x - w / 2) + (y - h / 3) * (y - h / 3)
            r[x, y] = if (d < 90 * 90) 0xFFFFF4D6.toInt() else (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
        return r
    }

    private fun grant(url: String, account: String) {
        val admin = System.getenv("TREE_ADMIN") ?: return
        val c = java.net.URI("$url/v1/accounts/$account/premium").toURL().openConnection() as java.net.HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true
        c.setRequestProperty("X-Tree-Admin", admin); c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write("""{"until": ${System.currentTimeMillis() / 1000 + 30 * 86400}}""".toByteArray()) }
        assertEquals(200, c.responseCode)
    }

    @Test
    fun storiesEndToEnd() = runBlocking {
        val url = System.getenv("TREE_URL")!!
        Strings.lang = Lang.KO
        val dir = Files.createTempDirectory("tree-stories").toString()
        val scope = CoroutineScope(Dispatchers.IO)
        val alice = AppModel(this, Dispatchers.IO)
        val bob = AppModel(this, Dispatchers.IO)
        val carol = AppModel(this, Dispatchers.IO)
        alice.createAccount("$dir/a.db", "pw", "정원", url, 8u)
        bob.createAccount("$dir/b.db", "pw", "민준", url, 8u)
        carol.createAccount("$dir/c.db", "pw", "서연", url, 8u)
        val pa = Phone(DesktopPlatform(alice, scope), "$dir/pa.db")
        val pb = Phone(DesktopPlatform(bob, scope), "$dir/pb.db")
        Looks.open("$dir/pa.db")
        Looks.update { Look() }
        // Alice starts chats with bob and carol (both accept).
        for (other in listOf(bob, carol)) {
            val g = alice.newChat()!!
            alice.invite(g, other.state.value.account); other.syncNow(); other.accept(g); alice.syncNow()
            alice.send(g, "안녕!")
            other.syncNow()
        }
        alice.loadContacts()
        val me = alice.state.value.account

        // Alice posts to everyone except carol.
        val jpeg = pa.encodeJpeg(picture(0xFF2C9EFC.toInt(), 0xFF8E44AD.toInt()), 0.88f)!!
        val except = StoryPrivacyInfo("everyone", listOf(carol.state.value.account), emptyList())
        val id = assertNotNull(alice.stories.post(jpeg, "image/jpeg", "주말 바다 🌊", emptyList(), StoriesModel.options(except, width = 540, height = 960)))
        bob.syncNow(); carol.syncNow()
        bob.stories.load(); carol.stories.load()
        val peer = bob.stories.state.value.peers.firstOrNull { !it.mine && it.count > 0u }
        assertNotNull(peer, "bob sees alice's circle")
        assertEquals(1u, peer.unread)
        assertTrue(carol.stories.state.value.peers.none { !it.mine && it.count > 0u }, "carol is excluded")
        assertTrue(bob.stories.state.value.peers.first().mine, "My Story first")
        val story = bob.stories.stories(peer.owner).single()
        assertEquals("주말 바다 🌊", story.caption)
        assertTrue(bob.stories.media(peer.owner, id)!!.contentEquals(jpeg))

        // A second story; the row and the viewer before bob looks.
        val jpeg2 = pa.encodeJpeg(picture(0xFFFF8A00.toInt(), 0xFFE53935.toInt()), 0.88f)!!
        alice.stories.post(jpeg2, "image/jpeg", "", emptyList(), StoriesModel.options(keep = true))
        bob.syncNow(); bob.stories.load()
        for (dark in listOf(false, true)) {
            val n = if (dark) "dark" else "light"
            shot("stories-01-row-$n", bob, pb, TreeNav(), dark)
            shot("stories-02-viewer-$n", bob, pb, TreeNav().apply { push(Route.Story("view:${peer.owner}")) }, dark)
        }

        // Bob views and reacts; alice sees him in the views list.
        bob.stories.view(peer.owner, id)
        bob.stories.react(peer.owner, id, "❤", false)
        assertTrue(bob.stories.reply(peer.owner, id, "멋지다!"))
        alice.syncNow()
        val views = assertNotNull(alice.stories.views(id))
        assertTrue(views.available)
        assertEquals("❤", views.viewers.single().reaction)
        assertEquals("민준", views.viewers.single().name)
        bob.stories.load()
        // The viewer screenshots above already opened the newer story.
        assertTrue(bob.stories.state.value.peers.first { it.owner == peer.owner }.unread <= 1u)

        alice.stories.load()
        for (dark in listOf(false, true)) {
            val n = if (dark) "dark" else "light"
            shot("stories-03-row-mine-$n", alice, pa, TreeNav(), dark)
            shot("stories-04-own-viewer-$n", alice, pa, TreeNav().apply { push(Route.Story("view:$me")) }, dark)
            shot("stories-05-camera-$n", alice, pa, TreeNav().apply { push(Route.Story("new")) }, dark)
            themed("stories-06-editor-$n", pa, dark) { app.tree.ui.StoryEditorScreen(alice, pa, TreeNav(), alice.state.value, null, start = picture(0xFF34C759.toInt(), 0xFF0A84FF.toInt())) }
            themed("stories-07-privacy-$n", pa, dark) { app.tree.ui.StoryPrivacySheet(alice, TreeNav(), alice.state.value, onPost = { _, _, _ -> }, inline = true) {} }
            val mine = alice.stories.stories(me).first { it.id == id }
            themed("stories-11-views-$n", pa, dark) { app.tree.ui.StoryViewsSheet(alice, pa, mine, inline = true) {} }
            themed("stories-12-stealth-$n", pa, dark) { app.tree.ui.StealthSheet(alice, alice.stories.state.value, inline = true) {} }
            shot("stories-08-posts-$n", alice, pa, TreeNav().apply { push(Route.Story("posts:$me")) }, dark)
            shot("stories-09-profile-$n", alice, pa, TreeNav().apply { tab = Tab.PROFILE }, dark, tall = 1400)
        }

        // Privacy edit: close friends (bob only) takes it from nobody else; carol still has nothing.
        alice.stories.setCloseFriends(listOf(bob.state.value.account))
        assertTrue(alice.stories.edit(id, privacy = StoryPrivacyInfo("close_friends", emptyList(), emptyList())))
        bob.syncNow(); bob.stories.load()
        assertEquals("close_friends", bob.stories.stories(peer.owner).first { it.id == id }.audience)
        // Hide Stories moves alice to the archive row.
        bob.stories.setHidden(peer.owner, true)
        assertTrue(bob.stories.rowPeers(archive = true).any { it.owner == peer.owner })
        assertTrue(bob.stories.rowPeers(archive = false).none { it.owner == peer.owner })
        bob.stories.setHidden(peer.owner, false)

        // Stealth needs premium.
        assertEquals(null, bob.stories.activateStealth())
        grant(url, bob.state.value.account)
        bob.refreshPremium(); bob.stories.load()
        if (System.getenv("TREE_ADMIN") != null) assertNotNull(bob.stories.activateStealth())

        // Kept story under "Posts" for bob; deleting the first removes it on his side.
        assertEquals(1, bob.stories.kept(peer.owner).size)
        assertTrue(alice.stories.delete(id))
        bob.syncNow()
        assertTrue(bob.stories.stories(peer.owner).none { it.id == id })
        alice.stories.load()
        for (dark in listOf(false, true)) {
            val n = if (dark) "dark" else "light"
            shot("stories-10-archive-$n", alice, pa, TreeNav().apply { push(Route.Story("archive")) }, dark)
        }
        // The screens started each model's sync loop: stop them so the test ends.
        alice.logOut(); bob.logOut(); carol.logOut()
    }
}
